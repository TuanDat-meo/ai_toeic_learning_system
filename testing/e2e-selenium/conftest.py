import os
from pathlib import Path

os.environ.setdefault("NO_PROXY", "localhost,127.0.0.1")
os.environ.setdefault("no_proxy", "localhost,127.0.0.1")

import pytest
import requests

from browser_utils import (
    BASE_DIR,
    SCREENSHOT_DIR,
    create_webdriver,
    reset_ui_overlays as _reset_ui_overlays,
    save_failure_screenshot as _save_failure_screenshot,
)

FRONTEND_URL = os.getenv("FRONTEND_URL", "http://localhost:3000").rstrip("/")
API_URL = os.getenv("API_URL", "http://localhost:8080").rstrip("/")


@pytest.fixture(scope="session")
def base_urls():
    return {"frontend": FRONTEND_URL, "api": API_URL}


@pytest.fixture(scope="session")
def _pooled_driver_box():
    """Giữ 1 trình duyệt dùng lại cho fixture driver thông thường để tránh mở/đóng Chrome hàng chục lần."""
    box = {"driver": create_webdriver()}
    yield box
    try:
        box["driver"].quit()
    except Exception:
        pass


@pytest.fixture(scope="function")
def driver(request, _pooled_driver_box):
    try:
        _ = _pooled_driver_box["driver"].current_url
    except Exception:
        _pooled_driver_box["driver"] = create_webdriver()

    web_driver = _pooled_driver_box["driver"]
    _reset_ui_overlays(web_driver)
    yield web_driver
    _save_failure_screenshot(web_driver, request)


@pytest.fixture(scope="session")
def _session_admin_box(base_urls):
    """Phiên trình duyệt Admin dùng chung toàn session giúp bộ test 100+ case chạy nhanh gấp 3 lần."""
    from tests.functional_modules.helpers import get_admin_credentials, ui_login_via_modal

    drv = create_webdriver()
    email, password = get_admin_credentials()
    ui_login_via_modal(
        drv,
        base_urls["frontend"],
        email,
        password,
        expected_url_fragment="/admin",
    )
    box = {"driver": drv, "email": email, "password": password}
    yield box
    try:
        box["driver"].quit()
    except Exception:
        pass


@pytest.fixture(scope="session")
def _session_student_box(base_urls):
    """Tạo 1 học viên tạm đã onboarding + đăng nhập sẵn dùng chung cho các test đọc/kiểm tra chức năng học viên."""
    from tests.functional_modules.helpers import (
        create_temp_user_via_admin,
        disable_user_via_admin,
        ui_login_via_modal,
    )

    api = ApiClient()
    user = create_temp_user_via_admin(api, role="STUDENT", full_name="Học viên Selenium Pooled")
    student_api = ApiClient()
    login_res = student_api.request(
        "POST",
        "/api/auth/login",
        json={"email": user["email"], "password": user["password"]},
    )
    if login_res.status_code == 200:
        student_api.request(
            "POST",
            "/api/learning-profile/onboarding",
            json={
                "targetScore": 750,
                "examDate": None,
                "learningReason": "CAREER",
                "currentLevel": "INTERMEDIATE",
                "recentScore": 500,
                "dailyStudyMinutes": 30,
                "studyDays": [1, 3, 5],
                "interests": ["READING", "VOCABULARY"],
            },
        )

    drv = create_webdriver()
    ui_login_via_modal(
        drv,
        base_urls["frontend"],
        user["email"],
        user["password"],
        expected_url_fragment="/dashboard",
    )
    box = {"driver": drv, "user": user}
    try:
        yield box
    finally:
        try:
            box["driver"].quit()
        except Exception:
            pass
        try:
            disable_user_via_admin(api, user["id"])
        except Exception:
            pass


@pytest.hookimpl(hookwrapper=True, tryfirst=True)
def pytest_runtest_makereport(item, call):
    outcome = yield
    rep = outcome.get_result()
    setattr(item, f"rep_{rep.when}", rep)


def pytest_configure(config):
    """Đảm bảo báo cáo HTML luôn xuất vào e2e-selenium/reports và chặn sớm nếu biến môi trường là chuỗi mẫu."""
    env_email = (os.getenv("E2E_ADMIN_EMAIL") or "").strip()
    env_pass = (os.getenv("E2E_ADMIN_PASSWORD") or "").strip()
    placeholders = {"admin-email-tren-deploy", "mat-khau-admin-tren-deploy"}
    if env_email.lower() in placeholders or env_pass.lower() in placeholders or (env_email and "@" not in env_email):
        pytest.exit(
            f"[E2E Config Error] E2E_ADMIN_EMAIL={env_email!r} đang là chuỗi mẫu hoặc không phải email hợp lệ. "
            "Hãy điền email & mật khẩu Admin thật của server cần test, hoặc chạy: "
            "Remove-Item Env:E2E_ADMIN_EMAIL, Env:E2E_ADMIN_PASSWORD -ErrorAction SilentlyContinue",
            returncode=2,
        )

    if not getattr(config.option, "htmlpath", None):
        report_dir = BASE_DIR / "reports"
        report_dir.mkdir(parents=True, exist_ok=True)
        config.option.htmlpath = str(report_dir / "selenium-report.html")


@pytest.hookimpl(trylast=True)
def pytest_unconfigure(config):
    """Tự động xuất selenium-dashboard.html tiếng Việt sau khi pytest-html ghi xong selenium-report.html."""
    html_path_str = getattr(config.option, "htmlpath", None)
    if not html_path_str:
        return
    html_path = Path(html_path_str)
    if not html_path.exists():
        return
    try:
        from report_dashboard import write_dashboard_from_pytest_html

        dashboard_out = os.getenv("DASHBOARD_PATH")
        out_path = Path(dashboard_out) if dashboard_out else (html_path.parent / "selenium-dashboard.html")
        write_dashboard_from_pytest_html(
            html_report=html_path,
            output_path=out_path,
            frontend_url=FRONTEND_URL,
            api_url=API_URL,
        )
    except Exception:
        pass


class ApiClient:
    """Helper gọi Spring Boot API kèm session cookie và X-CSRF-TOKEN khi cần setup test UI."""

    def __init__(self, api_url: str = API_URL):
        self.api_url = api_url
        self.session = requests.Session()

    def request(self, method: str, path: str, **kwargs):
        method_upper = method.upper()
        headers = dict(kwargs.pop("headers", {}) or {})
        if method_upper in ("POST", "PUT", "PATCH", "DELETE"):
            csrf_res = self.session.get(f"{self.api_url}/api/auth/csrf", timeout=10)
            csrf_res.raise_for_status()
            csrf_data = csrf_res.json()
            headers[csrf_data.get("headerName", "X-CSRF-TOKEN")] = csrf_data["token"]
        return self.session.request(method_upper, f"{self.api_url}{path}", headers=headers, timeout=15, **kwargs)


@pytest.fixture(scope="function")
def api_client():
    return ApiClient()

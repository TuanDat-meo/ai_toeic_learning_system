import os
import sys
from pathlib import Path
import pytest

TESTS_ROOT = Path(__file__).resolve().parent.parent
if str(TESTS_ROOT) not in sys.path:
    sys.path.insert(0, str(TESTS_ROOT))

E2E_ROOT = Path(__file__).resolve().parents[2]
if str(E2E_ROOT) not in sys.path:
    sys.path.insert(0, str(E2E_ROOT))

from browser_utils import (  # noqa: E402
    create_webdriver,
    reset_ui_overlays as _reset_ui_overlays,
    save_failure_screenshot as _save_failure_screenshot,
)
from functional_modules.helpers import (  # noqa: E402
    clear_browser_auth,
    create_temp_user_via_admin,
    disable_user_via_admin,
    ui_login_via_modal,
)

os.environ["NO_PROXY"] = "localhost,127.0.0.1"
os.environ["no_proxy"] = "localhost,127.0.0.1"
for _proxy_var in ("HTTP_PROXY", "HTTPS_PROXY", "http_proxy", "https_proxy"):
    os.environ.pop(_proxy_var, None)


@pytest.fixture(scope="function")
def admin_driver(request, _session_admin_box, base_urls):
    """Tái sử dụng phiên WebDriver Admin dùng chung toàn session cho các module mở rộng."""
    try:
        cur_url = _session_admin_box["driver"].current_url
    except Exception:
        _session_admin_box["driver"] = create_webdriver()
        cur_url = ""

    drv = _session_admin_box["driver"]
    _reset_ui_overlays(drv)
    if "login=true" in cur_url or "/login" in cur_url or not cur_url.startswith(base_urls["frontend"]):
        clear_browser_auth(drv, base_urls["frontend"])
        ui_login_via_modal(
            drv,
            base_urls["frontend"],
            _session_admin_box["email"],
            _session_admin_box["password"],
            expected_url_fragment="/admin",
        )
    yield drv
    _save_failure_screenshot(drv, request)


@pytest.fixture(scope="function")
def temp_student(api_client):
    """Tạo học viên tạm qua Admin API (đã hoàn tất onboarding) và khóa lại sau khi test xong."""
    user = create_temp_user_via_admin(api_client, role="STUDENT", full_name="Học viên E2E Extended")
    student_api = type(api_client)(api_client.api_url)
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
    try:
        yield user
    finally:
        disable_user_via_admin(api_client, user["id"])


@pytest.fixture(scope="function")
def student_driver(request, _session_student_box, base_urls):
    """Tái sử dụng phiên WebDriver Học viên đã onboarding dùng chung cho module đọc/luyện tập."""
    try:
        cur_url = _session_student_box["driver"].current_url
    except Exception:
        _session_student_box["driver"] = create_webdriver()
        cur_url = ""

    drv = _session_student_box["driver"]
    user = _session_student_box["user"]
    _reset_ui_overlays(drv)
    if "login=true" in cur_url or "/login" in cur_url or not cur_url.startswith(base_urls["frontend"]):
        clear_browser_auth(drv, base_urls["frontend"])
        ui_login_via_modal(
            drv,
            base_urls["frontend"],
            user["email"],
            user["password"],
            expected_url_fragment="/dashboard",
        )
    yield drv, user
    _save_failure_screenshot(drv, request)

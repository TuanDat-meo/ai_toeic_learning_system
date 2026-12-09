import os
import pytest

for _var in ("NO_PROXY", "no_proxy"):
    _cur = os.environ.get(_var, "")
    _parts = [p.strip() for p in _cur.split(",") if p.strip()]
    for _host in ("localhost", "127.0.0.1"):
        if _host not in _parts:
            _parts.append(_host)
    os.environ[_var] = ",".join(_parts)

from browser_utils import (  # noqa: E402
    create_webdriver,
    reset_ui_overlays as _reset_ui_overlays,
    save_failure_screenshot as _save_failure_screenshot,
)
from tests.functional_modules.helpers import (  # noqa: E402
    clear_browser_auth,
    create_temp_user_via_admin,
    disable_user_via_admin,
    ui_login_via_modal,
)


@pytest.fixture(scope="function")
def admin_driver(request, _session_admin_box, base_urls):
    """Tái sử dụng phiên WebDriver Admin dùng chung toàn session và tự khôi phục nếu mất phiên."""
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
def shared_student_driver(request, _session_student_box, base_urls):
    """Tái sử dụng phiên WebDriver Học viên đã onboarding dùng chung cho các test RBAC/điều hướng nhanh."""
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


@pytest.fixture(scope="function")
def temp_student(api_client):
    """Tạo một học viên tạm qua Admin API cho test cô lập và khóa lại sau khi test xong."""
    user = create_temp_user_via_admin(api_client, role="STUDENT", full_name="Học viên Selenium")
    yield user
    disable_user_via_admin(api_client, user["id"])


@pytest.fixture(scope="function")
def student_driver(driver, base_urls, temp_student):
    """WebDriver riêng đã đăng nhập sẵn bằng học viên tạm mới (dành cho test Onboarding / Logout)."""
    clear_browser_auth(driver, base_urls["frontend"])
    ui_login_via_modal(
        driver,
        base_urls["frontend"],
        temp_student["email"],
        temp_student["password"],
    )
    return driver, temp_student

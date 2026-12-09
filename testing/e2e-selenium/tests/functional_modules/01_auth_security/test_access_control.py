import pytest
from selenium.webdriver.common.by import By
from selenium.webdriver.support.ui import WebDriverWait

from tests.functional_modules.helpers import clear_browser_auth, wait_document_ready


@pytest.mark.student
@pytest.mark.parametrize(
    "protected_path",
    [
        "/dashboard",
        "/study-plan",
        "/billing",
        "/notifications",
        "/admin/overview",
        "/admin/users",
        "/admin/settings",
        "/admin/ai-review",
        "/admin/analytics",
        "/admin/recommendation",
        "/admin/community",
        "/admin/support/reports",
    ],
)
def test_unauthenticated_user_cannot_access_protected_routes(driver, base_urls, protected_path):
    """Test tiêu cực bảo mật: khách chưa đăng nhập bị chặn hoặc chuyển hướng khỏi trang nội bộ."""
    clear_browser_auth(driver, base_urls["frontend"])
    driver.get(f"{base_urls['frontend']}{protected_path}")
    wait_document_ready(driver)

    WebDriverWait(driver, 12).until(
        lambda d: "login=true" in d.current_url
        or "/login" in d.current_url
        or "Đăng nhập" in d.find_element(By.TAG_NAME, "body").text
        or "Không có quyền" in d.find_element(By.TAG_NAME, "body").text
        or "Chưa có lộ trình học tập" in d.find_element(By.TAG_NAME, "body").text
    )
    body_text = driver.find_element(By.TAG_NAME, "body").text
    assert "Học viên đang hoạt động" not in body_text
    assert "Cấu hình hệ thống" not in body_text
    assert "Điều chỉnh chỉ tiêu hàng ngày" not in body_text


@pytest.mark.student
@pytest.mark.parametrize(
    "admin_path",
    [
        "/admin/overview",
        "/admin/users",
        "/admin/billing/subscriptions",
        "/admin/billing/transactions",
        "/admin/data/import",
        "/admin/settings",
        "/admin/ai-review",
        "/admin/analytics",
        "/admin/recommendation",
        "/admin/support/announcements",
        "/admin/support/reports",
    ],
)
def test_student_blocked_from_admin_routes(shared_student_driver, base_urls, admin_path):
    """Test tiêu cực phân quyền RBAC: học viên (STUDENT) truy cập trang /admin/** bị từ chối."""
    driver, _ = shared_student_driver
    driver.get(f"{base_urls['frontend']}{admin_path}")
    wait_document_ready(driver)

    WebDriverWait(driver, 12).until(
        lambda d: "/admin" not in d.current_url
        or "Không có quyền" in d.find_element(By.TAG_NAME, "body").text
        or "Truy cập bị từ chối" in d.find_element(By.TAG_NAME, "body").text
    )
    body = driver.find_element(By.TAG_NAME, "body").text
    assert "Học viên đang hoạt động" not in body
    assert "Quản lý giao dịch" not in body

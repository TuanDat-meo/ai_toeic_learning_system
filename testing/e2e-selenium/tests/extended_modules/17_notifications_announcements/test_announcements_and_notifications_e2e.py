import uuid
import pytest
from selenium.webdriver.common.by import By

from functional_modules.helpers import (
    api_login_as_admin,
    clear_and_type,
    clear_browser_auth,
    safe_click,
    ui_login_via_modal,
    wait_body_contains,
    wait_document_ready,
    wait_visible,
)


def _cleanup_announcement_by_marker(api_client, marker: str) -> None:
    api_login_as_admin(api_client)
    res = api_client.request("GET", "/api/admin/support/announcements")
    if res.status_code != 200:
        return
    for item in res.json() or []:
        if marker in str(item.get("title", "")):
            api_client.request("DELETE", f"/api/admin/support/announcements/{item.get('id')}")


@pytest.mark.admin
@pytest.mark.student
def test_admin_create_announcement_and_student_notifications_e2e(driver, base_urls, api_client, temp_student):
    """Test luồng Thông báo E2E: validation rỗng, Admin tạo thông báo -> Student xem & đánh dấu đã đọc -> dọn dẹp."""
    from functional_modules.helpers import get_admin_credentials

    marker = f"[E2E-TB-{uuid.uuid4().hex[:6]}]"
    title_text = f"{marker} Cập nhật ngân hàng câu hỏi mới"

    try:
        # 1. Admin đăng nhập và mở /admin/support/announcements
        clear_browser_auth(driver, base_urls["frontend"])
        admin_email, admin_pw = get_admin_credentials()
        ui_login_via_modal(driver, base_urls["frontend"], admin_email, admin_pw, expected_url_fragment="/admin")

        driver.get(f"{base_urls['frontend']}/admin/support/announcements")
        wait_document_ready(driver)

        create_btn = wait_visible(
            driver,
            (By.XPATH, "//button[contains(., 'Tạo thông báo')]"),
            timeout=15,
        )
        safe_click(driver, create_btn)
        wait_body_contains(driver, "Tạo Thông báo mới", timeout=10)

        # Test tiêu cực: bấm Tạo & Phát sóng khi để trống -> báo lỗi validate inline
        submit_modal_btn = wait_visible(
            driver,
            (By.XPATH, "//button[contains(., 'Tạo & Phát sóng') or contains(., 'Lưu thay đổi')]"),
            timeout=8,
        )
        safe_click(driver, submit_modal_btn)
        alert_el = wait_visible(driver, (By.XPATH, "//*[@role='alert']"), timeout=8)
        assert alert_el.text.strip() != ""

        # Điền đầy đủ thông báo và phát sóng
        title_input = wait_visible(driver, (By.XPATH, "//input[contains(@placeholder, 'ETS 2026')]"), timeout=8)
        summary_input = wait_visible(driver, (By.XPATH, "//input[contains(@placeholder, 'Mô tả ngắn')]"), timeout=8)
        content_input = wait_visible(driver, (By.XPATH, "//textarea[contains(@placeholder, 'Nội dung chi tiết')]"), timeout=8)

        clear_and_type(title_input, title_text)
        clear_and_type(summary_input, "Tóm tắt ngắn cho kiểm thử Selenium tự động.")
        clear_and_type(content_input, "Nội dung chi tiết thông báo kiểm thử luồng Admin -> Student.")

        safe_click(driver, submit_modal_btn)
        wait_body_contains(driver, marker, timeout=12)

        # 2. Học viên đăng nhập và kiểm tra tại /notifications
        clear_browser_auth(driver, base_urls["frontend"])
        ui_login_via_modal(
            driver,
            base_urls["frontend"],
            temp_student["email"],
            temp_student["password"],
            expected_url_fragment="/dashboard",
        )
        driver.get(f"{base_urls['frontend']}/notifications")
        wait_document_ready(driver)
        wait_body_contains(driver, marker, timeout=15)

        # Đánh dấu tất cả đã đọc nếu nút hiện diện
        mark_read_btns = driver.find_elements(By.XPATH, "//button[contains(., 'Đánh dấu tất cả đã đọc')]")
        if mark_read_btns:
            safe_click(driver, mark_read_btns[0])
    finally:
        _cleanup_announcement_by_marker(api_client, marker)


@pytest.mark.admin
def test_admin_announcements_filters_and_unmatched_search(admin_driver, base_urls):
    """Test tích cực + tiêu cực Admin Thông báo: lọc trạng thái và tìm kiếm tiêu đề không tồn tại."""
    driver = admin_driver
    driver.get(f"{base_urls['frontend']}/admin/support/announcements")
    wait_document_ready(driver)
    wait_body_contains(driver, "Thông báo", timeout=15)

    for label in ("Đang phát sóng", "Bản nháp", "Tất cả"):
        btns = driver.find_elements(By.XPATH, f"//button[contains(., '{label}')]")
        if btns:
            safe_click(driver, btns[0])

    search_inputs = driver.find_elements(By.XPATH, "//main//input[(contains(@placeholder, 'Tìm') or @type='search') and not(@id='admin-search')]")
    if search_inputs:
        clear_and_type(search_inputs[0], "E2E_ANNOUNCE_NONE_99999")
        clear_and_type(search_inputs[0], "")


@pytest.mark.student
def test_student_notifications_tabs_and_filter_controls(student_driver, base_urls):
    """Kiểm tra trang /notifications của học viên: chuyển tab Thông báo hệ thống / Phản hồi & Đề xuất của tôi."""
    driver, _ = student_driver
    driver.get(f"{base_urls['frontend']}/notifications")
    wait_document_ready(driver)
    wait_body_contains(driver, "Thông báo hệ thống", timeout=15)

    reports_tab = wait_visible(driver, (By.XPATH, "//button[contains(., 'Phản hồi & Đề xuất của tôi')]"), timeout=10)
    safe_click(driver, reports_tab)
    wait_visible(driver, (By.TAG_NAME, "main"), timeout=10)

    ann_tab = wait_visible(driver, (By.XPATH, "//button[contains(., 'Thông báo hệ thống')]"), timeout=10)
    safe_click(driver, ann_tab)
    for pill in ("Chưa đọc", "Tất cả"):
        btns = driver.find_elements(By.XPATH, f"//button[normalize-space()='{pill}']")
        if btns:
            safe_click(driver, btns[0])

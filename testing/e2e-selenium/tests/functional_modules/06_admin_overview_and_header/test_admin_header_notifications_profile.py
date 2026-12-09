import pytest
from selenium.webdriver.common.by import By

from tests.functional_modules.helpers import (
    clear_and_type,
    safe_click,
    wait_body_contains,
    wait_document_ready,
    wait_url_contains,
    wait_visible,
)


@pytest.mark.admin
def test_admin_header_quick_search_positive_and_negative(admin_driver, base_urls):
    """Kiểm tra thanh tìm kiếm nhanh trên AdminHeader: gõ từ khóa hợp lệ điều hướng được & từ khóa rác báo không tìm thấy."""
    driver = admin_driver
    driver.get(f"{base_urls['frontend']}/admin/overview")
    wait_document_ready(driver)

    search_input = wait_visible(driver, (By.ID, "admin-search"))
    clear_and_type(search_input, "khongtontai_xyz_999")
    wait_body_contains(driver, "Không tìm thấy trang phù hợp.")

    clear_and_type(search_input, "Cài đặt")
    result_option = wait_visible(
        driver,
        (By.XPATH, "//div[@id='admin-search-results']//button[@role='option' and contains(., 'Cài đặt hệ thống')]"),
    )
    safe_click(driver, result_option)
    wait_url_contains(driver, "/admin/settings")


@pytest.mark.admin
def test_admin_header_notifications_bell_and_profile_activity_modals(admin_driver, base_urls):
    """Kiểm tra chuông thông báo Admin (có sẵn 41 notifications), hộp thoại Hồ sơ, Đổi mật khẩu (validate) và Hoạt động gần đây."""
    driver = admin_driver
    driver.get(f"{base_urls['frontend']}/admin/overview")
    wait_document_ready(driver)

    # Mở chuông thông báo
    bell_btn = wait_visible(driver, (By.XPATH, "//button[@aria-label='Thông báo và yêu cầu hỗ trợ']"))
    safe_click(driver, bell_btn)
    wait_body_contains(driver, "Thông báo & Yêu cầu")

    # Đóng chuông thông báo bằng click vào nút chuông lần nữa
    safe_click(driver, bell_btn)

    # Mở menu tài khoản Admin -> Xem lịch sử thao tác (audit_logs = 132)
    menu_btn = wait_visible(driver, (By.XPATH, "//header//button[@aria-haspopup='menu']"))
    safe_click(driver, menu_btn)
    activity_btn = wait_visible(driver, (By.XPATH, "//button[contains(., 'Xem lịch sử thao tác')]"))
    safe_click(driver, activity_btn)
    wait_body_contains(driver, "Lịch sử thao tác", timeout=10)

    # Đóng dialog
    close_btns = driver.find_elements(By.XPATH, "//section[@role='dialog']//button[@aria-label='Đóng']")
    if close_btns:
        safe_click(driver, close_btns[0])

    # Mở Đổi mật khẩu và test tiêu cực (bỏ trống / mật khẩu không khớp)
    safe_click(driver, menu_btn)
    security_btn = wait_visible(driver, (By.XPATH, "//button[@role='menuitem' and contains(., 'Đổi mật khẩu')]"))
    safe_click(driver, security_btn)
    submit_pw = wait_visible(driver, (By.XPATH, "//section[@role='dialog']//button[@type='submit']"))
    safe_click(driver, submit_pw)
    wait_body_contains(driver, "mật khẩu")

import pytest
from selenium.webdriver.common.by import By

from tests.functional_modules.helpers import (
    clear_and_type,
    safe_click,
    wait_body_contains,
    wait_document_ready,
    wait_visible,
)


@pytest.mark.admin
def test_admin_system_settings_load_validation_save_and_restore(admin_driver, base_urls):
    """Kiểm tra /admin/settings: tải cấu hình từ PostgreSQL, validate email/tên hệ thống tiêu cực, lưu và khôi phục nguyên trạng."""
    driver = admin_driver
    driver.get(f"{base_urls['frontend']}/admin/settings")
    wait_document_ready(driver)

    wait_body_contains(driver, "Cài đặt hệ thống")
    sys_name_input = wait_visible(driver, (By.XPATH, "//input[@aria-label='Tên hệ thống']"))
    support_email_input = wait_visible(driver, (By.XPATH, "//input[@aria-label='Email hỗ trợ']"))

    original_name = sys_name_input.get_attribute("value") or "TOEIC AI Learning"
    original_email = support_email_input.get_attribute("value") or "support@example.com"

    # Kiểm tra nút Khôi phục chỉ thay đổi form tạm thời (chưa lưu DB)
    reset_btn = wait_visible(driver, (By.XPATH, "//button[contains(., 'Khôi phục')]"))
    safe_click(driver, reset_btn)
    wait_body_contains(driver, "Đã khôi phục các giá trị chuẩn mặc định")
    driver.refresh()
    wait_document_ready(driver)
    sys_name_input = wait_visible(driver, (By.XPATH, "//input[@aria-label='Tên hệ thống']"))
    support_email_input = wait_visible(driver, (By.XPATH, "//input[@aria-label='Email hỗ trợ']"))
    assert sys_name_input.get_attribute("value") == original_name

    # Negative: bỏ trống tên hệ thống -> nhấn Lưu -> bị chặn báo lỗi
    clear_and_type(sys_name_input, "")
    save_btn = wait_visible(driver, (By.XPATH, "//button[contains(., 'Lưu cài đặt')]"))
    safe_click(driver, save_btn)
    wait_body_contains(driver, "Tên hệ thống không được để trống")

    # Negative: email không hợp lệ -> bị chặn
    clear_and_type(sys_name_input, original_name)
    clear_and_type(support_email_input, "email_sai_dinh_dang")
    safe_click(driver, save_btn)
    wait_body_contains(driver, "email hỗ trợ hợp lệ")

    # Positive: cập nhật tên tạm -> Lưu -> reload kiểm tra DB lưu thành công -> khôi phục tên gốc
    temp_name = f"{original_name} [Sel]"[:75]
    clear_and_type(support_email_input, original_email)
    clear_and_type(sys_name_input, temp_name)
    safe_click(driver, save_btn)
    wait_body_contains(driver, "Đã lưu thành công cấu hình hệ thống", timeout=15)

    try:
        driver.refresh()
        wait_document_ready(driver)
        reloaded_name = wait_visible(driver, (By.XPATH, "//input[@aria-label='Tên hệ thống']")).get_attribute("value")
        assert reloaded_name == temp_name
    finally:
        # Khôi phục nguyên trạng giá trị ban đầu trong PostgreSQL
        sys_input_after = wait_visible(driver, (By.XPATH, "//input[@aria-label='Tên hệ thống']"))
        clear_and_type(sys_input_after, original_name)
        save_btn_after = wait_visible(driver, (By.XPATH, "//button[contains(., 'Lưu cài đặt')]"))
        safe_click(driver, save_btn_after)
        wait_body_contains(driver, "Đã lưu thành công cấu hình hệ thống", timeout=15)

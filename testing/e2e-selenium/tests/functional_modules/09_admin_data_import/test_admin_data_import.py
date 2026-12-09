import pytest
from selenium.webdriver.common.by import By

from tests.functional_modules.helpers import (
    safe_click,
    wait_body_contains,
    wait_document_ready,
    wait_invisible,
    wait_visible,
)


@pytest.mark.admin
def test_admin_data_import_modal_and_negative_invalid_file(admin_driver, base_urls, tmp_path):
    """Kiểm tra màn hình Hệ thống / Dữ liệu (/admin/data/import): mở form Tạo lượt nhập, khóa nút xử lý khi chưa có file, từ chối file rỗng/sai nội dung."""
    driver = admin_driver
    driver.get(f"{base_urls['frontend']}/admin/data/import")
    wait_document_ready(driver)

    wait_body_contains(driver, "Nhập và publish nội dung")

    # Mở dialog Tạo lượt nhập
    open_modal_btn = wait_visible(driver, (By.XPATH, "//button[contains(., 'Tạo lượt nhập')]"))
    safe_click(driver, open_modal_btn)
    wait_visible(driver, (By.ID, "create-import-title"))
    wait_body_contains(driver, "Mẫu JSON")
    wait_body_contains(driver, "Mẫu Excel (.xlsx)")

    # Negative 1: Chưa chọn file -> nút xử lý cuối dialog bị disabled
    process_btn = wait_visible(
        driver,
        (By.XPATH, "//section[@role='dialog']//button[contains(@class, 'bg-blue-600')][last()]"),
    )
    assert process_btn.get_attribute("disabled") is not None

    # Negative 2: Tải lên file .bin không hợp lệ -> hệ thống từ chối an toàn và báo lỗi
    bad_file = tmp_path / "invalid_payload.bin"
    bad_file.write_bytes(b"\x00\x01\x02\x03not_valid_content")
    file_input = driver.find_element(By.XPATH, "//section[@role='dialog']//input[@type='file']")
    file_input.send_keys(str(bad_file))

    wait_body_contains(driver, "invalid_payload.bin")
    safe_click(driver, process_btn)
    wait_visible(driver, (By.XPATH, "//section[@role='dialog']//div[@role='alert']"), timeout=15)

    # Đóng dialog sạch sẽ
    close_btn = wait_visible(driver, (By.XPATH, "//button[@aria-label='Đóng biểu mẫu nhập']"))
    safe_click(driver, close_btn)
    wait_invisible(driver, (By.ID, "create-import-title"))

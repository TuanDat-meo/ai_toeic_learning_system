import pytest
from selenium.webdriver.common.by import By
from selenium.webdriver.common.keys import Keys
from selenium.webdriver.support.ui import Select, WebDriverWait

from tests.functional_modules.helpers import (
    clear_and_type,
    safe_click,
    wait_body_contains,
    wait_document_ready,
    wait_invisible,
    wait_visible,
)


@pytest.mark.admin
def test_admin_transactions_summary_filters_and_receipt_modal(admin_driver, base_urls):
    """Kiểm tra /admin/billing/transactions: bộ lọc trạng thái, cổng thanh toán, tìm kiếm tiêu cực và mở/đóng hóa đơn (khi có dữ liệu)."""
    driver = admin_driver
    driver.get(f"{base_urls['frontend']}/admin/billing/transactions")
    wait_document_ready(driver)

    wait_body_contains(driver, "Quản lý giao dịch")
    wait_body_contains(driver, "Đã thu thành công")
    WebDriverWait(driver, 15).until(
        lambda d: "Đang tải..." not in d.find_element(By.TAG_NAME, "main").text
    )

    has_transactions = len(driver.find_elements(By.XPATH, "//button[@title='Xem hóa đơn chi tiết']")) > 0

    # Lọc theo Thành công -> Tất cả
    safe_click(driver, (By.XPATH, "//nav[@aria-label='Lọc theo trạng thái giao dịch']//button[contains(., 'Thành công')]"))
    safe_click(driver, (By.XPATH, "//nav[@aria-label='Lọc theo trạng thái giao dịch']//button[contains(., 'Tất cả')]"))

    # Tìm kiếm tiêu cực trong ô tìm kiếm của bảng giao dịch (tránh nhầm #admin-search trên header)
    search_input = wait_visible(
        driver,
        (By.XPATH, "//main//input[@placeholder='Tìm mã GD, đơn hàng, nội dung CK, học viên...']"),
    )
    clear_and_type(search_input, "TX_KHONG_TON_TAI_999")
    if has_transactions:
        wait_body_contains(driver, "Không tìm thấy giao dịch phù hợp")
        clear_btn = wait_visible(driver, (By.XPATH, "//button[contains(., 'Xóa bộ lọc')]"))
        safe_click(driver, clear_btn)
    else:
        wait_body_contains(driver, "Chưa có giao dịch nào")
        clear_and_type(search_input, "")

    # Lọc theo cổng thanh toán VietQR -> Tất cả
    method_select = Select(driver.find_element(By.XPATH, "//select[option[@value='BANK_TRANSFER']]"))
    method_select.select_by_value("BANK_TRANSFER")
    method_select.select_by_value("ALL")

    if has_transactions:
        # Mở chi tiết hóa đơn giao dịch đầu tiên & đóng bằng Escape
        receipt_btns = driver.find_elements(By.XPATH, "//button[@title='Xem hóa đơn chi tiết']")
        assert len(receipt_btns) > 0
        safe_click(driver, receipt_btns[0])

        dialog = wait_visible(driver, (By.XPATH, "//div[@role='dialog' and @aria-labelledby='transaction-receipt-title']"))
        assert dialog.is_displayed()
        wait_body_contains(driver, "Mã giao dịch:")

        driver.switch_to.active_element.send_keys(Keys.ESCAPE)
        wait_invisible(driver, (By.XPATH, "//div[@role='dialog' and @aria-labelledby='transaction-receipt-title']"))

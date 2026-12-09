import pytest
from selenium.webdriver.common.by import By

from tests.functional_modules.helpers import (
    safe_click,
    wait_body_contains,
    wait_document_ready,
    wait_visible,
)


@pytest.mark.student
def test_student_billing_plans_checkout_qr_and_history_tabs(student_driver, base_urls):
    """Kiểm tra /billing: hiển thị gói đang phát hành, tạo đơn thanh toán QR, chuyển tab Thanh toán & Lịch sử."""
    driver, _ = student_driver
    driver.get(f"{base_urls['frontend']}/billing")
    wait_document_ready(driver)

    wait_body_contains(driver, "Gói học & thanh toán")
    wait_body_contains(driver, "Các gói học đang phát hành")

    # Mở tab Lịch sử thanh toán
    history_tab = wait_visible(driver, (By.XPATH, "//nav[@aria-label='Gói học và thanh toán']//button[contains(., 'Lịch sử thanh toán')]"))
    safe_click(driver, history_tab)
    wait_body_contains(driver, "Lịch sử")

    # Quay lại tab Gói học hiện tại và chọn một gói trả phí (PRO / PREMIUM / có nút Chọn gói)
    plans_tab = wait_visible(driver, (By.XPATH, "//nav[@aria-label='Gói học và thanh toán']//button[contains(., 'Gói học hiện tại')]"))
    safe_click(driver, plans_tab)
    wait_body_contains(driver, "Các gói học đang phát hành")

    choose_buttons = driver.find_elements(
        By.XPATH,
        "//button[contains(., 'Chọn gói') or contains(., 'Nâng cấp') or contains(., 'Đăng ký')]",
    )
    if choose_buttons:
        safe_click(driver, choose_buttons[0])
        wait_body_contains(driver, "Xác nhận lựa chọn")
        wait_body_contains(driver, "Quyền lợi trong gói")

        # Tạo đơn thanh toán VietQR nếu có nút Tạo mã / Xác nhận tạo đơn
        create_order_btns = driver.find_elements(
            By.XPATH,
            "//button[contains(., 'Tạo mã thanh toán') or contains(., 'Tạo đơn') or contains(., 'Thanh toán ngay')]",
        )
        if create_order_btns:
            safe_click(driver, create_order_btns[0])
            wait_body_contains(driver, "VietQR", timeout=15)

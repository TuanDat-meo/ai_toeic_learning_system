import pytest
from selenium.webdriver.common.by import By

from tests.functional_modules.helpers import (
    clear_and_type,
    clear_browser_auth,
    safe_click,
    wait_body_contains,
    wait_document_ready,
    wait_visible,
)


@pytest.mark.student
def test_forgot_password_step1_validation_and_back_navigation(driver, base_urls):
    """Test tiêu cực & UI wizard /forgot-password: kiểm tra validate email trống và email sai định dạng."""
    clear_browser_auth(driver, base_urls["frontend"])
    driver.get(f"{base_urls['frontend']}/forgot-password")
    wait_document_ready(driver)

    wait_body_contains(driver, "Quên mật khẩu?")
    submit_btn = wait_visible(driver, (By.XPATH, "//form//button[@type='submit']"))
    safe_click(driver, submit_btn)
    assert "Vui lòng nhập địa chỉ email" in wait_visible(driver, (By.ID, "reset-email-error")).text

    email_input = driver.find_element(By.ID, "reset-email")
    clear_and_type(email_input, "khong-phai-email")
    safe_click(driver, submit_btn)
    assert "Email không hợp lệ" in wait_visible(driver, (By.ID, "reset-email-error")).text

    back_link = wait_visible(driver, (By.XPATH, "//a[contains(., 'Quay lại đăng nhập')]"))
    safe_click(driver, back_link)
    wait_visible(driver, (By.ID, "login-modal-email"))


@pytest.mark.student
def test_forgot_password_step2_otp_validation_if_mail_enabled(driver, base_urls, temp_student):
    """Gửi OTP hợp lệ và kiểm tra validate bước 2 nếu mail server khả dụng; nếu SMTP bị chặn vẫn hiển thị thông báo an toàn."""
    clear_browser_auth(driver, base_urls["frontend"])
    driver.get(f"{base_urls['frontend']}/forgot-password")
    wait_document_ready(driver)

    clear_and_type(wait_visible(driver, (By.ID, "reset-email")), temp_student["email"])
    safe_click(driver, (By.XPATH, "//form//button[@type='submit']"))

    from selenium.webdriver.support.ui import WebDriverWait

    WebDriverWait(driver, 20).until(
        lambda d: "Nhập mã xác thực OTP" in d.find_element(By.TAG_NAME, "body").text
        or len(d.find_elements(By.XPATH, "//div[contains(@class, 'text-error')]")) > 0
    )

    if "Nhập mã xác thực OTP" in driver.find_element(By.TAG_NAME, "body").text:
        otp_submit = wait_visible(driver, (By.XPATH, "//form//button[@type='submit']"))
        safe_click(driver, otp_submit)
        wait_body_contains(driver, "6 chữ số")


@pytest.mark.student
def test_forgot_password_negative_whitespace_and_special_chars_email(driver, base_urls):
    """Test tiêu cực: nhập email chứa khoảng trắng hoặc ký tự lỗi vào /forgot-password bị báo lỗi hợp lệ."""
    clear_browser_auth(driver, base_urls["frontend"])
    driver.get(f"{base_urls['frontend']}/forgot-password")
    wait_document_ready(driver)

    email_input = wait_visible(driver, (By.ID, "reset-email"))
    clear_and_type(email_input, "user name@invalid")
    safe_click(driver, (By.XPATH, "//form//button[@type='submit']"))
    assert "Email không hợp lệ" in wait_visible(driver, (By.ID, "reset-email-error")).text

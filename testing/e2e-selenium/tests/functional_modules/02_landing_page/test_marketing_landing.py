import pytest
from selenium.webdriver.common.by import By
from selenium.webdriver.common.keys import Keys

from tests.functional_modules.helpers import (
    clear_browser_auth,
    safe_click,
    wait_body_contains,
    wait_document_ready,
    wait_invisible,
    wait_url_contains,
    wait_visible,
)


@pytest.mark.student
def test_landing_page_loads_real_plans_and_roadmap(driver, base_urls):
    """Kiểm tra trang chủ (/) tải đầy đủ hero, lộ trình 3 bước và danh sách gói học từ API thật."""
    clear_browser_auth(driver, base_urls["frontend"])
    driver.get(f"{base_urls['frontend']}/")
    wait_document_ready(driver)

    wait_body_contains(driver, "Đánh giá đầu vào")
    wait_body_contains(driver, "Nhận lộ trình riêng")
    wait_body_contains(driver, "Theo dõi tiến bộ")

    # Kiểm tra có hiển thị ít nhất 1 gói học thật từ subscription_plans (VND hoặc Miễn phí)
    wait_body_contains(driver, "Free")


@pytest.mark.student
def test_landing_login_modal_open_close_and_register_link(driver, base_urls):
    """Kiểm tra mở/đóng Login Modal bằng nút X và phím Escape, và chuyển hướng Đăng ký học."""
    clear_browser_auth(driver, base_urls["frontend"])
    driver.get(f"{base_urls['frontend']}/")
    wait_document_ready(driver)

    login_btn = wait_visible(driver, (By.XPATH, "//header//button[contains(., 'Đăng nhập')]"))
    safe_click(driver, login_btn)
    dialog = wait_visible(driver, (By.XPATH, "//div[@role='dialog' and @aria-labelledby='login-modal-title']"))
    assert dialog.is_displayed()

    # Đóng bằng nút X
    close_btn = wait_visible(driver, (By.XPATH, "//button[@aria-label='Đóng cửa sổ đăng nhập']"))
    safe_click(driver, close_btn)
    wait_invisible(driver, (By.XPATH, "//div[@role='dialog' and @aria-labelledby='login-modal-title']"))

    # Mở lại rồi đóng bằng Escape
    safe_click(driver, login_btn)
    wait_visible(driver, (By.XPATH, "//div[@role='dialog' and @aria-labelledby='login-modal-title']"))
    driver.switch_to.active_element.send_keys(Keys.ESCAPE)
    wait_invisible(driver, (By.XPATH, "//div[@role='dialog' and @aria-labelledby='login-modal-title']"))

    # Nhấn Đăng ký học chuyển sang /register
    reg_link = wait_visible(driver, (By.XPATH, "//header//a[@href='/register']"))
    safe_click(driver, reg_link)
    wait_url_contains(driver, "/register")


@pytest.mark.student
def test_landing_login_modal_forgot_password_link(driver, base_urls):
    """Kiểm tra từ Login Modal trên trang chủ bấm 'Quên mật khẩu?' chuyển đúng tới /forgot-password."""
    clear_browser_auth(driver, base_urls["frontend"])
    driver.get(f"{base_urls['frontend']}/")
    wait_document_ready(driver)

    login_btn = wait_visible(driver, (By.XPATH, "//header//button[contains(., 'Đăng nhập')]"))
    safe_click(driver, login_btn)
    wait_visible(driver, (By.XPATH, "//div[@role='dialog' and @aria-labelledby='login-modal-title']"))

    forgot_link = wait_visible(driver, (By.XPATH, "//div[@role='dialog']//a[@href='/forgot-password']"))
    safe_click(driver, forgot_link)
    wait_url_contains(driver, "/forgot-password")
    wait_body_contains(driver, "Quên mật khẩu?")


@pytest.mark.student
def test_landing_primary_cta_buttons_and_footer_links(driver, base_urls):
    """Kiểm tra nút CTA chính và liên kết điều hướng trên trang giới thiệu (/)."""
    clear_browser_auth(driver, base_urls["frontend"])
    driver.get(f"{base_urls['frontend']}/")
    wait_document_ready(driver)

    cta_links = driver.find_elements(By.XPATH, "//main//a[@href='/register']")
    assert len(cta_links) >= 1
    assert driver.find_element(By.TAG_NAME, "footer").is_displayed()

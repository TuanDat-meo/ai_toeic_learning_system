import pytest
from selenium.webdriver.common.by import By
from selenium.webdriver.support.ui import WebDriverWait

from tests.functional_modules.helpers import (
    clear_and_type,
    clear_browser_auth,
    create_temp_user_via_admin,
    disable_user_via_admin,
    get_admin_credentials,
    safe_click,
    ui_login_via_modal,
    wait_document_ready,
    wait_url_contains,
    wait_visible,
)


@pytest.mark.student
def test_login_redirect_and_password_visibility_toggle(driver, base_urls):
    """Kiểm tra /login chuyển hướng mở modal đăng nhập và nút ẩn/hiện mật khẩu."""
    clear_browser_auth(driver, base_urls["frontend"])
    driver.get(f"{base_urls['frontend']}/login")
    wait_url_contains(driver, "login=true")

    pw_input = wait_visible(driver, (By.ID, "login-modal-password"))
    assert pw_input.get_attribute("type") == "password"

    clear_and_type(pw_input, "TestPass@123")
    toggle_btn = wait_visible(driver, (By.XPATH, "//button[@aria-label='Hiện mật khẩu']"))
    safe_click(driver, toggle_btn)
    assert pw_input.get_attribute("type") == "text"

    hide_btn = wait_visible(driver, (By.XPATH, "//button[@aria-label='Ẩn mật khẩu']"))
    safe_click(driver, hide_btn)
    assert pw_input.get_attribute("type") == "password"


@pytest.mark.student
def test_login_negative_empty_and_invalid_email(driver, base_urls):
    """Test tiêu cực: bỏ trống trường hoặc nhập email sai định dạng trên form đăng nhập."""
    clear_browser_auth(driver, base_urls["frontend"])
    driver.get(f"{base_urls['frontend']}/?login=true")
    wait_document_ready(driver)

    submit_btn = wait_visible(driver, (By.XPATH, "//div[@role='dialog']//button[@type='submit']"))
    safe_click(driver, submit_btn)

    email_err = wait_visible(driver, (By.ID, "login-modal-email-error"))
    pw_err = wait_visible(driver, (By.ID, "login-modal-password-error"))
    assert "Vui lòng nhập địa chỉ email" in email_err.text
    assert "Vui lòng nhập mật khẩu" in pw_err.text

    email_input = driver.find_element(By.ID, "login-modal-email")
    clear_and_type(email_input, "email-khong-hop-le")
    safe_click(driver, submit_btn)
    email_err = wait_visible(driver, (By.ID, "login-modal-email-error"))
    assert "Email không hợp lệ" in email_err.text


@pytest.mark.student
def test_login_negative_wrong_password_and_sqli_payload(driver, base_urls):
    """Test tiêu cực: đăng nhập sai mật khẩu hoặc payload SQL injection đều bị từ chối."""
    clear_browser_auth(driver, base_urls["frontend"])
    admin_email, _ = get_admin_credentials()
    driver.get(f"{base_urls['frontend']}/?login=true")
    wait_document_ready(driver)

    email_input = wait_visible(driver, (By.ID, "login-modal-email"))
    pw_input = wait_visible(driver, (By.ID, "login-modal-password"))
    submit_btn = driver.find_element(By.XPATH, "//div[@role='dialog']//button[@type='submit']")

    clear_and_type(email_input, admin_email)
    clear_and_type(pw_input, "SaiMatKhau!999")
    safe_click(driver, submit_btn)

    alert_box = wait_visible(driver, (By.XPATH, "//div[@role='dialog']//div[@role='alert']"))
    assert len(alert_box.text.strip()) > 0
    assert "/admin" not in driver.current_url

    # SQLi có khoảng trắng bị validate client (#login-modal-email-error), còn SQLi hợp lệ format bị backend từ chối
    clear_and_type(email_input, "admin' OR '1'='1@test.local")
    clear_and_type(pw_input, "' OR '1'='1")
    safe_click(driver, submit_btn)
    assert "Email không hợp lệ" in wait_visible(driver, (By.ID, "login-modal-email-error")).text

    clear_and_type(email_input, "admin'--@test.local")
    clear_and_type(pw_input, "' OR '1'='1")
    safe_click(driver, submit_btn)
    alert_box = wait_visible(driver, (By.XPATH, "//div[@role='dialog']//div[@role='alert']"))
    assert len(alert_box.text.strip()) > 0


@pytest.mark.student
def test_login_negative_disabled_account_blocked(driver, base_urls, api_client):
    """Test tiêu cực: tài khoản đã bị khóa (DISABLED) không thể đăng nhập."""
    user = create_temp_user_via_admin(api_client, role="STUDENT", full_name="Locked Selenium")
    disable_user_via_admin(api_client, user["id"])

    clear_browser_auth(driver, base_urls["frontend"])
    driver.get(f"{base_urls['frontend']}/?login=true")
    wait_document_ready(driver)

    clear_and_type(wait_visible(driver, (By.ID, "login-modal-email")), user["email"])
    clear_and_type(wait_visible(driver, (By.ID, "login-modal-password")), user["password"])
    safe_click(driver, (By.XPATH, "//div[@role='dialog']//button[@type='submit']"))

    alert_box = wait_visible(driver, (By.XPATH, "//div[@role='dialog']//div[@role='alert']"))
    assert len(alert_box.text.strip()) > 0
    assert "/dashboard" not in driver.current_url


@pytest.mark.admin
def test_login_admin_success_and_logout(driver, base_urls):
    """Test tích cực: Admin đăng nhập thành công vào /admin/overview và đăng xuất sạch sẽ."""
    clear_browser_auth(driver, base_urls["frontend"])
    email, password = get_admin_credentials()
    ui_login_via_modal(
        driver,
        base_urls["frontend"],
        email,
        password,
        expected_url_fragment="/admin",
    )
    assert "/admin" in driver.current_url

    menu_btn = wait_visible(driver, (By.XPATH, "//header//button[@aria-haspopup='menu']"))
    safe_click(driver, menu_btn)
    logout_btn = wait_visible(driver, (By.XPATH, "//button[contains(., 'Đăng xuất') and not(contains(., 'tất cả'))]"))
    safe_click(driver, logout_btn)

    WebDriverWait(driver, 15).until(lambda d: "login=true" in d.current_url or "/login" in d.current_url)


@pytest.mark.student
def test_login_student_success_redirects_to_student_workspace(driver, base_urls, temp_student):
    """Test tích cực: Học viên đăng nhập thành công chuyển tới /onboarding hoặc /dashboard."""
    clear_browser_auth(driver, base_urls["frontend"])
    ui_login_via_modal(driver, base_urls["frontend"], temp_student["email"], temp_student["password"])
    WebDriverWait(driver, 15).until(
        lambda d: "/onboarding" in d.current_url or "/dashboard" in d.current_url
    )


@pytest.mark.student
def test_google_oauth_callback_error_displays_modal(driver, base_urls):
    """Test tiêu cực: Google OAuth callback trả về error sẽ quay về trang chủ và hiện thông báo lỗi."""
    clear_browser_auth(driver, base_urls["frontend"])
    driver.get(f"{base_urls['frontend']}/auth/google/callback?error=access_denied")
    wait_document_ready(driver)
    WebDriverWait(driver, 15).until(
        lambda d: "authError=" in d.current_url
        or len(d.find_elements(By.XPATH, "//div[@role='dialog']")) > 0
    )

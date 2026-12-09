import uuid

import pytest
from selenium.webdriver.common.by import By

from tests.functional_modules.helpers import (
    api_login_as_admin,
    clear_and_type,
    clear_browser_auth,
    disable_user_via_admin,
    get_admin_credentials,
    safe_click,
    wait_body_contains,
    wait_document_ready,
    wait_visible,
)


@pytest.mark.student
def test_register_negative_client_validations_and_password_strength(driver, base_urls):
    """Test tiêu cực + kiểm tra thanh độ mạnh mật khẩu trên trang /register."""
    clear_browser_auth(driver, base_urls["frontend"])
    driver.get(f"{base_urls['frontend']}/register")
    wait_document_ready(driver)

    submit_btn = wait_visible(driver, (By.XPATH, "//form//button[@type='submit']"))
    safe_click(driver, submit_btn)

    assert "Vui lòng nhập họ và tên" in wait_visible(driver, (By.ID, "reg-name-error")).text
    assert "Vui lòng nhập địa chỉ email" in wait_visible(driver, (By.ID, "reg-email-error")).text
    assert "Vui lòng nhập mật khẩu" in wait_visible(driver, (By.ID, "reg-password-error")).text
    assert "Vui lòng nhập lại mật khẩu" in wait_visible(driver, (By.ID, "reg-confirm-error")).text
    assert "Điều khoản dịch vụ" in wait_visible(driver, (By.ID, "reg-agreed-error")).text

    clear_and_type(driver.find_element(By.ID, "reg-name"), "A")
    clear_and_type(driver.find_element(By.ID, "reg-email"), "sai-email")
    clear_and_type(driver.find_element(By.ID, "reg-password"), "weakpass")
    wait_body_contains(driver, "Độ mạnh:")
    clear_and_type(driver.find_element(By.ID, "reg-password"), "Strong@1234")
    wait_body_contains(driver, "Mạnh")
    clear_and_type(driver.find_element(By.ID, "reg-confirm"), "KhacMatKhau@1")
    wait_body_contains(driver, "Mật khẩu nhập lại chưa trùng khớp")

    safe_click(driver, submit_btn)
    assert "ít nhất 2 ký tự" in wait_visible(driver, (By.ID, "reg-name-error")).text
    assert "Email không hợp lệ" in wait_visible(driver, (By.ID, "reg-email-error")).text
    assert "chưa trùng khớp" in wait_visible(driver, (By.ID, "reg-confirm-error")).text


@pytest.mark.student
def test_register_negative_duplicate_email_rejected(driver, base_urls):
    """Test tiêu cực: đăng ký trùng email đã tồn tại trên hệ thống bị từ chối."""
    clear_browser_auth(driver, base_urls["frontend"])
    existing_email, _ = get_admin_credentials()
    driver.get(f"{base_urls['frontend']}/register")
    wait_document_ready(driver)

    clear_and_type(wait_visible(driver, (By.ID, "reg-name")), "Người Dùng Trùng Email")
    clear_and_type(driver.find_element(By.ID, "reg-email"), existing_email)
    clear_and_type(driver.find_element(By.ID, "reg-password"), "Strong@1234")
    clear_and_type(driver.find_element(By.ID, "reg-confirm"), "Strong@1234")
    safe_click(driver, driver.find_element(By.ID, "reg-agreed"))
    safe_click(driver, driver.find_element(By.XPATH, "//form//button[@type='submit']"))

    wait_body_contains(driver, "email", timeout=10)
    assert not driver.find_elements(By.XPATH, "//h3[contains(., 'Đăng ký thành công!')]")


@pytest.mark.student
def test_register_positive_creates_student_and_cleans_up(driver, base_urls, api_client):
    """Test tích cực: đăng ký tài khoản học viên mới thành công và dọn dẹp sau test."""
    clear_browser_auth(driver, base_urls["frontend"])
    unique_email = f"e2e.reg.{uuid.uuid4().hex[:10]}@test.local"
    driver.get(f"{base_urls['frontend']}/register")
    wait_document_ready(driver)

    created_user_id = None
    try:
        clear_and_type(wait_visible(driver, (By.ID, "reg-name")), "Học Viên Mới E2E")
        clear_and_type(driver.find_element(By.ID, "reg-email"), unique_email)
        clear_and_type(driver.find_element(By.ID, "reg-password"), "Strong@1234")
        clear_and_type(driver.find_element(By.ID, "reg-confirm"), "Strong@1234")
        safe_click(driver, driver.find_element(By.ID, "reg-agreed"))
        safe_click(driver, driver.find_element(By.XPATH, "//form//button[@type='submit']"))

        success_heading = wait_visible(driver, (By.XPATH, "//h3[contains(., 'Đăng ký thành công!')]"), timeout=15)
        assert success_heading.is_displayed()
        assert wait_visible(driver, (By.XPATH, "//button[contains(., 'Đăng nhập ngay')]")).is_displayed()

        api_login_as_admin(api_client)
        users_res = api_client.request("GET", "/api/admin/users")
        if users_res.status_code == 200:
            matched = next((u for u in users_res.json() if u["email"].lower() == unique_email.lower()), None)
            assert matched is not None
            created_user_id = matched["id"]
    finally:
        if created_user_id:
            disable_user_via_admin(api_client, created_user_id)


@pytest.mark.student
def test_register_negative_unchecked_terms_blocks_valid_form(driver, base_urls):
    """Test tiêu cực: điền đủ họ tên/email/mật khẩu nhưng không tick Điều khoản dịch vụ vẫn bị chặn."""
    clear_browser_auth(driver, base_urls["frontend"])
    driver.get(f"{base_urls['frontend']}/register")
    wait_document_ready(driver)

    clear_and_type(wait_visible(driver, (By.ID, "reg-name")), "Kiểm Tra Điều Khoản")
    clear_and_type(driver.find_element(By.ID, "reg-email"), "e2e.terms.check@test.local")
    clear_and_type(driver.find_element(By.ID, "reg-password"), "Strong@1234")
    clear_and_type(driver.find_element(By.ID, "reg-confirm"), "Strong@1234")

    safe_click(driver, driver.find_element(By.XPATH, "//form//button[@type='submit']"))
    assert "Điều khoản dịch vụ" in wait_visible(driver, (By.ID, "reg-agreed-error")).text
    assert "/register" in driver.current_url

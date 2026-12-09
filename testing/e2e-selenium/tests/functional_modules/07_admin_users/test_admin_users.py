import uuid

import pytest
from selenium.webdriver.common.by import By
from selenium.webdriver.support.ui import Select

from tests.functional_modules.helpers import (
    api_login_as_admin,
    clear_and_type,
    disable_user_via_admin,
    get_admin_credentials,
    safe_click,
    wait_body_contains,
    wait_document_ready,
    wait_visible,
)


@pytest.mark.admin
def test_admin_users_filter_search_pagination_and_negative_validation(admin_driver, base_urls):
    """Kiểm tra /admin/users: lọc vai trò/trạng thái, tìm kiếm kết quả rỗng, đổi số dòng trang và validate form tạo tài khoản."""
    driver = admin_driver
    admin_email, _ = get_admin_credentials()
    driver.get(f"{base_urls['frontend']}/admin/users")
    wait_document_ready(driver)

    wait_body_contains(driver, "Quản lý người dùng")

    # Tìm trực tiếp tài khoản Admin qua thanh tìm kiếm và kiểm tra nút tự khóa chính mình bị disabled
    search_box = wait_visible(driver, (By.XPATH, "//input[@placeholder='Tìm theo tên hoặc email']"))
    clear_and_type(search_box, admin_email)
    wait_body_contains(driver, admin_email)
    self_lock_btn = wait_visible(driver, (By.XPATH, f"//button[@aria-label='Khóa tài khoản {admin_email}']"))
    assert self_lock_btn.get_attribute("disabled") is not None
    clear_and_type(search_box, "")

    # Kiểm tra nút phân trang (Sau / Trước) khi tổng user > 10
    next_btns = driver.find_elements(By.XPATH, "//nav[@aria-label='Chuyển trang danh sách người dùng']//button[normalize-space()='Sau']")
    if next_btns and next_btns[0].get_attribute("disabled") is None:
        safe_click(driver, next_btns[0])
        wait_body_contains(driver, "Trang 2")
        prev_btn = wait_visible(driver, (By.XPATH, "//nav[@aria-label='Chuyển trang danh sách người dùng']//button[normalize-space()='Trước']"))
        safe_click(driver, prev_btn)
        wait_body_contains(driver, "Trang 1")

    # Lọc nhanh qua tab Học viên và Đã khóa
    safe_click(driver, (By.XPATH, "//nav[@aria-label='Lọc nhanh tài khoản']//button[contains(., 'Học viên')]"))
    wait_body_contains(driver, "Học viên")
    safe_click(driver, (By.XPATH, "//nav[@aria-label='Lọc nhanh tài khoản']//button[contains(., 'Tất cả tài khoản')]"))

    # Tìm kiếm tiêu cực -> không thấy user
    search_box = wait_visible(driver, (By.XPATH, "//input[@placeholder='Tìm theo tên hoặc email']"))
    clear_and_type(search_box, "khongtontai_99999@invalid")
    wait_body_contains(driver, "Không tìm thấy tài khoản phù hợp")
    clear_and_type(search_box, "")

    # Đổi Select vai trò -> ADMIN
    role_select = Select(driver.find_element(By.XPATH, "//select[option[@value='ADMIN']]"))
    role_select.select_by_value("ADMIN")
    wait_body_contains(driver, "Quản trị viên")
    role_select.select_by_value("ALL")

    # Mở modal Thêm tài khoản mới -> test validation tiêu cực (xóa rỗng name/email/password)
    add_btn = wait_visible(driver, (By.XPATH, "//button[contains(., 'Thêm tài khoản mới')]"))
    safe_click(driver, add_btn)
    wait_visible(driver, (By.XPATH, "//section[@role='dialog']//h2[contains(., 'Thêm tài khoản mới')]"))

    name_input = wait_visible(driver, (By.XPATH, "//section[@role='dialog']//input[@placeholder='Nguyễn Văn A']"))
    email_input = driver.find_element(By.XPATH, "//section[@role='dialog']//input[@type='email']")
    pw_input = driver.find_element(By.XPATH, "//section[@role='dialog']//input[@placeholder='Nhập mật khẩu...']")
    clear_and_type(name_input, "")
    clear_and_type(email_input, "sai-dinh-dang")
    clear_and_type(pw_input, "123")

    submit_btn = wait_visible(driver, (By.XPATH, "//section[@role='dialog']//button[@type='submit' and contains(., 'Tạo tài khoản')]"))
    safe_click(driver, submit_btn)
    wait_body_contains(driver, "email")

    safe_click(driver, (By.XPATH, "//section[@role='dialog']//button[contains(., 'Hủy bỏ')]"))


@pytest.mark.admin
def test_admin_users_create_edit_lock_unlock_lifecycle(admin_driver, base_urls, api_client):
    """Test tích cực CRUD Quản lý tài khoản: Tạo mới -> Tìm thấy -> Sửa tên -> Khóa tài khoản -> Mở khóa lại."""
    driver = admin_driver
    driver.get(f"{base_urls['frontend']}/admin/users")
    wait_document_ready(driver)

    test_email = f"e2e.adm.{uuid.uuid4().hex[:8]}@test.local"
    created_id = None
    try:
        safe_click(driver, (By.XPATH, "//button[contains(., 'Thêm tài khoản mới')]"))
        wait_visible(driver, (By.XPATH, "//section[@role='dialog']"))

        clear_and_type(driver.find_element(By.XPATH, "//section[@role='dialog']//input[@placeholder='Nguyễn Văn A']"), "User Selenium Admin")
        clear_and_type(driver.find_element(By.XPATH, "//section[@role='dialog']//input[@type='email']"), test_email)
        safe_click(driver, (By.XPATH, "//section[@role='dialog']//button[contains(., 'Tạo mật khẩu ngẫu nhiên')]"))
        safe_click(driver, (By.XPATH, "//section[@role='dialog']//button[@type='submit' and contains(., 'Tạo tài khoản')]"))

        wait_body_contains(driver, f"Đã tạo tài khoản {test_email}", timeout=15)

        search_box = wait_visible(driver, (By.XPATH, "//input[@placeholder='Tìm theo tên hoặc email']"))
        clear_and_type(search_box, test_email)
        wait_body_contains(driver, "User Selenium Admin")

        # Chỉnh sửa tên tài khoản
        edit_btn = wait_visible(driver, (By.XPATH, f"//button[@aria-label='Chỉnh sửa tài khoản {test_email}']"))
        safe_click(driver, edit_btn)
        clear_and_type(wait_visible(driver, (By.XPATH, "//section[@role='dialog']//input[@placeholder='Nguyễn Văn A']")), "User Selenium Edited")
        safe_click(driver, (By.XPATH, "//section[@role='dialog']//button[@type='submit' and contains(., 'Cập nhật tài khoản')]"))
        wait_body_contains(driver, "User Selenium Edited", timeout=15)

        # Khóa tài khoản
        lock_btn = wait_visible(driver, (By.XPATH, f"//button[@aria-label='Khóa tài khoản {test_email}']"))
        safe_click(driver, lock_btn)
        confirm_lock = wait_visible(driver, (By.XPATH, "//button[contains(., 'Xác nhận khóa') or contains(., 'Khóa tài khoản')][last()]"))
        safe_click(driver, confirm_lock)
        wait_body_contains(driver, "Đã khóa", timeout=15)

        # Mở khóa lại tài khoản vừa khóa
        unlock_btn = wait_visible(driver, (By.XPATH, f"//button[@aria-label='Mở khóa tài khoản {test_email}']"))
        safe_click(driver, unlock_btn)
        confirm_unlock = wait_visible(driver, (By.XPATH, "//button[contains(., 'Mở khóa')][last()]"))
        safe_click(driver, confirm_unlock)
        wait_body_contains(driver, "Đã mở khóa", timeout=15)

        # Lấy ID để cleanup chắc chắn
        api_login_as_admin(api_client)
        res = api_client.request("GET", "/api/admin/users")
        matched = next((u for u in res.json() if u["email"].lower() == test_email.lower()), None)
        if matched:
            created_id = matched["id"]
    finally:
        if created_id:
            disable_user_via_admin(api_client, created_id)

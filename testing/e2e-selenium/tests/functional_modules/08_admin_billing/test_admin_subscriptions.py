import uuid

import pytest
from selenium.webdriver.common.by import By

from tests.functional_modules.helpers import (
    clear_and_type,
    safe_click,
    wait_body_contains,
    wait_document_ready,
    wait_invisible,
    wait_visible,
)


@pytest.mark.admin
def test_admin_subscriptions_tabs_filters_and_plan_lifecycle(admin_driver, base_urls):
    """Kiểm tra /admin/billing/subscriptions: lọc gói, xem tab Lượt mua (10 rows), validate tiêu cực và tạo/xóa gói nháp."""
    driver = admin_driver
    driver.get(f"{base_urls['frontend']}/admin/billing/subscriptions")
    wait_document_ready(driver)

    wait_body_contains(driver, "Quản lý gói học")
    wait_body_contains(driver, "gói học")

    # Kiểm tra tab Lượt mua (user_subscriptions = 10)
    subs_tab = wait_visible(driver, (By.XPATH, "//nav[@aria-label='Danh sách quản lý']//button[contains(., 'Lượt mua')]"))
    safe_click(driver, subs_tab)
    wait_body_contains(driver, "Người mua gói")

    # Quay lại tab Gói học
    plans_tab = wait_visible(driver, (By.XPATH, "//nav[@aria-label='Danh sách quản lý']//button[contains(., 'Gói học')]"))
    safe_click(driver, plans_tab)
    wait_body_contains(driver, "Thời hạn sử dụng")

    # Negative: tìm kiếm gói không tồn tại
    search_input = wait_visible(driver, (By.XPATH, "//input[@placeholder='Tìm tên, mã gói, quyền học...']"))
    clear_and_type(search_input, "GoiKhongTonTai_999")
    wait_body_contains(driver, "Không tìm thấy gói phù hợp")
    clear_and_type(search_input, "")

    # Tạo gói học bản nháp -> test validation tiêu cực khi bỏ trống tên -> nhập hợp lệ -> Xóa gói nháp
    safe_click(driver, (By.XPATH, "//button[contains(., 'Tạo gói học')]"))
    plan_name_input = wait_visible(driver, (By.XPATH, "//input[@placeholder='Gói TOEIC VIP 3 Tháng']"))
    clear_and_type(plan_name_input, "")
    save_plan_btn = wait_visible(driver, (By.XPATH, "//div[contains(@class, 'fixed')]//button[contains(., 'Tạo gói học')]"))
    safe_click(driver, save_plan_btn)
    wait_body_contains(driver, "tên gói", timeout=5)

    draft_name = f"Gói Selenium Draft {uuid.uuid4().hex[:6]}"
    clear_and_type(plan_name_input, draft_name)
    safe_click(driver, save_plan_btn)
    wait_body_contains(driver, draft_name, timeout=15)

    # Sửa tên gói nháp trước khi xóa để test đầy đủ luồng Update
    edit_btn = wait_visible(driver, (By.XPATH, f"//button[@aria-label='Chỉnh sửa gói {draft_name}']"))
    safe_click(driver, edit_btn)
    edited_name = f"{draft_name} Edited"
    clear_and_type(wait_visible(driver, (By.XPATH, "//input[@placeholder='Gói TOEIC VIP 3 Tháng']")), edited_name)
    safe_click(driver, (By.XPATH, "//div[contains(@class, 'fixed')]//button[contains(., 'Lưu thay đổi')]"))
    wait_body_contains(driver, edited_name, timeout=15)

    # Xóa gói nháp vừa tạo để giữ DB sạch
    del_btn = wait_visible(driver, (By.XPATH, f"//button[@aria-label='Xóa gói {edited_name}']"))
    safe_click(driver, del_btn)
    confirm_del = wait_visible(driver, (By.XPATH, "//button[contains(., 'Xác nhận xóa')]"))
    safe_click(driver, confirm_del)
    wait_invisible(driver, (By.XPATH, "//button[contains(., 'Xác nhận xóa')]"), timeout=15)
    wait_invisible(driver, (By.XPATH, f"//button[@aria-label='Xóa gói {edited_name}']"), timeout=15)

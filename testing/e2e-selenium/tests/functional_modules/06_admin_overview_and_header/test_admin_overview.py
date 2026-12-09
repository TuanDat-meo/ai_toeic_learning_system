import pytest
from selenium.webdriver.common.by import By

from tests.functional_modules.helpers import (
    safe_click,
    wait_body_contains,
    wait_document_ready,
    wait_url_contains,
    wait_visible,
)


@pytest.mark.admin
def test_admin_overview_metrics_chart_range_and_vietnamese_import_statuses(admin_driver, base_urls):
    """Kiểm tra /admin redirect về /admin/overview, chỉ số hệ thống, biểu đồ 7/30 ngày, nút Làm mới và trạng thái tiếng Việt."""
    driver = admin_driver
    driver.get(f"{base_urls['frontend']}/admin")
    wait_url_contains(driver, "/admin/overview")
    wait_document_ready(driver)

    wait_body_contains(driver, "Bảng điều khiển")
    wait_body_contains(driver, "Học viên đang hoạt động")
    wait_body_contains(driver, "Sẵn sàng")
    wait_body_contains(driver, "Số lượt học viên làm bài")

    # Kiểm tra chuyển 7 ngày <-> 30 ngày
    btn_30d = wait_visible(driver, (By.XPATH, "//button[normalize-space()='30 ngày']"))
    safe_click(driver, btn_30d)
    wait_body_contains(driver, "30 ngày gần nhất")

    btn_7d = wait_visible(driver, (By.XPATH, "//button[normalize-space()='7 ngày']"))
    safe_click(driver, btn_7d)
    wait_body_contains(driver, "7 ngày gần nhất")

    # Kiểm tra bảng lô nhập gần đây hiển thị trạng thái tiếng Việt (không lộ mã thô COMPLETED/PUBLISHED/PREVIEW/NO_VALID_ROWS)
    page_text = driver.find_element(By.TAG_NAME, "main").text
    for raw_status in ("COMPLETED", "PUBLISHED", "PREVIEW", "NO_VALID_ROWS"):
        assert raw_status not in page_text
    assert any(
        vi_status in page_text
        for vi_status in (
            "Hoàn thành",
            "Đã xuất bản",
            "Chờ xuất bản",
            "Không có dòng hợp lệ",
            "Hoàn tất (có lỗi)",
            "Chưa có dữ liệu nhập",
        )
    )

    # Nút Làm mới hoạt động mượt không lỗi
    refresh_btn = wait_visible(driver, (By.XPATH, "//button[contains(., 'Làm mới')]"))
    safe_click(driver, refresh_btn)
    wait_body_contains(driver, "Bảng điều khiển")


@pytest.mark.admin
def test_admin_overview_sidebar_links_navigation(admin_driver, base_urls):
    """Kiểm tra thanh điều hướng Admin Sidebar chuyển đúng tới các phân hệ Quản lý người dùng & Dữ liệu."""
    driver = admin_driver
    driver.get(f"{base_urls['frontend']}/admin/overview")
    wait_document_ready(driver)

    users_nav = wait_visible(driver, (By.XPATH, "//aside//a[@href='/admin/users'] | //nav//a[@href='/admin/users']"))
    safe_click(driver, users_nav)
    wait_url_contains(driver, "/admin/users", timeout=15)

    settings_nav = wait_visible(driver, (By.XPATH, "//aside//a[@href='/admin/settings'] | //nav//a[@href='/admin/settings']"))
    safe_click(driver, settings_nav)
    wait_url_contains(driver, "/admin/settings", timeout=15)

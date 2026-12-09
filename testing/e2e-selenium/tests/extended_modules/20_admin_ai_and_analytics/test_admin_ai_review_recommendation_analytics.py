from selenium.webdriver.support.ui import WebDriverWait
import pytest
from selenium.webdriver.common.by import By

from functional_modules.helpers import (
    clear_and_type,
    safe_click,
    wait_body_contains,
    wait_document_ready,
    wait_visible,
)


@pytest.mark.admin
def test_admin_ai_review_queue_and_status_filters(admin_driver, base_urls):
    """Test Admin Kiểm duyệt AI (/admin/ai-review): lọc trạng thái Chờ duyệt/Đạt chuẩn/Từ chối & tìm kiếm."""
    driver = admin_driver
    driver.get(f"{base_urls['frontend']}/admin/ai-review")
    wait_document_ready(driver)
    wait_body_contains(driver, "Kiểm duyệt", timeout=15)

    for label in ("Chờ duyệt", "Đạt chuẩn", "Đã từ chối", "Tất cả"):
        btns = driver.find_elements(By.XPATH, f"//button[contains(., '{label}')]")
        if btns:
            safe_click(driver, btns[0])

    search_inputs = driver.find_elements(By.XPATH, "//main//input[(contains(@placeholder, 'Tìm') or @type='search') and not(@id='admin-search')]")
    if search_inputs:
        clear_and_type(search_inputs[0], "E2E_AI_NO_MATCH_999")
        clear_and_type(search_inputs[0], "")


@pytest.mark.admin
def test_admin_recommendation_bkt_and_analytics_pages(admin_driver, base_urls):
    """Test Admin Đề xuất BKT (/admin/recommendation) và Phân tích Listening (/admin/analytics)."""
    driver = admin_driver

    driver.get(f"{base_urls['frontend']}/admin/recommendation")
    wait_document_ready(driver)
    WebDriverWait(driver, 15).until(
        lambda d: "Đang xác thực" not in d.find_element(By.TAG_NAME, "body").text
        and any(k in d.find_element(By.TAG_NAME, "body").text.lower() for k in ("bkt", "đề xuất", "năng lực"))
    )

    driver.get(f"{base_urls['frontend']}/admin/analytics")
    wait_document_ready(driver)
    WebDriverWait(driver, 15).until(
        lambda d: "Đang xác thực" not in d.find_element(By.TAG_NAME, "body").text
        and any(k in d.find_element(By.TAG_NAME, "body").text.lower() for k in ("phân tích", "tiến độ", "listening"))
    )


@pytest.mark.admin
def test_admin_ai_review_kpi_cards_and_content_type_select(admin_driver, base_urls):
    """Kiểm tra 4 KPI card và bộ lọc loại nội dung tại /admin/ai-review."""
    driver = admin_driver
    driver.get(f"{base_urls['frontend']}/admin/ai-review")
    wait_document_ready(driver)
    wait_body_contains(driver, "Kiểm duyệt", timeout=15)

    body = driver.find_element(By.TAG_NAME, "body").text
    assert "Chờ duyệt" in body
    assert "Đạt chuẩn" in body

    selects = driver.find_elements(By.XPATH, "//select")
    if selects:
        from selenium.webdriver.support.ui import Select

        sel = Select(selects[0])
        if len(sel.options) > 1:
            sel.select_by_index(1)
            sel.select_by_index(0)


@pytest.mark.admin
def test_admin_analytics_and_recommendation_render_cleanly_without_crash(admin_driver, base_urls):
    """Kiểm tra thống kê chi tiết & bộ lọc trên /admin/analytics và /admin/recommendation."""
    driver = admin_driver
    driver.get(f"{base_urls['frontend']}/admin/analytics")
    wait_document_ready(driver)
    WebDriverWait(driver, 15).until(
        lambda d: "Đang xác thực" not in d.find_element(By.TAG_NAME, "body").text
        and len(d.find_element(By.TAG_NAME, "main").text.strip()) > 30
    )
    refresh_btns = driver.find_elements(By.XPATH, "//button[contains(., 'Làm mới') or contains(., 'Tải lại')]")
    if refresh_btns:
        safe_click(driver, refresh_btns[0])

    driver.get(f"{base_urls['frontend']}/admin/recommendation")
    wait_document_ready(driver)
    WebDriverWait(driver, 15).until(
        lambda d: "Đang xác thực" not in d.find_element(By.TAG_NAME, "body").text
        and len(d.find_element(By.TAG_NAME, "main").text.strip()) > 30
    )

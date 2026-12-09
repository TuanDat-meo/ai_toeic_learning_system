import pytest
from selenium.webdriver.common.by import By

from functional_modules.helpers import (
    clear_and_type,
    safe_click,
    wait_body_contains,
    wait_document_ready,
    wait_url_contains,
    wait_visible,
)


@pytest.mark.student
def test_student_grammar_topics_metrics_and_subpages(student_driver, base_urls):
    """Test tích cực Ngữ pháp học viên: xem thống kê chuyên đề, kiểm tra tab phụ và mở lý thuyết chuyên đề."""
    driver, _ = student_driver
    driver.get(f"{base_urls['frontend']}/grammar")
    wait_document_ready(driver)
    wait_body_contains(driver, "Chuyên Đề Ngữ Pháp TOEIC Trọng Tâm", timeout=15)

    body_text = driver.find_element(By.TAG_NAME, "body").text
    assert "chuyên đề" in body_text.lower()
    assert "câu trắc nghiệm" in body_text.lower()

    # Mở thử modal Lý thuyết hoặc Luyện tập ở chuyên đề đầu tiên nếu có
    theory_btns = driver.find_elements(By.XPATH, "//button[contains(., 'Lý thuyết') or contains(., 'Xem lý thuyết')]")
    if theory_btns:
        safe_click(driver, theory_btns[0])
        dialog = wait_visible(driver, (By.XPATH, "//*[@role='dialog'] | //button[contains(., 'Đóng')]"), timeout=10)
        assert dialog.is_displayed()
        close_btns = driver.find_elements(By.XPATH, "//button[@aria-label='Đóng' or contains(., 'Đóng')]")
        if close_btns:
            safe_click(driver, close_btns[0])

    # Kiểm tra điều hướng các subpage (Lộ trình mục tiêu, Sổ tay ngữ pháp)
    notebook_links = driver.find_elements(By.XPATH, "//a[@href='/grammar/notebook']")
    if notebook_links:
        safe_click(driver, notebook_links[0])
        wait_url_contains(driver, "/grammar/notebook", timeout=15)
        wait_document_ready(driver)
        assert "/grammar/notebook" in driver.current_url
        wait_visible(driver, (By.TAG_NAME, "main"), timeout=12)


@pytest.mark.admin
def test_admin_grammar_tabs_and_negative_search_filter(admin_driver, base_urls):
    """Test tích cực + tiêu cực Admin Ngữ pháp: chuyển các tab chuyên đề/câu hỏi/kiểm duyệt/ma trận bẫy & tìm rỗng."""
    driver = admin_driver
    driver.get(f"{base_urls['frontend']}/admin/content/grammar")
    wait_document_ready(driver)
    wait_body_contains(driver, "Quản lý chuyên đề ngữ pháp TOEIC", timeout=15)

    for tab_text in ("Kho câu hỏi", "Kiểm duyệt", "Ma trận bẫy", "Cấu hình", "Chuyên đề"):
        btns = driver.find_elements(By.XPATH, f"//button[contains(., '{tab_text}')]")
        if btns:
            safe_click(driver, btns[0])

    search_inputs = driver.find_elements(By.XPATH, "//main//input[(contains(@placeholder, 'Tìm') or @type='search') and not(@id='admin-search')]")
    if search_inputs:
        clear_and_type(search_inputs[0], "E2E_GRAMMAR_NONE_88888")
        wait_body_contains(driver, "Không tìm thấy", timeout=8)
        clear_and_type(search_inputs[0], "")

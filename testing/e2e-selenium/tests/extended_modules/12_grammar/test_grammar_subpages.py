import pytest
from selenium.webdriver.common.by import By

from functional_modules.helpers import (
    safe_click,
    wait_body_contains,
    wait_document_ready,
    wait_visible,
)


@pytest.mark.student
def test_student_grammar_path_page_loads_score_groups(student_driver, base_urls):
    """Kiểm tra trang Bản Đồ Lộ Trình Ngữ Pháp (/grammar/path) tải đủ thống kê tiến độ."""
    driver, _ = student_driver
    driver.get(f"{base_urls['frontend']}/grammar/path")
    wait_document_ready(driver)
    wait_body_contains(driver, "Bản Đồ Lộ Trình Ngữ Pháp", timeout=15)
    body = driver.find_element(By.TAG_NAME, "body").text
    assert "Tổng chuyên đề" in body or "Tiến độ lộ trình" in body


@pytest.mark.student
def test_student_grammar_review_srs_page_loads(student_driver, base_urls):
    """Kiểm tra trang Ôn Tập Hôm Nay SRS (/grammar/review) tải sạch với học viên mới hoặc có lịch ôn."""
    driver, _ = student_driver
    driver.get(f"{base_urls['frontend']}/grammar/review")
    wait_document_ready(driver)
    wait_body_contains(driver, "Ôn Tập Hôm Nay (SRS)", timeout=15)


@pytest.mark.student
def test_student_grammar_mistakes_and_traps_page_loads(student_driver, base_urls):
    """Kiểm tra trang Lỗi Của Tôi & Bẫy Đề Thi (/grammar/mistakes) tải đúng dữ liệu phân tích."""
    driver, _ = student_driver
    driver.get(f"{base_urls['frontend']}/grammar/mistakes")
    wait_document_ready(driver)
    wait_body_contains(driver, "Lỗi Của Tôi & Bẫy Đề Thi", timeout=15)


@pytest.mark.student
def test_student_grammar_settings_load_and_save(student_driver, base_urls):
    """Kiểm tra trang Cài Đặt Học Tập Ngữ Pháp (/grammar/settings): chọn mục tiêu 30 phút và lưu vào DB."""
    driver, _ = student_driver
    driver.get(f"{base_urls['frontend']}/grammar/settings")
    wait_document_ready(driver)
    wait_body_contains(driver, "Cài Đặt Học Tập Ngữ Pháp", timeout=15)

    preset_30 = wait_visible(driver, (By.XPATH, "//button[normalize-space()='30 phút']"), timeout=10)
    safe_click(driver, preset_30)

    save_btn = wait_visible(driver, (By.XPATH, "//button[contains(., 'Lưu cài đặt')]"), timeout=10)
    safe_click(driver, save_btn)
    wait_body_contains(driver, "Đã lưu cài đặt học tập thành công", timeout=15)


@pytest.mark.admin
def test_admin_grammar_create_topic_modal_open_and_close(admin_driver, base_urls):
    """Kiểm tra Admin Ngữ pháp mở modal Thêm chuyên đề mới và đóng/hủy an toàn."""
    driver = admin_driver
    driver.get(f"{base_urls['frontend']}/admin/content/grammar")
    wait_document_ready(driver)
    wait_body_contains(driver, "Quản lý chuyên đề ngữ pháp TOEIC", timeout=15)

    create_btns = driver.find_elements(By.XPATH, "//button[contains(., 'Thêm chuyên đề') or contains(., 'Tạo chuyên đề')]")
    if create_btns:
        safe_click(driver, create_btns[0])
        wait_visible(driver, (By.XPATH, "//*[@role='dialog'] | //button[contains(., 'Hủy') or @aria-label='Đóng']"), timeout=10)
        close_btns = driver.find_elements(By.XPATH, "//button[@aria-label='Đóng' or contains(., 'Hủy') or contains(., 'Đóng')]")
        if close_btns:
            safe_click(driver, close_btns[0])


@pytest.mark.admin
def test_admin_grammar_traps_matrix_and_curriculum_views(admin_driver, base_urls):
    """Kiểm tra chuyển các tab Ma trận bẫy và Cấu hình giáo trình trong Admin Ngữ pháp."""
    driver = admin_driver
    driver.get(f"{base_urls['frontend']}/admin/content/grammar")
    wait_document_ready(driver)
    wait_body_contains(driver, "Quản lý chuyên đề ngữ pháp TOEIC", timeout=15)

    for label in ("Ma trận bẫy", "Cấu hình"):
        btns = driver.find_elements(By.XPATH, f"//button[contains(., '{label}')]")
        if btns:
            safe_click(driver, btns[0])
            wait_visible(driver, (By.TAG_NAME, "main"), timeout=10)

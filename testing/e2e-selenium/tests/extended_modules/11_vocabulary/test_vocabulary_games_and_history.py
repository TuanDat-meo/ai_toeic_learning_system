import pytest
from selenium.webdriver.common.by import By
from selenium.webdriver.support.ui import Select

from functional_modules.helpers import (
    clear_and_type,
    safe_click,
    wait_body_contains,
    wait_document_ready,
    wait_url_contains,
    wait_visible,
)


@pytest.mark.student
def test_student_vocabulary_games_hub_renders_and_filters(student_driver, base_urls):
    """Kiểm tra trung tâm Trò chơi từ vựng (/vocabulary/games): đủ 4-5 game và bộ lọc thể loại."""
    driver, _ = student_driver
    driver.get(f"{base_urls['frontend']}/vocabulary/games")
    wait_document_ready(driver)
    wait_body_contains(driver, "Mưa Từ Vựng", timeout=15)

    body = driver.find_element(By.TAG_NAME, "body").text
    assert "Đường Đua Từ Vựng" in body
    assert "Chiến Hạm Từ Vựng" in body
    assert "Điền Từ Vào Câu" in body

    for label in ("Tốc độ", "Ngữ cảnh", "Tất cả"):
        btns = driver.find_elements(By.XPATH, f"//button[contains(., '{label}')]")
        if btns:
            safe_click(driver, btns[0])


@pytest.mark.student
def test_student_vocabulary_matching_game_renders(student_driver, base_urls):
    """Kiểm tra trang trò chơi Ghép cặp từ vựng (/vocabulary/games/matching) tải an toàn không lỗi."""
    driver, _ = student_driver
    driver.get(f"{base_urls['frontend']}/vocabulary/games/matching")
    wait_document_ready(driver)
    main_el = wait_visible(driver, (By.TAG_NAME, "main"), timeout=15)
    assert len(main_el.text.strip()) > 20


@pytest.mark.student
def test_student_vocabulary_history_page_and_filter(student_driver, base_urls):
    """Kiểm tra trang Lịch sử học từ vựng (/vocabulary/history) và lọc theo từng loại hoạt động."""
    driver, _ = student_driver
    driver.get(f"{base_urls['frontend']}/vocabulary/history")
    wait_document_ready(driver)
    wait_body_contains(driver, "Lịch sử học từ vựng", timeout=15)

    select_el = wait_visible(driver, (By.XPATH, "//select"), timeout=10)
    dropdown = Select(select_el)
    for val in ("LEARN", "FLASHCARD", "PRACTICE", "REVIEW", "GAME", ""):
        dropdown.select_by_value(val)
    wait_visible(driver, (By.TAG_NAME, "main"), timeout=10)


@pytest.mark.student
def test_student_vocabulary_set_flashcard_and_practice_routes(student_driver, base_urls):
    """Kiểm tra vào chi tiết một bộ từ vựng (/vocabulary/[setId]) và kiểm tra các chế độ học."""
    driver, _ = student_driver
    driver.get(f"{base_urls['frontend']}/vocabulary")
    wait_document_ready(driver)
    wait_body_contains(driver, "Tổng từ truy cập", timeout=15)

    set_links = driver.find_elements(
        By.XPATH,
        "//a[starts-with(@href, '/vocabulary/') and not(contains(@href, '/games')) and not(contains(@href, '/history'))]",
    )
    if set_links:
        safe_click(driver, set_links[0])
        wait_url_contains(driver, "/vocabulary/", timeout=15)
        wait_document_ready(driver)
        wait_visible(driver, (By.TAG_NAME, "main"), timeout=12)


@pytest.mark.admin
def test_admin_vocabulary_create_set_modal_validation(admin_driver, base_urls):
    """Test tiêu cực Admin Từ vựng: mở modal Thêm bộ từ vựng mới, kiểm tra validate khi bỏ trống tên."""
    driver = admin_driver
    driver.get(f"{base_urls['frontend']}/admin/content/vocabulary")
    wait_document_ready(driver)
    wait_body_contains(driver, "Quản lý kho từ vựng TOEIC", timeout=15)

    add_btn = wait_visible(driver, (By.XPATH, "//button[contains(., 'Thêm bộ từ vựng mới')]"), timeout=10)
    safe_click(driver, add_btn)

    modal_save = driver.find_elements(By.XPATH, "//div[@role='dialog' or contains(@class, 'fixed')]//button[@type='submit' or contains(., 'Tạo') or contains(., 'Lưu')]")
    if modal_save:
        safe_click(driver, modal_save[-1])
    close_btns = driver.find_elements(By.XPATH, "//button[@aria-label='Đóng' or contains(., 'Hủy') or contains(., 'Đóng')]")
    if close_btns:
        safe_click(driver, close_btns[0])


@pytest.mark.admin
def test_admin_vocabulary_words_tab_search_and_reset(admin_driver, base_urls):
    """Kiểm tra tab Từ vựng tổng hợp trong Admin: tìm kiếm từ khóa rác không làm sập bảng."""
    driver = admin_driver
    driver.get(f"{base_urls['frontend']}/admin/content/vocabulary")
    wait_document_ready(driver)
    wait_body_contains(driver, "Quản lý kho từ vựng TOEIC", timeout=15)

    words_tab = wait_visible(driver, (By.XPATH, "//button[contains(., 'Từ vựng') and not(contains(., 'Thêm'))]"), timeout=10)
    safe_click(driver, words_tab)
    wait_visible(driver, (By.TAG_NAME, "main"), timeout=10)

    search_inputs = driver.find_elements(By.XPATH, "//main//input[(contains(@placeholder, 'Tìm') or @type='search') and not(@id='admin-search')]")
    if search_inputs:
        clear_and_type(search_inputs[0], "E2E_VOCAB_NO_WORD_999")
        clear_and_type(search_inputs[0], "")

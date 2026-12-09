import pytest
from selenium.webdriver.common.by import By

from functional_modules.helpers import (
    clear_and_type,
    safe_click,
    wait_body_contains,
    wait_document_ready,
    wait_visible,
)


@pytest.mark.student
def test_student_mock_tests_collections_and_modals(student_driver, base_urls):
    """Test tích cực Phòng thi thử học viên: lọc bộ đề, mở chi tiết/thi thử hoặc luyện tập đề hiện có."""
    driver, _ = student_driver
    driver.get(f"{base_urls['frontend']}/mock-tests")
    wait_document_ready(driver)
    wait_body_contains(driver, "Phòng Thi Thử TOEIC Trực Tuyến", timeout=15)

    # Kiểm tra các nút lọc Collection nếu có
    filter_btns = driver.find_elements(By.XPATH, "//button[contains(., 'ETS') or contains(., 'Tất cả')]")
    for btn in filter_btns[:3]:
        safe_click(driver, btn)

    # Thử mở lịch sử hoặc từ vựng / bắt đầu thi nếu có đề thi đã phát hành
    action_btns = driver.find_elements(
        By.XPATH,
        "//button[contains(., 'Luyện tập') or contains(., 'Làm bài thi') or contains(., 'Thi thử') or contains(., 'Học ngay')]",
    )
    if action_btns:
        safe_click(driver, action_btns[0])
        wait_visible(driver, (By.TAG_NAME, "body"), timeout=10)
        close_btns = driver.find_elements(
            By.XPATH,
            "//button[@aria-label='Đóng' or contains(., 'Đóng') or contains(., 'Thoát')]",
        )
        if close_btns:
            safe_click(driver, close_btns[0])


@pytest.mark.admin
def test_admin_mock_tests_tabs_and_negative_search(admin_driver, base_urls):
    """Test tích cực + tiêu cực Admin Đề thi thử: chuyển đủ 4 tab & tìm tên đề thi không tồn tại."""
    driver = admin_driver
    driver.get(f"{base_urls['frontend']}/admin/content/mock-tests")
    wait_document_ready(driver)
    wait_body_contains(driver, "Quản lý ngân hàng đề thi thử TOEIC", timeout=15)

    for tab_text in ("Bài làm học viên", "Quy đổi điểm", "Bộ đề", "Đề thi"):
        btns = driver.find_elements(By.XPATH, f"//button[contains(., '{tab_text}')]")
        if btns:
            safe_click(driver, btns[0])

    search_inputs = driver.find_elements(By.XPATH, "//main//input[(contains(@placeholder, 'Tìm') or @type='search') and not(@id='admin-search')]")
    if search_inputs:
        clear_and_type(search_inputs[0], "E2E_MOCK_NONE_55555")
        clear_and_type(search_inputs[0], "")


@pytest.mark.student
def test_student_mock_tests_transcript_vocab_and_history_modals(student_driver, base_urls):
    """Kiểm tra mở modal Từ vựng / Transcript / Lịch sử làm bài trong Phòng thi thử học viên."""
    driver, _ = student_driver
    driver.get(f"{base_urls['frontend']}/mock-tests")
    wait_document_ready(driver)
    wait_body_contains(driver, "Phòng Thi Thử TOEIC Trực Tuyến", timeout=15)

    for btn_label in ("Từ vựng", "Transcript", "Lịch sử"):
        btns = driver.find_elements(By.XPATH, f"//button[contains(., '{btn_label}')]")
        if btns:
            safe_click(driver, btns[0])
            close_btns = driver.find_elements(By.XPATH, "//button[@aria-label='Đóng' or contains(., 'Đóng')]")
            if close_btns:
                safe_click(driver, close_btns[0])
            break


@pytest.mark.admin
def test_admin_mock_tests_score_conversion_and_collections_tabs(admin_driver, base_urls):
    """Kiểm tra tab Thang quy đổi điểm (Raw to 990) và Bộ đề Collection trong Admin Mock Tests."""
    driver = admin_driver
    driver.get(f"{base_urls['frontend']}/admin/content/mock-tests")
    wait_document_ready(driver)
    wait_body_contains(driver, "Quản lý ngân hàng đề thi thử TOEIC", timeout=15)

    score_tab = wait_visible(driver, (By.XPATH, "//button[contains(., 'Thang quy đổi điểm')]"), timeout=10)
    safe_click(driver, score_tab)
    wait_body_contains(driver, "495", timeout=10)

    col_tab = wait_visible(driver, (By.XPATH, "//button[contains(., 'Quản lý bộ sưu tập')]"), timeout=10)
    safe_click(driver, col_tab)
    wait_visible(driver, (By.TAG_NAME, "main"), timeout=10)


@pytest.mark.admin
def test_admin_mock_tests_compose_and_import_modals_open_close(admin_driver, base_urls):
    """Kiểm tra Admin Mock Tests mở modal Tạo đề từ ngân hàng & Tạo/Import đề (7 Part) rồi đóng sạch."""
    driver = admin_driver
    driver.get(f"{base_urls['frontend']}/admin/content/mock-tests")
    wait_document_ready(driver)
    wait_body_contains(driver, "Quản lý ngân hàng đề thi thử TOEIC", timeout=15)

    compose_btns = driver.find_elements(By.XPATH, "//button[contains(., 'Tạo đề từ ngân hàng')]")
    if compose_btns:
        safe_click(driver, compose_btns[0])
        wait_visible(driver, (By.XPATH, "//button[@aria-label='Đóng' or contains(., 'Hủy') or contains(., 'Đóng')]"), timeout=10)
        close_btns = driver.find_elements(By.XPATH, "//button[@aria-label='Đóng' or contains(., 'Hủy') or contains(., 'Đóng')]")
        if close_btns:
            safe_click(driver, close_btns[0])

    import_btns = driver.find_elements(By.XPATH, "//button[contains(., 'Tạo / Import đề')]")
    if import_btns:
        safe_click(driver, import_btns[0])
        wait_visible(driver, (By.XPATH, "//button[@aria-label='Đóng' or contains(., 'Hủy') or contains(., 'Đóng')]"), timeout=10)
        close_btns2 = driver.find_elements(By.XPATH, "//button[@aria-label='Đóng' or contains(., 'Hủy') or contains(., 'Đóng')]")
        if close_btns2:
            safe_click(driver, close_btns2[0])

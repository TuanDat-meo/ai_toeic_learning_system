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
def test_student_vocabulary_dashboard_goal_and_learning_set(student_driver, base_urls):
    """Test tích cực & kiểm tra giới hạn: Học viên xem trang Từ vựng, cập nhật mục tiêu ngày và mở bộ từ học."""
    driver, _ = student_driver
    driver.get(f"{base_urls['frontend']}/vocabulary")
    wait_document_ready(driver)
    wait_body_contains(driver, "Tổng từ truy cập", timeout=15)

    body_text = driver.find_element(By.TAG_NAME, "body").text
    assert "Đã học" in body_text
    assert "Đã ghi nhớ" in body_text
    assert "Cần ôn tập" in body_text

    # Kiểm tra cập nhật mục tiêu học tập hằng ngày
    goal_inputs = driver.find_elements(By.XPATH, "//input[@type='number']")
    if len(goal_inputs) >= 2:
        clear_and_type(goal_inputs[0], "15")
        clear_and_type(goal_inputs[1], "20")
        save_btns = driver.find_elements(By.XPATH, "//button[contains(., 'Lưu mục tiêu')]")
        if save_btns:
            safe_click(driver, save_btns[0])
            wait_body_contains(driver, "Đã lưu mục tiêu học tập", timeout=12)

    # Test điều kiện biên: khi học viên mới chưa có từ đến hạn, bấm Ôn tập đến hạn hiện thông báo phù hợp
    due_btns = driver.find_elements(By.XPATH, "//button[contains(., 'Ôn tập từ đến hạn') or contains(., 'Ôn tập ngay')]")
    if due_btns:
        safe_click(driver, due_btns[0])
        wait_body_contains(driver, "chưa có từ nào đến hạn ôn tập", timeout=8)

    # Mở thử bộ từ vựng đầu tiên (nếu có dữ liệu trong hệ thống)
    start_links = driver.find_elements(By.XPATH, "//a[contains(@href, '/vocabulary/') and (contains(., 'Học ngay') or contains(., 'Flashcard') or contains(., 'Luyện tập'))]")
    if start_links:
        safe_click(driver, start_links[0])
        wait_url_contains(driver, "/vocabulary/", timeout=15)
        wait_document_ready(driver)
        wait_visible(driver, (By.TAG_NAME, "main"), timeout=12)
        assert "/vocabulary/" in driver.current_url


@pytest.mark.admin
def test_admin_vocabulary_tabs_search_and_negative_filter(admin_driver, base_urls):
    """Test tích cực + tiêu cực Admin Từ vựng: chuyển đủ các tab quản trị và lọc từ khóa không tồn tại."""
    driver = admin_driver
    driver.get(f"{base_urls['frontend']}/admin/content/vocabulary")
    wait_document_ready(driver)
    wait_body_contains(driver, "Quản lý kho từ vựng TOEIC", timeout=15)

    # Kiểm tra các tab chính của Admin Vocabulary
    for tab_label in ("Từ vựng", "Trùng lặp", "Thùng rác", "Cấu hình", "Thống kê", "Bộ từ"):
        tab_btns = driver.find_elements(By.XPATH, f"//button[contains(., '{tab_label}')]")
        if tab_btns:
            safe_click(driver, tab_btns[0])

    # Test tiêu cực: tìm kiếm bộ từ không tồn tại -> danh sách lọc rỗng an toàn
    search_box = wait_visible(
        driver,
        (By.XPATH, "//input[@aria-label='Tìm theo tên bộ từ' or contains(@placeholder, 'Tìm theo tên bộ từ')]"),
        timeout=10,
    )
    clear_and_type(search_box, "E2E_KHONG_TON_TAI_99999")
    wait_body_contains(driver, "Không tìm thấy", timeout=8)

    # Xóa bộ lọc về ban đầu
    clear_and_type(search_box, "")

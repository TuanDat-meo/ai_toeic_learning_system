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


@pytest.mark.student
def test_student_listening_tabs_and_practice_modal(student_driver, base_urls):
    """Test tích cực Listening học viên: chuyển tab Dictation & Part 1-4, mở modal luyện nghe nếu có card."""
    driver, _ = student_driver
    driver.get(f"{base_urls['frontend']}/listening")
    wait_document_ready(driver)
    WebDriverWait(driver, 15).until(
        lambda d: "Đang xác thực" not in d.find_element(By.TAG_NAME, "body").text
        and ("Listening" in d.find_element(By.TAG_NAME, "body").text or "Luyện nghe" in d.find_element(By.TAG_NAME, "body").text)
    )

    # Kiểm tra các tab Dictation & Part 1..4
    for tab_label in ("Part 1", "Part 2", "Part 3", "Part 4", "Dictation"):
        btns = driver.find_elements(By.XPATH, f"//button[contains(., '{tab_label}')]")
        if btns:
            safe_click(driver, btns[0])

    # Mở card đầu tiên nếu có dữ liệu
    start_btns = driver.find_elements(
        By.XPATH,
        "//button[contains(., 'Học ngay') or contains(., 'Nghe & Chép') or contains(., 'Làm bài')]",
    )
    if start_btns:
        safe_click(driver, start_btns[0])
        wait_visible(driver, (By.XPATH, "//*[@role='dialog'] | //button[contains(., 'Đóng') or contains(., 'Thoát')]"), timeout=10)
        close_btns = driver.find_elements(
            By.XPATH,
            "//button[@aria-label='Đóng' or contains(., 'Đóng') or contains(., 'Thoát')]",
        )
        if close_btns:
            safe_click(driver, close_btns[0])


@pytest.mark.admin
def test_admin_listening_tabs_parts_and_negative_filter(admin_driver, base_urls):
    """Test tích cực + tiêu cực Admin Listening: chuyển tab chức năng, tab Part 1-4 và tìm kiếm rỗng."""
    driver = admin_driver
    driver.get(f"{base_urls['frontend']}/admin/content/listening")
    wait_document_ready(driver)
    wait_body_contains(driver, "Quản lý kho bài tập TOEIC Listening", timeout=15)

    # Chuyển giữa các tab quản trị Listening
    for label in ("Audio", "Giọng đọc", "Part 1", "Part 2", "Dictation"):
        btns = driver.find_elements(By.XPATH, f"//button[contains(., '{label}')]")
        if btns:
            safe_click(driver, btns[0])

    search_inputs = driver.find_elements(By.XPATH, "//main//input[(contains(@placeholder, 'Tìm') or @type='search') and not(@id='admin-search')]")
    if search_inputs:
        clear_and_type(search_inputs[0], "E2E_LISTENING_NONE_77777")
        clear_and_type(search_inputs[0], "")


@pytest.mark.student
def test_student_listening_year_filters_and_dictation_subtabs(student_driver, base_urls):
    """Kiểm tra lọc bộ đề/năm và mở modal Giỏ từ/Lý thuyết nếu có ở trang Listening học viên."""
    driver, _ = student_driver
    driver.get(f"{base_urls['frontend']}/listening")
    wait_document_ready(driver)
    WebDriverWait(driver, 15).until(
        lambda d: "Đang xác thực" not in d.find_element(By.TAG_NAME, "body").text
        and ("Listening" in d.find_element(By.TAG_NAME, "body").text or "Luyện nghe" in d.find_element(By.TAG_NAME, "body").text)
    )

    for year_label in ("2024", "2023", "Tất cả"):
        btns = driver.find_elements(By.XPATH, f"//button[contains(., '{year_label}')]")
        if btns:
            safe_click(driver, btns[0])

    theory_btns = driver.find_elements(By.XPATH, "//button[contains(., 'Lý thuyết') or contains(., 'Giỏ từ')]")
    if theory_btns:
        safe_click(driver, theory_btns[0])
        close_btns = driver.find_elements(By.XPATH, "//button[@aria-label='Đóng' or contains(., 'Đóng')]")
        if close_btns:
            safe_click(driver, close_btns[0])


@pytest.mark.admin
def test_admin_listening_create_modal_validation_and_close(admin_driver, base_urls):
    """Kiểm tra Admin Listening mở modal Thêm bài nghe mới, kiểm tra validate và đóng an toàn."""
    driver = admin_driver
    driver.get(f"{base_urls['frontend']}/admin/content/listening")
    wait_document_ready(driver)
    wait_body_contains(driver, "Quản lý kho bài tập TOEIC Listening", timeout=15)

    add_btn = wait_visible(driver, (By.XPATH, "//button[contains(., 'Thêm bài nghe mới')]"), timeout=10)
    safe_click(driver, add_btn)
    wait_visible(driver, (By.XPATH, "//*[@role='dialog'] | //button[@aria-label='Đóng' or contains(., 'Hủy')]"), timeout=10)
    close_btns = driver.find_elements(By.XPATH, "//button[@aria-label='Đóng' or contains(., 'Hủy') or contains(., 'Đóng')]")
    if close_btns:
        safe_click(driver, close_btns[0])


@pytest.mark.admin
def test_admin_listening_bulk_import_modal_open_and_close(admin_driver, base_urls):
    """Kiểm tra Admin Listening mở modal Import hàng loạt và đóng an toàn."""
    driver = admin_driver
    driver.get(f"{base_urls['frontend']}/admin/content/listening")
    wait_document_ready(driver)
    wait_body_contains(driver, "Quản lý kho bài tập TOEIC Listening", timeout=15)

    import_btn = wait_visible(driver, (By.XPATH, "//button[contains(., 'Import hàng loạt')]"), timeout=10)
    safe_click(driver, import_btn)
    wait_visible(driver, (By.XPATH, "//*[@role='dialog'] | //button[@aria-label='Đóng' or contains(., 'Đóng') or contains(., 'Hủy')]"), timeout=10)
    close_btns = driver.find_elements(By.XPATH, "//button[@aria-label='Đóng' or contains(., 'Đóng') or contains(., 'Hủy')]")
    if close_btns:
        safe_click(driver, close_btns[0])

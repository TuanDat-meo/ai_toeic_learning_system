from selenium.webdriver.support.ui import Select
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
def test_admin_question_bank_pillars_and_filters(admin_driver, base_urls):
    """Test tích cực + tiêu cực Admin Ngân hàng câu hỏi: chuyển 4 pillar quy trình, lọc part & tìm mã không tồn tại."""
    driver = admin_driver
    driver.get(f"{base_urls['frontend']}/admin/content/questions")
    wait_document_ready(driver)
    wait_visible(driver, (By.XPATH, "//nav[@aria-label='Điều hướng quy trình ngân hàng câu hỏi']"), timeout=15)

    # Kiểm tra các sub-view trong Warehouse
    stimuli_btns = driver.find_elements(By.XPATH, "//button[contains(., 'Nhóm stimulus dùng chung')]")
    if stimuli_btns:
        safe_click(driver, stimuli_btns[0])
        wait_visible(driver, (By.TAG_NAME, "main"), timeout=10)

    list_btns = driver.find_elements(By.XPATH, "//button[contains(., 'Danh sách câu hỏi')]")
    if list_btns:
        safe_click(driver, list_btns[0])

    # Chuyển các pillar khác: Nhập & đồng bộ, Chất lượng, Thùng rác
    for pillar_name in ("Nhập & đồng bộ", "Chất lượng", "Thùng rác"):
        btns = driver.find_elements(
            By.XPATH,
            f"//nav[@aria-label='Điều hướng quy trình ngân hàng câu hỏi']//button[contains(., '{pillar_name}')]",
        )
        if btns:
            safe_click(driver, btns[0])
            wait_visible(driver, (By.TAG_NAME, "main"), timeout=10)

    # Quay về pillar đầu tiên (Warehouse) và chọn Danh sách câu hỏi
    first_pillar = wait_visible(
        driver,
        (By.XPATH, "(//nav[@aria-label='Điều hướng quy trình ngân hàng câu hỏi']//button)[1]"),
        timeout=8,
    )
    safe_click(driver, first_pillar)
    list_btns2 = driver.find_elements(By.XPATH, "//button[contains(., 'Danh sách câu hỏi')]")
    if list_btns2:
        safe_click(driver, list_btns2[0])

    # Test tiêu cực: tìm mã câu hỏi không tồn tại
    search_input = wait_visible(
        driver,
        (By.XPATH, "//input[contains(@placeholder, 'Tìm nội dung, mã câu hỏi')]"),
        timeout=10,
    )
    clear_and_type(search_input, "E2E_QBANK_EMPTY_99999")
    wait_body_contains(driver, "Không có câu hỏi nào khớp bộ lọc", timeout=15)
    clear_and_type(search_input, "")


@pytest.mark.admin
def test_admin_question_bank_part_and_origin_dropdown_filters(admin_driver, base_urls):
    """Kiểm tra lọc theo Part (PART_5/PART_7) và Nguồn (READING/MOCK_TEST) trong Ngân hàng câu hỏi."""
    driver = admin_driver
    driver.get(f"{base_urls['frontend']}/admin/content/questions")
    wait_document_ready(driver)
    wait_visible(driver, (By.XPATH, "//input[contains(@placeholder, 'Tìm nội dung, mã câu hỏi')]"), timeout=15)

    part_selects = driver.find_elements(By.XPATH, "//select[.//option[@value='PART_5']]")
    if part_selects:
        sel = Select(part_selects[0])
        sel.select_by_value("PART_5")
        sel.select_by_value("PART_7")
        sel.select_by_value("ALL")

    origin_selects = driver.find_elements(By.XPATH, "//select[.//option[@value='READING']]")
    if origin_selects:
        sel2 = Select(origin_selects[0])
        sel2.select_by_value("READING")
        sel2.select_by_value("MOCK_TEST")
        sel2.select_by_value("ALL")


@pytest.mark.admin
def test_admin_question_bank_create_modal_validation_and_close(admin_driver, base_urls):
    """Test tiêu cực Ngân hàng câu hỏi: mở modal Tạo câu hỏi mới, bấm Lưu rỗng và đóng modal."""
    driver = admin_driver
    driver.get(f"{base_urls['frontend']}/admin/content/questions")
    wait_document_ready(driver)

    create_btn = wait_visible(driver, (By.XPATH, "//button[contains(., 'Tạo câu hỏi mới')]"), timeout=15)
    safe_click(driver, create_btn)
    wait_visible(driver, (By.XPATH, "//button[@aria-label='Đóng' or contains(., 'Hủy') or contains(., 'Đóng')]"), timeout=10)

    save_btns = driver.find_elements(By.XPATH, "//div[contains(@class, 'fixed')]//button[@type='submit' or contains(., 'Lưu câu hỏi') or contains(., 'Tạo câu hỏi')]")
    if save_btns:
        safe_click(driver, save_btns[-1])

    close_btns = driver.find_elements(By.XPATH, "//button[@aria-label='Đóng' or contains(., 'Hủy') or contains(., 'Đóng')]")
    if close_btns:
        safe_click(driver, close_btns[0])


@pytest.mark.admin
def test_admin_question_bank_quality_subtabs(admin_driver, base_urls):
    """Kiểm tra chuyển các sub-tab Xung đột, Trùng lặp, Từ vựng AI trong Kiểm soát chất lượng."""
    driver = admin_driver
    driver.get(f"{base_urls['frontend']}/admin/content/questions")
    wait_document_ready(driver)

    quality_btn = wait_visible(
        driver,
        (By.XPATH, "//nav[@aria-label='Điều hướng quy trình ngân hàng câu hỏi']//button[contains(., 'Chất lượng')]"),
        timeout=15,
    )
    safe_click(driver, quality_btn)

    for label in ("Xung đột", "Trùng lặp", "AI sinh câu"):
        btns = driver.find_elements(By.XPATH, f"//button[contains(., '{label}')]")
        if btns:
            safe_click(driver, btns[0])
            wait_visible(driver, (By.TAG_NAME, "main"), timeout=10)

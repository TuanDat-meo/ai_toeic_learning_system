import uuid
import pytest
from selenium.webdriver.common.by import By

from functional_modules.helpers import (
    api_login_as_admin,
    clear_and_type,
    safe_click,
    wait_body_contains,
    wait_document_ready,
    wait_visible,
)


def _create_temp_reading_card(api_client, marker: str) -> str:
    api_login_as_admin(api_client)
    payload = {
        "title": f"{marker} ETS Part 5 Test Mode",
        "category": "part5",
        "subCategory": "word_types",
        "tag": "E2E Reading",
        "status": "published",
        "totalQuestions": 2,
        "theory": {
            "summary": "Lý thuyết kiểm tra E2E từ loại và thì động từ trong Part 5.",
            "rules": ["Xác định vị trí từ loại trước danh từ."],
            "example": "The effective strategy increased revenue.",
        },
        "vocabList": [
            {
                "word": "effective",
                "pos": "adj",
                "level": "B1",
                "ipa": "/ɪˈfektɪv/",
                "meaning": "hiệu quả",
            }
        ],
        "sampleQuestions": [
            {
                "id": f"q1-{marker}",
                "questionNum": "101",
                "question": "The manager praised the team for their ------- presentation.",
                "bilingual": "Người quản lý khen ngợi nhóm vì bài thuyết trình hiệu quả.",
                "options": ["effective", "effectively", "effect", "effectiveness"],
                "correctIndex": 0,
                "explanation": "Trước danh từ 'presentation' cần tính từ 'effective'.",
                "vocabList": [
                    {
                        "word": "effective",
                        "pos": "adj",
                        "level": "B1",
                        "ipa": "/ɪˈfektɪv/",
                        "meaning": "hiệu quả",
                    }
                ],
            },
            {
                "id": f"q2-{marker}",
                "questionNum": "102",
                "question": "All employees must submit expense reports ------- Friday.",
                "bilingual": "Tất cả nhân viên phải nộp báo cáo chi phí trước thứ Sáu.",
                "options": ["by", "into", "among", "during"],
                "correctIndex": 0,
                "explanation": "Giới từ 'by' diễn tả hạn chót trước một mốc thời gian.",
                "vocabList": [
                    {
                        "word": "submit",
                        "pos": "v",
                        "level": "B1",
                        "ipa": "/səbˈmɪt/",
                        "meaning": "nộp, đệ trình",
                    }
                ],
            },
        ],
    }
    res = api_client.request("POST", "/api/admin/reading/cards", json=payload)
    assert res.status_code in (200, 201), f"Tạo Reading card thất bại: {res.status_code} {res.text}"
    created = res.json() or {}
    return str(created.get("id"))


@pytest.mark.student
def test_student_reading_practice_and_test_mode_e2e(student_driver, base_urls, api_client):
    """Test toàn diện Reading học viên: Lý thuyết, Chọn chế độ Luyện tập vs Test, Ẩn/Hiện bảng câu, Nộp bài & Xem lại."""
    driver, _ = student_driver
    marker = f"[E2E-RD-{uuid.uuid4().hex[:6]}]"
    card_id = _create_temp_reading_card(api_client, marker)

    try:
        driver.get(f"{base_urls['frontend']}/reading")
        wait_document_ready(driver)
        wait_body_contains(driver, marker, timeout=15)

        card_el = wait_visible(
            driver,
            (By.XPATH, f"//div[contains(@class, 'rounded-2xl') and .//h4[contains(., '{marker}')]]"),
            timeout=10,
        )

        # 1. Mở Lý thuyết và đóng
        theory_btn = card_el.find_element(By.XPATH, ".//button[contains(., 'Lý thuyết')]")
        safe_click(driver, theory_btn)
        wait_body_contains(driver, "Lý thuyết kiểm tra E2E", timeout=10)
        close_theory = wait_visible(
            driver,
            (By.XPATH, "//button[@aria-label='Đóng' or contains(., 'Đóng lý thuyết') or contains(., 'Đóng')]"),
            timeout=8,
        )
        safe_click(driver, close_theory)

        # 2. Bấm Học ngay -> hiện Mode Picker (Luyện tập / Test) -> chọn Test
        card_el = wait_visible(
            driver,
            (By.XPATH, f"//div[contains(@class, 'rounded-2xl') and .//h4[contains(., '{marker}')]]"),
            timeout=10,
        )
        safe_click(driver, card_el.find_element(By.XPATH, ".//button[contains(., 'Học ngay')]"))
        wait_body_contains(driver, "Luyện tập", timeout=8)
        wait_body_contains(driver, "Test", timeout=8)

        test_mode_btn = wait_visible(
            driver,
            (By.XPATH, "//button[.//div[normalize-space()='Test']]"),
            timeout=8,
        )
        safe_click(driver, test_mode_btn)
        wait_body_contains(driver, "Chế độ Test", timeout=12)

        # 3. Kiểm tra nút Ẩn bảng câu / Hiện bảng câu hỏi
        hide_board_btn = wait_visible(driver, (By.XPATH, "//button[contains(., 'Ẩn bảng câu')]"), timeout=8)
        safe_click(driver, hide_board_btn)
        show_board_btn = wait_visible(driver, (By.XPATH, "//button[contains(., 'Hiện bảng câu hỏi')]"), timeout=8)
        safe_click(driver, show_board_btn)
        wait_visible(driver, (By.XPATH, "//button[contains(., 'Ẩn bảng câu')]"), timeout=8)

        # 4. Chọn đáp án câu 1 -> kiểm tra trạng thái Đã làm 1/2
        opt_btn = wait_visible(
            driver,
            (By.XPATH, "//span[contains(., '(A)') and contains(., 'effective')]/ancestor::div[contains(@class, 'cursor-pointer')][1]"),
            timeout=10,
        )
        safe_click(driver, opt_btn)
        wait_body_contains(driver, "Đã làm 1/2", timeout=8)

        # 5. Bấm Nộp bài -> Modal xác nhận -> chọn Làm tiếp -> vẫn ở bài thi -> Nộp bài -> Xác nhận -> Xem lại từng câu
        submit_btn = wait_visible(driver, (By.XPATH, "//button[contains(., 'Nộp bài')]"), timeout=8)
        safe_click(driver, submit_btn)
        wait_body_contains(driver, "Xác nhận nộp bài Test?", timeout=8)

        continue_btn = wait_visible(driver, (By.XPATH, "//button[contains(., 'Làm tiếp')]"), timeout=8)
        safe_click(driver, continue_btn)
        wait_body_contains(driver, "Chế độ Test", timeout=8)

        submit_btn2 = wait_visible(driver, (By.XPATH, "//button[contains(., 'Nộp bài')]"), timeout=8)
        safe_click(driver, submit_btn2)
        wait_body_contains(driver, "Xác nhận nộp bài Test?", timeout=8)

        confirm_btn = wait_visible(driver, (By.XPATH, "//button[normalize-space()='Xác nhận']"), timeout=8)
        safe_click(driver, confirm_btn)
        wait_body_contains(driver, "Kết Quả Bài Test Đọc Hiểu", timeout=10)

        review_btn = wait_visible(driver, (By.XPATH, "//button[contains(., 'Xem lại từng câu')]"), timeout=8)
        safe_click(driver, review_btn)
        wait_body_contains(driver, "Xem lại bài Test", timeout=10)

        # 6. Thoát workspace
        exit_btn = wait_visible(driver, (By.XPATH, "//button[contains(., 'Thoát')]"), timeout=8)
        safe_click(driver, exit_btn)
    finally:
        if card_id:
            api_login_as_admin(api_client)
            api_client.request("DELETE", f"/api/admin/reading/cards/{card_id}")


@pytest.mark.admin
def test_admin_reading_tabs_and_negative_search(admin_driver, base_urls):
    """Test tích cực + tiêu cực Admin Reading: chuyển các tab quản lý & lọc bài đọc không tồn tại."""
    driver = admin_driver
    driver.get(f"{base_urls['frontend']}/admin/content/reading")
    wait_document_ready(driver)
    wait_body_contains(driver, "Quản lý kho bài tập TOEIC Reading", timeout=15)

    for tab_text in ("Đoạn văn", "Thống kê", "Cấu hình", "Bài đọc"):
        btns = driver.find_elements(By.XPATH, f"//button[contains(., '{tab_text}')]")
        if btns:
            safe_click(driver, btns[0])

    search_inputs = driver.find_elements(By.XPATH, "//main//input[(contains(@placeholder, 'Tìm') or @type='search') and not(@id='admin-search')]")
    if search_inputs:
        clear_and_type(search_inputs[0], "E2E_READING_NONE_66666")
        clear_and_type(search_inputs[0], "")


@pytest.mark.student
def test_student_reading_practice_mode_immediate_feedback(student_driver, base_urls, api_client):
    """Test Reading chế độ Luyện tập: chọn đáp án xem giải thích ngay lập tức và từ vựng câu đó."""
    driver, _ = student_driver
    marker = f"[E2E-RDP-{uuid.uuid4().hex[:6]}]"
    card_id = _create_temp_reading_card(api_client, marker)
    try:
        driver.get(f"{base_urls['frontend']}/reading")
        wait_document_ready(driver)
        wait_body_contains(driver, marker, timeout=15)

        card_el = wait_visible(
            driver,
            (By.XPATH, f"//div[contains(@class, 'rounded-2xl') and .//h4[contains(., '{marker}')]]"),
            timeout=10,
        )
        safe_click(driver, card_el.find_element(By.XPATH, ".//button[contains(., 'Học ngay')]"))
        practice_btn = wait_visible(driver, (By.XPATH, "//button[.//div[normalize-space()='Luyện tập']]"), timeout=8)
        safe_click(driver, practice_btn)
        wait_body_contains(driver, "Chế độ Luyện tập", timeout=12)

        opt_a = wait_visible(
            driver,
            (By.XPATH, "//span[contains(., '(A)') and contains(., 'effective')]/ancestor::div[contains(@class, 'cursor-pointer')][1]"),
            timeout=10,
        )
        safe_click(driver, opt_a)
        wait_body_contains(driver, "Chính xác", timeout=10)
        wait_body_contains(driver, "effective", timeout=8)

        safe_click(driver, wait_visible(driver, (By.XPATH, "//button[contains(., 'Thoát')]"), timeout=8))
    finally:
        if card_id:
            api_login_as_admin(api_client)
            api_client.request("DELETE", f"/api/admin/reading/cards/{card_id}")


@pytest.mark.student
def test_student_reading_test_mode_redo_resets_progress(student_driver, base_urls, api_client):
    """Test Reading chế độ Test: nộp bài rồi bấm Làm lại bài sẽ reset sạch đáp án về 0/2."""
    driver, _ = student_driver
    marker = f"[E2E-RDR-{uuid.uuid4().hex[:6]}]"
    card_id = _create_temp_reading_card(api_client, marker)
    try:
        driver.get(f"{base_urls['frontend']}/reading")
        wait_document_ready(driver)
        wait_body_contains(driver, marker, timeout=15)

        card_el = wait_visible(
            driver,
            (By.XPATH, f"//div[contains(@class, 'rounded-2xl') and .//h4[contains(., '{marker}')]]"),
            timeout=10,
        )
        safe_click(driver, card_el.find_element(By.XPATH, ".//button[contains(., 'Học ngay')]"))
        test_btn = wait_visible(driver, (By.XPATH, "//button[.//div[normalize-space()='Test']]"), timeout=8)
        safe_click(driver, test_btn)
        wait_body_contains(driver, "Chế độ Test", timeout=12)

        opt_a = wait_visible(
            driver,
            (By.XPATH, "//span[contains(., '(A)') and contains(., 'effective')]/ancestor::div[contains(@class, 'cursor-pointer')][1]"),
            timeout=10,
        )
        safe_click(driver, opt_a)
        wait_body_contains(driver, "Đã làm 1/2", timeout=8)

        safe_click(driver, wait_visible(driver, (By.XPATH, "//button[contains(., 'Nộp bài')]"), timeout=8))
        wait_body_contains(driver, "Xác nhận nộp bài Test?", timeout=8)
        safe_click(driver, wait_visible(driver, (By.XPATH, "//button[normalize-space()='Xác nhận']"), timeout=8))
        wait_body_contains(driver, "Kết Quả Bài Test Đọc Hiểu", timeout=10)

        redo_btn = wait_visible(driver, (By.XPATH, "//button[contains(., 'Làm lại bài')]"), timeout=8)
        safe_click(driver, redo_btn)
        wait_body_contains(driver, "Đã làm 0/2", timeout=10)

        safe_click(driver, wait_visible(driver, (By.XPATH, "//button[contains(., 'Thoát')]"), timeout=8))
    finally:
        if card_id:
            api_login_as_admin(api_client)
            api_client.request("DELETE", f"/api/admin/reading/cards/{card_id}")


@pytest.mark.admin
def test_admin_reading_create_modal_and_part_filters(admin_driver, base_urls):
    """Kiểm tra Admin Reading mở modal Thêm bài đọc mới, chuyển bộ lọc Part 5/6/7 và đóng modal an toàn."""
    driver = admin_driver
    driver.get(f"{base_urls['frontend']}/admin/content/reading")
    wait_document_ready(driver)
    wait_body_contains(driver, "Quản lý kho bài tập TOEIC Reading", timeout=15)

    for label in ("Part 5", "Part 6", "Part 7", "Tất cả"):
        btns = driver.find_elements(By.XPATH, f"//button[normalize-space()='{label}' or contains(., '{label}')]")
        if btns:
            safe_click(driver, btns[0])

    add_btn = wait_visible(driver, (By.XPATH, "//button[contains(., 'Thêm bài đọc mới')]"), timeout=10)
    safe_click(driver, add_btn)
    wait_visible(driver, (By.XPATH, "//button[@aria-label='Đóng' or contains(., 'Hủy')]"), timeout=10)
    close_btns = driver.find_elements(By.XPATH, "//button[@aria-label='Đóng' or contains(., 'Hủy')]")
    if close_btns:
        safe_click(driver, close_btns[0])

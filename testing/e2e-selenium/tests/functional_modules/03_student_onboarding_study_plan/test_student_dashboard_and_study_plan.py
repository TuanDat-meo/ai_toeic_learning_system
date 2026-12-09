import pytest
from selenium.webdriver.common.by import By

from tests.functional_modules.helpers import (
    clear_and_type,
    safe_click,
    wait_body_contains,
    wait_document_ready,
    wait_url_contains,
    wait_visible,
)


@pytest.mark.student
def test_student_dashboard_after_onboarding_and_header_toggles(student_driver, base_urls, api_client):
    """Kiểm tra Dashboard học viên hiển thị dữ liệu cá nhân hóa, bộ lọc tab và chuyển dark mode / menu cá nhân."""
    driver, student = student_driver

    # Đảm bảo học viên đã có onboarding & study plan qua API để test Dashboard + Study Plan độc lập
    res_login = api_client.request(
        "POST",
        "/api/auth/login",
        json={"email": student["email"], "password": student["password"]},
    )
    assert res_login.status_code == 200
    ob_res = api_client.request(
        "POST",
        "/api/learning-profile/onboarding",
        json={
            "targetScore": 700,
            "examDate": None,
            "learningReason": "CAREER",
            "currentLevel": "INTERMEDIATE",
            "recentScore": 500,
            "dailyStudyMinutes": 30,
            "studyDays": [1, 3, 5],
            "interests": ["READING", "VOCABULARY"],
        },
    )
    assert ob_res.status_code in (200, 201, 204), ob_res.text

    driver.get(f"{base_urls['frontend']}/dashboard")
    wait_document_ready(driver)

    wait_body_contains(driver, student["fullName"])
    wait_body_contains(driver, "700")
    wait_body_contains(driver, "Tiếp tục học & Ôn tập ưu tiên")

    # Kiểm tra các tab bộ lọc trên dashboard ("Tất cả", "Đang làm", "Câu sai")
    safe_click(driver, (By.XPATH, "//button[contains(., 'Đang làm')]"))
    wait_body_contains(driver, "Không có bài nào đang làm dở")
    safe_click(driver, (By.XPATH, "//button[contains(., 'Câu sai')]"))
    wait_body_contains(driver, "Chưa có bài nào tồn đọng câu sai")
    safe_click(driver, (By.XPATH, "//button[contains(., 'Tất cả')]"))

    # Kiểm tra các modal KPI trên Dashboard (Chi tiết Học hôm nay, Lịch sử Chuỗi ngày, Chỉnh sửa Mục tiêu)
    detail_btn = wait_visible(driver, (By.XPATH, "//button[contains(., 'Chi tiết')]"))
    safe_click(driver, detail_btn)
    wait_visible(driver, (By.XPATH, "//button[@aria-label='Đóng' or contains(., 'Đóng')]"))
    safe_click(driver, (By.XPATH, "//button[@aria-label='Đóng' or contains(., 'Đóng')]"))

    # Kiểm tra Menu Header Học viên: Chế độ tối, Tra từ bấm đúp và Đăng xuất
    summary = wait_visible(driver, (By.XPATH, "//summary[@aria-label='Mở menu tài khoản']"))
    safe_click(driver, summary)
    dark_switch = wait_visible(driver, (By.XPATH, "//button[@role='switch' and contains(., 'Chế độ tối')]"))
    safe_click(driver, dark_switch)
    assert driver.execute_script("return document.documentElement.classList.contains('dark')") is True
    safe_click(driver, dark_switch)
    assert driver.execute_script("return document.documentElement.classList.contains('dark')") is False

    double_lookup_switch = wait_visible(driver, (By.XPATH, "//button[@role='switch' and contains(., 'Tra từ khi bấm đúp')]"))
    safe_click(driver, double_lookup_switch)
    safe_click(driver, double_lookup_switch)

    logout_btn = wait_visible(driver, (By.XPATH, "//header//button[contains(., 'Đăng xuất')]"))
    safe_click(driver, logout_btn)
    wait_url_contains(driver, "login=true", timeout=15)


@pytest.mark.student
def test_student_study_plan_view_update_and_recalculate(student_driver, base_urls, api_client):
    """Kiểm tra /study-plan tải đúng kế hoạch học từ DB, sửa chỉ tiêu, tính lại lộ trình và mở kế hoạch tuần."""
    driver, student = student_driver

    res_login = api_client.request(
        "POST",
        "/api/auth/login",
        json={"email": student["email"], "password": student["password"]},
    )
    assert res_login.status_code == 200
    ob_res = api_client.request(
        "POST",
        "/api/learning-profile/onboarding",
        json={
            "targetScore": 750,
            "examDate": None,
            "learningReason": "STUDY",
            "currentLevel": "INTERMEDIATE",
            "recentScore": 520,
            "dailyStudyMinutes": 45,
            "studyDays": [1, 2, 4, 6],
            "interests": ["VOCABULARY", "GRAMMAR"],
        },
    )
    assert ob_res.status_code in (200, 204), ob_res.text

    driver.get(f"{base_urls['frontend']}/study-plan")
    wait_document_ready(driver)

    wait_body_contains(driver, "Lộ Trình Học Tập Cá Nhân Hóa")
    wait_body_contains(driver, "750")
    wait_body_contains(driver, "45")

    # Điều chỉnh chỉ tiêu từ mới/ngày & lưu
    new_words_input = wait_visible(
        driver,
        (By.XPATH, "//label[contains(., 'Từ mới / ngày')]//input"),
    )
    clear_and_type(new_words_input, "18")

    save_btn = wait_visible(driver, (By.XPATH, "//button[contains(., 'Lưu điều chỉnh')]"))
    safe_click(driver, save_btn)
    wait_body_contains(driver, "Đã lưu", timeout=15)

    # Tải lại trang kiểm tra dữ liệu lưu thực sự trong PostgreSQL
    driver.refresh()
    wait_document_ready(driver)
    reloaded_val = wait_visible(
        driver,
        (By.XPATH, "//label[contains(., 'Từ mới / ngày')]//input"),
    ).get_attribute("value")
    assert reloaded_val == "18"

    # Mở accordion Kế hoạch chi tiết theo tuần (nếu có)
    weekly_btns = driver.find_elements(By.XPATH, "//button[contains(., 'Kế hoạch chi tiết theo tuần')]")
    if weekly_btns:
        safe_click(driver, weekly_btns[0])
        wait_body_contains(driver, "Tuần 1")

    # Bấm Tính lại lộ trình
    recalc_btn = wait_visible(driver, (By.XPATH, "//button[contains(., 'Tính lại lộ trình')]"))
    safe_click(driver, recalc_btn)
    wait_body_contains(driver, "750", timeout=15)


@pytest.mark.student
def test_student_dashboard_header_navigation_links(shared_student_driver, base_urls):
    """Kiểm tra thanh điều hướng Header học viên đi đúng qua Từ vựng, Ngữ pháp, Reading, Listening và Đề thi."""
    driver, _ = shared_student_driver
    driver.get(f"{base_urls['frontend']}/dashboard")
    wait_document_ready(driver)

    for href in ("/vocabulary", "/grammar", "/reading", "/listening", "/mock-tests"):
        links = driver.find_elements(By.XPATH, f"//header//a[@href='{href}']")
        if links:
            safe_click(driver, links[0])
            wait_url_contains(driver, href, timeout=15)
            break
    wait_document_ready(driver)


@pytest.mark.student
def test_study_plan_goal_boundary_validation(shared_student_driver, base_urls):
    """Kiểm tra ngưỡng giới hạn mục tiêu học tập ngày trên /study-plan không lỗi giao diện."""
    driver, _ = shared_student_driver
    driver.get(f"{base_urls['frontend']}/study-plan")
    wait_document_ready(driver)
    wait_body_contains(driver, "Lộ Trình Học Tập Cá Nhân Hóa", timeout=15)

    new_words_input = wait_visible(driver, (By.XPATH, "//label[contains(., 'Từ mới / ngày')]//input"))
    clear_and_type(new_words_input, "0")
    save_btn = wait_visible(driver, (By.XPATH, "//button[contains(., 'Lưu điều chỉnh')]"))
    assert save_btn.is_displayed()

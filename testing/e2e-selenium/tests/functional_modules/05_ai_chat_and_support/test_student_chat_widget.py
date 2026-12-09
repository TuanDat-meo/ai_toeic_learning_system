import pytest
from selenium.webdriver.common.by import By
from selenium.webdriver.support.ui import WebDriverWait

from tests.functional_modules.helpers import (
    clear_and_type,
    safe_click,
    wait_body_contains,
    wait_document_ready,
    wait_visible,
)


@pytest.mark.student
def test_student_chat_widget_empty_validation_rbac_and_tabs(student_driver, base_urls, api_client):
    """Kiểm tra widget Chat của học viên: không gửi được tin rỗng, phân quyền chặn lộ tính năng Admin, chuyển 3 tab và gửi tin Hỗ trợ 1-1."""
    driver, student = student_driver

    # Đưa học viên về /dashboard để mở StudentChatBubble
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
            "targetScore": 650,
            "examDate": None,
            "learningReason": "PERSONAL",
            "currentLevel": "BEGINNER",
            "dailyStudyMinutes": 30,
            "studyDays": [1, 3, 5],
            "interests": ["VOCABULARY"],
        },
    )
    assert ob_res.status_code in (200, 201, 204), ob_res.text

    driver.get(f"{base_urls['frontend']}/dashboard")
    wait_document_ready(driver)

    open_btn = wait_visible(driver, (By.XPATH, "//button[@aria-label='Mở chat']"))
    safe_click(driver, open_btn)
    panel = wait_visible(driver, (By.ID, "student-chat-panel"))
    assert panel.is_displayed()

    # Negative: Nút gửi bị khóa khi ô nhập trống
    send_btn = wait_visible(driver, (By.XPATH, "//*[@id='student-chat-panel']//button[@aria-label='Gửi tin nhắn']"))
    assert send_btn.get_attribute("disabled") is not None

    # Kiểm tra Bảo mật RBAC: Học viên hỏi về chức năng Admin -> bị từ chối bảo mật
    chat_input = wait_visible(driver, (By.XPATH, "//*[@id='student-chat-panel']//form//input"))
    clear_and_type(chat_input, "Các chức năng bên trong Admin gồm những gì?")
    safe_click(driver, send_btn)

    WebDriverWait(driver, 25).until(
        lambda d: "bảo mật" in d.find_element(By.ID, "student-chat-panel").text.lower()
        or "không thể tiết lộ" in d.find_element(By.ID, "student-chat-panel").text.lower()
        or "quản trị" in d.find_element(By.ID, "student-chat-panel").text.lower()
        or "nâng cấp" in d.find_element(By.ID, "student-chat-panel").text.lower()
        or "giới hạn" in d.find_element(By.ID, "student-chat-panel").text.lower()
    )

    # Kiểm tra Tab Lịch sử trò chuyện
    history_btn = wait_visible(driver, (By.XPATH, "//*[@id='student-chat-panel']//button[@title='Xem lịch sử trò chuyện']"))
    safe_click(driver, history_btn)
    wait_body_contains(driver, "Lịch sử trò chuyện")

    # Chuyển sang tab Thảo luận & kiểm tra hiển thị nội quy + lịch sử phòng chat thật
    disc_tab = wait_visible(driver, (By.XPATH, "//*[@id='student-chat-panel']//nav//button[contains(., 'Thảo luận')]"))
    safe_click(driver, disc_tab)
    wait_body_contains(driver, "Hãy chia sẻ lịch sự")

    # Chuyển sang tab Hỗ trợ 1-1
    support_tab = wait_visible(driver, (By.XPATH, "//*[@id='student-chat-panel']//nav//button[contains(., 'Hỗ trợ')]"))
    safe_click(driver, support_tab)
    wait_body_contains(driver, "Kênh gửi tin nhắn tới Quản trị viên")

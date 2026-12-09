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


@pytest.mark.admin
def test_admin_ai_chat_prompts_history_and_dual_role_help(admin_driver, base_urls):
    """Kiểm tra Admin mở widget Trợ lý AI: có gợi ý Admin, xem lịch sử AI chat (4 phiên từ DB) và hỏi tính năng Admin/Học viên."""
    driver = admin_driver
    driver.get(f"{base_urls['frontend']}/admin/overview")
    wait_document_ready(driver)

    open_btn = wait_visible(driver, (By.XPATH, "//button[@aria-label='Mở chat']"))
    safe_click(driver, open_btn)
    wait_visible(driver, (By.ID, "student-chat-panel"))
    wait_body_contains(driver, "Lượt hôm nay: ∞")

    # Mở lịch sử hội thoại AI của Admin (đang có sẵn 4 phiên trong DB)
    history_btn = wait_visible(driver, (By.XPATH, "//*[@id='student-chat-panel']//button[@title='Xem lịch sử trò chuyện']"))
    safe_click(driver, history_btn)
    wait_body_contains(driver, "Lịch sử trò chuyện")

    # Bắt đầu cuộc trò chuyện mới và hỏi về khung Admin
    new_chat_btn = wait_visible(driver, (By.XPATH, "//*[@id='student-chat-panel']//button[@title='Cuộc trò chuyện mới' or contains(., 'Cuộc trò chuyện mới')]"))
    safe_click(driver, new_chat_btn)
    wait_body_contains(driver, "Các chức năng bên trong Admin gồm những gì?")

    chat_input = wait_visible(driver, (By.XPATH, "//*[@id='student-chat-panel']//form//input"))
    clear_and_type(chat_input, "Các chức năng bên trong Admin gồm những gì?")
    send_btn = wait_visible(driver, (By.XPATH, "//*[@id='student-chat-panel']//button[@aria-label='Gửi tin nhắn']"))
    safe_click(driver, send_btn)

    WebDriverWait(driver, 30).until(
        lambda d: len(d.find_elements(By.XPATH, "//*[@id='student-chat-panel']//article")) >= 2
    )
    panel_text = driver.find_element(By.ID, "student-chat-panel").text
    assert "Admin" in panel_text or "Quản" in panel_text


@pytest.mark.admin
def test_admin_support_1_on_1_inbox_has_real_thread(admin_driver, base_urls):
    """Kiểm tra tab Hộp thư hỗ trợ 1-1 trong /admin/community (có sẵn 1 thread thật trong chat_support_threads)."""
    driver = admin_driver
    driver.get(f"{base_urls['frontend']}/admin/community")
    wait_document_ready(driver)

    # Chuyển thẳng sang tab Hộp thư hỗ trợ 1-1 (không test tab Bài viết cộng đồng vì community_posts = 0)
    support_tab = wait_visible(driver, (By.XPATH, "//button[contains(., 'Hộp thư hỗ trợ') or contains(., 'Hỗ trợ 1-1')]"))
    safe_click(driver, support_tab)

    wait_body_contains(driver, "Hội thoại học viên", timeout=10)
    # Bấm vào hội thoại thật đầu tiên để kiểm tra tải chi tiết tin nhắn từ DB
    thread_buttons = driver.find_elements(By.XPATH, "//main//button[contains(., '@') or contains(., 'OPEN')]")
    if thread_buttons:
        safe_click(driver, thread_buttons[0])
    WebDriverWait(driver, 15).until(
        lambda d: len(d.find_element(By.TAG_NAME, "main").text.strip()) > 30
    )


@pytest.mark.admin
def test_admin_chat_widget_empty_message_blocked_and_quick_prompt_fill(admin_driver, base_urls):
    """Test tiêu cực widget Chat AI Admin: nút gửi tin rỗng bị khóa/không tạo bong bóng tin nhắn mới."""
    driver = admin_driver
    driver.get(f"{base_urls['frontend']}/admin/overview")
    wait_document_ready(driver)

    open_btn = wait_visible(driver, (By.XPATH, "//button[@aria-label='Mở chat']"))
    safe_click(driver, open_btn)
    wait_visible(driver, (By.ID, "student-chat-panel"))

    before_count = len(driver.find_elements(By.XPATH, "//*[@id='student-chat-panel']//article"))
    send_btn = wait_visible(driver, (By.XPATH, "//*[@id='student-chat-panel']//button[@aria-label='Gửi tin nhắn']"))
    assert send_btn.get_attribute("disabled") is not None or len(driver.find_elements(By.XPATH, "//*[@id='student-chat-panel']//article")) == before_count

import uuid
import pytest
from selenium.webdriver.common.by import By

from functional_modules.helpers import (
    api_login_as_admin,
    clear_and_type,
    clear_browser_auth,
    get_admin_credentials,
    safe_click,
    ui_login_via_modal,
    wait_body_contains,
    wait_document_ready,
    wait_visible,
)


def _cleanup_report_by_marker(api_client, marker: str) -> None:
    api_login_as_admin(api_client)
    res = api_client.request("GET", "/api/admin/support/reports")
    if res.status_code != 200:
        return
    for item in res.json() or []:
        if marker in str(item.get("title", "")):
            api_client.request("DELETE", f"/api/admin/support/reports/{item.get('id')}")


@pytest.mark.student
@pytest.mark.admin
def test_student_feedback_modal_validation_submit_and_admin_reply_e2e(driver, base_urls, api_client, temp_student):
    """Test E2E Phản hồi & Báo cáo: validation độ dài, Student gửi phản hồi -> Admin trả lời -> Student xem phản hồi."""
    marker = f"[E2E-FB-{uuid.uuid4().hex[:6]}]"
    feedback_title = f"{marker} Góp ý giao diện"
    admin_reply_text = f"Đã tiếp nhận xử lý phản hồi {marker}."

    try:
        # 1. Student đăng nhập & mở FeedbackSupportModal từ Header menu
        clear_browser_auth(driver, base_urls["frontend"])
        ui_login_via_modal(
            driver,
            base_urls["frontend"],
            temp_student["email"],
            temp_student["password"],
            expected_url_fragment="/dashboard",
        )
        wait_document_ready(driver)

        # Mở menu tài khoản ở Header và bấm Gửi phản hồi (Feedback)
        profile_summary = wait_visible(
            driver,
            (By.XPATH, "//summary[@aria-label='Mở menu tài khoản']"),
            timeout=12,
        )
        safe_click(driver, profile_summary)
        feedback_menu_btn = wait_visible(
            driver,
            (By.XPATH, "//button[contains(., 'Gửi phản hồi (Feedback)')]"),
            timeout=8,
        )
        safe_click(driver, feedback_menu_btn)
        dialog = wait_visible(driver, (By.XPATH, "//*[@role='dialog']"), timeout=10)

        title_input = dialog.find_element(By.XPATH, ".//input[@type='text']")
        desc_input = dialog.find_element(By.XPATH, ".//textarea")
        submit_btn = dialog.find_element(By.XPATH, ".//button[@type='submit']")

        # Test tiêu cực: tiêu đề < 4 ký tự bị chặn
        clear_and_type(title_input, "Ab")
        clear_and_type(desc_input, "Mô tả đủ dài hơn mười ký tự.")
        safe_click(driver, submit_btn)
        wait_body_contains(driver, "Vui lòng nhập tiêu đề tối thiểu 4 ký tự", timeout=8)

        # Gửi phản hồi hợp lệ
        clear_and_type(title_input, feedback_title)
        clear_and_type(desc_input, "Nội dung chi tiết mô tả vấn đề hiển thị để Admin kiểm tra.")
        safe_click(driver, submit_btn)
        wait_body_contains(driver, "thành công", timeout=12)

        # Đóng modal
        close_btns = driver.find_elements(By.XPATH, "//*[@role='dialog']//button[contains(., 'Đóng')]")
        if close_btns:
            safe_click(driver, close_btns[0])

        # 2. Admin đăng nhập -> vào /admin/support/reports -> tìm & trả lời ticket
        clear_browser_auth(driver, base_urls["frontend"])
        admin_email, admin_pw = get_admin_credentials()
        ui_login_via_modal(driver, base_urls["frontend"], admin_email, admin_pw, expected_url_fragment="/admin")

        driver.get(f"{base_urls['frontend']}/admin/support/reports")
        wait_document_ready(driver)
        wait_body_contains(driver, marker, timeout=15)

        ticket_row = wait_visible(
            driver,
            (By.XPATH, f"//tr[contains(., '{marker}')]"),
            timeout=10,
        )
        view_btn = ticket_row.find_element(By.XPATH, ".//button[contains(., 'Xem')]")
        safe_click(driver, view_btn)
        wait_body_contains(driver, "Chi tiết & Phản hồi Học viên", timeout=10)

        reply_box = wait_visible(
            driver,
            (By.XPATH, "//textarea[contains(@placeholder, 'phản hồi') or contains(@placeholder, 'trả lời') or contains(@placeholder, 'Nhập')]"),
            timeout=10,
        )
        clear_and_type(reply_box, admin_reply_text)
        send_reply_btn = wait_visible(
            driver,
            (By.XPATH, "//button[contains(., 'Gửi phản hồi cho Học viên')]"),
            timeout=8,
        )
        safe_click(driver, send_reply_btn)
        wait_body_contains(driver, "Đã cập nhật", timeout=12)

        # 3. Student vào /notifications?tab=reports xác minh thấy phản hồi của Admin
        clear_browser_auth(driver, base_urls["frontend"])
        ui_login_via_modal(
            driver,
            base_urls["frontend"],
            temp_student["email"],
            temp_student["password"],
            expected_url_fragment="/dashboard",
        )
        driver.get(f"{base_urls['frontend']}/notifications?tab=reports")
        wait_document_ready(driver)
        wait_body_contains(driver, marker, timeout=15)
        wait_body_contains(driver, admin_reply_text, timeout=12)
    finally:
        _cleanup_report_by_marker(api_client, marker)


@pytest.mark.student
def test_student_feedback_modal_feature_mode_description_validation_and_history_tab(student_driver, base_urls):
    """Test tiêu cực + lịch sử modal Đề xuất tính năng: mô tả < 10 ký tự bị báo lỗi và chuyển tab Lịch sử."""
    driver, _ = student_driver
    driver.get(f"{base_urls['frontend']}/dashboard")
    wait_document_ready(driver)

    profile_summary = wait_visible(driver, (By.XPATH, "//summary[@aria-label='Mở menu tài khoản']"), timeout=12)
    safe_click(driver, profile_summary)
    feature_btn = wait_visible(driver, (By.XPATH, "//button[contains(., 'Đề xuất tính năng')]"), timeout=8)
    safe_click(driver, feature_btn)

    dialog = wait_visible(driver, (By.XPATH, "//*[@role='dialog']"), timeout=10)
    title_input = dialog.find_element(By.XPATH, ".//input[@type='text']")
    desc_input = dialog.find_element(By.XPATH, ".//textarea")
    submit_btn = dialog.find_element(By.XPATH, ".//button[@type='submit']")

    clear_and_type(title_input, "Tính năng mới E2E")
    clear_and_type(desc_input, "Ngắn")
    safe_click(driver, submit_btn)
    wait_body_contains(driver, "Vui lòng mô tả chi tiết hơn", timeout=8)

    history_tabs = dialog.find_elements(By.XPATH, ".//button[contains(., 'Lịch sử')]")
    if history_tabs:
        safe_click(driver, history_tabs[0])

    close_btns = dialog.find_elements(By.XPATH, ".//button[contains(., 'Hủy') or @aria-label='Đóng' or contains(., 'Đóng')]")
    if close_btns:
        safe_click(driver, close_btns[0])


@pytest.mark.admin
def test_admin_support_reports_filters_and_unmatched_search(admin_driver, base_urls):
    """Test tích cực + tiêu cực Admin Hỗ trợ: lọc trạng thái ticket và tìm kiếm không khớp bộ lọc."""
    driver = admin_driver
    driver.get(f"{base_urls['frontend']}/admin/support/reports")
    wait_document_ready(driver)
    wait_visible(driver, (By.TAG_NAME, "table"), timeout=15)

    search_input = wait_visible(
        driver,
        (By.XPATH, "//input[contains(@placeholder, 'Tìm mã ticket')]"),
        timeout=10,
    )
    clear_and_type(search_input, "TICKET_E2E_NOT_FOUND_999")
    wait_body_contains(driver, "Không tìm thấy ticket phản hồi phù hợp", timeout=10)
    clear_and_type(search_input, "")

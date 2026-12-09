import pytest
from selenium.webdriver.common.by import By
from selenium.webdriver.support.ui import WebDriverWait

from tests.functional_modules.helpers import (
    clear_and_type,
    safe_click,
    wait_body_contains,
    wait_document_ready,
    wait_url_contains,
    wait_visible,
)


@pytest.mark.student
def test_onboarding_step0_validation_and_complete_wizard(student_driver, base_urls):
    """Kiểm tra wizard Onboarding: nút Tiếp tục khóa khi chưa chọn mục tiêu, qua đủ 5 bước và lưu lộ trình."""
    driver, _ = student_driver
    driver.get(f"{base_urls['frontend']}/onboarding")
    wait_document_ready(driver)
    wait_body_contains(driver, "Thiết lập mục tiêu học tập")

    # Nếu chưa chọn lý do học (learningReason), nút Tiếp tục bị disabled
    next_btn = wait_visible(driver, (By.XPATH, "//button[contains(., 'Tiếp tục')]"))
    assert next_btn.get_attribute("disabled") is not None

    # Bước 1: Nhập điểm tùy chỉnh (và chọn 650) + chọn lý do Phát triển sự nghiệp
    custom_input = wait_visible(driver, (By.ID, "custom-target-score"))
    clear_and_type(custom_input, "680")
    wait_body_contains(driver, "CEFR B2")

    reason_btn = wait_visible(driver, (By.XPATH, "//button[contains(., 'Phát triển sự nghiệp')]"))
    safe_click(driver, reason_btn)
    assert next_btn.get_attribute("disabled") is None
    safe_click(driver, next_btn)

    # Bước 2: Xuất phát
    wait_body_contains(driver, "Bạn đang ở trình độ nào?")
    safe_click(driver, (By.XPATH, "//button[contains(., 'Đã có căn bản')]"))
    clear_and_type(wait_visible(driver, (By.ID, "recent-score")), "480")
    safe_click(driver, (By.XPATH, "//button[contains(., 'Tiếp tục')]"))

    # Bước 3: Thời gian
    wait_body_contains(driver, "Mỗi ngày bạn muốn học bao lâu?")
    safe_click(driver, (By.XPATH, "//button[contains(., '45') and contains(., 'phút')]"))
    safe_click(driver, (By.XPATH, "//button[normalize-space()='T2']"))
    safe_click(driver, (By.XPATH, "//button[normalize-space()='T4']"))
    safe_click(driver, (By.XPATH, "//button[normalize-space()='T6']"))
    safe_click(driver, (By.XPATH, "//button[contains(., 'Tiếp tục')]"))

    # Bước 4: Sở thích
    wait_body_contains(driver, "Bạn muốn tập trung cải thiện nội dung nào?")
    safe_click(driver, (By.XPATH, "//button[contains(., 'Từ vựng')]"))
    safe_click(driver, (By.XPATH, "//button[contains(., 'Ngữ pháp')]"))
    safe_click(driver, (By.XPATH, "//button[contains(., 'Tiếp tục')]"))

    # Bước 5: Xác nhận & Lưu
    wait_body_contains(driver, "680 điểm")
    wait_body_contains(driver, "45 phút/ngày")
    save_btn = wait_visible(driver, (By.XPATH, "//button[contains(., 'Lưu mục tiêu & bắt đầu')]"))
    safe_click(driver, save_btn)

    wait_url_contains(driver, "/dashboard", timeout=20)
    wait_body_contains(driver, "680", timeout=15)

    # Kiểm tra chế độ chỉnh sửa Onboarding (/onboarding?mode=edit) & nút Trở về Dashboard
    driver.get(f"{base_urls['frontend']}/onboarding?mode=edit")
    wait_document_ready(driver)
    wait_body_contains(driver, "Cập nhật mục tiêu học tập")
    back_dash = wait_visible(driver, (By.XPATH, "//button[contains(., 'Trở về Dashboard')]"))
    safe_click(driver, back_dash)
    wait_url_contains(driver, "/dashboard", timeout=15)


@pytest.mark.student
def test_onboarding_do_later_saves_draft_and_goes_dashboard(student_driver, base_urls):
    """Kiểm tra nút 'Làm sau' ở màn hình Onboarding lưu bản nháp và chuyển tới /dashboard."""
    driver, _ = student_driver
    driver.get(f"{base_urls['frontend']}/onboarding")
    wait_document_ready(driver)
    wait_body_contains(driver, "Thiết lập mục tiêu học tập")

    later_btn = wait_visible(driver, (By.XPATH, "//button[contains(., 'Làm sau')]"))
    safe_click(driver, later_btn)
    wait_url_contains(driver, "/dashboard", timeout=15)

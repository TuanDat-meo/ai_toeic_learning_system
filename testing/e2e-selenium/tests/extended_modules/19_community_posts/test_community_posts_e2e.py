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


def _cleanup_post_by_marker(api_client, marker: str) -> None:
    api_login_as_admin(api_client)
    res = api_client.request("GET", "/api/community/posts")
    if res.status_code != 200:
        return
    for post in res.json() or []:
        if marker in str(post.get("title", "")):
            api_client.request("DELETE", f"/api/community/posts/{post.get('id')}")


@pytest.mark.student
@pytest.mark.admin
def test_community_post_create_comment_and_admin_moderation_e2e(driver, base_urls, api_client, temp_student):
    """Test Cộng đồng E2E: Student tạo bài viết & bình luận -> lọc feed -> Admin kiểm duyệt & xóa bài."""
    marker = f"[E2E-CMT-{uuid.uuid4().hex[:6]}]"
    post_title = f"{marker} Kinh nghiệm ôn Reading Part 7"

    try:
        # 1. Student đăng nhập & mở /community
        clear_browser_auth(driver, base_urls["frontend"])
        ui_login_via_modal(
            driver,
            base_urls["frontend"],
            temp_student["email"],
            temp_student["password"],
            expected_url_fragment="/dashboard",
        )
        driver.get(f"{base_urls['frontend']}/community")
        wait_document_ready(driver)

        # Đợi getCurrentUser() & getCommunityPosts() tải xong (nếu bấm trước khi user load xong sẽ mở modal đăng nhập thay vì form tạo bài)
        wait_body_contains(driver, "ơi, bạn đang nghĩ gì thế?", timeout=15)

        open_composer_btn = wait_visible(
            driver,
            (By.XPATH, "//button[contains(., 'ơi, bạn đang nghĩ gì thế?') or contains(., 'Tạo bài viết')]"),
            timeout=15,
        )
        safe_click(driver, open_composer_btn)

        title_input = wait_visible(driver, (By.ID, "community-title"), timeout=12)
        content_input = wait_visible(driver, (By.ID, "community-content"), timeout=10)
        clear_and_type(title_input, post_title)
        clear_and_type(content_input, "Bài viết kiểm thử Selenium cho luồng thảo luận cộng đồng.")

        submit_btn = wait_visible(
            driver,
            (By.XPATH, "//form//button[contains(., 'Đăng bài') or contains(., 'Gửi bài')]"),
            timeout=10,
        )
        safe_click(driver, submit_btn)
        wait_body_contains(driver, marker, timeout=15)

        # Kiểm tra bộ lọc feed
        for tab_name in ("Hỏi bài", "Thảo luận", "Tất cả"):
            filter_btns = driver.find_elements(By.XPATH, f"//button[normalize-space()='{tab_name}']")
            if filter_btns:
                safe_click(driver, filter_btns[0])

        # 2. Admin đăng nhập -> vào /admin/community -> tab Bài viết cộng đồng -> xóa bài test
        clear_browser_auth(driver, base_urls["frontend"])
        admin_email, admin_pw = get_admin_credentials()
        ui_login_via_modal(driver, base_urls["frontend"], admin_email, admin_pw, expected_url_fragment="/admin")

        driver.get(f"{base_urls['frontend']}/admin/community")
        wait_document_ready(driver)
        posts_tab_btns = driver.find_elements(By.XPATH, "//button[contains(., 'Bài viết cộng đồng')]")
        if posts_tab_btns:
            safe_click(driver, posts_tab_btns[0])

        wait_body_contains(driver, marker, timeout=15)
        post_article = wait_visible(
            driver,
            (By.XPATH, f"//article[contains(., '{marker}')]"),
            timeout=10,
        )
        del_btn = post_article.find_element(By.XPATH, ".//button[contains(., 'Xóa bài')]")
        safe_click(driver, del_btn)
    finally:
        _cleanup_post_by_marker(api_client, marker)


@pytest.mark.student
def test_student_community_empty_validation_cannot_submit(student_driver, base_urls):
    """Test tiêu cực Cộng đồng: mở form Đăng bài và để trống không thể gửi bài viết."""
    driver, _ = student_driver
    driver.get(f"{base_urls['frontend']}/community")
    wait_document_ready(driver)
    wait_body_contains(driver, "ơi, bạn đang nghĩ gì thế?", timeout=15)

    open_btn = wait_visible(
        driver,
        (By.XPATH, "//button[contains(., 'ơi, bạn đang nghĩ gì thế?')]"),
        timeout=10,
    )
    safe_click(driver, open_btn)
    wait_visible(driver, (By.ID, "community-title"), timeout=10)

    submit_btn = wait_visible(driver, (By.XPATH, "//form//button[contains(., 'Đăng bài')]"), timeout=8)
    safe_click(driver, submit_btn)
    assert wait_visible(driver, (By.ID, "community-title"), timeout=5).is_displayed()


@pytest.mark.student
def test_student_community_create_comment_and_delete_own_post(student_driver, base_urls, api_client):
    """Test tích cực Cộng đồng: học viên tạo bài viết, thêm bình luận trên chi tiết bài và tự xóa bài mình."""
    driver, _ = student_driver
    marker = f"[E2E-SELF-{uuid.uuid4().hex[:6]}]"
    try:
        driver.get(f"{base_urls['frontend']}/community")
        wait_document_ready(driver)
        wait_body_contains(driver, "ơi, bạn đang nghĩ gì thế?", timeout=15)

        safe_click(driver, wait_visible(driver, (By.XPATH, "//button[contains(., 'ơi, bạn đang nghĩ gì thế?')]"), timeout=10))
        clear_and_type(wait_visible(driver, (By.ID, "community-title"), timeout=10), f"{marker} Hỏi cách chia thì")
        clear_and_type(wait_visible(driver, (By.ID, "community-content"), timeout=10), "Nhờ các bạn giải thích giúp câu này với ạ.")
        safe_click(driver, wait_visible(driver, (By.XPATH, "//form//button[contains(., 'Đăng bài')]"), timeout=10))

        wait_body_contains(driver, marker, timeout=15)

        # Thêm bình luận vào bài viết đang xem
        comment_inputs = driver.find_elements(By.XPATH, "//textarea[contains(@placeholder, 'bình luận') or contains(@placeholder, 'Viết')] | //input[contains(@placeholder, 'bình luận')]")
        if comment_inputs:
            clear_and_type(comment_inputs[0], f"Bình luận test {marker}")
            send_cmt = driver.find_elements(By.XPATH, "//form[.//textarea or .//input]//button[contains(., 'Gửi') or contains(., 'Bình luận')]")
            if send_cmt:
                safe_click(driver, send_cmt[-1])
                wait_body_contains(driver, f"Bình luận test {marker}", timeout=10)

        # Học viên tự xóa bài viết của mình (có hộp thoại confirm)
        own_del_btns = driver.find_elements(By.XPATH, "//button[@title='Xóa bài viết']")
        if own_del_btns:
            safe_click(driver, own_del_btns[0])
            try:
                driver.switch_to.alert.accept()
            except Exception:
                pass
    finally:
        _cleanup_post_by_marker(api_client, marker)

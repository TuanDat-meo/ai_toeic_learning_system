import pytest
from selenium.webdriver.common.by import By
from selenium.webdriver.support.ui import WebDriverWait


from tests.functional_modules.helpers import clear_browser_auth


@pytest.mark.smoke
def test_selenium_browser_and_frontend_ready(driver, base_urls):
    """Kiểm tra trình duyệt Chrome/Edge và trang đăng nhập mở thành công qua Selenium."""
    clear_browser_auth(driver, base_urls["frontend"])
    driver.get(f"{base_urls['frontend']}/login")
    WebDriverWait(driver, 15).until(
        lambda d: d.execute_script("return document.readyState") == "complete"
    )
    assert len(driver.title.strip()) > 0
    assert driver.find_element(By.TAG_NAME, "body").is_displayed()

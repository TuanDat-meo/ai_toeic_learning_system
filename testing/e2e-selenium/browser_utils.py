import os
from datetime import datetime
from pathlib import Path

from selenium import webdriver
from selenium.webdriver.chrome.options import Options as ChromeOptions
from selenium.webdriver.common.keys import Keys
from selenium.webdriver.edge.options import Options as EdgeOptions

BASE_DIR = Path(__file__).resolve().parent
SCREENSHOT_DIR = BASE_DIR / "reports" / "screenshots"


def create_webdriver():
    """Khởi tạo Chrome hoặc Edge WebDriver thông qua Selenium Manager tích hợp sẵn với cờ tăng tốc."""
    browser = os.getenv("BROWSER", "chrome").strip().lower()
    headless = os.getenv("HEADLESS", "0").strip() in ("1", "true", "yes")

    if browser == "edge":
        options = EdgeOptions()
        if headless:
            options.add_argument("--headless=new")
        options.add_argument("--window-size=1440,900")
        options.add_argument("--no-sandbox")
        options.add_argument("--disable-dev-shm-usage")
        options.add_argument("--disable-extensions")
        options.add_argument("--disable-background-networking")
        options.add_argument("--mute-audio")
        options.add_argument("--no-first-run")
        drv = webdriver.Edge(options=options)
        drv.implicitly_wait(1)
        return drv

    options = ChromeOptions()
    if headless:
        options.add_argument("--headless=new")
    options.add_argument("--window-size=1440,900")
    options.add_argument("--no-sandbox")
    options.add_argument("--disable-dev-shm-usage")
    options.add_argument("--disable-extensions")
    options.add_argument("--disable-background-networking")
    options.add_argument("--disable-default-apps")
    options.add_argument("--disable-sync")
    options.add_argument("--mute-audio")
    options.add_argument("--no-first-run")
    drv = webdriver.Chrome(options=options)
    drv.implicitly_wait(1)
    return drv


def save_failure_screenshot(web_driver, request) -> None:
    rep_call = getattr(request.node, "rep_call", None)
    if rep_call and rep_call.failed:
        try:
            SCREENSHOT_DIR.mkdir(parents=True, exist_ok=True)
            stamp = datetime.now().strftime("%Y%m%d_%H%M%S")
            safe_name = "".join(c if c.isalnum() or c in ("-", "_") else "_" for c in request.node.name)
            web_driver.save_screenshot(str(SCREENSHOT_DIR / f"{safe_name}_{stamp}.png"))
        except Exception:
            pass


def reset_ui_overlays(web_driver) -> None:
    try:
        alert = web_driver.switch_to.alert
        alert.dismiss()
    except Exception:
        pass
    try:
        web_driver.switch_to.active_element.send_keys(Keys.ESCAPE)
    except Exception:
        pass
    try:
        web_driver.execute_script("document.documentElement.classList.remove('dark');")
    except Exception:
        pass

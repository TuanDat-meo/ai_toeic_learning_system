import os
import re
import uuid
from pathlib import Path
from typing import Any, Dict, Optional, Tuple

from selenium.common.exceptions import (
    ElementClickInterceptedException,
    StaleElementReferenceException,
    TimeoutException,
)
from selenium.webdriver.common.by import By
from selenium.webdriver.common.keys import Keys
from selenium.webdriver.remote.webdriver import WebDriver
from selenium.webdriver.remote.webelement import WebElement
from selenium.webdriver.support import expected_conditions as EC
from selenium.webdriver.support.ui import WebDriverWait

DEFAULT_TIMEOUT = 15


def load_dotenv_into_map() -> Dict[str, str]:
    """Tìm ngược lên trên để đọc file .env ở thư mục gốc repo (nếu có) mà không lộ hardcoded secrets."""
    env_path = None
    for parent in Path(__file__).resolve().parents:
        candidate = parent / ".env"
        if candidate.exists():
            env_path = candidate
            break
    values: Dict[str, str] = {}
    if env_path is None:
        return values

    for raw_line in env_path.read_text(encoding="utf-8", errors="ignore").splitlines():
        line = raw_line.strip()
        if not line or line.startswith("#") or "=" not in line:
            continue
        key, val = line.split("=", 1)
        values[key.strip()] = val.strip().strip('"').strip("'")
    return values


PLACEHOLDER_ADMIN_VALUES = {
    "admin-email-tren-deploy",
    "mat-khau-admin-tren-deploy",
    "<email-admin-that>",
    "<mat-khau-admin-that>",
}


def get_admin_credentials() -> Tuple[str, str]:
    dotenv = load_dotenv_into_map()
    email = (
        os.getenv("E2E_ADMIN_EMAIL")
        or os.getenv("ADMIN_EMAIL")
        or dotenv.get("BOOTSTRAP_ADMIN_EMAIL", "")
    ).strip()
    password = (
        os.getenv("E2E_ADMIN_PASSWORD")
        or os.getenv("ADMIN_PASSWORD")
        or dotenv.get("BOOTSTRAP_ADMIN_PASSWORD", "")
    ).strip()
    if email.lower() in PLACEHOLDER_ADMIN_VALUES or password.lower() in PLACEHOLDER_ADMIN_VALUES:
        raise RuntimeError(
            "Bạn đang để giá trị mẫu placeholder cho E2E_ADMIN_EMAIL / E2E_ADMIN_PASSWORD "
            f"({email!r}). Hãy thay bằng email & mật khẩu Admin thật, hoặc xóa biến môi trường bằng: "
            "Remove-Item Env:E2E_ADMIN_EMAIL, Env:E2E_ADMIN_PASSWORD -ErrorAction SilentlyContinue"
        )
    if not email or "@" not in email or not password:
        raise RuntimeError(
            "Thiếu hoặc sai định dạng thông tin Admin (E2E_ADMIN_EMAIL / E2E_ADMIN_PASSWORD hoặc BOOTSTRAP_ADMIN_* trong .env)."
        )
    return email, password


def wait_document_ready(driver: WebDriver, timeout: int = DEFAULT_TIMEOUT) -> None:
    WebDriverWait(driver, timeout).until(
        lambda d: d.execute_script("return document.readyState") == "complete"
    )


def wait_visible(driver: WebDriver, locator: Tuple[str, str], timeout: int = DEFAULT_TIMEOUT) -> WebElement:
    return WebDriverWait(driver, timeout).until(EC.visibility_of_element_located(locator))


def wait_clickable(driver: WebDriver, locator: Tuple[str, str], timeout: int = DEFAULT_TIMEOUT) -> WebElement:
    return WebDriverWait(driver, timeout).until(EC.element_to_be_clickable(locator))


def wait_invisible(driver: WebDriver, locator: Tuple[str, str], timeout: int = DEFAULT_TIMEOUT) -> bool:
    return WebDriverWait(driver, timeout).until(EC.invisibility_of_element_located(locator))


def safe_click(driver: WebDriver, locator_or_el: Any, timeout: int = DEFAULT_TIMEOUT) -> None:
    for _ in range(3):
        try:
            el = (
                wait_clickable(driver, locator_or_el, timeout)
                if isinstance(locator_or_el, tuple)
                else locator_or_el
            )
            driver.execute_script("arguments[0].scrollIntoView({block: 'center', inline: 'nearest'});", el)
            try:
                el.click()
            except ElementClickInterceptedException:
                driver.execute_script("arguments[0].click();", el)
            return
        except StaleElementReferenceException:
            continue
    raise AssertionError(f"Không thể click element sau nhiều lần thử: {locator_or_el}")


def clear_and_type(el: WebElement, text: str) -> None:
    el._parent.execute_script("arguments[0].scrollIntoView({block: 'center', inline: 'nearest'});", el)
    try:
        el.click()
    except ElementClickInterceptedException:
        el._parent.execute_script("arguments[0].focus(); arguments[0].click();", el)
    el.send_keys(Keys.CONTROL, "a")
    el.send_keys(Keys.BACKSPACE)
    if text:
        el.send_keys(text)


def wait_body_contains(driver: WebDriver, substring: str, timeout: int = DEFAULT_TIMEOUT) -> None:
    WebDriverWait(driver, timeout).until(
        lambda d: substring.lower() in d.find_element(By.TAG_NAME, "body").text.lower()
    )


def wait_url_contains(driver: WebDriver, fragment: str, timeout: int = DEFAULT_TIMEOUT) -> None:
    WebDriverWait(driver, timeout).until(lambda d: fragment in d.current_url)


def clear_browser_auth(driver: WebDriver, frontend_url: str) -> None:
    driver.get(f"{frontend_url}/")
    wait_document_ready(driver)
    driver.execute_script(
        "try { localStorage.clear(); sessionStorage.clear(); } catch (e) {}"
    )
    driver.delete_all_cookies()


def ui_login_via_modal(
    driver: WebDriver,
    frontend_url: str,
    email: str,
    password: str,
    expected_url_fragment: Optional[str] = None,
    timeout: int = DEFAULT_TIMEOUT,
) -> None:
    driver.get(f"{frontend_url}/?login=true")
    wait_document_ready(driver, timeout)
    email_input = wait_visible(driver, (By.ID, "login-modal-email"), timeout)
    pw_input = wait_visible(driver, (By.ID, "login-modal-password"), timeout)
    clear_and_type(email_input, email)
    clear_and_type(pw_input, password)

    submit_btn = wait_clickable(
        driver,
        (By.XPATH, "//div[@role='dialog']//button[@type='submit']"),
        timeout,
    )
    safe_click(driver, submit_btn, timeout)

    if expected_url_fragment:
        wait_url_contains(driver, expected_url_fragment, timeout)
    else:
        WebDriverWait(driver, timeout).until(lambda d: "login=true" not in d.current_url)
    wait_document_ready(driver, timeout)


def api_login_as_admin(api_client) -> None:
    email, password = get_admin_credentials()
    res = api_client.request(
        "POST",
        "/api/auth/login",
        json={"email": email, "password": password},
    )
    assert res.status_code == 200, (
        f"Admin API login thất bại tới {getattr(api_client, 'api_url', '')} với email {email!r}: "
        f"{res.status_code} {res.text}. "
        "Lưu ý: Tài khoản Admin trong .env cục bộ có thể KHÁC tài khoản Admin trên server Deploy — "
        "hãy kiểm tra lại $env:E2E_ADMIN_EMAIL và $env:E2E_ADMIN_PASSWORD đúng với server bạn đang chạy test."
    )


def create_temp_user_via_admin(
    api_client,
    role: str = "STUDENT",
    full_name: str = "Selenium E2E User",
    password: str = "SelTest@12345",
) -> Dict[str, Any]:
    """Tạo tài khoản tạm qua Admin API (không spam thông báo đăng ký) để kiểm thử cô lập."""
    api_login_as_admin(api_client)
    unique_tag = uuid.uuid4().hex[:10]
    email = f"e2e.sel.{unique_tag}@test.local"
    create_res = api_client.request(
        "POST",
        "/api/admin/users",
        json={
            "fullName": f"{full_name} {unique_tag[:4]}",
            "email": email,
            "password": password,
            "role": role,
        },
    )
    assert create_res.status_code in (200, 201), f"Tạo user tạm thất bại: {create_res.status_code} {create_res.text}"

    list_res = api_client.request("GET", "/api/admin/users")
    assert list_res.status_code == 200
    matched = next((u for u in list_res.json() if u["email"].lower() == email.lower()), None)
    assert matched is not None, f"Không tìm thấy user vừa tạo {email}"
    matched["password"] = password
    return matched


def disable_user_via_admin(api_client, user_id: str) -> None:
    try:
        api_login_as_admin(api_client)
        api_client.request("DELETE", f"/api/admin/users/{user_id}")
    except Exception:
        pass


def get_browser_console_errors(driver: WebDriver) -> list[str]:
    """Thu thập log SEVERE trong trình duyệt nếu driver hỗ trợ."""
    try:
        logs = driver.get_log("browser")
        return [
            entry["message"]
            for entry in logs
            if entry.get("level") == "SEVERE"
            and "favicon" not in entry.get("message", "").lower()
        ]
    except Exception:
        return []


def unique_code(prefix: str = "SEL") -> str:
    return f"{prefix}_{uuid.uuid4().hex[:8].upper()}"


def has_text(driver: WebDriver, pattern: str, timeout: int = 5) -> bool:
    try:
        WebDriverWait(driver, timeout).until(
            lambda d: re.search(pattern, d.find_element(By.TAG_NAME, "body").text, re.IGNORECASE) is not None
        )
        return True
    except TimeoutException:
        return False

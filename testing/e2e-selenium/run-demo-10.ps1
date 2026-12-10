$ErrorActionPreference = "Stop"
$SeleniumDir = Split-Path -Parent $MyInvocation.MyCommand.Path
$RepoRoot = Resolve-Path (Join-Path $SeleniumDir "..\..")

Write-Host "============================================================" -ForegroundColor Cyan
Write-Host " DEMO 10 KICH BAN SELENIUM E2E QUAN TRONG NHAT (AI TOEIC)" -ForegroundColor Cyan
Write-Host "============================================================" -ForegroundColor Cyan

function Test-PortOpen([string]$HostName, [int]$Port) {
    try {
        $client = New-Object System.Net.Sockets.TcpClient
        $ar = $client.BeginConnect($HostName, $Port, $null, $null)
        $ok = $ar.AsyncWaitHandle.WaitOne(800, $false)
        if ($ok -and $client.Connected) {
            $client.EndConnect($ar)
            $client.Close()
            return $true
        }
        $client.Close()
        return $false
    } catch {
        return $false
    }
}

# 1. Đảm bảo Backend (8080) đang chạy
if (-not (Test-PortOpen "127.0.0.1" 8080)) {
    Write-Host "[1/3] Dang bat PostgreSQL & Backend (localhost:8080)..." -ForegroundColor Yellow
    docker start toeic-postgres toeic-backend | Out-Null
    for ($i = 0; $i -lt 45; $i++) {
        if (Test-PortOpen "127.0.0.1" 8080) { break }
        Start-Sleep -Seconds 1
    }
}
if (-not (Test-PortOpen "127.0.0.1" 8080)) {
    Write-Host "[LOI] Khong ket noi duoc Backend tai localhost:8080. Hay bat Docker Desktop truoc." -ForegroundColor Red
    Pause
    exit 1
}

# 2. Đảm bảo Frontend (3000) đang chạy theo code mới nhất
$StartedFrontend = $false
if (-not (Test-PortOpen "127.0.0.1" 3000)) {
    Write-Host "[2/3] Dang khoi dong Frontend Next.js (localhost:3000)..." -ForegroundColor Yellow
    $FrontendCmd = "cd /d `"$RepoRoot\frontend`" && set NEXT_PUBLIC_API_URL=http://localhost:8080&& npm run dev -- -p 3000"
    Start-Process -FilePath "cmd.exe" -ArgumentList "/c", $FrontendCmd -WindowStyle Minimized | Out-Null
    $StartedFrontend = $true
    for ($i = 0; $i -lt 45; $i++) {
        if (Test-PortOpen "127.0.0.1" 3000) { break }
        Start-Sleep -Seconds 1
    }
}
if (-not (Test-PortOpen "127.0.0.1" 3000)) {
    Write-Host "[LOI] Khong ket noi duoc Frontend tai localhost:3000." -ForegroundColor Red
    Pause
    exit 1
}

# 3. Chạy 10 kịch bản Selenium mở Chrome trực tiếp (HEADLESS=0)
Write-Host "[3/3] Dang mo Chrome chay 10 kich ban Selenium E2E..." -ForegroundColor Green
Push-Location $SeleniumDir
try {
    $DemoHtml = Join-Path $SeleniumDir "reports\demo-10-report.html"
    $DemoDash = Join-Path $SeleniumDir "reports\demo-10-dashboard.html"
    $env:FRONTEND_URL = "http://localhost:3000"
    $env:API_URL = "http://localhost:8080"
    $env:HEADLESS = "0"
    $env:DASHBOARD_PATH = $DemoDash
    Remove-Item Env:E2E_ADMIN_EMAIL, Env:E2E_ADMIN_PASSWORD -ErrorAction SilentlyContinue

    pytest --html="$DemoHtml" `
        "tests/test_smoke_ready.py::test_selenium_browser_and_frontend_ready" `
        "tests/functional_modules/02_landing_page/test_marketing_landing.py::test_landing_login_modal_open_close_and_register_link" `
        "tests/functional_modules/01_auth_security/test_register.py::test_register_positive_creates_student_and_cleans_up" `
        "tests/functional_modules/01_auth_security/test_login.py::test_login_admin_success_and_logout" `
        "tests/functional_modules/01_auth_security/test_access_control.py::test_student_blocked_from_admin_routes[/admin/users]" `
        "tests/functional_modules/05_ai_chat_and_support/test_student_chat_widget.py::test_student_chat_widget_empty_validation_rbac_and_tabs" `
        "tests/functional_modules/06_admin_overview_and_header/test_admin_overview.py::test_admin_overview_metrics_chart_range_and_vietnamese_import_statuses" `
        "tests/functional_modules/07_admin_users/test_admin_users.py::test_admin_users_filter_search_pagination_and_negative_validation" `
        "tests/extended_modules/13_reading/test_reading.py::test_student_reading_practice_and_test_mode_e2e" `
        "tests/extended_modules/16_mock_tests/test_mock_tests.py::test_student_mock_tests_collections_and_modals"

    if (Test-Path $DemoDash) {
        Start-Process $DemoDash
    }
} finally {
    Pop-Location
}

Write-Host "`nHoan tat demo 10 kich ban Selenium!" -ForegroundColor Cyan
Read-Host "Nhan Enter de dong cua so nay"

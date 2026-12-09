param(
  [ValidateSet("deploy", "local")]
  [string]$Target = "deploy",
  [string]$Module = "all",
  [string]$AdminEmail = $env:TOEIC_ADMIN_EMAIL,
  [string]$AdminPassword = $env:TOEIC_ADMIN_PASSWORD,
  [string]$StudentEmail = "minhanh.demo@toeic.local",
  [string]$StudentPassword = "Demo@2026!"
)

$ErrorActionPreference = "Stop"
$root = Split-Path -Parent $MyInvocation.MyCommand.Path
$envFile = Join-Path $root "environments\TOEIC-AI.$Target.postman_environment.json"
$reportDir = Join-Path $root "reports"
New-Item -ItemType Directory -Force -Path $reportDir | Out-Null

if (-not (Get-Command newman -ErrorAction SilentlyContinue)) {
  throw "Chua cai 'newman'. Chay: npm install -g newman newman-reporter-htmlextra"
}

if ([string]::IsNullOrWhiteSpace($AdminEmail) -or [string]::IsNullOrWhiteSpace($AdminPassword)) {
  throw "Vui long truyen -AdminEmail va -AdminPassword (hoac dat bien moi truong TOEIC_ADMIN_EMAIL, TOEIC_ADMIN_PASSWORD)."
}

if ($Module -eq "all") {
  $collection = Join-Path $root "TOEIC-AI-Master.postman_collection.json"
  $reportFile = Join-Path $reportDir "newman-report-$Target-all.html"
} else {
  $matchedDir = Get-ChildItem -Path $root -Directory | Where-Object { $_.Name -like "$Module*" } | Select-Object -First 1
  if (-not $matchedDir) {
    throw "Khong tim thay thu muc module bat dau bang '$Module'."
  }
  $collection = Join-Path $matchedDir.FullName "$($matchedDir.Name).postman_collection.json"
  $reportFile = Join-Path $reportDir "newman-report-$Target-$($matchedDir.Name).html"
}

Write-Host "Running Newman collection: $collection"
Write-Host "Environment: $envFile"

newman run $collection `
  -e $envFile `
  --env-var "adminEmail=$AdminEmail" `
  --env-var "adminPassword=$AdminPassword" `
  --env-var "studentEmail=$StudentEmail" `
  --env-var "studentPassword=$StudentPassword" `
  --reporters "cli,htmlextra" `
  --reporter-htmlextra-export $reportFile `
  --reporter-htmlextra-title "TOEIC AI API Test Report ($Target)"

if ($LASTEXITCODE -ne 0) {
  exit $LASTEXITCODE
}
Write-Host "HTML Report generated at: $reportFile"

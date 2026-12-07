import { createRequire } from 'node:module';
import fs from 'node:fs';
import path from 'node:path';

const require = createRequire(import.meta.url);
const pwPath = process.env.PW_MODULE_PATH || 'playwright';
const { chromium } = require(pwPath);

const BASE_URL = (process.env.BASE_URL || 'http://localhost:3001').replace(/\/$/, '');
const SHOTS = process.env.SHOTS_DIR || path.join(process.env.TEMP || '/tmp', 'pw-screenshots');
const SAMPLES = process.env.SAMPLES_DIR || path.join(process.env.TEMP || '/tmp', 'pw-samples');
const ADMIN_EMAIL = process.env.E2E_ADMIN_EMAIL || '';
const ADMIN_PASSWORD = process.env.E2E_ADMIN_PASSWORD || '';
const STUDENT_EMAIL = process.env.E2E_STUDENT_EMAIL || '';
const STUDENT_PASSWORD = process.env.E2E_STUDENT_PASSWORD || '';
const CHROME_EXE = process.env.PW_CHROME_EXE || undefined;

if (!ADMIN_EMAIL || !ADMIN_PASSWORD) {
  throw new Error('E2E_ADMIN_EMAIL and E2E_ADMIN_PASSWORD must be provided via environment variables.');
}

fs.mkdirSync(SHOTS, { recursive: true });
fs.mkdirSync(SAMPLES, { recursive: true });

const consoleErrors = [];
const pageErrors = [];
const httpErrors = [];

function attachListeners(page, label) {
  page.on('console', (msg) => {
    if (msg.type() === 'error') {
      consoleErrors.push(`[${label}] ${msg.text()}`);
    }
  });
  page.on('pageerror', (err) => {
    pageErrors.push(`[${label}] ${err.message}`);
  });
  page.on('response', (res) => {
    if (res.status() >= 400) {
      httpErrors.push(`[${label}] HTTP ${res.status()} ${res.url()}`);
    }
  });
}

async function importViaAdminDataPage(page, contentTypeValue, filePath, screenshotName) {
  await page.goto(`${BASE_URL}/admin/data/import`, { waitUntil: 'networkidle' });
  await page.click('button:has-text("Tạo lượt nhập")');
  const select = page.locator('select').first();
  await select.waitFor({ state: 'visible', timeout: 5000 });
  const hasOption = await select.locator(`option[value="${contentTypeValue}"]`).count();
  if (!hasOption) {
    console.log(`SKIP_${contentTypeValue}_NOT_IN_IMPORT_SELECT`);
    return;
  }
  await select.selectOption(contentTypeValue);
  await page.setInputFiles('input[type="file"]', filePath);
  const submitBtn = page.locator('button:has-text("Xem trước"), button:has-text("Trích xuất")').first();
  await submitBtn.click();
  await page.waitForTimeout(1800);
  const approveAllBtn = page.locator('button:has-text("Duyệt tất cả")').first();
  if (await approveAllBtn.isVisible().catch(() => false)) {
    await approveAllBtn.click();
    await page.waitForTimeout(800);
  }
  const publishBtn = page.locator('button:has-text("Publish")').first();
  if (await publishBtn.isVisible().catch(() => false)) {
    await publishBtn.click();
    const confirmPublishBtn = page.locator('button:has-text("Xác nhận Publish")').first();
    if (await confirmPublishBtn.waitFor({ state: 'visible', timeout: 3000 }).then(() => true).catch(() => false)) {
      await confirmPublishBtn.click();
    }
    await page.waitForTimeout(2000);
  }
  if (screenshotName) {
    await page.screenshot({ path: path.join(SHOTS, screenshotName) });
  }
}

const browser = await chromium.launch({
  headless: true,
  ...(CHROME_EXE ? { executablePath: CHROME_EXE } : {}),
});

try {
  // =========================================================================
  // 1. ADMIN CONTEXT
  // =========================================================================
  const adminCtx = await browser.newContext({ viewport: { width: 1280, height: 800 } });
  const page = await adminCtx.newPage();
  attachListeners(page, 'admin');

  await page.goto(`${BASE_URL}/?login=true`, { waitUntil: 'networkidle' });
  await page.waitForSelector('input[type="email"]', { timeout: 10000 });
  await page.fill('input[type="email"]', ADMIN_EMAIL);
  await page.fill('input[type="password"]', ADMIN_PASSWORD);
  await page.click('button[type="submit"]');
  await page.waitForURL((u) => u.pathname.startsWith('/admin'), { timeout: 15000 });
  console.log('ADMIN_LOGIN_OK:', page.url());

  // Check /admin/data/import navigation links
  await page.goto(`${BASE_URL}/admin/data/import`, { waitUntil: 'networkidle' });
  await page.waitForSelector('text=Mở Ngân hàng câu hỏi', { timeout: 10000 });
  await page.waitForSelector('text=Nhập đề thi thử (ETS)', { timeout: 10000 });
  await page.screenshot({ path: path.join(SHOTS, '01-import-hub-1280.png') });

  // Import samples if provided in SAMPLES
  const samplePlan = [
    { type: 'VOCABULARY', file: 'vocab-sample.json', shot: '02-import-vocab.png' },
    { type: 'GRAMMAR', file: 'grammar-sample.json', shot: '03-import-grammar.png' },
    { type: 'READING', file: 'reading-sample.json', shot: '04-import-reading.png' },
    { type: 'LISTENING', file: 'listening-sample.json', shot: '05-import-listening.png' },
    { type: 'QUESTION', file: 'question-sample.json', shot: '06-import-question.png' },
  ];
  for (const step of samplePlan) {
    const full = path.join(SAMPLES, step.file);
    if (fs.existsSync(full)) {
      await importViaAdminDataPage(page, step.type, full, step.shot);
      console.log(`IMPORT_${step.type}_DONE`);
    }
  }

  // Navigate to Mock Test import via link
  await page.goto(`${BASE_URL}/admin/data/import`, { waitUntil: 'networkidle' });
  await page.click('a:has-text("Nhập đề thi thử (ETS)")');
  await page.waitForURL((u) => u.pathname.includes('/admin/content/mock-tests'), { timeout: 10000 });
  await page.screenshot({ path: path.join(SHOTS, '07-admin-mock-tests.png') });

  // Check /admin/content/vocabulary
  await page.goto(`${BASE_URL}/admin/content/vocabulary`, { waitUntil: 'networkidle' });
  await page.waitForTimeout(800);
  await page.screenshot({ path: path.join(SHOTS, '08-admin-vocabulary.png') });

  // Check /admin/content/questions (all 4 pillars + Escape accessibility + 1280/1024/768)
  await page.goto(`${BASE_URL}/admin/content/questions`, { waitUntil: 'networkidle' });
  await page.waitForSelector('text=Ngân hàng câu hỏi TOEIC', { timeout: 10000 });
  await page.screenshot({ path: path.join(SHOTS, '09-qb-warehouse-1280.png') });

  // Create question + preview + save
  await page.click('button:has-text("Tạo câu hỏi mới")');
  await page.waitForSelector('#qb-question-text', { timeout: 5000 });
  await page.fill('#qb-question-text', 'E2E V2: The board ___ the budget yesterday.');
  await page.fill('#qb-opt-A', 'approved');
  await page.fill('#qb-opt-B', 'approving');
  await page.fill('#qb-opt-C', 'approve');
  await page.fill('#qb-opt-D', 'approves');
  await page.fill('#qb-explanation', 'Quá khứ đơn với yesterday.');
  await page.fill('#qb-tags', 'e2e, part5');
  await page.click('button:has-text("Xem trước học viên")');
  await page.waitForSelector('text=Đáp án đúng', { timeout: 5000 });
  await page.screenshot({ path: path.join(SHOTS, '10-qb-modal-preview.png') });
  await page.click('div[role="dialog"] button[type="submit"]');
  await page.waitForSelector('text=E2E V2: The board ___ the budget yesterday.', { timeout: 10000 });

  // Open Detail Drawer & close with Escape key (Step 5.2)
  await page.locator('button:has-text("Chi tiết")').first().click();
  await page.waitForSelector('div[role="dialog"] >> text=Chi tiết câu hỏi', { timeout: 5000 });
  await page.screenshot({ path: path.join(SHOTS, '11-qb-drawer-1280.png') });
  await page.keyboard.press('Escape');
  await page.waitForTimeout(300);

  // Stimuli sub-view
  await page.click('button:has-text("Nhóm stimulus dùng chung")');
  await page.waitForTimeout(600);
  await page.screenshot({ path: path.join(SHOTS, '12-qb-stimuli-1280.png') });

  // Import & Sync pillar -> Dry-run -> Commit -> Rollback
  await page.click('button:has-text("Nhập & đồng bộ")');
  const qbImportFile = path.join(SAMPLES, 'qb-batch-sample.json');
  if (fs.existsSync(qbImportFile)) {
    await page.waitForSelector('#qb-import-file', { timeout: 5000 });
    await page.setInputFiles('#qb-import-file', qbImportFile);
    await page.click('button:has-text("1. Chạy Dry-run")');
    await page.waitForSelector('text=Kết quả Dry-run', { timeout: 10000 });
    await page.screenshot({ path: path.join(SHOTS, '13-qb-dryrun-1280.png') });
    await page.click('button:has-text("2. Xác nhận Commit Import")');
    await page.waitForSelector('text=Kết quả Commit', { timeout: 10000 });
    await page.locator('table button:has-text("Rollback")').first().click();
    await page.waitForSelector('button:has-text("Xác nhận Rollback")', { timeout: 5000 });
    await page.click('button:has-text("Xác nhận Rollback")');
    await page.waitForSelector('text=ROLLED_BACK', { timeout: 10000 });
    await page.screenshot({ path: path.join(SHOTS, '14-qb-rollback-1280.png') });
  }
  await page.click('button:has-text("Nguồn, Đồng bộ & Backfill")');
  await page.waitForTimeout(600);
  await page.screenshot({ path: path.join(SHOTS, '15-qb-sync-1280.png') });

  // Quality pillar (Conflicts, Duplicates, AI)
  await page.click('button:has-text("Chất lượng")');
  await page.waitForTimeout(600);
  await page.screenshot({ path: path.join(SHOTS, '16-qb-conflicts-1280.png') });
  await page.click('button:has-text("Trùng lặp")');
  await page.waitForTimeout(500);
  await page.screenshot({ path: path.join(SHOTS, '17-qb-duplicates-1280.png') });
  await page.click('button:has-text("AI sinh câu từ vựng")');
  await page.waitForTimeout(500);
  await page.screenshot({ path: path.join(SHOTS, '18-qb-vocab-ai-1280.png') });

  // Trash pillar
  await page.click('button:has-text("Thùng rác")');
  await page.waitForTimeout(500);
  await page.screenshot({ path: path.join(SHOTS, '19-qb-trash-1280.png') });

  // Responsive 1024 and 768 across main views
  for (const vp of [
    { width: 1024, height: 768, tag: '1024' },
    { width: 768, height: 900, tag: '768' },
  ]) {
    await page.setViewportSize({ width: vp.width, height: vp.height });
    await page.click('button:has-text("Kho câu hỏi")');
    await page.waitForTimeout(400);
    await page.screenshot({ path: path.join(SHOTS, `20-qb-warehouse-${vp.tag}.png`) });
    await page.click('button:has-text("Nhập & đồng bộ")');
    await page.waitForTimeout(400);
    await page.screenshot({ path: path.join(SHOTS, `21-qb-import-${vp.tag}.png`) });
  }

  // =========================================================================
  // 2. SEPARATE STUDENT CONTEXT (no shared cookies)
  // =========================================================================
  if (STUDENT_EMAIL && STUDENT_PASSWORD) {
    const studentCtx = await browser.newContext({ viewport: { width: 1280, height: 800 } });
    const sPage = await studentCtx.newPage();
    attachListeners(sPage, 'student');

    await sPage.goto(`${BASE_URL}/?login=true`, { waitUntil: 'networkidle' });
    await sPage.waitForSelector('input[type="email"]', { timeout: 10000 });
    await sPage.fill('input[type="email"]', STUDENT_EMAIL);
    await sPage.fill('input[type="password"]', STUDENT_PASSWORD);
    await sPage.click('button[type="submit"]');
    await sPage.waitForURL((u) => !u.searchParams.has('login'), { timeout: 15000 });
    console.log('STUDENT_LOGIN_OK:', sPage.url());

    for (const route of ['/vocabulary', '/grammar', '/reading', '/listening', '/mock-tests']) {
      await sPage.goto(`${BASE_URL}${route}`, { waitUntil: 'networkidle' });
      await sPage.waitForTimeout(600);
      await sPage.screenshot({ path: path.join(SHOTS, `22-student-${route.slice(1)}.png`) });
    }
  }

  console.log('CONSOLE_ERRORS:', JSON.stringify(consoleErrors));
  console.log('PAGE_ERRORS:', JSON.stringify(pageErrors));
  console.log('HTTP_ERRORS:', JSON.stringify(httpErrors));
} finally {
  await browser.close();
}

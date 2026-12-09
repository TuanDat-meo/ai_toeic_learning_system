import ast
import html
import json
import os
import re
from datetime import datetime
from pathlib import Path
from typing import Any, Dict, List, Optional

BASE_DIR = Path(__file__).resolve().parent
DEFAULT_HTML_REPORT = BASE_DIR / "reports" / "selenium-report.html"
DEFAULT_DASHBOARD_PATH = BASE_DIR / "reports" / "selenium-dashboard.html"

MODULE_METADATA: Dict[str, Dict[str, str]] = {
    "01_auth_security": {
        "title": "01. Xác thực & Bảo mật phân quyền (Auth & RBAC)",
        "desc": "Đăng nhập, đăng ký, quên mật khẩu OTP, OAuth callback lỗi, bảo vệ route ẩn danh & chặn Học viên vào Admin.",
    },
    "02_landing_page": {
        "title": "02. Trang chủ giới thiệu (Landing & Marketing)",
        "desc": "Hero, lộ trình 3 bước, danh sách gói học công khai từ DB, mở/đóng Login Modal & điều hướng đăng ký.",
    },
    "03_student_onboarding_study_plan": {
        "title": "03. Khảo sát mục tiêu, Dashboard & Lộ trình học",
        "desc": "Onboarding 5 bước, nút Làm sau, chế độ sửa mục tiêu, KPI Dashboard, Dark mode/Tra từ & chỉnh sửa Study Plan.",
    },
    "04_student_billing": {
        "title": "04. Gói học & Thanh toán học viên (Student Billing)",
        "desc": "Xem gói hiện tại, lịch sử giao dịch, chọn gói nâng cấp và khởi tạo đơn thanh toán VietQR.",
    },
    "05_ai_chat_and_support": {
        "title": "05. Trợ lý Chat AI & Hỗ trợ 1-1",
        "desc": "Validate tin rỗng, RBAC chặn học viên hỏi chức năng Admin, lịch sử AI chat, thảo luận & hộp thư hỗ trợ 1-1.",
    },
    "06_admin_overview_and_header": {
        "title": "06. Tổng quan Admin, Chuông thông báo & Hồ sơ",
        "desc": "Redirect /admin, biểu đồ 7/30 ngày, trạng thái tiếng Việt, tìm kiếm nhanh Header, thông báo & lịch sử thao tác.",
    },
    "07_admin_users": {
        "title": "07. Quản lý tài khoản & Phân quyền (Admin Users)",
        "desc": "Tìm kiếm, lọc vai trò/trạng thái, phân trang, tự bảo vệ tài khoản Admin, validation tiêu cực & CRUD tạo/sửa/khóa/mở.",
    },
    "08_admin_billing": {
        "title": "08. Quản lý Gói học & Giao dịch (Admin Billing)",
        "desc": "Tab Gói học & Lượt mua, tạo/sửa/xóa gói nháp, lọc trạng thái/cổng VietQR và xem chi tiết hóa đơn giao dịch.",
    },
    "09_admin_data_import": {
        "title": "09. Quản lý Nhập dữ liệu hệ thống (Data Import)",
        "desc": "Mở modal Tạo lượt nhập, khóa nút xử lý khi chưa chọn file và từ chối an toàn file sai định dạng (.bin).",
    },
    "10_admin_settings": {
        "title": "10. Cài đặt hệ thống (System Settings)",
        "desc": "Nút Khôi phục, validate tên hệ thống/email sai, lưu cấu hình vào PostgreSQL và khôi phục nguyên trạng.",
    },
    "11_vocabulary": {
        "title": "11. Kho Từ vựng TOEIC (Vocabulary Student & Admin)",
        "desc": "Thống kê từ vựng, cập nhật mục tiêu ngày, kiểm tra ôn tập đến hạn, mở bộ từ học & quản trị các tab Kho từ vựng.",
    },
    "12_grammar": {
        "title": "12. Chuyên đề Ngữ pháp (Grammar Student & Admin)",
        "desc": "Danh sách chuyên đề ngữ pháp, modal lý thuyết, điều hướng sổ tay & quản trị câu hỏi/bẫy đề thi.",
    },
    "13_reading": {
        "title": "13. Luyện đọc Reading (Practice & Test Mode)",
        "desc": "Chọn chế độ Luyện tập vs Test, Ẩn/Hiện bảng câu hỏi, xác nhận Làm tiếp/Nộp bài, chấm điểm & Xem lại từng câu.",
    },
    "14_listening": {
        "title": "14. Luyện nghe Listening (Dictation & Part 1–4)",
        "desc": "Chuyển đổi tab Dictation và Part 1–4, mở bài luyện nghe học viên & quản trị danh mục bài nghe Admin.",
    },
    "15_question_bank": {
        "title": "15. Ngân hàng câu hỏi TOEIC (Question Bank)",
        "desc": "Chuyển đổi 4 quy trình Kho câu hỏi / Import / Chất lượng / Thùng rác, Stimulus dùng chung & lọc tìm kiếm.",
    },
    "16_mock_tests": {
        "title": "16. Phòng Thi thử TOEIC (Mock Tests)",
        "desc": "Bộ lọc Collection đề thi, mở luyện tập/thi thử học viên & quản lý bài làm, quy đổi điểm TOEIC Admin.",
    },
    "17_notifications_announcements": {
        "title": "17. Thông báo hệ thống (Announcements & Notifications)",
        "desc": "Validate rỗng, Admin phát sóng thông báo mới -> Học viên xem, lọc & đánh dấu đã đọc -> dọn dẹp sạch.",
    },
    "18_feedback_and_reports": {
        "title": "18. Phản hồi & Báo lỗi Ticket (Feedback & Support Reports)",
        "desc": "Validate độ dài modal Gửi phản hồi -> Học viên gửi ticket -> Admin xử lý & phản hồi -> Học viên kiểm tra kết quả.",
    },
    "19_community_posts": {
        "title": "19. Cộng đồng học tập (Community Posts & Moderation)",
        "desc": "Học viên tạo bài thảo luận mới, lọc feed Hỏi bài/Thảo luận -> Admin kiểm duyệt & xóa bài kiểm thử.",
    },
    "20_admin_ai_and_analytics": {
        "title": "20. Kiểm duyệt AI, Đề xuất BKT & Phân tích Listening",
        "desc": "Lọc hàng đợi Kiểm duyệt AI theo trạng thái, xem chỉ số BKT & Đề xuất và biểu đồ Phân tích tiến độ Listening.",
    },
    "other": {
        "title": "Kiểm thử Smoke & Khác",
        "desc": "Các kịch bản khởi động trình duyệt và kiểm tra kết nối cơ bản.",
    },
}


def extract_docstrings_map() -> Dict[str, str]:
    """Đọc docstring tiếng Việt của từng hàm test_* trong thư mục tests/ bằng AST (không cần import)."""
    docs: Dict[str, str] = {}
    tests_dir = BASE_DIR / "tests"
    if not tests_dir.exists():
        return docs

    for py_file in tests_dir.rglob("test_*.py"):
        try:
            tree = ast.parse(py_file.read_text(encoding="utf-8"))
        except Exception:
            continue
        rel = py_file.relative_to(BASE_DIR).as_posix()
        for node in ast.walk(tree):
            if isinstance(node, ast.FunctionDef) and node.name.startswith("test_"):
                doc = ast.get_docstring(node) or ""
                if doc:
                    docs[f"{rel}::{node.name}"] = " ".join(doc.strip().split())
    return docs


def classify_test(nodeid: str, doc: str) -> str:
    text = f"{nodeid} {doc}".lower()
    if any(k in text for k in ("blocked", "unauthenticated", "rbac", "bảo mật", "phân quyền", "disabled", "tự khóa", "sqli")):
        return "security"
    if any(k in text for k in ("negative", "tiêu cực", "invalid", "duplicate", "wrong_password", "validation", "bỏ trống", "sai", "rỗng", "error")):
        return "negative"
    return "positive"


def category_badge(cat: str) -> tuple[str, str]:
    if cat == "security":
        return "Bảo mật / RBAC", "badge-security"
    if cat == "negative":
        return "Tiêu cực / Validate", "badge-negative"
    return "Tích cực (Positive)", "badge-positive"


def parse_module_key(nodeid: str) -> str:
    m = re.search(r"(?:functional_modules|extended_modules)/([^/]+)/", nodeid.replace("\\", "/"))
    if m and m.group(1) in MODULE_METADATA:
        return m.group(1)
    return "other"


def format_duration_hms(seconds: float) -> str:
    total = max(0, int(round(seconds)))
    mins, secs = divmod(total, 60)
    hours, mins = divmod(mins, 60)
    if hours > 0:
        return f"{hours:02d}:{mins:02d}:{secs:02d}"
    return f"{mins:02d}m {secs:02d}s"


def parse_duration_seconds(val: Any) -> float:
    if isinstance(val, (int, float)):
        return float(val)
    if isinstance(val, str):
        parts = val.strip().split(":")
        try:
            if len(parts) == 3:
                return int(parts[0]) * 3600 + int(parts[1]) * 60 + float(parts[2])
            if len(parts) == 2:
                return int(parts[0]) * 60 + float(parts[1])
            return float(val)
        except ValueError:
            return 0.0
    return 0.0


def load_records_from_pytest_html(html_path: Path) -> Optional[Dict[str, Any]]:
    raw = html_path.read_text(encoding="utf-8")
    marker = 'data-jsonblob="'
    idx = raw.find(marker)
    if idx == -1:
        return None
    start = idx + len(marker)
    end = raw.find('"', start)
    if end == -1:
        return None
    data = json.loads(html.unescape(raw[start:end]))

    gen_match = re.search(r"Report generated on\s+([^\n<]+?)\s+by", raw)
    generated_at = gen_match.group(1).strip() if gen_match else datetime.now().strftime("%d-%b-%Y at %H:%M:%S")
    dur_match = re.search(r"\d+\s+tests?\s+took\s+([0-9:.]+)", raw)
    total_duration_str = dur_match.group(1).strip() if dur_match else ""

    docs = extract_docstrings_map()
    records: List[Dict[str, Any]] = []
    for nodeid, entries in (data.get("tests") or {}).items():
        if not entries:
            continue
        chosen = entries[-1]
        for e in entries:
            if str(e.get("result", "")).lower() in ("failed", "error"):
                chosen = e
                break

        base_nodeid = re.sub(r"\[.*\]$", "", nodeid.replace("\\", "/"))
        param_match = re.search(r"(\[.*\])$", nodeid)
        param_suffix = f" — Tham số {param_match.group(1)}" if param_match else ""
        doc = docs.get(base_nodeid, "")
        records.append({
            "nodeid": nodeid.replace("\\", "/"),
            "func_name": nodeid.split("::")[-1],
            "file": nodeid.split("::")[0].replace("\\", "/"),
            "docstring": (doc + param_suffix).strip(),
            "outcome": str(chosen.get("result", "unknown")).lower(),
            "duration": parse_duration_seconds(chosen.get("duration", 0)),
            "log": chosen.get("log", ""),
            "module": parse_module_key(nodeid),
            "category": classify_test(nodeid, doc),
        })

    return {
        "generated_at": generated_at,
        "total_duration": parse_duration_seconds(total_duration_str) if total_duration_str else sum(r["duration"] for r in records),
        "environment": data.get("environment") or {},
        "records": records,
    }


def render_dashboard_html(
    records: List[Dict[str, Any]],
    generated_at: str,
    total_duration: float,
    environment: Optional[Dict[str, Any]] = None,
    target_frontend_url: str = "",
    target_api_url: str = "",
) -> str:
    env = environment or {}
    total = len(records)
    passed = sum(1 for r in records if r["outcome"] == "passed")
    failed = sum(1 for r in records if r["outcome"] in ("failed", "error"))
    skipped = sum(1 for r in records if r["outcome"] == "skipped")
    pass_rate = round((passed / total) * 100, 1) if total else 0.0

    pos_count = sum(1 for r in records if r["category"] == "positive")
    neg_count = sum(1 for r in records if r["category"] == "negative")
    sec_count = sum(1 for r in records if r["category"] == "security")

    grouped: Dict[str, List[Dict[str, Any]]] = {}
    for rec in records:
        grouped.setdefault(rec["module"], []).append(rec)

    ordered_keys = [k for k in MODULE_METADATA if k in grouped]
    for k in grouped:
        if k not in ordered_keys:
            ordered_keys.append(k)

    # SVG donut ring math (r = 54, C = 2*pi*54 = 339.292)
    circ = 339.292
    pass_arc = circ * (passed / total) if total else 0.0
    fail_arc = circ * (failed / total) if total else 0.0
    skip_arc = circ * (skipped / total) if total else 0.0

    module_bars_html = []
    module_sections_html = []

    for mod_key in ordered_keys:
        items = grouped[mod_key]
        meta = MODULE_METADATA.get(mod_key, MODULE_METADATA["other"])
        m_total = len(items)
        m_pass = sum(1 for x in items if x["outcome"] == "passed")
        m_fail = sum(1 for x in items if x["outcome"] in ("failed", "error"))
        m_dur = sum(x["duration"] for x in items)
        m_pct = round((m_pass / m_total) * 100) if m_total else 0

        module_bars_html.append(f"""
        <a href="#mod-{html.escape(mod_key)}" class="bar-row">
          <div class="bar-meta">
            <span class="bar-title">{html.escape(meta['title'])}</span>
            <span class="bar-count">{m_pass}/{m_total} đạt · {format_duration_hms(m_dur)}</span>
          </div>
          <div class="bar-track">
            <div class="bar-fill {'bar-fill-fail' if m_fail else ''}" style="width:{m_pct}%"></div>
          </div>
        </a>
        """)

        rows_html = []
        for idx, r in enumerate(items, start=1):
            cat_label, cat_cls = category_badge(r["category"])
            outcome = r["outcome"]
            status_label = "PASSED" if outcome == "passed" else outcome.upper()
            status_cls = "st-pass" if outcome == "passed" else ("st-skip" if outcome == "skipped" else "st-fail")
            desc_text = r["docstring"] or f"Kiểm thử chức năng {r['func_name']}"
            log_block = ""
            if outcome in ("failed", "error") and r.get("log"):
                log_block = f"""<details class="err-log"><summary>Xem chi tiết lỗi / stacktrace</summary><pre>{html.escape(str(r['log']))}</pre></details>"""

            rows_html.append(f"""
            <tr class="test-row" data-status="{html.escape(outcome)}" data-cat="{html.escape(r['category'])}" data-search="{html.escape((r['func_name'] + ' ' + desc_text + ' ' + meta['title']).lower())}">
              <td class="col-idx">{idx:02d}</td>
              <td class="col-name">
                <div class="tc-desc">{html.escape(desc_text)}</div>
                <div class="tc-fn"><code>{html.escape(r['file'])} :: {html.escape(r['func_name'])}</code></div>
                {log_block}
              </td>
              <td class="col-cat"><span class="badge {cat_cls}">{html.escape(cat_label)}</span></td>
              <td class="col-dur">{r['duration']:.1f}s</td>
              <td class="col-st"><span class="status-pill {status_cls}">{html.escape(status_label)}</span></td>
            </tr>
            """)

        badge_cls = "mod-badge-ok" if m_fail == 0 else "mod-badge-fail"
        module_sections_html.append(f"""
        <section class="module-card" id="mod-{html.escape(mod_key)}">
          <div class="module-head" onclick="this.parentElement.classList.toggle('collapsed')">
            <div>
              <h3>{html.escape(meta['title'])}</h3>
              <p>{html.escape(meta['desc'])}</p>
            </div>
            <div class="module-stats">
              <span class="mod-time">{format_duration_hms(m_dur)}</span>
              <span class="mod-badge {badge_cls}">{m_pass}/{m_total} Passed</span>
            </div>
          </div>
          <div class="table-wrap">
            <table>
              <thead>
                <tr>
                  <th style="width:52px">STT</th>
                  <th>Kịch bản kiểm thử &amp; Mô tả chi tiết</th>
                  <th style="width:165px">Phân loại</th>
                  <th style="width:90px">Thời gian</th>
                  <th style="width:110px">Kết quả</th>
                </tr>
              </thead>
              <tbody>
                {"".join(rows_html)}
              </tbody>
            </table>
          </div>
        </section>
        """)

    fe_url = target_frontend_url or os.getenv("FRONTEND_URL", "https://toeic-learning-vn-2026.duckdns.org")
    api_url = target_api_url or os.getenv("API_URL", fe_url)
    py_ver = env.get("Python", "3.14")
    plat = env.get("Platform", "Windows")
    pkgs = env.get("Packages") or {}
    pytest_ver = pkgs.get("pytest", "9.x")

    return f"""<!DOCTYPE html>
<html lang="vi">
<head>
  <meta charset="UTF-8" />
  <meta name="viewport" content="width=device-width, initial-scale=1.0" />
  <title>Báo Cáo Selenium Automation Test — TOEIC AI Learning System</title>
  <style>
    :root {{
      --bg: #f4f7fb;
      --card: #ffffff;
      --ink: #0f172a;
      --muted: #64748b;
      --line: #e2e8f0;
      --primary: #1d4ed8;
      --primary-soft: #eff6ff;
      --ok: #059669;
      --ok-soft: #ecfdf5;
      --fail: #dc2626;
      --fail-soft: #fef2f2;
      --warn: #d97706;
      --warn-soft: #fffbeb;
      --sec: #7c3aed;
      --sec-soft: #f5f3ff;
    }}
    * {{ box-sizing: border-box; }}
    body {{
      margin: 0;
      font-family: "Segoe UI", system-ui, -apple-system, Roboto, sans-serif;
      background: var(--bg);
      color: var(--ink);
      line-height: 1.5;
    }}
    .container {{
      max-width: 1320px;
      margin: 0 auto;
      padding: 28px 20px 64px;
    }}
    .hero {{
      background: linear-gradient(135deg, #0f172a 0%, #1e3a8a 60%, #1d4ed8 100%);
      color: #fff;
      border-radius: 20px;
      padding: 28px 32px;
      box-shadow: 0 18px 40px rgba(15, 23, 42, 0.14);
      display: flex;
      flex-wrap: wrap;
      justify-content: space-between;
      gap: 20px;
      align-items: center;
    }}
    .hero-eyebrow {{
      display: inline-block;
      font-size: 11px;
      font-weight: 700;
      letter-spacing: 0.12em;
      text-transform: uppercase;
      background: rgba(255,255,255,0.14);
      border: 1px solid rgba(255,255,255,0.22);
      padding: 4px 10px;
      border-radius: 999px;
      margin-bottom: 10px;
    }}
    .hero h1 {{
      margin: 0;
      font-size: 26px;
      font-weight: 800;
      letter-spacing: -0.02em;
    }}
    .hero p {{
      margin: 6px 0 0;
      color: rgba(255,255,255,0.82);
      font-size: 14px;
    }}
    .hero-actions {{
      display: flex;
      flex-wrap: wrap;
      gap: 10px;
    }}
    .btn {{
      display: inline-flex;
      align-items: center;
      gap: 8px;
      padding: 10px 16px;
      border-radius: 10px;
      font-size: 13px;
      font-weight: 600;
      text-decoration: none;
      cursor: pointer;
      border: 1px solid transparent;
      transition: all 0.15s;
    }}
    .btn-light {{
      background: #fff;
      color: #0f172a;
    }}
    .btn-light:hover {{ background: #e2e8f0; }}
    .btn-ghost {{
      background: rgba(255,255,255,0.12);
      color: #fff;
      border-color: rgba(255,255,255,0.25);
    }}
    .btn-ghost:hover {{ background: rgba(255,255,255,0.22); }}
    .env-bar {{
      margin-top: 16px;
      display: flex;
      flex-wrap: wrap;
      gap: 8px;
    }}
    .env-pill {{
      background: var(--card);
      border: 1px solid var(--line);
      border-radius: 999px;
      padding: 6px 12px;
      font-size: 12px;
      color: var(--muted);
      box-shadow: 0 1px 2px rgba(15,23,42,0.03);
    }}
    .env-pill strong {{ color: var(--ink); }}

    .kpi-grid {{
      margin-top: 20px;
      display: grid;
      grid-template-columns: repeat(auto-fit, minmax(220px, 1fr));
      gap: 16px;
    }}
    .kpi-card {{
      background: var(--card);
      border: 1px solid var(--line);
      border-radius: 16px;
      padding: 18px 20px;
      box-shadow: 0 4px 14px rgba(15,23,42,0.03);
    }}
    .kpi-label {{
      font-size: 12px;
      font-weight: 700;
      text-transform: uppercase;
      letter-spacing: 0.06em;
      color: var(--muted);
    }}
    .kpi-val {{
      margin-top: 8px;
      font-size: 32px;
      font-weight: 800;
      letter-spacing: -0.02em;
    }}
    .kpi-sub {{
      margin-top: 4px;
      font-size: 12.5px;
      color: var(--muted);
    }}
    .text-ok {{ color: var(--ok); }}
    .text-fail {{ color: var(--fail); }}
    .text-primary {{ color: var(--primary); }}

    .charts-grid {{
      margin-top: 20px;
      display: grid;
      grid-template-columns: 340px 1fr;
      gap: 16px;
    }}
    @media (max-width: 920px) {{
      .charts-grid {{ grid-template-columns: 1fr; }}
    }}
    .panel {{
      background: var(--card);
      border: 1px solid var(--line);
      border-radius: 16px;
      padding: 20px 22px;
      box-shadow: 0 4px 14px rgba(15,23,42,0.03);
    }}
    .panel h2 {{
      margin: 0 0 14px;
      font-size: 16px;
      font-weight: 700;
    }}
    .donut-wrap {{
      display: flex;
      flex-direction: column;
      align-items: center;
      gap: 14px;
    }}
    .donut-legend {{
      width: 100%;
      display: grid;
      grid-template-columns: 1fr 1fr;
      gap: 8px;
      font-size: 12.5px;
    }}
    .legend-item {{
      display: flex;
      align-items: center;
      justify-content: space-between;
      padding: 6px 10px;
      border-radius: 8px;
      background: #f8fafc;
      border: 1px solid var(--line);
    }}
    .dot {{
      display: inline-block;
      width: 9px;
      height: 9px;
      border-radius: 50%;
      margin-right: 6px;
    }}

    .bars-list {{
      display: flex;
      flex-direction: column;
      gap: 10px;
    }}
    .bar-row {{
      display: block;
      text-decoration: none;
      color: inherit;
      padding: 6px 8px;
      border-radius: 10px;
      transition: background 0.15s;
    }}
    .bar-row:hover {{ background: #f8fafc; }}
    .bar-meta {{
      display: flex;
      justify-content: space-between;
      gap: 12px;
      font-size: 13px;
      margin-bottom: 5px;
    }}
    .bar-title {{ font-weight: 600; color: var(--ink); }}
    .bar-count {{ font-size: 12px; color: var(--muted); white-space: nowrap; }}
    .bar-track {{
      height: 8px;
      border-radius: 999px;
      background: #e2e8f0;
      overflow: hidden;
    }}
    .bar-fill {{
      height: 100%;
      background: linear-gradient(90deg, #10b981, #059669);
      border-radius: 999px;
    }}
    .bar-fill-fail {{
      background: linear-gradient(90deg, #f59e0b, #dc2626);
    }}

    .scope-grid {{
      margin-top: 20px;
      display: grid;
      grid-template-columns: 1fr 1fr;
      gap: 16px;
    }}
    @media (max-width: 820px) {{
      .scope-grid {{ grid-template-columns: 1fr; }}
    }}
    .scope-box {{
      background: var(--card);
      border: 1px solid var(--line);
      border-radius: 16px;
      padding: 18px 20px;
    }}
    .scope-box h3 {{
      margin: 0 0 8px;
      font-size: 14.5px;
      font-weight: 700;
    }}
    .scope-box ul {{
      margin: 0;
      padding-left: 18px;
      font-size: 13px;
      color: #334155;
    }}
    .scope-box li + li {{ margin-top: 4px; }}

    .toolbar {{
      margin-top: 24px;
      background: var(--card);
      border: 1px solid var(--line);
      border-radius: 14px;
      padding: 14px 16px;
      display: flex;
      flex-wrap: wrap;
      gap: 12px;
      align-items: center;
      justify-content: space-between;
      position: sticky;
      top: 10px;
      z-index: 20;
      box-shadow: 0 8px 24px rgba(15,23,42,0.06);
    }}
    .search-input {{
      flex: 1 1 280px;
      height: 38px;
      border-radius: 10px;
      border: 1px solid #cbd5e1;
      padding: 0 14px;
      font-size: 13.5px;
      outline: none;
    }}
    .search-input:focus {{
      border-color: var(--primary);
      box-shadow: 0 0 0 3px rgba(29,78,216,0.12);
    }}
    .filter-group {{
      display: flex;
      flex-wrap: wrap;
      gap: 6px;
    }}
    .chip {{
      border: 1px solid #cbd5e1;
      background: #fff;
      color: #475569;
      padding: 6px 12px;
      border-radius: 999px;
      font-size: 12.5px;
      font-weight: 600;
      cursor: pointer;
    }}
    .chip.active {{
      background: var(--primary);
      color: #fff;
      border-color: var(--primary);
    }}

    .modules-stack {{
      margin-top: 18px;
      display: flex;
      flex-direction: column;
      gap: 16px;
    }}
    .module-card {{
      background: var(--card);
      border: 1px solid var(--line);
      border-radius: 16px;
      overflow: hidden;
      box-shadow: 0 4px 14px rgba(15,23,42,0.03);
    }}
    .module-head {{
      padding: 16px 20px;
      background: #f8fafc;
      border-bottom: 1px solid var(--line);
      display: flex;
      flex-wrap: wrap;
      justify-content: space-between;
      gap: 12px;
      align-items: center;
      cursor: pointer;
    }}
    .module-head h3 {{
      margin: 0;
      font-size: 15.5px;
      font-weight: 700;
      color: var(--ink);
    }}
    .module-head p {{
      margin: 3px 0 0;
      font-size: 12.5px;
      color: var(--muted);
    }}
    .module-stats {{
      display: flex;
      align-items: center;
      gap: 10px;
    }}
    .mod-time {{
      font-size: 12px;
      color: var(--muted);
      font-family: ui-monospace, Consolas, monospace;
    }}
    .mod-badge {{
      padding: 4px 10px;
      border-radius: 999px;
      font-size: 12px;
      font-weight: 700;
    }}
    .mod-badge-ok {{ background: var(--ok-soft); color: var(--ok); border: 1px solid #a7f3d0; }}
    .mod-badge-fail {{ background: var(--fail-soft); color: var(--fail); border: 1px solid #fecaca; }}
    .module-card.collapsed .table-wrap {{ display: none; }}
    .module-card.collapsed .module-head {{ border-bottom: 0; }}

    .table-wrap {{ overflow-x: auto; }}
    table {{
      width: 100%;
      border-collapse: collapse;
      text-align: left;
      font-size: 13.5px;
    }}
    th {{
      background: #fff;
      color: var(--muted);
      font-size: 11.5px;
      text-transform: uppercase;
      letter-spacing: 0.05em;
      padding: 11px 16px;
      border-bottom: 1px solid var(--line);
    }}
    td {{
      padding: 12px 16px;
      border-bottom: 1px solid #f1f5f9;
      vertical-align: top;
    }}
    tr:last-child td {{ border-bottom: 0; }}
    .col-idx {{ color: var(--muted); font-weight: 600; font-family: ui-monospace, Consolas, monospace; }}
    .tc-desc {{ font-weight: 600; color: var(--ink); }}
    .tc-fn {{ margin-top: 4px; font-size: 12px; color: var(--muted); word-break: break-all; }}
    .tc-fn code {{ background: #f1f5f9; padding: 2px 6px; border-radius: 5px; }}
    .col-dur {{ font-family: ui-monospace, Consolas, monospace; color: #334155; white-space: nowrap; }}
    .badge {{
      display: inline-block;
      padding: 3px 9px;
      border-radius: 999px;
      font-size: 11.5px;
      font-weight: 600;
      white-space: nowrap;
    }}
    .badge-positive {{ background: var(--primary-soft); color: var(--primary); }}
    .badge-negative {{ background: var(--warn-soft); color: var(--warn); }}
    .badge-security {{ background: var(--sec-soft); color: var(--sec); }}
    .status-pill {{
      display: inline-flex;
      align-items: center;
      justify-content: center;
      padding: 4px 10px;
      border-radius: 999px;
      font-size: 11.5px;
      font-weight: 700;
    }}
    .st-pass {{ background: var(--ok-soft); color: var(--ok); border: 1px solid #a7f3d0; }}
    .st-fail {{ background: var(--fail-soft); color: var(--fail); border: 1px solid #fecaca; }}
    .st-skip {{ background: var(--warn-soft); color: var(--warn); border: 1px solid #fde68a; }}
    .err-log {{ margin-top: 8px; }}
    .err-log summary {{ cursor: pointer; color: var(--fail); font-size: 12px; font-weight: 600; }}
    .err-log pre {{
      margin: 6px 0 0;
      padding: 10px;
      background: #0f172a;
      color: #f8fafc;
      border-radius: 8px;
      font-size: 11.5px;
      overflow-x: auto;
    }}
    .hidden-row {{ display: none !important; }}
    @media print {{
      body {{ background: #fff; }}
      .toolbar, .hero-actions {{ display: none !important; }}
      .module-card {{ break-inside: avoid; box-shadow: none; }}
    }}
  </style>
</head>
<body>
  <main class="container">
    <header class="hero">
      <div>
        <span class="hero-eyebrow">Selenium WebDriver + Pytest · E2E Automation Report</span>
        <h1>Báo Cáo Kiểm Thử Tự Động UI / E2E — TOEIC AI</h1>
        <p>Tổng hợp chi tiết theo 10 phân hệ chức năng có dữ liệu thực tế (tự động sinh trực tiếp từ kết quả chạy thật).</p>
      </div>
      <div class="hero-actions">
        <a href="selenium-report.html" class="btn btn-ghost">Xem Log Gốc (pytest-html)</a>
        <button type="button" onclick="window.print()" class="btn btn-light">In / Xuất PDF</button>
      </div>
    </header>

    <section class="env-bar" aria-label="Thông số môi trường chạy test">
      <span class="env-pill"><strong>Deploy Frontend:</strong> {html.escape(fe_url)}</span>
      <span class="env-pill"><strong>API Server:</strong> {html.escape(api_url)}</span>
      <span class="env-pill"><strong>Thời điểm tạo:</strong> {html.escape(generated_at)}</span>
      <span class="env-pill"><strong>Công nghệ:</strong> Python {html.escape(str(py_ver))} · Pytest {html.escape(str(pytest_ver))} · Selenium Chrome</span>
      <span class="env-pill"><strong>Hệ điều hành:</strong> {html.escape(str(plat))}</span>
    </section>

    <section class="kpi-grid" aria-label="Chỉ số tổng quan">
      <article class="kpi-card">
        <div class="kpi-label">Tổng số kịch bản</div>
        <div class="kpi-val text-primary">{total}</div>
        <div class="kpi-sub">Tích cực: {pos_count} · Tiêu cực: {neg_count} · Bảo mật: {sec_count}</div>
      </article>
      <article class="kpi-card">
        <div class="kpi-label">Đạt yêu cầu (Passed)</div>
        <div class="kpi-val text-ok">{passed}</div>
        <div class="kpi-sub">Tỷ lệ thành công: <strong>{pass_rate}%</strong></div>
      </article>
      <article class="kpi-card">
        <div class="kpi-label">Thất bại / Lỗi</div>
        <div class="kpi-val {'text-fail' if failed else 'text-ok'}">{failed}</div>
        <div class="kpi-sub">Bỏ qua (Skipped): {skipped}</div>
      </article>
      <article class="kpi-card">
        <div class="kpi-label">Tổng thời gian chạy</div>
        <div class="kpi-val">{format_duration_hms(total_duration)}</div>
        <div class="kpi-sub">Trung bình {total_duration / total:.1f}s / kịch bản</div>
      </article>
    </section>

    <section class="charts-grid">
      <article class="panel">
        <h2>Tỷ lệ kết quả kiểm thử</h2>
        <div class="donut-wrap">
          <svg width="150" height="150" viewBox="0 0 140 140" role="img" aria-label="Biểu đồ tỷ lệ Pass/Fail">
            <g transform="rotate(-90 70 70)">
              <circle cx="70" cy="70" r="54" fill="none" stroke="#e2e8f0" stroke-width="18"></circle>
              <circle cx="70" cy="70" r="54" fill="none" stroke="#059669" stroke-width="18"
                stroke-dasharray="{pass_arc:.2f} {circ:.2f}" stroke-dashoffset="0"></circle>
              <circle cx="70" cy="70" r="54" fill="none" stroke="#dc2626" stroke-width="18"
                stroke-dasharray="{fail_arc:.2f} {circ:.2f}" stroke-dashoffset="-{pass_arc:.2f}"></circle>
              <circle cx="70" cy="70" r="54" fill="none" stroke="#d97706" stroke-width="18"
                stroke-dasharray="{skip_arc:.2f} {circ:.2f}" stroke-dashoffset="-{pass_arc + fail_arc:.2f}"></circle>
            </g>
            <text x="70" y="67" text-anchor="middle" font-size="22" font-weight="800" fill="#0f172a">{pass_rate:.0f}%</text>
            <text x="70" y="86" text-anchor="middle" font-size="11" font-weight="600" fill="#64748b">PASSED</text>
          </svg>
          <div class="donut-legend">
            <div class="legend-item"><span><i class="dot" style="background:#059669"></i>Passed</span><strong>{passed}</strong></div>
            <div class="legend-item"><span><i class="dot" style="background:#dc2626"></i>Failed</span><strong>{failed}</strong></div>
            <div class="legend-item"><span><i class="dot" style="background:#1d4ed8"></i>Positive</span><strong>{pos_count}</strong></div>
            <div class="legend-item"><span><i class="dot" style="background:#d97706"></i>Negative</span><strong>{neg_count}</strong></div>
          </div>
        </div>
      </article>

      <article class="panel">
        <h2>Tiến độ &amp; Tỷ lệ đạt theo từng phân hệ</h2>
        <div class="bars-list">
          {"".join(module_bars_html)}
        </div>
      </article>
    </section>

    <section class="scope-grid" aria-label="Phạm vi kiểm thử và loại trừ">
      <div class="scope-box">
        <h3>6 khung nội dung loại trừ (theo yêu cầu bổ sung data sau)</h3>
        <ul>
          <li><strong>Từ vựng</strong> (<code>/vocabulary</code>, <code>/admin/content/vocabulary</code>)</li>
          <li><strong>Ngữ pháp</strong> (<code>/grammar</code>, <code>/admin/content/grammar</code>)</li>
          <li><strong>Reading</strong> (<code>/reading</code>, <code>/admin/content/reading</code>)</li>
          <li><strong>Listening</strong> (<code>/listening</code>, <code>/admin/content/listening</code> — dữ liệu thử nghiệm)</li>
          <li><strong>Ngân hàng câu hỏi</strong> (<code>/admin/content/questions</code>)</li>
          <li><strong>Đề thi thử</strong> (<code>/mock-tests</code>, <code>/admin/content/mock-tests</code>)</li>
        </ul>
      </div>
      <div class="scope-box">
        <h3>Các khung chưa có dữ liệu thực tế (tạm bỏ qua không test)</h3>
        <ul>
          <li><strong>Bài viết Cộng đồng</strong> (<code>/community</code>, tab bài viết <code>/admin/community</code>)</li>
          <li><strong>Thông báo hệ thống Admin</strong> (<code>/admin/support/announcements</code>)</li>
          <li><strong>Phản hồi &amp; Báo lỗi</strong> (<code>/admin/support/reports</code>)</li>
          <li><strong>Đề xuất học tập</strong> (<code>/admin/recommendation</code>)</li>
          <li><strong>Kiểm duyệt AI</strong> (<code>/admin/ai-review</code>)</li>
          <li><strong>Phân tích học tập Listening</strong> (<code>/admin/analytics</code>)</li>
        </ul>
      </div>
    </section>

    <div class="toolbar">
      <input id="searchBox" class="search-input" type="search" placeholder="Tìm nhanh theo tên chức năng, mô tả tiếng Việt hoặc tên hàm test..." oninput="applyFilters()" />
      <div class="filter-group" id="statusFilters">
        <button type="button" class="chip active" onclick="setStatusFilter('all', this)">Tất cả ({total})</button>
        <button type="button" class="chip" onclick="setStatusFilter('passed', this)">Passed ({passed})</button>
        <button type="button" class="chip" onclick="setStatusFilter('failed', this)">Failed ({failed})</button>
      </div>
      <div class="filter-group" id="catFilters">
        <button type="button" class="chip active" onclick="setCatFilter('all', this)">Mọi loại</button>
        <button type="button" class="chip" onclick="setCatFilter('positive', this)">Tích cực</button>
        <button type="button" class="chip" onclick="setCatFilter('negative', this)">Tiêu cực</button>
        <button type="button" class="chip" onclick="setCatFilter('security', this)">Bảo mật RBAC</button>
      </div>
    </div>

    <div class="modules-stack">
      {"".join(module_sections_html)}
    </div>
  </main>

  <script>
    let currentStatus = 'all';
    let currentCat = 'all';

    function setStatusFilter(val, btn) {{
      currentStatus = val;
      document.querySelectorAll('#statusFilters .chip').forEach(c => c.classList.remove('active'));
      btn.classList.add('active');
      applyFilters();
    }}

    function setCatFilter(val, btn) {{
      currentCat = val;
      document.querySelectorAll('#catFilters .chip').forEach(c => c.classList.remove('active'));
      btn.classList.add('active');
      applyFilters();
    }}

    function applyFilters() {{
      const q = (document.getElementById('searchBox').value || '').trim().toLowerCase();
      document.querySelectorAll('.module-card').forEach(card => {{
        let visibleInCard = 0;
        card.querySelectorAll('.test-row').forEach(row => {{
          const st = row.getAttribute('data-status');
          const cat = row.getAttribute('data-cat');
          const hay = row.getAttribute('data-search') || '';
          const matchSt = currentStatus === 'all' || (currentStatus === 'failed' ? (st === 'failed' || st === 'error') : st === currentStatus);
          const matchCat = currentCat === 'all' || cat === currentCat;
          const matchSearch = !q || hay.includes(q);
          const show = matchSt && matchCat && matchSearch;
          row.classList.toggle('hidden-row', !show);
          if (show) visibleInCard++;
        }});
        card.style.display = visibleInCard > 0 ? '' : 'none';
      }});
    }}
  </script>
</body>
</html>
"""


def write_dashboard_from_pytest_html(
    html_report: Path = DEFAULT_HTML_REPORT,
    output_path: Path = DEFAULT_DASHBOARD_PATH,
    frontend_url: str = "",
    api_url: str = "",
) -> Path:
    parsed = load_records_from_pytest_html(html_report)
    if not parsed:
        raise RuntimeError(f"Không đọc được dữ liệu JSON từ {html_report}")
    rendered = render_dashboard_html(
        records=parsed["records"],
        generated_at=parsed["generated_at"],
        total_duration=parsed["total_duration"],
        environment=parsed["environment"],
        target_frontend_url=frontend_url,
        target_api_url=api_url,
    )
    output_path.parent.mkdir(parents=True, exist_ok=True)
    output_path.write_text(rendered, encoding="utf-8")
    return output_path


if __name__ == "__main__":
    out = write_dashboard_from_pytest_html()
    print(f"Da xuat dashboard bao cao dep tai: {out}")

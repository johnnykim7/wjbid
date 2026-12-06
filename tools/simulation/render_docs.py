#!/usr/bin/env python3
"""가상 고객사 정보(companies/<key>.yaml)에서 고객 서류 PDF 를 만든다.

사용: python3 tools/simulation/render_docs.py [회사키 ...]
결과: tools/simulation/out/<회사키>/NN_<이름>.pdf 와 manifest.json(서류함 분류, 표시 이름)
"""
import datetime as dt
import json
import shutil
import subprocess
import sys
from pathlib import Path

import jinja2
import yaml

HERE = Path(__file__).resolve().parent
COMPANIES = HERE / "companies"
TEMPLATES = HERE / "templates"
OUT = HERE / "out"
CHROME = "/Applications/Google Chrome.app/Contents/MacOS/Google Chrome"

# 서류함 분류는 서버 DocumentCategory 이름과 같아야 올릴 때 칸이 맞는다
DOCS = [
    ("01", "business_registration", "BUSINESS_REGISTRATION", "사업자등록증"),
    ("02", "business_registration_certificate", "BUSINESS_REGISTRATION_CERTIFICATE", "사업자등록증명"),
    ("03", "capability_statement", "COMPANY_PROFILE", "Capability Statement"),
    ("04", "financial_statements", "FINANCIAL_STATEMENT", "재무제표 요약"),
    ("05", "licenses_certifications", "LICENSE", "인허가증 및 인증서"),
    ("06", "key_personnel", "OTHER", "Key Personnel Resumes"),
    ("07", "past_performance", "OTHER", "Past Performance"),
    ("08", "references", "OTHER", "Past Performance References"),
    ("09", "equipment_facilities", "OTHER", "Equipment and Facilities"),
    ("10", "insurance", "OTHER", "Certificate of Insurance"),
    ("11", "sam_registration", "OTHER", "SAM Registration Summary"),
]

MONTHS = ["January", "February", "March", "April", "May", "June", "July",
          "August", "September", "October", "November", "December"]


def _as_date(v):
    if isinstance(v, dt.date):
        return v
    if isinstance(v, str):
        parts = v.split("-")
        if len(parts) == 3:
            return dt.date(int(parts[0]), int(parts[1]), int(parts[2]))
        if len(parts) == 2:
            return dt.date(int(parts[0]), int(parts[1]), 1)
    return None


def f_ko_date(v):
    d = _as_date(v)
    return f"{d.year}년 {d.month:02d}월 {d.day:02d}일" if d else (v or "")


def f_en_date(v):
    d = _as_date(v)
    return f"{MONTHS[d.month - 1]} {d.day}, {d.year}" if d else (v or "")


def f_ym(v):
    if v in (None, "present", "Present"):
        return "Present"
    d = _as_date(v)
    return f"{MONTHS[d.month - 1][:3]} {d.year}" if d else str(v)


def f_num(v):
    return f"{int(v):,}" if v is not None else ""


def f_usd(v):
    return f"USD {int(v):,}" if v is not None else ""


def f_krw(v):
    return f"KRW {int(v):,}" if v is not None else ""


def f_pct(a, b):
    return f"{a / b * 100:.1f}%" if b else ""


def render_company(env, path):
    c = yaml.safe_load(path.read_text(encoding="utf-8"))
    key = c["key"]
    out_dir = OUT / key
    html_dir = out_dir / "html"
    if out_dir.exists():
        shutil.rmtree(out_dir)
    html_dir.mkdir(parents=True)
    issued = dt.date.today()
    manifest = []
    for no, slug, category, title in DOCS:
        tpl = env.get_template(f"{no}_{slug}.html.j2")
        html = tpl.render(c=c, co=c["company"], doc_no=no, doc_title=title, issued=issued)
        html_path = html_dir / f"{no}_{slug}.html"
        html_path.write_text(html, encoding="utf-8")
        pdf_path = out_dir / f"{no}_{slug}.pdf"
        to_pdf(html_path, pdf_path)
        manifest.append({
            "file": pdf_path.name,
            "category": category,
            "display_name": f"{c['company']['name_en']} {title}",
        })
    (out_dir / "manifest.json").write_text(
        json.dumps({"key": key, "company": c["company"], "docs": manifest}, ensure_ascii=False, indent=2, default=str),
        encoding="utf-8",
    )
    return key, len(manifest)


def to_pdf(html_path, pdf_path):
    subprocess.run(
        [CHROME, "--headless=new", "--disable-gpu", "--no-pdf-header-footer",
         f"--print-to-pdf={pdf_path}", html_path.as_uri()],
        check=True, capture_output=True, timeout=120,
    )


def make_env():
    env = jinja2.Environment(
        loader=jinja2.FileSystemLoader(TEMPLATES),
        autoescape=jinja2.select_autoescape(["html", "j2"]),
        undefined=jinja2.StrictUndefined,
    )
    env.filters.update(ko_date=f_ko_date, en_date=f_en_date, ym=f_ym, num=f_num, usd=f_usd, krw=f_krw)
    env.globals.update(pct=f_pct)
    return env


def main(keys):
    env = make_env()
    paths = sorted(p for p in COMPANIES.glob("*.yaml") if not p.name.startswith("_"))
    if keys:
        paths = [p for p in paths if p.stem in keys]
    for p in paths:
        key, n = render_company(env, p)
        print(f"{key}: {n} PDF")


if __name__ == "__main__":
    main(sys.argv[1:])

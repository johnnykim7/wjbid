#!/usr/bin/env python3
"""매뉴얼 md 를 PDF 로 만든다. 사용: python3 tools/simulation/render_manual.py <md 경로> [pdf 경로]"""
import subprocess
import sys
import tempfile
from pathlib import Path

import markdown

CHROME = "/Applications/Google Chrome.app/Contents/MacOS/Google Chrome"
CSS = """
@page { size: A4; margin: 18mm 16mm; @bottom-center { content: counter(page) " / " counter(pages); font: 8pt Pretendard, sans-serif; color: #888; } }
body { font-family: Pretendard, "Apple SD Gothic Neo", sans-serif; font-size: 10.5pt; line-height: 1.6; color: #1a1a1a; margin: 0; counter-reset: sec; }
h1 { font-size: 20pt; margin: 0 0 2mm; }
h1 + p { color: #555; margin: 0 0 6mm; padding-bottom: 5mm; border-bottom: 1px solid #ddd; }
h2 { font-size: 13pt; margin: 8mm 0 3mm; page-break-after: avoid; counter-increment: sec; }
h2::before { content: counter(sec); display: inline-block; width: 7mm; height: 7mm; line-height: 7mm; border-radius: 50%;
  background: #1f2a44; color: #fff; font-size: 10pt; text-align: center; margin-right: 3mm; }
p { margin: 0 0 2.5mm; }
ul, ol { margin: 0 0 3mm; padding-left: 6mm; }
li { margin-bottom: 1.2mm; }
table { width: 100%; border-collapse: collapse; margin: 2mm 0 4mm; page-break-inside: avoid; }
th, td { border: 0.6px solid #c8ccd2; padding: 2mm 3mm; text-align: left; vertical-align: top; font-size: 9.5pt; }
th { background: #f1f3f6; font-weight: 600; }
td:first-child { font-weight: 600; background: #fafbfc; white-space: nowrap; }
blockquote { background: #f6f7f9; border-left: 3px solid #1f2a44; margin: 3mm 0; padding: 3mm 4mm; font-size: 9.5pt; }
blockquote p:last-child { margin: 0; }
code { font-family: Menlo, monospace; font-size: 9pt; background: #f1f3f6; padding: 0 1mm; }
p:has(> img) { margin: 2mm 0 1mm; page-break-inside: avoid; }
img { width: 100%; border: 0.6px solid #c8ccd2; border-radius: 1.5mm; }
p:has(> img) + p > em:only-child { display: block; color: #666; font-size: 9pt; font-style: normal; margin-bottom: 4mm; }
"""


def main(md_path, pdf_path=None):
    md = Path(md_path)
    pdf = Path(pdf_path) if pdf_path else md.with_suffix(".pdf")
    title = md.read_text(encoding="utf-8").splitlines()[0].lstrip("# ").strip()
    body = markdown.markdown(md.read_text(encoding="utf-8"), extensions=["tables"])
    base = md.resolve().parent.as_uri() + "/"
    page = (f'<!doctype html><html lang="ko"><head><meta charset="utf-8"><base href="{base}"><title>{title}</title>'
            f'<style>{CSS}</style></head><body>{body}</body></html>')
    with tempfile.TemporaryDirectory() as tmp:
        src = Path(tmp) / "manual.html"
        src.write_text(page, encoding="utf-8")
        subprocess.run([CHROME, "--headless=new", "--disable-gpu", "--no-pdf-header-footer",
                        f"--print-to-pdf={pdf}", src.as_uri()], check=True, capture_output=True, timeout=120)
    print(pdf)


if __name__ == "__main__":
    main(*sys.argv[1:])

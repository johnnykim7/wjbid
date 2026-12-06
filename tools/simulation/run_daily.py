#!/usr/bin/env python3
"""가상 고객 매일 작성 시뮬레이션. 신규 SAM 공고를 테스트 공고로 복사하고, 업종이 맞는 가상 고객이 신청한 것처럼
공고 분석부터 제출 검사까지 한 건씩 차례로 진행한다.

사용:
  python3 tools/simulation/run_daily.py                 오늘 처리할 공고를 모두 차례로 진행
  python3 tools/simulation/run_daily.py --list          처리 대상만 보여 주고 끝
  python3 tools/simulation/run_daily.py --sol W51LL527RA003 [--company facility]   한 건만

AI 실행기는 동시에 부르면 멈추므로 한 건이 끝나야 다음 건을 시작한다. 진행 기록은 state/ledger.json 에 남기고,
중간에 끊기면 다음 실행에서 이어서 진행한다. 가상 고객의 판단(서류 고르기, 결정 조건 답변)은 claude -p 로 한다.
"""
import argparse
import datetime as dt
import json
import re
import subprocess
import time
import traceback

import yaml

from render_docs import make_env, to_pdf
from simlib import COMPANY_KEYS, HERE, KST, Api, ApiError, ensure_account_secret, load_env, prod_db, today_kst, wait_until

STATE = HERE / "state"
LEDGER = STATE / "ledger.json"
FILES = STATE / "files"
LOGS = STATE / "logs"

NOTE = "가상 고객 시뮬레이션"
MIN_DAYS_LEFT = 3
POLL = 30
SOLICITATION_TYPES = ("Solicitation", "Combined Synopsis/Solicitation")
FINAL_STATUSES = ("DONE", "FAILED")


def uuid_sql(col):
    return (f"LOWER(CONCAT_WS('-', SUBSTR(HEX({col}),1,8), SUBSTR(HEX({col}),9,4), SUBSTR(HEX({col}),13,4), "
            f"SUBSTR(HEX({col}),17,4), SUBSTR(HEX({col}),21,12)))")


def now():
    return dt.datetime.now(KST)


def log(msg):
    line = f"{now():%m-%d %H:%M:%S} {msg}"
    print(line, flush=True)
    LOGS.mkdir(parents=True, exist_ok=True)
    with (LOGS / f"{now():%Y%m%d}.log").open("a", encoding="utf-8") as f:
        f.write(line + "\n")


def load_ledger():
    return json.loads(LEDGER.read_text(encoding="utf-8")) if LEDGER.exists() else {}


def save_ledger(ledger):
    STATE.mkdir(parents=True, exist_ok=True)
    LEDGER.write_text(json.dumps(ledger, ensure_ascii=False, indent=2), encoding="utf-8")


def companies():
    return {k: yaml.safe_load((HERE / "companies" / f"{k}.yaml").read_text(encoding="utf-8")) for k in COMPANY_KEYS}


def company_for(naics, comps):
    for key, c in comps.items():
        if naics and any(naics.startswith(p) for p in c["match_naics_prefixes"]):
            return key
    return None


def candidates(ledger, comps, only_sol=None):
    types = ",".join(f"'{t}'" for t in SOLICITATION_TYPES)
    where = f"o.solicitation_number = '{only_sol}'" if only_sol else (
        f"o.type IN ({types}) AND o.response_deadline > NOW() + INTERVAL {MIN_DAYS_LEFT} DAY")
    rows = prod_db(
        f"SELECT {uuid_sql('o.id')} id, o.solicitation_number sol, o.title, "
        "JSON_UNQUOTE(JSON_EXTRACT(o.raw_json,'$.naicsCode')) naics, "
        "DATE_FORMAT(o.response_deadline,'%Y-%m-%d') due, "
        "(SELECT COUNT(*) FROM opportunity_attachments a WHERE a.opportunity_id=o.id AND a.download_status='SUCCESS') att "
        f"FROM opportunities o WHERE o.test_notice=0 AND o.deleted_at IS NULL AND {where} "
        "ORDER BY o.posted_date ASC;")
    seen, out = set(), []
    for r in rows:
        if r["sol"] in seen or int(r["att"]) == 0:
            continue
        seen.add(r["sol"])
        if not only_sol and r["sol"] in ledger:
            continue
        r["company"] = company_for(r["naics"], comps)
        out.append(r)
    return out


def ask_claude(system, prompt, timeout=600):
    """가상 고객의 판단. 사용자 설정과 도구 없이 한 번 묻는다."""
    out = subprocess.run(["claude", "-p", "--setting-sources", "", "--tools", "", "--system-prompt", system,
                          "--output-format", "json"], input=prompt, capture_output=True, text=True,
                         timeout=timeout, cwd=str(STATE))
    if out.returncode != 0:
        raise RuntimeError(f"claude -p 실패: {out.stderr.strip()[:300]}")
    res = json.loads(out.stdout)
    if res.get("is_error"):
        raise RuntimeError(f"claude -p 오류: {str(res.get('result'))[:300]}")
    return res["result"].strip()


def clean_note(text, limit=950):
    text = re.sub(r"[—–]", ",", text).replace("->", ", ").replace("→", ", ")
    return text.strip()[:limit]


CUSTOMER_SYSTEM = (
    "당신은 아래 회사 자료의 회사에서 입찰을 맡은 담당자입니다. 시험용 가상 회사이며, 답은 입찰 대행사 관리자 화면에 기록됩니다. "
    "회사 자료에 있는 사실은 그대로 쓰고, 자료에 없는 것은 회사 자료와 어긋나지 않는 범위에서 담당자로서 결정한 내용을 "
    "'(회사 판단)' 이라고 표시해 씁니다. 공식 업무 문체의 합니다체로 씁니다. 줄표, 이모지, 화살표는 쓰지 않습니다. 답만 출력합니다.")


def company_text(key):
    return (HERE / "companies" / f"{key}.yaml").read_text(encoding="utf-8")


def pick_vault_docs(key, items, vault):
    """비어 있는 서류 칸마다 서류함의 어느 서류를 붙일지 가상 고객이 고른다."""
    slots = [{"id": str(i["requirementItemId"]), "title": i["title"], "description": (i.get("description") or "")[:400],
              "mandatory": i["mandatory"]} for i in items]
    docs = [{"id": d["id"], "name": d.get("displayName") or d.get("fileName"), "category": d.get("category")} for d in vault]
    prompt = (f"회사 자료:\n{company_text(key)}\n\n공고가 요구하는 서류 칸:\n{json.dumps(slots, ensure_ascii=False)}\n\n"
              f"서류함의 서류:\n{json.dumps(docs, ensure_ascii=False)}\n\n"
              "각 칸에 가장 알맞은 서류함 서류 id 를 고르십시오. 알맞은 서류가 없으면 null 로 둡니다. "
              '다음 JSON 하나만 출력합니다: {"<칸 id>": "<서류 id 또는 null>", ...}')
    raw = ask_claude(CUSTOMER_SYSTEM, prompt)
    m = re.search(r"\{.*\}", raw, re.S)
    picked = json.loads(m.group(0)) if m else {}
    valid = {d["id"] for d in docs}
    return {k: v for k, v in picked.items() if v in valid}


DOC_SYSTEM = (
    "당신은 아래 회사 자료의 회사에서 입찰 서류를 만드는 담당자입니다. 시험용 가상 회사이며, 서류의 모든 쪽 아래에 "
    "가상 문서라는 표기가 따로 붙습니다. 서류 본문은 실제로 제출하는 서류처럼 씁니다. 답만 출력합니다.")

SLOT_DOC_RULES = (
    "공고가 요구하는 서류 칸에 맞는 서류가 회사 서류함에 없어, 회사가 이 칸에 낼 서류를 시험용 가상 문서로 작성합니다.\n"
    "1. 미국 정부 입찰 서류이므로 영문으로 씁니다.\n"
    "2. 회사 자료의 사실(인력, 실적, 면허, 장비, 금액, 주소)과 어긋나지 않게 씁니다. 자료에 없는 내용은 새로 정해도 되지만 자료와 모순되면 안 됩니다.\n"
    "3. 회사가 스스로 작성하는 서류(확인서, 계획서, 사양 충족표 같은 것)는 회사 명의로 씁니다.\n"
    "4. 외부 기관이 발급하는 인정서, 인증서처럼 회사가 갖고 있지 않은 것은 SIMUL 로 시작하는 가상 협력사 명의로 만들고, "
    "이 협력사와 함께 수행한다는 문장을 intro 에 넣습니다.\n"
    "5. 실제 기관, 실제 회사, 실제 사람의 이름과 약칭은 칸 이름에 나오더라도 본문, 제목, 번호 어디에도 쓰지 않습니다. "
    "발급 기관과 인정 기관은 SIMUL 로 시작하는 지어낸 이름으로 씁니다.\n"
    "6. 번호는 SIM- 으로 시작하고, 전화번호는 000 으로 시작하고, 메일은 .example 도메인을 씁니다.\n"
    "7. 줄표, 이모지, 화살표를 쓰지 않습니다. 분량은 A4 한두 쪽(sections 2개에서 5개)입니다.\n"
    "8. 시험, 시뮬레이션, 가상이라는 말과 '(회사 판단)' 같은 작성 경위 표시는 본문에 쓰지 않습니다.\n"
    '다음 JSON 하나만 출력합니다: {"title": "<서류 제목>", "issuer": "<발급하거나 작성한 곳>", "reference_no": "<SIM- 번호>", '
    '"intro": "<첫 문단>", "sections": [{"heading": "<제목>", "paragraphs": ["<문단>"], "rows": [["<항목>", "<내용>"]]}], '
    '"signatory": {"name": "<서명자>", "title": "<직위>"}}')


def _clean(v):
    if isinstance(v, str):
        return re.sub(r"[—–]", ",", v).replace("->", ", ").replace("→", ", ")
    if isinstance(v, list):
        return [_clean(x) for x in v]
    if isinstance(v, dict):
        return {k: _clean(x) for k, x in v.items()}
    return v


def make_slot_document(key, item, context, folder):
    """서류함에 맞는 서류가 없는 필수 칸에 낼 가상 문서를 가상 고객이 작성하고 PDF 로 만든다."""
    slot = {"title": item["title"], "description": (item.get("description") or "")[:800]}
    prompt = (f"회사 자료:\n{company_text(key)}\n\n입찰 공고: {context}\n\n"
              f"서류 칸:\n{json.dumps(slot, ensure_ascii=False)}\n\n{SLOT_DOC_RULES}")
    raw = ask_claude(DOC_SYSTEM, prompt)
    m = re.search(r"\{.*\}", raw, re.S)
    d = _clean(json.loads(m.group(0))) if m else {}
    if not d.get("title") or not d.get("sections"):
        raise RuntimeError(f"가상 서류 답의 꼴이 틀림: {raw[:300]}")
    co = yaml.safe_load(company_text(key))["company"]
    html = make_env().get_template("90_slot_document.html.j2").render(
        d=d, co=co, doc_no=d.get("reference_no") or "SIM", doc_title=d["title"], issued=today_kst())
    stem = f"slot_{item['requirementItemId']}"
    html_path = folder / f"{stem}.html"
    html_path.write_text(html, encoding="utf-8")
    pdf_path = folder / f"{re.sub(r'[^A-Za-z0-9]+', '_', d['title']).strip('_')[:60]}.pdf"
    to_pdf(html_path, pdf_path)
    return pdf_path


class NoBid(Exception):
    """가상 고객이 공고의 자격 조건을 충족하지 못한다고 확인해 입찰할 수 없는 건."""


def answer_condition(key, condition, context):
    """가상 고객이 조건을 충족하는지(MET, NOT_MET)와 확인 내용을 답한다(CR-221, BIZ-124)."""
    prompt = (f"회사 자료:\n{company_text(key)}\n\n입찰 공고: {context}\n\n"
              f"입찰 대행사가 진행 전에 확인을 요청한 조건입니다.\n조건: {condition}\n\n"
              "회사가 이 조건을 충족하면 MET, 충족하지 못하면 NOT_MET 으로 판단하고, 확인 내용을 500자 이내로 씁니다. "
              "확인 내용에는 근거가 회사 자료의 어느 항목인지 함께 씁니다. "
              '다음 JSON 하나만 출력합니다: {"result": "MET 또는 NOT_MET", "note": "<확인 내용>"}')
    raw = ask_claude(CUSTOMER_SYSTEM, prompt)
    m = re.search(r"\{.*\}", raw, re.S)
    answer = json.loads(m.group(0)) if m else {}
    if answer.get("result") not in ("MET", "NOT_MET") or not str(answer.get("note") or "").strip():
        raise RuntimeError(f"가상 고객 답의 꼴이 틀림: {raw[:300]}")
    return answer["result"], clean_note(str(answer["note"]))


class Case:
    def __init__(self, ledger, sol, rec, admin, comps):
        self.ledger, self.sol, self.rec, self.admin, self.comps = ledger, sol, rec, admin, comps
        self.key = rec["company"]
        self.cust = Api()
        self.cust.login(*ensure_account_secret(self.key))

    def save(self):
        self.ledger[self.sol] = self.rec
        save_ledger(self.ledger)

    def stage(self, name):
        st = self.rec.setdefault("stages", {})
        if name in st and st[name].get("end"):
            return False
        st.setdefault(name, {})["start"] = st.get(name, {}).get("start") or now().isoformat(timespec="seconds")
        self.save()
        log(f"{self.sol} {name} 시작")
        return True

    def done(self, name, **info):
        s = self.rec["stages"][name]
        s["end"] = now().isoformat(timespec="seconds")
        s.update(info)
        self.save()
        log(f"{self.sol} {name} 끝 {json.dumps(info, ensure_ascii=False)[:300]}")

    def bid(self, tail=""):
        return f"/admin/bid-requests/{self.rec['bidRequestId']}{tail}"

    def state(self):
        return self.admin.get(self.bid())["state"]

    def run(self):
        self.copy_notice()
        self.make_notice()
        self.apply_and_attach()
        self.analyze()
        self.strategy()
        self.write()
        self.review()
        self.final()
        self.check_no_mail()
        self.rec["status"] = "DONE"
        self.save()

    def copy_notice(self):
        if not self.stage("공고 복사"):
            return
        src = self.rec["sourceOpportunityId"]
        test_id = f"SIM-{self.sol}-{now():%m%d}"
        res = self.admin.post("/admin/opportunities/manual", {"noticeId": test_id, "title": self.rec["title"]},
                              ok=(201,))
        opp = res["opportunityId"]
        self.rec.update(testNoticeId=test_id, opportunityId=opp)
        self.save()
        atts = [a for a in self.admin.get(f"/admin/opportunities/{src}/attachments")
                if a.get("downloadStatus") == "SUCCESS"]
        folder = FILES / self.sol
        folder.mkdir(parents=True, exist_ok=True)
        for a in atts:
            data = self.admin.get(f"/admin/opportunities/{src}/attachments/{a['id']}/download", timeout=300)
            path = folder / a["fileName"]
            path.write_bytes(data)
            with path.open("rb") as f:
                self.admin.call("POST", f"/admin/opportunities/{opp}/attachments",
                                files={"files": (a["fileName"], f, a.get("contentType") or "application/octet-stream")},
                                timeout=300)
        self.done("공고 복사", testNoticeId=test_id, attachments=len(atts))

    def make_notice(self):
        if not self.stage("공고 분석"):
            return
        if not self.rec.get("noticeId"):
            res = self.admin.post(f"/admin/opportunities/{self.rec['opportunityId']}/create-notice", ok=(202,))
            self.rec["noticeId"] = res["noticeId"]
            self.save()
        nid = self.rec["noticeId"]

        def finished():
            n = self.admin.get(f"/admin/notices/{nid}")
            return n if n["generationStatus"] in ("COMPLETED", "FAILED") else None

        n = wait_until(finished, 60 * 60, POLL, "공고 분석")
        if n["generationStatus"] == "FAILED":
            raise RuntimeError(f"공고 분석 실패: {n.get('errorMessage')}")
        self.admin.post(f"/admin/notices/{nid}/publish")
        self.done("공고 분석", koreanTitle=n.get("koreanTitle"))

    def apply_and_attach(self):
        if not self.stage("신청과 서류"):
            return
        if not self.rec.get("bidRequestId"):
            br = self.cust.post("/bid-requests", {"opportunityId": self.rec["noticeId"]}, ok=(201,))
            self.rec["bidRequestId"] = br["id"]
            self.save()
        bid = self.rec["bidRequestId"]
        self.cust.post(f"/bid-requests/{bid}/required-document-slots/auto-fill")
        pre = self.cust.get(f"/bid-requests/{bid}/pre-check")
        empty = [i for i in pre["clientItems"] if not i.get("document")]
        picked, made, missing = {}, [], []
        if empty:
            raw = self.cust.get("/member-documents")
            vault = [f["document"] for s in raw["fixedSlots"] for f in s["files"] if f.get("document")] + raw["others"]
            picked = pick_vault_docs(self.key, empty, vault)
            folder = FILES / self.sol
            folder.mkdir(parents=True, exist_ok=True)
            context = f"{self.rec['title']} ({self.sol})"
            for i in empty:
                rid = str(i["requirementItemId"])
                if rid in picked:
                    self.cust.post(f"/bid-requests/{bid}/required-document-slots/{rid}/from-vault",
                                   {"memberDocumentId": picked[rid]})
                elif i["mandatory"]:
                    pdf = make_slot_document(self.key, i, context, folder)
                    with pdf.open("rb") as f:
                        self.cust.call("POST", f"/bid-requests/{bid}/required-document-slots/{rid}/upload",
                                       files={"file": (pdf.name, f, "application/pdf")}, timeout=300)
                    made.append(i["title"])
                    log(f"{self.sol} 서류함에 없는 필수 서류를 가상 문서로 만들어 올림: {i['title']} ({pdf.name})")
        pre = self.cust.get(f"/bid-requests/{bid}/pre-check")
        missing = [i["title"] for i in pre["clientItems"] if i["mandatory"] and not i.get("document")]
        self.rec["generatedSlots"] = made
        self.rec["missingSlots"] = missing
        if not pre["canTransition"]:
            raise RuntimeError(f"고객 서류 칸이 비어 제출할 수 없음: {missing} {pre['summary']}")
        self.cust.patch(f"/bid-requests/{bid}/state", {"toState": "DOCS_RECEIVED", "notes": NOTE})
        self.done("신청과 서류", items=len(pre["clientItems"]), autoPicked=len(picked), generated=len(made),
                  summary=pre["summary"])

    def analyze(self):
        if not self.stage("입찰 분석"):
            return
        if self.state() == "DOCS_RECEIVED":
            self.admin.post(self.bid("/transition"), {"toState": "ANALYZING", "notes": NOTE})
        retried = False
        while True:
            a = wait_until(lambda: self._analysis_final(), 60 * 60, POLL, "입찰 분석")
            if a["status"] == "DONE":
                break
            if retried:
                raise RuntimeError(f"입찰 분석 실패: {a.get('failureReason')}")
            retried = True
            log(f"{self.sol} 입찰 분석 실패, 한 번 다시 돌림: {a.get('failureReason')}")
            self.admin.post(self.bid("/bid-analysis/run"), {})
        if not a.get("adminDecision"):
            decision = "GO" if a["aiVerdict"] == "STRONG_GO" else "CONDITIONAL_GO"
            note = f"{NOTE}: AI 판정 {a['aiVerdict']}, 끝까지 작성해 보기 위해 진행합니다."
            self.admin.post(self.bid("/bid-analysis/decision"), {"decision": decision, "note": note})
        self.done("입찰 분석", aiVerdict=a["aiVerdict"], pwin=a.get("pwinPercent"))

    def _analysis_final(self):
        ov = self.admin.get(self.bid("/bid-analysis"))
        a = ov.get("analysis")
        return a if a and a["status"] in FINAL_STATUSES else None

    def _strategy_final(self):
        ov = self.admin.get(self.bid("/win-strategy"))
        s = ov.get("strategy")
        return ov if s and s["status"] in FINAL_STATUSES else None

    def strategy(self):
        if not self.stage("수주 전략"):
            return
        context = f"{self.rec['title']} ({self.sol})"
        answered = []
        for _ in range(4):
            ov = wait_until(self._strategy_final, 40 * 60, POLL, "수주 전략")
            s, blockers = ov["strategy"], ov["approveBlockers"]
            if "ALREADY_APPROVED" in blockers or not blockers:
                break
            if s["status"] == "FAILED":
                log(f"{self.sol} 수주 전략 실패, 다시 돌림: {s.get('failureReason')}")
                self.admin.post(self.bid("/win-strategy/rerun"), {})
                continue
            if "METHOD_UNKNOWN" in blockers:
                self.admin.post(self.bid("/win-strategy/method"),
                                {"choice": "PROCEED_UNKNOWN", "reason": f"{NOTE}: 평가 방식 미확정 상태로 진행합니다."})
            if "CONDITION_OPEN" in blockers:
                results = {c["condition"]: c.get("result") for c in s.get("confirmations") or []}
                unresolved = [r["condition"] for r in (s.get("strategy") or {}).get("conditionResolutions") or []
                              if r.get("status") != "RESOLVED"]
                opened = [c for c in unresolved if c not in results]
                if not opened:
                    not_met = [c for c in unresolved if results.get(c) == "NOT_MET"]
                    if not_met:
                        # 미충족 조건의 다른 해소 방법은 관리자가 정할 일이라 시뮬레이션이 지어내지 않고 입찰 불가로 끝낸다
                        raise NoBid(f"고객이 충족하지 못한다고 확인한 조건: {', '.join(not_met)}")
                    raise RuntimeError(f"열린 조건이 있으나 답할 조건을 찾지 못함: {blockers}")
                for cond in opened:
                    result, note = answer_condition(self.key, cond, context)
                    self.admin.post(self.bid("/win-strategy/confirmations"),
                                    {"condition": cond, "result": result, "note": note})
                    answered.append(cond)
                self.admin.post(self.bid("/win-strategy/rerun"), {})
                continue
            ov = self.admin.get(self.bid("/win-strategy"))
            if not ov["approveBlockers"]:
                break
            raise RuntimeError(f"수주 전략 승인 불가: {ov['approveBlockers']}")
        ov = self.admin.get(self.bid("/win-strategy"))
        if "ALREADY_APPROVED" not in ov["approveBlockers"]:
            if ov["approveBlockers"]:
                raise RuntimeError(f"수주 전략 승인 불가: {ov['approveBlockers']}")
            self.admin.post(self.bid("/win-strategy/approve"), {"note": f"{NOTE} 승인"})
        self.done("수주 전략", answeredConditions=len(answered),
                  method=ov["strategy"].get("effectiveMethod"))

    def write(self):
        if not self.stage("목차와 작성"):
            return
        if self.state() == "ANALYZING":
            self.admin.post(self.bid("/transition"), {"toState": "GENERATING", "notes": f"{NOTE} 작성 시작"})

        def planned():
            ov = self.admin.get(self.bid("/proposal-planning"))
            p = ov.get("planning")
            return ov if p and p["status"] in ("WAITING", "CONFIRMED", "FAILED") else None

        ov = wait_until(planned, 40 * 60, POLL, "목차와 절 기획")
        if ov["planning"]["status"] == "FAILED":
            log(f"{self.sol} 목차 기획 실패, 다시 돌림: {ov['planning'].get('failureReason')}")
            self.admin.post(self.bid("/proposal-planning/rerun"), {})
            ov = wait_until(planned, 40 * 60, POLL, "목차와 절 기획")
        if ov["planning"]["status"] == "WAITING" and not ov["confirmable"]:
            # 관리자 화면에서 기획의 빈 곳을 메우는 길은 다시 기획하기뿐이라 관리자처럼 한 번 다시 돌린다
            log(f"{self.sol} 목차 확정 불가, 한 번 다시 기획: {ov['confirmBlockers']}")
            self.admin.post(self.bid("/proposal-planning/rerun"), {})
            wait_until(lambda: None if (self.admin.get(self.bid("/proposal-planning")).get("planning") or {}).get("status")
                       in ("WAITING", "CONFIRMED", "FAILED") else True, 10 * 60, 5, "다시 기획 시작")
            ov = wait_until(planned, 40 * 60, POLL, "목차와 절 기획")
        if ov["planning"]["status"] == "WAITING":
            if not ov["confirmable"]:
                raise RuntimeError(f"목차 확정 불가: {ov['confirmBlockers']}")
            self.admin.post(self.bid("/proposal-planning/confirm"), {"note": f"{NOTE} 목차 확정"})
        self.rec["documentIds"] = [d["documentId"] for d in ov["documents"]]
        self.save()
        wait_until(lambda: True if self.state() == "REVIEW" else None, 3 * 60 * 60, POLL * 2, "절 작성")
        self.done("목차와 작성", documents=len(self.rec["documentIds"]))

    def _drafting(self):
        for doc in self.rec["documentIds"]:
            for ch in self.admin.get(f"/admin/bid-documents/{doc}/chapters")["chapters"]:
                if any(s["status"] == "DRAFTING" for s in ch["sections"]):
                    return True
        return False

    def _review_final(self):
        ov = self.admin.get(self.bid("/review"))
        r = ov.get("review")
        return ov if r and r["status"] in FINAL_STATUSES else None

    def _review_again(self, ov):
        """실패한 회차는 끝난 검토관을 다시 돌리지 않도록 실패한 단계부터 이어 한다(CR-220)."""
        if ov.get("resumable"):
            self.admin.post(self.bid("/review/resume"))
        else:
            self.admin.post(self.bid("/review"))

    def review(self):
        if not self.stage("전체 리뷰"):
            return
        ov = self.admin.get(self.bid("/review"))
        if not ov.get("review") or ov["review"]["status"] == "FAILED":
            self._review_again(ov)
        ov = wait_until(self._review_final, 90 * 60, POLL, "전체 리뷰")
        if ov["review"]["status"] == "FAILED":
            log(f"{self.sol} 전체 리뷰 실패, 한 번 다시 돌림: {ov['review'].get('failureReason')}")
            self._review_again(ov)
            ov = wait_until(self._review_final, 90 * 60, POLL, "전체 리뷰")
            if ov["review"]["status"] == "FAILED":
                raise RuntimeError(f"전체 리뷰 실패: {ov['review'].get('failureReason')}")
        valid = [i["issueId"] for i in ov["issues"]
                 if i["verdict"] == "VALID" and i["status"] == "OPEN" and not i.get("stale")]
        if valid:
            self.admin.post(self.bid("/review/apply"), {"issueIds": valid}, ok=(202,))
            time.sleep(POLL)
            wait_until(lambda: None if self._drafting() else True, 90 * 60, POLL, "리뷰 반영")
        self.done("전체 리뷰", summary=ov["summary"], applied=len(valid))

    def final(self):
        if not self.stage("제출 검사"):
            return
        self.admin.post(self.bid("/final-check"), timeout=900)
        chk = self.admin.get(self.bid("/submission-check"))
        self.rec["result"] = {"submittable": chk["submittable"], "blockers": chk["blockers"],
                              "price": chk.get("price", {}).get("status")}
        self.done("제출 검사", **self.rec["result"])

    def close_no_bid(self, reason):
        """실제 고객이라도 입찰할 수 없는 건은 관리자가 종료하듯 입찰 건을 종료하고 입찰 불가로 기록한다."""
        self.admin.post(self.bid("/transition"), {"toState": "CLOSED", "notes": f"{NOTE}: 입찰 불가. {reason}"[:950]})
        self.rec["status"] = "NO_BID"
        self.rec["noBidReason"] = reason
        self.save()
        log(f"{self.sol} 입찰 불가로 종료: {reason}")
        self.check_no_mail()

    def check_no_mail(self):
        """CR-214: 테스트 공고 건은 관리자와 고객 모두에게 알림 메일이 기록되지 않아야 한다."""
        email = ensure_account_secret(self.key)[0]
        since = self.rec["stages"]["신청과 서류"]["start"][:19].replace("T", " ")
        rows = prod_db("SELECT COUNT(*) n FROM notification_db.message_logs "
                       f"WHERE sent_at >= '{since}' AND (recipient = '{email}' "
                       f"OR content LIKE '%{self.rec['testNoticeId']}%' OR content LIKE '%{self.rec['bidRequestId']}%');")
        self.rec["mailLogs"] = int(rows[0]["n"])
        self.save()
        log(f"{self.sol} 알림 메일 기록 {self.rec['mailLogs']}건")


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--list", action="store_true")
    ap.add_argument("--sol")
    ap.add_argument("--company", choices=COMPANY_KEYS)
    ap.add_argument("--max", type=int, default=0)
    args = ap.parse_args()

    comps = companies()
    ledger = load_ledger()
    todo = [r for r in ledger.values() if r.get("status") == "RUNNING"]
    for r in candidates(ledger, comps, args.sol):
        if args.company:
            r["company"] = args.company
        prev = ledger.get(r["sol"])
        if prev and prev.get("status") == "RUNNING":
            continue
        if prev and prev.get("status") == "STOPPED" and args.sol:
            prev["status"] = "RUNNING"
            prev.pop("stopReason", None)
            todo.append(prev)
            continue
        todo.append({"sol": r["sol"], "title": r["title"], "naics": r["naics"], "due": r["due"],
                     "company": r["company"], "sourceOpportunityId": r["id"],
                     "status": "RUNNING" if r["company"] else "NO_MATCH"})
    if args.list:
        for r in todo:
            print(r["sol"], r["naics"], r["company"], r["due"], r["title"][:60])
        return
    env = load_env()
    admin = Api()
    admin.login(env["SMOKE_ADMIN_EMAIL"], env["SMOKE_ADMIN_PASSWORD"])
    count = 0
    for r in todo:
        if r["status"] == "NO_MATCH":
            ledger[r["sol"]] = r
            save_ledger(ledger)
            log(f"{r['sol']} 맞는 가상 회사 없음 NAICS {r['naics']}")
            continue
        if args.max and count >= args.max:
            break
        count += 1
        admin.login(env["SMOKE_ADMIN_EMAIL"], env["SMOKE_ADMIN_PASSWORD"])
        case = Case(ledger, r["sol"], r, admin, comps)
        try:
            case.run()
            log(f"{r['sol']} 완료 {json.dumps(r.get('result'), ensure_ascii=False)}")
        except NoBid as e:
            case.close_no_bid(str(e))
        except Exception as e:
            r["status"] = "STOPPED"
            r["stopReason"] = str(e)[:500]
            case.save()
            log(f"{r['sol']} 멈춤: {e}\n{traceback.format_exc()[-1500:]}")


if __name__ == "__main__":
    main()

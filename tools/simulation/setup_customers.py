#!/usr/bin/env python3
"""상용에 가상 고객 계정을 만들고 회원 기간을 주고 회사 서류를 서류함에 올린다. 여러 번 돌려도 같은 결과가 된다.

사용: python3 tools/simulation/setup_customers.py [회사키 ...]
먼저 render_docs.py 로 서류를 만들어 둔다. 가상 사업자번호는 국세청 조회로 확인되지 않으므로
승인 대기로 신청하고 시험 관리자가 승인한다(CR-228). 인증번호는 알림 서버 발송 기록에서 읽는다(메일 주소는 example.com 이라 실제로 가지 않는다).
"""
import datetime as dt
import json
import re
import sys
import time

import yaml

from simlib import (COMPANY_KEYS, HERE, Api, ApiError, ensure_account_secret, load_env, prod_db, today_kst)

MEMBERSHIP_MEMO = "가상 고객 작성 시뮬레이션용 회원 기간"
LANG = {"BUSINESS_REGISTRATION_CERTIFICATE": "KO", "COMPANY_PROFILE": "EN"}


def read_signup_code(email, not_before):
    for _ in range(12):
        rows = prod_db(
            "SELECT content, sent_at FROM notification_db.message_logs "
            f"WHERE recipient='{email}' AND template_code='BID_EMAIL_CODE' ORDER BY id DESC LIMIT 1;")
        if rows and rows[0]["sent_at"] >= not_before:
            m = re.search(r"\b(\d{6})\b", rows[0]["content"])
            if m:
                return m.group(1)
        time.sleep(5)
    raise RuntimeError(f"{email} 인증번호를 발송 기록에서 찾지 못함")


def upload_registration(api, key, email):
    manifest = json.loads((HERE / "out" / key / "manifest.json").read_text(encoding="utf-8"))
    name = next(d["file"] for d in manifest["docs"] if d["category"] == "BUSINESS_REGISTRATION")
    with (HERE / "out" / key / name).open("rb") as f:
        return api.call("POST", "/auth/business-registrations", files={"file": (name, f, "application/pdf")},
                        data={"email": email})["checkToken"]


def approve_signup(admin, email):
    page = 0
    while True:
        found = admin.get(f"/admin/members?approvalStatus=PENDING&size=100&page={page}")
        for m in found["content"]:
            if m["email"] == email:
                admin.post(f"/admin/members/{m['id']}/signup-approval", {"decision": "APPROVED"})
                return
        page += 1
        if page >= found["totalPages"]:
            raise RuntimeError(f"{email} 승인 대기 신청을 찾지 못함")


def ensure_account(admin, key, c):
    email, password = ensure_account_secret(key)
    api = Api()
    try:
        api.login(email, password)
        print(f"{key}: 계정 있음 {email}")
    except ApiError as e:
        if e.status not in (400, 401, 404):
            raise
        not_before = prod_db("SELECT DATE_FORMAT(NOW(), '%Y-%m-%d %H:%i:%s') t;")[0]["t"]
        api.post("/auth/email-codes", {"email": email})
        code = read_signup_code(email, not_before)
        api.post("/auth/email-codes/verify", {"email": email, "code": code})
        co = c["company"]
        api.post("/auth/register", {
            "email": email, "password": password, "companyName": co["name_en"],
            "contactPerson": c["personnel"][0]["name_en"], "phone": co["phone"],
            "businessRegistrationNumber": co["brn"], "address": co["address_en"],
            "businessCheckToken": upload_registration(api, key, email),
            "representativeName": co["ceo_ko"], "openedOn": co["established"].isoformat(), "requestApproval": True,
            "agreeTerms": True, "agreePrivacy": True,
        })
        approve_signup(admin, email)
        api.login(email, password)
        print(f"{key}: 계정 만듦 {email}")
    co = c["company"]
    me = api.patch("/members/me", {
        "companyName": co["name_en"], "businessRegistrationNumber": co["brn"],
        "contactPerson": c["personnel"][0]["name_en"], "phone": co["phone"], "address": co["address_en"],
    })
    return api, me["id"]


def ensure_membership(admin, member_id, key):
    lines = admin.get(f"/admin/members/{member_id}/memberships")
    if any(l.get("current") for l in lines):
        print(f"{key}: 회원 기간 있음")
        return
    start = today_kst()
    end = start.replace(year=start.year + 1) - dt.timedelta(days=1)
    admin.post(f"/admin/members/{member_id}/memberships",
               {"startsOn": start.isoformat(), "endsOn": end.isoformat(), "memo": MEMBERSHIP_MEMO})
    print(f"{key}: 회원 기간 줌 {start} ~ {end}")


def ensure_documents(api, key):
    manifest = json.loads((HERE / "out" / key / "manifest.json").read_text(encoding="utf-8"))
    vault = api.get("/member-documents")
    have = {f["document"]["fileName"]: f["document"] for s in vault["fixedSlots"] for f in s["files"] if f.get("document")}
    have |= {d["fileName"]: d for d in vault["others"]}
    uploaded = replaced = 0
    for d in manifest["docs"]:
        path = HERE / "out" / key / d["file"]
        old = have.get(d["file"])
        if old:
            # 회사 파일을 고쳐 서류를 다시 작성했으면 고객이 하듯 서류함의 같은 서류를 교체한다
            if old.get("fileSize") != path.stat().st_size:
                with path.open("rb") as f:
                    api.call("PUT", f"/member-documents/{old['id']}", files={"file": (d["file"], f, "application/pdf")},
                             data={"displayName": old.get("displayName") or d["display_name"]})
                replaced += 1
            continue
        data = {"category": d["category"], "displayName": d["display_name"]}
        if d["category"] in LANG:
            data["language"] = LANG[d["category"]]
        with path.open("rb") as f:
            api.call("POST", "/member-documents", files={"file": (d["file"], f, "application/pdf")}, data=data)
        uploaded += 1
    print(f"{key}: 서류 {uploaded}건 올림, {replaced}건 교체")


def main(keys):
    env = load_env()
    admin = Api()
    admin.login(env["SMOKE_ADMIN_EMAIL"], env["SMOKE_ADMIN_PASSWORD"])
    for key in keys or COMPANY_KEYS:
        c = yaml.safe_load((HERE / "companies" / f"{key}.yaml").read_text(encoding="utf-8"))
        api, member_id = ensure_account(admin, key, c)
        ensure_membership(admin, member_id, key)
        ensure_documents(api, key)


if __name__ == "__main__":
    main(sys.argv[1:])

"""시뮬레이션 공통: 상용 API 호출, 시험 계정 파일, 상용 DB 읽기."""
import datetime as dt
import json
import secrets
import subprocess
import time
from pathlib import Path

import requests

HERE = Path(__file__).resolve().parent
REPO = HERE.parent.parent
ENV_FILE = REPO / ".env.prodtest.local"
PROD_DB_CMD = REPO / "tools" / "testbook" / "prod_db_cmd.sh"
API_BASE = "https://woojinusbid.com/api"
KST = dt.timezone(dt.timedelta(hours=9))
COMPANY_KEYS = ["facility", "construction", "supply"]


def today_kst():
    return dt.datetime.now(KST).date()


def load_env():
    env = {}
    if ENV_FILE.exists():
        for line in ENV_FILE.read_text(encoding="utf-8").splitlines():
            line = line.strip()
            if line and not line.startswith("#") and "=" in line:
                k, v = line.split("=", 1)
                env[k.strip()] = v.strip()
    return env


def ensure_account_secret(key):
    """가상 고객 계정 메일과 비밀번호를 시험 계정 파일에서 읽고, 없으면 만들어 덧붙인다."""
    env = load_env()
    ek, pk = f"SIM_{key.upper()}_EMAIL", f"SIM_{key.upper()}_PASSWORD"
    if ek not in env:
        email = f"sim-{key}@example.com"
        password = secrets.token_urlsafe(18) + "a1"
        with ENV_FILE.open("a", encoding="utf-8") as f:
            f.write(f"\n# 가상 고객 시뮬레이션 {key} (tools/simulation, {today_kst()})\n{ek}={email}\n{pk}={password}\n")
        ENV_FILE.chmod(0o600)
        env[ek], env[pk] = email, password
    return env[ek], env[pk]


def prod_db(sql):
    """상용 DB 읽기 전용 조회. 머리행 있는 탭 구분 결과를 dict 목록으로 돌려준다."""
    out = subprocess.run([str(PROD_DB_CMD)], input=sql, capture_output=True, text=True, timeout=120)
    if out.returncode != 0:
        raise RuntimeError(f"prod_db 실패: {out.stderr.strip()[:300]}")
    lines = [l for l in out.stdout.splitlines() if l.strip()]
    if not lines:
        return []
    head = lines[0].split("\t")
    return [dict(zip(head, l.split("\t"))) for l in lines[1:]]


class ApiError(RuntimeError):
    def __init__(self, method, path, status, body):
        super().__init__(f"{method} {path} {status}: {body[:400]}")
        self.status = status
        self.body = body


class Api:
    def __init__(self, token=None):
        self.token = token
        self.s = requests.Session()

    def _h(self):
        return {"Authorization": f"Bearer {self.token}"} if self.token else {}

    def call(self, method, path, json_body=None, files=None, data=None, ok=(200, 201, 202, 204), timeout=120):
        r = self.s.request(method, API_BASE + path, json=json_body, files=files, data=data,
                           headers=self._h(), timeout=timeout)
        if r.status_code not in ok:
            raise ApiError(method, path, r.status_code, r.text)
        if not r.content:
            return None
        try:
            return r.json()
        except ValueError:
            return r.content

    def get(self, path, **kw):
        return self.call("GET", path, **kw)

    def post(self, path, body=None, **kw):
        return self.call("POST", path, json_body=body, **kw)

    def patch(self, path, body=None, **kw):
        return self.call("PATCH", path, json_body=body, **kw)

    def login(self, email, password):
        res = self.post("/auth/login", {"email": email, "password": password})
        self.token = res["accessToken"]
        return res


def wait_until(fn, timeout_s, interval_s=20, what=""):
    """fn() 이 None 이 아닌 값을 돌려줄 때까지 기다린다. 시간을 넘기면 TimeoutError."""
    deadline = time.time() + timeout_s
    while True:
        v = fn()
        if v is not None:
            return v
        if time.time() > deadline:
            raise TimeoutError(f"{what} {timeout_s}초 안에 끝나지 않음")
        time.sleep(interval_s)


def dump(obj):
    return json.dumps(obj, ensure_ascii=False, indent=2, default=str)

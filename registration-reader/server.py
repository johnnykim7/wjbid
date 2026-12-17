"""회원가입 사업자등록증 읽기 서비스 (CR-228). POST /read 로 파일 한 장을 받아 적힌 값을 돌려준다."""
import json
import logging
import os
import threading
import time
from http import HTTPStatus
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

import cv2
import numpy as np

from fields import Registration, extract
from image import UnreadableFile, decode
from ocr import Ocr

PORT = int(os.environ.get("PORT", "8000"))
MAX_BODY_BYTES = int(os.environ.get("MAX_BODY_MB", "20")) * 1024 * 1024
THREADS = int(os.environ.get("OCR_THREADS", "2"))
SOCKET_TIMEOUT_SEC = 30
CONTENT_TYPES = ("application/pdf", "image/jpeg", "image/png")

log = logging.getLogger("registration-reader")
ocr = Ocr(THREADS)
# 동시에 여러 장을 읽으면 메모리 한도를 초과하므로 한 장씩 읽는다
one_at_a_time = threading.Lock()


def read(content: bytes, content_type: str) -> Registration:
    with one_at_a_time:
        started = time.monotonic()
        result = extract(ocr.lines(decode(content, content_type)))
    # 읽은 값은 개인정보라 남기지 않고 값이 있는지만 남긴다
    log.info("read %.1fs certificate=%s company=%s number=%s names=%d opened=%s", time.monotonic() - started,
             result.certificate, bool(result.company_name), bool(result.business_number),
             len(result.representative_names), bool(result.opened_on))
    return result


class Handler(BaseHTTPRequestHandler):
    timeout = SOCKET_TIMEOUT_SEC

    def do_GET(self):
        if self.path == "/health":
            self._reply(HTTPStatus.OK, {"status": "UP"})
        else:
            self._reply(HTTPStatus.NOT_FOUND, {"error": "NOT_FOUND"})

    def do_POST(self):
        if self.path != "/read":
            return self._reply(HTTPStatus.NOT_FOUND, {"error": "NOT_FOUND"})
        content_type = self.headers.get_content_type()
        if content_type not in CONTENT_TYPES:
            return self._reply(HTTPStatus.UNSUPPORTED_MEDIA_TYPE, {"error": "UNSUPPORTED_TYPE"})
        length = self.headers.get("Content-Length", "")
        if not length.isdigit():
            return self._reply(HTTPStatus.LENGTH_REQUIRED, {"error": "LENGTH_REQUIRED"})
        if int(length) > MAX_BODY_BYTES:
            return self._reply(HTTPStatus.REQUEST_ENTITY_TOO_LARGE, {"error": "TOO_LARGE"})
        try:
            result = read(self.rfile.read(int(length)), content_type)
        except UnreadableFile as e:
            log.warning("unreadable file: %s", e)
            return self._reply(HTTPStatus.UNPROCESSABLE_ENTITY, {"error": "UNREADABLE_FILE"})
        except Exception:
            log.exception("read failed")
            return self._reply(HTTPStatus.INTERNAL_SERVER_ERROR, {"error": "READ_FAILED"})
        self._reply(HTTPStatus.OK, {
            "certificate": result.certificate,
            "companyName": result.company_name,
            "businessNumber": result.business_number,
            "representativeNames": result.representative_names,
            "openedOn": result.opened_on,
            "address": result.address,
        })

    def _reply(self, status: HTTPStatus, body: dict):
        data = json.dumps(body, ensure_ascii=False).encode()
        self.send_response(status)
        self.send_header("Content-Type", "application/json; charset=utf-8")
        self.send_header("Content-Length", str(len(data)))
        self.end_headers()
        self.wfile.write(data)
        # 본문을 다 읽지 않고 거절한 연결을 이어 쓰면 남은 본문이 다음 요청으로 읽힌다
        self.close_connection = True

    def log_message(self, *args):
        """요청마다 한 줄씩 남기는 기본 기록을 끈다. 상태 확인이 30초마다 온다."""


if __name__ == "__main__":
    logging.basicConfig(level=logging.INFO, format="%(asctime)s %(levelname)s %(message)s")
    # 모델은 처음 읽을 때 열린다. 열지 못하면 정상으로 보이지 않고 바로 멈추도록 숫자가 적힌 그림을 한 번 읽는다
    paper = np.full((600, 400, 3), 255, "uint8")
    if not ocr.lines(cv2.putText(paper, "1234567890", (40, 300), cv2.FONT_HERSHEY_SIMPLEX, 1.5, (0, 0, 0), 3)):
        raise RuntimeError("글자 인식이 동작하지 않음")
    log.info("listening on %d", PORT)
    ThreadingHTTPServer(("", PORT), Handler).serve_forever()

import http.client
import io
import json
import threading
from http.server import ThreadingHTTPServer
from pathlib import Path

import pytest
from PIL import Image

import server

SAMPLES = Path(__file__).parent / "samples"


def png(width, height):
    out = io.BytesIO()
    Image.new("1", (width, height), 1).save(out, "PNG")
    return out.getvalue()


@pytest.fixture(scope="module")
def call():
    running = ThreadingHTTPServer(("127.0.0.1", 0), server.Handler)
    threading.Thread(target=running.serve_forever, daemon=True).start()

    def request(content_type, body, length=None):
        connection = http.client.HTTPConnection("127.0.0.1", running.server_port, timeout=60)
        connection.putrequest("POST", "/read")
        connection.putheader("Content-Type", content_type)
        connection.putheader("Content-Length", str(length or len(body)))
        connection.endheaders(body)
        response = connection.getresponse()
        return response.status, json.loads(response.read())

    yield request
    running.shutdown()


@pytest.mark.parametrize("content_type, body, length, status", [
    ("text/plain", b"hello", None, 415),
    ("image/png", b"x", server.MAX_BODY_BYTES + 1, 413),
    ("image/png", b"\x89PNG\r\n\x1a\nbroken", None, 422),
    ("application/pdf", (SAMPLES / "locked.pdf").read_bytes(), None, 422),
    ("image/png", png(2000, 3), None, 422),
    ("image/png", png(13000, 14000), None, 422),
])
def test_tc_brr_007_요청_거부(call, content_type, body, length, status):
    assert call(content_type, body, length)[0] == status
    again, read = call("image/png", (SAMPLES / "corp_side.png").read_bytes())
    assert again == 200
    assert read == {"certificate": True, "companyName": "주식회사 가나다건설시험", "businessNumber": "123-45-67890",
                    "representativeNames": ["홍길동"], "openedOn": "2019-04-01", "address": "서울특별시 가상구 시험로12, 3층"}

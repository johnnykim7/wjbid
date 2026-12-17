"""가상 사업자로 만든 견본을 실제 모델로 읽는다 (CR-228). models/ 에 Dockerfile 이 받는 두 모델이 있어야 한다."""
from pathlib import Path

import pytest

from fields import Registration, extract
from image import decode
from ocr import Ocr

SAMPLES = Path(__file__).parent / "samples"
TYPES = {".pdf": "application/pdf", ".png": "image/png", ".jpg": "image/jpeg"}
CORP = ("주식회사미래설비엔지니어링시험", "666-77-88899", ["황모의", "남궁가상"], "2011-01-03")
PERSON = ("하늘바다조경시험", "555-66-77788", ["강견본"], "2016-08-17")
JOINT = ("라마바전기시험", "222-33-44455", ["김가상", "이시험"], "2021-10-15")
PLAIN = ("주식회사가나다건설시험", "123-45-67890", ["홍길동"], "2019-04-01")


@pytest.fixture(scope="module")
def read():
    ocr = Ocr(threads=2)

    def run(name: str) -> Registration:
        file = SAMPLES / name
        return extract(ocr.lines(decode(file.read_bytes(), TYPES[file.suffix])))

    return run


@pytest.mark.parametrize("name, expected", [
    ("corp.pdf", CORP), ("person_photo.jpg", PERSON), ("joint_photo.jpg", JOINT), ("corp_dark.jpg", CORP),
    ("corp_small.jpg", PLAIN), ("corp_side.png", PLAIN), ("person_flipped.jpg", PERSON),
])
def test_tc_brr_001_견본_다섯값(read, name, expected):
    result = read(name)
    company, number, names, opened_on = expected
    assert result.certificate
    assert result.business_number == number
    # 흐린 사진은 값을 비울 수 있지만 적힌 것과 다른 값을 내면 안 된다
    assert result.company_name.replace(" ", "") in (company, "")
    assert result.representative_names in (names, [])
    assert result.opened_on in (opened_on, "")


@pytest.mark.parametrize("name, expected", [
    ("corp.pdf", "경기도 가상시 시험구 예시대로 1234, 501호"), ("corp_dark.jpg", "경기도 가상시 시험구 예시대로 1234, 501호"),
    ("person_photo.jpg", "대전광역시 가상구 모의로 91, 2층(시험동)"), ("person_flipped.jpg", "대전광역시 가상구 모의로 91, 2층(시험동)"),
    ("joint_photo.jpg", "경기도 가상시 견본로 34"), ("corp_side.png", "서울특별시 가상구 시험로 12, 3층"),
])
def test_tc_brr_008_견본_주소(read, name, expected):
    # 띄어쓰기는 고객이 확인하고 고친다
    assert read(name).address.replace(" ", "") == expected.replace(" ", "")


@pytest.mark.parametrize("name", ["bankbook.png", "registration_proof.png"])
def test_tc_brr_002_다른문서_등록증아님(read, name):
    assert read(name) == Registration()


def test_tc_brr_003_흐린값_빈값(read):
    assert read("opened_on_hidden.png") == Registration(True, "사아자상사시험", "333-44-55566", ["박견본"], "", "부산광역시 가상구 모의길 56")

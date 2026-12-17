import pytest

from fields import extract
from ocr import Word


def certificate(*lines):
    """한 줄은 글 상자 여러 개, 글 상자는 글 또는 (글, 점수)"""
    def words(line):
        for i, box in enumerate(line if isinstance(line, list) else [line]):
            text, score = box if isinstance(box, tuple) else (box, 0.95)
            yield Word(text, score, float(i))
    return extract([list(words(line)) for line in ["사업자등록증", *lines]])


@pytest.mark.parametrize("lines, number", [
    (["법인등록번호 : 110111-0000001"], ""),
    (["등록번호 : 123-45-67890", "비고 : 등록번호 : 999-99-99999"], "123-45-67890"),
    (["등록번호 : 123-45-678901"], ""),
    ([("등록번호 : 123-45-67890", 0.5)], ""),
])
def test_tc_brr_004_번호_법인등록번호와구분(lines, number):
    assert certificate(*lines if not isinstance(lines[0], tuple) else [lines]).business_number == number


@pytest.mark.parametrize("line, names", [
    ("성 명 : 홍길동", ["홍길동"]),
    (["성 명", ": 김가상 외 1명(공동사업자:이시험)"], ["김가상", "이시험"]),
    ("대 표 자 : 황모의(각자대표), 남궁가상(각자대표)", ["황모의", "남궁가상"]),
    ("대표자(성명) : 홍 길 동", ["홍길동"]),
    ("대표자(대표유형):홍길동", ["홍길동"]),
    (["대 표 자(대표유형)", ": 황모의(각자), 남궁가상(각자)"], ["황모의", "남궁가상"]),
    ("대표자 : 최모의정가짜", []),
    (["성", "명:강견본", "생 년 월 일:1979 년 11 월 23 일"], ["강견본"]),
    ("성명 : 강견본 생년월일 : 1979년 11월 23일", ["강견본"]),
    (["대표자", "John A. Smith"], ["John A. Smith"]),
    (["대", "#", "자:천민우"], ["천민우"]),
    (["대표자", ("홍길동", 0.5)], []),
])
def test_tc_brr_005_이름_나누기(line, names):
    assert certificate(line).representative_names == names


@pytest.mark.parametrize("line, opened_on", [
    ("개업연월일 : 2021년 02월 30일", ""),
    ("개 업 연 월 일 : 2021 년 2 월 3 일", "2021-02-03"),
    (["개업연월일", "2011년01월03일", "법인등록번호:110111-0000002"], "2011-01-03"),
    ("생년월일 : 1979년 11월 23일", ""),
])
def test_tc_brr_006_날짜_없는날짜(line, opened_on):
    assert certificate(line).opened_on == opened_on


@pytest.mark.parametrize("lines, address", [
    (["사업장 소재지 : 경기도 가상시 시험로 12,3층"], "경기도 가상시 시험로 12, 3층"),
    (["사 업 장 소 재 지 : 경기도 가상시 시험로 12, 3층(견본동, 모의아이원", "플러스)", "본 점 소 재 지 : 서울특별시 가상구 견본로 5"],
     "경기도 가상시 시험로 12, 3층(견본동, 모의아이원플러스)"),
    ([["사업장 소재지", "서울특별시 가상구 시험로 12"], ["본점소재지", "서울특별시 가상구 견본로 5"]], "서울특별시 가상구 시험로 12"),
    (["사업장소재지 : 부산광역시 가상구 모의길 56", ["사업의종류", "업태 도소매"]], "부산광역시 가상구 모의길 56"),
    (["사업장소재지 : 경기도 가상시 시험로 12, 3층(견본동, 모의", ("타워)", 0.5)], ""),
    (["본점소재지 : 서울특별시 가상구 견본로 5"], ""),
])
def test_tc_brr_008_주소_이어진줄(lines, address):
    assert certificate(*[[x] if isinstance(x, tuple) else x for x in lines]).address == address

"""인식한 줄에서 사업자등록증의 값을 찾는다. 또렷하지 않거나 둘 이상으로 읽힐 수 있으면 비워 둔다."""
import re
from dataclasses import dataclass, field
from datetime import date

from ocr import Word

MIN_SCORE = 0.75
# 긴 주소는 두 줄을 넘지 않는다. 한 줄은 잘못 나뉜 경우를 위한 여유다
MAX_ADDRESS_LINES = 3

# 글 상자와 글 상자 사이. 정규식의 공백으로도 세어진다
_BOX = "\x1f"
_TITLE = re.compile(r"\W*사업자등록증(?:[(（].*)?\W*")


def _label(text: str) -> str:
    """등록증의 이름표는 글자 사이를 띄워 적는다(대 표 자)."""
    return r"\s*".join(text)


def _loose(text: str) -> str:
    """한 글자를 잘못 읽었거나 놓친 이름표까지 찾는다."""
    return "|".join(r"\s*".join([*text[:i], r"[^\s:：]?", *text[i + 1:]]) for i in range(len(text)))


_COMPANY = re.compile(rf"\W*(?:{_label('법인명')}|{_label('상호')})(?:\W*(?:{_loose('단체명')}|{_label('법인명')}))?")
_REPRESENTATIVE = re.compile(rf"\W*(?:{_loose('대표자')}|{_label('성명')})(?:\W*(?:{_label('대표자')}|{_label('성명')}|{_loose('대표유형')}))?")
_OPENED_ON = re.compile(rf"\W*(?:{_loose('개업연월일')})")
_ADDRESS = re.compile(rf"\W*(?:{_loose('사업장소재지')})")
# 주소 다음에 오는 칸. 쌍점을 놓쳐도 다른 칸을 주소에 잇지 않게 한다
_AFTER_ADDRESS = re.compile("|".join(["[:：]", _loose("본점소재지"), _loose("사업의종류"), *map(_label, ("업태", "종목", "발급사유", "교부사유", "공동사업자"))]))
_BUSINESS_NUMBER = re.compile(rf"\W*{_label('등록번호')}")
_GAP = re.compile(r"[^\w(（]*")
# 같은 줄 오른쪽에 나란히 적히는 다른 칸. 생년월일을 이름으로 옮기지 않으려면 여기서 끊어야 한다
_NEXT = re.compile("|".join([_loose("생년월일"), *map(_label, ("주민등록", "법인등록", "개업연월일", "사업장소재지", "전화번호"))]))
_NUMBER = re.compile(r"(?<!\d)(\d{3})-?(\d{2})-?(\d{5})(?!\d)")
_DATE = re.compile(r"(\d{4})\D{0,2}(\d{1,2})\D{0,2}(\d{1,2})(?!\d)")
_NOT_A_NAME = re.compile(r"공\s*동\s*사\s*업\s*자|공\s*동\s*대\s*표|각\s*자\s*대\s*표|외\s*\d+\s*(?:명|인)|[(（]\s*(?:단독|공동|각자)\s*[)）]")
_NAME_BREAK = re.compile(r"[,，、·ㆍ/()（）:：;]+")
_KOREAN_NAME = re.compile(r"[가-힣]{2,4}")
_LATIN_NAME = re.compile(r"[A-Za-z][A-Za-z.'\- ]+")


@dataclass(frozen=True)
class Registration:
    certificate: bool = False
    company_name: str = ""
    business_number: str = ""
    representative_names: list[str] = field(default_factory=list)
    opened_on: str = ""
    address: str = ""


def extract(lines: list[list[Word]]) -> Registration:
    if not any(map(_is_title, lines)):
        return Registration()
    return Registration(
        certificate=True,
        company_name=_value(lines, _COMPANY),
        business_number=_business_number(_value(lines, _BUSINESS_NUMBER)),
        representative_names=_names(_value(lines, _REPRESENTATIVE)),
        opened_on=_date(_value(lines, _OPENED_ON)),
        address=_address(lines),
    )


def _is_title(line: list[Word]) -> bool:
    texts = [w.text for w in line]
    return any(_TITLE.fullmatch(_compact(t)) for t in [*texts, "".join(texts)])


def _compact(text: str) -> str:
    return re.sub(r"\s", "", text)


def _value(lines: list[list[Word]], label: re.Pattern) -> str:
    """이름표로 시작하는 줄에서 이름표 뒤의 글. 문장에 나온 이름표를 값으로 옮기지 않도록 쌍점이나 칸 구분이 있어야 한다."""
    for line in lines:
        text = _BOX.join(w.text for w in line)
        found = label.match(text)
        if not found:
            continue
        gap = _GAP.match(text, found.end())
        start = gap.end()
        if not re.search(rf"[:：;{_BOX}]", gap[0]) and not text[start:start + 1].isdigit():
            continue
        following = _NEXT.search(text, start)
        end = following.start() if following else len(text)
        scores = [s for w in line for s in [w.score] * (len(w.text) + 1)]
        if min(scores[start:end], default=0) < MIN_SCORE:
            return ""
        return re.sub(r"\s+", " ", text[start:end]).strip(" :：")
    return ""


def _address(lines: list[list[Word]]) -> str:
    """등록증은 긴 주소를 낱말 중간에서도 다음 줄로 넘긴다. 이어진 줄이 흐리면 잘린 주소를 내지 않고 비운다."""
    for i, line in enumerate(lines):
        address = _value([line], _ADDRESS)
        if not address:
            continue
        for following in lines[i + 1:i + MAX_ADDRESS_LINES]:
            text = " ".join(w.text for w in following)
            if _AFTER_ADDRESS.search(text):
                break
            if min(w.score for w in following) < MIN_SCORE:
                return ""
            address += text
        return re.sub(r",\s*", ", ", address).strip()
    return ""


def _business_number(text: str) -> str:
    found = _NUMBER.match(_compact(text))
    return "-".join(found.groups()) if found else ""


def _date(text: str) -> str:
    found = _DATE.match(_compact(text))
    if not found:
        return ""
    try:
        return date(*map(int, found.groups())).isoformat()
    except ValueError:
        return ""


def _names(text: str) -> list[str]:
    names: list[str] = []
    for part in _NAME_BREAK.split(_NOT_A_NAME.sub(",", text)):
        part = part.strip(" .-")
        if not part or re.search("대표|사업자", _compact(part)):
            continue
        if _KOREAN_NAME.fullmatch(_compact(part)):
            names.append(_compact(part))
        elif all(_KOREAN_NAME.fullmatch(p) for p in part.split()):
            names += part.split()
        elif _LATIN_NAME.fullmatch(part):
            names.append(part)
        else:
            return []
    return list(dict.fromkeys(names))

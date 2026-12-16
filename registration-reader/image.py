"""올린 파일을 글자 인식에 맞는 그림 한 장으로 바꾼다."""
import io

import cv2
import numpy as np
import pypdfium2 as pdfium
from PIL import Image, ImageOps

SHORT_SIDE = 1400
# 인식에 쓸 크기의 두 배까지만 펼친다. 휴대폰 원본을 그대로 펼치면 한 장이 수백 MB 를 차지한다
DECODE_SIDE = 2 * SHORT_SIDE
MAX_PIXELS = 120_000_000
# 이보다 길쭉하면 등록증이 아니다. 짧은 변을 키우는 동안 긴 변이 수십만 화소가 되어 메모리가 부족해진다
MAX_RATIO = 5
A4_RATIO = 297 / 210
PAPER_MIN_AREA = 0.25
PAPER_MAX_AREA = 0.97
# 종이 밝기를 1 로 볼 때 이보다 밝은 것은 바탕 무늬로 보고 지운다. 더 낮추면 흐린 사진의 글자 획이 끊긴다
PATTERN_LEVEL = 0.85

Image.MAX_IMAGE_PIXELS = MAX_PIXELS


class UnreadableFile(Exception):
    """깨졌거나 암호가 걸렸거나 그림이 지나치게 커서 열 수 없는 파일"""


def decode(content: bytes, content_type: str) -> np.ndarray:
    try:
        picture = _pdf(content) if content_type == "application/pdf" else _picture(content)
    except (pdfium.PdfiumError, OSError, ValueError, IndexError, SyntaxError, Image.DecompressionBombError) as e:
        raise UnreadableFile(type(e).__name__) from e
    if max(picture.size) > MAX_RATIO * min(picture.size):
        raise UnreadableFile("ratio")
    return cv2.cvtColor(np.asarray(picture), cv2.COLOR_RGB2BGR)


def _pdf(content: bytes) -> Image.Image:
    document = pdfium.PdfDocument(content)
    try:
        page = document[0]
        width, height = page.get_size()
        scale = min(SHORT_SIDE / min(width, height), 2 * DECODE_SIDE / max(width, height))
        return page.render(scale=scale).to_pil().convert("RGB")
    finally:
        document.close()


def _picture(content: bytes) -> Image.Image:
    picture = Image.open(io.BytesIO(content), formats=("JPEG", "PNG"))
    if picture.width * picture.height > MAX_PIXELS:
        raise ValueError("too many pixels")
    picture.draft("RGB", (DECODE_SIDE, DECODE_SIDE))
    if picture.mode in ("1", "P"):
        picture = picture.convert("RGBA" if picture.has_transparency_data else "RGB")
    picture.thumbnail((DECODE_SIDE, DECODE_SIDE))
    picture = ImageOps.exif_transpose(picture)
    if picture.has_transparency_data:
        paper = Image.new("RGBA", picture.size, "white")
        picture = Image.alpha_composite(paper, picture.convert("RGBA"))
    return picture.convert("RGB")


def straighten(image: np.ndarray) -> np.ndarray:
    """종이 네 귀퉁이를 찾아 반듯하게 편다. 찾지 못하면 크기만 맞춘다."""
    corners = _paper_corners(image)
    if corners is None:
        scale = SHORT_SIDE / min(image.shape[:2])
        return cv2.resize(image, None, fx=scale, fy=scale,
                          interpolation=cv2.INTER_CUBIC if scale > 1 else cv2.INTER_AREA)
    top_left, top_right, bottom_right, bottom_left = corners
    across = np.linalg.norm(top_right - top_left) + np.linalg.norm(bottom_right - bottom_left)
    down = np.linalg.norm(bottom_left - top_left) + np.linalg.norm(bottom_right - top_right)
    long_side = round(SHORT_SIDE * A4_RATIO)
    width, height = (long_side, SHORT_SIDE) if across > down else (SHORT_SIDE, long_side)
    target = np.array([[0, 0], [width, 0], [width, height], [0, height]], "float32")
    return cv2.warpPerspective(image, cv2.getPerspectiveTransform(corners, target), (width, height))


def _paper_corners(image: np.ndarray) -> np.ndarray | None:
    gray = cv2.GaussianBlur(cv2.cvtColor(image, cv2.COLOR_BGR2GRAY), (5, 5), 0)
    _, bright = cv2.threshold(gray, 0, 255, cv2.THRESH_BINARY + cv2.THRESH_OTSU)
    outlines, _ = cv2.findContours(bright, cv2.RETR_EXTERNAL, cv2.CHAIN_APPROX_SIMPLE)
    if not outlines:
        return None
    paper = max(outlines, key=cv2.contourArea)
    share = cv2.contourArea(paper) / (image.shape[0] * image.shape[1])
    shape = cv2.approxPolyDP(paper, 0.02 * cv2.arcLength(paper, True), True)
    if len(shape) != 4 or not PAPER_MIN_AREA < share < PAPER_MAX_AREA:
        return None
    points = shape.reshape(4, 2).astype("float32")
    total, gap = points.sum(axis=1), np.diff(points, axis=1).ravel()
    return np.array([points[total.argmin()], points[gap.argmin()], points[total.argmax()], points[gap.argmax()]])


def remove_pattern(image: np.ndarray) -> np.ndarray:
    """그늘을 없애고 바탕 무늬와 붉은 관인을 옅게 한다. 그대로 두면 글자에 겹쳐 다른 글자로 읽힌다."""
    brightest = image.max(axis=2)
    small = cv2.resize(brightest, None, fx=0.25, fy=0.25, interpolation=cv2.INTER_AREA)
    paper = cv2.GaussianBlur(cv2.dilate(small, np.ones((9, 9), "uint8")), (31, 31), 0)
    paper = cv2.resize(paper, (image.shape[1], image.shape[0]), interpolation=cv2.INTER_LINEAR)
    level = brightest / np.maximum(paper, 1).astype("float32")
    clean = np.clip(level / PATTERN_LEVEL, 0, 1) * 255
    return cv2.cvtColor(clean.astype("uint8"), cv2.COLOR_GRAY2BGR)

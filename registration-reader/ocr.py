"""그림에서 글자와 자리를 얻어 줄로 묶는다."""
import math
import os
import re
from dataclasses import dataclass
from pathlib import Path

import cv2
import numpy as np
from rapidocr import LangRec, ModelType, OCRVersion, RapidOCR

from image import remove_pattern, straighten

MODELS = Path(os.environ.get("MODEL_DIR", Path(__file__).parent / "models"))
TITLE = "사업자등록증"


@dataclass(frozen=True)
class Word:
    text: str
    score: float
    left: float


class Ocr:
    def __init__(self, threads: int):
        self._engine = RapidOCR(params={
            "Global.log_level": "error",
            # 글자 방향 판별 모델은 띄어 쓴 한글 이름표를 거꾸로 된 글자로 잘못 판단한다. 방향은 _upright 가 정한다
            "Global.use_cls": False,
            "Global.text_score": 0.3,
            "Global.max_side_len": 2000,
            "Det.ocr_version": OCRVersion.PPOCRV5,
            "Det.model_type": ModelType.MOBILE,
            "Det.model_path": str(MODELS / "det.onnx"),
            "Rec.ocr_version": OCRVersion.PPOCRV5,
            "Rec.model_type": ModelType.MOBILE,
            "Rec.lang_type": LangRec.KOREAN,
            "Rec.model_path": str(MODELS / "rec.onnx"),
            # 여러 줄을 한꺼번에 인식하거나 메모리를 미리 잡으면 최대 사용량이 두 배가 된다
            "Rec.rec_batch_num": 1,
            "EngineConfig.onnxruntime.enable_cpu_mem_arena": False,
            "EngineConfig.onnxruntime.intra_op_num_threads": threads,
            "EngineConfig.onnxruntime.inter_op_num_threads": 1,
        })

    def lines(self, image: np.ndarray) -> list[list[Word]]:
        return _group(self._upright(remove_pattern(straighten(image))))

    def _upright(self, image: np.ndarray):
        result = self._engine(image)
        if result.boxes is None:
            return result
        standing = [np.ptp(box[:, 1]) > 1.5 * np.ptp(box[:, 0]) for box in result.boxes]
        if np.mean(standing) > 0.5:
            image = cv2.rotate(image, cv2.ROTATE_90_COUNTERCLOCKWISE)
            result = self._engine(image)
        if _title_on_top(result, image.shape[0]):
            return result
        turned = self._engine(cv2.rotate(image, cv2.ROTATE_180))
        return turned if _confidence(turned) > _confidence(result) else result


def _title_on_top(result, height: int) -> bool:
    if result.boxes is None:
        return False
    return any(TITLE in re.sub(r"\s", "", text) and box[:, 1].mean() < height / 2
               for box, text in zip(result.boxes, result.txts))


def _confidence(result) -> float:
    if result.boxes is None:
        return 0
    return sum(score * len(text) for text, score in zip(result.txts, result.scores))


def _group(result) -> list[list[Word]]:
    if result.boxes is None:
        return []
    boxes = np.array(result.boxes, dtype=float)
    boxes = boxes @ _rotation(-_tilt(boxes)).T
    middles = boxes[:, :, 1].mean(axis=1)
    heights = np.linalg.norm(boxes[:, 3] - boxes[:, 0], axis=1)
    lines: list[tuple[float, list[Word]]] = []
    for i in np.argsort(middles):
        word = Word(result.txts[i], float(result.scores[i]), float(boxes[i, :, 0].min()))
        if lines and middles[i] - lines[-1][0] < heights[i] / 2:
            lines[-1][1].append(word)
        else:
            lines.append((middles[i], [word]))
    return [sorted(words, key=lambda w: w.left) for _, words in lines]


def _tilt(boxes: np.ndarray) -> float:
    """가로로 긴 상자의 윗변이 기운 각도. 짧은 상자는 각도가 크게 흔들려 보지 않는다."""
    edges = boxes[:, 1] - boxes[:, 0]
    long_enough = edges[:, 0] > 2 * np.ptp(boxes[:, :, 1], axis=1)
    if not long_enough.any():
        return 0.0
    return float(np.median(np.arctan2(edges[long_enough, 1], edges[long_enough, 0])))


def _rotation(angle: float) -> np.ndarray:
    return np.array([[math.cos(angle), -math.sin(angle)], [math.sin(angle), math.cos(angle)]])

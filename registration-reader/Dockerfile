# syntax=docker/dockerfile:1.7
# 회원가입 사업자등록증 읽기 (CR-228). 모델을 이미지에 넣어 실행 중에는 외부로 통신하지 않는다
FROM python:3.12-slim
WORKDIR /app
# 빌드 도구에 따라 ADD 가 새로 만드는 폴더에도 644 를 주어 root 가 아니면 열지 못한다. 폴더를 먼저 만든다
RUN mkdir models
ADD --chmod=644 --checksum=sha256:4d97c44a20d30a81aad087d6a396b08f786c4635742afc391f6621f5c6ae78ae \
    https://www.modelscope.cn/models/RapidAI/RapidOCR/resolve/v3.10.0/onnx/PP-OCRv5/det/ch_PP-OCRv5_det_mobile.onnx models/det.onnx
ADD --chmod=644 --checksum=sha256:cd6e2ea50f6943ca7271eb8c56a877a5a90720b7047fe9c41a2e541a25773c9b \
    https://www.modelscope.cn/models/RapidAI/RapidOCR/resolve/v3.10.0/onnx/PP-OCRv5/rec/korean_PP-OCRv5_rec_mobile.onnx models/rec.onnx
COPY requirements.txt .
# requirements.txt 가 딸린 것까지 모두 적은 목록이다. rapidocr 가 요구하는 화면용 opencv 는 서버에 없는 그래픽 라이브러리를 찾아 넣지 않는다
RUN pip install --no-cache-dir --no-deps --root-user-action=ignore -r requirements.txt
COPY image.py ocr.py fields.py server.py ./
USER 65534:65534
ENV PYTHONUNBUFFERED=1 PYTHONDONTWRITEBYTECODE=1
EXPOSE 8000
HEALTHCHECK --interval=60s --timeout=5s --start-period=40s \
    CMD ["python", "-c", "import urllib.request; urllib.request.urlopen('http://127.0.0.1:8000/health', timeout=4)"]
CMD ["python", "server.py"]

ARG BASE_IMAGE=ultralytics/ultralytics:latest-jetson-jetpack6
FROM ${BASE_IMAGE}

WORKDIR /opt/smart-fishtank-ai

COPY requirements.txt .
RUN python3 -m pip install --no-cache-dir -r requirements.txt

COPY app ./app
COPY models ./models

ENV PYTHONUNBUFFERED=1

CMD ["python3", "-m", "app.main"]


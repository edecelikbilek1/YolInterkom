FROM python:3.12-slim
WORKDIR /srv
RUN pip install --no-cache-dir websockets==16.0
COPY relay.py room.py ./
CMD ["python", "relay.py"]

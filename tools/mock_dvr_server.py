#!/usr/bin/env python3
"""
Мок-сервер видеорегистратора UNI-Z для тестирования приложения dvrexport
без выхода к машине — на телефоне (Termux) или на ПК (вместе с Android-эмулятором).

Повторяет минимум реального API (см. docs/CAR-FINDINGS.md):
  POST /getFileList (порт 7788) -> JSON со списком файлов, с пагинацией по index/pageSize
  GET  /file/... и /thumb/...   (порт 8080 по умолчанию) -> отдаёт sample.mp4 / thumb.jpg

Намеренно воспроизведена находка про потолок pageSize: при pageSize > 134 сервер отвечает
500 Internal Server Error, как настоящий регистратор (раздел S находок) — так можно проверить,
что приложение не падает на этой границе, не трогая машину.

Запуск:
    python3 mock_dvr_server.py [--host 0.0.0.0] [--json-port 7788] [--file-port 8080] [--count 250]

В приложении (кнопка "⚙" на главном экране):
  - с телефона, где запущен сам сервер (Termux):      host = 127.0.0.1
  - с ПК + Android-эмулятор (сервер на хосте ПК):      host = 10.0.2.2  (спец.-адрес эмулятора на хост-машину)
  - с другого телефона в той же Wi-Fi сети:            host = реальный IP машины с сервером
  Порт getFileList = 7788 (как на магнитоле), порт файлов = тот, что указали в --file-port (по умолчанию 8080,
  не 80 — чтобы не требовать root/администратора на ПК).
"""
import argparse
import json
import os
import random
import threading
from datetime import datetime, timedelta
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

ASSETS_DIR = os.path.join(os.path.dirname(os.path.abspath(__file__)), "mock_assets")
SAMPLE_VIDEO = os.path.join(ASSETS_DIR, "sample.mp4")
SAMPLE_THUMB = os.path.join(ASSETS_DIR, "thumb.jpg")

# Категории dirType — как в DvrClient.java
DIR_PHOTO, DIR_CYCLE, DIR_EMERGENCY, DIR_DAS, DIR_CAM = 0, 1, 2, 3, 4
PAGE_SIZE_CRASH_AT = 135  # подтверждено в машине: 134 работает, 137 падает — берём середину

FILE_PORT = 8080  # подставляется в URL-ы ответа, см. main()


def make_dataset(dir_type, count):
    """Генерирует правдоподобный список файлов одной категории, подряд по времени назад от сейчас."""
    now = datetime.now()
    files = []
    for i in range(count):
        t = now - timedelta(minutes=2 * i)
        ts = t.strftime("%Y%m%d_%H%M%S")
        counter = 4300 - i
        is_photo = dir_type == DIR_PHOTO
        ext = "jpg" if is_photo else "mp4"
        name = f"NOR_{ts}_M_{counter:05d}.{ext}"
        files.append({
            "date": t.strftime("%Y-%m-%d"),
            "fileName": name,
            "filePath": f"http://{{host}}:{FILE_PORT}/file/{name}",
            "thumbnailPath": f"http://{{host}}:{FILE_PORT}/thumb/{name}.jpg",
            "fileSize": random.randint(2_000_000, 60_000_000),
            "dirType": dir_type,
            "fileType": 2 if is_photo else 0,
            "channel": 5,
            "createTime": int(t.timestamp()),
            "id": str(i),
        })
    return files


# Фиксированные "виртуальные" наборы по категориям — пересоздаются один раз при старте.
DATASETS = {}


class Handler(BaseHTTPRequestHandler):
    server_version = "MockHikDVR/1.0"

    def log_message(self, fmt, *args):
        print("[mock-dvr]", self.address_string(), fmt % args)

    def _send_json(self, code, obj):
        body = json.dumps(obj, ensure_ascii=False).encode("utf-8")
        self.send_response(code)
        self.send_header("Content-Type", "application/json; charset=utf-8")
        self.send_header("Content-Length", str(len(body)))
        self.end_headers()
        self.wfile.write(body)

    def _send_file(self, path, content_type):
        if not os.path.exists(path):
            self.send_response(404)
            self.end_headers()
            return
        data = open(path, "rb").read()
        self.send_response(200)
        self.send_header("Content-Type", content_type)
        self.send_header("Content-Length", str(len(data)))
        self.end_headers()
        self.wfile.write(data)

    def do_POST(self):
        if self.path != "/getFileList":
            self.send_response(404)
            self.end_headers()
            return
        length = int(self.headers.get("Content-Length", "0"))
        raw = self.rfile.read(length)
        try:
            req = json.loads(raw.decode("utf-8"))
        except Exception:
            req = {}

        dir_type = int(req.get("dirType", DIR_CYCLE))
        index = int(req.get("index", 0))
        page_size = int(req.get("pageSize", 30))

        if page_size > PAGE_SIZE_CRASH_AT:
            # Воспроизводим настоящий баг регистратора — раздел S находок.
            body = b"Internal Server Error"
            self.send_response(500)
            self.send_header("Content-Type", "text/plain")
            self.send_header("Content-Length", str(len(body)))
            self.end_headers()
            self.wfile.write(body)
            return

        all_files = DATASETS.get(dir_type, [])
        start = index * page_size
        page = all_files[start:start + page_size]
        host_header = self.headers.get("Host", "127.0.0.1").split(":")[0]
        page_filled = [
            {**f, "filePath": f["filePath"].format(host=host_header),
             "thumbnailPath": f["thumbnailPath"].format(host=host_header)}
            for f in page
        ]

        resp = {
            "message": "",
            "returnFileNum": len(page_filled),
            "totalFileNum": len(page_filled),  # настоящий сервер делает так же — см. раздел S
            "data": [{"date": d, "file": [f for f in page_filled if f["date"] == d]}
                     for d in sorted(set(f["date"] for f in page_filled))] if page_filled else [],
        }
        self._send_json(200, resp)

    def do_GET(self):
        if self.path.startswith("/file/"):
            # Баг (найдено 24.12.2026): раньше тут всегда отдавался sample.mp4, даже на запрос
            # файла с расширением .jpg (категория "Фото") — PhotoViewActivity получал видео-байты
            # под видом фото, BitmapFactory.decodeByteArray возвращал null, и приложение писало
            # "Не удалось открыть фото". Ceyhun это заметил и правильно заподозрил мок-сервер, а
            # не приложение. Теперь смотрим на расширение в пути и отдаём правильный файл.
            if self.path.lower().endswith(".jpg") or self.path.lower().endswith(".jpeg"):
                self._send_file(SAMPLE_THUMB, "image/jpeg")
            else:
                self._send_file(SAMPLE_VIDEO, "video/mp4")
        elif self.path.startswith("/thumb/"):
            self._send_file(SAMPLE_THUMB, "image/jpeg")
        else:
            self.send_response(404)
            self.end_headers()


def main():
    global FILE_PORT
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--host", default="0.0.0.0")
    ap.add_argument("--json-port", type=int, default=7788)
    ap.add_argument("--file-port", type=int, default=8080)
    ap.add_argument("--count", type=int, default=250, help="файлов в категории 'Обычная' (остальные — по 20)")
    args = ap.parse_args()
    FILE_PORT = args.file_port

    DATASETS[DIR_CYCLE] = make_dataset(DIR_CYCLE, args.count)
    DATASETS[DIR_EMERGENCY] = make_dataset(DIR_EMERGENCY, 12)
    DATASETS[DIR_DAS] = make_dataset(DIR_DAS, 8)
    DATASETS[DIR_CAM] = make_dataset(DIR_CAM, 15)
    DATASETS[DIR_PHOTO] = make_dataset(DIR_PHOTO, 20)

    if not os.path.exists(SAMPLE_VIDEO) or not os.path.exists(SAMPLE_THUMB):
        print("ВНИМАНИЕ: нет tools/mock_assets/sample.mp4 или thumb.jpg — скачивание/плеер "
              "в приложении не сработают, но список файлов и пагинация проверяются и так.")

    json_server = ThreadingHTTPServer((args.host, args.json_port), Handler)
    file_server = ThreadingHTTPServer((args.host, args.file_port), Handler)

    t = threading.Thread(target=file_server.serve_forever, daemon=True)
    t.start()

    print(f"[mock-dvr] getFileList: http://{args.host}:{args.json_port}/getFileList")
    print(f"[mock-dvr] файлы/превью: http://{args.host}:{args.file_port}/file/... , /thumb/...")
    print(f"[mock-dvr] категория 'Обычная': {args.count} файлов "
          f"({'больше 134 — проверит пагинацию' if args.count > 134 else 'меньше 134 — одна страница'})")
    print("[mock-dvr] Ctrl+C для остановки")
    try:
        json_server.serve_forever()
    except KeyboardInterrupt:
        pass


if __name__ == "__main__":
    main()

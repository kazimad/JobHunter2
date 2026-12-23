#!/usr/bin/env python3
"""Local form for manual labelling: http://localhost:8777

Reads evals/private/vacancies/*.txt, saves every change to evals/private/labels.json.
Listens on this computer only and sends nothing to the internet.
"""
import json
import os
import re
from datetime import datetime
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from threading import Lock

ROOT = Path(__file__).resolve().parent
PRIVATE = ROOT / "private"
LABELS = PRIVATE / "labels.json"
PORT = 8777
HOSTS = {f"localhost:{PORT}", f"127.0.0.1:{PORT}"}
MAX_BODY = 100_000

lock = Lock()
schema = json.loads((ROOT / "fields.json").read_text(encoding="utf-8"))


def load_vacancies():
    return {p.stem: p.read_text(encoding="utf-8") for p in sorted((PRIVATE / "vacancies").glob("[0-9][0-9].txt"))}


def load_labels():
    return json.loads(LABELS.read_text(encoding="utf-8")) if LABELS.exists() else {}


def squash(text):
    return re.sub(r"\s+", " ", text).strip()


def check(label, text):
    """Return an error message, or '' when the label fits the schema."""
    if not isinstance(label, dict) or not isinstance(label.get("fields"), dict):
        return "bad label"
    known = {f["id"]: f for f in schema["fields"]}
    for field_id, answer in label["fields"].items():
        field = known.get(field_id)
        if not field or not isinstance(answer, dict):
            return f"unknown field {field_id}"
        value = answer.get("value")
        values = value if field["type"] == "multi" else [value]
        if value is not None and (not isinstance(values, list) or any(v not in field["options"] for v in values)):
            return f"bad value in {field_id}"
        if squash(str(answer.get("quote") or "")) not in squash(text):
            return f"the quote in {field_id} is not in the vacancy text"
    if label.get("verdict") not in (None, *schema["verdict"]["options"]):
        return "bad verdict"
    return ""


def save(vacancy_id, label):
    with lock:
        labels = load_labels()
        labels[vacancy_id] = {**label, "updated_at": datetime.now().isoformat(timespec="seconds")}
        temp = LABELS.with_suffix(".tmp")
        temp.write_text(json.dumps(dict(sorted(labels.items())), ensure_ascii=False, indent=2) + "\n", encoding="utf-8")
        os.replace(temp, LABELS)


class Handler(BaseHTTPRequestHandler):
    def reply(self, code, body, content_type="application/json"):
        data = body.encode("utf-8") if isinstance(body, str) else json.dumps(body, ensure_ascii=False).encode("utf-8")
        self.send_response(code)
        self.send_header("Content-Type", f"{content_type}; charset=utf-8")
        self.send_header("Content-Length", str(len(data)))
        self.send_header("Cache-Control", "no-store")
        self.send_header("Content-Security-Policy",
                         "default-src 'none'; script-src 'unsafe-inline'; style-src 'unsafe-inline'; connect-src 'self'")
        self.end_headers()
        self.wfile.write(data)

    def allowed(self):
        """Other web pages must not read or change the labels through the browser."""
        origin = self.headers.get("Origin")
        return self.headers.get("Host") in HOSTS and (origin is None or origin in {f"http://{h}" for h in HOSTS})

    def do_GET(self):
        if not self.allowed():
            self.reply(403, {"error": "forbidden"})
        elif self.path == "/":
            self.reply(200, (ROOT / "label.html").read_text(encoding="utf-8"), "text/html")
        elif self.path == "/data":
            self.reply(200, {"schema": schema, "vacancies": load_vacancies(), "labels": load_labels()})
        else:
            self.reply(404, {"error": "not found"})

    def do_POST(self):
        size = int(self.headers.get("Content-Length") or 0)
        vacancy_id = self.path.rpartition("/")[2]
        text = load_vacancies().get(vacancy_id)
        if not self.allowed() or self.headers.get("Content-Type") != "application/json" or size > MAX_BODY:
            return self.reply(403, {"error": "forbidden"})
        if self.path != f"/labels/{vacancy_id}" or text is None:
            return self.reply(404, {"error": "not found"})
        try:
            label = json.loads(self.rfile.read(size))
        except ValueError:
            return self.reply(400, {"error": "bad JSON"})
        error = check(label, text)
        if error:
            return self.reply(400, {"error": error})
        save(vacancy_id, label)
        self.reply(200, {"ok": True})

    def log_message(self, *args):
        pass


if __name__ == "__main__":
    print(f"Labelling form: http://localhost:{PORT}  (Ctrl+C to stop)", flush=True)
    try:
        ThreadingHTTPServer(("127.0.0.1", PORT), Handler).serve_forever()
    except KeyboardInterrupt:
        pass

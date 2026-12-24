#!/usr/bin/env python3
"""Live Termux HTTP status bridge for Niso / DevCat floating overlay.

Listens on 127.0.0.1:8765:
  POST /status -> {"state": "idle|working|done|error|alert", "project": "...", "message": "..."}
  GET  /status -> returns latest JSON + ISO-8601 timestamp + epoch ms
"""
import json
import os
import sys
import time
from datetime import datetime, timezone
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

HOST = os.environ.get("HK_BRIDGE_HOST", "127.0.0.1")
PORT = int(os.environ.get("HK_BRIDGE_PORT", "8765"))
VALID_STATES = {"idle", "working", "done", "error", "alert"}

STATE = {
    "state": "idle",
    "project": "Niso",
    "message": "Napping and watching builds.",
    "timestamp": datetime.now(timezone.utc).isoformat(),
    "updated_ms": int(time.time() * 1000),
}


class BridgeHandler(BaseHTTPRequestHandler):
    def _send_json(self, code: int, payload: dict):
        body = json.dumps(payload, indent=2).encode("utf-8")
        self.send_response(code)
        self.send_header("Content-Type", "application/json; charset=utf-8")
        self.send_header("Content-Length", str(len(body)))
        self.send_header("Access-Control-Allow-Origin", "*")
        self.send_header("Cache-Control", "no-store")
        self.end_headers()
        self.wfile.write(body)

    def do_OPTIONS(self):
        self.send_response(204)
        self.send_header("Access-Control-Allow-Origin", "*")
        self.send_header("Access-Control-Allow-Methods", "GET, POST, OPTIONS")
        self.send_header("Access-Control-Allow-Headers", "Content-Type")
        self.end_headers()

    def do_GET(self):
        if self.path.rstrip("/") in ("", "/status", "/health"):
            self._send_json(200, STATE)
            return
        self._send_json(404, {"error": "not_found", "path": self.path})

    def do_POST(self):
        if self.path.rstrip("/") != "/status":
            self._send_json(404, {"error": "not_found", "path": self.path})
            return
        try:
            length = int(self.headers.get("Content-Length", "0"))
            raw = self.rfile.read(length) if length > 0 else b"{}"
            data = json.loads(raw.decode("utf-8"))
            if not isinstance(data, dict):
                raise ValueError("JSON body must be an object")
        except Exception as exc:
            self._send_json(400, {"error": "invalid_json", "detail": str(exc)})
            return

        new_state = str(data.get("state", STATE["state"])).strip().lower()
        if new_state not in VALID_STATES:
            self._send_json(
                400,
                {"error": "invalid_state", "allowed": sorted(VALID_STATES)},
            )
            return

        STATE["state"] = new_state
        if "project" in data and data["project"] is not None:
            STATE["project"] = str(data["project"]).strip()[:64] or "Niso"
        if "message" in data and data["message"] is not None:
            STATE["message"] = str(data["message"]).strip()[:240]
        STATE["timestamp"] = datetime.now(timezone.utc).isoformat()
        STATE["updated_ms"] = int(time.time() * 1000)

        self._send_json(200, {"ok": True, **STATE})

    def log_message(self, fmt, *args):
        if os.environ.get("HK_BRIDGE_VERBOSE") == "1":
            sys.stderr.write(f"[hk_bridge] {fmt % args}\n")


def main():
    server = ThreadingHTTPServer((HOST, PORT), BridgeHandler)
    print(f"Niso hk_bridge listening on http://{HOST}:{PORT}/status", flush=True)
    try:
        server.serve_forever()
    except KeyboardInterrupt:
        pass
    finally:
        server.server_close()


if __name__ == "__main__":
    main()

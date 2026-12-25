#!/usr/bin/env python3
"""Live Termux HTTP status bridge + local OpenAI-compatible HK (agy) API server.

Listens on 127.0.0.1:8765:
  GET  /status               -> returns latest Niso status JSON + timestamp (unchanged)
  POST /status               -> updates Niso state (idle|working|done|error|alert) (unchanged)
  GET  /v1/models            -> OpenAI models list containing model id "hk-agy"
  POST /v1/chat/completions  -> runs latest user prompt via `agy -p`, updates Niso status,
                                and returns a standard OpenAI chat.completion JSON (or SSE)
"""
import json
import os
import shutil
import subprocess
import sys
import threading
import time
import uuid
from datetime import datetime, timezone
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

HOST = os.environ.get("HK_BRIDGE_HOST", "127.0.0.1")
PORT = int(os.environ.get("HK_BRIDGE_PORT", "8765"))
MODEL_ID = "hk-agy"
AGY_BIN = os.environ.get("HK_AGY_BIN") or shutil.which("agy") or "/data/data/com.termux/files/usr/bin/agy"
AGY_TIMEOUT = int(os.environ.get("HK_AGY_TIMEOUT", "120"))
AGY_MODEL = os.environ.get("HK_AGY_MODEL", "").strip()
VALID_STATES = {"idle", "working", "done", "error", "alert"}

STATE_LOCK = threading.Lock()
STATE = {
    "state": "idle",
    "project": "Niso",
    "message": "Napping and watching builds.",
    "timestamp": datetime.now(timezone.utc).isoformat(),
    "updated_ms": int(time.time() * 1000),
}


def set_status(state: str, project: str = None, message: str = None) -> dict:
    with STATE_LOCK:
        STATE["state"] = state
        if project is not None:
            STATE["project"] = str(project).strip()[:64] or "Niso"
        if message is not None:
            STATE["message"] = str(message).strip()[:240]
        STATE["timestamp"] = datetime.now(timezone.utc).isoformat()
        STATE["updated_ms"] = int(time.time() * 1000)
        return dict(STATE)


def get_status() -> dict:
    with STATE_LOCK:
        return dict(STATE)


def extract_latest_user_prompt(messages) -> str:
    if not isinstance(messages, list):
        return ""
    for msg in reversed(messages):
        if not isinstance(msg, dict) or msg.get("role") != "user":
            continue
        content = msg.get("content", "")
        if isinstance(content, str):
            text = content.strip()
            if text:
                return text
        elif isinstance(content, list):
            parts = []
            for part in content:
                if isinstance(part, dict) and part.get("type") == "text":
                    parts.append(str(part.get("text", "")))
                elif isinstance(part, str):
                    parts.append(part)
            joined = "\n".join(p.strip() for p in parts if p.strip())
            if joined:
                return joined
    return ""


def run_agy(prompt: str) -> tuple[bool, str]:
    if not prompt:
        return False, "No user message provided."
    cmd = [
        AGY_BIN,
        "-p", prompt,
        "--output-format", "text",
        "--print-timeout", f"{AGY_TIMEOUT}s",
    ]
    if AGY_MODEL:
        cmd.extend(["--model", AGY_MODEL])
    try:
        proc = subprocess.run(
            cmd,
            stdin=subprocess.DEVNULL,
            capture_output=True,
            text=True,
            timeout=AGY_TIMEOUT + 5,
            check=False,
        )
        out = (proc.stdout or "").strip()
        err = (proc.stderr or "").strip()
        if proc.returncode == 0:
            return True, out or err or "(empty response from agy)"
        detail = err or out or f"agy exited with status {proc.returncode}"
        return False, f"HK (agy) returned status {proc.returncode}: {detail[:240]}"
    except subprocess.TimeoutExpired:
        return False, (
            f"HK (agy) is still warming up or timed out after {AGY_TIMEOUT}s "
            f"for: \"{prompt[:80]}\". Bridge is online — retry or increase HK_AGY_TIMEOUT."
        )
    except FileNotFoundError:
        return False, f"agy binary not found at {AGY_BIN}"
    except Exception as exc:
        return False, f"Error invoking agy: {exc}"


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

    def _send_sse_completion(self, completion_id: str, created: int, model: str, text: str):
        chunk = {
            "id": completion_id,
            "object": "chat.completion.chunk",
            "created": created,
            "model": model,
            "choices": [
                {
                    "index": 0,
                    "delta": {"role": "assistant", "content": text},
                    "finish_reason": None,
                }
            ],
        }
        stop_chunk = {
            "id": completion_id,
            "object": "chat.completion.chunk",
            "created": created,
            "model": model,
            "choices": [{"index": 0, "delta": {}, "finish_reason": "stop"}],
        }
        body = (
            f"data: {json.dumps(chunk)}\n\n"
            f"data: {json.dumps(stop_chunk)}\n\n"
            "data: [DONE]\n\n"
        ).encode("utf-8")
        self.send_response(200)
        self.send_header("Content-Type", "text/event-stream; charset=utf-8")
        self.send_header("Content-Length", str(len(body)))
        self.send_header("Access-Control-Allow-Origin", "*")
        self.send_header("Cache-Control", "no-cache")
        self.end_headers()
        self.wfile.write(body)

    def do_OPTIONS(self):
        self.send_response(204)
        self.send_header("Access-Control-Allow-Origin", "*")
        self.send_header("Access-Control-Allow-Methods", "GET, POST, OPTIONS")
        self.send_header("Access-Control-Allow-Headers", "Content-Type, Authorization")
        self.end_headers()

    def do_GET(self):
        path = self.path.split("?", 1)[0].rstrip("/")
        if path in ("", "/status", "/health"):
            self._send_json(200, get_status())
            return
        if path in ("/v1/models", "/models"):
            self._send_json(
                200,
                {
                    "object": "list",
                    "data": [
                        {
                            "id": MODEL_ID,
                            "object": "model",
                            "created": 1700000000,
                            "owned_by": "naimish-hk",
                        }
                    ],
                },
            )
            return
        self._send_json(404, {"error": "not_found", "path": self.path})

    def do_POST(self):
        path = self.path.split("?", 1)[0].rstrip("/")
        try:
            length = int(self.headers.get("Content-Length", "0"))
            raw = self.rfile.read(length) if length > 0 else b"{}"
            data = json.loads(raw.decode("utf-8"))
            if not isinstance(data, dict):
                raise ValueError("JSON body must be an object")
        except Exception as exc:
            self._send_json(400, {"error": "invalid_json", "detail": str(exc)})
            return

        if path == "/status":
            cur = get_status()
            new_state = str(data.get("state", cur["state"])).strip().lower()
            if new_state not in VALID_STATES:
                self._send_json(
                    400,
                    {"error": "invalid_state", "allowed": sorted(VALID_STATES)},
                )
                return
            updated = set_status(
                new_state,
                project=data.get("project") if "project" in data else None,
                message=data.get("message") if "message" in data else None,
            )
            self._send_json(200, {"ok": True, **updated})
            return

        if path in ("/v1/chat/completions", "/chat/completions"):
            prompt = extract_latest_user_prompt(data.get("messages", []))
            if not prompt:
                self._send_json(
                    400,
                    {
                        "error": {
                            "message": "No user message found in `messages`.",
                            "type": "invalid_request_error",
                        }
                    },
                )
                return

            req_model = str(data.get("model") or MODEL_ID)
            stream = bool(data.get("stream", False))
            preview = prompt.replace("\n", " ")[:72]
            set_status("working", project="OpenUltron", message=f"HK thinking: {preview}")

            ok, reply = run_agy(prompt)
            if ok:
                set_status("done", project="OpenUltron", message=reply.replace("\n", " ")[:96])
            else:
                set_status("alert", project="OpenUltron", message=reply.replace("\n", " ")[:96])

            completion_id = f"chatcmpl-{uuid.uuid4().hex[:24]}"
            created = int(time.time())
            if stream:
                self._send_sse_completion(completion_id, created, req_model, reply)
                return

            prompt_tokens = max(1, len(prompt.split()))
            completion_tokens = max(1, len(reply.split()))
            self._send_json(
                200,
                {
                    "id": completion_id,
                    "object": "chat.completion",
                    "created": created,
                    "model": req_model,
                    "choices": [
                        {
                            "index": 0,
                            "message": {"role": "assistant", "content": reply},
                            "finish_reason": "stop",
                        }
                    ],
                    "usage": {
                        "prompt_tokens": prompt_tokens,
                        "completion_tokens": completion_tokens,
                        "total_tokens": prompt_tokens + completion_tokens,
                    },
                },
            )
            return

        self._send_json(404, {"error": "not_found", "path": self.path})

    def log_message(self, fmt, *args):
        if os.environ.get("HK_BRIDGE_VERBOSE") == "1":
            sys.stderr.write(f"[hk_bridge] {fmt % args}\n")


def main():
    server = ThreadingHTTPServer((HOST, PORT), BridgeHandler)
    print(
        f"Niso hk_bridge + OpenAI API listening on http://{HOST}:{PORT} "
        f"(/status, /v1/models, /v1/chat/completions; agy={AGY_BIN})",
        flush=True,
    )
    try:
        server.serve_forever()
    except KeyboardInterrupt:
        pass
    finally:
        server.server_close()


if __name__ == "__main__":
    main()

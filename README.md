# Niso / DevCat (`niso-devpet`)

Native Android floating coding cat companion + smart Termux OpenAI-compatible router built for **Vivo Y35** (`naimish.dev`).

## Architecture
- `bridge/hk_bridge.py` — HTTP status bridge & smart OpenAI-compatible router on `127.0.0.1:8765`:
  - `GET /status` & `POST /status` — Live status feed for Niso / DevCat and Six-Eyes v2.
  - `GET /v1/models` — Exposes model id `"hk-agy"`.
  - `POST /v1/chat/completions` — Routes task triggers (`"hk"`, `"agy"`, `"repo"`, `"git push"`, `"build apk"`, `"fix file"`, `"termux"`) to `agy` in a background thread with an instant reply; proxies all other chat messages straight to Groq (`openai/gpt-oss-20b`, fallback `openai/gpt-oss-120b`).
- `bridge/hk-say` — CLI helper: `hk-say "message" [idle|working|done|error|alert] [project]`.
- `sprites/` — 4 transparent RGBA `512×512` die-cut cartoon cat stickers (`idle`, `working`, `done`, `alert`), all corners verified `alpha == 0`.
- `android/` — Pure Kotlin + Jetpack Compose app (`dev.naimish.niso`) with Foreground Service + `SYSTEM_ALERT_WINDOW` draggable edge-snapping overlay, 2s polling (paused when screen is off), frosted speech bubble, and Pawtrol Focus Mode (`UsageStatsManager`).
- `.github/workflows/build-apk.yml` — Compiles the debug APK on every push to `main` and publishes to GitHub Releases on `v*` tags.

## Start the Smart Router (Termux)
```bash
export GROQ_API_KEY="gsk_..." && python /sdcard/niso-devpet/bridge/hk_bridge.py
```

## Quick Test
```bash
hk-say "WarpDrop build finished!" done WarpDrop
curl -s http://127.0.0.1:8765/status
```

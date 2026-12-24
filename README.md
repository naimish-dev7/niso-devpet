# Niso / DevCat (`niso-devpet`)

Native Android floating coding cat companion + Termux live HTTP status bridge built for **Vivo Y35** (`naimish.dev`).

## Architecture
- `bridge/hk_bridge.py` — Lightweight HTTP JSON bridge on `127.0.0.1:8765` (`GET /status`, `POST /status`).
- `bridge/hk-say` — CLI helper: `hk-say "message" [idle|working|done|error|alert] [project]`.
- `sprites/` — 4 transparent RGBA `512×512` die-cut cartoon cat stickers (`idle`, `working`, `done`, `alert`), all corners verified `alpha == 0`.
- `android/` — Pure Kotlin + Jetpack Compose app (`dev.naimish.niso`) with:
  - Foreground Service + `SYSTEM_ALERT_WINDOW` draggable edge-snapping overlay (`48dp–64dp`).
  - 2s bridge polling (pauses automatically when screen is off).
  - Tap-to-expand frosted-glass speech bubble with active project, message, **Dismiss**, and **Pawtrol Focus Mode** (`UsageStatsManager` distraction alert for YouTube Shorts / Instagram while a build is `working`).
- `.github/workflows/build-apk.yml` — Compiles the debug APK on every push to `main` and uploads `niso-devcat-debug-apk`.

## Quick Start (Termux)
```bash
python3 bridge/hk_bridge.py &
hk-say "WarpDrop build finished!" done WarpDrop
curl -s http://127.0.0.1:8765/status
```

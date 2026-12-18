#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
sudo apt-get update
sudo apt-get install -y ffmpeg python3 python3-venv libegl1 libxkbcommon0 libxcb-cursor0
python3 -m venv .venv
.venv/bin/pip install PySide6
if [[ "${1:-}" == --ai ]]; then .venv/bin/pip install faster-whisper demucs; fi

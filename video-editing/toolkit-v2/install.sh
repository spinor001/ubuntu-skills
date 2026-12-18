#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
sudo apt-get update
sudo apt-get install -y ffmpeg python3 python3-venv libegl1 libxkbcommon0 libxcb-cursor0
python3 -m venv .venv
.venv/bin/python -m pip install 'PySide6-Essentials==6.8.3'
apps="${XDG_DATA_HOME:-$HOME/.local/share}/applications"
mkdir -p "$apps"
cat > "$apps/video-editing-v2.desktop" <<EOF
[Desktop Entry]
Type=Application
Name=修狗剪辑
Exec="$PWD/start.sh"
Icon=applications-multimedia
Categories=AudioVideo;Video;AudioVideoEditing;
Terminal=false
EOF
if [[ "${1:-}" == --ai ]]; then
    .venv/bin/python -m pip install --index-url https://download.pytorch.org/whl/cpu 'torch==2.6.0+cpu'
    .venv/bin/python -m pip install 'numpy<2' 'faster-whisper==1.2.1' 'demucs==4.1.0'
    .venv/bin/python models.py
fi

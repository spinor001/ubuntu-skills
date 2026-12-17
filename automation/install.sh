#!/bin/bash
set -eu
cd "$(dirname "$0")"
gh auth status --hostname github.com >/dev/null 2>&1 || { echo '请先执行 gh auth login'; exit 1; }
install -D -m600 sync-lianpin.py "$HOME/.local/lib/lianpin/sync-lianpin.py"
mkdir -p "$HOME/.config/systemd/user"
install -m644 lianpin-records.{service,timer} "$HOME/.config/systemd/user/"
systemctl --user daemon-reload
systemctl --user enable --now lianpin-records.timer
systemctl --user restart lianpin-records.timer
systemctl --user start lianpin-records.service

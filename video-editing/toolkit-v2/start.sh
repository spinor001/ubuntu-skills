#!/usr/bin/env bash
set -eu
export OMP_NUM_THREADS="${OMP_NUM_THREADS:-4}"
cd "$(dirname "$0")"
export LD_LIBRARY_PATH="$PWD/.venv/lib${LD_LIBRARY_PATH:+:$LD_LIBRARY_PATH}"
exec .venv/bin/python main.py gui "$@"

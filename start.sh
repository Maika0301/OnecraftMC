#!/usr/bin/env bash
set -eu
cd -- "$(dirname -- "$0")"
umask 077
if ! command -v python3 >/dev/null; then
    echo "Python 3.9 以上が必要です。Ubuntu の場合は sudo apt install python3 ca-certificates" >&2
    exit 1
fi
exec python3 -B launch.py "$@"

#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"
python3 tools/update_sources.py "$@"
cp data/channels.json app/src/main/assets/channels.json
printf '\nUpdate completed.\n'

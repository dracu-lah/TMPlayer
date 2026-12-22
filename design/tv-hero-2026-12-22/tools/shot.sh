#!/bin/sh
# shot.sh <url> <out.png> [w h scale]
"$HOME/.cache/ms-playwright/chromium_headless_shell-1255/chrome-headless-shell-linux64/chrome-headless-shell" --no-sandbox --hide-scrollbars --allow-file-access-from-files --default-background-color=00000000 --virtual-time-budget=2500 --force-device-scale-factor="${5:-2}" --window-size="${3:-960},${4:-540}" --screenshot="$2" "$1" >/dev/null 2>&1

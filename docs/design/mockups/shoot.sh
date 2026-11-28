#!/bin/sh
# 시안 스크린샷 재생성: sh shoot.sh (Chrome 필요)
CHROME="${CHROME:-/c/Program Files/Google/Chrome/Application/chrome.exe}"
cd "$(dirname "$0")"
for v in a b c; do for p in orders allocation; do
  [ -f "$v/$p.html" ] || continue
  "$CHROME" --headless=new --disable-gpu --hide-scrollbars --window-size=1440,960 --virtual-time-budget=4000 \
    --screenshot="$(pwd -W 2>/dev/null || pwd)/screenshots/$v-$p.png" "file:///$(pwd -W 2>/dev/null || pwd)/$v/$p.html" 2>/dev/null
done; done
ls -la screenshots

# shot.sh <url> <out.png> <w> <h>
"$LOCALAPPDATA/Google/Chrome/Application/chrome.exe" --headless=new --disable-gpu --hide-scrollbars --allow-file-access-from-files --user-data-dir="$TEMP/cshot$RANDOM" --window-size=$3,$4 --virtual-time-budget=${5:-2500} --screenshot="$(pwd -W)/$2" "$1" >/dev/null 2>&1

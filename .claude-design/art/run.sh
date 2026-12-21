# click tests at two widths and screenshots; batches of two
U="file:///C:/Users/USER/documents/steffqing/the-transporter/.claude-design/lab"; C="$LOCALAPPDATA/Google/Chrome/Application/chrome.exe"
sed 's#<script src="lab3.js"></script>#<script src="lab3.js"></script><script src="../art/t3.js"></script>#' ../lab/round3.html > ../lab/_test.html
T(){ timeout 50 "$C" --headless=new --disable-gpu --allow-file-access-from-files --user-data-dir="$TEMP/ct$1$RANDOM" --window-size=$1,900 --virtual-time-budget=40000 --dump-dom "$U/_test.html" 2>/dev/null | sed "s/.*<pre id=\"res\">//;s/<\/pre>.*//" | grep -E "^(ok|FAIL|ERR)" > t$1.txt; }
T 1320 & T 500 & wait; rm ../lab/_test.html
for f in t1320.txt t500.txt; do echo "$f ok=$(grep -c '^ok' $f)"; grep -E "FAIL|ERR" $f; done
i=0; for h in "$@"; do timeout 50 bash shot.sh "$U/round3.html#$h" "s_$h.png" 1320 1180 3500 & i=$((i+1)); [ $((i%2)) = 0 ] && wait; done; wait

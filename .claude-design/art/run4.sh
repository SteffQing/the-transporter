U="file:///$(cd ../lab; pwd -W)"; C="$LOCALAPPDATA/Google/Chrome/Application/chrome.exe"
for t in go find trips; do sed "s#<script src=\"flow.out.js\"></script>#<script src=\"flow.out.js\"></script><script>TT='$t'</script><script src=\"../art/t4.js\"></script>#" ../lab/flow.html > ../lab/_t$t.html; done
T(){ timeout 45 "$C" --headless=new --disable-gpu --allow-file-access-from-files --user-data-dir="$TEMP/cu$1$2$RANDOM" --window-size=$2,900 --virtual-time-budget=25000 --dump-dom "$U/_t$1.html" 2>/dev/null | sed "s/.*<pre id=\"res\">//;s/<\/pre>.*//" | grep -E "^(ok|FAIL|ERR)" > r_$1$2.txt; }
T go 1320 & T find 1320 & wait; T trips 1320 & T go 500 & wait; T find 500 & T trips 500 & wait; rm ../lab/_t{go,find,trips}.html
for f in r_*.txt; do echo "$f ok=$(grep -c ^ok $f)"; grep -E "FAIL|ERR" $f; done
exit 0

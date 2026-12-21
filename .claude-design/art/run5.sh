U="file:///$(cd ../lab; pwd -W)"; C="$LOCALAPPDATA/Google/Chrome/Application/chrome.exe"; rm -f r5_*.txt
for t in go find; do sed "s#<script src=\"flow2.out.js\"></script>#<script src=\"flow2.out.js\"></script><script>TT='$t'</script><script src=\"../art/t5.js\"></script>#" ../lab/flow2.html > ../lab/_t$t.html; done
T(){ timeout 45 "$C" --headless=new --disable-gpu --allow-file-access-from-files --user-data-dir="$TEMP/cv$1$2$RANDOM" --window-size=$2,900 --virtual-time-budget=25000 --dump-dom "$U/_t$1.html" 2>/dev/null | sed "s/.*<pre id=\"res\">//;s/<\/pre>.*//" | grep -E "^(ok|FAIL|ERR)" > r5_$1$2.txt; }
T go 1320 & T find 1320 & wait; T go 500 & T find 500 & wait; rm ../lab/_t{go,find}.html
for f in r5_*.txt; do echo "$f ok=$(grep -c ^ok $f)"; grep -E "FAIL|ERR" $f; done; exit 0

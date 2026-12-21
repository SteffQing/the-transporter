U="file:///$(cd ../lab; pwd -W)"; C="$LOCALAPPDATA/Google/Chrome/Application/chrome.exe"; rm -f r6_*.txt
for v in a b c; do sed "s#<script src=\"pay.out.js\"></script>#&<script>TT='pay-$v'</script><script src=\"../art/t6.js\"></script>#" ../lab/pay.html > ../lab/_tp$v.html; done
T(){ timeout 40 "$C" --headless=new --disable-gpu --allow-file-access-from-files --user-data-dir="$TEMP/cp$1$2$RANDOM" --window-size=$2,900 --virtual-time-budget=20000 --dump-dom "$U/_tp$1.html" 2>/dev/null | sed 's/.*<pre id="res">//;s/<\/pre>.*//' | grep -E "^(ok|FAIL|ERR)" > r6_$1$2.txt; }
for s in 1320 500; do for v in a b c; do T $v $s & done; wait; done; rm ../lab/_tp?.html
for f in r6_*.txt; do echo "$f ok=$(grep -c ^ok $f)"; grep -E "FAIL|ERR" $f; done; exit 0

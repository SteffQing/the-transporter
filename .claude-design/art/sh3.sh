# sh2.sh hash:out pairs, two at a time
U="file:///$(cd ../lab; pwd -W)/flow2.html"; i=0
for p in "$@"; do timeout 40 bash shot.sh "$U#${p%=*}" "${p#*=}" 1320 1330 3500 & i=$((i+1)); [ $((i%2)) = 0 ] && wait; done; wait

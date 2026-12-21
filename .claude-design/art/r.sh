# r.sh <outdir> <px> <spp> assets...   two parallel halves, 2 threads each
B="/c/Program Files/Blender Foundation/Blender 5.2/blender.exe"; O="$(pwd -W)/$1"; P=$2; S=$3; shift 3; mkdir -p "$O"; a=("$@"); h=$(( (${#a[@]}+1)/2 ))
"$B" --factory-startup -b -t 2 -P kit.py -- "$O" $P $S "${a[@]:0:h}" > l1.log 2>&1 &
[ ${#a[@]} -gt 1 ] && "$B" --factory-startup -b -t 2 -P kit.py -- "$O" $P $S "${a[@]:h}" > l2.log 2>&1 &
wait; grep -hE "^DONE|Error|line [0-9]+" l1.log l2.log

#!/bin/bash
# bogen.sh ziel.png SPALTENxZEILEN bild ... (Namen ohne _001.jpg, im aktuellen Ordner)
z=$1; r=$2; shift 2; d=$(mktemp -d); i=0
for n in "$@"; do f=$n; [ -f $f.jpg ] && f=$f.jpg || f=${n}_001.jpg; ffmpeg -v error -y -i $f -vf "scale=1000:-1,drawtext=text='$n':x=420:y=3:fontsize=20:fontcolor=yellow" $d/$(printf %02d $i).png; i=$((i+1)); done
ffmpeg -v error -y -i $d/%02d.png -vf tile=$r $z; rm -rf $d

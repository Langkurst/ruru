#!/usr/bin/env bash
# Makes the website's goose film from see-through PNG frames: bash site-src/film.sh <folder of 0001.png, 0002.png ...> <name, such as disco-1>
# Writes <name>.mp4 and <name>.webp (the first frame), and the same with -m for phones, into site/img/night. film.js says how they are laid out.
# The files are kept by browsers for a month, so a new version needs a new number.
set -euo pipefail
from=$1; name=$2; out="$(dirname "$0")/../site/img/night"
make() { # width, height of the picture, ending, quality
  local two="[0]format=gbrap,split[c][a];[c]premultiply=inplace=1,format=gbrp,scale=$1:$2:flags=lanczos[c2];[a]alphaextract,format=gray,scale=$1:$2:flags=lanczos,format=gbrp[a2];[c2][a2]vstack"
  ffmpeg -v error -y -framerate 24 -i "$from/%04d.png" -filter_complex "$two,scale=out_color_matrix=bt709:out_range=tv,format=yuv420p" -an -c:v libx264 -preset veryslow -crf "$4" -profile:v high \
    -colorspace bt709 -color_primaries bt709 -color_trc bt709 -color_range tv -movflags +faststart "$out/$name$3.mp4"
  ffmpeg -v error -y -i "$from/0001.png" -filter_complex "$two" -frames:v 1 -c:v libwebp -quality 86 "$out/$name$3.webp"
}
make 920 820 "" 24
make 552 492 -m 25
ls -l "$out/$name"*

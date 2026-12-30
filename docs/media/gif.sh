#!/bin/sh
# Turn a demo recording (demos.sh) into a README GIF: 320 px wide,
# 12 frames a second, one palette made for the clip.
#
#   sh docs/media/gif.sh demos-out/1-files.mp4 docs/files.gif [start] [length]
set -e
in=$1
out=$2
from=${3:-0}
len=${4:-60}
ffmpeg -loglevel error -y -ss "$from" -t "$len" -i "$in" \
  -vf "fps=12,scale=320:-1:flags=lanczos,split[a][b];[a]palettegen=max_colors=160:stats_mode=diff[p];[b][p]paletteuse=dither=bayer:bayer_scale=4:diff_mode=rectangle" \
  "$out"
ls -l "$out"

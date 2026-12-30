#!/bin/sh
# Turn a demo recording (demos.sh) into a README GIF: 320 px wide, 12 frames
# a second, one palette made for the clip. Segments are start-end in
# seconds, comma separated; the waits between them are cut out.
#
#   sh docs/media/gif.sh demos-out/2-agent.mp4 docs/media/agent.gif 2.5-7,11.5-16
set -e
in=$1
out=$2
parts=${3:-0-60}
chain=""
labels=""
n=0
for p in $(echo "$parts" | tr ',' ' '); do
  chain="$chain[0:v]trim=start=${p%-*}:end=${p#*-},setpts=PTS-STARTPTS[s$n];"
  labels="$labels[s$n]"
  n=$((n + 1))
done
ffmpeg -loglevel error -y -i "$in" -filter_complex \
  "${chain}${labels}concat=n=$n:v=1:a=0,fps=12,scale=320:-1:flags=lanczos,split[a][b];[a]palettegen=max_colors=160:stats_mode=diff[p];[b][p]paletteuse=dither=bayer:bayer_scale=4:diff_mode=rectangle" \
  "$out"
ls -l "$out"

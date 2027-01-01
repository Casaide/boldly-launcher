#!/bin/sh
# Turn a demo recording (demos.sh) into a README animation or a website
# video. A .mp4 is the full 1080 px at 30 frames a second; a .webp is full
# colour (no dithering on the moving lines), 720 px wide, 15 frames a second; a .gif output is 320 px, 12 frames, one palette for the clip.
# Segments are start-end in seconds, comma separated; the waits between
# them are cut out.
#
#   sh docs/media/gif.sh demos-out/2-agent.webm docs/media/agent.webp 2.5-7,11.5-16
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
# WIDTH picks the size (pixels across); the thin lines need about 720.
width=${WIDTH:-720}
case "$out" in
  *.mp4)
    # For the website: the phone's full size, smooth, small, no sound.
    ffmpeg -loglevel error -y -i "$in" -filter_complex \
      "${chain}${labels}concat=n=$n:v=1:a=0,fps=30,scale=${WIDTH:-1080}:-2:flags=lanczos" \
      -c:v libx264 -preset slow -crf ${CRF:-24} -pix_fmt yuv420p -movflags +faststart "$out"
    # The poster is the first frame, for the site to show before it plays.
    ffmpeg -loglevel error -y -i "$out" -frames:v 1 -q:v 3 "${out%.mp4}.jpg" ;;
  *.webp)
    ffmpeg -loglevel error -y -i "$in" -filter_complex \
      "${chain}${labels}concat=n=$n:v=1:a=0,fps=15,scale=$width:-1:flags=lanczos" \
      -c:v libwebp_anim -quality ${Q:-70} -compression_level 6 -loop 0 "$out" ;;
  *)
    ffmpeg -loglevel error -y -i "$in" -filter_complex \
      "${chain}${labels}concat=n=$n:v=1:a=0,fps=12,scale=320:-1:flags=lanczos,split[a][b];[a]palettegen=max_colors=160:stats_mode=diff[p];[b][p]paletteuse=dither=bayer:bayer_scale=4:diff_mode=rectangle" \
      "$out" ;;
esac
ls -l "$out"

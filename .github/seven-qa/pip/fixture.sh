#!/usr/bin/env bash
# Call from the workspace containing the app and copied harness.
set -euo pipefail
here="$(cd "$(dirname "$0")"; pwd)"
mkdir -p app/src/debug/assets
cat >"$here/pip-test.srt" <<'SRT'
1
00:00:00,050 --> 00:01:10,000
PIP CAPTION TEST
SRT
ffmpeg -v error -y -f lavfi -i 'color=c=0x283F6A:s=640x360:r=15:d=75' -i "$here/pip-test.srt" \
  -map 0:v -map 1:s -c:v libx264 -pix_fmt yuv420p -c:s mov_text -metadata:s:s:0 language=eng -disposition:s:0 default \
  app/src/debug/assets/nexplay-pip-test.mp4
python "$here/instrument.py"

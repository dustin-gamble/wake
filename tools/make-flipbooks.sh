#!/bin/sh
# Turn the popup's preview clips into the home cards' flipbooks: a short, seamlessly looping run of
# frames tiled into one JPEG sprite sheet, plus a one-line sidecar telling the app how to read it.
#
#   tools/make-flipbooks.sh                 # every clip in assets/previews
#   tools/make-flipbooks.sh zombie-run race # just these
#
# In   app/src/main/assets/previews/<id>.mp4   (recorded by tools/record-previews.sh)
# Out  app/src/main/assets/flipbooks/<id>.jpg  FRAMES tiles of W x H, COLS across
#      app/src/main/assets/flipbooks/<id>.txt  "frames=16 cols=4 w=240 h=150 fps=8"
#
# How a sheet is made:
#   - The clip is cropped to the card's W:H around a per-game horizontal focus (the hero is not
#     always in the middle: Row Runner's runner and Canyon's plane sit left), scaled to W x H and
#     sampled at FPS.
#   - Of every run of FRAMES in the clip, the one with the most motion is kept, less a penalty for
#     how different its end is from its start, so the loop point is a quiet one.
#   - The XFADE frames after the run are cross-faded into its first frames, so the loop has no cut.
#   - JPEG quality is the highest that keeps the sheet under MAXKB.
#
# Memory, which is what sets the defaults: GameFlipbookView decodes every sheet as RGB_565, so one
# costs W*H*2*FRAMES bytes of RAM (240x150x16 = 1.15 MB, ~24 MB for 21 cards) and the same again
# as a GPU texture. Raise W/H/FRAMES only with that in mind - the tablet has 2 GB.
#
# The sheets ship inside the APK: rebuild after running this. Re-run for a game whenever its clip is
# re-recorded (its look changed). A card with no sheet shows its drawn icon instead, so a game can
# be left out safely. Needs ffmpeg and python3 with Pillow and numpy.
set -e
cd "$(dirname "$0")/.."
IN=${IN:-app/src/main/assets/previews}   # make-gauges-flipbook.sh points this at a scratch clip
OUT=app/src/main/assets/flipbooks
FRAMES=${FRAMES:-16}
FPS=${FPS:-8}
W=${W:-240}
H=${H:-150}
COLS=${COLS:-4}
XFADE=${XFADE:-3}
MAXKB=${MAXKB:-72}

# Prove the tools run before trusting anything they print (CLAUDE.md: the Xcode licence gate makes
# /usr/bin shims fail with a plausible-looking empty result).
ffmpeg -nostdin -version >/dev/null 2>&1 || { echo "make-flipbooks: ffmpeg does not run" >&2; exit 1; }
python3 -c 'import PIL, numpy' >/dev/null 2>&1 \
  || { echo "make-flipbooks: needs python3 with Pillow and numpy" >&2; exit 1; }

# Where the action is across the game area, 0 = left edge, 1 = right edge. Read off the clips;
# anything not listed is centred.
focus() {
  case "$1" in
    canyon)      echo 0.30 ;;
    coach)       echo 0.20 ;;
    collector)   echo 0.30 ;;
    night-grid)  echo 0.30 ;;
    race)        echo 0.35 ;;
    row-runner)  echo 0.30 ;;
    head-race)   echo 0.45 ;;
    crew-boat)   echo 0.45 ;;
    skyline)     echo 0.45 ;;
    zombie-run)  echo 0.45 ;;
    *)           echo 0.50 ;;
  esac
}

for ID in "$@"; do
  [ -f "$IN/$ID.mp4" ] || echo "make-flipbooks: no clip for '$ID' - record it with tools/record-previews.sh first" >&2
done
mkdir -p "$OUT"
TMP=$(mktemp -d)
trap 'rm -rf "$TMP"' EXIT

made=0
for CLIP in "$IN"/*.mp4; do
  [ -f "$CLIP" ] || continue
  ID=$(basename "$CLIP" .mp4)
  if [ $# -gt 0 ]; then
    case " $* " in *" $ID "*) ;; *) continue ;; esac
  fi
  F=$(focus "$ID")
  rm -rf "$TMP/f"
  mkdir "$TMP/f"
  # Crop to W:H (whichever side is too long), around the focus, then scale and sample.
  ffmpeg -nostdin -loglevel error -y -i "$CLIP" -an \
    -vf "fps=$FPS,crop=w='min(iw,trunc(ih*$W/$H))':h='min(ih,trunc(iw*$H/$W))':x='(iw-ow)*$F':y='(ih-oh)/2',scale=$W:$H:flags=lanczos" \
    "$TMP/f/%04d.png"
  python3 - "$TMP/f" "$OUT/$ID" "$FRAMES" "$COLS" "$XFADE" "$MAXKB" "$FPS" <<'PY'
import glob, io, os, sys
import numpy as np
from PIL import Image

src, dst = sys.argv[1], sys.argv[2]
n, cols, xf, maxkb, fps = (int(a) for a in sys.argv[3:8])
files = sorted(glob.glob(os.path.join(src, '*.png')))
if len(files) < n:
    sys.exit('%s: only %d frames at this fps, need %d' % (os.path.basename(dst), len(files), n))
xf = max(0, min(xf, len(files) - n))
frames = [np.asarray(Image.open(f).convert('RGB'), dtype=np.float32) for f in files]
# Score on a half-size grey copy: motion is the mean step between frames, the seam is how far the
# frames after the run are from its first ones (what the cross-fade has to hide).
grey = [f[::2, ::2].mean(axis=2) for f in frames]
step = [float(np.abs(grey[i + 1] - grey[i]).mean()) for i in range(len(grey) - 1)]
best = None
for s in range(0, len(frames) - n - xf + 1):
    motion = sum(step[s:s + n - 1]) / (n - 1)
    k = max(1, xf)
    seam = sum(float(np.abs(grey[s + n + j - (0 if xf else 1)] - grey[s + j]).mean())
               for j in range(k)) / k
    score = motion - 0.35 * seam
    if best is None or score > best[0]:
        best = (score, s, motion, seam)
_, s, motion, seam = best
out = []
for i in range(n):
    if i < xf:
        w = (i + 1) / (xf + 1.0)
        f = (1 - w) * frames[s + n + i] + w * frames[s + i]
    else:
        f = frames[s + i]
    out.append(Image.fromarray(np.clip(f + 0.5, 0, 255).astype(np.uint8)))
fw, fh = out[0].size
rows = (n + cols - 1) // cols
sheet = Image.new('RGB', (cols * fw, rows * fh), (10, 14, 20))
for i, im in enumerate(out):
    sheet.paste(im, ((i % cols) * fw, (i // cols) * fh))
data = None
for q in range(88, 47, -3):
    buf = io.BytesIO()
    sheet.save(buf, 'JPEG', quality=q, optimize=True)
    data = buf.getvalue()
    if len(data) <= maxkb * 1024:
        break
with open(dst + '.jpg', 'wb') as fh_:
    fh_.write(data)
with open(dst + '.txt', 'w') as fh_:
    fh_.write('frames=%d cols=%d w=%d h=%d fps=%d\n' % (n, cols, fw, fh, fps))
ram = fw * fh * 2 * n
print('%-14s start %4.1fs  motion %5.2f  seam %5.2f  q%-2d %4d KB  RAM %.2f MB'
      % (os.path.basename(dst), s / float(fps), motion, seam, q, len(data) // 1024, ram / 1048576.0))
PY
  made=$((made + 1))
done
[ "$made" -gt 0 ] || { echo "make-flipbooks: no clips matched in $IN" >&2; exit 1; }
total=0
for J in "$OUT"/*.jpg; do
  total=$((total + $(wc -c < "$J")))
done
echo "$made made; $(ls "$OUT"/*.jpg | wc -l | tr -d ' ') sheets in $OUT, $((total / 1024)) KB in all"

#!/bin/sh
# The GAUGES home card's flipbook: the real gauges screen, filmed under the demo rower and laid out
# as a 2x2 grid that fits a card - SPEED | POWER over RATE | the WATER wheel.
#
#   tools/make-gauges-flipbook.sh
#
# Why GAUGES is not in record-previews.sh: the screen is a 16:9 wall of instruments, and a straight
# centre crop at card size is either one dial or an unreadable strip. So the three dial cards and the
# water panel are cut out of the frame and stacked, which keeps every figure legible at ~300 px.
# GAUGES opens without a popup, so the composed clip stays in a scratch folder: nothing ships but
# app/src/main/assets/flipbooks/gauges.jpg and .txt.
#
# The loop is 19 frames at the cards' common 8 fps = 2.375 s, one stroke at the demo's 25 spm
# (measured 2.40 s), so the needles come round to where they started. Keep 8 fps: the home's one
# flipbook clock runs at the fastest sheet's rate, and a faster sheet would make every other card's
# frames land unevenly.
#
# Crops are for the 1920x1080 emulator AVD (the tablet's size) and the 3.30 GAUGES layout: re-check
# them against a screenshot if that layout changes. Needs the emulator booted with the LOCAL build
# (the demo extras), ffmpeg, and python3 with Pillow and numpy. Rebuild afterwards - the sheet ships
# in the APK. End the session with `adb emu kill`.
set -e
cd "$(dirname "$0")/.."
ADB=${ADB:-$HOME/wake-android-sdk/platform-tools/adb}
P=com.codex.waterrowerdiagnostic.debug
TMP=$(mktemp -d)
trap 'rm -rf "$TMP"' EXIT

$ADB shell am start -S -n $P/com.codex.waterrowerdiagnostic.MainActivity \
  --ez demo true --es game "'GAUGES'" </dev/null >/dev/null 2>&1
sleep 18   # steady rowing; the demo's surge starts at 40 s
$ADB shell screenrecord --time-limit 10 --bit-rate 16000000 /sdcard/gauges.mp4 </dev/null >/dev/null 2>&1
$ADB pull /sdcard/gauges.mp4 "$TMP/raw.mp4" </dev/null >/dev/null 2>&1
$ADB shell am force-stop $P

# Dial cards are 628x358 at y=95 (x = 12, 646, 1280); the water panel is 346x176 at (12,460) and is
# scaled to the dial height, losing only its empty right margin. 14 px gutters, the app's background
# (#0A0E14) round them, and 37 px above and below so a 1.75:1 card shows exactly the grid.
BG=color=0x0A0E14
mkdir "$TMP/in"
ffmpeg -nostdin -loglevel error -y -ss 0.5 -i "$TMP/raw.mp4" -an -filter_complex "\
[0:v]split=4[a][b][c][d];\
[a]crop=628:358:12:95,pad=642:362:0:0:$BG[s];\
[b]crop=628:358:646:95,pad=628:362:0:0:$BG[p];\
[c]crop=628:358:1280:95,pad=642:358:0:0:$BG[r];\
[d]crop=346:176:12:460,scale=704:358:flags=lanczos,crop=628:358:0:0[w];\
[s][p]hstack[top];[r][w]hstack[bot];\
[top][bot]vstack,pad=1270:794:0:37:$BG,format=yuv420p" \
  -c:v libx264 -preset slow -crf 16 "$TMP/in/gauges.mp4"

IN="$TMP/in" FRAMES=19 FPS=8 W=300 H=188 MAXKB=150 tools/make-flipbooks.sh gauges

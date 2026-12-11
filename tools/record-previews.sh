#!/bin/sh
# Record the home popup's preview clips from the emulator's demo rower.
#
#   tools/record-previews.sh                 # every card
#   tools/record-previews.sh zombie-run race # just these
#
# Each clip is the game area only (below the vitals strip), ~6 s, muted, H.264 main profile,
# written to app/src/main/assets/previews/<id>.mp4, where <id> is the home card title lowercased
# with spaces as '-'. The popup falls back to the animated icon when a clip is missing, so a card
# can be left out safely.
#
# Needs the emulator booted (see CLAUDE.md "Self-testing on an emulator") with the LOCAL build
# installed - the public build ignores the demo extras. Rebuild after recording: the clips ship
# inside the APK. End the session with `adb emu kill`.
set -e
cd "$(dirname "$0")/.."
ADB=${ADB:-$HOME/wake-android-sdk/platform-tools/adb}
P=com.codex.waterrowerdiagnostic.debug
OUT=app/src/main/assets/previews
TMP=$(mktemp -d)
mkdir -p "$OUT"

# id | card title | seconds of demo rowing before recording | extra am-start args (optional)
# The story games open at a chosen chapter, or a fresh campaign would film its prologue card;
# COMICS opens a story at a page mid-reveal (chapter = 0-based page), not the shelf.
# 3.35: the cut cards (ROCKET LAUNCH, MEGA PULL, CREW BOAT, REGATTA, NIGHT GRID, HEAD RACE, TUG OF
# WAR) are not on home, so --es game cannot open them; their old clips stay in assets.
CARDS="starship|STARSHIP|14|--ei chapter 0 --ef progress 0.35
dungeon|DUNGEON|14|--ei chapter 0 --ef progress 0.35
comics|COMICS|20|--es comic gannet-reach-1 --ei chapter 6
zone-row|ZONE ROW|28
river|RIVER|30
coach|COACH|30
zombie-run|ZOMBIE RUN|30
row-runner|ROW RUNNER|30
coast-flight|COAST FLIGHT|45
skyline|SKYLINE|30
wave-rider|WAVE RIDER|14
canyon|CANYON|30
race|RACE|30
fire-brigade|FIRE BRIGADE|10|--ei chapter 0 --ef progress 0.3
space|SPACE|30"

echo "$CARDS" | while IFS='|' read -r ID TITLE DELAY EXTRA; do
  if [ $# -gt 0 ]; then
    case " $* " in *" $ID "*) ;; *) continue ;; esac
  fi
  $ADB shell am start -S -n $P/com.codex.waterrowerdiagnostic.MainActivity \
    --ez demo true --es game "'$TITLE'" $EXTRA </dev/null >/dev/null 2>&1
  sleep "$DELAY"
  $ADB shell screenrecord --time-limit 7 --bit-rate 12000000 /sdcard/preview.mp4 </dev/null >/dev/null 2>&1
  $ADB pull /sdcard/preview.mp4 "$TMP/$ID.mp4" </dev/null >/dev/null 2>&1
  # Gauges and Zone Row have no vitals strip above them, so take the screen below the header and
  # connection banner there (the banner can show a LAN address). Every crop stops short of the
  # camera button on the right edge.
  case "$ID" in
    # 3.29: the header grew 13 px (bigger buttons and the clock), so everything moved down.
    gauges|zone-row) CROP="crop=1840:870:12:143" ;;
    *)               CROP="crop=1840:810:12:206" ;;
  esac
  ffmpeg -nostdin -loglevel error -y -ss 0.6 -t 6 -i "$TMP/$ID.mp4" \
    -vf "$CROP,scale=720:-2:flags=lanczos,fps=30,format=yuv420p" \
    -c:v libx264 -preset slow -crf 30 -profile:v main -level 3.1 -an -movflags +faststart \
    "$OUT/$ID.mp4"
  printf '%-14s %7s bytes\n' "$ID" "$(wc -c < "$OUT/$ID.mp4" | tr -d ' ')"
done
$ADB shell am force-stop $P
rm -rf "$TMP"

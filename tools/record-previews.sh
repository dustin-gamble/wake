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

# id | card title | seconds of demo rowing before recording
CARDS="zone-row|ZONE ROW|28
river|RIVER|30
coach|COACH|30
zombie-run|ZOMBIE RUN|30
row-runner|ROW RUNNER|30
coast-flight|COAST FLIGHT|45
skyline|SKYLINE|30
wave-rider|WAVE RIDER|14
rocket-launch|ROCKET LAUNCH|34
canyon|CANYON|30
mega-pull|MEGA PULL|30
race|RACE|30
crew-boat|CREW BOAT|30
regatta|REGATTA|30
daily-row|DAILY ROW|28
night-grid|NIGHT GRID|30
head-race|HEAD RACE|30
tug-of-war|TUG OF WAR|30
collector|COLLECTOR|30"

echo "$CARDS" | while IFS='|' read -r ID TITLE DELAY; do
  if [ $# -gt 0 ]; then
    case " $* " in *" $ID "*) ;; *) continue ;; esac
  fi
  $ADB shell am start -S -n $P/com.codex.waterrowerdiagnostic.MainActivity \
    --ez demo true --es game "'$TITLE'" </dev/null >/dev/null 2>&1
  sleep "$DELAY"
  $ADB shell screenrecord --time-limit 7 --bit-rate 12000000 /sdcard/preview.mp4 </dev/null >/dev/null 2>&1
  $ADB pull /sdcard/preview.mp4 "$TMP/$ID.mp4" </dev/null >/dev/null 2>&1
  # Gauges and Zone Row have no vitals strip above them, so take the screen below the header and
  # connection banner there (the banner can show a LAN address). Every crop stops short of the
  # camera button on the right edge.
  case "$ID" in
    gauges|zone-row) CROP="crop=1840:880:12:130" ;;
    *)               CROP="crop=1840:830:12:192" ;;
  esac
  ffmpeg -nostdin -loglevel error -y -ss 0.6 -t 6 -i "$TMP/$ID.mp4" \
    -vf "$CROP,scale=720:-2:flags=lanczos,fps=30,format=yuv420p" \
    -c:v libx264 -preset slow -crf 30 -profile:v main -level 3.1 -an -movflags +faststart \
    "$OUT/$ID.mp4"
  printf '%-14s %7s bytes\n' "$ID" "$(wc -c < "$OUT/$ID.mp4" | tr -d ' ')"
done
$ADB shell am force-stop $P
rm -rf "$TMP"

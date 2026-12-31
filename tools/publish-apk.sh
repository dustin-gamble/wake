#!/bin/sh
# Build and publish both APKs, and record what was published.
#
#   local  -> server/public/downloads/  with this laptop's URL and screenshot upload enabled
#   public -> docs/downloads/           with neither
#
# The version.json it writes is what the dashboard reads, so the Install button can always say
# which build it is handing out. Run this instead of calling gradle by hand.
set -e
ROOT=$(cd "$(dirname "$0")/.." && pwd)
WORK=$(cd "$ROOT/.." && pwd)
# Your dashboard URL: put it in .laptop-url (gitignored) or pass LAPTOP_URL=... .
# Left empty the local build simply discovers the laptop over UDP like the public one.
LAPTOP_URL=${LAPTOP_URL:-$(cat "$ROOT/.laptop-url" 2>/dev/null || true)}
# The household's rowers, first name = primary (the health-log rower): one comma-separated line in
# .rowers (gitignored). Compiled into the local build only, so the names never reach the repo or
# the public APK.
SEED_ROWERS=${SEED_ROWERS:-$(head -n 1 "$ROOT/.rowers" 2>/dev/null || true)}

export ANDROID_HOME="$WORK/android-sdk"
export ANDROID_SDK_ROOT="$WORK/android-sdk"
# --no-daemon: builds hung twice on 2026-09-15 with the client, a daemon and aapt2 all idle at 0% CPU
# for over ten minutes. A daemon-less build is slower to start but cannot wedge on a stale daemon.
GRADLE="$ROOT/gradlew"
GRADLE_FLAGS="--no-daemon"

BUILD_GRADLE="$ROOT/app/build.gradle"

NAME=$(sed -n "s/.*versionName '\(.*\)'.*/\1/p" "$BUILD_GRADLE")

VERSION_CODE_COUNT=$(grep -Ec \
  '^[[:space:]]*versionCode[[:space:]]+[0-9]+[[:space:]]*$' \
  "$BUILD_GRADLE" || true)

if [ "$VERSION_CODE_COUNT" -ne 1 ]; then
  echo "Expected exactly one numeric versionCode in $BUILD_GRADLE, received '$VERSION_CODE_COUNT'"  >&2
  exit 1
fi

CURRENT_CODE=$(sed -nE \
  's/^[[:space:]]*versionCode[[:space:]]+([0-9]+)[[:space:]]*$/\1/p' \
  "$BUILD_GRADLE")
CODE=$((CURRENT_CODE + 1))

TMP_FILE=$(mktemp "${BUILD_GRADLE}.XXXXXX") || exit 1

if ! awk -v new_code="$CODE" '
  /^[[:space:]]*versionCode[[:space:]]+[0-9]+[[:space:]]*$/ {
    sub(/[0-9]+[[:space:]]*$/, new_code)
  }
  { print }
' "$BUILD_GRADLE" > "$TMP_FILE"; then
  rm -f "$TMP_FILE"
  exit 1
fi

mv "$TMP_FILE" "$BUILD_GRADLE"

cd "$ROOT"
echo "==> local build $NAME ($CODE)"
"$GRADLE" $GRADLE_FLAGS -q assembleDebug -PdiagnosticServerUrl="$LAPTOP_URL" -PscreenshotUpload=true \
  -PseedRowers="$SEED_ROWERS"
cp app/build/outputs/apk/debug/app-debug.apk server/public/downloads/ergatta-row-diagnostic-debug.apk
cp app/build/outputs/apk/debug/app-debug.apk "$WORK/../outputs/ergatta-row-diagnostic-debug.apk" 2>/dev/null || true

echo "==> public build $NAME ($CODE)"
"$GRADLE" $GRADLE_FLAGS -q assembleDebug
# One stable filename, deliberately: the link used to carry the version, so every publish left
# cached pages pointing at a file that had just been deleted. Only the label carries the version now.
mkdir -p docs/downloads/
rm -f docs/downloads/wake-*.apk
cp app/build/outputs/apk/debug/app-debug.apk "docs/downloads/wake-latest-debug.apk"
case "$(uname)" in
  Darwin*)
    SED_CMD="sed -i ''"
    ;;
  *)
    SED_CMD="sed -i"
    ;;
esac

$SED_CMD "s/wake-[0-9][0-9.]*-debug\.apk/wake-latest-debug.apk/g; s/Download APK · [0-9][0-9.]*/Download APK · $NAME/" docs/index.html

BYTES=$(wc -c < server/public/downloads/ergatta-row-diagnostic-debug.apk | tr -d ' ')
cat > server/public/downloads/version.json <<JSON
{
  "versionName": "$NAME-debug",
  "versionCode": $CODE,
  "builtAt": "$(date -u +%Y-%m-%dT%H:%M:%SZ)",
  "bytes": $BYTES
}
JSON

echo "==> published $NAME ($CODE), $BYTES bytes"
grep -o "wake-[A-Za-z0-9.]*-debug.apk" docs/index.html | sort -u

# The tablet takes its updates from the always-on machine named in .pi-host, so nothing is live
# until this has run. WAKE_NO_DEPLOY=1 builds without going live.
if [ -s "$ROOT/.pi-host" ] && [ -z "$WAKE_NO_DEPLOY" ]; then "$ROOT/tools/deploy-pi.sh"; fi

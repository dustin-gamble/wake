#!/bin/bash
# Row a game on the Mac, without an emulator. See tools/scene/README.md.
#   run.sh build NAME [SOURCE_DIR]     compile the games (default: this repo's own sources) into $SCENE_WORK/NAME
#   run.sh go NAME --game CANYON --secs 100 [--out DIR --feed feed.json --trace t.gz --hud 20,40 --pic 20 ...]
#   run.sh compare OLD.gz NEW.gz 'regex of drawing-only fields'
set -euo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"; ROOT="$(cd "$HERE/../../.." && pwd)"
WORK="${SCENE_WORK:-${TMPDIR:-/tmp}/wake-scene}"; mkdir -p "$WORK"
JAR="$ROOT/../android-sdk/platforms/android-35/android.jar"; P=com/codex/waterrowerdiagnostic
case "$1" in
build)
  N="$2"; SRC="${3:-$ROOT/app/src/main/java}"; D="$WORK/$N"; rm -rf "$D"; mkdir -p "$D/src/$P" "$D/classes"
  cp "$SRC/$P"/*.java "$D/src/$P/"
  # The old sources have no page host; the harness mentions it.
  [ -f "$D/src/$P/ScenePage.java" ] || printf 'package com.codex.waterrowerdiagnostic;\nfinal class ScenePage { interface Host { void onSceneReport(String a, String b, String c); } }\n' > "$D/src/$P/ScenePage.java"
  printf 'package com.codex.waterrowerdiagnostic;\nfinal class BuildConfig { static final boolean DEBUG = true, SCREENSHOT_UPLOAD = false; static final String SEED_ROWERS = "", VERSION_NAME = "0", DIAGNOSTIC_SERVER_URL = ""; static final int VERSION_CODE = 0; }\n' > "$D/src/$P/BuildConfig.java"
  perl -pi -e 's/\bSystem\.currentTimeMillis\(\)/replay.VClock.now()/g; s/\bSystem\.nanoTime\(\)/replay.VClock.nanos()/g; s/\bMath\.random\(\)/replay.VClock.random()/g; s/\bnew (java\.util\.)?Random\(\)/replay.VClock.dice()/g' "$D/src/$P"/*.java
  mkdir -p "$D/src/replay"; cp "$HERE/src/VClock.java" "$D/src/replay/"; cp "$HERE/src/Replay.java" "$D/src/$P/"
  cd "$D/src"
  javac -nowarn -g -encoding UTF-8 -d "$D/classes" -cp "$JAR" -sourcepath "$HERE/stubs:$D/src" $P/Replay.java $P/CanyonFlightGame.java $P/CanyonChaseGame.java $P/RiverExplorerGame.java $P/ZombieRunGame.java $P/GhostRaceGame.java $P/HeadRaceGame.java $P/GameView.java 2>&1 | grep -v '^Note' || true
  [ -f "$D/classes/$P/Replay.class" ] || { echo "did not compile"; exit 1; } ;;
go) N="$2"; shift 2; exec java -Djava.awt.headless=true -Xmx3g -XX:+UseSerialGC -cp "$WORK/$N/classes:$JAR" com.codex.waterrowerdiagnostic.Replay "$@" ;;
compare) shift; L="$(ls -td "$WORK"/*/classes | head -1)"; exec java -cp "$L:$JAR" com.codex.waterrowerdiagnostic.Replay compare "$@" ;;
*) sed -n 2,6p "$0"; exit 1 ;;
esac

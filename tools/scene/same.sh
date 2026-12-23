#!/bin/bash
# same.sh GAME OLD_JAVA_DIR [replay options]   Row old sources and the working tree side by side; "RULES UNCHANGED" or what moved.
# OLD_JAVA_DIR: git archive <commit> app/src/main/java | tar -x -C DIR --strip-components=4
set -euo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"; R="$HERE/replay/run.sh"; export SCENE_WORK="${SCENE_WORK:-${TMPDIR:-/tmp}/wake-scene}"; mkdir -p "$SCENE_WORK/same"
G="$1"; OLD="$2"; shift 2; T="$G-$$"; O="$SCENE_WORK/same"
# same/GAME.txt is a regex of the fields that are only drawing: text caches, colours, shaders, sprites, sparks, scratch
# outputs. Anything added there needs a reason. No file: every field counts.
SKIP="(?!)"; [ -f "$HERE/same/$G.txt" ] && SKIP="$(tr -d '\n' < "$HERE/same/$G.txt")"
[ -d "$SCENE_WORK/same-old/classes" ] || "$R" build same-old "$OLD"
[ -n "${SAME_BUILT:-}" ] || "$R" build same-new
"$R" go same-old --game "$G" --out "$O" --trace "$T.old.gz" "$@" > "$O/$T.old.txt" & "$R" go same-new --game "$G" --out "$O" --trace "$T.new.gz" "$@" > "$O/$T.new.txt" & wait
tail -1 "$O/$T.new.txt" | cut -c1-200; "$R" compare "$O/$T.old.gz" "$O/$T.new.gz" "$SKIP" | grep -v '^only in' | sed 's/drawing-only fields.*//'

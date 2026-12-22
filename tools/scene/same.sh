#!/bin/bash
# same.sh GAME OLD_JAVA_DIR [replay options]   Row old sources and the working tree side by side; "RULES UNCHANGED" or what moved.
# OLD_JAVA_DIR: git archive <commit> app/src/main/java | tar -x -C DIR --strip-components=4
set -euo pipefail
HERE="$(cd "$(dirname "$0")" && pwd)"; R="$HERE/replay/run.sh"; export SCENE_WORK="${SCENE_WORK:-${TMPDIR:-/tmp}/wake-scene}"; mkdir -p "$SCENE_WORK/same"
G="$1"; OLD="$2"; shift 2; T="$G-$$"; O="$SCENE_WORK/same"
# Only fields that are drawing: text caches, colours, shaders, sprites, sparks, scratch outputs. Anything new here needs a reason.
CANYON='fx|dust|shake|tok.*|scorePop|streakPop|shown.*|.*Key|.*Text|scoreSub|capColor|tileSets|sceneryW|sceneryH|corridorGen|corridorR|frameNo|bakeBudget|vis(Slot|Tag)|sky(Shader|Height|T)|.*Shader|haze.*|farRidgeLit|.*Col|strata(Dark|Light)|panel(Top|Bottom)|cFloor|cCeil|cFork.*|rock(Lo|Hi|Count)|spec.*|col(L|R|Top|Foot|Sl|Sr|Notch|Seed|Count)|cap(X|Base|W|H|Count)|crackPts|pt(X|Y)|forkM|tauntSeenUntil|tauntShownAt|perf.*|riverGlint|planeShader.*|unseenPosted'
RIVER='(albumLabel|bc|bv|bn|bRows|blade(Water|Tip|TipWater)[XY]|cols[235]|pos[235]|ea|eb|exp(Foot|Line|Title)|fogFilter(Kq|Rgb|s)|fx\..*|glint(A|Col|X)|gradKeys|grads|h[cvxy]|(heron|otter)(Seg.*|Splashed|Start)|hud(Reach|Sky|Stats|TextAt)|lightSide|poly[XY]|q[0123cny]|shake\.d[xy]|skyShader.*|strip.*|sw(Age|Life|Next|Ring|S|Size|Spin|X)|swan(Id|T0)|traffic\[\]\.tag\..*|tree(Bin|Budget|Spr|Season).*|tx.*|fork(Lt|Rt|Route)|cache\..*|seg(Idx|Route|Pend|ExpV|Val|Next).*|unseenPosted|scene.*|page.*|bigMap.*|mapCaption|(album|map|turn|cruise|press)Btn[LTRB]|map(M(in|ax)[XY]|Scale)|perf.*)(\[.*)?'
[ -d "$SCENE_WORK/same-old/classes" ] || "$R" build same-old "$OLD"
[ -n "${SAME_BUILT:-}" ] || "$R" build same-new
"$R" go same-old --game "$G" --out "$O" --trace "$T.old.gz" "$@" > "$O/$T.old.txt" & "$R" go same-new --game "$G" --out "$O" --trace "$T.new.gz" "$@" > "$O/$T.new.txt" & wait
tail -1 "$O/$T.new.txt" | cut -c1-200; "$R" compare "$O/$T.old.gz" "$O/$T.new.gz" "${!G}" | grep -v '^only in' | sed 's/drawing-only fields.*//'

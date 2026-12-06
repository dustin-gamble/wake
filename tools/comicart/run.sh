#!/bin/zsh
# Renders COMICS art to PNG on the Mac (no emulator). See ComicSheet.java for the commands.
#   tools/comicart/run.sh validate app/src/main/assets/comics/*.json
#   tools/comicart/run.sh issue app/src/main/assets/comics/harbour-lights.json /tmp/out
#   tools/comicart/run.sh scenes /tmp/out sea harbour        (just those scenes)
#
# COMICART_WORK=/some/dir: any Comic*.java there is used instead of the app's copy, so a file can
# be worked on privately and only copied into the app once it compiles and looks right. Several
# people can run this at once: each run builds into its own temporary folder.
set -e
ROOT="${0:A:h:h:h}"
SRC="$ROOT/app/src/main/java/com/codex/waterrowerdiagnostic"
OUT="$(mktemp -d "${TMPDIR:-/tmp}/wake-comicart.XXXXXX")"
trap 'rm -rf "$OUT"' EXIT
files=()
# Only the pure-Java comic files: ComicGame and AndroidComicPen import android.
for f in ComicPen MiniJson ComicVocab ComicIssue ComicInk ComicArt ComicLetters ComicScenes ComicProps ComicCast ComicIcons; do
  if [[ -n "$COMICART_WORK" && -f "$COMICART_WORK/$f.java" ]]; then
    files+=("$COMICART_WORK/$f.java")
  else
    files+=("$SRC/$f.java")
  fi
done
javac -nowarn -d "$OUT" "${files[@]}" "$ROOT"/tools/comicart/com/codex/waterrowerdiagnostic/*.java
java -Djava.awt.headless=true -cp "$OUT" com.codex.waterrowerdiagnostic.ComicSheet "$@"

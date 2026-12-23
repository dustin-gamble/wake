# Bench for the games drawn by a 3D page (CANYON, RIVER)

The game's Java keeps its rules, taps, records and panels; `ScenePage.java` puts a WebGL page under the panels
(`app/src/main/assets/<game>/`, on top of `assets/stage/stage.js` and the engine files in `assets/coastflight/`).
Everything here runs on the Mac: no emulator, no gradle.

```sh
export SCENE_WORK=/tmp/wake-scene DEVELOPER_DIR=/Library/Developer/CommandLineTools
R=tools/scene/replay/run.sh

# 1. Row the real Java for 100 s (about 5-10 s): what it sends the page, its panels, every number it holds.
$R build new
$R go new --game CANYON --secs 100 --out /tmp/c --feed feed.json --trace new.gz --hud 20,40,60
#    more: --watts 130  --pref canyon.score=200  --pref 'river.route="LR"'  --tap 30:948,600  --date 2026-07-01
#          --page no | fail:10 (the old flat picture must take over)  --stop 40 --resume 50 (SHUFFLE's look at the gauges)
#          --pic 20,40 (the flat picture)

# 2. Play that recording into the page in headless Chrome.
node tools/scene/play.mjs canyon/canyon.html /tmp/c/feed.json /tmp/sheet.png "20,40,60" --hud /tmp/c
node tools/scene/play.mjs canyon/canyon.html /tmp/c/feed.json /tmp/strip.png "strip:30:2.4:12"
node tools/scene/play.mjs canyon/canyon.html /tmp/c/feed.json /tmp/film.mp4 "30:8"

# 3. Prove the rules did not move: the same row through the old sources and the new.
$R build old /path/to/old/app/src/main/java
$R go old --game CANYON --secs 100 --out /tmp/c --trace old.gz
$R compare /tmp/c/old.gz /tmp/c/new.gz 'regex of drawing-only fields'
```

`same.sh GAME OLD_JAVA_DIR [options]` does step 3 in one go. Each game's drawing-only fields are in `same/GAME.txt`.
GAME is CANYON, DRIVE, RIVER, ZOMBIE, RACE or PACK. `--call setRaceMeters=500` presses a header chip before the start.

- Chance is one stream per calling method, so a rule that uses `Math.random()` must stay in a method of the same name.
- The panels are drawn with Java2D: right for layout, not for the exact typeface.
- `node --expose-internals tools/coast/bench/scan70.js FILE...` checks a page's script for anything newer than Chrome 70.

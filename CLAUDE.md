# CLAUDE.md

This file gives agent-facing context for continuing WAKE, the Ergatta / WaterRower
diagnostic and rowing app.

## Read this first if you are picking up the games work

The instrument side is done and stable. Games are specified in [GAME_IDEAS.md](GAME_IDEAS.md)
and **seventeen games, a Records screen and the browser-based Coast Flight are built**
(3.5.0). All were confirmed working on
the tablet. The user's verdict on the first twelve was that they "suck" - they are
dashboards with a score. The three built in response - **Zombie Run, Row Runner, Boss
Fight** - have something at stake in the next ten seconds and are the template for anything
further. Read the note at the top of GAME_IDEAS.md before designing a new one.

Things that will cost you a day each if you skip them:

1. **You can see the UI now - use the emulator (3.19.4).** A tablet-sized emulator and a simulated
   rower let you launch any game, row it and screenshot it without the user. See "Self-testing on
   an emulator" below. It is not the tablet: check performance and the real link on the machine.
2. **Never hold a displayed value flat while waiting for a fresh reading.** The S4 holds
   stale values instead of decaying them. See "the decay IS the instrument" below - this
   single mistake caused more rework than everything else combined.
3. **Verify your edit actually landed before shipping.** A patch script that asserts out
   mid-way leaves the source unchanged, and the build still succeeds with a bumped version
   number. Grep for your change in the source, then build.
4. **Do not add to the poll loop casually.** Every address costs cycle time for all the
   others, and anything that blocks the serial reader breaks the link.
5. **The tablet's WebView is Chrome 70.** Anything in a WebView - Coast Flight - has to be
   written for a 2018 engine: no optional chaining, no `inset`, no flex `gap`. A modern desktop
   browser hides every one of these and the tablet shows a blank screen with no error. See the
   Coast Flight section.
6. **The tablet's GPU is the bottleneck, not Java (3.29).** Zombie Run measured 21 fps on the
   tablet with a 2 ms render time. Read "The tablet is GPU-bound" before drawing anything big.

The app is named **WAKE** (launcher label and the title on screen). The package id stays
`com.codex.waterrowerdiagnostic` - renaming it would orphan the installed app's saved
settings and USB permission grant, so leave it alone.

## Project

Path:

```text
<repo>
```

User-facing APK output:

```text
<repo>/docs/downloads/ergatta-row-diagnostic-debug.apk
```

This is a local-only Android diagnostic app plus laptop dashboard. Do not deploy it publicly unless the user explicitly asks.

## Coast Flight: our own 3D coast, nothing from the internet (3.29.0)

**3.38 replaced how it is drawn** (see "a real gull, a textured coast" below). The rules, the feed, the bridge and the
saved data here still hold; the shader, bird, cloud and cut-first notes for 3.29 and 3.33 are history.

The rower's verdict on 3.28: "costal flight is not good, we should not use satellite imagery, we
should build up our own 3d world". Up to 3.28 it was a CesiumJS globe over Bing/Google tiles fetched
with an Ion token. **3.29 replaced all of it** with a small WebGL1 world drawn in the page, and
nothing leaves the local network any more - not the library, not tiles, not a token.

- Page: `app/src/main/assets/coastflight/` - `fly.html` (shell, Chrome-70-safe CSS), `gl.js` (a
  tiny WebGL1 renderer: lit, water, sky, effects and surf shaders, fog, camera-relative drawing,
  wave clocks wrapped in JS so they keep precision over a long row), `world.js` (840 km of invented
  coast in 16 regions - Gull Gate Harbour to Last Light Point - with 35 landmarks, generated in
  small slices per km as you fly), `game.js` (hover until 3 strokes, flock, ridge lift, fog, three
  postcards, ghost race, legs, passport, migration, fronts, photo challenges), `fly.js` (the gull,
  chase camera, HUD, labels, adaptive resolution, frame-timing reports).
- **Names are invented.** Regions and landmarks are made up; a few generic nicknames (Keyhole Arch)
  exist at real places, nothing comes from a book, film or game. Keep it that way: the public APK is
  on GitHub Pages.
- Screen: `CoastFlightGame extends GameView`, so it gets the coasted `BoatSpeedModel`, smoothed
  distance, rowing clock and vitals strip like every other game. The WebView is stacked **on top**
  of the GameView by `gameScreen(title, game, controls, overlay)`; the GameView's frame loop is what
  pushes data into the page.
- Data crosses at ~12Hz via `evaluateJavascript` calling `window.wakeFeed({w,r,s,t,m,k,p,d,q,h})`.
  `s` is the **coasted** speed and `t` the rowing clock: the page must never re-derive either. `d`
  is the drive (0..1) that beats the wings; `p` the rower's typical watts for level flight.
- The page talks back through `WakeNative` (`CoastFlightGame.Bridge`): trip persistence, `ready()`,
  `home()`, `report()`. The bridge class is **public and static** on purpose -
  `addJavascriptInterface` reaches it by reflection, which is unreliable on anonymous or private
  classes. The map-mode and token methods are gone.
- **The second visit in one app run was broken twice over until 3.36.3.** MainActivity keeps one
  `CoastFlightGame` (and its WebView and loaded page) for the app's life, so a second visit reuses
  them. (1) `gameScreen` detached the reused WebView from its old screen but not the reused
  GameView, so START threw "The specified child already has a parent" and **closed WAKE**. SPACE,
  also kept for the app's life, crashed the same way. `gameScreen` now detaches the game too.
  (2) Behind the crash: the page calls `ready()` once at boot and is not reloaded, while `onStop`
  and `onStart` clear `pageReady`. So the feed never reopened: the gull glided down on the last
  values while the rower rowed. `pageLoaded` now remembers the boot call, and `onStart` reopens the
  feed from it. Verified on the emulator: the second visit's feed was 15-38 s stale before the fix
  and under 80 ms after it, with its own rowing clock. `onStop`'s `wakeSave` banks the trip on
  every exit, before and after. **Test any game kept between visits by opening it twice.**
- The WebView refuses network loads and cross-origin file access. Page failures still reach the
  laptop as forced `coast-flight` events (engine version at boot, first 12 console errors).
- Saved data: `flight.along` carries over to the same km on the new coast. Leg times are `l<k>`.
  Old real-place passport stamps and postcard stars drop out on the next save; records already set
  keep their highs. `flight.map` and the `cesium-ion-token` pref are dead - the token is **deleted
  from the tablet's prefs at startup**, and the laptop no longer serves `/api/cesium-token` or `/fly`
  (`server/cesium.local.json` may still exist on the laptop; nothing reads it).
- Measured in headless Chrome with tree detail forced to full: 45k-110k triangles a frame (the
  redwoods worst), 14-25 draw calls. Frame rate there means nothing (software GL). **Cut first if
  the tablet stutters:** tree count and detail distance, surf distance (6.5 km), view distance
  (9.3 km) and fog end, rain/speed streaks/lamp beams/waterfall mist, water mesh density, gulls (up
  to 36) and cars, fog-bank billows, the lowest resolution scale (0.42).
- **3.33 (the rower: "more detail... clouds more volumetric... better transparency in fog"),
  measured against a tablet already at its 0.42 resolution floor (page p50 24-32 ms, Mali-T860):**
  - More to look at, all merged into each km's existing mesh (no new draw calls): farmsteads,
    vineyards, boulder knots, cottages, rock shelves, beach huts, palms, beach life (near only),
    and moving sights in the one moving-object draw - ships with wakes, balloons, hang-gliders,
    dolphin pods.
  - Each chunk now has three index sets (near split into 32 bands, mid, far), picked by distance
    (`NEAR_LOD` 1200 m, `MID_LOD` 3000 m). Triangles fell 10-30% everywhere measured (redwoods
    111k -> 92k); draws unchanged at 19-23, 8 inside a cloud. Chunks hidden by fog are skipped.
  - Clouds look volumetric by shading, not overdraw: each cloud vertex carries its height through
    the cloud in alpha (191-254); the lit shader whitens tops, greys bellies, lets thin edges take
    the sky and adds a silver lining. The fog deck's crest is mottled.
  - Fog is in the shaders: exponential, only along the part of the sight line under the deck
    (`deckAt(x,z)`), brighter above the camera than below, three drifting noise phases. Near
    shapes show as silhouettes instead of the old flat whiteout. `state.fog` / `fogTopAt` (game
    rules) are untouched; `fly.js` keeps a visual copy (`fogView`), so "IN THE FOG" and the drawn
    deck can disagree by ~20 m where it swells.
  - **Cut first, in order:** mist streaks in fog, ship wakes and dolphin splashes, the moving
    sights, beach life, the fog-patch noise (`fogAmt`), `buildCountry` features, `NEAR_LOD`/`MID_LOD`
    1200/3000 -> 900/2000, the cloud shading path. Watch for: heavier lit shader per vertex, four
    buffer uploads per chunk (Mali upload stalls), chunk build ~35% more script time.
- **White things in this world need leaned normals.** Lit honestly, the marine-layer deck was a grey
  slab and its billows were slate-bellied icosahedra that read as boulders on snow. Both now tip
  their normals up and toward the sun (`puff(..., lean)` / `FOG_LEAN`). Fog, surf and snow are the
  brightest things on a coast; do the same for anything new that should read that way.
- The headless harness is in the repo since 3.38: `tools/coast/bench/`. Run `scan70.js` on every change.

### 3.38: a real gull, a textured coast, and a picture in two layers

The rower: "make the flying soaring one really awesome too. Try to make the bird look real. Add more
detail to the scenery." Rules (`game.js`) and everything they read (`heightAt`, `fogTopAt`, `shoreX`,
`pathX`, `sunAt`, the landmarks, every cloud, boat and gull position) are unchanged, checked over
72,036 values. All art is generated: `tools/coast/` (`paint_bird.py`, `gen_ground.py`, `gen_props.py`,
`bake_sky.py`) writes the `tex*.js` files; re-running them gives the same bytes. No downloaded pictures.

- **`bird.js`**: one mesh (4,216 triangles near, 904 far) of separately built feathers, bent on the GPU by
  24 stations along the wing. `Bird.pose({phase, beat, amp, bank, roll, hover, look...})` then `Bird.draw`.
  Wing phase 0 is the top of the beat. **`stepWings` restarts the beat at each catch, so the pull IS the
  downstroke**, and the wings hold a glide through the recovery. The flock, the leader, the ghost and the
  nearest five circling gulls are the same model with different looks (one brown first-year bird).
- **`picture.js`**: the world is drawn into its own buffer at `quality.scale`, stretched with edge smoothing onto
  a sharper canvas, and the near birds are drawn on top at full sharpness. The bird is what the rower
  looks at, so it never pays for the scenery's resolution.
- **Quality now measures instead of guessing.** The old rule dropped resolution whenever frames were slow and
  sat at its 0.42 floor on the tablet for good, though the tablet's frame time did not change with it.
  `adaptQuality` tries a level for 2.5 s, compares with the level before and after, and keeps a change
  only if it paid. Seven levels, remembered in `localStorage` (`cf.level`). It sends `quality` events
  (at most 14 a visit) and `perf` lines carry `level=`. **Read these from the tablet first.**
- **Side view:** every 70 s the camera swings out beside the bird for 13 s, never during a photo, postcard or fog.
- **`land.js`** (ground, cliffs, trees, towns): smooth ground with two tiling maps, a rock per region, ravines and
  strata, painted tree cards, streets, fields. Kilometres past 2 km are drawn three to a group.
- **`skysea.js`** (sea, surf, clouds, fog, sky): one opaque sea with real depth per kilometre, so **nothing
  below -3 m is drawn under it**; cloud cards from a baked volume render; cloud shadow over land and sea
  (`light.shade`, `R3.tex.cloudShade`).
- **Costs, Mac harness:** 28-45 draws (was 19-25), 42k-119k triangles (redwoods worst), +20% build time a
  kilometre, about 12 MB of textures. **Unmeasured on the Mali.** Cut first, sky and sea: `planFront` 15 -> 8,
  `planScraps`, `planShreds` 12 -> 6, `SURF_FAR` 3200 -> 2300, `DECK_FAR` 6100 -> 5000, the mist veils. Land:
  tree distance `D` in `landWild`, `NEAR_LOD`/`MID_LOD` 1200/3000 -> 900/2000, forest density `rho` in
  `landWood`, boulders and driftwood in `landScree`, hedges and vines. If the clouds are re-baked with
  changes, measure the crop table `CELL` in `skysea.js` again.
- **Test bench: `tools/coast/bench/`** (headless Chrome, virtual time, 25 spm; closes its browser itself):
  `tour.mjs PAGE OUT.png "km:agl,..."` contact sheet and cost per stop, `strip.mjs` one stroke, `view.mjs` bird
  portraits, `card.mjs` a clean loop for the home card, `same.mjs OLD NEW` proves the rules did not move,
  `scan70.js` (run with `node --expose-internals`). **`holes.mjs FROM TO STEP`** clears to magenta and looks for
  it: it found a wedge of missing sea, because `ahead()` in `skysea.js` skipped kilometres behind the camera
  by position. Anything that culls must use where the camera looks (`cam.forward`), or the side view
  leaves gaps.
- **The low reefs off the beach are real ground** (`heightAt`), so they keep their shape; `landVerts` paints
  them as wet rock. As sand they read as a rendering fault.
- **Rising air is spirals of warm motes standing on the cliffs (3.38.1).** It was twelve tall threads keeping pace with
  the bird: fine on the old flat sky, wires on the new one. Old effects need a second look whenever what
  is behind them changes.
- **The card's flipbook is not cut from the preview clip** (there the bird is a speck under the display):
  `card.mjs`, crop to the bird, then `IN=<folder> FRAMES=19 MAXKB=110 tools/make-flipbooks.sh coast-flight`.
- **A uniform shared by a vertex and a fragment shader must have the same precision in both**, or the program does
  not link. The fog code declares `uSun` highp in the vertex shader; a fragment shader needs its own name.

### 3.39: CANYON (FLY) and RIVER get the same treatment

The rower, on COAST FLIGHT: "looks awesome.. can you do that to a couple of the other games". Both are real 3D now,
rules unchanged. All art is generated (`tools/scene/canyon/`, `tools/scene/river/`).

- **How they are built.** The game's Java still steps the rules, takes the taps and draws the panels. `ScenePage` (one per
  game, opened in `onStart`/`onResume`, closed in `onStop`) stacks a WebGL page over the GameView and a clear Java view
  for the panels over that; neither takes touches. Java sends state ~20 times a second plus ordered events
  (`page.event`); the page smooths with `Follow`. Pages: `assets/canyon/`, `assets/river/`, on `assets/stage/stage.js` and
  COAST FLIGHT's `gl.js` and `picture.js`. The page is destroyed about 3 s after leaving.
- **The old flat drawing is still there and is the fallback**: page not ready, script error, lost GPU context or a
  WebView that will not start. Force it with `WakeNative.fail('test')` in DevTools. Change a panel and check both.
- **Forced `scene` events** (`scene` canyon or river; `stage` engine, ready, quality, perf, gave-up). **Neither has run on the
  tablet. Read `perf` first** (p50, level, draws, tris): over ~33 ms at the lowest level, use the lists below.
- **`tools/scene/` rows the real Java on the Mac in seconds** and plays the recording into the page: README there.
  `tools/scene/same.sh CANYON|RIVER OLD_JAVA_DIR --secs 300 --watts 140 ...` rows old and new sources and
  compares every field. Run it on any change to either game. Its first version only put the finger down;
  RIVER acts on the lift, so its taps were never tested until that was fixed.
- **RIVER's arrival card had never opened, in any version.** `arriveAtDestination` set `expArrived`, then `newExpedition`
  cleared it on the same frame, so CRUISE HOME / PRESS ON could not be chosen. Fixed: the one rule change here.
- CANYON's boost button is bigger (262 x 66). Missed rings are drawn for the first time (broken and red).
- **SHUFFLE asks the game where its overlays may go** (`GameView.shuffleSpots()`): the wildcard card sat on CANYON's
  hearts and the boss bar on its score. A game with panels along the top should answer.
- **Home cards are cut from the bench, not the preview clip**, whose panels fill a card that small: `play.mjs ... raw.mp4 "41:8"`,
  crop to about 8:5, then `IN=<folder> FRAMES=19 MAXKB=110 tools/make-flipbooks.sh river canyon`.
- Costs, Mac bench: CANYON up to 45 draws, 90k triangles (no room left at the second fork); RIVER up to 50 draws at a fork
  by night, 48k triangles. `play.mjs` prints RIVER's draws doubled.
- **Cut first, CANYON:** the 80,000 in `thrift` (`canyon.js`), `VEG_NEAR` 420 -> 250, `VEG_FAR` 1100 -> 700, `NEAR_LOD` 270 -> 190, ripple
  light under roofs (`uCau`), `PN` 260 -> 140, `VEG_N` 540 -> 350, `AHEAD` 8 -> 6, `STARS`, `AIR`, geese and lamps.
- **Cut first, RIVER:** mirror 512 -> 384 (`water.js`), `drawPlants` 660 -> 450, `Bank.BLOCKS` 1100 -> 800, `far` in `places.js`
  580 -> 400, white water range 390 -> 250, `NP` 230 -> 120, `planClouds`, weir mist and spray, fork lanterns.
- Known weak spots: RIVER by night is dark, kayaks are tiny past 40 m, and tree edges step at level 1.

### 3.40: CANYON DRIVE, and buffers that check themselves

"make more of the games awesome": DRIVE, ZOMBIE RUN and RACE, shipped one at a time, built like 3.39's pair.

- **DRIVE** (`CanyonChaseGame`, `assets/drive/`, art from `tools/scene/drive/`): the canyon from the ground, a teal buggy, its pink
  rival, and the hunter as a truck in a live mirror. Rules unchanged. Bench worst: 36 draws, 53k triangles at level 3.
  Cut first: `VEG_N` 420 -> 280, `VEG_FAR` 560 -> 400, the 50,000 in `render` -> 42,000, `LOD_1`/`LOD_2` 100/300 -> 70/220, the
  truck mesh in `mirrorDraw`, `PN` 260 -> 140, `AIR` 40 -> 20, `AHEAD` 8 -> 6, `THINGS_FAR` 460 -> 320.
- **A buffer resize can fail without a word.** Once on the emulator, 4 s after DRIVE opened, `renderbufferStorage` failed when the page
  tried another resolution: no depth, so the sky (drawn last) covered the canyon. 150 forced resizes did not repeat it.
  `Picture.target(w, h, old, noStencil)` now makes fresh objects, checks `getError`, retries and reports `picture ... trying again`.
  **Use it for every buffer a page draws into.** COAST FLIGHT, CANYON, DRIVE and RIVER's mirror do. Tested by breaking a resize on purpose
  (override `gl.renderbufferStorage` once over DevTools, then `wakeDebug.quality(0.55)`).
- **The bench rows ZOMBIE, RACE, PACK and DRIVE too**, and controls `new Random()` as well as `Math.random()`: before that ZOMBIE RUN
  differed from itself. Drawing-only fields are in `tools/scene/same/GAME.txt`. `--call setRaceMeters=500` presses a chip.
- A steady demo row (110-165 W) is caught early in DRIVE (140-270 m), as it was before: the speed swing inside a stroke steers into walls.
- **3.40.1:** the water's edge is computed per ground row and fades out, not stepped by ground columns; the SLOT sign clears the mirror;
  the rival is drawn beside you, never through you. The water is now blended over the ground: if fords stutter on the tablet, `WET_MAX`
  4 -> 2 in `look.js`.
- **Never chain a publish behind a check you have not looked at**, and wait for the page's `ready` event rather than a fixed sleep: on a
  busy Mac (load 74) DRIVE took 5-10 s to load and the pictures showed only the splash.
- **To ship one game while others are half-built:** copy the repo, put the unfinished files back to HEAD there, build, test and publish
  from the copy, then bring back the two APKs, `docs/index.html` and last `version.json`.

### 3.41: ZOMBIE RUN and RACE's DUEL in 3D, and no more black blink

Built like 3.39's pair; the old flat pictures stay as the fallback. Checked on the emulator, not yet on the tablet.

- **The black blink: never resize a canvas after drawing in the same frame.** Resizing wipes it. All 3D pages changed quality at the end
  of the frame, so each change put one black frame on the glass (RIVER 19 of 19 changes, COAST FLIGHT 16 of 17, SPACE 4 of 17; now 0).
  `sizeCanvas()` only marks it due; `fitCanvas()` does it just before the draw. Found in a preview clip. **To test it, change quality inside
  the page's own frame**: a forced change from a timer lands between frames and shows nothing, even on the broken build.
- **A page that builds in slices must not swap half of itself.** RACE's ground emptied its draw list, then refilled it over several frames
  while the old mesh was still on show (`frame-error ... '12' of undefined`). Build the list locally and put it in place with the new mesh.
  `tools/scene/race/rough.mjs` finds this: several recordings as one visit, 100-400 ms frames, one slice a frame. Works on any page.
- **ZOMBIE RUN** (`assets/zombie/`, art `tools/scene/zombie/`): a wet street at night seen from ahead of the runner, the horde at its true gap.
  Emulator: 32 draws, 43k triangles at level 3. The one rule edit: a survivor cries for help by metres (1.3-32), not by where they were on the
  screen. So `same.sh` needs a baseline with that edit; against plain 3.39 sources it reports a difference.
  Cut first: the two big backlights, mist puffs `9*lodBias`, the four road `sheen` pieces, `FAR` 175 -> 130, crowd `count` 24 -> 16,
  `P_MAX` 170 -> 90, street furniture.
- **RACE, DUEL** (`assets/race/`, art `tools/scene/race/`): a summer-evening regatta. Lane keys are at the bottom
  left and the head start under the standings, so **old and new tap positions differ**: `same.sh` with one `--tap` list compares different
  lanes. Bench worst: 40 draws (ghost races), 54k triangles.
  Cut first: mirror 512 -> 384 and its `generateMipmap` (`water.js`), `drawPlants` 720 -> 450 (mirror 300 -> 170), `banks` 800 -> 500, rival detail
  34 -> 18 (`fleet.js`), `NQ` 44 -> 24, `NL` 64 -> 32, `NA` 700 -> 400, `NC` 150 -> 75, `cameras()` in `race.js`.

### 3.42: RACE's PACK in 3D, and races that always end

- **PACK** (`HeadRaceGame`, `assets/race/courses.js` and `pack.js`, on DUEL's boats, people and water): four winding courses - a misty autumn
  river, a snowy city at dusk, gold woods with a low arch, open water with pines. Same rules, proven by rowing old and new. The course and event
  plates are up only before the start (while someone is rowing a restart begins at once) and on the finish card.
- **A race that never ended (the sum behind it dates from the first commit).** A crew's distance is a sum that could stop at 499.99999999999994 of 500 m; never counted as home,
  she stayed parked on the line and held anyone behind her 6 m short for good. 7 of 40 demo pairs of races hit it. `Rival.distanceAt` now
  returns the full distance once her time is up: 0 of 40. **Compare a computed distance with the finish by time, or with a tolerance.**
- **To test a course on the emulator:** start without `--ez demo true`, tap the plate (200,365), then `am start` again without `-S` and with
  `--ez demo true`. Header chips move when a session starts: find them with `uiautomator dump`.
- `play.mjs` cannot go backwards: with a time stamp before the page is ready the next one fails (`toFixed` of undefined). Space stamps over 25 s apart.
- Bench worst: CITY 34 draws, 59k triangles; the others 35-36 draws, 42k. Emulator p50 33 ms, 50 ms in the city with the Mac busy. Not on the tablet yet.
  Cut first: city `far` 530 -> 400, city `glass` 0.5 -> 0.35, `mist()` puffs 11 -> 6, signs in the mirror, wash lengths 6 -> 4, windows in
  `Town.house`, trees per block, `NF` 70 -> 30.
- Known weak spots: once you lead everyone there is only river ahead, and crews beyond 50 m lean on their name tags.

### 3.42.1: COAST FLIGHT is too slow on the tablet, and a self-test to find out why

First real numbers for the 3D games (2026-12-29, Mali-T860, page p50): CANYON 16 ms, SPACE 16, DRIVE 18 and ZOMBIE RUN 21 (both under 25 s of
rowing), **COAST FLIGHT 40-56 ms** from km 133 to 153 at level 2 (44 draws, 95-116k triangles, script 5 ms). RACE and RIVER not rowed yet.
- It was slow there before 3.38 as well (3.34: 48 ms at km 133), though 24-32 ms on other stretches. **Compare the same kilometres.**
- `adaptQuality` tried 3>2, 2>1 and 2>3: none changed the frame time much, so it is neither the resolution nor the detail distance alone.
  Untested suspect: it is the only one of these with a big live panel layer (`.overlay`) in the page.
- **`coastflight/probe.js`**: once per `PROBE_ID`, when the gull has hovered 6 s with nobody rowing, it leaves out one part at a time (land, props,
  sea, surf, fog deck, clouds, sky, birds, moving things, the panels) for a second each and sends one forced `probe` report. ~25 s; a stroke ends it.
  `level0`/`level3` change the resolution, `blank` draws nothing, `all` and `all2` should agree or the run is void. **Take it out once it has answered.**
- `tools/coast/bench/parts.mjs DIR "134,140"` counts draws and triangles by shader on the Mac.

### A covered GameView must not ask for redraws (3.38)

COAST FLIGHT and SPACE put a WebView over a GameView whose frame loop feeds the page. That loop called
`postInvalidateOnAnimation()` 60 times a second, and **every redraw of the hidden view makes Android composite the
whole page again**, new frame or not. `GameView.coveredByPage()` (true once the page is ready) now steps the
physics, clocks and `render(null, dt)` from a Choreographer callback with no redraw. In such a game `render`
must not touch the canvas, and anything that wants a frame calls `nextFrame()`, never `postInvalidate...`.
`GaugeStripView.setClock` likewise redraws only when its figure changes. On the emulator, same page:
SPACE 26 -> 40 redraws a second, COAST FLIGHT 10 -> 16 (one run each, on a busy Mac: a direction, not a size).
**Redraw counts cannot compare builds from before and after this change**: the old ones include composites with no
new page frame. Compare the page's own `perf` p50 instead.

### STARSHIP chapter 6 redrawn (3.38)

Looks only (gameplay replayed old against new, 3,253 values equal). Emulator: 100-135 draws (204 worst), fill 1.6-2.3
screens, 2.6 worst, 4.7 for under a second in the jump, 12.4 MB of bitmaps. Cut first: distant gun flashes,
second muzzle glow, flagship belly lights 6 -> 3, fighter trails 10 -> 5, ring arcs 4 -> 2, reactor light
overlay, hull holes 18 -> 8, full-charge glow.

### The tablet's WebView is Chrome 70 - write for a 2018 engine

Measured: the tablet reports `Mozilla/5.0 (Linux; Android 9; Ergatta Rower) ...
Chrome/70.0.3538.110`. Syntax Chrome 70 lacks - optional chaining `?.` and `??` (Chrome 80) - makes
the whole script fail to parse, and the tablet shows a blank screen with no error. Syntax cannot be
shimmed. **The same trap applies to CSS:** no `inset` shorthand (87), no `gap` on a flex container
(84), no unprefixed `backdrop-filter` (76). A desktop browser and the emulator's WebView hide all of
it. (This is also why the old CesiumJS had to be pinned to 1.95 - history now, but the lesson holds.)

## The dashboard runs on the home server, not the laptop (2026-12-29)

The laptop copy had been down for three days without anyone noticing, so the install link was dead and nothing was saved. It now runs on the
rower's always-on Raspberry Pi as the systemd service `wake` (port 8787, discovery on 8788), in `~/wake`. The `home-pi` skill covers the machine.

- **`tools/deploy-pi.sh`** sends the server code, comics and the APK on offer; `--status` shows what is running. `publish-apk.sh` runs it at the end,
  so publishing is still deploying (`WAKE_NO_DEPLOY=1` builds without going live). `.pi-host` (gitignored: `user@host keyfile`) names the machine.
- **The Pi holds the only live copy of the rows, backups and screenshots** (`~/wake/server/data`). The deploy never touches them. The laptop's `server/data`
  is a snapshot from the day of the move: never copy it over the Pi's.
- **Moving the tablet to another address without touching it:** old server up with `WAKE_DISCOVERY=off`, new one answering discovery, then publish: the
  tablet updates from the old one, reopens itself and finds the new one.
- **One dashboard at a time.** Both answer the tablet's broadcast, and the rows would split. `WAKE_DISCOVERY=off` runs a second copy the tablet cannot find.
- **The tablet looks for its dashboard only when WAKE opens** (`onCreate`), then keeps that address. After a move, close and reopen WAKE.
- The raw capture is cut by day and kept 14 days (`WAKE_EVENTS_KEEP_DAYS`, set only on the Pi). **`events-notable.jsonl` keeps everything that is not `rowing-status` or
  `raw-bytes` for good**: read that first. `perf-report.py` and `analyze-capture.py` fetch from the Pi by themselves when `.pi-host` exists. Captures from before the
  move are still on the Storage card.
- A new gist token can only be pasted from the server's own address: `ssh -L 8787:localhost:8787 <pi>` and open `http://localhost:8787`.
- Getting to WAKE on the tablet: restart the screen, and on Ergatta's "Select a profile" screen tap the empty top-left corner quickly 7-10 times.

## Keeping secrets out of GitHub

1. **Nothing secret lives in the repo.** Local-only config is gitignored (`.laptop-url`, the old
   `server/cesium.local.json`).
2. **A pre-commit hook refuses to commit one.** `tools/scan-secrets.py` reads the *staged blobs*
   (what actually gets pushed, unlike a working-tree grep) and blocks JWTs, private keys, cloud
   keys, LAN addresses and home paths. Enable it in a fresh clone with:

   ```sh
   git config core.hooksPath tools/git-hooks
   ```

   **Test any change to that scanner against a real-shaped token.** The first version required 20
   characters in a JWT header segment; a real header is 17, so it passed a token straight through
   and only a live commit test caught it.
3. **GitHub secret scanning and push protection are enabled** on the repository. Generic
   (non-provider) pattern scanning needs Advanced Security, so layer 2 is the one doing the work.

## Row data for the rower's AI agent: a secret gist (2026-12-05)

The rower asked for "a link for my agent to collect data", for a **cloud** agent. They chose a secret
GitHub gist under their account, knowing anyone holding the link can read it. **This is the one
deliberate exception to "keep network traffic local"** - do not widen it (no tablet ids, addresses,
app settings or raw captures) without asking.

- `server/agent-share.js` turns the session log from the newest tablet backup
  (`data/backups/<profile>-latest.json`) plus any unmatched `data/history` rows into
  `sessions.json` (every row and its 30 s watts/split series, a summary, field docs),
  `sessions.csv` and `README.md`, and PATCHes them into the gist with `gh api` (keyring login).
- `server.js` calls `agentShare.schedule()` after `/api/backup` and `/api/history` POSTs and at
  startup, debounced 8 s; it pushes only when the content hash changes. Demo-rower rows (`sim`) never
  go. Stroke counts above 45 spm are blanked (the pre-3.25 lifetime-counter bug).
- Config is `server/agent-share.local.json` (gitignored). Without it everything is inert.
  `node server/agent-share.js` prints status; `--print` shows the README without sending;
  `--push` forces a push; `--off` stops pushing (the gist stays until deleted on GitHub).
- The dashboard's **Agent link** panel shows the raw `sessions.json` URL with a Copy button, and
  `GET /api/agent/sessions.json|.csv|README.md` serves the same files locally.
- **Until 2026-12-29 (it is on the Pi now) the dashboard started at login** from a macOS Login Item that opens `tools/start-dashboard.command`
  in Terminal (restart loop; exits at once if :8787 is already up). A hidden launchd agent was
  tried and failed with `EPERM uv_cwd`: macOS privacy controls stop a background process reading
  `~/Documents` unless node gets Full Disk Access, which the rower declined. Do not switch back to
  launchd without that grant. `tools/dashboard-app.sh` swaps the Terminal item for a windowless
  applet (`~/Applications/WAKE Dashboard.app`, LSUIElement, ad-hoc signed) that gets a one-time
  Documents prompt instead; `--undo` puts the Terminal item back. Offered, not installed - the
  rower's call.
- **Rows before the log, rebuilt (3.30):** the tablet's log starts 2026-09-20. Four earlier rows were
  rebuilt from the raw captures into `server/data/rebuilt/rower.json` (gitignored) with the
  recorder's own rules (rowing clock pauses 15 s after a stroke, watts integrated over rowing time,
  metres and strokes from positive counter steps, split on a 10-minute gap or an app-version
  change). Checked against the 14 logged 2026-09-20 rows: strokes exact, watts within 1%, metres
  within ~3%. Sep 11 is build testing (wrong decodes) and is left out. **The "10 km on 3.7.3" was
  mostly rowed before WAKE was recording**: the monitor's distance register already read ~8.1 km
  when WAKE opened at 08:07 on 2026-09-13; the captured piece is the last 1,701 m. Nothing was
  streamed between 2026-09-21 and 2026-12-05, so nothing from then can be rebuilt.

### The tablet pushes the gist itself (3.30)

The rower asked whether the tablet could update the link directly, so the laptop can stay off, and
chose "tablet posts directly".

- `GistExport.java` is a port of `agent-share.js`'s builder (no Android imports).
  `node tools/gist-export-check.js` builds both from the laptop's real rows plus synthetic edge
  cases and requires the CSV and README byte-identical and sessions.json equal as data (the two
  indent differently). **Change one, change both, run the check.** `GistExportTest` has unit checks.
- `GistSync.java`: the token lives only in its own prefs file `wake-gist` - **never in
  PersonalBests, whose every key goes into the laptop backup**, never in an event. After each
  committed row (`commitRecorder`), on laptop discovery and 20 s after start, it builds the
  primary rower's log plus the laptop's archive rows and POSTs `/gists/<id>` (POST updates like
  PATCH; HttpURLConnection has no PATCH) only when the content hash changed. A forced `gist-sync`
  event reports ok/http/rows/error, no token. Skipped for `demoRower` and on an emulator
  (`GistSync.allowed()`: hardware ranchu/goldfish, model sdk_gphone).
- Hand-over (`server/tablet-gist.js`): the rower pastes a gists-only token into the dashboard's
  Agent link panel. Accepted only from the laptop's own socket address (never X-Forwarded-For),
  checked by writing the current files to the gist, held in `~/.wake/tablet-gist.json` (0600;
  outside `~/Documents` because iCloud Drive syncs it) for 24 h, handed once to the socket address
  that last sent Ergatta events, then deleted. Refused, and dropped, if two addresses claimed to be
  the tablet within 30 min. On
  the tablet's first good push it acks, and `agent-share.local.json` gets `tabletOwns: true`, which
  stops the laptop pushing. The hand-over is plain HTTP on the home Wi-Fi, like all tablet traffic.
- To hand pushing back to the laptop: set `tabletOwns` false in `server/agent-share.local.json`
  (and clear the tablet's token by reinstalling, or let it expire on GitHub).

## Streaming to the laptop is OFF by default (2.8.0)

Serialising `rowing-status` at ~8Hz plus `raw-bytes` costs CPU the game graphics need on
this tablet, so it is off unless the user turns it on: a toggle on the home screen, and a
"Stream to laptop" checkbox in the diagnostics drawer. The choice is remembered
(`stream-to-laptop` in the app prefs). `publishRowingStatus` and `publishRawBytes` return
before building any JSON when it is off.

Lifecycle events still send regardless - they are `force`d and rare: `app-started`,
`laptop-discovered`, exit, and since 2.9.1 the connection events too (`serial-opened`,
`serial-open-failed`, `connection-closed`, `serial-read-stopped`, `s4-port-reopen`,
permission results). So auto-connect can be verified from the laptop with streaming off. **If you need a capture to debug
something, ask the user to switch streaming on first.** Discovery still runs regardless.

## Hard Guardrails

- Do not root the tablet.
- Do not modify Android system software.
- Do not disable, remove, or alter the Ergatta app.
- Preserve normal Ergatta behavior as the safe fallback.
- Keep the diagnostic app manually launched.
- Keep network traffic local unless the user explicitly asks otherwise.

## Current Build

Latest source version target:

```text
3.42.1-debug
```

## Self-testing on an emulator (3.19.4)

The rower asked for "launch it, test with mock rowing, screenshot it, then review and improve".

- **`DemoRower`** (local builds only, inside `BuildConfig.SCREENSHOT_UPLOAD`) generates the bytes an
  S4 sends - `Pxx` pulse counts every 25 ms and `IDx` replies for 088/14A/1A9/140/057/1E1 - from the
  same flywheel model as `PulseMeterTest`, and feeds them to `S4Protocol.accept`. Everything
  downstream runs unchanged. A 90 s script: steady ~130 W at 25 spm, a surge (~220 W, 31 spm),
  easy strokes, an 8 s stop. `DemoRowerTest` checks it decodes to this machine's envelope.
  Verified compiled out of the public APK (`demoWatts` absent from its dex).
- **DemoRower is a poor oracle for anything gated on sustained pace.** Its script is
  `1.0 + 0.08 sin` to 40 s, then **1.7x from 40-52 s** (~220 W - above this rower's p90 of 162 W,
  near their 205 W max), then 0.65, then a stop. Wave Rider's ride ended at 0:44 every time and it
  looked like a tuning fault; it was the surge, and a 220 W surge *should* outrun the wave. Check
  `intensityAt()` before concluding a game is mistuned from a demo run.
- **Simulate against the scripted profile, not a constant mean.** Modelling Wave Rider at a flat
  3.85 m/s predicted a 115 s ride; the real one lasted 44 s. Two things the flat model missed:
  `boat.value()` is the *coasted* speed, which dips hard between strokes, and the demo surges.
  Driving the same model with `intensityAt()` and a per-stroke coast predicted 41.9 s ending at the
  shoulder at session t=45 s, against 44 s observed - close enough to trust. The flat model is what
  produced a wrong number in the 3.21.0 commit message.
- **A game name with a space must survive two shells, and a wrong one fails silently: WAKE opens on home and
  the demo rower rows there.** A 3.38 sweep reported 0 crashes over twelve pictures of the home screen. From a
  script use `adb shell "am start ... --es game 'COAST FLIGHT'"`, and look at the pictures before believing the count.
- **Launch extras:** `adb shell am start -S -n com.codex.waterrowerdiagnostic.debug/com.codex.waterrowerdiagnostic.MainActivity --ez demo true --es game "'HEAD RACE'"`.
  `game` is a home card title; `demoWatts` sets the base power. The help tour is skipped.
  Screens that are not home cards open with `--es screen RECORDS|HELP|CALIBRATE|CANYON_DRIVE|SESSION_ART`
  (Session Art shows nothing until a 60+ stroke session has been saved by returning home).
- **Emulator** lives outside `~/Documents` on purpose: SDK at `~/wake-android-sdk` (emulator,
  platform-tools, `system-images/android-30/google_apis/arm64-v8a`), AVD `wake` at 1920x1080,
  density 160, like the tablet. Boot headless:
  `ANDROID_SDK_ROOT=~/wake-android-sdk ~/wake-android-sdk/emulator/emulator -avd wake -no-window -no-audio -no-snapshot -gpu swiftshader_indirect`.
- **Screenshot:** `adb exec-out screencap -p > shot.png` after ~30-50 s of demo rowing (the surge
  runs 40-52 s). This captures everything, Coast Flight's WebGL included.
- The emulator shows Android's navigation bar and has no kiosk; the tablet does not.
- **Rank screens by MOTION, not emptiness, when the ask is "more movement".** A dead-space metric
  (how much flat colour a screen has) found Crew Boat correctly and then gave three false positives
  in a row: Daily Row is a state screen, Mega Pull's flat cells are the insides of the tent
  doorways, River Explorer's are open water in a first-person view. Dark is not lifeless. Measuring
  frame-to-frame change instead put Tug of War last at 0.92 against Collector's 4.13, which was
  correct - its rope was a fixed curve that could not move.
- **A per-stroke spike is not contamination - check reproducibility before discarding a burst.**
  I gated bursts on `peak > 4x median`, built to catch DemoRower's sky stepping from pre-dawn to
  sunset mid-capture (which reads 170 in an untouched band and swamps everything). It works for
  that, but it also flags games whose content legitimately updates once per stroke: Stroke Coach
  redraws its drive curve, 30-bar history and paddle trace together, giving median 1.95 with a
  peak of 8.4. The tell is reproducibility - a lighting step lands at a random point in the 90 s
  cycle and will NOT repeat, while Stroke Coach reproduced 1.96/8.33 and 1.95/8.46 across separate
  runs. Re-run before believing a burst is void.
- **Most "this screen is static" hunches were wrong this session, and only the draw code settled
  them.** Wave Rider's sailboats, gulls and sun glitter all animate (thin sparse sprites just do
  not move a cell average); Rocket Launch's flame scales with thrust and its smoke recycles through
  a 40-slot ring, and it measures 0.75 only because the camera tracks the rocket while the world
  scrolls past. Mega Pull's flat cells are the insides of the tent doorways, River Explorer's are
  open water seen head-on, Daily Row is a state screen and Zone Row is an instrument by design. The
  metric ranks how much a screen changes, which is not how much it should change.
- **Sample longer than the event you are looking for.** A 3-frame burst spans ~2 s, and a per-stroke
  animation is a sub-second event inside a 2.4 s cycle at 25 spm, so three frames routinely miss
  every peak. That reported Tug of War's new heave as 0.92 -> 1.00, "no change", and the working
  change was nearly reverted on it. Ten frames over ~9 s showed the rope band swinging 3.17 to 16.68
  between quiet and heave frames. A frozen clock in the vitals strip is NOT evidence of frozen
  frames either - it ticks once a second, and sub-second captures share a value even on screens
  whose whole-frame delta is 12.
- **Frame timing on the emulator is only good for ranking.** `adb shell dumpsys gfxinfo
  com.codex.waterrowerdiagnostic.debug reset`, row 20 s, then `dumpsys gfxinfo` for percentiles. The
  emulator draws in software (swiftshader), so nearly every full-screen game reads ~97% "janky" at a
  p50 of 15-19 ms - including GAUGES, which was untouched. Compare a game against GAUGES, not against
  16 ms. 3.19.5 measured: every game held 60 fps (1,200 frames in 20 s); the scenery-heavy ones
  (Mega Pull, Row Runner, Skyline 15 ms, Rocket 16 ms) were among the cheapest. Real smoothness can
  only be judged on the tablet.
- **Reading live state inside Coast Flight's WebView.** Screenshots cannot show timing (a 2.2 Hz
  wingbeat aliases against a ~0.7 s screencap). The debug build's WebView exposes Chrome DevTools:
  `adb shell pidof com.codex.waterrowerdiagnostic.debug`, find `webview_devtools_remote_<pid>` in
  `adb shell cat /proc/net/unix`, `adb forward tcp:9333 localabstract:webview_devtools_remote_<pid>`,
  then `GET http://127.0.0.1:9333/json` for the fly.html page's `webSocketDebuggerUrl` and send
  `Runtime.evaluate` (Node 22+ has a global `WebSocket`). Sampling `state.drive` / `state.driveShown`
  at 10 Hz is how the drive-phase wings were verified: drive jumps to 1 at each catch, holds about a
  second, and the flap eases to ~0.02 through the recovery. Remove the forward afterwards.

## A shader draws at the paint's alpha (found on the emulator, 3.19.5)

Canyon's sunset sky rendered dark grey, and Collector's blue sky came out navy. Cause: games share
one `Paint`, and `setShader(gradient)` still multiplies by the paint's **alpha**. Whatever colour the
last frame left on the paint - a 20%-white "lost life" dot, say - dimmed the whole sky. Every
`X.setShader(...)` fill in the games is now preceded by `X.setColor(0xFFFFFFFF)`. **Do the same in
anything new**, or give gradients their own paint. No amount of reading the code found this; one
screenshot did.

## Fx.glow is cached - keep it that way (3.19.5)

`Fx.glow` used to build a new `RadialGradient` on every call. The scenery pass calls it dozens of times
a frame (Mega Pull's lit bulbs alone ~70), which is garbage the tablet's older hardware would stutter
on - and the fast emulator cannot show it. Gradients are now centred on the origin, drawn with a
canvas translate, and cached (LRU of 96) by rounded radius and alpha quantised to 16 steps. Glows in a
loop are fine now; a glow whose radius changes every frame still allocates, so keep animated glows few.

## The 3.19.4 - 3.19.5 visual scrub

Every game was screenshotted on the emulator with the demo rower, the emptiest fixed first:
- `RiverScenery` (shared): far bank with a crowd that cheers when `cheer` is up, lane buoys,
  distance boards, a chequered finish line. Used by Head Race, Regatta, Race (PaceBoatGame),
  Collector and Tug of War.
- Head Race, Regatta, Race: sky, bank, buoys, 250 m boards, finish line, catch splashes, lead-change
  callouts, leader glow, confetti.
- Collector: sky and reeds, spinning coin / gem / star prizes, catch bursts, combo bonus every five
  in a row (+5, so `collector.score` runs a little higher than before 3.19.4), ducks, jumping fish.
- Tug of War: sunset field, mud pit, two teams of three that heave per stroke and fall in the mud.
  The rope travels only 20% of the width each way so both teams stay on screen.
- Mega Pull: night fairground - tents, bulb strings, spotlights, crowd, tower bulbs behind the puck.
- Canyon (FLY): little plane pitched by the climb, sun, clouds, birds, rings drawn in two halves so
  you fly through them, streak counter.
- Skyline, Night Grid, River Explorer: skies that move - clouds, planes, birds, searchlights,
  shooting stars, a lit night train, fireflies, a hot-air balloon.
- Rocket Launch: puffy clouds, smoke trail, launch tower, tumbling spent booster, jet, weather
  balloon, and the moon and satellites in space.
- Zombie Run: round heads with faces (the runner was a white square).
- Daily Row: progress ring and medal, sparkles, "DAY WON" stamp and confetti, calendar ticks, streak flame.
- **Coast Flight wings now beat on the drive and glide on the recovery** (the rower's original ask).
  `CoastFlightGame.trackDrive` calls the paddle "driven" while `meter.paddleRate` is 3% above its
  0.6 s average and sends it as `d` (0..1) in the feed; `fly.js` scales the flap by it and holds the
  wings raised in a glide otherwise. Hovering keeps the old continuous flap.

## Warning: the Xcode license gate breaks every shimmed binary (2026-09-16)

`/usr/bin/git`, `/usr/bin/strings` and the rest of `/usr/bin` are stubs that forward to the active
developer directory. After an Xcode update every one of them refuses with:

```text
You have not agreed to the Xcode license agreements.
```

`xcode-select -p` pointed at `/Applications/Xcode.app/Contents/Developer`, and there is no Homebrew
git on this machine, so this stopped commits dead in the middle of a session.

**The fix needs no password and changes no system setting:**

```sh
export DEVELOPER_DIR=/Library/Developer/CommandLineTools
```

The Command Line Tools ship their own git (2.54.0) and are not behind the Xcode licence.
`sudo xcode-select -s /Library/Developer/CommandLineTools` would fix it globally, but that is the
user's call, not something to do for them.

**The trap is worse than the outage.** A shimmed tool prints that refusal on stderr and exits
non-zero, so a pipeline like `strings classes.dex | grep -c drawMesas` reports a clean, plausible,
entirely false **0**. That produced a "the mesa code never reached the APK" scare on 3.19.9 which
cost several minutes of chasing a build problem that did not exist. If a count comes back
suspiciously zero, prove the tool runs at all before believing it, and prefer Python's `zipfile` or
the SDK's own `dexdump` over anything in `/usr/bin`.

## Warning: ~/Documents is on iCloud Drive

On 2026-09-15, with the disk 98% full, macOS offloaded almost every project file to iCloud and the
downloads back stalled. Reads hung silently: `cat`, `javac`, git (`.git/HEAD`) and Gradle (its own jars
under `work/tools`). Symptoms: a build or commit that sits at 0% CPU for many minutes. Check with a
timed read, e.g. `perl -e 'alarm 3; open(F,"<",$ARGV[0]); read(F,$b,1)' file`, and `brctl status`.
The fix is disk space plus Finder > Keep Downloaded on the project and on `work/tools`. Keep large
tooling (emulator, images) out of `~/Documents`.

## Build tools and old captures live on the Storage card (2026-12-05)

To free the Mac's disk, the rower had these moved to the SD card mounted at `/Volumes/Storage`,
each replaced by a **symlink at its old path**, so every command in this file still works:

- `work/android-sdk` and `work/tools` (Gradle) -> `/Volumes/Storage/Developer/wake/work/`
- `~/wake-android-sdk` (emulator, platform-tools, system image) -> `/Volumes/Storage/Developer/wake/`
- archived `server/data/events-*.jsonl` captures -> `/Volumes/Storage/Developer/wake/server-data/`
- `~/.android/avd/wake.avd` (the emulator's disk, 1.6 GB) -> `.../wake/avd/`, and the old SDK and
  Gradle installer zips `work/downloads` -> `.../wake/work/downloads` (2026-12-17, owner's OK).
  The emulator was booted from the card afterwards: fine.
- **On the laptop, the live capture is written straight to the card, not through a link (2026-12-17; the live one is on the Pi since 2026-12-29).**
  `server/events-dir.local` (gitignored, one line: `/Volumes/Storage/Developer/wake/server-data`)
  names its folder; `server.js`, `perf-report.py` and `analyze-capture.py` all read it, and the
  dashboard prints `Capture: <path>` at start. Why: a symlink at `server/data/events.jsonl` worked
  from 2026-12-13 07:10 until 18:19 that day, when **iCloud renamed it to `events 2.jsonl`** and
  restored its old 1.9 GB copy as `events 3.jsonl`; the server then wrote a fresh 905 MB log onto
  the Mac for four days. Symlinks inside `~/Documents` are not reliable - iCloud also left empty
  `android-sdk 2` / `tools 2` folders beside those links. Nothing creates the card folder: with the
  card out, events are dropped and the server warns once (`events not saved (ENOENT)`), rather than
  piling up on the Mac. `POST /api/session/reset` archives inside the same card folder. While the
  tablet streams the log grows ~250 MB a day (2.95 GB on 2026-12-17).

**With the card out, builds, adb and the emulator fail** with "No such file or directory" on a path
that `ls` shows as a symlink. Plug the card in; nothing needs re-installing. Every move is listed in
`/Volumes/Storage/Developer/wake/MANIFEST.tsv`; `revert_wake_move.sh [--dry-run]` beside it copies
everything back and removes the symlinks. New moves go through `move_to_card.sh SRC DST` there,
which verifies the copy before it deletes anything.

**Check newer Android APIs with lint before trusting a build on the tablet** (Android 9, API 28):

```sh
./gradlew lintDebug      # look for NewApi in app/build/reports/lint-results-debug.txt
```

`assembleDebug` does not run it. 3.18.0 compiled a call to `Math.floorMod(long, int)`, which only
exists from Android 13; D8 happened to backport it, so the tablet was never at risk, but the call
now uses plain arithmetic. The `MissingPermission` errors lint reports are Android 12+ Bluetooth
rules and do not apply at targetSdk 28.

Build and publish in one go (this is the loop used all session):

```sh
ANDROID_HOME=.../work/android-sdk ANDROID_SDK_ROOT=.../work/android-sdk \
  .../work/tools/gradle-8.13/bin/gradle assembleDebug \
  -PdiagnosticServerUrl=http://<laptop-ip>:8787
cp app/build/outputs/apk/debug/app-debug.apk server/public/downloads/ergatta-row-diagnostic-debug.apk
```

The user installs from the dashboard's Install APK link, so publishing to
`server/public/downloads/` is what actually delivers a build. Bump `versionCode` and
`versionName` in `app/build.gradle` every time or the user cannot tell builds apart.

Package:

```text
com.codex.waterrowerdiagnostic.debug
```

Compatibility:

```text
minSdk 23
targetSdk 28
Android 9 tested on Ergatta tablet
```

Current laptop URL baked into local builds:

```text
http://<laptop-ip>:8787
```

## What Works

Link and protocol:

- Auto-connect on launch; no button press. UDP discovery finds the laptop on port `8788`.
- `CdcAcmSerialDriver` over USB, stable: 0 write failures since 0.7.0.
- Seven addresses decode continuously (see Verified On Hardware).
- Events stream to the laptop dashboard; every event is appended to `events.jsonl`.

App UI (`WAKE`):

- Three analog gauges - speed, power, rate - with needles that carry momentum.
- Water paddle spinning at the measured speed, coasting down when the drive stops.
- Live plot: boat speed (filled) over power, 60s at 5Hz, traced from the coasted needle.
- Metric tiles: time, distance, pace, rate, power, strokes.
- Diagnostics as a **slide-in drawer** from the right, full height and scrollable.
- Home screen with Quick Row, twelve game cards showing personal bests, last-session
  summary, Records screen, and the streaming toggle.
- Screen stays on (`FLAG_KEEP_SCREEN_ON`, added in 2.9.0 - it was never set before).
- Exit and back both confirm first; back from a game or the gauges returns home.

Dashboard (laptop):

- Live metrics, water wheel, S4 memory map table, filterable event stream.
- Capture export and session archive.
- Flags frozen data: heartbeats arriving while no decoded value changes.

Observed rower device:

```text
Device: WR USB sensor
VID:PID: 04D8:000A
Manufacturer: Microchip Technology Inc.
Serial driver: CdcAcmSerialDriver
Tablet IP: <tablet-ip>
```

## Resolved: the wedged USB write path

Through 0.6.x every session died the same way - writes began failing with
`rc=-1` about 2.5s after each open, at rest and under load, on every build.

**0.7.0 runs clean: 1 open, 0 write failures, 0 reopens across 537 events.**

Which change fixed it is not established. The plausible candidates are the 250ms
inter-command gap (down from 40ms) and dropping the four addresses this unit refuses, but
the rower was also physically reconnected during the same period, so the evidence does not
separate them. If the stall returns, those are the first two knobs.

### It came back on 2026-09-13, and nothing in software fixed it

After a clean 10km session on 3.7.3, the link began failing again mid-morning: `rc=-1` at
`after=0msec`, first failure 2-3s after every open, cooldown, reopen, repeat to `s4-reopen-limit`.

**Eliminated, in this order, all of them by experiment:**

- *The build I had just shipped.* A version table showed 9 clean opens across 1.5.0-3.7.3 and 5
  failing opens all on 3.7.4, which looked decisive. It was not: all five were inside one 90-second
  bad spell. **Reverting 3.7.4 to 3.7.3's exact code and reinstalling changed nothing.** Correlating
  a fault with a version needs opens spread across time, not a cluster.
- *Fast relaunch after exit.* Historic clean opens exist at gaps of 0s, 10s, 11s, 12s and 15s.
- *Cable replug.* 16 faults in the 40s after `usb-attached`.
- *Monitor power-cycle.* 11 faults after.
- *Full tablet reboot.* 21 faults after - the worst of the three.
- *Pulse traffic saturating the link.* The user reported "dead while rowing, alive when stopped",
  which fits it perfectly. The data refutes it: in 5-second buckets, **13% of spinning buckets
  contained a write failure against 35% of still ones**. Failures are *more* common at idle. A
  plausible mechanism that matches a symptom is still worth testing before acting on.

**Untested at time of writing: the USB cable and the OTG adapter.** An instant `rc=-1` with no
timeout, at idle, surviving every reset, is what a marginal physical connection looks like. Note
that the 0.6.x episode above also ended around a physical reconnection.

**3.9.0 stops guessing and asks the USB stack.** On a write failure, `probeWritePath()` checks
four things at the moment it happens and publishes an `s4-write-probe` event with a `verdict`:

| verdict | what it means | what to do |
|---|---|---|
| `driver-state` | a raw `bulkTransfer` works where the driver's `write()` did not | fault is inside usb-serial-for-android's port state; write directly or reinit the driver object |
| `endpoint-halt` | `CLEAR_FEATURE(ENDPOINT_HALT)` then a retry works | the bulk OUT endpoint stalls; the app now clears it in place on every failure instead of reopening |
| `connection-dead` | the connection's file descriptor is invalid | the `UsbDeviceConnection` is gone; reopening is correct |
| `unrecovered` | raw transfer and halt-clear both fail | none of the above; read `rawBulkTransferRc`, `clearHaltRc`, `interfaceClaimed` |

A stalled endpoint is the strongest prior: it fails instantly (the `after=0msec`), persists across
app restarts, and only clears on an explicit request or a full device reset. Clearing a halt is a
standard request every USB device must accept - the Linux kernel does exactly this on a stalled
pipe - and changes nothing on the monitor. The probe is capped at 12 reports a session and one
per 10s, because it holds the I/O lock for up to three 250ms timeouts.

**What the probe found (3.9.0, six reports, all identical):**

```
fileDescriptor 43 | interfaceClaimed true | rawBulkTransferRc -1 | clearHaltRc -1 | afterClearHaltRc -1
```

- Not the serial library: a raw `bulkTransfer` on the same endpoint fails identically.
- Not a stalled endpoint: clearing the halt changes nothing.
- Not a dead connection: the descriptor is valid and the interface is claimed.
- **`clearHaltRc -1` is the key.** That request goes over the control pipe, endpoint 0 - a
  completely separate channel from the bulk data pipe. Failing at the same instant means **every
  host-to-device transfer is blocked at once**, while device-to-host reads carry on.
- **The blackout is short.** The next write succeeded 0.1-0.7s after each probe.

The *cause* of the blackout is still unknown. But the multi-second dead gauges were not it - they
were **the app's reaction**. A refused write triggered a 1.5s cooldown; ten triggered a port
teardown with a 4s settle, which cannot help when the descriptor is valid, and which also killed
the reader, fragmenting the pulse stream. Four of those and it gave up (`s4-reopen-limit`).

**3.9.1 rides through it instead:** the same command is retried every 100ms for up to a second,
longer than any blackout measured, with no cooldown, and the port is reopened only when the
connection's file descriptor is actually invalid. If the gauges still die, the blackout has grown
past a second - check `s4-write-probe` timings before changing anything else.

### The 15-stroke control (3.9.1) - the rower is not the problem

The user rowed exactly 15 strokes and paused. Scored with `control.py` (scratchpad), which counts
two things separately: what the monitor counted, and what the app saw live.

```
18:05:07     0 -> 61   startup read
18:05:32    61 -> 72   +11 in ONE update, after 25.5 s with no counter update
18:05:44    72 -> 75   +3
18:06:17    75 -> 76   +1
```

**61 -> 76 is exactly 15: the S4 counted every stroke.** The app received the stroke counter three
times across the whole control, one update carrying 11 strokes after 25 seconds of silence - the
"captures a couple, then stops for a bit" the user described, measured.

**Memory reads are almost entirely starved.** Counting a reply only when a genuinely new one lands,
3.9.1 got about 20 successful reads across all seven addresses in 279s; the stroke counter got 2.
A first version of that count reported stroke rate answered 125 times - it was one stale
`IDS1A900` held across 166 samples. **Count replies on change, never per sample.**

**The pulse detector caught 5 of the 15.** Effort tracks rowing clearly (0.8-0.99 while pulling,
0 between), but the pulse stream itself dropped out for 7.0-7.5s at a time, about every 11s.

**All five of those dropouts contained a probe** - and the probe force-claimed the interface, which
can disrupt in-flight transfers. That is suggestive, not proven: it was checked by looking for
dropouts after the 12-probe cap ran out, and found none, but **no rowing happened after the cap
either**, so the test could not tell. 3.9.2 removes the force-claim (it answered true all 18 times
anyway) and caps the probe at 3. A second 15-stroke control on 3.9.2 is the clean A/B.

### Both directions die about 2.7 s after the port opens (3.9.2)

Measured with `packetsSeen`, a true counter of every packet the reader framed - immune to the stale
`lastPacket` trap above:

| build | packets framed | last packet | then silent for |
|---|---|---|---|
| 3.7.3 (healthy morning) | 22,642 -> 44,803 | at session end | 0 s |
| 3.9.1 | 1 -> 1,379 | 125 s after open | 311 s |
| 3.9.2 | 1 -> 6 | **2.9 s after open** | 328 s, reader still running |

Reads die at the same moment writes do - first write failure lands a median **2.68 s** after open
across 48 opens. So this was never "writes blocked while reads carry on". The whole link goes dead.

**Refuted on the way here, each by its own data:**
- *The monitor only streams pulses while it hears the host.* Pulse flow started within 1.5 s of a
  successful write 0 of 6 times; 0 of 11 successful writes were followed by pulses.
- *The probe's forced claim was restoring the link.* Flow started within 1.5 s of a claim 3 of 6
  times - no fingerprint. Library `open()` force-claims anyway (`CdcAcmSerialPort.openInterface`,
  `claimInterface(iface, true)`), so every open was already a steal.
- *`PING` means the monitor went idle for lack of a host.* The healthy morning session sent 30.

**WAKE registers no USB device filter** in its manifest; it requests the rower at runtime. A kiosk
rowing app almost certainly registers one, which gives it first claim at boot and on attach.

**3.9.3 asks the ownership question directly.** The probe calls `claimInterface(iface, false)` -
non-forcing - which succeeds if this process still owns the interface and fails if another has
taken it. It takes nothing back. `verdict: interface-taken` would confirm another claimant; a
`true` refutes that theory too. No rowing needed: the failure arrives ~3 s after opening WAKE.

### ROOT CAUSE, measured (3.9.3): something else takes the rower's interface ~2.7 s after open

Two probes, both the same answer:

```
18:23:08   2.7 s after open   interfaceStillOurs false   reader silent 167 ms
18:23:18  12.7 s after open   interfaceStillOurs false   reader silent 10,185 ms
verdict: interface-taken
```

`claimInterface(iface, false)` is non-forcing: it succeeds if this process still owns the
interface and fails if anything else does. It failed. **About 2.7 s after WAKE opens the port,
another owner takes the interface, and both directions die together** - the 2.68 s median across
48 opens is that handover, not a timeout, not a stall, not the monitor.

This is the first theory today confirmed by direct measurement rather than inference. Everything
before it - build, relaunch timing, pulse load, cable, monitor state, saved prefs, endpoint halt,
driver state, a monitor watchdog - was refuted by its own data.

**Who the owner is, stated with its uncertainty.** Android's `claimInterface(iface, true)` can
detach a *kernel driver* but cannot take an interface from another app's usbfs handle. On 3.9.1
those forcing claims returned true all 18 times and pulse data flowed in bursts afterwards. So the
owner is most likely the **kernel serial driver re-binding** to the rower - plausibly because
Ergatta's software opens the device through it - rather than another app holding it directly. Not
proven which. Either way it sits on Ergatta's side, which fits Ergatta reading the rower perfectly
while WAKE cannot.

**Why it worked this morning** is still open: WAKE ran 18 minutes clean from 08:07, and the
handover began at 08:26, immediately after the user exited WAKE back to Ergatta. Something on
Ergatta's side started claiming the device then, and it re-arms on boot.

**This is not fixable by retrying.** A USB interface has one owner. The options all touch the hard
guardrail about preserving Ergatta, so they are the user's decision, not an implementation detail:
- *Take it back while WAKE is in front* (force-claim when `interface-taken`). Makes WAKE work;
  whatever Ergatta runs in the background loses the rower until WAKE exits.
- *Find what started the claiming at 08:26 and avoid triggering it.*
- *Leave Ergatta's claim alone* and accept that WAKE cannot run alongside it.

### The chosen fix: take the rower back while WAKE is on screen, give it back when not (3.10.0)

The user chose this over hunting the trigger or leaving Ergatta's claim alone. Two halves, and the
second one is the one that must never regress:

**Take it back.** On every refused write, after the ownership probe has recorded who held the
interface, `reclaimInterfaces()` force-claims the **control interface, then the data interface** on
the existing connection, and the write is retried. Both, because this device is CDC-ACM:

| iface | class | endpoints | role |
|---|---|---|---|
| 0 | 2 communication, ACM | interrupt IN `0x81` | the kernel `cdc_acm` driver binds here |
| 1 | 10 cdc-data | bulk OUT `0x02`, bulk IN `0x82` | commands, replies and pulses |

A forcing claim detaches a kernel driver; it cannot take an interface from another app's handle.
Rate-limited to one reclaim per 250 ms so a tug-of-war cannot spin the CPU. Reported as
`s4-interface-reclaimed` (first three, then one per 5 s) with `controlClaimed` / `dataClaimed`.

**Give it back.** WAKE used to override only `onCreate` and `onDestroy`, so going Home left the
connection open. With reclaiming added that would have kept stealing from Ergatta out of sight.
`onStop` now publishes `s4-interface-released` and closes the connection the instant WAKE is not
visible (skipped for configuration changes); the library's `closeInt` releases both interfaces.
`onStart` retakes the rower only if `onStop` released it, so the normal launch - where auto-connect
already opens the port - is not a double open.

**Verified on the machine - Exit path (3.11.0):** left WAKE with the Exit button at 20:01:59;
`connection-closed` followed 0.73 s later, and in the next 25 s WAKE produced zero reclaims, zero
writes, zero probes, zero status and zero raw bytes. Checked with `giveback.py` (scratchpad),
which also bounds the window at the next `app-started` so a reopen is not miscounted.

**GUARDRAIL BROKEN (3.11.0): Ergatta did not read strokes after WAKE exited.** The Exit check
above said "let go cleanly", and it was true - WAKE closed its connection and never touched the
rower again. **But that is not the guardrail.** The rower left WAKE, opened Ergatta, and Ergatta was
not reading strokes; recovery was a reboot. *WAKE stopping is necessary, not sufficient: the only
valid test of the hand-back is Ergatta reading strokes.* Do not report the guardrail as met from
WAKE-side telemetry again.

What is and is not known:
- **Not simply "forced claim detaches the driver."** Earlier WAKE builds force-claimed at open too
  (`CdcAcmSerialPort.openInterface` uses `claimInterface(iface, true)`) and Ergatta rowed
  perfectly after them. What 3.10+ adds is reclaiming every ~3 s for a whole session. The likely
  culprit is that tug-of-war leaving Ergatta's own reconnect path failed or backed off - but
  Ergatta does not report to this dashboard, so this is inference, not measurement.
- **No public way to reset the USB device on Android 9.** `UsbDeviceConnection` exposes only
  `claimInterface`, `releaseInterface` and `close`; the public `android.system.Os` has no `ioctl`.
  A reset-on-exit (to force re-enumeration, as a reboot does) would need hidden APIs or native
  code. Not attempted.
- **Reboot restores it** is the working assumption; confirm by checking Ergatta after a reboot
  *before* opening WAKE.

Until this is resolved, **using WAKE 3.10+ may leave Ergatta unable to read the rower until the
tablet is rebooted.** The user must know that before each session.

**Not yet verified - Home/background path.** Exit already closed the connection before the
take-it-back change, so it proves little about the new code. The path that change added is
`onStop` releasing the rower while the process keeps running (Home, or switching straight to
Ergatta). It emits `s4-interface-released`; run `giveback.py <start> report home` to check it, and
get the rower's word that Ergatta then reads strokes. Until both hold, treat the guardrail as open.

**Why this sits inside the Ergatta guardrail:** Ergatta is not disabled, removed or modified, and
its behaviour with WAKE closed or backgrounded is exactly as before. It only loses the rower while
WAKE is the app on screen. **If you change this, keep the release in `onStop`.** Without it WAKE
would deprive Ergatta of the rower whenever it is merely in the background.

### It works: 3.10.0, first minute on the machine

```
                        3.9.3             3.10.0
packets framed          1 -> 6            1 -> 2,460
last packet             2.5 s after open  60.0 s - still flowing
write failures          12                0
stroke counter updates  0                 14
reclaims                -                 +2.6 s  +5.5 s  +8.4 s  +14.3 s, every one control and data true
```

Pulses ran at 40/s - the same rate as the healthy morning session. The other owner re-takes the
interface about every 3 s; WAKE takes it back inside the one-second write-retry window, so no
request is actually lost and none is logged as a failure. That also confirms the owner is one a
forcing claim can displace - consistent with the kernel driver re-binding.

**Strokes arrive individually again - resolved.** A continuous piece on 3.10.0, scored with
`control.py`: the monitor counted 14 and the app saw all 14 live, **missed 0**. Every stroke came
as its own +1 update, a median 1.8 s apart at 29-30 spm - no lumps, where the broken 3.9.1 control
delivered 11 strokes in one update after 25 s of silence. Max packet age 26 ms against the healthy
morning's 23 ms; watts changed once per stroke. The pulse detector caught 13 of 14, up from 5 of 15,
because the pulse stream is now continuous. The earlier "+5 in 20 s" worry was the monitor's 20 s
summary window, not the link.

**Still to verify on the machine:** the release half - that `s4-interface-released` fires on leaving
WAKE, that WAKE then touches the rower zero times, and that Ergatta reads it normally. That is the
guardrail; do not ship anything that weakens it.

**If you are picking this up:** do not start by changing code. The link either works or it does
not, and the capture tells you which within 45 seconds - count `s4-write-failed` since the last
`app-started` and look at median `lastPacketAgeMs`. Healthy is 0 faults and under ~400ms.

### What was measured while it was broken

Time from `serial-opened` to first write failure, 36 sessions across five builds:

```text
open 22:49:09 -> 2.8s   pulses=0     (first session, flywheel still)
open 22:54:54 -> 2.8s   pulses=0
open 22:59:09 -> 2.6s
open 23:03:11 -> 2.5s
```

### Ruled out, each by experiment

- *A timed-out write poisons the pipe.* Failures began at `after=0msec` with no
  preceding timeout.
- *Concurrent read/write on one UsbDeviceConnection.* 0.4.0 serialized every read and
  write behind one lock and cut the read timeout to 120ms. No change.
- *Re-sending a refused address.* 0.4.1 retired on the first `ERROR`; still wedged.
- *Another app stealing the interface.* 0.5.1 called `claimInterface(force)` and retried:
  `reclaimed=true, writeSucceededAfterReclaim=false`, 7 of 7. The claim was never lost,
  so force-stopping the Ergatta app would not have helped.
- *Pulse traffic from rowing.* The first session failed at 2.8s with `pulses=0`.
- *Cumulative damage from the reopen loop.* Session one failed at the same 2.5s, before
  any reopen logic existed.
- *Wrong baud rate.* `04D8:000A` is a Microchip native-USB CDC device with no physical
  UART, so the setting never reaches hardware; the link yields clean ASCII at 19200.

Distinguish the two failure modes, they are not the same thing:

- `rc=-1` on write: USB transport. Back off and retry; never blacklist the command.
- `ERROR` packet from the monitor: that address/width really is unreadable.

## Protocol Correlation

The monitor talks asynchronously: `Pxx` pulses, `PING`, `SS`/`SE` and `_WR_` arrive
whenever the flywheel moves, interleaved with `IDx` replies. Never treat "a packet
arrived" as "my command was answered" - through 0.2.5 a stroke pulse would satisfy the
writer's wait, and a later `ERROR` would then be blamed on whichever command happened to
be current. Correlation now matches the address echoed in the `IDx` reply.

## Verified On Hardware (1.5.1, 2026-09-11)

Addresses that answer on this unit:

```text
088 watts          14A avgSpeedCmS (m/s x100)   140 strokes (exact counter)
1A9 strokeRate     057 displayDistance (metres) 1A0 heartRate (always 0)
1E1 clockSec
```

Refused at every width, do not re-add without evidence:

```text
055  low byte only of a metres counter, not a distance value
1A6  not in the official memory map at all
148  "total distance per second" - refused by this firmware
142  stroke time - refused by this firmware
1E2 1E3  display minutes and hours
```

Official map: [tbressler/waterrower-core MemoryLocation.java](https://github.com/tbressler/waterrower-core/blob/master/src/main/java/de/tbressler/waterrower/model/MemoryLocation.java)

### Decode notes

- **Stroke rate is `1A9` with NO multiplier.** An inherited `x2` produced 74spm and 294
  readings above 55spm, which is beyond human cadence. A test pins this; do not reinstate.
- **Displayed stroke rate is a trimmed mean over 15s** (3.6.1), `Status.strokeRateAverage`.
  1A9 is steadier than it looks - sd 1.6spm across 2700 samples of a held 25spm - but it dips to
  19-21 in ~9% of them, and a needle falling six points reads as a stroke that did not count.
  **It was not a missed stroke:** the same capture has 106 consecutive counter ticks with every
  delta exactly 1, and observed tick intervals of 2-3s against a 2.4s cadence. Nothing is being
  dropped; the raw rate was just noisy. The trimmed mean drops the single highest and lowest
  sample, which removes an isolated dip outright where a plain mean would still sag. **Display
  only** - the coast trigger and the games keep `strokeRate` raw. Pinned by a test.
- What remains is poll quantisation: the counter is read about once a second, so a per-stroke
  reaction lands 2s or 3s after the last one rather than evenly at 2.4s. That jitter is inherent
  at this poll rate and is not worth chasing with a shorter command gap - see the write path.
- **Distance is real** via `057`, since 1.2.0. The earlier integrated estimate under-counted
  badly (350m against a true 1914m) and is now only a fallback.
- **Pace is derived** as `50000 / avgSpeedCmS`, clamped: nothing below 50 cm/s, nothing
  above 10 min/500m. Unclamped it produced 16666s.
- **Elapsed time counts `1E1` rollovers**, as the minute and hour registers are unreadable.
- **Heart rate is dead.** `1A0` answers but is always 0 - no strap paired. Do not design
  around it.

### Poll scheduling

Hot fields are read every cycle, cold fields share one slot per cycle. Hot: `088`, `14A`,
`1A9`, `140`. The stroke counter is hot **because it drives the coast trigger** - polled
cold its change-age reflected poll latency rather than real strokes, and the needle dipped
mid-stroke. If you add a hot field, everything else gets slower; check the cost.

Command gap is user-selectable in diagnostics (60-400ms, default 150ms). Lower is fresher
but historically destabilised the write path.

## Instrument feel, as tuned by the rower on the fixed link (3.11.0)

Four changes, all at the rower's request once the link was working again:

- **Speed bleeds slowly.** Coast drag default lowered a fourth time, 0.12 -> **0.04**, in the
  gauge, the paddle and `BoatSpeedModel` alike. At 3.85 m/s across a 2.4 s stroke gap, 0.12 shed
  53% of the speed and 0.04 sheds 27%. Options now 0.02-0.12, default index 2.
- **Stroke rate timed from strokes and held until the next is due** (the rower's own model).
  `S4Protocol.averagedStrokeRate` averages the last six stroke-counter intervals, so it moves only
  when a stroke lands and by a sixth of the change. Between strokes it holds. Once a stroke is
  later than 1.35x the expected interval it falls as 60 / time-since-last-stroke. Counter resets
  and lumped reads clear the timing; under three intervals it falls back to the 1A9 trimmed mean.
  **Only possible since the ownership fix** - strokes arriving eleven at a time had no interval.
  The rate needle no longer has water drag: a rate is not a flywheel, and with drag the needle sank
  between every stroke even while the figure it was fed held.
- **The paddle wheel shows RPM, and turns at the RPM it shows.** The S4 memory map has no rotation
  register, only m/s. The monitor measures distance by counting paddle turns, so rotations are
  proportional to metres at any pace: `RPM = speed x 60 x rotations-per-metre`.
  **Calibrated at 0.65 per metre** (about 1.5 m per turn, ~150 RPM at 3.85 m/s): the rower counted
  two firm strokes at 10 turns each against 29 m of settled distance, 0.69/m, and 0.61/m if the
  uncounted first stroke was also 10. Settled readings:

  ```
  strokes 126  1279 m  ->  127  1299 m  ->  128  1312 m (+13, 10 turns)  ->  129  1328 m (+16, 10 turns)
  ```

  **A first attempt gave 0.375 and was wrong by 1.7x.** 25 of its 32 m landed after the paddle had
  stopped; at the true rate its 12 turns are ~18 m, so ~13 m was the previous piece's distance not
  yet read. **Distance (`057`) is polled slowly - always let it settle before calibrating**, and
  start from a distance reading taken well after any earlier rowing.
  To re-check: one firm stroke from still, count turns until it stops, wait 30 s, repeat.
- **The plot scrolls smoothly.** It used to jump a column left every 200 ms when a sample landed,
  and allocated a `Path` and `LinearGradient` on every draw. It now slides by the elapsed fraction
  of a measured sample period, redraws every frame while visible, eases its scale, and allocates
  nothing in `onDraw`.

## Tune games to THIS envelope, not to a guess (3.7.0)

Measured from 3221 samples of real rowing on this machine. Every game constant that gates
progress must be placed against these numbers:

| | p10 | median | p90 | max |
|---|---|---|---|---|
| Watts | 93 | **129** | 162 | 205 |
| Boat speed | 3.0 | **3.85 m/s** | 4.06 | 4.19 |
| Stroke rate | 23 | **25** | 26 | 27 |
| Pace /500m | | **128 s** | | 119 s |

Every "it doesn't move / it never lifts off / the bar won't budge" complaint traced to a constant
set without this table:

- **Rocket Launch** asked for 130 W to hover. The median is 129 W, so it sat on the pad forever.
- **Collector**'s three speed bands topped out at 3.4 m/s, below the median, so the boat was
  permanently in the fast lane and changing lane meant nearly stopping - which read as lag.
- **Pace Boat** defaulted to 135 s/500m against a rower who holds 128, so the opponent lost and
  never came back. Not a bug in the chase logic; the opponent was simply slower.
- **Sprint Ladder** started at 120 W with 12% steps, putting rung 4 beyond the measured peak.

Two failures were about *when* a value is sampled rather than how big it is:

- **Mega Pull** read watts inside `onStroke`, which fires when the stroke *counter* increments -
  about a second after the drive, when instantaneous power has collapsed toward zero. It was
  building the tower out of the troughs. Peaks must come from `onStatusChanged`.
- Anything wanting peak power has the same trap. `onStroke` is for counting and for hits, never
  for magnitudes.

**Removed in 3.7.0** on the user's verdict, after all were seen on the machine: Boss Fight
("isn't fun", no readable feedback that you are attacking), Storm ("no good"), Power Zones ("not
working"), Depth Dive ("didn't work"). Their record keys are still formatted in the Records
screen so old results are not orphaned. Seventeen games remain.

## Publishing: use the script, not gradle by hand (3.7.1)

```sh
./tools/publish-apk.sh          # LAPTOP_URL=... to override the baked-in dashboard
```

It builds **two different APKs** and they must not be mixed up:

| | goes to | dashboard URL | screenshot upload |
|---|---|---|---|
| local | `server/public/downloads/` | baked in | **on** (`-PscreenshotUpload=true`) |
| public | `docs/downloads/` (GitHub Pages) | none, discovery only | **off** |

It also writes `server/public/downloads/version.json`, which the dashboard reads to show which
build the Install button is handing out and whether the connected tablet is behind it. Build by
hand and that line goes stale, which is the whole reason the script exists.

**Gate anything that follows the build on its exit code.** The script is `set -e` and returns
non-zero correctly, but a chain like

```sh
./tools/publish-apk.sh > build.log 2>&1; echo "exit $?"      # WRONG: exit is printed, not checked
cp server/public/downloads/*.apk /tmp/x.apk && adb install -r /tmp/x.apk && adb shell am start ...
```

installs **the previous build's APK** when the compile fails, and the screenshots that follow look
entirely normal while showing the old code. That happened on 3.20.4: a `RiverScenery` compile error
left the frames showing 3.20.3, and the empty water in them was nearly read as "the shared method
does not work" when the method had simply never been built. Write it as
`./tools/publish-apk.sh > build.log 2>&1 || exit 1` and only then install and screenshot.

A failed run publishes nothing, so the tree stays consistent: `set -e` stops before the `cp`, the
public build and the `sed`, leaving `docs/index.html` and `version.json` on the last good version.
Only `app/build.gradle` is ahead, because the version bump happens first.

## Screenshots from the tablet (3.7.0, gated in 3.7.1)

The tablet is kiosk-locked: no file manager, no app switcher, and Android's own screenshot lands
in a gallery that cannot be opened. So the app photographs itself:

- **Tap the camera button** on the right edge of every screen (3.12.1, the rower's request - the
  long-presses were invisible). It is hidden for the instant the picture is drawn, so it never
  appears in a shot. The older triggers still work: long-press the vitals strip in a game (or
  ZONE ROW itself), long-press WAKE on the home screen, or **Screenshot** in the drawer.
- **Publishing to GitHub is a separate, deliberate step:** `tools/publish-screenshots.py
  <png>::"Caption"` copies one into `docs/screenshots/`, scales it to 1600 px and rebuilds the
  gallery in `docs/index.html` and `README.md` (hidden while empty). Look at every image first -
  the gauges banner and the drawer can show a LAN address. The server now rejects non-PNG bodies.
- The PNG is POSTed to `/api/screenshot` and lands in `server/data/screenshots/<screen>-<time>.png`.
- Since 3.39 it copies what is on the glass (PixelCopy), so the WebGL games come out too. Before that they were blank.
- **Never automatic.** There is no timer and no capture on entering a screen; it fires only on a
  deliberate long-press or button, one image per action.
- **Compiled out of the published build** via `BuildConfig.SCREENSHOT_UPLOAD`: the trigger bodies
  sit inside `if (BuildConfig.SCREENSHOT_UPLOAD)`, so a false constant empties them.
  **Do not try to confirm this by counting symbols in the dex.** Measured on 3.19.9, the public and
  local APKs carry *identical* counts - `setOnLongClickListener` 1, `X-Shot-Name` 1, `DemoRower` 8,
  and `DemoRower` even appears as a real class definition with its `$Sink`, a desugared lambda and
  ten `invoke` instructions. That is expected: javac desugars lambdas before it drops constant-false
  blocks, and a debug APK is not minified, so D8 keeps the class even though nothing reachable calls
  it. An earlier note here claimed the public dex had zero `setOnLongClickListener` calls; it has
  one, and that was never the thing worth measuring.
- **Reachability is the test, and it is easy to run.** Install the *public* APK on the emulator and
  try to drive it with the automation extras:

  ```sh
  adb install -r docs/downloads/wake-latest-debug.apk
  adb shell am start -S -n com.codex.waterrowerdiagnostic.debug/com.codex.waterrowerdiagnostic.MainActivity \
    --ez demo true --es game "'CANYON'"
  ```

  A public build ignores both extras: no demo rowing, no game opened, and **the first-run HELP tour
  still showing** - that tour is skipped whenever `applyAutomation` runs, so its presence is the
  positive signal that the automation path is dead. Reinstall the local APK afterwards; the
  uninstall clears app data, so records and progress reset on the emulator.

## Can this tablet take a Bluetooth sensor? (3.7.1)

A `device-capabilities` event is now sent once per session, forced, carrying
`bluetoothLe` / `bluetoothAdapter` / `bluetoothEnabled` plus the screen metrics. It exists to
answer the handle-mounted IMU question from the capture instead of by buying hardware. Reading
the adapter needs only the normal `BLUETOOTH` permission; nothing is scanned, paired or
connected, and that is the extent of the Bluetooth code in the app.

## Steering: the handle tilt sensor (3.7.3)

Hardware: a **WitMotion WT901BLECL** strapped to the rowing handle. Chosen over a cheaper bare
IMU because it runs its own Kalman filter and reports *angles*, not raw acceleration - which
matters more here than in most places, since the handle travels ~1.2m per stroke and a bare
accelerometer cannot separate gravity from that motion. The gyro carries orientation through the
drive; the fusion happens in the sensor.

- `HandleSensor.java` - BLE scan, connect, notify, and frame reassembly. Notifications do not
  respect message boundaries, exactly like the rower's serial link, so frames are buffered to 11
  bytes and checksummed before decoding. Angle packet is `0x55 0x53 <6 bytes> ... <checksum>`,
  little-endian int16, degrees = raw / 32768 * 180.
- **The service and characteristic UUIDs are documented, not verified.** On connect the callback
  logs every service and characteristic it finds to the laptop as a `handle-sensor` event, and
  falls back to the first characteristic that supports notifications. Fix the constants from that
  log on first contact and drop the fallback if it proves unnecessary.
- **Android 9 returns an empty BLE scan without `ACCESS_FINE_LOCATION` - no error, just nothing.**
  It is requested at runtime before the first scan. Do not remove that.
- Games read `steering()` on `GameView`, -1 to +1, and `hasSteering()` to know whether a sensor is
  actually feeding it. No game touches Bluetooth.
- Neutral is captured on the first reading, because the sensor can be strapped on at any angle.
  **Centre Steering** in the diagnostics drawer re-zeroes it after remounting. Full lock at 35
  degrees of roll, 3 degree dead zone.

**Canyon Chase drove lateral position from boat speed** across a 1.0-4.8 m/s band. This machine is
rowed at 3.0-4.2, so the craft sat pinned against the right wall and the only way to steer left was
to stop rowing - which is exactly what "it just runs into the wall" meant. It now steers from the
handle when one is connected, and the speed fallback spans the speeds actually produced.

## Game Architecture

Everything lives in `MainActivity` as swappable screens inside a `FrameLayout`
(`screenHost`): home, instruments, or one game. The diagnostics drawer sits above all of them.

**Contract.** A game extends `GameView` and implements `render(Canvas, dt)`. The activity
calls `onStatus(Status, driving)` on the UI thread whenever a reading lands. Games never
touch the protocol or the serial link, so a broken game cannot break the connection.

**What `GameView` gives you, and why you must use it:**

- `boat` - a `BoatSpeedModel`: the coasted speed, same physics as the gauge. Use
  `boat.value()`, never `status.waterSpeedMps` directly, or the boat on screen will step
  once a second and sit flat between readings.
- `sessionMeters` - dead-reckoned from the coasted speed each frame and pulled toward the
  monitor's real distance as it arrives. Smooth enough to move a boat with.
- `sessionSeconds`, `driving`, `status`, and text helpers (`bold`, `label`, `pace`, `clock`).
- The **vitals strip** (`GaugeStripView`) is added above every game by `gameScreen()`, so a
  game never needs to draw speed/power/pace/rate/distance/strokes or the stopwatch itself.
  Draw only what is specific to the game; the strip covers the numbers.
- `boatSpeed()` - the coasted speed, which is what the strip is fed.
- `activeSeconds` - **the rowing clock.** Starts on the first stroke, pauses after 15s
  without one, resumes on the next. Shown in every game's header by the activity; a game
  should use it for any displayed time. `sessionSeconds` never pauses and is for internal
  timers that must keep running while the user rests (interval rest phases, boss attacks).
- `onStroke(watts)` - fires once per stroke-counter increment. Up to ~1s late (poll rate),
  so good for hits and damage, not for beat timing.
- `start()` / `stop()` lifecycle; `onStart`/`onStop`/`onStatusChanged` hooks.

**Adding a game:**

1. Create `FooGame extends GameView` (or `extends PaceBoatGame` for anything on a river with
   an opponent - override `opponentDistance()`, `opponentLabel()`, `onRaceFinished()`).
2. Add `openFoo()` in `MainActivity` calling `showGame(game, gameScreen(title, game, chips))`.
3. Add a `gridCard(...)` in `buildHome()` with an icon `Kind` (add a glyph in
   `GameIconView` - a few primitives on a 24-unit grid) and a PB key;
   `refreshPersonalBests()` formats by key prefix. The home is a **fixed grid with no
   scrolling** - columns from screen width (6 at >=1000dp), rows from the card count - so
   adding a card past 18 needs a 7th column or a 4th row and everything gets smaller.

**Persistence** is `PersonalBests` over SharedPreferences, on the tablet, so games work with
the laptop off. Ghost recordings are one integer per second, comma-separated, under
`ghost.<metres>`. The Journey's lifetime total is `journey.total`, banked every minute and
on exit; the monitor's own distance counter is the source and the app re-bases if it resets.

**Shared drawing:** `RiverRenderer` (water, boats, wakes, spray) and `Fx` (particles, shake,
glow, vignette, speed lines). Boats are hull paths; there are no assets. The pattern in the
hero games: `c.save(); c.translate(shake.dx, shake.dy); ...world...; c.restore();` then
vignette and speed lines over the top, HUD last so it never shakes.

**The Run's scores are relative to the drag setting** and are for beating yourself only.

## Shut the emulator down. It ran the demo rower for twelve days (found 3.26.0)

After the 3.25.0 session the emulator was left running with the demo rower in CANYON. For twelve
days it rowed around the clock and posted **274 fake sessions and 31 backups to the laptop under
the "rower" profile** - the same id the tablet uses. The laptop keeps 30 backups a rower, so the
flood **evicted every real backup the tablet had made**, and a Restore from Laptop would have
overwritten real records with simulated ones. The tell, if it ever happens again: sessions every
15-30 minutes at 3 a.m., 133 W with a 5.7 W spread, impossible speeds (2,297 m in 136 s).

- **Since 3.26.0 nothing recorded while `demoRower` is set ever posts** - `postSession` and
  `backupToLaptop` return first thing. Demo rows stay on the emulator that made them.
- The emulator's data was moved, not deleted, to `server/data/quarantine-emulator-2026-11/`
  (the 31 backups, the 270 emulator rows, and a full copy of the original history log). The 13 real
  rows from 2026-09-20 stayed in `history/rower.jsonl`.
- **End every emulator session with `adb emu kill`.** A background emulator outlives the session.

## The 3.26.0 animation pass: five games rewritten to move with the stroke

The rower asked for "major animation enhancements, re draw, and re write... maybe the top 5". The
five were picked from the rower's own behaviour, not taste: River Explorer, Stroke Coach, Zombie Run
and Skyline are the four they opened on 2026-11-12 AND rowed on 2026-09-20; Row Runner is the
template platformer. Each was filmed, rewritten by one agent, filmed again and sent back - two
rounds, three for Zombie Run's brute. A before/after reel was published as an artifact.

**`strokePhase()` is the signal to animate from** - 0 at the catch, 1 at the finish, read from the
paddle's real acceleration, and it works on the emulator because the demo rower makes real pulses.
Before this pass almost nothing used it. Now: Zombie Run's runner lunges on the drive (so the gap
visibly stretches every stroke), Row Runner's drive is the push, River Explorer's camera surges and
glides, Skyline's crane hoists on the drive, Stroke Coach's hero rower and IDEAL ghost are timed by it.

What the review loop caught that the agents could not see:

- **An animation must never change scoring.** Skyline's crane made blocks land 1.0-1.3 s after
  payment instead of ~0.6 s, so a block paid in the last second of a Rush Hour stopped counting.
  Fixed with `pay()`: everything timed or scored counts at payment; `land()` is visual only.
- **A camera move can undo a layout rule.** Skyline's zoom-to-plot pushed the rooftops back under
  the counter and Rush Hour card - the exact overlap 3.25.0 fixed. A camera must frame its target
  inside the safe area and cap its zoom so the highest thing it draws stays below the top HUD.
- **Never fade a speech bubble through alpha.** Half-way through, white-on-dark becomes a grey slab
  and the dark text vanishes into it - Zombie Run showed empty grey bubbles. Pop the scale instead,
  always opaque, drawn above every character.
- **Panels are opaque.** River Explorer's minimap at 80% let a tree show through and looked like a
  draw-order bug. HUD panels are now 90-100%.
- **Keep the hero motion on screen.** River Explorer's oars swept off the bottom corners for a third
  of every stroke - exactly when the rower pulls hardest.
- **A camera zoom must be purely visual.** Row Runner zoomed ~2.3x; its gameplay still runs in the
  old base frame, and 26 gameplay methods were diffed identical. Check any logic that reads pixels.
- **Compare like scenes.** River Explorer's motion score went 8.6 -> 20.3 between rounds; most of
  that was the run entering rapids, not the stronger surge. The strip showed it; the number did not.

Still unverified: smoothness on the tablet. Each game's cut-first list is in the 3.26.0 commit.

## The household, and WAKE updating itself (3.32.0)

The rower: "we need multi user support... my family has me [and three others]... default to [me],
that will be the primary for pulling health log, but need an option to toggle to different user",
then "could we setup the tablet to auto update... so you can push and update it from here?"

**Rowers.** `RowerProfiles` (per-rower records, history, progress, envelope; switching ends the
session) already existed with one profile, "Rower". 3.32 adds:
- **The names are not in the repo.** They live in the gitignored `.rowers` file (one line,
  comma-separated, first = primary) and `publish-apk.sh` compiles them into the **local** APK only
  as `BuildConfig.SEED_ROWERS`. The public APK and every committed file carry none of them - the
  repo and the APK are on GitHub Pages. Keep family names out of commits, docs and CLAUDE.md.
- `RowerSeed` (pure, `RowerSeedTest`) plans it; `RowerProfiles.applySeed` runs it at start-up:
  the original "Rower" profile is **renamed** to the first name (same id `rower`, so its records,
  its laptop backups `rower-latest.json` and the gist keep working), the rest are created. A seed
  is applied once (`seed` in `wake-profiles`); a name chosen on the tablet is never overwritten.
- **Every launch starts as the primary** (`activatePrimaryQuietly` when `savedInstanceState` is
  null), so a row nobody switched for lands in the health-log rower's history.
- **The health log is the primary's only.** The tablet's `gistRows()` always read
  `primaryId()`. The laptop's `agent-share.js` used to gather every profile's backup and history;
  it now keeps the primary's (from the newest backup's `profiles[].primary`, else `rower`).
- The picker is big tiles (`rowerTile`), the chip reads "● NAME ▾", the session banner says whose
  session it is, initials are one letter for a first name.
- A new rower starts on the measured envelope (129 W). Their **first** counted session now blends
  at up to 0.85 (`FIRST_SESSION_INERTIA_MINUTES` 3) instead of ~0.33, so a child's games are tuned
  to them after one row rather than several.

**Self-update (`AppUpdater`).** On laptop discovery and every 5 min while WAKE is in front, it
reads `/downloads/version.json`; a newer `versionCode` is downloaded to `cache/update/`, checked
with `getPackageArchiveInfo` (this package, the advertised code) and handed to `PackageInstaller`.
- **One tap is the floor on stock Android 9** (the rower's tablet needs none - see below). Without system or device-owner rights the installer always
  answers `STATUS_PENDING_USER_ACTION`; the system shows "install an update?". The first time it
  also asks to allow WAKE as an install source (Settings, one switch) - Android's own flow.
  Device owner would need adb or a factory reset and would fight Ergatta's kiosk: not done.
- It asks only when an install costs nothing: WAKE resumed, on home, no session, no stroke for a
  minute (`offerUpdate`). Missed moments retry on the next return home or 5-minute tick; a Cancel
  waits until the next launch. Everything `onStop` saves is saved first - an install kills the
  process without an `onStop`.
- **`ReplacedReceiver` reopens WAKE after the update - only within 10 minutes of the rower tapping
  Install inside WAKE** (`committedAt`). It is the one time WAKE starts itself, and it is the
  rower's own tap finishing; any other update (from the browser) leaves the tablet alone. Keep it
  that narrow: the guardrail is that WAKE is launched by hand.
- `StatusReceiver` is **not exported**, so no other app can hand it an activity to start.
- Forced `app-update` events: `downloaded`, `prompted` (with `installsAllowed`), `installed` /
  `not-installed` (with the installer's `status`, e.g. `cancelled`), `rejected`, `check-failed`.
- **So publishing IS deploying now.** `./tools/publish-apk.sh` puts a build in front of the rower
  within five minutes if WAKE is open on home. Do not publish a build you have not run.
- **Verified on the emulator (3.32.1):** download, prompt over WAKE, Install, records intact,
  `installed 125 -> 126 success` on the dashboard. **The relaunch could not be:** the emulator is
  Android 11, which blocks an app starting an activity from a receiver ("Abort background activity
  starts"); the tablet's Android 9 has no such rule. Also seen there: Android 11 kills the app
  when its install-source permission changes, so its first "not allowed" prompt loses WAKE behind
  it - Android 9 does not do this.
- **Verified on the tablet (3.32.1 -> 3.32.2, 2026-12-06):** found on the 5-minute tick, downloaded,
  `prompted` with `installsAllowed: true`, and the new version was running **2.4 s later** -
  `installed ... success`, `app-started`, serial link and comics straight back.
  **The rower touched nothing.** This tablet's installer confirms WAKE's updates by itself (its
  build, not anything WAKE does - stock Android 9 would show the prompt), so on the machine
  **updates are silent: publishing is deploying, with no human in the loop.** `offerUpdate`'s
  gate (WAKE in front, on home, no session, no stroke for a minute) is the only thing standing
  between a publish and the rower, so keep it. `ReplacedReceiver`'s relaunch also works on
  Android 9: WAKE was on screen when the update began and is back on screen 2.4 s later.
- Test without touching the real dashboard: build a higher `versionCode` by hand, serve it with
  `python3 -m http.server` from a scratch `downloads/` with a `version.json`, and start the
  emulator's WAKE with `-d "ergattarowdiag://connect?server=http://10.0.2.2:PORT"`. Point it back
  at the real dashboard afterwards (the URL is saved).

## The screen answers the pull, not the average (3.37.0)

The rower: "improve responsiveness of the row". Everything on screen ran off a 300 ms average of the
paddle and a stroke phase read from its slope. Measured in a simulated paddle with the shape of a real
stroke at 25 spm, 3.36 then 3.37: a pull was noticed after 437 -> 139 ms, a figure on screen was half
way through its move at 746 -> 439 ms, a gun fired at 787 -> 308 ms, the boat's speed ran 250 -> 50 ms
behind the paddle. On the emulator shots leave a median 300-330 ms after the catch.

- **`DriveSense`** (pure Java, `DriveSenseTest`) reads every 25 ms `Pxx` packet. It predicts what a
  coasting paddle would send next; when the packets run `CATCH_PULSES` (1.65) ahead of that, it is a
  catch. It also gives the live speed, the finish, and `pull()`: the work done in the first `READ_S`
  (0.30 s) of the drive.
- **`StrokePhase`** turns that into 0..1 over this rower's own learned drive and recovery times.
  `strokePhase()` is unchanged for callers.
- **`PulseMeter.live(Live, now)`** is read every frame by `GameView` and `GaugeDrive` (not once per
  status). It goes stale after 250 ms without a packet or when a stroke is 1.5x overdue, and then the
  coast model takes over, so the decay rule holds.
- In a game: `livePaddle()`, `pulling()`, `pullReady()` (true once the pull has been judged - fire
  here), `pullRatio()` (this pull against the last few), `pullProgress()`. STARSHIP, SPACE and FIRE
  BRIGADE fire on `pullReady()`. `READ_S` is the trade: earlier fires sooner but reads strength worse.
- **A catch that was not one** (never followed by a rise) is dropped uncounted and lowers `dragTrust`.
- **To check it:** local builds log `WAKE-STROKE ... since catch N` and `WAKE-SHOT` (all three shooters).
  `game-perf` carries `catchDelayMs`. A session of 20+ strokes ends with a forced **`pulse-trace`**
  event: the last two minutes of raw pulse counts, to the laptop only, never from the demo rower. It is
  there because every number above came from a simulated paddle: **tune `DriveSense` on those traces.**
- Known weak spots: the first stroke of a change of effort is judged mostly on the ones before it (demo
  surge 1.7x read 1.23, 0.91, 1.53...), and the first 2-3 strokes after a full stop read ~0.7.

- **A fallback that fires on the stroke count must check `!pulling()`.** A stroke is now heard before its
  own shot, so "nothing fired lately, use the count" fired a second one: STARSHIP, SPACE and FIRE BRIGADE
  double-shot the first stroke after any rest over 8 s. **DUNGEON had been swinging twice on most strokes
  since 3.29** (its limit was 1.8 s, less than a stroke at 25 spm); one swing is what its monsters and
  its 14,000 HP boss were sized for. DUNGEON also hit with the *previous* stroke's power until now.
- **Do not time anything while the Mac is busy.** With another session rendering (load 80-200) strokes
  read 0.6-1.2 s late and shots went missing. Check `sysctl -n vm.loadavg` first (under ~20 is fine)
  and run a control game beside every comparison.

### Two wrong scales that hid effort from every game

- **Stroke power was in the wrong watts.** `Stroke.averagePowerW` used the load-scale calibration. On
  this tablet that reads 3.1x the monitor (338 W against 108.6 W on 2026-12-13, with a pace that implies
  ~135 W), so every stroke looked enormous and pulling harder changed nothing. It is now in the
  **monitor's watts**, the scale of the profile and every other figure; the calibrated one is
  `measuredPowerW`, shown only in CALIBRATE. **`workJoules`, and so KCAL, WORK and the gist's `workKJ`
  and `kcalEstimate`, still use the calibration** and are probably 2.5-3x too high until the rower
  repeats or clears the force step. That is their calibration: do not clear it for them.
- **The saved profile was stuck at 59 W typical** for someone who rows at 105 (it was 41.5 on
  2026-12-05; how it got there is not known), and it moves a few percent a session.
  `RowerProfile.trueUp` compares it with the last six logged rows at load and rescales it when it is
  more than 30% out (59 -> 86/105/132). Together these make the games harder than they were in 3.36:
  a normal stroke is now 1.0, not capped at the top.

### The 3.37 redraws: SPACE, and STARSHIP chapter 5

Looks only; both gameplay paths were checked unchanged (`space/game.js` byte-identical; chapter 5 replayed
old against new, 1,278 values equal).

- **SPACE:** new raiders, gunship and fighter with baked occlusion, a filament nebula, a flat banded ring,
  cratered rocks kept out of the target zone, kills that break into charred, glowing pieces. **The full
  texture bake runs in two Web Workers** (Blob URL, main thread as fallback): 0 ms on the main thread
  against 16.6 s on the emulator. `perf` says `bakeby=worker|main`. Tablet unverified. Cut first:
  `buildRocks`, kill smoke and fireballs (13 / 22), damage smoke, second shock ring, hull chunks 40 -> 20,
  `SKY_FULL` 512 -> 256.
- **Judge hulls at scale 0.5, upscaled.** At full size the first plating looked fine; at the size the
  tablet draws it was pixel camouflage. Big plates, little contrast, dark seams, nothing under ~3 px.
- **STARSHIP chapter 5 (`StarshipWormhole`):** a tunnel of streaming plasma in place of the hoops, drawn as
  bitmap meshes and sprites, baked on a background thread. Paths per frame 37 -> 15, round-cap lines
  167 -> 4, but fill 2.0 -> 2.8 screens (5.4 at worst, as the iris passes). Emulator total p50 36 -> 32 ms
  with ZOMBIE RUN level at 57. On the tablet watch `swap90`. Cut first: shock fronts 5 -> 2, ribbons
  10 -> 5, second far-end sprite, engine glows, ship light overlay, iris crust, wall rows 20 -> 14.

## SPACE: a real-3D dogfight on trial (3.36.0)

The rower saw a coworker's three.js space dogfight (detailed AI-generated GLB ships, ~58 MB of
models, drawn at 3200x1800) and asked for "something like this on my rower". **Ours is original** -
no name, ships or art from that game. The open question is whether this tablet can carry real 3D
at a sharp resolution. It shipped in 3.36.0/3.36.1 as a test opened only from the diagnostics drawer
("SPACE (3D test)"), and the rower rowed a whole morning without finding it - telemetry showed no
`space-opened` at all. **3.36.2 made it a home card** (second row, NEW pill, popup text in `GameInfo`,
preview clip and flipbook, an attract hook) and removed the drawer button: a feature nobody can find
is a missing feature. It is still on trial: if the tablet's `perf` p50 is over ~33 ms at the 0.5
floor, the fallback is pre-rendered sprites (render the ships from many angles on the Mac).

- Page: `app/src/main/assets/space/` - `gl.js` (a copy of Coast Flight's renderer plus space
  shaders; Coast Flight's own copy is untouched), `bake.js` (nebula cube, planet, panels, atlas -
  quick bake at boot, full bake in slices: ~13 s of script on the emulator), `ships.js` (every
  model behind `Ships.get/define` so the rower's AI-generated GLBs can replace them later - no
  loader yet), `scene.js`, `game.js`, `space.js`, `space.html`. Chrome-70 safe; run scan70.
- `SpaceGame extends GameView`, built like `CoastFlightGame` (WebView over the GameView, feed via
  `window.wakeFeed`, public static `Bridge`, network refused). Drive detection is FIRE BRIGADE's
  `stepDrive`/`shotK`/`liveK`; each shot is pushed to the page at once with its k (local builds log
  `WAKE-SHOT`). The page reloads on every visit and unloads 0.6 s after leaving, to free GPU memory.
- Play: three strokes launch, every drive fires (k >= 1.25 heavy), the coasted speed closes on the
  target, waves get better, shields recharge while you row, no game over (shields down = limp at
  72%), every 4th wave a gunship whose shield needs a 10 s surge. Records `space.best` (wave),
  `space.kills` (lifetime).
- Forced `space` events: `engine`, `scale` (adaptive resolution 0.7 start, 0.5 floor, 1.0 cap),
  `perf` every 60 s (p50/p90/jank/js/scale/draws/tris), page errors. **Read `perf` from the tablet
  before anything else.** Emulator (swiftshader, ranking only): p50 17 / p90 33 ms at scale 0.6,
  10-14 draws, 18-21k triangles.
- **WebGL1 cannot sample a non-power-of-two texture with REPEAT or mipmaps - it draws black, and
  the only sign is a `not renderable` line in logcat.** The quick planet texture was 192x96 with
  REPEAT; now 256x128. Grep logcat for it after any texture change.
- Launch: `--ez demo true --es screen SPACE` (or `--es game "'SPACE'"`, since it is a home card).
  Card line `SpaceGame.cardLine` ("WAVE n"), shown only once `space.best` exists.
- **3.36.1, two review rounds from film:**
  - Every drive is twin bolts from the wing guns, with a muzzle flash, a camera kick and an impact flash. Heavy shots are gold, crits pink.
  - Callouts are words (GRAZE / HIT / HEAVY / CRIT / KILL xN), placed in one pass.
  - Raiders are drawn 3.4x size and fight mostly at 60-150 m.
  - The chase camera keeps the target bracket below the top HUD and above the fighter. It backs off and never climbs.
  - Engine glows are capped sprites over a dark nozzle (a lit orange cap read as a flat plate), and trails are short flickering exhaust.
  - Kill smoke is capped at 150 px and fades near the camera.
  - The route is an 8 km loop past the lava limb, the ring and the station, so a set piece is behind the target about 70% of the time.
  - Emulator unchanged at p50 17 / p90 33 ms at 0.6.
- **3.36.4, a drive with nothing to shoot boosts instead** (the rower: "rather than shooting if no
  enemies, have it boost in propulsion"). They had hit it in SPACE: eight waves in 2:16, each followed
  by a 5 s wait, and every wave spawning 20 m beyond gun range.
  - `Game.fire(k)` fires only with a live target in range (160 m, 190 heavy); otherwise `boost(k,
    range)` adds up to 150 m/s x k, bleeding off over `BOOST_TAU` 1 s. A stroke does one or the other,
    never both (checked by sampling `hud.shots` / `hud.boosts`). It still sets `input.k` and
    `lastShotT`, so the gunship surge and shields are unchanged.
  - The gap between waves is a **distance** (`NEXT_WAVE_M` 800), not a timer, so boosting brings the
    next wave sooner; it always closes at 90 m/s or more. Chasing, a boost is trimmed to arrive at 115 m.
  - Look (`player.burn`): long plumes, a shock ring, wider view, and `drawRush`'s 40 tapered streaks.
    **Streak width depends on the atlas cell:** STREAK and SPARK are mostly soft falloff and draw as
    hairlines; use TRAIL for a line that must read at half resolution. Cut first: RUSH 40 -> 20.
- **First tablet `perf` (2026-12-13, 3.36.3): page p50 24 ms (~40 fps), p90 40-48 ms**, jank 44% in the
  first minute then ~31%, js 4 ms, 8-14 draws, 10-20k triangles. It fell to the 0.5 resolution floor
  within 11 s and stayed there. Under the 33 ms cut-off, so real 3D stays, but at half resolution.
- **Kill the agent's headless Chrome when a page harness finishes.** One left running at 426% CPU doubled
  the emulator's frame times and nearly read as a regression. `pgrep -fl chrome-prof` before measuring.
- Cut first if the tablet stutters: the resolution cap (stop scaling past 0.8), dust and sun
  ghosts, raider trails and particles, station greebles / windows / floodlights / ring, planet
  sphere 80x44 -> 48x28 and stars 3600 -> 2000, shield bubble, sky bake 256 -> 128 and planet
  1024 -> 512, the three-sprite engine glow -> one.

## The lineup cut, and FIRE BRIGADE (3.35.0)

The rower asked to "remove some of the apps" and for new games; a review page (rowing minutes per
screen from the tablet's telemetry, Sep 12-20 and Dec 5-8) proposed the cuts and they said "do the
cuts and build fire brigade". The review lives in the gitignored `server/data/lineup/`.

- **Cut from home, SHUFFLE and the attract screen:** ROCKET LAUNCH (2.8 min rowed), MEGA PULL (18 s),
  CREW BOAT (12 s), REGATTA (6 s), NIGHT GRID (not opened since Sep 20, slowest to draw), TUG OF WAR
  (left open 50 min, rowed 4; 39 fps and 43% late frames on the tablet). Their code, records, ghosts,
  preview clips and flipbooks stay; one `gridCard` line brings a card back. The shuffle makers and
  `SHUFFLE_TITLES` keep their indices - only `SHUFFLE_DECK_GAMES` stopped dealing them.
- **HEAD RACE is RACE's PACK mode:** a `MODE: DUEL` / `MODE: PACK` chip swaps `openRace()` and
  `openHeadRace()` (both titled RACE), like CANYON's FLY/DRIVE. SHUFFLE still deals HEAD RACE by name.
  CONTINUE maps a saved `last.game` of HEAD RACE to RACE and offers nothing for a cut card.
- Home was 16 cards, a 4 x 4 grid; SPACE (3.36.2) made it 17, which the grid lays out 5 x 4 by itself.
  Watch list for the next review: WAVE RIDER, ROW RUNNER, DUNGEON.
- `tools/record-previews.sh` no longer lists the cut cards (`--es game` only opens home cards).

**FIRE BRIGADE** (`FireBrigadeGame`, art baked in `FireBrigadeArt`): a night street, a burning
building, a ladder truck's water cannon. Built on Starship's template - `stepDrive`/`liveK` are
Starship's - so every drive fires the hose at mid-drive and k (this stroke over typical) sets how
high the jet reaches; the cannon aims itself at the worst fire in reach. Residents wait at windows
on a countdown (saved into the net, or lifted off the roof by helicopter - nobody is ever lost); a
building with every fire out is SAVED and the camera moves to the next, taller one (eight invented
buildings, MAPLE COURT to SUMMIT TOWER, then they loop harder). No game over.
- Records `fire.best` (most residents netted in one visit; the card line) and `fire.buildings`
  (lifetime). Scoring counts when the water lands, never when an animation ends.
- Automation: `--es game "'FIRE BRIGADE'" --ei chapter N --ef progress 0.4` = `debugJump(building,
  progress)` (0-based building, part burnt).
- Balance was modelled in Python before it was played (the agent's `firesim/sim.py`, scratch): a
  steady typical rower saves every building in 37-116 s; resting loses nothing in ten minutes.
- **Three review rounds from film**, each catching what the agent could not see: the jet was a
  string of beads (now a solid rope of opaque capsule sprites with a mist sheath, building through
  the drive so water shows ~60% of the stroke); the facade bitmap painted night shading over the sky
  above the roof (a dark box); the fire lit nothing (firelight now falls on the street, truck, crew,
  neighbours and smoke and fades as you win); glass towers (SKYREACH, SUMMIT) were black slabs
  because they were night-shaded like brick, and concrete (HARBOURVIEW) went to haze for the same
  reason; twenty fires were one flame stamped twenty times (burning neighbours on a floor now merge
  into one fire mass, sized by age, with a scorch streak).
- **Drive detection differs from Starship's on purpose.** Starship re-arms only when `strokePhase()`
  drops below 0.25; at 31 spm the recovery bottoms out at 0.16-0.25, so in simulation it fired 2
  shots in 6 surge strokes. Fire Brigade re-arms on any rise off the phase's running minimum (6 of
  6), and after three strokes reads k from per-stroke power times the mid-drive paddle-speed ratio,
  so a sustained surge reads as big. Starship took both in 3.35.1.
- **LOD by windows alight** (0-6 / 7-11 / 12-17 / 18+): tongues per window 2.0/1.6/1.2/0.9, column
  smoke puffs 56/44/34/26, embers 1.0/0.6/0.4/0.28. The roof plume and big firelight are never cut.
- Emulator proxy (total-frame p50 / p90, same run): SUMMIT at 40% burnt 10/16-17 ms, MAPLE 10/16,
  ZOMBIE RUN 10-11/16-17 - the worst building matches Zombie Run (21 fps on the tablet), so that is
  the number to watch in `perf-report.py`. **Cut first, in order:** LOD thresholds 6/11/17 ->
  4/8/12, plume size 440 -> 300 and slots 16 -> 12, column puffs per level, embers, in-room flames,
  the four foreground firelight sprites, neighbour-wall and smoke-belly glows, the jet's mist sheath
  and splash-back fans, spray drops 90 -> 60, the between-stroke dribble, scorch streaks, roofline.
- Shop signs are lettered into each baked backdrop at the first clear spot (away from lamp posts,
  crowd and net crew), so they are absent during the 2.6 s pan between buildings.
- SHUFFLE's home card now plays a montage of the ALL deck's games (`shuffleMontageTitles()`), not
  every `SHUFFLE_TITLES` entry - it was still showing the cut cards. FIRE BRIGADE has an attract hook.

## The attract screen: ten idle minutes on home (3.34.0)

The rower: "when dashboard has been idle of about 10min, switch to a mode where it is attempt to get
a user to row... words that inspire... demo of a game, then words, then show a game. cycle between
them... fun, exciting, animations". "Dashboard" here is WAKE's **home screen**, not the laptop page.

- **Trigger** (`maybeStartAttract`, once a second from the tile animator): WAKE in front, on home,
  drawer closed, and 10 minutes since the last touch anywhere (`dispatchTouchEvent`) and the last
  stroke (`noteRowerActivity`: the pulse meter's catch, or the S4 counter). Any other screen,
  `onStop`, a touch or a stroke ends it. It is an overlay above home and any popup, under the camera
  button and drawer, so dismissing it leaves home exactly as it was; the flipbooks and icons pause
  under it.
- **Leaving:** a stroke slams LET'S GO! and fades to home (the stroke has already started a
  session); a tap on a playing clip opens that game's popup (`cardFrames.get(title).performClick()`);
  any other tap fades straight to home.
- **`AttractScript`** (pure Java, `AttractScriptTest`) picks the scenes: an 8-scene, ~85 s cycle -
  a personal line, a game, a hook line that sets up the next game ("THE ZOMBIES ARE GAINING" before
  ZOMBIE RUN), a game, a plain line, a game, the household board, a game. Personal lines come from
  each rower's own records in turn (streak, minutes today / this week, days since the last row,
  lifetime km as marathons / Everests / track laps, level). The board shows every rower's minutes
  this week, or **last week's on a Monday before anyone has rowed**. Every line is original;
  head lines are markup (`" / "` line break, `*` accent word). Keep hooks true to the games.
- **`AttractMode`** draws it: three baked half-res backdrops (DAWN water and sun with a sculler,
  NIGHT neon grid, BURST rays/confetti/bokeh tinted per scene), every big word a bitmap baked when
  its scene starts (outline, gradient, a pulsing blurred glow on accent words, a white flash as it
  lands, a sheen), splash particles and a shake per word, a wave curtain with WAKE riding it between
  scenes, and the game clips from `assets/previews/` in a GamePreviewView at ~1.7x (soft, fine from
  the seat - no new assets, the APK did not grow). Redraws at ~30 fps. The sculler in it rows the
  right way: blade buried and moving toward the stern on the drive.
- **The household's names show on this screen.** Never publish an attract screenshot to
  `docs/screenshots` or anywhere public.
- Forced events `attract-started` (`idleSeconds`, `rowers`, `games`) and `attract-ended`
  (`reason`: stroke / touch / play / screen / leave, `seconds`).
- **Testing (local builds):** `--es screen ATTRACT` opens it at once; `--ei attractIdle 15` shortens
  the real idle wait to 15 s. Don't pass `--ez demo true` with either - the demo rower's strokes
  end it immediately (which is the stroke test: start it, then `am start` without `-S` with
  `--ez demo true`).
- Emulator proxy: total-frame p50 27 ms against Zombie Run's 42 ms on the same run. **Cut first if
  the tablet stutters:** confetti 48 -> 24, the bokeh glows, the rotating rays, the night grid's
  glow pass, the word sheen, then the frame cap 30 -> 24 fps (`FRAME_NS`).

## COMICS: a comic you read by rowing (3.31.0)

The rower's idea: "a comic book. Like a four square. Each row lights up the next box then goes to
the next scene. Gauges and stats are still there", then "comic selection which pops up... various
stories... and also news summary articles. Which you will generate." The full spec, issue format
and vocabulary are in [COMICS.md](COMICS.md) - read it before writing an issue or touching the art.

- **Play:** a shelf pops up (3 strokes open the glowing cover, or tap one), a cover, then a 2x2
  page under the vitals strip. The current box lights as pencil; strokes 1-3 wipe the ink, 4-5
  wipe the colour, then caption, bubbles and SFX slide in one per stroke (SFX size follows that
  stroke's watts). The next box lights once the box is drawn, read time (0.45 s a word, 2.5-14 s)
  has passed and ~22 s of the rower's typical speed has been rowed. Resting holds the story.
- **Every stroke slides something (3.33, "every row see some sort of slider thing happen").**
  Once a box is drawn, each stroke slides a cover off the NEXT box (yellow handle, a notch per
  stroke) to exactly `min(read, row)` of that real gate - `gateNow()` in `ComicGame` - so the
  last notch lands as the box lights. Never let the curtain run ahead of the gate: it is the
  instrument for "how far to the next box", the decay rule's cousin. After box 4 it uncovers a
  next-page card in box 1's slot; the shelf cover lifts a notch per stroke; the end card fills five.
- **THE DAILY (3.33):** kind `daily`, id `daily-YYYY-MM-DD`, one category per box (WORLD, LOCAL,
  TECH, AI, AVIATION + spares), four different ones a page, fixed colours in
  `ComicVocab.CATEGORY_COLOURS` - full rules in COMICS.md. Reading one to the end collects it
  (stamp on the end card, `comics.dailies` in RECORDS); the shelf's left column shows today's
  paper on the Pacific date and a 14-day collected / ready / missed strip. The laptop offers
  dailies from the last 30 days; the tablet prunes downloads older than 45 days on its own clock.
  **The scheduled task that wrote them (`wake-daily-news-comic`) was paused on 2026-12-17 at the
  rower's request** - not deleted; switch it back on only if they ask. With no new issues the shelf's
  day strip fills with misses and the existing dailies age out of the shelf after 30 days.
- **Effort changes the story:** a panel may carry `fast` / `easy` versions, picked by the average
  watts of the strokes rowed into the box before it (>= 1.1x typical, <= 0.85x). The strip warns
  ("PULL HARD INTO THE NEXT BOX") and the drawn box is tagged POWER PANEL / EASY PANEL.
- **Art is code, not images.** Issues are JSON; panels are drawn from a fixed vocabulary
  (`ComicVocab`) by pure-Java renderers - `ComicScenes`, `ComicCast`, `ComicProps`, `ComicIcons`,
  lettered by `ComicLetters` - through the `ComicPen` interface. Each panel is drawn three times
  (PENCIL, INK, COLOUR) by `ComicInk`'s mode, so geometry randomness must come only from
  `ink.rand()` (seeded per panel) or the passes stop lining up.
- **Baked, never drawn per frame.** `AndroidComicPen` draws into Bitmaps on one background
  thread; the frame only blits them and fades a wipe. This is the GPU-bound tablet's answer to
  path-heavy art: the paths cost CPU once, off the UI thread. Finished boxes drop their pencil
  and ink layers. Covers and pages are baked ahead (next box, next page's first box).
- **Review art on the Mac, not the emulator:** `tools/comicart/run.sh` compiles the pure files
  with a Java2D pen and writes PNG sheets (`validate`, `issue FILE OUT`, `scenes`, `cast`,
  `props`, `icons`, `letters`). It prints `slow` for any pass over 120 ms - too slow for the
  tablet's CPU. `COMICART_WORK=<dir>` swaps in private copies of Comic*.java.
- **Delivery without a rebuild:** issues ship in `app/src/main/assets/comics/` and the laptop
  serves `server/comics/*.json` (plus the assets) at `/api/comics`, by sha1. On laptop discovery
  the tablet fetches anything new into `files/comics/` (a download wins over an asset with the
  same id), validates it first, and sends a forced `comic-sync` event (`ok`, `fetched`,
  `unchanged`, `rejected`). It also syncs from the saved address when the UDP broadcast gets no
  reply (the emulator never hears one), and retries once after 20 s if the first connect fails.
  **Drop a new issue into `server/comics/`, validate it with `run.sh validate`, and the tablet
  has it next launch.** Verified on the emulator: `fetched 1, unchanged 3`, shelf showed it.
- **The rower asks for more:** WANT MORE? chips on the shelf (SPACE, MYSTERY, COMEDY, MONSTERS,
  SPORTS, NEWS) send a forced `comic-request` event, once per kind per day, logged by the
  dashboard to `server/data/comic-requests.jsonl` - never from the demo rower (`sim`) or an
  emulator device, so testing cannot fill the rower's wish list. `node server/comics.js` lists issues and
  requests. Writing those issues is the agent's job - that is the point of the feature.
- **Content rules:** stories original (genre homage only, check likeness not just names); news
  written in our own words, neutral, every source listed, no real person drawn (the validator
  rejects a `person` cast in a news issue). The shelf shows at most the two newest news issues.
- **Keys:** `comic.<id>.page/.panel/.vars/.seen/.done` (hidden from RECORDS), `comic.req.<kind>`,
  and the records `comics.panels` (boxes read, the home card's line), `comics.issues` and
  `comics.dailies` (different dailies collected; the dates come from `comic.daily-*.done`).
- **Automation:** `--es game "'COMICS'" --es comic <id> [--ei chapter <page>]` opens an issue
  straight from launch (page 0-based; omit it to resume the saved place).
- **Cut first if the tablet stutters:** the selected cover's glow on the shelf, the page-turn
  rotation (slide only), the unlit box's pencil tease, the ink-wipe edge line, prebaking the
  next page (bake on demand instead); since 3.33 also the curtain's motion streaks and handle
  shadow, the colour-wipe edge glow, the letter slides' clipRect (pop in place), the lit-box
  border flash and the end card's day-strip pulse. Bake time is CPU on a background thread and does not touch
  the frame rate; if a box lights late, cut `dots` halftone and hatching in the scenes first.

## GAUGES rework (3.30.0)

The rower asked to "make the gauges more awesome". One agent, two film-and-review rounds, visual
only: the needle and wheel physics blocks in `GaugeView` / `PaddleView` were diffed byte-identical.

- `GaugeDrive` (new): one drive/catch signal from the paddle pulses, fed by `StrokeShapeView`, so
  the dials, wheel and bars flare on the same stroke.
- Dials are cards (~165 px radius at 1920x1080, was ~115) with faces baked to a bitmap per size, a
  zone band from `RowerProfile` p10/p50/p90 with a notch at typical, a peak wedge that falls under
  gravity (never held - the decay rule), a faint run arc between needle and peak, and a catch
  ripple. The wheel has a baked tank and impeller, motion-blur copies and an RPM ring out of 220.
- Bars are segmented LEDs with a falling peak tick; connection line and DIAGNOSTICS moved into a
  footer that is now the coach dock's reserved slot.
- Emulator proxy: issue p50 5.4-5.6 ms against 5.7 before, total p50 unchanged within noise.
- Cut first if the tablet stutters: run arc and drive glow under each dial, ambient glows behind
  dials and wheel, the impeller's trailing copies and swirl arcs, catch ripple and tip glow, bar
  edge glows, stroke-shape gradient fill, sparkline head glows.
- `gaugeCell` and `cardLabel` in MainActivity are probably dead now.

## "Always behind my row": games now run on the paddle, not the monitor (3.29.0)

After a 15-minute session the rower said every game felt "a little behind my row". Two causes, both
measured from the code path, both fixed in `GameView` / `BoatSpeedModel` so every game gets it:

- **Speed came from `14A`**, the monitor's average speed, which refreshes about every 2.7 s. The
  boat on screen was a running average of the last few strokes. Now `GameView.onStatus` feeds
  `BoatSpeedModel.setMeasured(meter.speedMps)` whenever the pulse meter has a pulses-per-metre
  calibration and the flywheel is turning: the paddle's own rate, updated every 100 ms bin.
  `step()` follows it with a 0.12 s time constant while it is fresh (400 ms) and falls back to the
  coast model when pulses stop, so **the decay rule still holds** - the run of the boat between
  strokes is now the real paddle slowing, not a model of it. Pinned by
  `BoatSpeedModelTest.followsThePaddleMeasurement`.
- **`onStroke` came from the stroke counter (`140`)**, polled about once a second and counted by
  the monitor late in the stroke - up to ~1 s after the catch. `GameView.trackStrokes` now fires
  `onStroke` from `meter.strokes`, which increments at the **catch** the pulse meter detects, with
  that stroke's measured average power. The S4 counter is the referee: a meter stroke only counts
  if it keeps the game within one stroke of the counter, and if the counter gets ahead the missing
  strokes are paid 0.8 s later (at most three at once), so a stroke is never lost or doubled.
  Verified on the emulator with `WAKE-STROKE` logs (local builds only): meter #8..#24, the counter
  equal or one behind, no catch-ups and no doubles.
- `strokePhase()` was already pulse-driven; with these two the whole game moves with the body.

## The tablet is GPU-bound (3.29.0, first real perf data)

`tools/perf-report.py` on the rower's 3.28 rows: Zombie Run 21.5 fps with **render p50 2 ms** and
gaps of 46 ms. The Java side is idle; the renderer is the wall. On HWUI (API 28), large
anti-aliased, concave or stroked `Path`s are rasterised in **software on the render thread** and
uploaded as textures every frame they change; `clipPath` makes masks; stacked full-screen fills
spend fill rate. What works: bake static or slow layers into a `Bitmap` once and blit it, use
sprites (Fx.glow is now one shared 128 px sprite), keep draws around 300 a frame, no `saveLayer`,
blur, shadow layers or xfermodes, and `getWindow().setBackgroundDrawable(null)` (done in
`onCreate`) so the window does not paint a full-screen background under the game.

- **`FrameStats`** (new) hooks `Window.addOnFrameMetricsAvailableListener` (API 24+) and adds
  `issueP50/P90` (COMMAND_ISSUE: the render thread turning the recording into GPU commands - high
  for path-heavy games), `swapP50/P90` (waiting on the GPU - high with low issue means fill rate)
  and `totalP50/P90` to every `game-perf` event. Armed in `showGame`, read in `publishGamePerf`.
  `perf-report.py` shows `issue90` and `swap90` columns.
- **Emulator proxy:** `dumpsys gfxinfo <pkg> framestats` total-frame p50 ranks games the same way
  the tablet does, even though the absolute numbers are swiftshader's. Compare a game with itself
  or with Zombie Run, never with 16 ms.
- The 3.29 perf pass sent one agent per game group (river bank + Tug + Crew + Night Grid, Canyon
  FLY/DRIVE, river water and boats, River Explorer, Skyline + Coach + Mega Pull, Wave Rider, Zombie
  Run). Results and cut-first lists are in the 3.29.0 commit message.
- Measured on the emulator proxy, 3.28 then 3.29 back to back (total frame p50): Head Race, Race,
  Crew Boat, River, Coach and Wave Rider roughly halved (131 -> 65, 151 -> 78, 136 -> 69, 88 -> 44,
  78 -> 41, 131 -> 61 ms); Regatta -45%, Mega Pull -35%, Tug -34%, Zombie Run -21%, Canyon -16%;
  **Night Grid and Skyline barely moved (-6%)** and Night Grid is now the slowest at 93 ms - cut
  there first. Rocket Launch, untouched, read 38 -> 39 ms, which is what makes the run comparable.
  **Run the controls every time:** the first baseline was taken while an agent ran headless Chrome
  and every number, controls included, came out ~1.5x high. A sample can also land on a near-empty
  frame (3.28 Row Runner recorded 0.9 ms once and 19.8 ms the run before) - re-run an outlier.

## Story campaigns: STARSHIP and DUNGEON (3.29.0)

The rower loves two book series and asked for themed games "like a story, you row like 5-10 min
then the story changes to another scene which you are in". **Both are original** - genre homage
only, no names, characters, species, ships, places, catchphrases or plots from any book, because the
public APK is on GitHub Pages. A review round renamed the first AI and redrew it because it looked
too much like a well-known character; keep checking for likeness, not just names.

- **STARSHIP** (`StarshipGame` + `Starship*`): row a stolen alien warship home while WEDGE, an
  impossibly old brass doorstop that turned out to be awake, narrates. Six chapters: THE DOORSTOP
  5:00, WAKE THE BEAST 6:00, THE GRAVEL RUN 7:00, QUIET AS A MOUSE 7:00, THE CLOSING THROAT 6:00, THE
  LAST JUMP 8:00. Record `starship.best` (RENOWN), `starship.runs`.
- **DUNGEON** (`DungeonGame` + `Dungeon*`): a six-floor dungeon game show hosted by HOSTILE (an old
  TV with a bowtie), with DUFFEL the gym-bag mimic and ROWBERT the hero. THE TUTORIAL 5:00, THE
  SLUDGEWAY 6:00, RATINGS WAR 6:30, LEG DAY 7:00, FLOORFALL 6:00, THE SEASON FINALE 8:00. Record
  `dungeon.best` (fans), `dungeon.runs`.
- Shared rules (spec kept with the 3.29 commit): chapters run on the **rowing clock**, progress
  saved as `<id>.chapter` / `<id>.seconds`, every 30 s and in `onStop`; **no game over** - how well
  you row changes outcomes, score and lines; 1-2 decisions per chapter made with the legs (SURGE for
  ~9-15 s for the bold route, row easy for the safe one); 25+ narration lines a chapter in opaque
  panels that pop with scale; an ~8 s transition card between chapters; NEW GAME+ after the finale.
- Hooks: `debugJump(chapter, fraction)` wired to `--ei chapter N --ef progress 0.3` (with `--es game
  "'STARSHIP'"` or `"'DUNGEON'"`), `static chapterTitles()`, `static cardLine(PersonalBests)` for
  the home card ("CH 3/6", "FLOOR 2/6", "CLEARED x1"). Records hides every `starship.*` /
  `dungeon.*` key except `.best` and `.runs`.
- Measured on the emulator proxy: both ~35 ms total p50 in most chapters against Zombie Run's 81.
- Review lessons, again from filmstrips: a flat dark rectangle you cannot name reads as a rendering
  fault (Starship ch4's slab, Dungeon floor 2's pillar - both became lit, textured objects); a
  full-scene colour wash reads as a bug (Starship ch4's red alarm is now an edge pulse); evenly
  spaced dots read as confetti, not a crowd (Dungeon's arena crowd is baked with jitter); a centre
  panel over a big background title makes the title look struck through.
- **Cards removed to make room:** DAILY ROW and COLLECTOR. Collector still deals in SHUFFLE;
  `DailyRowGame.java` is unreachable but kept, and their records still format in RECORDS.

### 3.33: STARSHIP rebuilt for action, DUNGEON swings

After a real row: "Starship story is boring, needs more action... got boring within seconds" (they
quit after 42 s - the opening was 28 s of dialogue over a parked skiff, then a red ring and a PUSH
bar) and "Dungeon... I want to see his staff or bow swinging as he's knocking away creatures".

- **STARSHIP: every drive fires** (`onFire(k)` at mid-stroke, `k` = that stroke's power over the
  rower's typical, 0.4-2). A typical stroke kills a basic enemy, a weak one wounds, a big one (1.2-1.3x)
  fires twice; kills inside 4.5 s chain. Something is live within 3 s of the doors opening in every
  chapter: ch1 drones, gunships and artillery; ch2 boarders cutting the conduit, zapped from the core;
  ch3 lane rocks and hunters; ch4 sentry searchlights, a DETECTION ring fed by stroke NOISE, a
  SPOTTED sprint; ch5 wall junk and slabs up the tunnel; ch6 fighter waves and missile volleys.
  Narration cut (69 -> 53 beats, lines 4.2-5.8 s, filler every 50-80 s). Save keys, `enter(prog)`,
  `chapterTitles()`, `cardLine()`, `debugJump()` unchanged; no game over; the ending tier still
  comes from challenges won, not score. **Round 2 (3.33.1):** callouts outlined and placed by one
  pass (at most 5, never under the narration panel), targets bracketed with INCOMING! tags, ch1
  drones ~295 px, ch3 rocks 70 -> 230 px, ch5 junk 100 -> 220 px plus WALL slabs, ch6 fighters
  ~290 px and missiles ~190 px with the first fighter inside a second, ch2 brighter. Still seen on
  film: a target's tag can overlap a floating callout for a moment (ch5 CRACKED!/WALL INCOMING!,
  ch6 FLAK!/MISSILES!) - tags are not in the placement pass yet.
- **DUNGEON swing (`DungeonSwing`, visual only):** each catch starts the next move of chop,
  uppercut, chop, front kick; wind-up over strokePhase 0-0.36, contact at 0.50 (exactly when
  `floor.onSwing` already fires), follow-through to 0.64. Knock-back scales from the rower's low to
  ~1.1x their high watts; the smear turns gold at crit (1.15x). The oar shortens and flattens under
  HUD panels and banners. `DungeonMobs`/`DungeonLines`/`DungeonFloor` byte-identical; no scoring line
  changed. Cut first: smear inner band, smear steps 12 -> 8, flash ring/glow, Market thrown props,
  hit speed lines, floor sparks and sewer spray, kick speed lines.

### 3.35.1: STARSHIP fires on every surge stroke

`stepDrive`, `shotK` and `liveK` are now FIRE BRIGADE's, line for line (only the catch differs:
`scene.onCatch()`, visual in every scene). A drive is a rise of 0.05 off the phase's running minimum,
the shot fires 0.47 above that minimum, and a fall of 0.09 off the peak ends the drive. After three
strokes `k` is `heightK` (measured stroke power, 0.65 to the newest) times the mid-drive paddle-speed
ratio cubed, clamped 0.6-1.6. Scoring, save keys, HP and the 1.2/1.25/1.3 double-shot thresholds are
untouched.

- **Measured on the emulator, demo rower, chapter 0, same logging on both builds.** Old: 5 shots in
  6 surge strokes, the catches landing at phase 0.23-0.31 (it fired by luck around the 0.25 line), and
  one stroke dropped while rowing back up after the stop. New: 14 of 14 surge strokes over two cycles,
  one shot each, no gap over 3.2 s outside the scripted stops, none under 1.85 s. The Python model
  (2 of 6) was too pessimistic: trust the emulator count.
- **k, against the demo's true 1.0 / 1.7 / 0.65:** steady median 1.00 old, 1.04 new; surge 1.57 old,
  1.73 new; first easy strokes after the surge 0.99 and 1.37 old (a double bolt for an easy stroke),
  0.64 new. The model's "old reads steady strokes 10% high" did not hold on the emulator.
- **Known overshoot:** for ~4 strokes after a full stop the new `k` reads 1.2-1.7 at a steady pull,
  because the restart strokes' measured power includes spinning the paddle up and the first pull is
  compared with the slow ones before it. A few extra double bolts on restart; FIRE BRIGADE does the
  same. Left alone.
- **To repeat:** local builds log `WAKE-SHOT` on every shot (time, k, trough) next to GameView's
  `WAKE-STROKE`; `adb logcat -v epoch -s WAKE-STROKE WAKE-SHOT` and pair each meter stroke with the
  shots before the next. The pulse meter misses a stroke or two while the paddle spins back up after a
  stop - check those against the S4 `counter` in the same lines before calling a shot spurious.

### 3.36.4: STARSHIP boosts when nothing is near

Same request as SPACE's. `StarshipScene.afterburn()` / `boost` (0..1.3, gone in ~1.2 s) replaces the shot
into the dark in ESCAPE, REACTOR, BELT, STEALTH and WORMHOLE; the "next enemy comes sooner" line each
already had is kept. It is **looks only**: plume, lunge, scroll and streaks, no score. STEALTH's `lunge` is
subtracted where the sentry beams test the ship, and WORMHOLE's junk and throat keep the unboosted flow.
BATTLE always has a cruiser to hit, and BELT nearly always has a rock, so those two almost never boost; on
the demo rower STEALTH boosted 6 of 17 strokes and WORMHOLE 3 of 17. Local builds log `boost k` beside
`shot t` under `WAKE-SHOT`.

## Home cards play a flipbook of the game (3.29.0)

"I want the main dashboard to show little animations of each of the game, capturing what it will
look like." Each card now plays a 16-frame sprite sheet cut from that game's preview clip:
`app/src/main/assets/flipbooks/<id>.jpg` + `.txt` (240x150 frames, 8 fps, ~1.1 MB RAM each, about
22 MB for the grid), drawn by `GameFlipbookView` on the home's shared clock. `tools/make-flipbooks.sh
[ids]` picks the loop with the most motion and the smallest seam from `previews/<id>.mp4`.
**Re-record a game's clip (`tools/record-previews.sh <id>`) and re-run make-flipbooks whenever its
look changes, then rebuild** - both ship inside the APK. The story games record at a chosen chapter
(4th field of the CARDS table) or they would film their prologue card. Card layout: preview on top,
name left, best right; columns are chosen from card count and screen size.

**GAUGES has a flipbook too (3.33.2)**, but not from a preview clip - it opens with no popup, and a
centre crop of the 16:9 instrument wall is either one dial or an unreadable strip. `tools/make-gauges-
flipbook.sh` films the gauges screen under the demo rower, cuts out the three dial cards and the water
panel, stacks them 2x2 and hands the result to `make-flipbooks.sh` via `IN=` (19 frames at 8 fps =
one 2.4 s demo stroke, 300x188, ~2 MB RAM). The crops are pixel positions on the 3.30 layout:
**re-check them against a screenshot and re-run the script whenever the gauges screen changes.**
Keep it at 8 fps - the home's single flipbook clock ticks at the fastest sheet's rate.

## Bigger header, a Pacific clock, and sessions that explain themselves (3.29.0)

- After a 15-minute row: "the top panel of buttons and status need to be larger, and put a clock at
  the top, PST". Every header chip went 12sp -> 16sp with 16/11 dp padding (`chip()`), the game
  title 15 -> 21sp, back 13 -> 19sp, the home title 24 -> 30sp. `pacificClock(sp)` is a `TextClock`
  pinned to `America/Los_Angeles` with format `h:mm a zz` - **`zz`, not `z`**: Android's
  `DateFormat` prints a single `z` as an offset ("-0800"), two as the short name ("PST"/"PDT").
  It is on the home header (centred), every game header and the gauges header. Header crops in
  `record-previews.sh` / film scripts moved down 13 px with it.
- "Confused when I end sessions vs return to home": HOME never ended a session, but nothing said
  so. The home now shows a green banner while one runs ("SESSION RUNNING 12:34 · 2,140 m · 3 games
  - pick any game, it keeps counting") with its own END & SAVE; the chip reads as a status ("●
  SESSION 12:34 · END"); ending asks "Finished rowing for now?" and says HOME keeps it running.

## Head steering with the camera? Asked, not built (3.29.0)

The rower wondered about using their head as a left/right joystick ("or that might suck"). The
fastest test that could kill it: does the tablet even have a usable front camera? `device-
capabilities` now carries `cameraFront` and a `cameras` array (facing, hardware level, sensor size,
face-detect modes, max faces, fps ranges) read from `CameraManager` characteristics - **no
permission, nothing opened, no frame captured**. Read it from the next session's capture before
designing anything. If it exists, Camera2's hardware face detection (`STATISTICS_FACE_DETECT_MODE_
SIMPLE`) gives face rectangles with no image processing in the app; frames must never leave the
tablet. The handle tilt sensor already gives steering if the camera is a dead end.

**Answer, from the first 3.29 session (2026-12-05):** one camera, front-facing, 1600x1200,
hardware level LIMITED, 15-30 fps, face-detect modes `[0]` (OFF only) and `maxFaces 0`. **There is
no hardware face detection**, so the cheap path is dead. Head steering would need face tracking in
software on camera frames (a bundled detector, or a crude bright-blob centroid) - a real
permission, a CPU cost on a GPU-bound tablet, and frames that must never leave it. Not started.

## Frame timing from the tablet (3.28.0)

Smoothness on the tablet was the one thing every pass since 3.25 listed as unverified. Every
`GameView` now keeps two 101-bucket millisecond histograms - the gap between frames, and the time
spent inside `render()` - skipping the first 2 s and any gap over 250 ms (pauses, popups). When a
game closes (`showScreen`) or the app exits, MainActivity sends a **forced** `game-perf` event, so
it arrives with streaming off, provided the laptop dashboard is running:

```sh
python3 tools/perf-report.py            # tablet only, worst game first; --all-devices adds the emulator
```

- **Read the gap, not the render time.** With hardware acceleration `render()` only *records* draw
  calls; the GPU rasterises them later, off that clock, so render reads 0-2 ms even when frames are
  slow. High gaps with low render = the draw is too heavy for the GPU (paths, glows, layers). High
  render = CPU work in the game.
- Jank = a gap over 25 ms (missed a 60 Hz slot). Under ~5% feels smooth. The emulator reads ~100%
  at 28 fps (swiftshader) - meaningless; that is why the report skips `sdk_gphone` by default.
- When a game reports badly, cut from the "cut first" lists in the 3.25 / 3.26 / 3.27 commits.
- Visits under 120 frames send nothing.

## STRONGER: is the rower getting stronger? (3.28.0)

A home tile (right of the streak) and a full screen (`StrengthView`, `--es screen STRENGTH`, or
`STRENGTH_SAMPLE` for four months of generated rows labelled SAMPLE DATA). All the maths is in
`StrengthStats` (pure Java, `StrengthStatsTest`), fed from `SessionLog` - on the tablet, laptop not
needed. The rules, chosen so it can never flatter:

- Counts rows of **3+ minutes** of rowing; shorter ones only add to minutes-per-week.
- **Typical power** = minutes-weighted median of each row's average watts.
- **Baseline** = the first 30 days of counted rows; **recent** = the last 30 days after it. Each
  must have 3+ rows and 30+ minutes or no change is shown (`BUILDING_BASELINE`,
  `WAITING_FOR_RECENT`). Within 2% either way reads HOLDING, and a decline is shown as a decline.
- Best 4 min comes from the stored 30 s watts series. Pace is the same median on split.
- **Demo-rower rows never count**: the recorder marks them (`"sim":1` in the session log). Rows
  saved before 3.28 carry no flag, so the emulator's old demo rows DO show on STRENGTH there - use
  `STRENGTH_SAMPLE`. The tablet never ran the demo rower.
- The session-end card gains one line ("Today 134 W - 4% above your September typical") once a
  baseline exists.

## The shared river, redrawn (3.28.0)

`RiverRenderer` and `RiverScenery` feed seven games (Head Race, Regatta, Race, Collector, Crew Boat,
Tug of War's bank, Wave Rider's shore), so one rewrite lifted all of them. No caller changed apart
from one line in `PaceBoatGame` and the label draw order in Head Race and Regatta.

- **The water moves at the boat's true speed.** The old ripple rows ran at 0.35-1.2x by depth, so
  the water and the buoys disagreed. Now swell, ~400 ripple dashes, gust patches, foam and puddles
  all stream at `advance` speed.
- **Per-boat memory without a boat id.** `drawBoat` gets no id, so the renderer matches each call to
  one of 12 slots by colour, length, ghost flag and nearest position. That tells drive from recovery,
  which the stroke value alone cannot. This fixed a real bug: blades stayed buried on the recovery,
  which is backing the boat down.
- **The sculler rows**: legs, then back, then arms, about 50 px of head travel on a 156 px boat.
- **Crowd from a picture sheet** (12 people x 3 poses, built once): about 100 people in about 100
  picture draws instead of about 500 shapes. They cheer with `cheer`, and a wave runs along the bank.
- **`setGameDrawsWakes(true)`** for a game that draws its own wakes, puddles and bow wave. Race does,
  and without it they doubled into grey smoke.
- **Review caught, again from frames:** the first wake was a string of identical beads (a necklace,
  not foam) and brighter than the boats. It is now a tapered band with sparse irregular flecks,
  length growing with speed squared. Rings everywhere (fish, puddle, buoy, duck) read as rain on a
  pond; cut to a third and made faint. Labels must draw **after every boat**, or a later boat's wake
  paints over an earlier boat's label.
- Draw calls: ~850 on Head Race with four boats. Cut first if the tablet stutters: puddle eddy arcs,
  marquee scallops, buoy rings and reflections, ripple rows 14 -> 10, foam clumps, crowd colour
  streaks in the reflection.

## The 3.27.0 pass: six more games, and a home screen that explains itself

Picked by real rowing time on the tablet (rowing-status samples with watts > 0, per screen), after
the 3.26 five: Canyon FLY 1401, Canyon DRIVE 1251, Night Grid 1179, Race 1042, Wave Rider 996, Tug
of War 938. Same loop as 3.26 - film, one agent per game, film again, send back. Motion scores
(game area, baseline -> final): Tug 0.43 -> 2.30, Night Grid 1.38 -> 3.51, Drive 2.18 -> 6.30,
Wave 2.53 -> 3.47, Race 4.17 -> 10.64, Fly 7.36 -> 6.41 (Fly's baseline was all scrolling).

What review caught that the agents could not see, every one from a filmstrip:
- **Regular patterns read as man-made.** Canyon DRIVE's walls came back as plaid (even seams, ruled
  strata); Canyon FLY's pillars came back as a picket fence of identical hoodoos. Rock needs
  irregular widths, broken bands, clusters and real gaps. Ask for variety by weight, not by kind.
- **Trails drawn from a position history loop off screen** under a moving camera and read as
  strings. Short wisps that point away from the vanishing point read as vapour.
- **Glow scales with count.** Night Grid's per-house surge glow, x48 overlapping, turned the town
  into one white blob. Brighten the windows and walls, not a halo.
- **A flat alpha ellipse reads as a UFO.** Clouds need lobes and a solid body.
- **Text labels over moving boats** need an opaque pill and a placement pass that avoids hulls and
  oar sweeps (Race now does this for callouts, gap label and name plates).

**Home (3.27):** icons animate on one shared Choreographer clock (~25 fps, idle under the popup,
home p50 9 ms on the emulator). Cards rewritten in 3.26/3.27 carry a NEW LOOK pill until that card's
popup is opened once (`seen.<id>` in the rower's records, hidden from Records). Tapping a card opens
`GameInfoSheet`: a looping preview clip, what it measures, how to play, tasks from the rower's own
records and profile, WHAT'S NEW or a TIP, and START. Text lives in `GameInfo.java` - **keep it true
to the game code when a game changes.** GAUGES, CONTINUE and the `--es game` automation open
directly with no popup (all emulator testing depends on that).

**Preview clips** are `app/src/main/assets/previews/<id>.mp4` (title lowercased, spaces -> '-'),
recorded by `tools/record-previews.sh [ids...]` from the emulator's demo rower, ~6 s, 720 px wide,
~25-250 KB each, stored uncompressed in the APK (~1.5 MB total). A missing clip falls back to the
animated icon. **Re-record a game's clip whenever its look changes, then rebuild** - the clips ship
inside the APK. Crops stop short of the camera button and skip the gauges banner (it can show a LAN
address). The script's loop must keep `</dev/null` on adb and `-nostdin` on ffmpeg: either one
otherwise eats the card list and the run silently records only the first clip.

## Review animation from video, not stills (3.26.0)

A still cannot show whether something moves, how far, or whether it moves with the rower. Record
the emulator and cut it into a strip across one stroke:

```sh
adb shell screenrecord --time-limit 4 --bit-rate 12000000 /sdcard/film.mp4
adb pull /sdcard/film.mp4 film.mp4
ffmpeg -ss 0.8 -i film.mp4 -vf "fps=6,crop=1896:830:12:192,scale=632:277" -frames:v 15 f/%02d.png
```

Fifteen frames at 6 fps is 2.5 s, one stroke at 25 spm; tile them 3x5 and read the sheet. Mean
absolute difference between consecutive frames is a useful motion number, but **it counts scrolling
the same as animation** - Row Runner scored highest of the five (4.69) while its runner was a 30 px
speck you could not see run. Read the strip; use the number only to compare a game with itself.

The 3.26.0 baseline strips found the same disease in every game picked: the motion that matters was
too small to see (Row Runner, Stroke Coach's rower), off screen (Zombie Run's horde), or did not
happen at all (Skyline's blocks appeared with no crane in sight; River Explorer's boat had no surge).

## The 3.25.0 graphics pass, and what it found that was not graphics

The rower asked for "a graphics improvement" to every game. Twenty agents each took one game (one
took the shared `RiverRenderer` / `RiverScenery`, under a no-signature-changes rule, since eight
games call them), worked from a frame of their game, and were told: how it looks, never how it
plays. The brief is kept at the top of the 3.25.0 commit message. It held - every game compiled
together on the first build and ran 38 s of demo rowing with zero fatal exceptions.

**Several "graphics" problems were bugs that had been on screen for months:**

- **The oars rowed backwards.** `RiverRenderer` swung the blade toward the bow on the drive - the
  reverse of rowing, and the opposite of its own comment. **Crew Boat's eight was drawn backwards
  too**, stroke seat leading. Both fixed. Nobody had looked at an oar closely enough to see it.
- **River Explorer's black horizon line** was a 7px gap: the ground strips start 300 m out while
  the sky stopped 1px below the horizon, so the view background showed through.
- **Canyon DRIVE's light was backwards** (the sunlit wall was the dark one), and a slot of bare
  background showed at the far end of the road.
- **Skyline never fit a tall city.** Its tile shrink was a linear guess capped at 42% that never
  looked at pixels; at 18 floors the tallest tower ended above the view, through the block counter.
  It now solves for the tile size that keeps the tallest tower under the top-centre HUD. A small
  city is unchanged. **This is the persistent-world game, so the rower's city WILL get tall.**
- **The 3.24 text curve had pushed text into text** in Stroke Coach, Wave Rider and Zombie Run:
  their word-wrap and bubbles measured at the nominal size, not the drawn one. `GameView.textDp`
  is now `protected` so a game can measure what it actually draws. **Measure at `textDp`.**

**Two shared allocations, each reported independently by several agents:** `Fx.glow` boxed its
`Long` cache key on every call (so a cache *hit* still allocated), and its 96 slots were fewer than
one game uses (Night Grid ~80, Zone Row ~50), so games evicted each other. It is now a direct-mapped
table of 512 primitive keys. `Fx.vignette` built a new `RadialGradient` per call while Zombie Run,
Crew Boat and Night Grid call it every frame; it now caches one gradient per size and tint at full
opacity and applies strength through the **paint's alpha** - the "shader draws at the paint's alpha"
trap above, used on purpose.

**Zombie Run's torch is the app's first `PorterDuff.Mode.ADD`.** It rendered correctly on the
emulator; confirm it on the tablet.

**Performance is the open question.** Every pass kept render allocation-free, but draw counts rose
- Regatta's enclosure ~500 small draws, the river bank ~600, Night Grid's houses ~6 more each.
None of that can be judged on the swiftshader emulator. Each agent named what to cut first if the
tablet stutters; those notes are in the 3.25.0 commit message.

## Sessions are begun and ended by the rower (3.25.0)

The rower asked for "a session start and end button". Up to 3.24 there was no session at all, only
screen visits: `startRecorder` committed the previous screen's row and began a new one every time a
game opened, and going home committed again. A half-hour piece across four games became four rows
in HISTORY, and the vitals strip restarted at every game while its distance and stroke figures were
the S4's lifetime counters ("4353 m" on a game just opened).

The model now:

- **A session begins** on START SESSION, or on the **first stroke** with none running - so a row is
  never lost because someone forgot the button. The first status only sets the stroke baseline, so
  the stale counter at launch cannot look like a stroke; a session begun by a stroke counts it.
- **The counter reads 0 until it has been read (fixed 3.31.1).** `S4Protocol` reports `strokes = 0`
  before the first `140` reply and after a reopen, so the first real read jumped 0 -> 366 and
  counted as a stroke: three of the tablet's five sessions on 2026-12-06 began that way, flywheel
  still, a few seconds after launch. `feedRecorder` now treats a jump from 0 of more than three as
  a new baseline; a session already running keeps the strokes it logged. `GameView.trackStrokes`
  has the same blind spot but games open after the counter is read; the catch-up caps it at three.
- **It spans every screen.** `startRecorder(title)` no longer opens or closes anything; it adds the
  screen to the running session's list (`Recorder.addGame`) or names the next one. History stores
  the first real game plus a count ("HEAD RACE +2"); GAUGES is never the headline if a game was
  played. SHUFFLE deals collapse to one "SHUFFLE".
- **It ends** on END SESSION (confirmed, then a summary card with a HISTORY button), on leaving the
  app (`onStop`, not for a rotation), on switching rower, on exit, and after **ten minutes without a
  stroke**. Going HOME does **not** end it.
- **One set of numbers.** The strip's clock, distance and strokes, and the gauges screen's TIME,
  DISTANCE and STROKES tiles, all read the session recorder. With no session they read zero. The old
  shuffle clock carry (`shuffleAccumSeconds` into the strip) is gone because the session already
  spans the deals; the shuffle's own countdown still runs off each game's clock.
- The button is on the home header, the gauges header and the end of every game header, refreshed
  once per whole second (an int compare per tick, not a string per frame).
- `session-started` and `session-ended` are forced events, so they reach the laptop with streaming
  off.

## An incremental build after deleting iCloud duplicates can write a corrupt APK (3.24.0)

iCloud duplicated 51 files inside `app/build` as `NightGridGame 2.class`; D8 fails on those with a
stack trace that never names the cause, so the fix is
`find app/build -name '* [0-9].*' -delete`. **Do a clean `rm -rf app/build` after that, not another
incremental build.** The incremental one succeeded, published, installed and ran - and the APK was
2,632,515 bytes against the usual 1.76 MB, with a single **860 KB run of zero bytes** sitting
between the last dex and `AndroidManifest.xml`. Every entry's compressed size was identical to the
previous build, so nothing had actually grown; the packager had written a hole. A clean rebuild
gave 1,768,729 bytes and no gap.

How to check, since nothing else reports it - compare the file size against the sum of the entries:

```sh
python3 -c "
import zipfile,os
p='app/build/outputs/apk/debug/app-debug.apk'
z=zipfile.ZipFile(p); infos=sorted(z.infolist(), key=lambda i:i.header_offset)
prev=0; holes=0
for i in infos:
    if i.header_offset-prev>1000: holes+=i.header_offset-prev
    prev=i.header_offset+len(i.filename)+30+i.compress_size+len(i.extra)
print(os.path.getsize(p), 'holes', holes)"
```

## Sizes come from the seat, not from a desk (3.24.0)

The rower's verdict after a real 25-minute piece on the tablet - 6,693 m at 115 W - was that the
text is too small and the top gauge bar should be bigger. Both were right, and both are read at
rowing distance, which is an arm's length further away than any screen you design on.

- **All game text goes through `GameView.label` / `bold`** - 879 of the 895 draws - so one curve in
  `textDp()` sets how big the games read. Small text scales hardest (10dp x1.35), large text barely
  moves (>=30dp x1.08), because the captions are what is illegible while the big figures were
  already sized to fit their panels. A flat multiplier pushes those out of their boxes.
- **The vitals strip is 116dp** (62 -> 74 -> 92 -> 116) with the clock at 64dp and every caption at
  13dp. It is the instrument during a game; the scenery can give up the height.
- **ZONE ROW is the size reference.** It was already drawn at arm's length and the rower never
  complained about it. When something reads too small, compare it against Zone Row rather than
  against a number.

## An overlay with nothing reserved for it will land on something (3.24.0)

`GaugeCoachView` is a full-screen overlay whose dock is pinned bottom-right, lifted only above the
Diagnostics button. On the tablet that put the effort bank and the week ring straight across the
POWER PER STROKE card - the bars, the "123 W -13%" label and the hint line all collided, and the
card is drawn at 89% alpha so it looked like a rendering fault rather than a layout one.

The fix is an empty `View` of the dock's height in the instruments column, with the dock's inset
measured from **that slot's bottom** instead of the button's top. The instruments now end above the
dock and nothing is covered. **If you add another floating layer, give it a slot.**

The same frame showed the week ring's "2 DAY STREAK" cut to "DAY STREA": it was drawn inside a
34dp ring. Text that can grow goes under its ring, not in it.

## SHUFFLE: the button was there, nobody could find it (3.24.0)

The rower asked for "a toggle button force to the next game". SKIP already did exactly that - it
was sixth in a row of seven identical grey chips. It is now **NEXT GAME** in bold and in the accent
colour. *A control nobody finds is a missing feature, however correct the code is.*

They also asked to be able to flip to the gauges mid-shuffle. `shuffleToGauges()` /
`shuffleBackToGame()` do it by holding the game instance and its screen and setting
`shuffleSwitching` around both hops, which is what keeps `showScreen` from ending the shuffle and
keeps `startRecorder` on the same recorder - so **the row being logged does not break in two**, the
game comes back with its score and scene intact, and the countdown simply holds while you are on
the instruments (it is measured off the game's own rowing clock, and there is no game in front).

## Screen Layout

**Home** (3.2.0): one-line header (name, RECORDS, STREAM toggle, exit), then a fixed grid
of eighteen cards - GAUGES plus seventeen games - each with a drawn icon (58dp), name and
personal best, sized to fill the screen with no scrolling. Columns come from screen width
(6 at >=1280dp, 5 at >=980dp, 4 at >=700dp) - fewer columns means bigger icons, so if the
cards look cramped raise the thresholds rather than shrinking the icon.

**Game screens**: a header row (back, title, any per-game chips), the **vitals strip** (74dp -
raised from 62dp in 3.6.1 to fit a bigger stopwatch, which is the figure the user actually
watches), then the game filling the rest. Last-session summary in the footer.

**Gauges screen**, top to bottom: name and status chip with a small exit icon, connection
banner, three analog gauges (speed / power / rate), water paddle beside the speed-and-power trace,
metric tiles, power and rate bars, then a Diagnostics button.

Diagnostics is a **slide-in drawer** from the right (62% of width, capped 460dp), full
height, scrollable, with a scrim behind it. It overlays the instruments rather than
sharing their height - inline it starved both. Dismiss via the drawer's close icon, the
scrim, or back. Two non-obvious details: the drawer must be `setClickable(true)` or taps
fall through to the scrim and close it, and children inside the ScrollView need explicit
heights because weights collapse to zero there.

Games will need a home screen in front of all this; see Suggested Next Steps.

## Design Principle: the decay IS the instrument

The speed needle falling away between strokes is not decoration and not merely accuracy.
It is the primary feedback the app exists to give:

- A real boat decelerates between strokes. Rowers call this the **run** of the boat, and
  reading it is how you judge your own stroke - a strong drive shows a high peak and a slow
  decay, a sloppy one dumps speed straight away.
- Watching the speed bleed off is what makes you want to take the next stroke. A needle that
  holds flat removes the reason to keep pulling.

Consequences for anything built later:

- **Never hold a value flat because a reading has not been refreshed.** If the paddle is
  slowing, show it slowing. Holding the monitor's last average is the single mistake that
  has caused the most rework on this project.
- Prefer a signal that resolves within a stroke over one that is smoother but averaged.
  `14A` is an *instant average* and hides exactly the variation that matters.
- Judge the between-stroke curve on the machine, not from a plot. If the decay does not
  make the user want to pull again, it is wrong regardless of what the fit says.

## The coast shape: hold, ease off, land on zero (3.12.0)

**Everything that winds down uses `Coast.java`** - speed gauge, power gauge, paddle, and the
games' `BoatSpeedModel`. Quadratic drag (the physics section below) is no longer what the
instruments draw; it is kept as background.

Why it changed, measured on the tablet at drag 0.04: after the last stroke the needle fell from
2.6 to 0.8 m/s while the monitor still read 2.6, then crawled from 0.66 to 0.21 over the next
90 s and never reached zero - the paddle showed 11 rpm at rest. `v0/(1+k v0 t)` is steepest at
the start and asymptotic at the end: exactly backwards from what the rower wants, which in their
words is to "hang to speed a little longer, slow down slowly, then go to zero".

- A coast lasts `scale x (base + perUnit x startValue)` seconds; speed uses 4 s + 2.5 s per m/s
  (10.5 s from 2.6 m/s), power 3 s + 0.03 s per watt. The drawer's drag setting sets `scale` as
  `0.04 / drag`, so "Longest glide" (0.02) doubles it.
- The value follows `shape(p)`: 80% smoothstep plus 20% straight line (`LEAN`), so it holds
  near its speed early (~87% after a 2.4 s stroke gap), falls through the middle, and lands on
  exactly zero. The straight-line share means it is never flat - the rule below still holds.
- **Pulses stopping is the one real "paddle has stopped" signal.** `flywheelMoving` is passed
  as `setPaddleTurning`; once false, the remaining coast finishes within 1.5 s. On that capture
  pulses kept arriving for 28 s after the last stroke while pulse effort was zero from 16 s, so
  the paddle creeps a long time - the display deliberately does not follow the creep.
- While still driving, a lower reading is approached no faster than a coast's steepest slope
  (`fallToward`), so a sudden zero from the monitor's average cannot snap the needle.
- Tests: `BoatSpeedModelTest` pins hang, midpoint, exact zero, every-frame fall, the pulse-stop
  finish and the drag scaling. Compile `Coast.java` with it.

## Measured energy: PulseMeter and CALIBRATE (3.13.0)

**`PulseMeter.java` turns the 25 ms pulse counts into physics**, fed by `S4Protocol.recordPulse`
and exposed on every `Status` as `status.meter` (a `PulseMeter.Reading`, never null). Four packets
make a 100 ms bin; `w` is pulses per second.

- **Power** `P = I w (c w^2 + dw/dt)`. Work is `I (c * integral(w^3 dt) + change in w^2/2)`, which
  needs no drive/recovery detection and is robust to the integer counts.
- **`c` (drag / inertia) is measured from every recovery:** `1/w` rises linearly at slope `c`
  while coasting. The fit runs from after the drive end is confirmed to one bin before the next
  stroke's raw low point. Including the next drive's accelerating bins had made `c` 10-15% low on
  the simulated paddle.
- **Pulses per boat metre** come from the distance register over 100 m windows.
- **`I` (inertia)** is the only unobservable. Until the rower calibrates it, it is matched to the
  monitor's watts (`EnergySource.PULSES_MONITOR_SCALED`); the load-scale test sets it absolutely
  (`PULSES_CALIBRATED`). Before any coast is measured, energy falls back to integrating monitor watts.
- **Drive end** is where the paddle starts following its fitted coast curve: the last bin clearly
  below it (tolerance scaled to count resolution, two bins in a row), refined by intersecting a line
  through the last drive bins with the coast curve. A fixed 2% tolerance let one noisy coast bin
  end a steady pull 2.5 s late.
- Calories: `work / 4184 / 0.25` (25% muscle efficiency), resting metabolism excluded.

`PulseMeterTest` checks all of it against a simulated paddle with true integer counts: drag within
1%, calibrated work within 1%, every stroke counted, pulses per metre within 0.2%, a steady pull's
handle travel within 2% (the calibration motion), and rowing-stroke drive length within 15%. That
last one is inherently loose: a real drive's force fades to nothing, so the measured drive is the
effective one.

**CALIBRATE** (`CalibrateGame`, chip on the home header) walks the rower through boat distance
(automatic), water drag (automatic), handle travel (tape measure, 3-5 slow steady pulls) and force
(load scale, 3+ steady pulls at different speeds; at a steady pull `F h w = I c w^3`). Results go
through `CalibrateGame.Host`, are stored under `cal.*` in `PersonalBests` (hidden from Records),
and are sent to the laptop as a forced `calibration` event. `saveMeasuredCalibration()` keeps the
session's drag, pulses per metre and monitor-matched inertia every minute and in `onStop`, so the
next session starts calibrated. User-facing steps: [CALIBRATION.md](CALIBRATION.md).

The gauge screen gained KCAL ("~" until the force step is saved) and WORK tiles; ZONE ROW's
calories now come from the meter and read MEASURED once calibrated.

**Handing the rower back to Ergatta:** the user decided a tablet (Android) restart is an acceptable
way back, so the hand-back is no longer an open problem to fix - just keep it documented for users.

## The big build: 3.14.0 - 3.18.0 (the IMPROVEMENT_IDEAS.md list, minus sound)

The rower asked to "do it all, but not sound". What landed, by version. Nothing here has been seen
on the tablet yet - treat every layout as unverified until the rower reports on it.

**`RowerProfile` (3.14.0) - tune to the person rowing.** Learns low/typical/high watts, speed and
rate (10th/50th/90th percentile) from sessions with 3+ minutes of rowing, blended by minutes,
persisted as `profile`. Every `GameView` gets it as `profile` before `start()`. **Set thresholds
from it, never from constants** - the envelope table above is now just the default. Tested.

**Cards (3.14.0).** RACE replaced Pace Boat + Ghost Race (`GhostRaceGame` with RIVAL / PACE / BEST /
LAST / FRIEND opponents; RIVAL rubber-bands to your recent average and the gap). ZONE ROW plans
(PYRAMID, LADDER, SPRINTS, STREAK, HEART) replaced Intervals, Sprint Ladder and The Run; zone edges
and rate bands come from the profile. CANYON is one card with FLY/DRIVE. Journey's card is gone; its
lifetime total still counts. `IntervalGame`, `SprintLadderGame`, `TheRunGame`, `JourneyGame` deleted.

**Improvements (3.15.0 - 3.16.0).** Head Race panels (gap graph, power per stroke, ribbon, last
drive); Row Runner (rebuilt 3.19.1 on the rower's direction) auto-runs and auto-jumps before gaps, crate
stacks and enemies; rowing only sets speed, and jump length and height follow speed, so easing off
lands you in a gap or on a crab; crabs, slimes and spiky balls walk at you, stomp them at speed;
coin arcs over every jump; Wave Rider sweet-spot bar and handle-lean carving; Collector lanes from a
1.2 s averaged speed with hysteresis; Mega Pull record line and NEW BEST; Skyline block factory
(strong strokes drop 2-3 floor blocks, windows lit by session energy, TODAY tower); gauges gained a
STROKE SHAPE panel. Coast Flight (fly.js): hovers until 3 strokes, continuous flapping, weave with
the rhythm, height above ground 35-700 m with level flight at 90% of typical watts (sent as `p` in
the feed), 12 km tile preloading, adaptive resolution 0.55-0.9, nearest-five place labels.

**New games (3.17.0).** `RiverExplorerGame` (scanline first-person river; deterministic stretches
seeded by the fork choices that led there; `river.route`, `river.along`, `river.explored` persist;
minimap rendered to a cached Bitmap), `StrokeCoachGame`, `CrewBoatGame`, `NightGridGame`,
`RegattaGame` (one ranked race per local day, `regatta.day`), `DailyRowGame` (challenge by date).
`HeartRateSensor` speaks the standard BLE Heart Rate service (0x180D/0x2A37) - **untested, no strap
yet** - and feeds `GameView.heartRate()`; drawer has Find Heart Strap and a Max HR chip (`hr.max`).

**Reasons to come back (3.18.0).** `Progress` (tested): daily minutes and metres, XP = metres/10 +
minutes x 2, level needs 50 (L-1)^2 XP, Monday-start weekly goal, streak of 5-minute days forgiving
one miss per seven. Home progress row (long-press cycles the goal), CONTINUE (`last.game`), SESSION
ART (`SessionArtView`, shown on returning home after 60+ strokes), HELP (first-run tour, `tour.done`).
RACE SHARE/IMPORT go through the laptop: `GET/POST /api/ghosts`, files in `server/data/ghosts` - swap
by copying the file. **The dashboard must be restarted to get those routes.**

**SHUFFLE (3.19.0).** The rower's idea: random games back to back. `ShuffleBag` (tested) deals
every game once per round and never the same one twice running. A game switches after N minutes of
its *rowing* clock (chip: 1/2/3/5, default 2), so resting does not burn through games; SKIP jumps.
The strip clock shows `shuffleAccumSeconds + currentGame.activeSeconds()`, and `seedSpeed()` hands
the coasted needle to the next game so the gauge does not drop to zero at a switch. Any other
`showScreen` ends the shuffle (`shuffleSwitching` guards the shuffle's own switches). Excluded:
Coast Flight (slow map load, needs internet), Zone Row (no strip, own timed piece), Regatta and Daily
Row (once a day - a random visit would spend them). Record: `shuffle.minutes`.

**Handing back to Ergatta:** the rower decided a tablet restart is the accepted way back. It is in
the HELP tour and on the GitHub page; it is not a bug to fix.

Tests now: `PulseMeterTest`, `RowerProfileTest`, `ProgressTest`, `S4ProtocolTest`,
`BoatSpeedModelTest` - compile `S4Protocol`, `PulseMeter`, `Coast`, `BoatSpeedModel`,
`DriveSense`, `RowerProfile` and `Progress` together with `tools/prototest/.../*.java`.

## ZONE ROW (3.12.0)

`ZoneRowGame`: a timed piece (10/20/30/5 min chip) drawn as one full-screen instrument, laid out
after a commercial workout screen the rower asked to recreate, then renamed and recoloured at
their request - no other product's names or marks. Opened with `gameScreen(..., vitals=false)`,
so it has **no vitals strip** (the screenshot long-press moves onto the game view instead).

- Split bar across four equal quarters, GLIDE / CRUISE / PUSH / SURGE, edges 3:00, 2:35, 2:15,
  1:59, 1:45 per 500 m (from the measured envelope). Tap a zone name to set the target; the
  rate bar's band (16-20 / 20-24 / 24-28 / 28-34 spm) and the time-in-zone clock follow it.
- Rate shown to one decimal from `Status.strokeRatePrecise` (the interval model before rounding).
- Calories are estimated as mechanical work x 4 (25% efficiency). The calorie register exists
  but is not polled, on purpose. Heart rate shows "--" while 1A0 reads 0.
- Piece clock runs on the rowing clock and a pause pill; best is `zonerow.<minutes>` in metres.

## Water Physics And The Coast-Down

The machine is WaterRower hardware in an Ergatta fit-out, so the published rowing-ergometer
physics applies directly.

### The model

Flywheel equation of motion, with drag torque quadratic in speed:

```text
I dw/dt = T - k w^2        drag torque D = k w^2       power P = k w^3
```

With no applied torque this integrates to

```text
w(t) = w0 / (1 + (k/I) w0 t)
```

which is what the gauges and the paddle use, with `K = k/I`. On a water rower the paddle in
the tank is effectively the entire resistance, so **do not add a linear friction term** - an
earlier build did, and it was only compensating for a drag coefficient set far too low.

Drag is asymptotic, so the needle is snapped to zero below 0.5% of full scale. That is
display quantisation, not physics.

Source: <https://eodg.atm.ox.ac.uk/user/dudhia/rowing/physics/ergometer.html>

### Knowing when to coast: what does NOT work

The S4 holds stale values rather than decaying them, so "recently answered" does not mean
"still true". Three triggers were tested against captured data:

- **`watts == 0`** - rejected. Zero in **27% of samples taken while actively rowing**, with
  runs up to 9.7s. The S4 reports instantaneous power, which really is zero between strokes.
- **Speed (`14A`) value unchanged** - rejected as primary. It is an average that holds its
  last figure for ~10s after you stop. While rowing it changes every 2.7s median, 4.66s
  worst case, so a safe threshold would exceed 5s.
- **`flywheelMoving` (pulses arriving)** - rejected. The paddle keeps turning for many
  seconds after the drive ends, so this stays true through the whole coast.

### What is used

**The stroke counter (`140`) going quiet.** It is exact, ticks once per stroke, and has no
quantisation ambiguity. The allowance scales with stroke rate - 2.5 stroke periods, floor
4s - so it cannot misfire at low ratings.

Additionally the needle may **never fall faster than drag allows**, whatever the monitor
suddenly reports. A reading that collapses is the average catching up, not the paddle
stopping dead.

### Unresolved

- **The drag constant is unmeasured.** `k = 0.6` was chosen by feel. At 25spm (strokes ~2.4s
  apart) it implies the paddle sheds ~80% of its speed between strokes, which is almost
  certainly too aggressive. Address `148` ("total distance per second", as against `14A`'s
  "instant average") is being probed: if it is genuinely instantaneous it gives the real
  per-stroke rise and fall, and `k` can be fitted to this machine instead of guessed.

- `P = k w^3` implies speed scales as `watts^(1/3)`. Tested on 2498 samples: CV 18.0% for
  the cube law versus 15.6% for a square-root fit, errors to +/-50%. **Inconclusive** -
  watts and `14A` are asynchronous samples with different averaging windows, so the test
  cannot separate a wrong law from bad sampling.
- **`Pxx` is a count per interval, not a period - and it does carry effort.** The earlier
  reading was half right. Packets arrive at a fixed **40.0/s** whenever the flywheel turns (p10
  39.9, p90 40.1, r^2 0.00 against speed), so the *arrival rate* says only "moving or not", and
  `1/Pxx` as a period correlates at r = -0.23. But the *payload* was never tested as a count.
  Against 7330 moving samples it rises monotonically with speed and power:

  | Pxx | n | mean speed | mean watts |
  |---|---|---|---|
  | 7 | 1324 | 3.75 m/s | 119 W |
  | 9 | 1325 | 3.78 m/s | 123 W |
  | 11 | 703 | 3.84 m/s | 130 W |
  | 12 | 151 | 3.92 m/s | 147 W |
  | 13 | 20 | 4.53 m/s | 205 W |

  Per-sample correlation is weak (r = +0.24 speed, +0.30 watts), so it is noisy stroke to stroke
  and needs smoothing over several packets; values 1-3 sit off the trend and are probably coast.

  **This is the most under-used signal on the link.** It arrives at 25ms resolution, unsolicited,
  with no write involved - so it survives a broken write path, and it is forty times finer than
  the ~1s poll and the ~2.5s `088` refresh. The architecture should be the reverse of today's:
  pulses as the primary liveness signal driving the needles, memory reads as the slow
  authoritative correction. "It feels dead", "it misses strokes" and "when I stroke hard it
  doesn't capture" are one problem - a one-hertz sample rate on a sub-second event.
- The drag factor could be measured properly rather than tuned by eye: `k = I d(1/w)/dt`,
  fitting a line to `1/w` against time during a recovery phase. Needs a usable per-pulse
  timing signal, which the `Pxx` value does not appear to give.

## Analysing A Capture

```sh
python3 tools/analyze-capture.py [path/to/events.jsonl] [--version 0.7]
```

Reports link health, per-address decode ranges, the stroke-rate question and the
water-speed fit. Works on archived captures in `server/data/`.

## Protocol Tests

`S4Protocol` has no Android dependencies, so it runs under plain javac:

```sh
javac -d /tmp/protoclasses app/src/main/java/com/codex/waterrowerdiagnostic/S4Protocol.java \
  tools/prototest/com/codex/waterrowerdiagnostic/S4ProtocolTest.java
java -cp /tmp/protoclasses com.codex.waterrowerdiagnostic.S4ProtocolTest
```

Covers packet framing across read boundaries, memory decode, clock rollover, pulse packets
not satisfying a pending read, and ERROR settling only the outstanding request.

## Run Dashboard

It runs on the home server (see "The dashboard runs on the home server"). To run a copy here for testing, from project root:

```sh
WAKE_DISCOVERY=off node server/server.js
```

URLs:

```text
http://localhost:8787
http://<laptop-ip>:8787
```

The running server stores events in `events.jsonl` in the folder named by
`server/events-dir.local` (the Storage card on this laptop), else in:

```text
server/data/events.jsonl
```

## Build APK

Use local tools already downloaded under the parent `work` directory:

```sh
ANDROID_HOME=<tools>/android-sdk \
ANDROID_SDK_ROOT=<tools>/android-sdk \
<tools>/tools/gradle-8.13/bin/gradle assembleDebug \
-PdiagnosticServerUrl=http://<laptop-ip>:8787
```

After building, copy:

```sh
cp app/build/outputs/apk/debug/app-debug.apk server/public/downloads/ergatta-row-diagnostic-debug.apk
cp app/build/outputs/apk/debug/app-debug.apk <repo>/docs/downloads/ergatta-row-diagnostic-debug.apk
```

Verify version:

```sh
<tools>/android-sdk/build-tools/35.0.0/aapt dump badging app/build/outputs/apk/debug/app-debug.apk
```

## Main Files

Android (`app/src/main/java/com/codex/waterrowerdiagnostic/`):

- `MainActivity.java` - UI, USB enumeration, auto-connect, serial read/write, upload
  queue, laptop discovery, diagnostics drawer. Large; the UI builders are separated from
  the connection logic.
- `S4Protocol.java` - packet framing, request/response correlation, memory decode, derived
  values, coast signals. **No Android dependencies**, so it compiles under plain javac and
  is the only part with tests.
- `GaugeView.java` - analog dial. `waterDrag(k)` gives the needle momentum, `attack(n)`
  sets how fast it climbs, `setDrag(k)` retunes live.
- `PaddleView.java` - water wheel. Magnitude from `14A`, responsiveness from the pulse
  stream.
- `SparklineView.java` - boat speed over power, fed from the coasted needle at 5Hz.
- `BarMeterView.java` - eased, auto-ranging bars.
- `BoatSpeedModel.java` - the coast physics as pure Java, shared by games. Tested.
- `GameView.java` - base for every game: coasted boat, smoothed distance, lifecycle.
- `RiverRenderer.java` - water, boats, foaming wakes and bow spray.
- `Fx.java` - shared effects: a particle pool, screen shake, radial glow, vignette and speed
  lines. Use these rather than hand-rolling; every hero game does.
- `PersonalBests.java` - SharedPreferences store for records, ghosts and the journey.
- The games, one file each: `PaceBoatGame` (and `GhostRaceGame`, a subclass), `TheRunGame`,
  `IntervalGame`, `JourneyGame`, `StormGame`, `PowerZonesGame`, `SprintLadderGame`,
  `TugOfWarGame`, `CollectorGame`, `DepthDiveGame`, `HeadRaceGame`, `ZombieRunGame`,
  `RowRunnerGame`, `BossFightGame`, `CanyonFlightGame`, `MegaPullGame`, `CanyonChaseGame`,
  `RocketLaunchGame`, `SkylineGame`, `WaveRiderGame`.
- `GameIconView.java` - a drawn glyph per game for the home grid.
- `GaugeStripView.java` - the vitals bar shown above every game.

Tooling:

- `tools/analyze-capture.py` - link health, decode ranges, calibration fits. Works on
  archived captures.
- `tools/prototest/.../S4ProtocolTest.java` - offline protocol checks, plain javac.
- `tools/prototest/.../BoatSpeedModelTest.java` - coast model checks, plain javac.

Server (`server/`):

- `server.js` - HTTP, dashboard API, SSE, APK download, UDP discovery, capture export.
- `public/app.js`, `index.html`, `style.css` - the dashboard.

Docs:

- `GAME_IDEAS.md` - 20 ranked game concepts with signals, cost and risk.

## Event Types

Lifecycle:

```text
app-started        app-linked         app-exit-requested
laptop-discovered  manual-test        usb-snapshot
device-selected    usb-attached       usb-detached
```

Connection:

```text
serial-opened          serial-open-failed     serial-reader-started
serial-reader-stopped  serial-read-stopped    connection-closed
open-without-device    raw-usb-reader-started raw-usb-reader-stopped
raw-usb-read-empty
```

S4 transport and protocol:

```text
s4-write-failed     s4-write-cooldown   s4-write-recovered
s4-start-failed     s4-port-reopen      s4-reopen-limit
s4-interface-reclaim s4-monitor-error   s4-polling-paused
s4-polling-stopped
```

Data:

```text
rowing-status   raw-bytes
```

Coast Flight:

```text
coast-flight-opened   coast-flight
```

`coast-flight` carries `stage` and `detail`: the engine version at boot, then any
page failure or console error. Forced, so it arrives with streaming off.

`usb-snapshot` is a one-time device inventory carrying the full descriptor tree.
Continuous rower status is `rowing-status`; every other event carries only a short
device identity.

## Suggested Next Steps

**Games** - twelve built, see [GAME_IDEAS.md](GAME_IDEAS.md) for what is left and why.

**The games have been seen running and all work.** Tuning the three new ones is the
open work: the horde's creep and surge rates, Row Runner's pit widths and wall watts, and
the boss's HP and attack cadence were all set without playing them. The rowing-status telemetry now carries a `screen` field naming the
active game, so the capture shows what the user was looking at when something went wrong.
Likely first fixes: card widths on the home scroller, text sizes in the HUDs, and the
Storm/Tug/Ladder difficulty ramps, all of which were set without seeing them.

**Last session** is `last.session` as `metres|seconds|avgWatts`, saved when returning home
and on exit. Session time runs from the first stroke, not from launch.

**PB keys in use** (all in `PersonalBests`): `time.<m>`, `ghost.<m>`, `run.streak`,
`run.score`, `intervals.<plan>`, `journey.total`, `storm.<W>`, `ladder.<W>`, `tug.<level>`,
`flight.along` and `flight.map` (Coast Flight's trip and chosen map, not records),
`collector.score`, `dive.joules`, `zombie.<pace>`, `runner.distance`, `runner.coins`,
`boss.level`, `canyon.gates`, `megapull.peak`, `chase.distance`, `rocket.altitude`,
`city.blocks`, `city.tallest`, `surf.score`, `surf.ride`.

**Skyline is the only game with persistent world state.** `city.blocks` is a lifetime
count and the city is rebuilt from it on entry, so the towers you see are every block you
have ever placed. It is saved in `onStop()`, which runs from `showScreen` and `exitApp` -
if you add another persistent game, save it the same way rather than per-frame. `refreshPersonalBests()` and `showRecords()` both format
by prefix; add a new key to both.

**Still open on the instrument side:**

1. **The coast drag constant is unmeasured.** Default `k = 0.12`, tunable in the drawer.
   It has been lowered three times (0.6 -> 0.3 -> 0.12), each time because the user said
   it was still too fast. A real paddle holds its run far longer than a naive constant
   suggests. It cannot be fitted from data: the monitor reports nothing during coast, and
   `148` would have been the way in.
2. **Water-speed calibration.** `P = k w^3` implies speed scales as `watts^(1/3)`. Tested
   on 2498 samples: CV 18.0% versus 15.6% for a square-root fit. Inconclusive - watts and
   `14A` are asynchronous samples with different averaging windows.
3. **Drag factor could be measured** as `k = I d(1/w)/dt` if a per-pulse timing signal
   ever becomes available. The `Pxx` arrival rate is not it (fixed 40Hz), but the payload is a
   count per interval and is worth fitting - see the decode notes.

## Dashboard Notes

- `POST /api/session/reset` archives `events.jsonl` to `events-<timestamp>.jsonl` and
  starts a clean capture. Nothing is deleted.
- `GET /api/export` downloads the current capture.
- Routine events carry a short device identity; the full USB descriptor tree is only in
  `usb-snapshot`. Before 0.3.0 every event embedded the whole tree.

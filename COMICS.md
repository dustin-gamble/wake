# COMICS - a comic you read by rowing (3.31)

The rower's idea: "a comic book. Like a four square. Each row lights up the next box then goes to
the next scene. Gauges and stats are still there." A shelf of issues pops up; the rower picks one
and rows. Stories are original, and news issues are summaries of real news that the agent writes.

## How it plays

- The page is a **2 x 2 four-square** under the vitals strip, read left to right, top to bottom.
  On the tablet each panel is about **936 x 421 px**: wide, cinematic panels.
- A box **lights up** (pencil sketch on paper) when it is reached. Then each stroke draws it:
  strokes 1-3 wipe the **ink** across, strokes 4-5 flood the **colour**, then the caption,
  bubbles and sound effect pop in one per stroke. A sound effect's size follows how hard that
  stroke was pulled.
- The next box lights when the current one is fully drawn, the rower has had time to read it
  (about 0.45 s a word) and has rowed far enough (about 22 s at their typical pace). A finished
  page turns to the next. Resting holds the story where it is.
- A panel can have a **fast** and an **easy** version: the rower's power into that panel (against
  their own profile) picks which one they see. Use it for the moments where effort should matter:
  catching the ferry, out-rowing the storm, a rival's face.
- About **23 s a panel**, so a 10-page issue (40 panels) is about 15 minutes of rowing.
- Issues ship in the APK (`app/src/main/assets/comics/*.json`) and new ones reach the tablet from
  the laptop (`server/comics/*.json`, served at `/api/comics`) without a rebuild.

## Issue format

```json
{
  "id": "harbour-lights",            // lowercase, digits, dashes; also the file name
  "kind": "story",                   // "story" or "news"
  "number": 1,
  "title": "Harbour Lights",         // <= 28 chars, lettered on the cover
  "subtitle": "The tide waits for no one",  // <= 48
  "date": "2026-12-05",              // news: the date the news is from
  "blurb": "One line for the shelf", // <= 160
  "palette": {"paper": "#FFF8E7", "ink": "#14121A", "accent": "#E8483B", "caption": "#FFE9A8"},
  "cast": {
    "mara": {"name": "MARA", "type": "person", "size": "adult", "skin": "#C98B5E",
             "hair": "#2B1B12", "hairStyle": "ponytail", "hat": "none",
             "top": "#E8483B", "bottom": "#2B2F3A", "accent": "#F0B132", "extras": ["scarf"]},
    "gull": {"name": "SCOOP", "type": "animal", "species": "gull", "hat": "press"}
  },
  "cover": { PANEL },
  "pages": [ {"title": "optional scene title", "panels": [ PANEL, PANEL, PANEL, PANEL ]} ],
  "sources": [ {"title": "...", "publisher": "...", "url": "https://...", "date": "2026-12-04"} ]
}
```

A PANEL:

```json
{
  "scene": "harbour", "time": "dusk", "weather": "clear", "shot": "wide",
  "cast": [ {"id": "mara", "x": 0.3, "pose": "point", "expr": "determined", "face": "right",
             "lift": 0, "holding": "lantern", "fx": ["sweat"]} ],
  "props": [ {"id": "boat", "x": 0.6, "scale": 1, "flip": false, "front": false,
              "lift": 0, "colour": "#3A6FD8", "label": ""} ],
  "fx": ["splash"],
  "caption": "Narration, top-left (\"captionAt\": \"bottom\" to move it).",
  "say": [ {"who": "mara", "text": "Row!", "style": "shout"} ],
  "sfx": "SPLASH",
  "fast": { "say": [ {"who": "mara", "text": "We're FLYING!", "style": "shout"} ] },
  "easy": { "expr": "...", "say": [ ... ] }
}
```

- `fast` / `easy` hold only the fields that change; the rest comes from the panel.
- `x` is 0..1 across the panel; `lift` 0..0.8 of the panel height raises a figure (a jump, a ledge,
  flying). `face` is which way they look; it defaults toward the middle.
- **A rower in a boat**: the figure with `"pose": "row"` and a `boat` (or `rowboat`) prop at the same
  `x` with `"front": true`, so the hull hides the legs. The `row` pose draws its own oar, blade in the
  water at the ground line. In water scenes the ground line IS the waterline.
- **Boat direction:** `flip: false` on a boat matches a figure with `face: right`. Rowers face the
  stern, so an unflipped `boat` or `rowboat` has its bow on the left and moves left. Several rowers
  at different `x` inside one shell each get a seat and rigger.
- **Standing on a launch:** its deck is ~0.28 figureH above the waterline: at `scale` 1 a figure
  with `lift` 0.16 in a wide shot stands on it.
- Cast colours left out are chosen by the art for the type and species (a fox is orange).
- `who: "off"` is a speaker outside the panel (tail to the right edge); no `who` means no tail.
- News panels: `"scene": "icon"`, `"icon": "rocket"`, `"tint": "#2B5BD9"`, `"headline": "..."`
  (<= 60, lettered as a banner across the bottom), `"kicker": "SPACE"` (<= 16, a tag top-right),
  and `caption` for the detail.

### Reading limits (enforced by the validator)

Caption <= 100 characters, a bubble <= 80, at most 2 bubbles, at most **34 words a panel** counting
caption, bubbles and headline. Sound effect <= 12. At most 4 cast and 6 props. Every page has exactly
4 panels. Text is lettered in capitals.

## Vocabulary

The validator rejects anything not listed in `ComicVocab.java`; the art draws all of it.

- **scenes**: sea, harbour, lighthouse, beach, river, lake, city, rooftop, forest, mountain, desert,
  sky, space, station (spaceship / space-station interior), cave, castle (stone hall), room (home
  interior), lab, workshop (garage / boathouse), stage, stadium, underwater; and plain ones: black,
  white, burst (radiating action lines in the accent colour), icon (news).
- **time**: day, dusk, night. **weather**: clear, rain, storm, fog, snow.
- **shot**: wide (whole figures, ~58% of the panel tall, feet at 88%), medium (thigh up),
  close (head and shoulders). Close shots fit **one** character and one bubble comfortably.
- **cast types**: person; robot (species boxy, round, drone); animal (cat, dog, bird, gull, duck,
  owl, fox, bear, rabbit, frog, fish, octopus); creature (blob, ghost, dragon, alien, monster).
- **poses**: stand, walk, run, point, wave, jump, sit, row (seated, pulling an oar), fall, cheer,
  think, punch, carry, crouch, fly, talk.
- **expressions**: neutral, happy, laugh, angry, surprised, scared, worried, sad, determined, smug,
  sleepy, shout.
- **hairStyle**: short, long, bun, ponytail, curly, spiky, bald, mohawk, braids, afro.
- **hat**: none, cap, beanie, helmet, crown, top, wizard, pirate, chef, press, headset.
- **extras**: glasses, beard, moustache, scarf, cape, backpack, eyepatch, goggles, badge, apron.
- **size**: child, adult, big.
- **cast fx** (on a character): sweat, exclaim, question, dizzy, hearts, zzz, anger, glow.
- **panel fx**: speed, impact, splash, sparkle, smoke, shake, glow, confetti, bubbles, embers, wind.
- **props**: boat (rowing shell), rowboat, ship, car, bike, tree, rock, crate, chest, door, table,
  chair, computer, phone, book, map, lamp, lantern, sign (shows `label`), flag, rocket, campfire,
  tent, trophy, key, sword, shield, potion, coin, ball, clock, telescope, umbrella, letter, balloon,
  oar, barrel, bench, egg, radio (a handheld walkie-talkie), launch (a small motor boat - harbour
  patrol, pilot boat; the `ship` is a big steamer).
- **holding**: book, phone, map, lantern, key, sword, shield, potion, coin, ball, telescope,
  umbrella, letter, balloon, oar, trophy, flag, egg, radio.
- **icons** (news): rocket, satellite, planet, moon, telescope, globe, chip, phone, robot, brain,
  battery, solar, wind, leaf, storm, sun, snowflake, wave, volcano, ship, plane, train, car,
  building, factory, chart-up, chart-down, coin, bank, cart, ball, trophy, medal, oar, music, film,
  book, microscope, dna, heart, pill, handshake, ballot, gavel, flag, calendar, lightbulb, fire,
  water, house, paw, game, camera, megaphone, newspaper, gear.
- **bubble styles**: say, think, shout, whisper, radio.

## Content rules

- **Stories are original.** No names, characters, places, catchphrases or plots from any book,
  film, show or game; genre homage only. The public APK is on GitHub Pages. Check for likeness,
  not just names.
- **News is summarised, never copied.** Write every line in your own words, keep it neutral and
  factual, list every source in `sources`, and draw no real person - icons, scenes and the
  reporter mascot only (the validator rejects `person` cast in a news issue). Say what happened,
  why it matters and what happens next; no opinions, no predictions dressed as fact.
- Write for a reader who is rowing: short sentences, a hook at the end of every page, one beat
  per panel. A panel that is all caption is fine; a wall of text is not.

## The art (for whoever draws it)

All art goes through `ComicPen` (pure Java) and is drawn three times per panel by `ComicInk`'s
mode - PENCIL, INK, COLOUR - so the reveal can wipe from one to the next. Rules:

- Use `ComicInk` helpers (`shape`, `fillOnly`, `lineOnly`, `gradient`, `hatch`, `dots`, `lit`),
  never `pen.fill` directly for art, or the pencil and ink passes go wrong.
- Geometry randomness only from `ink.rand()`, called the same number of times in every pass.
- Palette choices that should stay put across panels (a room's wall paint, a street's house
  colours) come from `ink.place(salt)`, which is fixed per issue and scene, not from `rand()`.
- Sizes from `ink.u` (h/400), `ink.groundY()`, `ink.figureH()`, `ink.horizonY()` - never pixels.
- Props are sized against `figureH` (an adult's height): a crate ~0.3, a door ~1.15, a car ~0.9
  tall and ~2.1 long, a rowing shell ~1.9 long with its gunwale ~0.06 above the waterline, a tree
  ~1.6, a ship or rocket ~2.5 (cropped by the panel is fine). Held props use the same function
  with the hand as the ground line and a smaller figureH.
- News icon panels: icon centred at (0.22w, 0.42h) in a 0.56h square; kicker top-left, caption
  in the right column from 0.46w, headline banner over the bottom ~28%.
- Bold black outlines, flat colour, spot blacks for deep shadow. Halftone `dots` sparingly.
- **No regular patterns** (WAKE's lesson from Canyon: even spacing reads as man-made). Vary widths,
  cluster, leave gaps.
- Panels are baked once on a background thread, not drawn per frame, so detail is affordable -
  but a pass over 150 ms on the Mac is too slow for the tablet's CPU.
- Review on the Mac: `tools/comicart/run.sh scenes|cast|props|icons|letters OUTDIR`, and
  `run.sh issue ISSUE.json OUTDIR` for a whole issue.

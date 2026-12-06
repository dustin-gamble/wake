# COMICS - a comic you read by rowing (3.31, THE DAILY and the slider 3.33)

The rower's idea: "a comic book. Like a four square. Each row lights up the next box then goes to
the next scene. Gauges and stats are still there." A shelf of issues pops up; the rower picks one
and rows. Stories are original, and news issues are summaries of real news that the agent writes.
In 3.33 they asked to "every row see some sort of slider thing happen", and for a daily news
comic to collect, one category a box: that is THE DAILY, below.

## How it plays

- The page is a **2 x 2 four-square** under the vitals strip, read left to right, top to bottom.
  On the tablet each panel is about **936 x 421 px**: wide, cinematic panels.
- A box **lights up** (pencil sketch on paper) when it is reached. Then each stroke draws it:
  strokes 1-3 wipe the **ink** across, strokes 4-5 wipe the **colour** across (a left-to-right
  wipe with a bright edge, not a fade), then the lettering slides in one element per stroke -
  caption and kicker from the left, headline up from the bottom, bubbles drop and pop, the sound
  effect pops at a size set by how hard that stroke was pulled.
- The next box lights when the current one is fully drawn, the rower has had time to read it
  (0.45 s a word, 2.5-14 s, counted from the moment the box is drawn) and has rowed far enough
  (22 s at their typical speed, 45-110 m, counted from when the box lit). A finished page turns to
  the next. Resting holds the story where it is.
- **Every stroke slides something (3.33).** Once a box is drawn, the next box sits under a dark
  cover showing NEXT UP (or the category, in a daily). Each stroke slides that cover's edge, with
  a big yellow handle, to **exactly where the gate stands at that stroke** - `min(read fraction,
  row fraction)` - and leaves a notch, so the notches are the rower's own strokes. The slide eases
  over 0.8 s or the drive (`strokePhase()`), whichever is faster, and never moves backwards. When
  the gate opens the cover runs the last stretch in 0.45 s and the box lights with its pencil
  already showing, so the light lands on the last notch. After box 4 the cover runs over box 1's
  slot and uncovers the next-page card (page n of m, its title, its categories); after the last
  box it uncovers THE END. Strokes only show the gate - the curtain never moves past it.
- The strip under the page names the wait: "NEXT BOX IN 42 m - EVERY STROKE SLIDES IT", "... IN
  5 s - TIME TO READ", "NEXT: AVIATION IN ...". On the shelf each stroke lifts the highlighted
  cover a notch (opens on the third); on the end card each stroke fills one of five notches.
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
  "kind": "story",                   // "story", "news" or "daily"
  "number": 1,
  "title": "Harbour Lights",         // <= 28 chars, lettered on the cover
  "subtitle": "The tide waits for no one",  // <= 48
  "date": "2026-12-05",              // news: the date the news is from; daily: required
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

## THE DAILY - a news paper a day, one category a box (3.33)

The rower: "a comic that has daily news on it, which you can collect ... top news in the last 3
days ... different categories ... world news, local news, tech news, AI news, aviation news".

Format, exactly as `ComicIssue.validate` enforces it on top of every rule above:

- `"kind": "daily"`, `"date": "YYYY-MM-DD"` (a real calendar date) and `"id": "daily-<date>"`.
- **At most 10 pages** (a story may have 40). Five pages of four is the usual paper (~8 min).
- `sources` must list every source, each with a publisher and url (as news).
- No `person` cast anywhere (as news): icons, scenes and the reporter mascot only.
- **Every panel's `kicker` is a category** (its fast/easy versions too; case is ignored), and
  **a page's four kickers are four different categories**:

  | category | colour | | category | colour |
  |---|---|---|---|---|
  | WORLD | `#2B5BD9` blue | | SPACE | `#1B2A6B` navy |
  | LOCAL | `#E8862A` orange | | SCIENCE | `#1E9FB4` cyan |
  | TECH | `#7B3FD1` purple | | SPORTS | `#E0A812` gold |
  | AI | `#12A37F` green | | HEALTH | `#E0507A` pink |
  | AVIATION | `#D9362B` red | | BUSINESS | `#5A6B7B` slate |

  The first five are the paper; the rest are spares for a day that needs them. The colours live
  in `ComicVocab.CATEGORY_COLOURS` and are the same everywhere: the kicker tag, the headline bar,
  the frame stripe on a non-icon panel, the covered box, the cover ribbon and the shelf chips.
- Panels are normally news icon panels (`scene: icon`); set `tint` to the category colour (any
  `tint` is accepted; an icon panel without one takes its category's). A scene panel is allowed
  and gets a category stripe along its top edge.
- A page `title` like "DEC 6 · 1 OF 5" (<= 32) shows on the next-page card.
- Same content rules as news: our own words, neutral, every source listed, no real person drawn.

The cover is lettered "THE WAKE DAILY" with the date ("SUN DEC 6") and a ribbon of the
categories inside. A **category kicker in a news issue** also gets the coloured tag and headline
bar now; other kickers draw as before.

**Collecting.** Reading a daily to the end collects it: a red COLLECTED stamp slams onto the cover
on the end card ("No. 12 - SUN DEC 6"), with the collection count and a 14-day strip. Stored per
rower in their records: `comic.daily-<date>.done` (times finished, hidden from RECORDS like every
`comic.` key) and `comics.dailies`, the number of different dailies collected, which RECORDS shows
as "Comics - daily papers collected". A rower switch shows that rower's collection.

**On the shelf** the left column is THE DAILY: a TODAY / YESTERDAY / date pill on the Pacific
date, COLLECTED N, the newest daily's cover (tap it or row three strokes when it is the glowing
one - an uncollected daily is offered first, after anything in progress), its categories, and a
2 x 7 strip of the last 14 days: filled = collected, outlined in yellow = on the tablet and not
yet read (with a progress bar if started; tap to read), faint = missed. OLDER / NEWER page back to
42 days. The right side is the comic shelf as before - stories and the two newest news issues;
dailies never take a place there.

**Delivery and pruning.** Dailies arrive like any issue (drop `daily-<date>.json` into
`server/comics/`, validate, the tablet fetches it on laptop discovery). The laptop only offers
dailies dated within the last 30 days (Pacific); the tablet deletes downloaded dailies older than
**45 days** at load and after each sync and never fetches one that old, whatever the laptop lists.
A daily shipped in the APK's assets is not deleted (it simply drops off the strip). Collected
dates stay in the records after the file is gone.

**Who writes them.** A local scheduled task on the laptop (`wake-daily-news-comic`, about 05:40
every day) researches and writes `server/comics/daily-<date>.json`. Daily files are gitignored:
they carry local news. The tablet syncs at launch and hourly while WAKE is in front.

**Issues that arrive while COMICS is open** appear without a relaunch: every sync that saves or
prunes an issue bumps `ComicLibrary.changes()`, and `ComicGame.checkLibrary()` compares it once a
frame and reloads the list off the UI thread. Only the shelf and the daily column are rebuilt; an
issue being read keeps its own copy, and a cover the rower is part-way through rowing open stays
selected.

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
  in the right column from 0.46w, headline banner over the bottom ~28%. A category kicker is
  lettered larger as a solid tag in its colour (`ComicLetters.categoryTag`), white text with an
  ink outline, so it reads on a background of the same colour.
- Bold black outlines, flat colour, spot blacks for deep shadow. Halftone `dots` sparingly.
- **No regular patterns** (WAKE's lesson from Canyon: even spacing reads as man-made). Vary widths,
  cluster, leave gaps.
- Panels are baked once on a background thread, not drawn per frame, so detail is affordable -
  but a pass over 150 ms on the Mac is too slow for the tablet's CPU.
- Review on the Mac: `tools/comicart/run.sh scenes|cast|props|icons|letters OUTDIR`, and
  `run.sh issue ISSUE.json OUTDIR` for a whole issue.

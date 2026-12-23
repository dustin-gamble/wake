package com.codex.waterrowerdiagnostic;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * What each home card's popup says: a one-line pitch, what the game measures, how to play it, and
 * tasks built from the rower's own records. Every line was checked against the game's source -
 * keep it that way when a game changes, the popup is the first thing the rower reads about it.
 *
 * <p>Pure Java apart from nothing: no views, so it is cheap to keep and easy to read.
 */
final class GameInfo {

    final String title;
    final String pitch;
    final String[] measures;
    final String[] howTo;

    private GameInfo(String title, String pitch, String[] measures, String[] howTo) {
        this.title = title;
        this.pitch = pitch;
        this.measures = measures;
        this.howTo = howTo;
    }

    /**
     * The preview clip's name: the card title lowercased with spaces as dashes, so
     * {@code assets/previews/zombie-run.mp4} belongs to ZOMBIE RUN.
     */
    static String previewId(String title) {
        return title.toLowerCase(Locale.US).replace(' ', '-');
    }

    static String previewAsset(String title) {
        return "previews/" + previewId(title) + ".mp4";
    }

    /**
     * Cards whose look was rewritten, and the version that did it. The NEW LOOK pill shows until
     * the rower opens that card's popup with this version recorded under {@link #seenKey}.
     */
    private static final String[][] NEW_LOOK = {
            {"ZOMBIE RUN", "3.41"}, {"ROW RUNNER", "3.26"}, {"RIVER", "3.39"}, {"SKYLINE", "3.26"},
            {"COACH", "3.26"},
            {"TUG OF WAR", "3.27"}, {"NIGHT GRID", "3.27"}, {"CANYON", "3.40"}, {"RACE", "3.42"},
            {"WAVE RIDER", "3.27"},
            {"COMICS", "3.33"}, {"STARSHIP", "3.38"}, {"DUNGEON", "3.33"}, {"COAST FLIGHT", "3.38"},
            {"FIRE BRIGADE", "3.35"},
            {"SPACE", "3.37"},
    };

    /** Cards that are new games rather than redraws: their pill says NEW, not NEW LOOK. */
    static boolean brandNew(String title) {
        return "COMICS".equals(title) || "FIRE BRIGADE".equals(title);
    }

    /** The version whose new look this card carries, or null. */
    static String newLookVersion(String title) {
        for (String[] row : NEW_LOOK) {
            if (row[0].equals(title)) {
                return row[1];
            }
        }
        return null;
    }

    /** What the redraw changed, for the popup's WHAT'S NEW block. Null for cards not redrawn. */
    static String whatsNew(String title) {
        switch (title) {
            case "SPACE":
                return "Real 3D, and now redrawn: new raiders, a new fighter, a deeper sky and kills that break apart. Your guns answer the pull in a third of a second - or, with nothing in reach, it lights the afterburner.";
            case "FIRE BRIGADE":
                return "New game: you are the pump. Every drive fires the engine's water cannon, and the harder you pull the higher it reaches - get the residents out, save the building, then on to a taller one.";
            case "COMICS":
                return "New: THE DAILY - a paper a day in four colour-coded sections; read it to the end to collect it. And every stroke now slides something: once a box is drawn, each pull slides the cover off the next one.";
            case "STARSHIP":
                return "The last two chapters are redrawn: a living storm of a tunnel, then a full fleet battle for THE LAST JUMP. Your guns answer the pull in a third of a second, and a harder pull hits harder.";
            case "DUNGEON":
                return "Your hero swings the oar on every drive - chop, uppercut, chop, kick - and a bigger pull knocks the monsters further.";
            case "COAST FLIGHT":
                return "A real gull, feather by feather: your pull is the downstroke, and it glides while you recover. The coast, sea and sky around it are redrawn to match, and now and then the camera swings out beside you.";
            case "ZOMBIE RUN":
                return "A real street at night now: the horde fills the road behind you, and the gap is how close they really are. Your runner lunges on every drive.";
            case "ROW RUNNER":
                return "Twice the size, crisp pixel art. The drive is the push; stomps freeze for impact.";
            case "RIVER":
                return "A real river now: banks, woods and sky mirrored in moving water, in the season outside your window. You sit in a varnished skiff, and its oars catch, pull and feather with yours.";
            case "SKYLINE":
                return "A crane in the city hoists a block on every drive and drops it on the roof.";
            case "COACH":
                return "You row as the big figure on screen, beside an IDEAL ghost - see your timing drift.";
            case "TUG OF WAR":
                return "Big teams that heave with your stroke - the rope snaps taut and the other side stumbles.";
            case "NIGHT GRID":
                return "Your water wheel is the power station - every drive sends a surge racing to the town.";
            case "CANYON":
                return "FLY is real 3D: a biplane down a red-rock canyon, over the river and under the arches, from afternoon light to dusk. DRIVE is real 3D too: an open buggy on the canyon floor, a rival beside you and a truck filling your mirror.";
            case "RACE":
                return "Both modes are real 3D. DUEL is a summer-evening regatta. PACK is a head race on four winding courses, from a misty autumn river to a snowy city at dusk, with bridges to shoot and crews to reel in and row past.";
            case "WAVE RIDER":
                return "You are the surfer - pump on the drive, carve the face, ride the barrel, wipe out for real.";
            default:
                return null;
        }
    }

    /** One tip for the cards with nothing new to show, each true to the game's source. */
    static String tip(String title) {
        switch (title) {
            case "SPACE":
                return "Shields only recharge while you keep rowing. If they go down you just fly slower until they come back - there is no game over.";
            case "FIRE BRIGADE":
                return "Stop for 8 s and the fire slows right down, so a rest never comes back to a lost building. Three short shots in a row and the crew runs the boom out a little further.";
            case "COMICS":
                return "Resting holds the page where it is - nothing is missed. Your place in every issue is saved.";
            case "DUNGEON":
                return "The floor clock only runs while you row, so rest when you need to - but the monsters do not wait, and the fans drift off.";
            case "STARSHIP":
                return "Resting pauses the story - its clock only runs while you row. Each chapter is 5 to 8 minutes.";
            case "SHUFFLE":
                return "Resting does not use up a game - its clock only runs while you row, so take a breather when you need one.";
            case "ZONE ROW":
                return "Pick the zone you can hold. A dip is forgiven for 2.5 s, so one weak stroke will not break your LOCK.";
            case "COAST FLIGHT":
                return "Ease off and you sink toward the water; a few firm strokes lift you again. The trip is saved, so you fly on next time.";
            case "ROCKET LAUNCH":
                return "Fuel is counted in strokes, not seconds - long, strong strokes at a lower rate fly further on the same tank.";
            case "MEGA PULL":
                return "Every stroke pays tickets by how high it went, so even an off night moves you toward the giant bear.";
            case "CREW BOAT":
                return "At STROKE, changing rate on purpose is fine - only the stroke-to-stroke wobble costs. Keep it even.";
            case "REGATTA":
                return "The rival crews collect points all week whether you row or not, so a day off costs ground on the ladder.";
            case "DAILY ROW":
                return "Miss one day and a streak saver covers it - earn one by beating the Sunday Kraken or at every seven days.";
            case "HEAD RACE":
                return "The inside of a bend is up to 4% shorter, and a bridge pier costs 4 m - pick your water early.";
            case "COLLECTOR":
                return "The golden fish always turns up in a lane you are not in - change gear fast, it is worth 15.";
            default:
                return null;
        }
    }

    /** Carried state, not a record: hidden from RECORDS by its {@code seen.} prefix. */
    static String seenKey(String title) {
        return "seen." + previewId(title);
    }

    static GameInfo of(String title) {
        switch (title) {
            case "SPACE":
                return new GameInfo(title,
                        "A 3D dogfight. Your fighter chases raiders around a lava planet and a space station, and every drive fires its twin guns - or boosts you on when there is nothing to shoot.",
                        new String[]{
                                "Each stroke's power against your own typical watts sets how hard the shot hits - about 1.25x your typical is a gold HEAVY shot",
                                "Boat speed closes the gap on the raider you are chasing - ease off and it pulls away",
                                "Steady rowing keeps your shields recharging"},
                        new String[]{
                                "Three strokes launch the fighter; after that it flies itself after the nearest raider",
                                "Enemy in range: every drive fires. Nothing in range: every drive boosts - close the gap, or reach the next wave sooner",
                                "Every fourth wave a gunship arrives: row about 12% over your typical for 10 seconds to break its shield",
                                "If your shields fail you limp along slower until they recharge - no game over"});
            case "FIRE BRIGADE":
                return new GameInfo(title,
                        "You are the pump: every drive fires the fire engine's water cannon at a burning building. Pull harder to reach the higher floors and get everyone out.",
                        new String[]{
                                "Each stroke's power against your own typical watts sets how high the jet reaches - an easy pull the ground floor, a typical one two thirds up, about 1.3x the roof",
                                "Strokes about 25% over your typical are a BIG GUN - more water and a wider splash",
                                "Steady rowing - the fire grows and climbs while you row at your usual pace; stop for 8 s and it slows right down"},
                        new String[]{
                                "Just row: every drive fires at the most urgent fire you can reach - the cannon aims itself",
                                "When the banner says PULL HARDER, the worst fire or a resident is above your reach - the gauge beside the building shows how high you got",
                                "Put out every fire on a resident's floor before their ring runs out and they jump into the net - if not, the helicopter lifts them off the roof",
                                "Every fire out saves the building and the engine drives on to a taller one - no game over"});
            case "COMICS":
                return new GameInfo(title,
                        "Read a four-square comic that draws itself while you row - original stories, the week's news, and a daily paper to collect.",
                        new String[]{
                                "Strokes: three ink a box, two colour it, each one after slides in a caption, bubble or sound effect - then each slides the next box's cover back a notch",
                                "Distance and reading time: the next box lights after about 22 s at your typical speed, and not before you have had time to read",
                                "Power into a box against your own typical watts: some boxes have a POWER and an EASY version"},
                        new String[]{
                                "Pick from the shelf - tap a cover, or row 3 strokes to open the highlighted one",
                                "THE DAILY: today's paper, four sections a page - read to the end to collect it; tap a day in the strip for an older one",
                                "When the strip says PULL HARD INTO THE NEXT BOX, your next strokes change the story",
                                "SHELF keeps your place; WANT MORE? asks the laptop for more of a kind"});
            case "DUNGEON":
                return new GameInfo(title,
                        "Row through a six-floor dungeon game show: your legs swing the oar, outrun the collapsing floor and win the audience vote.",
                        new String[]{
                                "Each stroke's power against your own typical watts - it is your damage, your viewers and your lead on the falling floor",
                                "Surge strokes, about 10% over your usual - they pick the bold route and dodge, sprint and spin the set pieces",
                                "Steady rowing - every drive is a swing; stop and the monsters latch on and the fans drift away"},
                        new String[]{
                                "Just row: every drive swings the oar - six floors, about 38 minutes, saved where you stop",
                                "At a choice, SURGE for 9 s for the bold route or row easy for the safe one",
                                "No game over - get caught and your bag-shaped sidekick hauls you out"});
            case "STARSHIP":
                return new GameInfo(title,
                        "Fight a stolen alien warship home - every stroke fires its guns - while the impossibly old brass doorstop that turned out to be awake does the talking.",
                        new String[]{
                                "Each stroke's power against your own typical watts - a typical pull downs a drone, a big one fires twice",
                                "Power held for 8-10 s in challenges, and for 15 s at each SURGE-or-EASE decision",
                                "How even your strokes are - in chapter 4 an uneven stroke makes noise"},
                        new String[]{
                                "Just row: every drive fires, or boosts the ship when nothing is near - chain kills inside 4.5 s for a bonus; six chapters, about 39 minutes, saved where you stop",
                                "When a challenge flashes up, hold your power until the bar fills; in chapter 4 row steady or the searchlights find you",
                                "At a decision, SURGE for 15 s for the bold route or row easy for the safe one - no game over"});
            case "SHUFFLE":
                return new GameInfo(title,
                        "Random games back to back - a new one every few minutes of rowing.",
                        new String[]{
                                "Minutes rowed across the whole shuffle",
                                "Each game's own score, added up in the recap",
                                "Records you break along the way"},
                        new String[]{
                                "Each game hands over after 1, 2, 3 or 5 minutes of rowing - tap MIN EACH",
                                "Resting does not use up a game; NEXT GAME skips ahead",
                                "Pick a deck: ALL, RACES, CHILL or SPRINTS"});
            case "ZONE ROW":
                return new GameInfo(title,
                        "A timed piece on one big instrument: hold your split in the zone.",
                        new String[]{
                                "Split per 500 m, across four zones set from your typical split",
                                "Stroke rate against the zone's rate band",
                                "Time in zone, and the LOCK multiplier",
                                "Metres rowed in the piece"},
                        new String[]{
                                "Pick a length and a plan: FREE, PYRAMID, LADDER, SPRINTS, STREAK",
                                "Tap a zone name to make it your target",
                                "Split and rate both in the band builds the LOCK up to x5"});
            case "RIVER":
                return new GameInfo(title,
                        "Row up an endless river over your own bow, and fill in the map.",
                        new String[]{
                                "Boat speed - the banks go by at your pace",
                                "Stroke rate, held in a band through the rapids",
                                "Kilometres of river explored, kept for good"},
                        new String[]{
                                "Row to move: the harder the stroke, the bigger the surge",
                                "At a fork, tap a side - or row on into new water",
                                "In rapids, hold your usual rate to keep the safe line"});
            case "COACH":
                return new GameInfo(title,
                        "The shape of every stroke, against your best one.",
                        new String[]{
                                "Power curve of each drive, ten times a second",
                                "Drive-to-recovery ratio, against the 1 : 2 target",
                                "How closely each drive matches your best stroke",
                                "Consistency over the last eight strokes"},
                        new String[]{
                                "Just row - every stroke is scored 0 to 100",
                                "Work on the one cue on screen; three clean strokes retire it",
                                "Tap a drill, or the challenge: 90% shape for 20 strokes"});
            case "ZOMBIE RUN":
                return new GameInfo(title,
                        "A horde chases you at a pace you choose. Stay ahead or get eaten.",
                        new String[]{
                                "Your pace against the horde's",
                                "The gap to the nearest zombie, every stroke",
                                "Hard strokes (power per stroke) earn flares"},
                        new String[]{
                                "Tap the horde chip to choose how fast they run",
                                "Reach a safe house every 500 m to make them fall back",
                                "Three hard strokes earn a FLARE - tap it to push them back"});
            case "ROW RUNNER":
                return new GameInfo(title,
                        "A platformer where rowing is running - he jumps by himself.",
                        new String[]{
                                "Boat speed is run speed, and jump length",
                                "Power surges smash walls and fight the King Crab",
                                "Distance run and coins collected"},
                        new String[]{
                                "Row steady: a faster run clears longer gaps",
                                "Ease off and the jump falls short - into a gap or onto a crab",
                                "Surge above your high watts when the claw glows"});
            case "COAST FLIGHT":
                return new GameInfo(title,
                        "Fly a gull 840 km down a coast built for this game - bridges, redwoods, whales and a sunset at the end.",
                        new String[]{
                                "Power: above level-flight power you climb, below it you sink",
                                "Boat speed sets your airspeed",
                                "Your trip down the coast, kept between sessions"},
                        new String[]{
                                "Three strokes and the bird leaves its hover",
                                "The wings beat on your drive and glide on the recovery",
                                "Fly low over the surf or climb above the cliffs - no internet needed"});
            case "SKYLINE":
                return new GameInfo(title,
                        "You row, a city gets built - every block you place stays standing.",
                        new String[]{
                                "Power - your work fills the crane's hopper",
                                "Strong strokes, 10% or 30% over typical, drop 2- or 3-floor blocks",
                                "Session energy lights the windows at night"},
                        new String[]{
                                "Row - each block is craned in over the lowest plot",
                                "Pull hard for bigger blocks",
                                "No fail state: the one to row when a chase is too much"});
            case "WAVE RIDER":
                return new GameInfo(title,
                        "Match the wave, don't beat it.",
                        new String[]{
                                "Your speed against the wave's - where you sit on the face",
                                "Time in the pocket, just ahead of the curl",
                                "Ride length, tricks and the judges' scores"},
                        new String[]{
                                "Too slow and the lip breaks on you; too fast and you lose the wave",
                                "Hold the pocket - it scores double",
                                "Ride up to the lip, then surge to launch a trick"});
            case "ROCKET LAUNCH":
                return new GameInfo(title,
                        "Your watts are thrust. Hold above hover power to climb.",
                        new String[]{
                                "Power against gravity - the hover line",
                                "Fuel counted in strokes: long, strong strokes go further",
                                "A steady rhythm through the wind shear",
                                "Peak altitude"},
                        new String[]{
                                "Row above the hover line to climb; drop below and you fall back",
                                "Each stage sheds mass, so it gets easier as you go",
                                "Ease into the power band to land the booster"});
            case "CANYON":
                return new GameInfo(title,
                        "FLY through ring gates on your speed, or DRIVE ahead of a hunter.",
                        new String[]{
                                "FLY: boat speed is your altitude",
                                "Split medals against your own low, typical and high speed",
                                "DRIVE: your pace moves you across the racing line"},
                        new String[]{
                                "FLY: speed up to climb, ease off to drop into each ring",
                                "DRIVE: your usual pace holds the line - pull to go right, ease to go left",
                                "At a fork, your height or side picks the road"});
            case "MEGA PULL":
                return new GameInfo(title,
                        "A carnival high-striker. Pull the hardest strokes you've got.",
                        new String[]{
                                "Peak watts per stroke",
                                "STEADY: five strokes within 9% of each other",
                                "CALL: hitting a called number within 5 W",
                                "TEN: how much you fade over ten pulls"},
                        new String[]{
                                "Pick a mode from the pills on screen",
                                "Pull hard - the puck flies to your peak watts",
                                "Ring the bell to beat the target; tickets buy prizes"});
            case "RACE":
                return new GameInfo(title,
                        "Race rival crews - or your best, your last, a pace boat or a friend. MODE: PACK is the old HEAD RACE.",
                        new String[]{
                                "Your time over the distance",
                                "The gap to every boat, in metres",
                                "Your split against the field"},
                        new String[]{
                                "Tap MODE for DUEL or PACK - PACK chases three crews on the clock, down a winding river",
                                "Tap VS to change opponent: RIVALS, BEST+LAST, PACE, BEST, LAST",
                                "Tap the distance chip: 500, 1000, 2000 or 5000 m",
                                "In DUEL, tap LANE 1 to 4 for faster water. In PACK, tap the water to pick your line, and the course plate before the start for another river",
                                "Rivals row off your recent average - where you push decides it"});
            case "CREW BOAT":
                return new GameInfo(title,
                        "Row in an eight. Even strokes make the boat swing.",
                        new String[]{
                                "Stroke-to-stroke timing - the crew sync %",
                                "Rate changes, timed at the drive",
                                "POWER TEN: ten strokes harder than your recent ones"},
                        new String[]{
                                "Keep every stroke even and the crew catches with you",
                                "Pick a seat: STROKE, ENGINE ROOM or BOW",
                                "When the cox calls a POWER TEN, beat your recent effort"});
            case "REGATTA":
                return new GameInfo(title,
                        "A regatta day of two 500 m races, inside a weekly season.",
                        new String[]{
                                "500 m race times",
                                "Finishing place, for season points",
                                "Your division - promoted or relegated each week"},
                        new String[]{
                                "Row the heat - the top two make the A final",
                                "One ranked regatta a day; after that it is practice",
                                "Race three days in a week to row Sunday's GRAND FINAL"});
            case "DAILY ROW":
                return new GameInfo(title,
                        "One short challenge a day, and a streak for doing it.",
                        new String[]{
                                "Today's challenge: metres, a 500 m time, power, steadiness or rate",
                                "Targets set from your own profile",
                                "Your streak of days won"},
                        new String[]{
                                "Pick EASY, STANDARD, HARD or EPIC - harder pays more",
                                "Finish the challenge to mark the day",
                                "On Sundays, THE KRAKEN waits"});
            case "NIGHT GRID":
                return new GameInfo(title,
                        "A valley town after dark, lit by your power.",
                        new String[]{
                                "Power against the town's demand",
                                "Steady effort - the lights stay on while you hold it",
                                "Energy rowed: one new house for every 20 kJ"},
                        new String[]{
                                "Stay above the demand line and the streets light up",
                                "Fall below it and the town goes dark from the edges",
                                "In a STORM, surges charge the battery; hold through a BLACKOUT"});
            case "HEAD RACE":
                return new GameInfo(title,
                        "Three crews, three race plans, all set from your own best.",
                        new String[]{
                                "Your time on the clock against each crew",
                                "A gap graph to every crew",
                                "Power per stroke against your average"},
                        new String[]{
                                "The Flyer goes out hard, the Metronome holds even, the Closer kicks",
                                "Tap the distance chip: 500, 1000, 2000 or 5000 m",
                                "Tap the water to pick your line: sit on a crew's stern and you are held up"});
            case "TUG OF WAR":
                return new GameInfo(title,
                        "Your power against a team that keeps getting stronger.",
                        new String[]{
                                "Your power against theirs, every second",
                                "A steady stroke rate - it digs your anchor in",
                                "How long you hold them off"},
                        new String[]{
                                "Out-pull them and the marker comes your way",
                                "Hold a steady rate and your anchor slows any slip",
                                "First to two pulls wins; tap the level chip to pick a team"});
            case "COLLECTOR":
                return new GameInfo(title,
                        "Change gear to catch prizes in three speed lanes.",
                        new String[]{
                                "Boat speed - it decides which lane you are in",
                                "Changing pace on cue",
                                "Strong drives, near your top watts, charge the magnet"},
                        new String[]{
                                "Be in the lane's speed band when a prize reaches you",
                                "Change gear to dodge the logs in your lane",
                                "Every five catches in a chain raise the multiplier"});
            default:
                return null;
        }
    }

    /**
     * Two or three goals for this rower: their best as the card shows it and the next step past
     * it, or the game's own milestones where there is no record yet.
     */
    static List<String> tasks(String title, PersonalBests b, RowerProfile prof) {
        List<String> out = new ArrayList<>();
        double split = prof.typicalSplit();
        switch (title) {
            case "SPACE":
                out.add(b.has(SpaceGame.K_BEST)
                        ? "Best visit: wave " + round(b, SpaceGame.K_BEST) + " - reach the next one"
                        : "Launch and clear your first wave");
                out.add(b.get(SpaceGame.K_KILLS, 0f) >= 1f
                        ? round(b, SpaceGame.K_KILLS) + " raiders destroyed - keep the count climbing"
                        : "Destroy your first raider");
                out.add("Fire a HEAVY shot: pull about " + Math.round(prof.typicalWatts() * 1.25) + " W");
                break;
            case "FIRE BRIGADE":
                out.add(b.has(FireBrigadeGame.K_BEST)
                        ? "Best visit " + round(b, FireBrigadeGame.K_BEST) + " residents rescued - beat it"
                        : "Rescue your first resident: douse their floor before the ring runs out");
                out.add(b.get(FireBrigadeGame.K_BUILDINGS, 0f) >= 1f
                        ? round(b, FireBrigadeGame.K_BUILDINGS) + " buildings saved - save the next"
                        : "Save MAPLE COURT, the first building");
                out.add("Fire a BIG GUN: pull about " + Math.round(prof.typicalWatts() * 1.25) + " W");
                break;
            case "COMICS":
                if (b.has("comics.panels")) {
                    out.add(round(b, "comics.panels") + " boxes read so far - finish an issue");
                } else {
                    out.add("Open the first issue and ink your first box");
                }
                out.add(b.has("comics.dailies")
                        ? round(b, "comics.dailies") + " daily papers collected - add today's"
                        : "Read today's daily paper to the end to collect your first");
                out.add("Pull hard into a POWER PANEL and see the other version");
                break;
            case "DUNGEON":
                out.add(!b.has("dungeon.seconds") && !b.has("dungeon.runs")
                        ? "Start the show: survive the tutorial floor"
                        : "Carry on from " + DungeonGame.cardLine(b));
                if (b.has("dungeon.best")) {
                    out.add("Best season " + round(b, "dungeon.best") + " fans - beat it");
                }
                out.add("Take the bold route at a choice: surge for 9 s");
                break;
            case "STARSHIP":
                out.add(StarshipGame.cardLine(b).equals("NEW STORY")
                        ? "Start the story: escape the burning yard in chapter 1"
                        : "Carry on from " + StarshipGame.cardLine(b));
                if (b.has("starship.best")) {
                    out.add("Best ending " + round(b, "starship.best") + " RENOWN - beat it");
                }
                out.add("Take the bold route at a decision: surge for 15 s");
                break;
            case "SHUFFLE":
                if (b.has("shuffle.minutes")) {
                    out.add("Longest shuffle " + round(b, "shuffle.minutes") + " min - go one game longer");
                } else {
                    out.add("Row a full round of five games");
                }
                out.add("Keep going into the boss round");
                break;
            case "ZONE ROW": {
                long tenMin = Math.round(600.0 / Math.max(60.0, split) * 500.0);
                if (b.has("zonerow.10")) {
                    out.add("Beat " + round(b, "zonerow.10") + " m in 10 minutes");
                }
                out.add("At your typical " + PersonalBests.formatPace((float) split)
                        + " split, 10 minutes is " + tenMin + " m");
                out.add("Hold a LOCK for 80 s to reach x5");
                break;
            }
            case "RIVER":
                if (b.has("river.km")) {
                    float km = b.get("river.km", 0f);
                    float next = (float) (Math.floor(km * 2f + 1e-3) + 1) / 2f;
                    out.add(String.format(Locale.US, "Explored %.1f km - push the map to %.1f km", km, next));
                } else {
                    out.add("Explore your first kilometre of river");
                }
                out.add("Find a landmark for the postcard album");
                out.add("Catch the sculler - it rows near your typical pace");
                break;
            case "COACH":
                if (b.has("coach.score")) {
                    int s = Math.round(b.get("coach.score", 0f));
                    out.add("Best session average " + s + " - aim for " + Math.min(100, s + 3));
                } else {
                    out.add("Row a session and set a stroke score");
                }
                out.add("Hold a 90% shape match for 20 strokes");
                out.add("Make the recovery twice as long as the drive");
                break;
            case "ZOMBIE RUN":
                if (b.has("zombie.150")) {
                    out.add("Survived " + round(b, "zombie.150") + " m against a 2:30 horde - go further");
                } else {
                    out.add("Reach the first safe house at 500 m");
                }
                out.add("Pick up a survivor with the horde 12 m back");
                out.add("Clear four waves to open the FINAL CHASE");
                break;
            case "ROW RUNNER":
                if (b.has("runner.distance")) {
                    out.add("Best run " + round(b, "runner.distance") + " m - beat it");
                }
                out.add("Reach the King Crab at 1000 m");
                out.add("Hold power over the star line for star power");
                break;
            case "COAST FLIGHT": {
                float km = b.get(CoastFlightGame.TRIP_KEY, 0f) / 1000f;
                if (km >= 1f) {
                    out.add(String.format(Locale.US, "%.0f km down the coast - fly on from there", km));
                } else {
                    out.add("Fly out under the Gull Gate Bridge and start down the coast");
                }
                out.add("About " + Math.round(Math.max(40, prof.typicalWatts()) * 0.6)
                        + " W holds your height - more climbs");
                break;
            }
            case "SKYLINE": {
                if (b.has("city.blocks")) {
                    int blocks = Math.round(b.get("city.blocks", 0f));
                    int next = blocks < 60 ? 60 : blocks < 180 ? 180 : (blocks / 50 + 1) * 50;
                    String why = next == 60 ? " to open the park" : next == 180 ? " for the bridge" : "";
                    out.add(blocks + " blocks placed - build to " + next + why);
                } else {
                    out.add("Place your first block");
                }
                out.add("Pull " + Math.round(prof.typicalWatts() * 1.3) + " W for a three-floor block");
                out.add("Raise this week's landmark: 40 minutes at your typical power");
                break;
            }
            case "WAVE RIDER": {
                if (b.has("surf.score")) {
                    out.add("Best " + round(b, "surf.score") + " pts - beat it");
                }
                float ride = b.get("surf.ride", 0f);
                if (ride < 30f) {
                    out.add("Ride 0:30 for a bronze medal");
                } else if (ride < 45f) {
                    out.add("Longest ride " + PersonalBests.formatTime(ride) + " - ride 0:45 for silver");
                } else if (ride < 70f) {
                    out.add("Longest ride " + PersonalBests.formatTime(ride) + " - ride 1:10 for gold");
                } else {
                    out.add("Gold already - ride the whole of a big set");
                }
                out.add("Land a trick off the lip");
                break;
            }
            case "ROCKET LAUNCH": {
                float alt = b.get("rocket.altitude", 0f);
                if (b.has("rocket.altitude")) {
                    out.add(String.format(Locale.US, "Highest %.0f km", alt / 1000f)
                            + (alt < 100_000f ? " - reach space at 100 km" : " - you have been to space"));
                } else {
                    out.add("Clear the tower, then reach space at 100 km");
                }
                out.add("Land a booster for a fuel refund");
                out.add("Finish a mission with fuel left in the tank");
                break;
            }
            case "CANYON": {
                if (b.has("canyon.gates")) {
                    out.add("FLY: best " + round(b, "canyon.gates") + " rings in a run - beat it");
                } else {
                    out.add("FLY: thread your first ring");
                }
                out.add("Reach the canyon exit at 2 km");
                double high = Math.max(1.0, prof.highSpeed());
                out.add("Gold split: hold " + PersonalBests.formatPace((float) (500.0 / high)) + " /500 or better");
                break;
            }
            case "MEGA PULL":
                if (b.has("megapull.peak")) {
                    int peak = Math.round(b.get("megapull.peak", 0f));
                    out.add("Record " + peak + " W - ring it at " + ((peak / 5 + 1) * 5) + " W");
                } else {
                    out.add("Set your first peak-watts record");
                }
                out.add("LADDER: beat Bruno, the first strongman");
                out.add("STEADY: five in a row within 9%");
                break;
            case "RACE":
                if (b.has("time.1000")) {
                    out.add("Best 1000 m " + PersonalBests.formatTime(b.get("time.1000", 0f)) + " - beat it");
                } else {
                    out.add("Set your first 1000 m time");
                }
                out.add("At your typical " + PersonalBests.formatPace((float) split) + ", 1000 m takes "
                        + PersonalBests.formatTime((float) (split * 2)));
                out.add("Beat all three RIVALS crews");
                break;
            case "CREW BOAT":
                if (b.has("crew.sync")) {
                    out.add("Best crew sync " + round(b, "crew.sync") + "% - beat it");
                }
                out.add("Row a perfect twenty: 20 strokes in time");
                out.add("Win the 1000 m race against the other eight");
                break;
            case "REGATTA": {
                if (b.has("regatta.best")) {
                    int div = Math.max(1, Math.min(RegattaGame.DIVISIONS.length, Math.round(b.get("regatta.best", 1f))));
                    out.add(div < RegattaGame.DIVISIONS.length
                            ? "Highest division " + RegattaGame.DIVISIONS[div - 1] + " - win promotion to "
                                    + RegattaGame.DIVISIONS[div]
                            : "OLYMPIC division - hold your place");
                }
                out.add("Finish top two in today's heat for the A final");
                out.add("Race " + RegattaGame.QUALIFY_DAYS + " days this week for the GRAND FINAL");
                break;
            }
            case "DAILY ROW":
                out.add("Win today's challenge");
                if (b.has("daily.streak")) {
                    int s = Math.round(b.get("daily.streak", 0f));
                    out.add("Best streak " + s + " day" + (s == 1 ? "" : "s") + " - make it " + (s + 1));
                }
                out.add("Win 3 days this week for a reward star");
                break;
            case "NIGHT GRID":
                if (b.has("grid.houses")) {
                    int h = Math.round(b.get("grid.houses", 0f));
                    out.add(h + " houses - grow the town to " + ((h / 10 + 1) * 10) + " (one per 20 kJ)");
                }
                if (b.has("grid.percent")) {
                    out.add("Best " + round(b, "grid.percent") + "% lit - light the whole town");
                } else {
                    out.add("Light every street in the town");
                }
                out.add("Hold off a BLACKOUT");
                break;
            case "HEAD RACE":
                if (b.has("time.2000")) {
                    out.add("Best 2000 m " + PersonalBests.formatTime(b.get("time.2000", 0f)) + " - beat it");
                } else {
                    out.add("Set your first 2000 m time");
                }
                out.add("Get through your heat: top two on time");
                out.add("Pass the Closer and the Metronome on the water");
                break;
            case "TUG OF WAR":
                if (b.has("tug.2")) {
                    out.add("Held level 2 for " + PersonalBests.formatTime(b.get("tug.2", 0f)) + " - beat it");
                }
                out.add("Win a best-of-three match");
                out.add("Hold an ANCHOR ROUND for its 30 seconds");
                break;
            case "COLLECTOR":
                if (b.has("collector.score")) {
                    out.add("Best " + round(b, "collector.score") + " pts - beat it");
                }
                out.add("Catch a golden fish - worth 15");
                out.add("Build the chain to x5");
                break;
            default:
        }
        return out;
    }

    private static String round(PersonalBests b, String key) {
        return String.valueOf(Math.round(b.get(key, 0f)));
    }
}

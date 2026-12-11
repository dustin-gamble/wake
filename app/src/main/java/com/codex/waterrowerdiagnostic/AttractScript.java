package com.codex.waterrowerdiagnostic;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Random;

/**
 * What the attract screen says and shows, in what order. {@link AttractMode} draws it.
 *
 * <p>The cycle is eight scenes, about 80 s: words, a game, words that lead into the next game,
 * a game, words, a game, the household's week, a game. Words come in three kinds - a line for one
 * rower built from their own numbers (streak, minutes, kilometres, days since the last row), a
 * line that sets up the game about to play ("THE ZOMBIES ARE GAINING" before ZOMBIE RUN), and a
 * plain one. Every game is shown once before any repeats, and no line repeats inside a dozen.
 *
 * <p>Head lines are markup: words split on spaces, {@code " / "} forces a new line and a leading
 * {@code *} marks an accent word, drawn in colour and glowing. Every line here is original.
 *
 * <p>Pure Java (no Android), so {@code AttractScriptTest} runs it under plain javac.
 */
final class AttractScript {

    enum Kind { WORDS, DEMO, FAMILY }

    enum Theme { DAWN, NIGHT, BURST }

    /** One rower's numbers, read from their own records. */
    static final class Rower {
        final String name;
        final int colour;
        final float todayMinutes;
        final float weekMinutes;
        final float lastWeekMinutes;
        final float goalMinutes;
        final int streak;
        /** Whole days since the last day with a minute of rowing; -1 for never. */
        final int daysSinceRow;
        final float lifetimeKm;
        final int level;
        final int xpToNext;

        Rower(String name, int colour, float todayMinutes, float weekMinutes, float lastWeekMinutes,
              float goalMinutes, int streak, int daysSinceRow, float lifetimeKm, int level,
              int xpToNext) {
            this.name = name == null || name.trim().isEmpty() ? "Rower" : name.trim();
            this.colour = colour;
            this.todayMinutes = todayMinutes;
            this.weekMinutes = weekMinutes;
            this.lastWeekMinutes = lastWeekMinutes;
            this.goalMinutes = goalMinutes;
            this.streak = streak;
            this.daysSinceRow = daysSinceRow;
            this.lifetimeKm = lifetimeKm;
            this.level = level;
            this.xpToNext = xpToNext;
        }
    }

    /**
     * A home card with a preview clip. {@code best} is the line under the clip - the rower's record
     * as a challenge ("YOUR BEST 1,204 m \u00B7 BEAT IT") - or null when they have not played it yet.
     */
    static final class Game {
        final String title;
        final int colour;
        final String best;

        Game(String title, int colour, String best) {
            this.title = title;
            this.colour = colour;
            this.best = best;
        }
    }

    static final class Scene {
        final Kind kind;
        final Theme theme;
        final String head;
        final String sub;
        /** The game a DEMO plays. */
        final Game game;
        /** Whose line this is, for a personal WORDS scene; null otherwise. */
        final Rower who;
        final int tint;
        final float seconds;
        /** A FAMILY board showing last week's minutes (a new week nobody has rowed in yet). */
        boolean lastWeek;

        Scene(Kind kind, Theme theme, String head, String sub, Game game, Rower who, int tint,
              float seconds) {
            this.kind = kind;
            this.theme = theme;
            this.head = head;
            this.sub = sub;
            this.game = game;
            this.who = who;
            this.tint = tint;
            this.seconds = seconds;
        }
    }

    static final float WORDS_SECONDS = 8.5f;
    static final float DEMO_SECONDS = 12.5f;
    static final float FAMILY_SECONDS = 11f;

    /** Bright colours the BURST backdrop and the accent words take in turn. */
    static final int[] TINTS = {0xFF19B7C9, 0xFFFF7A3D, 0xFF8B5CF6, 0xFF2D8CFF, 0xFFE0457B, 0xFF2EC27E};

    private static final String[][] GENERIC = {
            {"EVERY STROKE *COUNTS.", "Ten minutes is a win. Grab the handle."},
            {"THE WATER / IS *WAITING.", "Sit down. Strap in. Pull."},
            {"LEGS. / BACK. / ARMS. / *GO!", "The rest takes care of itself."},
            {"LEAVE / A *WAKE.", "Make some waves today."},
            {"NOBODY EVER / REGRETTED A *ROW.", "Not once. Not ever."},
            {"STRONGER THAN / *YESTERDAY.", "That's the whole game."},
            {"TEN MINUTES. / THAT'S *ALL.", "Start small. Start now."},
            {"YOU / VS. / *YOU.", "The only race that matters."},
            {"BE THE / *ENGINE.", "The boat only moves when you do."},
            {"CATCH. / DRIVE. / *GLIDE.", "Repeat until awesome."},
            {"ONE MORE / *ROW.", "You always feel better after."},
            {"SWEAT NOW. / *SMILE LATER.", "Future you says thanks."},
            {"FEEL THE / *RUN.", "Pull hard, then glide. That's the good part."},
            {"WARM UP. / *WAKE UP.", "Five easy minutes. Then see how you feel."},
            {"THE HARDEST STROKE / IS THE *FIRST.", "After that it's just rowing."},
            {"BEAT YOUR / *BEST.", "It's only a few watts away."},
            {"MAKE TODAY / *COUNT.", "The handle's right there."},
            {"PULL. / GLIDE. / *REPEAT.", "Rowing is that simple."},
    };

    /** Lines that set up a game: title, head, sub. The sub is also the DEMO's tagline. */
    private static final String[][] HOOKS = {
            {"ZOMBIE RUN", "THE ZOMBIES / ARE *GAINING.", "Row, or become a snack."},
            {"ROW RUNNER", "JUMP. STOMP. / *RUN.", "Rowing is running - he jumps by himself."},
            {"STARSHIP", "BATTLE STATIONS. / *ROW!", "Every stroke fires the guns."},
            {"DUNGEON", "SWING / THAT *OAR.", "Six floors of monsters. One rowing machine."},
            {"SKYLINE", "THE CITY NEEDS / MORE *FLOORS.", "Every strong stroke drops a block."},
            {"RIVER", "WHAT'S ROUND / THE *BEND?", "Only one way to find out."},
            {"CANYON", "THREAD THE / *NEEDLE.", "Fly the canyon on leg power."},
            {"WAVE RIDER", "CATCH THE / *WAVE.", "Stay in the sweet spot and ride it home."},
            {"FIRE BRIGADE", "THE BUILDING / IS *BURNING.", "Every drive fires the hose."},
            {"SPACE", "RAIDERS / *INBOUND.", "Every drive fires your guns."},
            {"ROCKET LAUNCH", "3... 2... 1... / *LIFTOFF!", "Pull hard enough to reach space."},
            {"MEGA PULL", "HOW STRONG / ARE *YOU?", "One huge pull. Ring the bell."},
            {"RACE", "YOUR GHOST / IS *WAITING.", "Last time's you wants a rematch."},
            {"HEAD RACE", "FOUR BOATS. / ONE *WINNER.", "Make it you."},
            {"REGATTA", "TODAY'S RACE / IS *LIVE.", "One ranked race a day. Don't miss it."},
            {"CREW BOAT", "ROW IN / *SYNC.", "Eight seats. Your rhythm."},
            {"NIGHT GRID", "LIGHT UP / THE *TOWN.", "Your power keeps the lights on."},
            {"TUG OF WAR", "DIG *IN.", "Pull the other team into the mud."},
            {"COAST FLIGHT", "SPREAD YOUR / *WINGS.", "840 km of coast. Fly it by rowing."},
            {"COMICS", "THE NEXT PAGE / IS *YOURS.", "Row to turn it."},
            {"COACH", "SMOOTH / IS *FAST.", "Let the coach shape your stroke."},
            {"ZONE ROW", "FIND YOUR / *ZONE.", "Pick a pace. Hold it."},
    };

    private final List<Rower> rowers;
    private final List<Game> games;
    private final Random rnd;
    private final List<Game> bag = new ArrayList<>();
    private final List<String> recent = new ArrayList<>();
    private Game upcoming;
    private Game lastShown;
    private int step;
    private int themeTurn;
    private int tintTurn;
    private int rowerTurn;

    AttractScript(List<Rower> rowers, List<Game> games, long seed) {
        this.rowers = new ArrayList<>(rowers);
        this.games = new ArrayList<>(games);
        this.rnd = new Random(seed);
        this.tintTurn = rnd.nextInt(TINTS.length);
        this.rowerTurn = this.rowers.isEmpty() ? 0 : rnd.nextInt(this.rowers.size());
    }

    /** The next scene; the cycle never ends. */
    Scene next() {
        int p = step++ % 8;
        boolean demoSlot = p % 2 == 1;
        if (demoSlot && !games.isEmpty()) {
            Game g = takeGame();
            return new Scene(Kind.DEMO, Theme.BURST, g.title, hookSub(g.title), g, null,
                    g.colour, DEMO_SECONDS);
        }
        if (p == 0) {
            Scene s = personal();
            return s != null ? s : generic();
        }
        if (p == 2) {
            Scene s = hook(peekGame());
            return s != null ? s : generic();
        }
        if (p == 6 && !rowers.isEmpty()) {
            return family();
        }
        return generic();
    }

    List<Rower> rowers() {
        return Collections.unmodifiableList(rowers);
    }

    /** The DEMO's tagline: the game's hook sub-line, or a plain invitation. */
    static String hookSub(String title) {
        for (String[] h : HOOKS) {
            if (h[0].equals(title)) {
                return h[2];
            }
        }
        return "Tap to play.";
    }

    /* ---------- games ---------- */

    private Game peekGame() {
        if (upcoming == null && !games.isEmpty()) {
            upcoming = drawFromBag();
        }
        return upcoming;
    }

    private Game takeGame() {
        Game g = peekGame();
        upcoming = null;
        lastShown = g;
        return g;
    }

    /** Every game once a round, shuffled, never the same one twice running. */
    private Game drawFromBag() {
        if (bag.isEmpty()) {
            bag.addAll(games);
            Collections.shuffle(bag, rnd);
            if (bag.size() > 1 && bag.get(0) == lastShown) {
                Collections.swap(bag, 0, bag.size() - 1);
            }
        }
        return bag.remove(0);
    }

    /* ---------- words ---------- */

    private Scene generic() {
        String[] line = pickFresh(GENERIC);
        return words(line[0], line[1], null);
    }

    private Scene hook(Game g) {
        if (g == null) {
            return null;
        }
        for (String[] h : HOOKS) {
            if (h[0].equals(g.title) && !recent.contains(h[1])) {
                remember(h[1]);
                return new Scene(Kind.WORDS, nextTheme(), h[1], h[2], null, null, g.colour,
                        WORDS_SECONDS);
            }
        }
        return null;
    }

    /** A line about one rower, taking the household in turn. Null when nobody has any rows. */
    private Scene personal() {
        for (int tries = 0; tries < rowers.size(); tries++) {
            Rower r = rowers.get(rowerTurn % rowers.size());
            rowerTurn++;
            List<String[]> lines = personalLines(r);
            Collections.shuffle(lines, rnd);
            for (String[] l : lines) {
                if (!recent.contains(l[0])) {
                    remember(l[0]);
                    return new Scene(Kind.WORDS, Theme.BURST, l[0], l[1], null, r, r.colour,
                            WORDS_SECONDS);
                }
            }
        }
        return null;
    }

    /** Everything worth saying about this rower, as {head, sub}. */
    static List<String[]> personalLines(Rower r) {
        List<String[]> out = new ArrayList<>();
        String n = r.name;
        if (r.daysSinceRow < 0) {
            return out;
        }
        if (r.streak >= 2 && r.todayMinutes < Progress.STREAK_DAY_MINUTES) {
            out.add(new String[]{r.streak + "-DAY / *STREAK.", n + ", keep it alive today."});
        }
        if (r.streak >= 3 && r.todayMinutes >= Progress.STREAK_DAY_MINUTES) {
            out.add(new String[]{r.streak + " DAYS / IN A *ROW.", n + " is on fire."});
        }
        if (r.todayMinutes >= 5f) {
            out.add(new String[]{Math.round(r.todayMinutes) + " MINUTES / *TODAY.",
                    "Nice work, " + n + ". Fancy a few more?"});
        }
        if (r.weekMinutes >= 1f && r.weekMinutes < r.goalMinutes) {
            int left = Math.max(1, Math.round(r.goalMinutes - r.weekMinutes));
            out.add(new String[]{Math.round(r.weekMinutes) + " OF " + Math.round(r.goalMinutes)
                    + " / *MINUTES.", n + ": " + left + " to go this week."});
        }
        if (r.weekMinutes >= r.goalMinutes && r.goalMinutes > 0) {
            out.add(new String[]{"WEEKLY GOAL / *SMASHED.",
                    n + " hit " + Math.round(r.goalMinutes) + " minutes this week."});
        }
        if (r.daysSinceRow >= 2) {
            out.add(new String[]{r.daysSinceRow + " DAYS SINCE / THE LAST *ROW.",
                    n + ", the rower misses you."});
        }
        if (r.lifetimeKm >= 1f) {
            out.add(new String[]{km(r.lifetimeKm) + " KM / *ROWED.", n + ": that's " + compare(r.lifetimeKm) + "."});
        }
        if (r.level >= 2) {
            out.add(new String[]{"LEVEL / *" + r.level + ".",
                    n + ": " + r.xpToNext + " XP to level " + (r.level + 1) + "."});
        }
        return out;
    }

    static String km(float km) {
        if (km < 10f) {
            return String.format(Locale.US, "%.1f", km);
        }
        return String.format(Locale.US, "%,d", Math.round(km));
    }

    /** Kilometres as something you can picture. */
    static String compare(float km) {
        if (km >= 42.195f * 1.5f) {
            return Math.round(km / 42.195f) + " marathons on the water";
        }
        if (km >= 8.849f * 1.5f) {
            return "Everest, " + Math.round(km / 8.849f) + " times over";
        }
        int laps = Math.max(1, Math.round(km / 0.4f));
        return laps + (laps == 1 ? " lap" : " laps") + " of a running track";
    }

    private Scene family() {
        float total = 0f;
        float lastTotal = 0f;
        for (Rower r : rowers) {
            total += r.weekMinutes;
            lastTotal += r.lastWeekMinutes;
        }
        boolean one = rowers.size() == 1;
        if (total < 1f && lastTotal >= 1f) {
            // Monday before anyone has rowed: last week's board, and the new week is the challenge.
            Scene s = new Scene(Kind.FAMILY, Theme.BURST,
                    one ? "LAST WEEK / ON THE *WATER" : "LAST WEEK'S / *SCOREBOARD",
                    "New week, clean slate. " + (one ? "Beat " + duration(lastTotal) + "?" : "Who goes first?"),
                    null, null, 0xFF2D8CFF, FAMILY_SECONDS);
            s.lastWeek = true;
            return s;
        }
        String head = total < 1f ? "FRESH WEEK. / WHO'S *FIRST?"
                : one ? "YOUR WEEK / ON THE *WATER" : "THIS WEEK / ON THE *WATER";
        String sub = total < 1f ? "Every minute counts."
                : one ? "Keep the streak going."
                : "Family total: " + duration(total) + " this week.";
        return new Scene(Kind.FAMILY, Theme.BURST, head, sub, null, null, 0xFF2D8CFF, FAMILY_SECONDS);
    }

    static String duration(float minutes) {
        int m = Math.round(minutes);
        if (m < 60) {
            return m + " min";
        }
        return (m / 60) + " h " + (m % 60) + " min";
    }

    private Scene words(String head, String sub, Rower who) {
        return new Scene(Kind.WORDS, nextTheme(), head, sub, null, who, nextTint(), WORDS_SECONDS);
    }

    private Theme nextTheme() {
        Theme[] all = Theme.values();
        return all[themeTurn++ % all.length];
    }

    private int nextTint() {
        return TINTS[tintTurn++ % TINTS.length];
    }

    private String[] pickFresh(String[][] pool) {
        for (int tries = 0; tries < 40; tries++) {
            String[] line = pool[rnd.nextInt(pool.length)];
            if (!recent.contains(line[0])) {
                remember(line[0]);
                return line;
            }
        }
        String[] line = pool[rnd.nextInt(pool.length)];
        remember(line[0]);
        return line;
    }

    private void remember(String head) {
        recent.add(head);
        while (recent.size() > 12) {
            recent.remove(0);
        }
    }

    /* ---------- markup ---------- */

    /** One word of a head line. */
    static final class Word {
        final String text;
        final boolean accent;
        final int line;

        Word(String text, boolean accent, int line) {
            this.text = text;
            this.accent = accent;
            this.line = line;
        }
    }

    /** Splits head markup into words, each tagged with its forced line. */
    static List<Word> parse(String head) {
        List<Word> out = new ArrayList<>();
        String[] lines = head.split(" / ");
        for (int li = 0; li < lines.length; li++) {
            for (String w : lines[li].trim().split("\\s+")) {
                if (w.isEmpty()) {
                    continue;
                }
                boolean accent = w.startsWith("*");
                String text = accent ? w.substring(1) : w;
                if (!text.isEmpty()) {
                    out.add(new Word(text, accent, li));
                }
            }
        }
        return out;
    }
}

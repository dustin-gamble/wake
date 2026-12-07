package com.codex.waterrowerdiagnostic;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Offline checks for the attract screen's script: the cycle, the games, the personal lines. */
public class AttractScriptTest {

    private static int failures;

    public static void main(String[] args) {
        cycleAlternatesWordsAndGames();
        everyGameShownBeforeRepeats();
        hookLeadsIntoItsGame();
        personalLinesUseTheRowersNumbers();
        noRowersNoGamesStillRuns();
        mondayShowsLastWeek();
        markupParses();
        if (failures > 0) {
            System.out.println("\n" + failures + " check(s) FAILED");
            System.exit(1);
        }
        System.out.println("\nAll attract checks passed");
    }

    private static List<AttractScript.Game> games(int n) {
        String[] titles = {"ZOMBIE RUN", "ROW RUNNER", "STARSHIP", "DUNGEON", "SKYLINE", "RIVER",
                "CANYON", "WAVE RIDER", "ROCKET LAUNCH", "MEGA PULL", "RACE", "HEAD RACE"};
        List<AttractScript.Game> out = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            out.add(new AttractScript.Game(titles[i], 0xFF00FF00, i % 2 == 0 ? null : "YOUR BEST  1 m"));
        }
        return out;
    }

    private static List<AttractScript.Rower> family() {
        List<AttractScript.Rower> out = new ArrayList<>();
        out.add(new AttractScript.Rower("Alex", 0xFF2D8CFF, 0f, 42f, 80f, 60f, 4, 1, 123.4f, 7, 120));
        out.add(new AttractScript.Rower("Sam", 0xFFFF7A3D, 12f, 12f, 30f, 60f, 1, 0, 2.5f, 2, 40));
        out.add(new AttractScript.Rower("Kid", 0xFF2EC27E, 0f, 0f, 0f, 60f, 0, -1, 0f, 1, 50));
        return out;
    }

    private static void cycleAlternatesWordsAndGames() {
        AttractScript s = new AttractScript(family(), games(8), 1);
        boolean ok = true;
        int families = 0;
        for (int i = 0; i < 64; i++) {
            AttractScript.Scene sc = s.next();
            boolean demo = sc.kind == AttractScript.Kind.DEMO;
            if (demo != (i % 2 == 1)) ok = false;
            if (sc.kind == AttractScript.Kind.FAMILY) families++;
            if (sc.seconds < 5f || sc.head == null || sc.head.isEmpty()) ok = false;
            if (sc.head.contains("{") || (sc.sub != null && sc.sub.contains("{"))) ok = false;
        }
        check("words and games alternate, every scene has a head", ok, true);
        check("household board once per eight scenes", families, 8);
    }

    private static void everyGameShownBeforeRepeats() {
        AttractScript s = new AttractScript(family(), games(8), 5);
        boolean ok = true;
        String prev = null;
        for (int round = 0; round < 6; round++) {
            Set<String> seen = new HashSet<>();
            while (seen.size() < 8) {
                AttractScript.Scene sc = s.next();
                if (sc.kind != AttractScript.Kind.DEMO) continue;
                if (!seen.add(sc.game.title)) ok = false;
                if (sc.game.title.equals(prev)) ok = false;
                prev = sc.game.title;
            }
        }
        check("each game once per round, never twice running", ok, true);
    }

    private static void hookLeadsIntoItsGame() {
        AttractScript s = new AttractScript(family(), games(12), 9);
        int hooks = 0;
        int matched = 0;
        AttractScript.Scene last = null;
        for (int i = 0; i < 160; i++) {
            AttractScript.Scene sc = s.next();
            if (i % 8 == 3 && last != null && last.tint == sc.game.colour && last.who == null
                    && !last.sub.equals(AttractScript.hookSub("nothing"))) {
                hooks++;
                if (last.sub.equals(sc.sub)) matched++;
            }
            last = sc;
        }
        check("hook lines set up the game that follows", hooks > 0 && matched == hooks, true);
    }

    private static void personalLinesUseTheRowersNumbers() {
        List<String[]> lines = AttractScript.personalLines(family().get(0));
        boolean streak = false;
        boolean km = false;
        for (String[] l : lines) {
            if (l[0].startsWith("4-DAY")) streak = l[1].startsWith("Alex");
            if (l[0].startsWith("123 KM")) km = l[1].contains("marathons");
        }
        check("streak line for a 4-day streak not yet rowed today", streak, true);
        check("kilometres compared to marathons", km, true);
        check("a rower who never rowed gets no personal lines",
                AttractScript.personalLines(family().get(2)).size(), 0);
        check("2.5 km as running-track laps", AttractScript.compare(2.5f), "6 laps of a running track");
    }

    private static void noRowersNoGamesStillRuns() {
        AttractScript s = new AttractScript(new ArrayList<AttractScript.Rower>(),
                new ArrayList<AttractScript.Game>(), 3);
        boolean ok = true;
        for (int i = 0; i < 40; i++) {
            AttractScript.Scene sc = s.next();
            if (sc.kind != AttractScript.Kind.WORDS) ok = false;
        }
        check("with no rowers and no clips it is all words", ok, true);
    }

    private static void mondayShowsLastWeek() {
        List<AttractScript.Rower> rs = new ArrayList<>();
        rs.add(new AttractScript.Rower("Alex", 0xFF2D8CFF, 0f, 0f, 95f, 60f, 3, 1, 50f, 4, 10));
        rs.add(new AttractScript.Rower("Sam", 0xFFFF7A3D, 0f, 0f, 20f, 60f, 0, 2, 5f, 2, 10));
        AttractScript s = new AttractScript(rs, games(4), 2);
        AttractScript.Scene board = null;
        for (int i = 0; i < 8; i++) {
            AttractScript.Scene sc = s.next();
            if (sc.kind == AttractScript.Kind.FAMILY) board = sc;
        }
        check("a new week nobody has rowed shows last week's board",
                board != null && board.lastWeek && board.head.startsWith("LAST WEEK"), true);
    }

    private static void markupParses() {
        List<AttractScript.Word> w = AttractScript.parse("LEGS. / BACK. / ARMS. / *GO!");
        check("four words", w.size(), 4);
        check("forced lines", w.get(3).line, 3);
        check("accent marked and stripped", w.get(3).accent + " " + w.get(3).text, "true GO!");
    }

    private static void check(String name, Object got, Object want) {
        boolean ok = got.equals(want);
        if (!ok) failures++;
        System.out.println((ok ? "ok   " : "FAIL ") + name + (ok ? "" : "  got " + got + " want " + want));
    }
}

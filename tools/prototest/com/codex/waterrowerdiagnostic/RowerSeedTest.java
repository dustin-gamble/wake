package com.codex.waterrowerdiagnostic;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/** Plain-javac checks for {@link RowerSeed}. Names here are made up. */
public final class RowerSeedTest {

    private static int failures;

    public static void main(String[] args) {
        List<String> fresh = Collections.singletonList("Rower");

        RowerSeed.Plan p = RowerSeed.plan("Ann, Bo,Cy , Di", null, "Rower", fresh, 11);
        check("primary takes the first name", p.renamePrimaryTo, "Ann");
        check("the rest are created in order", p.create, Arrays.asList("Bo", "Cy", "Di"));

        check("an applied seed is not applied again",
                RowerSeed.plan("Ann,Bo,Cy,Di", "Ann,Bo,Cy,Di", "Ann", Arrays.asList("Ann", "Bo", "Cy"), 9).isEmpty(), true);

        RowerSeed.Plan named = RowerSeed.plan("Ann,Bo", null, "Grandpa", Collections.singletonList("Grandpa"), 11);
        check("a chosen primary name is never overwritten", named.renamePrimaryTo, null);
        check("and the seed's first name is added instead", named.create, Arrays.asList("Ann", "Bo"));

        RowerSeed.Plan partial = RowerSeed.plan("Ann,Bo,Cy", null, "Rower", Arrays.asList("Rower", "bo"), 10);
        check("an existing name in another case is not duplicated", partial.create, Arrays.asList("Cy"));
        check("primary still renamed", partial.renamePrimaryTo, "Ann");

        RowerSeed.Plan already = RowerSeed.plan("Ann,Bo", null, "Rower", Arrays.asList("Rower", "Ann"), 10);
        check("primary not renamed onto a name another rower has", already.renamePrimaryTo, null);
        check("nothing duplicated", already.create, Arrays.asList("Bo"));

        RowerSeed.Plan changed = RowerSeed.plan("Ann,Bo,Cy,Di,Ed", "Ann,Bo,Cy,Di", "Ann",
                Arrays.asList("Ann", "Bo", "Cy"), 9);
        check("a changed seed adds only who is missing (Di was deleted on the tablet, comes back)",
                changed.create, Arrays.asList("Di", "Ed"));

        check("room caps creation", RowerSeed.plan("Ann,Bo,Cy", null, "Rower", fresh, 1).create,
                Arrays.asList("Bo"));
        check("empty seed does nothing", RowerSeed.plan("", null, "Rower", fresh, 11).isEmpty(), true);
        check("null seed does nothing", RowerSeed.plan(null, null, "Rower", fresh, 11).isEmpty(), true);
        check("blanks and repeats dropped", RowerSeed.names(" Ann ,, ann, Bo  Bo "),
                Arrays.asList("Ann", "Bo Bo"));

        if (failures > 0) {
            System.out.println("\n" + failures + " check(s) FAILED");
            System.exit(1);
        }
        System.out.println("RowerSeedTest: all checks passed");
    }

    private static void check(String label, Object actual, Object expected) {
        boolean ok = actual == null ? expected == null : actual.equals(expected);
        System.out.println((ok ? "  ok   " : "  FAIL ") + label + (ok ? "" : "  got " + actual + " want " + expected));
        if (!ok) {
            failures++;
        }
    }
}

package com.codex.waterrowerdiagnostic;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The household's rowers, set up without anyone typing on the tablet (3.32).
 *
 * <p>The names come from the gitignored {@code .rowers} file on the laptop and are compiled into
 * the <b>local</b> build only ({@code BuildConfig.SEED_ROWERS}); the public APK and the repo never
 * carry them. The first name is the primary rower - the one whose log feeds the health-log gist -
 * and takes over the original "Rower" profile, keeping its id and every record in it.
 *
 * <p>Pure Java so the rules are tested under plain javac. The rules exist so a seed can never
 * undo what someone did on the tablet:
 * <ul>
 *   <li>A seed is applied once. Delete a rower on the tablet and the same seed does not bring
 *       them back; only a changed seed is looked at again.</li>
 *   <li>The primary is renamed only while it still has the default name - never over a name
 *       someone chose.</li>
 *   <li>Names already present (any case) are not created twice.</li>
 * </ul>
 */
final class RowerSeed {

    /** The name {@link RowerProfiles} gives the first profile when nobody has named it. */
    static final String DEFAULT_NAME = "Rower";

    /** What to do: rename the primary (or null) and create these, in order. */
    static final class Plan {
        final String renamePrimaryTo;
        final List<String> create;

        Plan(String renamePrimaryTo, List<String> create) {
            this.renamePrimaryTo = renamePrimaryTo;
            this.create = create;
        }

        boolean isEmpty() {
            return renamePrimaryTo == null && create.isEmpty();
        }
    }

    private RowerSeed() {
    }

    /** The names in a seed: comma-separated, trimmed, blanks and repeats dropped. */
    static List<String> names(String seed) {
        List<String> out = new ArrayList<>();
        if (seed == null) {
            return out;
        }
        String[] parts = seed.split(",");
        for (int i = 0; i < parts.length; i++) {
            String n = parts[i].trim().replaceAll("\\s+", " ");
            if (!n.isEmpty() && indexOf(out, n) < 0) {
                out.add(n);
            }
        }
        return out;
    }

    /**
     * @param seed        the compiled-in seed, may be empty
     * @param appliedSeed the seed applied last time (null if none)
     * @param primaryName the primary profile's current name
     * @param existing    every profile's current name, primary included
     * @param room        how many more profiles may be created
     */
    static Plan plan(String seed, String appliedSeed, String primaryName, List<String> existing, int room) {
        List<String> want = names(seed);
        List<String> create = new ArrayList<>();
        if (want.isEmpty() || seed.trim().equals(appliedSeed == null ? null : appliedSeed.trim())) {
            return new Plan(null, create);
        }
        List<String> have = new ArrayList<>(existing);
        String rename = null;
        String first = want.get(0);
        if (DEFAULT_NAME.equalsIgnoreCase(primaryName == null ? "" : primaryName.trim())
                && indexOf(have, first) < 0) {
            rename = first;
            int at = indexOf(have, primaryName);
            if (at >= 0) {
                have.remove(at);
            }
            have.add(first);
        }
        for (int i = 0; i < want.size() && create.size() < room; i++) {
            String n = want.get(i);
            if (indexOf(have, n) < 0) {
                create.add(n);
                have.add(n);
            }
        }
        return new Plan(rename, create);
    }

    private static int indexOf(List<String> list, String name) {
        String key = name == null ? "" : name.trim().toLowerCase(Locale.US);
        for (int i = 0; i < list.size(); i++) {
            String s = list.get(i);
            if (s != null && s.trim().toLowerCase(Locale.US).equals(key)) {
                return i;
            }
        }
        return -1;
    }
}

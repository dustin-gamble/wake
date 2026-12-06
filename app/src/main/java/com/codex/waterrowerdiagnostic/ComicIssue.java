package com.codex.waterrowerdiagnostic;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * One comic issue, parsed from JSON (format in COMICS.md). Pure Java: the tablet and the Mac
 * harness read issues with the same code, and {@link #validate()} is what keeps a hand- or
 * agent-written issue from reaching the tablet with a name the art cannot draw or a bubble too
 * long to read from the seat.
 */
final class ComicIssue {

    static final int PANELS_PER_PAGE = 4;
    static final int MAX_PAGES = 40;
    static final int MAX_CAPTION = 100;
    static final int MAX_SAY = 80;
    static final int MAX_SAYS = 2;
    static final int MAX_WORDS = 34;
    static final int MAX_CAST = 4;
    static final int MAX_PROPS = 6;
    static final int MAX_HEADLINE = 60;
    static final int MAX_SFX = 12;
    /** A daily paper is read in one sitting: up to 10 pages, 40 stories, about 15 minutes. */
    static final int MAX_DAILY_PAGES = 10;

    String id = "";
    String kind = "story";
    String title = "";
    String subtitle = "";
    String date = "";
    String blurb = "";
    int number = 1;
    final Palette palette = new Palette();
    final Map<String, CastDef> cast = new LinkedHashMap<>();
    Panel cover;
    final List<Page> pages = new ArrayList<>();
    final List<Source> sources = new ArrayList<>();
    /** Parse problems that are not structural (unknown keys are ignored, not listed). */
    final List<String> parseNotes = new ArrayList<>();

    static final class Palette {
        int paper = 0xFFFFF8E7;
        int ink = 0xFF14121A;
        int accent = 0xFFE8483B;
        int caption = 0xFFFFE9A8;
    }

    static final class CastDef {
        String id = "";
        String name = "";
        String type = "person";
        String species = "";
        String size = "adult";
        String hairStyle = "short";
        String hat = "none";
        // 0 = not given: the art picks a natural colour for the type and species (a cat is not blue).
        int skin;
        int hair;
        int top;
        int bottom;
        int accent;
        final List<String> extras = new ArrayList<>();
    }

    static final class Page {
        String title = "";
        final Panel[] panels = new Panel[PANELS_PER_PAGE];
    }

    static final class CastRef {
        String id = "";
        float x = 0.5f;
        /** Fraction of the panel height to raise the figure off the ground line (jumping, flying, a ledge). */
        float lift;
        String pose = "stand";
        String expr = "neutral";
        /** Which way they look: "left" or "right". */
        String face = "right";
        String holding = "";
        final List<String> fx = new ArrayList<>();
    }

    static final class PropRef {
        String id = "";
        float x = 0.5f;
        float lift;
        float scale = 1f;
        boolean flip;
        boolean front;
        int colour;
        String label = "";
    }

    static final class Say {
        String who = "";
        String text = "";
        String style = "say";
    }

    static final class Source {
        String title = "";
        String publisher = "";
        String url = "";
        String date = "";
    }

    static final class Panel {
        String scene = "white";
        String time = "day";
        String weather = "clear";
        String shot = "wide";
        final List<CastRef> cast = new ArrayList<>();
        final List<PropRef> props = new ArrayList<>();
        final List<String> fx = new ArrayList<>();
        String caption = "";
        boolean captionBottom;
        final List<Say> say = new ArrayList<>();
        String sfx = "";
        String icon = "";
        int tint;
        String headline = "";
        String kicker = "";
        /** Variant used when the rower was pulling hard into this panel, or null. */
        Panel fast;
        /** Variant used when the rower was rowing easy into this panel, or null. */
        Panel easy;
        /** Fixed per panel, so the pencil, ink and colour passes draw identical geometry. */
        long seed;

        /** This panel as the rower will see it, given how they rowed into it: -1 easy, 0 normal, 1 hard. */
        Panel resolve(int effort) {
            if (effort > 0 && fast != null) {
                return fast;
            }
            if (effort < 0 && easy != null) {
                return easy;
            }
            return this;
        }

        int words() {
            int n = countWords(caption) + countWords(headline);
            for (Say s : say) {
                n += countWords(s.text);
            }
            return n;
        }
    }

    /* ---------------------------------------------------------------- parse */

    static ComicIssue parse(String json) {
        Map<String, Object> root = MiniJson.object(MiniJson.parse(json));
        ComicIssue c = new ComicIssue();
        c.id = MiniJson.str(root, "id", "");
        c.kind = MiniJson.str(root, "kind", "story");
        c.title = MiniJson.str(root, "title", "");
        c.subtitle = MiniJson.str(root, "subtitle", "");
        c.date = MiniJson.str(root, "date", "");
        c.blurb = MiniJson.str(root, "blurb", "");
        c.number = (int) MiniJson.num(root, "number", 1);
        Map<String, Object> pal = MiniJson.object(root.get("palette"));
        c.palette.paper = colour(pal.get("paper"), c.palette.paper);
        c.palette.ink = colour(pal.get("ink"), c.palette.ink);
        c.palette.accent = colour(pal.get("accent"), c.palette.accent);
        c.palette.caption = colour(pal.get("caption"), c.palette.caption);
        for (Map.Entry<String, Object> e : MiniJson.object(root.get("cast")).entrySet()) {
            Map<String, Object> m = MiniJson.object(e.getValue());
            CastDef d = new CastDef();
            d.id = e.getKey();
            d.name = MiniJson.str(m, "name", d.id.toUpperCase(Locale.US));
            d.type = MiniJson.str(m, "type", "person");
            d.species = MiniJson.str(m, "species", "");
            d.size = MiniJson.str(m, "size", "adult");
            d.hairStyle = MiniJson.str(m, "hairStyle", d.hairStyle);
            d.hat = MiniJson.str(m, "hat", "none");
            d.skin = colour(m.get("skin"), 0);
            d.hair = colour(m.get("hair"), 0);
            d.top = colour(m.get("top"), 0);
            d.bottom = colour(m.get("bottom"), 0);
            d.accent = colour(m.get("accent"), 0);
            for (Object o : MiniJson.array(m.get("extras"))) {
                if (o instanceof String) {
                    d.extras.add((String) o);
                }
            }
            c.cast.put(d.id, d);
        }
        if (root.get("cover") instanceof Map) {
            c.cover = panel(MiniJson.object(root.get("cover")), c.id + "/cover");
        }
        List<Object> pages = MiniJson.array(root.get("pages"));
        for (int p = 0; p < pages.size(); p++) {
            Map<String, Object> pm = MiniJson.object(pages.get(p));
            Page page = new Page();
            page.title = MiniJson.str(pm, "title", "");
            List<Object> panels = MiniJson.array(pm.get("panels"));
            for (int k = 0; k < PANELS_PER_PAGE; k++) {
                page.panels[k] = k < panels.size()
                        ? panel(MiniJson.object(panels.get(k)), c.id + "/" + p + "/" + k)
                        : null;
            }
            if (panels.size() != PANELS_PER_PAGE) {
                c.parseNotes.add("page " + (p + 1) + " has " + panels.size() + " panels, needs " + PANELS_PER_PAGE);
            }
            c.pages.add(page);
        }
        for (Object o : MiniJson.array(root.get("sources"))) {
            Map<String, Object> m = MiniJson.object(o);
            Source s = new Source();
            s.title = MiniJson.str(m, "title", "");
            s.publisher = MiniJson.str(m, "publisher", "");
            s.url = MiniJson.str(m, "url", "");
            s.date = MiniJson.str(m, "date", "");
            c.sources.add(s);
        }
        return c;
    }

    private static Panel panel(Map<String, Object> m, String seedKey) {
        Panel p = panelFields(m, seedKey);
        if (m.get("fast") instanceof Map) {
            p.fast = panelFields(merged(m, MiniJson.object(m.get("fast"))), seedKey);
        }
        if (m.get("easy") instanceof Map) {
            p.easy = panelFields(merged(m, MiniJson.object(m.get("easy"))), seedKey);
        }
        return p;
    }

    private static Map<String, Object> merged(Map<String, Object> base, Map<String, Object> over) {
        Map<String, Object> m = new LinkedHashMap<>(base);
        m.remove("fast");
        m.remove("easy");
        m.putAll(over);
        return m;
    }

    private static Panel panelFields(Map<String, Object> m, String seedKey) {
        Panel p = new Panel();
        p.scene = MiniJson.str(m, "scene", "white");
        p.time = MiniJson.str(m, "time", "day");
        p.weather = MiniJson.str(m, "weather", "clear");
        p.shot = MiniJson.str(m, "shot", "wide");
        p.caption = MiniJson.str(m, "caption", "");
        p.captionBottom = "bottom".equals(MiniJson.str(m, "captionAt", "top"));
        p.sfx = MiniJson.str(m, "sfx", "");
        p.icon = MiniJson.str(m, "icon", "");
        p.tint = colour(m.get("tint"), 0);
        p.headline = MiniJson.str(m, "headline", "");
        p.kicker = MiniJson.str(m, "kicker", "");
        p.seed = seedOf(seedKey + "/" + MiniJson.num(m, "seed", 0));
        for (Object o : MiniJson.array(m.get("cast"))) {
            Map<String, Object> cm = MiniJson.object(o);
            CastRef r = new CastRef();
            r.id = MiniJson.str(cm, "id", "");
            r.x = (float) MiniJson.num(cm, "x", 0.5);
            r.lift = (float) MiniJson.num(cm, "lift", 0);
            r.pose = MiniJson.str(cm, "pose", "stand");
            r.expr = MiniJson.str(cm, "expr", "neutral");
            r.face = MiniJson.str(cm, "face", r.x > 0.55f ? "left" : "right");
            r.holding = MiniJson.str(cm, "holding", "");
            for (Object f : MiniJson.array(cm.get("fx"))) {
                if (f instanceof String) {
                    r.fx.add((String) f);
                }
            }
            p.cast.add(r);
        }
        for (Object o : MiniJson.array(m.get("props"))) {
            Map<String, Object> pm = MiniJson.object(o);
            PropRef r = new PropRef();
            r.id = MiniJson.str(pm, "id", "");
            r.x = (float) MiniJson.num(pm, "x", 0.5);
            r.lift = (float) MiniJson.num(pm, "lift", 0);
            r.scale = (float) MiniJson.num(pm, "scale", 1);
            r.flip = MiniJson.bool(pm, "flip", false);
            r.front = MiniJson.bool(pm, "front", false);
            r.colour = colour(pm.get("colour"), 0);
            r.label = MiniJson.str(pm, "label", "");
            p.props.add(r);
        }
        for (Object o : MiniJson.array(m.get("fx"))) {
            if (o instanceof String) {
                p.fx.add((String) o);
            }
        }
        for (Object o : MiniJson.array(m.get("say"))) {
            Map<String, Object> sm = MiniJson.object(o);
            Say s = new Say();
            s.who = MiniJson.str(sm, "who", "");
            s.text = MiniJson.str(sm, "text", "");
            s.style = MiniJson.str(sm, "style", "say");
            p.say.add(s);
        }
        return p;
    }

    static int colour(Object o, int fallback) {
        if (!(o instanceof String)) {
            return fallback;
        }
        String s = ((String) o).trim();
        if (s.startsWith("#")) {
            s = s.substring(1);
        }
        try {
            if (s.length() == 6) {
                return 0xFF000000 | Integer.parseInt(s, 16);
            }
            if (s.length() == 8) {
                return (int) Long.parseLong(s, 16);
            }
        } catch (NumberFormatException ignored) {
            // fall through
        }
        return fallback;
    }

    /** FNV-1a, so a panel's seed does not depend on the JVM's String.hashCode. */
    static long seedOf(String key) {
        long h = 0xcbf29ce484222325L;
        for (int k = 0; k < key.length(); k++) {
            h ^= key.charAt(k);
            h *= 0x100000001b3L;
        }
        return h;
    }

    static int countWords(String s) {
        if (s == null) {
            return 0;
        }
        int n = 0;
        boolean in = false;
        for (int k = 0; k < s.length(); k++) {
            boolean w = !Character.isWhitespace(s.charAt(k));
            if (w && !in) {
                n++;
            }
            in = w;
        }
        return n;
    }

    int panelCount() {
        return pages.size() * PANELS_PER_PAGE;
    }

    /** A daily paper (3.33): collectable, one a day, id {@code daily-YYYY-MM-DD}. */
    boolean isDaily() {
        return "daily".equals(kind);
    }

    /** News and daily papers share the news rules: sources listed, no real people drawn. */
    boolean isNewsLike() {
        return "news".equals(kind) || "daily".equals(kind);
    }

    /** The categories this issue's panels carry, in the order they first appear. */
    List<String> categories() {
        List<String> out = new ArrayList<>();
        for (Page page : pages) {
            for (Panel p : page.panels) {
                int k = p == null ? -1 : ComicVocab.category(p.kicker);
                if (k >= 0 && !out.contains(ComicVocab.CATEGORIES.get(k))) {
                    out.add(ComicVocab.CATEGORIES.get(k));
                }
            }
        }
        return out;
    }

    /** Whether s is a real calendar date written YYYY-MM-DD. */
    static boolean isDate(String s) {
        if (s == null || !s.matches("\\d{4}-\\d{2}-\\d{2}")) {
            return false;
        }
        java.text.SimpleDateFormat f = new java.text.SimpleDateFormat("yyyy-MM-dd", Locale.US);
        f.setLenient(false);
        try {
            f.parse(s);
            return true;
        } catch (java.text.ParseException e) {
            return false;
        }
    }

    /* ---------------------------------------------------------------- validate */

    /** Every problem found, as readable lines; empty means the issue is fit to ship. */
    List<String> validate() {
        List<String> out = new ArrayList<>(parseNotes);
        if (!id.matches("[a-z0-9][a-z0-9-]{0,39}")) {
            out.add("id '" + id + "' must be lowercase letters, digits and dashes");
        }
        if (!ComicVocab.KINDS.contains(kind)) {
            out.add("kind must be one of " + ComicVocab.KINDS);
        }
        if (isDaily()) {
            // A daily is collected by its date, so the id, the date and the calendar must agree.
            if (!isDate(date)) {
                out.add("a daily needs date YYYY-MM-DD, got '" + date + "'");
            } else if (!id.equals("daily-" + date)) {
                out.add("a daily's id must be daily-" + date + " (daily-YYYY-MM-DD, the date's own)");
            }
            if (pages.size() > MAX_DAILY_PAGES) {
                out.add("a daily has at most " + MAX_DAILY_PAGES + " pages");
            }
        }
        if (title.isEmpty() || title.length() > 28) {
            out.add("title must be 1-28 characters (cover lettering)");
        }
        if (subtitle.length() > 48) {
            out.add("subtitle over 48 characters");
        }
        if (blurb.length() > 160) {
            out.add("blurb over 160 characters");
        }
        if (pages.isEmpty() || pages.size() > MAX_PAGES) {
            out.add("needs 1-" + MAX_PAGES + " pages");
        }
        if (isNewsLike() && sources.isEmpty()) {
            out.add("a " + kind + " issue must list its sources");
        }
        for (Source s : sources) {
            if (s.url.isEmpty() || s.publisher.isEmpty()) {
                out.add("source '" + s.title + "' needs a publisher and url");
            }
        }
        for (CastDef d : cast.values()) {
            String w = "cast " + d.id + ": ";
            if (!ComicVocab.CAST_TYPES.contains(d.type)) {
                out.add(w + "unknown type " + d.type);
            }
            if (d.type.equals("robot") && !ComicVocab.ROBOT_KINDS.contains(d.species)) {
                out.add(w + "robot species must be one of " + ComicVocab.ROBOT_KINDS);
            }
            if (d.type.equals("animal") && !ComicVocab.ANIMALS.contains(d.species)) {
                out.add(w + "animal species must be one of " + ComicVocab.ANIMALS);
            }
            if (d.type.equals("creature") && !ComicVocab.CREATURES.contains(d.species)) {
                out.add(w + "creature species must be one of " + ComicVocab.CREATURES);
            }
            if (!ComicVocab.SIZES.contains(d.size)) {
                out.add(w + "unknown size " + d.size);
            }
            if (!ComicVocab.HAIR.contains(d.hairStyle)) {
                out.add(w + "unknown hairStyle " + d.hairStyle);
            }
            if (!ComicVocab.HATS.contains(d.hat)) {
                out.add(w + "unknown hat " + d.hat);
            }
            for (String x : d.extras) {
                if (!ComicVocab.EXTRAS.contains(x)) {
                    out.add(w + "unknown extra " + x);
                }
            }
            if (d.name.length() > 16) {
                out.add(w + "name over 16 characters");
            }
        }
        if (cover != null) {
            checkPanel(out, "cover", cover);
        } else {
            out.add("no cover");
        }
        for (int p = 0; p < pages.size(); p++) {
            Page page = pages.get(p);
            if (page.title.length() > 32) {
                out.add("page " + (p + 1) + " title over 32 characters");
            }
            for (int k = 0; k < PANELS_PER_PAGE; k++) {
                Panel pn = page.panels[k];
                if (pn == null) {
                    continue;
                }
                String where = "page " + (p + 1) + " panel " + (k + 1);
                checkPanel(out, where, pn);
                if (pn.fast != null) {
                    checkPanel(out, where + " (fast)", pn.fast);
                }
                if (pn.easy != null) {
                    checkPanel(out, where + " (easy)", pn.easy);
                }
            }
            if (isDaily()) {
                checkDailyPage(out, p, page);
            }
        }
        return out;
    }

    /**
     * A daily page is four stories from four different categories, each panel's kicker naming its
     * category - the colour the rower reads first, and what the box waiting to be uncovered shows.
     */
    private void checkDailyPage(List<String> out, int p, Page page) {
        List<String> seen = new ArrayList<>();
        for (int k = 0; k < PANELS_PER_PAGE; k++) {
            Panel pn = page.panels[k];
            if (pn == null) {
                continue;
            }
            String where = "page " + (p + 1) + " panel " + (k + 1) + ": ";
            for (Panel v : new Panel[]{pn, pn.fast, pn.easy}) {
                if (v != null && ComicVocab.category(v.kicker) < 0) {
                    out.add(where + "a daily panel's kicker must be a category, one of " + ComicVocab.CATEGORIES
                            + ", got '" + v.kicker + "'");
                    break;
                }
            }
            int cat = ComicVocab.category(pn.kicker);
            if (cat >= 0) {
                String name = ComicVocab.CATEGORIES.get(cat);
                if (seen.contains(name)) {
                    out.add(where + name + " twice on one page (a daily page is four different categories)");
                }
                seen.add(name);
            }
        }
    }

    private void checkPanel(List<String> out, String where, Panel p) {
        String w = where + ": ";
        if (!ComicVocab.SCENES.contains(p.scene)) {
            out.add(w + "unknown scene " + p.scene);
        }
        if (!ComicVocab.TIMES.contains(p.time)) {
            out.add(w + "unknown time " + p.time);
        }
        if (!ComicVocab.WEATHER.contains(p.weather)) {
            out.add(w + "unknown weather " + p.weather);
        }
        if (!ComicVocab.SHOTS.contains(p.shot)) {
            out.add(w + "unknown shot " + p.shot);
        }
        if (p.scene.equals("icon") && !ComicVocab.ICONS.contains(p.icon)) {
            out.add(w + "icon scene needs an icon from the list, got '" + p.icon + "'");
        }
        if (!p.scene.equals("icon") && !p.icon.isEmpty()) {
            out.add(w + "icon set on a non-icon scene");
        }
        if (p.cast.size() > MAX_CAST) {
            out.add(w + "more than " + MAX_CAST + " cast");
        }
        if (isNewsLike() && !p.cast.isEmpty()) {
            for (CastRef r : p.cast) {
                CastDef d = cast.get(r.id);
                if (d != null && d.type.equals("person")) {
                    out.add(w + "news panels draw no people (use the reporter mascot or icons)");
                    break;
                }
            }
        }
        for (CastRef r : p.cast) {
            String c = w + "cast " + r.id + " ";
            if (!cast.containsKey(r.id)) {
                out.add(c + "is not in the issue's cast");
            }
            if (r.x < 0f || r.x > 1f) {
                out.add(c + "x must be 0..1");
            }
            if (r.lift < 0f || r.lift > 0.8f) {
                out.add(c + "lift must be 0..0.8");
            }
            if (!ComicVocab.POSES.contains(r.pose)) {
                out.add(c + "unknown pose " + r.pose);
            }
            if (!ComicVocab.EXPRESSIONS.contains(r.expr)) {
                out.add(c + "unknown expr " + r.expr);
            }
            if (!r.face.equals("left") && !r.face.equals("right")) {
                out.add(c + "face must be left or right");
            }
            if (!r.holding.isEmpty() && !ComicVocab.HELD.contains(r.holding)) {
                out.add(c + "cannot hold " + r.holding);
            }
            for (String f : r.fx) {
                if (!ComicVocab.CAST_FX.contains(f)) {
                    out.add(c + "unknown fx " + f);
                }
            }
        }
        if (p.props.size() > MAX_PROPS) {
            out.add(w + "more than " + MAX_PROPS + " props");
        }
        for (PropRef r : p.props) {
            if (!ComicVocab.PROPS.contains(r.id)) {
                out.add(w + "unknown prop " + r.id);
            }
            if (r.scale < 0.2f || r.scale > 4f) {
                out.add(w + "prop " + r.id + " scale must be 0.2..4");
            }
            if (r.label.length() > 14) {
                out.add(w + "prop label over 14 characters");
            }
        }
        for (String f : p.fx) {
            if (!ComicVocab.PANEL_FX.contains(f)) {
                out.add(w + "unknown fx " + f);
            }
        }
        if (p.caption.length() > MAX_CAPTION) {
            out.add(w + "caption over " + MAX_CAPTION + " characters (" + p.caption.length() + ")");
        }
        if (p.say.size() > MAX_SAYS) {
            out.add(w + "more than " + MAX_SAYS + " speech bubbles");
        }
        for (Say s : p.say) {
            if (s.text.isEmpty()) {
                out.add(w + "empty bubble");
            }
            if (s.text.length() > MAX_SAY) {
                out.add(w + "bubble over " + MAX_SAY + " characters (" + s.text.length() + "): " + s.text);
            }
            if (!ComicVocab.SAY_STYLES.contains(s.style)) {
                out.add(w + "unknown bubble style " + s.style);
            }
            if (!s.who.isEmpty() && !s.who.equals("off") && !cast.containsKey(s.who)) {
                out.add(w + "bubble from unknown cast " + s.who);
            }
        }
        if (p.sfx.length() > MAX_SFX) {
            out.add(w + "sfx over " + MAX_SFX + " characters");
        }
        if (p.headline.length() > MAX_HEADLINE) {
            out.add(w + "headline over " + MAX_HEADLINE + " characters");
        }
        if (p.kicker.length() > 16) {
            out.add(w + "kicker over 16 characters");
        }
        if (p.words() > MAX_WORDS) {
            out.add(w + p.words() + " words, more than " + MAX_WORDS + " (too long to read between strokes)");
        }
    }

    /** The ids of every cast member and prop an issue uses, for the harness's coverage report. */
    List<String> used() {
        List<String> u = new ArrayList<>();
        for (Page page : pages) {
            for (Panel p : page.panels) {
                if (p != null) {
                    u.add(p.scene);
                }
            }
        }
        Collections.sort(u);
        return u;
    }
}

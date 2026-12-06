package com.codex.waterrowerdiagnostic;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.MotionEvent;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TimeZone;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * COMICS (3.31): a four-square comic that draws itself while you row. The rower's idea - "each row
 * lights up the next box then goes to the next scene" - with the vitals strip kept above it.
 *
 * <p>A box lights up as a pencil sketch; strokes 1-3 wipe the ink across it, 4-5 wipe the colour,
 * and each stroke after that slides in a caption, a bubble or the sound effect (sized by how hard
 * that stroke was). The next box lights when this one is finished, read (0.45 s a word) and rowed
 * past (about 22 s at the rower's typical speed). A panel can have a fast and an easy version: the
 * power the rower puts into a box picks which they see, and the strip says so beforehand - the
 * stake in the next ten seconds.
 *
 * <p>Every stroke moves something (3.33, the rower: "every row see some sort of slider thing").
 * Once a box is drawn, each stroke slides a cover one notch off the NEXT box, uncovering its pencil
 * sketch; the notch lands where the real gate stands (distance rowed and reading time, whichever is
 * further behind), so the last notch is the box lighting - nothing is faked ahead of the gate.
 * Every slide runs over the drive, from {@link #strokePhase()}.
 *
 * <p>THE DAILY (3.33): a paper a day from the laptop, four categories a page, collected by reading
 * it to the end. Collection stamps are {@code comic.daily-YYYY-MM-DD.done} in the rower's own
 * records (each household rower has their own), so they outlive the paper's file.
 *
 * <p>GPU budget: every panel is baked to bitmaps on a background thread with a software Canvas
 * ({@link AndroidComicPen}); a frame is a handful of bitmap draws, clips, rects and some text - no
 * per-frame path art, no clipPath, no saveLayer. Memory: one 936x421 layer is ~1.6 MB; a page holds
 * about nine of them.
 */
final class ComicGame extends GameView {

    interface Host {
        /** The rower asked for more of a kind of comic; the laptop logs it for the next batch. */
        void requestComic(String kind);
    }

    static final String[] REQUEST_KINDS = {"SPACE", "MYSTERY", "COMEDY", "MONSTERS", "SPORTS", "NEWS"};

    private static final int M_LOADING = 0;
    private static final int M_SHELF = 1;
    private static final int M_COVER = 2;
    private static final int M_READ = 3;
    private static final int M_TURN = 4;
    private static final int M_END = 5;

    private static final int PAPER = 0xFFF4F1EA;
    private static final int TABLE = 0xFF141821;
    private static final int UNLIT = 0xFF1E2431;
    private static final int INK = 0xFF14121A;
    private static final int YELLOW = 0xFFFFE14D;
    private static final int STAMP_RED = 0xFFD9362B;
    private static final float TURN_SECONDS = 0.9f;
    /** A slide runs over one drive; the drive phase can only hurry it. */
    private static final float SLIDE_SECONDS = 0.8f;
    /** The curtain's last slide when the gate opens, between strokes. */
    private static final float FINAL_SLIDE = 0.45f;
    /** Lettering slides in over this long. */
    private static final float LETTER_SLIDE = 0.38f;
    /** The shelf's and the end card's last stroke lets its slide finish before opening. */
    private static final float OPEN_DELAY = 0.5f;
    /** The collection strip: days a page, and pages back (the tablet keeps 45 days of papers). */
    private static final int STRIP_DAYS = 14;
    private static final int STRIP_PAGES = 3;
    private static final TimeZone PACIFIC = TimeZone.getTimeZone("America/Los_Angeles");

    private final PersonalBests bests;
    private final Host host;
    private final Context ctx;
    private ExecutorService baker;
    /** Bumped whenever baked work becomes stale (new issue, stop), so late results are recycled. */
    private int generation;

    private List<ComicIssue> issues = new ArrayList<>();
    /** ComicLibrary.changes() as it stood just before {@link #issues} was loaded. */
    private int libraryChanges;
    /** A reload of the issue list is running off the UI thread. */
    private boolean reloading;
    /** Moves on start and stop, so a reload that finishes after the screen closed is dropped. */
    private int life;
    private int mode = M_LOADING;
    private double modeAt;

    // ---------------------------------------------------------------- the open issue
    private ComicIssue issue;
    private int page;
    /** Index of the box being drawn on this page; boxes before it are finished. */
    private int cur;
    /** Per box on this page: the version shown, -1 easy, 0 normal, 1 fast. */
    private final int[] effortOf = new int[4];
    private final Baked[] baked = new Baked[4];
    private Baked[] oldPage;
    private Bitmap bigCover;
    private final Set<String> pending = new HashSet<>();
    private double issueStartMeters;
    private double issueStartActive;
    private int issuePanelsRead;

    // ---------------------------------------------------------------- the box being drawn
    private boolean lit;
    private double litAt;
    private double metresAtLit;
    private int strokes;
    private final Slide inkSlide = new Slide();
    private final Slide colourSlide = new Slide();
    /** Frame values of the two slides, read by the drawing. */
    private float inkShown;
    private float colourShown;
    private int popped;
    private final double[] popAt = new double[8];
    /** When the box was fully drawn (the stroke that drew its last piece), or -1. */
    private double doneAt = -1;
    private double wattsSum;
    private int wattsN;
    private final Fx.Shake shake = new Fx.Shake();

    // ---------------------------------------------------------------- the curtain on the next box
    /** Where the cover over the next box stands, 0..1: moved one notch per stroke, to the gate. */
    private final Slide gateSlide = new Slide();
    private float gateShown;
    /** Where each stroke's notch landed, so the steps visibly add up. */
    private final float[] notches = new float[32];
    private int notchN;
    private double gateKickAt = -10;
    /** When the gate opened (the curtain's last slide), or -1; the box lights FINAL_SLIDE later. */
    private double finalAt = -1;
    /** The box now current was uncovered by the curtain, so its pencil is already showing. */
    private boolean revealed;
    /** When the current box lit, for the border flash. */
    private double lightAt = -10;
    /** The page turn started from the curtain, so the old page's first box shows the page card. */
    private boolean turnFromCurtain;

    // ---------------------------------------------------------------- shelf
    private final List<ComicIssue> shelf = new ArrayList<>();
    private final Map<String, Bitmap> covers = new HashMap<>();
    private final List<RectF> coverRects = new ArrayList<>();
    private final List<RectF> chipRects = new ArrayList<>();
    private ComicIssue selectedIssue;
    private int shelfStrokes;
    private final Slide shelfSlide = new Slide();
    private double shelfOpenAt = -1;
    private int endStrokes;
    private final Slide endSlide = new Slide();
    private double endOpenAt = -1;
    private String note = "";
    private double noteAt = -10;

    // ---------------------------------------------------------------- the daily and its collection
    /** Daily papers on the tablet, by date. */
    private final Map<String, ComicIssue> dailies = new HashMap<>();
    private ComicIssue newestDaily;
    private final Set<String> collectedDates = new HashSet<>();
    private String todayP = "";
    /** Pacific dates, today first, STRIP_DAYS * STRIP_PAGES of them. */
    private final List<String> stripDates = new ArrayList<>();
    private int stripPage;
    private final RectF dailyRect = new RectF();
    private final List<RectF> cellRects = new ArrayList<>();
    private final List<String> cellDates = new ArrayList<>();
    private final RectF olderRect = new RectF();
    private final RectF newerRect = new RectF();
    /** The end card: this finish collected the paper for the first time. */
    private boolean firstCollect;
    /** What the end card's five strokes open, worked out once when the issue ends. */
    private ComicIssue endNext;
    private boolean stampLanded;
    private double stampLandedAt = -10;

    private final Paint bmp = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint round = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();

    /**
     * One eased move from a value to a target, started by a stroke: it runs over the drive (a drive
     * is about 0.8 s), and the drive phase can hurry it but never pull it back.
     */
    private static final class Slide {
        float from;
        float to;
        double at = -100;
        /** strokePhase() when the slide started; above 0.9 the phase is ignored. */
        float phase0 = 2f;
        float dur = SLIDE_SECONDS;
        float reached = 1f;

        float progress(double t, float phase) {
            float p = (float) ((t - at) / dur);
            if (phase0 < 0.9f) {
                p = Math.max(p, (phase - phase0) / (1f - phase0));
            }
            p = Math.max(reached, Math.max(0f, Math.min(1f, p)));
            reached = p;
            return p;
        }

        float value(double t, float phase) {
            float p = progress(t, phase);
            if (p >= 1f) {
                return to;
            }
            float q = 1f - p;
            return from + (to - from) * (1f - q * q * q);
        }

        /** How much of the move is still to come, 1 at its start, 0 once still. */
        float motion(double t) {
            return to == from ? 0f : 1f - Math.max(0f, Math.min(1f, Math.max(reached, (float) ((t - at) / dur))));
        }

        void go(double t, float phase, float target, float seconds) {
            from = value(t, phase);
            to = target;
            at = t;
            phase0 = phase;
            dur = seconds;
            reached = 0f;
        }

        void snap(float v) {
            from = v;
            to = v;
            at = -100;
            reached = 1f;
        }
    }

    /** One box, baked: the three passes and each piece of lettering as its own small bitmap. */
    private static final class Baked {
        int pageIdx;
        int panelIdx;
        int effort;
        int w;
        int h;
        boolean finishedOnly;
        /** How big this box's sound effect was popped (the stroke's power), 0.7-1.3. */
        float sfxScale = 1f;
        Bitmap pencil;
        Bitmap ink;
        Bitmap colour;
        final List<ComicLetters.Element> els = new ArrayList<>();
        final List<Bitmap> elBmps = new ArrayList<>();

        void dropSketch() {
            if (pencil != null) {
                pencil.recycle();
                pencil = null;
            }
            if (ink != null) {
                ink.recycle();
                ink = null;
            }
        }

        void recycle() {
            dropSketch();
            if (colour != null) {
                colour.recycle();
                colour = null;
            }
            for (Bitmap b : elBmps) {
                if (b != null) {
                    b.recycle();
                }
            }
            elBmps.clear();
        }
    }

    ComicGame(Context context, PersonalBests bests, Host host) {
        super(context);
        this.ctx = context;
        this.bests = bests;
        this.host = host;
        line.setStyle(Paint.Style.STROKE);
        round.setStyle(Paint.Style.STROKE);
        round.setStrokeCap(Paint.Cap.ROUND);
        round.setStrokeJoin(Paint.Join.ROUND);
    }

    /* ================================================================ lifecycle */

    @Override
    protected void onStart() {
        generation++;
        life++;
        reloading = false;
        baker = Executors.newSingleThreadExecutor();
        mode = M_LOADING;
        final int gen = generation;
        baker.execute(() -> {
            // Read before loading: a sync that lands during the load moves it again, so the
            // frame check below reloads once more rather than missing the new issue.
            final int seen = ComicLibrary.changes();
            List<String> problems = new ArrayList<>();
            List<ComicIssue> all = ComicLibrary.loadAll(ctx, problems);
            post(() -> {
                if (gen == generation) {
                    issues = all;
                    libraryChanges = seen;
                    openShelf();
                    if (pendingOpen != null) {
                        String id = pendingOpen;
                        pendingOpen = null;
                        for (ComicIssue c : issues) {
                            if (c.id.equals(id)) {
                                openIssue(c, pendingPage);
                            }
                        }
                    }
                }
            });
        });
    }

    @Override
    protected void onStop() {
        saveProgress();
        generation++;
        life++;
        if (baker != null) {
            baker.shutdownNow();
        }
        recycleAll();
    }

    private String pendingOpen;
    private int pendingPage = -1;

    /** Emulator automation: open an issue straight from the launch extras. */
    void debugOpen(String id, int pageIdx) {
        pendingOpen = id;
        pendingPage = pageIdx;
    }

    private void recycleAll() {
        for (int k = 0; k < 4; k++) {
            if (baked[k] != null) {
                baked[k].recycle();
                baked[k] = null;
            }
        }
        if (nextPageFirst != null) {
            nextPageFirst.recycle();
            nextPageFirst = null;
        }
        recycleOldPage();
        for (Bitmap b : covers.values()) {
            b.recycle();
        }
        covers.clear();
        if (bigCover != null) {
            bigCover.recycle();
            bigCover = null;
        }
        pending.clear();
    }

    private void recycleOldPage() {
        if (oldPage != null) {
            for (Baked b : oldPage) {
                if (b != null) {
                    b.recycle();
                }
            }
            oldPage = null;
        }
    }

    /* ================================================================ persistence */

    private static String key(String id, String what) {
        return "comic." + id + "." + what;
    }

    private void saveProgress() {
        if (issue == null || mode == M_SHELF || mode == M_LOADING) {
            return;
        }
        if (mode == M_END) {
            return;
        }
        bests.putFloat(key(issue.id, "page"), page);
        bests.putFloat(key(issue.id, "panel"), cur);
        StringBuilder v = new StringBuilder();
        for (int k = 0; k < 4; k++) {
            v.append(effortOf[k] > 0 ? '+' : effortOf[k] < 0 ? '-' : '0');
        }
        bests.putString(key(issue.id, "vars"), v.toString());
        bests.putFloat(key(issue.id, "seen"), 1);
    }

    private int savedPage(ComicIssue c) {
        return Math.max(0, Math.min(c.pages.size() - 1, Math.round(bests.get(key(c.id, "page"), 0))));
    }

    private int savedPanel(ComicIssue c) {
        return Math.max(0, Math.min(3, Math.round(bests.get(key(c.id, "panel"), 0))));
    }

    private boolean inProgress(ComicIssue c) {
        return savedPage(c) > 0 || savedPanel(c) > 0;
    }

    private int timesRead(ComicIssue c) {
        return Math.round(bests.get(key(c.id, "done"), 0));
    }

    private boolean seen(ComicIssue c) {
        return bests.has(key(c.id, "seen"));
    }

    /** The home card's line: lifetime boxes read, or null before the first. */
    static String cardLine(PersonalBests bests) {
        if (!bests.has("comics.panels")) {
            return null;
        }
        return Math.round(bests.get("comics.panels", 0)) + " boxes";
    }

    /**
     * The dates of every daily paper this rower has collected, from their own records - so a paper
     * stays collected after its file is pruned, and each rower in the household has their own.
     */
    static Set<String> collectedDailies(PersonalBests bests) {
        Set<String> out = new HashSet<>();
        for (Map.Entry<String, ?> e : bests.all().entrySet()) {
            String k = e.getKey();
            if (k.startsWith("comic.daily-") && k.endsWith(".done") && e.getValue() instanceof Float
                    && (Float) e.getValue() >= 1f) {
                String date = k.substring("comic.daily-".length(), k.length() - ".done".length());
                if (ComicIssue.isDate(date)) {
                    out.add(date);
                }
            }
        }
        return out;
    }

    /* ================================================================ dates */

    private static SimpleDateFormat pacificFormat() {
        SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd", Locale.US);
        f.setTimeZone(PACIFIC);
        return f;
    }

    /** Today's and the previous days' dates on the Pacific clock the app pins everywhere. */
    private void refreshDates() {
        SimpleDateFormat f = pacificFormat();
        Calendar cal = Calendar.getInstance(PACIFIC, Locale.US);
        todayP = f.format(cal.getTime());
        stripDates.clear();
        for (int k = 0; k < STRIP_DAYS * STRIP_PAGES; k++) {
            stripDates.add(f.format(cal.getTime()));
            cal.add(Calendar.DAY_OF_MONTH, -1);
        }
    }

    /** "2026-12-06" as "DEC 6". */
    private static String monthDay(String date) {
        if (!ComicIssue.isDate(date)) {
            return date;
        }
        String[] m = {"JAN", "FEB", "MAR", "APR", "MAY", "JUN", "JUL", "AUG", "SEP", "OCT", "NOV", "DEC"};
        int month = Integer.parseInt(date.substring(5, 7));
        return m[Math.max(0, Math.min(11, month - 1))] + " " + Integer.parseInt(date.substring(8));
    }

    /** How the shelf names a paper's day: TODAY, YESTERDAY, or its date. */
    private String dayName(ComicIssue d) {
        if (d.date.equals(todayP)) {
            return "TODAY";
        }
        if (stripDates.size() > 1 && d.date.equals(stripDates.get(1))) {
            return "YESTERDAY";
        }
        return ComicLetters.dateLine(d.date);
    }

    /* ================================================================ issues arriving while open */

    /**
     * Called every frame: an int compare. When a sync has saved or pruned an issue since the list
     * was loaded, reload it off the UI thread. Without this, a paper that arrives a few seconds
     * after COMICS opens (first launch, or the hourly sync) stays invisible until a relaunch.
     */
    private void checkLibrary() {
        if (mode == M_LOADING || reloading || ComicLibrary.changes() == libraryChanges) {
            return;
        }
        reloading = true;
        final int seen = ComicLibrary.changes();
        final int alive = life;
        Thread t = new Thread(() -> {
            List<ComicIssue> all;
            try {
                all = ComicLibrary.loadAll(ctx, new ArrayList<>());
            } catch (Throwable e) {
                all = null;
            }
            final List<ComicIssue> got = all;
            post(() -> {
                if (alive != life) {
                    return;
                }
                reloading = false;
                libraryChanges = seen; // even on failure, so a bad load is not retried every frame
                if (got != null) {
                    libraryReloaded(got);
                }
            });
        }, "wake-comic-reload");
        t.setPriority(Thread.MIN_PRIORITY);
        t.start();
    }

    /**
     * Takes the new issue list. Only the shelf and the daily column are rebuilt: the issue being
     * read keeps its own object, pages and baked boxes (even if a newer copy of it arrived), and the
     * next visit to the shelf builds from the new list anyway.
     */
    private void libraryReloaded(List<ComicIssue> all) {
        issues = all;
        refreshDailies();
        if (mode != M_SHELF) {
            return;
        }
        // Re-bake the covers: an issue with the same id may have new content.
        generation++;
        pending.clear();
        for (Bitmap b : covers.values()) {
            b.recycle();
        }
        covers.clear();
        shelf.clear();
        shelf.addAll(buildShelf());
        // Mid-way through rowing a cover open: keep that one. Otherwise pick afresh, so a paper
        // that has just arrived is the one the next strokes open.
        ComicIssue keep = null;
        if (selectedIssue != null && (shelfStrokes > 0 || shelfOpenAt >= 0)) {
            for (ComicIssue c : issues) {
                if (c.id.equals(selectedIssue.id)) {
                    keep = c;
                }
            }
        }
        if (keep != null) {
            selectedIssue = keep;
        } else {
            shelfStrokes = 0;
            shelfSlide.snap(0);
            shelfOpenAt = -1;
            List<ComicIssue> order = candidates();
            selectedIssue = order.isEmpty() ? null : order.get(0);
        }
    }

    /* ================================================================ shelf */

    /** Stories and the two newest news issues. Daily papers have their own column, never these slots. */
    private List<ComicIssue> buildShelf() {
        List<ComicIssue> out = new ArrayList<>();
        List<ComicIssue> news = new ArrayList<>();
        for (ComicIssue c : issues) {
            if (c.isDaily()) {
                continue;
            }
            if ("news".equals(c.kind)) {
                news.add(c);
            } else {
                out.add(c);
            }
        }
        // Newest two news issues only: old news is old.
        Collections.sort(news, (a, b) -> b.date.compareTo(a.date));
        for (int k = 0; k < news.size() && k < 2; k++) {
            out.add(news.get(k));
        }
        Collections.sort(out, (a, b) -> Integer.compare(rank(a), rank(b)));
        if (out.size() > 10) {
            out.subList(10, out.size()).clear();
        }
        return out;
    }

    private void refreshDailies() {
        refreshDates();
        dailies.clear();
        newestDaily = null;
        for (ComicIssue c : issues) {
            if (c.isDaily()) {
                dailies.put(c.date, c);
                if (newestDaily == null || c.date.compareTo(newestDaily.date) > 0) {
                    newestDaily = c;
                }
            }
        }
        collectedDates.clear();
        collectedDates.addAll(collectedDailies(bests));
    }

    /** What rowing on the shelf (or after THE END) opens, best first. */
    private List<ComicIssue> candidates() {
        List<ComicIssue> out = new ArrayList<>(buildShelf());
        if (newestDaily != null) {
            out.add(newestDaily);
        }
        Collections.sort(out, (a, b) -> Integer.compare(rank(a), rank(b)));
        return out;
    }

    private void openShelf() {
        saveProgress();
        mode = M_SHELF;
        modeAt = sessionSeconds;
        issue = null;
        shelfStrokes = 0;
        shelfSlide.snap(0);
        shelfOpenAt = -1;
        for (int k = 0; k < 4; k++) {
            if (baked[k] != null) {
                baked[k].recycle();
                baked[k] = null;
            }
        }
        if (nextPageFirst != null) {
            nextPageFirst.recycle();
            nextPageFirst = null;
        }
        recycleOldPage();
        if (bigCover != null) {
            bigCover.recycle();
            bigCover = null;
        }
        generation++;
        pending.clear();
        refreshDailies();
        shelf.clear();
        shelf.addAll(buildShelf());
        List<ComicIssue> order = candidates();
        selectedIssue = order.isEmpty() ? null : order.get(0);
        stripPage = 0;
    }

    /**
     * In progress first (daily, news, story), then a paper not yet collected, then unopened issues,
     * then the read ones.
     */
    private int rank(ComicIssue c) {
        int sub = c.isDaily() ? 0 : "news".equals(c.kind) ? 1 : 2;
        if (inProgress(c)) {
            return sub;
        }
        if (c.isDaily()) {
            return timesRead(c) == 0 ? 10 : 30;
        }
        return (!seen(c) ? 20 : 30) + sub;
    }

    private void requestCover(ComicIssue c, int cw, int ch) {
        String k = "cover:" + c.id + ":" + cw;
        if (covers.containsKey(c.id) || pending.contains(k) || cw <= 0 || ch <= 0) {
            return;
        }
        pending.add(k);
        final int gen = generation;
        baker.execute(() -> {
            Bitmap b = Bitmap.createBitmap(cw, ch, Bitmap.Config.ARGB_8888);
            AndroidComicPen pen = new AndroidComicPen().on(new Canvas(b));
            ComicArt.drawCover(pen, cw, ch, c);
            post(() -> {
                if (gen == generation && mode == M_SHELF) {
                    covers.put(c.id, b);
                } else {
                    b.recycle();
                }
            });
        });
    }

    /* ================================================================ open an issue */

    private void openIssue(ComicIssue c, int forcePage) {
        issue = c;
        generation++;
        pending.clear();
        for (Bitmap b : covers.values()) {
            b.recycle();
        }
        covers.clear();
        if (nextPageFirst != null) {
            nextPageFirst.recycle();
            nextPageFirst = null;
        }
        for (int k = 0; k < 4; k++) {
            if (baked[k] != null) {
                baked[k].recycle();
                baked[k] = null;
            }
        }
        boolean resume = forcePage < 0 && inProgress(c);
        page = forcePage >= 0 ? Math.min(forcePage, c.pages.size() - 1) : resume ? savedPage(c) : 0;
        cur = forcePage >= 0 ? 0 : resume ? savedPanel(c) : 0;
        String vars = resume ? bestsString(key(c.id, "vars")) : "";
        for (int k = 0; k < 4; k++) {
            char ch = k < vars.length() ? vars.charAt(k) : '0';
            effortOf[k] = ch == '+' ? 1 : ch == '-' ? -1 : 0;
        }
        issueStartMeters = sessionMeters;
        issueStartActive = activeSeconds;
        issuePanelsRead = 0;
        bests.putFloat(key(c.id, "seen"), 1);
        mode = M_COVER;
        modeAt = sessionSeconds;
        endStrokes = 0;
        endSlide.snap(0);
        endOpenAt = -1;
        resetBox();
        revealed = false;
        lit = false;
        requestBigCover();
        requestPage();
    }

    private String bestsString(String k) {
        Object o = bests.all().get(k);
        return o instanceof String ? (String) o : "";
    }

    private void requestBigCover() {
        // Leave a band under the cover for the "row to open" line, which used to sit on top of
        // the cover's subtitle box and clip it.
        int h = getHeight() - Math.round(dp(52));
        int w = Math.round(h * 0.72f);
        if (h <= 0 || issue == null) {
            return;
        }
        final ComicIssue c = issue;
        final int gen = generation;
        baker.execute(() -> {
            Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            ComicArt.drawCover(new AndroidComicPen().on(new Canvas(b)), w, h, c);
            post(() -> {
                if (gen == generation) {
                    if (bigCover != null) {
                        bigCover.recycle();
                    }
                    bigCover = b;
                } else {
                    b.recycle();
                }
            });
        });
    }

    /* ================================================================ baking */

    private int panelW() {
        return Math.max(1, Math.round((getWidth() - gutter() * 3) / 2f));
    }

    private int panelH() {
        return Math.max(1, Math.round((getHeight() - stripH() - gutter() * 3) / 2f));
    }

    private float gutter() {
        return dp(12);
    }

    private float stripH() {
        return dp(38);
    }

    /** Make sure every box on this page is baked or on its way, and the next box after it. */
    private void requestPage() {
        if (issue == null || getWidth() <= 0) {
            return;
        }
        for (int k = 0; k < 4; k++) {
            boolean finished = k < cur;
            if (k <= cur + 1 && k < 4) {
                need(page, k, k <= cur ? effortOf[k] : 0, finished);
            }
        }
        if (cur >= 2 && page + 1 < issue.pages.size()) {
            need(page + 1, 0, 0, false);
        }
    }

    private Baked nextPageFirst;

    private void need(int pageIdx, int k, int effort, boolean finishedOnly) {
        Baked have = pageIdx == page ? baked[k] : (k == 0 ? nextPageFirst : null);
        if (have != null && have.effort == effort && (finishedOnly || !have.finishedOnly)) {
            return;
        }
        String id = pageIdx + ":" + k + ":" + effort + ":" + (finishedOnly ? "f" : "a");
        if (pending.contains(id)) {
            return;
        }
        pending.add(id);
        final ComicIssue c = issue;
        final int w = panelW();
        final int h = panelH();
        final int gen = generation;
        baker.execute(() -> {
            Baked b = bake(c, pageIdx, k, effort, w, h, finishedOnly);
            post(() -> {
                pending.remove(id);
                if (gen != generation || b == null) {
                    if (b != null) {
                        b.recycle();
                    }
                    return;
                }
                deliver(b);
            });
        });
    }

    private void deliver(Baked b) {
        if (b.pageIdx == page) {
            Baked old = baked[b.panelIdx];
            if (old != null && old != b) {
                old.recycle();
            }
            baked[b.panelIdx] = b;
        } else if (b.pageIdx == page + 1 && b.panelIdx == 0) {
            if (nextPageFirst != null) {
                nextPageFirst.recycle();
            }
            nextPageFirst = b;
        } else {
            b.recycle();
        }
    }

    /** Runs on the bake thread. */
    private static Baked bake(ComicIssue c, int pageIdx, int k, int effort, int w, int h, boolean finishedOnly) {
        if (pageIdx >= c.pages.size() || c.pages.get(pageIdx).panels[k] == null) {
            return null;
        }
        ComicIssue.Panel p = c.pages.get(pageIdx).panels[k].resolve(effort);
        Baked b = new Baked();
        b.pageIdx = pageIdx;
        b.panelIdx = k;
        b.effort = effort;
        b.w = w;
        b.h = h;
        b.finishedOnly = finishedOnly;
        AndroidComicPen pen = new AndroidComicPen();
        if (!finishedOnly) {
            b.pencil = pass(pen, c, p, ComicInk.Mode.PENCIL, w, h, null);
            b.ink = pass(pen, c, p, ComicInk.Mode.INK, w, h, null);
        }
        Map<String, float[]>[] anchors = newAnchorHolder();
        b.colour = pass(pen, c, p, ComicInk.Mode.COLOUR, w, h, anchors);
        // Lettering is laid out for the biggest sound effect; a softer stroke draws it smaller.
        List<ComicLetters.Element> els = ComicLetters.layout(pen.on(new Canvas(b.colour)), w, h, p,
                anchors[0], 1.3f);
        for (ComicLetters.Element e : els) {
            int l = Math.max(0, (int) Math.floor(e.l));
            int t = Math.max(0, (int) Math.floor(e.t));
            int rr = Math.min(w, (int) Math.ceil(e.r));
            int bb = Math.min(h, (int) Math.ceil(e.b));
            if (rr - l < 2 || bb - t < 2) {
                continue;
            }
            Bitmap eb = Bitmap.createBitmap(rr - l, bb - t, Bitmap.Config.ARGB_8888);
            Canvas ec = new Canvas(eb);
            ec.translate(-l, -t);
            ComicLetters.draw(pen.on(ec), e, c.palette);
            e.l = l;
            e.t = t;
            e.r = rr;
            e.b = bb;
            b.els.add(e);
            b.elBmps.add(eb);
        }
        return b;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, float[]>[] newAnchorHolder() {
        return (Map<String, float[]>[]) new Map[1];
    }

    private static Bitmap pass(AndroidComicPen pen, ComicIssue c, ComicIssue.Panel p, ComicInk.Mode mode,
                               int w, int h, Map<String, float[]>[] anchorsOut) {
        Bitmap bm = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Map<String, float[]> a = ComicArt.drawPanel(pen.on(new Canvas(bm)), mode, w, h, c, p);
        if (anchorsOut != null) {
            anchorsOut[0] = a;
        }
        return bm;
    }

    /* ================================================================ rowing */

    @Override
    protected void onStroke(int watts) {
        double typical = Math.max(40, profile.typicalWatts());
        double t = sessionSeconds;
        float ph = strokePhase();
        switch (mode) {
            case M_SHELF:
                if (selectedIssue != null && shelfOpenAt < 0) {
                    shelfStrokes++;
                    // The highlighted cover rises a notch per stroke and opens on the third.
                    shelfSlide.go(t, ph, Math.min(3, shelfStrokes) / 3f, SLIDE_SECONDS);
                    if (shelfStrokes >= 3) {
                        shelfOpenAt = t + OPEN_DELAY;
                    }
                }
                return;
            case M_COVER:
                if (sessionSeconds - modeAt > 1.2) {
                    startReading();
                }
                return;
            case M_END:
                if (endOpenAt < 0) {
                    endStrokes++;
                    endSlide.go(t, ph, Math.min(5, endStrokes) / 5f, SLIDE_SECONDS);
                    if (endStrokes >= 5) {
                        endOpenAt = t + OPEN_DELAY;
                    }
                }
                return;
            case M_READ:
                break;
            default:
                return;
        }
        if (!lit) {
            return;
        }
        wattsSum += watts;
        wattsN++;
        Baked b = baked[cur];
        if (doneAt >= 0) {
            // The box is drawn: this stroke slides the cover on the next box one notch, to exactly
            // where the gate stands now. The gate (distance and reading time) decides; the stroke
            // only shows it. Once the gate is open the last slide is already running.
            gateKickAt = t;
            if (finalAt < 0) {
                float g = gateNow();
                gateSlide.go(t, ph, g, SLIDE_SECONDS);
                if (notchN < notches.length && g > 0.01f) {
                    notches[notchN++] = g;
                }
            }
            return;
        }
        int letters = b != null ? b.els.size() : 0;
        strokes++;
        if (strokes <= 3) {
            inkSlide.go(t, ph, strokes / 3f, SLIDE_SECONDS);
        } else if (strokes <= 5) {
            if (inkSlide.to < 1f) {
                inkSlide.go(t, ph, 1f, SLIDE_SECONDS);
            }
            colourSlide.go(t, ph, (strokes - 3) / 2f, SLIDE_SECONDS);
        } else if (b != null && popped < letters) {
            ComicLetters.Element e = b.els.get(popped);
            if (e.kind == ComicLetters.SFX) {
                float ratio = (float) (watts / typical);
                b.sfxScale = Math.max(0.7f, Math.min(1.3f, 0.55f + 0.5f * ratio));
                shake.kick(dp(3f + 6f * Math.max(0f, ratio - 0.9f)));
            }
            popAt[Math.min(popAt.length - 1, popped)] = t;
            popped++;
        }
        if (strokes >= 5 && popped >= letters) {
            doneAt = t;
        }
    }

    private void startReading() {
        mode = M_READ;
        modeAt = sessionSeconds;
        resetBox();
        revealed = false;
        lit = false;
        requestPage();
    }

    private void resetBox() {
        strokes = 0;
        inkSlide.snap(0);
        colourSlide.snap(0);
        inkShown = 0;
        colourShown = 0;
        popped = 0;
        doneAt = -1;
        wattsSum = 0;
        wattsN = 0;
        gateSlide.snap(0);
        gateShown = 0;
        notchN = 0;
        gateKickAt = -10;
        finalAt = -1;
    }

    private float panelMetres() {
        double v = Math.max(2.0, profile.typicalSpeed());
        return (float) Math.max(45, Math.min(110, v * 22));
    }

    private static float readSeconds(ComicIssue.Panel p) {
        return Math.max(2.5f, Math.min(14f, p.words() * 0.45f));
    }

    private float readFraction() {
        if (doneAt < 0 || issue == null) {
            return 0f;
        }
        ComicIssue.Panel shown = issue.pages.get(page).panels[cur].resolve(effortOf[cur]);
        return (float) ((sessionSeconds - doneAt) / readSeconds(shown));
    }

    private float rowFraction() {
        return (float) ((sessionMeters - metresAtLit) / panelMetres());
    }

    /**
     * The real gate to the next box, 0..1: rowed far enough AND had time to read, whichever is
     * further behind. 0 until the box is drawn.
     */
    private float gateNow() {
        if (doneAt < 0) {
            return 0f;
        }
        return Math.max(0f, Math.min(1f, Math.min(readFraction(), rowFraction())));
    }

    /** -1 easy, 0 normal, 1 fast, from the power put into the box just read. */
    private int effortNow() {
        if (wattsN < 2) {
            return 0;
        }
        double ratio = wattsSum / wattsN / Math.max(40, profile.typicalWatts());
        return ratio >= 1.1 ? 1 : ratio <= 0.85 ? -1 : 0;
    }

    private ComicIssue.Panel nextPanel() {
        if (issue == null) {
            return null;
        }
        if (cur < 3) {
            return issue.pages.get(page).panels[cur + 1];
        }
        return page + 1 < issue.pages.size() ? issue.pages.get(page + 1).panels[0] : null;
    }

    private void stepReading() {
        Baked b = baked[cur];
        double t = sessionSeconds;
        if (!lit) {
            if (b != null && b.colour != null && b.pencil != null && b.effort == effortOf[cur]) {
                lit = true;
                litAt = t;
                lightAt = t;
                metresAtLit = sessionMeters;
            } else {
                requestPage();
                return;
            }
        }
        float ph = strokePhase();
        inkShown = inkSlide.value(t, ph);
        colourShown = colourSlide.value(t, ph);
        gateShown = gateSlide.value(t, ph);
        if (doneAt < 0) {
            return;
        }
        if (finalAt < 0) {
            if (gateNow() >= 1f) {
                // The gate is open: the cover's last slide, then the box lights under it.
                finalAt = t;
                gateSlide.go(t, 2f, 1f, FINAL_SLIDE);
                gateKickAt = t;
            }
        } else if (t - finalAt >= FINAL_SLIDE) {
            advance();
        }
    }

    private void advance() {
        issuePanelsRead++;
        bests.putFloat("comics.panels", bests.get("comics.panels", 0) + 1);
        int effort = effortNow();
        Baked done = baked[cur];
        if (done != null) {
            done.dropSketch();
        }
        if (cur < 3) {
            cur++;
            effortOf[cur] = usable(page, cur, effort);
            resetBox();
            revealed = true;
            lit = false;
            saveProgress();
            requestPage();
            return;
        }
        if (page + 1 >= issue.pages.size()) {
            finishIssue();
            return;
        }
        // Page turn: the finished page slides away over the next.
        oldPage = new Baked[4];
        System.arraycopy(baked, 0, oldPage, 0, 4);
        for (int k = 0; k < 4; k++) {
            baked[k] = null;
            effortOf[k] = 0;
        }
        page++;
        cur = 0;
        effortOf[0] = usable(page, 0, effort);
        if (nextPageFirst != null && nextPageFirst.effort == effortOf[0]) {
            baked[0] = nextPageFirst;
        } else if (nextPageFirst != null) {
            nextPageFirst.recycle();
        }
        nextPageFirst = null;
        resetBox();
        revealed = false;
        turnFromCurtain = true;
        lit = false;
        mode = M_TURN;
        modeAt = sessionSeconds;
        saveProgress();
        requestPage();
    }

    /** The effort a box will actually be drawn with: a box with no version for it draws normal. */
    private int usable(int pageIdx, int k, int effort) {
        ComicIssue.Panel p = issue.pages.get(pageIdx).panels[k];
        if (p == null || (effort > 0 && p.fast == null) || (effort < 0 && p.easy == null)) {
            return 0;
        }
        return effort;
    }

    private void finishIssue() {
        firstCollect = issue.isDaily() && timesRead(issue) == 0;
        bests.putFloat(key(issue.id, "done"), timesRead(issue) + 1);
        bests.putFloat(key(issue.id, "page"), 0);
        bests.putFloat(key(issue.id, "panel"), 0);
        bests.putString(key(issue.id, "vars"), "0000");
        bests.putFloat("comics.issues", bests.get("comics.issues", 0) + 1);
        if (issue.isDaily()) {
            // Collected: the stamp is the paper's own done key; the record is the count of them.
            collectedDates.clear();
            collectedDates.addAll(collectedDailies(bests));
            collectedDates.add(issue.date);
            bests.putFloat("comics.dailies", collectedDates.size());
            refreshDates();
        }
        stampLanded = false;
        stampLandedAt = -10;
        endNext = nextIssue();
        mode = M_END;
        modeAt = sessionSeconds;
        endStrokes = 0;
        endSlide.snap(0);
        endOpenAt = -1;
    }

    private ComicIssue nextIssue() {
        for (ComicIssue c : candidates()) {
            if (issue != null && c.id.equals(issue.id)) {
                continue;
            }
            if ("news".equals(c.kind) && timesRead(c) > 0) {
                continue;
            }
            if (c.isDaily() && timesRead(c) > 0) {
                continue;
            }
            return c;
        }
        return null;
    }

    /* ================================================================ touch */

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        if (e.getAction() != MotionEvent.ACTION_UP) {
            return true;
        }
        float x = e.getX();
        float y = e.getY();
        if (mode == M_SHELF) {
            if (newestDaily != null && dailyRect.contains(x, y)) {
                openIssue(newestDaily, -1);
                return true;
            }
            for (int k = 0; k < cellRects.size(); k++) {
                if (cellRects.get(k).contains(x, y)) {
                    ComicIssue d = dailies.get(cellDates.get(k));
                    if (d != null) {
                        openIssue(d, -1);
                    }
                    return true;
                }
            }
            if (olderRect.contains(x, y)) {
                stripPage = Math.min(STRIP_PAGES - 1, stripPage + 1);
                return true;
            }
            if (newerRect.contains(x, y)) {
                stripPage = Math.max(0, stripPage - 1);
                return true;
            }
            for (int k = 0; k < coverRects.size() && k < shelf.size(); k++) {
                if (coverRects.get(k).contains(x, y)) {
                    openIssue(shelf.get(k), -1);
                    return true;
                }
            }
            for (int k = 0; k < chipRects.size(); k++) {
                if (chipRects.get(k).contains(x, y)) {
                    String kind = REQUEST_KINDS[k];
                    bests.putFloat("comic.req." + kind.toLowerCase(Locale.US), today());
                    if (host != null) {
                        host.requestComic(kind);
                    }
                    note = "ASKED FOR MORE " + kind + " - NEW ISSUES ARRIVE FROM THE LAPTOP";
                    noteAt = sessionSeconds;
                    return true;
                }
            }
        } else if (mode == M_END) {
            openShelf();
        } else if (mode == M_COVER) {
            startReading();
        }
        return true;
    }

    private static float today() {
        return (float) Math.floor(System.currentTimeMillis() / 86400000.0);
    }

    /** The header chip: back to the shelf, keeping your place. */
    void showShelf() {
        if (mode != M_LOADING) {
            openShelf();
        }
    }

    /* ================================================================ drawing */

    @Override
    protected void render(Canvas c, float dt) {
        int w = getWidth();
        int h = getHeight();
        fill.setShader(null);
        fill.setColor(TABLE);
        c.drawRect(0, 0, w, h, fill);
        shake.step(dt);
        checkLibrary();
        switch (mode) {
            case M_LOADING:
                centred(c, "OPENING THE COMIC SHELF...", w / 2f, h / 2f, 22, DIM);
                break;
            case M_SHELF:
                drawShelf(c, w, h);
                break;
            case M_COVER:
                drawCoverPhase(c, w, h);
                break;
            case M_READ:
                stepReading();
                if (mode == M_READ) {
                    c.save();
                    c.translate(shake.dx, shake.dy);
                    drawPage(c, w, h);
                    c.restore();
                    drawStrip(c, w, h);
                    String title = issue.pages.get(page).title;
                    if (cur == 0 && !title.isEmpty() && sessionSeconds - modeAt < 3) {
                        pageTitle(c, w, h, title);
                    }
                }
                break;
            case M_TURN:
                drawTurn(c, w, h);
                break;
            case M_END:
                drawEnd(c, w, h);
                break;
            default:
                break;
        }
    }

    private void centred(Canvas c, String s, float x, float y, float size, int colour) {
        bold(c, s, x, y, size, colour, Paint.Align.CENTER);
    }

    private float panelX(int k) {
        return gutter() + (k % 2) * (panelW() + gutter());
    }

    private float panelY(int k) {
        return gutter() + (k / 2) * (panelH() + gutter());
    }

    private void drawPage(Canvas c, int w, int h) {
        fill.setColor(PAPER);
        c.drawRect(0, 0, w, h - stripH() + gutter() * 0.5f, fill);
        boolean curtain = mode == M_READ && lit && doneAt >= 0;
        for (int k = 0; k < 4; k++) {
            float x = panelX(k);
            float y = panelY(k);
            if (k < cur) {
                drawFinished(c, baked[k], x, y);
            } else if (k == cur) {
                drawCurrent(c, baked[k], x, y);
            } else {
                // The box the curtain is uncovering draws its own label, so it can move with it.
                drawUnlit(c, k, x, y, k == cur + 1 ? baked[k] : null, !(curtain && k == cur + 1));
            }
        }
        if (curtain) {
            drawCurtain(c);
        }
        for (int k = 0; k < 4; k++) {
            border(c, panelX(k), panelY(k));
        }
        // The box that just lit flashes its frame, so the moment reads from the seat.
        double since = sessionSeconds - lightAt;
        if (mode == M_READ && lit && since < 0.7) {
            float a = 1f - (float) since / 0.7f;
            line.setColor(ComicInk.withAlpha(YELLOW, Math.round(255 * a)));
            line.setStrokeWidth(dp(4 + 6 * a));
            float x = panelX(cur);
            float y = panelY(cur);
            c.drawRect(x, y, x + panelW(), y + panelH(), line);
        }
    }

    private void border(Canvas c, float x, float y) {
        line.setColor(INK);
        line.setStrokeWidth(dp(4));
        c.drawRect(x, y, x + panelW(), y + panelH(), line);
    }

    private void drawFinished(Canvas c, Baked b, float x, float y) {
        if (b == null || b.colour == null) {
            drawUnlit(c, -1, x, y, null, false);
            return;
        }
        bmp.setAlpha(255);
        c.drawBitmap(b.colour, x, y, bmp);
        for (int i = 0; i < b.els.size(); i++) {
            ComicLetters.Element e = b.els.get(i);
            float s = e.kind == ComicLetters.SFX ? Math.min(1f, b.sfxScale / 1.3f) : 1f;
            drawElement(c, b, i, x, y, s);
        }
    }

    private void drawElement(Canvas c, Baked b, int i, float x, float y, float scale) {
        Bitmap eb = b.elBmps.get(i);
        if (eb == null || eb.isRecycled()) {
            return;
        }
        ComicLetters.Element e = b.els.get(i);
        if (scale >= 0.999f && scale <= 1.001f) {
            c.drawBitmap(eb, x + e.l, y + e.t, bmp);
            return;
        }
        float cx = x + (e.l + e.r) / 2f;
        float cy = y + (e.t + e.b) / 2f;
        c.save();
        c.scale(scale, scale, cx, cy);
        c.drawBitmap(eb, x + e.l, y + e.t, bmp);
        c.restore();
    }

    private void drawCurrent(Canvas c, Baked b, float x, float y) {
        int pw = panelW();
        int ph = panelH();
        if (!lit || b == null || b.colour == null) {
            if (revealed && b != null && b.pencil != null && !b.pencil.isRecycled()) {
                // Uncovered by the curtain and waiting for its version to bake: keep the sketch up.
                bmp.setAlpha(255);
                c.drawBitmap(b.pencil, x, y, bmp);
                return;
            }
            // Waiting for the bake (a fraction of a second): a dim box with a soft pulse.
            float pulse = 0.5f + 0.5f * (float) Math.sin(sessionSeconds * 4);
            fill.setColor(ComicInk.mix(UNLIT, 0xFF39435A, pulse * 0.6f));
            c.drawRect(x, y, x + pw, y + ph, fill);
            return;
        }
        double since = sessionSeconds - litAt;
        // Pencil: already showing if the curtain uncovered it, else faded in as the box lights.
        bmp.setAlpha(revealed ? 255 : Math.round(255 * Math.min(1f, (float) since / 0.5f)));
        if (b.pencil != null && colourShown < 0.999f) {
            c.drawBitmap(b.pencil, x, y, bmp);
        }
        bmp.setAlpha(255);
        // Ink wipes left to right, a third a stroke.
        if (b.ink != null && inkShown > 0.002f && colourShown < 0.999f) {
            float edge = x + pw * inkShown;
            c.save();
            c.clipRect(x, y, edge, y + ph);
            c.drawBitmap(b.ink, x, y, bmp);
            c.restore();
            if (inkShown < 0.985f) {
                fill.setColor(INK);
                c.drawRect(edge - dp(2), y, edge + dp(2), y + ph, fill);
                Fx.glow(c, edge, y + ph * (0.3f + 0.4f * (float) Math.sin(sessionSeconds * 3)), dp(26),
                        0x55FFFFFF);
            }
        }
        // Colour wipes after it, half a stroke at a time.
        if (b.colour != null && colourShown > 0.002f) {
            float edge = x + pw * colourShown;
            c.save();
            c.clipRect(x, y, edge, y + ph);
            c.drawBitmap(b.colour, x, y, bmp);
            c.restore();
            if (colourShown < 0.985f) {
                fill.setColor(0xFFFFFFFF);
                c.drawRect(edge - dp(3), y, edge + dp(3), y + ph, fill);
                fill.setColor(INK);
                c.drawRect(edge + dp(3), y, edge + dp(4.5f), y + ph, fill);
                Fx.glow(c, edge, y + ph * (0.5f + 0.3f * (float) Math.sin(sessionSeconds * 2.4)), dp(34),
                        ComicInk.withAlpha(YELLOW, 0x66));
            }
        }
        // Lettering slides in, one piece per stroke: captions and tags from the left, a headline up
        // from the bottom, bubbles drop and pop, a sound effect slams.
        for (int i = 0; i < popped && i < b.els.size(); i++) {
            double t = sessionSeconds - popAt[Math.min(popAt.length - 1, i)];
            ComicLetters.Element e = b.els.get(i);
            float p = Math.max(0f, Math.min(1f, (float) t / LETTER_SLIDE));
            float q = 1f - p;
            float ease = 1f - q * q * q;
            float dx = 0;
            float dy = 0;
            float s = 1f;
            switch (e.kind) {
                case ComicLetters.CAPTION:
                case ComicLetters.KICKER:
                    dx = -(1f - ease) * (e.r + dp(20));
                    break;
                case ComicLetters.HEADLINE:
                    dy = (1f - ease) * (ph - e.t + dp(10));
                    break;
                case ComicLetters.SFX:
                    s = popScale((float) t) * Math.min(1f, b.sfxScale / 1.3f);
                    break;
                default:
                    s = popScale((float) t);
                    dy = -(1f - ease) * dp(24);
                    break;
            }
            if (p < 1f) {
                c.save();
                c.clipRect(x, y, x + pw, y + ph);
                drawElement(c, b, i, x + dx, y + dy, s);
                c.restore();
            } else {
                drawElement(c, b, i, x, y, s);
            }
        }
        // Which version the rower's effort drew.
        if (effortOf[cur] != 0 && since < 6) {
            String tag = effortOf[cur] > 0 ? "POWER PANEL" : "EASY PANEL";
            int col = effortOf[cur] > 0 ? WARN : BLUE;
            tagAt(c, tag, x + pw - dp(10), y + ph - dp(12), col);
        }
    }

    private static float popScale(float t) {
        if (t >= 0.3f) {
            return 1f;
        }
        float p = t / 0.3f;
        // 0.6 -> 1.08 -> 1.0: a quick overshoot.
        return p < 0.7f ? 0.6f + 0.48f * (p / 0.7f) : 1.08f - 0.08f * ((p - 0.7f) / 0.3f);
    }

    private void tagAt(Canvas c, String s, float right, float baseline, int colour) {
        textPaint.setTextSize(dp(textDp(12)));
        float tw = textPaint.measureText(s);
        fill.setColor(0xF014121A);
        r.set(right - tw - dp(16), baseline - dp(textDp(12)) - dp(6), right, baseline + dp(8));
        c.drawRoundRect(r, dp(6), dp(6), fill);
        bold(c, s, right - dp(8), baseline, 12, colour, Paint.Align.RIGHT);
    }

    private void drawUnlit(Canvas c, int k, float x, float y, Baked tease, boolean withLabel) {
        int pw = panelW();
        int ph = panelH();
        // A daily box still to come is tinted with its section's colour.
        ComicIssue.Panel p = k >= 0 && issue != null ? issue.pages.get(page).panels[k] : null;
        int cat = p != null ? ComicVocab.categoryColour(p.kicker) : 0;
        fill.setColor(cat != 0 ? ComicInk.mix(UNLIT, cat, 0.22f) : UNLIT);
        c.drawRect(x, y, x + pw, y + ph, fill);
        if (tease != null && tease.pencil != null && !tease.pencil.isRecycled()) {
            bmp.setAlpha(28);
            c.drawBitmap(tease.pencil, x, y, bmp);
            bmp.setAlpha(255);
        }
        if (k >= 0 && withLabel) {
            unlitLabel(c, k, x + pw / 2f, y + ph / 2f);
        }
    }

    /** What a box still to come shows: its category on a daily ("AVIATION" in its colour), else its number. */
    private void unlitLabel(Canvas c, int k, float cx, float cy) {
        ComicIssue.Panel p = issue != null ? issue.pages.get(page).panels[k] : null;
        int cat = p != null ? ComicVocab.category(p.kicker) : -1;
        if (cat >= 0) {
            String name = ComicVocab.CATEGORIES.get(cat);
            if (k == cur + 1) {
                label(c, "NEXT UP", cx, cy - dp(30), 14, 0xFFB8C2D3, Paint.Align.CENTER);
            }
            bold(c, name, cx, cy + dp(22), 44, ComicInk.mix(ComicVocab.categoryColour(cat), 0xFFFFFFFF, 0.2f),
                    Paint.Align.CENTER);
        } else {
            bold(c, String.valueOf(k + 1), cx, cy + dp(16), 40, 0xFF39435A, Paint.Align.CENTER);
        }
    }

    /**
     * The slider: a cover drawn back off the next box one notch per stroke, its sketch uncovered
     * behind it. After the last box of a page it runs over the first box's slot (where the next
     * page starts) and uncovers a card naming that page; after the last box of the issue, THE END.
     */
    private void drawCurtain(Canvas c) {
        int pw = panelW();
        int ph = panelH();
        boolean card = cur >= 3;
        int slot = card ? 0 : cur + 1;
        float x = panelX(slot);
        float y = panelY(slot);
        float g = Math.max(0f, Math.min(1f, gateShown));
        float ex = x + pw * g;
        if (!card && ex < x + pw - 1) {
            c.save();
            c.clipRect(ex, y, x + pw, y + ph);
            unlitLabel(c, slot, (ex + x + pw) / 2f, y + ph / 2f);
            c.restore();
        }
        if (g > 0.001f) {
            c.save();
            c.clipRect(x, y, ex, y + ph);
            if (card) {
                drawPageCard(c, x, y, page + 1);
            } else {
                Baked n = baked[slot];
                if (n != null && n.pencil != null && !n.pencil.isRecycled()) {
                    bmp.setAlpha(255);
                    c.drawBitmap(n.pencil, x, y, bmp);
                } else {
                    fill.setColor(issue.palette.paper);
                    c.drawRect(x, y, ex, y + ph, fill);
                }
            }
            c.restore();
        }
        // A notch for every stroke so far: the steps add up to the box.
        fill.setColor(INK);
        for (int i = 0; i < notchN; i++) {
            float nx = x + pw * notches[i];
            c.drawRect(nx - dp(3), y, nx + dp(3), y + dp(28), fill);
            c.drawRect(nx - dp(3), y + ph - dp(28), nx + dp(3), y + ph, fill);
        }
        // The cover's lifted edge: a shadow, an ink bar and a big handle that kicks on each stroke.
        if (g < 0.999f) {
            fill.setColor(0x66000000);
            c.drawRect(ex, y, Math.min(x + pw, ex + dp(16)), y + ph, fill);
        }
        fill.setColor(INK);
        c.drawRect(ex - dp(3), y, ex + dp(3), y + ph, fill);
        float hx = Math.max(x + dp(36), Math.min(x + pw - dp(36), ex));
        float hy = y + ph / 2f;
        float moving = gateSlide.motion(sessionSeconds);
        if (moving > 0.02f) {
            round.setColor(ComicInk.withAlpha(YELLOW, Math.round(220 * moving)));
            round.setStrokeWidth(dp(5));
            for (int k = 0; k < 3; k++) {
                float ly = hy + (k - 1) * dp(34);
                float len = dp(70 + 40 * (k % 2)) * moving;
                c.drawLine(hx - dp(46) - len, ly, hx - dp(46), ly, round);
            }
        }
        float kick = (float) ((sessionSeconds - gateKickAt) / 0.45);
        float pop = kick >= 0 && kick < 1 ? (float) Math.sin(Math.PI * kick) : 0f;
        float s = 1f + 0.25f * pop;
        r.set(hx - dp(32) * s, hy - dp(56) * s, hx + dp(32) * s, hy + dp(56) * s);
        fill.setColor(0x66000000);
        c.drawRoundRect(r.left + dp(5), r.top + dp(6), r.right + dp(5), r.bottom + dp(6), dp(12), dp(12), fill);
        fill.setColor(YELLOW);
        c.drawRoundRect(r, dp(12), dp(12), fill);
        line.setColor(INK);
        line.setStrokeWidth(dp(4));
        c.drawRoundRect(r, dp(12), dp(12), line);
        round.setColor(INK);
        round.setStrokeWidth(dp(8) * s);
        c.drawLine(hx - dp(9) * s, hy - dp(18) * s, hx + dp(9) * s, hy, round);
        c.drawLine(hx + dp(9) * s, hy, hx - dp(9) * s, hy + dp(18) * s, round);
    }

    /** The card a page turn uncovers in the first box's slot: which page comes next, or the end. */
    private void drawPageCard(Canvas c, float x, float y, int pageIdx) {
        int pw = panelW();
        int ph = panelH();
        fill.setColor(issue.palette.paper);
        c.drawRect(x, y, x + pw, y + ph, fill);
        float cx = x + pw / 2f;
        int inkC = issue.palette.ink;
        if (pageIdx >= issue.pages.size()) {
            String end = issue.isDaily() ? "THAT'S THE DAILY" : "news".equals(issue.kind) ? "THAT'S THE WIRE" : "THE END";
            bold(c, end, cx, y + ph * 0.5f, 44, inkC, Paint.Align.CENTER);
            String sub = issue.isDaily() && timesRead(issue) == 0 ? "ROW ON TO COLLECT IT" : "ROW ON TO CLOSE IT";
            bold(c, sub, cx, y + ph * 0.66f, 18, ComicInk.mix(inkC, 0xFFFFFFFF, 0.35f), Paint.Align.CENTER);
            return;
        }
        label(c, "NEXT PAGE", cx, y + ph * 0.26f, 16, ComicInk.mix(inkC, 0xFFFFFFFF, 0.4f), Paint.Align.CENTER);
        bold(c, "PAGE " + (pageIdx + 1) + " OF " + issue.pages.size(), cx, y + ph * 0.45f, 40, inkC,
                Paint.Align.CENTER);
        String title = issue.pages.get(pageIdx).title;
        if (!title.isEmpty()) {
            bold(c, title.toUpperCase(Locale.US), cx, y + ph * 0.6f, 20, issue.palette.accent, Paint.Align.CENTER);
        }
        // A daily page's four sections, in their colours.
        List<String> cats = new ArrayList<>();
        for (ComicIssue.Panel p : issue.pages.get(pageIdx).panels) {
            int k = p == null ? -1 : ComicVocab.category(p.kicker);
            if (k >= 0) {
                cats.add(ComicVocab.CATEGORIES.get(k));
            }
        }
        if (!cats.isEmpty()) {
            categoryRow(c, cats, cx, y + ph * 0.72f, 14, true);
        }
    }

    /** Category chips in a row centred on cx, top at y. */
    private void categoryRow(Canvas c, List<String> cats, float cx, float top, float size, boolean centre) {
        textPaint.setTextSize(dp(textDp(size)));
        float gap = dp(10);
        float chipH = dp(textDp(size)) + dp(14);
        float total = 0;
        for (String s : cats) {
            total += textPaint.measureText(s) + dp(24);
        }
        total += gap * (cats.size() - 1);
        float x = centre ? cx - total / 2f : cx;
        for (String s : cats) {
            float tw = textPaint.measureText(s) + dp(24);
            chip(c, s, x, top, tw, chipH, size, ComicVocab.categoryColour(s));
            x += tw + gap;
        }
    }

    /** One category chip: its colour, an ink edge, white or ink lettering - whichever reads. */
    private void chip(Canvas c, String s, float x, float top, float cw, float chipH, float size, int colour) {
        r.set(x, top, x + cw, top + chipH);
        fill.setColor(colour);
        c.drawRoundRect(r, dp(6), dp(6), fill);
        line.setColor(INK);
        line.setStrokeWidth(dp(2));
        c.drawRoundRect(r, dp(6), dp(6), line);
        bold(c, s, x + cw / 2f, top + chipH / 2f + dp(textDp(size)) * 0.36f, size, light(colour) ? INK : 0xFFFFFFFF,
                Paint.Align.CENTER);
    }

    private static boolean light(int colour) {
        int rr = (colour >> 16) & 0xFF;
        int gg = (colour >> 8) & 0xFF;
        int bb = colour & 0xFF;
        return (0.299f * rr + 0.587f * gg + 0.114f * bb) / 255f > 0.55f;
    }

    private void drawStrip(Canvas c, int w, int h) {
        float top = h - stripH();
        fill.setColor(TABLE);
        c.drawRect(0, top, w, h, fill);
        float base = top + stripH() * 0.68f;
        String left = issue.title.toUpperCase(Locale.US) + "   PAGE " + (page + 1) + "/" + issue.pages.size();
        bold(c, left, gutter(), base, 15, TEXT, Paint.Align.LEFT);

        String msg;
        int msgColour = DIM;
        float progress = -1;
        ComicIssue.Panel next = nextPanel();
        boolean stake = next != null && (next.fast != null || next.easy != null);
        if (!lit) {
            msg = "DRAWING THE NEXT BOX...";
        } else if (doneAt < 0) {
            int need = strokes < 3 ? 3 - strokes : strokes < 5 ? 5 - strokes : 0;
            msg = strokes < 3 ? "ROW TO INK IT  (" + need + ")" : strokes < 5 ? "ROW TO COLOUR IT  (" + need + ")"
                    : "ROW FOR THE WORDS";
            msgColour = TEXT;
        } else {
            progress = gateShown;
            String what = cur < 3 ? "NEXT BOX" : page + 1 < issue.pages.size() ? "PAGE TURNS" : "THE END";
            int cat = next != null && cur < 3 ? ComicVocab.category(next.kicker) : -1;
            if (cat >= 0) {
                what = "NEXT: " + ComicVocab.CATEGORIES.get(cat);
            }
            float row = rowFraction();
            float read = readFraction();
            if (finalAt >= 0) {
                msg = what + "!";
                msgColour = YELLOW;
            } else if (row <= read) {
                int leftM = Math.max(1, Math.round(panelMetres() * (1f - row)));
                msg = what + " IN " + leftM + " m  -  EVERY STROKE SLIDES IT";
            } else {
                ComicIssue.Panel shown = issue.pages.get(page).panels[cur].resolve(effortOf[cur]);
                int leftS = Math.max(1, (int) Math.ceil(readSeconds(shown) * (1f - read)));
                msg = what + " IN " + leftS + " s  -  TIME TO READ";
            }
        }
        if (stake && lit) {
            // The stake in the next ten seconds: say what pulling hard will change.
            float ratio = wattsN > 0 ? (float) (wattsSum / wattsN / Math.max(40, profile.typicalWatts())) : 0f;
            String want = next.fast != null ? "PULL HARD INTO THE NEXT BOX - IT CHANGES THE STORY"
                    : "EASE OFF INTO THE NEXT BOX - IT CHANGES THE STORY";
            bold(c, want, w * 0.5f, base, 15, WARN, Paint.Align.CENTER);
            meter(c, w - gutter() - dp(260), top + stripH() * 0.3f, dp(260), stripH() * 0.4f, ratio / 1.5f,
                    1.1f / 1.5f, ratio >= 1.1f ? WARN : BLUE);
            return;
        }
        bold(c, msg, w * 0.5f, base, 15, msgColour, Paint.Align.CENTER);
        if (progress >= 0) {
            meter(c, w - gutter() - dp(220), top + stripH() * 0.32f, dp(220), stripH() * 0.36f, progress, -1, ACCENT);
        }
    }

    private void meter(Canvas c, float x, float y, float bw, float bh, float v, float mark, int colour) {
        fill.setColor(0xFF2A3242);
        r.set(x, y, x + bw, y + bh);
        c.drawRoundRect(r, bh / 2, bh / 2, fill);
        fill.setColor(colour);
        r.set(x, y, x + bw * Math.max(0.02f, Math.min(1f, v)), y + bh);
        c.drawRoundRect(r, bh / 2, bh / 2, fill);
        if (mark > 0) {
            fill.setColor(TEXT);
            c.drawRect(x + bw * mark - dp(1.5f), y - dp(3), x + bw * mark + dp(1.5f), y + bh + dp(3), fill);
        }
    }

    /** n segments filling to v (0..1) - the shelf's and the end card's "row to open" slider. */
    private void notchBar(Canvas c, float x, float y, float bw, float bh, int n, float v, int colour) {
        float gap = dp(6);
        float sw = (bw - gap * (n - 1)) / n;
        for (int k = 0; k < n; k++) {
            float sx = x + k * (sw + gap);
            fill.setColor(0xFF2A3242);
            r.set(sx, y, sx + sw, y + bh);
            c.drawRoundRect(r, dp(4), dp(4), fill);
            float f = Math.max(0f, Math.min(1f, v * n - k));
            if (f > 0.01f) {
                fill.setColor(colour);
                r.set(sx, y, sx + sw * f, y + bh);
                c.drawRoundRect(r, dp(4), dp(4), fill);
            }
        }
    }

    private void drawTurn(Canvas c, int w, int h) {
        float t = (float) ((sessionSeconds - modeAt) / TURN_SECONDS);
        if (t >= 1f) {
            recycleOldPage();
            turnFromCurtain = false;
            mode = M_READ;
            modeAt = sessionSeconds;
            drawPage(c, w, h);
            drawStrip(c, w, h);
            return;
        }
        drawPage(c, w, h);
        drawStrip(c, w, h);
        if (oldPage != null) {
            float e = t * t * (3 - 2 * t);
            c.save();
            c.translate(-w * 1.05f * e, 0);
            c.rotate(-8f * e, 0, h);
            fill.setColor(0x66000000);
            c.drawRect(w, 0, w + dp(30), h - stripH(), fill);
            fill.setColor(PAPER);
            c.drawRect(0, 0, w, h - stripH() + gutter() * 0.5f, fill);
            for (int k = 0; k < 4; k++) {
                if (k == 0 && turnFromCurtain) {
                    // The page card the curtain uncovered goes with the page.
                    drawPageCard(c, panelX(0), panelY(0), page);
                } else {
                    drawFinished(c, oldPage[k], panelX(k), panelY(k));
                }
                border(c, panelX(k), panelY(k));
            }
            c.restore();
        }
        if (issue != null && !issue.pages.get(page).title.isEmpty()) {
            pageTitle(c, w, h, issue.pages.get(page).title);
        }
    }

    private void pageTitle(Canvas c, int w, int h, String title) {
        String s = title.toUpperCase(Locale.US);
        textPaint.setTextSize(dp(textDp(26)));
        float tw = textPaint.measureText(s);
        fill.setColor(0xF014121A);
        r.set(w / 2f - tw / 2f - dp(24), h * 0.42f - dp(40), w / 2f + tw / 2f + dp(24), h * 0.42f + dp(16));
        c.drawRoundRect(r, dp(10), dp(10), fill);
        bold(c, s, w / 2f, h * 0.42f, 26, YELLOW, Paint.Align.CENTER);
    }

    private void drawCoverPhase(Canvas c, int w, int h) {
        if (bigCover != null) {
            float x = (w - bigCover.getWidth()) / 2f;
            c.drawBitmap(bigCover, x, 0, bmp);
        } else {
            centred(c, issue.title.toUpperCase(Locale.US), w / 2f, h / 2f, 30, TEXT);
        }
        boolean resume = page > 0 || cur > 0;
        String hint = resume ? "PAGE " + (page + 1) + " OF " + issue.pages.size() + " - ROW TO PICK UP WHERE YOU LEFT OFF"
                : "ROW TO OPEN IT";
        float base = h - dp(16);
        textPaint.setTextSize(dp(textDp(16)));
        float tw = textPaint.measureText(hint);
        fill.setColor(0xF014121A);
        r.set(w / 2f - tw / 2f - dp(18), base - dp(28), w / 2f + tw / 2f + dp(18), base + dp(12));
        c.drawRoundRect(r, dp(10), dp(10), fill);
        bold(c, hint, w / 2f, base, 16, ACCENT, Paint.Align.CENTER);
        // Opening by itself after a while, too: a rower's hands are busy.
        if (sessionSeconds - modeAt > 7) {
            startReading();
        }
        if (bigCover != null) {
            float side = (w - bigCover.getWidth()) / 2f;
            if (side > dp(220)) {
                float y = h * 0.3f;
                if (issue.isDaily()) {
                    bold(c, "THE DAILY  -  " + dayName(issue), dp(24), h * 0.2f, 20, YELLOW, Paint.Align.LEFT);
                    String state = timesRead(issue) > 0 ? "IN YOUR COLLECTION" : "READ IT TO THE END TO COLLECT IT";
                    label(c, state, dp(24), h * 0.2f + dp(30), 14, ACCENT, Paint.Align.LEFT);
                }
                if (!issue.blurb.isEmpty()) {
                    y = wrapText(c, issue.blurb, dp(24), y, side - dp(48), 18, TEXT);
                }
                if (issue.isNewsLike() && !issue.sources.isEmpty()) {
                    label(c, issue.sources.size() + " SOURCES, LISTED AT THE END", dp(24), Math.max(h * 0.75f, y + dp(30)),
                            13, DIM, Paint.Align.LEFT);
                }
                // Right of the cover, a daily lists its sections in their colours.
                if (issue.isDaily()) {
                    float rx = (w + bigCover.getWidth()) / 2f + dp(24);
                    float cy = h * 0.3f;
                    bold(c, "INSIDE", rx, cy - dp(16), 15, DIM, Paint.Align.LEFT);
                    for (String cat : issue.categories()) {
                        textPaint.setTextSize(dp(textDp(16)));
                        float cw = Math.min(side - dp(48), textPaint.measureText(cat) + dp(28));
                        chip(c, cat, rx, cy, cw, dp(textDp(16)) + dp(16), 16, ComicVocab.categoryColour(cat));
                        cy += dp(textDp(16)) + dp(26);
                    }
                }
            }
        }
    }

    /** Left-aligned wrapped text; returns the baseline of the last line. */
    private float wrapText(Canvas c, String s, float x, float y, float maxW, float size, int colour) {
        textPaint.setTextSize(dp(textDp(size)));
        String[] words = s.split("\\s+");
        StringBuilder lineB = new StringBuilder();
        float lh = dp(textDp(size)) * 1.3f;
        for (String word : words) {
            String t = lineB.length() == 0 ? word : lineB + " " + word;
            if (textPaint.measureText(t) > maxW && lineB.length() > 0) {
                bold(c, lineB.toString(), x, y, size, colour, Paint.Align.LEFT);
                y += lh;
                lineB.setLength(0);
                lineB.append(word);
            } else {
                lineB.setLength(0);
                lineB.append(t);
            }
        }
        if (lineB.length() > 0) {
            bold(c, lineB.toString(), x, y, size, colour, Paint.Align.LEFT);
        }
        return y;
    }

    /** Centred wrapped small print, at most maxLines; returns the baseline after the last line. */
    private float wrapCentred(Canvas c, String s, float cx, float y, float maxW, float size, int colour, int maxLines) {
        dimPaint.setTextSize(dp(textDp(size)));
        String[] words = s.split("\\s+");
        StringBuilder lineB = new StringBuilder();
        float lh = dp(textDp(size)) * 1.35f;
        int lines = 0;
        for (String word : words) {
            String t = lineB.length() == 0 ? word : lineB + " " + word;
            if (dimPaint.measureText(t) > maxW && lineB.length() > 0) {
                if (++lines >= maxLines) {
                    label(c, lineB + " ...", cx, y, size, colour, Paint.Align.CENTER);
                    return y + lh;
                }
                label(c, lineB.toString(), cx, y, size, colour, Paint.Align.CENTER);
                y += lh;
                lineB.setLength(0);
                lineB.append(word);
            } else {
                lineB.setLength(0);
                lineB.append(t);
            }
        }
        if (lineB.length() > 0) {
            label(c, lineB.toString(), cx, y, size, colour, Paint.Align.CENTER);
            y += lh;
        }
        return y;
    }

    private void drawEnd(Canvas c, int w, int h) {
        if (endOpenAt >= 0 && sessionSeconds >= endOpenAt) {
            ComicIssue next = endNext;
            if (next != null) {
                openIssue(next, -1);
            } else {
                openShelf();
            }
            return;
        }
        boolean news = "news".equals(issue.kind);
        boolean daily = issue.isDaily();
        double t = sessionSeconds - modeAt;
        // The cover stays baked through the read: show it again beside the stats, so the end
        // card is the issue closing rather than an empty screen.
        float cx = w / 2f;
        c.save();
        c.translate(shake.dx, shake.dy);
        if (bigCover != null && !bigCover.isRecycled()) {
            float ch = h * 0.8f;
            float cw = ch * bigCover.getWidth() / (float) bigCover.getHeight();
            float x = gutter() * 3;
            float y = (h - ch) / 2f - dp(14);
            float tilt = -2.5f;
            c.save();
            c.rotate(tilt, x + cw / 2, y + ch / 2);
            fill.setColor(0x66000000);
            c.drawRect(x + dp(8), y + dp(10), x + cw + dp(8), y + ch + dp(10), fill);
            endRect.set(x, y, x + cw, y + ch);
            c.drawBitmap(bigCover, null, endRect, bmp);
            c.restore();
            if (daily) {
                stamp(c, x + cw / 2f, y + ch * 0.6f, cw * 0.86f, t);
            }
            cx = (x + cw + w) / 2f;
        } else if (daily) {
            stamp(c, w * 0.22f, h * 0.5f, w * 0.3f, t);
            cx = w * 0.64f;
        }
        c.restore();
        bold(c, daily ? "THAT'S THE DAILY" : news ? "THAT'S THE WIRE" : "THE END", cx, h * 0.2f, 44, YELLOW,
                Paint.Align.CENTER);
        bold(c, issue.title.toUpperCase(Locale.US), cx, h * 0.29f, 20, TEXT, Paint.Align.CENTER);
        double metres = sessionMeters - issueStartMeters;
        double secs = activeSeconds - issueStartActive;
        String stats = issuePanelsRead + " BOXES   " + Math.round(metres) + " m   " + clock(secs) + " ROWING";
        bold(c, stats, cx, h * 0.37f, 20, ACCENT, Paint.Align.CENTER);
        float y = h * 0.46f;
        if (daily) {
            bold(c, "COLLECTED " + collectedDates.size(), cx, y, 26, YELLOW, Paint.Align.CENTER);
            y += dp(22);
            float cell = Math.min(dp(46), (w - cx) * 2f * 0.9f / STRIP_DAYS - dp(6));
            float stripW = STRIP_DAYS * cell + (STRIP_DAYS - 1) * dp(6);
            float pulse = 0f;
            double sinceLand = sessionSeconds - stampLandedAt;
            if (stampLanded && sinceLand < 0.6) {
                pulse = (float) Math.sin(Math.PI * sinceLand / 0.6);
            }
            drawDayStrip(c, cx - stripW / 2f, y, cell, STRIP_DAYS, 0, issue.date, pulse, false);
            y += cell + dp(46);
        }
        if (issue.isNewsLike() && !issue.sources.isEmpty()) {
            label(c, "SOURCES", cx, y, 13, DIM, Paint.Align.CENTER);
            y += dp(26);
            if (daily) {
                // Many stories, many sources: the publishers in one wrapped block.
                List<String> pubs = new ArrayList<>();
                for (ComicIssue.Source s : issue.sources) {
                    if (!s.publisher.isEmpty() && !pubs.contains(s.publisher)) {
                        pubs.add(s.publisher);
                    }
                }
                StringBuilder sb = new StringBuilder();
                for (String p : pubs) {
                    sb.append(sb.length() == 0 ? "" : "  -  ").append(p);
                }
                wrapCentred(c, sb.toString(), cx, y, (w - cx) * 1.7f, 12, DIM, 4);
            } else {
                for (int k = 0; k < issue.sources.size() && k < 9; k++) {
                    ComicIssue.Source s = issue.sources.get(k);
                    String one = s.publisher + " - " + s.title;
                    if (one.length() > 70) {
                        one = one.substring(0, 67) + "...";
                    }
                    label(c, one, cx, y, 12, DIM, Paint.Align.CENTER);
                    y += dp(22);
                }
            }
        }
        ComicIssue next = endNext;
        String hint = next != null ? "ROW 5 STROKES FOR " + (next.isDaily() ? "THE DAILY - " + dayName(next)
                : next.title.toUpperCase(Locale.US)) + "   -   TAP FOR THE SHELF"
                : "ROW 5 STROKES OR TAP FOR THE SHELF";
        notchBar(c, cx - dp(160), h - dp(70), dp(320), dp(12), 5, endSlide.value(sessionSeconds, strokePhase()), ACCENT);
        bold(c, hint, cx, h - dp(30), 16, TEXT, Paint.Align.CENTER);
    }

    /** The collection stamp, slammed onto the cover of a finished daily. */
    private void stamp(Canvas c, float sx, float sy, float sw, double t) {
        float p = (float) ((t - 0.6) / 0.24);
        if (p <= 0f) {
            return;
        }
        if (p >= 1f && !stampLanded) {
            stampLanded = true;
            stampLandedAt = sessionSeconds;
            shake.kick(dp(firstCollect ? 10 : 5));
        }
        float q = Math.min(1f, p);
        float scale = 2.3f - 1.3f * q * q;
        int alpha = Math.round(255 * Math.min(1f, q * 1.6f));
        float sh = dp(118);
        c.save();
        c.rotate(-12f, sx, sy);
        c.scale(scale, scale, sx, sy);
        r.set(sx - sw / 2f, sy - sh / 2f, sx + sw / 2f, sy + sh / 2f);
        fill.setColor(ComicInk.withAlpha(0xFFFFF8E7, Math.round(alpha * 0.92f)));
        c.drawRoundRect(r, dp(14), dp(14), fill);
        line.setColor(ComicInk.withAlpha(STAMP_RED, alpha));
        line.setStrokeWidth(dp(7));
        c.drawRoundRect(r, dp(14), dp(14), line);
        r.inset(dp(9), dp(9));
        line.setStrokeWidth(dp(2.5f));
        c.drawRoundRect(r, dp(9), dp(9), line);
        int col = ComicInk.withAlpha(STAMP_RED, alpha);
        String big = firstCollect ? "COLLECTED" : "IN YOUR COLLECTION";
        textPaint.setTextSize(dp(textDp(34)));
        float size = textPaint.measureText(big) > sw * 0.86f ? 34 * sw * 0.86f / textPaint.measureText(big) : 34;
        bold(c, big, sx, sy + dp(6), size, col, Paint.Align.CENTER);
        bold(c, (firstCollect ? "No. " + collectedDates.size() + "  -  " : "") + ComicLetters.dateLine(issue.date),
                sx, sy + dp(38), 15, col, Paint.Align.CENTER);
        c.restore();
    }

    private final RectF endRect = new RectF();

    /**
     * A row (or rows of seven) of days, oldest first: collected (filled), on the tablet but not yet
     * collected (gold edge, with the reading progress), missed (faint). Today has a white ring.
     */
    private void drawDayStrip(Canvas c, float x, float y, float cell, int cols, int pageBack, String highlight,
                              float pulse, boolean tappable) {
        float gap = dp(6);
        int first = pageBack * STRIP_DAYS;
        for (int j = 0; j < STRIP_DAYS; j++) {
            int idx = first + (STRIP_DAYS - 1 - j);
            if (idx >= stripDates.size()) {
                continue;
            }
            String date = stripDates.get(idx);
            float cxl = x + (j % cols) * (cell + gap);
            float cyt = y + (j / cols) * (cell + gap);
            float grow = date.equals(highlight) ? pulse * dp(8) : 0f;
            r.set(cxl - grow, cyt - grow, cxl + cell + grow, cyt + cell + grow);
            boolean got = collectedDates.contains(date);
            ComicIssue d = dailies.get(date);
            int text;
            if (got) {
                fill.setColor(ACCENT);
                c.drawRoundRect(r, dp(8), dp(8), fill);
                text = INK;
            } else if (d != null) {
                fill.setColor(0xFF2A3242);
                c.drawRoundRect(r, dp(8), dp(8), fill);
                if (inProgress(d)) {
                    fill.setColor(WARN);
                    float f = (savedPage(d) * 4 + savedPanel(d)) / (float) Math.max(1, d.panelCount());
                    c.drawRect(r.left + dp(4), r.bottom - dp(8), r.left + dp(4) + (r.width() - dp(8)) * f,
                            r.bottom - dp(4), fill);
                }
                line.setColor(WARN);
                line.setStrokeWidth(dp(2.5f));
                c.drawRoundRect(r, dp(8), dp(8), line);
                text = TEXT;
            } else {
                line.setColor(0xFF39435A);
                line.setStrokeWidth(dp(1.5f));
                c.drawRoundRect(r, dp(8), dp(8), line);
                text = FAINT;
            }
            if (date.equals(todayP)) {
                line.setColor(0xFFFFFFFF);
                line.setStrokeWidth(dp(2));
                r.inset(-dp(4), -dp(4));
                c.drawRoundRect(r, dp(10), dp(10), line);
                r.inset(dp(4), dp(4));
            }
            String day = String.valueOf(Integer.parseInt(date.substring(8)));
            bold(c, day, r.centerX(), r.centerY() + dp(textDp(16)) * 0.36f, 16, text, Paint.Align.CENTER);
            if (tappable && d != null) {
                cellRects.add(new RectF(r));
                cellDates.add(date);
            }
        }
    }

    private void drawShelf(Canvas c, int w, int h) {
        if (shelfOpenAt >= 0 && sessionSeconds >= shelfOpenAt && selectedIssue != null) {
            openIssue(selectedIssue, -1);
            return;
        }
        coverRects.clear();
        chipRects.clear();
        cellRects.clear();
        cellDates.clear();
        dailyRect.setEmpty();
        olderRect.setEmpty();
        newerRect.setEmpty();
        float left = gutter() * 2;
        float top = dp(72);
        float bottom = h - dp(70);
        float lift = shelfSlide.value(sessionSeconds, strokePhase()) * dp(18);

        // ---- THE DAILY: today's paper and the collection, on the left.
        float colW = Math.min(w * 0.28f, dp(520));
        drawDailyColumn(c, left, top, colW, bottom, lift);
        fill.setColor(0xFF2A3242);
        c.drawRect(left + colW + dp(17), top - dp(20), left + colW + dp(19), bottom, fill);

        // ---- The shelf: stories and the week's news.
        float sx0 = left + colW + dp(36);
        float sx1 = w - gutter() * 2;
        bold(c, "COMIC SHELF", sx0, dp(44), 26, TEXT, Paint.Align.LEFT);
        if (selectedIssue != null) {
            String name = selectedIssue.isDaily() ? "THE DAILY" : selectedIssue.title.toUpperCase(Locale.US);
            bold(c, "ROW 3 STROKES TO OPEN " + name + "  -  OR TAP ANY COVER", sx1, dp(44), 15, ACCENT, Paint.Align.RIGHT);
        }
        if (shelf.isEmpty()) {
            centred(c, "NO ISSUES YET - THEY ARRIVE FROM THE LAPTOP", (sx0 + sx1) / 2f, h / 2f, 18, DIM);
        } else {
            int n = shelf.size();
            int cols = n <= 5 ? n : (n + 1) / 2;
            int rows = n <= 5 ? 1 : 2;
            float labelH = dp(52);
            float gap = dp(22);
            float cellH = (bottom - top) / rows - labelH;
            float regionW = sx1 - sx0;
            float cw = Math.min((regionW - gap * (cols - 1)) / cols, cellH * 5f / 7f);
            float ch = cw * 7f / 5f;
            float totalW = cols * cw + (cols - 1) * gap;
            float x0 = sx0 + (regionW - totalW) / 2f;
            for (ComicIssue is : shelf) {
                requestCover(is, Math.round(cw), Math.round(ch));
            }
            for (int k = 0; k < n; k++) {
                ComicIssue is = shelf.get(k);
                float x = x0 + (k % cols) * (cw + gap);
                float y = top + (k / cols) * (ch + labelH);
                coverRects.add(new RectF(x, y, x + cw, y + ch));
                drawShelfCover(c, is, x, y, cw, ch, is == selectedIssue ? lift : 0f);
                String status;
                int col = DIM;
                if (inProgress(is)) {
                    status = "PAGE " + (savedPage(is) + 1) + "/" + is.pages.size();
                    col = ACCENT;
                } else if (!seen(is)) {
                    status = "NEW";
                    col = WARN;
                } else {
                    status = timesRead(is) > 0 ? "READ" + (timesRead(is) > 1 ? " x" + timesRead(is) : "") : "OPENED";
                }
                String kind = "news".equals(is.kind) ? "NEWS - " + is.date : is.pages.size() + " PAGES";
                if (is == selectedIssue) {
                    notchBar(c, x, y + ch + dp(6), cw, dp(9), 3, shelfSlide.value(sessionSeconds, strokePhase()), ACCENT);
                }
                bold(c, status, x, y + ch + dp(36), 13, col, Paint.Align.LEFT);
                label(c, kind, x + cw, y + ch + dp(36), 11, DIM, Paint.Align.RIGHT);
            }
        }
        // Wish list: the laptop logs these so the next batch of issues follows the rower's taste.
        float cy = h - dp(34);
        label(c, "WANT MORE? TAP A KIND:", gutter() * 2, cy + dp(6), 13, DIM, Paint.Align.LEFT);
        textPaint.setTextSize(dp(textDp(13)));
        float cx = gutter() * 2 + dp(230);
        for (String kind : REQUEST_KINDS) {
            boolean asked = bests.get("comic.req." + kind.toLowerCase(Locale.US), -1) == today();
            String s = asked ? kind + " ✓" : kind;
            float tw = textPaint.measureText(s) + dp(28);
            RectF chipR = new RectF(cx, cy - dp(18), cx + tw, cy + dp(16));
            chipRects.add(chipR);
            fill.setColor(asked ? 0xFF24524B : 0xFF2A3242);
            c.drawRoundRect(chipR, dp(17), dp(17), fill);
            bold(c, s, cx + tw / 2, cy + dp(5), 13, asked ? ACCENT : TEXT, Paint.Align.CENTER);
            cx += tw + dp(12);
        }
        if (sessionSeconds - noteAt < 4) {
            bold(c, note, w - gutter() * 2, cy + dp(5), 13, ACCENT, Paint.Align.RIGHT);
        }
    }

    /** A cover on the shelf: glow and frame if it is the one rowing will open, lifted a notch a stroke. */
    private void drawShelfCover(Canvas c, ComicIssue is, float x, float y, float cw, float ch, float lift) {
        boolean sel = is == selectedIssue;
        float yy = y - lift;
        if (sel) {
            float pulse = 0.5f + 0.5f * (float) Math.sin(sessionSeconds * 3);
            Fx.glow(c, x + cw / 2, yy + ch / 2, cw * 0.85f, ComicInk.withAlpha(ACCENT, 60 + Math.round(50 * pulse)));
        }
        Bitmap cov = covers.get(is.id);
        if (cov != null && !cov.isRecycled()) {
            c.drawBitmap(cov, x, yy, bmp);
        } else {
            fill.setColor(UNLIT);
            c.drawRect(x, yy, x + cw, yy + ch, fill);
            bold(c, is.title.toUpperCase(Locale.US), x + cw / 2, yy + ch / 2, 14, DIM, Paint.Align.CENTER);
        }
        if (sel) {
            line.setColor(ACCENT);
            line.setStrokeWidth(dp(4));
            c.drawRect(x - dp(4), yy - dp(4), x + cw + dp(4), yy + ch + dp(4), line);
        }
    }

    /** THE DAILY: the newest paper as a big card, what is inside it, and the collection strip. */
    private void drawDailyColumn(Canvas c, float x0, float top, float colW, float bottom, float lift) {
        bold(c, "THE DAILY", x0, dp(44), 26, YELLOW, Paint.Align.LEFT);
        bold(c, "COLLECTED " + collectedDates.size(), x0 + colW, dp(44), 16, ACCENT, Paint.Align.RIGHT);
        if (newestDaily != null) {
            // TODAY / YESTERDAY / its date, as a pill beside the heading (the cover's own masthead
            // carries the date too, so nothing is laid over it).
            textPaint.setTextSize(dp(textDp(26)));
            float hx = x0 + textPaint.measureText("THE DAILY") + dp(14);
            String day = dayName(newestDaily);
            textPaint.setTextSize(dp(textDp(15)));
            float tw = textPaint.measureText(day) + dp(22);
            r.set(hx, dp(44) - dp(textDp(15)) - dp(8), hx + tw, dp(44) + dp(7));
            fill.setColor(newestDaily.date.equals(todayP) ? WARN : 0xFF2A3242);
            c.drawRoundRect(r, dp(14), dp(14), fill);
            bold(c, day, r.centerX(), dp(44) - dp(1), 15, newestDaily.date.equals(todayP) ? INK : TEXT,
                    Paint.Align.CENTER);
        }

        float gap = dp(6);
        float cell = Math.min(dp(52), (colW - gap * 6) / 7f);
        float stripBlock = dp(30) + cell * 2 + gap + dp(30);
        float stripTop = bottom - stripBlock;
        float cardBottom = stripTop - dp(58);
        float ch = cardBottom - top;
        float cw = ch * 5f / 7f;
        if (cw > colW * 0.72f) {
            cw = colW * 0.72f;
            ch = cw * 7f / 5f;
        }
        ComicIssue d = newestDaily;
        if (d != null) {
            requestCover(d, Math.round(cw), Math.round(ch));
            dailyRect.set(x0, top, x0 + cw, top + ch);
            drawShelfCover(c, d, x0, top, cw, ch, d == selectedIssue ? lift : 0f);
            // What is inside: the sections in their colours, beside the cover.
            float lx = x0 + cw + dp(14);
            float lw = colW - cw - dp(14);
            if (lw > dp(70)) {
                label(c, "INSIDE", lx, top + dp(16), 12, DIM, Paint.Align.LEFT);
                float ly = top + dp(28);
                float chipH = dp(textDp(12)) + dp(14);
                for (String cat : d.categories()) {
                    if (ly + chipH > top + ch) {
                        break;
                    }
                    chip(c, cat, lx, ly, lw, chipH, 12, ComicVocab.categoryColour(cat));
                    ly += chipH + dp(8);
                }
            }
            String status;
            int col;
            if (inProgress(d)) {
                status = "PAGE " + (savedPage(d) + 1) + "/" + d.pages.size();
                col = ACCENT;
            } else if (timesRead(d) > 0) {
                status = "COLLECTED ✓";
                col = ACCENT;
            } else {
                status = "NEW - READ IT TO COLLECT IT";
                col = WARN;
            }
            if (d == selectedIssue) {
                notchBar(c, x0, top + ch + dp(6), cw, dp(9), 3, shelfSlide.value(sessionSeconds, strokePhase()), ACCENT);
            }
            bold(c, status, x0, top + ch + dp(36), 13, col, Paint.Align.LEFT);
            label(c, d.panelCount() + " STORIES", x0 + colW, top + ch + dp(36), 11, DIM, Paint.Align.RIGHT);
        } else {
            r.set(x0, top, x0 + cw, top + ch);
            fill.setColor(UNLIT);
            c.drawRoundRect(r, dp(8), dp(8), fill);
            centred(c, "NO PAPER YET", x0 + cw / 2f, top + ch * 0.45f, 18, DIM);
            wrapCentred(c, "THE DAILY ARRIVES FROM THE LAPTOP - FOUR SECTIONS A PAGE, ONE PAPER A DAY",
                    x0 + cw / 2f, top + ch * 0.45f + dp(34), cw - dp(30), 12, DIM, 4);
        }

        // ---- The collection: two weeks at a time, oldest top-left.
        int first = stripPage * STRIP_DAYS;
        int last = Math.min(stripDates.size() - 1, first + STRIP_DAYS - 1);
        if (last >= first) {
            String range = monthDay(stripDates.get(last)) + " - " + monthDay(stripDates.get(first));
            label(c, stripPage == 0 ? "LAST 14 DAYS" : range, x0, stripTop + dp(18), 13, DIM, Paint.Align.LEFT);
        }
        float ax = x0 + colW;
        if (stripPage > 0) {
            newerRect.set(ax - dp(96), stripTop - dp(4), ax, stripTop + dp(26));
            fill.setColor(0xFF2A3242);
            c.drawRoundRect(newerRect, dp(13), dp(13), fill);
            bold(c, "NEWER ›", newerRect.centerX(), stripTop + dp(16), 12, TEXT, Paint.Align.CENTER);
            ax -= dp(104);
        }
        if (stripPage < STRIP_PAGES - 1) {
            olderRect.set(ax - dp(96), stripTop - dp(4), ax, stripTop + dp(26));
            fill.setColor(0xFF2A3242);
            c.drawRoundRect(olderRect, dp(13), dp(13), fill);
            bold(c, "‹ OLDER", olderRect.centerX(), stripTop + dp(16), 12, TEXT, Paint.Align.CENTER);
        }
        float gridW = cell * 7 + gap * 6;
        drawDayStrip(c, x0 + (colW - gridW) / 2f, stripTop + dp(32), cell, 7, stripPage, "", 0f, true);
        // Legend.
        float ly = stripTop + dp(32) + cell * 2 + gap + dp(22);
        float lx = x0;
        lx = legend(c, lx, ly, ACCENT, true, "COLLECTED");
        lx = legend(c, lx, ly, WARN, false, "READY - TAP TO READ");
        legend(c, lx, ly, 0xFF39435A, false, "MISSED");
    }

    private float legend(Canvas c, float x, float base, int colour, boolean filled, String text) {
        float s = dp(12);
        r.set(x, base - s, x + s, base);
        if (filled) {
            fill.setColor(colour);
            c.drawRoundRect(r, dp(3), dp(3), fill);
        } else {
            line.setColor(colour);
            line.setStrokeWidth(dp(2));
            c.drawRoundRect(r, dp(3), dp(3), line);
        }
        label(c, text, x + s + dp(6), base, 11, DIM, Paint.Align.LEFT);
        dimPaint.setTextSize(dp(textDp(11)));
        return x + s + dp(6) + dimPaint.measureText(text) + dp(16);
    }
}

package com.codex.waterrowerdiagnostic;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.MotionEvent;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * COMICS (3.31): a four-square comic that draws itself while you row. The rower's idea - "each row
 * lights up the next box then goes to the next scene" - with the vitals strip kept above it.
 *
 * <p>A box lights up as a pencil sketch; strokes 1-3 wipe the ink across it, 4-5 flood the colour,
 * and each stroke after that pops a caption, a bubble or the sound effect (sized by how hard that
 * stroke was). The next box lights when this one is finished, read (0.45 s a word) and rowed past
 * (about 22 s at the rower's typical speed). A panel can have a fast and an easy version: the
 * power the rower puts into a box picks which they see, and the strip says so beforehand - the
 * stake in the next ten seconds.
 *
 * <p>GPU budget: every panel is baked to bitmaps on a background thread with a software Canvas
 * ({@link AndroidComicPen}); a frame is a handful of bitmap draws, a clip and some text. Memory:
 * one 936x421 layer is ~1.6 MB; a page holds about nine of them.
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
    private static final float TURN_SECONDS = 0.9f;

    private final PersonalBests bests;
    private final Host host;
    private final Context ctx;
    private ExecutorService baker;
    /** Bumped whenever baked work becomes stale (new issue, stop), so late results are recycled. */
    private int generation;

    private List<ComicIssue> issues = new ArrayList<>();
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
    private float inkTarget;
    private float inkShown;
    private float colourTarget;
    private float colourShown;
    private int popped;
    private final double[] popAt = new double[8];
    private float sfxScale = 1f;
    private double doneAt = -1;
    private double wattsSum;
    private int wattsN;
    private final Fx.Shake shake = new Fx.Shake();

    // ---------------------------------------------------------------- shelf
    private final List<ComicIssue> shelf = new ArrayList<>();
    private final Map<String, Bitmap> covers = new HashMap<>();
    private final List<RectF> coverRects = new ArrayList<>();
    private final List<RectF> chipRects = new ArrayList<>();
    private int selected;
    private int shelfStrokes;
    private int endStrokes;
    private String note = "";
    private double noteAt = -10;

    private final Paint bmp = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();

    /** One box, baked: the three passes and each piece of lettering as its own small bitmap. */
    private static final class Baked {
        int pageIdx;
        int panelIdx;
        int effort;
        int w;
        int h;
        boolean finishedOnly;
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
    }

    /* ================================================================ lifecycle */

    @Override
    protected void onStart() {
        generation++;
        baker = Executors.newSingleThreadExecutor();
        mode = M_LOADING;
        final int gen = generation;
        baker.execute(() -> {
            List<String> problems = new ArrayList<>();
            List<ComicIssue> all = ComicLibrary.loadAll(ctx, problems);
            post(() -> {
                if (gen == generation) {
                    issues = all;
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

    private String key(String id, String what) {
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

    /* ================================================================ shelf */

    private void openShelf() {
        saveProgress();
        mode = M_SHELF;
        modeAt = sessionSeconds;
        issue = null;
        shelfStrokes = 0;
        for (int k = 0; k < 4; k++) {
            if (baked[k] != null) {
                baked[k].recycle();
                baked[k] = null;
            }
        }
        recycleOldPage();
        if (bigCover != null) {
            bigCover.recycle();
            bigCover = null;
        }
        generation++;
        pending.clear();
        shelf.clear();
        List<ComicIssue> news = new ArrayList<>();
        for (ComicIssue c : issues) {
            if ("news".equals(c.kind)) {
                news.add(c);
            } else {
                shelf.add(c);
            }
        }
        // Newest two news issues only: old news is old.
        Collections.sort(news, (a, b) -> b.date.compareTo(a.date));
        for (int k = 0; k < news.size() && k < 2; k++) {
            shelf.add(news.get(k));
        }
        Collections.sort(shelf, (a, b) -> Integer.compare(rank(a), rank(b)));
        if (shelf.size() > 10) {
            shelf.subList(10, shelf.size()).clear();
        }
        selected = 0;
    }

    /** In progress first, then unopened, then read; news before stories within each. */
    private int rank(ComicIssue c) {
        int group = inProgress(c) ? 0 : !seen(c) ? 1 : 2;
        return group * 10 + ("news".equals(c.kind) ? 0 : 1);
    }

    private void requestCovers(int cw, int ch) {
        for (ComicIssue c : shelf) {
            String k = "cover:" + c.id + ":" + cw;
            if (covers.containsKey(c.id) || pending.contains(k)) {
                continue;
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
        resetBox();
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
        switch (mode) {
            case M_SHELF:
                if (!shelf.isEmpty()) {
                    shelfStrokes++;
                    if (shelfStrokes >= 3) {
                        openIssue(shelf.get(Math.min(selected, shelf.size() - 1)), -1);
                    }
                }
                return;
            case M_COVER:
                if (sessionSeconds - modeAt > 1.2) {
                    startReading();
                }
                return;
            case M_END:
                endStrokes++;
                if (endStrokes >= 5) {
                    ComicIssue next = nextIssue();
                    if (next != null) {
                        openIssue(next, -1);
                    } else {
                        openShelf();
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
        strokes++;
        Baked b = baked[cur];
        int letters = b != null ? b.els.size() : 0;
        if (strokes <= 3) {
            inkTarget = strokes / 3f;
        } else if (strokes <= 5) {
            inkTarget = 1f;
            colourTarget = (strokes - 3) / 2f;
        } else if (popped < letters) {
            inkTarget = 1f;
            colourTarget = 1f;
            ComicLetters.Element e = b.els.get(popped);
            if (e.kind == ComicLetters.SFX) {
                float ratio = (float) (watts / typical);
                sfxScale = Math.max(0.7f, Math.min(1.3f, 0.55f + 0.5f * ratio));
                shake.kick(dp(3f + 6f * Math.max(0f, ratio - 0.9f)));
            }
            popAt[Math.min(popAt.length - 1, popped)] = sessionSeconds;
            popped++;
        }
    }

    private void startReading() {
        mode = M_READ;
        modeAt = sessionSeconds;
        resetBox();
        lit = false;
        requestPage();
    }

    private void resetBox() {
        strokes = 0;
        inkTarget = 0;
        inkShown = 0;
        colourTarget = 0;
        colourShown = 0;
        popped = 0;
        doneAt = -1;
        sfxScale = 1f;
        wattsSum = 0;
        wattsN = 0;
    }

    private float panelMetres() {
        double v = Math.max(2.0, profile.typicalSpeed());
        return (float) Math.max(45, Math.min(110, v * 22));
    }

    private static float readSeconds(ComicIssue.Panel p) {
        return Math.max(2.5f, Math.min(14f, p.words() * 0.45f));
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

    private void stepReading(float dt) {
        Baked b = baked[cur];
        if (!lit) {
            if (b != null && b.colour != null && b.pencil != null && b.effort == effortOf[cur]) {
                lit = true;
                litAt = sessionSeconds;
                metresAtLit = sessionMeters;
            } else {
                requestPage();
                return;
            }
        }
        float k = Math.min(1f, dt * 3.2f);
        inkShown += (inkTarget - inkShown) * k;
        colourShown += (colourTarget - colourShown) * k;
        boolean drawn = inkShown > 0.985f && colourShown > 0.985f && popped >= b.els.size()
                && (popped == 0 || sessionSeconds - popAt[Math.min(popAt.length - 1, popped - 1)] > 0.4);
        if (drawn && doneAt < 0) {
            doneAt = sessionSeconds;
        }
        if (doneAt < 0) {
            return;
        }
        ComicIssue.Panel shown = issue.pages.get(page).panels[cur].resolve(effortOf[cur]);
        boolean read = sessionSeconds - doneAt >= readSeconds(shown);
        boolean rowed = sessionMeters - metresAtLit >= panelMetres();
        if (read && rowed) {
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
        bests.putFloat(key(issue.id, "done"), timesRead(issue) + 1);
        bests.putFloat(key(issue.id, "page"), 0);
        bests.putFloat(key(issue.id, "panel"), 0);
        bests.putString(key(issue.id, "vars"), "0000");
        bests.putFloat("comics.issues", bests.get("comics.issues", 0) + 1);
        mode = M_END;
        modeAt = sessionSeconds;
        endStrokes = 0;
    }

    private ComicIssue nextIssue() {
        List<ComicIssue> order = new ArrayList<>(issues);
        Collections.sort(order, (a, b) -> Integer.compare(rank(a), rank(b)));
        for (ComicIssue c : order) {
            if (issue == null || !c.id.equals(issue.id)) {
                if (!"news".equals(c.kind) || timesRead(c) == 0) {
                    return c;
                }
            }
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
                stepReading(dt);
                if (mode == M_READ) {
                    c.save();
                    c.translate(shake.dx, shake.dy);
                    drawPage(c, w, h, 0f);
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

    private void drawPage(Canvas c, int w, int h, float slide) {
        fill.setColor(PAPER);
        c.drawRect(0, 0, w, h - stripH() + gutter() * 0.5f, fill);
        for (int k = 0; k < 4; k++) {
            float x = panelX(k);
            float y = panelY(k);
            if (k < cur) {
                drawFinished(c, baked[k], x, y);
            } else if (k == cur) {
                drawCurrent(c, baked[k], x, y);
            } else {
                drawUnlit(c, k, x, y, k == cur + 1 ? baked[k] : null);
            }
            border(c, x, y);
        }
    }

    private void border(Canvas c, float x, float y) {
        line.setColor(0xFF14121A);
        line.setStrokeWidth(dp(4));
        c.drawRect(x, y, x + panelW(), y + panelH(), line);
    }

    private void drawFinished(Canvas c, Baked b, float x, float y) {
        if (b == null || b.colour == null) {
            drawUnlit(c, -1, x, y, null);
            return;
        }
        bmp.setAlpha(255);
        c.drawBitmap(b.colour, x, y, bmp);
        for (int i = 0; i < b.els.size(); i++) {
            ComicLetters.Element e = b.els.get(i);
            float s = e.kind == ComicLetters.SFX ? sfxDrawScale(i, b) : 1f;
            drawElement(c, b, i, x, y, s);
        }
    }

    private float sfxDrawScale(int i, Baked b) {
        return Math.min(1f, sfxScale / 1.3f);
    }

    private void drawElement(Canvas c, Baked b, int i, float x, float y, float scale) {
        Bitmap eb = b.elBmps.get(i);
        if (eb == null || eb.isRecycled()) {
            return;
        }
        ComicLetters.Element e = b.els.get(i);
        if (scale >= 0.999f) {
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
            // Waiting for the bake (a fraction of a second): a dim box with a soft pulse.
            float pulse = 0.5f + 0.5f * (float) Math.sin(sessionSeconds * 4);
            fill.setColor(ComicInk.mix(UNLIT, 0xFF39435A, pulse * 0.6f));
            c.drawRect(x, y, x + pw, y + ph, fill);
            return;
        }
        double since = sessionSeconds - litAt;
        // Pencil, faded in as the box lights.
        bmp.setAlpha(Math.round(255 * Math.min(1f, (float) since / 0.5f)));
        if (b.pencil != null && colourShown < 0.999f) {
            c.drawBitmap(b.pencil, x, y, bmp);
        }
        bmp.setAlpha(255);
        // Ink wipes left to right.
        if (b.ink != null && inkShown > 0.002f && colourShown < 0.999f) {
            float edge = x + pw * inkShown;
            c.save();
            c.clipRect(x, y, edge, y + ph);
            c.drawBitmap(b.ink, x, y, bmp);
            c.restore();
            if (inkShown < 0.985f) {
                fill.setColor(0xFF14121A);
                c.drawRect(edge - dp(2), y, edge + dp(2), y + ph, fill);
                Fx.glow(c, edge, y + ph * (0.3f + 0.4f * (float) Math.sin(sessionSeconds * 3)), dp(26),
                        0x55FFFFFF);
            }
        }
        // Colour floods in.
        if (colourShown > 0.002f) {
            bmp.setAlpha(Math.round(255 * Math.min(1f, colourShown)));
            c.drawBitmap(b.colour, x, y, bmp);
            bmp.setAlpha(255);
        }
        // Lettering pops, one element per stroke.
        for (int i = 0; i < popped && i < b.els.size(); i++) {
            double t = sessionSeconds - popAt[Math.min(popAt.length - 1, i)];
            float s = popScale((float) t);
            if (b.els.get(i).kind == ComicLetters.SFX) {
                s *= Math.min(1f, sfxScale / 1.3f);
            }
            drawElement(c, b, i, x, y, s);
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

    private void drawUnlit(Canvas c, int k, float x, float y, Baked tease) {
        int pw = panelW();
        int ph = panelH();
        fill.setColor(UNLIT);
        c.drawRect(x, y, x + pw, y + ph, fill);
        if (tease != null && tease.pencil != null) {
            bmp.setAlpha(28);
            c.drawBitmap(tease.pencil, x, y, bmp);
            bmp.setAlpha(255);
        }
        if (k >= 0) {
            bold(c, String.valueOf(k + 1), x + pw / 2f, y + ph / 2f + dp(16), 40, 0xFF39435A, Paint.Align.CENTER);
        }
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
            float rowed = (float) (sessionMeters - metresAtLit);
            progress = Math.min(1f, rowed / panelMetres());
            int left2 = Math.max(0, Math.round(panelMetres() - rowed));
            msg = cur < 3 ? "NEXT BOX IN " + left2 + " m" : page + 1 < issue.pages.size()
                    ? "PAGE TURNS IN " + left2 + " m" : "THE END IN " + left2 + " m";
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

    private void drawTurn(Canvas c, int w, int h) {
        float t = (float) ((sessionSeconds - modeAt) / TURN_SECONDS);
        if (t >= 1f) {
            recycleOldPage();
            mode = M_READ;
            modeAt = sessionSeconds;
            drawPage(c, w, h, 0);
            drawStrip(c, w, h);
            return;
        }
        drawPage(c, w, h, 0);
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
                drawFinished(c, oldPage[k], panelX(k), panelY(k));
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
        bold(c, s, w / 2f, h * 0.42f, 26, 0xFFFFE14D, Paint.Align.CENTER);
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
        if (!issue.blurb.isEmpty() && bigCover != null) {
            float side = (w - bigCover.getWidth()) / 2f;
            if (side > dp(220)) {
                wrapText(c, issue.blurb, dp(24), h * 0.3f, side - dp(48), 18, TEXT);
                if ("news".equals(issue.kind) && !issue.sources.isEmpty()) {
                    label(c, issue.sources.size() + " SOURCES, LISTED AT THE END", dp(24), h * 0.75f, 13, DIM,
                            Paint.Align.LEFT);
                }
            }
        }
    }

    private void wrapText(Canvas c, String s, float x, float y, float maxW, float size, int colour) {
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
    }

    private void drawEnd(Canvas c, int w, int h) {
        boolean news = "news".equals(issue.kind);
        // The cover stays baked through the read: show it again beside the stats, so the end
        // card is the issue closing rather than an empty screen.
        float cx = w / 2f;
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
            cx = (x + cw + w) / 2f;
        }
        bold(c, news ? "THAT'S THE WIRE" : "THE END", cx, h * 0.2f, 44, 0xFFFFE14D, Paint.Align.CENTER);
        bold(c, issue.title.toUpperCase(Locale.US), cx, h * 0.29f, 20, TEXT, Paint.Align.CENTER);
        double metres = sessionMeters - issueStartMeters;
        double secs = activeSeconds - issueStartActive;
        String stats = issuePanelsRead + " BOXES   " + Math.round(metres) + " m   " + clock(secs) + " ROWING";
        bold(c, stats, cx, h * 0.4f, 20, ACCENT, Paint.Align.CENTER);
        float y = h * 0.5f;
        if (news && !issue.sources.isEmpty()) {
            label(c, "SOURCES", cx, y, 13, DIM, Paint.Align.CENTER);
            y += dp(26);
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
        ComicIssue next = nextIssue();
        String hint = next != null ? "ROW 5 STROKES FOR " + next.title.toUpperCase(Locale.US) + "   -   TAP FOR THE SHELF"
                : "TAP FOR THE SHELF";
        bold(c, hint, cx, h - dp(30), 16, TEXT, Paint.Align.CENTER);
    }

    private final RectF endRect = new RectF();

    private void drawShelf(Canvas c, int w, int h) {
        coverRects.clear();
        chipRects.clear();
        bold(c, "COMIC SHELF", gutter() * 2, dp(44), 26, TEXT, Paint.Align.LEFT);
        if (shelf.isEmpty()) {
            centred(c, "NO ISSUES YET - THEY ARRIVE FROM THE LAPTOP", w / 2f, h / 2f, 18, DIM);
            return;
        }
        int n = shelf.size();
        int cols = n <= 5 ? n : (n + 1) / 2;
        int rows = n <= 5 ? 1 : 2;
        float top = dp(64);
        float bottom = h - dp(70);
        float labelH = dp(48);
        float gap = dp(22);
        float cellH = (bottom - top) / rows - labelH;
        float cw = Math.min((w - gap * (cols + 1)) / cols, cellH * 5f / 7f);
        float ch = cw * 7f / 5f;
        float totalW = cols * cw + (cols - 1) * gap;
        float x0 = (w - totalW) / 2f;
        requestCovers(Math.round(cw), Math.round(ch));
        ComicIssue sel = shelf.get(Math.min(selected, n - 1));
        for (int k = 0; k < n; k++) {
            ComicIssue is = shelf.get(k);
            float x = x0 + (k % cols) * (cw + gap);
            float y = top + (k / cols) * (ch + labelH);
            RectF rect = new RectF(x, y, x + cw, y + ch);
            coverRects.add(rect);
            if (is == sel) {
                float pulse = 0.5f + 0.5f * (float) Math.sin(sessionSeconds * 3);
                Fx.glow(c, x + cw / 2, y + ch / 2, cw * 0.85f, ComicInk.withAlpha(ACCENT, 60 + Math.round(50 * pulse)));
            }
            Bitmap cov = covers.get(is.id);
            if (cov != null && !cov.isRecycled()) {
                c.drawBitmap(cov, x, y, bmp);
            } else {
                fill.setColor(UNLIT);
                c.drawRect(rect, fill);
                bold(c, is.title.toUpperCase(Locale.US), x + cw / 2, y + ch / 2, 14, DIM, Paint.Align.CENTER);
            }
            if (is == sel) {
                line.setColor(ACCENT);
                line.setStrokeWidth(dp(4));
                c.drawRect(x - dp(4), y - dp(4), x + cw + dp(4), y + ch + dp(4), line);
            }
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
            bold(c, status, x, y + ch + dp(22), 13, col, Paint.Align.LEFT);
            label(c, kind, x + cw, y + ch + dp(22), 11, DIM, Paint.Align.RIGHT);
        }
        // Row to open the highlighted one: hands stay on the handle.
        String open = "ROW 3 STROKES TO OPEN " + sel.title.toUpperCase(Locale.US) + "  -  OR TAP ANY COVER";
        bold(c, open, w - gutter() * 2, dp(44), 15, ACCENT, Paint.Align.RIGHT);
        for (int k = 0; k < 3; k++) {
            fill.setColor(k < shelfStrokes ? ACCENT : 0xFF39435A);
            c.drawCircle(w - gutter() * 2 - dp(10) - k * dp(18), dp(60), dp(5), fill);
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
            RectF chip = new RectF(cx, cy - dp(18), cx + tw, cy + dp(16));
            chipRects.add(chip);
            fill.setColor(asked ? 0xFF24524B : 0xFF2A3242);
            c.drawRoundRect(chip, dp(17), dp(17), fill);
            bold(c, s, cx + tw / 2, cy + dp(5), 13, asked ? ACCENT : TEXT, Paint.Align.CENTER);
            cx += tw + dp(12);
        }
        if (sessionSeconds - noteAt < 4) {
            bold(c, note, w - gutter() * 2, cy + dp(5), 13, ACCENT, Paint.Align.RIGHT);
        }
    }
}

package com.codex.waterrowerdiagnostic;

import android.content.ComponentCallbacks2;
import android.content.Context;
import android.content.res.AssetManager;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.Choreographer;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;

/**
 * The picture at the top of a home card: a little looping animation of the game itself - "capturing
 * what it will look like", in the rower's words.
 *
 * <p>Each loop is a flipbook: {@code assets/flipbooks/<id>.jpg} is a sprite sheet of ~16 frames cut
 * from the popup's preview clip by {@code tools/make-flipbooks.sh}, with a one-line sidecar
 * {@code <id>.txt} saying how to read it. One bitmap blit a card per frame, nothing else - no video
 * decoder, no TextureView, no layer - because the tablet's GPU is the bottleneck and there are ~21 of
 * these on one screen. GAUGES' sheet is not cut from a preview clip but composed from the gauges
 * screen as a 2x2 grid of its instruments ({@code tools/make-gauges-flipbook.sh}). A card with no
 * sheet (a game not recorded yet), or one that fails to decode, shows its drawn {@link GameIconView}
 * on a tinted panel instead. SHUFFLE plays a montage of
 * the games it deals from ({@link #playMontage}).
 *
 * <p><b>Sheets</b> are decoded once, off the UI thread, as RGB_565, and kept in a static cache so a
 * rebuilt home reuses them. 240 x 150 x 16 frames is 1.15 MB a sheet, ~23 MB for 21 cards, plus the
 * same again as GPU textures once drawn. They are dropped if Android reports memory running critical,
 * or the app is backgrounded and on the kill list, while no card is on screen; a card that finds its
 * sheet gone asks for it again.
 *
 * <p><b>One clock for every card.</b> A single {@link Choreographer} callback wakes just after each
 * frame boundary (8 fps by default) and invalidates only the cards whose frame changed; every card
 * turns over on the same boundary, so the home redraws once per flipbook frame, not once per card.
 * It stops itself when no card is attached, laid out, visible and unpaused, and the game popup
 * pauses it ({@link #pauseUnder}). Drawing allocates nothing.
 *
 * <p><b>Rounded corners without clipping.</b> The picture is a plain rectangle blit; the corners are
 * then covered by a thick stroke in the card's own colour whose inner edge is the rounded outline,
 * and a thin border in the game's colour goes on top - two analytic round-rect strokes, no clipPath,
 * no layer, no shader.
 */
final class GameFlipbookView extends FrameLayout {

    /** Where make-flipbooks.sh writes: {@code <id>.jpg} and its {@code <id>.txt}. */
    private static final String DIR = "flipbooks";
    /**
     * The tallest box the picture fills, as width over height. A taller one would crop the game to a
     * sliver, so the view stops growing there and the card centres it.
     */
    static final float MIN_ASPECT = 1.45f;

    /* ---------- the sheets: decoded once, off the UI thread, shared by every card ---------- */

    /** One decoded sheet and how to read it. */
    private static final class Sheet {
        final Bitmap bitmap;
        final int frames;
        final int cols;
        final int w;
        final int h;
        final long frameMs;
        /** Tells sheets apart without a card holding on to one (and its pixels) after a release. */
        final int serial = ++serials;

        Sheet(Bitmap bitmap, int frames, int cols, int w, int h, long frameMs) {
            this.bitmap = bitmap;
            this.frames = frames;
            this.cols = cols;
            this.w = w;
            this.h = h;
            this.frameMs = frameMs;
        }
    }

    private static int serials;
    /** Ids with both a sheet and a sidecar in the APK; listed once. UI thread only, as is all state. */
    private static java.util.HashSet<String> available;
    private static final java.util.HashMap<String, Sheet> SHEETS = new java.util.HashMap<>();
    private static final java.util.HashSet<String> LOADING = new java.util.HashSet<>();
    private static final java.util.HashSet<String> FAILED = new java.util.HashSet<>();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static java.util.concurrent.ExecutorService loader;
    /** Bumped when the cache is dropped, so a decode that finishes afterwards is not kept by mistake. */
    private static int generation;
    private static boolean trimHooked;

    private static java.util.HashSet<String> available(Context context) {
        if (available == null) {
            available = new java.util.HashSet<>();
            try {
                String[] names = context.getAssets().list(DIR);
                java.util.HashSet<String> all = new java.util.HashSet<>();
                if (names != null) {
                    java.util.Collections.addAll(all, names);
                }
                for (String name : all) {
                    if (name.endsWith(".jpg")) {
                        String id = name.substring(0, name.length() - 4);
                        if (all.contains(id + ".txt")) {
                            available.add(id);
                        }
                    }
                }
            } catch (Exception ignored) {
                // No flipbooks folder: every card draws its icon.
            }
        }
        return available;
    }

    private static java.util.concurrent.ExecutorService loader() {
        if (loader == null) {
            loader = java.util.concurrent.Executors.newSingleThreadExecutor(r -> {
                Thread t = new Thread(() -> {
                    android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND);
                    r.run();
                }, "wake-flipbooks");
                t.setDaemon(true);
                return t;
            });
        }
        return loader;
    }

    /** Starts decoding {@code id} unless it is cached, on its way, or known to be broken. */
    private static void request(Context context, final String id) {
        if (SHEETS.containsKey(id) || LOADING.contains(id) || FAILED.contains(id)) {
            return;
        }
        hookTrim(context);
        LOADING.add(id);
        final AssetManager assets = context.getApplicationContext().getAssets();
        final int gen = generation;
        loader().execute(() -> {
            final Sheet sheet = decode(assets, id);
            MAIN.post(() -> arrived(id, sheet, gen));
        });
    }

    private static Sheet decode(AssetManager assets, String id) {
        try {
            int frames = 0;
            int cols = 0;
            int w = 0;
            int h = 0;
            int fps = 8;
            try (InputStream in = assets.open(DIR + "/" + id + ".txt");
                 BufferedReader reader = new BufferedReader(new InputStreamReader(in, "UTF-8"))) {
                String line = reader.readLine();
                for (String kv : line == null ? new String[0] : line.trim().split("\\s+")) {
                    int eq = kv.indexOf('=');
                    if (eq <= 0) {
                        continue;
                    }
                    int v = Integer.parseInt(kv.substring(eq + 1));
                    switch (kv.substring(0, eq)) {
                        case "frames": frames = v; break;
                        case "cols": cols = v; break;
                        case "w": w = v; break;
                        case "h": h = v; break;
                        case "fps": fps = v; break;
                        default: break;
                    }
                }
            }
            if (frames <= 0 || cols <= 0 || w <= 0 || h <= 0 || fps <= 0) {
                return null;
            }
            BitmapFactory.Options options = new BitmapFactory.Options();
            options.inPreferredConfig = Bitmap.Config.RGB_565;
            Bitmap bitmap;
            try (InputStream in = assets.open(DIR + "/" + id + ".jpg")) {
                bitmap = BitmapFactory.decodeStream(in, null, options);
            }
            int rows = (frames + cols - 1) / cols;
            if (bitmap == null || bitmap.getWidth() < cols * w || bitmap.getHeight() < rows * h) {
                return null;
            }
            return new Sheet(bitmap, frames, cols, w, h, Math.max(40, Math.round(1000f / fps)));
        } catch (Exception | OutOfMemoryError e) {
            return null;
        }
    }

    private static void arrived(String id, Sheet sheet, int gen) {
        LOADING.remove(id);
        if (sheet == null) {
            FAILED.add(id);
            for (int i = 0; i < LIVE.size(); i++) {
                GameFlipbookView v = LIVE.get(i);
                if (v.id.equals(id)) {
                    v.icon.setVisibility(VISIBLE);
                    v.invalidate();
                }
            }
            return;
        }
        if (gen != generation && !anyShowing()) {
            return;   // dropped while this was decoding, and nobody is looking
        }
        SHEETS.put(id, sheet);
        // Upload to the GPU now, on the render thread, rather than in the first frame that draws it.
        sheet.bitmap.prepareToDraw();
        if (sheet.frameMs < periodMs) {
            periodMs = sheet.frameMs;
        }
        for (int i = 0; i < LIVE.size(); i++) {
            GameFlipbookView v = LIVE.get(i);
            if (v.id.equals(id) || v.montage != null) {
                v.invalidate();
            }
        }
        kick();
    }

    /**
     * Let the sheets go under real memory pressure while no card is on screen. Not on
     * {@code UI_HIDDEN}: stepping out to Ergatta and back would then re-decode the whole grid.
     */
    private static void hookTrim(Context context) {
        if (trimHooked) {
            return;
        }
        trimHooked = true;
        context.getApplicationContext().registerComponentCallbacks(new ComponentCallbacks2() {
            @Override
            public void onTrimMemory(int level) {
                if ((level >= TRIM_MEMORY_BACKGROUND || level == TRIM_MEMORY_RUNNING_CRITICAL)
                        && !anyShowing()) {
                    release();
                }
            }

            @Override
            public void onLowMemory() {
                if (!anyShowing()) {
                    release();
                }
            }

            @Override
            public void onConfigurationChanged(Configuration newConfig) {
                // nothing to do
            }
        });
    }

    private static void release() {
        if (!SHEETS.isEmpty()) {
            SHEETS.clear();
            generation++;
        }
    }

    /** Bytes of decoded sheet held right now (each is drawn as a GPU texture of about the same). */
    static long bytesHeld() {
        long total = 0;
        for (Sheet s : SHEETS.values()) {
            total += s.bitmap.getByteCount();
        }
        return total;
    }

    /* ---------- the shared clock ---------- */

    private static final java.util.ArrayList<GameFlipbookView> LIVE = new java.util.ArrayList<>();
    private static boolean looping;
    /** True while the game popup covers the grid: every card holds its frame. */
    private static boolean paused;
    /** The shortest frame time of any sheet loaded; 8 fps until one says otherwise. */
    private static long periodMs = 125;

    private static final Choreographer.FrameCallback TICK = new Choreographer.FrameCallback() {
        @Override
        public void doFrame(long frameTimeNanos) {
            looping = false;
            long now = SystemClock.uptimeMillis();
            boolean any = false;
            for (int i = 0; i < LIVE.size(); i++) {
                GameFlipbookView v = LIVE.get(i);
                Sheet s = v.sheet(now);
                if (s != null && v.animating()) {
                    any = true;
                    if (s.serial != v.shownSerial || v.frameAt(s, now) != v.shownFrame) {
                        v.invalidate();
                    }
                }
            }
            if (any) {
                looping = true;
                // Just after the next frame boundary, so every card turns over on the same redraw.
                Choreographer.getInstance().postFrameCallbackDelayed(this, periodMs - now % periodMs + 2);
            }
        }
    };

    private static void kick() {
        if (!looping && !LIVE.isEmpty()) {
            looping = true;
            Choreographer.getInstance().postFrameCallback(TICK);
        }
    }

    private static boolean anyShowing() {
        for (int i = 0; i < LIVE.size(); i++) {
            GameFlipbookView v = LIVE.get(i);
            if (v.attached && v.getWindowVisibility() == VISIBLE && v.isShown()) {
                return true;
            }
        }
        return false;
    }

    /**
     * Holds every card on its current frame while {@code cover} - the game popup - is attached, and
     * starts them again when it goes. Safe with null or a cover that never attached.
     */
    static void pauseUnder(View cover) {
        if (cover == null || !cover.isAttachedToWindow()) {
            return;
        }
        paused = true;
        cover.addOnAttachStateChangeListener(new OnAttachStateChangeListener() {
            @Override
            public void onViewAttachedToWindow(View v) {
                // nothing to do
            }

            @Override
            public void onViewDetachedFromWindow(View v) {
                v.removeOnAttachStateChangeListener(this);
                paused = false;
                kick();
            }
        });
    }

    /* ---------- one card ---------- */

    private final String id;
    private final boolean hasSheet;
    private final GameIconView icon;
    private final Paint image = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Paint panel = new Paint();
    private final Paint mask = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint border = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Rect src = new Rect();
    private final RectF dst = new RectF();
    private final RectF maskRect = new RectF();
    private final RectF borderRect = new RectF();
    private final float radius;
    private boolean attached;
    private long phaseMs;
    private int shownFrame = -1;
    private int shownSerial;
    /** SHUFFLE's montage: other games' sheet ids in a fixed shuffled order, or null. */
    private String[] montage;
    /** Two loops of each game before the montage deals the next. */
    private static final long MONTAGE_MS = 4000;

    /**
     * @param id    the preview id ({@link GameInfo#previewId}), which names the sheet
     * @param kind  the icon to fall back on
     * @param color the game's colour: the border, and the tint of the fallback panel
     * @param back  the card's background colour, which the rounded corners are painted in
     */
    GameFlipbookView(Context context, String id, GameIconView.Kind kind, int color, int back) {
        super(context);
        setWillNotDraw(false);
        this.id = id;
        float d = getResources().getDisplayMetrics().density;
        radius = 7f * d;
        float borderWidth = 2f * d;
        // Must reach from the rounded outline to the box's corner: radius x (sqrt 2 - 1), plus AA.
        float maskWidth = radius * 0.5f + 2f * d;
        panel.setColor(mix(color, 0xFF0A0E14, 0.16f));
        mask.setStyle(Paint.Style.STROKE);
        mask.setStrokeWidth(maskWidth);
        mask.setColor(back);
        border.setStyle(Paint.Style.STROKE);
        border.setStrokeWidth(borderWidth);
        border.setColor((color & 0x00FFFFFF) | 0xA0000000);

        hasSheet = available(context).contains(id);
        icon = new GameIconView(context, kind, color);
        // Always present, so the home can idle it with the others; hidden behind a sheet.
        icon.setVisibility(hasSheet ? GONE : VISIBLE);
        addView(icon, new LayoutParams(0, 0, Gravity.CENTER));
        if (hasSheet) {
            request(context, id);   // start decoding while the home is still being built
        }
    }

    /** The fallback icon, for the home's list of icons to idle and phase. Hidden behind a sheet. */
    GameIconView icon() {
        return icon;
    }

    /** Seconds ahead on the shared clock, so neighbouring cards do not loop in step. */
    void setPhase(float seconds) {
        phaseMs = Math.round(seconds * 1000f);
        icon.setPhase(seconds);
        invalidate();
    }

    /**
     * Turns this card into a montage of other games' loops - SHUFFLE's "random games back to back" -
     * two loops of each in a fixed shuffled order, on the same clock and cache as every other card.
     * A title is matched to a sheet by its preview id, else by any one of its words, so the deck's
     * "RIVER EXPLORER" plays the RIVER card's loop. Keeps the icon unless two or more match.
     */
    void playMontage(String[] titles) {
        java.util.HashSet<String> have = available(getContext());
        java.util.ArrayList<String> ids = new java.util.ArrayList<>();
        for (String title : titles) {
            String found = have.contains(GameInfo.previewId(title)) ? GameInfo.previewId(title) : null;
            if (found == null) {
                for (String word : title.toLowerCase(java.util.Locale.US).split(" ")) {
                    if (have.contains(word)) {
                        found = word;
                        break;
                    }
                }
            }
            if (found != null && !ids.contains(found)) {
                ids.add(found);
            }
        }
        if (ids.size() < 2) {
            return;
        }
        java.util.Collections.shuffle(ids, new java.util.Random(29));
        montage = ids.toArray(new String[0]);
        icon.setVisibility(GONE);
        requestOwn();
        invalidate();
        kick();
    }

    private void requestOwn() {
        if (montage != null) {
            for (String m : montage) {
                request(getContext(), m);
            }
        } else if (hasSheet) {
            request(getContext(), id);
        }
    }

    private Sheet sheet(long now) {
        if (montage != null) {
            long k = (now + phaseMs) / MONTAGE_MS;
            for (int i = 0; i < montage.length; i++) {
                Sheet s = SHEETS.get(montage[(int) ((k + i) % montage.length)]);
                if (s != null) {
                    return s;   // the next one dealt that has finished decoding
                }
            }
            return null;
        }
        return hasSheet ? SHEETS.get(id) : null;
    }

    /** Whole frames of phase, so every card still turns over on the same boundary. */
    private int frameAt(Sheet s, long now) {
        long phaseFrames = Math.round(phaseMs / (double) s.frameMs);
        return (int) ((now / s.frameMs + phaseFrames) % s.frames);
    }

    private boolean animating() {
        return attached && !paused && getWidth() > 0 && getWindowVisibility() == VISIBLE && isShown();
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        attached = true;
        if (!LIVE.contains(this)) {
            LIVE.add(this);
        }
        requestOwn();
        kick();
    }

    @Override
    protected void onDetachedFromWindow() {
        attached = false;
        LIVE.remove(this);
        super.onDetachedFromWindow();
    }

    @Override
    protected void onWindowVisibilityChanged(int visibility) {
        super.onWindowVisibilityChanged(visibility);
        if (visibility == VISIBLE && attached) {
            requestOwn();
            kick();
        }
    }

    @Override
    protected void onVisibilityChanged(View changedView, int visibility) {
        super.onVisibilityChanged(changedView, visibility);
        if (visibility == VISIBLE && attached) {
            kick();
        }
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int w = MeasureSpec.getSize(widthMeasureSpec);
        int h = MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.UNSPECIFIED
                ? Math.round(w / 1.6f) : MeasureSpec.getSize(heightMeasureSpec);
        if (w > 0 && h > w / MIN_ASPECT) {
            h = Math.round(w / MIN_ASPECT);
        }
        setMeasuredDimension(w, h);
        int s = Math.round(Math.min(w, h) * 0.74f);
        icon.measure(MeasureSpec.makeMeasureSpec(s, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(s, MeasureSpec.EXACTLY));
    }

    @Override
    protected void onLayout(boolean changed, int left, int top, int right, int bottom) {
        int s = icon.getMeasuredWidth();
        int x = (right - left - s) / 2;
        int y = (bottom - top - s) / 2;
        icon.layout(x, y, x + s, y + s);
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        dst.set(0, 0, w, h);
        float m = mask.getStrokeWidth() / 2f;
        maskRect.set(-m, -m, w + m, h + m);
        float b = border.getStrokeWidth() / 2f;
        borderRect.set(b, b, w - b, h - b);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        long now = SystemClock.uptimeMillis();
        Sheet s = sheet(now);
        shownSerial = s == null ? 0 : s.serial;
        if (s != null && getWidth() > 0 && getHeight() > 0) {
            int f = frameAt(s, now);
            shownFrame = f;
            // Centre-crop the frame to this box, a pixel in from the tile's edge so filtering never
            // pulls in the neighbouring frame.
            float boxAspect = getWidth() / (float) getHeight();
            float sw = s.w;
            float sh = s.h;
            if (boxAspect > sw / sh) {
                sh = sw / boxAspect;
            } else {
                sw = sh * boxAspect;
            }
            int x0 = (f % s.cols) * s.w + Math.round((s.w - sw) / 2f);
            int y0 = (f / s.cols) * s.h + Math.round((s.h - sh) / 2f);
            src.set(x0 + 1, y0 + 1, x0 + Math.round(sw) - 1, y0 + Math.round(sh) - 1);
            canvas.drawBitmap(s.bitmap, src, dst, image);
        } else {
            shownFrame = -1;
            canvas.drawRect(dst, panel);
            if (attached) {
                requestOwn();   // dropped under memory pressure: fetch it back (once - LOADING guards)
            }
        }
        float m = mask.getStrokeWidth() / 2f;
        canvas.drawRoundRect(maskRect, radius + m, radius + m, mask);
        float b = border.getStrokeWidth() / 2f;
        canvas.drawRoundRect(borderRect, radius - b, radius - b, border);
    }

    private static int mix(int a, int b, float share) {
        int ar = (a >> 16) & 0xFF, ag = (a >> 8) & 0xFF, ab = a & 0xFF;
        int br = (b >> 16) & 0xFF, bg = (b >> 8) & 0xFF, bb = b & 0xFF;
        return 0xFF000000
                | (Math.round(br + (ar - br) * share) << 16)
                | (Math.round(bg + (ag - bg) * share) << 8)
                | Math.round(bb + (ab - bb) * share);
    }
}

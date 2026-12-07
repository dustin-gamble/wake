package com.codex.waterrowerdiagnostic;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BlurMaskFilter;
import android.graphics.Canvas;
import android.graphics.LightingColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.view.Choreographer;
import android.view.Gravity;
import android.view.MotionEvent;
import android.widget.FrameLayout;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

/**
 * The attract screen: what the home turns into after ten idle minutes, to get someone rowing.
 * It cycles {@link AttractScript}'s scenes - big words that slam in one at a time, a game's
 * preview clip with its tagline and the rower's record, the household's week - with a wave that
 * sweeps across between them. Any touch, or a stroke, ends it; a tap on a playing clip opens that
 * game's popup.
 *
 * <p>Built for the GPU-bound tablet: the backdrops are baked to half-resolution bitmaps once, every
 * big word is a bitmap baked when its scene starts (large text drawn live becomes paths), moving
 * things are lines, rects, circles and the shared glow sprite, there are no layers or blurs at
 * draw time, and it redraws at ~30 fps - it runs while nobody is rowing, often for hours.
 */
final class AttractMode extends FrameLayout implements Choreographer.FrameCallback {

    interface Host {
        /** The attract screen has finished (faded out); remove it. */
        void attractDone(String reason);

        /** The rower tapped the clip of {@code title}: open its popup. */
        void attractPlay(String title);

        /** A preview box playing the game's clip, as the popup uses. */
        GamePreviewView preview(String title);
    }

    private static final float CURTAIN = 0.45f;          // seconds to cover, and again to reveal
    private static final long FRAME_NS = 30_000_000L;    // ~30 fps
    private static final Typeface HEAVY = Typeface.create("sans-serif-black", Typeface.ITALIC);
    private static final Typeface MEDIUM = Typeface.create("sans-serif-medium", Typeface.NORMAL);
    private static final Typeface BOLD = Typeface.create("sans-serif", Typeface.BOLD);
    private static final int INK = 0xFF081226;

    private final AttractScript script;
    private final Host host;
    private final Fx.Particles particles = new Fx.Particles();
    private final Fx.Shake shake = new Fx.Shake();
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bmp = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Paint flash = new Paint(Paint.FILTER_BITMAP_FLAG);
    {
        flash.setColorFilter(new LightingColorFilter(0xFFFFFFFF, 0x00B0B0B0));
    }
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();
    private final Path path = new Path();
    private final float[] lines = new float[4 * 64];
    private final SimpleDateFormat clockFormat = new SimpleDateFormat("h:mm", Locale.US);
    private final SimpleDateFormat ampmFormat = new SimpleDateFormat("a", Locale.US);

    private int w;
    private int h;
    private float u;               // one design pixel (1080-high screen) in real pixels

    // Backdrops, baked once per size.
    private Bitmap dawn;
    private Bitmap night;
    private Bitmap rays;
    private Bitmap curtainEdge;
    private float horizonDawn;
    private float horizonNight;
    private Shader burstShader;
    private int burstShaderTint;
    private Shader curtainShader;

    // The scene on screen.
    private AttractScript.Scene scene;
    private float sceneT;
    private float clock;
    private float curtainT = 0f;   // the entrance is a curtain covering the home
    private boolean swapped;
    private final List<WordSprite> words = new ArrayList<>();
    private Bitmap subBitmap;
    private float subX;
    private float subY;
    private float wordsBottom;
    private float lastLanding;
    private GamePreviewView preview;
    private final RectF videoBox = new RectF();
    private float videoScale = 1f;
    private float videoRotation;
    private Bitmap demoTitle;
    private final List<FamilyTile> tiles = new ArrayList<>();

    // Leaving.
    private String exitReason;
    private float exitT = -1f;
    private Bitmap letsGo;
    private float letsGoT = -1f;

    private long lastStepNs;
    private boolean running;
    private String clockText = "";
    private String ampmText = "";
    private long clockSecond = -1;
    private final float[] confettiX = new float[48];
    private final float[] confettiY = new float[48];
    private final float[] confettiV = new float[48];
    private final float[] confettiA = new float[48];
    private final int[] confettiC = new int[48];

    private static final class WordSprite {
        Bitmap bitmap;
        Bitmap glow;
        float x;            // where the bitmap's top-left sits at rest
        float y;
        float cx;           // the word's centre, for scaling about
        float cy;
        float inkW;
        float start;        // scene time it slams in
        boolean landed;
        int tilt;
    }

    private static final class FamilyTile {
        AttractScript.Rower rower;
        boolean leader;
    }

    AttractMode(Context context, AttractScript script, Host host) {
        super(context);
        this.script = script;
        this.host = host;
        setWillNotDraw(false);
        setClickable(true);
        TimeZone la = TimeZone.getTimeZone("America/Los_Angeles");
        clockFormat.setTimeZone(la);
        ampmFormat.setTimeZone(la);
        java.util.Random rnd = new java.util.Random(7);
        for (int i = 0; i < confettiX.length; i++) {
            confettiX[i] = rnd.nextFloat();
            confettiY[i] = rnd.nextFloat();
            confettiV[i] = 0.06f + rnd.nextFloat() * 0.08f;
            confettiA[i] = rnd.nextFloat() * 6.28f;
            confettiC[i] = AttractScript.TINTS[i % AttractScript.TINTS.length];
        }
    }

    /* ---------- lifecycle ---------- */

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        running = true;
        lastStepNs = 0L;
        Choreographer.getInstance().postFrameCallback(this);
    }

    @Override
    protected void onDetachedFromWindow() {
        running = false;
        Choreographer.getInstance().removeFrameCallback(this);
        dropPreview();
        recycleScene();
        recycle(dawn);
        recycle(night);
        recycle(rays);
        recycle(curtainEdge);
        recycle(letsGo);
        dawn = night = rays = curtainEdge = letsGo = null;
        super.onDetachedFromWindow();
    }

    @Override
    protected void onSizeChanged(int nw, int nh, int ow, int oh) {
        super.onSizeChanged(nw, nh, ow, oh);
        if (nw <= 0 || nh <= 0 || (nw == w && nh == h)) {
            return;
        }
        w = nw;
        h = nh;
        u = h / 1080f;
        recycle(dawn);
        recycle(night);
        recycle(rays);
        recycle(curtainEdge);
        dawn = bakeDawn();
        night = bakeNight();
        rays = bakeRays();
        curtainEdge = bakeCurtainEdge();
        curtainShader = new LinearGradient(0, 0, 0, h,
                new int[]{0xFF39D5E6, 0xFF1479B8, 0xFF0A2E66}, null, Shader.TileMode.CLAMP);
        burstShader = null;
        if (scene != null) {
            dropPreview();
            prepare(scene);
        }
    }

    @Override
    public void doFrame(long frameTimeNanos) {
        if (!running) {
            return;
        }
        if (lastStepNs == 0L) {
            lastStepNs = frameTimeNanos;
        }
        long gap = frameTimeNanos - lastStepNs;
        if (gap >= FRAME_NS) {
            lastStepNs = frameTimeNanos;
            step(Math.min(0.1f, gap / 1e9f));
            invalidate();
        }
        Choreographer.getInstance().postFrameCallback(this);
    }

    /* ---------- leaving ---------- */

    /** Someone took a stroke: a LET'S GO! and then the home. */
    void wakeByStroke() {
        if (exitReason != null || w == 0) {
            if (exitReason == null) {
                finish("stroke");
            }
            return;
        }
        exitReason = "stroke";
        letsGo = bakeWord("LET'S GO!", 270 * u, true, 0xFFFFF7B0, 0xFFFF9A2E);
        letsGoT = 0f;
        for (int i = 0; i < 70; i++) {
            double a = Math.random() * Math.PI * 2;
            float s = (500 + (float) Math.random() * 900) * u;
            particles.spawn(w / 2f, h * 0.46f, (float) Math.cos(a) * s, (float) Math.sin(a) * s - 300 * u,
                    1.1f + (float) Math.random() * 0.5f, (5 + (float) Math.random() * 7) * u,
                    AttractScript.TINTS[i % AttractScript.TINTS.length], true);
        }
        shake.kick(18 * u);
    }

    private void finish(String reason) {
        if (exitT >= 0f) {
            return;
        }
        if (exitReason == null) {
            exitReason = reason;
        }
        exitT = 0f;
    }

    @Override
    public boolean onInterceptTouchEvent(MotionEvent ev) {
        return true;   // the clip never gets a touch; this view decides
    }

    @Override
    public boolean onTouchEvent(MotionEvent ev) {
        if (ev.getActionMasked() != MotionEvent.ACTION_DOWN || exitReason != null) {
            return true;
        }
        if (scene != null && scene.kind == AttractScript.Kind.DEMO && preview != null
                && curtainT < 0f && videoBox.contains(ev.getX(), ev.getY())) {
            exitReason = "play";
            host.attractPlay(scene.game.title);
            return true;
        }
        finish("touch");
        return true;
    }

    /* ---------- time ---------- */

    private void step(float dt) {
        if (w == 0) {
            return;
        }
        clock += dt;
        sceneT += dt;
        shake.step(dt);
        particles.step(dt, 1500 * u);

        if (curtainT < 0f && scene != null && exitReason == null && sceneT >= scene.seconds - CURTAIN) {
            curtainT = 0f;
            swapped = false;
        }
        if (curtainT >= 0f) {
            curtainT += dt;
            if (!swapped && curtainT >= CURTAIN) {
                swapped = true;
                dropPreview();
                scene = script.next();
                sceneT = 0f;
                prepare(scene);
            }
            if (curtainT >= CURTAIN * 2f) {
                curtainT = -1f;
            }
            if (curtainT >= 0f && Math.random() < 0.6) {
                // Spray off the crest.
                float cx = curtainX();
                float y = (float) Math.random() * h;
                particles.spawn(cx, y, (300 + (float) Math.random() * 500) * u,
                        -(float) Math.random() * 300 * u, 0.6f, (4 + (float) Math.random() * 5) * u,
                        0xE0E6FAFF, true);
            }
        }

        if (scene != null) {
            if (scene.kind == AttractScript.Kind.WORDS || scene.kind == AttractScript.Kind.FAMILY) {
                stepWords();
            }
            if (scene.kind == AttractScript.Kind.DEMO) {
                stepDemo();
            }
        }

        if (letsGoT >= 0f) {
            letsGoT += dt;
            if (letsGoT >= 1.05f) {
                finish("stroke");
            }
        }
        if (exitT >= 0f) {
            exitT += dt;
            float a = 1f - Math.min(1f, exitT / 0.32f);
            setAlpha(a);
            if (exitT >= 0.32f) {
                exitT = 99f;
                running = false;
                host.attractDone(exitReason == null ? "touch" : exitReason);
            }
        }
    }

    /** Where the curtain's leading (covering) or trailing (revealing) edge is. */
    private float curtainX() {
        float edge = curtainEdge == null ? 200 * u : curtainEdge.getWidth();
        if (curtainT < CURTAIN) {
            float k = ease(curtainT / CURTAIN);
            return -edge + (w + edge * 2) * k;
        }
        float k = ease((curtainT - CURTAIN) / CURTAIN);
        return -edge + (w + edge * 2) * k;
    }

    private void stepWords() {
        for (WordSprite s : words) {
            if (!s.landed && sceneT >= s.start + 0.2f) {
                s.landed = true;
                lastLanding = sceneT;
                shake.kick(9 * u);
                for (int k = 0; k < 14; k++) {
                    float px = s.cx + ((float) Math.random() - 0.5f) * s.inkW;
                    particles.spawn(px, s.cy + 40 * u, ((float) Math.random() - 0.5f) * 700 * u,
                            -(250 + (float) Math.random() * 520) * u, 0.75f,
                            (4 + (float) Math.random() * 6) * u,
                            Math.random() < 0.5 ? 0xF0FFFFFF : 0xE0A6F0FF, true);
                }
            }
        }
    }

    private void stepDemo() {
        if (preview == null) {
            return;
        }
        float t = sceneT - 0.15f;
        float k = clamp01(t / 0.6f);
        videoScale = 0.72f + 0.28f * easeOutBack(k);
        videoRotation = (1f - easeOut(k)) * -5f;
        preview.setScaleX(videoScale);
        preview.setScaleY(videoScale);
        preview.setRotation(videoRotation);
        preview.setAlpha(clamp01(t / 0.25f));
    }

    /* ---------- scenes ---------- */

    private void prepare(AttractScript.Scene s) {
        recycleScene();
        lastLanding = -10f;
        if (s.kind == AttractScript.Kind.DEMO) {
            prepareDemo(s);
            return;
        }
        float top = s.kind == AttractScript.Kind.FAMILY ? 70 * u : (s.who != null ? 250 * u : 210 * u);
        float maxBlock = s.kind == AttractScript.Kind.FAMILY ? 210 * u : 560 * u;
        float start = s.kind == AttractScript.Kind.FAMILY ? 0.35f : 0.45f;
        float size = s.kind == AttractScript.Kind.FAMILY ? 96 * u : 220 * u;
        layoutWords(s.head, top, maxBlock, size, start, s);
        subBitmap = bakeSub(s.sub, s.kind == AttractScript.Kind.FAMILY ? 40 * u : 50 * u);
        subX = (w - subBitmap.getWidth()) / 2f;
        subY = s.kind == AttractScript.Kind.FAMILY ? h - 225 * u : wordsBottom + 26 * u;
        if (s.kind == AttractScript.Kind.FAMILY) {
            float best = 0f;
            for (AttractScript.Rower ro : script.rowers()) {
                best = Math.max(best, minutesShown(ro));
            }
            for (AttractScript.Rower ro : script.rowers()) {
                FamilyTile t = new FamilyTile();
                t.rower = ro;
                t.leader = best >= 1f && minutesShown(ro) == best && script.rowers().size() > 1;
                tiles.add(t);
                if (tiles.size() == 4) {
                    break;
                }
            }
        }
    }

    /**
     * Bakes the head line's words and places them: centred lines, sized down until the block
     * fits {@code maxBlock} high and every line fits 86% of the width.
     */
    private void layoutWords(String head, float top, float maxBlock, float size, float start,
                             AttractScript.Scene s) {
        List<AttractScript.Word> ws = AttractScript.parse(head);
        Paint m = new Paint(Paint.ANTI_ALIAS_FLAG);
        m.setTypeface(HEAVY);
        float maxW = w * 0.86f;
        List<List<Integer>> rows = new ArrayList<>();
        for (int tries = 0; tries < 14; tries++) {
            m.setTextSize(size);
            float gap = size * 0.26f;
            rows.clear();
            List<Integer> row = new ArrayList<>();
            float rowW = 0f;
            int forced = 0;
            boolean tooWide = false;
            for (int i = 0; i < ws.size(); i++) {
                AttractScript.Word wd = ws.get(i);
                float ww = m.measureText(wd.text);
                tooWide |= ww > maxW;
                boolean newForced = wd.line != forced;
                if (!row.isEmpty() && (newForced || rowW + gap + ww > maxW)) {
                    rows.add(row);
                    row = new ArrayList<>();
                    rowW = 0f;
                }
                forced = wd.line;
                rowW += (row.isEmpty() ? 0f : gap) + ww;
                row.add(i);
            }
            if (!row.isEmpty()) {
                rows.add(row);
            }
            if (!tooWide && rows.size() * size * 0.98f <= maxBlock) {
                break;
            }
            size *= 0.9f;
        }
        m.setTextSize(size);
        float gap = size * 0.26f;
        float lineH = size * 0.98f;
        int[] accentTop = accentColours(s);
        int k = 0;
        for (int ri = 0; ri < rows.size(); ri++) {
            List<Integer> row = rows.get(ri);
            float rowW = 0f;
            for (int j = 0; j < row.size(); j++) {
                rowW += (j == 0 ? 0f : gap) + m.measureText(ws.get(row.get(j)).text);
            }
            float x = (w - rowW) / 2f;
            float baseline = top + lineH * (ri + 0.8f);
            for (int j = 0; j < row.size(); j++) {
                AttractScript.Word wd = ws.get(row.get(j));
                float ww = m.measureText(wd.text);
                WordSprite sp = new WordSprite();
                sp.bitmap = wd.accent ? bakeWord(wd.text, size, true, accentTop[0], accentTop[1])
                        : bakeWord(wd.text, size, false, 0xFFFFFFFF, 0xFFCFE6FF);
                if (wd.accent) {
                    sp.glow = bakeGlow(wd.text, size, accentTop[1]);
                }
                float pad = size * 0.16f;
                Paint.FontMetrics fm = m.getFontMetrics();
                sp.x = x - pad;
                sp.y = baseline - (pad - fm.ascent);
                sp.inkW = ww;
                sp.cx = x + ww / 2f;
                sp.cy = baseline - size * 0.36f;
                sp.start = start + k * 0.3f;
                sp.tilt = k % 2 == 0 ? -1 : 1;
                words.add(sp);
                x += ww + gap;
                k++;
            }
        }
        wordsBottom = top + lineH * rows.size();
    }

    private int[] accentColours(AttractScript.Scene s) {
        if (s.theme == AttractScript.Theme.DAWN) {
            return new int[]{0xFFFFF6B8, 0xFFFFA62E};
        }
        if (s.theme == AttractScript.Theme.NIGHT) {
            return new int[]{0xFF9BF6FF, 0xFFFF5FD2};
        }
        return new int[]{0xFFFFFFFF, lighten(s.tint, 0.25f)};
    }

    private void prepareDemo(AttractScript.Scene s) {
        float boxW = Math.min(w * 0.64f, 560 * u * (720f / 324f));
        float boxH = boxW * 324f / 720f;
        float left = (w - boxW) / 2f;
        float top = 190 * u;
        videoBox.set(left, top, left + boxW, top + boxH);
        demoTitle = bakeWord(s.game.title, 104 * u, true, 0xFFFFFFFF, lighten(s.game.colour, 0.2f));
        subBitmap = bakeSub(s.sub, 46 * u);
        subX = (w - subBitmap.getWidth()) / 2f;
        subY = videoBox.bottom + 34 * u;
        preview = host.preview(s.game.title);
        if (preview != null) {
            LayoutParams lp = new LayoutParams(Math.round(boxW), Math.round(boxH),
                    Gravity.TOP | Gravity.LEFT);
            lp.leftMargin = Math.round(left);
            lp.topMargin = Math.round(top);
            preview.setAlpha(0f);
            preview.setScaleX(0.72f);
            preview.setScaleY(0.72f);
            addView(preview, lp);
        }
    }

    private void dropPreview() {
        if (preview != null) {
            preview.release();
            removeView(preview);
            preview = null;
        }
    }

    private void recycleScene() {
        for (WordSprite s : words) {
            recycle(s.bitmap);
            recycle(s.glow);
        }
        words.clear();
        tiles.clear();
        recycle(subBitmap);
        recycle(demoTitle);
        subBitmap = null;
        demoTitle = null;
    }

    /* ---------- drawing ---------- */

    @Override
    protected void onDraw(Canvas c) {
        if (scene == null || w == 0) {
            return;
        }
        if (scene.kind == AttractScript.Kind.DEMO || scene.kind == AttractScript.Kind.FAMILY) {
            drawBurst(c, scene.kind == AttractScript.Kind.DEMO ? darken(scene.tint, 0.6f) : 0xFF123B7A);
        } else if (scene.theme == AttractScript.Theme.DAWN) {
            drawDawn(c);
        } else if (scene.theme == AttractScript.Theme.NIGHT) {
            drawNight(c);
        } else {
            drawBurst(c, darken(scene.tint, 0.5f));
        }
        if (scene.kind == AttractScript.Kind.DEMO) {
            drawDemoFrame(c);
        }
    }

    @Override
    protected void dispatchDraw(Canvas c) {
        super.dispatchDraw(c);   // the clip
        if (w == 0) {
            return;
        }
        if (scene != null) {
            c.save();
            c.translate(shake.dx, shake.dy);
            if (scene.kind == AttractScript.Kind.DEMO) {
                drawDemoText(c);
            } else {
                if (scene.who != null) {
                    drawWho(c, scene.who);
                }
                drawWords(c);
                if (scene.kind == AttractScript.Kind.FAMILY) {
                    drawFamily(c);
                }
                drawSub(c, scene.kind == AttractScript.Kind.FAMILY ? 1.4f : wordsDone() + 0.15f);
            }
            c.restore();
            if (curtainT < 0f) {
                particles.draw(c);
            }
            Fx.vignette(c, w, h, 0.5f, 0xFF000000);
            drawHud(c);
        }
        if (letsGoT >= 0f) {
            drawLetsGo(c);
        }
        if (curtainT >= 0f) {
            drawCurtain(c);
        } else if (scene == null) {
            particles.draw(c);
        }
    }

    private float wordsDone() {
        return words.isEmpty() ? 0.4f : words.get(words.size() - 1).start + 0.3f;
    }

    /* ----- words ----- */

    private void drawWords(Canvas c) {
        float breathe = 1f + 0.012f * (float) Math.sin(clock * 2.2f);
        float done = wordsDone();
        // A sheen sweeps the block every few seconds once the words are in.
        float sheenT = (sceneT - done - 0.3f) % 2.8f;
        boolean sheen = sceneT > done + 0.3f && sheenT < 0.8f;
        float sheenX = -0.15f * w + (w * 1.3f) * (sheenT / 0.8f);
        for (WordSprite s : words) {
            float t = sceneT - s.start;
            if (t < 0f || s.bitmap == null) {
                continue;
            }
            float k = clamp01(t / 0.2f);
            float scale = 2.6f - 1.6f * easeOut(k);
            if (k >= 1f) {
                float after = t - 0.2f;
                scale = 1f + 0.07f * (float) Math.sin(after * 32f) * (float) Math.exp(-after * 11f);
                scale *= breathe;
            }
            float rot = (1f - easeOut(k)) * 9f * s.tilt;
            int alpha = Math.round(255 * clamp01(t / 0.1f));
            c.save();
            c.translate(s.cx, s.cy);
            c.rotate(rot);
            c.scale(scale, scale);
            c.translate(-s.cx, -s.cy);
            if (s.glow != null && k >= 1f) {
                float g = 0.55f + 0.35f * (float) Math.sin(clock * 3.1f + s.cx * 0.01f);
                bmp.setAlpha(Math.round(255 * g));
                r.set(s.x - s.bitmap.getWidth() * 0.12f, s.y - s.bitmap.getHeight() * 0.12f,
                        s.x + s.bitmap.getWidth() * 1.12f, s.y + s.bitmap.getHeight() * 1.12f);
                c.drawBitmap(s.glow, null, r, bmp);
            }
            bmp.setAlpha(alpha);
            c.drawBitmap(s.bitmap, s.x, s.y, bmp);
            // The pop: a white flash of the word as it lands.
            float since = t - 0.2f;
            if (since > -0.05f && since < 0.18f) {
                flashWord(c, s, 1f - clamp01(since / 0.18f));
            }
            if (sheen && sheenX > s.x - w * 0.1f && sheenX < s.x + s.bitmap.getWidth() + w * 0.1f) {
                c.save();
                c.clipRect(sheenX - w * 0.045f, s.y, sheenX + w * 0.045f, s.y + s.bitmap.getHeight());
                flashWord(c, s, 0.55f);
                c.restore();
            }
            c.restore();
        }
    }

    private void flashWord(Canvas c, WordSprite s, float a) {
        flash.setAlpha(Math.round(255 * clamp01(a)));
        c.drawBitmap(s.bitmap, s.x, s.y, flash);
    }

    private void drawSub(Canvas c, float at) {
        if (subBitmap == null) {
            return;
        }
        float t = sceneT - at;
        if (t <= 0f) {
            return;
        }
        float k = easeOut(clamp01(t / 0.7f));
        c.save();
        c.clipRect(subX - 10 * u, subY - 10 * u, subX + subBitmap.getWidth() * k + 10 * u,
                subY + subBitmap.getHeight() + 30 * u);
        bmp.setAlpha(255);
        c.drawBitmap(subBitmap, subX, subY, bmp);
        c.restore();
        // An accent bar grows under it.
        int tint = scene.who != null ? scene.who.colour : scene.tint;
        p.setShader(null);
        p.setStyle(Paint.Style.FILL);
        p.setColor(lighten(tint, 0.2f));
        float bw = 180 * u * k;
        r.set(w / 2f - bw / 2f, subY + subBitmap.getHeight() + 6 * u, w / 2f + bw / 2f,
                subY + subBitmap.getHeight() + 13 * u);
        c.drawRoundRect(r, 4 * u, 4 * u, p);
    }

    /** The rower a personal line is about: a pill with their colour and name, above the words. */
    private void drawWho(Canvas c, AttractScript.Rower who) {
        float t = clamp01((sceneT - 0.15f) / 0.35f);
        if (t <= 0f) {
            return;
        }
        text.setTypeface(BOLD);
        text.setTextSize(44 * u);
        text.setLetterSpacing(0.12f);
        String name = who.name.toUpperCase(Locale.US);
        float tw = text.measureText(name);
        float pw = tw + 110 * u;
        float cy = 165 * u - (1f - easeOutBack(t)) * 90 * u;
        r.set(w / 2f - pw / 2f, cy - 38 * u, w / 2f + pw / 2f, cy + 38 * u);
        p.setShader(null);
        p.setStyle(Paint.Style.FILL);
        p.setColor(0xE60B1424);
        c.drawRoundRect(r, 38 * u, 38 * u, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(4 * u);
        p.setColor(who.colour);
        c.drawRoundRect(r, 38 * u, 38 * u, p);
        p.setStyle(Paint.Style.FILL);
        c.drawCircle(r.left + 40 * u, cy, 14 * u, p);
        text.setColor(0xFFFFFFFF);
        c.drawText(name, r.left + 70 * u, cy + 15 * u, text);
        text.setLetterSpacing(0f);
    }

    /* ----- family ----- */

    private void drawFamily(Canvas c) {
        int n = tiles.size();
        if (n == 0) {
            return;
        }
        float gap = 34 * u;
        float tw = Math.min(400 * u, (w * 0.86f - gap * (n - 1)) / n);
        float th = 520 * u;
        float total = tw * n + gap * (n - 1);
        float x0 = (w - total) / 2f;
        float top = 300 * u;
        for (int i = 0; i < n; i++) {
            FamilyTile ft = tiles.get(i);
            AttractScript.Rower ro = ft.rower;
            float t = sceneT - 0.9f - i * 0.16f;
            if (t <= 0f) {
                continue;
            }
            float k = clamp01(t / 0.55f);
            float drop = (1f - easeOutBack(k)) * -160 * u;
            float x = x0 + i * (tw + gap);
            float y = top + drop;
            float cx = x + tw / 2f;
            int a = Math.round(255 * clamp01(t / 0.2f));
            r.set(x, y, x + tw, y + th);
            p.setShader(null);
            p.setStyle(Paint.Style.FILL);
            p.setColor(0xF00C1628);
            p.setAlpha(Math.round(240 * a / 255f));
            c.drawRoundRect(r, 26 * u, 26 * u, p);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth((ft.leader ? 6 : 3) * u);
            p.setColor(ro.colour);
            p.setAlpha(a);
            c.drawRoundRect(r, 26 * u, 26 * u, p);
            if (ft.leader) {
                Fx.glow(c, cx, y, 120 * u, (ro.colour & 0x00FFFFFF) | 0x66000000);
                drawPill(c, cx, y, "TOP ROWER", ro.colour, 26 * u, a);
            }
            // Initial in a coloured circle.
            p.setStyle(Paint.Style.FILL);
            p.setColor(ro.colour);
            p.setAlpha(a);
            c.drawCircle(cx, y + 92 * u, 54 * u, p);
            text.setTypeface(HEAVY);
            text.setTextAlign(Paint.Align.CENTER);
            text.setTextSize(60 * u);
            text.setColor(INK);
            text.setAlpha(a);
            c.drawText(ro.name.substring(0, 1).toUpperCase(Locale.US), cx, y + 113 * u, text);
            text.setTypeface(BOLD);
            text.setTextSize(fitSize(ro.name.toUpperCase(Locale.US), 40 * u, tw - 40 * u));
            text.setColor(0xFFFFFFFF);
            text.setAlpha(a);
            c.drawText(ro.name.toUpperCase(Locale.US), cx, y + 200 * u, text);
            // Minutes count up.
            float counted = minutesShown(ro) * easeOut(clamp01((t - 0.3f) / 1.3f));
            text.setTypeface(HEAVY);
            text.setTextSize(120 * u);
            text.setColor(lighten(ro.colour, 0.35f));
            text.setAlpha(a);
            c.drawText(String.valueOf(Math.round(counted)), cx, y + 320 * u, text);
            text.setTypeface(BOLD);
            text.setTextSize(24 * u);
            text.setLetterSpacing(0.14f);
            text.setColor(0xFFB4C0D2);
            text.setAlpha(a);
            c.drawText(scene.lastWeek ? "MIN LAST WEEK" : "MIN THIS WEEK", cx, y + 356 * u, text);
            text.setLetterSpacing(0f);
            // Goal bar.
            float bx = x + 34 * u;
            float bw = tw - 68 * u;
            float by = y + 384 * u;
            r.set(bx, by, bx + bw, by + 16 * u);
            p.setColor(0xFF1E2A40);
            p.setAlpha(a);
            c.drawRoundRect(r, 8 * u, 8 * u, p);
            float frac = ro.goalMinutes > 0 ? Math.min(1f, counted / ro.goalMinutes) : 0f;
            if (frac > 0.01f) {
                r.set(bx, by, bx + bw * frac, by + 16 * u);
                p.setColor(ro.colour);
                p.setAlpha(a);
                c.drawRoundRect(r, 8 * u, 8 * u, p);
            }
            text.setTextSize(28 * u);
            text.setColor(ro.streak >= 2 ? 0xFFFFB13D : 0xFF8D9BB0);
            text.setAlpha(a);
            c.drawText(ro.streak >= 2 ? "\uD83D\uDD25 " + ro.streak + "-DAY STREAK" : lastRow(ro),
                    cx, y + 452 * u, text);
            if (ro.streak >= 2) {
                text.setTextSize(24 * u);
                text.setColor(0xFF8D9BB0);
                text.setAlpha(a);
                c.drawText(lastRow(ro), cx, y + 492 * u, text);
            }
            text.setTextAlign(Paint.Align.LEFT);
        }
    }

    /** The board shows this week, or last week's on a Monday before anyone has rowed. */
    private float minutesShown(AttractScript.Rower ro) {
        return scene != null && scene.lastWeek ? ro.lastWeekMinutes : ro.weekMinutes;
    }

    private static String lastRow(AttractScript.Rower ro) {
        if (ro.daysSinceRow < 0) {
            return "FIRST ROW AWAITS";
        }
        if (ro.daysSinceRow == 0) {
            return "ROWED TODAY";
        }
        if (ro.daysSinceRow == 1) {
            return "LAST ROW YESTERDAY";
        }
        return "LAST ROW " + ro.daysSinceRow + " DAYS AGO";
    }

    /* ----- demo ----- */

    private void drawDemoFrame(Canvas c) {
        if (preview == null) {
            return;
        }
        float t = clamp01((sceneT - 0.15f) / 0.25f);
        c.save();
        c.translate(videoBox.centerX(), videoBox.centerY());
        c.rotate(videoRotation);
        c.scale(videoScale, videoScale);
        c.translate(-videoBox.centerX(), -videoBox.centerY());
        int col = scene.tint;
        Fx.glow(c, videoBox.centerX(), videoBox.centerY(), videoBox.width() * 0.62f,
                (col & 0x00FFFFFF) | (Math.round(0x70 * t) << 24));
        r.set(videoBox);
        r.inset(-10 * u, -10 * u);
        p.setShader(null);
        p.setStyle(Paint.Style.FILL);
        p.setColor(0xFF05080D);
        p.setAlpha(Math.round(255 * t));
        c.drawRoundRect(r, 20 * u, 20 * u, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(5 * u);
        p.setColor(lighten(col, 0.15f));
        p.setAlpha(Math.round(255 * t));
        c.drawRoundRect(r, 20 * u, 20 * u, p);
        // Corner brackets, like a viewfinder.
        p.setStrokeWidth(8 * u);
        p.setColor(0xFFFFFFFF);
        p.setAlpha(Math.round(220 * t));
        p.setStrokeCap(Paint.Cap.ROUND);
        float L = 46 * u;
        float o = 26 * u;
        r.inset(-o, -o);
        int n = 0;
        n = seg(n, r.left, r.top + L, r.left, r.top);
        n = seg(n, r.left, r.top, r.left + L, r.top);
        n = seg(n, r.right - L, r.top, r.right, r.top);
        n = seg(n, r.right, r.top, r.right, r.top + L);
        n = seg(n, r.left, r.bottom - L, r.left, r.bottom);
        n = seg(n, r.left, r.bottom, r.left + L, r.bottom);
        n = seg(n, r.right - L, r.bottom, r.right, r.bottom);
        n = seg(n, r.right, r.bottom, r.right, r.bottom - L);
        c.drawLines(lines, 0, n, p);
        p.setStrokeCap(Paint.Cap.BUTT);
        c.restore();
    }

    private void drawDemoText(Canvas c) {
        // NOW SHOWING, then the title slams in.
        float t = sceneT - 0.35f;
        if (t > 0f && demoTitle != null) {
            text.setTypeface(BOLD);
            text.setTextSize(30 * u);
            text.setLetterSpacing(0.42f);
            text.setTextAlign(Paint.Align.CENTER);
            text.setColor(lighten(scene.tint, 0.3f));
            text.setAlpha(Math.round(255 * clamp01(t / 0.3f)));
            c.drawText("NOW SHOWING", w / 2f, 46 * u, text);
            text.setLetterSpacing(0f);
            text.setTextAlign(Paint.Align.LEFT);
            float k = clamp01((t - 0.1f) / 0.22f);
            if (k > 0f) {
                float scale = 2.2f - 1.2f * easeOut(k);
                if (k >= 1f) {
                    float after = t - 0.32f;
                    scale = 1f + 0.06f * (float) Math.sin(after * 30f) * (float) Math.exp(-after * 10f);
                }
                float cx = w / 2f;
                float cy = 118 * u;
                c.save();
                c.translate(cx, cy);
                c.scale(scale, scale);
                bmp.setAlpha(Math.round(255 * clamp01(k * 2f)));
                c.drawBitmap(demoTitle, -demoTitle.getWidth() / 2f, -demoTitle.getHeight() / 2f, bmp);
                c.restore();
            }
        }
        drawSub(c, 0.9f);
        // The rower's record, or an invitation.
        float bt = sceneT - 1.4f;
        if (bt > 0f) {
            AttractScript.Game g = scene.game;
            String line = g.best != null ? g.best : "NEW TO YOU  \u00B7  GIVE IT A GO";
            float k = easeOutBack(clamp01(bt / 0.4f));
            c.save();
            c.translate(w / 2f, subY + 128 * u);
            c.scale(k, k);
            drawPill(c, 0, 0, line, g.colour, 32 * u, 255);
            c.restore();
        }
        // TAP TO PLAY on the clip's corner, pulsing.
        if (preview != null && sceneT > 1.0f) {
            float pulse = 1f + 0.06f * (float) Math.sin(clock * 6f);
            c.save();
            c.translate(videoBox.right - 120 * u, videoBox.bottom - 4 * u);
            c.scale(pulse, pulse);
            drawPill(c, 0, 0, "\u25B6  TAP TO PLAY", 0xFFFFFFFF, 30 * u, 255);
            c.restore();
        }
    }

    /** A rounded label centred on (cx, cy): dark fill, coloured edge, white text. */
    private void drawPill(Canvas c, float cx, float cy, String label, int colour, float size, int a) {
        text.setTypeface(BOLD);
        text.setTextSize(size);
        text.setLetterSpacing(0.08f);
        float tw = text.measureText(label);
        float hh = size * 0.95f;
        r.set(cx - tw / 2f - size * 0.9f, cy - hh, cx + tw / 2f + size * 0.9f, cy + hh);
        p.setShader(null);
        p.setStyle(Paint.Style.FILL);
        p.setColor(0xF2091120);
        p.setAlpha(Math.round(242 * a / 255f));
        c.drawRoundRect(r, hh, hh, p);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(3.5f * u);
        p.setColor(colour);
        p.setAlpha(a);
        c.drawRoundRect(r, hh, hh, p);
        text.setTextAlign(Paint.Align.CENTER);
        text.setColor(0xFFFFFFFF);
        text.setAlpha(a);
        c.drawText(label, cx, cy + size * 0.36f, text);
        text.setTextAlign(Paint.Align.LEFT);
        text.setLetterSpacing(0f);
    }

    /* ----- always on ----- */

    private void drawHud(Canvas c) {
        long sec = System.currentTimeMillis() / 1000L;
        if (sec != clockSecond) {
            clockSecond = sec;
            Date now = new Date();
            clockText = clockFormat.format(now);
            ampmText = ampmFormat.format(now);
        }
        text.setTypeface(HEAVY);
        text.setTextSize(44 * u);
        text.setLetterSpacing(0.25f);
        text.setColor(0xFF2BD4E0);
        text.setAlpha(230);
        c.drawText("WAKE", 40 * u, 70 * u, text);
        text.setLetterSpacing(0f);
        text.setTypeface(BOLD);
        text.setTextAlign(Paint.Align.RIGHT);
        text.setTextSize(26 * u);
        text.setColor(0xFFB4C0D2);
        float ax = w - 40 * u;
        c.drawText(ampmText, ax, 70 * u, text);
        float aw = text.measureText(ampmText);
        text.setTextSize(52 * u);
        text.setColor(0xFFFFFFFF);
        c.drawText(clockText, ax - aw - 12 * u, 70 * u, text);
        text.setTextAlign(Paint.Align.LEFT);

        // The call to action, with a little rower pulling in time.
        if (scene != null && scene.kind != AttractScript.Kind.DEMO) {
            float pulse = 1f + 0.035f * (float) Math.sin(clock * 4f);
            String cta = "ROW OR TAP TO START";
            text.setTypeface(BOLD);
            text.setTextSize(34 * u);
            text.setLetterSpacing(0.16f);
            float tw = text.measureText(cta);
            float cy = h - 62 * u;
            c.save();
            c.translate(w / 2f, cy);
            c.scale(pulse, pulse);
            float half = (tw + 176 * u) / 2f;
            r.set(-half, -40 * u, half, 40 * u);
            p.setShader(null);
            p.setStyle(Paint.Style.FILL);
            p.setColor(0xD9091120);
            c.drawRoundRect(r, 40 * u, 40 * u, p);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(3 * u);
            p.setColor(0xFF2BD4E0);
            c.drawRoundRect(r, 40 * u, 40 * u, p);
            text.setColor(0xFFFFFFFF);
            c.drawText(cta, -half + 142 * u, 12 * u, text);
            text.setLetterSpacing(0f);
            drawSculler(c, -half + 70 * u, 22 * u, 0.62f * u, strokePhase(), 0xFFFFFFFF, 0xFF2BD4E0, true, 0.5f);
            c.restore();
        }
    }

    private void drawLetsGo(Canvas c) {
        float t = letsGoT;
        if (t < 0.25f) {
            p.setShader(null);
            p.setStyle(Paint.Style.FILL);
            p.setColor(0xFFFFFFFF);
            p.setAlpha(Math.round(150 * (1f - t / 0.25f)));
            c.drawRect(0, 0, w, h, p);
        }
        if (letsGo == null) {
            return;
        }
        float k = clamp01(t / 0.22f);
        float scale = 3f - 2f * easeOut(k);
        if (k >= 1f) {
            float after = t - 0.22f;
            scale = 1f + 0.08f * (float) Math.sin(after * 30f) * (float) Math.exp(-after * 9f);
        }
        c.save();
        c.translate(w / 2f + shake.dx, h * 0.46f + shake.dy);
        c.scale(scale, scale);
        c.rotate((1f - easeOut(k)) * -8f);
        bmp.setAlpha(255);
        c.drawBitmap(letsGo, -letsGo.getWidth() / 2f, -letsGo.getHeight() / 2f, bmp);
        c.restore();
    }

    private void drawCurtain(Canvas c) {
        if (curtainEdge == null) {
            return;
        }
        float ew = curtainEdge.getWidth();
        float x = curtainX();
        p.setStyle(Paint.Style.FILL);
        p.setColor(0xFFFFFFFF);
        p.setShader(curtainShader);
        bmp.setAlpha(255);
        if (curtainT < CURTAIN) {
            // Covering: the water fills everything behind the leading edge.
            if (x > 0f) {
                c.drawRect(0, 0, x, h, p);
            }
            c.drawBitmap(curtainEdge, x, 0, bmp);
        } else {
            // Revealing: the trailing edge runs off to the right, the water ahead of it.
            if (x + ew < w) {
                c.drawRect(x + ew, 0, w, h, p);
            }
            c.save();
            c.scale(-1f, 1f, x + ew / 2f, 0);
            c.drawBitmap(curtainEdge, x, 0, bmp);
            c.restore();
        }
        p.setShader(null);
        particles.draw(c);
        // The name rides the wave while it covers the screen.
        float cover = curtainT < CURTAIN ? curtainT / CURTAIN : 2f - curtainT / CURTAIN;
        if (cover > 0.7f) {
            text.setTypeface(HEAVY);
            text.setTextSize(150 * u);
            text.setLetterSpacing(0.3f);
            text.setTextAlign(Paint.Align.CENTER);
            text.setColor(0xFFFFFFFF);
            text.setAlpha(Math.round(255 * clamp01((cover - 0.7f) / 0.3f) * 0.9f));
            c.drawText("WAKE", w / 2f, h / 2f + 52 * u, text);
            text.setTextAlign(Paint.Align.LEFT);
            text.setLetterSpacing(0f);
        }
    }

    /* ----- backdrops ----- */

    private void drawDawn(Canvas c) {
        bmp.setAlpha(255);
        r.set(0, 0, w, h);
        c.drawBitmap(dawn, null, r, bmp);
        float hz = horizonDawn;
        float sunX = w * 0.7f;
        float sunR = 120 * u;
        // Glitter on the sun's path.
        p.setShader(null);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(3.5f * u);
        p.setColor(0xFFFFDDA6);
        int n = 0;
        for (int i = 0; i < 26 && n < lines.length; i++) {
            float d = (i + 0.5f) / 26f;
            float y = hz + (h - hz) * (float) Math.pow(d, 1.35);
            float half = sunR * (0.15f + 0.85f * d) * (0.5f + 0.5f * (float) Math.sin(clock * 2.3f + i * 1.7f));
            float x = sunX + (float) Math.sin(clock * 1.1f + i * 2.4f) * sunR * 0.3f * d;
            n = seg(n, x - half, y, x + half, y);
        }
        p.setAlpha(170);
        c.drawLines(lines, 0, n, p);
        // Water streaks running past.
        drawStreaks(c, hz, 0x55D8C8FF);
        // Birds.
        p.setStrokeWidth(3 * u);
        p.setColor(0xFF2A1640);
        p.setStrokeCap(Paint.Cap.ROUND);
        n = 0;
        for (int b = 0; b < 4; b++) {
            float bx = ((clock * (34 + b * 9) * u + b * 470 * u) % (w + 200 * u)) - 100 * u;
            float by = h * (0.18f + 0.07f * b) + (float) Math.sin(clock * 0.7f + b) * 12 * u;
            float flap = (float) Math.sin(clock * 7f + b * 1.3f) * 9 * u;
            float span = (16 - b * 2) * u;
            n = seg(n, bx - span, by - flap, bx, by);
            n = seg(n, bx, by, bx + span, by - flap);
        }
        c.drawLines(lines, 0, n, p);
        p.setStrokeCap(Paint.Cap.BUTT);
        drawBoatPass(c, hz + (h - hz) * 0.38f, 0xFF140A22, 0xFF140A22, 1f);
    }

    private void drawNight(Canvas c) {
        bmp.setAlpha(255);
        r.set(0, 0, w, h);
        c.drawBitmap(night, null, r, bmp);
        float hz = horizonNight;
        // Grid lines rolling toward you.
        p.setShader(null);
        p.setStyle(Paint.Style.STROKE);
        for (int i = 0; i < 14; i++) {
            float z = ((i + clock * 0.9f) % 14f) / 14f;
            float y = hz + (h - hz) * z * z * z;
            int a = Math.round(255 * Math.min(1f, z * 1.6f));
            p.setStrokeWidth((2f + 8f * z) * u);
            p.setColor(0xFFFF4FD8);
            p.setAlpha(a / 4);
            c.drawLine(0, y, w, y, p);
            p.setStrokeWidth((1.2f + 2.5f * z) * u);
            p.setColor(0xFFFFB0F0);
            p.setAlpha(a);
            c.drawLine(0, y, w, y, p);
        }
        // Twinkling stars.
        for (int s = 0; s < 16; s++) {
            float sx = (s * 0.618034f % 1f) * w;
            float sy = ((s * 0.38197f + 0.07f) % 1f) * hz * 0.8f;
            float tw = 0.5f + 0.5f * (float) Math.sin(clock * (1.5f + s % 5) + s);
            Fx.glow(c, sx, sy, (8 + 10 * tw) * u, ((int) (0xC0 * tw) << 24) | 0xCFE8FF);
        }
        // A shooting star now and then.
        float st = clock % 9f;
        if (st < 0.9f) {
            float k = st / 0.9f;
            float sx = w * (0.15f + 0.6f * k);
            float sy = hz * (0.12f + 0.25f * k);
            p.setStrokeWidth(3 * u);
            p.setColor(0xFFFFFFFF);
            p.setAlpha(Math.round(255 * (1f - k)));
            c.drawLine(sx, sy, sx - 140 * u, sy - 55 * u, p);
        }
        drawBoatPass(c, hz + (h - hz) * 0.42f, 0xFF2BF0FF, 0xFFFF6FE0, 1f);
    }

    private void drawBurst(Canvas c, int tint) {
        if (burstShader == null || burstShaderTint != tint) {
            burstShaderTint = tint;
            burstShader = new RadialGradient(w / 2f, h * 0.45f, w * 0.75f,
                    new int[]{lighten(tint, 0.35f), tint, darken(tint, 0.25f)},
                    new float[]{0f, 0.45f, 1f}, Shader.TileMode.CLAMP);
        }
        p.setStyle(Paint.Style.FILL);
        p.setColor(0xFFFFFFFF);
        p.setShader(burstShader);
        c.drawRect(0, 0, w, h, p);
        p.setShader(null);
        // Rays turning slowly behind everything.
        if (rays != null) {
            c.save();
            c.translate(w / 2f, h * 0.45f);
            c.rotate(clock * 7f);
            float s = (float) Math.hypot(w, h) / rays.getWidth() * 1.05f;
            c.scale(s, s);
            bmp.setColor(0xFFFFFFFF);
            bmp.setAlpha(34);
            c.drawBitmap(rays, -rays.getWidth() / 2f, -rays.getHeight() / 2f, bmp);
            c.restore();
            bmp.setAlpha(255);
        }
        // Bokeh drifting up.
        for (int i = 0; i < 12; i++) {
            float bx = ((i * 0.618034f) % 1f) * w + (float) Math.sin(clock * 0.4f + i) * 40 * u;
            float by = h - (((clock * (18 + i * 3) * u) + i * 160 * u) % (h + 200 * u)) + 100 * u;
            Fx.glow(c, bx, by, (40 + (i % 4) * 22) * u, 0x30FFFFFF);
        }
        // Confetti tumbling down.
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(9 * u);
        for (int i = 0; i < confettiX.length; i++) {
            float y = ((confettiY[i] + clock * confettiV[i]) % 1.1f) * h - 40 * u;
            float x = confettiX[i] * w + (float) Math.sin(clock * 1.3f + i) * 30 * u;
            float a = confettiA[i] + clock * (2f + i % 3);
            float dx = (float) Math.cos(a) * 9 * u;
            float dy = (float) Math.sin(a) * 4 * u;
            p.setColor(confettiC[i]);
            p.setAlpha(200);
            c.drawLine(x - dx, y - dy, x + dx, y + dy, p);
        }
    }

    private void drawStreaks(Canvas c, float hz, int colour) {
        p.setShader(null);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(2.5f * u);
        p.setColor(colour);
        int n = 0;
        for (int i = 0; i < 40 && n < lines.length; i++) {
            float d = ((i * 0.37f) % 1f);
            float y = hz + (h - hz) * (0.05f + 0.95f * d * d);
            float speed = (40 + 420 * d) * u;
            float len = (20 + 120 * d) * u;
            float x = w - ((clock * speed + i * 397 * u) % (w + len * 2)) + len;
            n = seg(n, x - len, y, x, y);
        }
        c.drawLines(lines, 0, n, p);
    }

    /** A single sculler crossing the scene, rowing at the demo's 25 spm, with a wake. */
    private void drawBoatPass(Canvas c, float y, int body, int oar, float scale) {
        float s = 2.4f * u * scale;
        float travel = w + 520 * u;
        float phase = strokePhase();
        float surge = (float) Math.sin(phase * Math.PI * 2) * 6 * u;
        float x = ((clock * 95 * u) % travel) - 260 * u + surge;
        // Wake: two widening lines behind the stern.
        p.setShader(null);
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(3 * u);
        p.setColor(0x66FFFFFF);
        c.drawLine(x - 70 * s, y + 4 * s, x - 260 * s, y + 18 * s, p);
        c.drawLine(x - 70 * s, y + 4 * s, x - 260 * s, y - 2 * s, p);
        drawSculler(c, x, y, s, phase, body, oar, true, 1.5f);
    }

    private float strokePhase() {
        return (clock / 2.4f) % 1f;
    }

    /**
     * A side-on sculler, bow to the right, facing the stern. Legs drive, then the back swings,
     * then the arms draw in; on the drive the blade is buried and moves toward the stern.
     */
    private void drawSculler(Canvas c, float x, float y, float s, float phase, int body, int oar,
                             boolean hull, float reach) {
        float slide;
        float lean;
        float hands;
        boolean buried;
        if (phase < 0.36f) {
            float d = phase / 0.36f;
            slide = easeOut(clamp01(d / 0.7f));
            lean = -28f + 50f * ease(clamp01((d - 0.25f) / 0.6f));
            hands = ease(d);
            buried = d > 0.03f && d < 0.95f;
        } else {
            float q = (phase - 0.36f) / 0.64f;
            hands = 1f - ease(clamp01(q / 0.35f));
            lean = 22f - 50f * ease(clamp01((q - 0.1f) / 0.35f));
            slide = 1f - ease(clamp01((q - 0.35f) / 0.65f));
            buried = false;
        }
        p.setShader(null);
        p.setStrokeCap(Paint.Cap.ROUND);
        if (hull) {
            p.setStyle(Paint.Style.FILL);
            p.setColor(body);
            r.set(x - 62 * s, y - 5 * s, x + 66 * s, y + 3 * s);
            c.drawRoundRect(r, 5 * s, 5 * s, p);
        }
        float pivotX = x + 10 * s;
        float pivotY = y - 14 * s;
        float hipX = x - 24 * s + 30 * s * slide;
        float hipY = y - 12 * s;
        double a = Math.toRadians(lean);
        float shX = hipX + (float) Math.sin(a) * 30 * s;
        float shY = hipY - (float) Math.cos(a) * 30 * s;
        float footX = x - 44 * s;
        float footY = y - 9 * s;
        float dx = hipX - footX;
        float dist = Math.abs(dx);
        float rise = (float) Math.sqrt(Math.max(0f, 21f * 21f * s * s - (dist / 2f) * (dist / 2f)));
        float kneeX = (hipX + footX) / 2f;
        float kneeY = (hipY + footY) / 2f - rise;
        float handX = x - 40 * s + 64 * s * hands;
        float handY = y - 22 * s + 4 * s * hands;
        float bladeX = pivotX - (handX - pivotX) * reach;
        float bladeY = buried ? y + 5 * s : y - 9 * s;
        p.setStyle(Paint.Style.STROKE);
        p.setColor(oar);
        p.setStrokeWidth(2.6f * s);
        c.drawLine(handX, handY, bladeX, bladeY, p);
        p.setStrokeWidth(6 * s);
        c.drawLine(bladeX - 5 * s, bladeY, bladeX + 5 * s, bladeY, p);
        p.setColor(body);
        p.setStrokeWidth(5 * s);
        int n = 0;
        n = seg(n, footX, footY, kneeX, kneeY);
        n = seg(n, kneeX, kneeY, hipX, hipY);
        n = seg(n, hipX, hipY, shX, shY);
        n = seg(n, shX, shY, handX, handY);
        c.drawLines(lines, 0, n, p);
        p.setStyle(Paint.Style.FILL);
        c.drawCircle(shX + (float) Math.sin(a) * 9 * s, shY - (float) Math.cos(a) * 9 * s, 6 * s, p);
        if (buried && hull) {
            p.setColor(0x88FFFFFF);
            c.drawCircle(bladeX, y + 2 * s, 7 * s, p);
        }
        p.setStrokeCap(Paint.Cap.BUTT);
    }

    /* ---------- baking ---------- */

    private Bitmap bakeDawn() {
        Bitmap b = Bitmap.createBitmap(Math.max(1, w / 2), Math.max(1, h / 2), Bitmap.Config.ARGB_8888);
        Canvas k = new Canvas(b);
        k.scale(0.5f, 0.5f);
        Paint q = new Paint(Paint.ANTI_ALIAS_FLAG);
        float hz = h * 0.6f;
        horizonDawn = hz;
        q.setShader(new LinearGradient(0, 0, 0, hz,
                new int[]{0xFF140F3A, 0xFF4A2370, 0xFFC2416E, 0xFFFFA552},
                new float[]{0f, 0.42f, 0.8f, 1f}, Shader.TileMode.CLAMP));
        k.drawRect(0, 0, w, hz, q);
        float sunX = w * 0.7f;
        float sunR = 120 * u;
        float sunY = hz - sunR * 0.3f;
        q.setShader(new RadialGradient(sunX, sunY, h * 0.5f,
                new int[]{0x99FFD9A0, 0x33FF8A5C, 0x00FF8A5C}, new float[]{0f, 0.4f, 1f},
                Shader.TileMode.CLAMP));
        k.drawCircle(sunX, sunY, h * 0.5f, q);
        q.setShader(new LinearGradient(0, sunY - sunR, 0, sunY + sunR, 0xFFFFF4CC, 0xFFFF9E5E,
                Shader.TileMode.CLAMP));
        k.drawCircle(sunX, sunY, sunR, q);
        // Soft clouds.
        q.setShader(null);
        q.setColor(0x26FFD0E0);
        for (int i = 0; i < 6; i++) {
            float cx = w * (0.1f + 0.16f * i);
            float cy = h * (0.14f + 0.05f * (i % 3));
            r.set(cx - 160 * u, cy - 16 * u, cx + 160 * u, cy + 16 * u);
            k.drawOval(r, q);
            r.set(cx - 90 * u, cy - 30 * u, cx + 60 * u, cy + 8 * u);
            k.drawOval(r, q);
        }
        mountains(k, q, hz, 170 * u, 0xFF8A3E7C, 3);
        mountains(k, q, hz, 95 * u, 0xFF4A2160, 11);
        q.setShader(new LinearGradient(0, hz, 0, h,
                new int[]{0xFF6A3576, 0xFF241A4A, 0xFF0B0D24}, null, Shader.TileMode.CLAMP));
        k.drawRect(0, hz, w, h, q);
        q.setShader(new LinearGradient(sunX - sunR * 1.3f, 0, sunX + sunR * 1.3f, 0,
                new int[]{0x00FFB070, 0x55FFB070, 0x00FFB070}, null, Shader.TileMode.CLAMP));
        k.drawRect(sunX - sunR * 1.3f, hz, sunX + sunR * 1.3f, h, q);
        return b;
    }

    private Bitmap bakeNight() {
        Bitmap b = Bitmap.createBitmap(Math.max(1, w / 2), Math.max(1, h / 2), Bitmap.Config.ARGB_8888);
        Canvas k = new Canvas(b);
        k.scale(0.5f, 0.5f);
        Paint q = new Paint(Paint.ANTI_ALIAS_FLAG);
        float hz = h * 0.58f;
        horizonNight = hz;
        q.setShader(new LinearGradient(0, 0, 0, hz,
                new int[]{0xFF05010F, 0xFF1C0A3D, 0xFF52125F}, new float[]{0f, 0.55f, 1f},
                Shader.TileMode.CLAMP));
        k.drawRect(0, 0, w, hz, q);
        q.setShader(null);
        java.util.Random rnd = new java.util.Random(42);
        for (int i = 0; i < 220; i++) {
            q.setColor((rnd.nextInt(150) + 60) << 24 | 0xFFFFFF);
            k.drawCircle(rnd.nextFloat() * w, rnd.nextFloat() * hz * 0.85f, (1f + rnd.nextFloat() * 1.6f) * u, q);
        }
        // A striped sun on the horizon.
        float sunR = 230 * u;
        float sunX = w / 2f;
        float sunY = hz - 40 * u;
        q.setShader(new RadialGradient(sunX, sunY, sunR * 2.2f,
                new int[]{0x66FF3FB0, 0x00FF3FB0}, null, Shader.TileMode.CLAMP));
        k.drawCircle(sunX, sunY, sunR * 2.2f, q);
        q.setShader(new LinearGradient(0, sunY - sunR, 0, sunY + sunR * 0.4f, 0xFFFFE45C, 0xFFFF3F9E,
                Shader.TileMode.CLAMP));
        k.save();
        k.clipRect(0, 0, w, hz);
        k.drawCircle(sunX, sunY, sunR, q);
        q.setShader(null);
        q.setColor(0xFF2A0C4A);
        for (int i = 0; i < 6; i++) {
            float yy = sunY - sunR * 0.05f + i * sunR * 0.17f;
            k.drawRect(sunX - sunR, yy, sunX + sunR, yy + (4 + i * 3) * u, q);
        }
        k.restore();
        mountains(k, q, hz, 120 * u, 0xFF14062A, 5);
        // Floor and its fixed lines running to the vanishing point.
        q.setShader(new LinearGradient(0, hz, 0, h, 0xFF16052E, 0xFF07020F, Shader.TileMode.CLAMP));
        k.drawRect(0, hz, w, h, q);
        q.setShader(null);
        q.setStyle(Paint.Style.STROKE);
        for (int i = -14; i <= 14; i++) {
            float bx = w / 2f + i * w * 0.09f;
            q.setStrokeWidth(5 * u);
            q.setColor(0x44FF4FD8);
            k.drawLine(w / 2f + i * 6 * u, hz, bx, h, q);
            q.setStrokeWidth(2 * u);
            q.setColor(0xCCFF8FE6);
            k.drawLine(w / 2f + i * 6 * u, hz, bx, h, q);
        }
        q.setStrokeWidth(4 * u);
        q.setColor(0xFFFF8FE6);
        k.drawLine(0, hz, w, hz, q);
        return b;
    }

    private void mountains(Canvas k, Paint q, float base, float height, int colour, int seed) {
        java.util.Random rnd = new java.util.Random(seed);
        float p1 = rnd.nextFloat() * 6.28f;
        float p2 = rnd.nextFloat() * 6.28f;
        float p3 = rnd.nextFloat() * 6.28f;
        path.reset();
        path.moveTo(0, base);
        for (float x = 0; x <= w + 20 * u; x += 18 * u) {
            float t = x / w;
            float m = 0.55f + 0.25f * (float) Math.sin(t * 7.1f + p1)
                    + 0.14f * (float) Math.sin(t * 17.3f + p2) + 0.06f * (float) Math.sin(t * 41f + p3);
            path.lineTo(x, base - height * m);
        }
        path.lineTo(w, base);
        path.close();
        q.setShader(null);
        q.setStyle(Paint.Style.FILL);
        q.setColor(colour);
        k.drawPath(path, q);
    }

    /** Sixteen soft wedges, alpha only, tinted by the paint. */
    private Bitmap bakeRays() {
        int size = 1024;
        Bitmap b = Bitmap.createBitmap(size, size, Bitmap.Config.ALPHA_8);
        Canvas k = new Canvas(b);
        Paint q = new Paint(Paint.ANTI_ALIAS_FLAG);
        q.setColor(0xFFFFFFFF);
        float c0 = size / 2f;
        for (int i = 0; i < 16; i++) {
            double a0 = i * Math.PI * 2 / 16;
            double a1 = a0 + Math.PI / 16 * 0.8;
            path.reset();
            path.moveTo(c0, c0);
            path.lineTo(c0 + (float) Math.cos(a0) * size, c0 + (float) Math.sin(a0) * size);
            path.lineTo(c0 + (float) Math.cos(a1) * size, c0 + (float) Math.sin(a1) * size);
            path.close();
            k.drawPath(path, q);
        }
        return b;
    }

    /**
     * The wave's crest: water on the left in the same screen-space gradient as the curtain's body
     * (so the two meet without a seam), a foamy wavy edge, transparent on the right. Only the
     * crest is stroked - stroking the whole shape drew a white line down the straight side.
     */
    private Bitmap bakeCurtainEdge() {
        int ew = Math.max(1, Math.round(230 * u));
        Bitmap b = Bitmap.createBitmap(ew, Math.max(1, h), Bitmap.Config.ARGB_8888);
        Canvas k = new Canvas(b);
        Paint q = new Paint(Paint.ANTI_ALIAS_FLAG);
        Path crest = new Path();
        path.reset();
        path.moveTo(-8 * u, -8 * u);
        int steps = 120;
        for (int i = 0; i <= steps; i++) {
            float y = h * i / (float) steps;
            float x = crestX(y, ew);
            path.lineTo(x, y);
            if (i == 0) {
                crest.moveTo(x, y);
            } else {
                crest.lineTo(x, y);
            }
        }
        path.lineTo(-8 * u, h + 8 * u);
        path.close();
        q.setShader(new LinearGradient(0, 0, 0, h,
                new int[]{0xFF39D5E6, 0xFF1479B8, 0xFF0A2E66}, null, Shader.TileMode.CLAMP));
        k.drawPath(path, q);
        q.setShader(null);
        q.setStyle(Paint.Style.STROKE);
        q.setStrokeJoin(Paint.Join.ROUND);
        q.setStrokeWidth(16 * u);
        q.setColor(0xCCFFFFFF);
        k.save();
        k.translate(-4 * u, 0);
        k.drawPath(crest, q);
        k.restore();
        q.setStrokeWidth(5 * u);
        q.setColor(0xFFFFFFFF);
        k.drawPath(crest, q);
        q.setStyle(Paint.Style.FILL);
        java.util.Random rnd = new java.util.Random(3);
        for (int i = 0; i < 90; i++) {
            float y = rnd.nextFloat() * h;
            q.setColor(rnd.nextBoolean() ? 0xDDFFFFFF : 0x99CFF6FF);
            k.drawCircle(crestX(y, ew) + rnd.nextFloat() * 30 * u - 8 * u, y,
                    (3 + rnd.nextFloat() * 8) * u, q);
        }
        return b;
    }

    private float crestX(float y, int ew) {
        float t = y / Math.max(1, h);
        return ew * 0.55f + ew * 0.18f * (float) Math.sin(t * Math.PI * 2 * 3)
                + ew * 0.1f * (float) Math.sin(t * Math.PI * 2 * 7 + 1.3);
    }

    /** One big word: soft shadow, a thick dark outline and a vertical gradient fill. */
    private Bitmap bakeWord(String word, float size, boolean accent, int top, int bottom) {
        Paint f = new Paint(Paint.ANTI_ALIAS_FLAG);
        f.setTypeface(HEAVY);
        f.setTextSize(size);
        Paint.FontMetrics fm = f.getFontMetrics();
        float tw = f.measureText(word);
        float pad = size * 0.16f;
        int bw = Math.max(1, (int) Math.ceil(tw + pad * 2 + size * 0.12f));
        int bh = Math.max(1, (int) Math.ceil(fm.descent - fm.ascent + pad * 2));
        Bitmap b = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888);
        Canvas k = new Canvas(b);
        float bx = pad;
        float by = pad - fm.ascent;
        Paint sh = new Paint(f);
        sh.setColor(0x99000000);
        sh.setMaskFilter(new BlurMaskFilter(Math.max(1f, size * 0.05f), BlurMaskFilter.Blur.NORMAL));
        k.drawText(word, bx + size * 0.04f, by + size * 0.07f, sh);
        Paint st = new Paint(f);
        st.setStyle(Paint.Style.STROKE);
        st.setStrokeJoin(Paint.Join.ROUND);
        st.setStrokeWidth(size * (accent ? 0.11f : 0.09f));
        st.setColor(INK);
        k.drawText(word, bx, by, st);
        f.setShader(new LinearGradient(0, by + fm.ascent * 0.8f, 0, by + fm.descent * 0.2f, top, bottom,
                Shader.TileMode.CLAMP));
        k.drawText(word, bx, by, f);
        return b;
    }

    /**
     * A blurred copy of a word: the word's own box plus 12% each side, stored at half resolution
     * and drawn stretched over that box behind the word, pulsing.
     */
    private Bitmap bakeGlow(String word, float size, int colour) {
        Paint f = new Paint(Paint.ANTI_ALIAS_FLAG);
        f.setTypeface(HEAVY);
        f.setTextSize(size);
        Paint.FontMetrics fm = f.getFontMetrics();
        float tw = f.measureText(word);
        float pad = size * 0.16f;
        float bw = (float) Math.ceil(tw + pad * 2 + size * 0.12f);
        float bh = (float) Math.ceil(fm.descent - fm.ascent + pad * 2);
        Bitmap b = Bitmap.createBitmap(Math.max(1, Math.round(bw * 1.24f / 2f)),
                Math.max(1, Math.round(bh * 1.24f / 2f)), Bitmap.Config.ARGB_8888);
        Canvas k = new Canvas(b);
        k.scale(0.5f, 0.5f);
        k.translate(bw * 0.12f, bh * 0.12f);
        f.setColor(colour);
        f.setMaskFilter(new BlurMaskFilter(size * 0.12f, BlurMaskFilter.Blur.NORMAL));
        k.drawText(word, pad, pad - fm.ascent, f);
        return b;
    }

    private Bitmap bakeSub(String line, float size) {
        Paint f = new Paint(Paint.ANTI_ALIAS_FLAG);
        f.setTypeface(MEDIUM);
        f.setTextSize(size);
        f.setLetterSpacing(0.02f);
        String s = line == null ? "" : line;
        float maxW = w * 0.86f;
        while (f.measureText(s) > maxW && size > 20f) {
            size *= 0.92f;
            f.setTextSize(size);
        }
        Paint.FontMetrics fm = f.getFontMetrics();
        int bw = Math.max(1, (int) Math.ceil(f.measureText(s) + size * 0.4f));
        int bh = Math.max(1, (int) Math.ceil(fm.descent - fm.ascent + size * 0.3f));
        Bitmap b = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888);
        Canvas k = new Canvas(b);
        float by = size * 0.1f - fm.ascent;
        Paint sh = new Paint(f);
        sh.setColor(0xCC000000);
        sh.setMaskFilter(new BlurMaskFilter(Math.max(1f, size * 0.08f), BlurMaskFilter.Blur.NORMAL));
        k.drawText(s, size * 0.2f + size * 0.03f, by + size * 0.05f, sh);
        f.setColor(0xFFF2F7FF);
        k.drawText(s, size * 0.2f, by, f);
        return b;
    }

    /* ---------- small helpers ---------- */

    private int seg(int n, float x0, float y0, float x1, float y1) {
        if (n + 4 > lines.length) {
            return n;
        }
        lines[n] = x0;
        lines[n + 1] = y0;
        lines[n + 2] = x1;
        lines[n + 3] = y1;
        return n + 4;
    }

    private float fitSize(String s, float size, float maxW) {
        text.setTextSize(size);
        float tw = text.measureText(s);
        return tw > maxW ? size * maxW / tw : size;
    }

    private static void recycle(Bitmap b) {
        if (b != null && !b.isRecycled()) {
            b.recycle();
        }
    }

    private static float clamp01(float v) {
        return v < 0f ? 0f : (v > 1f ? 1f : v);
    }

    private static float ease(float t) {
        return t * t * (3f - 2f * t);
    }

    private static float easeOut(float t) {
        float q = 1f - t;
        return 1f - q * q * q;
    }

    private static float easeOutBack(float t) {
        float c1 = 1.70158f;
        float c3 = c1 + 1f;
        float q = t - 1f;
        return 1f + c3 * q * q * q + c1 * q * q;
    }

    static int lighten(int c, float k) {
        int r0 = (c >> 16) & 0xFF;
        int g0 = (c >> 8) & 0xFF;
        int b0 = c & 0xFF;
        return 0xFF000000 | (Math.round(r0 + (255 - r0) * k) << 16)
                | (Math.round(g0 + (255 - g0) * k) << 8) | Math.round(b0 + (255 - b0) * k);
    }

    static int darken(int c, float k) {
        int r0 = (c >> 16) & 0xFF;
        int g0 = (c >> 8) & 0xFF;
        int b0 = c & 0xFF;
        return 0xFF000000 | (Math.round(r0 * (1f - k)) << 16) | (Math.round(g0 * (1f - k)) << 8)
                | Math.round(b0 * (1f - k));
    }
}

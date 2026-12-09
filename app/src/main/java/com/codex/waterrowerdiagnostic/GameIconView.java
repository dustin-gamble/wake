package com.codex.waterrowerdiagnostic;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PathMeasure;
import android.graphics.RectF;
import android.os.SystemClock;
import android.view.Choreographer;
import android.view.View;

/**
 * A small drawn glyph for each game card, and the large fallback preview in the game popup.
 * Primitives only; no assets.
 *
 * <p>3.27, the home-screen pass: every glyph loops a little animation that says what its game is -
 * the needle rises on a drive and coasts back, the zombie shambles, a block is craned onto the
 * city, the rocket's flame flickers over its smoke. Motion is timed like a stroke (a quick drive,
 * a slow recovery, 2.4 s at 25 spm) wherever the game itself is about the stroke.
 *
 * <p><b>One clock for every icon.</b> A single {@link Choreographer} callback, posted about 25 times
 * a second, invalidates the icons that are actually on screen and stops itself when none are -
 * there are never 21 timers. An icon is skipped when it is detached, hidden, in a window that is
 * not visible, or set {@link #setIdle idle} (the home grid goes idle under the game popup). Drawing
 * allocates nothing: transforms of fixed primitives, one reused Path, Paint and RectF.
 */
final class GameIconView extends View {

    enum Kind {
        GAUGES, ZOMBIE, RUNNER, BOSS, PACE, GHOST, RUN, INTERVALS, JOURNEY, STORM, ZONES,
        LADDER, TUG, COLLECTOR, DIVE, HEADRACE, CANYON, MEGAPULL, CHASE, ROCKET, CITY, SURF,
        FLY, ZONEROW, RIVER, COACH, CREW, GRID, REGATTA, DAILY, SHUFFLE, STARSHIP, DUNGEON, COMICS,
        FIRE
    }

    /* ---------- the shared clock ---------- */

    /** ~25 fps. Gentle motion does not need 60, and 21 cards at 60 would cost the tablet. */
    private static final long FRAME_MS = 40;
    private static final java.util.ArrayList<GameIconView> LIVE = new java.util.ArrayList<>();
    private static boolean looping;
    /** Shared time base, so every icon drawn in one frame reads the same clock. */
    private static long nowMs = SystemClock.uptimeMillis();

    private static final Choreographer.FrameCallback TICK = new Choreographer.FrameCallback() {
        @Override
        public void doFrame(long frameTimeNanos) {
            looping = false;
            nowMs = SystemClock.uptimeMillis();
            boolean any = false;
            for (int i = 0; i < LIVE.size(); i++) {
                GameIconView v = LIVE.get(i);
                if (v.animating()) {
                    any = true;
                    v.invalidate();
                }
            }
            if (any) {
                looping = true;
                Choreographer.getInstance().postFrameCallbackDelayed(this, FRAME_MS);
            }
        }
    };

    private static void kick() {
        if (!looping && !LIVE.isEmpty()) {
            looping = true;
            Choreographer.getInstance().postFrameCallback(TICK);
        }
    }

    private boolean attached;
    private boolean idle;
    private float phase;

    private final Kind kind;
    private final int color;
    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final RectF r = new RectF();
    // River: the course is measured once per size so the boat can follow it exactly.
    private final Path riverPath = new Path();
    private final PathMeasure riverMeasure = new PathMeasure();
    private float riverLength;
    private final float[] pos = new float[2];
    private final float[] tan = new float[2];

    GameIconView(Context context, Kind kind, int color) {
        super(context);
        this.kind = kind;
        this.color = color;
        this.phase = kind.ordinal() * 0.37f;
    }

    Kind kind() {
        return kind;
    }

    /** Seconds added to the shared clock, so neighbouring cards do not move in unison. */
    void setPhase(float seconds) {
        phase = seconds;
    }

    /** An idle icon holds its last frame and costs nothing; the home grid idles under the popup. */
    void setIdle(boolean idle) {
        if (this.idle != idle) {
            this.idle = idle;
            if (!idle) {
                invalidate();
                kick();
            }
        }
    }

    private boolean animating() {
        return attached && !idle && getWidth() > 0 && getWindowVisibility() == VISIBLE && isShown();
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        attached = true;
        if (!LIVE.contains(this)) {
            LIVE.add(this);
        }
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
        if (visibility == VISIBLE) {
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
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        float s = Math.min(w, h) / 24f;
        riverPath.reset();
        riverPath.moveTo(4 * s, 22 * s);
        riverPath.cubicTo(4 * s, 14 * s, 18 * s, 16 * s, 15 * s, 9 * s);
        riverPath.cubicTo(13 * s, 5 * s, 19 * s, 3 * s, 21 * s, 2 * s);
        riverMeasure.setPath(riverPath, false);
        riverLength = riverMeasure.getLength();
    }

    /* ---------- timing helpers ---------- */

    /** Seconds on the shared clock plus this icon's phase. */
    private float t() {
        return (nowMs % 3_600_000L) / 1000f + phase;
    }

    private static float wave(float t, float period) {
        return (float) Math.sin(t / period * Math.PI * 2);
    }

    private static float frac(float t, float period) {
        float x = t / period;
        return x - (float) Math.floor(x);
    }

    private static float smooth(float x) {
        x = Math.max(0f, Math.min(1f, x));
        return x * x * (3f - 2f * x);
    }

    /**
     * A stroke, 0..1: a quick drive up over the first {@code drive} of the period, then a long
     * recovery that holds and eases back down - the shape the gauges draw.
     */
    private static float stroke(float t, float period, float drive) {
        float q = frac(t, period);
        if (q < drive) {
            return smooth(q / drive);
        }
        return 1f - smooth((q - drive) / (1f - drive));
    }

    private float u(float v) {
        // Unit scale: icon designed on a 0..24 grid.
        return v / 24f * Math.min(getWidth(), getHeight());
    }

    @Override
    protected void onDraw(Canvas c) {
        super.onDraw(c);
        float w = getWidth();
        float h = getHeight();
        if (w == 0 || h == 0) {
            return;
        }
        float ox = (w - Math.min(w, h)) / 2f;
        float oy = (h - Math.min(w, h)) / 2f;
        c.translate(ox, oy);
        float t = t();
        // A slow breath under every glyph, so even the quiet ones are alive.
        float breathe = 1f + wave(t, 6.5f) * 0.02f;
        c.scale(breathe, breathe, u(12), u(12));
        p.setColor(color);
        p.setStyle(Paint.Style.FILL);
        p.setStrokeWidth(u(2f));
        p.setStrokeCap(Paint.Cap.ROUND);
        switch (kind) {
            case GAUGES: {
                // The needle rises with a drive and coasts back down, the way the real one does.
                float v = 0.18f + 0.66f * stroke(t, 2.4f, 0.3f);
                p.setStyle(Paint.Style.STROKE);
                r.set(u(3), u(4), u(21), u(22));
                p.setAlpha(80);
                c.drawArc(r, 150, 240, false, p);
                p.setAlpha(255);
                c.drawArc(r, 150, 240 * v, false, p);
                p.setStyle(Paint.Style.FILL);
                c.drawCircle(u(12), u(13), u(1.6f), p);
                double a = Math.toRadians(150 + 240 * v);
                c.drawLine(u(12), u(13), u(12) + (float) Math.cos(a) * u(8),
                        u(13) + (float) Math.sin(a) * u(8), p);
                break;
            }
            case ZOMBIE: {
                // A slow shamble: it lurches about its feet, reaches, drags one leg then the other.
                float shamble = wave(t, 2.6f);
                float step = wave(t, 1.3f) * u(1.1f);
                c.translate(wave(t, 5.2f) * u(1.2f), Math.abs(wave(t, 1.3f)) * -u(0.5f));
                c.rotate(shamble * 5f, u(12), u(22));
                c.drawRect(u(8), u(3), u(16), u(11), p);       // head
                c.drawRect(u(7), u(11), u(17), u(19), p);      // body
                float reach = wave(t, 1.9f) * u(1.0f);
                c.drawRect(u(17), u(12) + reach, u(22.8f), u(14) + reach, p);   // arms out
                c.drawRect(u(16), u(15.5f) - reach, u(21.5f), u(17.5f) - reach, p);
                c.drawRect(u(8) + step, u(19), u(11) + step, u(23), p);
                c.drawRect(u(13) - step, u(19), u(16) - step, u(23), p);
                p.setColor(0xFF0A0E14);
                float blink = frac(t, 3.7f) < 0.06f ? u(0.6f) : 0f;
                c.drawRect(u(9.5f), u(5) + blink, u(11.5f), u(7) - blink, p);
                c.drawRect(u(13), u(5) + blink, u(15), u(7) - blink, p);
                break;
            }
            case RUNNER: {
                // The ground runs under him; legs scissor, the arm pumps, the body bobs.
                p.setAlpha(110);
                p.setStrokeWidth(u(1.2f));
                float scroll = frac(t, 0.9f) * u(8);
                for (int i = 0; i < 4; i++) {
                    float x = u(1) + i * u(8) - scroll;
                    c.drawLine(x, u(23.2f), x + u(3.5f), u(23.2f), p);
                }
                p.setAlpha(255);
                p.setStrokeWidth(u(2f));
                float stride = wave(t, 0.8f);
                c.translate(0, -Math.abs(stride) * u(0.9f));
                c.rotate(6f, u(12), u(15));
                c.drawRect(u(10), u(2), u(15), u(6), p);       // cap
                c.drawRect(u(10), u(6), u(14), u(9), p);       // head
                c.drawRect(u(8), u(9), u(16), u(15), p);       // body
                c.drawLine(u(9), u(15), u(7) - stride * u(3.5f), u(22), p);
                c.drawLine(u(14), u(15), u(17) + stride * u(3.5f), u(21), p);
                c.drawLine(u(16), u(11), u(21) - stride * u(2f), u(8) + stride * u(1.4f), p);
                c.drawLine(u(8), u(11), u(4) + stride * u(2f), u(13) - stride * u(1.4f), p);
                break;
            }
            case BOSS:
                r.set(u(3), u(9), u(21), u(22));
                c.drawOval(r, p);
                for (int i = 0; i < 4; i++) {
                    c.drawLine(u(6 + i * 4), u(11), u(4 + i * 4.5f), u(3), p);
                }
                p.setColor(0xFFF5C518);
                c.drawCircle(u(9), u(14), u(1.8f), p);
                c.drawCircle(u(15), u(14), u(1.8f), p);
                break;
            case PACE:
            case GHOST:
            case HEADRACE: {
                // Two boats trading a small lead, each riding its own swell, wakes streaming off.
                float lead = wave(t, 6f) * u(1.6f);
                float ax = u(12) + lead;
                float ay = u(9) + wave(t, 3.1f) * u(0.4f);
                float bx = u(12) - lead;
                float by = u(17) - wave(t, 3.7f) * u(0.4f);
                int second = kind == Kind.GHOST ? (color & 0x66FFFFFF) : 0xFF6F8CFF;
                wake(c, ax - u(9), ay, t, color);
                wake(c, bx - u(9), by, t + 0.4f, second);
                hull(c, ax, ay, u(18), color);
                hull(c, bx, by, u(18), second);
                break;
            }
            case RUN:
                path.reset();
                path.moveTo(u(3), u(18));
                path.quadTo(u(8), u(4), u(12), u(14));
                path.quadTo(u(16), u(22), u(21), u(6));
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(u(2.5f));
                c.drawPath(path, p);
                break;
            case INTERVALS:
                for (int i = 0; i < 5; i++) {
                    float hgt = (i % 2 == 0) ? u(16) : u(6);
                    c.drawRect(u(3 + i * 4), u(21) - hgt, u(6 + i * 4), u(21), p);
                }
                break;
            case JOURNEY:
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(u(2.5f));
                path.reset();
                path.moveTo(u(3), u(19));
                path.cubicTo(u(8), u(19), u(8), u(6), u(13), u(10));
                path.cubicTo(u(18), u(14), u(17), u(4), u(21), u(4));
                c.drawPath(path, p);
                p.setStyle(Paint.Style.FILL);
                c.drawCircle(u(21), u(4), u(2.5f), p);
                break;
            case STORM:
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(u(2.5f));
                for (int i = 0; i < 3; i++) {
                    path.reset();
                    path.moveTo(u(2), u(8 + i * 5));
                    path.quadTo(u(7), u(3 + i * 5), u(12), u(8 + i * 5));
                    path.quadTo(u(17), u(13 + i * 5), u(22), u(8 + i * 5));
                    c.drawPath(path, p);
                }
                break;
            case ZONES:
                for (int i = 0; i < 5; i++) {
                    p.setColor(ZONE_COLOURS[i]);
                    c.drawRect(u(3 + i * 3.8f), u(21) - u(6 + i * 3), u(6 + i * 3.8f), u(21), p);
                }
                break;
            case LADDER:
                c.drawRect(u(6), u(2), u(8), u(22), p);
                c.drawRect(u(16), u(2), u(18), u(22), p);
                for (int i = 0; i < 4; i++) {
                    c.drawRect(u(6), u(5 + i * 5), u(18), u(7 + i * 5), p);
                }
                break;
            case TUG: {
                // The rope sags and swings; the marker is hauled one way, then the other, and the
                // two anchors lean back on each heave.
                float pull = wave(t, 5.5f) * u(3.2f) + wave(t, 1.9f) * u(0.5f);
                float heave = stroke(t, 2.4f, 0.35f);
                float sag = u(1.2f) * (1f - heave) + wave(t, 1.7f) * u(0.3f);
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(u(2f));
                path.reset();
                path.moveTo(u(3), u(12));
                path.quadTo(u(12) + pull * 0.5f, u(12) + sag * 2f, u(21), u(12));
                c.drawPath(path, p);
                p.setStyle(Paint.Style.FILL);
                c.save();
                c.rotate(-8f - heave * 10f, u(3), u(18));
                c.drawRect(u(2), u(6), u(4), u(18), p);
                c.restore();
                p.setColor(0xFFF0655D);
                c.save();
                c.rotate(8f + heave * 10f, u(21), u(18));
                c.drawRect(u(20), u(6), u(22), u(18), p);
                c.restore();
                p.setColor(color);
                c.drawCircle(u(12) + pull, u(12) + sag, u(3.2f), p);
                break;
            }
            case COLLECTOR: {
                // Two buoys bobbing out of step, and a gold coin spinning on the swell.
                c.drawCircle(u(7), u(8) + wave(t, 3.4f) * u(1.2f), u(3.5f), p);
                p.setColor(0xFF6F8CFF);
                c.drawCircle(u(17), u(8) + wave(t, 4.1f) * u(1.2f), u(3.5f), p);
                p.setColor(0xFFF0B132);
                float spin = Math.abs((float) Math.cos(t * Math.PI / 1.1f));
                float cy = u(16) + wave(t, 2.9f) * u(1.2f);
                r.set(u(12) - u(3.5f) * Math.max(0.12f, spin), cy - u(3.5f),
                        u(12) + u(3.5f) * Math.max(0.12f, spin), cy + u(3.5f));
                c.drawOval(r, p);
                if (spin > 0.6f) {
                    p.setColor(0xFFFFE6A0);
                    r.set(u(12) - u(1.2f) * spin, cy - u(1.6f), u(12) + u(1.2f) * spin, cy + u(1.6f));
                    c.drawOval(r, p);
                }
                break;
            }
            case DIVE:
                r.set(u(4), u(9), u(20), u(17));
                c.drawRoundRect(r, u(4), u(4), p);
                c.drawRect(u(9), u(5), u(13), u(9), p);
                p.setColor(0xFF0A0E14);
                c.drawCircle(u(16), u(13), u(1.8f), p);
                break;
            case CANYON: {
                // Gates rush out of the distance and the craft banks through them.
                p.setStyle(Paint.Style.STROKE);
                for (int i = 0; i < 2; i++) {
                    float q = frac(t + i * 1.4f, 2.8f);
                    float rad = u(3) + q * u(9);
                    p.setStrokeWidth(u(0.8f) + q * u(1.8f));
                    p.setAlpha(Math.round(255 * Math.min(1f, q * 3f) * (q > 0.82f ? (1f - q) / 0.18f : 1f)));
                    r.set(u(12) - rad, u(12) - rad, u(12) + rad, u(12) + rad);
                    c.drawOval(r, p);
                }
                p.setAlpha(255);
                p.setStyle(Paint.Style.FILL);
                c.rotate(wave(t, 3.6f) * 14f, u(12), u(12));
                c.translate(0, wave(t, 2.2f) * u(0.8f));
                path.reset();
                path.moveTo(u(3), u(12));
                path.lineTo(u(14), u(9));
                path.lineTo(u(11), u(12));
                path.lineTo(u(14), u(15));
                path.close();
                c.drawPath(path, p);
                break;
            }
            case SHUFFLE: {
                // Two crossing arrows sliding along their paths, the heads tipping in turn.
                c.translate(wave(t, 3.2f) * u(1.2f), 0);
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(u(2.4f));
                path.reset();
                path.moveTo(u(3), u(7));
                path.lineTo(u(8), u(7));
                path.cubicTo(u(13), u(7), u(12), u(17), u(17), u(17));
                path.lineTo(u(20), u(17));
                c.drawPath(path, p);
                path.reset();
                path.moveTo(u(3), u(17));
                path.lineTo(u(8), u(17));
                path.cubicTo(u(13), u(17), u(12), u(7), u(17), u(7));
                path.lineTo(u(20), u(7));
                c.drawPath(path, p);
                p.setStyle(Paint.Style.FILL);
                float tipA = Math.max(0f, wave(t, 3.2f)) * u(1.2f);
                float tipB = Math.max(0f, -wave(t, 3.2f)) * u(1.2f);
                path.reset();
                path.moveTo(u(22) + tipA, u(7));
                path.lineTo(u(18) + tipA, u(4));
                path.lineTo(u(18) + tipA, u(10));
                path.close();
                c.drawPath(path, p);
                path.reset();
                path.moveTo(u(22) + tipB, u(17));
                path.lineTo(u(18) + tipB, u(14));
                path.lineTo(u(18) + tipB, u(20));
                path.close();
                c.drawPath(path, p);
                break;
            }
            case RIVER: {
                // A winding river with a boat working its way up it, surging on every stroke.
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(u(3.2f));
                c.drawPath(riverPath, p);
                if (riverLength > 0) {
                    // Distance is the integral of a surging speed: quick on the drive, gliding after.
                    float cycle = 2.4f;
                    float strokes = t / cycle;
                    float whole = (float) Math.floor(strokes);
                    float q = strokes - whole;
                    float within = q < 0.3f ? 0.5f * q * q / 0.3f : 0.15f + (q - 0.3f) * 0.85f / 0.7f;
                    float along = frac((whole + within * 1.0f) * 0.11f, 1f);
                    riverMeasure.getPosTan(along * riverLength, pos, tan);
                    c.save();
                    c.translate(pos[0], pos[1]);
                    c.rotate((float) Math.toDegrees(Math.atan2(tan[1], tan[0])));
                    p.setStyle(Paint.Style.FILL);
                    p.setColor(0xFFF5C518);
                    r.set(-u(2.6f), -u(1.1f), u(2.6f), u(1.1f));
                    c.drawRoundRect(r, u(1.1f), u(1.1f), p);
                    float oar = (1f - stroke(t, cycle, 0.3f) * 2f) * u(1.2f);
                    p.setStrokeWidth(u(0.8f));
                    c.drawLine(0, 0, oar, -u(2.8f), p);
                    c.drawLine(0, 0, oar, u(2.8f), p);
                    c.restore();
                }
                break;
            }
            case COACH: {
                // The best stroke as a faint outline, and this drive tracing over it to its peak.
                p.setAlpha(70);
                path.reset();
                path.moveTo(u(3), u(20));
                path.cubicTo(u(7), u(4), u(13), u(4), u(21), u(20));
                path.close();
                c.drawPath(path, p);
                p.setAlpha(255);
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(u(2.4f));
                float drive = 0.55f + 0.45f * wave(t, 7.3f);
                float y1 = u(11) - u(5) * drive;
                float y2 = u(10) - u(5) * drive;
                path.reset();
                path.moveTo(u(3), u(20));
                path.cubicTo(u(8), y1, u(12), y2, u(21), u(20));
                c.drawPath(path, p);
                // The playhead sweeps catch to finish over the drive, then rests for the recovery.
                float q = Math.min(1f, frac(t, 2.4f) / 0.45f);
                float k = 1f - q;
                float bx = k * k * k * u(3) + 3 * k * k * q * u(8) + 3 * k * q * q * u(12) + q * q * q * u(21);
                float by = k * k * k * u(20) + 3 * k * k * q * y1 + 3 * k * q * q * y2 + q * q * q * u(20);
                p.setStyle(Paint.Style.FILL);
                p.setColor(0xFFFFFFFF);
                c.drawCircle(bx, by, u(1.5f), p);
                break;
            }
            case CREW: {
                // Four oars sweeping in time - a quick drive, a long recovery - the hull surging.
                float s = stroke(t, 2.4f, 0.3f);
                float sweep = s * 2f - 1f;
                c.translate(s * u(1.0f), 0);
                r.set(u(2), u(12), u(22), u(15));
                c.drawRoundRect(r, u(1.5f), u(1.5f), p);
                p.setStrokeWidth(u(1.6f));
                for (int i = 0; i < 4; i++) {
                    float x = u(5 + i * 4.5f);
                    c.drawLine(x, u(12), x - u(3) + sweep * u(2.6f),
                            u(20) - Math.abs(sweep) * u(1.2f), p);
                    c.drawCircle(x - s * u(0.8f), u(10), u(1.4f), p);
                }
                break;
            }
            case GRID: {
                // A house with a lit window, and a spark that runs down the line into it.
                path.reset();
                path.moveTo(u(3), u(12));
                path.lineTo(u(10), u(6));
                path.lineTo(u(17), u(12));
                path.close();
                c.drawPath(path, p);
                c.drawRect(u(4.5f), u(12), u(15.5f), u(21), p);
                float charge = frac(t, 2.6f);
                p.setColor(0xFFFFE08A);
                p.setAlpha(Math.round(140 + 115 * (charge > 0.55f ? 1f - (charge - 0.55f) / 0.45f : charge / 0.55f)));
                c.drawRect(u(8), u(14), u(12), u(18), p);
                p.setAlpha(Math.round(90 + 165 * (0.5f + 0.5f * wave(t, 0.9f))));
                path.reset();
                path.moveTo(u(20), u(3));
                path.lineTo(u(17), u(10));
                path.lineTo(u(20), u(10));
                path.lineTo(u(18), u(16));
                path.lineTo(u(23), u(8));
                path.lineTo(u(20), u(8));
                path.close();
                c.drawPath(path, p);
                if (charge < 0.55f) {
                    float k = charge / 0.55f;
                    p.setAlpha(255);
                    c.drawCircle(u(18) - u(6) * k, u(16), u(1.1f), p);
                }
                p.setAlpha(255);
                break;
            }
            case REGATTA: {
                // The pennant ripples on its pole.
                float ripple = wave(t, 2.4f);
                c.drawRect(u(6), u(3), u(7.5f), u(21), p);
                path.reset();
                path.moveTo(u(7.5f), u(3));
                path.quadTo(u(13), u(4.5f) + ripple * u(1.4f), u(19), u(6.5f) + ripple * u(0.8f));
                path.quadTo(u(13), u(8.5f) - ripple * u(1.4f), u(7.5f), u(10));
                path.close();
                c.drawPath(path, p);
                p.setAlpha(110);
                float drift = frac(t, 1.6f) * u(4);
                for (int i = 0; i < 6; i++) {
                    float x = u(3) + i * u(4) - drift;
                    if (x >= u(2.5f)) {
                        c.drawRect(x, u(15), x + u(2), u(16), p);
                        c.drawRect(x + u(1), u(19), x + u(3), u(20), p);
                    }
                }
                p.setAlpha(255);
                break;
            }
            case STARSHIP: {
                // Stars stream past a wedge ship whose engines flare on each drive.
                p.setColor(0xFFBFD3FF);
                for (int i = 0; i < 6; i++) {
                    float q = frac(t * 1.3f + i * 0.37f, 1f);
                    float y = u(3) + ((i * 7) % 18) * u(1f);
                    p.setAlpha(Math.round(200 * (1f - q)));
                    c.drawRect(u(22) - q * u(22), y, u(22) - q * u(22) + u(2.5f), y + u(0.6f), p);
                }
                p.setAlpha(255);
                float s = stroke(t, 2.4f, 0.3f);
                c.translate(wave(t, 3.2f) * u(0.4f), wave(t, 2.1f) * u(0.8f));
                p.setColor(0xFFF5C518);
                p.setAlpha(Math.round(120 + 135 * s));
                path.reset();
                path.moveTo(u(6), u(10.5f));
                path.lineTo(u(1.5f) - s * u(2.5f), u(12));
                path.lineTo(u(6), u(13.5f));
                path.close();
                c.drawPath(path, p);
                p.setAlpha(255);
                p.setColor(color);
                path.reset();
                path.moveTo(u(21), u(12));
                path.lineTo(u(10), u(7));
                path.lineTo(u(6), u(9.5f));
                path.lineTo(u(6), u(14.5f));
                path.lineTo(u(10), u(17));
                path.close();
                c.drawPath(path, p);
                p.setColor(0xFF0A0E14);
                c.drawRect(u(12), u(11), u(16.5f), u(13), p);
                break;
            }
            case DUNGEON: {
                // A torchlit archway: the flame flickers and the doorway glows from within.
                float flick = 0.6f * wave(t, 0.19f) + 0.4f * wave(t, 0.31f);
                p.setColor(0xFFF0655D);
                p.setAlpha(Math.round(60 + 50 * flick));
                c.drawCircle(u(12), u(15), u(6.5f), p);
                p.setAlpha(255);
                p.setColor(color);
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(u(2.2f));
                r.set(u(6), u(5), u(18), u(17));
                path.reset();
                path.moveTo(u(6), u(22));
                path.lineTo(u(6), u(11));
                path.arcTo(r, 180f, 180f, false);
                path.lineTo(u(18), u(22));
                c.drawPath(path, p);
                p.setStrokeWidth(u(1.2f));
                for (int i = 0; i < 3; i++) {
                    float y = u(17.5f) + i * u(1.6f);
                    c.drawLine(u(8.5f) + i * u(0.8f), y, u(15.5f) - i * u(0.8f), y, p);
                }
                p.setStyle(Paint.Style.FILL);
                p.setColor(0xFF8D9BB0);
                c.drawRect(u(20.2f), u(9), u(21.4f), u(14), p);
                p.setColor(0xFFF5C518);
                path.reset();
                path.moveTo(u(19.6f), u(9));
                path.quadTo(u(20.8f), u(4.5f) - flick * u(1.5f), u(22), u(9));
                path.close();
                c.drawPath(path, p);
                break;
            }
            case FIRE: {
                // A burning window. On every drive the engine's cannon throws a jet that knocks the
                // flame down, and it creeps back up through the recovery - the game in one loop.
                float q = frac(t, 2.4f);
                float flick = 0.6f * wave(t, 0.21f) + 0.4f * wave(t, 0.33f);
                float hit = q < 0.33f ? 0f : q < 0.55f ? smooth((q - 0.33f) / 0.15f)
                        : 1f - smooth((q - 0.55f) / 0.45f);
                float flame = 1f - 0.72f * hit;
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(u(1.4f));
                p.setColor(color);
                c.drawRect(u(11), u(4.5f), u(21.5f), u(22), p);
                p.setStyle(Paint.Style.FILL);
                for (int i = 0; i < 4; i++) {
                    float x = i % 2 == 0 ? u(13) : u(17);
                    float y = i / 2 == 0 ? u(7.5f) : u(13);
                    p.setColor(i == 1 ? 0xFFFF8A2A : 0xFF2A3242);
                    if (i == 1) {
                        p.setAlpha(Math.round(140 + 115 * flame));
                    }
                    c.drawRect(x, y, x + u(2.8f), y + u(3.4f), p);
                    p.setAlpha(255);
                }
                p.setColor(color);
                c.drawRect(u(15.2f), u(18), u(17.4f), u(22), p);
                float fx = u(18.4f);
                float base = u(10.9f);
                float fh = u(5.6f) * flame * (1f + 0.12f * flick);
                p.setColor(0xFFFF6A1A);
                path.reset();
                path.moveTo(fx - u(1.9f), base);
                path.quadTo(fx - u(2.2f), base - fh * 0.5f, fx + flick * u(0.5f), base - fh);
                path.quadTo(fx + u(2.2f), base - fh * 0.5f, fx + u(1.9f), base);
                path.close();
                c.drawPath(path, p);
                p.setColor(0xFFFFD27A);
                path.reset();
                path.moveTo(fx - u(1f), base);
                path.quadTo(fx - u(1.1f), base - fh * 0.3f, fx + flick * u(0.3f), base - fh * 0.6f);
                path.quadTo(fx + u(1.1f), base - fh * 0.3f, fx + u(1f), base);
                path.close();
                c.drawPath(path, p);
                // The engine, its boom raised toward the window.
                p.setColor(0xFFD8352C);
                c.drawRect(u(1), u(17.5f), u(9.5f), u(21), p);
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(u(1.3f));
                c.drawLine(u(7), u(17.5f), u(9), u(14.5f), p);
                p.setStyle(Paint.Style.FILL);
                p.setColor(0xFF0A0E14);
                c.drawCircle(u(3), u(21.2f), u(1.4f), p);
                c.drawCircle(u(7.5f), u(21.2f), u(1.4f), p);
                // The jet: out on the drive, pours, then the tail falls away.
                if (q < 0.62f) {
                    float head = q < 0.33f ? smooth(q / 0.33f) : 1f;
                    float tail = q < 0.45f ? 0f : smooth((q - 0.45f) / 0.17f);
                    p.setColor(0xFF8FD3FF);
                    for (int i = 0; i <= 9; i++) {
                        float s = tail + (head - tail) * i / 9f;
                        float m = 1f - s;
                        float x = m * m * u(9) + 2 * m * s * u(12) + s * s * fx;
                        float y = m * m * u(14.5f) + 2 * m * s * u(2.5f) + s * s * u(9.5f);
                        c.drawCircle(x, y, u(1.05f - 0.35f * s), p);
                    }
                    if (q >= 0.33f) {
                        float d = (q - 0.33f) / 0.29f;
                        p.setColor(0xFFDDF2FF);
                        c.drawCircle(fx - u(2.5f) * d, u(9.5f) - u(2f) * d + u(4f) * d * d, u(0.6f), p);
                        c.drawCircle(fx + u(1.5f) * d, u(9.5f) - u(2.5f) * d + u(4f) * d * d, u(0.5f), p);
                        c.drawCircle(fx - u(0.5f) * d, u(9.5f) - u(3f) * d + u(5f) * d * d, u(0.5f), p);
                    }
                }
                p.setColor(color);
                break;
            }
            case COMICS: {
                // A four-square page: the boxes light one after another, like rowing through them,
                // and the lit one gets its speech bubble.
                float q = frac(t, 4.8f) * 5f;
                int on = (int) Math.min(4f, q);
                for (int i = 0; i < 4; i++) {
                    float x = i % 2 == 0 ? u(3) : u(12.5f);
                    float y = i / 2 == 0 ? u(4) : u(13);
                    r.set(x, y, x + u(8.5f), y + u(7.5f));
                    p.setStyle(Paint.Style.FILL);
                    p.setColor(i < on ? color : 0xFF2A3242);
                    if (i == on - 1) {
                        p.setAlpha(Math.round(255 * Math.min(1f, (q - on + 1) * 3f)));
                    }
                    c.drawRect(r, p);
                    p.setAlpha(255);
                    p.setStyle(Paint.Style.STROKE);
                    p.setStrokeWidth(u(1.1f));
                    p.setColor(0xFFE6EDF7);
                    c.drawRect(r, p);
                }
                if (on >= 1 && on <= 4) {
                    int i = on - 1;
                    float x = i % 2 == 0 ? u(3) : u(12.5f);
                    float y = i / 2 == 0 ? u(4) : u(13);
                    p.setStyle(Paint.Style.FILL);
                    p.setColor(0xFFFFFFFF);
                    r.set(x + u(1.2f), y + u(1.1f), x + u(6.2f), y + u(4.2f));
                    c.drawOval(r, p);
                    path.reset();
                    path.moveTo(x + u(2.6f), y + u(3.8f));
                    path.lineTo(x + u(2.2f), y + u(5.6f));
                    path.lineTo(x + u(4f), y + u(4f));
                    path.close();
                    c.drawPath(path, p);
                }
                p.setStyle(Paint.Style.FILL);
                p.setColor(color);
                break;
            }
            case DAILY: {
                // The tick draws itself onto the page, holds the day, and starts over.
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(u(2f));
                r.set(u(3), u(5), u(21), u(21));
                c.drawRoundRect(r, u(2), u(2), p);
                c.drawLine(u(3), u(9.5f), u(21), u(9.5f), p);
                p.setStrokeWidth(u(2.6f));
                float drawn = Math.min(1f, frac(t, 4f) / 0.4f);
                path.reset();
                path.moveTo(u(7.5f), u(15));
                if (drawn <= 0.5f) {
                    float k = drawn / 0.5f;
                    path.lineTo(u(7.5f) + (u(11) - u(7.5f)) * k, u(15) + (u(18) - u(15)) * k);
                } else {
                    float k = (drawn - 0.5f) / 0.5f;
                    path.lineTo(u(11), u(18));
                    path.lineTo(u(11) + (u(17) - u(11)) * k, u(18) - (u(18) - u(12)) * k);
                }
                c.drawPath(path, p);
                p.setStyle(Paint.Style.FILL);
                break;
            }
            case ZONEROW: {
                // The split works toward its marker and the rate bar breathes under it.
                float split = 0.62f + 0.22f * wave(t, 4.8f);
                float rate = 0.5f + 0.18f * stroke(t, 2.4f, 0.3f);
                r.set(u(3), u(7), u(21), u(11));
                p.setAlpha(70);
                c.drawRoundRect(r, u(2), u(2), p);
                p.setAlpha(255);
                r.set(u(3), u(7), u(3) + u(18) * split, u(11));
                c.drawRoundRect(r, u(2), u(2), p);
                c.drawRect(u(14.5f), u(4.5f), u(16.2f), u(13.5f), p);
                p.setColor(0xFF6F8CFF);
                r.set(u(3), u(15.5f), u(3) + u(18) * rate, u(18.5f));
                c.drawRoundRect(r, u(1.5f), u(1.5f), p);
                break;
            }
            case FLY: {
                // The wings beat on the drive and glide through the recovery; the coast rolls by.
                float s = stroke(t, 2.4f, 0.3f);
                float flap = (s * 2f - 1f) + wave(t, 0.6f) * 0.25f * s;
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(u(1.6f));
                float roll = wave(t, 3.0f) * u(1.4f);
                path.reset();
                path.moveTo(u(2), u(19));
                path.quadTo(u(8), u(16) + roll, u(13), u(19));
                path.quadTo(u(18), u(22) - roll, u(22), u(19));
                c.drawPath(path, p);
                p.setStrokeWidth(u(2.2f));
                c.translate(0, -s * u(0.8f) + u(0.4f));
                path.reset();
                path.moveTo(u(2), u(9) + flap * u(1.1f));
                path.quadTo(u(7), u(5) + flap * u(3.2f), u(12), u(9));
                path.quadTo(u(17), u(5) + flap * u(3.2f), u(22), u(9) + flap * u(1.1f));
                c.drawPath(path, p);
                p.setStyle(Paint.Style.FILL);
                c.drawCircle(u(12), u(9.5f), u(1.6f), p);
                break;
            }
            case CITY: {
                // A block is craned in, drops onto the middle tower, lands with a puff, and the
                // windows come up and go down at their own hours.
                float q = frac(t, 3.2f);
                c.drawRect(u(3), u(12), u(9), u(22), p);
                c.drawRect(u(10), u(8), u(16), u(22), p);
                c.drawRect(u(17), u(15), u(22), u(22), p);
                float fall = Math.min(1f, q / 0.42f);
                float top = -u(4) + (u(4.6f) + u(4)) * fall * fall;
                int alpha = q > 0.86f ? Math.round(255 * (1f - (q - 0.86f) / 0.14f)) : 255;
                if (q < 0.42f) {
                    p.setAlpha(150);
                    p.setStrokeWidth(u(0.6f));
                    c.drawLine(u(13), 0, u(13), top, p);
                }
                p.setAlpha(alpha);
                c.drawRect(u(10.3f), top, u(15.7f), top + u(3.4f), p);
                if (q > 0.42f && q < 0.62f) {
                    float k = (q - 0.42f) / 0.2f;
                    p.setColor(0xFFE6EDF7);
                    p.setAlpha(Math.round(160 * (1f - k)));
                    c.drawCircle(u(10) - k * u(1.8f), u(8), u(0.6f) + k * u(1.0f), p);
                    c.drawCircle(u(16) + k * u(1.8f), u(8), u(0.6f) + k * u(1.0f), p);
                }
                p.setColor(0xFFF5C518);
                p.setAlpha(Math.round(110 + 145 * (0.5f + 0.5f * wave(t, 3.1f))));
                c.drawRect(u(5), u(14), u(7), u(16), p);
                p.setAlpha(Math.round(110 + 145 * (0.5f + 0.5f * wave(t, 4.3f))));
                c.drawRect(u(12), u(11), u(14), u(13), p);
                p.setAlpha(Math.round(110 + 145 * (0.5f + 0.5f * wave(t, 2.7f))));
                c.drawRect(u(18.5f), u(17), u(20.5f), u(19), p);
                p.setAlpha(255);
                break;
            }
            case SURF: {
                // The wave curls and throws its lip; the board rides up and down the face.
                float curl = wave(t, 2.4f);
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(u(2.4f));
                path.reset();
                path.moveTo(u(2), u(20));
                path.cubicTo(u(9), u(20), u(12), u(5), u(19), u(7));
                path.cubicTo(u(22) + curl * u(0.8f), u(8), u(21) + curl * u(1.2f),
                        u(13) + curl * u(0.8f), u(17) + curl * u(1.4f), u(12) + curl * u(1.0f));
                c.drawPath(path, p);
                p.setStyle(Paint.Style.FILL);
                p.setAlpha(170);
                for (int i = 0; i < 3; i++) {
                    float q = frac(t + i * 0.33f, 1.0f);
                    c.drawCircle(u(19) + q * u(2.5f) + i * u(0.6f), u(6) - q * u(2.6f) + i * u(0.4f),
                            u(0.7f) * (1f - q) + u(0.2f), p);
                }
                p.setColor(0xFFF5C518);
                c.save();
                float ride = wave(t, 4.5f);
                c.translate(ride * u(1.8f), -ride * u(1.2f));
                c.rotate(28f + ride * 6f, u(10), u(15));
                c.drawRoundRect(u(6), u(14), u(14), u(16), u(1), u(1), p);
                c.restore();
                break;
            }
            case CHASE:
                // Canyon walls converging to a vanishing point, with a craft in the gap.
                p.setStyle(Paint.Style.FILL);
                path.reset();
                path.moveTo(u(1), u(22));
                path.lineTo(u(9), u(9));
                path.lineTo(u(9), u(22));
                path.close();
                c.drawPath(path, p);
                path.reset();
                path.moveTo(u(23), u(22));
                path.lineTo(u(15), u(9));
                path.lineTo(u(15), u(22));
                path.close();
                c.drawPath(path, p);
                p.setColor(0xFF35D0BA);
                path.reset();
                path.moveTo(u(12), u(13));
                path.lineTo(u(8), u(20));
                path.lineTo(u(12), u(18));
                path.lineTo(u(16), u(20));
                path.close();
                c.drawPath(path, p);
                break;
            case ROCKET: {
                // Smoke billows out under it, the flame flickers, and the rocket strains upward.
                p.setColor(0xFF8D9BB0);
                for (int i = 0; i < 4; i++) {
                    float q = frac(t + i * 0.3f, 1.2f);
                    float side = (i % 2 == 0) ? -1f : 1f;
                    p.setAlpha(Math.round(150 * (1f - q)));
                    c.drawCircle(u(12) + side * q * u(7), u(21.5f) + q * u(1.2f), u(1.2f) + q * u(1.8f), p);
                }
                p.setColor(color);
                p.setAlpha(255);
                c.translate(wave(t, 0.23f) * u(0.15f), wave(t, 3.8f) * u(0.9f) - u(0.6f));
                path.reset();
                path.moveTo(u(12), u(2));
                path.lineTo(u(16), u(10));
                path.lineTo(u(16), u(17));
                path.lineTo(u(8), u(17));
                path.lineTo(u(8), u(10));
                path.close();
                c.drawPath(path, p);
                path.reset();
                path.moveTo(u(8), u(13));
                path.lineTo(u(4), u(19));
                path.lineTo(u(8), u(17));
                path.close();
                c.drawPath(path, p);
                path.reset();
                path.moveTo(u(16), u(13));
                path.lineTo(u(20), u(19));
                path.lineTo(u(16), u(17));
                path.close();
                c.drawPath(path, p);
                p.setColor(0xFF0A0E14);
                c.drawCircle(u(12), u(10), u(1.5f), p);
                float flick = 0.6f * wave(t, 0.17f) + 0.4f * wave(t, 0.29f);
                p.setColor(0xFFF5C518);
                path.reset();
                path.moveTo(u(9.3f), u(17));
                path.lineTo(u(14.7f), u(17));
                path.lineTo(u(12), u(23) + flick * u(1.4f));
                path.close();
                c.drawPath(path, p);
                p.setColor(0xFFFFF3C4);
                path.reset();
                path.moveTo(u(10.8f), u(17));
                path.lineTo(u(13.2f), u(17));
                path.lineTo(u(12), u(20.2f) - flick * u(0.8f));
                path.close();
                c.drawPath(path, p);
                break;
            }
            case MEGAPULL: {
                // The puck is driven up the tower, rings the bell, and sinks back for the next pull.
                float pull = stroke(t, 3.0f, 0.22f);
                c.drawRect(u(11), u(4), u(13), u(22), p);
                c.drawRect(u(6), u(21), u(18), u(23), p);
                c.drawRect(u(9), u(8), u(15), u(10), p);   // the record line
                c.drawCircle(u(12), u(3), u(1.6f), p);     // the bell
                if (pull > 0.9f) {
                    p.setColor(0xFFFFE08A);
                    p.setAlpha(Math.round(255 * (pull - 0.9f) / 0.1f));
                    p.setStyle(Paint.Style.STROKE);
                    p.setStrokeWidth(u(0.9f));
                    c.drawCircle(u(12), u(3), u(3.2f), p);
                    p.setStyle(Paint.Style.FILL);
                    p.setAlpha(255);
                }
                p.setColor(0xFFF5C518);
                c.drawCircle(u(12), u(19) - u(14) * pull, u(2.5f), p);
                break;
            }
            default:
        }
    }

    private static final int[] ZONE_COLOURS = {0xFF3B4A5E, 0xFF35D0BA, 0xFF6F8CFF, 0xFFF0B132, 0xFFF0655D};

    private void hull(Canvas c, float cx, float cy, float len, int col) {
        p.setColor(col);
        p.setStyle(Paint.Style.FILL);
        path.reset();
        path.moveTo(cx + len / 2, cy);
        path.quadTo(cx, cy - u(2.2f), cx - len / 2, cy - u(1f));
        path.lineTo(cx - len / 2, cy + u(1f));
        path.quadTo(cx, cy + u(2.2f), cx + len / 2, cy);
        path.close();
        c.drawPath(path, p);
    }

    /** Two short wake streaks drifting back off a stern at x. */
    private void wake(Canvas c, float x, float y, float t, int col) {
        p.setColor(col);
        p.setStrokeWidth(u(0.8f));
        for (int i = 0; i < 2; i++) {
            float q = frac(t + i * 0.45f, 0.9f);
            p.setAlpha(Math.round(150 * (1f - q)));
            float sx = x - q * u(3);
            c.drawLine(sx, y - u(0.6f) - q * u(0.6f), sx - u(1.6f), y - u(0.6f) - q * u(0.6f), p);
            c.drawLine(sx, y + u(0.6f) + q * u(0.6f), sx - u(1.6f), y + u(0.6f) + q * u(0.6f), p);
        }
        p.setAlpha(255);
    }
}

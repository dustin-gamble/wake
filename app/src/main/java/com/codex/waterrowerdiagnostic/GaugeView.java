package com.codex.waterrowerdiagnostic;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.SweepGradient;
import android.graphics.Typeface;
import android.view.View;

/**
 * Analog dial with a sweeping needle.
 *
 * <p>The needle carries momentum: it rises quickly to a new reading but falls away slowly, so a
 * gauge fed by a rower winds down the way the flywheel does rather than dropping to zero the
 * instant a reading stops arriving.
 *
 * <p><b>Look (3.30).</b> A 240-degree dial, so it can be about a third bigger in the same height
 * than the old 270-degree one. Everything that does not move - track, the rower's own zone band,
 * ticks, numerals, the hub lens, the name and the unit - is baked into one bitmap per size and
 * scale and blitted. Per frame it draws only what moves, about a dozen draws:
 * <ul>
 *   <li>the live arc, brightening along the sweep, over a soft underglow that flares on the drive;</li>
 *   <li>a tapered pointer from the hub's edge into the track (it never crosses the figure);</li>
 *   <li>a <b>stroke peak</b> marker that the needle pushes up and that then falls away under
 *       gravity - the gap between it and the needle is the boat's run, read at a glance. It is
 *       always falling once the needle stops pushing it, so it never sits on a stale value;</li>
 *   <li>the band segment the needle is in, lit: blue below your typical, teal in your usual
 *       range, amber above your 90th percentile. Edges from {@link RowerProfile}, never constants;</li>
 *   <li>a ripple off the hub at every catch, and an ambient glow that breathes with the drive
 *       ({@link GaugeDrive}).</li>
 * </ul>
 * No saveLayer, blur, shadow layer or xfermode: the glows are the shared {@link Fx#glow} sprite,
 * the needle's shadow is the same convex path drawn dark and offset.
 */
final class GaugeView extends View {

    private static final float START_ANGLE = 150f;
    private static final float SWEEP = 240f;

    /** The rower's own range on this dial: their 10th, 50th and 90th percentile. */
    interface Zones {
        float low();

        float typical();

        float high();
    }

    private static final Typeface FIGURES = Typeface.create("sans-serif-condensed", Typeface.BOLD);
    private static final int TEXT = Color.parseColor("#EEF3FA");
    private static final int TEXT_DIM = Color.parseColor("#8D9BB0");
    private static final int ZONE_DIM = Color.parseColor("#263143");
    private static final int ZONE_EASY = Color.parseColor("#6F8CFF");
    private static final int ZONE_TYPICAL = Color.parseColor("#35D0BA");
    private static final int ZONE_HIGH = Color.parseColor("#F0B132");

    private final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint arcPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glowArcPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tickPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint needlePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint shadowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint hubPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint valuePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint unitPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint labelPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint zonePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint peakPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ripplePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint blitPaint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final RectF oval = new RectF();

    private final String label;
    private final String unit;
    private final int accent;
    private final int decimals;

    private float scaleMax;
    private final float initialMax;
    private float target;
    private float shown;
    private long lastFrameMs;
    private long lastUpdateMs;
    private float attackPerSecond = 6f;
    private float decayPerSecond = 1.1f;
    private boolean coastToZero;
    /** Shared wind-down; null for a gauge that simply eases (the rate dial). */
    private Coast coast;
    private boolean paddleTurning = true;
    private boolean onPaddle;
    private boolean driving = true;

    /** Best stroke's speed at this moment after the catch, drawn as a faint needle; NaN hides it. */
    private float ghost = Float.NaN;
    private float shownGhost = Float.NaN;
    /** A target on the dial (the pace the rower set), NaN for none, and the arc's current colour. */
    private float targetMark = Float.NaN;
    private int arcColor;
    private final Paint ghostPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint targetPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    /* ---------- the look: nothing below changes what the needle shows ---------- */

    private GaugeDrive drive;
    private Zones zones;
    private float zLow = Float.NaN;
    private float zTyp = Float.NaN;
    private float zHigh = Float.NaN;
    private long zonesReadMs;

    /** Track, band, ticks, numerals, hub, name and unit: drawn once per size, scale and zones. */
    private Bitmap face;
    private Canvas faceCanvas;
    private boolean faceDirty = true;
    private float faceScaleMax = -1f;

    /** Geometry, from the content box. {@code r} is the track's centre line. */
    private float cx;
    private float cy;
    private float r;
    private float trackW;
    private float hubR;
    private float bandR;
    private float bandW;

    private final Path needlePath = new Path();
    private final Path peakPath = new Path();
    private Shader needleShader;
    /** Live-arc shaders by arc colour: the pace target recolours the speed arc, rarely. */
    private final int[] arcShaderColors = new int[4];
    private final Shader[] arcShaders = new Shader[4];
    private int arcShaderNext;
    private final Matrix arcMatrix = new Matrix();

    /** The stroke peak: pushed up by the needle, then falling under gravity. Never parked. */
    private float peak;
    private float peakVel;
    private int seenCatches;
    private float ripple = 99f;

    /** The figure, cached by its rounded value so a coasting needle allocates nothing. */
    private final String[] textCache = new String[2000];
    private int textKey = Integer.MIN_VALUE;
    private String text = "0";

    GaugeView(Context context, String label, String unit, int accent, float scaleMax, int decimals) {
        super(context);
        this.label = label;
        this.unit = unit;
        this.accent = accent;
        this.scaleMax = scaleMax;
        this.initialMax = scaleMax;
        this.decimals = decimals;

        trackPaint.setStyle(Paint.Style.STROKE);
        trackPaint.setStrokeCap(Paint.Cap.BUTT);

        arcPaint.setStyle(Paint.Style.STROKE);
        arcPaint.setStrokeCap(Paint.Cap.BUTT);
        arcColor = accent;

        glowArcPaint.setStyle(Paint.Style.STROKE);
        glowArcPaint.setStrokeCap(Paint.Cap.BUTT);

        zonePaint.setStyle(Paint.Style.STROKE);
        zonePaint.setStrokeCap(Paint.Cap.BUTT);

        ghostPaint.setStyle(Paint.Style.STROKE);
        ghostPaint.setStrokeCap(Paint.Cap.ROUND);
        ghostPaint.setColor(Color.argb(130, 230, 237, 247));

        targetPaint.setStyle(Paint.Style.STROKE);
        targetPaint.setStrokeCap(Paint.Cap.ROUND);
        targetPaint.setColor(Color.parseColor("#E6EDF7"));

        tickPaint.setStrokeCap(Paint.Cap.BUTT);

        needlePaint.setStyle(Paint.Style.FILL);
        shadowPaint.setStyle(Paint.Style.FILL);
        shadowPaint.setColor(Color.argb(110, 0, 0, 0));

        peakPaint.setStyle(Paint.Style.FILL);
        peakPaint.setColor(Color.parseColor("#F4F7FB"));

        ripplePaint.setStyle(Paint.Style.STROKE);

        valuePaint.setColor(TEXT);
        valuePaint.setTypeface(FIGURES);
        valuePaint.setTextAlign(Paint.Align.CENTER);

        unitPaint.setColor(TEXT_DIM);
        unitPaint.setTextAlign(Paint.Align.CENTER);
        unitPaint.setLetterSpacing(0.06f);

        labelPaint.setColor(TEXT_DIM);
        labelPaint.setTextAlign(Paint.Align.CENTER);
        labelPaint.setFakeBoldText(true);
        labelPaint.setLetterSpacing(0.22f);
    }

    /** Makes the needle fall away on its own when readings stop, like a coasting flywheel. */
    GaugeView coasting(float attackPerSecond, float decayPerSecond) {
        this.attackPerSecond = attackPerSecond;
        this.decayPerSecond = decayPerSecond;
        this.coastToZero = true;
        return this;
    }

    /**
     * Winds down with the shared {@link Coast} once the drive stops: holds, eases off, lands on
     * zero. Replaced quadratic drag in 3.12.0, which dropped fast and then hovered above zero.
     *
     * @param baseSeconds    coast length from a crawl
     * @param secondsPerUnit added per unit of this gauge's value when the coast starts
     */
    GaugeView coastDown(float baseSeconds, float secondsPerUnit) {
        this.coast = new Coast(baseSeconds, secondsPerUnit);
        this.coastToZero = true;
        return this;
    }

    /** This dial shows boat speed: read it off the paddle every frame when the drive signal can. */
    GaugeView onPaddle() {
        onPaddle = true;
        return this;
    }

    /** Flares with the drive and ripples at each catch. Visual only; null for none. */
    GaugeView drive(GaugeDrive drive) {
        this.drive = drive;
        return this;
    }

    /** Colours the band from the rower's own range; read again every couple of seconds. */
    GaugeView zones(Zones zones) {
        this.zones = zones;
        zonesReadMs = 0;
        postInvalidateOnAnimation();
        return this;
    }

    /** Reads the zones again on the next frame - the rower, or their profile, may have changed. */
    void refreshZones() {
        zonesReadMs = 0;
        postInvalidateOnAnimation();
    }

    /** Retunes the coast length from the drawer's drag setting: lower drag glides longer. */
    void setDrag(float k) {
        if (coast != null) {
            coast.setDrag(k);
        }
        postInvalidateOnAnimation();
    }

    /**
     * Whether the paddle's pulses are still arriving. Once they stop the paddle has stopped, so
     * the rest of a coast finishes promptly instead of hovering above zero.
     */
    void setPaddleTurning(boolean turning) {
        this.paddleTurning = turning;
    }

    /**
     * How fast the needle climbs to a new reading.
     *
     * <p>Addresses only refresh about once a second, so a fast attack makes the needle jump to each
     * reading and then sit still - a staircase. A slower attack glides between readings instead.
     */
    GaugeView attack(float perSecond) {
        this.attackPerSecond = perSecond;
        return this;
    }

    void setValue(float value) {
        setValue(value, true);
    }

    /**
     * @param driving whether the rower is still applying force - NOT whether the paddle is
     *               turning. The paddle keeps spinning for many seconds after the drive ends, so
     *               that signal never starts the coast. Address 14A is an average and holds its
     *               last value for ~10s after you stop, which parked the needle. Power collapsing
     *               to zero is what actually marks the end of the drive.
     */
    void setValue(float value, boolean driving) {
        this.driving = driving;
        this.target = Math.max(0f, value);
        this.lastUpdateMs = System.currentTimeMillis();
        if (target > scaleMax) {
            scaleMax = target * 1.15f;
        }
        postInvalidateOnAnimation();
    }

    /**
     * Where the best stroke of the session was at this same moment after its catch. Drawn as a
     * faint second needle: when the live one falls behind it, this stroke's run is dying sooner.
     */
    void setGhost(float value) {
        if (Float.isNaN(value) != Float.isNaN(ghost) || Math.abs(value - ghost) > 0.0005f) {
            ghost = value;
            postInvalidateOnAnimation();
        }
    }

    /**
     * A target marked on the dial, and the colour the arc takes to say whether you are on it.
     *
     * @param value NaN for no target
     * @param color the arc colour; the gauge's own accent when there is no target
     */
    void setTarget(float value, int color) {
        // Compare against the colour that will actually be used, so "no target" with a caller
        // colour other than the accent does not count as a change on every tick.
        int effective = Float.isNaN(value) ? accent : color;
        boolean changed = effective != arcColor
                || Float.isNaN(value) != Float.isNaN(targetMark)
                || (!Float.isNaN(value) && Math.abs(value - targetMark) > 0.0005f);
        if (!changed) {
            return;
        }
        targetMark = value;
        arcColor = effective;
        if (!Float.isNaN(value) && value * 1.1f > scaleMax) {
            scaleMax = value * 1.15f;
        }
        postInvalidateOnAnimation();
    }

    /** Current needle position, for verifying the coast from captured telemetry. */
    float shownValue() {
        return shown;
    }

    /** True while the needle is winding down under drag rather than tracking a reading. */
    boolean isCoasting() {
        return coast != null && !driving && shown > 0f;
    }

    void reset() {
        target = 0f;
        shown = 0f;
        scaleMax = initialMax;
        if (coast != null) {
            coast.cancel();
        }
        lastUpdateMs = 0;
        peak = 0f;
        peakVel = 0f;
        postInvalidateOnAnimation();
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        float left = getPaddingLeft();
        float top = getPaddingTop();
        float cw = w - left - getPaddingRight();
        float ch = h - top - getPaddingBottom();
        // Vertical extent: the bezel and peak marker reach 1.22 r above the hub, the name sits
        // 0.86 r below it. Across: the bezel's 1.22 r each side.
        r = Math.max(1f, Math.min((ch - dp(4f)) / 2.08f, (cw - dp(8f)) / 2.46f));
        cx = left + cw / 2f;
        cy = top + (ch - 2.08f * r) / 2f + 1.22f * r;
        trackW = r * 0.13f;
        hubR = r * 0.47f;
        bandR = r * 1.125f;
        bandW = r * 0.045f;

        // Pointer, along +x from the hub's centre; rotated into place each frame. Convex, so the
        // GPU tessellates it directly - no software mask.
        float x0 = r * 0.51f;
        float x1 = r * 1.0f;
        float hw0 = Math.max(dp(3.5f), r * 0.032f);
        float hw1 = Math.max(dp(1f), r * 0.007f);
        needlePath.rewind();
        needlePath.moveTo(x0, -hw0);
        needlePath.lineTo(x1, -hw1);
        needlePath.lineTo(x1, hw1);
        needlePath.lineTo(x0, hw0);
        needlePath.close();
        needleShader = new LinearGradient(x0, 0, x1, 0,
                new int[]{accent, 0xFFF4F7FB, 0xFFFFFFFF}, new float[]{0f, 0.45f, 1f},
                Shader.TileMode.CLAMP);

        // Stroke-peak marker: a small wedge pointing in at the band, also along +x.
        float pw = Math.max(dp(4f), r * 0.05f);
        peakPath.rewind();
        peakPath.moveTo(r * 1.09f, 0f);
        peakPath.lineTo(r * 1.205f, -pw);
        peakPath.lineTo(r * 1.205f, pw);
        peakPath.close();

        for (int i = 0; i < arcShaders.length; i++) {
            arcShaders[i] = null;
        }
        if (face != null && (face.getWidth() != w || face.getHeight() != h)) {
            face.recycle();
            face = null;
        }
        faceDirty = true;
    }

    private float angleOf(float v) {
        return START_ANGLE + SWEEP * Math.max(0f, Math.min(1f, v / scaleMax));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth();
        float h = getHeight();
        if (r <= 1f || w <= 0 || h <= 0) {
            return;
        }

        long now = System.currentTimeMillis();
        float dt = lastFrameMs > 0 ? Math.min(0.1f, (now - lastFrameMs) / 1000f) : 0f;
        lastFrameMs = now;

        boolean stale = coastToZero && (lastUpdateMs == 0 || now - lastUpdateMs > 1200);
        boolean coasting = coast != null && (stale || !driving);

        double paddle = onPaddle && drive != null ? drive.speed() : Double.NaN;
        if (!Double.isNaN(paddle)) {
            // The paddle's own speed, this frame: up with the drive, down with the run (3.37). The
            // monitor's average, which this needle used to chase, is up to 2.7 s old.
            coasting = false;
            coast.cancel();
            shown += ((float) paddle - shown) * Math.min(1f, dt / 0.06f);
            if (shown > scaleMax) {
                scaleMax = shown * 1.15f;
            }
        } else if (coasting) {
            shown = coast.step(shown, dt, !paddleTurning);
        } else {
            if (coast != null) {
                coast.cancel();
            }
            float aim = stale ? 0f : target;
            if (aim >= shown) {
                shown += (aim - shown) * Math.min(1f, attackPerSecond * dt);
            } else if (coast != null) {
                // Below the reading: fall no quicker than a coast from here. The paddle slows
                // between every stroke, so the needle must never sit flat waiting for a verdict,
                // but a reading that drops suddenly is the average catching up, not a dead stop.
                shown = coast.fallToward(shown, aim, dt);
            } else {
                shown += (aim - shown) * Math.min(1f, decayPerSecond * dt);
            }
            if (Math.abs(aim - shown) < 0.001f) {
                shown = aim;
            }
        }
        // The coast lands on zero by itself; this only tidies the last sliver of an eased fall.
        if (shown < scaleMax * 0.005f && (coasting || target <= 0f)) {
            shown = 0f;
        }

        float fraction = scaleMax > 0 ? Math.min(1f, shown / scaleMax) : 0f;

        // ---- everything from here on is the look; it reads `shown` and never writes it ----

        readZones(now);
        if (faceDirty || face == null || faceScaleMax != scaleMax) {
            bakeFace((int) w, (int) h);
        }

        float level = drive != null ? drive.level() : 0f;
        if (drive != null && drive.catches() != seenCatches) {
            seenCatches = drive.catches();
            ripple = 0f;
        }
        ripple += dt;

        // The stroke peak: pushed up by the needle, then always falling - gravity, not a hold.
        if (shown >= peak) {
            peak = shown;
            peakVel = 0f;
        } else {
            peakVel += 0.10f * scaleMax * dt;
            peak = Math.max(shown, peak - peakVel * dt);
        }

        // Ambient light behind the dial, breathing with the drive.
        Fx.glow(canvas, cx, cy, r * 1.32f, withAlpha(accent, 18 + (int) (34 * level)));

        canvas.drawBitmap(face, 0, 0, blitPaint);

        // The band segment the needle is in, lit from the zone's edge up to the needle - so it
        // follows the needle (and its coast) instead of lighting a whole second arc.
        if (!Float.isNaN(zLow) && shown > 0f && shown >= zLow) {
            float from;
            int color;
            if (shown >= zHigh) {
                from = zHigh;
                color = ZONE_HIGH;
            } else if (shown >= zTyp) {
                from = zTyp;
                color = ZONE_TYPICAL;
            } else {
                from = zLow;
                color = ZONE_EASY;
            }
            float a0 = angleOf(from) + 0.6f;
            float a1 = angleOf(shown);
            if (a1 > a0) {
                zonePaint.setColor(color);
                zonePaint.setStrokeWidth(bandW * 1.7f);
                oval.set(cx - bandR, cy - bandR, cx + bandR, cy + bandR);
                canvas.drawArc(oval, a0, a1 - a0, false, zonePaint);
            }
        }

        // The live arc: an underglow that flares on the drive, then the arc itself.
        oval.set(cx - r, cy - r, cx + r, cy + r);
        if (fraction > 0.003f) {
            glowArcPaint.setColor(withAlpha(arcColor, 22 + (int) (70 * level)));
            glowArcPaint.setStrokeWidth(trackW * (1.9f + 0.5f * level));
            canvas.drawArc(oval, START_ANGLE, SWEEP * fraction, false, glowArcPaint);
            arcPaint.setColor(0xFFFFFFFF);
            arcPaint.setShader(arcShader(arcColor));
            arcPaint.setStrokeWidth(trackW);
            canvas.drawArc(oval, START_ANGLE, SWEEP * fraction, false, arcPaint);
            arcPaint.setShader(null);
        }
        // The run: what the needle has given back since this stroke's peak, as a ghost of the
        // arc between them. It shrinks as the peak falls - the decay, made visible.
        if (peak - shown > scaleMax * 0.008f) {
            float a0 = START_ANGLE + SWEEP * fraction;
            float a1 = angleOf(peak);
            glowArcPaint.setColor(withAlpha(arcColor, 70));
            glowArcPaint.setStrokeWidth(trackW * 0.8f);
            canvas.drawArc(oval, a0, a1 - a0, false, glowArcPaint);
        }

        // The target: a bright notch across the track, so the needle has something to reach.
        if (!Float.isNaN(targetMark) && scaleMax > 0) {
            double ta = Math.toRadians(angleOf(targetMark));
            float in = r - trackW * 0.9f;
            float out = bandR + bandW;
            targetPaint.setStrokeWidth(dp(3.5f));
            canvas.drawLine(cx + (float) Math.cos(ta) * in, cy + (float) Math.sin(ta) * in,
                    cx + (float) Math.cos(ta) * out, cy + (float) Math.sin(ta) * out, targetPaint);
        }

        // Ghost needle: eased so it glides with the live one rather than stepping per sample.
        if (Float.isNaN(ghost)) {
            shownGhost = Float.NaN;
        } else {
            shownGhost = Float.isNaN(shownGhost) ? ghost : shownGhost + (ghost - shownGhost) * Math.min(1f, 10f * dt);
            if (scaleMax > 0) {
                double ga = Math.toRadians(angleOf(shownGhost));
                ghostPaint.setStrokeWidth(dp(2.5f));
                canvas.drawLine(cx + (float) Math.cos(ga) * r * 0.55f, cy + (float) Math.sin(ga) * r * 0.55f,
                        cx + (float) Math.cos(ga) * r * 1.04f, cy + (float) Math.sin(ga) * r * 1.04f, ghostPaint);
            }
        }

        float needleAngle = START_ANGLE + SWEEP * fraction;

        // The stroke peak, while it stands clear of the needle.
        if (peak - shown > scaleMax * 0.008f) {
            float pa = angleOf(peak);
            float sep = Math.min(1f, (peak - shown) / (scaleMax * 0.04f));
            peakPaint.setAlpha((int) (120 + 135 * sep));
            canvas.save();
            canvas.rotate(pa, cx, cy);
            canvas.translate(cx, cy);
            canvas.drawPath(peakPath, peakPaint);
            canvas.restore();
        }

        // Pointer: dark copy offset down-right for depth, then the pointer itself.
        canvas.save();
        canvas.translate(cx + dp(2f), cy + dp(3f));
        canvas.rotate(needleAngle);
        canvas.drawPath(needlePath, shadowPaint);
        canvas.restore();
        canvas.save();
        canvas.translate(cx, cy);
        canvas.rotate(needleAngle);
        needlePaint.setColor(0xFFFFFFFF);
        needlePaint.setShader(needleShader);
        canvas.drawPath(needlePath, needlePaint);
        needlePaint.setShader(null);
        canvas.restore();

        // Light where the pointer meets the arc: bigger and hotter on the drive.
        if (fraction > 0.003f) {
            double na = Math.toRadians(needleAngle);
            Fx.glow(canvas, cx + (float) Math.cos(na) * r, cy + (float) Math.sin(na) * r,
                    trackW * (1.5f + 1.3f * level), withAlpha(arcColor, 90 + (int) (130 * level)));
        }

        // A ripple off the hub at every catch: each stroke visibly lands on the dial.
        if (ripple < 0.7f) {
            float t = ripple / 0.7f;
            ripplePaint.setColor(withAlpha(accent, (int) (190 * (1f - t) * (1f - t))));
            ripplePaint.setStrokeWidth(dp(1f) + dp(3f) * (1f - t));
            canvas.drawCircle(cx, cy, hubR + (r * 0.36f) * t, ripplePaint);
        }

        valuePaint.setTextSize(Math.max(dp(28f), r * 0.44f));
        canvas.drawText(figure(), cx, cy + r * 0.15f, valuePaint);

        // Keep animating while the needle is still moving, coast included, and while anything
        // that follows it (peak, flare, ripple) is still settling.
        if (Math.abs(target - shown) > 0.001f || (shown > 0f && coast != null)
                || (!Float.isNaN(ghost) && Math.abs(ghost - shownGhost) > 0.001f)
                || peak - shown > 0.0005f || level > 0f || ripple < 0.7f) {
            postInvalidateOnAnimation();
        }
    }

    /** The figure for {@code shown}, built at most once per distinct rounded value. */
    private String figure() {
        int key = decimals > 0 ? Math.round(shown * 10f) : Math.round(shown);
        if (key == textKey) {
            return text;
        }
        textKey = key;
        if (key >= 0 && key < textCache.length) {
            String s = textCache[key];
            if (s == null) {
                s = decimals > 0 ? (key / 10) + "." + (key % 10) : String.valueOf(key);
                textCache[key] = s;
            }
            text = s;
        } else {
            text = decimals > 0
                    ? String.format(java.util.Locale.US, "%." + decimals + "f", shown)
                    : String.valueOf(key);
        }
        return text;
    }

    private void readZones(long now) {
        if (zones == null || now - zonesReadMs < 2000) {
            return;
        }
        zonesReadMs = now;
        float lo = zones.low();
        float ty = zones.typical();
        float hi = zones.high();
        if (!(lo > 0f && ty > lo && hi > ty)) {
            lo = ty = hi = Float.NaN;
        }
        float tol = scaleMax * 0.004f;
        boolean same = Float.isNaN(lo) ? Float.isNaN(zLow)
                : !Float.isNaN(zLow) && Math.abs(lo - zLow) < tol && Math.abs(ty - zTyp) < tol
                && Math.abs(hi - zHigh) < tol;
        if (!same) {
            zLow = lo;
            zTyp = ty;
            zHigh = hi;
            faceDirty = true;
        }
    }

    /** A sweep that brightens along the dial: dim at zero, the full colour, then nearly white. */
    private Shader arcShader(int color) {
        for (int i = 0; i < arcShaders.length; i++) {
            if (arcShaders[i] != null && arcShaderColors[i] == color) {
                return arcShaders[i];
            }
        }
        float s = SWEEP / 360f;
        SweepGradient g = new SweepGradient(cx, cy,
                new int[]{withAlpha(color, 110), color, lighten(color, 0.45f), lighten(color, 0.45f),
                        withAlpha(color, 110)},
                new float[]{0f, s * 0.55f, s, s + 0.02f, 1f});
        arcMatrix.setRotate(START_ANGLE, cx, cy);
        g.setLocalMatrix(arcMatrix);
        int slot = arcShaderNext;
        arcShaderNext = (arcShaderNext + 1) % arcShaders.length;
        arcShaders[slot] = g;
        arcShaderColors[slot] = color;
        return g;
    }

    /** Everything that does not move, into one bitmap. Runs on size, scale or zone changes only. */
    private void bakeFace(int w, int h) {
        if (face == null) {
            face = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
            faceCanvas = new Canvas(face);
        } else {
            face.eraseColor(0);
        }
        faceDirty = false;
        faceScaleMax = scaleMax;
        Canvas c = faceCanvas;

        // Track: a dark channel with fine edges.
        oval.set(cx - r, cy - r, cx + r, cy + r);
        trackPaint.setColor(Color.parseColor("#141B26"));
        trackPaint.setStrokeWidth(trackW);
        c.drawArc(oval, START_ANGLE, SWEEP, false, trackPaint);
        trackPaint.setColor(Color.parseColor("#243042"));
        trackPaint.setStrokeWidth(dp(1f));
        float inner = r - trackW / 2f;
        float outer = r + trackW / 2f;
        oval.set(cx - inner, cy - inner, cx + inner, cy + inner);
        c.drawArc(oval, START_ANGLE, SWEEP, false, trackPaint);
        oval.set(cx - outer, cy - outer, cx + outer, cy + outer);
        c.drawArc(oval, START_ANGLE, SWEEP, false, trackPaint);

        // The rower's band: dim below their 10th percentile, then easy / typical / high.
        oval.set(cx - bandR, cy - bandR, cx + bandR, cy + bandR);
        zonePaint.setStrokeWidth(bandW);
        if (Float.isNaN(zLow)) {
            zonePaint.setColor(ZONE_DIM);
            c.drawArc(oval, START_ANGLE, SWEEP, false, zonePaint);
        } else {
            bakeZone(c, 0f, zLow, ZONE_DIM, false);
            bakeZone(c, zLow, zTyp, withAlpha(ZONE_EASY, 95), true);
            bakeZone(c, zTyp, zHigh, withAlpha(ZONE_TYPICAL, 110), true);
            bakeZone(c, zHigh, scaleMax, withAlpha(ZONE_HIGH, 95), true);
            // A notch at the rower's typical: where this dial usually sits for them.
            double ta = Math.toRadians(angleOf(zTyp));
            float n0 = bandR - bandW * 1.4f;
            float n1 = bandR + bandW * 1.4f;
            tickPaint.setColor(Color.parseColor("#D6DEEA"));
            tickPaint.setStrokeWidth(dp(2f));
            c.drawLine(cx + (float) Math.cos(ta) * n0, cy + (float) Math.sin(ta) * n0,
                    cx + (float) Math.cos(ta) * n1, cy + (float) Math.sin(ta) * n1, tickPaint);
        }

        // Bezel: a fine outer arc with closing ends.
        float bez = r * 1.2f;
        trackPaint.setColor(Color.parseColor("#2C3A4E"));
        trackPaint.setStrokeWidth(dp(1.5f));
        oval.set(cx - bez, cy - bez, cx + bez, cy + bez);
        c.drawArc(oval, START_ANGLE, SWEEP, false, trackPaint);
        for (int end = 0; end < 2; end++) {
            double a = Math.toRadians(START_ANGLE + SWEEP * end);
            c.drawLine(cx + (float) Math.cos(a) * (inner - dp(2f)), cy + (float) Math.sin(a) * (inner - dp(2f)),
                    cx + (float) Math.cos(a) * bez, cy + (float) Math.sin(a) * bez, trackPaint);
        }

        // Ticks and numerals on a "nice" step: 1 m/s, 50 W, 10 spm on the default scales.
        float step = niceStep(scaleMax / 5f);
        float minor = step / 5f;
        float tickOut = inner - dp(3f);
        float numeralSize = Math.max(dp(13f), r * 0.115f);
        labelPaint.setTextSize(numeralSize);
        labelPaint.setLetterSpacing(0f);
        labelPaint.setColor(TEXT_DIM);
        int count = (int) Math.floor(scaleMax / minor + 0.001f);
        for (int i = 0; i <= count; i++) {
            float v = i * minor;
            boolean major = i % 5 == 0;
            double a = Math.toRadians(angleOf(v));
            float cos = (float) Math.cos(a);
            float sin = (float) Math.sin(a);
            float tickIn = tickOut - (major ? r * 0.1f : r * 0.045f);
            tickPaint.setColor(major ? Color.parseColor("#9AA8BC") : Color.parseColor("#3A475B"));
            tickPaint.setStrokeWidth(major ? dp(2.2f) : dp(1.2f));
            c.drawLine(cx + cos * tickOut, cy + sin * tickOut, cx + cos * tickIn, cy + sin * tickIn, tickPaint);
            if (major) {
                float nr = r * 0.69f;
                c.drawText(numeral(v, step), cx + cos * nr, cy + sin * nr + numeralSize * 0.36f, labelPaint);
            }
        }

        // The hub lens the figure sits on.
        hubPaint.setColor(0xFFFFFFFF);
        hubPaint.setStyle(Paint.Style.FILL);
        hubPaint.setShader(new RadialGradient(cx, cy - hubR * 0.3f, hubR * 1.3f,
                Color.parseColor("#1A2230"), Color.parseColor("#0B1017"), Shader.TileMode.CLAMP));
        c.drawCircle(cx, cy, hubR, hubPaint);
        hubPaint.setShader(null);
        hubPaint.setStyle(Paint.Style.STROKE);
        hubPaint.setStrokeWidth(dp(1.5f));
        hubPaint.setColor(Color.parseColor("#2A3649"));
        c.drawCircle(cx, cy, hubR, hubPaint);
        hubPaint.setColor(withAlpha(accent, 70));
        hubPaint.setStrokeWidth(dp(1f));
        c.drawCircle(cx, cy, hubR - dp(3f), hubPaint);

        // Unit under the figure, name in the dial's open foot.
        unitPaint.setTextSize(Math.max(dp(13f), r * 0.11f));
        c.drawText(unit, cx, cy + r * 0.36f, unitPaint);
        labelPaint.setTextSize(Math.max(dp(15f), r * 0.13f));
        labelPaint.setLetterSpacing(0.22f);
        labelPaint.setColor(Color.parseColor("#B4C0D0"));
        c.drawText(label, cx, cy + r * 0.84f, labelPaint);
        // A short accent rule under the name ties it to the dial's colour.
        tickPaint.setColor(withAlpha(accent, 200));
        tickPaint.setStrokeWidth(dp(2f));
        c.drawLine(cx - r * 0.12f, cy + r * 0.92f, cx + r * 0.12f, cy + r * 0.92f, tickPaint);
    }

    private void bakeZone(Canvas c, float from, float to, int color, boolean gapBefore) {
        from = Math.max(0f, Math.min(scaleMax, from));
        to = Math.max(0f, Math.min(scaleMax, to));
        float a0 = angleOf(from) + (gapBefore ? 0.6f : 0f);
        float a1 = angleOf(to) - (to < scaleMax ? 0.6f : 0f);
        if (a1 <= a0) {
            return;
        }
        zonePaint.setColor(color);
        c.drawArc(oval, a0, a1 - a0, false, zonePaint);
    }

    private static float niceStep(float raw) {
        if (raw <= 0f) {
            return 1f;
        }
        float mag = (float) Math.pow(10, Math.floor(Math.log10(raw)));
        float n = raw / mag;
        float m = n < 1.5f ? 1f : n < 3f ? 2f : n < 7f ? 5f : 10f;
        return m * mag;
    }

    private static String numeral(float v, float step) {
        if (step >= 1f) {
            return String.valueOf(Math.round(v));
        }
        return String.format(java.util.Locale.US, "%.1f", v);
    }

    private static int withAlpha(int color, int alpha) {
        return (Math.max(0, Math.min(255, alpha)) << 24) | (color & 0x00FFFFFF);
    }

    private static int lighten(int color, float f) {
        int red = Color.red(color);
        int green = Color.green(color);
        int blue = Color.blue(color);
        return Color.argb(255, red + (int) ((255 - red) * f), green + (int) ((255 - green) * f),
                blue + (int) ((255 - blue) * f));
    }

    private float dp(float value) {
        return value * getResources().getDisplayMetrics().density;
    }
}

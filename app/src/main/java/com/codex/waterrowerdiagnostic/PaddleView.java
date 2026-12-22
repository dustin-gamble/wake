package com.codex.waterrowerdiagnostic;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.view.View;

/**
 * The water paddle, spinning at the flywheel's measured rate.
 *
 * <p>Angle is advanced by elapsed wall time rather than per frame, so the spin stays true to the
 * measured rate regardless of how often the view redraws.
 *
 * <p><b>Look (3.30).</b> A tank of water with an eight-blade impeller in it, and an RPM ring round
 * the rim. The tank and the impeller are each baked into a bitmap once per size; per frame the
 * impeller bitmap is only rotated and blitted, with two fainter copies trailing behind it at speed
 * (where the blades were 30 and 60 ms ago - a motion trail, not a change in the spin). The water
 * churns brighter on the drive ({@link GaugeDrive}) and the rim flashes at every catch. The figure
 * is beside the wheel when the card is wide enough, under it otherwise.
 */
final class PaddleView extends View {

    private static final int BLADES = 8;
    /** Visible motion as soon as the flywheel turns, before 14A catches up. */
    private static final double MOVING_FLOOR = 0.8;
    /**
     * Paddle revolutions per minute per m/s of boat speed.
     *
     * <p>The S4 memory map has no rotation or RPM register, only speed, so RPM is derived. The
     * monitor measures distance by counting paddle turns, which makes rotations proportional to
     * metres whatever the pace: RPM = speed x 60 x rotations-per-metre.
     *
     * <p>Calibrated by the rower counting paddle turns against the distance the monitor settled
     * on: two firm strokes, 10 turns each, over 29 m - 0.69 per metre - and 0.61 if the uncounted
     * first stroke was also 10. 0.65 sits between them, about 1.5 m per turn.
     *
     * <p>A first attempt gave 0.375 and was wrong by 1.7x. Distance (057) is polled slowly, and 25
     * of that attempt's 32 m landed after the paddle had stopped - most of it the previous piece's
     * distance not yet read. Always let distance settle before trusting a calibration.
     */
    static final double RPM_PER_MPS = 60.0 * 0.65;
    /** The wheel on screen turns at exactly the RPM it displays. */
    private static final double DEGREES_PER_MPS = RPM_PER_MPS * 6.0;
    /** Full scale of the RPM ring round the tank. */
    private static final float RING_MAX_RPM = 220f;
    /** The wind-down shared with the speed gauge and the games' boat. See {@link Coast}. */
    private final Coast coast = new Coast(BoatSpeedModel.COAST_BASE_S, BoatSpeedModel.COAST_PER_MPS_S);
    private boolean paddleTurning = true;

    private static final Typeface FIGURES = Typeface.create("sans-serif-condensed", Typeface.BOLD);
    private static final int TEAL = Color.parseColor("#35D0BA");
    private static final int BLUE = Color.parseColor("#6F8CFF");

    private final Paint waterPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ringPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint labelPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint valuePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bakePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint blitPaint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final Paint wheelPaint = new Paint(Paint.FILTER_BITMAP_FLAG);
    private final RectF oval = new RectF();

    /** Metres per second the water is moving, as last reported. */
    private double targetSpeed;
    /** False once pulses stop: the drive has ended even though 14A still reports its average. */
    private boolean driving;
    /** What the wheel is actually doing: coasts down on its own when reports stop. */
    private double shownSpeed;
    private float angleDeg;
    private long lastFrameMs;
    private long lastUpdateMs;

    /* ---------- the look ---------- */
    private GaugeDrive drive;
    private int seenCatches;
    private float flash = 99f;
    private Bitmap tank;
    private Bitmap impeller;
    private float cx;
    private float cy;
    private float wheelR;
    private boolean sideBySide;
    private float textX;
    private float valueY;
    private float captionY;
    private final String[] rpmText = new String[400];

    PaddleView(Context context) {
        super(context);
        waterPaint.setStyle(Paint.Style.STROKE);
        waterPaint.setStrokeCap(Paint.Cap.ROUND);
        ringPaint.setStyle(Paint.Style.STROKE);
        ringPaint.setStrokeCap(Paint.Cap.BUTT);
        labelPaint.setColor(Color.parseColor("#8D9BB0"));
        labelPaint.setFakeBoldText(true);
        labelPaint.setLetterSpacing(0.2f);
        labelPaint.setTextAlign(Paint.Align.CENTER);
        valuePaint.setColor(Color.parseColor("#EEF3FA"));
        valuePaint.setTypeface(FIGURES);
        valuePaint.setTextAlign(Paint.Align.CENTER);
    }

    /** Churns with the drive and flashes at each catch. Visual only. */
    void setDrive(GaugeDrive drive) {
        this.drive = drive;
    }

    /**
     * @param metresPerSecond speed from address 14A
     * @param flywheelMoving  pulses arriving right now. 14A is only polled every ~1.5s, so the
     *                        pulse stream is what makes the wheel react the moment you pull.
     */
    void setDrag(double k) {
        coast.setDrag((float) k);
    }

    /** Pulses still arriving. Once they stop, the rest of the coast finishes promptly. */
    void setPaddleTurning(boolean turning) {
        this.paddleTurning = turning;
    }

    void setSpeed(double metresPerSecond, boolean driving) {
        double speed = Math.max(0, metresPerSecond);
        if (driving && speed < MOVING_FLOOR) {
            speed = MOVING_FLOOR;
        }
        this.targetSpeed = speed;
        this.driving = driving;
        this.lastUpdateMs = System.currentTimeMillis();
        postInvalidateOnAnimation();
    }

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        sideBySide = w >= h * 1.55f;
        if (sideBySide) {
            wheelR = Math.max(dp(10f), h / 2f - dp(4f));
            cx = wheelR + dp(4f);
            cy = h / 2f;
            textX = (cx + wheelR + w) / 2f + dp(2f);
            valueY = cy + dp(8f);
            captionY = cy + dp(30f);
        } else {
            wheelR = Math.max(dp(10f), Math.min(w / 2f, (h - dp(46f)) / 2f) - dp(4f));
            cx = w / 2f;
            cy = wheelR + dp(4f);
            textX = cx;
            valueY = h - dp(20f);
            captionY = h - dp(3f);
        }
        if (tank != null) {
            tank.recycle();
            tank = null;
        }
        if (impeller != null) {
            impeller.recycle();
            impeller = null;
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth();
        float h = getHeight();
        float radius = wheelR;
        if (radius <= 0 || w <= 0 || h <= 0) {
            return;
        }

        long now = System.currentTimeMillis();
        float dt = lastFrameMs > 0 ? Math.min(0.1f, (now - lastFrameMs) / 1000f) : 0f;
        lastFrameMs = now;

        // Water carries its own momentum. Track new readings quickly, but once reports stop -
        // a stalled poll, or the rower simply at rest - coast down instead of freezing.
        boolean stale = lastUpdateMs == 0 || now - lastUpdateMs > 1500;
        boolean coasting = stale || !driving;
        double aim = coasting ? 0 : targetSpeed;
        double paddle = drive != null ? drive.speed() : Double.NaN;
        if (!Double.isNaN(paddle)) {
            // The real paddle, this frame (3.37).
            coast.cancel();
            shownSpeed += (paddle - shownSpeed) * Math.min(1.0, dt / 0.06);
        } else if (coasting) {
            // Drive has stopped: hold, ease off, land on zero. See Coast.
            shownSpeed = coast.step((float) shownSpeed, dt, !paddleTurning);
        } else {
            coast.cancel();
            if (aim >= shownSpeed) {
                // Readings land about once a second, so climbing too fast produces a staircase:
                // jump, hold, jump. A gentler attack glides between them while still feeling live.
                shownSpeed += (aim - shownSpeed) * Math.min(1.0, 4.5 * dt);
            } else {
                // Never fall quicker than a coast would, whatever the monitor suddenly reports.
                shownSpeed = coast.fallToward((float) shownSpeed, (float) aim, dt);
            }
        }
        if (shownSpeed < 0.02) {
            shownSpeed = 0;
        }

        if (dt > 0 && shownSpeed > 0) {
            // ~55 deg/s per m/s: fast enough to read as motion, slow enough not to strobe.
            angleDeg = (float) ((angleDeg + shownSpeed * DEGREES_PER_MPS * dt) % 360);
        }

        // ---- the look: reads shownSpeed and angleDeg, never writes them ----
        if (tank == null || impeller == null) {
            bake();
        }
        float level = drive != null ? drive.level() : 0f;
        if (drive != null && drive.catches() != seenCatches) {
            seenCatches = drive.catches();
            flash = 0f;
        }
        flash += dt;

        float intensity = (float) Math.min(1.0, shownSpeed / 4.5);
        Fx.glow(canvas, cx, cy, radius * 1.35f, withAlpha(TEAL, 14 + (int) (40 * intensity + 36 * level)));

        canvas.drawBitmap(tank, cx - tank.getWidth() / 2f, cy - tank.getHeight() / 2f, blitPaint);

        // Water swirl: arcs that thicken and brighten as the flywheel speeds up, hotter on the drive.
        float churn = Math.min(1f, intensity + 0.35f * level);
        if (churn > 0.02f) {
            waterPaint.setColor(BLUE);
            for (int i = 0; i < 3; i++) {
                float rr = radius * (0.50f + i * 0.13f);
                waterPaint.setStrokeWidth(dp(1.5f + 3f * churn));
                waterPaint.setAlpha((int) ((40 + 150 * churn) * (1f - i * 0.18f)));
                oval.set(cx - rr, cy - rr, cx + rr, cy + rr);
                canvas.drawArc(oval, angleDeg * (1.4f + i * 0.3f) + i * 120f, 50f + 60f * churn, false, waterPaint);
            }
        }

        // The impeller, with two trailing copies at speed: a motion trail, not a different spin.
        float half = impeller.getWidth() / 2f;
        float degPerSec = (float) (shownSpeed * DEGREES_PER_MPS);
        if (intensity > 0.12f) {
            for (int k = 2; k >= 1; k--) {
                // A few degrees behind each blade: reads as blur, not as extra blades.
                float lag = Math.min(6f * k, degPerSec * 0.012f * k);
                wheelPaint.setAlpha((int) ((k == 1 ? 80 : 40) * intensity));
                canvas.save();
                canvas.rotate(angleDeg - lag, cx, cy);
                canvas.drawBitmap(impeller, cx - half, cy - half, wheelPaint);
                canvas.restore();
            }
        }
        wheelPaint.setAlpha(170 + (int) (85 * intensity));
        canvas.save();
        canvas.rotate(angleDeg, cx, cy);
        canvas.drawBitmap(impeller, cx - half, cy - half, wheelPaint);
        canvas.restore();

        // RPM ring round the rim, filling clockwise from the top.
        int rpm = shownSpeed > 0.02 ? (int) Math.round(shownSpeed * RPM_PER_MPS) : -1;
        float ringR = radius - dp(3f);
        float share = Math.max(0f, Math.min(1f, rpm / RING_MAX_RPM));
        if (share > 0.004f) {
            oval.set(cx - ringR, cy - ringR, cx + ringR, cy + ringR);
            ringPaint.setStrokeWidth(dp(4f) + dp(2f) * level);
            ringPaint.setColor(TEAL);
            canvas.drawArc(oval, -90f, 360f * share, false, ringPaint);
            double a = Math.toRadians(-90f + 360f * share);
            Fx.glow(canvas, cx + (float) Math.cos(a) * ringR, cy + (float) Math.sin(a) * ringR,
                    dp(9f) + dp(8f) * level, withAlpha(TEAL, 120 + (int) (110 * level)));
        }

        // The rim flashes at each catch.
        if (flash < 0.55f) {
            float t = flash / 0.55f;
            ringPaint.setColor(withAlpha(0xFFE6EDF7, (int) (170 * (1f - t) * (1f - t))));
            ringPaint.setStrokeWidth(dp(2f) * (1f - t) + dp(1f));
            float fr = radius + dp(2f) + dp(10f) * t;
            canvas.drawCircle(cx, cy, fr, ringPaint);
        }

        valuePaint.setTextSize(sideBySide ? Math.min(dp(40f), Math.max(dp(26f), radius * 0.55f)) : dp(24f));
        labelPaint.setTextSize(dp(13f));
        canvas.drawText(rpmString(rpm), textX, valueY, valuePaint);
        canvas.drawText("RPM", textX, captionY, labelPaint);

        // Keep animating while the wheel still carries speed, so the coast-down is visible.
        if (shownSpeed > 0 || level > 0f || flash < 0.55f) {
            postInvalidateOnAnimation();
        }
    }

    private String rpmString(int rpm) {
        if (rpm < 0) {
            return "--";
        }
        if (rpm >= rpmText.length) {
            return String.valueOf(rpm);
        }
        String s = rpmText[rpm];
        if (s == null) {
            s = String.valueOf(rpm);
            rpmText[rpm] = s;
        }
        return s;
    }

    /** The tank and the impeller, once per size. */
    private void bake() {
        float radius = wheelR;
        int size = (int) Math.ceil(radius * 2f + dp(4f));
        float c = size / 2f;

        tank = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas t = new Canvas(tank);
        bakePaint.setStyle(Paint.Style.FILL);
        bakePaint.setColor(0xFFFFFFFF);
        bakePaint.setShader(new RadialGradient(c, c - radius * 0.25f, radius * 1.1f,
                new int[]{Color.parseColor("#123447"), Color.parseColor("#0B1F2C"), Color.parseColor("#070F17")},
                new float[]{0f, 0.6f, 1f}, Shader.TileMode.CLAMP));
        t.drawCircle(c, c, radius - dp(1f), bakePaint);
        bakePaint.setShader(null);
        // RPM ring track and the tank's rim.
        bakePaint.setStyle(Paint.Style.STROKE);
        bakePaint.setStrokeWidth(dp(4f));
        bakePaint.setColor(Color.parseColor("#17212E"));
        t.drawCircle(c, c, radius - dp(3f), bakePaint);
        bakePaint.setStrokeWidth(dp(1.2f));
        bakePaint.setColor(Color.parseColor("#2C3A4E"));
        t.drawCircle(c, c, radius - dp(0.6f), bakePaint);
        t.drawCircle(c, c, radius - dp(5.6f), bakePaint);
        // Scale marks every 20 rpm inside the ring.
        bakePaint.setColor(Color.parseColor("#33445A"));
        bakePaint.setStrokeWidth(dp(1.2f));
        for (int i = 0; i < 11; i++) {
            double a = Math.toRadians(-90 + 360.0 * i * 20.0 / RING_MAX_RPM);
            float r0 = radius - dp(7f);
            float r1 = radius - dp(i % 5 == 0 ? 13f : 10f);
            t.drawLine(c + (float) Math.cos(a) * r0, c + (float) Math.sin(a) * r0,
                    c + (float) Math.cos(a) * r1, c + (float) Math.sin(a) * r1, bakePaint);
        }

        impeller = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas p = new Canvas(impeller);
        float inner = radius * 0.24f;
        float outer = radius * 0.80f;
        float bw = Math.max(dp(5f), radius * 0.15f);
        bakePaint.setStyle(Paint.Style.FILL);
        // One blade lying along +x, then rotated round for each of the eight: lit on one face.
        Shader blade = new LinearGradient(0, -bw / 2f, 0, bw / 2f,
                new int[]{Color.parseColor("#8FF0E2"), TEAL, Color.parseColor("#17695E")},
                new float[]{0f, 0.35f, 1f}, Shader.TileMode.CLAMP);
        for (int i = 0; i < BLADES; i++) {
            p.save();
            p.translate(c, c);
            p.rotate(i * 360f / BLADES);
            bakePaint.setColor(0xFFFFFFFF);
            bakePaint.setShader(blade);
            oval.set(inner, -bw / 2f, outer, bw / 2f);
            p.drawRoundRect(oval, bw * 0.35f, bw * 0.35f, bakePaint);
            bakePaint.setShader(null);
            // The blade's tip edge, catching the light.
            bakePaint.setColor(Color.parseColor("#C8FFF6"));
            oval.set(outer - dp(2.5f), -bw / 2f + dp(1f), outer - dp(0.5f), bw / 2f - dp(1f));
            p.drawRect(oval, bakePaint);
            p.restore();
        }
        // Hub: a turned-metal boss with bolt heads.
        bakePaint.setColor(0xFFFFFFFF);
        bakePaint.setShader(new RadialGradient(c - inner * 0.3f, c - inner * 0.35f, inner * 1.3f,
                Color.parseColor("#D8E2EE"), Color.parseColor("#4E5C6E"), Shader.TileMode.CLAMP));
        p.drawCircle(c, c, inner, bakePaint);
        bakePaint.setShader(null);
        bakePaint.setColor(Color.parseColor("#2B3646"));
        for (int i = 0; i < 6; i++) {
            double a = Math.toRadians(i * 60.0);
            p.drawCircle(c + (float) Math.cos(a) * inner * 0.6f, c + (float) Math.sin(a) * inner * 0.6f,
                    Math.max(dp(1.2f), inner * 0.11f), bakePaint);
        }
        bakePaint.setColor(TEAL);
        p.drawCircle(c, c, inner * 0.28f, bakePaint);
    }

    private static int withAlpha(int color, int alpha) {
        return (Math.max(0, Math.min(255, alpha)) << 24) | (color & 0x00FFFFFF);
    }

    private float dp(float value) {
        return value * getResources().getDisplayMetrics().density;
    }
}

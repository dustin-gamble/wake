package com.codex.waterrowerdiagnostic;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Shader;
import android.view.View;

/**
 * The shape of each stroke, from the pulse meter: the last four drives overlaid, newest brightest.
 * Per-stroke power moved to its own full-width strip ({@link GaugePowerStripView}) and the
 * drive-to-recovery ratio to its own dial ({@link GaugeRatioDialView}), so the shapes get the height.
 *
 * <p>Drives are stretched to the same width so their shapes compare directly - a stroke whose
 * peak arrives late, or that dumps speed at the finish, stands out against the ones before it.
 *
 * <p><b>Look (3.30).</b> Each new drive draws itself in from catch to finish over a third of a
 * second, a lit pen at its head, with a soft fill under it; its peak gets a dot. The older drives
 * fade back behind it. This view is also the one gauge handed every pulse-meter reading, so it
 * feeds the shared {@link GaugeDrive} that makes the dials and the wheel react to the stroke.
 */
final class StrokeShapeView extends View {

    private static final int SHAPES = 4;
    private static final float REVEAL_S = 0.35f;

    private final PulseMeter.Stroke[] shapes = new PulseMeter.Stroke[SHAPES];
    private int shapeCount;
    private PulseMeter.Stroke lastSeen;

    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dot = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint base = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final Path fillPath = new Path();
    private final int accent = Color.parseColor("#35D0BA");
    private Shader fillShader;
    private float fillShaderH = -1f;

    private GaugeDrive drive;
    private float reveal = 1f;
    private long lastFrameMs;
    /** Built once per stroke, not per frame. */
    private String caption = "";

    StrokeShapeView(Context context) {
        super(context);
        line.setStyle(Paint.Style.STROKE);
        line.setStrokeJoin(Paint.Join.ROUND);
        line.setStrokeCap(Paint.Cap.ROUND);
        fill.setStyle(Paint.Style.FILL);
        fill.setColor(0xFFFFFFFF);   // a shader draws at the paint's alpha
        dot.setStyle(Paint.Style.FILL);
        base.setColor(Color.parseColor("#2A3546"));
        text.setColor(Color.parseColor("#8D9BB0"));
    }

    /** The shared drive signal this view feeds from every reading. */
    void setDrive(GaugeDrive drive) {
        this.drive = drive;
    }

    void update(PulseMeter.Reading reading) {
        if (drive != null) {
            drive.feed(reading.paddleRate);
        }
        PulseMeter.Stroke s = reading.lastStroke;
        if (s == null || s == lastSeen) {
            return;
        }
        lastSeen = s;
        System.arraycopy(shapes, 0, shapes, 1, SHAPES - 1);
        shapes[0] = s;
        shapeCount = Math.min(SHAPES, shapeCount + 1);
        caption = Double.isNaN(s.driveLengthM) || s.driveLengthM <= 0
                ? String.format(java.util.Locale.US, "drive %.1f s", s.driveSeconds)
                : String.format(java.util.Locale.US, "drive %.1f s  ·  %.2f m", s.driveSeconds, s.driveLengthM);
        reveal = 0f;
        lastFrameMs = 0;
        postInvalidateOnAnimation();
    }

    private float dp(float v) {
        return v * getResources().getDisplayMetrics().density;
    }

    @Override
    protected void onDraw(Canvas c) {
        super.onDraw(c);
        float w = getWidth();
        float h = getHeight();
        if (w <= 0 || h <= 0) {
            return;
        }
        long now = System.currentTimeMillis();
        float dt = lastFrameMs > 0 ? Math.min(0.1f, (now - lastFrameMs) / 1000f) : 0f;
        lastFrameMs = now;
        reveal = Math.min(1f, reveal + dt / REVEAL_S);

        text.setTextSize(dp(13f));
        float shapeBottom = h - dp(20f);
        c.drawLine(0, shapeBottom, w, shapeBottom, base);
        if (shapeCount == 0) {
            c.drawText("Take a few strokes", dp(4f), shapeBottom / 2f, text);
            return;
        }
        float max = 1f;
        for (int i = 0; i < shapeCount; i++) {
            for (float v : shapes[i].driveRates) {
                max = Math.max(max, v);
            }
        }
        float top = dp(8f);
        for (int i = shapeCount - 1; i >= 1; i--) {
            float[] r = shapes[i].driveRates;
            if (r.length < 2) {
                continue;
            }
            path.rewind();
            for (int k = 0; k < r.length; k++) {
                float x = w * k / (r.length - 1f);
                float y = shapeBottom - (shapeBottom - top) * r[k] / max;
                if (k == 0) {
                    path.moveTo(x, y);
                } else {
                    path.lineTo(x, y);
                }
            }
            line.setColor(accent);
            line.setAlpha(120 - i * 28);
            line.setStrokeWidth(dp(1.8f));
            c.drawPath(path, line);
        }

        // The newest drive, drawn in from the catch with a lit pen at its head.
        float[] r = shapes[0].driveRates;
        if (r.length >= 2) {
            float ease = 1f - (1f - reveal) * (1f - reveal);
            float upto = ease * (r.length - 1);
            int whole = (int) Math.floor(upto);
            path.rewind();
            fillPath.rewind();
            float headX = 0f;
            float headY = shapeBottom;
            float peakX = 0f;
            float peakY = shapeBottom;
            for (int k = 0; k <= Math.min(whole + 1, r.length - 1); k++) {
                float x;
                float y;
                if (k <= whole) {
                    x = w * k / (r.length - 1f);
                    y = shapeBottom - (shapeBottom - top) * r[k] / max;
                } else {
                    float f = upto - whole;
                    float v = r[whole] + (r[k] - r[whole]) * f;
                    x = w * (whole + f) / (r.length - 1f);
                    y = shapeBottom - (shapeBottom - top) * v / max;
                }
                if (k == 0) {
                    path.moveTo(x, y);
                    fillPath.moveTo(x, shapeBottom);
                    fillPath.lineTo(x, y);
                } else {
                    path.lineTo(x, y);
                    fillPath.lineTo(x, y);
                }
                headX = x;
                headY = y;
                if (y < peakY) {
                    peakY = y;
                    peakX = x;
                }
            }
            fillPath.lineTo(headX, shapeBottom);
            fillPath.close();
            if (fillShaderH != shapeBottom) {
                fillShader = new LinearGradient(0, top, 0, shapeBottom,
                        (accent & 0x00FFFFFF) | 0x66000000, accent & 0x00FFFFFF, Shader.TileMode.CLAMP);
                fillShaderH = shapeBottom;
            }
            fill.setColor(0xFFFFFFFF);
            fill.setShader(fillShader);
            c.drawPath(fillPath, fill);
            fill.setShader(null);
            line.setColor(accent);
            line.setAlpha(255);
            line.setStrokeWidth(dp(3f));
            c.drawPath(path, line);
            if (reveal < 1f) {
                Fx.glow(c, headX, headY, dp(18f), 0xC0B8FFF4);
                dot.setColor(0xFFFFFFFF);
                c.drawCircle(headX, headY, dp(3.5f), dot);
            } else {
                // The drive's peak: where the handle was moving fastest.
                dot.setColor(0xFFFFFFFF);
                c.drawCircle(peakX, peakY, dp(4f), dot);
                dot.setColor(accent);
                c.drawCircle(peakX, peakY, dp(2.2f), dot);
            }
        }
        c.drawText(caption, dp(4f), shapeBottom + dp(16f), text);

        if (reveal < 1f) {
            postInvalidateOnAnimation();
        }
    }
}

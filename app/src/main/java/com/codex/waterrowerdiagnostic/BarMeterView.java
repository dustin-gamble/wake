package com.codex.waterrowerdiagnostic;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapShader;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Shader;
import android.os.SystemClock;
import android.view.View;

/**
 * Labelled horizontal bar that eases toward its target so live values do not jitter.
 *
 * <p><b>Look (3.30).</b> A segmented light bar. The segments are one tiny alpha-only stripe bitmap
 * used as a repeating shader and tinted by the paint colour, so the whole bar - dim track and lit
 * part - is two rectangle draws however many segments it has. A bright edge rides the end of the
 * lit part, and a peak tick is pushed out by the bar and then falls back under gravity, so it is
 * always moving and never parks on an old value.
 */
final class BarMeterView extends View {

    private final Paint trackPaint = new Paint();
    private final Paint barPaint = new Paint();
    private final Paint peakPaint = new Paint();
    private final Paint labelPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint valuePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final int color;

    private String label = "";
    private String valueText = "0";
    private float target;
    private float shown;
    private float scaleMax = 100f;

    private Bitmap stripes;
    private BitmapShader stripeShader;
    private float peak;
    private float peakVel;
    private long lastFrameMs;
    private GaugeDrive drive;

    BarMeterView(Context context, String label, int color, float scaleMax) {
        super(context);
        this.label = label;
        this.scaleMax = scaleMax;
        this.color = color;

        trackPaint.setColor(Color.parseColor("#1C2533"));
        barPaint.setColor(color);
        peakPaint.setColor(Color.parseColor("#F4F7FB"));
        labelPaint.setColor(Color.parseColor("#8D9BB0"));
        labelPaint.setTextSize(dp(13f));
        labelPaint.setFakeBoldText(true);
        labelPaint.setLetterSpacing(0.14f);
        valuePaint.setColor(Color.parseColor("#E6EDF7"));
        valuePaint.setTextSize(dp(18f));
        valuePaint.setFakeBoldText(true);

        // Segment 5 px lit, 2 px dark, repeated. Alpha only: the paint's colour fills it.
        int seg = Math.max(3, Math.round(dp(5f)));
        int gap = Math.max(1, Math.round(dp(2f)));
        int[] px = new int[seg + gap];
        for (int i = 0; i < seg; i++) {
            px[i] = 0xFF000000;
        }
        stripes = Bitmap.createBitmap(seg + gap, 1, Bitmap.Config.ALPHA_8);
        stripes.setPixels(px, 0, seg + gap, 0, 0, seg + gap, 1);
        stripeShader = new BitmapShader(stripes, Shader.TileMode.REPEAT, Shader.TileMode.REPEAT);
        // The paint colour tints an alpha-only shader - set the colour, then the shader.
        trackPaint.setShader(stripeShader);
        barPaint.setShader(stripeShader);
    }

    /** Brightens the bar's leading edge while a stroke is being pulled. Visual only. */
    void setDrive(GaugeDrive drive) {
        this.drive = drive;
    }

    void setValue(float value, String text) {
        this.valueText = text;
        // Auto-range upward so a hard effort does not clip off the end of the bar.
        if (value > scaleMax) {
            scaleMax = value * 1.15f;
        }
        target = Math.max(0f, Math.min(1f, value / scaleMax));
        postInvalidateOnAnimation();
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        setMeasuredDimension(
                resolveSize((int) dp(200f), widthMeasureSpec),
                resolveSize((int) dp(44f), heightMeasureSpec));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth();
        float h = getHeight();
        float barH = dp(12f);
        float barY = h - barH;
        long now = SystemClock.uptimeMillis();
        float dt = lastFrameMs > 0 ? Math.min(0.1f, (now - lastFrameMs) / 1000f) : 0f;
        lastFrameMs = now;

        canvas.drawText(label, 0, dp(15f), labelPaint);
        canvas.drawText(valueText, w - valuePaint.measureText(valueText), dp(17f), valuePaint);

        trackPaint.setColor(Color.argb(255, 0x1C, 0x25, 0x33));
        canvas.drawRect(0, barY, w, barY + barH, trackPaint);

        // Ease toward the target, repainting until it settles.
        shown += (target - shown) * 0.25f;
        boolean settling = Math.abs(target - shown) >= 0.002f;
        if (!settling) {
            shown = target;
        }

        // The peak tick: pushed out by the bar, then falling - never held.
        if (shown >= peak) {
            peak = shown;
            peakVel = 0f;
        } else {
            peakVel += 0.35f * dt;
            peak = Math.max(shown, peak - peakVel * dt);
        }

        float level = drive != null ? drive.level() : 0f;
        if (shown > 0f) {
            float end = Math.max(dp(3f), w * shown);
            barPaint.setColor(color);
            canvas.drawRect(0, barY, end, barY + barH, barPaint);
            Fx.glow(canvas, end, barY + barH / 2f, dp(14f) + dp(10f) * level,
                    (color & 0x00FFFFFF) | ((110 + (int) (120 * level)) << 24));
        }
        if (peak - shown > 0.006f) {
            float px = w * peak;
            canvas.drawRect(px - dp(1.5f), barY - dp(3f), px + dp(1.5f), barY + barH + dp(1f), peakPaint);
        }

        if (settling || peak - shown > 0.0005f || level > 0f) {
            postInvalidateOnAnimation();
        }
    }

    private float dp(float value) {
        return value * getResources().getDisplayMetrics().density;
    }
}

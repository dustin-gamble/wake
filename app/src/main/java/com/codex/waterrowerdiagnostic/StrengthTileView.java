package com.codex.waterrowerdiagnostic;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.view.View;

/**
 * The home screen's STRONGER tile: one big figure readable from the seat ("+7%"), what it is
 * ("POWER"), and the evidence under it ("129 -> 138 W since Sep"). Tap opens the STRONGER screen.
 * The words come from {@link StrengthStats.Result}; nothing is allocated in {@link #onDraw}.
 */
final class StrengthTileView extends View {

    private static final int SURFACE_ALT = 0xFF161D2B;
    private static final int TEXT = 0xFFE6EDF7;
    private static final int DIM = 0xFF8D9BB0;
    private static final int ACCENT = 0xFF35D0BA;
    private static final int BLUE = 0xFF6F8CFF;
    private static final int WARN = 0xFFF0B132;

    private String big = "";
    private String label = "STRONGER";
    private String sub = "";
    private int bigColour = BLUE;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();

    StrengthTileView(Context context) {
        super(context);
        setContentDescription("Stronger - your typical power over time");
    }

    void set(StrengthStats.Result r) {
        if (r == null) {
            return;
        }
        big = r.big;
        sub = r.sub;
        switch (r.state) {
            case COMPARED:
                label = r.label;
                bigColour = r.verdict == StrengthStats.Verdict.UP ? ACCENT
                        : r.verdict == StrengthStats.Verdict.DOWN ? WARN : TEXT;
                break;
            default:
                label = r.label;
                bigColour = BLUE;
                break;
        }
        invalidate();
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
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(SURFACE_ALT);
        rect.set(0, 0, w, h);
        c.drawRoundRect(rect, dp(6), dp(6), paint);
        // A strip down the left edge in the verdict's colour, like a status light.
        paint.setColor(bigColour);
        rect.set(0, 0, dp(4), h);
        c.drawRect(rect, paint);

        float x = dp(14);
        float baseline = h / 2f + dp(11);
        paint.setTypeface(Typeface.DEFAULT_BOLD);
        float bigSize = Math.min(dp(32), h * 0.56f);
        paint.setTextSize(bigSize);
        float bigW = paint.measureText(big);
        float maxBig = w * 0.45f;
        if (bigW > maxBig) {
            paint.setTextSize(bigSize * maxBig / bigW);
            bigW = maxBig;
        }
        paint.setColor(bigColour);
        c.drawText(big, x, baseline, paint);

        float tx = x + bigW + dp(12);
        float room = w - tx - dp(10);
        fit(label, room, dp(15));
        paint.setColor(TEXT);
        c.drawText(label, tx, h / 2f - dp(4), paint);
        paint.setTypeface(Typeface.DEFAULT);
        fit(sub, room, dp(14));
        paint.setColor(DIM);
        c.drawText(sub, tx, h / 2f + dp(16), paint);
    }

    private void fit(String text, float width, float size) {
        paint.setTextSize(size);
        float tw = paint.measureText(text);
        if (tw > width && tw > 0) {
            paint.setTextSize(size * width / tw);
        }
    }
}

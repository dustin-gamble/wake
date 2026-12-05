package com.codex.waterrowerdiagnostic;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.view.View;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.Locale;
import java.util.TimeZone;

/**
 * STRONGER: is the rower's typical power going up? The headline comparison, a dot per counted row
 * (sized by minutes) with a smoothed trend and the two windows shaded, minutes per week, pace, best
 * four minutes, and the rule that produced every number - so an engineer can check it.
 *
 * <p>All maths is in {@link StrengthStats}; this only draws. Every string and coordinate is built in
 * {@link #setResult} / {@link #onSizeChanged}, so {@link #onDraw} allocates nothing. It is a static
 * picture: no frame loop.
 */
final class StrengthView extends View {

    private static final int SURFACE = 0xFF111722;
    private static final int SURFACE_ALT = 0xFF161D2B;
    private static final int LINE = 0xFF212B3B;
    private static final int TEXT = 0xFFE6EDF7;
    private static final int DIM = 0xFF8D9BB0;
    private static final int FAINT = 0xFF5D6B80;
    private static final int ACCENT = 0xFF35D0BA;
    private static final int BLUE = 0xFF6F8CFF;
    private static final int WARN = 0xFFF0B132;

    private StrengthStats.Result result;
    private TimeZone zone = TimeZone.getDefault();
    private boolean sample;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dash = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final Path trend = new Path();

    // ---- strings, built in setResult
    private String bigText = "";
    private int bigColour = TEXT;
    private String fromTo = "";
    private String ranges = "";
    private String verdict = "";
    private final String[] tileCaption = new String[3];
    private final String[] tileValue = new String[3];
    private final String[] tileSub = new String[3];
    private static final String RULES = "How this is counted: rows of 3+ minutes, weighted by minutes. Typical power is the "
            + "minutes-weighted median of each row's average watts. Baseline is your first 30 days, recent your last 30. "
            + "A change is shown only when each side has 3+ rows and 30+ minutes; within 2% either way reads as holding. "
            + "Demo-rower rows never count.";
    private final String[] weekLabel = new String[StrengthStats.WEEKS];
    private final String[] weekValue = new String[StrengthStats.WEEKS];

    // ---- layout, built in layout()
    private final ArrayList<String> verdictLines = new ArrayList<>();
    private final ArrayList<String> ruleLines = new ArrayList<>();
    private float pad;
    private float bandTop;
    private float bandBottom;
    private float verdictTop;
    private float chartsTop;
    private float chartsBottom;
    private float rulesTop;
    private final RectF plot = new RectF();
    private final RectF bars = new RectF();
    private long xFrom;
    private long xTo;
    private float yMin;
    private float yMax;
    private float[] dotX = new float[0];
    private float[] dotY = new float[0];
    private float[] dotR = new float[0];
    private final float[] gridY = new float[5];
    private final String[] gridLabel = new String[5];
    private int gridCount;
    private final float[] monthX = new float[40];
    private final String[] monthLabel = new String[40];
    private int monthCount;
    private float baseX0;
    private float baseX1;
    private float recentX0;
    private float recentX1;
    private float baseY;
    private float recentY;
    private float barMax;
    private final String[] barGridLabel = new String[3];
    private boolean laidOut;

    StrengthView(Context context) {
        super(context);
        dash.setStyle(Paint.Style.STROKE);
        dash.setPathEffect(new DashPathEffect(new float[]{dp(10), dp(7)}, 0));
        for (int i = 0; i < 3; i++) {
            tileCaption[i] = "";
            tileValue[i] = "";
            tileSub[i] = "";
        }
        for (int i = 0; i < StrengthStats.WEEKS; i++) {
            weekLabel[i] = "";
            weekValue[i] = "";
        }
    }

    /**
     * @param sample true when the result was computed from generated rows for a layout preview, so
     *               the screen says so in large type.
     */
    void setResult(StrengthStats.Result r, TimeZone zone, boolean sample) {
        this.result = r;
        this.zone = zone == null ? TimeZone.getDefault() : zone;
        this.sample = sample;
        buildStrings();
        laidOut = false;
        if (getWidth() > 0) {
            layout(getWidth(), getHeight());
        }
        invalidate();
    }

    private float dp(float v) {
        return v * getResources().getDisplayMetrics().density;
    }

    private float sp(float v) {
        return v * getResources().getDisplayMetrics().scaledDensity;
    }

    // ------------------------------------------------------------------ strings

    private void buildStrings() {
        StrengthStats.Result r = result;
        if (r == null) {
            return;
        }
        StrengthStats.Window b = r.baseline;
        StrengthStats.Window n = r.recent;
        verdict = StrengthStats.verdictLine(r, zone);
        switch (r.state) {
            case COMPARED:
                if (r.verdict == StrengthStats.Verdict.FLAT) {
                    bigText = "HOLDING";
                    bigColour = TEXT;
                } else {
                    bigText = StrengthStats.signedPercent(r.changePercent);
                    bigColour = r.verdict == StrengthStats.Verdict.UP ? ACCENT : WARN;
                }
                fromTo = Math.round(b.typicalWatts) + " W  →  " + Math.round(n.typicalWatts) + " W";
                ranges = span(b) + "   vs   " + span(n);
                tileCaption[0] = "PACE";
                tileValue[0] = StrengthStats.formatSplit(b.typicalSplit) + " → " + StrengthStats.formatSplit(n.typicalSplit);
                tileSub[0] = "/500  ·  " + paceChange(r.paceChangeSeconds);
                tileCaption[1] = "BEST 4 MIN";
                tileValue[1] = b.best4 > 0 && n.best4 > 0
                        ? Math.round(b.best4) + " → " + Math.round(n.best4) + " W"
                        : r.bestEver4 > 0 ? Math.round(r.bestEver4) + " W" : "--";
                tileSub[1] = r.bestEver4 > 0
                        ? "best ever " + Math.round(r.bestEver4) + " W, " + StrengthStats.dayLabel(r.bestEver4At, zone)
                        : "needs a 4-minute row";
                break;
            case WAITING_FOR_RECENT:
                bigText = Math.round(b.typicalWatts) + " W";
                bigColour = BLUE;
                fromTo = "BASELINE SET";
                ranges = span(b) + "   ·   " + b.sessions + " rows, " + Math.round(b.minutes) + " min";
                baselineTiles(r, b);
                break;
            default:
                bigText = r.sessionsNeeded > 0 ? r.sessionsNeeded + " MORE"
                        : Math.round(Math.ceil(r.minutesNeeded)) + " MIN";
                bigColour = BLUE;
                fromTo = r.sessionsNeeded > 0
                        ? (r.sessionsNeeded == 1 ? "ROW TO YOUR BASELINE" : "ROWS TO YOUR BASELINE")
                        : "MORE ROWING TO YOUR BASELINE";
                ranges = b.sessions == 0 ? "Rows of 3+ minutes count. None yet."
                        : "So far: " + b.sessions + (b.sessions == 1 ? " row, " : " rows, ")
                        + Math.round(b.minutes) + " min, " + Math.round(b.typicalWatts) + " W typical";
                baselineTiles(r, b);
                break;
        }
        tileCaption[2] = "ROWING";
        tileValue[2] = Math.round(r.allMinutes) + " min";
        tileSub[2] = r.countedSessions + (r.countedSessions == 1 ? " row counts" : " rows count")
                + (r.shortSessions > 0 ? "  ·  " + r.shortSessions + " under 3 min" : "");

        float max = 0f;
        for (int i = 0; i < StrengthStats.WEEKS; i++) {
            weekLabel[i] = StrengthStats.dayLabel(r.weekStart[i], zone);
            float m = r.weekMinutes[i];
            weekValue[i] = m >= 0.5f ? String.valueOf(Math.round(m)) : "";
            max = Math.max(max, m);
        }
        // Gridlines at whole half-hours: 30, 60, 90...
        barMax = Math.max(30f, (float) Math.ceil(max / 30f) * 30f);
        barGridLabel[0] = "0";
        barGridLabel[1] = String.valueOf(Math.round(barMax / 2f));
        barGridLabel[2] = String.valueOf(Math.round(barMax));
    }

    private void baselineTiles(StrengthStats.Result r, StrengthStats.Window b) {
        tileCaption[0] = "PACE";
        tileValue[0] = b.typicalSplit > 0 ? StrengthStats.formatSplit(b.typicalSplit) : "--:--";
        tileSub[0] = "/500  ·  typical so far";
        tileCaption[1] = "BEST 4 MIN";
        tileValue[1] = r.bestEver4 > 0 ? Math.round(r.bestEver4) + " W" : "--";
        tileSub[1] = r.bestEver4 > 0 ? StrengthStats.dayLabel(r.bestEver4At, zone)
                : "needs a 4-minute row";
    }

    private String span(StrengthStats.Window w) {
        if (w.sessions == 0) {
            return "";
        }
        String a = StrengthStats.dayLabel(w.from, zone);
        String b = StrengthStats.dayLabel(w.to, zone);
        return a.equals(b) ? a : a + " – " + b;
    }

    private static String paceChange(double seconds) {
        long s = Math.round(seconds);
        if (s == 0) {
            return "same pace";
        }
        return s > 0 ? s + " s faster" : (-s) + " s slower";
    }

    // ------------------------------------------------------------------ layout

    @Override
    protected void onSizeChanged(int w, int h, int oldw, int oldh) {
        super.onSizeChanged(w, h, oldw, oldh);
        layout(w, h);
    }

    private void layout(int w, int h) {
        StrengthStats.Result r = result;
        if (r == null || w <= 0 || h <= 0) {
            return;
        }
        pad = dp(18);
        bandTop = pad;
        bandBottom = bandTop + Math.max(sp(150), dp(170));

        paint.setTypeface(Typeface.DEFAULT);
        paint.setTextSize(sp(21));
        wrap(verdict, paint, w - 2 * pad, verdictLines, 2);
        verdictTop = bandBottom + dp(14);
        float verdictBottom = verdictTop + verdictLines.size() * sp(29);

        paint.setTextSize(sp(18));
        // Local builds float a camera button over the right edge; keep the text clear of it.
        float right = BuildConfig.SCREENSHOT_UPLOAD ? dp(60) : 0f;
        wrap(RULES, paint, w - 2 * pad - right, ruleLines, 3);
        rulesTop = h - pad - ruleLines.size() * sp(25);

        chartsTop = verdictBottom + dp(14);
        chartsBottom = rulesTop - dp(14);

        float split = pad + (w - 2 * pad) * 0.60f;
        float heading = sp(26) + dp(14);
        plot.set(pad + dp(64), chartsTop + heading, split - dp(20), chartsBottom - sp(18) - dp(14));
        bars.set(split + dp(20) + dp(56), chartsTop + heading, w - pad - right, chartsBottom - sp(18) - dp(14));

        layoutTrend(r);
        laidOut = true;
    }

    private void layoutTrend(StrengthStats.Result r) {
        int n = r.points;
        if (dotX.length < n) {
            dotX = new float[n];
            dotY = new float[n];
            dotR = new float[n];
        }
        trend.reset();
        gridCount = 0;
        monthCount = 0;
        if (n == 0) {
            return;
        }
        xFrom = r.pointAt[0] - 2 * StrengthStats.DAY_MS;
        xTo = Math.max(r.pointAt[n - 1], System.currentTimeMillis()) + 2 * StrengthStats.DAY_MS;
        if (xTo - xFrom < 14 * StrengthStats.DAY_MS) {
            xFrom = xTo - 14 * StrengthStats.DAY_MS;
        }
        float lo = Float.MAX_VALUE;
        float hi = -Float.MAX_VALUE;
        for (int i = 0; i < n; i++) {
            lo = Math.min(lo, Math.min(r.pointWatts[i], r.trendWatts[i]));
            hi = Math.max(hi, Math.max(r.pointWatts[i], r.trendWatts[i]));
        }
        float span = Math.max(20f, hi - lo);
        float step = span <= 40 ? 10f : span <= 100 ? 20f : span <= 200 ? 50f : 100f;
        yMin = (float) Math.floor((lo - span * 0.08f) / step) * step;
        yMax = (float) Math.ceil((hi + span * 0.08f) / step) * step;
        if (yMin < 0) {
            yMin = 0;
        }
        for (float v = yMin; v <= yMax + 0.01f && gridCount < gridY.length; v += step) {
            gridY[gridCount] = y(v);
            gridLabel[gridCount] = Math.round(v) + " W";
            gridCount++;
        }
        if (gridCount == gridY.length && yMax - yMin > step * (gridY.length - 1)) {
            // Too many steps for five lines: keep five evenly spread.
            for (int i = 0; i < gridY.length; i++) {
                float v = yMin + (yMax - yMin) * i / (gridY.length - 1);
                gridY[i] = y(v);
                gridLabel[i] = Math.round(v) + " W";
            }
        }

        float maxMinutes = 1f;
        for (int i = 0; i < n; i++) {
            maxMinutes = Math.max(maxMinutes, r.pointMinutes[i]);
        }
        for (int i = 0; i < n; i++) {
            dotX[i] = x(r.pointAt[i]);
            dotY[i] = y(r.pointWatts[i]);
            dotR[i] = dp(4) + dp(10) * (float) Math.sqrt(r.pointMinutes[i] / maxMinutes);
            float ty = y(r.trendWatts[i]);
            if (i == 0) {
                trend.moveTo(dotX[i], ty);
            } else {
                trend.lineTo(dotX[i], ty);
            }
        }

        // Month ticks on the first of each month; thinned so the labels never collide.
        Calendar cal = Calendar.getInstance(zone, Locale.US);
        cal.setTimeInMillis(xFrom);
        cal.set(Calendar.DAY_OF_MONTH, 1);
        cal.set(Calendar.HOUR_OF_DAY, 0);
        cal.set(Calendar.MINUTE, 0);
        cal.set(Calendar.SECOND, 0);
        cal.set(Calendar.MILLISECOND, 0);
        cal.add(Calendar.MONTH, 1);
        int months = 0;
        long t = cal.getTimeInMillis();
        while (t < xTo && months < 400) {
            months++;
            cal.add(Calendar.MONTH, 1);
            t = cal.getTimeInMillis();
        }
        int every = Math.max(1, (int) Math.ceil(months * sp(56) / Math.max(1f, plot.width())));
        cal.setTimeInMillis(xFrom);
        cal.set(Calendar.DAY_OF_MONTH, 1);
        cal.set(Calendar.HOUR_OF_DAY, 0);
        cal.set(Calendar.MINUTE, 0);
        cal.set(Calendar.SECOND, 0);
        cal.set(Calendar.MILLISECOND, 0);
        cal.add(Calendar.MONTH, 1);
        int k = 0;
        while (cal.getTimeInMillis() < xTo && monthCount < monthX.length) {
            if (k % every == 0) {
                monthX[monthCount] = x(cal.getTimeInMillis());
                monthLabel[monthCount] = StrengthStats.MONTHS[cal.get(Calendar.MONTH)];
                monthCount++;
            }
            k++;
            cal.add(Calendar.MONTH, 1);
        }

        StrengthStats.Window b = r.baseline;
        StrengthStats.Window nw = r.recent;
        baseX0 = b.sessions > 0 ? x(b.from) - dp(8) : 0;
        baseX1 = b.sessions > 0 ? x(b.to) + dp(8) : 0;
        recentX0 = nw.sessions > 0 ? x(nw.from) - dp(8) : 0;
        recentX1 = nw.sessions > 0 ? x(nw.to) + dp(8) : 0;
        baseY = b.sessions > 0 ? y((float) b.typicalWatts) : 0;
        recentY = nw.sessions > 0 ? y((float) nw.typicalWatts) : 0;
    }

    private float x(long t) {
        return plot.left + plot.width() * (float) ((t - xFrom) / (double) Math.max(1L, xTo - xFrom));
    }

    private float y(float watts) {
        return plot.bottom - plot.height() * (watts - yMin) / Math.max(1f, yMax - yMin);
    }

    /** Greedy word wrap, at layout time only. Truncates with an ellipsis past {@code maxLines}. */
    private static void wrap(String text, Paint p, float width, ArrayList<String> out, int maxLines) {
        out.clear();
        if (text == null || text.isEmpty() || width <= 0) {
            return;
        }
        String[] words = text.split(" ");
        StringBuilder line = new StringBuilder();
        for (int i = 0; i < words.length; i++) {
            String candidate = line.length() == 0 ? words[i] : line + " " + words[i];
            if (p.measureText(candidate) <= width || line.length() == 0) {
                line.setLength(0);
                line.append(candidate);
            } else {
                out.add(line.toString());
                line.setLength(0);
                line.append(words[i]);
                if (out.size() == maxLines) {
                    String last = out.get(maxLines - 1);
                    out.set(maxLines - 1, last + " …");
                    return;
                }
            }
        }
        if (line.length() > 0) {
            out.add(line.toString());
        }
    }

    // ------------------------------------------------------------------ drawing

    @Override
    protected void onDraw(Canvas c) {
        super.onDraw(c);
        StrengthStats.Result r = result;
        int w = getWidth();
        if (r == null || w <= 0) {
            return;
        }
        if (!laidOut) {
            layout(w, getHeight());
        }
        paint.setStyle(Paint.Style.FILL);
        paint.setTypeface(Typeface.DEFAULT);
        paint.setTextAlign(Paint.Align.LEFT);

        drawHeadline(c, w);

        paint.setTypeface(Typeface.DEFAULT);
        paint.setTextSize(sp(21));
        paint.setColor(TEXT);
        for (int i = 0; i < verdictLines.size(); i++) {
            c.drawText(verdictLines.get(i), pad, verdictTop + sp(21) + i * sp(29), paint);
        }

        drawTrend(c, r);
        drawWeeks(c, r);

        paint.setTypeface(Typeface.DEFAULT);
        paint.setTextSize(sp(18));
        paint.setColor(FAINT);
        for (int i = 0; i < ruleLines.size(); i++) {
            c.drawText(ruleLines.get(i), pad, rulesTop + sp(18) + i * sp(25), paint);
        }
    }

    private void drawHeadline(Canvas c, int w) {
        // The headline panel.
        float split = pad + (w - 2 * pad) * 0.46f;
        rect.set(pad, bandTop, split - dp(8), bandBottom);
        paint.setColor(SURFACE);
        c.drawRoundRect(rect, dp(10), dp(10), paint);

        float x = rect.left + dp(22);
        paint.setTypeface(Typeface.DEFAULT_BOLD);
        paint.setTextSize(sp(20));
        paint.setColor(DIM);
        c.drawText("TYPICAL POWER", x, rect.top + dp(14) + sp(20), paint);

        // The big figure, shrunk to fit if it must.
        float bigSize = sp(80);
        paint.setTextSize(bigSize);
        float room = rect.width() * 0.5f;
        float bigW = paint.measureText(bigText);
        if (bigW > room) {
            bigSize *= room / bigW;
            paint.setTextSize(bigSize);
            bigW = paint.measureText(bigText);
        }
        paint.setColor(bigColour);
        float bigBase = rect.bottom - dp(26);
        c.drawText(bigText, x, bigBase, paint);

        float tx = x + bigW + dp(24);
        float tw = rect.right - dp(16) - tx;
        paint.setTextSize(sp(30));
        fit(fromTo, tw, sp(30));
        paint.setColor(TEXT);
        c.drawText(fromTo, tx, bigBase - bigSize * 0.42f, paint);
        paint.setTypeface(Typeface.DEFAULT);
        fit(ranges, tw, sp(18));
        paint.setColor(DIM);
        c.drawText(ranges, tx, bigBase, paint);

        if (sample) {
            paint.setTypeface(Typeface.DEFAULT_BOLD);
            paint.setTextSize(sp(18));
            paint.setTextAlign(Paint.Align.RIGHT);
            paint.setColor(WARN);
            c.drawText("SAMPLE DATA - NOT YOUR ROWS", rect.right - dp(16), rect.top + dp(14) + sp(20), paint);
            paint.setTextAlign(Paint.Align.LEFT);
        }

        // Three stat tiles.
        float right = w - pad;
        float tileW = (right - split - 2 * dp(12)) / 3f;
        for (int i = 0; i < 3; i++) {
            float l = split + i * (tileW + dp(12));
            rect.set(l, bandTop, l + tileW, bandBottom);
            paint.setColor(SURFACE);
            c.drawRoundRect(rect, dp(10), dp(10), paint);
            float lx = l + dp(18);
            float lw = tileW - dp(30);
            paint.setTypeface(Typeface.DEFAULT_BOLD);
            paint.setTextSize(sp(20));
            paint.setColor(DIM);
            c.drawText(tileCaption[i], lx, rect.top + dp(14) + sp(20), paint);
            fit(tileValue[i], lw, sp(34));
            paint.setColor(TEXT);
            c.drawText(tileValue[i], lx, rect.centerY() + sp(16), paint);
            paint.setTypeface(Typeface.DEFAULT);
            fit(tileSub[i], lw, sp(18));
            paint.setColor(DIM);
            c.drawText(tileSub[i], lx, rect.bottom - dp(20), paint);
        }
    }

    /** Sets the paint's size to {@code size}, smaller only if the text would overflow. */
    private void fit(String text, float width, float size) {
        paint.setTextSize(size);
        float tw = paint.measureText(text);
        if (tw > width && tw > 0) {
            paint.setTextSize(size * width / tw);
        }
    }

    private void drawTrend(Canvas c, StrengthStats.Result r) {
        float left = pad;
        paint.setTypeface(Typeface.DEFAULT_BOLD);
        paint.setTextSize(sp(26));
        paint.setColor(TEXT);
        c.drawText("TYPICAL POWER PER ROW", left, chartsTop + sp(26), paint);
        paint.setTypeface(Typeface.DEFAULT);
        paint.setTextSize(sp(18));
        paint.setColor(FAINT);
        paint.setTextAlign(Paint.Align.RIGHT);
        c.drawText("dot size = minutes  ·  line = 3-week trend", plot.right, chartsTop + sp(24), paint);
        paint.setTextAlign(Paint.Align.LEFT);

        rect.set(plot.left, plot.top, plot.right, plot.bottom);
        paint.setColor(SURFACE);
        c.drawRect(rect, paint);

        if (r.points == 0) {
            paint.setTextAlign(Paint.Align.CENTER);
            paint.setTextSize(sp(20));
            paint.setColor(DIM);
            c.drawText("Rows of 3+ minutes will appear here", plot.centerX(), plot.centerY(), paint);
            paint.setTextAlign(Paint.Align.LEFT);
            return;
        }

        // The two windows, shaded and labelled.
        paint.setTextSize(sp(18));
        paint.setTypeface(Typeface.DEFAULT_BOLD);
        if (r.baseline.sessions > 0) {
            rect.set(Math.max(plot.left, baseX0), plot.top, Math.min(plot.right, baseX1), plot.bottom);
            paint.setColor(0x226F8CFF);
            c.drawRect(rect, paint);
            paint.setColor(BLUE);
            c.drawText("BASELINE", rect.left + dp(6), plot.top + sp(22), paint);
        }
        if (r.recent.sessions > 0) {
            rect.set(Math.max(plot.left, recentX0), plot.top, Math.min(plot.right, recentX1), plot.bottom);
            paint.setColor(0x2235D0BA);
            c.drawRect(rect, paint);
            paint.setColor(ACCENT);
            paint.setTextAlign(Paint.Align.RIGHT);
            c.drawText("RECENT", rect.right - dp(6), plot.top + sp(22), paint);
            paint.setTextAlign(Paint.Align.LEFT);
        }
        paint.setTypeface(Typeface.DEFAULT);

        // Gridlines and their labels.
        paint.setStrokeWidth(dp(1));
        paint.setTextAlign(Paint.Align.RIGHT);
        for (int i = 0; i < gridCount; i++) {
            paint.setColor(LINE);
            c.drawLine(plot.left, gridY[i], plot.right, gridY[i], paint);
            paint.setColor(FAINT);
            c.drawText(gridLabel[i], plot.left - dp(10), gridY[i] + sp(6), paint);
        }
        paint.setTextAlign(Paint.Align.CENTER);
        for (int i = 0; i < monthCount; i++) {
            paint.setColor(LINE);
            c.drawLine(monthX[i], plot.top, monthX[i], plot.bottom, paint);
            paint.setColor(FAINT);
            c.drawText(monthLabel[i], monthX[i], plot.bottom + sp(18) + dp(8), paint);
        }
        paint.setTextAlign(Paint.Align.LEFT);

        // Each window's typical, as a dashed level across it.
        dash.setStrokeWidth(dp(3));
        if (r.baseline.sessions > 0) {
            dash.setColor(BLUE);
            c.drawLine(Math.max(plot.left, baseX0), baseY, Math.min(plot.right, baseX1), baseY, dash);
        }
        if (r.recent.sessions > 0) {
            dash.setColor(ACCENT);
            c.drawLine(Math.max(plot.left, recentX0), recentY, Math.min(plot.right, recentX1), recentY, dash);
        }

        // Dots, then the trend over them.
        for (int i = 0; i < r.points; i++) {
            byte win = r.pointWindow[i];
            paint.setColor(win == 1 ? 0xB36F8CFF : win == 2 ? 0xB335D0BA : 0x998D9BB0);
            c.drawCircle(dotX[i], dotY[i], dotR[i], paint);
        }
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(3));
        paint.setStrokeJoin(Paint.Join.ROUND);
        paint.setColor(TEXT);
        c.drawPath(trend, paint);
        paint.setStyle(Paint.Style.FILL);
    }

    private void drawWeeks(Canvas c, StrengthStats.Result r) {
        float left = bars.left - dp(56);
        paint.setTypeface(Typeface.DEFAULT_BOLD);
        paint.setTextSize(sp(26));
        paint.setColor(TEXT);
        c.drawText("MINUTES PER WEEK", left, chartsTop + sp(26), paint);
        paint.setTypeface(Typeface.DEFAULT);

        rect.set(bars.left, bars.top, bars.right, bars.bottom);
        paint.setColor(SURFACE);
        c.drawRect(rect, paint);

        paint.setTextSize(sp(18));
        paint.setStrokeWidth(dp(1));
        paint.setTextAlign(Paint.Align.RIGHT);
        for (int i = 0; i < 3; i++) {
            float gy = bars.bottom - bars.height() * i / 2f;
            paint.setColor(LINE);
            c.drawLine(bars.left, gy, bars.right, gy, paint);
            paint.setColor(FAINT);
            c.drawText(barGridLabel[i], bars.left - dp(8), gy + sp(6), paint);
        }

        int n = StrengthStats.WEEKS;
        float slot = bars.width() / n;
        float bw = slot * 0.64f;
        paint.setTextAlign(Paint.Align.CENTER);
        for (int i = 0; i < n; i++) {
            float cx = bars.left + slot * (i + 0.5f);
            float m = r.weekMinutes[i];
            float top = bars.bottom - bars.height() * Math.min(1f, m / barMax);
            if (m > 0f) {
                rect.set(cx - bw / 2f, Math.min(top, bars.bottom - dp(3)), cx + bw / 2f, bars.bottom);
                paint.setColor(i == n - 1 ? ACCENT : BLUE);
                c.drawRect(rect, paint);
                if (slot >= sp(30)) {
                    paint.setColor(i == n - 1 ? ACCENT : DIM);
                    c.drawText(weekValue[i], cx, rect.top - dp(6), paint);
                }
            }
            if (i % 3 == 2 || i == n - 1) {
                paint.setColor(i == n - 1 ? ACCENT : FAINT);
                c.drawText(i == n - 1 ? "THIS WK" : weekLabel[i], cx, bars.bottom + sp(18) + dp(8), paint);
            }
        }
        paint.setTextAlign(Paint.Align.LEFT);
    }
}

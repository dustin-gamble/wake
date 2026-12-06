package com.codex.waterrowerdiagnostic;

import android.content.Context;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.List;

/**
 * The popup a home card opens: a preview of the game, what it measures, how to play, the rower's
 * own tasks, and a big START. An overlay inside the activity, not a system dialog, so it looks
 * like the rest of WAKE and the screenshot button still sees it.
 *
 * <p>Sized for a rowing seat: nothing under 20sp in the body, 26sp headings, a 76dp START. Wide
 * screens (the grid's 5-6 column widths, 980dp and up) put the preview and START on the left and
 * the reading on the right; narrower ones stack everything in a scroll with START pinned below.
 */
final class GameInfoSheet extends FrameLayout {

    /** One start button: its label and what it runs. */
    static final class Start {
        final String label;
        final Runnable action;

        Start(String label, Runnable action) {
            this.label = label;
            this.action = action;
        }
    }

    private static final int PANEL = 0xFF111722;
    private static final int TEXT = 0xFFE6EDF7;
    private static final int TEXT_SECONDARY = 0xFFB4C0D2;
    private static final int TEXT_FAINT = 0xFF8D9BB0;
    private static final int INK = 0xFF0A0E14;

    private final GamePreviewView preview;
    private final Runnable onClose;
    private boolean closed;

    GameInfoSheet(Context context, GameInfo info, GameIconView.Kind kind, int accent,
                  String bestText, String newLookVersion, List<String> tasks, List<Start> starts,
                  Runnable onClose) {
        super(context);
        this.onClose = onClose;
        setBackgroundColor(0xD905080D);
        setClickable(true);
        setOnClickListener(v -> close());

        float density = getResources().getDisplayMetrics().density;
        int widthDp = Math.round(getResources().getDisplayMetrics().widthPixels / density);
        int heightPx = getResources().getDisplayMetrics().heightPixels;
        int widthPx = getResources().getDisplayMetrics().widthPixels;
        boolean wide = widthDp >= 980;

        // The panel: opaque, rounded, edged in the card's colour, and it swallows its own taps.
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(PANEL);
        bg.setCornerRadius(dp(18));
        bg.setStroke(dp(3), accent);
        LinearLayout panel = new LinearLayout(context);
        panel.setOrientation(wide ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        panel.setBackground(bg);
        panel.setClickable(true);
        int pad = dp(wide ? 28 : 18);
        panel.setPadding(pad, pad, pad, pad);
        int panelW = Math.round(widthPx * (wide ? 0.86f : 0.94f));
        int panelH = Math.round(heightPx * (wide ? 0.86f : 0.92f));
        addView(panel, new LayoutParams(panelW, panelH, Gravity.CENTER));

        preview = new GamePreviewView(context, kind, accent, GameInfo.previewAsset(info.title));
        TextView close = closeButton();

        TextView title = text(info.title, 38, accent, true);
        title.setLetterSpacing(0.06f);
        TextView pitch = text(info.pitch, 22, TEXT, false);
        pitch.setPadding(0, dp(4), 0, 0);

        LinearLayout startRow = new LinearLayout(context);
        startRow.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < starts.size(); i++) {
            Start s = starts.get(i);
            TextView b = startButton(s.label, accent);
            b.setOnClickListener(v -> {
                close();
                s.action.run();
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(76), 1f);
            if (i > 0) {
                lp.leftMargin = dp(14);
            }
            startRow.addView(b, lp);
        }

        LinearLayout reading = new LinearLayout(context);
        reading.setOrientation(LinearLayout.VERTICAL);
        section(reading, "WHAT IT MEASURES", info.measures, accent, false);
        section(reading, "HOW TO PLAY", info.howTo, accent, true);
        section(reading, "YOUR TASKS", tasks.toArray(new String[0]), accent, true);

        if (wide) {
            LinearLayout left = new LinearLayout(context);
            left.setOrientation(LinearLayout.VERTICAL);
            left.addView(preview, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
            LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            tp.topMargin = dp(16);
            left.addView(titleRow(title, newLookVersion, accent), tp);
            left.addView(pitch);
            if (bestText != null) {
                LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                bp.topMargin = dp(10);
                left.addView(bestLine(bestText, accent), bp);
            }
            // WHAT'S NEW for a redrawn game, a TIP otherwise, centred in the space above START so
            // the column never shows a bare gap.
            left.addView(new View(context), new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
            View note = noteBlock(info.title, accent);
            if (note != null) {
                left.addView(note, new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
                left.addView(new View(context), new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
            }
            LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            sp.topMargin = dp(12);
            left.addView(startRow, sp);
            panel.addView(left, new LinearLayout.LayoutParams(0,
                    LinearLayout.LayoutParams.MATCH_PARENT, 1.25f));

            LinearLayout right = new LinearLayout(context);
            right.setOrientation(LinearLayout.VERTICAL);
            LinearLayout top = new LinearLayout(context);
            top.setOrientation(LinearLayout.HORIZONTAL);
            top.setGravity(Gravity.TOP | Gravity.END);
            top.addView(close);
            right.addView(top, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
            ScrollView scroll = new ScrollView(context);
            scroll.setFillViewport(false);
            scroll.addView(reading);
            right.addView(scroll, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
            LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(0,
                    LinearLayout.LayoutParams.MATCH_PARENT, 1f);
            rp.leftMargin = dp(32);
            panel.addView(right, rp);
        } else {
            LinearLayout top = new LinearLayout(context);
            top.setOrientation(LinearLayout.HORIZONTAL);
            top.setGravity(Gravity.CENTER_VERTICAL);
            top.addView(titleRow(title, newLookVersion, accent),
                    new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
            top.addView(close);
            panel.addView(top);
            ScrollView scroll = new ScrollView(context);
            LinearLayout body = new LinearLayout(context);
            body.setOrientation(LinearLayout.VERTICAL);
            LinearLayout.LayoutParams pp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            pp.topMargin = dp(8);
            body.addView(preview, pp);
            body.addView(pitch);
            if (bestText != null) {
                body.addView(bestLine(bestText, accent));
            }
            View note = noteBlock(info.title, accent);
            if (note != null) {
                LinearLayout.LayoutParams np = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                np.topMargin = dp(14);
                np.bottomMargin = dp(6);
                body.addView(note, np);
            }
            body.addView(reading);
            scroll.addView(body);
            panel.addView(scroll, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
            LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            sp.topMargin = dp(12);
            panel.addView(startRow, sp);
        }
    }

    /** Closes once: stops the clip and hands back to the activity. Safe to call twice. */
    void close() {
        if (closed) {
            return;
        }
        closed = true;
        preview.release();
        if (getParent() instanceof android.view.ViewGroup) {
            ((android.view.ViewGroup) getParent()).removeView(this);
        }
        if (onClose != null) {
            onClose.run();
        }
    }

    /* ---------- pieces ---------- */

    private View titleRow(TextView title, String newLookVersion, int accent) {
        if (newLookVersion == null) {
            return title;
        }
        LinearLayout row = new LinearLayout(getContext());
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.addView(title);
        String name = title.getText() == null ? "" : title.getText().toString();
        TextView pill = pill((GameInfo.brandNew(name) ? "NEW IN " : "NEW LOOK IN ") + newLookVersion, accent, 16);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = dp(16);
        row.addView(pill, lp);
        return row;
    }

    /**
     * WHAT'S NEW IN 3.2x for a redrawn game, or a TIP for the rest: an accent heading and the
     * line under it, on a panel tinted with the card's colour. Null if the game has neither.
     */
    private View noteBlock(String title, int accent) {
        String news = GameInfo.whatsNew(title);
        String version = GameInfo.newLookVersion(title);
        String body = news != null ? news : GameInfo.tip(title);
        if (body == null) {
            return null;
        }
        String heading = news != null && version != null ? "WHAT'S NEW IN " + version
                : news != null ? "WHAT'S NEW" : "TIP";
        LinearLayout block = new LinearLayout(getContext());
        block.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable d = new GradientDrawable();
        d.setColor(mix(accent, PANEL, 0.13f));
        d.setCornerRadius(dp(14));
        d.setStroke(dp(2), mix(accent, PANEL, 0.45f));
        block.setBackground(d);
        block.setPadding(dp(22), dp(16), dp(22), dp(18));
        TextView h = text(heading, 26, accent, true);
        h.setLetterSpacing(0.08f);
        block.addView(h);
        TextView t = text(body, 22, TEXT, false);
        t.setPadding(0, dp(6), 0, 0);
        t.setLineSpacing(0, 1.1f);
        block.addView(t);
        return block;
    }

    private static int mix(int a, int b, float share) {
        int ar = (a >> 16) & 0xFF, ag = (a >> 8) & 0xFF, ab = a & 0xFF;
        int br = (b >> 16) & 0xFF, bg = (b >> 8) & 0xFF, bb = b & 0xFF;
        return 0xFF000000
                | (Math.round(br + (ar - br) * share) << 16)
                | (Math.round(bg + (ag - bg) * share) << 8)
                | Math.round(bb + (ab - bb) * share);
    }

    private View bestLine(String best, int accent) {
        LinearLayout row = new LinearLayout(getContext());
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        TextView cap = text("YOUR BEST  ", 20, TEXT_FAINT, true);
        row.addView(cap);
        TextView v = text(best, 28, accent, true);
        v.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        row.addView(v);
        return row;
    }

    private void section(LinearLayout into, String heading, String[] lines, int accent, boolean gap) {
        if (lines == null || lines.length == 0) {
            return;
        }
        TextView h = text(heading, 26, accent, true);
        h.setLetterSpacing(0.08f);
        LinearLayout.LayoutParams hp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        hp.topMargin = gap ? dp(22) : 0;
        hp.bottomMargin = dp(6);
        into.addView(h, hp);
        for (String line : lines) {
            LinearLayout row = new LinearLayout(getContext());
            row.setOrientation(LinearLayout.HORIZONTAL);
            TextView dot = text("●", 14, accent, false);
            dot.setPadding(0, dp(6), dp(12), 0);
            row.addView(dot);
            TextView t = text(line, 20, TEXT_SECONDARY, false);
            row.addView(t, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
            LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            rp.topMargin = dp(6);
            into.addView(row, rp);
        }
    }

    private TextView startButton(String label, int accent) {
        TextView b = text(label, 30, inkOn(accent), true);
        b.setGravity(Gravity.CENTER);
        b.setLetterSpacing(0.12f);
        GradientDrawable d = new GradientDrawable();
        d.setColor(accent);
        d.setCornerRadius(dp(14));
        b.setBackground(d);
        b.setClickable(true);
        return b;
    }

    private TextView closeButton() {
        TextView x = text("✕", 30, TEXT, true);
        x.setGravity(Gravity.CENTER);
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.OVAL);
        d.setColor(0xFF1C2535);
        x.setBackground(d);
        x.setContentDescription("Close");
        x.setOnClickListener(v -> close());
        x.setLayoutParams(new LinearLayout.LayoutParams(dp(60), dp(60)));
        return x;
    }

    /** A small filled pill - also used by the home cards' NEW LOOK badge. */
    static TextView pill(Context context, String label, int color, float sp) {
        TextView p = new TextView(context);
        p.setText(label);
        p.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        p.setTypeface(Typeface.DEFAULT_BOLD);
        p.setLetterSpacing(0.08f);
        p.setTextColor(inkOn(color));
        p.setIncludeFontPadding(false);
        float density = context.getResources().getDisplayMetrics().density;
        int h = Math.round(sp * 0.55f * density);
        p.setPadding(h, Math.round(h * 0.5f), h, Math.round(h * 0.5f));
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(100 * density);
        p.setBackground(d);
        return p;
    }

    private TextView pill(String label, int color, float sp) {
        return pill(getContext(), label, color, sp);
    }

    /** Dark text on a light accent, white on a dark one (Crew Boat's navy). */
    static int inkOn(int color) {
        double lum = (0.2126 * Color.red(color) + 0.7152 * Color.green(color)
                + 0.0722 * Color.blue(color)) / 255.0;
        return lum > 0.45 ? INK : Color.WHITE;
    }

    private TextView text(String s, float sp, int color, boolean bold) {
        TextView t = new TextView(getContext());
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        if (bold) {
            t.setTypeface(Typeface.DEFAULT_BOLD);
        }
        return t;
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }
}

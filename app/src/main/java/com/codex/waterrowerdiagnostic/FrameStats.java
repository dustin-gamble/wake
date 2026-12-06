package com.codex.waterrowerdiagnostic;

import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.view.FrameMetrics;
import android.view.Window;

/**
 * Where each frame's time goes on the renderer side (3.29), from Android's FrameMetrics (API 24+).
 *
 * <p>The game-perf gap histogram says a frame was slow; it cannot say why, because render() only
 * RECORDS draw calls. These split the rest:
 * <ul>
 * <li><b>issue</b> - COMMAND_ISSUE: the render thread turning the recording into GPU commands. Big
 * anti-aliased or concave paths are rasterised in software here and uploaded as textures, so a
 * path-heavy game shows up as high issue time.</li>
 * <li><b>swap</b> - SWAP_BUFFERS: waiting for the GPU to take the frame. High swap with low issue
 * means fill rate (too many full-screen layers) - the GPU itself is the wall.</li>
 * <li><b>total</b> - the whole frame, input to swap.</li>
 * </ul>
 * One listener for the activity's window, counting only while a game is armed, skipping a 2 s
 * warm-up like the gap histogram.
 */
final class FrameStats {

    private static final Object LOCK = new Object();
    private static final int[] ISSUE = new int[101];
    private static final int[] SWAP = new int[101];
    private static final int[] TOTAL = new int[101];
    private static int frames;
    private static long countFromNanos = Long.MAX_VALUE;
    private static boolean installed;

    private FrameStats() {
    }

    /** Once per activity. Does nothing below Android 7. */
    static void install(Window window) {
        if (installed || Build.VERSION.SDK_INT < 24) {
            return;
        }
        installed = true;
        HandlerThread thread = new HandlerThread("frame-stats");
        thread.start();
        window.addOnFrameMetricsAvailableListener((w, metrics, dropped) -> record(metrics),
                new Handler(thread.getLooper()));
    }

    /** A game has started: clear and count from 2 s from now. */
    static void arm() {
        synchronized (LOCK) {
            java.util.Arrays.fill(ISSUE, 0);
            java.util.Arrays.fill(SWAP, 0);
            java.util.Arrays.fill(TOTAL, 0);
            frames = 0;
            countFromNanos = System.nanoTime() + 2_000_000_000L;
        }
    }

    /** Stop counting (the game closed). */
    static void disarm() {
        synchronized (LOCK) {
            countFromNanos = Long.MAX_VALUE;
        }
    }

    private static void record(FrameMetrics m) {
        if (Build.VERSION.SDK_INT < 24) {
            return;
        }
        synchronized (LOCK) {
            if (System.nanoTime() < countFromNanos) {
                return;
            }
            ISSUE[ms(m.getMetric(FrameMetrics.COMMAND_ISSUE_DURATION))]++;
            SWAP[ms(m.getMetric(FrameMetrics.SWAP_BUFFERS_DURATION))]++;
            TOTAL[ms(m.getMetric(FrameMetrics.TOTAL_DURATION))]++;
            frames++;
        }
    }

    private static int ms(long nanos) {
        return (int) Math.max(0, Math.min(100, (nanos + 500_000L) / 1_000_000L));
    }

    /** Adds issueP50/P90, swapP50/P90, totalP50/P90 and fmFrames to a game-perf payload. */
    static void addTo(org.json.JSONObject o) throws org.json.JSONException {
        synchronized (LOCK) {
            if (frames < 60) {
                return;
            }
            o.put("fmFrames", frames);
            o.put("issueP50", pct(ISSUE, 0.5));
            o.put("issueP90", pct(ISSUE, 0.9));
            o.put("swapP50", pct(SWAP, 0.5));
            o.put("swapP90", pct(SWAP, 0.9));
            o.put("totalP50", pct(TOTAL, 0.5));
            o.put("totalP90", pct(TOTAL, 0.9));
        }
    }

    private static int pct(int[] hist, double q) {
        int target = (int) Math.ceil(frames * q);
        int seen = 0;
        for (int i = 0; i < hist.length; i++) {
            seen += hist[i];
            if (seen >= target) {
                return i;
            }
        }
        return hist.length - 1;
    }
}

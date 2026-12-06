package com.codex.waterrowerdiagnostic;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LightingColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;

/**
 * Chapter 4, QUIET AS A MOUSE: the Rusty Oar creeps through a Varrak fleet dock disguised as a
 * garbage scow, to steal a jump key.
 *
 * <p>Here the rowing that wins is <b>smooth</b>, not hard: every stroke that differs from your recent
 * average makes NOISE, and a sensor sweep that crosses you while you are noisy trips the alarm. So this
 * chapter rewards the steadiest strokes of the campaign - the even rhythm a coach asks for - and the
 * one leg decision is the only time loud pays.
 */
final class StarshipStealth extends StarshipScene {

    private static final int EV_SWEEP = 1;
    private static final float[] SWEEP_AT = {0.16f, 0.29f, 0.40f, 0.61f, 0.72f, 0.88f};
    private static final float SWEEP_LIMIT = 55f;

    private Bitmap back;
    private Bitmap ceiling;
    private Bitmap floor;
    private Bitmap shipBmp;
    private Bitmap cruiserBmp;
    private float ppm;
    private float shipW;
    private final Path cone = new Path();
    private static LightingColorFilter shadowTint;

    /* simulation */
    private double worldPx;
    private float push;
    private float noise;
    private float kMean = 1f;
    private boolean alarm;
    private double alarmUntil;
    private double shotAt = -10;
    private float shotY;
    private int sweepNext;
    private float beamAngle;
    private double ghostAt;
    private double noisySaidAt = -100;
    private int piece;
    private double pieceAt = -10;
    private boolean keyTaken;
    private float dash;
    private float exitK;
    private float shipX;
    private float shipY;
    private float prog;
    private double lastHeard = -100;
    private int warm;
    /** Each stroke's sound, drawn as a ring leaving the hull: small and green when quiet. */
    private static final int RINGS = 4;
    private final double[] ringAt = new double[RINGS];
    private final float[] ringLoud = new float[RINGS];
    private int ringNext;

    StarshipStealth(StarshipGame g) {
        super(g);
    }

    @Override
    void build() {
        ppm = 42f * u;
        shipW = 640f * u;
        back = buildBack();
        ceiling = buildCeiling();
        floor = buildFloor();
        shipBmp = StarshipArt.shipSide(Math.round(shipW), true);
        cruiserBmp = StarshipArt.cruiser(Math.round(1100f * u), 5);
        // A sensor cone pointing down the +x axis, 1 unit long; drawn rotated and scaled.
        cone.rewind();
        cone.moveTo(0, 0);
        cone.lineTo(1f, -0.12f);
        cone.lineTo(1f, 0.12f);
        cone.close();
        if (shadowTint == null) {
            shadowTint = new LightingColorFilter(0xFF8090A8, 0);
        }
    }

    @Override
    void release() {
        back = null;
        ceiling = null;
        floor = null;
        shipBmp = null;
        cruiserBmp = null;
    }

    @Override
    void enter(float prog) {
        worldPx = 0;
        noise = 20f;
        kMean = 1f;
        alarm = false;
        sweepNext = 0;
        while (sweepNext < SWEEP_AT.length && SWEEP_AT[sweepNext] < prog) {
            sweepNext++;
        }
        piece = 0;
        keyTaken = prog > 0.815f;
        ghostAt = g.now();
        exitK = 0;
        lastHeard = -100;
        for (int i = 0; i < RINGS; i++) {
            ringAt[i] = -100;
        }
    }

    @Override
    void step(float dt, float prog) {
        this.prog = prog;
        double now = g.now();
        float speed = g.boatSpeed();
        float d = g.drive();
        push += (d - push) * Math.min(1f, dt * (d > push ? 7f : 2f));
        worldPx += speed * ppm * dt * (1f + 3f * exitK);
        noise = Math.max(0f, noise - dt * 7f);
        if (alarm && now > alarmUntil) {
            alarm = false;
            noise = Math.min(noise, 40f);
            if (g.inPlay()) {
                g.say(StarshipLines.EV_B, StarshipGame.PR_EVENT);
            }
        }
        if (!alarm && noise >= 100f && g.inPlay() && g.eventId() != EV_SWEEP) {
            trip();
        }
        if (alarm && now - shotAt > 0.9) {
            shotAt = now;
            shotY = (rnd.nextFloat() - 0.5f) * 120 * u;
            g.shake.kick(4 * u);
            g.damage(0.4f);
        }
        if (!alarm && noise < 30f && g.inPlay() && now - ghostAt > 8 && now - g.lastStrokeAt < 5) {
            ghostAt = now;
            g.addScore(10, shipX, shipY - 130 * u);
        }
        // Sweeps.
        boolean inPiece = piece != 0 && now - pieceAt < 9;
        if (sweepNext < SWEEP_AT.length && prog >= SWEEP_AT[sweepNext] && !inPiece && !alarm) {
            if (g.startEvent(EV_SWEEP, "SENSOR SWEEP - STAY SMOOTH", 7f, 0.5f, StarshipGame.EV_CUSTOM, 0,
                    StarshipLines.WARN, StarshipLines.OK, StarshipLines.FAIL)) {
                sweepNext++;
            } else if (!g.decisionActive() && !g.eventActive()) {
                sweepNext++;
            }
        }
        if (!keyTaken && prog >= 0.815f && g.inPlay()) {
            // The story beat at 0.82 announces it; this is the payoff on screen.
            keyTaken = true;
            g.addScore(150, shipX, shipY - 140 * u);
            g.fly("KEY ACQUIRED", w * 0.5f, h * 0.30f, 0xFF7CF29A);
            g.shake.kick(4 * u);
        }
        // The dash under the cruiser.
        float dashTarget = piece == 1 && now - pieceAt < 4 ? 1f : 0f;
        dash += (dashTarget - dash) * Math.min(1f, dt * (dashTarget > dash ? 2.5f : 0.8f));
    }

    private void trip() {
        alarm = true;
        alarmUntil = g.now() + 9;
        g.say(StarshipLines.EV_A, StarshipGame.PR_EVENT);
        g.shake.kick(8 * u);
    }

    @Override
    void onStroke(double watts, double k) {
        double now = g.now();
        boolean fresh = now - lastHeard > 6;
        lastHeard = now;
        if (fresh) {
            // The strokes after a rest build up to a rhythm; they are not spikes.
            warm = 4;
        }
        if (warm > 0) {
            warm--;
            kMean = warm == 3 ? (float) k : kMean * 0.5f + (float) k * 0.5f;
            ringAt[ringNext] = now;
            ringLoud[ringNext] = 0f;
            ringNext = (ringNext + 1) % RINGS;
            return;
        }
        float dev = (float) Math.abs(k - kMean) / Math.max(0.3f, kMean);
        float add = Math.max(0f, dev - 0.07f) * 260f + Math.max(0f, (float) k - 1.3f) * 120f;
        if (piece == 1 && now - pieceAt < 5) {
            add = 0;   // they blame the cruiser's exhaust
        }
        ringAt[ringNext] = now;
        ringLoud[ringNext] = clamp01(add / 40f);
        ringNext = (ringNext + 1) % RINGS;
        noise = Math.min(130f, noise + add);
        kMean = kMean * 0.8f + (float) k * 0.2f;
        if (add > 25f && !alarm && g.now() - noisySaidAt > 20 && g.inPlay() && !g.eventActive()) {
            noisySaidAt = g.now();
            g.say(StarshipLines.EV_C, StarshipGame.PR_REACT);
        }
    }

    @Override
    float customLive(int id) {
        return Math.min(1.5f, (100f - noise) / (100f - SWEEP_LIMIT));
    }

    @Override
    boolean customOk(int id) {
        return noise < SWEEP_LIMIT && !alarm;
    }

    @Override
    void onEvent(int id, boolean ok) {
        if (ok) {
            g.addScore(100, shipX, shipY - 150 * u);
        } else {
            trip();
            g.addScore(10, shipX, shipY - 150 * u);
        }
    }

    @Override
    float decisionAt(int i) {
        return 0.50f;
    }

    @Override
    void onDecision(int i, boolean bold) {
        piece = bold ? 1 : 2;
        pieceAt = g.now();
        if (bold) {
            g.shake.kick(8 * u);
        } else {
            noise = Math.max(0f, noise - 30f);
        }
    }

    /* ================================================================ drawing ===== */

    @Override
    void draw(Canvas c) {
        double now = g.now();
        float sdx = g.shake.dx;
        float sdy = g.shake.dy;
        // The dock stays its own dark blue whatever happens; an alarm is red light at the edges and
        // red beams, never a tint over everything (that turned the whole scene to mush).
        c.drawBitmap(back, 0, 0, bp);
        c.save();
        c.translate(sdx * 0.5f, sdy * 0.5f);
        tile(c, ceiling, (float) worldPx * 0.45f, 0);
        tile(c, floor, (float) worldPx * 0.45f, h - floor.getHeight());
        drawBeacons(c, now);
        c.restore();
        c.save();
        c.translate(sdx, sdy);
        if (piece != 0 && now - pieceAt < 9) {
            drawCruiser(c, now);
        }
        if (prog > 0.69f && prog < 0.9f) {
            drawVault(c, now);
        }
        drawRings(c, now);
        drawShip(c, now);
        if (alarm) {
            drawAlarm(c, now);
        }
        drawPillars(c);
        c.restore();
        if (alarm) {
            float pulse = 0.5f + 0.5f * (float) Math.sin(now * 7.0);
            Fx.vignette(c, w, h, 0.45f + 0.45f * pulse, 0xA01008);
        }
    }

    private void drawBeacons(Canvas c, double now) {
        // Ambient sweepers on the ceiling, one every 900 px of mid layer.
        float spacing = 1300f * u;
        float off = (float) ((worldPx * 0.45f) % spacing);
        int beamCol = alarm ? 0x38FF2A18 : 0x20FF4A30;
        int edge = alarm ? 0xB0FF4030 : 0x80FF6A4A;
        for (int i = 0; i < 3; i++) {
            float x = i * spacing - off + 500 * u;
            if (x < -300 * u || x > w + 300 * u) {
                continue;
            }
            float y = h * 0.20f;
            float a = 90f + (float) Math.sin(now * 0.7 + i * 2.1) * 34f;
            drawCone(c, x, y, a, h * 0.62f, beamCol, edge);
        }
        // The sweep that is hunting for you.
        if (g.eventId() == EV_SWEEP) {
            float bx = w * 0.64f;
            float by = h * 0.20f;
            float toShip = (float) Math.toDegrees(Math.atan2(shipY - by, shipX - bx));
            float f = g.eventFrac();
            float a = lerp(toShip + 70f, toShip, smooth(f));
            boolean noisy = noise >= SWEEP_LIMIT;
            drawCone(c, bx, by, a, h * 0.80f, noisy ? 0x48FF5A20 : 0x30FF3A28, noisy ? 0xF0FF8A30 : 0xD0FF5040);
            Fx.glow(c, bx, by, 40 * u, noisy ? 0xE0FF8A30 : 0xD0FF5040);
        }
    }

    private void drawCone(Canvas c, float x, float y, float deg, float len, int fill, int edge) {
        c.save();
        c.translate(x, y);
        c.rotate(deg);
        c.scale(len, len);
        p.setStyle(Paint.Style.FILL);
        p.setColor(fill);
        c.drawPath(cone, p);
        c.restore();
        // Edges drawn unscaled so the stroke stays thin.
        double r = Math.toRadians(deg);
        double s = Math.atan(0.12);
        sp.setColor(edge);
        sp.setStrokeWidth(2 * u);
        float l = len * 1.0072f;
        c.drawLine(x, y, x + (float) Math.cos(r - s) * l, y + (float) Math.sin(r - s) * l, sp);
        c.drawLine(x, y, x + (float) Math.cos(r + s) * l, y + (float) Math.sin(r + s) * l, sp);
        p.setColor(0xFF20303A);
        c.drawCircle(x, y, 16 * u, p);
    }

    private void drawShip(Canvas c, double now) {
        float bob = (float) Math.sin(now * 0.9) * 8 * u;
        boolean shadow = piece == 2 && now - pieceAt < 8;
        float dip = shadow ? 90 * u * smooth((float) Math.min(1, (now - pieceAt) / 1.5)) * smooth((float) Math.min(1, (8 - (now - pieceAt)) / 1.5)) : 0;
        shipX = w * 0.34f + 260 * u * dash + 44 * u * push + exitK * w;
        shipY = h * 0.55f + bob + dip;
        float sh = shipBmp.getHeight();
        float left = shipX - shipW / 2f;
        float top = shipY - sh / 2f;
        // Whisper drive: soft blue on the drive, never a roar - unless dashing.
        float thrust = (16f + 90f * push + 260f * dash) * u;
        c.save();
        c.translate(left, top);
        c.rotate(-1.5f * push + 2f * dash, shipW * 0.5f, sh * 0.5f);
        for (int i = 0; i < 3; i++) {
            flame(c, shipW * StarshipArt.SIDE_NOZZLE_X, sh * StarshipArt.SIDE_NOZZLE_Y[i], thrust, 14 * u,
                    dash > 0.2f ? 0xC0FF8A30 : 0x806FA8FF, dash > 0.2f ? 0xE0FFD060 : 0xB0BFDFFF);
        }
        bp.setColorFilter(shadow ? shadowTint : null);
        c.drawBitmap(shipBmp, 0, 0, bp);
        bp.setColorFilter(null);
        // The reactor ring, dimmed to a whisper.
        p.setStyle(Paint.Style.FILL);
        p.setColor(0x806FF0FF);
        float rx = shipW * StarshipArt.SIDE_REACTOR_X;
        rf.set(rx - 6 * u, sh * 0.15f, rx + 6 * u, sh * 0.9f);
        c.drawRect(rf, p);
        // The disguise: a garbage scow, flickering whenever a sensor looks at you.
        boolean looked = g.eventId() == EV_SWEEP && g.eventFrac() > 0.75f;
        float holo = looked ? 1f : 0.25f + 0.1f * (float) Math.sin(now * 5);
        sp.setColor(((int) (200 * holo) << 24) | 0x4AE08A);
        sp.setStrokeWidth(3 * u);
        rf.set(shipW * 0.08f, sh * 0.22f, shipW * 0.92f, sh * 0.80f);
        c.drawRect(rf, sp);
        for (int i = 1; i < 5; i++) {
            float x = shipW * (0.08f + 0.168f * i);
            c.drawLine(x, sh * 0.22f, x, sh * 0.80f, sp);
        }
        c.drawLine(shipW * 0.08f, sh * 0.5f, shipW * 0.92f, sh * 0.5f, sp);
        if (looked) {
            g.bold(c, "GARBAGE SCOW", shipW * 0.5f, sh * 0.12f, 16f, 0xFF4AE08A, Paint.Align.CENTER);
        }
        c.restore();
    }

    private void drawRings(Canvas c, double now) {
        for (int i = 0; i < RINGS; i++) {
            float age = (float) (now - ringAt[i]);
            if (age < 0 || age > 1.6f) {
                continue;
            }
            float t = age / 1.6f;
            float loud = ringLoud[i];
            float r = shipW * (0.42f + (0.25f + 0.55f * loud) * t);
            int a = (int) (200 * (1f - t));
            int rgb = loud < 0.3f ? 0x4AE08A : loud < 0.7f ? 0xF0B132 : 0xF0655D;
            sp.setColor((a << 24) | rgb);
            sp.setStrokeWidth((3 + 6 * loud) * u);
            rf.set(shipX - r, shipY - r * 0.42f, shipX + r, shipY + r * 0.42f);
            c.drawOval(rf, sp);
        }
    }

    /** The key vault on the dock wall: Wedge hacks it while you creep past, 0.70 to 0.82. */
    private void drawVault(Canvas c, double now) {
        float x;
        if (prog < 0.74f) {
            x = lerp(w * 1.12f, w * 0.68f, smooth((prog - 0.69f) / 0.05f));
        } else if (prog < 0.82f) {
            x = lerp(w * 0.68f, w * 0.60f, (prog - 0.74f) / 0.08f);
        } else {
            x = lerp(w * 0.60f, -w * 0.15f, smooth((prog - 0.82f) / 0.07f));
        }
        float y = h * 0.36f;
        float r = 92 * u;
        // Wall plate and door.
        p.setStyle(Paint.Style.FILL);
        p.setColor(0xFF0E1A20);
        rf.set(x - r * 1.5f, y - r * 1.35f, x + r * 1.5f, y + r * 1.35f);
        c.drawRoundRect(rf, 14 * u, 14 * u, p);
        p.setColor(0xFF1C2E36);
        c.drawCircle(x, y, r * 1.08f, p);
        float open = keyTaken ? smooth((prog - 0.815f) / 0.02f) : 0f;
        p.setColor(0xFF2A4450);
        c.drawCircle(x + open * r * 1.2f, y, r * 0.95f, p);
        sp.setColor(0xFF5D8090);
        sp.setStrokeWidth(5 * u);
        c.drawCircle(x + open * r * 1.2f, y, r * 0.62f, sp);
        float spin = (float) (now * (keyTaken ? 0 : 40));
        c.save();
        c.rotate(spin, x + open * r * 1.2f, y);
        for (int i = 0; i < 4; i++) {
            float a = (float) (i * Math.PI / 2);
            c.drawLine(x + open * r * 1.2f, y, x + open * r * 1.2f + (float) Math.cos(a) * r * 0.62f,
                    y + (float) Math.sin(a) * r * 0.62f, sp);
        }
        c.restore();
        if (open > 0.3f) {
            // The key inside: a glowing glyph.
            Fx.glow(c, x, y, r * 0.9f, 0xC07CF29A);
            p.setColor(0xFFD8FFE6);
            rf.set(x - 14 * u, y - 30 * u, x + 14 * u, y + 30 * u);
            c.drawRoundRect(rf, 6 * u, 6 * u, p);
        }
        // Wedge's hack: a flickering beam from the hull and a ring that fills.
        if (prog > 0.72f && !keyTaken) {
            float hack = clamp01((prog - 0.72f) / 0.095f);
            float nx = shipX + shipW * 0.30f;
            float ny = shipY - shipW * 0.08f;
            boolean on = ((int) (now * 9)) % 3 != 0;
            if (on) {
                sp.setColor(0xB07CF29A);
                sp.setStrokeWidth(3 * u);
                c.drawLine(nx, ny, x, y, sp);
            }
            sp.setColor(0xFF7CF29A);
            sp.setStrokeWidth(9 * u);
            rf.set(x - r * 1.22f, y - r * 1.22f, x + r * 1.22f, y + r * 1.22f);
            c.drawArc(rf, -90, 360 * hack, false, sp);
            g.bold(c, "HACKING", x, y + r * 1.25f + 34 * u, 18f, 0xFF7CF29A, Paint.Align.CENTER);
        }
    }

    private void drawCruiser(Canvas c, double now) {
        // The patrol cruiser, bow to the left, crossing above the lane.
        float t = (float) ((now - pieceAt) / 9.0);
        float cw = cruiserBmp.getWidth();
        float ch = cruiserBmp.getHeight();
        float x = lerp(w + 100 * u, -cw - 100 * u, t);
        float y = h * 0.05f;
        c.save();
        c.translate(x + cw, y);
        c.scale(-1f, 1f);
        c.drawBitmap(cruiserBmp, 0, 0, bp);
        c.restore();
        // Its engines glow at the stern, which is now on the right.
        Fx.glow(c, x + cw - 30 * u, y + ch * 0.48f, 90 * u, 0xB0FF7A30);
        if (piece == 2) {
            // Its shadow on the lane.
            p.setStyle(Paint.Style.FILL);
            p.setColor(0x50000000);
            rf.set(x, h * 0.40f, x + cw, h * 0.72f);
            c.drawOval(rf, p);
        }
    }

    private void drawAlarm(Canvas c, double now) {
        // Klaxons and turret fire.
        float spin = (float) (now * 6);
        for (int i = 0; i < 2; i++) {
            float x = w * (0.2f + 0.6f * i);
            float a = (float) Math.abs(Math.sin(spin + i));
            Fx.glow(c, x, h * 0.13f, (60 + 60 * a) * u, ((int) (120 + 120 * a) << 24) | 0xFF2010);
        }
        double age = now - shotAt;
        if (age < 0.2) {
            float k = (float) (age / 0.2);
            sp.setColor(0xFFFF6040);
            sp.setStrokeWidth(5 * u);
            float fx = w * 0.95f;
            float fy = h * 0.12f;
            c.drawLine(lerp(fx, shipX, Math.max(0, k - 0.4f)), lerp(fy, shipY + shotY, Math.max(0, k - 0.4f)),
                    lerp(fx, shipX, k), lerp(fy, shipY + shotY, k), sp);
            if (k > 0.8f) {
                sp.setColor(0xC06FF0FF);
                sp.setStrokeWidth(4 * u);
                rf.set(shipX - shipW * 0.55f, shipY - shipW * 0.25f, shipX + shipW * 0.55f, shipY + shipW * 0.25f);
                c.drawOval(rf, sp);
            }
        }
    }

    private void drawPillars(Canvas c) {
        // Foreground pylons: open lattice trusses sliding past faster than anything else, so they
        // read as something near the camera and never as a hole in the picture.
        float spacing = 2100f * u;
        float off = (float) ((worldPx * 1.6f) % spacing);
        float pw = 56 * u;
        float rail = 9 * u;
        float bay = 92 * u;
        p.setStyle(Paint.Style.FILL);
        for (int i = 0; i < 2; i++) {
            float x = i * spacing - off + 1200 * u;
            if (x < -pw - rail || x > w + rail) {
                continue;
            }
            int n = 0;
            int bays = Math.min(TRUSS_BAYS, (int) (h / bay) + 1);
            for (int b = 0; b < bays; b++) {
                float y0 = b * bay;
                float y1 = y0 + bay;
                boolean flip = (b & 1) == 1;
                truss[n++] = x + rail * 0.5f;
                truss[n++] = flip ? y1 : y0;
                truss[n++] = x + pw - rail * 0.5f;
                truss[n++] = flip ? y0 : y1;
                truss[n++] = x + rail * 0.5f;
                truss[n++] = y1;
                truss[n++] = x + pw - rail * 0.5f;
                truss[n++] = y1;
            }
            sp.setColor(0xFF1E2C38);
            sp.setStrokeWidth(5 * u);
            c.drawLines(truss, 0, n, sp);
            // The two rails, each with a lit edge.
            p.setColor(0xFF243442);
            c.drawRect(x, 0, x + rail, h, p);
            c.drawRect(x + pw - rail, 0, x + pw, h, p);
            p.setColor(0xFF6A8AA0);
            c.drawRect(x, 0, x + 2 * u, h, p);
            c.drawRect(x + pw - rail, 0, x + pw - rail + 2 * u, h, p);
            // A marker lamp half way up.
            p.setColor(0xFF7CF29A);
            c.drawCircle(x + pw * 0.5f, h * 0.36f, 6 * u, p);
        }
    }

    private static final int TRUSS_BAYS = 14;
    private final float[] truss = new float[TRUSS_BAYS * 8];

    @Override
    void drawHud(Canvas c) {
        float pw = 420 * u;
        float ph = 112 * u;
        float l = w - 14 * u - pw;
        float t = g.bandHeight() + 10 * u;
        boolean blink = (g.now() % 0.5) < 0.25;
        g.panel(c, l, t, l + pw, t + ph, 0xF50B1018, alarm ? 0xFFF0655D : 0xFF4AE08A);
        g.bold(c, "NOISE", l + 16 * u, t + 28 * u, 14f, 0xFF8FF0B8, Paint.Align.LEFT);
        String state = alarm ? (blink ? "ALARM!" : "") : noise < 30 ? "SILENT" : noise < SWEEP_LIMIT ? "HUSHED" : "LOUD";
        g.bold(c, state, l + pw - 16 * u, t + 30 * u, 18f, alarm ? 0xFFF0655D : noise < SWEEP_LIMIT ? 0xFF7CF29A : 0xFFFFB070,
                Paint.Align.RIGHT);
        float bl = l + 16 * u;
        float br = l + pw - 16 * u;
        float bt = t + 44 * u;
        float bb = bt + 26 * u;
        // Ten segments: green, amber past the sweep line, red at the top.
        float seg = (br - bl) / 10f;
        for (int i = 0; i < 10; i++) {
            float v = (i + 1) * 10f;
            boolean on = noise >= v - 9.9f;
            int col = v <= 50 ? 0xFF3FD27A : v <= 80 ? 0xFFF0B132 : 0xFFF0655D;
            p.setStyle(Paint.Style.FILL);
            p.setColor(on ? col : 0xFF18202A);
            rf.set(bl + i * seg + 2 * u, bt, bl + (i + 1) * seg - 2 * u, bb);
            c.drawRoundRect(rf, 4 * u, 4 * u, p);
        }
        float mx = bl + (br - bl) * SWEEP_LIMIT / 100f;
        p.setColor(0xFFFFFFFF);
        c.drawRect(mx - 2 * u, bt - 6 * u, mx + 2 * u, bb + 6 * u, p);
        g.label(c, "same stroke, every stroke", l + 16 * u, t + ph - 12 * u, 12f, 0xFF8D9BB0, Paint.Align.LEFT);
    }

    @Override
    float hudBottom() {
        return g.bandHeight() + 10 * u + 112 * u;
    }

    @Override
    void drawResolve(Canvas c, float t) {
        exitK = t * t;
        float a = clamp01((t - 0.5f) / 0.5f);
        if (a > 0) {
            p.setStyle(Paint.Style.FILL);
            p.setColor(((int) (255 * a) << 24) | 0x020812);
            c.drawRect(0, 0, w, h, p);
        }
    }

    /* ================================================================ bitmaps ===== */

    private Bitmap buildBack() {
        Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        Paint f = new Paint(Paint.ANTI_ALIAS_FLAG);
        f.setColor(0xFFFFFFFF);
        f.setShader(new LinearGradient(0, 0, 0, h,
                new int[] {0xFF07121F, 0xFF11294A, 0xFF16365A, 0xFF060E18}, new float[] {0f, 0.4f, 0.6f, 1f},
                Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, f);
        f.setShader(null);
        java.util.Random r = new java.util.Random(91);
        // The far wall: an irregular lattice of girders.
        Paint s = new Paint(Paint.ANTI_ALIAS_FLAG);
        s.setStyle(Paint.Style.STROKE);
        float x = 0;
        float prev = 0;
        while (x < w + 200 * u) {
            float gw = (14 + r.nextFloat() * 14) * u;
            s.setStrokeWidth(gw);
            s.setColor(0xFF0E2236);
            c.drawLine(x, 0, x, h, s);
            s.setStrokeWidth(2 * u);
            s.setColor(0xFF2A4A68);
            c.drawLine(x - gw * 0.5f, 0, x - gw * 0.5f, h, s);
            s.setStrokeWidth(5 * u);
            s.setColor(0xFF0D1E30);
            if (x > 0) {
                c.drawLine(prev, h * 0.3f, x, h * 0.7f, s);
                if (r.nextBoolean()) {
                    c.drawLine(prev, h * 0.7f, x, h * 0.3f, s);
                }
            }
            prev = x;
            x += (130 + r.nextFloat() * 160) * u;
        }
        s.setStrokeWidth(16 * u);
        s.setColor(0xFF10263C);
        c.drawLine(0, h * 0.30f, w, h * 0.30f, s);
        c.drawLine(0, h * 0.70f, w, h * 0.70f, s);
        // Docked cruisers, dark and huge, half lost in the haze.
        Paint dimmed = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        dimmed.setColorFilter(new LightingColorFilter(0xFF4A5C78, 0x00060E1C));
        float[][] berth = {{-0.10f, 0.36f, 0.62f}, {0.42f, 0.24f, 0.52f}, {0.70f, 0.50f, 0.70f}};
        for (int i = 0; i < berth.length; i++) {
            Bitmap cr = StarshipArt.cruiser(Math.round(w * berth[i][2]), 11 + i);
            c.drawBitmap(cr, w * berth[i][0], h * berth[i][1], dimmed);
        }
        // Haze bands and dock lights.
        for (int i = 0; i < 5; i++) {
            float y = h * (0.15f + i * 0.17f);
            f.setColor(0xFFFFFFFF);
            f.setShader(new LinearGradient(0, y - 40 * u, 0, y + 40 * u,
                    new int[] {0x005A8AB8, 0x205A8AB8, 0x005A8AB8}, null, Shader.TileMode.CLAMP));
            c.drawRect(0, y - 40 * u, w, y + 40 * u, f);
        }
        f.setShader(null);
        for (int i = 0; i < 90; i++) {
            f.setColor(r.nextInt(4) == 0 ? 0xC0FFB060 : 0xB08AD0FF);
            c.drawCircle(r.nextFloat() * w, r.nextFloat() * h, (1 + r.nextFloat() * 1.5f) * u, f);
        }
        return b;
    }

    private Bitmap buildCeiling() {
        int th = Math.round(h * 0.24f);
        Bitmap b = Bitmap.createBitmap(w, th, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        Paint f = new Paint(Paint.ANTI_ALIAS_FLAG);
        java.util.Random r = new java.util.Random(17);
        f.setColor(0xFF0A1826);
        c.drawRect(0, 0, w, th * 0.22f, f);
        float x = 40 * u;
        while (x < w - 200 * u) {
            int k = r.nextInt(3);
            if (k == 0) {
                // A gantry crane arm.
                float aw = (160 + r.nextFloat() * 160) * u;
                f.setColor(0xFF0E2032);
                c.drawRect(x, 0, x + 26 * u, th * 0.8f, f);
                c.drawRect(x, th * 0.62f, x + aw, th * 0.62f + 18 * u, f);
                f.setColor(0xFF2AE080);
                c.drawCircle(x + aw - 8 * u, th * 0.62f + 26 * u, 4 * u, f);
                x += aw + 120 * u;
            } else if (k == 1) {
                // Hanging cables.
                Paint s = new Paint(Paint.ANTI_ALIAS_FLAG);
                s.setStyle(Paint.Style.STROKE);
                s.setStrokeWidth(4 * u);
                s.setColor(0xFF12263A);
                for (int i = 0; i < 4; i++) {
                    Path cable = new Path();
                    cable.moveTo(x + i * 30 * u, 0);
                    cable.quadTo(x + i * 30 * u + 60 * u, th * (0.5f + 0.1f * i), x + i * 30 * u + 140 * u, 0);
                    c.drawPath(cable, s);
                }
                x += 260 * u;
            } else {
                // A boxy duct.
                float dw = (90 + r.nextFloat() * 120) * u;
                f.setColor(0xFF10223A);
                c.drawRect(x, 0, x + dw, th * (0.35f + r.nextFloat() * 0.25f), f);
                f.setColor(0xFF2E5270);
                c.drawRect(x, th * 0.3f, x + dw, th * 0.3f + 3 * u, f);
                x += dw + 100 * u;
            }
        }
        return b;
    }

    private Bitmap buildFloor() {
        int th = Math.round(h * 0.22f);
        Bitmap b = Bitmap.createBitmap(w, th, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        Paint f = new Paint(Paint.ANTI_ALIAS_FLAG);
        java.util.Random r = new java.util.Random(27);
        f.setColor(0xFF08121C);
        c.drawRect(0, th * 0.72f, w, th, f);
        float x = 30 * u;
        int[] crate = {0xFF3A3A2C, 0xFF24384A, 0xFF3A2A22, 0xFF22304A};
        while (x < w - 260 * u) {
            if (r.nextBoolean()) {
                // Container stacks.
                int n = 1 + r.nextInt(3);
                float cw = (120 + r.nextFloat() * 80) * u;
                for (int i = 0; i < n; i++) {
                    float ch = 46 * u;
                    float top = th * 0.72f - (i + 1) * ch;
                    f.setColor(crate[(i + Math.round(x)) % crate.length]);
                    c.drawRect(x + i * 10 * u, top, x + cw + i * 10 * u, top + ch - 3 * u, f);
                    f.setColor(0x30000000);
                    for (int j = 1; j < 6; j++) {
                        c.drawRect(x + i * 10 * u + j * cw / 6f, top, x + i * 10 * u + j * cw / 6f + 2 * u, top + ch - 3 * u, f);
                    }
                }
                x += cw + (60 + r.nextFloat() * 140) * u;
            } else {
                // A fuel tank.
                float tw = (150 + r.nextFloat() * 90) * u;
                f.setColor(0xFF162638);
                c.drawRoundRect(new RectF(x, th * 0.30f, x + tw, th * 0.72f), 40 * u, 40 * u, f);
                f.setColor(0xFF2C4660);
                c.drawRect(x + 20 * u, th * 0.36f, x + tw - 20 * u, th * 0.36f + 4 * u, f);
                f.setColor(0xFFFFB040);
                c.drawCircle(x + tw * 0.5f, th * 0.5f, 3.5f * u, f);
                x += tw + (80 + r.nextFloat() * 160) * u;
            }
        }
        return b;
    }
}

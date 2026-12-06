package com.codex.waterrowerdiagnostic;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;

/**
 * Chapter 1, THE DOORSTOP: row a battered hover-skiff across a burning battlefield at night to the
 * crashed warship on the ridge, with Varrak drones on your tail and their artillery walking shells
 * onto you.
 *
 * <p>You are on the skiff, rowing, facing backwards like every rower - which is how you see the drones.
 * Every drive is a thrust burst: the skiff lunges, its nose lifts, the thrusters flare and the dust
 * kicks up. Incoming shells are marked by a red targeting ring that chases you; out-row it and it
 * falls behind before the shell lands.
 */
final class StarshipEscape extends StarshipScene {

    private static final int EV_SHELL = 1;
    private static final float[] SHELL_AT = {0.10f, 0.25f, 0.36f, 0.59f, 0.71f, 0.83f};

    private Bitmap sky;
    private Bitmap mid;
    private Bitmap ground;
    private Bitmap skiffBmp;
    private Bitmap droneBmp;
    private Bitmap wreck;

    private float horizonY;
    private float midTop;
    private float groundTop;
    private float ppm;
    private float skiffW;
    private final float[] fireX = new float[5];
    private final float[] fireY = new float[5];
    private final float[] fireS = new float[5];

    /* simulation */
    private double worldM;
    private float push;
    private float lastDrive;
    private float pitchKick;
    private boolean drones;
    private float droneGap = 28f;
    private double nextShot;
    private double tracerAt = -10;
    private float tracerFromX;
    private float tracerFromY;
    private boolean tracerHit;
    private double closeSaidAt = -100;
    private double farSaidAt = -100;
    private boolean wasClose;
    private boolean wasFar;
    private int shellNext;
    private float retX = -1;
    private double boomAt = -10;
    private float boomX;
    private boolean boomHit;
    private float clearAccum;

    /* set pieces */
    private int piece;              // 0 none, 1 trench (surge), 2 minefield (ease)
    private double pieceAt;
    private float trenchX;
    private boolean jumped;
    private double jumpAt = -10;
    private final float[] mineX = new float[6];
    private final boolean[] mineBlown = new boolean[6];

    /* the hero on screen */
    private float skiffX;
    private float skiffY;

    StarshipEscape(StarshipGame g) {
        super(g);
    }

    @Override
    void build() {
        horizonY = h * 0.60f;
        midTop = h * 0.42f;
        groundTop = h * 0.80f;
        ppm = 70f * u;
        skiffW = 560f * u;
        sky = buildSky();
        mid = buildMid();
        ground = buildGround();
        skiffBmp = StarshipArt.skiff(Math.round(skiffW));
        droneBmp = StarshipArt.drone(Math.round(190f * u));
        wreck = StarshipArt.shipSide(Math.round(1100f * u), false);
    }

    @Override
    void release() {
        sky = null;
        mid = null;
        ground = null;
        skiffBmp = null;
        droneBmp = null;
        wreck = null;
    }

    @Override
    void enter(float prog) {
        worldM = 0;
        push = 0;
        drones = prog >= 0.18f;
        droneGap = 28f;
        nextShot = g.now() + 3;
        shellNext = 0;
        while (shellNext < SHELL_AT.length && SHELL_AT[shellNext] < prog) {
            shellNext++;
        }
        piece = 0;
        jumped = false;
        retX = -1;
        boomAt = -10;
        wasClose = false;
        wasFar = false;
        exitK = 0;
    }

    /* ================================================================ simulation ===== */

    @Override
    void step(float dt, float prog) {
        double now = g.now();
        float speed = g.boatSpeed();
        worldM += speed * dt;
        float d = g.drive();
        // Fast attack, slow release: the skiff lunges on the drive and settles through the recovery.
        push += (d - push) * Math.min(1f, dt * (d > push ? 9f : 2.2f));
        if (d > 0.12f && lastDrive <= 0.12f && g.inPlay()) {
            // The catch: a kick of dust under the hover pads.
            for (int i = 0; i < 8; i++) {
                g.fx.spawn(skiffX - skiffW * 0.2f + rnd.nextFloat() * skiffW * 0.5f, groundTop - 4 * u,
                        -120 * u - rnd.nextFloat() * 220 * u, -30 * u - rnd.nextFloat() * 60 * u,
                        0.9f, (4 + rnd.nextFloat() * 6) * u, 0x90A08060, false);
            }
        }
        lastDrive = d;
        pitchKick *= (float) Math.exp(-dt * 4);

        // Drones: closing on easy rowing, dropping back on good rowing.
        if (!drones && prog >= 0.18f) {
            drones = true;
            droneGap = 34f;
        }
        if (drones) {
            float droneSpeed = (float) (g.profileTypicalSpeed() * (0.965 + 0.015 * Math.min(2, g.ng())));
            droneGap += (speed - droneSpeed) * dt * 1.6f;
            droneGap = Math.max(5f, Math.min(46f, droneGap));
            boolean close = droneGap < 12f;
            boolean far = droneGap > 36f;
            if (close && !wasClose && now - closeSaidAt > 25 && !g.eventActive()) {
                closeSaidAt = now;
                g.say(StarshipLines.EV_A, StarshipGame.PR_EVENT);
            }
            if (far && !wasFar && now - farSaidAt > 30 && !g.eventActive()) {
                farSaidAt = now;
                g.say(StarshipLines.EV_B, StarshipGame.PR_REACT);
            }
            wasClose = close;
            wasFar = far;
            if (droneGap > 25f && g.inPlay()) {
                clearAccum += dt;
                if (clearAccum >= 10f) {
                    clearAccum = 0;
                    g.addScore(20, skiffX, skiffY - 200 * u);
                }
            }
            if (droneGap < 22f && now > nextShot) {
                nextShot = now + 1.4 + rnd.nextFloat() * 1.4;
                tracerAt = now;
                tracerHit = droneGap < 11f;
                tracerFromX = droneX(0) + 170 * u;
                tracerFromY = droneY(0, now) + 100 * u;
                if (tracerHit) {
                    g.damage(0.8f);
                    g.shake.kick(5 * u);
                    for (int i = 0; i < 6; i++) {
                        g.fx.spawn(skiffX - skiffW * 0.42f, skiffY + 120 * u, rnd.nextFloat() * 200 * u - 100 * u,
                                -rnd.nextFloat() * 200 * u, 0.4f, 2.5f * u, 0xFFFFD080, true);
                    }
                    if (rnd.nextInt(4) == 0) {
                        g.say(StarshipLines.EV_C, StarshipGame.PR_REACT);
                    }
                }
            }
        }

        // Shells.
        if (shellNext < SHELL_AT.length && prog >= SHELL_AT[shellNext] && piece == 0) {
            if (g.startEvent(EV_SHELL, "INCOMING SHELL", 8f, 0.6f, StarshipGame.EV_AVG, 0,
                    StarshipLines.WARN, StarshipLines.OK, StarshipLines.FAIL)) {
                shellNext++;
                retX = skiffX + 700 * u;
            } else if (!g.decisionActive()) {
                shellNext++;
            }
        }
        if (g.eventId() == EV_SHELL) {
            float live = g.eventLive();
            float endOff = -240f * u + 270f * u * clamp01((1.05f - live) / 0.25f);
            float desired = skiffX + lerp(700f * u, endOff, smooth(g.eventFrac()));
            retX += (desired - retX) * Math.min(1f, dt * 3f);
        }
        if (boomAt > 0) {
            boomX -= speed * ppm * dt;
        }

        // Set pieces.
        if (piece == 1) {
            trenchX -= speed * ppm * dt;
            if (!jumped && trenchX < skiffX + 80 * u) {
                jumped = true;
                jumpAt = now;
            }
            if (jumped && now - jumpAt > 1.5 && now - jumpAt < 1.55) {
                g.shake.kick(14 * u);
                pitchKick = 6f;
                for (int i = 0; i < 18; i++) {
                    g.fx.spawn(skiffX + (rnd.nextFloat() - 0.5f) * skiffW * 0.8f, groundTop,
                            (rnd.nextFloat() - 0.5f) * 500 * u, -rnd.nextFloat() * 300 * u, 1.0f,
                            (4 + rnd.nextFloat() * 6) * u, 0xB0A08060, true);
                }
            }
            if (trenchX < -400 * u) {
                piece = 0;
            }
        } else if (piece == 2) {
            boolean any = false;
            for (int i = 0; i < mineX.length; i++) {
                mineX[i] -= speed * ppm * dt;
                if (!mineBlown[i] && mineX[i] < skiffX + (i % 2 == 0 ? 160 : -60) * u) {
                    mineBlown[i] = true;
                    g.shake.kick(5 * u);
                    blast(mineX[i] + (i % 2 == 0 ? 120 : -120) * u, groundTop + 30 * u, 14, 0.7f);
                }
                if (mineX[i] > -200 * u) {
                    any = true;
                }
            }
            if (!any) {
                piece = 0;
            }
        }
    }

    float droneX(int i) {
        return skiffX - 210f * u - droneGap * 16f * u - i * 120f * u;
    }

    float droneY(int i, double now) {
        return groundTop - 300f * u - i * 110f * u + (float) Math.sin(now * 2.1 + i * 1.7) * 14f * u;
    }

    private void blast(float x, float y, int n, float life) {
        for (int i = 0; i < n; i++) {
            boolean fire = i % 3 == 0;
            g.fx.spawn(x, y, (rnd.nextFloat() - 0.5f) * 600 * u, -rnd.nextFloat() * 700 * u, life,
                    (fire ? 6 : 4 + rnd.nextFloat() * 5) * u, fire ? 0xFFFFA040 : 0xD0604030, true);
        }
    }

    @Override
    void onEvent(int id, boolean ok) {
        if (id != EV_SHELL) {
            return;
        }
        boomAt = g.now();
        boomX = retX;
        boomHit = !ok;
        blast(boomX, groundTop + 10 * u, 22, 1.1f);
        if (ok) {
            g.shake.kick(7 * u);
            g.addScore(100, skiffX, skiffY - 220 * u);
        } else {
            g.shake.kick(20 * u);
            g.hitStop = 0.12f;
            g.damage(6f);
            pitchKick = -8f;
            g.addScore(10, skiffX, skiffY - 220 * u);
        }
    }

    @Override
    float decisionAt(int i) {
        return 0.46f;
    }

    @Override
    void onDecision(int i, boolean bold) {
        pieceAt = g.now();
        if (bold) {
            piece = 1;
            trenchX = w + 300 * u;
            jumped = false;
            droneGap = Math.min(46f, droneGap + 12f);
            g.addScore(100, skiffX, skiffY - 240 * u);
        } else {
            piece = 2;
            for (int k = 0; k < mineX.length; k++) {
                mineX[k] = w + 200 * u + k * 260 * u;
                mineBlown[k] = false;
            }
            droneGap = Math.max(5f, droneGap - 8f);
        }
    }

    /* ================================================================ drawing ===== */

    @Override
    void draw(Canvas c) {
        double now = g.now();
        float prog = g.progress();
        float sdx = g.shake.dx;
        float sdy = g.shake.dy;
        float groundOff = (float) (worldM * ppm);

        // Sky: one blit.
        c.drawBitmap(sky, 0, 0, bp);
        drawWreck(c, prog, now);
        c.save();
        c.translate(sdx * 0.5f, sdy * 0.5f);
        tile(c, mid, groundOff * 0.35f, midTop);
        drawFires(c, groundOff * 0.35f, now);
        c.restore();

        c.save();
        c.translate(sdx, sdy);
        tile(c, ground, groundOff, groundTop);
        if (piece == 1) {
            drawTrench(c);
        } else if (piece == 2) {
            drawMines(c, now);
        }
        if (g.eventId() == EV_SHELL) {
            drawReticle(c, now);
        }
        drawBoom(c, now);
        if (drones) {
            drawDrones(c, now);
        }
        drawSkiff(c, now);
        c.restore();
    }

    private void drawWreck(Canvas c, float prog, double now) {
        // The crashed warship on the ridge grows as you close on it - the destination, always in view.
        float k = smooth(prog);
        float s = lerp(0.30f, 1.05f, k * k);
        float ww = wreck.getWidth() * s;
        float wh = wreck.getHeight() * s;
        float x = lerp(w * 0.70f, w * 0.48f, k);
        float base = lerp(horizonY + 6 * u, h * 0.70f, k * k);
        c.save();
        c.rotate(-7f, x + ww * 0.5f, base);
        bp.setColorFilter(dim(5));
        rf.set(x, base - wh * 0.8f, x + ww, base + wh * 0.2f);
        c.drawBitmap(wreck, null, rf, bp);
        bp.setColorFilter(null);
        // Its lights: a beacon that blinks, and the airlock lit for you near the end.
        float blink = (now % 1.6) < 0.25 ? 1f : 0f;
        if (blink > 0) {
            Fx.glow(c, x + ww * 0.54f, base - wh * 0.78f, 26 * u * (0.6f + s), 0xC0FF4A2A);
        }
        if (prog > 0.7f) {
            float a = clamp01((prog - 0.7f) / 0.1f);
            float ax = x + ww * 0.62f;
            float ay = base - wh * 0.32f;
            Fx.glow(c, ax, ay, 60 * u * s, ((int) (170 * a) << 24) | 0x7FF6FF);
            p.setStyle(Paint.Style.FILL);
            p.setColor(0xFFBFFBFF);
            rf.set(ax - 16 * u * s, ay - 26 * u * s, ax + 16 * u * s, ay + 26 * u * s);
            c.drawRect(rf, p);
        }
        c.restore();
    }

    private void drawFires(Canvas c, float offset, double now) {
        int tw = mid.getWidth();
        float off = ((offset % tw) + tw) % tw;
        for (int pass = 0; pass < 2; pass++) {
            for (int i = 0; i < fireX.length; i++) {
                float x = fireX[i] - off + pass * tw;
                if (x < -80 * u || x > w + 80 * u) {
                    continue;
                }
                float y = midTop + fireY[i];
                float f = 0.8f + 0.2f * (float) Math.sin(now * 11 + i * 3) + 0.1f * (float) Math.sin(now * 23 + i);
                float s = fireS[i] * u;
                Fx.glow(c, x, y - s * 0.6f, s * 2.4f, 0x58FF7A30);
                p.setStyle(Paint.Style.FILL);
                p.setColor(0xE0F05A20);
                rf.set(x - s * 0.45f, y - s * 1.5f * f, x + s * 0.45f, y);
                c.drawOval(rf, p);
                p.setColor(0xF0FFB040);
                rf.set(x - s * 0.28f, y - s * 1.0f * f, x + s * 0.28f, y);
                c.drawOval(rf, p);
                p.setColor(0xFFFFF0C0);
                rf.set(x - s * 0.12f, y - s * 0.5f * f, x + s * 0.12f, y);
                c.drawOval(rf, p);
            }
        }
    }

    private void drawReticle(Canvas c, double now) {
        float left = g.eventLeft();
        float gy = groundTop + 26 * u;
        float pulse = 0.5f + 0.5f * (float) Math.sin(now * (left < 2 ? 20 : 9));
        sp.setColor(0xFFFF3A2A);
        sp.setStrokeWidth((4 + 3 * pulse) * u);
        rf.set(retX - 110 * u, gy - 26 * u, retX + 110 * u, gy + 26 * u);
        c.drawOval(rf, sp);
        sp.setStrokeWidth(3 * u);
        rf.set(retX - 60 * u, gy - 13 * u, retX + 60 * u, gy + 13 * u);
        c.drawOval(rf, sp);
        c.drawLine(retX - 140 * u, gy, retX - 80 * u, gy, sp);
        c.drawLine(retX + 80 * u, gy, retX + 140 * u, gy, sp);
        // The shell itself, falling in the last second and a half.
        if (left < 1.5f) {
            float k = 1f - left / 1.5f;
            float sx = retX + (1f - k) * 220 * u;
            float sy = lerp(-40 * u, gy, k * k);
            sp.setColor(0xB0FFD0A0);
            sp.setStrokeWidth(6 * u);
            c.drawLine(sx + 60 * u, sy - 160 * u, sx, sy, sp);
            Fx.glow(c, sx, sy, 34 * u, 0xD0FFE0A0);
        }
    }

    private void drawBoom(Canvas c, double now) {
        double age = now - boomAt;
        if (age < 0 || age > 1.2) {
            return;
        }
        float k = (float) (age / 1.2);
        float gy = groundTop + 10 * u;
        if (age < 0.35) {
            Fx.glow(c, boomX, gy - 40 * u, (160 + 200 * k) * u, ((int) (220 * (1 - age / 0.35)) << 24) | 0xFFB050);
        }
        sp.setColor(((int) (200 * (1 - k)) << 24) | 0xFFE0C0);
        sp.setStrokeWidth(5 * u);
        rf.set(boomX - 320 * u * k, gy - 60 * u * k, boomX + 320 * u * k, gy + 60 * u * k);
        c.drawOval(rf, sp);
        // Smoke column.
        p.setStyle(Paint.Style.FILL);
        p.setColor(((int) (150 * (1 - k)) << 24) | 0x2A2020);
        c.drawCircle(boomX, gy - 80 * u - 160 * u * k, (50 + 70 * k) * u, p);
    }

    private void drawDrones(Canvas c, double now) {
        for (int i = 1; i >= 0; i--) {
            float x = droneX(i);
            float y = droneY(i, now);
            if (x < -droneBmp.getWidth() || x > w) {
                continue;
            }
            c.drawBitmap(droneBmp, x, y, bp);
            float ex = x + droneBmp.getWidth() * (184f / 220f);
            float ey = y + droneBmp.getHeight() * (70f / 136f);
            float closeK = clamp01((22f - droneGap) / 14f);
            Fx.glow(c, ex, ey, (22 + 20 * closeK) * u, 0xE0FF3020);
            p.setStyle(Paint.Style.FILL);
            p.setColor(0xFFFFB0A0);
            c.drawCircle(ex, ey, 5 * u, p);
            // A searchlight cone from the lead drone onto the skiff when it is close.
            if (i == 0 && closeK > 0) {
                p.setColor(((int) (40 * closeK) << 24) | 0xFFE0C0);
                path.rewind();
                path.moveTo(ex, ey);
                path.lineTo(skiffX - skiffW * 0.2f, skiffY + skiffW * 0.22f);
                path.lineTo(skiffX + skiffW * 0.15f, skiffY + skiffW * 0.32f);
                path.close();
                c.drawPath(path, p);
            }
        }
        double age = g.now() - tracerAt;
        if (age >= 0 && age < 0.25) {
            float k = (float) (age / 0.25);
            float tx = tracerHit ? skiffX - skiffW * 0.4f : skiffX + 200 * u;
            float ty = tracerHit ? skiffY + 120 * u : skiffY - 60 * u;
            float hx = lerp(tracerFromX, tx, k);
            float hy = lerp(tracerFromY, ty, k);
            sp.setColor(0xFFFFE070);
            sp.setStrokeWidth(4 * u);
            c.drawLine(lerp(tracerFromX, tx, Math.max(0, k - 0.3f)), lerp(tracerFromY, ty, Math.max(0, k - 0.3f)), hx, hy, sp);
        }
    }

    private void drawSkiff(Canvas c, double now) {
        float prog = g.progress();
        float bob = (float) Math.sin(now * 2.3) * 5 * u;
        float jump = 0;
        if (piece == 1 && jumped) {
            float t = (float) ((now - jumpAt) / 1.5);
            if (t < 1f) {
                jump = 4f * t * (1f - t) * 170f * u;
            }
        }
        float lead = (g.powerK - 1f) * 120f * u;
        skiffX = w * 0.44f + 70f * u * push + Math.max(-90f * u, Math.min(110f * u, lead)) + exitK * w;
        float sh = skiffBmp.getHeight();
        skiffY = groundTop - sh - 26f * u + bob - jump;
        float pitch = -4.5f * push + pitchKick + (piece == 1 && jumped && jump > 0 ? -9f : 0f);
        float left = skiffX - skiffW * 0.5f;
        // Hover glow on the ground, then the thrust.
        p.setStyle(Paint.Style.FILL);
        float hg = clamp01(1f - jump / (200f * u));
        p.setColor(((int) (90 * hg) << 24) | 0x6FE8FF);
        rf.set(left + skiffW * 0.18f, groundTop - 10 * u, left + skiffW * 0.82f, groundTop + 16 * u);
        c.drawOval(rf, p);
        c.save();
        c.rotate(pitch, skiffX, skiffY + sh * 0.6f);
        c.translate(left, skiffY);
        float thrust = (30f + 150f * push * (0.55f + 0.45f * Math.min(1.4f, g.powerK))) * u;
        for (int i = 0; i < 2; i++) {
            float ny = sh * StarshipArt.SKIFF_NOZZLES[i * 2 + 1];
            flame(c, 2 * u, ny, thrust * (i == 0 ? 1f : 0.85f), 11 * u, 0xC0FF6A20, 0xE0FFC040);
        }
        for (int i = 0; i < 2; i++) {
            float px = skiffW * StarshipArt.SKIFF_PADS[i * 2];
            p.setColor(0xA06FE8FF);
            rf.set(px - 44 * u, sh * 0.80f, px + 44 * u, sh * 0.86f);
            c.drawOval(rf, p);
        }
        c.drawBitmap(skiffBmp, 0, 0, bp);
        // The hero, rowing, facing the stern - and the drones.
        float ks = skiffW / 600f;
        drawRower(c, 132 * ks, 102 * ks, 150 * u, g.drive(), -1, 0xFF7A8460, 0xFF4A5238, 0xFFE07A30);
        // The cable from the handle to the fan housing.
        sp.setColor(0xFF2A2C26);
        sp.setStrokeWidth(3 * u);
        c.drawLine(handX, handY, 70 * ks, 88 * ks, sp);
        // Wedge's eye on the nose, lit while it talks.
        float mx = skiffW * StarshipArt.SKIFF_AI_X;
        float my = sh * StarshipArt.SKIFF_AI_Y;
        StarshipArt.drawWedgeEye(c, p, mx, my, ks * StarshipArt.SKIFF_AI_S, 0.35f + 0.65f * g.aiTalk());
        c.restore();
    }

    private void drawTrench(Canvas c) {
        float tw = 260 * u;
        float x = trenchX;
        if (x > w + tw || x < -tw) {
            return;
        }
        p.setStyle(Paint.Style.FILL);
        p.setColor(0xFF050303);
        path.rewind();
        path.moveTo(x - tw * 0.5f, groundTop + 2 * u);
        path.lineTo(x - tw * 0.38f, groundTop + 30 * u);
        path.lineTo(x - tw * 0.30f, h);
        path.lineTo(x + tw * 0.32f, h);
        path.lineTo(x + tw * 0.40f, groundTop + 24 * u);
        path.lineTo(x + tw * 0.5f, groundTop + 2 * u);
        path.close();
        c.drawPath(path, p);
        Fx.glow(c, x, h - 20 * u, 120 * u, 0x70FF5020);
        sp.setColor(0xFFB8502A);
        sp.setStrokeWidth(3 * u);
        c.drawLine(x - tw * 0.5f, groundTop + 2 * u, x - tw * 0.38f, groundTop + 30 * u, sp);
        c.drawLine(x + tw * 0.5f, groundTop + 2 * u, x + tw * 0.40f, groundTop + 24 * u, sp);
    }

    private void drawMines(Canvas c, double now) {
        boolean on = (now % 0.5) < 0.25;
        for (int i = 0; i < mineX.length; i++) {
            if (mineBlown[i] || mineX[i] < -50 * u || mineX[i] > w + 50 * u) {
                continue;
            }
            float y = groundTop + (i % 2 == 0 ? 40 : 70) * u;
            p.setStyle(Paint.Style.FILL);
            p.setColor(0xFF2A2420);
            rf.set(mineX[i] - 22 * u, y - 10 * u, mineX[i] + 22 * u, y + 6 * u);
            c.drawOval(rf, p);
            if (on) {
                Fx.glow(c, mineX[i], y - 8 * u, 20 * u, 0xE0FF2010);
            }
        }
    }

    @Override
    void drawResolve(Canvas c, float t) {
        // The skiff shoots into the airlock and the light swallows it.
        exitK = t * t;
        float a = clamp01((t - 0.55f) / 0.45f);
        if (a > 0) {
            p.setStyle(Paint.Style.FILL);
            p.setColor(((int) (255 * a) << 24) | 0xE8FFFF);
            c.drawRect(0, 0, w, h, p);
        }
    }

    private float exitK;

    /* ================================================================ bitmaps ===== */

    private Bitmap buildSky() {
        Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        Paint f = new Paint(Paint.ANTI_ALIAS_FLAG);
        f.setColor(0xFFFFFFFF);
        f.setShader(new LinearGradient(0, 0, 0, h,
                new int[] {0xFF06080F, 0xFF170C20, 0xFF4A1A22, 0xFFC0522A, 0xFF3A1A14, 0xFF140A08},
                new float[] {0f, 0.30f, 0.48f, 0.60f, 0.64f, 1f}, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, f);
        f.setShader(null);
        stars(c, w, h, h * 0.36f, 170, 41);
        // Two moons.
        float mx = w * 0.66f;
        float my = h * 0.17f;
        float mr = 64 * u;
        f.setColor(0xFFFFFFFF);
        f.setShader(new RadialGradient(mx - mr * 0.3f, my - mr * 0.3f, mr * 1.3f, 0xFFF4E2C8, 0xFF8A6A58,
                Shader.TileMode.CLAMP));
        c.drawCircle(mx, my, mr, f);
        f.setShader(null);
        f.setColor(0x30402010);
        c.drawCircle(mx + mr * 0.25f, my - mr * 0.2f, mr * 0.22f, f);
        c.drawCircle(mx - mr * 0.35f, my + mr * 0.3f, mr * 0.15f, f);
        f.setColor(0x50201018);
        c.drawCircle(mx + mr * 0.35f, my + mr * 0.15f, mr * 0.92f, f);
        f.setColor(0xFFE09A7A);
        c.drawCircle(w * 0.75f, h * 0.10f, 16 * u, f);
        java.util.Random r = new java.util.Random(77);
        // Searchlights from the city.
        for (int i = 0; i < 3; i++) {
            float bx = w * (0.12f + i * 0.17f);
            Path beam = new Path();
            beam.moveTo(bx - 6 * u, h * 0.56f);
            beam.lineTo(bx + 6 * u, h * 0.56f);
            float tilt = (i - 1) * 0.25f * w + 0.05f * w;
            beam.lineTo(bx + tilt + 70 * u, 0);
            beam.lineTo(bx + tilt - 30 * u, 0);
            beam.close();
            f.setColor(0xFFFFFFFF);
            f.setShader(new LinearGradient(0, h * 0.56f, 0, 0, 0x30FFE8C0, 0x00FFE8C0, Shader.TileMode.CLAMP));
            c.drawPath(beam, f);
        }
        f.setShader(null);
        // Far ridge.
        Path ridge = new Path();
        ridge.moveTo(0, h);
        ridge.lineTo(0, h * 0.56f);
        for (int i = 0; i <= 24; i++) {
            float x = w * i / 24f;
            float y = h * (0.535f + 0.035f * (float) Math.sin(i * 1.3) + 0.02f * r.nextFloat());
            ridge.lineTo(x, y);
        }
        ridge.lineTo(w, h);
        ridge.close();
        f.setColor(0xFF2A1218);
        c.drawPath(ridge, f);
        // The burning city along the horizon.
        for (int i = 0; i < 46; i++) {
            float x = w * 0.02f + r.nextFloat() * w * 0.56f;
            float bw = (16 + r.nextFloat() * 40) * u;
            float top = h * (0.50f + r.nextFloat() * 0.07f);
            f.setColor(0xFF150A0E);
            c.drawRect(x, top, x + bw, h * 0.62f, f);
            if (r.nextInt(3) == 0) {
                // Broken top.
                Path cut = new Path();
                cut.moveTo(x, top);
                cut.lineTo(x + bw * 0.5f, top - 10 * u);
                cut.lineTo(x + bw, top + 6 * u);
                cut.close();
                c.drawPath(cut, f);
            }
            f.setColor(0xC0FF9A40);
            for (int j = 0; j < 4; j++) {
                if (r.nextInt(3) == 0) {
                    float wx = x + 4 * u + r.nextFloat() * (bw - 8 * u);
                    float wy = top + 6 * u + r.nextFloat() * (h * 0.6f - top - 10 * u);
                    c.drawRect(wx, wy, wx + 3 * u, wy + 3 * u, f);
                }
            }
        }
        // Fires on the horizon and their smoke.
        for (int i = 0; i < 6; i++) {
            float x = w * (0.05f + r.nextFloat() * 0.5f);
            float y = h * (0.56f + r.nextFloat() * 0.04f);
            f.setColor(0xFFFFFFFF);
            f.setShader(new RadialGradient(x, y, 90 * u, 0x90FF6A20, 0x00FF6A20, Shader.TileMode.CLAMP));
            c.drawCircle(x, y, 90 * u, f);
            f.setShader(null);
            for (int k = 0; k < 9; k++) {
                float sy = y - k * 32 * u;
                float sx = x - k * k * 3.2f * u;
                f.setColor(0x1E2A1A1C);
                c.drawCircle(sx, sy, (24 + k * 9) * u, f);
            }
        }
        // Near ridge, where the wreck lies.
        Path near = new Path();
        near.moveTo(0, h);
        near.lineTo(0, h * 0.62f);
        for (int i = 0; i <= 16; i++) {
            float x = w * i / 16f;
            float y = h * (0.60f + 0.018f * (float) Math.sin(i * 0.9 + 1));
            near.lineTo(x, y);
        }
        near.lineTo(w, h);
        near.close();
        f.setColor(0xFF1A0C0E);
        c.drawPath(near, f);
        return b;
    }

    private Bitmap buildMid() {
        int tw = w;
        int th = Math.round(groundTop - midTop + 20 * u);
        Bitmap b = Bitmap.createBitmap(tw, th, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        Paint f = new Paint(Paint.ANTI_ALIAS_FLAG);
        Paint rim = new Paint(Paint.ANTI_ALIAS_FLAG);
        rim.setStyle(Paint.Style.STROKE);
        rim.setStrokeWidth(2.5f * u);
        rim.setColor(0xA0D0602A);
        java.util.Random r = new java.util.Random(13);
        int dark = 0xFF130B0C;
        float base = th - 20 * u;
        // Rubble line along the bottom, seamless.
        Path rub = new Path();
        rub.moveTo(0, th);
        for (int i = 0; i <= 40; i++) {
            float x = tw * i / 40f;
            float y = base - (10 + 12 * (float) Math.abs(Math.sin(i * 2.7))) * u;
            if (i == 0 || i == 40) {
                y = base - 14 * u;
            }
            rub.lineTo(x, y);
        }
        rub.lineTo(tw, th);
        rub.close();
        f.setColor(dark);
        c.drawPath(rub, f);
        float x = 60 * u;
        int kind = 0;
        int fires = 0;
        while (x < tw - 260 * u) {
            float sw;
            if (kind % 4 == 0) {
                // Broken wall with windows.
                sw = (120 + r.nextFloat() * 120) * u;
                float top = base - (110 + r.nextFloat() * 120) * u;
                Path wall = new Path();
                wall.moveTo(x, base);
                wall.lineTo(x, top + 20 * u);
                wall.lineTo(x + sw * 0.3f, top);
                wall.lineTo(x + sw * 0.45f, top + 34 * u);
                wall.lineTo(x + sw * 0.7f, top + 12 * u);
                wall.lineTo(x + sw, top + 60 * u);
                wall.lineTo(x + sw, base);
                wall.close();
                f.setColor(dark);
                c.drawPath(wall, f);
                c.drawLine(x, top + 20 * u, x + sw * 0.3f, top, rim);
                c.drawLine(x + sw * 0.45f, top + 34 * u, x + sw * 0.7f, top + 12 * u, rim);
                f.setColor(0xFF2A1A16);
                for (int j = 0; j < 3; j++) {
                    float wx = x + sw * (0.15f + j * 0.28f);
                    c.drawRect(wx, top + 70 * u, wx + 20 * u, top + 100 * u, f);
                }
            } else if (kind % 4 == 1) {
                // A wrecked tank.
                sw = 220 * u;
                f.setColor(dark);
                c.drawRoundRect(new RectF(x, base - 60 * u, x + sw, base), 14 * u, 14 * u, f);
                c.drawRoundRect(new RectF(x + 50 * u, base - 100 * u, x + 150 * u, base - 56 * u), 12 * u, 12 * u, f);
                Paint barrel = new Paint(Paint.ANTI_ALIAS_FLAG);
                barrel.setStyle(Paint.Style.STROKE);
                barrel.setStrokeWidth(10 * u);
                barrel.setColor(dark);
                c.drawLine(x + 140 * u, base - 82 * u, x + 230 * u, base - 130 * u, barrel);
                c.drawLine(x + 52 * u, base - 98 * u, x + 148 * u, base - 98 * u, rim);
            } else if (kind % 4 == 2) {
                // Twisted girders.
                sw = 140 * u;
                Paint gir = new Paint(Paint.ANTI_ALIAS_FLAG);
                gir.setStyle(Paint.Style.STROKE);
                gir.setStrokeWidth(9 * u);
                gir.setColor(dark);
                c.drawLine(x, base, x + 40 * u, base - 170 * u, gir);
                c.drawLine(x + 40 * u, base - 170 * u, x + 120 * u, base - 140 * u, gir);
                c.drawLine(x + 70 * u, base, x + 90 * u, base - 150 * u, gir);
                c.drawLine(x + 40 * u, base - 168 * u, x + 120 * u, base - 138 * u, rim);
            } else {
                // A tower stump.
                sw = 80 * u;
                float top = base - (200 + r.nextFloat() * 60) * u;
                f.setColor(dark);
                c.drawRect(x, top, x + sw, base, f);
                Path broken = new Path();
                broken.moveTo(x, top);
                broken.lineTo(x + sw * 0.4f, top - 30 * u);
                broken.lineTo(x + sw, top + 10 * u);
                broken.close();
                c.drawPath(broken, f);
                c.drawLine(x, top, x + sw * 0.4f, top - 30 * u, rim);
            }
            if (fires < fireX.length && kind % 2 == 0) {
                fireX[fires] = x + sw * 0.5f;
                fireY[fires] = base - (kind % 4 == 0 ? 20 : 10) * u;
                fireS[fires] = 40 + r.nextFloat() * 30;
                fires++;
            }
            x += sw + (90 + r.nextFloat() * 220) * u;
            kind++;
        }
        while (fires < fireX.length) {
            fireX[fires] = tw * (0.2f + 0.15f * fires);
            fireY[fires] = base - 12 * u;
            fireS[fires] = 34;
            fires++;
        }
        return b;
    }

    private Bitmap buildGround() {
        int tw = w;
        int th = Math.round(h - groundTop + 4);
        Bitmap b = Bitmap.createBitmap(tw, th, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        Paint f = new Paint(Paint.ANTI_ALIAS_FLAG);
        Path top = new Path();
        top.moveTo(0, th);
        for (int i = 0; i <= 60; i++) {
            float x = tw * i / 60f;
            float y = (6 + 4 * (float) Math.sin(i * Math.PI * 2 * 5 / 60.0) + 3 * (float) Math.sin(i * Math.PI * 2 * 11 / 60.0)) * u;
            top.lineTo(x, y);
        }
        top.lineTo(tw, th);
        top.close();
        f.setColor(0xFFFFFFFF);
        f.setShader(new LinearGradient(0, 0, 0, th, 0xFF4A2C1C, 0xFF140A06, Shader.TileMode.CLAMP));
        c.drawPath(top, f);
        f.setShader(null);
        java.util.Random r = new java.util.Random(23);
        // Tracks.
        f.setColor(0x30000000);
        c.drawRect(0, th * 0.38f, tw, th * 0.38f + 5 * u, f);
        c.drawRect(0, th * 0.52f, tw, th * 0.52f + 5 * u, f);
        for (int i = 0; i < 70; i++) {
            float x = 20 * u + r.nextFloat() * (tw - 40 * u);
            float y = 14 * u + r.nextFloat() * (th - 20 * u);
            float s = (3 + r.nextFloat() * 12) * u * (0.5f + y / th);
            int k = r.nextInt(6);
            f.setColor(k == 0 ? 0xFF1A0E08 : k == 1 ? 0xFF5A3A28 : k == 2 ? 0x50000000 : 0xFF2A1A12);
            c.drawOval(new RectF(x - s, y - s * 0.5f, x + s, y + s * 0.5f), f);
        }
        for (int i = 0; i < 18; i++) {
            float x = 20 * u + r.nextFloat() * (tw - 40 * u);
            float y = 20 * u + r.nextFloat() * (th - 30 * u);
            f.setColor(0xD0FF7A30);
            c.drawCircle(x, y, 1.8f * u, f);
        }
        return b;
    }
}

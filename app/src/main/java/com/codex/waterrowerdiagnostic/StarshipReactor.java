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
 * Chapter 2, WAKE THE BEAST: inside the dead warship. Wedge has wired a crew exercise frame to the
 * reactor, so you row it awake.
 *
 * <p>You are big on the frame at the left (the stroke is the story here), Wedge watches from its
 * console, and the reactor ring fills the right of the chamber. Every catch flashes the flywheel
 * housing at your feet, and every stroke sends a pulse of light down the fat conduit into the ring, which swells and brightens; the plasma spins
 * faster as the charge climbs; each eighth of charge brings another section of the ship online and
 * the chamber lights come up with it. Varrak boarders cut through the hatch on the right - feed the
 * turret - and the reactor stalls twice and needs a kick.
 */
final class StarshipReactor extends StarshipScene {

    private static final int EV_DOOR = 1;
    private static final int EV_STALL = 2;
    private static final float[] DOOR_AT = {0.19f, 0.62f, 0.84f};
    private static final float[] STALL_AT = {0.34f, 0.74f};

    private Bitmap back;
    private float ringX;
    private float ringY;
    private float ringR;
    private float frameFootX;
    private float frameY;
    private float flyX;
    private float flyY;
    private float doorX;
    private float doorY;
    private float doorR;
    private float turretX;
    private float turretY;
    private float aiX;
    private float aiY;
    private float aiS;
    private float heroS;
    private float flyR;
    private float lastDrive;
    private double catchAt = -10;
    private final float[] cable = new float[40];
    private final float[] cableLines = new float[19 * 4];
    private final float[] strips = new float[40];
    private final float[] bolt = new float[64];
    private double boltAt;

    /* simulation */
    private float charge;
    private int sections;
    private float push;
    private float rot;
    private float wheel;
    private int doorNext;
    private int stallNext;
    private final float[] pulseT = new float[6];
    private int pulseNext;
    private double breachAt = -100;
    private boolean breachOk;
    private double flareAt = -100;
    private boolean hot;
    private double kickAt = -100;

    StarshipReactor(StarshipGame g) {
        super(g);
    }

    @Override
    void build() {
        // The hero is the story here, so the frame is big and forward on the left, and the reactor
        // sits right of centre with a fat conduit between them that every drive lights up.
        ringX = w * 0.67f;
        ringY = h * 0.50f;
        ringR = h * 0.40f;
        heroS = 300f * u;
        frameFootX = w * 0.36f;
        frameY = h * 0.87f;
        flyX = frameFootX + 92 * u;
        flyY = frameY - 58 * u;
        flyR = 70 * u;
        doorX = w * 0.935f;
        doorY = h * 0.63f;
        doorR = 120f * u;
        turretX = w * 0.90f;
        turretY = h * 0.33f;
        aiX = w * 0.11f;
        aiY = h * 0.60f;
        aiS = 2.6f * u;
        // The conduit: out of the flywheel housing, down across the floor, up into the ring.
        float x0 = flyX + flyR * 0.8f;
        float y0 = flyY + flyR * 0.4f;
        float cx = ringX - ringR * 0.95f;
        float cy = h * 1.08f;
        float x1 = ringX - ringR * 0.60f;
        float y1 = ringY + ringR * 0.74f;
        for (int i = 0; i < 20; i++) {
            float t = i / 19f;
            float a = (1 - t) * (1 - t);
            float b = 2 * t * (1 - t);
            float d = t * t;
            cable[i * 2] = a * x0 + b * cx + d * x1;
            cable[i * 2 + 1] = a * y0 + b * cy + d * y1;
        }
        for (int i = 0; i < 19; i++) {
            cableLines[i * 4] = cable[i * 2];
            cableLines[i * 4 + 1] = cable[i * 2 + 1];
            cableLines[i * 4 + 2] = cable[i * 2 + 2];
            cableLines[i * 4 + 3] = cable[i * 2 + 3];
        }
        // Wall light strips: a row high on the left wall, a short one right of the ring.
        for (int i = 0; i < 10; i++) {
            boolean left = i < 5;
            float x = left ? w * (0.04f + i * 0.062f) : w * (0.84f + (i - 5) * 0.03f);
            float y = h * (left ? 0.19f : 0.20f) + (i % 2) * 14 * u;
            strips[i * 4] = x;
            strips[i * 4 + 1] = y;
            strips[i * 4 + 2] = x + (left ? 80 : 40) * u;
            strips[i * 4 + 3] = y + 12 * u;
        }
        back = buildBack();
    }

    @Override
    void release() {
        back = null;
    }

    @Override
    void enter(float prog) {
        // Resumed part-way: assume the work was done at a typical pace.
        charge = Math.min(100f, prog * 100f / 0.9f);
        sections = Math.min(8, (int) (charge / 12.5f));
        g.markUsed(StarshipLines.EV_D, sections);
        doorNext = 0;
        while (doorNext < DOOR_AT.length && DOOR_AT[doorNext] < prog) {
            doorNext++;
        }
        stallNext = 0;
        while (stallNext < STALL_AT.length && STALL_AT[stallNext] < prog) {
            stallNext++;
        }
        breachAt = -100;
        flareAt = -100;
        for (int i = 0; i < pulseT.length; i++) {
            pulseT[i] = -1;
        }
    }

    @Override
    void step(float dt, float prog) {
        double now = g.now();
        float d = g.drive();
        push += (d - push) * Math.min(1f, dt * (d > push ? 9f : 2.5f));
        if (d > 0.12f && lastDrive <= 0.12f) {
            catchAt = now;
        }
        lastDrive = d;
        boolean rowing = now - g.lastStrokeAt < 5;
        if (!rowing) {
            charge = Math.max(0f, charge - dt * 0.05f);
        }
        float c01 = charge / 100f;
        boolean stalled = g.eventId() == EV_STALL;
        rot += dt * (stalled ? 12f : 40f + 380f * c01 + 160f * push);
        wheel += dt * g.boatSpeed() * 220f;
        for (int i = 0; i < pulseT.length; i++) {
            if (pulseT[i] >= 0) {
                pulseT[i] += dt / 0.9f;
                if (pulseT[i] > 1f) {
                    pulseT[i] = -1;
                }
            }
        }
        int lit = Math.min(8, (int) (charge / 12.5f));
        if (lit > sections) {
            sections = lit;
            if (g.inPlay()) {
                g.sayNext(StarshipLines.EV_D, StarshipGame.PR_EVENT);
                g.addScore(40, w * 0.86f, h * 0.30f);
                flareAt = now;
            }
        }
        // Challenges.
        if (doorNext < DOOR_AT.length && prog >= DOOR_AT[doorNext]) {
            if (g.startEvent(EV_DOOR, "BOARDERS AT THE HATCH", 12f, 0.6f, StarshipGame.EV_AVG, 0,
                    StarshipLines.WARN, StarshipLines.OK, StarshipLines.FAIL)) {
                doorNext++;
            } else if (!g.decisionActive() && !g.eventActive()) {
                doorNext++;
            }
        }
        if (stallNext < STALL_AT.length && prog >= STALL_AT[stallNext]) {
            if (g.startEvent(EV_STALL, "FLUX STALL - KICK IT", 10f, 0.62f, StarshipGame.EV_COUNT, 3,
                    StarshipLines.EV_A, StarshipLines.EV_B, StarshipLines.EV_C)) {
                stallNext++;
            } else if (!g.decisionActive() && !g.eventActive()) {
                stallNext++;
            }
        }
        // Torch sparks while they cut.
        if (g.eventId() == EV_DOOR) {
            double a = Math.toRadians(-90 + 360 * g.eventFrac());
            float sx = doorX + (float) Math.cos(a) * doorR;
            float sy = doorY + (float) Math.sin(a) * doorR;
            if (rnd.nextFloat() < 0.7f) {
                g.fx.spawn(sx, sy, (rnd.nextFloat() - 0.7f) * 260 * u, -rnd.nextFloat() * 200 * u, 0.5f,
                        2.2f * u, 0xFFFFD080, true);
            }
        }
        if (now - boltAt > 0.07) {
            boltAt = now;
            makeBolt();
        }
    }

    private void makeBolt() {
        // A jagged arc from the ring's inner edge to the core, re-rolled a dozen times a second.
        double a = rnd.nextFloat() * Math.PI * 2;
        float x0 = ringX + (float) Math.cos(a) * ringR * 0.74f;
        float y0 = ringY + (float) Math.sin(a) * ringR * 0.80f;
        float px = x0;
        float py = y0;
        for (int i = 0; i < 8; i++) {
            float t = (i + 1) / 8f;
            float x = lerp(x0, ringX, t) + (rnd.nextFloat() - 0.5f) * 40 * u * (1 - t);
            float y = lerp(y0, ringY, t) + (rnd.nextFloat() - 0.5f) * 40 * u * (1 - t);
            bolt[i * 4] = px;
            bolt[i * 4 + 1] = py;
            bolt[i * 4 + 2] = x;
            bolt[i * 4 + 3] = y;
            px = x;
            py = y;
        }
    }

    @Override
    void onStroke(double watts, double k) {
        float add = (float) (0.78 * Math.min(1.8, k));
        if (g.eventId() == EV_STALL) {
            add *= 0.5f;
            if (watts >= g.typicalWatts() * 1.0) {
                kickAt = g.now();
                g.shake.kick(6 * u);
            }
        }
        charge = Math.min(100f, charge + add);
        pulseT[pulseNext] = 0;
        pulseNext = (pulseNext + 1) % pulseT.length;
    }

    @Override
    void onEvent(int id, boolean ok) {
        if (id == EV_DOOR) {
            breachAt = g.now();
            breachOk = ok;
            g.shake.kick((ok ? 10 : 16) * u);
            if (ok) {
                g.addScore(100, doorX - 120 * u, doorY - 160 * u);
                for (int i = 0; i < 20; i++) {
                    g.fx.spawn(doorX, doorY, (rnd.nextFloat() - 0.5f) * 700 * u, (rnd.nextFloat() - 0.6f) * 600 * u,
                            0.8f, 3 * u, 0xFFBFFBFF, true);
                }
            } else {
                g.damage(4f);
                charge = Math.max(0f, charge - 3f);
                g.addScore(10, doorX - 120 * u, doorY - 160 * u);
            }
        } else if (id == EV_STALL) {
            if (ok) {
                flareAt = g.now();
                g.addScore(100, ringX, ringY - ringR - 10 * u);
            } else {
                charge = Math.max(0f, charge - 5f);
                g.addScore(10, ringX, ringY - ringR - 10 * u);
            }
        }
    }

    @Override
    float decisionAt(int i) {
        return 0.47f;
    }

    @Override
    void onDecision(int i, boolean bold) {
        hot = bold;
        flareAt = g.now();
        if (bold) {
            charge = Math.min(100f, charge + 12f);
            g.shake.kick(18 * u);
            g.damage(2f);
            // The pipe that bursts. Ignore that pipe.
            for (int k = 0; k < 30; k++) {
                g.fx.spawn(w * 0.20f, h * 0.12f, (rnd.nextFloat() - 0.3f) * 300 * u, rnd.nextFloat() * 200 * u,
                        1.4f, (6 + rnd.nextFloat() * 8) * u, 0x70E8F0F8, false);
            }
        } else {
            charge = Math.min(100f, charge + 5f);
        }
    }

    /* ================================================================ drawing ===== */

    @Override
    void draw(Canvas c) {
        double now = g.now();
        float c01 = charge / 100f;
        boolean stalled = g.eventId() == EV_STALL;
        float flare = (float) Math.max(0, 1 - (now - flareAt) / 1.2);
        float kick = (float) Math.max(0, 1 - (now - kickAt) / 0.5);
        c.save();
        c.translate(g.shake.dx, g.shake.dy);
        // The chamber, lit by how much of the ship is awake.
        int level = 5 + Math.round(sections * 1.4f + push * 1.5f + flare * 3f);
        bp.setColorFilter(dim(level));
        c.drawBitmap(back, 0, 0, bp);
        bp.setColorFilter(null);
        drawStrips(c, now);
        drawRing(c, now, c01, stalled, flare, kick);
        drawCable(c);
        drawDoor(c, now);
        drawTurret(c, now);
        drawFrame(c, now);
        c.restore();
    }

    private void drawStrips(Canvas c, double now) {
        int on = Math.min(10, Math.round(sections * 1.25f));
        p.setStyle(Paint.Style.FILL);
        for (int i = 0; i < 10; i++) {
            boolean lit = i < on;
            p.setColor(lit ? 0xFFBFF6FF : 0xFF1A222C);
            c.drawRect(strips[i * 4], strips[i * 4 + 1], strips[i * 4 + 2], strips[i * 4 + 3], p);
            if (lit && i % 2 == 0) {
                Fx.glow(c, (strips[i * 4] + strips[i * 4 + 2]) * 0.5f, strips[i * 4 + 1] + 5 * u, 50 * u, 0x405FE8FF);
            }
        }
    }

    private void drawRing(Canvas c, double now, float c01, boolean stalled, float flare, float kick) {
        float pump = 1f + 0.05f * push + 0.04f * flare + 0.03f * kick;
        float rx = ringR * 0.80f * 0.92f * pump;
        float ry = ringR * 0.80f * pump;
        int hue = stalled ? 0xFF5A3A : 0x6FF0FF;
        // The core.
        float core = (50 + 150 * c01 + 70 * push + 120 * flare) * u;
        Fx.glow(c, ringX, ringY, core * 1.6f, ((int) (60 + 120 * Math.min(1f, c01 + flare)) << 24) | hue);
        p.setStyle(Paint.Style.FILL);
        p.setColor(((int) (120 + 135 * Math.min(1f, c01 + push * 0.3f)) << 24) | 0xE8FFFF);
        c.drawCircle(ringX, ringY, (14 + 40 * c01 + 14 * push) * u, p);
        // Plasma in the ring's channel: a broad glow band and a hot core line.
        sp.setStyle(Paint.Style.STROKE);
        sp.setColor(((int) (60 + 150 * Math.min(1f, c01 + 0.4f * push)) << 24) | hue);
        sp.setStrokeWidth((10 + 26 * c01 + 18 * push + 20 * flare) * u);
        rf.set(ringX - rx, ringY - ry, ringX + rx, ringY + ry);
        c.drawOval(rf, sp);
        sp.setColor(((int) (90 + 160 * c01) << 24) | 0xFFFFFF);
        sp.setStrokeWidth((2 + 4 * c01 + 3 * push) * u);
        c.drawOval(rf, sp);
        // Six bright knots racing round the channel.
        sp.setColor(stalled ? 0xFFFFB090 : 0xFFFFFFFF);
        sp.setStrokeWidth((7 + 6 * c01) * u);
        for (int i = 0; i < 6; i++) {
            c.drawArc(rf, rot + i * 60f, 10f + 18f * c01, false, sp);
        }
        // Arcs to the core once there is real power in it.
        if (c01 > 0.4f || flare > 0.2f) {
            sp.setColor(((int) (160 * Math.min(1f, (c01 - 0.4f) * 2 + flare)) << 24) | 0xDFFFFF);
            sp.setStrokeWidth(3 * u);
            c.drawLines(bolt, 0, 32, sp);
        }
        if (flare > 0) {
            sp.setColor(((int) (220 * flare) << 24) | 0xFFFFFF);
            sp.setStrokeWidth(8 * u);
            float k = 1f + (1f - flare) * 0.6f;
            rf.set(ringX - rx * k, ringY - ry * k, ringX + rx * k, ringY + ry * k);
            c.drawOval(rf, sp);
        }
    }

    private void drawCable(Canvas c) {
        // The conduit's core glows with the charge, and flashes along its length on the drive.
        float c01 = charge / 100f;
        sp.setColor(((int) (70 + 120 * Math.min(1f, c01 + 0.5f * push)) << 24) | 0x6FF0FF);
        sp.setStrokeWidth((5 + 5 * push) * u);
        c.drawLines(cableLines, 0, cableLines.length, sp);
        p.setStyle(Paint.Style.FILL);
        for (int i = 0; i < pulseT.length; i++) {
            float t = pulseT[i];
            if (t < 0) {
                continue;
            }
            for (int k = 0; k < 3; k++) {
                float tt = t - k * 0.05f;
                if (tt < 0) {
                    continue;
                }
                float f = tt * 19f;
                int j = Math.min(18, (int) f);
                float r = f - j;
                float x = lerp(cable[j * 2], cable[j * 2 + 2], r);
                float y = lerp(cable[j * 2 + 1], cable[j * 2 + 3], r);
                if (k == 0) {
                    Fx.glow(c, x, y, 70 * u, 0xD06FF0FF);
                }
                p.setColor(k == 0 ? 0xFFFFFFFF : 0xC0BFF6FF);
                c.drawCircle(x, y, (13 - k * 3) * u, p);
            }
        }
    }

    private void drawDoor(Canvas c, double now) {
        boolean cutting = g.eventId() == EV_DOOR;
        double since = now - breachAt;
        if (cutting) {
            float f = g.eventFrac();
            Fx.glow(c, doorX, doorY, doorR * 1.3f, ((int) (40 + 90 * f) << 24) | 0xFF5A20);
            sp.setColor(0xFFFFB050);
            sp.setStrokeWidth(5 * u);
            rf.set(doorX - doorR, doorY - doorR, doorX + doorR, doorY + doorR);
            c.drawArc(rf, -90, 360 * f, false, sp);
            double a = Math.toRadians(-90 + 360 * f);
            Fx.glow(c, doorX + (float) Math.cos(a) * doorR, doorY + (float) Math.sin(a) * doorR, 30 * u, 0xF0FFE0A0);
        } else if (since >= 0 && since < 6) {
            // The hatch is open: the plate on the floor, red light beyond.
            p.setStyle(Paint.Style.FILL);
            p.setColor(0xFF1A0606);
            c.drawCircle(doorX, doorY, doorR * 0.92f, p);
            Fx.glow(c, doorX, doorY, doorR, 0x80FF3020);
            if (since < 4.5) {
                float fall = (float) Math.min(1.0, since / 0.4);
                c.save();
                c.rotate(-80 * fall, doorX - doorR, doorY + doorR);
                p.setColor(0xFF3A444F);
                rf.set(doorX - doorR * 0.9f, doorY - doorR * 0.9f, doorX + doorR * 0.9f, doorY + doorR * 0.9f);
                c.drawRoundRect(rf, 20 * u, 20 * u, p);
                c.restore();
            }
            if (breachOk && since < 0.6) {
                // The turret's bolt.
                sp.setColor(0xFFDFFFFF);
                sp.setStrokeWidth(7 * u);
                float jx = (rnd.nextFloat() - 0.5f) * 30 * u;
                c.drawLine(turretX, turretY + 30 * u, (turretX + doorX) / 2 + jx, (turretY + doorY) / 2, sp);
                c.drawLine((turretX + doorX) / 2 + jx, (turretY + doorY) / 2, doorX, doorY, sp);
                Fx.glow(c, doorX, doorY, doorR * 1.5f, 0xC0DFFFFF);
            }
            if (!breachOk && since < 4.0) {
                // Two boarders step in; at 2.6 s the airlock takes them back out.
                float out = since > 2.6 ? (float) ((since - 2.6) / 0.6) : 0f;
                for (int i = 0; i < 2; i++) {
                    float step = (float) Math.min(1.0, since / 1.2);
                    float bx = doorX - (60 + 110 * step) * u - i * 90 * u + out * (220 + i * 90) * u;
                    float sc = 1f - Math.min(1f, out) * 0.8f;
                    if (sc > 0.15f) {
                        boarder(c, bx, h * 0.86f, sc, now + i);
                    }
                }
            }
        }
    }

    private void boarder(Canvas c, float x, float foot, float s, double t) {
        float k = 150f * u * s;
        float walk = (float) Math.sin(t * 9) * 0.12f;
        sp.setColor(0xFF2A1410);
        sp.setStrokeWidth(k * 0.09f);
        c.drawLine(x, foot - k * 0.45f, x - k * (0.15f + walk), foot, sp);
        c.drawLine(x, foot - k * 0.45f, x + k * (0.15f + walk), foot, sp);
        c.drawLine(x, foot - k * 0.45f, x - k * 0.25f, foot - k * 0.05f, sp);
        p.setStyle(Paint.Style.FILL);
        p.setColor(0xFF5A2A1E);
        rf.set(x - k * 0.16f, foot - k * 0.85f, x + k * 0.16f, foot - k * 0.40f);
        c.drawOval(rf, p);
        p.setColor(0xFF6A3424);
        c.drawCircle(x - k * 0.04f, foot - k * 0.95f, k * 0.12f, p);
        p.setColor(0xFFFF6A2A);
        c.drawCircle(x - k * 0.10f, foot - k * 0.97f, k * 0.03f, p);
        c.drawCircle(x + k * 0.01f, foot - k * 0.97f, k * 0.03f, p);
        sp.setColor(0xFF1A1A1E);
        sp.setStrokeWidth(k * 0.05f);
        c.drawLine(x - k * 0.30f, foot - k * 0.62f, x + k * 0.05f, foot - k * 0.66f, sp);
    }

    private void drawTurret(Canvas c, double now) {
        float aim = g.eventId() == EV_DOOR ? 1f : 0.2f;
        p.setStyle(Paint.Style.FILL);
        p.setColor(0xFF2C343E);
        c.drawCircle(turretX, turretY, 30 * u, p);
        sp.setColor(0xFF3C4652);
        sp.setStrokeWidth(14 * u);
        float ax = turretX + 70 * u * aim + 30 * u * (1 - aim);
        float ay = turretY + 60 * u;
        c.drawLine(turretX, turretY, ax, ay, sp);
        boolean live = sections >= 2;
        Fx.glow(c, turretX, turretY, 22 * u, live ? 0xC06FF0FF : 0x60FF3020);
    }

    private void drawFrame(Canvas c, double now) {
        // The flywheel housing at the foot end: a fan you can see spin, flashing on every catch.
        float flash = (float) Math.max(0, 1 - (now - catchAt) / 0.5);
        if (flash > 0 || push > 0.1f) {
            Fx.glow(c, flyX, flyY, flyR * (1.4f + 0.8f * flash), ((int) (90 + 150 * Math.max(flash, push * 0.6f)) << 24) | 0x6FF0FF);
        }
        p.setStyle(Paint.Style.FILL);
        p.setColor(0xFF10151B);
        c.drawCircle(flyX, flyY, flyR, p);
        sp.setColor(0xFF8A98A8);
        sp.setStrokeWidth(8 * u);
        for (int i = 0; i < 4; i++) {
            double a = Math.toRadians(wheel + i * 45);
            float dx = (float) Math.cos(a) * flyR * 0.86f;
            float dy = (float) Math.sin(a) * flyR * 0.86f;
            c.drawLine(flyX - dx, flyY - dy, flyX + dx, flyY + dy, sp);
        }
        p.setColor(StarshipArt.mix(0xFF2A3644, 0xFFDFFFFF, Math.max(flash, push * 0.5f)));
        c.drawCircle(flyX, flyY, flyR * 0.2f, p);
        sp.setColor(0xFF4A5868);
        sp.setStrokeWidth(7 * u);
        c.drawCircle(flyX, flyY, flyR, sp);
        // You, big: the stroke is the story in this chapter.
        drawRower(c, frameFootX, frameY - 8 * u, heroS, g.drive(), 1, 0xFF7A8460, 0xFF4A5238, 0xFFE07A30);
        sp.setColor(0xFF20262C);
        sp.setStrokeWidth(5 * u);
        c.drawLine(handX, handY, flyX, flyY, sp);
        // Wedge on its console, eye lit.
        StarshipArt.drawWedgeEye(c, p, aiX, aiY, aiS, 0.35f + 0.65f * g.aiTalk());
    }

    @Override
    void drawHud(Canvas c) {
        float pw = 440 * u;
        float ph = 132 * u;
        float l = w - 14 * u - pw;
        float t = g.bandHeight() + 10 * u;
        g.panel(c, l, t, l + pw, t + ph, 0xF50B1018, 0xFF5FD8E8);
        g.bold(c, "REACTOR", l + 18 * u, t + 30 * u, 14f, 0xFF8FE8F4, Paint.Align.LEFT);
        int n = StarshipGame.putInt(chars, 0, Math.round(charge));
        chars[n++] = '%';
        g.textPaint.setColor(0xFFFFFFFF);
        g.textPaint.setTextSize(g.dp(StarshipGame.textDp(34f)));
        g.textPaint.setTextAlign(Paint.Align.RIGHT);
        c.drawText(chars, 0, n, l + pw - 18 * u, t + 42 * u, g.textPaint);
        // The ship in eight sections, bow to the right, lighting up as the charge climbs.
        float x = l + 18 * u;
        float y = t + 62 * u;
        float full = pw - 36 * u;
        float[] widths = {0.08f, 0.13f, 0.14f, 0.12f, 0.14f, 0.13f, 0.14f, 0.12f};
        float[] heights = {0.55f, 0.8f, 0.9f, 1f, 1f, 0.9f, 0.75f, 0.5f};
        boolean blink = (g.now() % 0.8) < 0.4;
        for (int i = 0; i < 8; i++) {
            float sw = full * widths[i];
            float sh = 50 * u * heights[i];
            float top = y + (50 * u - sh) / 2f;
            boolean lit = i < sections;
            boolean next = i == sections;
            p.setStyle(Paint.Style.FILL);
            p.setColor(lit ? 0xFF6FF0FF : next && blink ? 0xFF24404A : 0xFF18202A);
            rf.set(x, top, x + sw - 4 * u, top + sh);
            c.drawRoundRect(rf, 6 * u, 6 * u, p);
            x += sw;
        }
        g.label(c, DARK[Math.max(0, Math.min(8, sections))], l + 18 * u,
                t + ph - 10 * u, 11f, 0xFF8D9BB0, Paint.Align.LEFT);
    }

    private final char[] chars = new char[8];
    private static final String[] DARK = {"8 SECTIONS DARK", "7 SECTIONS DARK", "6 SECTIONS DARK",
            "5 SECTIONS DARK", "4 SECTIONS DARK", "3 SECTIONS DARK", "2 SECTIONS DARK", "1 SECTION DARK",
            "ALL SECTIONS ONLINE"};

    @Override
    float hudBottom() {
        return g.bandHeight() + 10 * u + 132 * u;
    }

    @Override
    void drawResolve(Canvas c, float t) {
        // Ignition: the core blooms until the whole chamber is white.
        Fx.glow(c, ringX, ringY, ringR * (0.8f + 2.5f * t), ((int) (255 * Math.min(1f, t * 1.4f)) << 24) | 0xDFFFFF);
        float a = clamp01((t - 0.5f) / 0.5f);
        if (a > 0) {
            p.setStyle(Paint.Style.FILL);
            p.setColor(((int) (255 * a) << 24) | 0xF0FFFF);
            c.drawRect(0, 0, w, h, p);
        }
    }

    /* ================================================================ bitmap ===== */

    private Bitmap buildBack() {
        Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        Paint f = new Paint(Paint.ANTI_ALIAS_FLAG);
        Paint s = new Paint(Paint.ANTI_ALIAS_FLAG);
        s.setStyle(Paint.Style.STROKE);
        s.setStrokeCap(Paint.Cap.ROUND);
        java.util.Random r = new java.util.Random(29);
        float floorY = h * 0.80f;
        // Wall and floor.
        f.setColor(0xFFFFFFFF);
        f.setShader(new LinearGradient(0, 0, 0, h,
                new int[] {0xFF1C2632, 0xFF2A3644, 0xFF1E2833, 0xFF141B23, 0xFF0C1117},
                new float[] {0f, 0.4f, 0.79f, 0.8f, 1f}, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, f);
        f.setShader(null);
        // A pale halo on the wall behind the ring.
        f.setColor(0xFFFFFFFF);
        f.setShader(new RadialGradient(ringX, ringY, ringR * 1.6f, 0x50406A80, 0x00406A80, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, f);
        f.setShader(null);
        // Ribs: arches that lean toward the ring, irregularly spaced.
        float x = 30 * u;
        while (x < w) {
            float lean = (ringX - x) * 0.06f;
            s.setStrokeWidth((26 + r.nextFloat() * 18) * u);
            s.setColor(0xFF16202A);
            c.drawLine(x, -10, x + lean, floorY, s);
            s.setStrokeWidth(4 * u);
            s.setColor(0xFF3A4A5A);
            c.drawLine(x - 10 * u, -10, x - 10 * u + lean, floorY, s);
            x += (110 + r.nextFloat() * 150) * u;
        }
        // Pipes along the ceiling and down the left wall.
        for (int i = 0; i < 4; i++) {
            float y = (58 + i * 22) * u;
            s.setStrokeWidth((10 + i * 3) * u);
            s.setColor(i % 2 == 0 ? 0xFF2E3A46 : 0xFF3A2E28);
            c.drawLine(0, y, w * (0.5f + 0.12f * i), y + i * 6 * u, s);
            s.setStrokeWidth(2 * u);
            s.setColor(0x506A7E92);
            c.drawLine(0, y - 4 * u, w * (0.5f + 0.12f * i), y + i * 6 * u - 4 * u, s);
        }
        f.setColor(0xFF10161C);
        for (int i = 0; i < 9; i++) {
            float px = (80 + i * 120) * u;
            c.drawRect(px, 48 * u, px + 10 * u, 140 * u, f);
        }
        // Glyph panels on the back wall.
        for (int i = 0; i < 5; i++) {
            float px = w * (0.03f + i * 0.065f) + (i % 2) * 10 * u;
            float py = h * (0.25f + (i % 3) * 0.05f);
            f.setColor(0xFF0E151C);
            c.drawRect(px, py, px + 70 * u, py + 90 * u, f);
            s.setStrokeWidth(2.5f * u);
            s.setColor(0x9040C8C0);
            for (int j = 0; j < 5; j++) {
                float gy = py + (14 + j * 15) * u;
                float gx = px + 10 * u;
                for (int k = 0; k < 3; k++) {
                    float gl = (6 + r.nextFloat() * 10) * u;
                    if (r.nextBoolean()) {
                        c.drawLine(gx, gy, gx + gl, gy, s);
                    } else {
                        c.drawLine(gx, gy - 5 * u, gx + gl * 0.5f, gy + 4 * u, s);
                    }
                    gx += gl + 6 * u;
                }
            }
        }
        // Floor grating in perspective toward the ring.
        s.setStrokeWidth(2 * u);
        s.setColor(0xFF27323E);
        for (int i = -14; i <= 14; i++) {
            c.drawLine(ringX + i * 14 * u, floorY, ringX + i * 160 * u, h, s);
        }
        float gy = floorY;
        float step = 8 * u;
        while (gy < h) {
            c.drawLine(0, gy, w, gy, s);
            step *= 1.35f;
            gy += step;
        }
        // Gimbal struts holding the ring.
        s.setStrokeWidth(34 * u);
        s.setColor(0xFF161C24);
        c.drawLine(ringX - ringR * 0.6f, ringY + ringR * 0.7f, ringX - ringR * 0.9f, floorY + 30 * u, s);
        c.drawLine(ringX + ringR * 0.6f, ringY + ringR * 0.7f, ringX + ringR * 0.9f, floorY + 30 * u, s);
        c.drawLine(ringX, ringY - ringR, ringX, 0, s);
        // The ring housing: a heavy torus, bolted, with a dark channel where the plasma runs.
        float rx = ringR * 0.92f;
        float ry = ringR;
        s.setStrokeWidth(ringR * 0.36f);
        s.setColor(0xFFFFFFFF);
        s.setShader(new LinearGradient(0, ringY - ry, 0, ringY + ry, 0xFF4A5868, 0xFF151B22, Shader.TileMode.CLAMP));
        c.drawOval(new RectF(ringX - rx, ringY - ry, ringX + rx, ringY + ry), s);
        s.setShader(null);
        s.setStrokeWidth(ringR * 0.10f);
        s.setColor(0xFF05080B);
        c.drawOval(new RectF(ringX - rx * 0.80f, ringY - ry * 0.80f, ringX + rx * 0.80f, ringY + ry * 0.80f), s);
        s.setStrokeWidth(3 * u);
        s.setColor(0xFF7A8A9C);
        c.drawOval(new RectF(ringX - rx * 1.17f, ringY - ry * 1.17f, ringX + rx * 1.17f, ringY + ry * 1.17f), s);
        f.setColor(0xFF8A98A8);
        for (int i = 0; i < 28; i++) {
            double a = i * Math.PI * 2 / 28;
            c.drawCircle(ringX + (float) Math.cos(a) * rx * 1.08f, ringY + (float) Math.sin(a) * ry * 1.08f, 4 * u, f);
        }
        // Clamps around the ring.
        f.setColor(0xFF242D37);
        for (int i = 0; i < 8; i++) {
            double a = i * Math.PI * 2 / 8 + 0.2;
            float cx = ringX + (float) Math.cos(a) * rx;
            float cy = ringY + (float) Math.sin(a) * ry;
            c.save();
            c.rotate((float) Math.toDegrees(a), cx, cy);
            c.drawRect(cx - ringR * 0.22f, cy - 14 * u, cx + ringR * 0.22f, cy + 14 * u, f);
            c.restore();
        }
        // The conduit from the frame to the ring.
        Path conduit = new Path();
        conduit.moveTo(cable[0], cable[1]);
        for (int i = 1; i < 20; i++) {
            conduit.lineTo(cable[i * 2], cable[i * 2 + 1]);
        }
        s.setStrokeWidth(34 * u);
        s.setColor(0xFF0E1318);
        c.drawPath(conduit, s);
        s.setStrokeWidth(24 * u);
        s.setColor(0xFF2A3440);
        c.drawPath(conduit, s);
        s.setStrokeWidth(3 * u);
        s.setColor(0xFF5A6A7C);
        c.drawPath(conduit, s);
        // The hatch on the right wall.
        Path oct = new Path();
        for (int i = 0; i < 8; i++) {
            double a = Math.PI / 8 + i * Math.PI / 4;
            float ox = doorX + (float) Math.cos(a) * doorR * 1.25f;
            float oy = doorY + (float) Math.sin(a) * doorR * 1.25f;
            if (i == 0) {
                oct.moveTo(ox, oy);
            } else {
                oct.lineTo(ox, oy);
            }
        }
        oct.close();
        f.setColor(0xFF242C36);
        c.drawPath(oct, f);
        f.setColor(0xFFFFFFFF);
        f.setShader(new RadialGradient(doorX - doorR * 0.3f, doorY - doorR * 0.3f, doorR * 1.2f,
                0xFF56606C, 0xFF262C34, Shader.TileMode.CLAMP));
        c.drawCircle(doorX, doorY, doorR * 0.92f, f);
        f.setShader(null);
        s.setStrokeWidth(10 * u);
        s.setColor(0xFFE0B020);
        c.drawLine(doorX - doorR * 0.6f, doorY, doorX + doorR * 0.6f, doorY, s);
        s.setColor(0xFF1A1A14);
        s.setStrokeWidth(4 * u);
        c.drawLine(doorX - doorR * 0.3f, doorY - 5 * u, doorX - doorR * 0.2f, doorY + 5 * u, s);
        c.drawLine(doorX + doorR * 0.2f, doorY - 5 * u, doorX + doorR * 0.3f, doorY + 5 * u, s);
        // The rowing frame: a heavy rail, legs, and the footboard.
        float railL = frameFootX - heroS * 0.80f;
        s.setStrokeWidth(18 * u);
        s.setColor(0xFF1A2028);
        c.drawLine(railL, frameY + 6 * u, flyX, frameY + 6 * u, s);
        s.setStrokeWidth(5 * u);
        s.setColor(0xFF8A98A8);
        c.drawLine(railL, frameY - 2 * u, flyX - flyR, frameY - 2 * u, s);
        s.setStrokeWidth(16 * u);
        s.setColor(0xFF2A323C);
        c.drawLine(frameFootX + 14 * u, frameY, frameFootX + 40 * u, frameY - 80 * u, s);
        f.setColor(0xFF1A2028);
        c.drawRect(railL - 14 * u, frameY, railL + 18 * u, h, f);
        c.drawRect(flyX - 18 * u, frameY, flyX + 18 * u, h, f);
        // Wedge's console: a pedestal with a few lit buttons, Wedge sitting on top.
        float base = aiY + 18 * aiS;
        f.setColor(0xFFFFFFFF);
        f.setShader(new LinearGradient(0, base, 0, h, 0xFF3A4654, 0xFF151B22, Shader.TileMode.CLAMP));
        c.drawRect(aiX - 110 * u, base, aiX + 110 * u, h, f);
        f.setShader(null);
        f.setColor(0xFF4A5868);
        c.drawRect(aiX - 120 * u, base, aiX + 120 * u, base + 10 * u, f);
        int[] lamps = {0xFF6FF0FF, 0xFFFFB050, 0xFF6FF0FF, 0xFF7CF29A};
        for (int i = 0; i < lamps.length; i++) {
            f.setColor(lamps[i]);
            c.drawRect(aiX - 90 * u + i * 48 * u, base + 34 * u, aiX - 60 * u + i * 48 * u, base + 40 * u, f);
        }
        s.setStrokeWidth(3 * u);
        s.setColor(0xFF2A3440);
        for (int i = 0; i < 3; i++) {
            float yy = base + (70 + i * 30) * u;
            c.drawLine(aiX - 90 * u, yy, aiX + 90 * u, yy, s);
        }
        StarshipArt.drawWedge(c, aiX, aiY, aiS);
        return b;
    }
}

package com.codex.waterrowerdiagnostic;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;

/**
 * Chapter 3, THE GRAVEL RUN: a chase camera behind the Rusty Oar as it threads an asteroid belt,
 * with three Varrak hunters closing on easy strokes.
 *
 * <p>The rocks stream out of the vanishing point at the boat's own coasted speed, so the field
 * rushes on the drive and slows through the recovery. The ship surges away from the camera on every
 * drive and its three engines flare. The hunters live in the REAR CAM, growing as they close; their
 * bolts streak past. A big rock on a collision course is a challenge: hold the power and Wedge swings
 * the ship wide; ease off and it grazes the hull.
 */
final class StarshipBelt extends StarshipScene {

    private static final int EV_ROCK = 1;
    private static final float[] ROCK_AT = {0.12f, 0.24f, 0.32f, 0.56f, 0.66f, 0.87f};
    private static final int ROCKS = 26;
    private static final int DUST = 30;
    private static final float SHIP_Z = 4f;
    private static final float SHIP_Y = 1.1f;

    private Bitmap back;
    private Bitmap shipBmp;
    private Bitmap hunterBmp;
    private final Bitmap[] rockBmp = new Bitmap[4];

    private float vpX;
    private float vpY;
    private float focal;

    private final float[] rx = new float[ROCKS];
    private final float[] ry = new float[ROCKS];
    private final float[] rz = new float[ROCKS];
    private final float[] rs = new float[ROCKS];
    private final float[] ra = new float[ROCKS];
    private final float[] rspin = new float[ROCKS];
    private final int[] rk = new int[ROCKS];
    private final int[] order = new int[ROCKS];
    private final float[] dx = new float[DUST];
    private final float[] dy = new float[DUST];
    private final float[] dz = new float[DUST];
    private final float[] stars = new float[48];

    /* simulation */
    private float push;
    private float lastDrive;
    private float shipXw;
    private float shipXv;
    private float bank;
    private float gap = 50f;
    private int hunters = 3;
    private double nextShot;
    private double boltAt = -10;
    private boolean boltHit;
    private int boltSide;
    private double hitAt = -10;
    private double closeAt = -100;
    private double farAt = -100;
    private boolean wasClose;
    private boolean wasFar;
    private int rockNext;
    private boolean bigActive;
    private float bigX;
    private float bigZ;
    private float bigA;
    private double grazeAt = -10;
    private int piece;
    private double pieceAt = -10;
    private double killAt = -10;
    private float exitK;

    StarshipBelt(StarshipGame g) {
        super(g);
    }

    @Override
    void build() {
        vpX = w * 0.5f;
        vpY = h * 0.40f;
        focal = 900f * u;
        back = buildBack();
        shipBmp = StarshipArt.shipRear(Math.round(500f * u));
        hunterBmp = StarshipArt.hunter(Math.round(150f * u));
        for (int i = 0; i < rockBmp.length; i++) {
            rockBmp[i] = StarshipArt.asteroid(Math.round(260f * u), i + 1);
        }
        java.util.Random r = new java.util.Random(3);
        for (int i = 0; i < stars.length / 2; i++) {
            stars[i * 2] = r.nextFloat();
            stars[i * 2 + 1] = r.nextFloat();
        }
    }

    @Override
    void release() {
        back = null;
        shipBmp = null;
        hunterBmp = null;
        for (int i = 0; i < rockBmp.length; i++) {
            rockBmp[i] = null;
        }
    }

    @Override
    void enter(float prog) {
        for (int i = 0; i < ROCKS; i++) {
            spawnRock(i, 4f + rnd.nextFloat() * 56f);
        }
        for (int i = 0; i < DUST; i++) {
            dx[i] = (rnd.nextFloat() - 0.5f) * 14f;
            dy[i] = (rnd.nextFloat() - 0.5f) * 9f;
            dz[i] = 1f + rnd.nextFloat() * 40f;
        }
        gap = 50f;
        hunters = g.choice(2, 0) == 1 && prog > 0.42f ? 2 : 3;
        rockNext = 0;
        while (rockNext < ROCK_AT.length && ROCK_AT[rockNext] < prog) {
            rockNext++;
        }
        bigActive = false;
        piece = 0;
        nextShot = g.now() + 4;
        exitK = 0;
    }

    private void spawnRock(int i, float z) {
        float x;
        float y;
        do {
            x = (rnd.nextFloat() - 0.5f) * 13f;
            y = (rnd.nextFloat() - 0.5f) * 8f + 0.6f;
        } while (Math.abs(x) < 1.9f && Math.abs(y - SHIP_Y) < 1.5f);
        rx[i] = x;
        ry[i] = y;
        rz[i] = z;
        rs[i] = 0.3f + rnd.nextFloat() * rnd.nextFloat() * 0.8f;
        ra[i] = rnd.nextFloat() * 360f;
        rspin[i] = (rnd.nextFloat() - 0.5f) * 60f;
        rk[i] = rnd.nextInt(rockBmp.length);
    }

    @Override
    void step(float dt, float prog) {
        double now = g.now();
        float speed = g.boatSpeed();
        float d = g.drive();
        push += (d - push) * Math.min(1f, dt * (d > push ? 8f : 2.2f));
        if (d > 0.12f && lastDrive <= 0.12f) {
            g.shake.kick(3 * u);
        }
        lastDrive = d;
        float flow = (2.5f + speed * 6.0f) * (1f + 0.35f * push) * (1f + 2.5f * exitK);
        for (int i = 0; i < ROCKS; i++) {
            rz[i] -= flow * dt;
            ra[i] += rspin[i] * dt;
            if (rz[i] < 2.0f) {
                spawnRock(i, 56f + rnd.nextFloat() * 6f);
            }
        }
        for (int i = 0; i < DUST; i++) {
            dz[i] -= flow * 1.6f * dt;
            if (dz[i] < 0.5f) {
                dx[i] = (rnd.nextFloat() - 0.5f) * 14f;
                dy[i] = (rnd.nextFloat() - 0.5f) * 9f;
                dz[i] = 40f;
            }
        }
        // Hunters.
        float k = g.speedK();
        gap += (k - (0.975f + 0.01f * Math.min(2, g.ng()))) * 16f * dt;
        if (piece == 2 && now - pieceAt < 6) {
            gap -= 2f * dt;
        }
        gap = Math.max(5f, Math.min(100f, gap));
        boolean close = gap < 25f;
        boolean far = gap > 72f;
        if (close && !wasClose && now - closeAt > 25 && !g.eventActive()) {
            closeAt = now;
            g.say(StarshipLines.EV_A, StarshipGame.PR_EVENT);
        }
        if (far && !wasFar && now - farAt > 30 && !g.eventActive()) {
            farAt = now;
            g.say(StarshipLines.EV_B, StarshipGame.PR_REACT);
        }
        wasClose = close;
        wasFar = far;
        if (gap < 38f && now > nextShot) {
            nextShot = now + 1.3 + rnd.nextFloat() * 1.6;
            boltAt = now;
            boltSide = rnd.nextBoolean() ? 1 : -1;
            boltHit = gap < 18f;
            if (boltHit) {
                hitAt = now;
                g.damage(1f);
                g.shake.kick(7 * u);
                if (rnd.nextInt(3) == 0) {
                    g.say(StarshipLines.EV_C, StarshipGame.PR_REACT);
                }
            }
        }
        if (gap > 60f && g.inPlay()) {
            farBank += dt;
            if (farBank > 10f) {
                farBank = 0;
                g.addScore(20, vpX, vpY);
            }
        }
        // The big rock challenge.
        if (rockNext < ROCK_AT.length && prog >= ROCK_AT[rockNext]) {
            if (g.startEvent(EV_ROCK, "ROCK ON COLLISION COURSE", 8f, 0.6f, StarshipGame.EV_AVG, 0,
                    StarshipLines.WARN, StarshipLines.OK, StarshipLines.FAIL)) {
                rockNext++;
                bigActive = true;
                bigX = (rnd.nextBoolean() ? 1 : -1) * 0.35f;
                bigA = rnd.nextFloat() * 360f;
            } else if (!g.decisionActive() && !g.eventActive()) {
                rockNext++;
            }
        }
        float target = (float) Math.sin(now * 0.55) * 0.5f;
        if (g.eventId() == EV_ROCK) {
            float live = g.eventLive();
            bigZ = lerp(60f, SHIP_Z - 0.6f, g.eventFrac());
            float dodge = 0.25f + 1.7f * clamp01((live - 0.8f) / 0.25f);
            target = bigX - Math.signum(bigX) * dodge;
            bigA += dt * 20f;
        } else if (bigActive) {
            bigZ -= flow * dt;
            if (bigZ < 1.5f) {
                bigActive = false;
            }
        }
        if (piece == 1 && now - pieceAt < 6) {
            target = 2.2f;
        }
        float acc = (target - shipXw) * 6f - shipXv * 4f;
        shipXv += acc * dt;
        shipXw += shipXv * dt;
        bank = Math.max(-16f, Math.min(16f, -shipXv * 9f));
    }

    private float farBank;

    @Override
    void onEvent(int id, boolean ok) {
        if (id != EV_ROCK) {
            return;
        }
        if (ok) {
            g.addScore(100, shipScreenX(), h * 0.5f);
            g.shake.kick(5 * u);
        } else {
            grazeAt = g.now();
            g.damage(5f);
            g.shake.kick(18 * u);
            g.hitStop = 0.12f;
            g.addScore(10, shipScreenX(), h * 0.5f);
            float sx = shipScreenX() + Math.signum(bigX) * 180 * u;
            for (int i = 0; i < 24; i++) {
                g.fx.spawn(sx, h * 0.66f, Math.signum(bigX) * rnd.nextFloat() * 500 * u, (rnd.nextFloat() - 0.6f) * 500 * u,
                        0.7f, 3 * u, 0xFFFFD080, true);
            }
        }
    }

    private float shipScreenX() {
        return vpX + shipXw * focal / SHIP_Z;
    }

    @Override
    int decisions() {
        return 2;
    }

    @Override
    float decisionAt(int i) {
        return i == 0 ? 0.42f : 0.76f;
    }

    @Override
    void onDecision(int i, boolean bold) {
        pieceAt = g.now();
        if (i == 0) {
            if (bold) {
                piece = 3;
                gap = Math.min(100f, gap + 20f);
                hunters = 2;
                killAt = g.now() + 1.6;
                g.shake.kick(20 * u);
                g.addScore(100, vpX, h * 0.45f);
            } else {
                piece = 1;
                gap = Math.max(5f, gap - 12f);
            }
        } else {
            if (bold) {
                piece = 4;
                gap = Math.min(100f, gap + 25f);
                killAt = g.now() + 0.8;
                g.shake.kick(12 * u);
                g.addScore(100, vpX, h * 0.45f);
            } else {
                piece = 2;
                gap = Math.min(100f, gap + 5f);
            }
        }
    }

    /* ================================================================ drawing ===== */

    @Override
    void draw(Canvas c) {
        double now = g.now();
        c.drawBitmap(back, 0, 0, bp);
        c.save();
        c.translate(g.shake.dx, g.shake.dy);
        // The camera banks with the ship, a little.
        c.rotate(bank * 0.35f, vpX, h * 0.6f);
        drawDust(c);
        // Rocks far to near, the ship slotted in at its depth.
        for (int i = 0; i < ROCKS; i++) {
            order[i] = i;
        }
        for (int i = 1; i < ROCKS; i++) {
            int v = order[i];
            int j = i - 1;
            while (j >= 0 && rz[order[j]] < rz[v]) {
                order[j + 1] = order[j];
                j--;
            }
            order[j + 1] = v;
        }
        boolean shipDrawn = false;
        boolean bigDrawn = !bigActive;
        for (int n = 0; n < ROCKS; n++) {
            int i = order[n];
            if (!bigDrawn && bigZ > rz[i]) {
                drawBig(c, now);
                bigDrawn = true;
            }
            if (!shipDrawn && rz[i] < SHIP_Z) {
                drawShip(c, now);
                shipDrawn = true;
            }
            drawRock(c, i);
        }
        if (!bigDrawn) {
            drawBig(c, now);
        }
        if (!shipDrawn) {
            drawShip(c, now);
        }
        drawBolt(c, now);
        drawPiece(c, now);
        c.restore();
    }

    private void drawDust(Canvas c) {
        sp.setColor(0x70C8D0E0);
        sp.setStrokeWidth(2 * u);
        for (int i = 0; i < DUST; i++) {
            float z0 = dz[i];
            float z1 = z0 + 1.2f + 2f * push;
            float x0 = vpX + dx[i] * focal / z0;
            float y0 = vpY + dy[i] * focal / z0;
            float x1 = vpX + dx[i] * focal / z1;
            float y1 = vpY + dy[i] * focal / z1;
            c.drawLine(x1, y1, x0, y0, sp);
        }
    }

    private void drawRock(Canvas c, int i) {
        float z = rz[i];
        float sx = vpX + rx[i] * focal / z;
        float sy = vpY + ry[i] * focal / z;
        float size = rs[i] * focal / z;
        if (sx < -size || sx > w + size || sy < -size || sy > h + size) {
            return;
        }
        int alpha = z > 44f ? (int) (255 * clamp01((56f - z) / 12f)) : 255;
        bp.setAlpha(alpha);
        Bitmap b = rockBmp[rk[i]];
        if (size > 70 * u) {
            c.save();
            c.rotate(ra[i], sx, sy);
            rf.set(sx - size, sy - size, sx + size, sy + size);
            c.drawBitmap(b, null, rf, bp);
            c.restore();
        } else {
            rf.set(sx - size, sy - size, sx + size, sy + size);
            c.drawBitmap(b, null, rf, bp);
        }
        bp.setAlpha(255);
    }

    private void drawBig(Canvas c, double now) {
        if (!bigActive) {
            return;
        }
        float z = Math.max(0.5f, bigZ);
        float sx = vpX + bigX * focal / z;
        float sy = vpY + (SHIP_Y - 0.1f) * focal / z;
        float size = 0.9f * focal / z;
        c.save();
        c.rotate(bigA, sx, sy);
        rf.set(sx - size, sy - size, sx + size, sy + size);
        c.drawBitmap(rockBmp[0], null, rf, bp);
        c.restore();
        if (g.eventId() == EV_ROCK) {
            // Target brackets.
            float b = size * 0.85f;
            float l = 28 * u;
            boolean blink = (now % 0.4) < 0.25;
            sp.setColor(blink ? 0xFFFF4A3A : 0xC0FF8A3A);
            sp.setStrokeWidth(4 * u);
            c.drawLine(sx - b, sy - b, sx - b + l, sy - b, sp);
            c.drawLine(sx - b, sy - b, sx - b, sy - b + l, sp);
            c.drawLine(sx + b, sy - b, sx + b - l, sy - b, sp);
            c.drawLine(sx + b, sy - b, sx + b, sy - b + l, sp);
            c.drawLine(sx - b, sy + b, sx - b + l, sy + b, sp);
            c.drawLine(sx - b, sy + b, sx - b, sy + b - l, sp);
            c.drawLine(sx + b, sy + b, sx + b - l, sy + b, sp);
            c.drawLine(sx + b, sy + b, sx + b, sy + b - l, sp);
        }
    }

    private void drawShip(Canvas c, double now) {
        float scale = 1f - 0.08f * push;
        float sx = shipScreenX();
        float sy = h * 0.70f - 26 * u * push;
        float bw = shipBmp.getWidth() * scale;
        float bh = shipBmp.getHeight() * scale;
        c.save();
        c.rotate(bank, sx, sy);
        // Engine glow behind the hull, then the hull, then the hot throats.
        float thrust = 0.35f + 0.65f * push * Math.min(1.3f, Math.max(0.5f, g.powerK));
        boolean blue = piece == 2 && now - pieceAt < 6;
        int hue = blue ? 0x6FA8FF : 0xFFA040;
        for (int i = 0; i < 3; i++) {
            float ex = sx - bw / 2f + bw * StarshipArt.REAR_ENGINES[i * 2];
            float ey = sy - bh / 2f + bh * StarshipArt.REAR_ENGINES[i * 2 + 1];
            Fx.glow(c, ex, ey, (60 + 110 * thrust) * u * scale, ((int) (120 + 110 * thrust) << 24) | hue);
        }
        rf.set(sx - bw / 2f, sy - bh / 2f, sx + bw / 2f, sy + bh / 2f);
        c.drawBitmap(shipBmp, null, rf, bp);
        p.setStyle(Paint.Style.FILL);
        for (int i = 0; i < 3; i++) {
            float ex = sx - bw / 2f + bw * StarshipArt.REAR_ENGINES[i * 2];
            float ey = sy - bh / 2f + bh * StarshipArt.REAR_ENGINES[i * 2 + 1];
            float er = bw * StarshipArt.REAR_ENGINE_R;
            p.setColor(blue ? 0xFF8FC0FF : 0xFFFF8A30);
            c.drawCircle(ex, ey, er * (0.75f + 0.2f * thrust), p);
            p.setColor(0xFFFFF4D0);
            c.drawCircle(ex, ey, er * (0.35f + 0.35f * thrust), p);
        }
        // Shield flash when a bolt lands.
        double since = now - hitAt;
        if (since < 0.35) {
            sp.setColor(((int) (200 * (1 - since / 0.35)) << 24) | 0x6FF0FF);
            sp.setStrokeWidth(6 * u);
            rf.set(sx - bw * 0.62f, sy - bh * 0.62f, sx + bw * 0.62f, sy + bh * 0.62f);
            c.drawOval(rf, sp);
        }
        double graze = now - grazeAt;
        if (graze < 0.6) {
            Fx.glow(c, sx + Math.signum(bigX) * bw * 0.4f, sy, 120 * u, ((int) (200 * (1 - graze / 0.6)) << 24) | 0xFFC060);
        }
        c.restore();
    }

    private void drawBolt(Canvas c, double now) {
        double age = now - boltAt;
        if (age < 0 || age > 0.35) {
            return;
        }
        float k = (float) (age / 0.35);
        float fromX = boltSide > 0 ? w + 40 * u : -40 * u;
        float fromY = h + 40 * u;
        float toX = boltHit ? shipScreenX() + boltSide * 60 * u : vpX + boltSide * 240 * u;
        float toY = boltHit ? h * 0.68f : vpY + 40 * u;
        float hx = lerp(fromX, toX, k);
        float hy = lerp(fromY, toY, k);
        float tx = lerp(fromX, toX, Math.max(0f, k - 0.35f));
        float ty = lerp(fromY, toY, Math.max(0f, k - 0.35f));
        sp.setColor(0xFFFF4030);
        sp.setStrokeWidth(10 * u * (1.2f - k));
        c.drawLine(tx, ty, hx, hy, sp);
        sp.setColor(0xFFFFD0C0);
        sp.setStrokeWidth(3 * u);
        c.drawLine(tx, ty, hx, hy, sp);
    }

    private void drawPiece(Canvas c, double now) {
        double t = now - pieceAt;
        if (piece == 3 && t < 3.0) {
            // The grinder: two huge rocks slam together just behind you.
            float k = clamp01((float) (t / 1.6));
            float z = lerp(14f, 1.2f, k);
            float sep = lerp(5f, 1.1f, k * k);
            for (int side = -1; side <= 1; side += 2) {
                float sx = vpX + side * sep * focal / z;
                float sy = vpY + 1.0f * focal / z;
                float size = 2.6f * focal / z;
                rf.set(sx - size, sy - size, sx + size, sy + size);
                c.drawBitmap(rockBmp[side < 0 ? 1 : 2], null, rf, bp);
            }
            if (t > 1.6 && t < 2.4) {
                float f = (float) ((t - 1.6) / 0.8);
                Fx.glow(c, vpX, h * 0.85f, (200 + 600 * f) * u, ((int) (220 * (1 - f)) << 24) | 0xFFD8A0);
            }
        } else if (piece == 4 && t < 1.2) {
            // Guns: a beam off the dorsal turret, back past the camera.
            float sx = shipScreenX();
            float sy = h * 0.70f - 140 * u;
            sp.setColor(0xFFBFF6FF);
            sp.setStrokeWidth(14 * u * (float) (1 - t / 1.2));
            c.drawLine(sx, sy, sx + 500 * u, h + 60 * u, sp);
            Fx.glow(c, sx, sy, 80 * u, 0xD0BFF6FF);
        }
    }

    @Override
    void drawResolve(Canvas c, float t) {
        // Out of the belt: the field streaks and the screen drops to black.
        exitK = t;
        float a = clamp01((t - 0.5f) / 0.5f);
        if (a > 0) {
            p.setStyle(Paint.Style.FILL);
            p.setColor(((int) (255 * a) << 24) | 0x02040A);
            c.drawRect(0, 0, w, h, p);
        }
    }

    /* ================================================================ rear cam ===== */

    @Override
    void drawHud(Canvas c) {
        double now = g.now();
        float pw = 420 * u;
        float ph = 210 * u;
        float l = w - 14 * u - pw;
        float t = g.bandHeight() + 10 * u;
        g.panel(c, l, t, l + pw, t + ph, 0xFA05080E, gap < 25f ? 0xFFF0655D : 0xFF5D6B80);
        float vl = l + 10 * u;
        float vt = t + 34 * u;
        float vr = l + pw - 10 * u;
        float vb = t + ph - 34 * u;
        p.setStyle(Paint.Style.FILL);
        p.setColor(0xFF02040A);
        c.drawRect(vl, vt, vr, vb, p);
        p.setColor(0x90FFFFFF);
        for (int i = 0; i < stars.length / 2; i++) {
            c.drawCircle(vl + stars[i * 2] * (vr - vl), vt + stars[i * 2 + 1] * (vb - vt), 1.2f * u, p);
        }
        // The hunters, bigger as they close.
        float closeK = 1f - gap / 100f;
        float size = lerp(34f, 150f, closeK * closeK) * u;
        float cx = (vl + vr) / 2f;
        float cy = (vt + vb) / 2f + 6 * u;
        c.save();
        c.clipRect(vl, vt, vr, vb);
        for (int i = 0; i < 3; i++) {
            boolean alive = i < hunters || now < killAt;
            float ox = (i - 1) * size * 1.15f + (float) Math.sin(now * 1.3 + i * 2) * 10 * u;
            float oy = (i == 1 ? -0.25f : 0.15f) * size + (float) Math.cos(now * 1.1 + i) * 6 * u;
            float hx = cx + ox;
            float hy = cy + oy;
            if (i == 2 && hunters == 2 && now > killAt - 0.3 && now < killAt + 0.9) {
                // The one that just became a very flat hunter.
                float f = (float) ((now - (killAt - 0.3)) / 1.2);
                Fx.glow(c, hx, hy, size * (0.5f + f), ((int) (230 * (1 - f)) << 24) | 0xFFD090);
            }
            if (!alive) {
                continue;
            }
            rf.set(hx - size / 2f, hy - size * 0.29f, hx + size / 2f, hy + size * 0.29f);
            c.drawBitmap(hunterBmp, null, rf, bp);
            Fx.glow(c, hx, hy + size * 0.06f, size * 0.25f, 0xA0FF3020);
        }
        double age = now - boltAt;
        if (age >= 0 && age < 0.2) {
            Fx.glow(c, cx + (boltSide - 0) * size * 0.6f, cy, size * 0.35f, 0xE0FF6040);
        }
        if (piece == 4 && now - pieceAt < 1.5) {
            float f = (float) ((now - pieceAt) / 1.5);
            Fx.glow(c, cx, cy + size * 0.2f, size * (0.8f + 1.5f * f), ((int) (230 * (1 - f)) << 24) | 0xFFC070);
        }
        c.restore();
        g.bold(c, "REAR CAM", l + 14 * u, t + 25 * u, 12f, 0xFFF0655D, Paint.Align.LEFT);
        boolean rec = (now % 1.0) < 0.5;
        if (rec) {
            p.setColor(0xFFF0655D);
            c.drawCircle(l + pw - 24 * u, t + 18 * u, 6 * u, p);
        }
        // The gap.
        float bl = l + 14 * u;
        float br = l + pw - 120 * u;
        float bt = t + ph - 22 * u;
        p.setColor(0xFF1B2330);
        rf.set(bl, bt, br, bt + 12 * u);
        c.drawRoundRect(rf, 6 * u, 6 * u, p);
        p.setColor(gap < 25f ? 0xFFF0655D : gap < 50f ? 0xFFF0B132 : 0xFF3FD27A);
        rf.set(bl, bt, bl + (br - bl) * gap / 100f, bt + 12 * u);
        c.drawRoundRect(rf, 6 * u, 6 * u, p);
        int n = StarshipGame.putString(chars, 0, "GAP ");
        n = StarshipGame.putInt(chars, n, Math.round(gap));
        chars[n++] = '%';
        g.textPaint.setColor(0xFFE6EDF7);
        g.textPaint.setTextSize(g.dp(StarshipGame.textDp(14f)));
        g.textPaint.setTextAlign(Paint.Align.RIGHT);
        c.drawText(chars, 0, n, l + pw - 14 * u, t + ph - 11 * u, g.textPaint);
    }

    private final char[] chars = new char[12];

    @Override
    float hudBottom() {
        return g.bandHeight() + 10 * u + 210 * u;
    }

    /* ================================================================ backdrop ===== */

    private Bitmap buildBack() {
        Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        Paint f = new Paint(Paint.ANTI_ALIAS_FLAG);
        f.setColor(0xFFFFFFFF);
        f.setShader(new LinearGradient(0, 0, w, h, 0xFF05060E, 0xFF0C0A16, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, f);
        f.setShader(null);
        stars(c, w, h, h, 420, 61);
        // A distant sun, upper right.
        f.setColor(0xFFFFFFFF);
        f.setShader(new RadialGradient(w * 0.86f, h * 0.18f, 260 * u, 0x80FFE8C0, 0x00FFE8C0, Shader.TileMode.CLAMP));
        c.drawCircle(w * 0.86f, h * 0.18f, 260 * u, f);
        f.setShader(null);
        f.setColor(0xFFFFF6E0);
        c.drawCircle(w * 0.86f, h * 0.18f, 14 * u, f);
        // The belt's haze: a broad dusty band across the vanishing point.
        c.save();
        c.rotate(-8f, w * 0.5f, h * 0.4f);
        f.setColor(0xFFFFFFFF);
        f.setShader(new LinearGradient(0, h * 0.28f, 0, h * 0.56f,
                new int[] {0x00806A5A, 0x30806A5A, 0x00806A5A}, null, Shader.TileMode.CLAMP));
        c.drawRect(-w * 0.2f, h * 0.28f, w * 1.2f, h * 0.56f, f);
        f.setShader(null);
        java.util.Random r = new java.util.Random(8);
        for (int i = 0; i < 260; i++) {
            float x = -w * 0.1f + r.nextFloat() * w * 1.2f;
            float y = h * (0.34f + (r.nextFloat() + r.nextFloat() - 1f) * 0.1f);
            f.setColor(0x80000000 | (r.nextInt(3) == 0 ? 0x8A7A6A : 0x5A5048));
            c.drawCircle(x, y, (0.8f + r.nextFloat() * 2.2f) * u, f);
        }
        c.restore();
        // A gas giant, lower left, banded.
        float gx = w * 0.10f;
        float gy = h * 0.95f;
        float gr = 420 * u;
        c.save();
        android.graphics.Path clip = new android.graphics.Path();
        clip.addCircle(gx, gy, gr, android.graphics.Path.Direction.CW);
        c.clipPath(clip);
        f.setColor(0xFFFFFFFF);
        f.setShader(new LinearGradient(0, gy - gr, 0, gy + gr,
                new int[] {0xFFE0A070, 0xFFB86A48, 0xFFD8B088, 0xFF9A5838, 0xFFC08A60, 0xFF7A4028},
                null, Shader.TileMode.CLAMP));
        c.drawRect(gx - gr, gy - gr, gx + gr, gy + gr, f);
        f.setShader(null);
        for (int i = 0; i < 14; i++) {
            f.setColor(r.nextBoolean() ? 0x30FFFFFF : 0x30000000);
            float y = gy - gr + r.nextFloat() * gr * 2;
            c.drawRect(gx - gr, y, gx + gr, y + (4 + r.nextFloat() * 14) * u, f);
        }
        f.setColor(0xFFFFFFFF);
        f.setShader(new RadialGradient(gx + gr * 0.5f, gy - gr * 0.5f, gr * 1.6f, 0x00000000, 0xE0000000,
                Shader.TileMode.CLAMP));
        c.drawRect(gx - gr, gy - gr, gx + gr, gy + gr, f);
        f.setShader(null);
        c.restore();
        Paint rim = new Paint(Paint.ANTI_ALIAS_FLAG);
        rim.setStyle(Paint.Style.STROKE);
        rim.setStrokeWidth(3 * u);
        rim.setColor(0x80FFD8B0);
        c.drawArc(new android.graphics.RectF(gx - gr, gy - gr, gx + gr, gy + gr), 250, 80, false, rim);
        return b;
    }
}

package com.codex.waterrowerdiagnostic;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;

/**
 * Chapter 5, THE CLOSING THROAT: Wedge's nine-second wormhole is collapsing from the back forward,
 * and the Rusty Oar has to outrow it.
 *
 * <p>The camera rides behind the ship down a bending tunnel of violet and teal rings. The rings
 * stream past at the boat's coasted speed, every catch fires a bright pulse ring off the bow down the
 * tunnel, and the engines flare on the drive. Behind, the COLLAPSE gains on anything below your usual
 * pace: the nearest rings crack white-hot and the edges of the screen close in. Throats - rings that
 * pinch shut - are held-power challenges; at the fork the legs choose the gold shortcut or the long
 * main throat.
 */
final class StarshipWormhole extends StarshipScene {

    private static final int EV_THROAT = 1;
    private static final float[] THROAT_AT = {0.12f, 0.25f, 0.38f, 0.62f, 0.78f, 0.90f};
    private static final int RINGS = 16;
    private static final float SP = 2.6f;
    private static final float Z0 = 0.5f;
    private static final float ZMAX = Z0 + RINGS * SP;
    private static final float R = 4f;
    private static final float OVAL = 0.78f;
    private static final int SPOKES = 8;
    private static final int STREAKS = 36;
    private static final int PULSES = 3;
    private static final float SHIP_Z = 4f;
    private static final float GAP_MAX = 200f;

    private Bitmap back;
    private Bitmap shipBmp;
    private float vpX;
    private float vpY;
    private float focal;

    private final float[] spokeBuf = new float[(RINGS - 1) * SPOKES * 4];
    private final float[] streakBuf = new float[STREAKS * 4];
    private final float[] fracBuf = new float[3 * 14 * 4];
    private final float[] sa = new float[STREAKS];
    private final float[] sr = new float[STREAKS];
    private final float[] sz = new float[STREAKS];
    private final float[] pz = new float[PULSES];
    private final float[] pk = new float[PULSES];
    private int pulseNext;
    private final char[] chars = new char[16];

    /* simulation */
    private double travel;
    private float spin;
    private float push;
    private float lastDrive;
    private float curveX;
    private float curveY;
    private float forcedX;
    private float gap = 100f;
    private double closeAt = -100;
    private double farAt = -100;
    private boolean wasClose;
    private boolean wasFar;
    private float farBank;
    private int throatNext;
    private boolean thActive;
    private float thZ;
    private float thShrink;
    private float thR = 1f;
    private double thDoneAt = -10;
    private boolean thOk;
    private int piece;
    private double pieceAt = -10;
    private double scrapeAt = -10;
    private float exitK;
    private float prog;

    StarshipWormhole(StarshipGame g) {
        super(g);
    }

    @Override
    void build() {
        vpX = w * 0.5f;
        vpY = h * 0.42f;
        focal = 900f * u;
        back = buildBack();
        shipBmp = StarshipArt.shipRear(Math.round(520f * u));
    }

    @Override
    void release() {
        back = null;
        shipBmp = null;
    }

    @Override
    void enter(float prog) {
        travel = 0;
        gap = 100f;
        for (int i = 0; i < STREAKS; i++) {
            sa[i] = rnd.nextFloat() * 6.2832f;
            sr[i] = 0.70f + rnd.nextFloat() * 0.25f;
            sz[i] = 1f + rnd.nextFloat() * (ZMAX - 1f);
        }
        for (int i = 0; i < PULSES; i++) {
            pz[i] = ZMAX + 1;
        }
        throatNext = 0;
        while (throatNext < THROAT_AT.length && THROAT_AT[throatNext] < prog) {
            throatNext++;
        }
        thActive = false;
        piece = 0;
        exitK = 0;
    }

    /* ================================================================ simulation ===== */

    @Override
    void step(float dt, float prog) {
        this.prog = prog;
        double now = g.now();
        float speed = g.boatSpeed();
        float d = g.drive();
        push += (d - push) * Math.min(1f, dt * (d > push ? 8f : 2.2f));
        if (d > 0.12f && lastDrive <= 0.12f) {
            // The catch: a pulse ring off the bow, down the tunnel.
            pz[pulseNext] = SHIP_Z + 0.6f;
            pk[pulseNext] = Math.max(0.4f, Math.min(1.4f, g.powerK));
            pulseNext = (pulseNext + 1) % PULSES;
            g.shake.kick(3 * u);
        }
        lastDrive = d;
        boolean gold = piece == 1 && now - pieceAt < 30;
        float flow = (2.5f + speed * 6.0f) * (1f + 0.35f * push) * (gold ? 1.35f : 1f) * (1f + 3f * exitK);
        travel += flow * dt;
        spin += dt * (0.15f + 0.25f * push);
        for (int i = 0; i < STREAKS; i++) {
            sz[i] -= flow * 1.7f * dt;
            if (sz[i] < 0.8f) {
                sa[i] = rnd.nextFloat() * 6.2832f;
                sr[i] = 0.70f + rnd.nextFloat() * 0.25f;
                sz[i] = ZMAX - rnd.nextFloat() * 4f;
            }
        }
        for (int i = 0; i < PULSES; i++) {
            if (pz[i] <= ZMAX) {
                pz[i] += (flow * 1.2f + 16f) * dt;
            }
        }
        // The bend: a slow wander, swung hard toward the chosen branch after the fork.
        float tx = (float) Math.sin(now * 0.21) * 0.8f;
        float ty = (float) Math.sin(now * 0.17 + 1.0) * 0.6f;
        if (piece != 0 && now - pieceAt < 5) {
            tx = forcedX;
        }
        curveX += (tx - curveX) * Math.min(1f, dt * 0.9f);
        curveY += (ty - curveY) * Math.min(1f, dt * 0.9f);

        // The collapse behind.
        float k = g.speedK();
        float creep = 0.96f + 0.01f * Math.min(2, g.ng()) + 0.04f * prog;
        gap += (k - creep) * 18f * dt;
        if (gold) {
            gap += 1.0f * dt;
        }
        gap = Math.max(8f, Math.min(GAP_MAX, gap));
        boolean close = gap < 35f;
        boolean far = gap > 150f;
        if (close && !wasClose && now - closeAt > 25 && !g.eventActive() && g.inPlay()) {
            closeAt = now;
            g.say(StarshipLines.EV_A, StarshipGame.PR_EVENT);
        }
        if (far && !wasFar && now - farAt > 30 && !g.eventActive() && g.inPlay()) {
            farAt = now;
            g.say(StarshipLines.EV_B, StarshipGame.PR_REACT);
        }
        wasClose = close;
        wasFar = far;
        if (gap < 14f) {
            g.damage(0.6f * dt);
            if (rnd.nextFloat() < dt * 2f) {
                g.shake.kick(6 * u);
            }
        }
        if (gap > 120f && g.inPlay()) {
            farBank += dt;
            if (farBank > 10f) {
                farBank = 0;
                g.addScore(20, vpX, vpY + 60 * u);
            }
        }

        // Throats.
        if (throatNext < THROAT_AT.length && prog >= THROAT_AT[throatNext]) {
            if (g.startEvent(EV_THROAT, "THROAT PINCHING SHUT", 9f, 0.6f, StarshipGame.EV_AVG, 0,
                    StarshipLines.WARN, StarshipLines.OK, StarshipLines.FAIL)) {
                throatNext++;
                thActive = true;
                thShrink = 0.5f;
            } else if (!g.decisionActive() && !g.eventActive()) {
                throatNext++;
            }
        }
        if (g.eventId() == EV_THROAT) {
            float f = g.eventFrac();
            float target = lerp(0.78f, 0.33f, clamp01((g.eventLive() - 0.7f) / 0.35f));
            thShrink += (target - thShrink) * Math.min(1f, dt * 2f);
            thZ = lerp(ZMAX - 1f, SHIP_Z - 0.2f, f);
            thR = 1f - thShrink * smooth(f);
        } else if (thActive) {
            thZ -= flow * dt;
            if (thZ < 0.7f) {
                thActive = false;
            }
        }
    }

    @Override
    void onEvent(int id, boolean ok) {
        if (id != EV_THROAT) {
            return;
        }
        thDoneAt = g.now();
        thOk = ok;
        float sx = shipX();
        float sy = shipY();
        if (ok) {
            g.addScore(100, sx, sy - 160 * u);
            g.shake.kick(5 * u);
            gap = Math.min(GAP_MAX, gap + 8f);
            for (int i = 0; i < 18; i++) {
                float a = i * 0.349f;
                g.fx.spawn(sx, sy, (float) Math.cos(a) * 520 * u, (float) Math.sin(a) * 380 * u, 0.6f, 4 * u,
                        0xFFBFF6FF, false);
            }
        } else {
            scrapeAt = g.now();
            g.damage(4f);
            g.shake.kick(18 * u);
            g.hitStop = 0.12f;
            g.addScore(10, sx, sy - 160 * u);
            for (int i = 0; i < 26; i++) {
                float side = i % 2 == 0 ? -1f : 1f;
                g.fx.spawn(sx + side * 230 * u, sy - 20 * u, side * rnd.nextFloat() * 520 * u,
                        (rnd.nextFloat() - 0.7f) * 520 * u, 0.7f, 3 * u, 0xFFFFC070, true);
            }
        }
    }

    @Override
    float decisionAt(int i) {
        return 0.45f;
    }

    @Override
    void onDecision(int i, boolean bold) {
        pieceAt = g.now();
        if (bold) {
            piece = 1;
            forcedX = 1.1f;
            gap = Math.min(GAP_MAX, gap + 25f);
            g.shake.kick(14 * u);
        } else {
            piece = 2;
            forcedX = -1.1f;
            gap = Math.max(8f, gap - 10f);
        }
    }

    /* ================================================================ projection ===== */

    private float cx(float z) {
        float t = z / ZMAX;
        return vpX + curveX * t * (float) Math.sqrt(t) * w * 0.30f;
    }

    private float cy(float z) {
        float t = z / ZMAX;
        return vpY + curveY * t * (float) Math.sqrt(t) * h * 0.18f;
    }

    private float shipX() {
        return vpX + curveX * 50 * u;
    }

    private float shipY() {
        return h * 0.70f - 26 * u * push;
    }

    /* ================================================================ drawing ===== */

    @Override
    void draw(Canvas c) {
        double now = g.now();
        boolean gold = piece == 1 && now - pieceAt < 30;
        float ck = clamp01((60f - gap) / 50f);
        c.drawBitmap(back, 0, 0, bp);
        // The far end, where the light is, swings with the bend.
        float ex = cx(ZMAX);
        float ey = cy(ZMAX);
        Fx.glow(c, ex, ey, (150 + 40 * push) * u, gold ? 0xE0FFD070 : 0xD0E8D8FF);
        if (g.decisionActive() || (piece != 0 && now - pieceAt < 4)) {
            drawFork(c, ex, ey, now);
        }
        c.save();
        c.translate(g.shake.dx, g.shake.dy);
        drawSpokes(c, gold);
        drawRings(c, now, gold);
        drawStreaks(c);
        drawPulses(c);
        if (thActive) {
            drawThroat(c, now);
        }
        drawShip(c, now);
        if (ck > 0.05f) {
            drawFracture(c, now, ck);
        }
        c.restore();
        Fx.vignette(c, w, h, 0.35f + 0.75f * ck, ck > 0.3f ? 0x3A0812 : 0x0A0418);
    }

    private long ringBase() {
        return (long) Math.floor(travel / SP);
    }

    private float ringZ(int n) {
        float f = (float) ((travel % SP) / SP);
        return Z0 + (n + 1 - f) * SP;
    }

    private void drawRings(Canvas c, double now, boolean gold) {
        long base = ringBase();
        // Far to near so the near, thicker rings sit on top.
        for (int n = RINGS - 1; n >= 0; n--) {
            float z = ringZ(n);
            float rr = R * focal / z;
            if (rr > w * 1.4f) {
                continue;
            }
            float fade = clamp01((ZMAX - z) / 8f);
            boolean odd = ((base + n) & 1) == 1;
            int rgb = gold ? (odd ? 0xFFD070 : 0xFFF2C0) : (odd ? 0x8A4DFF : 0x3FE0E0);
            float bright = 0.55f + 0.45f * push;
            int a = (int) (255 * fade * Math.min(1f, bright + (z < 8f ? 0.3f : 0f)));
            float x = cx(z);
            float y = cy(z);
            sp.setColor((a << 24) | rgb);
            sp.setStrokeWidth(Math.max(2f * u, 0.22f * focal / z));
            rf.set(x - rr, y - rr * OVAL, x + rr, y + rr * OVAL);
            c.drawOval(rf, sp);
        }
    }

    private void drawSpokes(Canvas c, boolean gold) {
        int n = 0;
        float prevZ = ringZ(0);
        for (int r = 1; r < RINGS; r++) {
            float z = ringZ(r);
            float ax = cx(prevZ);
            float ay = cy(prevZ);
            float bx = cx(z);
            float by = cy(z);
            float sa0 = R * focal / prevZ;
            float sa1 = R * focal / z;
            for (int j = 0; j < SPOKES; j++) {
                float th0 = j * 0.7854f + spin + 0.05f * prevZ;
                float th1 = j * 0.7854f + spin + 0.05f * z;
                spokeBuf[n++] = ax + (float) Math.cos(th0) * sa0;
                spokeBuf[n++] = ay + (float) Math.sin(th0) * sa0 * OVAL;
                spokeBuf[n++] = bx + (float) Math.cos(th1) * sa1;
                spokeBuf[n++] = by + (float) Math.sin(th1) * sa1 * OVAL;
            }
            prevZ = z;
        }
        sp.setColor(gold ? 0x60FFD070 : 0x5040E0E0);
        sp.setStrokeWidth(3 * u);
        c.drawLines(spokeBuf, 0, n, sp);
    }

    private void drawStreaks(Canvas c) {
        int n = 0;
        float len = 1.6f + 3f * push;
        for (int i = 0; i < STREAKS; i++) {
            float z0 = sz[i];
            float z1 = z0 + len;
            float rr = R * sr[i];
            float co = (float) Math.cos(sa[i]) * rr;
            float si = (float) Math.sin(sa[i]) * rr * OVAL;
            streakBuf[n++] = cx(z1) + co * focal / z1;
            streakBuf[n++] = cy(z1) + si * focal / z1;
            streakBuf[n++] = cx(z0) + co * focal / z0;
            streakBuf[n++] = cy(z0) + si * focal / z0;
        }
        sp.setColor(0xA0E6DDFF);
        sp.setStrokeWidth(3 * u);
        c.drawLines(streakBuf, 0, n, sp);
    }

    private void drawPulses(Canvas c) {
        for (int i = 0; i < PULSES; i++) {
            float z = pz[i];
            if (z > ZMAX) {
                continue;
            }
            float t = (z - SHIP_Z) / (ZMAX - SHIP_Z);
            int a = (int) (230 * clamp01(1f - t) * Math.min(1f, pk[i]));
            float rr = R * 0.92f * focal / z;
            float x = cx(z);
            float y = cy(z);
            sp.setColor((a << 24) | 0xDFFBFF);
            sp.setStrokeWidth(Math.max(3f * u, 0.16f * focal / z * pk[i]));
            rf.set(x - rr, y - rr * OVAL, x + rr, y + rr * OVAL);
            c.drawOval(rf, sp);
        }
    }

    private void drawThroat(Canvas c, double now) {
        float z = Math.max(0.7f, thZ);
        float rr = R * thR * focal / z;
        float x = cx(z);
        float y = cy(z);
        boolean live = g.eventId() == EV_THROAT;
        boolean blink = (now % 0.4) < 0.25;
        int col = !live ? (thOk ? 0xFFBFF6FF : 0xFFFF7040) : blink ? 0xFFFF5A30 : 0xFFFFA040;
        sp.setColor(col);
        sp.setStrokeWidth(Math.max(6f * u, 0.5f * focal / z));
        rf.set(x - rr, y - rr * OVAL, x + rr, y + rr * OVAL);
        c.drawOval(rf, sp);
        sp.setColor(0xFFFFF0D0);
        sp.setStrokeWidth(Math.max(2f * u, 0.12f * focal / z));
        c.drawOval(rf, sp);
        // Four hot clamps squeezing it shut.
        for (int j = 0; j < 4; j++) {
            float th = j * 1.5708f + 0.785f + spin * 2f;
            Fx.glow(c, x + (float) Math.cos(th) * rr, y + (float) Math.sin(th) * rr * OVAL,
                    Math.max(18f * u, 0.6f * focal / z), 0xC0FF7A30);
        }
    }

    private void drawFork(Canvas c, float ex, float ey, double now) {
        float pulse = 0.85f + 0.15f * (float) Math.sin(now * 4);
        // Wide apart so both branches show either side of the decision panel, and on the same sides
        // as its options: the long blue main throat left (EASE OFF), the gold shortcut right (SURGE).
        float off = 600 * u;
        float hr = 80 * u * pulse;
        Fx.glow(c, ex - off, ey, hr * 2.8f, 0xC08070FF);
        Fx.glow(c, ex + off, ey, hr * 2.4f, 0xE0FFB040);
        p.setStyle(Paint.Style.FILL);
        p.setColor(0xFFC8C0FF);
        rf.set(ex - off - hr, ey - hr * 0.8f, ex - off + hr, ey + hr * 0.8f);
        c.drawOval(rf, p);
        p.setColor(0xFFFFE6A0);
        rf.set(ex + off - hr * 0.55f, ey - hr * 0.8f, ex + off + hr * 0.55f, ey + hr * 0.8f);
        c.drawOval(rf, p);
    }

    private void drawShip(Canvas c, double now) {
        float scale = 1f - 0.08f * push;
        float sx = shipX();
        float sy = shipY();
        float bw = shipBmp.getWidth() * scale;
        float bh = shipBmp.getHeight() * scale;
        float bank = -curveX * 12f + (float) Math.sin(now * 1.3) * 2f;
        boolean gold = piece == 1 && now - pieceAt < 30;
        c.save();
        c.rotate(bank, sx, sy);
        float thrust = 0.35f + 0.65f * push * Math.min(1.3f, Math.max(0.5f, g.powerK));
        int hue = gold ? 0xFFD070 : 0xC890FF;
        for (int i = 0; i < 3; i++) {
            float ex = sx - bw / 2f + bw * StarshipArt.REAR_ENGINES[i * 2];
            float ey = sy - bh / 2f + bh * StarshipArt.REAR_ENGINES[i * 2 + 1];
            Fx.glow(c, ex, ey, (60 + 120 * thrust) * u * scale, ((int) (120 + 110 * thrust) << 24) | hue);
        }
        rf.set(sx - bw / 2f, sy - bh / 2f, sx + bw / 2f, sy + bh / 2f);
        c.drawBitmap(shipBmp, null, rf, bp);
        p.setStyle(Paint.Style.FILL);
        for (int i = 0; i < 3; i++) {
            float ex = sx - bw / 2f + bw * StarshipArt.REAR_ENGINES[i * 2];
            float ey = sy - bh / 2f + bh * StarshipArt.REAR_ENGINES[i * 2 + 1];
            float er = bw * StarshipArt.REAR_ENGINE_R;
            p.setColor(gold ? 0xFFFFC040 : 0xFFB070FF);
            c.drawCircle(ex, ey, er * (0.75f + 0.2f * thrust), p);
            p.setColor(0xFFFFF4FF);
            c.drawCircle(ex, ey, er * (0.35f + 0.35f * thrust), p);
        }
        double since = now - scrapeAt;
        if (since < 0.7) {
            float f = (float) (since / 0.7);
            Fx.glow(c, sx - bw * 0.45f, sy, 120 * u, ((int) (220 * (1 - f)) << 24) | 0xFFC060);
            Fx.glow(c, sx + bw * 0.45f, sy, 120 * u, ((int) (220 * (1 - f)) << 24) | 0xFFC060);
        }
        double ok = now - thDoneAt;
        if (thOk && ok < 0.5) {
            sp.setColor(((int) (200 * (1 - ok / 0.5)) << 24) | 0xBFF6FF);
            sp.setStrokeWidth(6 * u);
            rf.set(sx - bw * 0.66f, sy - bh * 0.66f, sx + bw * 0.66f, sy + bh * 0.66f);
            c.drawOval(rf, sp);
        }
        c.restore();
    }

    /** The nearest rings crack and burn as the collapse closes in behind. */
    private void drawFracture(Canvas c, double now, float ck) {
        int seed = (int) (now * 16);
        int n = 0;
        int rings = 0;
        for (int r = 0; r < RINGS && rings < 3; r++) {
            float z = ringZ(r);
            float rr = R * focal / z;
            if (rr > w * 1.2f) {
                continue;
            }
            rings++;
            float x = cx(z);
            float y = cy(z);
            float px = 0;
            float py = 0;
            for (int j = 0; j <= 14; j++) {
                float th = j * 0.4488f;
                float jit = 1f + (hash(seed * 131 + r * 17 + (j % 14)) - 0.5f) * 0.22f * ck;
                float qx = x + (float) Math.cos(th) * rr * jit;
                float qy = y + (float) Math.sin(th) * rr * OVAL * jit;
                if (j > 0 && n + 4 <= fracBuf.length) {
                    fracBuf[n++] = px;
                    fracBuf[n++] = py;
                    fracBuf[n++] = qx;
                    fracBuf[n++] = qy;
                }
                px = qx;
                py = qy;
            }
        }
        sp.setColor(((int) (120 + 135 * ck) << 24) | 0xFFE0D0);
        sp.setStrokeWidth((3 + 5 * ck) * u);
        c.drawLines(fracBuf, 0, n, sp);
    }

    @Override
    void drawResolve(Canvas c, float t) {
        // Out the far end: the light swallows everything.
        exitK = t;
        float ex = cx(ZMAX);
        float ey = cy(ZMAX);
        Fx.glow(c, ex, ey, (150 + 1500 * t * t) * u, ((int) (255 * clamp01(t * 1.5f)) << 24) | 0xFFF6FF);
        float a = clamp01((t - 0.55f) / 0.45f);
        if (a > 0) {
            p.setStyle(Paint.Style.FILL);
            p.setColor(((int) (255 * a) << 24) | 0xFFFFFF);
            c.drawRect(0, 0, w, h, p);
        }
    }

    /* ================================================================ HUD ===== */

    @Override
    void drawHud(Canvas c) {
        double now = g.now();
        float pw = 440 * u;
        float ph = 118 * u;
        float l = w - 14 * u - pw;
        float t = g.bandHeight() + 10 * u;
        boolean close = gap < 35f;
        boolean blink = (now % 0.5) < 0.25;
        g.panel(c, l, t, l + pw, t + ph, 0xF80B0716, close ? 0xFFF0655D : 0xFF8A6DD8);
        g.bold(c, "COLLAPSE BEHIND", l + 16 * u, t + 28 * u, 13f, close && blink ? 0xFFF0655D : 0xFFC9B8FF,
                Paint.Align.LEFT);
        int n = StarshipGame.putInt(chars, 0, Math.round(gap));
        n = StarshipGame.putString(chars, n, " m");
        g.textPaint.setColor(close ? 0xFFF0655D : 0xFFF2F4FA);
        g.textPaint.setTextSize(g.dp(StarshipGame.textDp(22f)));
        g.textPaint.setTextAlign(Paint.Align.RIGHT);
        c.drawText(chars, 0, n, l + pw - 16 * u, t + 32 * u, g.textPaint);
        // The tube: collapse on the left, you on the right.
        float bl = l + 16 * u;
        float br = l + pw - 16 * u;
        float bt = t + 50 * u;
        float bb = t + 92 * u;
        p.setStyle(Paint.Style.FILL);
        p.setColor(0xFF1A1330);
        rf.set(bl, bt, br, bb);
        c.drawRoundRect(rf, 21 * u, 21 * u, p);
        float shipCx = br - 34 * u;
        float front = shipCx - 20 * u - (shipCx - 20 * u - bl) * (gap / GAP_MAX);
        p.setColor(close ? 0xFF7A1424 : 0xFF3A1A50);
        rf.set(bl, bt, Math.max(bl + 22 * u, front), bb);
        c.drawRoundRect(rf, 21 * u, 21 * u, p);
        sp.setColor(blink || !close ? 0xFFFFE0D0 : 0xFFF0655D);
        sp.setStrokeWidth(4 * u);
        float jag = 6 * u;
        c.drawLine(front, bt + 2 * u, front - jag, bt + 12 * u, sp);
        c.drawLine(front - jag, bt + 12 * u, front + jag * 0.5f, bt + 22 * u, sp);
        c.drawLine(front + jag * 0.5f, bt + 22 * u, front - jag, bt + 32 * u, sp);
        c.drawLine(front - jag, bt + 32 * u, front, bb - 2 * u, sp);
        // The ship: a little arrowhead.
        p.setColor(0xFFF2F4FA);
        path.rewind();
        path.moveTo(shipCx + 22 * u, (bt + bb) / 2f);
        path.lineTo(shipCx - 14 * u, bt + 8 * u);
        path.lineTo(shipCx - 6 * u, (bt + bb) / 2f);
        path.lineTo(shipCx - 14 * u, bb - 8 * u);
        path.close();
        c.drawPath(path, p);
        Fx.glow(c, shipCx - 18 * u, (bt + bb) / 2f, (14 + 12 * push) * u, 0xE0C890FF);
        g.label(c, "hold your usual pace to stay ahead", l + 16 * u, t + ph - 9 * u, 12f, 0xFF8D9BB0,
                Paint.Align.LEFT);
    }

    @Override
    float hudBottom() {
        return g.bandHeight() + 10 * u + 118 * u;
    }

    /* ================================================================ backdrop ===== */

    private Bitmap buildBack() {
        Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        Paint f = new Paint(Paint.ANTI_ALIAS_FLAG);
        float rad = (float) Math.hypot(w, h) * 0.6f;
        f.setColor(0xFFFFFFFF);
        f.setShader(new RadialGradient(vpX, vpY, rad,
                new int[] {0xFF6A4AA8, 0xFF2A1450, 0xFF120828, 0xFF05020C}, new float[] {0f, 0.18f, 0.5f, 1f},
                Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, f);
        f.setShader(null);
        // Smeared starlight pouring along the walls.
        java.util.Random r = new java.util.Random(23);
        Paint s = new Paint(Paint.ANTI_ALIAS_FLAG);
        s.setStyle(Paint.Style.STROKE);
        s.setStrokeCap(Paint.Cap.ROUND);
        for (int i = 0; i < 220; i++) {
            float a = r.nextFloat() * 6.2832f;
            float d0 = (0.08f + r.nextFloat() * 0.9f) * rad;
            float d1 = d0 * (1.05f + r.nextFloat() * 0.25f);
            s.setStrokeWidth((1f + r.nextFloat() * 2f) * u);
            s.setColor((r.nextInt(3) == 0 ? 0x70FFFFFF : 0x50B49CFF));
            float co = (float) Math.cos(a);
            float si = (float) Math.sin(a) * OVAL;
            c.drawLine(vpX + co * d0, vpY + si * d0, vpX + co * d1, vpY + si * d1, s);
        }
        // Faint wisps of colour in the walls.
        for (int i = 0; i < 9; i++) {
            float a = r.nextFloat() * 6.2832f;
            float d = (0.35f + r.nextFloat() * 0.5f) * rad;
            float x = vpX + (float) Math.cos(a) * d;
            float y = vpY + (float) Math.sin(a) * d * OVAL;
            float wr = (160 + r.nextFloat() * 220) * u;
            int col = r.nextBoolean() ? 0x3040E0E0 : 0x30C060FF;
            f.setColor(0xFFFFFFFF);
            f.setShader(new RadialGradient(x, y, wr, col, col & 0x00FFFFFF, Shader.TileMode.CLAMP));
            c.drawCircle(x, y, wr, f);
        }
        f.setShader(null);
        return b;
    }
}

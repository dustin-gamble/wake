package com.codex.waterrowerdiagnostic;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LightingColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;

/**
 * Chapter 3, THE GRAVEL RUN: a chase camera behind the Rusty Oar as it threads an asteroid belt,
 * with Varrak hunters closing on easy strokes.
 *
 * <p>The rocks stream out of the vanishing point at the boat's own coasted speed, so the field
 * rushes on the drive and slows through the recovery. The action loop: rocks drift into the ship's
 * lane and are bracketed red as they close; hunters overtake and turn round to shoot. <b>Every drive
 * fires the twin wing guns</b> at the most urgent target - a rock about to hit, the big rock, a hunter,
 * or failing those whatever rock is nearest - and the bolt's weight follows the stroke's power. A
 * typical stroke smashes a rock; a weak one cracks it and nudges it out of the lane. The pack in the
 * REAR CAM closes on easy rowing and their bolts start to land. The big-rock challenge is still the
 * test of holding the power for eight seconds.
 */
final class StarshipBelt extends StarshipScene {

    private static final int EV_ROCK = 1;
    private static final float[] ROCK_AT = {0.09f, 0.18f, 0.28f, 0.35f, 0.53f, 0.62f, 0.69f, 0.84f, 0.92f};
    private static final int ROCKS = 26;
    private static final int DUST = 30;
    private static final float SHIP_Z = 4f;
    private static final float SHIP_Y = 1.1f;
    private static final String[] SMASH_WORDS = {"SMASHED!", "GRAVEL!", "CRUNCH!", "POW!", "DUST!", "KER-RACK!"};

    private Bitmap back;
    private Bitmap shipBmp;
    private Bitmap hunterBmp;
    private final Bitmap[] rockBmp = new Bitmap[4];
    private LightingColorFilter hitTint;
    private LightingColorFilter redTint;
    private LightingColorFilter blackTint;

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
    private float flow;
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
    private float bigHit;
    private double grazeAt = -10;
    private int piece;
    private double pieceAt = -10;
    private double killAt = -10;
    private float exitK;
    private float farBank;
    private boolean wasPlay;
    private int kills;
    private int combo;
    private double lastKillAt = -100;
    private float recoil;
    private float outX;
    private float outY;

    /* rocks drifting into the lane */
    private static final int TRN = 4;
    private final boolean[] trOn = new boolean[TRN];
    private final float[] trX = new float[TRN];
    private final float[] trY = new float[TRN];
    private final float[] trZ = new float[TRN];
    private final float[] trS = new float[TRN];
    private final float[] trA = new float[TRN];
    private final float[] trSpin = new float[TRN];
    private final float[] trHp = new float[TRN];
    private final float[] trHit = new float[TRN];
    private final int[] trK = new int[TRN];
    private double nextThreat;

    /* a hunter that overtakes and turns to fight: 0 off, 1 sweeping in, 2 attacking, 3 peeling off, 4 dying */
    private int hState;
    private float hX;
    private float hY;
    private float hZ;
    private float hT;
    private float hHp;
    private float hHit;
    private float hRot;
    private int hSide;
    private double hFire;
    private double nextHunter;

    /* the hunter's bolts at us */
    private static final int HBN = 4;
    private final boolean[] hbOn = new boolean[HBN];
    private final float[] hbAge = new float[HBN];
    private final float[] hbX0 = new float[HBN];
    private final float[] hbY0 = new float[HBN];
    private final float[] hbX1 = new float[HBN];
    private final float[] hbY1 = new float[HBN];
    private final boolean[] hbHit = new boolean[HBN];

    /* our bolts: target type 0 nothing, 1 lane rock, 2 hunter, 3 field rock, 4 the big rock */
    private static final int BN = 8;
    private final boolean[] bOn = new boolean[BN];
    private final boolean[] bDmg = new boolean[BN];
    private final float[] bAge = new float[BN];
    private final float[] bLen = new float[BN];
    private final float[] bK = new float[BN];
    private final float[] bX0 = new float[BN];
    private final float[] bY0 = new float[BN];
    private final float[] bX1 = new float[BN];
    private final float[] bY1 = new float[BN];
    private final int[] bType = new int[BN];
    private final int[] bIdx = new int[BN];
    private int bNext;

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
        hunterBmp = StarshipArt.hunter(Math.round(300f * u));
        for (int i = 0; i < rockBmp.length; i++) {
            rockBmp[i] = StarshipArt.asteroid(Math.round(260f * u), i + 1);
        }
        hitTint = new LightingColorFilter(0xFFFFFFFF, 0x00A0A0A0);
        redTint = new LightingColorFilter(0xFFFFC0B0, 0x00401008);
        blackTint = new LightingColorFilter(0x000000, 0x06040A);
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
        double now = g.now();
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
        nextShot = now + 4;
        exitK = 0;
        kills = 0;
        combo = 0;
        lastKillAt = -100;
        hState = 0;
        for (int i = 0; i < TRN; i++) {
            trOn[i] = false;
        }
        for (int i = 0; i < BN; i++) {
            bOn[i] = false;
        }
        for (int i = 0; i < HBN; i++) {
            hbOn[i] = false;
        }
        // Two rocks already drifting into the lane, so the first stroke has something to smash.
        spawnThreat(26f);
        spawnThreat(40f);
        nextThreat = now + 3.5;
        nextHunter = now + 14;
        wasPlay = false;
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

    private boolean spawnThreat(float z) {
        for (int i = 0; i < TRN; i++) {
            if (!trOn[i]) {
                trOn[i] = true;
                trX[i] = shipXw + (rnd.nextFloat() - 0.5f) * 1.6f;
                trY[i] = SHIP_Y - 0.2f + (rnd.nextFloat() - 0.5f) * 1.0f;
                trZ[i] = z;
                trS[i] = 0.45f + rnd.nextFloat() * 0.25f;
                trA[i] = rnd.nextFloat() * 360f;
                trSpin[i] = (rnd.nextFloat() - 0.5f) * 90f;
                trHp[i] = g.ng() > 0 ? 1.05f : 0.8f;
                trHit[i] = 0;
                trK[i] = rnd.nextInt(rockBmp.length);
                return true;
            }
        }
        return false;
    }

    /* ================================================================ simulation ===== */

    @Override
    void step(float dt, float prog) {
        double now = g.now();
        float speed = g.boatSpeed();
        float d = g.drive();
        push += (d - push) * Math.min(1f, dt * (d > push ? 8f : 2.2f));
        recoil = Math.max(0f, recoil - dt * 4f);
        bigHit = Math.max(0f, bigHit - dt * 4f);
        boolean play = g.inPlay();
        if (play && !wasPlay) {
            nextThreat = now + 3.5;
            nextHunter = now + 14;
            nextShot = now + 4;
        }
        wasPlay = play;
        flow = (2.5f + speed * 6.0f) * (1f + 0.35f * push) * (1f + 2.5f * exitK);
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
        // The pack.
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
        if (gap < 38f && now > nextShot && play) {
            nextShot = now + 1.3 + rnd.nextFloat() * 1.6;
            boltAt = now;
            boltSide = rnd.nextBoolean() ? 1 : -1;
            boltHit = gap < 18f;
            if (boltHit) {
                hitAt = now;
                g.damage(1f);
                g.shake.kick(7 * u);
                if (rnd.nextInt(3) == 0) {
                    g.sayAction(StarshipLines.EV_C, 25);
                }
            }
        }
        if (gap > 60f && play) {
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

        stepThreats(dt, now, prog, play);
        stepHunter(dt, now, play);
        stepBolts(dt);
        stepHunterBolts(dt);
    }

    /* ---------------------------------------------------------------- rocks in the lane ----- */

    private void stepThreats(float dt, double now, float prog, boolean play) {
        int on = 0;
        for (int i = 0; i < TRN; i++) {
            if (trOn[i]) {
                on++;
            }
        }
        int max = prog < 0.5f ? 2 : 3;
        if (play && now >= nextThreat && on < max && g.eventId() != EV_ROCK) {
            spawnThreat(50f + rnd.nextFloat() * 6f);
            nextThreat = now + lerp(4.2f, 3.0f, prog) + rnd.nextFloat() * 1.2f;
        }
        // They drift toward us, so they close slower than the field streams past.
        float closing = 7f + 0.22f * flow;
        for (int i = 0; i < TRN; i++) {
            if (!trOn[i]) {
                continue;
            }
            trZ[i] -= closing * dt;
            trA[i] += trSpin[i] * dt;
            trHit[i] = Math.max(0f, trHit[i] - dt);
            if (trZ[i] < SHIP_Z + 0.3f) {
                trOn[i] = false;
                if (Math.abs(trX[i] - shipXw) < 1.1f && Math.abs(trY[i] - SHIP_Y) < 0.9f && play) {
                    // It hits.
                    toScreen(shipScreenX() + (trX[i] - shipXw) * 120 * u, h * 0.62f);
                    g.boom(outX, outY, 60 * u, 0xFF6A5A4E);
                    g.damage(1.2f);
                    hitAt = now;
                    g.hitStop = Math.max(g.hitStop, 0.06f);
                    g.pop("IMPACT!", outX, Math.min(outY - 120 * u, h * 0.55f), 0xFFF0655D, 32f);
                }
            }
        }
    }

    /* ---------------------------------------------------------------- the hunter ----- */

    private void stepHunter(float dt, double now, boolean play) {
        if (hState == 0) {
            float every = lerp(10f, 16f, clamp01(gap / 80f));
            if (play && now >= nextHunter && piece == 0 && !g.decisionActive() && g.eventId() != EV_ROCK) {
                hState = 1;
                hSide = rnd.nextBoolean() ? 1 : -1;
                hX = hSide * 4.5f;
                hY = 1.6f;
                hZ = 3.2f;
                hT = 0;
                hRot = 0;
                hHp = 2f + 0.5f * Math.min(2, g.ng());
                hHit = 0;
                hFire = now + 2.4;
                g.say(StarshipLines.EV_D, StarshipGame.PR_EVENT);
            } else if (now >= nextHunter) {
                nextHunter = now + 2;
            }
            if (hState == 0) {
                nextHunter = Math.min(nextHunter, now + every);
            }
            return;
        }
        hT += dt;
        hHit = Math.max(0f, hHit - dt);
        if (hState == 4) {
            hY += 2.5f * dt;
            hZ += 2f * dt;
            hRot += 260f * dt;
            if (hT > 0.9f) {
                project(hX, hY, hZ);
                g.boom(outX, outY, 70 * u, 0xFF3A221C);
                hState = 0;
                nextHunter = now + 10 + rnd.nextFloat() * 6;
            }
            return;
        }
        float ax = hSide * 1.3f + (float) Math.sin(hT * 1.3) * 1.2f;
        float ay = -0.3f + 0.5f * (float) Math.cos(hT * 0.9);
        float az = 12f + 2f * (float) Math.sin(hT * 0.7);
        if (hState == 3) {
            ay = -6f;
            az = 46f;
        }
        float e = Math.min(1f, dt * (hState == 1 ? 1.6f : 2.2f));
        hX += (ax - hX) * e;
        hY += (ay - hY) * e;
        hZ += (az - hZ) * Math.min(1f, dt * (hState == 3 ? 1.2f : 1.8f));
        hRot = (ax - hX) * -8f;
        if (hState == 1 && hT > 1.8f) {
            hState = 2;
        } else if (hState == 2 && hT > 11f) {
            hState = 3;
        } else if (hState == 3 && hZ > 40f) {
            hState = 0;
            nextHunter = now + 8 + rnd.nextFloat() * 6;
        }
        if (hState == 2 && play && now >= hFire) {
            hFire = now + 1.0 + rnd.nextFloat() * 0.6;
            fireHunterBolt();
        }
    }

    private void fireHunterBolt() {
        for (int i = 0; i < HBN; i++) {
            if (hbOn[i]) {
                continue;
            }
            project(hX, hY + 0.2f, hZ);
            hbOn[i] = true;
            hbAge[i] = 0;
            hbX0[i] = outX;
            hbY0[i] = outY;
            boolean hit = rnd.nextFloat() < Math.max(0.15f, Math.min(0.8f, (45f - gap) / 40f));
            hbHit[i] = hit;
            hbX1[i] = shipScreenX() + (hit ? (rnd.nextFloat() - 0.5f) * 120f : (rnd.nextBoolean() ? 1 : -1) * (280f + rnd.nextFloat() * 120f)) * u;
            hbY1[i] = h * 0.66f + (rnd.nextFloat() - 0.5f) * 60 * u;
            return;
        }
    }

    private void stepHunterBolts(float dt) {
        for (int i = 0; i < HBN; i++) {
            if (!hbOn[i]) {
                continue;
            }
            float before = hbAge[i];
            hbAge[i] += dt;
            if (before < 0.3f && hbAge[i] >= 0.3f && hbHit[i]) {
                hitAt = g.now();
                g.damage(0.8f);
                g.shake.kick(6 * u);
                toScreen(hbX1[i], hbY1[i]);
                g.sparks(outX, outY, 10, 360 * u, 0xFFFF8060);
            }
            if (hbAge[i] > 0.4f) {
                hbOn[i] = false;
            }
        }
    }

    /* ---------------------------------------------------------------- the wing guns ----- */

    @Override
    void onFire(float k) {
        int type = 0;
        int idx = -1;
        // A rock about to hit, the big rock, a hunter, any lane rock, then the nearest field rock.
        float best = 1e9f;
        for (int i = 0; i < TRN; i++) {
            if (trOn[i] && trZ[i] < 22f && trZ[i] < best) {
                best = trZ[i];
                type = 1;
                idx = i;
            }
        }
        if (type == 0 && bigActive && g.eventId() == EV_ROCK && bigZ < 40f) {
            type = 4;
        }
        if (type == 0 && (hState == 1 || hState == 2) && hZ > 4f) {
            type = 2;
        }
        if (type == 0) {
            for (int i = 0; i < TRN; i++) {
                if (trOn[i] && trZ[i] < best) {
                    best = trZ[i];
                    type = 1;
                    idx = i;
                }
            }
        }
        if (type == 0) {
            for (int i = 0; i < ROCKS; i++) {
                if (rz[i] > 6f && rz[i] < 26f && rz[i] < best) {
                    float sx = vpX + rx[i] * focal / rz[i];
                    float sy = vpY + ry[i] * focal / rz[i];
                    if (sx > 60 * u && sx < w - 60 * u && sy > g.bandHeight() + 150 * u && sy < h - 60 * u) {
                        best = rz[i];
                        type = 3;
                        idx = i;
                    }
                }
            }
        }
        if (type == 0) {
            // Clear space ahead: nothing to shoot, so the stroke goes to the engines.
            float ey = h * 0.70f;
            afterburn(k, shipScreenX(), ey, shipScreenX(), ey - 200f * u);
            return;
        }
        recoil = 1f;
        float sx = shipScreenX();
        float sy = h * 0.70f - 26 * u * push;
        float half = shipBmp.getWidth() * (1f - 0.08f * push) * 0.40f;
        double br = Math.toRadians(bank);
        float cs = (float) Math.cos(br);
        float sn = (float) Math.sin(br);
        for (int side = -1; side <= 1; side += 2) {
            int b = bNext;
            bNext = (bNext + 1) % BN;
            bOn[b] = true;
            bDmg[b] = side < 0;
            bAge[b] = side < 0 ? 0f : -0.04f;
            bK[b] = k;
            bType[b] = type;
            bIdx[b] = idx;
            bX0[b] = sx + side * half * cs;
            bY0[b] = sy + side * half * sn;
            aim(b);
            float ddx = bX1[b] - bX0[b];
            float ddy = bY1[b] - bY0[b];
            bLen[b] = Math.max(0.08f, Math.min(0.2f, (float) Math.sqrt(ddx * ddx + ddy * ddy) / (3600f * u)));
            toScreen(bX0[b], bY0[b]);
            g.flash(outX, outY, (40 + 30 * k) * u, 0.12f, 0xFF8FF4FF);
        }
        g.shake.kick((2f + 2f * k) * u);
    }

    /** Points bolt {@code b} at its target's current position on screen (before the camera bank). */
    private void aim(int b) {
        int i = bIdx[b];
        switch (bType[b]) {
            case 1:
                if (trOn[i]) {
                    bX1[b] = vpX + trX[i] * focal / trZ[i];
                    bY1[b] = vpY + trY[i] * focal / trZ[i];
                }
                break;
            case 2:
                if (hState == 1 || hState == 2 || hState == 3) {
                    bX1[b] = vpX + hX * focal / hZ;
                    bY1[b] = vpY + hY * focal / hZ;
                }
                break;
            case 3:
                bX1[b] = vpX + rx[i] * focal / Math.max(2f, rz[i]);
                bY1[b] = vpY + ry[i] * focal / Math.max(2f, rz[i]);
                break;
            case 4:
                bX1[b] = vpX + bigX * focal / Math.max(0.5f, bigZ);
                bY1[b] = vpY + (SHIP_Y - 0.1f) * focal / Math.max(0.5f, bigZ);
                break;
            default:
                bX1[b] = vpX + (bX0[b] - vpX) * 0.08f;
                bY1[b] = vpY;
                break;
        }
    }

    private void stepBolts(float dt) {
        for (int b = 0; b < BN; b++) {
            if (!bOn[b]) {
                continue;
            }
            float before = bAge[b];
            bAge[b] += dt;
            aim(b);
            if (before < bLen[b] && bAge[b] >= bLen[b] && bDmg[b]) {
                impact(b);
            }
            if (bAge[b] > bLen[b] + 0.06f) {
                bOn[b] = false;
            }
        }
    }

    private void impact(int b) {
        float k = bK[b];
        int i = bIdx[b];
        toScreen(bX1[b], bY1[b]);
        float x = outX;
        float y = outY;
        switch (bType[b]) {
            case 1:
                if (!trOn[i]) {
                    return;
                }
                trHp[i] -= k;
                if (trHp[i] <= 0f) {
                    trOn[i] = false;
                    float size = Math.max(40 * u, Math.min(170 * u, threatSize(i) * 0.8f));
                    g.boom(x, y, size, 0xFF6A5A4E);
                    killed(x, y, k, k >= 1.3f ? 30 : 20, SMASH_WORDS[rnd.nextInt(SMASH_WORDS.length)]);
                } else {
                    // Cracked, and knocked out of the lane.
                    trHit[i] = 0.15f;
                    trX[i] += (trX[i] >= shipXw ? 1f : -1f) * 0.7f * k;
                    g.sparks(x, y, 10, 380 * u, 0xFFFFE0B0);
                    g.pop("CRACK", x, Math.max(y - 70 * u, g.bandHeight() + 190 * u), 0xFFBFF8FF, 26f);
                }
                break;
            case 2:
                if (hState != 1 && hState != 2 && hState != 3) {
                    return;
                }
                hHp -= k;
                if (hHp <= 0f) {
                    hState = 4;
                    hT = 0;
                    g.boom(x, y, 110 * u, 0xFF3A221C);
                    gap = Math.min(100f, gap + 12f);
                    g.addScore(80, x, Math.max(y - 40 * u, g.bandHeight() + 230 * u));
                    g.pop("HUNTER DOWN!", x, Math.max(y - 100 * u, g.bandHeight() + 180 * u), 0xFFFFD27A, 40f);
                    g.hitStop = 0.12f;
                    g.say(StarshipLines.BIG_HIT, StarshipGame.PR_EVENT);
                    kills++;
                } else {
                    hHit = 0.14f;
                    g.boom(x, y, 30 * u, 0xFF3A221C);
                    g.pop("HIT", x, Math.max(y - 80 * u, g.bandHeight() + 190 * u), 0xFFBFF8FF, 26f);
                }
                break;
            case 3:
                g.boom(x, y, Math.max(36 * u, Math.min(110 * u, rs[i] * focal / Math.max(2f, rz[i]) * 0.8f)), 0xFF6A5A4E);
                g.addScore(5, x, Math.max(y - 40 * u, g.bandHeight() + 190 * u));
                spawnRock(i, 56f + rnd.nextFloat() * 6f);
                break;
            case 4:
                if (!bigActive) {
                    return;
                }
                bigHit = 1f;
                g.boom(x + (rnd.nextFloat() - 0.5f) * 60 * u, y + (rnd.nextFloat() - 0.5f) * 60 * u, 34 * u, 0xFF6A5A4E);
                g.pop("CHIP!", x, Math.max(y - 90 * u, g.bandHeight() + 190 * u), 0xFFFFE0B0, 28f);
                break;
            default:
                break;
        }
    }

    private void killed(float x, float y, float k, int points, String word) {
        double now = g.now();
        kills++;
        combo = now - lastKillAt < 4.5 ? combo + 1 : 1;
        lastKillAt = now;
        float py = Math.max(y - 90 * u, g.bandHeight() + 190 * u);
        g.addScore(points, x, py + 46 * u);
        g.pop(word, x, py, k >= 1.3f ? 0xFFFFE070 : 0xFFFFA040, k >= 1.3f ? 38f : 32f);
        g.hitStop = Math.max(g.hitStop, 0.05f);
        if (combo >= 3) {
            g.addScore(Math.min(50, 10 * combo), -1, 0);
        }
        if (rnd.nextInt(3) == 0) {
            g.sayAction(StarshipLines.HIT, 16);
        }
    }

    /** Projects a world point into {@link #outX}/{@link #outY}, through the camera's bank. */
    private void project(float x, float y, float z) {
        toScreen(vpX + x * focal / z, vpY + y * focal / z);
    }

    /** The camera banks the whole scene a little; effects drawn by the game need the same turn. */
    private void toScreen(float x, float y) {
        double a = Math.toRadians(bank * 0.35f);
        float cs = (float) Math.cos(a);
        float sn = (float) Math.sin(a);
        float px = vpX;
        float py = h * 0.6f;
        float ddx = x - px;
        float ddy = y - py;
        outX = px + ddx * cs - ddy * sn;
        outY = py + ddx * sn + ddy * cs;
    }

    @Override
    void onEvent(int id, boolean ok) {
        if (id != EV_ROCK) {
            return;
        }
        if (ok) {
            g.addScore(100, shipScreenX(), h * 0.5f);
            g.shake.kick(5 * u);
            if (bigActive) {
                // Swung wide and blew it apart on the way past.
                project(bigX, SHIP_Y - 0.1f, Math.max(1.5f, bigZ));
                g.boom(outX, outY, 170 * u, 0xFF6A5A4E);
                bigActive = false;
            }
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
                drawHunter(c, now);
                drawThreats(c, now);
                drawShip(c, now);
                shipDrawn = true;
            }
            drawRock(c, i);
        }
        if (!bigDrawn) {
            drawBig(c, now);
        }
        if (!shipDrawn) {
            drawHunter(c, now);
            drawThreats(c, now);
            drawShip(c, now);
        }
        drawHunterBolts(c);
        drawBolts(c);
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

    /**
     * Drawn half-size of lane rock {@code i}: true perspective, with a floor that grows as it closes.
     * In perspective alone a lane rock was a speck until the last second (round-2 film); now it is
     * ~70 px across when it appears and ~230 px as it reaches the ship.
     */
    private float threatSize(int i) {
        float z = trZ[i];
        float t = clamp01((z - SHIP_Z) / (50f - SHIP_Z));
        float floor = (trS[i] / 0.57f) * (34f + 76f * (1f - t)) * u;
        return Math.max(trS[i] * focal / z, floor);
    }

    private boolean onCourse(int i) {
        return Math.abs(trX[i] - shipXw) < 1.1f && Math.abs(trY[i] - SHIP_Y) < 0.9f;
    }

    private void drawThreats(Canvas c, double now) {
        boolean blink = (now % 0.4) < 0.25;
        // The one that will hit first carries the warning.
        int warn = -1;
        for (int i = 0; i < TRN; i++) {
            if (trOn[i] && trZ[i] < 30f && onCourse(i) && (warn < 0 || trZ[i] < trZ[warn])) {
                warn = i;
            }
        }
        for (int i = 0; i < TRN; i++) {
            if (!trOn[i]) {
                continue;
            }
            float z = trZ[i];
            float sx = vpX + trX[i] * focal / z;
            float sy = vpY + trY[i] * focal / z;
            float size = threatSize(i);
            int alpha = z > 46f ? (int) (255 * clamp01((56f - z) / 10f)) : 255;
            boolean course = onCourse(i);
            // A hot halo on a lane rock, so it stands out from the field rocks streaming past.
            Fx.glow(c, sx, sy, size * 1.7f, ((int) ((course ? 170 : 90) * alpha / 255f) << 24) | 0xFF6A30);
            c.save();
            c.rotate(trA[i], sx, sy);
            float ro = size * 1.15f;
            rf.set(sx - ro, sy - ro, sx + ro, sy + ro);
            bp.setColorFilter(blackTint);
            bp.setAlpha(alpha * 235 / 255);
            c.drawBitmap(rockBmp[trK[i]], null, rf, bp);
            bp.setAlpha(alpha);
            bp.setColorFilter(trHit[i] > 0 ? hitTint : z < 30f ? redTint : null);
            rf.set(sx - size, sy - size, sx + size, sy + size);
            c.drawBitmap(rockBmp[trK[i]], null, rf, bp);
            c.restore();
            bp.setColorFilter(null);
            bp.setAlpha(255);
            if (z < 30f) {
                // Bracketed: this one is coming for us.
                float b = Math.max(30 * u, size * 0.92f);
                float l = Math.max(14 * u, b * 0.35f);
                sp.setColor(i == warn && blink ? 0xFFFFFFFF : blink ? 0xFFFF4A3A : 0xC0FF8A3A);
                sp.setStrokeWidth(5 * u);
                c.drawLine(sx - b, sy - b, sx - b + l, sy - b, sp);
                c.drawLine(sx - b, sy - b, sx - b, sy - b + l, sp);
                c.drawLine(sx + b, sy - b, sx + b - l, sy - b, sp);
                c.drawLine(sx + b, sy - b, sx + b, sy - b + l, sp);
                c.drawLine(sx - b, sy + b, sx - b + l, sy + b, sp);
                c.drawLine(sx - b, sy + b, sx - b, sy + b - l, sp);
                c.drawLine(sx + b, sy + b, sx + b - l, sy + b, sp);
                c.drawLine(sx + b, sy + b, sx + b, sy + b - l, sp);
            }
            if (i == warn) {
                g.tag(c, "INCOMING!", sx, Math.max(sy - size * 0.92f - 26 * u, g.bandHeight() + 170 * u), 24f,
                        blink ? 0xFFFF6A4A : 0xFFFFE6D8);
            }
        }
    }

    private void drawHunter(Canvas c, double now) {
        if (hState == 0) {
            return;
        }
        float z = Math.max(1.5f, hZ);
        float sx = vpX + hX * focal / z;
        float sy = vpY + hY * focal / z;
        float size = 2.4f * focal / z;
        if (sx < -size || sx > w + size || sy > h + size) {
            return;
        }
        c.save();
        c.rotate(hRot, sx, sy);
        bp.setColorFilter(hHit > 0 ? hitTint : null);
        rf.set(sx - size / 2f, sy - size * 0.29f, sx + size / 2f, sy + size * 0.29f);
        c.drawBitmap(hunterBmp, null, rf, bp);
        bp.setColorFilter(null);
        if (hState == 2 || hState == 1) {
            float charge = clamp01(1f - (float) (hFire - now) / 0.7f);
            Fx.glow(c, sx, sy + size * 0.06f, size * (0.22f + 0.2f * charge), 0xC0FF3020);
        }
        if (hState == 4) {
            Fx.glow(c, sx, sy, size * 0.5f, 0xA0FF8A30);
        }
        c.restore();
        if (hState == 2 || hState == 1) {
            // Its health, under it.
            float bw = Math.max(90 * u, size * 0.7f);
            float by = sy + size * 0.36f;
            p.setStyle(Paint.Style.FILL);
            p.setColor(0xE0100808);
            rf.set(sx - bw / 2f - 3 * u, by - 3 * u, sx + bw / 2f + 3 * u, by + 11 * u);
            c.drawRoundRect(rf, 5 * u, 5 * u, p);
            p.setColor(0xFFFF4A2A);
            rf.set(sx - bw / 2f, by, sx - bw / 2f + bw * clamp01(hHp / (2f + 0.5f * Math.min(2, g.ng()))), by + 8 * u);
            c.drawRect(rf, p);
        }
    }

    private void drawHunterBolts(Canvas c) {
        for (int i = 0; i < HBN; i++) {
            if (!hbOn[i] || hbAge[i] > 0.3f) {
                continue;
            }
            float f = hbAge[i] / 0.3f;
            float t = Math.max(0f, f - 0.3f);
            float hx = lerp(hbX0[i], hbX1[i], f);
            float hy = lerp(hbY0[i], hbY1[i], f);
            sp.setColor(0xFFFF4030);
            sp.setStrokeWidth((4 + 8 * f) * u);
            c.drawLine(lerp(hbX0[i], hbX1[i], t), lerp(hbY0[i], hbY1[i], t), hx, hy, sp);
            sp.setColor(0xFFFFD0C0);
            sp.setStrokeWidth((1.5f + 2.5f * f) * u);
            c.drawLine(lerp(hbX0[i], hbX1[i], t), lerp(hbY0[i], hbY1[i], t), hx, hy, sp);
        }
    }

    private void drawBolts(Canvas c) {
        for (int b = 0; b < BN; b++) {
            if (!bOn[b] || bAge[b] < 0) {
                continue;
            }
            float k = bK[b];
            float f = Math.min(1f, bAge[b] / bLen[b]);
            float tail = bAge[b] > bLen[b] ? Math.min(1f, (bAge[b] - bLen[b]) / 0.06f) : Math.max(0f, f - 0.45f);
            float hx = lerp(bX0[b], bX1[b], f);
            float hy = lerp(bY0[b], bY1[b], f);
            // Perspective: fatter near the guns, thinner as it reaches into the field.
            beam(c, lerp(bX0[b], bX1[b], tail), lerp(bY0[b], bY1[b], tail), hx, hy, (5f + 6f * k) * u * (1.2f - 0.6f * f),
                    0xC05FE8FF);
            Fx.glow(c, hx, hy, (22f + 14f * k) * u, 0xE08FF4FF);
        }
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
        bp.setColorFilter(bigHit > 0.5f ? hitTint : null);
        c.drawBitmap(rockBmp[0], null, rf, bp);
        bp.setColorFilter(null);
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
        float thrust = Math.min(1.2f, 0.35f + 0.65f * push * Math.min(1.5f, Math.max(0.5f, g.lastFireK)) + 0.8f * boost);
        boolean blue = (piece == 2 && now - pieceAt < 6) || boost > 0.25f;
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
        // The wing guns, hot after a shot.
        for (int side = -1; side <= 1; side += 2) {
            float gx = sx + side * bw * 0.40f;
            p.setColor(0xFF2A323C);
            c.drawCircle(gx, sy, 16 * u * scale, p);
            p.setColor(0xFF5FE8FF);
            c.drawCircle(gx, sy, (5 + 5 * recoil) * u * scale, p);
            if (recoil > 0.05f) {
                Fx.glow(c, gx, sy, (30 + 40 * recoil) * u, ((int) (220 * recoil) << 24) | 0x8FF4FF);
            }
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
        int n = StarshipGame.putString(chars, 0, "SMASHED ");
        n = StarshipGame.putInt(chars, n, kills);
        g.textPaint.setColor(0xFF8FE8F4);
        g.textPaint.setTextSize(g.dp(StarshipGame.textDp(12f)));
        g.textPaint.setTextAlign(Paint.Align.RIGHT);
        c.drawText(chars, 0, n, l + pw - 40 * u, t + 25 * u, g.textPaint);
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
        n = StarshipGame.putString(chars, 0, "GAP ");
        n = StarshipGame.putInt(chars, n, Math.round(gap));
        chars[n++] = '%';
        g.textPaint.setColor(0xFFE6EDF7);
        g.textPaint.setTextSize(g.dp(StarshipGame.textDp(14f)));
        g.textPaint.setTextAlign(Paint.Align.RIGHT);
        c.drawText(chars, 0, n, l + pw - 14 * u, t + ph - 11 * u, g.textPaint);
    }

    private final char[] chars = new char[16];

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

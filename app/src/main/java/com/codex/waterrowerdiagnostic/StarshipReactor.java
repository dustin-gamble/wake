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
 * reactor, so you row it awake - while Varrak boarders pour through the breached hatch on the right
 * and walk at the conduit to cut it.
 *
 * <p>The action loop: every catch sends a pulse of light down the conduit into the ring, and half way
 * through the drive the reactor <b>zaps the nearest boarder</b> with a bolt of lightning from its core.
 * A typical stroke fries one and throws it back across the room; a weak one only stuns it; a big one
 * chains to a second. A boarder that reaches the conduit cuts it - sparks, lost charge, a scratched
 * hull - until it is zapped. A shielded brute comes through the hatch four times (hold the power to
 * charge the big zap), and the reactor stalls three times and needs three hard kicks.
 */
final class StarshipReactor extends StarshipScene {

    private static final int EV_DOOR = 1;
    private static final int EV_STALL = 2;
    private static final float[] DOOR_AT = {0.14f, 0.40f, 0.66f, 0.86f};
    private static final float[] STALL_AT = {0.27f, 0.55f, 0.78f};
    private static final String[] ZAP_WORDS = {"ZAP!", "FRIED!", "CRISPY!", "BZZT!", "ZORCH!", "SIZZLE!"};
    private static final float[] HUD_W = {0.08f, 0.13f, 0.14f, 0.12f, 0.14f, 0.13f, 0.14f, 0.12f};
    private static final float[] HUD_H = {0.55f, 0.8f, 0.9f, 1f, 1f, 0.9f, 0.75f, 0.5f};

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
    private float aiX;
    private float aiY;
    private float aiS;
    private float heroS;
    private float flyR;
    private float footY;
    private float hackX;
    private float cutX;
    private float cutY;
    private double catchAt = -10;
    private final float[] cable = new float[40];
    private final float[] cableLines = new float[19 * 4];
    private final float[] strips = new float[40];
    private final float[] bolt = new float[64];
    private final float[] zapBuf = new float[12 * 4 * 2];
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
    private double flareAt = -100;
    private boolean hot;
    private double kickAt = -100;
    private float coreFlash;
    private float zoomKick;
    private boolean wasPlay;
    private double nextSpawn;
    private double nextSteam;
    private double nextSpark;
    private int kills;
    private int combo;
    private double lastKillAt = -100;
    private double cutSaidAt = -100;
    private double lastCutAt = -100;

    /* boarders: 0 off, 1 walking, 2 cutting the conduit, 3 thrown by a zap */
    private static final int BN = 7;
    private final int[] bState = new int[BN];
    private final boolean[] bBrute = new boolean[BN];
    private final float[] bX = new float[BN];
    private final float[] bLift = new float[BN];
    private final float[] bVx = new float[BN];
    private final float[] bVy = new float[BN];
    private final float[] bRot = new float[BN];
    private final float[] bVr = new float[BN];
    private final float[] bHp = new float[BN];
    private final float[] bFlash = new float[BN];
    private final float[] bStun = new float[BN];
    private final float[] bT = new float[BN];
    private final float[] bScale = new float[BN];
    private final float[] bPh = new float[BN];
    private final float[] bCut = new float[BN];
    private final float[] bSmoke = new float[BN];

    /* the brute's challenge */
    private int brute = -1;
    private float shieldHit;
    private int shieldHits;
    private double punchAt = -100;
    private boolean punched;
    private double megaAt = -100;

    /* zaps: a lightning bolt that lives for a moment, re-rolled as it crackles */
    private static final int ZN = 5;
    private final boolean[] zOn = new boolean[ZN];
    private final float[] zAge = new float[ZN];
    private final float[] zLen = new float[ZN];
    private final float[] zX0 = new float[ZN];
    private final float[] zY0 = new float[ZN];
    private final float[] zX1 = new float[ZN];
    private final float[] zY1 = new float[ZN];
    private final float[] zK = new float[ZN];
    private final int[] zSeed = new int[ZN];
    private int zNext;
    private int seedTick;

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
        aiX = w * 0.11f;
        aiY = h * 0.60f;
        aiS = 2.6f * u;
        footY = h * 0.86f;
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
        // Where a boarder stands to cut the conduit, and the spot it cuts.
        cutX = cable[16 * 2];
        cutY = cable[16 * 2 + 1] - 14 * u;
        hackX = cutX + 70 * u;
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
        double now = g.now();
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
        flareAt = -100;
        for (int i = 0; i < pulseT.length; i++) {
            pulseT[i] = -1;
        }
        for (int i = 0; i < BN; i++) {
            bState[i] = 0;
        }
        for (int i = 0; i < ZN; i++) {
            zOn[i] = false;
        }
        brute = -1;
        punchAt = -100;
        megaAt = -100;
        kills = 0;
        combo = 0;
        lastKillAt = -100;
        // One already through the hatch and walking, so the first stroke has a target.
        int b = spawnBoarder(false);
        if (b >= 0) {
            bX[b] = doorX - 200 * u;
        }
        nextSpawn = now + 2.5;
        nextSteam = now + 4;
        nextSpark = now + 6;
        wasPlay = false;
    }

    /* ================================================================ simulation ===== */

    @Override
    void step(float dt, float prog) {
        double now = g.now();
        float d = g.drive();
        push += (d - push) * Math.min(1f, dt * (d > push ? 9f : 2.5f));
        boolean play = g.inPlay();
        if (play && !wasPlay) {
            nextSpawn = now + 2.5;
            nextSteam = now + 4;
            nextSpark = now + 6;
        }
        wasPlay = play;
        coreFlash = Math.max(0f, coreFlash - dt * 3f);
        zoomKick = Math.max(0f, zoomKick - dt * 4f);
        shieldHit = Math.max(0f, shieldHit - dt * 4f);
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
                pulseT[i] += dt / 0.45f;
                if (pulseT[i] > 1f) {
                    pulseT[i] = -1;
                }
            }
        }
        int lit = Math.min(8, (int) (charge / 12.5f));
        if (lit > sections) {
            sections = lit;
            if (play) {
                g.sayNext(StarshipLines.EV_D, StarshipGame.PR_EVENT);
                g.addScore(40, ringX, ringY - ringR * 0.5f);
                flareAt = now;
            }
        }
        // Challenges.
        if (doorNext < DOOR_AT.length && prog >= DOOR_AT[doorNext]) {
            if (g.startEvent(EV_DOOR, "BRUTE AT THE HATCH", 12f, 0.6f, StarshipGame.EV_AVG, 0,
                    StarshipLines.WARN, StarshipLines.OK, StarshipLines.FAIL)) {
                doorNext++;
                brute = spawnBoarder(true);
                shieldHits = 0;
                punched = false;
                punchAt = -100;
                g.pop("BRUTE!", doorX - 160 * u, h * 0.46f, 0xFFFF5A40, 44f);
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
        if (now - boltAt > 0.07) {
            boltAt = now;
            makeBolt();
            seedTick++;
        }
        stepBoarders(dt, now, prog, play);
        stepBrute(now);
        for (int i = 0; i < ZN; i++) {
            if (zOn[i]) {
                zAge[i] += dt;
                if (zAge[i] > zLen[i]) {
                    zOn[i] = false;
                }
            }
        }
        // The ship complains: steam from the pipes, sparks from the wall panels.
        if (play && now >= nextSteam) {
            nextSteam = now + 4 + rnd.nextFloat() * 4;
            int pipe = rnd.nextInt(4);
            float sx = w * (0.40f + rnd.nextFloat() * 0.10f);
            float sy = (58 + pipe * 22) * u + pipe * 6 * u;
            for (int i = 0; i < 12; i++) {
                g.fx.spawn(sx, sy, (rnd.nextFloat() - 0.5f) * 220 * u, (40 + rnd.nextFloat() * 180) * u,
                        1.1f, (8 + rnd.nextFloat() * 10) * u, 0x60E8F0F8, false);
            }
        }
        if (play && now >= nextSpark) {
            nextSpark = now + 5 + rnd.nextFloat() * 5;
            int i = rnd.nextInt(5);
            float px = w * (0.03f + i * 0.065f) + (i % 2) * 10 * u + 35 * u;
            float py = h * (0.25f + (i % 3) * 0.05f) + 20 * u;
            g.sparks(px, py, 14, 320 * u, 0xFFFFD080);
            g.flash(px, py, 50 * u, 0.15f, 0xFFFFD080);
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

    /* ---------------------------------------------------------------- boarders ----- */

    private int spawnBoarder(boolean isBrute) {
        int idx = -1;
        for (int i = 0; i < BN; i++) {
            if (bState[i] == 0) {
                idx = i;
                break;
            }
        }
        if (idx < 0) {
            return -1;
        }
        bState[idx] = 1;
        bBrute[idx] = isBrute;
        bX[idx] = doorX - 30 * u;
        bLift[idx] = 0;
        bVx[idx] = 0;
        bVy[idx] = 0;
        bRot[idx] = 0;
        bVr[idx] = 0;
        bHp[idx] = isBrute ? 99f : g.ng() > 0 ? 1.05f : 0.8f;
        bFlash[idx] = 0;
        bStun[idx] = 0;
        bT[idx] = 0;
        bScale[idx] = isBrute ? 1.55f : 1f;
        bPh[idx] = rnd.nextFloat() * 6f;
        bCut[idx] = 0;
        bSmoke[idx] = 0;
        g.flash(doorX, doorY, doorR * 1.1f, 0.3f, 0xFFFF5A30);
        return idx;
    }

    private void stepBoarders(float dt, double now, float prog, boolean play) {
        int walking = 0;
        for (int i = 0; i < BN; i++) {
            if ((bState[i] == 1 || bState[i] == 2) && !bBrute[i]) {
                walking++;
            }
        }
        int max = (prog < 0.5f ? 3 : 4) + Math.min(1, g.ng());
        if (brute >= 0) {
            max = 2;
        }
        if (play && now >= nextSpawn && walking < max) {
            spawnBoarder(false);
            nextSpawn = now + lerp(3.6f, 2.6f, prog) + rnd.nextFloat() * 1.0f;
        }
        if (play && walking == 0 && brute < 0 && nextSpawn > now + 0.8) {
            nextSpawn = now + 0.8;
        }
        float walk = (95f + 8f * Math.min(2, g.ng())) * u;
        for (int i = 0; i < BN; i++) {
            if (bState[i] == 0) {
                continue;
            }
            bT[i] += dt;
            bFlash[i] = Math.max(0f, bFlash[i] - dt);
            if (bState[i] == 1) {
                if (bStun[i] > 0) {
                    bStun[i] -= dt;
                    bX[i] += bVx[i] * dt;
                    bVx[i] *= (float) Math.exp(-dt * 6);
                } else if (!bBrute[i] || punchAt < 0) {
                    bX[i] -= (bBrute[i] ? 36f * u : walk) * dt;
                }
                bX[i] = Math.min(bX[i], doorX - 20 * u);
                float stop = bBrute[i] ? hackX + 80 * u : hackX;
                if (bX[i] <= stop) {
                    bX[i] = stop;
                    if (!bBrute[i]) {
                        bState[i] = 2;
                        bCut[i] = 0.6f;
                        if (now - cutSaidAt > 14 && play) {
                            cutSaidAt = now;
                            g.pop("CUTTING!", hackX, h * 0.55f, 0xFFFF5A40, 34f);
                            g.sayAction(StarshipLines.BIG_HIT, 12);
                        }
                    }
                }
            } else if (bState[i] == 2) {
                // At the conduit with a cutter: sparks, lost charge, a scratched hull.
                if (rnd.nextFloat() < dt * 20f) {
                    g.fx.spawn(cutX, cutY, (rnd.nextFloat() - 0.6f) * 320 * u, -rnd.nextFloat() * 260 * u, 0.45f,
                            2.4f * u, 0xFFFFD080, true);
                }
                bCut[i] += dt;
                if (bCut[i] >= 1.2f && play) {
                    bCut[i] -= 1.2f;
                    charge = Math.max(0f, charge - 1.5f);
                    g.damage(0.5f);
                    g.shake.kick(3 * u);
                    g.sparks(cutX, cutY, 14, 380 * u, 0xFFFFD080);
                    lastCutAt = now;
                }
            } else {
                // Thrown by a zap: across the room, a bounce, then smoke.
                bX[i] += bVx[i] * dt;
                bLift[i] += bVy[i] * dt;
                bVy[i] += 1500f * u * dt;
                bRot[i] += bVr[i] * dt;
                bVx[i] *= (float) Math.exp(-dt * (bLift[i] >= 0 ? 4f : 0.3f));
                if (bLift[i] >= 0 && bVy[i] > 0) {
                    bLift[i] = 0;
                    if (bVy[i] > 300 * u) {
                        bVy[i] = -bVy[i] * 0.3f;
                        bVr[i] *= 0.4f;
                        g.fx.spawn(bX[i], footY, 0, -60 * u, 0.6f, 10 * u, 0x60404850, false);
                    } else {
                        bVy[i] = 0;
                        bVr[i] = 0;
                    }
                }
                bSmoke[i] -= dt;
                if (bSmoke[i] <= 0) {
                    bSmoke[i] = 0.1f;
                    g.fx.spawn(bX[i], footY + bLift[i] - 50 * u * bScale[i], (rnd.nextFloat() - 0.5f) * 30 * u,
                            -70 * u, 0.9f, 8 * u, 0x60303438, false);
                }
                if (bT[i] > 1.7f || bX[i] > w + 200 * u) {
                    bState[i] = 0;
                }
            }
        }
    }

    private void stepBrute(double now) {
        if (brute < 0 || !bBrute[brute] || bState[brute] == 0) {
            return;
        }
        if (bState[brute] == 3) {
            if (bT[brute] > 1.6f) {
                brute = -1;
            }
            return;
        }
        if (punchAt > 0) {
            double t = now - punchAt;
            if (t < 0.35) {
                // The lunge at the conduit.
                bX[brute] = lerp(bX[brute], hackX + 40 * u, 0.25f);
            } else if (!punched) {
                punched = true;
                g.boom(cutX, cutY, 50 * u, 0xFF2A3440);
                g.sparks(cutX, cutY, 24, 520 * u, 0xFFFFD080);
                charge = Math.max(0f, charge - 4f);
                g.damage(4f);
                g.shake.kick(16 * u);
                g.hitStop = 0.1f;
                lastCutAt = now;
            } else if (t > 1.0) {
                // Then the reactor has its say.
                zap(ringX, ringY, chestX(brute), chestY(brute), 1.6f, 0.35f);
                killBoarder(brute, 1.6f);
                punchAt = -100;
            }
        }
        if (megaAt > 0 && now - megaAt > 0.45 && bState[brute] != 3) {
            g.boom(chestX(brute), chestY(brute), 95 * u, 0xFF5A2A1E);
            for (int i = 0; i < 16; i++) {
                g.fx.spawn(chestX(brute) - 60 * u, chestY(brute), -(150 + rnd.nextFloat() * 400) * u,
                        (rnd.nextFloat() - 0.6f) * 500 * u, 0.8f, (3 + rnd.nextFloat() * 4) * u, 0xFFFF9A50, true);
            }
            killBoarder(brute, 2f);
            g.pop("MEGA ZAP!", chestX(brute), h * 0.42f, 0xFF8FF4FF, 46f);
            megaAt = -100;
        }
    }

    float chestX(int i) {
        return bX[i] - 6 * u * bScale[i];
    }

    float chestY(int i) {
        return footY + bLift[i] - 105 * u * bScale[i];
    }

    /** Cutters first, then whoever is nearest the conduit, the brute last; -1 if nobody is in the room. */
    private int zapTarget(int exclude) {
        int best = -1;
        float bestScore = 1e9f;
        for (int i = 0; i < BN; i++) {
            if (i == exclude || (bState[i] != 1 && bState[i] != 2) || bX[i] > w - 10 * u) {
                continue;
            }
            float s = bX[i] - (bState[i] == 2 ? 10000f : 0f) + (bBrute[i] ? 20000f : 0f);
            if (s < bestScore) {
                bestScore = s;
                best = i;
            }
        }
        return best;
    }

    @Override
    void onCatch() {
        catchAt = g.now();
        pulseT[pulseNext] = 0;
        pulseNext = (pulseNext + 1) % pulseT.length;
    }

    @Override
    void onFire(float k) {
        double now = g.now();
        coreFlash = 1f;
        zoomKick = Math.min(1.4f, 0.6f + 0.5f * k);
        boolean stalled = g.eventId() == EV_STALL;
        int t = zapTarget(-1);
        if (t < 0) {
            // Nobody in the room: the bolt cracks into the hatch frame, and the next one comes sooner.
            float tx = doorX - doorR * 0.85f;
            float ty = doorY + (rnd.nextFloat() - 0.5f) * doorR;
            zap(ringX, ringY, tx, ty, k * (stalled ? 0.6f : 1f), 0.22f);
            g.sparks(tx, ty, 10, 380 * u, 0xFFBFF8FF);
            nextSpawn = Math.min(nextSpawn, now + 0.8);
            return;
        }
        zap(ringX, ringY, chestX(t), chestY(t), k, 0.22f);
        hitBoarder(t, k);
        if (k >= 1.25f) {
            int t2 = zapTarget(t);
            if (t2 >= 0) {
                zap(chestX(t), chestY(t), chestX(t2), chestY(t2), k * 0.75f, 0.24f);
                hitBoarder(t2, k * 0.75f);
            }
        }
    }

    private void zap(float x0, float y0, float x1, float y1, float k, float len) {
        int i = zNext;
        zNext = (zNext + 1) % ZN;
        zOn[i] = true;
        zAge[i] = 0;
        zLen[i] = len;
        zX0[i] = x0;
        zY0[i] = y0;
        zX1[i] = x1;
        zY1[i] = y1;
        zK[i] = k;
        zSeed[i] = rnd.nextInt(1000);
        g.flash(x1, y1, (60 + 40 * Math.min(1.6f, k)) * u, 0.18f, 0xFFBFF8FF);
    }

    private void hitBoarder(int t, float k) {
        float x = chestX(t);
        float y = chestY(t);
        if (bBrute[t]) {
            // The shield takes it - for now.
            bFlash[t] = 0.12f;
            shieldHit = 1f;
            shieldHits++;
            bStun[t] = 0.25f;
            g.sparks(x - 70 * u, y, 14, 420 * u, 0xFFFFB070);
            return;
        }
        bHp[t] -= k;
        if (bHp[t] <= 0f) {
            killBoarder(t, k);
            return;
        }
        bFlash[t] = 0.15f;
        bStun[t] = 0.8f;
        bVx[t] = 260f * u * k;
        if (bState[t] == 2) {
            bState[t] = 1;
        }
        g.sparks(x, y, 10, 380 * u, 0xFFBFF8FF);
        g.pop("STUNNED", x, y - 110 * u, 0xFFBFF8FF, 26f);
    }

    private void killBoarder(int t, float k) {
        double now = g.now();
        float kk = Math.min(1.6f, k);
        float x = chestX(t);
        float y = chestY(t);
        bState[t] = 3;
        bT[t] = 0;
        bVx[t] = (300 + 200 * kk) * u * (bBrute[t] ? 0.6f : 1f);
        bVy[t] = -(420 + 220 * kk) * u * (bBrute[t] ? 0.7f : 1f);
        bVr[t] = 260 + rnd.nextFloat() * 300;
        bFlash[t] = 0.2f;
        bSmoke[t] = 0;
        g.ring(x, y, 120 * u, 0.35f, 1f, 0xFF8FF4FF);
        g.sparks(x, y, 18, 520 * u, 0xFFDFFFFF);
        g.shake.kick((3 + 3 * kk) * u);
        kills++;
        if (bBrute[t]) {
            return;
        }
        combo = now - lastKillAt < 4.5 ? combo + 1 : 1;
        lastKillAt = now;
        boolean heavy = k >= 1.3f;
        float py = Math.min(y - 120 * u, h * 0.62f);
        g.addScore(heavy ? 35 : 25, x, py + 46 * u);
        g.pop(ZAP_WORDS[rnd.nextInt(ZAP_WORDS.length)], x, py, heavy ? 0xFFFFFFFF : 0xFF8FF4FF, heavy ? 38f : 32f);
        g.hitStop = Math.max(g.hitStop, 0.05f);
        if (combo >= 3) {
            g.addScore(Math.min(50, 10 * combo), -1, 0);
        }
        if (rnd.nextInt(3) == 0) {
            g.sayAction(StarshipLines.HIT, 16);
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
    }

    @Override
    void onEvent(int id, boolean ok) {
        if (id == EV_DOOR) {
            if (ok) {
                // The big zap: three bolts at once, and the shield goes.
                g.addScore(100, doorX - 200 * u, h * 0.40f);
                if (brute >= 0 && bState[brute] != 0 && bState[brute] != 3) {
                    megaAt = g.now();
                    for (int i = 0; i < 3; i++) {
                        zap(ringX, ringY, chestX(brute) + (i - 1) * 30 * u, chestY(brute) + (i - 1) * 40 * u, 2f, 0.5f);
                    }
                    coreFlash = 1f;
                    zoomKick = 1.6f;
                    g.shake.kick(12 * u);
                }
            } else {
                g.addScore(10, doorX - 200 * u, h * 0.40f);
                if (brute >= 0 && bState[brute] != 0 && bState[brute] != 3) {
                    punchAt = g.now();
                    punched = false;
                } else {
                    g.damage(4f);
                    charge = Math.max(0f, charge - 3f);
                }
            }
        } else if (id == EV_STALL) {
            if (ok) {
                flareAt = g.now();
                g.addScore(100, ringX, ringY - ringR * 0.5f);
                g.ring(ringX, ringY, ringR * 1.2f, 0.5f, 1f, 0xFF8FF4FF);
            } else {
                charge = Math.max(0f, charge - 5f);
                g.addScore(10, ringX, ringY - ringR * 0.5f);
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
        float sway = (float) Math.sin(now * 0.6) * 3f * u;
        c.save();
        c.translate(g.shake.dx + sway, g.shake.dy);
        // The room lurches toward the reactor on every zap: the backdrop only, so nothing drifts off
        // the particles drawn over it.
        c.save();
        float zoom = 1f + 0.014f * zoomKick;
        c.scale(zoom, zoom, ringX, ringY);
        // The chamber, lit by how much of the ship is awake.
        int level = 9 + Math.round(sections * 0.9f + push * 1.5f + flare * 3f + coreFlash * 2f);
        if (now - lastCutAt < 0.25) {
            level -= 3;
        }
        bp.setColorFilter(dim(level));
        c.drawBitmap(back, 0, 0, bp);
        bp.setColorFilter(null);
        drawStrips(c, now);
        drawRing(c, now, c01, stalled, flare, kick);
        drawCable(c);
        c.restore();
        drawDoor(c, now);
        drawBoarders(c, now);
        drawZaps(c, stalled);
        drawFrame(c, now);
        c.restore();
    }

    private void drawStrips(Canvas c, double now) {
        int on = Math.min(10, Math.round(sections * 1.25f));
        // A cut to the conduit makes the lights stutter.
        boolean stutter = now - lastCutAt < 0.4 && ((int) (now * 25) & 1) == 0;
        p.setStyle(Paint.Style.FILL);
        for (int i = 0; i < 10; i++) {
            boolean lit = i < on && !stutter;
            p.setColor(lit ? 0xFFBFF6FF : 0xFF1A222C);
            c.drawRect(strips[i * 4], strips[i * 4 + 1], strips[i * 4 + 2], strips[i * 4 + 3], p);
            if (lit && i % 2 == 0) {
                Fx.glow(c, (strips[i * 4] + strips[i * 4 + 2]) * 0.5f, strips[i * 4 + 1] + 5 * u, 50 * u, 0x405FE8FF);
            }
        }
    }

    private void drawRing(Canvas c, double now, float c01, boolean stalled, float flare, float kick) {
        float pump = 1f + 0.05f * push + 0.04f * flare + 0.03f * kick + 0.03f * coreFlash;
        float rx = ringR * 0.80f * 0.92f * pump;
        float ry = ringR * 0.80f * pump;
        int hue = stalled ? 0xFF5A3A : 0x6FF0FF;
        // Rim light: the housing's outer edge catches a cold light from above, its inner lip the plasma.
        float hx = ringR * 0.92f;
        float hy = ringR;
        sp.setStyle(Paint.Style.STROKE);
        sp.setColor(((int) (120 + 90 * Math.min(1f, c01 + flare)) << 24) | 0xCFEFFF);
        sp.setStrokeWidth(4f * u);
        rf.set(ringX - hx * 1.17f, ringY - hy * 1.17f, ringX + hx * 1.17f, ringY + hy * 1.17f);
        c.drawOval(rf, sp);
        sp.setColor(((int) (170 + 70 * Math.min(1f, c01 + flare)) << 24) | 0xEFFAFF);
        sp.setStrokeWidth(9f * u);
        c.drawArc(rf, 200f, 140f, false, sp);
        sp.setColor(((int) (90 + 140 * Math.min(1f, c01 + push * 0.5f + flare)) << 24) | hue);
        sp.setStrokeWidth(5f * u);
        rf.set(ringX - hx * 0.82f, ringY - hy * 0.82f, ringX + hx * 0.82f, ringY + hy * 0.82f);
        c.drawOval(rf, sp);
        // The core.
        float core = (50 + 150 * c01 + 70 * push + 120 * flare + 90 * coreFlash) * u;
        Fx.glow(c, ringX, ringY, core * 1.6f, ((int) (60 + 120 * Math.min(1f, c01 + flare + coreFlash)) << 24) | hue);
        p.setStyle(Paint.Style.FILL);
        p.setColor(((int) (120 + 135 * Math.min(1f, c01 + push * 0.3f + coreFlash)) << 24) | 0xE8FFFF);
        c.drawCircle(ringX, ringY, (14 + 40 * c01 + 14 * push + 16 * coreFlash) * u, p);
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
        // The conduit's core glows with the charge, and a pulse runs along it from every catch.
        float c01 = charge / 100f;
        // The tube itself, opaque (a translucent wide line beads at every joint where its round caps
        // overlap), lit teal by the charge, so the conduit stands out from the dark chamber.
        float lit = Math.min(1f, c01 + 0.5f * push);
        int tr = (int) (0x1C + (0x2E - 0x1C) * lit);
        int tg = (int) (0x34 + (0x8C - 0x34) * lit);
        int tb = (int) (0x40 + (0x9A - 0x40) * lit);
        sp.setColor(0xFF000000 | (tr << 16) | (tg << 8) | tb);
        sp.setStrokeWidth(18f * u);
        c.drawLines(cableLines, 0, cableLines.length, sp);
        sp.setColor(((int) (130 + 110 * Math.min(1f, c01 + 0.5f * push)) << 24) | 0x6FF0FF);
        sp.setStrokeWidth((7 + 5 * push) * u);
        c.drawLines(cableLines, 0, cableLines.length, sp);
        sp.setColor(((int) (150 + 100 * Math.min(1f, c01 + push)) << 24) | 0xF0FFFF);
        sp.setStrokeWidth(2.5f * u);
        c.drawLines(cableLines, 0, cableLines.length, sp);
        p.setStyle(Paint.Style.FILL);
        for (int i = 0; i < pulseT.length; i++) {
            float t = pulseT[i];
            if (t < 0) {
                continue;
            }
            for (int k = 0; k < 3; k++) {
                float tt = t - k * 0.06f;
                if (tt < 0) {
                    continue;
                }
                float f = tt * 19f;
                int j = Math.min(18, (int) f);
                float r = f - j;
                float x = lerp(cable[j * 2], cable[j * 2 + 2], r);
                float y = lerp(cable[j * 2 + 1], cable[j * 2 + 3], r);
                if (k == 0) {
                    Fx.glow(c, x, y, 80 * u, 0xD06FF0FF);
                }
                p.setColor(k == 0 ? 0xFFFFFFFF : 0xC0BFF6FF);
                c.drawCircle(x, y, (15 - k * 3) * u, p);
            }
        }
    }

    private void drawDoor(Canvas c, double now) {
        // The hatch is breached: the plate lies on the floor, red light beyond, and they keep coming.
        p.setStyle(Paint.Style.FILL);
        p.setColor(0xFF1A0606);
        c.drawCircle(doorX, doorY, doorR * 0.92f, p);
        float throb = 0.7f + 0.3f * (float) Math.sin(now * 3.0);
        Fx.glow(c, doorX, doorY, doorR * (1.0f + 0.15f * throb), ((int) (110 * throb) << 24) | 0xFF3020);
        p.setColor(0xFF3A444F);
        rf.set(doorX - doorR * 1.7f, footY - 10 * u, doorX - doorR * 0.3f, footY + 14 * u);
        c.drawRoundRect(rf, 10 * u, 10 * u, p);
        sp.setColor(0xFFE0B020);
        sp.setStrokeWidth(6 * u);
        c.drawLine(doorX - doorR * 1.4f, footY - 4 * u, doorX - doorR * 0.6f, footY - 4 * u, sp);
    }

    private void drawBoarders(Canvas c, double now) {
        for (int i = 0; i < BN; i++) {
            if (bState[i] == 0) {
                continue;
            }
            float s = bScale[i];
            float k = 150f * u * s;
            float x = bX[i];
            float foot = footY + bLift[i];
            // Stepping out of the hatch: they grow from it over the first half second.
            float grow = Math.min(1f, 0.55f + bT[i] * 0.9f);
            int tint = bFlash[i] > 0 ? 1 : bState[i] == 3 ? 2 : 0;
            float alpha = bState[i] == 3 ? clamp01((1.7f - bT[i]) / 0.5f) : 1f;
            c.save();
            c.rotate(bRot[i], x, foot - k * 0.5f);
            c.scale(grow, grow, x, foot);
            boolean cutting = bState[i] == 2;
            boarder(c, x, foot, s, now + bPh[i], bState[i] == 1 && bStun[i] <= 0, cutting, tint, alpha);
            c.restore();
            if (bBrute[i] && bState[i] != 3) {
                drawShield(c, i, now);
            }
        }
    }

    private void drawShield(Canvas c, int i, double now) {
        float k = 150f * u * bScale[i];
        float x = bX[i];
        float foot = footY + bLift[i];
        float flick = 0.75f + 0.25f * (float) Math.sin(now * 17);
        float hit = shieldHit;
        float cx = x - k * 0.45f;
        float cy = foot - k * 0.55f;
        Fx.glow(c, cx, cy, k * 0.7f, ((int) (70 + 120 * hit) << 24) | 0xFF7A3A);
        sp.setColor(hit > 0.05f ? 0xFFFFFFFF : (((int) (200 * flick) << 24) | 0xFF8A4A));
        sp.setStrokeWidth((9 + 6 * hit) * u);
        rf.set(cx - k * 0.32f, cy - k * 0.62f, cx + k * 0.32f, cy + k * 0.58f);
        c.drawArc(rf, 110, 140, false, sp);
        sp.setStrokeWidth(3 * u);
        sp.setColor(((int) (140 * flick) << 24) | 0xFFD0A0);
        rf.inset(10 * u, 14 * u);
        c.drawArc(rf, 120, 120, false, sp);
    }

    /**
     * A Varrak boarder in armour, side view, walking left with a cutter. {@code tint} 0 normal, 1 the
     * white flash of a zap, 2 charred; {@code alpha} fades a thrown one out.
     */
    private void boarder(Canvas c, float x, float foot, float s, double t, boolean walking, boolean cutting,
                         int tint, float alpha) {
        float k = 150f * u * s;
        int a = (int) (255 * alpha) << 24;
        float stride = walking ? (float) Math.sin(t * 9) * 0.16f : 0f;
        int dark = tint == 1 ? 0xFFFFFF : tint == 2 ? 0x141210 : 0x3A1610;
        int body = tint == 1 ? 0xFFFFFF : tint == 2 ? 0x2A2420 : 0xB0522E;
        int helm = tint == 1 ? 0xFFFFFF : tint == 2 ? 0x221C18 : 0x7A3424;
        if (tint == 0 && alpha > 0.9f) {
            Fx.glow(c, x, foot - k * 0.55f, k * 0.75f, 0x40FF5A20);
        }
        // Legs.
        sp.setColor(a | dark);
        sp.setStrokeWidth(k * 0.11f);
        c.drawLine(x, foot - k * 0.45f, x - k * (0.15f + stride), foot, sp);
        c.drawLine(x, foot - k * 0.45f, x + k * (0.15f + stride), foot, sp);
        // Body.
        p.setStyle(Paint.Style.FILL);
        p.setColor(a | body);
        rf.set(x - k * 0.18f, foot - k * 0.88f, x + k * 0.18f, foot - k * 0.40f);
        c.drawOval(rf, p);
        p.setColor(a | dark);
        rf.set(x - k * 0.20f, foot - k * 0.80f, x + k * 0.04f, foot - k * 0.70f);
        c.drawRect(rf, p);
        // Helmet and eyes.
        p.setColor(a | helm);
        c.drawCircle(x - k * 0.04f, foot - k * 0.98f, k * 0.13f, p);
        if (tint == 0) {
            p.setColor(a | 0xFFB040);
            c.drawCircle(x - k * 0.11f, foot - k * 1.0f, k * 0.035f, p);
            c.drawCircle(x + k * 0.0f, foot - k * 1.0f, k * 0.035f, p);
        }
        // Arms and the cutter, swinging at the conduit when it is cutting.
        float swing = cutting ? (float) Math.sin(t * 14) * 0.08f : 0f;
        float hx = x - k * (0.38f + swing);
        float hy = foot - k * (0.60f - swing);
        sp.setColor(a | dark);
        sp.setStrokeWidth(k * 0.08f);
        c.drawLine(x - k * 0.02f, foot - k * 0.74f, hx, hy, sp);
        sp.setColor(a | 0x1A1A1E);
        sp.setStrokeWidth(k * 0.06f);
        c.drawLine(hx + k * 0.06f, hy + k * 0.02f, hx - k * 0.16f, hy - k * 0.02f, sp);
        if (tint == 0) {
            Fx.glow(c, hx - k * 0.17f, hy - k * 0.02f, k * (cutting ? 0.22f : 0.1f), cutting ? 0xF0FFD080 : 0xA0FF8A40);
        }
    }

    private void drawZaps(Canvas c, boolean stalled) {
        int seed = seedTick;
        for (int i = 0; i < ZN; i++) {
            if (!zOn[i]) {
                continue;
            }
            float f = zAge[i] / zLen[i];
            float a = 1f - f * f;
            float k = Math.min(2f, zK[i]);
            float len = (float) Math.hypot(zX1[i] - zX0[i], zY1[i] - zY0[i]);
            float amp = Math.min(70f * u, len * 0.12f) * (0.8f + 0.3f * k);
            int n = lightning(zapBuf, 0, zX0[i], zY0[i], zX1[i], zY1[i], 12, amp, zSeed[i] + seed * 7);
            int n2 = lightning(zapBuf, n, zX0[i], zY0[i], zX1[i], zY1[i], 10, amp * 0.8f, zSeed[i] + seed * 13 + 5);
            int hue = stalled ? 0xFF8A5A : 0x6FF0FF;
            sp.setColor(((int) (150 * a) << 24) | hue);
            sp.setStrokeWidth((10 + 8 * k) * u);
            c.drawLines(zapBuf, 0, n2, sp);
            sp.setColor(((int) (255 * a) << 24) | 0xFFFFFF);
            sp.setStrokeWidth((3 + 2.5f * k) * u);
            c.drawLines(zapBuf, 0, n, sp);
            sp.setStrokeWidth((1.5f + k) * u);
            c.drawLines(zapBuf, n, n2 - n, sp);
            Fx.glow(c, zX1[i], zY1[i], (50 + 30 * k) * u * a, ((int) (220 * a) << 24) | 0xBFF8FF);
        }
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
        boolean blink = (g.now() % 0.8) < 0.4;
        for (int i = 0; i < 8; i++) {
            float sw = full * HUD_W[i];
            float sh = 50 * u * HUD_H[i];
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
        n = StarshipGame.putString(chars, 0, "ZAPPED ");
        n = StarshipGame.putInt(chars, n, kills);
        g.textPaint.setColor(0xFF8FE8F4);
        g.textPaint.setTextSize(g.dp(StarshipGame.textDp(11f)));
        g.textPaint.setTextAlign(Paint.Align.RIGHT);
        c.drawText(chars, 0, n, l + pw - 18 * u, t + ph - 10 * u, g.textPaint);
    }

    private final char[] chars = new char[16];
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

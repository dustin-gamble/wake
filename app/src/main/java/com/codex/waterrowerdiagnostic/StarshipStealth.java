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
 * <p>The action loop: <b>sentry drones</b> drift in over the lane, each sweeping a searchlight. Every
 * drive fires one of Wedge's jammer darts at the most dangerous sentry - a typical stroke blinds it
 * and it drops out of the sky, a weak one only makes it flicker, a big one (1.3x typical) jams two.
 * A sentry whose light sits on the hull fills the DETECTION ring, but only while the ship is NOISY:
 * every stroke that differs from your recent average makes noise, so the steadiest rowing slips
 * under the beams unseen. Fill the ring and you are SPOTTED - the alarm goes, chasers come up
 * astern, and a ten-second SPRINT shakes them off (each drive is a dash and a shot at a chaser).
 * Sensor sweeps, the cruiser decision and the vault heist sit on top of that loop.
 */
final class StarshipStealth extends StarshipScene {

    private static final int EV_SWEEP = 1;
    private static final int EV_SPRINT = 2;
    private static final float[] SWEEP_AT = {0.16f, 0.33f, 0.62f, 0.77f, 0.89f};
    private static final float SWEEP_LIMIT = 55f;
    private static final float HACK_FROM = 0.72f;
    private static final float KEY_AT = 0.815f;
    private static final float LENS_DY = 116f / 144f - 0.5f;
    private static final String[] JAM_WORDS = {"JAMMED!", "BLINDED!", "STATIC!", "LIGHTS OUT!", "NAP TIME!",
            "OFFLINE!"};
    private static final String[] CHAIN = {"", "", "DOUBLE JAM!", "TRIPLE JAM!", "JAM x4", "JAM x5", "JAM x6",
            "JAM x7", "GHOST MODE!"};
    private static final String[] QUIET_N = new String[21];

    static {
        for (int i = 1; i < QUIET_N.length; i++) {
            QUIET_N[i] = "QUIET x" + (i * 5);
        }
    }

    private Bitmap back;
    private Bitmap ceiling;
    private Bitmap floor;
    private Bitmap shipBmp;
    private Bitmap cruiserBmp;
    private Bitmap sentryBmp;
    private Bitmap chaserBmp;
    private float ppm;
    private float shipW;
    private float shipH;
    private float coneLen;
    private final Path cone = new Path();
    private static LightingColorFilter shadowTint;
    private static LightingColorFilter hitTint;
    private final char[] chars = new char[16];

    /* simulation */
    private double worldPx;
    private float push;
    private float noise;
    private float kMean = 1f;
    private boolean alarm;
    private double alarmUntil;
    private boolean sprinting;
    /** When the sprint challenge starts: at once when a sentry sees us, after the result card for a sweep. */
    private double sprintAt = -1;
    private float sprintK;
    private float surge;
    /** How far the afterburner has thrown the ship forward; left out of who-can-see-us, it is only looks. */
    private float lunge;
    private double shotAt = -10;
    private float shotY;
    private boolean shotHit;
    private int sweepNext;
    private double ghostAt;
    private double noisySaidAt = -100;
    private int piece;
    private double pieceAt = -10;
    private boolean keyTaken;
    private boolean guardsCalled;
    private float dash;
    private float exitK;
    private float shipX;
    private float shipY;
    private float prog;
    private double lastHeard = -100;
    private int warm;
    private boolean wasPlay;
    /** 0..1: how close the sentries are to seeing through the disguise. Fills only while noisy. */
    private float detect;
    private int quiet;
    private int jams;
    private int combo;
    private double lastJamAt = -100;
    private double nextSentryAt;
    private double hitAt = -10;
    private double emitAt = -10;
    private double hitPopAt = -10;
    /** Each stroke's sound, drawn as a ring leaving the hull: small and green when quiet. */
    private static final int RINGS = 4;
    private final double[] ringAt = new double[RINGS];
    private final float[] ringLoud = new float[RINGS];
    private int ringNext;

    /* sentries: 0 off, 1 patrolling, 2 jammed and falling, 3 fleeing (it called us in) */
    private static final int SN = 5;
    private final int[] sOn = new int[SN];
    private final float[] sX = new float[SN];
    private final float[] sY = new float[SN];
    private final float[] sVy = new float[SN];
    private final float[] sPh = new float[SN];
    private final float[] sHp = new float[SN];
    private final float[] sAge = new float[SN];
    private final float[] sSeen = new float[SN];
    private final float[] sLook = new float[SN];
    private final float[] sRot = new float[SN];
    private final float[] sAng = new float[SN];
    private final float[] sFlick = new float[SN];
    private final boolean[] sOver = new boolean[SN];
    private final boolean[] sPassed = new boolean[SN];

    /* chasers, astern during a sprint: 0 off, 1 chasing, 2 falling back */
    private static final int CN = 2;
    private final int[] cOn = new int[CN];
    private final float[] cGap = new float[CN];
    private final float[] cVel = new float[CN];
    private final float[] cOff = new float[CN];
    private final float[] cHp = new float[CN];
    private final float[] cX = new float[CN];
    private final float[] cY = new float[CN];
    private final double[] cFireAt = new double[CN];
    private final double[] cHitAt = new double[CN];

    /* jammer darts: target is a sentry index, 10 + a chaser index, or -1 for a ping into the dark */
    private static final int DN = 6;
    private final boolean[] dOn = new boolean[DN];
    private final float[] dX = new float[DN];
    private final float[] dY = new float[DN];
    private final float[] dVx = new float[DN];
    private final float[] dVy = new float[DN];
    private final float[] dK = new float[DN];
    private final float[] dAge = new float[DN];
    private final int[] dT = new int[DN];
    private int dNext;

    /* red bolts from the chasers */
    private static final int EB = 4;
    private static final float EB_TIME = 0.24f;
    private final boolean[] ebOn = new boolean[EB];
    private final boolean[] ebHit = new boolean[EB];
    private final float[] ebX0 = new float[EB];
    private final float[] ebY0 = new float[EB];
    private final float[] ebX1 = new float[EB];
    private final float[] ebY1 = new float[EB];
    private final float[] ebAge = new float[EB];
    private int ebNext;

    private static final int STREAKS = 16;
    private final float[] streak = new float[STREAKS * 4];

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
        shipH = shipBmp.getHeight();
        cruiserBmp = StarshipArt.cruiser(Math.round(1100f * u), 5);
        sentryBmp = buildSentry(Math.round(180f * u));
        chaserBmp = StarshipArt.drone(Math.round(230f * u));
        coneLen = h * 0.55f;
        // A sensor cone pointing down the +x axis, 1 unit long; drawn rotated and scaled.
        cone.rewind();
        cone.moveTo(0, 0);
        cone.lineTo(1f, -0.12f);
        cone.lineTo(1f, 0.12f);
        cone.close();
        if (shadowTint == null) {
            shadowTint = new LightingColorFilter(0xFF8090A8, 0);
            hitTint = new LightingColorFilter(0xFFFFFFFF, 0x705030);
        }
    }

    @Override
    void release() {
        back = null;
        ceiling = null;
        floor = null;
        shipBmp = null;
        cruiserBmp = null;
        sentryBmp = null;
        chaserBmp = null;
    }

    @Override
    void enter(float prog) {
        this.prog = prog;
        double now = g.now();
        worldPx = 0;
        noise = 20f;
        kMean = 1f;
        alarm = false;
        sprinting = false;
        sprintAt = -1;
        sprintK = 0;
        surge = 0;
        detect = 0;
        quiet = 0;
        jams = 0;
        combo = 0;
        sweepNext = 0;
        while (sweepNext < SWEEP_AT.length && SWEEP_AT[sweepNext] < prog) {
            sweepNext++;
        }
        piece = 0;
        keyTaken = prog > KEY_AT;
        guardsCalled = prog >= HACK_FROM;
        ghostAt = now;
        exitK = 0;
        lastHeard = -100;
        wasPlay = false;
        nextSentryAt = now + 0.2;
        for (int i = 0; i < RINGS; i++) {
            ringAt[i] = -100;
        }
        for (int i = 0; i < SN; i++) {
            sOn[i] = 0;
        }
        for (int i = 0; i < CN; i++) {
            cOn[i] = 0;
        }
        for (int i = 0; i < DN; i++) {
            dOn[i] = false;
        }
        for (int i = 0; i < EB; i++) {
            ebOn[i] = false;
        }
        placeShip(now);
    }

    @Override
    void step(float dt, float prog) {
        this.prog = prog;
        double now = g.now();
        boolean play = g.inPlay();
        if (play && !wasPlay) {
            // The first patrol is already in the doorway when the doors open.
            nextSentryAt = now + 0.2;
            ghostAt = now;
        }
        wasPlay = play;
        if (sprinting && g.eventId() != EV_SPRINT) {
            sprinting = false;
        }
        float speed = g.boatSpeed();
        float d = g.drive();
        push += (d - push) * Math.min(1f, dt * (d > push ? 7f : 2f));
        sprintK += ((sprinting ? 1f : 0f) - sprintK) * Math.min(1f, dt * 2.2f);
        surge = Math.max(0f, surge - dt * 1.4f);
        float dashTarget = piece == 1 && now - pieceAt < 4 ? 1f : 0f;
        dash += (dashTarget - dash) * Math.min(1f, dt * (dashTarget > dash ? 2.5f : 0.8f));
        worldPx += speed * ppm * dt * (1f + 0.8f * sprintK + 0.5f * surge + 0.9f * boost + 3f * exitK);
        noise = Math.max(0f, noise - dt * 7f);
        placeShip(now);

        if (alarm && now > alarmUntil && !sprinting) {
            endAlarm();
        }
        if (!alarm && noise >= 100f && play && g.eventId() != EV_SWEEP) {
            spotted(-1, 0);
        }
        if (sprintAt >= 0 && now >= sprintAt) {
            sprintAt = -1;
            if (alarm && !sprinting && g.startEvent(EV_SPRINT, "SPOTTED - SPRINT!", 10f, 0.72f, StarshipGame.EV_AVG, 0,
                    StarshipLines.EV_A, StarshipLines.EV_B, StarshipLines.FAIL)) {
                sprinting = true;
                spawnChasers(now);
            }
        }
        stepTurret(now);
        if (!alarm && noise < 30f && play && now - ghostAt > 8 && now - g.lastStrokeAt < 5) {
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
        if (!guardsCalled && prog >= HACK_FROM && play) {
            guardsCalled = true;
            g.pop("VAULT GUARDS!", w * 0.55f, popY(h * 0.30f), 0xFFFF8A3D, 38f);
            nextSentryAt = Math.min(nextSentryAt, now + 1.2);
        }
        if (!keyTaken && prog >= KEY_AT && play) {
            // The story beat at 0.82 announces it; this is the payoff on screen.
            keyTaken = true;
            g.addScore(150, shipX, shipY - 140 * u);
            g.fly("KEY ACQUIRED", w * 0.5f, h * 0.30f, 0xFF7CF29A);
            g.shake.kick(4 * u);
        }
        stepSentries(dt, now, play);
        stepChasers(dt, now);
        stepDarts(dt, now);
        stepBolts(dt, now);
    }

    private void placeShip(double now) {
        float bob = (float) Math.sin(now * 0.9) * 8 * u;
        boolean shadow = piece == 2 && now - pieceAt < 8;
        float dip = shadow ? 90 * u * smooth((float) ((now - pieceAt) / 1.5)) * smooth((float) ((8 - (now - pieceAt)) / 1.5)) : 0;
        lunge = 80 * u * boost;
        shipX = w * 0.34f + 260 * u * dash + 44 * u * push + 170 * u * sprintK + 80 * u * surge + lunge + exitK * w;
        shipY = h * 0.55f + bob + dip;
    }

    private float popY(float y) {
        return Math.max(y, g.bandHeight() + 190f * u);
    }

    /* ================================================================ sentries ===== */

    private void stepSentries(float dt, double now, boolean play) {
        float speedPx = g.boatSpeed() * ppm;
        boolean calm = play && !alarm && !g.decisionActive() && g.eventId() != EV_SWEEP
                && !(piece != 0 && now - pieceAt < 9) && exitK == 0 && prog < 0.965f;
        if (calm && now >= nextSentryAt) {
            spawnPatrol(now);
        } else if (!calm && nextSentryAt < now + 1.5) {
            nextSentryAt = now + 1.5;
        }
        float hullHalf = shipW * 0.44f;
        int over = -1;
        for (int i = 0; i < SN; i++) {
            if (sOn[i] == 0) {
                continue;
            }
            sAge[i] += dt;
            sOver[i] = false;
            if (sOn[i] == 1) {
                sX[i] -= (speedPx * 0.8f + 70f * u) * dt;
                sY[i] += (float) Math.sin(now * 1.3 + sPh[i]) * 16f * u * dt;
                sLook[i] = Math.max(0f, sLook[i] - dt * 0.5f);
                sFlick[i] = Math.max(0f, sFlick[i] - dt);
                float lx = sX[i];
                float ly = sY[i] + sentryBmp.getHeight() * LENS_DY;
                float sweep = 90f + 40f * (float) Math.sin(now * (0.85 + 0.12 * i) + sPh[i]);
                float toShip = (float) Math.toDegrees(Math.atan2(shipY - ly, shipX - lx));
                float a = lerp(sweep, toShip, smooth(sLook[i]));
                sAng[i] = a;
                double r = Math.toRadians(a);
                float sin = (float) Math.sin(r);
                if (sin > 0.2f && sFlick[i] <= 0 && sX[i] < w) {
                    float dist = (shipY - ly) / sin;
                    if (dist > 0 && dist < coneLen) {
                        float gx = lx + (float) Math.cos(r) * dist;
                        if (Math.abs(gx - (shipX - lunge)) < hullHalf + dist * 0.12f) {
                            sOver[i] = true;
                            sSeen[i] += dt;
                            if (over < 0 || sSeen[i] > sSeen[over]) {
                                over = i;
                            }
                        }
                    }
                }
                if (!sPassed[i] && sX[i] < shipX - lunge - shipW * 0.5f - 60f * u) {
                    sPassed[i] = true;
                    if (sSeen[i] > 0.6f && !alarm && play) {
                        // Its light sat on us and saw a garbage scow.
                        g.addScore(40, -1, 0);
                        g.pop("UNSEEN!", sX[i] + 80f * u, popY(sY[i] - 80f * u), 0xFF8FF0B8, 34f);
                        g.sayAction(StarshipLines.BIG_HIT, 24);
                    }
                }
                if (sX[i] < -220f * u) {
                    sOn[i] = 0;
                }
            } else if (sOn[i] == 2) {
                // Jammed: it sags, spins, spits sparks and drops out of the picture.
                sVy[i] += 260f * u * dt;
                sY[i] += sVy[i] * dt;
                sX[i] -= (speedPx * 0.8f + 30f * u) * dt;
                sRot[i] += (120f + 60f * (i & 1)) * dt;
                if (rnd.nextFloat() < dt * 9f) {
                    g.sparks(sX[i], sY[i], 2, 240f * u, 0xFF9CFFB8);
                }
                if (sY[i] > h + 120f * u || sAge[i] > 3.2f) {
                    sOn[i] = 0;
                }
            } else {
                // Called it in, and away to fetch help.
                sX[i] -= 640f * u * dt;
                sY[i] -= 200f * u * dt;
                if (sX[i] < -220f * u || sY[i] < -220f * u) {
                    sOn[i] = 0;
                }
            }
        }
        if (over >= 0 && play && !alarm) {
            // Quiet strokes pass under the light; a spiky one lets it see through the disguise.
            float floorNoise = lerp(30f, 22f, prog);
            float rate = Math.max(0f, noise - floorNoise) / 30f * (1f + 0.25f * Math.min(2, g.ng()));
            detect = Math.min(1f, detect + rate * dt);
            if (detect >= 1f) {
                spotted(over, 0);
            }
        } else {
            detect = Math.max(0f, detect - dt * 0.35f);
        }
    }

    private void spawnPatrol(double now) {
        boolean hack = prog >= HACK_FROM && prog < KEY_AT;
        int max = prog < 0.22f ? 1 : prog < 0.6f ? 2 : 3;
        if (g.ng() > 0) {
            max = Math.min(3, max + 1);
        }
        if (hack) {
            max = Math.max(max, 2);
        }
        int alive = 0;
        for (int i = 0; i < SN; i++) {
            if (sOn[i] == 1) {
                alive++;
            }
        }
        int n = Math.min(4 - alive, 1 + rnd.nextInt(max));
        float x = w + 90f * u;
        for (int j = 0; j < n; j++) {
            int i = -1;
            for (int k = 0; k < SN; k++) {
                if (sOn[k] == 0) {
                    i = k;
                    break;
                }
            }
            if (i < 0) {
                break;
            }
            sOn[i] = 1;
            sX[i] = x;
            sY[i] = g.bandHeight() + (190f + rnd.nextFloat() * 60f) * u;
            sVy[i] = 0;
            sPh[i] = rnd.nextFloat() * 6.28f;
            sHp[i] = g.ng() > 0 ? 1.05f : 0.8f;
            sAge[i] = 0;
            sSeen[i] = 0;
            sLook[i] = 0;
            sRot[i] = 0;
            sFlick[i] = 0;
            sPassed[i] = false;
            sAng[i] = 90f;
            x += (300f + rnd.nextFloat() * 140f) * u;
        }
        float gap = lerp(8.5f, 5.5f, prog) + rnd.nextFloat() * 2.5f;
        if (hack) {
            gap = Math.min(gap, 5.5f);
        }
        nextSentryAt = now + gap + Math.max(0, n - 1) * 1.6f;
    }

    /** The sentry the next dart should go for: whoever is lighting us, else whoever reaches us first. */
    private int pickSentry(int skip) {
        int best = -1;
        float bestScore = -1e9f;
        for (int i = 0; i < SN; i++) {
            if (sOn[i] != 1 || i == skip || sX[i] > w - 20f * u || sX[i] < 20f * u) {
                continue;
            }
            float pending = 0;
            for (int d = 0; d < DN; d++) {
                if (dOn[d] && dT[d] == i) {
                    pending += dK[d];
                }
            }
            if (pending >= sHp[i]) {
                continue;
            }
            float score = sOver[i] ? 10000f + sSeen[i] * 100f : -Math.abs(sX[i] - shipX);
            if (sFlick[i] > 0) {
                score -= 500f;
            }
            if (score > bestScore) {
                bestScore = score;
                best = i;
            }
        }
        return best;
    }

    private void hitSentry(int t, float k) {
        double now = g.now();
        float x = sX[t];
        float y = sY[t];
        sHp[t] -= k;
        g.ring(x, y + sentryBmp.getHeight() * 0.2f, (50f + 30f * k) * u, 0.3f, 1f, 0xFF7CF29A);
        g.sparks(x, y, 8 + (int) (6 * k), 380f * u, 0xFF9CFFB8);
        if (sHp[t] > 0) {
            // A weak stroke only blinds it for a moment.
            sFlick[t] = 1.0f;
            g.pop("FLICKER", x, popY(y - 80f * u), 0xFFBFF8D0, 24f);
            return;
        }
        boolean wasLighting = sOver[t];
        sOn[t] = 2;
        sAge[t] = 0;
        sVy[t] = -70f * u;
        jams++;
        combo = now - lastJamAt < 4.5 ? combo + 1 : 1;
        lastJamAt = now;
        g.flash(x, y, (90f + 40f * k) * u, 0.25f, 0xFFB8FFD0);
        g.hitStop = Math.max(g.hitStop, 0.04f);
        g.shake.kick(3f * u);
        g.addScore(wasLighting ? 35 : 25, -1, 0);
        g.pop(JAM_WORDS[rnd.nextInt(JAM_WORDS.length)], x, popY(y - 80f * u), 0xFF7CF29A, wasLighting ? 36f : 32f);
        if (combo >= 2) {
            g.pop(CHAIN[Math.min(combo, CHAIN.length - 1)], x, popY(y - 80f * u) + 46f * u, 0xFFFFD27A, 28f);
            g.addScore(Math.min(50, 10 * combo), -1, 0);
        }
        if (wasLighting) {
            detect = Math.max(0f, detect - 0.35f);
        }
        if (rnd.nextInt(4) == 0) {
            g.sayAction(StarshipLines.HIT, 20);
        }
    }

    /* ================================================================ spotted, sprint ===== */

    private void spotted(int by, double delay) {
        double now = g.now();
        if (!alarm) {
            float x = by >= 0 ? sX[by] : shipX;
            float y = by >= 0 ? sY[by] - 90f * u : shipY - 200f * u;
            g.pop("SPOTTED!", x, popY(y), 0xFFFF5A40, 48f);
            g.shake.kick(9f * u);
            // Every patrol in sight calls it in and runs for help.
            for (int i = 0; i < SN; i++) {
                if (sOn[i] == 1) {
                    sOn[i] = 3;
                }
            }
        }
        alarm = true;
        detect = 0;
        quiet = 0;
        alarmUntil = Math.max(alarmUntil, now + 9 + delay);
        if (!sprinting && sprintAt < 0) {
            sprintAt = now + delay;
        }
    }

    private void endAlarm() {
        alarm = false;
        noise = Math.min(noise, 40f);
        detect = 0;
        for (int i = 0; i < CN; i++) {
            if (cOn[i] == 1) {
                cOn[i] = 2;
            }
        }
        if (g.inPlay()) {
            g.pop("ALL CLEAR", w * 0.5f, popY(h * 0.30f), 0xFF8FF0B8, 32f);
        }
    }

    private void spawnChasers(double now) {
        int n = prog > 0.4f || g.ng() > 0 ? 2 : 1;
        for (int i = 0; i < CN; i++) {
            if (i >= n) {
                cOn[i] = 0;
                continue;
            }
            cOn[i] = 1;
            cGap[i] = (700f + 200f * i) * u;
            cVel[i] = 0;
            cOff[i] = (i == 0 ? -175f : 150f) * u;
            cHp[i] = g.ng() > 0 ? 2.6f : 2.2f;
            cFireAt[i] = now + 1.4 + i * 0.6;
            cHitAt[i] = -10;
        }
    }

    private void stepChasers(float dt, double now) {
        float live = sprinting ? g.eventLive() : 0.8f;
        float cw = chaserBmp.getWidth();
        for (int i = 0; i < CN; i++) {
            if (cOn[i] == 0) {
                continue;
            }
            cGap[i] += cVel[i] * dt;
            cVel[i] *= (float) Math.exp(-4.0 * dt);
            if (cOn[i] == 1) {
                // Always in view at the left edge: right on the stern while the sprint is short of the
                // line, held off and shooting wide once it is over.
                float ok = clamp01((live - 0.55f) / 0.45f);
                float target = live >= 1f ? 300f * u : lerp(50f * u, 230f * u, ok);
                target += i * 90f * u;
                cGap[i] += (target - cGap[i]) * Math.min(1f, dt * 0.8f);
                if (!sprinting && !alarm) {
                    cOn[i] = 2;
                }
                if (now >= cFireAt[i] && cX[i] > -cw * 0.3f && g.inPlay()) {
                    cFireAt[i] = now + 1.0 + rnd.nextFloat() * 0.6;
                    float chance = live >= 1f ? 0.12f : lerp(0.75f, 0.3f, ok);
                    fireRed(i, rnd.nextFloat() < chance);
                }
            } else {
                cGap[i] += 900f * u * dt;
                if (cGap[i] > 2600f * u) {
                    cOn[i] = 0;
                }
            }
            cX[i] = shipX - shipW * 0.5f - cGap[i] - cw * 0.5f;
            cY[i] = shipY + cOff[i] + (float) Math.sin(now * 2.1 + i * 1.7) * 18f * u;
        }
    }

    private int pickChaser(int skip) {
        int best = -1;
        for (int i = 0; i < CN; i++) {
            if (cOn[i] != 1 || i == skip || cX[i] < 30f * u) {
                continue;
            }
            if (best < 0 || cGap[i] < cGap[best]) {
                best = i;
            }
        }
        return best;
    }

    private void hitChaser(int c, float k) {
        double now = g.now();
        float x = cX[c];
        float y = cY[c];
        cHp[c] -= k;
        cVel[c] += 900f * u * k;
        cHitAt[c] = now;
        g.sparks(x, y, 10, 400f * u, 0xFF9CFFB8);
        g.ring(x, y, (60f + 30f * k) * u, 0.3f, 1f, 0xFF7CF29A);
        if (cHp[c] <= 0) {
            cOn[c] = 0;
            g.boom(x, y, 70f * u, 0xFF5A3A30);
            g.hitStop = Math.max(g.hitStop, 0.08f);
            g.addScore(40, -1, 0);
            g.pop("CHASER DOWN!", Math.max(x, 200f * u), popY(y - 90f * u), 0xFFFFD27A, 36f);
            g.sayAction(StarshipLines.HIT, 16);
        } else {
            g.pop("ZAPPED!", Math.max(x, 140f * u), popY(y - 80f * u), 0xFF7CF29A, 28f);
        }
    }

    private void fireRed(int i, boolean hit) {
        int b = ebNext;
        ebNext = (ebNext + 1) % EB;
        float cw = chaserBmp.getWidth();
        ebOn[b] = true;
        ebHit[b] = hit;
        ebAge[b] = 0;
        ebX0[b] = cX[i] + cw * 0.46f;
        ebY0[b] = cY[i] + cw * 0.18f;
        if (hit) {
            ebX1[b] = shipX - shipW * 0.3f + rnd.nextFloat() * shipW * 0.45f;
            ebY1[b] = shipY + (rnd.nextFloat() - 0.5f) * shipH * 0.5f;
        } else {
            ebX1[b] = shipX + shipW * (0.2f + rnd.nextFloat() * 0.5f);
            ebY1[b] = shipY + (rnd.nextBoolean() ? -1f : 1f) * shipH * (0.75f + rnd.nextFloat() * 0.3f);
        }
    }

    private void stepBolts(float dt, double now) {
        for (int b = 0; b < EB; b++) {
            if (!ebOn[b]) {
                continue;
            }
            ebAge[b] += dt;
            if (ebAge[b] < EB_TIME) {
                continue;
            }
            ebOn[b] = false;
            if (ebHit[b]) {
                g.damage(0.5f);
                hitAt = now;
                g.sparks(ebX1[b], ebY1[b], 10, 320f * u, 0xFFFF7A50);
                g.shake.kick(6f * u);
                if (now - hitPopAt > 1.2) {
                    hitPopAt = now;
                    g.pop("HIT!", ebX1[b], popY(ebY1[b] - 60f * u), 0xFFF0655D, 30f);
                }
            } else if (now - hitPopAt > 1.6 && rnd.nextBoolean()) {
                hitPopAt = now;
                g.pop("NEAR MISS!", ebX1[b], popY(ebY1[b] - 30f * u), 0xFFE6EDF7, 26f);
            }
        }
    }

    private void stepTurret(double now) {
        if (!alarm) {
            return;
        }
        double every = sprinting ? 1.3 : 1.0;
        if (now - shotAt < every) {
            return;
        }
        shotAt = now;
        shotHit = !sprinting || g.eventLive() < 0.9f;
        shotY = (rnd.nextFloat() - 0.5f) * 120 * u;
        if (shotHit) {
            g.shake.kick(4 * u);
            g.damage(sprinting ? 0.4f : 0.3f);
            hitAt = now;
        }
    }

    /* ================================================================ darts ===== */

    private void fireDart(int t, float k) {
        int i = -1;
        for (int j = 0; j < DN; j++) {
            if (!dOn[j]) {
                i = j;
                break;
            }
        }
        if (i < 0) {
            i = dNext;
            dNext = (dNext + 1) % DN;
        }
        float ax = shipX + shipW * 0.12f;
        float ay = shipY - shipH * 0.34f;
        float tx;
        float ty;
        if (t < 0) {
            tx = ax + 900f * u;
            ty = ay - 140f * u;
        } else if (t < 10) {
            tx = sX[t];
            ty = sY[t];
        } else {
            tx = cX[t - 10];
            ty = cY[t - 10];
        }
        float dx = tx - ax;
        float dy = ty - ay;
        float len = (float) Math.max(1, Math.sqrt(dx * dx + dy * dy));
        float v = 2600f * u;
        dOn[i] = true;
        dT[i] = t;
        dK[i] = k;
        dAge[i] = 0;
        dX[i] = ax;
        dY[i] = ay;
        dVx[i] = dx / len * v;
        dVy[i] = dy / len * v;
        emitAt = g.now();
        g.flash(ax, ay, (40f + 22f * k) * u, 0.16f, 0xFF7CF29A);
    }

    private void stepDarts(float dt, double now) {
        float v = 2600f * u;
        for (int i = 0; i < DN; i++) {
            if (!dOn[i]) {
                continue;
            }
            dAge[i] += dt;
            int t = dT[i];
            boolean alive = t >= 0 && (t < 10 ? sOn[t] == 1 : cOn[t - 10] == 1);
            if (!alive) {
                dT[i] = -1;
                dX[i] += dVx[i] * dt;
                dY[i] += dVy[i] * dt;
                if (dAge[i] > 0.42f || dX[i] > w + 40f * u || dY[i] < 0) {
                    dOn[i] = false;
                    g.sparks(dX[i], dY[i], 5, 200f * u, 0xFF9CFFB8);
                }
                continue;
            }
            float tx = t < 10 ? sX[t] : cX[t - 10];
            float ty = t < 10 ? sY[t] : cY[t - 10];
            float dx = tx - dX[i];
            float dy = ty - dY[i];
            float dist = (float) Math.sqrt(dx * dx + dy * dy);
            float stepLen = v * dt;
            if (dist <= stepLen + 14f * u) {
                dOn[i] = false;
                if (t < 10) {
                    hitSentry(t, dK[i]);
                } else {
                    hitChaser(t - 10, dK[i]);
                }
                continue;
            }
            dVx[i] = dx / dist * v;
            dVy[i] = dy / dist * v;
            dX[i] += dVx[i] * dt;
            dY[i] += dVy[i] * dt;
        }
    }

    /* ================================================================ the stroke ===== */

    @Override
    void onFire(float k) {
        if (!g.inPlay() || exitK > 0) {
            return;
        }
        double now = g.now();
        float kk = Math.min(2f, k);
        if (sprinting) {
            // A dash: the whole ship lunges and the stern gun snaps at the nearest chaser.
            surge = Math.min(1.5f, surge + 0.5f + 0.4f * kk);
            g.shake.kick((3f + 4f * kk) * u);
            g.sparks(shipX - shipW * 0.5f, shipY, 6 + (int) (4 * kk), 520f * u, 0xFFFFB060);
            int c = pickChaser(-1);
            if (c >= 0) {
                fireDart(10 + c, kk);
                if (kk >= 1.3f) {
                    int c2 = pickChaser(c);
                    fireDart(10 + (c2 >= 0 ? c2 : c), kk * 0.7f);
                }
            }
            return;
        }
        int t = pickSentry(-1);
        if (t >= 0) {
            fireDart(t, kk);
            if (kk >= 1.3f) {
                int t2 = pickSentry(t);
                if (t2 >= 0) {
                    fireDart(t2, kk * 0.75f);
                }
            }
        } else {
            // Nothing to jam: the stroke goes to the engines - a quiet blue push, no louder than the
            // stroke itself - and the next sentry is closer.
            afterburn(kk, shipX - shipW * 0.5f, shipY, shipX, popY(shipY - shipH * 0.95f));
            if (!alarm && !g.eventActive() && !g.decisionActive()) {
                nextSentryAt = Math.min(nextSentryAt, now + 2.2);
            }
        }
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
        if (!g.inPlay() || alarm) {
            return;
        }
        if (add < 12f) {
            quiet++;
            if (quiet % 5 == 0) {
                g.addScore(Math.min(50, quiet * 2), -1, 0);
                String word = quiet / 5 < QUIET_N.length ? QUIET_N[quiet / 5] : "SILENT RUNNING";
                g.pop(word, shipX - shipW * 0.1f, popY(shipY - shipH * 0.9f), 0xFF7CF29A, 30f);
            }
        } else {
            quiet = 0;
            if (add > 25f) {
                // Every patrol in sight turns its light toward the sound.
                g.pop("LOUD!", shipX + shipW * 0.25f, popY(shipY - shipH * 0.85f), 0xFFFFA040, 34f);
                for (int i = 0; i < SN; i++) {
                    if (sOn[i] == 1 && sX[i] < w) {
                        sLook[i] = 1f;
                    }
                }
                if (now - noisySaidAt > 25 && !g.eventActive()) {
                    noisySaidAt = now;
                    g.say(StarshipLines.EV_C, StarshipGame.PR_REACT);
                }
            }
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
        double now = g.now();
        if (id == EV_SPRINT) {
            sprinting = false;
            if (ok) {
                g.addScore(100, shipX, shipY - 160f * u);
                g.pop("LOST THEM!", w * 0.5f, popY(h * 0.28f), 0xFF7CF29A, 46f);
                alarm = false;
                noise = Math.min(noise, 25f);
                detect = 0;
                for (int i = 0; i < CN; i++) {
                    if (cOn[i] == 1) {
                        cOn[i] = 2;
                    }
                }
            } else {
                // They catch us: a parting volley, then the stacks swallow us.
                g.boom(shipX - shipW * 0.3f, shipY, 60f * u, 0xFF4A5560);
                g.damage(2.5f);
                hitAt = now;
                g.hitStop = Math.max(g.hitStop, 0.08f);
                alarmUntil = now + 2.5;
            }
            return;
        }
        if (ok) {
            g.addScore(100, shipX, shipY - 150 * u);
        } else {
            g.addScore(10, shipX, shipY - 150 * u);
            // The alarm now; the sprint once the result card has gone.
            spotted(-1, 2.0);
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
        float sway = (float) Math.sin(now * 0.45) * 6f * u;
        // The dock stays its own dark blue whatever happens; an alarm is red light at the edges and
        // red beams, never a tint over everything (that turned the whole scene to mush).
        c.drawBitmap(back, 0, 0, bp);
        c.save();
        c.translate(sdx * 0.5f, sdy * 0.5f - sway * 0.5f);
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
        float streakK = Math.max(Math.max(sprintK, dash), Math.min(1f, boost));
        if (streakK > 0.05f) {
            drawStreaks(c, now, streakK);
        }
        drawCones(c, now);
        drawRings(c, now);
        drawChasers(c, now);
        drawShip(c, now);
        drawBolts(c);
        drawSentries(c, now);
        drawDarts(c);
        if (alarm) {
            drawAlarm(c, now);
        }
        c.restore();
        c.save();
        c.translate(sdx * 1.3f, sdy * 1.3f + sway * 1.4f);
        drawPillars(c);
        c.restore();
        if (alarm) {
            float pulse = 0.5f + 0.5f * (float) Math.sin(now * 7.0);
            Fx.vignette(c, w, h, 0.45f + 0.45f * pulse, 0xA01008);
        }
    }

    private void drawBeacons(Canvas c, double now) {
        // Ambient sweepers on the ceiling, dim so the sentries' lights read as the ones that matter.
        float spacing = 1300f * u;
        float off = (float) ((worldPx * 0.45f) % spacing);
        int beamCol = alarm ? 0x30FF2A18 : 0x16FF4A30;
        int edge = alarm ? 0xA0FF4030 : 0x50FF6A4A;
        for (int i = 0; i < 3; i++) {
            float x = i * spacing - off + 500 * u;
            if (x < -300 * u || x > w + 300 * u) {
                continue;
            }
            float y = h * 0.20f;
            float a = 90f + (float) Math.sin(now * 0.7 + i * 2.1) * 34f;
            drawCone(c, x, y, a, h * 0.62f, beamCol, edge, true);
        }
        // The sweep that is hunting for you.
        if (g.eventId() == EV_SWEEP) {
            float bx = w * 0.64f;
            float by = h * 0.20f;
            float toShip = (float) Math.toDegrees(Math.atan2(shipY - by, shipX - bx));
            float f = g.eventFrac();
            float a = lerp(toShip + 70f, toShip, smooth(f));
            boolean noisy = noise >= SWEEP_LIMIT;
            drawCone(c, bx, by, a, h * 0.80f, noisy ? 0x48FF5A20 : 0x30FF3A28, noisy ? 0xF0FF8A30 : 0xD0FF5040, true);
            Fx.glow(c, bx, by, 40 * u, noisy ? 0xE0FF8A30 : 0xD0FF5040);
        }
    }

    private void drawCone(Canvas c, float x, float y, float deg, float len, int fill, int edge, boolean housing) {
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
        if (housing) {
            p.setColor(0xFF20303A);
            c.drawCircle(x, y, 16 * u, p);
        }
    }

    private void drawCones(Canvas c, double now) {
        float lensDy = sentryBmp.getHeight() * LENS_DY;
        boolean blink = ((int) (now * 14)) % 2 == 0;
        for (int i = 0; i < SN; i++) {
            if (sOn[i] != 1) {
                continue;
            }
            boolean blind = sFlick[i] > 0;
            if (blind && blink) {
                continue;
            }
            int fill;
            int edge;
            if (blind) {
                fill = 0x1880FFB0;
                edge = 0x6080FFB0;
            } else if (sOver[i]) {
                fill = detect > 0.05f ? 0x50FF8A30 : 0x34FFC040;
                edge = detect > 0.05f ? 0xF0FF9A40 : 0xD0FFD060;
            } else if (sLook[i] > 0.3f) {
                fill = 0x40FF4A30;
                edge = 0xE0FF5A40;
            } else {
                fill = 0x28FF4A30;
                edge = 0x98FF6A4A;
            }
            drawCone(c, sX[i], sY[i] + lensDy, sAng[i], coneLen, fill, edge, false);
        }
    }

    private void drawSentries(Canvas c, double now) {
        float sw = sentryBmp.getWidth();
        float sh = sentryBmp.getHeight();
        float lensDy = sh * LENS_DY;
        boolean blink = ((int) (now * 12)) % 2 == 0;
        p.setStyle(Paint.Style.FILL);
        for (int i = 0; i < SN; i++) {
            if (sOn[i] == 0) {
                continue;
            }
            float x = sX[i];
            float y = sY[i];
            if (x < -sw || x > w + sw) {
                continue;
            }
            c.save();
            if (sOn[i] == 2) {
                c.rotate(sRot[i], x, y);
                bp.setAlpha((int) (255 * clamp01(1.3f - sAge[i] / 3.2f)));
            } else {
                // It leans into its look.
                c.rotate((sAng[i] - 90f) * 0.18f, x, y);
            }
            c.drawBitmap(sentryBmp, x - sw * 0.5f, y - sh * 0.5f, bp);
            bp.setAlpha(255);
            int eye;
            if (sOn[i] == 1) {
                eye = sFlick[i] > 0 ? (blink ? 0xFFBFFFD0 : 0xFF203028) : sOver[i] ? 0xFFFFB040 : 0xFFFF3A20;
            } else if (sOn[i] == 2) {
                eye = blink ? 0xFF7CF29A : 0xFF14201A;
            } else {
                eye = 0xFFFF3A20;
            }
            p.setColor(eye);
            c.drawCircle(x, y + lensDy, 11f * u, p);
            c.restore();
            if (sOn[i] != 2 && sFlick[i] <= 0) {
                Fx.glow(c, x, y + lensDy, (sOver[i] ? 52f : 38f) * u, (0xC0 << 24) | (eye & 0xFFFFFF));
            }
        }
        // The detection ring beside whichever light is on us.
        if (!alarm && detect > 0.02f) {
            for (int i = 0; i < SN; i++) {
                if (sOn[i] != 1 || !sOver[i]) {
                    continue;
                }
                float mx = sX[i] + sw * 0.66f;
                float my = sY[i] - sh * 0.2f;
                float r = 28f * u;
                p.setColor(0xF50B1018);
                c.drawCircle(mx, my, r, p);
                int col = detect > 0.6f ? 0xFFFF5A40 : 0xFFFFB040;
                sp.setColor(col);
                sp.setStrokeWidth(7f * u);
                rf.set(mx - r, my - r, mx + r, my + r);
                c.drawArc(rf, -90, 360f * detect, false, sp);
                g.bold(c, "?", mx, my + 10f * u, 24f, col, Paint.Align.CENTER);
            }
        }
    }

    private void drawDarts(Canvas c) {
        for (int i = 0; i < DN; i++) {
            if (!dOn[i]) {
                continue;
            }
            float k = Math.min(2f, dK[i]);
            float tx = dX[i] - dVx[i] * 0.05f;
            float ty = dY[i] - dVy[i] * 0.05f;
            sp.setColor(0x907CF29A);
            sp.setStrokeWidth((10f + 5f * k) * u);
            c.drawLine(tx, ty, dX[i], dY[i], sp);
            sp.setColor(0xFFE8FFF0);
            sp.setStrokeWidth((3f + 1.5f * k) * u);
            c.drawLine(tx, ty, dX[i], dY[i], sp);
            Fx.glow(c, dX[i], dY[i], (28f + 12f * k) * u, 0xC07CF29A);
        }
    }

    private void drawBolts(Canvas c) {
        for (int b = 0; b < EB; b++) {
            if (!ebOn[b]) {
                continue;
            }
            float f = ebAge[b] / EB_TIME;
            float f0 = Math.max(0f, f - 0.3f);
            float hx = lerp(ebX0[b], ebX1[b], f);
            float hy = lerp(ebY0[b], ebY1[b], f);
            float tx = lerp(ebX0[b], ebX1[b], f0);
            float ty = lerp(ebY0[b], ebY1[b], f0);
            sp.setColor(0xB0FF4030);
            sp.setStrokeWidth(10f * u);
            c.drawLine(tx, ty, hx, hy, sp);
            sp.setColor(0xFFFFE0C0);
            sp.setStrokeWidth(3f * u);
            c.drawLine(tx, ty, hx, hy, sp);
        }
    }

    private void drawChasers(Canvas c, double now) {
        float cw = chaserBmp.getWidth();
        float ch = chaserBmp.getHeight();
        for (int i = 0; i < CN; i++) {
            if (cOn[i] == 0) {
                continue;
            }
            float x = cX[i];
            float y = cY[i];
            if (x < -cw || x > w + cw) {
                continue;
            }
            flame(c, x - cw * 0.44f, y + ch * 0.06f, (70f + 50f * sprintK) * u, 13f * u, 0xC0FF6A30, 0xE0FFD070);
            c.save();
            c.rotate((float) Math.sin(now * 2.6 + i) * 4f, x, y);
            bp.setColorFilter(now - cHitAt[i] < 0.12 ? hitTint : null);
            c.drawBitmap(chaserBmp, x - cw * 0.5f, y - ch * 0.5f, bp);
            bp.setColorFilter(null);
            float ex = x - cw * 0.5f + cw * (184f / 220f);
            float ey = y - ch * 0.5f + cw * (70f / 220f);
            boolean tell = cOn[i] == 1 && cFireAt[i] - now < 0.4;
            p.setStyle(Paint.Style.FILL);
            p.setColor(tell ? 0xFFFFE0A0 : 0xFFFF3A20);
            c.drawCircle(ex, ey, 9f * u, p);
            c.restore();
            Fx.glow(c, ex, ey, (tell ? 54f : 30f) * u, tell ? 0xF0FFB060 : 0xC0FF3A20);
            if (cOn[i] == 1) {
                // Hit points: a short bar over the hull.
                float full = g.ng() > 0 ? 2.6f : 2.2f;
                float bw = 90f * u;
                float bx = x - bw * 0.5f;
                float by = y - ch * 0.62f;
                p.setColor(0xC0101418);
                c.drawRect(bx - 2f * u, by - 2f * u, bx + bw + 2f * u, by + 10f * u, p);
                p.setColor(0xFFFF6A40);
                c.drawRect(bx, by, bx + bw * clamp01(cHp[i] / full), by + 8f * u, p);
            }
        }
    }

    private void drawStreaks(Canvas c, double now, float s) {
        int n = 0;
        for (int i = 0; i < STREAKS; i++) {
            float y = h * (0.18f + 0.68f * hash(i * 13 + 3));
            float len = (140f + 260f * hash(i * 7 + 1)) * u * s;
            float span = w + len;
            float x = span - (float) ((now * (1500 + 600 * hash(i * 5 + 2)) * u) % span) - len;
            streak[n++] = x;
            streak[n++] = y;
            streak[n++] = x + len;
            streak[n++] = y;
        }
        sp.setColor(((int) (110 * s) << 24) | 0xFFE6C8);
        sp.setStrokeWidth(2.5f * u);
        c.drawLines(streak, 0, n, sp);
    }

    private void drawShip(Canvas c, double now) {
        boolean shadow = piece == 2 && now - pieceAt < 8;
        float sh = shipH;
        float left = shipX - shipW / 2f;
        float top = shipY - sh / 2f;
        // Whisper drive: soft blue on the drive, never a roar - unless dashing or sprinting.
        float hot = Math.max(dash, sprintK);
        float thrust = (16f + 90f * push + 260f * dash + (140f + 150f * surge) * sprintK + 220f * boost) * u;
        c.save();
        c.translate(left, top);
        c.rotate(-1.5f * push + 2f * dash + 1.5f * surge * sprintK - 1.5f * boost, shipW * 0.5f, sh * 0.5f);
        for (int i = 0; i < 3; i++) {
            flame(c, shipW * StarshipArt.SIDE_NOZZLE_X, sh * StarshipArt.SIDE_NOZZLE_Y[i], thrust, 14 * u,
                    hot > 0.2f ? 0xC0FF8A30 : 0x806FA8FF, hot > 0.2f ? 0xE0FFD060 : 0xB0BFDFFF);
        }
        bp.setColorFilter(now - hitAt < 0.12 ? hitTint : shadow ? shadowTint : null);
        c.drawBitmap(shipBmp, 0, 0, bp);
        bp.setColorFilter(null);
        // The reactor ring, dimmed to a whisper.
        p.setStyle(Paint.Style.FILL);
        p.setColor(0x806FF0FF);
        float rx = shipW * StarshipArt.SIDE_REACTOR_X;
        rf.set(rx - 6 * u, sh * 0.15f, rx + 6 * u, sh * 0.9f);
        c.drawRect(rf, p);
        // Wedge's jammer emitter on the spine, flaring as each dart leaves.
        float ef = (float) Math.max(0, 1 - (now - emitAt) / 0.3);
        p.setColor(0xFF1C2A24);
        rf.set(shipW * 0.62f - 16 * u, sh * 0.16f - 10 * u, shipW * 0.62f + 16 * u, sh * 0.16f + 8 * u);
        c.drawRoundRect(rf, 6 * u, 6 * u, p);
        p.setColor(ef > 0 ? 0xFFE8FFF0 : 0xFF7CF29A);
        c.drawCircle(shipW * 0.62f, sh * 0.16f - 4 * u, (6f + 5f * ef) * u, p);
        // The disguise: a garbage scow, flickering whenever a sensor looks at you.
        boolean looked = (g.eventId() == EV_SWEEP && g.eventFrac() > 0.75f) || anyOver();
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
        if (looked && !alarm) {
            g.bold(c, "GARBAGE SCOW", shipW * 0.5f, sh * 0.12f, 16f, 0xFF4AE08A, Paint.Align.CENTER);
        }
        c.restore();
        if (now - hitAt < 0.2) {
            sp.setColor(0xC06FF0FF);
            sp.setStrokeWidth(4 * u);
            rf.set(shipX - shipW * 0.55f, shipY - shipW * 0.25f, shipX + shipW * 0.55f, shipY + shipW * 0.25f);
            c.drawOval(rf, sp);
        }
        if (ef > 0) {
            Fx.glow(c, shipX + shipW * 0.12f, shipY - shipH * 0.34f, (40f + 40f * ef) * u, ((int) (200 * ef) << 24) | 0x7CF29A);
        }
    }

    private boolean anyOver() {
        for (int i = 0; i < SN; i++) {
            if (sOn[i] == 1 && sOver[i]) {
                return true;
            }
        }
        return false;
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
        float open = keyTaken ? smooth((prog - KEY_AT) / 0.02f) : 0f;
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
        if (prog > HACK_FROM && !keyTaken) {
            float hack = clamp01((prog - HACK_FROM) / (KEY_AT - HACK_FROM));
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
            float ex = shotHit ? shipX : shipX - shipW * 0.75f;
            float ey = shotHit ? shipY + shotY : shipY + shipH * 0.75f;
            sp.setColor(0xFFFF6040);
            sp.setStrokeWidth(5 * u);
            float fx = w * 0.95f;
            float fy = h * 0.12f;
            c.drawLine(lerp(fx, ex, Math.max(0, k - 0.4f)), lerp(fy, ey, Math.max(0, k - 0.4f)),
                    lerp(fx, ex, k), lerp(fy, ey, k), sp);
            if (k > 0.8f) {
                Fx.glow(c, ex, ey, 50 * u, 0xE0FF8040);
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
            int bays = Math.min(TRUSS_BAYS, (int) (h / bay) + 2);
            for (int b = 0; b < bays; b++) {
                float y0 = b * bay - bay;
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
            float top = -40f * u;
            float bot = h + 40f * u;
            p.setColor(0xFF243442);
            c.drawRect(x, top, x + rail, bot, p);
            c.drawRect(x + pw - rail, top, x + pw, bot, p);
            p.setColor(0xFF6A8AA0);
            c.drawRect(x, top, x + 2 * u, bot, p);
            c.drawRect(x + pw - rail, top, x + pw - rail + 2 * u, bot, p);
            // A marker lamp half way up.
            p.setColor(0xFF7CF29A);
            c.drawCircle(x + pw * 0.5f, h * 0.36f, 6 * u, p);
        }
    }

    private static final int TRUSS_BAYS = 16;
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
        float bt = t + 40 * u;
        float bb = bt + 24 * u;
        // Ten segments: green, amber past the sweep line, red at the top.
        float seg = (br - bl) / 10f;
        p.setStyle(Paint.Style.FILL);
        for (int i = 0; i < 10; i++) {
            float v = (i + 1) * 10f;
            boolean on = noise >= v - 9.9f;
            int col = v <= 50 ? 0xFF3FD27A : v <= 80 ? 0xFFF0B132 : 0xFFF0655D;
            p.setColor(on ? col : 0xFF18202A);
            rf.set(bl + i * seg + 2 * u, bt, bl + (i + 1) * seg - 2 * u, bb);
            c.drawRoundRect(rf, 4 * u, 4 * u, p);
        }
        float mx = bl + (br - bl) * SWEEP_LIMIT / 100f;
        p.setColor(0xFFFFFFFF);
        c.drawRect(mx - 2 * u, bt - 6 * u, mx + 2 * u, bb + 6 * u, p);
        // Detection: a red strip that fills while a light is on a noisy hull.
        if (detect > 0.01f && !alarm) {
            p.setColor(0xFF2A1416);
            c.drawRect(bl, bb + 6 * u, br, bb + 12 * u, p);
            p.setColor(detect > 0.6f ? 0xFFFF5A40 : 0xFFFFB040);
            c.drawRect(bl, bb + 6 * u, bl + (br - bl) * detect, bb + 12 * u, p);
        }
        // Quiet streak on the left, sentries jammed on the right.
        float ty = t + ph - 14 * u;
        g.label(c, "QUIET", bl, ty, 12f, 0xFF8D9BB0, Paint.Align.LEFT);
        g.textPaint.setColor(quiet >= 5 ? 0xFF7CF29A : 0xFFE6EDF7);
        g.textPaint.setTextSize(g.dp(StarshipGame.textDp(20f)));
        g.textPaint.setTextAlign(Paint.Align.LEFT);
        int n = StarshipGame.putString(chars, 0, "x");
        n = StarshipGame.putInt(chars, n, quiet);
        c.drawText(chars, 0, n, bl + 62 * u, ty + 2 * u, g.textPaint);
        g.label(c, "JAMMED", br - 60 * u, ty, 12f, 0xFF8D9BB0, Paint.Align.RIGHT);
        n = StarshipGame.putInt(chars, 0, jams);
        g.textPaint.setColor(0xFFE6EDF7);
        g.textPaint.setTextAlign(Paint.Align.RIGHT);
        c.drawText(chars, 0, n, br, ty + 2 * u, g.textPaint);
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

    /** A dock sentry: a floating searchlight pod with fins and a lens underneath (lit at runtime). */
    private Bitmap buildSentry(int width) {
        int height = Math.round(width * 0.72f);
        Bitmap b = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        float k = width / 200f;
        c.scale(k, k);
        Paint f = new Paint(Paint.ANTI_ALIAS_FLAG);
        Paint s = new Paint(Paint.ANTI_ALIAS_FLAG);
        s.setStyle(Paint.Style.STROKE);
        s.setStrokeCap(Paint.Cap.ROUND);
        Path fin = new Path();
        fin.moveTo(36, 60);
        fin.lineTo(3, 36);
        fin.lineTo(10, 94);
        fin.lineTo(38, 88);
        fin.close();
        f.setColor(0xFF2E2220);
        c.drawPath(fin, f);
        fin.rewind();
        fin.moveTo(164, 60);
        fin.lineTo(197, 36);
        fin.lineTo(190, 94);
        fin.lineTo(162, 88);
        fin.close();
        c.drawPath(fin, f);
        // Antenna with a red tip.
        s.setStrokeWidth(4f);
        s.setColor(0xFF3A2C2A);
        c.drawLine(100, 26, 118, 7, s);
        f.setColor(0xFFFF5A40);
        c.drawCircle(118, 7, 5, f);
        // Body.
        f.setColor(0xFFFFFFFF);
        f.setShader(new LinearGradient(0, 24, 0, 124, 0xFF8E6E64, 0xFF1E1415, Shader.TileMode.CLAMP));
        c.drawOval(new RectF(24, 24, 176, 124), f);
        f.setShader(null);
        // Hood, highlight, the Varrak three-bar stencil.
        f.setColor(0xFF3A2826);
        c.drawRoundRect(new RectF(56, 20, 144, 44), 10, 10, f);
        s.setStrokeWidth(3f);
        s.setColor(0x50FFFFFF);
        c.drawArc(new RectF(34, 30, 166, 118), 205, 60, false, s);
        f.setColor(0xFFC04020);
        c.drawRect(46, 62, 70, 66, f);
        c.drawRect(46, 70, 70, 74, f);
        c.drawRect(46, 78, 70, 82, f);
        // Lens housing underneath.
        f.setColor(0xFF2A1E1C);
        c.drawCircle(100, 114, 26, f);
        f.setColor(0xFF0C0808);
        c.drawCircle(100, 116, 18, f);
        return b;
    }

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

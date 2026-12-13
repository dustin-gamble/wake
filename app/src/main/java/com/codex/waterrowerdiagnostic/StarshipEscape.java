package com.codex.waterrowerdiagnostic;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LightingColorFilter;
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
 * The action loop: drones fly in from behind and hose the skiff with tracers; <b>every drive fires the
 * stern gun</b> at the nearest one, half way through the pull, and the bolt's weight follows that
 * stroke's power against the rower's typical. A typical stroke blows a drone apart; a weak one only
 * knocks it back smoking; a big one fires a second bolt. Gunships come twice and take several strokes.
 * Artillery lands around you all the while, and the shell challenges still ask you to out-row the red
 * ring. Rowing hard also drops the whole pack back, so their tracers miss.
 */
final class StarshipEscape extends StarshipScene {

    private static final int EV_SHELL = 1;
    private static final float[] SHELL_AT = {0.08f, 0.17f, 0.30f, 0.39f, 0.56f, 0.63f, 0.77f, 0.88f};
    /** Gunships; the third comes only on NEW GAME+. */
    private static final float[] GUNSHIP_AT = {0.22f, 0.68f, 0.92f};
    private static final String[] KILL_WORDS = {"BOOM!", "SCRAPPED!", "KA-BLAM!", "DOWN!", "SPLASH ONE!",
            "TOAST!", "SCRAP METAL!"};
    private static final String[] CHAIN = {"", "", "DOUBLE!", "TRIPLE!", "CHAIN x4", "CHAIN x5", "CHAIN x6",
            "CHAIN x7", "CHAIN x8", "UNSTOPPABLE!"};

    /* Formation slots, behind the skiff's stern: offset left of the front point, and up/down. */
    private static final float[] SLOT_DX = {0f, 290f, 155f, 450f};
    private static final float[] SLOT_DY = {0f, -125f, 135f, 20f};
    /** Height of the pack's middle above the ground (lowered with the bigger drones, so the top slot
     *  clears the narration panel). */
    private static final float PACK_Y = 265f;

    private Bitmap sky;
    private Bitmap mid;
    private Bitmap ground;
    private Bitmap fore;
    private Bitmap skiffBmp;
    private Bitmap droneBmp;
    private Bitmap bigBmp;
    private Bitmap wreck;
    private LightingColorFilter gunTint;
    private LightingColorFilter hitTint;
    private LightingColorFilter burntTint;
    private LightingColorFilter skiffHitTint;

    private float horizonY;
    private float midTop;
    private float groundTop;
    private float ppm;
    private float skiffW;
    private float skiffH;
    private final float[] fireX = new float[5];
    private final float[] fireY = new float[5];
    private final float[] fireS = new float[5];
    private final char[] chars = new char[16];

    /* simulation */
    private double worldM;
    private float push;
    private float pitchKick;
    private float droneGap = 28f;
    private double closeSaidAt = -100;
    private double farSaidAt = -100;
    private boolean wasClose;
    private boolean wasFar;
    private int shellNext;
    private float retX = -1;
    private float clearAccum;
    private boolean wasPlay;
    private int kills;
    private int combo;
    private double lastKillAt = -100;

    /* the drones: 0 off, 1 flying, 2 shot down and falling */
    private static final int DN = 6;
    private final int[] dOn = new int[DN];
    private final boolean[] dBig = new boolean[DN];
    private final int[] dSlot = new int[DN];
    private final float[] dX = new float[DN];
    private final float[] dY = new float[DN];
    private final float[] dBase = new float[DN];
    private final float[] dVx = new float[DN];
    private final float[] dVy = new float[DN];
    private final float[] dRot = new float[DN];
    private final float[] dVr = new float[DN];
    private final float[] dHp = new float[DN];
    private final float[] dMax = new float[DN];
    private final float[] dHit = new float[DN];
    private final float[] dPh = new float[DN];
    private final float[] dSmoke = new float[DN];
    private final float[] dMuz = new float[DN];
    private final double[] dFire = new double[DN];
    private double nextSpawn;
    private int gunNext;

    /* their tracers */
    private static final int TN = 15;
    private static final float TLEN = 0.24f;
    private final boolean[] tOn = new boolean[TN];
    private final boolean[] tHit = new boolean[TN];
    private final boolean[] tDmg = new boolean[TN];
    private final boolean[] tGround = new boolean[TN];
    private final float[] tAge = new float[TN];
    private final float[] tX0 = new float[TN];
    private final float[] tY0 = new float[TN];
    private final float[] tX1 = new float[TN];
    private final float[] tY1 = new float[TN];
    private int tNext;

    /* our bolts */
    private static final int BN = 6;
    private final boolean[] bOn = new boolean[BN];
    private final float[] bAge = new float[BN];
    private final float[] bLen = new float[BN];
    private final float[] bK = new float[BN];
    private final float[] bX0 = new float[BN];
    private final float[] bY0 = new float[BN];
    private final float[] bX1 = new float[BN];
    private final float[] bY1 = new float[BN];
    private final int[] bTgt = new int[BN];
    private int bNext;

    /* the gunship's bombs */
    private static final int MN = 4;
    private final boolean[] mOn = new boolean[MN];
    private final float[] mX = new float[MN];
    private final float[] mY = new float[MN];
    private final float[] mVx = new float[MN];
    private final float[] mVy = new float[MN];

    /* a gunship's dying explosions, staggered */
    private static final int SN = 4;
    private final boolean[] sOn = new boolean[SN];
    private final double[] sAt = new double[SN];
    private final int[] sDrone = new int[SN];
    private final float[] sOx = new float[SN];
    private final float[] sOy = new float[SN];
    private final float[] sSize = new float[SN];

    /* ambient artillery */
    private boolean artOn;
    private float artAge;
    private float artX;
    private float artS;
    private double nextArty;
    private static final float ARTY_T = 0.8f;

    /* craters that scroll away with the ground */
    private static final int CN = 6;
    private final boolean[] crOn = new boolean[CN];
    private final float[] crX = new float[CN];
    private final float[] crS = new float[CN];
    private final float[] crAge = new float[CN];
    private int crNext;

    /* dust and wind streaks */
    private static final int STN = 14;
    private final float[] stX = new float[STN];
    private final float[] stY = new float[STN];
    private final float[] stL = new float[STN];
    private final float[] stBuf = new float[STN * 4];

    /* set pieces */
    private int piece;              // 0 none, 1 trench (surge), 2 minefield (ease)
    private float trenchX;
    private boolean jumped;
    private double jumpAt = -10;
    private final float[] mineX = new float[6];
    private final boolean[] mineBlown = new boolean[6];

    /* the hero on screen, and the stern gun */
    private float skiffX;
    private float skiffY;
    private float recoil;
    private float shotK = 1f;
    private float skiffHit;
    private float gunAim = -0.3f;
    private float pivWX;
    private float pivWY;
    private float muzzleX;
    private float muzzleY;
    private float exitK;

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
        fore = buildFore();
        skiffBmp = StarshipArt.skiff(Math.round(skiffW));
        skiffH = skiffBmp.getHeight();
        droneBmp = StarshipArt.drone(Math.round(295f * u));
        bigBmp = StarshipArt.drone(Math.round(460f * u));
        wreck = StarshipArt.shipSide(Math.round(1100f * u), false);
        gunTint = new LightingColorFilter(0xFFB08C8C, 0x00301008);
        hitTint = new LightingColorFilter(0xFFFFFFFF, 0x00A8A8A8);
        burntTint = new LightingColorFilter(0xFF6A6260, 0x00200800);
        skiffHitTint = new LightingColorFilter(0xFFFFC8C0, 0x00702818);
    }

    @Override
    void release() {
        sky = null;
        mid = null;
        ground = null;
        fore = null;
        skiffBmp = null;
        droneBmp = null;
        bigBmp = null;
        wreck = null;
    }

    @Override
    void enter(float prog) {
        double now = g.now();
        worldM = 0;
        push = 0;
        droneGap = 28f;
        shellNext = 0;
        while (shellNext < SHELL_AT.length && SHELL_AT[shellNext] < prog) {
            shellNext++;
        }
        gunNext = 0;
        while (gunNext < GUNSHIP_AT.length && GUNSHIP_AT[gunNext] < prog - 0.01f) {
            gunNext++;
        }
        piece = 0;
        jumped = false;
        retX = -1;
        wasClose = false;
        wasFar = false;
        exitK = 0;
        kills = 0;
        combo = 0;
        lastKillAt = -100;
        recoil = 0;
        skiffHit = 0;
        artOn = false;
        for (int i = 0; i < DN; i++) {
            dOn[i] = 0;
        }
        for (int i = 0; i < TN; i++) {
            tOn[i] = false;
        }
        for (int i = 0; i < BN; i++) {
            bOn[i] = false;
        }
        for (int i = 0; i < MN; i++) {
            mOn[i] = false;
        }
        for (int i = 0; i < SN; i++) {
            sOn[i] = false;
        }
        for (int i = 0; i < CN; i++) {
            crOn[i] = false;
        }
        for (int i = 0; i < STN; i++) {
            stX[i] = rnd.nextFloat() * w;
            stY[i] = streakY(i);
            stL[i] = (40f + rnd.nextFloat() * 90f) * u;
        }
        skiffX = w * 0.5f;
        skiffY = groundTop - skiffH - 26f * u;
        pivWX = sternX() + 64f * skiffW / 600f;
        pivWY = skiffY + 50f * skiffW / 600f;
        muzzleX = pivWX - 80f * u;
        muzzleY = pivWY - 20f * u;
        gunAim = -0.3f;
        // Two drones already on the way in, so there is something to shoot at the first stroke.
        spawnDrone(false, -260f * u, now);
        spawnDrone(false, -520f * u, now);
        nextSpawn = now + 3.5;
        nextArty = now + 2.5;
        wasPlay = false;
    }

    private float streakY(int i) {
        // Low ones are dust kicked off the ground, high ones are wind.
        return i % 3 == 0 ? groundTop - (60f + rnd.nextFloat() * 260f) * u
                : groundTop + (12f + rnd.nextFloat() * (h - groundTop - 30f * u) / u) * u;
    }

    float sternX() {
        return skiffX - skiffW * 0.5f;
    }

    /** Where the front of the pack hovers: pushed back by good rowing, right on the stern by easy rowing. */
    private float frontX() {
        float off = Math.max(-110f, Math.min(180f, (droneGap - 24f) * 8f)) * u;
        return sternX() - 180f * u - off;
    }

    /* ================================================================ simulation ===== */

    @Override
    void step(float dt, float prog) {
        double now = g.now();
        float speed = g.boatSpeed();
        // The afterburner rushes the ground past; a trench or minefield keeps its own timing.
        float rush = piece == 0 ? 1f + 0.9f * boost : 1f;
        float scroll = speed * ppm * dt * rush;
        worldM += speed * dt * rush;
        float d = g.drive();
        // Fast attack, slow release: the skiff lunges on the drive and settles through the recovery.
        push += (d - push) * Math.min(1f, dt * (d > push ? 9f : 2.2f));
        pitchKick *= (float) Math.exp(-dt * 4);
        recoil = Math.max(0f, recoil - dt * 3.5f);
        skiffHit = Math.max(0f, skiffHit - dt);
        boolean play = g.inPlay();
        if (play && !wasPlay) {
            // The doors have just opened: start the clocks from now, not from when the scene was built.
            for (int i = 0; i < DN; i++) {
                dFire[i] = now + 1.0 + i * 0.7;
            }
            nextArty = now + 2.2;
            nextSpawn = now + 3.5;
        }
        wasPlay = play;

        // The pack closes on easy rowing and drops back on good rowing.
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
        if (droneGap > 25f && play) {
            clearAccum += dt;
            if (clearAccum >= 10f) {
                clearAccum = 0;
                g.addScore(20, skiffX, skiffY - 120 * u);
            }
        }

        stepGun(dt);
        stepDrones(dt, now, prog, speed, play);
        stepTracers(dt);
        stepBolts(dt);
        stepBombs(dt);
        stepScheduled(now);
        stepArty(dt, now, prog, play, scroll);
        stepCraters(dt, scroll);
        stepStreaks(dt, speed * rush);

        // Shells: the challenge.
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

        // Set pieces.
        if (piece == 1) {
            trenchX -= scroll;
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
                mineX[i] -= scroll;
                if (!mineBlown[i] && mineX[i] < skiffX + (i % 2 == 0 ? 160 : -60) * u) {
                    mineBlown[i] = true;
                    float bx = mineX[i] + (i % 2 == 0 ? 120 : -120) * u;
                    g.groundBoom(bx, groundTop + 30 * u, 60f * u);
                    addCrater(bx, 90f * u);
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

    @Override
    void onCatch() {
        // The catch: a kick of dust under the hover pads.
        for (int i = 0; i < 8; i++) {
            g.fx.spawn(skiffX - skiffW * 0.2f + rnd.nextFloat() * skiffW * 0.5f, groundTop - 4 * u,
                    -120 * u - rnd.nextFloat() * 220 * u, -30 * u - rnd.nextFloat() * 60 * u,
                    0.9f, (4 + rnd.nextFloat() * 6) * u, 0x90A08060, false);
        }
    }

    /* ---------------------------------------------------------------- the stern gun ----- */

    @Override
    void onFire(float k) {
        double now = g.now();
        int t = target(-1);
        if (t < 0) {
            // Nobody behind us: the stroke goes to the engines, and we run into the next drone sooner.
            afterburn(k, skiffX - skiffW * 0.5f, skiffY + skiffH * 0.6f, skiffX, skiffY - 90f * u);
            nextSpawn = Math.min(nextSpawn, now + 0.6);
            return;
        }
        shoot(t, k, 0f, now);
        if (k >= 1.3f) {
            // A big pull: a second bolt, at another drone if there is one.
            int t2 = target(t);
            shoot(t2 >= 0 ? t2 : t, k * 0.7f, 0.09f, now);
        }
        recoil = 1f;
        shotK = k;
        g.flash(muzzleX, muzzleY, (50f + 40f * k) * u, 0.14f, 0xFF8FF4FF);
        g.shake.kick((2f + 3f * k) * u);
        for (int i = 0; i < 3; i++) {
            g.fx.spawn(pivWX + 10f * u, pivWY, (80f + rnd.nextFloat() * 160f) * u, -(120f + rnd.nextFloat() * 160f) * u,
                    0.6f, 3f * u, 0xFFFFD27A, true);
        }
    }

    /** The gunship first, then the drone nearest the stern; -1 if nothing is on screen. */
    private int target(int exclude) {
        int best = -1;
        float bestX = -1e9f;
        for (int i = 0; i < DN; i++) {
            if (dOn[i] != 1 || i == exclude || dX[i] < -40f * u) {
                continue;
            }
            float x = dX[i] + (dBig[i] && exclude < 0 ? 10000f : 0f);
            if (x > bestX) {
                bestX = x;
                best = i;
            }
        }
        return best;
    }

    private void shoot(int t, float k, float delay, double now) {
        int b = bNext;
        bNext = (bNext + 1) % BN;
        bOn[b] = true;
        bAge[b] = -delay;
        bK[b] = k;
        bTgt[b] = t;
        bX0[b] = muzzleX;
        bY0[b] = muzzleY;
        bX1[b] = dX[t];
        bY1[b] = dY[t];
        float dx = bX1[b] - bX0[b];
        float dy = bY1[b] - bY0[b];
        float dist = (float) Math.sqrt(dx * dx + dy * dy);
        bLen[b] = Math.max(0.06f, Math.min(0.22f, dist / (4200f * u)));
    }

    private void stepGun(float dt) {
        int t = target(-1);
        float ax = t >= 0 ? dX[t] : pivWX - 400f * u;
        float ay = t >= 0 ? dY[t] : pivWY - 120f * u;
        // Mirrored angle: 0 points straight back along the stern, negative is up.
        float want = (float) Math.atan2(ay - pivWY, Math.max(20f * u, pivWX - ax));
        want = Math.max(-1.2f, Math.min(0.5f, want));
        gunAim += (want - gunAim) * Math.min(1f, dt * 12f);
    }

    private void stepBolts(float dt) {
        for (int b = 0; b < BN; b++) {
            if (!bOn[b]) {
                continue;
            }
            float before = bAge[b];
            bAge[b] += dt;
            int t = bTgt[b];
            if (t >= 0 && dOn[t] == 1) {
                bX1[b] = dX[t];
                bY1[b] = dY[t];
            }
            if (before < 0 && bAge[b] >= 0) {
                bX0[b] = muzzleX;
                bY0[b] = muzzleY;
            }
            if (before < bLen[b] && bAge[b] >= bLen[b]) {
                impact(b);
            }
            if (bAge[b] > bLen[b] + 0.08f) {
                bOn[b] = false;
            }
        }
    }

    private void impact(int b) {
        int t = bTgt[b];
        float k = bK[b];
        if (t < 0 || dOn[t] != 1) {
            g.sparks(bX1[b], bY1[b], 4, 200f * u, 0xFF8FF4FF);
            return;
        }
        dHp[t] -= k;
        if (dHp[t] <= 0f) {
            kill(t, k, false);
            return;
        }
        // Wounded: knocked back, smoking, and it has to be hit again.
        dHit[t] = 0.14f;
        dVx[t] -= (dBig[t] ? 90f : 260f) * u * k;
        dRot[t] -= dBig[t] ? 4f : 14f;
        g.sparks(bX1[b], bY1[b], 10, 420f * u, 0xFFBFF8FF);
        if (dBig[t]) {
            g.boom(bX1[b] + (rnd.nextFloat() - 0.5f) * 80f * u, bY1[b] + (rnd.nextFloat() - 0.5f) * 50f * u,
                    30f * u, 0xFF3A2A28);
            g.pop("CLANG!", dX[t], popY(dY[t] - bigBmp.getHeight() * 0.5f - 30f * u), 0xFFBFF8FF, 30f);
        } else {
            g.pop("HIT", dX[t], popY(dY[t] - 100f * u), 0xFFBFF8FF, 26f);
        }
    }

    private float popY(float y) {
        return Math.max(y, g.bandHeight() + 190f * u);
    }

    private void kill(int t, float k, boolean friendly) {
        double now = g.now();
        dOn[t] = 2;
        boolean big = dBig[t];
        float x = dX[t];
        float y = dY[t];
        float kk = Math.min(1.6f, k);
        g.boom(x, y, (big ? 150f : 80f) * u * (0.85f + 0.25f * kk), 0xFF3A2C2A);
        dVx[t] = -(60f + rnd.nextFloat() * 120f) * u;
        dVy[t] = -(big ? 120f : 260f) * u;
        dVr[t] = (rnd.nextBoolean() ? 1f : -1f) * (big ? 60f : 220f + rnd.nextFloat() * 200f);
        dSmoke[t] = 0;
        kills++;
        float py = popY(y - 125f * u);
        if (friendly) {
            g.addScore(15, x, py + 46f * u);
            g.pop("FRIENDLY FIRE!", x, py, 0xFFFFE070, 32f);
            return;
        }
        combo = now - lastKillAt < 4.5 ? combo + 1 : 1;
        lastKillAt = now;
        if (big) {
            g.addScore(250, x, py + 50f * u);
            g.pop("GUNSHIP DOWN!", x + 60f * u, py, 0xFFFFD27A, 40f);
            g.hitStop = 0.12f;
            g.say(StarshipLines.BIG_HIT, StarshipGame.PR_EVENT);
            float bw = bigBmp.getWidth();
            float bh = bigBmp.getHeight();
            schedule(t, now + 0.18, -bw * 0.3f, -bh * 0.1f, 60f * u);
            schedule(t, now + 0.36, bw * 0.25f, bh * 0.15f, 70f * u);
            schedule(t, now + 0.62, 0f, 0f, 90f * u);
        } else {
            boolean heavy = k >= 1.3f;
            g.addScore(heavy ? 40 : 25, x, py + 46f * u);
            g.pop(KILL_WORDS[rnd.nextInt(KILL_WORDS.length)], x, py, heavy ? 0xFFFFE070 : 0xFFFFA040, heavy ? 38f : 32f);
            g.hitStop = Math.max(g.hitStop, 0.05f);
            if (combo >= 2) {
                g.pop(CHAIN[Math.min(combo, CHAIN.length - 1)], x, py - 52f * u, 0xFF7CF29A, 30f);
                g.addScore(Math.min(50, 10 * combo), -1, 0);
            }
            if (rnd.nextInt(3) == 0) {
                g.sayAction(StarshipLines.HIT, 16);
            }
        }
    }

    private void schedule(int drone, double at, float ox, float oy, float size) {
        for (int s = 0; s < SN; s++) {
            if (!sOn[s]) {
                sOn[s] = true;
                sAt[s] = at;
                sDrone[s] = drone;
                sOx[s] = ox;
                sOy[s] = oy;
                sSize[s] = size;
                return;
            }
        }
    }

    private void stepScheduled(double now) {
        for (int s = 0; s < SN; s++) {
            if (!sOn[s] || now < sAt[s]) {
                continue;
            }
            sOn[s] = false;
            int i = sDrone[s];
            if (dOn[i] != 0) {
                g.boom(dX[i] + sOx[s], dY[i] + sOy[s], sSize[s], 0xFF3A2C2A);
            }
        }
    }

    /* ---------------------------------------------------------------- the drones ----- */

    private boolean spawnDrone(boolean big, float x, double now) {
        int idx = -1;
        for (int i = 0; i < DN; i++) {
            if (dOn[i] == 0) {
                idx = i;
                break;
            }
        }
        if (idx < 0) {
            return false;
        }
        int slot = -1;
        if (!big) {
            boolean gunship = false;
            for (int i = 0; i < DN; i++) {
                if (dOn[i] == 1 && dBig[i]) {
                    gunship = true;
                }
            }
            for (int pick = 0; pick < 4 && slot < 0; pick++) {
                int s = pick == 0 ? 0 : pick == 1 ? 2 : pick == 2 ? 1 : 3;
                if (gunship && (s == 0 || s == 2)) {
                    continue;
                }
                boolean taken = false;
                for (int i = 0; i < DN; i++) {
                    if (dOn[i] == 1 && !dBig[i] && dSlot[i] == s) {
                        taken = true;
                    }
                }
                if (!taken) {
                    slot = s;
                }
            }
            if (slot < 0) {
                return false;
            }
        }
        float midY = groundTop - PACK_Y * u;
        dOn[idx] = 1;
        dBig[idx] = big;
        dSlot[idx] = slot;
        dX[idx] = x;
        dBase[idx] = big ? midY + 70f * u : midY + SLOT_DY[slot] * u;
        dY[idx] = dBase[idx];
        dVx[idx] = 0;
        dVy[idx] = 0;
        dRot[idx] = 0;
        dMax[idx] = big ? 4f + Math.min(2, g.ng()) : g.ng() > 0 ? 1.05f : 0.8f;
        dHp[idx] = dMax[idx];
        dHit[idx] = 0;
        dMuz[idx] = 0;
        dSmoke[idx] = 0;
        dPh[idx] = rnd.nextFloat() * 6.28f;
        dFire[idx] = now + (big ? 2.4 : 1.2 + rnd.nextFloat() * 1.2);
        return true;
    }

    private void stepDrones(float dt, double now, float prog, float speed, boolean play) {
        float front = frontX();
        float midY = groundTop - PACK_Y * u;
        int alive = 0;
        int small = 0;
        boolean bigAlive = false;
        for (int i = 0; i < DN; i++) {
            if (dOn[i] == 1) {
                alive++;
                if (dBig[i]) {
                    bigAlive = true;
                } else {
                    small++;
                }
            }
        }
        // A gunship at its marks (the third only on NEW GAME+).
        if (gunNext < GUNSHIP_AT.length && prog >= GUNSHIP_AT[gunNext]) {
            if (gunNext == 2 && g.ng() == 0) {
                gunNext++;
            } else if (play && !bigAlive && piece == 0 && !g.decisionActive() && spawnDrone(true, -460f * u, now)) {
                gunNext++;
                bigAlive = true;
                g.say(StarshipLines.EV_D, StarshipGame.PR_EVENT);
                g.pop("GUNSHIP!", w * 0.30f, h * 0.42f, 0xFFFF5A40, 46f);
            }
        }
        int max = (prog < 0.6f ? 3 : 4) + Math.min(1, g.ng());
        if (bigAlive) {
            max = 2;
        }
        if (play && now >= nextSpawn && small < max) {
            if (spawnDrone(false, -(240f + rnd.nextFloat() * 160f) * u, now)) {
                nextSpawn = now + lerp(2.9f, 2.0f, prog) + rnd.nextFloat() * 0.8f;
            } else {
                nextSpawn = now + 0.5;
            }
        }
        if (play && alive == 0 && nextSpawn > now + 0.8) {
            nextSpawn = now + 0.8;
        }

        for (int i = 0; i < DN; i++) {
            if (dOn[i] == 0) {
                continue;
            }
            dHit[i] = Math.max(0f, dHit[i] - dt);
            dMuz[i] = Math.max(0f, dMuz[i] - dt);
            if (dOn[i] == 1) {
                float tx = dBig[i] ? front - 190f * u : front - SLOT_DX[dSlot[i]] * u;
                float ty = dBig[i] ? midY + 70f * u : midY + SLOT_DY[dSlot[i]] * u;
                float before = dX[i];
                dX[i] += (tx - dX[i]) * Math.min(1f, dt * (dBig[i] ? 0.9f : 1.5f)) + dVx[i] * dt;
                dVx[i] *= (float) Math.exp(-dt * 5);
                dBase[i] += (ty - dBase[i]) * Math.min(1f, dt * 2f);
                dY[i] = dBase[i] + (float) Math.sin(now * 2.1 + dPh[i]) * 14f * u;
                float vel = (dX[i] - before) / Math.max(1e-3f, dt);
                float tilt = Math.max(-12f, Math.min(12f, vel * 0.03f / u));
                dRot[i] += (tilt - dRot[i]) * Math.min(1f, dt * 6f);
                if (dHp[i] < dMax[i] * 0.6f) {
                    // Wounded: trailing smoke.
                    dSmoke[i] -= dt;
                    if (dSmoke[i] <= 0) {
                        dSmoke[i] = 0.12f;
                        g.fx.spawn(dX[i] - 28f * u, dY[i], -60f * u, -40f * u, 0.9f, 12f * u, 0x70303030, false);
                    }
                }
                if (play && now >= dFire[i] && Math.abs(dX[i] - tx) < 90f * u) {
                    if (dBig[i]) {
                        dropBomb(i, speed);
                        dFire[i] = now + 2.4 + rnd.nextFloat() * 0.9;
                    } else {
                        burst(i);
                        dFire[i] = now + 2.2 + rnd.nextFloat() * 1.6;
                    }
                }
            } else {
                // Shot down: tumbling, burning, falling behind as the skiff runs on.
                dVy[i] += 1100f * u * dt;
                dX[i] += dVx[i] * dt - speed * ppm * 0.5f * dt;
                dY[i] += dVy[i] * dt;
                dRot[i] += dVr[i] * dt;
                dSmoke[i] -= dt;
                if (dSmoke[i] <= 0) {
                    dSmoke[i] = 0.04f;
                    boolean f = rnd.nextBoolean();
                    g.fx.spawn(dX[i], dY[i], (rnd.nextFloat() - 0.5f) * 60f * u, -60f * u, 0.7f,
                            (f ? 7f : 11f) * u, f ? 0xE0FF8A30 : 0x80302826, false);
                }
                if (dY[i] > groundTop + 16f * u) {
                    dOn[i] = 0;
                    float s = dBig[i] ? 160f * u : 80f * u;
                    g.groundBoom(dX[i], groundTop + 18f * u, s);
                    addCrater(dX[i], s * 1.4f);
                    if (dBig[i]) {
                        g.hitStop = Math.max(g.hitStop, 0.1f);
                    }
                }
            }
        }
    }

    /** Three tracers from drone {@code i}; whether they hit depends on how close the pack is. */
    private void burst(int i) {
        float bw = droneBmp.getWidth();
        float bh = droneBmp.getHeight();
        float mx = dX[i] + bw * 0.47f;
        float my = dY[i] + bh * 0.29f;
        float pHit = Math.max(0.1f, Math.min(0.9f, (24f - droneGap) / 16f));
        boolean hit = rnd.nextFloat() < pHit;
        boolean ground = !hit && rnd.nextBoolean();
        float sx = sternX();
        dMuz[i] = 0.4f;
        for (int j = 0; j < 3; j++) {
            int t = tNext;
            tNext = (tNext + 1) % TN;
            tOn[t] = true;
            tAge[t] = -j * 0.11f;
            tX0[t] = mx;
            tY0[t] = my;
            tHit[t] = hit;
            tDmg[t] = hit && j == 0;
            tGround[t] = ground;
            if (hit) {
                tX1[t] = sx + (40f + rnd.nextFloat() * 160f) * u;
                tY1[t] = skiffY + skiffH * (0.45f + rnd.nextFloat() * 0.25f);
            } else if (ground) {
                tX1[t] = sx + (120f + rnd.nextFloat() * 500f) * u;
                tY1[t] = groundTop + (12f + rnd.nextFloat() * 40f) * u;
            } else {
                tX1[t] = sx + (250f + rnd.nextFloat() * 600f) * u;
                tY1[t] = skiffY - (40f + rnd.nextFloat() * 160f) * u;
            }
        }
    }

    private void stepTracers(float dt) {
        for (int t = 0; t < TN; t++) {
            if (!tOn[t]) {
                continue;
            }
            float before = tAge[t];
            tAge[t] += dt;
            if (before < TLEN && tAge[t] >= TLEN) {
                if (tHit[t]) {
                    g.sparks(tX1[t], tY1[t], 5, 300f * u, 0xFFFFD080);
                    if (tDmg[t]) {
                        g.damage(0.4f);
                        skiffHit = 0.12f;
                        g.shake.kick(4f * u);
                        if (rnd.nextInt(3) == 0) {
                            g.sayAction(StarshipLines.EV_C, 30);
                        }
                    }
                } else if (tGround[t]) {
                    g.fx.spawn(tX1[t], tY1[t], 0, -90f * u, 0.5f, 6f * u, 0xA0806048, true);
                    g.fx.spawn(tX1[t], tY1[t], 40f * u, -140f * u, 0.4f, 3f * u, 0xFFFFC060, true);
                }
            }
            if (tAge[t] > TLEN + 0.05f) {
                tOn[t] = false;
            }
        }
    }

    /* ---------------------------------------------------------------- bombs and artillery ----- */

    private void dropBomb(int i, float speed) {
        int b = -1;
        for (int k = 0; k < MN; k++) {
            if (!mOn[k]) {
                b = k;
                break;
            }
        }
        if (b < 0) {
            return;
        }
        float bx = dX[i] + 50f * u;
        float by = dY[i] + bigBmp.getHeight() * 0.3f;
        boolean close = droneGap < 16f;
        float aim = skiffX + (rnd.nextFloat() - 0.5f) * (close ? 260f : 900f) * u;
        float vy0 = -160f * u;
        float grav = 1300f * u;
        float drop = Math.max(10f * u, groundTop + 12f * u - by);
        float flight = (-vy0 + (float) Math.sqrt(vy0 * vy0 + 2f * grav * drop)) / grav;
        mOn[b] = true;
        mX[b] = bx;
        mY[b] = by;
        mVx[b] = (aim - bx) / flight;
        mVy[b] = vy0;
        dMuz[i] = 0.4f;
    }

    private void stepBombs(float dt) {
        float grav = 1300f * u;
        for (int b = 0; b < MN; b++) {
            if (!mOn[b]) {
                continue;
            }
            mVy[b] += grav * dt;
            mX[b] += mVx[b] * dt;
            mY[b] += mVy[b] * dt;
            if (mY[b] >= groundTop + 12f * u) {
                mOn[b] = false;
                g.groundBoom(mX[b], groundTop + 14f * u, 75f * u);
                addCrater(mX[b], 110f * u);
                float off = Math.abs(mX[b] - skiffX);
                if (off < skiffW * 0.42f && piece != 1) {
                    g.damage(1.4f);
                    skiffHit = 0.2f;
                    pitchKick = -5f;
                    g.boom(mX[b], skiffY + skiffH * 0.7f, 40f * u, 0xFF6C7357);
                    g.pop("HIT!", mX[b], popY(skiffY - 40f * u), 0xFFF0655D, 32f);
                } else if (off < 560f * u) {
                    g.pop("NEAR MISS!", mX[b], popY(groundTop - 170f * u), 0xFFE6EDF7, 28f);
                }
            }
        }
    }

    private void stepArty(float dt, double now, float prog, boolean play, float scroll) {
        if (artOn) {
            artX -= scroll;
            artAge += dt;
            if (artAge >= ARTY_T) {
                artOn = false;
                g.groundBoom(artX, groundTop + 16f * u, artS);
                addCrater(artX, artS * 1.4f);
                if (Math.abs(artX - skiffX) < 600f * u) {
                    g.pop("NEAR MISS!", artX, popY(groundTop - 170f * u), 0xFFE6EDF7, 28f);
                }
                // Their own guns catch a low drone now and then.
                for (int i = 0; i < DN; i++) {
                    if (dOn[i] == 1 && !dBig[i] && Math.abs(dX[i] - artX) < 185f * u && dY[i] > groundTop - 255f * u) {
                        kill(i, 1f, true);
                    }
                }
            }
        } else if (play && now >= nextArty && g.eventId() != EV_SHELL && piece == 0) {
            artOn = true;
            artAge = 0;
            boolean ahead = rnd.nextFloat() < 0.55f;
            artX = ahead ? skiffX + (420f + rnd.nextFloat() * 560f) * u : sternX() - (220f + rnd.nextFloat() * 420f) * u;
            artS = (70f + rnd.nextFloat() * 40f) * u;
            nextArty = now + lerp(6.5f, 3.8f, prog) + rnd.nextFloat() * 2.5f;
        }
    }

    private void addCrater(float x, float s) {
        int i = crNext;
        crNext = (crNext + 1) % CN;
        crOn[i] = true;
        crX[i] = x;
        crS[i] = s;
        crAge[i] = 0;
    }

    private void stepCraters(float dt, float scroll) {
        for (int i = 0; i < CN; i++) {
            if (!crOn[i]) {
                continue;
            }
            crX[i] -= scroll;
            crAge[i] += dt;
            if (crAge[i] < 3f && rnd.nextFloat() < dt * 4f) {
                g.fx.spawn(crX[i] + (rnd.nextFloat() - 0.5f) * crS[i] * 0.5f, groundTop + 14f * u,
                        (rnd.nextFloat() - 0.5f) * 30f * u, -50f * u, 1.4f, (10f + rnd.nextFloat() * 8f) * u,
                        0x50302824, false);
            }
            if (crX[i] < -crS[i] * 2f) {
                crOn[i] = false;
            }
        }
    }

    private void stepStreaks(float dt, float speed) {
        for (int i = 0; i < STN; i++) {
            boolean air = i % 3 == 0;
            stX[i] -= (speed * ppm * (air ? 1.4f : 2.0f) + 40f * u) * dt;
            if (stX[i] + stL[i] * 2f < 0) {
                stX[i] = w + rnd.nextFloat() * 300f * u;
                stY[i] = streakY(i);
                stL[i] = (40f + rnd.nextFloat() * 90f) * u;
            }
        }
    }

    /* ---------------------------------------------------------------- decisions and events ----- */

    @Override
    void onEvent(int id, boolean ok) {
        if (id != EV_SHELL) {
            return;
        }
        g.groundBoom(retX, groundTop + 16f * u, 120f * u);
        addCrater(retX, 170f * u);
        if (ok) {
            g.addScore(100, skiffX, skiffY - 120 * u);
        } else {
            g.boom(skiffX - 60f * u, skiffY + skiffH * 0.5f, 70f * u, 0xFF6C7357);
            g.hitStop = 0.12f;
            g.damage(6f);
            pitchKick = -8f;
            skiffHit = 0.3f;
            g.addScore(10, skiffX, skiffY - 120 * u);
        }
    }

    @Override
    float decisionAt(int i) {
        return 0.46f;
    }

    @Override
    void onDecision(int i, boolean bold) {
        if (bold) {
            piece = 1;
            trenchX = w + 300 * u;
            jumped = false;
            droneGap = Math.min(46f, droneGap + 12f);
            g.addScore(100, skiffX, skiffY - 140 * u);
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
        // The camera jolts on the drive: near layers lurch back, far layers barely move.
        float sway = (float) Math.sin(now * 1.3) * 4f * u;

        c.drawBitmap(sky, 0, 0, bp);
        drawWreck(c, prog, now);
        c.save();
        c.translate(sdx * 0.5f, sdy * 0.5f + sway * 0.4f);
        float midOff = groundOff * 0.35f + push * 10f * u;
        tile(c, mid, midOff, midTop);
        drawFires(c, midOff, now);
        c.restore();

        c.save();
        c.translate(sdx, sdy);
        tile(c, ground, groundOff, groundTop);
        drawCraters(c);
        if (piece == 1) {
            drawTrench(c);
        } else if (piece == 2) {
            drawMines(c, now);
        }
        if (g.eventId() == EV_SHELL) {
            drawReticle(c, now);
        }
        drawStreaks(c);
        drawArty(c, now);
        drawDrones(c, now);
        drawTracers(c);
        drawBombs(c, now);
        drawSkiff(c, now);
        drawBolts(c);
        c.restore();

        c.save();
        c.translate(sdx * 1.3f, sdy * 1.3f + sway * 1.5f);
        tile(c, fore, groundOff * 1.6f + push * 34f * u, h - fore.getHeight() + 8f * u);
        c.restore();
    }

    @Override
    void drawHud(Canvas c) {
        float pw = 300f * u;
        float ph = 64f * u;
        float l = w - 14f * u - pw;
        float t = g.bandHeight() + 10f * u;
        g.panel(c, l, t, l + pw, t + ph, 0xF50B1018, 0xFFFF8A3D);
        g.bold(c, "DRONES DOWN", l + 18f * u, t + 40f * u, 15f, 0xFFFFB070, Paint.Align.LEFT);
        int n = StarshipGame.putInt(chars, 0, kills);
        g.textPaint.setColor(0xFFFFFFFF);
        g.textPaint.setTextSize(g.dp(StarshipGame.textDp(32f)));
        g.textPaint.setTextAlign(Paint.Align.RIGHT);
        c.drawText(chars, 0, n, l + pw - 18f * u, t + 46f * u, g.textPaint);
    }

    @Override
    float hudBottom() {
        return g.bandHeight() + 10f * u + 64f * u;
    }

    @Override
    float hudLeft() {
        return w - 14f * u - 300f * u;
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

    private void drawCraters(Canvas c) {
        float y = groundTop + 20f * u;
        for (int i = 0; i < CN; i++) {
            if (!crOn[i] || crX[i] > w + crS[i]) {
                continue;
            }
            float s = crS[i];
            p.setStyle(Paint.Style.FILL);
            p.setColor(0xE0120806);
            rf.set(crX[i] - s * 0.6f, y - s * 0.09f, crX[i] + s * 0.6f, y + s * 0.12f);
            c.drawOval(rf, p);
            if (crAge[i] < 4f) {
                float a = 1f - crAge[i] / 4f;
                sp.setColor(((int) (220 * a) << 24) | 0xFF7A2A);
                sp.setStrokeWidth(3f * u);
                c.drawOval(rf, sp);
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

    private void drawStreaks(Canvas c) {
        float a = clamp01((g.speedK() - 0.35f) / 0.7f + boost);
        if (a < 0.02f) {
            return;
        }
        float stretch = 0.5f + 0.7f * g.speedK() + 2.2f * boost;
        int n = 0;
        for (int i = 0; i < STN; i++) {
            if (stX[i] > w) {
                continue;
            }
            stBuf[n++] = stX[i];
            stBuf[n++] = stY[i];
            stBuf[n++] = stX[i] + stL[i] * stretch;
            stBuf[n++] = stY[i];
        }
        sp.setColor(((int) (110 * a) << 24) | 0xFFE6C8);
        sp.setStrokeWidth(2.5f * u);
        c.drawLines(stBuf, 0, n, sp);
    }

    private void drawArty(Canvas c, double now) {
        if (!artOn) {
            return;
        }
        float f = artAge / ARTY_T;
        float gy = groundTop + 16f * u;
        // The landing spot blinks red.
        if ((now % 0.24) < 0.12) {
            p.setStyle(Paint.Style.FILL);
            p.setColor(0xC0FF2A1A);
            rf.set(artX - 30f * u, gy - 7f * u, artX + 30f * u, gy + 7f * u);
            c.drawOval(rf, p);
        }
        float sx = artX + (1f - f) * 480f * u;
        float sy = lerp(-60f * u, gy, f * f);
        sp.setColor(0xB0FFD0A0);
        sp.setStrokeWidth(6f * u);
        c.drawLine(sx + 70f * u, sy - 150f * u, sx, sy, sp);
        Fx.glow(c, sx, sy, 30f * u, 0xD0FFE0A0);
    }

    private void drawDrones(Canvas c, double now) {
        for (int pass = 0; pass < 2; pass++) {
            for (int i = 0; i < DN; i++) {
                if (dOn[i] == 0 || dBig[i] != (pass == 0)) {
                    continue;
                }
                Bitmap b = dBig[i] ? bigBmp : droneBmp;
                float bw = b.getWidth();
                float bh = b.getHeight();
                if (dX[i] + bw * 0.6f < 0 || dX[i] - bw * 0.6f > w || dY[i] - bh > h) {
                    continue;
                }
                float sc = bw / (210f * u);
                c.save();
                c.rotate(dRot[i], dX[i], dY[i]);
                bp.setColorFilter(dHit[i] > 0 ? hitTint : dOn[i] == 2 ? burntTint : dBig[i] ? gunTint : null);
                c.drawBitmap(b, dX[i] - bw / 2f, dY[i] - bh / 2f, bp);
                bp.setColorFilter(null);
                if (dOn[i] == 1) {
                    // The eye swells red just before it fires - the tell.
                    float ex = dX[i] + bw * (184f / 220f - 0.5f);
                    float ey = dY[i] + bh * (70f / 136f - 0.5f);
                    float charge = clamp01(1f - (float) (dFire[i] - now) / 0.8f);
                    Fx.glow(c, ex, ey, (20f + 28f * charge) * u * sc, 0xE0FF3020);
                    p.setStyle(Paint.Style.FILL);
                    p.setColor(0xFFFFB0A0);
                    c.drawCircle(ex, ey, 5f * u * sc, p);
                    if (dMuz[i] > 0 && ((int) (now * 30) & 1) == 0) {
                        Fx.glow(c, dX[i] + bw * 0.47f, dY[i] + bh * 0.29f, 40f * u * sc * dMuz[i] / 0.4f, 0xE0FFD060);
                    }
                }
                c.restore();
                if (dBig[i] && dOn[i] == 1) {
                    float bwid = 280f * u;
                    float bx = dX[i] - bwid / 2f;
                    float by = dY[i] - bh / 2f - 22f * u;
                    p.setStyle(Paint.Style.FILL);
                    p.setColor(0xE0100808);
                    rf.set(bx - 4f * u, by - 4f * u, bx + bwid + 4f * u, by + 14f * u);
                    c.drawRoundRect(rf, 6f * u, 6f * u, p);
                    p.setColor(0xFFFF4A2A);
                    rf.set(bx, by, bx + bwid * clamp01(dHp[i] / dMax[i]), by + 10f * u);
                    c.drawRect(rf, p);
                }
            }
        }
    }

    private void drawTracers(Canvas c) {
        sp.setColor(0xFFFFE070);
        sp.setStrokeWidth(4f * u);
        for (int t = 0; t < TN; t++) {
            if (!tOn[t] || tAge[t] < 0 || tAge[t] > TLEN) {
                continue;
            }
            float f = tAge[t] / TLEN;
            float b = Math.max(0f, f - 0.28f);
            c.drawLine(lerp(tX0[t], tX1[t], b), lerp(tY0[t], tY1[t], b), lerp(tX0[t], tX1[t], f), lerp(tY0[t], tY1[t], f), sp);
        }
    }

    private void drawBombs(Canvas c, double now) {
        boolean blink = (now % 0.2) < 0.1;
        for (int b = 0; b < MN; b++) {
            if (!mOn[b]) {
                continue;
            }
            Fx.glow(c, mX[b], mY[b], 26f * u, 0x60FF6A30);
            p.setStyle(Paint.Style.FILL);
            p.setColor(0xFF1A1414);
            c.drawCircle(mX[b], mY[b], 13f * u, p);
            if (blink) {
                p.setColor(0xFFFF3A2A);
                c.drawCircle(mX[b] + 4f * u, mY[b] - 4f * u, 4.5f * u, p);
            }
        }
    }

    private void drawBolts(Canvas c) {
        for (int b = 0; b < BN; b++) {
            if (!bOn[b] || bAge[b] < 0) {
                continue;
            }
            float k = bK[b];
            float f = Math.min(1f, bAge[b] / bLen[b]);
            float tail = Math.max(0f, f - 0.5f);
            float hx = lerp(bX0[b], bX1[b], f);
            float hy = lerp(bY0[b], bY1[b], f);
            if (bAge[b] > bLen[b]) {
                // A last flicker of the beam as it lands.
                tail = Math.min(1f, (bAge[b] - bLen[b]) / 0.08f);
            }
            beam(c, lerp(bX0[b], bX1[b], tail), lerp(bY0[b], bY1[b], tail), hx, hy, (6f + 7f * k) * u, 0xC05FE8FF);
            Fx.glow(c, hx, hy, (26f + 18f * k) * u, 0xE08FF4FF);
        }
    }

    private void drawSkiff(Canvas c, double now) {
        float bob = (float) Math.sin(now * 2.3) * 5 * u;
        float jump = 0;
        if (piece == 1 && jumped) {
            float t = (float) ((now - jumpAt) / 1.5);
            if (t < 1f) {
                jump = 4f * t * (1f - t) * 170f * u;
            }
        }
        float lead = (g.powerK - 1f) * 120f * u;
        skiffX = w * 0.50f + 70f * u * push + Math.max(-90f * u, Math.min(110f * u, lead))
                + 90f * u * boost + exitK * w;
        float sh = skiffH;
        skiffY = groundTop - sh - 26f * u + bob - jump;
        float pitch = -4.5f * push - 2.5f * boost + pitchKick + (piece == 1 && jumped && jump > 0 ? -9f : 0f);
        float left = skiffX - skiffW * 0.5f;
        float ks = skiffW / 600f;
        // The stern gun's pivot and muzzle in screen space, through the skiff's pitch.
        float th = (float) Math.toRadians(pitch);
        float cs = (float) Math.cos(th);
        float sn = (float) Math.sin(th);
        float rcx = skiffX;
        float rcy = skiffY + sh * 0.6f;
        float lx = left + 64f * ks - rcx;
        float ly = skiffY + 50f * ks - rcy;
        pivWX = rcx + lx * cs - ly * sn;
        pivWY = rcy + lx * sn + ly * cs;
        float dwx = -(float) Math.cos(gunAim);
        float dwy = (float) Math.sin(gunAim);
        float barrel = (84f - 18f * recoil) * ks;
        muzzleX = pivWX + dwx * (barrel + 6f * ks);
        muzzleY = pivWY + dwy * (barrel + 6f * ks);

        // Hover glow on the ground, then the thrust.
        p.setStyle(Paint.Style.FILL);
        float hg = clamp01(1f - jump / (200f * u));
        p.setColor(((int) (90 * hg) << 24) | 0x6FE8FF);
        rf.set(left + skiffW * 0.18f, groundTop - 10 * u, left + skiffW * 0.82f, groundTop + 16 * u);
        c.drawOval(rf, p);
        c.save();
        c.rotate(pitch, rcx, rcy);
        c.translate(left, skiffY);
        float thrust = (30f + 150f * push * (0.55f + 0.45f * Math.min(1.6f, g.lastFireK)) + 230f * boost) * u;
        boolean burning = boost > 0.25f;
        for (int i = 0; i < 2; i++) {
            float ny = sh * StarshipArt.SKIFF_NOZZLES[i * 2 + 1];
            flame(c, 2 * u, ny, thrust * (i == 0 ? 1f : 0.85f), (11 + 8 * boost) * u,
                    burning ? 0xD0409CFF : 0xC0FF6A20, burning ? 0xF0A8E4FF : 0xE0FFC040);
        }
        for (int i = 0; i < 2; i++) {
            float px = skiffW * StarshipArt.SKIFF_PADS[i * 2];
            p.setColor(0xA06FE8FF);
            rf.set(px - 44 * u, sh * 0.80f, px + 44 * u, sh * 0.86f);
            c.drawOval(rf, p);
        }
        if (skiffHit > 0) {
            bp.setColorFilter(skiffHitTint);
        }
        c.drawBitmap(skiffBmp, 0, 0, bp);
        bp.setColorFilter(null);
        // The stern gun on top of the fan housing, local to the skiff.
        float dlx = dwx * cs + dwy * sn;
        float dly = -dwx * sn + dwy * cs;
        float gx = 64f * ks;
        float gy = 50f * ks;
        sp.setShader(null);
        sp.setColor(0xFF1E211C);
        sp.setStrokeWidth(15f * ks);
        c.drawLine(gx, gy, gx + dlx * barrel, gy + dly * barrel, sp);
        sp.setColor(0xFF8A9488);
        sp.setStrokeWidth(6f * ks);
        c.drawLine(gx, gy, gx + dlx * barrel, gy + dly * barrel, sp);
        p.setColor(0xFF2A2D26);
        c.drawCircle(gx, gy, 18f * ks, p);
        p.setColor(0xFF5FE8FF);
        c.drawCircle(gx, gy, 6f * ks, p);
        // The hero, rowing, facing the stern - and the drones.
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
        // The muzzle, still hot after a shot.
        if (recoil > 0.02f) {
            Fx.glow(c, muzzleX, muzzleY, (24f + 40f * recoil * Math.min(1.6f, shotK)) * u,
                    ((int) (230 * recoil) << 24) | 0x8FF4FF);
        }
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

    /* ================================================================ bitmaps ===== */

    /** The near layer: rubble, slabs and rebar racing past at 1.6x the ground. */
    private Bitmap buildFore() {
        int tw = w;
        int th = Math.round(150f * u);
        Bitmap b = Bitmap.createBitmap(tw, th, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        Paint f = new Paint(Paint.ANTI_ALIAS_FLAG);
        Paint rim = new Paint(Paint.ANTI_ALIAS_FLAG);
        rim.setStyle(Paint.Style.STROKE);
        rim.setStrokeWidth(3f * u);
        rim.setColor(0xC0E0702A);
        Paint bar = new Paint(Paint.ANTI_ALIAS_FLAG);
        bar.setStyle(Paint.Style.STROKE);
        bar.setStrokeCap(Paint.Cap.ROUND);
        java.util.Random r = new java.util.Random(91);
        // A low bank of rubble along the bottom, seamless at the edges.
        Path bank = new Path();
        bank.moveTo(0, th);
        int n = 48;
        for (int i = 0; i <= n; i++) {
            float x = tw * i / (float) n;
            float y = th - (20f + 14f * (float) Math.abs(Math.sin(i * 1.9)) + 8f * (float) Math.abs(Math.sin(i * 0.7))) * u;
            if (i == 0 || i == n) {
                y = th - 24f * u;
            }
            bank.lineTo(x, y);
        }
        bank.lineTo(tw, th);
        bank.close();
        f.setColor(0xFF0B0605);
        c.drawPath(bank, f);
        float x = 90f * u;
        int kind = 0;
        while (x < tw - 320f * u) {
            float base = th - 18f * u;
            if (kind % 3 == 0) {
                // A tilted slab of broken concrete with a fire-lit top edge.
                float sw = (110f + r.nextFloat() * 120f) * u;
                float sh = (36f + r.nextFloat() * 40f) * u;
                c.save();
                c.rotate((r.nextFloat() - 0.5f) * 28f, x + sw / 2f, base);
                f.setColor(0xFF140C0A);
                c.drawRect(x, base - sh, x + sw, th + 10f * u, f);
                c.drawLine(x, base - sh, x + sw, base - sh, rim);
                f.setColor(0xFF1E1410);
                c.drawRect(x + sw * 0.15f, base - sh * 0.7f, x + sw * 0.35f, base - sh * 0.45f, f);
                c.restore();
                bar.setStrokeWidth(5f * u);
                bar.setColor(0xFF2A1A14);
                c.drawLine(x + sw * 0.7f, base - sh * 0.6f, x + sw * 0.85f, base - sh - 40f * u, bar);
                c.drawLine(x + sw * 0.8f, base - sh * 0.5f, x + sw * 1.05f, base - sh - 20f * u, bar);
                x += sw;
            } else if (kind % 3 == 1) {
                // A burnt-out wheel on its side.
                float rr = (34f + r.nextFloat() * 14f) * u;
                f.setColor(0xFF0E0807);
                c.drawCircle(x + rr, base - rr * 0.5f, rr, f);
                f.setColor(0xFF22160F);
                c.drawCircle(x + rr, base - rr * 0.5f, rr * 0.45f, f);
                rim.setStrokeWidth(2.5f * u);
                c.drawArc(new RectF(x, base - rr * 1.5f, x + rr * 2f, base + rr * 0.5f), 200, 110, false, rim);
                rim.setStrokeWidth(3f * u);
                x += rr * 2f;
            } else {
                // Twisted rebar.
                bar.setStrokeWidth(6f * u);
                bar.setColor(0xFF1A100C);
                c.drawLine(x, base, x + 30f * u, base - 90f * u, bar);
                c.drawLine(x + 30f * u, base - 90f * u, x + 70f * u, base - 70f * u, bar);
                c.drawLine(x + 20f * u, base, x + 60f * u, base - 60f * u, bar);
                c.drawLine(x + 30f * u, base - 88f * u, x + 66f * u, base - 69f * u, rim);
                x += 80f * u;
            }
            x += (200f + r.nextFloat() * 260f) * u;
            kind++;
        }
        // Embers in the rubble.
        for (int i = 0; i < 20; i++) {
            float ex = 20f * u + r.nextFloat() * (tw - 40f * u);
            float ey = th - (6f + r.nextFloat() * 24f) * u;
            f.setColor(r.nextBoolean() ? 0xE0FF7A30 : 0xC0FFB050);
            c.drawCircle(ex, ey, (1.5f + r.nextFloat() * 2f) * u, f);
        }
        return b;
    }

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

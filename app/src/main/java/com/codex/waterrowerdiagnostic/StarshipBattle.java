package com.codex.waterrowerdiagnostic;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LightingColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.RadialGradient;
import android.graphics.Shader;

/**
 * Chapter 6, THE LAST JUMP: the Rusty Oar holds the line against a Varrak battle group and the Lumen
 * Choir's flagship while the rower's legs charge the jump drive home.
 *
 * <p>Side view, the hero ship big at left facing the fleet. Every stroke is visible three ways: the
 * engines flare and the ship surges, the dorsal turret fires, and the jump hoop around the hull fills
 * a little further with light, its beads spinning faster as the charge climbs.
 *
 * <p>The action loop: waves of Varrak FIGHTERS swoop in from the fleet, weave, strafe the shield and
 * peel away; every 9-14 s a cruiser looses a MISSILE VOLLEY that arcs in slowly with smoke trails.
 * Each drive's turret shot goes for a missile first, then the nearest fighter - a typical stroke
 * downs one, a weak one only scorches it, a big one (1.2x typical) fires a second shot. With nothing
 * in the air the shot hits a cruiser and leaves it burning. An unshot missile hits the hull hard.
 * Broadsides are held-power challenges: hold it and the shield throws the beam back at the shooter.
 * Two leg decisions: the picket line (ram it or hide behind the moon) and the flagship (drag it into
 * the jump or jump clean). The last stretch is the fleet's all-out push, and it ends in the jump.
 */
final class StarshipBattle extends StarshipScene {

    private static final int EV_BROADSIDE = 1;
    private static final float[] SHOT_AT = {0.08f, 0.20f, 0.29f, 0.52f, 0.64f, 0.74f, 0.88f};
    private static final int STREAKS = 34;
    private static final int DECOYS = 5;
    private static final int PICKETS = 4;
    private static final float FLAG_AT = 0.14f;
    private static final float DECOY_AT = 0.245f;
    private static final float DECOY_END = 0.42f;

    private static LightingColorFilter holoTint;
    private static LightingColorFilter flashTint;
    private static final String[] KILL_WORDS = {"SPLASH ONE!", "BOOM!", "SCRAPPED!", "KA-BLAM!", "DOWN!",
            "TOAST!"};
    private static final String[] MISSILE_WORDS = {"POPPED!", "INTERCEPT!", "FLAK!", "NOT TODAY!"};
    private static final String[] CHAIN = {"", "", "DOUBLE!", "TRIPLE!", "CHAIN x4", "CHAIN x5", "CHAIN x6",
            "CHAIN x7", "ACE!"};
    private static final float FINALE = 0.90f;
    /* fighters: 0 off, 1 inbound weaving, 2 strafing and turning, 3 leaving */
    private static final int FN = 8;
    private static final int MN = 4;
    private static final int TB = 8;
    private static final int EB = 4;
    private static final int FIRES = 8;
    private static final int T_MISSILE = 0;
    private static final int T_FIGHTER = 100;
    private static final int T_SHIP = 200;

    private Bitmap back;
    private Bitmap shipBmp;
    private Bitmap decoyBmp;
    /** The three Varrak cruisers are baked into the backdrop; only their heights are kept, for aim. */
    private float farH;
    private float midH;
    private float nearH;
    private Bitmap picketBmp;
    private Bitmap flagBmp;
    private Bitmap moonBmp;
    private float shipW;
    private float shipH;
    private Bitmap fighterBmp;
    private Bitmap missileBmp;
    private float[] cruiserW;

    private final int[] fOn = new int[FN];
    private final float[] fX = new float[FN];
    private final float[] fY = new float[FN];
    private final float[] fVx = new float[FN];
    private final float[] fVy = new float[FN];
    private final float[] fBaseY = new float[FN];
    private final float[] fPh = new float[FN];
    private final float[] fAmp = new float[FN];
    private final float[] fSpeed = new float[FN];
    private final float[] fStrafeX = new float[FN];
    private final float[] fHp = new float[FN];
    private final float[] fAge = new float[FN];
    private final double[] fHitAt = new double[FN];

    private final boolean[] mOn = new boolean[MN];
    private final float[] mX0 = new float[MN];
    private final float[] mY0 = new float[MN];
    private final float[] mCx = new float[MN];
    private final float[] mCy = new float[MN];
    private final float[] mX1 = new float[MN];
    private final float[] mY1 = new float[MN];
    private final float[] mT = new float[MN];
    private final float[] mDur = new float[MN];
    private final float[] mHp = new float[MN];
    private final float[] mX = new float[MN];
    private final float[] mY = new float[MN];
    private final float[] mAng = new float[MN];

    private final boolean[] tbOn = new boolean[TB];
    private final float[] tbX = new float[TB];
    private final float[] tbY = new float[TB];
    private final float[] tbVx = new float[TB];
    private final float[] tbVy = new float[TB];
    private final float[] tbK = new float[TB];
    private final float[] tbDx = new float[TB];
    private final float[] tbDy = new float[TB];
    private final float[] tbAge = new float[TB];
    private final int[] tbT = new int[TB];
    private int tbNext;

    private final boolean[] ebOn = new boolean[EB];
    private final boolean[] ebHit = new boolean[EB];
    private final float[] ebX0 = new float[EB];
    private final float[] ebY0 = new float[EB];
    private final float[] ebX1 = new float[EB];
    private final float[] ebY1 = new float[EB];
    private final float[] ebAge = new float[EB];
    private int ebNext;

    private final int[] fireT = new int[FIRES];
    private final float[] fireDx = new float[FIRES];
    private final float[] fireDy = new float[FIRES];
    private final double[] fireAt = new double[FIRES];
    private int fireNext;

    private boolean wasPlay;
    private double nextWaveAt;
    private int waveLeft;
    private double waveSpawnAt;
    private double nextVolleyAt;
    private int volleyLeft;
    private double volleySpawnAt;
    private int volleyFrom;
    private double muzzleAt = -10;
    private float muzzleK = 1f;
    private int kills;
    private int combo;
    private double lastKillAt = -100;
    private double hitPopAt = -10;
    private int cruiserNext;
    private boolean finaleSaid;

    private final float[] streakX = new float[STREAKS];
    private final float[] streakY = new float[STREAKS];
    private final float[] streakL = new float[STREAKS];
    private final float[] streakBuf = new float[STREAKS * 4];
    private final float[] arcBuf = new float[8 * 4];
    private final float[] decoyX = {0.10f, 0.20f, 0.52f, 0.40f, 0.04f};
    private final float[] decoyY = {0.36f, 0.90f, 0.90f, 0.30f, 0.88f};
    private final double[] decoyDeadAt = new double[DECOYS];
    private final char[] chars = new char[12];

    /* simulation */
    private float prog;
    private float push;
    private float lastDrive;
    private double worldPx;
    private float charge;
    private int chargeSaid;
    private float spin;
    private float pulse;
    private int shotNext;
    private int shooter;
    private double resolvedAt = -10;
    private boolean resolvedOk;
    private int resolvedBy;
    private double ambientAt;
    private double ambientShot = -10;
    private int ambientTarget;
    private double hullHitAt = -10;
    private double smokeUntil = -10;
    private boolean decoysSaid;
    private int decoyNext;
    private int pieceA;
    private double pieceAAt = -10;
    private int pieceB;
    private double pieceBAt = -10;
    private boolean picketsDown;
    private boolean callbackSaid;
    private boolean hotSaid;
    private double overchargeAt = -10;
    private float exitK;
    private float shipX;
    private float shipY;

    StarshipBattle(StarshipGame g) {
        super(g);
    }

    @Override
    int decisions() {
        return 2;
    }

    @Override
    float decisionAt(int i) {
        return i == 0 ? 0.35f : 0.80f;
    }

    /* ================================================================ build ===== */

    @Override
    void build() {
        shipW = 720f * u;
        shipBmp = StarshipArt.shipSide(Math.round(shipW), true);
        shipH = shipBmp.getHeight();
        decoyBmp = StarshipArt.shipSide(Math.round(300f * u), false);

        picketBmp = mirror(StarshipArt.cruiser(Math.round(250f * u), 6), 0);
        flagBmp = StarshipArt.flagship(Math.round(900f * u));
        moonBmp = buildMoon(Math.round(620f * u));
        back = buildBack();
        fighterBmp = buildFighter(Math.round(290f * u));
        missileBmp = buildMissile(Math.round(190f * u));
        cruiserW = new float[] {380f * u, 560f * u, 660f * u};
        if (holoTint == null) {
            holoTint = new LightingColorFilter(0xFF3A8A9A, 0x00206070);
            flashTint = new LightingColorFilter(0xFFFFFFFF, 0x807060);
        }
        java.util.Random r = new java.util.Random(4);
        for (int i = 0; i < STREAKS; i++) {
            streakX[i] = r.nextFloat() * w;
            streakY[i] = r.nextFloat() * h;
            streakL[i] = 0.3f + r.nextFloat() * 0.7f;
        }
    }

    /** Flips a bow-right sprite to face left, optionally dimmed for distance. */
    private static Bitmap mirror(Bitmap src, int dimMul) {
        Bitmap b = Bitmap.createBitmap(src.getWidth(), src.getHeight(), Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        Matrix m = new Matrix();
        m.setScale(-1f, 1f);
        m.postTranslate(src.getWidth(), 0);
        Paint f = new Paint(Paint.FILTER_BITMAP_FLAG);
        if (dimMul != 0) {
            f.setColorFilter(new LightingColorFilter(dimMul, 0x00080A12));
        }
        c.drawBitmap(src, m, f);
        return b;
    }

    @Override
    void release() {
        back = null;
        shipBmp = null;
        decoyBmp = null;

        picketBmp = null;
        flagBmp = null;
        moonBmp = null;
        fighterBmp = null;
        missileBmp = null;
    }

    @Override
    void enter(float prog) {
        this.prog = prog;
        charge = Math.min(99f, prog / 0.95f * 100f);
        chargeSaid = (int) (charge / 25f);
        shotNext = 0;
        while (shotNext < SHOT_AT.length && SHOT_AT[shotNext] < prog) {
            shotNext++;
        }
        decoysSaid = prog > DECOY_AT + 0.03f;
        decoyNext = 0;
        for (int i = 0; i < DECOYS; i++) {
            decoyDeadAt[i] = prog > DECOY_END ? -100 : 1e9;
        }
        pieceA = 0;
        pieceB = g.choice(5, 1) == 1 && prog > 0.80f ? 1 : 0;
        pieceBAt = g.now() - 20;
        picketsDown = g.choice(5, 0) == 1;
        callbackSaid = prog > 0.32f;
        hotSaid = prog > 0.07f;
        ambientAt = g.now() + 3;
        exitK = 0;
        wasPlay = false;
        kills = 0;
        combo = 0;
        finaleSaid = prog > FINALE + 0.01f;
        nextWaveAt = g.now() + 1.0;
        nextVolleyAt = g.now() + 11;
        waveLeft = 0;
        volleyLeft = 0;
        for (int i = 0; i < FN; i++) {
            fOn[i] = 0;
        }
        for (int i = 0; i < MN; i++) {
            mOn[i] = false;
        }
        for (int i = 0; i < TB; i++) {
            tbOn[i] = false;
        }
        for (int i = 0; i < EB; i++) {
            ebOn[i] = false;
        }
        for (int i = 0; i < FIRES; i++) {
            fireAt[i] = -100;
        }
    }

    /* ================================================================ simulation ===== */

    @Override
    void step(float dt, float prog) {
        this.prog = prog;
        double now = g.now();
        float speed = g.boatSpeed();
        float d = g.drive();
        push += (d - push) * Math.min(1f, dt * (d > push ? 7f : 2f));
        lastDrive = d;
        boolean play = g.inPlay();
        if (play && !wasPlay) {
            // A wave is already coming in when the doors open (round 2: the first 6 s showed nothing).
            nextWaveAt = now + 0.2;
            nextVolleyAt = now + 6.5;
        }
        wasPlay = play;
        worldPx += speed * 70f * u * dt * (1f + 6f * exitK);
        spin += dt * (40f + 400f * charge / 100f + 120f * push);
        pulse = Math.max(0f, pulse - dt * 1.5f);
        if (prog >= 0.92f && charge < 100f) {
            // Wedge overrides the safety for the last stretch.
            charge = Math.min(100f, charge + dt * 2.5f);
        }
        int quarter = (int) (charge / 25f);
        if (quarter > chargeSaid && quarter <= 3 && g.inPlay()) {
            chargeSaid = quarter;
            g.say(quarter == 1 ? StarshipLines.EV_A : quarter == 2 ? StarshipLines.EV_B : StarshipLines.EV_C,
                    StarshipGame.PR_EVENT);
        } else if (quarter > chargeSaid) {
            chargeSaid = quarter;
        }
        // Callbacks to the earlier chapters' choices.
        if (!hotSaid && prog >= 0.07f && g.inPlay()) {
            hotSaid = true;
            if (g.choice(1, 0) == 1) {
                g.say(StarshipLines.HOT_CALLBACK, StarshipGame.PR_BEAT, 0);
            }
        }
        if (!callbackSaid && prog >= 0.32f && g.inPlay()) {
            callbackSaid = true;
            if (g.choice(0, 0) == 1) {
                g.say(StarshipLines.TRENCH_CALLBACK, StarshipGame.PR_BEAT, 0);
            }
        }
        // Decoys: the fleet wastes its fire on them.
        if (prog >= DECOY_AT && prog < DECOY_END) {
            if (!decoysSaid && prog >= DECOY_AT + 0.025f && g.inPlay()) {
                decoysSaid = true;
                g.say(StarshipLines.EV_D, StarshipGame.PR_EVENT);
            }
            float span = (DECOY_END - DECOY_AT - 0.04f) / DECOYS;
            while (decoyNext < DECOYS && prog >= DECOY_AT + 0.04f + span * (decoyNext + 1)) {
                decoyDeadAt[decoyNext] = now;
                decoyNext++;
            }
        }
        // Ambient fire from the fleet: harmless, at the shield or a decoy.
        if (now > ambientAt) {
            ambientAt = now + 1.6 + rnd.nextFloat() * 1.8;
            ambientShot = now;
            ambientTarget = -1;
            if (prog >= DECOY_AT && prog < DECOY_END) {
                int alive = 0;
                for (int i = 0; i < DECOYS; i++) {
                    if (decoyDeadAt[i] > now) {
                        alive++;
                    }
                }
                if (alive > 0) {
                    int pick = rnd.nextInt(alive);
                    for (int i = 0; i < DECOYS; i++) {
                        if (decoyDeadAt[i] > now && pick-- == 0) {
                            ambientTarget = i;
                            break;
                        }
                    }
                }
            }
            shooter = live(flagIn() && rnd.nextInt(3) == 0 ? 3 : rnd.nextInt(3));
        }
        // Broadsides.
        if (shotNext < SHOT_AT.length && prog >= SHOT_AT[shotNext]) {
            if (g.startEvent(EV_BROADSIDE, "BROADSIDE CHARGING", 8f, 0.6f, StarshipGame.EV_AVG, 0,
                    StarshipLines.WARN, StarshipLines.OK, StarshipLines.FAIL)) {
                shotNext++;
                resolvedBy = flagIn() && shotNext % 2 == 0 ? 3 : 1 + shotNext % 2;
            } else if (!g.decisionActive() && !g.eventActive()) {
                shotNext++;
            }
        }
        if (now < smokeUntil && rnd.nextFloat() < dt * 8f) {
            g.fx.spawn(shipX + (rnd.nextFloat() - 0.3f) * shipW * 0.4f, shipY - shipH * 0.2f,
                    -40 * u - rnd.nextFloat() * 80 * u, -60 * u - rnd.nextFloat() * 60 * u, 1.4f, 7 * u, 0x80606060, false);
        }
        if (!finaleSaid && prog >= FINALE && play) {
            finaleSaid = true;
            g.pop("EVERYTHING THEY'VE GOT!", w * 0.55f, popY(h * 0.30f), 0xFFFF8A3D, 40f);
            nextWaveAt = Math.min(nextWaveAt, now + 1.0);
        }
        stepWaves(dt, now, play);
        stepFighters(dt, now, play);
        stepMissiles(dt, now, play);
        stepTurret(dt, now);
        stepEnemyBolts(dt, now);
    }

    private float popY(float y) {
        return Math.max(y, g.bandHeight() + 190f * u);
    }

    /* ================================================================ fighters and missiles ===== */

    private boolean quiet(double now) {
        // No new attackers over a decision panel, the ram, or the jump itself.
        return g.decisionActive() || (pieceA == 1 && now - pieceAAt < 3) || exitK > 0 || prog > 0.985f;
    }

    private void stepWaves(float dt, double now, boolean play) {
        if (!play || quiet(now)) {
            if (nextWaveAt < now + 1.5) {
                nextWaveAt = now + 1.5;
            }
            if (nextVolleyAt < now + 3) {
                nextVolleyAt = now + 3;
            }
            return;
        }
        boolean finale = prog >= FINALE;
        int ng = Math.min(2, g.ng());
        if (waveLeft == 0 && now >= nextWaveAt) {
            waveLeft = Math.min(5, (prog < 0.3f ? 3 : 4) + (finale ? 1 : 0) + (ng > 0 ? 1 : 0));
            waveSpawnAt = now;
            nextWaveAt = now + (finale ? 5.0 : lerp(8f, 5.5f, prog) + rnd.nextFloat() * 1.5);
        }
        if (waveLeft > 0 && now >= waveSpawnAt) {
            if (spawnFighter()) {
                waveLeft--;
            } else {
                waveLeft = 0;
            }
            waveSpawnAt = now + 0.35 + rnd.nextFloat() * 0.25;
        }
        boolean broadside = g.eventId() == EV_BROADSIDE;
        if (volleyLeft == 0 && now >= nextVolleyAt && !broadside) {
            volleyLeft = Math.min(MN, (prog < 0.4f ? 2 : 3) + (ng > 0 ? 1 : 0));
            volleySpawnAt = now;
            volleyFrom = live(flagIn() && rnd.nextInt(3) == 0 ? 3 : rnd.nextInt(3));
            nextVolleyAt = now + (finale ? 8.0 : lerp(14f, 9.5f, prog) + rnd.nextFloat() * 2.5);
            g.pop("MISSILES!", enemyX(volleyFrom), popY(enemyY(volleyFrom) - 70f * u), 0xFFFF5A40, 42f);
            g.sayAction(StarshipLines.BIG_HIT, 26);
        }
        if (volleyLeft > 0 && now >= volleySpawnAt) {
            if (spawnMissile(volleyFrom)) {
                volleyLeft--;
            } else {
                volleyLeft = 0;
            }
            volleySpawnAt = now + 0.45;
        }
    }

    private boolean spawnFighter() {
        for (int i = 0; i < FN; i++) {
            if (fOn[i] != 0) {
                continue;
            }
            fOn[i] = 1;
            fX[i] = w + fighterBmp.getWidth() * 0.45f;
            fAmp[i] = (50f + rnd.nextFloat() * 60f) * u;
            // Kept clear of the top panels and the bottom edge, weave included.
            float top = g.bandHeight() + 200f * u + fAmp[i];
            float bot = h - 90f * u - fAmp[i];
            fBaseY[i] = top + rnd.nextFloat() * Math.max(0f, bot - top);
            fY[i] = fBaseY[i];
            fPh[i] = rnd.nextFloat() * 6.28f;
            fSpeed[i] = (400f + rnd.nextFloat() * 110f) * u * (prog >= FINALE ? 1.12f : 1f);
            fStrafeX[i] = shipX + shipW * 0.66f + rnd.nextFloat() * 280f * u;
            fHp[i] = g.ng() > 0 ? 1.05f : 0.8f;
            fAge[i] = 0;
            fHitAt[i] = -10;
            fVx[i] = -fSpeed[i];
            fVy[i] = 0;
            return true;
        }
        return false;
    }

    private void stepFighters(float dt, double now, boolean play) {
        for (int i = 0; i < FN; i++) {
            if (fOn[i] == 0) {
                continue;
            }
            fAge[i] += dt;
            if (fOn[i] == 1) {
                float wv = 2.2f;
                fVx[i] = -fSpeed[i];
                fVy[i] = (float) Math.cos(fAge[i] * wv + fPh[i]) * fAmp[i] * wv;
                fX[i] += fVx[i] * dt;
                fY[i] = fBaseY[i] + (float) Math.sin(fAge[i] * wv + fPh[i]) * fAmp[i];
                if (fX[i] <= fStrafeX[i]) {
                    // Strafing run: one shot at the shield, then break away.
                    fOn[i] = 2;
                    fAge[i] = 0;
                    if (play) {
                        fireRed(fX[i] - fighterBmp.getWidth() * 0.45f, fY[i], rnd.nextFloat() < 0.6f);
                    }
                    fVy[i] = (fY[i] < shipY ? -1f : 1f) * (240f + rnd.nextFloat() * 120f) * u;
                }
            } else {
                if (fOn[i] == 2) {
                    // Turning: the dive flattens and the fighter swings back toward the fleet.
                    float k = clamp01(fAge[i] / 0.9f);
                    fVx[i] = lerp(-fSpeed[i] * 0.6f, fSpeed[i] * 0.9f, k);
                    if (k >= 1f) {
                        fOn[i] = 3;
                    }
                }
                fX[i] += fVx[i] * dt;
                fY[i] += fVy[i] * dt;
                if (fX[i] > w + 200f * u || fY[i] < -200f * u || fY[i] > h + 200f * u) {
                    fOn[i] = 0;
                }
            }
        }
    }

    private boolean spawnMissile(int from) {
        for (int i = 0; i < MN; i++) {
            if (mOn[i]) {
                continue;
            }
            mOn[i] = true;
            mX0[i] = enemyX(from);
            mY0[i] = enemyY(from);
            mX1[i] = shipX + shipW * (0.20f + rnd.nextFloat() * 0.25f);
            mY1[i] = shipY + (rnd.nextFloat() - 0.5f) * shipH * 0.5f;
            float up = (rnd.nextBoolean() ? -1f : 1f) * (120f + rnd.nextFloat() * 160f) * u;
            mCx[i] = (mX0[i] + mX1[i]) * 0.5f + 80f * u;
            mCy[i] = Math.max(g.bandHeight() + 220f * u, Math.min(h - 60f * u, (mY0[i] + mY1[i]) * 0.5f + up));
            mT[i] = 0;
            mDur[i] = (prog >= FINALE ? 3.6f : 4.4f) - 0.3f * Math.min(2, g.ng());
            mHp[i] = 0.55f;
            mX[i] = mX0[i];
            mY[i] = mY0[i];
            g.flash(mX0[i], mY0[i], 50f * u, 0.18f, 0xFFFFB060);
            return true;
        }
        return false;
    }

    private void stepMissiles(float dt, double now, boolean play) {
        for (int i = 0; i < MN; i++) {
            if (!mOn[i]) {
                continue;
            }
            mT[i] += dt / mDur[i];
            // A slow start, then it accelerates in.
            float t = Math.min(1f, mT[i]);
            float e = t * t * (1.6f - 0.6f * t);
            float a = 1f - e;
            float x = a * a * mX0[i] + 2 * a * e * mCx[i] + e * e * mX1[i];
            float y = a * a * mY0[i] + 2 * a * e * mCy[i] + e * e * mY1[i];
            mAng[i] = (float) Math.toDegrees(Math.atan2(y - mY[i], x - mX[i]));
            mX[i] = x;
            mY[i] = y;
            if (rnd.nextFloat() < dt * 22f) {
                double r = Math.toRadians(mAng[i]);
                g.fx.spawn(x - (float) Math.cos(r) * 95f * u, y - (float) Math.sin(r) * 95f * u,
                        (rnd.nextFloat() - 0.5f) * 30f * u, -20f * u, 0.9f, (10f + rnd.nextFloat() * 6f) * u,
                        0x70A0A0A8, false);
            }
            if (mT[i] >= 1f) {
                mOn[i] = false;
                if (play) {
                    hullHitAt = now;
                    smokeUntil = Math.max(smokeUntil, now + 4);
                    g.boom(x, y, 70f * u, 0xFF4A5560);
                    g.damage(1.5f);
                    g.shake.kick(14f * u);
                    g.hitStop = Math.max(g.hitStop, 0.08f);
                    g.pop("MISSILE HIT!", x, popY(y - 110f * u), 0xFFF0655D, 36f);
                }
            }
        }
    }

    private void fireRed(float x0, float y0, boolean hit) {
        int b = ebNext;
        ebNext = (ebNext + 1) % EB;
        ebOn[b] = true;
        ebHit[b] = hit;
        ebAge[b] = 0;
        ebX0[b] = x0;
        ebY0[b] = y0;
        ebX1[b] = shipX + shipW * (0.15f + rnd.nextFloat() * 0.35f);
        ebY1[b] = shipY + (rnd.nextFloat() - 0.5f) * shipH * 0.7f;
    }

    private void stepEnemyBolts(float dt, double now) {
        for (int b = 0; b < EB; b++) {
            if (!ebOn[b]) {
                continue;
            }
            ebAge[b] += dt;
            if (ebAge[b] < 0.22f) {
                continue;
            }
            ebOn[b] = false;
            g.sparks(ebX1[b], ebY1[b], 6, 260f * u, ebHit[b] ? 0xFFFF7A50 : 0xFF9FE8F8);
            if (ebHit[b]) {
                g.damage(0.2f);
                hullHitAt = Math.max(hullHitAt, now - 0.6);
                if (now - hitPopAt > 2.0) {
                    hitPopAt = now;
                    g.pop("STRAFED!", ebX1[b], popY(ebY1[b] - 80f * u), 0xFFF0655D, 26f);
                }
            }
        }
    }

    /* ================================================================ the turret ===== */

    @Override
    void onFire(float k) {
        if (!g.inPlay() || exitK > 0) {
            return;
        }
        double now = g.now();
        float kk = Math.min(2f, k);
        muzzleAt = now;
        muzzleK = kk;
        g.shake.kick((2f + 2.5f * kk) * u);
        int t = pickTarget(-1);
        fireTurret(t, kk);
        if (kk >= 1.2f) {
            fireTurret(pickTarget(t), kk * 0.7f);
        }
    }

    /** Missiles first (the one closest to hitting us), then the nearest fighter, then a cruiser. */
    private int pickTarget(int skip) {
        int best = -1;
        float bestScore = -1e9f;
        for (int i = 0; i < MN; i++) {
            if (!mOn[i] || T_MISSILE + i == skip || mT[i] < 0.16f || mT[i] > 0.97f
                    || pending(T_MISSILE + i) >= mHp[i]) {
                continue;
            }
            float score = 2000f + mT[i] * 1000f;
            if (score > bestScore) {
                bestScore = score;
                best = T_MISSILE + i;
            }
        }
        for (int i = 0; i < FN; i++) {
            if (fOn[i] == 0 || T_FIGHTER + i == skip || (fOn[i] == 1 && fX[i] > w * 0.80f)
                    || fX[i] > w - 30f * u || fX[i] < 0 || pending(T_FIGHTER + i) >= fHp[i]) {
                continue;
            }
            float score = 1000f - Math.abs(fX[i] - shipX) * 0.3f + (fOn[i] == 1 ? 100f : 0f);
            if (score > bestScore) {
                bestScore = score;
                best = T_FIGHTER + i;
            }
        }
        if (best >= 0) {
            return best;
        }
        // Nothing in the air: hit a cruiser and leave it burning.
        cruiserNext = (cruiserNext + 1) % (flagIn() ? 4 : 3);
        return T_SHIP + cruiserNext;
    }

    private float pending(int t) {
        float sum = 0;
        for (int b = 0; b < TB; b++) {
            if (tbOn[b] && tbT[b] == t) {
                sum += tbK[b];
            }
        }
        return sum;
    }

    private void fireTurret(int t, float k) {
        int i = -1;
        for (int j = 0; j < TB; j++) {
            if (!tbOn[j]) {
                i = j;
                break;
            }
        }
        if (i < 0) {
            i = tbNext;
            tbNext = (tbNext + 1) % TB;
        }
        float ox = shipX + shipW * 0.12f;
        float oy = shipY - shipH * 0.32f;
        tbOn[i] = true;
        tbT[i] = t;
        tbK[i] = k;
        tbAge[i] = 0;
        tbX[i] = ox;
        tbY[i] = oy;
        tbDx[i] = 0;
        tbDy[i] = 0;
        if (t >= T_SHIP) {
            int e = t - T_SHIP;
            if (e == 3) {
                tbDx[i] = flagBmp.getWidth() * (0.10f + rnd.nextFloat() * 0.6f);
                tbDy[i] = flagBmp.getHeight() * (rnd.nextFloat() * 0.2f - 0.1f);
            } else {
                tbDx[i] = cruiserW[e] * (0.10f + rnd.nextFloat() * 0.6f);
                tbDy[i] = (rnd.nextFloat() - 0.5f) * 30f * u;
            }
        }
        float[] tgt = target(i);
        float dx = tgt[0] - ox;
        float dy = tgt[1] - oy;
        float len = (float) Math.max(1, Math.sqrt(dx * dx + dy * dy));
        float v = 2800f * u;
        tbVx[i] = dx / len * v;
        tbVy[i] = dy / len * v;
        g.flash(ox, oy, (44f + 22f * k) * u, 0.14f, 0xFFFFE6A0);
    }

    private final float[] tgtXY = new float[2];

    /** Where turret bolt {@code i} is headed now; NaN-free, and alive-or-not is checked by the caller. */
    private float[] target(int i) {
        int t = tbT[i];
        if (t >= T_SHIP) {
            int e = t - T_SHIP;
            tgtXY[0] = enemyX(e) + tbDx[i];
            tgtXY[1] = enemyY(e) + tbDy[i];
        } else if (t >= T_FIGHTER) {
            tgtXY[0] = fX[t - T_FIGHTER];
            tgtXY[1] = fY[t - T_FIGHTER];
        } else {
            tgtXY[0] = mX[t - T_MISSILE];
            tgtXY[1] = mY[t - T_MISSILE];
        }
        return tgtXY;
    }

    private boolean alive(int t) {
        if (t >= T_SHIP) {
            return t - T_SHIP != 3 || flagIn();
        }
        if (t >= T_FIGHTER) {
            return fOn[t - T_FIGHTER] != 0;
        }
        return t >= 0 && mOn[t - T_MISSILE];
    }

    private void stepTurret(float dt, double now) {
        float v = 2800f * u;
        for (int i = 0; i < TB; i++) {
            if (!tbOn[i]) {
                continue;
            }
            tbAge[i] += dt;
            int t = tbT[i];
            if (t < 0 || !alive(t)) {
                tbT[i] = -1;
                tbX[i] += tbVx[i] * dt;
                tbY[i] += tbVy[i] * dt;
                if (tbAge[i] > 0.6f || tbX[i] > w + 40f * u || tbY[i] < -40f * u || tbY[i] > h + 40f * u) {
                    tbOn[i] = false;
                }
                continue;
            }
            float[] tgt = target(i);
            float dx = tgt[0] - tbX[i];
            float dy = tgt[1] - tbY[i];
            float dist = (float) Math.sqrt(dx * dx + dy * dy);
            if (dist <= v * dt + 16f * u) {
                tbOn[i] = false;
                impact(t, tbK[i], tgt[0], tgt[1], now);
                continue;
            }
            tbVx[i] = dx / dist * v;
            tbVy[i] = dy / dist * v;
            tbX[i] += tbVx[i] * dt;
            tbY[i] += tbVy[i] * dt;
        }
    }

    private void impact(int t, float k, float x, float y, double now) {
        if (t >= T_SHIP) {
            // A cruiser hit: sparks, and a fire that burns on its hull for a while.
            int f = fireNext;
            fireNext = (fireNext + 1) % FIRES;
            fireT[f] = t - T_SHIP;
            fireDx[f] = x - enemyX(t - T_SHIP);
            fireDy[f] = y - enemyY(t - T_SHIP);
            fireAt[f] = now;
            g.flash(x, y, (60f + 30f * k) * u, 0.25f, 0xFFFFE0A0);
            g.sparks(x, y, 10, 380f * u, 0xFFFFB060);
            g.addScore(5, -1, 0);
            return;
        }
        boolean missile = t < T_FIGHTER;
        int i = missile ? t - T_MISSILE : t - T_FIGHTER;
        float pyy = popY(y - 110f * u);
        if (missile) {
            mHp[i] -= k;
            if (mHp[i] > 0) {
                g.sparks(x, y, 6, 260f * u, 0xFFFFE0A0);
                return;
            }
            mOn[i] = false;
            g.boom(x, y, 72f * u, 0xFF8A8A90);
            g.addScore(20, -1, 0);
            g.pop(MISSILE_WORDS[rnd.nextInt(MISSILE_WORDS.length)], x, pyy, 0xFFBFF8FF, 30f);
        } else {
            fHp[i] -= k;
            fHitAt[i] = now;
            if (fHp[i] > 0) {
                g.sparks(x, y, 8, 300f * u, 0xFFFFB060);
                g.pop("SCORCHED", x, pyy, 0xFFFFC890, 24f);
                return;
            }
            fOn[i] = 0;
            g.boom(x, y, 100f * u, 0xFF6A3A2A);
            for (int j = 0; j < 7; j++) {
                g.debris(x, y, fVx[i] * 0.4f + (rnd.nextFloat() - 0.5f) * 600f * u,
                        fVy[i] * 0.4f - rnd.nextFloat() * 360f * u, (8f + rnd.nextFloat() * 9f) * u,
                        j % 2 == 0 ? 0xFF8A2A1A : 0xFF3A1A14);
            }
            g.addScore(30, -1, 0);
            g.pop(KILL_WORDS[rnd.nextInt(KILL_WORDS.length)], x, pyy, 0xFFFFA040, 32f);
            if (rnd.nextInt(3) == 0) {
                g.sayAction(StarshipLines.HIT, 16);
            }
        }
        kills++;
        combo = now - lastKillAt < 4.5 ? combo + 1 : 1;
        lastKillAt = now;
        g.hitStop = Math.max(g.hitStop, 0.05f);
        g.shake.kick(5f * u);
        if (combo >= 2) {
            g.pop(CHAIN[Math.min(combo, CHAIN.length - 1)], x, pyy + 46f * u, 0xFF7CF29A, 28f);
            g.addScore(Math.min(50, 10 * combo), -1, 0);
        }
    }

    private boolean flagIn() {
        return prog >= FLAG_AT;
    }

    /** The far cruiser leaves when the flagship arrives; anything aimed at it goes to the flagship. */
    private boolean farIn() {
        return true;
    }

    private int live(int target) {
        return target == 0 && !farIn() ? 3 : target;
    }

    @Override
    void onStroke(double watts, double k) {
        double expected = 0.95 * StarshipGame.DURATION[5] * Math.max(12.0, g.profile.typicalRate()) / 60.0;
        float add = (float) (100.0 * Math.max(0.0, Math.min(1.6, k)) / expected);
        float cap = prog >= 0.92f ? 100f : 99f;
        if (charge >= 99f && prog < 0.92f && g.inPlay()) {
            overchargeAt = g.now();
            g.addScore(10, shipX, shipY - shipH * 0.8f);
        }
        charge = Math.min(cap, charge + add);
        pulse = 1f;
    }

    @Override
    void onEvent(int id, boolean ok) {
        if (id != EV_BROADSIDE) {
            return;
        }
        resolvedAt = g.now();
        resolvedOk = ok;
        if (ok) {
            g.addScore(100, enemyX(resolvedBy), enemyY(resolvedBy) - 80 * u);
            g.shake.kick(6 * u);
        } else {
            hullHitAt = g.now();
            smokeUntil = g.now() + 6;
            g.damage(5f);
            g.shake.kick(18 * u);
            g.hitStop = 0.12f;
            g.addScore(10, shipX, shipY - shipH);
        }
    }

    @Override
    void onDecision(int i, boolean bold) {
        if (i == 0) {
            pieceA = bold ? 1 : 2;
            pieceAAt = g.now();
            if (bold) {
                picketsDown = true;
                g.shake.kick(14 * u);
            }
        } else {
            pieceB = bold ? 1 : 2;
            pieceBAt = g.now();
            if (bold) {
                g.shake.kick(10 * u);
            }
        }
    }

    /* ================================================================ positions ===== */

    /** 0 far cruiser, 1 mid cruiser, 2 near cruiser, 3 the flagship: the bow, where guns fire from. */
    private float enemyX(int i) {
        switch (i) {
            case 0:
                return farX() + 4 * u;
            case 1:
                return midX() + 6 * u;
            case 2:
                return nearX() + 8 * u;
            default:
                return flagX() + flagBmp.getWidth() * 0.02f;
        }
    }

    private float enemyY(int i) {
        switch (i) {
            case 0:
                return farY() + farH * 0.5f;
            case 1:
                return midY() + midH * 0.5f;
            case 2:
                return nearY() + nearH * 0.5f;
            default:
                return flagY() + flagBmp.getHeight() * 0.595f;
        }
    }

    private float bob(double now, float seed, float amp) {
        return (float) Math.sin(now * 0.6 + seed) * amp * u;
    }

    private float farX() {
        return w * 0.70f;
    }

    private float farY() {
        return h * 0.30f;
    }

    private float midX() {
        return w * 0.66f;
    }

    private float midY() {
        return h * 0.50f;
    }

    private float nearX() {
        return w * 0.78f;
    }

    private float nearY() {
        return h * 0.70f;
    }

    private float flagX() {
        float in = smooth((prog - FLAG_AT) / 0.03f);
        float drag = pieceB == 1 ? 120 * u * smooth((float) ((g.now() - pieceBAt) / 20.0)) : 0;
        return lerp(w * 1.05f, w * 0.52f, in) - drag + recoil(3);
    }

    private float flagY() {
        return h * 0.02f + bob(g.now(), 4f, 5);
    }

    /** A shooter thrown back when its own beam is reflected into it. */
    private float recoil(int i) {
        double t = g.now() - resolvedAt;
        if (!resolvedOk || resolvedBy != i || t < 0.45 || t > 1.6) {
            return 0;
        }
        float k = (float) ((t - 0.45) / 1.15);
        return 40 * u * (1f - k) * (float) Math.sin(k * 9);
    }

    /* ================================================================ drawing ===== */

    @Override
    void draw(Canvas c) {
        double now = g.now();
        c.drawBitmap(back, 0, 0, bp);
        drawStreaks(c);
        c.save();
        c.translate(g.shake.dx * 0.5f, g.shake.dy * 0.5f);
        // The fleet, far to near.
        if (flagIn()) {
            drawFlagship(c, now);
        }
        boolean pickets = pieceA == 0 ? g.choice(5, 0) < 0 : now - pieceAAt < (pieceA == 1 ? 3.0 : 7.0);
        if (prog > 0.31f && pickets) {
            drawPickets(c, now);
        }
        drawFires(c, now);
        c.restore();

        c.save();
        c.translate(g.shake.dx, g.shake.dy);
        if (prog >= DECOY_AT && prog < DECOY_END + 0.02f) {
            drawDecoys(c, now);
        }
        drawMissiles(c, now);
        drawShip(c, now);
        drawFighters(c, now);
        drawShots(c);
        drawAmbient(c, now);
        drawBroadside(c, now);
        if (pieceA == 2 && now - pieceAAt < 22) {
            drawMoon(c, now);
        }
        if (pieceB == 1) {
            drawTether(c, now);
        }
        c.restore();
    }

    private void drawStreaks(Canvas c) {
        int n = 0;
        float travel = (float) worldPx;
        float len = (30 + 60 * push + 900 * exitK) * u;
        for (int i = 0; i < STREAKS; i++) {
            float par = streakL[i];
            float x = streakX[i] - (travel * par) % (w + 200 * u);
            if (x < -100 * u) {
                x += w + 200 * u;
            }
            streakBuf[n++] = x;
            streakBuf[n++] = streakY[i];
            streakBuf[n++] = x + len * par;
            streakBuf[n++] = streakY[i];
        }
        sp.setColor(0x80C8D4F0);
        sp.setStrokeWidth(2 * u);
        c.drawLines(streakBuf, 0, n, sp);
    }


    private void drawFlagship(Canvas c, double now) {
        float x = flagX();
        float y = flagY();
        float fw = flagBmp.getWidth();
        float fh = flagBmp.getHeight();
        float arrive = (float) ((prog - FLAG_AT) / 0.03f);
        if (arrive < 1.4f) {
            // It arrives in a flash of white light.
            float a = clamp01(1.4f - arrive);
            Fx.glow(c, x + fw * 0.5f, y + fh * 0.6f, fw * 0.7f, ((int) (230 * a) << 24) | 0xF4ECFF);
        }
        c.drawBitmap(flagBmp, x, y, bp);
        // The choir: lights along the belly brighten in a wave, like singing.
        boolean speaking = g.speaker() == StarshipLines.WHO_CHOIR;
        for (int i = 0; i < 6; i++) {
            float lx = x + fw * (0.12f + i * 0.15f);
            float ly = y + fh * 0.66f;
            float s = 0.5f + 0.5f * (float) Math.sin(now * (speaking ? 9 : 3) - i * 0.9);
            Fx.glow(c, lx, ly, (24 + 30 * s) * u, ((int) (110 + 110 * s) << 24) | (speaking ? 0xFFF4D0 : 0xE8D8FF));
        }
    }

    private void drawPickets(Canvas c, double now) {
        // A column of small Varrak pickets across the lane ahead.
        float pw = picketBmp.getWidth();
        float ph = picketBmp.getHeight();
        float in = smooth((prog - 0.31f) / 0.03f);
        float x0 = lerp(w + 50 * u, w * 0.52f, in);
        double t = now - pieceAAt;
        if (pieceA == 2) {
            // You slipped behind the moon; they sweep on past, looking the wrong way.
            x0 += smooth((float) (t / 7.0)) * w * 0.6f;
        }
        for (int i = 0; i < PICKETS; i++) {
            float x = x0 + (i % 2) * 60 * u;
            float y = h * (0.22f + i * 0.19f) + bob(now, i * 1.7f, 8);
            if (picketsDown && pieceA == 1) {
                // Rammed: each one bursts as the ship goes through.
                double at = 0.5 + i * 0.25;
                if (t > at) {
                    float f = (float) ((t - at) / 0.8);
                    if (f < 1f) {
                        Fx.glow(c, x + pw * 0.5f, y + ph * 0.5f, (60 + 160 * f) * u, ((int) (240 * (1 - f)) << 24) | 0xFFC070);
                    }
                    continue;
                }
            }
            c.drawBitmap(picketBmp, x, y, bp);
        }
    }

    private void drawDecoys(Canvas c, double now) {
        float dw = decoyBmp.getWidth();
        float dh = decoyBmp.getHeight();
        float in = smooth((prog - DECOY_AT) / 0.01f);
        bp.setColorFilter(holoTint);
        for (int i = 0; i < DECOYS; i++) {
            double dead = now - decoyDeadAt[i];
            if (dead > 0.6) {
                continue;
            }
            float flick = dead > 0 ? ((int) (dead * 20) % 2 == 0 ? 1f : 0.2f) : 0.85f + 0.15f * (float) Math.sin(now * 7 + i);
            float x = w * decoyX[i] + bob(now, i, 14) - dw / 2f;
            float y = h * decoyY[i] + bob(now, i * 2.3f, 10) - dh / 2f;
            bp.setAlpha((int) (170 * in * flick));
            c.drawBitmap(decoyBmp, x, y, bp);
        }
        bp.setAlpha(255);
        bp.setColorFilter(null);
    }

    private void drawShip(Canvas c, double now) {
        float dash = 0;
        if (pieceA == 1) {
            double t = now - pieceAAt;
            if (t < 2.8) {
                float k = (float) (t / 2.8);
                dash = (float) Math.sin(k * Math.PI);
            }
        }
        float lunge = 46 * u * push;
        shipX = w * 0.27f + lunge + dash * 560 * u + exitK * exitK * w * 1.2f;
        shipY = h * 0.60f + (float) Math.sin(now * 0.8) * 8 * u;
        float left = shipX - shipW / 2f;
        float top = shipY - shipH / 2f;
        float stretch = 1f + 2.5f * exitK * exitK;
        c.save();
        c.translate(left, top);
        c.rotate(-1.8f * push - 2f * dash, shipW * 0.5f, shipH * 0.5f);
        c.scale(stretch, 1f, shipW * 0.5f, shipH * 0.5f);
        // Flames.
        float thrust = (30f + 150f * push * Math.min(1.3f, Math.max(0.5f, g.powerK)) + 300f * dash) * u;
        for (int i = 0; i < 3; i++) {
            flame(c, shipW * StarshipArt.SIDE_NOZZLE_X, shipH * StarshipArt.SIDE_NOZZLE_Y[i], thrust, 17 * u,
                    0xC0FF8A30, 0xF0FFE6A0);
        }
        // The jump ring: the far half behind the hull.
        drawRing(c, false);
        c.drawBitmap(shipBmp, 0, 0, bp);
        drawRing(c, true);
        // Turret muzzle flash on the drive.
        float tx = shipW * 0.62f;
        float ty = shipH * 0.18f;
        if (now - muzzleAt < 0.14) {
            Fx.glow(c, tx, ty, (40f + 22f * muzzleK) * u, 0xE0FFE6A0);
        }
        // Hull hit.
        double hit = now - hullHitAt;
        if (hit < 1.0) {
            float f = (float) hit;
            Fx.glow(c, shipW * 0.7f, shipH * 0.4f, (90 + 200 * f) * u, ((int) (240 * (1 - f)) << 24) | 0xFF9040);
        }
        c.restore();
        // The shield: brightens with the live reading while a broadside charges.
        if (g.eventId() == EV_BROADSIDE) {
            float live = clamp01(g.eventLive());
            int a = (int) (60 + 150 * live);
            sp.setColor((a << 24) | (live >= 0.98f ? 0x6FF0FF : 0x3A7AC0));
            sp.setStrokeWidth((3 + 6 * live) * u);
            rf.set(shipX - shipW * 0.62f, shipY - shipH * 1.0f, shipX + shipW * 0.62f, shipY + shipH * 1.0f);
            c.drawOval(rf, sp);
        }
    }

    /** The jump hoop round the hull's waist, filled with light by the charge, beads spinning faster. */
    private void drawRing(Canvas c, boolean front) {
        float rx = shipW * StarshipArt.SIDE_REACTOR_X;
        float ry0 = shipH * StarshipArt.SIDE_REACTOR_Y;
        float ax = 58 * u;
        float ay = shipH * 0.66f;
        boolean full = charge >= 99f;
        // A whole hoop around the hull's waist, so it reads as a ring at any charge: the far half
        // behind the hull, the near half in front. Light fills it from the bottom up both sides.
        rf.set(rx - ax, ry0 - ay, rx + ax, ry0 + ay);
        float start = front ? -90f : 90f;
        sp.setColor(front ? 0xFF4A5868 : 0xFF222C38);
        sp.setStrokeWidth((front ? 18f : 14f) * u);
        c.drawArc(rf, start, 180f, false, sp);
        float span = 180f * Math.min(1f, charge / 100f);
        if (span > 2f) {
            sp.setColor(full ? 0xFFFFFFFF : front ? 0xFF6FF0FF : 0xFF3FA8C0);
            sp.setStrokeWidth((front ? 10f : 8f) * u);
            c.drawArc(rf, front ? 90f - span : 90f, span, false, sp);
        }
        // Beads of light racing round it, faster as the charge climbs.
        p.setStyle(Paint.Style.FILL);
        p.setColor(front ? 0xFFFFFFFF : 0xFF9FD8E8);
        for (int i = 0; i < 3; i++) {
            double a = Math.toRadians(spin + i * 120f);
            if ((Math.cos(a) > 0) != front) {
                continue;
            }
            c.drawCircle(rx + (float) Math.cos(a) * ax, ry0 + (float) Math.sin(a) * ay, (front ? 7f : 5f) * u, p);
        }
        if (front && charge > 50f) {
            // Arcs crackling between the ring and the hull.
            int seed = (int) (g.now() * 14);
            int n = 0;
            int arcs = charge > 75f ? 4 : 2;
            for (int k = 0; k < arcs; k++) {
                float a = hash(seed * 7 + k) * 6.283f;
                float x0 = rx + (float) Math.cos(a) * ax;
                float y0 = ry0 + (float) Math.sin(a) * ay;
                float x2 = rx + (hash(seed * 11 + k) - 0.5f) * shipW * 0.5f;
                float y2 = ry0 + (hash(seed * 13 + k) - 0.5f) * shipH * 0.4f;
                float x1 = (x0 + x2) / 2f + (hash(seed * 17 + k) - 0.5f) * 50 * u;
                float y1 = (y0 + y2) / 2f + (hash(seed * 19 + k) - 0.5f) * 50 * u;
                arcBuf[n++] = x0;
                arcBuf[n++] = y0;
                arcBuf[n++] = x1;
                arcBuf[n++] = y1;
                arcBuf[n++] = x1;
                arcBuf[n++] = y1;
                arcBuf[n++] = x2;
                arcBuf[n++] = y2;
            }
            sp.setColor(0xD0BFF6FF);
            sp.setStrokeWidth(3 * u);
            c.drawLines(arcBuf, 0, n, sp);
        }
        if (front && full) {
            Fx.glow(c, rx, ry0, shipH * (0.9f + 0.2f * pulse), 0x806FF0FF);
        }
    }

    private void drawShots(Canvas c) {
        for (int i = 0; i < TB; i++) {
            if (!tbOn[i]) {
                continue;
            }
            float k = Math.min(2f, tbK[i]);
            float tx = tbX[i] - tbVx[i] * 0.045f;
            float ty = tbY[i] - tbVy[i] * 0.045f;
            sp.setColor(0xD0FFD27A);
            sp.setStrokeWidth((7f + 4f * k) * u);
            c.drawLine(tx, ty, tbX[i], tbY[i], sp);
            sp.setColor(0xFFFFFFF0);
            sp.setStrokeWidth((2.5f + 1.2f * k) * u);
            c.drawLine(tx, ty, tbX[i], tbY[i], sp);
            Fx.glow(c, tbX[i], tbY[i], (26f + 12f * k) * u, 0xC0FFD27A);
        }
        for (int b = 0; b < EB; b++) {
            if (!ebOn[b]) {
                continue;
            }
            float f = ebAge[b] / 0.22f;
            float f0 = Math.max(0f, f - 0.35f);
            sp.setColor(0xC0FF4030);
            sp.setStrokeWidth(8f * u);
            c.drawLine(lerp(ebX0[b], ebX1[b], f0), lerp(ebY0[b], ebY1[b], f0), lerp(ebX0[b], ebX1[b], f),
                    lerp(ebY0[b], ebY1[b], f), sp);
        }
    }

    private void drawFighters(Canvas c, double now) {
        float fw = fighterBmp.getWidth();
        float fh = fighterBmp.getHeight();
        p.setStyle(Paint.Style.FILL);
        for (int i = 0; i < FN; i++) {
            if (fOn[i] == 0) {
                continue;
            }
            float x = fX[i];
            float y = fY[i];
            if (x < -fw || x > w + fw) {
                continue;
            }
            boolean right = fVx[i] > 0;
            float ang = (float) -Math.toDegrees(Math.atan2(fVy[i], Math.abs(fVx[i]) + 1f));
            c.save();
            c.translate(x, y);
            if (right) {
                c.scale(-1f, 1f);
            }
            c.rotate(Math.max(-40f, Math.min(40f, ang)));
            // Engine at the tail, pointing back along +x in the sprite's frame.
            Fx.glow(c, fw * 0.47f, 0, 46f * u, 0xC0FF8A40);
            c.save();
            c.scale(-1f, 1f);
            flame(c, -fw * 0.47f, 0, (95f + 40f * (float) Math.sin(now * 30 + i)) * u, 22f * u,
                    0xD0FF6A20, 0xFFFFE8A8);
            c.restore();
            bp.setColorFilter(now - fHitAt[i] < 0.12 ? flashTint : null);
            c.drawBitmap(fighterBmp, -fw * 0.5f, -fh * 0.5f, bp);
            bp.setColorFilter(null);
            p.setColor(0xFFFFE070);
            c.drawCircle(-fw * 0.30f, -fh * 0.08f, 9f * u, p);
            c.restore();
        }
    }

    private void drawMissiles(Canvas c, double now) {
        float mw = missileBmp.getWidth();
        float mh = missileBmp.getHeight();
        boolean blink = (now % 0.24) < 0.12;
        for (int i = 0; i < MN; i++) {
            if (!mOn[i]) {
                continue;
            }
            float x = mX[i];
            float y = mY[i];
            c.save();
            c.translate(x, y);
            // The sprite's nose points left; turn it to the flight path.
            c.rotate(mAng[i] + 180f);
            Fx.glow(c, mw * 0.5f, 0, 40f * u, 0xD0FFA040);
            c.save();
            c.scale(-1f, 1f);
            flame(c, -mw * 0.5f, 0, (80f + 30f * (float) Math.sin(now * 40 + i)) * u, 18f * u, 0xD0FF7A20,
                    0xFFFFF4C0);
            c.restore();
            c.drawBitmap(missileBmp, -mw * 0.5f, -mh * 0.5f, bp);
            c.restore();
            if (mT[i] > 0.45f) {
                // Close: a blinking ring so the rower knows what to shoot first.
                sp.setColor(blink ? 0xFFFF5A40 : 0xB0FFFFFF);
                sp.setStrokeWidth(5f * u);
                c.drawCircle(x, y, 78f * u, sp);
            }
        }
    }

    private void drawFires(Canvas c, double now) {
        for (int f = 0; f < FIRES; f++) {
            double age = now - fireAt[f];
            if (age < 0 || age > 12) {
                continue;
            }
            int e = fireT[f];
            if (e == 3 && !flagIn()) {
                continue;
            }
            float x = enemyX(e) + fireDx[f];
            float y = enemyY(e) + fireDy[f];
            float fade = (float) Math.min(1.0, (12 - age) / 3.0);
            float flick = 0.7f + 0.3f * (float) Math.sin(now * 17 + f * 3.1);
            Fx.glow(c, x, y, (26f + 18f * flick) * u * fade, ((int) (220 * fade) << 24) | 0xFF8A30);
            p.setStyle(Paint.Style.FILL);
            p.setColor(((int) (255 * fade) << 24) | 0xFFE6A0);
            c.drawCircle(x, y, 5f * u * flick, p);
        }
    }

    private void drawAmbient(Canvas c, double now) {
        double age = now - ambientShot;
        if (age < 0 || age > 0.45) {
            return;
        }
        float k = (float) (age / 0.25);
        int s = shooter;
        if (s == 3 && !flagIn()) {
            s = 1;
        }
        float fx = enemyX(s);
        float fy = enemyY(s);
        float tx;
        float ty;
        boolean decoy = ambientTarget >= 0;
        if (decoy) {
            tx = w * decoyX[ambientTarget];
            ty = h * decoyY[ambientTarget];
        } else {
            tx = shipX + shipW * 0.5f;
            ty = shipY - shipH * 0.1f;
        }
        int col = s == 3 ? 0xFFE8D8FF : 0xFFFF4A30;
        if (k < 1f) {
            sp.setColor(col);
            sp.setStrokeWidth(5 * u);
            c.drawLine(lerp(fx, tx, Math.max(0, k - 0.5f)), lerp(fy, ty, Math.max(0, k - 0.5f)),
                    lerp(fx, tx, k), lerp(fy, ty, k), sp);
        } else {
            float f = (float) ((age - 0.25) / 0.2);
            if (decoy) {
                Fx.glow(c, tx, ty, 50 * u, ((int) (200 * (1 - f)) << 24) | 0x60E0F0);
            } else {
                // A ripple on the shield.
                sp.setColor(((int) (200 * (1 - f)) << 24) | 0x6FF0FF);
                sp.setStrokeWidth(4 * u);
                rf.set(shipX - shipW * 0.6f, shipY - shipH * 0.95f, shipX + shipW * 0.6f, shipY + shipH * 0.95f);
                c.drawArc(rf, -40, 80, false, sp);
            }
        }
    }

    private void drawBroadside(Canvas c, double now) {
        int s = resolvedBy;
        if (s == 3 && !flagIn()) {
            s = 1;
        }
        float fx = enemyX(s);
        float fy = enemyY(s);
        float tx = shipX + shipW * 0.6f;
        float ty = shipY;
        if (g.eventId() == EV_BROADSIDE) {
            // Charging: a growing glow at the guns and a dotted aiming line.
            float f = g.eventFrac();
            boolean blink = (now % 0.4) < 0.25;
            Fx.glow(c, fx, fy, (30 + 110 * f) * u, ((int) (150 + 100 * f) << 24) | (s == 3 ? 0xF4ECFF : 0xFF5A30));
            sp.setColor(blink ? 0xC0FF5A30 : 0x60FF5A30);
            sp.setStrokeWidth(2 * u);
            for (int i = 0; i < 12; i++) {
                float a = i / 12f;
                float b = a + 0.04f;
                c.drawLine(lerp(fx, tx, a), lerp(fy, ty, a), lerp(fx, tx, b), lerp(fy, ty, b), sp);
            }
            return;
        }
        double t = now - resolvedAt;
        if (t < 0 || t > 1.2) {
            return;
        }
        int col = s == 3 ? 0xFFF4ECFF : 0xFFFF5A30;
        if (t < 0.45) {
            // The beam lands.
            float k = (float) (t / 0.2);
            float hx = lerp(fx, tx, Math.min(1f, k));
            float hy = lerp(fy, ty, Math.min(1f, k));
            sp.setColor(col);
            sp.setStrokeWidth(22 * u);
            c.drawLine(fx, fy, hx, hy, sp);
            sp.setColor(0xFFFFFFFF);
            sp.setStrokeWidth(7 * u);
            c.drawLine(fx, fy, hx, hy, sp);
            if (k >= 1f) {
                Fx.glow(c, tx, ty, 140 * u, resolvedOk ? 0xE06FF0FF : 0xE0FFB060);
                if (resolvedOk) {
                    sp.setColor(0xFF6FF0FF);
                    sp.setStrokeWidth(9 * u);
                    rf.set(shipX - shipW * 0.62f, shipY - shipH * 1.0f, shipX + shipW * 0.62f, shipY + shipH * 1.0f);
                    c.drawOval(rf, sp);
                }
            }
        } else if (resolvedOk && t < 0.8) {
            // Thrown back at the shooter.
            float k = (float) ((t - 0.45) / 0.2);
            float hx = lerp(tx, fx, Math.min(1f, k));
            float hy = lerp(ty, fy, Math.min(1f, k));
            sp.setColor(0xFF6FF0FF);
            sp.setStrokeWidth(18 * u);
            c.drawLine(tx, ty, hx, hy, sp);
            sp.setColor(0xFFFFFFFF);
            sp.setStrokeWidth(6 * u);
            c.drawLine(tx, ty, hx, hy, sp);
        }
        if (resolvedOk && t > 0.6) {
            float f = (float) ((t - 0.6) / 0.6);
            Fx.glow(c, fx + 40 * u, fy, (80 + 220 * f) * u, ((int) (240 * (1 - f)) << 24) | 0xFFC070);
        }
    }

    private void drawMoon(Canvas c, double now) {
        // The moon swings between you and the fleet; their fire splashes on it.
        double t = now - pieceAAt;
        float in = smooth((float) (t / 3.0)) * smooth((float) ((22 - t) / 3.0));
        float mw = moonBmp.getWidth();
        float x = lerp(w + 40 * u, w * 0.50f, in);
        float y = h * 0.52f - mw / 2f;
        c.drawBitmap(moonBmp, x, y, bp);
        double age = now - ambientShot;
        if (age > 0.1 && age < 0.5 && in > 0.8f) {
            float f = (float) ((age - 0.1) / 0.4);
            Fx.glow(c, x + mw * 0.65f, y + mw * (0.3f + 0.4f * hash((int) (ambientShot * 10))), (40 + 50 * f) * u,
                    ((int) (220 * (1 - f)) << 24) | 0xFFB060);
        }
    }

    private void drawTether(Canvas c, double now) {
        // Bold: a crackling tow-line from the jump ring to the flagship.
        float x0 = shipX - shipW * 0.5f + shipW * StarshipArt.SIDE_REACTOR_X;
        float y0 = shipY - shipH * 0.3f;
        float x1 = flagX() + flagBmp.getWidth() * 0.45f;
        float y1 = flagY() + flagBmp.getHeight() * 0.7f;
        int seed = (int) (now * 18);
        int n = 0;
        float px = x0;
        float py = y0;
        for (int i = 1; i <= 8; i++) {
            float k = i / 8f;
            float qx = lerp(x0, x1, k) + (i < 8 ? (hash(seed * 3 + i) - 0.5f) * 40 * u : 0);
            float qy = lerp(y0, y1, k) + (i < 8 ? (hash(seed * 5 + i) - 0.5f) * 40 * u : 0);
            arcBuf[n++] = px;
            arcBuf[n++] = py;
            arcBuf[n++] = qx;
            arcBuf[n++] = qy;
            px = qx;
            py = qy;
        }
        sp.setColor(0x806FF0FF);
        sp.setStrokeWidth(12 * u);
        c.drawLines(arcBuf, 0, n, sp);
        sp.setColor(0xFFE0FCFF);
        sp.setStrokeWidth(3 * u);
        c.drawLines(arcBuf, 0, n, sp);
        Fx.glow(c, x1, y1, 70 * u, 0xC06FF0FF);
    }

    @Override
    void drawResolve(Canvas c, float t) {
        // The jump: the ship stretches into a line of light and the screen goes white.
        exitK = t;
        charge = 100f;
        float a = clamp01((t - 0.6f) / 0.4f);
        Fx.glow(c, shipX, shipY, (200 + 1400 * t * t) * u, ((int) (230 * clamp01(t * 1.4f)) << 24) | 0xDFFBFF);
        if (pieceB == 1) {
            Fx.glow(c, flagX() + flagBmp.getWidth() * 0.5f, flagY() + flagBmp.getHeight() * 0.6f,
                    (200 + 900 * t * t) * u, ((int) (200 * clamp01(t * 1.4f)) << 24) | 0xDFFBFF);
        }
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
        float pw = 420 * u;
        float ph = 118 * u;
        float l = w - 14 * u - pw;
        float t = g.bandHeight() + 10 * u;
        boolean full = charge >= 99f;
        boolean blink = (now % 0.5) < 0.25;
        g.panel(c, l, t, l + pw, t + ph, 0xF8060C14, full ? 0xFFFFFFFF : 0xFF4FC8E0);
        g.bold(c, "JUMP DRIVE", l + 16 * u, t + 28 * u, 14f, 0xFF9FE8F8, Paint.Align.LEFT);
        int n;
        if (full) {
            n = StarshipGame.putString(chars, 0, blink ? "READY" : "");
        } else {
            n = StarshipGame.putInt(chars, 0, (int) charge);
            chars[n++] = '%';
        }
        g.textPaint.setColor(full ? 0xFFFFFFFF : 0xFFF2F4FA);
        g.textPaint.setTextSize(g.dp(StarshipGame.textDp(24f)));
        g.textPaint.setTextAlign(Paint.Align.RIGHT);
        c.drawText(chars, 0, n, l + pw - 16 * u, t + 34 * u, g.textPaint);
        float bl = l + 16 * u;
        float br = l + pw - 16 * u;
        float bt = t + 48 * u;
        float bb = bt + 28 * u;
        float seg = (br - bl) / 20f;
        int lit = (int) (charge / 5f);
        p.setStyle(Paint.Style.FILL);
        for (int i = 0; i < 20; i++) {
            boolean on = i < lit;
            p.setColor(on ? (full || (pulse > 0.5f && i == lit - 1) ? 0xFFFFFFFF : 0xFF4FD8F0) : 0xFF16222E);
            rf.set(bl + i * seg + 1.5f * u, bt, bl + (i + 1) * seg - 1.5f * u, bb);
            c.drawRect(rf, p);
        }
        g.label(c, now - overchargeAt < 3 ? "OVERCHARGE - every stroke scores" : "every stroke charges it",
                l + 16 * u, t + ph - 12 * u, 12f, 0xFF8D9BB0, Paint.Align.LEFT);
        g.label(c, "DOWNED", l + pw - 58 * u, t + ph - 12 * u, 12f, 0xFF8D9BB0, Paint.Align.RIGHT);
        n = StarshipGame.putInt(chars, 0, kills);
        g.textPaint.setColor(0xFFF2F4FA);
        g.textPaint.setTextSize(g.dp(StarshipGame.textDp(18f)));
        g.textPaint.setTextAlign(Paint.Align.RIGHT);
        c.drawText(chars, 0, n, l + pw - 16 * u, t + ph - 11 * u, g.textPaint);
    }

    @Override
    float hudBottom() {
        return g.bandHeight() + 10 * u + 118 * u;
    }

    /* ================================================================ bitmaps ===== */

    private Bitmap buildBack() {
        Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        Paint f = new Paint(Paint.ANTI_ALIAS_FLAG);
        f.setColor(0xFFFFFFFF);
        f.setShader(new LinearGradient(0, 0, w, h, 0xFF06040E, 0xFF0A0812, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, f);
        // Nebula: two broad clouds, rust and violet.
        f.setColor(0xFFFFFFFF);
        f.setShader(new RadialGradient(w * 0.78f, h * 0.35f, w * 0.45f, 0x60C0502A, 0x00C0502A, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, f);
        f.setColor(0xFFFFFFFF);
        f.setShader(new RadialGradient(w * 0.22f, h * 0.75f, w * 0.4f, 0x505A3AB0, 0x005A3AB0, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, f);
        f.setColor(0xFFFFFFFF);
        f.setShader(new RadialGradient(w * 0.5f, h * 0.1f, w * 0.3f, 0x302A80A0, 0x002A80A0, Shader.TileMode.CLAMP));
        c.drawRect(0, 0, w, h, f);
        f.setShader(null);
        stars(c, w, h, h, 520, 66);
        // A ringed planet low on the left, and the moon that matters, small and far.
        float px = w * 0.06f;
        float py = h * 1.02f;
        float pr = 300 * u;
        f.setColor(0xFFFFFFFF);
        f.setShader(new RadialGradient(px + pr * 0.3f, py - pr * 0.5f, pr * 1.4f,
                new int[] {0xFF5A6A90, 0xFF2A3050, 0xFF080A14}, new float[] {0f, 0.5f, 1f}, Shader.TileMode.CLAMP));
        c.drawCircle(px, py, pr, f);
        f.setShader(null);
        Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
        ring.setStyle(Paint.Style.STROKE);
        ring.setStrokeWidth(10 * u);
        ring.setColor(0x60A8B4D0);
        c.save();
        c.rotate(-12, px, py);
        c.drawOval(new android.graphics.RectF(px - pr * 1.8f, py - pr * 0.28f, px + pr * 1.8f, py + pr * 0.28f), ring);
        c.restore();
        // Distant wreckage glints from earlier fighting.
        java.util.Random r = new java.util.Random(12);
        for (int i = 0; i < 26; i++) {
            float x = r.nextFloat() * w;
            float y = r.nextFloat() * h;
            f.setColor(r.nextInt(3) == 0 ? 0xC0FF9A40 : 0x806A707A);
            float s = (2 + r.nextFloat() * 5) * u;
            c.save();
            c.rotate(r.nextFloat() * 90, x, y);
            c.drawRect(x - s, y - s * 0.4f, x + s, y + s * 0.4f, f);
            c.restore();
        }
        // The Varrak battle group, baked in: three cruisers, bow to the left, engines lit.
        Bitmap far = mirror(StarshipArt.cruiser(Math.round(380f * u), 4), 0xFF606A80);
        Bitmap mid = mirror(StarshipArt.cruiser(Math.round(560f * u), 2), 0);
        Bitmap near = mirror(StarshipArt.cruiser(Math.round(660f * u), 3), 0);
        farH = far.getHeight();
        midH = mid.getHeight();
        nearH = near.getHeight();
        Paint bf = new Paint(Paint.FILTER_BITMAP_FLAG);
        Bitmap[] ships = {far, mid, near};
        float[] sx = {farX(), midX(), nearX()};
        float[] sy = {farY(), midY(), nearY()};
        float[] glow = {36 * u, 56 * u, 66 * u};
        for (int i = 0; i < 3; i++) {
            float gx = sx[i] + ships[i].getWidth() * 0.96f;
            float gy = sy[i] + ships[i].getHeight() * 0.5f;
            f.setColor(0xFFFFFFFF);
            f.setShader(new RadialGradient(gx, gy, glow[i], 0xB0FF7A30, 0x00FF7A30, Shader.TileMode.CLAMP));
            c.drawCircle(gx, gy, glow[i], f);
            f.setShader(null);
            c.drawBitmap(ships[i], sx[i], sy[i], bf);
        }
        return b;
    }

    /**
     * A Varrak fighter in profile, nose to the left: a red dart with a swept wing and a tail fin, every
     * part outlined in near-black so it reads against the brown cruisers and the dark sky alike.
     */
    private Bitmap buildFighter(int width) {
        int height = Math.round(width * 0.42f);
        Bitmap b = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        float k = width / 160f;
        c.scale(k, k);
        Paint f = new Paint(Paint.ANTI_ALIAS_FLAG);
        Paint o = new Paint(Paint.ANTI_ALIAS_FLAG);
        o.setStyle(Paint.Style.STROKE);
        o.setStrokeJoin(Paint.Join.ROUND);
        o.setStrokeWidth(3.2f);
        o.setColor(0xFF07040A);
        Path wing = new Path();
        // Swept wing, behind the hull.
        wing.moveTo(70, 38);
        wing.lineTo(128, 63);
        wing.lineTo(147, 61);
        wing.lineTo(112, 38);
        wing.close();
        Path fin = new Path();
        fin.moveTo(112, 24);
        fin.lineTo(140, 4);
        fin.lineTo(151, 6);
        fin.lineTo(138, 26);
        fin.close();
        Path hull = new Path();
        hull.moveTo(3, 35);
        hull.lineTo(58, 22);
        hull.lineTo(122, 19);
        hull.lineTo(152, 26);
        hull.lineTo(156, 40);
        hull.lineTo(122, 47);
        hull.lineTo(58, 46);
        hull.close();
        c.drawPath(wing, o);
        c.drawPath(fin, o);
        c.drawPath(hull, o);
        f.setColor(0xFF8A2A1A);
        c.drawPath(wing, f);
        c.drawPath(fin, f);
        f.setColor(0xFFFFFFFF);
        f.setShader(new LinearGradient(0, 19, 0, 47, 0xFFF07A50, 0xFF5A1A10, Shader.TileMode.CLAMP));
        c.drawPath(hull, f);
        f.setShader(null);
        // Canopy slit (the eye is lit at runtime), stencil bars, a highlight.
        f.setColor(0xFF0A0606);
        c.drawRoundRect(new RectF(20, 27, 46, 33), 3, 3, f);
        f.setColor(0xFFFFD27A);
        c.drawRect(78, 26, 96, 29, f);
        c.drawRect(78, 32, 96, 35, f);
        f.setColor(0x70FFFFFF);
        c.drawRect(30, 22.5f, 120, 24.5f, f);
        f.setColor(0xFF1A100E);
        c.drawCircle(153, 34, 6, f);
        return b;
    }

    /** A missile in profile, nose to the left, outlined so it reads at a glance. */
    private Bitmap buildMissile(int width) {
        int height = Math.round(width * 0.30f);
        Bitmap b = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        float k = width / 96f;
        c.scale(k, k);
        Paint f = new Paint(Paint.ANTI_ALIAS_FLAG);
        Paint o = new Paint(Paint.ANTI_ALIAS_FLAG);
        o.setStyle(Paint.Style.STROKE);
        o.setStrokeJoin(Paint.Join.ROUND);
        o.setStrokeWidth(2.4f);
        o.setColor(0xFF07040A);
        Path fins = new Path();
        fins.moveTo(78, 14);
        fins.lineTo(91, 3);
        fins.lineTo(95, 3);
        fins.lineTo(89, 14);
        fins.lineTo(95, 26);
        fins.lineTo(91, 26);
        fins.close();
        Path nose = new Path();
        nose.moveTo(1.5f, 14.5f);
        nose.lineTo(16, 8);
        nose.lineTo(16, 21);
        nose.close();
        c.drawPath(fins, o);
        c.drawRect(16, 9, 86, 20, o);
        c.drawPath(nose, o);
        f.setColor(0xFF4A4A54);
        c.drawPath(fins, f);
        f.setColor(0xFFE8E4DC);
        c.drawRect(16, 9, 86, 20, f);
        f.setColor(0xFFFF4A2A);
        c.drawPath(nose, f);
        c.drawRect(30, 9, 34, 20, f);
        c.drawRect(62, 9, 65, 20, f);
        f.setColor(0x60FFFFFF);
        c.drawRect(16, 10, 86, 12, f);
        return b;
    }

    private Bitmap buildMoon(int size) {
        Bitmap b = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        Paint f = new Paint(Paint.ANTI_ALIAS_FLAG);
        float r = size / 2f;
        f.setColor(0xFFFFFFFF);
        f.setShader(new RadialGradient(r * 0.75f, r * 0.7f, r * 1.3f,
                new int[] {0xFFC8C0B4, 0xFF8A8278, 0xFF2A2620}, new float[] {0f, 0.5f, 1f}, Shader.TileMode.CLAMP));
        c.drawCircle(r, r, r * 0.98f, f);
        f.setShader(null);
        java.util.Random rr = new java.util.Random(31);
        for (int i = 0; i < 26; i++) {
            float a = rr.nextFloat() * 6.283f;
            float d = (float) Math.sqrt(rr.nextFloat()) * r * 0.8f;
            float x = r + (float) Math.cos(a) * d;
            float y = r + (float) Math.sin(a) * d;
            float cr = (6 + rr.nextFloat() * rr.nextFloat() * 50) * u;
            f.setColor(0x40000000);
            c.drawCircle(x, y, cr, f);
            f.setColor(0x30FFFFFF);
            c.drawCircle(x - cr * 0.2f, y - cr * 0.2f, cr * 0.7f, f);
        }
        return b;
    }
}

package com.codex.waterrowerdiagnostic;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LightingColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Matrix;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.RadialGradient;
import android.graphics.Shader;

/**
 * Chapter 6, THE LAST JUMP: the Rusty Oar holds the line against a Varrak battle group and the Lumen
 * Choir's flagship while the rower's legs charge the jump drive home.
 *
 * <p>Side view, the hero ship big at left facing the fleet, one small sun between the two sides lighting
 * everything from the same place. Every stroke is visible three ways: the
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

    private static final int ROLLS = 5;
    private static final int FIRE_CELLS = 8;
    private static final int BURSTS = 6;
    private static final int WRECKS = 5;
    private static final int SCARS = 18;
    private static final int TRAIL = 10;
    /** How much of the shield bubble's length its bow end is. */
    private static final float BOW = 0.55f;

    /* everything drawn is painted on the baker's thread and is null until it lands */
    private final StarshipArt.Baker baker = new StarshipArt.Baker();
    private final StarshipArt.Strokes lines = new StarshipArt.Strokes(132);
    private Bitmap back;
    private double backAt = -10;
    private Bitmap shipPic;
    private Bitmap shipLit;
    private Bitmap plumeBmp;
    private Bitmap[] hoopBmp;
    private Bitmap[] fighterPic;
    private Bitmap[] wreckBmp;
    private float[] wreckAt;
    private Bitmap[] halfBmp;
    private float[] halfAt;
    private Bitmap burnBmp;
    private Bitmap shotBmp;
    private Bitmap redBmp;
    private Bitmap fireBmp;
    private Bitmap flagPic;
    private Bitmap[] scarBmp;
    private Bitmap bubbleBmp;
    private Bitmap bowBmp;
    private Bitmap decoyBmp;
    /* sizes the simulation aims and spawns by, fixed before any picture exists */
    private int fighterW;
    private int flagW;
    private int flagH;
    /** The three Varrak cruisers are baked into the backdrop; only their heights are kept, for aim. */
    private float farH;
    private float midH;
    private float nearH;
    private Bitmap picketBmp;
    private Bitmap moonBmp;
    private float shipW;
    private float shipH;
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
    private final float[] arcBuf = new float[8 * 4];
    private final float[] decoyX = {0.10f, 0.20f, 0.52f, 0.40f, 0.04f};
    private final float[] decoyY = {0.36f, 0.90f, 0.90f, 0.30f, 0.88f};
    private final double[] decoyDeadAt = new double[DECOYS];
    private final char[] chars = new char[12];

    /* only seen, never read by the simulation */
    private final double[] buAt = new double[BURSTS];
    private final float[] buX = new float[BURSTS];
    private final float[] buY = new float[BURSTS];
    private final float[] buR = new float[BURSTS];
    private final float[] buVx = new float[BURSTS];
    private final float[] buVy = new float[BURSTS];
    private final float[] buTurn = new float[BURSTS];
    private int buNext;
    private final double[] wrAt = new double[WRECKS];
    private final float[] wrX = new float[WRECKS];
    private final float[] wrY = new float[WRECKS];
    private final float[] wrVx = new float[WRECKS];
    private final float[] wrVy = new float[WRECKS];
    private final float[] wrAng = new float[WRECKS];
    private final boolean[] wrRight = new boolean[WRECKS];
    private int wrNext;
    private final int[] scT = new int[SCARS];
    private final float[] scU = new float[SCARS];
    private final float[] scV = new float[SCARS];
    private final double[] scAt = new double[SCARS];
    private int scNext;
    private final float[] trX = new float[FN * TRAIL];
    private final float[] trY = new float[FN * TRAIL];
    private final int[] trN = new int[FN];
    private final double[] trAt = new double[FN];
    private final float[] trLean = new float[FN];
    private double resolveAt = -10;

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
        shipH = Math.round(Math.round(shipW) * StarshipArt.SIDE_ASPECT);
        fighterW = Math.round(290f * u);
        flagW = Math.round(900f * u);
        flagH = Math.round(flagW * 0.42f);
        farH = Math.round(Math.round(380f * u) * 0.3f);
        midH = Math.round(Math.round(560f * u) * 0.3f);
        nearH = Math.round(Math.round(660f * u) * 0.3f);
        final float scale = u;
        final int bw = w;
        final int bh = h;
        baker.start(id -> bake(id, scale, bw, bh));
        cruiserW = new float[] {380f * u, 560f * u, 660f * u};
        if (flashTint == null) {
            flashTint = new LightingColorFilter(0xFFFFFFFF, 0x807060);
        }
        java.util.Random r = new java.util.Random(4);
        for (int i = 0; i < STREAKS; i++) {
            streakX[i] = r.nextFloat() * w;
            streakY[i] = r.nextFloat() * h;
            streakL[i] = 0.3f + r.nextFloat() * 0.7f;
        }
    }

    @Override
    void release() {
        baker.stop();
        back = null;
        shipPic = null;
        shipLit = null;
        plumeBmp = null;
        hoopBmp = null;
        fighterPic = null;
        wreckBmp = null;
        halfBmp = null;
        missileBmp = null;
        burnBmp = null;
        shotBmp = null;
        redBmp = null;
        fireBmp = null;
        flagPic = null;
        scarBmp = null;
        bubbleBmp = null;
        bowBmp = null;
        decoyBmp = null;
        picketBmp = null;
        moonBmp = null;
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
        resetSeen();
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
            fX[i] = w + fighterW * 0.45f;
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
                        fireRed(fX[i] - fighterW * 0.45f, fY[i], rnd.nextFloat() < 0.6f);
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
                    burst(x, y, 96f * u, 0, 0);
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
                tbDx[i] = flagW * (0.10f + rnd.nextFloat() * 0.6f);
                tbDy[i] = flagH * (rnd.nextFloat() * 0.2f - 0.1f);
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
            scar(fireT[f], fireDx[f] / wide(fireT[f]), fireDy[f] / u, now);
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
            burst(x, y, 88f * u, 0, 0);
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
            burst(x, y, 120f * u, fVx[i], fVy[i]);
            wreck(i);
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
            scar(resolvedBy, 0.07f, 4f, resolvedAt + 0.6);
            scar(resolvedBy, 0.17f, 16f, resolvedAt + 0.75);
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
                return flagX() + flagW * 0.02f;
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
                return flagY() + flagH * 0.595f;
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

    /* ================================================================ what is only seen ===== */

    /** Something blew up: a ball of fire that drifts on with it. */
    private void burst(float x, float y, float r, float vx, float vy) {
        int i = buNext;
        buNext = (buNext + 1) % BURSTS;
        buAt[i] = g.now();
        buX[i] = x;
        buY[i] = y;
        buR[i] = r;
        buVx[i] = vx * 0.35f;
        buVy[i] = vy * 0.35f;
        buTurn[i] = hash((int) (x * 3 + y * 7)) * 360f;
    }

    /** A fighter comes apart where it was, still travelling. */
    private void wreck(int f) {
        int i = wrNext;
        wrNext = (wrNext + 1) % WRECKS;
        wrAt[i] = g.now();
        wrX[i] = fX[f];
        wrY[i] = fY[f];
        wrVx[i] = fVx[f] * 0.55f;
        wrVy[i] = fVy[f] * 0.55f;
        wrRight[i] = fVx[f] > 0;
        wrAng[i] = pitch(f);
    }

    /** A hit leaves a hole for the rest of the chapter. {@code at} may be a moment from now. */
    private void scar(int ship, float along, float down, double at) {
        int i = scNext;
        scNext = (scNext + 1) % SCARS;
        scT[i] = ship;
        scU[i] = along;
        scV[i] = down;
        scAt[i] = at;
    }

    private float wide(int ship) {
        return ship == 3 ? flagW : cruiserW[ship];
    }

    /** Clears the wreckage of the last visit, and gives the flagship the holes it should have by now. */
    private void resetSeen() {
        for (int i = 0; i < BURSTS; i++) {
            buAt[i] = -10;
        }
        for (int i = 0; i < WRECKS; i++) {
            wrAt[i] = -10;
        }
        for (int i = 0; i < SCARS; i++) {
            scAt[i] = 1e9;
        }
        for (int i = 0; i < FN; i++) {
            trN[i] = 0;
        }
        scNext = 0;
        int old = (int) (clamp01((prog - FLAG_AT - 0.04f) / 0.80f) * 6f);
        for (int i = 0; i < old; i++) {
            scar(3, 0.14f + 0.62f * hash(i * 13 + 5), (hash(i * 7 + 2) - 0.5f) * 64f, -10);
        }
    }

    private float pitch(int i) {
        float ang = (float) -Math.toDegrees(Math.atan2(fVy[i], Math.abs(fVx[i]) + 1f));
        return Math.max(-40f, Math.min(40f, ang));
    }

    /* ================================================================ drawing ===== */

    @Override
    void draw(Canvas c) {
        double now = g.now();
        adopt();
        drawBack(c, now);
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
        drawTrails(c, now);
        drawMissiles(c, now);
        drawShip(c, now);
        drawFighters(c, now);
        drawWrecks(c, now);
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
        if (exitK >= 1f && now - resolveAt > 0.03) {
            // Gone: nothing but light until the blast doors shut on it.
            p.setStyle(Paint.Style.FILL);
            p.setColor(0xFFFFFFFF);
            c.drawRect(0, 0, w, h, p);
        }
    }

    private void drawBack(Canvas c, double now) {
        float in = back == null ? 0f : clamp01((float) ((now - backAt) / 0.4));
        if (in < 1f) {
            c.drawColor(0xFF05060F);
        }
        if (in <= 0f) {
            return;
        }
        bp.setAlpha((int) (255 * in));
        c.drawBitmap(back, 0, 0, bp);
        bp.setAlpha(255);
        // The rest of the battle, a long way off: guns and hits along the far line, never in step.
        for (int s = 0; s < 4; s++) {
            double period = 0.9 + 0.37 * s;
            double at = now / period + s * 0.31;
            int n = (int) Math.floor(at);
            float f = (float) (at - n);
            int k = n * 17 + s * 101;
            if (hash(k) < 0.30f || f > 0.6f) {
                continue;
            }
            float x = w * (0.47f + 0.40f * hash(k + 1));
            float y = h * (0.24f + 0.44f * hash(k + 2));
            float a = (1f - f / 0.6f) * (1f - f / 0.6f) * in;
            boolean cold = hash(k + 3) < 0.35f;
            Fx.glow(c, x, y, (9f + 24f * hash(k + 4)) * (0.6f + f) * u,
                    ((int) (210 * a) << 24) | (cold ? 0xA8E4FF : 0xFFC080));
            if (f < 0.25f) {
                float dx = (hash(k + 5) - 0.5f) * 150f * u;
                float dy = (hash(k + 6) - 0.5f) * 60f * u;
                int col = ((int) (170 * a) << 24) | (cold ? 0xBFEFFF : 0xFF9A60);
                lines.line(x, y, 0.8f * u, col, x + dx, y + dy, 0.5f * u, col & 0x00FFFFFF, 1f * u);
            }
        }
    }

    private void drawStreaks(Canvas c) {
        float travel = (float) worldPx;
        float len = (30 + 60 * push + 900 * exitK) * u;
        int a = (int) (70 + 60 * push + 90 * exitK);
        for (int i = 0; i < STREAKS; i++) {
            float par = streakL[i];
            float x = streakX[i] - (travel * par) % (w + 200 * u);
            if (x < -100 * u) {
                x += w + 200 * u;
            }
            int col = ((int) (a * (0.35f + 0.65f * par)) << 24) | 0xD4E0FF;
            float half = (0.5f + 0.8f * par) * u;
            lines.line(x, streakY[i], half, col, x + len * par, streakY[i], half * 0.4f, 0x00D4E0FF, 0.8f * u);
        }
        lines.flush(c);
    }

    private void drawFlagship(Canvas c, double now) {
        float x = flagX();
        float y = flagY();
        float fw = flagW;
        float fh = flagH;
        float arrive = (float) ((prog - FLAG_AT) / 0.03f);
        if (arrive < 1f) {
            // It slides out of a slit of white light.
            float a = (1f - arrive) * (1f - arrive);
            float sx = Math.min(w * 0.985f, x + fw * 0.96f);
            float sy = y + fh * 0.56f;
            Fx.glow(c, sx, sy, fw * 0.26f, ((int) (220 * a) << 24) | 0xE8DCFF);
            int col = ((int) (240 * a) << 24) | 0xF4ECFF;
            lines.line(sx, sy, 3.5f * u, col, sx - fw * 0.75f, sy, 0.6f * u, 0x00F4ECFF, 5f * u);
            lines.line(sx, sy - fh * 0.75f, 0.6f * u, 0x00F4ECFF, sx, sy, 5f * u, col, 5f * u);
            lines.line(sx, sy, 5f * u, col, sx, sy + fh * 0.75f, 0.6f * u, 0x00F4ECFF, 5f * u);
            lines.flush(c);
        }
        if (flagPic == null) {
            return;
        }
        Fx.glow(c, x + fw * 0.985f, y + fh * 0.56f, (40f + 5f * (float) Math.sin(now * 11)) * u, 0xB09A7CFF);
        Fx.glow(c, x + fw * 0.012f, y + fh * 0.595f, 26f * u, 0xB0E8DCFF);
        c.drawBitmap(flagPic, x, y, bp);
        // The choir: lights along the belly brighten in a wave, like singing.
        boolean speaking = g.speaker() == StarshipLines.WHO_CHOIR;
        for (int i = 0; i < 6; i++) {
            float lx = x + fw * (0.14f + i * 0.143f + 0.02f * hash(i + 40));
            float ly = y + fh * (0.700f - 0.012f * (i - 2.5f) * (i - 2.5f));
            float s = 0.5f + 0.5f * (float) Math.sin(now * (speaking ? 9 : 3) - i * 0.9);
            if (speaking) {
                Fx.glow(c, lx, ly, (22 + 26 * s) * u, ((int) (110 + 130 * s) << 24) | 0xFFE8B0);
            } else {
                Fx.glow(c, lx, ly, (11 + 11 * s) * u, ((int) (70 + 110 * s) << 24) | 0xC8B0FF);
            }
        }
    }

    private void drawPickets(Canvas c, double now) {
        // A column of small Varrak pickets across the lane ahead.
        float pw = Math.round(250f * u);
        float ph = Math.round(pw * 0.3f);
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
                // Rammed: each one bursts as the ship goes through, and its halves tumble away.
                double at = 0.5 + i * 0.25;
                if (t > at) {
                    float s = (float) (t - at);
                    float cx = x + pw * 0.5f;
                    float cy = y + ph * 0.5f;
                    if (halfBmp != null && s < 1.7f) {
                        pieces(c, halfBmp, halfAt, cx, cy, 0, false, s, i + 20, 1.7f, (i - 1.4f) * 150f * u);
                    }
                    if (s < 0.9f) {
                        Fx.glow(c, cx, cy, (90 + 110 * s) * u, ((int) (200 * (1 - s / 0.9f)) << 24) | 0xFFB060);
                        fire(c, cx + 60f * s * u, cy, (90f + 120f * s) * u, s / 0.9f, i * 77f, 255);
                    }
                    continue;
                }
            }
            if (picketBmp != null) {
                Fx.glow(c, x + pw * 0.975f, y + ph * 0.45f, (24f + 4f * (float) Math.sin(now * 23 + i)) * u, 0xD0FF8A40);
                c.drawBitmap(picketBmp, x, y, bp);
            }
        }
    }

    private void drawDecoys(Canvas c, double now) {
        if (decoyBmp == null) {
            return;
        }
        float dw = decoyBmp.getWidth();
        float dh = decoyBmp.getHeight();
        float in = smooth((prog - DECOY_AT) / 0.01f);
        for (int i = 0; i < DECOYS; i++) {
            double dead = now - decoyDeadAt[i];
            if (dead > 0.6) {
                continue;
            }
            float flick = dead > 0 ? ((int) (dead * 20) % 2 == 0 ? 1f : 0.2f) : 0.85f + 0.15f * (float) Math.sin(now * 7 + i);
            float x = w * decoyX[i] + bob(now, i, 14) - dw / 2f;
            float y = h * decoyY[i] + bob(now, i * 2.3f, 10) - dh / 2f;
            bp.setAlpha((int) (190 * in * flick));
            // Now and then a projection slips sideways for an instant; a dying one tears.
            float slip = dead > 0 ? (hash((int) (now * 24) + i) - 0.5f) * 90f * u
                    : hash((int) (now * 9) * 5 + i) > 0.94f ? 10f * u : 0f;
            if (slip == 0f) {
                c.drawBitmap(decoyBmp, x, y, bp);
            } else {
                int cut = (int) (dh * (0.35f + 0.3f * hash((int) (now * 9) + i)));
                src.set(0, 0, (int) dw, cut);
                rf.set(x + slip, y, x + slip + dw, y + cut);
                c.drawBitmap(decoyBmp, src, rf, bp);
                src.set(0, cut, (int) dw, (int) dh);
                rf.set(x - slip * 0.3f, y + cut, x - slip * 0.3f + dw, y + dh);
                c.drawBitmap(decoyBmp, src, rf, bp);
            }
        }
        bp.setAlpha(255);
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
        // The engines: a wash of light behind, then a plume from each bell.
        float power = push * Math.min(1.3f, Math.max(0.5f, g.powerK));
        float thrust = (70f + 210f * power + 380f * dash) * u;
        float nx = shipW * StarshipArt.SIDE_NOZZLE_X;
        Fx.glow(c, nx - 18f * u, shipH * StarshipArt.SIDE_NOZZLE_Y[1], (62f + 74f * power + 60f * dash) * u,
                ((int) (110 + 90 * Math.min(1f, power + dash)) << 24) | 0x8A62FF);
        if (plumeBmp != null) {
            for (int i = 0; i < 3; i++) {
                float ny = shipH * StarshipArt.SIDE_NOZZLE_Y[i];
                float len = thrust * (0.92f + 0.16f * hash((int) (now * 30) * 3 + i));
                float half = (15f + 5f * power + 9f * dash) * u;
                rf.set(nx - len, ny - half, nx + 7f * u, ny + half);
                c.drawBitmap(plumeBmp, null, rf, bp);
            }
        }
        // The jump ring: the far half behind the hull.
        drawRing(c, false);
        if (shipPic != null) {
            rf.set(0, 0, shipW, shipH);
            c.drawBitmap(shipPic, null, rf, bp);
            if (shipLit != null) {
                // The reactor shows through the plates: more with the charge, and a beat on every stroke.
                bp.setAlpha((int) (255 * clamp01(0.10f + 0.45f * charge / 100f + 0.45f * pulse)));
                c.drawBitmap(shipLit, null, rf, bp);
                bp.setAlpha(255);
            }
        }
        drawRing(c, true);
        // Turret muzzle flash on the drive.
        float tx = shipW * 0.62f;
        float ty = shipH * 0.18f;
        if (now - muzzleAt < 0.14) {
            Fx.glow(c, tx, ty, (40f + 22f * muzzleK) * u, 0xE0FFE6A0);
            Fx.glow(c, tx - 16f * u, ty + 34f * u, (66f + 26f * muzzleK) * u, 0x60FFC060);
        }
        // Burning for a while after a bad hit.
        if (now < smokeUntil && burnBmp != null) {
            flare(c, shipW * 0.565f, shipH * 0.30f, 74f * u, 12f * u, 205f, now, 3);
            flare(c, shipW * 0.33f, shipH * 0.36f, 52f * u, 9f * u, 200f, now, 8);
        }
        // Hull hit.
        double hit = now - hullHitAt;
        if (hit < 1.0) {
            float f = (float) hit;
            Fx.glow(c, shipW * 0.7f, shipH * 0.4f, (90 + 130 * f) * u, ((int) (240 * (1 - f)) << 24) | 0xFF9040);
            // A graze comes in here part-way through, and gets the glow without the fireball.
            fire(c, shipW * 0.7f, shipH * 0.4f, (60 + 70 * f) * u, f * 1.7f, 40f, 255);
        }
        c.restore();
        // The shield: brightens with the live reading while a broadside charges.
        if (g.eventId() == EV_BROADSIDE) {
            float live = clamp01(g.eventLive());
            shield(c, 1f, (int) (90 + 165 * live), live >= 0.98f ? 0x6FF0FF : 0x4A8AD8, false);
        }
    }

    /** The bubble round the ship, or only its bow end, fading out along the hull. */
    private void shield(Canvas c, float size, int alpha, int rgb, boolean bow) {
        if (bubbleBmp == null || alpha <= 0) {
            return;
        }
        float bw = shipW * 1.24f * size;
        float bh = shipH * 2f * size;
        rf.set(bow ? shipX + bw * (0.5f - BOW) : shipX - bw / 2f, shipY - bh / 2f, shipX + bw / 2f, shipY + bh / 2f);
        bp.setColor((Math.min(255, alpha) << 24) | rgb);
        c.drawBitmap(bow ? bowBmp : bubbleBmp, null, rf, bp);
        bp.setColor(0xFFFFFFFF);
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
        float span = 180f * Math.min(1f, charge / 100f);
        if (hoopBmp != null) {
            Bitmap metal = hoopBmp[front ? 1 : 0];
            Bitmap lit = hoopBmp[front ? 3 : 2];
            float hw = metal.getWidth();
            float hh = metal.getHeight();
            c.drawBitmap(metal, rx - hw / 2f, ry0 - hh / 2f, bp);
            if (span > 2f) {
                int cut = full ? 0 : Math.max(0, (int) (hh / 2f + ay * (float) Math.cos(Math.toRadians(span))));
                src.set(0, cut, (int) hw, (int) hh);
                rf.set(rx - hw / 2f, ry0 - hh / 2f + cut, rx + hw / 2f, ry0 + hh / 2f);
                c.drawBitmap(lit, src, rf, bp);
                // Where the light has got to.
                if (!full) {
                    float a = (float) Math.toRadians(span);
                    float ex = (front ? 1f : -1f) * (float) Math.sin(a) * ax;
                    Fx.glow(c, rx + ex, ry0 + (float) Math.cos(a) * ay, (16f + 16f * pulse) * u,
                            front ? 0xE0D8FCFF : 0x906FD8F0);
                }
            }
        }
        // Beads of light racing round it, faster as the charge climbs.
        for (int i = 0; i < 3; i++) {
            double a = Math.toRadians(spin + i * 120f);
            if (hoopBmp == null || (Math.cos(a) > 0) != front) {
                continue;
            }
            Fx.glow(c, rx + (float) Math.cos(a) * ax, ry0 + (float) Math.sin(a) * ay, (front ? 17f : 12f) * u,
                    front ? 0xFFFFFFFF : 0xC09FD8E8);
        }
        if (front && charge > 50f) {
            // Arcs crackling between the ring and the hull.
            int seed = (int) (g.now() * 14);
            int arcs = charge > 75f ? 4 : 2;
            for (int k = 0; k < arcs; k++) {
                float a = hash(seed * 7 + k) * 6.283f;
                float x0 = rx + (float) Math.cos(a) * ax;
                float y0 = ry0 + (float) Math.sin(a) * ay;
                float x2 = rx + (hash(seed * 11 + k) - 0.5f) * shipW * 0.5f;
                float y2 = ry0 + (hash(seed * 13 + k) - 0.5f) * shipH * 0.4f;
                bolt(x0, y0, x2, y2, 5, 26f * u, seed * 5 + k, 1.6f, 0xE0E4FCFF, 0x606FE0FF);
            }
            lines.flush(c);
        }
        if (front && full) {
            Fx.glow(c, rx, ry0, shipH * (0.72f + 0.2f * pulse), 0x706FF0FF);
        }
    }

    /** Lightning as soft lines: a wide faint one under a thin bright one. */
    private void bolt(float x0, float y0, float x1, float y1, int segs, float amp, int seed, float half, int core, int halo) {
        int n = lightning(arcBuf, 0, x0, y0, x1, y1, segs, amp, seed);
        for (int i = 0; i < n; i += 4) {
            link(i, 0.8f, half * 2f * u, halo, half * 3f * u);
        }
        for (int i = 0; i < n; i += 4) {
            link(i, half * 0.7f * u, half * 0.6f * u, core, half * 0.8f * u);
        }
    }

    /** One straight piece of a bolt, run on a little at both ends so the corners have no gaps. */
    private void link(int i, float over, float half, int col, float soft) {
        float dx = arcBuf[i + 2] - arcBuf[i];
        float dy = arcBuf[i + 3] - arcBuf[i + 1];
        float k = over / Math.max(1f, (float) Math.sqrt(dx * dx + dy * dy));
        lines.line(arcBuf[i] - dx * k, arcBuf[i + 1] - dy * k, half, col, arcBuf[i + 2] + dx * k, arcBuf[i + 3] + dy * k,
                half, col, soft);
    }

    /** One moment of the fireball sheet, {@code f} from 0 (flash) to 1 (smoke). */
    private void fire(Canvas c, float x, float y, float r, float f, float turn, int alpha) {
        if (fireBmp == null || f >= 1f || f < 0f) {
            return;
        }
        int cell = Math.min(FIRE_CELLS - 1, (int) (f * FIRE_CELLS));
        int s = fireBmp.getHeight();
        src.set(cell * s, 0, (cell + 1) * s, s);
        rf.set(-r, -r, r, r);
        c.save();
        c.translate(x, y);
        c.rotate(turn);
        bp.setAlpha(alpha);
        c.drawBitmap(fireBmp, src, rf, bp);
        bp.setAlpha(255);
        c.restore();
    }

    /** A jet of flame from a hole, pointing {@code deg} clockwise from the right. */
    private void flare(Canvas c, float x, float y, float len, float half, float deg, double now, int seed) {
        float k = 0.75f + 0.45f * hash((int) (now * 18) * 7 + seed);
        c.save();
        c.translate(x, y);
        c.rotate(deg + 10f * (float) Math.sin(now * 9 + seed));
        rf.set(-half * 0.3f, -half, len * k, half);
        c.drawBitmap(burnBmp, null, rf, bp);
        c.restore();
    }

    private void drawShots(Canvas c) {
        for (int i = 0; i < TB; i++) {
            if (!tbOn[i]) {
                continue;
            }
            float k = Math.min(2f, tbK[i]);
            Fx.glow(c, tbX[i], tbY[i], (26f + 12f * k) * u, 0x90FFC060);
            if (shotBmp != null) {
                streak(c, shotBmp, tbX[i], tbY[i], tbVx[i], tbVy[i], (150f + 50f * k) * u, (13f + 7f * k) * u);
            }
        }
        for (int b = 0; b < EB; b++) {
            if (!ebOn[b]) {
                continue;
            }
            float f = ebAge[b] / 0.22f;
            float x = lerp(ebX0[b], ebX1[b], f);
            float y = lerp(ebY0[b], ebY1[b], f);
            Fx.glow(c, x, y, 30f * u, 0x90FF3A28);
            if (redBmp != null) {
                streak(c, redBmp, x, y, ebX1[b] - ebX0[b], ebY1[b] - ebY0[b], 150f * u, 14f * u);
            }
        }
    }

    /** A bolt sprite with its head at (x, y), flying along (dx, dy). */
    private void streak(Canvas c, Bitmap b, float x, float y, float dx, float dy, float len, float half) {
        c.save();
        c.translate(x, y);
        c.rotate((float) Math.toDegrees(Math.atan2(dy, dx)));
        rf.set(-len * 0.92f, -half, len * 0.08f, half);
        c.drawBitmap(b, null, rf, bp);
        c.restore();
    }

    /** Exhaust: where each fighter has been, and the arc each missile has flown. All of it is one draw. */
    private void drawTrails(Canvas c, double now) {
        for (int i = 0; i < FN; i++) {
            if (fOn[i] == 0) {
                trN[i] = 0;
                continue;
            }
            float lean = (float) Math.toRadians(pitch(i)) * (fVx[i] > 0 ? -1f : 1f);
            float tx = fX[i] + (fVx[i] > 0 ? -1f : 1f) * (float) Math.cos(lean) * fighterW * 0.42f;
            float ty = fY[i] + (float) Math.sin(Math.abs(lean)) * Math.signum(pitch(i)) * fighterW * 0.42f;
            int o = i * TRAIL;
            if (trN[i] > 0 && Math.abs(lean - trLean[i]) > 0.16) {
                // It has thrown itself into a turn: the old trail would kink like string.
                trN[i] = 0;
            }
            trLean[i] = lean;
            if (trN[i] == 0 || now - trAt[i] > 0.04 || now < trAt[i]) {
                int keep = Math.min(trN[i], TRAIL - 1);
                System.arraycopy(trX, o, trX, o + 1, keep);
                System.arraycopy(trY, o, trY, o + 1, keep);
                trX[o] = tx;
                trY[o] = ty;
                trN[i] = keep + 1;
                trAt[i] = now;
            }
            float px = tx;
            float py = ty;
            for (int j = 0; j < trN[i]; j++) {
                float k0 = 1f - j / (float) TRAIL;
                float k1 = 1f - (j + 1) / (float) TRAIL;
                lines.line(px, py, 5f * k0 * u, ((int) (150 * k0 * k0) << 24) | 0xFF7A3A, trX[o + j], trY[o + j],
                        5f * k1 * u, ((int) (150 * k1 * k1) << 24) | 0xC84A40, 4f * u);
                px = trX[o + j];
                py = trY[o + j];
            }
        }
        for (int i = 0; i < MN; i++) {
            if (!mOn[i]) {
                continue;
            }
            float px = mX[i];
            float py = mY[i];
            for (int j = 1; j <= 12; j++) {
                float t = Math.min(1f, mT[i]) - j * 0.022f;
                if (t < 0f) {
                    break;
                }
                float e = t * t * (1.6f - 0.6f * t);
                float a = 1f - e;
                float x = a * a * mX0[i] + 2 * a * e * mCx[i] + e * e * mX1[i];
                float y = a * a * mY0[i] + 2 * a * e * mCy[i] + e * e * mY1[i];
                float k0 = 1f - (j - 1) / 12f;
                float k1 = 1f - j / 12f;
                int hot = StarshipArt.mix(0xFFB8A8B0, 0xFFFFB060, Math.max(0f, k0 * 2f - 1f)) & 0x00FFFFFF;
                int cool = StarshipArt.mix(0xFFB8A8B0, 0xFFFFB060, Math.max(0f, k1 * 2f - 1f)) & 0x00FFFFFF;
                lines.line(px, py, (5f + 5f * (1f - k0)) * u, ((int) (170 * k0) << 24) | hot, x, y,
                        (5f + 5f * (1f - k1)) * u, ((int) (170 * k1) << 24) | cool, 7f * u);
                px = x;
                py = y;
            }
        }
        lines.flush(c);
    }

    private void drawFighters(Canvas c, double now) {
        float fw = fighterW;
        float fh = Math.round(fw * 0.42f);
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
            c.save();
            c.translate(x, y);
            if (right) {
                c.scale(-1f, 1f);
            }
            c.rotate(pitch(i));
            // Engine at the tail, pointing back along +x in the sprite's frame.
            Fx.glow(c, fw * 0.47f, 0, 44f * u, 0xB0FF7A30);
            if (burnBmp != null) {
                float len = (150f + 40f * (float) Math.sin(now * 30 + i)) * u;
                rf.set(fw * 0.46f, -19f * u, fw * 0.46f + len, 19f * u);
                c.drawBitmap(burnBmp, null, rf, bp);
            }
            if (fighterPic != null) {
                // It banks as it weaves.
                int roll = Math.max(0, Math.min(ROLLS - 1, Math.round(2f + fVy[i] / (95f * u))));
                bp.setColorFilter(now - fHitAt[i] < 0.12 ? flashTint : null);
                c.drawBitmap(fighterPic[roll], -fw * 0.5f, -fh * 0.5f, bp);
                bp.setColorFilter(null);
            }
            if (fHp[i] < 0.75f && burnBmp != null) {
                // Scorched but still flying.
                flare(c, fw * 0.08f, -fh * 0.12f, 84f * u, 13f * u, -14f, now, i);
            }
            c.restore();
        }
    }

    /** What is left of things that were shot: pieces that part, spin and cool, and the fire they came out of. */
    private void drawWrecks(Canvas c, double now) {
        for (int i = 0; i < WRECKS; i++) {
            float s = (float) (now - wrAt[i]);
            if (wreckBmp == null || s < 0f || s > 1.5f) {
                continue;
            }
            pieces(c, wreckBmp, wreckAt, wrX[i] + wrVx[i] * s, wrY[i] + wrVy[i] * s, wrAng[i], wrRight[i], s, i, 1.5f, 0f);
        }
        for (int i = 0; i < BURSTS; i++) {
            float s = (float) (now - buAt[i]);
            float len = 0.75f;
            if (s < 0f || s > len) {
                continue;
            }
            float f = s / len;
            fire(c, buX[i] + buVx[i] * s, buY[i] + buVy[i] * s, buR[i] * (0.75f + 0.75f * (float) Math.sqrt(f)), f,
                    buTurn[i] + 30f * f, 255);
        }
    }

    /** A sprite's three pieces, {@code s} seconds after it broke, gone by {@code life}. */
    private void pieces(Canvas c, Bitmap[] part, float[] mid, float x, float y, float ang, boolean right, float s,
                        int seed, float life, float kick) {
        c.save();
        c.translate(x, y);
        if (right) {
            c.scale(-1f, 1f);
        }
        c.rotate(ang);
        float fade = clamp01((life - s) / (life * 0.45f));
        bp.setAlpha((int) (255 * fade));
        float ease = 1f - (float) Math.exp(-s * 2.2f);
        for (int j = 0; j < part.length; j++) {
            float dir = hash(seed * 31 + j * 7);
            c.save();
            c.translate(mid[j] * (1f + 1.5f * ease),
                    ((dir - 0.5f) * 260f * ease + 60f * s * s) * u + kick * ease);
            c.rotate((j == 1 ? 1f : -1f) * (60f + 170f * dir) * s);
            c.drawBitmap(part[j], -part[j].getWidth() / 2f, -part[j].getHeight() / 2f, bp);
            c.restore();
        }
        bp.setAlpha(255);
        c.restore();
    }

    private void drawMissiles(Canvas c, double now) {
        float mw = Math.round(190f * u);
        float mh = Math.round(mw * 0.30f);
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
            Fx.glow(c, mw * 0.5f, 0, 44f * u, 0xC0FF9030);
            if (burnBmp != null) {
                float len = (130f + 30f * (float) Math.sin(now * 40 + i)) * u;
                rf.set(mw * 0.46f, -17f * u, mw * 0.46f + len, 17f * u);
                c.drawBitmap(burnBmp, null, rf, bp);
            }
            if (missileBmp != null) {
                c.drawBitmap(missileBmp, -mw * 0.5f, -mh * 0.5f, bp);
            }
            c.restore();
            if (mT[i] > 0.45f) {
                // Close: a blinking ring so the rower knows what to shoot first.
                sp.setColor(blink ? 0xFFFF5A40 : 0xB0FFFFFF);
                sp.setStrokeWidth(5f * u);
                c.drawCircle(x, y, 78f * u, sp);
            }
        }
    }

    /** The holes we have made in them, and the ones still burning. */
    private void drawFires(Canvas c, double now) {
        if (scarBmp != null) {
            for (int i = 0; i < SCARS; i++) {
                if (scAt[i] > now || (scT[i] == 3 && !flagIn())) {
                    continue;
                }
                int e = scT[i];
                float size = scarBmp[i % 3].getWidth() * (e == 0 ? 0.42f : e == 3 ? 0.95f : 0.70f)
                        * (0.75f + 0.45f * hash(i * 9 + 1));
                float x = enemyX(e) + scU[i] * wide(e);
                float y = enemyY(e) + scV[i] * u;
                rf.set(x - size / 2f, y - size / 2f, x + size / 2f, y + size / 2f);
                c.drawBitmap(scarBmp[i % 3], null, rf, bp);
            }
        }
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
            float size = e == 0 ? 0.65f : 1f;
            Fx.glow(c, x, y, (24f + 18f * flick) * u * fade * size, ((int) (190 * fade) << 24) | 0xFF7A28);
            if (age < 0.6) {
                fire(c, x, y, (46f + 40f * (float) age) * u * size, (float) (age / 0.6), f * 70f, 255);
            }
            if (burnBmp != null) {
                // Air rushing out alight, swept back along the hull.
                flare(c, x, y, 96f * u * fade * size, 15f * u * fade * size, -24f, now, f);
            }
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
        int rgb = s == 3 ? 0xCDB4FF : 0xFF4A30;
        if (k < 1f) {
            float k0 = Math.max(0, k - 0.5f);
            Fx.glow(c, fx, fy, 34f * u, ((int) (220 * (1 - k)) << 24) | rgb);
            lines.line(lerp(fx, tx, k0), lerp(fy, ty, k0), 1f * u, rgb, lerp(fx, tx, k), lerp(fy, ty, k), 4f * u,
                    0xE0000000 | rgb, 6f * u);
            lines.line(lerp(fx, tx, lerp(k0, k, 0.4f)), lerp(fy, ty, lerp(k0, k, 0.4f)), 0.4f * u, 0x00FFFFFF,
                    lerp(fx, tx, k), lerp(fy, ty, k), 2f * u, 0xFFFFF4F0, 1.5f * u);
            lines.flush(c);
        } else {
            float f = (float) ((age - 0.25) / 0.2);
            if (decoy) {
                Fx.glow(c, tx, ty, 50 * u, ((int) (200 * (1 - f)) << 24) | 0x60E0F0);
            } else {
                // A ripple on the shield.
                shield(c, 0.97f, (int) (230 * (1 - f)), 0x6FF0FF, true);
                Fx.glow(c, tx + 40f * u, ty, (30f + 50f * f) * u, ((int) (190 * (1 - f)) << 24) | 0xBFF8FF);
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
        int rgb = s == 3 ? 0xD8C4FF : 0xFF5A30;
        if (g.eventId() == EV_BROADSIDE) {
            // Charging: light gathers at the guns, and a dotted line shows where it will land.
            float f = g.eventFrac();
            boolean blink = (now % 0.4) < 0.25;
            Fx.glow(c, fx, fy, (30 + 90 * f) * u, ((int) (150 + 100 * f) << 24) | rgb);
            Fx.glow(c, fx, fy, (10 + 34 * f) * u, ((int) (160 + 95 * f) << 24) | 0xFFF4E8);
            for (int i = 0; i < 7; i++) {
                // Sparks drawn in from all round.
                float q = (float) ((now * (0.9 + 0.9 * f) + i * 0.143) % 1.0);
                float a = (i * 137f + 40f * (float) Math.floor(now * 0.9 + i * 0.143)) * 0.01745f;
                float r1 = (30f + 120f * (1f - q)) * u;
                float r0 = r1 + (18f + 26f * f) * u;
                float ca = (float) Math.cos(a);
                float sa = (float) Math.sin(a);
                lines.line(fx + ca * r0, fy + sa * r0, 0.6f * u, rgb, fx + ca * r1, fy + sa * r1, 1.8f * u,
                        ((int) (220 * q) << 24) | rgb, 1.5f * u);
            }
            int col = (blink ? 0xD0000000 : 0x60000000) | 0xFF5A30;
            for (int i = 0; i < 12; i++) {
                float a = i / 12f;
                float b = a + 0.04f;
                lines.line(lerp(fx, tx, a), lerp(fy, ty, a), 1.4f * u, col, lerp(fx, tx, b), lerp(fy, ty, b), 1.4f * u, col,
                        1.2f * u);
            }
            lines.flush(c);
            return;
        }
        double t = now - resolvedAt;
        if (t < 0 || t > 1.4) {
            return;
        }
        if (t < 0.45) {
            // The beam lands.
            float k = (float) (t / 0.2);
            float hx = lerp(fx, tx, Math.min(1f, k));
            float hy = lerp(fy, ty, Math.min(1f, k));
            beamOf(c, fx, fy, hx, hy, rgb, now);
            Fx.glow(c, fx, fy, 90f * u, 0xD0000000 | rgb);
            if (k >= 1f) {
                Fx.glow(c, tx, ty, 140 * u, resolvedOk ? 0xE06FF0FF : 0xE0FFB060);
                if (resolvedOk) {
                    shield(c, 1.02f, 255, 0x8FF6FF, false);
                } else {
                    fire(c, tx - 20f * u, ty, 130f * u, (float) ((t - 0.2) / 0.5), 15f, 255);
                }
            }
        } else if (resolvedOk && t < 0.8) {
            // Thrown back at the shooter.
            float k = (float) ((t - 0.45) / 0.2);
            float hx = lerp(tx, fx, Math.min(1f, k));
            float hy = lerp(ty, fy, Math.min(1f, k));
            beamOf(c, tx, ty, hx, hy, 0x5FE8FF, now);
            shield(c, 1f, (int) (255 * (0.8 - t) / 0.35), 0x8FF6FF, true);
        }
        if (resolvedOk && t > 0.6) {
            float f = (float) ((t - 0.6) / 0.8);
            Fx.glow(c, fx + 40 * u, fy, (90 + 130 * f) * u, ((int) (220 * (1 - f)) << 24) | 0xFFB060);
            fire(c, fx + 46 * u, fy, (90 + 90 * f) * u, f, 60f, 255);
            fire(c, fx + 120 * u, fy + 16 * u, (50 + 70 * f) * u, f * 1.25f - 0.2f, 200f, 255);
        }
    }

    /** A beam: coloured sheath, white core, and a wisp of lightning wound round it. */
    private void beamOf(Canvas c, float x0, float y0, float x1, float y1, int rgb, double now) {
        lines.line(x0, y0, 9f * u, 0xB0000000 | rgb, x1, y1, 9f * u, 0xB0000000 | rgb, 16f * u);
        lines.line(x0, y0, 4.5f * u, 0xFFFFFFFF, x1, y1, 4.5f * u, 0xFFFFFFFF, 5f * u);
        bolt(x0, y0, x1, y1, 8, 34f * u, (int) (now * 24), 1.3f, 0xE0FFFFFF, 0x60000000 | rgb);
        lines.flush(c);
    }

    private void drawMoon(Canvas c, double now) {
        // The moon swings between you and the fleet; their fire splashes on it.
        double t = now - pieceAAt;
        float in = smooth((float) (t / 3.0)) * smooth((float) ((22 - t) / 3.0));
        float mw = Math.round(620f * u);
        float x = lerp(w + 40 * u, w * 0.50f, in);
        float y = h * 0.52f - mw / 2f;
        if (moonBmp != null) {
            rf.set(x, y, x + mw, y + mw);
            c.drawBitmap(moonBmp, null, rf, bp);
        }
        double age = now - ambientShot;
        if (age > 0.1 && age < 0.7 && in > 0.8f) {
            float f = (float) ((age - 0.1) / 0.6);
            float hx = x + mw * 0.80f;
            float hy = y + mw * (0.3f + 0.4f * hash((int) (ambientShot * 10)));
            Fx.glow(c, hx, hy, (50 + 50 * f) * u, ((int) (200 * (1 - f)) << 24) | 0xFFB060);
            fire(c, hx, hy, (40 + 44 * f) * u, f, 110f, 255);
        }
    }

    private void drawTether(Canvas c, double now) {
        // Bold: a crackling tow-line from the jump ring to the flagship.
        float x0 = shipX - shipW * 0.5f + shipW * StarshipArt.SIDE_REACTOR_X;
        float y0 = shipY - shipH * 0.3f;
        float x1 = flagX() + flagW * 0.45f;
        float y1 = flagY() + flagH * 0.7f;
        int seed = (int) (now * 18);
        bolt(x0, y0, x1, y1, 8, 22f * u, seed, 3.2f, 0xFFF0FEFF, 0x706FF0FF);
        bolt(x0, y0, x1, y1, 8, 46f * u, seed + 500, 1.2f, 0xC0BFF6FF, 0x406FF0FF);
        lines.flush(c);
        Fx.glow(c, x1, y1, (62f + 14f * hash(seed)) * u, 0xC06FF0FF);
        Fx.glow(c, x0, y0, 40f * u, 0x906FF0FF);
    }

    @Override
    void drawResolve(Canvas c, float t) {
        // The jump: the ship stretches into a line of light and the screen goes white.
        exitK = t;
        resolveAt = g.now();
        charge = 100f;
        float a = clamp01((t - 0.6f) / 0.4f);
        Fx.glow(c, shipX, shipY, (200 + 1400 * t * t) * u, ((int) (230 * clamp01(t * 1.4f)) << 24) | 0xDFFBFF);
        float reach = (300f + 2200f * t * t) * u;
        int col = ((int) (235 * clamp01(t * 2f)) << 24) | 0xE8FDFF;
        lines.line(shipX - reach, shipY, 0.6f * u, 0x00E8FDFF, shipX, shipY, (3f + 16f * t) * u, col, (6f + 20f * t) * u);
        lines.line(shipX, shipY, (3f + 16f * t) * u, col, shipX + reach, shipY, 0.6f * u, 0x00E8FDFF, (6f + 20f * t) * u);
        lines.flush(c);
        if (pieceB == 1) {
            Fx.glow(c, flagX() + flagW * 0.5f, flagY() + flagH * 0.6f,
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

    /* ================================================================ backdrop ===== */

    /** The sun stands small and white between the two sides, so each side's bows are lit and its sterns are not. */
    private static final float SUN_X = 0.435f;
    private static final float SUN_Y = 0.155f;

    private static StarshipArt.Light sunFor(float x, float y, float z) {
        return new StarshipArt.Light().from(x, y, z);
    }

    private static StarshipArt.Light heroLight() {
        StarshipArt.Light l = sunFor(0.40f, -0.72f, 0.50f);
        StarshipArt.Light.put(l.key, 1.42f, 1.34f, 1.24f);
        StarshipArt.Light.put(l.amb, 0.13f, 0.15f, 0.25f);
        StarshipArt.Light.put(l.low, 0.16f, 0.12f, 0.14f);
        l.rim(2, 2, 0.24f, 0.20f, 0.42f);
        l.rust = 0.45f;
        return l;
    }

    /** Cruisers are built bow right and then turned round, so their sun is on the right here. */
    private static StarshipArt.Light cruiserLight() {
        StarshipArt.Light l = sunFor(0.52f, -0.70f, 0.42f);
        StarshipArt.Light.put(l.key, 1.55f, 1.42f, 1.30f);
        StarshipArt.Light.put(l.amb, 0.09f, 0.09f, 0.17f);
        StarshipArt.Light.put(l.low, 0.06f, 0.09f, 0.20f);
        l.rim(-2, 2, 0.10f, 0.14f, 0.32f);
        l.rust = 0.15f;
        return l;
    }

    private static StarshipArt.Light flagLight() {
        StarshipArt.Light l = sunFor(-0.62f, -0.62f, 0.42f);
        StarshipArt.Light.put(l.key, 1.70f, 1.52f, 1.45f);
        StarshipArt.Light.put(l.amb, 0.15f, 0.13f, 0.29f);
        StarshipArt.Light.put(l.low, 0.10f, 0.14f, 0.28f);
        l.grime = 0.18f;
        l.spec = 0.55f;
        l.rim(2, 2, 0.20f, 0.17f, 0.45f);
        return l;
    }

    private static StarshipArt.Light smallLight() {
        StarshipArt.Light l = sunFor(-0.30f, -0.80f, 0.50f);
        StarshipArt.Light.put(l.key, 1.38f, 1.24f, 1.10f);
        StarshipArt.Light.put(l.amb, 0.20f, 0.17f, 0.27f);
        StarshipArt.Light.put(l.low, 0.12f, 0.16f, 0.30f);
        l.grime = 0.2f;
        return l;
    }

    /** What the bake makes, handed over a few at a time; the rest are null. */
    private static final class Kit {
        Bitmap ship;
        Bitmap lit;
        Bitmap plume;
        Bitmap[] hoop;
        Bitmap[] fighter;
        Bitmap[] wreck;
        float[] wreckAt;
        Bitmap missile;
        Bitmap burn;
        Bitmap shot;
        Bitmap red;
        Bitmap fire;
        Bitmap back;
        Bitmap flag;
        Bitmap[] scar;
        Bitmap decoy;
        Bitmap picket;
        Bitmap[] half;
        float[] halfAt;
        Bitmap moon;
        Bitmap bubble;
        Bitmap bow;
    }

    /**
     * Paints the sprites, on the baker's thread. Between chapters it is done long before the blast doors
     * open; when the game opens straight into this chapter they arrive in the order they matter: our ship
     * (small and quick, then sharp), what is shooting at it, the sky and the fleet, then the rest.
     */
    private Object bake(int id, float u, int w, int h) {
        Kit k = new Kit();
        k.ship = StarshipArt.heroSide(Math.round(360f * u), true, heroLight());
        k.plume = flip(StarshipArt.plume(200, 44, new float[] {1f, 1f, 1f}, new float[] {0.78f, 0.66f, 1f},
                new float[] {0.40f, 0.26f, 0.95f}, 3));
        if (!baker.post(id, k)) {
            return null;
        }
        k = new Kit();
        StarshipArt.Light small = smallLight();
        k.fighter = new Bitmap[ROLLS];
        for (int i = 0; i < ROLLS; i++) {
            k.fighter[i] = StarshipArt.dart(Math.round(290f * u), -0.75f + 0.45f * i, small);
        }
        k.wreckAt = new float[3];
        k.wreck = StarshipArt.shatter(k.fighter[3], 3, 4, k.wreckAt);
        k.missile = StarshipArt.missile(Math.round(190f * u), small);
        k.burn = StarshipArt.plume(200, 44, new float[] {1f, 1f, 0.92f}, new float[] {1f, 0.66f, 0.24f},
                new float[] {0.92f, 0.22f, 0.06f}, 5);
        k.shot = StarshipArt.bolt(180, 40, new float[] {1f, 1f, 0.94f}, new float[] {1f, 0.72f, 0.28f});
        k.red = StarshipArt.bolt(150, 32, new float[] {1f, 0.90f, 0.82f}, new float[] {1f, 0.20f, 0.10f});
        k.fire = StarshipArt.fireball(128, FIRE_CELLS, 17);
        if (!baker.post(id, k)) {
            return null;
        }
        k = new Kit();
        k.ship = StarshipArt.heroSide(Math.round(720f * u), true, heroLight());
        Bitmap ship = k.ship;
        k.hoop = StarshipArt.hoop(Math.round(58f * u), Math.round(ship.getHeight() * 0.66f), heroLight());
        if (!baker.post(id, k)) {
            return null;
        }
        k = new Kit();
        k.back = buildBack(w, h, u);
        if (k.back == null || !baker.post(id, k)) {
            return null;
        }
        k = new Kit();
        k.flag = StarshipArt.choirShip(Math.round(900f * u), flagLight());
        k.scar = new Bitmap[3];
        for (int i = 0; i < 3; i++) {
            k.scar[i] = StarshipArt.scar(Math.round(110f * u), i + 1);
        }
        if (!baker.post(id, k)) {
            return null;
        }
        k = new Kit();
        k.picket = flip(StarshipArt.varrak(Math.round(250f * u), 6, 0, cruiserLight()));
        k.halfAt = new float[3];
        k.half = StarshipArt.shatter(k.picket, 3, 9, k.halfAt);
        k.decoy = buildDecoy(ship);
        k.bubble = StarshipArt.bubble(Math.round(448f * u), Math.round(260f * u), 0f);
        k.bow = StarshipArt.bubble(Math.round(448f * u), Math.round(260f * u), 1f - BOW);
        float sw = ship.getWidth();
        float sh = ship.getHeight();
        k.lit = StarshipArt.lightMask(ship, new float[] {sw * StarshipArt.SIDE_REACTOR_X, sh * 0.5f, sw * 0.20f,
                sw * StarshipArt.SIDE_REACTOR_X, sh * 0.5f, sw * 0.11f}, 0xB070E8FF);
        k.moon = buildMoon(Math.round(400f * u));
        return k;
    }

    /** Takes whatever the baker has finished, on the screen's own thread. */
    private void adopt() {
        for (Kit k = (Kit) baker.take(); k != null; k = (Kit) baker.take()) {
            shipPic = k.ship != null ? k.ship : shipPic;
            plumeBmp = k.plume != null ? k.plume : plumeBmp;
            hoopBmp = k.hoop != null ? k.hoop : hoopBmp;
            if (k.fighter != null) {
                fighterPic = k.fighter;
                wreckBmp = k.wreck;
                wreckAt = k.wreckAt;
                missileBmp = k.missile;
                burnBmp = k.burn;
                shotBmp = k.shot;
                redBmp = k.red;
                fireBmp = k.fire;
            }
            if (k.back != null) {
                back = k.back;
                backAt = g.now();
            }
            if (k.flag != null) {
                flagPic = k.flag;
                scarBmp = k.scar;
            }
            if (k.moon != null) {
                picketBmp = k.picket;
                halfBmp = k.half;
                halfAt = k.halfAt;
                decoyBmp = k.decoy;
                bubbleBmp = k.bubble;
                bowBmp = k.bow;
                shipLit = k.lit;
                moonBmp = k.moon;
            }
        }
    }

    /** Turns a sprite round to face the other way. */
    private static Bitmap flip(Bitmap src) {
        Bitmap b = Bitmap.createBitmap(src.getWidth(), src.getHeight(), Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        Matrix m = new Matrix();
        m.setScale(-1f, 1f);
        m.postTranslate(src.getWidth(), 0);
        c.drawBitmap(src, m, new Paint(Paint.FILTER_BITMAP_FLAG));
        return b;
    }

    /** Our own ship as a hologram: its light and dark in cyan, combed with scan lines. */
    private Bitmap buildDecoy(Bitmap ship) {
        int dw = Math.round(300f * u);
        int dh = Math.round(dw * StarshipArt.SIDE_ASPECT);
        Bitmap b = Bitmap.createBitmap(dw, dh, Bitmap.Config.ARGB_8888);
        new Canvas(b).drawBitmap(ship, null, new RectF(0, 0, dw, dh), new Paint(Paint.FILTER_BITMAP_FLAG));
        int[] px = new int[dw * dh];
        b.getPixels(px, 0, dw, 0, 0, dw, dh);
        for (int y = 0; y < dh; y++) {
            float line = y % 4 < 2 ? 1f : 0.45f;
            for (int x = 0; x < dw; x++) {
                int i = y * dw + x;
                int c = px[i];
                if (c >>> 24 == 0) {
                    continue;
                }
                float v = (((c >> 16) & 0xFF) * 0.35f + ((c >> 8) & 0xFF) * 0.45f + (c & 0xFF) * 0.20f) / 255f;
                // Edges shine: a projection has no inside.
                int up = y > 1 ? px[i - 2 * dw] >>> 24 : 0;
                float edge = up == 0 || (y < dh - 2 && px[i + 2 * dw] >>> 24 == 0) ? 0.55f : 0f;
                float a = (c >>> 24) / 255f * line * StarshipArt.sat(0.30f + v * 0.9f + edge);
                px[i] = StarshipArt.argb(a, 0.18f + 0.55f * v, 0.72f + 0.35f * v, 0.86f + 0.3f * v);
            }
        }
        b.setPixels(px, 0, dw, 0, 0, dw, dh);
        return b;
    }

    /**
     * Everything that never moves, painted once: a cold nebula with dust lanes, the sun, the ringed planet's
     * lit edge with furnace cities on its night side, the far line of battle, and the three cruisers.
     */
    private Bitmap buildBack(int w, int h, float u) {
        Bitmap b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        Paint f = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        // The nebula, at quarter size: it is all soft.
        int nw = w / 4;
        int nh = h / 4;
        float[] big = StarshipArt.fbm(nw, nh, 4, 2, 5, 0.55f, 41);
        float[] fine = StarshipArt.fbm(nw, nh, 9, 5, 4, 0.58f, 7);
        float[] dust = StarshipArt.fbm(nw, nh, 6, 4, 5, 0.60f, 90);
        int[] px = new int[nw * nh];
        float asp = h / (float) w;
        for (int y = 0; y < nh; y++) {
            float fy = (y + 0.5f) / nh;
            for (int x = 0; x < nw; x++) {
                int i = y * nw + x;
                float fx = (x + 0.5f) / nw;
                float dx = fx - SUN_X;
                float dy = (fy - SUN_Y) * asp;
                float sd = (float) Math.sqrt(dx * dx + dy * dy);
                float sun = (float) Math.exp(-sd * 5.5f);
                // A river of gas from the lower left up past the sun to the upper right, all threads.
                float q = (fy - (0.80f - 0.66f * fx) + (big[i] - 0.5f) * 0.95f) / 0.27f;
                float ridge = 1f - Math.abs(2f * fine[i] - 1f);
                float veil = 1f - Math.abs(2f * big[i] - 1f);
                ridge = ridge * ridge * ridge;
                float den = (float) Math.exp(-q * q) * (0.10f + 0.55f * ridge * veil + 0.55f * veil * veil * veil);
                float lane = StarshipArt.step(0.50f, 0.64f, dust[i]);
                den *= 1f - 0.90f * lane;
                // Rose where it is thick, blue in the thin parts, green-blue far out on the enemy's side.
                float rose = StarshipArt.sat(den * 1.9f - 0.25f + (dust[i] - 0.4f));
                float teal = StarshipArt.sat(1.6f * (fx - 0.50f));
                float r = 0.010f + den * (0.08f + 0.19f * rose - 0.05f * teal) + sun * (0.08f + 0.55f * den);
                float gr = 0.013f + den * (0.15f + 0.01f * rose + 0.13f * teal) + sun * (0.06f + 0.40f * den);
                float bl = 0.030f + den * (0.38f - 0.04f * rose) + sun * (0.09f + 0.40f * den);
                // Dust in front of the sun's glow is brown, not black.
                r += lane * sun * 0.10f;
                gr += lane * sun * 0.05f;
                px[i] = StarshipArt.argb(1f, r, gr, bl);
            }
        }
        Bitmap low = Bitmap.createBitmap(px, nw, nh, Bitmap.Config.ARGB_8888);
        c.drawBitmap(low, null, new RectF(0, 0, w, h), f);
        low.recycle();
        stars(c, w, h, h, 460, 66);
        // The sun.
        float sx = w * SUN_X;
        float sy = h * SUN_Y;
        int[] sun = {0xFFFFFFFF, 0xE0FFF4DC, 0x50FFDCB0, 0x00FFC890};
        f.setColor(0xFFFFFFFF);
        f.setShader(new RadialGradient(sx, sy, 120 * u, sun, new float[] {0f, 0.10f, 0.26f, 1f}, Shader.TileMode.CLAMP));
        c.drawCircle(sx, sy, 120 * u, f);
        f.setShader(new LinearGradient(sx - 330 * u, 0, sx + 330 * u, 0, new int[] {0x00FFE8C8, 0x90FFF4E0, 0x00FFE8C8},
                null, Shader.TileMode.CLAMP));
        c.drawOval(new RectF(sx - 330 * u, sy - 2.2f * u, sx + 330 * u, sy + 2.2f * u), f);
        f.setShader(null);
        Bitmap planet = buildPlanet(Math.round(1040f * u), Math.round(560f * u));
        c.drawBitmap(planet, null, new RectF(0, h - 560f * u, 1040f * u, h), f);
        planet.recycle();

        StarshipArt.Light cl = cruiserLight();
        // The far line: one small hull, used over and over at different sizes, each fainter with distance.
        Bitmap mini = flip(StarshipArt.varrak(Math.round(190f * u), 9, 0, cl));
        float[][] line = {{0.560f, 0.300f, 0.62f}, {0.622f, 0.405f, 0.46f}, {0.505f, 0.430f, 0.36f}, {0.590f, 0.500f, 0.30f},
                {0.675f, 0.236f, 0.40f}, {0.548f, 0.362f, 0.24f}, {0.462f, 0.352f, 0.20f}, {0.700f, 0.655f, 0.52f},
                {0.622f, 0.712f, 0.30f}, {0.905f, 0.560f, 0.44f}};
        for (float[] s : line) {
            float mw = mini.getWidth() * s[2];
            float mh = mini.getHeight() * s[2];
            int v = (int) (70 + 130 * s[2]);
            int hz = (int) (34 * (1f - s[2]));
            f.setColorFilter(new LightingColorFilter(0xFF000000 | (v << 16) | (v << 8) | Math.min(255, v + 20),
                    ((hz / 2) << 16) | (hz << 8) | (hz * 2)));
            c.drawBitmap(mini, null, new RectF(w * s[0], h * s[1], w * s[0] + mw, h * s[1] + mh), f);
            f.setColorFilter(null);
            tailLight(c, f, w * s[0] + mw * 0.98f, h * s[1] + mh * 0.45f, 26f * s[2] * u, 0xC0FF9A50);
        }
        mini.recycle();
        // The three cruisers of the battle group, bow to the left, engines lit. The far one keeps some haze.
        int[] wide = {380, 560, 660};
        int[] seed = {4, 2, 3};
        float[] cx = {farX(), midX(), nearX()};
        float[] cy = {farY(), midY(), nearY()};
        for (int i = 0; i < 3; i++) {
            Bitmap ship = flip(StarshipArt.varrak(Math.round(wide[i] * u), seed[i], i, cl));
            float gx = cx[i] + ship.getWidth() * 0.975f;
            float gy = cy[i] + ship.getHeight() * 0.45f;
            tailLight(c, f, gx, gy, (54f + 24f * i) * u, 0xA0FF6A28);
            f.setColorFilter(i == 0 ? new LightingColorFilter(0xFF9AA0B4, 0x00081018) : null);
            c.drawBitmap(ship, cx[i], cy[i], f);
            f.setColorFilter(null);
            for (int j = -1; j <= 1; j++) {
                tailLight(c, f, gx, gy + j * ship.getHeight() * 0.081f, (15f + 6f * i) * u, 0xF0FFD090);
            }
            ship.recycle();
        }
        return b;
    }

    private static void tailLight(Canvas c, Paint f, float x, float y, float r, int colour) {
        f.setColor(0xFFFFFFFF);
        f.setShader(new RadialGradient(x, y, r, new int[] {colour, StarshipArt.fade(colour, 0.35f), colour & 0x00FFFFFF},
                new float[] {0f, 0.35f, 1f}, Shader.TileMode.CLAMP));
        c.drawCircle(x, y, r, f);
        f.setShader(null);
    }

    /** The planet's top edge and its rings, painted at half size: {@code fw} by {@code fh} on screen. */
    private Bitmap buildPlanet(int fw, int fh) {
        int bw = fw / 2;
        int bh = fh / 2;
        float rad = bw * 0.345f;
        float cx = bw * 0.115f;
        float cy = bh * 0.985f;
        float[] band = StarshipArt.fbm(bw, bh, 3, 18, 4, 0.55f, 5);
        float[] town = StarshipArt.fbm(bw, bh, 14, 8, 3, 0.60f, 23);
        float[] grid = StarshipArt.fbm(bw, bh, 290, 160, 1, 0.60f, 29);
        // The rings' bands, thick and thin with no rhythm to them.
        float[] groove = StarshipArt.fbm(512, 1, 26, 1, 4, 0.72f, 51);
        // Toward the sun, which is a little behind the planet: most of what we see is night.
        float lx = 0.42f;
        float ly = -0.60f;
        float lz = -0.62f;
        float ct = (float) Math.cos(-0.27);
        float st = (float) Math.sin(-0.27);
        int[] px = new int[bw * bh];
        for (int y = 0; y < bh; y++) {
            for (int x = 0; x < bw; x++) {
                int i = y * bw + x;
                float dx = (x + 0.5f - cx) / rad;
                float dy = (y + 0.5f - cy) / rad;
                float d2 = dx * dx + dy * dy;
                float d = (float) Math.sqrt(d2);
                float r = 0f;
                float gr = 0f;
                float bl = 0f;
                float a = 0f;
                float in = StarshipArt.sat((1f - d) * rad);
                if (in > 0f) {
                    float nz = (float) Math.sqrt(Math.max(0f, 1f - d2));
                    float sun = dx * lx + dy * ly + nz * lz;
                    float day = StarshipArt.step(-0.06f, 0.72f, sun);
                    float tex = 0.55f + 0.65f * band[i];
                    r = day * 1.00f * tex;
                    gr = day * 0.80f * tex;
                    bl = day * 0.70f * tex;
                    // Dusk is red.
                    float dusk = StarshipArt.sat(1f - Math.abs(sun - 0.02f) / 0.16f);
                    r += dusk * 0.12f;
                    gr += dusk * 0.03f;
                    // Furnace towns on the night side, thick in places and absent in others.
                    float night = 1f - StarshipArt.step(-0.12f, 0.12f, sun);
                    float lights = night * StarshipArt.step(0.50f, 0.68f, town[i]) * StarshipArt.step(0.66f, 0.92f, grid[i]);
                    r += 0.010f + 0.95f * lights;
                    gr += 0.012f + 0.42f * lights;
                    bl += 0.028f + 0.10f * lights;
                    // Air along the lit edge.
                    float air = (1f - nz) * (1f - nz) * StarshipArt.step(-0.15f, 0.7f, dx * lx + dy * ly);
                    r += air * 0.42f;
                    gr += air * 0.50f;
                    bl += air * 0.72f;
                    a = in;
                }
                if (d > 0.995f && d < 1.07f) {
                    float halo = 1f - (d - 0.995f) / 0.075f;
                    halo = halo * halo * StarshipArt.step(-0.1f, 0.8f, dx * lx + dy * ly) * 0.75f * (1f - in);
                    r = r * in + 0.62f * halo;
                    gr = gr * in + 0.72f * halo;
                    bl = bl * in + 1.0f * halo;
                    a = Math.max(a, halo);
                    if (a > 0f && in <= 0f) {
                        r /= a;
                        gr /= a;
                        bl /= a;
                    }
                }
                // The rings, seen nearly edge-on: the far side passes behind the planet, the near side in front.
                float ex = dx * ct + dy * st;
                float ey = (-dx * st + dy * ct) / 0.20f;
                float rr = (float) Math.sqrt(ex * ex + ey * ey);
                if (rr > 1.22f && rr < 2.05f && (ey > 0f || d > 1f)) {
                    float t = (rr - 1.22f) / 0.83f;
                    float gaps = StarshipArt.step(0.28f, 0.74f, groove[Math.min(511, (int) (t * 512f))]);
                    float den = (0.14f + 0.66f * gaps) * StarshipArt.sat(t * 14f) * StarshipArt.sat((1f - t) * 9f);
                    den *= t > 0.60f && t < 0.66f ? 0.12f : 1f;
                    // The planet's shadow falls across them, away from the sun.
                    float along = -(ex * 0.62f - ey * 0.55f);
                    float across = Math.abs(ey * 0.62f + ex * 0.55f);
                    float lit = along > 0f && across < 1f ? 0.10f : 1f;
                    float ra = StarshipArt.sat(den * (ey > 0f ? 0.80f : 0.60f));
                    float v = lit * (0.50f + 0.34f * gaps);
                    float na = ra + a * (1f - ra);
                    if (na > 0f) {
                        r = (v * 0.98f * ra + r * a * (1f - ra)) / na;
                        gr = (v * 0.86f * ra + gr * a * (1f - ra)) / na;
                        bl = (v * 0.78f * ra + bl * a * (1f - ra)) / na;
                        a = na;
                    }
                }
                // Out before the sprite's right and bottom edges, so it never ends in a line.
                a *= StarshipArt.sat((bw - x) / (bw * 0.12f));
                px[i] = StarshipArt.argb(a, r, gr, bl);
            }
        }
        return Bitmap.createBitmap(px, bw, bh, Bitmap.Config.ARGB_8888);
    }

    /** The moon you can hide behind: cratered, with the sun on its left shoulder and the rest in shadow. */
    private static Bitmap buildMoon(int size) {
        java.util.Random r = new java.util.Random(31);
        float[] rough = StarshipArt.fbm(size, size, 7, 7, 5, 0.62f, 12);
        float[] mare = StarshipArt.fbm(size, size, 3, 3, 3, 0.5f, 60);
        int cn = 34;
        float[] hgt = new float[size * size];
        for (int i = 0; i < hgt.length; i++) {
            hgt[i] = rough[i] * 0.050f;
        }
        for (int k = 0; k < cn; k++) {
            float a = r.nextFloat() * 6.2832f;
            float d = (float) Math.sqrt(r.nextFloat()) * 0.46f;
            float cr = 0.012f + 0.085f * r.nextFloat() * r.nextFloat();
            float cx = 0.5f + (float) Math.cos(a) * d;
            float cy = 0.5f + (float) Math.sin(a) * d;
            int x0 = Math.max(0, (int) ((cx - cr * 1.5f) * size));
            int x1 = Math.min(size - 1, (int) ((cx + cr * 1.5f) * size));
            int y0 = Math.max(0, (int) ((cy - cr * 1.5f) * size));
            int y1 = Math.min(size - 1, (int) ((cy + cr * 1.5f) * size));
            for (int y = y0; y <= y1; y++) {
                for (int x = x0; x <= x1; x++) {
                    float dx = ((x + 0.5f) / size - cx) / cr;
                    float dy = ((y + 0.5f) / size - cy) / cr;
                    float q = (float) Math.sqrt(dx * dx + dy * dy);
                    float bowl = q < 1f ? -(1f - q * q) * 0.42f : 0f;
                    float lip = Math.max(0f, 1f - Math.abs(q - 1.05f) * 2.8f) * 0.16f;
                    hgt[y * size + x] += (bowl + lip) * cr;
                }
            }
        }
        int[] px = new int[size * size];
        for (int y = 1; y < size - 1; y++) {
            for (int x = 1; x < size - 1; x++) {
                int i = y * size + x;
                float dx = ((x + 0.5f) / size - 0.5f) * 2.04f;
                float dy = ((y + 0.5f) / size - 0.5f) * 2.04f;
                float d2 = dx * dx + dy * dy;
                float cov = StarshipArt.sat((1f - (float) Math.sqrt(d2)) * size * 0.5f);
                if (cov <= 0f) {
                    continue;
                }
                float nz = (float) Math.sqrt(Math.max(0f, 1f - d2));
                float nx = dx + (hgt[i - 1] - hgt[i + 1]) * size * 0.9f;
                float ny = dy + (hgt[i - size] - hgt[i + size]) * size * 0.9f;
                float sun = StarshipArt.sat(nx * -0.66f + ny * -0.60f + nz * 0.42f);
                float low = StarshipArt.sat(ny) * 0.07f;
                float v = (0.52f + 0.5f * rough[i]) * (0.72f + 0.42f * mare[i]);
                float edge = (1f - nz) * (1f - nz) * 0.10f;
                px[i] = StarshipArt.argb(cov, v * (0.025f + 1.14f * sun) + low * 0.8f + edge * 0.5f,
                        v * (0.028f + 1.05f * sun) + low * 0.7f + edge * 0.6f, v * (0.050f + 0.95f * sun) + low + edge);
            }
        }
        return Bitmap.createBitmap(px, size, size, Bitmap.Config.ARGB_8888);
    }
}

package com.codex.waterrowerdiagnostic;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LightingColorFilter;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.Shader;

/**
 * Chapter 5, THE CLOSING THROAT: Wedge's nine-second wormhole is collapsing from the back forward,
 * and the Rusty Oar has to outrow it.
 *
 * <p>The camera rides behind the ship down a bending tunnel of violet and teal rings. The rings
 * stream past at the boat's coasted speed, every catch fires a bright pulse ring off the bow down the
 * tunnel, and the engines flare on the drive. Behind, the COLLAPSE gains on anything below your usual
 * pace: the nearest rings crack white-hot and the edges of the screen close in.
 *
 * <p>The action loop: chunks of broken tunnel wall tumble up the pipe at you, most of them on a
 * collision course. Every drive fires a bow bolt down the tunnel at the most dangerous one - a typical
 * stroke shatters a chunk, a weak one only cracks it, a big one (1.3x typical) fires a second bolt.
 * A chunk that gets through hits the hull and costs ground to the collapse. Every 16-24 s a WALL SLAB
 * comes down that takes two good strokes. Throats - rings that pinch shut - are held-power challenges
 * (and each drive's bolt pries at the clamps); at the fork the legs choose the gold shortcut or the
 * long main throat.
 */
final class StarshipWormhole extends StarshipScene {

    private static final int EV_THROAT = 1;
    private static final float[] THROAT_AT = {0.11f, 0.22f, 0.34f, 0.58f, 0.66f, 0.78f, 0.90f};
    private static final String[] SMASH_WORDS = {"SHATTERED!", "SMASH!", "CRACK-BOOM!", "SHARDS!", "SPLINTERED!",
            "GRAVEL!"};
    private static final String[] CHAIN = {"", "", "DOUBLE!", "TRIPLE!", "CHAIN x4", "CHAIN x5", "CHAIN x6",
            "CHAIN x7", "UNSTOPPABLE!"};
    /* tunnel junk: z, offset from the tunnel's centre in tunnel radii, size in tunnel radii */
    private static final int JN = 6;
    private static final int BN = 6;
    private static final float BOLT_V = 85f;
    private static final int T_FREE = -1;
    private static final int T_CLAMP = 100;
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
    private final Bitmap[] junkBmp = new Bitmap[3];
    private Bitmap slabBmp;
    private static LightingColorFilter shardTint;
    private static LightingColorFilter blackTint;
    private static LightingColorFilter goldTint;
    private static LightingColorFilter hitTint;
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
    private float thKick;
    private boolean wasPlay;
    private double nextJunkAt;
    private double nextSlabAt;
    private double hitAt = -10;
    private double impactSaidAt = -100;
    private double muzzleAt = -10;
    private float muzzleK = 1f;
    private int smashed;
    private int combo;
    private double lastSmashAt = -100;
    private int clampNext;

    private final boolean[] jOn = new boolean[JN];
    private final boolean[] jSlab = new boolean[JN];
    private final boolean[] jAimed = new boolean[JN];
    private final boolean[] jPassed = new boolean[JN];
    private final float[] jZ = new float[JN];
    private final float[] jOx = new float[JN];
    private final float[] jOy = new float[JN];
    private final float[] jR = new float[JN];
    private final float[] jRot = new float[JN];
    private final float[] jSpin = new float[JN];
    private final float[] jHp = new float[JN];
    private final float[] jHitT = new float[JN];
    private final int[] jSkin = new int[JN];

    private final boolean[] bOn = new boolean[BN];
    private final int[] bT = new int[BN];
    private final float[] bZ = new float[BN];
    private final float[] bZ0 = new float[BN];
    private final float[] bOx = new float[BN];
    private final float[] bOy = new float[BN];
    private final float[] bOx0 = new float[BN];
    private final float[] bOy0 = new float[BN];
    private final float[] bK = new float[BN];
    private int bNext;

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
        junkBmp[0] = StarshipArt.asteroid(Math.round(300f * u), 31);
        junkBmp[1] = StarshipArt.asteroid(Math.round(300f * u), 47);
        // junkBmp[2] (the old slab rock) is gone: a slab is drawn from slabBmp, a wall plate.
        slabBmp = buildSlab(Math.round(720f * u));
        if (shardTint == null) {
            // Warm tan rock (round 2): the old violet tint vanished into the violet tunnel.
            shardTint = new LightingColorFilter(0xFFFFE2C4, 0x30180A);
            blackTint = new LightingColorFilter(0x000000, 0x06030C);
            goldTint = new LightingColorFilter(0xFFFFD890, 0x342000);
            hitTint = new LightingColorFilter(0xFFFFFFFF, 0x806040);
        }
    }

    @Override
    void release() {
        back = null;
        shipBmp = null;
        junkBmp[0] = null;
        junkBmp[1] = null;
        junkBmp[2] = null;
        slabBmp = null;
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
        thKick = 0;
        piece = 0;
        exitK = 0;
        smashed = 0;
        combo = 0;
        wasPlay = false;
        nextJunkAt = g.now() + 0.3;
        nextSlabAt = g.now() + 14;
        for (int i = 0; i < JN; i++) {
            jOn[i] = false;
        }
        for (int i = 0; i < BN; i++) {
            bOn[i] = false;
        }
        // A chunk is already tumbling up the pipe when the doors open.
        spawnJunk(false, ZMAX - 6f);
    }

    /* ================================================================ simulation ===== */

    @Override
    void step(float dt, float prog) {
        this.prog = prog;
        double now = g.now();
        boolean play = g.inPlay();
        if (play && !wasPlay) {
            nextJunkAt = now + 1.2;
            nextSlabAt = now + 14;
        }
        wasPlay = play;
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
        // The afterburner rushes the walls and streaks past; junk and the throat keep their own speed.
        float rush = flow * (1f + 0.9f * boost);
        travel += rush * dt;
        spin += dt * (0.15f + 0.25f * push);
        for (int i = 0; i < STREAKS; i++) {
            sz[i] -= rush * 1.7f * dt;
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
        thKick = Math.max(0f, thKick - dt * 0.9f);
        if (g.eventId() == EV_THROAT) {
            float f = g.eventFrac();
            float target = lerp(0.78f, 0.33f, clamp01((g.eventLive() - 0.7f) / 0.35f));
            thShrink += (target - thShrink) * Math.min(1f, dt * 2f);
            thZ = lerp(ZMAX - 1f, SHIP_Z - 0.2f, f);
            thR = Math.min(1f, 1f - thShrink * smooth(f) + thKick);
        } else if (thActive) {
            thZ -= flow * dt;
            if (thZ < 0.7f) {
                thActive = false;
            }
        }
        // Hot debris from the collapse overtakes us when it is close.
        float ck = clamp01((45f - gap) / 35f);
        if (ck > 0 && rnd.nextFloat() < dt * 14f * ck) {
            float a = rnd.nextFloat() * 6.2832f;
            float ex = vpX + (float) Math.cos(a) * w * 0.62f;
            float ey = vpY + (float) Math.sin(a) * h * 0.62f;
            g.fx.spawn(ex, ey, (vpX - ex) * 1.6f, (vpY - ey) * 1.6f, 0.45f, (4f + 4f * rnd.nextFloat()) * u,
                    rnd.nextBoolean() ? 0xFFFFC890 : 0xFFE0B0FF, false);
        }
        stepJunk(dt, now, flow, play, gold);
        stepBolts(dt, now);
    }

    /* ================================================================ junk ===== */

    private float scaleAt(float z) {
        return R * focal / z;
    }

    private float shipOx(float z) {
        return (shipX() - cx(z)) / scaleAt(z);
    }

    private float shipOy(float z, float dy) {
        return (shipY() + dy - cy(z)) / (scaleAt(z) * OVAL);
    }

    /**
     * Drawn size: true perspective, but never under a floor that grows steadily as the chunk closes.
     * In true perspective a chunk was a dot for most of its approach and only became something just
     * before it hit (round-2 film); now a rock is ~100 px across when it appears and ~220 px at the
     * ship, and a slab is a wall ~230 px wide growing to ~800.
     */
    private float drawR(int i) {
        float z = jZ[i];
        float t = clamp01((z - SHIP_Z) / (ZMAX - 1.5f - SHIP_Z));
        float floor = jSlab[i] ? (72f + 170f * (1f - t)) * u : (jR[i] / 0.12f) * (48f + 62f * (1f - t)) * u;
        return Math.max(jR[i] * scaleAt(z), floor);
    }

    private float jx(int i) {
        return cx(jZ[i]) + jOx[i] * scaleAt(jZ[i]);
    }

    private float jy(int i) {
        return cy(jZ[i]) + jOy[i] * scaleAt(jZ[i]) * OVAL;
    }

    private void spawnJunk(boolean slab, float z) {
        int i = -1;
        for (int k = 0; k < JN; k++) {
            if (!jOn[k]) {
                i = k;
                break;
            }
        }
        if (i < 0) {
            return;
        }
        jOn[i] = true;
        jSlab[i] = slab;
        jZ[i] = z;
        jPassed[i] = false;
        jHitT[i] = 0;
        jAimed[i] = slab || rnd.nextFloat() < 0.7f;
        if (jAimed[i]) {
            // On a collision course with where the ship sits in the pipe.
            jOx[i] = shipOx(SHIP_Z) + (rnd.nextFloat() - 0.5f) * 0.22f;
            jOy[i] = shipOy(SHIP_Z, 0) + (rnd.nextFloat() - 0.5f) * 0.14f;
        } else {
            double a = rnd.nextFloat() * Math.PI * 2;
            float rr = 0.3f + rnd.nextFloat() * 0.4f;
            jOx[i] = (float) Math.cos(a) * rr;
            jOy[i] = (float) Math.sin(a) * rr;
        }
        jR[i] = slab ? 0.30f : 0.09f + rnd.nextFloat() * 0.06f;
        int ng = Math.min(2, g.ng());
        jHp[i] = slab ? 1.9f + 0.35f * ng : ng > 0 ? 1.05f : 0.8f;
        // A wall rocks a little as it comes; a rock tumbles.
        jRot[i] = slab ? (rnd.nextFloat() - 0.5f) * 14f : rnd.nextFloat() * 360f;
        jSpin[i] = slab ? 0f : (rnd.nextBoolean() ? 1f : -1f) * (40f + rnd.nextFloat() * 90f);
        jSkin[i] = slab ? 0 : rnd.nextInt(2);
    }

    private void stepJunk(float dt, double now, float flow, boolean play, boolean gold) {
        boolean calm = play && !g.decisionActive() && !(piece != 0 && now - pieceAt < 5) && exitK == 0
                && prog < 0.97f;
        boolean throat = g.eventId() == EV_THROAT;
        int alive = 0;
        for (int i = 0; i < JN; i++) {
            if (jOn[i]) {
                alive++;
            }
        }
        int max = (throat ? 1 : 3) + (g.ng() > 0 ? 1 : 0);
        if (calm && now >= nextSlabAt && alive < JN && !throat) {
            nextSlabAt = now + lerp(24f, 16f, prog) + rnd.nextFloat() * 4f;
            spawnJunk(true, ZMAX - 1.5f);
            g.sayAction(StarshipLines.EV_D, 30);
        } else if (calm && now >= nextJunkAt && alive < max) {
            nextJunkAt = now + lerp(3.4f, 2.3f, prog) + rnd.nextFloat() * 1.1f;
            spawnJunk(false, ZMAX - 1.5f);
        }
        float close = 5f + 0.18f * flow;
        float bw = shipBmp.getWidth();
        float bh = shipBmp.getHeight();
        for (int i = 0; i < JN; i++) {
            if (!jOn[i]) {
                continue;
            }
            jZ[i] -= close * (jSlab[i] ? 0.72f : 1f) * dt;
            jRot[i] += jSpin[i] * dt;
            jHitT[i] = Math.max(0f, jHitT[i] - dt);
            if (!jPassed[i] && jZ[i] <= SHIP_Z + 0.4f) {
                jPassed[i] = true;
                float x = jx(i);
                float y = jy(i);
                float rr = jR[i] * scaleAt(jZ[i]);
                float dx = Math.abs(x - shipX());
                float dy = Math.abs(y - shipY());
                if (dx < bw * 0.40f + rr * 0.5f && dy < bh * 0.42f + rr * 0.5f) {
                    impact(i, x, y);
                    continue;
                } else if (dx < bw * 0.9f && dy < bh * 0.9f && play) {
                    g.pop("NEAR MISS!", x, Math.max(y - rr, g.bandHeight() + 190f * u), 0xFFE6EDF7, 28f);
                }
            }
            if (jZ[i] < 1.3f) {
                jOn[i] = false;
            }
        }
    }

    private void impact(int i, float x, float y) {
        double now = g.now();
        boolean slab = jSlab[i];
        jOn[i] = false;
        hitAt = now;
        g.boom(x, y, (slab ? 150f : 80f) * u, 0xFF6A4A9A);
        g.damage(slab ? 3f : 1.2f);
        gap = Math.max(8f, gap - (slab ? 12f : 6f));
        g.hitStop = Math.max(g.hitStop, slab ? 0.14f : 0.07f);
        g.shake.kick((slab ? 20f : 12f) * u);
        g.pop(slab ? "SLAB HIT!" : "IMPACT!", x, Math.max(y - 120f * u, g.bandHeight() + 190f * u), 0xFFF0655D,
                slab ? 44f : 36f);
        if (now - impactSaidAt > 25 && !g.eventActive()) {
            impactSaidAt = now;
            g.say(StarshipLines.EV_C, StarshipGame.PR_REACT);
        }
    }

    /** The chunk the next bolt should go for: whatever is about to hit us, slabs first. */
    private int pickJunk(int skip) {
        int best = -1;
        float bestScore = -1e9f;
        for (int i = 0; i < JN; i++) {
            if (!jOn[i] || jPassed[i] || i == skip || jZ[i] > ZMAX - 2.5f) {
                continue;
            }
            float pending = 0;
            for (int b = 0; b < BN; b++) {
                if (bOn[b] && bT[b] == i) {
                    pending += bK[b];
                }
            }
            if (pending >= jHp[i]) {
                continue;
            }
            float score = (jAimed[i] ? 1000f : 0f) + (jSlab[i] ? 400f : 0f) - jZ[i] * 10f;
            if (score > bestScore) {
                bestScore = score;
                best = i;
            }
        }
        return best;
    }

    /* ================================================================ the stroke ===== */

    @Override
    void onFire(float k) {
        if (!g.inPlay() || exitK > 0) {
            return;
        }
        double now = g.now();
        float kk = Math.min(2f, k);
        boolean throat = g.eventId() == EV_THROAT && thActive;
        int t = pickJunk(-1);
        if (t >= 0 || throat) {
            muzzleAt = now;
            muzzleK = kk;
            g.shake.kick((2f + 2.5f * kk) * u);
        }
        if (t >= 0 && (!throat || jZ[t] < 16f || jSlab[t])) {
            fireBolt(t, kk);
            if (kk >= 1.3f) {
                int t2 = pickJunk(t);
                fireBolt(t2 >= 0 ? t2 : throat ? T_CLAMP + (clampNext++ & 3) : t, kk * 0.7f);
            }
        } else if (throat) {
            // Nothing close: the bolts pry at the clamps squeezing the throat.
            fireBolt(T_CLAMP + (clampNext++ & 3), kk);
            if (kk >= 1.3f) {
                fireBolt(T_CLAMP + (clampNext++ & 3), kk * 0.7f);
            }
        } else {
            // A clear pipe: the stroke goes to the engines - and something ahead comes loose sooner.
            afterburn(kk, shipX(), shipY(), shipX(), shipY() - 190f * u);
            if (!g.decisionActive()) {
                nextJunkAt = Math.min(nextJunkAt, now + 1.4);
            }
        }
    }

    private void fireBolt(int t, float k) {
        int i = -1;
        for (int j = 0; j < BN; j++) {
            if (!bOn[j]) {
                i = j;
                break;
            }
        }
        if (i < 0) {
            i = bNext;
            bNext = (bNext + 1) % BN;
        }
        float bh = shipBmp.getHeight();
        float z0 = SHIP_Z + 0.25f;
        bOn[i] = true;
        bT[i] = t;
        bK[i] = k;
        bZ[i] = z0;
        bZ0[i] = z0;
        bOx0[i] = shipOx(z0) + (k >= 1.3f && (bNext & 1) == 1 ? 0.04f : 0f);
        bOy0[i] = shipOy(z0, -bh * 0.30f);
        bOx[i] = bOx0[i];
        bOy[i] = bOy0[i];
    }

    private void stepBolts(float dt, double now) {
        for (int i = 0; i < BN; i++) {
            if (!bOn[i]) {
                continue;
            }
            bZ[i] += BOLT_V * dt;
            int t = bT[i];
            float tz;
            float tox;
            float toy;
            if (t >= 0 && t < JN && jOn[t] && !jPassed[t]) {
                tz = jZ[t];
                tox = jOx[t];
                toy = jOy[t];
            } else if (t >= T_CLAMP && thActive) {
                float th = (t - T_CLAMP) * 1.5708f + 0.785f + spin * 2f;
                tz = Math.max(0.7f, thZ);
                tox = (float) Math.cos(th) * thR;
                toy = (float) Math.sin(th) * thR;
            } else {
                if (bT[i] != T_FREE) {
                    // Its target is gone: fly on into the light from here.
                    bT[i] = T_FREE;
                    bZ0[i] = bZ[i] - 0.01f;
                    bOx0[i] = bOx[i];
                    bOy0[i] = bOy[i];
                }
                tz = ZMAX;
                tox = bOx0[i] * 0.5f;
                toy = bOy0[i] * 0.5f;
            }
            float f = clamp01((bZ[i] - bZ0[i]) / Math.max(0.5f, tz - bZ0[i]));
            bOx[i] = lerp(bOx0[i], tox, f);
            bOy[i] = lerp(bOy0[i], toy, f);
            if (bZ[i] < tz) {
                continue;
            }
            bOn[i] = false;
            float x = cx(tz) + tox * scaleAt(tz);
            float y = cy(tz) + toy * scaleAt(tz) * OVAL;
            if (bT[i] == T_FREE) {
                g.sparks(x, y, 4, 120f * u, 0xFFDFFBFF);
            } else if (bT[i] >= T_CLAMP) {
                thKick = Math.min(0.25f, thKick + 0.07f * bK[i]);
                g.sparks(x, y, 10, 300f * u, 0xFFFFC070);
                g.pop("PRY!", x, Math.max(y - 40f * u, g.bandHeight() + 190f * u), 0xFFFFD27A, 24f);
            } else {
                hitJunk(t, bK[i], x, y);
            }
        }
    }

    private void hitJunk(int t, float k, float x, float y) {
        double now = g.now();
        float rr = drawR(t) * (jSlab[t] ? 0.85f : 0.8f);
        jHp[t] -= k;
        jHitT[t] = 0.12f;
        float py = Math.max(y - rr - 40f * u, g.bandHeight() + 190f * u);
        if (jHp[t] > 0) {
            // Cracked, not broken: it spins harder and keeps coming.
            jSpin[t] *= 1.6f;
            g.sparks(x, y, 10, 360f * u, 0xFFE0C8FF);
            g.pop(jSlab[t] ? "CRACKED!" : "CHIPPED", x, py, 0xFFE0C8FF, jSlab[t] ? 30f : 24f);
            return;
        }
        boolean slab = jSlab[t];
        boolean gold = piece == 1 && now - pieceAt < 30;
        jOn[t] = false;
        smashed++;
        combo = now - lastSmashAt < 4.5 ? combo + 1 : 1;
        lastSmashAt = now;
        g.boom(x, y, Math.max(34f * u, rr * (slab ? 1.1f : 0.9f)), gold ? 0xFFFFD070 : 0xFF8A6AD0);
        for (int j = 0; j < (slab ? 10 : 5); j++) {
            double a = rnd.nextFloat() * Math.PI * 2;
            float sp0 = (300f + rnd.nextFloat() * 500f) * u;
            g.debris(x, y, (float) Math.cos(a) * sp0, (float) Math.sin(a) * sp0, (5f + rnd.nextFloat() * 7f) * u,
                    gold ? 0xFFE8C060 : 0xFF7A62B0);
        }
        g.hitStop = Math.max(g.hitStop, slab ? 0.12f : 0.04f);
        g.shake.kick((slab ? 14f : 4f + 2f * k) * u);
        int pts = slab ? 80 : jZ[t] < 12f ? 30 : 20;
        if (gold) {
            pts *= 2;
        }
        g.addScore(pts, -1, 0);
        if (slab) {
            g.pop("SLAB DOWN!", x, py, 0xFFFFD27A, 44f);
            g.say(StarshipLines.BIG_HIT, StarshipGame.PR_REACT);
        } else {
            g.pop(jZ[t] < 12f ? "CLOSE CALL!" : SMASH_WORDS[rnd.nextInt(SMASH_WORDS.length)], x, py,
                    gold ? 0xFFFFD070 : 0xFFD8C8FF, jZ[t] < 12f ? 34f : 30f);
            if (rnd.nextInt(3) == 0) {
                g.sayAction(StarshipLines.HIT, 16);
            }
        }
        if (combo >= 2) {
            g.pop(CHAIN[Math.min(combo, CHAIN.length - 1)], x, py + 46f * u, 0xFF7CF29A, 28f);
            g.addScore(Math.min(50, 10 * combo), -1, 0);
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
        drawJunk(c, now, gold);
        drawBolts(c);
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
        float len = 1.6f + 3f * push + 5f * boost;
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

    private void drawJunk(Canvas c, double now, boolean gold) {
        boolean blink = (now % 0.3) < 0.18;
        // The one that will hit first carries the warning.
        int warn = -1;
        for (int i = 0; i < JN; i++) {
            if (jOn[i] && jAimed[i] && !jPassed[i] && jZ[i] < ZMAX - 2.5f && (warn < 0 || jZ[i] < jZ[warn])) {
                warn = i;
            }
        }
        // Far to near, so a near chunk sits over a far one.
        for (int pass = 0; pass < 2; pass++) {
            for (int i = 0; i < JN; i++) {
                if (!jOn[i] || (jZ[i] > 14f) != (pass == 0)) {
                    continue;
                }
                float z = jZ[i];
                float rr = drawR(i);
                float x = jx(i);
                float y = jy(i);
                float fade = clamp01((ZMAX - 1f - z) / 2f);
                boolean slab = jSlab[i];
                boolean threat = jAimed[i] && !jPassed[i];
                // A hot halo on anything on a collision course; a faint cool one on the strays.
                int glow = threat ? 0xFF5A30 : gold ? 0xFFD070 : 0x9A80FF;
                Fx.glow(c, x, y, rr * (slab ? 2.3f : 1.75f), ((int) ((threat ? 200 : 100) * fade) << 24) | glow);
                c.save();
                float half;
                float halfH;
                if (slab) {
                    c.rotate(jRot[i] + 5f * (float) Math.sin(now * 1.4 + i), x, y);
                    half = rr * 1.6f;
                    halfH = half * slabBmp.getHeight() / (float) slabBmp.getWidth();
                    rf.set(x - half, y - halfH, x + half, y + halfH);
                    bp.setColorFilter(jHitT[i] > 0 ? hitTint : null);
                    bp.setAlpha((int) (255 * fade));
                    c.drawBitmap(slabBmp, null, rf, bp);
                    halfH *= 0.9f;
                } else {
                    c.rotate(jRot[i], x, y);
                    Bitmap bmp = junkBmp[jSkin[i]];
                    // A near-black silhouette a size up behind the rock, so it reads on the bright rings.
                    float ro = rr * 1.17f;
                    rf.set(x - ro, y - ro, x + ro, y + ro);
                    bp.setColorFilter(blackTint);
                    bp.setAlpha((int) (235 * fade));
                    c.drawBitmap(bmp, null, rf, bp);
                    rf.set(x - rr, y - rr, x + rr, y + rr);
                    bp.setColorFilter(jHitT[i] > 0 ? hitTint : gold ? goldTint : shardTint);
                    bp.setAlpha((int) (255 * fade));
                    c.drawBitmap(bmp, null, rf, bp);
                    half = rr * 0.86f;
                    halfH = half;
                }
                bp.setAlpha(255);
                bp.setColorFilter(null);
                c.restore();
                if (threat && z < ZMAX - 2.5f) {
                    // On a collision course: red brackets that close in with it.
                    float bxr = half + 12f * u;
                    float byr = halfH + 12f * u;
                    float arm = Math.max(16f * u, Math.min(bxr, byr) * 0.4f);
                    sp.setColor(i == warn && blink ? 0xFFFFFFFF : 0xFFFF5A40);
                    sp.setStrokeWidth(5f * u);
                    for (int q = 0; q < 4; q++) {
                        float sx = (q & 1) == 0 ? -1f : 1f;
                        float sy = (q & 2) == 0 ? -1f : 1f;
                        float cxq = x + sx * bxr;
                        float cyq = y + sy * byr;
                        c.drawLine(cxq, cyq, cxq - sx * arm, cyq, sp);
                        c.drawLine(cxq, cyq, cxq, cyq - sy * arm, sp);
                    }
                }
                if (slab && !jPassed[i]) {
                    // Hit points: a bar under the slab.
                    float full = 1.9f + 0.35f * Math.min(2, g.ng());
                    float bw = Math.max(120f * u, half);
                    float by = y + halfH + 18f * u;
                    p.setStyle(Paint.Style.FILL);
                    p.setColor(0xE0100818);
                    c.drawRect(x - bw / 2f - 3f * u, by - 3f * u, x + bw / 2f + 3f * u, by + 13f * u, p);
                    p.setColor(0xFFFF7A50);
                    c.drawRect(x - bw / 2f, by, x - bw / 2f + bw * clamp01(jHp[i] / full), by + 10f * u, p);
                }
                // The chunk that will hit first is labelled, and a wall always is (it replaced the
                // SLAB INCOMING! callout, which landed on top of this label).
                if (i == warn || (slab && threat && z < ZMAX - 2.5f)) {
                    float ly = Math.max(y - halfH - 30f * u, g.bandHeight() + 170f * u);
                    g.tag(c, slab ? "WALL INCOMING!" : "INCOMING!", x, ly, slab ? 32f : 24f,
                            blink ? 0xFFFF6A4A : 0xFFFFE6D8);
                }
            }
        }
    }

    /** A slab of tunnel wall: a wide, dark, jagged plate with a lit teal conduit and hot cracks. Built once. */
    private Bitmap buildSlab(int wpx) {
        int hpx = Math.max(8, Math.round(wpx * 0.52f));
        Bitmap b = Bitmap.createBitmap(wpx, hpx, Bitmap.Config.ARGB_8888);
        Canvas c = new Canvas(b);
        Paint q = new Paint(Paint.ANTI_ALIAS_FLAG);
        java.util.Random r = new java.util.Random(91);
        float bw = wpx;
        float bh = hpx;
        float m = bw * 0.035f;
        Path o = new Path();
        int n = 9;
        o.moveTo(m, bh * 0.26f);
        for (int i = 1; i <= n; i++) {
            o.lineTo(m + (bw - 2 * m) * i / n, bh * (0.08f + r.nextFloat() * 0.16f));
        }
        o.lineTo(bw - m * 0.6f, bh * (0.40f + r.nextFloat() * 0.12f));
        o.lineTo(bw - m * 1.4f, bh * 0.70f);
        for (int i = n; i >= 0; i--) {
            o.lineTo(m + (bw - 2 * m) * i / n, bh * (0.80f + r.nextFloat() * 0.13f));
        }
        o.lineTo(m * 0.5f, bh * 0.56f);
        o.close();
        // The silhouette: a thick near-black border.
        q.setStyle(Paint.Style.STROKE);
        q.setStrokeJoin(Paint.Join.ROUND);
        q.setStrokeWidth(bh * 0.07f);
        q.setColor(0xFF06030A);
        c.drawPath(o, q);
        q.setStyle(Paint.Style.FILL);
        q.setColor(0xFFFFFFFF);
        q.setShader(new LinearGradient(0, bh * 0.1f, 0, bh * 0.9f, 0xFF4C4256, 0xFF141018, Shader.TileMode.CLAMP));
        c.drawPath(o, q);
        q.setShader(null);
        c.save();
        c.clipPath(o);
        // Two structural ribs with rivets.
        for (int k = 0; k < 2; k++) {
            float ry = bh * (k == 0 ? 0.34f : 0.66f);
            q.setColor(0xFF261E30);
            c.drawRect(0, ry - bh * 0.06f, bw, ry + bh * 0.06f, q);
            q.setColor(0xFF8A7AA4);
            c.drawRect(0, ry - bh * 0.06f, bw, ry - bh * 0.045f, q);
            q.setColor(0xFFC8B8E0);
            for (int j = 0; j < 14; j++) {
                c.drawCircle(bw * (j + 0.5f) / 14f, ry, bh * 0.016f, q);
            }
        }
        // Plate seams.
        q.setStyle(Paint.Style.STROKE);
        q.setStrokeWidth(Math.max(2f, bh * 0.014f));
        q.setColor(0xFF0A0710);
        for (int j = 1; j < 6; j++) {
            float sx = bw * j / 6f + (r.nextFloat() - 0.5f) * bw * 0.04f;
            c.drawLine(sx, 0, sx + (r.nextFloat() - 0.5f) * bw * 0.02f, bh, q);
        }
        // The teal conduit the rings are made of, still lit.
        q.setStrokeCap(Paint.Cap.ROUND);
        q.setColor(0x705FF0E8);
        q.setStrokeWidth(bh * 0.07f);
        c.drawLine(bw * 0.06f, bh * 0.5f, bw * 0.94f, bh * 0.5f, q);
        q.setColor(0xFFB8FFF8);
        q.setStrokeWidth(bh * 0.022f);
        c.drawLine(bw * 0.06f, bh * 0.5f, bw * 0.94f, bh * 0.5f, q);
        // Hot cracks.
        q.setStrokeJoin(Paint.Join.ROUND);
        // Irregular: different starts, lengths and slants, from the top or the bottom edge (evenly
        // spaced cracks read as painted stripes).
        float[] startX = {0.16f, 0.41f, 0.58f, 0.83f};
        for (int k = 0; k < 4; k++) {
            Path cr = new Path();
            boolean fromTop = k != 2;
            float x0 = bw * (startX[k] + (r.nextFloat() - 0.5f) * 0.08f);
            float y0 = fromTop ? bh * 0.12f : bh * 0.88f;
            float slant = (r.nextFloat() - 0.5f) * bw * 0.05f;
            int steps = 2 + r.nextInt(3);
            cr.moveTo(x0, y0);
            for (int st = 1; st <= steps; st++) {
                x0 += slant + (r.nextFloat() - 0.5f) * bw * 0.07f;
                y0 += (fromTop ? 1f : -1f) * bh * (0.11f + r.nextFloat() * 0.08f);
                cr.lineTo(x0, y0);
            }
            q.setColor(0x80FF6A20);
            q.setStrokeWidth(bh * 0.05f);
            c.drawPath(cr, q);
            q.setColor(0xFFFFC070);
            q.setStrokeWidth(bh * 0.016f);
            c.drawPath(cr, q);
        }
        c.restore();
        // A cold rim line inside the dark border.
        q.setStrokeWidth(Math.max(2f, bh * 0.018f));
        q.setColor(0xC0D8C8FF);
        c.drawPath(o, q);
        return b;
    }

    private void drawBolts(Canvas c) {
        for (int i = 0; i < BN; i++) {
            if (!bOn[i]) {
                continue;
            }
            float z = bZ[i];
            float zt = Math.max(SHIP_Z + 0.25f, z - 3.5f);
            float x = cx(z) + bOx[i] * scaleAt(z);
            float y = cy(z) + bOy[i] * scaleAt(z) * OVAL;
            float tx = cx(zt) + bOx[i] * scaleAt(zt);
            float ty = cy(zt) + bOy[i] * scaleAt(zt) * OVAL;
            float k = Math.min(2f, bK[i]);
            float wid = Math.max(3f * u, 0.12f * focal / z * (0.7f + 0.4f * k));
            sp.setColor(0xB0A8F0FF);
            sp.setStrokeWidth(wid * 2.2f);
            c.drawLine(tx, ty, x, y, sp);
            sp.setColor(0xFFFFFFFF);
            sp.setStrokeWidth(wid);
            c.drawLine(tx, ty, x, y, sp);
            Fx.glow(c, x, y, Math.max(16f * u, wid * 3f), 0xD0BFF6FF);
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
        float thrust = Math.min(1.2f, 0.35f + 0.65f * push * Math.min(1.3f, Math.max(0.5f, g.powerK)) + 0.8f * boost);
        int hue = gold ? 0xFFD070 : boost > 0.25f ? 0x8FD8FF : 0xC890FF;
        for (int i = 0; i < 3; i++) {
            float ex = sx - bw / 2f + bw * StarshipArt.REAR_ENGINES[i * 2];
            float ey = sy - bh / 2f + bh * StarshipArt.REAR_ENGINES[i * 2 + 1];
            Fx.glow(c, ex, ey, (60 + 120 * thrust) * u * scale, ((int) (120 + 110 * thrust) << 24) | hue);
        }
        rf.set(sx - bw / 2f, sy - bh / 2f, sx + bw / 2f, sy + bh / 2f);
        bp.setColorFilter(now - hitAt < 0.14 ? hitTint : null);
        c.drawBitmap(shipBmp, null, rf, bp);
        bp.setColorFilter(null);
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
        double mz = now - muzzleAt;
        if (mz < 0.18) {
            float f = (float) (1 - mz / 0.18);
            Fx.glow(c, sx, sy - bh * 0.30f, (60f + 50f * muzzleK) * u * f, ((int) (240 * f) << 24) | 0xDFFBFF);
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
        g.label(c, "hold your usual pace", l + 16 * u, t + ph - 9 * u, 12f, 0xFF8D9BB0, Paint.Align.LEFT);
        g.label(c, "SMASHED", l + pw - 70 * u, t + ph - 9 * u, 12f, 0xFF8D9BB0, Paint.Align.RIGHT);
        n = StarshipGame.putInt(chars, 0, smashed);
        g.textPaint.setColor(0xFFF2F4FA);
        g.textPaint.setTextSize(g.dp(StarshipGame.textDp(18f)));
        g.textPaint.setTextAlign(Paint.Align.RIGHT);
        c.drawText(chars, 0, n, l + pw - 16 * u, t + ph - 8 * u, g.textPaint);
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

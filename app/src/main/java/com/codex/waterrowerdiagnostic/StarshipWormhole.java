package com.codex.waterrowerdiagnostic;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.LightingColorFilter;
import android.graphics.Paint;
import android.graphics.Path;

/**
 * Chapter 5, THE CLOSING THROAT: Wedge's nine-second wormhole is collapsing from the back forward,
 * and the Rusty Oar has to outrow it.
 *
 * <p>The camera rides behind the ship down a bending pipe of streaming plasma. The wall and its shock
 * fronts pass at the boat's coasted speed, every catch throws a bright front off the bow that lights the
 * wall as it goes, and the engines flare on the drive. Behind, the COLLAPSE gains on anything below your
 * usual pace: the pipe buckles inward, arcs crawl over it, and a torn burning edge closes in round the
 * screen.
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
    private static final int STREAKS = 36;
    private static final int PULSES = 3;
    private static final float SHIP_Z = 4f;
    private static final float GAP_MAX = 200f;

    /* the wall: a mesh this many cells round, and this many along each 16-unit length */
    private static final int COLS = 28;
    private static final int ROWS = 20;
    private static final float TILE = 16f;
    private static final float Z_NEAR = 1.9f;
    private static final int RIBBONS = 10;
    private static final int RIB_ROWS = 13;
    private static final int RIB_COLS = 3;
    private static final int SHOCKS = 5;
    private static final float SHOCK_GAP = 8.4f;
    private static final int LIGHTS = 6;
    private static final int BURSTS = 4;
    private static final int FIRE_CELLS = 8;
    private static final float SLAB_ASPECT = 0.52f;
    private static final float[] COS = new float[COLS + 1];
    private static final float[] SIN = new float[COLS + 1];

    static {
        for (int i = 0; i <= COLS; i++) {
            COS[i] = (float) Math.cos(i * Math.PI * 2 / COLS);
            SIN[i] = (float) Math.sin(i * Math.PI * 2 / COLS);
        }
    }

    private final Bitmap[] wall = new Bitmap[3];
    private Bitmap ribbonBmp;
    private Bitmap shockBmp;
    private Bitmap crustBmp;
    private Bitmap mouthBmp;
    private Bitmap coreBmp;
    private Bitmap clawBmp;
    private Bitmap fireBmp;
    private Bitmap shipLit;
    /* what is drawn; shipBmp only holds its size until the bake lands, for the hit test */
    private Bitmap shipPic;
    private Bitmap shipBmp;
    private final Bitmap[] junkBmp = new Bitmap[3];
    private Bitmap slabBmp;
    private static LightingColorFilter blackTint;
    private static android.graphics.ColorMatrixColorFilter goldTint;
    private static android.graphics.ColorMatrixColorFilter blueTint;
    private static LightingColorFilter hitTint;
    private float vpX;
    private float vpY;
    private float focal;

    /* shared by every mesh: the wall's grid or the ribbons', whichever is bigger */
    private static final int VERTS = Math.max((COLS + 1) * (ROWS + 1), RIBBONS * (RIB_ROWS + 3) * (RIB_COLS + 1));
    private final float[] verts = new float[VERTS * 2];
    private final int[] cols = new int[VERTS];
    private final StarshipArt.Strokes lines = new StarshipArt.Strokes(STREAKS + 5 * 18);
    private final float[] lx = new float[LIGHTS];
    private final float[] ly = new float[LIGHTS];
    private final float[] lz = new float[LIGHTS];
    private final float[] lk = new float[LIGHTS];
    private final float[] lr0 = new float[LIGHTS];
    private final float[] lg0 = new float[LIGHTS];
    private final float[] lb0 = new float[LIGHTS];
    private final double[] buAt = {-10, -10, -10, -10};
    private final float[] buX = new float[BURSTS];
    private final float[] buY = new float[BURSTS];
    private final float[] buR = new float[BURSTS];
    private final float[] buOx = new float[BURSTS];
    private final float[] buOy = new float[BURSTS];
    private final float[] buZ = new float[BURSTS];
    private final float[] buTurn = new float[BURSTS];
    private int buNext;
    private final int[] order = {0, 1, 2, 3, 4, 5};
    private final StarshipArt.Baker baker = new StarshipArt.Baker();
    private boolean ready;
    private double readyAt = -10;
    private float thrust;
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
        ready = false;
        // The hull's size is its hit box, so the simulation needs it now; the picture follows.
        int sw = Math.round(520f * u);
        shipBmp = Bitmap.createBitmap(sw, Math.round(sw * StarshipArt.REAR_ASPECT), Bitmap.Config.ALPHA_8);
        final float scale = u;
        baker.start(id -> bake(id, scale));
        if (blackTint == null) {
            blackTint = new LightingColorFilter(0x000000, 0x06030C);
            hitTint = new LightingColorFilter(0xFFFFFFFF, 0x806040);
            goldTint = ramp(1.30f, 0.92f, 0.42f);
            blueTint = ramp(0.62f, 0.78f, 1.35f);
        }
    }

    /** What the bake makes, handed over a few at a time; the rest are null. */
    private static final class Kit {
        final Bitmap[] wall = new Bitmap[3];
        final Bitmap[] rock = new Bitmap[2];
        Bitmap ribbon;
        Bitmap shock;
        Bitmap crust;
        Bitmap mouth;
        Bitmap core;
        Bitmap claw;
        Bitmap fire;
        Bitmap ship;
        Bitmap lit;
        Bitmap slab;
    }

    /**
     * Paints the sprites, on the baker's thread: lit per pixel, they would hold up the rower's screen for
     * seconds on this tablet. Between chapters it is done long before the blast doors open. When the game
     * opens straight into this chapter they arrive in the order they matter: our ship (small and quick,
     * then sharp), the throat, then what flies down it.
     */
    private Object bake(int id, float u) {
        Kit k = new Kit();
        k.ship = StarshipArt.heroRear(Math.round(260f * u), throatLight());
        k.core = buildCore();
        if (!baker.post(id, k)) {
            return null;
        }
        k = new Kit();
        k.ship = StarshipArt.heroRear(Math.round(520f * u), throatLight());
        Bitmap ship = k.ship;
        if (!baker.post(id, k)) {
            return null;
        }
        k = new Kit();
        k.mouth = buildMouth();
        k.ribbon = buildRibbons();
        k.shock = buildShock();
        buildWall(k.wall);
        if (!baker.post(id, k)) {
            return null;
        }
        k = new Kit();
        // Warm rock against a violet wall, or it vanishes into it.
        float[] tan = {1.10f, 0.78f, 0.52f};
        float[] rim = {1.15f, 0.86f, 1.10f};
        float[] ore = {1.00f, 0.55f, 0.16f};
        k.rock[0] = StarshipArt.rockLit(Math.round(280f * u), 2, tan, rim, ore);
        k.rock[1] = StarshipArt.rockLit(Math.round(280f * u), 4, tan, rim, ore);
        k.fire = StarshipArt.fireball(128, FIRE_CELLS, 17);
        if (!baker.post(id, k)) {
            return null;
        }
        k = new Kit();
        k.crust = buildCrust();
        k.claw = buildClaw(Math.round(200f * u));
        k.slab = buildSlab(Math.round(520f * u));
        float bw = ship.getWidth();
        float bh = ship.getHeight();
        float[] pools = new float[12];
        for (int i = 0; i < 3; i++) {
            pools[i * 3] = bw * StarshipArt.REAR_ENGINES[i * 2];
            pools[i * 3 + 1] = bh * StarshipArt.REAR_ENGINES[i * 2 + 1];
            pools[i * 3 + 2] = bw * 0.20f;
        }
        pools[9] = bw * 0.5f;
        pools[10] = bh * 0.54f;
        pools[11] = bw * 0.46f;
        k.lit = StarshipArt.lightMask(ship, pools, 0xA8C294FF);
        return k;
    }

    /** Takes whatever the baker has finished, on the screen's own thread. */
    private void adopt() {
        for (Kit k = (Kit) baker.take(); k != null; k = (Kit) baker.take()) {
            shipPic = k.ship != null ? k.ship : shipPic;
            coreBmp = k.core != null ? k.core : coreBmp;
            fireBmp = k.fire != null ? k.fire : fireBmp;
            if (k.rock[0] != null) {
                junkBmp[0] = k.rock[0];
                junkBmp[1] = k.rock[1];
            }
            if (k.wall[0] != null) {
                System.arraycopy(k.wall, 0, wall, 0, wall.length);
                mouthBmp = k.mouth;
                ribbonBmp = k.ribbon;
                shockBmp = k.shock;
                ready = true;
                readyAt = g.now();
            }
            if (k.lit != null) {
                crustBmp = k.crust;
                clawBmp = k.claw;
                slabBmp = k.slab;
                shipLit = k.lit;
            }
        }
    }

    /** Repaints by brightness alone, so the same plasma can be gold or blue. */
    private static android.graphics.ColorMatrixColorFilter ramp(float r, float gr, float b) {
        return new android.graphics.ColorMatrixColorFilter(new float[] {
                0.36f * r, 0.44f * r, 0.34f * r, 0, 0,
                0.36f * gr, 0.44f * gr, 0.34f * gr, 0, 0,
                0.36f * b, 0.44f * b, 0.34f * b, 0, 0,
                0, 0, 0, 1, 0});
    }

    @Override
    void release() {
        baker.stop();
        ready = false;
        for (int i = 0; i < wall.length; i++) {
            wall[i] = null;
        }
        ribbonBmp = null;
        shockBmp = null;
        crustBmp = null;
        mouthBmp = null;
        coreBmp = null;
        clawBmp = null;
        fireBmp = null;
        shipLit = null;
        shipPic = null;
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
        for (int i = 0; i < BURSTS; i++) {
            buAt[i] = -10;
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
        burst(x, y, (slab ? 150f : 80f) * u, jOx[i], jOy[i], jZ[i]);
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
        burst(x, y, Math.max(44f * u, rr), jOx[t], jOy[t], jZ[t]);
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

    /*
     * What the throat is made of, back to front:
     *   the WALL    - a plasma texture wrapped round the inside of the pipe (drawBitmapMesh, opaque, so it
     *                 is also the backdrop), lit per vertex: the mouth ahead, our engines, every bolt,
     *                 blast and catch pulse light the wall they pass;
     *   the MOUTH   - the bright turbulent far end;
     *   RIBBONS     - filaments that hang off the wall and stream past faster than it does;
     *   SHOCKS      - torn fronts rolling up the pipe, and the pulse each catch sends down it;
     *   then the pinching iris, the rocks, the ship, and the collapse closing in round the screen.
     * No path or stroke is drawn per frame except the threat brackets: lines go through one Strokes mesh.
     */

    @Override
    void draw(Canvas c) {
        double now = g.now();
        boolean gold = piece == 1 && now - pieceAt < 30;
        float ck = clamp01((60f - gap) / 50f);
        thrust = Math.min(1.2f, 0.35f + 0.65f * push * Math.min(1.3f, Math.max(0.5f, g.powerK)) + 0.8f * boost);
        adopt();
        if (!ready) {
            // Only when the game opens straight into this chapter: the far light and our ship, until the wall lands.
            c.drawColor(0xFF07040F);
            Fx.glow(c, cx(ZMAX), cy(ZMAX), (430 + 60 * push) * u, 0x505A3AA0);
            Fx.glow(c, cx(ZMAX), cy(ZMAX), (150 + 40 * push) * u, 0xE0D8C0FF);
            Fx.glow(c, cx(ZMAX), cy(ZMAX), (64 + 20 * push) * u, 0xFFFFFFFF);
            drawStreaks(c, gold);
            lines.flush(c);
            drawRocks(c, now, gold, 0f, ZMAX + 1f);
            drawMarks(c, now);
            drawBolts(c);
            drawShip(c, now, gold);
            return;
        }
        c.save();
        c.translate(g.shake.dx, g.shake.dy);
        drawWall(c, now, gold, ck);
        boolean forking = g.decisionActive() || (piece != 0 && now - pieceAt < 4);
        // The far end, where the light is, swings with the bend.
        float ex = cx(ZMAX);
        float ey = cy(ZMAX);
        drawMouth(c, ex, ey, (forking ? 165f : 215f + 40f * push + 40f * boost) * u, gold ? goldTint : null, 1f);
        Fx.glow(c, ex, ey, (120 + 40 * push) * u, gold ? 0xE0FFE8B0 : 0xE0FFF0FF);
        drawRibbons(c, gold, ck);
        drawShocks(c, gold);
        float dark = 1f - (float) (now - readyAt) / 0.5f;
        if (dark > 0f) {
            // The throat comes up out of the dark, behind a ship that is already there.
            c.drawColor(((int) (255 * Math.min(1f, dark)) << 24) | 0x07040F);
        }
        if (forking) {
            drawFork(c, ex, ey, now);
        }
        drawStreaks(c, gold);
        if (ck > 0.05f) {
            drawArcs(now, ck);
        }
        lines.flush(c);
        // Far to near, so a near chunk sits over a far one.
        for (int i = 1; i < JN; i++) {
            int id = order[i];
            int j = i - 1;
            while (j >= 0 && jZ[order[j]] < jZ[id]) {
                order[j + 1] = order[j];
                j--;
            }
            order[j + 1] = id;
        }
        if (thActive) {
            drawRocks(c, now, gold, Math.max(0.7f, thZ), 1e6f);
            drawThroat(c, now);
            drawRocks(c, now, gold, -1f, Math.max(0.7f, thZ));
        } else {
            drawRocks(c, now, gold, -1f, 1e6f);
        }
        drawMarks(c, now);
        drawBolts(c);
        drawBursts(c, now);
        drawShip(c, now, gold);
        if (ck > 0.02f) {
            drawCollapse(c, now, ck);
        }
        c.restore();
    }

    /** One length of wall is a 16-unit mesh; three or four of them reach from the lens to the mouth. */
    private void drawWall(Canvas c, double now, boolean gold, float ck) {
        float scroll = (float) ((travel * 0.72) % TILE);
        float wob = (float) (now % 1000.0);
        // Lights that belong to a place: bolts in flight and rocks blowing up.
        int ln = 0;
        for (int i = 0; i < BN && ln < LIGHTS; i++) {
            if (bOn[i]) {
                ln = light(ln, bOx[i], bOy[i], bZ[i], 0.55f + 0.35f * Math.min(1.6f, bK[i]), 0.55f, 0.95f, 1f);
            }
        }
        for (int i = 0; i < BURSTS && ln < LIGHTS; i++) {
            float age = (float) (now - buAt[i]);
            if (age < 0.5f) {
                ln = light(ln, buOx[i], buOy[i], buZ[i], 1.5f * (1f - age * 2f), 1f, 0.62f, 0.30f);
            }
        }
        float muz = (float) (now - muzzleAt);
        float muzzle = muz < 0.2f ? (1f - muz / 0.2f) * 0.5f * muzzleK : 0f;
        bp.setColorFilter(gold ? goldTint : null);
        bp.setAlpha(255);
        for (int k = 3; k >= 0; k--) {
            float z0 = k * TILE - scroll;
            if (z0 >= ZMAX || z0 + TILE <= Z_NEAR) {
                continue;
            }
            int v = 0;
            int q = 0;
            for (int j = 0; j <= ROWS; j++) {
                float z = Math.max(Z_NEAR, Math.min(ZMAX, z0 + TILE * j / ROWS));
                float x0 = cx(z);
                float y0 = cy(z);
                float rr = R * focal / z;
                float tw = spin * 0.8f + 0.055f * z;
                float ct = (float) Math.cos(tw);
                float st = (float) Math.sin(tw);
                float t = z / ZMAX;
                // Dim halfway down, bright toward the mouth; near us, whatever our engines throw on it.
                float far = clamp01((t - 0.42f) / 0.58f);
                float nearness = clamp01(1f - (z - 3f) / 9f);
                float eng = nearness * (0.04f + 0.36f * thrust) + muzzle * nearness;
                // The edges of the screen fall away into shadow (this replaced a full-height vignette).
                float shade = 0.42f + 0.58f * clamp01((z - 2.9f) / 3.2f);
                float b = 0.42f + 0.58f * far * far;
                float lr = (b * (1f - 0.10f * nearness) + eng * 0.80f) * shade;
                float lg = (b * (0.94f - 0.10f * nearness) + eng * 0.78f) * shade;
                float lb = (b * 1.04f + eng) * shade;
                for (int i = 0; i < PULSES; i++) {
                    float d = (z - pz[i]) * (z > pz[i] ? 0.9f : 0.34f);
                    if (pz[i] <= ZMAX && d > -3f && d < 3f) {
                        float e = pk[i] * 0.62f * (0.5f + 0.5f * shade) * (float) Math.exp(-d * d);
                        lr += e * 0.65f;
                        lg += e * 0.95f;
                        lb += e;
                    }
                }
                // The collapse: the pipe buckles inward behind us and burns.
                float squeeze = ck * clamp01(1f - (z - 2.5f) / 12f);
                lr += squeeze * 0.42f;
                lg *= 1f - 0.45f * squeeze;
                lb *= 1f - 0.40f * squeeze;
                for (int i = 0; i <= COLS; i++) {
                    float co = COS[i] * ct - SIN[i] * st;
                    float si = SIN[i] * ct + COS[i] * st;
                    float r1 = rr;
                    if (squeeze > 0f) {
                        float n = (float) Math.sin(si * 4.2f + wob * 5.1f + z) + (float) Math.sin(co * 5.3f - wob * 6.7f);
                        r1 *= 1f - squeeze * (0.17f + 0.07f * n);
                    }
                    verts[v++] = x0 + co * r1;
                    verts[v++] = y0 + si * r1 * OVAL;
                    float r = lr;
                    float gg = lg;
                    float bb = lb;
                    for (int m = 0; m < ln; m++) {
                        float dz = (z - lz[m]) * 0.30f;
                        if (dz > -2.4f && dz < 2.4f) {
                            float dot = co * lx[m] + si * ly[m];
                            float e = lk[m] * (0.35f + 0.65f * Math.max(0f, dot)) / (1f + dz * dz * 3f);
                            r += e * lr0[m];
                            gg += e * lg0[m];
                            bb += e * lb0[m];
                        }
                    }
                    int ri = r >= 1f ? 255 : (int) (255f * r);
                    int gi = gg >= 1f ? 255 : (int) (255f * gg);
                    int bi = bb >= 1f ? 255 : (int) (255f * bb);
                    cols[q++] = 0xFF000000 | (ri << 16) | (gi << 8) | bi;
                }
            }
            c.drawBitmapMesh(wall[z0 > 20f ? 2 : z0 > 9f ? 1 : 0], COLS, ROWS, verts, 0, cols, 0, bp);
        }
        bp.setColorFilter(null);
    }

    private int light(int n, float ox, float oy, float z, float k, float r, float gr, float b) {
        float d = (float) Math.sqrt(ox * ox + oy * oy);
        lx[n] = d < 0.01f ? 0f : ox / d;
        ly[n] = d < 0.01f ? 0f : oy / d;
        lz[n] = z;
        lk[n] = k;
        lr0[n] = r;
        lg0[n] = gr;
        lb0[n] = b;
        return n + 1;
    }

    /** Two turns of the same swirl against each other never look like one picture spinning. */
    private void drawMouth(Canvas c, float x, float y, float rad, android.graphics.ColorFilter tint, float a) {
        bp.setColorFilter(tint);
        bp.setAlpha((int) (255 * a));
        c.save();
        c.scale(1f, 0.86f, x, y);
        c.rotate(-spin * 60f, x, y);
        rf.set(x - rad, y - rad, x + rad, y + rad);
        c.drawBitmap(mouthBmp, null, rf, bp);
        c.rotate(spin * 150f + 70f, x, y);
        float r2 = rad * 0.62f;
        rf.set(x - r2, y - r2, x + r2, y + r2);
        c.drawBitmap(mouthBmp, null, rf, bp);
        c.restore();
        bp.setAlpha(255);
        bp.setColorFilter(null);
    }

    /** Loose filaments, each a long curling strip, all in one mesh down one tall texture. */
    private void drawRibbons(Canvas c, boolean gold, float ck) {
        int v = 0;
        int q = 0;
        float span = ZMAX + 16f;
        for (int i = 0; i < RIBBONS; i++) {
            double run = travel * 1.12 + i * span / RIBBONS + hash(i * 7) * 5f;
            int lap = (int) Math.floor(run / span);
            float z0 = ZMAX - (float) (run - lap * (double) span);
            int s = lap * 31 + i * 17;
            float a0 = hash(s) * 6.2832f;
            float wide = 0.13f + 0.26f * hash(s + 3);
            float curl = (hash(s + 5) - 0.5f) * 0.10f;
            float len = 9f + 6f * hash(s + 8);
            float rad = 0.72f + 0.22f * hash(s + 11);
            float kind = hash(s + 13);
            int rgb = gold ? (kind < 0.5f ? 0xFFD890 : 0xFFF4D8) : kind < 0.42f ? 0x7FF4F0 : kind < 0.8f ? 0xF0A8FF : 0xFFFFFF;
            for (int j = -1; j <= RIB_ROWS + 1; j++) {
                float t = Math.max(0f, Math.min(1f, j / (float) RIB_ROWS));
                float z = Math.max(3.3f, Math.min(ZMAX, z0 + len * t));
                float rr = R * rad * focal / z;
                float th = a0 + spin * 0.8f + 0.055f * z + curl * (z - z0) + 0.10f * (float) Math.sin(z * 0.7f + i);
                float half = wide * (0.5f + 0.5f * (float) Math.sin(3.1416f * Math.min(1f, t * 1.4f + 0.12f)));
                float x0 = cx(z);
                float y0 = cy(z);
                boolean cap = j < 0 || j > RIB_ROWS;
                float a = cap ? 0f : (float) Math.sin(3.1416f * t) * clamp01((ZMAX - z) / 9f)
                        * (0.62f + 0.38f * push) * clamp01((z - 3.3f) / 2.6f);
                int col = ((int) (235 * a) << 24) | rgb;
                // Three cells across: with one, each cell's diagonal kinks the strands into a zigzag.
                for (int m = 0; m <= RIB_COLS; m++) {
                    float tm = th + half * (cap ? -1f : 2f * m / RIB_COLS - 1f);
                    verts[v++] = x0 + (float) Math.cos(tm) * rr;
                    verts[v++] = y0 + (float) Math.sin(tm) * rr * OVAL;
                    cols[q++] = col;
                }
            }
        }
        c.drawBitmapMesh(ribbonBmp, RIB_COLS, RIBBONS * (RIB_ROWS + 3) - 1, verts, 0, cols, 0, bp);
    }

    /** A ring as a strip of texture bent round the pipe: across the strip is from inside to outside. */
    private void ringMesh(Canvas c, Bitmap tex, float x, float y, float r0, float r1, float turn, int in, int out,
                          float rough, int seed) {
        if (tex == null) {
            return;
        }
        int v = 0;
        int q = 0;
        float ct = (float) Math.cos(turn);
        float st = (float) Math.sin(turn);
        for (int i = 0; i <= COLS; i++) {
            float co = COS[i];
            float si = SIN[i];
            float cc = co * ct - si * st;
            float ss = si * ct + co * st;
            float n = rough == 0f ? 1f : 1f + rough * (hash(seed + (i % COLS)) - 0.5f);
            verts[v++] = x + cc * r0 * n;
            verts[v++] = y + ss * r0 * n * OVAL;
            verts[v++] = x + cc * r1 * n;
            verts[v++] = y + ss * r1 * n * OVAL;
            cols[q++] = in;
            cols[q++] = out;
        }
        c.drawBitmapMesh(tex, 1, COLS, verts, 0, cols, 0, bp);
    }

    /** Torn wall round a hole: solid near the hole, melting into the wall behind it at the outside. */
    private void crustMesh(Canvas c, float x, float y, float r0, float r1, float r2, float turn, int in, int mid,
                           float rough, int seed) {
        if (crustBmp == null) {
            return;
        }
        int v = 0;
        int q = 0;
        float ct = (float) Math.cos(turn);
        float st = (float) Math.sin(turn);
        for (int i = 0; i <= COLS; i++) {
            float cc = COS[i] * ct - SIN[i] * st;
            float ss = (SIN[i] * ct + COS[i] * st) * OVAL;
            float n = 1f + rough * (hash(seed + (i % COLS)) - 0.5f);
            verts[v++] = x + cc * r0 * n;
            verts[v++] = y + ss * r0 * n;
            verts[v++] = x + cc * r1 * n;
            verts[v++] = y + ss * r1 * n;
            verts[v++] = x + cc * r2 * n;
            verts[v++] = y + ss * r2 * n;
            cols[q++] = in;
            cols[q++] = mid;
            cols[q++] = mid & 0x00FFFFFF;
        }
        c.drawBitmapMesh(crustBmp, 2, COLS, verts, 0, cols, 0, bp);
    }

    /** Torn fronts of light: a few always rolling up the pipe at us, one thrown down it by each catch. */
    private void drawShocks(Canvas c, boolean gold) {
        double run = travel * 0.72 / SHOCK_GAP;
        long base = (long) Math.floor(run);
        for (int n = SHOCKS - 1; n >= 0; n--) {
            int id = (int) ((base + n) % 9973);
            float z = (n + 1 - (float) (run - base) + 0.7f * (hash(id * 3) - 0.5f)) * SHOCK_GAP;
            if (z < 5f || z > ZMAX || ((thActive || g.decisionActive()) && z < 9f)) {
                continue;
            }
            float rr = R * focal / z;
            float a = clamp01((ZMAX - z) / 12f) * clamp01((z - 5f) / 3f) * (0.35f + 0.45f * hash(id * 5)) * (0.8f + 0.35f * push);
            int rgb = gold ? 0xFFD78A : hash(id * 9) < 0.5f ? 0x74E8F0 : 0xC79AFF;
            int col = ((int) (255 * Math.min(1f, a)) << 24) | rgb;
            ringMesh(c, shockBmp, cx(z), cy(z), rr * 0.66f, rr * 1.06f, hash(id) * 6.28f + spin, col, col, 0f, id);
        }
        for (int i = 0; i < PULSES; i++) {
            float z = pz[i];
            if (z > ZMAX) {
                continue;
            }
            float t = (z - SHIP_Z) / (ZMAX - SHIP_Z);
            int col = ((int) (255 * clamp01(1.1f - t) * Math.min(1f, 0.35f + 0.65f * pk[i])) << 24)
                    | (gold ? 0xFFF2CC : 0xE4FCFF);
            float rr = R * focal / z;
            ringMesh(c, shockBmp, cx(z), cy(z), rr * (0.70f - 0.12f * pk[i]), rr * 1.05f, i * 2f + spin * 3f, col, col, 0f,
                    0);
        }
    }

    private void drawStreaks(Canvas c, boolean gold) {
        float len = 1.6f + 3f * push + 5f * boost;
        for (int i = 0; i < STREAKS; i++) {
            float z0 = sz[i];
            float z1 = z0 + len;
            float rr = R * sr[i];
            float co = (float) Math.cos(sa[i]) * rr;
            float si = (float) Math.sin(sa[i]) * rr * OVAL;
            float wd = Math.max(0.5f * u, Math.min(2.6f * u, 0.014f * focal / z0));
            int rgb = gold ? 0xFFEFC4 : (i & 3) == 0 ? 0x9FFBFF : (i & 3) == 1 ? 0xFFC8FF : 0xFFFFFF;
            int a = (int) (230 * clamp01((ZMAX - z0) / 8f));
            lines.line(cx(z1) + co * focal / z1, cy(z1) + si * focal / z1, wd * 0.3f, rgb,
                    cx(z0) + co * focal / z0, cy(z0) + si * focal / z0, wd, (a << 24) | rgb, 1.6f * u);
        }
    }

    /** The pinch: a diaphragm of torn wall closing on its own hot rim, and the four claws dragging it shut. */
    private void drawThroat(Canvas c, double now) {
        float z = Math.max(0.7f, thZ);
        float rr = R * thR * focal / z;
        float x = cx(z);
        float y = cy(z);
        boolean live = g.eventId() == EV_THROAT;
        boolean blink = (now % 0.4) < 0.25;
        int col = !live ? (thOk ? 0xFFBFF6FF : 0xFFFF7040) : blink ? 0xFFFF6A34 : 0xFFFFB458;
        float outer = Math.max(rr * 1.35f, R * 1.06f * focal / z);
        float fade = clamp01((z - 1.5f) / 1.7f);
        if (fade <= 0f || crustBmp == null) {
            return;
        }
        // Close to, the torn wall is past the edge of the eye: only its rim is worth painting.
        float reach = lerp(1.05f, 0.74f, clamp01((5f - z) / 3f));
        int al = (int) (255 * fade) << 24;
        crustMesh(c, x, y, rr * 0.93f, lerp(rr, outer * reach, 0.62f), outer * reach, spin * 2f, al | (col & 0xFFFFFF), al | 0x9C8CB8,
                0.06f, 3);
        // Heat along the rim, so the size of the hole can be read from across the room.
        ringMesh(c, shockBmp, x, y, rr * 0.80f, rr * 1.12f, spin * 2f + 1f, al | (col & 0xFFFFFF), al | (col & 0xFFFFFF),
                0f, 0);
        float s = Math.max(74f * u, 1.75f * focal / z);
        for (int j = 0; j < 4; j++) {
            float th = j * 1.5708f + 0.785f + spin * 2f;
            float px = x + (float) Math.cos(th) * rr;
            float py = y + (float) Math.sin(th) * rr * OVAL;
            Fx.glow(c, px, py, Math.max(22f * u, 0.5f * focal / z), ((int) (200 * fade) << 24) | (col & 0xFFFFFF));
            c.save();
            c.rotate((float) Math.toDegrees(Math.atan2(y - py, x - px)), px, py);
            rf.set(px - s * 0.78f, py - s * 0.31f, px + s * 0.22f, py + s * 0.31f);
            bp.setAlpha((int) (255 * fade));
            c.drawBitmap(clawBmp, null, rf, bp);
            bp.setAlpha(255);
            c.restore();
        }
    }

    /** The chunks between two depths, far to near. */
    private void drawRocks(Canvas c, double now, boolean gold, float zFrom, float zTo) {
        for (int k = 0; k < JN; k++) {
            int i = order[k];
            if (jOn[i] && jZ[i] >= zFrom && jZ[i] < zTo) {
                float z = jZ[i];
                float rr = drawR(i);
                float x = jx(i);
                float y = jy(i);
                float fade = clamp01((ZMAX - 1f - z) / 2f);
                boolean slab = jSlab[i];
                boolean threat = jAimed[i] && !jPassed[i];
                // A hot halo on anything on a collision course; a faint cool one on the strays.
                int glow = threat ? 0xFF5A30 : gold ? 0xFFD070 : 0x9A80FF;
                Fx.glow(c, x, y, rr * (slab ? 1.9f : 1.5f), ((int) ((threat ? 190 : 90) * fade) << 24) | glow);
                if (slab ? slabBmp == null : junkBmp[0] == null) {
                    Fx.glow(c, x, y, rr, ((int) (230 * fade) << 24) | 0xC89A6A);
                    continue;
                }
                c.save();
                if (slab) {
                    c.rotate(jRot[i] + 5f * (float) Math.sin(now * 1.4 + i), x, y);
                    float half = rr * 1.6f;
                    float halfH = half * SLAB_ASPECT;
                    rf.set(x - half, y - halfH, x + half, y + halfH);
                    bp.setColorFilter(jHitT[i] > 0 ? hitTint : null);
                    bp.setAlpha((int) (255 * fade));
                    c.drawBitmap(slabBmp, null, rf, bp);
                } else {
                    c.rotate(jRot[i], x, y);
                    Bitmap bmp = junkBmp[jSkin[i]];
                    // A near-black silhouette a size up behind the rock, so it reads on the bright wall.
                    float ro = rr * 1.24f;
                    rf.set(x - ro, y - ro, x + ro, y + ro);
                    bp.setColorFilter(blackTint);
                    bp.setAlpha((int) (200 * fade));
                    c.drawBitmap(bmp, null, rf, bp);
                    ro = rr * 1.10f;
                    rf.set(x - ro, y - ro, x + ro, y + ro);
                    bp.setColorFilter(jHitT[i] > 0 ? hitTint : gold ? goldTint : null);
                    bp.setAlpha((int) (255 * fade));
                    c.drawBitmap(bmp, null, rf, bp);
                }
                bp.setAlpha(255);
                bp.setColorFilter(null);
                c.restore();
            }
        }
    }

    /** Brackets, hit points and the INCOMING tag: over every rock, so a warning is never behind one. */
    private void drawMarks(Canvas c, double now) {
        boolean blink = (now % 0.3) < 0.18;
        // The one that will hit first carries the warning.
        int warn = -1;
        for (int i = 0; i < JN; i++) {
            if (jOn[i] && jAimed[i] && !jPassed[i] && jZ[i] < ZMAX - 2.5f && (warn < 0 || jZ[i] < jZ[warn])) {
                warn = i;
            }
        }
        for (int k = 0; k < JN; k++) {
            int i = order[k];
            if (jOn[i]) {
                float z = jZ[i];
                float rr = drawR(i);
                float x = jx(i);
                float y = jy(i);
                boolean slab = jSlab[i];
                boolean threat = jAimed[i] && !jPassed[i];
                float half = slab ? rr * 1.6f : rr * 0.86f;
                float halfH = slab ? half * SLAB_ASPECT * 0.9f : half;
                if (threat && z < ZMAX - 2.5f) {
                    // On a collision course: red brackets that close in with it.
                    float bxr = half + 12f * u;
                    float byr = halfH + 12f * u;
                    float arm = Math.max(16f * u, Math.min(bxr, byr) * 0.4f);
                    float th = 2.5f * u;
                    p.setStyle(Paint.Style.FILL);
                    p.setColor(i == warn && blink ? 0xFFFFFFFF : 0xFFFF5A40);
                    for (int q = 0; q < 4; q++) {
                        float sx = (q & 1) == 0 ? -1f : 1f;
                        float sy = (q & 2) == 0 ? -1f : 1f;
                        float cxq = x + sx * bxr;
                        float cyq = y + sy * byr;
                        c.drawRect(Math.min(cxq, cxq - sx * arm) - th, cyq - th, Math.max(cxq, cxq - sx * arm) + th,
                                cyq + th, p);
                        c.drawRect(cxq - th, Math.min(cyq, cyq - sy * arm), cxq + th, Math.max(cyq, cyq - sy * arm), p);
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
            float wid = Math.max(2.4f * u, 0.07f * focal / z * (0.7f + 0.4f * k));
            float tail = Math.max(2.4f * u, 0.05f * focal / zt * (0.7f + 0.4f * k));
            Fx.glow(c, x, y, Math.max(30f * u, wid * 7f), 0xC060D8FF);
            lines.line(tx, ty, tail, 0x0060D8FF, x, y, wid * 1.3f, 0xE070E4FF, wid * 2.4f);
            lines.line(tx, ty, tail * 0.3f, 0x40FFFFFF, x, y, wid, 0xFFFFFFFF, 2f * u);
        }
        lines.flush(c);
    }

    /** Remembers a rock blowing up, for the fireball and for the light it throws on the wall. */
    private void burst(float x, float y, float size, float ox, float oy, float z) {
        int i = buNext;
        buNext = (buNext + 1) % BURSTS;
        buAt[i] = g.now();
        buX[i] = x;
        buY[i] = y;
        buR[i] = size;
        buOx[i] = ox;
        buOy[i] = oy;
        buZ[i] = z;
        buTurn[i] = hash(buNext * 7 + (int) (x * 3)) * 360f;
    }

    private void drawBursts(Canvas c, double now) {
        if (fireBmp == null) {
            return;
        }
        int cell = fireBmp.getHeight();
        for (int i = 0; i < BURSTS; i++) {
            float age = (float) (now - buAt[i]) / 0.75f;
            if (age < 0f || age >= 1f) {
                continue;
            }
            int k = Math.min(FIRE_CELLS - 1, (int) (age * FIRE_CELLS));
            float r = buR[i] * (1.25f + 1.35f * (float) Math.sqrt(age));
            src.set(k * cell, 0, (k + 1) * cell, cell);
            rf.set(buX[i] - r, buY[i] - r, buX[i] + r, buY[i] + r);
            c.save();
            c.rotate(buTurn[i], buX[i], buY[i]);
            bp.setAlpha((int) (255 * Math.min(1f, (1f - age) * 2.5f)));
            c.drawBitmap(fireBmp, src, rf, bp);
            bp.setAlpha(255);
            c.restore();
        }
    }

    /** Two ways out: torn mouths in the wall, each with its own light down it. */
    private void drawFork(Canvas c, float ex, float ey, double now) {
        // Wide apart so both branches show either side of the decision panel, and on the same sides
        // as its options: the long blue main throat left (EASE OFF), the gold shortcut right (SURGE).
        float off = 600 * u;
        float hr = (150 + 8 * (float) Math.sin(now * 4)) * u;
        for (int s = -1; s <= 1; s += 2) {
            float x = ex + s * off;
            float r = s < 0 ? hr : hr * 0.82f;
            Fx.glow(c, x, ey, r * 1.7f, s < 0 ? 0xB07A80FF : 0xC0FFA030);
            crustMesh(c, x, ey, r * 0.72f, r * 1.15f, r * 1.75f, s + spin, s < 0 ? 0xFFB8C8FF : 0xFFFFC060, 0xFF806AA0,
                    0.16f, 7 + s);
            drawMouth(c, x, ey, r * 0.86f, s < 0 ? blueTint : goldTint, 1f);
            Fx.glow(c, x, ey, r * 0.5f, s < 0 ? 0xE0E8ECFF : 0xF0FFF4D0);
        }
    }

    private void drawShip(Canvas c, double now, boolean gold) {
        float scale = 1f - 0.08f * push;
        float sx = shipX();
        float sy = shipY();
        float bw = shipBmp.getWidth() * scale;
        float bh = shipBmp.getHeight() * scale;
        float bank = -curveX * 12f + (float) Math.sin(now * 1.3) * 2f;
        c.save();
        c.rotate(bank, sx, sy);
        int hue = gold ? 0xFFC860 : boost > 0.25f ? 0x8FD8FF : 0xB884FF;
        // One wide bloom behind the hull; the bells get their own light in front of it.
        Fx.glow(c, sx, sy + bh * 0.05f, bw * (0.36f + 0.12f * thrust), ((int) (90 + 100 * thrust) << 24) | hue);
        rf.set(sx - bw / 2f, sy - bh / 2f, sx + bw / 2f, sy + bh / 2f);
        bp.setColorFilter(now - hitAt < 0.14 ? hitTint : null);
        if (shipPic != null) {
            c.drawBitmap(shipPic, null, rf, bp);
        }
        bp.setColorFilter(null);
        // The stern lit by its own engines: a painted-light copy that comes up with the drive.
        if (shipLit != null) {
            bp.setAlpha((int) (255 * Math.min(1f, 0.12f + 0.80f * thrust)));
            // Only the middle of it: the rest of that copy is clear.
            src.set(shipLit.getWidth() / 6, shipLit.getHeight() / 8, shipLit.getWidth() * 5 / 6, shipLit.getHeight());
            rf.set(sx - bw / 3f, sy - bh * 0.375f, sx + bw / 3f, sy + bh / 2f);
            c.drawBitmap(shipLit, src, rf, bp);
            bp.setAlpha(255);
        }
        if (coreBmp == null) {
            c.restore();
            return;
        }
        float er = bw * StarshipArt.REAR_ENGINE_R;
        for (int i = 0; i < 3; i++) {
            float ex = sx - bw / 2f + bw * StarshipArt.REAR_ENGINES[i * 2];
            float ey = sy - bh / 2f + bh * StarshipArt.REAR_ENGINES[i * 2 + 1];
            Fx.glow(c, ex, ey, er * (1.5f + 1.3f * thrust), ((int) (80 + 90 * Math.min(1f, thrust)) << 24) | hue);
            float r = er * (1.05f + 0.75f * thrust + 0.06f * (float) Math.sin(now * 31 + i * 2));
            rf.set(ex - r, ey - r, ex + r, ey + r);
            c.save();
            c.rotate((float) (now * (40 + 17 * i) % 360), ex, ey);
            bp.setColorFilter(gold ? goldTint : null);
            c.drawBitmap(coreBmp, null, rf, bp);
            bp.setColorFilter(null);
            c.restore();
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
            Fx.glow(c, sx, sy - bh * 0.30f, (70f + 60f * muzzleK) * u * f, ((int) (240 * f) << 24) | 0x9FEFFF);
            float r = (34f + 26f * muzzleK) * u * (0.6f + 0.4f * f);
            rf.set(sx - r, sy - bh * 0.30f - r, sx + r, sy - bh * 0.30f + r);
            bp.setAlpha((int) (255 * f));
            c.drawBitmap(coreBmp, null, rf, bp);
            bp.setAlpha(255);
        }
        double ok = now - thDoneAt;
        if (thOk && ok < 0.5) {
            float a = 1f - (float) (ok / 0.5);
            int col = ((int) (230 * a) << 24) | 0xBFF6FF;
            float r = bw * (0.62f + 0.18f * (1f - a));
            ringMesh(c, shockBmp, sx, sy, r * 0.8f, r * 1.1f, 0f, col, col, 0f, 0);
        }
        c.restore();
    }

    /** Lightning crawling over the wall just behind us as the pipe fails. */
    private void drawArcs(double now, float ck) {
        int seed = (int) (now * 14);
        for (int r = 0; r < 5; r++) {
            float z = 3.6f + r * 1.1f;
            float rr = R * (0.90f - 0.12f * ck) * focal / z;
            float x = cx(z);
            float y = cy(z);
            // Each arc holds its place for a few flickers, then jumps.
            float a0 = hash((seed >> 2) * 13 + r * 5) * 6.2832f;
            float way = hash((seed >> 2) * 7 + r) < 0.5f ? -1f : 1f;
            float px = 0;
            float py = 0;
            for (int j = 0; j <= 9; j++) {
                float th = a0 + way * (j * 0.055f + (hash(seed * 31 + r * 11 + j) - 0.5f) * 0.05f);
                float jit = 1f + (hash(seed * 131 + r * 17 + j) - 0.5f) * 0.13f - 0.012f * j;
                float qx = x + (float) Math.cos(th) * rr * jit;
                float qy = y + (float) Math.sin(th) * rr * OVAL * jit;
                if (j > 0) {
                    float k = ck * (float) Math.sin(3.1416f * j / 10f);
                    int glow = (int) (120 * k) << 24 | 0xFF6A50;
                    int core = (int) (255 * k) << 24 | 0xFFF0E8;
                    lines.line(px, py, 1f * u, glow, qx, qy, 1f * u, glow, 9f * u);
                    lines.line(px, py, 0.8f * u, core, qx, qy, 0.8f * u, core, 1.4f * u);
                }
                px = qx;
                py = qy;
            }
        }
    }

    /**
     * The collapse itself: a torn, burning edge that closes in from outside the screen as the gap
     * shrinks, and flinches back a little with every drive.
     */
    private void drawCollapse(Canvas c, double now, float ck) {
        if (crustBmp == null) {
            return;
        }
        float k = smooth(ck) - 0.06f * push;
        float ax = w * (0.72f - 0.28f * k);
        float ay = h * (0.80f - 0.32f * k);
        float x = w * 0.5f;
        float y = h * 0.5f;
        float t = (float) (now % 1000.0);
        float flick = 0.80f + 0.20f * (float) Math.sin(t * 23f) * (float) Math.sin(t * 9f);
        int hot = 0xFF000000 | ((int) (255 * flick) << 16) | ((int) (165 * flick) << 8) | (int) (96 * flick);
        int v = 0;
        int q = 0;
        for (int i = 0; i <= COLS; i++) {
            int j = i % COLS;
            float n = 1f + 0.10f * (hash(j * 5 + 3) - 0.5f) + 0.035f * (float) Math.sin(t * 3.1f + j * 2.4f)
                    + 0.05f * (float) Math.sin(t * 1.3f + j * 1.1f) * k;
            float ix = COS[i] * ax * n;
            float iy = SIN[i] * ay * n;
            verts[v++] = x + ix;
            verts[v++] = y + iy;
            verts[v++] = x + ix * 1.22f;
            verts[v++] = y + iy * 1.22f;
            verts[v++] = x + ix * 1.9f;
            verts[v++] = y + iy * 1.9f;
            cols[q++] = hot;
            cols[q++] = 0xFF6A4458;
            cols[q++] = 0xFF0C0610;
        }
        c.drawBitmapMesh(crustBmp, 2, COLS, verts, 0, cols, 0, bp);
    }

    @Override
    void drawResolve(Canvas c, float t) {
        // Out the far end: the light swallows everything.
        exitK = t;
        float ex = cx(ZMAX);
        float ey = cy(ZMAX);
        if (ready) {
            drawMouth(c, ex, ey, (240 + 1500 * t * t) * u, null, clamp01(t * 2f));
        }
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

    /* ================================================================ the bake ===== */

    /**
     * The wall: plasma dragged along the pipe, 1024 round it by 384 along, wrapping both ways. Violet and
     * indigo with teal and rose filaments, near-black rifts between them, and uneven pressure ridges
     * across it - the ridges are what the eye follows for speed. Smaller copies for the distance, where
     * the full one would shimmer.
     */
    private static void buildWall(Bitmap[] out) {
        int tw = 1024;
        int th = 384;
        float[] flow = StarshipArt.fbm(tw, th, 11, 2, 5, 0.58f, 3);
        float[] vein = StarshipArt.fbm(tw, th, 19, 2, 4, 0.52f, 21);
        float[] hue = StarshipArt.fbm(tw, th, 5, 2, 2, 0.5f, 55);
        float[] ridge = new float[th];
        float[] at = {0.05f, 0.17f, 0.24f, 0.41f, 0.55f, 0.61f, 0.83f};
        float[] wide = {0.020f, 0.012f, 0.030f, 0.016f, 0.034f, 0.012f, 0.024f};
        float[] str = {0.9f, 0.55f, 0.7f, 1.15f, 0.6f, 0.8f, 1.05f};
        for (int y = 0; y < th; y++) {
            for (int i = 0; i < at.length; i++) {
                float d = Math.abs(y / (float) th - at[i]);
                d = Math.min(d, 1f - d) / wide[i];
                ridge[y] = Math.max(ridge[y], str[i] / (1f + d * d * d * d));
            }
        }
        int[] px = new int[tw * th];
        for (int y = 0; y < th; y++) {
            for (int x = 0; x < tw; x++) {
                int i = y * tw + x;
                float f = flow[i];
                // Let the filaments wander with the flow instead of running ruler-straight.
                int wx = (x + (int) ((f - 0.5f) * 150f) + tw) % tw;
                int wy = (y + (int) ((hue[i] - 0.5f) * 90f) + th) % th;
                float v = 1f - Math.abs(vein[wy * tw + wx] - 0.5f) * 6.4f;
                v = v < 0f ? 0f : v * v * v;
                float hot = v * v * v;
                float body = StarshipArt.step(0.40f, 0.80f, f);
                body *= body;
                float rift = StarshipArt.step(0.47f, 0.34f, f);
                float r = ridge[(y + (int) ((vein[i] - 0.5f) * 70f) + th) % th] * StarshipArt.step(0.30f, 0.60f, hue[(i + 317) % px.length]);
                float teal = StarshipArt.step(0.46f, 0.60f, hue[i]);
                float cr = 0.045f + 0.34f * body + v * (0.74f - 0.60f * teal) + r * (0.46f - 0.24f * teal) + hot * 0.62f;
                float cg = 0.020f + 0.12f * body + v * (0.24f + 0.52f * teal) + r * (0.24f + 0.36f * teal) + hot * 0.62f;
                float cb = 0.115f + 0.60f * body + v * (0.86f - 0.08f * teal) + r * 0.72f + hot * 0.34f;
                float k = 1f - 0.80f * rift;
                px[i] = StarshipArt.argb(1f, cr * k, cg * k, cb * k);
            }
        }
        out[0] = Bitmap.createBitmap(tw, th, Bitmap.Config.ARGB_8888);
        out[0].setPixels(px, 0, tw, 0, 0, tw, th);
        out[1] = Bitmap.createScaledBitmap(out[0], tw / 2, th / 2, true);
        out[2] = Bitmap.createScaledBitmap(out[1], tw / 4, th / 4, true);
    }

    /** Filaments: a tall strip of tangled strands, clear at both edges; each ribbon uses its own stretch. */
    private static Bitmap buildRibbons() {
        int tw = 64;
        int th = 1024;
        float[] a = StarshipArt.fbm(tw, th, 2, 26, 3, 0.5f, 71);
        float[] b = StarshipArt.fbm(tw, th, 3, 40, 3, 0.55f, 72);
        int[] px = new int[tw * th];
        for (int y = 0; y < th; y++) {
            for (int x = 0; x < tw; x++) {
                int i = y * tw + x;
                float e = 1f - Math.abs((x + 0.5f) / tw - 0.5f) * 2f;
                float s0 = 1f - Math.abs(a[i] - 0.5f) * 9f;
                float s1 = 1f - Math.abs(b[i] - 0.48f) * 12f;
                s0 = Math.max(0f, s0);
                s1 = Math.max(0f, s1);
                float haze = a[i] * 0.34f;
                float v = (s0 * s0 * 0.9f + s1 * s1 * 0.6f + haze) * StarshipArt.step(0f, 0.55f, e);
                float w = 0.72f + 0.28f * StarshipArt.sat(s0 * s0 * s0 + s1 * s1);
                px[i] = StarshipArt.argb(v * 0.95f, w, w, w);
            }
        }
        Bitmap out = Bitmap.createBitmap(tw, th, Bitmap.Config.ARGB_8888);
        out.setPixels(px, 0, tw, 0, 0, tw, th);
        return out;
    }

    /** A shock front, unrolled: bright broken edge, torn trailing haze. Left is the inside of the ring. */
    private static Bitmap buildShock() {
        int tw = 64;
        int th = 512;
        float[] a = StarshipArt.fbm(tw, th, 2, 22, 4, 0.6f, 81);
        float[] gate = StarshipArt.fbm(tw, th, 1, 7, 2, 0.5f, 83);
        int[] px = new int[tw * th];
        for (int y = 0; y < th; y++) {
            for (int x = 0; x < tw; x++) {
                int i = y * tw + x;
                float t = (x + 0.5f) / tw;
                float edge = 0.66f + (a[i] - 0.5f) * 0.34f;
                float d = t - edge;
                float line = d > 0 ? StarshipArt.sat(1f - d / 0.16f) : StarshipArt.sat(1f + d / 0.15f);
                float haze = d > 0 ? 0f : StarshipArt.sat(1f + d / 0.60f);
                float g = 0.25f + 0.75f * StarshipArt.step(0.36f, 0.58f, gate[i]);
                float v = (line * line * 0.80f + haze * haze * 0.62f * StarshipArt.step(0.30f, 0.72f, a[i])) * g;
                v *= StarshipArt.sat(t * 8f) * StarshipArt.sat((1f - t) * 8f);
                float w = 0.80f + 0.20f * line;
                px[i] = StarshipArt.argb(v, w, w, w);
            }
        }
        Bitmap out = Bitmap.createBitmap(tw, th, Bitmap.Config.ARGB_8888);
        out.setPixels(px, 0, tw, 0, 0, tw, th);
        return out;
    }

    /**
     * Torn wall, unrolled: left is the ragged inner edge, white hot (the mesh tints it), then broken dark
     * plates with embers between them. Used by the pinching throat, the fork, and the collapse.
     */
    private static Bitmap buildCrust() {
        int tw = 128;
        int th = 768;
        float[] a = StarshipArt.fbm(tw, th, 3, 26, 4, 0.58f, 91);
        float[] big = StarshipArt.fbm(tw, th, 1, 15, 3, 0.55f, 92);
        float[] cr = StarshipArt.fbm(tw, th, 4, 24, 3, 0.5f, 93);
        int[] px = new int[tw * th];
        for (int y = 0; y < th; y++) {
            for (int x = 0; x < tw; x++) {
                int i = y * tw + x;
                float t = (x + 0.5f) / tw;
                float d = t - 0.05f - big[i] * 0.26f - (a[i] - 0.5f) * 0.16f;
                if (d < -0.04f) {
                    float g = StarshipArt.sat(1f + (d + 0.04f) / 0.10f);
                    px[i] = StarshipArt.argb(g * g * 0.42f, 1f, 1f, 1f);
                    continue;
                }
                float cov = StarshipArt.sat((d + 0.04f) / 0.03f);
                float rim = StarshipArt.sat(1f - d / 0.055f);
                float scorch = StarshipArt.sat(1f - d / 0.26f);
                float crack = StarshipArt.sat(1f - Math.abs(cr[i] - 0.5f) * 17f);
                float ember = crack * crack * (0.25f + 0.75f * scorch) * StarshipArt.step(0.4f, 0.6f, big[(i + 4000) % px.length] + 0.1f);
                // Plates lit from the hole they surround.
                float up = i >= tw + 2 ? (a[i] - a[i - tw - 2]) * 9f : 0f;
                float stone = 0.05f + 0.13f * a[i] + 0.20f * scorch * scorch + 0.30f * up;
                float v = Math.max(0.02f, stone) + rim * rim * 1.1f + ember * 0.85f;
                px[i] = StarshipArt.argb(Math.max(cov, 0.42f), v, v, v * 1.02f);
            }
        }
        Bitmap out = Bitmap.createBitmap(tw, th, Bitmap.Config.ARGB_8888);
        out.setPixels(px, 0, tw, 0, 0, tw, th);
        return out;
    }

    /** The far end: a bright eye with torn arms winding into it, clear at the rim. */
    private static Bitmap buildMouth() {
        int n = 320;
        float[] a = StarshipArt.fbm(n, n, 12, 5, 4, 0.56f, 101);
        int[] px = new int[n * n];
        for (int y = 0; y < n; y++) {
            for (int x = 0; x < n; x++) {
                float dx = (x + 0.5f) / n - 0.5f;
                float dy = (y + 0.5f) / n - 0.5f;
                float r = (float) Math.sqrt(dx * dx + dy * dy) * 2f;
                if (r >= 1f) {
                    continue;
                }
                float th = (float) (Math.atan2(dy, dx) / (Math.PI * 2)) + 0.5f;
                // Wound tighter toward the middle.
                float wind = th + 0.42f * (float) Math.log(r + 0.05f);
                wind -= (float) Math.floor(wind);
                int sx = Math.min(n - 1, (int) (wind * n));
                int sy = Math.min(n - 1, (int) (r * (n - 1)));
                float v = a[sy * n + sx];
                float arm = StarshipArt.step(0.42f, 0.66f, v);
                float eye = StarshipArt.sat(1.18f - r * 2.7f);
                eye *= eye;
                float fall = (1f - r) * (1f - r);
                float al = StarshipArt.sat(eye * 1.3f + arm * fall * 1.7f + 0.55f * fall * (1f - r));
                float hot = StarshipArt.sat(eye * 1.1f + arm * (1f - r) * 0.75f);
                px[y * n + x] = StarshipArt.argb(al, 0.62f + 0.38f * hot, 0.30f + 0.68f * hot, 0.95f + 0.05f * hot);
            }
        }
        Bitmap out = Bitmap.createBitmap(n, n, Bitmap.Config.ARGB_8888);
        out.setPixels(px, 0, n, 0, 0, n, n);
        return out;
    }

    /** Looking up a burning engine: white eye, lavender fire broken into licks, a thin dark gap, a rim. */
    private static Bitmap buildCore() {
        int n = 144;
        float[] a = StarshipArt.fbm(n, n, 9, 3, 3, 0.55f, 111);
        int[] px = new int[n * n];
        for (int y = 0; y < n; y++) {
            for (int x = 0; x < n; x++) {
                float dx = (x + 0.5f) / n - 0.5f;
                float dy = (y + 0.5f) / n - 0.5f;
                float r = (float) Math.sqrt(dx * dx + dy * dy) * 2f;
                if (r >= 1f) {
                    continue;
                }
                float th = (float) (Math.atan2(dy, dx) / (Math.PI * 2)) + 0.5f;
                float v = a[Math.min(n - 1, (int) (r * n * 0.6f)) * n + Math.min(n - 1, (int) (th * n))];
                float lick = StarshipArt.sat(1.02f - r * (1.05f + 0.75f * (v - 0.35f)));
                float eye = StarshipArt.sat(1.5f - r * (2.6f + 1.2f * (v - 0.5f)));
                float al = StarshipArt.sat(lick * lick * 1.9f + eye);
                float hot = StarshipArt.sat(eye * 1.2f + lick * lick * 0.35f);
                px[y * n + x] = StarshipArt.argb(al, 0.66f + 0.34f * hot, 0.36f + 0.63f * hot, 1f);
            }
        }
        Bitmap out = Bitmap.createBitmap(n, n, Bitmap.Config.ARGB_8888);
        out.setPixels(px, 0, n, 0, 0, n, n);
        return out;
    }

    /** How this chapter lights things: the mouth of the wormhole behind and above them, violet all round. */
    private static StarshipArt.Light throatLight() {
        StarshipArt.Light l = new StarshipArt.Light().from(0f, -0.78f, 0.42f);
        StarshipArt.Light.put(l.key, 1.22f, 1.14f, 1.40f);
        StarshipArt.Light.put(l.amb, 0.16f, 0.14f, 0.28f);
        StarshipArt.Light.put(l.low, 0.16f, 0.08f, 0.24f);
        StarshipArt.Light.put(l.haloC, 0.55f, 0.44f, 0.90f);
        l.halo = 3;
        l.rust = 0.5f;
        return l;
    }

    /** One of the claws that drag the throat shut: root at the left, hooked tip at the right. */
    private static Bitmap buildClaw(int wpx) {
        StarshipArt.Relief q = new StarshipArt.Relief(wpx, Math.round(wpx * 0.62f), wpx / 200f);
        q.bend(q.quad(0, 30, 96, 26, 96, 98, 0, 94), 0xFF5A5068, 0, 26, 0, 98, -0.9f, 0.9f);
        q.box(18, 24, 34, 100, 0x40000000, 0.4f);
        q.box(60, 24, 72, 100, 0x40000000, 0.4f);
        q.tube(4, 44, 100, 40, 8, 0xFF8A7A9A);
        q.tube(4, 82, 100, 86, 8, 0xFF8A7A9A);
        Path hook = new Path();
        hook.moveTo(84, 14);
        hook.lineTo(134, 22);
        hook.lineTo(196, 58);
        hook.lineTo(196, 68);
        hook.lineTo(140, 66);
        hook.lineTo(84, 66);
        hook.close();
        q.bend(hook, 0xFF7A6C88, 0, 14, 0, 68, -0.9f, 0.2f);
        hook.rewind();
        hook.moveTo(84, 60);
        hook.lineTo(140, 62);
        hook.lineTo(196, 62);
        hook.lineTo(132, 104);
        hook.lineTo(84, 110);
        hook.close();
        q.bend(hook, 0xFF5E526C, 0, 60, 0, 110, -0.1f, 0.9f);
        q.seam(112, 20, 118, 108, 3f, 0.8f);
        q.dome(92, 62, 20, 0xFF8A7C9A, 0.9f);
        q.lampLine(120, 63, 188, 63, 6f, 0xFFFFC070);
        q.pool(168, 63, 40, 0xB0FF7A30);
        q.pool(92, 62, 12, 0xF0FF9A40);
        StarshipArt.Light l = throatLight();
        StarshipArt.Light.put(l.haloC, 1f, 0.45f, 0.20f);
        return q.light(l);
    }

    /**
     * A slab of tunnel wall, torn out: crystal plates turned every way, the teal conduit still live
     * through the middle, molten where it broke, and the mouth's light round its whole edge.
     */
    private Bitmap buildSlab(int wpx) {
        int hpx = Math.max(8, Math.round(wpx * SLAB_ASPECT));
        StarshipArt.Relief q = new StarshipArt.Relief(wpx, hpx, wpx / 720f);
        java.util.Random r = new java.util.Random(91);
        float bh = 374f;
        float[] xs = {14, 70, 148, 214, 300, 372, 452, 530, 604, 668, 706};
        float[] top = new float[xs.length];
        float[] bot = new float[xs.length];
        for (int i = 0; i < xs.length; i++) {
            float in = i == 0 || i == xs.length - 1 ? 0.24f : 0f;
            top[i] = bh * (0.05f + 0.15f * r.nextFloat() + in);
            bot[i] = bh * (0.95f - 0.15f * r.nextFloat() - in);
        }
        Path o = StarshipArt.Relief.band(xs, top, bot);
        q.face(o, 0xFF6A5C7C, 0, 0);
        q.clip(o);
        // Rough crystal: triangles over a jittered grid, each with its own tilt.
        int gx = 9;
        int gy = 5;
        float[][] px = new float[gy + 1][gx + 1];
        float[][] py = new float[gy + 1][gx + 1];
        for (int j = 0; j <= gy; j++) {
            for (int i = 0; i <= gx; i++) {
                px[j][i] = 720f * i / gx + (r.nextFloat() - 0.5f) * 62f;
                py[j][i] = bh * j / gy + (r.nextFloat() - 0.5f) * 56f;
            }
        }
        for (int j = 0; j < gy; j++) {
            for (int i = 0; i < gx; i++) {
                for (int t = 0; t < 2; t++) {
                    int col = StarshipArt.mix(0xFF8C7CA4, 0xFF3A3050, r.nextFloat());
                    float nx = (r.nextFloat() - 0.5f) * 1.5f;
                    float ny = (r.nextFloat() - 0.6f) * 1.5f;
                    q.face(t == 0 ? q.quad(px[j][i], py[j][i], px[j][i + 1], py[j][i + 1], px[j + 1][i], py[j + 1][i],
                            px[j][i], py[j][i]) : q.quad(px[j][i + 1], py[j][i + 1], px[j + 1][i + 1], py[j + 1][i + 1],
                            px[j + 1][i], py[j + 1][i], px[j][i + 1], py[j][i + 1]), col, nx, ny);
                }
            }
        }
        // Structure underneath: ribs broken off at different lengths, riveted unevenly.
        q.box(40, 96, 480, 122, 0xFF3A3248, 0.5f);
        q.box(250, 262, 690, 288, 0xFF3A3248, 0.5f);
        for (int i = 0; i < 11; i++) {
            q.dome(60 + i * 38 + r.nextFloat() * 12, 109, 5, 0xFFB0A0C8, 0.9f);
            q.dome(272 + i * 38 + r.nextFloat() * 12, 275, 5, 0xFFB0A0C8, 0.9f);
        }
        // The conduit.
        q.box(0, 168, 720, 214, 0xFF14101C, -0.7f);
        q.lampLine(20, 190, 300, 192, 9f, 0xFF9FFFF4);
        q.lampLine(330, 193, 700, 189, 9f, 0xFF9FFFF4);
        q.lampLine(20, 190, 700, 191, 26f, 0x6040E8E0);
        // Molten cracks from the breaks inward.
        float[] startX = {104f, 292f, 430f, 610f, 566f};
        for (int k = 0; k < 5; k++) {
            boolean down = (k & 1) == 0;
            float x = startX[k];
            float y = down ? 16 : bh - 16;
            for (int s = 0; s < 3 + r.nextInt(3); s++) {
                float nx = x + (r.nextFloat() - 0.5f) * 66f;
                float ny = y + (down ? 1f : -1f) * (26f + r.nextFloat() * 34f);
                q.lampLine(x, y, nx, ny, 17f, 0x50FF5A18);
                q.lampLine(x, y, nx, ny, 5.5f - s * 0.7f, 0xFFFFC878);
                x = nx;
                y = ny;
            }
        }
        q.unclip();
        q.lampPath(o, 12f, 0x90FF6A28);
        q.lampPath(o, 4.5f, 0xF0FFD0A0);
        StarshipArt.Light l = throatLight();
        l.from(-0.25f, -0.62f, 0.62f);
        l.rust = 0f;
        l.halo = 0;
        return q.light(l);
    }
}

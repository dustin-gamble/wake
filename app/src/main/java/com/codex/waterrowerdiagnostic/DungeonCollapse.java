package com.codex.waterrowerdiagnostic;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Rect;
import android.graphics.RectF;

/**
 * Floor 5, FLOORFALL: the show's namesake. A stone causeway over a bottomless void (discount lava
 * at the bottom), and the floor behind ROWBERT is falling away tile by tile. No monsters - just the
 * edge, chasing.
 *
 * <p>The gap between the edge and the hero is the whole game, and it is driven by the rower's legs:
 * the edge closes or falls back by how this stroke's power compares with the rower's OWN usual
 * (never a fixed number), and every surge-power stroke is a sprint that buys ground. Something is
 * always at stake in the next ten seconds: cracks (keep stroking and the drive is the leap), a
 * collapse surge (three surge strokes outrun it), a pillar falling across the path (the next drive
 * smashes it), the chasm decision, and the stairwell at the end. Get caught and ROWBERT hangs off the
 * ledge by his oar while DUFFEL hauls on the blade - every stroke is a heave - then yeets him clear.
 *
 * <p>Nothing here can end the run: resting freezes the collapse after ten quiet seconds (the floor is
 * contractually obliged to wait for dead air to end).
 */
final class DungeonCollapse extends DungeonFloor {

    /** Pixels per metre at u = 1. */
    private static final float PPM = 46f;
    private static final float TILE = 2.2f;
    private static final float COL_SP = 12f;
    private static final float COL_OFF = 5f;
    private static final float START_GAP = 18f;
    private static final float CAP = 40f;
    /** Metres per second of gap change per unit of power over the rower's usual. */
    private static final float GAIN = 1.5f;
    private static final float YEET = 7f;
    private static final float YEET_DUR = 0.9f;
    private static final float COL_LEN = 326f;

    private static final int RUN = 0;
    private static final int LEAP = 1;
    private static final int HANG = 2;
    private static final int YEETING = 3;

    private static final int F_NONE = 0;
    private static final int F_CRACK = 1;
    private static final int F_CHASM = 2;
    private static final int F_BRIDGE = 3;
    private static final int NF = 3;

    private static final String[] LEAP_WORDS = {"LEAP!", "HOP!", "YOINK!", "AIRTIME!", "NOPE!"};

    // Layout
    private float groundY;
    private float heroX;
    private float ppx;
    private int slabPx;
    private float stripTop;
    private float stripH;
    private Bitmap strip;
    private int nTiles;
    private final Rect src = new Rect();
    private final RectF dst = new RectF();
    private final Paint fade = new Paint();

    // World
    private double sec;
    private double heroPos;
    private double edgePos;
    private float liveRel = 1f;
    private int state = RUN;
    private boolean blocked;
    private boolean atDoor;
    private float stride;
    private float hop;
    private double boostUntil = -100;
    private double stumbleUntil = -100;
    private double stallUntil = -100;
    private double graceUntil = -100;
    private double actionAt = -100;
    private double tugAt = -100;
    // Leap
    private double leapT0;
    private double leapFrom;
    private double leapTo;
    private float leapDur;
    private float leapH;
    private boolean leapBig;
    private int leapFeature = -1;
    // Hang and yeet
    private double hangLedge;
    private float climb;
    private double yeetT0;
    private double yeetFrom;
    private double yeetTo;
    private float yeetDx;
    private float yeetFoot0;
    private int falls;

    // Features: cracks, the chasm, the bridge
    private final int[] fKind = new int[NF];
    private final double[] fStart = new double[NF];
    private final double[] fEnd = new double[NF];
    private final boolean[] fDone = new boolean[NF];
    private double chasmWaitUntil = -1;

    // Falling tiles
    private static final int NT = 10;
    private final double[] tPos = new double[NT];
    private final float[] tY = new float[NT];
    private final float[] tVy = new float[NT];
    private final float[] tRot = new float[NT];
    private final float[] tVr = new float[NT];
    private final int[] tIdx = new int[NT];
    private final boolean[] tLive = new boolean[NT];
    private int tNext;
    private long lastK;

    // Toppling columns
    private static final int NC = 6;
    private final long[] cJ = new long[NC];
    private final double[] cT0 = new double[NC];
    private int cNext;
    private long lastColJ;

    // The pillar that falls across the path
    private int obsState;
    private long obsCol = Long.MIN_VALUE;
    private double obsAt;
    private boolean pillarDone;

    // Events
    private double nextCrackAt;
    private double nextSurgeAt;
    private int surgesDone;
    private boolean surgeOn;
    private double surgeT0;
    private int surgeHits;
    private String surgeSub = "";
    private boolean halfSaid;
    private boolean stairsOn;
    private double stairPos;
    private boolean gapAch;
    private double lastDangerLine = -100;
    private double lastLeadLine = -100;
    private double lastHitLine = -100;
    private int wordIdx;
    private int branch;
    private final DungeonGame.Chars chars = new DungeonGame.Chars(32);

    DungeonCollapse(DungeonGame g) {
        super(g, 4);
    }

    @Override
    void onSize() {
        groundY = h * 0.80f;
        heroX = w * 0.56f;
        slabPx = Math.max(8, Math.round(TILE * PPM * u));
        ppx = slabPx / TILE;
        stripTop = groundY - 56f * u;
        stripH = 216f * u;
    }

    @Override
    float heroX() {
        return heroX;
    }

    @Override
    void enter(double at) {
        sec = at;
        heroPos = 0;
        edgePos = -START_GAP;
        liveRel = 1f;
        state = RUN;
        blocked = false;
        atDoor = false;
        for (int i = 0; i < NF; i++) {
            fKind[i] = F_NONE;
        }
        for (int i = 0; i < NT; i++) {
            tLive[i] = false;
        }
        for (int i = 0; i < NC; i++) {
            cJ[i] = Long.MIN_VALUE;
        }
        lastK = (long) Math.floor(edgePos / TILE);
        lastColJ = (long) Math.floor((edgePos - COL_OFF) / COL_SP);
        obsState = 0;
        obsCol = Long.MIN_VALUE;
        pillarDone = at > 135;
        halfSaid = at > 165;
        nextCrackAt = Math.max(at + 20, 40);
        surgesDone = at > 250 ? 2 : at > 95 ? 1 : 0;
        nextSurgeAt = surgesDone == 0 ? 95 : surgesDone == 1 ? Math.max(at + 20, 250) : 1e9;
        surgeOn = false;
        stairsOn = false;
        chasmWaitUntil = -1;
        branch = 0;
        falls = 0;
        gapAch = false;
    }

    // ---------------------------------------------------------------- backdrop (painted once)

    @Override
    void paintBackdrop(Canvas bc, int bw, int bh) {
        float mid = bh * 0.62f;
        gradient(bc, 0, 0, bw, mid, 0xFF0A0612, 0xFF2A0F2C);
        gradient(bc, 0, mid, bw, bh, 0xFF2A0F2C, 0xFF8A3414);
        // Faint stars - or eyes. The void has eyes. Don't think about it.
        for (int i = 0; i < 90; i++) {
            float x = hash(i * 31 + 7) * bw;
            float y = hash(i * 17 + 3) * mid;
            circle(bc, x, y, (0.8f + hash(i * 5) * 1.8f) * u, i % 9 == 0 ? 0x88FF9A8A : 0x55E8D8FF);
        }
        // Chains hanging from nowhere into nowhere.
        for (int k = 0; k < 4; k++) {
            float cx = bw * (0.12f + k * 0.25f) + hash(k * 11) * 60f * u;
            float len = bh * (0.30f + hash(k * 13 + 1) * 0.25f);
            for (float y = 0; y < len; y += 16f * u) {
                oval(bc, cx - 5f * u, y, cx + 5f * u, y + 18f * u, 0xFF241A2E);
            }
        }
        // Distant floating ruins: other contestants' floors, also falling.
        for (int k = 0; k < 5; k++) {
            float rx = bw * (0.08f + k * 0.2f) + hash(k * 7 + 2) * 80f * u;
            float ry = bh * (0.32f + hash(k * 19 + 4) * 0.30f);
            float rw = (110f + hash(k * 23) * 140f) * u;
            ruin(bc, rx, ry, rw, k);
        }
        // The arena from floor 4, tumbling past, upside down.
        float ax = bw * 0.70f;
        float ay = bh * 0.22f;
        bc.save();
        bc.rotate(160f, ax, ay);
        p.setColor(0xFF2E1E2E);
        rf.set(ax - 90f * u, ay - 34f * u, ax + 90f * u, ay + 34f * u);
        bc.drawArc(rf, 180, 180, true, p);
        for (int i = 0; i < 6; i++) {
            float x = ax - 75f * u + i * 30f * u;
            rect(bc, x, ay - 4f * u, x + 14f * u, ay + 20f * u, 0xFF221624);
        }
        bc.restore();
        // Discount lava, and its sign.
        float lavaTop = bh * 0.94f;
        rect(bc, 0, lavaTop, bw, bh, 0xFFFF6A1A);
        for (int i = 0; i < 40; i++) {
            float x = hash(i * 29 + 9) * bw;
            float y = lavaTop + hash(i * 37 + 5) * (bh - lavaTop);
            float r = (6f + hash(i * 3) * 18f) * u;
            oval(bc, x - r, y - r * 0.4f, x + r, y + r * 0.4f, i % 3 == 0 ? 0xFF8A2A10 : 0xFFFFC04A);
        }
        Fx.glow(bc, bw * 0.5f, bh, bw * 0.6f, 0x44FF7A2A);
        float sx = bw * 0.18f;
        float sy = bh * 0.86f;
        line(bc, sx, sy, sx, lavaTop + 10f * u, 4f * u, 0xFF3A2418);
        rrect(bc, sx - 96f * u, sy - 46f * u, sx + 96f * u, sy + 4f * u, 4f * u, 0xFFE8D8A8);
        Paint tp = new Paint(Paint.ANTI_ALIAS_FLAG);
        tp.setTextAlign(Paint.Align.CENTER);
        tp.setFakeBoldText(true);
        tp.setColor(0xFF8A2010);
        tp.setTextSize(15f * u);
        bc.drawText("DISCOUNT LAVA", sx, sy - 24f * u, tp);
        tp.setFakeBoldText(false);
        tp.setTextSize(11f * u);
        tp.setColor(0xFF4A3020);
        bc.drawText("now 40% less hot!", sx, sy - 8f * u, tp);
    }

    private void ruin(Canvas bc, float x, float y, float rw, int k) {
        int col = 0xFF21152A;
        rect(bc, x, y, x + rw, y + 14f * u, col);
        path.rewind();
        path.moveTo(x, y + 14f * u);
        path.lineTo(x + rw * 0.3f, y + 40f * u);
        path.lineTo(x + rw * 0.55f, y + 22f * u);
        path.lineTo(x + rw * 0.8f, y + 46f * u);
        path.lineTo(x + rw, y + 14f * u);
        path.close();
        p.setColor(col);
        bc.drawPath(path, p);
        int cols = 1 + (int) (hash(k * 41) * 3);
        for (int i = 0; i < cols; i++) {
            float cx = x + rw * (0.2f + i * 0.28f);
            float ch = (30f + hash(k * 5 + i) * 60f) * u;
            rect(bc, cx, y - ch, cx + 12f * u, y, col);
        }
        Fx.glow(bc, x + rw * 0.5f, y - 10f * u, 26f * u, 0x66FF9A3A);
        circle(bc, x + rw * 0.5f, y - 10f * u, 3f * u, 0xFFFFC04A);
    }

    @Override
    void buildExtra() {
        nTiles = (int) Math.ceil(w / (float) slabPx) + 2;
        strip = Bitmap.createBitmap(nTiles * slabPx, Math.max(1, Math.round(stripH)), Bitmap.Config.ARGB_8888);
        Canvas sc = new Canvas(strip);
        float lip = 82f * u;
        float face = 174f * u;
        for (int i = 0; i < nTiles; i++) {
            float x0 = i * slabPx;
            float x1 = x0 + slabPx;
            float var = 0.86f + hash(i * 7 + 3) * 0.26f;
            int top = DungeonHero.shade(0xFF7C708A, var);
            rect(sc, x0, 0, x1, lip, top);
            rect(sc, x0, 0, x1, 8f * u, DungeonHero.shade(top, 0.62f));
            // Flagstone joints, slanted for a little depth.
            line(sc, x0 + 12f * u, 0, x0, lip, 3f * u, DungeonHero.shade(top, 0.58f));
            line(sc, x0, lip * 0.45f, x1, lip * 0.45f, 2f * u, DungeonHero.shade(top, 0.74f));
            line(sc, x0 + slabPx * 0.5f + 6f * u, 0, x0 + slabPx * 0.5f + 3f * u, lip * 0.45f, 2f * u,
                    DungeonHero.shade(top, 0.74f));
            float r = hash(i * 13 + 5);
            if (r < 0.3f) {
                float cx = x0 + slabPx * (0.3f + hash(i) * 0.4f);
                line(sc, cx, lip * 0.5f, cx + 14f * u, lip * 0.7f, 2f * u, 0xFF3A3044);
                line(sc, cx + 14f * u, lip * 0.7f, cx + 4f * u, lip * 0.92f, 2f * u, 0xFF3A3044);
                line(sc, cx + 14f * u, lip * 0.7f, cx + 30f * u, lip * 0.76f, 2f * u, 0xFF3A3044);
            } else if (r < 0.42f) {
                // A rune. It says "slippery" in a language nobody speaks.
                float cx = x0 + slabPx * 0.5f;
                ln.setColor(0xAA6AE8F0);
                ln.setStrokeWidth(2.5f * u);
                sc.drawCircle(cx, lip * 0.7f, 11f * u, ln);
                line(sc, cx - 6f * u, lip * 0.62f, cx + 6f * u, lip * 0.78f, 2.5f * u, 0xAA6AE8F0);
            } else if (r < 0.58f) {
                oval(sc, x0 + 10f * u, lip * 0.18f, x0 + 46f * u, lip * 0.36f, 0x664A8A3A);
            }
            rect(sc, x0, lip - 5f * u, x1, lip, DungeonHero.shade(top, 1.18f));
            // Front face, two courses of blocks.
            int fc = DungeonHero.shade(0xFF463E54, var);
            rect(sc, x0, lip, x1, face, fc);
            line(sc, x0, lip + 46f * u, x1, lip + 46f * u, 2f * u, DungeonHero.shade(fc, 0.7f));
            line(sc, x0 + 1f * u, lip, x0 + 1f * u, lip + 46f * u, 2f * u, DungeonHero.shade(fc, 0.7f));
            line(sc, x0 + slabPx * 0.5f, lip + 46f * u, x0 + slabPx * 0.5f, face, 2f * u,
                    DungeonHero.shade(fc, 0.7f));
            // Rubble underside, jagged.
            path.rewind();
            path.moveTo(x0, face);
            path.lineTo(x0 + slabPx * 0.22f, face + (12f + hash(i * 3 + 1) * 26f) * u);
            path.lineTo(x0 + slabPx * 0.45f, face + (4f + hash(i * 3 + 2) * 10f) * u);
            path.lineTo(x0 + slabPx * 0.70f, face + (16f + hash(i * 3 + 7) * 26f) * u);
            path.lineTo(x1, face);
            path.close();
            p.setColor(DungeonHero.shade(0xFF2E2838, var));
            sc.drawPath(path, p);
        }
    }

    @Override
    void releaseExtra() {
        if (strip != null) {
            strip.recycle();
            strip = null;
        }
    }

    // ---------------------------------------------------------------- world helpers

    private float sx(double m) {
        return heroX + (float) ((m - heroPos) * ppx);
    }

    private double gap() {
        return Math.max(0, heroPos - edgePos);
    }

    private int holeAt(double m) {
        for (int i = 0; i < NF; i++) {
            if ((fKind[i] == F_CRACK || fKind[i] == F_CHASM) && m >= fStart[i] && m < fEnd[i]) {
                return i;
            }
        }
        return -1;
    }

    private int featureAt(double m) {
        for (int i = 0; i < NF; i++) {
            if (fKind[i] != F_NONE && m >= fStart[i] - 0.5 && m < fEnd[i] + 0.5) {
                return i;
            }
        }
        return -1;
    }

    private int bridge() {
        for (int i = 0; i < NF; i++) {
            if (fKind[i] == F_BRIDGE) {
                return i;
            }
        }
        return -1;
    }

    private float sag(double m) {
        int b = bridge();
        if (b < 0 || m < fStart[b] || m > fEnd[b]) {
            return 0f;
        }
        float k = (float) ((m - fStart[b]) / (fEnd[b] - fStart[b]));
        float bounce = 10f * u + g.driveBlend * 16f * u;
        return (60f * u + bounce) * (float) Math.sin(Math.PI * k);
    }

    private double featureTail() {
        double e = heroPos;
        for (int i = 0; i < NF; i++) {
            if (fKind[i] != F_NONE) {
                e = Math.max(e, fEnd[i]);
            }
        }
        return e;
    }

    private int addFeature(int kind, double start, double len) {
        int slot = -1;
        for (int i = 0; i < NF; i++) {
            if (fKind[i] == F_NONE) {
                slot = i;
                break;
            }
        }
        if (slot < 0) {
            // Reuse the one furthest behind.
            slot = 0;
            for (int i = 1; i < NF; i++) {
                if (fEnd[i] < fEnd[slot]) {
                    slot = i;
                }
            }
        }
        fKind[slot] = kind;
        fStart[slot] = start;
        fEnd[slot] = start + len;
        fDone[slot] = false;
        return slot;
    }

    private boolean stroking() {
        return g.restingFor() < 4.5;
    }

    // ---------------------------------------------------------------- world

    @Override
    void step(float dt, double now) {
        sec = now;
        if (w == 0) {
            return;
        }
        double t = g.now;
        boolean onFloor = g.floor == this && g.isPlaying();
        float v = g.speed;
        double typical = Math.max(30, g.profile.typicalWatts());
        float relNow = (float) Math.min(2.5, g.heldWatts() / typical);
        liveRel += (relNow - liveRel) * Math.min(1f, dt / 2f);
        double left = DungeonGame.DURATION[index] - sec;
        stride += v * dt * 1.7f;
        hop += v * dt * 2.6f;

        // ---- the hero
        blocked = false;
        switch (state) {
            case LEAP: {
                float k = (float) ((t - leapT0) / leapDur);
                if (k >= 1f) {
                    heroPos = leapTo;
                    state = RUN;
                    land();
                } else {
                    heroPos = leapFrom + (leapTo - leapFrom) * k;
                }
                break;
            }
            case HANG:
                heroPos += (hangLedge - 0.95 - heroPos) * Math.min(1f, dt * 8f);
                climb += dt * 0.2f;
                if (climb >= 1f) {
                    startYeet();
                }
                break;
            case YEETING: {
                float k = (float) ((t - yeetT0) / YEET_DUR);
                if (k >= 1f) {
                    heroPos = yeetTo;
                    state = RUN;
                    graceUntil = t + 4;
                    g.say(DungeonLines.EV_C, 3);
                    g.shake.kick(10f * u);
                    g.parts.burst(heroX, groundY, 16, 360f * u, 0.7f, 7f * u, 0xFF8A7E96, true);
                    g.fly("BAG YEET!", DungeonGame.NO_NUM, heroX, groundY - 300f * u, 0xFFFFD34A, 28f);
                } else {
                    heroPos = yeetFrom + (yeetTo - yeetFrom) * smooth(k);
                }
                break;
            }
            default: {
                float vh = v + (t < boostUntil ? 1.4f : 0f);
                if (t < stumbleUntil) {
                    vh *= 0.25f;
                }
                if (sag(heroPos) > 0) {
                    vh *= 0.85f;
                }
                if (!onFloor) {
                    vh = 0;
                }
                heroPos += vh * dt;
                stepBlockers(t, onFloor);
                break;
            }
        }

        // ---- the edge
        float ve = 0f;
        if (onFloor && (state == RUN || state == LEAP) && !atDoor) {
            float frac = (float) Math.min(1, sec / DungeonGame.DURATION[index]);
            float target = (0.93f + 0.07f * frac) * (1f + 0.03f * Math.min(g.runs, 3));
            ve = Math.max(0.3f, v - GAIN * (liveRel - target));
            if (surgeOn) {
                ve += 0.9f;
            }
            if (t < stallUntil) {
                ve = Math.min(ve, 0.4f);
            }
            if (t < graceUntil) {
                ve *= 0.5f;
            }
            double rest = g.restingFor();
            if (rest > 9) {
                ve *= Math.max(0f, 1f - (float) (rest - 9) / 3f);
            }
        }
        double next = edgePos + ve * dt;
        // The collapse stops dead at the chasm, thinks about it, then gives up and jumps it.
        for (int i = 0; i < NF; i++) {
            if (fKind[i] == F_CHASM && next >= fStart[i] && edgePos < fEnd[i]) {
                if (chasmWaitUntil < 0) {
                    chasmWaitUntil = t + 5;
                }
                next = t < chasmWaitUntil ? fStart[i] : fEnd[i];
            }
        }
        if (stairsOn) {
            // The stairwell is load-bearing. Allegedly. The collapse stops short of it.
            next = Math.min(next, Math.max(edgePos, stairPos - 6));
        }
        edgePos = Math.max(edgePos, next);
        if (heroPos - edgePos > CAP) {
            edgePos = heroPos - CAP;
        }
        stepFallingTiles(dt, t);

        // ---- caught
        if (onFloor && state == RUN && edgePos >= heroPos - 0.25) {
            double ledge = (Math.floor(heroPos / TILE) + 1) * TILE;
            int hole = holeAt(ledge);
            if (hole >= 0) {
                ledge = fEnd[hole];
            }
            edgePos = ledge + 0.001;
            caught(ledge, t);
        }

        if (!onFloor) {
            return;
        }
        double gap = gap();
        if (state == RUN && gap < 7 && t - lastDangerLine > 30) {
            lastDangerLine = t;
            g.say(DungeonLines.EV_B, 3);
        }
        if (gap >= 28 && t - lastLeadLine > 60) {
            lastLeadLine = t;
            g.say(DungeonLines.EV_A, 2);
        }
        if (!gapAch && gap >= 38) {
            gapAch = true;
            g.achieve(DungeonLines.ACH_GAP, DungeonGame.NO_NUM);
            g.addFans(800, heroX, groundY - 330f * u);
        }

        // ---- beats
        boolean busy = g.decisionActive || state != RUN || surgeOn;
        if (!busy && sec >= nextCrackAt && left > 25) {
            double start = Math.max(heroPos + 15, featureTail() + 5);
            addFeature(F_CRACK, start, 1.8);
            nextCrackAt = sec + 50 + Math.random() * 20;
            g.alert("CRACK AHEAD!", "keep rowing - your next drive is the leap", 3.0, 0xFFFFB13A);
        }
        if (!busy && sec >= nextSurgeAt && left > 25) {
            surgeOn = true;
            surgeT0 = t;
            surgeHits = 0;
            surgesDone++;
            nextSurgeAt = surgesDone == 1 ? Math.max(sec + 60, 250) : 1e9;
            surgeSub = "3 SURGE strokes outrun it  ·  " + Math.round(g.surgeWatts()) + "+ W";
            g.shake.kick(12f * u);
        }
        if (surgeOn) {
            g.alert("THE COLLAPSE IS SPEEDING UP!", surgeSub, 0.2, 0xFFFF5A36);
            g.alertMeter = surgeHits / 3f;
            if (surgeHits >= 3) {
                surgeOn = false;
                stallUntil = t + 5;
                g.clearAlert();
                g.addFans(600, heroX, groundY - 330f * u);
                g.fly("OUTRAN IT!", DungeonGame.NO_NUM, heroX, groundY - 380f * u, 0xFF6AF08A, 34f);
                g.say(DungeonLines.EV_A, 3);
                lastLeadLine = t;
            } else if (t - surgeT0 > 12) {
                surgeOn = false;
                g.clearAlert();
                g.fly("IT'S GAINING", DungeonGame.NO_NUM, heroX - 200f * u, groundY - 330f * u, 0xFFFF6A5A, 26f);
            }
        }
        if (!pillarDone && sec >= 140 && state == RUN) {
            long j = (long) Math.ceil((heroPos + 12 - COL_OFF) / COL_SP);
            double xj = j * COL_SP + COL_OFF;
            if (xj - heroPos >= 12 && xj - heroPos <= 18 && featureAt(xj) < 0
                    && featureAt(xj - COL_LEN * u / ppx) < 0) {
                pillarDone = true;
                obsCol = j;
                obsState = 1;
                obsAt = t;
            }
        }
        if (obsState == 1 && t - obsAt > 0.95) {
            obsState = 2;
            g.say(DungeonLines.EV_D, 3);
            g.shake.kick(16f * u);
            float bx = sx(obsCol * COL_SP + COL_OFF);
            g.parts.burst(bx - COL_LEN * 0.5f * u, groundY - 40f * u, 24, 420f * u, 0.9f, 8f * u, 0xFF8A7E96,
                    true);
        }
        if (!halfSaid && sec >= 168) {
            halfSaid = true;
            g.say(DungeonLines.EV_E, 2);
        }
        if (!stairsOn && left < 24) {
            stairsOn = true;
            stairPos = Math.max(heroPos + Math.max(0, left) * 3.2, featureTail() + 4);
        }
        if (stairsOn) {
            // Anchored in the world, but never further than a slow rower can reach in time.
            stairPos = Math.max(heroPos + 1.2, Math.min(stairPos, heroPos + Math.max(0, left) * 2.4 + 1.5));
        }
        // Dust pouring off the crumbling edge.
        float ex = sx(Math.floor(edgePos / TILE) * TILE);
        if (ex > -40f * u && ex < w && Math.random() < dt * 16) {
            g.parts.spawn(ex + (float) Math.random() * slabPx, groundY + (float) Math.random() * 60f * u,
                    -v * ppx * 0.8f, 20f * u, 1.0f, (3f + (float) Math.random() * 5f) * u, 0xCC8A7E96, true);
        }
        // Bits of ceiling coming down in the last minute.
        if (left < 60 && Math.random() < dt * 1.2) {
            g.parts.spawn((float) Math.random() * w, 60f * u, 0, 60f * u, 1.6f, (5f + (float) Math.random() * 6f) * u,
                    0xFF4A3E56, true);
        }
    }

    private void stepBlockers(double t, boolean onFloor) {
        if (!onFloor) {
            return;
        }
        // The pillar across the path.
        if (obsState >= 1 && obsState <= 2) {
            double obsStart = obsCol * COL_SP + COL_OFF - COL_LEN * u / ppx;
            if (heroPos >= obsStart - 0.9) {
                if (stroking() && obsState == 2) {
                    smash();
                } else {
                    heroPos = obsStart - 0.9;
                    blocked = true;
                }
            }
        }
        // Holes and the bridge.
        for (int i = 0; i < NF; i++) {
            if (fKind[i] == F_NONE || fDone[i]) {
                continue;
            }
            if (fKind[i] == F_BRIDGE) {
                if (heroPos >= fEnd[i]) {
                    fDone[i] = true;
                    g.achieve(DungeonLines.ACH_BRIDGE, DungeonGame.NO_NUM);
                    g.addFans(250, heroX, groundY - 320f * u);
                    g.loot(0);
                }
                continue;
            }
            double lip = fKind[i] == F_CHASM ? 1.6 : 1.3;
            if (heroPos < fStart[i] - lip) {
                continue;
            }
            if (stroking()) {
                startLeap(i, t);
            } else if (fKind[i] == F_CRACK) {
                fDone[i] = true;
                caught(fEnd[i], t);
            } else {
                heroPos = fStart[i] - lip;
                blocked = true;
            }
            return;
        }
        // The stairwell: safe ground, wait at the door.
        if (stairsOn && heroPos >= stairPos - 1.2) {
            heroPos = stairPos - 1.2;
            atDoor = true;
        }
    }

    private void startLeap(int i, double t) {
        fDone[i] = true;
        state = LEAP;
        leapT0 = t;
        leapFrom = heroPos;
        leapFeature = i;
        leapBig = fKind[i] == F_CHASM;
        boolean weak = !leapBig && g.lastRel < 0.7f;
        leapTo = weak ? fEnd[i] + 0.2 : fEnd[i] + (leapBig ? 1.4 : 0.8);
        leapDur = leapBig ? 1.5f : 0.6f;
        leapH = leapBig ? 300f * u : (weak ? 70f : 120f) * u;
        if (weak) {
            stumbleUntil = t + leapDur + 1.0;
        }
        actionAt = leapBig ? t : actionAt;
    }

    private void land() {
        double t = g.now;
        g.shake.kick((leapBig ? 14f : 6f) * u);
        g.parts.burst(heroX, groundY, leapBig ? 22 : 10, 380f * u, 0.7f, 7f * u, 0xFF8A7E96, true);
        if (leapBig) {
            g.achieve(DungeonLines.ACH_CHASM, DungeonGame.NO_NUM);
            g.addFans(1500, heroX, groundY - 360f * u);
            g.fly("STUCK THE LANDING", DungeonGame.NO_NUM, heroX, groundY - 420f * u, 0xFFFFD34A, 30f);
            g.loot(2);
        } else if (t < stumbleUntil) {
            g.fly("SCRAMBLE!", DungeonGame.NO_NUM, heroX, groundY - 320f * u, 0xFFFFB13A, 26f);
        } else {
            g.countHit();
            g.addFans(Math.round(150 * Math.max(0.6f, g.lastRel)), heroX, groundY - 330f * u);
            g.fly(LEAP_WORDS[wordIdx++ % LEAP_WORDS.length], DungeonGame.NO_NUM, heroX, groundY - 290f * u,
                    0xFFFFFFFF, 30f);
            if (t - lastHitLine > 40) {
                lastHitLine = t;
                g.say(DungeonLines.HIT, 2);
            }
        }
    }

    private void caught(double ledge, double t) {
        state = HANG;
        hangLedge = ledge;
        climb = 0f;
        falls++;
        surgeOn = false;
        g.clearAlert();
        g.say(DungeonLines.HURT, 4);
        g.achieve(DungeonLines.ACH_FELL, DungeonGame.NO_NUM);
        g.addFans(-400, heroX, groundY - 300f * u);
        g.shake.kick(16f * u);
        g.parts.burst(heroX, groundY + 20f * u, 20, 420f * u, 1.0f, 7f * u, 0xFF8A7E96, true);
    }

    private void startYeet() {
        state = YEETING;
        yeetT0 = g.now;
        yeetFrom = heroPos;
        double to = hangLedge + YEET;
        int hole = holeAt(to);
        if (hole >= 0) {
            to = fEnd[hole] + 1;
        }
        yeetTo = to;
        yeetDx = sx(hangLedge) - 44f * u - heroX;
        yeetFoot0 = groundY + 202f * u;
        g.addFans(150, heroX, groundY - 260f * u);
    }

    private void smash() {
        obsState = 3;
        actionAt = g.now;
        float bx = sx(obsCol * COL_SP + COL_OFF);
        float len = COL_LEN * u;
        for (int k = 0; k < 4; k++) {
            g.parts.burst(bx - len * (0.15f + k * 0.25f), groundY - 70f * u, 8, 520f * u, 1.0f, 9f * u,
                    0xFF9A8EAA, true);
        }
        g.shake.kick(14f * u);
        g.hitStop(0.08f);
        g.countHit();
        g.addFans(Math.round(300 * Math.max(0.6f, g.lastRel)), heroX + 60f * u, groundY - 330f * u);
        g.fly("SMASH!", DungeonGame.NO_NUM, heroX + 120f * u, groundY - 260f * u, 0xFFFFD34A, 36f);
        g.swing.impact(bx - len + 30f * u, groundY - 80f * u);
    }

    private void stepFallingTiles(float dt, double t) {
        long k = (long) Math.floor(edgePos / TILE);
        if (k - lastK > 4) {
            lastK = k - 4;
        }
        while (lastK < k) {
            double m = lastK * TILE;
            if (holeAt(m + TILE * 0.5) < 0 && sag(m + TILE * 0.5) == 0) {
                int i = tNext;
                tNext = (tNext + 1) % NT;
                tLive[i] = true;
                tPos[i] = m;
                tY[i] = 0;
                tVy[i] = 40f * u;
                tRot[i] = 0;
                tVr[i] = (float) (Math.random() - 0.5) * 120f;
                tIdx[i] = (int) (((lastK % nTiles) + nTiles) % nTiles);
                if (Math.random() < 0.5) {
                    g.parts.spawn(sx(m) + slabPx * 0.5f, groundY, (float) (Math.random() - 0.5) * 120f * u,
                            -80f * u, 0.8f, 6f * u, 0xFF6A5E7A, true);
                }
            } else if (sag(m + TILE * 0.5) > 0) {
                g.parts.spawn(sx(m), groundY + sag(m), 0, 40f * u, 1.2f, 6f * u, 0xFF8A6238, true);
            }
            lastK++;
        }
        for (int i = 0; i < NT; i++) {
            if (!tLive[i]) {
                continue;
            }
            tVy[i] += 1500f * u * dt;
            tY[i] += tVy[i] * dt;
            tRot[i] += tVr[i] * dt;
            if (tY[i] > h) {
                tLive[i] = false;
            }
        }
        long j = (long) Math.floor((edgePos - COL_OFF) / COL_SP);
        if (j - lastColJ > 2) {
            lastColJ = j - 2;
        }
        while (lastColJ < j) {
            lastColJ++;
            cJ[cNext] = lastColJ;
            cT0[cNext] = t;
            cNext = (cNext + 1) % NC;
        }
    }

    // ---------------------------------------------------------------- strokes

    @Override
    void onStrokeLanded(double watts, float rel) {
        if (watts >= g.surgeWatts() && g.floor == this && g.isPlaying()) {
            boostUntil = g.now + 1.8;
            if (surgeOn) {
                surgeHits++;
                g.fly("SURGE!", DungeonGame.NO_NUM, heroX, groundY - 330f * u, 0xFFFFB13A, 26f);
            } else if (state == RUN) {
                g.fly("SPRINT!", DungeonGame.NO_NUM, heroX + 40f * u, groundY - 300f * u, 0xFFFFE08A, 22f);
            }
        }
    }

    private static final int[] RUBBLE = {DungeonSwing.J_ROCK, DungeonSwing.J_BRICK, DungeonSwing.J_ROCK,
            DungeonSwing.J_SKULL};

    /**
     * Visual only: on an open run the crumbling ceiling drops a rock (now and then a skull) into the
     * path of the swing, which bats it away. Not when the drive is about to smash a pillar or jump a
     * chasm - those are the swing's real work. The checks below only read the floor, never change it.
     */
    @Override
    void onCatch() {
        if (w == 0 || state != RUN || atDoor || blocked) {
            return;
        }
        if (obsState == 2) {
            double obsStart = obsCol * COL_SP + COL_OFF - COL_LEN * u / ppx;
            if (obsStart - heroPos < 5) {
                return;
            }
        }
        for (int i = 0; i < NF; i++) {
            if (fKind[i] == F_CHASM && !fDone[i] && fStart[i] - heroPos < 4) {
                return;
            }
        }
        float s = 1.05f * u;
        float bx = heroX + g.swing.contactDX(s);
        float by = groundY + g.swing.contactDY(s);
        int kind = RUBBLE[(int) (Math.random() * RUBBLE.length)];
        g.swing.pitch(kind, bx + 60f * u, groundY - 560f * u, bx, by, 0f);
    }

    @Override
    void onSwing(float power) {
        if (w == 0) {
            return;
        }
        double t = g.now;
        if (state == HANG) {
            climb += 0.34f;
            tugAt = t;
            g.shake.kick(4f * u);
            return;
        }
        if (state != RUN) {
            return;
        }
        // The next drive smashes the pillar if it is close.
        if (obsState == 2) {
            double obsStart = obsCol * COL_SP + COL_OFF - COL_LEN * u / ppx;
            if (obsStart - heroPos < 3.5) {
                smash();
                return;
            }
        }
        // A drive at the chasm's lip is the jump.
        for (int i = 0; i < NF; i++) {
            if (fKind[i] == F_CHASM && !fDone[i] && fStart[i] - heroPos < 2.2) {
                startLeap(i, t);
                return;
            }
        }
        // Every drive kicks dust off the heels.
        g.parts.spawn(heroX - 30f * u, groundY - 6f * u, -200f * u, -60f * u, 0.5f, 7f * u, 0x998A7E96, true);
    }

    @Override
    float viewerFactor() {
        return 1f + 0.6f * clamp01((float) ((12 - gap()) / 12));
    }

    @Override
    float gapMetres() {
        return (float) gap();
    }

    // ---------------------------------------------------------------- decision

    @Override
    double decisionAt() {
        return 0.5;
    }

    @Override
    String decisionTitle() {
        return "THE FLOOR AHEAD IS ALREADY GONE!";
    }

    @Override
    String boldLabel() {
        return "JUMP THE CHASM";
    }

    @Override
    String boldHint() {
        return "a run-up  ·  big lead  ·  gold loot box";
    }

    @Override
    String safeLabel() {
        return "ROPE BRIDGE";
    }

    @Override
    String safeHint() {
        return "slow  ·  wobbly  ·  you lose a little ground";
    }

    @Override
    void onDecision(boolean bold) {
        branch = bold ? 1 : 2;
        double start = Math.max(heroPos + (bold ? 10 : 8), featureTail() + 4);
        if (bold) {
            addFeature(F_CHASM, start, 9);
            chasmWaitUntil = -1;
        } else {
            addFeature(F_BRIDGE, start, 26);
        }
        nextCrackAt = Math.max(nextCrackAt, sec + 30);
    }

    // ---------------------------------------------------------------- draw

    @Override
    void draw(Canvas c) {
        if (back == null || strip == null) {
            return;
        }
        double t = g.now;
        tile(c, back, (float) (heroPos * ppx * 0.08), 0);
        drawEmbers(c, t);
        double lo = heroPos - heroX / ppx - 3;
        double hi = heroPos + (w - heroX) / ppx + 3;
        drawToppling(c, t);
        drawFallingTiles(c);
        long kEdge = (long) Math.floor(edgePos / TILE);
        float ex = sx(kEdge * TILE);
        float danger = clamp01((float) ((14 - gap()) / 14));
        if (ex > -200f * u && ex < w + 200f * u) {
            Fx.glow(c, ex, groundY + 60f * u, 190f * u, 0x55FF4A1A);
        }
        // The floor that is still there.
        double cur = (kEdge + 1) * TILE;
        for (int guard = 0; guard < 5; guard++) {
            int best = -1;
            double bs = Double.MAX_VALUE;
            for (int i = 0; i < NF; i++) {
                if (fKind[i] != F_NONE && fEnd[i] > cur && fStart[i] < bs) {
                    best = i;
                    bs = fStart[i];
                }
            }
            if (best < 0) {
                span(c, cur, hi);
                break;
            }
            if (fStart[best] > cur) {
                span(c, cur, fStart[best]);
            }
            cur = Math.max(cur, fEnd[best]);
        }
        // The tile that is going next shakes.
        double km = kEdge * TILE;
        if (featureAt(km + TILE * 0.5) < 0 && ex < w) {
            float jx = (float) (Math.random() - 0.5) * 5f * u;
            float jy = (float) (Math.random() - 0.5) * 4f * u + (float) ((edgePos - km) / TILE) * 10f * u;
            int idx = (int) (((kEdge % nTiles) + nTiles) % nTiles);
            src.set(idx * slabPx, 0, idx * slabPx + slabPx, strip.getHeight());
            dst.set(ex + jx, stripTop + jy, ex + jx + slabPx, stripTop + jy + strip.getHeight());
            c.drawBitmap(strip, src, dst, bmp);
            line(c, ex + slabPx * 0.2f, stripTop + 20f * u, ex + slabPx * 0.55f, stripTop + 60f * u, 3f * u,
                    0xFF1A1420);
            line(c, ex + slabPx * 0.55f, stripTop + 60f * u, ex + slabPx * 0.4f, stripTop + 82f * u, 3f * u,
                    0xFF1A1420);
        }
        for (int i = 0; i < NF; i++) {
            if (fKind[i] == F_CRACK || fKind[i] == F_CHASM) {
                drawHole(c, i);
            } else if (fKind[i] == F_BRIDGE) {
                drawBridge(c, i, lo, hi);
            }
        }
        drawColumns(c, lo, hi, t);
        if (stairsOn) {
            drawStairs(c, sx(stairPos));
        }
        if (obsState == 2) {
            drawFallenPillar(c, t);
        }
        drawDuffelAhead(c, t);
        drawHero(c, t);
        if (danger > 0.3f && state == RUN) {
            float pulse = 0.6f + 0.4f * (float) Math.abs(Math.sin(t * 5));
            int a = (int) (danger * pulse * 0x99);
            Fx.glow(c, 0, groundY - 140f * u, 520f * u, (a << 24) | 0xFF2A1A);
        }
        drawGapBar(c);
    }

    private void span(Canvas c, double a, double b) {
        float x0 = Math.max(0f, sx(a));
        float x1 = Math.min(w, sx(b));
        if (x1 <= x0) {
            return;
        }
        double off = heroPos * ppx - heroX;
        double sw = strip.getWidth();
        float o = (float) (((off % sw) + sw) % sw);
        c.save();
        c.clipRect(x0, stripTop, x1, stripTop + stripH);
        tile(c, strip, o, stripTop);
        c.restore();
    }

    private void drawEmbers(Canvas c, double t) {
        for (int i = 0; i < 14; i++) {
            float sp = (30f + hash(i * 7 + 1) * 50f) * u;
            float span = h * 0.75f;
            float y = h - (float) ((t * sp + hash(i * 3) * span) % span);
            float x = hash(i * 13 + 2) * w + (float) Math.sin(t * 0.7 + i) * 24f * u;
            circle(c, x, y, (2f + hash(i) * 2.5f) * u, i % 3 == 0 ? 0xCCFFD04A : 0xAAFF7A2A);
        }
    }

    private void drawFallingTiles(Canvas c) {
        for (int i = 0; i < NT; i++) {
            if (!tLive[i]) {
                continue;
            }
            float x = sx(tPos[i]);
            if (x < -slabPx * 2 || x > w + slabPx) {
                continue;
            }
            float cx = x + slabPx * 0.5f;
            float cy = stripTop + strip.getHeight() * 0.5f + tY[i];
            int idx = tIdx[i];
            src.set(idx * slabPx, 0, idx * slabPx + slabPx, strip.getHeight());
            float k = clamp01(tY[i] / (h * 0.6f));
            fade.setAlpha((int) (255 * (1f - 0.7f * k)));
            float sc = 1f - 0.35f * k;
            c.save();
            c.translate(cx, cy);
            c.rotate(tRot[i]);
            c.scale(sc, sc);
            dst.set(-slabPx * 0.5f, -strip.getHeight() * 0.5f, slabPx * 0.5f, strip.getHeight() * 0.5f);
            c.drawBitmap(strip, src, dst, fade);
            c.restore();
        }
    }

    private void drawColumns(Canvas c, double lo, double hi, double t) {
        long j0 = (long) Math.ceil((lo - COL_OFF) / COL_SP);
        long j1 = (long) Math.floor((hi + COL_LEN * u / ppx - COL_OFF) / COL_SP);
        float by = groundY - 36f * u;
        for (long j = j0; j <= j1; j++) {
            double xj = j * COL_SP + COL_OFF;
            if (xj <= edgePos || (j == obsCol && obsState >= 2) || featureAt(xj) >= 0) {
                continue;
            }
            float x = sx(xj);
            if (j == obsCol && obsState == 1) {
                // Wobbles, then goes over toward the hero, across the path.
                double a = t - obsAt;
                float ang;
                if (a < 0.6) {
                    ang = (float) Math.sin(t * 30) * 4f;
                } else {
                    float k = clamp01((float) ((a - 0.6) / 0.35));
                    ang = -90f * k * k;
                }
                c.save();
                c.rotate(ang, x - 24f * u, by);
                column(c, x, by, j, t);
                c.restore();
            } else if (stairsOn && Math.abs(xj - stairPos) < 3.5) {
                continue;
            } else {
                column(c, x, by, j, t);
            }
        }
    }

    private void column(Canvas c, float x, float by, long j, double t) {
        int jj = (int) (j & 0x7FFFFFFF);
        rect(c, x - 34f * u, by - 26f * u, x + 34f * u, by, 0xFF4E465C);
        rect(c, x - 24f * u, by - 300f * u, x + 24f * u, by - 26f * u, 0xFF756A88);
        rect(c, x - 24f * u, by - 300f * u, x - 12f * u, by - 26f * u, 0xFF8C80A0);
        line(c, x + 6f * u, by - 296f * u, x + 6f * u, by - 30f * u, 3f * u, 0xFF5E5470);
        rect(c, x - 36f * u, by - 326f * u, x + 36f * u, by - 300f * u, 0xFF4E465C);
        if (hash(jj * 3 + 1) < 0.5f) {
            line(c, x - 10f * u, by - 220f * u, x + 8f * u, by - 190f * u, 3f * u, 0xFF3A3248);
            line(c, x + 8f * u, by - 190f * u, x - 4f * u, by - 160f * u, 3f * u, 0xFF3A3248);
        }
        if ((jj & 1) == 0) {
            float ty = by - 200f * u;
            line(c, x + 24f * u, ty + 10f * u, x + 44f * u, ty, 5f * u, 0xFF2A2430);
            float fl = (float) Math.sin(t * 13 + jj) * 3f * u;
            Fx.glow(c, x + 46f * u, ty - 16f * u, 80f * u, 0x66FF9A3A);
            circle(c, x + 46f * u, ty - 12f * u, 10f * u, 0xFFFF8A2A);
            circle(c, x + 46f * u, ty - 18f * u + fl, 6f * u, 0xFFFFE08A);
        } else if (hash(jj * 7 + 2) < 0.6f) {
            // A show banner. Even the architecture is branded.
            rect(c, x - 20f * u, by - 292f * u, x + 20f * u, by - 190f * u, 0xFF9B2335);
            circle(c, x, by - 246f * u, 13f * u, 0xFFFFD34A);
            circle(c, x, by - 246f * u, 7f * u, 0xFF9B2335);
        }
    }

    private void drawToppling(Canvas c, double t) {
        float by = groundY - 36f * u;
        for (int i = 0; i < NC; i++) {
            if (cJ[i] == Long.MIN_VALUE || (cJ[i] == obsCol && obsState >= 1)
                    || featureAt(cJ[i] * COL_SP + COL_OFF) >= 0) {
                continue;
            }
            float k = (float) ((t - cT0[i]) / 1.6);
            if (k < 0 || k > 1f) {
                continue;
            }
            float x = sx(cJ[i] * COL_SP + COL_OFF);
            if (x < -400f * u || x > w + 100f * u) {
                continue;
            }
            c.save();
            c.translate(0, k * k * 520f * u);
            c.rotate(-k * k * 110f, x - 24f * u, by);
            column(c, x, by, cJ[i], t);
            c.restore();
        }
    }

    private void drawFallenPillar(Canvas c, double t) {
        float bx = sx(obsCol * COL_SP + COL_OFF);
        float by = groundY - 36f * u;
        c.save();
        c.rotate(-90f, bx - 24f * u, by);
        column(c, bx, by, obsCol, t);
        c.restore();
        float mx = bx - COL_LEN * 0.5f * u;
        rrect(c, mx - 80f * u, by - 116f * u, mx + 80f * u, by - 80f * u, 6f * u, 0xFF1C1424);
        g.bold(c, "DRIVE TO SMASH", mx, by - 91f * u, 14f, 0xFFFFD34A, Paint.Align.CENTER);
    }

    private void drawHole(Canvas c, int i) {
        float x0 = sx(fStart[i]);
        float x1 = sx(fEnd[i]);
        if (x1 < -50f * u || x0 > w + 50f * u) {
            return;
        }
        Fx.glow(c, (x0 + x1) * 0.5f, groundY + 90f * u, Math.max(90f * u, (x1 - x0) * 0.7f), 0x66FF5A1A);
        // Broken lips: rubble teeth hanging off both edges.
        for (int s = 0; s < 2; s++) {
            float x = s == 0 ? x0 : x1;
            float dir = s == 0 ? -1f : 1f;
            for (int k = 0; k < 3; k++) {
                float yy = stripTop + 90f * u + k * 34f * u;
                rect(c, x + dir * (4f + k * 6f) * u - 6f * u, yy, x + dir * (4f + k * 6f) * u + 6f * u,
                        yy + 22f * u, 0xFF2E2838);
            }
            line(c, x, stripTop + 4f * u, x, stripTop + 82f * u, 4f * u, 0xFF1A1420);
        }
        if (fKind[i] == F_CHASM) {
            float px = x0 - 40f * u;
            line(c, px, groundY - 6f * u, px, groundY - 150f * u, 6f * u, 0xFF4A3020);
            rrect(c, px - 84f * u, groundY - 196f * u, px + 84f * u, groundY - 142f * u, 6f * u, 0xFFE8D8A8);
            g.bold(c, "CHASM", px, groundY - 174f * u, 16f, 0xFF8A2010, Paint.Align.CENTER);
            g.label(c, "no refunds", px, groundY - 152f * u, 12f, 0xFF4A3020, Paint.Align.CENTER);
            float fx = x1 + 60f * u;
            line(c, fx, groundY - 6f * u, fx, groundY - 120f * u, 4f * u, 0xFFD8D0E0);
            float wav = (float) Math.sin(g.now * 6) * 6f * u;
            rect(c, fx, groundY - 120f * u, fx + 56f * u, groundY - 92f * u + wav * 0.3f, 0xFF6AF08A);
        }
    }

    private void drawBridge(Canvas c, int i, double lo, double hi) {
        double bs = fStart[i];
        double be = fEnd[i];
        if (sx(be) < -60f * u || sx(bs) > w + 60f * u) {
            return;
        }
        // Posts at each end.
        for (int s = 0; s < 2; s++) {
            double m = s == 0 ? bs : be;
            if (s == 0 && m < edgePos) {
                continue;
            }
            float px = sx(m);
            rect(c, px - 7f * u, groundY - 110f * u, px + 7f * u, groundY + 16f * u, 0xFF5A3A22);
            circle(c, px, groundY - 112f * u, 10f * u, 0xFF6A4A2A);
        }
        double from = Math.max(bs, Math.max(edgePos, lo));
        double to = Math.min(be, hi);
        int p0 = (int) Math.ceil((from - bs) / 0.8);
        int pn = (int) Math.floor((to - bs) / 0.8);
        for (int pi = p0; pi <= pn; pi++) {
            double m = bs + pi * 0.8;
            float x = sx(m);
            float y = groundY + sag(m);
            rect(c, x - 15f * u, y - 4f * u, x + 15f * u, y + 9f * u, (pi & 1) == 0 ? 0xFF8A6238 : 0xFF74502C);
        }
        // Ropes: segments every 2.4 m, sagging with the deck.
        double r0 = Math.max(bs, Math.max(edgePos, lo - 2.4));
        double m = r0;
        while (m < to) {
            double n = Math.min(be, m + 2.4);
            float xa = sx(m);
            float xb = sx(n);
            float ya = groundY + sag(m);
            float yb = groundY + sag(n);
            line(c, xa, ya + 9f * u, xb, yb + 9f * u, 4f * u, 0xFFB89A6A);
            line(c, xa, groundY - 100f * u + sag(m) * 0.6f, xb, groundY - 100f * u + sag(n) * 0.6f, 4f * u,
                    0xFFC8AA7A);
            line(c, xa, ya, xa, groundY - 100f * u + sag(m) * 0.6f, 2.5f * u, 0xFFA88A5A);
            m = n;
        }
    }

    private void drawStairs(Canvas c, float x) {
        if (x < -200f * u || x > w + 200f * u) {
            return;
        }
        float top = groundY - 320f * u;
        Fx.glow(c, x, groundY - 150f * u, 220f * u, 0x5544FF66);
        rect(c, x - 104f * u, top - 30f * u, x + 104f * u, top + 10f * u, 0xFF5A5266);
        rect(c, x - 94f * u, top + 10f * u, x - 62f * u, groundY, 0xFF6E6480);
        rect(c, x + 62f * u, top + 10f * u, x + 94f * u, groundY, 0xFF6E6480);
        rect(c, x - 62f * u, top + 10f * u, x + 62f * u, groundY, 0xFF0E1A12);
        for (int k = 0; k < 6; k++) {
            float y = top + 120f * u + k * 30f * u;
            rect(c, x - 52f * u + k * 14f * u, y, x + 62f * u, y + 8f * u, 0xFF2E6A3A);
        }
        rrect(c, x - 82f * u, top - 82f * u, x + 82f * u, top - 38f * u, 6f * u, 0xFF1C3A22);
        g.bold(c, "STAIRS ↓", x, top - 52f * u, 17f, 0xFF6AFF7A, Paint.Align.CENTER);
        g.label(c, "load-bearing (allegedly)", x, top - 92f * u, 12f, 0xFFB8E8C0, Paint.Align.CENTER);
    }

    private void drawDuffelAhead(Canvas c, double t) {
        if (state == HANG) {
            return;
        }
        float panic = clamp01((float) ((10 - gap()) / 10));
        double bagPos = heroPos + 210f * u / ppx;
        float x = heroX + 210f * u;
        if (state == YEETING) {
            x = heroX + 230f * u;
        }
        float y = groundY + sag(bagPos) - Math.abs((float) Math.sin(hop)) * 30f * u * Math.min(1f, g.speed / 2f);
        if (holeAt(bagPos) >= 0) {
            y -= 70f * u;
        }
        if (atDoor) {
            x = sx(stairPos) + 20f * u;
            y = groundY - Math.abs((float) Math.sin(t * 6)) * 40f * u;
        }
        float mouth = atDoor ? 0.6f : panic > 0.2f ? 0.5f + 0.5f * (float) Math.abs(Math.sin(t * 14)) : 0.15f;
        g.hero.duffel(c, x, y, 1.1f * u, mouth, 0f, false, false, t);
        if (stairsOn && !atDoor) {
            float stx = sx(stairPos);
            if (stx > w - 40f * u) {
                float py = groundY - 250f * u;
                rrect(c, w - 230f * u, py - 30f * u, w - 14f * u, py + 14f * u, 10f * u, 0xF01C3A22);
                chars.clear().add("STAIRS ").addInt(Math.round((float) (stairPos - heroPos))).add(" m  >");
                g.text(c, chars, w - 122f * u, py, 16f, 0xFF6AFF7A, Paint.Align.CENTER, true);
            }
        }
    }

    private void drawHero(Canvas c, double t) {
        float s = 1.05f * u;
        boolean cape = g.runs > 0;
        float panic = clamp01((float) ((10 - gap()) / 10));
        switch (state) {
            case HANG: {
                float lx = sx(hangLedge);
                float ck = smooth(climb);
                float x = lx - 44f * u;
                float foot = groundY + 262f * u - ck * 60f * u;
                g.hero.runner(c, x, foot, s, (float) (t * 9), 0.7f, 0f, DungeonHero.ARMS_POSE, 0f, 0f, 1f, cape, t);
                float tug = (float) Math.max(0, 1 - (t - tugAt) / 0.4);
                float bx = Math.max(g.hero.bladeX + 36f * u, lx + 70f * u) + tug * 26f * u;
                g.hero.duffel(c, bx, groundY, 1.15f * u, 1f, 0.25f + 0.35f * tug, false, false, t);
                // Strain lines over the bag: it is pulling.
                for (int k = 0; k < 3; k++) {
                    float a = -0.6f + k * 0.6f;
                    float r0 = 60f * u;
                    float r1 = 80f * u + tug * 20f * u;
                    line(c, bx + (float) Math.cos(a) * r0 * 0.6f, groundY - 40f * u + (float) Math.sin(a) * r0,
                            bx + (float) Math.cos(a) * r1 * 0.6f, groundY - 40f * u + (float) Math.sin(a) * r1,
                            3f * u, 0xCCFFFFFF);
                }
                g.bold(c, "EVERY DRIVE HEAVES", lx + 40f * u, groundY - 150f * u, 15f, 0xFFFFD34A,
                        Paint.Align.CENTER);
                return;
            }
            case YEETING: {
                float k = clamp01((float) ((t - yeetT0) / YEET_DUR));
                float x = heroX + yeetDx * (1f - k);
                float foot = yeetFoot0 + (groundY - yeetFoot0) * k - (float) Math.sin(Math.PI * k) * 260f * u;
                c.save();
                c.rotate(360f * smooth(k), x, foot - 120f * s);
                g.hero.runner(c, x, foot, s, 1.2f, 1f, 0f, DungeonHero.ARMS_POSE, 0f, 0f, 1f, cape, t);
                c.restore();
                return;
            }
            case LEAP: {
                float k = clamp01((float) ((t - leapT0) / leapDur));
                float foot = groundY - (float) Math.sin(Math.PI * k) * leapH;
                int arms = leapBig ? DungeonHero.ARMS_POSE : DungeonHero.ARMS_PUMP;
                g.hero.runner(c, heroX, foot, s, 1.2f, 1f, 0f, arms, 0.25f, 0f, 1f, cape, t);
                return;
            }
            default:
                break;
        }
        float run = blocked || atDoor ? 0.15f : Math.min(1f, g.speed / 3f);
        float bound = g.driveBlend * (float) Math.sin(Math.PI * g.phase) * 34f * u * run;
        float foot = groundY + sag(heroPos) - bound;
        float x = atDoor ? sx(stairPos) - 70f * u : heroX + g.driveBlend * g.phase * 22f * u;
        boolean swinging = t - actionAt < 0.5;
        // On the run the oar is a weapon every stroke (it smashes the pillars on the same swing).
        int arms = atDoor ? DungeonHero.ARMS_POSE : DungeonHero.ARMS_WEAPON;
        float swing = swinging ? smooth((float) ((t - actionAt) / 0.3)) : g.phase;
        float lean = 0.16f + 0.14f * run + 0.12f * panic + (t < stumbleUntil ? 0.35f : 0f);
        float mouth = panic > 0.3f || g.phase > 0.5f ? 0.9f : 0.1f;
        if (t < boostUntil && run > 0.3f) {
            // Sprint streaks.
            for (int k = 0; k < 5; k++) {
                float yy = foot - 40f * u - k * 38f * u;
                float len = (90f + hash(k * 5) * 80f) * u;
                float off = (float) ((t * 900 + k * 137) % 200) * u;
                line(c, x - 80f * u - off, yy, x - 80f * u - off - len, yy, 4f * u, 0x88FFFFFF);
            }
        }
        if (arms == DungeonHero.ARMS_WEAPON) {
            g.swing.pose(g.hero, g.heroCeiling(x));
        }
        g.hero.runner(c, x, foot, s, stride, run, swing, arms, lean, 0f, mouth, cape, t);
    }

    private void drawGapBar(Canvas c) {
        if (state == HANG || state == YEETING) {
            return;
        }
        float bw = Math.min(w * 0.56f, 900f * u);
        float l = (w - bw) / 2f;
        float t = h - 50f * u;
        rrect(c, l - 16f * u, t - 40f * u, l + bw + 16f * u, h - 8f * u, 12f * u, 0xF015101A);
        float gap = (float) gap();
        float frac = clamp01(gap / CAP);
        int col = gap < 7 ? 0xFFFF5A36 : gap < 15 ? 0xFFFFB13A : 0xFF6AF08A;
        g.bold(c, "THE EDGE", l, t - 12f * u, 15f, 0xFFFF5A36, Paint.Align.LEFT);
        g.bold(c, "ROWBERT", l + bw, t - 12f * u, 15f, 0xFFE8E0F0, Paint.Align.RIGHT);
        chars.clear();
        if (atDoor) {
            chars.add("SAFE AT THE STAIRS");
            col = 0xFF6AF08A;
        } else {
            chars.addInt(Math.round(gap)).add(" m LEAD");
        }
        g.text(c, chars, l + bw / 2f, t - 12f * u, 17f, col, Paint.Align.CENTER, true);
        rrect(c, l, t, l + bw, t + 20f * u, 8f * u, 0xFF2A1A22);
        float fx = l + bw * (1f - frac);
        if (frac > 0.01f) {
            rrect(c, fx, t, l + bw, t + 20f * u, 8f * u, col);
        }
        circle(c, fx, t + 10f * u, 13f * u, 0xFFFF5A36);
        circle(c, fx, t + 10f * u, 6f * u, 0xFF2A0A08);
        circle(c, l + bw, t + 10f * u, 12f * u, 0xFFF0C8A0);
    }
}

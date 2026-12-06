package com.codex.waterrowerdiagnostic;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;

/**
 * Floor 6, THE SEASON FINALE: a live game-show stage. ROWBERT runs on the show's treadmill (the most
 * expensive thing on the show, and it is a conveyor belt) while the props department feeds foam
 * boulders, cardboard knights, inflatable chickens and prize crates down the belt at him. Every drive
 * is a swing. HOSTILE hosts in person, on a giant monitor, and the studio audience's applause-o-meter
 * is wired to the rower's power against their own usual.
 *
 * <p>Three rounds and a stunt, so something is at stake every few seconds:
 * <ol>
 *   <li>SMASH THE PROPS - rest and a prop clobbers you, draining fans.</li>
 *   <li>THE WHEEL - the treadmill drives a prize wheel; every stroke spins it. The result is rigged
 *       by how hard the rower spun it (in their favour, if they pulled).</li>
 *   <li>The stunt decision - the flaming hoop, or a hug from the mascot (it is a mimic).</li>
 *   <li>THE AUDIENCE VOTE - LIVE vs LEAVE, a count every 15 s; power drives the needle.</li>
 *   <li>The ENCORE, then the exit door opens and ROWBERT walks off the belt into the ending.</li>
 * </ol>
 */
final class DungeonFinale extends DungeonFloor {

    private static final float PPM = 70f;
    private static final String[] WORDS = {"SMASH!", "BONK!", "PROP DOWN!", "WHAM!", "NOT THE PROPS!", "CRUNCH!",
            "UNION RULES!"};
    private static final String[] SEG_LABEL = {"2x FANS", "NOTHING", "BOX?", "NOTHING", "2x FANS", "NOTHING", "BOX?",
            "NOTHING"};
    private static final int[] SEG_COLOUR = {0xFFFFC23A, 0xFF5A2A8A, 0xFFE8433A, 0xFF2A5A9A, 0xFFFFC23A, 0xFF5A2A8A,
            0xFFE8433A, 0xFF2A5A9A};
    private static final int[] PROP_COLOUR = {0xFF9A8E86, 0xFFC8955A, 0xFFFFD23A, 0xFFFFC23A};

    private static final double WHEEL_AT = 150;
    private static final double VOTE_AT = 255;
    private static final double VOTE_END = 390;
    private static final int RES_DOUBLE = 0;
    private static final int RES_BOX = 1;
    private static final int RES_NOTHING = 2;

    private final DungeonMobs mobs = new DungeonMobs();
    private final DungeonGame.Chars chars = new DungeonGame.Chars(64);

    // Layout
    private float groundY;
    private float heroX0;
    private float beltL;
    private float beltR;
    private float audTop;
    private float doorX;
    private float hostX;
    private float hostY;
    private float appX;
    private float wheelR;
    private float wheelHomeX;
    private float wheelY;
    private float gridX0;
    private float gridY0;
    private float cell;
    private int gridCols;
    private int gridRows;
    private Bitmap audience;
    private Bitmap wheel;
    private final RectF wr = new RectF();
    private final Paint logoPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint subPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private float logoX;
    private float logoY;
    private float logoA = 1f;

    // World
    private double sec;
    private double beltScroll;
    private float stride;
    private float lunge;
    private float bagMouth;
    private float liveRel = 1f;
    private float applause;
    private double nextSpawnAt;
    private int spawned;
    private int smashed;
    private float latchAccum;
    private double lastHurtLine = -100;
    private double lastHitLine = -100;
    private double lastLoot = -100;
    private int wordIdx;
    private double spotAt = -100;
    private float spotX;
    private boolean saidRound1;
    private boolean saidEncore;
    private boolean cameo1;
    private boolean cameo2;
    private double cameo2At = -100;

    // The wheel
    private int wheelPhase;
    private double wheelT0;
    private float wheelX;
    private float wheelAng;
    private float wheelOmega;
    private float spinRelSum;
    private int spinStrokes;
    private float spinLen;
    private boolean respin;
    private int wheelResult = -1;
    private float settleFrom;
    private float settleD;
    private float settleDur;

    // The stunt
    private int stunt;
    private int stuntPhase;
    private double stuntT0;
    private float stuntX;
    private int branch;
    private boolean mimicShown;

    // The vote
    private boolean voteOn;
    private boolean voteDone;
    private boolean voteWon;
    private double voteNext;
    private int votesLive;
    private int votesLeave;
    private float needle = 0.5f;
    private double lastVoteLine = -100;
    private double voteFlashAt = -100;
    private boolean voteFlashLive;

    DungeonFinale(DungeonGame g) {
        super(g, 5);
    }

    @Override
    void onSize() {
        groundY = h * 0.74f;
        heroX0 = w * 0.30f;
        beltL = w * 0.16f;
        beltR = w * 0.86f;
        audTop = h * 0.86f;
        doorX = w * 0.925f;
        hostX = w * 0.15f;
        hostY = h * 0.44f;
        appX = w * 0.86f;
        wheelR = 130f * u;
        wheelHomeX = w * 0.68f;
        wheelY = groundY - 150f * u;
        cell = 26f * u;
        gridX0 = w * 0.24f;
        gridY0 = h * 0.22f;
        gridCols = (int) ((w * 0.56f) / cell);
        gridRows = (int) ((h * 0.34f) / cell);
        logoX = gridX0 + gridCols * cell * 0.5f;
        logoY = gridY0 + gridRows * cell * 0.46f;
        logoPaint.setTextAlign(Paint.Align.CENTER);
        logoPaint.setFakeBoldText(true);
        logoPaint.setTextSize(78f * u);
        subPaint.setTextAlign(Paint.Align.CENTER);
        subPaint.setFakeBoldText(true);
        subPaint.setTextSize(22f * u);
    }

    @Override
    float heroX() {
        return heroX0;
    }

    @Override
    void enter(double at) {
        sec = at;
        mobs.clear();
        nextSpawnAt = g.now + 6;
        spawned = 0;
        smashed = 0;
        liveRel = 1f;
        applause = 0.4f;
        saidRound1 = at > 12;
        saidEncore = at > VOTE_END + 5;
        cameo1 = at > 110;
        cameo2 = at > 420;
        wheelPhase = at >= WHEEL_AT ? 6 : 0;
        wheelResult = -1;
        respin = false;
        stunt = 0;
        stuntPhase = 0;
        branch = 0;
        voteOn = false;
        voteDone = at > VOTE_END - 20;
        voteWon = false;
        votesLive = 0;
        votesLeave = 0;
        needle = 0.5f;
    }

    // ---------------------------------------------------------------- backdrop (painted once)

    @Override
    void paintBackdrop(Canvas bc, int bw, int bh) {
        gradient(bc, 0, 0, bw, bh, 0xFF0A0818, 0xFF1E1236);
        Paint tp = new Paint(Paint.ANTI_ALIAS_FLAG);
        tp.setTextAlign(Paint.Align.CENTER);
        tp.setFakeBoldText(true);
        // Spotlight cones, baked.
        for (int k = 0; k < 4; k++) {
            float sx = bw * (0.18f + k * 0.21f);
            path.rewind();
            path.moveTo(sx - 18f * u, 0);
            path.lineTo(sx + 18f * u, 0);
            path.lineTo(sx + 150f * u + k * 20f * u, groundY);
            path.lineTo(sx - 150f * u + k * 10f * u, groundY);
            path.close();
            p.setColor(0x10FFFFFF);
            bc.drawPath(path, p);
        }
        // The LED wall.
        rect(bc, gridX0 - 10f * u, gridY0 - 10f * u, gridX0 + gridCols * cell + 6f * u, gridY0 + gridRows * cell + 6f * u,
                0xFF0C0A16);
        for (int r = 0; r < gridRows; r++) {
            for (int cc = 0; cc < gridCols; cc++) {
                float x = gridX0 + cc * cell;
                float y = gridY0 + r * cell;
                float hsh = hash(r * 977 + cc * 31);
                int col = hsh < 0.08f ? 0xFF4A1A5A : hsh < 0.14f ? 0xFF1A3A5A : 0xFF17132A;
                rect(bc, x, y, x + cell - 4f * u, y + cell - 4f * u, col);
            }
        }
        float lx = gridX0 + gridCols * cell * 0.5f;
        float ly = gridY0 + gridRows * cell * 0.46f;
        // The glow stays baked; the title itself is drawn live so it can step aside for a banner.
        Fx.glow(bc, lx, ly - 20f * u, 300f * u, 0x55FF5FC8);
        // Side curtains.
        for (int s = 0; s < 2; s++) {
            float x0 = s == 0 ? 0 : bw * 0.965f;
            float x1 = s == 0 ? bw * 0.035f : bw;
            rect(bc, x0, 0, x1, audTop, 0xFF7A1424);
            for (float x = x0 + 8f * u; x < x1; x += 14f * u) {
                line(bc, x, 0, x, audTop, 4f * u, 0xFF5A0C18);
            }
        }
        // Stage floor, glossy, with the lights in it.
        gradient(bc, 0, groundY + 30f * u, bw, audTop, 0xFF231A36, 0xFF0E0A18);
        for (int i = 0; i < 12; i++) {
            float x = hash(i * 17 + 3) * bw;
            line(bc, x, groundY + 70f * u, x + 30f * u, audTop - 10f * u, 3f * u, 0x18FFFFFF);
        }
        rect(bc, 0, h * 0.835f, bw, h * 0.845f, 0xFF3A2A4A);
        for (int i = 0; i < 16; i++) {
            circle(bc, (i + 0.5f) / 16f * bw, h * 0.84f, 5f * u, 0xFF6A5A3A);
        }
        // The treadmill: frame, legs, belt, rollers and the control panel.
        rect(bc, beltL - 34f * u, groundY + 30f * u, beltR + 34f * u, groundY + 58f * u, 0xFF3A3A4A);
        rect(bc, beltL - 34f * u, groundY + 30f * u, beltR + 34f * u, groundY + 36f * u, 0xFF6A6A7A);
        for (int k = 0; k < 5; k++) {
            float x = beltL + (beltR - beltL) * k / 4f;
            rect(bc, x - 8f * u, groundY + 58f * u, x + 8f * u, h * 0.835f, 0xFF2A2A36);
        }
        rect(bc, beltL, groundY, beltR, groundY + 30f * u, 0xFF1A1A22);
        circle(bc, beltL, groundY + 15f * u, 18f * u, 0xFF8A8A9A);
        circle(bc, beltR, groundY + 15f * u, 18f * u, 0xFF8A8A9A);
        circle(bc, beltL, groundY + 15f * u, 6f * u, 0xFF2A2A36);
        circle(bc, beltR, groundY + 15f * u, 6f * u, 0xFF2A2A36);
        tp.setTextSize(11f * u);
        tp.setColor(0xFFB8B8C8);
        bc.drawText("THE MOST EXPENSIVE THING ON THE SHOW  ·  DO NOT LICK", (beltL + beltR) / 2f, groundY + 52f * u, tp);
        // DUFFEL's contestant podium.
        float px = bw * 0.08f;
        rect(bc, px - 70f * u, groundY - 60f * u, px + 70f * u, h * 0.835f, 0xFF2A4A8A);
        rect(bc, px - 76f * u, groundY - 70f * u, px + 76f * u, groundY - 56f * u, 0xFFFFD34A);
        rrect(bc, px - 56f * u, groundY - 30f * u, px + 56f * u, groundY + 10f * u, 6f * u, 0xFF0E1A3A);
        tp.setTextSize(19f * u);
        tp.setColor(0xFFFFD34A);
        bc.drawText("DUFFEL", px, groundY - 2f * u, tp);
        for (int k = 0; k < 3; k++) {
            circle(bc, px - 30f * u + k * 30f * u, groundY + 40f * u, 6f * u, 0xFFFFE8F4);
        }
        // HOSTILE's rig: a truss from the ceiling.
        line(bc, hostX, 0, hostX, hostY - 90f * u, 6f * u, 0xFF4A4A5A);
        for (float y = 10f * u; y < hostY - 100f * u; y += 24f * u) {
            line(bc, hostX - 8f * u, y, hostX + 8f * u, y + 12f * u, 2f * u, 0xFF4A4A5A);
        }
        // The applause sign (off) and its meter frame.
        float ay = h * 0.30f;
        rrect(bc, appX - 92f * u, ay - 26f * u, appX + 92f * u, ay + 22f * u, 8f * u, 0xFF2A1A22);
        tp.setTextSize(22f * u);
        tp.setColor(0xFF5A3A3A);
        bc.drawText("APPLAUSE", appX, ay + 8f * u, tp);
        float mt = h * 0.36f;
        float mb = h * 0.60f;
        rrect(bc, appX - 26f * u, mt - 6f * u, appX + 26f * u, mb + 6f * u, 8f * u, 0xFF15101A);
        for (int k = 0; k < 10; k++) {
            float y1 = mb - (mb - mt) * k / 10f;
            float y0 = y1 - (mb - mt) / 10f + 4f * u;
            rect(bc, appX - 18f * u, y0, appX + 18f * u, y1, 0xFF2A2234);
        }
        // The exit door, closed.
        float dt = groundY - 260f * u;
        rect(bc, doorX - 62f * u, dt - 10f * u, doorX + 62f * u, groundY + 30f * u, 0xFF4A3A2A);
        rect(bc, doorX - 52f * u, dt, doorX + 52f * u, groundY + 30f * u, 0xFF2A1E16);
        rrect(bc, doorX - 50f * u, dt - 60f * u, doorX + 50f * u, dt - 22f * u, 6f * u, 0xFF1C2A22);
        tp.setTextSize(18f * u);
        tp.setColor(0xFF3A5A40);
        bc.drawText("EXIT", doorX, dt - 34f * u, tp);
    }

    @Override
    void buildExtra() {
        // The studio audience, from behind: three rows of heads, a few signs.
        int ah = Math.max(1, Math.round(h - audTop + 30f * u));
        audience = Bitmap.createBitmap(w, ah, Bitmap.Config.ARGB_8888);
        Canvas ac = new Canvas(audience);
        Paint tp = new Paint(Paint.ANTI_ALIAS_FLAG);
        tp.setTextAlign(Paint.Align.CENTER);
        tp.setFakeBoldText(true);
        String[] signs = {"ROW!", "DUFFEL 4 PRES", "LEAVE", "HI MOM", "LIVE!!", "MORE LEGS"};
        for (int r = 0; r < 3; r++) {
            float rad = (22f + r * 5f) * u;
            float y = 30f * u + r * 32f * u;
            float step = rad * 2.25f;
            int n = 0;
            for (float x = (r % 2) * step * 0.5f; x < w + rad; x += step) {
                int k = (int) (x / step) + r * 50;
                if (r == 0 && hash(k * 7) < 0.22f) {
                    String sgn = signs[(int) (hash(k * 3) * signs.length)];
                    float sy = y - 46f * u;
                    line(ac, x, sy + 10f * u, x, y, 4f * u, 0xFF6A5A4A);
                    rrect(ac, x - 62f * u, sy - 22f * u, x + 62f * u, sy + 12f * u, 4f * u, 0xFFF4F0E0);
                    tp.setColor(n % 2 == 0 ? 0xFFC81E3A : 0xFF1E3AC8);
                    tp.setTextSize(15f * u);
                    ac.drawText(sgn, x, sy + 2f * u, tp);
                    n++;
                }
                int body = DungeonHero.shade(0xFF2A2240, 0.8f + hash(k) * 0.5f);
                oval(ac, x - rad * 1.3f, y + rad * 0.6f, x + rad * 1.3f, y + rad * 3f, body);
                int hair = hash(k * 5 + 1) < 0.5f ? 0xFF1A1420 : DungeonHero.shade(0xFF6A4A2A, 0.6f + hash(k) * 0.6f);
                circle(ac, x, y, rad, hair);
                ln.setColor(0x55FFE8C0);
                ln.setStrokeWidth(3f * u);
                rf.set(x - rad, y - rad, x + rad, y + rad);
                ac.drawArc(rf, 200, 140, false, ln);
            }
        }
        // The wheel's face.
        int ws = Math.max(1, Math.round(2 * (wheelR + 16f * u)));
        wheel = Bitmap.createBitmap(ws, ws, Bitmap.Config.ARGB_8888);
        Canvas wc = new Canvas(wheel);
        float c0 = ws / 2f;
        RectF box = new RectF(c0 - wheelR, c0 - wheelR, c0 + wheelR, c0 + wheelR);
        Paint fp = new Paint(Paint.ANTI_ALIAS_FLAG);
        for (int i = 0; i < 8; i++) {
            fp.setColor(SEG_COLOUR[i]);
            wc.drawArc(box, -90 + i * 45, 45, true, fp);
        }
        tp.setTextSize(15f * u);
        for (int i = 0; i < 8; i++) {
            wc.save();
            wc.rotate(i * 45 + 22.5f, c0, c0);
            tp.setColor(SEG_COLOUR[i] == 0xFFFFC23A ? 0xFF3A1A0A : 0xFFFFFFFF);
            wc.drawText(SEG_LABEL[i], c0, c0 - wheelR * 0.60f, tp);
            wc.restore();
        }
        ln.setColor(0xFFFFD34A);
        ln.setStrokeWidth(12f * u);
        wc.drawCircle(c0, c0, wheelR, ln);
        for (int i = 0; i < 16; i++) {
            double a = i * Math.PI / 8;
            circle(wc, c0 + (float) Math.cos(a) * wheelR, c0 + (float) Math.sin(a) * wheelR, 4f * u, 0xFFFFFFFF);
        }
        circle(wc, c0, c0, 28f * u, 0xFF2A1A22);
        circle(wc, c0, c0, 15f * u, 0xFFFFD34A);
    }

    @Override
    void releaseExtra() {
        if (audience != null) {
            audience.recycle();
            audience = null;
        }
        if (wheel != null) {
            wheel.recycle();
            wheel = null;
        }
    }

    // ---------------------------------------------------------------- world

    private double left() {
        return DungeonGame.DURATION[index] - sec;
    }

    private boolean wheelBusy() {
        return wheelPhase >= 1 && wheelPhase <= 5;
    }

    @Override
    void step(float dt, double now) {
        sec = now;
        if (w == 0) {
            return;
        }
        double t = g.now;
        boolean onFloor = g.floor == this && g.isPlaying();
        float v = g.speed;
        float beltPx = v * PPM * u;
        beltScroll += beltPx * dt;
        stride += v * dt * 1.6f;
        lunge += ((g.phase > 0.2f ? 1f : 0f) * g.phase - lunge) * Math.min(1f, dt * 10f);
        bagMouth = Math.max(0f, bagMouth - dt * 1.5f);
        double typical = Math.max(30, g.profile.typicalWatts());
        float relNow = (float) Math.min(2.5, g.heldWatts() / typical);
        liveRel += (relNow - liveRel) * Math.min(1f, dt / 2f);
        applause += (clamp01((liveRel - 0.55f) / 0.75f) - applause) * Math.min(1f, dt * 1.5f);
        double left = left();

        // Props on the belt.
        if (onFloor && !saidRound1 && sec >= 8) {
            saidRound1 = true;
            g.alert("ROUND 1: SMASH THE PROPS", "every drive is a swing  ·  rest and they clobber you", 4.5,
                    0xFFFFD34A);
        }
        boolean quiet = wheelBusy() || stunt != 0 || left < 30;
        if (onFloor && sec >= 8 && !quiet && g.now >= nextSpawnAt && mobs.count() < 4) {
            spawned++;
            int kind = spawned % 5 == 0 ? 3 : (int) (Math.random() * 3);
            mobs.spawn(kind, beltR + 30f * u, kind == 3 ? 1.1f : 0.5f);
            double base = voteOn ? 4.2 + Math.random() * 1.4 : sec >= VOTE_END ? 2.2 + Math.random() * 0.8
                    : 2.8 + Math.random() * 1.0;
            nextSpawnAt = g.now + base / g.ngScale();
        }
        float holdMax = 3.2f / g.ngScale();
        mobs.step(dt, heroX0 + 18f * u * lunge, beltPx, 40f * u, 150f * u, 120f * u, holdMax, 2000f * u, w, h);
        int latched = mobs.latched();
        if (latched > 0) {
            latchAccum += dt * 4f * latched;
            if (latchAccum >= 12f) {
                latchAccum -= 12f;
                g.addFans(-15, heroX0 + 30f * u, groundY - 260f * u);
            }
            if (t - lastHurtLine > 20) {
                lastHurtLine = t;
                g.say(DungeonLines.HURT, 2);
                g.achieve(DungeonLines.ACH_LATCHED, DungeonGame.NO_NUM);
            }
        }

        if (onFloor) {
            stepWheel(dt, t);
            stepStunt(dt, t);
            stepVote(dt, t);
            if (!cameo1 && sec >= 110) {
                cameo1 = true;
                g.sayIndex(DungeonLines.EV_F, 0, 2);
            }
            if (!cameo2 && sec >= 420) {
                cameo2 = true;
                cameo2At = t;
                g.sayIndex(DungeonLines.EV_F, 1, 2);
                g.fly("FLOWERS FROM SWOLETAUR", DungeonGame.NO_NUM, w * 0.5f, groundY - 330f * u, 0xFFFF8AC8, 24f);
                for (int k = 0; k < 3; k++) {
                    g.parts.burst(w * (0.4f + k * 0.1f), audTop, 10, 420f * u, 1.4f, 7f * u,
                            k == 1 ? 0xFF6AE86A : 0xFFFF8AC8, true);
                }
            }
            if (!saidEncore && sec >= VOTE_END + 2 && !voteOn) {
                saidEncore = true;
                g.alert("ENCORE!", "smash everything - the props budget is gone anyway", 4.5, 0xFFFF5FC8);
            }
        }
        // The spotlight chases big hits.
        if (t - spotAt < 1.5) {
            spotX += (heroX0 + 80f * u - spotX) * Math.min(1f, dt * 6f);
        }
    }

    private void stepWheel(float dt, double t) {
        if (wheelPhase == 0 && sec >= WHEEL_AT) {
            wheelPhase = 1;
            wheelT0 = t;
            wheelX = w + wheelR + 40f * u;
            wheelOmega = 0;
            spinRelSum = 0;
            spinStrokes = 0;
            respin = false;
            g.say(DungeonLines.EV_A, 4);
        }
        switch (wheelPhase) {
            case 1: {
                float k = smooth((float) ((t - wheelT0) / 1.4));
                wheelX = wheelHomeX + (w + wheelR + 40f * u - wheelHomeX) * (1f - k);
                if (k >= 1f) {
                    wheelPhase = 2;
                    wheelT0 = t;
                    spinLen = 16f;
                }
                break;
            }
            case 2: {
                float k = (float) ((t - wheelT0) / spinLen);
                g.alert(respin ? "SPIN AGAIN!" : "ROUND 2: SPIN THE WHEEL",
                        "every stroke spins it  ·  harder spins win more", 0.2, 0xFFFFC23A);
                g.alertMeter = clamp01(k);
                wheelOmega = Math.max(wheelOmega * (1f - 0.35f * dt), g.speed * 40f);
                wheelAng += wheelOmega * dt;
                if (k >= 1f) {
                    float avg = spinStrokes > 0 ? spinRelSum / spinStrokes : 0f;
                    wheelResult = avg >= 1.05f ? RES_DOUBLE : avg >= 0.85f || respin ? RES_BOX : RES_NOTHING;
                    if (respin && avg >= 1.05f) {
                        wheelResult = RES_DOUBLE;
                    }
                    int seg = wheelResult == RES_DOUBLE ? (Math.random() < 0.5 ? 0 : 4)
                            : wheelResult == RES_BOX ? (Math.random() < 0.5 ? 2 : 6)
                            : 1 + 2 * (int) (Math.random() * 4);
                    float omega = Math.max(wheelOmega, 260f);
                    float target = 360f - (seg * 45f + 22.5f);
                    float cur = ((wheelAng % 360f) + 360f) % 360f;
                    float d = ((target - cur) % 360f + 360f) % 360f + 360f;
                    settleFrom = wheelAng;
                    settleD = d;
                    settleDur = 2f * d / omega;
                    wheelPhase = 3;
                    wheelT0 = t;
                    g.clearAlert();
                }
                break;
            }
            case 3: {
                float k = clamp01((float) ((t - wheelT0) / settleDur));
                wheelAng = settleFrom + settleD * (1f - (1f - k) * (1f - k));
                wheelOmega = 2f * settleD / settleDur * (1f - k);
                if (k >= 1f) {
                    wheelPhase = 4;
                    wheelT0 = t;
                    revealWheel(t);
                }
                break;
            }
            case 4:
                if (t - wheelT0 > 4.5) {
                    if (wheelResult == RES_NOTHING && !respin) {
                        respin = true;
                        wheelPhase = 2;
                        wheelT0 = t;
                        spinLen = 9f;
                        spinRelSum = 0;
                        spinStrokes = 0;
                    } else {
                        wheelPhase = 5;
                        wheelT0 = t;
                    }
                }
                break;
            case 5: {
                float k = smooth((float) ((t - wheelT0) / 1.4));
                wheelX = wheelHomeX + (w + wheelR + 40f * u - wheelHomeX) * k;
                if (k >= 1f) {
                    wheelPhase = 6;
                    nextSpawnAt = g.now + 2;
                }
                break;
            }
            default:
                break;
        }
    }

    private void revealWheel(double t) {
        g.sayIndex(DungeonLines.EV_B, wheelResult, 4);
        g.achieve(DungeonLines.ACH_WHEEL, DungeonGame.NO_NUM);
        g.shake.kick(10f * u);
        float fx = wheelHomeX;
        float fy = wheelY - wheelR - 40f * u;
        if (wheelResult == RES_DOUBLE) {
            g.fly("DOUBLE FANS!", DungeonGame.NO_NUM, fx, fy, 0xFFFFD34A, 36f);
            g.addFans((int) Math.min(20000, Math.max(2000, g.fans / 4)), fx, fy - 50f * u);
            confetti(fx, wheelY);
        } else if (wheelResult == RES_BOX) {
            g.fly("MYSTERY BOX!", DungeonGame.NO_NUM, fx, fy, 0xFFFF5FC8, 34f);
            g.loot(2);
            confetti(fx, wheelY);
        } else {
            g.fly("NOTHING", DungeonGame.NO_NUM, fx, fy, 0xFFB8B8C8, 34f);
        }
        spotAt = t;
        spotX = fx;
    }

    private void confetti(float x, float y) {
        int[] cols = CONFETTI;
        for (int k = 0; k < 4; k++) {
            g.parts.burst(x, y, 10, 620f * u, 1.6f, 6f * u, cols[k], true);
        }
    }

    private static final int[] CONFETTI = {0xFFFFD34A, 0xFFFF5FC8, 0xFF35D0BA, 0xFF8FB4FF};

    private void stepStunt(float dt, double t) {
        if (stunt == 0) {
            return;
        }
        float beltPx = g.speed * PPM * u;
        if (stunt == 1) {
            // The flaming hoop rides the belt; at the hero, he leaps through it.
            if (stuntPhase == 1) {
                stuntX -= (beltPx + 60f * u) * dt;
                if (stuntX <= heroX0 + 130f * u) {
                    stuntPhase = 2;
                    stuntT0 = t;
                }
            } else if (stuntPhase == 2) {
                float k = (float) ((t - stuntT0) / 0.9);
                stuntX = heroX0 + 130f * u - 260f * u * clamp01(k);
                if (Math.random() < 0.6) {
                    g.parts.spawn(stuntX + ((float) Math.random() - 0.5f) * 40f * u,
                            groundY - 250f * u + ((float) Math.random() - 0.5f) * 240f * u, -60f * u, -120f * u, 0.5f,
                            7f * u, 0xFFFF9A2A, false);
                }
                if (k >= 1f) {
                    stuntPhase = 3;
                    g.achieve(DungeonLines.ACH_HOOP, DungeonGame.NO_NUM);
                    g.addFans(2000, heroX0, groundY - 380f * u);
                    g.fly("EYEBROWS: GONE", DungeonGame.NO_NUM, heroX0, groundY - 430f * u, 0xFFFF9A2A, 30f);
                    g.shake.kick(12f * u);
                    confetti(heroX0, groundY - 200f * u);
                    spotAt = t;
                    spotX = heroX0;
                }
            } else {
                stuntX -= (beltPx + 60f * u) * dt;
                if (stuntX < beltL) {
                    g.parts.burst(stuntX, groundY - 200f * u, 18, 360f * u, 0.8f, 6f * u, 0xFFFF9A2A, true);
                    stunt = 0;
                    nextSpawnAt = g.now + 1.5;
                }
            }
        } else {
            // The mascot: rides in, hugs, reveals it is a mimic, leaves.
            if (stuntPhase == 1) {
                stuntX -= (beltPx + 70f * u) * dt;
                if (stuntX <= heroX0 + 120f * u) {
                    stuntX = heroX0 + 120f * u;
                    stuntPhase = 2;
                    stuntT0 = t;
                }
            } else if (stuntPhase == 2) {
                stuntX = heroX0 + 120f * u;
                double a = t - stuntT0;
                if (Math.random() < 0.15) {
                    g.parts.spawn(stuntX - 60f * u, groundY - 300f * u, ((float) Math.random() - 0.5f) * 80f * u,
                            -140f * u, 1.2f, 8f * u, 0xFFFF6A9A, false);
                }
                if (a > 1.6 && !mimicShown) {
                    mimicShown = true;
                    g.achieve(DungeonLines.ACH_MASCOT, DungeonGame.NO_NUM);
                    g.fly("IT'S A MIMIC", DungeonGame.NO_NUM, stuntX, groundY - 400f * u, 0xFFFF6A5A, 30f);
                    g.shake.kick(8f * u);
                }
                if (a > 3.6) {
                    stuntPhase = 3;
                    g.addFans(500, heroX0, groundY - 330f * u);
                }
            } else {
                stuntX += 300f * u * dt;
                if (stuntX > w + 200f * u) {
                    stunt = 0;
                    nextSpawnAt = g.now + 1.5;
                }
            }
        }
    }

    private void stepVote(float dt, double t) {
        if (!voteOn && !voteDone && sec >= VOTE_AT) {
            voteOn = true;
            voteNext = sec + 15;
            votesLive = 0;
            votesLeave = 0;
            needle = 0.5f;
            g.say(DungeonLines.EV_C, 4);
            g.alert("FINAL ROUND: THE AUDIENCE VOTE", "your power is the needle  ·  a count every 15 s", 4.5,
                    0xFF6AF08A);
        }
        if (!voteOn) {
            return;
        }
        float target = clamp01(0.5f + (liveRel - 0.95f) * 1.4f);
        needle += (target - needle) * Math.min(1f, dt / 4f);
        if (sec >= voteNext) {
            voteNext += 15;
            voteFlashAt = t;
            voteFlashLive = needle >= 0.5f;
            if (voteFlashLive) {
                votesLive++;
                g.addFans(250, w * 0.5f, h * 0.44f);
            } else {
                votesLeave++;
            }
            g.shake.kick(5f * u);
            if (t - lastVoteLine > 28) {
                if (votesLive > votesLeave) {
                    lastVoteLine = t;
                    g.say(DungeonLines.EV_D, 2);
                } else if (votesLeave > votesLive) {
                    lastVoteLine = t;
                    g.say(DungeonLines.EV_E, 3);
                }
            }
        }
        if (sec >= VOTE_END) {
            voteOn = false;
            voteDone = true;
            voteWon = votesLive >= votesLeave;
            if (voteWon) {
                g.achieve(DungeonLines.ACH_VOTE, DungeonGame.NO_NUM);
                g.addFans(3000, w * 0.5f, h * 0.4f);
                g.loot(3);
                g.alert("THE PEOPLE HAVE SPOKEN: LIVE!", "they like you. they really, grudgingly like you", 4.5,
                        0xFF6AF08A);
                confetti(w * 0.5f, h * 0.45f);
            } else {
                g.addFans(500, w * 0.5f, h * 0.4f);
                g.alert("LEAVE WINS... OVERRULED", "the producers like the ratings more than the audience", 4.5,
                        0xFFFF8A3A);
            }
        }
    }

    // ---------------------------------------------------------------- strokes

    @Override
    void onStrokeLanded(double watts, float rel) {
        if (wheelPhase == 2) {
            wheelOmega = Math.min(1100f, wheelOmega + 170f * rel);
            spinRelSum += rel;
            spinStrokes++;
        }
    }

    private static final int[] STUDIO_JUNK = {DungeonSwing.J_CHICKEN, DungeonSwing.J_BRICK, DungeonSwing.J_FINGER,
            DungeonSwing.J_CHICKEN};

    /**
     * Visual only: with nothing on the belt in reach, the studio lobs a rubber chicken or a foam brick
     * for him to bat into the audience, so the swing always has something to hit. Read-only checks.
     */
    @Override
    void onCatch() {
        if (w == 0 || stunt != 0 || left() < 8
                || DungeonSwing.threat(mobs, heroX0 + 18f * u * lunge, 40f * u, 330f * u)) {
            return;
        }
        float s = 1.05f * u;
        float bx = heroX0 + 18f * u * lunge + g.swing.contactDX(s);
        float by = groundY + g.swing.contactDY(s);
        int kind = STUDIO_JUNK[(int) (Math.random() * STUDIO_JUNK.length)];
        g.swing.pitch(kind, Math.min(w + 40f * u, bx + 760f * u), groundY - 400f * u, bx, by, 110f * u);
    }

    @Override
    void onSwing(float power) {
        if (w == 0) {
            return;
        }
        int hits = mobs.hit(heroX0 + 18f * u * lunge, 40f * u, 330f * u, power, power);
        if (hits == 0) {
            return;
        }
        boolean crit = power >= 1.15f;
        float hy = groundY - 120f * u;
        // Visual only: where the blade landed, and how hard what it hit leaves.
        g.swing.fling(mobs, u);
        g.swing.impact(mobs.lastHitX - 10f * u, groundY - 96f * u);
        if (mobs.lastHitWounded) {
            g.fly("DENT!", DungeonGame.NO_NUM, mobs.lastHitX, hy - 120f * u, 0xFFFFFFFF, 24f);
            g.countHit();
        }
        int k = mobs.lastKills;
        if (k <= 0) {
            return;
        }
        smashed += k;
        for (int n = 0; n < k; n++) {
            g.countHit();
        }
        int type = mobs.lastKillType;
        int each = Math.round(70f * power * (crit ? 2f : 1f));
        g.addFans(each * k, mobs.lastKillX, hy - 150f * u);
        g.fly(crit ? "CRIT!" : WORDS[wordIdx++ % WORDS.length], DungeonGame.NO_NUM, mobs.lastKillX, hy - 90f * u,
                crit ? 0xFFFF6A5A : 0xFFFFFFFF, crit ? 34f : 28f);
        g.parts.burst(mobs.lastKillX, hy - 30f * u, 14, 520f * u, 0.9f, 6f * u, PROP_COLOUR[type], true);
        g.parts.burst(mobs.lastKillX, hy - 30f * u, 6, 420f * u, 0.8f, 5f * u, 0xFFFFFFFF, true);
        g.shake.kick((crit ? 11f : 6f) * u);
        if (crit) {
            g.hitStop(0.07f);
            spotAt = g.now;
        }
        bagMouth = 1f;
        if (type == 3 && g.now - lastLoot > 50) {
            lastLoot = g.now;
            g.loot(0);
        }
        if (g.now - lastHitLine > 25) {
            lastHitLine = g.now;
            g.say(DungeonLines.HIT, 2);
        }
    }

    @Override
    float viewerFactor() {
        return 0.8f + 0.6f * applause;
    }

    // ---------------------------------------------------------------- decision

    @Override
    double decisionAt() {
        return 0.45;
    }

    @Override
    String decisionTitle() {
        return "FINAL STUNT! PICK ONE!";
    }

    @Override
    String boldLabel() {
        return "THE FLAMING HOOP";
    }

    @Override
    String boldHint() {
        return "leap it  ·  huge fans  ·  eyebrows not included";
    }

    @Override
    String safeLabel() {
        return "HUG THE MASCOT";
    }

    @Override
    String safeHint() {
        return "soft  ·  safe  ·  probably just a mascot";
    }

    @Override
    void onDecision(boolean bold) {
        branch = bold ? 1 : 2;
        stunt = bold ? 1 : 2;
        stuntPhase = 1;
        mimicShown = false;
        stuntX = beltR + 60f * u;
        stuntT0 = g.now;
    }

    // ---------------------------------------------------------------- draw

    @Override
    void draw(Canvas c) {
        if (back == null || audience == null) {
            return;
        }
        double t = g.now;
        double left = left();
        c.drawBitmap(back, 0, 0, bmp);
        drawLeds(c, t);
        drawLogo(c);
        drawSpots(c, t);
        g.hero.host(c, hostX, hostY, 1.6f * u, g.hostTalk(), g.hostMood(), t);
        drawApplause(c, t);
        drawDoor(c, left);
        drawBelt(c);
        if (wheelPhase >= 1 && wheelPhase <= 5) {
            drawWheel(c, t);
        }
        for (int i = 0; i < DungeonMobs.MAX; i++) {
            if (mobs.state[i] != DungeonMobs.NONE && mobs.state[i] != DungeonMobs.LATCH) {
                drawProp(c, i, t);
            }
        }
        if (stunt == 1) {
            drawHoop(c, t, true);
        } else if (stunt == 2) {
            drawMascot(c, t);
        }
        // DUFFEL on its podium, cheering with the audience.
        float bounce = Math.abs((float) Math.sin(t * (4 + applause * 6))) * (8f + 22f * applause) * u;
        g.hero.duffel(c, w * 0.08f, groundY - 70f * u - bounce, 1.2f * u,
                Math.max(bagMouth, applause > 0.7f ? 0.6f : 0.1f), 0f, true, true, t);
        drawHero(c, t, left);
        for (int i = 0; i < DungeonMobs.MAX; i++) {
            if (mobs.state[i] == DungeonMobs.LATCH) {
                drawProp(c, i, t);
            }
        }
        if (stunt == 1) {
            drawHoop(c, t, false);
        } else if (stunt == 2 && stuntPhase == 2) {
            drawHug(c, t);
        }
        drawBulbs(c, t);
        drawAudience(c, t);
        if (voteOn || (voteDone && sec < VOTE_END + 4)) {
            drawVote(c, t);
        }
        drawRoundPill(c, left);
    }

    /** The show's title on the LED wall. It fades out while a round banner or a choice is up, or its
     *  letters would stick out above and below the panel like strikethrough. */
    private void drawLogo(Canvas c) {
        logoA += ((g.bannerUp() ? 0f : 1f) - logoA) * 0.2f;
        if (logoA < 0.02f) {
            return;
        }
        int a = (int) (logoA * 255f) << 24;
        logoPaint.setColor(a | 0x7A1A6A);
        c.drawText("FLOORFALL", logoX + 4f * u, logoY + 4f * u, logoPaint);
        logoPaint.setColor(a | 0xFFD34A);
        c.drawText("FLOORFALL", logoX, logoY, logoPaint);
        subPaint.setColor(a | 0xFFE8F4);
        c.drawText("THE  SEASON  FINALE", logoX, logoY + 40f * u, subPaint);
    }

    private void drawLeds(Canvas c, double t) {
        int step = (int) (t * 6);
        int col = applause > 0.7f ? 0xFFFF5FC8 : applause > 0.4f ? 0xFF35D0BA : 0xFF5A4A8A;
        for (int k = 0; k < 8; k++) {
            int r = (int) (hash(step * 13 + k * 7) * gridRows);
            int cc = (int) (hash(step * 29 + k * 11 + 1) * gridCols);
            float x = gridX0 + cc * cell;
            float y = gridY0 + r * cell;
            rect(c, x, y, x + cell - 4f * u, y + cell - 4f * u, col);
        }
    }

    private void drawSpots(Canvas c, double t) {
        for (int k = 0; k < 2; k++) {
            float top = w * (0.30f + k * 0.42f);
            float aim = t - spotAt < 1.5 ? spotX : w * (0.5f + 0.32f * (float) Math.sin(t * 0.4 + k * 2.4));
            path.rewind();
            path.moveTo(top - 14f * u, 0);
            path.lineTo(top + 14f * u, 0);
            path.lineTo(aim + 110f * u, groundY + 20f * u);
            path.lineTo(aim - 110f * u, groundY + 20f * u);
            path.close();
            p.setColor(t - spotAt < 1.5 ? 0x26FFF4C8 : 0x14FFFFFF);
            c.drawPath(path, p);
        }
    }

    private void drawApplause(Canvas c, double t) {
        float ay = h * 0.30f;
        boolean lit = applause > 0.6f;
        if (lit && (t % 0.5) < 0.38) {
            rrect(c, appX - 92f * u, ay - 26f * u, appX + 92f * u, ay + 22f * u, 8f * u, 0xFFE8433A);
            g.bold(c, "APPLAUSE", appX, ay + 8f * u, 19f, 0xFFFFF4E0, Paint.Align.CENTER);
        }
        float mt = h * 0.36f;
        float mb = h * 0.60f;
        int n = Math.round(applause * 10f);
        for (int k = 0; k < n; k++) {
            float y1 = mb - (mb - mt) * k / 10f;
            float y0 = y1 - (mb - mt) / 10f + 4f * u;
            int col = k >= 8 ? 0xFFFF5A36 : k >= 5 ? 0xFFFFC23A : 0xFF6AF08A;
            rect(c, appX - 18f * u, y0, appX + 18f * u, y1, col);
        }
    }

    private void drawDoor(Canvas c, double left) {
        if (left > 25) {
            return;
        }
        float k = clamp01((float) ((25 - left) / 2.5));
        float dt = groundY - 260f * u;
        // Fixed radius, fading alpha: the glow cache keys on radius, so a growing one would allocate.
        Fx.glow(c, doorX, groundY - 130f * u, 200f * u, ((int) (k * 0x66) << 24) | 0x44FF66);
        rect(c, doorX - 52f * u, dt, doorX + 52f * u, groundY + 30f * u, 0xFFE8FFE0);
        // The door swings open: the panel narrows toward its hinge.
        rect(c, doorX - 52f * u, dt, doorX - 52f * u + 104f * u * (1f - 0.85f * k), groundY + 30f * u, 0xFF4A3424);
        rrect(c, doorX - 50f * u, dt - 60f * u, doorX + 50f * u, dt - 22f * u, 6f * u, 0xFF1C3A22);
        g.bold(c, "EXIT", doorX, dt - 34f * u, 18f, 0xFF6AFF7A, Paint.Align.CENTER);
        g.label(c, "(real)", doorX, dt - 72f * u, 12f, 0xFFB8E8C0, Paint.Align.CENTER);
    }

    private void drawBelt(Canvas c) {
        float gap = 60f * u;
        float off = (float) (beltScroll % gap);
        for (float x = beltR - off; x > beltL; x -= gap) {
            line(c, x, groundY + 3f * u, x, groundY + 27f * u, 3f * u, 0xFF3A3A48);
        }
        line(c, beltL, groundY + 1f * u, beltR, groundY + 1f * u, 3f * u, 0xFF4A4A58);
    }

    private void drawWheel(Canvas c, double t) {
        float x = wheelX;
        float y = wheelY;
        // Stand, and the drive belt from the treadmill: your legs are literally spinning it.
        line(c, x, y, x - 90f * u, groundY, 10f * u, 0xFF6A6A7A);
        line(c, x, y, x + 90f * u, groundY, 10f * u, 0xFF6A6A7A);
        if (wheelPhase >= 2 && wheelPhase <= 4) {
            line(c, beltR, groundY + 2f * u, x, y - 16f * u, 4f * u, 0xFF2A2A36);
            line(c, beltR, groundY + 28f * u, x, y + 16f * u, 4f * u, 0xFF2A2A36);
        }
        float half = wheel.getWidth() / 2f;
        c.save();
        c.rotate(wheelAng, x, y);
        c.drawBitmap(wheel, x - half, y - half, bmp);
        c.restore();
        // Pointer at the top; it flashes on the result.
        boolean flash = wheelPhase == 4 && ((t - wheelT0) % 0.3) < 0.15;
        path.rewind();
        path.moveTo(x - 20f * u, y - wheelR - 26f * u);
        path.lineTo(x + 20f * u, y - wheelR - 26f * u);
        path.lineTo(x, y - wheelR + 10f * u);
        path.close();
        p.setColor(flash ? 0xFFFFFFFF : 0xFFE8433A);
        c.drawPath(path, p);
        if (wheelPhase == 2) {
            // Blur ticks when it is really going.
            float sp = clamp01(wheelOmega / 900f);
            if (sp > 0.2f) {
                ln.setColor((int) (sp * 120) << 24 | 0xFFFFFF);
                ln.setStrokeWidth(5f * u);
                wr.set(x - wheelR - 18f * u, y - wheelR - 18f * u, x + wheelR + 18f * u, y + wheelR + 18f * u);
                c.drawArc(wr, (float) (wheelAng % 360), 70f * sp, false, ln);
                c.drawArc(wr, (float) (wheelAng % 360) + 180f, 70f * sp, false, ln);
            }
        }
    }

    private void drawProp(Canvas c, int i, double t) {
        int st = mobs.state[i];
        float x = mobs.x[i];
        float y = groundY + mobs.y[i];
        float s = u * (0.95f + mobs.seed[i] * 0.15f);
        if (st == DungeonMobs.FLY) {
            g.swing.streaks(c, x, y - 80f * s, mobs.vx[i], mobs.vy[i], mobs.t[i]);
        }
        c.save();
        if (st == DungeonMobs.FLY) {
            c.translate(x, y - 80f * s);
            c.rotate(mobs.rot[i]);
            c.translate(0, 80f * s);
        } else if (st == DungeonMobs.LATCH) {
            float bonk = (float) Math.abs(Math.sin(mobs.t[i] * 9)) * 18f;
            c.translate(x + 30f * u, groundY);
            c.rotate(-10f - bonk);
        } else {
            float wob = (float) Math.sin(t * 5 + mobs.seed[i] * 6) * 3f;
            c.translate(x, y);
            c.rotate(wob + 30f * mobs.hurt[i] / 0.35f);
        }
        switch (mobs.type[i]) {
            case 0:
                drawBoulder(c, s);
                break;
            case 1:
                drawKnight(c, s, t);
                break;
            case 2:
                drawChicken(c, s, t);
                break;
            default:
                drawCrate(c, s, t);
                break;
        }
        c.restore();
    }

    private void drawBoulder(Canvas c, float s) {
        circle(c, 0, -70f * s, 70f * s, 0xFF8A7E76);
        circle(c, -34f * s, -110f * s, 42f * s, 0xFF9A8E86);
        circle(c, 30f * s, -118f * s, 36f * s, 0xFF968A82);
        circle(c, -20f * s, -96f * s, 16f * s, 0xFFB8ACA4);
        // Price tag: it is foam, and it was expensive.
        rect(c, 40f * s, -60f * s, 86f * s, -36f * s, 0xFFF4F0E0);
        line(c, 40f * s, -48f * s, 22f * s, -56f * s, 2f * s, 0xFFF4F0E0);
    }

    private void drawKnight(Canvas c, float s, double t) {
        // A cardboard knight cut-out on a stand, slightly bent.
        line(c, 20f * s, -10f * s, 50f * s, -120f * s, 6f * s, 0xFF8A6A3A);
        rect(c, -38f * s, -150f * s, 38f * s, -20f * s, 0xFFC8955A);
        rect(c, -30f * s, -140f * s, 30f * s, -30f * s, 0xFF9AA0AA);
        circle(c, 0, -176f * s, 30f * s, 0xFFC8955A);
        circle(c, 0, -176f * s, 24f * s, 0xFF9AA0AA);
        line(c, -20f * s, -176f * s, 20f * s, -176f * s, 5f * s, 0xFF2A2A36);
        line(c, -40f * s, -110f * s, -90f * s, -200f * s, 8f * s, 0xFFD8DCE4);
        line(c, -30f * s, -20f * s, -30f * s, 0, 10f * s, 0xFFC8955A);
        line(c, 30f * s, -20f * s, 30f * s, 0, 10f * s, 0xFFC8955A);
    }

    private void drawChicken(Canvas c, float s, double t) {
        float sq = (float) Math.sin(t * 7) * 4f * s;
        oval(c, -60f * s, -130f * s + sq, 60f * s, -40f * s, 0xFFFFD23A);
        circle(c, -50f * s, -150f * s + sq, 30f * s, 0xFFFFD23A);
        circle(c, -50f * s, -184f * s + sq, 10f * s, 0xFFE8433A);
        circle(c, -38f * s, -180f * s + sq, 9f * s, 0xFFE8433A);
        rect(c, -98f * s, -154f * s + sq, -76f * s, -142f * s + sq, 0xFFFF8A2A);
        circle(c, -58f * s, -156f * s + sq, 5f * s, 0xFF1A1420);
        line(c, -20f * s, -40f * s, -26f * s, 0, 6f * s, 0xFFFF8A2A);
        line(c, 20f * s, -40f * s, 26f * s, 0, 6f * s, 0xFFFF8A2A);
        oval(c, 10f * s, -110f * s + sq, 56f * s, -70f * s, 0xFFF0C02A);
    }

    private void drawCrate(Canvas c, float s, double t) {
        float pulse = 0.5f + 0.5f * (float) Math.sin(t * 6);
        Fx.glow(c, 0, -70f * s, 110f * s, 0x55FFD34A);
        rect(c, -66f * s, -136f * s, 66f * s, 0, 0xFFC8901A);
        rect(c, -58f * s, -128f * s, 58f * s, -8f * s, 0xFFFFC23A);
        line(c, -58f * s, -128f * s, 58f * s, -8f * s, 6f * s, 0xFFC8901A);
        line(c, 58f * s, -128f * s, -58f * s, -8f * s, 6f * s, 0xFFC8901A);
        rrect(c, -50f * s, -86f * s, 50f * s, -50f * s, 6f * s, 0xFF3A1A0A);
        g.bold(c, "PRIZE", 0, -60f * s, 13f * (s / u), DungeonHero.mix(0xFFFFD34A, 0xFFFFFFFF, pulse),
                Paint.Align.CENTER);
    }

    private void drawHoop(Canvas c, double t, boolean backHalf) {
        float x = stuntX;
        float cy = groundY - 250f * u;
        float rx = 36f * u;
        float ry = 130f * u;
        if (backHalf) {
            line(c, x, cy + ry, x, groundY, 8f * u, 0xFF6A6A7A);
            rect(c, x - 40f * u, groundY - 8f * u, x + 40f * u, groundY, 0xFF4A4A5A);
            Fx.glow(c, x, cy, 190f * u, 0x55FF7A1A);
        }
        ln.setColor(0xFFE8531A);
        ln.setStrokeWidth(14f * u);
        wr.set(x - rx, cy - ry, x + rx, cy + ry);
        c.drawArc(wr, backHalf ? -90 : 90, 180, false, ln);
        // Flames dance around the ring.
        for (int k = 0; k < 6; k++) {
            float a = (float) (k / 6.0 * Math.PI) + (backHalf ? (float) -Math.PI / 2 : (float) Math.PI / 2);
            float fx = x + (float) Math.cos(a) * rx;
            float fy = cy + (float) Math.sin(a) * ry;
            float fl = (float) Math.abs(Math.sin(t * 11 + k * 1.7)) * 8f * u;
            circle(c, fx, fy - 10f * u - fl, 15f * u, 0xFFFF7A1A);
            circle(c, fx, fy - 16f * u - fl, 8f * u, 0xFFFFE08A);
        }
    }

    private void drawMascot(Canvas c, double t) {
        float x = stuntX;
        float waddle = (float) Math.sin(t * 8) * 6f;
        boolean open = stuntPhase == 2 && t - stuntT0 > 1.6;
        c.save();
        c.rotate(stuntPhase == 2 ? 0 : waddle, x, groundY);
        line(c, x - 40f * u, groundY - 60f * u, x - 44f * u, groundY - 4f * u, 26f * u, 0xFF1A8A8A);
        line(c, x + 40f * u, groundY - 60f * u, x + 44f * u, groundY - 4f * u, 26f * u, 0xFF1A8A8A);
        oval(c, x - 110f * u, groundY - 330f * u, x + 110f * u, groundY - 40f * u, 0xFF2AB8B0);
        oval(c, x - 70f * u, groundY - 230f * u, x + 70f * u, groundY - 70f * u, 0xFF8AE8D8);
        circle(c, x - 80f * u, groundY - 320f * u, 28f * u, 0xFF2AB8B0);
        circle(c, x + 80f * u, groundY - 320f * u, 28f * u, 0xFF2AB8B0);
        // Googly eyes: the pupils roll around on their own.
        for (int k = 0; k < 2; k++) {
            float ex = x - 38f * u + k * 70f * u;
            float ey = groundY - 262f * u;
            circle(c, ex, ey, 26f * u, 0xFFFFFFFF);
            double a = t * (3 + k) + k;
            circle(c, ex + (float) Math.cos(a) * 11f * u, ey + (float) Math.sin(a) * 11f * u, 11f * u, 0xFF1A1420);
        }
        // The zipper. Then the zipper opens.
        if (open) {
            oval(c, x - 56f * u, groundY - 190f * u, x + 56f * u, groundY - 100f * u, 0xFF5E1020);
            for (int k = 0; k < 5; k++) {
                float tx = x - 44f * u + k * 22f * u;
                rect(c, tx, groundY - 186f * u, tx + 12f * u, groundY - 168f * u, 0xFFFFFFFF);
                rect(c, tx + 6f * u, groundY - 122f * u, tx + 18f * u, groundY - 104f * u, 0xFFFFFFFF);
            }
        } else {
            line(c, x - 50f * u, groundY - 146f * u, x + 50f * u, groundY - 146f * u, 4f * u, 0xFFC8D0D8);
            line(c, x - 30f * u, groundY - 200f * u, x + 30f * u, groundY - 196f * u, 6f * u, 0xFF1A6A6A);
        }
        if (stuntPhase != 2) {
            line(c, x - 100f * u, groundY - 200f * u, x - 150f * u, groundY - 250f * u + waddle * u * 3f, 24f * u,
                    0xFF2AB8B0);
            line(c, x + 100f * u, groundY - 200f * u, x + 150f * u, groundY - 250f * u - waddle * u * 3f, 24f * u,
                    0xFF2AB8B0);
        }
        c.restore();
    }

    private void drawHug(Canvas c, double t) {
        float x = stuntX;
        float squeeze = (float) Math.abs(Math.sin((t - stuntT0) * 5)) * 10f * u;
        // The arms wrap round ROWBERT, over the top of him.
        line(c, x - 100f * u, groundY - 200f * u, heroX0 - 40f * u + squeeze, groundY - 190f * u, 26f * u,
                0xFF2AB8B0);
        line(c, x - 96f * u, groundY - 150f * u, heroX0 - 36f * u + squeeze, groundY - 130f * u, 24f * u,
                0xFF26A8A0);
        circle(c, heroX0 - 40f * u + squeeze, groundY - 190f * u, 16f * u, 0xFF2AB8B0);
        circle(c, heroX0 - 36f * u + squeeze, groundY - 130f * u, 15f * u, 0xFF26A8A0);
    }

    private void drawHero(Canvas c, double t, double left) {
        float s = 1.05f * u;
        boolean cape = g.runs > 0;
        float exitK = smooth((float) ((6 - left) / 6));
        float x = heroX0 + 18f * u * lunge;
        if (exitK > 0) {
            x = heroX0 + (doorX - 10f * u - heroX0) * exitK;
        }
        float foot = groundY;
        int arms = DungeonHero.ARMS_WEAPON;
        float run = Math.min(1f, g.speed / 3f);
        float swing = g.phase;
        float lean = 0.10f + 0.10f * run + 0.16f * lunge;
        if (stunt == 1 && stuntPhase == 2) {
            float k = clamp01((float) ((t - stuntT0) / 0.9));
            foot = groundY - (float) Math.sin(Math.PI * k) * 140f * u;
            arms = DungeonHero.ARMS_POSE;
            run = 1f;
            lean = 0.3f;
        }
        if (exitK > 0.9f) {
            arms = DungeonHero.ARMS_POSE;
            run = 0.2f;
        } else if (exitK > 0) {
            run = 0.6f;
        }
        boolean yelling = mobs.latched() > 0 || g.phase > 0.55f || stuntPhase == 2;
        if (arms == DungeonHero.ARMS_WEAPON) {
            g.swing.pose(g.hero, g.heroCeiling(x));
        }
        g.hero.runner(c, x, foot, s, stride, run, swing, arms, lean, 0f, yelling ? 0.85f : 0.1f, cape, t);
    }

    private void drawBulbs(Canvas c, double t) {
        int phase = (int) (t * (6 + applause * 8));
        float y = h * 0.84f;
        for (int i = 0; i < 16; i++) {
            if ((i + phase) % 4 == 0) {
                circle(c, (i + 0.5f) / 16f * w, y, 7f * u, 0xFFFFE08A);
            }
        }
    }

    private void drawAudience(Canvas c, double t) {
        float bob = applause * 6f * u * (float) Math.abs(Math.sin(t * 8));
        c.drawBitmap(audience, 0, audTop - bob, bmp);
        if (applause > 0.45f) {
            float k = clamp01((applause - 0.45f) / 0.4f);
            for (int i = 0; i < 12; i++) {
                float x = hash(i * 37 + 11) * w;
                float y = audTop + 60f * u;
                float wave = (float) Math.sin(t * 9 + i * 1.3) * 16f * u;
                line(c, x, y, x + wave, y - (40f + 50f * k) * u, 11f * u, 0xFF2E2446);
            }
        }
        if (cameo1) {
            // Chaz, front row, neck brace, booing.
            float x = w * 0.62f;
            float y = audTop + 70f * u;
            circle(c, x, y - 34f * u, 30f * u, 0xFF3A6AE8);
            rect(c, x - 26f * u, y - 10f * u, x + 26f * u, y + 12f * u, 0xFFF4F4F4);
            oval(c, x - 50f * u, y + 8f * u, x + 50f * u, y + 70f * u, 0xFF2A3A8A);
            if ((t % 4.0) < 1.6) {
                rrect(c, x + 20f * u, y - 120f * u, x + 110f * u, y - 82f * u, 10f * u, 0xFFFFFFFF);
                g.bold(c, "BOOO", x + 65f * u, y - 94f * u, 15f, 0xFF3A6AE8, Paint.Align.CENTER);
            }
        }
    }

    private void drawVote(Canvas c, double t) {
        float cx = w * 0.60f;
        float bw = Math.min(640f * u, w * 0.34f);
        float l = cx - bw / 2f;
        float top = h * 0.47f;
        float bot = top + 86f * u;
        rrect(c, l - 18f * u, top, l + bw + 18f * u, bot, 12f * u, 0xF6140F1E);
        g.bold(c, "LIVE", l, top + 30f * u, 18f, 0xFF6AF08A, Paint.Align.LEFT);
        g.bold(c, "LEAVE", l + bw, top + 30f * u, 18f, 0xFFFF5A36, Paint.Align.RIGHT);
        chars.clear().addInt(votesLive).add("  -  ").addInt(votesLeave);
        g.text(c, chars, cx, top + 32f * u, 24f, 0xFFFFFFFF, Paint.Align.CENTER, true);
        float by = top + 46f * u;
        rrect(c, l, by, cx, by + 18f * u, 8f * u, 0xFF1E5A2A);
        rrect(c, cx, by, l + bw, by + 18f * u, 8f * u, 0xFF6A1E14);
        float nx = l + bw * (1f - needle);
        line(c, nx, by - 10f * u, nx, by + 28f * u, 7f * u, 0xFFFFFFFF);
        circle(c, nx, by - 12f * u, 9f * u, voteOn && needle >= 0.5f ? 0xFF6AF08A : 0xFFFF5A36);
        if (voteOn) {
            chars.clear().add("next count in ").addInt((int) Math.ceil(Math.max(0, voteNext - sec))).add("s");
            g.text(c, chars, cx, bot - 6f * u, 13f, 0xFFB8B0C8, Paint.Align.CENTER, false);
        } else {
            g.bold(c, voteWon ? "LIVE WINS" : "OVERRULED", cx, bot - 6f * u, 14f, voteWon ? 0xFF6AF08A : 0xFFFF8A3A,
                    Paint.Align.CENTER);
        }
        double fa = t - voteFlashAt;
        if (fa < 1.2) {
            float sc = DungeonGame.pop(fa);
            c.save();
            c.scale(sc, sc, cx, top - 30f * u);
            g.bold(c, voteFlashLive ? "+1 LIVE" : "+1 LEAVE", cx, top - 20f * u, 26f,
                    voteFlashLive ? 0xFF6AF08A : 0xFFFF5A36, Paint.Align.CENTER);
            c.restore();
        }
    }

    private void drawRoundPill(Canvas c, double left) {
        chars.clear();
        int col = 0xFFFFD34A;
        if (left <= 25) {
            chars.add("THE EXIT IS OPEN  ·  ROW THROUGH IT");
            col = 0xFF6AFF7A;
        } else if (wheelBusy()) {
            chars.add("ROUND 2  ·  THE WHEEL  ·  ").addInt(Math.round(wheelOmega / 6f)).add(" RPM");
            col = 0xFFFFC23A;
        } else if (stunt != 0 || g.decisionActive) {
            chars.add("THE FINAL STUNT");
            col = 0xFFFF9A2A;
        } else if (voteOn) {
            chars.add("FINAL ROUND  ·  THE VOTE  ·  LIVE ").addInt(votesLive).add(" - ").addInt(votesLeave)
                    .add(" LEAVE");
            col = 0xFF6AF08A;
        } else if (sec >= VOTE_END) {
            chars.add("ENCORE  ·  ").addInt(smashed).add(" PROPS SMASHED");
            col = 0xFFFF5FC8;
        } else if (sec >= WHEEL_AT) {
            chars.add("BETWEEN ROUNDS  ·  ").addInt(smashed).add(" PROPS SMASHED");
        } else {
            chars.add("ROUND 1  ·  SMASH THE PROPS  ·  ").addInt(smashed).add(" SMASHED");
        }
        float pw = Math.min(w * 0.62f, 820f * u);
        float l = (w - pw) / 2f;
        float b = h - 10f * u;
        rrect(c, l, b - 46f * u, l + pw, b, 12f * u, 0xF015101A);
        g.text(c, chars, w / 2f, b - 15f * u, 17f, col, Paint.Align.CENTER, true);
    }
}

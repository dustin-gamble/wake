package com.codex.waterrowerdiagnostic;

import android.graphics.Canvas;
import android.graphics.Paint;

/**
 * Floor 1, THE TUTORIAL: an office corridor gone wrong - flickering fluorescents, cubicles, a water
 * cooler with an eye. Cubicle goblins in shirts and ties come at ROWBERT from the right, stand in
 * front of him waving staplers, and every drive swings the oar through them. Rest, and they latch on
 * and chew fans off your shin.
 *
 * <p>Side-scrolling at the boat's coasted speed: when the rower eases off, the hero slows down and
 * the goblins catch up. A Mop Wraith mini-boss at 1:35; the decision at 45% is the breakroom (a
 * loot box and exploding microwaves) or the long beige hallway.
 */
final class DungeonTutorial extends DungeonFloor {

    private static final float PPM = 85f;
    private static final String[] WORDS = {"BONK!", "THWACK!", "FIRED!", "DOWNSIZED!", "BONK!", "YOINK!",
            "RESTRUCTURED!"};
    private static final String[] HALL_POSTERS = {"YOU ARE DOING GREAT*", "*PROBABLY", "SAFETY FIRST (THIRD)",
            "SCENIC ROUTE"};
    private static final int[] GOBLIN_SKIN = {0xFF7CB342, 0xFF5FA37A, 0xFF9CB83A};

    private final DungeonMobs mobs = new DungeonMobs();
    private float groundY;
    private float heroX;
    private double scroll;
    private float stride;
    private float hop;
    private double nextSpawnAt;
    private boolean wraithOut;
    private boolean wraithDone;
    private int kills;
    private float latchAccum;
    private double lastHurtLine = -100;
    private double lastHitLine = -100;
    private int wordIdx;
    private float bagMouth;
    private int branch;
    private double branchScroll;
    private double branchAt;
    private boolean boxTaken;
    private boolean microBlown;
    private boolean saidTiles;
    private double sec;
    private float lunge;

    // Falling ceiling tiles in the last minute.
    private static final int DEB = 10;
    private final float[] dX = new float[DEB];
    private final float[] dY = new float[DEB];
    private final float[] dVx = new float[DEB];
    private final float[] dVy = new float[DEB];
    private final float[] dRot = new float[DEB];
    private final float[] dVr = new float[DEB];
    private final boolean[] dLive = new boolean[DEB];

    DungeonTutorial(DungeonGame g) {
        super(g, 0);
    }

    @Override
    void onSize() {
        groundY = h * 0.865f;
        heroX = w * 0.30f;
    }

    @Override
    float heroX() {
        return heroX;
    }

    @Override
    void enter(double at) {
        sec = at;
        scroll = 0;
        mobs.clear();
        nextSpawnAt = g.now + 6;
        wraithDone = at > 110;
        wraithOut = false;
        kills = 0;
        branch = 0;
        boxTaken = false;
        microBlown = false;
        saidTiles = false;
        for (int i = 0; i < DEB; i++) {
            dLive[i] = false;
        }
    }

    // ---------------------------------------------------------------- backdrop (painted once)

    @Override
    void paintBackdrop(Canvas bc, int bw, int bh) {
        float ceil = 186f * u;
        float floorTop = groundY - 26f * u;
        // Drop ceiling
        rect(bc, 0, 0, bw, ceil, 0xFF77745E);
        for (float x = 0; x < bw; x += 120f * u) {
            line(bc, x, 0, x, ceil - 8f * u, 2f * u, 0xFF5E5B48);
        }
        for (float y = 30f * u; y < ceil; y += 62f * u) {
            line(bc, 0, y, bw, y, 2f * u, 0xFF5E5B48);
        }
        rect(bc, 0, ceil - 10f * u, bw, ceil, 0xFF4E4C3C);
        // Wall: sickly fluorescent green-beige, darker toward the floor.
        gradient(bc, 0, ceil, bw, floorTop, 0xFFC4CC9E, 0xFF97A07A);
        // Stains and scuffs
        for (int i = 0; i < 14; i++) {
            float sx = hash(i * 17 + 1) * bw;
            float sy = ceil + 60f * u + hash(i * 23 + 2) * (floorTop - ceil - 120f * u);
            float r = (20f + hash(i * 5 + 3) * 50f) * u;
            oval(bc, sx - r, sy - r * 0.6f, sx + r, sy + r * 0.6f, 0x1A3A3020);
        }
        // Wainscot and chair rail
        float rail = floorTop - 150f * u;
        rect(bc, 0, rail, bw, floorTop, 0xFF808869);
        rect(bc, 0, rail - 6f * u, bw, rail + 4f * u, 0xFF6B7256);
        // Light pools under each fixture (baked: fixtures scroll with the wall).
        for (int k = 0; k < 5; k++) {
            float fx = (k + 0.5f) / 5f * bw;
            p.setColor(0x22FFFFE0);
            path.rewind();
            path.moveTo(fx - 70f * u, ceil + 14f * u);
            path.lineTo(fx + 70f * u, ceil + 14f * u);
            path.lineTo(fx + 210f * u, floorTop);
            path.lineTo(fx - 210f * u, floorTop);
            path.close();
            bc.drawPath(path, p);
        }
        // Features along the tile.
        door(bc, bw * 0.06f, floorTop, "TUTORIAL ROOM B", false);
        poster(bc, bw * 0.235f, ceil + 120f * u, "TEAMWORK", "the team was eaten", 0xFFE8E2C8);
        cooler(bc, bw * 0.345f, floorTop);
        cubicles(bc, bw * 0.42f, bw * 0.60f, floorTop);
        exitSigns(bc, bw * 0.655f, ceil + 70f * u);
        door(bc, bw * 0.72f, floorTop, "STAIRS?", true);
        poster(bc, bw * 0.875f, ceil + 110f * u, "HANG IN THERE", "(you won't)", 0xFFD8E6F0);
        plant(bc, bw * 0.955f, floorTop);
        // Fixtures on the ceiling line.
        for (int k = 0; k < 5; k++) {
            float fx = (k + 0.5f) / 5f * bw;
            rrect(bc, fx - 78f * u, ceil - 2f * u, fx + 78f * u, ceil + 16f * u, 4f * u, 0xFF5A5A50);
            rrect(bc, fx - 70f * u, ceil + 2f * u, fx + 70f * u, ceil + 12f * u, 4f * u, 0xFFF6FFE8);
        }
        // Skirting and the carpet
        rect(bc, 0, floorTop - 12f * u, bw, floorTop, 0xFF4A4D3C);
        gradient(bc, 0, floorTop, bw, bh, 0xFF56607A, 0xFF3A4256);
        for (int i = 0; i < 40; i++) {
            float sx = hash(i * 41 + 9) * bw;
            float sy = floorTop + 10f * u + hash(i * 43 + 7) * (bh - floorTop - 20f * u);
            oval(bc, sx - 14f * u, sy - 4f * u, sx + 14f * u, sy + 4f * u, 0x14000000);
        }
    }

    private void door(Canvas bc, float x, float floorTop, String sign, boolean note) {
        float dw = 140f * u;
        float dh = 300f * u;
        rect(bc, x - 8f * u, floorTop - dh - 8f * u, x + dw + 8f * u, floorTop, 0xFF5C4A32);
        rect(bc, x, floorTop - dh, x + dw, floorTop, 0xFF8A6A44);
        rect(bc, x + 30f * u, floorTop - dh + 36f * u, x + dw - 30f * u, floorTop - dh + 130f * u, 0xFF2A3A40);
        line(bc, x + 30f * u, floorTop - dh + 36f * u, x + dw - 30f * u, floorTop - dh + 130f * u, 3f * u,
                0x30FFFFFF);
        circle(bc, x + dw - 22f * u, floorTop - dh * 0.48f, 8f * u, 0xFFD8C27A);
        rrect(bc, x - 4f * u, floorTop - dh - 56f * u, x + dw + 4f * u, floorTop - dh - 18f * u, 4f * u, 0xFF23302A);
        Paint tp = new Paint(Paint.ANTI_ALIAS_FLAG);
        tp.setColor(0xFFE8F0D0);
        tp.setTextSize(15f * u);
        tp.setFakeBoldText(true);
        tp.setTextAlign(Paint.Align.CENTER);
        bc.drawText(sign, x + dw / 2f, floorTop - dh - 31f * u, tp);
        if (note) {
            rect(bc, x + 48f * u, floorTop - dh * 0.55f, x + 96f * u, floorTop - dh * 0.55f + 44f * u, 0xFFF4E06A);
            tp.setColor(0xFF3A3020);
            tp.setTextSize(14f * u);
            bc.drawText("NOPE", x + 72f * u, floorTop - dh * 0.55f + 28f * u, tp);
        }
    }

    private void poster(Canvas bc, float x, float y, String title, String sub, int paper) {
        float pw = 200f * u;
        float ph = 150f * u;
        rect(bc, x - 6f * u, y - 6f * u, x + pw + 6f * u, y + ph + 6f * u, 0xFF3E3A30);
        rect(bc, x, y, x + pw, y + ph, paper);
        // A sunset and a stick figure, the universal poster.
        rect(bc, x + 14f * u, y + 14f * u, x + pw - 14f * u, y + 84f * u, 0xFFE89B5A);
        circle(bc, x + pw / 2f, y + 84f * u, 26f * u, 0xFFF6D06A);
        rect(bc, x + 14f * u, y + 72f * u, x + pw - 14f * u, y + 84f * u, 0xFF6A4A3A);
        line(bc, x + 60f * u, y + 46f * u, x + 60f * u, y + 70f * u, 4f * u, 0xFF2A2020);
        circle(bc, x + 60f * u, y + 40f * u, 6f * u, 0xFF2A2020);
        Paint tp = new Paint(Paint.ANTI_ALIAS_FLAG);
        tp.setColor(0xFF2A2420);
        tp.setTextSize(17f * u);
        tp.setFakeBoldText(true);
        tp.setTextAlign(Paint.Align.CENTER);
        bc.drawText(title, x + pw / 2f, y + 112f * u, tp);
        tp.setFakeBoldText(false);
        tp.setTextSize(13f * u);
        bc.drawText(sub, x + pw / 2f, y + 134f * u, tp);
    }

    private void cooler(Canvas bc, float x, float floorTop) {
        rrect(bc, x - 34f * u, floorTop - 190f * u, x + 34f * u, floorTop, 8f * u, 0xFFE6E8EC);
        rect(bc, x - 34f * u, floorTop - 120f * u, x + 34f * u, floorTop - 112f * u, 0xFFB8BCC4);
        oval(bc, x - 30f * u, floorTop - 300f * u, x + 30f * u, floorTop - 186f * u, 0xC07FC4F0);
        rect(bc, x - 12f * u, floorTop - 310f * u, x + 12f * u, floorTop - 292f * u, 0xFF4A90C8);
        // It is watching.
        circle(bc, x, floorTop - 248f * u, 14f * u, 0xFFFFFFFF);
        circle(bc, x - 4f * u, floorTop - 248f * u, 7f * u, 0xFFB02020);
        circle(bc, x - 5f * u, floorTop - 249f * u, 3f * u, 0xFF101010);
        rect(bc, x - 22f * u, floorTop - 150f * u, x - 10f * u, floorTop - 136f * u, 0xFFE04040);
        rect(bc, x + 10f * u, floorTop - 150f * u, x + 22f * u, floorTop - 136f * u, 0xFF4060E0);
    }

    private void cubicles(Canvas bc, float x0, float x1, float floorTop) {
        float top = floorTop - 175f * u;
        // Monitors glowing over the partition.
        for (float x = x0 + 60f * u; x < x1 - 60f * u; x += 150f * u) {
            rect(bc, x - 34f * u, top - 52f * u, x + 34f * u, top - 6f * u, 0xFF22262E);
            rect(bc, x - 28f * u, top - 47f * u, x + 28f * u, top - 12f * u, 0xFF6FA8C8);
            line(bc, x - 18f * u, top - 36f * u, x + 10f * u, top - 36f * u, 3f * u, 0xFFDDEEFF);
            line(bc, x - 18f * u, top - 26f * u, x + 18f * u, top - 26f * u, 3f * u, 0xFFDDEEFF);
        }
        rect(bc, x0, top, x1, floorTop, 0xFF6F7A8C);
        for (float x = x0; x <= x1; x += 150f * u) {
            rect(bc, x - 4f * u, top - 6f * u, x + 4f * u, floorTop, 0xFF4E5666);
        }
        rect(bc, x0, top - 6f * u, x1, top + 4f * u, 0xFF4E5666);
        // A mug and a sad cactus on the partition top.
        rrect(bc, x0 + 210f * u, top - 26f * u, x0 + 232f * u, top - 4f * u, 4f * u, 0xFFE8E0D0);
        rrect(bc, x1 - 110f * u, top - 40f * u, x1 - 92f * u, top - 6f * u, 8f * u, 0xFF6A9A4A);
    }

    private void exitSigns(Canvas bc, float x, float y) {
        Paint tp = new Paint(Paint.ANTI_ALIAS_FLAG);
        tp.setFakeBoldText(true);
        tp.setTextSize(20f * u);
        tp.setTextAlign(Paint.Align.CENTER);
        for (int i = 0; i < 2; i++) {
            float sx = x + i * 150f * u;
            Fx.glow(bc, sx + 55f * u, y + 22f * u, 90f * u, 0x5544FF66);
            rrect(bc, sx, y, sx + 110f * u, y + 44f * u, 6f * u, 0xFF1C3A22);
            tp.setColor(0xFF6AFF7A);
            bc.drawText(i == 0 ? "EXIT →" : "← EXIT", sx + 55f * u, y + 30f * u, tp);
        }
    }

    private void plant(Canvas bc, float x, float floorTop) {
        rrect(bc, x - 30f * u, floorTop - 70f * u, x + 30f * u, floorTop, 6f * u, 0xFFB0603A);
        for (int i = 0; i < 6; i++) {
            float a = -1.9f + i * 0.35f;
            float len = (60f + hash(i * 3) * 50f) * u;
            float ex = x + (float) Math.cos(a) * len;
            float ey = floorTop - 70f * u + (float) Math.sin(a) * len * 0.8f;
            line(bc, x, floorTop - 70f * u, ex, ey + len * 0.5f, 5f * u, 0xFF8A7A3A);
        }
    }

    // ---------------------------------------------------------------- world

    @Override
    void step(float dt, double now) {
        sec = now;
        if (w == 0) {
            return;
        }
        float speed = g.speed;
        float pxs = speed * PPM * u;
        scroll += pxs * dt;
        stride += speed * dt * 1.6f;
        hop += speed * dt * 2.4f;
        lunge += ((g.phase > 0.2f ? 1f : 0f) * g.phase - lunge) * Math.min(1f, dt * 10f);
        bagMouth = Math.max(0f, bagMouth - dt * 1.5f);

        double left = DungeonGame.DURATION[index] - sec;
        boolean onFloor = g.floor == this && g.isPlaying();
        // Goblins
        if (onFloor && sec >= 8 && g.now >= nextSpawnAt && mobs.count() < 4 && !wraithOut && left > 14) {
            float roll = (float) Math.random();
            mobs.spawn(0, w + 80f * u, 0.55f);
            double interval = 3.3 + roll * 1.6;
            if (branch == 1 && sec - branchAt < 26) {
                interval *= 0.55;
            } else if (branch == 2 && sec - branchAt < 26) {
                interval *= 1.7;
            }
            nextSpawnAt = g.now + interval / g.ngScale();
        }
        if (onFloor && !wraithOut && !wraithDone && sec >= 95) {
            mobs.spawn(1, w + 120f * u, 2.6f * g.ngScale());
            wraithOut = true;
            g.say(DungeonLines.EV_A, 3);
            g.alert("MOP WRAITH!", "three solid hits - keep swinging", 4.5, 0xFFB8C4D8);
        }
        float holdMax = 3.2f / g.ngScale();
        mobs.step(dt, heroX + 18f * u * lunge, pxs, 95f * u, 150f * u, 108f * u, holdMax, 2000f * u, w, h);

        int latched = mobs.latched();
        if (latched > 0) {
            latchAccum += dt * 4f * latched;
            if (latchAccum >= 12f) {
                latchAccum -= 12f;
                g.addFans(-12, heroX + 30f * u, groundY - 250f * u);
            }
            if (g.now - lastHurtLine > 18) {
                lastHurtLine = g.now;
                g.say(DungeonLines.HURT, 2);
                g.achieve(DungeonLines.ACH_LATCHED, DungeonGame.NO_NUM);
            }
        }

        // Set pieces after the decision.
        if (branch == 1) {
            float setX = (float) (branchScroll - scroll);
            float microX = setX + 380f * u;
            if (!microBlown && microX < w * 0.62f) {
                microBlown = true;
                g.shake.kick(12f * u);
                g.parts.burst(microX, groundY - 250f * u, 26, 620f * u, 1.3f, 7f * u, 0xFFC98A4A, true);
                g.parts.burst(microX, groundY - 250f * u, 14, 480f * u, 1.0f, 6f * u, 0xFFF0D060, true);
                g.fly("BURRITO SHRAPNEL!", DungeonGame.NO_NUM, microX, groundY - 330f * u, 0xFFFFB13A, 22f);
            }
            float boxX = setX + 640f * u;
            if (!boxTaken && boxX < heroX + 60f * u) {
                boxTaken = true;
                bagMouth = 1f;
                g.loot(1);
                g.addFans(300, heroX, groundY - 280f * u);
            }
        }

        // The last minute: ceiling tiles come down.
        if (left < 60 && left > 0 && Math.random() < dt * 1.6) {
            spawnTile();
        }
        if (!saidTiles && left < 52 && onFloor) {
            saidTiles = true;
            g.say(DungeonLines.EV_E, 2);
        }
        for (int i = 0; i < DEB; i++) {
            if (!dLive[i]) {
                continue;
            }
            dX[i] += (dVx[i] - pxs) * dt;
            dY[i] += dVy[i] * dt;
            dVy[i] += 1600f * u * dt;
            dRot[i] += dVr[i] * dt;
            if (dY[i] > groundY - 6f * u) {
                dY[i] = groundY - 6f * u;
                dVy[i] = 0;
                dVr[i] = 0;
                dVx[i] = 0;
                if (dX[i] < -100f * u) {
                    dLive[i] = false;
                }
            }
        }
    }

    private void spawnTile() {
        for (int i = 0; i < DEB; i++) {
            if (!dLive[i]) {
                dLive[i] = true;
                dX[i] = w * (0.25f + (float) Math.random() * 0.75f);
                dY[i] = 190f * u;
                dVx[i] = ((float) Math.random() - 0.5f) * 80f * u;
                dVy[i] = 0;
                dRot[i] = (float) Math.random() * 40f;
                dVr[i] = ((float) Math.random() - 0.5f) * 400f;
                return;
            }
        }
    }

    @Override
    void onSwing(float power) {
        if (w == 0) {
            return;
        }
        int wraith = -1;
        for (int i = 0; i < DungeonMobs.MAX; i++) {
            if (mobs.type[i] == 1 && mobs.state[i] != DungeonMobs.NONE && mobs.state[i] != DungeonMobs.FLY) {
                wraith = i;
            }
        }
        int hits = mobs.hit(heroX + 18f * u * lunge, 40f * u, 330f * u, power, power);
        if (hits == 0) {
            return;
        }
        boolean crit = power >= 1.15f;
        float hy = groundY - 130f * u;
        // Visual only: where the blade landed, and how hard what it hit leaves.
        g.swing.fling(mobs, u);
        g.swing.impact(mobs.lastHitX - 10f * u, groundY - 96f * u);
        if (mobs.lastHitWounded) {
            g.fly("HIT!", DungeonGame.NO_NUM, mobs.lastHitX, hy - 120f * u, 0xFFFFFFFF, 26f);
            g.parts.burst(mobs.lastHitX, hy - 40f * u, 10, 380f * u, 0.6f, 5f * u, 0xFFDDE6F0, true);
            g.shake.kick(6f * u);
            g.countHit();
        }
        int k = mobs.lastKills;
        if (k > 0) {
            kills += k;
            for (int n = 0; n < k; n++) {
                g.countHit();
            }
            int each = Math.round(60f * power * (crit ? 2f : 1f));
            g.addFans(each * k, mobs.lastKillX, hy - 150f * u);
            g.fly(crit ? "CRIT!" : WORDS[wordIdx++ % WORDS.length], DungeonGame.NO_NUM, mobs.lastKillX,
                    hy - 90f * u, crit ? 0xFFFF6A5A : 0xFFFFFFFF, crit ? 34f : 28f);
            g.parts.burst(mobs.lastKillX, hy - 40f * u, 16, 520f * u, 0.9f, 6f * u, 0xFFF4F1EA, true);
            g.parts.burst(mobs.lastKillX, hy - 40f * u, 8, 420f * u, 0.8f, 5f * u, 0xFF7CB342, true);
            g.shake.kick((crit ? 11f : 6f) * u);
            if (crit) {
                g.hitStop(0.07f);
            }
            bagMouth = Math.max(bagMouth, 0.7f);
            if (kills == k) {
                g.say(DungeonLines.EV_D, 3);
                g.achieve(DungeonLines.ACH_FIRST_HIT, DungeonGame.NO_NUM);
            } else if (k >= 2) {
                g.say(DungeonLines.EV_C, 3);
            } else if (kills % 7 == 0 && g.now - lastHitLine > 25) {
                lastHitLine = g.now;
                g.say(DungeonLines.HIT, 1);
            }
        }
        if (wraith >= 0 && mobs.state[wraith] == DungeonMobs.FLY) {
            wraithOut = false;
            wraithDone = true;
            g.say(DungeonLines.EV_B, 4);
            g.achieve(DungeonLines.ACH_WRAITH, DungeonGame.NO_NUM);
            g.addFans(900, mobs.x[wraith], hy - 200f * u);
            g.loot(0);
            g.clearAlert();
            g.hitStop(0.12f);
            g.shake.kick(16f * u);
        }
    }

    @Override
    void onCatch() {
        if (w > 0 && g.speed > 1f) {
            g.parts.spawn(heroX - 10f * u, groundY - 4f * u, -120f * u, -60f * u, 0.5f, 7f * u, 0x804A5068, false);
        }
        // Nobody in reach: the office throws something at him to bat away, so every stroke lands.
        if (w > 0 && g.isPlaying() && !DungeonSwing.threat(mobs, heroX + 18f * u * lunge, 40f * u, 330f * u)) {
            float bx = heroX + g.swing.contactDX(u);
            float by = groundY + g.swing.contactDY(u);
            int kind = OFFICE_JUNK[(int) (Math.random() * OFFICE_JUNK.length)];
            g.swing.pitch(kind, Math.min(w + 40f * u, bx + 820f * u), groundY - 330f * u, bx, by, 90f * u);
        }
    }

    private static final int[] OFFICE_JUNK = {DungeonSwing.J_PAPER, DungeonSwing.J_MUG, DungeonSwing.J_STAPLER,
            DungeonSwing.J_PAPER};

    // ---------------------------------------------------------------- decision

    @Override
    double decisionAt() {
        return 0.45;
    }

    @Override
    String decisionTitle() {
        return "THE CORRIDOR SPLITS!";
    }

    @Override
    String boldLabel() {
        return "THE BREAKROOM";
    }

    @Override
    String boldHint() {
        return "loot box  ·  exploding microwaves  ·  more goblins";
    }

    @Override
    String safeLabel() {
        return "THE LONG HALLWAY";
    }

    @Override
    String safeHint() {
        return "scenic  ·  beige  ·  quiet";
    }

    @Override
    void onDecision(boolean bold) {
        branch = bold ? 1 : 2;
        branchAt = sec;
        branchScroll = scroll + w;
    }

    // ---------------------------------------------------------------- draw

    @Override
    void draw(Canvas c) {
        if (back == null) {
            return;
        }
        tile(c, back, (float) scroll, 0);
        drawFlicker(c);
        if (branch == 1) {
            drawBreakroom(c, (float) (branchScroll - scroll));
        } else if (branch == 2) {
            drawHallway(c, (float) (branchScroll - scroll));
        }
        double left = DungeonGame.DURATION[index] - sec;
        if (left < 22) {
            drawStairs(c, heroX + 150f * u + (float) left * 52f * u);
        }
        // Carpet seams streaming past at the hero's speed.
        float floorTop = groundY - 26f * u;
        float gap = 170f * u;
        float off = (float) (scroll % gap);
        for (float x = -off; x < w; x += gap) {
            line(c, x, floorTop + 6f * u, x - 90f * u, h, 2f * u, 0x22000000);
        }

        // DUFFEL hops along behind.
        float hopY = Math.abs((float) Math.sin(hop)) * 34f * u * Math.min(1f, g.speed / 2f);
        float land = Math.max(0f, 1f - Math.abs((float) Math.sin(hop)) * 6f);
        g.hero.duffel(c, heroX - 165f * u, groundY - hopY, 1.05f * u, bagMouth, land * 0.6f, true, false, g.now);

        for (int i = 0; i < DungeonMobs.MAX; i++) {
            if (mobs.state[i] != DungeonMobs.NONE && mobs.state[i] != DungeonMobs.LATCH) {
                drawMob(c, i);
            }
        }
        float run = Math.min(1f, g.speed / 3f);
        boolean yelling = mobs.latched() > 0 || g.phase > 0.55f;
        g.swing.pose(g.hero, g.heroCeiling(heroX));
        g.hero.runner(c, heroX + 18f * u * lunge, groundY, u, stride, run, g.phase, DungeonHero.ARMS_WEAPON,
                0.10f + 0.10f * run + 0.16f * lunge, 0f, yelling ? 0.8f : 0f, g.runs > 0, g.now);
        for (int i = 0; i < DungeonMobs.MAX; i++) {
            if (mobs.state[i] == DungeonMobs.LATCH) {
                drawMob(c, i);
            }
        }
        for (int i = 0; i < DEB; i++) {
            if (dLive[i]) {
                c.save();
                c.translate(dX[i], dY[i]);
                c.rotate(dRot[i]);
                rect(c, -40f * u, -10f * u, 40f * u, 10f * u, 0xFF8C8A70);
                line(c, -40f * u, 0, 40f * u, 0, 2f * u, 0xFF5E5B48);
                c.restore();
            }
        }
        drawForeground(c);
    }

    private void drawFlicker(Canvas c) {
        // The third fixture of each tile flickers. Off = a grey tube.
        double t = g.now;
        boolean off = Math.sin(t * 23.0) > 0.55 && Math.sin(t * 3.1) > 0.2;
        if (!off) {
            return;
        }
        float ceil = 186f * u;
        float fx = 2.5f / 5f * w - (float) (((scroll % w) + w) % w);
        for (int k = 0; k < 2; k++) {
            float x = fx + k * w;
            if (x > -100f * u && x < w + 100f * u) {
                rrect(c, x - 70f * u, ceil + 2f * u, x + 70f * u, ceil + 12f * u, 4f * u, 0xFF8A8C80);
            }
        }
    }

    private void drawMob(Canvas c, int i) {
        int st = mobs.state[i];
        float x = mobs.x[i];
        float y = groundY + mobs.y[i];
        float s = u * (0.95f + mobs.seed[i] * 0.15f) * (mobs.type[i] == 1 ? 1.55f : 1f);
        if (st == DungeonMobs.FLY) {
            g.swing.streaks(c, x, y - 70f * s, mobs.vx[i], mobs.vy[i], mobs.t[i]);
        }
        c.save();
        if (st == DungeonMobs.FLY) {
            c.translate(x, y - 70f * s);
            c.rotate(mobs.rot[i]);
            c.translate(0, 70f * s);
        } else if (st == DungeonMobs.LATCH) {
            float chew = (float) Math.sin(mobs.t[i] * 16) * 4f * u;
            c.translate(x + chew, groundY - 34f * u);
            c.rotate(-24f);
            s *= 0.85f;
        } else {
            c.translate(x, y);
            if (mobs.hurt[i] > 0) {
                // Rocked back on its heels by a hit that did not finish it.
                c.rotate(30f * mobs.hurt[i] / 0.35f);
            }
        }
        c.scale(-1f, 1f); // they face left, toward the hero
        if (mobs.type[i] == 1) {
            drawWraith(c, i, s);
        } else {
            drawGoblin(c, i, s, st);
        }
        c.restore();
    }

    private void drawGoblin(Canvas c, int i, float s, int st) {
        float t = mobs.t[i];
        int skin = GOBLIN_SKIN[(int) (mobs.seed[i] * 2.99f)];
        if (mobs.hurt[i] > 0) {
            skin = 0xFFFFFFFF;
        }
        float walk = st == DungeonMobs.WALK ? (float) Math.sin(t * 15) : 0f;
        float bounce = st == DungeonMobs.HOLD ? Math.abs((float) Math.sin(t * 8)) * 12f * s : 0f;
        c.translate(0, -bounce);
        // Legs
        line(c, -8f * s, -38f * s, -10f * s + walk * 12f * s, 0, 9f * s, 0xFF3A3A48);
        line(c, 8f * s, -38f * s, 10f * s - walk * 12f * s, 0, 9f * s, 0xFF3A3A48);
        oval(c, -20f * s + walk * 12f * s, -6f * s, 2f * s + walk * 12f * s, 3f * s, 0xFF201C18);
        oval(c, -2f * s - walk * 12f * s, -6f * s, 20f * s - walk * 12f * s, 3f * s, 0xFF201C18);
        // Shirt and tie
        rrect(c, -24f * s, -94f * s, 24f * s, -34f * s, 12f * s, 0xFFF2F0E8);
        line(c, 2f * s, -88f * s, 4f * s, -52f * s, 7f * s, 0xFFD03A3A);
        // Arm with stapler, raised when taunting
        float raise = st == DungeonMobs.HOLD ? 0.6f + 0.4f * (float) Math.sin(t * 9) : 0.1f;
        float ax = 22f * s + raise * 6f * s;
        float ay = -70f * s - raise * 48f * s;
        line(c, 14f * s, -82f * s, ax, ay, 8f * s, skin);
        rrect(c, ax - 6f * s, ay - 14f * s, ax + 22f * s, ay, 3f * s, 0xFF3E4450);
        line(c, -16f * s, -82f * s, -24f * s, -58f * s, 8f * s, skin);
        // Head with big ears
        float hy = -120f * s;
        line(c, -18f * s, hy - 2f * s, -44f * s, hy - 22f * s, 12f * s, skin);
        line(c, 18f * s, hy - 2f * s, 40f * s, hy - 24f * s, 12f * s, skin);
        circle(c, 2f * s, hy, 26f * s, skin);
        circle(c, 10f * s, hy - 4f * s, 7f * s, 0xFFFFF4C0);
        circle(c, 12f * s, hy - 3f * s, 3.5f * s, 0xFF101010);
        line(c, 2f * s, hy - 14f * s, 18f * s, hy - 9f * s, 3.5f * s, 0xFF203010);
        // Mouth: a grin with a fang
        line(c, 6f * s, hy + 12f * s, 24f * s, hy + 9f * s, 3f * s, 0xFF203010);
        rect(c, 18f * s, hy + 9f * s, 21f * s, hy + 15f * s, 0xFFFFFFFF);
        if (st == DungeonMobs.FLY) {
            // Papers everywhere.
            rect(c, 30f * s, -60f * s, 46f * s, -40f * s, 0xFFFFFFFF);
            rect(c, -40f * s, -110f * s, -24f * s, -92f * s, 0xFFFFFFFF);
        }
    }

    private void drawWraith(Canvas c, int i, float s) {
        float t = mobs.t[i];
        float hover = (float) Math.sin(t * 3) * 8f * s;
        c.translate(0, -12f * s + hover);
        int robe = mobs.hurt[i] > 0 ? 0xFFFFFFFF : 0xFF8E98A8;
        // Robe tapering into wisps
        oval(c, -34f * s, -150f * s, 34f * s, -20f * s, robe);
        for (int k = 0; k < 4; k++) {
            float wx = -24f * s + k * 16f * s;
            float wl = (float) Math.sin(t * 6 + k) * 6f * s;
            line(c, wx, -40f * s, wx + wl, -4f * s, 10f * s, 0xFF7A8494);
        }
        // Hood and glowing eyes
        circle(c, 0, -160f * s, 30f * s, 0xFF6C7686);
        circle(c, 4f * s, -156f * s, 22f * s, 0xFF20242C);
        circle(c, -4f * s, -160f * s, 5f * s, 0xFFFFE04A);
        circle(c, 12f * s, -160f * s, 5f * s, 0xFFFFE04A);
        // Mop
        float sw = (float) Math.sin(t * 2.4) * 10f;
        c.save();
        c.rotate(sw, 30f * s, -100f * s);
        line(c, 30f * s, -170f * s, 30f * s, -10f * s, 6f * s, 0xFF9A7A4A);
        for (int k = 0; k < 5; k++) {
            line(c, 30f * s, -14f * s, 14f * s + k * 8f * s, 8f * s, 5f * s, 0xFFD8D4C4);
        }
        c.restore();
        // Bucket
        rrect(c, -58f * s, -36f * s, -26f * s, 0, 4f * s, 0xFFE0C04A);
        // Hit pips
        int hp = Math.max(0, (int) Math.ceil(mobs.hp[i] / mobs.maxHp[i] * 3f));
        for (int k = 0; k < 3; k++) {
            rect(c, -30f * s + k * 22f * s, -214f * s, -12f * s + k * 22f * s, -204f * s,
                    k < hp ? 0xFFFF6A5A : 0xFF3A3040);
        }
    }

    private void drawBreakroom(Canvas c, float x) {
        if (x > w || x + 900f * u < 0) {
            return;
        }
        float floorTop = groundY - 26f * u;
        rect(c, x, 210f * u, x + 860f * u, floorTop, 0xFFB89870);
        rect(c, x, 210f * u, x + 860f * u, 236f * u, 0xFF8A6A48);
        g.bold(c, "BREAKROOM", x + 430f * u, 228f * u, 14f, 0xFFFFF0D0, Paint.Align.CENTER);
        // Fridge
        rrect(c, x + 40f * u, floorTop - 330f * u, x + 180f * u, floorTop, 10f * u, 0xFFEDEFF2);
        line(c, x + 40f * u, floorTop - 210f * u, x + 180f * u, floorTop - 210f * u, 3f * u, 0xFFB8BCC4);
        rect(c, x + 160f * u, floorTop - 300f * u, x + 168f * u, floorTop - 230f * u, 0xFF9AA0A8);
        rect(c, x + 60f * u, floorTop - 300f * u, x + 110f * u, floorTop - 260f * u, 0xFFF4E06A);
        // Counter and microwave
        rect(c, x + 230f * u, floorTop - 120f * u, x + 560f * u, floorTop, 0xFF6A5040);
        rect(c, x + 220f * u, floorTop - 132f * u, x + 570f * u, floorTop - 116f * u, 0xFFD8D0C0);
        if (!microBlown) {
            rrect(c, x + 310f * u, floorTop - 230f * u, x + 450f * u, floorTop - 132f * u, 6f * u, 0xFFDADDE2);
            boolean flash = Math.sin(g.now * 20) > 0;
            rect(c, x + 322f * u, floorTop - 218f * u, x + 410f * u, floorTop - 146f * u,
                    flash ? 0xFFFFB13A : 0xFFE07020);
        } else {
            rrect(c, x + 300f * u, floorTop - 200f * u, x + 460f * u, floorTop - 132f * u, 6f * u, 0xFF4A4A4E);
            line(c, x + 320f * u, floorTop - 200f * u, x + 350f * u, floorTop - 250f * u, 5f * u, 0xFF4A4A4E);
        }
        // Table with the loot box
        rect(c, x + 600f * u, floorTop - 110f * u, x + 760f * u, floorTop - 96f * u, 0xFF8A6A48);
        line(c, x + 620f * u, floorTop - 96f * u, x + 620f * u, floorTop, 7f * u, 0xFF5A4430);
        line(c, x + 740f * u, floorTop - 96f * u, x + 740f * u, floorTop, 7f * u, 0xFF5A4430);
        if (!boxTaken) {
            Fx.glow(c, x + 680f * u, floorTop - 140f * u, 90f * u, 0x66C9D3E0);
            g.hero.lootBox(c, x + 680f * u, floorTop - 110f * u, 1f * u, DungeonLines.BOX_COLOUR[1], 0f, 0.3f, g.now);
        }
    }

    private void drawHallway(Canvas c, float x) {
        if (x > w || x + 1400f * u < 0) {
            return;
        }
        for (int k = 0; k < 4; k++) {
            float px = x + k * 360f * u;
            if (px > w || px + 260f * u < 0) {
                continue;
            }
            rect(c, px, 250f * u, px + 250f * u, 360f * u, 0xFF3E3A30);
            rect(c, px + 6f * u, 256f * u, px + 244f * u, 354f * u, k == 3 ? 0xFF2A5A3A : 0xFFF2EAD0);
            g.bold(c, HALL_POSTERS[k], px + 125f * u, 312f * u, 14f, k == 3 ? 0xFFE8FFE0 : 0xFF3A3020,
                    Paint.Align.CENTER);
        }
    }

    private void drawStairs(Canvas c, float x) {
        if (x > w + 40f * u) {
            return;
        }
        float floorTop = groundY - 26f * u;
        float dw = 260f * u;
        rect(c, x - 14f * u, floorTop - 360f * u, x + dw + 14f * u, floorTop + 4f * u, 0xFF2A6A3A);
        rect(c, x, floorTop - 346f * u, x + dw, floorTop + 4f * u, 0xFF0A0C0A);
        for (int k = 0; k < 5; k++) {
            float sy = floorTop - 40f * u - k * 52f * u;
            rect(c, x + k * 40f * u, sy, x + dw, sy + 12f * u, 0xFF3A443A);
        }
        Fx.glow(c, x + dw / 2f, floorTop - 400f * u, 120f * u, 0x6644FF66);
        rrect(c, x + 30f * u, floorTop - 426f * u, x + dw - 30f * u, floorTop - 376f * u, 6f * u, 0xFF1C3A22);
        g.bold(c, "STAIRS ↓", x + dw / 2f, floorTop - 392f * u, 18f, 0xFF6AFF7A, Paint.Align.CENTER);
    }

    private void drawForeground(Canvas c) {
        // An office chair rolls past in the foreground now and then: depth for one cheap shape.
        float period = w * 1.9f;
        float fx = w + 200f * u - (float) ((scroll * 1.35) % period);
        if (fx < -200f * u || fx > w + 200f * u) {
            return;
        }
        float by = h + 10f * u;
        int col = 0xFF14161C;
        rrect(c, fx - 70f * u, by - 170f * u, fx + 40f * u, by - 70f * u, 18f * u, col);
        rect(c, fx - 60f * u, by - 80f * u, fx + 90f * u, by - 60f * u, col);
        line(c, fx + 10f * u, by - 60f * u, fx + 10f * u, by - 20f * u, 10f * u, col);
        line(c, fx - 50f * u, by - 14f * u, fx + 70f * u, by - 14f * u, 10f * u, col);
    }

    @Override
    float viewerFactor() {
        return mobs.latched() > 0 ? 0.85f : 1f;
    }
}

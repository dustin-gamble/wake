package com.codex.waterrowerdiagnostic;

import android.graphics.Canvas;
import android.graphics.Paint;

/**
 * Floor 3, RATINGS WAR: a safe floor with a night market, so nothing can attack - except the ratings.
 * ROWBERT and the rival contestant CHAZ run side by side in two giant sponsored hamster wheels while
 * the galaxy decides whom to watch. The split bar on the holoboard moves with every stroke: your
 * power against Chaz's, measured against your own usual. Ratings points drop loot boxes from a
 * sponsor drone into DUFFEL's mouth; the crowd at the front cheers with your effort.
 *
 * <p>Static camera - the wheels turn instead of the world scrolling, which is also the cheapest
 * scene in the campaign. The decision is GLORP's sponsored sprint: drink the gel (glow green, viewers
 * up, a sponsor box) or keep your dignity.
 */
final class DungeonMarket extends DungeonFloor {

    private static final int[] CROWD = {0xFF5A3A7A, 0xFF3A6A5A, 0xFF7A4A3A, 0xFF4A4A8A, 0xFF6A3A5A, 0xFF3A5A7A};

    private float stageTop;
    private float wx;
    private float wy;
    private float wr;
    private float cx2;
    private float cy2;
    private float cr;
    private double sec;
    private float angle;
    private float chazAngle;
    private float stride;
    private float chazStride;
    /** Your share of the galaxy's attention, 0..1. */
    private float share = 0.5f;
    private float shareShown = 0.5f;
    private float chazEffort = 1f;
    private double chazTripAt = -100;
    private double chazFlexUntil = -100;
    private double nextFlexAt;
    private boolean tripped;
    private double points;
    private double nextBoxAt;
    private int boxes;
    private int branch;
    private double branchAt = -100;
    private boolean saidSide;
    private double lastLeadLine = -100;
    private boolean beatChaz;
    private float bagMouth;
    private float lunge;
    // Drone carrying a box: -1 idle, else seconds into its run.
    private float droneT = -1;
    private int droneTier;

    DungeonMarket(DungeonGame g) {
        super(g, 2);
    }

    @Override
    void onSize() {
        stageTop = h * 0.80f;
        wr = 230f * u;
        wx = w * 0.32f;
        wy = stageTop - wr - 24f * u;
        cr = 180f * u;
        cx2 = w * 0.735f;
        cy2 = stageTop - cr - 24f * u;
    }

    @Override
    float heroX() {
        return wx;
    }

    @Override
    void enter(double at) {
        sec = at;
        share = 0.5f;
        shareShown = 0.5f;
        points = 0;
        nextBoxAt = 55;
        boxes = 0;
        branch = 0;
        tripped = at > 130;
        nextFlexAt = 60;
        droneT = -1;
        saidSide = false;
        beatChaz = false;
    }

    // ---------------------------------------------------------------- backdrop

    @Override
    void paintBackdrop(Canvas bc, int bw, int bh) {
        float horizon = h * 0.50f;
        gradient(bc, 0, 0, bw, horizon, 0xFF120826, 0xFF3E1446);
        for (int i = 0; i < 70; i++) {
            float sx = hash(i * 7 + 1) * bw;
            float sy = 150f * u + hash(i * 11 + 2) * (horizon - 200f * u);
            circle(bc, sx, sy, (1f + hash(i) * 1.8f) * u, 0xAAFFFFFF);
        }
        // The "moon" is a ceiling lamp. The sky is painted.
        float mx = bw * 0.86f;
        float my = 250f * u;
        Fx.glow(bc, mx, my, 170f * u, 0x44FFE8C0);
        circle(bc, mx, my, 54f * u, 0xFFF4E8CC);
        circle(bc, mx, my, 10f * u, 0xFFBFB298);
        line(bc, mx, my - 54f * u, mx, 150f * u, 4f * u, 0xFF5A4A5A);
        Paint tp = new Paint(Paint.ANTI_ALIAS_FLAG);
        tp.setColor(0x88E8D8F0);
        tp.setTextSize(13f * u);
        tp.setTextAlign(Paint.Align.CENTER);
        bc.drawText("SKY (DECORATIVE)", mx, my + 84f * u, tp);
        // Rooftop silhouettes: tents and towers at irregular heights.
        float x = 0;
        int k = 0;
        while (x < bw) {
            float rw = (90f + hash(k * 5 + 3) * 140f) * u;
            float rh = (60f + hash(k * 3 + 9) * 120f) * u;
            int col = 0xFF221030;
            if (hash(k * 13) < 0.4f) {
                path.rewind();
                path.moveTo(x, horizon + 30f * u);
                path.lineTo(x + rw / 2f, horizon - rh);
                path.lineTo(x + rw, horizon + 30f * u);
                path.close();
                p.setColor(col);
                bc.drawPath(path, p);
            } else {
                rect(bc, x, horizon - rh * 0.7f, x + rw * 0.8f, horizon + 30f * u, col);
                circle(bc, x + rw * 0.4f, horizon - rh * 0.7f, rw * 0.3f, col);
            }
            // A lit window or two.
            if (hash(k * 17) < 0.6f) {
                rect(bc, x + rw * 0.3f, horizon - rh * 0.3f, x + rw * 0.3f + 10f * u, horizon - rh * 0.3f + 14f * u,
                        0xFFFFC060);
            }
            x += rw * (0.7f + hash(k * 19) * 0.4f);
            k++;
        }
        // Lantern strings
        for (int s = 0; s < 3; s++) {
            float y0 = (190f + s * 46f) * u;
            float sag = (60f + s * 20f) * u;
            float x0 = -50f * u + s * 120f * u;
            float x1 = bw + 50f * u - s * 80f * u;
            float prevX = x0;
            float prevY = y0;
            for (int i = 1; i <= 24; i++) {
                float f = i / 24f;
                float lx = x0 + (x1 - x0) * f;
                float ly = y0 + sag * 4f * f * (1 - f);
                line(bc, prevX, prevY, lx, ly, 2f * u, 0xFF2A1A2A);
                prevX = lx;
                prevY = ly;
                if (i % 2 == 0 && i < 24) {
                    int lc = (i / 2 + s) % 3 == 0 ? 0xFFFF6A8A : (i / 2 + s) % 3 == 1 ? 0xFFFFC34A : 0xFF6AE8FF;
                    Fx.glow(bc, lx, ly + 14f * u, 34f * u, (lc & 0x00FFFFFF) | 0x66000000);
                    rrect(bc, lx - 9f * u, ly + 4f * u, lx + 9f * u, ly + 26f * u, 6f * u, lc);
                }
            }
        }
        // Stalls
        String[] signs = {"MYSTERY SKEWERS", "SOULS 2 FOR 1", "GLORP", "REGRET ON A STICK", "USED CURSES",
                "TEETH (ASSORTED)", "MAPS (WRONG)"};
        float sw = bw / 7f;
        for (int i = 0; i < 7; i++) {
            float sx = i * sw + 10f * u;
            float top = horizon + 10f * u + hash(i * 23) * 30f * u;
            float bot = stageTop - 40f * u;
            int a1 = i % 2 == 0 ? 0xFFB8304A : 0xFF2A6A8A;
            int a2 = 0xFFF0E4D0;
            // Counter and vendor
            rect(bc, sx + 10f * u, top + 60f * u, sx + sw - 30f * u, bot, 0xFF2A1A24);
            circle(bc, sx + sw * 0.45f, top + 110f * u, 26f * u, 0xFF3A2A4A);
            line(bc, sx + sw * 0.45f - 14f * u, top + 90f * u, sx + sw * 0.45f - 26f * u, top + 62f * u, 4f * u,
                    0xFF3A2A4A);
            circle(bc, sx + sw * 0.45f - 26f * u, top + 60f * u, 6f * u, 0xFF8AFF6A);
            circle(bc, sx + sw * 0.45f + 8f * u, top + 106f * u, 5f * u, 0xFFFFE04A);
            rect(bc, sx, top + 140f * u, sx + sw - 20f * u, bot, 0xFF4A2A30);
            rect(bc, sx, top + 140f * u, sx + sw - 20f * u, top + 150f * u, 0xFF6A3A40);
            // Goods
            for (int j = 0; j < 4; j++) {
                circle(bc, sx + 30f * u + j * 34f * u, top + 136f * u, 12f * u,
                        (j + i) % 3 == 0 ? 0xFF8AFF6A : (j + i) % 3 == 1 ? 0xFFFF8A4A : 0xFFE8D0FF);
            }
            // Striped awning
            float stripe = (sw - 10f * u) / 6f;
            for (int j = 0; j < 6; j++) {
                rect(bc, sx - 6f * u + j * stripe, top + 20f * u, sx - 6f * u + (j + 1) * stripe, top + 58f * u,
                        j % 2 == 0 ? a1 : a2);
                circle(bc, sx - 6f * u + (j + 0.5f) * stripe, top + 58f * u, stripe / 2f, j % 2 == 0 ? a1 : a2);
            }
            // Sign
            rrect(bc, sx + 8f * u, top - 24f * u, sx + sw - 30f * u, top + 14f * u, 5f * u, 0xFF1A0E1E);
            tp.setColor(i == 2 ? 0xFF8AFF6A : 0xFFFFD8A0);
            tp.setFakeBoldText(true);
            tp.setTextSize(14f * u);
            bc.drawText(signs[i], sx + (sw - 22f * u) / 2f, top + 2f * u, tp);
        }
        // Back crowd: a row of silhouettes behind the stage.
        for (int i = 0; i < 40; i++) {
            float px = (i + hash(i) * 0.6f) / 40f * bw;
            float py = stageTop - 8f * u - hash(i * 3) * 16f * u;
            oval(bc, px - 22f * u, py - 30f * u, px + 22f * u, py + 30f * u, 0xFF1A0E24);
            circle(bc, px, py - 38f * u, 15f * u, 0xFF1A0E24);
        }
        // The stage and its sponsor banner.
        rect(bc, 0, stageTop, bw, stageTop + 14f * u, 0xFF8A6A3A);
        gradient(bc, 0, stageTop + 14f * u, bw, h * 0.90f, 0xFF4A1A4A, 0xFF2A0E2A);
        tp.setColor(0xFF8AFF6A);
        tp.setTextSize(24f * u);
        bc.drawText("GLORP ENERGY GEL  ·  RATINGS WAR  ·  DON'T BLINK", bw / 2f, stageTop + 52f * u, tp);
        // Plaza cobbles
        rect(bc, 0, h * 0.90f, bw, bh, 0xFF241A22);
        for (int i = 0; i < 160; i++) {
            float px = hash(i * 29 + 1) * bw;
            float py = h * 0.905f + hash(i * 31 + 2) * (bh - h * 0.905f);
            oval(bc, px - 16f * u, py - 6f * u, px + 16f * u, py + 6f * u, 0xFF342632);
        }
        // Wheel stands are part of the set.
        stand(bc, wx, wy, wr);
        stand(bc, cx2, cy2, cr);
    }

    private void stand(Canvas bc, float x, float y, float r) {
        line(bc, x, y, x - r * 0.55f, stageTop + 4f * u, 16f * u, 0xFF5A5A6A);
        line(bc, x, y, x + r * 0.55f, stageTop + 4f * u, 16f * u, 0xFF5A5A6A);
        rect(bc, x - r * 0.7f, stageTop - 6f * u, x + r * 0.7f, stageTop + 8f * u, 0xFF3A3A48);
    }

    // ---------------------------------------------------------------- world

    private boolean glorp() {
        return branch == 1 && sec - branchAt < 35;
    }

    @Override
    void step(float dt, double now) {
        sec = now;
        if (w == 0) {
            return;
        }
        bagMouth = Math.max(0f, bagMouth - dt * 1.2f);
        lunge += ((g.phase > 0.15f ? g.phase : 0f) - lunge) * Math.min(1f, dt * 10f);
        float speed = g.speed;
        float pxs = (speed * 90f + lunge * 60f) * u;
        angle += pxs / wr * dt * 57.3f;
        stride += speed * dt * 1.7f + lunge * dt * 2f;

        // Chaz: around your usual, with flex sprints, and one glorious trip.
        boolean onFloor = g.floor == this && g.isPlaying();
        double t = g.now;
        float target = 1.0f + 0.08f * (float) Math.sin(t / 23.0) + 0.04f * Math.min(g.runs, 3);
        if (onFloor && sec > nextFlexAt) {
            chazFlexUntil = t + 8;
            nextFlexAt = sec + 50 + Math.random() * 25;
        }
        if (t < chazFlexUntil) {
            target = 1.22f;
        }
        if (onFloor && !tripped && sec > 125) {
            tripped = true;
            chazTripAt = t;
            g.say(DungeonLines.EV_D, 4);
            g.fly("CHAZ TRIPPED!", DungeonGame.NO_NUM, cx2, cy2 - cr - 20f * u, 0xFF8FB4FF, 26f);
            g.addFans(300, cx2, cy2);
        }
        boolean chazDown = t - chazTripAt < 5;
        if (chazDown) {
            target = 0f;
        }
        chazEffort += (target - chazEffort) * Math.min(1f, dt * 1.5f);
        float chazPx = (2.6f + 1.4f * chazEffort) * 80f * u;
        chazAngle += chazPx / cr * dt * 57.3f;
        chazStride += (2.6f + 1.4f * chazEffort) * dt * 1.7f;

        // The ratings: your effort against his.
        float mine = g.restingFor() > 5 ? 0f : g.effort;
        if (glorp()) {
            mine *= 1.35f;
        }
        if (onFloor) {
            share += (mine - chazEffort) * 0.045f * dt;
            share = Math.max(0.12f, Math.min(0.88f, share));
            points += share * Math.max(0f, mine) * dt;
        }
        shareShown += (share - shareShown) * Math.min(1f, dt * 2f);
        if (share > 0.7f && !beatChaz) {
            beatChaz = true;
            g.achieve(DungeonLines.ACH_BEAT_CHAZ, DungeonGame.NO_NUM);
        }
        if (onFloor && t - lastLeadLine > 50) {
            if (share > 0.64f) {
                lastLeadLine = t;
                g.say(DungeonLines.EV_A, 1);
            } else if (share < 0.36f) {
                lastLeadLine = t;
                g.say(DungeonLines.EV_B, 2);
            }
        }

        // Loot: ratings points call the sponsor drone.
        if (onFloor && droneT < 0 && points >= nextBoxAt) {
            nextBoxAt += 58;
            droneT = 0;
            droneTier = share > 0.6f ? 1 : 0;
        }
        if (droneT >= 0) {
            float before = droneT;
            droneT += dt;
            if (before < 2.4f && droneT >= 2.4f) {
                bagMouth = 1f;
                boxes++;
                g.loot(droneTier);
                g.say(DungeonLines.EV_C, 2);
                g.parts.burst(bagX(), stageTop - 60f * u, 16, 360f * u, 0.8f, 6f * u,
                        DungeonLines.BOX_COLOUR[droneTier], true);
            }
            if (droneT > 4.5f) {
                droneT = -1;
            }
        }
        if (branch == 1 && !saidSide && sec - branchAt > 15) {
            saidSide = true;
            g.say(DungeonLines.EV_E, 3);
        }
        if (glorp() && Math.random() < dt * 14) {
            g.parts.spawn(wx + ((float) Math.random() - 0.5f) * 60f * u, wy + wr - 150f * u,
                    ((float) Math.random() - 0.5f) * 120f * u, -120f * u, 0.9f, 5f * u, 0xCC8AFF6A, false);
        }
    }

    private float bagX() {
        return wx - wr - 30f * u;
    }

    @Override
    void onStrokeLanded(double watts, float rel) {
        if (w == 0) {
            return;
        }
        int fansNow = Math.round(30f * rel * (0.5f + share) * (glorp() ? 2f : 1f));
        g.addFans(fansNow, wx + 40f * u, wy + wr - 300f * u);
        if (rel >= 1.15f) {
            g.parts.burst(wx, wy, 10, 300f * u, 0.5f, 4f * u, 0xFFFFD34A, false);
        }
    }

    @Override
    void onSwing(float power) {
        g.countHit();
    }

    private static final int[] HECKLER_JUNK = {DungeonSwing.J_TOMATO, DungeonSwing.J_CAN, DungeonSwing.J_FINGER,
            DungeonSwing.J_TOMATO};

    /**
     * Visual only: the studio crowd lobs something at the wheel on every stroke, and the swing bats it
     * back over their heads. Nothing here counts; the floor scores on rowing, as it always has.
     */
    @Override
    void onCatch() {
        if (w == 0) {
            return;
        }
        float bx = wx - 10f * u + lunge * 16f * u + g.swing.contactDX(u);
        float by = wy + wr - 16f * u + g.swing.contactDY(u);
        float fromX = bx + (260f + (float) Math.random() * 420f) * u;
        int kind = HECKLER_JUNK[(int) (Math.random() * HECKLER_JUNK.length)];
        g.swing.pitch(kind, Math.min(w - 30f * u, fromX), h - 120f * u, bx, by, 170f * u);
    }

    @Override
    int ambientCategory() {
        if (share > 0.62f && Math.random() < 0.4) {
            return DungeonLines.EV_A;
        }
        if (share < 0.38f && Math.random() < 0.5) {
            return DungeonLines.EV_B;
        }
        return DungeonLines.AMBIENT;
    }

    @Override
    float viewerFactor() {
        return (0.5f + shareShown) * (glorp() ? 1.8f : 1f);
    }

    // ---------------------------------------------------------------- decision

    @Override
    double decisionAt() {
        return 0.5;
    }

    @Override
    String decisionTitle() {
        return "GLORP WANTS A SPONSORED SPRINT!";
    }

    @Override
    String boldLabel() {
        return "DRINK THE GLORP";
    }

    @Override
    String boldHint() {
        return "viewers triple  ·  a sponsor box  ·  side effects: yes";
    }

    @Override
    String safeLabel() {
        return "KEEP YOUR DIGNITY";
    }

    @Override
    String safeHint() {
        return "dignity +1  ·  dignity buys nothing";
    }

    @Override
    void onDecision(boolean bold) {
        branch = bold ? 1 : 2;
        branchAt = sec;
        if (bold) {
            share = Math.min(0.88f, share + 0.18f);
            g.achieve(DungeonLines.ACH_GLORP, DungeonGame.NO_NUM);
            g.loot(3);
            g.parts.burst(wx, wy + wr - 120f * u, 30, 520f * u, 1.0f, 7f * u, 0xFF8AFF6A, true);
        } else {
            g.fly("+1 DIGNITY", DungeonGame.NO_NUM, wx, wy - 40f * u, 0xFF8FB4FF, 28f);
        }
    }

    // ---------------------------------------------------------------- draw

    @Override
    void draw(Canvas c) {
        if (back == null) {
            return;
        }
        c.drawBitmap(back, 0, 0, bmp);
        drawWheel(c, cx2, cy2, cr, chazAngle, 0xFF4A8AFF, 0xFF203A6A, shareShown < 0.5f);
        drawChaz(c);
        drawWheel(c, wx, wy, wr, angle, 0xFFFF5FC8, 0xFF6A2050, shareShown >= 0.5f);
        drawHoloboard(c);
        if (glorp()) {
            Fx.glow(c, wx, wy + wr - 120f * u, 170f * u, 0x558AFF6A);
        }
        float run = Math.min(1f, g.speed / 3f);
        g.swing.pose(g.hero, g.heroCeiling(wx));
        g.hero.runner(c, wx - 10f * u + lunge * 16f * u, wy + wr - 16f * u, u, stride, Math.max(0.2f, run), 0f,
                DungeonHero.ARMS_WEAPON, 0.14f + 0.12f * run + 0.12f * lunge, glorp() ? 1f : 0f,
                g.phase > 0.6f ? 0.7f : 0f, g.runs > 0, g.now);
        double left = DungeonGame.DURATION[index] - sec;
        if (left < 20) {
            drawTrapdoor(c, (float) Math.min(1.0, (20 - left) / 3));
        }
        // DUFFEL guards the loot pile at the foot of your wheel.
        float bx = bagX();
        rrect(c, bx - 60f * u, stageTop - 30f * u, bx + 20f * u, stageTop, 6f * u, 0xFF6A4A2A);
        for (int i = 0; i < Math.min(boxes, 4); i++) {
            g.hero.lootBox(c, bx - 40f * u + i * 22f * u, stageTop - 24f * u - i * 6f * u, 0.4f * u,
                    DungeonLines.BOX_COLOUR[i % 2], 1f, 0f, g.now);
        }
        float hop = Math.abs((float) Math.sin(g.now * 4)) * 10f * u;
        g.hero.duffel(c, bx + 10f * u, stageTop - hop, 1.1f * u, bagMouth, 0f, true, false, g.now);
        drawDrone(c);
        drawCrowd(c);
    }

    private void drawWheel(Canvas c, float x, float y, float r, float ang, int neon, int dark, boolean lead) {
        // Rim, spokes and bolts. The bolts make the turning readable.
        ln.setColor(dark);
        ln.setStrokeWidth(18f * u);
        c.drawCircle(x, y, r, ln);
        ln.setColor(lead ? neon : HeroShade.dim(neon));
        ln.setStrokeWidth(6f * u);
        c.drawCircle(x, y, r + 8f * u, ln);
        ln.setColor(0xFF8A8AA0);
        ln.setStrokeWidth(4f * u);
        c.drawCircle(x, y, r - 12f * u, ln);
        double a0 = Math.toRadians(ang);
        for (int k = 0; k < 10; k++) {
            double a = a0 + k * Math.PI / 5;
            float ex = x + (float) Math.cos(a) * (r - 12f * u);
            float ey = y + (float) Math.sin(a) * (r - 12f * u);
            line(c, x, y, ex, ey, 4f * u, 0x998A8AA0);
        }
        for (int k = 0; k < 16; k++) {
            double a = a0 + k * Math.PI / 8;
            circle(c, x + (float) Math.cos(a) * r, y + (float) Math.sin(a) * r, 4f * u,
                    k % 4 == 0 ? neon : 0xFFB8B8C8);
        }
        circle(c, x, y, 18f * u, 0xFF3A3A48);
        circle(c, x, y, 8f * u, neon);
    }

    private void drawChaz(Canvas c) {
        boolean down = g.now - chazTripAt < 5;
        float s = 0.86f * u;
        float footY = cy2 + cr - 14f * u;
        float x = cx2;
        c.save();
        if (down) {
            // Tumbling round his own wheel.
            float spin = (float) ((g.now - chazTripAt) * 300.0);
            c.rotate(spin, cx2, cy2);
        }
        float run = Math.max(0.3f, Math.min(1f, chazEffort));
        float thigh = 62f * s;
        float shin = 60f * s;
        float hipY = footY - 112f * s;
        int skin = 0xFFD9945A;
        for (int i = 0; i < 2; i++) {
            double ph = chazStride + i * Math.PI;
            float at = 0.62f * run * (float) Math.sin(ph);
            float cs = (float) Math.cos(ph);
            float bend = run * (cs > 0 ? 0.25f + 1.1f * cs : 0.2f * -cs);
            float kx = x + (float) Math.sin(at) * thigh;
            float ky = hipY + (float) Math.cos(at) * thigh;
            float fxx = kx + (float) Math.sin(at - bend) * shin;
            float fyy = ky + (float) Math.cos(at - bend) * shin;
            int col = i == 1 ? 0xFFB07848 : skin;
            line(c, x, hipY, kx, ky, 24f * s, col);
            line(c, kx, ky, fxx, fyy, 20f * s, col);
            line(c, x, hipY - 4f * s, x + (kx - x) * 0.5f, hipY + (ky - hipY) * 0.5f, 30f * s,
                    i == 1 ? 0xFF1A2A6A : 0xFF2A3A8A);
            rrect(c, fxx - 10f * s, fyy - 9f * s, fxx + 22f * s, fyy + 5f * s, 8f * s, 0xFFFFD34A);
        }
        // A chest like a fridge, a head like a grape.
        float shY = hipY - 90f * s;
        line(c, x, hipY - 10f * s, x + 10f * s, shY + 20f * s, 44f * s, skin);
        line(c, x - 16f * s, shY + 10f * s, x + 34f * s, shY + 10f * s, 50f * s, skin);
        line(c, x - 18f * s, shY - 4f * s, x + 26f * s, hipY - 20f * s, 12f * s, 0xFF8AFF6A); // sash
        float flex = g.now < chazFlexUntil ? 1f : 0f;
        // Arms: pumping, or both up in a double bicep while sprinting.
        float pump = (float) Math.sin(chazStride) * 0.8f;
        if (flex > 0) {
            line(c, x + 30f * s, shY + 4f * s, x + 64f * s, shY - 20f * s, 20f * s, skin);
            line(c, x + 64f * s, shY - 20f * s, x + 56f * s, shY - 60f * s, 18f * s, skin);
            circle(c, x + 60f * s, shY - 30f * s, 16f * s, skin);
        } else {
            line(c, x + 26f * s, shY + 4f * s, x + 26f * s + (float) Math.sin(pump) * 40f * s,
                    shY + 40f * s, 20f * s, skin);
        }
        circle(c, x + 18f * s, shY - 22f * s, 15f * s, skin);
        rect(c, x + 16f * s, shY - 28f * s, x + 34f * s, shY - 20f * s, 0xFF101018);
        line(c, x + 4f * s, shY - 30f * s, x - 20f * s, shY - 14f * s + (float) Math.sin(g.now * 12) * 4f * s,
                8f * s, 0xFFE8C04A);
        c.restore();
        // His sponsor floats over him.
        rrect(c, cx2 - 54f * u, cy2 - cr - 64f * u, cx2 + 54f * u, cy2 - cr - 30f * u, 6f * u, 0xFF101A30);
        g.bold(c, "CHAZ", cx2, cy2 - cr - 39f * u, 16f, 0xFF8FB4FF, Paint.Align.CENTER);
    }

    private void drawHoloboard(Canvas c) {
        // In the gap between the two wheels, below the HUD's alert band: it covers neither wheel.
        float gl = wx + wr + 14f * u;
        float gr = cx2 - cr - 14f * u;
        float bwid = Math.max(220f * u, Math.min(330f * u, gr - gl - 16f * u));
        float l = (gl + gr) / 2f - bwid / 2f;
        float t = stageTop - 280f * u;
        float b = t + 96f * u;
        rrect(c, l, t, l + bwid, b, 12f * u, 0xFF140A1E);
        ln.setColor(0xFFFF5FC8);
        ln.setStrokeWidth(3f * u);
        rf.set(l, t, l + bwid, b);
        c.drawRoundRect(rf, 12f * u, 12f * u, ln);
        g.bold(c, "WHO ARE THEY WATCHING?", l + bwid / 2f, t + 26f * u, 13f, 0xFFE8D8F0, Paint.Align.CENTER);
        float bl = l + 18f * u;
        float br = l + bwid - 18f * u;
        float by = t + 38f * u;
        float split = bl + (br - bl) * shareShown;
        rect(c, bl, by, split, by + 26f * u, 0xFFFF5FC8);
        rect(c, split, by, br, by + 26f * u, 0xFF4A8AFF);
        rect(c, split - 3f * u, by - 6f * u, split + 3f * u, by + 32f * u, 0xFFFFFFFF);
        int pct = Math.round(shareShown * 100f);
        g.text(c, chars.clear().add("YOU ").addInt(pct).add('%'), bl, t + 86f * u, 16f, 0xFFFF8AD8,
                Paint.Align.LEFT, true);
        g.text(c, chars.clear().add("CHAZ ").addInt(100 - pct).add('%'), br, t + 86f * u, 16f, 0xFF8FB4FF,
                Paint.Align.RIGHT, true);
    }

    private final DungeonGame.Chars chars = new DungeonGame.Chars(32);

    private void drawDrone(Canvas c) {
        if (droneT < 0) {
            return;
        }
        float t = droneT;
        float tx = bagX() + 10f * u;
        float ty = stageTop - 220f * u;
        float x;
        float y;
        if (t < 1.6f) {
            float e = smooth(t / 1.6f);
            x = w + 100f * u + (tx - w - 100f * u) * e;
            y = 160f * u + (ty - 160f * u) * e;
        } else if (t < 2.6f) {
            x = tx;
            y = ty + (float) Math.sin(t * 8) * 4f * u;
        } else {
            float e = smooth((t - 2.6f) / 1.9f);
            x = tx - e * 400f * u;
            y = ty - e * 300f * u;
        }
        // Rotors
        float blur = (float) Math.sin(g.now * 50) * 30f * u;
        line(c, x - 70f * u - blur, y - 34f * u, x - 30f * u + blur, y - 34f * u, 4f * u, 0xAAE8E8F0);
        line(c, x + 30f * u - blur, y - 34f * u, x + 70f * u + blur, y - 34f * u, 4f * u, 0xAAE8E8F0);
        line(c, x - 50f * u, y - 30f * u, x + 50f * u, y - 30f * u, 6f * u, 0xFF3A3A48);
        oval(c, x - 44f * u, y - 30f * u, x + 44f * u, y + 2f * u, 0xFF8AFF6A);
        g.bold(c, "GLORP", x, y - 8f * u, 11f, 0xFF102010, Paint.Align.CENTER);
        // The box, until it drops.
        if (t < 2.4f) {
            g.hero.lootBox(c, x, y + 66f * u, 0.8f * u, DungeonLines.BOX_COLOUR[droneTier], 0f, 0f, g.now);
            line(c, x, y + 2f * u, x, y + 14f * u, 2f * u, 0xFF3A3A48);
        } else if (t < 2.8f) {
            float f = (t - 2.4f) / 0.4f;
            g.hero.lootBox(c, x, y + 66f * u + f * 140f * u, 0.8f * u, DungeonLines.BOX_COLOUR[droneTier], 0f, 0f,
                    g.now);
        }
    }

    private void drawTrapdoor(Canvas c, float open) {
        float x = w * 0.52f;
        float y = stageTop + 4f * u;
        Fx.glow(c, x, y - 40f * u, 140f * u, 0x6644FF66);
        rect(c, x - 90f * u, y - 6f * u, x + 90f * u, y + 30f * u, 0xFF0A120A);
        rect(c, x - 90f * u, y - 6f * u, x - 90f * u + 180f * u * (1 - open), y + 4f * u, 0xFF6A4A2A);
        rrect(c, x - 80f * u, y - 70f * u, x + 80f * u, y - 30f * u, 6f * u, 0xFF1C3A22);
        g.bold(c, "STAIRS ↓", x, y - 42f * u, 16f, 0xFF6AFF7A, Paint.Align.CENTER);
    }

    private void drawCrowd(Canvas c) {
        // The front row cheers with your effort and your share of the ratings.
        float excite = Math.max(0f, Math.min(1f, (g.effort - 0.7f) / 0.5f)) * (0.4f + 0.6f * shareShown);
        float base = h + 8f * u;
        for (int i = 0; i < 14; i++) {
            float x = (i + 0.5f) / 14f * w + (hash(i * 5) - 0.5f) * 40f * u;
            float jump = Math.abs((float) Math.sin(g.now * (5 + hash(i) * 3) + i)) * 22f * u * excite;
            float y = base - jump;
            int col = CROWD[i % CROWD.length];
            oval(c, x - 40f * u, y - 70f * u, x + 40f * u, y + 30f * u, col);
            circle(c, x, y - 86f * u, 24f * u, col);
            if (excite > 0.35f && hash(i * 7) < 0.7f) {
                float wave = (float) Math.sin(g.now * 9 + i) * 10f * u;
                line(c, x - 30f * u, y - 54f * u, x - 50f * u + wave, y - 120f * u, 10f * u, col);
                line(c, x + 30f * u, y - 54f * u, x + 50f * u - wave, y - 120f * u, 10f * u, col);
            }
            // Antenna or horns: they are not from around here.
            if (i % 3 == 0) {
                line(c, x - 8f * u, y - 106f * u, x - 16f * u, y - 128f * u, 4f * u, col);
                circle(c, x - 16f * u, y - 130f * u, 5f * u, 0xFF8AFF6A);
            }
        }
    }

    /** Tiny colour helper kept local so the floor does not depend on hero internals. */
    static final class HeroShade {
        static int dim(int c) {
            return DungeonHero.shade(c, 0.45f);
        }
    }
}

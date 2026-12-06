package com.codex.waterrowerdiagnostic;

import android.graphics.Canvas;
import android.graphics.Paint;

/**
 * Floor 4, LEG DAY: a sand arena at dusk, a packed colosseum, and SWOLETAUR - half bull, half
 * personal trainer, all forearm. Every drive is a charging oar swing and every stroke's power, against
 * the rower's own usual, is the damage. The crowd roars and the camera flashes pop on big hits.
 *
 * <p>Something is always at stake: every 13-22 s he winds up a dumbbell, and ONE stroke at surge
 * power during the 4 s telegraph dodges it (he hits the floor and is stunned); miss it and ROWBERT is
 * flattened. Three phases by HP. The decision: grab his horns (a rodeo, double damage) or insult his
 * calves (he sulks, no attacks). If he is still standing near the end the producers drop an anvil -
 * the story never stalls on a tired rower. Kill him early and the rest is a victory lap.
 */
final class DungeonArena extends DungeonFloor {

    private static final int[] PHASE_SKIN = {0xFFA0603A, 0xFFB0482E, 0xFFC03424};

    private float groundY;
    private float heroBase;
    private float bossX;
    private double sec;
    private float hp;
    private float maxHp;
    private int bossPhase;
    private float bossHurt;
    private float bossLean;
    private boolean dead;
    private double deadAt = -100;
    private boolean anvil;
    private double anvilAt = -100;
    private float lunge;
    private float stride;
    // Attacks
    private double nextAttackAt;
    private double windAt = -100;
    private boolean winding;
    private double maxRelInWind;
    private double throwAt = -100;
    private boolean dodged;
    private boolean throwPending;
    private String windSub = "";
    private double squashAt = -100;
    private double rollAt = -100;
    private double stunUntil = -100;
    private int dodges;
    // Branch
    private int branch;
    private double branchAt = -100;
    private boolean saidLap;
    private double roarUntil = -100;
    private double nextFlashAt;
    private double lastHitLine = -100;
    private final DungeonGame.Chars chars = new DungeonGame.Chars(48);

    DungeonArena(DungeonGame g) {
        super(g, 3);
    }

    @Override
    void onSize() {
        groundY = h * 0.84f;
        heroBase = w * 0.29f;
        bossX = w * 0.595f;
    }

    @Override
    float heroX() {
        return heroBase;
    }

    @Override
    void enter(double at) {
        sec = at;
        maxHp = 14000f * g.ngScale();
        float done = (float) Math.max(0, Math.min(0.85, (at - 10) / 380.0));
        hp = maxHp * (1f - done);
        bossPhase = hp > maxHp * 0.66f ? 0 : hp > maxHp * 0.33f ? 1 : 2;
        dead = false;
        anvil = false;
        nextAttackAt = Math.max(at + 22, 30);
        winding = false;
        branch = 0;
        saidLap = false;
        dodges = 0;
    }

    // ---------------------------------------------------------------- backdrop

    @Override
    void paintBackdrop(Canvas bc, int bw, int bh) {
        float standsTop = h * 0.24f;
        float wallTop = h * 0.60f;
        float sandTop = h * 0.66f;
        gradient(bc, 0, 0, bw, wallTop, 0xFF2A1640, 0xFFE8743A);
        Fx.glow(bc, bw * 0.5f, standsTop + 40f * u, 260f * u, 0x66FFB060);
        circle(bc, bw * 0.5f, standsTop + 40f * u, 110f * u, 0xFFFFB35A);
        // Stands: four tiers of stone, packed with a crowd at dusk. Baked once, and drawn as people -
        // shoulders, hair, a face - at irregular spacing and muted colours, because evenly spaced
        // bright dots read as confetti, not a crowd. The back tiers are darker and smaller.
        int[] shirts = {0xFF7A4A54, 0xFF46566E, 0xFF66664A, 0xFF5A4A66, 0xFF74583C, 0xFF3E5A58, 0xFF84685A,
                0xFF5E3E3E};
        int[] skins = {0xFFB48868, 0xFF8A5E44, 0xFFC89C7C, 0xFF6A4632, 0xFFA87A5A};
        int[] hairs = {0xFF2A1E18, 0xFF4A3424, 0xFF6A5A4A, 0xFF1A1A22, 0xFF8A6A3A};
        float tierH = (wallTop - standsTop) / 4f;
        for (int t = 0; t < 4; t++) {
            float ty = standsTop + t * tierH;
            rect(bc, 0, ty, bw, ty + tierH, t % 2 == 0 ? 0xFF5E4434 : 0xFF543C2E);
            rect(bc, 0, ty + tierH - 6f * u, bw, ty + tierH, 0xFF3A2A22);
            float depth = 0.62f + t * 0.12f;
            float rad = (6.5f + t * 1.7f) * u;
            for (int row = 0; row < 2; row++) {
                float ry = ty + tierH * (0.36f + row * 0.32f);
                float x = hash(t * 31 + row * 7) * rad * 3f;
                int k = t * 1000 + row * 500;
                while (x < bw + rad) {
                    k++;
                    float hk = hash(k * 3 + 1);
                    if (hk < 0.07f) {
                        // An empty seat or two: someone went for snacks.
                        x += rad * (2.5f + hash(k * 5) * 4f);
                        continue;
                    }
                    float r = rad * (0.78f + hash(k * 7 + 2) * 0.5f);
                    float jy = (hash(k * 11 + 3) - 0.5f) * rad * 0.9f;
                    float y = ry + jy;
                    float lit = depth * (0.78f + hash(k * 13 + 4) * 0.34f);
                    int shirt = DungeonHero.shade(shirts[(int) (hash(k * 17) * shirts.length)], lit);
                    int skin = DungeonHero.shade(skins[(int) (hash(k * 19) * skins.length)], lit);
                    int hair = DungeonHero.shade(hairs[(int) (hash(k * 23) * hairs.length)], lit);
                    oval(bc, x - r * 1.4f, y + r * 0.55f, x + r * 1.4f, y + r * 2.8f, shirt);
                    if (hash(k * 29) < 0.05f) {
                        // A few were already on their feet with an arm up.
                        line(bc, x + r * 1.1f, y + r * 1.0f, x + r * 1.7f, y - r * 2.0f, r * 0.55f, skin);
                    }
                    circle(bc, x, y - r * 0.18f, r, hair);
                    circle(bc, x + r * 0.12f, y + r * 0.08f, r * 0.84f, skin);
                    x += r * 2.05f + hash(k * 31 + 5) * r * 1.5f;
                }
            }
        }
        // Banners
        String[] words = {"GAINS OR GRAVES", "LEG DAY EVERY DAY", "NO PAIN NO PAIN", "ONE MORE REP"};
        Paint tp = new Paint(Paint.ANTI_ALIAS_FLAG);
        tp.setFakeBoldText(true);
        tp.setTextAlign(Paint.Align.CENTER);
        tp.setTextSize(15f * u);
        for (int i = 0; i < 4; i++) {
            float bx = bw * (0.12f + i * 0.255f);
            rect(bc, bx - 70f * u, standsTop - 10f * u, bx + 70f * u, standsTop + 96f * u, 0xFF9B2335);
            path.rewind();
            path.moveTo(bx - 70f * u, standsTop + 96f * u);
            path.lineTo(bx, standsTop + 122f * u);
            path.lineTo(bx + 70f * u, standsTop + 96f * u);
            path.close();
            p.setColor(0xFF9B2335);
            bc.drawPath(path, p);
            rect(bc, bx - 70f * u, standsTop - 10f * u, bx + 70f * u, standsTop + 4f * u, 0xFFFFD34A);
            tp.setColor(0xFFFFE8C0);
            String wd = words[i];
            int sp = wd.indexOf(' ', wd.length() / 2 - 2);
            if (sp > 0) {
                bc.drawText(wd.substring(0, sp), bx, standsTop + 44f * u, tp);
                bc.drawText(wd.substring(sp + 1), bx, standsTop + 70f * u, tp);
            } else {
                bc.drawText(wd, bx, standsTop + 56f * u, tp);
            }
        }
        // Arena wall with torches and a poster.
        rect(bc, 0, wallTop, bw, sandTop, 0xFF8A7058);
        for (float x = 0; x < bw; x += 90f * u) {
            line(bc, x, wallTop, x, sandTop, 2f * u, 0xFF6A5444);
        }
        rect(bc, 0, wallTop, bw, wallTop + 8f * u, 0xFF5A4434);
        for (int i = 0; i < 5; i++) {
            float tx = bw * (0.06f + i * 0.22f);
            Fx.glow(bc, tx, wallTop - 30f * u, 80f * u, 0x88FF9A3A);
            line(bc, tx, wallTop + 30f * u, tx, wallTop - 10f * u, 7f * u, 0xFF4A3424);
            circle(bc, tx, wallTop - 20f * u, 12f * u, 0xFFFFC04A);
            circle(bc, tx, wallTop - 28f * u, 7f * u, 0xFFFFF0A0);
        }
        rrect(bc, bw * 0.38f, wallTop + 6f * u, bw * 0.62f, sandTop - 6f * u, 4f * u, 0xFFF0E0C0);
        tp.setColor(0xFF5A2020);
        tp.setTextSize(14f * u);
        bc.drawText("SWOLETAUR: UNDEFEATED  (has never fought anyone)", bw * 0.5f, wallTop + 30f * u, tp);
        // Sand with glitter (it's from defeated contestants).
        gradient(bc, 0, sandTop, bw, bh, 0xFFE2B474, 0xFFC08A4A);
        for (int i = 0; i < 140; i++) {
            float sx = hash(i * 37 + 5) * bw;
            float sy = sandTop + hash(i * 41 + 9) * (bh - sandTop);
            int col = i % 3 == 0 ? 0xCCFFFFFF : i % 3 == 1 ? 0xAAFF8AD8 : 0x33000000;
            circle(bc, sx, sy, (1.2f + hash(i) * 2f) * u, col);
        }
        // Weight rack and the trophy cabinet the stairs are hidden behind.
        float rx = bw * 0.80f;
        rect(bc, rx, groundY - 160f * u, rx + 14f * u, groundY - 10f * u, 0xFF3A3A44);
        rect(bc, rx + 150f * u, groundY - 160f * u, rx + 164f * u, groundY - 10f * u, 0xFF3A3A44);
        for (int k = 0; k < 3; k++) {
            float ry = groundY - 140f * u + k * 44f * u;
            line(bc, rx - 10f * u, ry, rx + 174f * u, ry, 6f * u, 0xFF8A8A9A);
            rrect(bc, rx + 10f * u, ry - 20f * u, rx + 26f * u, ry + 20f * u, 4f * u, 0xFF202028);
            rrect(bc, rx + 138f * u, ry - 20f * u, rx + 154f * u, ry + 20f * u, 4f * u, 0xFF202028);
        }
        float cx = bw * 0.92f;
        rect(bc, cx - 70f * u, groundY - 300f * u, cx + 70f * u, groundY - 6f * u, 0xFF5A3A22);
        rect(bc, cx - 60f * u, groundY - 290f * u, cx + 60f * u, groundY - 16f * u, 0x8890C8E8);
        for (int k = 0; k < 3; k++) {
            float ty = groundY - 260f * u + k * 86f * u;
            line(bc, cx - 60f * u, ty + 50f * u, cx + 60f * u, ty + 50f * u, 4f * u, 0xFF5A3A22);
            for (int j = 0; j < 3; j++) {
                float tx = cx - 36f * u + j * 36f * u;
                rect(bc, tx - 8f * u, ty + 10f * u, tx + 8f * u, ty + 46f * u, 0xFFFFD34A);
                circle(bc, tx, ty + 14f * u, 12f * u, 0xFFFFD34A);
            }
        }
        tp.setColor(0xFFFFE8C0);
        tp.setTextSize(12f * u);
        bc.drawText("TROPHIES (ALL HIS)", cx, groundY - 306f * u, tp);
    }

    // ---------------------------------------------------------------- world

    private boolean rodeo() {
        return branch == 1 && sec - branchAt < 22 && !dead;
    }

    private boolean sulking() {
        return branch == 2 && sec - branchAt < 22 && !dead;
    }

    @Override
    void step(float dt, double now) {
        sec = now;
        if (w == 0) {
            return;
        }
        float swing = g.phase;
        lunge += ((swing > 0.1f ? swing : 0f) - lunge) * Math.min(1f, dt * 12f);
        stride += dt * 2.2f + lunge * dt * 3f;
        bossHurt = Math.max(0f, bossHurt - dt * 3f);
        bossLean += ((bossHurt > 0 ? 9f : 0f) - bossLean) * Math.min(1f, dt * 10f);
        boolean onFloor = g.floor == this && g.isPlaying();
        double t = g.now;

        if (!dead && onFloor) {
            // Phases
            int ph = hp > maxHp * 0.66f ? 0 : hp > maxHp * 0.33f ? 1 : 2;
            if (ph > bossPhase) {
                bossPhase = ph;
                g.say(ph == 1 ? DungeonLines.EV_A : DungeonLines.EV_B, 4);
                g.shake.kick(14f * u);
                g.parts.burst(bossX, groundY - 330f * u, 20, 360f * u, 1f, 8f * u, 0xCCFFFFFF, false);
            }
            if (bossPhase == 2 && Math.random() < dt * 6) {
                g.parts.spawn(bossX - 80f * u, groundY - 330f * u, -160f * u, -60f * u, 0.8f, 9f * u, 0x88FFFFFF,
                        false);
            }
            // Attacks: wind up, then throw. One surge stroke in the wind-up dodges it.
            boolean quiet = g.decisionActive || rodeo() || sulking() || t < stunUntil;
            if (!winding && !quiet && sec >= nextAttackAt && t - throwAt > 3) {
                winding = true;
                windAt = t;
                maxRelInWind = 0;
                windSub = "one SURGE stroke to dodge  ·  " + Math.round(g.surgeWatts()) + "+ W";
            }
            if (winding) {
                g.alert("DUMBBELL INCOMING!", windSub, 0.2, 0xFFFF8A3A);
                g.alertMeter = (float) Math.min(1.0, maxRelInWind);
                if (t - windAt >= 4.0) {
                    winding = false;
                    throwAt = t;
                    throwPending = true;
                    dodged = maxRelInWind >= 1.0;
                    nextAttackAt = sec + (bossPhase == 0 ? 22 : bossPhase == 1 ? 17 : 13);
                }
            }
        }
        // The throw lands 0.7 s after release.
        if (throwPending && t - throwAt >= 0.7) {
            throwPending = false;
            if (dodged) {
                rollAt = t - 0.5;
                stunUntil = t + 3;
                dodges++;
                g.say(DungeonLines.EV_D, 3);
                g.achieve(DungeonLines.ACH_DODGE, DungeonGame.NO_NUM);
                g.addFans(400, heroBase, groundY - 320f * u);
                g.fly("DODGED!", DungeonGame.NO_NUM, heroBase, groundY - 360f * u, 0xFF6AF08A, 32f);
            } else {
                squashAt = t;
                g.say(DungeonLines.HURT, 3);
                g.achieve(DungeonLines.ACH_PANCAKE, DungeonGame.NO_NUM);
                g.addFans(-300, heroBase, groundY - 320f * u);
                g.fly("BONK", DungeonGame.NO_NUM, heroBase, groundY - 260f * u, 0xFFFF6A5A, 36f);
            }
            g.shake.kick(18f * u);
            g.parts.burst(heroBase + (dodged ? 0 : 0), groundY - 10f * u, 26, 420f * u, 0.9f, 8f * u, 0xFFD8B070,
                    true);
        }
        // The producers will not let a tired rower stall the show.
        double left = DungeonGame.DURATION[index] - sec;
        if (!dead && onFloor && left < 14 && !anvil) {
            anvil = true;
            anvilAt = t;
            g.say(DungeonLines.EV_E, 5);
        }
        if (anvil && !dead && t - anvilAt > 1.1) {
            kill(true);
        }
        if (dead && !saidLap && t - deadAt > 9 && left > 20) {
            saidLap = true;
            g.say(DungeonLines.EV_F, 2);
        }
        // Camera flashes in the stands while the crowd roars.
        if (t < roarUntil && t > nextFlashAt) {
            nextFlashAt = t + 0.05;
            g.parts.spawn((float) Math.random() * w, h * (0.26f + (float) Math.random() * 0.32f), 0, 0, 0.18f,
                    (5f + (float) Math.random() * 5f) * u, 0xFFFFFFFF, false);
        }
        if (dead && Math.random() < dt * (t - deadAt < 6 ? 12 : 2)) {
            // Protein bars from the stands.
            g.parts.spawn((float) Math.random() * w, h * 0.4f, ((float) Math.random() - 0.5f) * 300f * u,
                    -200f * u, 1.6f, 6f * u, 0xFF8A5A3A, true);
        }
    }

    private void kill(boolean byAnvil) {
        dead = true;
        deadAt = g.now;
        hp = 0;
        winding = false;
        g.clearAlert();
        g.say(DungeonLines.EV_C, 5);
        g.achieve(DungeonLines.ACH_BOSS, DungeonGame.NO_NUM);
        g.loot(2);
        g.addFans(byAnvil ? 1500 : 3000, bossX, groundY - 420f * u);
        g.shake.kick(22f * u);
        g.hitStop(0.2f);
        roarUntil = g.now + 4;
        g.parts.burst(bossX, groundY - 250f * u, 40, 700f * u, 1.4f, 8f * u, 0xFFFFD34A, true);
    }

    @Override
    void onStrokeLanded(double watts, float rel) {
        if (winding) {
            maxRelInWind = Math.max(maxRelInWind, watts / Math.max(1, g.surgeWatts()));
        }
        if (dead) {
            g.addFans(Math.round(40 * rel), heroBase, groundY - 330f * u);
        }
    }

    @Override
    void onSwing(float power) {
        if (w == 0 || dead || g.now - squashAt < 1.2) {
            return;
        }
        boolean crit = power >= 1.15f;
        float mult = rodeo() ? 2f : sulking() ? 1.5f : g.now < stunUntil ? 1.5f : 1f;
        float dmg = 100f * (float) Math.pow(power, 1.6) * mult * (crit ? 1.5f : 1f);
        hp -= dmg;
        bossHurt = 0.3f;
        g.countHit();
        float hx = bossX - 110f * u;
        float hy = groundY - (rodeo() ? 380f : 250f) * u;
        g.swing.impact(hx, hy + (rodeo() ? 40f : 20f) * u);
        g.fly(crit ? "CRIT -" : "-", Math.round(dmg), hx, hy - 60f * u, crit ? 0xFFFF6A5A : 0xFFFFFFFF,
                crit ? 34f : 26f);
        g.addFans(Math.round(dmg * 0.45f), hx, hy - 130f * u);
        g.parts.burst(hx, hy, crit ? 18 : 10, 460f * u, 0.7f, 6f * u, 0xFFBFE8FF, true);
        g.shake.kick((crit ? 12f : 6f) * u);
        if (crit) {
            g.hitStop(0.08f);
            roarUntil = g.now + 1.2;
            if (g.now - lastHitLine > 30) {
                lastHitLine = g.now;
                g.say(DungeonLines.HIT, 2);
            }
        }
        if (hp <= 0) {
            kill(false);
        }
    }

    @Override
    int ambientCategory() {
        return DungeonLines.AMBIENT;
    }

    // ---------------------------------------------------------------- decision

    @Override
    double decisionAt() {
        return 0.55;
    }

    @Override
    String decisionTitle() {
        return dead ? "THE CROWD WANTS A FINISHING MOVE!" : "HE'S OFF BALANCE!";
    }

    @Override
    String boldLabel() {
        return dead ? "VICTORY BACKFLIP" : "GRAB HIS HORNS";
    }

    @Override
    String boldHint() {
        return dead ? "risky  ·  stylish  ·  extra fans" : "a rodeo  ·  double damage  ·  the crowd goes wild";
    }

    @Override
    String safeLabel() {
        return dead ? "BOW POLITELY" : "INSULT HIS CALVES";
    }

    @Override
    String safeHint() {
        return dead ? "classy  ·  quiet  ·  he's watching" : "he sulks  ·  no attacks for a while";
    }

    @Override
    void onDecision(boolean bold) {
        branch = bold ? 1 : 2;
        branchAt = sec;
        winding = false;
        g.clearAlert();
        if (bold) {
            g.achieve(DungeonLines.ACH_RODEO, DungeonGame.NO_NUM);
            roarUntil = g.now + 3;
        }
    }

    // ---------------------------------------------------------------- draw

    @Override
    void draw(Canvas c) {
        if (back == null) {
            return;
        }
        c.drawBitmap(back, 0, 0, bmp);
        drawWave(c);
        drawShadow(c, bossX, 150f);
        drawBoss(c);
        drawThrow(c);
        if (anvil) {
            drawAnvil(c);
        }
        if (!rodeo()) {
            drawHeroFighting(c);
        }
        drawBossBar(c);
        double left = DungeonGame.DURATION[index] - sec;
        if (left < 20) {
            float k = clamp01((float) ((20 - left) / 4));
            float cx = w * 0.92f;
            Fx.glow(c, cx, groundY - 150f * u, 160f * u * k, 0x6644FF66);
            rrect(c, cx - 80f * u, groundY - 370f * u, cx + 80f * u, groundY - 326f * u, 6f * u, 0xFF1C3A22);
            g.bold(c, "STAIRS ↓", cx, groundY - 340f * u, 16f, 0xFF6AFF7A, Paint.Align.CENTER);
        }
    }

    private void drawShadow(Canvas c, float x, float rad) {
        oval(c, x - rad * u, groundY - 16f * u, x + rad * u, groundY + 18f * u, 0x44000000);
    }

    private static final int[] WAVE_ARMS = {0xFFB48868, 0xFF8A5E44, 0xFFC89C7C, 0xFF7A5A44, 0xFFA87A5A};

    private void drawWave(Canvas c) {
        // A wave runs round the stands, faster when you are pulling hard: a couple of dozen arms go
        // up over the baked crowd - irregular, in skin tones, never a row of bright dashes.
        float speedK = 0.6f + Math.max(0f, g.effort);
        float wx = (float) ((g.now * 380.0 * speedK) % (w + 400f * u)) - 200f * u;
        for (int i = 0; i < 14; i++) {
            float x = wx + (i - 7) * 26f * u + (hash(i * 7 + 1) - 0.5f) * 14f * u;
            float lift = (float) Math.cos((i - 7) / 7f * Math.PI / 2) * (16f + hash(i * 3) * 14f) * u;
            for (int t = 0; t < 2; t++) {
                float y = h * (0.35f + t * 0.13f) + (hash(i * 5 + t) - 0.5f) * 10f * u;
                line(c, x, y, x + (hash(i + t * 9) - 0.5f) * 10f * u, y - lift - 10f * u, (4f + t) * u,
                        WAVE_ARMS[(i + t * 2) % WAVE_ARMS.length]);
            }
        }
    }

    private void drawHeroFighting(Canvas c) {
        double t = g.now;
        float x = heroBase + lunge * 190f * u;
        float s = 1.15f * u;
        float foot = groundY;
        boolean lap = dead;
        double sq = t - squashAt;
        double rl = t - rollAt;
        if (!lap && sq >= 1.2 && !(rl >= 0 && rl < 0.8)) {
            // A leaping strike: he charges in so the blade (or the boot) lands on the boss exactly as
            // the hit does, and is back on his mark by the recovery. Visual only.
            float charge = bossX - 110f * u - g.swing.contactDX(s) - heroBase;
            x = Math.max(x, heroBase + g.swing.dash * charge);
            // The leap stays under any banner: his head (about 250 * s tall) never rises into it.
            float room = Math.max(0f, groundY - 250f * s - g.heroCeiling(x) - 10f * u);
            foot -= g.swing.hop() * Math.min(130f * u, room);
        }
        c.save();
        if (sq < 1.2) {
            float k = (float) (sq < 0.9 ? 1 : 1 - (sq - 0.9) / 0.3);
            c.scale(1f + 0.4f * k, 1f - 0.62f * k, x, groundY);
        }
        if (rl >= 0 && rl < 0.8) {
            float k = (float) (rl / 0.8);
            x -= (float) Math.sin(k * Math.PI) * 120f * u;
            c.rotate(-360f * k, x, groundY - 110f * s);
        }
        float swing = lap ? 0.5f : g.phase;
        g.hero.duffel(c, heroBase - 150f * u, groundY, 1.1f * u, lap ? 0.6f : bossHurt > 0 ? 0.8f : 0.1f,
                0f, true, false, t);
        int arms = lap ? (g.phase > 0.3f ? DungeonHero.ARMS_POSE : DungeonHero.ARMS_OAR) : DungeonHero.ARMS_WEAPON;
        if (arms == DungeonHero.ARMS_WEAPON) {
            g.swing.pose(g.hero, g.heroCeiling(x));
        }
        g.hero.runner(c, x, foot, s, stride, lap ? 0.15f : 0.25f + lunge * 0.4f, swing, arms,
                0.08f + lunge * 0.22f, 0f, g.phase > 0.4f ? 0.9f : 0f, g.runs > 0, t);
        c.restore();
    }

    private void drawBoss(Canvas c) {
        double t = g.now;
        float s = 1.3f * u;
        float x = bossX;
        c.save();
        if (dead) {
            float k = clamp01((float) ((t - deadAt) / 1.2));
            c.rotate(78f * k * k, x + 60f * u, groundY);
        } else if (rodeo()) {
            c.rotate((float) Math.sin(t * 7) * 9f, x, groundY);
        } else {
            // Rocked back by the hit, harder for a bigger stroke (visual only: bossLean is drawn, never scored).
            float knock = g.swing.knock;
            c.rotate(bossLean * (0.7f + 0.9f * knock), x + 40f * u, groundY);
            x += bossLean / 9f * (16f + 50f * knock) * u;
        }
        boolean sit = sulking();
        float bob = (float) Math.sin(t * 2.4) * 4f * u;
        c.translate(x, groundY + (sit ? 60f * s : 0) + bob);
        int skin = bossHurt > 0.15f ? 0xFFFFF4EC : PHASE_SKIN[bossPhase];
        int skinDark = DungeonHero.shade(skin, 0.78f);
        // Tiny legs. That's the joke.
        if (!sit) {
            line(c, -22f * s, -60f * s, -26f * s, -4f * s, 22f * s, skinDark);
            line(c, 22f * s, -60f * s, 26f * s, -4f * s, 22f * s, skinDark);
            oval(c, -50f * s, -14f * s, -6f * s, 4f * s, 0xFF2A2A2A);
            oval(c, 6f * s, -14f * s, 50f * s, 4f * s, 0xFF2A2A2A);
        } else {
            line(c, -22f * s, -60f * s, -80f * s, -40f * s, 22f * s, skinDark);
            line(c, 22f * s, -60f * s, -40f * s, -34f * s, 22f * s, skinDark);
        }
        rrect(c, -52f * s, -96f * s, 52f * s, -52f * s, 10f * s, 0xFF7A1E2A);
        // Torso: a wedge of muscle in a tank top.
        rrect(c, -78f * s, -210f * s, 78f * s, -84f * s, 40f * s, skin);
        rrect(c, -56f * s, -176f * s, 56f * s, -86f * s, 20f * s, 0xFF6A7080);
        g.bold(c, "STAFF", 0, -122f * s, 14f * (s / u) * 0.5f, 0xFFE8E8F0, Paint.Align.CENTER);
        line(c, -30f * s, -190f * s, -6f * s, -178f * s, 4f * s, skinDark);
        line(c, 30f * s, -190f * s, 6f * s, -178f * s, 4f * s, skinDark);
        // Far arm (his left), resting or flexing
        float flex = (float) Math.sin(t * 1.3) * 0.5f + 0.5f;
        line(c, 66f * s, -196f * s, 96f * s, -150f * s, 34f * s, skinDark);
        line(c, 96f * s, -150f * s, 90f * s - flex * 10f * s, -96f * s - flex * 30f * s, 30f * s, skinDark);
        // Traps and neck
        circle(c, -62f * s, -198f * s, 30f * s, skin);
        circle(c, 62f * s, -198f * s, 30f * s, skin);
        rect(c, -34f * s, -232f * s, 34f * s, -196f * s, skin);
        // Head: a bull, facing the hero (left).
        float hy = -262f * s;
        oval(c, -46f * s, hy - 36f * s, 40f * s, hy + 30f * s, skin);
        oval(c, -78f * s, hy - 10f * s, -16f * s, hy + 34f * s, DungeonHero.shade(skin, 1.15f));
        circle(c, -64f * s, hy + 10f * s, 5f * s, 0xFF2A1010);
        circle(c, -42f * s, hy + 12f * s, 5f * s, 0xFF2A1010);
        ln.setColor(0xFFFFD34A);
        ln.setStrokeWidth(4f * s);
        c.drawCircle(-52f * s, hy + 30f * s, 9f * s, ln);
        // Horns
        line(c, -16f * s, hy - 30f * s, -40f * s, hy - 64f * s, 12f * s, 0xFFF0E6CC);
        line(c, -40f * s, hy - 64f * s, -30f * s, hy - 86f * s, 8f * s, 0xFFF0E6CC);
        line(c, 22f * s, hy - 32f * s, 44f * s, hy - 62f * s, 12f * s, 0xFFDCD0B4);
        line(c, 44f * s, hy - 62f * s, 34f * s, hy - 84f * s, 8f * s, 0xFFDCD0B4);
        oval(c, 26f * s, hy - 20f * s, 54f * s, hy - 4f * s, skinDark);
        // Eyes: angry, angrier, angriest. Crying when sulking.
        circle(c, -26f * s, hy - 10f * s, 8f * s, 0xFFFFFFFF);
        circle(c, -29f * s, hy - 9f * s, 4f * s, bossPhase == 2 ? 0xFFE8201A : 0xFF1A1010);
        line(c, -40f * s, hy - 26f * s - bossPhase * 2f * s, -12f * s, hy - 18f * s, 5f * s, 0xFF2A1010);
        if (sit) {
            for (int k = 0; k < 3; k++) {
                float ty = hy + (float) ((t * 80 + k * 30) % 90) * s * 0.5f;
                circle(c, -30f * s, ty, 4f * s, 0xFF6AC8FF);
            }
        }
        // Headband until phase 3.
        if (bossPhase < 2) {
            line(c, -44f * s, hy - 22f * s, 38f * s, hy - 26f * s, 9f * s, 0xFFE8433A);
            line(c, 38f * s, hy - 26f * s, 60f * s, hy - 10f * s + (float) Math.sin(t * 8) * 4f * s, 6f * s,
                    0xFFE8433A);
        }
        // Whistle on a lanyard
        line(c, -20f * s, -226f * s, -10f * s, -170f * s, 3f * s, 0xFFE8433A);
        line(c, 20f * s, -226f * s, -10f * s, -170f * s, 3f * s, 0xFFE8433A);
        rrect(c, -22f * s, -172f * s, 2f * s, -160f * s, 4f * s, 0xFFC8CCD8);
        // Near arm: the dumbbell arm. Wound up overhead while winding.
        boolean wind = winding && !dead;
        double wt = t - windAt;
        if (wind) {
            float k = clamp01((float) (wt / 0.6));
            float ax = -70f * s;
            float ay = -200f * s;
            float hx = -60f * s - 20f * s * k;
            float hyy = -300f * s - 70f * s * k + (float) Math.sin(t * 14) * 4f * s;
            line(c, ax, ay, -96f * s, -250f * s * k - 160f * s * (1 - k), 36f * s, skin);
            line(c, -96f * s, -250f * s * k - 160f * s * (1 - k), hx, hyy, 32f * s, skin);
            drawDumbbell(c, hx, hyy - 10f * s, s);
        } else if (sit) {
            line(c, -70f * s, -200f * s, -60f * s, hy + 10f * s, 34f * s, skin);
        } else {
            float punch = bossHurt > 0 ? -10f * s : 0f;
            line(c, -70f * s, -200f * s, -104f * s + punch, -150f * s, 36f * s, skin);
            line(c, -104f * s + punch, -150f * s, -86f * s + punch, -92f * s, 32f * s, skin);
            circle(c, -86f * s + punch, -88f * s, 20f * s, skin);
        }
        // The rodeo: ROWBERT on his shoulders, oar coming down on the drive.
        if (rodeo()) {
            // Turned to face the horns, so the oar comes down on his head. The ceiling is the HUD's,
            // moved into the boss's frame (his sway is a few degrees, so a translate is close enough).
            g.swing.poseLocal(g.hero, g.heroCeiling(x) - (groundY + bob));
            c.save();
            c.scale(-1f, 1f, 6f * s, 0f);
            g.hero.runner(c, 6f * s, -248f * s, 0.62f * s, 0f, 0f, g.phase, DungeonHero.ARMS_WEAPON, -0.1f, 0f, 0.9f,
                    g.runs > 0, t);
            c.restore();
        }
        if (dead) {
            for (int k = 0; k < 3; k++) {
                double a = t * 5 + k * 2.1;
                circle(c, (float) Math.cos(a) * 50f * s, hy - 40f * s + (float) Math.sin(a) * 14f * s, 7f * s,
                        0xFFFFE04A);
            }
        }
        c.restore();
    }

    private void drawDumbbell(Canvas c, float x, float y, float s) {
        line(c, x - 60f * s, y, x + 60f * s, y, 10f * s, 0xFF8A8A9A);
        rrect(c, x - 74f * s, y - 36f * s, x - 46f * s, y + 36f * s, 8f * s, 0xFF202028);
        rrect(c, x + 46f * s, y - 36f * s, x + 74f * s, y + 36f * s, 8f * s, 0xFF202028);
        g.bold(c, "500", x - 60f * s, y + 6f * s, 9f, 0xFFFFD34A, Paint.Align.CENTER);
    }

    private void drawThrow(Canvas c) {
        double ft = g.now - throwAt;
        if (throwAt < 0 || ft < 0 || ft > 1.6) {
            return;
        }
        float s = 1.3f * u;
        float sx = bossX - 120f * u;
        float sy = groundY - 480f * u;
        float tx = heroBase + (dodged ? 40f : 0f) * u;
        float ty = groundY - 40f * u;
        float x;
        float y;
        if (ft < 0.7) {
            float k = (float) (ft / 0.7);
            x = sx + (tx - sx) * k;
            y = sy + (ty - sy) * k - (float) Math.sin(k * Math.PI) * 160f * u;
        } else {
            x = tx;
            y = ty;
        }
        c.save();
        c.rotate((float) (ft * 400.0), x, y);
        drawDumbbell(c, x, y, s);
        c.restore();
    }

    private void drawAnvil(Canvas c) {
        double at = g.now - anvilAt;
        float k = clamp01((float) (at / 1.1));
        float y = 120f * u + (groundY - 330f * u - 120f * u) * k * k;
        if (at > 3) {
            return;
        }
        float x = bossX;
        rect(c, x - 90f * u, y - 70f * u, x + 90f * u, y - 40f * u, 0xFF2A2A34);
        rect(c, x - 50f * u, y - 40f * u, x + 50f * u, y, 0xFF2A2A34);
        rect(c, x - 70f * u, y, x + 70f * u, y + 20f * u, 0xFF2A2A34);
        g.bold(c, "COURTESY OF THE PRODUCERS", x, y - 80f * u, 12f, 0xFFFFD34A, Paint.Align.CENTER);
    }

    private void drawBossBar(Canvas c) {
        float bw = Math.min(w * 0.6f, 980f * u);
        float l = (w - bw) / 2f;
        float t = h - 62f * u;
        rrect(c, l - 14f * u, t - 36f * u, l + bw + 14f * u, h - 10f * u, 12f * u, 0xFF15101A);
        g.bold(c, "SWOLETAUR", l, t - 10f * u, 15f, 0xFFFF8A3A, Paint.Align.LEFT);
        g.label(c, "LV 99 PERSONAL TRAINER", l + 140f * u, t - 10f * u, 13f, 0xFFB8A8C8, Paint.Align.LEFT);
        float frac = dead ? 0f : Math.max(0f, hp / maxHp);
        chars.clear();
        if (dead) {
            chars.add("DEFEATED");
        } else {
            chars.addGrouped(Math.round(hp)).add(" / ").addGrouped(Math.round(maxHp));
        }
        g.text(c, chars, l + bw, t - 10f * u, 13f, dead ? 0xFF6AF08A : 0xFFE8E0F0, Paint.Align.RIGHT, true);
        rrect(c, l, t, l + bw, t + 22f * u, 8f * u, 0xFF2A1A22);
        if (frac > 0) {
            rrect(c, l, t, l + bw * frac, t + 22f * u, 8f * u, PHASE_SKIN[bossPhase] | 0xFF000000);
            rect(c, l + 6f * u, t + 4f * u, l + bw * frac - 6f * u, t + 8f * u, 0x44FFFFFF);
        }
        line(c, l + bw * 0.66f, t - 2f * u, l + bw * 0.66f, t + 24f * u, 3f * u, 0xFF15101A);
        line(c, l + bw * 0.33f, t - 2f * u, l + bw * 0.33f, t + 24f * u, 3f * u, 0xFF15101A);
    }
}

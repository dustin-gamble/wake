package com.codex.waterrowerdiagnostic;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;

/**
 * Floor 2, THE SLUDGEWAY: a brick sewer tunnel, and ROWBERT rowing a stolen claw-foot bathtub
 * through it - the erg literally becomes the oars. He sits facing the stern like a real sculler and
 * the pose is the stroke phase itself: compressed and reaching at the catch, laid back at the
 * finish, blades buried on the drive and feathered up on the recovery.
 *
 * <p>Grease eels chase the tub from behind and rear up off the stern; the blade at the end of each
 * drive slaps them away. DUFFEL rides the bow in a captain's hat and grabs floating barrels (loot).
 * A sewer gator turns up twice, a flush wave lifts the tub at 3:20, and the decision at half way is
 * the spillway (rapids, spray, a gold box) or the lazy glow-worm tunnel.
 */
final class DungeonSewer extends DungeonFloor {

    private static final float PPM = 70f;
    private static final float WALL_PARALLAX = 0.6f;
    private static final String[] WORDS = {"SMACK!", "SPLAT!", "SLAP!", "THWAP!", "SPLOSH!"};

    private final DungeonMobs mobs = new DungeonMobs();
    private float waterY;
    private float tubX;
    private double scroll;
    private double sec;
    private double nextSpawnAt;
    private int gators;
    private boolean gatorOut;
    private int kills;
    private float latchAccum;
    private double lastHurtLine = -100;
    private double lastHitLine = -100;
    private int wordIdx;
    private float bagMouth;
    private float bagLunge;
    private double flushAt = -100;
    private boolean flushDone;
    private int branch;
    private double branchAt = -100;
    private boolean goldTaken;
    private float tubPitch;
    private float tubLift;
    private float duckX;
    private boolean duckLive;
    private double nextDuckAt = 120;
    /** Visual only: how hard this stroke's oar flicks up out of the water (1 with an eel in reach). */
    private float flickAmt = 0.45f;

    private static final int BARRELS = 4;
    private final float[] barrelX = new float[BARRELS];
    private final int[] barrelTier = new int[BARRELS];
    private final boolean[] barrelLive = new boolean[BARRELS];
    private int barrelsSpawned;

    DungeonSewer(DungeonGame g) {
        super(g, 1);
    }

    @Override
    void onSize() {
        waterY = h * 0.70f;
        tubX = w * 0.40f;
    }

    @Override
    int backHeight() {
        return (int) (h * 0.70f + 24f * (h / 830f));
    }

    @Override
    float heroX() {
        return tubX;
    }

    @Override
    void enter(double at) {
        sec = at;
        scroll = 0;
        mobs.clear();
        nextSpawnAt = g.now + 7;
        gators = at > 260 ? 2 : at > 110 ? 1 : 0;
        gatorOut = false;
        kills = 0;
        flushDone = at > 205;
        branch = 0;
        goldTaken = false;
        duckLive = false;
        barrelsSpawned = 0;
        for (int i = 0; i < BARRELS; i++) {
            barrelLive[i] = false;
        }
    }

    // ---------------------------------------------------------------- backdrop

    @Override
    void paintBackdrop(Canvas bc, int bw, int bh) {
        float wy = waterY;
        bc.drawColor(0xFF1A1714);
        float top = 170f * u;
        gradient(bc, 0, top, bw, wy, 0xFF3A322A, 0xFF2A2620);
        // Bricks: mortar rows with staggered joints.
        float row = 24f * u;
        float brick = 56f * u;
        int r = 0;
        for (float y = top; y < wy - 70f * u; y += row, r++) {
            line(bc, 0, y, bw, y, 2f * u, 0xFF1E1A16);
            float off = (r % 2) * brick * 0.5f;
            for (float x = off; x < bw; x += brick) {
                line(bc, x, y, x, y + row, 2f * u, 0xFF1E1A16);
            }
            // A few bricks a shade off, so it isn't wallpaper.
            for (int k = 0; k < 4; k++) {
                float bx = hash(r * 31 + k) * bw;
                bx = bx - (bx - off) % brick;
                rect(bc, bx + 2f * u, y + 2f * u, bx + brick - 2f * u, y + row - 2f * u,
                        hash(r * 7 + k) < 0.5f ? 0x22000000 : 0x14FFE0C0);
            }
        }
        // Tunnel arches: dark recesses with a stone rim.
        for (int k = 0; k < 3; k++) {
            float ax = (k + 0.5f) / 3f * bw;
            float aw = 230f * u;
            float atop = top + 90f * u;
            p.setColor(0xFF6A5E50);
            rf.set(ax - aw / 2f - 16f * u, atop - 16f * u, ax + aw / 2f + 16f * u, atop + aw + 16f * u);
            bc.drawOval(rf, p);
            rect(bc, ax - aw / 2f - 16f * u, atop + aw / 2f, ax + aw / 2f + 16f * u, wy - 70f * u, 0xFF6A5E50);
            p.setColor(0xFF0C0A08);
            rf.set(ax - aw / 2f, atop, ax + aw / 2f, atop + aw);
            bc.drawOval(rf, p);
            rect(bc, ax - aw / 2f, atop + aw / 2f, ax + aw / 2f, wy - 70f * u, 0xFF0C0A08);
            // Something glows deep in one of them.
            if (k == 1) {
                circle(bc, ax - 20f * u, atop + aw * 0.62f, 5f * u, 0xFFFFE04A);
                circle(bc, ax + 4f * u, atop + aw * 0.62f, 5f * u, 0xFFFFE04A);
            }
        }
        // Pipes
        float py = top + 40f * u;
        rect(bc, 0, py, bw, py + 26f * u, 0xFF6A4A32);
        rect(bc, 0, py + 4f * u, bw, py + 9f * u, 0x33FFFFFF);
        for (float x = 60f * u; x < bw; x += 260f * u) {
            rect(bc, x, py - 4f * u, x + 22f * u, py + 30f * u, 0xFF4E3624);
        }
        for (int k = 0; k < 2; k++) {
            float vx = (k + 0.2f) / 2f * bw;
            rect(bc, vx, py + 26f * u, vx + 30f * u, wy - 110f * u, 0xFF5A4A3A);
            rrect(bc, vx - 12f * u, wy - 120f * u, vx + 42f * u, wy - 96f * u, 6f * u, 0xFF4A3A2C);
            // Slime streak down the wall into the water
            rect(bc, vx + 6f * u, wy - 96f * u, vx + 24f * u, wy, 0x995FBF4A);
        }
        // The glowing pipe: art or radiation, same budget.
        float gx = bw * 0.78f;
        Fx.glow(bc, gx + 60f * u, py + 120f * u, 130f * u, 0x5566FF66);
        rrect(bc, gx, py + 100f * u, gx + 120f * u, py + 140f * u, 18f * u, 0xFF8CFF7A);
        // Lamps in cages with warm pools of light
        for (int k = 0; k < 3; k++) {
            float lx = (k + 0.15f) / 3f * bw;
            float ly = top + 70f * u;
            Fx.glow(bc, lx, ly + 10f * u, 150f * u, 0x55FFB060);
            line(bc, lx, py + 26f * u, lx, ly - 12f * u, 3f * u, 0xFF2A2420);
            circle(bc, lx, ly, 13f * u, 0xFFFFD890);
            line(bc, lx - 14f * u, ly, lx + 14f * u, ly, 2f * u, 0xFF2A2420);
            line(bc, lx, ly - 14f * u, lx, ly + 14f * u, 2f * u, 0xFF2A2420);
        }
        // Graffiti
        Paint tp = new Paint(Paint.ANTI_ALIAS_FLAG);
        tp.setFakeBoldText(true);
        tp.setTextSize(30f * u);
        tp.setColor(0x99E8433A);
        tp.setTextSkewX(-0.2f);
        bc.drawText("TURN BACK", bw * 0.36f, top + 170f * u, tp);
        tp.setColor(0x88FFD34A);
        tp.setTextSize(22f * u);
        bc.drawText("UP IS NOT AN OPTION", bw * 0.62f, top + 230f * u, tp);
        tp.setColor(0x887CFFE0);
        bc.drawText("ROWER 213 WAS HERE", bw * 0.04f, top + 300f * u, tp);
        // Walkway ledge, and slime down to the water.
        float ledge = wy - 70f * u;
        rect(bc, 0, ledge, bw, ledge + 18f * u, 0xFF7A6E5E);
        rect(bc, 0, ledge + 18f * u, bw, ledge + 24f * u, 0xFF2A241E);
        gradient(bc, 0, ledge + 24f * u, bw, wy + 24f * u, 0xFF2E3A26, 0xFF22301E);
        for (int i = 0; i < 26; i++) {
            float sx = hash(i * 19 + 4) * bw;
            float len = (10f + hash(i * 7 + 1) * 30f) * u;
            line(bc, sx, ledge + 24f * u, sx, ledge + 24f * u + len, 5f * u, 0xFF4F7A36);
        }
    }

    // ---------------------------------------------------------------- world

    /** The tub is drawn at 1.25x around (tubX, waterY), so its ends sit here on screen. */
    private float sternX() {
        return tubX - 200f * u;
    }

    private float bowX() {
        return tubX + 200f * u;
    }

    private boolean rapids() {
        return branch == 1 && sec - branchAt < 28;
    }

    private boolean lazy() {
        return branch == 2 && sec - branchAt < 30;
    }

    @Override
    void step(float dt, double now) {
        sec = now;
        if (w == 0) {
            return;
        }
        float speed = g.speed;
        boolean flush = g.now - flushAt < 7;
        float mult = rapids() ? 1.6f : flush ? 1.4f : 1f;
        float pxs = speed * PPM * u * mult;
        scroll += pxs * dt;
        bagMouth = Math.max(0f, bagMouth - dt * 1.4f);
        bagLunge = Math.max(0f, bagLunge - dt * 3f);

        // Tub attitude: rocks with the stroke, pitches over the spillway, rides the flush.
        float rock = (g.phase - 0.5f) * 3f;
        double ra = sec - branchAt;
        float targetPitch = rock;
        float targetLift = 0;
        if (branch == 1 && ra < 1.4) {
            targetPitch = ra < 0.9 ? 14f : -6f;
            targetLift = ra < 0.9 ? 40f * u * (float) (ra / 0.9) : 0f;
        } else if (rapids()) {
            targetPitch = rock + (float) Math.sin(g.now * 5.3) * 6f;
            targetLift = (float) Math.sin(g.now * 3.1) * 8f * u;
        }
        if (flush) {
            targetLift -= 30f * u * (float) Math.sin(Math.min(Math.PI, (g.now - flushAt) / 7 * Math.PI));
            targetPitch -= 4f;
        }
        tubPitch += (targetPitch - tubPitch) * Math.min(1f, dt * 6f);
        tubLift += (targetLift - tubLift) * Math.min(1f, dt * 5f);

        double left = DungeonGame.DURATION[index] - sec;
        boolean onFloor = g.floor == this && g.isPlaying();
        if (onFloor && sec >= 9 && g.now >= nextSpawnAt && mobs.count() < 3 && !gatorOut && left > 14) {
            mobs.spawn(0, sternX() + 120f * u, 0.55f);
            double interval = 3.6 + Math.random() * 1.8;
            if (lazy()) {
                interval *= 1.9;
            } else if (rapids()) {
                interval *= 0.7;
            }
            nextSpawnAt = g.now + interval / g.ngScale();
        }
        if (onFloor && !gatorOut && ((gators == 0 && sec > 110) || (gators == 1 && sec > 262))) {
            gators++;
            gatorOut = true;
            mobs.spawn(1, sternX() + 160f * u, 2.2f * g.ngScale());
            g.say(DungeonLines.EV_A, 3);
            g.alert("SEWER GATOR!", "he's just a hater - keep rowing, keep slapping", 4.5, 0xFF8BD06A);
        }
        mobs.step(dt, 0f, 0f, 180f * u, 70f * u, 95f * u, 3.4f / g.ngScale(), 1900f * u, w, h);

        int latched = mobs.latched();
        if (latched > 0) {
            latchAccum += dt * 4f * latched;
            if (latchAccum >= 12f) {
                latchAccum -= 12f;
                g.addFans(-12, sternX(), waterY - 160f * u);
            }
            if (g.now - lastHurtLine > 18) {
                lastHurtLine = g.now;
                g.say(DungeonLines.HURT, 2);
                g.achieve(DungeonLines.ACH_LATCHED, DungeonGame.NO_NUM);
            }
        }

        // Barrels: three drift in over the floor, and a gold one at the bottom of the rapids.
        if (onFloor && barrelsSpawned < 3 && sec > 40 + barrelsSpawned * 85) {
            spawnBarrel(barrelsSpawned == 2 ? 1 : 0);
            barrelsSpawned++;
            g.say(DungeonLines.EV_B, 2);
        }
        if (branch == 1 && !goldTaken && ra > 22) {
            goldTaken = true;
            spawnBarrel(2);
        }
        float bowX = bowX();
        for (int i = 0; i < BARRELS; i++) {
            if (!barrelLive[i]) {
                continue;
            }
            barrelX[i] -= pxs * dt + 20f * u * dt;
            if (barrelX[i] < bowX + 40f * u) {
                barrelLive[i] = false;
                bagMouth = 1f;
                bagLunge = 1f;
                g.loot(barrelTier[i]);
                g.addFans(200 + 300 * barrelTier[i], bowX, waterY - 200f * u);
                g.parts.burst(bowX + 30f * u, waterY - 20f * u, 14, 380f * u, 0.8f, 6f * u, 0xFF9AC8B0, true);
            }
        }

        // The flush wave.
        if (onFloor && !flushDone && sec > 205) {
            flushDone = true;
            flushAt = g.now;
            g.say(DungeonLines.EV_D, 3);
            g.shake.kick(10f * u);
            g.addFans(500, tubX, waterY - 260f * u);
        }
        if (flush && Math.random() < dt * 30) {
            g.parts.spawn(sternX() - (float) Math.random() * 200f * u, waterY - 10f * u,
                    -200f * u * (float) Math.random(), -300f * u - (float) Math.random() * 300f * u, 0.9f,
                    (4f + (float) Math.random() * 6f) * u, 0xCCB8E0C8, true);
        }
        if (rapids() && Math.random() < dt * 20) {
            g.parts.spawn(tubX + ((float) Math.random() - 0.3f) * 300f * u, waterY - 6f * u,
                    ((float) Math.random() - 0.7f) * 300f * u, -250f * u - (float) Math.random() * 250f * u, 0.8f,
                    (3f + (float) Math.random() * 6f) * u, 0xDDEFFFF6, true);
        }

        // A rubber duck overtakes when the rower is coasting along.
        if (!duckLive && onFloor && sec > nextDuckAt && (g.effort < 0.9f || sec > nextDuckAt + 60)) {
            duckLive = true;
            duckX = -60f * u;
            nextDuckAt = sec + 140;
        }
        if (duckLive) {
            duckX += Math.max(40f * u, 150f * u - pxs * 0.2f) * dt;
            if (duckX > w + 80f * u) {
                duckLive = false;
            }
        }
    }

    private void spawnBarrel(int tier) {
        for (int i = 0; i < BARRELS; i++) {
            if (!barrelLive[i]) {
                barrelLive[i] = true;
                barrelX[i] = w + 80f * u;
                barrelTier[i] = tier;
                return;
            }
        }
    }

    @Override
    void onSwing(float power) {
        if (w == 0) {
            return;
        }
        int gator = -1;
        for (int i = 0; i < DungeonMobs.MAX; i++) {
            if (mobs.type[i] == 1 && mobs.state[i] != DungeonMobs.NONE && mobs.state[i] != DungeonMobs.FLY) {
                gator = i;
            }
        }
        int hits = mobs.hit(0f, -60f * u, 300f * u, power, power);
        if (hits == 0) {
            return;
        }
        boolean crit = power >= 1.15f;
        float sx = sternX();
        // Visual only: the flicked blade lands on the eel's head, and it leaves by the stroke's power.
        g.swing.fling(mobs, u);
        g.swing.impact(sx - mobs.lastHitX + 40f * u, waterY - 132f * u);
        if (mobs.lastHitWounded) {
            g.fly("WHACK!", DungeonGame.NO_NUM, sx - mobs.lastHitX, waterY - 200f * u, 0xFFFFFFFF, 26f);
            g.shake.kick(6f * u);
            g.countHit();
            splash(sx - mobs.lastHitX, 12);
        }
        int k = mobs.lastKills;
        if (k > 0) {
            kills += k;
            for (int n = 0; n < k; n++) {
                g.countHit();
            }
            float kx = sx - mobs.lastKillX;
            g.addFans(Math.round(75f * power * (crit ? 2f : 1f)) * k, kx, waterY - 250f * u);
            g.fly(crit ? "CRIT!" : WORDS[wordIdx++ % WORDS.length], DungeonGame.NO_NUM, kx, waterY - 180f * u,
                    crit ? 0xFFFF6A5A : 0xFFFFFFFF, crit ? 34f : 28f);
            splash(kx, 20);
            g.shake.kick((crit ? 11f : 6f) * u);
            if (crit) {
                g.hitStop(0.07f);
            }
            g.achieve(DungeonLines.ACH_EEL, DungeonGame.NO_NUM);
            if (kills % 6 == 0 && g.now - lastHitLine > 25) {
                lastHitLine = g.now;
                g.say(DungeonLines.HIT, 1);
            }
        }
        if (gator >= 0 && mobs.state[gator] == DungeonMobs.FLY) {
            gatorOut = false;
            g.say(DungeonLines.EV_C, 4);
            g.achieve(DungeonLines.ACH_GATOR, DungeonGame.NO_NUM);
            g.addFans(900, sx - mobs.x[gator], waterY - 300f * u);
            g.loot(0);
            g.clearAlert();
            g.hitStop(0.12f);
            g.shake.kick(16f * u);
        }
    }

    private void splash(float x, int n) {
        g.parts.burst(x, waterY - 4f * u, n, 460f * u, 0.8f, 6f * u, 0xDDCFEFE0, true);
    }

    @Override
    void onCatch() {
        // The blade enters the water at the bow side of the oarlock.
        if (w > 0) {
            float bx = tubX + 175f * u;
            g.parts.burst(bx, waterY - 2f * u, 6, 200f * u, 0.5f, 5f * u, 0xCCDFF5EA, true);
        }
        // An eel in reach gets the full flick; otherwise the blade just snaps out with a spray.
        flickAmt = DungeonSwing.threat(mobs, 0f, -60f * u, 300f * u) ? 1f : 0.45f;
    }

    // ---------------------------------------------------------------- decision

    @Override
    double decisionAt() {
        return 0.5;
    }

    @Override
    String decisionTitle() {
        return "A SPILLWAY AHEAD!";
    }

    @Override
    String boldLabel() {
        return "SHOOT THE RAPIDS";
    }

    @Override
    String boldHint() {
        return "spray  ·  speed  ·  a gold box at the bottom";
    }

    @Override
    String safeLabel() {
        return "THE LAZY TUNNEL";
    }

    @Override
    String safeHint() {
        return "glow-worms  ·  calm  ·  fewer eels";
    }

    @Override
    void onDecision(boolean bold) {
        branch = bold ? 1 : 2;
        branchAt = sec;
        if (bold) {
            g.achieve(DungeonLines.ACH_RAPIDS, DungeonGame.NO_NUM);
            g.shake.kick(14f * u);
            splash(tubX, 30);
        }
    }

    // ---------------------------------------------------------------- draw

    @Override
    void draw(Canvas c) {
        if (back == null) {
            return;
        }
        float wall = (float) (scroll * WALL_PARALLAX);
        tile(c, back, wall, 0);
        if (lazy()) {
            drawGlowworms(c, wall);
        }
        drawRats(c, wall);
        double left = DungeonGame.DURATION[index] - sec;
        if (left < 22) {
            drawLadder(c, tubX + 220f * u + (float) left * 48f * u);
        }
        drawWater(c);
        drawDuck(c);
        for (int i = 0; i < BARRELS; i++) {
            if (barrelLive[i]) {
                drawBarrel(c, barrelX[i], barrelTier[i]);
            }
        }
        float sx = sternX();
        for (int i = 0; i < DungeonMobs.MAX; i++) {
            if (mobs.state[i] != DungeonMobs.NONE) {
                drawEel(c, i, sx - mobs.x[i]);
            }
        }
        drawTubAndRower(c);
        drawFrontWater(c);
        drawPillars(c);
    }

    private void drawTubAndRower(Canvas c) {
        float s = u;
        float rim = waterY - 46f * u;
        float hipY = rim + 22f * u;
        float base = tubX - 10f * u;
        c.save();
        c.translate(0, -tubLift + (float) Math.sin(g.now * 1.7) * 3f * u);
        c.rotate(tubPitch, tubX, waterY);
        c.scale(1.25f, 1.25f, tubX, waterY);
        DungeonHero hero = g.hero;
        // The swing, seated: a hard finish and the hands slammed into the lap flick the blade up out
        // of the water and over the stern, where the eels are. Driven by DungeonSwing's strike, so the
        // blade arrives as the hit lands.
        float slap = g.swing.slap() * flickAmt;
        hero.rowerBody(c, base, hipY, s, Math.max(g.phase, slap), g.now);
        float lift = Math.max((1f - g.driveBlend) * 40f * u, slap * 57f * u);
        float pivotX = base - 30f * u;
        float pivotY = rim + 2f * u;
        float hx = hero.handX - slap * 16f * u;
        float hy = hero.handY + lift;
        // Far oar first (behind the tub), then the tub, then the near oar over the rim.
        hero.rowOar(c, hx + 10f * u, hy - 6f * u, pivotX + 18f * u, pivotY - 10f * u, s, false, 2.2f);
        hero.rowerArm(c, s, hx + 10f * u, hy - 6f * u, false);
        drawTub(c, rim);
        hero.rowOar(c, hx, hy, pivotX, pivotY, s, true, 2.2f);
        hero.rowerArm(c, s, hx, hy, true);
        float flickX = hero.bladeX;
        float flickY = hero.bladeY;
        float bowX = tubX + 150f * u + bagLunge * 40f * u;
        g.hero.duffel(c, bowX - 30f * u, rim + 2f * u, 0.95f * u, Math.max(bagMouth, bagLunge), 0f, true, true, g.now);
        c.restore();
        if (slap > 0.25f && g.swing.striking()) {
            // Water flung off the blade as it whips up: a spray arc that traces the flick. The blade
            // is mapped out of the tub's transform (lift, pitch, then the 1.25 scale) by hand.
            float sxl = tubX + (flickX - tubX) * 1.25f;
            float syl = waterY + (flickY - waterY) * 1.25f;
            double pr = Math.toRadians(tubPitch);
            float cs = (float) Math.cos(pr);
            float sn = (float) Math.sin(pr);
            float dx = sxl - tubX;
            float dy = syl - waterY;
            float bx = tubX + dx * cs - dy * sn;
            float by = waterY + dx * sn + dy * cs - tubLift + (float) Math.sin(g.now * 1.7) * 3f * u;
            for (int k = 0; k < 2; k++) {
                g.parts.spawn(bx, by, (-160f - (float) Math.random() * 260f) * u, (-260f - (float) Math.random() * 220f) * u,
                        0.55f, (4f + (float) Math.random() * 4f) * u, 0xDDDFF5EA, true);
            }
        }
    }

    private void drawTub(Canvas c, float rim) {
        float l = tubX - 165f * u;
        float r = tubX + 165f * u;
        float bottom = waterY + 50f * u;
        // Claw feet, kicking.
        float kick = (float) Math.sin(g.now * 9) * 10f * u;
        line(c, l + 40f * u, bottom - 10f * u, l + 20f * u + kick, bottom + 26f * u, 10f * u, 0xFFD8B04A);
        line(c, r - 40f * u, bottom - 10f * u, r - 20f * u - kick, bottom + 26f * u, 10f * u, 0xFFD8B04A);
        // Body: white enamel with a rounded underside.
        rrect(c, l, rim, r, bottom, 60f * u, 0xFFF2F2EE);
        rect(c, l, rim, r, rim + 40f * u, 0xFFF2F2EE);
        rect(c, l + 10f * u, rim + 18f * u, r - 10f * u, rim + 26f * u, 0xFFD6D8DA);
        // Rim
        rrect(c, l - 10f * u, rim - 8f * u, r + 10f * u, rim + 8f * u, 8f * u, 0xFFFFFFFF);
        // Faucet at the bow end
        line(c, r - 14f * u, rim - 6f * u, r - 14f * u, rim - 40f * u, 9f * u, 0xFFB8C2CC);
        line(c, r - 14f * u, rim - 40f * u, r + 12f * u, rim - 40f * u, 9f * u, 0xFFB8C2CC);
        circle(c, r - 14f * u, rim - 46f * u, 7f * u, 0xFFE8433A);
        // Name painted on the side, as boats have.
        g.bold(c, "S.S. STOLEN", tubX, rim + 70f * u, 14f, 0xFF4A6A9A, Paint.Align.CENTER);
    }

    private void drawWater(Canvas c) {
        boolean fast = rapids();
        rect(c, 0, waterY, w, h, fast ? 0xFF2A5048 : lazy() ? 0xFF14261E : 0xFF1F3B30);
        rect(c, 0, waterY, w, waterY + 4f * u, fast ? 0xFFB8E8D8 : 0xFF5C8A70);
        // Ripples stream past at the tub's speed.
        float gap = 120f * u;
        for (int row = 0; row < 5; row++) {
            float y = waterY + 22f * u + row * (h - waterY - 30f * u) / 5f;
            float sp = 0.8f + row * 0.12f;
            float off = (float) ((scroll * sp + row * 47f * u) % gap);
            int col = fast ? 0x88FFFFFF : 0x334FA080;
            for (float x = -off; x < w; x += gap) {
                line(c, x, y, x + (30f + row * 6f) * u, y, (2f + row * 0.6f) * u, col);
            }
        }
        // Lamp reflections, broken by the ripples.
        float wall = (float) (scroll * WALL_PARALLAX);
        float tileOff = ((wall % w) + w) % w;
        for (int k = 0; k < 6; k++) {
            float lx = ((k % 3) + 0.15f) / 3f * w - tileOff + (k / 3) * w;
            if (lx < -40f * u || lx > w + 40f * u) {
                continue;
            }
            for (int j = 0; j < 4; j++) {
                float jy = waterY + 16f * u + j * 22f * u;
                float wob = (float) Math.sin(g.now * 3 + j + k) * 8f * u;
                line(c, lx - 16f * u + wob, jy, lx + 16f * u + wob, jy, 5f * u, 0x55FFC070);
            }
        }
        // The wake behind the tub.
        float sx = sternX();
        float wk = Math.min(1f, g.speed / 3.5f);
        for (int j = 0; j < 4; j++) {
            float len = (60f + j * 50f) * u * wk;
            line(c, sx - 10f * u - j * 40f * u, waterY + 6f * u + j * 7f * u, sx - 10f * u - j * 40f * u - len,
                    waterY + 10f * u + j * 9f * u, 4f * u, 0x66DFF5EA);
        }
    }

    private void drawFrontWater(Canvas c) {
        // A translucent band over the waterline sinks the tub's belly and the eels' tails.
        rect(c, 0, waterY + 8f * u, w, waterY + 64f * u, rapids() ? 0x882A5048 : 0x991F3B30);
        line(c, 0, waterY + 8f * u, w, waterY + 8f * u, 3f * u, 0x664FA080);
    }

    private void drawEel(Canvas c, int i, float x) {
        int st = mobs.state[i];
        float t = mobs.t[i];
        boolean gator = mobs.type[i] == 1;
        float s = u * (0.9f + mobs.seed[i] * 0.2f);
        if (st == DungeonMobs.FLY) {
            g.swing.streaks(c, x, waterY + mobs.y[i] - 60f * s, -mobs.vx[i], mobs.vy[i], mobs.t[i]);
        }
        c.save();
        if (st == DungeonMobs.FLY) {
            c.translate(x, waterY + mobs.y[i] - 60f * s);
            c.rotate(-mobs.rot[i]);
            c.translate(0, 60f * s);
        } else {
            c.translate(x, waterY);
            if (mobs.hurt[i] > 0) {
                // Rocked back away from the tub by a hit that did not finish it.
                c.rotate(-28f * mobs.hurt[i] / 0.35f);
            }
        }
        if (gator) {
            drawGator(c, i, s * 1.35f, st, t);
            c.restore();
            return;
        }
        // Rear height: low while swimming in, high and swaying while it taunts.
        float rear = st == DungeonMobs.WALK ? 40f : st == DungeonMobs.HOLD ? 130f + (float) Math.sin(t * 5) * 14f
                : st == DungeonMobs.LATCH ? 90f : 110f;
        int body = mobs.hurt[i] > 0 ? 0xFFFFFFFF : 0xFF5A6A30;
        int belly = 0xFFB8B06A;
        // Body: a chain of circles rising out of the water, curving toward the tub (right).
        float prevX = 0;
        float prevY = 0;
        for (int k = 0; k < 8; k++) {
            float f = k / 7f;
            float bx = -40f * s + f * 70f * s + (float) Math.sin(t * 6 + k * 0.7f) * 10f * s * (1 - f);
            float by = -f * rear * s + (1 - f) * 20f * s;
            float rad = (20f - f * 6f) * s;
            circle(c, bx, by, rad, body);
            if (k > 0) {
                line(c, prevX + 4f * s, prevY, bx + 4f * s, by, 6f * s, belly);
            }
            prevX = bx;
            prevY = by;
        }
        // Head
        float hx = prevX + 16f * s;
        float hy = prevY - 6f * s;
        oval(c, hx - 26f * s, hy - 16f * s, hx + 22f * s, hy + 16f * s, body);
        float jaw = st == DungeonMobs.LATCH ? Math.abs((float) Math.sin(t * 14)) * 10f * s
                : st == DungeonMobs.HOLD ? 6f * s : 2f * s;
        oval(c, hx - 18f * s, hy + 4f * s, hx + 26f * s, hy + 14f * s + jaw, 0xFF3A2020);
        rect(c, hx + 4f * s, hy + 4f * s, hx + 8f * s, hy + 10f * s, 0xFFFFFFFF);
        rect(c, hx + 14f * s, hy + 4f * s, hx + 18f * s, hy + 10f * s, 0xFFFFFFFF);
        circle(c, hx - 4f * s, hy - 10f * s, 9f * s, 0xFFFFF4C0);
        circle(c, hx, hy - 10f * s, 4.5f * s, 0xFF101010);
        // Grease sheen
        line(c, hx - 16f * s, hy - 4f * s, hx - 4f * s, hy - 12f * s, 3f * s, 0x88FFFFFF);
        c.restore();
    }

    private void drawGator(Canvas c, int i, float s, int st, float t) {
        float rear = st == DungeonMobs.HOLD ? 40f : 10f;
        int skin = mobs.hurt[i] > 0 ? 0xFFFFFFFF : 0xFF3E6A3A;
        float bob = (float) Math.sin(t * 2.4) * 4f * s;
        c.translate(0, bob - rear * s);
        // Long snout pointing at the tub
        rrect(c, -90f * s, -30f * s, 40f * s, 24f * s, 20f * s, skin);
        rrect(c, 0, -14f * s, 120f * s, 20f * s, 12f * s, skin);
        float jaw = st == DungeonMobs.HOLD ? (0.5f + 0.5f * (float) Math.sin(t * 6)) * 18f * s
                : st == DungeonMobs.LATCH ? Math.abs((float) Math.sin(t * 12)) * 22f * s : 4f * s;
        rrect(c, 4f * s, 12f * s, 118f * s, 26f * s + jaw, 10f * s, 0xFF2E4E2A);
        for (int k = 0; k < 6; k++) {
            float tx = 20f * s + k * 16f * s;
            rect(c, tx, 14f * s, tx + 5f * s, 22f * s, 0xFFFFFFFF);
        }
        // Ridges
        for (int k = 0; k < 5; k++) {
            circle(c, -76f * s + k * 22f * s, -30f * s, 8f * s, 0xFF2E5A2A);
        }
        // Eye and the hat (a different hat each time)
        circle(c, 10f * s, -26f * s, 12f * s, skin);
        circle(c, 13f * s, -28f * s, 7f * s, 0xFFFFE04A);
        rect(c, 12f * s, -34f * s, 15f * s, -22f * s, 0xFF101010);
        if (gators <= 1) {
            rect(c, -12f * s, -46f * s, 30f * s, -38f * s, 0xFF1A1A1A);
            rect(c, -4f * s, -70f * s, 22f * s, -40f * s, 0xFF1A1A1A);
        } else {
            oval(c, -16f * s, -48f * s, 34f * s, -34f * s, 0xFFE8433A);
            rect(c, 30f * s, -40f * s, 48f * s, -36f * s, 0xFFE8433A);
        }
        int hp = Math.max(0, (int) Math.ceil(mobs.hp[i] / mobs.maxHp[i] * 3f));
        for (int k = 0; k < 3; k++) {
            rect(c, -40f * s + k * 24f * s, -96f * s, -22f * s + k * 24f * s, -86f * s,
                    k < hp ? 0xFFFF6A5A : 0xFF3A3040);
        }
    }

    private void drawBarrel(Canvas c, float x, int tier) {
        float y = waterY - 6f * u + (float) Math.sin(g.now * 2 + x * 0.01f) * 5f * u;
        int col = tier == 2 ? 0xFFFFD34A : tier == 1 ? 0xFFC9D3E0 : 0xFF8A5A32;
        if (tier > 0) {
            Fx.glow(c, x, y - 30f * u, 90f * u, tier == 2 ? 0x66FFD34A : 0x55C9D3E0);
        }
        rrect(c, x - 36f * u, y - 70f * u, x + 36f * u, y + 20f * u, 14f * u, col);
        rect(c, x - 36f * u, y - 52f * u, x + 36f * u, y - 44f * u, 0xFF3A3028);
        rect(c, x - 36f * u, y - 4f * u, x + 36f * u, y + 4f * u, 0xFF3A3028);
        g.bold(c, "?", x, y - 14f * u, 20f, 0xFF1A1A22, Paint.Align.CENTER);
    }

    private void drawDuck(Canvas c) {
        if (!duckLive) {
            return;
        }
        float x = duckX;
        float y = waterY + 2f * u + (float) Math.sin(g.now * 3) * 3f * u;
        oval(c, x - 26f * u, y - 26f * u, x + 26f * u, y + 6f * u, 0xFFFFD84A);
        circle(c, x + 16f * u, y - 36f * u, 15f * u, 0xFFFFD84A);
        oval(c, x + 26f * u, y - 38f * u, x + 44f * u, y - 30f * u, 0xFFFF8A3A);
        circle(c, x + 20f * u, y - 40f * u, 3f * u, 0xFF101010);
    }

    private void drawRats(Canvas c, float wall) {
        // Rats on the ledge, betting on you. They live on the wall, so they scroll with it.
        float ledge = waterY - 70f * u;
        float period = w / 3f;
        float off = ((wall % period) + period) % period;
        int base = (int) Math.floor(wall / period);
        for (int k = 0; k < 4; k++) {
            float x = k * period - off + period * 0.62f;
            if (x < -60f * u || x > w + 60f * u) {
                continue;
            }
            int id = base + k;
            if (hash(id * 13 + 7) < 0.35f) {
                continue;
            }
            float hopY = Math.abs((float) Math.sin(g.now * 6 + id)) * (g.effort > 1.05f ? 10f : 2f) * u;
            float y = ledge - hopY;
            oval(c, x - 22f * u, y - 22f * u, x + 18f * u, y, 0xFF6E6A70);
            circle(c, x + 18f * u, y - 16f * u, 11f * u, 0xFF6E6A70);
            circle(c, x + 14f * u, y - 28f * u, 6f * u, 0xFFD89AA0);
            circle(c, x + 24f * u, y - 18f * u, 2.5f * u, 0xFF101010);
            line(c, x - 22f * u, y - 6f * u, x - 44f * u, y - 16f * u, 3f * u, 0xFFD89AA0);
            // A tiny betting slip held up high when you're doing well.
            if (hash(id * 3) < 0.5f) {
                line(c, x + 4f * u, y - 18f * u, x + 4f * u, y - 46f * u, 2.5f * u, 0xFF6E6A70);
                rect(c, x - 10f * u, y - 66f * u, x + 18f * u, y - 46f * u, 0xFFF4F1EA);
                rect(c, x - 6f * u, y - 60f * u, x + 14f * u, y - 57f * u, 0xFF2A2A2A);
            }
        }
    }

    private void drawGlowworms(Canvas c, float wall) {
        float period = w;
        float off = ((wall % period) + period) % period;
        for (int k = 0; k < 22; k++) {
            float x = hash(k * 11 + 3) * period - off;
            if (x < 0) {
                x += period;
            }
            float y = 200f * u + hash(k * 17 + 5) * 220f * u;
            float tw = 0.6f + 0.4f * (float) Math.sin(g.now * 2 + k);
            Fx.glow(c, x, y, 26f * u * tw, 0x8866FFD8);
            circle(c, x, y, 3f * u, 0xFFCCFFF0);
            line(c, x, y, x, y + (20f + hash(k) * 40f) * u, 1.5f * u, 0x6688FFE0);
        }
    }

    private void drawLadder(Canvas c, float x) {
        if (x > w + 60f * u) {
            return;
        }
        float top = 190f * u;
        float dock = waterY - 8f * u;
        rect(c, x - 30f * u, dock - 14f * u, x + 260f * u, dock + 10f * u, 0xFF7A5A3A);
        line(c, x + 20f * u, top, x + 20f * u, dock, 8f * u, 0xFFB8B0A0);
        line(c, x + 90f * u, top, x + 90f * u, dock, 8f * u, 0xFFB8B0A0);
        for (float y = top + 20f * u; y < dock; y += 40f * u) {
            line(c, x + 20f * u, y, x + 90f * u, y, 6f * u, 0xFFB8B0A0);
        }
        Fx.glow(c, x + 55f * u, top + 30f * u, 100f * u, 0x6644FF66);
        rrect(c, x + 110f * u, top + 40f * u, x + 250f * u, top + 86f * u, 6f * u, 0xFF1C3A22);
        g.bold(c, "LADDER ↓", x + 180f * u, top + 72f * u, 17f, 0xFF6AFF7A, Paint.Align.CENTER);
    }

    private Bitmap pillar;

    @Override
    void buildExtra() {
        // One foreground pillar, baked: brick courses, a capital and a base, the near edge lit by
        // the lamps and the far edge in shadow, a slime streak - so it reads as masonry passing
        // close to the camera, never as a black slab.
        float pw = 76f * u;
        float top = 150f * u;
        int bh = Math.max(1, Math.round(h - top));
        int bw = Math.max(1, Math.round(pw + 28f * u));
        pillar = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888);
        Canvas pc = new Canvas(pillar);
        float l = 14f * u;
        float r = l + pw;
        rect(pc, l, 0, r, bh, 0xFF4A3A2C);
        float course = 26f * u;
        int row = 0;
        for (float y = 34f * u; y < bh - 40f * u; y += course, row++) {
            float off = (row & 1) == 0 ? 0 : pw * 0.25f;
            for (float x = l - off; x < r; x += pw * 0.5f) {
                float x0 = Math.max(l, x + 2f * u);
                float x1 = Math.min(r, x + pw * 0.5f - 2f * u);
                if (x1 > x0) {
                    float v = 0.82f + hash(row * 13 + (int) (x / u)) * 0.3f;
                    rect(pc, x0, y + 2f * u, x1, y + course - 2f * u, DungeonHero.shade(0xFF6E5440, v));
                }
            }
        }
        // Lit edge on the lamp side, shadow on the other.
        rect(pc, r - 12f * u, 0, r, bh, 0x55FFC870);
        rect(pc, l, 0, l + 14f * u, bh, 0x66000000);
        // Slime streak from a crack.
        rect(pc, l + pw * 0.38f, bh * 0.30f, l + pw * 0.38f + 8f * u, bh * 0.62f, 0x886FD6A0);
        circle(pc, l + pw * 0.38f + 4f * u, bh * 0.62f, 6f * u, 0x886FD6A0);
        // Capital and base, wider than the shaft.
        rect(pc, 0, 0, bw, 34f * u, 0xFF5A4636);
        rect(pc, 0, 26f * u, bw, 34f * u, 0xFF3A2C20);
        rect(pc, bw - 10f * u, 0, bw, 34f * u, 0x55FFC870);
        rect(pc, 0, bh - 40f * u, bw, bh, 0xFF5A4636);
        rect(pc, 0, bh - 40f * u, bw, bh - 32f * u, 0xFF6E5A46);
    }

    @Override
    void releaseExtra() {
        if (pillar != null) {
            pillar.recycle();
            pillar = null;
        }
    }

    private void drawPillars(Canvas c) {
        // One foreground pillar now and then, passing faster than the wall: depth for one bitmap.
        if (pillar == null) {
            return;
        }
        float period = w * 2.2f;
        float off = (float) ((scroll * 1.35) % period);
        float x = period * 0.9f - off;
        if (x < -pillar.getWidth() || x > w) {
            return;
        }
        c.drawBitmap(pillar, x, 150f * u, bmp);
    }
}

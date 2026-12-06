package com.codex.waterrowerdiagnostic;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;

/**
 * The cast of FLOORFALL, drawn from primitives: ROWBERT the contestant (with an oar for a weapon),
 * DUFFEL his gym bag (a mimic now, with teeth), and HOSTILE, the host, an old television with
 * opinions.
 *
 * <p>Every limb is a round-capped thick line, so a whole hero is about two dozen draws and no
 * paths. Everything is driven by arguments - stride from distance, swing from
 * {@link GameView#strokePhase()} - so the hero moves with the rower and nothing here keeps time.
 */
final class DungeonHero {

    static final int ARMS_OAR = 0;
    static final int ARMS_PUMP = 1;
    static final int ARMS_POSE = 2;
    /**
     * Both hands on the oar, swung as a weapon at {@link #weaponAngle} - set from {@link DungeonSwing}
     * just before the draw. Also reads the kick and the HUD ceiling from the fields below.
     */
    static final int ARMS_WEAPON = 3;

    static final int SKIN = 0xFFE7B48C;
    static final int SKIN_DARK = 0xFFC08D69;
    static final int HAIR = 0xFF3A271C;
    static final int BAND = 0xFFE8433A;
    static final int TANK = 0xFF2EC4B6;
    static final int TANK_DARK = 0xFF1F8F86;
    static final int SHORTS = 0xFF2B3550;
    static final int SHORTS_DARK = 0xFF1D2438;
    static final int SHOE = 0xFFF4F1EA;
    static final int SOLE = 0xFFE8433A;
    static final int WOOD = 0xFFD9BE8C;
    static final int WOOD_DARK = 0xFFA88C5E;
    static final int BLADE = 0xFF35D0BA;
    static final int BLADE_DARK = 0xFF23927F;
    static final int BAG = 0xFF2C3E73;
    static final int BAG_LIGHT = 0xFF4E6BB4;
    static final int BAG_DARK = 0xFF1C2850;

    final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    final Paint limb = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();

    /** Results the floors read back: where the swinging blade is, and the hero's head. */
    float bladeX;
    float bladeY;
    float headX;
    float headY;
    float handX;
    float handY;

    /** ARMS_WEAPON inputs, written by DungeonSwing.pose() before each runner() call. */
    float weaponAngle = DungeonSwing.GUARD;
    /** Highest y the weapon may reach, in the canvas space it is drawn in; -infinity for none. */
    float weaponCeiling = Float.NEGATIVE_INFINITY;
    float weaponLean;
    float weaponDash;
    float kickLift;
    float kickExt;
    float kickWhoosh;
    /** Where the smear of a fast swing is recorded and drawn; null draws none. */
    DungeonSwing swinger;

    // IK scratch
    private float ex;
    private float ey;

    // Leg scratch
    private final float[] kx = new float[2];
    private final float[] ky = new float[2];
    private final float[] fx = new float[2];
    private final float[] fy = new float[2];

    DungeonHero() {
        fill.setStyle(Paint.Style.FILL);
        limb.setStyle(Paint.Style.STROKE);
        limb.setStrokeCap(Paint.Cap.ROUND);
        limb.setStrokeJoin(Paint.Join.ROUND);
    }

    private void line(Canvas c, float x1, float y1, float x2, float y2, float width, int colour) {
        limb.setColor(colour);
        limb.setStrokeWidth(width);
        c.drawLine(x1, y1, x2, y2, limb);
    }

    private void dot(Canvas c, float x, float y, float rad, int colour) {
        fill.setColor(colour);
        c.drawCircle(x, y, rad, fill);
    }

    /** Two-bone IK: elbow (or knee) for a limb from (sx,sy) reaching (tx,ty). */
    private void ik(float sx, float sy, float tx, float ty, float a, float b, float bend) {
        float dx = tx - sx;
        float dy = ty - sy;
        float d = (float) Math.sqrt(dx * dx + dy * dy);
        float dd = Math.max(Math.abs(a - b) + 0.5f, Math.min(a + b - 0.5f, d));
        float ang = (float) Math.atan2(dy, dx);
        float cosA = (a * a + dd * dd - b * b) / (2 * a * dd);
        float A = (float) Math.acos(Math.max(-1f, Math.min(1f, cosA)));
        float e = ang + bend * A;
        ex = sx + (float) Math.cos(e) * a;
        ey = sy + (float) Math.sin(e) * a;
    }

    static int shade(int c, float f) {
        int a = c >>> 24;
        int rr = Math.min(255, (int) (((c >> 16) & 0xFF) * f));
        int gg = Math.min(255, (int) (((c >> 8) & 0xFF) * f));
        int bb = Math.min(255, (int) ((c & 0xFF) * f));
        return (a << 24) | (rr << 16) | (gg << 8) | bb;
    }

    static int mix(int a, int b, float t) {
        t = Math.max(0f, Math.min(1f, t));
        int ar = (a >> 16) & 0xFF, ag = (a >> 8) & 0xFF, ab = a & 0xFF, aa = a >>> 24;
        int br = (b >> 16) & 0xFF, bg = (b >> 8) & 0xFF, bb = b & 0xFF, ba = b >>> 24;
        return ((int) (aa + (ba - aa) * t) << 24) | ((int) (ar + (br - ar) * t) << 16)
                | ((int) (ag + (bg - ag) * t) << 8) | (int) (ab + (bb - ab) * t);
    }

    private static float smooth(float t) {
        t = Math.max(0f, Math.min(1f, t));
        return t * t * (3 - 2 * t);
    }

    /**
     * ROWBERT on foot, facing right, feet at (x, footY). Height is about 230 * s.
     *
     * @param stride   radians of running cycle (advance with distance)
     * @param run      0 standing .. 1 full run
     * @param swing    0 oar cocked over the shoulder .. 1 swung through (the drive)
     * @param lean     forward lean in radians
     * @param glow     0..1 tints the skin Glorp-green
     * @param mouth    0 closed .. 1 shouting
     * @param cape     draw the season-two cape
     */
    void runner(Canvas c, float x, float footY, float s, float stride, float run, float swing, int arms,
                float lean, float glow, float mouth, boolean cape, double t) {
        float thigh = 58f * s;
        float shin = 56f * s;
        boolean weapon = arms == ARMS_WEAPON;
        float kick = weapon ? Math.max(0f, Math.min(1f, kickLift)) : 0f;
        if (weapon) {
            lean += weaponLean;
            x += weaponDash * 30f * s;
        }
        for (int i = 0; i < 2; i++) {
            double phi = stride + i * Math.PI;
            float sn = (float) Math.sin(phi);
            float cs = (float) Math.cos(phi);
            float at = 0.62f * run * sn;
            float bend = run * (cs > 0 ? 0.25f + 1.15f * cs : 0.2f * -cs) + (1f - run) * 0.08f;
            if (kick > 0f) {
                if (i == 0) {
                    // The near leg chambers (knee up, foot tucked) then snaps out straight at hip height.
                    float ext = Math.max(0f, Math.min(1f, kickExt));
                    at += (1.30f + 0.18f * ext - at) * kick;
                    bend += (2.1f - 2.02f * ext - bend) * kick;
                } else {
                    // The standing leg plants, a little behind.
                    at += (-0.14f - at) * kick;
                    bend += (0.12f - bend) * kick;
                }
            }
            float as = at - bend;
            kx[i] = (float) Math.sin(at) * thigh;
            ky[i] = (float) Math.cos(at) * thigh;
            fx[i] = kx[i] + (float) Math.sin(as) * shin;
            fy[i] = ky[i] + (float) Math.cos(as) * shin;
        }
        float hipY = footY - Math.max(fy[0], fy[1]);
        float hipX = x;
        float sl = (float) Math.sin(lean);
        float cl = (float) Math.cos(lean);
        float shX = hipX + sl * 74f * s;
        float shY = hipY - cl * 74f * s;
        float hx = shX + sl * 32f * s + 4f * s;
        float hy = shY - cl * 32f * s;
        headX = hx;
        headY = hy;

        int skin = glow > 0.01f ? mix(SKIN, 0xFF8BFF6A, glow * 0.75f) : SKIN;
        int skinDark = shade(skin, 0.82f);

        if (cape) {
            float flap = (float) Math.sin(t * 9.0) * 10f * s * (0.3f + run);
            line(c, shX - 8f * s, shY + 2f * s, shX - 70f * s - run * 30f * s, shY + 60f * s + flap, 30f * s,
                    0xFF9B2335);
        }

        // Far leg, far arm behind the body.
        drawLeg(c, hipX - 4f * s, hipY, 1, s, skinDark, SHORTS_DARK, 0.8f);

        // Oar strapped across the back when the hands are busy.
        if (arms == ARMS_PUMP) {
            line(c, shX - 30f * s, shY + 58f * s, shX + 26f * s, shY - 92f * s, 7f * s, WOOD_DARK);
            line(c, shX + 18f * s, shY - 72f * s, shX + 32f * s, shY - 110f * s, 22f * s, BLADE_DARK);
        }

        float gx = 0;
        float gy = 0;
        float dirX = 1;
        float dirY = 0;
        float pvX = 0;
        float pvY = 0;
        float reach = 0;
        boolean floored = false;
        float wAng = weaponAngle;
        if (weapon) {
            // Two hands on the oar near its butt, swung round a point just below the shoulder. Under a
            // low ceiling (a HUD panel or banner) the shaft is foreshortened, and if that is not
            // enough it is laid flatter; through the floor it is foreshortened and scrapes.
            dirX = (float) Math.cos(wAng);
            dirY = (float) Math.sin(wAng);
            pvX = shX + 6f * s;
            pvY = shY + 14f * s;
            reach = 232f * s;
            float minReach = 150f * s;
            if (dirY < -0.05f) {
                float room = pvY - weaponCeiling;
                if (reach * -dirY > room) {
                    float fit = room / -dirY;
                    if (fit >= minReach) {
                        reach = fit;
                    } else {
                        reach = minReach;
                        float flat = (float) Math.asin(Math.max(-1f, Math.min(0f, -room / minReach)));
                        float want = dirX >= 0f ? flat : (float) (-Math.PI - flat);
                        float now = (float) Math.atan2(dirY, dirX);
                        wAng += want - now;
                        dirX = (float) Math.cos(wAng);
                        dirY = (float) Math.sin(wAng);
                    }
                }
            }
            float floorRoom = footY + 4f * s - pvY;
            if (dirY > 0.05f && floorRoom / dirY < reach) {
                reach = Math.max(120f * s, floorRoom / dirY);
                floored = true;
            }
            gx = pvX + dirX * 62f * s;
            gy = pvY + dirY * 62f * s;
            drawArm(c, shX - 6f * s, shY + 2f * s, gx - dirX * 22f * s, gy - dirY * 22f * s, s, skinDark, 1f);
        } else if (arms == ARMS_OAR) {
            float e = smooth(swing);
            float alpha = -2.3f + 2.65f * e;
            dirX = (float) Math.cos(alpha);
            dirY = (float) Math.sin(alpha);
            float fwd = 10f * s + 36f * s * e;
            float dn = 6f * s + 24f * s * e;
            gx = shX + fwd * cl - dn * sl;
            gy = shY + fwd * sl + dn * cl;
            float fhx = gx - dirX * 24f * s;
            float fhy = gy - dirY * 24f * s;
            drawArm(c, shX - 6f * s, shY + 2f * s, fhx, fhy, s, skinDark, 1f);
        } else if (arms == ARMS_PUMP) {
            float a = 0.9f * run * (float) Math.sin(stride);
            float hx2 = shX + (float) (Math.sin(a) * 42f + Math.sin(a + 1.5f) * 36f) * s;
            float hy2 = shY + (float) (Math.cos(a) * 42f + Math.cos(a + 1.5f) * 36f) * s;
            drawArm(c, shX - 6f * s, shY + 2f * s, hx2 - 4f * s, hy2, s, skinDark, -1f);
        } else {
            float bob = (float) Math.sin(t * 6) * 4f * s;
            gx = shX + 2f * s;
            gy = shY - 96f * s + bob;
            dirX = 1;
            dirY = -0.08f;
            drawArm(c, shX - 6f * s, shY + 2f * s, gx - 30f * s, gy + 2f * s, s, skinDark, -1f);
        }

        // Torso: a tank top is one fat round-capped line.
        line(c, hipX, hipY - 10f * s, shX, shY + 8f * s, 46f * s, TANK);
        line(c, hipX + 8f * s * cl, hipY - 8f * s, shX + 8f * s * cl, shY + 8f * s, 10f * s, TANK_DARK);
        // Neck
        line(c, shX, shY, hx - 2f * s, hy + 10f * s, 15f * s, skin);

        drawLeg(c, hipX + 4f * s, hipY, 0, s, skin, SHORTS, 1f);

        // Oar before the head and the near arm, so the hands close over the shaft.
        if (weapon) {
            if (swinger != null) {
                swinger.trail(c, pvX, pvY, wAng, reach, s, floored, t, footY + 4f * s, weaponCeiling);
            }
            float tx = pvX + dirX * reach;
            float ty = pvY + dirY * reach;
            float bx = gx - dirX * 36f * s;
            float by = gy - dirY * 36f * s;
            line(c, bx, by, tx, ty, 9f * s, WOOD);
            float bl = Math.min(64f * s, reach * 0.34f);
            float b0x = tx - dirX * bl;
            float b0y = ty - dirY * bl;
            line(c, b0x, b0y, tx, ty, 28f * s, BLADE);
            line(c, b0x + dirX * 10f * s, b0y + dirY * 10f * s, tx - dirX * 4f * s, ty - dirY * 4f * s, 7f * s,
                    0xFFE9FFFB);
            // A red grip band, so the weapon reads as a held thing at a glance.
            line(c, gx - dirX * 30f * s, gy - dirY * 30f * s, gx + dirX * 8f * s, gy + dirY * 8f * s, 12f * s, BAND);
            bladeX = tx - dirX * bl * 0.45f;
            bladeY = ty - dirY * bl * 0.45f;
        } else if (arms == ARMS_OAR || arms == ARMS_POSE) {
            float bx = gx - dirX * 46f * s;
            float by = gy - dirY * 46f * s;
            float tx = gx + dirX * 176f * s;
            float ty = gy + dirY * 176f * s;
            line(c, bx, by, tx, ty, 8f * s, WOOD);
            float b0x = tx - dirX * 60f * s;
            float b0y = ty - dirY * 60f * s;
            line(c, b0x, b0y, tx, ty, 26f * s, BLADE);
            line(c, b0x + dirX * 10f * s, b0y + dirY * 10f * s, tx - dirX * 4f * s, ty - dirY * 4f * s, 7f * s,
                    0xFFE9FFFB);
            bladeX = tx - dirX * 26f * s;
            bladeY = ty - dirY * 26f * s;
        }

        drawHead(c, hx, hy, s, skin, mouth, run, t);

        if (weapon) {
            drawArm(c, shX + 4f * s, shY + 4f * s, gx, gy, s, skin, 1f);
            handX = gx;
            handY = gy;
            float kfx = hipX + 4f * s + fx[0] + 16f * s;
            float kfy = hipY + fy[0];
            if (kickWhoosh > 0.02f) {
                // Speed lines streaming back from the kicking foot.
                int al = (int) (Math.min(1f, kickWhoosh) * 230f);
                for (int k = 0; k < 3; k++) {
                    float oy = (k - 1) * 14f * s;
                    float len = (k == 1 ? 90f : 60f) * s * kickWhoosh;
                    line(c, kfx - 34f * s, kfy + oy, kfx - 34f * s - len, kfy + oy + 6f * s, 6f * s,
                            (al << 24) | 0xFFFFFF);
                }
            }
        } else if (arms == ARMS_OAR) {
            drawArm(c, shX + 4f * s, shY + 4f * s, gx, gy, s, skin, 1f);
            handX = gx;
            handY = gy;
        } else if (arms == ARMS_PUMP) {
            float a = 0.9f * run * (float) Math.sin(stride + Math.PI);
            float hx2 = shX + (float) (Math.sin(a) * 42f + Math.sin(a + 1.5f) * 36f) * s;
            float hy2 = shY + (float) (Math.cos(a) * 42f + Math.cos(a + 1.5f) * 36f) * s;
            drawArm(c, shX + 4f * s, shY + 4f * s, hx2, hy2, s, skin, -1f);
            handX = hx2;
            handY = hy2;
        } else {
            drawArm(c, shX + 4f * s, shY + 4f * s, gx + 30f * s, gy + 2f * s, s, skin, -1f);
            handX = gx;
            handY = gy;
        }
    }

    private void drawLeg(Canvas c, float hx, float hy, int i, float s, int skin, int shorts, float shoeShade) {
        float kxx = hx + kx[i];
        float kyy = hy + ky[i];
        float fxx = hx + fx[i];
        float fyy = hy + fy[i];
        line(c, hx, hy, kxx, kyy, 21f * s, skin);
        line(c, kxx, kyy, fxx, fyy, 18f * s, skin);
        // Shorts over the top half of the thigh.
        line(c, hx, hy - 4f * s, hx + (kxx - hx) * 0.55f, hy + (kyy - hy) * 0.55f, 30f * s, shorts);
        // Shoe: a stubby oval pointing forward.
        fill.setColor(shoeShade < 1f ? shade(SHOE, shoeShade) : SHOE);
        r.set(fxx - 9f * s, fyy - 9f * s, fxx + 22f * s, fyy + 5f * s);
        c.drawRoundRect(r, 8f * s, 8f * s, fill);
        fill.setColor(SOLE);
        r.set(fxx - 9f * s, fyy + 1f * s, fxx + 22f * s, fyy + 6f * s);
        c.drawRoundRect(r, 3f * s, 3f * s, fill);
    }

    private void drawArm(Canvas c, float sx, float sy, float tx, float ty, float s, int skin, float bend) {
        ik(sx, sy, tx, ty, 42f * s, 40f * s, bend);
        float ax = ex;
        float ay = ey;
        float dx = tx - ax;
        float dy = ty - ay;
        float d = (float) Math.sqrt(dx * dx + dy * dy);
        float hx = d > 0.01f ? ax + dx / d * 40f * s : tx;
        float hy = d > 0.01f ? ay + dy / d * 40f * s : ty;
        line(c, sx, sy, ax, ay, 15f * s, skin);
        line(c, ax, ay, hx, hy, 13f * s, skin);
        dot(c, hx, hy, 8f * s, skin);
    }

    private void drawHead(Canvas c, float hx, float hy, float s, int skin, float mouth, float run, double t) {
        // Hair is a circle behind the face, so only a crescent at the back shows.
        dot(c, hx - 5f * s, hy - 5f * s, 23f * s, HAIR);
        dot(c, hx + 1f * s, hy + 1f * s, 20.5f * s, skin);
        // Ear, nose, eye
        dot(c, hx - 6f * s, hy + 2f * s, 5.5f * s, shade(skin, 0.86f));
        dot(c, hx + 20f * s, hy + 3f * s, 5f * s, skin);
        dot(c, hx + 11f * s, hy - 2f * s, 3.4f * s, 0xFF1A1414);
        line(c, hx + 6f * s, hy - 10f * s, hx + 17f * s, hy - 11f * s, 3.5f * s, HAIR);
        // Mouth: a line, or open when shouting.
        if (mouth > 0.15f) {
            fill.setColor(0xFF5A1E1E);
            r.set(hx + 7f * s, hy + 9f * s, hx + 16f * s, hy + 11f * s + 9f * s * mouth);
            c.drawOval(r, fill);
        } else {
            line(c, hx + 8f * s, hy + 11f * s, hx + 15f * s, hy + 10f * s, 2.5f * s, 0xFF6B2C2C);
        }
        // Headband with tails that stream in the wind of the run.
        line(c, hx - 20f * s, hy - 9f * s, hx + 20f * s, hy - 12f * s, 7f * s, BAND);
        float wave = (float) Math.sin(t * 14.0) * 5f * s * (0.3f + run);
        line(c, hx - 20f * s, hy - 9f * s, hx - 42f * s - run * 10f * s, hy - 4f * s + wave, 5f * s, BAND);
        line(c, hx - 20f * s, hy - 8f * s, hx - 36f * s - run * 8f * s, hy + 6f * s - wave, 5f * s, BAND);
    }

    /**
     * ROWBERT seated, facing LEFT (the stern) as a real rower does, the boat moving right. Pose comes
     * from the stroke phase alone: 0 at the catch (compressed, reaching left, blade in at the bow
     * side), 1 at the finish (laid back, hands at the chest, blade out at the stern side). The handle
     * and the blade move opposite ways along the boat - the 3.25 lesson about oars rowing backwards.
     *
     * @param hipBaseX where the seat sits mid-slide
     * @param pivotX   the oarlock on the gunwale
     * @param drive    1 while driving (blade buried), 0 on the recovery (blade feathered up)
     * @param near     true for the oar nearest the camera (drawn last, over the tub)
     */
    void rowerBody(Canvas c, float hipBaseX, float hipY, float s, float phase, double t) {
        float e = smooth(phase);
        float hipX = hipBaseX - 30f * s + 50f * s * e;
        float lean = -0.45f + 0.83f * e; // negative = toward the stern (left)
        float footX = hipBaseX - 118f * s;
        float footY = hipY + 8f * s;
        // Legs: knees rise up toward the camera-top at the catch.
        ik(hipX, hipY, footX, footY, 58f * s, 56f * s, 1f);
        float kxx = ex;
        float kyy = ey;
        line(c, hipX, hipY, kxx, kyy, 21f * s, SKIN_DARK);
        line(c, kxx, kyy, footX, footY, 18f * s, SKIN_DARK);
        line(c, hipX, hipY, hipX + (kxx - hipX) * 0.5f, hipY + (kyy - hipY) * 0.5f, 30f * s, SHORTS);
        ik(hipX + 2f * s, hipY + 2f * s, footX + 6f * s, footY, 58f * s, 56f * s, 1f);
        line(c, hipX + 2f * s, hipY + 2f * s, ex, ey, 21f * s, SKIN);
        line(c, ex, ey, footX + 6f * s, footY, 18f * s, SKIN);
        line(c, hipX + 2f * s, hipY, hipX + (ex - hipX) * 0.5f, hipY + (ey - hipY) * 0.5f, 30f * s, SHORTS);
        fill.setColor(SHOE);
        r.set(footX - 20f * s, footY - 14f * s, footX + 8f * s, footY + 4f * s);
        c.drawRoundRect(r, 8f * s, 8f * s, fill);

        float sl = (float) Math.sin(lean);
        float cl = (float) Math.cos(lean);
        float shX = hipX + sl * 74f * s;
        float shY = hipY - cl * 74f * s;
        line(c, hipX, hipY - 8f * s, shX, shY + 8f * s, 46f * s, TANK);
        line(c, hipX - 8f * s, hipY - 6f * s, shX - 8f * s, shY + 8f * s, 9f * s, TANK_DARK);
        float hx = shX + sl * 32f * s - 2f * s;
        float hy = shY - cl * 32f * s;
        line(c, shX, shY, hx, hy + 10f * s, 15f * s, SKIN);
        headX = hx;
        headY = hy;
        // Head facing left: mirror the face by drawing it with a horizontal flip about hx.
        c.save();
        c.scale(-1f, 1f, hx, hy);
        drawHead(c, hx, hy, s, SKIN, 0.3f * (1f - e) + 0.2f, 0.4f, t);
        c.restore();
        // Hands: reach toward the stern at the catch, at the chest at the finish.
        float reach = 1f - e;
        handX = shX - 60f * s * reach + 12f * s * e;
        handY = shY + 14f * s + 10f * s * e;
        rowShX = shX;
        rowShY = shY;
    }

    float rowShX;
    float rowShY;

    /** Arm from the rowing shoulder to the handle - drawn after the near oar so the hand grips it. */
    void rowerArm(Canvas c, float s, float handleX, float handleY, boolean near) {
        drawArm(c, rowShX + (near ? 4f : -6f) * s, rowShY + 4f * s, handleX, handleY, s,
                near ? SKIN : SKIN_DARK, -1f);
    }

    /**
     * One oar from the handle through the oarlock to the blade. Returns nothing; leaves the blade
     * centre in {@link #bladeX}/{@link #bladeY} so the floor can splash where it enters the water.
     */
    void rowOar(Canvas c, float handleX, float handleY, float pivotX, float pivotY, float s, boolean near,
                float ratio) {
        float bx = pivotX + (pivotX - handleX) * ratio;
        float by = pivotY + (pivotY - handleY) * ratio;
        int wood = near ? WOOD : WOOD_DARK;
        line(c, handleX, handleY, bx, by, 7f * s, wood);
        float dx = bx - pivotX;
        float dy = by - pivotY;
        float d = (float) Math.sqrt(dx * dx + dy * dy);
        if (d > 1f) {
            float ux = dx / d;
            float uy = dy / d;
            line(c, bx - ux * 46f * s, by - uy * 46f * s, bx + ux * 6f * s, by + uy * 6f * s, 22f * s,
                    near ? BLADE : BLADE_DARK);
        }
        // Oarlock
        dot(c, pivotX, pivotY, 6f * s, 0xFFB8A36A);
        bladeX = bx;
        bladeY = by;
    }

    /**
     * DUFFEL, the gym bag that became a mimic. (x, y) is the bottom centre. {@code mouth} 0..1
     * opens the zip into a grin of teeth; {@code squash} &gt; 0 flattens it on landing.
     */
    void duffel(Canvas c, float x, float y, float s, float mouth, float squash, boolean faceRight,
                boolean hat, double t) {
        float sx = 1f + squash * 0.25f;
        float sy = 1f - squash * 0.22f;
        c.save();
        c.translate(x, y);
        c.scale(faceRight ? sx : -sx, sy);
        float w = 74f * s;
        float h = 46f * s;
        // Body
        fill.setColor(BAG);
        r.set(-w / 2, -h, w / 2, 0);
        c.drawRoundRect(r, 20f * s, 20f * s, fill);
        fill.setColor(BAG_LIGHT);
        r.set(-w / 2 + 4f * s, -h * 0.56f, w / 2 - 4f * s, -h * 0.40f);
        c.drawRect(r, fill);
        // End cap
        fill.setColor(BAG_DARK);
        r.set(w / 2 - 14f * s, -h + 6f * s, w / 2 - 2f * s, -6f * s);
        c.drawRoundRect(r, 6f * s, 6f * s, fill);
        // Handle
        limb.setColor(BAG_DARK);
        limb.setStrokeWidth(5f * s);
        limb.setStyle(Paint.Style.STROKE);
        r.set(-16f * s, -h - 16f * s, 16f * s, -h + 10f * s);
        c.drawArc(r, 200, 140, false, limb);
        // Mouth: a zip that opens into teeth at the front.
        float open = Math.max(0f, Math.min(1f, mouth)) * 16f * s;
        if (open > 1f) {
            fill.setColor(0xFF5E1020);
            r.set(w * 0.02f, -h * 0.5f - open * 0.5f, w / 2 - 6f * s, -h * 0.5f + open * 0.5f);
            c.drawRoundRect(r, 6f * s, 6f * s, fill);
            fill.setColor(0xFFFFFFFF);
            for (int i = 0; i < 4; i++) {
                float tx = w * 0.06f + i * 7f * s;
                c.drawRect(tx, -h * 0.5f - open * 0.5f, tx + 4f * s, -h * 0.5f - open * 0.5f + 5f * s, fill);
                c.drawRect(tx + 3f * s, -h * 0.5f + open * 0.5f - 5f * s, tx + 7f * s, -h * 0.5f + open * 0.5f,
                        fill);
            }
        } else {
            line(c, w * 0.02f, -h * 0.5f, w / 2 - 8f * s, -h * 0.5f, 3f * s, 0xFFB8C4E0);
        }
        // Eyes on the top flap; blink every few seconds.
        boolean blink = (t % 3.7) < 0.12;
        float eyeY = -h * 0.76f;
        dot(c, w * 0.10f, eyeY, 7f * s, 0xFFFFFFFF);
        dot(c, w * 0.30f, eyeY, 6f * s, 0xFFFFFFFF);
        if (!blink) {
            dot(c, w * 0.13f, eyeY + 1f * s, 3.4f * s, 0xFF101018);
            dot(c, w * 0.33f, eyeY + 1f * s, 3f * s, 0xFF101018);
        } else {
            line(c, w * 0.04f, eyeY, w * 0.37f, eyeY, 2.5f * s, BAG_DARK);
        }
        if (hat) {
            // A tiny captain's hat.
            fill.setColor(0xFFF2F2F2);
            r.set(-8f * s, -h - 14f * s, 22f * s, -h + 2f * s);
            c.drawRoundRect(r, 6f * s, 6f * s, fill);
            fill.setColor(0xFF1C2333);
            c.drawRect(-10f * s, -h - 2f * s, 26f * s, -h + 3f * s, fill);
            dot(c, 7f * s, -h - 7f * s, 3f * s, 0xFFFFD34A);
        }
        c.restore();
    }

    /**
     * HOSTILE, the host: an old television floating on its own antenna. {@code talk} 0..1 opens the
     * mouth; {@code mood} -1 annoyed .. 1 delighted tilts the brows.
     */
    void host(Canvas c, float cx, float cy, float s, float talk, float mood, double t) {
        float bob = (float) Math.sin(t * 2.2) * 3f * s;
        cy += bob;
        float wob = (float) Math.sin(t * 3.1) * 6f * s;
        // Antennae
        line(c, cx - 8f * s, cy - 36f * s, cx - 30f * s + wob, cy - 74f * s, 3.5f * s, 0xFF9AA3B5);
        line(c, cx + 8f * s, cy - 36f * s, cx + 26f * s - wob, cy - 72f * s, 3.5f * s, 0xFF9AA3B5);
        dot(c, cx - 30f * s + wob, cy - 74f * s, 5f * s, 0xFFFF5FC8);
        dot(c, cx + 26f * s - wob, cy - 72f * s, 5f * s, 0xFFFFD34A);
        // Cabinet
        fill.setColor(0xFF474D5C);
        r.set(cx - 54f * s, cy - 40f * s, cx + 54f * s, cy + 40f * s);
        c.drawRoundRect(r, 14f * s, 14f * s, fill);
        fill.setColor(0xFF2E3340);
        r.set(cx + 32f * s, cy - 30f * s, cx + 48f * s, cy + 30f * s);
        c.drawRoundRect(r, 5f * s, 5f * s, fill);
        dot(c, cx + 40f * s, cy - 16f * s, 4f * s, 0xFFE8433A);
        dot(c, cx + 40f * s, cy, 4f * s, 0xFF9AA3B5);
        // Screen
        fill.setColor(0xFF0E3A34);
        r.set(cx - 46f * s, cy - 32f * s, cx + 26f * s, cy + 32f * s);
        c.drawRoundRect(r, 10f * s, 10f * s, fill);
        int face = 0xFF7CFFE0;
        float ey = cy - 8f * s;
        fill.setColor(face);
        c.drawRect(cx - 32f * s, ey - 7f * s, cx - 20f * s, ey + 5f * s, fill);
        c.drawRect(cx - 4f * s, ey - 7f * s, cx + 8f * s, ey + 5f * s, fill);
        float tilt = -mood * 5f * s;
        line(c, cx - 34f * s, ey - 14f * s + tilt, cx - 18f * s, ey - 14f * s - tilt, 3f * s, face);
        line(c, cx - 6f * s, ey - 14f * s - tilt, cx + 10f * s, ey - 14f * s + tilt, 3f * s, face);
        float mh = 3f * s + Math.max(0f, Math.min(1f, talk)) * 12f * s;
        float smile = mood * 4f * s;
        c.drawRect(cx - 26f * s, cy + 14f * s - mh * 0.5f + smile * 0.2f, cx + 2f * s, cy + 14f * s + mh * 0.5f,
                fill);
        // Scan line glint
        float scan = (float) ((t * 40.0) % 64.0) * s;
        fill.setColor(0x2EFFFFFF);
        c.drawRect(cx - 46f * s, cy - 32f * s + scan, cx + 26f * s, cy - 29f * s + scan, fill);
        // Bow tie
        dot(c, cx - 14f * s, cy + 46f * s, 7f * s, 0xFFE8433A);
        dot(c, cx + 2f * s, cy + 46f * s, 7f * s, 0xFFE8433A);
        dot(c, cx - 6f * s, cy + 46f * s, 4f * s, 0xFFFF8A80);
    }

    /** A loot box, closed or bursting. {@code lid} 0 closed .. 1 thrown open. */
    void lootBox(Canvas c, float x, float y, float s, int colour, float lid, float shake, double t) {
        float jx = shake > 0 ? (float) Math.sin(t * 60) * 5f * s * shake : 0f;
        c.save();
        c.translate(x + jx, y);
        fill.setColor(shade(colour, 0.62f));
        r.set(-34f * s, -50f * s, 34f * s, 0);
        c.drawRoundRect(r, 6f * s, 6f * s, fill);
        fill.setColor(colour);
        r.set(-30f * s, -46f * s, 30f * s, -4f * s);
        c.drawRoundRect(r, 4f * s, 4f * s, fill);
        fill.setColor(shade(colour, 0.5f));
        c.drawRect(-5f * s, -50f * s, 5f * s, 0, fill);
        c.save();
        c.rotate(-lid * 70f, -34f * s, -50f * s);
        c.translate(0, -lid * 20f * s);
        fill.setColor(shade(colour, 0.75f));
        r.set(-38f * s, -64f * s, 38f * s, -48f * s);
        c.drawRoundRect(r, 5f * s, 5f * s, fill);
        c.restore();
        // Question mark
        fill.setColor(0xFF1A1A22);
        dot(c, 0, -22f * s, 9f * s, 0xFF1A1A22);
        dot(c, 0, -22f * s, 5f * s, colour);
        c.drawRect(-3f * s, -16f * s, 3f * s, -10f * s, fill);
        c.restore();
    }

    /** A small trophy for achievement cards. */
    void trophy(Canvas c, float x, float y, float s, int colour) {
        fill.setColor(colour);
        r.set(x - 16f * s, y - 30f * s, x + 16f * s, y - 6f * s);
        c.drawRoundRect(r, 10f * s, 10f * s, fill);
        c.drawRect(x - 4f * s, y - 8f * s, x + 4f * s, y + 4f * s, fill);
        c.drawRect(x - 12f * s, y + 3f * s, x + 12f * s, y + 8f * s, fill);
        limb.setColor(colour);
        limb.setStrokeWidth(4f * s);
        limb.setStyle(Paint.Style.STROKE);
        r.set(x - 26f * s, y - 28f * s, x - 10f * s, y - 12f * s);
        c.drawArc(r, 90, 180, false, limb);
        r.set(x + 10f * s, y - 28f * s, x + 26f * s, y - 12f * s);
        c.drawArc(r, 270, 180, false, limb);
    }
}

package com.codex.waterrowerdiagnostic;

import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;

/**
 * ROWBERT's weapon work, driven by the rower's stroke (3.33, the rower: "I want to see his staff or
 * bow swinging as he's knocking away creatures").
 *
 * <p><b>Visual only.</b> Nothing in here scores, counts, saves or decides anything. The floors'
 * {@code onSwing} still does all of that at exactly the moment it always did - the stroke phase
 * crossing 0.5 - and this class only makes that moment visible from the rowing seat: a big arc,
 * a smear along it, a flash where it lands, and whatever it hit leaving in a hurry.
 *
 * <p>The mapping, so the body and the hero move together:
 * <ul>
 *   <li>The catch (the phase starts rising) picks the next move of a four-beat combo: CHOP (over the
 *       top and down through the front), UPPERCUT (scooped off the floor and up through the front),
 *       CHOP again, then a front KICK with the oar cocked for balance.</li>
 *   <li>Phase 0 - 0.36 is the wind-up: the oar is drawn back, the body coils.</li>
 *   <li>Phase 0.36 - 0.50 is the strike, accelerating INTO contact exactly at 0.50 - the phase at
 *       which DungeonGame calls {@code onSwing} - so the blade arrives as the creature goes flying.</li>
 *   <li>0.50 - 0.64 is the follow-through, decelerating; the rest of the drive holds it.</li>
 *   <li>The recovery (the phase falling) brings the oar home to the shoulder by its own path, never
 *       back along the strike, so the recovery can never read as a backwards swing.</li>
 * </ul>
 * Progress along a move only ever goes forward, so a wobbling phase cannot play a swing in reverse.
 * Without pulses (no stroke phase) the counter-driven swing plays the same move on a timer.
 *
 * <p>GPU: the smear is opaque round-capped lines (a translucent one beads where segments overlap -
 * the 3.28 wake lesson), the flash is a handful of lines and circles plus one glow sprite, and the
 * pitched props are a few primitives each. Nothing here allocates after construction.
 */
final class DungeonSwing {

    static final int CHOP = 0;
    static final int UPPER = 1;
    static final int KICK = 2;
    private static final int[] COMBO = {CHOP, UPPER, CHOP, KICK};

    /** The oar at rest over the shoulder: up and back. 0 is straight ahead, negative is up. */
    static final float GUARD = -2.15f;
    private static final float TWO_PI = (float) (2 * Math.PI);
    /** Per move, radians the oar turns in the wind-up, strike, follow-through and return. Each row sums to 0 mod 2 pi. */
    private static final float[] WIND = {-0.80f, -1.62f, -0.40f};
    private static final float[] STRIKE = {3.40f, -2.05f, -0.30f};
    private static final float[] FOLLOW = {0.80f, -1.75f, 0.45f};
    private static final float[] RETURN = {-3.40f, -0.86319f, 0.25f};
    /** Body lean added (radians) and forward step (0..1 of the floor's own distance) at guard, cocked, contact, follow. */
    private static final float[][] LEAN = {{0f, -0.16f, 0.20f, 0.24f}, {0f, 0.10f, -0.06f, -0.20f},
            {0f, -0.12f, -0.32f, -0.26f}};
    private static final float[][] DASH = {{0f, -0.15f, 1f, 1f}, {0f, 0.10f, 1f, 0.9f}, {0f, 0.20f, 1f, 1f}};

    static final float P_WIND = 0.36f;
    static final float P_HIT = 0.50f;
    static final float P_FOLLOW = 0.64f;
    private static final float TRAIL_T = 0.11f;

    private final Fx.Particles parts;

    // ---------------------------------------------------------------- the move
    int move = CHOP;
    private int combo = -1;
    /** 0..1 wind-up, 1..2 strike, 2..3 follow-through, 3..4 return to guard. */
    float prog = 4f;
    private float base = GUARD;
    /** The oar's drawn angle (radians, unwrapped - it stays continuous through every move). */
    float angle = GUARD;
    float lean;
    float dash;
    float lift;
    float ext;
    float whoosh;
    /** The last swing's power over the rower's usual, and 0..1 of their own envelope. */
    float power = 1f;
    float knock = 0.45f;
    boolean big;
    private float lastPhase;
    private float phaseTop;
    private boolean armed = true;
    private boolean timed;
    private double movedAt = -100;
    private double upAt = -100;
    private boolean sceneSpace = true;
    private float u = 1f;

    // ---------------------------------------------------------------- smear samples
    private static final int TN = 12;
    private final float[] sX = new float[TN];
    private final float[] sY = new float[TN];
    private final float[] sA = new float[TN];
    private final float[] sR = new float[TN];
    private final double[] sT = new double[TN];
    private int sHead;
    private int sCount;

    // ---------------------------------------------------------------- impact flashes
    private static final int IN = 4;
    private final float[] iX = new float[IN];
    private final float[] iY = new float[IN];
    private final float[] iSz = new float[IN];
    private final float[] iRot = new float[IN];
    private final boolean[] iBig = new boolean[IN];
    private final double[] iT = new double[IN];
    private int iNext;
    private static final float IMPACT_LEN = 0.28f;

    // ---------------------------------------------------------------- props thrown at the hero
    static final int J_PAPER = 0;
    static final int J_MUG = 1;
    static final int J_STAPLER = 2;
    static final int J_TOMATO = 3;
    static final int J_CAN = 4;
    static final int J_FINGER = 5;
    static final int J_ROCK = 6;
    static final int J_SKULL = 7;
    static final int J_BRICK = 8;
    static final int J_CHICKEN = 9;
    private static final int[] J_COLOUR = {0xFFF4F1EA, 0xFFF0ECE4, 0xFF5A6270, 0xFFE8433A, 0xFF8AFF6A, 0xFF4A8AFF,
            0xFF7A6E8C, 0xFFE8E0D0, 0xFFE07A3A, 0xFFFFD23A};
    private static final int JN = 6;
    private static final int J_NONE = 0;
    private static final int J_IN = 1;
    private static final int J_FLY = 2;
    private final int[] jKind = new int[JN];
    private final int[] jState = new int[JN];
    private final float[] jx = new float[JN];
    private final float[] jy = new float[JN];
    private final float[] jvx = new float[JN];
    private final float[] jvy = new float[JN];
    private final float[] jRot = new float[JN];
    private final float[] jVr = new float[JN];
    private final float[] jAge = new float[JN];
    private final float[] jFx = new float[JN];
    private final float[] jFy = new float[JN];
    private final float[] jTx = new float[JN];
    private final float[] jTy = new float[JN];
    private final float[] jArc = new float[JN];
    private final float[] jK0 = new float[JN];

    private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rf = new RectF();

    DungeonSwing(Fx.Particles parts) {
        this.parts = parts;
        line.setStyle(Paint.Style.STROKE);
        line.setStrokeCap(Paint.Cap.ROUND);
        fill.setStyle(Paint.Style.FILL);
        ring.setStyle(Paint.Style.STROKE);
    }

    void reset() {
        prog = 4f;
        angle = GUARD;
        base = GUARD;
        lean = 0f;
        dash = 0f;
        lift = 0f;
        ext = 0f;
        whoosh = 0f;
        armed = true;
        timed = false;
        sCount = 0;
        for (int i = 0; i < IN; i++) {
            iT[i] = -100;
        }
        clearProps();
    }

    void clearProps() {
        for (int i = 0; i < JN; i++) {
            jState[i] = J_NONE;
        }
    }

    private static float smooth(float t) {
        return DungeonFloor.smooth(t);
    }

    private static float clamp01(float v) {
        return DungeonFloor.clamp01(v);
    }

    // ================================================================= the move

    private static float progFor(float phase) {
        if (phase <= P_WIND) {
            return phase / P_WIND;
        }
        if (phase <= P_HIT) {
            return 1f + (phase - P_WIND) / (P_HIT - P_WIND);
        }
        if (phase <= P_FOLLOW) {
            return 2f + (phase - P_HIT) / (P_FOLLOW - P_HIT);
        }
        return 3f;
    }

    /**
     * Every frame, before the catch and the swing are detected, with the same stroke phase.
     * {@code rel} is the last stroke's power over usual, used only to colour a big swing.
     */
    void step(float dt, float phase, double now, float rel) {
        lastNow = now;
        boolean up = phase > lastPhase + 0.0001f;
        boolean down = phase < lastPhase - 0.0001f;
        lastPhase = phase;
        if (up || down) {
            movedAt = now;
        }
        if (up) {
            upAt = now;
        }
        // Re-armed below 0.25 once this move is past contact - as DungeonGame re-arms its swing - so a
        // move starts on every stroke that can hit and on no other.
        if (phase < 0.25f && prog >= 2f) {
            armed = true;
        }
        if (up && armed && prog >= 2f) {
            startMove(rel, phase);
        }
        if (phase > phaseTop) {
            phaseTop = phase;
        }
        if (up || (!down && phase >= P_HIT)) {
            if (prog < 3f) {
                prog = Math.max(prog, progFor(phase));
            }
        } else if (down) {
            if (prog < 1f) {
                // A drive given up before the strike: the wind-up just unwinds.
                prog = Math.min(prog, progFor(phase));
            } else if (prog < 2f && now - upAt < 0.2) {
                // A flicker in the drive signal mid-strike: hold, so contact still lands on the hit.
            } else if (prog < 3f) {
                // A drive that really stopped short: finish the swing through as a whiff.
                prog = Math.min(3f, prog + dt * 9f);
            } else {
                prog = Math.max(prog, 3f + clamp01(1f - phase / Math.max(0.3f, phaseTop)));
            }
        }
        if (down && prog < 2f && now - upAt > 0.2) {
            // The drive gave out before contact: whatever was thrown at him falls short.
            dropIncoming();
        }
        boolean still = now - movedAt > 0.25;
        if (timed) {
            prog = Math.min(3f, prog + dt * (prog < 2f ? 16f : 9f));
            if (prog >= 3f) {
                timed = false;
            }
        } else if (still) {
            if (prog > 1f && prog < 3f) {
                prog = Math.min(3f, prog + dt * 9f);
            } else if (prog >= 3f && prog < 4f) {
                prog = Math.min(4f, prog + dt / 1.1f);
            }
        }

        boolean striking = prog > 1f && prog < 3f;
        float kf = Math.min(1f, dt * 16f);
        float target = pathAngle(prog);
        angle = striking ? target : angle + (target - angle) * kf;
        float tl = landmarks(LEAN[move], prog);
        float td = landmarks(DASH[move], prog);
        lean = striking ? tl : lean + (tl - lean) * kf;
        dash = striking ? td : dash + (td - dash) * kf;
        float kl = 0f;
        float ke = 0f;
        if (move == KICK) {
            if (prog <= 1f) {
                kl = smooth(prog);
            } else if (prog <= 3f) {
                kl = 1f;
                ke = prog <= 2f ? (prog - 1f) * (prog - 1f) : 1f - 0.2f * (prog - 2f);
            } else {
                float q = Math.min(1f, prog - 3f);
                kl = 1f - smooth(q);
                ke = Math.max(0f, 0.8f - q * 2.4f);
            }
        }
        if (move == KICK && striking) {
            lift = kl;
            ext = ke;
        } else {
            lift += (kl - lift) * kf;
            ext += (ke - ext) * kf;
        }
        whoosh = move == KICK && prog > 1.3f && prog < 2.5f ? 1f - Math.abs(prog - 1.9f) / 0.6f : 0f;
    }

    private void startMove(float rel, float phase) {
        combo = (combo + 1) % COMBO.length;
        move = COMBO[combo];
        big = rel >= 1.15f;
        // Rest the move on the guard nearest where the oar is now, so the angle never jumps a turn.
        base = GUARD + TWO_PI * Math.round((angle - GUARD) / TWO_PI);
        if (Math.abs(base) > 30f) {
            float k = TWO_PI * Math.round(base / TWO_PI);
            base -= k;
            angle -= k;
            for (int i = 0; i < TN; i++) {
                sA[i] -= k;
            }
        }
        prog = 0f;
        armed = false;
        timed = false;
        phaseTop = phase;
        dropIncoming();
    }

    private float pathAngle(float p) {
        int m = move;
        if (p <= 1f) {
            return base + WIND[m] * smooth(p);
        }
        float a = base + WIND[m];
        if (p <= 2f) {
            float q = p - 1f;
            return a + STRIKE[m] * q * q;
        }
        a += STRIKE[m];
        if (p <= 3f) {
            float q = 1f - (p - 2f);
            return a + FOLLOW[m] * (1f - q * q);
        }
        a += FOLLOW[m];
        return a + RETURN[m] * smooth(Math.min(1f, p - 3f));
    }

    private static float landmarks(float[] v, float p) {
        if (p <= 1f) {
            return v[1] * smooth(p);
        }
        if (p <= 2f) {
            float q = p - 1f;
            return v[1] + (v[2] - v[1]) * q * q;
        }
        if (p <= 3f) {
            return v[2] + (v[3] - v[2]) * smooth(p - 2f);
        }
        return v[3] * (1f - smooth(Math.min(1f, p - 3f)));
    }

    /**
     * The swing landed (DungeonGame.doSwing, the same call that runs the floor's onSwing). Without a
     * stroke phase - the counter fallback - the move plays on a timer instead.
     */
    void onSwing(float power, float knock, double now) {
        this.power = power;
        this.knock = knock;
        big = power >= 1.15f;
        if (prog >= 3f && lastPhase < 0.2f) {
            startMove(power, lastPhase);
        }
        if (prog < 1.2f) {
            timed = true;
        }
        swat();
    }

    boolean striking() {
        return prog > 1f && prog < 3f;
    }

    /** The seated oar's slap: rises into contact, holds through the follow, settles in the recovery. */
    float slap() {
        if (prog <= 1f) {
            return 0f;
        }
        if (prog <= 2f) {
            float q = prog - 1f;
            return q * q;
        }
        if (prog <= 3f) {
            return 1f;
        }
        return 1f - smooth(Math.min(1f, (prog - 3f) * 2.2f));
    }

    /** A leaping strike, 0..1: off the ground late in the wind-up, highest just before contact, down by the end of the follow-through. */
    float hop() {
        float q = (prog - 0.5f) / 2.5f;
        if (q <= 0f || q >= 1f) {
            return 0f;
        }
        return (float) Math.sin(Math.PI * q);
    }

    /** Where the blade (or the foot, for a kick) meets a target, from the hero's feet, at hero scale s. */
    float contactDX(float s) {
        return move == KICK ? 160f * s : 228f * s;
    }

    float contactDY(float s) {
        return move == KICK ? -96f * s : -92f * s;
    }

    /** Hand the pose to the hero for an ARMS_WEAPON draw, with the HUD ceiling in the same canvas space. */
    void pose(DungeonHero h, float ceiling) {
        sceneSpace = true;
        h.swinger = this;
        h.weaponAngle = angle;
        h.weaponCeiling = ceiling;
        h.weaponLean = lean;
        h.weaponDash = dash;
        h.kickLift = lift;
        h.kickExt = ext;
        h.kickWhoosh = whoosh;
    }

    /** As {@link #pose}, for a hero drawn inside some other transform (the rodeo): no sparks. */
    void poseLocal(DungeonHero h, float ceiling) {
        pose(h, ceiling);
        sceneSpace = false;
    }

    // ================================================================= the smear

    /**
     * Records this frame's weapon and draws the smear of the last ~0.1 s behind it, but only while a
     * strike is fast: the slow return home never smears. Called by DungeonHero just before it draws
     * the oar, in whatever canvas space the hero is in. {@code floored} means the blade is touching
     * the floor, which throws sparks.
     */
    void trail(Canvas c, float px, float py, float a, float r, float s, boolean floored, double now,
               float floorY, float ceilY) {
        int idx;
        int last = (sHead + TN - 1) % TN;
        if (sCount > 0 && sT[last] == now) {
            idx = last;
        } else {
            idx = sHead;
            sHead = (sHead + 1) % TN;
            if (sCount < TN) {
                sCount++;
            }
        }
        sX[idx] = px;
        sY[idx] = py;
        sA[idx] = a;
        sR[idx] = r;
        sT[idx] = now;
        if (prog < 1.1f || prog > 3.3f) {
            return;
        }
        int old = -1;
        for (int k = sCount - 1; k >= 1; k--) {
            int j = (idx - k + TN) % TN;
            if (now - sT[j] <= TRAIL_T) {
                old = j;
                break;
            }
        }
        if (old < 0) {
            return;
        }
        float a0 = sA[old];
        float span = a - a0;
        float mag = Math.abs(span);
        if (mag < 0.6f) {
            return;
        }
        float fade = Math.min(1f, (mag - 0.6f) / 0.7f);
        if (prog > 3f) {
            fade *= Math.max(0f, 1f - (prog - 3f) / 0.3f);
        }
        if (fade < 0.05f) {
            return;
        }
        int steps = Math.max(3, Math.min(12, (int) Math.ceil(mag / 0.16f)));
        int outer = big ? 0xFFFFB83A : 0xFF7FF0DC;
        int inner = big ? 0xFFD9781E : 0xFF2FA898;
        int core = big ? 0xFFFFF6D0 : 0xFFFFFFFF;
        float w0 = (big ? 38f : 30f) * s * fade;
        float ax = sX[old];
        float ay = sY[old];
        float ar = sR[old];
        // Two passes over the same arc - a darker band along the shaft, then the bright tip band
        // and its white core - so the smear covers the whole blade's sweep, not just a thin line.
        for (int pass = 0; pass < 2; pass++) {
            float inset = pass == 0 ? 54f * s : 16f * s;
            float prevX = 0;
            float prevY = 0;
            for (int k = 0; k <= steps; k++) {
                float f = k / (float) steps;
                float aa = a0 + span * f;
                float cx = ax + (px - ax) * f;
                float cy = ay + (py - ay) * f;
                float cs = (float) Math.cos(aa);
                float sn = (float) Math.sin(aa);
                float rr = ar + (r - ar) * f;
                // Never smear through the floor or up under the HUD, where the blade itself cannot go.
                if (sn > 0.05f) {
                    rr = Math.min(rr, (floorY - cy) / sn);
                } else if (sn < -0.05f) {
                    rr = Math.min(rr, (cy - ceilY) / -sn);
                }
                rr -= inset;
                float x = cx + cs * rr;
                float y = cy + sn * rr;
                if (k > 0) {
                    // Opaque, tapering to a point at the tail: a smear frame, not a string of beads.
                    float wk = 0.12f + 0.88f * f;
                    if (pass == 0) {
                        line.setStrokeWidth(w0 * 0.8f * wk);
                        line.setColor(inner);
                        c.drawLine(prevX, prevY, x, y, line);
                    } else {
                        line.setStrokeWidth(w0 * wk);
                        line.setColor(outer);
                        c.drawLine(prevX, prevY, x, y, line);
                        line.setStrokeWidth(w0 * 0.38f * wk);
                        line.setColor(core);
                        c.drawLine(prevX, prevY, x, y, line);
                    }
                }
                prevX = x;
                prevY = y;
            }
        }
        if (floored && sceneSpace && parts != null) {
            float tx = px + (float) Math.cos(a) * (r - 6f * s);
            float ty = py + (float) Math.sin(a) * (r - 6f * s);
            for (int k = 0; k < 2; k++) {
                parts.spawn(tx, ty, ((float) Math.random() - 0.2f) * 420f * s, -180f * s - (float) Math.random() * 260f * s,
                        0.45f, (3f + (float) Math.random() * 3f) * s, k == 0 ? 0xFFFFE08A : 0xFFFF9A3A, true);
            }
        }
    }

    // ================================================================= what it hit

    /** A flash where a hit landed: a starburst, a ring and a glow, bigger for a bigger stroke. */
    void impact(float x, float y) {
        int i = iNext;
        iNext = (iNext + 1) % IN;
        iX[i] = x;
        iY[i] = y;
        iSz[i] = 0.72f + 0.6f * knock;
        iRot[i] = (float) Math.random() * 0.8f;
        iBig[i] = big;
        iT[i] = lastNow;
    }

    private double lastNow;

    void drawImpacts(Canvas c, double now) {
        for (int i = 0; i < IN; i++) {
            float a = (float) (now - iT[i]);
            if (a < 0f || a > IMPACT_LEN) {
                continue;
            }
            float k = a / IMPACT_LEN;
            float inv = 1f - k;
            float e = 1f - inv * inv * inv;
            float sz = iSz[i] * u;
            float x = iX[i];
            float y = iY[i];
            boolean b = iBig[i];
            Fx.glow(c, x, y, (70f + 70f * e) * sz, ((int) (inv * (b ? 0xB0 : 0x90)) << 24) | (b ? 0xFFC23A : 0xFFFFFF));
            int ray = b ? 0xFFFFC23A : 0xFFFFF4D6;
            int al = (int) (inv * 255f);
            line.setColor((al << 24) | (ray & 0x00FFFFFF));
            line.setStrokeWidth((11f * inv + 2f) * sz);
            for (int r = 0; r < 8; r++) {
                double ang = iRot[i] + r * Math.PI / 4;
                float cs = (float) Math.cos(ang);
                float sn = (float) Math.sin(ang);
                float r0 = (14f + 50f * e) * sz;
                float r1 = (36f + 128f * e) * sz * ((r & 1) == 0 ? 1f : 0.62f);
                c.drawLine(x + cs * r0, y + sn * r0, x + cs * r1, y + sn * r1, line);
            }
            ring.setColor((al << 24) | (b ? 0xFF5A36 : 0x7FF0DC));
            ring.setStrokeWidth(Math.max(1f, 8f * inv * sz));
            c.drawCircle(x, y, (20f + 104f * e) * sz, ring);
            fill.setColor((al << 24) | 0xFFFFFF);
            c.drawCircle(x, y, (30f * inv + 4f) * sz, fill);
        }
    }

    /**
     * Re-aims creatures this swing has just sent flying (FLY with t == 0) by how hard the stroke was
     * against the rower's own envelope: a soft stroke pops them a short tumble away, a big one rockets
     * them off screen spinning. FLY is already out of play - this changes how they leave, never whether
     * or when they count. Time in the air stays about what it was (1.3 - 2 s before the pool culls
     * them), so the pool is no fuller than before. The direction follows the move: a chop drives them
     * long and flat-ish, an uppercut launches them high, a kick sends them low and fast.
     */
    void fling(DungeonMobs m, float uu) {
        float k = knock;
        for (int i = 0; i < DungeonMobs.MAX; i++) {
            if (m.state[i] != DungeonMobs.FLY || m.t[i] != 0f) {
                continue;
            }
            float vx;
            float vy;
            if (move == UPPER) {
                vx = 480f + 620f * k;
                vy = -(900f + 440f * k);
            } else if (move == KICK) {
                vx = 880f + 800f * k;
                vy = -(560f + 380f * k);
            } else {
                vx = 680f + 800f * k;
                vy = -(720f + 520f * k);
            }
            float r = 0.9f + 0.2f * (float) Math.random();
            m.vx[i] = vx * uu * r;
            m.vy[i] = vy * uu * (1.1f - 0.2f * (r - 0.9f) * 5f);
            m.vr[i] = (Math.random() < 0.5 ? -1f : 1f) * (420f + 900f * k);
        }
    }

    /** Speed lines streaming behind something that has just been hit, in its direction of travel. */
    void streaks(Canvas c, float x, float y, float vx, float vy, float age) {
        if (age > 0.7f) {
            return;
        }
        float sp = (float) Math.sqrt(vx * vx + vy * vy);
        if (sp < 1f) {
            return;
        }
        float ux = vx / sp;
        float uy = vy / sp;
        float len = Math.min(190f * u, sp * 0.1f);
        int al = (int) (200f * (1f - age / 0.7f));
        line.setColor((al << 24) | 0xFFFFFF);
        line.setStrokeWidth(6f * u);
        for (int k = -1; k <= 1; k++) {
            float ox = -uy * k * 20f * u;
            float oy = ux * k * 20f * u;
            float l = len * (k == 0 ? 1f : 0.65f);
            float sx = x + ox - ux * 34f * u;
            float sy = y + oy - uy * 34f * u;
            c.drawLine(sx, sy, sx - ux * l, sy - uy * l, line);
        }
    }

    /** Is anything standing, walking or latched within a swing's reach? (Read-only.) */
    static boolean threat(DungeonMobs m, float heroX, float reachMin, float reachMax) {
        for (int i = 0; i < DungeonMobs.MAX; i++) {
            int s = m.state[i];
            if (s == DungeonMobs.LATCH) {
                return true;
            }
            if ((s == DungeonMobs.HOLD || s == DungeonMobs.WALK) && m.x[i] >= heroX + reachMin
                    && m.x[i] <= heroX + reachMax) {
                return true;
            }
        }
        return false;
    }

    // ================================================================= things thrown at the swing

    /**
     * Throw a prop at the contact point. Its flight is paced by the stroke phase, not a clock, so it
     * arrives exactly as the blade does; a drive that never lands lets it drop.
     */
    void pitch(int kind, float fromX, float fromY, float toX, float toY, float arc) {
        int slot = -1;
        for (int i = 0; i < JN; i++) {
            if (jState[i] == J_NONE) {
                slot = i;
                break;
            }
        }
        if (slot < 0) {
            return;
        }
        jKind[slot] = kind;
        jState[slot] = J_IN;
        jFx[slot] = fromX;
        jFy[slot] = fromY;
        jTx[slot] = toX;
        jTy[slot] = toY;
        jArc[slot] = arc;
        jK0[slot] = drive();
        jx[slot] = fromX;
        jy[slot] = fromY;
        jRot[slot] = (float) Math.random() * 360f;
        jVr[slot] = ((float) Math.random() - 0.5f) * 360f;
        jAge[slot] = 0f;
    }

    /** 0 at the catch .. 1 at contact, never backwards within a stroke. */
    private float drive() {
        return prog >= 2f ? 1f : clamp01(phaseTop / P_HIT);
    }

    private float inK(int i) {
        float k0 = jK0[i];
        return clamp01((drive() - k0) / Math.max(0.05f, 1f - k0));
    }

    private void drop(int i) {
        jState[i] = J_FLY;
        jvx[i] = (jTx[i] - jFx[i]) * 0.5f;
        jvy[i] = 0f;
        jAge[i] = 0.4f;
    }

    private void dropIncoming() {
        for (int i = 0; i < JN; i++) {
            if (jState[i] == J_IN) {
                drop(i);
            }
        }
    }

    private void swat() {
        for (int i = 0; i < JN; i++) {
            if (jState[i] != J_IN) {
                continue;
            }
            if (inK(i) < 0.45f) {
                drop(i);
                continue;
            }
            float k = knock;
            float vx;
            float vy;
            if (move == UPPER) {
                vx = 360f + 480f * k;
                vy = -(820f + 640f * k);
            } else if (move == KICK) {
                vx = 820f + 820f * k;
                vy = -(320f + 300f * k);
            } else {
                vx = 640f + 820f * k;
                vy = -(260f + 380f * k);
            }
            float r = 0.9f + 0.2f * (float) Math.random();
            jvx[i] = vx * u * r;
            jvy[i] = vy * u * r;
            jVr[i] = (Math.random() < 0.5 ? -1f : 1f) * (500f + 900f * k);
            jState[i] = J_FLY;
            jAge[i] = 0f;
            impact(jx[i], jy[i]);
            if (parts != null) {
                parts.burst(jx[i], jy[i], 6 + Math.round(8 * k), 380f * u, 0.6f, 5f * u, J_COLOUR[jKind[i]], true);
            }
        }
    }

    /** World step for the props, with the world's (hit-stop aware) dt. */
    void stepProps(float dt, float uu, float w, float h) {
        u = uu;
        for (int i = 0; i < JN; i++) {
            int st = jState[i];
            if (st == J_NONE) {
                continue;
            }
            jAge[i] += dt;
            jRot[i] += jVr[i] * dt;
            if (st == J_IN) {
                float k = inK(i);
                jx[i] = jFx[i] + (jTx[i] - jFx[i]) * k;
                jy[i] = jFy[i] + (jTy[i] - jFy[i]) * k - jArc[i] * 4f * k * (1f - k);
                if (jAge[i] > 1.8f) {
                    drop(i);
                }
            } else {
                jx[i] += jvx[i] * dt;
                jy[i] += jvy[i] * dt;
                jvy[i] += 1900f * uu * dt;
                if (jy[i] > h + 200f * uu || jx[i] > w + 200f * uu || jx[i] < -200f * uu || jAge[i] > 3f) {
                    jState[i] = J_NONE;
                }
            }
        }
    }

    void drawProps(Canvas c) {
        for (int i = 0; i < JN; i++) {
            if (jState[i] == J_NONE) {
                continue;
            }
            if (jState[i] == J_FLY && jAge[i] < 0.4f) {
                streaks(c, jx[i], jy[i], jvx[i], jvy[i], jAge[i]);
            }
            float s = u * 1.15f;
            c.save();
            c.translate(jx[i], jy[i]);
            c.rotate(jRot[i]);
            int col = J_COLOUR[jKind[i]];
            switch (jKind[i]) {
                case J_PAPER:
                    circle(c, 0, 0, 19f * s, col);
                    stroke(c, -10f * s, -6f * s, 8f * s, -2f * s, 3f * s, 0xFFB8B4AC);
                    stroke(c, -6f * s, 7f * s, 10f * s, 4f * s, 3f * s, 0xFFB8B4AC);
                    break;
                case J_MUG:
                    stroke(c, 14f * s, -8f * s, 22f * s, 6f * s, 6f * s, col);
                    rrect(c, -16f * s, -20f * s, 16f * s, 20f * s, 6f * s, col);
                    rrect(c, -13f * s, -18f * s, 13f * s, -11f * s, 3f * s, 0xFF5A3A24);
                    rect(c, -16f * s, 2f * s, 16f * s, 8f * s, 0xFFE8433A);
                    break;
                case J_STAPLER:
                    rrect(c, -28f * s, -6f * s, 28f * s, 8f * s, 4f * s, 0xFF3E4450);
                    rrect(c, -26f * s, -18f * s, 24f * s, -6f * s, 6f * s, col);
                    break;
                case J_TOMATO:
                    circle(c, 0, 0, 21f * s, col);
                    circle(c, -7f * s, -7f * s, 6f * s, 0xFFFF8A7A);
                    stroke(c, -9f * s, -20f * s, 9f * s, -20f * s, 5f * s, 0xFF3A9A3A);
                    stroke(c, 0, -26f * s, 0, -18f * s, 4f * s, 0xFF3A9A3A);
                    break;
                case J_CAN:
                    rrect(c, -13f * s, -24f * s, 13f * s, 24f * s, 6f * s, col);
                    rect(c, -13f * s, -6f * s, 13f * s, 6f * s, 0xFF1E3A1E);
                    rect(c, -11f * s, -24f * s, 11f * s, -19f * s, 0xFFC8CCD8);
                    break;
                case J_FINGER:
                    rrect(c, -18f * s, -4f * s, 18f * s, 26f * s, 8f * s, col);
                    rrect(c, -7f * s, -34f * s, 7f * s, 0, 7f * s, col);
                    rect(c, -18f * s, 18f * s, 18f * s, 24f * s, 0xFFFFD34A);
                    break;
                case J_ROCK:
                    circle(c, 0, 0, 22f * s, col);
                    circle(c, -12f * s, -10f * s, 14f * s, 0xFF8C80A0);
                    circle(c, 12f * s, 8f * s, 12f * s, 0xFF5E5470);
                    break;
                case J_SKULL:
                    circle(c, 0, -4f * s, 20f * s, col);
                    rrect(c, -11f * s, 8f * s, 11f * s, 22f * s, 4f * s, col);
                    circle(c, -7f * s, -4f * s, 5.5f * s, 0xFF2A2430);
                    circle(c, 8f * s, -4f * s, 5.5f * s, 0xFF2A2430);
                    break;
                case J_BRICK:
                    rrect(c, -30f * s, -15f * s, 30f * s, 15f * s, 5f * s, col);
                    stroke(c, -26f * s, 0, 26f * s, 0, 2.5f * s, 0xFFB0542A);
                    stroke(c, 0, -13f * s, 0, 0, 2.5f * s, 0xFFB0542A);
                    break;
                default:
                    rf.set(-26f * s, -14f * s, 26f * s, 18f * s);
                    fill.setColor(col);
                    c.drawOval(rf, fill);
                    circle(c, -24f * s, -12f * s, 12f * s, col);
                    circle(c, -26f * s, -26f * s, 5f * s, 0xFFE8433A);
                    stroke(c, -36f * s, -12f * s, -46f * s, -10f * s, 5f * s, 0xFFFF8A2A);
                    break;
            }
            c.restore();
        }
    }

    private void circle(Canvas c, float x, float y, float r, int col) {
        fill.setColor(col);
        c.drawCircle(x, y, r, fill);
    }

    private void rect(Canvas c, float l, float t, float r, float b, int col) {
        fill.setColor(col);
        c.drawRect(l, t, r, b, fill);
    }

    private void rrect(Canvas c, float l, float t, float r, float b, float rad, int col) {
        fill.setColor(col);
        rf.set(l, t, r, b);
        c.drawRoundRect(rf, rad, rad, fill);
    }

    private void stroke(Canvas c, float x1, float y1, float x2, float y2, float w, int col) {
        line.setColor(col);
        line.setStrokeWidth(w);
        c.drawLine(x1, y1, x2, y2, line);
    }
}

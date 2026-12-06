package com.codex.waterrowerdiagnostic;

/**
 * Monsters that come at the hero from the right, for the floors where every drive is a swing.
 *
 * <p>The rule that makes the rowing the game: a monster walks in, then HOLDS in front of the hero
 * taunting for a few seconds. Any swing that lands while it is in reach sends it flying. Rest, and
 * it lunges and latches on - chewing fans away until the next drive knocks it off. So at 25 spm
 * every stroke is a bonk, and stopping is visible within seconds.
 *
 * <p>Plain arrays, fixed size: nothing is allocated after construction. The floors draw each type
 * themselves; this only moves them.
 */
final class DungeonMobs {

    static final int MAX = 10;
    static final int NONE = 0;
    static final int WALK = 1;
    static final int HOLD = 2;
    static final int LATCH = 3;
    static final int FLY = 4;

    final int[] type = new int[MAX];
    final int[] state = new int[MAX];
    final float[] x = new float[MAX];
    final float[] y = new float[MAX];
    final float[] vx = new float[MAX];
    final float[] vy = new float[MAX];
    final float[] rot = new float[MAX];
    final float[] vr = new float[MAX];
    final float[] t = new float[MAX];
    final float[] hp = new float[MAX];
    final float[] maxHp = new float[MAX];
    final float[] seed = new float[MAX];
    final float[] hurt = new float[MAX];
    /** Set by {@link #hit} for the floor to react to. */
    int lastKills;
    float lastKillX;
    float lastKillY;
    int lastKillType;
    float lastHitX;
    float lastHitY;
    boolean lastHitWounded;

    void clear() {
        for (int i = 0; i < MAX; i++) {
            state[i] = NONE;
        }
    }

    int count() {
        int n = 0;
        for (int i = 0; i < MAX; i++) {
            if (state[i] != NONE && state[i] != FLY) {
                n++;
            }
        }
        return n;
    }

    int latched() {
        int n = 0;
        for (int i = 0; i < MAX; i++) {
            if (state[i] == LATCH) {
                n++;
            }
        }
        return n;
    }

    int spawn(int kind, float px, float health) {
        for (int i = 0; i < MAX; i++) {
            if (state[i] == NONE) {
                type[i] = kind;
                state[i] = WALK;
                x[i] = px;
                y[i] = 0;
                vx[i] = 0;
                vy[i] = 0;
                rot[i] = 0;
                vr[i] = 0;
                t[i] = 0;
                hp[i] = health;
                maxHp[i] = health;
                seed[i] = (float) Math.random();
                hurt[i] = 0;
                return i;
            }
        }
        return -1;
    }

    /**
     * @param scroll    px/s the world moves left (the hero's speed)
     * @param walk      px/s a monster walks on top of that
     * @param holdDist  px in front of the hero where the first one stands
     * @param holdMax   seconds it taunts before it lunges
     * @param gravity   px/s^2 for flying ones
     * @param floorW    screen width, for culling
     */
    void step(float dt, float heroX, float scroll, float walk, float holdDist, float spacing, float holdMax,
              float gravity, float floorW, float floorH) {
        for (int i = 0; i < MAX; i++) {
            int s = state[i];
            if (s == NONE) {
                continue;
            }
            t[i] += dt;
            if (hurt[i] > 0) {
                hurt[i] = Math.max(0f, hurt[i] - dt);
            }
            if (s == FLY) {
                x[i] += vx[i] * dt;
                y[i] += vy[i] * dt;
                vy[i] += gravity * dt;
                rot[i] += vr[i] * dt;
                if (x[i] > floorW + 300 || y[i] > floorH + 300 || x[i] < -400) {
                    state[i] = NONE;
                }
                continue;
            }
            // Queue slot: how many standing monsters are nearer the hero than this one.
            int ahead = 0;
            for (int j = 0; j < MAX; j++) {
                if (j != i && (state[j] == HOLD || state[j] == WALK) && x[j] < x[i]) {
                    ahead++;
                }
            }
            float slot = heroX + holdDist + spacing * ahead;
            if (s == WALK) {
                x[i] -= (scroll + walk) * dt;
                if (x[i] <= slot) {
                    x[i] = slot;
                    state[i] = HOLD;
                    t[i] = 0;
                }
            } else if (s == HOLD) {
                // Keep pace with the hero, shuffling up when the one in front goes.
                x[i] += (slot - x[i]) * Math.min(1f, dt * 3f);
                if (ahead == 0 && t[i] > holdMax) {
                    state[i] = LATCH;
                    t[i] = 0;
                }
            } else if (s == LATCH) {
                x[i] += (heroX + holdDist * 0.18f - x[i]) * Math.min(1f, dt * 10f);
            }
        }
    }

    /**
     * A swing. Everything latched, and everything standing between {@code reachMin} and
     * {@code reachMax} in front of the hero, takes {@code damage}. Returns how many went flying.
     */
    int hit(float heroX, float reachMin, float reachMax, float damage, float power) {
        lastKills = 0;
        lastHitWounded = false;
        int hits = 0;
        for (int i = 0; i < MAX; i++) {
            int s = state[i];
            boolean inReach = (s == HOLD || s == WALK) && x[i] >= heroX + reachMin && x[i] <= heroX + reachMax;
            if (s != LATCH && !inReach) {
                continue;
            }
            hits++;
            hp[i] -= damage;
            lastHitX = x[i];
            if (hp[i] <= 0) {
                state[i] = FLY;
                vx[i] = 520f + 380f * power + (float) Math.random() * 160f;
                vy[i] = -620f - 320f * power - (float) Math.random() * 120f;
                vr[i] = (Math.random() < 0.5 ? -1 : 1) * (540f + 400f * power);
                t[i] = 0;
                lastKills++;
                lastKillX = x[i];
                lastKillY = y[i];
                lastKillType = type[i];
            } else {
                // Staggered back a step, still standing.
                state[i] = HOLD;
                t[i] = 0;
                x[i] += 70f;
                hurt[i] = 0.35f;
                lastHitWounded = true;
            }
        }
        return hits;
    }
}

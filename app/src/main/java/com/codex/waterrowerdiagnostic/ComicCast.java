package com.codex.waterrowerdiagnostic;

/**
 * Characters for COMICS: people, robots, animals and creatures in every pose and expression, at
 * every shot size.
 *
 * <p>How it works. Every figure is a small rig - a pelvis, a torso that leans, a head that tilts,
 * and two-bone arms and legs placed by inverse kinematics from a per-pose table of hand and foot
 * targets measured in arm and leg lengths, so one table drives a child, a bear and a robot. The
 * parts are then drawn back to front by the figure's body plan (human, furry biped, bird, boxy
 * robot, and the special shapes: round robot, drone, fish, octopus, blob, ghost).
 *
 * <p>Everything is drawn facing right in a local frame whose origin is between the feet, +x the
 * way the figure faces, y down; a figure facing left is the same drawing under a mirror. Text is
 * never drawn inside that frame (it would come out mirrored) - the cast effects are paths.
 *
 * <p>Rules kept: all paint goes through the ComicInk helpers so the PENCIL and INK passes work;
 * there is no randomness at all - the variety between two unspecified people comes from a hash of
 * the cast id, identical in every pass; sizes come from figureH and ink.u.
 */
final class ComicCast {

    private ComicCast() {
    }

    /**
     * Draws one cast member at {@code ref.x * ink.w}, feet on {@code ink.groundY() - ref.lift * ink.h},
     * an adult {@code ink.figureH()} tall, and MUST call {@code ink.anchor(def.id, headX, headY,
     * headRadius)} so speech bubbles can point at the head.
     */
    static void draw(ComicInk ink, ComicIssue.CastDef def, ComicIssue.CastRef ref) {
        new Fig(ink, def, ref).draw();
    }

    /* ================================================================== palettes */

    private static final int[] SKINS = {
            0xFFF7D9C4, 0xFFF0C4A0, 0xFFE2AA7E, 0xFFC98B5E, 0xFFAD7048, 0xFF8D5A3B, 0xFF6E4329, 0xFF55341F};
    private static final int[] HAIRS = {
            0xFF1E1614, 0xFF3B2618, 0xFF5E3B22, 0xFF8C5A2C, 0xFFC4893D, 0xFFE6C77E, 0xFFA8432A, 0xFFA3A1A8,
            0xFF2B2530};
    private static final int[] TOPS = {
            0xFFE8483B, 0xFF3A6FD8, 0xFF2FA86E, 0xFFF0B132, 0xFF8E5BD0, 0xFFEE7A2E, 0xFF2FA4C7, 0xFFD94C8A,
            0xFF5B8C3A, 0xFFEDE6D6};
    private static final int[] BOTTOMS = {
            0xFF2B3A5C, 0xFF3F5282, 0xFF4A3A2E, 0xFF34343E, 0xFF6B5A44, 0xFF56606E, 0xFF7A3B2E, 0xFF2F4A3A};
    private static final int[] SHOES = {0xFF24242B, 0xFFF2F0EA, 0xFF6B3F22, 0xFFC23B32, 0xFF2F5FB5, 0xFF3A3A44};
    private static final int[] IRIS = {0xFF5A3A22, 0xFF3B2A1E, 0xFF4A78B8, 0xFF5E8A4A, 0xFF7A5A2E};

    private static final int EYE = 0xFF17141C;
    private static final int MOUTH = 0xFF3C1419;
    private static final int TONGUE = 0xFFE36A72;
    private static final int WHITE = 0xFFFFFFFF;
    private static final int PINK = 0xFFF2A0A8;
    private static final int GOLD = 0xFFF2C230;
    private static final int GLOW = 0xFF6FF0FF;

    static int hash(String s) {
        int h = 0x3C6EF372;
        for (int k = 0; k < s.length(); k++) {
            h = (h ^ s.charAt(k)) * 0x01000193;
        }
        h ^= h >>> 15;
        h *= 0x2C1B3C6D;
        h ^= h >>> 12;
        h *= 0x297A2D39;
        h ^= h >>> 15;
        return h & 0x7FFFFFFF;
    }

    private static String nn(String s, String d) {
        return s == null || s.isEmpty() ? d : s;
    }

    private static float rad(float deg) {
        return (float) Math.toRadians(deg);
    }

    private static float clamp(float v, float a, float b) {
        return v < a ? a : v > b ? b : v;
    }

    /* ================================================================== poses */

    private static final int RELAX = 0;
    private static final int FIST = 1;
    private static final int POINTER = 2;
    private static final int OPEN = 3;

    /**
     * A pose: hand targets relative to each shoulder in arm lengths, foot targets relative to the hip
     * in leg lengths (x) and either raised off the ground (grounded poses) or below the hip (air
     * poses), plus how far the hips drop and the body hops, the torso lean and the head tilt.
     * "F" is the far arm or leg (forward shoulder, drawn behind the body), "N" the near one.
     */
    private static final class Pose {
        String name = "stand";
        float drop;
        float hop;
        float lean;
        float tilt;
        float fhx;
        float fhy;
        float nhx;
        float nhy;
        int fBend = 1;
        int nBend = 1;
        int fHand;
        int nHand;
        float ffx;
        float ffy;
        float nfx;
        float nfy;
        int fKnee = -1;
        int nKnee = -1;
        boolean air;
        boolean talk;
        boolean chin;
        boolean seated;
        boolean row;
        boolean speed;
        boolean carry;
        boolean flying;
        boolean wave;
        boolean holdNear;
        float holdX = Float.NaN;
        float holdY;

        Pose arms(float fx, float fy, int fb, int fh, float nx, float ny, int nb, int nh) {
            fhx = fx;
            fhy = fy;
            fBend = fb;
            fHand = fh;
            nhx = nx;
            nhy = ny;
            nBend = nb;
            nHand = nh;
            return this;
        }

        Pose legs(float fx, float fy, float nx, float ny) {
            ffx = fx;
            ffy = fy;
            nfx = nx;
            nfy = ny;
            return this;
        }

        Pose hold(boolean near, float x, float y) {
            holdNear = near;
            holdX = x;
            holdY = y;
            return this;
        }
    }

    private static Pose pose(String name) {
        Pose p = new Pose();
        p.name = name;
        p.lean = 2;
        p.arms(0.12f, 0.95f, 1, RELAX, -0.10f, 0.95f, 1, RELAX).legs(0.13f, 0f, -0.11f, 0f).hold(false, 0.42f, 0.6f);
        switch (name) {
            case "walk":
                p.drop = 0.02f;
                p.lean = 6;
                p.arms(0.40f, 0.84f, 1, RELAX, -0.36f, 0.86f, 1, RELAX).legs(-0.30f, 0.06f, 0.36f, 0f)
                        .hold(false, 0.45f, 0.6f);
                break;
            case "run":
                p.drop = 0.0f;
                p.hop = 0.07f;
                p.lean = 20;
                p.tilt = -12;
                p.air = true;
                p.speed = true;
                p.arms(0.62f, 0.2f, 1, FIST, -0.6f, 0.42f, 1, FIST).legs(-0.78f, 0.42f, 0.52f, 0.66f)
                        .hold(false, Float.NaN, 0);
                break;
            case "point":
                p.lean = 0;
                p.arms(1.0f, 0.02f, 1, POINTER, 0.22f, 0.72f, 1, FIST).legs(0.22f, 0f, -0.17f, 0f)
                        .hold(true, 0.6f, 0.55f);
                break;
            case "wave":
                p.tilt = -4;
                p.wave = true;
                p.arms(0.30f, -0.82f, 1, OPEN, -0.08f, 0.95f, 1, RELAX).hold(false, Float.NaN, 0);
                break;
            case "jump":
                p.hop = 0.14f;
                p.lean = -4;
                p.tilt = -10;
                p.air = true;
                p.arms(0.36f, -0.86f, 1, FIST, -0.36f, -0.86f, -1, FIST).legs(-0.12f, 0.62f, -0.40f, 0.5f)
                        .hold(false, Float.NaN, 0);
                break;
            case "sit":
                p.drop = 0.45f;
                p.lean = -3;
                p.seated = true;
                p.arms(0.62f, 0.75f, 1, RELAX, 0.58f, 0.82f, 1, RELAX).legs(0.52f, 0f, 0.42f, 0f)
                        .hold(false, 0.55f, 0.5f);
                break;
            case "row":
                p.drop = 0.86f;
                p.lean = -20;
                p.tilt = 4;
                p.seated = true;
                p.row = true;
                p.arms(0.62f, 0.42f, 1, FIST, 0.66f, 0.46f, 1, FIST).legs(0.9f, 0.08f, 0.86f, 0.04f);
                break;
            case "fall":
                p.drop = 0.6f;
                p.lean = -62;
                p.tilt = -12;
                p.air = true;
                p.arms(0.40f, -0.85f, -1, OPEN, -0.78f, -0.35f, -1, OPEN).legs(0.75f, -0.55f, 0.55f, -0.22f)
                        .hold(false, Float.NaN, 0);
                break;
            case "cheer":
                p.hop = 0.03f;
                p.lean = -4;
                p.tilt = -12;
                p.arms(0.38f, -0.9f, 1, FIST, -0.38f, -0.9f, -1, FIST).legs(0.24f, 0f, -0.22f, 0f)
                        .hold(false, Float.NaN, 0);
                break;
            case "think":
                p.tilt = -10;
                p.chin = true;
                p.arms(0.30f, 0.72f, -1, RELAX, 0f, 0f, 1, FIST).hold(false, 0.45f, 0.55f);
                break;
            case "punch":
                p.drop = 0.07f;
                p.lean = 12;
                p.speed = true;
                p.arms(1.0f, 0.05f, 1, FIST, 0.30f, 0.45f, 1, FIST).legs(0.55f, 0f, -0.55f, 0f)
                        .hold(false, Float.NaN, 0);
                break;
            case "carry":
                p.lean = -6;
                p.carry = true;
                p.arms(0.62f, 0.5f, 1, RELAX, 0.80f, 0.48f, 1, RELAX).legs(0.12f, 0f, -0.12f, 0f)
                        .hold(false, Float.NaN, 0);
                break;
            case "crouch":
                p.drop = 0.45f;
                p.lean = 30;
                p.tilt = -24;
                p.arms(0.62f, 0.62f, 1, OPEN, 0.35f, 0.8f, 1, RELAX).legs(0.32f, 0f, -0.22f, 0f)
                        .hold(false, Float.NaN, 0);
                break;
            case "fly":
                p.hop = 0.30f;
                p.lean = 72;
                p.tilt = -52;
                p.air = true;
                p.speed = true;
                p.flying = true;
                p.arms(1.0f, -0.1f, 1, FIST, -0.72f, 0.5f, 1, OPEN).legs(-0.95f, -0.15f, -0.92f, 0.12f)
                        .hold(false, Float.NaN, 0);
                break;
            case "talk":
                p.talk = true;
                p.arms(0.50f, 0.55f, 1, OPEN, -0.08f, 0.95f, 1, RELAX).hold(false, Float.NaN, 0);
                break;
            default:
                break;
        }
        return p;
    }

    /* ================================================================== expressions */

    private static final int E_DOT = 0;
    private static final int E_WIDE = 1;
    private static final int E_ARC = 2;
    private static final int E_LID = 3;
    private static final int E_SLEEPY = 4;
    private static final int E_SQUEEZE = 5;

    private static final int M_LINE = 0;
    private static final int M_SMILE = 1;
    private static final int M_LAUGH = 2;
    private static final int M_SNARL = 3;
    private static final int M_O = 4;
    private static final int M_SCARED = 5;
    private static final int M_WAVY = 6;
    private static final int M_FROWN = 7;
    private static final int M_FIRM = 8;
    private static final int M_SMIRK = 9;
    private static final int M_SMALLO = 10;
    private static final int M_SHOUT = 11;
    private static final int M_TALK = 12;
    private static final int M_GRIN = 13;

    /** Body plans. */
    private static final int HUMAN = 0;
    private static final int FURRY = 1;
    private static final int BIRD = 2;
    private static final int BOXY = 3;
    private static final int ROUNDBOT = 4;
    private static final int DRONE = 5;
    private static final int FISH = 6;
    private static final int OCTO = 7;
    private static final int BLOB = 8;
    private static final int GHOST = 9;

    /* ================================================================== the figure */

    private static final class Fig {
        final ComicInk ink;
        final ComicPen pen;
        final ComicIssue.CastDef def;
        final ComicIssue.CastRef ref;
        final String type;
        final String sp;
        final String expr;
        final String hairStyle;
        final String hat;
        final String shot;
        final String holding;
        final Pose p;
        final int seed;
        final boolean colour;
        final int dir;
        final int plan;

        float H;
        float X0;
        float G;
        float LW;
        float DW;
        int lod;

        // body proportions in units of H
        float bHeadRx;
        float bHeadRy;
        float bNeck;
        float bSw;
        float bWw;
        float bHw;
        float bBelly;
        float bUa;
        float bFa;
        float bAw0;
        float bAw1;
        float bAw2;
        float bHand;
        float bTh;
        float bSh;
        float bLw0;
        float bLw1;
        float bLw2;
        float bAnkle;
        float bFoot;
        float bFootH;

        // colours
        int skin;
        int skinSh;
        int hairC;
        int hairSh;
        int topC;
        int topSh;
        int botC;
        int botSh;
        int accC;
        int accSh;
        int shoeC;
        int light;
        int browC;
        int glowC;
        int irisC;
        boolean longSleeves;
        boolean shorts;
        boolean wearsTop;
        boolean wearsBottom;

        // rig, local px
        float hipX;
        float hipY;
        float T;
        float sw;
        float ww;
        float hw;
        float A;
        float Lg;
        float hx;
        float hy;
        float rx;
        float ry;
        float headAng;
        final float[] neckB = new float[2];
        final float[] shF = new float[2];
        final float[] shN = new float[2];
        final float[] elF = new float[2];
        final float[] elN = new float[2];
        final float[] wrF = new float[2];
        final float[] wrN = new float[2];
        final float[] hpF = new float[2];
        final float[] hpN = new float[2];
        final float[] knF = new float[2];
        final float[] knN = new float[2];
        final float[] anF = new float[2];
        final float[] anN = new float[2];
        boolean holdNear;
        boolean holdsSomething;

        // face layout, head frame px
        float fcx;
        float eyeY;
        float eyeW;
        float eyeH;
        float sep;
        float farK = 0.85f;
        float mX;
        float mY;
        float mW;
        float browGap;
        float browLen;
        float browW;
        boolean screen;
        boolean noMouth;
        /** Reptile eyes: gold with a black slit (a dragon that is not smiling). */
        boolean slitEyes;
        boolean skipFarEye;
        int beakOpen;

        Fig(ComicInk ink, ComicIssue.CastDef def, ComicIssue.CastRef ref) {
            this.ink = ink;
            this.pen = ink.pen;
            this.def = def;
            this.ref = ref;
            type = nn(def.type, "person");
            sp = nn(def.species, "");
            expr = nn(ref.expr, "neutral");
            hairStyle = nn(def.hairStyle, "short");
            hat = nn(def.hat, "none");
            shot = nn(ink.shot, "wide");
            holding = nn(ref.holding, "");
            seed = hash(nn(def.id, "?"));
            p = pose(nn(ref.pose, "stand"));
            colour = ink.mode == ComicInk.Mode.COLOUR;
            dir = "left".equals(ref.face) ? -1 : 1;
            plan = planOf(type, sp);
            if (plan == BIRD && !"owl".equals(sp) && !p.flying) {
                p.lean += 12;
                p.tilt -= 6;
            }
        }

        static int planOf(String type, String sp) {
            if ("robot".equals(type)) {
                return "round".equals(sp) ? ROUNDBOT : "drone".equals(sp) ? DRONE : BOXY;
            }
            if ("animal".equals(type)) {
                switch (sp) {
                    case "bird":
                    case "gull":
                    case "duck":
                    case "owl":
                        return BIRD;
                    case "fish":
                        return FISH;
                    case "octopus":
                        return OCTO;
                    default:
                        return FURRY;
                }
            }
            if ("creature".equals(type)) {
                switch (sp) {
                    case "blob":
                        return BLOB;
                    case "ghost":
                        return GHOST;
                    case "alien":
                        return HUMAN;
                    default:
                        return FURRY;
                }
            }
            return HUMAN;
        }

        boolean has(String extra) {
            return def.extras.contains(extra);
        }

        float hf(int salt) {
            return (hash(def.id + "#" + salt) % 1000) / 1000f;
        }

        int hi(int salt, int n) {
            return hash(def.id + "#" + salt) % n;
        }

        /* ------------------------------------------------------------ path shorthands */

        void B() {
            ink.begin();
        }

        void M(float x, float y) {
            ink.moveTo(x, y);
        }

        void L(float x, float y) {
            ink.lineTo(x, y);
        }

        void Q(float cx, float cy, float x, float y) {
            ink.quadTo(cx, cy, x, y);
        }

        void C(float a, float b, float c, float d, float x, float y) {
            ink.cubicTo(a, b, c, d, x, y);
        }

        void Z() {
            ink.close();
        }

        void ovalP(float cx, float cy, float rxx, float ryy) {
            ink.ovalPath(cx - rxx, cy - ryy, cx + rxx, cy + ryy);
        }

        void oval(float cx, float cy, float rxx, float ryy, int col, float lw) {
            ovalP(cx, cy, rxx, ryy);
            ink.shape(col, lw);
        }

        void dotFill(float cx, float cy, float r, int col) {
            ovalP(cx, cy, r, r);
            ink.fillOnly(col);
        }

        /** Line weight in units from a pixel width. */
        float px(float pixels) {
            return pixels / ink.u;
        }

        /* ------------------------------------------------------------ the whole figure */

        void draw() {
            sizeAndBody();
            colours();
            rig();
            frame();
            float pr = Math.max(rx, ry);
            if (ref.fx.contains("glow")) {
                glowFx();
            }
            if ("wide".equals(shot) && ref.lift <= 0.001f && !p.row && plan != FISH) {
                groundShadow();
            }
            pen.save();
            pen.translate(X0, G);
            pen.scale(dir, 1);
            switch (plan) {
                case FURRY:
                    drawFurry();
                    break;
                case BIRD:
                    drawBird();
                    break;
                case BOXY:
                    drawBoxy();
                    break;
                case ROUNDBOT:
                    drawRoundBot();
                    break;
                case DRONE:
                    drawDrone();
                    break;
                case FISH:
                    drawFish();
                    break;
                case OCTO:
                    drawOcto();
                    break;
                case BLOB:
                    drawBlob();
                    break;
                case GHOST:
                    drawGhost();
                    break;
                default:
                    drawHuman();
                    break;
            }
            pen.restore();
            ink.anchor(def.id, X0 + dir * hx, G + hy, pr * 1.05f);
            held();
            castFx();
        }

        /* ------------------------------------------------------------ size, body, colours */

        void sizeAndBody() {
            boolean child = "child".equals(def.size);
            boolean big = "big".equals(def.size);
            float base;
            switch (sp) {
                case "cat": base = 0.66f; break;
                case "dog": base = 0.72f; break;
                case "fox": base = 0.70f; break;
                case "bear": base = 0.95f; break;
                case "rabbit": base = 0.62f; break;
                case "frog": base = 0.48f; break;
                case "bird": base = 0.56f; break;
                case "gull": base = 0.64f; break;
                case "duck": base = 0.56f; break;
                case "owl": base = 0.6f; break;
                case "fish": base = 0.52f; break;
                case "octopus": base = 0.62f; break;
                case "blob": base = 0.56f; break;
                case "ghost": base = 0.74f; break;
                case "dragon": base = 0.76f; break;
                case "alien": base = 0.80f; break;
                case "monster": base = 1.06f; break;
                case "boxy": base = 0.86f; break;
                case "round": base = 0.62f; break;
                case "drone": base = 0.52f; break;
                default: base = 1f; break;
            }
            if ("robot".equals(type) && plan == BOXY && !"boxy".equals(sp)) {
                base = 0.86f;
            }
            float sz;
            if (plan == HUMAN && !"alien".equals(sp)) {
                sz = child ? 0.68f : big ? 1.14f : 1f;
            } else {
                sz = child ? 0.75f : big ? 1.25f : 1f;
            }
            H = ink.figureH() * base * sz;
            float build = 0.92f + 0.2f * hf(1);

            // defaults: adult human
            bHeadRx = 0.097f;
            bHeadRy = 0.105f;
            bNeck = 0.028f;
            bSw = 0.105f;
            bWw = 0.085f;
            bHw = 0.088f;
            bBelly = 0f;
            bUa = 0.16f;
            bFa = 0.15f;
            bAw0 = 0.043f;
            bAw1 = 0.035f;
            bAw2 = 0.029f;
            bHand = 0.039f;
            bTh = 0.235f;
            bSh = 0.215f;
            bLw0 = 0.057f;
            bLw1 = 0.045f;
            bLw2 = 0.034f;
            bAnkle = 0.03f;
            bFoot = 0.085f;
            bFootH = 0.035f;
            switch (plan) {
                case HUMAN:
                    if ("alien".equals(sp)) {
                        bHeadRx = 0.135f;
                        bHeadRy = 0.15f;
                        bNeck = 0.035f;
                        bSw = 0.085f;
                        bWw = 0.07f;
                        bHw = 0.075f;
                        bAw0 = 0.026f;
                        bAw1 = 0.021f;
                        bAw2 = 0.018f;
                        bHand = 0.03f;
                        bTh = 0.2f;
                        bSh = 0.19f;
                        bLw0 = 0.034f;
                        bLw1 = 0.026f;
                        bLw2 = 0.021f;
                    } else if (child) {
                        bHeadRx = 0.118f;
                        bHeadRy = 0.128f;
                        bNeck = 0.024f;
                        bSw = 0.098f;
                        bWw = 0.085f;
                        bHw = 0.085f;
                        bUa = 0.14f;
                        bFa = 0.13f;
                        bAw0 = 0.05f;
                        bAw1 = 0.042f;
                        bAw2 = 0.036f;
                        bHand = 0.047f;
                        bTh = 0.2f;
                        bSh = 0.19f;
                        bLw0 = 0.064f;
                        bLw1 = 0.053f;
                        bLw2 = 0.043f;
                        bAnkle = 0.032f;
                        bFoot = 0.105f;
                        bFootH = 0.046f;
                    } else if (big) {
                        bHeadRx = 0.09f;
                        bHeadRy = 0.098f;
                        bSw = 0.142f;
                        bWw = 0.14f;
                        bHw = 0.122f;
                        bBelly = 0.035f;
                        bAw0 = 0.057f;
                        bAw1 = 0.047f;
                        bAw2 = 0.037f;
                        bHand = 0.043f;
                        bLw0 = 0.072f;
                        bLw1 = 0.057f;
                        bLw2 = 0.042f;
                        bFoot = 0.095f;
                        bFootH = 0.04f;
                    }
                    break;
                case FURRY:
                    bHeadRx = 0.16f;
                    bHeadRy = 0.15f;
                    bNeck = 0.0f;
                    bSw = 0.11f;
                    bWw = 0.122f;
                    bHw = 0.112f;
                    bBelly = 0.02f;
                    bUa = 0.13f;
                    bFa = 0.12f;
                    bAw0 = 0.044f;
                    bAw1 = 0.038f;
                    bAw2 = 0.034f;
                    bHand = 0.043f;
                    bTh = 0.16f;
                    bSh = 0.15f;
                    bLw0 = 0.062f;
                    bLw1 = 0.052f;
                    bLw2 = 0.046f;
                    bAnkle = 0.03f;
                    bFoot = 0.11f;
                    bFootH = 0.05f;
                    if ("bear".equals(sp)) {
                        bHeadRx = 0.15f;
                        bHeadRy = 0.14f;
                        bSw = 0.145f;
                        bWw = 0.16f;
                        bHw = 0.14f;
                        bBelly = 0.04f;
                        bAw0 = 0.056f;
                        bAw1 = 0.05f;
                        bAw2 = 0.046f;
                        bHand = 0.052f;
                        bLw0 = 0.074f;
                        bLw1 = 0.064f;
                        bLw2 = 0.058f;
                    } else if ("frog".equals(sp)) {
                        bHeadRx = 0.215f;
                        bHeadRy = 0.145f;
                        bSw = 0.13f;
                        bWw = 0.165f;
                        bHw = 0.15f;
                        bBelly = 0.03f;
                        bTh = 0.13f;
                        bSh = 0.12f;
                        bLw0 = 0.05f;
                        bLw1 = 0.04f;
                        bLw2 = 0.034f;
                        bFoot = 0.12f;
                    } else if ("rabbit".equals(sp)) {
                        bHeadRx = 0.145f;
                        bHeadRy = 0.15f;
                        bFoot = 0.13f;
                    } else if ("dragon".equals(sp)) {
                        bHeadRx = 0.14f;
                        bHeadRy = 0.13f;
                        bSw = 0.12f;
                        bWw = 0.14f;
                        bHw = 0.13f;
                        bBelly = 0.03f;
                    } else if ("monster".equals(sp)) {
                        bHeadRx = 0.14f;
                        bHeadRy = 0.13f;
                        bNeck = -0.04f;
                        bSw = 0.19f;
                        bWw = 0.2f;
                        bHw = 0.16f;
                        bBelly = 0.02f;
                        bUa = 0.2f;
                        bFa = 0.19f;
                        bAw0 = 0.06f;
                        bAw1 = 0.052f;
                        bAw2 = 0.047f;
                        bHand = 0.058f;
                        bTh = 0.14f;
                        bSh = 0.13f;
                        bLw0 = 0.08f;
                        bLw1 = 0.07f;
                        bLw2 = 0.062f;
                        bFoot = 0.12f;
                        bFootH = 0.055f;
                    } else if ("fox".equals(sp)) {
                        bWw = 0.105f;
                        bHw = 0.1f;
                    }
                    break;
                case BIRD:
                    bHeadRx = 0.13f;
                    bHeadRy = 0.13f;
                    bNeck = 0.0f;
                    bSw = 0.15f;
                    bWw = 0.2f;
                    bHw = 0.15f;
                    bUa = 0.17f;
                    bFa = 0.16f;
                    bAw0 = 0.05f;
                    bAw1 = 0.055f;
                    bAw2 = 0.05f;
                    bHand = 0.04f;
                    bTh = 0.1f;
                    bSh = 0.1f;
                    bLw0 = 0.022f;
                    bLw1 = 0.016f;
                    bLw2 = 0.014f;
                    bAnkle = 0.02f;
                    bFoot = 0.1f;
                    bFootH = 0.02f;
                    if ("gull".equals(sp)) {
                        bHeadRx = 0.13f;
                        bHeadRy = 0.125f;
                        bSw = 0.13f;
                        bWw = 0.165f;
                        bHw = 0.13f;
                        bTh = 0.13f;
                        bSh = 0.12f;
                    } else if ("owl".equals(sp)) {
                        bHeadRx = 0.2f;
                        bHeadRy = 0.17f;
                        bNeck = -0.07f;
                        bSw = 0.17f;
                        bWw = 0.22f;
                        bHw = 0.17f;
                        bTh = 0.07f;
                        bSh = 0.07f;
                    } else if ("duck".equals(sp)) {
                        bHeadRx = 0.135f;
                        bHeadRy = 0.135f;
                        bWw = 0.22f;
                        bHw = 0.17f;
                        bTh = 0.075f;
                        bSh = 0.07f;
                        bFoot = 0.13f;
                    }
                    break;
                case BOXY:
                    bHeadRx = 0.12f;
                    bHeadRy = 0.1f;
                    bNeck = 0.045f;
                    bSw = 0.14f;
                    bWw = 0.125f;
                    bHw = 0.12f;
                    bUa = 0.15f;
                    bFa = 0.14f;
                    bAw0 = 0.026f;
                    bAw1 = 0.026f;
                    bAw2 = 0.026f;
                    bHand = 0.04f;
                    bTh = 0.19f;
                    bSh = 0.18f;
                    bLw0 = 0.034f;
                    bLw1 = 0.034f;
                    bLw2 = 0.034f;
                    bAnkle = 0.04f;
                    bFoot = 0.11f;
                    bFootH = 0.055f;
                    break;
                default:
                    // the special plans size their own bodies; arms use these
                    bUa = 0.14f;
                    bFa = 0.13f;
                    bAw0 = 0.03f;
                    bAw1 = 0.026f;
                    bAw2 = 0.022f;
                    bHand = 0.035f;
                    break;
            }
            if (plan == HUMAN && !"alien".equals(sp)) {
                bSw *= build;
                bWw *= build;
                bHw *= build;
            }
            float shotScale = ink.figureH() / (ink.h * 0.58f);
            float sizeScale = H / ink.figureH();
            LW = 2.35f * (float) Math.pow(shotScale, 0.42f) * (float) Math.pow(Math.max(0.4f, sizeScale), 0.18f);
            DW = LW * 0.62f;
            float headPx = Math.max(bHeadRx, bHeadRy) * H;
            if (plan == FISH || plan == OCTO || plan == BLOB || plan == GHOST || plan == ROUNDBOT || plan == DRONE) {
                headPx = 0.2f * H;
            }
            lod = headPx < 32 ? 0 : headPx < 85 ? 1 : 2;
        }

        int defaultFur() {
            switch (sp) {
                case "cat": {
                    int[] c = {0xFFE8933A, 0xFF8E8E98, 0xFF3A353D, 0xFFE9D9BF};
                    return c[hi(11, c.length)];
                }
                case "dog": {
                    int[] c = {0xFFC98B4F, 0xFF8A5A33, 0xFFF0E8DA, 0xFFD9B27A};
                    return c[hi(11, c.length)];
                }
                case "fox": return 0xFFE36E26;
                case "bear": {
                    int[] c = {0xFF7A5232, 0xFF5B3D26, 0xFFB98A55};
                    return c[hi(11, c.length)];
                }
                case "rabbit": {
                    int[] c = {0xFFEDE8E2, 0xFFB08C6C, 0xFF9C9AA2};
                    return c[hi(11, c.length)];
                }
                case "frog": return 0xFF5DB548;
                case "bird": return 0xFF3E7FD6;
                case "gull": return 0xFFF6F6F2;
                case "duck": return 0xFFF7CF3A;
                case "owl": return 0xFF8A6440;
                case "fish": return 0xFFF08A2C;
                case "octopus": return 0xFFC2569B;
                case "blob": return 0xFF7ED957;
                case "ghost": return 0xFFEEF4FF;
                case "dragon": return 0xFFD9453B;
                case "alien": return 0xFF8CD65A;
                case "monster": {
                    // never the big blue horned one from the films
                    int[] c = {0xFF8E6CC9, 0xFFE58A3A, 0xFF5BAF6A, 0xFFD9505F};
                    return c[hi(11, c.length)];
                }
                case "round": return 0xFFF2F2F2;
                case "drone": return 0xFFE8483B;
                default: return 0xFF9AA7B8;
            }
        }

        void colours() {
            int fur;
            switch (plan) {
                case HUMAN:
                    if ("alien".equals(sp)) {
                        skin = def.skin != 0 ? def.skin : defaultFur();
                        topC = def.top != 0 ? def.top : 0xFF8E5BD0;
                        botC = def.bottom != 0 ? def.bottom : shade(topC, -0.25f);
                    } else {
                        skin = def.skin != 0 ? def.skin : SKINS[hi(2, SKINS.length)];
                        topC = def.top != 0 ? def.top : TOPS[hi(4, TOPS.length)];
                        botC = def.bottom != 0 ? def.bottom : BOTTOMS[hi(5, BOTTOMS.length)];
                    }
                    hairC = def.hair != 0 ? def.hair : HAIRS[hi(3, HAIRS.length)];
                    if (def.hair == 0 && (has("beard") || has("moustache")) && ComicInk.luminance(hairC) > 0.4f) {
                        // a pale default beard reads as a mask; facial hair defaults dark
                        int[] dark = {0, 1, 2, 6, 7, 8};
                        hairC = HAIRS[dark[hi(12, dark.length)]];
                    }
                    wearsTop = true;
                    wearsBottom = true;
                    break;
                case FURRY:
                case BIRD:
                    fur = def.skin != 0 ? def.skin : defaultFur();
                    if (plan == BIRD && def.skin == 0 && def.top != 0) {
                        fur = def.top;
                    }
                    skin = fur;
                    hairC = def.hair != 0 ? def.hair : shade(fur, -0.3f);
                    wearsTop = plan == FURRY && def.top != 0;
                    wearsBottom = plan == FURRY && def.bottom != 0;
                    if (plan == FURRY && "creature".equals(type) && def.skin == 0 && def.top != 0) {
                        skin = def.top;
                        hairC = shade(skin, -0.3f);
                        wearsTop = false;
                    }
                    topC = def.top != 0 ? def.top : skin;
                    botC = def.bottom != 0 ? def.bottom : skin;
                    break;
                default:
                    fur = def.top != 0 ? def.top : def.skin != 0 ? def.skin : defaultFur();
                    skin = fur;
                    topC = fur;
                    botC = def.bottom != 0 ? def.bottom : shade(fur, -0.2f);
                    hairC = def.hair != 0 ? def.hair : shade(fur, -0.35f);
                    break;
            }
            accC = def.accent != 0 ? def.accent : TOPS[hi(6, TOPS.length)];
            if (def.accent == 0 && accC == topC) {
                accC = TOPS[(hi(6, TOPS.length) + 3) % TOPS.length];
            }
            if (plan == BOXY || plan == ROUNDBOT || plan == DRONE) {
                glowC = def.accent != 0 ? def.accent : GLOW;
            } else {
                glowC = accC;
            }
            shoeC = def.accent != 0 ? def.accent : SHOES[hi(7, SHOES.length)];
            skinSh = shade(skin, -0.2f);
            hairSh = shade(hairC, -0.25f);
            topSh = shade(topC, -0.22f);
            botSh = shade(botC, -0.22f);
            accSh = shade(accC, -0.22f);
            light = ComicInk.mix(skin, 0xFFFFF6E8, 0.62f);
            if ("fox".equals(sp) || "bear".equals(sp) || "dog".equals(sp)) {
                light = 0xFFF6EBDD;
                if ("bear".equals(sp)) {
                    light = ComicInk.mix(skin, 0xFFF3DDBD, 0.6f);
                }
            }
            if ("frog".equals(sp)) {
                light = 0xFFD5EE95;
            }
            if ("dragon".equals(sp)) {
                light = def.accent != 0 ? def.accent : 0xFFF0B132;
            }
            int bc = plan == HUMAN ? hairC : skin;
            browC = ComicInk.luminance(bc) > 0.35f ? shade(bc, -0.55f) : shade(bc, -0.3f);
            if (plan == HUMAN && "bald".equals(hairStyle) && def.hair == 0) {
                browC = shade(skin, -0.5f);
            }
            irisC = IRIS[hi(8, IRIS.length)];
            longSleeves = "big".equals(def.size) || hi(9, 3) == 0;
            shorts = "child".equals(def.size) && hi(10, 2) == 0;
        }

        static int shade(int c, float f) {
            return ComicInk.shade(c, f);
        }

        /* ------------------------------------------------------------ the rig */

        /** A point in the torso frame (x forward, y down from the hip) to the local frame. */
        float[] tor(float x, float y, float[] out) {
            float a = rad(p.lean);
            float c = (float) Math.cos(a);
            float s = (float) Math.sin(a);
            out[0] = hipX + x * c - y * s;
            out[1] = hipY + x * s + y * c;
            return out;
        }

        /** A point in the head frame to the local frame. */
        float headPtX(float x, float y) {
            float a = rad(headAng);
            return hx + x * (float) Math.cos(a) - y * (float) Math.sin(a);
        }

        float headPtY(float x, float y) {
            float a = rad(headAng);
            return hy + x * (float) Math.sin(a) + y * (float) Math.cos(a);
        }

        /** Two-bone inverse kinematics: joint and end, with the bend on side {@code bend}. */
        static void ik(float[] root, float tx, float ty, float a, float b, int bend, float[] joint, float[] end) {
            float dx = tx - root[0];
            float dy = ty - root[1];
            float d = (float) Math.hypot(dx, dy);
            float phi = (float) Math.atan2(dy, dx);
            if (d < 1e-3f) {
                phi = (float) (Math.PI / 2);
            }
            d = clamp(d, Math.abs(a - b) + 0.01f * (a + b), (a + b) * 0.999f);
            float cosA = (a * a + d * d - b * b) / (2 * a * d);
            float al = (float) Math.acos(clamp(cosA, -1f, 1f));
            float ang = phi + bend * al;
            joint[0] = root[0] + a * (float) Math.cos(ang);
            joint[1] = root[1] + a * (float) Math.sin(ang);
            end[0] = root[0] + d * (float) Math.cos(phi);
            end[1] = root[1] + d * (float) Math.sin(phi);
        }

        /** A close-up gesture: the far hand raised beside the face, elbow tucked in. */
        boolean closeGesture;

        void rig() {
            Lg = (bTh + bSh) * H;
            A = (bUa + bFa) * H;
            float standHip = Lg * 0.975f + bAnkle * H;
            hipX = 0;
            hipY = -(standHip * (1 - p.drop) + p.hop * H);
            sw = bSw * H;
            ww = bWw * H;
            hw = bHw * H;
            float neckBaseH = H * (1 - 1.94f * bHeadRy - Math.max(0, bNeck));
            T = Math.max(neckBaseH - standHip, 0.12f * H);
            tor(sw * 0.05f, -T, neckB);
            tor(sw * 0.78f, -T * 0.9f, shF);
            tor(-sw * 0.9f, -T * 0.9f, shN);
            tor(hw * 0.42f, 0, hpF);
            tor(-hw * 0.42f, 0, hpN);
            rx = bHeadRx * H;
            ry = bHeadRy * H;
            headAng = p.lean * 0.45f + p.tilt;
            float a = rad(p.lean);
            float upx = (float) Math.sin(a);
            float upy = -(float) Math.cos(a);
            float ntx = neckB[0] + upx * bNeck * H;
            float nty = neckB[1] + upy * bNeck * H;
            float ha = rad(headAng);
            float hux = (float) Math.sin(ha);
            float huy = -(float) Math.cos(ha);
            float hfx = (float) Math.cos(ha);
            float hfy = (float) Math.sin(ha);
            hx = ntx + hux * ry * 0.9f + hfx * rx * 0.1f;
            hy = nty + huy * ry * 0.9f + hfy * rx * 0.1f;

            // arms
            float afx = p.fhx;
            float afy = p.fhy;
            float anx = p.nhx;
            float any = p.nhy;
            if ("close".equals(shot) && !p.row) {
                // a close shot is head and shoulders: an arm swept sideways would cross the whole
                // panel, so a gesture comes up beside the face and the rest drop out of frame
                boolean gesture = "point".equals(p.name) || "punch".equals(p.name) || "talk".equals(p.name);
                if (afy > -0.4f && Math.abs(afx) > 0.45f) {
                    if (gesture) {
                        afx = 0.42f;
                        afy = -0.42f;
                    } else {
                        afx = Math.signum(afx) * 0.4f;
                        afy = Math.max(afy, 0.6f);
                    }
                }
                if (any > -0.4f && Math.abs(anx) > 0.45f) {
                    anx = Math.signum(anx) * 0.35f;
                    any = Math.max(any, 0.6f);
                }
            }
            float tfx = shF[0] + afx * A;
            float tfy = shF[1] + afy * A;
            float tnx = shN[0] + anx * A;
            float tny = shN[1] + any * A;
            if ("close".equals(shot) && !p.row && afx == 0.42f && afy == -0.42f) {
                // the gesture hand comes up beside the face, not out across the panel
                tfx = hx + rx * 1.6f;
                tfy = hy + ry * 0.35f;
                closeGesture = true;
            }
            if (p.wave) {
                // the waving hand stays clear of the head, however big the head is
                tfx = Math.max(tfx, hx + rx * 1.05f + bHand * H * 1.4f);
                tfy = Math.max(tfy, hy - ry * 0.9f);
            }
            if (p.chin) {
                tnx = headPtX(0.45f * rx, 0.95f * ry);
                tny = headPtY(0.45f * rx, 0.95f * ry) + bHand * H * 1.5f;
            }
            holdsSomething = !holding.isEmpty() && !p.row;
            holdNear = p.holdNear || "shield".equals(holding);
            if (holdsSomething && !p.carry) {
                if (!Float.isNaN(p.holdX)) {
                    float hX = p.holdX;
                    float hY = p.holdY;
                    if ("umbrella".equals(holding)) {
                        // an umbrella is held up at the chest, not at arm's length by the hip
                        hX = Math.min(hX, 0.38f);
                        hY = Math.min(hY, 0.12f);
                    }
                    if (holdNear) {
                        tnx = shN[0] + hX * A + sw * 0.4f;
                        tny = shN[1] + hY * A;
                    } else {
                        tfx = shF[0] + hX * A;
                        tfy = shF[1] + hY * A;
                    }
                } else if (holdNear) {
                    tnx = shN[0] + 0.62f * A;
                    tny = shN[1] + 0.5f * A;
                }
            }
            if (plan == BIRD && p.flying) {
                // wings spread in an X: the far one up, the near one on the downstroke
                tfx = shF[0] - 0.12f * A;
                tfy = shF[1] - 0.98f * A;
                tnx = shN[0] - 0.45f * A;
                tny = shN[1] + 0.8f * A;
            }
            ik(shF, tfx, tfy, bUa * H, bFa * H, p.fBend, elF, wrF);
            if (closeGesture) {
                // the forearm rises from the bottom of the frame to a hand beside the face
                wrF[0] = tfx;
                wrF[1] = tfy;
                elF[0] = tfx - rx * 0.2f;
                elF[1] = tfy + bFa * H;
            }
            int nb = p.nBend;
            if (holdsSomething && holdNear && !Float.isNaN(p.holdX)) {
                nb = 1;
            }
            ik(shN, tnx, tny, bUa * H, bFa * H, nb, elN, wrN);

            // legs
            float ffx = hipX + p.ffx * Lg;
            float ffy = p.air ? hipY + p.ffy * Lg : -bAnkle * H - p.ffy * Lg;
            float nfx = hipX + p.nfx * Lg;
            float nfy = p.air ? hipY + p.nfy * Lg : -bAnkle * H - p.nfy * Lg;
            ik(hpF, ffx, ffy, bTh * H, bSh * H, p.fKnee, knF, anF);
            ik(hpN, nfx, nfy, bTh * H, bSh * H, p.nKnee, knN, anN);

            switch (plan) {
                case ROUNDBOT:
                    rigRoundBot();
                    break;
                case DRONE:
                    rigDrone();
                    break;
                case FISH:
                    rigFish();
                    break;
                case OCTO:
                    rigOcto();
                    break;
                case BLOB:
                    rigBlob();
                    break;
                case GHOST:
                    rigGhost();
                    break;
                default:
                    break;
            }
        }

        /**
         * A round or blobby body hides an arm drawn behind it, so a far arm that is up or out in a
         * gesture is drawn in front instead.
         */
        boolean farArmFront() {
            boolean soft = plan == ROUNDBOT || plan == BLOB || plan == GHOST || plan == OCTO;
            return soft && !p.row && (p.fhy < 0.15f || p.wave || (holdsSomething && !holdNear));
        }

        /** Places the arms of a special body from two shoulder points. */
        void specialArms(float fsx, float fsy, float nsx, float nsy, float ua, float fa) {
            shF[0] = fsx;
            shF[1] = fsy;
            shN[0] = nsx;
            shN[1] = nsy;
            float al = ua + fa;
            float tfx = fsx + p.fhx * al;
            float tfy = fsy + p.fhy * al;
            float tnx = nsx + p.nhx * al;
            float tny = nsy + p.nhy * al;
            if (p.chin) {
                tnx = hx + rx * 0.4f;
                tny = hy + ry * 0.75f;
            }
            if (holdsSomething && !p.carry && !Float.isNaN(p.holdX)) {
                if (holdNear) {
                    tnx = nsx + p.holdX * al;
                    tny = nsy + p.holdY * al;
                } else {
                    tfx = fsx + p.holdX * al;
                    tfy = fsy + p.holdY * al;
                }
            }
            // raised hands clear the round body's outline so they read
            float edge = plan == GHOST || plan == BLOB ? blobW : bodyR;
            if (p.wave) {
                tfx = Math.max(tfx, bodyCx + edge * 1.05f + al * 0.15f);
                tfy = Math.min(tfy, fsy - al * 0.55f);
            } else if ("cheer".equals(p.name) || "jump".equals(p.name)) {
                tfx = Math.max(tfx, bodyCx + edge * 0.85f);
                tnx = Math.min(tnx, bodyCx - edge * 0.85f);
            }
            ik(shF, tfx, tfy, ua, fa, p.fBend, elF, wrF);
            ik(shN, tnx, tny, ua, fa, p.nBend, elN, wrN);
        }

        /** Where the figure stands: ground, lift, and for medium and close shots, the camera on the head. */
        void frame() {
            X0 = ref.x * ink.w;
            G = ink.groundY() - ref.lift * ink.h;
            if ("close".equals(shot)) {
                float target = ink.groundY() - ink.figureH() * 0.905f;
                G = target - hy;
            } else if ("medium".equals(shot)) {
                float headPanel = G + hy;
                float maxY = ink.h * 0.5f;
                if (headPanel > maxY) {
                    G -= headPanel - maxY;
                }
                if (G + hy < ink.h * 0.2f) {
                    G = ink.h * 0.2f - hy;
                }
            }
        }

        /* ------------------------------------------------------------ generic shapes */

        static float len(float x, float y) {
            float l = (float) Math.hypot(x, y);
            return l < 1e-4f ? 1e-4f : l;
        }

        /** A tapered two-segment limb a-b-c with round ends and a rounded outer joint. */
        void limbPath(float ax, float ay, float bx, float by, float cx, float cy, float wa, float wb, float wc) {
            float d1x = bx - ax;
            float d1y = by - ay;
            float l1 = len(d1x, d1y);
            d1x /= l1;
            d1y /= l1;
            float d2x = cx - bx;
            float d2y = cy - by;
            float l2 = len(d2x, d2y);
            d2x /= l2;
            d2y /= l2;
            if (l1 < 0.01f) {
                d1x = d2x;
                d1y = d2y;
            }
            if (l2 < 0.01f) {
                d2x = d1x;
                d2y = d1y;
            }
            float n1x = -d1y;
            float n1y = d1x;
            float n2x = -d2y;
            float n2y = d2x;
            float cross = d1x * d2y - d1y * d2x;
            float mx = n1x + n2x;
            float my = n1y + n2y;
            float ml = (float) Math.hypot(mx, my);
            float mk;
            if (ml < 1e-3f) {
                mx = n1x;
                my = n1y;
                mk = 1;
            } else {
                mx /= ml;
                my /= ml;
                mk = 1f / Math.max(0.5f, mx * n1x + my * n1y);
            }
            B();
            M(ax + n1x * wa, ay + n1y * wa);
            if (cross > 0) {
                L(bx + mx * wb * mk, by + my * wb * mk);
            } else {
                L(bx + n1x * wb, by + n1y * wb);
                Q(bx + mx * wb * mk, by + my * wb * mk, bx + n2x * wb, by + n2y * wb);
            }
            L(cx + n2x * wc, cy + n2y * wc);
            cap(cx, cy, n2x, n2y, d2x, d2y, wc);
            if (cross > 0) {
                L(bx - n2x * wb, by - n2y * wb);
                Q(bx - mx * wb * mk, by - my * wb * mk, bx - n1x * wb, by - n1y * wb);
            } else {
                L(bx - mx * wb * mk, by - my * wb * mk);
            }
            L(ax - n1x * wa, ay - n1y * wa);
            cap(ax, ay, -n1x, -n1y, -d1x, -d1y, wa);
            Z();
        }

        /** Semicircle from c + n r through c + d r to c - n r. */
        void cap(float cx, float cy, float nx, float ny, float dx, float dy, float r) {
            float k = 0.5523f * r;
            C(cx + nx * r + dx * k, cy + ny * r + dy * k, cx + dx * r + nx * k, cy + dy * r + ny * k,
                    cx + dx * r, cy + dy * r);
            C(cx + dx * r - nx * k, cy + dy * r - ny * k, cx - nx * r + dx * k, cy - ny * r + dy * k,
                    cx - nx * r, cy - ny * r);
        }

        /** The shadow strip along the side of a limb that faces away from the light (up and forward). */
        void limbShadePath(float ax, float ay, float bx, float by, float cx, float cy, float wa, float wb, float wc) {
            float d1x = bx - ax;
            float d1y = by - ay;
            float l1 = len(d1x, d1y);
            d1x /= l1;
            d1y /= l1;
            float d2x = cx - bx;
            float d2y = cy - by;
            float l2 = len(d2x, d2y);
            d2x /= l2;
            d2y /= l2;
            float n1x = -d1y;
            float n1y = d1x;
            float n2x = -d2y;
            float n2y = d2x;
            float s = (n1x * 0.5f + n1y * -0.87f) < 0 ? 0.96f : -0.96f;
            float i = s * 0.3f;
            B();
            M(ax + n1x * wa * s, ay + n1y * wa * s);
            L(bx + n1x * wb * s, by + n1y * wb * s);
            L(bx + n2x * wb * s, by + n2y * wb * s);
            L(cx + n2x * wc * s, cy + n2y * wc * s);
            L(cx + n2x * wc * i, cy + n2y * wc * i);
            L(bx + n2x * wb * i, by + n2y * wb * i);
            L(bx + n1x * wb * i, by + n1y * wb * i);
            L(ax + n1x * wa * i, ay + n1y * wa * i);
            Z();
        }

        void limb(float[] a, float[] b, float[] c, float wa, float wb, float wc, int col, int sh, float lw) {
            limbPath(a[0], a[1], b[0], b[1], c[0], c[1], wa, wb, wc);
            ink.fillOnly(col);
            if (colour && sh != 0) {
                limbShadePath(a[0], a[1], b[0], b[1], c[0], c[1], wa, wb, wc);
                ink.colourFill(sh);
            }
            limbPath(a[0], a[1], b[0], b[1], c[0], c[1], wa, wb, wc);
            ink.lineOnly(lw);
        }

        void capsule(float x1, float y1, float x2, float y2, float w1, float w2, int col, float lw) {
            limbPath(x1, y1, (x1 + x2) / 2, (y1 + y2) / 2, x2, y2, w1, (w1 + w2) / 2, w2);
            ink.shape(col, lw);
        }

        static float[] lerp(float[] a, float[] b, float t) {
            return new float[]{a[0] + (b[0] - a[0]) * t, a[1] + (b[1] - a[1]) * t};
        }

        /** A five-pointed star (cast fx, badges, wizard hats). */
        void starPath(float cx, float cy, float r, float rot) {
            B();
            for (int k = 0; k < 10; k++) {
                double a = Math.toRadians(rot - 90 + k * 36);
                float rr = (k & 1) == 0 ? r : r * 0.45f;
                float x = cx + (float) Math.cos(a) * rr;
                float y = cy + (float) Math.sin(a) * rr;
                if (k == 0) {
                    M(x, y);
                } else {
                    L(x, y);
                }
            }
            Z();
        }

        void heartPath(float cx, float cy, float s) {
            B();
            M(cx, cy + s * 0.9f);
            C(cx - s * 0.2f, cy + s * 0.6f, cx - s, cy + s * 0.2f, cx - s, cy - s * 0.25f);
            C(cx - s, cy - s * 0.85f, cx - s * 0.2f, cy - s * 0.95f, cx, cy - s * 0.45f);
            C(cx + s * 0.2f, cy - s * 0.95f, cx + s, cy - s * 0.85f, cx + s, cy - s * 0.25f);
            C(cx + s, cy + s * 0.2f, cx + s * 0.2f, cy + s * 0.6f, cx, cy + s * 0.9f);
            Z();
        }

        /** A jagged ellipse for fur and fluff. */
        void furPath(float cx, float cy, float rxx, float ryy, int spikes, float depth, float phase) {
            B();
            for (int k = 0; k <= spikes * 2; k++) {
                double a = Math.PI * 2 * k / (spikes * 2) + phase;
                float rr = (k & 1) == 0 ? 1f : 1f - depth * (0.7f + 0.3f * (float) Math.sin(k * 2.3));
                float x = cx + (float) Math.cos(a) * rxx * rr;
                float y = cy + (float) Math.sin(a) * ryy * rr;
                if (k == 0) {
                    M(x, y);
                } else {
                    L(x, y);
                }
            }
            Z();
        }

        /* ------------------------------------------------------------ hands and feet */

        void hand(float[] wr, float[] el, int shape, int col) {
            float r = bHand * H;
            float ang = (float) Math.toDegrees(Math.atan2(wr[1] - el[1], wr[0] - el[0]));
            pen.save();
            pen.translate(wr[0], wr[1]);
            pen.rotate(ang);
            float lw = LW * 0.8f;
            switch (shape) {
                case FIST:
                    oval(r * 0.85f, 0, r * 0.88f, r * 0.85f, col, lw);
                    if (lod >= 1) {
                        B();
                        M(r * 0.55f, -r * 0.55f);
                        Q(r * 1.2f, -r * 0.45f, r * 1.25f, r * 0.05f);
                        ink.lineOnly(DW * 0.7f);
                    }
                    break;
                case POINTER:
                    capsule(r * 0.9f, -r * 0.35f, r * 2.35f, -r * 0.4f, r * 0.3f, r * 0.26f, col, lw);
                    oval(r * 0.8f, r * 0.05f, r * 0.85f, r * 0.82f, col, lw);
                    break;
                case OPEN: {
                    // spread fingers, then the palm over their roots, then the thumb
                    int nf = lod >= 1 ? 4 : 3;
                    float fw = lod >= 1 ? r * 0.21f : r * 0.27f;
                    for (int i = 0; i < nf; i++) {
                        float t = nf == 1 ? 0 : (i / (float) (nf - 1)) * 2 - 1;
                        float len = (i == 0 || i == nf - 1) ? 1.75f : 2.05f;
                        float a0 = t * 0.42f;
                        float bx = r * 0.95f;
                        float by = t * r * 0.42f;
                        float ex = bx + r * (len - 0.9f) * (float) Math.cos(a0);
                        float ey = by + r * (len - 0.9f) * (float) Math.sin(a0);
                        capsule(bx, by, ex, ey, fw, fw * 0.92f, col, lw * 0.85f);
                    }
                    oval(r * 0.82f, r * 0.04f, r * 0.72f, r * 0.7f, col, lw);
                    capsule(r * 0.62f, -r * 0.5f, r * 1.12f, -r * 1.18f, r * 0.26f, r * 0.22f, col, lw * 0.85f);
                    break;
                }
                default:
                    oval(r * 0.55f, -r * 0.62f, r * 0.36f, r * 0.28f, col, lw);
                    oval(r * 1.0f, r * 0.02f, r * 1.0f, r * 0.78f, col, lw);
                    break;
            }
            pen.restore();
        }

        boolean grounded(float[] an) {
            return !p.air && an[1] > -(bAnkle + 0.03f) * H;
        }

        void shoe(float[] an, float[] kn, int col, int kind) {
            float ang = 0;
            if (!grounded(an)) {
                float shin = (float) Math.toDegrees(Math.atan2(an[1] - kn[1], an[0] - kn[0]));
                ang = clamp((shin - 90) * 0.7f, -70, 70);
            }
            pen.save();
            pen.translate(an[0], an[1]);
            pen.rotate(ang);
            float f = bFoot * H;
            float fh = bFootH * H;
            float a = bAnkle * H;
            if (kind == 1) {
                // a paw
                oval(f * 0.32f, a - fh * 0.45f, f * 0.62f, fh * 0.62f, col, LW * 0.85f);
                if (lod >= 1) {
                    B();
                    M(f * 0.62f, a - fh * 0.5f);
                    L(f * 0.82f, a - fh * 0.3f);
                    M(f * 0.45f, a - fh * 0.62f);
                    L(f * 0.62f, a - fh * 0.3f);
                    ink.lineOnly(DW * 0.6f);
                }
            } else if (kind == 2) {
                // a robot boot
                ink.roundRect(-f * 0.3f, a - fh * 1.05f, f * 0.85f, a, fh * 0.3f, col, LW * 0.85f);
                ink.rect(-f * 0.3f, a - fh * 0.3f, f * 0.85f, a, shade(col, -0.3f), LW * 0.6f);
            } else if (kind == 3) {
                // webbed bird foot
                B();
                M(-f * 0.1f, a - fh * 0.2f);
                L(f * 0.85f, a - fh * 0.1f);
                Q(f * 0.95f, a + fh * 0.15f, f * 0.7f, a + fh * 0.2f);
                Q(f * 0.4f, a - fh * 0.2f, f * 0.2f, a + fh * 0.25f);
                Q(0, a + fh * 0.3f, -f * 0.1f, a - fh * 0.2f);
                Z();
                ink.shape(col, LW * 0.7f);
            } else if (kind == 4) {
                // three thin toes
                B();
                M(0, a * 0.2f);
                L(f * 0.7f, a);
                M(0, a * 0.2f);
                L(f * 0.45f, a + fh * 0.1f);
                M(0, a * 0.2f);
                L(-f * 0.3f, a);
                ink.lineOnly(Math.max(DW * 1.3f, px(bLw2 * H * 1.2f)));
                ink.colourLine(Math.max(DW * 0.5f, px(bLw2 * H * 0.6f)), col);
            } else {
                B();
                M(-f * 0.25f, -fh * 0.75f);
                Q(-f * 0.42f, a, -f * 0.12f, a);
                L(f * 0.65f, a);
                Q(f * 1.0f, a, f * 0.92f, a - fh * 0.55f);
                Q(f * 0.78f, -fh * 0.78f, f * 0.12f, -fh * 0.88f);
                Z();
                ink.shape(col, LW * 0.85f);
                if (lod >= 1) {
                    B();
                    M(-f * 0.3f, a - fh * 0.28f);
                    L(f * 0.95f, a - fh * 0.28f);
                    ink.lineOnly(DW * 0.6f);
                }
            }
            pen.restore();
        }

        /* ------------------------------------------------------------ humans */

        void drawHuman() {
            boolean alien = "alien".equals(sp);
            speedLines();
            if (has("cape")) {
                cape();
            }
            if (!alien) {
                headLayer(true);
            }
            if (has("backpack")) {
                backpack(false);
            }
            arm(false);
            leg(false);
            leg(true);
            pelvis();
            neck();
            torso(topC, topSh);
            if (has("cape")) {
                capeCollar();
            }
            if (has("apron")) {
                apron();
            }
            if (has("badge")) {
                badge();
            }
            if (has("backpack")) {
                backpack(true);
            }
            if (has("scarf")) {
                scarf();
            }
            headLayer(false);
            if (p.row) {
                oar();
            }
            arm(true);
        }

        void arm(boolean near) {
            float[] sh = near ? shN : shF;
            float[] el = near ? elN : elF;
            float[] wr = near ? wrN : wrF;
            int shape = near ? p.nHand : p.fHand;
            if (holdsSomething && near == holdNear && !p.carry) {
                shape = FIST;
            }
            float w0 = bAw0 * H;
            float w1 = bAw1 * H;
            float w2 = bAw2 * H;
            int handCol = skin;
            int armCol;
            int armSh;
            if (plan == HUMAN || (plan == FURRY && wearsTop)) {
                armCol = plan == HUMAN && (longSleeves || "alien".equals(sp)) ? topC : skin;
                armSh = plan == HUMAN && (longSleeves || "alien".equals(sp)) ? topSh : skinSh;
            } else {
                armCol = skin;
                armSh = skinSh;
            }
            if ("monster".equals(sp)) {
                furLimb(sh, el, wr, w0, w1, w2);
            } else {
                limb(sh, el, wr, w0, w1, w2, armCol, armSh, LW);
            }
            if ((plan == HUMAN && !longSleeves && !"alien".equals(sp)) || (plan == FURRY && wearsTop)) {
                float[] s2 = lerp(sh, el, 0.62f);
                limb(sh, lerp(sh, s2, 0.5f), s2, w0 * 1.06f, w0 * 1.05f, w1 * 1.14f, topC, topSh, LW);
            }
            hand(wr, el, shape, handCol);
        }

        void furLimb(float[] a, float[] b, float[] c, float wa, float wb, float wc) {
            limb(a, b, c, wa, wb, wc, skin, skinSh, LW);
            // tufts at the wrist and elbow
            float[] t = lerp(b, c, 0.8f);
            float dx = c[0] - b[0];
            float dy = c[1] - b[1];
            float l = len(dx, dy);
            float nx = -dy / l * wc;
            float ny = dx / l * wc;
            // filled fur wedges poking out of each edge, outlined on their outer sides only
            for (int k = 0; k < 2; k++) {
                float sg = k == 0 ? 1 : -1;
                float ax = t[0] + sg * nx * 0.7f - dx / l * wc * 0.2f;
                float ay = t[1] + sg * ny * 0.7f - dy / l * wc * 0.2f;
                float tx = t[0] + sg * nx * 1.55f + dx / l * wc * 0.6f;
                float ty = t[1] + sg * ny * 1.55f + dy / l * wc * 0.6f;
                float cx = t[0] + sg * nx * 0.7f + dx / l * wc * 0.9f;
                float cy = t[1] + sg * ny * 0.7f + dy / l * wc * 0.9f;
                B();
                M(ax, ay);
                L(tx, ty);
                L(cx, cy);
                Z();
                ink.fillOnly(skin);
                B();
                M(t[0] + sg * nx * 0.98f, t[1] + sg * ny * 0.98f);
                L(tx, ty);
                L(t[0] + sg * nx * 0.98f + dx / l * wc * 0.75f, t[1] + sg * ny * 0.98f + dy / l * wc * 0.75f);
                ink.lineOnly(DW * 0.9f);
            }
        }

        void leg(boolean near) {
            float[] hp = near ? hpN : hpF;
            float[] kn = near ? knN : knF;
            float[] an = near ? anN : anF;
            float w0 = bLw0 * H;
            float w1 = bLw1 * H;
            float w2 = bLw2 * H;
            if (plan == HUMAN) {
                if (shorts) {
                    limb(hp, kn, an, w0, w1 * 0.92f, w2 * 0.92f, skin, skinSh, LW);
                    float[] s2 = lerp(hp, kn, 0.85f);
                    limb(hp, lerp(hp, s2, 0.5f), s2, w0 * 1.08f, w0 * 1.06f, w1 * 1.2f, botC, botSh, LW);
                } else {
                    limb(hp, kn, an, w0, w1, w2, botC, botSh, LW);
                }
                shoe(an, kn, shoeC, 0);
            } else if (plan == FURRY) {
                if ("monster".equals(sp)) {
                    furLimb(hp, kn, an, w0, w1, w2);
                } else {
                    limb(hp, kn, an, w0, w1, w2, skin, skinSh, LW);
                }
                if (wearsBottom) {
                    float[] s2 = lerp(hp, kn, 0.75f);
                    limb(hp, lerp(hp, s2, 0.5f), s2, w0 * 1.1f, w0 * 1.08f, w1 * 1.2f, botC, botSh, LW);
                }
                int footCol = "fox".equals(sp) ? 0xFF3A2A24 : "frog".equals(sp) ? skin
                        : "dragon".equals(sp) ? skin : shade(skin, 0.06f);
                shoe(an, kn, footCol, 1);
            }
        }

        void neck() {
            float[] top = {headPtX(-0.1f * rx, 0.5f * ry), headPtY(-0.1f * rx, 0.5f * ry)};
            float w = rx * 0.42f;
            if ("alien".equals(sp)) {
                w = rx * 0.18f;
            }
            limb(neckB, lerp(neckB, top, 0.5f), top, w, w, w, skinSh, 0, LW);
        }

        void pelvis() {
            pen.save();
            pen.translate(hipX, hipY);
            pen.rotate(p.lean);
            float t = T;
            float h = hw;
            B();
            M(-h * 1.04f, -t * 0.12f);
            L(h * 1.04f, -t * 0.12f);
            Q(h * 1.14f, t * 0.1f, h * 0.72f, t * 0.22f);
            Q(0, t * 0.3f, -h * 0.72f, t * 0.22f);
            Q(-h * 1.14f, t * 0.1f, -h * 1.04f, -t * 0.12f);
            Z();
            ink.shape(botC, LW);
            pen.restore();
        }

        void torsoPath() {
            float t = T;
            float s = sw;
            float w = ww;
            float h = hw;
            float bel = bBelly * H;
            B();
            M(-h, t * 0.06f);
            C(-h * 1.04f, -t * 0.2f, -w * 1.06f, -t * 0.32f, -w, -t * 0.5f);
            C(-w * 0.96f, -t * 0.68f, -s * 1.02f, -t * 0.74f, -s, -t * 0.88f);
            Q(-s * 0.98f, -t * 1.0f, -s * 0.55f, -t * 1.0f);
            L(s * 0.42f, -t * 1.0f);
            Q(s * 0.96f, -t * 1.0f, s * 0.98f, -t * 0.86f);
            C(s * 1.03f + bel * 0.2f, -t * 0.7f, w + bel, -t * 0.5f, w * 0.98f + bel * 0.8f, -t * 0.3f);
            C(w * 0.95f + bel * 0.5f, -t * 0.1f, h * 1.03f, -t * 0.02f, h, t * 0.06f);
            Q(0, t * 0.13f, -h, t * 0.06f);
            Z();
        }

        void torso(int col, int sh) {
            pen.save();
            pen.translate(hipX, hipY);
            pen.rotate(p.lean);
            float t = T;
            float s = sw;
            float w = ww;
            float h = hw;
            torsoPath();
            ink.fillOnly(col);
            if (colour) {
                B();
                M(-h, t * 0.06f);
                C(-h * 1.04f, -t * 0.2f, -w * 1.06f, -t * 0.32f, -w, -t * 0.5f);
                C(-w * 0.96f, -t * 0.68f, -s * 1.02f, -t * 0.74f, -s, -t * 0.88f);
                Q(-s * 0.98f, -t * 1.0f, -s * 0.55f, -t * 1.0f);
                Q(-s * 0.62f, -t * 0.7f, -w * 0.52f, -t * 0.45f);
                Q(-h * 0.5f, -t * 0.15f, -h * 0.4f, t * 0.1f);
                Z();
                ink.colourFill(sh);
            }
            if (plan == FURRY && !wearsTop) {
                // belly patch
                ovalP(w * 0.35f + bBelly * H * 0.6f, -t * 0.42f, w * 0.62f, t * 0.36f);
                ink.shape(light, 0);
            }
            torsoPath();
            ink.lineOnly(LW);
            if (lod >= 1 && (plan == HUMAN || wearsTop)) {
                B();
                M(-s * 0.28f, -t * 0.99f);
                Q(s * 0.05f, -t * 0.82f, s * 0.38f, -t * 0.99f);
                ink.lineOnly(DW * 0.8f);
                if ("alien".equals(sp)) {
                    B();
                    M(s * 0.1f, -t * 0.85f);
                    L(s * 0.1f, -t * 0.05f);
                    ink.lineOnly(DW * 0.7f);
                }
            }
            pen.restore();
        }

        /* ------------------------------------------------------------ heads */

        /** Head-frame drawing: back = everything behind the body (long hair, buns), else the head itself. */
        void headLayer(boolean back) {
            pen.save();
            pen.translate(hx, hy);
            pen.rotate(headAng);
            if (back) {
                hairBack();
            } else {
                headFront();
            }
            pen.restore();
        }

        void headPathHuman() {
            B();
            M(0, -ry);
            C(rx * 0.62f, -ry, rx * 1.0f, -ry * 0.55f, rx * 1.0f, -ry * 0.05f);
            C(rx * 1.0f, ry * 0.45f, rx * 0.78f, ry * 0.92f, rx * 0.25f, ry * 0.98f);
            C(-rx * 0.25f, ry * 1.02f, -rx * 0.8f, ry * 0.78f, -rx * 0.95f, ry * 0.25f);
            C(-rx * 1.05f, -ry * 0.3f, -rx * 0.65f, -ry, 0, -ry);
            Z();
        }

        void headPathAlien() {
            B();
            M(0, -ry);
            C(rx * 0.78f, -ry, rx * 1.05f, -ry * 0.42f, rx * 0.96f, ry * 0.12f);
            C(rx * 0.86f, ry * 0.62f, rx * 0.48f, ry * 1.0f, rx * 0.15f, ry * 1.0f);
            C(-rx * 0.28f, ry * 1.0f, -rx * 0.72f, ry * 0.6f, -rx * 0.95f, ry * 0.1f);
            C(-rx * 1.06f, -ry * 0.48f, -rx * 0.72f, -ry, 0, -ry);
            Z();
        }

        void headShadeHuman() {
            B();
            M(0, -ry);
            C(-rx * 0.65f, -ry, -rx * 1.05f, -ry * 0.3f, -rx * 0.95f, ry * 0.25f);
            C(-rx * 0.8f, ry * 0.78f, -rx * 0.25f, ry * 1.02f, rx * 0.25f, ry * 0.98f);
            C(-rx * 0.18f, ry * 0.82f, -rx * 0.55f, ry * 0.5f, -rx * 0.6f, ry * 0.05f);
            C(-rx * 0.62f, -ry * 0.45f, -rx * 0.38f, -ry * 0.86f, 0, -ry);
            Z();
        }

        void layoutFaceHuman() {
            fcx = rx * 0.3f;
            eyeY = ry * 0.08f;
            eyeW = rx * 0.13f;
            eyeH = ry * 0.2f;
            sep = rx * 0.35f;
            mX = fcx + rx * 0.1f;
            mY = ry * 0.56f;
            mW = rx * 0.44f;
            browGap = ry * 0.1f;
            browLen = rx * 0.34f;
            browW = rx * 0.11f;
            if ("alien".equals(sp)) {
                eyeW = rx * 0.17f;
                eyeH = ry * 0.21f;
                sep = rx * 0.37f;
                eyeY = ry * 0.16f;
                mY = ry * 0.68f;
                mW = rx * 0.3f;
                browGap = ry * 0.06f;
                browW = rx * 0.05f;
            }
            if ("child".equals(def.size)) {
                eyeY = ry * 0.15f;
                mY = ry * 0.6f;
                eyeH *= 1.05f;
            }
            boostSmall();
        }

        void boostSmall() {
            if (lod == 0) {
                eyeW *= 1.14f;
                eyeH *= 1.1f;
                mW *= 1.12f;
                browW *= 1.25f;
            }
        }

        void headFront() {
            boolean alien = "alien".equals(sp);
            layoutFaceHuman();
            boolean longHair = !alien && ("long".equals(hairStyle) || "braids".equals(hairStyle));
            if (alien) {
                // antennae behind the head
                antenna(-rx * 0.35f, -ry * 0.85f, -rx * 0.75f, -ry * 1.55f);
                antenna(rx * 0.25f, -ry * 0.92f, rx * 0.35f, -ry * 1.6f);
                headPathAlien();
            } else {
                headPathHuman();
            }
            ink.fillOnly(skin);
            if (colour) {
                headShadeHuman();
                ink.colourFill(skinSh);
            }
            if (alien) {
                headPathAlien();
            } else {
                headPathHuman();
            }
            ink.lineOnly(LW);
            if (!alien && !longHair) {
                ear(-rx * 0.3f, ry * 0.14f);
            }
            if (!alien) {
                hairFront();
            }
            if (has("beard")) {
                beard();
            }
            face();
            if (has("moustache")) {
                moustache();
            }
            if (lod >= 1 && !alien) {
                // nose
                B();
                M(fcx + rx * 0.18f, ry * 0.2f);
                Q(fcx + rx * 0.36f, ry * 0.36f, fcx + rx * 0.14f, ry * 0.4f);
                ink.lineOnly(DW * 0.75f);
            }
            faceExtras();
            hats();
            if (!alien && "braids".equals(hairStyle)) {
                braid(-rx * 0.45f, ry * 0.45f, -rx * 0.55f, ry * 2.25f, true);
            }
        }

        void antenna(float x0, float y0, float x1, float y1) {
            B();
            M(x0, y0);
            Q((x0 + x1) / 2 + rx * 0.15f, (y0 + y1) / 2, x1, y1);
            ink.lineOnly(LW * 0.9f);
            ink.colourLine(LW * 0.4f, shade(skin, -0.1f));
            oval(x1, y1, rx * 0.12f, rx * 0.12f, glowC, LW * 0.8f);
        }

        void ear(float x, float y) {
            float ew = rx * 0.16f;
            float eh = ry * 0.22f;
            oval(x, y, ew, eh, skin, LW * 0.85f);
            if (lod >= 1) {
                B();
                M(x + ew * 0.35f, y - eh * 0.5f);
                Q(x - ew * 0.5f, y - eh * 0.4f, x - ew * 0.1f, y + eh * 0.15f);
                Q(x + ew * 0.3f, y + eh * 0.3f, x - ew * 0.05f, y + eh * 0.55f);
                ink.lineOnly(DW * 0.6f);
            }
        }

        /* ------------------------------------------------------------ hair */

        boolean hatCovers() {
            switch (hat) {
                case "cap":
                case "beanie":
                case "helmet":
                case "top":
                case "wizard":
                case "pirate":
                case "chef":
                case "press":
                    return true;
                default:
                    return false;
            }
        }

        void hairBack() {
            switch (hairStyle) {
                case "long": {
                    B();
                    M(-rx * 0.1f, -ry * 1.08f);
                    C(-rx * 1.3f, -ry * 1.05f, -rx * 1.32f, ry * 0.4f, -rx * 1.22f, ry * 2.1f);
                    Q(-rx * 1.05f, ry * 2.35f, -rx * 0.82f, ry * 2.18f);
                    Q(-rx * 0.6f, ry * 2.4f, -rx * 0.35f, ry * 2.2f);
                    Q(-rx * 0.15f, ry * 2.32f, rx * 0.05f, ry * 2.05f);
                    C(rx * 0.0f, ry * 1.5f, rx * 0.25f, ry * 1.2f, rx * 0.55f, ry * 1.1f);
                    C(rx * 0.85f, ry * 0.9f, rx * 0.95f, ry * 0.4f, rx * 0.9f, 0);
                    Z();
                    hairFill();
                    break;
                }
                case "ponytail": {
                    float tx = -rx * 0.92f;
                    float ty = -ry * 0.42f;
                    B();
                    M(tx + rx * 0.1f, ty - ry * 0.18f);
                    C(tx - rx * 0.6f, ty - ry * 0.25f, tx - rx * 0.85f, ty + ry * 0.5f, tx - rx * 0.62f, ty + ry * 1.25f);
                    Q(tx - rx * 0.55f, ty + ry * 1.6f, tx - rx * 0.3f, ty + ry * 1.75f);
                    Q(tx - rx * 0.38f, ty + ry * 1.3f, tx - rx * 0.2f, ty + ry * 0.9f);
                    C(tx - rx * 0.1f, ty + ry * 0.55f, tx + rx * 0.05f, ty + ry * 0.3f, tx + rx * 0.12f, ty + ry * 0.15f);
                    Z();
                    hairFill();
                    break;
                }
                case "bun":
                    oval(-rx * 0.62f, -ry * 0.98f, rx * 0.42f, ry * 0.4f, hairC, LW);
                    break;
                case "afro":
                    afroPath(1f);
                    hairFill();
                    break;
                case "curly":
                    furPath(-rx * 0.32f, ry * 0.08f, rx * 0.84f, ry * 0.8f, 9, 0.1f, 0.3f);
                    hairFill();
                    break;
                case "braids":
                    braid(rx * 0.55f, ry * 0.55f, rx * 0.62f, ry * 2.0f, false);
                    break;
                default:
                    break;
            }
        }

        void afroPath(float k) {
            float cx = -rx * 0.18f;
            float cy = -ry * 0.3f;
            float ax = rx * 1.55f * k;
            float ay = ry * 1.42f * k;
            int n = 13;
            B();
            for (int i = 0; i <= n; i++) {
                double a = Math.PI * 2 * i / n + 0.2;
                double am = Math.PI * 2 * (i - 0.5) / n + 0.2;
                float x = cx + (float) Math.cos(a) * ax;
                float y = cy + (float) Math.sin(a) * ay;
                if (i == 0) {
                    M(x, y);
                } else {
                    float bump = 1.13f + 0.04f * (float) Math.sin(i * 1.7);
                    Q(cx + (float) Math.cos(am) * ax * bump, cy + (float) Math.sin(am) * ay * bump, x, y);
                }
            }
            Z();
        }

        void hairFill() {
            ink.fillOnly(hairC);
            ink.lineOnly(LW);
        }

        void braid(float x0, float y0, float x1, float y1, boolean front) {
            int n = 5;
            float bw = rx * 0.2f;
            for (int i = 0; i < n; i++) {
                float t = i / (float) (n - 1);
                float x = x0 + (x1 - x0) * t + ((i & 1) == 0 ? -1 : 1) * bw * 0.18f;
                float y = y0 + (y1 - y0) * t;
                oval(x, y, bw * (1f - t * 0.2f), (y1 - y0) / n * 0.75f, hairC, LW * 0.8f);
            }
            oval(x1, y1 + (y1 - y0) / n * 0.55f, bw * 0.55f, bw * 0.4f, accC, LW * 0.7f);
            B();
            M(x1 - bw * 0.4f, y1 + (y1 - y0) / n * 0.8f);
            L(x1 - bw * 0.55f, y1 + (y1 - y0) / n * 1.4f);
            L(x1 + bw * 0.1f, y1 + (y1 - y0) / n * 1.2f);
            L(x1 + bw * 0.45f, y1 + (y1 - y0) / n * 1.45f);
            L(x1 + bw * 0.4f, y1 + (y1 - y0) / n * 0.8f);
            Z();
            ink.shape(hairC, LW * 0.7f);
        }

        /** The hair over the head: the cap, the fringe, the sideburn. */
        void hairFront() {
            String st = hairStyle;
            if ("bald".equals(st)) {
                if (lod >= 1) {
                    B();
                    M(-rx * 0.1f, -ry * 0.82f);
                    Q(rx * 0.3f, -ry * 0.9f, rx * 0.55f, -ry * 0.68f);
                    ink.colourLine(DW * 1.4f, ComicInk.withAlpha(WHITE, 140));
                }
                return;
            }
            boolean covered = hatCovers();
            if (covered && ("spiky".equals(st) || "mohawk".equals(st))) {
                st = "short";
            }
            switch (st) {
                case "mohawk": {
                    B();
                    capOutline(false, 0);
                    ink.fillOnly(ComicInk.mix(skin, hairC, 0.3f));
                    capOutline(false, 0);
                    ink.lineOnly(DW * 0.6f);
                    B();
                    M(rx * 0.82f, -ry * 0.62f);
                    L(rx * 0.95f, -ry * 1.25f);
                    L(rx * 0.52f, -ry * 1.02f);
                    L(rx * 0.42f, -ry * 1.62f);
                    L(rx * 0.05f, -ry * 1.12f);
                    L(-rx * 0.25f, -ry * 1.68f);
                    L(-rx * 0.45f, -ry * 1.08f);
                    L(-rx * 0.85f, -ry * 1.45f);
                    L(-rx * 0.82f, -ry * 0.8f);
                    L(-rx * 1.15f, -ry * 0.95f);
                    L(-rx * 0.96f, -ry * 0.35f);
                    Q(-rx * 0.6f, -ry * 1.05f, rx * 0.1f, -ry * 1.02f);
                    Q(rx * 0.6f, -ry * 0.95f, rx * 0.82f, -ry * 0.62f);
                    Z();
                    hairFill();
                    return;
                }
                case "spiky": {
                    B();
                    M(-rx * 0.92f, ry * 0.45f);
                    L(-rx * 1.1f, ry * 0.05f);
                    L(-rx * 1.42f, -ry * 0.12f);
                    L(-rx * 1.05f, -ry * 0.42f);
                    L(-rx * 1.3f, -ry * 0.85f);
                    L(-rx * 0.8f, -ry * 0.88f);
                    L(-rx * 0.82f, -ry * 1.42f);
                    L(-rx * 0.35f, -ry * 1.05f);
                    L(-rx * 0.08f, -ry * 1.6f);
                    L(rx * 0.18f, -ry * 1.1f);
                    L(rx * 0.62f, -ry * 1.42f);
                    L(rx * 0.62f, -ry * 0.95f);
                    L(rx * 1.18f, -ry * 1.0f);
                    L(rx * 0.95f, -ry * 0.6f);
                    L(rx * 1.22f, -ry * 0.32f);
                    L(rx * 0.78f, -ry * 0.38f);
                    L(rx * 0.68f, -ry * 0.18f);
                    L(rx * 0.45f, -ry * 0.42f);
                    L(rx * 0.25f, -ry * 0.22f);
                    L(rx * 0.05f, -ry * 0.45f);
                    L(-rx * 0.12f, -ry * 0.2f);
                    L(-rx * 0.15f, ry * 0.22f);
                    L(-rx * 0.25f, ry * 0.26f);
                    Q(-rx * 0.48f, ry * 0.18f, -rx * 0.6f, ry * 0.45f);
                    Z();
                    hairFill();
                    break;
                }
                case "curly":
                case "afro": {
                    float big = "afro".equals(st) ? 1.12f : 1.0f;
                    int n = 9;
                    B();
                    M(-rx * 0.95f, ry * 0.42f);
                    for (int i = 1; i <= n; i++) {
                        double a0 = Math.PI * (0.95 + 1.05 * (i - 1) / n);
                        double a1 = Math.PI * (0.95 + 1.05 * i / n);
                        double am = (a0 + a1) / 2;
                        float r0 = 1.06f * big;
                        float x = (float) Math.cos(a1) * rx * r0;
                        float y = (float) Math.sin(a1) * ry * r0 - ry * 0.06f;
                        Q((float) Math.cos(am) * rx * r0 * 1.2f, (float) Math.sin(am) * ry * r0 * 1.2f - ry * 0.06f, x, y);
                    }
                    // curly fringe back across the forehead
                    Q(rx * 0.95f, -ry * 0.1f, rx * 0.72f, -ry * 0.28f);
                    Q(rx * 0.62f, -ry * 0.05f, rx * 0.42f, -ry * 0.3f);
                    Q(rx * 0.3f, -ry * 0.08f, rx * 0.12f, -ry * 0.32f);
                    Q(-rx * 0.0f, -ry * 0.1f, -rx * 0.15f, -ry * 0.22f);
                    Q(-rx * 0.2f, ry * 0.15f, -rx * 0.18f, ry * 0.3f);
                    Q(-rx * 0.45f, ry * 0.15f, -rx * 0.6f, ry * 0.45f);
                    Z();
                    hairFill();
                    if (lod >= 1) {
                        B();
                        M(-rx * 0.5f, -ry * 0.65f);
                        Q(-rx * 0.3f, -ry * 0.8f, -rx * 0.2f, -ry * 0.6f);
                        M(rx * 0.1f, -ry * 0.85f);
                        Q(rx * 0.3f, -ry * 0.95f, rx * 0.38f, -ry * 0.72f);
                        ink.lineOnly(DW * 0.6f);
                    }
                    break;
                }
                default: {
                    boolean swept = "bun".equals(st) || "ponytail".equals(st);
                    boolean parted = "braids".equals(st);
                    boolean lng = "long".equals(st);
                    B();
                    capOutline(swept || parted, lng ? 1 : 0);
                    hairFill();
                    if (lod >= 1) {
                        B();
                        if (swept) {
                            M(rx * 0.3f, -ry * 0.5f);
                            Q(rx * 0.0f, -ry * 0.8f, -rx * 0.62f, -ry * 0.62f);
                            M(rx * 0.68f, -ry * 0.58f);
                            Q(rx * 0.3f, -ry * 0.95f, -rx * 0.45f, -ry * 0.92f);
                            M(-rx * 0.05f, -ry * 0.42f);
                            Q(-rx * 0.3f, -ry * 0.55f, -rx * 0.7f, -ry * 0.3f);
                        } else if (parted) {
                            M(rx * 0.2f, -ry * 1.05f);
                            Q(rx * 0.25f, -ry * 0.75f, rx * 0.35f, -ry * 0.5f);
                        } else {
                            M(rx * 0.2f, -ry * 0.95f);
                            Q(rx * 0.55f, -ry * 0.8f, rx * 0.62f, -ry * 0.45f);
                            M(-rx * 0.3f, -ry * 0.92f);
                            Q(rx * 0.05f, -ry * 0.75f, rx * 0.1f, -ry * 0.45f);
                        }
                        ink.lineOnly(DW * 0.55f);
                        // shine
                        B();
                        M(-rx * 0.45f, -ry * 0.75f);
                        Q(-rx * 0.1f, -ry * 0.98f, rx * 0.3f, -ry * 0.9f);
                        ink.colourLine(DW * 1.3f, ComicInk.withAlpha(WHITE, 90));
                    }
                    if ("ponytail".equals(st)) {
                        oval(-rx * 0.9f, -ry * 0.48f, rx * 0.13f, ry * 0.15f, accC, LW * 0.7f);
                    }
                    if ("bun".equals(st)) {
                        B();
                        M(-rx * 0.4f, -ry * 0.68f);
                        Q(-rx * 0.6f, -ry * 0.62f, -rx * 0.78f, -ry * 0.75f);
                        ink.lineOnly(LW * 1.5f);
                        ink.colourLine(LW * 0.8f, accC);
                    }
                    break;
                }
            }
        }

        /** The ordinary hair cap. kind 1 = long (a lock falls over the ear). */
        void capOutline(boolean swept, int kind) {
            M(-rx * 0.92f, ry * 0.48f);
            C(-rx * 1.14f, ry * 0.05f, -rx * 1.1f, -ry * 0.85f, -rx * 0.3f, -ry * 1.1f);
            C(rx * 0.35f, -ry * 1.24f, rx * 0.96f, -ry * 0.9f, rx * 1.0f, -ry * 0.3f);
            if (swept) {
                // a natural hairline: forehead curve, a slight peak, down the temple
                Q(rx * 0.84f, -ry * 0.5f, rx * 0.56f, -ry * 0.54f);
                Q(rx * 0.4f, -ry * 0.56f, rx * 0.3f, -ry * 0.47f);
                Q(rx * 0.12f, -ry * 0.6f, -rx * 0.06f, -ry * 0.42f);
                Q(-rx * 0.17f, -ry * 0.2f, -rx * 0.15f, ry * 0.05f);
            } else {
                L(rx * 0.8f, -ry * 0.4f);
                L(rx * 0.68f, -ry * 0.22f);
                L(rx * 0.48f, -ry * 0.42f);
                L(rx * 0.32f, -ry * 0.24f);
                L(rx * 0.12f, -ry * 0.46f);
                L(-rx * 0.04f, -ry * 0.28f);
                Q(-rx * 0.14f, -ry * 0.12f, -rx * 0.13f, ry * 0.2f);
            }
            if (kind == 1) {
                Q(-rx * 0.2f, ry * 0.8f, -rx * 0.38f, ry * 1.25f);
                Q(-rx * 0.62f, ry * 0.8f, -rx * 0.92f, ry * 0.48f);
            } else {
                L(-rx * 0.15f, ry * 0.24f);
                Q(-rx * 0.45f, ry * 0.14f, -rx * 0.6f, ry * 0.42f);
                L(-rx * 0.92f, ry * 0.48f);
            }
            Z();
        }

        /* ------------------------------------------------------------ faces */

        void face() {
            int et = E_DOT;
            float lidTilt = 0;
            float lidCut = 0;
            float browAng = -4;
            float browUp = 0;
            int mt = M_LINE;
            float farBrowAng = Float.NaN;
            float farBrowUp = 0;
            switch (expr) {
                case "happy":
                    browAng = -8;
                    browUp = 0.2f;
                    mt = M_SMILE;
                    break;
                case "laugh":
                    et = E_ARC;
                    browAng = -10;
                    browUp = 0.4f;
                    mt = M_LAUGH;
                    break;
                case "angry":
                    et = E_LID;
                    lidTilt = 26;
                    lidCut = 0.32f;
                    browAng = 28;
                    browUp = -0.25f;
                    mt = M_SNARL;
                    break;
                case "surprised":
                    et = E_WIDE;
                    browAng = -6;
                    browUp = 0.7f;
                    mt = M_O;
                    break;
                case "scared":
                    et = E_WIDE;
                    browAng = -26;
                    browUp = 0.5f;
                    mt = M_SCARED;
                    break;
                case "worried":
                    lidTilt = -14;
                    browAng = -24;
                    browUp = 0.25f;
                    mt = M_WAVY;
                    break;
                case "sad":
                    et = E_LID;
                    lidTilt = -18;
                    lidCut = 0.25f;
                    browAng = -26;
                    browUp = 0.08f;
                    mt = M_FROWN;
                    break;
                case "determined":
                    et = E_LID;
                    lidTilt = 14;
                    lidCut = 0.26f;
                    browAng = 18;
                    browUp = -0.15f;
                    mt = M_FIRM;
                    break;
                case "smug":
                    et = E_LID;
                    lidTilt = -4;
                    lidCut = 0.46f;
                    browAng = 4;
                    browUp = -0.05f;
                    farBrowAng = -14;
                    farBrowUp = 0.4f;
                    mt = M_SMIRK;
                    break;
                case "sleepy":
                    et = E_SLEEPY;
                    browAng = 2;
                    browUp = -0.12f;
                    mt = M_SMALLO;
                    break;
                case "shout":
                    et = E_LID;
                    lidTilt = 14;
                    lidCut = 0.12f;
                    browAng = 20;
                    browUp = 0.05f;
                    mt = M_SHOUT;
                    break;
                default:
                    break;
            }
            if (p.talk) {
                if (mt == M_FIRM) {
                    mt = M_SNARL;
                } else if (mt == M_WAVY) {
                    mt = M_SCARED;
                } else if (mt == M_LINE) {
                    mt = M_TALK;
                }
            }
            float nearX = fcx - sep;
            float farX = fcx + sep * 0.95f;
            eye(nearX, eyeY, eyeW, eyeH, et, lidTilt, lidCut, false);
            if (!skipFarEye) {
                eye(farX, eyeY, eyeW * farK, eyeH, et, lidTilt, lidCut, true);
            }
            if (browW > 0) {
                float by = eyeY - eyeH - browGap - browUp * eyeH;
                if (et == E_WIDE) {
                    by -= eyeH * 0.3f;
                }
                brow(nearX, by, browLen, browAng, false);
                float fa = Float.isNaN(farBrowAng) ? browAng : farBrowAng;
                float fby = Float.isNaN(farBrowAng) ? by : eyeY - eyeH - browGap - farBrowUp * eyeH;
                brow(farX, fby, browLen * 0.9f, fa, true);
            }
            if (!noMouth) {
                if (plan == HUMAN && has("beard") && ComicInk.luminance(hairC) < 0.3f) {
                    // a mouth needs a gap in a dark beard or it vanishes into it
                    boolean open = mt != M_LINE && mt != M_FIRM && mt != M_SMIRK && mt != M_WAVY && mt != M_SMILE
                            && mt != M_FROWN;
                    ovalP(mX, mY + (open ? mW * 0.06f : 0), mW * 0.62f, open ? mW * 0.4f : mW * 0.2f);
                    ink.fillOnly(shade(skin, -0.12f));
                }
                mouth(mt);
            }
            if (lod >= 1 && ("happy".equals(expr) || "laugh".equals(expr) || ref.fx.contains("hearts")) && !screen) {
                dotBlush(nearX - eyeW * 0.6f, eyeY + eyeH * 1.7f);
                dotBlush(farX + eyeW * 0.4f, eyeY + eyeH * 1.7f);
            }
        }

        void dotBlush(float x, float y) {
            ovalP(x, y, eyeW * 1.5f, eyeH * 0.5f);
            ink.colourFill(ComicInk.withAlpha(0xFFF0607A, 80));
        }

        int featureCol() {
            return screen ? glowC : EYE;
        }

        void eye(float cx, float cy, float w, float h, int et, float tilt, float cut, boolean far) {
            int col = featureCol();
            float thin = px(Math.max(0.8f, w * 0.18f));
            float stroke = px(Math.max(1.6f, w * 0.75f));
            switch (et) {
                case E_WIDE: {
                    if (slitEyes) {
                        oval(cx, cy, w * 1.35f, h * 1.2f, 0xFFF2C230, DW * 0.9f);
                        oval(cx + w * 0.12f, cy, w * 0.28f, h * 1.0f, EYE, 0);
                        highlight(cx, cy, w, h);
                        break;
                    }
                    oval(cx, cy, w * 1.45f, h * 1.25f, screen ? shade(glowC, -0.6f) : WHITE, DW * 0.9f);
                    oval(cx + w * 0.18f, cy + h * 0.05f, w * 0.6f, h * 0.6f, col, thin);
                    highlight(cx + w * 0.18f, cy + h * 0.05f, w * 0.6f, h * 0.6f);
                    break;
                }
                case E_ARC: {
                    B();
                    M(cx - w * 1.15f, cy + h * 0.25f);
                    Q(cx, cy - h * 1.0f, cx + w * 1.15f, cy + h * 0.25f);
                    lineFeature(stroke);
                    break;
                }
                case E_SQUEEZE: {
                    float s = far ? -1 : 1;
                    B();
                    M(cx - s * w, cy - h * 0.6f);
                    L(cx + s * w * 0.9f, cy);
                    L(cx - s * w, cy + h * 0.6f);
                    lineFeature(stroke);
                    break;
                }
                case E_SLEEPY: {
                    lidEye(cx, cy, w, h, 0, 0.58f, far);
                    ink.shape(col, thin);
                    B();
                    M(cx - w * 1.25f, cy - h * 0.08f);
                    Q(cx, cy + h * 0.12f, cx + w * 1.25f, cy - h * 0.08f);
                    lineFeature(stroke * 0.8f);
                    break;
                }
                case E_LID: {
                    lidEye(cx, cy, w, h, tilt, cut, far);
                    if (slitEyes) {
                        ink.shape(0xFFF2C230, thin);
                        lidEye(cx + w * 0.12f, cy + h * 0.05f, w * 0.3f, h * 0.92f, tilt, cut, far);
                        ink.shape(EYE, 0);
                    } else if (lod >= 2 && !screen) {
                        ink.shape(irisC, thin);
                        lidEye(cx + w * 0.1f, cy + h * 0.1f, w * 0.5f, h * 0.5f, tilt, cut - 0.05f, far);
                        ink.shape(EYE, 0);
                    } else {
                        ink.shape(col, thin);
                    }
                    highlight(cx, cy + h * 0.25f, w, h * 0.7f);
                    float slope = (float) Math.tan(rad(tilt)) * (far ? -1 : 1);
                    float ly = cy - h + cut * 2 * h;
                    B();
                    M(cx - w * 1.3f, ly - slope * w * 1.3f);
                    L(cx + w * 1.3f, ly + slope * w * 1.3f);
                    lineFeature(stroke * 0.7f);
                    break;
                }
                default: {
                    if (slitEyes) {
                        oval(cx, cy, w * 1.1f, h, 0xFFF2C230, thin);
                        oval(cx + w * 0.12f, cy, w * 0.3f, h * 0.85f, EYE, 0);
                    } else if (lod >= 2 && !screen) {
                        oval(cx, cy, w, h, irisC, thin);
                        oval(cx + w * 0.08f, cy + h * 0.06f, w * 0.52f, h * 0.52f, EYE, 0);
                    } else {
                        oval(cx, cy, w, h, col, thin);
                    }
                    highlight(cx, cy, w, h);
                    break;
                }
            }
        }

        void lineFeature(float weight) {
            if (screen) {
                ink.lineOnly(weight * 1.3f, glowC);
            } else {
                ink.lineOnly(weight);
            }
        }

        void highlight(float cx, float cy, float w, float h) {
            if (screen) {
                return;
            }
            if (w * 2 < 3.2f) {
                return;
            }
            dotFill(cx - w * 0.3f, cy - h * 0.38f, Math.max(0.9f, w * 0.34f), WHITE);
            if (lod >= 1) {
                dotFill(cx + w * 0.3f, cy + h * 0.35f, w * 0.15f, WHITE);
            }
        }

        /** An eye clipped by a lid line. */
        void lidEye(float cx, float cy, float w, float h, float tilt, float cut, boolean far) {
            float slope = (float) Math.tan(rad(tilt)) * (far ? -1 : 1);
            float ly = cy - h + cut * 2 * h;
            int n = lod >= 2 ? 28 : 18;
            float[] xs = new float[n];
            float[] ys = new float[n];
            for (int k = 0; k < n; k++) {
                double a = Math.PI * 2 * k / n;
                xs[k] = cx + (float) Math.cos(a) * w;
                ys[k] = cy + (float) Math.sin(a) * h;
            }
            B();
            boolean started = false;
            for (int k = 0; k < n; k++) {
                float x0 = xs[k];
                float y0 = ys[k];
                float x1 = xs[(k + 1) % n];
                float y1 = ys[(k + 1) % n];
                float f0 = y0 - (ly + slope * (x0 - cx));
                float f1 = y1 - (ly + slope * (x1 - cx));
                boolean in0 = f0 >= 0;
                boolean in1 = f1 >= 0;
                if (in0) {
                    if (!started) {
                        M(x0, y0);
                        started = true;
                    } else {
                        L(x0, y0);
                    }
                }
                if (in0 != in1) {
                    float t = f0 / (f0 - f1);
                    float ix = x0 + (x1 - x0) * t;
                    float iy = y0 + (y1 - y0) * t;
                    if (!started) {
                        M(ix, iy);
                        started = true;
                    } else {
                        L(ix, iy);
                    }
                }
            }
            if (!started) {
                M(cx - w, cy);
                L(cx + w, cy);
            }
            Z();
        }

        void brow(float cx, float cy, float bl, float ang, boolean far) {
            float in = far ? -1 : 1;
            float dy = (float) Math.tan(rad(ang)) * bl * 0.5f;
            float x1 = cx - in * bl * 0.5f;
            float y1 = cy - dy;
            float x2 = cx + in * bl * 0.5f;
            float y2 = cy + dy;
            B();
            M(x1, y1);
            Q(cx, cy - bl * 0.16f, x2, y2);
            float wpx = Math.max(browW, 1.4f);
            if (screen) {
                ink.lineOnly(px(wpx * 1.2f), glowC);
            } else {
                ink.lineOnly(px(wpx), browC);
            }
        }

        void mouth(int mt) {
            float w = mW;
            pen.save();
            pen.translate(mX, mY);
            int dark = screen ? glowC : MOUTH;
            float ol = px(Math.max(0.9f, w * 0.07f));
            float st = px(Math.max(1.3f, w * 0.12f));
            switch (mt) {
                case M_SMILE: {
                    B();
                    M(-w * 0.5f, -w * 0.04f);
                    Q(0, w * 0.04f, w * 0.5f, -w * 0.07f);
                    C(w * 0.45f, w * 0.42f, -w * 0.42f, w * 0.44f, -w * 0.5f, -w * 0.04f);
                    Z();
                    ink.shape(dark, ol);
                    tongue(0, w * 0.26f, w * 0.26f, w * 0.1f);
                    break;
                }
                case M_LAUGH: {
                    float k = 1.25f;
                    B();
                    M(-w * 0.5f * k, -w * 0.06f);
                    Q(0, w * 0.02f, w * 0.5f * k, -w * 0.1f);
                    C(w * 0.45f * k, w * 0.62f, -w * 0.45f * k, w * 0.64f, -w * 0.5f * k, -w * 0.06f);
                    Z();
                    ink.shape(dark, ol);
                    if (!screen) {
                        B();
                        M(-w * 0.45f, -w * 0.03f);
                        Q(0, w * 0.05f, w * 0.47f, -w * 0.06f);
                        L(w * 0.42f, w * 0.06f);
                        Q(0, w * 0.15f, -w * 0.4f, w * 0.08f);
                        Z();
                        ink.fillOnly(WHITE);
                    }
                    tongue(0, w * 0.36f, w * 0.32f, w * 0.13f);
                    break;
                }
                case M_SNARL: {
                    B();
                    M(-w * 0.5f, w * 0.08f);
                    Q(0, -w * 0.1f, w * 0.5f, w * 0.08f);
                    L(w * 0.38f, w * 0.34f);
                    Q(0, w * 0.22f, -w * 0.38f, w * 0.34f);
                    Z();
                    ink.shape(dark, ol);
                    if (!screen) {
                        B();
                        M(-w * 0.44f, w * 0.07f);
                        Q(0, -w * 0.07f, w * 0.44f, w * 0.07f);
                        L(w * 0.41f, w * 0.15f);
                        Q(0, w * 0.02f, -w * 0.41f, w * 0.15f);
                        Z();
                        ink.fillOnly(WHITE);
                        B();
                        M(-w * 0.44f, w * 0.07f);
                        Q(0, -w * 0.07f, w * 0.44f, w * 0.07f);
                        ink.lineOnly(ol);
                    }
                    break;
                }
                case M_O:
                    oval(0, w * 0.12f, w * 0.2f, w * 0.27f, dark, ol);
                    break;
                case M_SMALLO:
                    oval(w * 0.05f, w * 0.05f, w * 0.12f, w * 0.14f, dark, ol);
                    break;
                case M_SCARED: {
                    B();
                    M(-w * 0.5f, 0);
                    Q(-w * 0.25f, -w * 0.1f, 0, 0);
                    Q(w * 0.25f, w * 0.1f, w * 0.5f, 0);
                    L(w * 0.44f, w * 0.3f);
                    Q(w * 0.2f, w * 0.38f, 0, w * 0.3f);
                    Q(-w * 0.22f, w * 0.22f, -w * 0.44f, w * 0.3f);
                    Z();
                    ink.shape(dark, ol);
                    if (!screen) {
                        B();
                        M(-w * 0.44f, w * 0.02f);
                        Q(-w * 0.22f, -w * 0.06f, 0, w * 0.02f);
                        Q(w * 0.22f, w * 0.1f, w * 0.45f, w * 0.03f);
                        L(w * 0.44f, w * 0.1f);
                        Q(w * 0.22f, w * 0.17f, 0, w * 0.09f);
                        Q(-w * 0.22f, w * 0.02f, -w * 0.43f, w * 0.1f);
                        Z();
                        ink.fillOnly(WHITE);
                    }
                    break;
                }
                case M_WAVY: {
                    B();
                    M(-w * 0.42f, w * 0.04f);
                    Q(-w * 0.21f, -w * 0.12f, 0, w * 0.04f);
                    Q(w * 0.21f, w * 0.18f, w * 0.42f, w * 0.0f);
                    lineFeature(st);
                    break;
                }
                case M_FROWN: {
                    B();
                    M(-w * 0.4f, w * 0.14f);
                    Q(0, -w * 0.18f, w * 0.4f, w * 0.14f);
                    lineFeature(st);
                    break;
                }
                case M_FIRM: {
                    B();
                    M(-w * 0.42f, w * 0.08f);
                    Q(-w * 0.32f, 0, -w * 0.2f, 0);
                    L(w * 0.24f, 0);
                    Q(w * 0.34f, 0, w * 0.42f, w * 0.08f);
                    lineFeature(st);
                    break;
                }
                case M_SMIRK: {
                    B();
                    M(-w * 0.38f, w * 0.05f);
                    Q(w * 0.1f, w * 0.12f, w * 0.46f, -w * 0.14f);
                    lineFeature(st);
                    B();
                    M(w * 0.4f, -w * 0.2f);
                    Q(w * 0.52f, -w * 0.12f, w * 0.48f, -w * 0.04f);
                    lineFeature(st * 0.6f);
                    break;
                }
                case M_SHOUT: {
                    B();
                    M(-w * 0.55f, -w * 0.02f);
                    Q(0, -w * 0.14f, w * 0.55f, -w * 0.02f);
                    C(w * 0.55f, w * 0.5f, w * 0.25f, w * 0.78f, 0, w * 0.78f);
                    C(-w * 0.25f, w * 0.78f, -w * 0.55f, w * 0.5f, -w * 0.55f, -w * 0.02f);
                    Z();
                    ink.shape(dark, ol);
                    if (!screen) {
                        B();
                        M(-w * 0.48f, -w * 0.0f);
                        Q(0, -w * 0.1f, w * 0.48f, -w * 0.0f);
                        L(w * 0.46f, w * 0.1f);
                        Q(0, w * 0.0f, -w * 0.46f, w * 0.1f);
                        Z();
                        ink.fillOnly(WHITE);
                    }
                    tongue(0, w * 0.6f, w * 0.32f, w * 0.14f);
                    break;
                }
                case M_TALK: {
                    B();
                    M(-w * 0.36f, 0);
                    Q(0, w * 0.06f, w * 0.38f, -w * 0.02f);
                    Q(w * 0.3f, w * 0.28f, 0, w * 0.27f);
                    Q(-w * 0.3f, w * 0.26f, -w * 0.36f, 0);
                    Z();
                    ink.shape(dark, ol);
                    tongue(0, w * 0.2f, w * 0.18f, w * 0.06f);
                    break;
                }
                default: {
                    B();
                    M(-w * 0.36f, w * 0.0f);
                    Q(0, w * 0.1f, w * 0.38f, -w * 0.04f);
                    lineFeature(st);
                    break;
                }
            }
            pen.restore();
        }

        void tongue(float cx, float cy, float w, float h) {
            if (screen || lod == 0 && mW < 10) {
                return;
            }
            ovalP(cx, cy, w, h);
            ink.colourFill(TONGUE);
        }

        /* ------------------------------------------------------------ extras on the face */

        void faceExtras() {
            float nearX = fcx - sep;
            float farX = fcx + sep * 0.95f;
            if (has("glasses")) {
                float r = Math.max(eyeW * 1.75f, eyeH * 1.15f);
                B();
                ovalP(nearX, eyeY, r, r * 0.92f);
                ink.colourFill(ComicInk.withAlpha(0xFFDDF2FF, 32));
                ovalP(nearX, eyeY, r, r * 0.92f);
                ink.lineOnly(DW * 1.1f);
                ovalP(farX, eyeY, r * 0.85f, r * 0.92f);
                ink.colourFill(ComicInk.withAlpha(0xFFDDF2FF, 32));
                ovalP(farX, eyeY, r * 0.85f, r * 0.92f);
                ink.lineOnly(DW * 1.1f);
                B();
                M(nearX + r, eyeY - r * 0.2f);
                Q((nearX + farX) / 2, eyeY - r * 0.45f, farX - r * 0.85f, eyeY - r * 0.2f);
                M(nearX - r, eyeY - r * 0.1f);
                L(-rx * 0.5f, eyeY - r * 0.05f);
                ink.lineOnly(DW * 1.1f);
                if (lod >= 1) {
                    B();
                    M(nearX - r * 0.4f, eyeY - r * 0.55f);
                    L(nearX - r * 0.05f, eyeY - r * 0.7f);
                    ink.colourLine(DW * 0.9f, ComicInk.withAlpha(WHITE, 200));
                }
            }
            if (has("eyepatch")) {
                B();
                M(farX - eyeW * 1.1f, eyeY - eyeH * 1.3f);
                Q(rx * 0.0f, -ry * 0.55f, -rx * 0.95f, -ry * 0.3f);
                M(farX - eyeW * 0.6f, eyeY + eyeH * 0.9f);
                Q(rx * 0.0f, ry * 0.3f, -rx * 0.9f, ry * 0.15f);
                ink.lineOnly(DW * 1.2f);
                oval(farX, eyeY, eyeW * 1.6f, eyeH * 1.25f, 0xFF1C1A20, DW);
            }
            if (has("goggles") && !hatCovers()) {
                goggles(nearX, farX, -ry * 0.48f);
            }
        }

        void goggles(float nearX, float farX, float gy) {
            float r = rx * 0.22f;
            B();
            M(-rx * 1.02f, gy + ry * 0.02f);
            Q(0, gy - ry * 0.14f, rx * 0.98f, gy - ry * 0.04f);
            L(rx * 0.98f, gy + ry * 0.12f);
            Q(0, gy + ry * 0.03f, -rx * 1.02f, gy + ry * 0.18f);
            Z();
            ink.shape(0xFF3A3540, DW);
            oval(nearX, gy, r, r, 0xFFB9C3CC, DW);
            oval(nearX, gy, r * 0.72f, r * 0.72f, 0xFF7EC8E8, DW * 0.7f);
            oval(farX, gy - ry * 0.02f, r * 0.85f, r, 0xFFB9C3CC, DW);
            oval(farX, gy - ry * 0.02f, r * 0.6f, r * 0.72f, 0xFF7EC8E8, DW * 0.7f);
            if (lod >= 1) {
                B();
                M(nearX - r * 0.35f, gy - r * 0.3f);
                L(nearX - r * 0.05f, gy - r * 0.45f);
                ink.colourLine(DW, WHITE);
            }
        }

        void beard() {
            B();
            M(-rx * 0.36f, ry * 0.22f);
            C(-rx * 0.48f, ry * 0.7f, -rx * 0.15f, ry * 1.18f, rx * 0.3f, ry * 1.24f);
            C(rx * 0.8f, ry * 1.24f, rx * 1.02f, ry * 0.8f, rx * 0.97f, ry * 0.4f);
            Q(rx * 0.78f, ry * 0.5f, rx * 0.55f, ry * 0.46f);
            Q(rx * 0.3f, ry * 0.44f, rx * 0.12f, ry * 0.5f);
            Q(-rx * 0.08f, ry * 0.52f, -rx * 0.18f, ry * 0.36f);
            Q(-rx * 0.24f, ry * 0.26f, -rx * 0.36f, ry * 0.22f);
            Z();
            ink.shape(hairC, LW * 0.9f);
            if (lod >= 1) {
                B();
                M(rx * 0.0f, ry * 0.75f);
                Q(rx * 0.1f, ry * 0.95f, rx * 0.05f, ry * 1.05f);
                M(rx * 0.55f, ry * 0.8f);
                Q(rx * 0.62f, ry * 0.95f, rx * 0.5f, ry * 1.08f);
                ink.lineOnly(DW * 0.55f);
            }
        }

        void moustache() {
            float y = mY - mW * 0.16f;
            float cx = mX;
            float w = mW * 0.62f;
            B();
            M(cx, y - w * 0.18f);
            Q(cx + w * 0.55f, y - w * 0.35f, cx + w * 0.95f, y + w * 0.12f);
            Q(cx + w * 0.5f, y + w * 0.02f, cx, y + w * 0.12f);
            Q(cx - w * 0.5f, y + w * 0.02f, cx - w * 0.95f, y + w * 0.12f);
            Q(cx - w * 0.55f, y - w * 0.35f, cx, y - w * 0.18f);
            Z();
            ink.shape(hairC, DW * 1.1f);
        }

        /* ------------------------------------------------------------ hats */

        void hats() {
            hats(0);
        }

        void hats(float lift) {
            float d = -lift;
            if ("afro".equals(hairStyle) && plan == HUMAN) {
                d -= ry * 0.38f;
            } else if ("curly".equals(hairStyle) && plan == HUMAN) {
                d -= ry * 0.1f;
            }
            int hc = def.accent != 0 ? accC : 0;
            switch (hat) {
                case "cap": {
                    int c = hc != 0 ? hc : accC;
                    B();
                    M(-rx * 1.0f, -ry * 0.15f + d);
                    C(-rx * 1.05f, -ry * 1.3f + d, rx * 0.95f, -ry * 1.35f + d, rx * 1.0f, -ry * 0.32f + d);
                    Q(rx * 0.1f, -ry * 0.18f + d, -rx * 1.0f, -ry * 0.15f + d);
                    Z();
                    ink.shape(c, LW);
                    B();
                    M(rx * 0.5f, -ry * 0.35f + d);
                    Q(rx * 1.25f, -ry * 0.45f + d, rx * 1.62f, -ry * 0.2f + d);
                    Q(rx * 1.25f, -ry * 0.06f + d, rx * 0.55f, -ry * 0.2f + d);
                    Z();
                    ink.shape(shade(c, -0.25f), LW);
                    if (lod >= 1) {
                        B();
                        M(rx * 0.0f, -ry * 1.08f + d);
                        Q(rx * 0.45f, -ry * 0.75f + d, rx * 0.5f, -ry * 0.32f + d);
                        ink.lineOnly(DW * 0.6f);
                        oval(-rx * 0.05f, -ry * 1.1f + d, rx * 0.09f, ry * 0.06f, c, DW * 0.7f);
                    }
                    break;
                }
                case "beanie": {
                    int c = hc != 0 ? hc : accC;
                    B();
                    M(-rx * 1.04f, -ry * 0.12f + d);
                    C(-rx * 1.1f, -ry * 1.42f + d, rx * 1.05f, -ry * 1.48f + d, rx * 1.04f, -ry * 0.24f + d);
                    Q(0, -ry * 0.06f + d, -rx * 1.04f, -ry * 0.12f + d);
                    Z();
                    ink.shape(c, LW);
                    B();
                    M(-rx * 1.07f, -ry * 0.42f + d);
                    Q(0, -ry * 0.6f + d, rx * 1.07f, -ry * 0.52f + d);
                    L(rx * 1.06f, -ry * 0.2f + d);
                    Q(0, -ry * 0.03f + d, -rx * 1.06f, -ry * 0.08f + d);
                    Z();
                    ink.shape(shade(c, -0.18f), LW);
                    if (lod >= 1) {
                        B();
                        for (int k = -3; k <= 3; k++) {
                            float x = k * rx * 0.28f;
                            M(x, -ry * 0.48f + d + Math.abs(k) * ry * 0.01f);
                            L(x, -ry * 0.12f + d);
                        }
                        ink.lineOnly(DW * 0.5f);
                    }
                    oval(-rx * 0.08f, -ry * 1.36f + d, rx * 0.26f, rx * 0.24f, shade(c, 0.35f), LW);
                    break;
                }
                case "helmet": {
                    int c = hc != 0 ? hc : 0xFFF0B132;
                    B();
                    M(-rx * 1.12f, ry * 0.02f + d);
                    C(-rx * 1.18f, -ry * 1.5f + d, rx * 1.12f, -ry * 1.55f + d, rx * 1.14f, -ry * 0.25f + d);
                    Q(rx * 1.4f, -ry * 0.2f + d, rx * 1.36f, -ry * 0.04f + d);
                    Q(rx * 0.9f, -ry * 0.1f + d, rx * 0.55f, -ry * 0.05f + d);
                    Q(-rx * 0.3f, -ry * 0.02f + d, -rx * 1.12f, ry * 0.02f + d);
                    Z();
                    ink.shape(c, LW);
                    B();
                    M(-rx * 0.35f, -ry * 1.12f + d);
                    Q(rx * 0.55f, -ry * 1.1f + d, rx * 1.02f, -ry * 0.38f + d);
                    ink.lineOnly(LW * 1.8f);
                    ink.colourLine(LW * 1.0f, shade(c, 0.45f));
                    B();
                    M(-rx * 0.28f, ry * 0.0f + d);
                    L(rx * 0.35f, ry * 0.92f);
                    ink.lineOnly(DW);
                    break;
                }
                case "crown": {
                    float y0 = -ry * 0.6f + d;
                    B();
                    M(-rx * 0.85f, y0 + ry * 0.05f);
                    L(-rx * 0.95f, -ry * 1.28f + d);
                    L(-rx * 0.52f, -ry * 0.95f + d);
                    L(-rx * 0.18f, -ry * 1.5f + d);
                    L(rx * 0.2f, -ry * 1.0f + d);
                    L(rx * 0.56f, -ry * 1.45f + d);
                    L(rx * 0.76f, -ry * 0.95f + d);
                    L(rx * 1.02f, -ry * 1.22f + d);
                    L(rx * 0.95f, y0 + ry * 0.02f);
                    Q(0, y0 + ry * 0.18f, -rx * 0.85f, y0 + ry * 0.05f);
                    Z();
                    ink.shape(GOLD, LW);
                    B();
                    M(-rx * 0.88f, y0 - ry * 0.12f);
                    Q(0, y0 + ry * 0.02f, rx * 0.97f, y0 - ry * 0.15f);
                    ink.lineOnly(DW * 0.8f);
                    oval(-rx * 0.15f, y0 - ry * 0.02f, rx * 0.11f, rx * 0.11f, 0xFFD6283A, DW * 0.7f);
                    oval(rx * 0.5f, y0 - ry * 0.04f, rx * 0.09f, rx * 0.1f, 0xFF2A7AD6, DW * 0.7f);
                    break;
                }
                case "top": {
                    int c = 0xFF26232B;
                    float by = -ry * 0.78f + d;
                    oval(rx * 0.05f, by, rx * 1.35f, ry * 0.22f, c, LW);
                    B();
                    M(-rx * 0.75f, by - ry * 0.02f);
                    L(-rx * 0.82f, -ry * 2.12f + d);
                    Q(rx * 0.02f, -ry * 2.26f + d, rx * 0.88f, -ry * 2.1f + d);
                    L(rx * 0.8f, by - ry * 0.04f);
                    Q(0, by + ry * 0.12f, -rx * 0.75f, by - ry * 0.02f);
                    Z();
                    ink.shape(c, LW);
                    B();
                    M(-rx * 0.77f, by - ry * 0.2f);
                    Q(rx * 0.02f, by - ry * 0.06f, rx * 0.81f, by - ry * 0.22f);
                    L(rx * 0.82f, by - ry * 0.46f);
                    Q(rx * 0.02f, by - ry * 0.3f, -rx * 0.79f, by - ry * 0.44f);
                    Z();
                    ink.shape(hc != 0 ? hc : 0xFFC0303A, DW);
                    B();
                    M(-rx * 1.3f, by);
                    C(-rx * 1.3f, by + ry * 0.3f, rx * 1.4f, by + ry * 0.3f, rx * 1.4f, by);
                    Q(rx * 0.05f, by + ry * 0.14f, -rx * 1.3f, by);
                    Z();
                    ink.shape(c, LW * 0.8f);
                    break;
                }
                case "wizard": {
                    int c = hc != 0 ? hc : 0xFF3B47B5;
                    float by = -ry * 0.72f + d;
                    oval(rx * 0.0f, by, rx * 1.55f, ry * 0.25f, shade(c, -0.15f), LW);
                    B();
                    M(-rx * 0.85f, by - ry * 0.02f);
                    C(-rx * 0.6f, -ry * 1.4f + d, -rx * 0.35f, -ry * 2.0f + d, -rx * 0.1f, -ry * 2.42f + d);
                    Q(-rx * 0.38f, -ry * 2.62f + d, -rx * 0.85f, -ry * 2.38f + d);
                    Q(-rx * 0.4f, -ry * 2.36f + d, rx * 0.05f, -ry * 2.12f + d);
                    C(rx * 0.4f, -ry * 1.6f + d, rx * 0.75f, -ry * 1.1f + d, rx * 0.92f, by - ry * 0.04f);
                    Q(0, by + ry * 0.12f, -rx * 0.85f, by - ry * 0.02f);
                    Z();
                    ink.shape(c, LW);
                    starPath(rx * 0.15f, -ry * 1.35f + d, rx * 0.2f, 10);
                    ink.shape(GOLD, DW * 0.7f);
                    starPath(-rx * 0.35f, -ry * 1.9f + d, rx * 0.12f, -8);
                    ink.shape(GOLD, DW * 0.7f);
                    break;
                }
                case "pirate": {
                    int c = 0xFF2A2428;
                    B();
                    M(-rx * 1.32f, -ry * 0.42f + d);
                    Q(-rx * 1.25f, -ry * 1.2f + d, -rx * 0.4f, -ry * 1.0f + d);
                    Q(rx * 0.1f, -ry * 1.6f + d, rx * 0.62f, -ry * 1.02f + d);
                    Q(rx * 1.3f, -ry * 1.15f + d, rx * 1.38f, -ry * 0.48f + d);
                    Q(rx * 0.95f, -ry * 0.68f + d, rx * 0.6f, -ry * 0.52f + d);
                    Q(0, -ry * 0.42f + d, -rx * 0.6f, -ry * 0.48f + d);
                    Q(-rx * 1.0f, -ry * 0.62f + d, -rx * 1.32f, -ry * 0.42f + d);
                    Z();
                    ink.shape(c, LW);
                    B();
                    M(-rx * 1.25f, -ry * 0.55f + d);
                    Q(-rx * 1.18f, -ry * 1.1f + d, -rx * 0.42f, -ry * 0.92f + d);
                    Q(rx * 0.1f, -ry * 1.48f + d, rx * 0.6f, -ry * 0.94f + d);
                    Q(rx * 1.2f, -ry * 1.05f + d, rx * 1.3f, -ry * 0.55f + d);
                    ink.colourLine(DW * 1.1f, GOLD);
                    float sx = rx * 0.08f;
                    float sy = -ry * 0.82f + d;
                    oval(sx, sy, rx * 0.16f, rx * 0.15f, WHITE, DW * 0.5f);
                    if (lod >= 1) {
                        dotFill(sx - rx * 0.06f, sy, rx * 0.04f, c);
                        dotFill(sx + rx * 0.06f, sy, rx * 0.04f, c);
                    }
                    break;
                }
                case "chef": {
                    B();
                    M(-rx * 0.85f, -ry * 0.82f + d);
                    C(-rx * 1.38f, -ry * 1.3f + d, -rx * 0.92f, -ry * 1.95f + d, -rx * 0.38f, -ry * 1.72f + d);
                    C(-rx * 0.22f, -ry * 2.2f + d, rx * 0.48f, -ry * 2.2f + d, rx * 0.52f, -ry * 1.72f + d);
                    C(rx * 1.02f, -ry * 1.9f + d, rx * 1.38f, -ry * 1.28f + d, rx * 0.92f, -ry * 0.85f + d);
                    Z();
                    ink.shape(WHITE, LW);
                    B();
                    M(-rx * 0.92f, -ry * 0.88f + d);
                    Q(0, -ry * 0.72f + d, rx * 0.98f, -ry * 0.9f + d);
                    L(rx * 0.98f, -ry * 0.42f + d);
                    Q(0, -ry * 0.25f + d, -rx * 0.95f, -ry * 0.38f + d);
                    Z();
                    ink.shape(0xFFF2F0EA, LW);
                    if (lod >= 1) {
                        B();
                        M(-rx * 0.4f, -ry * 1.4f + d);
                        Q(-rx * 0.3f, -ry * 1.1f + d, -rx * 0.35f, -ry * 0.9f + d);
                        M(rx * 0.3f, -ry * 1.45f + d);
                        Q(rx * 0.38f, -ry * 1.15f + d, rx * 0.3f, -ry * 0.92f + d);
                        ink.lineOnly(DW * 0.55f);
                    }
                    break;
                }
                case "press": {
                    int c = hc != 0 ? hc : 0xFF8A7A66;
                    B();
                    M(-rx * 0.8f, -ry * 0.55f + d);
                    C(-rx * 0.95f, -ry * 1.25f + d, -rx * 0.6f, -ry * 1.45f + d, -rx * 0.1f, -ry * 1.28f + d);
                    Q(rx * 0.12f, -ry * 1.42f + d, rx * 0.45f, -ry * 1.38f + d);
                    C(rx * 0.9f, -ry * 1.3f + d, rx * 0.95f, -ry * 0.9f + d, rx * 0.86f, -ry * 0.55f + d);
                    Z();
                    ink.shape(c, LW);
                    B();
                    M(-rx * 0.84f, -ry * 0.8f + d);
                    Q(0, -ry * 0.65f + d, rx * 0.9f, -ry * 0.82f + d);
                    L(rx * 0.88f, -ry * 0.58f + d);
                    Q(0, -ry * 0.42f + d, -rx * 0.82f, -ry * 0.56f + d);
                    Z();
                    ink.shape(0xFF2B2630, DW);
                    // the card, then the brim
                    float cx = rx * 0.3f;
                    float cy = -ry * 0.92f + d;
                    pen.save();
                    pen.translate(cx, cy);
                    pen.rotate(-8);
                    ink.rect(-rx * 0.3f, -ry * 0.17f, rx * 0.3f, ry * 0.15f, WHITE, DW * 0.8f);
                    if (lod >= 1) {
                        pen.scale(dir, 1);
                        float ts = ry * 0.17f;
                        float tw = pen.textWidth("PRESS", ts, ComicPen.FONT_BOLD);
                        ink.text("PRESS", -tw / 2, ts * 0.38f, ts, ComicPen.FONT_BOLD);
                    } else {
                        B();
                        M(-rx * 0.18f, 0);
                        L(rx * 0.18f, 0);
                        ink.lineOnly(DW * 0.6f);
                    }
                    pen.restore();
                    B();
                    M(-rx * 1.32f, -ry * 0.42f + d);
                    Q(-rx * 1.0f, -ry * 0.68f + d, 0, -ry * 0.6f + d);
                    Q(rx * 1.0f, -ry * 0.6f + d, rx * 1.45f, -ry * 0.42f + d);
                    Q(rx * 1.1f, -ry * 0.28f + d, 0, -ry * 0.36f + d);
                    Q(-rx * 1.05f, -ry * 0.28f + d, -rx * 1.32f, -ry * 0.42f + d);
                    Z();
                    ink.shape(c, LW);
                    break;
                }
                case "headset": {
                    B();
                    M(-rx * 0.42f, ry * 0.02f);
                    C(-rx * 0.62f, -ry * 1.4f + d, rx * 0.55f, -ry * 1.5f + d, rx * 0.78f, -ry * 0.72f);
                    ink.lineOnly(LW * 1.8f);
                    ink.colourLine(LW * 0.9f, 0xFF4A4754);
                    ink.roundRect(-rx * 0.6f, -ry * 0.22f, -rx * 0.2f, ry * 0.36f, rx * 0.14f, 0xFF35323C, LW * 0.9f);
                    B();
                    M(-rx * 0.32f, ry * 0.3f);
                    Q(-rx * 0.05f, ry * 0.75f, mX - rx * 0.1f, mY + ry * 0.04f);
                    ink.lineOnly(DW * 1.5f);
                    oval(mX - rx * 0.1f, mY + ry * 0.04f, rx * 0.08f, rx * 0.08f, hc != 0 ? hc : accC, DW * 0.8f);
                    break;
                }
                default:
                    break;
            }
            if (has("goggles") && hatCovers() && plan != FISH) {
                goggles(fcx - sep, fcx + sep * 0.95f, -ry * 0.42f + d * 0.5f);
            }
        }

        /* ------------------------------------------------------------ body extras */

        void cape() {
            float flow = (p.speed || p.flying || "jump".equals(p.name) || "fall".equals(p.name)) ? 1f : 0f;
            pen.save();
            pen.translate(hipX, hipY);
            pen.rotate(p.lean);
            float s = sw;
            float t = T;
            int c = accC;
            B();
            M(-s * 0.9f, -t * 0.98f);
            Q(s * 0.2f, -t * 1.05f, s * 0.55f, -t * 0.95f);
            Q(s * 0.1f - flow * s * 0.6f, t * 0.4f, -s * 0.4f - flow * s * 2.2f, t * 1.3f - flow * t * 0.6f);
            Q(-s * 1.3f - flow * s * 2.0f, t * 1.5f - flow * t * 0.7f, -s * 2.15f - flow * s * 2.3f, t * 1.22f - flow * t * 0.8f);
            Q(-s * 1.75f - flow * s, -t * 0.2f, -s * 0.9f, -t * 0.98f);
            Z();
            ink.shape(c, LW);
            if (colour) {
                B();
                M(-s * 0.9f, -t * 0.98f);
                Q(-s * 1.75f - flow * s, -t * 0.2f, -s * 2.15f - flow * s * 2.3f, t * 1.22f - flow * t * 0.8f);
                Q(-s * 1.5f - flow * s * 1.5f, t * 0.4f - flow * t * 0.3f, -s * 0.9f, -t * 0.98f);
                Z();
                ink.colourFill(shade(c, -0.3f));
            }
            if (lod >= 1) {
                // a fold down the hanging cape
                B();
                M(-s * 1.25f, -t * 0.55f);
                Q(-s * 1.45f - flow * s * 0.8f, t * 0.4f, -s * 1.5f - flow * s * 1.8f, t * 1.15f - flow * t * 0.6f);
                ink.lineOnly(DW * 0.6f);
            }
            pen.restore();
        }

        /** The cape's collar over the shoulders and its clasp, drawn in front of the body. */
        void capeCollar() {
            pen.save();
            pen.translate(hipX, hipY);
            pen.rotate(p.lean);
            float s = sw;
            float t = T;
            B();
            M(-s * 1.0f, -t * 0.97f);
            Q(-s * 0.25f, -t * 1.1f, s * 0.48f, -t * 0.98f);
            L(s * 0.4f, -t * 0.86f);
            Q(-s * 0.2f, -t * 0.96f, -s * 0.9f, -t * 0.78f);
            Z();
            ink.shape(accC, DW * 1.2f);
            oval(s * 0.38f, -t * 0.9f, s * 0.13f, s * 0.13f, GOLD, DW);
            pen.restore();
        }

        void backpack(boolean strap) {
            pen.save();
            pen.translate(hipX, hipY);
            pen.rotate(p.lean);
            float s = sw;
            float t = T;
            int c = def.accent != 0 ? accC : 0xFF8C6A3E;
            if (!strap) {
                ink.roundRect(-s * 2.0f, -t * 1.0f, -s * 0.6f, -t * 0.12f, s * 0.4f, c, LW);
                if (colour) {
                    ink.roundRect(-s * 2.0f, -t * 0.62f, -s * 1.55f, -t * 0.12f, s * 0.2f, shade(c, -0.2f), 0);
                }
                ink.roundRect(-s * 2.08f, -t * 0.55f, -s * 1.35f, -t * 0.22f, s * 0.2f, shade(c, -0.1f), DW);
                B();
                M(-s * 1.95f, -t * 0.82f);
                Q(-s * 1.4f, -t * 0.7f, -s * 0.75f, -t * 0.85f);
                ink.lineOnly(DW * 0.8f);
            } else {
                B();
                M(-s * 0.55f, -t * 0.98f);
                Q(-s * 0.1f, -t * 0.8f, -s * 0.15f, -t * 0.3f);
                ink.lineOnly(LW * 2.4f);
                ink.colourLine(LW * 1.3f, shade(c, -0.2f));
            }
            pen.restore();
        }

        void apron() {
            pen.save();
            pen.translate(hipX, hipY);
            pen.rotate(p.lean);
            float s = sw;
            float t = T;
            float w = ww;
            float h = hw;
            float bel = bBelly * H;
            int c = def.accent != 0 ? ComicInk.mix(accC, WHITE, 0.55f) : 0xFFF4F1E8;
            B();
            M(-s * 0.25f, -t * 0.8f);
            L(s * 0.75f, -t * 0.82f);
            Q(s * 1.0f + bel, -t * 0.42f, w * 1.02f + bel * 0.8f, -t * 0.1f);
            L(h * 1.12f, t * 0.62f);
            Q(0, t * 0.74f, -h * 0.55f, t * 0.58f);
            Q(-h * 0.75f, -t * 0.25f, -s * 0.25f, -t * 0.8f);
            Z();
            ink.shape(c, LW);
            B();
            M(-s * 0.2f, -t * 0.8f);
            L(-s * 0.1f, -t * 1.02f);
            M(s * 0.7f, -t * 0.82f);
            L(s * 0.45f, -t * 1.02f);
            M(-w * 0.9f, -t * 0.3f);
            L(-h * 0.6f, -t * 0.3f);
            ink.lineOnly(DW);
            if (lod >= 1) {
                ink.roundRect(s * 0.05f, -t * 0.1f, s * 0.6f, t * 0.2f, s * 0.08f, c, DW * 0.8f);
            }
            pen.restore();
        }

        void badge() {
            pen.save();
            pen.translate(hipX, hipY);
            pen.rotate(p.lean);
            starPath(sw * 0.4f, -T * 0.68f, Math.max(H * 0.032f, 3f), 0);
            ink.shape(GOLD, DW);
            pen.restore();
        }

        void scarf() {
            boolean flow = p.speed || p.flying || "jump".equals(p.name) || "fall".equals(p.name);
            pen.save();
            pen.translate(hipX, hipY);
            pen.rotate(p.lean);
            float s = sw;
            float t = T;
            int c = accC;
            if (flow) {
                B();
                M(-s * 0.45f, -t * 1.02f);
                Q(-s * 1.4f, -t * 1.15f, -s * 2.3f, -t * 0.95f);
                L(-s * 2.15f, -t * 0.8f);
                Q(-s * 1.35f, -t * 0.88f, -s * 0.45f, -t * 0.85f);
                Z();
                ink.shape(shade(c, -0.12f), LW);
            } else {
                B();
                M(s * 0.05f, -t * 0.95f);
                L(s * 0.42f, -t * 0.95f);
                L(s * 0.5f, -t * 0.42f);
                L(s * 0.12f, -t * 0.47f);
                Z();
                ink.shape(shade(c, -0.12f), LW);
                if (lod >= 1) {
                    B();
                    M(s * 0.1f, -t * 0.6f);
                    L(s * 0.47f, -t * 0.58f);
                    ink.lineOnly(DW * 0.6f);
                }
            }
            B();
            M(-s * 0.72f, -t * 1.02f);
            Q(0, -t * 0.84f, s * 0.72f, -t * 1.0f);
            L(s * 0.62f, -t * 1.16f);
            Q(0, -t * 1.02f, -s * 0.64f, -t * 1.17f);
            Z();
            ink.shape(c, LW);
            pen.restore();
        }

        /* ------------------------------------------------------------ the oar (row pose) */

        void oar() {
            float hxp = (wrF[0] + wrN[0]) / 2;
            float hyp = (wrF[1] + wrN[1]) / 2;
            float bx = -0.34f * H;
            float by = 0.075f * H;
            float dx = bx - hxp;
            float dy = by - hyp;
            float l = len(dx, dy);
            float ux = dx / l;
            float uy = dy / l;
            float sx = hxp - ux * 0.1f * H;
            float sy = hyp - uy * 0.1f * H;
            float w = Math.max(0.011f * H, 1.2f);
            capsule(sx, sy, bx - ux * 0.1f * H, by - uy * 0.1f * H, w, w, 0xFFEDE8DC, LW * 0.8f);
            capsule(sx, sy, hxp + ux * 0.06f * H, hyp + uy * 0.06f * H, w * 1.5f, w * 1.5f, 0xFF4A3A30, LW * 0.8f);
            // the blade, a hatchet along the shaft
            pen.save();
            pen.translate(bx, by);
            pen.rotate((float) Math.toDegrees(Math.atan2(uy, ux)));
            float bl = 0.16f * H;
            float bw = 0.045f * H;
            B();
            M(-bl * 0.75f, -w);
            Q(-bl * 0.2f, -bw * 0.9f, bl * 0.3f, -bw * 0.75f);
            Q(bl * 0.4f, 0, bl * 0.3f, bw * 0.55f);
            Q(-bl * 0.2f, bw * 0.5f, -bl * 0.75f, w);
            Z();
            ink.shape(accC, LW * 0.85f);
            pen.restore();
            // water over the lower blade, ripples and a few drops
            ovalP(bx, by + bw * 0.6f, bl * 0.62f, bw * 0.75f);
            ink.colourFill(ComicInk.withAlpha(0xFF6FB4E0, 150));
            B();
            M(bx - bl * 0.75f, by + bw * 0.15f);
            Q(bx, by + bw * 0.55f, bx + bl * 0.75f, by + bw * 0.1f);
            M(bx - bl * 0.95f, by + bw * 0.75f);
            Q(bx - bl * 0.3f, by + bw * 1.05f, bx + bl * 0.1f, by + bw * 0.85f);
            ink.lineOnly(DW * 0.8f);
            for (int k = 0; k < 3; k++) {
                float ox = bx + bl * (0.35f + 0.28f * k);
                float oy = by - bw * (0.4f + 0.55f * (k == 1 ? 1.3f : k));
                float r = bw * (0.22f - 0.04f * k);
                dropPath(ox, oy, r);
                ink.shape(0xFFBFE6FA, DW * 0.6f);
            }
        }

        void dropPath(float x, float y, float r) {
            B();
            M(x, y - r * 1.8f);
            Q(x + r * 1.05f, y - r * 0.2f, x + r * 0.9f, y + r * 0.35f);
            C(x + r * 0.7f, y + r * 1.1f, x - r * 0.7f, y + r * 1.1f, x - r * 0.9f, y + r * 0.35f);
            Q(x - r * 1.05f, y - r * 0.2f, x, y - r * 1.8f);
            Z();
        }

        void speedLines() {
            if (!p.speed) {
                return;
            }
            float cy = (hipY + hy) / 2;
            float span = H * 0.45f;
            float[] ys = {-0.35f, -0.05f, 0.22f, 0.48f};
            float[] ls = {0.9f, 0.55f, 0.75f, 0.45f};
            B();
            for (int k = 0; k < ys.length; k++) {
                float y = cy + ys[k] * span;
                float x0 = -sw * 1.6f - H * 0.05f * k;
                if (p.flying) {
                    x0 = hipX - H * 0.55f;
                }
                M(x0, y);
                L(x0 - H * 0.28f * ls[k], y);
            }
            ink.lineOnly(DW * 0.8f);
        }

        /* ------------------------------------------------------------ furry bipeds */

        void drawFurry() {
            speedLines();
            if (has("cape")) {
                cape();
            }
            tail();
            if ("dragon".equals(sp)) {
                dragonWings();
            }
            if (has("backpack")) {
                backpack(false);
            }
            arm(false);
            leg(false);
            leg(true);
            if (wearsBottom) {
                pelvis();
            }
            if ("monster".equals(sp)) {
                monsterBody();
            } else {
                if ("dragon".equals(sp)) {
                    dragonSpikes();
                }
                torso(wearsTop ? topC : skin, wearsTop ? topSh : skinSh);
            }
            if (has("apron")) {
                apron();
            }
            if (has("badge")) {
                badge();
            }
            if (has("backpack")) {
                backpack(true);
            }
            if (has("scarf")) {
                scarf();
            }
            pen.save();
            pen.translate(hx, hy);
            pen.rotate(headAng);
            animalHead();
            pen.restore();
            if (p.row) {
                oar();
            }
            arm(true);
        }

        void tail() {
            float[] base = new float[2];
            tor(-hw * 0.85f, -T * 0.08f, base);
            float bx = base[0];
            float by = base[1];
            float s = H;
            switch (sp) {
                case "cat": {
                    B();
                    M(bx, by - s * 0.02f);
                    C(bx - s * 0.25f, by + s * 0.02f, bx - s * 0.3f, by - s * 0.2f, bx - s * 0.2f, by - s * 0.32f);
                    Q(bx - s * 0.12f, by - s * 0.4f, bx - s * 0.16f, by - s * 0.46f);
                    Q(bx - s * 0.24f, by - s * 0.42f, bx - s * 0.27f, by - s * 0.32f);
                    C(bx - s * 0.37f, by - s * 0.18f, bx - s * 0.3f, by + s * 0.07f, bx, by + s * 0.04f);
                    Z();
                    ink.shape(skin, LW);
                    break;
                }
                case "dog": {
                    B();
                    M(bx, by - s * 0.03f);
                    Q(bx - s * 0.16f, by - s * 0.05f, bx - s * 0.2f, by - s * 0.22f);
                    Q(bx - s * 0.12f, by - s * 0.12f, bx, by + s * 0.04f);
                    Z();
                    ink.shape(skin, LW);
                    break;
                }
                case "fox": {
                    B();
                    M(bx, by - s * 0.05f);
                    C(bx - s * 0.2f, by - s * 0.12f, bx - s * 0.42f, by - s * 0.08f, bx - s * 0.48f, by - s * 0.3f);
                    Q(bx - s * 0.42f, by - s * 0.02f, bx - s * 0.25f, by + s * 0.06f);
                    Q(bx - s * 0.12f, by + s * 0.08f, bx, by + s * 0.05f);
                    Z();
                    ink.shape(skin, LW);
                    B();
                    M(bx - s * 0.48f, by - s * 0.3f);
                    Q(bx - s * 0.45f, by - s * 0.12f, bx - s * 0.36f, by - s * 0.04f);
                    Q(bx - s * 0.32f, by - s * 0.18f, bx - s * 0.48f, by - s * 0.3f);
                    Z();
                    ink.shape(0xFFF6EFE4, LW * 0.8f);
                    break;
                }
                case "bear":
                    oval(bx - s * 0.02f, by, s * 0.05f, s * 0.05f, skin, LW);
                    break;
                case "rabbit":
                    furPath(bx - s * 0.03f, by, s * 0.065f, s * 0.065f, 7, 0.18f, 0.2f);
                    ink.shape(0xFFF8F6F2, LW);
                    break;
                case "dragon": {
                    // a thick tail that sweeps down to the ground and curls up into a spade
                    float gy = p.air ? by + s * 0.3f : Math.max(by + s * 0.12f, -s * 0.05f);
                    float dy = gy - by;
                    float[] c = {
                            bx + s * 0.04f, by - s * 0.02f,
                            bx - s * 0.14f, by + dy * 0.1f,
                            bx - s * 0.1f, gy,
                            bx - s * 0.3f, gy,
                            bx - s * 0.42f, gy,
                            bx - s * 0.47f, gy - s * 0.03f,
                            bx - s * 0.5f, gy - s * 0.11f};
                    float[] tip = taperChain(c, s * 0.065f, s * 0.018f);
                    ink.shape(skin, LW);
                    if (colour) {
                        taperChain(c, s * 0.03f, s * 0.006f);
                        ink.colourFill(skinSh);
                    }
                    // the spade, pointing on along the curl
                    float ux = tip[2];
                    float uy = tip[3];
                    float nx = -uy;
                    float ny = ux;
                    float sx = tip[0] - ux * s * 0.01f;
                    float sy = tip[1] - uy * s * 0.01f;
                    float L = s * 0.1f;
                    float W = s * 0.045f;
                    B();
                    M(sx, sy);
                    Q(sx + nx * W * 1.4f + ux * L * 0.2f, sy + ny * W * 1.4f + uy * L * 0.2f, sx + ux * L, sy + uy * L);
                    Q(sx - nx * W * 1.4f + ux * L * 0.2f, sy - ny * W * 1.4f + uy * L * 0.2f, sx, sy);
                    Z();
                    ink.shape(light, LW * 0.8f);
                    break;
                }
                default:
                    break;
            }
        }

        void dragonWings() {
            float[] root = new float[2];
            tor(-sw * 0.5f, -T * 0.85f, root);
            float x = root[0];
            float y = root[1];
            float s = H;
            float up = p.flying || "jump".equals(p.name) || "cheer".equals(p.name) ? 1.2f : 1f;
            B();
            M(x, y);
            L(x - s * 0.18f, y - s * 0.28f * up);
            L(x - s * 0.42f, y - s * 0.22f * up);
            Q(x - s * 0.36f, y - s * 0.1f, x - s * 0.4f, y - s * 0.0f);
            Q(x - s * 0.3f, y - s * 0.02f, x - s * 0.28f, y + s * 0.07f);
            Q(x - s * 0.18f, y + s * 0.02f, x - s * 0.12f, y + s * 0.12f);
            Q(x - s * 0.06f, y + s * 0.05f, x, y + s * 0.06f);
            Z();
            ink.shape(shade(skin, -0.15f), LW);
            B();
            M(x - s * 0.18f, y - s * 0.28f * up);
            L(x - s * 0.4f, y - s * 0.0f);
            M(x - s * 0.18f, y - s * 0.28f * up);
            L(x - s * 0.28f, y + s * 0.07f);
            M(x - s * 0.18f, y - s * 0.28f * up);
            L(x - s * 0.12f, y + s * 0.12f);
            ink.lineOnly(DW * 0.8f);
        }

        void dragonSpikes() {
            pen.save();
            pen.translate(hipX, hipY);
            pen.rotate(p.lean);
            float s = sw;
            float t = T;
            B();
            for (int k = 0; k < 3; k++) {
                float yy = -t * (0.35f + k * 0.25f);
                float xx = -ww * (1.0f + (k == 1 ? 0.02f : 0f));
                M(xx + s * 0.05f, yy - t * 0.08f);
                L(xx - s * 0.4f, yy - t * 0.02f);
                L(xx + s * 0.05f, yy + t * 0.08f);
                Z();
            }
            ink.shape(light, DW);
            pen.restore();
        }

        void monsterBody() {
            pen.save();
            pen.translate(hipX, hipY);
            pen.rotate(p.lean);
            float t = T;
            furPath(0, -t * 0.5f, ww * 1.05f, t * 0.68f, 16, 0.1f, 0.15f);
            ink.fillOnly(skin);
            if (colour) {
                ovalP(-ww * 0.45f, -t * 0.5f, ww * 0.55f, t * 0.6f);
                ink.colourFill(skinSh);
            }
            ovalP(ww * 0.25f, -t * 0.42f, ww * 0.6f, t * 0.42f);
            ink.colourFill(shade(skin, 0.2f));
            furPath(0, -t * 0.5f, ww * 1.05f, t * 0.68f, 16, 0.1f, 0.15f);
            ink.lineOnly(LW);
            pen.restore();
        }

        void layoutFaceAnimal() {
            fcx = rx * 0.28f;
            eyeY = -ry * 0.02f;
            eyeW = rx * 0.11f;
            eyeH = ry * 0.17f;
            sep = rx * 0.32f;
            mX = fcx + rx * 0.14f;
            mY = ry * 0.5f;
            mW = rx * 0.36f;
            browGap = ry * 0.1f;
            browLen = rx * 0.3f;
            browW = rx * 0.07f;
            switch (sp) {
                case "dog":
                    mX = rx * 0.78f;
                    mY = ry * 0.6f;
                    eyeY = -ry * 0.1f;
                    break;
                case "fox":
                    mX = rx * 0.95f;
                    mY = ry * 0.48f;
                    mW = rx * 0.3f;
                    eyeY = -ry * 0.08f;
                    break;
                case "bear":
                    mX = rx * 0.55f;
                    mY = ry * 0.58f;
                    eyeY = -ry * 0.12f;
                    break;
                case "cat":
                    mX = rx * 0.52f;
                    mY = ry * 0.45f;
                    mW = rx * 0.3f;
                    break;
                case "rabbit":
                    mX = rx * 0.6f;
                    mY = ry * 0.48f;
                    mW = rx * 0.28f;
                    break;
                case "frog":
                    fcx = rx * 0.22f;
                    eyeY = -ry * 0.7f;
                    sep = rx * 0.36f;
                    eyeW = rx * 0.125f;
                    eyeH = ry * 0.25f;
                    mX = rx * 0.3f;
                    mY = ry * 0.32f;
                    mW = rx * 0.75f;
                    browGap = ry * 0.22f;
                    break;
                case "dragon":
                    eyeY = -ry * 0.2f;
                    eyeW = rx * 0.135f;
                    eyeH = ry * 0.21f;
                    fcx = rx * 0.22f;
                    mX = rx * 1.02f;
                    mY = ry * 0.56f;
                    mW = rx * 0.42f;
                    slitEyes = lod >= 1 && !"happy".equals(expr) && !"laugh".equals(expr) && !"sleepy".equals(expr);
                    if (slitEyes) {
                        browW = rx * 0.14f;
                        browLen = rx * 0.4f;
                    }
                    break;
                case "monster":
                    eyeW = rx * 0.13f;
                    eyeH = ry * 0.19f;
                    mX = rx * 0.3f;
                    mY = ry * 0.6f;
                    mW = rx * 0.62f;
                    browW = rx * 0.1f;
                    break;
                default:
                    break;
            }
            boostSmall();
        }

        void animalHead() {
            layoutFaceAnimal();
            int fur = skin;
            float lw = LW;
            switch (sp) {
                case "cat":
                    catEar(-rx * 0.85f, -ry * 0.3f, -rx * 0.72f, -ry * 1.38f, -rx * 0.12f, -ry * 0.82f);
                    catEar(rx * 0.12f, -ry * 0.88f, rx * 0.68f, -ry * 1.42f, rx * 0.86f, -ry * 0.38f);
                    headOval(fur, rx, ry * 0.94f);
                    ovalP(rx * 0.5f, ry * 0.42f, rx * 0.36f, ry * 0.27f);
                    ink.fillOnly(light);
                    if (lod >= 1 && (fur == 0xFFE8933A || fur == 0xFF8E8E98)) {
                        B();
                        M(-rx * 0.05f, -ry * 0.9f);
                        L(rx * 0.0f, -ry * 0.62f);
                        M(-rx * 0.3f, -ry * 0.86f);
                        L(-rx * 0.22f, -ry * 0.62f);
                        M(rx * 0.25f, -ry * 0.88f);
                        L(rx * 0.22f, -ry * 0.66f);
                        ink.lineOnly(DW * 1.2f, shade(fur, -0.35f));
                    }
                    B();
                    M(rx * 0.48f, ry * 0.22f);
                    L(rx * 0.66f, ry * 0.2f);
                    L(rx * 0.58f, ry * 0.32f);
                    Z();
                    ink.shape(PINK, DW * 0.8f);
                    if (lod >= 1) {
                        whiskers(rx * 0.5f, ry * 0.38f);
                    }
                    break;
                case "dog": {
                    int ear = shade(fur, -0.3f);
                    B();
                    M(rx * 0.3f, -ry * 0.88f);
                    C(rx * 0.8f, -ry * 1.05f, rx * 0.98f, -ry * 0.45f, rx * 0.78f, -ry * 0.25f);
                    Q(rx * 0.55f, -ry * 0.55f, rx * 0.3f, -ry * 0.88f);
                    Z();
                    ink.shape(ear, lw);
                    headOval(fur, rx, ry);
                    if (hi(12, 2) == 0) {
                        ovalP(rx * 0.0f, -ry * 0.15f, rx * 0.3f, ry * 0.32f);
                        ink.colourFill(ComicInk.withAlpha(shade(fur, -0.35f), 200));
                    }
                    oval(rx * 0.72f, ry * 0.32f, rx * 0.44f, ry * 0.32f, light, lw);
                    oval(rx * 1.08f, ry * 0.14f, rx * 0.15f, ry * 0.12f, EYE, DW);
                    B();
                    M(-rx * 0.45f, -ry * 0.78f);
                    C(-rx * 1.05f, -ry * 0.85f, -rx * 1.18f, ry * 0.3f, -rx * 0.88f, ry * 0.58f);
                    C(-rx * 0.62f, ry * 0.62f, -rx * 0.42f, ry * 0.0f, -rx * 0.45f, -ry * 0.78f);
                    Z();
                    ink.shape(ear, lw);
                    break;
                }
                case "fox": {
                    foxEar(-rx * 0.85f, -ry * 0.35f, -rx * 0.75f, -ry * 1.55f, -rx * 0.1f, -ry * 0.85f);
                    foxEar(rx * 0.12f, -ry * 0.9f, rx * 0.65f, -ry * 1.58f, rx * 0.88f, -ry * 0.42f);
                    foxHeadPath();
                    ink.fillOnly(fur);
                    B();
                    M(rx * 1.48f, ry * 0.32f);
                    Q(rx * 1.0f, ry * 0.62f, rx * 0.5f, ry * 0.64f);
                    L(rx * 0.35f, ry * 0.95f);
                    L(rx * 0.0f, ry * 0.72f);
                    L(-rx * 0.35f, ry * 0.92f);
                    L(-rx * 0.6f, ry * 0.6f);
                    Q(-rx * 0.15f, ry * 0.38f, rx * 0.55f, ry * 0.22f);
                    Q(rx * 1.1f, ry * 0.16f, rx * 1.48f, ry * 0.32f);
                    Z();
                    ink.fillOnly(light);
                    foxHeadPath();
                    ink.lineOnly(lw);
                    oval(rx * 1.42f, ry * 0.26f, rx * 0.11f, ry * 0.09f, EYE, DW);
                    break;
                }
                case "bear":
                    oval(-rx * 0.62f, -ry * 0.78f, rx * 0.3f, ry * 0.3f, fur, lw);
                    oval(rx * 0.42f, -ry * 0.88f, rx * 0.28f, ry * 0.28f, fur, lw);
                    ovalP(-rx * 0.6f, -ry * 0.76f, rx * 0.14f, ry * 0.14f);
                    ink.fillOnly(light);
                    headOval(fur, rx, ry);
                    oval(rx * 0.5f, ry * 0.36f, rx * 0.42f, ry * 0.32f, light, lw);
                    oval(rx * 0.72f, ry * 0.2f, rx * 0.15f, ry * 0.1f, EYE, DW);
                    break;
                case "rabbit":
                    rabbitEar(-rx * 0.48f, -ry * 0.7f, -rx * 0.72f, -ry * 2.55f, -0.12f);
                    rabbitEar(rx * 0.1f, -ry * 0.82f, rx * 0.2f, -ry * 2.45f, 0.1f);
                    headOval(fur, rx, ry);
                    ovalP(rx * 0.55f, ry * 0.42f, rx * 0.32f, ry * 0.26f);
                    ink.fillOnly(ComicInk.mix(fur, WHITE, 0.6f));
                    oval(rx * 0.68f, ry * 0.24f, rx * 0.08f, ry * 0.06f, PINK, DW * 0.7f);
                    if (lod >= 1) {
                        whiskers(rx * 0.6f, ry * 0.36f);
                    }
                    break;
                case "frog":
                    oval(fcx - sep, eyeY, rx * 0.33f, ry * 0.48f, fur, lw);
                    oval(fcx + sep * 0.95f, eyeY - ry * 0.03f, rx * 0.3f, ry * 0.48f, fur, lw);
                    B();
                    M(-rx, ry * 0.25f);
                    C(-rx, -ry * 0.55f, -rx * 0.45f, -ry * 0.72f, 0, -ry * 0.68f);
                    C(rx * 0.6f, -ry * 0.72f, rx * 1.05f, -ry * 0.4f, rx * 1.0f, ry * 0.22f);
                    C(rx * 0.92f, ry * 0.92f, -rx * 0.92f, ry * 0.95f, -rx, ry * 0.25f);
                    Z();
                    ink.shape(fur, lw);
                    // cover the bump bottoms
                    ovalP(fcx - sep, eyeY + ry * 0.12f, rx * 0.25f, ry * 0.25f);
                    ink.fillOnly(fur);
                    ovalP(fcx + sep * 0.95f, eyeY + ry * 0.1f, rx * 0.22f, ry * 0.25f);
                    ink.fillOnly(fur);
                    ovalP(rx * 0.15f, ry * 0.6f, rx * 0.65f, ry * 0.25f);
                    ink.colourFill(light);
                    oval(fcx - sep, eyeY, eyeW * 1.85f, eyeH * 1.25f, WHITE, DW * 0.7f);
                    oval(fcx + sep * 0.95f, eyeY, eyeW * 1.7f, eyeH * 1.25f, WHITE, DW * 0.7f);
                    if (lod >= 1) {
                        dotFill(rx * 0.72f, ry * 0.05f, rx * 0.035f, EYE);
                        dotFill(rx * 0.85f, ry * 0.04f, rx * 0.03f, EYE);
                    }
                    break;
                case "dragon": {
                    hornPair();
                    // pale throat scales under the jaw, then the head and a long wedge of a snout
                    B();
                    M(rx * 0.05f, ry * 0.7f);
                    Q(rx * 0.6f, ry * 0.62f, rx * 1.12f, ry * 0.56f);
                    Q(rx * 1.05f, ry * 0.86f, rx * 0.55f, ry * 0.92f);
                    Q(rx * 0.2f, ry * 0.95f, rx * 0.05f, ry * 0.7f);
                    Z();
                    ink.shape(light, lw);
                    headOval(fur, rx, ry);
                    B();
                    M(rx * 0.3f, -ry * 0.42f);
                    Q(rx * 0.9f, -ry * 0.34f, rx * 1.34f, -ry * 0.1f);
                    Q(rx * 1.55f, ry * 0.0f, rx * 1.48f, ry * 0.24f);
                    Q(rx * 1.42f, ry * 0.52f, rx * 1.0f, ry * 0.58f);
                    L(rx * 0.3f, ry * 0.66f);
                    Q(rx * 0.05f, ry * 0.2f, rx * 0.3f, -ry * 0.42f);
                    Z();
                    ink.fillOnly(fur);
                    B();
                    M(rx * 0.8f, -ry * 0.36f);
                    Q(rx * 1.05f, -ry * 0.28f, rx * 1.34f, -ry * 0.1f);
                    Q(rx * 1.55f, ry * 0.0f, rx * 1.48f, ry * 0.24f);
                    Q(rx * 1.42f, ry * 0.52f, rx * 1.0f, ry * 0.58f);
                    L(rx * 0.62f, ry * 0.63f);
                    ink.lineOnly(lw);
                    dotFill(rx * 1.36f, ry * 0.02f, rx * 0.05f, EYE);
                    if (lod >= 1) {
                        // a ridge of scales down the bridge of the snout
                        B();
                        M(rx * 0.7f, -ry * 0.36f);
                        L(rx * 0.76f, -ry * 0.46f);
                        L(rx * 0.86f, -ry * 0.33f);
                        L(rx * 0.95f, -ry * 0.42f);
                        L(rx * 1.04f, -ry * 0.27f);
                        ink.lineOnly(DW * 0.7f);
                    }
                    break;
                }
                case "monster": {
                    // no horns: round tufted ears and a shaggy crest (a horned blue furball is
                    // too close to a famous film monster)
                    oval(-rx * 0.88f, -ry * 0.42f, rx * 0.3f, ry * 0.3f, fur, lw);
                    ovalP(-rx * 0.88f, -ry * 0.42f, rx * 0.15f, ry * 0.15f);
                    ink.fillOnly(shade(fur, -0.28f));
                    B();
                    M(-rx * 0.45f, -ry * 0.72f);
                    Q(-rx * 0.5f, -ry * 1.3f, -rx * 0.2f, -ry * 1.42f);
                    Q(-rx * 0.22f, -ry * 1.15f, -rx * 0.02f, -ry * 1.05f);
                    Q(rx * 0.05f, -ry * 1.52f, rx * 0.4f, -ry * 1.5f);
                    Q(rx * 0.26f, -ry * 1.2f, rx * 0.34f, -ry * 1.05f);
                    Q(rx * 0.62f, -ry * 1.25f, rx * 0.78f, -ry * 1.08f);
                    Q(rx * 0.55f, -ry * 0.9f, rx * 0.5f, -ry * 0.6f);
                    Z();
                    ink.shape(fur, lw);
                    furPath(0, 0, rx * 1.02f, ry, 13, 0.12f, 0.4f);
                    ink.shape(fur, lw);
                    break;
                }
                default:
                    headOval(fur, rx, ry);
                    break;
            }
            face();
            if ("monster".equals(sp) && !"laugh".equals(expr) && !"surprised".equals(expr)) {
                // fangs
                B();
                M(mX - mW * 0.3f, mY + mW * 0.02f);
                L(mX - mW * 0.22f, mY + mW * 0.26f);
                L(mX - mW * 0.13f, mY + mW * 0.03f);
                M(mX + mW * 0.18f, mY - mW * 0.0f);
                L(mX + mW * 0.26f, mY + mW * 0.24f);
                L(mX + mW * 0.34f, mY - mW * 0.02f);
                ink.shape(WHITE, DW * 0.7f);
            }
            if ("dragon".equals(sp) && slitEyes && !"sad".equals(expr) && !"worried".equals(expr)) {
                // fangs over the lip, and when it is angry, smoke from the nostril
                B();
                M(rx * 1.22f, ry * 0.5f);
                L(rx * 1.17f, ry * 0.74f);
                L(rx * 1.1f, ry * 0.52f);
                M(rx * 0.86f, ry * 0.56f);
                L(rx * 0.8f, ry * 0.78f);
                L(rx * 0.73f, ry * 0.58f);
                ink.shape(WHITE, DW * 0.7f);
                if ("angry".equals(expr) || "shout".equals(expr)) {
                    float[][] puff = {{1.62f, -0.12f, 0.1f}, {1.8f, -0.32f, 0.13f}, {2.02f, -0.56f, 0.16f}};
                    for (float[] q : puff) {
                        oval(rx * q[0], ry * q[1], rx * q[2], rx * q[2], 0xFFB9B4B8, DW * 0.6f);
                    }
                }
            }
            if ("rabbit".equals(sp) && lod >= 1 && !"surprised".equals(expr)) {
                ink.rect(mX - mW * 0.16f, mY + mW * 0.06f, mX + mW * 0.16f, mY + mW * 0.36f, WHITE, DW * 0.7f);
            }
            if (has("beard")) {
                B();
                M(mX - mW * 0.5f, mY + mW * 0.1f);
                Q(mX, mY + mW * 1.6f, mX + mW * 0.55f, mY + mW * 0.1f);
                Z();
                ink.shape(ComicInk.mix(fur, WHITE, 0.55f), DW);
            }
            if (has("moustache")) {
                moustache();
            }
            faceExtras();
            hats();
        }

        void headOval(int fur, float a, float b) {
            ovalP(0, 0, a, b);
            ink.fillOnly(fur);
            if (colour) {
                B();
                M(0, -b);
                C(-a * 0.55f, -b, -a, -b * 0.55f, -a, 0);
                C(-a, b * 0.55f, -a * 0.55f, b, 0, b);
                C(-a * 0.4f, b * 0.7f, -a * 0.62f, b * 0.35f, -a * 0.64f, 0);
                C(-a * 0.62f, -b * 0.4f, -a * 0.38f, -b * 0.8f, 0, -b);
                Z();
                ink.colourFill(shade(fur, -0.15f));
            }
            ovalP(0, 0, a, b);
            ink.lineOnly(LW);
        }

        void catEar(float x0, float y0, float x1, float y1, float x2, float y2) {
            B();
            M(x0, y0);
            L(x1, y1);
            L(x2, y2);
            Z();
            ink.shape(skin, LW);
            B();
            M(x0 + (x1 - x0) * 0.25f + (x2 - x0) * 0.2f, y0 + (y1 - y0) * 0.25f + (y2 - y0) * 0.2f);
            L(x1 + (x0 + x2 - 2 * x1) * 0.15f, y1 + (y0 + y2 - 2 * y1) * 0.15f);
            L(x2 + (x0 - x2) * 0.25f + (x1 - x2) * 0.2f, y2 + (y0 - y2) * 0.25f + (y1 - y2) * 0.2f);
            Z();
            ink.fillOnly(PINK);
        }

        void foxEar(float x0, float y0, float x1, float y1, float x2, float y2) {
            catEar(x0, y0, x1, y1, x2, y2);
            B();
            M(x1, y1);
            L(x1 + (x0 - x1) * 0.3f, y1 + (y0 - y1) * 0.3f);
            L(x1 + (x2 - x1) * 0.3f, y1 + (y2 - y1) * 0.3f);
            Z();
            ink.shape(0xFF2E2420, LW * 0.6f);
        }

        void foxHeadPath() {
            B();
            M(0, -ry * 0.95f);
            C(rx * 0.75f, -ry * 0.95f, rx * 0.95f, -ry * 0.4f, rx * 0.9f, ry * 0.02f);
            Q(rx * 1.2f, ry * 0.12f, rx * 1.5f, ry * 0.3f);
            Q(rx * 1.0f, ry * 0.62f, rx * 0.5f, ry * 0.64f);
            L(rx * 0.35f, ry * 0.95f);
            L(rx * 0.0f, ry * 0.72f);
            L(-rx * 0.35f, ry * 0.92f);
            L(-rx * 0.6f, ry * 0.6f);
            L(-rx * 1.02f, ry * 0.58f);
            C(-rx * 1.05f, -ry * 0.2f, -rx * 0.7f, -ry * 0.95f, 0, -ry * 0.95f);
            Z();
        }

        void rabbitEar(float x0, float y0, float x1, float y1, float lean) {
            float w = rx * 0.27f;
            B();
            M(x0 - w, y0);
            C(x0 - w * 1.5f, (y0 + y1) / 2, x1 - w * 1.1f, y1 + w, x1, y1);
            C(x1 + w * 1.1f, y1 + w, x0 + w * 1.5f, (y0 + y1) / 2, x0 + w, y0);
            Z();
            ink.shape(skin, LW);
            B();
            M(x0 - w * 0.4f, y0 - w);
            C(x0 - w * 0.8f, (y0 + y1) / 2, x1 - w * 0.5f, y1 + w * 1.4f, x1, y1 + w * 0.7f);
            C(x1 + w * 0.5f, y1 + w * 1.4f, x0 + w * 0.8f, (y0 + y1) / 2, x0 + w * 0.4f, y0 - w);
            Z();
            ink.fillOnly(PINK);
        }

        void whiskers(float x, float y) {
            B();
            M(x + rx * 0.15f, y);
            L(x + rx * 0.55f, y - ry * 0.08f);
            M(x + rx * 0.15f, y + ry * 0.08f);
            L(x + rx * 0.55f, y + ry * 0.12f);
            M(x - rx * 0.2f, y);
            L(x - rx * 0.5f, y - ry * 0.06f);
            ink.lineOnly(DW * 0.5f);
        }

        void hornPair() {
            B();
            M(-rx * 0.55f, -ry * 0.65f);
            Q(-rx * 0.95f, -ry * 1.2f, -rx * 1.3f, -ry * 1.3f);
            Q(-rx * 0.85f, -ry * 0.95f, -rx * 0.2f, -ry * 0.82f);
            Z();
            ink.shape(0xFFF2E6C8, LW * 0.9f);
            B();
            M(rx * 0.05f, -ry * 0.88f);
            Q(-rx * 0.15f, -ry * 1.45f, -rx * 0.5f, -ry * 1.6f);
            Q(-rx * 0.1f, -ry * 1.35f, rx * 0.4f, -ry * 0.82f);
            Z();
            ink.shape(0xFFF2E6C8, LW * 0.9f);
            B();
            M(-rx * 0.85f, -ry * 0.35f);
            L(-rx * 1.25f, -ry * 0.22f);
            L(-rx * 0.95f, -ry * 0.05f);
            L(-rx * 1.2f, ry * 0.15f);
            L(-rx * 0.88f, ry * 0.25f);
            Z();
            ink.shape(light, DW);
        }

        /* ------------------------------------------------------------ birds */

        int wingCol() {
            switch (sp) {
                case "gull": return 0xFFBCC6D0;
                case "duck": return shade(skin, -0.08f);
                case "owl": return shade(skin, -0.12f);
                default: return shade(skin, -0.12f);
            }
        }

        int beakCol() {
            switch (sp) {
                case "gull": return 0xFFF2C230;
                case "duck": return 0xFFF08A24;
                case "owl": return 0xFFE0B040;
                default: return 0xFFF0A030;
            }
        }

        void drawBird() {
            speedLines();
            if (has("cape")) {
                cape();
            }
            // tail feathers
            float[] tb = new float[2];
            tor(-ww * 0.75f, -T * 0.12f, tb);
            B();
            M(tb[0] + H * 0.04f, tb[1] - H * 0.06f);
            L(tb[0] - H * 0.16f, tb[1] - H * 0.02f);
            L(tb[0] - H * 0.13f, tb[1] + H * 0.035f);
            L(tb[0] - H * 0.17f, tb[1] + H * 0.07f);
            L(tb[0] + H * 0.03f, tb[1] + H * 0.06f);
            Z();
            ink.shape("gull".equals(sp) ? 0xFFE4E8EC : wingCol(), LW);
            if ("gull".equals(sp)) {
                B();
                M(tb[0] - H * 0.13f, tb[1] - H * 0.025f);
                L(tb[0] - H * 0.16f, tb[1] - H * 0.02f);
                L(tb[0] - H * 0.13f, tb[1] + H * 0.035f);
                L(tb[0] - H * 0.17f, tb[1] + H * 0.07f);
                L(tb[0] - H * 0.12f, tb[1] + H * 0.066f);
                Z();
                ink.shape(0xFF222228, LW * 0.6f);
            }
            if (p.flying) {
                flightWing(false);
            } else if (!wingAtRest(false)) {
                wing(false);
            }
            if (!p.row || !"owl".equals(sp)) {
                birdLeg(false);
                birdLeg(true);
            }
            // body egg
            pen.save();
            pen.translate(hipX, hipY);
            pen.rotate(p.lean);
            float t = T;
            float w = ww;
            float s = sw;
            B();
            M(0, -t * 1.02f);
            C(s * 1.05f, -t * 1.0f, w * 1.05f, -t * 0.35f, w * 0.92f, -t * 0.02f);
            C(w * 0.72f, t * 0.26f, -w * 0.72f, t * 0.26f, -w * 0.92f, -t * 0.02f);
            C(-w * 1.05f, -t * 0.35f, -s * 1.05f, -t * 1.0f, 0, -t * 1.02f);
            Z();
            ink.fillOnly(skin);
            if (colour) {
                ovalP(-w * 0.45f, -t * 0.4f, w * 0.5f, t * 0.55f);
                ink.colourFill(skinSh);
            }
            int bellyC = "bird".equals(sp) ? 0xFFF08A4A : "owl".equals(sp) ? 0xFFE2C9A0
                    : ComicInk.mix(skin, WHITE, 0.5f);
            ovalP(w * 0.3f, -t * 0.38f, w * 0.55f, t * 0.48f);
            ink.fillOnly(bellyC);
            if ("owl".equals(sp) && lod >= 1) {
                B();
                for (int k = 0; k < 5; k++) {
                    float xx = w * (0.08f + 0.18f * (k % 3)) + (k > 2 ? w * 0.09f : 0);
                    float yy = -t * (0.55f - 0.16f * (k / 3)) - (k > 2 ? -t * 0.0f : 0);
                    M(xx - w * 0.06f, yy);
                    Q(xx, yy + t * 0.05f, xx + w * 0.06f, yy);
                }
                ink.lineOnly(DW * 0.6f);
            }
            B();
            M(0, -t * 1.02f);
            C(s * 1.05f, -t * 1.0f, w * 1.05f, -t * 0.35f, w * 0.92f, -t * 0.02f);
            C(w * 0.72f, t * 0.26f, -w * 0.72f, t * 0.26f, -w * 0.92f, -t * 0.02f);
            C(-w * 1.05f, -t * 0.35f, -s * 1.05f, -t * 1.0f, 0, -t * 1.02f);
            Z();
            ink.lineOnly(LW);
            pen.restore();
            if (has("badge")) {
                badge();
            }
            if (has("backpack")) {
                backpack(false);
            }
            if (has("scarf")) {
                scarf();
            }
            pen.save();
            pen.translate(hx, hy);
            pen.rotate(headAng);
            birdHead();
            pen.restore();
            if (p.row) {
                oar();
            }
            if (p.flying) {
                flightWing(true);
            } else if (wingAtRest(true)) {
                foldedWing();
            } else {
                wing(true);
            }
        }

        /** A bird's wing spread in flight: broad, feathered, raised in a V with its partner. */
        void flightWing(boolean near) {
            float[] sh = near ? shN : shF;
            int c = near ? wingCol() : shade(wingCol(), -0.1f);
            featherWing(sh[0], sh[1], near ? -152 : -104, 0.62f * H, 0.2f * H, false, c);
        }

        /** A wing at rest, folded along the side of the body with its tips over the tail. */
        void foldedWing() {
            float[] root = new float[2];
            tor(-sw * 0.15f, -T * 0.9f, root);
            float len = T * 1.12f + 0.04f * H;
            featherWing(root[0], root[1], 90 + p.lean + 14, len, ww * 0.95f, true, wingCol());
        }

        /** Is this wing hanging at the bird's side (so it is drawn folded rather than as an arm)? */
        boolean wingAtRest(boolean near) {
            if (p.flying || p.row) {
                return false;
            }
            float x = near ? p.nhx : p.fhx;
            float y = near ? p.nhy : p.fhy;
            boolean holds = holdsSomething && (near == holdNear) && !p.carry;
            return !holds && !p.carry && !p.chin && y > 0.6f && Math.abs(x) < 0.45f;
        }

        /** A feathered wing from (x, y) along {@code ang} degrees: smooth leading edge, notched trailing edge. */
        void featherWing(float x, float y, float ang, float len, float w, boolean flipY, int c) {
            pen.save();
            pen.translate(x, y);
            pen.rotate(ang);
            if (flipY) {
                pen.scale(1, -1);
            }
            B();
            M(0, -w * 0.5f);
            C(len * 0.3f, -w * 0.78f, len * 0.72f, -w * 0.62f, len, -w * 0.08f);
            L(len * 0.86f, w * 0.2f);
            L(len * 0.84f, w * 0.06f);
            L(len * 0.7f, w * 0.34f);
            L(len * 0.68f, w * 0.18f);
            L(len * 0.52f, w * 0.44f);
            L(len * 0.5f, w * 0.27f);
            L(len * 0.34f, w * 0.5f);
            Q(len * 0.12f, w * 0.62f, 0, w * 0.45f);
            Z();
            ink.fillOnly(c);
            if (colour) {
                B();
                M(len * 0.05f, w * 0.1f);
                Q(len * 0.4f, w * 0.05f, len * 0.86f, w * 0.12f);
                L(len * 0.7f, w * 0.3f);
                L(len * 0.5f, w * 0.4f);
                L(len * 0.34f, w * 0.46f);
                Q(len * 0.12f, w * 0.56f, len * 0.02f, w * 0.4f);
                Z();
                ink.colourFill(shade(c, -0.14f));
            }
            if ("gull".equals(sp)) {
                // black primaries
                B();
                M(len * 0.7f, -w * 0.56f);
                C(len * 0.82f, -w * 0.5f, len * 0.93f, -w * 0.32f, len, -w * 0.08f);
                L(len * 0.86f, w * 0.2f);
                L(len * 0.84f, w * 0.06f);
                L(len * 0.7f, w * 0.34f);
                L(len * 0.68f, w * 0.18f);
                L(len * 0.64f, w * 0.2f);
                Z();
                ink.fillOnly(0xFF222228);
            }
            B();
            M(0, -w * 0.5f);
            C(len * 0.3f, -w * 0.78f, len * 0.72f, -w * 0.62f, len, -w * 0.08f);
            L(len * 0.86f, w * 0.2f);
            L(len * 0.84f, w * 0.06f);
            L(len * 0.7f, w * 0.34f);
            L(len * 0.68f, w * 0.18f);
            L(len * 0.52f, w * 0.44f);
            L(len * 0.5f, w * 0.27f);
            L(len * 0.34f, w * 0.5f);
            Q(len * 0.12f, w * 0.62f, 0, w * 0.45f);
            ink.lineOnly(LW);
            if (lod >= 1) {
                B();
                M(len * 0.12f, -w * 0.05f);
                Q(len * 0.4f, -w * 0.22f, len * 0.66f, -w * 0.12f);
                ink.lineOnly(DW * 0.6f);
            }
            pen.restore();
        }

        void wing(boolean near) {
            float[] sh = near ? shN : shF;
            float[] el = near ? elN : elF;
            float[] wr = near ? wrN : wrF;
            int c = near ? wingCol() : shade(wingCol(), -0.1f);
            float wk = p.flying ? 1.35f : 1f;
            float w0 = bAw0 * H * wk;
            float w1 = bAw1 * H * wk;
            float w2 = bAw2 * H * wk;
            limb(sh, el, wr, w0, w1, w2, c, shade(c, -0.15f), LW);
            // primaries fanning past the wrist
            float dx = wr[0] - el[0];
            float dy = wr[1] - el[1];
            float l = len(dx, dy);
            dx /= l;
            dy /= l;
            float nx = -dy;
            float ny = dx;
            float fl = (p.flying ? 0.19f : 0.13f) * H;
            int tip = "gull".equals(sp) ? 0xFF222228 : c;
            B();
            M(wr[0] + nx * w2, wr[1] + ny * w2);
            L(wr[0] + dx * fl + nx * w2 * 0.6f, wr[1] + dy * fl + ny * w2 * 0.6f);
            L(wr[0] + dx * fl * 0.55f + nx * w2 * 0.1f, wr[1] + dy * fl * 0.55f + ny * w2 * 0.1f);
            L(wr[0] + dx * fl * 0.85f - nx * w2 * 0.4f, wr[1] + dy * fl * 0.85f - ny * w2 * 0.4f);
            L(wr[0] + dx * fl * 0.35f - nx * w2 * 0.5f, wr[1] + dy * fl * 0.35f - ny * w2 * 0.5f);
            L(wr[0] + dx * fl * 0.55f - nx * w2 * 1.2f, wr[1] + dy * fl * 0.55f - ny * w2 * 1.2f);
            L(wr[0] - nx * w2, wr[1] - ny * w2);
            Z();
            ink.shape(tip, LW * 0.85f);
            if (lod >= 1) {
                B();
                float[] m = lerp(el, wr, 0.5f);
                M(m[0] - nx * w1 * 0.6f, m[1] - ny * w1 * 0.6f);
                L(m[0] + dx * w1 * 0.8f - nx * w1 * 0.1f, m[1] + dy * w1 * 0.8f - ny * w1 * 0.1f);
                ink.lineOnly(DW * 0.6f);
            }
        }

        void birdLeg(boolean near) {
            float[] hp = near ? hpN : hpF;
            float[] kn = near ? knN : knF;
            float[] an = near ? anN : anF;
            int c = "duck".equals(sp) || "gull".equals(sp) ? 0xFFF08A24 : "owl".equals(sp) ? 0xFFB08A50 : 0xFFE0A040;
            float w = bLw0 * H;
            limb(hp, kn, an, w, w * 0.8f, w * 0.7f, c, 0, LW * 0.8f);
            boolean web = "duck".equals(sp) || "gull".equals(sp);
            shoe(an, kn, c, web ? 3 : 4);
        }

        void birdHead() {
            fcx = rx * 0.3f;
            eyeY = -ry * 0.1f;
            eyeW = rx * 0.135f;
            eyeH = ry * 0.22f;
            sep = rx * 0.31f;
            browGap = ry * 0.08f;
            browLen = rx * 0.28f;
            browW = rx * 0.07f;
            noMouth = true;
            boolean owl = "owl".equals(sp);
            if (owl) {
                eyeW = rx * 0.13f;
                eyeH = ry * 0.2f;
                sep = rx * 0.34f;
                fcx = rx * 0.2f;
                eyeY = -ry * 0.05f;
            }
            boostSmall();
            int open;
            switch (expr) {
                case "laugh": open = 26; break;
                case "shout": open = 32; break;
                case "surprised": open = 18; break;
                case "scared": open = 16; break;
                case "happy": open = 12; break;
                default: open = p.talk ? 14 : 0; break;
            }
            beakOpen = open;
            if (owl) {
                B();
                M(-rx * 0.75f, -ry * 0.55f);
                L(-rx * 0.95f, -ry * 1.22f);
                L(-rx * 0.4f, -ry * 0.85f);
                Z();
                ink.shape(skin, LW);
                B();
                M(rx * 0.45f, -ry * 0.88f);
                L(rx * 0.75f, -ry * 1.25f);
                L(rx * 0.88f, -ry * 0.5f);
                Z();
                ink.shape(skin, LW);
            }
            headOval(skin, rx, ry);
            if ("bird".equals(sp) && lod >= 0) {
                ovalP(rx * 0.35f, ry * 0.45f, rx * 0.5f, ry * 0.4f);
                ink.fillOnly(0xFFF08A4A);
            }
            if (owl) {
                int disc = 0xFFE9D4AE;
                oval(fcx - sep, eyeY, rx * 0.36f, ry * 0.4f, disc, DW);
                oval(fcx + sep * 0.95f, eyeY, rx * 0.32f, ry * 0.4f, disc, DW);
                oval(fcx - sep, eyeY, eyeW * 1.7f, eyeH * 1.35f, 0xFFF5C842, DW * 0.7f);
                oval(fcx + sep * 0.95f, eyeY, eyeW * 1.5f, eyeH * 1.35f, 0xFFF5C842, DW * 0.7f);
            }
            face();
            beak();
            if (has("moustache")) {
                mX = rx * 1.0f;
                mY = ry * 0.28f;
                mW = rx * 0.5f;
                moustache();
            }
            faceExtras();
            hats();
        }

        void beak() {
            int c = beakCol();
            float bx;
            float by;
            float bl;
            float bh;
            switch (sp) {
                case "gull":
                    bx = rx * 0.8f;
                    by = ry * 0.16f;
                    bl = rx * 0.95f;
                    bh = ry * 0.42f;
                    break;
                case "duck":
                    bx = rx * 0.78f;
                    by = ry * 0.18f;
                    bl = rx * 0.82f;
                    bh = ry * 0.3f;
                    break;
                case "owl":
                    bx = fcx;
                    by = ry * 0.2f;
                    bl = rx * 0.18f;
                    bh = ry * 0.3f;
                    break;
                default:
                    bx = rx * 0.82f;
                    by = ry * 0.1f;
                    bl = rx * 0.62f;
                    bh = ry * 0.22f;
                    break;
            }
            if ("owl".equals(sp)) {
                B();
                M(bx - bl, by - bh * 0.3f);
                L(bx + bl, by - bh * 0.3f);
                L(bx + bl * 0.1f, by + bh * (beakOpen > 0 ? 1.1f : 0.9f));
                Z();
                ink.shape(c, DW);
                if (beakOpen > 0) {
                    oval(bx, by + bh * 0.95f, bl * 0.7f, bh * 0.35f, MOUTH, DW * 0.6f);
                }
                return;
            }
            float open = rad(beakOpen);
            // lower mandible, rotated open
            pen.save();
            pen.translate(bx, by);
            pen.rotate((float) Math.toDegrees(open));
            B();
            M(0, 0);
            if ("duck".equals(sp)) {
                Q(bl * 0.7f, bh * 0.1f, bl * 0.95f, bh * 0.05f);
                Q(bl * 0.8f, bh * 0.55f, 0, bh * 0.45f);
            } else {
                L(bl * 0.85f, bh * 0.1f);
                L(0, bh * 0.45f);
            }
            Z();
            ink.shape(shade(c, -0.12f), DW * 1.2f);
            if ("gull".equals(sp)) {
                oval(bl * 0.7f, bh * 0.2f, bh * 0.13f, bh * 0.13f, 0xFFE0402A, 0);
            }
            pen.restore();
            if (beakOpen > 0) {
                B();
                M(0 + bx, by);
                L(bx + bl * 0.6f, by);
                L(bx + bl * 0.6f * (float) Math.cos(open), by + bl * 0.6f * (float) Math.sin(open));
                Z();
                ink.shape(MOUTH, 0);
            }
            B();
            M(bx, by - bh * 0.5f);
            if ("duck".equals(sp)) {
                Q(bx + bl * 0.55f, by - bh * 0.6f, bx + bl * 1.0f, by - bh * 0.1f);
                Q(bx + bl * 0.9f, by + bh * 0.15f, bx, by + bh * 0.05f);
            } else if ("gull".equals(sp)) {
                // a strong yellow bill with a hooked tip
                Q(bx + bl * 0.5f, by - bh * 0.42f, bx + bl * 0.88f, by - bh * 0.2f);
                Q(bx + bl * 1.08f, by - bh * 0.08f, bx + bl * 0.98f, by + bh * 0.3f);
                Q(bx + bl * 0.9f, by + bh * 0.12f, bx + bl * 0.7f, by + bh * 0.1f);
                L(bx, by + bh * 0.12f);
            } else {
                L(bx + bl, by + bh * 0.02f);
                L(bx, by + bh * 0.08f);
            }
            Z();
            ink.shape(c, DW * 1.2f);
        }

        /* ------------------------------------------------------------ boxy robot */

        void drawBoxy() {
            speedLines();
            if (has("cape")) {
                cape();
            }
            if (has("backpack")) {
                backpack(false);
            }
            robotArm(false);
            robotLeg(false);
            robotLeg(true);
            pen.save();
            pen.translate(hipX, hipY);
            pen.rotate(p.lean);
            float t = T;
            float s = sw;
            int metal = skin;
            ink.roundRect(-hw * 0.9f, -t * 0.15f, hw * 0.9f, t * 0.16f, hw * 0.25f, shade(metal, -0.15f), LW);
            pen.restore();
            // neck stalk
            float[] top = {headPtX(0, ry * 0.8f), headPtY(0, ry * 0.8f)};
            limb(neckB, lerp(neckB, top, 0.5f), top, rx * 0.16f, rx * 0.16f, rx * 0.16f, 0xFF55606E, 0, LW);
            pen.save();
            pen.translate(hipX, hipY);
            pen.rotate(p.lean);
            ink.roundRect(-s, -t * 1.02f, s, -t * 0.08f, s * 0.28f, metal, LW);
            if (colour) {
                ink.roundRectPath(-s, -t * 1.02f, -s * 0.55f, -t * 0.08f, s * 0.26f);
                ink.colourFill(ComicInk.withAlpha(shade(metal, -0.35f), 120));
            }
            ink.roundRect(-s * 0.15f, -t * 0.82f, s * 0.75f, -t * 0.42f, s * 0.12f, 0xFF2B3442, DW);
            dotFill(s * 0.08f, -t * 0.62f, s * 0.1f, glowC);
            dotFill(s * 0.32f, -t * 0.62f, s * 0.1f, accC);
            dotFill(s * 0.56f, -t * 0.62f, s * 0.08f, 0xFFF2C230);
            if (lod >= 1) {
                B();
                M(-s * 0.85f, -t * 0.3f);
                L(s * 0.85f, -t * 0.3f);
                ink.lineOnly(DW * 0.6f);
                dotFill(-s * 0.75f, -t * 0.92f, s * 0.05f, shade(metal, -0.4f));
                dotFill(s * 0.75f, -t * 0.92f, s * 0.05f, shade(metal, -0.4f));
            }
            pen.restore();
            if (has("apron")) {
                apron();
            }
            if (has("badge")) {
                badge();
            }
            if (has("backpack")) {
                backpack(true);
            }
            if (has("scarf")) {
                scarf();
            }
            pen.save();
            pen.translate(hx, hy);
            pen.rotate(headAng);
            boxHead();
            pen.restore();
            if (p.row) {
                oar();
            }
            robotArm(true);
        }

        void boxHead() {
            antenna(-rx * 0.3f, -ry * 0.95f, -rx * 0.45f, -ry * 1.75f);
            ink.roundRect(-rx, -ry, rx, ry, rx * 0.28f, skin, LW);
            if (colour) {
                ink.roundRectPath(-rx, -ry, -rx * 0.62f, ry, rx * 0.25f);
                ink.colourFill(ComicInk.withAlpha(shade(skin, -0.35f), 120));
            }
            oval(-rx * 0.85f, 0, rx * 0.12f, ry * 0.2f, shade(skin, -0.25f), DW);
            ink.roundRect(-rx * 0.5f, -ry * 0.72f, rx * 0.92f, ry * 0.72f, rx * 0.2f, 0xFF24384F, DW);
            screen = true;
            fcx = rx * 0.22f;
            eyeY = -ry * 0.12f;
            eyeW = rx * 0.11f;
            eyeH = ry * 0.22f;
            sep = rx * 0.3f;
            farK = 0.9f;
            mX = rx * 0.22f;
            mY = ry * 0.36f;
            mW = rx * 0.42f;
            browGap = ry * 0.08f;
            browLen = rx * 0.24f;
            browW = rx * 0.06f;
            boostSmall();
            face();
            screen = false;
            faceExtras();
            hats();
        }

        void robotArm(boolean near) {
            float[] sh = near ? shN : shF;
            float[] el = near ? elN : elF;
            float[] wr = near ? wrN : wrF;
            float w = bAw0 * H;
            int c = 0xFF6B7684;
            limb(sh, el, wr, w, w, w, c, 0, LW);
            oval(sh[0], sh[1], w * 1.6f, w * 1.6f, skin, LW * 0.9f);
            oval(el[0], el[1], w * 1.35f, w * 1.35f, skin, LW * 0.8f);
            claw(wr, el, (near ? p.nHand : p.fHand) == OPEN);
        }

        void claw(float[] wr, float[] el, boolean open) {
            float r = bHand * H;
            float ang = (float) Math.toDegrees(Math.atan2(wr[1] - el[1], wr[0] - el[0]));
            pen.save();
            pen.translate(wr[0], wr[1]);
            pen.rotate(ang);
            float sp2 = open ? 0.75f : 0.45f;
            B();
            M(r * 0.4f, -r * 0.2f);
            Q(r * 1.4f, -r * (0.5f + sp2), r * 1.6f, -r * 0.15f);
            Q(r * 1.2f, -r * 0.35f, r * 0.5f, r * 0.05f);
            Z();
            ink.shape(skin, LW * 0.8f);
            B();
            M(r * 0.4f, r * 0.2f);
            Q(r * 1.4f, r * (0.5f + sp2), r * 1.6f, r * 0.15f);
            Q(r * 1.2f, r * 0.35f, r * 0.5f, -r * 0.05f);
            Z();
            ink.shape(skin, LW * 0.8f);
            oval(r * 0.3f, 0, r * 0.45f, r * 0.45f, shade(skin, -0.2f), LW * 0.8f);
            pen.restore();
        }

        void robotLeg(boolean near) {
            float[] hp = near ? hpN : hpF;
            float[] kn = near ? knN : knF;
            float[] an = near ? anN : anF;
            float w = bLw0 * H;
            limb(hp, kn, an, w, w, w, 0xFF6B7684, 0, LW);
            oval(kn[0], kn[1], w * 1.3f, w * 1.3f, skin, LW * 0.8f);
            shoe(an, kn, shade(skin, -0.1f), 2);
        }

        /* ------------------------------------------------------------ round robot */

        float bodyCx;
        float bodyCy;
        float bodyR;

        void rigRoundBot() {
            bodyR = 0.3f * H;
            float hover = 0.12f * H;
            float lowered = p.seated || "crouch".equals(p.name) ? 0.08f * H : 0;
            bodyCx = 0;
            bodyCy = -(bodyR + hover + p.hop * H) + lowered + ("fall".equals(p.name) ? 0.08f * H : 0);
            hx = bodyCx + bodyR * 0.25f;
            hy = bodyCy - bodyR * 0.25f;
            rx = bodyR * 0.62f;
            ry = bodyR * 0.5f;
            headAng = p.lean * 0.3f;
            specialArms(bodyCx + bodyR * 0.55f, bodyCy + bodyR * 0.15f, bodyCx - bodyR * 0.75f, bodyCy + bodyR * 0.15f,
                    0.14f * H, 0.13f * H);
        }

        void drawRoundBot() {
            float r = bodyR;
            if (!farArmFront()) {
                robotArm(false);
            }
            // thruster glow
            B();
            M(bodyCx - r * 0.28f, bodyCy + r * 0.88f);
            L(bodyCx + r * 0.28f, bodyCy + r * 0.88f);
            L(bodyCx, bodyCy + r * 1.5f);
            Z();
            ink.colourFill(ComicInk.withAlpha(glowC, 120));
            ink.roundRect(bodyCx - r * 0.3f, bodyCy + r * 0.75f, bodyCx + r * 0.3f, bodyCy + r * 1.02f, r * 0.08f,
                    0xFF55606E, LW);
            pen.save();
            pen.translate(bodyCx, bodyCy);
            pen.rotate(p.lean * 0.3f);
            oval(0, 0, r, r, skin, LW);
            if (colour) {
                B();
                M(0, -r);
                C(-r * 0.55f, -r, -r, -r * 0.55f, -r, 0);
                C(-r, r * 0.55f, -r * 0.55f, r, 0, r);
                C(-r * 0.4f, r * 0.7f, -r * 0.62f, r * 0.35f, -r * 0.64f, 0);
                C(-r * 0.62f, -r * 0.4f, -r * 0.38f, -r * 0.8f, 0, -r);
                Z();
                ink.colourFill(shade(skin, -0.18f));
            }
            B();
            M(-r * 0.98f, r * 0.15f);
            Q(0, r * 0.4f, r * 0.98f, r * 0.15f);
            ink.lineOnly(DW);
            ink.roundRect(-r * 0.32f, -r * 0.62f, r * 0.85f, r * 0.08f, r * 0.25f, 0xFF24384F, DW);
            antenna(-r * 0.1f, -r * 0.98f, -r * 0.2f, -r * 1.3f);
            pen.restore();
            pen.save();
            pen.translate(hx, hy);
            pen.rotate(headAng);
            screen = true;
            fcx = 0;
            eyeY = -ry * 0.08f;
            eyeW = rx * 0.13f;
            eyeH = ry * 0.3f;
            sep = rx * 0.36f;
            farK = 0.92f;
            mX = 0;
            mY = ry * 0.45f;
            mW = rx * 0.4f;
            browGap = ry * 0.08f;
            browLen = rx * 0.25f;
            browW = rx * 0.07f;
            boostSmall();
            face();
            screen = false;
            faceExtras();
            float sry = ry;
            ry = r * 0.95f;
            pen.translate(0, -(ry - sry) * 0.35f);
            hats();
            ry = sry;
            pen.restore();
            if (p.row) {
                oar();
            }
            if (farArmFront()) {
                robotArm(false);
            }
            robotArm(true);
        }

        /* ------------------------------------------------------------ drone */

        void rigDrone() {
            bodyR = 0.3f * H;
            float alt = 0.55f * H;
            if (p.seated || "crouch".equals(p.name)) {
                alt = 0.32f * H;
            }
            bodyCx = 0;
            bodyCy = -(alt + p.hop * H);
            hx = bodyCx + bodyR * 0.25f;
            hy = bodyCy + bodyR * 0.02f;
            rx = bodyR * 0.5f;
            ry = bodyR * 0.32f;
            headAng = p.lean * 0.25f;
            specialArms(bodyCx + bodyR * 0.45f, bodyCy + bodyR * 0.45f, bodyCx - bodyR * 0.45f, bodyCy + bodyR * 0.45f,
                    0.12f * H, 0.11f * H);
        }

        void drawDrone() {
            float r = bodyR;
            robotArm(false);
            pen.save();
            pen.translate(bodyCx, bodyCy);
            pen.rotate(p.lean * 0.25f);
            // rotor struts and blurred props
            for (int k = -1; k <= 1; k += 2) {
                float sx = k * r * 1.05f;
                float sy = -r * 0.85f;
                capsule(k * r * 0.5f, -r * 0.35f, sx, sy, r * 0.06f, r * 0.05f, 0xFF55606E, LW * 0.8f);
                ovalP(sx, sy - r * 0.08f, r * 0.62f, r * 0.11f);
                ink.colourFill(ComicInk.withAlpha(0xFFB8C4D0, 140));
                ovalP(sx, sy - r * 0.08f, r * 0.62f, r * 0.11f);
                ink.lineOnly(DW * 0.6f);
                oval(sx, sy, r * 0.09f, r * 0.07f, 0xFF35323C, DW);
            }
            ink.roundRect(-r, -r * 0.55f, r, r * 0.55f, r * 0.5f, skin, LW);
            if (colour) {
                ink.roundRectPath(-r, -r * 0.55f, -r * 0.5f, r * 0.55f, r * 0.45f);
                ink.colourFill(ComicInk.withAlpha(shade(skin, -0.35f), 110));
            }
            ink.roundRect(-r * 0.25f, -r * 0.38f, r * 0.88f, r * 0.4f, r * 0.3f, 0xFF24384F, DW);
            ovalP(0, r * 0.72f, r * 0.3f, r * 0.12f);
            ink.colourFill(ComicInk.withAlpha(glowC, 110));
            pen.restore();
            pen.save();
            pen.translate(hx, hy);
            pen.rotate(headAng);
            screen = true;
            fcx = 0;
            eyeY = -ry * 0.15f;
            eyeW = rx * 0.13f;
            eyeH = ry * 0.42f;
            sep = rx * 0.38f;
            farK = 0.92f;
            mX = 0;
            mY = ry * 0.55f;
            mW = rx * 0.42f;
            browGap = ry * 0.1f;
            browLen = rx * 0.26f;
            browW = rx * 0.07f;
            boostSmall();
            face();
            screen = false;
            faceExtras();
            float sry = ry;
            ry = r * 0.55f;
            hats();
            ry = sry;
            pen.restore();
            if (p.row) {
                oar();
            }
            robotArm(true);
        }

        /* ------------------------------------------------------------ fish */

        float tiltF;

        void rigFish() {
            bodyR = 0.32f * H;
            float alt = 0.42f * H;
            if (p.seated || "crouch".equals(p.name)) {
                alt = 0.24f * H;
            }
            bodyCx = 0;
            bodyCy = -(alt + p.hop * H * 1.5f);
            tiltF = clamp(p.lean * 0.4f, -35, 35);
            if ("jump".equals(p.name) || "cheer".equals(p.name)) {
                tiltF = -25;
            }
            if ("fall".equals(p.name)) {
                tiltF = 40;
            }
            float a = rad(tiltF);
            float ex = bodyR * 0.48f;
            float ey = -bodyR * 0.18f;
            hx = bodyCx + ex * (float) Math.cos(a) - ey * (float) Math.sin(a);
            hy = bodyCy + ex * (float) Math.sin(a) + ey * (float) Math.cos(a);
            rx = bodyR * 0.45f;
            ry = bodyR * 0.45f;
            headAng = tiltF;
            float fx = bodyCx + bodyR * 0.1f;
            float fy = bodyCy + bodyR * 0.22f;
            specialArms(fx + bodyR * 0.12f, fy - bodyR * 0.05f, fx, fy, 0.1f * H, 0.09f * H);
        }

        void fishBodyPath(float r) {
            B();
            M(r * 1.02f, r * 0.05f);
            C(r * 0.95f, -r * 0.55f, r * 0.2f, -r * 0.62f, -r * 0.35f, -r * 0.42f);
            Q(-r * 0.7f, -r * 0.25f, -r * 0.85f, 0);
            Q(-r * 0.7f, r * 0.28f, -r * 0.35f, r * 0.42f);
            C(r * 0.2f, r * 0.6f, r * 0.95f, r * 0.5f, r * 1.02f, r * 0.05f);
            Z();
        }

        void drawFish() {
            float r = bodyR;
            int fin = def.accent != 0 ? accC : shade(skin, 0.25f);
            fishFin(false, fin);
            pen.save();
            pen.translate(bodyCx, bodyCy);
            pen.rotate(tiltF);
            // tail fin
            B();
            M(-r * 0.78f, 0);
            Q(-r * 1.15f, -r * 0.3f, -r * 1.42f, -r * 0.52f);
            Q(-r * 1.25f, -r * 0.05f, -r * 1.32f, r * 0.0f);
            Q(-r * 1.25f, r * 0.08f, -r * 1.42f, r * 0.5f);
            Q(-r * 1.15f, r * 0.28f, -r * 0.78f, 0);
            Z();
            ink.shape(fin, LW);
            // dorsal fin
            B();
            M(-r * 0.3f, -r * 0.42f);
            Q(-r * 0.1f, -r * 0.88f, r * 0.35f, -r * 0.85f);
            Q(r * 0.2f, -r * 0.62f, r * 0.35f, -r * 0.5f);
            Z();
            ink.shape(fin, LW);
            fishBodyPath(r);
            ink.fillOnly(skin);
            if (colour) {
                B();
                M(-r * 0.6f, r * 0.2f);
                Q(0, r * 0.62f, r * 0.9f, r * 0.3f);
                Q(r * 0.4f, r * 0.42f, -r * 0.6f, r * 0.2f);
                Z();
                ink.colourFill(skinSh);
                B();
                M(-r * 0.05f, -r * 0.5f);
                Q(r * 0.12f, 0, -r * 0.05f, r * 0.5f);
                L(-r * 0.22f, r * 0.46f);
                Q(-r * 0.05f, 0, -r * 0.22f, -r * 0.46f);
                Z();
                ink.colourFill(fin);
            }
            fishBodyPath(r);
            ink.lineOnly(LW);
            if (lod >= 1) {
                B();
                M(r * 0.28f, -r * 0.5f);
                Q(r * 0.42f, -r * 0.05f, r * 0.3f, r * 0.45f);
                ink.lineOnly(DW * 0.7f);
            }
            pen.restore();
            pen.save();
            pen.translate(hx, hy);
            pen.rotate(headAng);
            fcx = rx * 0.1f;
            eyeY = -ry * 0.05f;
            eyeW = rx * 0.17f;
            eyeH = ry * 0.27f;
            sep = rx * 0.34f;
            farK = 0.85f;
            mX = rx * 0.95f;
            mY = ry * 0.55f;
            mW = rx * 0.38f;
            browGap = ry * 0.1f;
            browLen = rx * 0.3f;
            browW = rx * 0.07f;
            boostSmall();
            face();
            faceExtras();
            float sry = ry;
            ry = bodyR * 0.62f;
            pen.translate(-rx * 0.2f, 0);
            hats();
            ry = sry;
            pen.restore();
            fishFin(true, fin);
        }

        void fishFin(boolean near, int fin) {
            float[] sh = near ? shN : shF;
            float[] wr = near ? wrN : wrF;
            float dx = wr[0] - sh[0];
            float dy = wr[1] - sh[1];
            float l = len(dx, dy);
            float nx = -dy / l;
            float ny = dx / l;
            float w = 0.06f * H;
            B();
            M(sh[0] + nx * w * 0.5f, sh[1] + ny * w * 0.5f);
            Q(sh[0] + dx * 0.6f + nx * w * 1.3f, sh[1] + dy * 0.6f + ny * w * 1.3f, wr[0] + nx * w * 0.2f, wr[1] + ny * w * 0.2f);
            Q(wr[0] - nx * w * 0.6f + dx * 0.05f, wr[1] - ny * w * 0.6f + dy * 0.05f, sh[0] + dx * 0.55f - nx * w * 0.5f,
                    sh[1] + dy * 0.55f - ny * w * 0.5f);
            Q(sh[0] + dx * 0.2f - nx * w * 0.4f, sh[1] + dy * 0.2f - ny * w * 0.4f, sh[0] - nx * w * 0.5f, sh[1] - ny * w * 0.5f);
            Z();
            ink.shape(near ? fin : shade(fin, -0.15f), LW * 0.85f);
        }

        /* ------------------------------------------------------------ octopus */

        void rigOcto() {
            bodyR = 0.22f * H;
            float base = 0.36f * H;
            if (p.seated || "crouch".equals(p.name)) {
                base = 0.26f * H;
            }
            bodyCx = 0;
            bodyCy = -(base + bodyR + p.hop * H);
            hx = bodyCx + bodyR * 0.22f;
            hy = bodyCy + bodyR * 0.25f;
            rx = bodyR * 0.62f;
            ry = bodyR * 0.55f;
            headAng = p.lean * 0.2f;
            specialArms(bodyCx + bodyR * 0.75f, bodyCy + bodyR * 0.8f, bodyCx - bodyR * 0.75f, bodyCy + bodyR * 0.8f,
                    0.17f * H, 0.16f * H);
        }

        /**
         * A tapering band along a chain of cubic segments (pts = x0,y0, then c1,c2,end per segment),
         * width w0 at the start to w1 at the end. Leaves the path open for a shape call; returns the
         * end point and the unit direction there.
         */
        float[] taperChain(float[] pts, float w0, float w1) {
            int segs = (pts.length / 2 - 1) / 3;
            int per = 7;
            int n = segs * per;
            float[] xs = new float[n + 1];
            float[] ys = new float[n + 1];
            xs[0] = pts[0];
            ys[0] = pts[1];
            for (int sgi = 0; sgi < segs; sgi++) {
                int o = sgi * 6;
                for (int k = 1; k <= per; k++) {
                    float t = k / (float) per;
                    float u = 1 - t;
                    int i = sgi * per + k;
                    xs[i] = u * u * u * pts[o] + 3 * u * u * t * pts[o + 2] + 3 * u * t * t * pts[o + 4] + t * t * t * pts[o + 6];
                    ys[i] = u * u * u * pts[o + 1] + 3 * u * u * t * pts[o + 3] + 3 * u * t * t * pts[o + 5] + t * t * t * pts[o + 7];
                }
            }
            float[] lx = new float[n + 1];
            float[] ly = new float[n + 1];
            float[] qx = new float[n + 1];
            float[] qy = new float[n + 1];
            float ux = 1;
            float uy = 0;
            for (int k = 0; k <= n; k++) {
                int a = Math.max(0, k - 1);
                int b = Math.min(n, k + 1);
                float dx = xs[b] - xs[a];
                float dy = ys[b] - ys[a];
                float l = len(dx, dy);
                ux = dx / l;
                uy = dy / l;
                float w = w0 + (w1 - w0) * k / n;
                lx[k] = xs[k] - uy * w;
                ly[k] = ys[k] + ux * w;
                qx[k] = xs[k] + uy * w;
                qy[k] = ys[k] - ux * w;
            }
            B();
            M(lx[0], ly[0]);
            for (int k = 1; k <= n; k++) {
                L(lx[k], ly[k]);
            }
            Q(xs[n] + ux * w1 * 1.2f, ys[n] + uy * w1 * 1.2f, qx[n], qy[n]);
            for (int k = n - 1; k >= 0; k--) {
                L(qx[k], qy[k]);
            }
            Z();
            return new float[] {xs[n], ys[n], ux, uy};
        }

        void tentacle(float x0, float y0, float c1x, float c1y, float c2x, float c2y, float x1, float y1,
                      float w0, float w1, int col, boolean curl) {
            int n = 9;
            float[] xs = new float[n + 1];
            float[] ys = new float[n + 1];
            for (int k = 0; k <= n; k++) {
                float t = k / (float) n;
                float u = 1 - t;
                xs[k] = u * u * u * x0 + 3 * u * u * t * c1x + 3 * u * t * t * c2x + t * t * t * x1;
                ys[k] = u * u * u * y0 + 3 * u * u * t * c1y + 3 * u * t * t * c2y + t * t * t * y1;
            }
            float[] lx = new float[n + 1];
            float[] ly = new float[n + 1];
            float[] rx2 = new float[n + 1];
            float[] ry2 = new float[n + 1];
            for (int k = 0; k <= n; k++) {
                int a = Math.max(0, k - 1);
                int b = Math.min(n, k + 1);
                float dx = xs[b] - xs[a];
                float dy = ys[b] - ys[a];
                float l = len(dx, dy);
                float w = w0 + (w1 - w0) * k / n;
                lx[k] = xs[k] - dy / l * w;
                ly[k] = ys[k] + dx / l * w;
                rx2[k] = xs[k] + dy / l * w;
                ry2[k] = ys[k] - dx / l * w;
            }
            B();
            M(lx[0], ly[0]);
            for (int k = 1; k <= n; k++) {
                L(lx[k], ly[k]);
            }
            float ex = xs[n];
            float ey = ys[n];
            if (curl) {
                Q(ex + (xs[n] - xs[n - 1]) * 1.6f, ey + (ys[n] - ys[n - 1]) * 1.6f - w1 * 2, rx2[n], ry2[n]);
            } else {
                Q(ex + (xs[n] - xs[n - 1]) * 0.8f, ey + (ys[n] - ys[n - 1]) * 0.8f, rx2[n], ry2[n]);
            }
            for (int k = n - 1; k >= 0; k--) {
                L(rx2[k], ry2[k]);
            }
            Z();
            ink.shape(col, LW * 0.9f);
            if (lod >= 1) {
                for (int k = 2; k < n; k += 2) {
                    float w = (w0 + (w1 - w0) * k / n) * 0.35f;
                    dotFill((xs[k] + rx2[k]) / 2, (ys[k] + ry2[k]) / 2, w, ComicInk.mix(col, WHITE, 0.45f));
                }
            }
        }

        void drawOcto() {
            float r = bodyR;
            int c = skin;
            int cb = shade(c, -0.15f);
            float by = bodyCy + r * 0.75f;
            float g = 0;
            // back tentacles
            tentacle(bodyCx - r * 0.5f, by, bodyCx - r * 0.9f, by + r * 0.6f, bodyCx - r * 1.6f, g - r * 0.3f,
                    bodyCx - r * 1.5f, g - r * 0.08f, r * 0.2f, r * 0.05f, cb, true);
            tentacle(bodyCx + r * 0.45f, by, bodyCx + r * 0.9f, by + r * 0.5f, bodyCx + r * 1.4f, g - r * 0.35f,
                    bodyCx + r * 1.55f, g - r * 0.1f, r * 0.2f, r * 0.05f, cb, true);
            tentacle(bodyCx - r * 0.1f, by, bodyCx - r * 0.2f, by + r * 0.8f, bodyCx - r * 0.75f, g - r * 0.1f,
                    bodyCx - r * 0.9f, g - r * 0.05f, r * 0.2f, r * 0.05f, cb, true);
            if (!farArmFront()) {
                robotlessArm(false, cb);
            }
            pen.save();
            pen.translate(bodyCx, bodyCy);
            pen.rotate(p.lean * 0.2f);
            B();
            M(r * 0.95f, r * 0.55f);
            C(r * 1.15f, -r * 0.3f, r * 0.75f, -r * 1.25f, -r * 0.15f, -r * 1.2f);
            C(-r * 1.05f, -r * 1.15f, -r * 1.2f, -r * 0.1f, -r * 0.95f, r * 0.55f);
            Q(0, r * 1.0f, r * 0.95f, r * 0.55f);
            Z();
            ink.fillOnly(c);
            if (colour) {
                ovalP(-r * 0.45f, -r * 0.3f, r * 0.45f, r * 0.75f);
                ink.colourFill(shade(c, -0.12f));
                if (lod >= 1) {
                    dotFill(r * 0.1f, -r * 0.75f, r * 0.1f, ComicInk.mix(c, WHITE, 0.3f));
                    dotFill(-r * 0.35f, -r * 0.55f, r * 0.07f, ComicInk.mix(c, WHITE, 0.3f));
                }
            }
            B();
            M(r * 0.95f, r * 0.55f);
            C(r * 1.15f, -r * 0.3f, r * 0.75f, -r * 1.25f, -r * 0.15f, -r * 1.2f);
            C(-r * 1.05f, -r * 1.15f, -r * 1.2f, -r * 0.1f, -r * 0.95f, r * 0.55f);
            Q(0, r * 1.0f, r * 0.95f, r * 0.55f);
            Z();
            ink.lineOnly(LW);
            pen.restore();
            // front tentacles
            tentacle(bodyCx - r * 0.55f, by, bodyCx - r * 0.6f, by + r * 0.7f, bodyCx - r * 1.1f, g - r * 0.2f,
                    bodyCx - r * 1.25f, g - r * 0.05f, r * 0.22f, r * 0.06f, c, true);
            tentacle(bodyCx + r * 0.1f, by + r * 0.1f, bodyCx + r * 0.2f, by + r * 0.9f, bodyCx + r * 0.75f, g - r * 0.1f,
                    bodyCx + r * 0.95f, g - r * 0.05f, r * 0.22f, r * 0.06f, c, true);
            pen.save();
            pen.translate(hx, hy);
            pen.rotate(headAng);
            fcx = 0;
            eyeY = -ry * 0.1f;
            eyeW = rx * 0.15f;
            eyeH = ry * 0.27f;
            sep = rx * 0.38f;
            farK = 0.88f;
            mX = rx * 0.05f;
            mY = ry * 0.55f;
            mW = rx * 0.42f;
            browGap = ry * 0.1f;
            browLen = rx * 0.3f;
            browW = rx * 0.07f;
            boostSmall();
            face();
            faceExtras();
            pen.translate(-r * 0.1f, -r * 0.3f);
            float sry = ry;
            float srx = rx;
            ry = r * 1.0f;
            rx = r * 0.9f;
            hats();
            ry = sry;
            rx = srx;
            pen.restore();
            if (p.row) {
                oar();
            }
            if (farArmFront()) {
                robotlessArm(false, shade(c, -0.15f));
            }
            robotlessArm(true, c);
        }

        /** A soft arm with no hand: a tentacle for the octopus, a pseudopod for the blob, a nub for the ghost. */
        void robotlessArm(boolean near, int col) {
            float[] sh = near ? shN : shF;
            float[] el = near ? elN : elF;
            float[] wr = near ? wrN : wrF;
            float r = bodyR;
            if (plan == OCTO) {
                tentacle(sh[0], sh[1], el[0], el[1] + r * 0.1f, el[0] + (wr[0] - el[0]) * 0.6f, wr[1] + r * 0.05f,
                        wr[0], wr[1], r * 0.18f, r * 0.06f, col, true);
            } else if (plan == BLOB) {
                limb(sh, el, wr, r * 0.2f, r * 0.15f, r * 0.11f, col, 0, LW);
                ovalP(sh[0], sh[1], r * 0.19f, r * 0.19f);
                ink.fillOnly(col);
            } else {
                float[] mid = lerp(sh, wr, 0.5f);
                limb(sh, mid, wr, r * 0.16f, r * 0.12f, r * 0.09f, col, 0, LW);
                ovalP(sh[0], sh[1], r * 0.15f, r * 0.15f);
                ink.fillOnly(col);
            }
        }

        /* ------------------------------------------------------------ blob */

        float blobTop;
        float blobW;
        float blobSkew;

        void rigBlob() {
            bodyR = 0.3f * H;
            float hgt = 0.62f * H;
            float wid = 0.32f * H;
            if (p.seated || "crouch".equals(p.name) || p.row) {
                hgt *= 0.78f;
                wid *= 1.12f;
            }
            if ("jump".equals(p.name) || "cheer".equals(p.name) || p.flying) {
                hgt *= 1.1f;
                wid *= 0.92f;
            }
            float lift = p.hop * H * (p.flying ? 0.6f : 1f);
            bodyCx = 0;
            bodyCy = -lift;
            blobTop = hgt;
            blobW = wid;
            blobSkew = clamp(p.lean, -40, 40) / 40f * wid * 0.45f;
            hx = blobSkew * 0.7f + wid * 0.2f;
            hy = bodyCy - hgt * 0.62f;
            rx = wid * 0.62f;
            ry = hgt * 0.26f;
            headAng = p.lean * 0.2f;
            specialArms(blobSkew * 0.3f + wid * 0.72f, bodyCy - hgt * 0.36f, blobSkew * 0.3f - wid * 0.8f,
                    bodyCy - hgt * 0.36f, 0.13f * H, 0.12f * H);
        }

        void blobPath() {
            float w = blobW;
            float t = blobTop;
            float y = bodyCy;
            float sk = blobSkew;
            B();
            M(-w, y);
            C(-w * 1.08f, y - t * 0.5f, -w * 0.65f + sk, y - t, sk, y - t);
            C(w * 0.65f + sk, y - t, w * 1.08f, y - t * 0.5f, w, y);
            Q(w * 0.75f, y + t * 0.05f, w * 0.55f, y - t * 0.01f);
            Q(w * 0.38f, y + t * 0.09f, w * 0.2f, y + t * 0.0f);
            Q(-w * 0.1f, y + t * 0.04f, -w * 0.35f, y - t * 0.0f);
            Q(-w * 0.6f, y + t * 0.07f, -w, y);
            Z();
        }

        void drawBlob() {
            int c = skin;
            if (!farArmFront()) {
                robotlessArm(false, shade(c, -0.12f));
            }
            blobPath();
            ink.fillOnly(c);
            if (colour) {
                ovalP(-blobW * 0.45f + blobSkew * 0.4f, bodyCy - blobTop * 0.4f, blobW * 0.5f, blobTop * 0.45f);
                ink.colourFill(shade(c, -0.12f));
                ovalP(blobSkew * 0.6f - blobW * 0.2f, bodyCy - blobTop * 0.82f, blobW * 0.22f, blobTop * 0.08f);
                ink.colourFill(ComicInk.withAlpha(WHITE, 160));
            }
            blobPath();
            ink.lineOnly(LW);
            pen.save();
            pen.translate(hx, hy);
            pen.rotate(headAng);
            fcx = 0;
            eyeY = -ry * 0.1f;
            eyeW = rx * 0.15f;
            eyeH = ry * 0.34f;
            sep = rx * 0.38f;
            farK = 0.88f;
            mX = rx * 0.05f;
            mY = ry * 0.62f;
            mW = rx * 0.45f;
            browGap = ry * 0.12f;
            browLen = rx * 0.3f;
            browW = rx * 0.07f;
            boostSmall();
            face();
            faceExtras();
            float sry = ry;
            ry = blobTop * 0.38f;
            pen.translate(blobSkew * 0.2f - rx * 0.2f, 0);
            hats();
            ry = sry;
            pen.restore();
            if (p.row) {
                oar();
            }
            if (farArmFront()) {
                robotlessArm(false, shade(c, -0.12f));
            }
            robotlessArm(true, c);
        }

        /* ------------------------------------------------------------ ghost */

        void rigGhost() {
            bodyR = 0.26f * H;
            float hover = 0.14f * H;
            if (p.seated || "crouch".equals(p.name)) {
                hover = 0.05f * H;
            }
            bodyCx = 0;
            bodyCy = -(hover + p.hop * H);
            blobTop = 0.78f * H;
            blobW = 0.26f * H;
            blobSkew = clamp(p.lean, -40, 60) / 60f * blobW * 0.5f;
            hx = blobSkew * 0.6f + blobW * 0.22f;
            hy = bodyCy - blobTop * 0.7f;
            rx = blobW * 0.62f;
            ry = blobTop * 0.16f;
            headAng = p.lean * 0.15f;
            specialArms(blobSkew * 0.4f + blobW * 0.7f, bodyCy - blobTop * 0.5f, blobSkew * 0.4f - blobW * 0.78f,
                    bodyCy - blobTop * 0.5f, 0.1f * H, 0.09f * H);
        }

        /**
         * The ghost: a rounded hood that thins into fog - a ragged, tattered hem and a long wisp
         * streaming out behind.
         */
        void ghostPath() {
            float w = blobW;
            float t = blobTop;
            float y = bodyCy;
            float sk = blobSkew;
            float trail = w * 0.45f + Math.abs(sk) * 0.8f;
            B();
            M(sk, y - t);
            C(w * 0.8f + sk, y - t, w * 1.1f + sk * 0.3f, y - t * 0.62f, w * 0.98f, y - t * 0.26f);
            Q(w * 0.94f, y - t * 0.06f, w * 0.7f, y + t * 0.04f);
            Q(w * 0.6f, y - t * 0.04f, w * 0.46f, y - t * 0.1f);
            Q(w * 0.4f, y + t * 0.0f, w * 0.26f, y + t * 0.08f);
            Q(w * 0.18f, y - t * 0.03f, w * 0.04f, y - t * 0.08f);
            Q(-w * 0.04f, y + t * 0.0f, -w * 0.2f, y + t * 0.05f);
            Q(-w * 0.26f, y - t * 0.05f, -w * 0.4f, y - t * 0.09f);
            Q(-w * 0.8f, y - t * 0.02f, -w * 1.3f - trail, y + t * 0.03f);
            Q(-w * 1.0f - trail * 0.6f, y - t * 0.1f, -w * 1.45f - trail, y - t * 0.17f);
            Q(-w * 1.0f - trail * 0.4f, y - t * 0.22f, -w * 0.97f, y - t * 0.38f);
            // the back and crown billow like a fog bank
            Q(-w * 1.22f, y - t * 0.52f, -w * 1.0f, y - t * 0.66f);
            Q(-w * 1.08f, y - t * 0.86f, -w * 0.62f + sk * 0.6f, y - t * 0.9f);
            Q(-w * 0.45f + sk, y - t * 1.04f, sk - w * 0.1f, y - t * 0.99f);
            Q(sk - w * 0.02f, y - t * 1.01f, sk, y - t);
            Z();
        }

        /** Streamers of fog trailing off the ghost's tail, half see-through. */
        void ghostWisps(int c) {
            float w = blobW;
            float t = blobTop;
            float y = bodyCy;
            float trail = w * 0.45f + Math.abs(blobSkew) * 0.8f;
            int fog = ComicInk.withAlpha(c, 200);
            float[] a = {
                    -w * 0.95f, y - t * 0.3f,
                    -w * 1.3f - trail * 0.5f, y - t * 0.36f,
                    -w * 1.6f - trail, y - t * 0.22f,
                    -w * 2.05f - trail, y - t * 0.4f};
            taperChain(a, w * 0.13f, w * 0.015f);
            ink.fillOnly(fog);
            ink.lineOnly(DW * 0.7f);
            float[] b = {
                    -w * 1.1f - trail * 0.6f, y - t * 0.1f,
                    -w * 1.5f - trail * 0.8f, y - t * 0.06f,
                    -w * 1.85f - trail, y + t * 0.04f,
                    -w * 2.3f - trail, y - t * 0.08f};
            taperChain(b, w * 0.09f, w * 0.012f);
            ink.fillOnly(fog);
            ink.lineOnly(DW * 0.7f);
        }

        /** Is the ghost's face a haunting one (hollow eyes, a dark mouth) rather than a friendly one? */
        boolean ghostMenace() {
            return "angry".equals(expr) || "shout".equals(expr) || "smug".equals(expr) || "determined".equals(expr);
        }

        /** Hollow, slanted eye sockets with a pale glint, and a ragged dark mouth. */
        void ghostMenaceFace() {
            float ew = rx * 0.3f;
            float eh = ry * 0.62f;
            float ey = -ry * 0.12f;
            boolean smug = "smug".equals(expr);
            for (int k = 0; k < 2; k++) {
                float cx = k == 0 ? -rx * 0.36f : rx * 0.36f;
                float s = k == 0 ? 1 : -1;
                float k2 = k == 0 ? 1f : 0.9f;
                // inner corner low, outer corner high: a scowl cut into the fog
                float slant = smug ? eh * 0.12f : eh * 0.42f;
                B();
                M(cx - s * ew * k2, ey - eh * 0.5f + (smug ? eh * 0.25f : 0));
                L(cx + s * ew * k2, ey - eh * 0.5f + slant + (smug ? eh * 0.25f : 0));
                Q(cx + s * ew * 1.05f * k2, ey + eh * 0.45f, cx, ey + eh * 0.52f);
                Q(cx - s * ew * 1.1f * k2, ey + eh * 0.4f, cx - s * ew * k2, ey - eh * 0.5f + (smug ? eh * 0.25f : 0));
                Z();
                ink.shape(0xFF1A1C2A, DW);
                dotFill(cx + s * ew * 0.15f, ey + eh * 0.12f, Math.max(ew * 0.16f, 0.8f), 0xFFDDF6FF);
            }
            float my = ry * 0.68f;
            float mw = rx * ("shout".equals(expr) ? 0.42f : 0.5f);
            B();
            if ("shout".equals(expr)) {
                // a howling, ragged hole
                M(-mw, my);
                Q(-mw * 0.6f, my - ry * 0.32f, 0, my - ry * 0.3f);
                Q(mw * 0.6f, my - ry * 0.32f, mw, my);
                L(mw * 0.7f, my + ry * 0.2f);
                L(mw * 0.4f, my + ry * 0.1f);
                L(mw * 0.15f, my + ry * 0.34f);
                L(-mw * 0.15f, my + ry * 0.12f);
                L(-mw * 0.45f, my + ry * 0.3f);
                L(-mw * 0.7f, my + ry * 0.12f);
                Z();
            } else if (smug) {
                M(-mw * 0.8f, my - ry * 0.02f);
                Q(0, my + ry * 0.12f, mw, my - ry * 0.2f);
                Q(mw * 0.2f, my + ry * 0.26f, -mw * 0.8f, my - ry * 0.02f);
                Z();
            } else {
                // a downturned, jagged scowl
                M(-mw, my + ry * 0.2f);
                Q(0, my - ry * 0.28f, mw, my + ry * 0.2f);
                L(mw * 0.62f, my + ry * 0.12f);
                L(mw * 0.38f, my + ry * 0.2f);
                L(mw * 0.12f, my + ry * 0.06f);
                L(-mw * 0.12f, my + ry * 0.18f);
                L(-mw * 0.38f, my + ry * 0.06f);
                L(-mw * 0.62f, my + ry * 0.18f);
                Z();
            }
            ink.shape(0xFF1A1C2A, DW);
        }

        void drawGhost() {
            int c = skin;
            if (!farArmFront()) {
                robotlessArm(false, shade(c, -0.08f));
            }
            ghostWisps(c);
            ghostPath();
            ink.fillOnly(c);
            if (colour) {
                // fog is lit like snow: a cool shadow low on the trailing side, a bright lit front
                float w = blobW;
                float t = blobTop;
                float y = bodyCy;
                float sk = blobSkew;
                B();
                M(-w * 0.97f, y - t * 0.38f);
                C(-w * 1.14f, y - t * 0.76f, -w * 0.7f + sk, y - t, sk * 0.6f - w * 0.25f, y - t * 0.98f);
                C(-w * 0.62f, y - t * 0.8f, -w * 0.5f, y - t * 0.4f, -w * 0.2f, y - t * 0.05f);
                L(-w * 0.4f, y - t * 0.09f);
                Q(-w * 0.8f, y - t * 0.02f, -w * 1.3f - (w * 0.45f + Math.abs(sk) * 0.8f), y + t * 0.03f);
                Z();
                ink.colourFill(ComicInk.mix(c, 0xFFB4C2D8, 0.32f));
                B();
                M(w * 0.15f + sk, y - t * 0.93f);
                C(w * 0.7f + sk, y - t * 0.9f, w * 0.92f, y - t * 0.6f, w * 0.85f, y - t * 0.3f);
                C(w * 0.7f, y - t * 0.55f, w * 0.5f + sk * 0.5f, y - t * 0.82f, w * 0.15f + sk, y - t * 0.93f);
                Z();
                ink.colourFill(ComicInk.withAlpha(WHITE, 200));
            }
            ghostPath();
            ink.lineOnly(LW);
            pen.save();
            pen.translate(hx, hy);
            pen.rotate(headAng);
            fcx = 0;
            eyeY = -ry * 0.1f;
            eyeW = rx * 0.15f;
            eyeH = ry * 0.4f;
            sep = rx * 0.4f;
            farK = 0.88f;
            mX = rx * 0.05f;
            mY = ry * 0.72f;
            mW = rx * 0.42f;
            browGap = ry * 0.15f;
            browLen = rx * 0.3f;
            browW = rx * 0.07f;
            boostSmall();
            if (ghostMenace()) {
                ghostMenaceFace();
            } else {
                face();
            }
            faceExtras();
            float sry = ry;
            ry = blobTop * 0.3f;
            pen.translate(-rx * 0.25f, 0);
            hats();
            ry = sry;
            pen.restore();
            if (p.row) {
                oar();
            }
            if (farArmFront()) {
                robotlessArm(false, shade(c, -0.08f));
            }
            robotlessArm(true, c);
        }

        /* ------------------------------------------------------------ held props */

        void held() {
            if (!holdsSomething) {
                return;
            }
            float[] wr;
            float[] el;
            if (p.carry) {
                wr = lerp(wrF, wrN, 0.5f);
                el = lerp(elF, elN, 0.5f);
            } else {
                wr = holdNear ? wrN : wrF;
                el = holdNear ? elN : elF;
            }
            float dx = wr[0] - el[0];
            float dy = wr[1] - el[1];
            float l = len(dx, dy);
            float r = (plan == BIRD ? 0.04f : bHand) * H;
            if (plan == FISH || plan == OCTO || plan == BLOB || plan == GHOST) {
                r = 0.03f * H;
            }
            float hxl = wr[0] + dx / l * r * 0.9f;
            float hyl = wr[1] + dy / l * r * 0.9f;
            float k;
            switch (holding) {
                case "oar": k = 0.8f; break;
                case "flag": k = 0.75f; break;
                case "umbrella": k = 0.85f; break;
                case "balloon": k = 0.9f; break;
                case "sword": k = 0.75f; break;
                case "shield": k = 0.7f; break;
                case "telescope": k = 0.6f; break;
                case "lantern": k = 0.6f; break;
                case "trophy": k = 0.6f; break;
                default: k = 0.55f; break;
            }
            float fh = H * k;
            if (plan != HUMAN) {
                fh = ink.figureH() * ("child".equals(def.size) ? 0.75f : 1f) * k * 0.85f;
            }
            float ground = hyl + r * 0.5f;
            if ("shield".equals(holding)) {
                ground = hyl + fh * 0.15f;
            }
            float px = X0 + dir * hxl;
            float py = G + ground;
            pen.save();
            ComicProps.draw(ink, holding, px, py, fh, dir < 0, 0, "");
            pen.restore();
            // grip over the handle of long things
            switch (holding) {
                case "sword":
                case "flag":
                case "umbrella":
                case "balloon":
                case "lantern":
                case "oar":
                case "telescope":
                case "trophy":
                case "key":
                    if (plan == HUMAN || plan == FURRY) {
                        pen.save();
                        pen.translate(X0, G);
                        pen.scale(dir, 1);
                        if (p.carry) {
                            hand(wrF, elF, FIST, skin);
                            hand(wrN, elN, FIST, skin);
                        } else {
                            hand(wr, el, FIST, skin);
                        }
                        pen.restore();
                    }
                    break;
                default:
                    break;
            }
        }

        /* ------------------------------------------------------------ cast effects (panel coords) */

        float HX() {
            return X0 + dir * hx;
        }

        float HY() {
            return G + hy;
        }

        void groundShadow() {
            float gy = ink.groundY();
            float alt = Math.max(0, gy - (G - 0));
            float wdt = H * 0.3f;
            if (plan == HUMAN && "big".equals(def.size)) {
                wdt *= 1.2f;
            }
            float hop = 0;
            if (plan == DRONE || plan == GHOST || plan == ROUNDBOT) {
                hop = 0.2f;
            }
            hop += p.hop * 2f + alt / Math.max(1, H);
            float k = 1f / (1f + hop * 1.5f);
            float cx = X0 + dir * (p.seated ? H * 0.12f : 0);
            if (p.flying) {
                k *= 0.7f;
            }
            ovalP(cx, gy + H * 0.005f, wdt * k * (p.seated ? 1.4f : 1f), H * 0.035f * k);
            ink.colourFill(ComicInk.withAlpha(0xFF000000, 38));
        }

        void glowFx() {
            float cx = X0 + dir * (hipX + hx) * 0.5f;
            float cy = G + (hy + Math.min(hipY, -0.3f * H)) * 0.5f;
            float r = H * 0.55f;
            if (!"wide".equals(shot)) {
                // closer in, the glow hugs what is in frame: the head and shoulders
                cx = X0 + dir * hx;
                cy = Math.min(G + hy + ry * 0.6f, ink.h * 0.6f);
                r = Math.min(Math.max(rx, ry) * 2.3f, ink.h * 0.46f);
            }
            int c = def.accent != 0 ? accC : 0xFFFFE27A;
            ovalP(cx, cy, r * 1.1f, r * 1.15f);
            ink.colourFill(ComicInk.withAlpha(c, 40));
            ovalP(cx, cy, r * 0.85f, r * 0.9f);
            ink.colourFill(ComicInk.withAlpha(c, 50));
            ovalP(cx, cy, r * 0.62f, r * 0.68f);
            ink.colourFill(ComicInk.withAlpha(c, 60));
            float[] angs = {8, 40, 63, 101, 128, 157, 196, 224, 262, 291, 318, 345};
            B();
            for (int k2 = 0; k2 < angs.length; k2++) {
                double a = Math.toRadians(angs[k2]);
                float r0 = r * (0.95f + 0.12f * ((k2 * 7) % 3));
                float r1 = r0 + r * (0.18f + 0.08f * ((k2 * 5) % 3));
                M(cx + (float) Math.cos(a) * r0, cy + (float) Math.sin(a) * r0 * 1.05f);
                L(cx + (float) Math.cos(a) * r1, cy + (float) Math.sin(a) * r1 * 1.05f);
            }
            ink.lineOnly(DW * 1.5f, shade(c, -0.3f));
        }

        /** Room above a symbol whose top is at {@code top}: how far to push it down, 0 if it fits. */
        float fxDrop(float top) {
            float lim = ink.h * 0.035f;
            return top < lim ? lim - top : 0;
        }

        void castFx() {
            float X = HX();
            float Y = HY();
            float R = Math.max(rx, ry);
            // offsets clear the head (R), symbol sizes stay comic-sized in a close-up (S)
            float S = Math.min(R, ink.h * 0.13f);
            float back = -dir;
            for (String f : ref.fx) {
                switch (f) {
                    case "sweat": {
                        float[][] d = {{0.95f, -0.55f, 0.24f}, {1.2f, -0.1f, 0.17f}, {0.75f, -0.95f, 0.14f}};
                        for (float[] q : d) {
                            dropPath(X + back * (R * 0.75f + S * (q[0] - 0.75f)), Y + R * q[1] * 0.8f, S * q[2]);
                            ink.shape(0xFF9FDCF7, DW * 0.9f);
                        }
                        break;
                    }
                    case "exclaim": {
                        float s = S * 0.62f;
                        float x = X + dir * R * 0.35f;
                        float y = Y - R - s * 1.2f;
                        float drop = fxDrop(y - s * 0.95f);
                        if (drop > 0) {
                            y += drop;
                            x = X + dir * (R * 1.1f + s * 0.6f);
                        }
                        x = clamp(x, s, ink.w - s);
                        B();
                        M(x - s * 0.22f, y - s * 0.95f);
                        L(x + s * 0.22f, y - s * 0.95f);
                        L(x + s * 0.09f, y + s * 0.3f);
                        L(x - s * 0.09f, y + s * 0.3f);
                        Z();
                        ink.shape(0xFFE8483B, DW * 1.1f);
                        oval(x, y + s * 0.62f, s * 0.15f, s * 0.15f, 0xFFE8483B, DW * 1.1f);
                        B();
                        M(x - s * 0.55f, y - s * 0.7f);
                        L(x - s * 0.85f, y - s * 0.95f);
                        M(x + s * 0.55f, y - s * 0.7f);
                        L(x + s * 0.85f, y - s * 0.95f);
                        M(x - s * 0.6f, y - s * 0.2f);
                        L(x - s * 0.95f, y - s * 0.2f);
                        ink.lineOnly(DW);
                        break;
                    }
                    case "question": {
                        float s = S * 0.6f;
                        float x = X + dir * R * 0.4f;
                        float y = Y - R - s * 1.3f;
                        float drop = fxDrop(y - s * 1.1f);
                        if (drop > 0) {
                            y += drop;
                            x = X + dir * (R * 1.1f + s * 0.6f);
                        }
                        x = clamp(x, s, ink.w - s);
                        B();
                        M(x - s * 0.42f, y - s * 0.45f);
                        C(x - s * 0.45f, y - s * 1.05f, x + s * 0.5f, y - s * 1.1f, x + s * 0.45f, y - s * 0.5f);
                        C(x + s * 0.42f, y - s * 0.15f, x + s * 0.0f, y - s * 0.12f, x + s * 0.0f, y + s * 0.25f);
                        ink.lineOnly(px(s * 0.36f) + DW * 2);
                        ink.colourLine(px(s * 0.36f), 0xFF3A9BE8);
                        oval(x, y + s * 0.62f, s * 0.17f, s * 0.17f, 0xFF3A9BE8, DW);
                        break;
                    }
                    case "dizzy": {
                        float y = Y - R * 1.05f + fxDrop(Y - R * 1.05f - R * 0.32f);
                        ovalP(X, y, R * 1.05f, R * 0.32f);
                        ink.lineOnly(DW * 0.8f);
                        float[][] st = {{-0.85f, 0.12f}, {0.2f, -0.3f}, {0.9f, 0.1f}};
                        for (float[] q : st) {
                            starPath(X + R * q[0], y + R * q[1], R * 0.2f, q[0] * 30);
                            ink.shape(GOLD, DW * 0.8f);
                        }
                        break;
                    }
                    case "hearts": {
                        float[][] h = {{0.65f, -1.35f, 0.26f}, {1.15f, -1.75f, 0.18f}, {0.2f, -1.95f, 0.15f}};
                        float bx = X + dir * R * 0.65f;
                        float by = Y - R * 1.05f - S * 0.3f;
                        float drop = fxDrop(by + S * (-1.95f + 1.35f) - S * 0.2f);
                        if (drop > 0) {
                            by += drop;
                            bx = X + dir * (R * 1.1f + S * 0.3f);
                        }
                        for (float[] q : h) {
                            float x = clamp(bx + dir * S * (q[0] - 0.65f), S * 0.4f, ink.w - S * 0.4f);
                            heartPath(x, by + S * (q[1] + 1.35f), S * q[2]);
                            ink.shape(0xFFE8405A, DW * 0.9f);
                        }
                        break;
                    }
                    case "zzz": {
                        float[][] z = {{0.75f, -1.05f, 0.24f}, {1.2f, -1.55f, 0.32f}, {1.75f, -2.15f, 0.42f}};
                        float bx = X + dir * R * 0.75f;
                        float by = Y - R * 0.95f - S * 0.1f;
                        float drop = fxDrop(by + S * (-2.15f + 1.05f) - S * 0.25f);
                        if (drop > 0) {
                            by += drop;
                            bx = X + dir * (R * 1.1f + S * 0.2f);
                        }
                        for (float[] q : z) {
                            float x = clamp(bx + dir * S * (q[0] - 0.75f), S * 0.3f, ink.w - S * 0.3f);
                            float y = by + S * (q[1] + 1.05f);
                            float s = S * q[2];
                            B();
                            M(x - s * 0.5f, y - s * 0.5f);
                            L(x + s * 0.5f, y - s * 0.5f);
                            L(x - s * 0.5f, y + s * 0.5f);
                            L(x + s * 0.5f, y + s * 0.5f);
                            ink.lineOnly(px(s * 0.28f) + DW * 1.6f);
                            ink.colourLine(px(s * 0.28f), 0xFF7FA8F0);
                        }
                        break;
                    }
                    case "anger": {
                        float s = S * 0.34f;
                        float x = X + dir * R * 0.75f;
                        float y = Y - R * 0.95f + fxDrop(Y - R * 0.95f - s);
                        B();
                        for (int q = 0; q < 4; q++) {
                            float sx = (q & 1) == 0 ? -1 : 1;
                            float sy = q < 2 ? -1 : 1;
                            M(x + sx * s * 0.25f, y + sy * s * 0.95f);
                            Q(x + sx * s * 0.3f, y + sy * s * 0.3f, x + sx * s * 0.95f, y + sy * s * 0.25f);
                        }
                        ink.lineOnly(px(s * 0.3f) + DW * 1.6f);
                        ink.colourLine(px(s * 0.3f), 0xFFE8303A);
                        break;
                    }
                    default:
                        break;
                }
            }
        }
    }
}

#!/usr/bin/env python3
"""The cast of ZOMBIE RUN, sculpted: python3 people.py [names]   (none: everybody, and writes the asset files)

You (a runner in teal with a headlamp), the survivor, four walkers (a clerk, a grandmother in curlers, a cook,
a man in a dressing gown), the dasher with race number 41 and the brute in a hard hat. All invented here.
Work files go to $SCENE_WORK/people (a sheet of each texture as PNG); the page's files to assets/zombie.
"""
import base64, io, json, os, sys
from multiprocessing import Pool
import numpy as np
from PIL import Image
from sculpt import *

HERE = os.path.dirname(os.path.abspath(__file__))
OUT = os.path.normpath(os.path.join(HERE, '../../../app/src/main/assets/zombie'))
WORK = os.path.join(os.environ.get('SCENE_WORK', '/tmp/wake-scene'), 'people')
R2 = math.sqrt(0.5)


# ---------------------------------------------------------------- the skeleton everybody shares

def frame(h=1.80, hip=0.915, hx=0.092, sh=1.445, sx=0.178, ua=0.275, fa=0.255, knee=0.485, ank=0.085, head=1.0):
    """Joint places for a figure stood with the arms half down. Left is +x, forward is +z."""
    J = {'h': h, 'hip': hip, 'sh': sh, 'head': head, 'sx': sx, 'ua': ua, 'fa': fa}
    for s, n in ((1, 'L'), (-1, 'R')):
        d = v3(s * R2, -R2, 0)
        J['sh' + n] = v3(s * sx, sh - 0.032, -0.01)
        J['el' + n] = J['sh' + n] + d * ua
        J['wr' + n] = J['el' + n] + d * fa
        J['d' + n] = d
        J['hip' + n] = v3(s * hx, hip, 0)
        J['kn' + n] = v3(s * hx * 1.08, knee, 0.012)
        J['an' + n] = v3(s * hx * 1.12, ank, -0.012)
    J['neck'] = v3(0, sh + 0.055, -0.012)
    J['waist'] = v3(0, hip + 0.17, -0.005)
    J['face'] = v3(0, sh + 0.055 + 0.165 * head, 0.012)       # between the eyes, inside the skull
    return J


def slopes(J, r=0.052):
    """From the neck down to the shoulder."""
    a = J['neck'] + v3(0, -0.012, -0.004)
    return [cap(a + v3(s * 0.030, 0, 0), J['sh' + n] + v3(-s * 0.022, 0.004, -0.004), r * 0.86, r, 1) for n, s in (('L', 1), ('R', -1))]


def pivots(J, extra=None):
    e = extra if extra is not None else J['neck']
    o = [v3(0, J['hip'] + 0.03, 0), J['waist'], J['neck'], J['shL'], J['elL'], J['shR'], J['elR'],
         J['hipL'], J['knL'], J['anL'], J['hipR'], J['knR'], J['anR'], e]
    return np.array(o)


def limb_frames(J, bones):
    """For the unwrapping: along the limb, across it, and to the front."""
    y, x, z = v3(0, 1, 0), v3(1, 0, 0), v3(0, 0, 1)
    M = np.zeros((14, 3, 3), F)
    M[:] = np.stack([y, x, z])
    for n, i in (('L', (3, 4)), ('R', (5, 6))):
        a = -J['d' + n]
        s = np.cross(a, z)
        for k in i:
            M[k] = np.stack([a, s, z])
    return M[bones]


# ---------------------------------------------------------------- cloth, skin and hair

def folds(amp=0.006, f=(13, 8, 13), seed=1, skew=5.0):
    """Creases: sharp little valleys running mostly along the cloth, with a slant to them."""
    def fn(p):
        q = p.copy()
        q[:, 0] += 0.10 * np.sin(p[:, 1] * skew + seed) + 0.22 * p[:, 1] * np.sign(p[:, 0])
        n = noise(q, f, seed)
        m = noise(q, np.array(f) * 2.3, seed + 5)
        r = 1 - np.abs(2 * n - 1)
        return amp * (1.25 * r ** 5 + 1.1 * (n - 0.5) + 0.35 * (m - 0.5) - 0.25)
    return fn


def cuffs(at, amp=0.006, freq=62.0, reach=0.10):
    """Cloth bunched up round a joint: rings of creases that die away from it."""
    at = [np.asarray(a, F) for a in at]

    def fn(p):
        r = 0
        for a in at:
            d = np.linalg.norm(p - a, axis=1)
            w = np.clip(1 - d / reach, 0, 1)
            r = r + amp * w * np.sin(d * freq * 2 * math.pi / 6.28 * 2 + 3 * noise(p, 16, 3) * 2)
        return r
    return fn


def both(*fs):
    return lambda p: sum(f(p) for f in fs)


def weave(c, rgb, amt=0.10, seed=2):
    """Plain cloth: worn a little, darker where it is damp or dirty."""
    o = c.fill(rgb)
    k = 1 + amt * 2 * (fbm(c.p, 9, seed) - 0.5) + amt * 0.7 * (noise(c.p, 95, seed + 1) - 0.5)
    return o * k[:, None]


def grime(c, o, seed=4, amt=0.5, col=0x2E2A22, low=0.0):
    k = step(0.50, 0.72, fbm(c.p, 7, seed)) * amt
    if low:
        k = np.maximum(k, step(low, low * 0.25, c.y) * (0.35 + 0.6 * fbm(c.p, 16, seed + 3)))
    return mix(o, hexc(col), k * 0.8)


def skin(base, J, eyes=None, ring=None, blotch=None, blush=0xB05A48, seed=7, bl=0.45):
    def fn(c):
        o = c.fill(hexc(base))
        o = o * (1 + 0.16 * (fbm(c.p, 24, seed) - 0.5))[:, None]
        if blotch is not None:
            o = mix(o, hexc(blotch), step(0.48, 0.70, fbm(c.p, 15, seed + 2)) * bl)
        f = J['face']
        s = J['head']
        # nose, cheeks, ears, knuckles, knees
        for q, r, w in ((f + v3(0, -0.030, 0.095) * s, 0.030, 0.55), (f + v3(0.047, -0.035, 0.07) * s, 0.034, 0.42),
                        (f + v3(-0.047, -0.035, 0.07) * s, 0.034, 0.42), (f + v3(0.09, -0.01, -0.01) * s, 0.03, 0.4),
                        (f + v3(-0.09, -0.01, -0.01) * s, 0.03, 0.4), (J['knL'] + v3(0, 0, 0.05), 0.06, 0.4), (J['knR'] + v3(0, 0, 0.05), 0.06, 0.4)):
            o = mix(o, hexc(blush), np.exp(-(np.linalg.norm(c.p - q, axis=1) / r) ** 2) * w)
        if ring is not None and eyes is not None:
            for e, r in eyes:
                d = np.linalg.norm((c.p - e) * v3(1, 1.05, 0.5), axis=1) / r
                o = mix(o, hexc(ring), np.exp(-(d / 1.9) ** 2) * 0.92)
        return o
    return fn


def eyeball(eyes, white, iris, look, glow=False, pupil=0.42, size=0.62):
    """Eyes: a white, an iris and a pupil each looking where it is told. glow: they shine in the dark."""
    def fn(c):
        o = c.fill(hexc(white))
        for (e, r), l in zip(eyes, look):
            v = (c.p - e) / r
            near = np.linalg.norm(v, axis=1) < 1.5
            v = v / (np.linalg.norm(v, axis=1, keepdims=True) + 1e-6)
            l = np.asarray(l, F) / np.linalg.norm(l)
            a = np.arccos(np.clip(v @ l, -1, 1))
            o = np.where((near & (a < size))[:, None], hexc(iris), o)
            o = np.where((near & (a < size * pupil))[:, None], hexc(0x0B0A0C), o)
            hl = v @ (v3(0.35, 0.55, 0.75) / 1.0) / np.linalg.norm(v3(0.35, 0.55, 0.75))
            if not glow:
                o = np.where((near & (hl > 0.965))[:, None], hexc(0xFFFFFF), o)
            if glow:
                c.a = np.where(near & (a >= size * pupil), 0.0, c.a).astype(F)
        return o
    return fn


def hairpaint(col, f=(60, 9, 60), seed=3, hi=1.5):
    def fn(c):
        n = noise(c.p, f, seed)
        m = fbm(c.p, 18, seed + 1)
        return c.fill(hexc(col)) * (0.62 + hi * 0.62 * n ** 2 + 0.3 * (m - 0.5))[:, None]
    return fn


def flat(rgb, amt=0.08, seed=5):
    return lambda c: weave(c, hexc(rgb), amt, seed)


# ---------------------------------------------------------------- shared parts

def hand(J, n, bone, pose='claw', s=1.0, skin_=None, cell=0.0055, tris=150, glove=None):
    """A hand at the end of the arm: a fist to run with, or fingers spread to grab with."""
    d, w = J['d' + n], J['wr' + n]
    sg = 1 if n == 'L' else -1
    z = v3(0, 0, 1)
    k = np.cross(d, z) * sg                # up and away from the body: the back of the hand
    P = [cap(w - d * 0.02, w + d * 0.02, 0.025 * s, 0.026 * s, bone)]
    c = w + d * 0.062 * s
    if pose == 'fist':
        P += [ell(c, v3(0.034, 0.045, 0.040) * s, bone, np.stack([k, d, z], 1))]
        for i in range(4):
            f = c + d * 0.030 * s - k * 0.006 * s + z * (0.030 - 0.020 * i) * s
            P += [cap(f, f - k * 0.024 * s - d * 0.012 * s, 0.0135 * s, 0.012 * s, bone)]
        P += [cap(c + z * 0.034 * s - d * 0.02 * s, c + z * 0.040 * s + d * 0.026 * s - k * 0.012 * s, 0.014 * s, 0.0115 * s, bone)]
    else:
        P += [ell(c, v3(0.020, 0.050, 0.043) * s, bone, np.stack([k, d, z], 1))]
        for i in range(4):
            sp = (1.5 - i) / 1.5
            a = c + d * 0.036 * s + z * 0.031 * sp * s
            L = (0.050, 0.058, 0.056, 0.046)[i] * s
            m = a + d * L * 0.95 + z * 0.020 * sp * s + k * 0.006 * s
            e = m + d * L * 0.66 + z * 0.008 * sp * s - k * L * 0.62
            P += [cap(a, m, 0.0118 * s, 0.0102 * s, bone), cap(m, e, 0.0102 * s, 0.0074 * s, bone)]
        a = c - d * 0.020 * s + z * 0.034 * s
        m = a + z * 0.038 * s + d * 0.026 * s
        P += [cap(a, m, 0.0135 * s, 0.0115 * s, bone), cap(m, m + d * 0.036 * s + z * 0.004 * s - k * 0.01, 0.0115 * s, 0.008 * s, bone)]
    return Solid('hand' + n, [Layer('skin', P, glove or skin_, k=0.012 * s)], cell * s, tris, uv=1.0)


def shoes(J, paint, L=0.255, r=0.045, sole=True, only='LR', big=1.0, k=0.03):
    P, S = [], []
    for n, f in (('L', 9), ('R', 12)):
        if n not in only:
            continue
        a = J['an' + n]
        x = a[0]
        toe = (1 if n == 'L' else -1) * 0.018
        P += [cap(v3(x, 0.050, a[2] - 0.040), v3(x + toe, 0.044, a[2] + L - 0.095), r * 0.94, r * 0.98, f),
              cap(v3(x, 0.105, a[2] - 0.012), v3(x, 0.060, a[2] + 0.050), r * 0.92, r * 0.90, f)]
        S += [box(v3(x + toe * 0.4, 0.016, a[2] + 0.055), v3(r * 1.06, 0.018, L * 0.5), 0.016, f, rot(0, (4 if n == 'L' else -4), 0))]
    return P, S


def head_base(J, skull=(0.081, 0.104, 0.097), jaw=(0.056, 0.050, 0.060), chin=-0.088, nose=0.020, noseL=0.03, ears=True, neck=0.050, jawz=0.026):
    """Skull, jaw, cheeks, brow, nose, ears and the neck under them."""
    f, s = J['face'], J['head']

    def q(x, y, z):
        return f + v3(x, y, z) * s
    P = [ell(q(0, 0.030, -0.018), np.array(skull) * s, 2), ell(q(0, chin + 0.026, jawz), np.array(jaw) * s, 2),
         ell(q(0.036, -0.030, 0.048), v3(0.028, 0.028, 0.030) * s, 2), ell(q(-0.036, -0.030, 0.048), v3(0.028, 0.028, 0.030) * s, 2),
         cap(q(0.038, 0.022, 0.070), q(-0.038, 0.022, 0.070), 0.016 * s, 0.016 * s, 2),
         cap(q(0, 0.004, 0.080), q(0, -0.030, 0.082 + noseL), 0.0105 * s, nose * s * 0.86, 2),
         ell(q(0.012, -0.034, 0.078 + noseL * 0.6), v3(0.010, 0.009, 0.012) * s, 2), ell(q(-0.012, -0.034, 0.078 + noseL * 0.6), v3(0.010, 0.009, 0.012) * s, 2)]
    if ears:
        for t in (1, -1):
            P.append(ell(q(t * 0.083, -0.008, -0.010), v3(0.011, 0.030, 0.020) * s, 2, rot(0, t * 24, 0)))
    P.append(cap(J['neck'] - v3(0, 0.05, 0.0), q(0, -0.055, -0.024), neck, neck * 0.92, 2))
    return P


def sockets(eyes, d=0.72, k=1.25):
    return [ell(e + v3(0, 0, 0.012), v3(r * k, r * k * 0.92, r * k * d), 2) for e, r in eyes]


def mouth(J, w=0.030, h=0.016, y=-0.072, z=0.078, tilt=0):
    f, s = J['face'], J['head']
    return ell(f + v3(0, y, z) * s, v3(w, h, 0.034) * s, 2, rot(0, 0, tilt))


def teeth(J, y=-0.060, z=0.066, n=5, w=0.0085, gap=(), up=True, h=0.007):
    f, s = J['face'], J['head']
    o = []
    for i in range(n):
        if i in gap:
            continue
        x = (i - (n - 1) / 2) * w * 1.18
        o.append(box(f + v3(x, y, z - x * x * 9) * s, v3(w * 0.5, h, 0.004) * s, 0.0016, 2))
    return o


def lips(base, J, col=0x3A1D22, w=0.030, h=0.016, y=-0.072, z=0.078, dark=0x14090C):
    """Wraps a skin paint: the inside of the mouth dark, a rim round it."""
    f, s = J['face'], J['head']

    def fn(c):
        o = base(c)
        d = np.sqrt(((c.x - f[0]) / (w * s)) ** 2 + ((c.y - f[1] - y * s) / (h * s)) ** 2)
        front = c.z > f[2] + (z - 0.045) * s
        o = np.where((front & (d < 1.28))[:, None], mix(o, hexc(col), step(1.34, 1.08, d)), o)
        o = np.where((front & (d < 0.98))[:, None], hexc(dark), o)
        return o
    return fn


def keepface(J, k=5.0):
    f = J['face'] + v3(0, -0.02, 0.09)
    return lambda V: 1 + k * np.exp(-(np.linalg.norm(V - f, axis=1) / 0.075) ** 2)


def skirt_weights(J, y1, y0, amt=0.85):
    """Hangs from the hips and is pushed by the thighs."""
    def fn(p):
        t = step(y1, y0, p[:, 1]) * amt * step(0.0, 0.07, np.abs(p[:, 0]))
        b1 = np.where(p[:, 0] > 0, 7, 10)
        b0 = np.zeros(len(p), int)
        sw = t > 0.5
        return np.where(sw, b1, b0), np.where(sw, b0, b1), np.where(sw, t, 1 - t)
    return fn


# ---------------------------------------------------------------- the cast

def runner():
    J = frame(h=1.80, hip=0.935, hx=0.088, sh=1.455, sx=0.172, ua=0.270, fa=0.250, knee=0.495, ank=0.09, head=1.08)
    f = J['face']
    top = [ell((0, 1.325, 0.0), (0.158, 0.165, 0.112), 1), ell((0, 1.150, 0.004), (0.128, 0.150, 0.096), 1), ell((0, 1.03, 0.0), (0.136, 0.10, 0.104), 0),
           *slopes(J, 0.050), ell((0.075, 1.36, 0.052), (0.075, 0.060, 0.055), 1), ell((-0.075, 1.36, 0.052), (0.075, 0.060, 0.055), 1),
           cap((0, 1.45, -0.012), (0, 1.52, -0.010), 0.058, 0.054, 1)]
    for n, a, b in (('L', 3, 4), ('R', 5, 6)):
        top += [cap(J['sh' + n], J['el' + n], 0.056, 0.043, a), ell(J['sh' + n], (0.064, 0.064, 0.060), a),
                cap(J['el' + n], J['wr' + n], 0.043, 0.030, b), ell(J['el' + n] + J['d' + n] * 0.07, (0.044, 0.044, 0.043), b)]

    def toppaint(c):
        teal, deep, white, org = hexc(0x18B8A6), hexc(0x0C6E70), hexc(0xF2F6F4), hexc(0xFF7A2C)
        o = weave(c, teal, 0.10)
        arm = c.bone >= 3
        o = np.where((~arm & (np.abs(c.x) > 0.105) & (c.y < 1.36))[:, None], weave(c, deep), o)
        # a chevron across the chest and round the back
        v = c.y - 1.300 + np.abs(c.x) * 0.55
        ch = ~arm & (v > 0) & (v < 0.042)
        o = np.where(ch[:, None], white, o)
        o = np.where((~arm & (v > -0.022) & (v < -0.009))[:, None], org, o)
        # the zip, the collar, and pack straps
        o = np.where((~arm & (c.z > 0.02) & (np.abs(c.x) < 0.005) & (c.y > 1.33))[:, None], hexc(0x083B40), o)
        o = np.where((~arm & (c.y > 1.492))[:, None], deep, o)
        st = ~arm & (np.abs(np.abs(c.x) - 0.098 + (c.y - 1.36) * 0.12) < 0.016) & (c.y > 1.17)
        o = np.where(st[:, None], hexc(0x1B2530), o)
        # reflective bands on the forearms, dark cuffs
        for n in 'LR':
            t = (c.p - J['el' + n]) @ J['d' + n]
            on = (c.bone == (4 if n == 'L' else 6))
            o = np.where((on & (t > 0.10) & (t < 0.128))[:, None], hexc(0xF4F7F2), o)
            o = np.where((on & (t > 0.222))[:, None], deep * 0.8, o)
            u = (c.p - J['sh' + n]) @ J['d' + n]
            o = np.where(((c.bone == (3 if n == 'L' else 5)) & (c.n[:, 0] * (1 if n == 'L' else -1) + c.n[:, 1] > 1.02) & (u > 0.02))[:, None], white * 0.96, o)
        return o
    tights = [ell((0, 0.955, -0.004), (0.142, 0.105, 0.112), 0)]
    shorts = [ell((0, 0.965, -0.004), (0.150, 0.100, 0.120), 0)]
    for n, a, b, s in (('L', 7, 8, 1), ('R', 10, 11, -1)):
        h, k, an = J['hip' + n], J['kn' + n], J['an' + n]
        tights += [cap(h, k, 0.082, 0.052, a), ell(h + v3(0, -0.13, 0.018), (0.073, 0.15, 0.076), a), cap(k, an, 0.050, 0.034, b), ell(k + v3(0, -0.115, -0.028), (0.048, 0.105, 0.050), b),
                   ell(k + v3(0, 0.005, 0.022), (0.042, 0.050, 0.036), b)]
        shorts += [cap(h + v3(s * 0.004, 0, 0), h + (k - h) * 0.50 + v3(s * 0.006, 0, 0), 0.093, 0.089, a)]

    def tightpaint(c):
        o = weave(c, hexc(0x1D2836), 0.10)
        side = np.abs(c.n[:, 0]) * np.sign(c.n[:, 0] * c.x) > 0.80
        o = np.where((side & (c.y < 0.72))[:, None], hexc(0x18B8A6), o)
        o = np.where((np.abs(c.y - 0.250) < 0.012)[:, None], hexc(0xF2F6F4), o)
        return o

    def shortpaint(c):
        o = weave(c, hexc(0x111820), 0.10)
        o = np.where((c.y < 0.728)[:, None], hexc(0xFF7A2C), o)
        o = np.where((c.y > 1.028)[:, None], hexc(0x26323F), o)
        return o
    up, sole = shoes(J, None, L=0.27, r=0.046)

    def shoepaint(c):
        o = weave(c, hexc(0xFF7426), 0.06)
        z = c.z + 0.012
        o = np.where(((np.abs(z - 0.075 + (c.y - 0.06) * 0.8) < 0.012) & (c.y > 0.035))[:, None], hexc(0xFFF4E4), o)
        o = np.where(((np.abs(z - 0.110 + (c.y - 0.06) * 0.8) < 0.010) & (c.y > 0.035))[:, None], hexc(0xFFF4E4), o)
        o = np.where((c.y > 0.112)[:, None], hexc(0x12181F), o)
        o = np.where((z < -0.062)[:, None], hexc(0x18B8A6), o)
        return o
    pack = [box((0, 1.315, -0.152), (0.098, 0.150, 0.052), 0.040, 1), box((0, 1.245, -0.200), (0.070, 0.062, 0.020), 0.016, 1)]

    def packpaint(c):
        o = weave(c, hexc(0x24313F), 0.12)
        v = c.y - 1.355 + np.abs(c.x) * 0.7
        o = np.where(((v > 0) & (v < 0.030) & (c.z < -0.17))[:, None], hexc(0xEAF6F0), o)
        o = np.where(((np.abs(c.y - 1.300) < 0.004) & (c.z < -0.18))[:, None], hexc(0xFF7A2C), o)
        o = np.where(((np.abs(np.abs(c.x) - 0.060) < 0.0035) & (c.y > 1.31))[:, None], hexc(0x121A22), o)
        return o
    flare = [cap((0.094, 1.16, -0.165), (0.106, 1.36, -0.165), 0.0165, 0.0165, 1)]
    body = Solid('body', [Layer('tights', tights, tightpaint, k=0.040), Layer('shorts', shorts, shortpaint, k=0.03, folds=folds(0.007, (16, 9, 16), 11)),
                          Layer('top', top, toppaint, k=0.050, folds=both(folds(0.0045, (15, 9, 15), 21), cuffs([J['elL'], J['elR'], (0, 1.06, 0.05)], 0.0022, 60, 0.09))),
                          Layer('shoe', up, shoepaint, k=0.03), Layer('sole', sole, flat(0xF4F1EA, 0.04), k=0.01),
                          Layer('pack', pack, packpaint, k=0.02), Layer('flare', flare, flat(0xE8402A, 0.05), k=0)], 0.0125, 1650,
                 keep=lambda V: 1 + 2.0 * (V[:, 1] < 0.12))
    eyes = [(f + v3(0.0315, 0.002, 0.0665), 0.0150), (f + v3(-0.0315, 0.002, 0.0665), 0.0150)]
    face = skin(0xD9A07C, J, eyes, 0xB97A5C, None, 0xC96A50)

    def facep(c):
        o = lips(face, J, 0xA65348, 0.021, 0.0052, -0.071, 0.080, 0x7A3030)(c)
        # stubble, and set eyebrows
        st = step(-0.050, -0.085, c.y - f[1]) * step(0.02, 0.05, c.z - f[2])
        o = mix(o, hexc(0x8A6552), st * 0.35)
        for s in (1, -1):
            u = (c.x - f[0]) * s
            b = (np.abs(c.y - f[1] - 0.0225 - (u - 0.032) * 0.30) < 0.0052) & (u > 0.012) & (u < 0.052) & (c.z > f[2] + 0.04)
            o = np.where(b[:, None], hexc(0x3A2418), o)
        return o
    hp = [ell(f + v3(0, 0.050, -0.028) * 1.08, v3(0.0885, 0.088, 0.099) * 1.06, 2)]
    # tufts, pushed back and up by the band
    for x, z, dx, dy, dz, r in ((0.000, 0.070, 0.010, 0.058, -0.012, 0.030), (0.036, 0.062, 0.028, 0.050, -0.010, 0.027), (-0.036, 0.062, -0.018, 0.054, -0.012, 0.028), (0.062, 0.030, 0.034, 0.034, -0.020, 0.025),
                                (-0.062, 0.030, -0.030, 0.038, -0.022, 0.025), (0.020, 0.030, 0.016, 0.060, -0.030, 0.032), (-0.020, 0.028, -0.006, 0.062, -0.032, 0.032), (0.045, -0.015, 0.030, 0.046, -0.036, 0.030),
                                (-0.045, -0.015, -0.028, 0.048, -0.036, 0.030), (0.000, -0.030, 0.006, 0.052, -0.044, 0.032), (0.030, -0.070, 0.020, 0.022, -0.046, 0.029), (-0.030, -0.070, -0.018, 0.024, -0.046, 0.029)):
        y = 0.050 + 0.082 * math.sqrt(max(0, 1 - (x / 0.095) ** 2 - ((z + 0.028) / 0.115) ** 2))
        b0 = f + v3(x, y, z - 0.004) * 1.08
        hp.append(cap(b0, b0 + v3(dx, dy, dz) * 0.92, r, r * 0.26, 2))
    hcut = [ell(f + v3(0, -0.014, 0.112) * 1.08, (0.084, 0.088, 0.080), 2)]
    band = [ring(f + v3(0, 0.058, -0.014) * 1.08, 0.0985, (0.0085, 0.0165), 2, rot(-7, 0, 0), 1.10)]
    lamp = [box(f + v3(0, 0.074, 0.106), (0.033, 0.024, 0.017), 0.008, 2, rot(-6, 0, 0))]
    glass = [ell(f + v3(0, 0.074, 0.120), (0.0250, 0.0190, 0.014), 2)]

    def glasspaint(c):
        c.a = np.zeros(len(c.p), F)
        return c.fill(hexc(0xFFF6D8))
    head = Solid('head', [Layer('skin', head_base(J, nose=0.0165, noseL=0.016), facep, k=0.026, cuts=sockets(eyes, 0.55, 1.2)), Layer('eye', [ell(e, (r, r, r), 2) for e, r in eyes],
                          eyeball(eyes, 0xF4F1EA, 0x4A2F1C, [(0.02, 0, 1), (-0.02, 0, 1)], size=0.70)),
                          Layer('hair', hp, hairpaint(0x4A2C18, (60, 22, 34)), k=0.014, folds=lambda p: 0.006 * (noise(p, (70, 24, 40), 3) - 0.5), cuts=hcut, kc=0.012),
                          Layer('band', band, flat(0x18222C, 0.05), k=0), Layer('lamp', lamp, flat(0x39424E, 0.05), k=0), Layer('glass', glass, glasspaint, k=0)], 0.0058, 760, uv=1.75, keep=keepface(J))
    sk = skin(0xD9A07C, J, None, None, None)
    return dict(J=J, solids=[body, head, hand(J, 'L', 4, 'fist', 1.05, sk, tris=150), hand(J, 'R', 6, 'fist', 1.05, sk, tris=150)], size=512)


def survivor():
    """A walker who was out for the evening: jacket in one of six colours, wool hat, a satchel."""
    J = frame(h=1.74, hip=0.90, sh=1.415, sx=0.170, ua=0.262, fa=0.245, knee=0.475, head=1.12)
    f = J['face']
    jk = [ell((0, 1.270, 0.0), (0.172, 0.170, 0.128), 1), ell((0, 1.10, 0.0), (0.158, 0.150, 0.124), 1), ell((0, 0.965, 0), (0.165, 0.10, 0.130), 0),
          *slopes(J, 0.060)]
    for n, a, b in (('L', 3, 4), ('R', 5, 6)):
        jk += [cap(J['sh' + n], J['el' + n], 0.071, 0.058, a), cap(J['el' + n], J['wr' + n], 0.058, 0.044, b)]

    def jp(c):
        o = weave(c, hexc(0xE4E4E4), 0.10)
        c.a = np.full(len(c.p), 0.5, F)
        arm = c.bone >= 3
        q = 0.5 + 0.5 * np.sin(c.y * 2 * math.pi / 0.062)               # quilted
        o = o * (1 - 0.20 * (q > 0.94) * ~arm)[:, None]
        z = ~arm & (np.abs(c.x) < 0.006) & (c.z > 0)
        dark = z | (~arm & (c.y < 0.905)) | (~arm & (c.y > 1.455))
        for n, b in (('L', 4), ('R', 6)):
            t = (c.p - J['el' + n]) @ J['d' + n]
            dark |= (c.bone == b) & (t > 0.215)
        o = np.where(dark[:, None], hexc(0x23272F), o)
        # the satchel's strap
        s = ~arm & (np.abs(c.x * 0.80 + c.y - 1.225) < 0.022)
        o = np.where(s[:, None], hexc(0x6A4426), o)
        c.a = np.where(dark | s, 1.0, c.a).astype(F)
        return o
    tr = [ell((0, 0.93, 0), (0.145, 0.10, 0.115), 0)]
    for n, a, b in (('L', 7, 8), ('R', 10, 11)):
        tr += [cap(J['hip' + n], J['kn' + n], 0.084, 0.064, a), cap(J['kn' + n], J['an' + n] + v3(0, 0.03, 0), 0.064, 0.056, b)]

    def tp(c):
        o = weave(c, hexc(0x3C4C6B), 0.16)
        o = mix(o, hexc(0x6C7FA3), step(0.5, 0.9, c.n[:, 2]) * step(0.18, 0.0, np.abs(c.y - 0.66)) * 0.35)
        return grime(c, o, 6, 0.2, 0x2A2620, 0.35)
    up, sole = shoes(J, None, L=0.27, r=0.050)
    bag = [box((-0.185, 0.93, 0.0), (0.050, 0.105, 0.125), 0.024, 0, rot(0, 0, -6))]

    def bp(c):
        o = weave(c, hexc(0x7A4E2B), 0.2)
        return np.where((np.abs(c.y - 0.955) < 0.006)[:, None], hexc(0x3E2513), np.where(((np.abs(c.z) < 0.014) & (c.y < 0.97))[:, None], hexc(0xC9A25C), o))
    body = Solid('body', [Layer('jeans', tr, tp, k=0.04, folds=both(folds(0.006, (14, 9, 14), 31), cuffs([J['knL'], J['knR'], J['anL'], J['anR']], 0.004, 52, 0.12))),
                          Layer('jacket', jk, jp, k=0.05, folds=lambda p: 0.006 * np.sin(p[:, 1] * 2 * math.pi / 0.062) * (np.abs(p[:, 0]) < 0.2) + folds(0.004, (15, 9, 15), 33)(p)),
                          Layer('shoe', up, flat(0x6A4A30, 0.12), k=0.03), Layer('sole', sole, flat(0xCFC6B4, 0.06), k=0.01), Layer('bag', bag, bp, k=0.01)], 0.0135, 1080,
                 keep=lambda V: 1 + 2.0 * (V[:, 1] < 0.12))
    eyes = [(f + v3(0.032, 0.002, 0.064), 0.0172), (f + v3(-0.032, 0.002, 0.064), 0.0172)]
    sk = skin(0x9A6648, J, eyes, 0x7C4E36, None, 0xA04C3A)

    def fp(c):
        o = lips(sk, J, 0x5E2B26, 0.018, 0.0105, -0.073, 0.080, 0x2A0F10)(c)
        for s in (1, -1):
            u = (c.x - f[0]) * s
            b = (np.abs(c.y - f[1] - 0.030 + (u - 0.030) * 0.35) < 0.0048) & (u > 0.012) & (u < 0.050) & (c.z > f[2] + 0.04)
            o = np.where(b[:, None], hexc(0x1C1210), o)
        return o
    hat = [ell(f + v3(0, 0.066, -0.020), (0.094, 0.096, 0.102), 2)]
    hatc = [box(f + v3(0, -0.055, 0.0), (0.2, 0.088, 0.2), 0.01, 2, rot(-9, 0, 0))]
    roll = [ring(f + v3(0, 0.044, -0.018), 0.093, (0.013, 0.022), 2, rot(-9, 0, 0), 1.08)]
    pom = [ell(f + v3(0, 0.172, -0.026), (0.030, 0.028, 0.030), 2)]
    hr = [ell(f + v3(0, 0.0, -0.050), (0.090, 0.080, 0.066), 2), cap(f + v3(0.074, -0.02, -0.02), f + v3(0.066, -0.115, -0.010), 0.026, 0.018, 2), cap(f + v3(-0.074, -0.02, -0.02), f + v3(-0.066, -0.115, -0.010), 0.026, 0.018, 2)]

    def knit(c):
        o = weave(c, hexc(0xE8D9B8), 0.10)
        t = np.arctan2(c.x - f[0], c.z - f[2] + 0.02)
        o = o * (0.86 + 0.16 * np.sin(t * 34))[:, None]
        return np.where((np.abs(c.y - f[1] - 0.112) < 0.010)[:, None], hexc(0xC2452F), o)
    head = Solid('head', [Layer('skin', head_base(J, nose=0.0175, noseL=0.012, neck=0.046), fp, k=0.026, cuts=sockets(eyes, 0.55, 1.18) + [mouth(J, 0.017, 0.009, -0.073, 0.088)]),
                          Layer('eye', [ell(e, (r, r, r), 2) for e, r in eyes], eyeball(eyes, 0xF6F3EC, 0x3A2416, [(0.02, 0, 1), (-0.02, 0, 1)], size=0.62)),
                          Layer('hair', hr, hairpaint(0x20140F, (50, 14, 50)), k=0.02, cuts=[ell(f + v3(0, -0.03, 0.085), (0.070, 0.10, 0.070), 2)]),
                          Layer('hat', hat, knit, k=0, cuts=hatc), Layer('roll', roll, flat(0xC2452F, 0.12), k=0), Layer('pom', pom, flat(0xE8D9B8, 0.25), k=0)], 0.0065, 440, uv=1.6, keep=keepface(J, 4))
    h = skin(0x9A6648, J, None, None, None)
    return dict(J=J, solids=[body, head, hand(J, 'L', 4, 'claw', 0.95, h, tris=120), hand(J, 'R', 6, 'claw', 0.95, h, tris=120)], size=512)


def clerk():
    """Late for a meeting that finished months ago: shirt half out, tie over the shoulder, one shoe."""
    J = frame(h=1.78, hip=0.915, sh=1.43, sx=0.168, ua=0.285, fa=0.27, knee=0.485, head=1.16)
    f = J['face']
    sh = [ell((0, 1.300, -0.004), (0.156, 0.165, 0.110), 1), ell((0, 1.120, 0.006), (0.146, 0.150, 0.112), 1), ell((0, 1.005, 0.0), (0.150, 0.085, 0.116), 0),
          *slopes(J, 0.050), cap((0.095, 1.00, 0.050), (0.120, 0.86, 0.060), 0.050, 0.040, 0)]
    for n, a, b, l in (('L', 3, 4, 1.0), ('R', 5, 6, 0.30)):
        e = J['el' + n] + (J['wr' + n] - J['el' + n]) * l
        sh += [cap(J['sh' + n], J['el' + n], 0.064, 0.056, a), cap(J['el' + n], e, 0.056, 0.047 if l == 1 else 0.060, b)]
    sk = skin(0x9DB08C, J, None, None, 0x6E6A8A, 0x8A5A6A, 41)
    bare = [cap(J['elR'], J['wrR'], 0.036, 0.028, 6)]

    def sp(c):
        o = weave(c, hexc(0xDCE0DE), 0.07)
        o = np.where((np.abs(((c.x + 0.4) % 0.034) - 0.017) < 0.0022)[:, None], hexc(0x9FB2CC), o)
        o = np.where(((np.abs(c.x) < 0.0045) & (c.z > 0) & (c.y > 0.96))[:, None], hexc(0xA9B3B4), o)
        o = np.where(((c.x > 0.045) & (c.x < 0.105) & (c.z > 0.03) & (np.abs(c.y - 1.345) < 0.036) & ((np.abs(c.y - 1.345) > 0.031) | (np.abs(c.x - 0.075) > 0.0265)))[:, None], hexc(0x97A3A8), o)
        o = grime(c, o, 42, 0.45, 0x6B6248)
        return mix(o, hexc(0x5C6A45), step(0.62, 0.80, fbm(c.p, 5, 47)) * 0.5)
    tie = [cap((0.0, 1.445, 0.090), (0.040, 1.395, 0.118), 0.015, 0.018, 1, 0.6), cap((0.040, 1.395, 0.118), (0.115, 1.475, 0.072), 0.020, 0.024, 1, 0.6), cap((0.115, 1.475, 0.072), (0.150, 1.44, -0.055), 0.024, 0.027, 1, 0.6)]

    def tiep(c):
        o = c.fill(hexc(0xB23A34))
        return np.where((((c.x + c.y * 1.3) % 0.034) < 0.012)[:, None], hexc(0xE8C25A), o)
    tr = [ell((0, 0.935, 0), (0.140, 0.095, 0.112), 0)]
    for n, a, b in (('L', 7, 8), ('R', 10, 11)):
        tr += [cap(J['hip' + n], J['kn' + n], 0.080, 0.062, a), cap(J['kn' + n], J['an' + n] + v3(0, 0.035 if n == 'L' else 0.12, 0), 0.062, 0.057, b)]

    def tp(c):
        o = weave(c, hexc(0x59606E), 0.14)
        o = np.where((np.abs(c.y - 1.000) < 0.016)[:, None], hexc(0x2A1D14), o)
        o = np.where(((np.abs(c.y - 1.000) < 0.016) & (np.abs(c.x) < 0.018) & (c.z > 0))[:, None], hexc(0xC9B26A), o)
        return grime(c, o, 43, 0.35, 0x37301F, 0.40)
    up, sole = shoes(J, None, L=0.27, r=0.046, only='L')
    sock, _ = shoes(J, None, L=0.255, r=0.038, only='R')
    sock.append(cap(J['anR'], J['anR'] + v3(0, 0.11, 0), 0.034, 0.038, 11))

    def sockp(c):
        o = weave(c, hexc(0xC9BFA6), 0.15)
        o = np.where((((c.y + c.z * 0.5) % 0.05) < 0.020)[:, None], hexc(0xA8463C), o)
        t = np.linalg.norm(c.p - (J['anR'] + v3(-0.012, -0.036, 0.168)), axis=1)
        return np.where((t < 0.024)[:, None], hexc(0x9DB08C), o)                     # the big toe is through
    lan = [box((-0.085, 1.27, 0.112), (0.026, 0.036, 0.005), 0.004, 1, rot(8, -20, 7))]
    body = Solid('body', [Layer('trousers', tr, tp, k=0.04, folds=both(folds(0.006, (14, 8, 14), 44), cuffs([J['knL'], J['knR'], J['anL']], 0.004, 50, 0.12))),
                          Layer('shirt', sh, sp, k=0.05, folds=both(folds(0.008, (13, 7, 13), 45), cuffs([J['elL'], J['elR'], (0.0, 1.05, 0.08)], 0.005, 50, 0.12))),
                          Layer('arm', bare, sk, k=0), Layer('tie', tie, tiep, k=0.01), Layer('pass', lan, flat(0xEDEFF2, 0.04), k=0),
                          Layer('shoe', up, flat(0x3A2418, 0.10), k=0.03), Layer('sole', sole, flat(0x14100E, 0.06), k=0.01), Layer('sock', sock, sockp, k=0.03)], 0.0135, 1050,
                 keep=lambda V: 1 + 2.0 * (V[:, 1] < 0.12))
    eyes = [(f + v3(0.033, 0.004, 0.066), 0.0200), (f + v3(-0.033, 0.000, 0.066), 0.0165)]
    face = skin(0x9DB08C, J, eyes, 0x4A4560, 0x6E6A8A, 0x8A5A6A, 46)
    M = dict(w=0.027, h=0.021, y=-0.080, z=0.080)

    def fp(c):
        o = lips(face, J, 0x54303E, dark=0x180A10, **M)(c)
        # a comb-over that has let go
        s = step(0.055, 0.095, c.y - f[1]) * step(0.50, 0.66, noise(c.p + v3(0, 0, 0.12) * c.x[:, None], (3, 6, 150), 49)) * (c.z < f[2] + 0.080)
        return mix(o, hexc(0x4A3A2A), s * 0.85)
    hr = [ell(f + v3(0.0, 0.004, -0.066), (0.090, 0.052, 0.058), 2), cap(f + v3(0.082, 0.02, -0.01), f + v3(0.082, -0.008, 0.012), 0.014, 0.010, 2), cap(f + v3(-0.082, 0.02, -0.01), f + v3(-0.082, -0.008, 0.012), 0.014, 0.010, 2),
          cap(f + v3(0.066, 0.095, 0.0), f + v3(0.135, 0.150, 0.01), 0.013, 0.005, 2), cap(f + v3(0.056, 0.105, -0.03), f + v3(0.110, 0.170, -0.03), 0.013, 0.005, 2)]
    gl = [ring(eyes[0][0] + v3(0, 0, 0.012), 0.024, (0.0032, 0.0032), 2, rot(90, 0, 0)), ring(eyes[1][0] + v3(0, 0, 0.012), 0.024, (0.0032, 0.0032), 2, rot(90, 0, 0)),
          cap(f + v3(0.010, 0.006, 0.090), f + v3(-0.010, 0.004, 0.090), 0.003, 0.003, 2)]
    head = Solid('head', [Layer('skin', head_base(J, skull=(0.080, 0.112, 0.097), jaw=(0.047, 0.060, 0.055), chin=-0.100, nose=0.016, noseL=0.030), fp, k=0.024, cuts=sockets(eyes, 0.7, 1.25) + [mouth(J, **M)]),
                          Layer('eye', [ell(e, (r, r, r), 2) for e, r in eyes], eyeball(eyes, 0xF3F2B8, 0xD9D27A, [(0.35, 0.1, 1), (-0.25, -0.25, 1)], True, 0.8, 0.36)),
                          Layer('teeth', teeth(J, -0.066, 0.070, 5, 0.0085, (3,)), flat(0xD9D0A4, 0.05), k=0), Layer('hair', hr, hairpaint(0x4A3A2A), k=0.012), Layer('specs', gl, flat(0x15161A, 0.02), k=0)], 0.0062, 520, uv=1.6, keep=keepface(J, 4))
    h = skin(0x9DB08C, J, None, None, 0x6E6A8A, 0x7A5A72, 41)
    return dict(J=J, solids=[body, head, hand(J, 'L', 4, 'claw', 1.12, h, tris=140), hand(J, 'R', 6, 'claw', 1.12, h, tris=140)], size=512)


def gran():
    """Curlers in, slippers on, handbag nowhere. Quicker than she looks."""
    J = frame(h=1.60, hip=0.80, hx=0.080, sh=1.265, sx=0.150, ua=0.245, fa=0.235, knee=0.43, head=1.18)
    f = J['face']
    dr = [ell((0, 1.14, 0.0), (0.138, 0.150, 0.104), 1), ell((0, 0.98, 0.010), (0.140, 0.140, 0.118), 1), ell((0, 0.86, 0.0), (0.160, 0.11, 0.132), 0)]
    skirt = [cone((0, 0.60, 0.004), 0.225, 0.215, 0.150, 0, 0.86, 0.013, solid=True)]

    def flower(c):
        o = weave(c, hexc(0xB9A6D8), 0.08)
        t = np.where(np.abs(c.n[:, 2]) > 0.55, c.x, c.z)
        g = np.stack([t / 0.052, c.y / 0.052], -1)
        g[:, 0] += 0.5 * (np.floor(g[:, 1]) % 2)
        i = np.floor(g)
        q = g - i - 0.5
        q += 0.16 * np.stack([np.sin(i[:, 0] * 7 + i[:, 1] * 3), np.cos(i[:, 0] * 5 + i[:, 1] * 11)], -1)
        r = np.linalg.norm(q, axis=1)
        a = np.arctan2(q[:, 1], q[:, 0])
        pet = r < 0.27 + 0.09 * np.cos(a * 5)
        pick = ((i[:, 0] + 2 * i[:, 1]) % 3)[:, None]
        o = np.where(pet[:, None], np.where(pick == 0, hexc(0xE86A8A), np.where(pick == 1, hexc(0xF4E9C8), hexc(0xF0A04A))), o)
        o = np.where((r < 0.09)[:, None], hexc(0xF6D65A), o)
        hem = (c.y < 0.405) & (c.y > 0.375)
        o = np.where(hem[:, None], hexc(0xF4EFE4), o)
        o = np.where((c.n[:, 1] < -0.6)[:, None], hexc(0x1A1420), o)
        return grime(c, o, 52, 0.35, 0x4B4238, 0.0)
    cd = [ell((0, 1.150, -0.006), (0.154, 0.150, 0.118), 1), ell((0, 0.98, 0.000), (0.158, 0.140, 0.130), 1), ell((0, 0.865, -0.004), (0.176, 0.100, 0.146), 0), *slopes(J, 0.056)]
    for n, a, b in (('L', 3, 4), ('R', 5, 6)):
        cd += [cap(J['sh' + n], J['el' + n], 0.064, 0.056, a), cap(J['el' + n], J['wr' + n] - J['d' + n] * 0.02, 0.055, 0.052, b)]
    cut = [box((0, 1.02, 0.17), (0.050, 0.30, 0.14), 0.03, 1)]

    def wool(c):
        o = weave(c, hexc(0x4F8F6E), 0.10)
        arm = c.bone >= 3
        t = np.where(arm, (c.p @ v3(R2, -R2, 0)) * np.sign(c.x), c.x)
        o = o * (0.88 + 0.16 * np.sin(np.where(arm, c.z, t) * 2 * math.pi / 0.0185))[:, None]
        bt = (np.abs(c.x - 0.062) < 0.009) & (np.abs(((c.y + 0.01) % 0.075) - 0.037) < 0.009) & (c.z > 0.05)
        o = np.where(bt[:, None], hexc(0xF0E2B8), o)
        o = np.where((~arm & (c.y < 0.800))[:, None], hexc(0x3A6E54), o)
        return grime(c, o, 53, 0.35, 0x3A3A24)
    legs, slip = [], []
    for n, a, b, ft, s in (('L', 7, 8, 9, 1), ('R', 10, 11, 12, -1)):
        legs += [cap(J['kn' + n] + v3(0, 0.10, 0), J['kn' + n], 0.050, 0.044, a), cap(J['kn' + n], J['an' + n], 0.044, 0.034, b), ell(J['kn' + n] + v3(0, -0.10, -0.018), (0.043, 0.085, 0.043), b)]
        x = J['an' + n][0]
        slip += [cap((x, 0.045, -0.035), (x + s * 0.012, 0.050, 0.110), 0.046, 0.056, ft)]
        slip += [ell((x + s * 0.012, 0.100, 0.115), (0.030, 0.026, 0.030), ft)]

    def stock(c):
        o = weave(c, hexc(0xA79A86), 0.10)
        o = mix(o, hexc(0x8FA07E), step(0.55, 0.7, fbm(c.p, 20, 55)))
        return np.where((((c.y * 1.0) > 0.30) & (c.y < 0.335))[:, None], hexc(0x8C7F6C), o)
    body = Solid('body', [Layer('dress', dr, flower, k=0.05, folds=folds(0.005, (14, 8, 14), 56)), Layer('skirt', skirt, flower, k=0, weights=skirt_weights(J, 0.80, 0.42, 0.92),
                          big=lambda p: 0.013 * np.sin(np.arctan2(p[..., 0], p[..., 2]) * 9) * np.clip((0.85 - p[..., 1]) / 0.4, 0, 1)),
                          Layer('cardigan', cd, wool, k=0.05, folds=both(folds(0.007, (13, 7, 13), 57), cuffs([J['elL'], J['elR']], 0.004, 48, 0.1)), cuts=cut, kc=0.02),
                          Layer('legs', legs, stock, k=0.02), Layer('slippers', slip, flat(0xEE86A6, 0.28, 58), k=0.012, folds=lambda p: 0.010 * (noise(p, 70, 59) - 0.5))], 0.0125, 1080)
    eyes = [(f + v3(0.034, 0.000, 0.064) * 1.04, 0.0178), (f + v3(-0.034, 0.002, 0.064) * 1.04, 0.0205)]
    face = skin(0xA9A6B8, J, eyes, 0x564868, 0x7E8E78, 0xA8607A, 61)
    M = dict(w=0.030, h=0.014, y=-0.074, z=0.078)

    def fp(c):
        o = lips(face, J, 0xB0305A, dark=0x1C0810, **M)(c)
        w = np.sin((c.y - f[1]) * 520 + 2 * np.sin(c.x * 60)) * step(0.02, 0.05, c.z - f[2])
        o = o * (1 - 0.07 * (w > 0.55))[:, None]
        for s in (1, -1):
            o = mix(o, hexc(0x7FA8C8), np.exp(-(np.linalg.norm((c.p - (f + v3(s * 0.035, 0.023, 0.075))) * v3(1, 1.8, 1), axis=1) / 0.018) ** 2) * 0.7)
        return o
    hr = [ell(f + v3(0, 0.044, -0.026), (0.093, 0.094, 0.100), 2)]
    rl = []
    for y, z, rx in ((0.142, 0.030, 20), (0.158, -0.030, 0), (0.128, -0.092, -40), (0.070, -0.128, -75)):
        for x in ((-0.050, 0, 0.050) if y > 0.1 else (-0.036, 0.036)):
            q = f + v3(x, y - abs(x) * 0.35, z)
            rl.append(cap(q - v3(0.017, 0, 0), q + v3(0.017, 0, 0), 0.0235, 0.0235, 2))
    for s in (1, -1):
        for y, z in ((0.070, 0.0), (0.020, -0.045), (0.085, -0.060)):
            q = f + v3(s * 0.100, y, z)
            rl.append(cap(q - v3(0, 0, 0.018), q + v3(0, 0, 0.018), 0.022, 0.022, 2))

    def rlp(c):
        o = c.fill(hexc(0xF07A9C))
        k = (np.sin((c.x + c.y * 0.7 + c.z) * 2 * math.pi / 0.0095) > 0.2)
        return np.where(k[:, None], hexc(0xC9C4D2), o)
    head = Solid('head', [Layer('skin', head_base(J, skull=(0.078, 0.100, 0.093), jaw=(0.050, 0.046, 0.056), nose=0.018, noseL=0.022, neck=0.040), fp, k=0.024, cuts=sockets(eyes, 0.7, 1.22) + [mouth(J, **M)]),
                          Layer('eye', [ell(e, (r, r, r), 2) for e, r in eyes], eyeball(eyes, 0xF3F2B8, 0xD9D27A, [(-0.2, 0.2, 1), (-0.1, -0.1, 1)], True, 0.8, 0.34)),
                          Layer('teeth', teeth(J, -0.068, 0.068, 3, 0.010, (1,)), flat(0xE8E0BE, 0.05), k=0),
                          Layer('hair', hr, hairpaint(0xB9BAC6, (40, 40, 40), 62, 0.8), k=0, cuts=[ell(f + v3(0, -0.026, 0.100), (0.076, 0.088, 0.075), 2)]), Layer('curlers', rl, rlp, k=0)], 0.0065, 640, uv=1.5, keep=keepface(J, 5))
    h = skin(0xA9A6B8, J, None, None, 0x7E8E78, 0x9A6A86, 63)
    return dict(J=J, solids=[body, head, hand(J, 'L', 4, 'claw', 0.98, h, tris=130), hand(J, 'R', 6, 'claw', 0.98, h, tris=130)], size=512)


def cook():
    """The belly arrives first. Checked shirt, striped apron, a moustache still in good order."""
    J = frame(h=1.76, hip=0.86, hx=0.125, sh=1.40, sx=0.215, ua=0.265, fa=0.245, knee=0.455, head=1.16)
    f = J['face']
    sh = [ell((0, 1.290, -0.010), (0.205, 0.165, 0.150), 1), ell((0, 1.075, 0.065), (0.225, 0.200, 0.215), 1), ell((0, 0.94, 0.02), (0.205, 0.12, 0.175), 0), *slopes(J, 0.078)]
    bare = []
    for n, a, b in (('L', 3, 4), ('R', 5, 6)):
        sh += [cap(J['sh' + n], J['el' + n], 0.087, 0.076, a), cap(J['el' + n], J['el' + n] + J['d' + n] * 0.05, 0.076, 0.072, b)]
        bare += [cap(J['el' + n], J['wr' + n], 0.056, 0.040, b)]
    sk = skin(0xA8B47E, J, None, None, 0x8A7A5A, 0xA06048, 71)

    def check(c):
        o = weave(c, hexc(0xB4452F), 0.08)
        arm = c.bone >= 3
        u = np.where(arm, (c.p @ v3(R2, R2, 0)) if False else c.z, np.where(np.abs(c.n[:, 2]) > 0.5, c.x, c.z))
        v = np.where(arm, np.abs(c.x) * R2 - c.y * R2, c.y)
        a_ = np.abs(((u + 1) % 0.062) - 0.031) < 0.0155
        b_ = np.abs(((v + 1) % 0.062) - 0.031) < 0.0155
        o = o * np.where(a_, 0.62, 1.0)[:, None]
        o = o * np.where(b_, 0.62, 1.0)[:, None]
        thin = (np.abs(((u + 1.031) % 0.062) - 0.031) < 0.002) | (np.abs(((v + 1.031) % 0.062) - 0.031) < 0.002)
        o = np.where(thin[:, None], hexc(0xE8D9A0), o)
        return grime(c, o, 72, 0.25, 0x33261A)
    ap = [ell((0, 1.062, 0.072), (0.224, 0.224, 0.224), 1), box((0, 1.285, 0.152), (0.110, 0.105, 0.020), 0.018, 1, rot(-14, 0, 0)), box((0, 0.80, 0.175), (0.180, 0.185, 0.040), 0.030, 0, rot(-5, 0, 0))]
    apc = [box((0, 1.0, -0.13), (0.4, 0.6, 0.19), 0.01, 1), box((0.30, 1.31, 0.1), (0.175, 0.13, 0.3), 0.05, 1), box((-0.30, 1.31, 0.1), (0.175, 0.13, 0.3), 0.05, 1)]

    def apw(p):
        t = step(0.90, 0.62, p[:, 1]) * 0.55 * step(0.0, 0.10, np.abs(p[:, 0]))
        up = step(0.92, 1.02, p[:, 1])
        b1 = np.where(p[:, 0] > 0, 7, 10)
        hi = p[:, 1] > 0.97
        b0 = np.where(hi, 1, 0)
        o = np.where(hi, 0, b1)
        w = np.where(hi, 0.5 + 0.5 * up, 1 - t)
        return b0, o, np.maximum(w, 0.45)

    def app(c):
        o = weave(c, hexc(0xE9E4D4), 0.08)
        o = np.where((((c.x + 1) % 0.050) < 0.017)[:, None], hexc(0x4C6E96), o)
        pk = (np.abs(c.x) < 0.095) & (np.abs(c.y - 0.865) < 0.055)
        o = np.where((pk & ((np.abs(c.x) > 0.089) | (c.y > 0.908) | (c.y < 0.816)))[:, None], hexc(0x2E4766), o)
        sp = fbm(c.p, 8, 73)
        o = mix(o, hexc(0x8A5A22), step(0.58, 0.66, sp) * 0.75)
        o = mix(o, hexc(0x5C6A2E), step(0.64, 0.70, fbm(c.p, 11, 74)) * 0.7)
        return o
    tr = [ell((0, 0.88, 0.005), (0.190, 0.11, 0.150), 0)]
    for n, a, b in (('L', 7, 8), ('R', 10, 11)):
        tr += [cap(J['hip' + n], J['kn' + n], 0.108, 0.080, a), cap(J['kn' + n], J['an' + n] + v3(0, 0.03, 0), 0.080, 0.068, b)]
    up, sole = shoes(J, None, L=0.29, r=0.057)
    body = Solid('body', [Layer('trousers', tr, lambda c: grime(c, np.where((((c.x + c.z * 0.4 + 1) % 0.03) < 0.013)[:, None], hexc(0x3A3F4A), weave(c, hexc(0x565C68), 0.1)), 75, 0.3, 0x2E281C, 0.4), k=0.045, folds=both(folds(0.007, (12, 8, 12), 76), cuffs([J['knL'], J['knR'], J['anL'], J['anR']], 0.005, 46, 0.13))),
                          Layer('shirt', sh, check, k=0.055, folds=both(folds(0.006, (12, 7, 12), 77), cuffs([J['elL'], J['elR']], 0.006, 46, 0.10))), Layer('arms', bare, sk, k=0),
                          Layer('apron', ap, app, k=0.05, folds=folds(0.007, (12, 6, 12), 78), cuts=apc, kc=0.01, weights=apw), Layer('clogs', up, flat(0xD8D2C4, 0.12), k=0.03), Layer('sole', sole, flat(0x3A342C, 0.06), k=0.01)], 0.0155, 1080)
    eyes = [(f + v3(0.034, 0.002, 0.068), 0.0170), (f + v3(-0.034, 0.006, 0.068), 0.0190)]
    face = skin(0xA8B47E, J, eyes, 0x5A5038, 0x8A7A5A, 0xB05A44, 79)
    M = dict(w=0.032, h=0.017, y=-0.086, z=0.086)

    def fp(c):
        o = lips(face, J, 0x5A2E2A, dark=0x180A08, **M)(c)
        st = step(-0.045, -0.085, c.y - f[1]) * step(-0.02, 0.03, c.z - f[2])
        return mix(o, hexc(0x5E6248), st * 0.45)
    hr = [cap(f + v3(0.004, -0.050, 0.118), f + v3(0.052, -0.056, 0.094), 0.0155, 0.0095, 2), cap(f + v3(0.052, -0.056, 0.094), f + v3(0.076, -0.034, 0.080), 0.0095, 0.004, 2),
          cap(f + v3(-0.004, -0.050, 0.118), f + v3(-0.052, -0.056, 0.094), 0.0155, 0.0095, 2), cap(f + v3(-0.052, -0.056, 0.094), f + v3(-0.076, -0.034, 0.080), 0.0095, 0.004, 2),
          ell(f + v3(0.088, 0.004, -0.045), (0.022, 0.040, 0.040), 2), ell(f + v3(-0.088, 0.004, -0.045), (0.022, 0.040, 0.040), 2), ell(f + v3(0, -0.004, -0.092), (0.078, 0.042, 0.034), 2),
          cap(f + v3(0.012, 0.034, 0.092), f + v3(0.054, 0.040, 0.074), 0.009, 0.006, 2), cap(f + v3(-0.012, 0.040, 0.092), f + v3(-0.054, 0.034, 0.074), 0.009, 0.006, 2)]
    head = Solid('head', [Layer('skin', head_base(J, skull=(0.090, 0.098, 0.100), jaw=(0.082, 0.064, 0.074), chin=-0.094, nose=0.024, noseL=0.026, neck=0.078, jawz=0.018), fp, k=0.030, cuts=sockets(eyes, 0.7, 1.2) + [mouth(J, **M)]),
                          Layer('eye', [ell(e, (r, r, r), 2) for e, r in eyes], eyeball(eyes, 0xF3F2B8, 0xD9D27A, [(0.1, -0.2, 1), (0.3, 0.2, 1)], True, 0.8, 0.36)),
                          Layer('teeth', teeth(J, -0.098, 0.074, 4, 0.0095, (2,)), flat(0xD9D0A4, 0.05), k=0), Layer('hair', hr, hairpaint(0x2A2019, (40, 40, 40), 80), k=0.008)], 0.0065, 520, uv=1.5, keep=keepface(J, 4))
    return dict(J=J, solids=[body, head, hand(J, 'L', 4, 'claw', 1.24, sk, tris=140), hand(J, 'R', 6, 'claw', 1.24, sk, tris=140)], size=512)


def gown():
    """Got up to see what the noise was. Dressing gown, striped pyjamas, rabbit slippers."""
    J = frame(h=1.86, hip=0.945, hx=0.086, sh=1.490, sx=0.165, ua=0.295, fa=0.275, knee=0.50, head=1.16)
    f = J['face']
    pj = [ell((0, 1.350, 0.0), (0.140, 0.165, 0.098), 1), ell((0, 1.165, 0.006), (0.128, 0.150, 0.100), 1), ell((0, 0.985, 0.0), (0.136, 0.11, 0.108), 0)]
    for n, a, b in (('L', 7, 8), ('R', 10, 11)):
        pj += [cap(J['hip' + n], J['kn' + n], 0.078, 0.066, a), cap(J['kn' + n], J['an' + n] + v3(0, 0.02, 0), 0.066, 0.066, b)]

    def stripes(c):
        o = weave(c, hexc(0xE9E6DA), 0.06)
        u = np.where(np.abs(c.n[:, 2]) > 0.6, c.x, c.z * 0.9 + 0.01)
        o = np.where((((u + 1) % 0.030) < 0.0135)[:, None], hexc(0x5E86B8), o)
        bt = (np.abs(c.x) < 0.0085) & (np.abs(((c.y + 0.02) % 0.09) - 0.045) < 0.0085) & (c.z > 0.03) & (c.y > 1.0)
        o = np.where(bt[:, None], hexc(0xF8F8F2), o)
        return grime(c, o, 82, 0.35, 0x5A5440, 0.35)
    rb = [ell((0, 1.360, -0.008), (0.160, 0.165, 0.118), 1), ell((0, 1.170, -0.004), (0.152, 0.150, 0.122), 1), ell((0, 1.02, -0.004), (0.160, 0.10, 0.130), 0), *slopes(J, 0.060)]
    for n, a, b in (('L', 3, 4), ('R', 5, 6)):
        rb += [cap(J['sh' + n], J['el' + n], 0.070, 0.070, a), cap(J['el' + n], J['wr' + n] - J['d' + n] * 0.03, 0.068, 0.078, b)]
    rcut = [box((0, 1.24, 0.17), (0.060, 0.42, 0.13), 0.03, 1, rot(0, 0, 3)), cap(J['wrL'], J['wrL'] + J['dL'] * 0.1, 0.058, 0.058, 4), cap(J['wrR'], J['wrR'] + J['dR'] * 0.1, 0.058, 0.058, 6)]
    sk_ = [cone((0, 0.745, -0.004), 0.290, 0.235, 0.160, 0, 0.86, 0.014, solid=True)]
    scut = [box((0.0, 0.72, 0.22), (0.095, 0.42, 0.17), 0.03, 0, rot(0, 0, 4))]

    def towel(c):
        o = weave(c, hexc(0x8C3B52), 0.12)
        o = o * (0.90 + 0.22 * (noise(c.p, 120, 83) - 0.3))[:, None]
        for n, b in (('L', 4), ('R', 6)):
            t = (c.p - J['el' + n]) @ J['d' + n]
            o = np.where(((c.bone == b) & (t > 0.170))[:, None], hexc(0xD8A54A) * 0.95, o)
        ed = (np.abs(np.abs(c.x) - 0.080) < 0.017) & (c.z > 0.0) & (c.bone < 3)
        o = np.where(ed[:, None], hexc(0xD8A54A) * 0.95, o)
        low = c.y < 0.95
        o = np.where((low & ((c.n[:, 1] < -0.6) | (np.linalg.norm(c.p * v3(1, 0, 1.16), axis=1) < 0.125)))[:, None], hexc(0x1C0C12), o)
        pk = (np.abs(np.abs(c.x) - 0.150) < 0.040) & (np.abs(c.y - 0.86) < 0.050) & (c.n[:, 2] > 0.2)
        o = np.where((pk & (c.y > 0.892))[:, None], hexc(0xD8A54A) * 0.95, o)
        return grime(c, o, 84, 0.25, 0x2E1A1E)
    belt = [ring((0, 1.075, -0.002), 0.155, (0.010, 0.022), 0, None, 0.80), cap((0.085, 1.065, 0.100), (0.110, 0.80, 0.130), 0.014, 0.017, 0)]
    slip, ears, eye = [], [], []
    for n, ft, s in (('L', 9, 1), ('R', 12, -1)):
        x = J['an' + n][0]
        slip += [cap((x, 0.052, -0.035), (x + s * 0.010, 0.062, 0.115), 0.052, 0.066, ft), ell((x + s * 0.010, 0.082, 0.135), (0.056, 0.050, 0.055), ft)]
        for e in (1, -1):
            ears += [cap((x + s * 0.010 + e * 0.024, 0.125, 0.115), (x + s * 0.010 + e * 0.046, 0.215 - (0.05 if e * s > 0 else 0), 0.070), 0.018, 0.014, ft, 0.55)]
            eye += [ell((x + s * 0.010 + e * 0.022, 0.100, 0.184), (0.0095, 0.0105, 0.007), ft)]
        eye += [ell((x + s * 0.010, 0.078, 0.192), (0.010, 0.008, 0.008), ft)]
    body = Solid('body', [Layer('pyjamas', pj, stripes, k=0.045, folds=both(folds(0.008, (13, 7, 13), 85), cuffs([J['knL'], J['knR'], J['anL'], J['anR']], 0.005, 46, 0.13))),
                          Layer('gown', rb, towel, k=0.05, folds=both(folds(0.008, (11, 6, 11), 86), cuffs([J['elL'], J['elR']], 0.006, 44, 0.12)), cuts=rcut, kc=0.012),
                          Layer('tails', sk_, towel, k=0, folds=folds(0.007, (12, 4, 12), 87), cuts=scut, kc=0.01, weights=skirt_weights(J, 0.98, 0.50, 0.88),
                                big=lambda p: 0.014 * np.sin(np.arctan2(p[..., 0], p[..., 2]) * 7 + 1) * np.clip((1.0 - p[..., 1]) / 0.5, 0, 1)),
                          Layer('belt', belt, flat(0xC08E3A, 0.10), k=0.01), Layer('slippers', slip, flat(0xE9E2E0, 0.20, 88), k=0.02), Layer('ears', ears, flat(0xF0B8C4, 0.16, 89), k=0), Layer('buttons', eye, flat(0x171216, 0.02), k=0)], 0.0140, 1280,
                 keep=lambda V: 1 + 2.0 * (V[:, 1] < 0.24))
    eyes = [(f + v3(0.032, 0.006, 0.066), 0.0185), (f + v3(-0.032, 0.000, 0.066), 0.0185)]
    face = skin(0xA9B8B4, J, eyes, 0x3E4660, 0x7A86A0, 0x96607A, 90)
    M = dict(w=0.022, h=0.025, y=-0.086, z=0.078)

    def fp(c):
        o = lips(face, J, 0x4E3442, dark=0x12080E, **M)(c)
        st = step(-0.045, -0.085, c.y - f[1]) * step(-0.02, 0.03, c.z - f[2]) * (0.5 + 0.5 * noise(c.p, 160, 91))
        return mix(o, hexc(0x4A4A50), st * 0.6)
    hr = [ell(f + v3(0, 0.050, -0.030), (0.088, 0.086, 0.098), 2)]
    rs = np.random.RandomState(5)
    for i in range(15):
        a = rs.uniform(-2.4, 2.4)
        e = rs.uniform(0.35, 1.3)
        d = v3(math.sin(a) * math.cos(e), math.sin(e), -math.cos(a) * math.cos(e) * 0.8 + 0.15)
        b0 = f + v3(0, 0.050, -0.030) + d * v3(0.080, 0.080, 0.090)
        hr.append(cap(b0, b0 + (d + v3(0.25, 0.25, 0)) * rs.uniform(0.045, 0.085), 0.021, 0.004, 2))
    head = Solid('head', [Layer('skin', head_base(J, skull=(0.079, 0.108, 0.096), jaw=(0.046, 0.066, 0.054), chin=-0.104, nose=0.0185, noseL=0.034, neck=0.044), fp, k=0.024, cuts=sockets(eyes, 0.7, 1.32) + [mouth(J, **M)]),
                          Layer('eye', [ell(e, (r, r, r), 2) for e, r in eyes], eyeball(eyes, 0xF3F2B8, 0xD9D27A, [(-0.35, 0.05, 1), (0.35, -0.05, 1)], True, 0.8, 0.30)),
                          Layer('teeth', teeth(J, -0.066, 0.068, 4, 0.0085), flat(0xD9D0A4, 0.05), k=0),
                          Layer('hair', hr, hairpaint(0x8A6A3A, (50, 30, 50), 92), k=0.012, cuts=[ell(f + v3(0, -0.022, 0.104), (0.080, 0.092, 0.075), 2)])], 0.0065, 600, uv=1.5, keep=keepface(J, 5))
    h = skin(0xA9B8B4, J, None, None, 0x7A86A0, 0x8A6A86, 93)
    return dict(J=J, solids=[body, head, hand(J, 'L', 4, 'claw', 1.14, h, tris=140), hand(J, 'R', 6, 'claw', 1.14, h, tris=140)], size=512)


def dasher():
    """Was winning. Number 41, sweatband, knee socks, all elbows."""
    J = frame(h=1.84, hip=0.965, hx=0.078, sh=1.455, sx=0.150, ua=0.29, fa=0.275, knee=0.515, head=1.14)
    f = J['face']
    sk = skin(0xA2A873, J, None, None, 0x7C6A72, 0xA2584A, 101)
    fl = [ell((0, 1.36, -0.004), (0.128, 0.130, 0.090), 1), *slopes(J, 0.040)]
    for n, a, b, c_, d_ in (('L', 3, 4, 7, 8), ('R', 5, 6, 10, 11)):
        fl += [cap(J['sh' + n], J['el' + n], 0.046, 0.033, a), ell(J['el' + n], (0.038, 0.038, 0.038), a), cap(J['el' + n], J['wr' + n], 0.034, 0.025, b)]
        fl += [cap(J['hip' + n], J['kn' + n], 0.066, 0.044, c_), ell(J['kn' + n] + v3(0, 0, 0.014), (0.045, 0.050, 0.042), d_), cap(J['kn' + n], J['an' + n], 0.043, 0.030, d_), ell(J['kn' + n] + v3(0, -0.12, -0.024), (0.040, 0.095, 0.042), d_)]
    vest = [ell((0, 1.335, -0.002), (0.142, 0.150, 0.102), 1), ell((0, 1.165, 0.004), (0.124, 0.160, 0.096), 1), ell((0, 1.03, 0.0), (0.134, 0.09, 0.106), 0), cap((0.080, 1.40, 0.02), (0.074, 1.485, -0.012), 0.032, 0.026, 1), cap((-0.080, 1.40, 0.02), (-0.074, 1.485, -0.012), 0.032, 0.026, 1)]
    vc = [ell((0, 1.500, 0.055), (0.056, 0.085, 0.10), 1), ell((0.182, 1.41, 0.0), (0.052, 0.10, 0.13), 1), ell((-0.182, 1.41, 0.0), (0.052, 0.10, 0.13), 1)]
    from PIL import ImageDraw, ImageFont
    bibimg = Image.new('L', (256, 200), 0)
    dr = ImageDraw.Draw(bibimg)
    W = 24                                                  # the figures 4 and 1, drawn as strokes
    dr.line([(98, 28), (40, 122)], fill=255, width=W)
    dr.line([(34, 122), (142, 122)], fill=255, width=W)
    dr.line([(108, 74), (108, 176)], fill=255, width=W)
    dr.line([(192, 24), (192, 176)], fill=255, width=W + 2)
    dr.line([(196, 30), (162, 60)], fill=255, width=W - 4)
    bib = np.asarray(bibimg, F) / 255

    def vp(c):
        o = weave(c, hexc(0xF2C12E), 0.08)
        o = np.where((np.abs(np.abs(c.x) - 0.108) < 0.012)[:, None] & (c.y < 1.33)[:, None], hexc(0xC8342C), o)
        on = (np.abs(c.x) < 0.084) & (np.abs(c.y - 1.215) < 0.066) & (c.n[:, 2] > 0.1)
        o = np.where(on[:, None], hexc(0xF6F4EC), o)
        u = np.clip(((c.x + 0.084) / 0.168 * 255), 0, 255).astype(int)
        v = np.clip(((1.281 - c.y) / 0.132 * 199), 0, 199).astype(int)
        o = np.where(on[:, None], mix(o, hexc(0x15161C), bib[v, u]), o)
        for x in (-0.076, 0.076):
            for y in (1.157, 1.273):
                o = np.where((((c.x - x) ** 2 + (c.y - y) ** 2 < 0.006 ** 2) & on)[:, None], hexc(0x8A8F98), o)
        return grime(c, o, 102, 0.30, 0x5A4A22)
    sho = [ell((0, 0.985, 0), (0.140, 0.085, 0.112), 0)]
    for n, a, s in (('L', 7, 1), ('R', 10, -1)):
        h, k = J['hip' + n], J['kn' + n]
        sho += [cap(h + v3(s * 0.004, 0, 0), h + (k - h) * 0.32 + v3(s * 0.012, 0, 0), 0.082, 0.088, a)]
    socks = []
    for n, b, ft in (('L', 8, 9), ('R', 11, 12)):
        t = 0.88 if n == 'L' else 0.45                      # one has slipped down
        socks += [cap(J['an' + n], J['an' + n] + (J['kn' + n] - J['an' + n]) * t, 0.036, 0.046, b), ell(J['kn' + n] + v3(0, -0.12, -0.022), (0.044, 0.095, 0.046) if n == 'L' else (0.03, 0.05, 0.03), b)]

    def sockp(c):
        o = weave(c, hexc(0xE8E6DC), 0.12)
        y = np.where(c.x > 0, c.y - 0.44, c.y - 0.27)
        o = np.where(((np.abs(y) < 0.011) | (np.abs(y + 0.036) < 0.011))[:, None], hexc(0xC8342C), o)
        return grime(c, o, 104, 0.45, 0x5E5236, 0.0)
    up, sole = shoes(J, None, L=0.28, r=0.044)
    body = Solid('body', [Layer('skin', fl, sk, k=0.028), Layer('vest', vest, vp, k=0.045, folds=folds(0.006, (14, 8, 14), 105), cuts=vc, kc=0.008),
                          Layer('shorts', sho, lambda c: grime(c, np.where((np.abs(c.n[:, 0]) > 0.86)[:, None], hexc(0xF2EFE6), weave(c, hexc(0xC8342C), 0.1)), 106, 0.2), k=0.035, folds=folds(0.008, (14, 8, 14), 107)),
                          Layer('socks', socks, sockp, k=0.015, folds=lambda p: 0.004 * np.sin(p[:, 1] * 260) * (p[:, 0] < 0)), Layer('shoe', up, flat(0x2F6FB0, 0.10), k=0.03), Layer('sole', sole, flat(0xEDEAE0, 0.06), k=0.01)], 0.0125, 1180,
                 keep=lambda V: 1 + 2.0 * (V[:, 1] < 0.12))
    eyes = [(f + v3(0.032, 0.004, 0.066), 0.0195), (f + v3(-0.032, 0.004, 0.066), 0.0195)]
    face = skin(0xA2A873, J, eyes, 0x4E3A46, 0x7C6A72, 0xB05A44, 108)
    M = dict(w=0.032, h=0.024, y=-0.080, z=0.080)
    hr = [ell(f + v3(0, 0.054, -0.032), (0.088, 0.086, 0.098), 2)]
    for i in range(9):
        t = (i - 4) / 4
        hr.append(cap(f + v3(t * 0.062, 0.112 - abs(t) * 0.02, -0.035), f + v3(t * 0.115, 0.185 - abs(t) * 0.035, -0.110 - 0.02 * (i % 2)), 0.024, 0.006, 2))
    band = [ring(f + v3(0, 0.050, -0.014), 0.0915, (0.010, 0.018), 2, rot(-8, 0, 0), 1.08)]

    def bandp(c):
        o = weave(c, hexc(0xF4F0E4), 0.10)
        y = c.y - f[1] - 0.050 + (c.z - f[2]) * -0.14
        return np.where((np.abs(y) < 0.0055)[:, None], hexc(0xC8342C), o)
    head = Solid('head', [Layer('skin', head_base(J, skull=(0.078, 0.104, 0.095), jaw=(0.050, 0.062, 0.058), chin=-0.100, nose=0.0165, noseL=0.030, neck=0.042), lips(face, J, 0x5A2A2A, dark=0x180808, **M), k=0.024, cuts=sockets(eyes, 0.7, 1.25) + [mouth(J, **M)]),
                          Layer('eye', [ell(e, (r, r, r), 2) for e, r in eyes], eyeball(eyes, 0xFFB648, 0xF08A24, [(0.02, 0, 1), (-0.02, 0, 1)], True, 0.8, 0.26)),
                          Layer('teeth', teeth(J, -0.064, 0.072, 6, 0.0085) + teeth(J, -0.097, 0.070, 5, 0.0085, (2,)), flat(0xE2DAB2, 0.05), k=0),
                          Layer('hair', hr, hairpaint(0x5A2A18, (46, 20, 30), 109), k=0.012, cuts=[ell(f + v3(0, -0.022, 0.106), (0.080, 0.090, 0.075), 2)]), Layer('band', band, bandp, k=0)], 0.0062, 560, uv=1.5, keep=keepface(J, 5))
    return dict(J=J, solids=[body, head, hand(J, 'L', 4, 'claw', 1.12, sk, tris=140), hand(J, 'R', 6, 'claw', 1.12, sk, tris=140)], size=512)


def brute():
    """The night shift. Hard hat, orange waistcoat with the reflective bands, and hands like shovels."""
    J = frame(h=1.86, hip=0.80, hx=0.150, sh=1.47, sx=0.315, ua=0.36, fa=0.36, knee=0.42, ank=0.105, head=1.0)
    J['neck'] = v3(0, 1.52, 0.030)
    J['face'] = v3(0, 1.655, 0.125)
    f = J['face']
    sk = skin(0x8D9A84, J, None, None, 0x6A5A7A, 0x8A5058, 121)
    tor = [ell((0, 1.315, -0.030), (0.300, 0.235, 0.210), 1), ell((0, 1.060, 0.030), (0.245, 0.220, 0.205), 1), ell((0, 0.88, 0.0), (0.225, 0.13, 0.175), 0), cap((0.14, 1.50, -0.035), (-0.14, 1.50, -0.035), 0.125, 0.125, 1),
           ell((0.13, 1.36, 0.105), (0.140, 0.110, 0.090), 1), ell((-0.13, 1.36, 0.105), (0.140, 0.110, 0.090), 1)]
    arms = []
    for n, a, b in (('L', 3, 4), ('R', 5, 6)):
        s, e, w, d = J['sh' + n], J['el' + n], J['wr' + n], J['d' + n]
        arms += [ell(s, (0.150, 0.150, 0.140), a), cap(s, e, 0.120, 0.088, a), ell(s + d * 0.17 + v3(0, 0, 0.030), (0.110, 0.110, 0.100), a), cap(e, w, 0.090, 0.070, b), ell(e + d * 0.10, (0.108, 0.108, 0.104), b)]

    def tee(c):
        o = weave(c, hexc(0x6C7280), 0.14)
        for n, a in (('L', 3), ('R', 5)):
            t = (c.p - J['sh' + n]) @ J['d' + n]
            o = np.where(((c.bone == a) & (t > 0.115))[:, None], sk(c), o)
        o = np.where(((c.bone == 4) | (c.bone == 6))[:, None], sk(c), o)
        return grime(c, o, 122, 0.3)
    vst = [ell((0, 1.315, -0.030), (0.326, 0.238, 0.240), 1), ell((0, 1.070, 0.028), (0.270, 0.223, 0.234), 1), cap((0.14, 1.497, -0.035), (-0.14, 1.497, -0.035), 0.154, 0.154, 1), ell((0.13, 1.36, 0.108), (0.158, 0.128, 0.114), 1), ell((-0.13, 1.36, 0.108), (0.158, 0.128, 0.114), 1)]
    vc = [box((0, 1.2, 0.28), (0.072, 0.45, 0.20), 0.05, 1, rot(0, 0, -2)), box((0, 0.80, 0), (0.6, 0.125, 0.5), 0.02, 1), ell((0.375, 1.44, -0.01), (0.115, 0.19, 0.24), 1), ell((-0.375, 1.44, -0.01), (0.115, 0.19, 0.24), 1)]

    def hiviz(c):
        o = weave(c, hexc(0xFF6A1E), 0.08)
        bands = (np.abs(c.y - 1.045) < 0.026) | (np.abs(c.y - 1.165) < 0.026) | ((np.abs(np.abs(c.x) - 0.150) < 0.027) & (c.y > 1.165))
        edge = (np.abs(c.y - 1.045) < 0.037) | (np.abs(c.y - 1.165) < 0.037) | ((np.abs(np.abs(c.x) - 0.150) < 0.038) & (c.y > 1.165))
        o = np.where(edge[:, None], hexc(0xE8E23A), o)
        o = np.where(bands[:, None], hexc(0xE9EEF0), o)
        o = grime(c, o, 123, 0.4, 0x3A2A1C)
        c.a = np.where(bands, 0.28, 1.0).astype(F)
        return o
    tr = [ell((0, 0.845, 0.0), (0.225, 0.13, 0.180), 0)]
    for n, a, b in (('L', 7, 8), ('R', 10, 11)):
        tr += [cap(J['hip' + n], J['kn' + n], 0.140, 0.104, a), cap(J['kn' + n], J['an' + n] + v3(0, 0.05, 0), 0.104, 0.090, b)]

    def jean(c):
        o = weave(c, hexc(0x35476A), 0.18)
        o = mix(o, hexc(0x7287AC), step(0.45, 0.9, c.n[:, 2]) * step(0.26, 0.05, np.abs(c.y - 0.50)) * 0.45)
        for n in 'LR':
            d = np.linalg.norm((c.p - J['kn' + n] - v3(0, 0.02, 0.10)) * v3(1, 1.5, 1), axis=1) + 0.03 * noise(c.p, 40, 124)
            o = np.where(((d < 0.075) & (n == 'L'))[:, None], sk(c), o)
            o = np.where(((d >= 0.075) & (d < 0.090) & (n == 'L'))[:, None], hexc(0xB9C6DC), o)
        o = np.where((np.abs(c.y - 0.935) < 0.020)[:, None], hexc(0x2C1D12), o)
        return grime(c, o, 125, 0.35, 0x2A2418, 0.40)
    up, sole = shoes(J, None, L=0.37, r=0.078)
    up = [cap(J['anL'] + v3(0, 0.09, 0), J['anL'], 0.092, 0.080, 8), cap(J['anR'] + v3(0, 0.09, 0), J['anR'], 0.092, 0.080, 11)] + up
    body = Solid('body', [Layer('jeans', tr, jean, k=0.06, folds=both(folds(0.010, (10, 7, 10), 126), cuffs([J['knL'], J['knR'], J['anL'], J['anR']], 0.007, 38, 0.16))),
                          Layer('body', tor + arms, tee, k=0.075, folds=lambda p: folds(0.006, (8, 6, 8), 127)(p) * (np.abs(p[:, 0]) < 0.36) + 0.006 * (fbm(p, 9, 131) - 0.5)), Layer('vest', vst, hiviz, k=0.06, folds=folds(0.007, (9, 6, 9), 128), cuts=vc, kc=0.012),
                          Layer('boot', up, flat(0x7A5230, 0.18), k=0.04), Layer('sole', sole, flat(0x1C1712, 0.08), k=0.01)], 0.0175, 1500)
    eyes = [(f + v3(0.029, 0.000, 0.060), 0.0150), (f + v3(-0.029, 0.000, 0.060), 0.0125)]
    face = skin(0x8D9A84, J, eyes, 0x3A2C40, 0x6A5A7A, 0x94505A, 129)
    M = dict(w=0.042, h=0.020, y=-0.086, z=0.082)
    hd = head_base(J, skull=(0.078, 0.092, 0.092), jaw=(0.094, 0.058, 0.084), chin=-0.100, nose=0.024, noseL=0.018, neck=0.090, jawz=0.040)
    hd[4] = cap(f + v3(0.044, 0.021, 0.068), f + v3(-0.044, 0.021, 0.068), 0.0215, 0.0215, 2)
    hat = [ell(f + v3(0, 0.060, -0.018), (0.104, 0.092, 0.116), 2)]
    hatc = [box(f + v3(0, -0.105, 0), (0.3, 0.150, 0.3), 0.004, 2, rot(-6, 0, 0))]
    brim = [ell(f + v3(0, 0.044, 0.030), (0.118, 0.012, 0.150), 2, rot(4, 0, 0)), cap(f + v3(0, 0.150, -0.085), f + v3(0, 0.150, 0.055), 0.013, 0.013, 2)]

    def hatp(c):
        o = weave(c, hexc(0xF4C522), 0.05)
        cr = np.abs(c.x - f[0] - 0.040 - 0.018 * np.sin((c.y - f[1]) * 120)) < 0.0032
        o = np.where((cr & (c.y > f[1] + 0.06))[:, None], hexc(0x4A3A10), o)
        return mix(o, hexc(0x5A4622), step(0.55, 0.72, fbm(c.p, 16, 130)) * 0.5)
    head = Solid('head', [Layer('skin', hd, lips(face, J, 0x46242C, dark=0x14080A, **M), k=0.030, cuts=sockets(eyes, 0.8, 1.2) + [mouth(J, **M)]),
                          Layer('eye', [ell(e, (r, r, r), 2) for e, r in eyes], eyeball(eyes, 0xFF6A3A, 0xFF3A1E, [(0.02, 0, 1), (-0.02, 0, 1)], True, 0.8, 0.26)),
                          Layer('teeth', teeth(J, -0.099, 0.078, 5, 0.0125, (1,), h=0.0105), flat(0xE2DAB2, 0.05), k=0), Layer('hat', hat, hatp, k=0, cuts=hatc), Layer('brim', brim, hatp, k=0.01)], 0.0070, 560, uv=1.7, keep=keepface(J, 4))
    return dict(J=J, solids=[body, head, hand(J, 'L', 4, 'claw', 2.15, sk, tris=190), hand(J, 'R', 6, 'claw', 2.15, sk, tris=190)], size=512)


CAST = {'runner': runner, 'survivor': survivor, 'clerk': clerk, 'gran': gran, 'cook': cook, 'gown': gown, 'dasher': dasher, 'brute': brute}


# ---------------------------------------------------------------- making them

def build(name):
    d = CAST[name]()
    J = d['J']
    V, N, T, B0, B1, W, SC = [], [], [], [], [], [], []
    base = 0
    note = []
    for si, s in enumerate(d['solids']):
        v, t = surface(s)
        n0 = len(t)
        # outward?
        a, b, c = v[t[:, 0]], v[t[:, 1]], v[t[:, 2]]
        g = s.grad(((a + b + c) / 3).astype(F), 0.004)
        if (np.cross(b - a, c - a) * g).sum(1).mean() < 0:
            t = t[:, ::-1]
        v, t = reduce_mesh(v, t, s.tris, s.keep)
        for _ in range(2):
            v = v - s.grad(v.astype(F), 0.004) * np.clip(s.dist(v.astype(F)), -0.01, 0.01)[:, None]
        n = s.grad(v.astype(F), 0.007)
        b0, b1, w = weights(s, v, 0.05)
        V.append(v); N.append(n); B0.append(b0); B1.append(b1); W.append(w)
        T.append(np.concatenate([t + base, np.full((len(t), 1), si)], 1))
        SC.append(np.full(len(t), s.uv))
        base += len(v)
        note.append(f'{s.name} {n0}>{len(t)}')
    V, N, T, B0, B1, W, SC = (np.concatenate(q) for q in (V, N, T, B0, B1, W, SC))
    tb = B0[T[:, 0]]
    fr = limb_frames(J, tb)
    # the face gets more of the picture than the back of the head
    cen = V[T[:, :3]].mean(1)
    fc = J['face'] + v3(0, -0.02, 0.09)
    SC = SC * (1 + 0.0 * cen[:, 0])
    uv, ch, dens = unwrap(V, T[:, :3], fr, SC, d['size'])
    # painted at twice the size and halved, so that edges are smooth
    big, used = bake(d['solids'], V, N, T, uv * 2, d['size'] * 2)
    img = big.reshape(d['size'], 2, d['size'], 2, 4).mean((1, 3))
    # shining is kept off zero: a picture's colour is thrown away where it is fully see-through
    img[..., 3] = 0.15 + 0.85 * img[..., 3]
    # split the corners where the patches part
    key, out = {}, []
    idx = np.zeros((len(T), 3), int)
    for i in range(len(T)):
        for k in range(3):
            q = (int(T[i, k]), int(ch[i]))
            if q not in key:
                key[q] = len(out)
                out.append((T[i, k], uv[i, k]))
            idx[i, k] = key[q]
    vi = np.array([o[0] for o in out])
    uu = np.array([o[1] for o in out]) / d['size']
    os.makedirs(WORK, exist_ok=True)
    im = Image.fromarray((np.clip(img, 0, 1) * 255 + 0.5).astype(np.uint8), 'RGBA')
    im.save(os.path.join(WORK, name + '.png'))
    im.convert('RGB').save(os.path.join(WORK, name + '-rgb.png'))
    np.savez(os.path.join(WORK, name + '.npz'), v=V[vi], n=N[vi], uv=uu, b0=B0[vi], b1=B1[vi], w=W[vi], t=idx, piv=pivots(J), face=J['face'], hands=np.array([J['wrL'] + J['dL'] * 0.09, J['wrR'] + J['dR'] * 0.09]),
             foot=np.array([J['anL'], J['anR']]))
    return f'{name}: {len(vi)} points, {len(idx)} triangles ({", ".join(note)}), {dens:.0f} px/m, {used * 100:.0f}% of the picture used'


def pack():
    """Every mesh into one file of numbers, the pictures into another."""
    names = list(CAST)
    meta, blob = {}, b''
    pics = {}
    for n in names:
        p = os.path.join(WORK, n + '.npz')
        if not os.path.exists(p):
            continue
        z = np.load(p)
        k = len(z['v'])
        S = 8192.0
        a = np.zeros(k, dtype=[('p', '<i2', 4), ('n', 'i1', 4), ('uv', '<u2', 2), ('b', 'u1', 4)])
        a['p'][:, :3] = np.round(z['v'] * S)
        a['n'][:, :3] = np.round(z['n'] * 127)
        a['uv'] = np.round(np.clip(z['uv'], 0, 1) * 65535)
        a['b'][:, 0] = z['b0']
        a['b'][:, 1] = z['b1']
        a['b'][:, 2] = np.round(z['w'] * 255)
        t = z['t'].astype('<u2')
        # neighbours in the list are neighbours on the body: kinder to the vertex cache
        meta[n] = {'v': k, 't': len(t), 'at': len(blob), 'piv': [round(float(q), 4) for q in z['piv'].ravel()], 'face': [round(float(q), 4) for q in z['face']],
                   'hand': [round(float(q), 4) for q in z['hands'].ravel()]}
        blob += a.tobytes() + t.tobytes()
        blob += b'\0' * (-len(blob) % 4)
        im = Image.open(os.path.join(WORK, n + '.png'))
        o = io.BytesIO()
        im.save(o, 'WEBP', quality=76 if n in ('runner', 'brute') else 62, method=6, alpha_quality=60, exact=True)
        pics[n] = base64.b64encode(o.getvalue()).decode()
    os.makedirs(OUT, exist_ok=True)
    with open(os.path.join(OUT, 'texfolk.js'), 'w') as f_:
        f_.write("'use strict';\n/* Written by tools/scene/zombie/people.py: the cast's paint. Alpha, less 0.15, over 0.85: 1 plain, 0.5 takes a tint, 0 shines. */\nvar FOLK_PIC = {\n"
                 + ',\n'.join(f"  {n}: 'data:image/webp;base64,{b}'" for n, b in pics.items()) + '\n};\n')
    with open(os.path.join(OUT, 'texbody.js'), 'w') as f_:
        f_.write("'use strict';\n/* Written by tools/scene/zombie/people.py: the cast's meshes. 20 bytes a point: place (1/8192 m), facing, picture, two bones and the first one's share. */\n"
                 + 'var FOLK_MESH = ' + json.dumps(meta, separators=(',', ':')) + ";\nvar FOLK_DATA = '" + base64.b64encode(blob).decode() + "';\n")
    print('texfolk.js', os.path.getsize(os.path.join(OUT, 'texfolk.js')) // 1024, 'KB; texbody.js', os.path.getsize(os.path.join(OUT, 'texbody.js')) // 1024, 'KB')


if __name__ == '__main__':
    who = [a for a in sys.argv[1:] if a in CAST] or list(CAST)
    with Pool(min(6, len(who))) as p:
        for line in p.imap(build, who):
            print(line, flush=True)
    pack()

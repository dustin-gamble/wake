#!/usr/bin/env python3
"""ZOMBIE RUN's street, painted: python3 gen_street.py [walls|cards|ground|sky]   (none: all) -> assets/zombie/texstreet.js

walls   what buildings are made of, with their doors, windows and shopfronts. Alpha as in people.py: low where it shines.
cards   cut-outs: bare trees (grown by ../river/grow.py), yews, hedges, railings, wire, grass, signs.
ground  four greys in one: asphalt, paving, grass, and where the puddles lie.
sky     a cloudy night going all the way round, the moon, mist, smoke and sparks.
Nothing here is a photograph; every name on a sign is made up.
"""
import base64, io, json, os, sys
import numpy as np
from PIL import Image, ImageDraw, ImageFilter, ImageFont
from scipy import ndimage as nd

HERE = os.path.dirname(os.path.abspath(__file__))
OUT = os.path.normpath(os.path.join(HERE, '../../../app/src/main/assets/zombie'))
WORK = os.path.join(os.environ.get('SCENE_WORK', '/tmp/wake-scene'), 'street')
sys.path.insert(0, os.path.join(HERE, '../river'))
FONT = '/System/Library/Fonts/Supplemental/'


def hexc(h):
    return np.array([(h >> 16) & 255, (h >> 8) & 255, h & 255], np.float32) / 255


def field(h, w, seed, s, wrap=True):
    r = np.random.default_rng(seed)
    a = nd.gaussian_filter(r.normal(0, 1, (h, w)), s, mode='wrap' if wrap else 'nearest')
    a -= a.mean()
    return a / (a.std() + 1e-9)


def cloud(h, w, seed, base=40, n=5, wrap=True):
    a = sum(field(h, w, seed + i, base / 2 ** i, wrap) * 0.6 ** i for i in range(n))
    return a / a.std()


def emboss(z, k=1.0):
    """Light from up and to the left on a height map."""
    gy, gx = np.gradient(nd.gaussian_filter(z, 0.6))
    return np.clip(1 + k * (gx * 0.5 + gy * 0.9), 0.35, 1.8)


def mix(a, b, t):
    return a + (b - a) * np.clip(t, 0, 1)[..., None]


# ---------------------------------------------------------------- walls

def brick(N=256, col=0x8A4B38, mortar=0x8C857A, seed=1, bw=32, bh=11, paint=None):
    r = np.random.default_rng(seed)
    y, x = np.mgrid[0:N, 0:N]
    row = y // bh
    xs = x + (row % 2) * bw // 2 + (field(N, N, seed + 3, 9) * 0.5)
    c = (xs // bw).astype(int) % 64
    var = r.normal(0, 1, (64, 64))
    v = var[row % 64, c]
    hue = r.random((64, 64))[row % 64, c]
    e = np.minimum(np.minimum(xs % bw, bw - xs % bw), np.minimum(y % bh, bh - y % bh) * 1.0)
    e = e + field(N, N, seed + 5, 1.5) * 0.35
    face = np.clip((e - 0.9) / 1.0, 0, 1)
    base = hexc(col) * (1 + 0.13 * v[..., None])
    base = np.where((hue > 0.86)[..., None], base * np.array([0.62, 0.66, 0.72]), base)
    base = np.where((hue < 0.10)[..., None], base * np.array([1.18, 1.12, 1.0]), base)
    o = mix(np.broadcast_to(hexc(mortar), (N, N, 3)) * 0.8, base, face)
    o = o * emboss(nd.gaussian_filter(face, 0.8) * 1.6 + field(N, N, seed + 7, 1.2) * 0.16, 0.7)[..., None]
    if paint is not None:
        t = np.clip(0.9 + 0.8 * cloud(N, N, seed + 9, 30), 0, 1) * (0.6 + 0.4 * face)
        o = mix(o, hexc(paint) * emboss(face * 1.2, 0.5)[..., None], t)
    return o * (1 + 0.07 * cloud(N, N, seed + 11, 50))[..., None]


def render_(N=256, col=0xB9AE98, seed=2):
    """Old plaster: patched, stained, and off in places."""
    o = np.broadcast_to(hexc(col), (N, N, 3)) * (1 + 0.05 * cloud(N, N, seed, 40) + 0.035 * field(N, N, seed + 1, 1))[..., None]
    o = o * emboss(field(N, N, seed + 2, 2.2) * 0.45, 0.55)[..., None]
    off = np.clip((cloud(N, N, seed + 4, 34) - 1.45) * 5, 0, 1)
    o = mix(o, brick(N, 0x7E5140, 0x7C766A, seed + 6), off)
    edge = np.clip(1 - np.abs(cloud(N, N, seed + 4, 34) - 1.42) * 9, 0, 1)
    o = o * (1 - 0.35 * edge)[..., None]
    crack = np.abs(cloud(N, N, seed + 8, 24, 6))
    return o * (1 - 0.45 * np.clip(1 - crack * 26, 0, 1))[..., None]


def boards(N=256, col=0x7C8A8C, seed=3, bh=21, up=False):
    y, x = np.mgrid[0:N, 0:N].astype(np.float32)
    if up:
        x, y = y, x
    k = (y // bh).astype(int)
    f = (y % bh) / bh
    r = np.random.default_rng(seed)
    v = r.normal(0, 1, 64)[k % 64]
    grain = nd.gaussian_filter(r.normal(0, 1, (N, N)), (0.7, 14) if not up else (14, 0.7), mode='wrap')
    grain /= grain.std()
    o = hexc(col) * (1 + 0.08 * v + 0.07 * grain)[..., None]
    o = o * np.clip(0.62 + 0.55 * f ** 0.35 + (f > 0.94) * -0.5, 0.2, 1.25)[..., None]
    peel = np.clip((cloud(N, N, seed + 5, 18) + 0.5 * grain - 1.35) * 4, 0, 1)
    return mix(o, hexc(0x6A5A48) * (0.8 + 0.2 * grain)[..., None], peel)


def stone(N=256, col=0x868478, seed=4):
    r = np.random.default_rng(seed)
    pts = []
    y = 0
    rows = [38, 30, 44, 34, 40, 28, 42]
    lab = np.zeros((N, N), int)
    n = 0
    e = np.zeros((N, N), np.float32)
    wob = field(N, N, seed + 1, 7) * 1.6
    yy, xx = np.mgrid[0:N, 0:N]
    for h in rows:
        x = int(r.integers(-30, 0))
        while x < N:
            w = int(r.integers(34, 78))
            m = (yy + wob >= y) & (yy + wob < y + h) & (xx + wob >= x) & (xx + wob < x + w)
            lab[m] = n
            e[m] = np.minimum(np.minimum(xx + wob - x, x + w - xx - wob), np.minimum(yy + wob - y, y + h - yy - wob))[m]
            n += 1
            x += w
        y += h
    v = r.normal(0, 1, n + 1)[lab]
    g = r.random(n + 1)[lab]
    o = hexc(col) * (1 + 0.14 * v)[..., None] * np.where((g > 0.6)[..., None], np.array([1.05, 1.0, 0.9]), 1)
    face = np.clip(e / 5, 0, 1)
    o = o * emboss(np.sqrt(face) * 3.5 + cloud(N, N, seed + 3, 8) * 0.7, 0.5)[..., None]
    o = mix(o * 0.42, o, np.clip(e / 2.2, 0, 1))
    return mix(o, hexc(0x55663A), np.clip((cloud(N, N, seed + 8, 16) - 1.0) * 1.2, 0, 0.7))


def tin(N=256, col=0x6E7E82, seed=5):
    x = np.mgrid[0:N, 0:N][1].astype(np.float32)
    w = np.sin(x * 2 * np.pi / 12.8)
    o = np.broadcast_to(hexc(col), (N, N, 3)) * (0.86 + 0.30 * w + 0.10 * np.sin(x * 2 * np.pi / 256 * 3))[..., None]
    r = np.random.default_rng(seed)
    run = nd.gaussian_filter(r.normal(0, 1, (N, N)), (26, 1.4), mode='wrap')
    rust = np.clip((cloud(N, N, seed + 2, 30) + run / run.std() * 0.7 - 0.75) * 1.4, 0, 1)
    o = mix(o, hexc(0x7A4426) * (0.8 + 0.3 * w)[..., None], rust)
    for y in (6, 134):
        o[y:y + 3] *= 0.45
        o[y + 3:y + 5] *= 1.2
    return o


def concrete(N=256, col=0x8B8B88, seed=6):
    o = np.broadcast_to(hexc(col), (N, N, 3)) * (1 + 0.06 * cloud(N, N, seed, 50) + 0.03 * field(N, N, seed + 1, 0.8))[..., None]
    r = np.random.default_rng(seed)
    run = nd.gaussian_filter(r.normal(0, 1, (N, N)), (40, 2.5), mode='wrap')
    o = o * (1 - 0.24 * np.clip(run / run.std() - 0.4, 0, 1.5))[..., None]
    for k in (0, 128):
        o[k:k + 3] *= 0.5
        o[:, k:k + 2] *= 0.62
        for q in (32, 96, 160, 224):
            for d in (30, 98):
                o[k + d - 1:k + d + 2, q - 1:q + 2] *= 0.5
    return o


def slates(N=256, col=0x4C5562, seed=7, tw=22, th=21, round_=False):
    y, x = np.mgrid[0:N, 0:N].astype(np.float32)
    row = (y // th).astype(int)
    xs = x + (row % 2) * tw / 2
    c = (xs // tw).astype(int)
    r = np.random.default_rng(seed)
    v = r.normal(0, 1, (64, 64))[row % 64, c % 64]
    fx = (xs % tw) / tw - 0.5
    fy = (y % th) / th
    o = hexc(col) * (1 + 0.16 * v)[..., None]
    if round_:
        o = o * (0.66 + 0.5 * np.cos(fx * np.pi))[..., None]
    o = o * (0.55 + 0.6 * fy ** 0.4)[..., None]
    o = o * np.where((np.abs(fx) > 0.46) | (fy > 0.93), 0.5, 1)[..., None]
    moss = np.clip((cloud(N, N, seed + 4, 24) - 1.0) * 1.3, 0, 0.75)
    return mix(o, hexc(0x4E5F34) * (0.7 + 0.4 * fy)[..., None], moss)


def rect(d, xy, c):
    d.rectangle(xy, fill=tuple(int(v * 255) for v in c))


def window(w=128, h=192, lit=0.0, seed=1, frame=0xCFCBBE, kind='sash', wall=None):
    """One window in 4x, halved twice: panes, bars, sill, and what is behind the glass."""
    S = 3
    W, H = w * S, h * S
    r = np.random.default_rng(seed)
    y, x = np.mgrid[0:H, 0:W].astype(np.float32)
    gx0, gx1, gy0, gy1 = 0.13 * W, 0.87 * W, 0.09 * H, 0.86 * H
    u = (x - gx0) / (gx1 - gx0)
    v = (y - gy0) / (gy1 - gy0)
    glow = np.zeros((H, W), np.float32)
    if lit > 0:
        # a room: a lamp somewhere in it, a back wall, curtains drawn part way
        lx, ly = r.uniform(0.3, 0.7), r.uniform(0.25, 0.5)
        d = np.hypot((u - lx) * 1.0, (v - ly) * 1.3)
        room = hexc(0xFFC876) * (0.50 + 0.75 * np.exp(-(d / 0.42) ** 2))[..., None]
        room = mix(room, np.broadcast_to(hexc(0x9A5A2A), room.shape), np.clip((v - 0.80) * 6, 0, 1))
        if seed % 3 == 0:                                            # a pot plant on the sill
            for i in range(9):
                a = -np.pi / 2 + (i - 4) * 0.26
                for t in np.linspace(0, 1, 40):
                    px, py = 0.30 + 0.24 * t * np.cos(a) * 1.1, 0.86 + 0.36 * t * np.sin(a) + 0.12 * t * t
                    m = np.hypot((u - px) * 1.0, (v - py) * 1.4) < 0.022 * (1.2 - t)
                    room[m] = hexc(0x2C2A14)
            m = (np.abs(u - 0.30) < 0.075 - (v - 0.86) * 0.12) & (v > 0.86)
            room[m] = hexc(0x4A2414)
        elif seed % 3 == 1:                                          # somebody looking out
            m = (np.hypot((u - 0.62) / 0.095, (v - 0.55) / 0.095) < 1) | ((np.abs(u - 0.62) < 0.17 - 0.10 * np.exp(-(v - 0.66) * 14)) & (v > 0.655))
            room[nd.binary_dilation(m, iterations=1)] = hexc(0x5A3014)
        cur = 0.20 + 0.05 * np.sin(v * 5) + 0.03 * np.sin(v * 17)
        cm = (u < cur) | (u > 1 - cur)
        fold = 0.72 + 0.28 * np.sin(np.minimum(u, 1 - u) * 150 + v * 3)
        cc = hexc([0xD0603A, 0xE0A050, 0xB8B070, 0xC87858][seed % 4])
        room[cm] = (cc * fold[..., None] * (0.55 + 0.35 * np.exp(-(d / 0.6) ** 2))[..., None])[cm]
        g = room
        glow[:] = lit
    else:
        # dark glass: the night sky in it, a blind half down
        g = mix(np.broadcast_to(hexc(0x141C2B), (H, W, 3)), np.broadcast_to(hexc(0x4E6484), (H, W, 3)), np.clip(0.9 - (u + v) * 0.75 + 0.18 * np.sin((u * 1.3 - v) * 9), 0, 1))
        if seed % 2:
            bl = v < 0.40
            g = np.where(bl[..., None], hexc(0x6A6658) * (0.62 + 0.12 * np.sin(v * 150))[..., None], g)
        if seed % 5 == 2:                                            # broken
            a = np.arctan2(v - 0.42, u - 0.36)
            rr = np.hypot(u - 0.36, v - 0.42)
            hole = rr < 0.17 + 0.07 * np.sin(a * 7) + 0.05 * np.sin(a * 13 + 1)
            g = np.where(hole[..., None], hexc(0x05070B), g)
            g = np.where(((np.abs(np.sin(a * 4.5 + 0.5)) < 0.035) & ~hole & (rr < 0.6))[..., None], hexc(0x9FB4D0), g)
    im = np.zeros((H, W, 3), np.float32) if wall is None else np.asarray(Image.fromarray((np.clip(wall, 0, 1) * 255).astype(np.uint8)).resize((W, H), Image.BICUBIC), np.float32) / 255
    # the reveal, the frame and the bars
    fr = hexc(frame)
    inr = (u > 0) & (u < 1) & (v > 0) & (v < 1)
    sur = (x > 0.06 * W) & (x < 0.94 * W) & (y > 0.030 * H) & (y < 0.90 * H)
    im = np.where(sur[..., None], fr * (0.62 + 0.30 * np.clip(1 - v, 0, 1))[..., None], im)
    lint = (x > 0.02 * W) & (x < 0.98 * W) & (y > 0.0 * H) & (y < 0.045 * H)
    im = np.where(lint[..., None], fr * 0.78, im)
    im = np.where(inr[..., None], g, im)
    al = np.where(inr, 1 - glow, 1)
    bars = np.zeros_like(inr)
    t = 0.022
    if kind == 'sash':
        bars = (np.abs(u - 0.5) < t) | (np.abs(v - 0.5) < 0.022) | (np.abs(v - 0.25) < 0.010) | (np.abs(v - 0.75) < 0.010)
    elif kind == 'cross':
        bars = (np.abs(u - 0.5) < t) | (np.abs(v - 0.36) < 0.02)
    elif kind == 'cottage':
        bars = (np.abs(u - 0.5) < t) | (np.abs((u * 4) % 1 - 0.0) < 0.05) | (np.abs((v * 5) % 1) < 0.045)
    elif kind == 'flat':
        bars = (np.abs(u - 0.36) < t) | ((np.abs(v - 0.30) < 0.016) & (u < 0.36))
    bars |= (np.minimum(u, 1 - u) < 0.045) | (np.minimum(v, 1 - v) < 0.028)
    bars &= inr
    im = np.where(bars[..., None], fr * (0.88 if lit <= 0 else 0.42), im)
    al = np.where(bars, 1, al)
    # the shade under the top of the opening, and the sill
    im = im * np.where(inr & (v < 0.10) & (lit <= 0), 0.45, 1)[..., None]
    sill = (x > 0.03 * W) & (x < 0.97 * W) & (y > 0.880 * H) & (y < 0.935 * H)
    im = np.where(sill[..., None], fr * np.where(y < 0.895 * H, 1.12, 0.70)[..., None], im)
    sh = (x > 0.05 * W) & (x < 0.95 * W) & (y >= 0.935 * H)
    im = np.where(sh[..., None], im * 0.55, im)
    return down(np.dstack([im, al]), S)


def down(a, S):
    h, w = a.shape[0] // S, a.shape[1] // S
    return a[:h * S, :w * S].reshape(h, S, w, S, -1).mean((1, 3))


def boarded(w=128, h=192, wall=None, seed=8):
    o = window(w, h, 0, 5, 0x9A9484, 'sash', wall)
    im = Image.fromarray((np.clip(o[..., :3], 0, 1) * 255).astype(np.uint8)).resize((w * 3, h * 3))
    r = np.random.default_rng(seed)
    for i, y in enumerate((0.16, 0.34, 0.53, 0.72)):
        pl = Image.new('RGBA', (int(w * 3 * 0.92), int(h * 3 * 0.13)))
        n = np.asarray(pl).shape
        g = nd.gaussian_filter(r.normal(0, 1, n[:2]), (0.8, 18))
        g = g / g.std()
        c = hexc(0x8A6C48) * (0.85 + 0.12 * g + 0.10 * r.normal())[..., None]
        c[:3] *= 1.3
        c[-5:] *= 0.45
        for q in (14, n[1] - 16):
            c[n[0] // 2 - 4:n[0] // 2 + 3, q - 3:q + 4] *= 0.35
        pl = Image.fromarray((np.dstack([np.clip(c, 0, 1), np.ones(n[:2])]) * 255).astype(np.uint8), 'RGBA').rotate(r.uniform(-9, 9), expand=True, resample=Image.BICUBIC)
        im.paste(pl, (int(w * 3 * 0.02 + r.uniform(-4, 6)), int(h * 3 * y)), pl)
    a = np.asarray(im.resize((w, h), Image.LANCZOS), np.float32) / 255
    return np.dstack([a, np.ones((h, w))])


def door(w=128, h=256, col=0x3F6B58, seed=1, wall=None, light=1.0):
    S = 3
    W, H = w * S, h * S
    y, x = np.mgrid[0:H, 0:W].astype(np.float32)
    u, v = x / W, y / H
    im = np.asarray(Image.fromarray((np.clip(wall, 0, 1) * 255).astype(np.uint8)).resize((W, H), Image.BICUBIC), np.float32) / 255
    al = np.ones((H, W), np.float32)
    fr = hexc(0xC9C4B4)
    sur = (u > 0.10) & (u < 0.90) & (v > 0.06)
    im = np.where(sur[..., None], fr * 0.72, im)
    top = (u > 0.05) & (u < 0.95) & (v > 0.03) & (v < 0.08)
    im = np.where(top[..., None], fr * 0.95, im)
    fan = (u > 0.18) & (u < 0.82) & (v > 0.10) & (v < 0.20)
    im = np.where(fan[..., None], hexc(0xFFC46A) if light > 0 else hexc(0x1A2233), im)
    al = np.where(fan, 1 - light, al)
    spoke = fan & ((np.abs(u - 0.5) < 0.012) | (np.abs(u - 0.34) < 0.012) | (np.abs(u - 0.66) < 0.012))
    im = np.where(spoke[..., None], fr * 0.4, im)
    al = np.where(spoke, 1, al)
    leaf = (u > 0.18) & (u < 0.82) & (v > 0.225) & (v < 0.965)
    g = field(H, W, seed + 3, 2.0, False)
    c = hexc(col) * (1 + 0.05 * g)[..., None]
    lu, lv = (u - 0.18) / 0.64, (v - 0.225) / 0.74
    for a, b, p, q in ((0.12, 0.44, 0.06, 0.40), (0.56, 0.88, 0.06, 0.40), (0.12, 0.44, 0.50, 0.92), (0.56, 0.88, 0.50, 0.92)):
        m = (lu > a) & (lu < b) & (lv > p) & (lv < q)
        e = np.minimum(np.minimum(lu - a, b - lu) * 0.64 * W, np.minimum(lv - p, q - lv) * 0.74 * H)
        c = np.where((m & (e < 5))[..., None], c * np.where((lu - a < b - lu) & (lv - p < q - lv), 0.5, 1.35)[..., None], np.where(m[..., None], c * 0.86, c))
    im = np.where(leaf[..., None], c, im)
    k = np.hypot((u - 0.755) * W, (v - 0.60) * H) < 8
    im = np.where(k[..., None], hexc(0xE0B860), im)
    lb = leaf & (np.abs(v - 0.585) < 0.011) & (np.abs(u - 0.5) < 0.11)
    im = np.where(lb[..., None], hexc(0xC9A050), im)
    st = v > 0.965
    im = np.where(st[..., None], hexc(0x9A978C) * np.where(v < 0.972, 1.2, 0.75)[..., None], im)
    return down(np.dstack([im, al]), S)


def font(name, size, index=0):
    for n in (name, 'Arial Bold.ttf'):
        try:
            return ImageFont.truetype(FONT + n, size, index=index)
        except OSError:
            pass
    return ImageFont.load_default()


def shop(w=256, h=256, name='KETTLE & CRUMB', col=0x7A2E2A, wall=None, lit=True, seed=1):
    S = 3
    W, H = w * S, h * S
    y, x = np.mgrid[0:H, 0:W].astype(np.float32)
    u, v = x / W, y / H
    im = np.broadcast_to(hexc(col) * 0.75, (H, W, 3)) * (1 + 0.05 * field(H, W, seed, 3, False))[..., None]
    al = np.ones((H, W), np.float32)
    glass = (u > 0.06) & (u < 0.66) & (v > 0.30) & (v < 0.80)
    dr = (u > 0.72) & (u < 0.94) & (v > 0.27) & (v < 0.97)
    dg = (u > 0.76) & (u < 0.90) & (v > 0.31) & (v < 0.72)
    im = np.where(dr[..., None], hexc(col) * 1.15, im)
    if lit:
        g = hexc(0xFFD084) * (0.55 + 0.6 * np.exp(-((u - 0.36) / 0.3) ** 2 - ((v - 0.38) / 0.26) ** 2))[..., None]
        # shelves of jars, and a counter
        for yy in (0.48, 0.60):
            g = np.where((np.abs(v - yy) < 0.008)[..., None], hexc(0x5A3014), g)
            for i in range(12):
                cx = 0.10 + i * 0.047
                hh = 0.045 + 0.03 * ((i * 7 + seed) % 5) / 5
                m = (np.abs(u - cx) < 0.015) & (v < yy) & (v > yy - hh)
                g = np.where(m[..., None], hexc([0x8A3A1E, 0x5E6A2A, 0xB87A2A, 0x3E4A5A, 0x9A5A3A][(i * 3 + seed) % 5]) * 0.9, g)
        g = np.where((v > 0.70)[..., None], hexc(0x6A3A1A), g)
        im = np.where((glass | dg)[..., None], g, im)
        al = np.where(glass | dg, 0.05, al)
    else:
        sl = 0.55 + 0.30 * np.abs(np.sin(v * 95))
        im = np.where((glass | dg)[..., None], hexc(0x767C80) * sl[..., None], im)
        t = (cloud(H, W, seed + 4, 60, 4, False) > 1.0) & glass
        im = np.where(t[..., None], im * np.array([0.5, 0.85, 0.7]), im)
    bars = glass & ((np.abs((u - 0.06) % 0.20) < 0.006) | (np.abs(v - 0.37) < 0.006))
    im = np.where(bars[..., None], hexc(col) * 0.5, im)
    al = np.where(bars, 1, al)
    base = (v > 0.82) & (u < 0.70)
    im = np.where((base & (np.abs((u - 0.06) % 0.15 - 0.075) < 0.062) & (v > 0.84) & (v < 0.95))[..., None], hexc(col) * 0.55, im)
    # awning
    aw = (v > 0.17) & (v < 0.285 + 0.018 * np.abs(np.sin(u * np.pi * 11)))
    st = np.floor(u * 11) % 2
    im = np.where(aw[..., None], np.where((st > 0)[..., None], hexc(0xE8E0CC), hexc(col) * 1.4) * (0.6 + (v - 0.17) * 3.2)[..., None], im)
    pic = Image.fromarray((np.clip(im, 0, 1) * 255).astype(np.uint8))
    d = ImageDraw.Draw(pic)
    d.rectangle((int(0.03 * W), int(0.035 * H), int(0.97 * W), int(0.155 * H)), fill=tuple(int(q * 255) for q in hexc(col) * 0.42))
    f = font('Georgia Bold.ttf', int(0.085 * H))
    b = d.textbbox((0, 0), name, font=f)
    while b[2] - b[0] > 0.88 * W:
        f = font('Georgia Bold.ttf', f.size - 2)
        b = d.textbbox((0, 0), name, font=f)
    d.text((W / 2 - (b[0] + b[2]) / 2, 0.095 * H - (b[1] + b[3]) / 2), name, font=f, fill=(238, 214, 150))
    im = np.asarray(pic, np.float32) / 255
    im = np.where((v > 0.975)[..., None], hexc(0x77756C), im)
    return down(np.dstack([im, al]), S)


def arched(w=128, h=256, wall=None, lit=0.9, glass=True):
    S = 3
    W, H = w * S, h * S
    y, x = np.mgrid[0:H, 0:W].astype(np.float32)
    u, v = (x / W - 0.5), y / H
    im = np.asarray(Image.fromarray((np.clip(wall, 0, 1) * 255).astype(np.uint8)).resize((W, H), Image.BICUBIC), np.float32) / 255
    al = np.ones((H, W), np.float32)

    def arch(r):
        top = 0.36
        return ((np.abs(u) < r) & (v > top) & (v < 0.90 + (r - 0.3) * 0.3)) | ((np.hypot((np.abs(u) + r * 0.55) / 1.55, (v - top) * 0.5 * 1.06) < r) & (v <= top))
    out, inn = arch(0.40), arch(0.30)
    im = np.where(out[..., None], hexc(0xA8A294) * (0.65 + 0.4 * (1 - v))[..., None], im)
    if glass:
        k = (np.floor(u * 11) + np.floor(v * 15)).astype(int)
        cs = np.array([hexc(c) for c in (0xE8963A, 0xC8442E, 0x3E7AB0, 0xE8C860, 0x4E8A5A, 0xB0508A, 0xF0D8A0)])
        c = cs[(k * 5 + np.floor(v * 15).astype(int) * 3) % 7]
        lead = (np.abs((u * 11) % 1 - 0.0) < 0.10) | (np.abs((v * 15) % 1) < 0.08) | (np.abs(u) < 0.018)
        c = np.where(lead[..., None], hexc(0x0C0A0A), c)
        im = np.where(inn[..., None], c, im)
        al = np.where(inn & ~lead, 1 - lit, al)
    else:
        im = np.where(inn[..., None], hexc(0x5A3A22) * (0.8 + 0.15 * np.sin(u * 160))[..., None], im)
        im = np.where((inn & (np.abs(u) < 0.008))[..., None], 0.05, im)
        for q in (0.45, 0.72):
            im = np.where((inn & (np.abs(v - q) < 0.012))[..., None], hexc(0x22201E), im)
    return down(np.dstack([im, al]), S)


def rolling(w=256, h=256, col=0x5A6A74, num='7'):
    """A warehouse door: slats, rust, a number."""
    y, x = np.mgrid[0:h, 0:w].astype(np.float32)
    im = np.broadcast_to(hexc(col), (h, w, 3)) * (0.62 + 0.42 * ((y % 11) / 11))[..., None]
    im = mix(im, hexc(0x6E3E22), np.clip((cloud(h, w, 31, 26) - 0.8 + (y / h - 0.5)) * 1.2, 0, 0.85))
    e = np.minimum(np.minimum(x, w - 1 - x), y)
    im = np.where((e < 12)[..., None], hexc(0xD8A828) * np.where(((x + y) // 14 % 2) > 0, 1, 0.12)[..., None], im)
    pic = Image.fromarray((np.clip(im, 0, 1) * 255).astype(np.uint8))
    f = font('DIN Condensed Bold.ttf', 150)
    ImageDraw.Draw(pic).text((w / 2 - 34, 50), num, font=f, fill=(216, 220, 214))
    im = np.asarray(pic, np.float32) / 255
    im = mix(im, hexc(0x5A5048), np.clip((cloud(h, w, 35, 8) - 0.9) * 1.6, 0, 0.8))
    return np.dstack([im, np.ones((h, w))])


CELLS = {}


def walls():
    A = 1024
    at = np.zeros((A, A, 4), np.float32)
    at[..., 3] = 1

    def put(name, x, y, im, m=None):
        h, w = im.shape[:2]
        at[y:y + h, x:x + w, :im.shape[2]] = im
        CELLS[name] = [x, y, w, h]
    b1 = brick(seed=1)
    b2 = brick(col=0x6E5A50, seed=21, paint=0x9FA79A)
    rn = render_(seed=2)
    bd = boards(seed=3)
    st = stone(seed=4)
    put('brick', 0, 0, b1)
    put('plaster', 256, 0, rn)
    put('boards', 512, 0, bd)
    put('stone', 768, 0, st)
    put('tin', 0, 256, tin())
    put('concrete', 256, 256, concrete())
    put('slate', 512, 256, slates())
    put('tile', 768, 256, slates(col=0x8A4A34, seed=17, tw=26, th=24, round_=True))
    put('doorA', 0, 512, door(col=0x2F6B58, wall=rn[:, :128]))
    put('doorB', 128, 512, door(col=0x9A3428, seed=5, wall=b1[:, :128]))
    put('doorC', 256, 512, door(col=0x3E4E7A, seed=9, wall=bd[:, :128], light=0))
    put('chapel', 384, 512, arched(wall=st[:, :128]))
    put('shopA', 512, 512, shop(name='KETTLE & CRUMB', col=0x2E5A4E))
    put('shopB', 768, 512, shop(name='BOLT & SON', col=0x7A3A2A, lit=False, seed=4))
    k = {'winA': (0.95, 3, 'sash', b1), 'winB': (0.95, 4, 'sash', b1), 'winC': (0.0, 2, 'sash', b1), 'winD': (0.0, 5, 'sash', rn), 'winE': (0.92, 6, 'cottage', rn), 'winF': (0.0, 8, 'cross', rn)}
    for i, (n, (lit, sd, kd, wl)) in enumerate(k.items()):
        put(n, i * 128, 768, window(lit=lit, seed=sd, kind=kd, wall=wl[32:224, 64:192]))
    put('winG', 768, 768, boarded(wall=bd[32:224, 64:192]))
    put('gate', 896, 768, arched(128, 192, st[:192, 128:], glass=False))
    # the odds and ends: planks, iron, car paint, glass, rust, white, red, a warm lamp
    pl = boards(256, 0x8A6A44, 41, 32)
    put('plank', 0, 960, pl[:64, :256])
    ir = np.broadcast_to(hexc(0x23272C), (64, 128, 3)) * (1 + 0.10 * field(64, 128, 43, 1.2))[..., None]
    put('iron', 256, 960, ir)
    cp = np.broadcast_to(hexc(0xC8C8C8), (64, 128, 3)) * (1 + 0.05 * cloud(64, 128, 44, 14))[..., None]
    cp = mix(cp, np.broadcast_to(hexc(0x8A5030), cp.shape), np.clip((cloud(64, 128, 46, 10) - 1.1) * 2, 0, 0.9))
    put('paint', 384, 960, cp)
    y, x = np.mgrid[0:64, 0:64]
    gl = mix(np.broadcast_to(hexc(0x0C121C), (64, 64, 3)), np.broadcast_to(hexc(0x5A7090), (64, 64, 3)), np.clip(0.75 - (x + y) / 90, 0, 1))
    put('glass', 512, 960, gl)
    put('white', 576, 960, np.ones((64, 64, 3), np.float32) * 0.92)
    lam = np.ones((64, 64, 4), np.float32)
    lam[..., :3] = hexc(0xFFD89A)
    lam[..., 3] = 0
    put('lamp', 640, 960, lam)
    red = lam.copy()
    red[..., :3] = hexc(0xFF3A26)
    put('redlamp', 704, 960, red)
    y, x = np.mgrid[0:64, 0:128]
    hz = np.where((((x + y) // 16) % 2 > 0)[..., None], hexc(0xE8B828), hexc(0x1A1A1A)) * (1 + 0.08 * cloud(64, 128, 47, 8))[..., None]
    put('hazard', 768, 960, hz)
    # a tyre and a wheel
    rr = np.hypot(np.mgrid[0:64, 0:64][1] - 31.5, np.mgrid[0:64, 0:64][0] - 31.5)
    wh = np.where((rr < 17)[..., None], hexc(0x9AA0A6) * (0.7 + 0.3 * np.cos(np.arctan2(y[:, :64] - 31.5, x[:, :64] - 31.5) * 5))[..., None], hexc(0x17181A))
    put('wheel', 896, 960, wh)
    put('bark', 960, 960, (hexc(0x4A3E34) * (1 + 0.22 * nd.gaussian_filter(np.random.default_rng(3).normal(0, 1, (64, 64)), (7, 1)) * 6)[..., None]))
    at[..., 3] = 0.15 + 0.85 * at[..., 3]
    return save('WALLS', at, 74)


# ---------------------------------------------------------------- cut-outs

def cards():
    import grow
    W, H = 1024, 512
    at = np.zeros((H, W, 4), np.float32)
    cells = {}

    def put(name, x, y, im, wide, tall):
        h, w = im.shape[:2]
        at[y:y + h, x:x + w] = im
        cells[name] = [x, y, w, h, wide, tall]
    grow.L = np.array([0.45, 0.62, 0.64])
    grow.L /= np.linalg.norm(grow.L)
    trees = [('bareA', 0, 0, 230, 300, 9.0, dict(H=8.6, W=6.4, up=0.42, split=3, spread=0.78, fork=0.24, lean=0.05, depth=7)),
             ('bareB', 230, 0, 200, 300, 8.6, dict(H=8.2, W=5.2, up=0.50, split=3, spread=0.66, fork=0.30, lean=-0.10, depth=7)),
             ('bareC', 430, 0, 180, 300, 9.6, dict(H=9.2, W=4.8, up=0.60, split=2, spread=0.60, fork=0.34, lean=0.16, depth=8))]
    for i, (n, x, y, w, h, tall, kw) in enumerate(trees):
        k = dict(kw)
        cl = grow.bare(60 + i * 7, k.pop('H'), k.pop('W'), bark=(0.40, 0.37, 0.36), tips=(0.50, 0.46, 0.44), snow=0.0, **k)
        # drawn wide and squeezed into its cell, or the longest twigs are cut off in a straight line
        ww = int(w * 1.42)
        im = np.clip(grow.render(cl, ww, h, tall / (h - 4), amb=(0.30, 0.33, 0.40), sun=(1.25, 1.25, 1.30)), 0, 1)
        im[..., :3] *= im[..., 3:]
        im = np.dstack([np.asarray(Image.fromarray(im[..., j].astype(np.float32)).resize((w, h), Image.BOX), np.float32) for j in range(4)])
        im[..., :3] /= np.maximum(im[..., 3:], 0.02)
        im[:, :2] = 0
        im[:, -2:] = 0
        put(n, x, y, grow.bleed(np.clip(im, 0, 1)), ww * tall / (h - 4), tall)
    for n, x, w, h, tall, R, sd in (('yewA', 610, 120, 300, 8.4, 1.45, 5), ('yewB', 730, 90, 300, 8.0, 1.0, 9)):
        cl = grow.conifer(sd, tall - 0.4, R, 0.2, 60, (0.30, 0.37, 0.30), (0.34, 0.28, 0.24), droop=(-0.2, 0.2), pw=0.55, dens=90)
        im = grow.render(cl, w, h, tall / (h - 4), amb=(0.30, 0.34, 0.38), sun=(1.2, 1.25, 1.25))
        put(n, x, 0, grow.bleed(np.clip(im, 0, 1)), w * tall / (h - 4), tall)
    # fences and railings, drawn large and brought down
    S = 4

    def canvas(w, h):
        im = Image.new('RGBA', (w * S, h * S), (0, 0, 0, 0))
        return im, ImageDraw.Draw(im)

    def done(im, w, h, seed=3, amt=0.12):
        a = np.asarray(im.resize((w, h), Image.LANCZOS), np.float32) / 255
        a[..., :3] = np.where(a[..., 3:] > 0.02, a[..., :3] / np.maximum(a[..., 3:], 0.05) if False else a[..., :3], 0)
        a[..., :3] *= (1 + amt * cloud(h, w, seed, 10, 3, False))[..., None]
        a = np.clip(a, 0, 1)
        return grow.bleed(a)
    # iron railings: 3 m of them, spear-topped
    w, h = 204, 110
    im, d = canvas(w, h)
    c, hi = (58, 63, 72, 255), (124, 138, 160, 255)
    for y in (0.24, 0.86):
        d.rectangle((0, y * h * S, w * S, y * h * S + 3.4 * S), fill=c)
        d.rectangle((0, y * h * S, w * S, y * h * S + 1.0 * S), fill=hi)
    for i in range(17):
        x = (i + 0.5) * w * S / 17
        r = 1.5 * S if i % 8 else 3.2 * S
        t = 0.09 if i % 8 else 0.02
        d.rectangle((x - r, t * h * S + 6 * S, x + r, h * S), fill=c)
        d.rectangle((x - r, t * h * S + 6 * S, x - r + 0.8 * S, h * S), fill=hi)
        d.polygon([(x - 3.0 * S, t * h * S + 7 * S), (x, t * h * S - 1 * S), (x + 3.0 * S, t * h * S + 7 * S), (x, t * h * S + 11 * S)], fill=c)
    put('railing', 820, 0, done(im, w, h), 3.0, 1.55)
    # pickets, two missing
    w, h = 204, 80
    im, d = canvas(w, h)
    for y in (0.36, 0.74):
        d.rectangle((0, y * h * S, w * S, y * h * S + 6 * S), fill=(120, 118, 108, 255))
    r = np.random.default_rng(4)
    for i in range(14):
        if i in (5, 11):
            continue
        x = (i + 0.5) * w * S / 14
        t = r.uniform(0.02, 0.10) * h * S
        sl = r.uniform(-1.6, 1.6) * S
        g = int(r.integers(168, 206))
        d.polygon([(x - 5 * S + sl, t + 7 * S), (x + sl, t), (x + 5 * S + sl, t + 7 * S), (x + 5 * S, h * S), (x - 5 * S, h * S)], fill=(g, g - 3, g - 14, 255))
        d.line([(x + 5 * S + sl, t + 7 * S), (x + 5 * S, h * S)], fill=(70, 70, 66, 255), width=S)
    put('picket', 820, 110, done(im, w, h), 3.0, 1.15)
    # chain link: a net with posts
    w, h = 204, 110
    im, d = canvas(w, h)
    q = 13 * S
    for k in range(-20, 40):
        d.line([(k * q, 0), (k * q + h * S, h * S)], fill=(150, 160, 170, 190), width=int(1.5 * S))
        d.line([(k * q, h * S), (k * q + h * S, 0)], fill=(110, 120, 130, 190), width=int(1.5 * S))
    d.rectangle((0, 0, w * S, 3 * S), fill=(150, 160, 170, 255))
    for x in (0, w * S - 6 * S):
        d.rectangle((x, 0, x + 6 * S, h * S), fill=(130, 140, 150, 255))
    put('link', 820, 190, done(im, w, h), 3.2, 1.8)
    # a hedge, grown
    def hedge(w, h, seed):
        y, x = np.mgrid[0:h, 0:w].astype(np.float32)
        top = 0.16 + 0.07 * field(1, w, seed, 9)[0] * 0.8
        n = cloud(h, w, seed + 1, 7, 4)
        leaf = field(h, w, seed + 2, 1.1)
        a = np.clip((y / h - top[None, :] + 0.05 * n) * 18, 0, 1)
        lum = np.clip(0.42 + 0.20 * leaf + 0.18 * n - 0.32 * (y / h), 0.05, 1)
        c = np.stack([lum * 0.62, lum * 0.80, lum * 0.52], -1)
        a = np.where((a > 0.5) & (leaf < -1.7), 0, a)
        return np.dstack([c, a])
    put('hedge', 0, 300, grow.bleed(np.clip(hedge(256, 90, 71), 0, 1)), 3.8, 1.34)
    put('shrub', 256, 300, grow.bleed(np.clip(hedge(128, 90, 75) * np.dstack([np.ones((90, 128, 3)), np.clip(1.35 - 2.2 * np.abs(np.linspace(-1, 1, 128))[None, :].repeat(90, 0) ** 3 - 0 * 1, 0, 1)]), 0, 1)), 1.9, 1.3)
    # grass and weeds
    cl = grow.tuft(5, 1.2, 0.55, 90, c=(0.42, 0.46, 0.36))
    im = grow.render(cl, 150, 70, 0.60 / 66, amb=(0.34, 0.37, 0.42), sun=(1.2, 1.2, 1.2))
    put('weeds', 384, 300, grow.bleed(np.clip(im, 0, 1)), 150 * 0.60 / 66, 0.62)
    # ivy hanging over a wall
    y, x = np.mgrid[0:90, 0:150].astype(np.float32)
    n = cloud(90, 150, 83, 9, 3)
    lf = field(90, 150, 85, 1.4)
    a = np.clip((0.62 - y / 90 + 0.22 * n + 0.10 * np.sin(x * 0.21)) * 9, 0, 1) * (lf > -0.9)
    lum = np.clip(0.36 + 0.16 * lf, 0.05, 1)
    put('ivy', 534, 300, grow.bleed(np.clip(np.dstack([lum * 0.62, lum * 0.82, lum * 0.55, a]), 0, 1)), 2.2, 1.32)
    # signs: the districts by name, and one that has given up
    names = ['RIVERSIDE', 'OLD TOWN', 'THE DOCKS', 'MILL ROW', 'NORTHGATE', 'THE STACKS', 'GREENWAY', 'HARBOUR END']
    for i, n in enumerate(names):
        w, h = 170, 36
        im, d = canvas(w, h)
        d.rounded_rectangle((0, 0, w * S - 1, h * S - 1), 5 * S, fill=(236, 238, 230, 255))
        d.rounded_rectangle((2 * S, 2 * S, w * S - 2 * S, h * S - 2 * S), 4 * S, fill=(24, 74, 60, 255))
        f = font('Gill Sans Bold.ttf' if False else 'Arial Bold.ttf', 21 * S)
        b = d.textbbox((0, 0), n, font=f)
        d.text((w * S / 2 - (b[0] + b[2]) / 2, h * S / 2 - (b[1] + b[3]) / 2), n, font=f, fill=(240, 242, 232, 255))
        put('sign%d' % i, (i % 6) * 170, 392 + (i // 6) * 36, done(im, w, h, 90 + i, 0.05), 2.8, 0.60)
    for i, (n, bg, fg) in enumerate((('ROAD CLOSED', (200, 40, 32, 255), (250, 246, 236, 255)), ('NO WAY BACK', (232, 184, 40, 255), (24, 24, 24, 255)), ('SAFE HOUSE', (30, 110, 82, 255), (250, 246, 226, 255)), ('HELIPAD', (36, 72, 150, 255), (250, 250, 250, 255)))):
        w, h = 170, 40
        im, d = canvas(w, h)
        d.rectangle((0, 0, w * S - 1, h * S - 1), fill=fg)
        d.rectangle((2 * S, 2 * S, w * S - 2 * S, h * S - 2 * S), fill=bg)
        f = font('Arial Bold.ttf', 20 * S)
        b = d.textbbox((0, 0), n, font=f)
        d.text((w * S / 2 - (b[0] + b[2]) / 2, h * S / 2 - (b[1] + b[3]) / 2), n, font=f, fill=fg)
        x, y = ((340 + i * 170) % 1020, 428 + (0 if 340 + i * 170 < 1020 else 40))
        put('note%d' % i, x, y, done(im, w, h, 101 + i, 0.06), 2.0, 0.47)
    # netting, rope and lattice: a crane's jib
    w, h = 200, 40
    im, d = canvas(w, h)
    c = (150, 120, 60, 255)
    for y in (2, h - 5):
        d.rectangle((0, y * S, w * S, (y + 3) * S), fill=c)
    for i in range(11):
        d.line([(i * 20 * S, 4 * S), ((i + 0.5) * 20 * S, (h - 4) * S), ((i + 1) * 20 * S, 4 * S)], fill=c, width=int(2.4 * S))
    put('jib', 0, 468, done(im, w, h), 6.0, 1.2)
    save('CARDS', at, 66, aq=50)
    return cells


# ---------------------------------------------------------------- ground and sky

def ground():
    N = 512
    # asphalt: stones in tar, a patch, cracks
    a = 0.46 + 0.075 * field(N, N, 1, 0.8) + 0.06 * cloud(N, N, 3, 60)
    cr = np.abs(cloud(N, N, 5, 60, 6))
    a = a * (1 - 0.55 * np.clip(1 - cr * 34, 0, 1))
    y, x = np.mgrid[0:N, 0:N]
    p = (x > 60) & (x < 230) & (y > 300) & (y < 430)
    a = np.where(p, a * 0.80 + 0.02 * field(N, N, 7, 1), a)
    # paving: flags, a chipped few
    fw, fh = 128, 85.34
    row = np.floor(y / fh)
    xs = x + (row % 2) * 64 + field(N, N, 8, 9) * 0.6
    ys = y + field(N, N, 9, 9) * 0.6
    v = np.random.default_rng(6).normal(0, 1, (16, 16))[(row.astype(int)) % 16, ((xs // fw).astype(int)) % 4]
    e = np.minimum(np.minimum(xs % fw, fw - xs % fw), np.minimum(ys % fh, fh - ys % fh))
    b = 0.56 * (1 + 0.10 * v + 0.05 * field(N, N, 11, 1) + 0.06 * cloud(N, N, 12, 30)) * np.clip(e / 3, 0.30, 1)
    # grass: blades and dirt
    g = 0.42 + 0.13 * field(N, N, 13, 1.1) + 0.10 * cloud(N, N, 14, 26)
    # puddles: broad and soft-edged
    q = np.clip(0.50 + 0.26 * cloud(N, N, 21, 46, 4) + 0.03 * field(N, N, 22, 1.5), 0, 1)
    save('GROUND', np.clip(np.dstack([a, b, g]), 0, 1), 58)
    save('PUDDLE', np.clip(q, 0, 1), 60, grey=True)


def sky():
    W, H = 1024, 256
    y, x = np.mgrid[0:H, 0:W].astype(np.float32)
    el = 1 - y / H                                   # 0 at the horizon, 1 at the top (about 40 degrees up)
    # clouds: stretched, thinner towards the top
    st = nd.zoom(cloud(H, W // 2, 31, 34, 6), (1, 2), order=1)
    st = 0.75 * st + 0.45 * cloud(H, W, 33, 16, 5)
    st = nd.gaussian_filter(st, (0.6, 1.6), mode='wrap')
    d = np.clip((st + 0.15 - 0.35 * el) * 0.75, 0, 1)
    # lit from the moon, which is put at u = 0.5, a little above the horizon
    dx = (x / W - 0.5) * W
    dy = (0.17 - el) * H
    r = np.hypot(dx, dy * 1.0)
    nx, ny = -dx / (r + 1), dy / (r + 1)
    gy, gx = np.gradient(nd.gaussian_filter(st, 1.5))
    edge = np.clip(-(gx * nx - gy * ny * -1) * 5.0, 0, 1)
    glow = np.exp(-r / 120)
    base = hexc(0x0E1830) * (1.25 - 0.55 * el)[..., None] + hexc(0x2A3E60) * (np.exp(-el * 6) * 0.55)[..., None]
    c = base + hexc(0x5A78A8) * (glow * 0.55)[..., None]
    cl = hexc(0x141C30)[None, None] * 1.0 + hexc(0x5A7096) * (0.18 + 0.75 * glow + 0.9 * edge * (0.25 + glow))[..., None]
    cl = cl + hexc(0xC8D8F0) * (np.exp(-r / 42) * 0.55 * (1 - d))[..., None]
    c = mix(c, cl, d ** 0.8 * 0.92)
    stars = np.random.default_rng(5)
    sm = np.zeros((H, W), np.float32)
    for i in range(420):
        sx, sy = stars.integers(0, W), stars.integers(0, int(H * 0.8))
        sm[sy, sx] = max(sm[sy, sx], stars.random() ** 3)
    sm = sm * 1.0 + nd.gaussian_filter(sm, 0.7, mode='wrap') * 0.9
    c = c + (sm * np.clip(1 - d * 2.4, 0, 1) * (1 - glow))[..., None] * np.array([0.85, 0.92, 1.0])
    save('SKY', np.clip(c, 0, 1), 60)
    # the loose things: moon, puffs, a spark, a streak
    N = 256
    o = np.zeros((N, N, 4), np.float32)
    n = 128
    y, x = np.mgrid[0:n, 0:n].astype(np.float32)
    u, v = (x - 63.5) / 62, (y - 63.5) / 62
    rr = np.hypot(u, v)
    m = np.ones((n, n), np.float32) * 0.93 + 0.05 * cloud(n, n, 41, 12, 4, False)
    mare = np.clip(cloud(n, n, 43, 20, 3, False) * 0.6 + 0.1, 0, 1)
    m = m * (1 - 0.26 * mare)
    cr = np.random.default_rng(8)
    for i in range(26):
        cx, cy, q = cr.uniform(-0.8, 0.8), cr.uniform(-0.8, 0.8), cr.uniform(0.03, 0.13) * (1 if i < 8 else 0.6)
        k = np.hypot(u - cx, v - cy) / q
        m = m * (1 - 0.16 * np.clip(1 - k, 0, 1) ** 0.5) + 0.10 * np.exp(-((k - 1) / 0.16) ** 2) * ((u - cx) + (v - cy) > 0)
    m = m * (0.80 + 0.20 * np.sqrt(np.clip(1 - rr * rr, 0, 1)))
    o[:n, :n, :3] = np.clip(m, 0, 1)[..., None] * np.array([1.0, 0.985, 0.93])
    o[:n, :n, 3] = np.clip((1 - rr) * 60, 0, 1)
    # a puff of mist
    f = np.clip(1 - rr, 0, 1)
    pf = np.clip(f ** 1.1 * (0.85 + 0.42 * cloud(n, n, 47, 15, 4, False)), 0, 1)
    o[:n, n:, :3] = 1
    o[:n, n:, 3] = pf * np.clip(f * 4, 0, 1)
    # soft round
    o[n:, :n, :3] = 1
    o[n:, :n, 3] = np.clip(1 - rr, 0, 1) ** 2.2
    # a streak, and a hard spark
    o[n:, n:, :3] = 1
    s1 = np.exp(-(u / 0.10) ** 2) * np.clip(1 - np.abs(v), 0, 1) ** 1.2
    o[n:, n:n + 64, 3] = s1[:, 32:96]
    s2 = np.clip(1.4 * np.exp(-(np.hypot(u, v) / 0.16) ** 2) + 0.55 * np.exp(-(np.hypot(u, v) / 0.42) ** 2) * 0.6, 0, 1)
    o[n:n + 128, n + 64:, 3] = np.asarray(Image.fromarray((s2 * 255).astype(np.uint8)).resize((64, 128)), np.float32) / 255
    save('LOOSE', o, 60, aq=100)


KEEP = {}


def save(name, a, q, aq=60, grey=False):
    os.makedirs(WORK, exist_ok=True)
    im = Image.fromarray((np.clip(a, 0, 1) * 255 + 0.5).astype(np.uint8))
    im.save(os.path.join(WORK, name + '.png'))
    b = io.BytesIO()
    im.convert('RGB').save(b, 'WEBP', quality=q, method=6) if grey else im.save(b, 'WEBP', quality=q, method=6, exact=True, alpha_quality=aq)
    KEEP[name] = base64.b64encode(b.getvalue()).decode()
    print(name, a.shape[1], 'x', a.shape[0], len(b.getvalue()) // 1024, 'KB')
    return a


def main():
    walls()
    c = cards()
    ground()
    sky()
    with open(os.path.join(OUT, 'texstreet.js'), 'w') as f:
        f.write("'use strict';\n/* Written by tools/scene/zombie/gen_street.py. */\n")
        f.write('/* name -> [u0, v0, u1, v1] in TEX_WALLS */\nvar WALL = ' + json.dumps({n: [round((x + 1) / 1024, 5), round((y + 1) / 1024, 5), round((x + w - 1) / 1024, 5), round((y + h - 1) / 1024, 5)] for n, (x, y, w, h) in CELLS.items()}, separators=(',', ':')) + ';\n')
        f.write('/* name -> [u0, v0, u1, v1, metres wide, metres tall] in TEX_CARDS */\nvar CARD = ' + json.dumps({n: [round((x + 0.7) / 1024, 5), round((y + 0.7) / 512, 5), round((x + w - 0.7) / 1024, 5), round((y + h - 0.7) / 512, 5), round(a, 2), round(b, 2)] for n, (x, y, w, h, a, b) in c.items()}, separators=(',', ':')) + ';\n')
        for n, b in KEEP.items():
            f.write("var TEX_%s = 'data:image/webp;base64,%s';\n" % (n, b))
    print('texstreet.js', os.path.getsize(os.path.join(OUT, 'texstreet.js')) // 1024, 'KB')


if __name__ == '__main__':
    main()

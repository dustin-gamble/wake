#!/usr/bin/env python3
"""RACE's own pictures, painted from nothing: the people on the bank, flags, bunting, tent cloth, spray.

    python3 tools/scene/race/gen_folk.py [preview.png]

writes app/src/main/assets/race/texfolk.js (one 1024 x 1024 sheet and its table of cells). The water birds are
RIVER EXPLORER's, copied out of river/texthings.js. The same run gives the same bytes.
"""
import base64, io, json, os, re, sys
import numpy as np
from PIL import Image, ImageDraw, ImageFilter, ImageFont

HERE = os.path.dirname(os.path.abspath(__file__))
ASSETS = os.path.normpath(os.path.join(HERE, '../../../app/src/main/assets'))
N = 1024
SS = 5
sheet = Image.new('RGBA', (N, N), (0, 0, 0, 0))
cells = {}
pen = [0, 0, 0]          # x, y, height of the row


def put(name, im, *more):
    w, h = im.size
    if pen[0] + w + 2 > N:
        pen[0] = 0
        pen[1] += pen[2] + 2
        pen[2] = 0
    x, y = pen[0] + 1, pen[1] + 1
    if y + h > N:
        raise SystemExit('the sheet is full at ' + name)
    sheet.paste(im, (x, y))
    # carry the edge outward by a pixel, so smaller copies do not draw in the gap
    if im.getextrema()[3][0] == 255:
        for (a, b, c, d) in ((x, y - 1, 0, 0), (x, y + h, 0, h - 1)):
            sheet.paste(im.crop((0, d, w, d + 1)), (a, b))
        for (a, c) in ((x - 1, 0), (x + w, w - 1)):
            sheet.paste(im.crop((c, 0, c + 1, h)), (a, y))
    cells[name] = [round(x / N, 5), round(y / N, 5), round((x + w) / N, 5), round((y + h) / N, 5)] + list(more)
    pen[0] += w + 2
    pen[2] = max(pen[2], h)


def blur(a, r):
    """a: 0..255."""
    return np.asarray(Image.fromarray(np.clip(a, 0, 255).astype(np.uint8), 'L').filter(ImageFilter.GaussianBlur(r))).astype(np.float32)


def bleed(im):
    """Colour under the clear parts, so an edge never drags in black."""
    a = np.asarray(im).astype(np.float32)
    col = a[..., :3] * (a[..., 3:] / 255)
    wt = a[..., 3] / 255
    out = a.copy()
    for r in (1, 2, 4, 8, 16):
        c = np.stack([blur(col[..., k], r) for k in range(3)], -1)
        w = blur(wt * 255, r) / 255
        ok = (w > 0.01) & (a[..., 3] < 8) & (out[..., 3] >= 0)
        fill = c / np.maximum(w, 0.01)[..., None]
        done = out[..., :3].sum(-1) > 0
        ok &= ~done
        out[ok, :3] = fill[ok]
    out[..., 3] = a[..., 3]
    return Image.fromarray(np.clip(out, 0, 255).astype(np.uint8), 'RGBA')


def volume(im, r, k=0.55):
    """Round a flat cut-out: lit from the upper right, dark at the lower left."""
    a = np.asarray(im).astype(np.float32)
    b = blur(a[..., 3], r) / 255
    gx = np.roll(b, 1, 1) - np.roll(b, -1, 1)
    gy = np.roll(b, 1, 0) - np.roll(b, -1, 0)
    s = (-gx * 0.8 + -gy * 0.55) * r * k * -1.6
    s = 0.93 + np.clip(s, -0.42, 0.36)
    a[..., :3] = np.clip(a[..., :3] * s[..., None], 0, 255)
    return Image.fromarray(a.astype(np.uint8), 'RGBA')


SKIN = [(236, 188, 158), (222, 170, 138), (198, 142, 108), (150, 102, 74), (112, 74, 54), (241, 200, 172)]
HAIR = [(48, 34, 26), (92, 60, 36), (168, 122, 66), (28, 24, 24), (120, 112, 108), (196, 160, 96)]
SUMMER = [(240, 240, 236), (52, 96, 176), (44, 52, 74), (96, 164, 120), (212, 226, 240), (206, 72, 58), (40, 62, 112), (236, 234, 226), (242, 202, 96), (72, 142, 152)]
COATS = [(120, 44, 40), (44, 62, 88), (66, 78, 54), (150, 104, 56), (52, 52, 58), (176, 150, 112), (92, 60, 84), (40, 92, 100), (196, 168, 60), (110, 112, 118)]
TROUS = [(64, 72, 92), (196, 184, 158), (92, 84, 76), (46, 48, 56), (110, 122, 146)]


def limb(d, pts, w, col):
    for (x0, y0), (x1, y1) in zip(pts, pts[1:]):
        d.line([(x0, y0), (x1, y1)], fill=col, width=max(1, int(w)))
        for x, y in ((x0, y0), (x1, y1)):
            d.ellipse([x - w / 2, y - w / 2, x + w / 2, y + w / 2], fill=col)


def person(d, cx, foot, m, pose, rng, cold, half=False, who=None):
    """m: pixels to the metre. pose 0 watching, 1 clapping, 2 arms up. half: from the waist, for a row in a stand."""
    tall = 1.62 + 0.24 * rng.random()
    skin = SKIN[int(rng.random() * len(SKIN))] + (255,)
    hair = HAIR[int(rng.random() * len(HAIR))] + (255,)
    pick = int(rng.random() * 10)
    top = (COATS if cold else SUMMER)[pick if who is None else who % 10]
    leg = TROUS[int(rng.random() * len(TROUS))] + (255,)
    hat = rng.random()
    held = rng.random()
    skirt = (not cold) and rng.random() < 0.28
    T = top + (255,)
    dark = tuple(int(c * 0.78) for c in top) + (255,)
    lean = (rng.random() - 0.5) * 0.10
    up = 0.05 if pose == 2 else 0
    hip = foot - 0.86 * m * tall / 1.75 - up * m
    sh = foot - 1.42 * m * tall / 1.75 - up * m
    hx = cx + lean * m
    wd = (0.215 if cold else 0.185) * m
    if not half:
        st = 0.09 * m
        for s in (-1, 1):
            limb(d, [(cx + s * st, hip), (cx + s * st * 1.25, (hip + foot) / 2), (cx + s * st * 1.2, foot - 0.05 * m)], 0.145 * m, skin if skirt else leg)
            d.ellipse([cx + s * st * 1.2 - 0.075 * m, foot - 0.08 * m, cx + s * st * 1.2 + 0.095 * m, foot], fill=(44, 38, 36, 255))
    if skirt:
        d.polygon([(cx - 0.15 * m, hip - 0.08 * m), (cx + 0.15 * m, hip - 0.08 * m), (cx + 0.25 * m, hip + 0.36 * m), (cx - 0.25 * m, hip + 0.36 * m)], fill=T)
    base = hip + (0.16 if cold else 0.04) * m
    d.polygon([(cx - wd * 0.80, base), (cx + wd * 0.80, base), (hx + wd * 1.05, sh + 0.10 * m), (hx + wd * 0.82, sh), (hx - wd * 0.82, sh), (hx - wd * 1.05, sh + 0.10 * m)], fill=T)
    d.ellipse([hx - wd * 1.05, sh - 0.02 * m, hx + wd * 1.05, sh + 0.24 * m], fill=T)
    aw = (0.115 if cold else 0.095) * m
    hands = []
    for s in (-1, 1):
        sx, sy = hx + s * wd * 0.98, sh + 0.08 * m
        if pose == 2:
            e = (sx + s * (0.10 + 0.08 * rng.random()) * m, sy - 0.20 * m)
            h = (sx + s * (0.02 + 0.20 * rng.random()) * m, sy - (0.46 + 0.08 * rng.random()) * m)
        elif pose == 1:
            e = (sx + s * 0.10 * m, sy + 0.24 * m)
            h = (hx + s * 0.035 * m, sy + (0.10 + 0.04 * rng.random()) * m)
        else:
            e = (sx + s * 0.05 * m, sy + 0.28 * m)
            h = (sx + s * (-0.06 if rng.random() < 0.4 else 0.02) * m, sy + 0.54 * m) if held < 0.7 or s < 0 else (hx + 0.10 * m, sy + 0.02 * m)
        bare = not cold
        limb(d, [(sx, sy), (lerp(sx, e[0], 0.5), lerp(sy, e[1], 0.5))], aw, dark if pose != 2 else T)
        limb(d, [(lerp(sx, e[0], 0.5), lerp(sy, e[1], 0.5)), e, h], aw * 0.80, skin if bare else dark)
        d.ellipse([h[0] - 0.05 * m, h[1] - 0.05 * m, h[0] + 0.05 * m, h[1] + 0.05 * m], fill=skin)
        hands.append(h)
    if pose == 2 and held < 0.4:
        c = [(230, 60, 60, 255), (40, 170, 160, 255), (250, 205, 70, 255)][int(held * 7.4)]
        x, y = hands[1]
        d.line([(x, y + 0.05 * m), (x, y - 0.34 * m)], fill=(230, 226, 214, 255), width=max(1, int(0.022 * m)))
        d.polygon([(x, y - 0.34 * m), (x + 0.30 * m, y - 0.28 * m), (x + 0.28 * m, y - 0.12 * m), (x, y - 0.14 * m)], fill=c)
    if cold:
        c = [(200, 60, 50, 255), (236, 226, 206, 255), (40, 120, 110, 255), (230, 180, 60, 255)][int(rng.random() * 4)]
        d.ellipse([hx - 0.10 * m, sh - 0.06 * m, hx + 0.10 * m, sh + 0.07 * m], fill=c)
        d.polygon([(hx + 0.01 * m, sh), (hx + 0.09 * m, sh), (hx + 0.10 * m, sh + 0.30 * m), (hx + 0.03 * m, sh + 0.30 * m)], fill=c)
    # neck and head
    limb(d, [(hx, sh + 0.02 * m), (hx + 0.01 * m, sh - 0.09 * m)], 0.10 * m, tuple(int(c * 0.86) for c in skin[:3]) + (255,))
    hy = sh - 0.17 * m
    d.ellipse([hx - 0.088 * m, hy - 0.125 * m, hx + 0.092 * m, hy + 0.115 * m], fill=skin)
    d.pieslice([hx - 0.105 * m, hy - 0.145 * m, hx + 0.105 * m, hy + 0.09 * m], 175, 365, fill=hair)
    if hat < (0.55 if cold else 0.40):
        c = (SUMMER if not cold else COATS)[int(hat * 17) % 10] + (255,)
        if cold:
            d.pieslice([hx - 0.112 * m, hy - 0.175 * m, hx + 0.112 * m, hy + 0.09 * m], 180, 360, fill=c)
            d.ellipse([hx - 0.03 * m, hy - 0.21 * m, hx + 0.03 * m, hy - 0.15 * m], fill=(236, 230, 220, 255))
        else:
            d.ellipse([hx - 0.20 * m, hy - 0.085 * m, hx + 0.20 * m, hy - 0.015 * m], fill=c)
            d.pieslice([hx - 0.105 * m, hy - 0.175 * m, hx + 0.105 * m, hy + 0.05 * m], 180, 360, fill=c)
    elif hat > 0.78:
        d.ellipse([hx - 0.112 * m, hy - 0.10 * m, hx - 0.05 * m, hy + 0.16 * m], fill=hair)
        d.ellipse([hx + 0.05 * m, hy - 0.10 * m, hx + 0.112 * m, hy + 0.16 * m], fill=hair)
    # just enough of a face to be looking somewhere
    for s in (-1, 1):
        d.ellipse([hx + s * 0.036 * m - 0.012 * m, hy - 0.010 * m, hx + s * 0.036 * m + 0.012 * m, hy + 0.014 * m], fill=(50, 38, 34, 255))
    if pose:
        d.ellipse([hx - 0.028 * m, hy + 0.045 * m, hx + 0.028 * m, hy + 0.080 * m], fill=(120, 48, 44, 255))


def lerp(a, b, t):
    return a + (b - a) * t


def small(im, w, h):
    a = np.asarray(im).astype(np.float32)
    a[..., :3] *= a[..., 3:] / 255
    p = Image.fromarray(np.clip(a, 0, 255).astype(np.uint8), 'RGBA').resize((w, h), Image.LANCZOS)
    a = np.asarray(p).astype(np.float32)
    a[..., :3] = np.where(a[..., 3:] > 0, a[..., :3] * 255 / np.maximum(a[..., 3:], 1), 0)
    return Image.fromarray(np.clip(a, 0, 255).astype(np.uint8), 'RGBA')


def people():
    W, H = 46, 92
    M = 40.5            # pixels to the metre in the sheet
    for cold in (0, 1):
        for i in range(10):
            for pose in range(3):
                im = Image.new('RGBA', (W * SS, H * SS), (0, 0, 0, 0))
                person(ImageDraw.Draw(im), W * SS / 2, (H - 1) * SS, M * SS, pose, np.random.default_rng(900 + i * 7 + cold * 100), cold, False, i)
                put('p%d%d%d' % (cold, i, pose), bleed(small(volume(im, 9), W, H)), round(W / M, 3), round(H / M, 3))
    # Rows of them for a stand, from the waist: 8 m across, 1.15 m up.
    W, H = 508, 73
    M = W / 8.0
    for cold in (0, 1):
        for pose in range(2):
            rng = np.random.default_rng(40 + cold)
            im = Image.new('RGBA', (W * SS, H * SS), (0, 0, 0, 0))
            d = ImageDraw.Draw(im)
            x = 0.10
            k = 0
            while x < 7.75:
                x += 0.30 + 0.24 * rng.random() ** 2
                if x > 7.72:
                    break
                r = np.random.default_rng(2000 + k + cold * 500)
                p = 2 if pose and r.random() < 0.72 else 1 if pose else (1 if r.random() < 0.12 else 0)
                person(d, x * M * SS, (H + (0.42 + 0.10 * r.random()) * M * 1.0 + (0.26 if not (pose and p == 2) else 0.10) * M) * SS, M * SS, p, r, cold, True, (k * 7 + k // 10 * 3) % 10)
                k += 1
            put('row%d%d' % (cold, pose), bleed(small(volume(im, 9, 0.5), W, H)), 8.0, round(H / M, 3))


def cloth():
    rng = np.random.default_rng(5)
    # Tent stripes with the folds a rope puts in canvas.
    for name, a, b in (('tentA', (246, 243, 234), (46, 148, 136)), ('tentB', (246, 243, 234), (206, 78, 66)), ('tentC', (246, 243, 234), (62, 92, 146))):
        w, h = 96, 96
        x = np.arange(w)[None, :].repeat(h, 0)
        y = np.arange(h)[:, None].repeat(w, 1)
        s = ((x // 12) % 2)[..., None]
        c = np.where(s, np.array(a), np.array(b)).astype(np.float32)
        sh = 0.90 + 0.07 * np.sin(x / 96 * 2 * np.pi * 4 + 0.6 * np.sin(y / 17)) + 0.05 * np.sin(x * 0.7 + y * 0.12) * (y / h)
        c *= sh[..., None]
        put(name, Image.fromarray(np.dstack([np.clip(c, 0, 255), np.full((h, w), 255.0)]).astype(np.uint8), 'RGBA'))
    # Plain canvas, for what is painted by the vertex.
    w = h = 64
    x = np.arange(w)[None, :].repeat(h, 0)
    y = np.arange(h)[:, None].repeat(w, 1)
    g = 238 + 9 * np.sin(x / w * 2 * np.pi * 2 + 0.7 * np.sin(y / h * 2 * np.pi)) + 5 * np.sin(y / h * 2 * np.pi * 3 + x * 0.1) + rng.normal(0, 1.6, (h, w))
    put('canvas', Image.fromarray(np.dstack([np.clip(g, 0, 255)] * 3 + [np.full((h, w), 255.0)]).astype(np.uint8), 'RGBA'))
    # Flags on the wind: the pole at the left edge.
    designs = [((40, 168, 152), (250, 250, 246), 'hoop'), ((214, 66, 58), (250, 250, 246), 'cross'), ((44, 78, 140), (246, 200, 76), 'half'), ((250, 200, 64), (36, 44, 60), 'chev')]
    for i, (a, b, kind) in enumerate(designs):
        w, h = 100, 66
        im = np.zeros((h * 3, w * 3, 4), np.float32)
        yy, xx = np.mgrid[0:h * 3, 0:w * 3]
        u = xx / (w * 3 - 1)
        wave = np.sin(u * 7.0 + i) * 0.055 * u ** 0.6 + 0.10 * u * u
        v = (yy / (h * 3 - 1) - 0.06 - wave) / 0.74
        ok = (v > 0) & (v < 1) & (u < 0.97 + 0.012 * np.sin(v * 9))
        if kind == 'hoop':
            on = np.abs(v - 0.5) < 0.17
        elif kind == 'cross':
            on = (np.abs(v - 0.5) < 0.11) | (np.abs(u - 0.36) < 0.075)
        elif kind == 'half':
            on = v > 0.5
        else:
            on = np.abs(u - 0.62 + np.abs(v - 0.5) * 0.7) < 0.10
        c = np.where(on[..., None], np.array(b), np.array(a)).astype(np.float32)
        c *= (0.86 + 0.20 * np.cos(u * 7.0 + i + 0.4))[..., None]
        im[..., :3] = np.clip(c, 0, 255)
        im[..., 3] = ok * 255.0
        put('flag%d' % i, bleed(small(Image.fromarray(im.astype(np.uint8), 'RGBA'), w, h)), 1.5, 1.0)
    # Bunting: a sagging line of pennants.
    w, h = 300, 40
    im = Image.new('RGBA', (w * SS, h * SS), (0, 0, 0, 0))
    d = ImageDraw.Draw(im)
    cols = [(214, 66, 58), (250, 250, 246), (40, 160, 146), (250, 200, 64), (56, 96, 170)]
    f = lambda x: (3 + 13 * (1 - (2 * x / w - 1) ** 2)) * SS
    for i in range(20):
        x = (i + 0.5) / 20 * w
        c = cols[i % 5] + (255,)
        d.polygon([((x - 6.3) * SS, f(x - 6.3)), ((x + 6.3) * SS, f(x + 6.3)), ((x + 1.6) * SS, f(x) + 19 * SS)], fill=c)
    d.line([(x * SS, f(x)) for x in range(0, w + 1, 4)], fill=(240, 236, 226, 255), width=SS + 2)
    put('bunting', bleed(small(volume(im, 5, 0.35), w, h)), 9.0, 1.2)
    # A scalloped edge for a tent or the roof of the stand.
    w, h = 160, 30
    im = Image.new('RGBA', (w * SS, h * SS), (0, 0, 0, 0))
    d = ImageDraw.Draw(im)
    for i in range(8):
        c = ((246, 243, 234) if i % 2 else (46, 148, 136)) + (255,)
        d.rectangle([i * 20 * SS, 0, (i + 1) * 20 * SS - 1, 17 * SS], fill=c)
        d.pieslice([i * 20 * SS, 6 * SS, (i + 1) * 20 * SS - 1, 28 * SS], 0, 180, fill=c)
    put('scallop', bleed(small(im, w, h)), 4.0, 0.75)


def soft():
    # A soft round light, a clot of spray, a torn wisp of mist.
    n = 64
    y, x = np.mgrid[0:n, 0:n]
    r = np.hypot(x - 31.5, y - 31.5) / 32
    a = np.clip(1 - r, 0, 1) ** 2
    put('spark', Image.fromarray(np.dstack([np.full((n, n), 255.0)] * 3 + [a * 255]).astype(np.uint8), 'RGBA'))
    rng = np.random.default_rng(3)
    for name, n, rough, dots in (('spray', 96, 1.0, 260), ('mist', 96, 0.7, 0)):
        f = np.zeros((n, n))
        for o, k in ((6, 1.0), (12, 0.6), (24, 0.35)):
            g = rng.random((o + 1, o + 1))
            f += k * np.asarray(Image.fromarray((g * 255).astype(np.uint8)).resize((n, n), Image.BICUBIC)) / 255
        f /= 1.95
        y, x = np.mgrid[0:n, 0:n]
        r = np.hypot(x - n / 2 + 0.5, y - n / 2 + 0.5) / (n / 2)
        a = np.clip((1 - r) * 1.7 + (f - 0.62) * 2.4 * rough, 0, 1) * np.clip((1 - r) * 3, 0, 1)
        if dots:
            im = Image.fromarray(np.zeros((n * 3, n * 3), np.uint8))
            d = ImageDraw.Draw(im)
            for _ in range(dots):
                q = rng.random() ** 0.6 * 0.95
                t = rng.random() * 6.283
                s = (0.5 + 2.2 * rng.random() ** 3) * 3 * (1.1 - q * 0.6)
                cx, cy = (0.5 + 0.5 * q * np.cos(t)) * n * 3, (0.5 + 0.5 * q * np.sin(t)) * n * 3
                d.ellipse([cx - s / 2, cy - s / 2, cx + s / 2, cy + s / 2], fill=int(150 + 105 * rng.random()))
            a = np.clip(a * 0.42 + np.asarray(im.resize((n, n), Image.LANCZOS)) / 255, 0, 1)
        c = 236 + 19 * f
        put(name, Image.fromarray(np.dstack([np.clip(c, 0, 255)] * 3 + [a * 255]).astype(np.uint8), 'RGBA'))
    # One long drop.
    w, h = 12, 40
    y, x = np.mgrid[0:h, 0:w]
    a = np.clip(1 - np.abs(x - 5.5) / (0.8 + 4.6 * (y / h) ** 1.3), 0, 1) * np.clip((h - y) / 5, 0, 1)
    put('drop', Image.fromarray(np.dstack([np.full((h, w), 255.0)] * 3 + [a * 255]).astype(np.uint8), 'RGBA'))


def letters():
    f = '/System/Library/Fonts/Supplemental/Arial Bold Italic.ttf'
    g = '/System/Library/Fonts/Supplemental/Arial Bold.ttf'
    w, h = 220, 54
    im = Image.new('RGBA', (w * 4, h * 4), (255, 255, 255, 0))
    d = ImageDraw.Draw(im)
    d.text((w * 2, h * 2 - 8), 'W A K E', font=ImageFont.truetype(f, 176), anchor='mm', fill=(255, 255, 255, 255))
    a = np.asarray(im.resize((w, h), Image.LANCZOS)).copy()
    a[..., :3] = 255
    put('wake', Image.fromarray(a, 'RGBA'), 0.9, 0.22)
    for i in range(1, 5):
        im = Image.new('RGBA', (40 * 4, 48 * 4), (250, 250, 246, 255))
        d = ImageDraw.Draw(im)
        d.text((80, 96), str(i), font=ImageFont.truetype(g, 176), anchor='mm', fill=(24, 28, 36, 255))
        put('no%d' % i, im.resize((40, 48), Image.LANCZOS))


def birds():
    src = open(os.path.join(ASSETS, 'river/texthings.js')).read()
    table = json.loads(re.search(r'THINGS = (\{.*?\});', src, re.S).group(1))
    im = Image.open(io.BytesIO(base64.b64decode(re.search(r"base64,([^']+)'", src).group(1)))).convert('RGBA')
    S = im.size[0]
    for n in ('swan', 'duck', 'drake', 'gull', 'heron', 'leaf'):
        c = table[n]
        put(n, im.crop([round(c[0] * S), round(c[1] * S), round(c[2] * S), round(c[3] * S)]), *c[4:])


people()
put('white', Image.new('RGBA', (12, 12), (255, 255, 255, 255)))
cloth()
soft()
letters()
birds()
buf = io.BytesIO()
sheet.save(buf, 'WEBP', quality=84, alpha_quality=88, method=6, exact=True)
out = os.path.join(ASSETS, 'race/texfolk.js')
with open(out, 'w') as fh:
    fh.write("'use strict';\n\n/* RACE's people, cloth, spray and lettering, painted by tools/scene/race/gen_folk.py. */\n")
    fh.write('var FOLK = ' + ',\n  '.join(json.dumps(cells).replace('], ', '],\n').split('\n')).replace(',,', ',') + ';\n')
    fh.write("var TEX_FOLK = 'data:image/webp;base64," + base64.b64encode(buf.getvalue()).decode() + "';\n")
print('rows end at', pen[1] + pen[2], 'of', N, '|', len(buf.getvalue()) // 1024, 'KB')
if len(sys.argv) > 1:
    bg = Image.new('RGBA', (N, N), (96, 130, 92, 255))
    bg.alpha_composite(Image.open(io.BytesIO(buf.getvalue())).convert('RGBA'))
    bg.convert('RGB').save(sys.argv[1])

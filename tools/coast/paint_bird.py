#!/usr/bin/env python3
"""Paints the gull's plumage for Coast Flight and writes texbird.js.

One 512 px atlas, drawn at 4x and shrunk: R = light and dark within the plumage (0.5 is neutral at 160),
G = how much light comes through. Left quarter: one flight feather, base at the top. Right, top half:
the rows of small coverts over a whole wing, shoulder to wrist across, leading edge at the top. Right,
bottom half: soft body plumage, tiling across.
Usage: paint_bird.py OUT.js [PREVIEW.png]
"""
import base64, io, sys
import numpy as np
from PIL import Image
from scipy.ndimage import gaussian_filter, zoom

SS, N = 4, 512
rng = np.random.default_rng(11)

def noise(h, w, cy, cx, wrapx=False):
    g = rng.standard_normal((cy + 3, cx + 3))
    if wrapx: g[:, -3:] = g[:, :3]
    z = zoom(g, (h / cy, w / cx), order=3)[:h, :w]
    return z

def feather():
    H, W = N * SS, N // 4 * SS
    y = (np.arange(H)[:, None] + .5) / H
    x = ((np.arange(W)[None, :] + .5) / W) * 2 - 1
    shaft = -0.18 + 0.05 * np.sin(y * 2.2)
    side = x - shaft
    # Barbs leave the shaft at a slant and sweep toward the tip.
    d = y * 5.2 - np.abs(side) * 0.62
    wob = noise(H, W, 26, 5) * .010
    lum = 1 + .055 * np.sin((d + wob) * 2 * np.pi * 17) + .03 * np.sin((d + wob) * 2 * np.pi * 41 + 1.3)
    streak = noise(1, 4096, 1, 420)[0]
    lum += .045 * streak[np.clip(((d + 1) / 7 * 4095).astype(int), 0, 4095)]
    # A few places where the vane has split.
    for _ in range(9):
        d0, sgn, r = rng.uniform(1.0, 4.9), rng.choice([-1, 1]), rng.uniform(.45, .75)
        m = np.exp(-((d - d0) / .012) ** 2) * np.clip((side * sgn - r) / .15, 0, 1)
        lum -= .4 * m
    # The next feather's shadow along one edge, a pale worn fringe on the other, darker under the coverts.
    lum *= 1 - .34 * np.clip((x - .35) / .65, 0, 1) ** 1.6
    lum += .10 * np.clip((-x - .72) / .28, 0, 1)
    lum *= .66 + .34 * np.clip(y / .30, 0, 1) ** .8
    lum += .08 * np.clip((y - .93) / .07, 0, 1)
    w = .035 * (1.15 - y)
    lum = np.where(np.abs(side) < w, .62 + .5 * (side / w * .5 + .5), lum)
    trans = np.clip(.95 - .75 * np.exp(-(side / (w * 2.2)) ** 2) - .35 * (1 - np.clip(y / .35, 0, 1)), 0, 1) * (.9 + .1 * lum)
    return lum, np.broadcast_to(trans, lum.shape)

def coverts():
    H, W = N // 2 * SS, N * 3 // 4 * SS
    lum = np.ones((H, W)) * .86
    # (row's tip position down the chord, feather length, count across)
    rows = [(1.02, .30, 26), (.86, .27, 30), (.70, .24, 34), (.56, .21, 38), (.43, .18, 44), (.32, .15, 50), (.22, .13, 56), (.13, .11, 62), (.05, .10, 66)]
    yy, xx = np.mgrid[0:H, 0:W]
    for tip, ln, n in rows:          # back rows first: each row lies over the one behind it
        for i in rng.permutation(n + 1):
            cx = (i + rng.uniform(-.16, .16)) / n * W
            ty = (tip + rng.uniform(-.016, .016)) * H
            L, hw = ln * H * 1.15, W / n * .74
            y0, y1 = int(max(0, ty - L)), int(min(H, ty + 16 * SS / 4))
            x0, x1 = int(max(0, cx - hw * 1.3)), int(min(W, cx + hw * 1.3))
            if y1 <= y0 or x1 <= x0: continue
            Y, X = yy[y0:y1, x0:x1], xx[y0:y1, x0:x1]
            u = (X - cx) / hw
            v = (Y - (ty - L)) / L                       # 0 root .. 1 tip
            edge = 1 - np.abs(u) ** 2.4 * .30            # a rounded tip
            dist = (edge - v) * L                        # px inside the tip
            inside = (dist > 0) & (np.abs(u) < 1)
            sh = np.exp(-np.clip(-dist, 0, None) / (2.6 * SS)) * (np.abs(u) < 1.05)
            block = lum[y0:y1, x0:x1]
            block *= 1 - .30 * np.where(dist <= 0, sh, 0)
            tone = 1 + rng.normal(0, .035)
            f = tone * (.80 + .22 * v) + .10 * np.exp(-dist / (1.5 * SS)) - .07 * np.exp(-(u / .07) ** 2) * (v > .3)
            f += .025 * np.sin((v * 9 - np.abs(u) * 2) * 2 * np.pi)
            block[inside] = f[inside]
    lum += .02 * noise(H, W, 60, 90)
    return lum, np.full_like(lum, .25)

def body():
    H, W = N // 2 * SS, N * 3 // 4 * SS
    lum = np.ones((H, W))
    yy, xx = np.mgrid[0:H, 0:W]
    n, rows = 30, 26
    for r in range(rows, -2, -1):
        for i in range(n):
            cx = ((i + (r % 2) * .5 + rng.uniform(-.2, .2)) / n) * W
            ty = (r + 1 + rng.uniform(-.2, .2)) / rows * H
            L, hw = H / rows * 2.1, W / n * .80
            for ox in (-W, 0, W):
                y0, y1, x0, x1 = int(max(0, ty - L)), int(min(H, ty + 8)), int(max(0, cx + ox - hw)), int(min(W, cx + ox + hw))
                if y1 <= y0 or x1 <= x0: continue
                Y, X = yy[y0:y1, x0:x1], xx[y0:y1, x0:x1]
                u, v = (X - cx - ox) / hw, (Y - (ty - L)) / L
                dist = (1 - np.abs(u) ** 2.2 * .35 - v) * L
                a = np.clip(dist / (3 * SS), 0, 1) * np.clip((1 - np.abs(u)) * 3, 0, 1) * .8
                f = .95 + .07 * v
                lum[y0:y1, x0:x1] = lum[y0:y1, x0:x1] * (1 - .05 * np.exp(-np.abs(dist) / (2 * SS))) * (1 - a) + f * a
    lum = gaussian_filter(lum, SS * .7, mode=('nearest', 'wrap')) + .016 * noise(H, W, 70, 100, True)
    return lum, np.full_like(lum, .12)

def shrink(a):
    h, w = a.shape
    return a.reshape(h // SS, SS, w // SS, SS).mean((1, 3))

A = np.zeros((N, N, 3)); q = N // 4
for (l, t), ys, xs in ((feather(), slice(0, N), slice(0, q)), (coverts(), slice(0, N // 2), slice(q, N)), (body(), slice(N // 2, N), slice(q, N))):
    A[ys, xs, 0] = shrink(l) * 160 / 255; A[ys, xs, 1] = shrink(np.array(t)); A[ys, xs, 2] = .5
im = Image.fromarray((np.clip(A, 0, 1) * 255 + .5).astype(np.uint8))
buf = io.BytesIO(); im.save(buf, 'WEBP', quality=88, method=6)
open(sys.argv[1], 'w').write("'use strict';\n/* The gull's plumage. Painted by tools/coast/paint_bird.py - do not edit by hand. */\nvar TEX_BIRD = 'data:image/webp;base64,"
                             + base64.b64encode(buf.getvalue()).decode() + "';\n")
print(len(buf.getvalue()), 'bytes')
if len(sys.argv) > 2: Image.fromarray(np.asarray(im)[:, :, 0]).save(sys.argv[2])

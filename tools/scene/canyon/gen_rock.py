#!/usr/bin/python3
"""CANYON's rock and ground (see land.js in assets/canyon). Everything is made here; no pictures are read.

  STRATA  1024 x 1024 colour, side on. Across: 192 m along the wall, tiling. Up: 0..256 m above the river, NOT tiling -
          the beds painted here are the beds world.js builds (BEDS below = BEDS there), so paint and form agree.
  DETAIL  four 512 x 512 greys packed as quadrants, tiling, about 26 m a tile:
          R massive jointed sandstone (side on)  G thin beds and ledges (side on)
          B broken rock, scree and gravel (from above)  A sand: ripples, stones, low scrub (from above)

Row 0 is the TOP of a picture and v grows downward in the file; the loader does not flip, so v = 0 is row 0.
For the side-on maps row index = height (row 0 at the bottom), as in tools/coast/gen_ground.py.
"""
import sys, os, io, base64, tempfile, numpy as np
from scipy import ndimage as nd
from PIL import Image
HERE = os.path.dirname(os.path.abspath(__file__))
PAGE = os.environ.get('CANYON_PAGE') or os.path.join(HERE, '..', '..', '..', 'app', 'src', 'main', 'assets', 'canyon')
WORK = os.environ.get('CANYON_WORK') or os.path.join(tempfile.gettempdir(), 'canyon-art')   # previews, never the repo
os.makedirs(WORK, exist_ok=True)
rng = np.random.default_rng(9127)
MODE = ('nearest', 'wrap')           # up: clamped, along: tiling

def gf(a, sy, sx, mode=MODE): return nd.gaussian_filter(a, (sy, sx), mode=mode)
def nrm(a): a = a - a.mean(); return a / (a.std() + 1e-9)
def noise(h, w, sy, sx, mode=MODE): return nrm(gf(rng.standard_normal((h, w)), sy, sx, mode))
def fbm(h, w, sy, sx, o=5, gain=0.55, mode=MODE):
    a = np.zeros((h, w)); k = 1.0
    for i in range(o):
        a += noise(h, w, max(0.45, sy / 2 ** i), max(0.45, sx / 2 ** i), mode) * k; k *= gain
    return nrm(a)
def sm(a, lo, hi): t = np.clip((a - lo) / (hi - lo), 0, 1); return t * t * (3 - 2 * t)
def warp(a, dy, dx, mode='grid-wrap', order=1):
    h, w = a.shape; yy, xx = np.mgrid[0:h, 0:w].astype(float)
    pad = 0
    if mode == 'tile-x':
        y = np.clip(yy + dy, 0, h - 1); x = (xx + dx) % w
        b = np.concatenate([a, a[:, :1]], 1); return nd.map_coordinates(b, [y, x], order=order, mode='nearest')
    return nd.map_coordinates(a, [yy + dy, xx + dx], order=order, mode=mode)

# ---------------------------------------------------------------- the beds
# height above the river of each bed's foot (m), colour (sRGB 0..1), character: 'c' cliff, 's' slope, 'l' ledges
BEDS = [
    (-20, (0.55, 0.34, 0.24), 's'),
    (24,  (0.60, 0.31, 0.20), 'c'),
    (58,  (0.55, 0.31, 0.22), 'l'),
    (68,  (0.68, 0.37, 0.23), 'c'),
    (88,  (0.59, 0.36, 0.26), 's'),
    (102, (0.76, 0.45, 0.28), 'c'),
    (150, (0.66, 0.39, 0.27), 'l'),
    (174, (0.84, 0.62, 0.44), 'c'),
    (200, (0.76, 0.54, 0.39), 'l'),
    (222, (0.82, 0.62, 0.46), 'c'),
]

def courses(h, w, thick, seed, gap=(1.2, 5.0), slip=2.0):
    """Level beds of uneven thickness, each broken by its own upright joints: which bed and block a point is in, how far
    it is from the bed's foot, from its top and from the nearest joint (pixels). `thick(row)` gives the mean thickness there.
    Along it tiles. No two beds share their joints, but now and then one runs on through the next."""
    r = np.random.default_rng(seed); e = [0.0]
    while e[-1] < h + 40: e.append(e[-1] + max(2.0, r.gamma(1.7, thick(e[-1]) / 1.7)))
    e = np.array(e); n = len(e) - 1
    yy = np.mgrid[0:h, 0:w][0].astype(float)
    return e, n, yy, r
def lay(h, w, thick, seed, bend, gap=(1.2, 5.0), tile_y=False):
    e, n, yy, r = courses(h, w, thick, seed)
    if tile_y: e = e[e < h - thick(0) * 0.4]; e = np.append(e, h); n = len(e) - 1
    p = yy + bend; p = p % h if tile_y else p
    i = np.clip(np.searchsorted(e, p.ravel(), side='right').reshape(h, w) - 1, 0, n - 1)
    foot = p - e[i]; top = e[i + 1] - p
    xx = np.mgrid[0:h, 0:w][1].astype(float); off = np.zeros((h, w)); jd = np.full((h, w), 99.0); tilt = np.zeros((h, w)); old = None
    for q in range(n):
        m = i == q
        t = e[q + 1] - e[q]
        g = np.maximum(3.0, t * r.uniform(gap[0], gap[1], int(3 * w / max(t, 3)) + 6)); c = np.cumsum(g); c = c[c < w - 2]
        if len(c) < 2: c = np.sort(r.uniform(0, w, 2))
        c = (c + r.uniform(0, w)) % w
        if old is not None: keep = r.random(len(old)) < 0.35; c = np.concatenate([c, old[keep]])
        c = np.sort(c); old = c
        if not m.any(): continue
        x = xx[m]; j = np.searchsorted(c, x) % len(c)
        a = r.normal(0, 1, len(c)); b = r.normal(0, 1, len(c)); off[m] = a[j]
        d = np.abs((x[:, None] - c[None, :] + w / 2) % w - w / 2); jd[m] = d.min(1)
        mid = c[j]; tilt[m] = b[j] * (((x - mid + w / 2) % w) - w / 2) / max(t, 6)
    return i, foot, top, off, jd, np.clip(tilt, -2.5, 2.5), r

def strata():
    H = W = 1024; m = 256.0 / H                               # 0.25 m a row, 0.1875 m a column
    Y = np.repeat(((np.arange(H) + 0.5) * m)[:, None], W, 1)
    # Beds lie level. What little they rise and fall they do slowly, over a hundred metres of wall.
    slow = fbm(H, W, 200, 230, 2, 0.4) * 0.55
    col = np.zeros((H, W, 3)); cl = np.zeros((H, W)); lg = np.zeros((H, W)); sl = np.zeros((H, W))
    tops = [b[0] for b in BEDS[1:]] + [300]
    ragged = slow + (np.round(noise(H, W, 1.2, 16) * 1.3) * 0.22)
    for (y0, c, k), y1 in zip(BEDS, tops):
        inn = ((Y + ragged >= y0) & (Y + ragged < y1)).astype(float)
        col += inn[..., None] * np.array(c); cl += inn * (k == 'c'); lg += inn * (k == 'l'); sl += inn * (k == 's')
    for ch in range(3): col[..., ch] = gf(col[..., ch], 0.9, 1.2)
    cl = gf(cl, 2, 2); lg = gf(lg, 2, 2); sl = gf(sl, 2, 2)
    # Colour washes down the face from the bed above, in broad curtains.
    run = col.copy()
    for r in range(H - 2, -1, -1): run[r] = run[r + 1] * 0.984 + col[r] * 0.016
    cur = sm(fbm(H, W, 90, 12, 4) + 0.7 * noise(H, W, 80, 60), -0.4, 1.7) * 0.40
    col = col * (1 - cur[..., None]) + run * cur[..., None]
    kinds = [b[2] for b in BEDS]; foots = [b[0] / m for b in BEDS]
    def kind_at(y): return kinds[max(0, np.searchsorted(foots, y, side='right') - 1)]
    big = lambda y: {'c': 30.0, 'l': 11.0, 's': 13.0}[kind_at(y)]         # rows: 7.5 m, 2.7 m, 3.2 m
    small = lambda y: {'c': 9.0, 'l': 5.0, 's': 6.0}[kind_at(y)]
    i1, f1, t1, o1, j1, w1, r1 = lay(H, W, big, 41, slow / m, (0.9, 3.6))
    i2, f2, t2, o2, j2, w2, rr = lay(H, W, small, 42, slow / m, (1.4, 6.0))
    show = sm(noise(H, W, 14, 50), -0.5, 0.9)                              # the thin beds only come out here and there
    n1 = np.random.default_rng(43).normal(0, 1, i1.max() + 2)[i1]; n2_ = np.random.default_rng(44).normal(0, 1, i2.max() + 2)[i2]
    tone = n1 * (0.050 + 0.02 * lg) + n2_ * 0.030 * (0.35 + 0.65 * show) + o1 * 0.022 + o2 * 0.012 * show
    # Relief, metres out of the wall: each bed stands out or back by its hardness, each block a little by itself.
    rel = n1 * (0.55 + 0.35 * lg) + o1 * 0.62 * (0.3 + 0.7 * cl) + w1 * 0.22 + (n2_ * 0.20 + o2 * 0.20 + w2 * 0.06) * show
    rel = gf(rel, 0.75, 0.75)
    seam = np.exp(-np.minimum(f1, t1) / 1.1) * sm(noise(H, W, 5, 46), -0.9, 0.5)
    crack = np.exp(-(j1 / 1.15) ** 2) * sm(noise(H, W, 40, 14), -0.7, 0.6) * (0.35 + 0.65 * cl)
    fine = (np.exp(-np.minimum(f2, t2) / 0.8) * 0.5 + np.exp(-(j2 / 0.8) ** 2) * 0.45) * show * sm(noise(H, W, 8, 24), -0.6, 0.9)
    # Places where a run of blocks has dropped out: square-cut, dark under the head, clean stone inside.
    gone = np.zeros((H, W)); clean = np.zeros((H, W)); q = np.random.default_rng(45); k = 0
    while k < 58:
        y0 = int(q.integers(60, H - 40)); x0 = int(q.integers(0, W)); hh = int(q.gamma(2.6, 9) + 8); ww = int(q.gamma(2.2, 14) + 8)
        if cl[y0, x0] < 0.6 or cl[min(H - 1, y0 + hh), x0] < 0.6: continue
        k += 1; steps = np.clip(np.cumsum(q.normal(0, 1.3, ww)).round(), -7, 9).astype(int); steps = np.repeat(steps[::max(3, ww // 6)], max(3, ww // 6))[:ww]
        for x in range(ww):
            a = y0; b = min(H, y0 + hh + (steps[x] if x < len(steps) else 0)); gone[a:b, (x0 + x) % W] = 1; clean[a:b, (x0 + x) % W] = q.uniform(0.85, 1.0) if x % 9 == 0 else 1
    rel -= gf(gone, 0.8, 0.8) * 1.5
    rel += fbm(H, W, 7, 9, 4) * 0.16 + fbm(H, W, 40, 40, 2) * 0.5
    rel -= seam * 0.55 + crack * 0.85 + fine * 0.30
    gy = np.gradient(rel, axis=0) / m; gx = (np.roll(rel, -1, 1) - np.roll(rel, 1, 1)) / (2 * 0.1875)
    L = np.array([0.42, 0.66, 0.62]); L /= np.linalg.norm(L)
    nz = 1 / np.sqrt(1 + gx * gx * 0.30 + gy * gy * 0.30)
    lit = (-gx * 0.55 * L[0] - gy * 0.55 * L[1] + L[2]) * nz / L[2]
    lit = np.where(lit < 1, 1 - np.tanh((1 - lit) * 1.0) * 0.50, 1 + np.tanh((lit - 1) * 1.1) * 0.42)
    # Shade under every ledge that stands out: how much higher rock overhangs this point.
    over = np.zeros((H, W))
    for d in range(1, 9): over = np.maximum(over, np.clip((np.roll(rel, -d, 0) - rel) - 0.16 * d, 0, 1.6) * (Y + d * m < 255))
    occ = np.clip(1 - 0.30 * over - 0.20 * gf(crack, 1, 1.4) - 0.14 * seam - 0.08 * fine, 0.45, 1)
    # Varnish: a few dark curtains, from under a ledge or the rim, thinning out downward. An accent, in families.
    V = np.zeros((H, W)); fam = sm(noise(1, W, 0.4, 40), 0.3, 1.5)[0]; k = 0
    starts = [58, 88, 101, 150, 173, 200, 222, 240]
    while k < 130:
        x0 = rng.integers(0, W)
        if rng.random() > 0.02 + fam[x0]: continue
        k += 1
        top = starts[rng.integers(0, len(starts))] + rng.normal(0, 1.5); ln = rng.gamma(2.6, 9.0); wd = rng.gamma(2.2, 2.4) + 1.2
        r1_ = int(top / m); r0 = int((top - ln) / m); s = rng.uniform(0.35, 0.95)
        for r in range(max(0, r0), min(H, r1_)):
            t = (r1_ - r) / max(1, r1_ - r0); w2_ = wd * (0.7 + 0.5 * np.sqrt(t)) * (1 - 0.55 * t * t); a = s * min(1, (r1_ - r) / 4) * (1 - t) ** 0.7
            xx = np.arange(int(x0 - w2_ * 2), int(x0 + w2_ * 2) + 1); g = np.exp(-((xx - x0) / w2_) ** 2) * a; V[r, xx % W] = np.maximum(V[r, xx % W], g)
    V = np.clip(gf(V, 1.5, 0.6) * (0.75 + 0.30 * fbm(H, W, 30, 2.4, 3)), 0, 1) * (0.2 + 0.8 * cl)
    hue = fbm(H, W, 40, 90, 4)
    c = col * (1 + tone[..., None]); c *= 1 + hue[..., None] * np.array([0.035, 0.012, -0.018])
    g_ = gf(gone * clean, 0.7, 0.7)[..., None]; c = c * (1 - 0.40 * g_) + np.array([0.80, 0.46, 0.28]) * 0.40 * g_
    c = c * (1 - V[..., None] * 0.62) + np.array([0.21, 0.13, 0.125]) * V[..., None] * 0.62
    c *= (0.50 + 0.50 * lit)[..., None] * occ[..., None]
    c *= 1 + 0.030 * fbm(H, W, 2.2, 2.6, 3)[..., None]
    return np.clip(c * 1.04, 0.02, 1.0), rel

# ---------------------------------------------------------------- the detail quadrants
N = 512; WR = 'wrap'
def n2(sy, sx=None): return noise(N, N, sy, sx or sy, WR)
def f2(sy, sx=None, o=5, g=0.55): return fbm(N, N, sy, sx or sy, o, g, WR)
def shade(h, L, k):
    gy = (np.roll(h, -1, 0) - np.roll(h, 1, 0)) * 0.5 * k; gx = (np.roll(h, -1, 1) - np.roll(h, 1, 1)) * 0.5 * k
    L = np.array(L, float); L /= np.linalg.norm(L)
    return np.maximum(0, (-gx * L[0] - gy * L[1] + L[2]) / np.sqrt(gx * gx + gy * gy + 1)) / L[2]
def cast(h, L, steps=20, soft=1.4):
    L = np.array(L, float); L /= np.hypot(L[0], L[1]); s = np.zeros_like(h)
    for i in range(1, steps):
        o = nd.shift(h, (-L[1] * i, -L[0] * i), order=1, mode='grid-wrap'); s = np.maximum(s, np.clip((o - h - L[2] * i) / soft, 0, 1))
    return 1 - s
def cells(n, asp=1.0, seed=1):
    """Tiling Voronoi: which cell, and the distance to its border, for blocks that fit together."""
    r = np.random.default_rng(seed); p = r.random((n, 2)) * N
    yy, xx = np.mgrid[0:N, 0:N].astype(np.float32)
    d1 = np.full((N, N), 1e9, np.float32); d2 = d1.copy(); idx = np.zeros((N, N), int)
    wy = f2(26) * 5; wx = f2(26) * 5
    for i, (py, px) in enumerate(p):
        dy = np.abs(yy + wy - py) % N; dy = np.minimum(dy, N - dy) * asp
        dx = np.abs(xx + wx - px) % N; dx = np.minimum(dx, N - dx)
        d = np.sqrt(dy * dy + dx * dx)
        c1 = d < d1; d2 = np.where(c1, d1, np.minimum(d2, d)); idx = np.where(c1, i, idx); d1 = np.where(c1, d, d1)
    return idx, d2 - d1, r
FACE = (0.50, 0.72, 0.55)
UP = (-0.60, 0.45, 0.62)
def facets(n, wy, wx, tall, tilt, r):
    """A face broken into plates: every cell its own tilted plane, taller than wide, edges bent. Tiles."""
    yy, xx = np.mgrid[0:N, 0:N].astype(float); yy = yy + wy; xx = xx + wx
    py = r.uniform(0, N, n); px = r.uniform(0, N, n); ky = r.normal(0, tilt, n); kx = r.normal(0, tilt * 1.3, n); o = r.normal(0, 1, n)
    best = np.full((N, N), 1e9); sec = best.copy(); h = np.zeros((N, N))
    for i in range(n):
        dy = (yy - py[i] + N / 2) % N - N / 2; dx = (xx - px[i] + N / 2) % N - N / 2
        d = np.hypot(dy / tall, dx); m = d < best
        sec = np.where(m, best, np.minimum(sec, d)); h = np.where(m, o[i] + dy * ky[i] + dx * kx[i], h); best = np.minimum(best, d)
    return h, sec - best

def massive():
    # Thick level beds, jointed upright into blocks of every size, some standing out and some dropped; bare stone between.
    bend = f2(150, 170, 2) * 2.0
    i, ft, tp, o, jd, ti, r = lay(N, N, lambda y: 74.0, 15, bend, (0.7, 2.8), True)
    i2, ft2, tp2, o2, jd2, ti2, _ = lay(N, N, lambda y: 21.0, 16, bend, (1.0, 4.5), True)
    part = sm(f2(46, 60, 3), 0.1, 0.9)                                        # patches that have broken small
    hard = np.random.default_rng(17).normal(0, 1, 99)
    h = hard[i % 99] * 2.0 + o * 3.4 + ti * 2.2 + (o2 * 2.2 + hard[(i2 + 40) % 99] * 1.2 + ti2 * 0.9) * part
    h = gf(h, 1.0, 1.0, WR) + f2(38, 44, 5) * 2.4 + f2(5, 6, 3) * 0.55
    bed = np.exp(-(np.minimum(ft, tp) / 1.7) ** 2) * sm(n2(14, 60), -0.8, 0.5); jo = np.exp(-(jd / 1.6) ** 2) * sm(n2(40, 16), -0.9, 0.4)
    sml = np.maximum(np.exp(-(np.minimum(ft2, tp2) / 1.2) ** 2), np.exp(-(jd2 / 1.2) ** 2)) * part
    h -= bed * 2.6 + jo * 3.2 + sml * 1.3
    a = 0.46 + 0.54 * shade(h, FACE, 0.42); a *= 0.62 + 0.38 * cast(h, FACE, 14); a *= 1 - 0.26 * np.maximum(bed, jo) - 0.12 * sml
    return a * (1 + 0.035 * hard[(i + 11) % 99] + 0.05 * n2(0.8))
def thin():
    # Beds a hand to a metre thick, each breaking back in its own blocks.
    y = np.arange(N); e = np.cumsum(r2.gamma(2.0, 6.5, 90)); e = e[e < N - 5]; e = np.append(e, N)
    wob = f2(150, 170, 2) * 2.2 + f2(4, 14, 2) * 0.5
    yy = (np.mgrid[0:N, 0:N][0] + wob) % N
    i = np.searchsorted(e, yy.ravel()).reshape(N, N) % len(e)
    foot = np.concatenate([[0], e])[i]; th = np.diff(np.concatenate([[0], e]))[i]
    f = (yy - foot) / th
    xx = np.mgrid[0:N, 0:N][1]
    depth = np.zeros((N, N)); jo = np.zeros((N, N))
    for k in range(len(e)):
        m = i == k
        t = np.diff(np.concatenate([[0], e]))[k]
        c = np.sort(r2.integers(0, N, max(3, int(N / (t * r2.uniform(2.2, 6))))))
        v = r2.normal(0, 1, len(c)); j = np.searchsorted(c, xx[m]) % len(c)
        depth[m] = v[j] * 1.5 + r2.normal(0, 1.3)
        dd = np.min(np.abs(((xx[m][:, None] - c[None, :]) + N / 2) % N - N / 2), 1) if m.any() else 0
        jo[m] = np.exp(-(dd / 1.1) ** 2)
    h = gf(depth, 0.6, 0.8, WR) + f2(24, 30, 5) * 1.5 + f2(4, 6, 3) * 0.5
    h -= np.exp(-f * th / 1.6) * 3.4 + jo * 1.8
    a = 0.36 + 0.64 * shade(h, FACE, 0.5); a *= 0.42 + 0.58 * cast(h, FACE, 12)
    a *= 1 - 0.50 * np.exp(-f * th / 1.3); a *= 1 - 0.35 * jo
    return a * (1 + 0.10 * r2.normal(0, 1, len(e))[i] + 0.05 * n2(0.8))
def stones(count, r0, r1, pw, seed, h=None, flat=0.8):
    r = np.random.default_rng(seed); h = np.zeros((N, N)) if h is None else h; tone = np.zeros((N, N))
    yy, xx = np.mgrid[-40:41, -40:41].astype(float); dens = sm(f2(60, None, 3), -1.2, 1.2); k = 0
    while k < count:
        cy, cx = r.integers(0, N, 2)
        if r.random() > 0.10 + dens[cy, cx]: continue
        k += 1
        R = r0 + (r1 - r0) * r.random() ** pw; e = r.uniform(0.68, 1.4); th = r.uniform(0, 3.14); m = min(40, int(R * 1.6) + 2)
        y = yy[40 - m:41 + m, 40 - m:41 + m]; x = xx[40 - m:41 + m, 40 - m:41 + m]
        u = (x * np.cos(th) + y * np.sin(th)) / e; v = (-x * np.sin(th) + y * np.cos(th)) * e
        # Broken rock: a few flat sides, not a ball.
        d = np.zeros_like(u)
        for a in np.sort(r.uniform(0, 6.283, r.integers(4, 8))): d = np.maximum(d, (u * np.cos(a) + v * np.sin(a)) / (R * r.uniform(0.75, 1.05)))
        ins = np.hypot(u, v) < R * 1.25
        hh = np.where((d < 1) & ins, np.minimum(1, (1 - d) * 3.0) * R * flat * (0.8 + 0.25 * (u * r.uniform(-1, 1) + v * r.uniform(-1, 1)) / R), 0)
        yi = (cy + np.arange(-m, m + 1)) % N; xi = (cx + np.arange(-m, m + 1)) % N
        q = np.ix_(yi, xi); base = h[q]; top = hh + base * 0.35
        w = hh > base * 0.65; h[q] = np.where(w & (hh > 0), top, base); tone[q] = np.where(w & (hh > 0), r.normal(0, 1), tone[q])
    return h, tone
def scree():
    g = f2(40, None, 5) * 1.6
    h, t = stones(1500, 1.5, 24, 5.0, 31)
    h = h + g
    a = 0.40 + 0.60 * shade(h, UP, 0.62); a *= 0.36 + 0.64 * cast(h, UP, 26)
    return a * (1 + 0.13 * t * (h > g + 0.5) + 0.07 * f2(8) + 0.06 * n2(0.8))
def sand():
    yy, xx = np.mgrid[0:N, 0:N].astype(float)
    ph = (yy * 26 + xx * 7) / N * 2 * np.pi + f2(60, None, 3) * 3.2
    rip = np.sin(ph) * 0.5 + 0.25 * np.sin(2 * ph + 1); rip *= sm(f2(70, None, 3), -0.5, 1.0) * 1.5
    h, t = stones(420, 0.9, 6, 4.0, 77)
    # Low desert scrub: soft grey tufts with a shadow each.
    r = np.random.default_rng(12); s = np.zeros((N, N)); den = sm(f2(55, None, 3), -0.6, 1.3)
    k = 0
    while k < 150:
        cy, cx = r.integers(0, N, 2)
        if r.random() > den[cy, cx]: continue
        k += 1; R = r.uniform(3, 9); m = 14
        y, x = np.mgrid[-m:m + 1, -m:m + 1].astype(float); d = np.hypot(x, y) / R
        b = np.clip(1 - d ** 2, 0, 1) ** 0.5 * R * 0.9 * (0.7 + 0.5 * r.random((2 * m + 1, 2 * m + 1)))
        q = np.ix_((cy + np.arange(-m, m + 1)) % N, (cx + np.arange(-m, m + 1)) % N); s[q] = np.maximum(s[q], np.where(d < 1, b, 0))
    H = h + s + rip + f2(30, None, 5) * 1.0
    a = 0.46 + 0.54 * shade(H, UP, 0.5); a *= 0.42 + 0.58 * cast(H, UP, 22)
    a *= 1 - 0.10 * (s > 1)
    return a * (1 + 0.08 * t * (h > 0.5) + 0.04 * f2(16) + 0.035 * n2(0.8))
r2 = np.random.default_rng(88)
def lvl(a, mean=0.5, spread=0.165, dark=0.75):
    """Every map at the same brightness and contrast, so the shader's sums hold for all four."""
    lo, hi = np.percentile(a, [0.3, 99.7]); a = np.clip(a, lo, hi); a = (a - a.mean()) / a.std()
    a = np.where(a < 0, -np.tanh(-a * dark) / dark, a); return np.clip((a - a.mean()) * spread + mean, 0, 1)     # deep cracks are shade, not ink

def put(name, im, q):
    b = io.BytesIO(); im.save(b, 'WEBP', quality=q, method=6); s = base64.b64encode(b.getvalue()).decode()
    print(name, im.size, 'q', q, len(s) // 1024, 'KB'); return "var %s = 'data:image/webp;base64,%s';\n" % (name, s)

if __name__ == '__main__':
    c, rel = strata()
    S = Image.fromarray((c * 255 + 0.5).astype(np.uint8))
    D = np.zeros((1024, 1024))
    for f, (y, x) in ((massive, (0, 0)), (thin, (0, 512)), (scree, (512, 0)), (sand, (512, 512))):
        D[y:y + 512, x:x + 512] = lvl(f())
    D = Image.fromarray((D * 255 + 0.5).astype(np.uint8), 'L')
    S.transpose(Image.FLIP_TOP_BOTTOM).save(os.path.join(WORK, 'strata.png')); D.save(os.path.join(WORK, 'detail.png'))
    js = "'use strict';\n/* Made by tools/scene/canyon/gen_rock.py. Do not edit. */\n"
    js += put('TEXC_STRATA', S, 74) + put('TEXC_DETAIL', D.convert('RGB'), 66)
    open(os.path.join(PAGE, 'texrock.js'), 'w').write(js)

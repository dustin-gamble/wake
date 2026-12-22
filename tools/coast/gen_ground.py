#!/usr/bin/python3
"""Coast Flight ground textures: two tiling 512x512 RGBA maps, packed as grey quadrants (see land.js).

  DETAIL (one tile = 83.3 m)   R meadow  G coastal scrub from above  B massive jointed rock (side on)  A bedded rock (side on)
  MACRO  (one tile = 667 m on the ground, 250 m on a cliff)
                               R where scrub grows (drainage)  G bare earth and paths  B broad tone  A cliff strata and stains
Row index = +z on the ground (sun from -x, +z) and = height on a cliff (sun from above and +z).
"""
import sys, os, io, base64, tempfile, numpy as np
from scipy import ndimage as nd
from PIL import Image
HERE = os.path.dirname(os.path.abspath(__file__))
PAGE = os.environ.get('COAST_PAGE') or os.path.join(HERE, '..', '..', 'app', 'src', 'main', 'assets', 'coastflight')
WORK = os.environ.get('COAST_WORK') or os.path.join(tempfile.gettempdir(), 'coast-art')   # previews, never the repo
os.makedirs(WORK, exist_ok=True)
N = 512
rng = np.random.default_rng(4711)
W = 'wrap'
def g(a, s): return nd.gaussian_filter(a, s, mode=W)
def norm(a): a = a - a.mean(); return a / (a.std() + 1e-9)
def noise(s, asp=(1, 1), n=N):  # smooth tiling noise, feature size about s px
    return norm(nd.gaussian_filter(rng.standard_normal((n, n)), (s * asp[0], s * asp[1]), mode=W))
def fbm(s, o=5, gain=0.55, asp=(1, 1)):
    a = np.zeros((N, N)); k = 1.0
    for i in range(o):
        a += noise(max(0.45, s / 2 ** i), asp) * k; k *= gain
    return norm(a)
def warp(a, dy, dx, order=1):
    yy, xx = np.mgrid[0:N, 0:N].astype(float)
    return nd.map_coordinates(a, [yy + dy, xx + dx], order=order, mode='grid-wrap')
def shade(h, L, k=1.0):  # h in px units
    gy = (np.roll(h, -1, 0) - np.roll(h, 1, 0)) * 0.5 * k; gx = (np.roll(h, -1, 1) - np.roll(h, 1, 1)) * 0.5 * k
    n = np.sqrt(gx * gx + gy * gy + 1); L = np.array(L, float); L /= np.linalg.norm(L)
    return np.maximum(0, (-gx * L[0] - gy * L[1] + L[2]) / n)
def cast(h, L, steps=26):  # soft shadow: walk toward the sun. L = (col, row, up)
    L = np.array(L, float); L /= np.hypot(L[0], L[1]); s = np.zeros_like(h)
    for i in range(1, steps):
        o = nd.shift(h, (-L[1] * i, -L[0] * i), order=1, mode='grid-wrap'); s = np.maximum(s, np.clip((o - h - L[2] * i) / 1.6, 0, 1))
    return 1 - s
def to01(a, lo=0.5, hi=99.5, mean=None):
    l, h = np.percentile(a, [lo, hi]); a = np.clip((a - l) / (h - l), 0, 1)
    if mean: 
        for _ in range(6): a = a ** (np.log(mean) / np.log(max(1e-3, a.mean())))
    return a
SUN = (-0.66, 0.42, 0.62)      # over the sea and ahead
FACE = (0.45, 0.75, 0.55)      # on a cliff face: from ahead (+z), above, and out of the rock

def domes(n, r0, r1, pw, squash=0.8, seed=1):
    r = np.random.default_rng(seed); h = np.zeros((N, N)); idc = np.zeros((N, N))
    yy, xx = np.mgrid[-40:41, -40:41].astype(float)
    dens = fbm(60, 3); dens = (dens - dens.min()) / (dens.max() - dens.min()); k = 0
    while k < n:
        cy, cx = r.integers(0, N, 2)
        if r.random() > 0.25 + 0.9 * dens[cy, cx]: continue
        k += 1
        R = r0 + (r1 - r0) * r.random() ** pw; e = r.uniform(0.72, 1.35); th = r.uniform(0, 3.14); m = int(R * 1.5) + 2
        y = yy[40 - m:41 + m, 40 - m:41 + m]; x = xx[40 - m:41 + m, 40 - m:41 + m]
        u = (x * np.cos(th) + y * np.sin(th)) / e; v = (-x * np.sin(th) + y * np.cos(th)) * e
        a = np.arctan2(v, u); lob = 1 + 0.16 * np.sin(a * 3 + r.uniform(0, 6)) + 0.1 * np.sin(a * 5 + r.uniform(0, 6))
        d = np.sqrt(u * u + v * v) / (R * lob); hh = np.where(d < 1, np.sqrt(np.clip(1 - d ** 2.2, 0, 1)) * R * squash, 0)
        iy = (cy + np.arange(-m, m + 1)) % N; ix = (cx + np.arange(-m, m + 1)) % N; I = np.ix_(iy, ix)
        t = hh > h[I]; h[I] = np.where(t, hh, h[I]); idc[I] = np.where(t & (hh > 0), r.random(), idc[I])
    return h, idc

# ---- DETAIL ----
def meadow():
    t, _ = domes(5200, 1.6, 5.2, 2.0, 0.55, 5)
    h = t * 0.6 + noise(0.8) * 0.35 + noise(2.0) * 0.5
    s = shade(h, SUN, 0.75) * (0.6 + 0.4 * cast(h, SUN, 8))
    a = norm(s) * 0.55 + norm(fbm(26, 4)) * 0.55 + norm(fbm(7, 3)) * 0.35
    # a few shrubs and thistles standing in the grass
    b, _ = domes(170, 2.5, 8, 2.2, 0.8, 9); bs = shade(b + noise(1.1) * 0.5 * (b > 0), SUN, 0.8)
    a = a - 1.0 * g(1 - cast(b, SUN, 10), 0.6) * (b < 0.5) + (b > 0.5) * ((bs - bs.mean()) * 2.2 - 0.9 - a)
    return to01(a, 0.3, 99.8, 0.5)
def scrub():
    h, i = domes(2600, 3.5, 17, 2.4, 0.95, 21); h2, i2 = domes(4200, 1.8, 6, 1.5, 0.9, 22)
    h = np.maximum(h, h2); leaf = noise(0.75) * 0.55 + noise(1.7) * 0.8
    hh = h + leaf * np.clip(h / 3, 0, 1); s = shade(hh, SUN, 0.95); c = cast(h, SUN, 26)
    ao = np.clip(0.55 + (h - g(h, 7)) * 0.07, 0.15, 1.15)
    a = (0.25 + s * (0.25 + 0.75 * c)) * ao * (0.72 + 0.56 * i) * (0.92 + 0.12 * norm(leaf).clip(-2, 2))
    a = np.where(h < 0.5, 0.30 + 0.05 * noise(2) - 0.2 * (1 - c), a)
    return to01(a, 0.5, 99.6, 0.44)
def cells(n, ay, ax, wob, seed):
    """Warped Voronoi cells: distance to the nearest edge, a random number and two random tilts per cell, and the offset inside it."""
    r = np.random.default_rng(seed); P = r.uniform(0, N, (n, 2)); yy, xx = np.mgrid[0:N, 0:N].astype(float)
    wy = yy + fbm(26, 4) * wob; wx = xx + fbm(26, 4) * wob; d1 = np.full((N, N), 1e9); d2 = d1.copy(); o = [np.zeros((N, N)) for _ in range(5)]
    for py, px in P:
        dy = (wy - py + N / 2) % N - N / 2; dx = (wx - px + N / 2) % N - N / 2; d = np.hypot(dy * ay, dx * ax)
        m = d < d1; d2 = np.where(m, d1, np.minimum(d2, d)); d1 = np.where(m, d, d1)
        for k, v in enumerate((r.uniform(-1, 1), r.normal(), r.normal(), dy, dx)): o[k] = np.where(m, v, o[k])
    return d2 - d1, o
def bedded():
    # beds of every thickness, hard ones standing out as ledges and broken into blocks, soft ones weathered back to crumbling slopes
    r = np.random.default_rng(8); wv = fbm(110, 2) * 5.0 + fbm(30, 3) * 1.3; yy, xx = np.mgrid[0:N, 0:N].astype(float); Y = (yy + wv) % N; X = xx + fbm(20, 3) * 2.2
    h = np.zeros((N, N)); tone = h.copy(); soft = h.copy(); cr = h.copy(); y = 0; hard = True
    while y < N:
        th = int(r.choice([2, 3, 5, 8, 12, 18, 28], p=[.14, .20, .22, .18, .13, .08, .05])); th = min(th, N - y) if N - y > 3 else N - y; hard = (not hard) if r.random() < 0.75 else hard
        m = (Y >= y) & (Y < y + th); f = np.clip((Y - y) / max(1, th), 0, 1); p = r.uniform(1.5, 5.5) if hard else r.uniform(-3.5, 0.5); t = r.uniform(-1, 1)
        if hard and th > 2:
            x = r.uniform(0, 40); js = []; 
            while x < N + 40: js.append(x); x += th * r.uniform(0.9, 3.6) + 5
            js = np.array(js); k = np.searchsorted(js, X % N); q = r.normal(0, 1, len(js) + 2); q2 = r.uniform(-1, 1, len(js) + 2); q3 = r.random(len(js) + 2)
            dj = np.minimum(np.abs((X % N) - js[np.clip(k, 0, len(js) - 1)]), np.abs((X % N) - js[np.clip(k - 1, 0, len(js) - 1)])); v = p + q[k] * 1.1 - 4.5 * (q3[k] < 0.13) + 0.9 * np.sin(np.pi * f) ** 0.6 + q2[k] * 0.02 * (X % 37 - 18)
            h = np.where(m, v, h); cr = np.where(m, np.clip(1 - dj / 1.3, 0, 1), cr); tone = np.where(m, t + 0.35 * q2[k], tone)
        else: h = np.where(m, p + 1.4 * f, h); tone = np.where(m, t * 0.7 + 0.25, tone); soft = np.where(m, 1.0, soft)
        y += th
    flute = fbm(9, 3, asp=(5.5, 0.9)); worn = to01(fbm(46, 3)); h = nd.gaussian_filter(h, (0.55, 0.9), mode=W); h = h * (0.35 + 0.95 * worn) + flute * 1.0 + fbm(40, 3) * 3.4 + fbm(9, 4) * 1.0 + noise(1.0) * (0.22 + 0.35 * soft) - cr * 1.3 * worn
    s = shade(h, FACE, 0.60); c = cast(h, (0.45, 0.8, 0.8), 14)
    o = (0.27 + s * (0.34 + 0.66 * c)) * np.clip(0.78 + (h - g(h, 6)) * 0.055, 0.4, 1.25)
    o = o * (1 + 0.13 * tone) * (1 + 0.08 * flute.clip(-2, 2)) * (1 + 0.06 * fbm(60, 3)); return to01(o, 0.4, 99.7, 0.47)
def massive():
    # granite and basalt: steep slabs and buttresses split by near-vertical joints, stepped, rough, streaked by water
    e, (ti, tx, ty, dy, dx) = cells(46, 0.30, 1.2, 4.5, 72); e2, (ti2, tx2, ty2, dy2, dx2) = cells(300, 0.40, 1.15, 3.6, 73)
    k2 = to01(fbm(44, 3)) ** 1.6; cr = np.clip(1 - e / 2.6, 0, 1) * (to01(fbm(30, 2)) > 0.55)
    rib = 1 - np.abs(fbm(15, 4, 0.6, asp=(3.4, 0.8))).clip(0, 2.2); rib2 = 1 - np.abs(fbm(6, 3, 0.6, asp=(1.7, 0.9))).clip(0, 2.2)
    h = ti * 3.4 + (tx * dx * 1.2 + ty * dy * 0.4) * 0.11 + (ti2 * 1.0 + (tx2 * dx2 + ty2 * dy2 * 0.5) * 0.09) * k2 * 1.2 + rib * 3.4 + rib2 * 1.7 + fbm(26, 6, 0.66) * 4.6 + noise(1.0) * 0.36 - cr * 1.6
    h = nd.gaussian_filter(h, 0.6, mode=W); s = shade(h, FACE, 0.55); c = cast(h, (0.45, 0.8, 0.75), 20); st = fbm(5, 3, asp=(9, 0.8))
    o = (0.27 + s * (0.32 + 0.68 * c)) * np.clip(0.8 + (h - g(h, 7)) * 0.045, 0.4, 1.2) * (1 + 0.10 * ti) * (1 + 0.07 * fbm(50, 3)) * (1 + 0.07 * st.clip(-2, 2)); return to01(o, 0.4, 99.7, 0.47)
# ---- MACRO ----
def drainage():
    h = fbm(70, 6, 0.5); yy, xx = np.mgrid[0:N, 0:N]
    o = np.argsort(-h, axis=None); acc = np.ones(N * N); H = h.ravel(); nb = [(-1, 0), (1, 0), (0, -1), (0, 1), (-1, -1), (-1, 1), (1, -1), (1, 1)]
    best = np.full((N, N), -1); bv = np.zeros((N, N))
    for dy, dx in nb:
        dd = (h - np.roll(h, (-dy, -dx), (0, 1))) / np.hypot(dy, dx); m = dd > bv; bv = np.where(m, dd, bv); best = np.where(m, ((yy + dy) % N) * N + (xx + dx) % N, best)
    B = best.ravel()
    for i in o:
        j = B[i]
        if j >= 0: acc[j] += acc[i]
    return h, np.log(acc).reshape(N, N)
def macro():
    h, acc = drainage(); ch = g(np.clip(acc - 2.6, 0, 4), 1.1); ch = ch / ch.max(); wide = g(np.clip(acc - 3.6, 0, 4), 4); wide /= wide.max()
    veg = 0.95 * norm(fbm(46, 4)) + 0.8 * norm(fbm(12, 4)) + 3.4 * wide + 2.2 * ch - 0.35 * norm(h); R = to01(veg, 1, 99, 0.5)
    # bare earth: scars on the ridges, and tracks that wander across the slope
    sc = np.clip(norm(fbm(15, 5)) + 0.5 * norm(h) - 1.35, 0, 1.2); tr = np.zeros((N, N)); r = np.random.default_rng(12)
    for k in range(5):
        y, x = r.uniform(0, N, 2); a = r.uniform(0, 6.28); w = r.uniform(0.7, 1.4) if k > 1 else 1.7; L = int(r.uniform(300, 900))
        for i in range(L):
            a += r.normal(0, 0.06) + 0.012 * np.sin(i / 37.0 + k); y += np.sin(a); x += np.cos(a)
            tr[int(y) % N, int(x) % N] += w
    tr = np.clip(g(tr, 0.8) * 2.6, 0, 1); G = np.clip(to01(sc, 0, 99.8) * 0.85 + tr * (0.55 + 0.45 * to01(fbm(20, 3))), 0, 1)
    B = to01(shade(h * 9, SUN, 0.5) * 1.0 + 0.10 * norm(fbm(90, 3)) + 0.05 * norm(fbm(9, 3)) - 0.12 * ch, 0.5, 99.5, 0.5)
    row = np.zeros(N); y = 0; r = np.random.default_rng(31)
    while y < N:
        th = int(r.choice([8, 14, 22, 36, 60])); row[y:y + th] = r.uniform(-1, 1); y += th
    st = nd.gaussian_filter1d(row, 1.6, mode=W)[:, None] * np.ones((1, N)); st = warp(st, fbm(90, 3) * 9 + fbm(22, 3) * 3, 0 * st)
    streak = fbm(5, 3, asp=(9, 0.8)); blot = fbm(40, 4); A = to01(st * 0.8 + 0.45 * streak * to01(fbm(60, 2)) + 0.5 * blot, 0.5, 99.5, 0.5)
    return R, G, B, A

def pack(ch, name, q):
    a = np.zeros((N * 2, N * 2), np.uint8)
    for i, c in enumerate(ch): a[(i >> 1) * N:(i >> 1) * N + N, (i & 1) * N:(i & 1) * N + N] = np.clip(c * 255 + 0.5, 0, 255)
    im = Image.fromarray(a, 'L'); im.save(os.path.join(WORK, name + '.png')); b = io.BytesIO(); im.convert('RGB').save(b, 'WEBP', quality=q, method=6); print(name, len(b.getvalue()) // 1024, 'KB', [round(float(c.mean()), 2) for c in ch], [round(float(c.std()), 2) for c in ch]); return base64.b64encode(b.getvalue()).decode()
os.chdir(os.path.dirname(os.path.abspath(__file__)))
d = pack([meadow(), scrub(), massive(), bedded()], 'detail', 72); m = pack(macro(), 'macro', 74)
open(os.path.join(PAGE, 'texland.js'), 'w').write("'use strict';\n\n/* Ground textures for Coast Flight, painted by tools/coast/gen_ground.py. Grey quadrants, packed to RGBA on the GPU by land.js. */\nvar TEX_LAND_DETAIL = 'data:image/webp;base64," + d + "';\nvar TEX_LAND_MACRO = 'data:image/webp;base64," + m + "';\n")

#!/usr/bin/python3
"""CANYON DRIVE's rock and road, seen from the ground (see land.js in assets/drive). Everything is made here; no pictures are read.

  TEXD_WALL   1024 x 1024 colour, side on, 40 m each way, tiling both ways: sandstone laid down as dunes - sweeping cross-beds,
              sheets that have flaked off in curves, pockets, a few long cracks, varnish running down.
  TEXD_NEAR   four 512 x 512 greys packed as quadrants, all tiling:
              R the same rock close to, 5 m a tile (side on)       G the road, 8 m across and 8 m along: two ruts, tyre marks, stones
              B gravel and small stones, 4 m a tile (from above)   A dried mud and blown sand, 4 m a tile (from above)

The loaders do not flip: row 0 of a picture is v = 0. In the side-on maps row 0 is the TOP."""
import sys, os, io, base64, tempfile, numpy as np
from scipy import ndimage as nd
from PIL import Image
HERE = os.path.dirname(os.path.abspath(__file__))
PAGE = os.environ.get('DRIVE_PAGE') or os.path.join(HERE, '..', '..', '..', 'app', 'src', 'main', 'assets', 'drive')
WORK = os.environ.get('DRIVE_WORK') or os.path.join(tempfile.gettempdir(), 'drive-art')      # previews, never the repo
os.makedirs(WORK, exist_ok=True)
rng = np.random.default_rng(4410)

def gf(a, sy, sx): return nd.gaussian_filter(a, (sy, sx), mode='wrap')
def nrm(a): a = a - a.mean(); return a / (a.std() + 1e-9)
def noise(n, sy, sx=None): return nrm(gf(rng.standard_normal((n, n)), sy, sx or sy))
def fbm(n, sy, sx=None, o=5, g=0.55):
    a = np.zeros((n, n)); k = 1.0; sx = sx or sy
    for i in range(o): a += noise(n, max(0.45, sy / 2 ** i), max(0.45, sx / 2 ** i)) * k; k *= g
    return nrm(a)
def sm(a, lo, hi): t = np.clip((a - lo) / (hi - lo), 0, 1); return t * t * (3 - 2 * t)
def shade(h, L, k):
    gy = (np.roll(h, -1, 0) - np.roll(h, 1, 0)) * 0.5 * k; gx = (np.roll(h, -1, 1) - np.roll(h, 1, 1)) * 0.5 * k
    L = np.array(L, float); L /= np.linalg.norm(L)
    return np.maximum(0, (-gx * L[0] - gy * L[1] + L[2]) / np.sqrt(gx * gx + gy * gy + 1)) / L[2]
def cast(h, L, steps=20, soft=1.4):
    L = np.array(L, float); L /= np.hypot(L[0], L[1]); s = np.zeros_like(h)
    for i in range(1, steps):
        o = nd.shift(h, (-L[1] * i, -L[0] * i), order=1, mode='grid-wrap'); s = np.maximum(s, np.clip((o - h - L[2] * i) / soft, 0, 1))
    return 1 - s

# ---------------------------------------------------------------- the wall
def wall():
    n = 1024; px = n / 40.0                                   # pixels a metre
    yy, xx = np.mgrid[0:n, 0:n].astype(float)
    # Sets of dunes, one laid over the next: a boundary each, gently rolling.
    th = np.array([6.4, 3.1, 8.2, 4.6, 2.4, 7.1, 3.4, 4.8]); th = th / th.sum() * n; e = np.concatenate([[0], np.cumsum(th)])
    roll = gf(rng.standard_normal((n, n)), 120, 90); roll = nrm(roll) * 15 + nrm(gf(rng.standard_normal((n, n)), 60, 34)) * 4
    p = (yy + roll) % n
    i = np.clip(np.searchsorted(e, p.ravel(), side='right').reshape(n, n) - 1, 0, len(th) - 1)
    down = (p - e[i]) / th[i]                                   # 0 at the top of its set, 1 at its foot
    dm = (e[i + 1] - p) / px                                   # metres over its foot
    k = np.array([3, -4, 2, 5, -3, -2, 4, -5])[i]              # how many bands it goes through along a tile
    fr = np.array([2.6, 3.8, 2.0, 3.0, 5.0, 2.3, 3.6, 2.9])[i]
    wig = fbm(n, 70, 80, 3) * 0.55 + fbm(n, 12, 26, 3) * 0.10
    # A dune's front: steep at the top of the set and flattening out along its foot.
    sweep = -np.log(1 + dm * 0.9) * np.sign(k) * 1.6
    ph = 2 * np.pi * (k * xx / n * 4 + fr * (p - e[i]) / px * 0.55 + sweep + wig)
    lam = np.sin(ph) * 0.6 + np.sin(ph * 2.7 + 1.3) * 0.3 + np.sin(ph * 0.41 + 0.6) * 0.5
    amp = sm(fbm(n, 60, 90, 3), -1.5, 0.8)
    lam *= 0.25 + 0.75 * amp
    hard = np.array([0.5, -0.6, 0.9, 0.0, -1.1, 0.7, -0.3, 0.2])[i]
    # Sheets come off in curves: each contour of a slow swell is the edge of one.
    sw = fbm(n, 105, 120, 3); sheets = np.zeros((n, n))
    for t in (-0.75, 0.25, 1.15):
        a = sw + 0.22 * fbm(n, 22, 26, 3); s = sm(a, t - 0.012, t + 0.05); sheets += s
    foot = np.exp(-dm * px / 5.0) * sm(noise(n, 20, 60), -0.9, 0.6)      # the soft parting under each set, eaten back
    # Pockets, in crowds, along the softer sets.
    pk = np.zeros((n, n)); den = sm(fbm(n, 70, 100, 2), 0.35, 1.5) * (0.35 + 0.65 * (hard < 0.3)); q = np.random.default_rng(9); c = 0
    while c < 330:
        cy, cx = q.integers(0, n, 2)
        if q.random() > den[cy, cx]: continue
        c += 1; r = 2.5 + 15 * q.random() ** 2.6; m = int(r * 2) + 2; y, x = np.mgrid[-m:m + 1, -m:m + 1].astype(float)
        d = np.hypot(x / (r * q.uniform(1.0, 1.7)), y / (r * q.uniform(0.6, 0.95))); b = np.clip(1 - d ** 2.4, 0, 1)
        ix = np.ix_((cy + np.arange(-m, m + 1)) % n, (cx + np.arange(-m, m + 1)) % n); pk[ix] = np.maximum(pk[ix], b * r / 15)
    # Long cracks, wandering down.
    ck = np.zeros((n, n)); q = np.random.default_rng(12)
    for c in range(9):
        x = q.uniform(0, n); y0 = q.integers(0, n); ln = int(q.uniform(160, 620)); wd = q.uniform(0.7, 1.9); v = q.normal(0, .25)
        for t in range(ln):
            v = np.clip(v * 0.985 + q.normal(0, 0.085), -0.8, 0.8); x += v
            if q.random() < 0.012: x += q.choice([-1, 1]) * q.uniform(3, 9)
            a = np.arange(int(x) - 5, int(x) + 7); g = np.exp(-((a - x) / wd) ** 2) * min(1, t / 40, (ln - t) / 60); ck[(y0 + t) % n, a % n] = np.maximum(ck[(y0 + t) % n, a % n], g)
    rel = hard * 6 + sheets * 2.6 + gf(lam, 0.7, 0.7) * 2.6 - foot * 8 - pk * 13 - ck * 3.5 + fbm(n, 26, 30, 5) * 3.4 + fbm(n, 5, 5, 3) * 0.6
    L = (-0.46, -0.70, 0.62)
    a = 0.42 + 0.58 * shade(rel, L, 0.40); a *= 0.55 + 0.45 * cast(gf(rel, 0.8, 0.8), L, 22, 3.0); a *= 1 - 0.34 * foot - 0.24 * np.clip(pk, 0, 1) - 0.20 * ck
    a = np.where(a > 0.86, 0.86 + np.tanh((a - 0.86) * 1.6) * 0.42, a)      # an edge that catches the light is not a white line
    cols = np.array([[.80, .44, .27], [.73, .36, .22], [.86, .53, .34], [.78, .41, .25], [.66, .32, .21], [.84, .49, .31], [.75, .40, .27], [.81, .47, .31]])
    col = cols[i]
    for ch in range(3): col[..., ch] = gf(col[..., ch], 1.5, 1.5)
    pale = np.array([.93, .69, .49]); red = np.array([.58, .25, .165])
    w1 = np.clip(lam, 0, 1.2)[..., None] * 0.42; w2 = np.clip(-lam, 0, 1.2)[..., None] * 0.46
    col = col * (1 - w1) + pale * w1; col = col * (1 - w2) + red * w2
    # Fresh stone where a sheet has gone lately is paler; iron bleeds through elsewhere.
    fresh = sm(sw + 0.2 * fbm(n, 18, 18, 3), 1.16, 1.22); col = col * (1 - 0.22 * fresh[..., None]) + pale * 0.22 * fresh[..., None]
    hue = fbm(n, 60, 80, 4)[..., None]; col = col * (1 + hue * np.array([.030, -.014, -.045]))
    # Varnish: curtains of it, dark and faintly blue, from under a ledge or a brow.
    st = nrm(gf(rng.standard_normal((n, n)), 60, 1.6)) * 0.6 + nrm(gf(rng.standard_normal((n, n)), 110, 5)) * 0.7 + nrm(gf(rng.standard_normal((n, n)), 40, 0.8)) * 0.25
    cur = sm(nrm(gf(rng.standard_normal((n, n)), 150, 46)), -0.1, 1.5); V = sm(st, 0.2, 1.7) * (0.12 + 0.88 * cur) * (1 - 0.5 * fresh)
    V = np.clip(gf(V, 1.2, 0.5), 0, 1)[..., None]
    col = col * (1 - V * 0.66) + np.array([.17, .115, .12]) * V * 0.66
    # And pale salts, thinner and fewer.
    W = (sm(nrm(gf(rng.standard_normal((n, n)), 70, 2.2)), 1.5, 2.6) * cur)[..., None]; col = col * (1 - W * .3) + np.array([.92, .80, .68]) * W * .3
    c = col * a[..., None] * (1 + 0.035 * fbm(n, 1.6, 1.8, 3)[..., None])
    g = c.mean(-1, keepdims=True); return np.clip((g + (c - g) * 0.90) * 1.06, 0.02, 1)

# ---------------------------------------------------------------- close to
N = 512
FACE = (-0.46, -0.70, 0.55)
UP = (-0.62, -0.42, 0.62)
def lvl(a, mean=0.5, spread=0.165, dark=0.75):
    """Every map at the same brightness and contrast, so the shader's sums hold for all four."""
    lo, hi = np.percentile(a, [0.3, 99.7]); a = np.clip(a, lo, hi); a = (a - a.mean()) / a.std()
    a = np.where(a < 0, -np.tanh(-a * dark) / dark, a); return np.clip((a - a.mean()) * spread + mean, 0, 1)
def close():
    yy, xx = np.mgrid[0:N, 0:N].astype(float)
    w = fbm(N, 60, 70, 3) * 9 + fbm(N, 12, 20, 3) * 1.6
    ph = 2 * np.pi * ((yy + w) * 17 + xx * 4) / N; lam = np.sin(ph) + 0.5 * np.sin(ph * 2.0 + 2) * sm(fbm(N, 50), -0.6, 0.8)
    sw = fbm(N, 60, 66, 4); sheets = sum(sm(sw + .12 * fbm(N, 9, 11, 3), t - .02, t + .02) for t in (-1.0, -0.2, 0.5, 1.2))
    ck = np.exp(-np.abs(fbm(N, 44, 30, 4)) * 26) * sm(noise(N, 46), 0.1, 1.2)
    h = lam * 0.9 * (0.3 + 0.7 * sm(fbm(N, 60), -1, 1)) + sheets * 4.2 - ck * 4.5 + fbm(N, 14, 16, 5) * 2.0 + noise(N, 0.8) * 0.16
    a = 0.44 + 0.56 * shade(h, FACE, 0.55); a *= 0.55 + 0.45 * cast(h, FACE, 14, 2.0)
    return a * (1 - 0.35 * ck) * (1 + 0.03 * noise(N, 0.7) + 0.05 * lam)
def stones(count, r0, r1, pw, seed, h, flat=0.8, only=None):
    r = np.random.default_rng(seed); tone = np.zeros((N, N)); up = np.zeros((N, N)); k = 0
    yy, xx = np.mgrid[-60:61, -60:61].astype(float)
    while k < count:
        cy, cx = r.integers(0, N, 2)
        if only is not None and r.random() > only[cy, cx]: continue
        k += 1; R = r0 + (r1 - r0) * r.random() ** pw; e = r.uniform(0.72, 1.35); th = r.uniform(0, 3.14); m = min(60, int(R * 1.7) + 2)
        y = yy[60 - m:61 + m, 60 - m:61 + m]; x = xx[60 - m:61 + m, 60 - m:61 + m]
        u = (x * np.cos(th) + y * np.sin(th)) / e; v = (-x * np.sin(th) + y * np.cos(th)) * e; d = np.zeros_like(u)
        for a in np.sort(r.uniform(0, 6.283, r.integers(5, 9))): d = np.maximum(d, (u * np.cos(a) + v * np.sin(a)) / (R * r.uniform(0.78, 1.05)))
        ins = np.hypot(u, v) < R * 1.25
        hh = np.where((d < 1) & ins, np.minimum(1, (1 - d) * 2.4) * R * flat * (0.85 + 0.22 * (u * r.uniform(-1, 1) + v * r.uniform(-1, 1)) / R), 0)
        ix = np.ix_((cy + np.arange(-m, m + 1)) % N, (cx + np.arange(-m, m + 1)) % N); w = hh > up[ix] * 0.8; up[ix] = np.where(w & (hh > 0), hh, up[ix]); tone[ix] = np.where(w & (hh > 0), r.normal(0, 1), tone[ix])
    return h + up, tone, up > 0.3
def road():
    n = N; px = n / 8.0; yy, xx = np.mgrid[0:n, 0:n].astype(float); X = (xx - n / 2) / px          # metres off its middle
    wob = 0.10 * np.sin(yy / n * 2 * np.pi + 1) + 0.05 * np.sin(yy / n * 6 * np.pi)
    h = fbm(n, 34, 34, 5) * 1.5 + fbm(n, 4, 4, 3) * 0.5; rut = np.zeros((n, n)); tread = np.zeros((n, n))
    for s in (-1, 1):
        for off, dep, wd in ((0, 1.0, 0.27), (0.42 * s, 0.35, 0.20)):
            d = np.abs(X - s * 0.86 - off - wob); r = 1 - sm(d, wd * 0.72, wd * 1.25); rut = np.maximum(rut, r * dep)
            # A knobbly tyre's print: blocks across, a row each side of the middle, half a step apart.
            t = ((yy / n * 40 + (X - s * 0.86 - off - wob > 0) * 0.5) % 1); b = sm(np.abs(t - 0.5), 0.13, 0.24) * (np.abs(d - wd * 0.42) < wd * 0.30); tread = np.maximum(tread, gf(b.astype(float), 0.8, 0.8) * r * dep)
    keep = 0.45 + 0.55 * sm(fbm(n, 26, 26, 3), -0.7, 0.6)
    h = h * (1 - 0.6 * rut) - rut * 6.0 - tread * 2.6 * keep
    for s in (-1, 1):                                           # what the wheels have pushed out lies along the ruts
        d = X - s * 0.86 - wob
        for e in (-1, 1): h += np.exp(-((d - e * 0.42) / 0.10) ** 2) * 2.4 * (0.5 + 0.5 * sm(fbm(n, 12, 6, 3), -1, 1))
    den = np.clip(0.10 + 1.0 * sm(np.abs(X), 1.4, 2.7) + 0.6 * np.exp(-(X / 0.35) ** 2), 0, 1) * (1 - 0.95 * sm(rut, 0.2, 0.6))
    h, t, st = stones(620, 1.3, 11, 3.2, 21, h, 0.8, den)
    a = 0.44 + 0.56 * shade(h, UP, 0.42); a *= 0.46 + 0.54 * cast(h, UP, 20, 1.8)
    return a * (1 + 0.12 * t * st) * (1 + 0.16 * rut * (1 - st)) * (1 + 0.04 * noise(n, 0.7))       # packed dust in the ruts is paler than what lies loose
def gravel():
    h = fbm(N, 40, None, 5) * 2.0 + fbm(N, 3, None, 2) * 0.4
    h, t, st = stones(900, 1.4, 34, 4.6, 31, h)
    a = 0.40 + 0.60 * shade(h, UP, 0.46); a *= 0.40 + 0.60 * cast(h, UP, 30, 2.0)
    return a * (1 + 0.13 * t * st + 0.05 * fbm(N, 8) + 0.05 * noise(N, 0.7))
def mud():
    # Sand blown over mud that dried and cracked: plates in the hollows, ripples on the rest.
    r = np.random.default_rng(5); p = r.random((130, 2)) * N; yy, xx = np.mgrid[0:N, 0:N].astype(np.float32); wy = fbm(N, 18, None, 3) * 4; wx = fbm(N, 18, None, 3) * 4
    d1 = np.full((N, N), 1e9); d2 = d1.copy(); ix = np.zeros((N, N), int)
    for i, (py, qx) in enumerate(p):
        dy = np.abs(yy + wy - py) % N; dy = np.minimum(dy, N - dy); dx = np.abs(xx + wx - qx) % N; dx = np.minimum(dx, N - dx); d = np.hypot(dy, dx)
        c = d < d1; d2 = np.where(c, d1, np.minimum(d2, d)); ix = np.where(c, i, ix); d1 = np.where(c, d, d1)
    b = d2 - d1; plate = sm(fbm(N, 60, None, 3), 0.0, 0.7)
    curl = sm(b, 0, 14); hp = -np.exp(-(b / 2.2) ** 2) * 6 + (1 - curl) * 2.2 + r.normal(0, 1, 130)[ix] * 0.7
    ph = (yy * 11 + xx * 4) / N * 2 * np.pi + fbm(N, 50, None, 3) * 2.4; rip = (np.sin(ph) + 0.3 * np.sin(2 * ph + 1)) * 1.6 * sm(fbm(N, 60, None, 2), -0.8, 0.9)
    h = hp * plate + rip * (1 - plate) + fbm(N, 26, None, 5) * 1.3
    h, t, st = stones(150, 1.2, 8, 3.0, 78, h)
    a = 0.48 + 0.52 * shade(h, UP, 0.42); a *= 0.55 + 0.45 * cast(h, UP, 18, 2.0)
    return a * (1 + 0.10 * t * st + 0.03 * noise(N, 0.7))

def put(name, im, q):
    b = io.BytesIO(); im.save(b, 'WEBP', quality=q, method=6); s = base64.b64encode(b.getvalue()).decode()
    print(name, im.size, 'q', q, len(s) // 1024, 'KB'); return "var %s = 'data:image/webp;base64,%s';\n" % (name, s)

if __name__ == '__main__':
    W = Image.fromarray((wall() * 255 + 0.5).astype(np.uint8)); D = np.zeros((1024, 1024))
    for f, (y, x) in ((close, (0, 0)), (road, (0, 512)), (gravel, (512, 0)), (mud, (512, 512))): D[y:y + 512, x:x + 512] = lvl(f())
    D = Image.fromarray((D * 255 + 0.5).astype(np.uint8), 'L')
    W.save(os.path.join(WORK, 'wall.png')); D.save(os.path.join(WORK, 'near.png'))
    js = "'use strict';\n/* Made by tools/scene/drive/gen_ground.py. Do not edit. */\n" + put('TEXD_WALL', W, 70) + put('TEXD_NEAR', D.convert('RGB'), 60)
    open(os.path.join(PAGE, 'texground.js'), 'w').write(js)

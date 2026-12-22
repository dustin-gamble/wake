#!/usr/bin/python3
"""Coast Flight props atlas (1024x1024 RGBA): trees grown as clouds of leaves in 3D, lit from the right (the sea side,
where the sun always is) with real self-shadowing, plus wall, roof and road patches. Writes texprops.js with the
picture and the table of cells (ATLAS), and work/atlas.png to look at."""
import os, io, base64, json, sys, numpy as np
import os, tempfile
HERE = os.path.dirname(os.path.abspath(__file__))
PAGE = os.environ.get('COAST_PAGE') or os.path.join(HERE, '..', '..', 'app', 'src', 'main', 'assets', 'coastflight')
WORK = os.environ.get('COAST_WORK') or os.path.join(tempfile.gettempdir(), 'coast-art')   # previews, never the repo
os.makedirs(WORK, exist_ok=True)
from scipy import ndimage as nd
from PIL import Image, ImageDraw, ImageFilter
os.chdir(os.path.dirname(os.path.abspath(__file__)))
A = 1024; SS = 4
atlas = np.zeros((A, A, 4), np.float32); cellsT = {}
L = np.array([0.74, 0.56, 0.38]); L /= np.linalg.norm(L)

class Cloud:
    def __init__(s, seed): s.r = np.random.default_rng(seed); s.p = []; s.n = []; s.c = []; s.s = []; s.o = []
    def add(s, p, n, c, size, op=1.0):
        k = len(p); s.p.append(np.asarray(p, np.float32)); s.n.append(np.asarray(n, np.float32)); s.c.append(np.broadcast_to(np.asarray(c, np.float32), (k, 3)).copy())
        s.s.append(np.full(k, size, np.float32)); s.o.append(np.full(k, op, np.float32))
    def leaves(s, p, n, c, size, var=0.12, op=1.0):
        k = len(p); c = np.asarray(c, np.float32) * (1 + s.r.normal(0, var, (k, 1))) + s.r.normal(0, 0.012, (k, 3)); s.add(p, n, np.clip(c, 0, 1), size, op)
    def ellipsoid(s, ctr, rad, n, c, size, shell=0.72, var=0.12, lump=0.18, under=None):
        d = s.r.normal(0, 1, (n, 3)); d /= np.linalg.norm(d, axis=1, keepdims=True)
        ph = s.r.uniform(0, 6.28, 6); w = 1 + lump * (np.sin(d[:, 0] * 5 + ph[0]) * np.sin(d[:, 1] * 6 + ph[1]) + np.sin(d[:, 2] * 7 + ph[2]) * np.sin(d[:, 0] * 8 + ph[3]) * 0.7)
        rr = (shell + (1.05 - shell) * s.r.random(n) ** 0.6) * w; q = d * rr[:, None]
        if under is not None: q[:, 1] = np.where(q[:, 1] < 0, q[:, 1] * under, q[:, 1])
        p = np.asarray(ctr) + q * np.asarray(rad); nn = d / np.asarray(rad); nn /= np.linalg.norm(nn, axis=1, keepdims=True); s.leaves(p, nn, c, size, var)
    def limb(s, a, b, r0, r1, c, n=None):
        a = np.asarray(a, float); b = np.asarray(b, float); l = np.linalg.norm(b - a); n = n or int(60 + l * (r0 + r1) * 420); t = s.r.random(n); th = s.r.uniform(0, 6.28, n)
        d = (b - a) / (l + 1e-6); u = np.cross(d, [0.3, 0.1, 1.0]); u /= np.linalg.norm(u); v = np.cross(d, u); nn = np.cos(th)[:, None] * u + np.sin(th)[:, None] * v
        p = a + (b - a) * t[:, None] + nn * (r0 + (r1 - r0) * t)[:, None]; streak = 1 + 0.18 * np.sin(th * 7 + t * 3) + s.r.normal(0, 0.08, n); s.add(p, nn, np.asarray(c)[None, :] * streak[:, None], max(0.05, (r0 + r1) * 0.22), 1.6)

def render(cl, w, h, m, foot=0.0, ox=0.0, k=0.55, amb=(0.30, 0.34, 0.36), sun=(1.42, 1.34, 1.14), thr=0.5):
    """w x h pixels at m metres a pixel, the foot of the tree at the bottom centre (+ox metres)."""
    P = np.concatenate(cl.p); Nn = np.concatenate(cl.n); C = np.concatenate(cl.c); S = np.concatenate(cl.s); O = np.concatenate(cl.o)
    lo = P.min(0) - 0.5; hi = P.max(0) + 0.5; vs = max(hi - lo) / 84.0; dim = np.maximum(4, np.ceil((hi - lo) / vs).astype(int) + 1)
    G = np.zeros(dim, np.float32); ij = ((P - lo) / vs).astype(int); np.add.at(G, (ij[:, 0], ij[:, 1], ij[:, 2]), O * S * S); G = nd.gaussian_filter(G / (vs * vs), 0.6)
    def march(d, n, st=1.25):
        acc = np.zeros(len(P), np.float32); q = (P - lo) / vs
        for i in range(1, n): acc += nd.map_coordinates(G, (q + np.asarray(d) * (i * st + 0.6)).T, order=1, mode='constant')
        return np.exp(-k * acc * st)
    T = march(L, 26); sky = 0.55 * march((0, 1, 0), 18) + 0.45 * march((0.0, 0.25, 0.97), 10)
    nl = np.clip(Nn @ L * 0.62 + 0.38, 0, 1); lit = np.asarray(sun) * (T * nl)[:, None] + np.asarray(amb) * (0.25 + 1.25 * sky)[:, None] * (0.8 + 0.3 * Nn[:, 1:2])
    col = C * lit; col = col / (1 + 0.18 * col.max(1, keepdims=True))
    W, H = w * SS, h * SS; mm = m / SS; X = (P[:, 0] + ox) / mm + W / 2; Y = H - 1 - (P[:, 1] - foot) / mm; Z = P[:, 2]; R = np.clip(S / mm, 0.7, 9)
    img = np.zeros((H * W, 3), np.float32); zb = np.full(H * W, -1e9, np.float32); al = np.zeros(H * W, np.float32); rm = int(np.ceil(R.max()))
    for dy in range(-rm, rm + 1):
        for dx in range(-rm, rm + 1):
            q = dx * dx + dy * dy <= R * R
            if not q.any(): continue
            x = (X[q] + dx).astype(int); y = (Y[q] + dy).astype(int); ok = (x >= 0) & (x < W) & (y >= 0) & (y < H); idx = y[ok] * W + x[ok]; z = Z[q][ok]; c = col[q][ok]
            od = np.argsort(z, kind='stable'); idx = idx[od]; z = z[od]; c = c[od]; last = np.zeros(H * W, np.int64) - 1; last[idx] = np.arange(len(idx)); u = np.nonzero(last >= 0)[0]; j = last[u]; b = z[j] > zb[u]; u = u[b]; j = j[b]; zb[u] = z[j]; img[u] = c[j]; al[u] = 1
    lum = img.mean(1, keepdims=True); img = np.clip((lum + (img - lum) * 0.80) * 0.90, 0, 1)      # leaves seen from a distance are duller than a leaf in the hand
    img = img.reshape(H, W, 3); al = al.reshape(H, W); a = al.reshape(h, SS, w, SS).mean((1, 3)); c = (img * al[..., None]).reshape(h, SS, w, SS, 3).sum((1, 3)) / np.maximum(1e-3, al.reshape(h, SS, w, SS).sum((1, 3)))[..., None]
    a = np.clip((a - 0.12) / 0.62, 0, 1); return np.dstack([c, a])
def bleed(im):
    a = im[..., 3]; m = a > 0.35
    if not m.any(): return im
    i = nd.distance_transform_edt(~m, return_distances=False, return_indices=True); out = im.copy(); out[..., :3] = im[..., :3][i[0], i[1]]; return out
def put(name, im, x, y, **kw):
    im = np.clip(im, 0, 1); h, w = im.shape[:2]
    if im.shape[2] == 3: im = np.dstack([im, np.ones((h, w))])
    assert x + w <= A and y + h <= A, name; atlas[y:y + h, x:x + w] = bleed(im); cellsT[name] = dict(x=x, y=y, w=w, h=h, **kw)

GREEN = dict(redwood=(0.30, 0.40, 0.20), fir=(0.24, 0.36, 0.21), pine=(0.33, 0.42, 0.20), oak=(0.40, 0.44, 0.22), cypress=(0.35, 0.43, 0.25), palm=(0.42, 0.50, 0.24), euc=(0.42, 0.48, 0.32), broad=(0.36, 0.46, 0.21), slim=(0.20, 0.32, 0.18), shrub=(0.38, 0.45, 0.24))
def conifer(seed, H, R, base, nb, c, bark, droop=(-0.42, 0.25), pw=0.75, dens=70, gap=0.3, top=1.0, tr=0.018, flat=0.10):
    q = Cloud(seed); r = q.r; q.limb((0, -0.5, 0), (r.normal(0, H * 0.006), H * 0.97, 0), H * tr, H * 0.002, bark, 9000)
    holes = r.uniform(0, 1, 7); 
    for i in range(nb):
        t = r.random() ** 0.92; y = H * (base + (0.985 - base) * t); az = r.uniform(0, 6.283); prof = (1 - t) ** pw * min(1, 0.55 + t * 4.5) + 0.03
        f = 0.62 + 0.5 * r.random(); f *= 1 - gap * max(0, np.sin(az * 1.0 + holes[0] * 6 + t * 9)) * r.random(); ln = R * prof * f; dr = droop[0] + (droop[1] - droop[0]) * t + r.normal(0, 0.1)
        n = int(dens * ln * (1 + ln * 0.35)) + 40; s = r.random(n) ** 0.62; wd = 0.30 * ln * (1.05 - s) + 0.14 * ln * 0.4; lat = r.normal(0, 0.5, n) * wd; ver = r.normal(0, 1, n) * (flat * ln * 0.5 + 0.12) - np.abs(lat) * 0.28 - s * s * ln * 0.10
        ca, sa = np.cos(az), np.sin(az); x = s * ln * ca - lat * sa; z = s * ln * sa + lat * ca; yy = y + s * ln * np.tan(dr) + ver
        nn = np.stack([ca * 0.55 + r.normal(0, .3, n), 0.75 + r.normal(0, .3, n), sa * 0.55 + r.normal(0, .3, n)], 1); nn /= np.linalg.norm(nn, axis=1, keepdims=True)
        tip = np.clip(s - 0.55, 0, 1)[:, None]; q.leaves(np.stack([x, np.minimum(yy, H * 1.0), z], 1), nn, np.asarray(c) * (1 + 0.55 * tip) * r.uniform(0.82, 1.18), H * 0.0042 + 0.05)
        if t < 0.35: q.limb((0, y, 0), (ca * ln * .8, y + ln * .8 * np.tan(dr), sa * ln * .8), H * 0.0025, H * 0.001, bark, 160)
    return q
def pine(seed, H, W, c):
    q = Cloud(seed); r = q.r; lean = r.normal(0, 0.05) * H; q.limb((0, -0.4, 0), (lean, H * 0.82, 0), H * 0.019, H * 0.007, (0.34, 0.26, 0.20), 9000); n = 34
    for i in range(n):
        t = r.random(); y = H * (0.36 + 0.60 * t); az = r.uniform(0, 6.28); ln = W * 0.5 * (np.sin(np.pi * (0.14 + 0.78 * t)) ** 0.8) * r.uniform(0.35, 1.05); e = np.array([lean * t + np.cos(az) * ln, y + ln * 0.32, np.sin(az) * ln])
        q.limb((lean * t, y - H * 0.03, 0), e, H * 0.008, H * 0.003, (0.30, 0.24, 0.19), 260)
        for j in range(3): o = r.normal(0, 1, 3) * W * 0.075; R = W * r.uniform(0.075, 0.13); q.ellipsoid(e + o, (R * 1.25, R * 0.72, R * 1.2), 2600, np.asarray(c) * r.uniform(0.85, 1.2), 0.10, 0.55, 0.16, 0.3, 0.6)
    return q
def blobs(seed, H, W, base, n, c, r0, r1, trunk=(0.33, 0.28, 0.23), squash=0.72, dome=0.62, limbs=9, tr=0.045, pts=5200, sz=0.085, lift=0.0):
    q = Cloud(seed); r = q.r; f = np.array([r.normal(0, 0.03) * W, base * 0.95, 0]); q.limb((0, -0.4, 0), f, H * tr, H * tr * 0.8, trunk, 5000)
    for i in range(n):
        az = r.uniform(0, 6.283); u = np.sqrt(r.random()); d = u * W * 0.5 * r.uniform(0.75, 1.0); top = base + (H - base) * (1 - (u * 0.98) ** 2.4) ** dome; R = r.uniform(r0, r1); y = base + R * 0.25 + (top - base - R * 0.4) * (0.45 + 0.55 * r.random() ** 0.5) + lift * u * H
        e = np.array([np.cos(az) * (d - R * 0.55), y, np.sin(az) * (d - R * 0.55)]); q.ellipsoid(e, (R * r.uniform(0.95, 1.3), R * squash, R * r.uniform(0.95, 1.3)), pts, np.asarray(c) * r.uniform(0.82, 1.2), sz, 0.62, 0.15, 0.26, 0.6)
        if i < limbs: q.limb(f, e, H * 0.022, H * 0.007, trunk, 700)
    return q
def cypress(seed, H, W, c):
    q = Cloud(seed); r = q.r; bark = (0.40, 0.36, 0.32); k0 = np.array([-0.10 * W, H * 0.30, 0]); k1 = np.array([-0.24 * W, H * 0.58, 0]); q.limb((0.10 * W, -0.4, 0), k0, H * 0.055, H * 0.042, bark, 5000); q.limb(k0, k1, H * 0.042, H * 0.026, bark, 4000)
    for i in range(24):   # wind-shorn plates: low to the sea (right), rising inland (left)
        u = r.uniform(-1, 1) if i > 5 else -1 + 0.4 * i; x = -0.10 * W - u * -1 * 0.0 + u * W * 0.44; env = H * (0.50 + 0.44 * (0.5 - 0.5 * np.clip((u + 0.15) * 1.05, -1, 1)) ** 0.8); y = env - r.random() ** 2 * H * 0.22; R = W * r.uniform(0.10, 0.17)
        q.ellipsoid((x, y, r.normal(0, W * 0.13)), (R * 1.5, R * 0.66, R * 1.3), 6200, np.asarray(c) * r.uniform(0.82, 1.2), 0.085, 0.55, 0.15, 0.32, 0.45)
        if i % 2 == 0: q.limb(k1 if u < 0.2 else k0, (x, y - R * 0.2, r.normal(0, W * 0.05)), H * 0.018, H * 0.006, bark, 500)
    return q
def palm(seed, H, R, nf, c, fan=False, skirt=0.0, tr=0.02):
    q = Cloud(seed); r = q.r; bend = r.uniform(-0.06, 0.06) * H; pts = [np.array([bend * (t * t), H * t, 0]) for t in np.linspace(0, 1, 7)]
    for a, b in zip(pts[:-1], pts[1:]): q.limb(a, b, H * tr, H * tr * 0.85, (0.46, 0.38, 0.30), 1800)
    top = pts[-1]
    if skirt: q.ellipsoid(top - [0, skirt * 0.55, 0], (R * 0.34, skirt * 0.62, R * 0.34), 5200, (0.50, 0.38, 0.22), 0.07, 0.6, 0.2, 0.3)
    for i in range(nf):
        az = r.uniform(0, 6.283); up = r.uniform(-0.55, 1.25); ln = R * r.uniform(0.82, 1.08); s = np.linspace(0, 1, 26); ca, sa = np.cos(az), np.sin(az)
        if fan: s = s * 1.0; rad = s * ln; yy = np.sin(up) * rad - (s ** 3) * ln * 0.16; hr = np.cos(up) * rad
        else: hr = ln * (np.cos(up) * s * 0.9 + 0.1 * s); yy = ln * (np.sin(up) * s - (0.55 + 0.25 * np.cos(up)) * s ** 2.1)
        for side in (-1, 1):
            for j in range(3, 26):
                lf = (0.30 * ln * np.sin(np.pi * min(1, 0.12 + s[j] * 0.88)) ** 0.7) * r.uniform(0.8, 1.1) if not fan else 0.42 * ln * max(0, s[j] - 0.35) ** 0.7
                t = r.random(26); x = hr[j] * ca - side * t * lf * sa * 0.85 + ca * t * lf * 0.45; z = hr[j] * sa + side * t * lf * ca * 0.85 + sa * t * lf * 0.45; y = yy[j] - (t * lf) ** 1.4 * 0.42
                nn = np.stack([0.35 * ca - side * 0.3 * sa + 0 * t, 0.85 + 0 * t, 0.35 * sa + side * 0.3 * ca + 0 * t], 1); q.leaves(top + np.stack([x, y, z], 1), nn, np.asarray(c) * (0.86 + 0.3 * s[j]) * (0.72 if up < -0.2 else 1), 0.055 + R * 0.006, 0.1)
    return q
AMB2 = (0.40, 0.45, 0.46)
# --- grow them ---
def trees():
    bark = (0.44, 0.27, 0.19); m = 66 / 252.0
    for i, (H, R, b, g_) in enumerate([(64, 8.0, 0.16, .35), (60, 7.2, 0.24, .5), (56, 8.4, 0.12, .3), (64, 7.0, 0.32, .7)]): put('redwood%d' % i, render(conifer(100 + i, H, R, b, 190, GREEN['redwood'], bark, gap=g_, dens=60), 80, 256, m), i * 80, 0, m=m)
    m = 34 / 252.0
    for i, (H, R) in enumerate([(33, 6.4), (31, 5.6)]): put('fir%d' % i, render(conifer(120 + i, H, R, 0.05, 210, GREEN['fir'], (0.30, 0.24, 0.20), droop=(-0.30, 0.35), pw=0.95, dens=150), 104, 256, m), 320 + i * 104, 0, m=m)
    m = 27 / 252.0
    for i in range(2): put('pine%d' % i, render(pine(130 + i, 25.5, 10.6, GREEN['pine']), 124, 256, m), 528 + i * 124, 0, m=m)
    m = 34 / 252.0
    for i in range(2): put('euc%d' % i, render(blobs(140 + i, 33, 14.5, 13, 34, GREEN['euc'], 1.7, 3.0, (0.66, 0.60, 0.50), 0.8, 0.8, 16, 0.018, 3600, 0.10), 124, 256, m), 776 + i * 124, 0, m=m)
    # palms
    m = 23.5 / 190.0
    for i in range(2): put('fan%d' % i, render(palm(150 + i, 21, 2.3, 46, GREEN['palm'], True, 2.6, 0.012), 52, 192, m, k=0.35), 640 + i * 52, 256, m=m)
    m = 17.0 / 190.0
    for i in range(3): put('palm%d' % i, render(palm(160 + i, 12.2 + i * 0.6, 4.6, 40, GREEN['palm'], False, 0.7, 0.022), 92, 192, m, k=0.35), 744 + i * 92, 256, m=m)
    # savanna and headland trees
    m = 21.5 / 174.0
    for i in range(3): put('oak%d' % i, render(blobs(170 + i, 12.0 - i * 0.3, 17.2 + i * 0.7, 2.3, 58, GREEN['oak'], 1.7, 3.1, limbs=9, dome=0.72, tr=0.05, squash=0.86), 176, 112, m, k=0.42, amb=AMB2), i * 176, 448, m=m)
    m = 21.5 / 174.0
    for i in range(2): put('cypress%d' % i, render(cypress(180 + i, 11.8, 15.0, GREEN['cypress']), 176, 112, m, ox=2.8, k=0.42, amb=AMB2), 528 + i * 176, 448, m=m)
    m = 15.0 / 110
    for i in range(2): put('slim%d' % i, render(blobs(190 + i, 14.0, 2.9, 0.0, 60, GREEN['slim'], 0.5, 0.9, squash=2.0, dome=0.45, limbs=0, tr=0.012, pts=1600), 28, 112, m), 880 + i * 28, 448, m=m)
    m = 11.0 / 78
    for i in range(2): put('broad%d' % i, render(blobs(200 + i, 9.9, 9.2, 2.6, 34, GREEN['broad'], 1.2, 2.0, limbs=8, dome=0.75, tr=0.026, pts=4200), 80, 80, m, k=0.45, amb=AMB2), i * 80, 560, m=m)
    m = 7.6 / 78
    for i in range(3): put('shrub%d' % i, render(blobs(210 + i, 3.4 - i * .3, 6.6, 0.2, 24, np.asarray(GREEN['shrub']) * (1, 1 - i * .05, 1 - i * .12), 0.6, 1.2, limbs=0, tr=0.001, pts=2600, sz=0.055), 80, 40, m, k=0.45, amb=AMB2), 160 + i * 80, 560, m=m)
    # a stand of forest, many trees in one card: redwoods and firs, back to front
    for k in range(2):
        w, h = 320, 192; m = 78 / 318.0; r = np.random.default_rng(300 + k); im = np.zeros((h, w, 4), np.float32); im[..., :3] = (0.10, 0.15, 0.10)
        for layer in range(3):
            for i in range(13 if layer < 2 else 9):
                src = r.choice(['redwood0', 'redwood1', 'redwood2', 'redwood3', 'fir0', 'fir1']); C = cellsT[src]; t = atlas[C['y']:C['y'] + C['h'], C['x']:C['x'] + C['w']]; hm = r.uniform(26, 46) if layer else r.uniform(34, 47); ph = int(hm / m); pw = max(4, int(ph * C['w'] / C['h'] * r.uniform(1.0, 1.25)))
                q = np.dstack([nd.zoom(t[..., j], (ph / t.shape[0], pw / t.shape[1]), order=1) for j in range(4)]); ph, pw = q.shape[:2]; x = int(r.uniform(0.03, 0.97) * (w - pw)); y0 = h - ph + int(r.uniform(0, 5)); 
                q = q[:h - max(0, y0)] if y0 >= 0 else q[-y0:]; y0 = max(0, y0); q = q[:h - y0]; sl = (slice(y0, y0 + q.shape[0]), slice(x, x + pw)); a = q[..., 3:4]; shade = (0.62, 0.8, 1.0)[layer] * r.uniform(0.86, 1.12); im[sl][..., :3] = im[sl][..., :3] * (1 - a) + q[..., :3] * shade * a; im[sl][..., 3:4] = np.maximum(im[sl][..., 3:4], a)
        put('stand%d' % k, im, k * 320, 256, m=m)

    # a belt of mixed woodland for the backs of fields and valley floors
    for k in range(2):
        w, h = 320, 88; m = 58 / 318.0; r = np.random.default_rng(320 + k); im = np.zeros((h, w, 4), np.float32); im[..., :3] = (0.12, 0.15, 0.09); names = ['oak0', 'oak1', 'oak2', 'broad0', 'broad1', 'euc0', 'pine0', 'oak1', 'shrub0', 'shrub1']
        for layer in range(3):
            for i in range(9 if layer < 2 else 11):
                src = r.choice(names if layer < 2 else names[:5] + names[8:]); C = cellsT[src]; t = atlas[C['y']:C['y'] + C['h'], C['x']:C['x'] + C['w']]; ph = int(C['h'] * C['m'] * r.uniform(0.62, 0.92) * (0.62 if src[:3] in ('euc', 'pin') else 1) / m); ph = max(8, min(h - 2, ph)); pw = int(ph * C['w'] / C['h'] * r.uniform(1.0, 1.2))
                q = np.dstack([nd.zoom(t[..., j], (ph / t.shape[0], pw / t.shape[1]), order=1) for j in range(4)]); ph, pw = q.shape[:2]; x = int(r.uniform(0.02, 0.98) * (w - pw)); y0 = h - ph + int(r.uniform(0, ph * 0.18)); q = q[:h - y0]; sl = (slice(y0, y0 + q.shape[0]), slice(x, x + pw)); a = q[..., 3:4]
                im[sl][..., :3] = im[sl][..., :3] * (1 - a) + q[..., :3] * (0.68, 0.85, 1.0)[layer] * r.uniform(0.86, 1.12) * a; im[sl][..., 3:4] = np.maximum(im[sl][..., 3:4], a)
        put('belt%d' % k, im, k * 320, 840, m=m)

# --- walls, roofs, road ---
rs = np.random.default_rng(77)
def field(w, h, c, n=0.03, blot=0.05): 
    q = np.ones((h, w, 3), np.float32) * np.asarray(c, np.float32); q *= 1 + rs.normal(0, n, (h, w, 1)); q *= 1 + blot * nd.gaussian_filter(rs.standard_normal((h, w)), 5)[..., None] * 8; return q
def rect(im, x0, y0, x1, y1, c): im[y0:y1, x0:x1] = c
def window(im, x, y, w, h, frame=(0.93, 0.92, 0.88), shutter=None, sill=True):
    if shutter is not None: rect(im, x - max(2, w // 3), y - 1, x + w + max(2, w // 3), y + h + 1, np.asarray(shutter)); 
    rect(im, x - 1, y - 1, x + w + 1, y + h + 1, frame); g0 = np.linspace(0.30, 0.14, h)[:, None]; im[y:y + h, x:x + w] = g0[..., None] * np.array([0.75, 0.95, 1.15]); im[y:y + h, x + w // 2] = frame; im[y + h // 2, x:x + w] = frame
    im[y:y + 1, x:x + w] *= 0.4
    if sill: rect(im, x - 2, y + h + 1, x + w + 2, y + h + 2, (0.62, 0.6, 0.56))
def weather(im, foot=0.16):   # damp at the foot, eave shadow at the top
    h = im.shape[0]; v = np.ones(h); v[-max(2, h // 9):] = np.linspace(1, 1 - foot, max(2, h // 9)); v[:max(2, h // 9)] = np.linspace(0.62, 1, max(2, h // 9)); return im * v[:, None, None]
def walls():
    y = 640; S = [(0.36, 0.46, 0.52), (0.46, 0.56, 0.42), (0.58, 0.32, 0.26), None]
    a = field(128, 64, (0.97, 0.96, 0.93)); [window(a, x, 20, 13, 17, shutter=S[0]) for x in (16, 98)]; rect(a, 54, 24, 72, 64, (0.9, 0.88, 0.84)); rect(a, 56, 26, 70, 64, (0.32, 0.24, 0.18)); rect(a, 60, 31, 66, 38, (0.2, 0.25, 0.3)); put('wallA', weather(a), 0, y)
    a = field(128, 64, (0.97, 0.96, 0.93)); [window(a, x, 20, 13, 17, shutter=S[2]) for x in (12, 57, 102)]; put('wallB', weather(a), 128, y)
    a = field(128, 128, (0.97, 0.96, 0.93)); [window(a, x, yy, 12, 18, shutter=S[1] if yy < 60 else None) for x in (12, 42, 74, 104) for yy in (22, 80)]; rect(a, 57, 86, 71, 128, (0.34, 0.22, 0.16)); rect(a, 30, 66, 98, 69, (0.55, 0.53, 0.5)); put('wallC', weather(a), 256, y)
    a = field(64, 64, (0.97, 0.96, 0.93)); window(a, 25, 21, 13, 16); put('wallS', weather(a), 0, y + 64)
    a = field(128, 64, (0.96, 0.95, 0.92)); rect(a, 6, 24, 122, 60, (0.24, 0.3, 0.34)); [rect(a, x, 24, x + 3, 60, (0.9, 0.9, 0.86)) for x in (6, 44, 82, 119)]; stripes = np.array([(0.92, 0.9, 0.86) if (i // 8) % 2 else (0.78, 0.24, 0.2) for i in range(116)]); a[16:26, 6:122] = stripes[None]; a[26:29, 6:122] *= 0.55; put('shop', weather(a), 64, y + 64)
    a = field(64, 64, (0.60, 0.58, 0.55), 0.03); [window(a, x, yy, 7, 9, (0.7, 0.7, 0.68), sill=False) for x in (4, 16, 28, 40, 52) for yy in range(4, 60, 14)]; put('block', a * 1.35, 192, y + 64)
    def roof(c, pan, n, w=64, h=64, lip=0.5):
        q = np.zeros((h, w, 3), np.float32); yy, xx = np.mgrid[0:h, 0:w]; r = yy // pan; tone = rs.normal(0, n, (h // pan + 2, w // 4 + 3)); q[:] = c; k = tone[r, (xx + (r % 2) * 2) // 4]; f = (yy % pan) / (pan - 1.0); sh = 0.72 + 0.36 * f; rib = 0.86 + 0.22 * np.abs(np.sin(np.pi * ((xx + (r % 2) * 2) % 4 + 0.5) / 4)); return q * ((1 + k) * sh * rib)[..., None]
    put('tile', roof((0.98, 0.93, 0.90), 6, 0.11), 384, y); put('slate', roof((0.62, 0.64, 0.68), 5, 0.09), 448, y); put('shake', roof((0.80, 0.74, 0.66), 7, 0.15), 512, y)
    a = field(64, 64, (0.97, 0.95, 0.93), 0.03); a[:, ::5] *= 0.72; a[:, 1::5] *= 1.06; put('boards', a, 384, y + 64)
    a = field(64, 64, (0.97, 0.95, 0.93), 0.03); a[:, ::5] *= 0.72; rect(a, 17, 22, 47, 64, (0.95, 0.93, 0.9)); rect(a, 19, 24, 45, 64, (0.62, 0.6, 0.58)); 
    for i in range(40): a[24 + i, 19 + int(i * 0.64)] = 0.95; a[24 + i, 44 - int(i * 0.64)] = 0.95
    rect(a, 26, 6, 38, 15, (0.2, 0.18, 0.17)); put('barn', a, 448, y + 64)
    a = field(64, 64, (0.80, 0.80, 0.80), 0.03, 0.05); a[:, ::4] *= 0.82; put('metal', a, 512, y + 64)
    # dressed stone with tall windows (manor), arches (mission), plain blocks
    def stone(w, h, c):
        q = field(w, h, c, 0.03, 0.04); r0 = 0
        for yy in range(0, h, 6):
            q[yy:yy + 1] *= 0.78; r0 ^= 5
            for xx in range(r0, w, 11): q[yy:yy + 6, xx:xx + 1] *= 0.82; q[yy:yy + 6, xx:xx + 11] *= rs.uniform(0.9, 1.07)
        return q
    a = stone(128, 64, (0.93, 0.90, 0.84)); [(rect(a, x, 18, x + 9, 46, (0.12, 0.16, 0.22)), rect(a, x - 1, 46, x + 10, 48, (0.75, 0.72, 0.66)), rect(a, x + 4, 18, x + 5, 46, (0.7, 0.68, 0.62))) for x in range(8, 124, 19)]; put('manor', weather(a, 0.1), 576, y)
    put('stone', stone(64, 64, (0.90, 0.88, 0.84)), 704, y)
    a = field(128, 64, (0.97, 0.95, 0.90), 0.02); yy, xx = np.mgrid[0:64, 0:128]; 
    for x in range(12, 128, 21): m_ = (np.abs(xx - x) < 7) & (yy > 34) | (np.hypot(xx - x, yy - 34) < 7); a[m_] = (0.22, 0.19, 0.17); m2 = (np.hypot(xx - x, yy - 34) < 8.4) & (yy <= 34) & ~m_; a[m2] = (0.72, 0.5, 0.36)
    put('arches', weather(a, 0.1), 576, y + 64)
    # road: one 25 m piece, z up the picture, verge to verge
    a = field(64, 64, (0.36, 0.355, 0.35), 0.05, 0.05); xx = np.arange(64); a *= (1 - 0.10 * np.exp(-((xx - 20) / 4.0) ** 2) - 0.10 * np.exp(-((xx - 44) / 4.0) ** 2))[None, :, None]; a[:, 0:7] = field(7, 64, (0.60, 0.53, 0.42), 0.09); a[:, 57:] = field(7, 64, (0.60, 0.53, 0.42), 0.09); a[:, 8:10] = (0.80, 0.80, 0.78); a[:, 54:56] = (0.80, 0.80, 0.78); a[6:42, 31:34] = (0.93, 0.80, 0.34); put('road', a, 704, y + 64)
    a = field(64, 64, (0.34, 0.335, 0.33), 0.05, 0.06); a[:, :6] = field(6, 64, (0.66, 0.64, 0.6), 0.05); a[:, 58:] = field(6, 64, (0.66, 0.64, 0.6), 0.05); put('street', a, 768, y + 64)
    a = field(64, 64, (0.80, 0.76, 0.70), 0.05); a[:, ::6] *= 0.6; [a.__setitem__((slice(None), slice(x + 1, x + 6)), a[:, x + 1:x + 6] * rs.uniform(0.82, 1.1)) for x in range(0, 58, 6)]; put('planks', a, 768, y)
    put('concrete', field(64, 64, (0.92, 0.91, 0.88), 0.03, 0.09), 832, y); put('white', np.ones((32, 32, 3), np.float32), 960, 560)
    a = field(64, 64, (1, 1, 1), 0.02, 0.03); a[::16] *= 0.72; a[:, ::16] *= 0.80; put('steel', a, 832, y + 64)
    # falling water: long strands, torn edges, darker rock showing between them; tiles up the picture
    st = nd.gaussian_filter(rs.standard_normal((64, 64)), (13, 0.8), mode='wrap'); st /= st.std(); br = nd.gaussian_filter(rs.standard_normal((64, 64)), (4, 1.5), mode='wrap'); br /= br.std()
    xx = np.abs(np.arange(64) - 31.5) / 32.0; k = np.clip(0.78 + 0.12 * st + 0.09 * br, 0.38, 1.0); fa = np.zeros((64, 64, 4), np.float32); fa[..., :3] = k[..., None] * np.array((0.96, 0.985, 1.0)); fa[..., 3] = np.clip((1.02 + 0.34 * st + 0.26 * br - 1.15 * xx[None, :] ** 1.5) * 2.2, 0, 1); put('fall', np.vstack([fa, fa]), 896, 560)
    # hedge and vine rows seen from the side, and ragged ground shadows
    for nm, y0, c, lit in (('hedge', 772, GREEN['broad'], 0.25), ('vine', 804, (0.42, 0.50, 0.20), 0.1)):
        q = Cloud(5 + y0)
        for i in range(60 if nm == 'hedge' else 34): x = q.r.uniform(-8, 8); R = q.r.uniform(0.5, 0.85); q.ellipsoid((x, (0.9 if nm == 'hedge' else 1.05) + q.r.normal(0, .12), q.r.normal(0, .3)), (R, R * 0.95, R), 1500, np.asarray(c) * q.r.uniform(.8, 1.25), 0.06, 0.6, 0.15, 0.25)
        im = render(q, 128, 28, 2.1 / 28, foot=0.05); im[..., 3] = np.maximum(im[..., 3], 0); put(nm, im, 0, y0)
    # crops from above, one 20 m square each, rows up the picture: greens, plough, stubble with hay, vines
    q = 88; yy, xx = np.mgrid[0:q, 0:q]; wob = nd.gaussian_filter(rs.standard_normal((q, q)), 7, mode='wrap') * 14
    def rows(n, soil, leaf, wd, clump, k): 
        f = ((xx + wob * k) * n / q) % 1.0; ridge = np.clip((wd - np.abs(f - 0.5)) * 9, 0, 1); cl = nd.gaussian_filter(rs.standard_normal((q, q)), clump, mode='wrap'); cl = cl / cl.std(); ridge = np.clip(ridge * (1 + 0.45 * cl), 0, 1)[..., None]; sh = np.clip((np.abs(((f - 0.5 + wd) % 1.0) - 0.0) < wd * 0.9) * 1.0, 0, 1)[..., None]
        s_ = field(q, q, soil, 0.05, 0.06) * (1 - 0.35 * sh * (1 - ridge)); l_ = np.asarray(leaf) * (1 + 0.16 * cl[..., None]) * (0.80 + 0.5 * np.clip(f, 0, 1)[..., None]); return s_ * (1 - ridge) + l_ * ridge
    put('crop0', rows(11, (0.44, 0.35, 0.25), (0.36, 0.47, 0.20), 0.30, 1.3, 0.3), 640, 840); put('crop1', rows(14, (0.45, 0.35, 0.26), (0.54, 0.43, 0.32), 0.22, 3.0, 0.3), 728, 840)
    a = rows(9, (0.74, 0.65, 0.43), (0.80, 0.71, 0.48), 0.25, 4.0, 0.2)
    for bx, by in ((20, 24), (62, 61)): a[by:by + 6, bx - 4:bx + 4] = (0.86, 0.76, 0.50); a[by - 3:by, bx - 5:bx + 3] = (0.40, 0.34, 0.22)
    put('crop2', a, 816, 840); put('crop3', rows(8, (0.60, 0.52, 0.37), (0.34, 0.43, 0.19), 0.24, 1.8, 0.2), 904, 840)
    yy, xx = np.mgrid[0:80, 0:80]; 
    for i in range(2):
        d = np.hypot((xx - 39.5) / 36.0, (yy - 39.5) / 34.0) + 0.16 * nd.gaussian_filter(rs.standard_normal((80, 80)), 2.6) * 9 * 0.5 + 0.10 * nd.gaussian_filter(rs.standard_normal((80, 80)), 1.0) * 1.2; al = np.clip((1 - d) * 5, 0, 1); im = np.ones((80, 80, 4), np.float32) * 0.92; im[..., :3] *= (1 + 0.25 * nd.gaussian_filter(rs.standard_normal((80, 80)), 1.0))[..., None]; im[..., 3] = al; put('shade%d' % i, im, 400 + i * 80, 560)
trees(); walls()
im = Image.fromarray((np.clip(atlas, 0, 1) * 255 + 0.5).astype(np.uint8), 'RGBA'); im.save(os.path.join(WORK, 'atlas.png')); b = io.BytesIO(); im.save(b, 'WEBP', quality=84, method=6, exact=True, alpha_quality=80)
print(len(b.getvalue()) // 1024, 'KB', len(cellsT), 'cells')
t = {k: [round(v, 5) for v in (c['x'] / A, c['y'] / A, (c['x'] + c['w']) / A, (c['y'] + c['h']) / A)] + ([round(c['w'] * c['m'], 2), round(c['h'] * c['m'], 2)] if 'm' in c else []) for k, c in cellsT.items()}
open(os.path.join(PAGE, 'texprops.js'), 'w').write("'use strict';\n\n/* Coast Flight's trees, walls and roads, painted by tools/coast/gen_props.py. ATLAS: name -> [u0, v0, u1, v1, width m, height m]. */\nvar ATLAS = " + json.dumps(t).replace('], ', '],\n  ') + ";\nvar TEX_PROPS = 'data:image/webp;base64," + base64.b64encode(b.getvalue()).decode() + "';\n")

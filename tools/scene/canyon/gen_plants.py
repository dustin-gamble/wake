#!/usr/bin/python3
"""CANYON's plants (life.js in assets/canyon): one 512 x 512 RGBA atlas and the table of its cells (PLANTS).

Grown as clouds of leaves in 3D and lit from one side with their own shadows. The renderer (Cloud, render, bleed,
blobs) is a copy of tools/coast/gen_props.py, where it was written; the desert plants are this file's own.
"""
import os, io, base64, json, tempfile, numpy as np
from scipy import ndimage as nd
from PIL import Image
HERE = os.path.dirname(os.path.abspath(__file__))
PAGE = os.environ.get('CANYON_PAGE') or os.path.join(HERE, '..', '..', '..', 'app', 'src', 'main', 'assets', 'canyon')
WORK = os.environ.get('CANYON_WORK') or os.path.join(tempfile.gettempdir(), 'canyon-art')
os.makedirs(WORK, exist_ok=True)
A = 512; SS = 4
atlas = np.zeros((A, A, 4), np.float32); cells = {}
L = np.array([-0.72, 0.58, 0.38]); L /= np.linalg.norm(L)          # from the left: where the sun is as you fly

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
def blobs(seed, H, W, base, n, c, r0, r1, trunk=(0.33, 0.28, 0.23), squash=0.72, dome=0.62, limbs=9, tr=0.045, pts=5200, sz=0.085, lift=0.0):
    q = Cloud(seed); r = q.r; f = np.array([r.normal(0, 0.03) * W, base * 0.95, 0]); q.limb((0, -0.4, 0), f, H * tr, H * tr * 0.8, trunk, 5000)
    for i in range(n):
        az = r.uniform(0, 6.283); u = np.sqrt(r.random()); d = u * W * 0.5 * r.uniform(0.75, 1.0); top = base + (H - base) * (1 - (u * 0.98) ** 2.4) ** dome; R = r.uniform(r0, r1); y = base + R * 0.25 + (top - base - R * 0.4) * (0.45 + 0.55 * r.random() ** 0.5) + lift * u * H
        e = np.array([np.cos(az) * (d - R * 0.55), y, np.sin(az) * (d - R * 0.55)]); q.ellipsoid(e, (R * r.uniform(0.95, 1.3), R * squash, R * r.uniform(0.95, 1.3)), pts, np.asarray(c) * r.uniform(0.82, 1.2), sz, 0.62, 0.15, 0.26, 0.6)
        if i < limbs: q.limb(f, e, H * 0.022, H * 0.007, trunk, 700)
    return q
def put(name, im, x, y, m):
    im = np.clip(im, 0, 1); h, w = im.shape[:2]; assert x + w <= A and y + h <= A, name
    atlas[y:y + h, x:x + w] = bleed(im); cells[name] = [x, y, w, h, round(w * m, 2), round(h * m, 2)]

def juniper(seed, H, W, c, dead=0.0):
    """Squat, dense and bent over a twisted trunk that shows."""
    q = Cloud(seed); r = q.r; bark = (0.42, 0.34, 0.28); k = np.array([r.normal(0, .10) * W, H * 0.30, 0]); q.limb((0, -0.3, 0), k, H * 0.075, H * 0.05, bark, 3600)
    for i in range(15):
        a = r.uniform(0, 6.28); u = r.random() ** 0.6; e = np.array([np.cos(a) * u * W * 0.40, H * (0.34 + 0.52 * (1 - u ** 2) * r.uniform(0.55, 1.05)), np.sin(a) * u * W * 0.40]); R = W * r.uniform(0.11, 0.19)
        q.limb(k, e, H * 0.026, H * 0.008, bark, 420)
        if r.random() > dead: q.ellipsoid(e, (R * 1.2, R * 0.85, R * 1.2), 3600, np.asarray(c) * r.uniform(0.80, 1.22), 0.05, 0.55, 0.22, 0.34, 0.6)
    return q
def saguaro(seed, H, arms):
    q = Cloud(seed); r = q.r; c = np.array((0.36, 0.44, 0.26)); tr = H * 0.042
    def tube(a, b, r0, r1):
        n = 9000; a = np.asarray(a, float); b = np.asarray(b, float); t = r.random(n); th = r.uniform(0, 6.283, n); rib = 0.5 + 0.5 * np.cos(th * 11); d = (b - a) / np.linalg.norm(b - a)
        u = np.cross(d, [0.2, 0.1, 1.0]); u /= np.linalg.norm(u); v = np.cross(d, u); nn = np.cos(th)[:, None] * u + np.sin(th)[:, None] * v; rr = (r0 + (r1 - r0) * t) * (0.88 + 0.14 * rib)
        q.add(a + (b - a) * t[:, None] + nn * rr[:, None], nn, c[None] * (0.62 + 0.62 * rib)[:, None] * (1 + r.normal(0, 0.05, (n, 1))), 0.055, 1.5)
    tube((0, -0.3, 0), (0, H * 0.97, 0), tr, tr * 0.9); q.ellipsoid((0, H * 0.97, 0), (tr * .9, tr * 1.1, tr * .9), 1500, c, 0.05, 0.9, 0.05, 0.0)
    for s, y0, y1, d in arms:
        e = np.array([s * d, H * y0 + 0.28, 0.0]); tube((0, H * y0, 0), e, tr * .62, tr * .66); q.ellipsoid(e, (tr * .72,) * 3, 1200, c, 0.05, 0.9, 0.05, 0.0); tube(e, (s * d * 1.04, H * y1, 0), tr * .68, tr * .62); q.ellipsoid((s * d * 1.04, H * y1, 0), (tr * .62, tr * .8, tr * .62), 900, c, 0.05, 0.9, 0.05, 0.0)
    return q
def spray(seed, R, n, c, up, w, bend, tip=None, stalk=0.0):
    """Blades from one root: yucca, grass, ocotillo."""
    q = Cloud(seed); r = q.r
    for i in range(n):
        az = r.uniform(0, 6.283); el = up[0] + (up[1] - up[0]) * r.random(); ln = R * r.uniform(0.7, 1.08); s = np.linspace(0, 1, 46); hr = np.cos(el) * s * ln; y = np.sin(el) * s * ln - bend * s ** 2 * ln
        for side in (-1, 0, 1):
            ww = side * w * (1 - s) ** 0.6 * np.minimum(1, s * 8 + 0.4); p = np.stack([np.cos(az) * hr - np.sin(az) * ww, y, np.sin(az) * hr + np.cos(az) * ww], 1); nn = np.tile([np.cos(az) * -0.4, 0.8, np.sin(az) * -0.4 + 0.3], (46, 1)); nn /= np.linalg.norm(nn, axis=1, keepdims=True)
            col = np.asarray(c) * r.uniform(0.8, 1.2) * (0.75 + 0.4 * s[:, None]); col = col if tip is None else col * (1 - s[:, None] ** 4) + np.asarray(tip) * s[:, None] ** 4; q.add(p, nn, col, max(0.018, w * 0.9))
    if stalk:
        q.limb((0, 0, 0), (0.05, stalk * 0.72, 0), 0.05, 0.035, (0.50, 0.44, 0.28), 900); q.ellipsoid((0.05, stalk * 0.84, 0), (stalk * .07, stalk * .17, stalk * .07), 2600, (0.90, 0.86, 0.70), 0.045, 0.4, 0.2, 0.3)
    return q

AMB = (0.40, 0.42, 0.46); SUN = (1.50, 1.36, 1.10)
def grow():
    m = 17.5 / 168
    for i, c in enumerate([(0.42, 0.50, 0.19), (0.47, 0.52, 0.20), (0.80, 0.58, 0.14)]):
        put('cotton%d' % i, render(blobs(300 + i, 15.8, 14.2, 4.6, 46, c, 1.2, 2.2, (0.50, 0.42, 0.34), 0.80, 0.66, 14, 0.030, 3400, 0.085), 168, 168, m, k=0.40, amb=AMB, sun=SUN), i * 170, 0, m)
    m = 5.6 / 92
    for i in range(3): put('juniper%d' % i, render(juniper(320 + i, 5.1, 4.9, [(0.30, 0.36, 0.18), (0.34, 0.39, 0.20), (0.33, 0.36, 0.22)][i], [0, 0.12, 0.45][i]), 92, 92, m, k=0.5, amb=AMB, sun=SUN), i * 94, 170, m)
    m = 9.4 / 160
    put('cactus0', render(saguaro(330, 8.8, [(-1, .36, .72, 1.05), (1, .44, .86, 0.95)]), 56, 160, m, k=0.5, amb=AMB, sun=SUN), 284, 170, m)
    put('cactus1', render(saguaro(331, 9.0, [(1, .40, .64, 1.0)]), 48, 160, m, k=0.5, amb=AMB, sun=SUN), 342, 170, m)
    m = 5.2 / 116
    for i in range(2): put('willow%d' % i, render(blobs(340 + i, 3.0, 5.0, 0.3, 26, [(0.46, 0.50, 0.24), (0.56, 0.48, 0.30)][i], 0.45, 0.85, (0.44, 0.36, 0.28), 0.85, 0.7, 12, 0.02, 2200, 0.05), 116, 72, m, k=0.6, amb=AMB, sun=SUN), 392, 170 + i * 74, m)
    m = 2.1 / 88
    for i in range(3): put('sage%d' % i, render(blobs(350 + i, 1.0, 2.0, 0.08, 20, [(0.50, 0.52, 0.38), (0.44, 0.46, 0.28), (0.60, 0.50, 0.28)][i], 0.18, 0.34, (0.42, 0.34, 0.26), 0.85, 0.7, 10, 0.03, 1500, 0.026), 88, 52, m, k=1.3, amb=AMB, sun=SUN), i * 90, 266, m)
    m = 2.2 / 80; put('yucca0', render(spray(360, 0.95, 120, (0.44, 0.50, 0.28), (0.05, 1.5), 0.034, 0.10, (0.72, 0.62, 0.36), 2.05), 64, 80, m, k=1.0, amb=AMB, sun=SUN), 0, 322, m)
    m = 1.5 / 80
    for i in range(2): put('grass%d' % i, render(spray(370 + i, 1.0, 190, [(0.70, 0.58, 0.30), (0.52, 0.54, 0.26)][i], (0.65, 1.5), 0.014, 0.30, (0.86, 0.74, 0.46)), 80, 56, m, k=0.9, amb=AMB, sun=SUN), 66 + i * 82, 322, m)
    m = 4.6 / 116; put('ocotillo0', render(spray(380, 4.2, 26, (0.42, 0.44, 0.24), (0.95, 1.5), 0.035, 0.05, (0.90, 0.30, 0.14)), 92, 116, m, k=0.8, amb=AMB, sun=SUN), 232, 332, m)
    m = 6.6 / 116; put('snag0', render(juniper(390, 6.0, 5.4, (0.4, 0.4, 0.3), 1.1), 92, 116, m, k=0.4, amb=AMB, sun=SUN), 326, 332, m)

grow()
im = Image.fromarray((np.clip(atlas, 0, 1) * 255 + 0.5).astype('uint8'), 'RGBA')
bg = Image.new('RGBA', im.size, (178, 112, 78, 255)); bg.alpha_composite(im); bg.convert('RGB').save(os.path.join(WORK, 'plants.png'))
b = io.BytesIO(); im.save(b, 'WEBP', quality=80, alpha_quality=80, method=6, exact=True)
open(os.path.join(PAGE, 'texplants.js'), 'w').write("'use strict';\n/* Made by tools/scene/canyon/gen_plants.py. Do not edit. Cells: x, y, w, h in the picture; width and height in metres. */\nvar PLANTS = " + json.dumps(cells) + ";\nvar TEXC_PLANTS = 'data:image/webp;base64," + base64.b64encode(b.getvalue()).decode() + "';\n")
print('TEXC_PLANTS %d KB' % (len(b.getvalue()) // 1024))

"""Plants grown as clouds of points in 3D and lit from the right with their own shadows: RIVER EXPLORER's tree cards.
The Cloud and render() here began as tools/coast/gen_props.py's; the bare trees, the snow and the reeds are new."""
import numpy as np
from scipy import ndimage as nd

SS = 4
L = np.array([0.74, 0.56, 0.38]); L /= np.linalg.norm(L)
BARK = np.array([0.40, 0.29, 0.18])                    # brown on purpose: the page tints only what is grey (leaves)
LEAF = np.array([0.60, 0.60, 0.60])
SNOW = np.array([0.93, 0.95, 1.0])


class Cloud:
    def __init__(s, seed):
        s.r = np.random.default_rng(seed); s.p = []; s.n = []; s.c = []; s.s = []; s.o = []

    def add(s, p, n, c, size, op=1.0):
        k = len(p)
        if not k: return
        s.p.append(np.asarray(p, np.float32)); s.n.append(np.asarray(n, np.float32))
        s.c.append(np.broadcast_to(np.asarray(c, np.float32), (k, 3)).copy())
        s.s.append(np.full(k, size, np.float32)); s.o.append(np.full(k, op, np.float32))

    def leaves(s, p, n, c, size, var=0.12, op=1.0, hue=0.0):
        k = len(p); c = np.asarray(c, np.float32) * (1 + s.r.normal(0, var, (k, 1)))
        if hue: c = c + s.r.normal(0, hue, (k, 3))
        s.add(p, n, np.clip(c, 0, 1), size, op)

    def ball(s, ctr, rad, n, c, size, shell=0.72, var=0.12, lump=0.18, under=None, snow=0.0):
        d = s.r.normal(0, 1, (n, 3)); d /= np.linalg.norm(d, axis=1, keepdims=True); ph = s.r.uniform(0, 6.28, 6)
        w = 1 + lump * (np.sin(d[:, 0] * 5 + ph[0]) * np.sin(d[:, 1] * 6 + ph[1]) + np.sin(d[:, 2] * 7 + ph[2]) * np.sin(d[:, 0] * 8 + ph[3]) * 0.7)
        rr = (shell + (1.05 - shell) * s.r.random(n) ** 0.6) * w; q = d * rr[:, None]
        if under is not None: q[:, 1] = np.where(q[:, 1] < 0, q[:, 1] * under, q[:, 1])
        p = np.asarray(ctr) + q * np.asarray(rad); nn = d / np.asarray(rad); nn /= np.linalg.norm(nn, axis=1, keepdims=True)
        if snow > 0:
            top = d[:, 1] + 0.25 * w + s.r.normal(0, 0.18, n) > 1.25 - snow
            s.leaves(p[~top], nn[~top], c, size, var); nn[top] = nn[top] * 0.5 + [0, 0.6, 0]; s.leaves(p[top] + [0, size * 0.6, 0], nn[top], SNOW, size * 1.15, 0.03)
        else: s.leaves(p, nn, c, size, var)

    def limb(s, a, b, r0, r1, c, n=None, snow=0.0):
        a = np.asarray(a, float); b = np.asarray(b, float); l = np.linalg.norm(b - a); n = n or int(40 + l * (r0 + r1) * 420 + l * 26)
        t = s.r.random(n); th = s.r.uniform(0, 6.28, n); d = (b - a) / (l + 1e-6); u = np.cross(d, [0.3, 0.1, 1.0]); u /= np.linalg.norm(u) + 1e-9; v = np.cross(d, u)
        nn = np.cos(th)[:, None] * u + np.sin(th)[:, None] * v; p = a + (b - a) * t[:, None] + nn * (r0 + (r1 - r0) * t)[:, None]
        streak = 1 + 0.18 * np.sin(th * 7 + t * 3) + s.r.normal(0, 0.08, n); s.add(p, nn, np.clip(np.asarray(c)[None, :] * streak[:, None], 0, 1), max(0.012, (r0 + r1) * 0.26), 1.6)
        if snow > 0 and abs(d[1]) < 0.93:
            flat = 1 - abs(d[1]); m = int(n * 0.55 * snow * flat) + 2; t = s.r.random(m); w = s.r.normal(0, 0.5, m); R = r0 + (r1 - r0) * t; side = np.array([d[2], 0, -d[0]]); side /= np.linalg.norm(side) + 1e-6
            up = R * 0.9 + (0.016 + 0.35 * np.minimum(R, 0.09)) * (0.5 + 0.9 * flat); p = a + (b - a) * t[:, None] + side * (w * R)[:, None]; p[:, 1] += up
            s.add(p, np.tile([0.15, 0.95, 0.2], (m, 1)), SNOW * 0.99, max(0.014, (r0 + r1) * 0.34 + 0.006), 0.5)


def render(cl, w, h, m, foot=0.0, ox=0.0, k=0.55, amb=(0.34, 0.37, 0.40), sun=(1.42, 1.34, 1.20), thr=0.5):
    """w x h pixels at m metres a pixel, the foot of the plant at the bottom centre (+ox metres)."""
    under(cl, (h - 4) * m); P = np.concatenate(cl.p); Nn = np.concatenate(cl.n); C = np.concatenate(cl.c); S = np.concatenate(cl.s); O = np.concatenate(cl.o)
    lo = P.min(0) - 0.5; hi = P.max(0) + 0.5; vs = max(hi - lo) / 84.0; dim = np.maximum(4, np.ceil((hi - lo) / vs).astype(int) + 1)
    G = np.zeros(dim, np.float32); ij = ((P - lo) / vs).astype(int); np.add.at(G, (ij[:, 0], ij[:, 1], ij[:, 2]), O * S * S); G = nd.gaussian_filter(G / (vs * vs), 0.6)
    def march(d, n, st=1.25):
        acc = np.zeros(len(P), np.float32); q = (P - lo) / vs
        for i in range(1, n): acc += nd.map_coordinates(G, (q + np.asarray(d) * (i * st + 0.6)).T, order=1, mode='constant')
        return np.exp(-k * acc * st)
    T = march(L, 26); sky = 0.55 * march((0, 1, 0), 18) + 0.45 * march((0.0, 0.25, 0.97), 10)
    nl = np.clip(Nn @ L * 0.62 + 0.38, 0, 1); lit = np.asarray(sun) * (T * nl)[:, None] + np.asarray(amb) * (0.25 + 1.25 * sky)[:, None] * (0.8 + 0.3 * Nn[:, 1:2])
    # Light as grey on leaves, so that the page's tint is the only colour they have; bark and snow keep the colour of the light.
    grey = (np.ptp(C, axis=1) < 0.03)[:, None]; lum = lit @ np.array([0.35, 0.5, 0.15]); lit = np.where(grey, lum[:, None], lit)
    col = C * lit; col = col / (1 + 0.18 * col.max(1, keepdims=True))
    W, H = w * SS, h * SS; mm = m / SS; X = (P[:, 0] + ox) / mm + W / 2; Y = H - 1 - (P[:, 1] - foot) / mm; Z = P[:, 2]; R = np.clip(S / mm, 0.7, 11)
    img = np.zeros((H * W, 3), np.float32); zb = np.full(H * W, -1e9, np.float32); al = np.zeros(H * W, np.float32); rm = int(np.ceil(R.max()))
    for dy in range(-rm, rm + 1):
        for dx in range(-rm, rm + 1):
            q = dx * dx + dy * dy <= R * R
            if not q.any(): continue
            x = (X[q] + dx).astype(int); y = (Y[q] + dy).astype(int); ok = (x >= 0) & (x < W) & (y >= 0) & (y < H)
            idx = y[ok] * W + x[ok]; z = Z[q][ok]; c = col[q][ok]; od = np.argsort(z, kind='stable'); idx = idx[od]; z = z[od]; c = c[od]
            last = np.zeros(H * W, np.int64) - 1; last[idx] = np.arange(len(idx)); u = np.nonzero(last >= 0)[0]; j = last[u]; b = z[j] > zb[u]; u = u[b]; j = j[b]
            zb[u] = z[j]; img[u] = c[j]; al[u] = 1
    a = al.reshape(h, SS, w, SS).mean((1, 3)); c = (img * al[:, None]).reshape(h, SS, w, SS, 3).sum((1, 3)) / np.maximum(al.reshape(h, SS, w, SS).sum((1, 3)), 1)[..., None]
    return np.dstack([c, a])


def bleed(im):
    """Carry the colour out past the edge, so that shrinking the picture never mixes in black."""
    m = im[..., 3] > 0.25
    if not m.any(): return im
    i = nd.distance_transform_edt(~m, return_distances=False, return_indices=True); out = im.copy(); out[..., :3] = im[..., :3][i[0], i[1]]; return out


# ---------------- in leaf: grey crowns for the page to tint, brown wood ----------------

def crown(seed, H, W, base, n, r0, r1, trunk=BARK, squash=0.74, dome=0.62, limbs=9, tr=0.03, pts=5200, sz=0.085, lift=0.0, lean=0.0, droop=0.0, c=LEAF, snow=0.0):
    """A round-headed tree: a trunk, limbs, and lumps of leaf filling a dome. lean: how far the head hangs to the right."""
    q = Cloud(seed); r = q.r; f = np.array([r.normal(0, 0.03) * W + lean * 0.35, base * 0.95, 0]); q.limb((0, -0.4, 0), f, H * tr, H * tr * 0.72, trunk, 5000, snow)
    for i in range(n):
        az = r.uniform(0, 6.283); u = np.sqrt(r.random()); d = u * W * 0.5 * r.uniform(0.75, 1.0); top = base + (H - base) * (1 - (u * 0.98) ** 2.4) ** dome; R = r.uniform(r0, r1)
        y = base + R * 0.25 + (top - base - R * 0.4) * (0.45 + 0.55 * r.random() ** 0.5) + lift * u * H
        e = np.array([np.cos(az) * (d - R * 0.55) + lean * (y / H) ** 1.4, y, np.sin(az) * (d - R * 0.55)])
        q.ball(e, (R * r.uniform(0.95, 1.3), R * squash, R * r.uniform(0.95, 1.3)), pts, np.asarray(c) * r.uniform(0.82, 1.18), sz, 0.62, 0.15, 0.26, 0.6, snow)
        if i < limbs: q.limb(f, e, H * tr * 0.45, H * tr * 0.14, trunk, 700, snow)
        if droop and u > 0.45:     # hanging hair
            for j in range(int(droop)):
                a0 = az + r.normal(0, 0.35); s0 = e + np.array([np.cos(a0) * R * r.uniform(0.3, 1.05), -R * 0.2, np.sin(a0) * R * r.uniform(0.3, 1.05)]); ln = min(s0[1] - 0.3, r.uniform(0.25, 0.75) * H * 0.62); m = 90
                t = r.random(m); p = s0 + np.stack([np.cos(a0) * 0.35 * t + r.normal(0, .05, m), -ln * t, np.sin(a0) * 0.35 * t + r.normal(0, .05, m)], 1)
                q.leaves(p, np.tile([np.cos(a0) * .6 + .2, 0.5, np.sin(a0) * .6 + .2], (m, 1)), np.asarray(c) * r.uniform(0.85, 1.2), sz * 0.8, 0.1)
    return q


def poplar(seed, H, W, c=LEAF, snow=0.0):
    q = Cloud(seed); r = q.r; q.limb((0, -0.4, 0), (0, H * 0.9, 0), H * 0.013, H * 0.004, BARK, 4000)
    for i in range(130):
        t = r.random(); y = H * (0.09 + 0.88 * t); w = W * 0.5 * (np.sin(np.pi * (0.10 + 0.86 * t)) ** 0.55); az = r.uniform(0, 6.283); d = w * r.uniform(0.2, 0.85)
        R = r.uniform(0.35, 0.62); q.ball((np.cos(az) * d, y, np.sin(az) * d), (R, R * 2.1, R), 1500, np.asarray(c) * r.uniform(0.82, 1.2), 0.07, 0.6, 0.14, 0.25)
    return q


def conifer(seed, H, R, base, nb, c, bark, droop=(-0.42, 0.25), pw=0.75, dens=70, gap=0.3, tr=0.016, flat=0.10, snow=0.0):
    q = Cloud(seed); r = q.r; q.limb((0, -0.5, 0), (r.normal(0, H * 0.006), H * 0.97, 0), H * tr, H * 0.002, bark, 9000); hole = r.uniform(0, 6)
    for i in range(nb):
        t = r.random() ** 0.92; y = H * (base + (0.985 - base) * t); az = r.uniform(0, 6.283); prof = (1 - t) ** pw * min(1, 0.55 + t * 4.5) + 0.03
        f = 0.62 + 0.5 * r.random(); f *= 1 - gap * max(0, np.sin(az + hole + t * 9)) * r.random(); ln = R * prof * f; dr = droop[0] + (droop[1] - droop[0]) * t + r.normal(0, 0.1)
        n = int(dens * ln * (1 + ln * 0.35)) + 40; s = r.random(n) ** 0.62; wd = 0.17 * ln * (1.05 - s) + 0.03 * ln + 0.05; lat = r.normal(0, 0.5, n) * wd
        ver = r.normal(0, 1, n) * (flat * ln * 0.5 + 0.10) - np.abs(lat) * 0.28 - s * s * ln * 0.10; ca, sa = np.cos(az), np.sin(az)
        x = s * ln * ca - lat * sa; z = s * ln * sa + lat * ca; yy = y + s * ln * np.tan(dr) + ver
        nn = np.stack([ca * 0.55 + r.normal(0, .3, n), 0.75 + r.normal(0, .3, n), sa * 0.55 + r.normal(0, .3, n)], 1); nn /= np.linalg.norm(nn, axis=1, keepdims=True)
        tip = np.clip(s - 0.55, 0, 1)[:, None]; p = np.stack([x, np.minimum(yy, H), z], 1); size = H * 0.0016 + 0.032; q.leaves(p, nn, np.asarray(c) * (1 + 0.55 * tip) * r.uniform(0.82, 1.18), size)
        if snow:
            on = r.random(n) < snow * (0.35 + 0.65 * np.exp(-(lat / (wd * 0.55 + 1e-3)) ** 2)); pp = p[on] + [0, size * 0.9 + 0.03 * ln, 0]
            q.leaves(pp, np.tile([0.15, 0.95, 0.25], (len(pp), 1)), SNOW, size * 1.25, 0.03, 0.6)
        if t < 0.35: q.limb((0, y, 0), (ca * ln * .8, y + ln * .8 * np.tan(dr), sa * ln * .8), H * 0.0025, H * 0.001, bark, 160)
    return q


def pine(seed, H, W, c, bark=(0.50, 0.33, 0.21), snow=0.0):
    q = Cloud(seed); r = q.r; lean = r.normal(0, 0.05) * H; q.limb((0, -0.4, 0), (lean, H * 0.82, 0), H * 0.019, H * 0.007, bark, 9000)
    for i in range(34):
        t = r.random(); y = H * (0.40 + 0.56 * t); az = r.uniform(0, 6.28); ln = W * 0.5 * (np.sin(np.pi * (0.14 + 0.78 * t)) ** 0.8) * r.uniform(0.35, 1.05); e = np.array([lean * t + np.cos(az) * ln, y + ln * 0.32, np.sin(az) * ln])
        q.limb((lean * t, y - H * 0.03, 0), e, H * 0.008, H * 0.003, np.asarray(bark) * 0.85, 260)
        for j in range(3): o = r.normal(0, 1, 3) * W * 0.075; R = W * r.uniform(0.075, 0.13); q.ball(e + o, (R * 1.25, R * 0.72, R * 1.2), 2600, np.asarray(c) * r.uniform(0.85, 1.2), 0.09, 0.55, 0.16, 0.3, 0.6, snow)
    return q


# ---------------- bare: every twig, with snow lying on it ----------------

def bare(seed, H, W, bark=(0.36, 0.29, 0.24), snow=0.8, up=0.55, split=3, spread=0.62, tr=0.021, droop=0.0, fork=0.28, lean=0.0, tips=(0.44, 0.34, 0.28), depth=7, white=None):
    """A tree in winter. Each branch bends, throws side shoots and splits until it is a twig."""
    q = Cloud(seed); r = q.r; bark = np.asarray(bark, float); tips = np.asarray(tips, float); out = []
    def grow(p, d, ln, rad, lev):
        k = 3 if lev < 3 else 2; seg = ln / k
        for i in range(k):
            b = d + r.normal(0, 0.10 + 0.03 * lev, 3); b[1] += (0.05 if lev < 3 else 0.02) - droop * lev * 0.10; b /= np.linalg.norm(b); e = p + b * seg; r1 = rad * (1 - 0.30 * (i + 1) / k)
            if e[1] < 0.35: e[1] = 0.35
            col = bark + (tips - bark) * min(1, lev / 5.0)
            if white is not None and rad > 0.028: col = np.asarray(white) * (1 if r.random() > 0.2 else 0.45)
            q.limb(p, e, rad * (1 - 0.30 * i / k), r1, col, None, snow); p = e; d = b
            if lev >= 1 and lev < depth and i < k - 1 and r.random() < 0.85: side(p, d, ln * r.uniform(0.45, 0.7), r1 * 0.5, lev + 1)
        if lev >= depth or rad < 0.005: return
        n = split if lev < 2 else 2 + (r.random() < 0.3)
        for i in range(n): side(p, d, ln * r.uniform(0.66, 0.86), rad * 0.7 * r.uniform(0.72, 0.95), lev + 1, 2 * np.pi * (i + r.uniform(-.2, .2)) / n)
    def side(p, d, ln, rad, lev, az=None):
        az = r.uniform(0, 6.283) if az is None else az; u = np.cross(d, [0.2, 0.3, 1.0]); u /= np.linalg.norm(u); v = np.cross(d, u); sp = spread * r.uniform(0.7, 1.3)
        n = d * np.cos(sp) + (u * np.cos(az) + v * np.sin(az)) * np.sin(sp); n[1] += up * 0.25 * max(0, 1 - droop * lev * 0.6); n[0] *= W / H * 1.25; n[2] *= W / H * 1.25; n /= np.linalg.norm(n); grow(p, n, ln, max(0.004, rad), lev)
    f = np.array([lean * 0.3, H * fork, 0.0]); q.limb((0, -0.4, 0), f, H * tr * 1.25, H * tr, bark if white is None else white, 6000, 0)
    if white is not None:
        for i in range(24): y = r.uniform(0, H * fork); q.ball((lean * 0.3 * y / f[1] + H * tr * 0.7, y, H * tr * 0.5), (H * tr * 0.5, 0.05, H * tr * 0.4), 60, (0.16, 0.13, 0.12), 0.03)
    d0 = np.array([lean / H, 1.0, 0.0]); d0 /= np.linalg.norm(d0); grow(f, d0, H * 0.24, H * tr * 0.9, 0)
    for i in range(split): side(f, d0, H * 0.24 * r.uniform(0.8, 1.1), H * tr * 0.62, 1, 2 * np.pi * i / split)
    return q


def fit(cl, H, W=None, lean=0.0):
    """Scale what grew to the height asked for (branching is a gamble)."""
    P = np.concatenate(cl.p); k = H / max(1e-3, np.quantile(P[:, 1], 0.9995)); w = np.quantile(np.abs(P[:, 0] - lean * 0.5), 0.995) * 2 * k; kx = k if not W else k * min(1.6, max(0.55, W / w))
    for i in range(len(cl.p)): cl.p[i] = cl.p[i] * np.array([kx, k, kx], np.float32)
    return cl


def under(cl, top):
    """Squash what grew taller than its cell: a crown must never be cut off flat."""
    y = max(p[:, 1].max() for p in cl.p) + 0.12
    if y > top:
        for p in cl.p: p[:, 1] *= top / y
    return cl


# ---------------- low things ----------------

def reeds(seed, W, H, n, c=LEAF, plume=(0.46, 0.34, 0.22), dead=0.0, snow=0.0, bulrush=0.12):
    q = Cloud(seed); r = q.r
    for i in range(n):
        x = r.uniform(-W / 2, W / 2); e = 1 - (abs(x) / (W / 2)) ** 3 * 0.6; h = H * r.uniform(0.55, 1.05) * e; z = r.uniform(-0.7, 0.7); lean = r.normal(0.05, 0.10) * h; m = 70; t = np.linspace(0, 1, m)
        bent = r.random() < 0.10 + 0.25 * dead; cx = x + lean * t ** 2; cy = h * t
        if bent: k = r.uniform(0.45, 0.8); cy = np.where(t > k, h * (k + (t - k) * r.uniform(-0.7, 0.2)), cy); cx = cx + np.where(t > k, (t - k) * h * 0.8 * np.sign(r.normal()), 0)
        cc = np.asarray(c) * r.uniform(0.75, 1.25); q.leaves(np.stack([cx, cy, z + 0 * t], 1), np.tile([0.4, 0.5, 0.6], (m, 1)), cc, 0.014, 0.08)
        for j in range(3):      # blades
            t0 = r.uniform(0.15, 0.75); s = np.linspace(0, 1, 40); ln = h * r.uniform(0.25, 0.45); sg = np.sign(r.normal()); px = np.interp(t0, t, cx) + sg * s * ln * 0.42; py = np.interp(t0, t, cy) + ln * (s * 0.95 - s * s * r.uniform(0.35, 0.9))
            q.leaves(np.stack([px, py, z + 0.05 * s], 1), np.tile([0.45, 0.6, 0.5], (40, 1)), cc * 1.05, 0.016, 0.06)
        if not bent and r.random() < bulrush: q.limb((cx[-1], h * 0.98, z), (cx[-1] + 0.01, h * 0.98 + 0.17, z), 0.022, 0.022, (0.30, 0.19, 0.11), 260)
        elif not bent and r.random() < 0.55:
            k = 120; s = r.random(k); q.leaves(np.stack([cx[-1] + 0.10 * s * np.sign(lean + 1e-3) + r.normal(0, .02, k) * (1.2 - s), h + 0.02 + 0.24 * s - 0.10 * s * s + r.normal(0, .015, k), z + r.normal(0, .02, k)], 1), np.tile([0.4, 0.6, 0.4], (k, 1)), plume, 0.014, 0.12)
            if snow and r.random() < snow: q.ball((cx[-1] + 0.05, h + 0.2, z), (0.06, 0.03, 0.05), 90, SNOW, 0.016)
    if snow: 
        for i in range(int(W * 9)): x = r.uniform(-W / 2, W / 2); q.ball((x, r.uniform(0.0, 0.10), r.uniform(-.7, .8)), (0.26, 0.09, 0.2), 260, SNOW, 0.02, 0.6, 0.03)
    return q


def tuft(seed, W, H, n, c=LEAF, snow=0.0, flowers=None):
    q = Cloud(seed); r = q.r
    for i in range(n):
        x = r.normal(0, W * 0.16); az = r.uniform(0, 6.28); out = r.uniform(0.1, 0.9) * W * 0.42; h = H * r.uniform(0.45, 1.0); s = np.linspace(0, 1, 46); z = r.normal(0, W * 0.12)
        px = x + np.cos(az) * out * s ** 1.5; py = h * (1.35 * s - 0.55 * s ** 2.4 * (0.6 + out / W)); pz = z + np.sin(az) * out * s ** 1.5
        q.leaves(np.stack([px, py, pz], 1), np.tile([np.cos(az) * 0.3 + 0.2, 0.8, 0.4], (46, 1)), np.asarray(c) * r.uniform(0.7, 1.25) * 1.0, 0.012 + 0.004 * W, 0.06)
        if flowers is not None and r.random() < 0.16: q.ball((px[-1], py[-1] + 0.03, pz[-1]), (0.045, 0.035, 0.045), 90, flowers[int(r.integers(len(flowers)))], 0.018)
    if snow:
        for i in range(9): q.ball((r.normal(0, W * 0.2), r.uniform(0, H * 0.18), r.normal(0, W * .15)), (W * 0.17, H * 0.13, W * 0.14), 500, SNOW, 0.022, 0.6, 0.03)
    return q

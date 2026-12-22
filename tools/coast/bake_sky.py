#!/usr/bin/python3
"""
Paints every texture of Coast Flight's sky and sea offline and writes page/texsky.js.

    /usr/bin/python3 bake_sky.py            everything
    /usr/bin/python3 bake_sky.py sea foam   only these (the others come from cache/)

Everything here is made from noise and a small volume renderer: no downloaded pictures.
  sea    256  R,G = wave slopes, B = crest height; mip chain made by hand so far water keeps texture
  shade  256  R = sunlight through the clouds, G = gusts and wind lanes, B = kelp and reef patches
  foam   256  R = lace, G = churned white water, B = fine grain
  deck   256  the top of the fog: R = lit by a high sun, G = lit by a low one, B = height
  clouds 1024x512 RGBA  cumulus from a volume renderer: R = high sun, G = low sun, B = sky light, A
  sky    1024x256  R = high cloud, G = distant bank light, B = distant bank cover
"""
import sys, os, tempfile, hashlib, inspect, base64, time
import numpy as np
from scipy import ndimage as ndi
from multiprocessing import Pool
from PIL import Image

HERE = os.path.dirname(os.path.abspath(__file__))
PAGE = os.environ.get('COAST_PAGE') or os.path.join(HERE, '..', '..', 'app', 'src', 'main', 'assets', 'coastflight')
WORK = os.environ.get('COAST_WORK') or os.path.join(tempfile.gettempdir(), 'coast-art')   # previews, never the repo
os.makedirs(WORK, exist_ok=True)
CACHE = WORK
OUT = os.path.join(PAGE, 'texsky.js')


def sm(a, b, x):
    t = np.clip((x - a) / (b - a), 0, 1)
    return t * t * (3 - 2 * t)


def equal(a):
    """Histogram-equalised to 0..1, so a threshold in a shader is a coverage."""
    r = np.argsort(np.argsort(a.ravel())).astype(np.float64)
    return (r / (a.size - 1)).reshape(a.shape)


def fnoise(shape, rng, lo, hi, p=0.0, aniso=None):
    """Tiling noise, band-limited to lo..hi cycles a tile, amplitude ~ k^-p. aniso(kx, ky) scales it."""
    n, m = shape
    ky = np.fft.fftfreq(n)[:, None] * n
    kx = np.fft.fftfreq(m)[None, :] * m
    k = np.sqrt(kx * kx + ky * ky) + 1e-9
    amp = np.where(k > 0.5, k ** -(p + 1.0), 0) * np.exp(-(lo / k) ** 4) * np.exp(-(k / hi) ** 4)
    if aniso is not None:
        amp = amp * aniso(kx, ky, k)
    f = np.fft.fft2(rng.standard_normal(shape)) * amp
    a = np.real(np.fft.ifft2(f))
    return (a - a.mean()) / (a.std() + 1e-12)


def worley(n, cells, rng, k=2):
    """Tiling distances to the k nearest of cells*cells jittered points, in cell units."""
    pts = (np.stack(np.meshgrid(np.arange(cells), np.arange(cells), indexing='ij'), -1).reshape(-1, 2)
           + rng.random((cells * cells, 2))) / cells
    from scipy.spatial import cKDTree
    t = cKDTree(pts, boxsize=1.0)
    g = (np.arange(n) + 0.5) / n
    q = np.stack(np.meshgrid(g, g, indexing='ij'), -1).reshape(-1, 2)
    d, _ = t.query(q, k=k)
    return [d[:, i].reshape(n, n) * cells for i in range(k)]


def u8(a):
    return np.clip(np.round(a * 255), 0, 255).astype(np.uint8)


# ------------------------------------------------------------------ the sea's waves

def sea():
    n = 256
    rng = np.random.default_rng(11)

    def spread(deg, power):
        a = np.radians(deg)

        def f(kx, ky, k):
            c = (kx * np.cos(a) + ky * np.sin(a)) / k
            return np.abs(c) ** power
        return f
    # Swell from one quarter, wind chop from another, and small stuff from all round.
    h = 1.0 * fnoise((n, n), rng, 4.5, 11, 0.4, spread(12, 7))
    h = h + 0.62 * fnoise((n, n), rng, 9, 30, 0.6, spread(-24, 3))
    h = h + 0.30 * fnoise((n, n), rng, 22, 80, 0.5, spread(30, 1.2))
    h = h / h.std()
    h = np.exp(0.42 * h)          # crests sharper than troughs
    h = (h - h.mean()) / h.std()
    levels = []
    size = n
    H = h
    base = None
    while size >= 1:
        if size >= 4:
            k = np.fft.fftfreq(size) * size * 2 * np.pi
            F = np.fft.fft2(H)
            sx = np.real(np.fft.ifft2(F * 1j * k[None, :]))
            sy = np.real(np.fft.ifft2(F * 1j * k[:, None]))
        else:
            sx = np.zeros((size, size)); sy = sx
        s = np.sqrt((sx * sx + sy * sy).mean() / 2)
        if base is None:
            base = s
        # Each level's slopes are brought most of the way back to the first's: far water keeps its grain.
        keep = min(1.0, 0.80 ** len(levels) * 1.0)
        g = keep / (s + 1e-9) if s > 1e-6 else 0
        b = (H - H.mean()) / (H.std() + 1e-9) if size > 1 else H * 0
        fade = 0.92 ** len(levels)
        levels.append(np.stack([0.5 + sx * g * 0.17, 0.5 + sy * g * 0.17, 0.5 + b * 0.19 * fade], -1))
        if size == 1:
            break
        H = H.reshape(size // 2, 2, size // 2, 2).mean((1, 3))
        size //= 2
    return chain(levels)


def chain(levels):
    """A mip chain in one picture: level 0 on the left, the rest stacked down the right."""
    n = levels[0].shape[0]
    im = np.zeros((n, n + n // 2, 3))
    im[:, :n] = levels[0]
    y = 0
    for l in levels[1:]:
        s = l.shape[0]
        im[y:y + s, n:n + s] = l
        y += s
    return Image.fromarray(u8(im)), dict(lossless=True)


# ------------------------------------------------------------------ cloud shadow, gusts, kelp

def shade():
    n = 256
    rng = np.random.default_rng(23)
    c = fnoise((n, n), rng, 1.6, 9, 0.9) + 0.35 * fnoise((n, n), rng, 6, 30, 0.6)
    r = 1 - sm(0.62, 0.86, equal(c)) * 1.0
    r = ndi.gaussian_filter(r, 1.0, mode='wrap')

    def along(kx, ky, k):
        # Long in the wind's direction: energy only in wavenumbers across it.
        a = np.radians(24)
        c = (kx * np.cos(a) + ky * np.sin(a)) / k
        return np.exp(-(c / 0.22) ** 2)
    lanes = fnoise((n, n), rng, 3, 34, 0.55, along)
    gust = fnoise((n, n), rng, 2, 14, 0.7)
    g = equal(lanes * 0.55 + gust * 0.75)
    b = equal(fnoise((n, n), rng, 5, 60, 0.35) + 0.8 * fnoise((n, n), rng, 3, 9, 0.5))
    return Image.fromarray(u8(np.stack([r, g, b], -1))), dict(lossless=True)


# ------------------------------------------------------------------ foam

def foam():
    n = 256
    rng = np.random.default_rng(5)
    warp = [fnoise((n, n), rng, 2, 9, 0.7) * 5.5, fnoise((n, n), rng, 2, 9, 0.7) * 5.5]
    yy, xx = np.meshgrid(np.arange(n), np.arange(n), indexing='ij')

    def warped(a):
        return ndi.map_coordinates(a, [yy + warp[0], xx + warp[1]], order=1, mode='grid-wrap')
    lace = 0
    for cells, w in ((9, 1.0), (19, 0.75), (39, 0.45)):
        d = worley(n, cells, rng)
        edge = 1 - np.clip((d[1] - d[0]) * 1.7, 0, 1)     # bright along the cell walls
        lace = lace + w * warped(edge) ** 1.5
    lace = lace + 0.55 * fnoise((n, n), rng, 2, 8, 0.5)
    r = equal(lace)
    d = worley(n, 26, rng)
    churn = (1 - d[0]) * 0.8 + 0.5 * fnoise((n, n), rng, 4, 14, 0.4) + 0.25 * fnoise((n, n), rng, 20, 90, 0.2)
    g = equal(churn)
    b = equal(fnoise((n, n), rng, 12, 110, 0.0))
    return Image.fromarray(u8(np.stack([r, g, b], -1))), dict(lossless=False, quality=92)


# ------------------------------------------------------------------ the top of the fog

def wnoise(shape, rng, cells):
    """Tiling (in x and z) smooth 3-D noise: cells = [(cells across, weight)]."""
    out = np.zeros(shape, np.float32)
    n, h, _ = shape
    for c, w in cells:
        ny = max(2, int(np.ceil(c * h / n))) + 3
        g = rng.standard_normal((c, ny, c)).astype(np.float32)
        q = np.arange(n) / n * c
        y = np.arange(h) / n * c + 1
        co = np.stack(np.meshgrid(q, y, q, indexing='ij'))
        # Wrapping across, clamped upward: pad the tile by hand.
        gp = np.pad(g, ((3, 3), (0, 0), (3, 3)), mode='wrap')
        co[0] += 3; co[2] += 3
        out += w * ndi.map_coordinates(gp, co, order=2, mode='nearest').astype(np.float32)
    return out


def deck():
    """Looking straight down on a layer of stratocumulus: the same volume renderer, tiled."""
    n = 384
    H = 72
    rng = np.random.default_rng(78)

    def along(kx, ky, k):
        a = np.radians(80)
        c = np.abs(kx * np.cos(a) + ky * np.sin(a)) / k
        return 0.18 + c ** 3
    h = 0.55 * fnoise((n, n), rng, 2.2, 7, 0.7, along)       # wind waves, crests across the route
    wx = fnoise((n, n), rng, 2, 8, 0.8) * 10
    wz = fnoise((n, n), rng, 2, 8, 0.8) * 10
    ii, jj = np.meshgrid(np.arange(n), np.arange(n), indexing='ij')
    for cells, w in ((6, 1.5), (12, 0.95), (25, 0.5)):
        d = ndi.map_coordinates(worley(n, cells, rng)[0], [ii + wx, jj + wz], order=1, mode='grid-wrap')
        bump = np.sqrt(np.clip(1.15 - d * d, 0, None))
        h = h + w * (bump - bump.mean()) * 1.5
    h = (h - h.mean()) / h.std()
    top = H * 0.50 + np.clip(h, -2.4, 2.2) * H * 0.175
    y = np.arange(H)[None, :, None]
    er = wnoise((n, H, n), rng, [(14, 0.45), (30, 0.32), (62, 0.2)])
    f = (top[:, None, :] - y) / 7.0 + er * 0.95
    dens = np.clip(f * 0.55 + 0.2, 0, 1).astype(np.float32)
    sig = 0.13
    lights = []
    # (x inland, y up, z along the route). The sun stands to seaward and a little ahead.
    for L in (np.array([-0.62, 0.66, 0.42]), np.array([-0.96, 0.24, 0.10])):
        L = L / np.linalg.norm(L)
        ax = int(np.argmax(np.abs(L)))
        D = np.moveaxis(dens, ax, 0)
        others = [i for i in range(3) if i != ax]
        st = [L[o] / abs(L[ax]) for o in others]
        m = D.shape[0]
        order = list(range(m - 1, -1, -1)) if L[ax] > 0 else list(range(m))
        T = np.zeros_like(D)
        prev = np.zeros(D.shape[1:], np.float32)
        for lap in range(1 if ax == 1 else 2):
            for i in order:
                if ax == 1:
                    q = ndi.shift(prev, (-st[0], -st[1]), order=1, mode='grid-wrap')
                else:            # marching across: wraps along the route, open above
                    q = ndi.shift(prev, (-st[0], 0), order=1, mode='constant', cval=0)
                    q = ndi.shift(q, (0, -st[1]), order=1, mode='grid-wrap')
                T[i] = q
                prev = q + D[i] * sig / abs(L[ax])
        t = np.moveaxis(T, 0, ax)
        lights.append(0.44 * np.exp(-0.8 * t) + 0.34 * np.exp(-0.2 * t) + 0.22 * np.exp(-0.045 * t))
    a = 1 - np.exp(-dens * sig * 1.6)
    a = a[:, ::-1, :]                    # from the top down
    tr = np.cumprod(np.concatenate([np.ones((n, 1, n), np.float32), 1 - a[:, :-1]], 1), 1)
    w = tr * a
    out = [(w * l[:, ::-1, :]).sum(1) for l in lights]
    hgt = (w * (H - 1 - np.arange(H))[None, :, None]).sum(1)
    out = [(o - np.percentile(o, 0.5)) / (np.percentile(o, 99.7) - np.percentile(o, 0.5)) for o in out]
    # Rows are the route (v), columns run inland (u).
    im = np.stack([out[0].T, out[1].T, equal(hgt).T], -1)
    im = np.stack([np.asarray(Image.fromarray(np.tile(im[..., c], (3, 3)).astype(np.float32), 'F').resize((768, 768), Image.LANCZOS))[256:512, 256:512] for c in range(3)], -1)
    return Image.fromarray(u8(im)), dict(lossless=False, quality=93)


# ------------------------------------------------------------------ cumulus: a small volume renderer

def vol_noise(shape, rng, scales):
    """Sum of trilinear value noises; scales = [(voxels per cell, weight)]."""
    out = np.zeros(shape, np.float32)
    for s, w in scales:
        g = rng.standard_normal([int(np.ceil(d / s)) + 3 for d in shape]).astype(np.float32)
        z = ndi.zoom(g, s, order=2, mode='nearest')
        o = [int(rng.integers(0, max(1, s))) for _ in shape]
        out += w * z[o[0]:o[0] + shape[0], o[1]:o[1] + shape[1], o[2]:o[2] + shape[2]]
    return out


def billow(shape, rng, cell):
    """Round lumps with sharp creases between (inverted distance to scattered points)."""
    from scipy.spatial import cKDTree
    n = [int(np.ceil(d / cell)) + 2 for d in shape]
    g = np.stack(np.meshgrid(*[np.arange(k) - 0.5 for k in n], indexing='ij'), -1).reshape(-1, 3)
    pts = (g + rng.random(g.shape)) * cell
    t = cKDTree(pts)
    # Half resolution is enough and eight times quicker.
    q = np.stack(np.meshgrid(*[np.arange(0, d, 2) for d in shape], indexing='ij'), -1).reshape(-1, 3)
    d, _ = t.query(q, k=1, workers=2)
    a = (1 - d / cell).reshape([len(range(0, k, 2)) for k in shape]).astype(np.float32)
    a = ndi.zoom(a, 2, order=1)[:shape[0], :shape[1], :shape[2]]
    return a


def march(dens, L, sig):
    """Optical depth from each voxel toward the light L = (x, y up, z away), slice by slice."""
    ax = int(np.argmax(np.abs(L)))
    D = np.moveaxis(dens, ax, 0)
    others = [i for i in range(3) if i != ax]
    st = [L[o] / abs(L[ax]) for o in others]
    step = 1 / abs(L[ax])
    n = D.shape[0]
    T = np.zeros_like(D)
    order = range(n - 1, -1, -1) if L[ax] > 0 else range(n)
    prev = None
    for i in order:
        if prev is None:
            T[i] = 0
        else:
            T[i] = ndi.shift(prev, (-st[0], -st[1]), order=1, mode='constant', cval=0)
        prev = T[i] + D[i] * step * sig
    return np.moveaxis(T, 0, ax)


SUN_HI = np.array([0.60, 0.72, -0.34]); SUN_HI /= np.linalg.norm(SUN_HI)
SUN_LO = np.array([0.96, 0.20, -0.18]); SUN_LO /= np.linalg.norm(SUN_LO)


def render_volume(dens, sig, see=None):
    """Orthographic view along +z. Returns light under each sun, sky light, alpha (rows top down)."""
    lights = []
    for L in (SUN_HI, SUN_LO):
        t = march(dens, L, sig)
        # Single scatter plus two softer orders standing in for the light that bounces inside.
        lights.append(0.20 * np.exp(-0.7 * t) + 0.48 * np.exp(-0.15 * t) + 0.32 * np.exp(-0.04 * t))
        del t
    up = march(dens, np.array([0.0, 1.0, 0.0]), sig)
    ny = dens.shape[1]
    hgt = (np.arange(ny) / ny)[None, :, None]
    sky = 0.46 * np.exp(-0.10 * up) + 0.24 + 0.30 * np.minimum(1, hgt * 1.7)
    see = see or sig                # how opaque it is to the eye: less than to the sun, so its edges are thin
    a = 1 - np.exp(-dens * see)
    tr = np.exp(-np.concatenate([np.zeros(dens.shape[:2] + (1,), np.float32), np.cumsum(dens * see, 2)[:, :, :-1]], 2))
    w = tr * a
    A = w.sum(2)
    res = [((w * c).sum(2) / np.maximum(A, 1e-4)) for c in (lights[0], lights[1], sky)]
    return [np.flipud(r.T) for r in res + [A]]


def heap(rng, W, H, D, humps, size):
    """The lobes of one cloud, packed under a skyline. humps = [(across, height, half width)] in fractions
    of the box; the skyline is their rounded union, and no lobe pokes out of it. Returns [(x, y, z, r)]."""
    xs = np.linspace(0, 1, 201)
    sky = np.zeros(201)
    for x, h, w in humps:
        q = np.clip(1 - ((xs - x) / w) ** 2, 0, 1)
        sky = np.maximum(sky, h * q ** 0.5)
    on = np.where(sky > 0.10)[0]
    # A round crown for each hump first, then the lobes that heap up around them.
    B = [(x * W, h * H - 0.62 * w * W, D * 0.5, 0.62 * w * W) for x, h, w in humps]
    for _ in range(int(46 / size ** 2)):
        i = int(rng.choice(on))
        top = sky[i] * H
        r = min(top * 0.62, size * H * rng.uniform(0.15, 0.27) * (0.7 + 0.6 * sky[i]))
        if r < 0.05 * H:
            continue
        u = rng.uniform(0, 1) ** 0.55
        y = r * 0.35 + max(0, top - r * 1.25) * u
        # Lower lobes reach further out toward the viewer: a heap, not a wall.
        z = D * (0.5 + rng.uniform(-0.30, 0.30) * (1.15 - 0.75 * y / H))
        B.append((xs[i] * W, y, z, r))
    return B


def cumulus(seed, W, H, D, humps, size=1.0, lumpy=1.0, wisp=1.0, sig=0.085):
    """Few, large, soft lobes; one flat floor; an edge that frays instead of ending."""
    rng = np.random.default_rng(seed)
    k = H / 192.0
    full = (W, H, D)
    big = [vol_noise(full, rng, [(max(8, int(60 * k)), 0.7), (max(5, int(28 * k)), 0.35)]) * 10 * k for _ in range(3)]
    S = np.full(full, -1.0, np.float32)
    for x, y, z, r in heap(rng, W, H, D, humps, size):
        gx = (np.arange(W) - x)[:, None, None] + big[0]
        gy = (np.arange(H) - y)[None, :, None] + big[1]
        gz = (np.arange(D) - z)[None, None, :] + big[2]
        s = 1 - np.sqrt(gx * gx + gy * gy + gz * gz) / r
        # A smooth union: lobes melt into each other instead of meeting in a crease.
        h = np.clip(0.5 + (s - S) / 0.30, 0, 1)
        S = S * (1 - h) + s * h + 0.075 * h * (1 - h)
        S = S.astype(np.float32)
    del big
    b1 = billow(full, rng, max(10, int(40 * k)))
    b2 = billow(full, rng, max(6, int(19 * k)))
    fb = vol_noise(full, rng, [(max(5, int(34 * k)), 0.42), (max(4, int(15 * k)), 0.32), (max(2, int(7 * k)), 0.22), (max(2, int(3 * k)), 0.12)])
    y = np.arange(H)[None, :, None] / H
    f = np.maximum(S, -0.7) + lumpy * (0.36 * (b1 - 0.52) + 0.20 * (b2 - 0.52)) + 0.19 * wisp * fb
    dens = np.clip(f * 1.45 + 0.34, 0, 1).astype(np.float32)
    dens = dens * dens * (3 - 2 * dens)
    # Thin places: a slow noise eats into the outer parts until the sky shows through, never into the heart.
    thin = vol_noise(full, rng, [(max(6, int(44 * k)), 0.7), (max(4, int(17 * k)), 0.35)])
    dens *= 0.10 + 0.90 * sm(-0.55, 0.55, thin * 0.8 + S * 2.6 + 0.15)
    # The floor: flat, a little ragged, thinning over a tenth of the height.
    dens *= sm(0.0, 0.13, y - 0.05 + 0.030 * fb)
    # Nothing may touch the walls of the box: a cut edge shows.
    ex = np.minimum(np.arange(W), W - 1 - np.arange(W))[:, None, None] / (0.07 * W)
    et = np.clip((H - 1 - np.arange(H)) / (0.08 * H), 0, 1)[None, :, None]
    dens = (dens * np.clip(ex, 0, 1) * et).astype(np.float32)
    res = render_volume(dens, sig / k, 0.40 * sig / k)
    # Light wanders inside a cloud: what is left of the small contrasts is smoothed away, the edge is not.
    A = res[3]
    q = 3.2 * k
    bl = ndi.gaussian_filter(A, q) + 1e-4
    lit = [0.45 * c + 0.55 * ndi.gaussian_filter(c * A, q) / bl for c in res[:3]]
    return lit + [0.65 * ndi.gaussian_filter(A, 0.8 * k) + 0.35 * ndi.gaussian_filter(A, 4.5 * k)]


def box(im, w, h):
    """Resample to w x h."""
    H, W = im.shape
    how = Image.BOX if W >= 2 * w else Image.BICUBIC
    return np.clip(np.asarray(Image.fromarray(im.astype(np.float32), 'F').resize((w, h), how)), 0, None)


def clouds():
    AT = np.zeros((512, 1024, 4))
    AT[..., :3] = 0.6

    def put(res, x, y, w, h):
        lo, ls, sk, A = [box(r * (res[3] if i < 3 else 1), w - 8, h - 8) for i, r in enumerate(res)]
        a = np.maximum(A, 1e-4)
        rgb = np.stack([lo / a, ls / a, sk / a], -1)
        # Spread the colours out under the clear parts, so filtering never pulls in a dark rim.
        solid = A > 0.03
        idx = ndi.distance_transform_edt(~solid, return_distances=False, return_indices=True)
        rgb = rgb[idx[0], idx[1]]
        cell = AT[y + 4:y + h - 4, x + 4:x + w - 4]
        cell[..., :3] = rgb
        cell[..., 3] = np.clip(A * 1.02 - 0.008, 0, 1)
    t0 = time.time()
    # Two broad ones, two that heap up, two small flat ones. Each job: seed, box, humps, lobe size, lumps, wisps.
    jobs = [((3, 384, 192, 150, ((0.17, 0.26, 0.10), (0.31, 0.48, 0.12), (0.46, 0.76, 0.15), (0.62, 0.56, 0.14), (0.77, 0.36, 0.12), (0.88, 0.20, 0.06)), 1.0, 1.25, 1.5), (0, 0, 512, 256)),
            ((8, 384, 192, 150, ((0.20, 0.30, 0.10), (0.35, 0.50, 0.14), (0.52, 0.36, 0.14), (0.68, 0.70, 0.16), (0.82, 0.32, 0.08)), 0.9, 1.25, 1.7), (512, 0, 512, 256)),
            ((21, 224, 224, 150, ((0.21, 0.32, 0.12), (0.38, 0.62, 0.15), (0.57, 0.84, 0.17), (0.76, 0.46, 0.14)), 0.78, 1.35, 1.5), (0, 256, 256, 256)),
            ((37, 224, 224, 150, ((0.22, 0.44, 0.13), (0.41, 0.80, 0.17), (0.61, 0.60, 0.16), (0.79, 0.34, 0.12)), 0.78, 1.35, 1.5), (256, 256, 256, 256)),
            ((47, 288, 144, 120, ((0.24, 0.32, 0.13), (0.46, 0.56, 0.18), (0.72, 0.38, 0.16)), 0.9, 1.1, 2.0, 0.070), (512, 256, 256, 128)),
            ((59, 288, 144, 120, ((0.18, 0.20, 0.10), (0.35, 0.36, 0.14), (0.55, 0.46, 0.17), (0.72, 0.30, 0.13), (0.86, 0.18, 0.07)), 0.9, 1.1, 2.2, 0.065), (768, 256, 256, 128))]
    if TEST:                    # two thirds of the size, a third of the wait
        jobs = [((j[0],) + tuple(int(v * 0.66) // 2 * 2 for v in j[1:4]) + j[4:], at) for j, at in jobs]
    # The big volumes take a minute and a half: kept, by their numbers and the code, for the next run.
    key = os.path.join(CACHE, 'cumulus-%s.npz' % hashlib.md5((repr([j[0] for j in jobs]) + ''.join(inspect.getsource(f) for f in (heap, cumulus, render_volume, billow, vol_noise))).encode()).hexdigest()[:8])
    if os.path.exists(key):
        z = np.load(key)
        made = [[z['%d_%d' % (i, k)] for k in range(4)] for i in range(len(jobs))]
    else:
        with Pool(4) as pool:
            made = pool.starmap(cumulus, [j[0] for j in jobs])
        np.savez_compressed(key, **{'%d_%d' % (i, k): np.float32(m[k]) for i, m in enumerate(made) for k in range(4)})
    for (_, at), res in zip(jobs, made):
        put(res, *at)
    # A ragged bank of fog, long and torn, and a smaller scrap of it.
    def shred(seed, W, H, D, stretch, tear, sig):
        rng = np.random.default_rng(seed)
        big = vol_noise((W // stretch + 4, H, D), rng, [(34, 0.55), (15, 0.35), (7, 0.22), (4, 0.10)])
        fb = ndi.zoom(big, (stretch, 1, 1), order=1)[:W]
        gx = (np.arange(W) / W - 0.5)[:, None, None] / 0.49
        gy = (np.arange(H) / H - 0.42)[None, :, None] / 0.46
        gz = (np.arange(D) / D - 0.5)[None, None, :] / 0.5
        env = np.clip(1 - gx * gx - gy * gy - gz * gz, 0, 1)
        dens = np.clip(env * 1.25 - 0.48 + tear * fb, 0, 1) * sm(0, 0.45, env)
        # Mist has no edges: blurred after the light is worked out, most at its foot.
        out = render_volume(dens.astype(np.float32), sig)
        A = ndi.gaussian_filter(np.pad(out[3], 24), H / 16)[24:-24, 24:-24]
        res = [ndi.gaussian_filter(np.pad(c * out[3], 24), H / 16)[24:-24, 24:-24] / np.maximum(A, 1e-4) for c in out[:3]]
        yy = np.linspace(-1, 1, A.shape[0])[:, None]
        xx = np.linspace(-1, 1, A.shape[1])[None, :]
        return res + [A * sm(0, 0.45, 1 - xx * xx - yy * yy)]
    put(shred(91, 384, 150, 110, 3, 0.62, 0.050), 512, 384, 256, 128)
    put(shred(18, 170, 170, 120, 1, 0.60, 0.050), 768, 384, 128, 128)
    yy, xx = np.meshgrid(np.arange(128) - 63.5, np.arange(128) - 63.5, indexing='ij')
    r = np.sqrt(xx * xx + yy * yy) / 62.0
    glow = np.clip((1 / (1 + 14 * r * r) - 1 / 15.0) / (1 - 1 / 15.0), 0, 1)
    AT[384:, 896:, :3] = 1
    AT[384:, 896:, 3] = glow
    AT[..., 3] = np.clip(AT[..., 3], 0, 1)
    for i in range(3):   # use the range of a byte
        AT[..., i] = np.clip(AT[..., i], 0, 1)
    print('  clouds', time.time() - t0, 'light range', [np.percentile(AT[..., i][AT[..., 3] > .5], (2, 50, 98)).round(2) for i in range(3)])
    return Image.fromarray(u8(AT), 'RGBA'), dict(lossless=False, quality=88, exact=True, alpha_quality=90)


# ------------------------------------------------------------------ high cloud and the banks on the horizon

TEST = 'test' in sys.argv
STRIP = 40        # rows of the banks, at the bottom; four empty rows; then the high cloud
BANK_V = 0.135    # sin(elevation) / 0.6 where the one ends and the other begins


def sky():
    W, H = 1024, 256
    # High cloud lives on a plane, seen in perspective: noise is looked up where the line of sight
    # meets it. Three different skies, one to a channel, which the page fades between along the coast.
    n = 1024
    yy, xx = np.meshgrid(np.arange(n), np.arange(n), indexing='ij')

    def combed(rng, deg, tight, lo, bend):
        def fib(kx, ky, k):
            a = np.radians(deg)
            c = (kx * np.cos(a) + ky * np.sin(a)) / k
            return np.exp(-(c / tight) ** 2)
        f = fnoise((n, n), rng, lo, 230, 0.35, fib)
        w = fnoise((n, n), rng, 2, 8, 1.0) * bend
        return ndi.map_coordinates(f, [yy + w, xx + np.roll(w, 300, 0)], order=1, mode='grid-wrap')

    # 1. Mares' tails: combed fibres in separate sheaves.
    rng = np.random.default_rng(404)
    fibres = combed(rng, 63, 0.30, 5, 7)
    mass = fnoise((n, n), rng, 2.0, 12, 0.8)
    tails = sm(-0.1, 2.8, mass * 0.95 + fibres * 0.8) * 0.9

    # 2. A mackerel sky: ripples and small flakes in a few large, torn fields.
    rng = np.random.default_rng(77)
    warp = fnoise((n, n), rng, 3, 14, 0.8)
    q = ndi.map_coordinates(worley(n, 64, rng)[0], [yy + warp * 9, xx + np.roll(warp, 211, 1) * 9], order=1, mode='grid-wrap')
    flake = ndi.gaussian_filter(np.clip(1.05 - q * 1.05, 0, 1), 1.6, mode='wrap')
    rows = 0.5 + 0.5 * np.sin((xx * 0.34 + yy * 0.94) * 2 * np.pi * 34 / n + warp * 1.6)
    field = fnoise((n, n), rng, 1.5, 7, 0.9) + 0.35 * fnoise((n, n), rng, 8, 40, 0.8)
    mack = sm(0.05, 1.7, field) * np.clip(0.25 + 1.0 * flake * (0.55 + 0.6 * rows), 0, 1)

    # 3. A thin veil: long bands across the sky, smooth, with a few bright threads in them.
    rng = np.random.default_rng(915)
    bands = combed(rng, 118, 0.22, 2, 22)
    threads = combed(rng, 126, 0.16, 12, 10)
    soft = fnoise((n, n), rng, 1.4, 6, 1.0)
    veil = sm(-0.4, 2.4, bands * 0.75 + soft * 0.8) * (0.62 + 0.38 * sm(-0.5, 2.0, threads))

    planes = [np.clip(p, 0, 1) for p in (tails, mack, veil)]
    far = [ndi.gaussian_filter(p, 3.0, mode='wrap') for p in planes]
    vfar = [ndi.gaussian_filter(p, 8.0, mode='wrap') for p in planes]
    out = np.zeros((H, W, 3))
    az = (np.arange(W) + 0.5) / W * np.pi
    top = H - STRIP - 4
    for r in range(top):
        v = BANK_V + (r + 0.5) / top * (1 - BANK_V)
        s = v * 0.6                     # sin elevation
        c = np.sqrt(1 - s * s)
        dist = c / (s + 0.035)          # the earth curves away, so the plane never quite reaches the horizon
        k = sm(0.88, 1.0, np.arange(W) / W)
        for i in range(3):
            src = planes[i] if dist < 4 else far[i] if dist < 7 else vfar[i] if dist > 9 else None

            def look(a):
                x = (np.cos(a) * dist * 88 + 311) % n
                y = (np.sin(a) * dist * 88 + 97) % n
                if src is not None:
                    return ndi.map_coordinates(src, [y, x], order=1, mode='grid-wrap')
                m = (dist - 7) / 2
                return ndi.map_coordinates(far[i], [y, x], order=1, mode='grid-wrap') * (1 - m) + ndi.map_coordinates(vfar[i], [y, x], order=1, mode='grid-wrap') * m
            # The 180-degree tile closes on itself: blend the last tenth into what comes before the first.
            t = look(az) * (1 - k) + look(az - np.pi) * k
            out[STRIP + 4 + r, :, i] = t * sm(BANK_V, 0.29, v) * (1 - 0.65 * sm(0.55, 1.0, v))
    # Banks of cumulus along the horizon, from the same volume renderer, wide and small: R light, G cover.
    A = np.zeros((STRIP, W)); Lt = np.full((STRIP, W), 0.5)
    r2 = np.random.default_rng(6)
    for i, (x, w, h, y0) in enumerate([(40, 250, 33, 1), (250, 190, 20, 0), (420, 300, 37, 1), (650, 150, 17, 0),
                                      (742, 240, 30, 1), (905, 170, 24, 0), (150, 150, 14, 0), (570, 160, 15, 0)]):
        m = int(r2.integers(4, 7))
        humps = tuple((0.14 + 0.72 * (j + r2.uniform(-.2, .2)) / (m - 1), r2.uniform(0.35, 0.85), r2.uniform(0.09, 0.17)) for j in range(m))
        res = cumulus(200 + i * 7, 4 * 90, 90, 80, humps, 1.0, 1.0, 1.0, 0.10)
        hi, lo, sk, a = [box(q, w, h) for q in res]
        li = np.flipud(hi * 0.35 + lo * 0.45 + sk * 0.3)
        a = np.flipud(a)
        xs = (np.arange(w) + x) % W
        rows_ = np.arange(h) + y0
        old = A[np.ix_(rows_, xs)]
        Lt[np.ix_(rows_, xs)] = Lt[np.ix_(rows_, xs)] * (1 - a) + li * a
        A[np.ix_(rows_, xs)] = 1 - (1 - old) * (1 - a)
    A[-2:] = 0
    out[:STRIP, :, 0] = Lt
    out[:STRIP, :, 1] = np.clip(A, 0, 1)
    return Image.fromarray(u8(out)), dict(lossless=False, quality=93)


# ------------------------------------------------------------------ pack

ALL = dict(sea=sea, shade=shade, foam=foam, deck=deck, clouds=clouds, sky=sky)


def main():
    os.makedirs(CACHE, exist_ok=True)
    want = [w for w in sys.argv[1:] if w != 'test'] or list(ALL)
    js = ["'use strict';\n\n/* Generated by tools/coast/bake_sky.py - do not edit. Coast Flight's sky and sea textures, painted offline. */\n\n"]
    total = 0
    for name, fn in ALL.items():
        p = os.path.join(CACHE, name + '.webp')
        if name in want or not os.path.exists(p):
            t0 = time.time()
            im, opt = fn()
            im.save(os.path.join(CACHE, name + '.png'))
            im.save(p, 'WEBP', method=6, **opt)
            print(name, im.size, im.mode, os.path.getsize(p) // 1024, 'KB', round(time.time() - t0, 1), 's')
        d = open(p, 'rb').read()
        s = base64.b64encode(d).decode()
        total += len(s)
        js.append("var TEXSKY_%s = 'data:image/webp;base64,%s';\n" % (name.upper(), s))
    open(OUT, 'w').write(''.join(js))
    print('texsky.js', total // 1024, 'KB')


if __name__ == '__main__':
    main()

"""Sculpting for ZOMBIE RUN: soft volumes blended together, turned into a light mesh, unwrapped and painted.

A figure is a list of solids (body, head, hands...). A solid is a list of layers (shirt over trousers over
skin), each a handful of blended volumes tied to bones, with its own folds and its own paint. The mesh is only
as fine as it has to be; the folds, seams and shade that it is too coarse for are painted from the volumes
themselves, so they sit exactly where the shape has them. Only numpy, scipy and Pillow.
"""
import heapq, math
import numpy as np

F = np.float32


def v3(*a):
    return np.array(a, F)


# ---------------------------------------------------------------- noise

def _h(i, j, k, seed):
    n = (i * 374761393 + j * 668265263 + k * 2147483647 + seed * 974634777) & 0xFFFFFFFF
    n = ((n ^ (n >> 13)) * 1274126177) & 0xFFFFFFFF
    return ((n ^ (n >> 16)) & 0xFFFF).astype(F) / 65535.0


def noise(p, freq, seed=0):
    """Smooth value noise, 0..1. freq: a number or one per axis, in waves a metre."""
    q = p * np.asarray(freq, F)
    i = np.floor(q)
    f = q - i
    f = f * f * (3 - 2 * f)
    i = i.astype(np.int64)
    r = 0
    for a in (0, 1):
        for b in (0, 1):
            for c in (0, 1):
                w = (f[..., 0] if a else 1 - f[..., 0]) * (f[..., 1] if b else 1 - f[..., 1]) * (f[..., 2] if c else 1 - f[..., 2])
                r = r + w * _h(i[..., 0] + a, i[..., 1] + b, i[..., 2] + c, seed)
    return r.astype(F)


def fbm(p, freq, seed=0, octaves=3):
    f = np.asarray(freq, F)
    r = t = 0
    w = 1.0
    for o in range(octaves):
        r = r + w * noise(p, f * (2.03 ** o), seed + o * 17)
        t += w
        w *= 0.5
    return r / t


def step(a, b, x):
    t = np.clip((x - a) / (b - a), 0, 1)
    return t * t * (3 - 2 * t)


# ---------------------------------------------------------------- volumes

def rot(rx=0, ry=0, rz=0):
    """Degrees, applied x then y then z."""
    a, b, c = (math.radians(t) for t in (rx, ry, rz))
    X = np.array([[1, 0, 0], [0, math.cos(a), -math.sin(a)], [0, math.sin(a), math.cos(a)]])
    Y = np.array([[math.cos(b), 0, math.sin(b)], [0, 1, 0], [-math.sin(b), 0, math.cos(b)]])
    Z = np.array([[math.cos(c), -math.sin(c), 0], [math.sin(c), math.cos(c), 0], [0, 0, 1]])
    return (Z @ Y @ X).astype(F)


class Prim:
    def __init__(self, fn, bone, lo, hi):
        self.fn, self.bone, self.lo, self.hi = fn, bone, np.asarray(lo, F), np.asarray(hi, F)


def cap(a, b, ra, rb, bone, sq=1.0):
    """A limb: round at both ends, tapering. sq flattens it front to back."""
    a, b = np.asarray(a, F), np.asarray(b, F)
    s = np.array([1, 1, 1 / sq], F)
    A, B = a * s, b * s
    ba = B - A
    L = float(ba @ ba) + 1e-9

    def fn(p):
        q = p * s - A
        t = np.clip((q @ ba) / L, 0, 1)
        return (np.linalg.norm(q - t[..., None] * ba, axis=-1) - (ra + (rb - ra) * t)) * min(1.0, sq)
    r = max(ra, rb)
    return Prim(fn, bone, np.minimum(a, b) - r, np.maximum(a, b) + r)


def ell(c, r, bone, R=None):
    c, r = np.asarray(c, F), np.asarray(r, F)

    def fn(p):
        q = p - c
        if R is not None:
            q = q @ R
        k0 = np.linalg.norm(q / r, axis=-1)
        k1 = np.linalg.norm(q / (r * r), axis=-1)
        return np.where(k0 < 1e-3, -r.min(), k0 * (k0 - 1) / np.maximum(k1, 1e-6))
    m = r if R is None else np.full(3, r.max())
    return Prim(fn, bone, c - m, c + m)


def box(c, h, rad, bone, R=None):
    c, h = np.asarray(c, F), np.asarray(h, F)

    def fn(p):
        q = p - c
        if R is not None:
            q = q @ R
        q = np.abs(q) - (h - rad)
        return np.linalg.norm(np.maximum(q, 0), axis=-1) + np.minimum(q.max(-1), 0) - rad
    m = h if R is None else np.full(3, np.linalg.norm(h))
    return Prim(fn, bone, c - m, c + m)


def ring(c, r, t, bone, R=None, sq=1.0):
    """A band: radius r (squashed front to back by sq), thickness t = (out, up)."""
    c = np.asarray(c, F)

    def fn(p):
        q = p - c
        if R is not None:
            q = q @ R
        d = np.sqrt(q[..., 0] ** 2 + (q[..., 2] / sq) ** 2) - r
        return (np.sqrt((d / t[0]) ** 2 + (q[..., 1] / t[1]) ** 2 + 1e-9) - 1) * min(t) * min(1.0, sq)
    m = np.full(3, r + max(t))
    return Prim(fn, bone, c - m, c + m)


def cone(c, h, r0, r1, bone, sq=1.0, th=0.012, R=None, solid=False):
    """A skirt or the tails of a coat, radius r1 at the top to r0 at the foot: a shell, or solid (no thin edge to tear)."""
    c = np.asarray(c, F)

    def fn(p):
        q = p - c
        if R is not None:
            q = q @ R
        y = np.clip(q[..., 1] / h, -1, 1)
        r = np.sqrt(q[..., 0] ** 2 + (q[..., 2] / sq) ** 2)
        want = r0 + (r1 - r0) * (y * 0.5 + 0.5)
        return np.maximum(((r - want) if solid else np.abs(r - want)) * 0.9 * min(1.0, sq) - th, np.abs(q[..., 1]) - h)
    m = np.array([max(r0, r1) + th, h, max(r0, r1) * sq + th], F)
    m = m if R is None else np.full(3, np.linalg.norm(m))
    return Prim(fn, bone, c - m, c + m)


def smin(a, b, k):
    if k <= 0:
        return np.minimum(a, b)
    h = np.maximum(k - np.abs(a - b), 0) / k
    return np.minimum(a, b) - h * h * k * 0.25


class Layer:
    """prims blended by k; cuts are carved out; folds(p) pushes the surface; paint(c) colours it."""

    def __init__(self, name, prims, paint, k=0.03, folds=None, cuts=(), kc=0.006, weights=None, big=None):
        self.name, self.prims, self.paint, self.k = name, prims, paint, k
        self.folds, self.cuts, self.kc, self.weights, self.big = folds, list(cuts), kc, weights, big

    def dist(self, p, fine=False):
        d = None
        for q in self.prims:
            e = q.fn(p)
            d = e if d is None else smin(d, e, self.k)
        if self.big is not None:
            d = d + self.big(p)
        if fine and self.folds is not None:
            near = np.abs(d) < 0.05
            if near.any():
                d = d.copy()
                d[near] += self.folds(p[near])
        for q in self.cuts:
            e = -q.fn(p)
            d = -smin(-d, -e, self.kc)
        return d


class Solid:
    def __init__(self, name, layers, cell, tris, uv=1.0, keep=None):
        self.name, self.layers, self.cell, self.tris, self.uv, self.keep = name, layers, cell, tris, uv, keep

    def dist(self, p, fine=False):
        d = None
        for l in self.layers:
            e = l.dist(p, fine)
            d = e if d is None else np.minimum(d, e)
        return d

    def which(self, p, fine=False):
        return np.argmin(np.stack([l.dist(p, fine) for l in self.layers]), axis=0)

    def grad(self, p, e, fine=False):
        k = np.array([[1, -1, -1], [-1, -1, 1], [-1, 1, -1], [1, 1, 1]], F)
        g = 0
        for i in range(4):
            g = g + k[i] * self.dist(p + k[i] * e, fine)[..., None]
        return g / np.maximum(np.linalg.norm(g, axis=-1, keepdims=True), 1e-9)


# ---------------------------------------------------------------- mesh

def surface(solid):
    """Surface nets: one vertex a cell, so the triangles come out even."""
    lo = np.min([q.lo for l in solid.layers for q in l.prims], axis=0) - 0.03 - solid.cell
    hi = np.max([q.hi for l in solid.layers for q in l.prims], axis=0) + 0.03 + solid.cell
    n = np.ceil((hi - lo) / solid.cell).astype(int) + 1
    ax = [lo[i] + np.arange(n[i]) * solid.cell for i in range(3)]
    d = np.empty(n, F)
    for i in range(0, n[0], 24):                      # in slabs, to stay small in memory
        g = np.stack(np.meshgrid(ax[0][i:i + 24], ax[1], ax[2], indexing='ij'), -1).astype(F)
        d[i:i + 24] = solid.dist(g)
    s = d < 0
    c = [s[a:n[0] - 1 + a, b:n[1] - 1 + b, e:n[2] - 1 + e] for a in (0, 1) for b in (0, 1) for e in (0, 1)]
    cnt = sum(x.astype(np.int8) for x in c)
    live = (cnt > 0) & (cnt < 8)
    idx = -np.ones(live.shape, np.int64)
    cells = np.argwhere(live)
    idx[live] = np.arange(len(cells))
    # the vertex: the mean of where the cell's edges are crossed
    tot = np.zeros((len(cells), 3), np.float64)
    num = np.zeros(len(cells))
    corner = [(a, b, e) for a in (0, 1) for b in (0, 1) for e in (0, 1)]
    for i in range(8):
        for ax_ in range(3):
            if corner[i][ax_]:
                continue
            j = list(corner[i])
            j[ax_] = 1
            A = d[cells[:, 0] + corner[i][0], cells[:, 1] + corner[i][1], cells[:, 2] + corner[i][2]]
            B = d[cells[:, 0] + j[0], cells[:, 1] + j[1], cells[:, 2] + j[2]]
            x = (A < 0) != (B < 0)
            t = np.where(x, A / np.where(A == B, 1, A - B), 0)
            pt = np.array(corner[i], np.float64)[None].repeat(len(cells), 0)
            pt[:, ax_] = t
            tot[x] += pt[x]
            num[x] += 1
    V = lo + (cells + tot / num[:, None]) * solid.cell
    T = []
    for ax_ in range(3):
        b_, c_ = (ax_ + 1) % 3, (ax_ + 2) % 3
        sl = [slice(1, n[i] - 1) for i in range(3)]
        sl[ax_] = slice(0, n[ax_] - 1)
        a0 = s[tuple(sl)]
        sl2 = list(sl)
        sl2[ax_] = slice(1, n[ax_])
        a1 = s[tuple(sl2)]
        for flip in (False, True):
            e = np.argwhere(a0 & ~a1 if not flip else ~a0 & a1)
            e = e + np.array([0 if i == ax_ else 1 for i in range(3)])
            q = []
            for u, w in ((0, 0), (1, 0), (1, 1), (0, 1)):
                o = e.copy()
                o[:, b_] -= u
                o[:, c_] -= w
                q.append(idx[o[:, 0], o[:, 1], o[:, 2]])
            q = np.stack(q, 1)
            if flip:
                q = q[:, ::-1]
            T += [q[:, [0, 1, 2]], q[:, [0, 2, 3]]]
    T = np.concatenate(T)
    return V, T[(T >= 0).all(1)]


def reduce_mesh(V, T, want, keep=None):
    """Collapses edges, cheapest first, by how far the surface would move. keep(v): how much a place matters."""
    V = [list(map(float, v)) for v in V]
    P = np.array(V)
    a, b, c = P[T[:, 0]], P[T[:, 1]], P[T[:, 2]]
    n = np.cross(b - a, c - a)
    area = np.linalg.norm(n, axis=1) + 1e-15
    n /= area[:, None]
    pl = np.concatenate([n, -(n * a).sum(1)[:, None]], 1)
    Kp = pl[:, :, None] * pl[:, None, :] * area[:, None, None]
    Q = np.zeros((len(V), 4, 4))
    for i in range(3):
        np.add.at(Q, T[:, i], Kp)
    if keep is not None:
        Q *= keep(P)[:, None, None]
    iu = [(0, 0), (0, 1), (0, 2), (0, 3), (1, 1), (1, 2), (1, 3), (2, 2), (2, 3), (3, 3)]
    Q = [list(q) for q in np.stack([Q[:, i, j] for i, j in iu], 1).tolist()]
    F_ = [list(t) for t in T.tolist()]
    vf = [set() for _ in V]
    for i, t in enumerate(F_):
        for x in t:
            vf[x].add(i)
    ver = [0] * len(V)
    alive = len(F_)

    def err(q, x, y, z):
        return (q[0] * x * x + 2 * q[1] * x * y + 2 * q[2] * x * z + 2 * q[3] * x + q[4] * y * y + 2 * q[5] * y * z
                + 2 * q[6] * y + q[7] * z * z + 2 * q[8] * z + q[9])

    def best(i, j):
        q = [x + y for x, y in zip(Q[i], Q[j])]
        p, r = V[i], V[j]
        m = [(p[k] + r[k]) * 0.5 for k in range(3)]
        a00, a01, a02, b0, a11, a12, b1, a22, b2, _ = q
        c00 = a11 * a22 - a12 * a12
        c01 = a02 * a12 - a01 * a22
        c02 = a01 * a12 - a02 * a11
        det = a00 * c00 + a01 * c01 + a02 * c02
        scale = (a00 + a11 + a22) ** 3 + 1e-30
        o = [m]
        if abs(det) > 1e-4 * scale:
            c11 = a00 * a22 - a02 * a02
            c12 = a01 * a02 - a00 * a12
            c22 = a00 * a11 - a01 * a01
            s = [-(c00 * b0 + c01 * b1 + c02 * b2) / det, -(c01 * b0 + c11 * b1 + c12 * b2) / det, -(c02 * b0 + c12 * b1 + c22 * b2) / det]
            L = sum((p[k] - r[k]) ** 2 for k in range(3))
            if sum((s[k] - m[k]) ** 2 for k in range(3)) < 1.5 * L:
                o = [s]
        if o[0] is m:
            o += [p, r]
        e = [(err(q, *x), x) for x in o]
        e = min(e, key=lambda t: t[0])
        L = sum((p[k] - r[k]) ** 2 for k in range(3))
        return max(e[0], 0) + 1e-9 * L, e[1], q
    H = []

    def push(i, j):
        c_, x, q = best(i, j)
        heapq.heappush(H, (c_, i, j, ver[i], ver[j], x))
    seen = set()
    for t in F_:
        for x, y in ((t[0], t[1]), (t[1], t[2]), (t[2], t[0])):
            k = (x, y) if x < y else (y, x)
            if k not in seen:
                seen.add(k)
                push(*k)

    def nor(a, b, c):
        ux, uy, uz = b[0] - a[0], b[1] - a[1], b[2] - a[2]
        vx, vy, vz = c[0] - a[0], c[1] - a[1], c[2] - a[2]
        return uy * vz - uz * vy, uz * vx - ux * vz, ux * vy - uy * vx
    while alive > want and H:
        _, i, j, vi, vj, x = heapq.heappop(H)
        if ver[i] != vi or ver[j] != vj:
            continue
        both = vf[i] & vf[j]
        ni = {y for f in vf[i] for y in F_[f]}
        nj = {y for f in vf[j] for y in F_[f]}
        if len(both) != 2 or len((ni & nj) - {i, j}) != 2:
            continue
        bad = False
        for s, o in ((i, j), (j, i)):
            for f in vf[s] - both:
                t = F_[f]
                pts = [V[y] for y in t]
                n0 = nor(*pts)
                n1 = nor(*[x if y == s else V[y] for y in t])
                dt = n0[0] * n1[0] + n0[1] * n1[1] + n0[2] * n1[2]
                l0 = math.sqrt(n0[0] ** 2 + n0[1] ** 2 + n0[2] ** 2)
                l1 = math.sqrt(n1[0] ** 2 + n1[1] ** 2 + n1[2] ** 2)
                if dt < 0.25 * l0 * l1 or l1 < 1e-12:
                    bad = True
                    break
            if bad:
                break
        if bad:
            continue
        for f in both:
            for y in F_[f]:
                vf[y].discard(f)
            F_[f] = None
            alive -= 1
        for f in vf[j]:
            F_[f] = [i if y == j else y for y in F_[f]]
            vf[i].add(f)
        vf[j] = set()
        Q[i] = [p + q for p, q in zip(Q[i], Q[j])]
        V[i] = x
        ver[i] += 1
        ver[j] += 1
        for y in {y for f in vf[i] for y in F_[f]} - {i}:
            push(i, y)
    T = np.array([t for t in F_ if t is not None])
    use = np.unique(T)
    m = -np.ones(len(V), np.int64)
    m[use] = np.arange(len(use))
    return np.array(V)[use], m[T]


# ---------------------------------------------------------------- bones

BONES = ['pelvis', 'chest', 'head', 'armL', 'foreL', 'armR', 'foreR', 'thighL', 'shinL', 'footL', 'thighR', 'shinR', 'footR', 'extra']
B = {n: i for i, n in enumerate(BONES)}
KIN = [(0, 1), (1, 2), (1, 3), (3, 4), (1, 5), (5, 6), (0, 7), (7, 8), (8, 9), (0, 10), (10, 11), (11, 12), (1, 13)]
KINOF = {i: [b if a == i else a for a, b in KIN if i in (a, b)] for i in range(14)}


def weights(solid, V, soft=0.035):
    """Two bones a vertex: the one whose volume it is on, and the neighbour it leans to."""
    lay = solid.which(V.astype(F))
    b0 = np.zeros(len(V), int)
    b1 = np.zeros(len(V), int)
    w = np.ones(len(V))
    for li, l in enumerate(solid.layers):
        m = lay == li
        if not m.any():
            continue
        p = V[m].astype(F)
        if l.weights is not None:
            b0[m], b1[m], w[m] = l.weights(p)
            continue
        d = np.full((14, len(p)), 9.0)
        for q in l.prims:
            d[q.bone] = np.minimum(d[q.bone], q.fn(p))
        a = d.argmin(0)
        da = d.min(0)
        o = np.zeros(len(p), int)
        do = np.full(len(p), 9.0)
        for i in range(len(p)):
            o[i] = a[i]
            for k in KINOF[a[i]]:
                if d[k][i] < do[i]:
                    do[i], o[i] = d[k][i], k
        t = np.clip((do - da) / soft, 0, 1)
        b0[m], b1[m], w[m] = a, o, 0.5 + 0.5 * (t * t * (3 - 2 * t))
    return b0, b1, w


# ---------------------------------------------------------------- unwrapping

def charts(V, T, frames):
    """Splits the mesh into flat-ish patches: each triangle goes with the side of its limb that it faces."""
    a, b, c = V[T[:, 0]], V[T[:, 1]], V[T[:, 2]]
    n = np.cross(b - a, c - a)
    n /= np.linalg.norm(n, axis=1, keepdims=True) + 1e-15
    ax = frames            # (tri, 3, 3): rows are along, side, front
    f = np.einsum('tij,tj->ti', ax, n)
    s = np.stack([f[:, 2], -f[:, 2], f[:, 1], -f[:, 1], f[:, 0] * 0.8, -f[:, 0] * 0.8], 1)
    s[:, :2] *= 1.25
    side = s.argmax(1)
    edge = {}
    adj = [[] for _ in T]
    for i, t in enumerate(T):
        for x, y in ((t[0], t[1]), (t[1], t[2]), (t[2], t[0])):
            k = (min(x, y), max(x, y))
            if k in edge:
                adj[i].append(edge[k])
                adj[edge[k]].append(i)
            else:
                edge[k] = i
    key = np.array([hash(tuple(np.round(m.ravel(), 2))) for m in ax])
    for _ in range(4):                                  # smooth the borders
        new = side.copy()
        for i in range(len(T)):
            same = [side[j] for j in adj[i] if key[j] == key[i]]
            if len(same) >= 2:
                u, k = np.unique(same, return_counts=True)
                if k.max() >= 2 and u[k.argmax()] != side[i] and s[i, u[k.argmax()]] > 0.25:
                    new[i] = u[k.argmax()]
        side = new
    out = -np.ones(len(T), int)
    n_ = 0
    for i in range(len(T)):
        if out[i] >= 0:
            continue
        st = [i]
        out[i] = n_
        while st:
            x = st.pop()
            for y in adj[x]:
                if out[y] < 0 and side[y] == side[i] and key[y] == key[i]:
                    out[y] = n_
                    st.append(y)
        n_ += 1
    # crumbs join the patch beside them
    for _ in range(3):
        cnt = np.bincount(out, minlength=n_)
        for i in range(len(T)):
            if cnt[out[i]] < 5:
                for j in adj[i]:
                    if cnt[out[j]] > cnt[out[i]] and s[i, side[j]] > -0.1 and key[j] == key[i]:
                        out[i], side[i] = out[j], side[j]
                        break
    return out, side


def unwrap(V, T, frames, scale, size, pad=2.5):
    """Lays the patches out on a square of `size` pixels, as large as they will go. Returns per-corner pixels."""
    ch, side = charts(V, T, frames)
    P = []
    for i in np.unique(ch):
        m = np.nonzero(ch == i)[0]
        ax = frames[m[0]]
        u, v = {0: (1, 0), 1: (1, 0), 2: (2, 0), 3: (2, 0), 4: (1, 2), 5: (1, 2)}[side[m[0]]]
        q = V[T[m]]
        uv = np.stack([q @ ax[u], q @ ax[v]], -1) * scale[m][:, None, None]
        # stood on its long side
        r = uv.reshape(-1, 2)
        if np.ptp(r[:, 0]) > np.ptp(r[:, 1]):
            uv = uv[..., ::-1]
            r = uv.reshape(-1, 2)
        lo = r.min(0)
        P.append((m, uv - lo, r.max(0) - lo))
    P.sort(key=lambda t: -t[2][1])

    def lay(k, put):
        W = size - pad
        shelves = []
        y = pad
        for m, uv, wh in P:
            w, h = wh * k + pad * 2
            done = False
            for sh in shelves:
                if sh[1] >= h and sh[2] + w <= W:
                    at = (sh[2], sh[0])
                    sh[2] += w
                    done = True
                    break
                # a short one can stand on another short one in the same shelf
                for sub in sh[3]:
                    if sub[0] >= w and sub[2] - sub[1] >= h:
                        at = (sub[3], sub[1])
                        sub[1] += h
                        done = True
                        break
                if done:
                    break
            if not done:
                if y + h > size - pad or w > W:
                    return False
                shelves.append([y, h, pad + w, []])
                at = (pad, y)
                y += h
                sh = shelves[-1]
                sh[3].append([w, at[1] + h, sh[0] + sh[1], at[0]])
            else:
                for s2 in shelves:
                    if s2[0] == at[1] and s2[1] > h:
                        s2[3].append([w, at[1] + h, s2[0] + s2[1], at[0]])
            if put is not None:
                put[m] = uv * k + np.array([at[0] + pad, at[1] + pad])
        return True
    lo, hi = 10.0, 3000.0
    for _ in range(26):
        mid = (lo + hi) / 2
        if lay(mid, None):
            lo = mid
        else:
            hi = mid
    out = np.zeros((len(T), 3, 2))
    lay(lo, out)
    return out, ch, lo


# ---------------------------------------------------------------- painting

class Ctx:
    """What a paint function is given: where it is (p), which way it faces (n), and along which limb."""

    def __init__(self, p, n, bone):
        self.p, self.n, self.bone = p, n, bone
        self.x, self.y, self.z = p[:, 0], p[:, 1], p[:, 2]
        self.a = np.ones(len(p), F)              # 1 plain, 0.5 takes the figure's own tint, 0 glows

    def fill(self, rgb):
        return np.tile(np.asarray(rgb, F), (len(self.p), 1))


def hexc(h):
    """A colour as it looks on screen."""
    return np.array([(h >> 16) & 255, (h >> 8) & 255, h & 255], F) / 255.0


def mix(a, b, t):
    t = np.asarray(t, F)
    if t.ndim == 1:
        t = t[:, None]
    return a + (np.asarray(b, F) - a) * t


def raster(tri_uv, size):
    """Which triangle each pixel belongs to, and where in it, with a margin so nothing bleeds in."""
    own = -np.ones((size, size), np.int64)
    bar = np.zeros((size, size, 3), F)
    best = np.full((size, size), -9.0, F)
    for i, t in enumerate(tri_uv):
        x0, y0 = np.floor(t.min(0) - 2.5).astype(int)
        x1, y1 = np.ceil(t.max(0) + 2.5).astype(int)
        x0, y0, x1, y1 = max(x0, 0), max(y0, 0), min(x1, size), min(y1, size)
        gx, gy = np.meshgrid(np.arange(x0, x1) + 0.5, np.arange(y0, y1) + 0.5)
        (ax, ay), (bx, by), (cx, cy) = t
        d = (by - cy) * (ax - cx) + (cx - bx) * (ay - cy)
        if abs(d) < 1e-9:
            continue
        u = ((by - cy) * (gx - cx) + (cx - bx) * (gy - cy)) / d
        v = ((cy - ay) * (gx - cx) + (ax - cx) * (gy - cy)) / d
        w = 1 - u - v
        k = np.stack([u, v, w], -1)
        # how far outside, in pixels
        hts = np.array([abs(d) / (math.hypot(bx - cx, by - cy) + 1e-9), abs(d) / (math.hypot(cx - ax, cy - ay) + 1e-9),
                        abs(d) / (math.hypot(ax - bx, ay - by) + 1e-9)])
        inside = np.minimum((k * hts).min(-1), 0.6)
        o = best[y0:y1, x0:x1]
        m = (inside > -2.4) & (inside > o)
        o[m] = inside[m]
        own[y0:y1, x0:x1][m] = i
        bar[y0:y1, x0:x1][m] = k[m]
    return own, bar


def bake(solids, V, N, T, uv, size, relief=0.9, light=(0.0, 0.75, 0.55)):
    """Paints the figure. T carries the solid each triangle came from in its fourth column."""
    own, bar = raster(uv, size)
    img = np.zeros((size, size, 4), F)
    img[..., 3] = 1
    L = np.array(light, F)
    L /= np.linalg.norm(L)
    for si, s in enumerate(solids):
        m = (own >= 0) & (T[np.maximum(own, 0), 3] == si)
        if not m.any():
            continue
        t = T[own[m]][:, :3]
        b = np.clip(bar[m], -0.25, 1.25)
        p = np.einsum('ik,ikj->ij', b, V[t]).astype(F)
        nl = np.einsum('ik,ikj->ij', b, N[t]).astype(F)
        nl /= np.linalg.norm(nl, axis=1, keepdims=True) + 1e-9
        for _ in range(3):
            p = p - nl * np.clip(s.dist(p, True), -0.012, 0.012)[:, None] * 0.8
        nd = s.grad(p, 0.0028, True)
        lay = s.which(p, True)
        # shade in the hollows: how much closer the surface is than it would be in the open
        ao = 0
        for h, w in ((0.012, 0.30), (0.03, 0.28), (0.065, 0.24), (0.13, 0.18)):
            ao = ao + w * np.clip((h - s.dist(p + nd * h, h < 0.04)) / h, 0, 1)
        ao = np.clip(1 - 1.0 * ao, 0.0, 1)
        rgb = np.zeros((len(p), 3), F)
        a = np.ones(len(p), F)
        for li, l in enumerate(s.layers):
            q = lay == li
            if not q.any():
                continue
            pp = p[q]
            d = np.stack([k.fn(pp) for k in l.prims])
            c = Ctx(pp, nd[q], np.array([k.bone for k in l.prims])[d.argmin(0)])
            rgb[q] = l.paint(c)
            a[q] = c.a
        lit = 1 + relief * ((nd - nl) @ L)
        lit = np.clip(lit, 0.45, 1.5) * (0.42 + 0.58 * ao)
        glow = np.clip(1 - a * 2, 0, 1)
        rgb = rgb * (lit + (1 - lit) * glow)[:, None]
        img[m] = np.concatenate([np.clip(rgb, 0, 1), np.clip(a, 0, 1)[:, None]], 1)
    # the gaps take their neighbours' mean, so a small mip is not edged in black
    hole = own < 0
    k = img[~hole][:, :3].mean(0) if (~hole).any() else 0
    img[hole, :3] = k
    return img, (~hole).mean()

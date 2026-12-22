#!/usr/bin/python3
"""RIVER EXPLORER's two plant atlases (1024 x 1024 RGBA each): 'leaf' for spring, summer and autumn - crowns painted in
grey, so that the page can make them blossom, green, gold or red - and 'winter', bare and snowed on, in its own colours.
Both have the same cells in the same places, so the page only swaps the picture. Writes texleaf.js and texwinter.js.
  python3 gen_trees.py [leaf|winter] [--draft CELL,CELL]"""
import base64, io, json, os, sys, tempfile
import numpy as np
from multiprocessing import Pool
from PIL import Image
from scipy import ndimage as nd
from grow import *
HERE = os.path.dirname(os.path.abspath(__file__))
PAGE = os.environ.get('RIVER_PAGE') or os.path.join(HERE, '../../../app/src/main/assets/river')
WORK = os.environ.get('RIVER_WORK') or os.path.join(tempfile.gettempdir(), 'river-art'); os.makedirs(WORK, exist_ok=True)
A = 1024
FIRG = (0.20, 0.31, 0.20); PINEG = (0.27, 0.36, 0.20); GREY_FIR = (0.25, 0.35, 0.27)
# name: x, y, w, h, metres tall (the cell's height). The plant's foot is the bottom middle unless ox says otherwise.
CELLS = {
    'oak0': (0, 0, 232, 272, 15.0), 'oak1': (232, 0, 232, 272, 14.0), 'will0': (464, 0, 248, 272, 12.0), 'birch0': (712, 0, 156, 272, 16.0), 'birch1': (868, 0, 156, 272, 15.0),
    'pine0': (0, 272, 152, 272, 20.0), 'fir0': (152, 272, 124, 272, 22.0), 'fir1': (276, 272, 116, 272, 19.0), 'pop0': (392, 272, 72, 272, 22.0), 'pop1': (464, 272, 64, 272, 19.0),
    'alder0': (528, 272, 180, 272, 12.0), 'lean0': (708, 272, 208, 272, 9.5), 'snag0': (916, 272, 108, 272, 9.0),
    'shrub0': (0, 544, 152, 96, 3.4), 'shrub1': (152, 544, 152, 96, 2.8), 'shrub2': (304, 544, 152, 96, 2.4), 'reed0': (456, 544, 168, 112, 2.2), 'reed1': (624, 544, 168, 112, 2.0),
    'tuft0': (792, 544, 76, 56, 0.75), 'tuft1': (868, 544, 76, 56, 0.6), 'tuft2': (944, 544, 80, 56, 0.9), 'bramble': (792, 600, 232, 56, 1.3),
    'wood0': (0, 656, 512, 144, 17.0), 'wood1': (512, 656, 512, 144, 16.0), 'fringe': (0, 800, 512, 48, 0.62), 'hedge': (512, 800, 512, 60, 2.2),
    'fence': (0, 860, 256, 48, 1.35), 'log': (256, 860, 224, 56, 1.3), 'copse0': (512, 864, 256, 144, 12.0), 'copse1': (768, 864, 256, 144, 13.0), 'fern': (0, 916, 128, 80, 1.1), 'heath': (128, 916, 128, 64, 0.7),
}


def one(job):
    kind, name = job; win = kind == 'winter'; x, y, w, h, H = CELLS[name]; m = H / (h - 3); W = w * m; top = H * 0.97; R = {}
    s = {'oak0': 11, 'oak1': 12, 'will0': 13, 'birch0': 14, 'birch1': 15}.get(name, 40 + sum(map(ord, name)) % 97)
    if name in ('oak0', 'oak1'):
        if win: q = fit(bare(s, top, W * 0.92, snow=0.9, spread=0.66, tr=0.024, fork=0.20, split=3), top, W * 0.95)
        else: q = crown(s, top, W * 0.86, H * 0.20, 60, 1.3, 2.5, tr=0.030, squash=0.8, dome=0.7, pts=4600, sz=0.08)
        return name, render(q, w, h, m, k=0.30 if win else 0.5)
    if name == 'will0':
        if win: q = fit(bare(s, top, W * 0.95, snow=0.55, spread=0.6, droop=0.75, tr=0.030, fork=0.22, tips=(0.60, 0.44, 0.22), bark=(0.38, 0.32, 0.25), split=4), top, W * 0.95)
        else: q = crown(s, top, W * 0.82, H * 0.30, 34, 1.0, 1.8, tr=0.034, squash=0.8, dome=0.75, pts=2600, sz=0.065, droop=26)
        return name, render(q, w, h, m, k=0.28 if win else 0.42)
    if name[:5] == 'birch':
        wh = (0.88, 0.86, 0.82)
        if win: q = fit(bare(s, top, W * 0.8, snow=0.55, spread=0.46, tr=0.0105, fork=0.30, tips=(0.42, 0.27, 0.23), white=wh, droop=0.18, split=3), top, W * 0.92)
        else:
            q = Cloud(s); r = q.r
            for j, (dx, k) in enumerate(((-0.7, 1.0), (0.9, 0.86)) if name == 'birch0' else ((0.0, 1.0),)):
                hh = top * k; q.limb((dx * 0.5, -0.3, 0), (dx, hh * 0.86, 0), hh * 0.0105, hh * 0.003, wh, 9000)
                for i in range(30): yy = r.uniform(0, hh * 0.7); q.ball((dx * (0.5 + 0.5 * yy / hh) + r.uniform(-.1, .1), yy, 0.14), (0.10, 0.045, 0.03), 60, (0.18, 0.13, 0.09), 0.03)
                for i in range(60):
                    t = r.random(); yy = hh * (0.30 + 0.68 * t); d = W * 0.36 * k * np.sin(np.pi * (0.12 + 0.80 * t)) ** 0.8 * np.sqrt(r.random()); az = r.uniform(0, 6.28); RR = r.uniform(0.45, 0.95)
                    q.ball((dx + np.cos(az) * d, yy - d * 0.25, np.sin(az) * d), (RR, RR * 0.85, RR), 1500, LEAF * r.uniform(0.85, 1.2), 0.055, 0.5, 0.16, 0.35)
        return name, render(q, w, h, m, k=0.26 if win else 0.36)
    if name[:4] == 'pine': return name, render(pine(s, top, W * 0.80, PINEG, snow=0.62 if win else 0), w, h, m)
    if name[:3] == 'fir': return name, render(conifer(s, top, W * 0.47, 0.05, 420, FIRG if name[3] == '0' else GREY_FIR, (0.34, 0.25, 0.17), droop=(-0.34, 0.32), pw=0.95, dens=190, snow=0.55 if win else 0), w, h, m)
    if name[:3] == 'pop':
        if win: q = fit(bare(s, top, W * 0.7, snow=0.35, spread=0.26, up=1.6, tr=0.012, fork=0.10, split=4), top, W * 0.92)
        else: q = poplar(s, top, W * 0.92)
        return name, render(q, w, h, m, k=0.3 if win else 0.5)
    if name == 'alder0':
        q = Cloud(s)
        if win:
            for j, dx in enumerate((-1.5, 0.2, 1.9)):
                b = fit(bare(s + j, top * (1, .9, .8)[j], W * 0.5, snow=0.7, spread=0.5, tr=0.014, fork=0.16, tips=(0.36, 0.25, 0.24)), top * (1, .9, .8)[j], W * 0.55)
                for i in range(len(b.p)): b.p[i][:, 0] += dx; b.p[i][:, 2] += (j - 1) * 0.9
                q.p += b.p; q.n += b.n; q.c += b.c; q.s += b.s; q.o += b.o
        else:
            for j, dx in enumerate((-1.6, 0.2, 1.9)):
                b = crown(s + j, top * (1, .92, .8)[j], W * 0.52, H * 0.16, 26, 0.8, 1.6, tr=0.017, squash=0.95, dome=0.6, pts=3000, sz=0.07)
                for i in range(len(b.p)): b.p[i][:, 0] += dx; b.p[i][:, 2] += (j - 1) * 0.9
                q.p += b.p; q.n += b.n; q.c += b.c; q.s += b.s; q.o += b.o
        return name, render(q, w, h, m, k=0.28 if win else 0.48)
    if name == 'lean0':      # hangs over the water to the right: its foot is at the left of the cell
        ox = -W * 0.30; ln = W * 0.52
        if win: q = bare(s, top * 0.95, W * 0.8, snow=0.9, spread=0.62, tr=0.030, fork=0.26, lean=ln * 1.3, droop=0.25); q = fit(q, top)
        else: q = crown(s, top, W * 0.62, H * 0.26, 34, 0.8, 1.6, tr=0.030, squash=0.7, dome=0.7, pts=3400, sz=0.065, lean=ln, droop=6)
        return name, render(q, w, h, m, ox=ox, k=0.28 if win else 0.45)
    if name == 'snag0':
        q = fit(bare(s, top, W * 0.7, snow=0.9 if win else 0, spread=0.75, tr=0.030, fork=0.34, split=2, depth=3, bark=(0.50, 0.42, 0.34), tips=(0.50, 0.42, 0.34)), top, W * 0.7); return name, render(q, w, h, m, k=0.3)
    if name[:5] == 'shrub':
        if win:
            q = Cloud(s); r = q.r
            for i in range(15):
                az = r.uniform(0, 6.28); e = np.array([np.cos(az) * r.uniform(0.1, 0.8) * W * 0.4, H * r.uniform(0.55, 0.95), np.sin(az) * W * 0.25]); p0 = np.array([r.normal(0, W * .06), 0, 0]); tip = {'0': (0.50, 0.26, 0.20), '1': (0.42, 0.33, 0.26), '2': (0.58, 0.42, 0.20)}[name[5]]
                for j in range(9):
                    a = p0 + (e - p0) * r.uniform(0.1, 0.8); b = a + (e - a) * r.uniform(0.5, 1.1) + r.normal(0, 0.24, 3) * H * 0.4; b[1] = max(0.1, b[1]); q.limb(a, b, 0.016, 0.006, tip, None, 0.9)
                    for g_ in range(4): c0 = a + (b - a) * r.random(); d0 = c0 + r.normal(0, 0.16, 3) * H * 0.42 + [0, 0.06 * H, 0]; q.limb(c0, d0, 0.008, 0.004, tip, None, 0.9)
                q.limb(p0, e, 0.025, 0.010, (0.34, 0.26, 0.21), None, 0.9)
            for i in range(26): x0 = r.normal(0, W * 0.2); q.ball((x0, H * r.uniform(0.03, 0.12), r.normal(0, .5)), (W * 0.10, H * 0.08, 0.4), 420, SNOW, 0.03, 0.6, 0.03)
        else: q = crown(s, top, W * 0.88, 0.1, 26, H * 0.17, H * 0.34, tr=0.001, limbs=0, pts=2600, sz=0.05, dome=0.7)
        return name, render(q, w, h, m, k=0.35 if win else 0.45)
    if name[:4] == 'reed': return name, render(reeds(s, W * 0.92, top * 0.80, 190, (0.74, 0.62, 0.40) if win else LEAF, dead=1.0 if win else 0, snow=0.6 if win else 0, plume=(0.58, 0.46, 0.32) if win else (0.46, 0.34, 0.22)), w, h, m, k=0.30)
    if name[:4] == 'tuft': return name, render(tuft(s, W * 0.95, top * 0.95, 150, (0.70, 0.60, 0.42) if win else LEAF, snow=1.0 if win else 0, flowers=[(1, .95, .55), (1, 1, .96), (.78, .62, .95)] if name == 'tuft2' and not win else None), w, h, m, k=0.35)
    if name == 'fern':
        q = Cloud(s); r = q.r
        for i in range(26):
            az = r.uniform(0, 6.28); ln = W * 0.46 * r.uniform(0.6, 1.0); hh = top * r.uniform(0.55, 1.0); t = np.linspace(0.05, 1, 34)
            for sg in (-1, 1):
                for u in np.linspace(0, 1, 9): lf = 0.20 * ln * np.sin(np.pi * np.clip(t, 0, 1)) ** 0.7 * u; px = np.cos(az) * ln * t - sg * np.sin(az) * lf; pz = np.sin(az) * ln * t + sg * np.cos(az) * lf; py = hh * (1.7 * t - 1.25 * t * t) - lf * 0.4; q.leaves(np.stack([px, np.maximum(py, 0.02), pz], 1), np.tile([.2, .9, .3], (34, 1)), np.asarray((0.52, 0.36, 0.20) if win else LEAF) * np.float32(r.uniform(.8, 1.2)), 0.02, 0.08)
        if win:
            for i in range(14): q.ball((r.normal(0, W * .22), H * r.uniform(0.02, .3), r.normal(0, .3)), (W * .12, H * .08, .2), 300, SNOW, 0.02, .6, .03)
        return name, render(q, w, h, m, k=0.4)
    if name == 'heath':
        q = Cloud(s); r = q.r
        for i in range(60): q.ball((r.uniform(-.42, .42) * W, H * r.uniform(.1, .5), r.normal(0, .3)), (W * .09, H * .3, .2), 500, (SNOW if win and i % 3 else LEAF * r.uniform(.8, 1.2) if not win else (0.5, .38, .3)), 0.02, .5)
        return name, render(q, w, h, m, k=0.4)
    if name == 'bramble' or name == 'hedge':
        q = Cloud(s); r = q.r; n = 62
        for i in range(n):
            x0 = (i / (n - 1) - 0.5) * W * 0.99; RR = H * r.uniform(0.26, 0.40); yy = H * r.uniform(0.2, 0.58) if name == 'hedge' else H * r.uniform(0.05, 0.5)
            if win:
                for j in range(16): a = np.array([x0 + r.normal(0, .3), r.uniform(0, H * .5), r.normal(0, .3)]); b = a + [r.normal(0, .45), H * r.uniform(0.15, 0.5), r.normal(0, .3)]; b[1] = min(b[1], H * 0.93); q.limb(a, b, 0.018, 0.006, (0.40, 0.29, 0.23), None, 1.0)
                q.ball((x0, H * r.uniform(0.60, 0.80) if name == 'hedge' else H * .4, r.normal(0, .2)), (W * .018, H * .07, .3), 240, SNOW, 0.03, .6, .03)
            else: q.ball((x0, yy, r.normal(0, .25)), (RR * 1.2, RR, RR), 1700, LEAF * r.uniform(.78, 1.22), 0.05, .6, .15, .28)
        return name, render(q, w, h, m, k=0.42)
    if name == 'fringe':     # grass hanging over the lip of a cut bank: the turf at the top of the cell, blades hanging down
        q = Cloud(s); r = q.r
        for i in range(1500):
            x0 = r.uniform(-.5, .5) * W; hang = r.random() < 0.62; t = np.linspace(0, 1, 30); ln = H * r.uniform(.2, .62); y0 = H * 0.62
            if hang: px = x0 + r.normal(0, .08) * t; py = y0 + 0.05 * np.sin(np.pi * t * .6) - ln * t ** 1.6
            else: px = x0 + r.normal(0, .12) * t; py = y0 + ln * .62 * (1.3 * t - .4 * t * t)
            q.leaves(np.stack([px, py, np.full(30, r.normal(0, .06))], 1), np.tile([.2, .75, .5], (30, 1)), np.asarray((0.66, 0.56, 0.38) if win else LEAF) * np.float32(r.uniform(.7, 1.25)), 0.011, .06)
        for i in range(160): q.ball((r.uniform(-.5, .5) * W, H * r.uniform(.55, .64), 0), (.14, .05, .08), 160, SNOW if win else LEAF * .8, 0.016, .5)
        if win:
            for i in range(130): q.ball((r.uniform(-.5, .5) * W, H * r.uniform(.60, .72), .05), (.24, .055, .1), 260, SNOW, 0.018, .5, .02)
        return name, render(q, w, h, m, k=.4)
    if name == 'fence':
        q = Cloud(s); r = q.r; wood = np.array((0.46, 0.38, 0.29)); n = 4
        for i in range(n):
            x0 = (i + .5) / n * W - W / 2; q.limb((x0, -.1, 0), (x0 + r.normal(0, .05), H * .93, 0), .07, .06, wood, 900)
            if win: q.ball((x0, H * .95, 0), (.10, .06, .10), 200, SNOW, .02)
        for yy in (.32, .58, .82):
            for i in range(n + 1): x0 = (i - .5) / n * W - W / 2; q.limb((x0, H * yy + r.normal(0, .02), .06), (x0 + W / n * 1.02, H * yy + r.normal(0, .02), .06), .042, .038, wood * r.uniform(.85, 1.15), 700, .9 if win else 0)
        return name, render(q, w, h, m, k=.4)
    if name == 'log':       # a fallen trunk with its roots in the air
        q = Cloud(s); r = q.r; b = (0.44, 0.34, 0.25); q.limb((-W * .30, H * .32, 0), (W * .48, H * .14, 0), H * .19, H * .09, b, 9000, 1.0 if win else 0)
        for i in range(26): az = r.uniform(0, 6.28); q.limb((-W * .30, H * .34, 0), (-W * .30 + r.uniform(-.55, .1), H * .36 + np.sin(az) * H * .5, np.cos(az) * .7), .05, .012, np.asarray(b) * .8, 260, .7 if win else 0)
        for i in range(5): x0 = r.uniform(-.1, .4) * W; q.limb((x0, H * .25, 0), (x0 + r.uniform(-.2, .6), H * r.uniform(.5, .95), r.normal(0, .3)), .035, .01, b, 300, .9 if win else 0)
        if not win: [q.ball((r.uniform(-.28, .4) * W, H * .38, .1), (.22, .05, .14), 220, (0.34, .42, .16), .02) for i in range(16)]
        return name, render(q, w, h, m, k=.4)
    return name, None


def stand(kind, name, done):
    """Many trees in one card, back to front: the edge of a wood, or a copse on a hill."""
    x, y, w, h, H = CELLS[name]; m = H / (h - 3); r = np.random.default_rng(300 + sum(map(ord, name))); im = np.zeros((h, w, 4), np.float32); im[..., :3] = (0.34, 0.36, 0.42) if kind == 'winter' else 0.16
    big = ['oak0', 'oak1', 'birch0', 'alder0', 'oak1', 'birch1']; ever = ['fir0', 'fir1', 'pine0']; low = ['shrub0', 'shrub1', 'shrub2', 'alder0']
    mix = ever if name == 'copse1' else big + (ever if name == 'wood1' else ever[:1]); n = w // 9
    for layer in range(3):
        for i in range(n if layer < 2 else n // 2):
            src = r.choice(mix if layer < 2 else mix + low * 2); X, Y, W, HH, M = CELLS[src]; t = done[src]; tall = M * r.uniform(.62, .92) * (.70 if src in ever else .88) * (1.0 if layer else 1.08); ph = max(8, min(h - 2, int(tall / m))); pw = max(4, int(ph * W / HH * r.uniform(.95, 1.2)))
            q = np.dstack([nd.zoom(t[..., j] * (t[..., 3] if j < 3 else 1), (ph / t.shape[0], pw / t.shape[1]), order=1) for j in range(4)]); q[..., :3] /= np.maximum(q[..., 3:4], .02); q = np.clip(q, 0, 1)
            if r.random() < .5: q = q[:, ::-1]
            ph, pw = q.shape[:2]; x0 = int(r.uniform(-.05, 1.05) * w - pw / 2); y0 = h - ph + int(r.uniform(0, 4))
            if name[:5] == 'copse':  # whole trees only, lower toward the ends: it stands alone on a hill
                c = float(np.clip(r.normal(.5, .24), .03, .97)); k = .62 + .38 * np.sqrt(max(0., 1 - (2 * c - 1) ** 2)); q = np.dstack([nd.zoom(q[..., j], k, order=1) for j in range(4)]); ph, pw = q.shape[:2]; x0 = int(np.clip(c * w - pw / 2, 1, max(1, w - pw - 1))); y0 = h - ph
            for sh in ((0, -w, w) if name[:4] == 'wood' else (0,)):
                a0 = max(0, x0 + sh); a1 = min(w, x0 + sh + pw)
                if a1 <= a0: continue
                g = q[:h - max(0, y0), a0 - x0 - sh:a1 - x0 - sh]; sl = (slice(max(0, y0), max(0, y0) + g.shape[0]), slice(a0, a1)); a = g[..., 3:4]; c = g[..., :3] * (.60, .80, 1.0)[layer] * r.uniform(.86, 1.12)
                if kind == 'winter' and layer == 0: c = c * .6 + np.array([.42, .45, .52]) * .4
                im[sl][..., :3] = im[sl][..., :3] * (1 - a) + c * a; im[sl][..., 3:4] = 1 - (1 - im[sl][..., 3:4]) * (1 - a)
    return im


def main():
    args = [a for a in sys.argv[1:] if not a.startswith('--')]; draft = sys.argv[sys.argv.index('--draft') + 1].split(',') if '--draft' in sys.argv else None
    if draft: args = [a for a in args if a != ','.join(draft)]
    for kind in args or ['leaf', 'winter']:
        names = [n for n in CELLS if n[:4] not in ('wood', 'cops') and (not draft or n in draft)]
        with Pool(6) as pool: done = dict(pool.map(one, [(kind, n) for n in names], chunksize=1))
        if not draft:
            for n in ('wood0', 'wood1', 'copse0', 'copse1'): done[n] = stand(kind, n, done)
        at = np.zeros((A, A, 4), np.float32)
        for n, im in done.items(): x, y, w, h, H = CELLS[n]; at[y:y + h, x:x + w] = bleed(np.clip(im, 0, 1))
        if '--draft' not in sys.argv:
            im = Image.fromarray((at * 255 + .5).astype(np.uint8), 'RGBA'); b = io.BytesIO(); im.save(b, 'WEBP', quality=62, method=6, exact=True, alpha_quality=35); print(kind, len(b.getvalue()) // 1024, 'KB')
            up = {'leaf': 'LEAF', 'winter': 'WINTER'}[kind]; head = "'use strict';\n\n/* RIVER EXPLORER's plants, painted by tools/scene/river/gen_trees.py. */\n"
            open(os.path.join(PAGE, 'plants.js'), 'w').write(head + '/* name -> [u0, v0, u1, v1, metres wide, metres tall]; both atlases share it. */\nvar PLANTS = ' + json.dumps({n: [round((x + .6) / A, 5), round((y + .6) / A, 5), round((x + w - .6) / A, 5), round((y + h - .6) / A, 5), round(w * H / (h - 3), 2), round(h * H / (h - 3), 2)] for n, (x, y, w, h, H) in CELLS.items()}).replace('], ', '],\n  ') + ';\n')
            open(os.path.join(PAGE, 'tex%s.js' % kind), 'w').write(head + "var TEX_%s = 'data:image/webp;base64,%s';\n" % (up, base64.b64encode(b.getvalue()).decode()))
        bg = np.ones((A, A, 3)) * (np.array([.52, .66, .82]) if kind == 'winter' else np.array([.75, .82, .9])); c = at[..., :3]
        if kind == 'leaf': leaf = np.clip(1 - ((c[..., 0] - c[..., 2]) - .05) * 8, 0, 1)[..., None]; c = c * (leaf * np.array([.72, .95, .40]) + 1 - leaf)
        Image.fromarray((np.clip(bg * (1 - at[..., 3:4]) + c * at[..., 3:4], 0, 1) * 255).astype(np.uint8)).save(os.path.join(WORK, 'plants-%s.png' % kind))


if __name__ == '__main__': main()

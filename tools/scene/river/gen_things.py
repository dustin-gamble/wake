#!/usr/bin/python3
"""RIVER EXPLORER's animals, birds, moon, boat timber and rope: one 512 x 512 RGBA picture, texthings.js.
Animals are grown from lumps like the trees, side on and facing right, and lit from the upper right."""
import base64, io, json, os, tempfile
import numpy as np
from PIL import Image
from scipy import ndimage as nd
from grow import *
HERE = os.path.dirname(os.path.abspath(__file__))
PAGE = os.environ.get('RIVER_PAGE') or os.path.join(HERE, '../../../app/src/main/assets/river')
WORK = os.environ.get('RIVER_WORK') or os.path.join(tempfile.gettempdir(), 'river-art'); os.makedirs(WORK, exist_ok=True)
A = 512
C = {   # x, y, w, h, metres tall
    'plank': (0, 0, 256, 128, 0), 'rope': (0, 128, 128, 24, 0), 'blade': (128, 128, 128, 40, 0), 'moon': (256, 0, 80, 80, 0), 'spark': (336, 0, 32, 32, 0), 'white': (368, 0, 16, 16, 0),
    'heron': (400, 0, 64, 112, 1.15), 'heronb': (256, 80, 136, 40, 0.42), 'wing': (256, 120, 128, 48, 0.62), 'swan': (384, 112, 96, 72, 0.95), 'swanw': (256, 168, 128, 48, 0.72),
    'drake': (0, 152, 64, 44, 0.36), 'duck': (64, 152, 64, 44, 0.34), 'otter': (128, 168, 80, 28, 0.24), 'ottup': (208, 168, 44, 60, 0.62), 'king': (464, 0, 44, 36, 0.17),
    'cow0': (0, 200, 128, 84, 1.55), 'cow1': (128, 228, 128, 84, 1.50), 'sheep0': (256, 216, 88, 64, 0.98), 'sheep1': (344, 216, 88, 64, 0.85), 'deer': (432, 184, 80, 104, 1.75), 'horse': (0, 284, 124, 104, 1.95),
    'swanb': (256, 288, 128, 40, 0.50),
    'gull': (464, 36, 44, 20, 0.2), 'smoke': (384, 280, 48, 48, 0), 'leaf': (448, 296, 40, 40, 0), 'petal': (448, 340, 32, 32, 0),
}


def barrel(q, a, b, ra, rb, rz, n, col, size, pw=3.2, sag=0.0, var=.06):
    """One smooth body from a to b, ra and rb tall at its ends, rz as deep as it is tall."""
    r = q.r; a = np.array([*a, 0.0]); b = np.array([*b, 0.0]); t = r.uniform(-1, 1, n); th = r.uniform(0, 6.283, n); d = (b - a) / np.linalg.norm(b - a); up = np.array([-d[1], d[0], 0.0]); pr = np.clip(1 - np.abs(t) ** pw, 0, 1) ** .5; R = (ra + (rb - ra) * (t * .5 + .5)) * pr
    c0 = a + (b - a) * (t * .5 + .5)[:, None]; c0[:, 1] -= sag * (1 - t * t); p = c0 + up * (np.sin(th) * R)[:, None] + np.array([0, 0, 1.0]) * (np.cos(th) * R * rz)[:, None]
    nn = up * np.sin(th)[:, None] + np.array([0, 0, 1.0]) * np.cos(th)[:, None] + d * (np.sign(t) * np.abs(t) ** pw)[:, None]; nn /= np.linalg.norm(nn, axis=1, keepdims=True); c = np.array([col(x, y) for x, y in p[:, :2]]) if callable(col) else col; q.leaves(p, nn, c, size, var)


def beast(q, body, col, legs, H, neck, head, r=1.0, belly=None, tail=None):
    """A barrel, legs, a neck and a head."""
    x0, x1, y, ry, rz = body; rr = q.r; n = 9
    barrel(q, (x0, y), (x1, y), ry, ry * .96, rz / ry, 30000, col, 0.016, 5, .03)
    for (lx, lz, fw) in legs:
        top = np.array([lx, y - ry * .4, lz]); knee = np.array([lx + fw * .3, H * .24, lz]); foot = np.array([lx + fw, 0.02, lz]); c = np.asarray(col(lx, .3)) * (.75 if lz < 0 else 1)
        q.limb(top, knee, ry * .34, ry * .15, c, 1500); q.limb(knee, foot, ry * .15, ry * .11, c * .9, 900); q.ball(foot, (ry * .13, .03, ry * .13), 160, (.12, .10, .09), .012)
    (nx0, ny0), (nx1, ny1), nr0, nr1 = neck
    ex, ey = (nx1 - nx0) * .25, (ny1 - ny0) * .25; barrel(q, (nx0 - ex, ny0 - ey), (nx1 + ex, ny1 + ey), nr0 * 1.25, nr1 * 1.1, .8, 14000, col, .015, 6)
    hx, hy, hl, hr, dip = head
    for i in range(7): t = i / 6; q.ball((hx + hl * t, hy - dip * t, 0), (hl / 6, hr * (1 - .45 * t), hr * (.9 - .4 * t)), 700, col(hx, hy) if t < .8 else np.asarray(col(hx, hy)) * .7 + .12, .014, .9, .05, .02)
    for sg in (-1, 1): q.ball((hx - .01, hy + hr * .75, sg * hr * .95), (hr * .22, hr * .45, hr * .5), 200, np.asarray(col(hx, hy)) * .85, .012)
    q.ball((hx + hl * .3, hy + hr * .25, hr * .72), (.012, .012, .01), 60, (.03, .03, .03), .009)
    if tail: q.limb(tail[0], tail[1], .025, .012, np.asarray(col(tail[0][0], 1)) * .8, 500)


def animal(name, w, h, H):
    m = H / (h - 3); q = Cloud(90 + sum(map(ord, name)) % 50); r = q.r; k = .30
    if name[:3] == 'cow':
        s = r.uniform(0, 9, 4); patch = lambda x, y: ((.90, .87, .82) if np.sin(x * 4.1 + s[0]) + np.sin(y * 5 + x * 2.2 + s[1]) > (.1 if name == 'cow0' else 9) else ((.13, .10, .09) if name == 'cow0' else (.48, .27, .15)))
        graze = name == 'cow1'; beast(q, (-.72, .62, 1.02, .36, .32), patch, ((-.66, .2, -.06), (-.58, -.2, .1), (.52, .2, .05), (.62, -.2, -.08)), 1.5, ((.62, 1.14), ((1.02, .55) if graze else (.92, 1.30)), .22, .13), ((1.02, .42, .34, .13, .14) if graze else (.92, 1.36, .36, .13, .16)), tail=((-.80, 1.25, .05), (-.88, .55, .05)))
    elif name[:5] == 'sheep':
        c = (.86, .82, .74); lamb = name == 'sheep1'
        for i in range(34): a = r.uniform(0, 6.28); u = np.sqrt(r.random()); q.ball((np.cos(a) * u * .42, .58 + np.sin(a) * u * .19, r.normal(0, .08)), (.13, .11, .13), 900, np.asarray(c) * r.uniform(.9, 1.08), .018, .7, .08, .2)
        for lx, lz in ((-.3, .1), (-.24, -.1), (.26, .1), (.32, -.1)): q.limb((lx, .45, lz), (lx + .02, .02, lz), .036, .028, (.16, .13, .12), 700)
        hy = .30 if lamb else .78; q.limb((.36, .62, 0), (.52, hy, 0), .10, .07, c, 900); [q.ball((.52 + .19 * t, hy + (.02 - .10 * t), 0), (.05, .07 - .03 * t, .06 - .02 * t), 500, (.17, .14, .13), .012) for t in np.linspace(0, 1, 6)]
        for sg in (-1, 1): q.ball((.50, hy + .05, sg * .08), (.025, .02, .06), 160, (.18, .15, .14), .011)
    elif name == 'deer':
        c = lambda x, y: (.50, .33, .19) if y > .7 else (.42, .28, .17); beast(q, (-.42, .36, .98, .20, .17), c, ((-.40, .1, -.05), (-.34, -.1, .08), (.30, .1, .03), (.37, -.1, -.05)), 1.35, ((.38, 1.06), (.60, 1.40), .12, .065), (.60, 1.44, .22, .072, .07), tail=((-.48, 1.08, 0), (-.54, .94, 0)))
        for sg in (-1, 1):
            b = np.array([.60, 1.50, sg * .04]); t1 = np.array([.50, 1.72, sg * .20]); q.limb(b, t1, .016, .010, (.55, .44, .32), 400)
            for f in (.35, .65, .95): p0 = b + (t1 - b) * f; q.limb(p0, p0 + [.12, .10, sg * .04], .011, .005, (.58, .47, .35), 240)
    elif name == 'horse':
        c = lambda x, y: (.34, .19, .11); beast(q, (-.62, .55, 1.12, .32, .27), c, ((-.62, .16, -.08), (-.52, -.16, .12), (.48, .16, .04), (.58, -.16, -.06)), 1.6, ((.58, 1.26), (.95, .86), .20, .12), (.97, .74, .40, .12, .24), tail=((-.72, 1.26, .02), (-.84, .50, .02)))
        for i in range(12): t = i / 11; q.ball((.52 + .42 * t, 1.44 - .5 * t, 0), (.05, .09, .04), 200, (.10, .07, .06), .014)
    elif name == 'heron':
        g = (.76, .80, .86); barrel(q, (-.30, .46), (.16, .67), .085, .10, .9, 9000, g, .010, 3)
        q.ball((-.24, .50, 0), (.09, .045, .05), 500, (.16, .18, .24), .010); path = [(.10, .66), (.18, .74), (.15, .86), (.12, .95), (.16, 1.03)]
        for a, b in zip(path, path[1:]): q.limb((a[0], a[1], 0), (b[0], b[1], 0), .036, .030, (.93, .94, .95), 700)
        q.ball((.18, 1.055, 0), (.055, .034, .032), 500, (.88, .88, .88), .009); q.limb((.14, 1.075, .012), (.02, 1.045, .012), .012, .005, (.10, .11, .15), 300); q.limb((.22, 1.05, 0), (.39, 1.03, 0), .013, .004, (.86, .62, .20), 400); q.ball((.20, 1.06, .03), (.008, .008, .006), 40, (.05, .05, .02), .006)
        for x0 in (-.02, .06): q.limb((x0, .50, .02), (x0 + .02, .25, .02), .012, .009, (.42, .38, .26), 300); q.limb((x0 + .02, .25, .02), (x0, .0, .02), .009, .008, (.42, .38, .26), 260)
    elif name == 'heronb':       # in flight: neck folded, legs trailing. Its middle is the middle of the cell.
        g = (.80, .84, .90); barrel(q, (-.22, .20), (.32, .225), .062, .066, .9, 8000, g, .009, 2.4)
        q.ball((.30, .23, 0), (.075, .055, .045), 600, (.84, .84, .85), .009); q.ball((.38, .275, 0), (.05, .032, .03), 400, (.9, .9, .9), .008); q.limb((.42, .27, 0), (.60, .255, 0), .012, .004, (.86, .62, .2), 360); q.limb((.37, .295, .01), (.27, .30, .01), .011, .004, (.1, .1, .14), 200)
        q.limb((-.16, .20, 0), (-.56, .185, 0), .014, .010, (.40, .36, .25), 500); q.limb((-.56, .185, 0), (-.64, .175, 0), .016, .004, (.40, .36, .25), 160); k = .2
    elif name in ('wing', 'swanw'):      # spread, seen from below and behind: root at the left, tip at the right
        white = name == 'swanw'; W = w * m
        for i in range(26):
            t = i / 25; x0 = -W / 2 + W * (.02 + .80 * t); fan = -1.25 + 1.15 * t ** 1.4; ln = H * (.62 + .34 * np.sin(np.pi * min(1, t * .9 + .1))); d = np.array([np.cos(fan), np.sin(fan), 0]); p0 = np.array([x0, H * .80 + .06 * H * np.sin(np.pi * t), 0]); n = 500; u = r.random(n); v = r.normal(0, .45, n)
            wd = .050 * (1 - u * .5); p = p0 + d * (u * ln)[:, None] + np.stack([-d[1] * v * wd, d[0] * v * wd, .002 * i + 0 * u], 1); dark = (.17, .19, .25) if t > .42 else (.36, .39, .46); c = np.where((u > .25)[:, None], dark, (.78, .82, .88)) if not white else np.tile((.93, .94, .96), (n, 1)) * (1 - .14 * (i % 2)); q.add(p, np.tile([.1, .5, .8], (n, 1)), c * (1 - .12 * np.abs(v))[:, None], .010)
        q.limb((-W / 2 + .02, H * .82, .08), (W * .02, H * .90, .08), .038, .030, (.84, .87, .92) if not white else (.95, .95, .96), 900); q.limb((W * .02, H * .90, .08), (W * .34, H * .86, .08), .030, .014, (.80, .84, .90) if not white else (.95, .95, .96), 700); k = .1
    elif name == 'swan':
        wc = (.94, .94, .95); barrel(q, (-.46, .22), (.36, .17), .15, .19, .9, 16000, wc, .012, 2.6, -.03, .03)
        for i in range(7): t = i / 6; q.ball((-.40 + .10 * t, .30 + .05 * t, .10), (.15, .055, .05), 500, wc, .011, .8, .05)
        path = [(.28, .22), (.38, .34), (.39, .48), (.33, .60), (.28, .70), (.31, .79), (.38, .82)]
        for a, b in zip(path, path[1:]): q.limb((a[0], a[1], 0), (b[0], b[1], 0), .050, .042, wc, 800)
        q.ball((.41, .815, 0), (.055, .042, .040), 500, wc, .010); q.limb((.44, .80, 0), (.54, .765, 0), .020, .010, (.90, .45, .14), 500); q.ball((.455, .82, 0), (.016, .016, .02), 160, (.06, .05, .05), .008)
    elif name == 'swanb':        # in flight: the long neck straight out in front, the feet tucked under the tail
        wc = (.95, .95, .96); barrel(q, (-.42, .24), (.16, .25), .085, .105, .9, 12000, wc, .011, 2.6, .02, .03); q.limb((-.40, .235, 0), (-.62, .225, 0), .055, .016, wc, 700); q.limb((-.34, .17, .02), (-.56, .185, .02), .016, .012, (.12, .11, .12), 300)
        path = [(.10, .27), (.28, .285), (.46, .29), (.62, .295)]
        for a, b in zip(path, path[1:]): q.limb((a[0], a[1], 0), (b[0], b[1], 0), .050, .036, wc, 900)
        q.ball((.655, .30, 0), (.055, .038, .036), 500, wc, .009); q.limb((.69, .295, 0), (.79, .275, 0), .018, .008, (.92, .46, .13), 400); q.ball((.705, .305, 0), (.014, .012, .018), 160, (.06, .05, .05), .007); k = .2
    elif name in ('drake', 'duck'):
        dk = name == 'drake'; b = (.62, .60, .57) if dk else (.46, .34, .22); barrel(q, (-.24, .085), (.15, .08), .055, .075, .9, 9000, lambda x, y: (.30, .17, .11) if dk and x > .05 else b, .007, 2.6)
        q.ball((-.23, .10, 0), (.05, .025, .03), 300, (.10, .10, .11) if dk else (.40, .30, .2), .007); q.limb((.10, .10, 0), (.15, .20, 0), .032, .026, (.05, .26, .16) if dk else b, 500); q.ball((.165, .225, 0), (.044, .034, .032), 500, (.06, .32, .19) if dk else (.42, .31, .2), .006); q.limb((.20, .215, 0), (.255, .20, 0), .014, .010, (.80, .66, .16) if dk else (.62, .42, .18), 260)
        if dk: q.limb((.115, .135, 0), (.135, .155, 0), .034, .034, (.92, .92, .9), 200)
        q.ball((-.05, .10, .05), (.07, .018, .02), 220, (.16, .24, .52) if dk else (.36, .26, .2), .006)
    elif name == 'otter':
        c = (.50, .34, .22); barrel(q, (-.28, .04), (.15, .055), .042, .055, 1, 6000, c, .007, 3, -.012); q.limb((-.24, .045, 0), (-.40, .03, 0), .026, .010, c, 400); q.ball((.17, .10, 0), (.058, .048, .05), 600, (.58, .41, .28), .007); q.ball((.225, .09, 0), (.03, .026, .03), 260, (.80, .68, .54), .006); q.ball((.248, .098, 0), (.008, .008, .01), 60, (.05, .04, .04), .005); q.ball((.16, .145, .03), (.012, .012, .01), 70, (.24, .16, .11), .006)
    elif name == 'ottup':
        c = (.52, .35, .23); barrel(q, (-.03, .0), (.03, .46), .105, .055, .9, 9000, lambda x, y: (.74, .60, .46) if x > .035 else c, .008, 4); q.limb((-.06, .04, 0), (-.20, .02, 0), .03, .012, c, 300); q.ball((.03, .50, 0), (.062, .054, .052), 600, (.58, .41, .28), .007); q.ball((.08, .485, 0), (.034, .028, .03), 260, (.82, .70, .56), .006); q.ball((.107, .49, 0), (.009, .009, .01), 60, (.05, .04, .04), .005)
        for sg in (-1, 1): q.limb((.03, .34, .05 * sg), (.10, .26, .03), .022, .018, c, 260); q.ball((.01, .55, .035 * sg), (.013, .014, .01), 70, (.24, .16, .11), .006)
    elif name == 'king':
        [q.ball((-.025 + .05 * t, .055 + .035 * t, 0), (.026, .028, .026), 400, (.90, .46, .14) if j else (.06, .44, .70), .004, .9, .06) for t in np.linspace(0, 1, 5) for j in (0, 1) if not j or t < .8]
        q.ball((.045, .115, 0), (.026, .023, .022), 400, (.05, .46, .72), .004); q.limb((.065, .112, 0), (.118, .106, 0), .007, .002, (.08, .08, .09), 160); q.ball((.036, .10, .016), (.012, .008, .008), 80, (.95, .9, .85), .004); q.limb((-.035, .05, 0), (-.07, .022, 0), .010, .006, (.04, .36, .62), 160)
    elif name == 'gull':
        for sg in (-1, 1): q.limb((0, .07, 0), (.12 * sg, .13, 0), .016, .012, (.93, .94, .95), 400); q.limb((.12 * sg, .13, 0), (.22 * sg, .10, 0), .012, .003, (.55, .58, .62), 300)
        q.ball((0, .06, 0), (.03, .022, .02), 260, (.95, .95, .95), .006)
    return render(q, w, h, m, k=k, amb=(.40, .43, .47), sun=(1.28, 1.22, 1.12))


def noise(h, w, seed, s):
    r = np.random.default_rng(seed); n = nd.gaussian_filter(r.random((h, w)), s, mode='wrap'); return (n - n.min()) / np.ptp(n)


def plank(w, h):
    """Four varnished strakes running along the picture, grain and all; it repeats both ways."""
    y, x = np.mgrid[0:h, 0:w]; out = np.zeros((h, w, 3)); n = 4
    for i in range(n):
        s = slice(i * h // n, (i + 1) * h // n); hh = h // n; g = np.zeros((hh, w)); warp = noise(hh, w, 60 + i, (3, 34)) * 7
        yy = np.arange(hh)[:, None] / hh; g += .5 + .5 * np.sin((yy * 15 + warp) * 2.6 + i); g = g * .55 + noise(hh, w, 70 + i, (.7, 16)) * .45; dark = noise(hh, w, 80 + i, (.5, 7)) > .80
        tone = np.array([(.66, .36, .16), (.60, .31, .13), (.70, .40, .19), (.63, .335, .145)][i]); c = tone * (.70 + .52 * g[..., None]); c[dark] *= .80; edge = np.minimum(yy, 1 - yy) * hh; c *= (np.clip(edge / 1.6, .28, 1))[:, :1, None] if edge.ndim == 2 else 1; c[1:3] *= 1.28; out[s] = c
    return np.dstack([np.clip(out, 0, 1), np.ones((h, w))])


def main():
    at = np.zeros((A, A, 4), np.float32)
    for name, (x, y, w, h, H) in C.items():
        yy, xx = np.mgrid[0:h, 0:w]
        if H: im = bleed(np.clip(animal(name, w, h, H), 0, 1))
        elif name == 'plank': im = plank(w, h)
        elif name == 'rope':
            t = (xx / w * 8 + yy / h * 1.0) % 1; v = yy / h * 2 - 1; s = np.sqrt(np.clip(1 - v * v, 0, 1)); f = noise(h, w, 5, (.6, 2.5)); im = np.dstack([np.array([.80, .68, .46]) * ((.42 + .62 * np.sin(np.pi * t) ** .7) * (.35 + .75 * s) * (.8 + .35 * f))[..., None], np.ones((h, w))])
        elif name == 'blade':       # an oar's blade: pale spruce, a painted band, its edge dark; root at the left
            u = xx / w; v = np.abs(yy / h * 2 - 1); wd = np.where(u < .12, .30 + u * 3.0, .98 - .10 * u) * np.where(u > .93, np.sqrt(np.clip(1 - ((u - .93) / .07) ** 2, 0, 1)) * .35 + .65, 1); a = np.clip((wd - v) * h / 3, 0, 1); g = noise(h, w, 9, (.8, 12)); c = np.array([.93, .86, .72]) * (.80 + .26 * g)[..., None]; band = ((u > .60) & (u < .74))[..., None]; c = np.where(band, np.array([.10, .62, .54]) * (.85 + .2 * g[..., None]), c); c = np.where((u > .80)[..., None], np.array([.95, .94, .91]) * (.9 + .12 * g[..., None]), c); c *= (1 - .35 * np.exp(-(v / .08) ** 2) * (u < .8))[..., None]; im = np.dstack([c * np.clip(1.15 - .35 * v, 0, 1)[..., None], a])
        elif name == 'moon':
            X = (xx - w / 2 + .5) / (w * .46); Y = (yy - h / 2 + .5) / (h * .46); R = np.hypot(X, Y); a = np.clip((1 - R) * w * .46, 0, 1); n = noise(h, w, 21, 7) * .6 + noise(h, w, 22, 3) * .4; sea = np.clip((n - .50) * 5, 0, 1); c = np.array([1.0, .98, .92]) * (.98 - .30 * sea - .06 * noise(h, w, 23, 1.2))[..., None]; im = np.dstack([c * (.86 + .14 * np.sqrt(np.clip(1 - R * R, 0, 1)))[..., None], a])
        elif name == 'spark': R = np.hypot(xx - w / 2 + .5, yy - h / 2 + .5) / (w / 2); im = np.dstack([np.ones((h, w, 3)), np.clip(1 - R, 0, 1) ** 2.4])
        elif name in ('leaf', 'petal'):   # one leaf on the wind, its rib and notched edge; one petal, cupped
            u = (xx - w / 2 + .5) / (w / 2); v = (yy - h / 2 + .5) / (h / 2); R = np.hypot(u, v); th = np.arctan2(v, u)
            if name == 'leaf': wd = np.sqrt(np.clip(1 - u * u, 0, 1)) * (.52 - .22 * u) * (1 + .10 * np.sin(u * 26)); a = np.clip((wd - np.abs(v)) * w / 3, 0, 1); a = np.maximum(a, np.clip((.05 - np.abs(v)) * w / 2, 0, 1) * (u < -.6)); c = (.86 + .18 * np.sign(v) * (np.abs(v) > .05)) * (1 - .35 * np.exp(-(v / .05) ** 2)) - .10 * (np.sin((np.abs(v) - u * .8) * 22) > .6)
            else: a = np.clip((.86 - .16 * np.cos(th * 1.0) ** 8 - R * (1 + .25 * np.abs(np.sin(th)))) * w / 3, 0, 1); c = .82 + .20 * R
            im = np.dstack([np.repeat(np.clip(c, 0, 1)[..., None], 3, 2), a])
        elif name == 'smoke': R = np.hypot(xx - w / 2 + .5, yy - h / 2 + .5) / (w / 2); n = noise(h, w, 31, 4); im = np.dstack([np.ones((h, w, 3)), np.clip((1 - R) * 1.5 - .5 * n, 0, 1)])
        else: im = np.ones((h, w, 4))
        at[y:y + h, x:x + w] = im
    im = Image.fromarray((np.clip(at, 0, 1) * 255 + .5).astype(np.uint8), 'RGBA'); b = io.BytesIO(); im.save(b, 'WEBP', quality=74, method=6, exact=True, alpha_quality=50); print('things', len(b.getvalue()) // 1024, 'KB')
    tab = {n: [round((x + .5) / A, 5), round((y + .5) / A, 5), round((x + w - .5) / A, 5), round((y + h - .5) / A, 5)] + ([round(w * H / (h - 3), 2), round(h * H / (h - 3), 2)] if H else []) for n, (x, y, w, h, H) in C.items()}
    open(os.path.join(PAGE, 'texthings.js'), 'w').write("'use strict';\n\n/* RIVER EXPLORER's animals, birds, moon and boat timber, painted by tools/scene/river/gen_things.py. */\nvar THINGS = " + json.dumps(tab).replace('], ', '],\n  ') + ";\nvar TEX_THINGS = 'data:image/webp;base64," + base64.b64encode(b.getvalue()).decode() + "';\n")
    bg = np.array([.35, .55, .45]); Image.fromarray((np.clip(bg * (1 - at[..., 3:4]) + at[..., :3] * at[..., 3:4], 0, 1) * 255).astype(np.uint8)).resize((1024, 1024), Image.LANCZOS).save(os.path.join(WORK, 'things.png'))


if __name__ == '__main__': main()

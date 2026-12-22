#!/usr/bin/python3
"""CANYON's aeroplane, painted (plane.js in assets/canyon). One 512 x 512 picture for both planes.

Channels, because two planes in two colours share it: R how light the surface is (ribs, seams, dirt),
G how much of it is the plane's own colour, B how much is the dark trim. Neither: cream.
Everything is drawn here; no pictures are read.
"""
import os, io, base64, tempfile, math, numpy as np
from scipy import ndimage as nd
from PIL import Image, ImageDraw
HERE = os.path.dirname(os.path.abspath(__file__))
PAGE = os.environ.get('CANYON_PAGE') or os.path.join(HERE, '..', '..', '..', 'app', 'src', 'main', 'assets', 'canyon')
WORK = os.environ.get('CANYON_WORK') or os.path.join(tempfile.gettempdir(), 'canyon-art')
os.makedirs(WORK, exist_ok=True)
S = 4; N = 512 * S
rng = np.random.default_rng(77)
# x0, y0, x1, y1 in the finished picture. plane.js has the same table (PAINT).
RECT = dict(upper=(0, 0, 512, 112), lower=(0, 112, 512, 200), under=(0, 200, 512, 256), body=(0, 256, 384, 384),
            tail=(384, 256, 512, 320), fin=(384, 320, 512, 448), bare=(0, 392, 120, 504), engine=(256, 384, 384, 512))
light = np.full((N, N), 0.90); paint = Image.new('L', (N, N), 0); trim = Image.new('L', (N, N), 0)
P = ImageDraw.Draw(paint); T = ImageDraw.Draw(trim)

def sub(name):
    x0, y0, x1, y1 = [v * S for v in RECT[name]]; return x0, y0, x1, y1
def area(name): x0, y0, x1, y1 = sub(name); return light[y0:y1, x0:x1]
def grid(name):
    a = area(name); h, w = a.shape; return np.meshgrid((np.arange(w) + .5) / w, (np.arange(h) + .5) / h)
def bump(x, at, w): return np.exp(-((x - at) / w) ** 2)

def cloth(name, ribs, spars, amount=1.0):
    """Doped cloth over ribs: it sags between them, so each is a bright line with shade to one side."""
    a = area(name); u, v = grid(name); f = u * ribs; f = f - np.floor(f)
    a *= 1 - 0.13 * amount * np.sin(math.pi * f) ** 0.7 + 0.05 * amount * bump(f, 0.04, 0.05) - 0.14 * amount * bump(f, 0.96, 0.035)
    for s in spars: a *= 1 + 0.05 * bump(v, s, 0.02) - 0.10 * bump(v, s + 0.035, 0.02)
    a *= 1 - 0.35 * bump(v, 1, 0.03) - 0.10 * bump(v, 0, 0.05)

def poly(d, name, pts, fill=255):
    x0, y0, x1, y1 = sub(name); d.polygon([(x0 + px * (x1 - x0), y0 + py * (y1 - y0)) for px, py in pts], fill=fill)
def box(d, name, a, b, c, e, fill=255): poly(d, name, [(a, b), (c, b), (c, e), (a, e)], fill)

# ---- wings: the colour all over, cream darts running back from the leading edge, dark-edged
for name, darts in (('upper', [(0.085, 0.030), (0.175, 0.036), (0.270, 0.040), (0.365, 0.040)]), ('lower', [(0.10, 0.030), (0.21, 0.036), (0.325, 0.038)])):
    box(P, name, 0, 0, 1, 1)
    for c, w in darts:
        for m in (0, 1):
            f = (lambda x: 1 - x) if m else (lambda x: x)
            edge = [(c + w * s * (1 - (k / 14) ** 1.7), k / 14 * 0.90) for s in (-1, 1) for k in (range(15) if s < 0 else range(14, -1, -1))]
            wide = [(c + (w + 0.0055) * s * (1 - (k / 14) ** 1.7), k / 14 * 0.96) for s in (-1, 1) for k in (range(15) if s < 0 else range(14, -1, -1))]
            poly(T, name, [(f(x), y) for x, y in wide]); poly(T, name, [(f(x), y) for x, y in edge], 0); poly(P, name, [(f(x), y) for x, y in edge], 0)
    box(P, name, 0, 0, 0.030, 1, 0); box(P, name, 0.970, 0, 1, 1, 0); box(T, name, 0.030, 0, 0.036, 1); box(T, name, 0.964, 0, 0.970, 1)
    cloth(name, 28 if name == 'upper' else 25, (0.18, 0.62))
    u, v = grid(name); a = area(name)
    for x in (0.045, 0.29, 0.71, 0.955): a *= 1 - 0.30 * bump(u, x, 0.0016) * (v > 0.70)          # the ailerons' ends and hinge line
    a *= 1 - 0.35 * bump(v, 0.715, 0.012) * (((u > 0.045) & (u < 0.29)) | ((u > 0.71) & (u < 0.955)))
box(P, 'under', 0, 0, 0.13, 1); box(P, 'under', 0.87, 0, 1, 1); box(T, 'under', 0.13, 0, 0.138, 1); box(T, 'under', 0.862, 0, 0.87, 1); cloth('under', 28, (0.2, 0.62), 1.2)

# ---- body: u nose to tail, v from the back (0) round to the belly (1); the colour above a sweeping line
x0, y0, x1, y1 = sub('body')
line = [(u, 0.60 - 0.17 * u - 0.30 * max(0, u - 0.55) ** 1.5 * 2 + 0.05 * math.sin(u * 5)) for u in np.linspace(0, 1, 40)]
poly(P, 'body', [(0, 0)] + line + [(1, 0)])
poly(T, 'body', [(u, v) for u, v in line] + [(u, v + 0.075 * (1 - 0.7 * u)) for u, v in line[::-1]])
poly(P, 'body', [(u, v + 0.115) for u, v in line] + [(u, v + 0.15 * (1 - 0.2 * u)) for u, v in line[::-1]])
cx, cy, r = x0 + 0.565 * (x1 - x0), y0 + 0.44 * (y1 - y0), 0.135 * (y1 - y0) * 1.35                 # a number in a disc
for d, q, f in ((T, 1.14, 255), (P, 1.14, 0), (T, 1.0, 0)): d.ellipse([cx - r * q, cy - r * q * 0.86, cx + r * q, cy + r * q * 0.86], fill=f)
s = r * 0.95                                                                                        # an 8: it reads the same from both sides
for dy, q in ((-0.29, 0.31), (0.25, 0.36)):
    T.ellipse([cx - q * 1.25 * s, cy + (dy - q) * s, cx + q * 1.25 * s, cy + (dy + q) * s], fill=255); T.ellipse([cx - q * .55 * s, cy + (dy - q * .5) * s, cx + q * .55 * s, cy + (dy + q * .5) * s], fill=0)
u, v = grid('body'); a = area('body')
for x in (0.045, 0.19, 0.31): a *= 1 - 0.32 * bump(u, x, 0.0022)
a *= 1 - 0.10 * (u > 0.33) * np.abs(np.sin(v * math.pi * 7)) ** 6 - 0.10 * (u > 0.33) * bump((u * 11) % 1, 0.5, 0.05)     # stringers and frames under cloth
a *= 1 - 0.40 * np.exp(-((v - 0.70 - 0.05 * u) / 0.10) ** 2) * np.exp(-np.maximum(0, u - 0.10) * 3.0) * (u > 0.10)               # soot behind the exhaust
rv = ((u * 60) % 1 - .5) ** 2 + ((v * 40) % 1 - .5) ** 2; a *= 1 - 0.16 * (rv < 0.02) * (u < 0.31) * ((np.abs(u - 0.055) < .01) | (np.abs(u - .18) < .012) | (np.abs(u - .30) < .012))

# ---- tail
box(P, 'tail', 0, 0, 1, 1); box(P, 'tail', 0.20, 0, 0.30, 1, 0); box(P, 'tail', 0.70, 0, 0.80, 1, 0)
for q in (0.19, 0.30, 0.69, 0.80): box(T, 'tail', q, 0, q + 0.012, 1)
cloth('tail', 11, (0.25,)); u, v = grid('tail'); area('tail')[:] *= 1 - 0.35 * bump(v, 0.5, 0.02)
box(P, 'fin', 0, 0, 0.52, 1)                                                                        # u from its front to its back, v from the top down
for k in range(7):
    if k % 2 == 0: box(P, 'fin', 0.54, k / 7, 1, (k + 1) / 7)
box(T, 'fin', 0.505, 0, 0.545, 1)
for k in range(5):                                                                                  # five feathers
    q = k / 4; x = 0.10 + 0.05 * k; y = 0.80 - 0.10 * k
    pts = [(x, y), (x + 0.17 - 0.012 * k, y - 0.17), (x + 0.27 - 0.015 * k, y - 0.215), (x + 0.21 - 0.012 * k, y - 0.105), (x + 0.07, y + 0.035)]; poly(P, 'fin', pts, 0)
u, v = grid('fin'); area('fin')[:] *= (1 - 0.09 * np.sin(math.pi * ((v * 6) % 1)) ** 0.7) * (1 - 0.35 * bump(u, 0.525, 0.012))

# ---- the engine from in front: nine finned cylinders round a crankcase
u, v = grid('engine'); a = area('engine'); x = u * 2 - 1; y = v * 2 - 1; r = np.hypot(x, y); th = np.arctan2(x, -y)
c = np.abs((th / (2 * math.pi) * 9 + 0.5) % 1 - 0.5) / 9 * 2 * math.pi * r
cyl = nd.gaussian_filter(((c < 0.135) & (r < 0.96) & (r > 0.30)).astype(float), 3)
a[:] = 0.05 + cyl * (0.30 + 0.20 * np.sin(r * 88) + 0.25 * np.clip(1 - c / 0.135, 0, 1)); hub = nd.gaussian_filter((r < 0.33).astype(float), 3); a[:] = a * (1 - hub) + hub * (0.42 + 0.28 * (0.33 - r) / 0.33 + 0.10 * (np.abs((th * 9 / 6.283) % 1 - .5) > .42))
for d in (P, T): d.rectangle([v * S for v in RECT['engine']], fill=0)

# ---- wear: thin dirt, streaks along the flow, chips
light *= 1 + 0.028 * nd.gaussian_filter(rng.standard_normal((N, N)), S * 1.2) * S * 1.6
light *= 1 + 0.10 * nd.gaussian_filter(rng.standard_normal((N, N)), (S * 14, S * 5)) * S * 12 * 0.35
x0, y0, x1, y1 = sub('bare'); light[y0 - 8 * S:y1 + 8 * S, x0:x1] = 0.90 * (1 + 0.02 * nd.gaussian_filter(rng.standard_normal((y1 - y0 + 16 * S, x1 - x0)), S) * S)
rgb = np.stack([np.clip(light, 0, 1) * 255, np.asarray(paint, float), np.asarray(trim, float)], -1)
rgb = rgb.reshape(512, S, 512, S, 3).mean((1, 3)); im = Image.fromarray(np.clip(rgb + 0.5, 0, 255).astype('uint8')); im.save(os.path.join(WORK, 'plane.png'))
f = rgb / 255; col = np.array([.93, .90, .80]) * (1 - f[..., 1:2]) + np.array([.10, .55, .52]) * f[..., 1:2]; col = col * (1 - f[..., 2:3]) + np.array([.10, .16, .20]) * f[..., 2:3]
Image.fromarray((np.clip(col * f[..., :1] / 0.9, 0, 1) * 255).astype('uint8')).save(os.path.join(WORK, 'plane_teal.png'))
b = io.BytesIO(); im.save(b, 'WEBP', quality=86, method=6)
open(os.path.join(PAGE, 'texplane.js'), 'w').write("'use strict';\n/* Made by tools/scene/canyon/gen_plane.py. Do not edit. */\nvar TEXC_PLANE = 'data:image/webp;base64," + base64.b64encode(b.getvalue()).decode() + "';\n")
print('TEXC_PLANE %d KB' % (len(b.getvalue()) // 1024))

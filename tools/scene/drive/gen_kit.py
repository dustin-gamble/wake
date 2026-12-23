#!/usr/bin/python3
"""CANYON DRIVE's painted parts: the buggies, the truck, the boards over the road and the timber (see buggy.js, KIT). No pictures are read.
TEXD_KIT 1024 x 512: colour, and in alpha how much of it takes the car's own paint: 1 none .. 0.5 all (never clear, so no colour is lost)."""
import os, io, base64, tempfile, math, numpy as np
from scipy import ndimage as nd
from PIL import Image, ImageDraw, ImageFont
HERE = os.path.dirname(os.path.abspath(__file__))
PAGE = os.environ.get('DRIVE_PAGE') or os.path.join(HERE, '..', '..', '..', 'app', 'src', 'main', 'assets', 'drive')
WORK = os.environ.get('DRIVE_WORK') or os.path.join(tempfile.gettempdir(), 'drive-art'); os.makedirs(WORK, exist_ok=True)
S = 3; W, H = 1024 * S, 512 * S
rng = np.random.default_rng(77)
RECT = {'side': (0, 0, 256, 128), 'deck': (0, 128, 256, 256), 'rim': (256, 0, 384, 128), 'mesh': (384, 0, 512, 64), 'lamp': (384, 64, 448, 128), 'bare': (450, 66, 510, 126),
        'wood': (256, 128, 512, 256), 'tail': (0, 256, 256, 320), 'steel': (256, 256, 512, 320), 'cloth': (0, 320, 128, 384), 'grille': (128, 320, 256, 384), 'stripe': (256, 320, 512, 384),
        'SHORTCUT': (512, 0, 1024, 96), 'WIDE': (512, 96, 1024, 192), 'SLOT': (512, 192, 1024, 288), 'CHECK': (512, 288, 896, 384), 'EXIT': (512, 384, 768, 480),
        '1': (896, 288, 960, 384), '2': (960, 288, 1024, 384), '3': (768, 384, 832, 480), '4': (832, 384, 896, 480), 'arrow': (896, 384, 1024, 480), 'chk': (0, 384, 256, 512), 'seven': (256, 384, 384, 512), 'five': (384, 384, 512, 512)}
FONT = '/System/Library/Fonts/Supplemental/DIN Condensed Bold.ttf'
rgb = np.ones((H, W, 3), np.float32) * 0.5; paint = np.zeros((H, W), np.float32)
def sub(n): x0, y0, x1, y1 = [v * S for v in RECT[n]]; return slice(y0, y1), slice(x0, x1)
def grid(n): x0, y0, x1, y1 = [v * S for v in RECT[n]]; v, u = np.mgrid[0:y1 - y0, 0:x1 - x0].astype(np.float32); return (u + .5) / (x1 - x0), (v + .5) / (y1 - y0)
def sm(a, lo, hi): t = np.clip((a - lo) / (hi - lo), 0, 1); return t * t * (3 - 2 * t)
def nz(shape, sy, sx): a = nd.gaussian_filter(rng.standard_normal(shape), (sy * S, sx * S), mode='wrap'); return a / a.std()
def mask(n, draw):
    x0, y0, x1, y1 = RECT[n]; im = Image.new('L', ((x1 - x0) * S, (y1 - y0) * S), 0); draw(ImageDraw.Draw(im), (x1 - x0) * S, (y1 - y0) * S); return np.asarray(im, np.float32) / 255
def words(n, text, size, dx=0, dy=0, sp=0):
    f = ImageFont.truetype(FONT, int(size * S))
    def d(D, w, h):
        ws = [D.textlength(c, font=f) + sp * S for c in text]; x = (w - sum(ws) + sp * S) / 2 + dx * S; b = D.textbbox((0, 0), 'H', font=f); y = (h - (b[3] - b[1])) / 2 - b[1] + dy * S
        for c, q in zip(text, ws): D.text((x, y), c, font=f, fill=255); x += q
    return mask(n, d)
def col(n, c): rgb[sub(n)] = np.asarray(c, np.float32)
def lay(n, m, c, p=0.0):
    a = rgb[sub(n)]; a[:] = a * (1 - m[..., None]) + np.asarray(c, np.float32) * m[..., None]; q = paint[sub(n)]; q[:] = q * (1 - m) + p * m
def wear(n, chips=0.5, dust=0.35, foot=0.5):
    """Dust that gathers low down, scratches along, chips at the edges."""
    u, v = grid(n); a = rgb[sub(n)]; sh = u.shape
    k = np.clip(dust * (0.25 + foot * sm(v, 0.25, 1.0)) + 0.16 * nz(sh, 7, 12), 0, 0.72); q = paint[sub(n)]
    a[:] = a * (1 - k[..., None] * 0.8) + np.array([.62, .43, .30]) * k[..., None] * 0.8; q *= 1 - k * 0.8
    c = sm(nz(sh, 0.9, 1.8) + 0.8 * nz(sh, 8, 8), 2.7 - chips, 3.3 - chips); a[:] = a * (1 - c[..., None]) + np.array([.34, .30, .28]) * c[..., None]; q *= 1 - c
    s = sm(nz(sh, 0.3, 14), 2.0, 3.2) * 0.35; a *= 1 + s[..., None] * 0.5

# ---- the car's skins
for n in ('side', 'deck', 'tail', 'stripe'): col(n, (0.96, 0.96, 0.96)); paint[sub(n)] = 1
CREAM = (.95, .90, .78); INK = (.07, .09, .11)
lay('side', mask('side', lambda D, w, h: D.polygon([(0, h * .60), (w, h * .30), (w, h * .52), (0, h * .82)], fill=255)), CREAM)
lay('side', mask('side', lambda D, w, h: D.polygon([(0, h * .86), (w, h * .56), (w, h * .61), (0, h * .91)], fill=255)), INK)
u, v = grid('side'); rgb[sub('side')] *= (1 - 0.35 * (np.abs(u - 0.5) < 0.006) - 0.3 * (np.abs(v - 0.06) < 0.012))[..., None]
lay('deck', mask('deck', lambda D, w, h: (D.rectangle([w * .30, 0, w * .42, h], fill=255), D.rectangle([w * .58, 0, w * .70, h], fill=255))), CREAM)
u, v = grid('deck')
for y in (0.10, 0.90): rgb[sub('deck')] *= (1 - 0.4 * (np.abs(v - y) < 0.01))[..., None]
rv = ((u * 16) % 1 - .5) ** 2 + ((v * 8) % 1 - .5) ** 2; rgb[sub('deck')] *= (1 - 0.35 * (rv < 0.02) * ((v < .14) | (v > .86)))[..., None]
lay('tail', mask('tail', lambda D, w, h: D.rounded_rectangle([w * .20, h * .10, w * .80, h * .90], h * .16, fill=255)), CREAM); lay('tail', words('tail', 'WAKE', 60, 0, 2, 3), INK)
for n, t in (('seven', '7'), ('five', '5')):
    col(n, (.96, .96, .96)); paint[sub(n)] = 1; lay(n, mask(n, lambda D, w, h: D.ellipse([w * .04, h * .04, w * .96, h * .96], fill=255)), CREAM); lay(n, words(n, t, 118, 0, 3), INK)
lay('stripe', mask('stripe', lambda D, w, h: D.rectangle([0, h * .35, w, h * .65], fill=255)), CREAM)
for n in ('side', 'deck', 'tail', 'seven', 'five', 'stripe'): wear(n, 0.45, 0.30, 0.55)
# ---- a wheel: a ring of bolts, five spokes, a hub
u, v = grid('rim'); x = u * 2 - 1; y = v * 2 - 1; r = np.hypot(x, y); th = np.arctan2(y, x); a = np.zeros_like(r) + 0.10
sp = np.abs(((th / (2 * math.pi) * 5) % 1) - .5) * 2; k = sm(1 - sp, 0.40, 0.62) * (r < .80) * (r > .2); a = a + k * (0.52 - 0.25 * r + 0.10 * np.sin(th * 5)); a = np.where((r > .76) & (r < .97), 0.58 + 0.22 * y * -1, a)
for i in range(18): t = i / 18 * 2 * math.pi; d = np.hypot(x - .865 * math.cos(t), y - .865 * math.sin(t)); a = np.where(d < .042, 0.25, np.where(d < .055, .8, a))
a = np.where(r < .24, 0.42 + 0.3 * (0.24 - r), a); a = np.where(r < .11, 0.72, a); a = np.where(r > .97, 0.06, a); rgb[sub('rim')] = a[..., None] * np.array([1, .97, .92]); wear('rim', 0.3, 0.42, 0.3)
u, v = grid('mesh'); a = 0.10 + 0.5 * np.maximum(sm(np.abs(((u * 20 + v * 10) % 1) - .5), .36, .48), sm(np.abs(((u * 20 - v * 10) % 1) - .5), .36, .48)); rgb[sub('mesh')] = a[..., None]
u, v = grid('lamp'); r = np.hypot(u - .5, v - .5) * 2; a = np.where(r < .82, .80 + .2 * np.cos(u * 60), .16); rgb[sub('lamp')] = a[..., None] * np.array([1, .97, .88])
col('bare', (1, 1, 1))
u, v = grid('wood'); p = v * 4; q = np.floor(p).astype(int); g = nz(u.shape, 0.6, 34) * .10 + nz(u.shape, 2.2, 46) * .10; a = (.60 + g + np.array([.02, -.07, .05, -.03])[q % 4]) * (1 - .75 * (np.abs(p - np.round(p)) < .035)); a *= 1 - 0.5 * sm(nz(u.shape, 0.5, 22), 2.0, 2.8)
c = np.array([.66, .56, .45])
rgb[sub('wood')] = a[..., None] * c * 1.5
for i in range(4):
    for x0 in (.03, .97, .5): rgb[sub('wood')] *= (1 - .8 * (np.hypot((u - x0) * 2, (p - i - .5) * .5) < .022))[..., None]
u, v = grid('steel'); a = .52 + .05 * nz(u.shape, 2, 12); ru = sm(nz(u.shape, 5, 9) + .5 * nz(u.shape, 1, 1.5), .1, 1.3); rgb[sub('steel')] = (a[..., None] * np.array([.90, .92, .95])) * (1 - ru[..., None] * .85) + np.array([.46, .24, .14]) * ru[..., None] * .85
u, v = grid('cloth'); rgb[sub('cloth')] = (.75 + .06 * np.sin(u * 300) * np.sin(v * 200) + .05 * nz(u.shape, 4, 4))[..., None]
u, v = grid('grille'); rgb[sub('grille')] = (.05 + .32 * sm(np.abs(((v * 9) % 1) - .5), .25, .42) * (np.abs(((u * 6) % 1) - .5) < .46))[..., None]
u, v = grid('chk'); q = ((np.floor(u * 8) + np.floor(v * 4)) % 2); rgb[sub('chk')] = (.06 + .88 * q)[..., None]; wear('chk', .4, .25, .2)
# ---- boards: planks, painted, with their words
def board(n, text, ground, ink, size, sp=2):
    u, v = grid(n); g = 1 + nz(u.shape, .5, 40) * .05 + nz(u.shape, 2, 60) * .03; pl = np.abs((v * 3) - np.round(v * 3)) < .022; col(n, ground); a = rgb[sub(n)]; a *= (g * (1 - .55 * pl * (v > .1) * (v < .9)))[..., None]
    fr = mask(n, lambda D, w, h: D.rectangle([5 * S, 5 * S, w - 5 * S, h - 5 * S], outline=255, width=3 * S)); lay(n, fr, ink); lay(n, words(n, text, size, 0, 4, sp), ink)
    c = sm(nz(u.shape, .8, 5) + .7 * nz(u.shape, 7, 12), 2.6, 3.4)[..., None]; a[:] = a * (1 - c) + np.array([.52, .40, .30]) * c
YEL = (.98, .78, .10); TEAL = (.16, .86, .76); ORA = (1.0, .54, .20); DK = (.09, .085, .10)
board('SHORTCUT', '\u2039\u2039 SHORTCUT', DK, YEL, 84); board('WIDE', 'WIDE ROAD \u203a\u203a', DK, TEAL, 84); board('SLOT', '\u2039 SLOT \u203a', DK, ORA, 88, 5)
board('CHECK', 'CHECKPOINT', CREAM, (.10, .10, .12), 82, 1); board('EXIT', 'EXIT', CREAM, (.10, .10, .12), 88, 8)
for t in '1234': col(t, YEL); lay(t, words(t, t, 96, 0, 4), DK); wear(t, .3, .15, .3)
col('arrow', DK)
for k in range(3): lay('arrow', mask('arrow', lambda D, w, h, k=k: D.polygon([(w * (.08 + .3 * k), h * .12), (w * (.22 + .3 * k), h * .12), (w * (.36 + .3 * k), h * .5), (w * (.22 + .3 * k), h * .88), (w * (.08 + .3 * k), h * .88), (w * (.22 + .3 * k), h * .5)], fill=255)), YEL)
A = np.concatenate([np.clip(rgb, 0, 1), 1 - 0.5 * np.clip(paint, 0, 1)[..., None]], -1).reshape(512, S, 1024, S, 4).mean((1, 3)); im = Image.fromarray((A * 255 + .5).astype(np.uint8), 'RGBA')
im.save(os.path.join(WORK, 'kit.png')); k = np.asarray(im, float) / 255; p = (1 - k[..., 3:]) * 2; Image.fromarray(((k[..., :3] * (1 - p) + k[..., :3] * np.array([.10, .62, .57]) * p) * 255).astype(np.uint8)).save(os.path.join(WORK, 'kit_teal.png'))
b = io.BytesIO(); im.save(b, 'WEBP', quality=84, alpha_quality=80, method=6, exact=True); t = base64.b64encode(b.getvalue()).decode(); print('TEXD_KIT', len(t) // 1024, 'KB')
open(os.path.join(PAGE, 'texkit.js'), 'w').write("'use strict';\n/* Made by tools/scene/drive/gen_kit.py. Do not edit. */\nvar TEXD_KIT = 'data:image/webp;base64," + t + "';\n")

"""Draws Miku's cosmetics as PNG layers. Needs only Python 3, Pillow and numpy.

    python3 art.py            writes app/src/main/res/drawable-nodpi/cos_*.png
    python3 preview.py DIR    draws every item on every Miku sprite, to check the anchors by eye

All artwork is original, made of the shapes below. Coordinates are in the unit of the slot (see
CosmeticAnchors.kt), y grows downwards. An item has up to two layers:
    cos_<id>_t.png   greyscale, multiplied with the chosen colour in the app
    cos_<id>.png     outlines, shading and fixed colours, drawn on top
"""
import math, os, re, sys
from PIL import Image, ImageChops, ImageDraw

HERE = os.path.dirname(os.path.abspath(__file__))
OUT = os.path.join(HERE, '../../app/src/main/res/drawable-nodpi')
SS = 3                       # supersampling
INK = (38, 24, 44, 255)      # outline, close to the line colour of the sprites


def rgba(c, a=1.0):
    if isinstance(c, tuple):
        return c
    c = c.lstrip('#')
    return tuple(int(c[i:i + 2], 16) for i in (0, 2, 4)) + (int(255 * a),)


def flatten(d):
    """SVG-like path (absolute M L Q C Z) -> list of (points, closed)."""
    tok = re.findall(r'[MLQCZ]|-?\d*\.?\d+', d)
    subs, pts, i, cmd = [], [], 0, None
    def num():
        nonlocal i
        v = float(tok[i]); i += 1
        return v
    while i < len(tok):
        if tok[i] in 'MLQCZ':
            cmd = tok[i]; i += 1
            if cmd == 'Z':
                subs.append((pts, True)); pts = []
                continue
        if cmd == 'M':
            if len(pts) > 1:
                subs.append((pts, False))
            pts = [(num(), num())]; cmd = 'L'
        elif cmd == 'L':
            pts.append((num(), num()))
        elif cmd == 'Q':
            p0 = pts[-1]; p1 = (num(), num()); p2 = (num(), num())
            for k in range(1, 17):
                t = k / 16; u = 1 - t
                pts.append(tuple(u*u*p0[j] + 2*u*t*p1[j] + t*t*p2[j] for j in (0, 1)))
        elif cmd == 'C':
            p0 = pts[-1]; p1 = (num(), num()); p2 = (num(), num()); p3 = (num(), num())
            for k in range(1, 21):
                t = k / 20; u = 1 - t
                pts.append(tuple(u**3*p0[j] + 3*u*u*t*p1[j] + 3*u*t*t*p2[j] + t**3*p3[j] for j in (0, 1)))
    if len(pts) > 1:
        subs.append((pts, False))
    return subs


def ell(cx, cy, rx, ry=None, rot=0, n=48, a0=0, a1=360, close=True):
    ry = rx if ry is None else ry
    c, s = math.cos(math.radians(rot)), math.sin(math.radians(rot))
    out = []
    for k in range(n + (0 if close else 1)):
        a = math.radians(a0 + (a1 - a0) * k / n)
        x, y = rx * math.cos(a), ry * math.sin(a)
        out.append((cx + x * c - y * s, cy + x * s + y * c))
    return [(out, close)]


def move(shape, dx=0, dy=0, rot=0, sx=1, sy=None):
    sy = sx if sy is None else sy
    c, s = math.cos(math.radians(rot)), math.sin(math.radians(rot))
    return [([(dx + x*sx*c - y*sy*s, dy + x*sx*s + y*sy*c) for x, y in p], cl) for p, cl in shape]


def mirror(shape):
    return [([(-x, y) for x, y in p], cl) for p, cl in shape]


class Art:
    def __init__(self, box, ppu):
        self.box, self.ppu = box, ppu
        l, t, r, b = box
        self.size = (round((r - l) * ppu), round((b - t) * ppu))
        big = (self.size[0] * SS, self.size[1] * SS)
        self.layers = {k: Image.new('RGBA', big, (0, 0, 0, 0)) for k in ('tint', 'top')}
        self.used = set()

    def _px(self, pts):
        k = self.ppu * SS
        return [((x - self.box[0]) * k, (y - self.box[1]) * k) for x, y in pts]

    def _mask(self, shape, width=None):
        if isinstance(shape, str):
            shape = flatten(shape)
        m = Image.new('L', self.layers['top'].size, 0)
        d = ImageDraw.Draw(m)
        for pts, closed in shape:
            q = self._px(pts)
            if width is None:
                d.polygon(q, fill=255)
            else:
                w = width * self.ppu * SS
                if closed:
                    q = q + [q[0]]
                d.line(q, fill=255, width=max(1, round(w)))
                for x, y in q:
                    d.ellipse((x - w/2, y - w/2, x + w/2, y + w/2), fill=255)
        return m

    def _paint(self, layer, mask, color):
        self.used.add(layer)
        c = rgba(color)
        if c[3] < 255:
            mask = mask.point(lambda v: v * c[3] // 255)
        im = Image.new('RGBA', mask.size, c[:3] + (0,))
        im.putalpha(mask)
        self.layers[layer] = Image.alpha_composite(self.layers[layer], im)

    def fill(self, shape, color='#ffffff', layer='top', clip=None):
        m = self._mask(shape)
        if clip is not None:
            m = ImageChops.multiply(m, self._mask(clip))
        self._paint(layer, m, color)

    def line(self, shape, width=.05, color=INK, layer='top', clip=None):
        m = self._mask(shape, width)
        if clip is not None:
            m = ImageChops.multiply(m, self._mask(clip))
        self._paint(layer, m, color)

    def cut(self, *parts):
        """Tinted area inside an outline that was drawn before; parts are (shape, line width or None)."""
        m = Image.new('L', self.layers['top'].size, 0)
        for shape, width in parts:
            m = ImageChops.lighter(m, self._mask(shape, width))
        top = self.layers['top']
        top.putalpha(ImageChops.subtract(top.getchannel('A'), m))
        self._paint('tint', m, '#ffffff')

    def clear(self, shape):
        """Covers whatever was drawn there before, also lines on the upper layer."""
        top = self.layers['top']
        top.putalpha(ImageChops.subtract(top.getchannel('A'), self._mask(shape)))

    def body(self, shape, shade=None, light=None, ink=.05, tone='#ffffff'):
        """Tinted shape with outline; shade / light are darker / lighter patches inside it."""
        self.clear(shape)
        self.fill(shape, tone, 'tint')
        if shade == 'edge':
            m = ImageChops.subtract(self._mask(shape), self._mask(move(shape, -.05, -.07)))
            self._paint('top', m, (30, 10, 60, 70))
        elif shade:
            self.fill(shade, (30, 10, 60, 60), clip=shape)
        if light:
            self.fill(light, (255, 255, 255, 110), clip=shape)
        if ink:
            self.line(shape, ink)

    def solid(self, shape, color, ink=.05, shade=None, light=None):
        self.fill(shape, color)
        if shade:
            self.fill(shade, (30, 10, 60, 60), clip=shape)
        if light:
            self.fill(light, (255, 255, 255, 120), clip=shape)
        if ink:
            self.line(shape, ink)

    def save(self, name, out):
        for layer, suffix in (('tint', '_t'), ('top', '')):
            if layer in self.used:
                im = self.layers[layer].resize(self.size, Image.LANCZOS)
                im.save(os.path.join(out, f'cos_{name}{suffix}.png'), optimize=True)


# ---------------------------------------------------------------- small shapes used more than once

def star(cx, cy, r, inner=.48, n=5, rot=-90):
    p = []
    for k in range(n * 2):
        a = math.radians(rot + 180 * k / n)
        q = r if k % 2 == 0 else r * inner
        p.append((cx + q * math.cos(a), cy + q * math.sin(a)))
    return [(p, True)]

def heart(cx, cy, s, rot=0):
    return move(flatten('M0,.9 C-1.5,-.1 -.95,-1.1 0,-.38 C.95,-1.1 1.5,-.1 0,.9 Z'), cx, cy, rot, s)

def petal_sakura(r):
    # notched tip
    return flatten(f'M0,{-.12*r} C{-.62*r},{-.42*r} {-.42*r},{-1.0*r} {-.13*r},{-1.0*r} L0,{-.84*r} L{.13*r},{-1.0*r} C{.42*r},{-1.0*r} {.62*r},{-.42*r} 0,{-.12*r} Z')

def sakura(a, cx, cy, r, tinted=True, rot=0, ink=.04):
    for k in range(5):
        a.clear(move(petal_sakura(r), cx, cy, rot + 72 * k))
    for k in range(5):
        s = move(petal_sakura(r), cx, cy, rot + 72 * k)
        if tinted:
            a.fill(s, '#ffffff', 'tint')
        else:
            a.fill(s, '#ffb7d5')
        a.fill(move(flatten(f'M0,{-.1*r} Q{-.2*r},{-.4*r} 0,{-.62*r} Q{.2*r},{-.4*r} 0,{-.1*r} Z'), cx, cy, rot + 72 * k), (226, 60, 120, 90))
        a.line(s, ink, (150, 45, 95, 255))
    for k in range(5):
        an = math.radians(rot + 72 * k - 90)
        x, y = cx + .40 * r * math.cos(an), cy + .40 * r * math.sin(an)
        a.line([([(cx, cy), (x, y)], False)], .035 * r / .5, (200, 50, 105, 255))
        a.fill(ell(x, y, .07 * r), '#ffe08a')
    a.fill(ell(cx, cy, .13 * r), '#d6417f')

def daisy(a, cx, cy, r, color, center='#ffd166', n=6, ink=.035):
    for k in range(n):
        s = move(ell(0, -.58 * r, .30 * r, .42 * r), cx, cy, 360 / n * k)
        a.fill(s, color); a.line(s, ink, (90, 40, 80, 255))
    a.fill(ell(cx, cy, .27 * r), center); a.line(ell(cx, cy, .27 * r), ink, (120, 70, 30, 255))


# ---------------------------------------------------------------- HAT: origin = top of the head, unit = half head width
# The head is roughly the circle around (0, 1) with radius 1. Nothing may rise above y = -0.93.

HAT_BOX = (-1.45, -.95, 1.45, 1.55)

def hat_crown(a):
    s = 'M-.66,.30 L-.78,-.38 L-.40,-.06 L0,-.62 L.40,-.06 L.78,-.38 L.66,.30 Q0,.52 -.66,.30 Z'
    a.body(s, 'M-.66,.30 L-.70,.10 Q0,.32 .70,.10 L.66,.30 Q0,.52 -.66,.30 Z', 'M-.70,-.2 L-.55,.2 L-.42,.2 L-.6,-.15 Z M-.05,-.5 L-.12,.2 L.02,.2 Z')
    for x, y in ((-.78, -.38), (0, -.62), (.78, -.38)):
        a.solid(ell(x, y, .10), '#fff3c4', .04)
    for x, y, c in ((-.38, .27, '#39c5bb'), (0, .33, '#ff5c8a'), (.38, .27, '#39c5bb')):
        a.solid(ell(x, y, .085, .10), c, .035)

def hat_party(a):
    s = 'M-.52,.22 L.02,-.80 L.52,.20 Q0,.42 -.52,.22 Z'
    a.body(s, 'M.02,-.80 L.52,.20 Q.36,.30 .20,.32 Z')
    for y0, y1 in ((-.02, .14), (-.42, -.28)):
        a.fill(f'M-1,{y0+.16} L1,{y0-.14} L1,{y1-.14} L-1,{y1+.16} Z', (255, 224, 138, 255), clip=s)
    a.line(s, .05)
    for k in range(9):
        an = 40 * k
        a.fill(move(ell(0, -.11, .05, .10), .02, -.78, an), '#7ff5ec')
    a.fill(ell(.02, -.78, .08), '#ffffff')

def hat_santa(a):
    s = 'M-.80,.32 C-.70,-.35 -.25,-.72 .25,-.62 C.75,-.52 1.05,-.20 1.10,.22 C.92,-.02 .80,-.06 .66,-.08 C.76,.08 .80,.2 .80,.32 Q0,.5 -.80,.32 Z'
    a.body(s, 'M.25,-.62 C.75,-.52 1.05,-.20 1.10,.22 C.92,-.02 .80,-.06 .66,-.08 C.5,-.3 .4,-.45 .25,-.62 Z', 'M-.62,.2 C-.55,-.2 -.3,-.45 -.05,-.5 C-.3,-.3 -.45,0 -.45,.2 Z')
    band = 'M-.90,.20 Q0,.02 .90,.20 Q1.02,.36 .90,.50 Q0,.30 -.90,.50 Q-1.02,.36 -.90,.20 Z'
    a.solid(band, '#fdfdff', .05, 'M-.95,.42 Q0,.22 .95,.42 L.90,.52 Q0,.32 -.90,.52 Z')
    a.solid(ell(1.12, .30, .19), '#fdfdff', .05, ell(1.17, .37, .16))

def hat_witch(a):
    brim = ell(0, .20, 1.30, .26)
    cone = 'M-.62,.22 C-.45,-.2 -.25,-.55 -.05,-.80 Q.25,-.98 .62,-.70 Q.35,-.72 .30,-.50 C.40,-.2 .55,0 .62,.22 Q0,.42 -.62,.22 Z'
    a.body(brim, 'M-1.3,.24 Q0,.62 1.3,.24 Q0,.40 -1.3,.24 Z')
    a.body(cone, 'M.62,-.70 Q.35,-.72 .30,-.50 C.40,-.2 .55,0 .62,.22 L.30,.30 C.25,-.1 .1,-.5 .2,-.85 Z')
    band = 'M-.60,.16 Q0,.36 .60,.16 L.52,-.04 Q0,.14 -.52,-.04 Z'
    a.solid(band, '#ff9f43', .045)
    a.solid(move(flatten('M-.15,-.12 L.15,-.12 L.15,.12 L-.15,.12 Z'), 0, .17), '#ffe08a', .04)
    a.fill(move(flatten('M-.06,-.05 L.06,-.05 L.06,.05 L-.06,.05 Z'), 0, .17), '#7a4a12')

def hat_beanie(a):
    s = 'M-.98,.62 C-1.0,-.05 -.60,-.36 0,-.36 C.60,-.36 1.0,-.05 .98,.62 Q0,.30 -.98,.62 Z'
    a.body(s, 'M.98,.62 C1.0,-.05 .60,-.36 .2,-.36 C.6,-.1 .72,.2 .70,.5 Z', 'M-.8,.3 C-.75,0 -.5,-.2 -.25,-.25 C-.45,-.05 -.55,.1 -.6,.36 Z')
    cuff = 'M-1.04,.48 Q0,.10 1.04,.48 L1.02,.76 Q0,.38 -1.02,.76 Z'
    a.fill(cuff, '#ffffff', 'tint'); a.fill(cuff, (255, 255, 255, 70)); a.line(cuff, .05)
    for k in range(-5, 6):
        x = k * .18
        y = .29 + .19 * (x / 1.04) ** 2
        a.line([([(x, y + .05), (x * .99, y + .22)], False)], .03, (30, 10, 60, 90))
    a.solid(ell(0, -.48, .24), '#fdfdff', .05, ell(.06, -.42, .2))

def hat_beret(a):
    s = 'M-.86,.40 C-1.25,.10 -1.0,-.42 -.25,-.44 C.45,-.48 1.12,-.20 1.02,.18 C.95,.36 .5,.28 .1,.30 C-.3,.32 -.6,.44 -.86,.40 Z'
    a.body(s, 'M1.02,.18 C.95,.36 .5,.28 .1,.30 C-.3,.32 -.6,.44 -.86,.40 C-.5,.2 .4,.2 1.02,.0 Z', 'M-.8,-.05 C-.7,-.3 -.4,-.36 -.15,-.36 C-.45,-.2 -.6,-.1 -.66,.08 Z')
    a.line([([(-.15, -.44), (-.12, -.62)], False)], .10)
    a.cut(([([(-.15, -.46), (-.12, -.61)], False)], .045))

def hat_flowers(a):
    a.line('M-.88,.50 Q-.5,.06 0,.04 Q.5,.06 .88,.50', .13, (46, 110, 60, 255))
    a.line('M-.88,.50 Q-.5,.06 0,.04 Q.5,.06 .88,.50', .07, (90, 180, 100, 255))
    for x, y, r in ((-.66, .28, .16), (.66, .28, .16), (-.22, .02, .13), (.24, .02, .13)):
        for s in (-1, 1):
            leaf = move(ell(0, 0, r, .07), x, y - .12, 50 * s)
            a.fill(leaf, '#5fc56e'); a.line(leaf, .03, (40, 90, 50, 255))
    for x, y, r, c in ((-.86, .44, .24, '#ffffff'), (-.46, .14, .26, '#ff9fd0'), (0, .02, .31, '#ffffff'), (.46, .14, .26, '#b388ff'), (.86, .44, .24, '#ffd9ec')):
        daisy(a, x, y, r, c)

def _ear(a, s, inner):
    a.body(s, None, None, .055)
    a.fill(inner, '#ff9fc8'); a.line(inner, .03, (170, 70, 120, 200))

def hat_cat(a):
    s = flatten('M-.92,.36 Q-1.02,-.30 -.86,-.62 Q-.48,-.42 -.20,.06 Q-.6,.10 -.92,.36 Z')
    i = flatten('M-.80,.14 Q-.86,-.20 -.80,-.40 Q-.56,-.22 -.42,.02 Q-.62,.04 -.80,.14 Z')
    _ear(a, s, i); _ear(a, mirror(s), mirror(i))

def hat_bunny(a):
    s = move(flatten('M-.15,.20 C-.32,-.2 -.26,-.98 0,-.98 C.26,-.98 .32,-.2 .15,.20 Q0,.26 -.15,.20 Z'), -.40, .06, -14)
    i = move(flatten('M-.07,.02 C-.16,-.2 -.14,-.76 0,-.80 C.14,-.76 .16,-.2 .07,.02 Z'), -.40, .06, -14)
    s = move(s, 0, .03, 0, 1, .98); i = move(i, 0, .03, 0, 1, .98)
    _ear(a, s, i); _ear(a, mirror(s), mirror(i))

def hat_halo(a):
    for w, c in ((.30, (255, 230, 140, 60)), (.22, (255, 226, 130, 90))):
        a.line(ell(0, -.42, .66, .20), w, c)
    a.line(ell(0, -.42, .66, .20), .15, (190, 130, 30, 255))
    a.cut((ell(0, -.42, .66, .20), .10))
    a.line(ell(0, -.42, .66, .20, a0=200, a1=300, close=False), .04, (255, 255, 255, 230))

def hat_tophat(a):
    r = 14
    def m(d): return move(flatten(d) if isinstance(d, str) else d, .34, .10, r)
    a.body(m(ell(0, 0, .56, .15)), None, None)
    body = m('M-.36,-.02 L-.42,-.66 Q0,-.80 .42,-.66 L.36,-.02 Q0,.12 -.36,-.02 Z')
    a.body(body, m('M.16,.1 L.18,-.8 L.42,-.66 L.36,-.02 Z'), m('M-.30,-.1 L-.34,-.6 L-.24,-.62 L-.22,-.06 Z'))
    band = m('M-.37,-.06 L-.39,-.26 Q0,-.12 .39,-.26 L.37,-.06 Q0,.09 -.37,-.06 Z')
    a.solid(band, '#ff5c9a', .04)
    a.line(m(ell(0, -.67, .42, .08, a0=180, a1=360, close=False)), .04, (255, 255, 255, 70))

def hat_phones(a):
    a.line(ell(0, 1.02, 1.12, 1.10, a0=196, a1=344, close=False), .26)
    a.cut((ell(0, 1.02, 1.12, 1.10, a0=196, a1=344, close=False), .15))
    a.line(ell(0, 1.02, 1.15, 1.13, a0=225, a1=280, close=False), .05, (255, 255, 255, 150))
    for s in (-1, 1):
        c = ell(s * 1.08, .98, .25, .36)
        a.solid(c, '#2b2f3a', .055)
        c2 = ell(s * 1.14, .98, .17, .26)
        a.body(c2, None, None, .04)
        a.fill(ell(s * 1.16, .90, .06, .09), (255, 255, 255, 170))

def hat_antlers(a):
    for s in (0, 1):
        for w, c in ((.20, INK), (.11, '#b9834f')):
            for d in ('M-.34,.16 C-.42,-.2 -.62,-.45 -.86,-.70', 'M-.46,-.20 C-.30,-.35 -.28,-.5 -.32,-.70', 'M-.62,-.42 C-.8,-.36 -.95,-.36 -1.12,-.44'):
                p = flatten(d)
                a.line(mirror(p) if s else p, w, c)
    a.solid(ell(0, .06, .15), '#ff4d5e', .045, None, ell(-.05, 0, .05))
    a.fill(move(ell(0, 0, .2, .09), -.24, .10, 25), '#4faf5d'); a.line(move(ell(0, 0, .2, .09), -.24, .10, 25), .04)
    a.fill(move(ell(0, 0, .2, .09), .24, .10, -25), '#4faf5d'); a.line(move(ell(0, 0, .2, .09), .24, .10, -25), .04)


# ---------------------------------------------------------------- HAIR: clip beside the fringe, unit = half head width

HAIR_BOX = (-.80, -.80, .80, .80)

def hair_sakura(a):
    sakura(a, 0, 0, .56, rot=-8)

def hair_sakura2(a):
    sakura(a, .20, .26, .38, rot=20, ink=.035)
    sakura(a, -.14, -.16, .52, rot=-12)
    for x, y, r in ((.55, -.30, 30), (-.58, .42, -40)):
        p = move(petal_sakura(.26), x, y, r)
        a.fill(p, '#ffffff', 'tint'); a.line(p, .03, (150, 45, 95, 255))

def hair_bow(a):
    l = flatten('M0,0 C-.25,-.5 -.72,-.52 -.74,-.2 C-.76,.12 -.74,.34 -.62,.36 C-.4,.36 -.2,.2 0,0 Z')
    t = flatten('M-.04,.04 L-.36,.66 L-.16,.58 L-.04,.72 L.06,.1 Z')
    for s in (t, mirror(t)):
        a.body(s, None, None, .045)
    for s in (l, mirror(l)):
        a.body(s, None, None, .05)
        for y in (-.10, .02, .14):
            p = [([(0, 0), (-.34 if s is l else .34, y - .06)], False)]
            a.line(p, .035, (30, 10, 60, 90))
    a.body(ell(0, .01, .15, .17), 'edge', None, .05)

def hair_star(a):
    s = star(0, 0, .60, .52)
    a.body(s, 'edge', None, .055)
    a.fill(ell(-.12, -.16, .10, .07, -35), (255, 255, 255, 220))

def hair_heart(a):
    s = heart(0, 0, .52, 10)
    a.body(s, 'edge', None, .055)
    a.fill(ell(-.24, -.20, .11, .07, -35), (255, 255, 255, 220))

def hair_butterfly(a):
    up = flatten('M0,-.02 C-.1,-.5 -.45,-.72 -.70,-.55 C-.82,-.3 -.5,.02 0,.04 Z')
    lo = flatten('M0,.04 C-.35,.0 -.62,.2 -.52,.46 C-.35,.62 -.08,.4 0,.1 Z')
    for s in (up, mirror(up), lo, mirror(lo)):
        a.body(s, None, None, .045)
        cx = sum(p[0] for p in s[0][0]) / len(s[0][0]); cy = sum(p[1] for p in s[0][0]) / len(s[0][0])
        a.fill(move(s, cx * .45, cy * .45, 0, .55), (255, 255, 255, 120))
    a.line('M0,-.16 L0,.34', .10)
    for x in (-1, 1):
        a.line(f'M0,-.16 Q{x*.05},-.34 {x*.18},-.42', .035)

def hair_snow(a):
    for w, layer, c in ((.17, 'top', (40, 70, 120, 255)),):
        for k in range(6):
            for d in ('M0,0 L0,-.62', 'M0,-.36 L-.17,-.54', 'M0,-.36 L.17,-.54'):
                a.line(move(flatten(d), 0, 0, 60 * k), w, c, layer)
    for k in range(6):
        for d in ('M0,0 L0,-.62', 'M0,-.36 L-.17,-.54', 'M0,-.36 L.17,-.54'):
            a.line(move(flatten(d), 0, 0, 60 * k), .085, (214, 242, 255, 255))

def hair_strawberry(a):
    s = 'M0,.62 C-.38,.42 -.58,.02 -.44,-.22 C-.3,-.42 .3,-.42 .44,-.22 C.58,.02 .38,.42 0,.62 Z'
    a.solid(s, '#ff4d6d', .055, 'M0,.62 C.1,.3 .3,0 .3,-.36 L.6,-.2 L.5,.3 Z', ell(-.24, -.06, .07, .13, 15))
    for x, y in ((-.18, .14), (.12, .06), (-.02, .34), (.22, .26), (-.02, -.12)):
        a.fill(ell(x, y, .028, .045), '#ffe08a')
    for k in range(5):
        leaf = move(flatten('M0,0 Q-.12,-.16 0,-.36 Q.12,-.16 0,0 Z'), 0, -.30, -90 + 45 * k)
        a.fill(leaf, '#4fbf5f'); a.line(leaf, .04)

def hair_sunflower(a):
    for ring, r, c in ((0, .60, '#ffb300'), (15, .54, '#ffd23f')):
        for k in range(12):
            p = move(flatten('M0,0 Q-.15,-.36 0,-.62 Q.15,-.36 0,0 Z'), 0, 0, ring + 30 * k, r / .62)
            a.fill(p, c); a.line(p, .025, (150, 90, 0, 255))
    a.solid(ell(0, 0, .25), '#6b3f1d', .04)
    for k in range(8):
        an = math.radians(45 * k)
        a.fill(ell(.13 * math.cos(an), .13 * math.sin(an), .025), '#a4713f')

def hair_note(a):
    a.line('M-.22,.36 L-.22,-.40 L.34,-.54 L.34,.22', .19)
    a.line('M-.22,-.26 L.34,-.40', .20)
    for x, y in ((-.34, .38), (.22, .24)):
        a.fill(ell(x, y, .24, .19, -18), INK)
    a.cut(('M-.22,.36 L-.22,-.40 L.34,-.54 L.34,.22', .10), ('M-.22,-.26 L.34,-.40', .11),
          *((ell(x, y, .19, .14, -18), None) for x, y in ((-.34, .38), (.22, .24))))

def hair_ribbonrose(a):
    for x, y, r in ((-.42, .30, -50), (.42, .30, 50)):
        leaf = move(flatten('M0,.0 Q-.2,-.2 0,-.46 Q.2,-.2 0,0 Z'), x * .5, y * .6, 180 + (-r))
        a.fill(leaf, '#4fbf5f'); a.line(leaf, .04)
    s = ell(0, -.04, .46)
    a.body(s, 'M-.5,.1 Q0,.6 .5,.1 L.5,.6 L-.5,.6 Z', None, .055)
    for d in ('M-.30,-.18 Q-.1,-.42 .16,-.28 Q.34,-.1 .14,.08 Q-.04,.18 -.12,.0 Q-.1,-.14 .04,-.12', 'M-.42,.06 Q-.2,.32 .12,.26', 'M.40,-.02 Q.36,.2 .16,.34'):
        a.line(d, .045, (110, 15, 50, 200))


# ---------------------------------------------------------------- FACE: origin between the eyes, unit = distance of the eyes

FACE_BOX = (-1.35, -.75, 1.35, .95)

def _glasses(a, lens, glass, frame=.085, bridge=True):
    for s in (lens, mirror(lens)):
        a.fill(s, glass)
    if bridge:
        a.line('M-.16,-.05 Q0,-.16 .16,-.05', frame + .05)
        a.line('M-.88,-.08 L-1.12,-.14', frame + .05); a.line('M.88,-.08 L1.12,-.14', frame + .05)
    ring = [(s, frame - .015) for s in (lens, mirror(lens))]
    for s in (lens, mirror(lens)):
        a.line(s, frame + .06)
    if bridge:
        ring += [(d, frame - .015) for d in ('M-.16,-.05 Q0,-.16 .16,-.05', 'M-.88,-.08 L-1.12,-.14', 'M.88,-.08 L1.12,-.14')]
    a.cut(*ring)
    for x in (-.5, .5):
        a.fill(move(flatten('M-.05,-.22 L.05,-.22 L-.10,.14 L-.18,.14 Z'), x - .08, 0), (255, 255, 255, 120))

def face_round(a):
    _glasses(a, ell(-.5, .02, .37), (190, 235, 255, 60))

def face_sun(a):
    lens = flatten('M-.92,-.24 Q-.5,-.34 -.12,-.22 Q-.08,.16 -.36,.28 Q-.72,.34 -.88,.08 Z')
    _glasses(a, lens, (24, 22, 40, 235))

def face_heart(a):
    _glasses(a, heart(-.5, .04, .42), (255, 110, 170, 110))

def face_star(a):
    _glasses(a, star(-.5, .02, .50, .58), (255, 220, 120, 120))

def face_blush(a):
    for x, r in ((-.80, -10), (.80, 10)):
        s = heart(x, .40, .17, r)
        a.body(s, None, None, .035)
        a.fill(ell(x - .06, .34, .035), (255, 255, 255, 220))

def face_whiskers(a):
    for s in (-1, 1):
        for y0, y1 in ((.30, .20), (.40, .40), (.50, .60)):
            a.line([([(s * .62, y0), (s * 1.10, y1)], False)], .045, (60, 40, 70, 235))
    a.fill('M-.07,.24 L.07,.24 L0,.33 Z', '#ff7fae'); a.line('M-.07,.24 L.07,.24 L0,.33 Z', .03)

def face_plaster(a):
    def m(s): return move(s, .74, .36, -24)
    s = m(flatten('M-.22,-.10 Q-.32,0 -.22,.10 L.22,.10 Q.32,0 .22,-.10 Z'))
    a.body(s, None, None, .04)
    a.fill(m(flatten('M-.09,-.10 L.09,-.10 L.09,.10 L-.09,.10 Z')), (255, 255, 255, 130))
    for x in (-.04, .04):
        for y in (-.04, .04):
            a.fill(m(ell(x, y, .014)), (120, 70, 50, 200))


# ---------------------------------------------------------------- NECK: origin = collar below the chin, unit = half shoulder width

NECK_BOX = (-1.7, -.6, 1.7, 2.6)

def neck_scarf(a):
    tail = 'M.30,.45 L.92,1.75 L.62,1.92 L.42,1.86 L.02,.62 Z'
    a.body(tail, 'M.62,1.92 L.42,1.86 L.02,.62 L.2,.55 Z', None, .07)
    for t in (.62, .80):
        x = .30 + .62 * t; y = .45 + 1.3 * t
        a.line([([(x - .30, y + .16), (x, y)], False)], .10, (255, 255, 255, 170))
    s = 'M-1.05,.02 Q-1.18,.42 -.80,.60 Q0,.92 .80,.60 Q1.18,.42 1.05,.02 Q.6,.34 0,.36 Q-.6,.34 -1.05,.02 Z'
    a.body(s, 'M-1.1,.36 Q-.8,.56 0,.72 Q.8,.56 1.1,.36 L.80,.62 Q0,.95 -.80,.62 Z', None, .07)
    a.line('M-.62,.30 L-.52,.66', .10, (255, 255, 255, 170)); a.line('M.62,.30 L.52,.66', .10, (255, 255, 255, 170))
    a.body(ell(.26, .56, .26, .22, 15), None, None, .07)

def neck_bowtie(a):
    l = flatten('M0,.50 L-.80,.12 Q-.92,.5 -.80,.92 Z')
    for s in (l, mirror(l)):
        a.body(s, None, None, .07)
        a.line([([(0, .5), (-.45 if s is l else .45, .40)], False)], .05, (30, 10, 60, 90))
        a.line([([(0, .52), (-.45 if s is l else .45, .64)], False)], .05, (30, 10, 60, 90))
    a.body(ell(0, .51, .20, .22), None, ell(-.05, .44, .07), .07)

def neck_bell(a):
    s = 'M-.74,.02 Q0,.42 .74,.02 L.76,.26 Q0,.68 -.76,.26 Z'
    a.body(s, None, None, .07)
    a.solid(ell(0, .72, .30), '#ffd23f', .07, ell(.10, .84, .26), ell(-.10, .62, .08))
    a.line('M-.26,.76 Q0,.88 .26,.76', .06, (130, 80, 0, 255)); a.fill(ell(0, .90, .055), INK)

def neck_medal(a):
    for s in (0, 1):
        d = flatten('M-.62,.06 L-.34,-.02 L.12,1.02 L-.12,1.10 Z')
        a.body(mirror(d) if s else d, None, None, .06)
    a.solid(ell(0, 1.38, .46), '#ffc93c', .07, ell(.12, 1.52, .42), None)
    a.line(ell(0, 1.38, .33), .05, (170, 110, 10, 255))
    a.fill(star(0, 1.38, .24, .5), '#fff6d0'); a.line(star(0, 1.38, .24, .5), .035, (170, 110, 10, 255))

def neck_lei(a):
    cols = ['#ff7fb8', '#ffffff', '#ffd166', '#b388ff', '#7ff5ec']
    n = 9
    for k in range(n):
        an = math.radians(172 - 164 * k / (n - 1))
        daisy(a, 1.02 * math.cos(an), .05 + 1.18 * math.sin(an), .34, cols[k % 5], '#fff0b0' if k % 5 != 1 else '#ffb300', 5, .045)


# ---------------------------------------------------------------- BACK: drawn behind Miku, origin = between the shoulder blades

BACK_BOX = (-3.6, -2.7, 3.6, 3.7)

def _pair(a, shape, **k):
    a.body(shape, **k); 
    kk = dict(k)
    for n in ('shade', 'light'):
        if kk.get(n): kk[n] = mirror(flatten(kk[n]) if isinstance(kk[n], str) else kk[n])
    a.body(mirror(shape), **kk)

def back_angel(a):
    s = flatten('M-.2,.1 C-.8,-1.0 -1.9,-2.1 -3.2,-2.1 C-3.45,-1.7 -3.3,-1.35 -3.05,-1.15 C-3.35,-1.0 -3.25,-.6 -2.9,-.45 C-3.1,-.2 -2.9,.15 -2.5,.2 C-2.6,.5 -2.2,.75 -1.85,.65 C-1.7,.95 -.9,.9 -.2,.6 Z')
    _pair(a, s, shade='M-.2,.1 C-1.2,-.3 -2.2,-.4 -2.9,-.45 C-3.1,-.2 -2.9,.15 -2.5,.2 C-2.6,.5 -2.2,.75 -1.85,.65 C-1.7,.95 -.9,.9 -.2,.6 Z', ink=.09)
    for d in ('M-3.05,-1.15 C-2.5,-1.05 -1.9,-.95 -1.4,-.6', 'M-2.9,-.45 C-2.4,-.42 -1.9,-.36 -1.3,-.12', 'M-2.5,.2 C-2.1,.18 -1.7,.14 -1.2,.22'):
        for p in (flatten(d), mirror(flatten(d))):
            a.line(p, .06, (90, 80, 130, 150))

def back_bat(a):
    s = flatten('M-.2,.1 C-.7,-.9 -1.4,-1.6 -2.2,-2.1 C-2.35,-1.75 -2.6,-1.6 -3.2,-1.6 C-3.3,-1.0 -3.3,-.3 -3.1,.4 C-2.8,.0 -2.4,-.1 -2.1,.05 C-2.0,.35 -1.95,.5 -1.9,.75 C-1.6,.35 -1.3,.25 -1.0,.4 C-.85,.6 -.6,.7 -.2,.6 Z')
    _pair(a, s, ink=.09)
    for d in ('M-2.2,-2.1 C-2.5,-1.2 -2.9,-.3 -3.1,.4', 'M-2.2,-2.1 C-2.2,-1.2 -2.1,-.2 -1.9,.75', 'M-2.2,-2.1 C-1.8,-1.2 -1.3,-.3 -1.0,.4'):
        for p in (flatten(d), mirror(flatten(d))):
            a.line(p, .07, (20, 5, 40, 150))

def back_butterfly(a):
    up = flatten('M-.1,.1 C-.7,-1.4 -1.9,-2.4 -3.1,-2.1 C-3.6,-1.3 -2.9,-.1 -.1,.3 Z')
    lo = flatten('M-.1,.2 C-1.6,.2 -2.8,.6 -2.7,1.6 C-2.3,2.5 -.9,2.1 -.1,.5 Z')
    for s in (lo, up):
        _pair(a, s, ink=.10)
        for q in (s, mirror(s)):
            cx = sum(p[0] for p in q[0][0]) / len(q[0][0]); cy = sum(p[1] for p in q[0][0]) / len(q[0][0])
            a.fill(move(q, cx * .42, cy * .42, 0, .58), (255, 255, 255, 105))
    for x, y, r in ((-2.75, -1.75, .17), (-2.95, -1.25, .13), (-2.35, 1.6, .15), (-1.9, 1.85, .11)):
        for s in (1, -1):
            a.fill(ell(s * x, y, r), (255, 255, 255, 220))

def back_fairy(a):
    for rot, l, w in ((-52, 3.3, .55), (-98, 2.8, .48), (-140, 2.1, .40)):
        s = move(flatten(f'M0,0 C{-w},{-l*.3} {-w*1.3},{-l*.9} 0,{-l} C{w*1.3},{-l*.9} {w},{-l*.3} 0,0 Z'), -.1, .25, rot)
        for q in (s, mirror(s)):
            a.fill(q, (255, 255, 255, 150), 'tint')
            a.line(q, .07, (70, 120, 150, 220))
            a.fill(move(q, 0, .1, 0, .6), (255, 255, 255, 90))

def back_cape(a):
    s = 'M-.72,-.12 C-1.2,.9 -1.9,2.1 -2.25,3.1 Q-1.7,3.45 -1.1,3.1 Q-.55,3.5 0,3.15 Q.55,3.5 1.1,3.1 Q1.7,3.45 2.25,3.1 C1.9,2.1 1.2,.9 .72,-.12 Q0,.15 -.72,-.12 Z'
    a.body(s, 'M-1.1,3.2 C-.8,2 -.5,1 -.3,0 L.3,0 C.5,1 .8,2 1.1,3.2 Z', None, .09)

def back_balloons(a):
    for x, y in ((2.15, -1.45), (2.95, -.55)):
        a.line(f'M.6,1.3 Q{x*.7},{y+1.7} {x},{y+.62}', .05, (235, 235, 245, 230))
    s = ell(2.95, -.55, .50, .60)
    a.solid(s, '#ffd166', .08, ell(3.1, -.35, .42, .5), ell(2.78, -.76, .10, .16, 20))
    s = ell(2.15, -1.45, .60, .72)
    a.body(s, ell(2.35, -1.22, .5, .62), ell(1.94, -1.72, .12, .20, 20), .08)
    for x, y in ((2.15, -.70), (2.95, .07)):
        a.solid(f'M{x-.10},{y+.12} L{x},{y-.02} L{x+.10},{y+.12} Z', '#ff9fc8', .04)


SLOTS = {
    # slot: (box, pixels per unit, items)
    'hat': (HAT_BOX, 168, ['crown', 'party', 'santa', 'witch', 'beanie', 'beret', 'flowers', 'cat', 'bunny', 'halo', 'tophat', 'phones', 'antlers']),
    'hair': (HAIR_BOX, 180, ['sakura', 'sakura2', 'ribbonrose', 'sunflower', 'bow', 'star', 'heart', 'butterfly', 'snow', 'strawberry', 'note']),
    'face': (FACE_BOX, 152, ['round', 'sun', 'heart', 'star', 'blush', 'whiskers', 'plaster']),
    'neck': (NECK_BOX, 92, ['scarf', 'bowtie', 'bell', 'medal', 'lei']),
    'back': (BACK_BOX, 104, ['angel', 'butterfly', 'fairy', 'bat', 'cape', 'balloons']),
}

def render(out):
    for slot, (box, ppu, items) in SLOTS.items():
        for name in items:
            a = Art(box, ppu)
            globals()[f'{slot}_{name}'](a)
            a.save(f'{slot}_{name}', out)

if __name__ == '__main__':
    render(sys.argv[1] if len(sys.argv) > 1 else OUT)

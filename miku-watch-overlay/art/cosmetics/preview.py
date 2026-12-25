"""Draws the items on every Miku sprite: python3 preview.py OUT.png style slot:item[,slot:item...] [more outfits...]"""
import math, os, re, sys, tempfile
from PIL import Image, ImageDraw
import art, sheet
HERE = os.path.dirname(os.path.abspath(__file__))
MAIN = os.path.join(HERE, '../../app/src/main')
KT = open(os.path.join(MAIN, 'java/com/cayadev/mikuwatch/CosmeticAnchors.kt')).read()
num = r'(-?\d*\.?\d+)f'
def table(style):
    part = KT.split(f'private val {style.upper()} = mapOf(')[1].split('\n    )')[0]
    return {m[0].lower(): [float(v) for v in m[1:]] for m in re.findall(r'Pose\.(\w+) to Anchor\(' + ', '.join([num] * 9) + r'\)', part)}
def scales(style):
    m = re.search(rf'STYLE_{style.upper()} to Scale\((.*?)\)', KT)[1]
    return {k: float(v) for k, v in re.findall(rf'(\w+) = {num}', m)}
COS = open(os.path.join(MAIN, 'java/com/cayadev/mikuwatch/Cosmetics.kt')).read()
const = lambda n: float(re.search(rf'val {n} = {num}', COS)[1])
CLIP, BACK_DOWN = (const('CLIP_X'), const('CLIP_Y')), const('BACK_DOWN')
OWN = {(s.lower(), i): '#' + (c or 'ffffff') for i, s, c in re.findall(
    r'CosmeticItem\("(\w+)", CosmeticSlot\.(\w+), [^)]*?(?:0xFF(\w{6})\.toInt\(\)|WHITE)?\)', COS)}
for sl, (box, _, items) in art.SLOTS.items():   # both files must agree
    kt = [float(v) for v in re.search(rf'{sl.upper()}\("{sl}", [^,]*, \w+, ' + ', '.join([num] * 4), COS).groups()]
    assert list(box) == kt and set(items) == {i for s, i in OWN if s == sl}, sl

def place(slot, a, sc):
    ex, ey = (a[0] + a[2]) / 2, (a[1] + a[3]) / 2
    ang = math.degrees(math.atan2(a[3] - a[1], a[2] - a[0]))
    c, s = math.cos(math.radians(ang)), math.sin(math.radians(ang))
    if slot == 'hat': return a[4], a[5], ang, sc['head']
    if slot == 'hair':
        x, y = CLIP[0] * sc['head'], CLIP[1] * sc['head']
        return a[4] + x * c - y * s, a[5] + x * s + y * c, ang, sc['clip']
    if slot == 'face': return ex, ey, ang, sc['eyes']
    if slot == 'neck': return a[6], a[7], a[8], sc['neck']
    d = BACK_DOWN * sc['back']; r = math.radians(a[8])
    return a[6] - d * math.sin(r), a[7] + d * math.cos(r), a[8], sc['back']

def draw(im, d, slot, name, a, sc, size, off):
    box, _, _ = art.SLOTS[slot]
    it = sheet.item(slot, name, OWN[slot, name])
    while it.width > 2 * (box[2] - box[0]) * place(slot, a, sc)[3] * size: it = it.resize((it.width // 2, it.height // 2), Image.BOX)
    x, y, ang, unit = place(slot, a, sc)
    k = unit * size
    w, h = (box[2] - box[0]) * k, (box[3] - box[1]) * k
    sx, sy = w / it.width, h / it.height
    if slot == 'face': sx *= math.hypot(a[2] - a[0], a[3] - a[1]) / unit   # narrower in profile
    r = math.radians(ang); co, si = math.cos(r), math.sin(r)
    ox, oy = x * size + off[0], y * size + off[1]
    # out -> in
    A = (co / sx, si / sx, (-(ox * co + oy * si)) / sx - box[0] * it.width / (box[2] - box[0]), -si / sy, co / sy, (ox * si - oy * co) / sy - box[1] * k / sy)
    im.alpha_composite(it.transform(im.size, Image.AFFINE, A, Image.BICUBIC))

def figure(style, pose, outfit, size=256):
    pad = round(size * .11); im = Image.new('RGBA', (size + 2 * pad,) * 2, (0, 0, 0, 0))
    t, sc = table(style), scales(style); a = t[pose]
    sp = Image.open(os.path.join(MAIN, f'res/drawable-nodpi/miku_{style}_{pose}.png')).convert('RGBA').resize((size, size))
    order = ['back', None, 'neck', 'face', 'hair', 'hat']
    for slot in order:
        if slot is None: im.alpha_composite(sp, (pad, pad))
        elif slot in outfit: draw(im, None, slot, outfit[slot], a, sc, size, (pad, pad))
    return im

if __name__ == '__main__':
    out, style, outfits = sys.argv[1], sys.argv[2], sys.argv[3:]
    d = tempfile.mkdtemp(); art.render(d); sheet.d = d
    poses = list(table(style)); size = 200
    if outfits == ['all']:   # every item once, on the standing pose
        outfits = [f'{sl}:{n}' for sl, (_, _, it) in art.SLOTS.items() for n in it]; poses = ['idle']
    cells = [(p, dict(x.split(':') for x in o.split(','))) for o in outfits for p in poses]
    C = 7; W = round(size * 1.22)
    sh = Image.new('RGBA', (C * W, math.ceil(len(cells) / C) * W), (120, 140, 155, 255)); dr = ImageDraw.Draw(sh)
    for k, (p, o) in enumerate(cells):
        sh.alpha_composite(figure(style, p, o, size).resize((W, W)), (k % C * W, k // C * W)); dr.text((k % C * W + 3, k // C * W + 2), p if len(poses) > 1 else ' '.join(o.values()), fill='black')
        dr.rectangle((k % C * W, k // C * W, k % C * W + W - 1, k // C * W + W - 1), outline=(90, 105, 118, 255))
    sh.save(out)

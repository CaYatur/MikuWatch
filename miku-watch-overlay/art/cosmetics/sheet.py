"""Contact sheet of all items: python3 sheet.py DIR_WITH_PNGS OUT.png"""
import os, sys
from PIL import Image, ImageChops, ImageDraw
import art
d = None
TINT = {'hat': '#ff6fae', 'hair': '#ff9ecb', 'face': '#ff6fae', 'neck': '#39c5bb', 'back': '#b9a5ff'}
def item(slot, name, tint):
    ims = []
    p = os.path.join(d, f'cos_{slot}_{name}_t.png')
    if os.path.exists(p):
        t = Image.open(p).convert('RGBA'); c = Image.new('RGBA', t.size, art.rgba(tint)[:3] + (255,))
        ims.append(ImageChops.multiply(t, c))
    p = os.path.join(d, f'cos_{slot}_{name}.png')
    if os.path.exists(p): ims.append(Image.open(p).convert('RGBA'))
    b = ims[0]
    for i in ims[1:]: b = Image.alpha_composite(b, i)
    return b
if __name__ == '__main__':
    d, out = sys.argv[1], sys.argv[2]
    al = [(s, n) for s, (_, _, it) in art.SLOTS.items() for n in it]
    C, W = 9, 170
    sh = Image.new('RGBA', (C * W, (len(al) + C - 1) // C * (W + 14)), (150, 170, 185, 255)); dr = ImageDraw.Draw(sh)
    for k, (s, n) in enumerate(al):
        im = item(s, n, TINT[s]); im.thumbnail((W - 6, W - 6), Image.LANCZOS)
        x, y = k % C * W, k // C * (W + 14)
        sh.alpha_composite(im, (x + (W - im.width) // 2, y + 12 + (W - im.height) // 2)); dr.text((x + 4, y + 1), f'{s} {n}', fill='black')
    sh.save(out)

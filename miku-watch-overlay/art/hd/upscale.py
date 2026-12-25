"""Makes the large versions of Miku's drawings (miku_*_hd.webp, 1024 px) from the 256 px ones.

    python3 upscale.py

Needs Python 3, Pillow and numpy. Smooth enlargement, then soft edges are gently narrowed and
sharpened, so lines stay lines when Miku fills a phone screen. The app loads them only above the
size where the small drawings would look soft. If hand-made 1024 px drawings turn up, put them in place of these.
"""
import glob, os
from concurrent.futures import ProcessPoolExecutor
import numpy as np
from PIL import Image

RES = os.path.join(os.path.dirname(os.path.abspath(__file__)), '../../app/src/main/res/drawable-nodpi')
N = 1024


def blur(a, s):
    r = max(1, int(3 * s + .5))
    k = np.exp(-.5 * (np.arange(-r, r + 1) / s) ** 2)
    k /= k.sum()
    for ax in (0, 1):
        p = [(0, 0)] * a.ndim
        p[ax] = (r, r)
        q = np.pad(a, p, mode='edge')
        a = sum(w * np.take(q, np.arange(i, i + a.shape[ax]), axis=ax) for i, w in enumerate(k))
    return a


def sample(a, y, x):
    h, w = a.shape[:2]
    y = np.clip(y, 0, h - 1.001); x = np.clip(x, 0, w - 1.001)
    y0 = y.astype(int); x0 = x.astype(int)
    fy = (y - y0)[..., None]; fx = (x - x0)[..., None]
    return (a[y0, x0] * (1 - fx) + a[y0, x0 + 1] * fx) * (1 - fy) + (a[y0 + 1, x0] * (1 - fx) + a[y0 + 1, x0 + 1] * fx) * fy


def upscale(im, passes=2, depth=.2):
    a = np.asarray(im.convert('RGBA')).astype(np.float64) / 255
    a = np.dstack([a[..., :3] * a[..., 3:], a[..., 3]])  # premultiplied: no dark or light fringes
    b = np.stack([np.asarray(Image.fromarray(a[..., c].astype(np.float32)).resize((N, N), Image.LANCZOS)) for c in range(4)], -1)
    b = np.clip(b, 0, 1)
    k = N / im.width
    yy, xx = np.mgrid[0:N, 0:N].astype(np.float64)
    for _ in range(passes):
        # every pixel moves a little away from the nearest edge
        g = blur(b[..., :3] @ [.3, .55, .15] + b[..., 3] * .6, k * .35)
        gy, gx = np.gradient(g)
        dy, dx = np.gradient(blur(np.hypot(gx, gy), k * .35))
        s = np.hypot(dx, dy)
        f = np.minimum(s / (np.percentile(s[s > 1e-6], 90) + 1e-9), 1) / (s + 1e-9) * depth * k / 4
        b = sample(b, yy - dy * f, xx - dx * f)
    b = np.clip(b + (b - blur(b, k * .3)) * .35, 0, 1)
    al = b[..., 3:]
    rgb = np.clip(b[..., :3] / np.maximum(al, 1e-3), 0, 1)
    return Image.fromarray((np.dstack([rgb, al]) * 255 + .5).astype(np.uint8), 'RGBA')


def make(path):
    upscale(Image.open(path)).save(path[:-4] + '_hd.webp', quality=80, alpha_quality=90, method=6)


if __name__ == '__main__':
    with ProcessPoolExecutor() as ex:
        list(ex.map(make, sorted(glob.glob(os.path.join(RES, 'miku_*.png')))))

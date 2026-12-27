"""Bake cloud materials in design units (4 texels/unit). Run from repo root with numpy, Pillow."""
from pathlib import Path

import numpy as np
from PIL import Image, ImageFilter

out = Path("app/src/main/res/drawable-nodpi")
rng = np.random.default_rng(71)


def grid(w, h):
    y, x = np.mgrid[:h * 4, :w * 4]
    return (x + .5) / 4 - w / 2, (y + .5) / 4 - h / 2


def grain(x):
    # Octaves of diffuse scattering at different depths.
    h, w = x.shape
    return sum(np.asarray(Image.fromarray(rng.normal(size=(h // n, w // n)).astype("f"))
                          .resize((w, h), Image.Resampling.BICUBIC)) * a
               for n, a in [(53, .55), (23, .31), (10, .19), (4, .1), (1, .06)])


def tint(amount, color):
    return amount[..., None] * color


def save(name, rgb, alpha, blur):
    rgba = np.dstack((rgb, alpha * 255)).clip(0, 255).round().astype('uint8')
    Image.fromarray(rgba).filter(ImageFilter.GaussianBlur(blur * 4)).save(out / f"cloud_{name}.png")


def union(a, b, k):
    return np.minimum(a, b) - np.maximum(k - abs(a - b), 0)**2 / (4 * k)


def shell(limb=False):
    x, y = grid(44, 60) if limb else grid(160, 160)
    noise = grain(x)
    if limb:
        d = (np.hypot(x, y * .71) - 17)
    else:
        d = (np.hypot(x, (y - 9) * 1.30) - 73)
        d = union(d, np.hypot(abs(x) - 34, y + 10) - 40, 10)
        d = union(d, np.hypot(x, y + 28) - 43, 6)
    ny, nx = np.gradient(d, .25)
    key = np.maximum(0, -.62 * nx - .78 * ny)
    depth = np.maximum(0, -d)
    rim = np.exp(-depth / (5 if limb else 7))
    rgb = tint(1 + .08 * noise, [46, 31, 108])
    rgb += tint(np.exp(-((y - (14 if limb else 46)) / 22)**2), [25, 21, 46])
    rgb += tint(rim, [59, 53, 64]) + tint(rim**5, [37, 32, 30])
    rgb += tint(key * rim**.75, [110, 97, 83])
    rgb += tint(np.exp(-((depth - 10) / 6)**2) * (1 + noise * .32), [9, 6, 22])
    if not limb:
        rgb += tint(np.exp(-((x + 47) / 26)**2 - ((y + 39) / 23)**2), [23, 16, 32])
    save("lobe" if limb else "shell", rgb, .99 * np.clip(.5 - d * 3, 0, 1), .46)


def light():
    x, y = grid(144, 144)
    mist = grain(x)
    u, v = x + 2.1 * grain(x), y + 2.3 * grain(x)
    rgb = np.zeros((*x.shape, 3))
    for cx, cy, w, h, color in [
        (-25, 0, 31, 33, [149, 42, 41]), (-14, -22, 20, 20, [81, 60, 9]),
        (-32, -9, 14, 13, [35, 53, 31]), (-14, 16, 28, 22, [52, 20, 31]),
        (7, -10, 24, 27, [54, 74, 33]), (31, -18, 16, 17, [4, 116, 69]),
        (28, 9, 23, 30, [26, 67, 76]), (18, 29, 10, 7, [16, 33, 33]),
        (40, 38, 10, 6, [31, 13, 26]), (-43, -20, 6, 6, [17, 29, 46]),
    ]:
        rgb += tint(np.exp(-((u - cx) / w)**2 - ((v - cy) / h)**2), color)
    rgb *= (1 + mist * .074)[..., None]
    alpha = np.minimum(1, rgb.max(axis=2) / 175) * np.clip((66 - np.hypot(x, y)) / 15, 0, 1)
    save("light", rgb / np.maximum(.01, alpha[..., None]) + [46, 31, 108], alpha, 1.45)


shell()
shell(True)
light()

"""Bloom, grade to the app palette, fade to obsidian, save webp. uv run --with pillow --with numpy python grade.py in.png out.webp [fade]"""
import sys, numpy as np
from PIL import Image, ImageFilter
src, dst = sys.argv[1:3]; fade = float(sys.argv[3]) if len(sys.argv) > 3 else 0
im = Image.open(src).convert("RGB"); a = np.asarray(im).astype(np.float32) / 255
w, h = im.size; hot = np.clip(a - .45, 0, 1) / .55
glow = sum(np.asarray(Image.fromarray((hot * 255).astype(np.uint8)).filter(ImageFilter.GaussianBlur(w * r))).astype(np.float32) / 255 * k
           for r, k in ((.004, .5), (.018, .7), (.06, .9)))
a = 1 - (1 - a) * (1 - np.clip(glow, 0, 1))
a += np.random.default_rng(1).normal(0, .008, (h, w, 1))
ob = np.array([10, 12, 14], np.float32) / 255
y = np.linspace(0, 1, h)[:, None, None]
if fade:
    t = np.clip((y - (1 - fade)) / fade, 0, 1); t = t * t * (3 - 2 * t); a = a * (1 - t) + ob * t
a = np.maximum(a, ob * .9)
Image.fromarray((np.clip(a, 0, 1) * 255).astype(np.uint8)).save(dst, quality=86, method=6)

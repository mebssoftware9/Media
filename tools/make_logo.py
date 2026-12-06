#!/usr/bin/env python3
"""
Paints the home screen's title: HOPSODY in Exo 2 Black Italic, chrome white
running into magenta, with a dark outline, a 3D edge, bevel light, a neon
ring orbiting it and a music note over it.

    python3 tools/make_logo.py

Writes app/src/main/res/drawable-nodpi/hopsody_title.webp (and a preview on
a dark ground to art/hopsody_title_preview.png). Drawn at twice the size,
then scaled down, so every edge is smooth.
"""
import math
import os

import numpy as np
from PIL import Image, ImageChops, ImageDraw, ImageFilter, ImageFont

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
FONT = os.path.join(ROOT, "app/src/main/res/font/exo2_black_italic.ttf")
NOTE_FONT = "/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf"
OUT = os.path.join(ROOT, "app/src/main/res/drawable-nodpi/hopsody_title.webp")
PREVIEW = os.path.join(ROOT, "art/hopsody_title_preview.png")

S = 2                      # drawn at twice the size
W, H = 1700 * S, 700 * S   # final size before trimming
TEXT = "HOPSODY"
SPLIT = 3                  # HOP | SODY


def hexc(h, a=255):
    h = h.lstrip("#")
    return (int(h[0:2], 16), int(h[2:4], 16), int(h[4:6], 16), a)


def ramp(stops, n):
    """An n x 4 array: colour stops (t, '#rrggbb') blended linearly."""
    t = np.linspace(0, 1, n)
    out = np.zeros((n, 4))
    for c in range(3):
        out[:, c] = np.interp(t, [s[0] for s in stops], [hexc(s[1])[c] for s in stops])
    out[:, 3] = 255
    return out


def layer(color_rgba, mask):
    img = Image.new("RGBA", mask.size, color_rgba[:3] + (0,))
    a = mask if color_rgba[3] == 255 else mask.point(lambda v: v * color_rgba[3] // 255)
    img.putalpha(a)
    return img


def fill_with(arr, mask):
    img = Image.fromarray(arr.astype(np.uint8), "RGBA")
    img.putalpha(ImageChops.multiply(img.getchannel("A"), mask))
    return img


def main():
    font = ImageFont.truetype(FONT, 250 * S)
    base = Image.new("L", (W, H), 0)
    d = ImageDraw.Draw(base)
    tw = d.textlength(TEXT, font=font)
    x0 = (W - tw) / 2 - 10 * S
    y0 = 190 * S
    d.text((x0, y0), TEXT, font=font, fill=255)
    split_x = x0 + d.textlength(TEXT[:SPLIT], font=font)
    box = base.getbbox()
    top, bottom = box[1], box[3]

    # 3D edge: the letters pushed down and right, darkest furthest back.
    depth = 18 * S
    ext = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    for k in range(depth, 0, -1):
        m = ImageChops.offset(base, int(k * 0.35), k)
        q = k / depth
        col = tuple(int(a + (b - a) * q) for a, b in zip((112, 40, 190), (24, 8, 62))) + (255,)
        ext.alpha_composite(layer(col, m))
    ext_mask = ext.getchannel("A")

    # Outline round the face and its edge.
    both = ImageChops.lighter(base, ext_mask)
    outline = both.filter(ImageFilter.MaxFilter(2 * 6 * S + 1))
    rim = outline.filter(ImageFilter.MaxFilter(2 * 3 * S + 1))

    # Glow: magenta under SODY, blue under HOP.
    glow_mask = rim.filter(ImageFilter.GaussianBlur(28 * S))
    xs = np.linspace(0, 1, W)
    gx = np.clip((np.arange(W) - (split_x - 200 * S)) / (400 * S), 0, 1)
    glow_arr = np.zeros((H, W, 4))
    for c, (a, b) in enumerate(zip(hexc("#3B82F6")[:3], hexc("#E040FB")[:3])):
        glow_arr[:, :, c] = a + (b - a) * gx[None, :]
    glow_arr[:, :, 3] = 255
    glow = fill_with(glow_arr, glow_mask.point(lambda v: min(255, int(v * 1.6))))

    # The face: chrome, white over HOP, running into magenta over SODY.
    n = H
    rows = np.arange(n)
    t = np.clip((rows - top) / max(1, bottom - top), 0, 1)
    chrome_w = ramp([(0, "#FFFFFF"), (0.42, "#F1ECFF"), (0.50, "#B7A8F0"), (0.53, "#8C7BD8"),
                     (0.60, "#E6DEFF"), (1, "#FFFFFF")], 256)
    chrome_p = ramp([(0, "#FFE6F8"), (0.40, "#FF8AE0"), (0.50, "#E040C8"), (0.53, "#A21CAF"),
                     (0.62, "#F472D0"), (0.85, "#D946EF"), (1, "#A855F7")], 256)
    ti = (t * 255).astype(int)
    face = np.zeros((H, W, 4))
    mix = np.clip((np.arange(W) - (split_x - 30 * S)) / (90 * S), 0, 1)[None, :, None]
    face = chrome_w[ti][:, None, :] * (1 - mix) + chrome_p[ti][:, None, :] * mix
    face_img = fill_with(face, base)

    # Bevel: light along the top edges, shade along the bottom ones.
    hi = ImageChops.subtract(base, ImageChops.offset(base, 0, 7 * S)).filter(ImageFilter.GaussianBlur(2 * S))
    lo = ImageChops.subtract(base, ImageChops.offset(base, 0, -6 * S)).filter(ImageFilter.GaussianBlur(2 * S))
    bevel_hi = layer((255, 255, 255, 230), hi)
    bevel_lo = layer((70, 20, 120, 170), lo)

    # The ring: an ellipse round the word, tilted, magenta to blue to cyan.
    cx, cy = W / 2, (top + bottom) / 2 + 18 * S
    rx, ry = tw / 2 + 70 * S, (bottom - top) / 2 + 62 * S
    ring_line = Image.new("L", (W, H), 0)
    rd = ImageDraw.Draw(ring_line)
    rd.ellipse([cx - rx, cy - ry, cx + rx, cy + ry], outline=255, width=9 * S)
    ring_line = ring_line.rotate(-6, resample=Image.BICUBIC, center=(cx, cy))
    ring_arr = np.zeros((H, W, 4))
    gr = ramp([(0, "#FF4FD8"), (0.45, "#A855F7"), (0.75, "#3B82F6"), (1, "#22D3EE")], W)
    ring_arr[:, :, :] = gr[None, :, :]
    # Behind the letters all the way round: it shows where it passes beyond them.
    ring_back_mask = ring_line
    ring_front_mask = Image.new("L", (W, H), 0)
    ring_glow_b = fill_with(ring_arr, ring_back_mask.filter(ImageFilter.GaussianBlur(14 * S)).point(lambda v: min(255, v * 2)))
    ring_back = fill_with(ring_arr, ring_back_mask)
    ring_glow_f = fill_with(ring_arr, ring_front_mask.filter(ImageFilter.GaussianBlur(14 * S)).point(lambda v: min(255, v * 2)))
    ring_front = fill_with(ring_arr, ring_front_mask)
    ring_core = layer((255, 255, 255, 200), ImageChops.multiply(ring_front_mask, ring_front_mask.filter(ImageFilter.MinFilter(5))))

    # The note over the word, pink to violet.
    nf = ImageFont.truetype(NOTE_FONT, 170 * S)
    note = Image.new("L", (W, H), 0)
    nx = x0 + d.textlength("HOP", font=font) * 0.30
    ImageDraw.Draw(note).text((nx, top - 215 * S), "\u266b", font=nf, fill=255)
    note = note.transform(note.size, Image.AFFINE, (1, 0.18, -0.18 * (top - 120 * S), 0, 1, 0), resample=Image.BICUBIC)
    nb = note.getbbox()
    note_arr = np.zeros((H, W, 4))
    nt = np.clip((np.arange(H) - nb[1]) / max(1, nb[3] - nb[1]), 0, 1)
    note_arr[:, :, :] = ramp([(0, "#FFC2F0"), (0.5, "#FF4FD8"), (1, "#8B5CF6")], 256)[(nt * 255).astype(int)][:, None, :]
    note_out = note.filter(ImageFilter.MaxFilter(2 * 4 * S + 1))
    note_glow = layer((224, 64, 251, 255), note_out.filter(ImageFilter.GaussianBlur(16 * S)))
    note_img = fill_with(note_arr, note)

    # Sparkles on two letters.
    spark = Image.new("L", (W, H), 0)
    sd = ImageDraw.Draw(spark)
    for (sx, sy, r) in [(x0 + 95 * S, top + 12 * S, 30 * S), (x0 + tw - 175 * S, top + 10 * S, 24 * S)]:
        sd.polygon([(sx, sy - r), (sx + r * 0.16, sy - r * 0.16), (sx + r, sy), (sx + r * 0.16, sy + r * 0.16),
                    (sx, sy + r), (sx - r * 0.16, sy + r * 0.16), (sx - r, sy), (sx - r * 0.16, sy - r * 0.16)], fill=255)
    spark_img = layer((255, 255, 255, 255), spark)
    spark_glow = layer((255, 255, 255, 255), spark.filter(ImageFilter.GaussianBlur(8 * S)))

    out = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    for im in (glow, ring_glow_b, ring_back, note_glow, note_img,
               layer(hexc("#E040FB", 255), rim.point(lambda v: v * 200 // 255)),
               layer(hexc("#120733"), outline), ext, face_img, bevel_lo, bevel_hi,
               ring_glow_f, ring_front, ring_core, spark_glow, spark_img):
        out.alpha_composite(im)

    out = out.crop(out.getbbox()).resize((out.getbbox()[2] // S - out.getbbox()[0] // S,
                                          out.getbbox()[3] // S - out.getbbox()[1] // S), Image.LANCZOS)
    os.makedirs(os.path.dirname(OUT), exist_ok=True)
    out.save(OUT, "WEBP", quality=92, method=6)
    bg = Image.new("RGBA", (out.width + 80, out.height + 80), (20, 10, 60, 255))
    bg.alpha_composite(out, (40, 40))
    os.makedirs(os.path.dirname(PREVIEW), exist_ok=True)
    bg.convert("RGB").save(PREVIEW)
    print(OUT, out.size, os.path.getsize(OUT), "bytes")


if __name__ == "__main__":
    main()

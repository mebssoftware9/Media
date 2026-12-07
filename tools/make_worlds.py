#!/usr/bin/env python3
"""
Hopsody's worlds, painted: the layers behind the hop.

    python3 tools/make_worlds.py [world ...]      (numpy, pillow)

Each world is four layers, painted at a phone's full width (1080) for a
1080 x 2400 screen whose horizon is at y = 780, and written as WebP to
app/src/main/assets/worlds/<id>/:

  sky.webp      opaque, y 0..1300: the night's colours, a nebula, stars, a moon,
                the horizon's glow
  far.webp      y 380..940: the world on the horizon (a neon skyline, crystal
                spires, mountains...), hazed into the glow
  sides.webp    y 180..1780: floating islands either side, lit from the
                horizon, glowing trees on top
  clouds.webp   y 860..2400: the sea of clouds the path crosses, lit from above

The game draws them with a little parallax and puts everything that moves on
top: the centrepiece (a turning record, a portal...), beams, notes, the path.
Seeded: the same numbers give the same picture. Previews of each world go to
art/worlds/<id>.png.
"""
import os
import sys

import numpy as np
from PIL import Image

OUT = "app/src/main/assets/worlds"
PREVIEW = "art/worlds"
W = 1080
HORIZON = 780
LAYERS = {"sky": (0, 1300), "far": (380, 940), "sides": (180, 1780), "clouds": (860, 2400)}


# ------------------------------------------------------------------ helpers
def hexc(h):
    h = h.lstrip("#")
    return np.array([int(h[i:i + 2], 16) / 255.0 for i in (0, 2, 4)], dtype=np.float32)


def smoothstep(e0, e1, x):
    t = np.clip((x - e0) / (e1 - e0), 0.0, 1.0)
    return t * t * (3 - 2 * t)


def box1(a, r, axis):
    if r < 1:
        return a
    n = a.shape[axis]
    c = np.cumsum(a, axis=axis, dtype=np.float64)
    pad = [(0, 0)] * a.ndim
    pad[axis] = (1, 0)
    c = np.pad(c, pad)
    idx_hi = np.clip(np.arange(n) + r + 1, 0, n)
    idx_lo = np.clip(np.arange(n) - r, 0, n)
    hi = np.take(c, idx_hi, axis=axis)
    lo = np.take(c, idx_lo, axis=axis)
    cnt = (idx_hi - idx_lo).astype(np.float64)
    shape = [1] * a.ndim
    shape[axis] = n
    return ((hi - lo) / cnt.reshape(shape)).astype(np.float32)


def blur(a, r):
    """About a Gaussian of radius r: three box blurs each way."""
    r = int(max(0, round(r / 1.7)))
    for _ in range(3):
        a = box1(a, r, 0)
        a = box1(a, r, 1)
    return a


def value_noise(h, w, cell, rng):
    gh, gw = h // cell + 3, w // cell + 3
    g = rng.random((gh, gw)).astype(np.float32)
    y = np.arange(h, dtype=np.float32) / cell
    x = np.arange(w, dtype=np.float32) / cell
    y0 = y.astype(int); x0 = x.astype(int)
    fy = y - y0; fx = x - x0
    fy = fy * fy * (3 - 2 * fy); fx = fx * fx * (3 - 2 * fx)
    a = g[y0][:, x0]; b = g[y0][:, x0 + 1]; c = g[y0 + 1][:, x0]; d = g[y0 + 1][:, x0 + 1]
    top = a + (b - a) * fx[None, :]
    bot = c + (d - c) * fx[None, :]
    return top + (bot - top) * fy[:, None]


def fbm(h, w, cell, octaves, rng, gain=0.5):
    out = np.zeros((h, w), np.float32)
    amp, tot = 1.0, 0.0
    for _ in range(octaves):
        out += value_noise(h, w, max(2, int(cell)), rng) * amp
        tot += amp
        amp *= gain
        cell /= 2
    return out / tot


def ramp(t, stops):
    """Colours along t (0..1): stops = [(pos, '#hex'), ...]."""
    pos = np.array([p for p, _ in stops], np.float32)
    cols = np.stack([hexc(c) for _, c in stops])
    t = np.clip(t, 0, 1)
    return np.stack([np.interp(t, pos, cols[:, k]) for k in range(3)], axis=-1).astype(np.float32)


def over(dst_rgb, dst_a, src_rgb, src_a):
    """Source over destination, premultiplied by hand."""
    sa = src_a[..., None]
    out_a = src_a + dst_a * (1 - src_a)
    num = src_rgb * sa + dst_rgb * dst_a[..., None] * (1 - sa)
    rgb = np.where(out_a[..., None] > 1e-5, num / np.maximum(out_a[..., None], 1e-5), 0)
    return rgb.astype(np.float32), out_a.astype(np.float32)


def add_glow(rgb, a, mask, color, radius, strength):
    """Light spilling from [mask]: added colour, and alpha where there was none."""
    g = blur(mask, radius) * strength
    rgb = rgb * a[..., None] + color[None, None, :] * g[..., None]
    a2 = np.clip(a + g * 0.85, 0, 1)
    rgb = np.where(a2[..., None] > 1e-5, rgb / np.maximum(a2[..., None], 1e-5), 0)
    return np.clip(rgb, 0, 1).astype(np.float32), a2.astype(np.float32)


def save(rgb, a, path, quality=86):
    os.makedirs(os.path.dirname(path), exist_ok=True)
    img = np.clip(rgb * 255 + 0.5, 0, 255).astype(np.uint8)
    if a is None:
        Image.fromarray(img, "RGB").save(path, "WEBP", quality=quality, method=6)
    else:
        al = np.clip(a * 255 + 0.5, 0, 255).astype(np.uint8)
        Image.fromarray(np.dstack([img, al]), "RGBA").save(path, "WEBP", quality=quality, method=6)
    print(f"  {path}  {os.path.getsize(path) // 1024} KB")


def grid(h, w):
    y, x = np.mgrid[0:h, 0:w].astype(np.float32)
    return y, x


# ---------------------------------------------------------------------- sky
def paint_sky(p, rng):
    y0, y1 = LAYERS["sky"]
    h = y1 - y0
    y, x = grid(h, W)
    hz = HORIZON - y0
    t = y / hz
    rgb = ramp(t, [(0.0, p["sky"][0]), (0.42, p["sky"][1]), (0.8, p["sky"][2]), (1.0, p["sky"][3])])
    below = np.clip((y - hz) / (h - hz), 0, 1)
    rgb = np.where((y > hz)[..., None], ramp(below, [(0, p["sky"][3]), (0.35, p["sky"][2]), (1, p["sky"][1])]), rgb)
    # The horizon's glow: a broad band and a bright core.
    d = (y - hz) / 70
    band = np.exp(-d * d) * 0.85 + np.exp(-((y - hz) / 260) ** 2) * 0.35
    rgb = rgb + hexc(p["glow"])[None, None, :] * band[..., None] * (0.55 + 0.45 * np.exp(-((x - W / 2) / 520) ** 2))[..., None]
    # A nebula: two colours of drifting cloud in the upper sky.
    n1 = fbm(h, W, 260, 6, rng)
    n2 = fbm(h, W, 180, 6, rng)
    upper = smoothstep(hz * 1.05, hz * 0.15, y)
    neb = smoothstep(0.48, 0.78, n1) * upper
    rgb = rgb + hexc(p["nebula"][0])[None, None, :] * (neb * 0.42)[..., None]
    neb2 = smoothstep(0.55, 0.8, n2) * upper * smoothstep(0.35, 0.6, n1)
    rgb = rgb + hexc(p["nebula"][1])[None, None, :] * (neb2 * 0.35)[..., None]
    # Stars: many small, a few bright with a cross of light.
    star = np.zeros((h, W), np.float32)
    count = 900
    sx = rng.integers(0, W, count); sy = (rng.random(count) ** 1.6 * hz * 1.02).astype(int)
    sb = rng.random(count) ** 3
    for i in range(count):
        if 0 <= sy[i] < h:
            star[sy[i], sx[i]] = max(star[sy[i], sx[i]], 0.35 + 0.65 * sb[i])
    stars = np.clip(star + blur(star, 2) * 2.2, 0, 1.4)
    for i in np.argsort(-sb)[:14]:
        cx, cy, s = sx[i], sy[i], 6 + 14 * sb[i]
        yy, xx = np.ogrid[max(0, cy - 40):min(h, cy + 41), max(0, cx - 40):min(W, cx + 41)]
        flare = np.exp(-np.abs(xx - cx) / s * 2.5) * np.exp(-((yy - cy) / 1.4) ** 2) + np.exp(-np.abs(yy - cy) / s * 2.5) * np.exp(-((xx - cx) / 1.4) ** 2)
        stars[max(0, cy - 40):min(h, cy + 41), max(0, cx - 40):min(W, cx + 41)] += flare * 0.8
    rgb = rgb + (hexc("#FFFFFF") * 0.7 + hexc(p["glow"]) * 0.3)[None, None, :] * (stars * smoothstep(hz * 1.02, hz * 0.6, y))[..., None]
    # The moon.
    if p.get("moon"):
        mx, my, mr = p["moon"]
        r = np.sqrt((x - mx) ** 2 + (y - my) ** 2)
        disc = smoothstep(mr + 1.2, mr - 1.2, r)
        crater = fbm(h, W, 26, 4, rng)
        shade = 0.78 + 0.22 * smoothstep(0.35, 0.7, crater) - 0.18 * np.clip(((x - mx) + (y - my)) / mr, -1, 1) * 0.5
        moon = ramp(shade, [(0, "#9C93C9"), (0.7, "#E9E4FF"), (1, "#FFFFFF")])
        glow = np.exp(-np.clip(r - mr, 0, None) / (mr * 0.9)) * (r > mr) * 0.6 + np.exp(-np.clip(r - mr, 0, None) / (mr * 3)) * 0.25
        rgb = rgb * (1 - disc[..., None]) + moon * disc[..., None] + hexc(p["moonglow"])[None, None, :] * glow[..., None]
    return np.clip(rgb, 0, 1)


# ----------------------------------------------------------------- clouds
def cloud_mass(h, w, puffs, rng, base_y=None, detail=0.22):
    """A field of soft puffs (cx, cy, r), with a solid base below base_y(x)."""
    f = np.zeros((h, w), np.float32)
    for cx, cy, r in puffs:
        x0, x1 = int(max(0, cx - 2.2 * r)), int(min(w, cx + 2.2 * r))
        y0, y1 = int(max(0, cy - 2.2 * r)), int(min(h, cy + 2.2 * r))
        if x1 <= x0 or y1 <= y0:
            continue
        yy, xx = np.ogrid[y0:y1, x0:x1]
        d2 = ((xx - cx) ** 2 + (yy - cy) ** 2) / (r * r)
        f[y0:y1, x0:x1] = np.maximum(f[y0:y1, x0:x1], np.exp(-d2 * 1.6))
    if base_y is not None:
        yy = np.arange(h, dtype=np.float32)[:, None]
        f = np.maximum(f, smoothstep(base_y[None, :] - 30, base_y[None, :] + 50, yy))
    f = f + (fbm(h, w, 90, 5, rng) - 0.5) * detail
    return f


def shade_clouds(f, p, light_y=-1.0, rim=1.0):
    """Lit from above and from the horizon's glow behind: shadowed below, bright rims."""
    mask = smoothstep(0.42, 0.58, f)
    hgt = blur(f, 14)
    gy = np.gradient(hgt, axis=0) * 40
    gx = np.gradient(hgt, axis=1) * 40
    lit = np.clip(0.55 - gy * light_y * 1.3 - gx * 0.25, 0, 1)
    depth = blur(mask, 40)                       # inside a mass: a little darker
    lit = np.clip(lit * (0.75 + 0.25 * (1 - depth)) + 0.12, 0, 1)
    rgb = ramp(lit, [(0, p["cloud"][0]), (0.45, p["cloud"][1]), (0.78, p["cloud"][2]), (1, p["cloud"][3])])
    edge = np.clip(mask * (1 - smoothstep(0.55, 0.9, blur(f, 3))) * 2.2, 0, 1) * smoothstep(0.4, 0.8, lit)
    rgb = rgb + hexc(p["glow"])[None, None, :] * (edge * 0.55 * rim)[..., None]
    return np.clip(rgb, 0, 1), mask


def puffs_layer(h, w, puffs, cols, glow, rng, tex=None, rim=0.5, haze=None):
    """Lobes painted back to front, each lit from above on its own: a cloud's
    or a crown's defined, overlapping puffs. puffs: (cx, cy, r) sorted far to near."""
    rgb = np.zeros((h, w, 3), np.float32)
    a = np.zeros((h, w), np.float32)
    if tex is None:
        tex = fbm(h, w, 60, 4, rng)
    for cx, cy, r in puffs:
        x0, x1 = int(max(0, cx - r - 3)), int(min(w, cx + r + 3))
        y0, y1 = int(max(0, cy - r - 3)), int(min(h, cy + r * 1.6 + 3))
        if x1 <= x0 or y1 <= y0:
            continue
        yy, xx = np.ogrid[y0:y1, x0:x1]
        dx = (xx - cx) / r
        dy = (yy - cy) / r
        # Round on top, flattened and fuller below: a lobe, not a ball.
        dd = np.sqrt(dx * dx + np.where(dy > 0, dy * 0.62, dy) ** 2)
        t = tex[y0:y1, x0:x1]
        edge = 1 + (t - 0.5) * 0.18
        m = smoothstep(edge, edge - 0.06, dd)
        lit = np.clip(0.78 - dy * 0.55 - dx * 0.12 - dd * 0.18 + (t - 0.5) * 0.25, 0, 1)
        c = ramp(lit, [(0, cols[0]), (0.42, cols[1]), (0.75, cols[2]), (1, cols[3])])
        top_rim = smoothstep(0.80, 0.97, dd) * (dy < 0.15) * m
        c = c + hexc(glow)[None, None, :] * (top_rim * rim)[..., None]
        if haze is not None:
            c = c * (1 - haze[1]) + hexc(haze[0])[None, None, :] * haze[1]
        rgb[y0:y1, x0:x1], a[y0:y1, x0:x1] = over(rgb[y0:y1, x0:x1], a[y0:y1, x0:x1], np.clip(c, 0, 1), m)
    return rgb, a


def cloud_row(h, w, by, rmin, rmax, p, rng, haze, valley=0.7):
    """One bank of the cloud sea, painted in its own band of rows [top, bottom):
    a cumulus skyline of merged lobes, filled below, lit from the top edge
    down, the lobes' upper arcs catching light inside it (the cauliflower),
    and a rim of the horizon's glow. Returns (top, colour, alpha)."""
    top = int(max(0, by - rmax * 2.6))
    bot = int(min(h, by + rmax * 4.5))
    bh = bot - top
    yy = np.arange(top, bot, dtype=np.float32)[:, None]
    xx = np.arange(w, dtype=np.float32)[None, :]
    d = np.broadcast_to((by + rmax * 0.5) - yy, (bh, w)).copy()
    scallop = np.zeros((bh, w), np.float32)
    tex = fbm(bh, w, max(6, int(rmax * 0.45)), 4, rng)
    x = -rmax * rng.random()
    lobes = []
    while x < w + rmax:
        r = rmin + (rmax - rmin) * rng.random() ** 1.3
        mid = np.exp(-((x - w / 2) / 250) ** 2)
        cy = by + rng.normal(0, r * 0.25) + mid * rmax * valley
        lobes.append((x, cy, r))
        if rng.random() < 0.4:   # a tower on top
            lobes.append((x + rng.normal(0, r * 0.3), cy - r * (0.55 + 0.35 * rng.random()), r * (0.5 + 0.25 * rng.random())))
        x += r * (0.7 + 0.5 * rng.random())
    for cx, cy, r in lobes:
        x0, x1 = int(max(0, cx - r - 2)), int(min(w, cx + r + 2))
        y0, y1 = int(max(top, cy - r - 2)), int(min(bot, cy + r + 2))
        if x1 <= x0 or y1 <= y0:
            continue
        sl = (slice(y0 - top, y1 - top), slice(x0, x1))
        q = np.sqrt((xx[:, x0:x1] - cx) ** 2 + (yy[y0 - top:y1 - top] - cy) ** 2)
        d[sl] = np.minimum(d[sl], q - r)
        qq = q / r + (tex[sl] - 0.5) * 0.25
        upper = smoothstep(0.15, -0.6, (yy[y0 - top:y1 - top] - cy) / r)
        sc = smoothstep(0.5, 0.97, qq) * smoothstep(1.02, 0.95, qq) * upper
        scallop[sl] = np.maximum(scallop[sl], sc)
    d = d + (tex - 0.5) * rmax * 0.16
    soft = 1.0 + 4 * haze
    a = smoothstep(soft, -soft, d)
    e = np.maximum(0, -d)
    lit = np.exp(-e / (rmax * 0.6))
    big = fbm(bh, w, max(12, int(rmax * 0.9)), 3, rng)
    shade = np.clip(0.10 + 0.6 * lit + 0.25 * scallop * (1 - 0.4 * lit) + 0.3 * (big - 0.5), 0, 1)
    cols = p["cloud"]
    c = ramp(shade, [(0, cols[0]), (0.36, cols[1]), (0.72, cols[2]), (1, cols[3])])
    # The glow from the horizon behind, on the tops; more on far banks.
    gy = np.gradient(d, axis=0)
    up = np.clip(-gy * 1.5, 0, 1)
    rim = smoothstep(-0.16 * rmax, -0.5, d) * up * a
    c = c + hexc(p["glow"])[None, None, :] * (rim * (0.5 + 0.4 * haze))[..., None]
    c = c * (1 - haze) + (hexc(p["sky"][3]) * 0.75 + hexc(p["glow"]) * 0.25)[None, None, :] * haze
    return top, np.clip(c, 0, 1), a


def paint_clouds(p, rng):
    y0, y1 = LAYERS["clouds"]
    h = y1 - y0
    # Banks from the horizon down, each a little bigger and lower than the
    # last as perspective has it: far ones low and hazed into the glow.
    rows = []
    by = 18.0
    while by < h + 40:
        rmax = 0.15 * (by + 90)
        rows.append((by, rmax * 0.45, rmax))
        by += rmax * (0.95 + 0.25 * rng.random())
    rgb = np.zeros((h, W, 3), np.float32)
    a = np.zeros((h, W), np.float32)
    for i, (by, rmin, rmax) in enumerate(rows):
        haze = 0.65 * max(0.0, 1 - by / 900) ** 1.5
        top, c, m = cloud_row(h, W, by, rmin, rmax, p, rng, haze)
        bot = top + m.shape[0]
        rgb[top:bot], a[top:bot] = over(rgb[top:bot], a[top:bot], c, m)
        if bot < h:
            # Below its band, the bank's body goes on: its deepest shade, until a nearer bank covers it.
            rgb[bot:], a[bot:] = over(rgb[bot:], a[bot:], np.broadcast_to(c[-1:], (h - bot, W, 3)), np.ones((h - bot, W), np.float32))
    yy = np.arange(h, dtype=np.float32)[:, None]
    a = a * smoothstep(0, 50, yy)
    return rgb, a


# ---------------------------------------------------------------- islands
def island(h, w, cx, top, width, depth, p, rng, facing):
    """A floating island: grassy top, a jagged rock underside, rim-lit on its [facing] side, glowing trees."""
    yy, xx = grid(h, w)
    u = (xx - cx) / (width / 2)
    inside = np.abs(u) < 1
    n1 = value_noise(1, w, 18, rng)[0]
    n2 = value_noise(1, w, 7, rng)[0]
    topy = top - 10 * (1 - u ** 2) + (n1[None, :] - 0.5) * 8
    prof = np.clip(1 - np.abs(u) ** 1.5, 0, 1) ** 0.85
    boty = top + depth * prof * (0.7 + 0.3 * n1[None, :] + 0.25 * (n2[None, :] - 0.5))
    mask = inside * smoothstep(topy - 1.5, topy + 1.5, yy) * smoothstep(boty + 1.5, boty - 1.5, yy)
    # Rock: streaked, lighter near the top, dark at the tip, rim light on one side.
    streak = fbm(h, w, 40, 4, rng)
    streak = 0.65 * streak + 0.35 * value_noise(h, w, 9, rng)
    v = np.clip((yy - top) / max(1, depth), 0, 1)
    shade = 0.62 - 0.45 * v + (streak - 0.5) * 0.5
    side = np.clip(facing * u, 0, 1)
    shade = shade + 0.45 * side ** 2.5 * (1 - v * 0.5)
    rgb = ramp(shade, [(0, p["rock"][0]), (0.5, p["rock"][1]), (1, p["rock"][2])])
    rgb = rgb + hexc(p["glow"])[None, None, :] * (side ** 4 * 0.35)[..., None]
    # The grass on top, catching the light.
    grass = smoothstep(topy - 1, topy + 1, yy) * smoothstep(topy + 16, topy + 8, yy) * inside
    rgb = rgb * (1 - grass[..., None]) + ramp(1 - (yy - topy) / 16, [(0, p["grass"][0]), (1, p["grass"][1])]) * grass[..., None]
    a = mask
    # Trees: a trunk, a big crown of glowing lobes.
    ntrees = max(1, int(width / 120))
    crowns = []
    trunks = np.zeros((h, w), np.float32)
    for k in range(ntrees):
        tx = cx + (k - (ntrees - 1) / 2) * width / (ntrees + 0.4) + rng.normal(0, 10)
        ux = (tx - cx) / (width / 2)
        if abs(ux) > 0.92:
            continue
        base = top - 10 * (1 - ux ** 2)
        th = (70 + 60 * rng.random()) * (width / 300) ** 0.6
        trunks = np.maximum(trunks, ((np.abs(xx - tx - (base - yy) * 0.05) < 2.2 + (yy - base + th) / th * 2.5) & (yy < base + 4) & (yy > base - th * 0.8)).astype(np.float32))
        cr = th * 0.5
        for _ in range(11):
            ang = rng.random() * np.pi
            rr = cr * (0.35 + 0.35 * rng.random())
            crowns.append((tx + np.cos(ang) * cr * 0.75 * rng.random() * 1.4, base - th - np.sin(ang) * cr * 0.5 + cr * 0.25, rr))
    rgb, a = over(rgb, a, np.broadcast_to(hexc(p["rock"][0]), (h, w, 3)).copy(), trunks)
    if crowns:
        crowns.sort(key=lambda q: q[1])
        c, m = puffs_layer(h, w, crowns, [p["leaf"][0], p["leaf"][1], p["leaf"][2], p["leaf"][2]], p["leaf"][2], rng, rim=0.6)
        rgb, a = over(rgb, a, c, m)
        rgb, a = add_glow(rgb, a, m, hexc(p["leaf"][1]), 30, 0.7)
    return rgb, a


def paint_sides(p, rng):
    y0, y1 = LAYERS["sides"]
    h = y1 - y0
    rgb = np.zeros((h, W, 3), np.float32)
    a = np.zeros((h, W), np.float32)
    # Left and right: one big near island, smaller ones behind and below.
    spots = [(150, 170, 170, 190, 1), (W - 150, 240, 180, 200, -1),
             (-10, 520, 400, 460, 1), (W + 10, 600, 420, 480, -1),
             (30, 1160, 260, 280, 1), (W - 20, 1260, 280, 300, -1)]
    for cx, top, width, depth, facing in spots:
        far = width < 200
        r2, a2 = island(h, W, cx, top, width, depth, p, rng, facing)
        if far:                                    # hazed into the sky
            r2 = r2 * 0.7 + hexc(p["sky"][2])[None, None, :] * 0.3
        rgb, a = over(rgb, a, r2, a2)
    return rgb, a


# -------------------------------------------------------------- horizons
def paint_skyline(p, rng):
    y0, y1 = LAYERS["far"]
    h = y1 - y0
    base = HORIZON - y0 + 40
    rgb = np.zeros((h, W, 3), np.float32)
    a = np.zeros((h, W), np.float32)
    yy, xx = grid(h, W)
    for row, (hmin, hmax, haze, gap) in enumerate([(60, 220, 0.55, 6), (90, 330, 0.25, 10)]):
        x = -20
        layer = np.zeros((h, W), np.float32)
        col = np.zeros((h, W, 3), np.float32)
        lights = np.zeros((h, W), np.float32)
        neon = np.zeros((h, W), np.float32)
        while x < W + 20:
            bw = int(rng.integers(26, 70))
            centre = np.exp(-((x - W / 2) / 300) ** 2)
            # Leave the middle low for the centrepiece behind.
            tall = hmin + (hmax - hmin) * rng.random() ** 1.3 * (1 - 0.75 * centre)
            top = base - tall
            m = (xx >= x) & (xx < x + bw) & (yy >= top) & (yy <= base + 20)
            if rng.random() < 0.3:                       # a spire
                sx = x + bw / 2
                m |= (np.abs(xx - sx) < 2) & (yy >= top - 40 - 60 * rng.random()) & (yy < top)
            layer = np.maximum(layer, m.astype(np.float32))
            # Lit windows.
            win = m & ((xx - x) % 7 < 3) & ((yy - top) % 10 < 4) & (yy > top + 6)
            on = rng.random((h, W)) < 0.22
            lights = np.maximum(lights, (win & on).astype(np.float32))
            if rng.random() < 0.25:                      # a neon strip down its edge
                ex = x + (2 if rng.random() < 0.5 else bw - 3)
                neon = np.maximum(neon, ((np.abs(xx - ex) < 1.5) & (yy >= top + 4) & (yy <= base)).astype(np.float32))
            x += bw + int(rng.integers(0, gap))
        v = np.clip((base - yy) / 330, 0, 1)
        col = ramp(v, [(0, p["city"][1]), (1, p["city"][0])])
        fog = smoothstep(base - 180, base + 10, yy) * 0.7 + haze
        col = col * (1 - fog[..., None]) + hexc(p["sky"][3])[None, None, :] * fog[..., None]
        lc = np.where((rng.random((h, W)) < 0.5)[..., None], hexc(p["windows"][0]), hexc(p["windows"][1]))
        col = col * (1 - lights[..., None] * 0.9) + lc * (lights * 0.9)[..., None]
        col = col + hexc(p["neon"])[None, None, :] * neon[..., None]
        rgb, a = over(rgb, a, col, layer)
        rgb, a = add_glow(rgb, a, neon, hexc(p["neon"]), 10, 0.8)
        rgb, a = add_glow(rgb, a, lights * layer, hexc(p["windows"][0]), 4, 0.35)
    a = a * smoothstep(base + 40, base - 10, yy)
    return rgb, a


def paint_spires(p, rng, kind="crystal"):
    """Crystal spires, mountains, ruins or dunes on the horizon, hazed into the glow."""
    y0, y1 = LAYERS["far"]
    h = y1 - y0
    base = HORIZON - y0 + 30
    yy, xx = grid(h, W)
    rgb = np.zeros((h, W, 3), np.float32)
    a = np.zeros((h, W), np.float32)
    for row, haze in enumerate([0.6, 0.3]):
        m = np.zeros((h, W), np.float32)
        facet = np.zeros((h, W), np.float32)
        x = -40
        while x < W + 40:
            centre = np.exp(-((x - W / 2) / 280) ** 2)
            ht = (90 + 260 * rng.random() ** 1.2) * (1 - 0.7 * centre) * (0.7 if row == 0 else 1)
            wd = (40 + 70 * rng.random()) if kind == "crystal" else (140 + 160 * rng.random())
            if kind == "dune":
                ht *= 0.55
                wd = 320 + 280 * rng.random()
            lean = rng.normal(0, 0.12) if kind == "crystal" else 0
            u = (xx - x) / (wd / 2)
            top = base - ht
            prof = base - ht * np.clip(1 - np.abs(u + lean * (base - yy) / max(1, ht)), 0, 1) ** (1.0 if kind == "crystal" else 0.75)
            if kind == "ruin":
                prof = np.where(np.abs(u) < 0.7, base - ht * (0.6 + 0.4 * (np.floor((u + 1) * 3) % 2)), base)
            if kind == "dune":
                # A dune: a smooth swell, steeper on its shaded side.
                prof = base - ht * np.clip(1 - np.where(u < 0, u * 0.8, u * 1.25) ** 2, 0, 1) ** 1.6
            piece = ((yy >= prof) & (yy <= base + 20) & (np.abs(u) < 1.2)).astype(np.float32)
            m = np.maximum(m, piece)
            facet = np.where(piece > 0, np.where(u < 0, 1.0, 0.45), facet)
            x += wd * (0.5 + 0.6 * rng.random())
        v = np.clip((base - yy) / 360, 0, 1)
        col = ramp(v * 0.6 + facet * 0.4, [(0, p["city"][1]), (1, p["city"][0])])
        if kind == "crystal":
            col = col + hexc(p["neon"])[None, None, :] * (facet * v * 0.5)[..., None]
        fog = smoothstep(base - 200, base + 10, yy) * 0.7 + haze
        col = col * (1 - fog[..., None]) + hexc(p["sky"][3])[None, None, :] * fog[..., None]
        rgb, a = over(rgb, a, col, m)
    edge = np.clip(np.abs(np.gradient(blur(a, 1), axis=1)) * 3, 0, 1)
    rgb, a = add_glow(rgb, a, edge * a, hexc(p["neon"]), 6, 0.6)
    a = a * smoothstep(base + 40, base - 10, yy)
    return rgb, a


# ----------------------------------------------------------------- worlds
WORLDS = {
    "deep-impact": dict(
        seed=101, far="skyline",
        sky=["#070A2E", "#1B1E78", "#5B33D6", "#C25AE6"], glow="#FF7AD6", nebula=["#3E5BFF", "#D946EF"],
        moon=(800, 170, 62), moonglow="#9AA8FF",
        cloud=["#1C2275", "#4F46E5", "#A78BFA", "#FFD9F7"],
        rock=["#120B30", "#2D2167", "#5A48B0"], grass=["#1E1B5A", "#5B7BFF"], leaf=["#5B21B6", "#A855F7", "#E9B6FF"],
        city=["#0E1450", "#2B2A8F"], windows=["#7DD3FC", "#F0ABFC"], neon="#22D3EE"),
    "void": dict(
        seed=202, far="crystal",
        sky=["#0B0420", "#33106A", "#8B2BD9", "#E05AE8"], glow="#FF8AE6", nebula=["#C026D3", "#6366F1"],
        moon=(260, 210, 48), moonglow="#E7A6FF",
        cloud=["#2B0F55", "#6D28D9", "#C084FC", "#FBE3FF"],
        rock=["#13072B", "#341466", "#6B3FB8"], grass=["#2A0E4F", "#A855F7"], leaf=["#86198F", "#E879F9", "#FFD6FF"],
        city=["#1A0846", "#4C1D95"], windows=["#F0ABFC", "#A5B4FC"], neon="#F0ABFC"),
    "overload": dict(
        seed=303, far="ruin",
        sky=["#12060E", "#4A1236", "#C2410C", "#FF9A3D"], glow="#FFD36B", nebula=["#F97316", "#DB2777"],
        moon=None, moonglow="#FFD36B",
        cloud=["#3B0F2A", "#9A3412", "#FB923C", "#FFE7C2"],
        rock=["#1A0710", "#3F1426", "#8A3A2A"], grass=["#3B1220", "#F59E0B"], leaf=["#B45309", "#F59E0B", "#FFE2A8"],
        city=["#2A0A1E", "#5E1A2E"], windows=["#FDE68A", "#FB923C"], neon="#FBBF24"),
    "frostline": dict(
        seed=404, far="mountain",
        sky=["#020A20", "#0B2E66", "#1F8FD1", "#7FE6F5"], glow="#C9FBFF", nebula=["#22D3EE", "#818CF8"],
        moon=(780, 200, 56), moonglow="#C9FBFF",
        cloud=["#0B2350", "#2563EB", "#7DD3FC", "#F0FDFF"],
        rock=["#06142E", "#173A6B", "#4F8CC9"], grass=["#0E2A4F", "#A5F3FC"], leaf=["#0E7490", "#22D3EE", "#E0FFFF"],
        city=["#0A1F45", "#1E4C8A"], windows=["#A5F3FC", "#E0E7FF"], neon="#67E8F9"),
    "aftershock": dict(
        seed=505, far="ruin",
        sky=["#100208", "#4A0820", "#C81E4A", "#FF6A5C"], glow="#FFB38A", nebula=["#E11D48", "#9333EA"],
        moon=(300, 180, 54), moonglow="#FF9FB0",
        cloud=["#3A0A22", "#9F1239", "#FB7185", "#FFE1E6"],
        rock=["#16040C", "#3D0E22", "#86283F"], grass=["#3A0A1E", "#FB7185"], leaf=["#9F1239", "#F43F5E", "#FFD1DA"],
        city=["#2A0614", "#5A1028"], windows=["#FDA4AF", "#FDE68A"], neon="#FB7185"),
    "mirage": dict(
        seed=606, far="dune",
        sky=["#1C0716", "#5A1240", "#E0457B", "#FFB36B"], glow="#FFD08A", nebula=["#FF5FA2", "#FFB547"],
        moon=None, moonglow="#FFD08A",
        cloud=["#4A0F33", "#B83A6E", "#FF9DB5", "#FFE9D6"],
        rock=["#1F0818", "#4E1838", "#A8486A"], grass=["#4A1430", "#FFB547"], leaf=["#C2416E", "#FF7AA8", "#FFE0B8"],
        city=["#3A0E2A", "#8A2C52"], windows=["#FFD08A", "#FF9DB5"], neon="#FFB547"),
    "reactor": dict(
        seed=707, far="skyline",
        sky=["#010A06", "#06301C", "#0F7A4E", "#4BFFB0"], glow="#9DFFC9", nebula=["#22D3EE", "#39FF88"],
        moon=(250, 190, 44), moonglow="#9DFFC9",
        cloud=["#06281A", "#0E6B48", "#5EEAD4", "#E6FFF4"],
        rock=["#03120B", "#0B3322", "#1F7A55"], grass=["#08301E", "#39FF88"], leaf=["#047857", "#34D399", "#D1FAE5"],
        city=["#041F14", "#0C4A33"], windows=["#39FF88", "#67E8F9"], neon="#39FF88"),
    "eclipse": dict(
        seed=808, far="mountain",
        sky=["#020208", "#0A0C22", "#2A2448", "#C99A4A"], glow="#FFD27A", nebula=["#3B3F8F", "#B8862E"],
        moon=None, moonglow="#FFE3A3",
        cloud=["#0B0C1E", "#2B2950", "#8C7A5A", "#FFF1D0"],
        rock=["#04040C", "#141532", "#3D3A66"], grass=["#101030", "#FFD27A"], leaf=["#6B5A2E", "#E0B75A", "#FFF3D1"],
        city=["#06061A", "#1A1A3D"], windows=["#FFE3A3", "#FFFFFF"], neon="#FFD27A"),
    # Level 09: a turquoise sea of swell under a magenta moon, blossoms on the islands.
    "riptide": dict(
        seed=909, far="dune",
        sky=["#020E16", "#053845", "#0E8C8C", "#FF5FB0"], glow="#FF9FD0", nebula=["#14B8A6", "#EC4899"],
        moon=None, moonglow="#FF9FD0",
        cloud=["#04232E", "#0F766E", "#5EEAD4", "#F0FFFB"],
        rock=["#03131A", "#0B3B45", "#1F7A80"], grass=["#073A3F", "#2DD4BF"], leaf=["#BE185D", "#F472B6", "#FFE4F1"],
        city=["#052430", "#0E4B5A"], windows=["#5EEAD4", "#F9A8D4"], neon="#2DD4BF"),
    # Level 10: chrome towers at golden hour, a dusk going from violet to gold.
    "skyline": dict(
        seed=1010, far="skyline",
        sky=["#0E0A24", "#3A1D5C", "#E0613A", "#FFB347"], glow="#FFC46B", nebula=["#FF7A3D", "#7C9CFF"],
        moon=None, moonglow="#FFC46B",
        cloud=["#2A1640", "#8A3C5C", "#FF9E6B", "#FFF0D8"],
        rock=["#0F0A1E", "#2B2045", "#6B5A8A"], grass=["#22183F", "#FFB347"], leaf=["#6D7FD8", "#C7D2FE", "#FFF1E0"],
        city=["#1A1238", "#3B2E6B"], windows=["#FFD58A", "#C7D2FE"], neon="#FFB347"),
    # Level 11: a mountain pass at night, red tail-lights and violet neon.
    "redline": dict(
        seed=1111, far="mountain",
        sky=["#06020A", "#2A0614", "#8A0F2A", "#FF2E4D"], glow="#FF6B7F", nebula=["#B14DFF", "#FF1F3D"],
        moon=None, moonglow="#FF9FB0",
        cloud=["#1A0610", "#5A0F24", "#C81E3A", "#FFD6DC"],
        rock=["#08030A", "#1E0A16", "#4A1A2E"], grass=["#1A0812", "#FF2E4D"], leaf=["#7E22CE", "#C084FC", "#FFE1F0"],
        city=["#14040C", "#3A0A1C"], windows=["#FF5A6E", "#C084FC"], neon="#FF2E4D"),
}


def paint(world_id):
    p = WORLDS[world_id]
    rng = np.random.default_rng(p["seed"])
    print(world_id)
    sky = paint_sky(p, rng)
    if p["far"] == "skyline":
        far = paint_skyline(p, rng)
    else:
        far = paint_spires(p, rng, p["far"] if p["far"] in ("crystal", "ruin", "dune") else "mountain")
    sides = paint_sides(p, rng)
    clouds = paint_clouds(p, rng)
    d = f"{OUT}/{world_id}"
    save(sky, None, f"{d}/sky.webp", 84)
    save(*far, f"{d}/far.webp")
    save(*sides, f"{d}/sides.webp")
    save(*clouds, f"{d}/clouds.webp")
    # A preview: the four layers as the game stacks them.
    full = np.zeros((2400, W, 3), np.float32)
    fa = np.zeros((2400, W), np.float32)
    full[0:1300] = sky
    fa[0:1300] = 1
    full[1300:] = hexc(p["sky"][1])
    fa[1300:] = 1
    for name, (rgb, a) in (("far", far), ("sides", sides), ("clouds", clouds)):
        y0, y1 = LAYERS[name]
        sub_rgb, sub_a = over(full[y0:y1], fa[y0:y1], rgb, a)
        full[y0:y1], fa[y0:y1] = sub_rgb, sub_a
    os.makedirs(PREVIEW, exist_ok=True)
    Image.fromarray(np.clip(full * 255, 0, 255).astype(np.uint8)).resize((540, 1200), Image.LANCZOS).save(f"{PREVIEW}/{world_id}.png")
    print(f"  {PREVIEW}/{world_id}.png")


def main():
    ids = sys.argv[1:] or list(WORLDS)
    for w in ids:
        paint(w)


if __name__ == "__main__":
    main()

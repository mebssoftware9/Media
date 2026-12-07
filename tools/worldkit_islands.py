"""
Floating islands for tools/make_worlds.py: faceted rock lit from the
horizon, a mossy lip with tufts, hanging roots with glowing tips, crystals
growing out of the rock, and trees with full crowns of leaf clusters.

Each island is painted on its own small canvas in display colour and handed
back with where its grass line sits, so the caller places it.
"""
import numpy as np

import worldkit as wk


def _segdist(xx, yy, x0, y0, x1, y1):
    dx, dy = x1 - x0, y1 - y0
    t = np.clip(((xx - x0) * dx + (yy - y0) * dy) / max(1e-6, dx * dx + dy * dy), 0, 1)
    return np.sqrt((xx - x0 - t * dx) ** 2 + (yy - y0 - t * dy) ** 2), t


def _over(dst, da, src, sa):
    sa3 = sa[..., None]
    oa = sa + da * (1 - sa)
    num = src * sa3 + dst * da[..., None] * (1 - sa3)
    out = np.where(oa[..., None] > 1e-5, num / np.maximum(oa[..., None], 1e-5), 0)
    return out.astype(np.float32), oa.astype(np.float32)


def _noise1(n, cell, rng, octaves=3):
    """1D fbm along a row, about 0..1."""
    out = np.zeros(n, np.float32)
    amp, tot = 1.0, 0.0
    for _ in range(octaves):
        k = n // max(2, int(cell)) + 3
        g = rng.random(k).astype(np.float32)
        x = np.arange(n, dtype=np.float32) / max(2, int(cell))
        i = x.astype(int)
        f = x - i
        f = f * f * (3 - 2 * f)
        out += (g[i] + (g[i + 1] - g[i]) * f) * amp
        tot += amp
        amp *= 0.5
        cell /= 2
    return out / tot


def crown(rgb, a, emit, cx, base_y, cw, chh, leaf, glow, light_x, rng):
    """A tree's crown on the canvas: some thirty leaf clusters in an
    ellipsoid, back ones darker, each lit as a ball from the horizon side,
    a rim of light on the edge, and a soft inner glow."""
    h, w = a.shape
    lobes = []
    n = 34
    for _ in range(n):
        th = rng.random() * 2 * np.pi
        rr = np.sqrt(rng.random())
        lx = cx + np.cos(th) * rr * cw * 0.42
        ly = base_y - chh * 0.5 + np.sin(th) * rr * chh * 0.36
        lz = rng.random() * 2 - 1                      # -1 back .. 1 front
        r = cw * (0.13 + 0.09 * rng.random()) * (0.85 + 0.25 * (lz + 1) / 2)
        lobes.append((lz, lx, ly, r))
    lobes.sort()
    c0, c1, c2 = wk.hexc(leaf[0]), wk.hexc(leaf[1]), wk.hexc(leaf[2])
    L = np.array([0.55 * light_x, 0.65, 0.55])
    L /= np.linalg.norm(L)
    mask_all = np.zeros_like(a)
    for lz, lx, ly, r in lobes:
        x0, x1 = int(max(0, lx - r - 2)), int(min(w, lx + r + 2))
        y0, y1 = int(max(0, ly - r - 2)), int(min(h, ly + r + 2))
        if x1 <= x0 or y1 <= y0:
            continue
        yy, xx = np.mgrid[y0:y1, x0:x1].astype(np.float32)
        dx = (xx - lx) / r
        dy = (yy - ly) / r
        # A cluster, not a ball: its edge breaks up into leaves.
        ang = np.arctan2(dy, dx)
        edge = 1.0 + 0.07 * np.sin(ang * 7 + lx) + 0.05 * np.sin(ang * 13 + ly)
        d2 = dx * dx + dy * dy
        m = wk.smoothstep(edge, edge - 0.08, np.sqrt(d2))
        nz = np.sqrt(np.clip(1 - d2, 0, 1))
        lam = np.clip(dx * L[0] - dy * L[1] + nz * L[2], 0, 1)
        depth = 0.45 + 0.55 * (lz + 1) / 2
        t = np.clip(0.12 + 0.88 * lam * depth, 0, 1)
        col = np.where(t[..., None] < 0.5, c0 + (c1 - c0) * (t[..., None] / 0.5), c1 + (c2 - c1) * ((t[..., None] - 0.5) / 0.5))
        # Leaf texture: speckles of light and shade.
        sp = rng.random(m.shape).astype(np.float32)
        col = col * (0.88 + 0.24 * sp[..., None])
        rim = wk.smoothstep(0.72, 0.98, np.sqrt(d2)) * np.clip(dx * light_x * 0.8 - dy * 0.6, 0, 1)
        col = col + wk.hexc(glow) * (rim * 0.9)[..., None]
        sub = (slice(y0, y1), slice(x0, x1))
        rgb[sub], a[sub] = _over(rgb[sub], a[sub], col.astype(np.float32), m)
        mask_all[sub] = np.maximum(mask_all[sub], m)
    # Fruit or blossoms catching the light.
    for _ in range(9):
        th = rng.random() * 2 * np.pi
        rr = np.sqrt(rng.random()) * 0.9
        fx = int(cx + np.cos(th) * rr * cw * 0.42)
        fy = int(base_y - chh * 0.5 + np.sin(th) * rr * chh * 0.36)
        if 1 <= fx < w - 1 and 1 <= fy < h - 1 and mask_all[fy, fx] > 0.5:
            emit[fy - 1:fy + 2, fx - 1:fx + 2] += 1.2
    emit += mask_all * 0.35
    return mask_all


def island(p, rng, width, depth, facing, S):
    """One island. Returns (rgb, alpha, emit, grass_y, centre_x): emit is
    where it glows (crystals, root tips, crowns), for the caller's bloom."""
    tree_room = int(width * 0.75 + 60 * S)
    pad = int(40 * S + width * 0.12)
    cw = int(width + pad * 2)
    ch = int(tree_room + depth * 1.3 + pad)
    top = float(tree_room)
    cx = cw / 2
    yy, xx = np.mgrid[0:ch, 0:cw].astype(np.float32)
    u = (xx - cx) / (width / 2)
    inside = np.abs(u) < 1.0
    light_x = float(facing)               # the horizon is towards the screen's middle

    # ---- the outline: a lip on top, a crag below, spikes hanging off it.
    n1 = _noise1(cw, width * 0.18, rng)
    n2 = _noise1(cw, width * 0.05, rng)
    topy = top - width * 0.035 * (1 - u ** 2) + (n1[None, :] - 0.5) * 6 * S
    n3 = _noise1(cw, width * 0.09, rng)
    prof = np.clip(1 - np.abs(u) ** 1.7, 0, 1) ** 0.75 * (0.85 + 0.3 * n3[None, :])
    boty = top + depth * prof * (0.62 + 0.30 * n1[None, :] + 0.18 * (n2[None, :] - 0.5))
    spikes = np.zeros(cw, np.float32)
    for _ in range(int(5 + width / (40 * S))):
        sx = cx + (rng.random() * 2 - 1) * width * 0.42
        sw = width * (0.03 + 0.06 * rng.random())
        su = (sx - cx) / (width / 2)
        sl = depth * (0.15 + 0.5 * rng.random()) * (1 - abs(su)) ** 0.6
        xs = np.arange(cw, dtype=np.float32)
        spikes = np.maximum(spikes, sl * np.clip(1 - np.abs(xs - sx) / sw, 0, 1) ** 1.4)
    boty = np.maximum(boty, top + depth * prof * 0.5 + spikes[None, :] * prof ** 0.3)
    aa = 1.0
    body = inside * wk.smoothstep(topy - aa, topy + aa, yy) * wk.smoothstep(boty + aa, boty - aa, yy)

    # ---- facets: the rock is cut into faces, each turned its own way.
    m_in = body > 0.5
    ys, xs_ = np.nonzero(m_in)
    npts = max(10, int(len(ys) / (2200 * S * S)))
    pick = rng.integers(0, len(ys), npts)
    px, py = xs_[pick].astype(np.float32), ys[pick].astype(np.float32)
    d1 = np.full(body.shape, 1e9, np.float32)
    d2 = np.full(body.shape, 1e9, np.float32)
    idx = np.zeros(body.shape, np.int32)
    for i in range(npts):
        d = ((xx - px[i]) * 1.5) ** 2 + ((yy - py[i]) * 0.7) ** 2
        closer = d < d1
        d2 = np.where(closer, d1, np.minimum(d2, d))
        idx = np.where(closer, i, idx)
        d1 = np.where(closer, d, d1)
    tilt_x = (rng.random(npts) * 2 - 1).astype(np.float32)
    tilt_y = (rng.random(npts) * 2 - 1).astype(np.float32)
    v = np.clip((yy - top) / max(1.0, depth), 0, 1.3)
    bx = u * 0.95 + tilt_x[idx] * 0.28
    by = -(0.05 + 0.75 * v) + tilt_y[idx] * 0.18       # up is +; the underside faces down
    bz = np.full_like(bx, 0.75)
    nn = np.sqrt(bx * bx + by * by + bz * bz)
    bx, by, bz = bx / nn, by / nn, bz / nn
    L = np.array([0.75 * light_x, 0.30, 0.6])
    L /= np.linalg.norm(L)
    key = np.clip(bx * L[0] + by * L[1] + bz * L[2], 0, 1)
    fill = np.clip(by * 0.5 + 0.5, 0, 1) * 0.35
    shade = 0.16 + 0.72 * key ** 1.1 + 0.30 * fill + 0.22 * (1 - wk.smoothstep(0.0, 0.35, v))
    # Strata: the layers the rock was laid down in.
    warp = wk.grid_fbm(ch, cw, 60 * S, 3, int(rng.integers(1 << 20))) - 0.5
    strata = 0.5 + 0.5 * np.sin((yy + warp * 40 * S) / (9 * S))
    shade = shade * (0.86 + 0.14 * strata)
    # Facet edges: a fine bevel, lit on the light side.
    gap = np.sqrt(d2) - np.sqrt(d1)
    bevel = wk.smoothstep(2.2 * S, 0.4 * S, gap)
    shade = shade * (1 - 0.35 * bevel) + 0.25 * bevel * key
    # Darker towards the tip, under the lip.
    shade = shade * (1 - 0.45 * wk.smoothstep(0.35, 1.2, v))
    grit = wk.grid_fbm(ch, cw, 7 * S, 3, int(rng.integers(1 << 20)))
    shade = np.clip(shade * (0.85 + 0.3 * grit), 0, 1)
    rock = wk.ramp(shade, [(0, p["rock"][0]), (0.55, p["rock"][1]), (1, p["rock"][2])])
    # The horizon's light on the edge that faces it.
    edge_side = np.clip(u * light_x, 0, 1) ** 3
    rock = rock + wk.hexc(p["glow"]) * (edge_side * (0.25 + 0.6 * key) * 0.55 * (1 - 0.5 * v))[..., None]

    # ---- the lip: moss and grass along the top, tufts against the sky.
    tuft = np.maximum(0, wk.grid_fbm(1, cw, 5 * S, 2, int(rng.integers(1 << 20)))[0] - 0.45) * 2.2
    gtop = topy - tuft[None, :] * 9 * S * inside
    gthick = (14 + 10 * n2[None, :]) * S
    grass = inside * wk.smoothstep(gtop - aa, gtop + aa, yy) * wk.smoothstep(topy + gthick + aa, topy + gthick - aa, yy)
    drip = wk.smoothstep(0.62, 0.8, wk.grid_fbm(1, cw, 9 * S, 2, int(rng.integers(1 << 20)))[0])
    grass = np.maximum(grass, inside * wk.smoothstep(topy + gthick * (1 + 2.5 * drip[None, :]) + aa, topy + gthick - aa, yy) * wk.smoothstep(topy - aa, topy + aa, yy) * (drip[None, :] > 0.05))
    gt = np.clip(1 - (yy - gtop) / (gthick * 1.6), 0, 1)
    gcol = wk.ramp(gt * (0.5 + 0.5 * np.clip(u * light_x * 0.5 + 0.6, 0, 1)), [(0, p["grass"][0]), (1, p["grass"][1])])
    rgb = rock * (1 - grass[..., None]) + gcol * grass[..., None]
    a = np.maximum(body, grass)
    emit = np.zeros_like(a)
    neon = wk.hexc(p["neon"])
    leafglow = p["leaf"][2]

    # ---- hanging roots, some with a glowing tip.
    for _ in range(int(2 + width / (110 * S))):
        rx = cx + (rng.random() * 2 - 1) * width * 0.38
        ru = (rx - cx) / (width / 2)
        ry0 = top + depth * (0.45 + 0.25 * rng.random()) * (1 - ru ** 2) ** 0.7
        length = depth * (0.25 + 0.45 * rng.random()) * (1 - abs(ru)) ** 0.5
        sway = (rng.random() * 2 - 1) * 26 * S
        pts = [(rx + sway * np.sin(t * 2.4) * t, ry0 + length * t) for t in np.linspace(0, 1, 7)]
        rm = np.zeros_like(a)
        for (x0, y0), (x1, y1) in zip(pts[:-1], pts[1:]):
            d, _ = _segdist(xx, yy, x0, y0, x1, y1)
            wdt = 1.6 * S * (1 - (y0 - ry0) / max(1, length) * 0.6)
            rm = np.maximum(rm, wk.smoothstep(wdt + 0.8, wdt - 0.8, d))
        rm = rm * (yy > ry0)
        rgb, a = _over(rgb, a, np.broadcast_to(wk.hexc(p["rock"][1]) * 0.8, rgb.shape).copy(), rm)
        if rng.random() < 0.65:
            tx, ty = pts[-1]
            d = np.sqrt((xx - tx) ** 2 + (yy - ty) ** 2)
            bulb = wk.smoothstep(4.0 * S, 2.6 * S, d)
            rgb, a = _over(rgb, a, np.broadcast_to(wk.hexc(leafglow) * 1.4, rgb.shape).copy(), bulb)
            emit += bulb * 1.5

    # ---- crystals growing out of the rock, in clusters.
    for _ in range(int(1 + width / (170 * S))):
        side = 1 if rng.random() < 0.5 else -1
        ccx0 = cx + side * width * (0.16 + 0.22 * rng.random())
        ccy0 = top + depth * (0.22 + 0.3 * rng.random()) * (1 - abs((ccx0 - cx) / (width / 2)))
        for j in range(int(rng.integers(2, 4))):
            ccx = ccx0 + rng.normal(0, 6 * S)
            ccy = ccy0 + rng.normal(0, 4 * S)
            ln = (30 + 40 * rng.random()) * S * (1.0 if j == 0 else 0.65)
            wd = ln * (0.2 + 0.08 * rng.random())
            ang = np.pi / 2 + side * (0.35 + 0.8 * rng.random())       # down and out
            ax, ay = np.cos(ang), np.sin(ang)
            qx = (xx - ccx) * ax + (yy - ccy) * ay                     # along
            qy = -(xx - ccx) * ay + (yy - ccy) * ax                    # across
            half = wd * np.where(qx < ln * 0.7, np.clip(qx / (ln * 0.7), 0, 1) ** 0.3, np.clip((ln - qx) / (ln * 0.3), 0, 1))
            cm = wk.smoothstep(half + 0.8, half - 0.8, np.abs(qy)) * (qx > -2) * (qx < ln)
            facet = np.where(qy * side > 0, 1.0, 0.5)
            ccol = neon * (0.5 + 0.65 * facet)[..., None] + (wk.hexc("#FFFFFF") * 0.55) * (wk.smoothstep(wd * 0.22, 0, np.abs(qy)) * 0.7)[..., None]
            rgb, a = _over(rgb, a, ccol.astype(np.float32), cm)
            emit += cm * 0.9

    # ---- trees on top.
    ntrees = max(1, int(width / (150 * S)))
    for k in range(ntrees):
        tx = cx + (k - (ntrees - 1) / 2) * width / (ntrees + 0.5) + rng.normal(0, 8 * S)
        tu = (tx - cx) / (width / 2)
        if abs(tu) > 0.85:
            continue
        base = top - width * 0.035 * (1 - tu ** 2)
        th = (70 + 55 * rng.random()) * S * (width / (300 * S)) ** 0.5
        lean = rng.normal(0, 0.08)
        # The trunk: tapered, a little bent, a branch either side.
        tm = np.zeros_like(a)
        segs = [(tx, base + 4 * S), (tx + lean * th * 0.5, base - th * 0.5), (tx + lean * th, base - th * 0.85)]
        for (x0, y0), (x1, y1) in zip(segs[:-1], segs[1:]):
            d, t = _segdist(xx, yy, x0, y0, x1, y1)
            wdt = (5.0 - 2.4 * (base - y0) / th) * S + (2.5 * S) * (1 - t) * ((base - y0) < 1)
            tm = np.maximum(tm, wk.smoothstep(wdt + 0.8, wdt - 0.8, d))
        for sgn in (-1, 1):
            bx0, by0 = segs[1]
            d, _ = _segdist(xx, yy, bx0, by0, bx0 + sgn * th * 0.28, by0 - th * 0.3)
            tm = np.maximum(tm, wk.smoothstep(2.4 * S + 0.8, 2.4 * S - 0.8, d))
        bark = wk.ramp(np.clip(0.3 + 0.5 * np.clip((xx - tx) * light_x / (4 * S), 0, 1), 0, 1), [(0, p["rock"][0]), (1, p["rock"][2])])
        rgb, a = _over(rgb, a, bark, tm)
        cwid = th * (1.35 + 0.3 * rng.random())
        crown(rgb, a, emit, tx + lean * th, base - th * 0.55, cwid, cwid * 0.8, p["leaf"], p["glow"], light_x, rng)
    return rgb, a, emit, top, cx

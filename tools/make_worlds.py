#!/usr/bin/env python3
"""
Hopsody's worlds, painted: the layers behind the hop.

    pip install numpy pillow
    python3 tools/make_worlds.py [world ...]

Each world is four layers on a reference screen of 1080 x 2400 whose
horizon is at y = 780, painted at 4/3 of that (1440 wide, for QHD phones;
the game scales them to the screen) and written as WebP to
app/src/main/assets/worlds/<id>/:

  sky.webp      opaque, ref y 0..1300: the night's colours, a nebula drawn
                through itself, stars of every size and colour, the moon,
                wisps of cloud lit by the horizon
  far.webp      ref y 380..940: the world on the horizon (a city of towers
                with lit floors and rooftop beacons, crystal spires,
                mountains...), hazed into the glow
  sides.webp    ref y 180..1780: floating islands either side - faceted rock
                lit from the horizon, a lip of moss, hanging roots, crystals,
                trees with full crowns - every one its own shape
  clouds.webp   ref y 860..2400: the sea of clouds the path crosses, a real
                cumulus deck seen through the game's own perspective
                (tools/worldkit.py's CloudSea): lobes on lobes, backlit by
                the horizon, a silver lining on every edge, haze far off,
                a broad hollow under the path

Painted in linear light and brought to the screen with a soft shoulder and
a touch of grain, so nothing clips and no gradient bands. Seeded: the same
numbers give the same picture. Previews go to art/worlds/<id>.png.
"""
import os
import sys
from multiprocessing import Pool

import numpy as np
from PIL import Image

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import worldkit as wk  # noqa: E402
import worldkit_islands as wi  # noqa: E402

OUT = "app/src/main/assets/worlds"
PREVIEW = "art/worlds"
S = 4 / 3                          # paint scale over the reference screen
W = int(1080 * S)
HORIZON = 780 * S
REF_LAYERS = {"sky": (0, 1300), "far": (380, 940), "sides": (180, 1780), "clouds": (860, 2400)}
LAYERS = {k: (int(round(a * S)), int(round(b * S))) for k, (a, b) in REF_LAYERS.items()}


def lin(h):
    return wk.lin(h)


def grid(h, w):
    return np.mgrid[0:h, 0:w].astype(np.float32)


def over(dst, da, src, sa):
    sa3 = sa[..., None]
    oa = sa + da * (1 - sa)
    num = src * sa3 + dst * da[..., None] * (1 - sa3)
    out = np.where(oa[..., None] > 1e-5, num / np.maximum(oa[..., None], 1e-5), 0)
    return out.astype(np.float32), oa.astype(np.float32)


def glow_into(rgb, a, emit, color, radii, strength):
    """Light spilling from [emit]: added colour, and alpha where there was none."""
    g = np.zeros_like(a)
    for r, k in radii:
        g += wk.blur(emit, r * S) * k
    g *= strength
    num = rgb * a[..., None] + color[None, None, :] * g[..., None]
    a2 = np.clip(a + g * 0.8, 0, 1)
    out = np.where(a2[..., None] > 1e-5, num / np.maximum(a2[..., None], 1e-5), 0)
    return out.astype(np.float32), a2.astype(np.float32)


def finish(rgb_lin, a, rng, exposure=1.0):
    """Linear light to the screen: soft shoulder, grain, and alpha as given."""
    out = wk.grain(wk.tone(rgb_lin, exposure, 1.5), rng)
    return np.clip(out, 0, 1).astype(np.float32), (None if a is None else np.clip(a, 0, 1).astype(np.float32))


def save(rgb, a, path, quality=88):
    os.makedirs(os.path.dirname(path), exist_ok=True)
    img = np.clip(rgb * 255 + 0.5, 0, 255).astype(np.uint8)
    if a is None:
        Image.fromarray(img, "RGB").save(path, "WEBP", quality=quality, method=6)
    else:
        al = np.clip(a * 255 + 0.5, 0, 255).astype(np.uint8)
        Image.fromarray(np.dstack([img, al]), "RGBA").save(path, "WEBP", quality=quality, method=6, exact=True)
    print(f"  {path}  {os.path.getsize(path) // 1024} KB")


# ---------------------------------------------------------------------- sky
def paint_sky(p, rng):
    y0, y1 = LAYERS["sky"]
    h = y1 - y0
    y, x = grid(h, W)
    hz = HORIZON - y0
    t = y / hz
    rgb = wk.ramp(t, [(0.0, p["sky"][0]), (0.42, p["sky"][1]), (0.8, p["sky"][2]), (1.0, p["sky"][3])])
    below = np.clip((y - hz) / (h - hz), 0, 1)
    rgb = np.where((y > hz)[..., None], wk.ramp(below, [(0, p["sky"][3]), (0.35, p["sky"][2]), (1, p["sky"][1])]), rgb)
    glow = lin(p["glow"])
    centre = 0.5 + 0.5 * np.exp(-((x - W / 2) / (560 * S)) ** 2)
    d = (y - hz) / (70 * S)
    band = np.exp(-d * d) * 0.9 + np.exp(-((y - hz) / (300 * S)) ** 2) * 0.35
    rgb = rgb + glow * (band * centre)[..., None]
    # A nebula, drawn through itself: wisps, knots and dark lanes of dust.
    upper = wk.smoothstep(hz * 1.02, hz * 0.12, y)
    n1 = wk.grid_fbm(h, W, 420 * S, 6, int(rng.integers(1 << 20)), warp=1.6)
    n2 = wk.grid_fbm(h, W, 260 * S, 6, int(rng.integers(1 << 20)), warp=1.2)
    dust = wk.grid_fbm(h, W, 140 * S, 5, int(rng.integers(1 << 20)), warp=0.8)
    neb = wk.smoothstep(0.50, 0.80, n1) * upper
    neb2 = wk.smoothstep(0.55, 0.82, n2) * upper * wk.smoothstep(0.38, 0.62, n1)
    lanes = 1 - 0.65 * wk.smoothstep(0.55, 0.75, dust) * upper
    rgb = rgb + lin(p["nebula"][0]) * (neb * 0.40 * lanes)[..., None] + lin(p["nebula"][1]) * (neb2 * 0.36 * lanes)[..., None]
    rgb = rgb * (0.82 + 0.18 * lanes)[..., None]
    # Stars: thousands, most faint, a few bright with a cross of light; white, blue and gold.
    star = np.zeros((h, W, 3), np.float32)
    count = 1500
    sx = rng.integers(0, W, count)
    sy = (rng.random(count) ** 1.5 * hz * 1.02).astype(int)
    sb = rng.random(count) ** 4
    tints = [lin("#FFFFFF"), lin("#BFD4FF"), lin("#FFE6C4"), lin(p["glow"])]
    tk = rng.integers(0, 4, count)
    for i in range(count):
        if 0 <= sy[i] < h:
            star[sy[i], sx[i]] += tints[tk[i]] * (0.15 + 1.4 * sb[i])
    star = star * 0.8 + wk.blur(star, 1.4 * S) * 1.8 + wk.blur(star, 5 * S) * 0.8
    for i in np.argsort(-sb)[:12]:
        cx, cy, sz = sx[i], sy[i], (6 + 16 * sb[i]) * S
        r = int(48 * S)
        ys0, ys1, xs0, xs1 = max(0, cy - r), min(h, cy + r + 1), max(0, cx - r), min(W, cx + r + 1)
        yy, xx = np.ogrid[ys0:ys1, xs0:xs1]
        fl = (np.exp(-np.abs(xx - cx) / sz * 2.5) * np.exp(-((yy - cy) / (1.2 * S)) ** 2)
              + np.exp(-np.abs(yy - cy) / sz * 2.5) * np.exp(-((xx - cx) / (1.2 * S)) ** 2))
        star[ys0:ys1, xs0:xs1] += tints[tk[i]] * fl[..., None] * 0.9
    rgb = rgb + star * wk.smoothstep(hz * 1.02, hz * 0.55, y)[..., None]
    # The moon: maria and craters, darker at the limb, a halo round it.
    if p.get("moon"):
        mx, my, mr = (v * S for v in p["moon"])
        r = np.sqrt((x - mx) ** 2 + (y - my) ** 2)
        disc = wk.smoothstep(mr + 1.2, mr - 1.2, r)
        mare = wk.grid_fbm(h, W, 60 * S, 5, int(rng.integers(1 << 20)))
        crat = wk.grid_fbm(h, W, 12 * S, 3, int(rng.integers(1 << 20)))
        limb = np.sqrt(np.clip(1 - (r / mr) ** 2, 0, 1))
        lit = np.clip(0.55 + 0.45 * limb - 0.28 * wk.smoothstep(0.45, 0.7, mare) + 0.12 * (crat - 0.5), 0, 1)
        moon = wk.ramp(lit, [(0, "#8A82C0"), (0.6, "#E6E1FF"), (1, "#FFFFFF")]) * 1.25
        halo = (np.exp(-np.clip(r - mr, 0, None) / (mr * 0.7)) * 0.7 + np.exp(-np.clip(r - mr, 0, None) / (mr * 3.2)) * 0.3) * (r > mr)
        rgb = rgb * (1 - disc[..., None]) + moon * disc[..., None] + lin(p["moonglow"]) * halo[..., None]
    # Wisps of high cloud above the horizon, their undersides lit by it.
    wisp = wk.grid_fbm(h, int(W / 4), 90 * S, 5, int(rng.integers(1 << 20)), warp=0.6)
    wisp = np.asarray(Image.fromarray(wisp).resize((W, h), Image.BICUBIC))
    zone = wk.smoothstep(hz * 0.45, hz * 0.8, y) * wk.smoothstep(hz * 1.01, hz * 0.9, y)
    wm = wk.smoothstep(0.55, 0.75, wisp) * zone
    rgb = rgb * (1 - 0.35 * wm[..., None]) + (lin(p["sky"][1]) * 0.5 + glow * 0.7 * centre[..., None]) * (wm * 0.6)[..., None]
    rgb = wk.bloom(rgb, S, 0.35, 0.8)
    return finish(rgb, None, rng)[0]


# ----------------------------------------------------------------- horizon
def paint_skyline(p, rng):
    """A city on the horizon: three rows of towers, the far ones in the haze;
    setbacks and spires, floors lit at random, beacons on the roofs, a neon
    edge here and there. The middle is kept low for the centrepiece."""
    y0, y1 = LAYERS["far"]
    h = y1 - y0
    base = HORIZON - y0 + 40 * S
    rgb = np.zeros((h, W, 3), np.float32)
    a = np.zeros((h, W), np.float32)
    emit = np.zeros((h, W), np.float32)
    beacon = np.zeros((h, W), np.float32)
    glow = lin(p["glow"])
    haze_col = lin(p["sky"][3]) * 0.6 + glow * 0.4
    for row, (hmin, hmax, haze, scale) in enumerate([(50, 170, 0.62, 0.7), (70, 260, 0.38, 0.85), (90, 340, 0.12, 1.0)]):
        x = -20.0 * S
        while x < W + 20 * S:
            bw = int((26 + 56 * rng.random()) * S * scale)
            centre = np.exp(-((x - W / 2) / (300 * S)) ** 2)
            tall = (hmin + (hmax - hmin) * rng.random() ** 1.3) * S * (1 - 0.72 * centre)
            top = base - tall
            x0, x1 = int(max(0, x)), int(min(W, x + bw))
            if x1 > x0:
                ys = int(max(0, top - 80 * S))
                yy, xx = np.mgrid[ys:h, x0:x1].astype(np.float32)
                m = (yy >= top).astype(np.float32)
                # A setback: the top floors step in.
                if rng.random() < 0.45:
                    inset = bw * (0.15 + 0.15 * rng.random())
                    st = top + tall * (0.12 + 0.2 * rng.random())
                    m = np.where((yy < st) & ((xx < x + inset) | (xx > x + bw - inset)), 0.0, m)
                # A spire or a mast.
                sx = x + bw * (0.3 + 0.4 * rng.random())
                if rng.random() < 0.4:
                    st = top - (25 + 55 * rng.random()) * S
                    m = np.maximum(m, ((np.abs(xx - sx) < 1.3 * S) & (yy >= st) & (yy < top)).astype(np.float32))
                    by, bx = int(st - ys), int(sx - x0)
                    if 0 <= by < m.shape[0] and 0 <= bx < m.shape[1]:
                        beacon[ys + by, x0 + bx] = 1.0
                # The facade: darker up high, its edge towards the middle catching the glow.
                v = np.clip((base - yy) / (340 * S), 0, 1)
                col = wk.ramp(v, [(0, p["city"][1]), (1, p["city"][0])])
                side = (xx - x) / max(1, bw)
                lit_edge = np.where(x + bw / 2 < W / 2, side, 1 - side)
                col = col + glow * (wk.smoothstep(0.82, 1.0, lit_edge) * 0.25 * (1 - v))[..., None]
                # Windows: floors of them, each floor lit or not, some all night.
                fh, fw = 7 * S * scale, 5 * S * scale
                fl = np.floor((yy - top) / fh)
                cl = np.floor((xx - x) / fw)
                inwin = (((yy - top) % fh) < fh * 0.5) & (((xx - x) % fw) < fw * 0.55) & (yy > top + 4 * S) & (xx > x + 2 * S) & (xx < x + bw - 2 * S)
                floor_on = (np.sin(fl * 12.9898 + x * 0.0781 + row * 3.1) * 43758.5453) % 1.0
                cell_on = (np.sin(fl * 78.233 + cl * 37.719 + x * 0.013) * 24634.6345) % 1.0
                on = inwin & ((floor_on < 0.18) | (cell_on < 0.16 + 0.1 * floor_on))
                warm = ((np.sin(cl * 3.7 + fl * 1.3 + x) * 9871.3) % 1.0) < 0.55
                wc = np.where(warm[..., None], lin(p["windows"][0]), lin(p["windows"][1]))
                col = np.where(on[..., None], wc * 1.2, col)
                fog = wk.smoothstep(base - 200 * S, base + 10 * S, yy) * 0.6 + haze
                col = col * (1 - fog[..., None]) + haze_col * fog[..., None]
                sub = (slice(ys, h), slice(x0, x1))
                rgb[sub], a[sub] = over(rgb[sub], a[sub], col.astype(np.float32), m)
                emit[sub] = np.maximum(emit[sub] * (1 - m), on * m * (1 - haze))
                # A neon edge down one side.
                if rng.random() < 0.22 and row > 0:
                    ex = int(x + (2 * S if rng.random() < 0.5 else bw - 3 * S))
                    if 0 <= ex < W:
                        ny0 = int(max(0, top + 4 * S))
                        nm = np.zeros((h, W), np.float32)
                        nm[ny0:int(base), max(0, ex - 1):ex + 1] = 1.0
                        rgb, a = over(rgb, a, np.broadcast_to(lin(p["neon"]) * 1.3, rgb.shape).copy(), nm)
                        emit = np.maximum(emit, nm * 1.5)
            x += bw + int(rng.integers(0, int(8 * S)))
    rgb, a = glow_into(rgb, a, emit, lin(p["windows"][0]) * 0.6 + lin(p["neon"]) * 0.4, [(3, 0.6), (12, 0.35)], 0.9)
    rgb, a = glow_into(rgb, a, beacon, lin("#FF4D6D"), [(2, 3.0), (7, 2.0)], 6.0)
    yy = np.arange(h, dtype=np.float32)[:, None]
    a = a * wk.smoothstep(base + 40 * S, base - 10 * S, yy)
    return finish(rgb, a, rng)


def paint_spires(p, rng, kind="crystal"):
    """Crystal spires, mountains, ruins or dunes on the horizon: faceted, lit
    from the glow behind on their edges, hazed into it."""
    y0, y1 = LAYERS["far"]
    h = y1 - y0
    base = HORIZON - y0 + 30 * S
    yy, xx = grid(h, W)
    rgb = np.zeros((h, W, 3), np.float32)
    a = np.zeros((h, W), np.float32)
    glow = lin(p["glow"])
    haze_col = lin(p["sky"][3]) * 0.6 + glow * 0.4
    rough = wk.grid_fbm(h, W, 30 * S, 4, int(rng.integers(1 << 20)))
    for row, haze in enumerate([0.62, 0.34, 0.12]):
        m = np.zeros((h, W), np.float32)
        facet = np.zeros((h, W), np.float32)
        x = -40.0 * S
        while x < W + 40 * S:
            centre = np.exp(-((x - W / 2) / (280 * S)) ** 2)
            ht = (90 + 260 * rng.random() ** 1.2) * S * (1 - 0.7 * centre) * (0.55 + 0.22 * row)
            wd = ((40 + 70 * rng.random()) if kind == "crystal" else (140 + 160 * rng.random())) * S
            if kind == "dune":
                ht *= 0.55
                wd = (320 + 280 * rng.random()) * S
            lean = rng.normal(0, 0.12) if kind == "crystal" else 0
            u = (xx - x) / (wd / 2)
            ridge = (rough - 0.5) * (0.0 if kind in ("crystal", "dune") else 0.35)
            prof = base - ht * np.clip(1 - np.abs(u + lean * (base - yy) / max(1, ht)) + ridge, 0, 1) ** (1.0 if kind == "crystal" else 0.75)
            if kind == "ruin":
                prof = np.where(np.abs(u) < 0.7, base - ht * (0.6 + 0.4 * (np.floor((u + 1) * 3) % 2)), base)
            if kind == "dune":
                prof = base - ht * np.clip(1 - np.where(u < 0, u * 0.8, u * 1.25) ** 2, 0, 1) ** 1.6
            piece = wk.smoothstep(prof - 0.8, prof + 0.8, yy) * (yy <= base + 20 * S) * (np.abs(u) < 1.2)
            m = np.maximum(m, piece)
            # Two faces, the one towards the glow lit, broken by strata.
            face = np.where(u < 0, 1.0, 0.42) if kind != "dune" else np.clip(0.75 - u * 0.4, 0.2, 1)
            facet = np.where(piece > 0.5, face, facet)
            x += wd * (0.5 + 0.6 * rng.random())
        v = np.clip((base - yy) / (360 * S), 0, 1)
        strata = 0.9 + 0.1 * np.sin((yy + rough * 60 * S) / (6 * S))
        col = wk.ramp(np.clip(v * 0.55 + facet * 0.45, 0, 1) * strata, [(0, p["city"][1]), (1, p["city"][0])])
        if kind == "crystal":
            col = col + lin(p["neon"]) * (facet * v * 0.6)[..., None]
        col = col + glow * ((facet > 0.9) * v * 0.18)[..., None]
        fog = wk.smoothstep(base - 200 * S, base + 10 * S, yy) * 0.7 + haze
        col = col * (1 - fog[..., None]) + haze_col * fog[..., None]
        rgb, a = over(rgb, a, col.astype(np.float32), m)
    edge = np.clip(np.abs(np.gradient(wk.blur(a, 1), axis=1)) * 3, 0, 1)
    rgb, a = glow_into(rgb, a, edge * a, lin(p["neon"]), [(2, 0.6), (8, 0.4)], 0.9)
    a = a * wk.smoothstep(base + 40 * S, base - 10 * S, yy)
    return finish(rgb, a, rng)


# ---------------------------------------------------------------- islands
def paint_sides(p, rng):
    y0, y1 = LAYERS["sides"]
    h = y1 - y0
    rgb = np.zeros((h, W, 3), np.float32)
    a = np.zeros((h, W), np.float32)
    emit = np.zeros((h, W), np.float32)
    # Left and right: small ones far up, one big near island each side, two below.
    spots = [(150, 170, 170, 190, 1, 0.3), (1080 - 150, 240, 180, 200, -1, 0.28),
             (-10, 520, 400, 460, 1, 0.0), (1090, 600, 420, 480, -1, 0.0),
             (30, 1160, 260, 280, 1, 0.12), (1060, 1260, 280, 300, -1, 0.12)]
    haze_col = lin(p["sky"][1]) * 0.75 + lin(p["sky"][2]) * 0.25
    for cx, top, width, depth, facing, haze in spots:
        width *= S * (0.9 + 0.2 * rng.random())
        depth *= S * (0.85 + 0.3 * rng.random())
        r2, a2, e2, gy, icx = wi.island(p, rng, width, depth, facing, S)
        if haze:
            r2 = r2 * (1 - haze) + haze_col * haze
            e2 = e2 * (1 - haze)
        ox = int(cx * S - icx)
        oy = int(top * S - gy)
        ih, iw = a2.shape
        sx0, sy0 = max(0, -ox), max(0, -oy)
        dx0, dy0 = max(0, ox), max(0, oy)
        dx1, dy1 = min(W, ox + iw), min(h, oy + ih)
        if dx1 <= dx0 or dy1 <= dy0:
            continue
        src = (slice(sy0, sy0 + dy1 - dy0), slice(sx0, sx0 + dx1 - dx0))
        dst = (slice(dy0, dy1), slice(dx0, dx1))
        rgb[dst], a[dst] = over(rgb[dst], a[dst], r2[src], a2[src])
        emit[dst] = np.maximum(emit[dst] * (1 - a2[src]), e2[src])
    rgb, a = glow_into(rgb, a, emit, lin(p["leaf"][1]) * 0.7 + lin(p["glow"]) * 0.3, [(4, 0.5), (16, 0.35), (40, 0.2)], 0.9)
    return finish(rgb, a, rng)


# ----------------------------------------------------------------- clouds
def paint_clouds(p, rng, big=0.34):
    y0, y1 = LAYERS["clouds"]
    cache = os.environ.get("WORLDS_CACHE")
    key = f"{cache}/clouds-{p['seed']}-{big}-{W}.npz" if cache else None
    if key and os.path.exists(key):
        b = dict(np.load(key))
    else:
        sea = wk.CloudSea(seed=p["seed"], f=1.0 * W, cam_h=1.0, big=big)
        b = sea.render(W, y0, y1, HORIZON, steps=2400)
        if key:
            os.makedirs(cache, exist_ok=True)
            np.savez(key, **{k: np.asarray(v) for k, v in b.items()})
    x, z, h = b["x"], b["z"], b["h"]
    nx, ny, nz = b["nx"], b["ny"], b["nz"]
    vx, vy, vz = -x, 1.0 - h, -z
    vn = np.sqrt(vx * vx + vy * vy + vz * vz)
    ndv = np.clip((nx * vx + ny * vy + nz * vz) / vn, 0, 1)
    Lb = np.array([0.0, 0.35, 1.0])
    Lb /= np.linalg.norm(Lb)
    ndb = nx * Lb[0] + ny * Lb[1] + nz * Lb[2]
    # How far a point stands out of the cloud round it, at three sizes: tops lit, folds not.
    small = np.clip(0.5 + b["relief"] / (big * 0.16), 0, 1)
    midr = np.clip(0.5 + b["ao"] / (big * 0.40), 0, 1)
    broad = np.clip(0.5 + b["swell"] / (big * 0.9), 0, 1)
    vol = np.clip(0.20 * small + 0.45 * midr + 0.35 * broad, 0, 1)
    deck = wk.smoothstep(-1.1 * big, 0.3 * big, h)
    path = np.exp(-((x / np.maximum(z, 1e-3)) / 0.5) ** 2)
    far = 1 - np.exp(-z / 11.0)
    key = np.clip((ndb + 0.35) / 0.75, 0, 1)
    light = vol ** 1.45 * (0.5 + 0.5 * key) * (0.35 + 0.65 * deck) * (0.8 + 0.3 * path)
    light = np.clip(0.04 + 1.2 * light, 0, 1)
    cols = p["cloud"]
    col = wk.ramp(light, [(0.0, cols[0]), (0.22, cols[0]), (0.55, cols[1]), (0.86, cols[2]), (1.0, cols[3])])
    glow = lin(p["glow"])
    # Light that went through: the tops towards the horizon glow from within.
    col += glow * ((vol ** 4) * (0.3 + 0.7 * key) * (0.1 + 0.9 * path ** 1.5) * 0.22)[..., None]
    rim = (1 - ndv) ** 3 * np.clip(ndb + 0.5, 0, 1) * (0.35 + 0.65 * midr)
    col += glow * (rim * (0.12 + 0.6 * path))[..., None]
    # The silver lining: the top edge of every lobe that stands before farther cloud.
    lz = np.log(np.maximum(z, 1e-3))
    edge = np.zeros_like(lz)
    for k, wgt in ((1, 1.0), (2, 0.85), (3, 0.65), (5, 0.4), (8, 0.2)):
        kk = max(1, int(round(k * S)))
        above = np.empty_like(lz)
        above[kk:] = lz[:-kk]
        above[:kk] = lz[:1]
        edge = np.maximum(edge, np.clip((above - lz - 0.06) / 0.25, 0, 1) * wgt)
    edge = wk.blur(edge, 1.2 * S)
    lining = glow * 0.6 + lin(cols[3]) * 0.4
    col += lining * (edge * (0.5 + 1.3 * path) * (0.35 + 0.65 * key) * (1 - far) * 1.1)[..., None]
    haze = lin(p["sky"][2]) * 0.5 + lin(p["sky"][3]) * 0.3 + glow * 0.2
    fog = np.clip(far ** 2.2, 0, 1)[..., None]
    col = col * (1 - fog) + haze * fog * (0.75 + 0.45 * path[..., None])
    rows = b["rows"] - y0
    a = wk.smoothstep(0, 60 * S, rows) * b["hit"]
    return finish(col, np.broadcast_to(a, col.shape[:2]), rng)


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
    sky = paint_sky(p, rng)
    if p["far"] == "skyline":
        far = paint_skyline(p, rng)
    else:
        far = paint_spires(p, rng, p["far"] if p["far"] in ("crystal", "ruin", "dune") else "mountain")
    sides = paint_sides(p, rng)
    clouds = paint_clouds(p, rng)
    d = f"{OUT}/{world_id}"
    print(world_id)
    save(sky, None, f"{d}/sky.webp", 88)
    save(*far, f"{d}/far.webp")
    save(*sides, f"{d}/sides.webp")
    save(*clouds, f"{d}/clouds.webp")
    # A preview: the four layers as the game stacks them (sky, far, clouds, sides).
    H = int(2400 * S)
    full = np.zeros((H, W, 3), np.float32)
    y0, y1 = LAYERS["sky"]
    full[y0:y1] = sky
    full[y1:] = wk.to_srgb(lin(p["sky"][1]))
    for name, (rgb, a) in (("far", far), ("clouds", clouds), ("sides", sides)):
        y0, y1 = LAYERS[name]
        full[y0:y1] = full[y0:y1] * (1 - a[..., None]) + rgb * a[..., None]
    os.makedirs(PREVIEW, exist_ok=True)
    Image.fromarray(np.clip(full * 255 + 0.5, 0, 255).astype(np.uint8)).resize((540, 1200), Image.LANCZOS).save(f"{PREVIEW}/{world_id}.png")
    print(f"  {PREVIEW}/{world_id}.png")
    return world_id


def main():
    ids = sys.argv[1:] or list(WORLDS)
    with Pool(min(4, len(ids))) as pool:
        for w in pool.imap_unordered(paint, ids):
            print("done", w, flush=True)


if __name__ == "__main__":
    main()

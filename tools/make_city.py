"""
Paints the city kit: what a world built in 3D is made of. The board
(City.kt) stands towers of it along the path and maps these onto their
faces in perspective, so each texture tiles: a facade's windows run on
across its edges, the streets go on for ever.

    python3 tools/make_city.py [world]      (deep-impact by default)

writes app/src/main/assets/worlds/<world>/city/:

    facade-0..3.webp   four kinds of tower face, 512 x 512; a floor is 64 px
                       (the board maps City.PX pixels to a world unit, one
                       column of the path)
    roof.webp          a roof seen from above, 512 x 512
    streets.webp       the city far below, 1024 x 1024 (32 x 32 units)
    board-0..1.webp    lit billboards, 256 x 512

and a contact sheet of them in art/worlds/<world>-city.png.

Colour is mixed in display space, as tools/worldkit.py does.
"""
import os
import sys

import numpy as np
from PIL import Image

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import worldkit as wk  # noqa: E402

hexc = wk.hexc
ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))

KITS = {
    "deep-impact": dict(
        seed=9101,
        glass=["#05071C", "#0C1240", "#1B1E66"],      # dark, mid, the sky in it
        reflect="#7C4DDB",
        frame="#141A4A",
        panel=["#0A0D2C", "#1A1F58"],
        lights=["#FFE7C2", "#8FDFFF", "#F5B3FF", "#FFFFFF"],
        neon=["#22D3EE", "#FF4FD8", "#A855F7"],
        asphalt="#07081A", street="#FFB45C", streetw="#E8F0FF", tail="#FF3355",
        block=["#0B0D26", "#151A44", "#232A66"],
        board=[["#FF4FD8", "#7C3AED", "#1E1B6B"], ["#22D3EE", "#3D7BFF", "#0F1A5C"]],
    ),
}

PX = 128          # a facade is 4 * PX square


def pnoise(n, cells, rng, octaves=3):
    """Value noise on an n x n tile that wraps: 0..1."""
    out = np.zeros((n, n), np.float32)
    amp, tot = 1.0, 0.0
    for o in range(octaves):
        c = cells * (2 ** o)
        g = rng.random((c, c)).astype(np.float32)
        y = np.arange(n, dtype=np.float32) * c / n
        i0 = np.floor(y).astype(int)
        f = y - i0
        f = f * f * (3 - 2 * f)
        i1 = (i0 + 1) % c
        i0 %= c
        a = g[i0][:, i0] * (1 - f)[None, :] + g[i0][:, i1] * f[None, :]
        b = g[i1][:, i0] * (1 - f)[None, :] + g[i1][:, i1] * f[None, :]
        out += amp * (a * (1 - f)[:, None] + b * f[:, None])
        tot += amp
        amp *= 0.5
    return out / tot


def wrap_blur(img, r):
    """A blur that wraps round the tile's edges, so the tile stays seamless."""
    if r <= 0:
        return img
    pad = int(r * 3) + 1
    big = np.pad(img, [(pad, pad), (pad, pad)] + [(0, 0)] * (img.ndim - 2), mode="wrap")
    return wk.blur(big, r)[pad:-pad, pad:-pad]


def lit_colour(k, rng, n):
    """n window colours: mostly warm, some cool, a few pink, a few white-hot."""
    pal = np.stack([hexc(c) for c in k["lights"]])
    pick = rng.choice(len(pal), size=n, p=[0.5, 0.27, 0.15, 0.08])
    return pal[pick] * (0.7 + 0.45 * rng.random((n, 1)))


def windows_grid(k, rng, n, cw, ch, wx, wy, density, runs=True):
    """Which window cells are lit, and their colours, for a grid of cw x ch px
    cells; the window inside a cell is wx x wy px. Lit in runs along a floor
    (an office left on), floors at random, a few blinking."""
    nx, ny = n // cw, n // ch
    on = np.zeros((ny, nx), bool)
    for f in range(ny):
        if rng.random() < 0.12 * density:
            on[f] = rng.random(nx) < 0.85                 # a floor left on
            continue
        if runs:
            x = 0
            while x < nx:
                ln = int(rng.integers(1, 6))
                if rng.random() < 0.32 * density:
                    on[f, x:x + ln] = True
                x += ln + int(rng.integers(0, 4))
        else:
            on[f] = rng.random(nx) < 0.3 * density
    col = lit_colour(k, rng, nx * ny).reshape(ny, nx, 3)
    # Each floor's lights mostly of a kind.
    floor_col = lit_colour(k, rng, ny)
    mix = (rng.random((ny, 1, 1)) < 0.7).astype(np.float32)
    col = col * (1 - mix) + floor_col[:, None, :] * mix
    yy, xx = np.mgrid[0:n, 0:n]
    cy, cx = yy // ch, xx // cw
    inx = (xx % cw) >= (cw - wx) // 2
    inx &= (xx % cw) < (cw - wx) // 2 + wx
    iny = (yy % ch) >= (ch - wy) // 2
    iny &= (yy % ch) < (ch - wy) // 2 + wy
    win = inx & iny
    lit = win & on[cy % ny, cx % nx]
    c = col[cy % ny, cx % nx]
    # A lit room is brighter in the middle, dimmer at its edges (a lamp, blinds).
    u = ((xx % cw) - (cw - wx) / 2) / max(1, wx)
    v = ((yy % ch) - (ch - wy) / 2) / max(1, wy)
    room = 0.55 + 0.3 * np.clip(1 - ((u - 0.5) ** 2 * 2.5), 0, 1) + 0.25 * np.clip(1 - v, 0, 1) ** 2
    bright = (0.6 + 0.55 * rng.random((ny, nx)))[cy % ny, cx % nx]
    return win, lit, c * (room * bright)[..., None]


def bleed(rgb, lit, c, r=3.0, k=0.35):
    """The light of the lit windows spilling a little onto the face round them."""
    return rgb + wrap_blur(c * lit[..., None], r) * k


def facade_glass(k, rng):
    """A glass tower: a curtain wall of dark glass with the sky in it, thin
    mullions, the offices lit in runs."""
    n = 4 * PX
    yy, xx = np.mgrid[0:n, 0:n].astype(np.float32)
    g = [hexc(c) for c in k["glass"]]
    refl = pnoise(n, 3, rng, 3)
    streak = pnoise(n, 6, rng, 2)
    streak = np.repeat(streak[:1], n, axis=0)           # vertical streaks of reflection
    t = np.clip(0.35 * refl + 0.5 * streak ** 2, 0, 1)
    rgb = wk.ramp(t, [(0, k["glass"][0]), (0.6, k["glass"][1]), (1, k["glass"][2])])
    rgb = rgb + hexc(k["reflect"]) * (wk.smoothstep(0.55, 1.0, streak) * 0.18)[..., None]
    win, lit, c = windows_grid(k, rng, n, 32, 64, 28, 50, 0.7)
    rgb = np.where(lit[..., None], c, rgb)
    # Mullions and the floor slabs.
    mull = ((xx % 32) < 3) | ((yy % 64) < 9)
    rgb = np.where(mull[..., None], hexc(k["frame"]) * (0.8 + 0.4 * refl[..., None]), rgb)
    # The slab's edge catches a little light.
    rgb = rgb + (((yy % 64) >= 7) & ((yy % 64) < 9))[..., None] * hexc(k["glass"][2]) * 0.6
    return bleed(rgb, lit, c), lit


def facade_ribbon(k, rng):
    """Ribbon windows: a band of glass along each floor, a dark spandrel
    between, the bands lit in long runs."""
    n = 4 * PX
    yy, xx = np.mgrid[0:n, 0:n].astype(np.float32)
    sheen = pnoise(n, 4, rng, 3)
    band = (yy % 64) >= 24
    rgb = wk.ramp(np.clip(sheen * 0.8, 0, 1), [(0, k["panel"][0]), (1, k["panel"][1])])
    glass = wk.ramp(np.clip(sheen, 0, 1), [(0, k["glass"][0]), (1, k["glass"][1])])
    rgb = np.where(band[..., None], glass, rgb)
    win, lit, c = windows_grid(k, rng, n, 16, 64, 15, 38, 0.8)
    lit &= band
    rgb = np.where(lit[..., None], c, rgb)
    # The spandrel's lower edge, lit from the band below.
    edge = ((yy % 64) >= 20) & ((yy % 64) < 24)
    rgb = rgb + edge[..., None] * hexc(k["panel"][1]) * 0.8
    rgb = np.where((((xx % 64) < 2) & band)[..., None], hexc(k["frame"]), rgb)
    return bleed(rgb, lit, c), lit


def facade_fins(k, rng):
    """Deco: tall fins down the face, narrow lit slits between them."""
    n = 4 * PX
    yy, xx = np.mgrid[0:n, 0:n].astype(np.float32)
    sheen = pnoise(n, 3, rng, 3)
    rgb = wk.ramp(np.clip(sheen * 0.7, 0, 1), [(0, k["glass"][0]), (1, k["glass"][1])])
    win, lit, c = windows_grid(k, rng, n, 64, 32, 30, 24, 0.8)
    rgb = np.where(lit[..., None], c, rgb)
    fx = xx % 64
    fin = (fx >= 40)
    # The fin, lit on its left edge, in shade on its right.
    shade = np.clip((fx - 40) / 24, 0, 1)
    finc = wk.ramp(1 - shade, [(0, "#05061A"), (0.7, k["panel"][1]), (1, "#3B3F9A")])
    rgb = np.where(fin[..., None], finc, rgb)
    rgb = np.where(((yy % 128) < 5)[..., None], hexc(k["panel"][0]), rgb)
    return bleed(rgb, lit & ~fin, c, 2.5, 0.3), lit & ~fin


def facade_homes(k, rng):
    """Flats: small windows, more of them lit and warm, balconies."""
    n = 4 * PX
    yy, xx = np.mgrid[0:n, 0:n].astype(np.float32)
    sheen = pnoise(n, 5, rng, 3)
    rgb = wk.ramp(np.clip(sheen * 0.8, 0, 1), [(0, "#0B0B24"), (1, "#1C1A48")])
    kk = dict(k)
    kk["lights"] = ["#FFD29A", "#FFB36B", "#F5B3FF", "#8FDFFF"]
    win, lit, c = windows_grid(kk, rng, n, 32, 32, 18, 20, 1.1, runs=False)
    rgb = np.where(win[..., None], hexc("#070816"), rgb)
    rgb = np.where(lit[..., None], c, rgb)
    rail = ((yy % 64) >= 56) & ((yy % 64) < 60) & ((xx % 128) < 92)
    rgb = np.where(rail[..., None], hexc("#2A2C70"), rgb)
    return bleed(rgb, lit, c, 2.0, 0.3), lit


def roof(k, rng):
    """A roof from above: slabs, plant on it, a lit hatch or two."""
    n = 4 * PX
    yy, xx = np.mgrid[0:n, 0:n].astype(np.float32)
    t = pnoise(n, 4, rng, 4)
    rgb = wk.ramp(t, [(0, "#090A1E"), (1, "#1A1C44")])
    rgb = np.where((((xx % 64) < 2) | ((yy % 64) < 2))[..., None], hexc("#05060F"), rgb)
    lit = np.zeros((n, n), bool)
    for _ in range(int(rng.integers(5, 9))):
        w, h = rng.integers(30, 110, 2)
        x0, y0 = rng.integers(0, n, 2)
        ys = (np.arange(y0, y0 + h) % n)[:, None]
        xs = (np.arange(x0, x0 + w) % n)[None, :]
        rgb[ys, xs] = hexc("#262A5E") * (0.8 + 0.3 * rng.random())
        # Its shadow, down and to the right.
        rgb[(ys + 10) % n, (xs + 8) % n] *= 0.65
        if rng.random() < 0.4:
            lit[(y0 + h // 2) % n, (x0 + w // 2) % n] = True
    em = wrap_blur(lit.astype(np.float32), 4) * 60
    rgb = rgb + np.clip(em, 0, 1)[..., None] * hexc(k["neon"][0])
    return rgb


def lots(x0, y0, x1, y1, rng, out, depth=0):
    """A block cut into lots, as a city block is: split across its longer side
    until the lots are a building's size."""
    w, h = x1 - x0, y1 - y0
    if depth > 6 or (w < 70 and h < 70) or (depth > 2 and rng.random() < 0.18):
        out.append((x0, y0, x1, y1))
        return
    if w >= h:
        c = int(x0 + w * rng.uniform(0.3, 0.7))
        lots(x0, y0, c, y1, rng, out, depth + 1)
        lots(c, y0, x1, y1, rng, out, depth + 1)
    else:
        c = int(y0 + h * rng.uniform(0.3, 0.7))
        lots(x0, y0, x1, c, rng, out, depth + 1)
        lots(x0, c, x1, y1, rng, out, depth + 1)


def streets(k, rng):
    """The city far below, from above, at night: blocks of roofs of every
    size, mostly dark, lights on them here and there; the streets washed
    amber by their lamps, white where they cross, cars' lights along them.
    An avenue runs down the middle of the tile (under the path) and one
    across; side streets cut the blocks between."""
    n = 1024
    u = n / 24.0                                     # pixels per world unit
    xs = [(0, 2.2 * u), (int(n * 0.5), 1.2 * u)]     # (where, how wide) of the streets down
    ys = [(0, 2.0 * u), (int(n * 0.33), 1.1 * u), (int(n * 0.68), 1.1 * u)]
    yy, xx = np.mgrid[0:n, 0:n].astype(np.float32)

    def dist(v, where, width):
        d = np.abs(((v - where + n / 2) % n) - n / 2)
        return d - width / 2

    road = np.zeros((n, n), bool)
    edge = np.full((n, n), 1e9, np.float32)          # how far into the street, px (negative inside)
    for wh, wd in xs:
        dd = dist(xx, wh, wd)
        road |= dd < 0
        edge = np.minimum(edge, dd)
    for wh, wd in ys:
        dd = dist(yy, wh, wd)
        road |= dd < 0
        edge = np.minimum(edge, dd)
    rgb = np.broadcast_to(hexc(k["asphalt"]), (n, n, 3)).copy()
    emit = np.zeros((n, n, 3), np.float32)
    # The blocks between the streets, cut into lots.
    bx = sorted([int((wh + wd / 2) % n) for wh, wd in xs])
    by = sorted([int((wh + wd / 2) % n) for wh, wd in ys])
    ex = sorted([int((wh - wd / 2) % n) for wh, wd in xs])
    ey = sorted([int((wh - wd / 2) % n) for wh, wd in ys])
    blocks = []
    for i, x0 in enumerate(bx):
        x1 = next((e for e in ex if e > x0), ex[0] + n)
        for j, y0 in enumerate(by):
            y1 = next((e for e in ey if e > y0), ey[0] + n)
            blocks.append((x0 + 4, y0 + 4, x1 - 4, y1 - 4))
    pal = [hexc(c) for c in k["lights"]]
    neon = [hexc(c) for c in k["neon"]]
    for (x0, y0, x1, y1) in blocks:
        out = []
        lots(x0, y0, x1, y1, rng, out)
        for (a0, b0, a1, b1) in out:
            ys_ = (np.arange(b0 + 2, b1 - 1) % n)[:, None]
            xs_ = (np.arange(a0 + 2, a1 - 1) % n)[None, :]
            if ys_.size == 0 or xs_.size == 0:
                continue
            v = rng.random()
            base = wk.ramp(np.array([v * 0.7]), [(0, k["block"][0]), (0.7, k["block"][1]), (1, k["block"][2])])[0]
            rgb[ys_, xs_] = base
            # Parapet: a lighter rim; and the roof's plant.
            rgb[ys_[0], xs_] = base * 1.5
            rgb[ys_, xs_[:, 0]] = base * 1.3
            for _ in range(int(rng.integers(0, 3))):
                pw, ph = int(rng.integers(4, 14)), int(rng.integers(4, 12))
                px_ = int(rng.integers(a0 + 3, max(a0 + 4, a1 - pw - 2)))
                py_ = int(rng.integers(b0 + 3, max(b0 + 4, b1 - ph - 2)))
                rgb[(np.arange(py_, py_ + ph) % n)[:, None], (np.arange(px_, px_ + pw) % n)[None, :]] = base * 1.8
            r = rng.random()
            if r < 0.22:
                # Skylights, lit.
                c = pal[int(rng.integers(len(pal)))] * (0.5 + 0.5 * rng.random())
                sx = int(rng.integers(a0 + 4, max(a0 + 5, a1 - 8)))
                sy = int(rng.integers(b0 + 4, max(b0 + 5, b1 - 8)))
                emit[(np.arange(sy, sy + int(rng.integers(2, 6))) % n)[:, None], (np.arange(sx, sx + int(rng.integers(4, 18))) % n)[None, :]] += c
            elif r < 0.3:
                # A sign along its street edge.
                c = neon[int(rng.integers(len(neon)))] * 1.2
                emit[ys_[-1] if rng.random() < 0.5 else ys_[0], xs_[:, 2:-2]] += c
    # The streets: lamps along the kerbs, their light pooled and washed along.
    lamp = np.zeros((n, n), np.float32)
    kerb = (edge > -4) & (edge < -1.5)
    step = (((xx + yy) % 34) < 1.2)
    lamp[kerb & step] = 1.0
    wash = wrap_blur(lamp, 6) * 9 + wrap_blur(road.astype(np.float32), 3) * 0.2
    emit += np.clip(wash, 0, 0.6)[..., None] * hexc(k["street"])
    emit += np.clip(wrap_blur(lamp, 0.7) * 3, 0, 1)[..., None] * hexc(k["streetw"]) * 0.45
    # The crossings, white.
    cross = np.zeros((n, n), np.float32)
    for wh, _ in xs:
        for wy_, _ in ys:
            cross[int(wy_) % n, int(wh) % n] = 1
    emit += np.clip(wrap_blur(cross, 22) * 900, 0, 0.5)[..., None] * hexc(k["streetw"])
    # Cars: white coming, red going; more on the avenues.
    cars = np.zeros((n, n, 3), np.float32)
    for vertical, lines in ((True, xs), (False, ys)):
        for wh, wd in lines:
            lanes = 4 if wd > 1.5 * u else 2
            for li in range(lanes):
                off = wh + (li + 0.5 - lanes / 2) * wd / (lanes + 0.6)
                col = hexc(k["streetw"]) if li < lanes / 2 else hexc(k["tail"])
                pos = rng.random() * 20
                while pos < n:
                    ln = int(rng.integers(3, 8))
                    p = int(pos)
                    c = col * (0.7 + 0.6 * rng.random())
                    l = int(off) % n
                    seg = np.arange(p, p + ln) % n
                    if vertical:
                        cars[seg, l] += c
                        cars[seg, (l + 1) % n] += c * 0.5
                    else:
                        cars[l, seg] += c
                        cars[(l + 1) % n, seg] += c * 0.5
                    pos += ln + rng.exponential(18 if lanes == 4 else 40)
    emit += cars
    emit += wrap_blur(cars, 2.0) * 1.5
    # Lane markings, faint.
    dash = road & (np.abs(edge + 0.5 * u) < 0.0)
    rgb = rgb + emit + wrap_blur(emit, 5) * 0.6 + wrap_blur(emit, 16) * 0.35
    return rgb


def billboard(k, rng, i):
    """A lit board: a record and the song's bars, or an orb's hops over tiles."""
    w, h = 256, 512
    yy, xx = np.mgrid[0:h, 0:w].astype(np.float32)
    c = k["board"][i]
    rgb = wk.ramp(np.clip(yy / h, 0, 1), [(0, c[0]), (0.5, c[1]), (1, c[2])])
    emit = np.zeros((h, w), np.float32)
    if i == 0:
        cx, cy, r = w / 2, h * 0.36, w * 0.36
        d = np.hypot(xx - cx, yy - cy)
        disc = d < r
        rgb = np.where(disc[..., None], hexc("#0A0620"), rgb)
        rings = disc & ((d % 9) < 1.2) & (d > r * 0.36)
        rgb = np.where(rings[..., None], hexc(c[0]) * 0.5, rgb)
        label = d < r * 0.32
        rgb = np.where(label[..., None], hexc(c[0]), rgb)
        emit = np.maximum(emit, (np.abs(d - r) < 2.5).astype(np.float32))
        # The bars.
        for b in range(9):
            bh = (0.2 + 0.8 * rng.random()) * h * 0.22
            x0 = int(w * 0.12 + b * w * 0.085)
            sel = (xx >= x0) & (xx < x0 + w * 0.06) & (yy > h * 0.93 - bh) & (yy < h * 0.93)
            rgb = np.where(sel[..., None], hexc("#FFFFFF") * 0.95, rgb)
            emit = np.maximum(emit, sel * 0.8)
    else:
        # Tiles in perspective and an orb's arcs over them.
        for j in range(5):
            y = h * (0.62 + 0.07 * j)
            half = w * (0.08 + 0.05 * j)
            x = w * (0.3 + 0.1 * ((j * 3) % 5))
            sel = (np.abs(xx - x) < half) & (np.abs(yy - y) < 6 + 3 * j)
            rgb = np.where(sel[..., None], hexc(c[0]) * 1.1, rgb)
            emit = np.maximum(emit, sel * 0.7)
        ox, oy, orr = w * 0.55, h * 0.3, w * 0.13
        d = np.hypot(xx - ox, yy - oy)
        sel = d < orr
        rgb = np.where(sel[..., None], wk.ramp(np.clip((yy - oy + orr) / (2 * orr), 0, 1), [(0, "#FFFFFF"), (1, c[1])]), rgb)
        emit = np.maximum(emit, np.clip(1 - np.abs(d - orr) / 4, 0, 1))
        arc = np.abs(np.hypot(xx - w * 0.5, (yy - h * 0.62) * 1.4) - w * 0.42) < 2
        arc &= yy < h * 0.6
        rgb = np.where(arc[..., None], hexc("#FFFFFF") * 0.8, rgb)
    # A frame of light, and scan lines.
    frame = (xx < 5) | (xx > w - 6) | (yy < 5) | (yy > h - 6)
    rgb = np.where(frame[..., None], hexc("#FFFFFF") * 0.9, rgb)
    rgb = rgb * (0.9 + 0.1 * ((yy % 4) < 2))[..., None]
    rgb = rgb + wk.blur(emit, 6)[..., None] * hexc(c[0]) * 0.5
    return rgb


def save(rgb, path, q=86):
    img = Image.fromarray(np.clip(rgb * 255 + 0.5, 0, 255).astype(np.uint8))
    img.save(path, "WEBP", quality=q, method=6)
    return img


def main():
    world = sys.argv[1] if len(sys.argv) > 1 else "deep-impact"
    k = KITS[world]
    rng = np.random.default_rng(k["seed"])
    out = f"{ROOT}/app/src/main/assets/worlds/{world}/city"
    os.makedirs(out, exist_ok=True)
    imgs = []
    for i, f in enumerate((facade_glass, facade_ribbon, facade_fins, facade_homes)):
        rgb, _ = f(k, rng)
        imgs.append(save(rgb, f"{out}/facade-{i}.webp"))
    imgs.append(save(roof(k, rng), f"{out}/roof.webp"))
    st = save(streets(k, rng), f"{out}/streets.webp", 84)
    boards = [save(billboard(k, rng, i), f"{out}/board-{i}.webp") for i in range(2)]
    sheet = Image.new("RGB", (512 * 5 + 1024 + 2 * 256, 1024), "#000")
    for i, im in enumerate(imgs):
        sheet.paste(im, (512 * i, 0))
        sheet.paste(im, (512 * i, 512))             # twice, to show it tiles
    sheet.paste(st, (512 * 5, 0))
    for i, b in enumerate(boards):
        sheet.paste(b, (512 * 5 + 1024 + 256 * i, 0))
    os.makedirs(f"{ROOT}/art/worlds", exist_ok=True)
    sheet.save(f"{ROOT}/art/worlds/{world}-city.png")
    print(out)


if __name__ == "__main__":
    main()

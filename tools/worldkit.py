"""
The painter's kit behind tools/make_worlds.py: noise, light, and the 3D sea
of clouds. numpy only (and pillow for the files).

Everything works in linear light, 0..1 and above, and is brought down to
the screen at the end (tone(), with a little grain so gradients never band).
"""
import numpy as np

# ------------------------------------------------------------------ colour


def hexc(h):
    h = h.lstrip("#")
    return np.array([int(h[i:i + 2], 16) / 255.0 for i in (0, 2, 4)], dtype=np.float32)


def lin(h):
    """A hex colour in linear light."""
    c = hexc(h)
    return np.where(c <= 0.04045, c / 12.92, ((c + 0.055) / 1.055) ** 2.4).astype(np.float32)


def to_srgb(c):
    c = np.clip(c, 0, 1)
    return np.where(c <= 0.0031308, c * 12.92, 1.055 * np.power(c, 1 / 2.4) - 0.055).astype(np.float32)


def tone(rgb, exposure=1.0, white=1.6, knee=0.7):
    """Linear light to display. Values under [knee] pass as they are, so
    colours keep their saturation; above it they roll off smoothly towards
    1 instead of clipping."""
    x = np.maximum(rgb * exposure, 0)
    span = 1.0 - knee
    over = knee + span * (1 - np.exp(-(x - knee) / span))
    return to_srgb(np.where(x < knee, x, over))


def grain(rgb, rng, amount=1.0 / 255):
    """Film grain a little under one step of 8 bits: no banding in the gradients."""
    n = (rng.random(rgb.shape[:2], dtype=np.float32) + rng.random(rgb.shape[:2], dtype=np.float32) - 1.0)
    return rgb + n[..., None] * amount * 1.5


def smoothstep(e0, e1, x):
    t = np.clip((x - e0) / (e1 - e0), 0.0, 1.0)
    return t * t * (3 - 2 * t)


def ramp(t, stops, linear=True):
    """Colours along t (0..1): stops = [(pos, '#hex'), ...], mixed in linear light."""
    pos = np.array([p for p, _ in stops], np.float32)
    cols = np.stack([(lin(c) if linear else hexc(c)) for _, c in stops])
    t = np.clip(t, 0, 1)
    return np.stack([np.interp(t, pos, cols[:, k]) for k in range(3)], axis=-1).astype(np.float32)


# ------------------------------------------------------------------- blur


def _box1(a, r, axis):
    if r < 1:
        return a
    n = a.shape[axis]
    c = np.cumsum(a, axis=axis, dtype=np.float64)
    pad = [(0, 0)] * a.ndim
    pad[axis] = (1, 0)
    c = np.pad(c, pad)
    hi = np.take(c, np.clip(np.arange(n) + r + 1, 0, n), axis=axis)
    lo = np.take(c, np.clip(np.arange(n) - r, 0, n), axis=axis)
    cnt = (np.clip(np.arange(n) + r + 1, 0, n) - np.clip(np.arange(n) - r, 0, n)).astype(np.float64)
    shape = [1] * a.ndim
    shape[axis] = n
    return ((hi - lo) / cnt.reshape(shape)).astype(np.float32)


def blur(a, r, axes=(0, 1)):
    """About a Gaussian of radius r: three box blurs each way."""
    r = int(max(0, round(r / 1.7)))
    for _ in range(3):
        for ax in axes:
            a = _box1(a, r, ax)
    return a


def bloom(rgb, scale, strength=0.6, threshold=0.55):
    """Light that bleeds: what is brighter than [threshold], spread wide and narrow."""
    lum = rgb.max(axis=-1)
    hot = rgb * smoothstep(threshold, threshold + 0.6, lum)[..., None]
    out = rgb.copy()
    for r, k in ((6, 0.45), (22, 0.35), (60, 0.25)):
        out += blur(hot, r * scale) * (k * strength)
    return out


# ------------------------------------------------------------------ noise


def _hash(ix, iz, seed):
    """Integer lattice to 0..1, three independent numbers per cell."""
    h = (ix.astype(np.int64) * 374761393 + iz.astype(np.int64) * 668265263 + seed * 1442695041) & 0xFFFFFFFF
    out = []
    for k in range(3):
        h = ((h ^ (h >> 13)) * 1274126177) & 0xFFFFFFFF
        h = (h ^ (h >> 16)) & 0xFFFFFFFF
        out.append((h & 0xFFFFFF).astype(np.float32) / 16777216.0)
        h = (h + 0x9E3779B9 * (k + 1)) & 0xFFFFFFFF
    return out


def perlin(x, z, seed):
    """Gradient noise at any points, about -0.7..0.7."""
    x0 = np.floor(x)
    z0 = np.floor(z)
    fx = (x - x0).astype(np.float32)
    fz = (z - z0).astype(np.float32)
    x0 = x0.astype(np.int64)
    z0 = z0.astype(np.int64)

    def grad(ix, iz, dx, dz):
        a = _hash(ix, iz, seed)[0] * np.float32(6.2831853)
        return np.cos(a) * dx + np.sin(a) * dz

    ux = fx * fx * fx * (fx * (fx * 6 - 15) + 10)
    uz = fz * fz * fz * (fz * (fz * 6 - 15) + 10)
    n00 = grad(x0, z0, fx, fz)
    n10 = grad(x0 + 1, z0, fx - 1, fz)
    n01 = grad(x0, z0 + 1, fx, fz - 1)
    n11 = grad(x0 + 1, z0 + 1, fx - 1, fz - 1)
    a = n00 + (n10 - n00) * ux
    b = n01 + (n11 - n01) * ux
    return (a + (b - a) * uz).astype(np.float32)


def fbm2(x, z, octaves, seed, gain=0.5, lac=2.03):
    out = np.zeros(np.broadcast(x, z).shape, np.float32)
    amp, tot = 1.0, 0.0
    for o in range(octaves):
        out += perlin(x, z, seed + o * 101) * amp
        tot += amp
        amp *= gain
        x = x * lac + 17.3
        z = z * lac - 9.1
    return out / tot


def grid_fbm(h, w, cell, octaves, seed, gain=0.5, warp=0.0):
    """fbm over an image, [cell] px for its largest feature; optionally domain-warped."""
    y, x = np.mgrid[0:h, 0:w].astype(np.float32)
    x = x / cell
    y = y / cell
    if warp:
        wx = fbm2(x * 0.7, y * 0.7, 4, seed + 7)
        wy = fbm2(x * 0.7 + 5.2, y * 0.7 + 1.3, 4, seed + 13)
        x = x + wx * warp
        y = y + wy * warp
    return fbm2(x, y, octaves, seed, gain) * 0.5 + 0.5


def smax(a, b, k):
    """A smooth maximum: where two lobes meet, a soft fillet [k] wide, not a crease."""
    h = np.maximum(k - np.abs(a - b), 0.0) / k
    return np.maximum(a, b) + h * h * k * 0.25


def domes(x, z, scale, seed, rmin=0.55, rmax=0.95, lift=0.35, soft=0.16):
    """A field of round tops, one per cell of [scale]: the union of spheres
    seen from above, blended where they meet, 0 between them. Heights in
    world units."""
    gx = x / scale
    gz = z / scale
    cx = np.floor(gx).astype(np.int64)
    cz = np.floor(gz).astype(np.int64)
    best = np.zeros(gx.shape, np.float32)
    for dx in (-1, 0, 1):
        for dz in (-1, 0, 1):
            ix = cx + dx
            iz = cz + dz
            a, b, c = _hash(ix, iz, seed)
            px = ix + 0.15 + 0.7 * a
            pz = iz + 0.15 + 0.7 * b
            r = rmin + (rmax - rmin) * c
            d2 = (gx - px) ** 2 + (gz - pz) ** 2
            q = np.maximum(0.0, 1.0 - d2 / (r * r))
            # Softer than a sphere at its foot, so lobes meet without a seam.
            top = (r * np.power(q, 0.62) + lift * (c - 0.5) * q * q) * smoothstep(0.0, 0.08, q)
            best = smax(best, np.where(d2 < r * r, top, 0.0), soft)
    return best * scale


# --------------------------------------------------------------- the sea


class CloudSea:
    """A cumulus deck seen from just above, as the game's camera sees it:
    the horizon at [horizon] px, [f] px of focal length, the camera [cam_h]
    above the deck's mean. Heights come from stacked domes (big billows,
    their lobes, the lobes' lobes) on a slow swell with valleys between."""

    def __init__(self, seed, f, cam_h=1.0, big=1.15, valley=0.35, canyon=0.30, canyon_w=0.85):
        self.seed = seed
        self.f = f
        self.cam_h = cam_h
        self.big = big
        self.valley = valley
        self.canyon = canyon
        self.canyon_w = canyon_w

    def height(self, x, z, foot):
        """Deck height at (x, z); [foot] is a pixel's size there, so detail
        smaller than a few pixels fades instead of shimmering."""
        s = self.seed
        b = self.big
        # Broad swells, and where the deck rises and where it opens.
        h = fbm2(x / (b * 4.0), z / (b * 4.0), 2, s + 1) * self.valley * b
        # A wide, gentle dip under the path: the tiles float over the deep.
        wob = fbm2(z / (b * 6.0), np.full_like(z, 3.7), 2, s + 5) * self.canyon_w * 0.6
        h = h - self.canyon * b * np.exp(-((x - wob) / self.canyon_w) ** 2) * smoothstep(0.2, 1.4, z)
        # Some billows grow big, some stay small: no two stretches alike.
        act = 0.62 + 0.38 * smoothstep(-0.3, 0.3, fbm2(x / (b * 2.4) + 40.0, z / (b * 2.4), 2, s + 3))
        for k, (sc, w, rmin, rmax, lift) in enumerate((
                (b * 1.00, 0.70, 0.62, 0.95, 0.30),
                (b * 0.45, 0.55, 0.58, 0.92, 0.30),
                (b * 0.21, 0.36, 0.52, 0.90, 0.25))):
            fade = np.clip((sc / np.maximum(foot, 1e-6) - 4.0) / 8.0, 0, 1)
            h = h + domes(x, z, sc, s + 11 * (k + 1), rmin, rmax, lift) * w * fade * (act if k == 0 else 1.0)
        # A soft billow over it all, so no lobe is a perfect sphere.
        sc = b * 0.10
        fade = np.clip((sc / np.maximum(foot, 1e-6) - 4.0) / 8.0, 0, 1)
        h = h + fbm2(x / sc, z / sc, 2, s + 99) * sc * 0.15 * fade
        return h - b * 0.75

    def render(self, width, top, bottom, horizon, z_far=60.0, steps=2400, cx=None):
        """Per pixel of rows [top, bottom): where the ray from the camera first
        meets the deck. Returns a dict of buffers (x, z, h, nx, ny, nz, hit)."""
        f = self.f
        cx = width / 2 if cx is None else cx
        cols = (np.arange(width, dtype=np.float32) - cx + 0.5) / f
        # Depths from near to far, packed close where the deck is near.
        z_near = f * self.cam_h * 0.55 / max(1.0, bottom - horizon)
        zs = (z_near * (z_far / z_near) ** (np.arange(steps, dtype=np.float32) / (steps - 1))).astype(np.float32)
        ymin = np.full(width, np.inf, np.float32)
        run = np.empty((steps, width), np.float32)
        chunk = 200
        for i0 in range(0, steps, chunk):
            z = zs[i0:i0 + chunk, None]
            x = cols[None, :] * z
            foot = z / f
            hh = self.height(x, np.broadcast_to(z, x.shape), np.broadcast_to(foot, x.shape))
            y = horizon + f * (self.cam_h - hh) / z
            for k in range(y.shape[0]):
                ymin = np.minimum(ymin, y[k])
                run[i0 + k] = ymin
        rows = np.arange(top, bottom, dtype=np.float32) + 0.5
        idx = np.empty((bottom - top, width), np.int64)
        for c in range(width):
            # First depth whose running top is at or above the row.
            idx[:, c] = np.searchsorted(-run[:, c], -rows, side="left")
        hit = idx < steps
        zi = np.minimum(idx, steps - 1)
        yy = np.broadcast_to(rows[:, None], idx.shape)
        cc = np.broadcast_to(cols[None, :], idx.shape)
        # Between the last step above the deck and the first in it: halve the
        # gap until the meeting point is found to well under a pixel.
        lo = np.where(idx > 0, zs[np.maximum(idx - 1, 0)], zs[0] * 0.5)
        hi = zs[zi]
        sel = hit
        lo_s, hi_s, y_s, c_s = lo[sel], hi[sel], yy[sel], cc[sel]
        for _ in range(9):
            mid = 0.5 * (lo_s + hi_s)
            ray = self.cam_h - (y_s - horizon) * mid / f
            under = ray <= self.height(c_s * mid, mid, mid / f)
            hi_s = np.where(under, mid, hi_s)
            lo_s = np.where(under, lo_s, mid)
        z = np.full(idx.shape, z_far, np.float32)
        z[sel] = hi_s
        x = cc * z
        ray_h = self.cam_h - (yy - horizon) * z / f
        foot = z / f
        e = np.maximum(foot * 4.0, self.big * 0.02)
        h0 = self.height(x, z, foot)
        hx = self.height(x + e, z, foot)
        hz = self.height(x, z + e, foot)
        nx = -(hx - h0) / e
        nz = -(hz - h0) / e
        ny = np.ones_like(nx)
        n = np.sqrt(nx * nx + ny * ny + nz * nz)
        # The lobes stand out from their own smoothed deck: that is what catches light.
        coarse = self.height(x, z, np.maximum(foot, self.big * 0.21 / 4.0))
        mid = self.height(x, z, np.maximum(foot, self.big * 0.45 / 4.0))
        broad = self.height(x, z, np.maximum(foot, self.big * 1.0 / 4.0))
        return dict(x=x, z=z, h=np.where(hit, ray_h, -1.0), nx=nx / n, ny=ny / n, nz=nz / n,
                    hit=hit, rows=yy, relief=h0 - coarse, ao=h0 - mid, swell=h0 - broad)

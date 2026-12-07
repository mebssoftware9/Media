"""
The painter's kit behind tools/make_worlds.py: colour, blur, light and noise.
numpy only (and pillow for the files).

Colours are mixed in display space, 0..1 and above, the way a painter mixes
them: a glow added to a dark sky stays a glow, not a grey veil. tone() brings
it all to the screen at the end, rolling off what goes over without losing
its hue, and grain() keeps gradients from banding.
"""
import numpy as np

# ------------------------------------------------------------------ colour


def hexc(h):
    h = h.lstrip("#")
    return np.array([int(h[i:i + 2], 16) / 255.0 for i in (0, 2, 4)], dtype=np.float32)


def tone(rgb, exposure=1.0, knee=0.82):
    """Values under [knee] pass as they are; above it they roll off smoothly
    towards 1 instead of clipping. The brightest channel sets the roll-off and
    the others follow it, so a hot pink stays pink; only light far past white
    burns towards white."""
    x = np.maximum(rgb * exposure, 0)
    span = 1.0 - knee
    m = x.max(axis=-1, keepdims=True)
    mt = np.where(m < knee, m, knee + span * (1 - np.exp(-(m - knee) / span)))
    out = x * (mt / np.maximum(m, 1e-6))
    burn = np.clip((m - 1.0) / 1.5, 0, 1) ** 2 * 0.6
    return np.clip(out + (mt - out) * burn, 0, 1).astype(np.float32)


def grain(rgb, rng, amount=1.0 / 255):
    """Film grain a little under one step of 8 bits: no banding in the gradients."""
    n = (rng.random(rgb.shape[:2], dtype=np.float32) + rng.random(rgb.shape[:2], dtype=np.float32) - 1.0)
    return rgb + n[..., None] * amount * 1.5


def smoothstep(e0, e1, x):
    t = np.clip((x - e0) / (e1 - e0), 0.0, 1.0)
    return t * t * (3 - 2 * t)


def ramp(t, stops):
    """Colours along t (0..1): stops = [(pos, '#hex'), ...]."""
    pos = np.array([p for p, _ in stops], np.float32)
    cols = np.stack([hexc(c) for _, c in stops])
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


def value_fbm(h, w, cell, octaves, rng, gain=0.5):
    """Value noise over an image, [cell] px for its largest feature: soft
    rounded blobs, cheap at any size. 0..1."""
    out = np.zeros((h, w), np.float32)
    amp, tot = 1.0, 0.0
    for _ in range(octaves):
        c = max(2, int(cell))
        g = rng.random((h // c + 3, w // c + 3)).astype(np.float32)
        y = np.arange(h, dtype=np.float32) / c
        x = np.arange(w, dtype=np.float32) / c
        y0, x0 = y.astype(int), x.astype(int)
        fy, fx = y - y0, x - x0
        fy, fx = fy * fy * (3 - 2 * fy), fx * fx * (3 - 2 * fx)
        top = g[y0][:, x0] + (g[y0][:, x0 + 1] - g[y0][:, x0]) * fx[None, :]
        bot = g[y0 + 1][:, x0] + (g[y0 + 1][:, x0 + 1] - g[y0 + 1][:, x0]) * fx[None, :]
        out += (top + (bot - top) * fy[:, None]) * amp
        tot += amp
        amp *= gain
        cell /= 2
    return out / tot

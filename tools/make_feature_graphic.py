#!/usr/bin/env python3
"""
Hopsody's Play Store feature graphic: store/feature_graphic.png, 1024 x 500.

    python3 tools/make_feature_graphic.py      (needs node and Playwright's Chromium)

The game in one still: a path of neon slabs running away into a violet night,
the orb mid-hop between two of them with its streak behind it, ripples where
it last landed. Beside it the name in Fraunces and the line in Inter, the
app's own fonts. Drawn by Chromium at twice the size and scaled down; Play
asks for a 24-bit PNG with no transparency, which is what this writes. The
text keeps more than 50 px from every edge.
"""
import base64
import math
import os
import subprocess
import tempfile

from PIL import Image

FONTS = "app/src/main/res/font/"
OUT = "store/feature_graphic.png"
W, H = 1024, 500
LANES = ["#3D7BFF", "#8B5CF6", "#F5A524", "#22D3EE"]


def font(name):
    with open(FONTS + name, "rb") as fh:
        return base64.b64encode(fh.read()).decode()


def scene():
    """Slabs on a path into the distance, in perspective; the orb between two."""
    vx, vy = 300, 175                 # vanishing point
    near_y, near_w = 470, 260         # the nearest slab's front edge and width
    parts = []
    # Slabs at depths z (1 near .. far), lanes alternating.
    slabs = [(1.0, 0.10, 0), (1.55, -0.55, 1), (2.2, 0.45, 2), (3.1, -0.15, 3), (4.3, 0.55, 0), (5.9, -0.45, 1), (8.0, 0.2, 2)]
    tops = []
    for z, lx, lane in reversed(slabs):
        k = 1.0 / z
        y = vy + (near_y - vy) * k
        w = near_w * k
        d = 34 * k                     # depth of the top face, on screen
        cx = vx + lx * 300 * k
        c = LANES[lane]
        a = max(0.35, min(1.0, 1.25 - z * 0.11))
        top = [(cx - w * 0.42, y - d), (cx + w * 0.42, y - d), (cx + w / 2, y), (cx - w / 2, y)]
        front = [(cx - w / 2, y), (cx + w / 2, y), (cx + w * 0.48, y + 9 * k + 2), (cx - w * 0.48, y + 9 * k + 2)]
        pts = lambda p: " ".join(f"{x:.1f},{yy:.1f}" for x, yy in p)
        parts.append(f'<ellipse cx="{cx:.1f}" cy="{y + 6 * k:.1f}" rx="{w * 0.75:.1f}" ry="{18 * k:.1f}" fill="{c}" fill-opacity="{0.22 * a:.2f}" filter="url(#soft)"/>')
        parts.append(f'<polygon points="{pts(front)}" fill="{c}" fill-opacity="{0.45 * a:.2f}"/>')
        parts.append(f'<polygon points="{pts(top)}" fill="{c}" fill-opacity="{0.92 * a:.2f}"/>')
        parts.append(f'<line x1="{cx - w / 2:.1f}" y1="{y:.1f}" x2="{cx + w / 2:.1f}" y2="{y:.1f}" stroke="#FFFFFF" stroke-opacity="{0.7 * a:.2f}" stroke-width="{2.2 * k + 0.5:.1f}" stroke-linecap="round"/>')
        tops.append((z, cx, y - d / 2, w))
    tops.sort()
    (_, x0, y0, w0), (_, x1, y1, w1) = tops[0], tops[1]
    # Ripples on the slab it left.
    for r, a in ((0.36, 0.8), (0.55, 0.4)):
        parts.append(f'<ellipse cx="{x0:.1f}" cy="{y0:.1f}" rx="{w0 * r:.1f}" ry="{w0 * r * 0.16:.1f}" fill="none" stroke="#CFE0FF" stroke-opacity="{a}" stroke-width="3"/>')
    # The arc from that slab to the next; the orb 60% of the way.
    apex = min(y0, y1) - 170
    def arc(t):
        return (1 - t) ** 2 * x0 + 2 * t * (1 - t) * ((x0 + x1) / 2) + t * t * x1, (1 - t) ** 2 * y0 + 2 * t * (1 - t) * apex + t * t * y1
    t_orb = 0.56
    ox, oy = arc(t_orb)
    r = 34
    left, right = [], []
    n = 30
    for i in range(n + 1):
        t = 0.04 + (t_orb - 0.04) * i / n
        x, y = arc(t)
        x2, y2 = arc(t + 0.005)
        ln = math.hypot(x2 - x, y2 - y) or 1
        nx, ny = -(y2 - y) / ln, (x2 - x) / ln
        ww = 1 + (r * 0.85 - 1) * (i / n) ** 1.5
        left.append((x + nx * ww, y + ny * ww))
        right.append((x - nx * ww, y - ny * ww))
    sx, sy = arc(0.04)
    parts.append(f'<linearGradient id="tr" gradientUnits="userSpaceOnUse" x1="{sx:.1f}" y1="{sy:.1f}" x2="{ox:.1f}" y2="{oy:.1f}">'
                 '<stop offset="0" stop-color="#9DBBFF" stop-opacity="0"/><stop offset="1" stop-color="#9DBBFF" stop-opacity="0.7"/></linearGradient>')
    parts.append('<polygon fill="url(#tr)" points="' + " ".join(f"{x:.1f},{y:.1f}" for x, y in left + right[::-1]) + '"/>')
    # Its shadow on the path below, and the orb.
    parts.append(f'<ellipse cx="{ox:.1f}" cy="{(y0 + y1) / 2 + 10:.1f}" rx="{r * 0.9:.1f}" ry="{r * 0.22:.1f}" fill="#000000" fill-opacity="0.35" filter="url(#soft)"/>')
    parts.append(f'<circle cx="{ox:.1f}" cy="{oy:.1f}" r="{r * 2.6:.1f}" fill="url(#halo)"/>')
    parts.append(f'<circle cx="{ox:.1f}" cy="{oy:.1f}" r="{r}" fill="url(#orb)"/>')
    defs = (f'<radialGradient id="halo"><stop offset="0" stop-color="#7E8CFF" stop-opacity="0.55"/><stop offset="1" stop-color="#7E8CFF" stop-opacity="0"/></radialGradient>'
            f'<radialGradient id="orb" cx="0.36" cy="0.32" r="0.75"><stop offset="0" stop-color="#FFFFFF"/><stop offset="0.38" stop-color="#E4EEFF"/>'
            f'<stop offset="0.78" stop-color="#7CA6FF"/><stop offset="1" stop-color="#4369FF"/></radialGradient>'
            '<filter id="soft" x="-50%" y="-50%" width="200%" height="200%"><feGaussianBlur stdDeviation="8"/></filter>')
    return defs, "".join(parts)


def html():
    defs, body = scene()
    return f"""<html><head><meta charset="utf-8"><style>
@font-face {{ font-family: Fraunces; src: url(data:font/ttf;base64,{font('fraunces_variable.ttf')}); }}
@font-face {{ font-family: Inter; src: url(data:font/ttf;base64,{font('inter_variable.ttf')}); }}
body {{ margin: 0; }}
#c {{ position: relative; width: {W}px; height: {H}px; overflow: hidden;
     background: radial-gradient(ellipse 70% 90% at 30% 85%, #3A1F8F 0%, #161B52 45%, #060A1C 100%); }}
svg {{ position: absolute; left: 0; top: 0; }}
#t {{ position: absolute; left: 592px; top: 0; width: 382px; height: {H}px; display: flex; flex-direction: column; justify-content: center; }}
h1 {{ margin: 0; font-family: Fraunces; font-weight: 800; font-size: 76px; letter-spacing: 0.01em; line-height: 1;
      background: linear-gradient(180deg, #FFFFFF 0%, #CFE0FF 55%, #7AA2FF 100%); -webkit-background-clip: text; color: transparent; }}
p {{ margin: 18px 0 0; font-family: Inter; font-weight: 600; font-size: 23px; line-height: 1.3; color: #C9D6F5; }}
.k {{ margin-top: 22px; font-family: Inter; font-weight: 800; font-size: 15px; letter-spacing: 0.24em; color: #8FA6E8; }}
</style></head><body><div id="c">
<svg width="{W}" height="{H}" viewBox="0 0 {W} {H}"><defs>{defs}</defs>{body}</svg>
<div id="t"><h1>Hopsody</h1><p>Hop to the beat<br>through living worlds.</p><div class="k">EVERY BEAT · A LEAP</div></div>
</div></body></html>"""


RENDER_JS = r"""
const {chromium} = require('playwright');
(async () => {
  const [page, out] = process.argv.slice(2);
  const b = await chromium.launch();
  const p = await b.newPage({viewport: {width: %d, height: %d}, deviceScaleFactor: 2});
  await p.goto('file://' + page);
  await p.evaluate(() => document.fonts.ready);
  await p.locator('#c').screenshot({path: out});
  await b.close();
})();
""" % (W, H)


def main():
    tmp = tempfile.mkdtemp()
    with open(f"{tmp}/fg.html", "w") as fh:
        fh.write(html())
    with open(f"{tmp}/render.js", "w") as fh:
        fh.write(RENDER_JS)
    subprocess.run(["node", f"{tmp}/render.js", f"{tmp}/fg.html", f"{tmp}/fg.png"], cwd=tmp, check=True)
    os.makedirs("store", exist_ok=True)
    Image.open(f"{tmp}/fg.png").convert("RGB").resize((W, H), Image.LANCZOS).save(OUT, optimize=True)
    print("wrote " + OUT)


if __name__ == "__main__":
    main()

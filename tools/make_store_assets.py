#!/usr/bin/env python3
"""
Hopsody's Play listing, made from the game's own renders.

    ./gradlew :app:testDebugUnitTest -Pvia.store=1 --tests '*StoreAssets*'   (app/build/store/)
    python3 tools/make_store_assets.py                                       (needs ffmpeg and Pillow)

StoreAssets draws them with the game's own Board, HUD, worlds and menus;
this turns them into what Play asks for:

  store/screenshots/01-eclipse.png ...   8 phone screenshots, 1080 x 1920 (9:16),
                                         24-bit PNG, no alpha
  store/feature_graphic.png              1024 x 500, 24-bit PNG, no alpha
  store/video/hopsody-gameplay-9x16.mp4  the preview video, 1080 x 1920, 30 fps:
                                         five levels in play, each to its own song,
                                         then the orbs and Home
  store/video/hopsody-gameplay-16x9.mp4  the same, framed for a landscape player

Play takes the video as a YouTube link: upload one of these to YouTube
(public or unlisted, ads off) and paste its URL into the listing.
The icon, store/play_icon_512.png, comes from tools/make_icon.py.
"""
import os
import shutil
import subprocess
import sys
import tempfile

from PIL import Image, ImageDraw, ImageFilter, ImageFont

SRC = "app/build/store"
OUT = "store"
FPS = 30
FONTS = "app/src/main/res/font/"
SHOTS = [
    ("shot-1-eclipse", "01-eclipse"),
    ("shot-2-deep-impact", "02-deep-impact"),
    ("shot-3-mirage", "03-mirage"),
    ("shot-4-reactor", "04-reactor"),
    ("shot-5-aftershock", "05-aftershock"),
    ("shot-6-home", "06-home"),
    ("shot-7-levels", "07-levels"),
    ("shot-8-orbs", "08-orbs"),
]


def run(*args):
    r = subprocess.run(args, capture_output=True, text=True)
    if r.returncode != 0:
        sys.exit(f"{args[0]} failed:\n{r.stderr[-2000:]}")
    return r.stdout


def opaque(path):
    """Play wants no alpha: flatten onto the game's ground colour."""
    im = Image.open(path).convert("RGBA")
    bg = Image.new("RGBA", im.size, (3, 5, 12, 255))
    return Image.alpha_composite(bg, im).convert("RGB")


def screenshots():
    os.makedirs(f"{OUT}/screenshots", exist_ok=True)
    for src, name in SHOTS:
        im = opaque(f"{SRC}/{src}.png")
        assert im.size == (1080, 1920), (src, im.size)
        im.save(f"{OUT}/screenshots/{name}.png", optimize=True)
        print(f"  {OUT}/screenshots/{name}.png")


def feature_graphic():
    im = opaque(f"{SRC}/feature-2x.png").resize((1024, 500), Image.LANCZOS)
    im.save(f"{OUT}/feature_graphic.png", optimize=True)
    print(f"  {OUT}/feature_graphic.png")


def audio(tmp):
    """Each stretch's song under its frames, cut on the downbeats; the last fading out."""
    parts = []
    total = 0
    with open(f"{SRC}/video-audio.txt") as fh:
        rows = [line.rstrip("\n").split("\t") for line in fh if line.strip()]
    for i, row in enumerate(rows):
        song, start, frames = row[0], float(row[1]) / 1000, int(row[2])
        dur = frames / FPS
        total += frames
        fade = "afade=t=in:d=0.006," + (f"afade=t=out:st={dur - 2.2:.3f}:d=2.2" if len(row) > 3 and row[3] == "fade" else f"afade=t=out:st={dur - 0.015:.3f}:d=0.015")
        out = f"{tmp}/a{i}.wav"
        run("ffmpeg", "-y", "-loglevel", "error", "-ss", f"{start:.3f}", "-t", f"{dur:.4f}", "-i", song,
            "-af", fade, "-ar", "48000", "-ac", "2", out)
        parts.append(out)
    with open(f"{tmp}/list.txt", "w") as fh:
        fh.writelines(f"file '{p}'\n" for p in parts)
    run("ffmpeg", "-y", "-loglevel", "error", "-f", "concat", "-safe", "0", "-i", f"{tmp}/list.txt",
        "-af", "loudnorm=I=-14:TP=-1.5:LRA=11", "-ar", "48000", f"{tmp}/audio.wav")
    return f"{tmp}/audio.wav", total


def font(name, size):
    return ImageFont.truetype(FONTS + name, size)


def spaced(draw, xy, text, f, fill, spacing, anchor_center=None):
    """Text with letter spacing; centred on anchor_center if given."""
    widths = [draw.textlength(c, font=f) for c in text]
    w = sum(widths) + spacing * (len(text) - 1)
    x, y = xy
    if anchor_center is not None:
        x = anchor_center - w / 2
    for c, cw in zip(text, widths):
        draw.text((x, y), c, font=f, fill=fill)
        x += cw + spacing
    return w


def panels(tmp):
    """The landscape cut's sides: the title on the left, what is in the game on the right."""
    W, H = 656, 1080
    left = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    title = Image.open("app/src/main/res/drawable-nodpi/hopsody_title.webp").convert("RGBA")
    tw = 540
    title = title.resize((tw, round(title.height * tw / title.width)), Image.LANCZOS)
    ty = 400
    left.alpha_composite(title, ((W - tw) // 2, ty))
    d = ImageDraw.Draw(left)
    cy = ty + title.height + 22
    w = spaced(d, (0, cy), "HOP TO THE BEAT", font("exo2_bold_italic.ttf", 34), (255, 255, 255, 255), 9, anchor_center=W / 2)
    for side in (-1, 1):
        x0 = W / 2 + side * (w / 2 + 18)
        x1 = x0 + side * 46
        d.line([(x0, cy + 22), (x1, cy + 22)], fill=(255, 255, 255, 200), width=3)

    right = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    d = ImageDraw.Draw(right)
    big = font("exo2_black_italic.ttf", 64)
    small = font("inter_variable.ttf", 32)
    rows = [("8 WORLDS", "each with its own song", (34, 211, 238)),
            ("3 DIFFICULTIES", "Easy, Normal and Hard", (255, 79, 216)),
            ("8 ORBS", "earned in play", (255, 200, 87))]
    y = 300
    for head, sub, col in rows:
        hw = d.textlength(head, font=big)
        d.text(((W - hw) / 2, y), head, font=big, fill=col + (255,))
        sw = d.textlength(sub, font=small)
        d.text(((W - sw) / 2, y + 82), sub, font=small, fill=(220, 218, 255, 255))
        y += 190
    glow_l = left.filter(ImageFilter.GaussianBlur(18))
    glow_r = right.filter(ImageFilter.GaussianBlur(18))
    out = []
    for name, im, glow in (("left", left, glow_l), ("right", right, glow_r)):
        shadow = Image.new("RGBA", im.size, (0, 0, 0, 0))
        shadow.putalpha(glow.getchannel("A").point(lambda a: int(a * 0.8)))
        Image.alpha_composite(shadow, im).save(f"{tmp}/{name}.png")
        out.append(f"{tmp}/{name}.png")
    return out


def video(tmp):
    os.makedirs(f"{OUT}/video", exist_ok=True)
    wav, frames = audio(tmp)
    src = f"{SRC}/video-frames.mp4"
    n = int(run("ffprobe", "-v", "error", "-count_frames", "-select_streams", "v:0", "-show_entries", "stream=nb_read_frames",
                "-of", "csv=p=0", src).strip())
    assert n == frames, f"video has {n} frames, its audio plan {frames}"
    portrait = f"{OUT}/video/hopsody-gameplay-9x16.mp4"
    run("ffmpeg", "-y", "-loglevel", "error", "-i", src, "-i", wav, "-map", "0:v", "-map", "1:a",
        "-c:v", "libx264", "-preset", "slow", "-crf", "16", "-pix_fmt", "yuv420p", "-profile:v", "high",
        "-c:a", "aac", "-b:a", "256k", "-movflags", "+faststart", "-shortest", portrait)
    print(f"  {portrait}")
    left, right = panels(tmp)
    landscape = f"{OUT}/video/hopsody-gameplay-16x9.mp4"
    graph = ("[0:v]split[a][b];"
             "[a]scale=1920:-2,crop=1920:1080:0:(ih-1080)*0.42,boxblur=36:3,eq=brightness=-0.28:saturation=1.15[bg];"
             "[b]scale=-2:1080[fg];"
             "[bg][fg]overlay=(W-w)/2:0[v1];[v1][2:v]overlay=0:0[v2];[v2][3:v]overlay=W-w:0,format=yuv420p[v]")
    run("ffmpeg", "-y", "-loglevel", "error", "-i", src, "-i", wav, "-loop", "1", "-i", left, "-loop", "1", "-i", right,
        "-filter_complex", graph, "-map", "[v]", "-map", "1:a", "-r", str(FPS),
        "-c:v", "libx264", "-preset", "slow", "-crf", "17", "-profile:v", "high",
        "-c:a", "aac", "-b:a", "256k", "-movflags", "+faststart", "-shortest", landscape)
    print(f"  {landscape}")


def main():
    if not os.path.isdir(SRC):
        sys.exit(f"{SRC} is missing: render it first (see the top of this file)")
    if not shutil.which("ffmpeg"):
        sys.exit("ffmpeg is needed")
    tmp = tempfile.mkdtemp()
    try:
        screenshots()
        feature_graphic()
        video(tmp)
    finally:
        shutil.rmtree(tmp, ignore_errors=True)


if __name__ == "__main__":
    main()

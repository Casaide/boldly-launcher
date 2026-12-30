"""Fit tall phone screenshots into Play's 9:16: each screen with rounded
corners and a soft shadow, centred on Boldly's paper (light) or night (dark).

    python3 launcher/tools/frame.py screens/out screens/out/play
Pictures named *-dark-* get the night background.
"""
import sys
from pathlib import Path
from PIL import Image, ImageDraw, ImageFilter

W, H = 1440, 2560
PAPER, NIGHT = (247, 245, 240), (19, 24, 44)


def rounded(im, r):
    mask = Image.new("L", im.size, 0)
    ImageDraw.Draw(mask).rounded_rectangle((0, 0, *im.size), r, fill=255)
    im.putalpha(mask)
    return im


def frame(src, dst):
    dark = "-dark-" in src.name
    screen = Image.open(src).convert("RGB")
    h = H - 260
    w = round(screen.width * h / screen.height)
    screen = rounded(screen.resize((w, h), Image.LANCZOS).convert("RGBA"), 64)
    out = Image.new("RGB", (W, H), NIGHT if dark else PAPER)
    x, y = (W - w) // 2, (H - h) // 2
    shadow = Image.new("RGBA", (W, H), (0, 0, 0, 0))
    ImageDraw.Draw(shadow).rounded_rectangle((x, y + 18, x + w, y + h + 18), 64, fill=(0, 0, 0, 110 if dark else 60))
    out.paste(shadow.filter(ImageFilter.GaussianBlur(36)), (0, 0), shadow.filter(ImageFilter.GaussianBlur(36)))
    out.paste(screen, (x, y), screen)
    out.save(dst, optimize=True)


src, dst = Path(sys.argv[1]), Path(sys.argv[2])
dst.mkdir(parents=True, exist_ok=True)
for f in sorted(src.glob("[0-9]-*.png")):
    frame(f, dst / f.name)
    print("framed", f.name)

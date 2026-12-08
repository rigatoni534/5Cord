#!/usr/bin/env python3
"""Generate the PNG launcher icons (Android 5 launchers handle PNG best)."""
import os
from PIL import Image, ImageDraw, ImageFont

ROOT = os.path.join(os.path.dirname(__file__), "..")
FONT = "/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf"

def icon(size):
    s = size * 4  # supersample
    im = Image.new("RGBA", (s, s), (0, 0, 0, 0))
    d = ImageDraw.Draw(im)
    pad = s * 0.06
    d.rounded_rectangle([pad, pad, s - pad, s - pad], radius=s * 0.24, fill=(88, 101, 242, 255))
    # speech-bubble tail
    d.polygon([(s * 0.30, s * 0.80), (s * 0.30, s * 0.97), (s * 0.48, s * 0.80)], fill=(88, 101, 242, 255))
    f = ImageFont.truetype(FONT, int(s * 0.62))
    t = "5"
    b = d.textbbox((0, 0), t, font=f)
    w, h = b[2] - b[0], b[3] - b[1]
    d.text(((s - w) / 2 - b[0], (s - h) / 2 - b[1] - s * 0.02), t, font=f, fill=(255, 255, 255, 255))
    return im.resize((size, size), Image.LANCZOS)

for name, px in [("mdpi", 48), ("hdpi", 72), ("xhdpi", 96), ("xxhdpi", 144), ("xxxhdpi", 192)]:
    d = os.path.join(ROOT, "app", "src", "main", "res", "mipmap-" + name)
    os.makedirs(d, exist_ok=True)
    icon(px).save(os.path.join(d, "ic_launcher.png"), optimize=True)
print("icons written")

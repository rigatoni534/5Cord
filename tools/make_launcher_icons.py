#!/usr/bin/env python3
"""Render 5Cord's alternate launcher icons into res/mipmap-*/ic_launcher_<style>.png.

Styles (the Classic icon is the existing ic_launcher.png):
  touchwiz  glossy Galaxy-era icon: blue gradient, shine, rim and drop shadow
  material  Material Design 1 product icon: flat circle with a long shadow
  dark      black rounded square, blurple 5
  light     white rounded square, blurple 5

Usage: python3 tools/make_launcher_icons.py   (needs Pillow and DejaVu Sans Bold)
"""
import os
from PIL import Image, ImageDraw, ImageFilter, ImageFont, ImageChops

ROOT = os.path.join(os.path.dirname(__file__), "..", "app", "src", "main", "res")
SIZES = {"mdpi": 48, "hdpi": 72, "xhdpi": 96, "xxhdpi": 144, "xxxhdpi": 192}
S = 1024
FONT = "/usr/share/fonts/truetype/dejavu/DejaVuSans-Bold.ttf"
BLURPLE = (88, 101, 242, 255)


def font(size):
    return ImageFont.truetype(FONT, size)


def glyph_mask(size_frac=0.58, dy=0.0, text="5"):
    """A centered '5' as an L mask."""
    m = Image.new("L", (S, S), 0)
    d = ImageDraw.Draw(m)
    f = font(int(S * size_frac))
    l, t, r, b = d.textbbox((0, 0), text, font=f)
    x = (S - (r - l)) / 2 - l
    y = (S - (b - t)) / 2 - t + dy * S
    d.text((x, y), text, font=f, fill=255)
    return m


def rounded_mask(inset, radius):
    m = Image.new("L", (S, S), 0)
    ImageDraw.Draw(m).rounded_rectangle([inset, inset, S - inset, S - inset], radius=radius, fill=255)
    return m


def vertical_gradient(top, bottom):
    g = Image.new("RGBA", (S, S))
    px = g.load()
    for y in range(S):
        t = y / (S - 1)
        c = tuple(int(top[i] + (bottom[i] - top[i]) * t) for i in range(4))
        for x in range(S):
            px[x, y] = c
    return g


def drop_shadow(mask, offset, blur, alpha):
    sh = Image.new("RGBA", (S, S), (0, 0, 0, 0))
    a = mask.point(lambda v: v * alpha // 255)
    shifted = Image.new("L", (S, S), 0)
    shifted.paste(a, (0, offset))
    sh.putalpha(shifted.filter(ImageFilter.GaussianBlur(blur)))
    return sh


def touchwiz():
    inset, radius = int(S * 0.08), int(S * 0.2)
    shape = rounded_mask(inset, radius)
    out = Image.new("RGBA", (S, S), (0, 0, 0, 0))
    out.alpha_composite(drop_shadow(shape, int(S * 0.022), S * 0.02, 110))
    body = vertical_gradient((96, 200, 255, 255), (16, 98, 196, 255))
    body.putalpha(shape)
    out.alpha_composite(body)
    # rim: a light edge that fades toward the bottom
    rim = Image.new("L", (S, S), 0)
    ImageDraw.Draw(rim).rounded_rectangle([inset, inset, S - inset, S - inset], radius=radius,
                                          outline=255, width=int(S * 0.012))
    fade = vertical_gradient((255, 255, 255, 150), (255, 255, 255, 20))
    fade.putalpha(ImageChops.multiply(rim, fade.split()[3]))
    out.alpha_composite(fade)
    # the 5, white with a soft dark shadow
    g = glyph_mask(0.56, 0.01)
    out.alpha_composite(drop_shadow(g, int(S * 0.018), S * 0.012, 120))
    white = Image.new("RGBA", (S, S), (255, 255, 255, 255))
    white.putalpha(g)
    out.alpha_composite(white)
    # gloss: a bright ellipse over the top half, clipped to the icon
    gloss = Image.new("L", (S, S), 0)
    ImageDraw.Draw(gloss).ellipse([int(-S * 0.25), int(-S * 0.62), int(S * 1.25), int(S * 0.5)], fill=255)
    gloss = ImageChops.multiply(gloss, shape)
    shine = vertical_gradient((255, 255, 255, 130), (255, 255, 255, 18))
    shine.putalpha(ImageChops.multiply(gloss, shine.split()[3]))
    out.alpha_composite(shine)
    return out


def material():
    out = Image.new("RGBA", (S, S), (0, 0, 0, 0))
    r = int(S * 0.42)
    cx, cy = S // 2, int(S * 0.48)
    circle = Image.new("L", (S, S), 0)
    ImageDraw.Draw(circle).ellipse([cx - r, cy - r, cx + r, cy + r], fill=255)
    out.alpha_composite(drop_shadow(circle, int(S * 0.016), S * 0.012, 90))
    body = Image.new("RGBA", (S, S), BLURPLE)
    body.putalpha(circle)
    out.alpha_composite(body)
    # long shadow at 45° from the glyph, clipped to the circle
    g = glyph_mask(0.5, -0.02)
    long = Image.new("L", (S, S), 0)
    step = max(1, S // 400)
    for i in range(0, S, step):
        moved = Image.new("L", (S, S), 0)
        moved.paste(g, (i, i))  # shift without wrapping around the edges
        long = ImageChops.lighter(long, moved.point(lambda v: 255 if v > 0 else 0))
        if i > S * 0.7:
            break
    long = ImageChops.multiply(long, circle)
    shade = Image.new("RGBA", (S, S), (20, 24, 70, 255))
    shade.putalpha(long.point(lambda v: v * 70 // 255))
    out.alpha_composite(shade)
    # bottom half a touch darker, like MD1 product icons' lighting
    tint = Image.new("L", (S, S), 0)
    ImageDraw.Draw(tint).rectangle([0, cy, S, S], fill=28)
    dark = Image.new("RGBA", (S, S), (0, 0, 0, 255))
    dark.putalpha(ImageChops.multiply(tint, circle))
    out.alpha_composite(dark)
    white = Image.new("RGBA", (S, S), (255, 255, 255, 255))
    white.putalpha(g)
    out.alpha_composite(white)
    return out


def flat(bg, fg, border, shadow):
    inset, radius = int(S * 0.08), int(S * 0.2)
    shape = rounded_mask(inset, radius)
    out = Image.new("RGBA", (S, S), (0, 0, 0, 0))
    if shadow:
        out.alpha_composite(drop_shadow(shape, int(S * 0.018), S * 0.016, shadow))
    body = Image.new("RGBA", (S, S), bg)
    body.putalpha(shape)
    out.alpha_composite(body)
    ring = Image.new("L", (S, S), 0)
    ImageDraw.Draw(ring).rounded_rectangle([inset, inset, S - inset, S - inset], radius=radius,
                                           outline=255, width=int(S * 0.014))
    edge = Image.new("RGBA", (S, S), border)
    edge.putalpha(ring)
    out.alpha_composite(edge)
    g = glyph_mask(0.56, 0.01)
    col = Image.new("RGBA", (S, S), fg)
    col.putalpha(g)
    out.alpha_composite(col)
    return out


STYLES = {
    "touchwiz": touchwiz,
    "material": material,
    "dark": lambda: flat((17, 18, 20, 255), BLURPLE, (43, 45, 49, 255), 90),
    "light": lambda: flat((255, 255, 255, 255), BLURPLE, (218, 221, 226, 255), 70),
}

if __name__ == "__main__":
    for name, make in STYLES.items():
        big = make()
        for dens, px in SIZES.items():
            d = os.path.join(ROOT, "mipmap-" + dens)
            os.makedirs(d, exist_ok=True)
            big.resize((px, px), Image.LANCZOS).save(os.path.join(d, "ic_launcher_%s.png" % name), optimize=True)
        print("made", name)

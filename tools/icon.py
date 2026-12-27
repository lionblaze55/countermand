#!/usr/bin/env python3
"""
Makes the app icon and the website's icons from a picture of the Walker Tank drawn by the game itself.

    ./gradlew :desktop:run          # writes desktop/out/model-tank.png, the tank with nothing behind it
    python3 tools/icon.py           # needs Pillow and cairocffi

Android's adaptive icon is two layers of 108 x 108 dp, of which only the middle 66 dp is sure to show:
the background (night sky, a glowing hex tile) and the foreground (the tank standing on it).
"""
import math
from pathlib import Path

import cairocffi as cairo
from PIL import Image, ImageFilter

ROOT = Path(__file__).resolve().parent.parent
RES = ROOT / "app/src/main/res"
BLUE = (0x2F / 255, 0x9B / 255, 1.0)


def hexagon(ctx, cx, cy, r, squash=1.0):
    for i in range(6):
        a = math.radians(60 * i + 30)
        (ctx.move_to if i == 0 else ctx.line_to)(cx + math.cos(a) * r, cy + math.sin(a) * r * squash)
    ctx.close_path()


def background(n):
    """Night-blue ground with a tile seen from the game's steep camera, lit along its edge."""
    s = cairo.ImageSurface(cairo.FORMAT_ARGB32, n, n); c = cairo.Context(s)
    g = cairo.RadialGradient(n * 0.5, n * 0.42, 0, n * 0.5, n * 0.5, n * 0.75)
    g.add_color_stop_rgb(0, 0x22 / 255, 0x36 / 255, 0x4B / 255); g.add_color_stop_rgb(1, 0x0A / 255, 0x10 / 255, 0x16 / 255)
    c.set_source(g); c.paint()
    cx, cy, r, sq = n * 0.5, n * 0.585, n * 0.265, 0.62
    # the tile's side, then its top
    hexagon(c, cx, cy + n * 0.022, r, sq); c.set_source_rgb(0x0B / 255, 0x12 / 255, 0x1A / 255); c.fill()
    hexagon(c, cx, cy, r, sq)
    t = cairo.LinearGradient(0, cy - r * sq, 0, cy + r * sq); t.add_color_stop_rgb(0, 0x2A / 255, 0x3D / 255, 0x52 / 255); t.add_color_stop_rgb(1, 0x1A / 255, 0x28 / 255, 0x38 / 255)
    c.set_source(t); c.fill()
    for width, alpha in ((n * 0.035, 0.10), (n * 0.02, 0.22), (n * 0.008, 1.0)):   # a glow, then the bright line
        hexagon(c, cx, cy, r * 0.93, sq); c.set_source_rgba(*BLUE, alpha); c.set_line_width(width); c.set_line_join(cairo.LINE_JOIN_ROUND); c.stroke()
    return Image.frombuffer("RGBA", (n, n), bytes(s.get_data()), "raw", "BGRA", 0, 1).convert("RGBA")


def foreground(n):
    """The tank, standing on the tile, with a soft shadow under it."""
    tank = Image.open(ROOT / "desktop/out/model-tank.png").convert("RGBA")
    tank = tank.crop(tank.getbbox())
    w = int(n * 0.47); tank = tank.resize((w, int(tank.height * w / tank.width)), Image.LANCZOS)
    out = Image.new("RGBA", (n, n), (0, 0, 0, 0))
    x, y = (n - tank.width) // 2, int(n * 0.6) - tank.height + int(tank.height * 0.16)
    shadow = Image.new("RGBA", (n, n), (0, 0, 0, 0)); blob = Image.new("L", (n, n), 0)
    from PIL import ImageDraw
    ImageDraw.Draw(blob).ellipse([n * 0.33, n * 0.555, n * 0.67, n * 0.655], fill=150)
    shadow.putalpha(blob.filter(ImageFilter.GaussianBlur(n * 0.018))); out.alpha_composite(shadow)
    out.alpha_composite(tank, (x, y))
    return out


def main():
    n = 432   # 108 dp at xxxhdpi
    bg, fg = background(n), foreground(n)
    (RES / "mipmap-xxxhdpi").mkdir(parents=True, exist_ok=True)
    bg.convert("RGB").save(RES / "mipmap-xxxhdpi/ic_launcher_bg.png"); fg.save(RES / "mipmap-xxxhdpi/ic_launcher_fg.png")
    # the website's icons: both layers, cut to the middle that a phone shows, with rounded corners
    full = Image.alpha_composite(bg, fg); k = int(n * 0.16); full = full.crop((k, k, n - k, n - k))
    for size, name in ((192, "icon.png"), (64, "favicon.png")):
        big = full.resize((size * 4, size * 4), Image.LANCZOS); mask = Image.new("L", big.size, 0)
        from PIL import ImageDraw
        ImageDraw.Draw(mask).rounded_rectangle([0, 0, big.width - 1, big.height - 1], radius=big.width * 0.22, fill=255)
        big.putalpha(mask); big.resize((size, size), Image.LANCZOS).save(ROOT / "site/assets" / name)
    full.resize((512, 512), Image.LANCZOS).save(ROOT / "desktop/out/icon-preview.png")
    print("wrote the launcher layers and the site icons")


if __name__ == "__main__":
    main()

#!/usr/bin/env python3
"""Generate AR View launcher icons (legacy PNG + adaptive foreground).

Run from the project root:
    python tools/make_icons.py
"""
from pathlib import Path

import numpy as np
from PIL import Image, ImageDraw, ImageFilter

ROOT = Path(__file__).resolve().parent.parent
RES = ROOT / "app" / "src" / "main" / "res"

S = 1024

DENSITIES = {
    "mdpi": 1.0,
    "hdpi": 1.5,
    "xhdpi": 2.0,
    "xxhdpi": 3.0,
    "xxxhdpi": 4.0,
}

BG_TOP = (10, 15, 34)
BG_BOTTOM = (23, 19, 47)
CYAN = (92, 225, 230)
VIOLET = (139, 124, 255)
PINK = (255, 92, 200)


def vertical_gradient(size, top, bottom):
    w, h = size
    t = np.linspace(0.0, 1.0, h, dtype=np.float32)[:, None, None]
    top = np.array(top, dtype=np.float32)[None, None, :]
    bottom = np.array(bottom, dtype=np.float32)[None, None, :]
    arr = top * (1.0 - t) + bottom * t
    arr = np.repeat(arr, w, axis=1)
    return Image.fromarray(np.clip(arr, 0, 255).astype(np.uint8), "RGB")


def radial_layer(size, center, radius, color, peak_alpha, power=2.0):
    w, h = size
    yy, xx = np.mgrid[0:h, 0:w].astype(np.float32)
    d = np.sqrt((xx - center[0]) ** 2 + (yy - center[1]) ** 2) / radius
    a = np.clip(1.0 - d, 0.0, 1.0) ** power * peak_alpha
    out = np.zeros((h, w, 4), dtype=np.float32)
    out[..., 0] = color[0]
    out[..., 1] = color[1]
    out[..., 2] = color[2]
    out[..., 3] = a
    return Image.fromarray(np.clip(out, 0, 255).astype(np.uint8), "RGBA")


def diagonal_gradient(size, left, right):
    w, h = size
    yy, xx = np.mgrid[0:h, 0:w].astype(np.float32)
    t = np.clip((xx / (w - 1)) * 0.85 + (yy / (h - 1)) * 0.15, 0.0, 1.0)[..., None]
    c0 = np.array(left, dtype=np.float32)[None, None, :]
    c1 = np.array(right, dtype=np.float32)[None, None, :]
    arr = c0 * (1.0 - t) + c1 * t
    return Image.fromarray(np.clip(arr, 0, 255).astype(np.uint8), "RGB")


def rounded_mask(size, box, radius, extra_holes=()):
    mask = Image.new("L", size, 0)
    d = ImageDraw.Draw(mask)
    d.rounded_rectangle(box, radius=radius, fill=255)
    for hole in extra_holes:
        d.rounded_rectangle(hole, radius=38, fill=0)
    return mask


def draw_headset(size=1024, scale=1.0, glow=True):
    """Transparent layer with the headset graphics centred on the canvas."""
    canvas = Image.new("RGBA", (size, size), (0, 0, 0, 0))

    if glow:
        canvas.alpha_composite(radial_layer((size, size), (size * 0.50, size * 0.50), size * 0.55, CYAN, 70))
        canvas.alpha_composite(radial_layer((size, size), (size * 0.73, size * 0.31), size * 0.38, PINK, 48))

    head = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    body_box = [190, 328, 834, 720]
    body_mask = rounded_mask((size, size), body_box, 152, extra_holes=[(458, 664, 566, 782)])

    # Soft shadow under the visor.
    shadow = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    shadow_mask = body_mask.filter(ImageFilter.GaussianBlur(26))
    shadow_col = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    shadow_col.putalpha(shadow_mask.point(lambda v: int(v * 0.55)))
    shadow = Image.alpha_composite(shadow, shadow_col)
    shadow = shadow.transform((size, size), Image.AFFINE, (1, 0, 0, 0, 1, -24))
    canvas.alpha_composite(shadow)

    body = diagonal_gradient((size, size), (72, 211, 226), (162, 121, 255)).convert("RGBA")
    body.putalpha(body_mask)
    head.alpha_composite(body)

    # Top sheen.
    sheen = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    sd = ImageDraw.Draw(sheen)
    sd.rounded_rectangle([214, 350, 810, 430], radius=38, fill=(255, 255, 255, 40))
    sheen = sheen.filter(ImageFilter.GaussianBlur(16))
    sheen.putalpha(Image.composite(sheen.getchannel("A"), Image.new("L", (size, size), 0), body_mask))
    head.alpha_composite(sheen)

    # Lenses.
    d = ImageDraw.Draw(head)
    lens_specs = [
        ((386, 528), 90, CYAN),
        ((638, 528), 90, PINK),
    ]
    for (cx, cy), r, tint in lens_specs:
        d.ellipse([cx - r - 8, cy - r - 8, cx + r + 8, cy + r + 8], fill=(5, 8, 18, 255))
        d.ellipse([cx - r, cy - r, cx + r, cy + r], fill=(8, 14, 30, 255), outline=(238, 248, 255, 235), width=7)
        lens = Image.new("RGBA", (size, size), (0, 0, 0, 0))
        lens.alpha_composite(radial_layer((size, size), (cx - 14, cy - 22), r * 1.05, tint, 180, power=1.8))
        ld = ImageDraw.Draw(lens)
        ld.ellipse([cx - r, cy - r, cx + r, cy + r], fill=None, outline=(4, 8, 20, 160), width=20)
        lm = Image.new("L", (size, size), 0)
        ImageDraw.Draw(lm).ellipse([cx - r - 2, cy - r - 2, cx + r + 2, cy + r + 2], fill=255)
        lens.putalpha(Image.composite(lens.getchannel("A"), Image.new("L", (size, size), 0), lm))
        head.alpha_composite(lens)
        # Specular highlight.
        d.arc([cx - r + 22, cy - r + 22, cx + r - 22, cy + r - 22], 205, 260, fill=(255, 255, 255, 150), width=6)

    # Bridge star.
    star = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    sd = ImageDraw.Draw(star)
    cx, cy = 512, 486
    sd.polygon([(cx, cy - 34), (cx + 9, cy - 9), (cx + 34, cy), (cx + 9, cy + 9),
                (cx, cy + 34), (cx - 9, cy + 9), (cx - 34, cy), (cx - 9, cy - 9)],
               fill=(255, 255, 255, 240))
    star = star.filter(ImageFilter.GaussianBlur(0.6))
    head.alpha_composite(star)

    # Sparkles around the visor.
    spark = Image.new("RGBA", (size, size), (0, 0, 0, 0))
    sd = ImageDraw.Draw(spark)
    for (cx, cy, r, a) in [(842, 266, 22, 230), (894, 342, 9, 180), (158, 716, 16, 190), (238, 260, 8, 160)]:
        sd.polygon([(cx, cy - r), (cx + r * 0.28, cy - r * 0.28), (cx + r, cy),
                    (cx + r * 0.28, cy + r * 0.28), (cx, cy + r),
                    (cx - r * 0.28, cy + r * 0.28), (cx - r, cy),
                    (cx - r * 0.28, cy - r * 0.28)], fill=(255, 255, 255, a))
    head.alpha_composite(spark)

    if scale != 1.0:
        new_size = int(round(size * scale))
        head = head.resize((new_size, new_size), Image.LANCZOS)
        layer = Image.new("RGBA", (size, size), (0, 0, 0, 0))
        off = (size - new_size) // 2
        layer.alpha_composite(head, (off, off))
        head = layer

    canvas.alpha_composite(head)
    return canvas


def make_background():
    bg = vertical_gradient((S, S), BG_TOP, BG_BOTTOM).convert("RGBA")
    bg.alpha_composite(radial_layer((S, S), (S * 0.34, S * 0.33), S * 0.58, CYAN, 85))
    bg.alpha_composite(radial_layer((S, S), (S * 0.76, S * 0.72), S * 0.55, VIOLET, 95))
    return bg


def build_legacy(round_icon=False):
    bg = make_background()
    fg = draw_headset(scale=0.98, glow=True)
    img = Image.alpha_composite(bg, fg)

    mask = Image.new("L", (S, S), 0)
    d = ImageDraw.Draw(mask)
    if round_icon:
        d.ellipse([8, 8, S - 8, S - 8], fill=255)
    else:
        d.rounded_rectangle([8, 8, S - 8, S - 8], radius=228, fill=255)
    img.putalpha(mask)
    return img


def build_foreground():
    fg = draw_headset(scale=0.84, glow=False)
    # Subtle glow that stays inside the adaptive-icon safe area.
    fg.alpha_composite(radial_layer((S, S), (S * 0.5, S * 0.52), S * 0.37, CYAN, 46))
    return fg


def save_legacy(img, name):
    for density, factor in DENSITIES.items():
        px = int(round(48 * factor))
        out = RES / f"mipmap-{density}" / name
        img.resize((px, px), Image.LANCZOS).save(out)


def save_foreground(fg):
    for density, factor in DENSITIES.items():
        px = int(round(108 * factor))
        out = RES / f"drawable-{density}" / "ic_launcher_foreground.png"
        fg.resize((px, px), Image.LANCZOS).save(out)


def save_background(bg):
    for density, factor in DENSITIES.items():
        px = int(round(108 * factor))
        out = RES / f"drawable-{density}" / "ic_launcher_background.png"
        bg.resize((px, px), Image.LANCZOS).save(out)


def main():
    legacy = build_legacy(False)
    round_icon = build_legacy(True)
    save_legacy(legacy, "ic_launcher.png")
    save_legacy(round_icon, "ic_launcher_round.png")
    save_foreground(build_foreground())
    save_background(make_background())
    preview = legacy.resize((512, 512), Image.LANCZOS)
    (ROOT / "tools").mkdir(exist_ok=True)
    preview.save(ROOT / "tools" / "icon_preview.png")
    print("Icons generated.")


if __name__ == "__main__":
    main()

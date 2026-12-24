#!/usr/bin/env python3
"""
The icons of the page and of the project page, made from the Android one.

    python3 tools/make-icons.py

The Android icon is a duck on a flat colour, which the launcher puts together and cuts
to its own shape. A browser and an iPhone want one finished square, so this makes that:
the same duck on the same colour, as large in the square as Mandarin has it. The colour
is read from colors.xml, where the Android icon reads it.

tools/check-icons.py says when an icon here is not what this makes. CI runs it.
"""

import os
import re

from PIL import Image

ROOT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..")
RES = os.path.join(ROOT, "app", "src", "main", "res")
DUCK = os.path.join(RES, "mipmap-xxxhdpi", "ic_launcher_foreground.png")
COLOURS = os.path.join(RES, "values", "colors.xml")

# How much of the 108dp canvas is kept. The rest is there for a launcher to cut into,
# and left on a finished square it would make the duck small.
KEPT = 0.757

SIZES = {
    "app/src/main/assets/web/icons/apple-touch-icon.png": 180,
    "app/src/main/assets/web/icons/icon-192.png": 192,
    "app/src/main/assets/web/icons/icon-512.png": 512,
    "app/src/main/assets/web/icons/favicon-32.png": 32,
    "docs/icon.png": 512,
    "docs/favicon.png": 32,
}


def brass():
    with open(COLOURS, encoding="utf-8") as xml:
        argb = re.search(r'name="accent">#FF([0-9A-Fa-f]{6})<', xml.read()).group(1)
    return tuple(int(argb[i:i + 2], 16) for i in (0, 2, 4))


def generate():
    """Every icon made here, by its path from the repo root."""
    with Image.open(DUCK) as image:
        duck = image.convert("RGBA")
    square = Image.new("RGBA", duck.size, brass() + (255,))
    square.alpha_composite(duck)
    edge = round(duck.width * (1 - KEPT) / 2)
    square = square.crop((edge, edge, duck.width - edge, duck.height - edge)).convert("RGB")
    return {path: square.resize((size, size), Image.LANCZOS) for path, size in SIZES.items()}


if __name__ == "__main__":
    for path, icon in generate().items():
        icon.save(os.path.join(ROOT, path), optimize=True)
        print("wrote", path)

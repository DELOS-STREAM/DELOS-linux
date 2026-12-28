#!/usr/bin/env python3
"""Makes cover-untitled.jpg beside every built-in cover: the same picture without its title.

A cover too small for its title draws this one (CoverTitle.shown). The title lies on the plain, dark lower part, so the band it covers
is filled smoothly from the pixels around it. Run it again after changing a cover: python3 tools/artwork/untitled.py
Needs Pillow.
"""
from pathlib import Path

from PIL import Image, ImageFilter

ASSETS = Path(__file__).resolve().parents[2] / "app/src/main/assets/artwork"
# The title with its shadow on the 600 x 900 cover: left, top, right, bottom
BAND = (24, 672, 470, 868)


def filled(cover: Image.Image) -> Image.Image:
    left, top, right, bottom = BAND
    # The border is read from a blurred copy, so the grain and the JPEG blocks do not draw streaks into the band
    around = cover.filter(ImageFilter.GaussianBlur(5)).load()
    out = cover.copy()
    pixels = out.load()
    for y in range(top, bottom):
        v = (y - top + 1) / (bottom - top + 1)
        for x in range(left, right):
            u = (x - left + 1) / (right - left + 1)
            # A Coons patch: the surface that runs smoothly between the four edges
            pixels[x, y] = tuple(
                round(min(255, max(0,
                    (1 - u) * around[left - 1, y][c] + u * around[right, y][c] + (1 - v) * around[x, top - 1][c] + v * around[x, bottom][c]
                    - (1 - v) * ((1 - u) * around[left - 1, top - 1][c] + u * around[right, top - 1][c])
                    - v * ((1 - u) * around[left - 1, bottom][c] + u * around[right, bottom][c]))))
                for c in range(3))
    return out


def main() -> None:
    for path in sorted(ASSETS.glob("*/cover.jpg")):
        with Image.open(path) as cover:
            filled(cover.convert("RGB")).save(path.with_name("cover-untitled.jpg"), quality=90, optimize=True)


if __name__ == "__main__":
    main()

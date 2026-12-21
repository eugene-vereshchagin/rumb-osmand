#!/usr/bin/env python3
"""Значки начала и конца трека — как на десктопе (MarkerIcons.trackStart/trackFinish):
зелёный круг с «▶» и клетчатый финиш. Пишет OsmAnd/res-rumb/drawable-*/map_track_point_*.png
поверх значков OsmAnd с теми же именами (размер и место на холсте — как у них)."""
import os
from PIL import Image, ImageDraw

ROOT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "OsmAnd", "res-rumb")
DENS = {"mdpi": 48, "hdpi": 72, "xhdpi": 96, "xxhdpi": 144, "xxxhdpi": 192}
SS = 4  # сглаживание: рисуем крупнее и уменьшаем


def disc(d, cx, cy, r, fill):
    d.ellipse([cx - r, cy - r, cx + r, cy + r], fill=fill)


def start(img, cx, cy, s):
    d = ImageDraw.Draw(img)
    r = s / 2
    disc(d, cx, cy + s * 0.02, r, (0, 0, 0, 0x55))           # тень
    disc(d, cx, cy, r - s * 0.02, (255, 255, 255, 255))
    disc(d, cx, cy, r * 0.74, (0x2E, 0x7D, 0x32, 255))
    x0, y0 = cx - r, cy - r
    d.polygon([(x0 + s * 0.40, y0 + s * 0.31), (x0 + s * 0.71, y0 + s * 0.5), (x0 + s * 0.40, y0 + s * 0.69)], fill=(255, 255, 255, 255))


def finish(img, cx, cy, s):
    d = ImageDraw.Draw(img)
    r = s / 2
    disc(d, cx, cy + s * 0.02, r, (0, 0, 0, 0x55))
    disc(d, cx, cy, r - s * 0.02, (255, 255, 255, 255))
    inner = r * 0.74
    board = Image.new("RGBA", img.size, (0, 0, 0, 0))
    bd = ImageDraw.Draw(board)
    n = 4
    cell = 2 * inner / n
    for i in range(n):
        for j in range(n):
            x, y = cx - inner + i * cell, cy - inner + j * cell
            bd.rectangle([x, y, x + cell + 1, y + cell + 1], fill=(0x21, 0x21, 0x21, 255) if (i + j) % 2 == 0 else (255, 255, 255, 255))
    mask = Image.new("L", img.size, 0)
    disc(ImageDraw.Draw(mask), cx, cy, inner, 255)
    img.paste(board, (0, 0), mask)
    w = s * 0.05
    d.ellipse([cx - inner, cy - inner, cx + inner, cy + inner], outline=(0x21, 0x21, 0x21, 255), width=max(1, round(w)))


for dens, px in DENS.items():
    big = px * SS
    s = big * 88 / 192          # диаметр — как у значков OsmAnd (88 из 192)
    out = os.path.join(ROOT, f"drawable-{dens}")
    os.makedirs(out, exist_ok=True)
    for name, draw in (("start", [(start, 0)]), ("finish", [(finish, 0)]),
                       ("start_finish", [(start, -0.36), (finish, 0.36)])):
        img = Image.new("RGBA", (big, big), (0, 0, 0, 0))
        for fn, dx in draw:
            fn(img, big / 2 + dx * s, big / 2, s)
        img.resize((px, px), Image.LANCZOS).save(os.path.join(out, f"map_track_point_{name}.png"), optimize=True)
print("готово:", ROOT)

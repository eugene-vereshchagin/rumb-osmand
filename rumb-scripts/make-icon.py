#!/usr/bin/env python3
"""Значок Rumb для Android — та же роза ветров, что у ПК (rumb-desktop/scripts/make-icon.py).
Пишет адаптивный значок в OsmAnd/res-rumb: фон — цвет, передний план и одноцветный (тематические
значки Android 13+) — векторные. Роза занимает безопасную зону 66 из 108 dp."""
import math, os

C = 128  # центр, рисунок 256×256, как у ПК
INK = "#24313F"

def tri(a, b, c):
    f = lambda p: f"{p[0]:.2f},{p[1]:.2f}"
    return f"M{f(a)} L{f(b)} L{f(c)} Z"

def ray(angle, length, half):
    a = math.radians(angle)
    dx, dy = math.sin(a), -math.cos(a)
    px, py = math.cos(a), math.sin(a)
    tip = (C + dx * length, C + dy * length)
    l = (C - px * half, C - py * half)
    r = (C + px * half, C + py * half)
    return tri((C, C), tip, l), tri((C, C), tip, r)

def circle(r):
    return f"M{C - r},{C} a{r},{r} 0 1,0 {2 * r},0 a{r},{r} 0 1,0 {-2 * r},0 Z"

def shapes():
    """(вид, путь, цвет, толщина, прозрачность): fill или stroke."""
    out = [("stroke", circle(122), INK, 6, 1), ("stroke", circle(104), INK, 2, 0.25)]
    for i in range(32):
        a = math.radians(i * 360 / 32)
        r1, r2 = (106, 118) if i % 2 == 0 else (110, 116)
        d = f"M{C + math.sin(a) * r1:.2f},{C - math.cos(a) * r1:.2f} L{C + math.sin(a) * r2:.2f},{C - math.cos(a) * r2:.2f}"
        out.append(("stroke", d, INK, 3 if i % 4 == 0 else 1.6, 1))
    for ang in (45, 135, 225, 315):
        l, r = ray(ang, 72, 15); out += [("fill", l, "#A9B7C6", 0, 1), ("fill", r, "#7A8DA1", 0, 1)]
    for ang in (90, 180, 270):
        l, r = ray(ang, 100, 22); out += [("fill", l, "#5B8DEF", 0, 1), ("fill", r, "#2F6FE4", 0, 1)]
    l, r = ray(0, 100, 22); out += [("fill", l, "#F0683A", 0, 1), ("fill", r, "#D84315", 0, 1)]
    out += [("fill", circle(11), "#F6F3EC", 0, 1), ("stroke", circle(11), INK, 4, 1)]
    return out

def vector(mono):
    # 256 единиц рисунка = 66 dp из 108: окно шире, рисунок посередине
    vp = 256 * 108 / 66
    off = (vp - 256) / 2
    lines = ['<?xml version="1.0" encoding="utf-8"?>',
             '<!-- Создано rumb-scripts/make-icon.py — руками не править -->',
             '<vector xmlns:android="http://schemas.android.com/apk/res/android"',
             f'    android:width="108dp" android:height="108dp"',
             f'    android:viewportWidth="{vp:.2f}" android:viewportHeight="{vp:.2f}">',
             f'    <group android:translateX="{off:.2f}" android:translateY="{off:.2f}">']
    for kind, d, color, width, alpha in shapes():
        if mono:
            # одноцветный: важна только форма; светлые половины лучей и середину — прозрачнее
            if color == "#F6F3EC": continue
            alpha = alpha * (0.55 if color in ("#A9B7C6", "#5B8DEF", "#F0683A") else 1)
            color = "#000000"
        if kind == "fill":
            lines.append(f'        <path android:fillColor="{color}" android:fillAlpha="{alpha:g}" android:pathData="{d}"/>')
        else:
            lines.append(f'        <path android:strokeColor="{color}" android:strokeAlpha="{alpha:g}" android:strokeWidth="{width:g}"'
                         f' android:strokeLineCap="round" android:pathData="{d}"/>')
    lines += ['    </group>', '</vector>', '']
    return "\n".join(lines)

res = os.path.join(os.path.dirname(__file__), "..", "OsmAnd", "res-rumb")
def write(rel, text):
    p = os.path.join(res, rel); os.makedirs(os.path.dirname(p), exist_ok=True)
    open(p, "w").write(text); print(os.path.normpath(p))

write("drawable/rumb_icon_foreground.xml", vector(False))
write("drawable/rumb_icon_monochrome.xml", vector(True))
write("values/rumb_icon.xml", '<?xml version="1.0" encoding="utf-8"?>\n<resources>\n'
      '    <color name="rumb_icon_background">#F6F3EC</color>\n</resources>\n')
adaptive = ('<?xml version="1.0" encoding="utf-8"?>\n'
            '<!-- rumb: свой значок (роза ветров, как у ПК) вместо значка OsmAnd -->\n'
            '<adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">\n'
            '    <background android:drawable="@color/rumb_icon_background" />\n'
            '    <foreground android:drawable="@drawable/rumb_icon_foreground" />\n'
            '    <monochrome android:drawable="@drawable/rumb_icon_monochrome" />\n'
            '</adaptive-icon>\n')
write("mipmap-anydpi-v26/icon.xml", adaptive)

# --- заставка и маленький логотип: те же имена, что у OsmAnd, — ресурсы res-rumb их перекрывают ---
def svg(px):
    # роза — две трети поля, как логотип OsmAnd на заставке (240 dp)
    vb = 256 * 1.5
    off = (vb - 256) / 2
    out = [f'<svg xmlns="http://www.w3.org/2000/svg" width="{px}" height="{px}" viewBox="0 0 {vb:g} {vb:g}">',
           f'<g transform="translate({off:g} {off:g})">',
           f'<circle cx="{C}" cy="{C}" r="122" fill="#F6F3EC"/>']  # подложка: видно и на тёмном фоне
    for kind, d, color, width, alpha in shapes():
        if kind == "fill": out.append(f'<path d="{d}" fill="{color}" fill-opacity="{alpha:g}"/>')
        else: out.append(f'<path d="{d}" fill="none" stroke="{color}" stroke-opacity="{alpha:g}" stroke-width="{width:g}" stroke-linecap="round"/>')
    return "\n".join(out + ["</g></svg>"])

import subprocess, tempfile
for dpi, px in (("mdpi", 240), ("hdpi", 360), ("xhdpi", 480), ("xxhdpi", 720), ("xxxhdpi", 960)):
    for name in ("ic_logo_splash_osmand", "ic_logo_splash_osmand_plus"):
        p = os.path.join(res, f"drawable-{dpi}", name + ".png"); os.makedirs(os.path.dirname(p), exist_ok=True)
        with tempfile.NamedTemporaryFile("w", suffix=".svg") as f:
            f.write(svg(px)); f.flush()
            subprocess.run(["inkscape", f.name, "-o", p, "-w", str(px), "-h", str(px)], check=True, capture_output=True)
        print(os.path.normpath(p))

# 24 dp, одним цветом (его красят): кольцо и четыре луча
star = "M12,4.5 L13.7,10.3 L19.5,12 L13.7,13.7 L12,19.5 L10.3,13.7 L4.5,12 L10.3,10.3 Z"
write("drawable/ic_action_osmand_logo.xml", '<?xml version="1.0" encoding="utf-8"?>\n'
      '<!-- Создано rumb-scripts/make-icon.py — руками не править -->\n'
      '<vector xmlns:android="http://schemas.android.com/apk/res/android"\n'
      '    android:width="24dp" android:height="24dp" android:viewportWidth="24" android:viewportHeight="24">\n'
      '    <path android:strokeColor="#727272" android:strokeWidth="1.6" android:pathData="M2.5,12 a9.5,9.5 0 1,0 19,0 a9.5,9.5 0 1,0 -19,0 Z"/>\n'
      f'    <path android:fillColor="#727272" android:pathData="{star}"/>\n'
      '</vector>\n')

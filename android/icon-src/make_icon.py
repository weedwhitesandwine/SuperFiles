#!/usr/bin/env python3
"""Draws SuperFiles' launcher icon, the radiation trefoil in greys for e-ink, as SVG, then PNG
with rsvg-convert. Usage: python3 make_icon.py   (writes ../res/mipmap-*/ic_launcher.png)"""
import math, pathlib, subprocess
HERE = pathlib.Path(__file__).resolve().parent
RES = HERE.parent / "res"
C, R0, R1, R2 = 96, 14, 22, 70  # centre, middle dot, blades from R1 to R2 (192 px canvas)

def blade(mid):
    a, b = math.radians(mid - 30), math.radians(mid + 30)
    p = lambda r, t: f"{C + r * math.cos(t):.2f} {C - r * math.sin(t):.2f}"
    return (f"M{p(R1, a)} L{p(R2, a)} A{R2} {R2} 0 0 0 {p(R2, b)} "
            f"L{p(R1, b)} A{R1} {R1} 0 0 1 {p(R1, a)} Z")

svg = f'''<svg xmlns="http://www.w3.org/2000/svg" width="192" height="192" viewBox="0 0 192 192">
<circle cx="{C}" cy="{C}" r="89" fill="#d6d6d6" stroke="#000" stroke-width="7"/>
<path d="{" ".join(blade(m) for m in (30, 150, 270))}" fill="#000"/>
<circle cx="{C}" cy="{C}" r="{R0}" fill="#000"/>
</svg>'''
(HERE / "icon.svg").write_text(svg)
for name, px in {"mdpi": 48, "hdpi": 72, "xhdpi": 96, "xxhdpi": 144, "xxxhdpi": 192}.items():
    out = RES / f"mipmap-{name}"
    out.mkdir(parents=True, exist_ok=True)
    subprocess.run(["rsvg-convert", "-w", str(px), "-h", str(px), "-o", str(out / "ic_launcher.png"), str(HERE / "icon.svg")], check=True)
print("icons written")

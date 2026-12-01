# -*- coding: utf-8 -*-
"""给 buildings.geojson 增加浅色主题配色 colorLight。"""
import json, colorsys

import os
ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
P = os.path.join(ROOT, "web", "data", "buildings.geojson")
d = json.load(open(P, encoding="utf-8"))


def hex2rgb(h):
    h = h.lstrip("#")
    if len(h) == 3:
        h = "".join(c * 2 for c in h)
    return tuple(int(h[i:i + 2], 16) / 255 for i in (0, 2, 4))


def rgb2hex(r, g, b):
    return "#%02x%02x%02x" % (round(r * 255), round(g * 255), round(b * 255))


def lighten(hexv):
    r, g, b = hex2rgb(hexv)
    h, l, s = colorsys.rgb_to_hls(r, g, b)
    s = min(1.0, s * 0.55)
    l = min(0.93, l * 0.92 + 0.16)
    r2, g2, b2 = colorsys.hls_to_rgb(h, l, s)
    return rgb2hex(r2, g2, b2)


n = 0
for f in d["features"]:
    p = f["properties"]
    c = p.get("color") or "#e2e8f0"
    p["colorLight"] = lighten(c)
    n += 1
json.dump(d, open(P, "w", encoding="utf-8"), ensure_ascii=False, separators=(",", ":"))
print("patched", n, "features")

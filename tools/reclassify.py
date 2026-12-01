# -*- coding: utf-8 -*-
"""重新分类建筑（后勤类优先），并同步深色 / 浅色主题配色。"""
import json, colorsys, os

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
W = os.path.join(ROOT, "web", "data")
BG = os.path.join(W, "buildings.geojson")
BT = os.path.join(W, "building-tiers.geojson")
IX = os.path.join(W, "index.json")

SERVICE_KEYS = ["门卫", "设备房", "板房", "棚房", "泵房", "配电", "开闭所", "仓库", "车库",
                "排涝", "预留", "养殖", "连廊", "附楼", "卫室"]
RULES = [
    ("gate", ["门卫"]),
    ("service", SERVICE_KEYS),
    ("library", ["图书馆"]),
    ("canteen", ["食堂"]),
    ("dorm", ["立德", "毓英", "行合", "博览", "求实", "明达", "公寓", "宿舍"]),
    ("sport", ["体育馆", "运动场", "田径", "游泳池", "攀岩", "文体中心", "体测", "看台", "操场"]),
    ("teach", ["教学楼"]),
    ("college", ["学院"]),
    ("admin", ["行政楼", "综治", "会议中心", "文化交流", "展厅", "酒店"]),
    ("lab", ["实验", "工训", "科创", "研究院", "信息大楼"]),
]
LABEL = {"gate": "校门", "library": "图书馆", "canteen": "食堂", "dorm": "宿舍",
         "sport": "体育", "teach": "教学", "college": "学院", "admin": "行政",
         "lab": "科研实验", "service": "后勤", "other": "其他"}
COLOR = {"gate": "#f59e0b", "library": "#8b5cf6", "canteen": "#ef5350",
         "dorm": "#e5d3af", "sport": "#22c58e", "teach": "#4e95f8",
         "college": "#e2b8be", "admin": "#ec8fb0", "lab": "#38bdf8",
         "service": "#7b8ea8", "other": "#94a3b8"}


def classify(name):
    n = name or ""
    for cat, keys in RULES:
        for k in keys:
            if k in n:
                return cat
    return "other"


def hex2rgb(h):
    h = h.lstrip("#")
    if len(h) == 3:
        h = "".join(c * 2 for c in h)
    return tuple(int(h[i:i + 2], 16) / 255 for i in (0, 2, 4))


def lighten_architectural(hexv):
    """浅色主题：统一落在低饱和蓝灰建筑体块色系，靠微妙色相与描边区分。"""
    r, g, b = hex2rgb(hexv)
    h, l, s = colorsys.rgb_to_hls(r, g, b)
    # 混合到浅蓝灰基底 (#dfe7f2)
    base_r, base_g, base_b = hex2rgb("#dfe7f2")
    s2 = min(0.28, s * 0.34)
    l2 = 0.87
    hr, hg, hb = colorsys.hls_to_rgb(h, l2, s2)
    mix = 0.42
    r2 = base_r * (1 - mix) + hr * mix
    g2 = base_g * (1 - mix) + hg * mix
    b2 = base_b * (1 - mix) + hb * mix
    return "#%02x%02x%02x" % (round(r2 * 255), round(g2 * 255), round(b2 * 255))


bg = json.load(open(BG, encoding="utf-8"))
changes = 0
newcat = {}
for f in bg["features"]:
    p = f["properties"]
    cat = classify(p.get("name"))
    if cat != p.get("cat"):
        changes += 1
    p["cat"] = cat
    p["catLabel"] = LABEL[cat]
    p["color"] = COLOR[cat]
    p["colorLight"] = lighten_architectural(COLOR[cat])
    newcat[p["id"]] = (cat, LABEL[cat], p["color"], p["colorLight"])

json.dump(bg, open(BG, "w", encoding="utf-8"), ensure_ascii=False, separators=(",", ":"))

if os.path.exists(BT):
    bt = json.load(open(BT, encoding="utf-8"))
    for f in bt["features"]:
        p = f["properties"]
        c = newcat.get(p["id"])
        if c:
            p["cat"], p["catLabel"], p["color"], p["colorLight"] = c
    json.dump(bt, open(BT, "w", encoding="utf-8"), ensure_ascii=False, separators=(",", ":"))

ix = json.load(open(IX, encoding="utf-8"))
for b in ix["buildings"]:
    c = newcat.get(b["id"])
    if c:
        b["cat"], b["catLabel"] = c[0], c[1]
        b["color"], b["colorLight"] = c[2], c[3]
ix["catLabels"] = LABEL
ix["catColors"] = COLOR
json.dump(ix, open(IX, "w", encoding="utf-8"), ensure_ascii=False, indent=1)
print("reclassified", len(bg["features"]), "buildings, changed", changes)
from collections import Counter
print(Counter(b["cat"] for b in ix["buildings"]))

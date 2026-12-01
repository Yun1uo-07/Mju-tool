# -*- coding: utf-8 -*-
"""把验收截图拼成一张联系表，方便一眼看效果。"""
import json
import os
from pathlib import Path

from PIL import Image, ImageDraw, ImageFont

ROOT = Path(__file__).resolve().parents[1]
SRC = Path(os.environ.get("OUT_DIR", ROOT / "_build" / "verify"))
OUT = SRC / "contact-sheet.png"
FONT = os.environ.get("CONTACT_FONT", r"C:\Windows\Fonts\msyh.ttc")

order = [
    ("01-home.png", "① 3D 校园沙盘"),
    ("02-building.png", "② 楼栋面板 + 楼层 + 房间"),
    ("03-indoor.png", "③ 室内 3F 真实房间"),
    ("04-route.png", "④ 步行导航 + 转向指引"),
    ("05-schedule.png", "⑤ 课表联动（点课直达教室）"),
    ("06-filter.png", "⑥ 分类过滤：只看教学楼"),
    ("07-2d.png", "⑦ 2D 模式"),
    ("08-light.png", "⑧ 亮色主题"),
    ("09-deeplink.png", "⑨ 深链 #b=04012"),
    ("10-mobile.png", "⑩ 手机端 390×844"),
]

COL_W = 720
COLS = 2
pad = 18
label_h = 40

tiles = []
for fn, cap in order:
    p = os.path.join(SRC, fn)
    if not os.path.exists(p):
        continue
    im = Image.open(p).convert("RGB")
    w, h = im.size
    nh = int(h * COL_W / w)
    im = im.resize((COL_W, nh), Image.LANCZOS)
    tiles.append((im, cap))

if not tiles:
    raise SystemExit(f"no screenshots in {SRC}")

rows = (len(tiles) + COLS - 1) // COLS
row_h = []
for r in range(rows):
    hs = [tiles[i][0].size[1] for i in range(r * COLS, min((r + 1) * COLS, len(tiles)))]
    row_h.append(max(hs))

W = COLS * COL_W + (COLS + 1) * pad
H = sum(row_h) + rows * (label_h + pad) + pad
sheet = Image.new("RGB", (W, H), "#0a1020")
d = ImageDraw.Draw(sheet)
try:
    f = ImageFont.truetype(FONT, 22)
except Exception:
    f = ImageFont.load_default()

y = pad
for r in range(rows):
    x = pad
    for c in range(COLS):
        i = r * COLS + c
        if i >= len(tiles):
            break
        im, cap = tiles[i]
        d.text((x + 4, y + 8), cap, font=f, fill="#cfe0f7")
        sheet.paste(im, (x, y + label_h))
        x += COL_W + pad
    y += row_h[r] + label_h + pad

sheet.save(OUT)
print("sheet", sheet.size, "->", OUT)

rep = os.path.join(SRC, "report.json")
if os.path.exists(rep):
    r = json.load(open(rep, encoding="utf-8"))
    print("verify %d/%d" % (r["pass"], r["total"]))

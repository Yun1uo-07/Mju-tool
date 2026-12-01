# -*- coding: utf-8 -*-
"""把 raw-layers.json 打包成 Web 端可用的数据包。

产物（web/data/）：
  campus.json          建筑/地面/水系/绿地/道路/停车/跑道/树/步行图
  floors/<mapid>.json  每个楼栋每层的轮廓（本地米制 + 经纬度）
  index.json           索引：楼栋清单、楼层清单、POI
"""
import json, math, os, time
from collections import defaultdict

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
SRC = os.path.join(ROOT, "map-data", "mju-campus", "raw-layers.json")
OUTDIR = os.path.join(ROOT, "web", "data")
FL_DIR = os.path.join(OUTDIR, "floors")
os.makedirs(FL_DIR, exist_ok=True)

raw = json.load(open(SRC, encoding="utf-8"))
clat, clon = raw["center"]["lat"], raw["center"]["lng"]
MX = 111320.0 * math.cos(math.radians(clat))
MY = 110540.0


def to_local(lng, lat):
    return [round((lng - clon) * MX, 1), round((lat - clat) * MY, 1)]


def poly_area(p):
    s = 0.0
    n = len(p)
    for i in range(n):
        x1, y1 = p[i]
        x2, y2 = p[(i + 1) % n]
        s += x1 * y2 - x2 * y1
    return abs(s) / 2.0


def rdp(pts, eps):
    if len(pts) < 4:
        return pts
    stack = [(0, len(pts) - 1)]
    keep = [False] * len(pts)
    keep[0] = keep[-1] = True
    while stack:
        a, b = stack.pop()
        ax, ay = pts[a]
        bx, by = pts[b]
        dx, dy = bx - ax, by - ay
        dd = dx * dx + dy * dy
        idx, dmax = -1, 0.0
        for i in range(a + 1, b):
            px, py = pts[i]
            if dd == 0:
                d = math.hypot(px - ax, py - ay)
            else:
                t = max(0.0, min(1.0, ((px - ax) * dx + (py - ay) * dy) / dd))
                d = math.hypot(px - (ax + t * dx), py - (ay + t * dy))
            if d > dmax:
                idx, dmax = i, d
        if dmax > eps and idx > 0:
            keep[idx] = True
            stack.append((a, idx))
            stack.append((idx, b))
    return [pts[i] for i in range(len(pts)) if keep[i]]


def clean_ring(ring, eps=0.8, min_area=6.0):
    pts = [to_local(p[0], p[1]) for p in ring]
    if len(pts) > 2 and pts[0] == pts[-1]:
        pts = pts[:-1]
    out = []
    for p in pts:
        if not out or math.hypot(p[0] - out[-1][0], p[1] - out[-1][1]) > 0.25:
            out.append(p)
    if len(out) < 3:
        return None
    out = rdp(out, eps)
    if len(out) < 3 or poly_area(out) < min_area:
        return None
    return out


def as_rings(g):
    if not g:
        return []
    if isinstance(g[0], (int, float)):
        return []
    if isinstance(g[0][0], (int, float)):
        return [g]
    if isinstance(g[0][0][0], (int, float)):
        return list(g)
    out = []
    for poly in g:
        out.extend(poly)
    return out


def as_lines(g):
    if not g:
        return []
    if isinstance(g[0], (int, float)):
        return []
    if isinstance(g[0][0], (int, float)):
        return [g]
    return list(g)


def pack_polys(features, eps=1.2, min_area=10.0):
    out = []
    for f in features:
        for r in as_rings(f["geom"]):
            c = clean_ring(r, eps, min_area)
            if c:
                out.append(c)
    return out


# ---------------- 建筑分类 ----------------
CAT_RULES = [
    ("gate", ["门卫", "校门"]),
    ("dorm", ["立德", "毓英", "行合", "博览", "求实", "明达", "公寓", "宿舍"]),
    ("teach", ["教学楼", "教学楼1", "商学院教学楼"]),
    ("college", ["学院", "楼)", "大楼"]),
    ("canteen", ["食堂"]),
    ("library", ["图书馆"]),
    ("sport", ["体育馆", "运动场", "游泳池", "攀岩", "文体中心", "体测"]),
    ("admin", ["行政楼", "综治", "会议中心", "文化交流", "成果展厅"]),
    ("service", ["驿站", "医务所", "泵房", "配电", "开闭所", "仓库", "设备房", "车库", "排涝", "板房", "棚房", "养殖区"]),
]


def classify(name, floors, height):
    n = name or ""
    for cat, keys in CAT_RULES:
        for k in keys:
            if k in n:
                return cat
    if not n:
        return "other"
    if (floors or 1) <= 1:
        return "service"
    return "other"


# ---------------- 建筑 ----------------
buildings = []
for b in raw["buildings"]:
    props = b["props"]
    best = None
    for r in as_rings(b["geom"]):
        c = clean_ring(r, 0.6, 8.0)
        if c and (best is None or poly_area(c) > poly_area(best)):
            best = c
    if not best:
        continue
    floors = int(props.get("floor_ds") or 1)
    h = float(props.get("height") or floors * 3.0)
    name = props.get("name") or ""
    buildings.append({
        "id": "b%s" % props.get("gid"),
        "gid": props.get("gid"),
        "mapid": str(props.get("mapid") or ""),
        "name": name,
        "floors": floors,
        "height": round(h, 1),
        "color": props.get("color") or "#e8e2d9",
        "cat": classify(name, floors, h),
        "poly": best,
    })
buildings.sort(key=lambda x: (x["cat"], x["name"]))
BID_BY_MAPID = {b["mapid"]: b["id"] for b in buildings if b["mapid"]}

# ---------------- 步行图 ----------------
NODE_TOL = 0.7
nodes = {}
grid = defaultdict(list)


def node_id(p):
    gx, gy = round(p[0] / 2.0), round(p[1] / 2.0)
    for dx in (-1, 0, 1):
        for dy in (-1, 0, 1):
            for idx in grid.get((gx + dx, gy + dy), ()):
                q = nodes[idx]
                if math.hypot(q[0] - p[0], q[1] - p[1]) <= NODE_TOL:
                    return idx
    idx = len(nodes)
    nodes[idx] = (p[0], p[1])
    grid[(gx, gy)].append(idx)
    return idx


edges = defaultdict(dict)
for f in raw["layers"].get("road_network", []):
    for ln in as_lines(f["geom"]):
        pts = [to_local(p[0], p[1]) for p in ln]
        if len(pts) < 2:
            continue
        for i in range(len(pts) - 1):
            a, b = node_id(pts[i]), node_id(pts[i + 1])
            if a == b:
                continue
            L = math.hypot(nodes[a][0] - nodes[b][0], nodes[a][1] - nodes[b][1])
            if b not in edges[a] or edges[a][b] > L:
                edges[a][b] = L
                edges[b][a] = L

nlist = [[round(nodes[i][0], 1), round(nodes[i][1], 1)] for i in range(len(nodes))]
elist = []
for a, nb in edges.items():
    for b, L in nb.items():
        if a < b:
            elist.append([a, b, round(L, 1)])
print("walk graph nodes=%d edges=%d" % (len(nlist), len(elist)))

# ---------------- 图层 ----------------
layers = raw["layers"]
data = {
    "schema": "mju-campus-web/1",
    "source": "ksh.mju.edu.cn campus-map-web / MVT z18",
    "generatedAt": time.strftime("%Y-%m-%dT%H:%M:%S+08:00"),
    "center": {"lat": clat, "lng": clon},
    "mx": round(MX, 3),
    "my": round(MY, 3),
    "buildings": buildings,
    "ground": pack_polys(layers.get("school", []), 2.0, 100.0),
    "water": pack_polys(layers.get("shuixi", []), 1.0, 8.0),
    "green": pack_polys(layers.get("lvdi", []), 1.5, 30.0),
    "roadArea": pack_polys(layers.get("daolumian", []), 1.0, 8.0),
    "parking": pack_polys(layers.get("tingchechang", []), 1.0, 6.0),
    "track": [[to_local(p[0], p[1]) for p in ln] for f in layers.get("paodaoxian", []) for ln in as_lines(f["geom"]) if len(ln) >= 2],
    "roads": [[to_local(p[0], p[1]) for p in ln] for f in layers.get("base_roads", []) for ln in as_lines(f["geom"]) if len(ln) >= 2],
    "trees": [to_local(f["geom"][0], f["geom"][1]) for f in layers.get("shumu", [])
              if isinstance(f["geom"], list) and len(f["geom"]) == 2 and isinstance(f["geom"][0], (int, float))],
    "gnm": [[to_local(p[0], p[1]) for p in r] for f in layers.get("gnm", []) for r in as_rings(f["geom"])],
    "graph": {"n": nlist, "e": elist},
}

# ---------------- 楼层 ----------------
fl = layers.get("floor", [])
by_mapid = defaultdict(list)
for f in fl:
    mid = str(f["props"].get("mapid") or "")
    if not mid:
        continue
    by_mapid[mid].append(f)

floor_index = {}     # bid -> {level: file}
skip_mapids = {"01011"}   # 数据异常：每层 304 个 138x137m 重叠面
for mid in sorted(by_mapid):
    items = by_mapid[mid]
    bmap = mid[:-2] if len(mid) > 2 else mid
    lvl = mid[-2:]
    try:
        lvl_i = int(lvl)
    except ValueError:
        continue
    bid = BID_BY_MAPID.get(bmap)
    if not bid or bmap in skip_mapids:
        continue
    rings = []
    for it in items:
        for r in as_rings(it["geom"]):
            c = clean_ring(r, 0.5, 6.0)
            if c:
                rings.append(c)
    if not rings:
        continue
    fn = "%s-%d.json" % (bmap, lvl_i)
    json.dump({"bid": bid, "mapid": bmap, "level": lvl_i, "rings": rings},
              open(os.path.join(FL_DIR, fn), "w", encoding="utf-8"), ensure_ascii=False, separators=(",", ":"))
    floor_index.setdefault(bid, {})[str(lvl_i)] = "floors/" + fn

# ---------------- POI ----------------
GATE_NAMES = {"北门": "04085", "南门": "04086", "东门": "04087", "西门": "04088", "西北门": "04089"}
pois = []
for b in buildings:
    if not b["name"]:
        continue
    cx = sum(p[0] for p in b["poly"]) / len(b["poly"])
    cy = sum(p[1] for p in b["poly"]) / len(b["poly"])
    pois.append({
        "id": b["id"], "name": b["name"], "cat": b["cat"],
        "x": round(cx, 1), "y": round(cy, 1),
        "floors": b["floors"], "bid": b["id"],
    })
for label, mid in GATE_NAMES.items():
    bid = BID_BY_MAPID.get(mid)
    if bid:
        for p in pois:
            if p["id"] == bid:
                p["cat"] = "gate"
                p["gate"] = label

# ---------------- 建筑到步行图接入点 ----------------
def nearest_node(x, y):
    best, bd = -1, 1e18
    for i, (nx, ny) in enumerate(nlist):
        d = (nx - x) ** 2 + (ny - y) ** 2
        if d < bd:
            bd, best = d, i
    return best, math.sqrt(bd)


for b in buildings:
    # 用多边形顶点 + 质心一起找最近路网节点，避免质心落在建筑内部
    cands = list(b["poly"])
    cands.append([sum(p[0] for p in b["poly"]) / len(b["poly"]),
                  sum(p[1] for p in b["poly"]) / len(b["poly"])])
    best, bd = -1, 1e18
    for c in cands:
        i, d = nearest_node(c[0], c[1])
        if d < bd:
            bd, best = d, i
    b["access"] = best
    b["accessDist"] = round(bd, 1)

# ---------------- 索引 ----------------
index = {
    "center": data["center"],
    "counts": {
        "buildings": len(buildings),
        "pois": len(pois),
        "floors": sum(len(v) for v in floor_index.values()),
        "walkNodes": len(nlist),
        "walkEdges": len(elist),
        "trees": len(data["trees"]),
        "water": len(data["water"]),
        "green": len(data["green"]),
    },
    "pois": pois,
    "floorIndex": floor_index,
    "buildings": [{"id": b["id"], "name": b["name"], "cat": b["cat"], "mapid": b["mapid"],
                   "floors": b["floors"], "height": b["height"]} for b in buildings],
}
json.dump(data, open(os.path.join(OUTDIR, "campus.json"), "w", encoding="utf-8"),
          ensure_ascii=False, separators=(",", ":"))
json.dump(index, open(os.path.join(OUTDIR, "index.json"), "w", encoding="utf-8"),
          ensure_ascii=False, indent=1)

print("buildings", len(buildings), "with floors", len(floor_index))
print("pois", len(pois))
for k in ("ground", "water", "green", "roadArea", "parking", "track", "roads", "trees", "gnm"):
    print("  %-9s %d" % (k, len(data[k])))
print("campus.json %.1f KB" % (os.path.getsize(os.path.join(OUTDIR, "campus.json")) / 1024))
print("index.json  %.1f KB" % (os.path.getsize(os.path.join(OUTDIR, "index.json")) / 1024))

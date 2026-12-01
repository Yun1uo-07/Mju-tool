# -*- coding: utf-8 -*-
"""生成 Web 端 GeoJSON 数据包（WGS84 经纬度，供 maplibre 直接渲染）。

产物 web/data/：
  buildings.geojson     建筑体块（含 name/cat/floors/height/color/access）
  ground.geojson        校区边界
  green.geojson         绿地
  water.geojson         水系
  roadarea.geojson      铺装路面
  parking.geojson       停车场
  roads.geojson         校园道路线
  track.geojson         跑道线
  trees.geojson         树木点
  walk.json             步行路网（节点/边，经纬度）
  floors/<mapid>.geojson 每栋楼的逐层轮廓（properties.level）
  index.json            索引：楼栋、分类、楼层可用性
"""
import json, math, os, time
from collections import defaultdict

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
SRC = os.path.join(ROOT, "map-data", "mju-campus", "raw-layers.json")
OUT = os.path.join(ROOT, "web", "data")
FL = os.path.join(OUT, "floors")
os.makedirs(FL, exist_ok=True)

raw = json.load(open(SRC, encoding="utf-8"))
clat, clon = raw["center"]["lat"], raw["center"]["lng"]
MX = 111320.0 * math.cos(math.radians(clat))
MY = 110540.0
ND = 6  # 小数点后 6 位 ≈ 0.11m


def r6(v):
    return round(v, ND)


def local(lng, lat):
    return ((lng - clon) * MX, (lat - clat) * MY)


def poly_area_local(ring):
    s = 0.0
    n = len(ring)
    for i in range(n):
        x1, y1 = local(ring[i][0], ring[i][1])
        x2, y2 = local(ring[(i + 1) % n][0], ring[(i + 1) % n][1])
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


def close_ring(pts):
    if not pts:
        return pts
    if pts[0] != pts[-1]:
        pts = pts + [pts[0]]
    return pts


def simplify_ring(ring, eps=0.7, min_area=4.0):
    """ring: [[lng,lat],...] → 简化后的闭合 ring（本地米制算面积）"""
    pts = [(p[0], p[1]) for p in ring]
    if len(pts) > 2 and pts[0] == pts[-1]:
        pts = pts[:-1]
    # 去重
    out = []
    for p in pts:
        if not out:
            out.append(p)
        else:
            ax, ay = local(p[0], p[1])
            bx, by = local(out[-1][0], out[-1][1])
            if math.hypot(ax - bx, ay - by) > 0.2:
                out.append(p)
    if len(out) < 3:
        return None
    # 在本地米制下做 RDP
    lm = [local(p[0], p[1]) for p in out]
    keep = rdp(lm, eps)
    # rdp 返回坐标点，需按值映射回经纬度（去重后一一对应）
    idx = {}
    for i, q in enumerate(lm):
        idx.setdefault((round(q[0], 2), round(q[1], 2)), i)
    res = []
    for q in keep:
        i = idx.get((round(q[0], 2), round(q[1], 2)))
        if i is None:
            continue
        res.append([r6(out[i][0]), r6(out[i][1])])
    if len(res) < 3:
        return None
    if poly_area_local(res) < min_area:
        return None
    return close_ring(res)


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


def fc(features, name):
    return {"type": "FeatureCollection", "name": name, "features": features}


def dump(obj, path, compact=True):
    with open(path, "w", encoding="utf-8") as f:
        json.dump(obj, f, ensure_ascii=False, separators=(",", ":") if compact else (",", ": "))


# ---------------- 分类 ----------------
CAT_RULES = [
    ("gate", ["门卫"]),
    ("library", ["图书馆"]),
    ("canteen", ["食堂"]),
    ("dorm", ["立德", "毓英", "行合", "博览", "求实", "明达", "公寓", "宿舍"]),
    ("sport", ["体育馆", "运动场", "游泳池", "攀岩", "文体中心", "体测", "看台"]),
    ("teach", ["教学楼", "教学"]),
    ("college", ["学院"]),
    ("admin", ["行政楼", "综治", "会议中心", "文化交流", "展厅", "酒店"]),
    ("lab", ["实验", "工训", "科创", "研究院", "信息大楼"]),
    ("service", ["驿站", "医务", "泵房", "配电", "开闭所", "仓库", "设备房", "车库", "排涝", "板房", "棚房", "养殖", "泳池", "门卫室", "预留"]),
]
CAT_LABEL = {
    "gate": "校门", "library": "图书馆", "canteen": "食堂", "dorm": "宿舍",
    "sport": "体育", "teach": "教学", "college": "学院", "admin": "行政",
    "lab": "科研实验", "service": "后勤", "other": "其他",
}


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


# ---------------- 步行图 ----------------
# road_network 由 3.4 万条 ~0.5m 的小线段组成，端点几乎完全重合。
# 用 5cm 吸附建图 → 得到 46 个天然连通块（不同步道/广场各自成网），
# 再按最近节点把连通块桥接起来，得到可用于任意起终点的整体路网。
NODE_TOL = 0.06
nodes = []
grid = defaultdict(list)


def node_id(x, y):
    gx, gy = int(x // 4), int(y // 4)
    for dx in (-1, 0, 1):
        for dy in (-1, 0, 1):
            for i in grid.get((gx + dx, gy + dy), ()):
                q = nodes[i]
                if math.hypot(q[0] - x, q[1] - y) <= NODE_TOL:
                    return i
    i = len(nodes)
    nodes.append((x, y))
    grid[(gx, gy)].append(i)
    return i


edges = defaultdict(dict)
for f in raw["layers"].get("road_network", []):
    for ln in as_lines(f["geom"]):
        pts = [local(p[0], p[1]) for p in ln]
        if len(pts) < 2:
            continue
        for i in range(len(pts) - 1):
            a = node_id(pts[i][0], pts[i][1])
            b = node_id(pts[i + 1][0], pts[i + 1][1])
            if a == b:
                continue
            L = math.hypot(nodes[a][0] - nodes[b][0], nodes[a][1] - nodes[b][1])
            if b not in edges[a] or edges[a][b] > L:
                edges[a][b] = L
                edges[b][a] = L


def components(adj):
    seen, comps = set(), []
    for s in adj:
        if s in seen:
            continue
        comp, stack = [], [s]
        seen.add(s)
        while stack:
            u = stack.pop()
            comp.append(u)
            for v in adj[u]:
                if v not in seen:
                    seen.add(v)
                    stack.append(v)
        comps.append(comp)
    return comps


comps = components({i: list(edges[i]) for i in edges})
print("walk graph: nodes=%d edges=%d comps=%d" % (len(nodes), sum(len(v) for v in edges.values()) // 2, len(comps)))

# 桥接：连通块之间按最近节点对连线，最小生成树方式（全局网格加速）
if len(comps) > 1:
    CELL = 16.0
    comp_of = {}
    for k, comp in enumerate(comps):
        for n in comp:
            comp_of[n] = k
    # 每块取边界节点（度 1 或 2 优先，其次全取）建立候选
    cand = []
    for k, comp in enumerate(comps):
        bd = [n for n in comp if len(edges[n]) <= 2] or comp
        cand.append(bd)

    # 全局网格：cell -> [(node, comp)]
    gcell = defaultdict(list)
    for n in range(len(nodes)):
        if n not in comp_of:
            continue
        q = nodes[n]
        gcell[(int(q[0] // CELL), int(q[1] // CELL))].append(n)

    def nearest_between(pa, pb_set):
        """返回 (pair, dist)，在网格上做环形扩张"""
        best, bd = (None, None), 1e18
        for i in pa:
            p = nodes[i]
            gx, gy = int(p[0] // CELL), int(p[1] // CELL)
            for r in range(0, 8):
                if bd < CELL * r:
                    break
                for dx in range(-r, r + 1):
                    for dy in range(-r, r + 1):
                        if max(abs(dx), abs(dy)) != r:
                            continue
                        for j in gcell.get((gx + dx, gy + dy), ()):
                            if comp_of[j] not in pb_set:
                                continue
                            q = nodes[j]
                            d = math.hypot(q[0] - p[0], q[1] - p[1])
                            if d < bd:
                                bd, best = d, (i, j)
        return best, bd

    order = sorted(range(len(comps)), key=lambda k: -len(comps[k]))
    joined = {order[0]}
    pool = set(order[1:])
    while pool:
        bestc, bestpair, bestd = None, None, 1e18
        for k in pool:
            pair, d = nearest_between(cand[k], joined)
            if pair[0] is not None and d < bestd:
                bestd, bestc, bestpair = d, k, pair
        if bestc is None:
            break
        a, b = bestpair
        L = math.hypot(nodes[a][0] - nodes[b][0], nodes[a][1] - nodes[b][1])
        if b not in edges[a] or edges[a][b] > L:
            edges[a][b] = L
            edges[b][a] = L
        joined.add(bestc)
        pool.discard(bestc)
        print("  bridge comp %d (%.1fm)" % (bestc, bestd))

comps = components({i: list(edges[i]) for i in edges})
keep = set(comps[0]) if comps else set()
print("  after bridge: comps=%d, kept=%d" % (len(comps), len(keep)))

nlng = [r6(clon + nodes[i][0] / MX) for i in range(len(nodes))]
nlat = [r6(clat + nodes[i][1] / MY) for i in range(len(nodes))]
walk_nodes = [[nlng[i], nlat[i]] for i in range(len(nodes))]
walk_edges = []
for a, nb in edges.items():
    if a not in keep:
        continue
    for b, L in nb.items():
        if b not in keep or a >= b:
            continue
        walk_edges.append([a, b, round(L, 1)])
print("  kept nodes=%d edges=%d" % (len(keep), len(walk_edges)))

# 紧凑编码：n=[lng,lat,...]，e=[a,b,len,...]
flat_n = []
for i in range(len(nodes)):
    if i not in keep:
        continue
    flat_n.append(round(nlng[i], 5))
    flat_n.append(round(nlat[i], 5))
remap = {}
idx = 0
for i in range(len(nodes)):
    if i in keep:
        remap[i] = idx
        idx += 1
flat_e = []
for a, b, L in walk_edges:
    flat_e.extend([remap[a], remap[b], L])

# ---------------- 建筑 ----------------
buildings = []
bfeats = []
for b in raw["buildings"]:
    p = b["props"]
    rings = []
    for r in as_rings(b["geom"]):
        s = simplify_ring(r, 0.5, 8.0)
        if s:
            rings.append(s)
    if not rings:
        continue
    floors = int(p.get("floor_ds") or 1)
    h = float(p.get("height") or floors * 3.0)
    name = p.get("name") or ""
    # 最大环作为主轮廓，其余作为附属体块
    rings.sort(key=lambda r: poly_area_local(r), reverse=True)
    gid = p.get("gid")
    bid = "b%s" % gid
    cat = classify(name, floors, h)
    color = p.get("color") or "#e8e2d9"
    rec = {
        "id": bid, "gid": gid, "mapid": str(p.get("mapid") or ""),
        "name": name, "floors": floors, "height": round(h, 1),
        "color": color, "cat": cat,
    }
    buildings.append(rec)
    bfeats.append({
        "type": "Feature",
        "properties": {**rec, "catLabel": CAT_LABEL.get(cat, "其他")},
        "geometry": {"type": "Polygon", "coordinates": [rings[0]]} if len(rings) == 1
        else {"type": "MultiPolygon", "coordinates": [[r] for r in rings]},
    })

buildings.sort(key=lambda x: (x["cat"], x["name"]))
dump(fc(bfeats, "buildings"), os.path.join(OUT, "buildings.geojson"))

# ---------------- 建筑入口（最近步行节点） ----------------
def nearest_node(x, y, cand=None):
    best, bd = -1, 1e18
    rng = cand if cand is not None else range(len(nodes))
    for i in rng:
        if i not in keep:
            continue
        q = nodes[i]
        d = (q[0] - x) ** 2 + (q[1] - y) ** 2
        if d < bd:
            bd, best = d, i
    return best, math.sqrt(bd)


bylnglat = {}
for b in buildings:
    feat = next(f for f in bfeats if f["properties"]["id"] == b["id"])
    coords = feat["geometry"]["coordinates"]
    if feat["geometry"]["type"] == "Polygon":
        rings = [coords[0]]
    else:
        rings = [poly[0] for poly in coords]
    pts = [local(p[0], p[1]) for r in rings for p in r]
    cx = sum(q[0] for q in pts) / len(pts)
    cy = sum(q[1] for q in pts) / len(pts)
    best, bd = -1, 1e18
    for q in pts + [(cx, cy)]:
        i, d = nearest_node(q[0], q[1])
        if d < bd:
            bd, best = d, i
    b["access"] = best
    b["accessDist"] = round(bd, 1)
    b["center"] = [r6(clon + cx / MX), r6(clat + cy / MY)]

dump({"type": "FeatureCollection", "features": [
    {"type": "Feature", "properties": {"id": b["id"], "name": b["name"]},
     "geometry": {"type": "Point", "coordinates": b["center"]}} for b in buildings
]}, os.path.join(OUT, "building-centers.geojson"))

# ---------------- 面图层 ----------------
def pack_polys(features, eps=1.2, min_area=10.0, propfn=None):
    feats = []
    for f in features:
        props = f.get("props") or {}
        for r in as_rings(f["geom"]):
            s = simplify_ring(r, eps, min_area)
            if not s:
                continue
            feats.append({"type": "Feature",
                          "properties": propfn(props) if propfn else {},
                          "geometry": {"type": "Polygon", "coordinates": [s]}})
    return feats


def pack_lines(features, eps=1.0, min_len=6.0, propfn=None):
    feats = []
    for f in features:
        props = f.get("props") or {}
        for ln in as_lines(f["geom"]):
            lm = [local(p[0], p[1]) for p in ln]
            if len(lm) < 2:
                continue
            L = sum(math.hypot(lm[i][0] - lm[i - 1][0], lm[i][1] - lm[i - 1][1]) for i in range(1, len(lm)))
            if L < min_len:
                continue
            keep2 = rdp(lm, eps)
            idx = {}
            for i, q in enumerate(lm):
                idx.setdefault((round(q[0], 2), round(q[1], 2)), i)
            coords = []
            for q in keep2:
                i = idx.get((round(q[0], 2), round(q[1], 2)))
                if i is not None:
                    coords.append([r6(ln[i][0]), r6(ln[i][1])])
            if len(coords) < 2:
                continue
            feats.append({"type": "Feature",
                          "properties": propfn(props) if propfn else {},
                          "geometry": {"type": "LineString", "coordinates": coords}})
    return feats


L = raw["layers"]
dump(fc(pack_polys(L.get("school", []), 2.0, 100.0), "ground"), os.path.join(OUT, "ground.geojson"))
dump(fc(pack_polys(L.get("lvdi", []), 1.5, 25.0), "green"), os.path.join(OUT, "green.geojson"))
dump(fc(pack_polys(L.get("shuixi", []), 1.0, 8.0), "water"), os.path.join(OUT, "water.geojson"))
dump(fc(pack_polys(L.get("daolumian", []), 1.0, 8.0), "roadarea"), os.path.join(OUT, "roadarea.geojson"))
dump(fc(pack_polys(L.get("tingchechang", []), 1.0, 6.0), "parking"), os.path.join(OUT, "parking.geojson"))
dump(fc(pack_polys(L.get("gnm", []), 1.2, 10.0, lambda p: {"type": p.get("type") or "", "fill": p.get("fill") or ""}), "gnm"),
     os.path.join(OUT, "gnm.geojson"))
dump(fc(pack_lines(L.get("paodaoxian", []), 0.8, 12.0), "track"), os.path.join(OUT, "track.geojson"))
dump(fc(pack_lines(L.get("base_roads", []), 1.2, 10.0, lambda p: {"fclass": p.get("fclass") or ""}), "roads"),
     os.path.join(OUT, "roads.geojson"))

trees = []
for f in L.get("shumu", []):
    g = f["geom"]
    if isinstance(g, list) and len(g) == 2 and isinstance(g[0], (int, float)):
        trees.append({"type": "Feature", "properties": {"alias": f["props"].get("alias") or ""},
                      "geometry": {"type": "Point", "coordinates": [r6(g[0]), r6(g[1])]}})
dump(fc(trees, "trees"), os.path.join(OUT, "trees.geojson"))

# ---------------- 楼层 ----------------
fl = L.get("floor", [])
by_mapid = defaultdict(list)
for f in fl:
    mid = str(f["props"].get("mapid") or "")
    if mid:
        by_mapid[mid].append(f)

BID_BY_MAPID = {b["mapid"]: b["id"] for b in buildings if b["mapid"]}
SKIP = {"01011"}          # 该 mapid 每层 304 个 138×137m 重叠面，属数据噪声
floor_index = {}
for mid in sorted(by_mapid):
    bmap = mid[:-2] if len(mid) > 2 else mid
    try:
        lvl = int(mid[-2:])
    except ValueError:
        continue
    bid = BID_BY_MAPID.get(bmap)
    if not bid or bmap in SKIP:
        continue
    feats = []
    for it in by_mapid[mid]:
        for r in as_rings(it["geom"]):
            s = simplify_ring(r, 0.4, 5.0)
            if s:
                feats.append({"type": "Feature", "properties": {"level": lvl, "mapid": bmap},
                              "geometry": {"type": "Polygon", "coordinates": [s]}})
    if not feats:
        continue
    dump(fc(feats, "floor-%s-%d" % (bmap, lvl)), os.path.join(FL, "%s.geojson" % bmap), compact=False)
    floor_index.setdefault(bid, {})[str(lvl)] = "floors/%s.geojson" % bmap

# 同 mapid 多楼层写进同一个文件 → 需要合并
merged = defaultdict(list)
for bid, lv in floor_index.items():
    for lvl, path in lv.items():
        merged[path].append(bid)
# 重新写：每栋楼一个文件包含所有层
for b in buildings:
    mid = b["mapid"]
    if not mid or mid in SKIP:
        continue
    levels = sorted(k for k in by_mapid if k.startswith(mid) and k != mid)
    feats = []
    for k in levels:
        try:
            lvl = int(k[len(mid):])
        except ValueError:
            continue
        for it in by_mapid[k]:
            for r in as_rings(it["geom"]):
                s = simplify_ring(r, 0.4, 5.0)
                if s:
                    feats.append({"type": "Feature", "properties": {"level": lvl, "mapid": mid},
                                  "geometry": {"type": "Polygon", "coordinates": [s]}})
    if not feats:
        continue
    dump(fc(feats, "floors-%s" % mid), os.path.join(FL, "%s.geojson" % mid), compact=False)

avail = {}
for fn in os.listdir(FL):
    if fn.endswith(".geojson"):
        mid = fn[:-len(".geojson")]
        bid = BID_BY_MAPID.get(mid)
        if not bid:
            continue
        d = json.load(open(os.path.join(FL, fn), encoding="utf-8"))
        lv = sorted({f["properties"]["level"] for f in d["features"]})
        avail[bid] = lv

# ---------------- POI ----------------
GATE_LABEL = {"04085": "北门", "04086": "南门", "04087": "东门", "04088": "西门", "04089": "西北门"}
pois = []
for b in buildings:
    if not b["name"]:
        continue
    p = {"id": b["id"], "name": b["name"], "cat": b["cat"],
         "x": b["center"][0], "y": b["center"][1],
         "floors": b["floors"], "mapid": b["mapid"], "levels": avail.get(b["id"], [])}
    if b["mapid"] in GATE_LABEL:
        p["cat"] = "gate"
        p["name"] = GATE_LABEL[b["mapid"]] + "（" + b["name"] + "）"
        p["gate"] = GATE_LABEL[b["mapid"]]
    pois.append(p)

# ---------------- 写 walk / index ----------------
dump({"center": {"lat": clat, "lng": clon},
      "n": flat_n, "e": flat_e,
      "note": "n 为 [lng,lat,...] 扁平数组；e 为 [a,b,lenMeter,...]；坐标为 WGS84"},
     os.path.join(OUT, "walk.json"), compact=False)

index = {
    "schema": "mju-campus-web/2",
    "source": "ksh.mju.edu.cn/campus-map-web 矢量瓦片 (z18)",
    "generatedAt": time.strftime("%Y-%m-%dT%H:%M:%S+08:00"),
    "center": {"lat": clat, "lng": clon},
    "catLabels": CAT_LABEL,
    "counts": {
        "buildings": len(buildings), "pois": len(pois),
        "walkNodes": len(keep), "walkEdges": len(walk_edges),
        "floors": sum(len(v) for v in avail.values()),
        "trees": len(trees),
    },
    "buildings": buildings,
    "pois": pois,
    "levels": avail,
}
dump(index, os.path.join(OUT, "index.json"), compact=False)

print("buildings", len(buildings), "| floors buildings", len(avail), "| pois", len(pois))
for fn in ("buildings.geojson", "ground.geojson", "green.geojson", "water.geojson",
           "roadarea.geojson", "parking.geojson", "roads.geojson", "track.geojson",
           "trees.geojson", "gnm.geojson", "walk.json", "index.json"):
    p = os.path.join(OUT, fn)
    if os.path.exists(p):
        print("  %-20s %7.1f KB" % (fn, os.path.getsize(p) / 1024))

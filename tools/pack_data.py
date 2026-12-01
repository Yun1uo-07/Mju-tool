# -*- coding: utf-8 -*-
"""闽江学院校本部校园地图 · 数据打包（v3，无接缝合并 + 周边环境 + 多层 3D 体块）

输入：
  _ref/ksh-web/buildings.geojson   tab=building  166 栋
  _ref/ksh-web/floors.geojson      tab=floor     606 个楼层轮廓
  _ref/ksh-web/rooms.geojson       tab=room      14285 个房间
  _ref/ksh-web/school.geojson      tab=school    4 个校区（未裁切完整边界）
  _ref/ksh-web/poi-all.json        POI 64
  _ref/ksh-web/dept-all.json       组织机构 40
  _ref/ksh-web/hot.json            热门搜索 10
  _ref/ksh-web/categories.json     POI 分类
  map-data/mju-campus/raw-layers.json  z18 MVT 校内底图
  map-data/mju-campus/raw-env.json     z16 MVT 宽范围周边水系/道路/建筑

输出：web/data/
"""
import json, math, os, time, collections, hashlib
from shapely.geometry import Polygon, MultiPolygon, LineString, mapping
from shapely.ops import unary_union
from shapely.validation import make_valid

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
REF = os.path.join(ROOT, "_ref", "ksh-web")
RAW = os.path.join(ROOT, "map-data", "mju-campus", "raw-layers.json")
ENV_RAW = os.path.join(ROOT, "map-data", "mju-campus", "raw-env.json")
OUT = os.path.join(ROOT, "web", "data")
FLOOR_DIR = os.path.join(OUT, "floors")
ROOM_DIR = os.path.join(OUT, "rooms")
os.makedirs(FLOOR_DIR, exist_ok=True)
os.makedirs(ROOM_DIR, exist_ok=True)

CAMPUS = "04"          # 校本部
ND = 6


def r6(v):
    return round(v, ND)


def jload(p):
    return json.load(open(p, encoding="utf-8"))


def jdump(o, p, indent=None):
    with open(p, "w", encoding="utf-8") as f:
        json.dump(o, f, ensure_ascii=False, separators=None if indent else (",", ":"))


# ============================================================ 建筑
braw = jload(os.path.join(REF, "buildings.geojson"))["features"]
CAT_RULES = [
    ("gate", ["门卫"]),
    ("service", ["门卫", "设备房", "板房", "棚房", "泵房", "配电", "开闭所", "仓库", "车库",
                 "排涝", "预留", "养殖", "连廊", "附楼", "卫室"]),
    ("library", ["图书馆"]),
    ("canteen", ["食堂"]),
    ("dorm", ["立德", "毓英", "行合", "博览", "求实", "明达", "公寓", "宿舍"]),
    ("sport", ["体育馆", "运动场", "田径", "游泳池", "攀岩", "文体中心", "体测", "看台", "操场"]),
    ("teach", ["教学楼"]),
    ("college", ["学院"]),
    ("admin", ["行政楼", "综治", "会议中心", "文化交流", "展厅", "酒店"]),
    ("lab", ["实验", "工训", "科创", "研究院", "信息大楼"]),
]
CAT_LABEL = {"gate": "校门", "library": "图书馆", "canteen": "食堂", "dorm": "宿舍",
             "sport": "体育", "teach": "教学", "college": "学院", "admin": "行政",
             "lab": "科研实验", "service": "后勤", "other": "其他"}
CAT_COLOR = {"gate": "#f59e0b", "library": "#8b5cf6", "canteen": "#ef5350",
             "dorm": "#e5d3af", "sport": "#22c58e", "teach": "#4e95f8",
             "college": "#e2b8be", "admin": "#ec8fb0", "lab": "#38bdf8",
             "service": "#7b8ea8", "other": "#94a3b8"}


def classify(name):
    n = name or ""
    for cat, keys in CAT_RULES:
        for k in keys:
            if k in n:
                return cat
    return "other"


def jitter_factor(mid):
    """按 mapid 生成 ±2.5% 确定性高度微扰，避免成片建筑屋顶完全齐平。"""
    h = int(hashlib.md5(mid.encode()).hexdigest()[:6], 16)
    return 0.975 + (h % 1000) / 1000.0 * 0.05


buildings = []
bfeats = []
for f in braw:
    p = f["properties"]
    mid = str(p.get("mapid") or "")
    if not mid.startswith(CAMPUS):
        continue
    floors = int(p.get("floor_ds") or 1)
    h = float(p.get("height") or floors * 3.0)
    rh = round(h * jitter_factor(mid), 2)
    name = p.get("name") or ""
    cat = classify(name)
    bid = "B" + mid
    rec = {
        "id": bid, "mapid": mid, "name": name,
        "nameEn": p.get("name_en") or "", "alias": p.get("alias") or "",
        "floors": floors, "height": round(h, 1),
        "renderHeight": rh,
        "podiumHeight": rh,
        "baseHeight": float(p.get("baseheight") or 0) or 0.0,
        "color": CAT_COLOR.get(cat, p.get("color") or "#e2e8f0"),
        "srcColor": p.get("color") or "#e2e8f0",
        "cat": cat, "catLabel": CAT_LABEL[cat],
        "gid": p.get("gid"),
    }
    buildings.append(rec)
    bfeats.append({"type": "Feature", "properties": rec, "geometry": f["geometry"]})

buildings.sort(key=lambda x: (x["cat"], x["name"]))
BMAP = {b["mapid"]: b for b in buildings}
BFEAT_BY_MAPID = {f["properties"]["mapid"]: f for f in bfeats}

# 校园中心（校本部建筑包络中心）
xs = [c[0] for f in bfeats for poly in (
    [f["geometry"]["coordinates"]] if f["geometry"]["type"] == "Polygon" else f["geometry"]["coordinates"]
) for ring in poly for c in ring]
ys = [c[1] for f in bfeats for poly in (
    [f["geometry"]["coordinates"]] if f["geometry"]["type"] == "Polygon" else f["geometry"]["coordinates"]
) for ring in poly for c in ring]
CLNG = (min(xs) + max(xs)) / 2
CLAT = (min(ys) + max(ys)) / 2
MX = 111320.0 * math.cos(math.radians(CLAT))
MY = 110540.0
print("campus center %.6f,%.6f  bbox %.5f,%.5f - %.5f,%.5f" % (CLAT, CLNG, min(ys), min(xs), max(ys), max(xs)))

# ============================================================ 楼层轮廓
fraw = jload(os.path.join(REF, "floors.geojson"))["features"]
by_b = collections.defaultdict(list)
for f in fraw:
    p = f["properties"]
    mid = str(p.get("mapid") or "")
    if not mid.startswith(CAMPUS):
        continue
    bmap = mid[:-2]
    try:
        lvl = int(mid[-2:])
    except ValueError:
        continue
    if bmap not in BMAP:
        continue
    by_b[bmap].append({"level": lvl, "geometry": f["geometry"]})

floor_summary = {}
for bmap, items in by_b.items():
    items.sort(key=lambda x: x["level"])
    feats = [{"type": "Feature", "properties": {"level": it["level"]}, "geometry": it["geometry"]}
             for it in items]
    jdump({"type": "FeatureCollection", "name": "floors-" + bmap, "features": feats},
          os.path.join(FLOOR_DIR, bmap + ".json"), indent=1)
    floor_summary[bmap] = sorted({it["level"] for it in items})


def geom_area_deg(g):
    polys = [g["coordinates"]] if g["type"] == "Polygon" else g["coordinates"]
    tot = 0.0
    for poly in polys:
        for idx, ring in enumerate(poly):
            a = abs(sum(ring[i][0] * ring[(i + 1) % len(ring)][1] - ring[(i + 1) % len(ring)][0] * ring[i][1]
                        for i in range(len(ring) - 1)) / 2.0)
            tot += a if idx == 0 else -a
    return max(0.0, tot)


def geom_center_deg(g):
    polys = [g["coordinates"]] if g["type"] == "Polygon" else g["coordinates"]
    xs2, ys2 = [], []
    for poly in polys:
        for p in poly[0]:
            xs2.append(p[0])
            ys2.append(p[1])
    return (sum(xs2) / len(xs2), sum(ys2) / len(ys2)) if xs2 else (0.0, 0.0)


# 生成 3D 分层体块（针对有退台/挑空/塔楼的多层建筑，且楼层几何必须与建筑位置对齐）
tier_feats = []
tiered_count = 0
for bmap, b in BMAP.items():
    items = [it for it in by_b.get(bmap, []) if it["level"] >= 1]
    if len(items) < 2:
        continue
    # 同一楼层可能有多块几何，按层合并面积
    by_lv = collections.defaultdict(list)
    for it in items:
        by_lv[it["level"]].append(it["geometry"])
    levels = sorted(by_lv)
    if len(levels) < 2:
        continue

    def merge_geoms(gs):
        if len(gs) == 1:
            return gs[0]
        polys = []
        for g in gs:
            if g["type"] == "Polygon":
                polys.append(g["coordinates"])
            else:
                polys.extend(g["coordinates"])
        return {"type": "MultiPolygon", "coordinates": polys}

    lv_geoms = {lv: merge_geoms(by_lv[lv]) for lv in levels}
    bx, by_c = geom_center_deg(BFEAT_BY_MAPID[bmap]["geometry"])
    fx, fy_c = geom_center_deg(lv_geoms[levels[0]])
    if math.hypot((fx - bx) * MX, (fy_c - by_c) * MY) > 25.0:
        continue
    lv_areas = {lv: geom_area_deg(lv_geoms[lv]) for lv in levels}
    max_area = max(lv_areas.values())
    min_area = min(lv_areas.values())
    if max_area <= 0 or max_area < min_area * 1.12:
        continue

    # 合并相邻面积相近（差异 <= 5%）的楼层为体块层
    groups = []
    for lv in levels:
        a = lv_areas[lv]
        if a <= 0:
            continue
        if not groups or abs(a - groups[-1]["area"]) > max(groups[-1]["area"], a) * 0.05:
            groups.append({"start": lv, "end": lv, "area": a, "geom": lv_geoms[lv]})
        else:
            groups[-1]["end"] = lv
    if len(groups) < 2:
        continue

    tiered_count += 1
    max_lv = max(b["floors"], levels[-1], 1)
    fh = b["renderHeight"] / max_lv
    base_h = b["baseHeight"]
    b_area = geom_area_deg(BFEAT_BY_MAPID[bmap]["geometry"])

    # 若首层面积接近建筑底廓（>=88%），l-buildings-3d 负责首层裙房，upper 层负责 2..N 层；
    # 若首层面积明显小于建筑底廓（如架空/内院挑空），l-buildings-3d 压薄为 0.6m 基座，所有真实楼层全由 upper 呈现。
    start_idx = 0
    if groups[0]["area"] >= b_area * 0.88:
        b["podiumHeight"] = round(base_h + groups[0]["end"] * fh, 2)
        start_idx = 1
    else:
        b["podiumHeight"] = round(base_h + 0.6, 2)
        start_idx = 0

    for idx in range(start_idx, len(groups)):
        g = groups[idx]
        z0 = round(base_h + (0.6 if (idx == 0 and start_idx == 0) else (g["start"] - 1) * fh), 2)
        z1 = round(base_h + g["end"] * fh, 2)
        if z1 <= z0 + 0.2:
            continue
        tier_feats.append({
            "type": "Feature",
            "properties": {
                "id": b["id"], "mapid": b["mapid"], "cat": b["cat"],
                "color": b["color"], "srcColor": b["srcColor"],
                "baseHeight": z0, "height": z1,
            },
            "geometry": g["geom"],
        })

print("tiered 3D buildings: %d (upper tier features: %d)" % (tiered_count, len(tier_feats)))
jdump({"type": "FeatureCollection", "name": "buildings", "features": bfeats},
      os.path.join(OUT, "buildings.geojson"))
jdump({"type": "FeatureCollection", "name": "building-tiers", "features": tier_feats},
      os.path.join(OUT, "building-tiers.geojson"))

# ============================================================ 房间
rraw = jload(os.path.join(REF, "rooms.geojson"))["features"]
by_br = collections.defaultdict(list)
for f in rraw:
    p = f["properties"]
    mid = str(p.get("mapid") or "")
    if not mid.startswith(CAMPUS):
        continue
    bmap = mid[:5]
    if bmap not in BMAP:
        continue
    lvl = p.get("floor")
    try:
        lvl = int(lvl)
    except (TypeError, ValueError):
        lvl = None
    name = p.get("fjmc")
    dept = p.get("sybm")
    name = "" if str(name) in ("null", "None") else str(name)
    dept = "" if str(dept) in ("null", "None") else str(dept)
    by_br[bmap].append({
        "gid": p.get("gid"),
        "mapid": mid,
        "no": str(p.get("fjh") or ""),
        "name": name,
        "dept": dept,
        "level": lvl,
        "type": str(p.get("fjyt") or "") if str(p.get("fjyt")) not in ("null", "None") else "",
        "geometry": f["geometry"],
    })

room_summary = {}
for bmap, items in by_br.items():
    items.sort(key=lambda x: (x["level"] if x["level"] is not None else 99, x["no"]))
    jdump({"type": "FeatureCollection", "name": "rooms-" + bmap,
           "features": [{"type": "Feature",
                         "properties": {k: v for k, v in it.items() if k != "geometry"},
                         "geometry": it["geometry"]} for it in items]},
          os.path.join(ROOM_DIR, bmap + ".json"), indent=1)
    room_summary[bmap] = {
        "count": len(items),
        "levels": sorted({it["level"] for it in items if it["level"] is not None}),
        "named": sum(1 for it in items if it["name"]),
    }

# ============================================================ POI / 部门 / 分类 / 热门
poi = jload(os.path.join(REF, "poi-all.json"))
dept = jload(os.path.join(REF, "dept-all.json"))
cats = jload(os.path.join(REF, "categories.json"))
hot = jload(os.path.join(REF, "hot.json")).get("content", [])


def clean_poi(x):
    return {
        "id": x.get("id"), "uuid": x.get("uuid"), "name": x.get("name"),
        "address": x.get("address"), "phone": x.get("phone"),
        "heat": x.get("heat"), "lon": x.get("lonlatTwodim", "").split(",")[0],
        "lat": x.get("lonlatTwodim", "").split(",")[1] if "," in (x.get("lonlatTwodim") or "") else None,
        "lng": (x.get("lonlatTwodim") or "").split(",")[0],
        "cat": x.get("largeCategory"), "icon": x.get("oneIcon"),
        "dataType": x.get("dataType"), "details": x.get("details"),
        "panoramaUrl": x.get("panoramaUrl"), "showLevel": x.get("showLevel"),
    }


poi_c = [clean_poi(x) for x in poi]
dept_c = [{
    "id": x.get("id"), "pid": x.get("pid"), "name": x.get("name"),
    "url": x.get("eaddress"), "address": x.get("address"), "phone": x.get("phone"),
    "heat": x.get("heat"), "lng": (x.get("lonlatTwodim") or "").split(",")[0],
    "lat": (x.get("lonlatTwodim") or "").split(",")[1] if "," in (x.get("lonlatTwodim") or "") else None,
    "details": x.get("details"), "uuid": x.get("uuid"),
} for x in dept]

jdump({"poi": poi_c, "dept": dept_c, "categories": cats,
       "hot": [{"text": h.get("content"), "heat": h.get("heat")} for h in hot]},
      os.path.join(OUT, "poi.json"), indent=1)

# ============================================================ Shapely 无缝几何工具
raw = jload(RAW)
env_raw = jload(ENV_RAW) if os.path.exists(ENV_RAW) else {"layers": {}}


def local(lng, lat):
    return ((lng - CLNG) * MX, (lat - CLAT) * MY)


def to_shapely_polys(geom):
    """把 Polygon / MultiPolygon 坐标安全转为有效 shapely Polygon 列表（保留孔洞）。"""
    if not geom or isinstance(geom[0], (int, float)):
        return []
    if isinstance(geom[0][0], (int, float)):
        polys_coords = [[geom]]
    elif isinstance(geom[0][0][0], (int, float)):
        polys_coords = [geom]
    else:
        polys_coords = geom

    out = []
    for rings in polys_coords:
        if not rings or len(rings[0]) < 3:
            continue
        shell = rings[0]
        holes = [r for r in rings[1:] if len(r) >= 3]
        try:
            p = Polygon(shell, holes)
            if not p.is_valid:
                p = make_valid(p)
            if p.geom_type == "Polygon":
                if not p.is_empty:
                    out.append(p)
            elif p.geom_type in ("MultiPolygon", "GeometryCollection"):
                for g in p.geoms:
                    if g.geom_type == "Polygon" and not g.is_empty:
                        out.append(g)
        except Exception:
            continue
    return out


def round_coords(coords):
    if isinstance(coords[0], (int, float)):
        return [r6(coords[0]), r6(coords[1])]
    return [round_coords(c) for c in coords]


def union_polys(feats, simp_m=0.8, min_area_m2=6.0):
    """跨瓦片合并多边形（消除瓦片接缝，保留孔洞），返回 GeoJSON Feature 列表。"""
    geoms = []
    for f in feats:
        geoms.extend(to_shapely_polys(f["geom"]))
    if not geoms:
        return []
    u = unary_union(geoms)
    deg_tol = simp_m / 110540.0
    min_deg2 = min_area_m2 / (MX * MY)
    if deg_tol > 0:
        u = u.simplify(deg_tol, preserve_topology=True)
    parts = [u] if u.geom_type == "Polygon" else (list(u.geoms) if hasattr(u, "geoms") else [])
    out = []
    for p in parts:
        if p.geom_type != "Polygon" or p.area < min_deg2:
            continue
        gj = mapping(p)
        gj["coordinates"] = round_coords(gj["coordinates"])
        out.append({"type": "Feature", "properties": {}, "geometry": gj})
    return out


def as_lines(g):
    if not g or isinstance(g[0], (int, float)):
        return []
    if isinstance(g[0][0], (int, float)):
        return [g]
    return list(g)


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


def lines(feats, eps=1.0, min_len=6.0, propfn=None):
    out = []
    for f in feats:
        for ln in as_lines(f["geom"]):
            lm = [local(*p) for p in ln]
            if len(lm) < 2:
                continue
            L2 = sum(math.hypot(lm[i][0] - lm[i - 1][0], lm[i][1] - lm[i - 1][1]) for i in range(1, len(lm)))
            if L2 < min_len:
                continue
            kept = rdp(lm, eps) if eps > 0 else lm
            idx = {(round(q[0], 2), round(q[1], 2)): i for i, q in enumerate(lm)}
            co = [[r6(ln[i][0]), r6(ln[i][1])] for q in kept
                  for i in [idx.get((round(q[0], 2), round(q[1], 2)))] if i is not None]
            if len(co) >= 2:
                out.append({"type": "Feature",
                            "properties": propfn(f.get("props") or {}) if propfn else {},
                            "geometry": {"type": "LineString", "coordinates": co}})
    return out


# ============================================================ 校界 + 周边底土
school_raw = jload(os.path.join(REF, "school.geojson"))
ground_feats = [
    {"type": "Feature", "properties": {"name": "校本部"}, "geometry": f["geometry"]}
    for f in school_raw["features"] if str(f["properties"].get("mapid")) == CAMPUS
]

# 宽范围底土多边形（覆盖 z16 周边区域，避免校外黑洞）
LAND_BOX = [[119.138, 26.048], [119.186, 26.048], [119.186, 26.090], [119.138, 26.090], [119.138, 26.048]]
land_feats = [{"type": "Feature", "properties": {}, "geometry": {"type": "Polygon", "coordinates": [LAND_BOX]}}]

L = raw["layers"]
EL = env_raw.get("layers", {})

# gnm 按 (type, fill) 分组合并，保留操场环状孔洞与场线
gnm_groups = collections.defaultdict(list)
for f in L.get("gnm", []):
    p = f.get("props") or {}
    gnm_groups[(p.get("type") or "", p.get("fill") or "")].append(f)
gnm_feats = []
for (t, fill), items in gnm_groups.items():
    for ft in union_polys(items, simp_m=0.4, min_area_m2=2.0):
        ft["properties"] = {"t": t, "fill": fill}
        gnm_feats.append(ft)

# 周边环境水系（z16 宽范围 base_water + z18 base_water）与河道线
env_water_feats = union_polys(L.get("base_water", []) + EL.get("base_water", []), simp_m=1.2, min_area_m2=20.0)
env_waterways_feats = lines(EL.get("base_waterways", []) + L.get("base_waterways", []), eps=1.5, min_len=8.0)

# 周边道路（z16 宽范围 base_roads + daoluxiaowai）
env_roads_feats = lines(
    EL.get("base_roads", []) + EL.get("daoluxiaowai", []),
    eps=1.2, min_len=10.0, propfn=lambda p: {"fclass": p.get("fclass") or "", "name": p.get("name") or ""}
)
# 校外建筑
env_buildings_feats = union_polys(EL.get("base_buildings", []), simp_m=0.8, min_area_m2=10.0)
# 周边绿地（z16 + z18 合并）
green_feats = union_polys(L.get("lvdi", []) + EL.get("lvdi", []), simp_m=0.8, min_area_m2=15.0)

base = {
    "land": land_feats,
    "ground": ground_feats,
    "green": green_feats,
    "water": union_polys(L.get("shuixi", []), simp_m=0.5, min_area_m2=4.0),
    "yzdm": union_polys(L.get("yzdm", []), simp_m=0.5, min_area_m2=4.0),
    "roadArea": union_polys(L.get("daolumian", []), simp_m=0.5, min_area_m2=4.0),
    "parking": union_polys(L.get("tingchechang", []), simp_m=0.5, min_area_m2=4.0),
    "gnm": gnm_feats,
    "roads": lines(L.get("base_roads", []) + L.get("daoluxiaowai", []), 0.6, 2.0, lambda p: {"fclass": p.get("fclass") or ""}),
    "track": lines(L.get("paodaoxian", []), 0.25, 0.5),
    "trees": [{"type": "Feature", "properties": {"a": f["props"].get("alias") or ""},
               "geometry": {"type": "Point", "coordinates": [r6(f["geom"][0]), r6(f["geom"][1])]}}
              for f in L.get("shumu", [])
              if isinstance(f["geom"], list) and len(f["geom"]) == 2 and isinstance(f["geom"][0], (int, float))],
    "envWater": env_water_feats,
    "envWaterways": env_waterways_feats,
    "envRoads": env_roads_feats,
    "envBuildings": env_buildings_feats,
}
for k, v in base.items():
    jdump({"type": "FeatureCollection", "name": k, "features": v}, os.path.join(OUT, k + ".geojson"))

# ============================================================ 步行网
NODE_TOL = 0.06
nodes = []
grid = collections.defaultdict(list)


def nid(x, y):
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


edges = collections.defaultdict(dict)
for f in L.get("road_network", []):
    for ln in as_lines(f["geom"]):
        pts = [local(*p) for p in ln]
        for i in range(len(pts) - 1):
            a, b = nid(*pts[i]), nid(*pts[i + 1])
            if a == b:
                continue
            L2 = math.hypot(nodes[a][0] - nodes[b][0], nodes[a][1] - nodes[b][1])
            if b not in edges[a] or edges[a][b] > L2:
                edges[a][b] = L2
                edges[b][a] = L2


def comps_of(adj):
    seen, cs = set(), []
    for s in adj:
        if s in seen:
            continue
        c, st = [], [s]
        seen.add(s)
        while st:
            u = st.pop()
            c.append(u)
            for v in adj[u]:
                if v not in seen:
                    seen.add(v)
                    st.append(v)
        cs.append(c)
    return cs


cs = comps_of({i: list(edges[i]) for i in edges})
print("walk nodes=%d edges=%d comps=%d" % (len(nodes), sum(len(v) for v in edges.values()) // 2, len(cs)))
if len(cs) > 1:
    CELL = 16.0
    comp_of = {n: k for k, c in enumerate(cs) for n in c}
    cand = [[n for n in c if len(edges[n]) <= 2] or c for c in cs]
    gcell = collections.defaultdict(list)
    for n in comp_of:
        q = nodes[n]
        gcell[(int(q[0] // CELL), int(q[1] // CELL))].append(n)

    def nearest(pa, pbset):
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
                            if comp_of[j] not in pbset:
                                continue
                            q = nodes[j]
                            d = math.hypot(q[0] - p[0], q[1] - p[1])
                            if d < bd:
                                bd, best = d, (i, j)
        return best, bd

    order = sorted(range(len(cs)), key=lambda k: -len(cs[k]))
    joined, pool = {order[0]}, set(order[1:])
    while pool:
        bc, bp, bd = None, None, 1e18
        for k in pool:
            pr, d = nearest(cand[k], joined)
            if pr[0] is not None and d < bd:
                bd, bc, bp = d, k, pr
        if bc is None:
            break
        a, b = bp
        L2 = math.hypot(nodes[a][0] - nodes[b][0], nodes[a][1] - nodes[b][1])
        if b not in edges[a] or edges[a][b] > L2:
            edges[a][b] = L2
            edges[b][a] = L2
        joined.add(bc)
        pool.discard(bc)

cs = comps_of({i: list(edges[i]) for i in edges})
keep = set(cs[0]) if cs else set()
print("  after bridge comps=%d kept=%d" % (len(cs), len(keep)))

remap, flat_n, flat_e = {}, [], []
for i in sorted(keep):
    remap[i] = len(remap)
    flat_n.append(round(nodes[i][0], 1))
    flat_n.append(round(nodes[i][1], 1))
for a in sorted(keep):
    for b, L2 in edges[a].items():
        if b in remap and a < b:
            flat_e.extend([remap[a], remap[b], round(L2, 1)])
jdump({"center": {"lat": round(CLAT, 6), "lng": round(CLNG, 6)},
       "n": flat_n, "e": flat_e,
       "note": "n=[x,y,...] 本地米制（以东为 x、以北为 y，原点=校园中心）；e=[a,b,lenM,...]"},
      os.path.join(OUT, "walk.json"), indent=1)

# ============================================================ 索引
index = {
    "schema": "mju-campus/3",
    "campus": "校本部",
    "generatedAt": time.strftime("%Y-%m-%dT%H:%M:%S+08:00"),
    "sources": {
        "tiles": "https://ksh.mju.edu.cn/gisplatform/mvt/groupMvt/base_layers/{z}/{x}/{y}.pbf",
        "geojson": "https://ksh.mju.edu.cn/gisplatform/search/getGeojson?tab=building|floor|room|school",
        "poi": "https://ksh.mju.edu.cn/campusMapManage/mapIndex/getMapPoiListWithIcon",
        "dept": "https://ksh.mju.edu.cn/campusMapManage/mapIndex/getMapDepartmentListWithMapIcon",
    },
    "center": {"lat": round(CLAT, 6), "lng": round(CLNG, 6)},
    "catLabels": CAT_LABEL,
    "catColors": CAT_COLOR,
    "counts": {
        "buildings": len(buildings),
        "withFloors": len(floor_summary),
        "withRooms": len(room_summary),
        "floors": sum(len(v) for v in floor_summary.values()),
        "rooms": sum(v["count"] for v in room_summary.values()),
        "namedRooms": sum(v["named"] for v in room_summary.values()),
        "poi": len(poi_c), "dept": len(dept_c),
        "walkNodes": len(flat_n) // 2, "walkEdges": len(flat_e) // 3,
        "trees": len(base["trees"]),
    },
    "buildings": buildings,
    "floors": floor_summary,
    "rooms": room_summary,
}
jdump(index, os.path.join(OUT, "index.json"), indent=1)

print()
print("buildings %d | 楼层 %d | 房间 %d（有名 %d）| POI %d | 部门 %d" % (
    len(buildings), index["counts"]["floors"], index["counts"]["rooms"],
    index["counts"]["namedRooms"], len(poi_c), len(dept_c)))
for fn in sorted(os.listdir(OUT)):
    p = os.path.join(OUT, fn)
    if os.path.isfile(p):
        print("  %-24s %8.1f KB" % (fn, os.path.getsize(p) / 1024))
print("  floors/ %d 文件  rooms/ %d 文件" % (len(os.listdir(FLOOR_DIR)), len(os.listdir(ROOM_DIR))))

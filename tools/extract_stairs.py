# -*- coding: utf-8 -*-
"""从已缓存的 z18 floor + indoorxian 瓦片快速提取全校每层楼的楼梯间几何，输出 web/data/stairs/<bmap>.json。"""
import collections
import glob
import json
import math
import os
import time
import mapbox_vector_tile
from shapely.geometry import LineString, MultiPoint, shape
from shapely.ops import unary_union
from shapely.strtree import STRtree

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
FLOOR_CACHE = os.path.join(ROOT, "_build", "ksh", "tiles")
INDOOR_CACHE = os.path.join(ROOT, "_build", "ksh", "indoor_tiles")
FLOOR_DIR = os.path.join(ROOT, "web", "data", "floors")
ROOM_DIR = os.path.join(ROOT, "web", "data", "rooms")
OUT_DIR = os.path.join(ROOT, "web", "data", "stairs")
os.makedirs(OUT_DIR, exist_ok=True)
Z = 18


def num2deg(x, y, z):
    n = 2 ** z
    return [x / n * 360.0 - 180.0, math.degrees(math.atan(math.sinh(math.pi * (1 - 2 * y / n))))]


def load_cached_mvt():
    mvt_floors = collections.defaultdict(list)
    mvt_lines = collections.defaultdict(list)

    for fp in glob.glob(os.path.join(INDOOR_CACHE, "indoorxian_18_*.pbf")):
        raw = open(fp, "rb").read()
        if not raw:
            continue
        parts = os.path.basename(fp).split("_")
        tx, ty = int(parts[2]), int(parts[3].split(".")[0])
        try:
            dec = mapbox_vector_tile.decode(raw, default_options={"y_coord_down": True}).get("indoorxian", {})
        except Exception:
            continue
        ext = dec.get("extent", 4096)
        for f in dec.get("features", []):
            mid = str(f["properties"].get("mapid") or "")
            if not mid.startswith("04"):
                continue
            g = f["geometry"]
            gt = g["type"]
            if gt in ("LineString", "MultiLineString"):
                lines = [g["coordinates"]] if gt == "LineString" else g["coordinates"]
                for ln in lines:
                    mvt_lines[mid].append([num2deg(tx + pt[0] / ext, ty + pt[1] / ext, Z) for pt in ln])

    for fp in glob.glob(os.path.join(INDOOR_CACHE, "floor_18_*.pbf")):
        raw = open(fp, "rb").read()
        if not raw:
            continue
        parts = os.path.basename(fp).split("_")
        tx, ty = int(parts[2]), int(parts[3].split(".")[0])
        try:
            dec = mapbox_vector_tile.decode(raw, default_options={"y_coord_down": True}).get("floor", {})
        except Exception:
            continue
        ext = dec.get("extent", 4096)
        for f in dec.get("features", []):
            mid = str(f["properties"].get("mapid") or "")
            if not mid.startswith("04"):
                continue
            g = f["geometry"]
            gt = g["type"]
            if gt in ("Polygon", "MultiPolygon"):
                polys = [g["coordinates"]] if gt == "Polygon" else g["coordinates"]
                for poly in polys:
                    for pt in poly[0]:
                        mvt_floors[mid].append(num2deg(tx + pt[0] / ext, ty + pt[1] / ext, Z))
    return mvt_floors, mvt_lines


def main():
    t0 = time.time()
    mvt_floors, mvt_lines = load_cached_mvt()
    print(f"Loaded {len(mvt_floors)} floor mapids, {len(mvt_lines)} xian mapids in {time.time()-t0:.2f}s")

    total_files = 0
    total_stairs = 0
    for fp in sorted(glob.glob(os.path.join(FLOOR_DIR, "*.json"))):
        bmap = os.path.splitext(os.path.basename(fp))[0]
        fd = json.load(open(fp, encoding="utf-8"))
        by_lv = collections.defaultdict(list)
        for ft in fd.get("features", []):
            by_lv[ft["properties"]["level"]].append(shape(ft["geometry"]).buffer(0))

        rp = os.path.join(ROOM_DIR, f"{bmap}.json")
        rooms_by_lv = collections.defaultdict(list)
        if os.path.exists(rp):
            rd = json.load(open(rp, encoding="utf-8"))
            for ft in rd.get("features", []):
                rooms_by_lv[ft["properties"].get("level")].append(shape(ft["geometry"]).buffer(0))

        out_feats = []
        for lv in sorted(by_lv):
            mid = f"{bmap}{lv:02d}" if lv >= 0 else None
            if not mid or mid not in mvt_lines:
                continue
            fgeom = unary_union(by_lv[lv])
            if fgeom.is_empty:
                continue
            fb = fgeom.bounds
            cos_lat = math.cos(math.radians((fb[1] + fb[3]) / 2))

            ref_pts = mvt_floors.get(mid)
            if not ref_pts or len(ref_pts) < 3:
                ref_pts = [pt for ln in mvt_lines[mid] for pt in ln]
            mb = (
                min(p[0] for p in ref_pts), min(p[1] for p in ref_pts),
                max(p[0] for p in ref_pts), max(p[1] for p in ref_pts),
            )
            dx_off = ((fb[0] + fb[2]) / 2) - ((mb[0] + mb[2]) / 2)
            dy_off = ((fb[1] + fb[3]) / 2) - ((mb[1] + mb[3]) / 2)

            shrunk_rooms = [g.buffer(-1.2e-6) for g in rooms_by_lv[lv] if not g.is_empty]
            shrunk_rooms = [g for g in shrunk_rooms if not g.is_empty]
            room_tree = STRtree(shrunk_rooms) if shrunk_rooms else None

            segs = []
            for ln in mvt_lines[mid]:
                shifted = [(p[0] + dx_off, p[1] + dy_off) for p in ln]
                for a, b in zip(shifted, shifted[1:]):
                    dx_m = (b[0] - a[0]) * cos_lat * 111320.0
                    dy_m = (b[1] - a[1]) * 111320.0
                    L = math.hypot(dx_m, dy_m)
                    if 0.65 <= L <= 4.2:
                        mx, my = (a[0] + b[0]) / 2, (a[1] + b[1]) / 2
                        if not (fb[0] - 2e-5 <= mx <= fb[2] + 2e-5 and fb[1] - 2e-5 <= my <= fb[3] + 2e-5):
                            continue
                        ls = LineString([a, b])
                        if room_tree is not None:
                            hit_idx = room_tree.query(ls, predicate="intersects")
                            if len(hit_idx) > 0:
                                continue
                        ang = math.atan2(dy_m, dx_m) % math.pi
                        segs.append((ls, ang, L, mx * cos_lat * 111320.0, my * 111320.0))

            # Fast grid-indexed parallel segment clustering (~O(n))
            cell = 1.5
            grid = collections.defaultdict(list)
            for idx, item in enumerate(segs):
                gx, gy = int(item[3] // cell), int(item[4] // cell)
                grid[(gx, gy)].append(idx)

            used = [False] * len(segs)
            for i in range(len(segs)):
                if used[i]:
                    continue
                q = [i]
                used[i] = True
                cl = [segs[i]]
                while q:
                    cur = q.pop()
                    _, ang1, L1, x1, y1 = segs[cur]
                    gx, gy = int(x1 // cell), int(y1 // cell)
                    for nx in (gx - 1, gx, gx + 1):
                        for ny in (gy - 1, gy, gy + 1):
                            for j in grid.get((nx, ny), ()):
                                if used[j]:
                                    continue
                                _, ang2, L2, x2, y2 = segs[j]
                                if abs(L1 - L2) > max(0.35, 0.25 * max(L1, L2)):
                                    continue
                                da = abs(ang1 - ang2)
                                if min(da, math.pi - da) >= 0.08:
                                    continue
                                if math.hypot(x1 - x2, y1 - y2) < 1.35:
                                    used[j] = True
                                    q.append(j)
                                    cl.append(segs[j])
                if len(cl) >= 5:
                    pts = [pt for item in cl for pt in item[0].coords]
                    hull = MultiPoint(pts).convex_hull
                    if hull.geom_type == "Polygon" and hull.area > 0:
                        area_m2 = hull.area * cos_lat * (111320.0 ** 2)
                        if 1.0 <= area_m2 <= 85.0:
                            coords = [[round(x, 6), round(y, 6)] for x, y in hull.exterior.coords]
                            treads = [
                                [[round(a[0], 6), round(a[1], 6)], [round(b[0], 6), round(b[1], 6)]]
                                for item in cl
                                for a, b in [(item[0].coords[0], item[0].coords[1])]
                            ]
                            out_feats.append({
                                "type": "Feature",
                                "properties": {"level": lv, "kind": "stair", "treads": treads},
                                "geometry": {"type": "Polygon", "coordinates": [coords]},
                            })

        if out_feats:
            total_files += 1
            total_stairs += len(out_feats)
            with open(os.path.join(OUT_DIR, f"{bmap}.json"), "w", encoding="utf-8") as f:
                json.dump({"type": "FeatureCollection", "features": out_feats}, f, ensure_ascii=False, separators=(",", ":"))

    print(f"Done in {time.time()-t0:.2f}s: {total_files} buildings, {total_stairs} stairwells")


if __name__ == "__main__":
    main()

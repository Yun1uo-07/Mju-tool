"""Generate the missing 26 sports courts west of 实验实训大楼 (04068)
from 总平面.pdf CAD vector coordinates and append them cleanly to
web/data/gnm.geojson, web/data/track.geojson, and web/data/poi.json.

Idempotent: removes any existing features with properties.src == 'siteplan_shixun'
before writing.
"""

import json
import math
from pathlib import Path

import numpy as np

ROOT = Path(__file__).resolve().parents[1]
GNM_PATH = ROOT / 'web/data/gnm.geojson'
TRACK_PATH = ROOT / 'web/data/track.geojson'
POI_PATH = ROOT / 'web/data/poi.json'

# Least-squares affine fit from 总平面.pdf (pt) -> WGS84 (lng, lat)
# Control points: 3 existing tennis courts + 04068 NW/NE corners + 04091 center
PTS_PDF = np.array([
    [1089.55, 2336.16, 1.0],
    [1114.48, 2336.16, 1.0],
    [1139.32, 2336.16, 1.0],
    [1292.14, 2357.58, 1.0],
    [1379.80, 2357.58, 1.0],
    [1414.54, 2371.44, 1.0],
])
PTS_GEO = np.array([
    [119.161069, 26.064307],
    [119.161249, 26.064310],
    [119.161429, 26.064310],
    [119.1625176, 26.0641740],
    [119.1631572, 26.0641780],
    [119.1634135, 26.0641025],
])
M, _, _, _ = np.linalg.lstsq(PTS_PDF, PTS_GEO, rcond=None)

# Local meters-per-PDF-pt along the PDF X and Y axes
V_X = M[0] * np.array([100001.0, 110790.0])
V_Y = M[1] * np.array([100001.0, 110790.0])
M_PER_PT_X = float(np.linalg.norm(V_X))  # ~0.7207 m/pt
M_PER_PT_Y = float(np.linalg.norm(V_Y))  # ~0.7266 m/pt


def p2g(x, y):
    r = np.array([x, y, 1.0]) @ M
    return [round(float(r[0]), 6), round(float(r[1]), 6)]


def m_to_pdf(cx, cy, xm, ym):
    """Convert court-local offsets in meters (xm right, ym up-south) to PDF pt."""
    return cx + xm / M_PER_PT_X, cy + ym / M_PER_PT_Y


def rect_ring(x0, y0, x1, y1):
    return [p2g(x0, y0), p2g(x1, y0), p2g(x1, y1), p2g(x0, y1), p2g(x0, y0)]


def poly_feat(ring, fill, kind):
    return {
        'type': 'Feature',
        'properties': {'fill': fill, 'kind': kind, 'src': 'siteplan_shixun'},
        'geometry': {'type': 'Polygon', 'coordinates': [ring]},
    }


def line_feat(pts_pdf):
    return {
        'type': 'Feature',
        'properties': {'src': 'siteplan_shixun'},
        'geometry': {'type': 'LineString', 'coordinates': [p2g(x, y) for x, y in pts_pdf]},
    }


def make_basketball(cx, cy):
    """Return (court_polygon, track_lines) for a 15.0m x 28.0m FIBA court."""
    hw, hh = 7.5, 14.0
    kw, kl = 2.45, 5.8  # painted key half-width & depth from baseline

    def pt(xm, ym):
        return m_to_pdf(cx, cy, xm, ym)

    # Notched court fill so terracotta apron shows inside both free-throw keys
    notch_pdf = [
        pt(-hw, -hh), pt(-kw, -hh), pt(-kw, -hh + kl), pt(kw, -hh + kl), pt(kw, -hh),
        pt(hw, -hh), pt(hw, hh),
        pt(kw, hh), pt(kw, hh - kl), pt(-kw, hh - kl), pt(-kw, hh),
        pt(-hw, hh), pt(-hw, -hh),
    ]
    poly = poly_feat([p2g(x, y) for x, y in notch_pdf], '#5ABD7D', 'basketball')

    lines = []
    # Outer boundary & half-court line
    lines.append(line_feat([pt(-hw, -hh), pt(hw, -hh), pt(hw, hh), pt(-hw, hh), pt(-hw, -hh)]))
    lines.append(line_feat([pt(-hw, 0), pt(hw, 0)]))

    # Center circle (r = 1.8m)
    cc = [pt(1.8 * math.cos(a), 1.8 * math.sin(a)) for a in [i * 2 * math.pi / 24 for i in range(25)]]
    lines.append(line_feat(cc))

    # Both ends: key box, free-throw semicircle, 3-pt arc, backboard + hoop
    for s in (-1, 1):
        y_base = s * hh
        y_ft = s * (hh - kl)
        lines.append(line_feat([pt(-kw, y_base), pt(-kw, y_ft), pt(kw, y_ft), pt(kw, y_base)]))
        # Free-throw semicircle into the court
        ft_arc = [
            pt(1.8 * math.cos(a), y_ft - s * 1.8 * math.sin(a))
            for a in [i * math.pi / 12 for i in range(13)]
        ]
        lines.append(line_feat(ft_arc))
        # 3-point arc (r = 6.75m centered 1.575m from baseline, corners at x = +-6.6m)
        y_hoop = s * (hh - 1.575)
        a_max = math.acos(6.6 / 6.75)
        # Straight corner lines + arc
        y_join = y_hoop - s * math.sqrt(6.75 ** 2 - 6.6 ** 2)
        arc_pts = [pt(-6.6, y_base), pt(-6.6, y_join)]
        for i in range(21):
            ang = (math.pi - a_max) - i * (math.pi - 2 * a_max) / 20
            arc_pts.append(pt(6.75 * math.cos(ang), y_hoop - s * 6.75 * math.sin(ang)))
        arc_pts.extend([pt(6.6, y_join), pt(6.6, y_base)])
        lines.append(line_feat(arc_pts))
        # Backboard
        lines.append(line_feat([pt(-0.9, s * (hh - 1.2)), pt(0.9, s * (hh - 1.2))]))

    return poly, lines


def make_volleyball(cx, cy):
    """Return (court_polygon, track_lines) for a 9.0m x 18.0m volleyball court."""
    hw, hh = 4.5, 9.0

    def pt(xm, ym):
        return m_to_pdf(cx, cy, xm, ym)

    poly = poly_feat(
        [p2g(*pt(-hw, -hh)), p2g(*pt(hw, -hh)), p2g(*pt(hw, hh)), p2g(*pt(-hw, hh)), p2g(*pt(-hw, -hh))],
        '#5ABD7D',
        'volleyball',
    )
    lines = [
        line_feat([pt(-hw, -hh), pt(hw, -hh), pt(hw, hh), pt(-hw, hh), pt(-hw, -hh)]),
        line_feat([pt(-hw - 0.6, 0), pt(hw + 0.6, 0)]),  # net line
        line_feat([pt(-hw, -3.0), pt(hw, -3.0)]),        # north attack line
        line_feat([pt(-hw, 3.0), pt(hw, 3.0)]),          # south attack line
    ]
    return poly, lines


def make_badminton(cx, cy):
    """Return (court_polygon, track_lines) for a 6.10m x 13.40m BWF court."""
    hw, hh = 3.05, 6.70
    sw = 2.59       # singles sideline half-width
    short_s = 1.98  # short service line from net
    long_d = 5.94   # doubles long service line from net (6.70 - 0.76)

    def pt(xm, ym):
        return m_to_pdf(cx, cy, xm, ym)

    poly = poly_feat(
        [p2g(*pt(-hw, -hh)), p2g(*pt(hw, -hh)), p2g(*pt(hw, hh)), p2g(*pt(-hw, hh)), p2g(*pt(-hw, -hh))],
        '#EB9C8A',
        'badminton',
    )
    lines = [
        line_feat([pt(-hw, -hh), pt(hw, -hh), pt(hw, hh), pt(-hw, hh), pt(-hw, -hh)]),
        line_feat([pt(-sw, -hh), pt(-sw, hh)]),
        line_feat([pt(sw, -hh), pt(sw, hh)]),
        line_feat([pt(-hw - 0.35, 0), pt(hw + 0.35, 0)]),  # net
        line_feat([pt(-hw, -short_s), pt(hw, -short_s)]),
        line_feat([pt(-hw, short_s), pt(hw, short_s)]),
        line_feat([pt(-hw, -long_d), pt(hw, -long_d)]),
        line_feat([pt(-hw, long_d), pt(hw, long_d)]),
        line_feat([pt(0, -hh), pt(0, -short_s)]),
        line_feat([pt(0, short_s), pt(0, hh)]),
    ]
    return poly, lines


def main():
    gnm = json.load(open(GNM_PATH, encoding='utf-8'))
    trk = json.load(open(TRACK_PATH, encoding='utf-8'))
    poi_data = json.load(open(POI_PATH, encoding='utf-8'))

    gnm['features'] = [f for f in gnm['features'] if f.get('properties', {}).get('src') != 'siteplan_shixun']
    trk['features'] = [f for f in trk['features'] if f.get('properties', {}).get('src') != 'siteplan_shixun']
    poi_data['poi'] = [p for p in poi_data.get('poi', []) if p.get('id') != 'mju_shixun_courts']

    aprons = []
    courts = []
    lines = []

    # Row 1: 6 Basketball Courts (y: 2363.88..2408.16)
    r1_xs = [1117.18, 1143.46, 1169.74, 1196.02, 1222.48, 1248.76, 1275.04]
    aprons.append(poly_feat(rect_ring(r1_xs[0], 2363.88, r1_xs[-1], 2408.16), '#EB9C8A', 'court_apron'))
    for i in range(6):
        c, lns = make_basketball((r1_xs[i] + r1_xs[i + 1]) / 2, (2363.88 + 2408.16) / 2)
        courts.append(c)
        lines.extend(lns)

    # Row 2: 6 Volleyball Courts (y: 2410.14..2443.44)
    r2_xs = [1150.48, 1171.18, 1191.88, 1212.76, 1233.46, 1254.16, 1275.04]
    aprons.append(poly_feat(rect_ring(r2_xs[0], 2410.14, r2_xs[-1], 2443.44), '#497583', 'court_apron'))
    for i in range(6):
        c, lns = make_volleyball((r2_xs[i] + r2_xs[i + 1]) / 2, (2410.14 + 2443.44) / 2)
        courts.append(c)
        lines.extend(lns)

    # Rows 3 & 4: 12 Badminton Courts (y: 2445.42..2499.06, 2x6)
    r34_xs = [1174.60, 1191.34, 1208.08, 1224.82, 1241.56, 1258.30, 1275.04]
    r34_ys = [2445.42, 2472.24, 2499.06]
    aprons.append(poly_feat(rect_ring(r34_xs[0], r34_ys[0], r34_xs[-1], r34_ys[-1]), '#5ABD7D', 'court_apron'))
    for row in range(2):
        cy = (r34_ys[row] + r34_ys[row + 1]) / 2
        for col in range(6):
            cx = (r34_xs[col] + r34_xs[col + 1]) / 2
            c, lns = make_badminton(cx, cy)
            courts.append(c)
            lines.extend(lns)

    # Row 5: 2 Volleyball Courts (y: 2501.22..2539.92)
    r5_xs = [1201.78, 1228.06, 1254.34]
    aprons.append(poly_feat(rect_ring(r5_xs[0], 2501.22, r5_xs[-1], 2539.92), '#497583', 'court_apron'))
    for i in range(2):
        c, lns = make_volleyball((r5_xs[i] + r5_xs[i + 1]) / 2, (2501.22 + 2539.92) / 2)
        courts.append(c)
        lines.extend(lns)

    gnm['features'].extend(aprons)
    gnm['features'].extend(courts)
    trk['features'].extend(lines)

    # Searchable sports complex POI (centered on the Shixun courts)
    poi_center = p2g(1196.0, 2438.0)
    poi_data['poi'].append({
        'id': 'mju_shixun_courts',
        'name': '实验实训大楼球场',
        'address': '6片篮球场 · 8片排球场 · 12片羽毛球场 · 5片网球场',
        'cat': 1,
        'lng': str(poi_center[0]),
        'lat': str(poi_center[1]),
    })

    for path, obj in ((GNM_PATH, gnm), (TRACK_PATH, trk), (POI_PATH, poi_data)):
        with open(path, 'w', encoding='utf-8', newline='\n') as fh:
            json.dump(obj, fh, ensure_ascii=False, separators=(',', ':'))
            fh.write('\n')

    print(f'Added aprons={len(aprons)}, courts={len(courts)}, lines={len(lines)}, poi_center={poi_center}')


if __name__ == '__main__':
    main()

# -*- coding: utf-8 -*-
"""生成前端索引：全局房间搜索表 + 课表（从真实教务 JSON 导出）。"""
import json, os, collections

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
OUT = os.path.join(ROOT, "web", "data")
ROOM_DIR = os.path.join(OUT, "rooms")
IDX = json.load(open(os.path.join(OUT, "index.json"), encoding="utf-8"))

rows = []
for bmap in sorted(IDX["rooms"]):
    p = os.path.join(ROOM_DIR, bmap + ".json")
    if not os.path.exists(p):
        continue
    d = json.load(open(p, encoding="utf-8"))
    for f in d["features"]:
        pr = f["properties"]
        rows.append([pr.get("no") or "", pr.get("name") or "", pr.get("dept") or "",
                     bmap, pr.get("level"), pr.get("gid")])
print("room rows", len(rows))
json.dump(rows, open(os.path.join(OUT, "room-search.json"), "w", encoding="utf-8"),
          ensure_ascii=False, separators=(",", ":"))

# ---------------- 课表 ----------------
KB = os.path.join(ROOT, "app", "src", "test", "resources", "kb_real.json")
kb = json.load(open(KB, encoding="utf-8"))
ROOM_NO = {r[0] for r in rows}
courses = []
for c in kb.get("kbList", []):
    no = (c.get("cdmc") or "").strip()
    courses.append({
        "name": c.get("kcmc") or "",
        "teacher": c.get("xm") or "",
        "room": no,
        "building": c.get("lh") or "",
        "roomType": c.get("cdlbmc") or "",
        "day": int(c.get("xqj") or 0),
        "dayName": c.get("xqjmc") or "",
        "sections": c.get("jc") or "",
        "startSection": int(c.get("jcs", "1").split("-")[0]) if c.get("jcs") else 1,
        "endSection": int(c.get("jcs", "1").split("-")[-1]) if c.get("jcs") else 2,
        "weeks": c.get("zcd") or "",
        "credit": float(c.get("xf") or 0),
        "matched": no in ROOM_NO,
    })
matched = sum(1 for c in courses if c["matched"])
print("courses", len(courses), "matched rooms", matched)
json.dump({
    "term": "%s-%s 第%s学期" % (kb["xsxx"].get("XNMC"), "", kb["xsxx"].get("XQM")),
    "xnm": kb["xsxx"].get("XNM"), "xqm": kb["xsxx"].get("XQM"),
    "student": kb["xsxx"].get("XH"),
    "note": "由 App 内教务同步导出；room 字段可与 rooms/ 精确匹配",
    "courses": courses,
}, open(os.path.join(OUT, "schedule.json"), "w", encoding="utf-8"), ensure_ascii=False, indent=1)

print("size room-search %.1f KB, schedule %.1f KB" % (
    os.path.getsize(os.path.join(OUT, "room-search.json")) / 1024,
    os.path.getsize(os.path.join(OUT, "schedule.json")) / 1024))

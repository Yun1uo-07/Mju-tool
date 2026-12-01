#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""闽江学院「微后勤」电费查询 CLI。

核心结论：不需要一个房间抓一次包。
电费页 HTML 里内嵌了 `yd_roominfo`（全校 6 个区域 / 66 栋 / 5614 个房间的
层级 ID），只要有一个有效的 PHPSESSID，就能程序化查询任意房间。

用法示例：
    # 1) 从 HAR 读取 Cookie（只需做一次）
    python tools/weihouqin_elec.py --har _build/一区一101.har refresh

    # 2) 看某栋楼有哪些房间
    python tools/weihouqin_elec.py rooms --area 1区 --building 1区1

    # 3) 查一个/多个房间
    python tools/weihouqin_elec.py query "1区1 101" "1区1 102" --csv _build/elec.csv

    # 4) 查某栋楼全部房间（并发 + 限速）
    python tools/weihouqin_elec.py all --area 1区 --building 1区1 --workers 3 --csv _build/1区1.csv

    # 5) 查某房间最近 30 天用量
    python tools/weihouqin_elec.py days "1区1 101"
"""

from __future__ import annotations

import argparse
import csv
import json
import os
import re
import sys
import threading
import time
from concurrent.futures import ThreadPoolExecutor, as_completed
from dataclasses import dataclass
from datetime import datetime
from pathlib import Path
from typing import Iterable

import requests

BASE = "https://www.weihouqin.cn/agent/app/index.php"
PAGE_URL = BASE + "?i=191&c=entry&eid=279&t=289&mh_skipLoading=1"
QUERY_URL = BASE + "?i=191&c=entry&op=getelec&do=rechargeelec&m=maihu_yktservice"
DAYS_URL = BASE + "?i=191&c=entry&op=getelecday&do=rechargeelec&m=maihu_yktservice"

UA = (
    "Mozilla/5.0 (Linux; Android 11; Redmi K20 Pro Premium Edition Build/RKQ1.200826.002; wv) "
    "AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 Chrome/146.0.7680.178 "
    "Mobile Safari/537.36 XWEB/1460265 MMWEBSDK/20250904 MMWEBID/2576 "
    "MicroMessenger/8.0.65.2960(0x28004153) WeChat/arm64 Weixin NetType/WIFI "
    "Language/zh_CN ABI/arm64"
)

ROOT = Path(__file__).resolve().parent.parent
DEFAULT_ROOMS_FILE = ROOT / "_build" / "whq_rooms.json"
DEFAULT_COOKIE_FILE = ROOT / "_build" / "whq_cookie.txt"

ROOM_TREE_RE = re.compile(r"var yd_roominfo = '(\[.*?\])';", re.S)
OPENID_RE = re.compile(r'"openid":"([^"]+)"')
BALANCE_RE = re.compile(r"([-+]?\d+(?:\.\d+)?)")


@dataclass(frozen=True)
class Room:
    area_id: str
    area_name: str
    building_id: str
    building_name: str
    room_id: str
    room_name: str

    @property
    def path(self) -> str:
        return f"{self.area_name}/{self.building_name}/{self.room_name}"

    @property
    def short(self) -> str:
        return f"{self.building_name} {self.room_name}"

    @property
    def ids(self) -> tuple[str, str, str]:
        return (self.area_id, self.building_id, self.room_id)

    @property
    def id_text(self) -> str:
        return ",".join(self.ids)


@dataclass
class Result:
    room: Room
    balance: float | None = None
    raw: str = ""
    error: str = ""
    checked_at: str = ""

    @property
    def ok(self) -> bool:
        return self.balance is not None and not self.error


def eprint(*args: object) -> None:
    print(*args, file=sys.stderr)


def parse_har_cookies(path: Path) -> dict[str, str]:
    """从 Reqable / Chrome / Edge 导出的 HAR 里提取 weihouqin.cn 的请求 Cookie。"""
    data = json.loads(path.read_text(encoding="utf-8-sig"))
    entries = data.get("log", {}).get("entries", [])
    candidates: list[dict[str, str]] = []
    for entry in entries:
        request = entry.get("request", {})
        url = request.get("url", "")
        if "weihouqin.cn" not in url:
            continue
        cookies = {
            c.get("name", ""): c.get("value", "")
            for c in request.get("cookies", [])
            if c.get("name")
        }
        if not cookies:
            for header in request.get("headers", []):
                if header.get("name", "").lower() == "cookie":
                    for part in header.get("value", "").split(";"):
                        if "=" in part:
                            k, v = part.split("=", 1)
                            cookies[k.strip()] = v.strip()
        if "PHPSESSID" in cookies:
            candidates.append(cookies)
    if not candidates:
        raise SystemExit(f"HAR 里没有找到 weihouqin.cn 的 PHPSESSID：{path}")
    # 优先取电费请求上的 Cookie，其次取最后一个带 PHPSESSID 的请求
    for entry in entries:
        if "getelec" in entry.get("request", {}).get("url", ""):
            for c in entry.get("request", {}).get("cookies", []):
                if c.get("name") == "PHPSESSID":
                    return {
                        x.get("name", ""): x.get("value", "")
                        for x in entry["request"]["cookies"]
                        if x.get("name")
                    }
    return candidates[-1]


def normalize_cookie(value: str) -> dict[str, str]:
    value = value.strip()
    if value.lower().startswith("cookie:"):
        value = value[7:].strip()
    cookies: dict[str, str] = {}
    for part in value.split(";"):
        if "=" in part:
            k, v = part.split("=", 1)
            cookies[k.strip()] = v.strip()
    return cookies


def resolve_cookies(args: argparse.Namespace) -> dict[str, str]:
    if args.cookie:
        cookies = normalize_cookie(args.cookie)
    elif args.har:
        cookies = parse_har_cookies(Path(args.har))
    elif os.environ.get("WEIHOUQIN_COOKIE"):
        cookies = normalize_cookie(os.environ["WEIHOUQIN_COOKIE"])
    elif Path(args.cookie_file).exists():
        cookies = normalize_cookie(Path(args.cookie_file).read_text(encoding="utf-8"))
    else:
        raise SystemExit(
            "缺少会话 Cookie。用 --har 指向抓到的 HAR，或用 --cookie \"PHPSESSID=...; 4581___multiid=289\"。"
        )
    if "PHPSESSID" not in cookies:
        raise SystemExit("Cookie 里没有 PHPSESSID，无法查询。")
    Path(args.cookie_file).parent.mkdir(parents=True, exist_ok=True)
    Path(args.cookie_file).write_text(
        "; ".join(f"{k}={v}" for k, v in cookies.items()), encoding="utf-8"
    )
    return cookies


def new_session(cookies: dict[str, str]) -> requests.Session:
    session = requests.Session()
    session.headers.update(
        {
            "User-Agent": UA,
            "Accept": "application/json, text/javascript, */*; q=0.01",
            "X-Requested-With": "XMLHttpRequest",
            "Referer": PAGE_URL,
            "Origin": "https://www.weihouqin.cn",
        }
    )
    for key, value in cookies.items():
        session.cookies.set(key, value, domain="www.weihouqin.cn", path="/")
    return session


def fetch_room_tree(cookies: dict[str, str], out_file: Path) -> list[Room]:
    session = new_session(cookies)
    response = session.get(PAGE_URL, timeout=20)
    html = response.text
    if len(html) < 10_000:
        raise SystemExit(
            "页面没有返回完整内容，PHPSESSID 可能已失效。"
            "请在微信里重新打开电费页，重新抓一次 HAR，再用 --har 运行 refresh。"
        )
    match = ROOM_TREE_RE.search(html)
    if not match:
        raise SystemExit("页面里没有找到 yd_roominfo，页面结构可能已改版。")

    tree = json.loads(match.group(1))
    rooms: list[Room] = []
    for area in tree:
        for building in area.get("subMenus", []):
            for room in building.get("subMenus", []):
                rooms.append(
                    Room(
                        area_id=str(area.get("id", "")),
                        area_name=str(area.get("name", "")),
                        building_id=str(building.get("id", "")),
                        building_name=str(building.get("name", "")),
                        room_id=str(room.get("id", "")),
                        room_name=str(room.get("name", "")),
                    )
                )
    openid_match = OPENID_RE.search(html)
    payload = {
        "fetched_at": datetime.now().strftime("%Y-%m-%d %H:%M:%S"),
        "source": PAGE_URL,
        "openid": openid_match.group(1) if openid_match else "",
        "count": len(rooms),
        "areas": tree,
    }
    out_file.parent.mkdir(parents=True, exist_ok=True)
    out_file.write_text(json.dumps(payload, ensure_ascii=False, indent=1), encoding="utf-8")
    return rooms


def load_rooms(path: Path) -> list[Room]:
    if not path.exists():
        raise SystemExit(f"房间表不存在：{path}。先运行：python tools/weihouqin_elec.py --har <HAR> refresh")
    data = json.loads(path.read_text(encoding="utf-8"))
    tree = data["areas"] if isinstance(data, dict) else data
    rooms: list[Room] = []
    for area in tree:
        for building in area.get("subMenus", []):
            for room in building.get("subMenus", []):
                rooms.append(
                    Room(
                        area_id=str(area.get("id", "")),
                        area_name=str(area.get("name", "")),
                        building_id=str(building.get("id", "")),
                        building_name=str(building.get("name", "")),
                        room_id=str(room.get("id", "")),
                        room_name=str(room.get("name", "")),
                    )
                )
    return rooms


def room_keys(room: Room) -> set[str]:
    names = [
        room.path,
        room.short,
        f"{room.building_name}/{room.room_name}",
        f"{room.area_name} {room.building_name} {room.room_name}",
    ]
    keys = set()
    for name in names:
        keys.add(name)
        keys.add(name.replace(" ", ""))
    return keys


def build_index(rooms: Iterable[Room]) -> dict[str, list[Room]]:
    index: dict[str, list[Room]] = {}
    for room in rooms:
        for key in room_keys(room):
            index.setdefault(key, []).append(room)
    return index


def match_rooms(rooms: list[Room], specs: list[str]) -> list[Room]:
    index = build_index(rooms)
    id_index = {room.id_text: room for room in rooms}
    matched: list[Room] = []
    for spec in specs:
        spec = spec.strip()
        if not spec:
            continue
        if re.fullmatch(r"\d+,\d+,\d+", spec) and spec in id_index:
            matched.append(id_index[spec])
            continue
        candidates = index.get(spec) or index.get(spec.replace(" ", ""))
        if not candidates:
            # 模糊匹配：楼栋 + 房间号（忽略空格/斜杠）
            compact = re.sub(r"[\s/]+", "", spec)
            candidates = [
                room
                for room in rooms
                if compact in re.sub(r"[\s/]+", "", room.path)
                or compact in re.sub(r"[\s/]+", "", room.short)
            ]
        if not candidates:
            raise SystemExit(f"找不到房间：{spec}（先用 rooms 命令确认楼栋和房间名）")
        unique = {r.id_text: r for r in candidates}
        if len(unique) > 1:
            lines = "\n".join(f"  {r.path}  ({r.id_text})" for r in unique.values())
            raise SystemExit(f"房间「{spec}」有多个匹配，请写完整路径：\n{lines}")
        matched.append(next(iter(unique.values())))
    return matched


class RateLimiter:
    def __init__(self, interval: float) -> None:
        self.interval = max(0.0, interval)
        self.lock = threading.Lock()
        self.next_time = 0.0

    def wait(self) -> None:
        if self.interval <= 0:
            return
        with self.lock:
            now = time.monotonic()
            if now < self.next_time:
                delay = self.next_time - now
            else:
                delay = 0.0
            self.next_time = max(now, self.next_time) + self.interval
        if delay:
            time.sleep(delay)


def query_one(session: requests.Session, room: Room, limiter: RateLimiter) -> Result:
    limiter.wait()
    checked_at = datetime.now().strftime("%Y-%m-%d %H:%M:%S")
    data = [
        ("room_id[]", room.area_id),
        ("room_id[]", room.building_id),
        ("room_id[]", room.room_id),
    ]
    try:
        response = session.post(QUERY_URL, data=data, timeout=15)
        response.raise_for_status()
        payload = response.json()
        if not payload.get("sucess"):
            return Result(room=room, raw=json.dumps(payload, ensure_ascii=False), error="接口返回失败", checked_at=checked_at)
        text = str(payload.get("elec", ""))
        match = BALANCE_RE.search(text.replace(",", ""))
        balance = float(match.group(1)) if match else None
        return Result(room=room, balance=balance, raw=text, checked_at=checked_at)
    except Exception as exc:  # noqa: BLE001 - CLI 需要把单个房间的失败显示出来
        return Result(room=room, error=f"{type(exc).__name__}: {exc}", checked_at=checked_at)


def query_many(rooms: list[Room], cookies: dict[str, str], workers: int, interval: float) -> list[Result]:
    limiter = RateLimiter(interval)
    local = threading.local()

    def task(room: Room) -> Result:
        if not hasattr(local, "session"):
            local.session = new_session(cookies)
        return query_one(local.session, room, limiter)

    results: list[Result] = []
    with ThreadPoolExecutor(max_workers=max(1, workers)) as pool:
        futures = [pool.submit(task, room) for room in rooms]
        for index, future in enumerate(as_completed(futures), 1):
            result = future.result()
            results.append(result)
            status = f"{result.balance:.2f} 度" if result.ok else result.error
            print(f"[{index}/{len(rooms)}] {result.room.path}: {status}")
    order = {room.id_text: i for i, room in enumerate(rooms)}
    results.sort(key=lambda r: order.get(r.room.id_text, 0))
    return results


def print_results(results: list[Result]) -> None:
    print()
    print(f"{'区域':<6}{'楼栋':<10}{'房间':<8}{'余额(度)':>12}  状态")
    print("-" * 60)
    for result in results:
        balance = f"{result.balance:.2f}" if result.ok else "-"
        status = "OK" if result.ok else result.error
        print(f"{result.room.area_name:<6}{result.room.building_name:<10}{result.room.room_name:<8}{balance:>12}  {status}")


def write_csv(results: list[Result], path: Path) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    with path.open("w", encoding="utf-8-sig", newline="") as handle:
        writer = csv.writer(handle)
        writer.writerow(["区域", "楼栋", "房间", "room_id", "余额(度)", "原始返回", "错误", "查询时间"])
        for result in results:
            writer.writerow(
                [
                    result.room.area_name,
                    result.room.building_name,
                    result.room.room_name,
                    result.room.id_text,
                    "" if result.balance is None else f"{result.balance:.2f}",
                    result.raw,
                    result.error,
                    result.checked_at,
                ]
            )
    print(f"已写入 {path}（{len(results)} 条）")


def filter_rooms(rooms: list[Room], area: str | None, building: str | None) -> list[Room]:
    selected = rooms
    if area:
        exact = [r for r in selected if r.area_name == area or r.area_id == area]
        selected = exact or [r for r in selected if area in r.area_name]
    if building:
        exact = [r for r in selected if r.building_name == building or r.building_id == building]
        selected = exact or [r for r in selected if building in r.building_name]
    return selected


def cmd_refresh(args: argparse.Namespace) -> None:
    cookies = resolve_cookies(args)
    rooms = fetch_room_tree(cookies, Path(args.rooms_file))
    areas = len({r.area_name for r in rooms})
    buildings = len({(r.area_name, r.building_name) for r in rooms})
    print(f"房间表已更新：{args.rooms_file}")
    print(f"共 {areas} 个区域、{buildings} 栋楼、{len(rooms)} 个房间。")


def cmd_rooms(args: argparse.Namespace) -> None:
    rooms = load_rooms(Path(args.rooms_file))
    selected = filter_rooms(rooms, args.area, args.building)
    if not selected:
        raise SystemExit("没有匹配的房间。")
    if args.json:
        print(json.dumps([r.__dict__ for r in selected], ensure_ascii=False, indent=2))
        return
    current_building = None
    for room in selected:
        if room.building_name != current_building:
            current_building = room.building_name
            print(f"\n{room.area_name} / {room.building_name}（{room.building_id}）")
        print(f"  {room.room_name:<10} id={room.room_id}")


def cmd_query(args: argparse.Namespace) -> None:
    cookies = resolve_cookies(args)
    rooms = load_rooms(Path(args.rooms_file))
    targets = match_rooms(rooms, args.rooms)
    results = query_many(targets, cookies, args.workers, args.interval)
    print_results(results)
    if args.csv:
        write_csv(results, Path(args.csv))
    if args.json:
        print(json.dumps([r.__dict__ | {"room": r.room.path} for r in results], ensure_ascii=False, indent=2))


def cmd_all(args: argparse.Namespace) -> None:
    if not args.area and not args.building:
        raise SystemExit("全量查询请用 --area 或 --building 限定范围（全校 5614 间，没必要全扫）。")
    cookies = resolve_cookies(args)
    rooms = load_rooms(Path(args.rooms_file))
    targets = filter_rooms(rooms, args.area, args.building)
    if not targets:
        raise SystemExit("没有匹配的房间。")
    print(f"准备查询 {len(targets)} 个房间，并发 {args.workers}，间隔 {args.interval}s。")
    results = query_many(targets, cookies, args.workers, args.interval)
    print_results(results)
    if args.csv:
        write_csv(results, Path(args.csv))


def cmd_days(args: argparse.Namespace) -> None:
    cookies = resolve_cookies(args)
    rooms = load_rooms(Path(args.rooms_file))
    target = match_rooms(rooms, [args.room])[0]
    session = new_session(cookies)
    data = [
        ("room_id[]", target.area_id),
        ("room_id[]", target.building_id),
        ("room_id[]", target.room_id),
    ]
    response = session.post(DAYS_URL, data=data, timeout=15)
    response.raise_for_status()
    payload = response.json()
    if payload.get("code") != 0:
        raise SystemExit(f"接口返回失败：{json.dumps(payload, ensure_ascii=False)}")
    rows = payload.get("list", [])
    print(f"{target.path} 最近 {len(rows)} 天用量：")
    print(f"{'日期':<12}{'用量(度)':>10}")
    for row in rows:
        print(f"{row.get('elecdate', ''):<12}{row.get('useelec', ''):>10}")
    if args.csv:
        path = Path(args.csv)
        path.parent.mkdir(parents=True, exist_ok=True)
        with path.open("w", encoding="utf-8-sig", newline="") as handle:
            writer = csv.writer(handle)
            writer.writerow(["日期", "用量(度)"])
            for row in rows:
                writer.writerow([row.get("elecdate", ""), row.get("useelec", "")])
        print(f"已写入 {path}")


def build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(description="闽江学院微后勤电费查询（不需要逐房间抓包）")
    parser.add_argument("--cookie", help="Cookie 字符串：PHPSESSID=...; 4581___multiid=289")
    parser.add_argument("--har", help="从 HAR 文件读取 Cookie")
    parser.add_argument("--cookie-file", default=str(DEFAULT_COOKIE_FILE), help="Cookie 缓存文件")
    parser.add_argument("--rooms-file", default=str(DEFAULT_ROOMS_FILE), help="房间表缓存文件")
    subparsers = parser.add_subparsers(dest="command", required=True)

    refresh = subparsers.add_parser("refresh", help="抓一次电费页，更新全量房间表")
    refresh.set_defaults(func=cmd_refresh)

    rooms = subparsers.add_parser("rooms", help="列出区域/楼栋/房间")
    rooms.add_argument("--area", help="区域名或 ID，如 1区")
    rooms.add_argument("--building", help="楼栋名或 ID，如 1区1")
    rooms.add_argument("--json", action="store_true")
    rooms.set_defaults(func=cmd_rooms)

    query = subparsers.add_parser("query", help="查询一个或多个房间")
    query.add_argument("rooms", nargs="+", help='房间，如 "1区1 101" 或 "1区/1区1/101" 或 1,1,10000')
    query.add_argument("--workers", type=int, default=3)
    query.add_argument("--interval", type=float, default=0.2, help="每次请求最小间隔（秒）")
    query.add_argument("--csv")
    query.add_argument("--json", action="store_true")
    query.set_defaults(func=cmd_query)

    all_cmd = subparsers.add_parser("all", help="查询整栋楼/整个区域")
    all_cmd.add_argument("--area")
    all_cmd.add_argument("--building")
    all_cmd.add_argument("--workers", type=int, default=3)
    all_cmd.add_argument("--interval", type=float, default=0.2)
    all_cmd.add_argument("--csv")
    all_cmd.set_defaults(func=cmd_all)

    days = subparsers.add_parser("days", help="查询某房间最近 30 天用量")
    days.add_argument("room")
    days.add_argument("--csv")
    days.set_defaults(func=cmd_days)
    return parser


def main() -> None:
    if hasattr(sys.stdout, "reconfigure"):
        sys.stdout.reconfigure(encoding="utf-8", errors="replace")
    parser = build_parser()
    args = parser.parse_args()
    args.func(args)


if __name__ == "__main__":
    main()

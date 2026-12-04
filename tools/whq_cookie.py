#!/usr/bin/env python3
"""微后勤电费会话（PHPSESSID）校验 / 保存 / 提示工具。

用法：
    python tools/whq_cookie.py check                 # 校验 _build/whq_cookie.txt
    python tools/whq_cookie.py check --cookie "..."  # 校验指定 Cookie 串
    python tools/whq_cookie.py save --cookie "..."   # 校验通过后写入 _build/whq_cookie.txt
    python tools/whq_cookie.py save --har x.har      # 从 HAR 里提取并保存
    python tools/whq_cookie.py link                  # 打印需要发到微信里打开的链接

判定标准：GET 电费页返回 200 且页面里含 `var yd_roominfo`。
被 302 到 open.weixin.qq.com 就是会话已过期。
"""
from __future__ import annotations

import argparse
import json
import re
import sys
from pathlib import Path

import requests

ROOT = Path(__file__).resolve().parent.parent
DEFAULT_COOKIE_FILE = ROOT / "_build" / "whq_cookie.txt"

BASE = "https://www.weihouqin.cn/agent/app/index.php"
PAGE_URL = f"{BASE}?i=191&c=entry&eid=279&t=289&mh_skipLoading=1"
QUERY_URL = f"{BASE}?i=191&c=entry&op=getelec&do=rechargeelec&m=maihu_yktservice"

UA = (
    "Mozilla/5.0 (Linux; Android 13; SM-S9080) AppleWebKit/537.36 "
    "(KHTML, like Gecko) Version/4.0 Chrome/126.0.0.0 Mobile Safari/537.36 "
    "XWEB/1260071 MMWEBSDK/20250904 MMWEBID/2576 "
    "MicroMessenger/8.0.65.2960(0x28004153) WeChat/arm64 Weixin NetType/WIFI "
    "Language/zh_CN ABI/arm64"
)

COOKIE_RE = re.compile(r"(PHPSESSID=[0-9a-zA-Z]{16,})")

# 微后勤页面依赖这个「公众号/模块」标识；只给 PHPSESSID 时服务端仍会 302 回微信。
DEFAULT_MULTI_ID = "289"


def normalize(raw: str) -> str:
    """把 Cookie 头 / cURL / HAR 片段统一成 `k=v; k=v` 形式。"""
    raw = raw.strip()
    if raw.lower().startswith("cookie:"):
        raw = raw.split(":", 1)[1]
    if "curl " in raw and "-H" in raw:
        m = re.search(r"-H\s+['\"]cookie:\s*([^'\"]+)['\"]", raw, re.I)
        if m:
            raw = m.group(1)
    if raw.startswith("{"):
        # HAR
        try:
            har = json.loads(raw)
        except json.JSONDecodeError:
            har = None
        if har:
            for entry in har.get("log", {}).get("entries", []):
                for header in entry.get("request", {}).get("headers", []):
                    if header.get("name", "").lower() == "cookie":
                        value = header.get("value", "")
                        if "PHPSESSID" in value:
                            return _clean(value)
    return _clean(raw)


def _clean(value: str) -> str:
    pairs = []
    for chunk in value.replace("\n", ";").split(";"):
        chunk = chunk.strip()
        if "=" in chunk and not chunk.lower().startswith("cookie"):
            key, val = chunk.split("=", 1)
            key, val = key.strip(), val.strip()
            if key and val:
                pairs.append(f"{key}={val}")
    if not pairs:
        m = COOKIE_RE.search(value)
        if m:
            pairs.append(m.group(1))
    joined = "; ".join(pairs)
    if joined and "4581___multiid=289" not in joined:
        joined = f"{joined}; 4581___multiid=289={DEFAULT_MULTI_ID}"
    return joined


def session(cookie: str) -> requests.Session:
    s = requests.Session()
    s.headers.update({"User-Agent": UA, "Accept-Language": "zh-CN,zh;q=0.9"})
    for part in cookie.split(";"):
        if "=" in part:
            key, val = part.strip().split("=", 1)
            s.cookies.set(key, val, domain="www.weihouqin.cn", path="/")
    return s


def probe(cookie: str) -> tuple[bool, str]:
    """返回 (是否有效, 说明)。"""
    if not cookie:
        return False, "没有提供 Cookie"
    s = session(cookie)
    try:
        r = s.get(PAGE_URL, timeout=25, allow_redirects=False)
    except requests.RequestException as exc:
        return False, f"网络错误：{exc}"
    if r.status_code in (301, 302, 303, 307):
        loc = r.headers.get("Location", "")
        if "open.weixin.qq.com" in loc:
            return False, "会话已过期：被重定向到微信 OAuth 授权页"
        return False, f"被重定向到 {loc[:80]}"
    if r.status_code != 200:
        return False, f"HTTP {r.status_code}"
    body = r.text
    if "var yd_roominfo" not in body:
        if "请在微信" in body or "抱歉，出错了" in body:
            return False, "会话无效：页面提示需要在微信中打开"
        return False, "页面里没有房间数据（yd_roominfo），会话不可用"
    rooms = len(re.findall(r'"roomid"', body)) or body.count("roomid")
    return True, f"会话有效，页面含房间数据（roomid 出现 {rooms} 次）"


def quick_query(cookie: str) -> str:
    """用一间已知房间试查，确认接口层也能通。"""
    s = session(cookie)
    r = s.post(
        QUERY_URL,
        data={"room_id[]": ["1", "1", "10000"]},
        headers={"Referer": PAGE_URL, "X-Requested-With": "XMLHttpRequest"},
        timeout=25,
        allow_redirects=False,
    )
    if r.status_code != 200:
        return f"接口 HTTP {r.status_code}"
    text = r.text.strip()
    return text[:160] if text else "接口返回空"


def main() -> int:
    ap = argparse.ArgumentParser(description="微后勤电费会话工具")
    ap.add_argument("action", choices=["check", "save", "link"])
    ap.add_argument("--cookie", help="Cookie 字符串 / 请求头 / cURL / HAR 内容")
    ap.add_argument("--har", help="HAR 文件路径")
    ap.add_argument("--file", default=str(DEFAULT_COOKIE_FILE), help="Cookie 保存路径")
    args = ap.parse_args()

    if args.action == "link":
        print(PAGE_URL)
        return 0

    raw = args.cookie or ""
    if args.har:
        raw = Path(args.har).read_text(encoding="utf-8", errors="ignore")
    if not raw:
        path = Path(args.file)
        if not path.exists():
            print(f"没有找到 {path}，用 --cookie 或 --har 提供会话")
            return 2
        raw = path.read_text(encoding="utf-8").strip()

    cookie = normalize(raw)
    if "PHPSESSID" not in cookie:
        print("没有识别到 PHPSESSID，请确认复制的是电费页请求的 Cookie 头")
        return 2

    ok, detail = probe(cookie)
    print(f"[{'OK' if ok else 'FAIL'}] {detail}")
    if not ok:
        print("\n刷新方式：")
        print("  1. 微信里打开下面这个链接（先发给「文件传输助手」再点开）：")
        print(f"     {PAGE_URL}")
        print("  2. 在电费页里随便点一下房间，让页面真正发一次请求")
        print("  3. 用 Reqable / Stream 抓包，复制该请求的 Cookie 头")
        print("  4. python tools/whq_cookie.py save --cookie \"<粘贴>\"")
        return 1

    print("接口试查：", quick_query(cookie))
    if args.action == "save":
        path = Path(args.file)
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_text(cookie, encoding="utf-8")
        print(f"已写入 {path}")
    return 0


if __name__ == "__main__":
    sys.exit(main())

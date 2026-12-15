#!/usr/bin/env node
/**
 * 闽江学院校园充电桩（壹米快联）只读快照抓取脚本（Node 20+，零外部依赖）
 *
 * 设计原则：
 * - 严格仅调用只读端口查询接口 `GET /user/device/refreshPortStatus`；
 * - 凭据仅从环境变量读取（`CHARGER_JWT` / 可选 `CHARGER_COOKIE` / `CHARGER_USER_CONTEXT`），严禁硬编码；
 * - 温和限速（4 并发 + 300ms 批次间隔），全校 23 台桩约 3~4 秒抓完。
 */

import fs from "node:fs";
import path from "node:path";

const UPSTREAM_BASE = "https://www.washpayer.com";

const MJU_DEVICES = [
  // 闽江一区二（8 台）
  { logicalCode: "G581388", groupName: "闽江一区二", groupId: "661e0de97a7624a813a736c8" },
  { logicalCode: "G581390", groupName: "闽江一区二", groupId: "661e0de97a7624a813a736c8" },
  { logicalCode: "G581398", groupName: "闽江一区二", groupId: "661e0de97a7624a813a736c8" },
  { logicalCode: "G581399", groupName: "闽江一区二", groupId: "661e0de97a7624a813a736c8" },
  { logicalCode: "G581401", groupName: "闽江一区二", groupId: "661e0de97a7624a813a736c8" },
  { logicalCode: "G581402", groupName: "闽江一区二", groupId: "661e0de97a7624a813a736c8" },
  { logicalCode: "G581403", groupName: "闽江一区二", groupId: "661e0de97a7624a813a736c8" },
  { logicalCode: "G581450", groupName: "闽江一区二", groupId: "661e0de97a7624a813a736c8" },
  // 闽江二区一（6 台）
  { logicalCode: "G581389", groupName: "闽江二区一", groupId: "661e0e0e7a7624a813a97804" },
  { logicalCode: "G581395", groupName: "闽江二区一", groupId: "661e0e0e7a7624a813a97804" },
  { logicalCode: "G581396", groupName: "闽江二区一", groupId: "661e0e0e7a7624a813a97804" },
  { logicalCode: "G581397", groupName: "闽江二区一", groupId: "661e0e0e7a7624a813a97804" },
  { logicalCode: "G581404", groupName: "闽江二区一", groupId: "661e0e0e7a7624a813a97804" },
  { logicalCode: "G581405", groupName: "闽江二区一", groupId: "661e0e0e7a7624a813a97804" },
  // 闽江二区三（物业处）（3 台）
  { logicalCode: "G581391", groupName: "闽江二区三（物业处）", groupId: "661e0e397a7624a813ac1fbd" },
  { logicalCode: "G581392", groupName: "闽江二区三（物业处）", groupId: "661e0e397a7624a813ac1fbd" },
  { logicalCode: "G581408", groupName: "闽江二区三（物业处）", groupId: "661e0e397a7624a813ac1fbd" },
  // 闽江三区七（6 台）
  { logicalCode: "G581393", groupName: "闽江三区七", groupId: "661e0f407a7624a813bbf796" },
  { logicalCode: "G581394", groupName: "闽江三区七", groupId: "661e0f407a7624a813bbf796" },
  { logicalCode: "G581400", groupName: "闽江三区七", groupId: "661e0f407a7624a813bbf796" },
  { logicalCode: "G581407", groupName: "闽江三区七", groupId: "661e0f407a7624a813bbf796" },
  { logicalCode: "G581410", groupName: "闽江三区七", groupId: "661e0f407a7624a813bbf796" },
  { logicalCode: "G581420", groupName: "闽江三区七", groupId: "661e0f407a7624a813bbf796" },
];

const JWT_RE = /eyJ[A-Za-z0-9_-]{10,}\.[A-Za-z0-9_-]{10,}\.[A-Za-z0-9_-]{10,}/;

function extractJwt(raw) {
  const s = String(raw || "").trim();
  const m = s.match(JWT_RE);
  return m ? m[0] : s;
}

function buildHeaders() {
  const rawJwt = process.env.CHARGER_JWT || "";
  const rawCookie = (process.env.CHARGER_COOKIE || "").trim();
  const userCtx = (process.env.CHARGER_USER_CONTEXT || "").trim();
  const jwt = extractJwt(rawJwt || rawCookie);

  if (!jwt) {
    throw new Error("缺少环境变量 CHARGER_JWT");
  }

  if (userCtx) {
    return {
      Accept: "application/json, text/plain, */*",
      charset: "utf-8",
      platform: "mp-weixin",
      "jwt-auth-domain": "miniw",
      "jwt-token": jwt,
      "x-user-context": userCtx,
      Referer: "https://servicewechat.com/wxc069c6c6b47ed680/42/page-frame.html",
      "User-Agent":
        "Mozilla/5.0 (Linux; Android 13; Mobile) AppleWebKit/537.36 Chrome/126.0 Mobile Safari/537.36 MicroMessenger/8.0.50 MiniProgramEnv/android",
    };
  }

  const cookie = rawCookie || `jwt_auth_domain=MyUser; MyUser_session_id=${jwt}`;
  return {
    Accept: "application/json, text/plain, */*",
    charset: "utf-8",
    platform: "h5",
    "jwt-auth-domain": "MyUser",
    "jwt-token": jwt,
    Cookie: cookie,
    Origin: UPSTREAM_BASE,
    Referer: `${UPSTREAM_BASE}/user/index.html`,
    "User-Agent":
      "Mozilla/5.0 (Linux; Android 13; Mobile) AppleWebKit/537.36 Chrome/126.0 Mobile Safari/537.36 MicroMessenger/8.0.50",
  };
}

function sleep(ms) {
  return new Promise((resolve) => setTimeout(resolve, ms));
}

async function fetchOnePile(meta, headers) {
  const url = `${UPSTREAM_BASE}/user/device/refreshPortStatus?logicalCode=${encodeURIComponent(meta.logicalCode)}`;
  const ctrl = new AbortController();
  const timer = setTimeout(() => ctrl.abort(), 10_000);
  try {
    const resp = await fetch(url, { headers, signal: ctrl.signal });
    if (resp.status === 401 || resp.status === 403) {
      return { authFailed: true };
    }
    if (!resp.ok) {
      return {
        device: {
          ...meta,
          address: "闽江学院",
          online: false,
          signal: 0,
          ports: [],
          error: `HTTP ${resp.status}`,
        },
      };
    }
    const data = await resp.json();
    if (data.result === 0) {
      const desc = String(data.description || "");
      if (desc.includes("频繁")) return { rateLimited: true, desc };
      return {
        device: {
          ...meta,
          address: "闽江学院",
          online: false,
          signal: 0,
          ports: [],
          error: desc || "查询失败",
        },
      };
    }
    const payload = data.payload || {};
    const devType = payload.devType || {};
    const ci = devType.chargeIndex || {};
    const ports = Object.entries(ci)
      .map(([k, v]) => {
        const portName = String((v && v.portName) || k);
        const portNo = Number.parseInt(portName, 10) || Number.parseInt(k, 10) || 999;
        return { portNo, portName, status: String((v && v.status) || "busy") };
      })
      .sort((a, b) => a.portNo - b.portNo);

    const online = payload.online !== undefined ? Number(payload.online) === 1 : Boolean(devType.online);
    return {
      device: {
        ...meta,
        address: "闽江学院",
        devName: devType.name || devType.alias || "智能C型充电桩",
        online,
        signal: Number(payload.signal || 0),
        ports,
      },
    };
  } catch (err) {
    return {
      device: {
        ...meta,
        address: "闽江学院",
        online: false,
        signal: 0,
        ports: [],
        error: err && err.name === "AbortError" ? "请求超时" : String(err?.message || "网络异常"),
      },
    };
  } finally {
    clearTimeout(timer);
  }
}

function parseOutArg() {
  const idx = process.argv.indexOf("--out");
  if (idx >= 0 && process.argv[idx + 1]) {
    return process.argv[idx + 1];
  }
  return path.resolve("status.json");
}

async function main() {
  const outPath = parseOutArg();
  const headers = buildHeaders();
  const devices = [];
  let notice = null;
  let authFailed = false;

  const batchSize = 4;
  for (let i = 0; i < MJU_DEVICES.length; i += batchSize) {
    if (i > 0) await sleep(300);
    const batch = MJU_DEVICES.slice(i, i + batchSize);
    const results = await Promise.all(batch.map((m) => fetchOnePile(m, headers)));
    for (const r of results) {
      if (r.authFailed) {
        authFailed = true;
        break;
      }
      if (r.rateLimited) {
        notice = "上游短暂限流，本次返回部分设备快照，下一轮自动恢复";
        break;
      }
      if (r.device) devices.push(r.device);
    }
    if (authFailed || notice) break;
  }

  fs.mkdirSync(path.dirname(path.resolve(outPath)), { recursive: true });

  if (authFailed) {
    const expiredPayload = {
      ok: false,
      code: "TOKEN_EXPIRED",
      source: "github-actions",
      updatedAt: Date.now(),
      error: "校园快照 Token 已过期（401），管理员运行 update_token.ps1 即可 3 秒热更新",
      devices: [],
    };
    fs.writeFileSync(outPath, JSON.stringify(expiredPayload, null, 2) + "\n", "utf8");
    console.error("ERROR: Upstream returned 401/403 (CHARGER_JWT expired).");
    process.exit(2);
  }

  if (devices.length === 0) {
    console.error("ERROR: No devices fetched; aborting without overwriting snapshot.");
    process.exit(1);
  }

  let totalPorts = 0;
  let idlePorts = 0;
  let wafBlockedCount = 0;
  for (const d of devices) {
    totalPorts += d.ports.length;
    idlePorts += d.ports.filter((p) => p.status === "idle").length;
    if (d.error === "HTTP 405" || d.error === "HTTP 403") {
      wafBlockedCount++;
    }
  }

  if (totalPorts === 0) {
    if (wafBlockedCount > 0) {
      console.error(
        `ERROR: Upstream Aliyun WAF blocked this runner IP (${wafBlockedCount}/${devices.length} HTTP 405/403). ` +
          "Use a China mainland IP (e.g. Aliyun FC / Tencent SCF / domestic host / self-hosted runner)."
      );
      process.exit(3);
    }
    console.error("ERROR: 0 ports fetched across all devices; aborting without overwriting snapshot.");
    process.exit(1);
  }

  const snapshot = {
    ok: true,
    source: "github-actions",
    updatedAt: Date.now(),
    cacheTtlSec: 300,
    totalDevices: devices.length,
    totalPorts,
    idlePorts,
    busyPorts: Math.max(0, totalPorts - idlePorts),
    notice,
    devices,
  };

  fs.writeFileSync(outPath, JSON.stringify(snapshot) + "\n", "utf8");
  console.log(
    `OK: fetched ${devices.length}/${MJU_DEVICES.length} devices, idle ${idlePorts}/${totalPorts} -> ${outPath}`
  );
}

main().catch((err) => {
  console.error(err);
  process.exit(1);
});

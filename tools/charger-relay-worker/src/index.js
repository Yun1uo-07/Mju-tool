/**
 * 闽江学院校园充电桩（壹米快联）只读边缘缓存中转服务（Cloudflare Worker，0 成本、零外部依赖）
 *
 * 设计原则：
 * - 仅调用只读端口查询接口 `GET /user/device/refreshPortStatus`，绝不暴露账号余额/账单或任何写操作；
 * - 凭据通过 Wrangler Secret（`CHARGER_JWT`）或热更新写入的 KV（`CHARGER_KV`）读取，严禁硬编码；
 * - 支持带管理口令（`ADMIN_SECRET`）的 `POST /api/admin/token` 热更新接口，Token 过期时无需重新部署；
 * - 支持 Cron Trigger 后台定时预热写入 KV，用户读 `/api/status` 零等待回源。
 */

const UPSTREAM_BASE = "https://www.washpayer.com";
const KV_TOKEN_KEY = "charger:jwt";
const KV_COOKIE_KEY = "charger:cookie";
const KV_USER_CTX_KEY = "charger:user_context";
const KV_SNAPSHOT_KEY = "charger:snapshot:all";
const JWT_RE = /eyJ[A-Za-z0-9_-]{10,}\.[A-Za-z0-9_-]{10,}\.[A-Za-z0-9_-]{10,}/;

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

const CORS_HEADERS = {
  "Access-Control-Allow-Origin": "*",
  "Access-Control-Allow-Methods": "GET, POST, OPTIONS",
  "Access-Control-Allow-Headers": "Content-Type, Authorization, X-Admin-Secret",
};

function jsonResponse(data, status = 200, extraHeaders = {}) {
  return new Response(JSON.stringify(data), {
    status,
    headers: {
      "Content-Type": "application/json; charset=utf-8",
      ...CORS_HEADERS,
      ...extraHeaders,
    },
  });
}

function constantTimeEquals(a, b) {
  if (typeof a !== "string" || typeof b !== "string") return false;
  const maxLen = Math.max(a.length, b.length);
  let diff = a.length ^ b.length;
  for (let i = 0; i < maxLen; i++) {
    diff |= (a.charCodeAt(i) || 0) ^ (b.charCodeAt(i) || 0);
  }
  return diff === 0;
}

function extractJwt(raw) {
  const s = String(raw || "").trim();
  const m = s.match(JWT_RE);
  return m ? m[0] : "";
}

async function resolveCredential(env) {
  let jwt = "";
  let rawCookie = "";
  let userCtx = "";

  if (env.CHARGER_KV) {
    const [kvJwt, kvCookie, kvCtx] = await Promise.all([
      env.CHARGER_KV.get(KV_TOKEN_KEY),
      env.CHARGER_KV.get(KV_COOKIE_KEY),
      env.CHARGER_KV.get(KV_USER_CTX_KEY),
    ]);
    if (kvJwt) jwt = kvJwt.trim();
    if (kvCookie) rawCookie = kvCookie.trim();
    if (kvCtx) userCtx = kvCtx.trim();
  }

  if (!jwt) jwt = extractJwt(env.CHARGER_JWT || env.CHARGER_COOKIE || "") || (env.CHARGER_JWT || "").trim();
  if (!rawCookie) rawCookie = (env.CHARGER_COOKIE || "").trim();
  if (!userCtx) userCtx = (env.CHARGER_USER_CONTEXT || "").trim();

  return { jwt, rawCookie, userCtx };
}

function buildUpstreamHeaders(cred) {
  const { jwt, rawCookie, userCtx } = cred;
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

async function fetchOnePile(meta, headers) {
  const url = `${UPSTREAM_BASE}/user/device/refreshPortStatus?logicalCode=${encodeURIComponent(meta.logicalCode)}`;
  const resp = await fetch(url, { headers });
  if (resp.status === 401 || resp.status === 403) {
    return { authFailed: true };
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
}

function sleep(ms) {
  return new Promise((resolve) => setTimeout(resolve, ms));
}

async function collectSnapshot(targets, cred, cacheTtl) {
  const headers = buildUpstreamHeaders(cred);
  const devices = [];
  let notice = null;

  const batchSize = 4;
  for (let i = 0; i < targets.length; i += batchSize) {
    if (i > 0) await sleep(250);
    const batch = targets.slice(i, i + batchSize);
    const results = await Promise.all(batch.map((m) => fetchOnePile(m, headers)));
    for (const r of results) {
      if (r.authFailed) {
        return { authFailed: true };
      }
      if (r.rateLimited) {
        notice = "上游短暂限流，本次返回部分设备快照，约 1 分钟后自动恢复";
        break;
      }
      if (r.device) devices.push(r.device);
    }
    if (notice) break;
  }

  return {
    authFailed: false,
    body: {
      ok: true,
      source: "cloudflare-worker",
      updatedAt: Date.now(),
      cacheTtlSec: cacheTtl,
      notice,
      devices,
    },
  };
}

async function handleAdminTokenUpdate(request, env, ctx, origin) {
  const adminSecret = (env.ADMIN_SECRET || "").trim();
  if (!adminSecret) {
    return jsonResponse(
      { ok: false, error: "服务端未配置 ADMIN_SECRET，已禁用热更新接口" },
      503
    );
  }
  if (!env.CHARGER_KV) {
    return jsonResponse(
      { ok: false, error: "服务端未绑定 CHARGER_KV 命名空间，无法持久化热更新 Token" },
      503
    );
  }

  const authHeader = (request.headers.get("Authorization") || "").trim();
  const bearer = authHeader.toLowerCase().startsWith("bearer ") ? authHeader.slice(7).trim() : "";
  const supplied = (request.headers.get("X-Admin-Secret") || bearer).trim();
  if (!supplied || !constantTimeEquals(supplied, adminSecret)) {
    return jsonResponse({ ok: false, error: "管理口令错误（401）" }, 401);
  }

  let payload;
  try {
    payload = await request.json();
  } catch {
    return jsonResponse({ ok: false, error: "请求体需为 JSON：{ token, cookie?, userContext? }" }, 400);
  }

  const rawInput = String(payload?.token || payload?.raw || payload?.cookie || "").trim();
  const jwt = extractJwt(rawInput);
  if (!jwt) {
    return jsonResponse({ ok: false, error: "未能从输入中提取出合法 JWT（需包含 eyJ... 三段式）" }, 400);
  }
  const cookie = String(payload?.cookie || "").trim();
  const userCtx = String(payload?.userContext || "").trim();

  // 先用单台桩 G581405 验证新 Token 是否真的有效，防止覆盖成无效凭证
  const probe = await fetchOnePile(MJU_DEVICES[13], buildUpstreamHeaders({ jwt, rawCookie: cookie, userCtx }));
  if (probe.authFailed) {
    return jsonResponse({ ok: false, error: "校验失败：该 Token 已被上游拒绝（401）" }, 400);
  }

  await Promise.all([
    env.CHARGER_KV.put(KV_TOKEN_KEY, jwt),
    cookie ? env.CHARGER_KV.put(KV_COOKIE_KEY, cookie) : env.CHARGER_KV.delete(KV_COOKIE_KEY),
    userCtx ? env.CHARGER_KV.put(KV_USER_CTX_KEY, userCtx) : env.CHARGER_KV.delete(KV_USER_CTX_KEY),
  ]);

  // 清除旧缓存并后台预热最新快照
  const cache = caches.default;
  ctx.waitUntil(
    Promise.all([
      cache.delete(new Request(`${origin}/api/status`)),
      env.CHARGER_KV.delete(KV_SNAPSHOT_KEY),
    ])
  );

  return jsonResponse({
    ok: true,
    message: "Token 热更新成功，已通过单桩校验并刷新缓存",
    updatedAt: Date.now(),
  });
}

export default {
  async fetch(request, env, ctx) {
    if (request.method === "OPTIONS") {
      return new Response(null, { status: 204, headers: CORS_HEADERS });
    }

    const url = new URL(request.url);

    if (request.method === "POST" && url.pathname === "/api/admin/token") {
      return handleAdminTokenUpdate(request, env, ctx, url.origin);
    }

    if (request.method !== "GET") {
      return jsonResponse({ ok: false, error: "Method Not Allowed" }, 405);
    }

    if (url.pathname === "/health") {
      const cred = await resolveCredential(env);
      return jsonResponse({
        ok: true,
        configured: Boolean(cred.jwt),
        hotUpdateReady: Boolean((env.ADMIN_SECRET || "").trim() && env.CHARGER_KV),
        deviceCount: MJU_DEVICES.length,
      });
    }

    if (url.pathname !== "/api/status" && url.pathname !== "/") {
      return jsonResponse({ ok: false, error: "Not Found" }, 404);
    }

    const cred = await resolveCredential(env);
    if (!cred.jwt) {
      return jsonResponse(
        { ok: false, error: "服务端尚未配置 CHARGER_JWT Secret，请参考 README 完成配置" },
        503
      );
    }

    const zone = (url.searchParams.get("zone") || "").trim();
    const cacheTtl = Math.max(15, Number.parseInt(env.CACHE_TTL_SEC || "60", 10) || 60);

    // 1. 优先命中 Cloudflare 边缘缓存
    const cache = caches.default;
    const cacheKey = new Request(`${url.origin}/api/status${zone ? `?zone=${encodeURIComponent(zone)}` : ""}`);
    const cached = await cache.match(cacheKey);
    if (cached) {
      return cached;
    }

    // 2. 其次命中 Cron 后台预热的 KV 快照（秒读，不让用户等 3~5 秒回源）
    if (env.CHARGER_KV) {
      const kvRaw = await env.CHARGER_KV.get(KV_SNAPSHOT_KEY);
      if (kvRaw) {
        try {
          const parsed = JSON.parse(kvRaw);
          const filtered = zone
            ? { ...parsed, devices: (parsed.devices || []).filter((d) => d.groupName === zone) }
            : parsed;
          return jsonResponse(filtered, 200, {
            "Cache-Control": `public, max-age=${cacheTtl}, s-maxage=${cacheTtl}`,
          });
        } catch {
          // fall through to live fetch
        }
      }
    }

    // 3. 实时温和抓取并回写缓存
    const targets = zone ? MJU_DEVICES.filter((d) => d.groupName === zone) : MJU_DEVICES;
    const result = await collectSnapshot(targets, cred, cacheTtl);
    if (result.authFailed) {
      return jsonResponse(
        { ok: false, error: "服务端查询小号 Token 已过期（401），请联系管理员热更新" },
        502
      );
    }

    const response = jsonResponse(result.body, 200, {
      "Cache-Control": `public, max-age=${cacheTtl}, s-maxage=${cacheTtl}`,
    });

    if (result.body.devices.length > 0 && !result.body.notice) {
      ctx.waitUntil(cache.put(cacheKey, response.clone()));
    }
    return response;
  },

  /** Cron Trigger 后台预热（配置 KV + triggers.crons 后用户永远秒读缓存） */
  async scheduled(_controller, env, _ctx) {
    if (!env.CHARGER_KV) return;
    const cred = await resolveCredential(env);
    if (!cred.jwt) return;
    const cacheTtl = Math.max(15, Number.parseInt(env.CACHE_TTL_SEC || "60", 10) || 60);
    const result = await collectSnapshot(MJU_DEVICES, cred, cacheTtl);
    if (!result.authFailed && result.body.devices.length > 0) {
      await env.CHARGER_KV.put(KV_SNAPSHOT_KEY, JSON.stringify(result.body), {
        expirationTtl: Math.max(180, cacheTtl * 3),
      });
    }
  },
};

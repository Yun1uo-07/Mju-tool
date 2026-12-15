# 闽江学院充电桩只读缓存中转服务（Cloudflare Worker，可选）

> 若没有自定义域名或服务器，推荐直接使用更省事的 **零成本 GitHub Actions 定时快照方案**（见 `tools/charger-snapshot/README.md`）。若已有自定义域名，可用本 Worker 获得 60 秒级刷新 + `/api/admin/token` 手机端热更新能力。

## 特性

- 仅调用只读接口 `GET /user/device/refreshPortStatus`，绝不暴露余额/账单/启动充电等写操作；
- 支持 **KV + Cron 定时预热**，用户请求直接读缓存秒回，不再等待 3~5 秒回源；
- 支持 **`POST /api/admin/token` 口令热更新**：Token 过期时，在 App 内「数据源 → 中转 API → 管理员热更新 Token」粘贴一次即可续期，无需重新部署 Worker。

## 1. 部署与基础配置

```bash
cd tools/charger-relay-worker
npx wrangler secret put CHARGER_JWT
npx wrangler secret put ADMIN_SECRET   # 可选：用于启用 /api/admin/token 热更新接口
npx wrangler deploy
```

## 2. 启用 KV 持久化热更新与 Cron 预热（推荐）

```bash
npx wrangler kv namespace create CHARGER_KV
```

将返回的 `id` 填入 `wrangler.jsonc`：

```jsonc
"kv_namespaces": [{ "binding": "CHARGER_KV", "id": "<你的KV_ID>" }],
"triggers": { "crons": ["*/2 * * * *"] }
```

然后重新执行 `npx wrangler deploy` 并绑定一个自定义域名即可。

## 3. Token 热更新接口

```http
POST https://<你的域名>/api/admin/token
Authorization: Bearer <ADMIN_SECRET>
Content-Type: application/json

{ "token": "<新复制的 document.cookie 或裸 JWT>" }
```

接口会先用单台桩 `G581405` 实测校验新 Token 有效性，通过后再写入 KV 并自动清理旧缓存。

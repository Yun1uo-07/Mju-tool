# 闽江校园通 · 2 核 2 GB 上线与验收

这份说明对应 `backend/docker-compose.yml` 和 `backend/Caddyfile`。当前仅完成本地更新，线上版本、数据卷、域名和公网出带宽还需在 ECS 核对。发布包不含 `.env`、数据库、博客文章、Android 工程或地图文件。官网保留原图，3D 入口、现有挂载和地图代码保持原样。新机器不上传 `web/` 时不能打开地图，旧机器若已有 `web/` 仍会保留原有访问行为。

## 备案等待期

1. 在本机解压到独立目录，检查 `backend/` 和 `site/`。上线时先与现网对比，保留现有项目名、容器卷、`.env`、域名配置、博客、镜像地址和线上独有文件。不要整目录覆盖线上配置。更换浏览器来源前先用测试账号验证课表导出和导入，旧 IP 下的浏览器存储不会自动迁移到新域名。
2. 在云控制台确认公网出带宽上限、计费、磁盘剩余空间和费用预警。静态博客在本地构建，输出放入 `site/blog/`，资源基路径设为 `/blog/`。没有文章时返回 404。大文件继续用 302 跳转到外部镜像，确认 APK 本体不经 ECS。
3. 本机 Windows 验证了 Caddy 配置、Edge 课表离线启动、模拟上游接口、Go 测试及 Linux amd64 构建、Python 测试。尚未实跑整套 Docker、PostgreSQL/pgvector 或 2 GB 真机。先在可回退的环境验证。导入题库与活动推广避开同一时间。

## 服务器准备

在原 Compose 项目目录操作。先记录 `docker compose ls`、`docker compose ps`、`docker compose images` 和各数据卷名称，保存前一版站点、配置和镜像。单独保护备份，避免放在 `site/` 内。

- 用 `pg_dump` 做 PostgreSQL 逻辑备份，在独立测试库试恢复。为 Redis 持久化目录做一致性备份，包含 AOF 清单、分段文件和已有 RDB。核对校历和下载统计能够恢复。不要使用 `docker compose down -v`。
- 核对原 `backend/.env`。设置私有的 `ADMIN_SECRET`，未配置时管理接口返回 503。已有 PG 卷沿用实际 `PG_PASSWORD`，更换环境变量不会替已有数据库改密码。新部署显式提供独立、可用于连接串的密码，避免使用示例默认值。
- 按需保留 `CHARGER_JWT`、`CHARGER_COOKIE`、`QINIU_APK_URL`。可选云端 AI 缺省留空，仅在确有需要时配 `AI_API_KEY` 并在提供商处设预算。并发限制无法替代费用上限。
- 用 `docker exec mju-redis redis-cli INFO memory` 查看现网占用。新 Redis 数据上限 80 MB，仅淘汰带有效期的键。若接近上限，先核对可过期缓存、长期键和备份，避免写入失败或历史日统计被淘汰。确认数据库连接峰值能容纳在 20 条连接内。
- 备案通过并配置 DNS 后，在实际站点配置中核对 Caddy 的正式域名与 HTTPS。包内仍是现有 `:80, :8080` 监听，不能直接视为域名 HTTPS 已配置。检查旧客户端是否还依赖 8080。核对上线所需备案展示和隐私说明。

## 上线与回退

下面的命令供维护窗口在原项目的 `backend/` 内使用。新主机需要先构建 postgres 镜像。已有实例保留原 PostgreSQL 16 镜像和卷，先在隔离副本验收参数变更。仅在有可用备份和回退版本时切换。

```sh
docker compose config --quiet
docker compose run --rm --no-deps caddy caddy validate --config /etc/caddy/Caddyfile --adapter caddyfile
docker compose build go-api
docker compose build py-worker
docker compose up -d --no-build
docker compose ps
```

小内存机器优先在同架构构建机准备镜像。若需在 ECS 构建，逐个执行并观察系统余量。新机器另执行 `docker compose build postgres`，确保 Caddy 和 Redis 镜像可用。更新会涉及容器重建，先安排维护窗口。不要同时启动第二套同名服务。

1. 检查 `/`、`/app/`、`/api/v1/overview`、`/api/v1/config/calendar` 和 `/api/v1/health`。核对 Redis 与 Python 依赖状态，同时检查 `/api/v1/rag/stats` 的 `ok` 与实际题量。健康接口只检查存活情况。
2. 在手机浏览器首次联网安装轻应用，确认课表可导入和离线打开，再测试断网重开、恢复网络、用一个有权使用的宿舍查余额、展开历史、管理员修改校历。不要对真实学校接口做批量查询。编辑脚本、样式或目录后，需一并修改 `app/index.html`、`app/app-shell.js`、`app/sw.js` 和 Caddy 匹配的资源版本。入口 HTML 和 SW 保持重新验证。
3. 先邀请 10 至 20 人，再到 100 人，观察至少两个课前高峰再放量。若出现新版本故障，停止放量，按上一版文件、镜像和配置回退并复查卷名。回退前端时确保 SW 与页面版本一致，保留学生的 localStorage。仅在确认数据损坏时从已经试恢复的备份还原。

## 日常看什么

```sh
free -m
vmstat 1 10
df -h /
docker stats --no-stream
docker inspect -f '{{.Name}} restarts={{.RestartCount}} oom={{.State.OOMKilled}}' mju-gateway mju-go-api mju-py-worker mju-postgres mju-redis
docker exec mju-redis redis-cli INFO memory
docker exec mju-redis redis-cli INFO stats
```

| 观测 | 先做的事 |
| --- | --- |
| 仅课前首开慢，公网出带宽接近上限 | 分批发链接，优先分发静态资源。不要缓存个人查询、管理页或 API。 |
| `/admin/` 出现大量 429 | 检查校园网共享出口、短时间集中搜题和重试。精确缓存命中已跳过搜题限流。 |
| 仅电费或洗衣机 P95 上升、503 变多 | 先查学校上游与队列。避免连续强制刷新。电费最多 8 路并发、32 个短队列名额，繁忙返回 Retry-After。 |
| CPU 持续超过约 80% 达 10 分钟且 P95 恶化 | 排查导入、压缩与慢查询，再评估 CPU。 |
| 可用内存持续不足约 300 MiB，同时频繁换页、卡顿或容器重启 | 先查哪项服务触限，检查导入、日志和缓存，再考虑 2 核 4 GB。 |

上述阈值用于初筛。后台五分钟窗口仅覆盖 Go 路由，5xx 包括主动繁忙返回，P95 取耗时桶上界。Caddy 静态流量请看云控制台。

## 在本地复测

- `backend/go-api` 内运行 `go test -count=1 -v ./...` 和 `go vet ./...`。测试用内存 Redis 和模拟 HTTP 传输，后台巡检不会启动。
- `backend/py-worker` 内使用独立虚拟环境，安装 `requirements.txt` 和测试依赖 pytest，运行 `python -m pytest -q`。测试替换数据库与外部 AI。
- 本轮静态测试使用本机 Caddy，GOMAXPROCS 为 2，GOMEMLIMIT 为 88 MiB。32 个客户端共做 1,000 轮，每轮依次请求 `/app/`、带版本的 CSS、两个 JS、192 图标、manifest 和 SW，使用 gzip。7,000 个响应体共 50.898 MB，无 HTTP 错误。未计入 API 与协议开销，也没有限制整台主机到 2 GB。

# MjuCampus Go + Python 全栈实战精读与学习路线

这份指南不讲空洞八股，直接对照你已经上线运行在 `47.99.62.91` 上的真实代码，帮你用 2 周吃透 **Go 高并发后端 + Redis 缓存限流 + Python 异构微服务 + Docker 生产部署**，并能直接在大厂校招面试里娓娓道来。

---

## 一、按这 4 个文件的顺序读源码（每次 20 分钟）

### 1. `backend/docker-compose.yml` & `backend/Caddyfile`（先建立全局架构感）
- **看什么**：为什么 4 个容器只有 `caddy` 映射了宿主机的 `80/443` 端口，`go-api`、`py-worker`、`redis` 都不对外暴露端口？
- **核心知识点**：Docker Bridge 私有网络与内置 DNS（在 `mju-net` 里，Go 代码直接请求 `redis:6379` 和 `http://py-worker:8000`，不用记 IP，也杜绝外网直接打爆 Redis）。

### 2. `backend/go-api/main.go`（吃透 Go 并发网关核心）
重点精读这 4 段（每一段都是 Go 面试必考点）：
- **结构体标签（Struct Tag）**：`json:"latency_ms"` 控制序列化字段名，强类型安全。
- **并发测速（`Goroutine + sync.WaitGroup`）**：看 `refreshMirrors()` 如何起 5 个协程同时测 5 条镜像并汇总排序。
- **防缓存击穿（`golang.org/x/sync/singleflight`）**：看 `s.sf.Do("probe-mirrors", ...)`——当缓存刚好过期且 500 个同学同时打开官网时，只有 1 个请求真正去回源，其余 499 个共享同一份结果，直接保护上游不被打死。
- **Redis 限流 + 去重缓存**：看 `handleCleanExplain()`：
  1. `INCR + EXPIRE` 实现每个 IP 每分钟 20 次限流；
  2. 对题干做 `SHA-256` 哈希查 Redis，命中直接返回（`cache_hit: true`），未命中才通过 `http.Client` 调 Python。

### 3. `backend/go-api/charger.go` & `washer.go`（吃透带信号量的生产级并发爬虫/中转）
- **核心知识点**：`sem := make(chan struct{}, 4)`（用 Go 带缓冲 Channel 实现并发信号量，精确把 23 台充电桩的请求控制在 4 并发 + 250ms 节流，既快又不触发上游风控）。
- **无停机热更新设计**：看 `handleChargerAdminToken()`，通过 `ADMIN_SECRET` 鉴权把新 Token 持久化到 Redis（AOF 落盘重启不丢），删掉旧快照缓存并异步 `go s.refreshChargerSnapshot(...)` 立刻刷新全校 23 台桩。

### 4. `backend/py-worker/main.py`（吃透 Python FastAPI 异步微服务）
- **看什么**：Pydantic 请求/响应强类型校验（`CleanExplainRequest` / `CleanExplainResponse`）、`async def` 非阻塞协程调用外部大模型 API（`httpx.AsyncClient`）、BeautifulSoup 清洗 HTML 污染脚本。

---

## 二、本周就能亲手做的 3 个小改练手任务（从看懂到能写）

1. **练手 1（改 Go 接口）**：在 `main.go` 里新增一个 `GET /api/v1/stats` 接口，用 Redis `INCR` 统计官网与 App 的累计访问次数并返回 JSON，改完在服务器跑 `docker compose up -d --build go-api`（只要 5 秒）看实时生效。
2. **练手 2（改 Python 服务）**：在 `py-worker/main.py` 里加一个 `POST /internal/gpa-calc` 接口，把 2025 闽江综测折算公式用 Python 实现，再由 Go 转发暴露给前端，亲手走一遍 Go ↔ Python 新增接口全流程。
3. **练手 3（进阶冲大厂）**：把 `go-api` ↔ `py-worker` 之间的 HTTP/JSON 改成 **gRPC + Protobuf**，再接入一个 `postgres:16-alpine` 容器把用户反馈或历史错题解析落盘持久化。

---

## 三、面试官顺着你这套项目最爱问的 6 个问题（提前背熟思路）

1. **为什么同时用 Go 和 Python，而不是全用 Go 或全用 Python？**
   - 答：Go 负责高并发 IO 网关、限流、多协程巡检与缓存聚合，编译后单二进制常驻内存仅 20MB；Python 负责 AI SDK、HTML 文本清洗与数据处理，发挥生态优势；两者在 Docker 内网通过 HTTP/gRPC 解耦通信。
2. **如果缓存刚好过期，一瞬间几百个同学同时查充电桩/镜像怎么办？**
   - 答：引入了 `golang.org/x/sync/singleflight`，把同一 Key 的并发回源请求合并为 1 次上游调用，同时后台定时 Ticker 主动预热刷新，避免缓存击穿。
3. **上游充电桩接口限流很严，Go 协程开太多把上游打挂了怎么控并发？**
   - 答：用带缓冲 Channel `make(chan struct{}, 4)` 做并发信号量限制最大 4 并发，并配合批次休眠与 `context.WithTimeout` 控制单请求超时，遇到 401/频控标识立即熔断止损。
4. **为什么做错题题干 SHA-256 哈希缓存？**
   - 答：同校同课期末题库高度重合，清洗标准化后取哈希存入 Redis，命中缓存直接 3ms 返回且 0 大模型 Token 成本，后续可升级 `pgvector` 做语义近似匹配。
5. **Redis 内存会不会被缓存撑爆？**
   - 答：配置了 `--maxmemory 128mb --maxmemory-policy allkeys-lru`，同时所有业务 Key 均设置合理 TTL（镜像 5 分钟、充电桩 2 分钟、洗衣机 30 秒、错题 24 小时），并开启 AOF 持久化保护热更新的 Token。
6. **在生产机上如何保障服务安全和更新不中断？**
   - 答：Caddy 统一终止 HTTPS 并只暴露 80/443，后端和 Redis 全部隐藏在 Docker 私有网段；管理接口 `/api/admin/token` 走独立口令鉴权；多阶段构建 Alpine 镜像减小攻击面。

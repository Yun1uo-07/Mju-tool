# MjuCampus · 闽江校园通

> 面向闽江大学的全栈开源校园生活与学习平台：涵盖 **Android 原生客户端（Kotlin + Jetpack Compose）**、**112 栋 / 472 层 3D 校园室内地图（MapLibre GL）**、**Go + Python + pgvector 云端协同微服务**，以及正在备案内测筹备中的 **iOS 桌面轻应用（PWA）与原生客户端**——全程坚持零密码留存底线。

[![Android](https://img.shields.io/badge/Android-8.0%2B-3DDC84?logo=android&logoColor=white)](https://developer.android.com)
[![Kotlin](https://img.shields.io/badge/Kotlin-2.0-7F52FF?logo=kotlin&logoColor=white)](https://kotlinlang.org)
[![Go](https://img.shields.io/badge/Go-1.23_Gin-00ADD8?logo=go&logoColor=white)](backend/go-api)
[![Python](https://img.shields.io/badge/Python-3.12_FastAPI-3776AB?logo=python&logoColor=white)](backend/py-worker)
[![pgvector](https://img.shields.io/badge/PostgreSQL-pgvector_HNSW-336791?logo=postgresql&logoColor=white)](backend/postgres)
[![Release](https://img.shields.io/badge/Release-v0.21.7-0A84FF)](https://github.com/Yun1uo-07/Mju-tool/releases/latest)
[![License: MIT](https://img.shields.io/badge/License-MIT-yellow.svg)](LICENSE)

<p align="center">
  <img src="docs/shots/hero-fullstack-2026.webp" width="900" alt="MjuCampus 全栈多端总览：Android 原生、3D 校园地图、iOS 轻应用筹备中与云端 RAG 协同">
</p>

**开源仓库**：<https://github.com/Yun1uo-07/Mju-tool>  
**最新版本**：<https://github.com/Yun1uo-07/Mju-tool/releases/latest>  
**历史画廊**：<https://Yun1uo-07.github.io/Mju-tool/gallery/>  
**问题反馈**：<z772395@gmail.com>

---

## 多端生态与发布状态

| 终端 / 模块 | 技术栈 | 当前状态 | 说明 |
| :--- | :--- | :--- | :--- |
| **Android 原生客户端** | Kotlin 2.0 + Jetpack Compose + Material 3 | **已发布（v0.21.7）** | 完整教务、学习通、洗浴、五平台驿站、图书馆选座、充电桩、双平台洗衣机、7 款液态玻璃小组件与云端共享题库 |
| **3D 校园室内地图** | MapLibre GL + GeoJSON + A* 路网 | **已开源（内置 + 静态站）** | 112 栋建筑、472 个楼层、12,659 个房间、34,482 节点步行导航与纯本地课表教室联动 |
| **云端协同微服务** | Caddy 2 + Go/Gin + Python FastAPI + PostgreSQL (`pgvector`) + Redis 7 | **已开源（`backend/`）** | 免登公共服务缓存加速、本校共享 RAG 语义题库（0 Token 优先直答）、全校校历下发与多线路下载分流 |
| **iOS 桌面轻应用（PWA）& 原生 Mju-iOS** | Liquid Glass PWA / KMP + SwiftUI | **备案内测筹备中（即将上线）** | 规划免登查电费/充电桩/洗衣机、3D 地图、本校 RAG 搜题及零服务器三合一本地课表导入，域名备案与内测完成后统一开放 |

---

## 系统架构

所有涉及个人学号密码、教务 Cookie、学习通/洗浴/驿站凭据的请求均在**客户端本机直连并加密存储**；云端微服务只承担免登校园公共信息加速、匿名脱敏的本校共享 RAG 题库检索与公共校历下发。

```mermaid
flowchart LR
    subgraph Clients["多端客户端（个人凭据仅留本机）"]
        A["Android 原生 App<br/>Kotlin + Jetpack Compose"]
        B["iOS 轻应用 PWA / Mju-iOS<br/>备案内测筹备中"]
        C["3D 校园室内地图<br/>MapLibre GL · 472 层"]
    end

    subgraph Edge["边缘网关（Docker Compose · 2C2G）"]
        GW["Caddy 2 反向代理<br/>静态托管 / 自动 HTTPS"]
    end

    subgraph Services["后端微服务集群"]
        GO["Go / Gin 业务网关<br/>并发巡检 · 限流 · singleflight"]
        RD[("Redis 7 (AOF)<br/>缓存 · 限流 · HLL 统计 · 校历")]
        PY["Python FastAPI Worker<br/>题库解析 · HTML 净化 · 向量化"]
        PG[("PostgreSQL 16 + pgvector<br/>HNSW 余弦索引 · 共享题库")]
    end

    A & B & C --> GW
    GW --> GO
    GO <--> RD
    GO --> PY
    PY <--> PG
```

---

## 核心实景预览

<p align="center">
  <img src="docs/shots/showcase-4in1-2026.webp" width="900" alt="MjuCampus 核心界面实景：液态玻璃小组件、双平台洗衣机、免登宿舍电费与本校 RAG 期末搜题">
</p>

> 更多历史版本与真机单页截图已归档至独立画廊页，保持 README 简洁加载：**[打开 MjuCampus 截图画廊](https://Yun1uo-07.github.io/Mju-tool/gallery/)**。

---

## 核心功能矩阵

### 1. 学习、教务与本校共享 RAG 题库
- **教务与课表**：本机直连正方教务同步课表、空闲教室、选课筛选、教材查询、成绩绩点与 2025 闽江口径综测折算；支持跨节连排、精确单双周、`AlarmManager.setAlarmClock()` 准点提醒、课程笔记及安卓/iOS 通用 `MJU1:` 口令分享。
- **学习通与 AI 错题本**：液态玻璃原生直连登录，同步作业、考试、公告与签到（普通 / 签到码 / 定位 / 扫码）；错题本支持无标答/半对扣分题收录、三层 HTML 净化、**两级 RAG 瀑布流**（先查本校 `pgvector` 题库 0 Token 秒答，未命中再调用用户自配 OpenAI 兼容模型）及原生离线 A4 矢量 PDF 导出。
- **云端 RAG 题库引擎**：支持 PDF / DOCX / TXT / MD 复习题库自动切分（兼容独立答案行、括号内嵌单选/多选/判断、康熙部首及偏旁字符归一化与选项正文反查），基于 `pgvector` HNSW 余弦索引实现 50ms 级语义直答。

### 2. 宿舍与校园生活（多项免登录直查）
- **五平台驿站亮码**：本地聚合淘宝菜鸟、拼多多、京东、顺丰、如意邻里（圆通）取件码与身份码，支持提亮屏幕、自动续期与桌面快捷方式直达。
- **图书馆选座与研讨预约**：复用统一身份认证查看 5 大场馆余位，支持可视化平面图缩放选座、暂离、退座与扫码落座。
- **校园充电桩（23 台 / 230 口）**：覆盖全校 4 大生活区，0 登录查看实时空口并一键直达支付宝官方小程序桩页。
- **双平台宿舍洗衣机（小依 × 乐爽）**：内置 47 楼层 107 台乐爽设备实时空闲与余时查询、微信直达付款及「盯紧这台机器」后台响铃提醒；同步支持小依蓝牙近场启动。
- **宿舍洗浴（趣智校园）**：同时兼容 4G 云端控阀（防误关兜底）与纯 Kotlin BLE 蓝牙水表直连，附按月账单流水。
- **宿舍电费（微后勤）& 直饮水（亚都）**：免登录直查全校 6 区 66 栋 5,614 间宿舍余电与近 30 天逐日曲线，支持低电量提醒。

### 3. 3D 地图、桌面小组件与体验
- **3D 校园室内地图**：112 栋建筑、472 层室内平面、12,659 个房间、34,482 节点 A* 步行导航，纯本地联动用户课表一键定位教室。
- **7 款液态玻璃小组件 & 护眼主题**：支持 2×2 / 4×2 / 2×4 / 4×4 等 7 种课表组件与自定义配色工坊；内置柔雾蓝、暖纸护眼等 5 套主题及全页面深浅色模式。
- **中国区多路竞速更新**：应用内 8 路镜像 64KB Range 实测择优、低速熔断切源与安装前证书 SHA-256 校验。

---

## 最近版本动态

当前正式版 **v0.21.7**：重点完成学习通错题本全链路升级（无标答错题收录 + AI 解答 + A4 PDF 导出）、云端 `Go + FastAPI + pgvector` 本校共享题库服务落地，以及 3D 地图纯本地课表联动。

<details>
<summary>展开查看 v0.21.5 ~ v0.21.7 核心更新摘要（完整对比见 RELEASE_NOTES.md）</summary>

- **v0.21.7**：学习通官方错题集与无标答/半对题补全、三层防 JS 脚本污染净化、OpenAI 兼容 AI 错题解答、离线 A4 矢量 PDF 导出、今日课表实时状态精准流转。
- **v0.21.6**：默认护眼「柔雾蓝」主题与全应用深浅色切换、自定义彩虹配色并同步小组件、上课提醒全版本升级 `setAlarmClock()` 闹钟级准点唤醒。
- **v0.21.5**：新增全校 23 台 230 口校园充电桩模块与多源实时空口同步；同步蓝牙水表 `ios + 6.5.34` 兼容修复与 4G 云端水表防误关兜底。

详细版本差异对比请查阅 [RELEASE_NOTES.md](RELEASE_NOTES.md)。
</details>

---

## 快速开始

### 1. 构建 Android 客户端

需要 JDK 17+ 与 Android SDK 35（仓库自带 Gradle 8.9 Wrapper）：

```bash
git clone https://github.com/Yun1uo-07/Mju-tool.git
cd Mju-tool

# 复制配置并指定本地 Android SDK 路径
cp local.properties.example local.properties   # Windows 使用 copy

./gradlew :app:assembleDebug                 # 生成 Debug APK
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Release 签名构建说明见 [docs/BUILD.md](docs/BUILD.md)。

### 2. 启动云端全栈服务（Go + Python + pgvector + Redis + Caddy）

低内存 5 容器编排（实测 2C2G 主机总常驻内存约 `150–200 MiB`）：

```bash
cd backend
cp .env.example .env    # 按需配置 ADMIN_SECRET / PG_PASSWORD 等环境变量
docker compose up -d --build
```

### 3. 本地预览 3D 校园地图静态站

```bash
python -m http.server 8788 --directory web
# 浏览器打开 http://127.0.0.1:8788/
```

---

## 隐私与安全承诺

- **凭据绝不出端**：教务密码与会话、学习通 Cookie、洗浴/洗衣机/驿站凭据、用户自配 AI Key 全部经 **Android Keystore + AES-GCM** 加密存储于本机独立文件（排除系统云备份），绝不上传项目组或任何第三方服务器。
- **公共与个人严格隔离**：云端微服务仅处理全校免登公共状态（充电桩空口、电费/洗衣机代理缓存、全校校历）与匿名脱敏的公开复习题库。
- **完整隐私白皮书**：见 [docs/PRIVACY.md](docs/PRIVACY.md)。

---

## 目录结构

Android 客户端的功能分层、数据同步和本地测试方法见[架构说明](ARCHITECTURE.md)。

```text
Mju-tool/
├── app/                     # Android 客户端（Kotlin 2.0 + Jetpack Compose）
│   ├── src/main/java/       # ui / feature / data / platform / widget / sync / notify
│   ├── src/test/java/       # 业务回归测试与分层检查
│   └── src/main/assets/     # 内置 3D 地图资源与宿舍房间索引
├── backend/                 # 云端全栈微服务（Docker Compose）
│   ├── go-api/              # Go 1.23 + Gin 高并发网关（限流/缓存/巡检/校历/下载分流）
│   ├── py-worker/           # Python 3.12 + FastAPI（题库解析/HTML净化/pgvector RAG）
│   ├── postgres/            # PostgreSQL 16 + pgvector v0.8.0 构建配置
│   ├── Caddyfile            # 统一网关与静态路由配置
│   └── docker-compose.yml   # 5 容器低内存编排
├── site/                    # Web 门户、筹备中的 iOS 轻应用（PWA）与运维看板源码
├── web/                     # 独立可部署的 3D 校园室内地图（MapLibre GL）与截图画廊
├── config/                  # 可选只读查询配置模板
├── docs/                    # 架构规划、构建、部署、隐私文档与精选视觉图
└── tools/                   # 构建、打包、地图验收与脚本工具
```

---

## 开源与致谢

本项目以 [MIT License](LICENSE) 开源，欢迎 Issue、PR 与 Star。

- 参考致谢：[new-school-sdk](https://github.com/f3ngka0/new-school-sdk)、[LinYu（淋浴）](https://github.com/yehu-imei/linyu)
- 校园地图数据来源于学校公开地图接口，仅用于学习与个人使用
- 感谢所有提供反馈、真机测试与复习题库支持的同学

> 本项目为学生个人开发的非官方开源工具，与闽江大学官方及相关设备厂商无关。

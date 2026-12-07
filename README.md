# MjuCampus · 闽江校园通

> 面向闽江大学学生的开源校园生活 App：课表、成绩、综测、学习通、**五平台驿站取件亮码、图书馆选座预约、宿舍洗浴、双平台宿舍洗衣机（小依 × 乐爽）、直饮水、免登录宿舍电费**、7 款液态玻璃小组件与 3D 校园地图——全部数据只留在本机。

[![Android](https://img.shields.io/badge/Android-8.0%2B-3DDC84?logo=android&logoColor=white)](https://developer.android.com)
[![Kotlin](https://img.shields.io/badge/Kotlin-2.0-7F52FF?logo=kotlin&logoColor=white)](https://kotlinlang.org)
[![Jetpack Compose](https://img.shields.io/badge/Jetpack-Compose-4285F4?logo=jetpackcompose&logoColor=white)](https://developer.android.com/jetpack/compose)
[![Version](https://img.shields.io/badge/Release-v0.20.0-0A84FF)](https://github.com/Yun1uo-07/Mju-tool/releases/latest)
[![License: MIT](https://img.shields.io/badge/License-MIT-yellow.svg)](LICENSE)

<p align="center">
  <img src="docs/shots/release-0.20.0.png" width="880" alt="MjuCampus v0.20.0 概览">
</p>

**开源仓库**：<https://github.com/Yun1uo-07/Mju-tool>  
**最新版本**：<https://github.com/Yun1uo-07/Mju-tool/releases/latest>  
**截图画廊**：<https://Yun1uo-07.github.io/Mju-tool/gallery/>  
**问题反馈**：<z772395@gmail.com>

---

## 本次更新 v0.20.0（对比 v0.19.8）

本版本迎来**大架构体验升级**：完整移植五平台「驿站取件」聚合亮码、全新适配「图书馆预约（`reserve.mju.edu.cn:7090`）」、重构清爽 4 栏液态玻璃导航与「校园」聚合页、推出 5 步「初次设置」引导向导、将学习通升级为 AES 协议原生液态玻璃登录，并彻底修复暗色底栏切换卡顿。与上一正式版 **v0.19.8** 的核心差异如下：

| 维度 | 上个版本（v0.19.8） | 当前版本（v0.20.0） |
| :--- | :--- | :--- |
| **导航与信息架构** | 底部 5 栏，16 个校园/宿舍/设置入口全部堆在「我的」长列表里 | **清爽 4 栏（`课表 / 校园 / 通知 / 我的`）**：新增「校园」Bento 聚合页（置顶驿站亮码卡 + 宿舍生活 2×2 实时磁贴 + 学业工具 4×2 网格）；「我的」瘦身并重设计为 **Apple ID 极简风格名片 + 本学期进度光条** |
| **驿站取件聚合** | 无 | **完整移植五平台（淘宝菜鸟 / 拼多多 / 京东 / 顺丰 / 如意邻里）**：一秒大屏亮码（自动提亮屏幕 + 1s 倒计时自动续期 + 全屏高亮模式）、长按桌面图标直达取件码、三态包裹聚合与跨平台运单去重补码、全平台原生登录与防白屏滑块/极验验证 |
| **图书馆预约** | 无 | **原生液态玻璃核心 + 官方 H5 一键兜底**：统一身份认证授权取加密 `Blade-Auth` 令牌（401 自动 `refresh_token` 续期），原生查看 5 类场馆余位、阅览室/微学习/5D影院连续时段选座预约、当前预约取消/暂离/退座与复用 `QrScanActivity` 扫码落座，右上角直通官方网页版支持平面座位图与申请表上传 |
| **初次安装引导** | 无，新用户需自己摸索各项入口 | **5 步「初次设置」向导**（`欢迎 → 教务与学习通 → 校园服务 → 偏好与提醒 → 完成`）：仅对全新安装自动触发，老用户升级自动跳过不打扰，并可在「我的 → 重新运行初次设置」随时重开 |
| **学习通登录** | 只能跳网页 WebView 登录 | **液态玻璃 AES 原生协议直连登录**：同步采用超星线上 `u2oh6Vu^HWe4_AES` 标准加密直连 `passport2.chaoxing.com/fanyalogin`，支持可选本机加密「记住密码」并接入初次设置第 2 步，同时保留双因子/短信/机构「网页兜底」入口 |
| **暗色动效与小组件** | 底栏滑块每帧触发全栏重组，暗色下切换有卡顿感；本周课表小组件仅紧凑排布 | **底栏升级零重组 GPU 层滑动**（`graphicsLayer` 读值 + 优化暗色玻璃蓝胶囊质感）；本周/七天周课表小组件新增纯原生 XML「空余留白 · 对齐」模式，直观呈现空闲时间段；趣智洗浴修复 `loginCode` 过期恢复并支持加密记住密码 |

> 完整更新说明与安装包下载见 [RELEASE_NOTES.md](RELEASE_NOTES.md) 或 [GitHub Releases](https://github.com/Yun1uo-07/Mju-tool/releases/latest)。

---

## 视觉亮点

### 五平台驿站亮码 × 图书馆选座预约 × 暗色 GPU 丝滑底栏

<p align="center">
  <img src="docs/shots/features-0.20.0.png" width="880" alt="五平台驿站取件、图书馆预约与暗色液态玻璃体验">
</p>

### 双平台宿舍洗衣机：小依 × 乐爽 107 台国内直连

<p align="center">
  <img src="docs/shots/leshuang-hub-0.19.8.webp" width="880" alt="小依与乐爽双平台宿舍洗衣机与烘干机">
</p>

### 中国区 8 路高速竞速更新 · 64KB 测速熔断 · 安装前签名预检

<p align="center">
  <img src="docs/shots/fast-update-0.19.8.webp" width="880" alt="中国区 8 路高速竞速更新与签名一致性保护">
</p>

### 宿舍生活生态：洗浴 · 直饮水 · 7 款液态玻璃小组件

<p align="center">
  <img src="docs/shots/life-hub-0.19.7.webp" width="880" alt="宿舍洗浴、直饮水与宿舍洗衣机">
</p>

> 更多真机界面截图、3D 校园地图与验收联系表已归档在独立画廊页，避免 README 过长：  
> **[打开 MjuCampus 截图导航](https://Yun1uo-07.github.io/Mju-tool/gallery/)**（原图均在仓库 `docs/shots/` 目录）

---

## 功能一览

### 宿舍与校园生活
- **驿站取件（五平台聚合亮码）**：纯本地直连聚合**淘宝菜鸟、拼多多多多驿站、京东、顺丰、如意邻里（圆通）**五大平台身份码与快递列表；支持亮码自动提亮屏幕、1 秒倒计时自动续期、全屏高亮扫码、跨平台运单号去重与互补查取件码、单号查件，以及桌面长按图标「驿站取件码」一秒直达。
- **图书馆预约（`reserve.mju.edu.cn:7090`）**：统一身份认证授权自动续期，原生查看阅览室 / 微学习空间 / 5D 影院 / 研讨空间 / 特色空间 5 大场馆实时余位，支持连续时段选座预约、当前预约取消 / 暂离 / 退座、复用内置扫码页完成签到屏/会议室落座，右上角一键打开官方 H5 网页版覆盖座位平面图与申请表上传。
- **宿舍洗浴（趣智校园）**：支持密码 / 短信验证码登录与加密记住密码一键重登，修复 `loginCode` 过期恢复边界；自动按设备类型分流 **4G 云端控阀**与 **BLE 蓝牙水表直连**（纯 Kotlin 签名与 `clData` AES 解密，零 `.so` 依赖）。
- **宿舍洗衣机（小依 × 乐爽双平台）**：
  - **乐爽洗衣 / 烘干**：内置全校 **107 台设备 / 47 个楼层**（含 1区 / 2区 / 烘干机），支持常驻楼层置顶秒查、扫机器二维码（支持手电筒与相册选图）或输 6 位编号单查、本地内存快照秒开、本机生成机器付款二维码跳转微信支付与一键预约取衣闹钟；支持通过 8 路国内 GitHub 镜像同步只读配置后直连国内服务器查空闲，也支持可选绑定个人 `userId`。
  - **小依洗衣机**：绑定小依账号查询机器状态、剩余分钟、月卡与记录；支持联网与云端授信蓝牙近场启动，并可自动设置取衣闹钟提醒。
- **直饮水余额（亚都）**：按真实会员 `uid` 精准关联本人账号，实时查看钱包本金/赠送余额、水卡状态与分页消费流水，支持页内完善资料并引导至微信官方页充值。
- **宿舍电费（微后勤）**：**免登录直连**查询全校 6 区 / 66 栋 / 5,614 间宿舍剩余电量、近 30 天逐日用量，支持每日自动检查与低电量提醒。

### 学习与教务
- **课表与笔记**：周课表网格、跨节连排、单双周、课程颜色、课程笔记（作业 / 笔记 / 考点）与上课提醒。
- **教务同步**：内置统一身份认证登录，拉取正方教务真实课表；支持 Cookie 会话复用、后台课表变动检查、空闲教室、选课筛选与教材查询。
- **成绩与综测**：按学期查成绩，本机实时计算平均学分绩点与加权平均分；内置 2025 闽江口径综测折算器（德 20% / 智 65% / 体 5% / 美 5% / 劳 5%）。
- **学习通**：全新升级**液态玻璃 AES 原生直连登录**（免跳转网页，支持本机加密记住密码，保留网页兜底应付短信/机构/双因子验证）；同步作业、考试、公告与签到；支持普通 / 签到码 / 定位直签与相机实时扫码签到；作业按课程聚合、错题按场次分组并支持标记「已掌握」。

### 地图、组件与体验
- **全新 4 栏液态玻璃架构 & 5 步初次设置**：精简为 `课表 / 校园 / 通知 / 我的` 四栏，底部导航升级 GPU 层零重组丝滑滑动，暗色模式切换彻底告别掉帧；「我的」顶部升级 Apple ID 极简名片与本学期进度光条；首次安装自动进入 5 步配置向导（老用户无感跳过）。
- **3D 校园地图**：112 栋建筑、472 个楼层、12,659 个真实房间、34,482 节点步行路网；支持 2D/3D 切换、搜索、室内平面、A* 步行导航、深链分享与课表联动。
- **桌面小组件（7 种尺寸）**：下一节课 4×2 / 迷你 2×2 / 今日课表横版 4×2 / 竖版 2×4 / 今明课表 / 本周课表 4×4 / 7 天全周课表（支持纯原生高清「空余留白 · 对齐」与「紧凑」双布局切换）；均支持液态玻璃装扮工坊。
- **中国区 8 路高速应用内更新**：设置页「检查更新」并发竞速 8 个中国区优化 GitHub 镜像 + 官方直连，下载前 64KB Range 实测择优、低速（`<40 KB/s`）自动熔断切源，安装前自动预检 APK 证书 SHA-256 防签名冲突。
- **Liquid Glass UI**：动态极光背景、毛玻璃卡片、胶囊按钮与浮动底栏，原生适配深色 / 浅色主题。

---

## 快速开始

### 环境要求

- Android Studio（或 JDK 17+、Android SDK 35）
- Gradle 8.9（仓库自带 Wrapper）
- Windows / macOS / Linux 均可构建

### 构建 APK

```bash
git clone https://github.com/Yun1uo-07/Mju-tool.git
cd Mju-tool

# Windows
copy local.properties.example local.properties
# macOS / Linux
cp local.properties.example local.properties

# 编辑 local.properties，把 sdk.dir 指向你的 Android SDK
./gradlew :app:assembleDebug        # macOS / Linux
gradlew.bat :app:assembleDebug      # Windows
```

产物位于 `app/build/outputs/apk/debug/app-debug.apk`，安装命令：

```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Release 构建（需要签名时参考 [docs/BUILD.md](docs/BUILD.md) 配置 `keystore.properties`）：

```bash
./gradlew :app:assembleRelease
```

---

## 校园地图网页版

`web/` 是可独立部署的静态站点，不依赖后端：

```bash
python -m http.server 8788 --directory web
# 打开 http://127.0.0.1:8788/
```

部署到 GitHub Pages 见 [docs/DEPLOY.md](docs/DEPLOY.md)。地图验收脚本：

```bash
node tools/verify.mjs                 # 34 项断言 + 10 张截图
python tools/contact_sheet.py         # 拼接验收联系表
```

---

## 隐私与安全

- 教务密码/会话、学习通 Cookie、趣智校园洗浴会话、小依洗衣机 Token、乐爽账号凭据均经 **Android Keystore + AES-GCM** 加密后仅存本机独立文件 `mju_secure`（排除系统云备份），绝不上传任何第三方服务器。
- 备份导出仅包含课表与笔记，绝不含任何密码、Cookie、Token 或个人凭据。
- 趣智洗浴解绑仅清理本机数据，不调用远端退出接口；发生挤号时绝不自动重登密码，避免触发账号风控锁号。
- 详细说明见 [docs/PRIVACY.md](docs/PRIVACY.md)。

---

## 目录结构

```text
app/                 Android 客户端（Kotlin + Jetpack Compose）
  src/main/java/     data（jwglxt / chaoxing / shower / washer / leshuang / water / whq）/ ui / widget / sync / notify
  src/main/assets/   内置 Web 地图、宿舍房间索引与离线数据
config/              可选只读功能配置模板（如乐爽只读查询配置）
web/                 校园地图静态站点（MapLibre GL）与独立截图画廊
map-data/            地图原始数据
tools/               构建、打包、验收与部署脚本
docs/                构建 / 部署 / 隐私 / 地图文档与视觉截图
```

---

## 开源与致谢

本项目以 [MIT License](LICENSE) 开源，欢迎 Issue、PR 与 Star。

- 参考致谢：[new-school-sdk](https://github.com/f3ngka0/new-school-sdk)、[LinYu（淋浴）](https://github.com/yehu-imei/linyu)
- 校园地图数据来源于学校公开地图接口，仅用于学习与个人使用
- 感谢所有提供反馈与真机测试的同学

> 本项目为学生个人开发的非官方开源工具，与闽江大学官方及相关设备厂商无关。

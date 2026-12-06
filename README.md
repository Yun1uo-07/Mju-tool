# MjuCampus · 闽江校园通

> 面向闽江大学学生的开源校园生活 App：课表、成绩、综测、学习通、**宿舍洗浴、双平台宿舍洗衣机（小依 × 乐爽）、直饮水、免登录宿舍电费**、7 款液态玻璃小组件与 3D 校园地图——全部数据只留在本机。

[![Android](https://img.shields.io/badge/Android-8.0%2B-3DDC84?logo=android&logoColor=white)](https://developer.android.com)
[![Kotlin](https://img.shields.io/badge/Kotlin-2.0-7F52FF?logo=kotlin&logoColor=white)](https://kotlinlang.org)
[![Jetpack Compose](https://img.shields.io/badge/Jetpack-Compose-4285F4?logo=jetpackcompose&logoColor=white)](https://developer.android.com/jetpack/compose)
[![Version](https://img.shields.io/badge/Release-v0.19.8-0A84FF)](https://github.com/Yun1uo-07/Mju-tool/releases/latest)
[![License: MIT](https://img.shields.io/badge/License-MIT-yellow.svg)](LICENSE)

<p align="center">
  <img src="docs/shots/release-0.19.8.png" width="880" alt="MjuCampus v0.19.8 概览">
</p>

**开源仓库**：<https://github.com/Yun1uo-07/Mju-tool>  
**最新版本**：<https://github.com/Yun1uo-07/Mju-tool/releases/latest>  
**截图画廊**：<https://Yun1uo-07.github.io/Mju-tool/gallery/>  
**问题反馈**：<z772395@gmail.com>

---

## 本次更新 v0.19.8（对比 v0.19.7）

本版本重点适配**乐爽宿舍洗衣机 / 烘干机（全校 107 台直连）**，并全面重构**中国区云端更新加速引擎与安装签名一致性保障**。与上一正式版 **v0.19.7** 的核心差异如下：

| 维度 | 上个版本（v0.19.7） | 当前版本（v0.19.8） |
| :--- | :--- | :--- |
| **宿舍洗衣机平台** | 仅支持小依洗衣机 | **双平台切换（小依 × 乐爽洗衣 / 烘干）**：完整收录全校 **107 台设备 / 47 个楼层**（含女生/男生 29 号大烘干机），支持常驻楼层置顶、分区浏览、扫码/输 6 位编号单查、本地内存快照秒开与一键预约取衣闹钟 |
| **乐爽免登录与直连速度** | 无 | **国内直连免超时**：通过 8 路国内高速 GitHub 镜像同步只读配置并经 AES-GCM 加密保存在本机 `mju_secure`，随后所有查空闲请求直接直连国内 `applet.cooleasy.net`（约 50ms）；点机器弹官方二维码跳转微信完成付款与充值，同时保留可选个人 `userId` 绑定 |
| **云端更新镜像速度** | 6 个镜像串行轮询，无下载测速，卡死不切换 | **8 路中国区优化镜像 + 并发竞速 + Range 测速 + 低速熔断**：新增 EdgeOne / 香港高速 / 多线 CDN / IPv6 双栈等 8 路节点；检查更新并发竞速秒回；下载前并发 64KB Range 吞吐测速择优；下载速度持续 `<40 KB/s` 自动熔断切下一最快节点 |
| **更新「签名不一致」根治** | CI 每次运行 `assembleDebug` 生成随机临时签名，导致覆盖安装报签名冲突 | **双保险根治**：GitHub Actions 改为从 Secrets 还原固定正式签名构建 `assembleRelease`；App 安装前新增 **APK 证书 SHA-256 预检**，若检测到旧 Debug 包签名冲突提前清晰提示并支持一键跳应用信息页卸载重装 |
| **数据与隐私边界** | 纯本地凭据加密（洗浴 / 小依 / 教务 / 学习通） | 继续坚持**零自建后端、零新增第三方依赖**；乐爽凭据同样经 Android Keystore AES-GCM 存独立 `mju_secure`（排除系统云备份） |

> 完整更新说明与安装包下载见 [RELEASE_NOTES.md](RELEASE_NOTES.md) 或 [GitHub Releases](https://github.com/Yun1uo-07/Mju-tool/releases/latest)。

---

## 视觉亮点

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
- **宿舍洗浴（趣智校园）**：支持密码 / 短信验证码登录；自动按设备类型分流 **4G 云端控阀**与 **BLE 蓝牙水表直连**（纯 Kotlin 签名与 `clData` AES 解密，零 `.so` 依赖）；支持扫设备码（带手电筒与相册识码）、蓝牙扫附近 `KLCXKJ-Water`、上次/常用设备收藏、轻量一卡通/钱包余额卡、洗浴沉浸计时、屏幕常亮开关、误返回拦截、25 秒前台挤号检测，以及僵尸订单恢复与蓝牙遗留自动补结算。
- **宿舍洗衣机（小依 × 乐爽双平台）**：
  - **乐爽洗衣 / 烘干**：内置全校 **107 台设备 / 47 个楼层**（含 1区 / 2区 / 烘干机），支持常驻楼层置顶秒查、扫机器二维码（支持手电筒与相册选图）或输 6 位编号单查、本地内存快照秒开、本机生成机器付款二维码跳转微信支付与一键预约取衣闹钟；支持通过 8 路国内 GitHub 镜像同步只读配置后直连国内服务器查空闲，也支持可选绑定个人 `userId`。
  - **小依洗衣机**：绑定小依账号查询机器状态、剩余分钟、月卡与记录；支持联网与云端授信蓝牙近场启动，并可自动设置取衣闹钟提醒。
- **直饮水余额（亚都）**：按真实会员 `uid` 精准关联本人账号，实时查看钱包本金/赠送余额、水卡状态与分页消费流水，支持页内完善资料并引导至微信官方页充值。
- **宿舍电费（微后勤）**：**免登录直连**查询全校 6 区 / 66 栋 / 5,614 间宿舍剩余电量、近 30 天逐日用量，支持每日自动检查与低电量提醒。

### 学习与教务
- **课表与笔记**：周课表网格、跨节连排、单双周、课程颜色、课程笔记（作业 / 笔记 / 考点）与上课提醒。
- **教务同步**：内置统一身份认证登录，拉取正方教务真实课表；支持 Cookie 会话复用、后台课表变动检查、空闲教室、选课筛选与教材查询。
- **成绩与综测**：按学期查成绩，本机实时计算平均学分绩点与加权平均分；内置 2025 闽江口径综测折算器（德 20% / 智 65% / 体 5% / 美 5% / 劳 5%）。
- **学习通**：同步作业、考试、公告与签到；支持普通 / 签到码 / 定位直签与相机实时扫码签到；作业按课程聚合、错题按场次分组并支持标记「已掌握」。

### 地图、组件与体验
- **3D 校园地图**：112 栋建筑、472 个楼层、12,659 个真实房间、34,482 节点步行路网；支持 2D/3D 切换、搜索、室内平面、A* 步行导航、深链分享与课表联动。
- **桌面小组件（7 种尺寸）**：下一节课 4×2 / 迷你 2×2 / 今日课表横版 4×2 / 竖版 2×4 / 今明课表 / 本周课表 4×4 / 7 天全周课表；均支持液态玻璃装扮工坊（7 套预设、底色/透明度/圆角/光斑、相册磨砂底图、文字自适应反色、单组件独立换肤与一键刷新）。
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

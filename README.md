# MjuCampus · 闽江校园通

> 面向闽江大学学生的开源校园生活 App：课表、成绩、综测、学习通、**五平台驿站取件亮码、图书馆选座预约、宿舍洗浴、双平台宿舍洗衣机（小依 × 乐爽）、直饮水、免登录宿舍电费**、7 款液态玻璃小组件与 3D 校园地图——全部数据只留在本机。

[![Android](https://img.shields.io/badge/Android-8.0%2B-3DDC84?logo=android&logoColor=white)](https://developer.android.com)
[![Kotlin](https://img.shields.io/badge/Kotlin-2.0-7F52FF?logo=kotlin&logoColor=white)](https://kotlinlang.org)
[![Jetpack Compose](https://img.shields.io/badge/Jetpack-Compose-4285F4?logo=jetpackcompose&logoColor=white)](https://developer.android.com/jetpack/compose)
[![Version](https://img.shields.io/badge/Release-v0.21.4-0A84FF)](https://github.com/Yun1uo-07/Mju-tool/releases/latest)
[![License: MIT](https://img.shields.io/badge/License-MIT-yellow.svg)](LICENSE)

<p align="center">
  <img src="docs/shots/release-0.20.0.png" width="880" alt="MjuCampus v0.20.0 概览">
</p>

**开源仓库**：<https://github.com/Yun1uo-07/Mju-tool>  
**最新版本**：<https://github.com/Yun1uo-07/Mju-tool/releases/latest>  
**截图画廊**：<https://Yun1uo-07.github.io/Mju-tool/gallery/>  
**问题反馈**：<z772395@gmail.com>

---

## 本次更新 v0.21.0（对比 v0.20.0）

本版本聚焦**五大核心体验深度打磨**：新增淋浴完整账单流水（充值/消费/退款/月卡/洗衣）、推出图书馆原生交互可视化选座平面图、重构 3D 校园地图起点与高清沉浸式楼内导航、根治全 App 提醒不响问题并加入权限体检与 5 秒真闹钟自检、为乐爽洗衣机新增自定义倒计时与后台状态自动盯防提醒。与上一正式版 **v0.20.0** 的核心差异如下：

| 维度 | 上个版本（v0.20.0） | 当前版本（v0.21.0） |
| :--- | :--- | :--- |
| **宿舍洗浴订单** | 仅展示余额与单次洗浴结算弹窗 | **新增完整按月账单明细**：聚合消费、充值（含赠送与支付渠道）、退款、月卡与洗衣流水，顶部展示月度收支汇总与分类筛选，点击任意账单展开订单号、预扣额与交易详情 |
| **图书馆可视化选座** | 选座弹窗仅提供纯列表按钮 | **实时解析后端 `visualData` 绘制高清矢量平面图**：自动裁除四周空白，清晰呈现桌子、空闲/已占/已选座位与编号，支持双指缩放与拖拽；点击任意座位在下方卡片完整展示超长座位全名与行列状态，顶部支持 `平面图 / 列表` 一键切换 |
| **3D 地图与楼内导航** | 默认硬编码「北门」作起点；楼内 SVG 放缩发虚模糊、无房间分类筛选、缺少楼内引导入口 | **全面重构起点与高清楼内导航**：优先校内真实 GPS「我的位置」→ 记忆上次起点 → 快捷出发胶囊；导航靠近目标楼栋 `≤45m` 自动弹出「开启楼内导航」按钮；重构高对比度锐利矢量楼层图（随缩放自适应标签避让 + 双指捏合缩放 + `全部/教室/卫生间/楼梯` 筛选 + 青色虚线走廊引导） |
| **全 App 提醒引擎** | Android 14/15 未授精确闹钟时静默降级被国产系统 Doze 吞掉，且缺少自检入口 | **升级系统 `AlarmClock` 闹钟级调度**：新增 `USE_EXACT_ALARM` 与单色矢量通知小图标、防延迟丢单兜底；「我的 → 提醒设置」新增**提醒通道健康体检卡**（通知 / 精确闹钟 / 忽略电池省电一键直达）、下一次上课闹钟预览与**「5 秒真实闹钟测试」**按钮 |
| **乐爽洗衣结束提醒** | 仅支持按固定档位预估时间提醒，其他档位时长不透明 | **双模式结束提醒**：① 每台机器展开或付款弹窗支持 `25/35/45/60 分` 快捷胶囊与自定义分钟倒计时；② **「盯紧这台机器」轻量前台盯防服务**每 60 秒直连检测该机状态，一旦停止运行/恢复空闲立刻高优先级响铃震动提醒并自动停止服务 |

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
- **图书馆预约（`reserve.mju.edu.cn:7090`）**：自动复用教务统一身份认证无感登录并自动续期，原生查看 5 大场馆实时余位，支持**实时交互可视化选座平面图**（双指缩放/拖拽、点击看完整座位全称、`平面图/列表` 切换）、连续时段预约、取消 / 暂离 / 退座与扫码落座。
- **宿舍洗浴（趣智校园）**：支持密码 / 短信验证码登录与加密记住密码一键重登，内置**按月完整账单流水**（消费 / 充值 / 退款 / 月卡 / 洗衣 + 收支汇总），自动按设备类型分流 **4G 云端控阀**与 **BLE 蓝牙水表直连**（纯 Kotlin 签名与 `clData` AES 解密，零 `.so` 依赖）。
- **宿舍洗衣机（小依 × 乐爽双平台）**：
  - **乐爽洗衣 / 烘干**：内置全校 **107 台设备 / 47 个楼层**，支持常驻楼层置顶秒查、扫码/输号单查、微信直达付款码，以及**自定义倒计时闹钟 + 「盯紧这台机器」后台状态轮询提醒**（检测到停止运行/恢复空闲立刻高优先级响铃通知并自动停服务）。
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

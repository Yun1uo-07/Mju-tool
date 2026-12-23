# MjuCampus · 闽江校园通

> 面向闽江大学学生的开源校园生活 App：课表、成绩、综测、学习通、**五平台驿站取件亮码、图书馆选座与研讨空间预约、宿舍洗浴、校园充电桩、双平台宿舍洗衣机（小依 × 乐爽）、直饮水、免登录宿舍电费**、7 款液态玻璃小组件与 3D 校园地图——全部数据只留在本机。

[![Android](https://img.shields.io/badge/Android-8.0%2B-3DDC84?logo=android&logoColor=white)](https://developer.android.com)
[![Kotlin](https://img.shields.io/badge/Kotlin-2.0-7F52FF?logo=kotlin&logoColor=white)](https://kotlinlang.org)
[![Jetpack Compose](https://img.shields.io/badge/Jetpack-Compose-4285F4?logo=jetpackcompose&logoColor=white)](https://developer.android.com/jetpack/compose)
[![Version](https://img.shields.io/badge/Release-v0.21.7-0A84FF)](https://github.com/Yun1uo-07/Mju-tool/releases/latest)
[![License: MIT](https://img.shields.io/badge/License-MIT-yellow.svg)](LICENSE)

<p align="center">
  <img src="docs/shots/release-0.20.0.png" width="880" alt="MjuCampus v0.20.0 概览">
</p>

**开源仓库**：<https://github.com/Yun1uo-07/Mju-tool>  
**最新版本**：<https://github.com/Yun1uo-07/Mju-tool/releases/latest>  
**截图画廊**：<https://Yun1uo-07.github.io/Mju-tool/gallery/>  
**问题反馈**：<z772395@gmail.com>

---

## 本次更新 v0.21.7（对比 v0.21.6）

本版本重点升级**学习通错题本全链路体验**（补齐无标答/半对扣分错题与官方错题集、新增 OpenAI 兼容 AI 解答与 A4 PDF 批量导出），并修复**今日课表状态卡在「待上课」**及**官方解析混入网页 JS 代码**两处问题。与上一正式版 **v0.21.6** 的核心差异如下：

| 维度 | 上个版本（v0.21.6） | 当前版本（v0.21.7） |
| :--- | :--- | :--- |
| **学习通错题抓取与净化（修复）** | 无标准答案的错题/半对扣分题易被过滤、官方错题集未接入、部分作业缺 `answerId` 跳过，且最后一道题解析可能混入页面底部 `CozeBotSDK` / `html2canvas` 脚本代码 | **全面补全收录与三层净化**：接入官方错题集 + 扩大作业/考试分页 + 302 补拿 `answerId`/`openc` + 兼容 `TiMu`/`questionLi` 模板；支持「错/半对/得分小于满分」无标答错题收录；`CxHtml` 改为严格 `class` 属性词边界匹配并先剥离全部 `<script>`，本地旧缓存读取自动自愈 |
| **AI 错题解答（新增）** | 无 | **OpenAI 兼容协议直连**（内置 DeepSeek / 通义千问 / 硅基流动 / Gemini / OpenAI / 自定义预设），API Key 走系统 Keystore 加密仅存本机；支持连通性测试、单题一键 AI 解答与 2 路并发批量补答（本地缓存重扫不丢失） |
| **批量导出错题 PDF（新增）** | 仅支持 App 内查看 | **原生离线 A4 矢量中文 PDF 导出**：支持按当前筛选/未掌握/全部范围导出，提供 **完整解析版**（含 AI 解答与个人笔记）与 **刷题自测版**（答案汇总卷尾），支持保存文件与一键分享 |
| **错题本刷题增强（新增）** | 仅支持课程与来源筛选 | 新增关键词搜索、「未掌握 / 无标答 / 半对扣分 / AI 已解」筛选、**刷题遮挡自测模式**与单题个人笔记/补充答案 |
| **今日课表实时状态（修复）** | 课间、午休或放学后 `currentPeriod == 0`，已上完的课仍显示「待上课」 | 改为按当前分钟数与课程首尾时间精确比对，实时正确流转 **待上课 → 正在上课 → 已结束**（连堂课课间不闪烁，已结束自动淡化） |

> 完整更新说明与安装包下载见 [RELEASE_NOTES.md](RELEASE_NOTES.md) 或 [GitHub Releases](https://github.com/Yun1uo-07/Mju-tool/releases/latest)。

---

### 历史更新 v0.21.6（对比 v0.21.5）

| 维度 | 上个版本（v0.21.5） | 当前版本（v0.21.6） |
| :--- | :--- | :--- |
| **护眼主题与明暗模式（新增）** | 仅跟随系统深浅色，默认浅色极光光斑较亮较晃眼 | **默认切为柔和护眼「柔雾蓝」**（关闭斜向流光扫过），并在「我的 → 外观与护眼主题」内置 **跟随系统 / 始终浅色 / 始终深色** 切换，覆盖全部子页面并自动同步状态栏图标明暗 |
| **预设与自定义配色（新增）** | 仅桌面小组件支持调色 | 预设列表首位新增 **「自定义」**（支持彩虹色相/浓郁度/明度滑块 + `#RRGGBB` 精准 Hex 输入，自动派生同色系浅/深色阶与高对比度文字），并内置 **柔雾蓝 / 暖纸护眼 / 莫兰迪灰紫 / 森屿青绿 / 原版极光** 5 套预设、光斑浓度、卡片雾面遮罩与**一键同步主色到小组件** |
| **上课提醒准点率（修复）** | Android 11 及以下走 `setExactAndAllowWhileIdle`，Doze 与 MIUI 省电守护常顺延 5–15 分钟 | **全版本升级为 `AlarmManager.setAlarmClock()` 闹钟级唤醒**（免受 Doze 限流与对齐延迟），修复提前唤醒重复提醒与延迟文案不准，并新增 **「15 秒锁屏实测」**（通知直接显示实测误差秒数） |

---

### 历史更新 v0.21.5（对比 v0.21.4）

| 维度 | 上个版本（v0.21.4） | 当前版本（v0.21.5） |
| :--- | :--- | :--- |
| **宿舍洗浴（蓝牙水表）** | 旧版蓝牙三接口以 `android` 标识请求，服务端拦截导致「上次使用」及蓝牙开水报错「系统版本错误,请更新到最新版本」 | **同步 `linyu v3.2.2` 兼容修复**：蓝牙三接口覆写 `ios + 6.5.34` 标识（不改变签名与非蓝牙接口），全面恢复蓝牙水表开水、关水与结算 |
| **宿舍洗浴（4G 云端表）** | 连续用水 10~15 分钟 `queryUsing` 缓存提前过期回空时，可能误判自动关停 | **同步 4G 防误关兜底**：回空前查结算接口复核未结算预扣态；手动关阀始终按原订单号下发 `closeOrder` 并识别服务端已收口提示 |
| **校园充电桩（新增）** | 尚未接入校内电动自行车充电桩查询 | **新增「校园 → 宿舍生活 → 校园充电桩」**：内置 4 大片区 **23 台充电桩（230 口）**，默认 **0 登录免抓包**即可浏览/收藏/扫码查桩，任意桩卡片**一键拉起支付宝官方小程序实时页** |
| **实时空口与热更新（新增）** | 无 | **三模式数据源无缝切换**：支持零成本 GitHub Actions 定时快照（内置 4 路国内加速镜像容灾 + 一键 3 秒续期脚本）、自定义中转 API（附 Cloudflare Worker `/api/admin/token` 手机端热更新）以及折叠的个人只读 Cookie 模式 |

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
- **宿舍洗浴（趣智校园）**：支持密码 / 短信验证码登录与加密记住密码一键重登，内置**按月完整账单流水**（消费 / 充值 / 退款 / 月卡 / 洗衣 + 收支汇总），自动按设备类型分流 **4G 云端控阀**（含长时用水防误关兜底）与 **BLE 蓝牙水表直连**（纯 Kotlin 签名、`clData` AES 解密与服务端版本兼容，零 `.so` 依赖）。
- **校园充电桩（壹米快联）**：内置闽江学院 4 大生活区 **23 台充电桩（230 口）**，默认 **0 登录免抓包**即可浏览/收藏/扫码查桩并**一键直达支付宝官方小程序桩页**；支持零成本 GitHub Actions 国内多镜像实时空口快照、自定义中转 API（含口令热更新 Token）以及个人加密 Cookie 只读余额与账单。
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

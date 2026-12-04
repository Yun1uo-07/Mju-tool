# MjuCampus · 闽江校园通

> 面向闽江大学学生的校园生活 App：课表、成绩、综测、学习通通知、宿舍电费与 3D 校园地图，全部数据只留在本机。

[![Android](https://img.shields.io/badge/Android-8.0%2B-3DDC84?logo=android&logoColor=white)](https://developer.android.com)
[![Kotlin](https://img.shields.io/badge/Kotlin-2.0-7F52FF?logo=kotlin&logoColor=white)](https://kotlinlang.org)
[![Jetpack Compose](https://img.shields.io/badge/Jetpack-Compose-4285F4?logo=jetpackcompose&logoColor=white)](https://developer.android.com/jetpack/compose)
[![License: MIT](https://img.shields.io/badge/License-MIT-yellow.svg)](LICENSE)

**开源仓库**：<https://github.com/Yun1uo-07/Mju-tool>  
**问题反馈**：<z772395@gmail.com>  
**最新版本**：<https://github.com/Yun1uo-07/Mju-tool/releases/latest>

---

## 本次更新 v0.19.6

<img src="docs/shots/release-0.19.6.png" width="860" alt="MjuCampus v0.19.6">

- **桌面小组件装扮工坊**：5 个组件统一支持液态玻璃自定义，7 套一键预设 + 底色/透明度/圆角/光斑/描边/内层通透度全可调。
- **相册磨砂底图**：可选用自己的照片做组件背景，模糊强度与压暗蒙版可调，图片压缩后存应用私有目录。
- **单组件独立换肤**：桌面长按组件进入配置，只改这一个；删除组件自动清理覆盖配置与背景图。
- **组件内一键刷新**：右上角可选刷新按钮，点一下直接重画课表；缩放组件时按新宽高重新渲染底图。

---

## APP 界面

<table>
  <tr>
    <td align="center"><img src="docs/shots/app/schedule.png" width="240"><br><sub>课表</sub></td>
    <td align="center"><img src="docs/shots/app/notices.png" width="240"><br><sub>通知中心</sub></td>
    <td align="center"><img src="docs/shots/app/notes.png" width="240"><br><sub>笔记</sub></td>
    <td align="center"><img src="docs/shots/app/profile.png" width="240"><br><sub>我的</sub></td>
  </tr>
  <tr>
    <td align="center"><img src="docs/shots/app/grades.png" width="240"><br><sub>成绩与绩点</sub></td>
    <td align="center"><img src="docs/shots/app/comprehensive.png" width="240"><br><sub>综测计算</sub></td>
    <td align="center"><img src="docs/shots/app/electricity.png" width="240"><br><sub>宿舍电费</sub></td>
    <td align="center"><img src="docs/shots/app/about.png" width="240"><br><sub>关于、开源与隐私</sub></td>
  </tr>
  <tr>
    <td align="center" colspan="2"><img src="docs/shots/app/map.png" width="300"><br><sub>校园地图（2D 建筑分类 · 搜索 · 定位）</sub></td>
    <td align="center" colspan="2"><img src="docs/shots/app/update.png" width="300"><br><sub>检查更新（自动下载并安装）</sub></td>
  </tr>
  <tr>
    <td align="center" colspan="2"><img src="docs/shots/app/widget-studio.png" width="300"><br><sub>桌面小组件装扮工坊</sub></td>
    <td align="center" colspan="2"><img src="docs/shots/app/widget-home.png" width="300"><br><sub>桌面上的液态玻璃组件</sub></td>
  </tr>
</table>

## 校园地图

<table>
  <tr>
    <td align="center"><img src="docs/shots/campus-3d.png" width="420"><br><sub>3D 校园沙盘</sub></td>
    <td align="center"><img src="docs/shots/indoor-3f.png" width="420"><br><sub>室内楼层与房间</sub></td>
  </tr>
  <tr>
    <td align="center"><img src="docs/shots/route.png" width="420"><br><sub>步行导航</sub></td>
    <td align="center"><img src="docs/shots/schedule.png" width="420"><br><sub>课表联动</sub></td>
  </tr>
  <tr>
    <td align="center" colspan="2"><img src="docs/shots/courts.png" width="860"><br><sub>实验实训大楼球场（6 片篮球场 · 8 片排球场 · 12 片羽毛球场 · 5 片网球场）</sub></td>
  </tr>
</table>

更多验收截图可查看 [验收联系表](docs/shots/verify-contact-sheet.png)。

## 功能

- **课表**：周课表网格、跨节连排、单双周、课程颜色、课程笔记（作业 / 笔记 / 考点）、桌面小组件「下一节课」。
- **教务同步**：内置统一身份认证登录，拉取正方教务真实课表；支持 Cookie 会话复用、后台变动检查与上课提醒。
- **成绩与绩点**：按学期查询成绩，本机计算平均学分绩点、加权平均分、总学分与已获学分。
- **综测计算**：按 2025 闽江口径（德育 20% / 智育 65% / 体育 5% / 美育 5% / 劳育 5%）录入 A–E 分项并实时折算。
- **学习通**：登录后同步作业、考试、签到与公告；签到支持普通 / 签到码 / 定位直签，**扫码直接开相机实时解码**（动态二维码也能扫），手势与拍照走页内 WebView（已补文件上传、定位与相机权限）；作业按课程聚合、点开即作答，提交后自动回刷状态；考试列表保留已结束场次；**错题按「课程 · 哪次作业/考试」分组**，逐题带题号、题型、分值、我的答案、正确答案与解析，可标记「已掌握」。
- **宿舍电费**：绑定房间、每日自动查询、低电量提醒；房间选择器列出全部 5,614 间房并支持按楼层筛选；支持导入自己的微信会话（默认不内置共享会话），导入后每 6 小时自动保活。
- **应用内更新**：设置页「检查更新」直接读取 GitHub Releases，发现新版本自动下载 APK 并拉起系统安装器，安装包在下次启动时自动清理。
- **校园地图**：112 栋建筑、472 个楼层、12,659 个真实房间、34,482 节点步行路网；支持 2D/3D、搜索、室内平面、A* 导航、深链分享与课表联动（周次由 Kotlin `Weeks.parse` 统一算好下发，单双周、全角连字符、13/14 节与周日课程都不会漏）。
- **Liquid Glass UI**：动态渐变、毛玻璃卡片、胶囊按钮、浮动底栏与大标题排版，支持深色 / 浅色主题。
- **桌面小组件**：5 种尺寸（下一节课 4×2 / 迷你 2×2 / 今日课表横版 4×2 / 竖版 2×4 / 本周课表 4×4），支持液态玻璃装扮：7 套预设、底色与透明度、圆角、光斑、相册磨砂底图、文字自适应反色、单组件独立换肤与组件内一键刷新。

## 快速开始

### 环境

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
# 然后：
./gradlew :app:assembleDebug        # macOS / Linux
gradlew.bat :app:assembleDebug      # Windows
```

产物：`app/build/outputs/apk/debug/app-debug.apk`，安装：

```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Release 构建：

```bash
./gradlew :app:assembleRelease
```

> Release 默认不启用共享电费会话（`whq.useShared=false`）。需要签名时，按 [docs/BUILD.md](docs/BUILD.md) 配置 `keystore.properties`。

## 校园地图网页版

`web/` 是可独立部署的静态站点，不依赖后端：

```bash
python -m http.server 8788 --directory web
# 打开 http://127.0.0.1:8788/
```

部署到 GitHub Pages 见 [docs/DEPLOY.md](docs/DEPLOY.md)。地图数据、数据生成脚本与验收脚本都在仓库中：

```bash
node tools/verify.mjs                 # 34 项断言 + 10 张截图
python tools/contact_sheet.py         # 拼接验收联系表
```

## 隐私

- 教务密码 / 会话、学习通与微后勤 Cookie 使用 Android Keystore + AES-GCM 加密，仅存本机 `mju_secure`，不上传任何服务器。
- 备份文件只包含课表与笔记，不包含密码、Cookie 或账号。
- 仓库不包含任何真实账号、学号、手机号、会话 Cookie 或同学名单；示例数据均为脱敏演示数据。
- 详细说明见 [docs/PRIVACY.md](docs/PRIVACY.md)。

## 目录结构

```
app/                 Android 客户端（Kotlin + Jetpack Compose）
  src/main/java/     data / ui / widget / sync / notify
  src/main/assets/   内置 Web 地图与离线数据
web/                 校园地图静态站点（MapLibre GL）
map-data/            地图原始数据
tools/               构建、打包、验收与部署脚本
docs/                构建 / 部署 / 隐私 / 地图文档与截图
```

## 开源与反馈

本项目以 [MIT License](LICENSE) 开源，欢迎 Issue、PR 与 Star。

- App 内入口：**我的 → 关于与隐私 → GitHub 开源仓库 / 反馈邮箱**
- GitHub：<https://github.com/Yun1uo-07/Mju-tool>
- 邮箱：<z772395@gmail.com>
- 发布页：<https://github.com/Yun1uo-07/Mju-tool/releases>

## 致谢

- 参考项目：[new-school-sdk](https://github.com/f3ngka0/new-school-sdk)
- 校园地图数据来自学校公开地图接口，仅用于学习与个人使用
- 所有贡献者与测试同学

> 本项目为非官方项目，与闽江大学官方无关。

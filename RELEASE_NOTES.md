# MjuCampus v0.19.5

<img src="https://raw.githubusercontent.com/Yun1uo-07/Mju-tool/main/docs/shots/release-0.19.5.png" width="820" alt="MjuCampus v0.19.5">

> 本次更新相对 **v0.19.4**，只列出本次改动。

## 修复

- **宿舍电费房间选择器补全楼层**：去掉 `limit = 60` 的截断，3区2A 等楼栋现在能完整显示 1–6 楼全部房间；选择楼栋后新增「全部楼层 / 1楼…6楼」筛选，并显示「共 N 间 / N 层」。
- **地图在 OriginOS / vivo 上的红色 JS 提示**：过滤 Chromium 的 `Ignored attempt to cancel a touchmove event with cancelable=false` 等非致命控制台警告，真正的 JS 异常仍会显示；MapLibre 画布补充 `touch-action:none`，减少系统手势和地图拖动抢事件。

## 新增

- **电费会话自动保活**：保存/导入 `PHPSESSID` 后，App 每 6 小时自动请求一次电费页续期；开机、App 启动和更换 Cookie 后自动排程，清除 Cookie 时自动停止。减少会话闲置一天就失效的情况。
- **应用内检查更新**：入口在「我的 → 关于、开源与隐私 → 检查更新」。发现 GitHub Releases 有新版本后自动下载 APK，完成后直接打开系统安装器；安装包缓存在 `cacheDir/updates`，下次启动 App 会自动清理旧包。

## 安装

下载 `MjuCampus-v0.19.5-debug.apk` 安装即可（Android 8.0+）。首次安装更新包时，系统会要求允许「安装未知应用」。

# 闽江学院充电桩：零成本 GitHub Actions 定时快照方案（免服务器、免域名）

无需购买服务器或域名，利用本仓库自带的 GitHub Actions 每 5 分钟采集一次全校 23 台充电桩的**只读空口状态**，推送到单提交孤立分支 `charger-data`（绝不膨胀仓库体积），并自动刷新 jsDelivr 国内边缘缓存。

## 1. 首次启用（只需 1 分钟）

1. 在电脑微信中打开任意闽江学院充电桩页面，按 `F12` 在控制台执行：
   ```js
   copy(document.cookie)
   ```
2. 在本仓库根目录运行一键配置脚本（或在 GitHub 仓库 `Settings -> Secrets and variables -> Actions` 新建名为 `CHARGER_JWT` 的 Secret）：
   ```powershell
   .\tools\charger-snapshot\update_token.ps1
   ```
3. 脚本会自动提取纯 JWT、更新 `CHARGER_JWT` Secret，并立刻触发 `.github/workflows/charger-snapshot.yml` 生成 `charger-data` 分支下的 `status.json`。

## 2. Token 到期后 3 秒热更新

当 `www.washpayer.com` 的登录态过期（返回 401）时，不需要改任何代码或重新发版 App：

```powershell
.\tools\charger-snapshot\update_token.ps1
```

直接粘贴新复制的 `document.cookie` 或 JWT 回车即可自动更新 Secret 并刷新全校快照。

## 3. App 端国内加速读取链路

App 已内置多镜像自动容灾（顺序切换，不依赖科学上网）：
1. `https://cdn.jsdelivr.net/gh/Yun1uo-07/Mju-tool@charger-data/status.json`（工作流每次推送后自动调 `purge.jsdelivr.net` 刷新缓存）
2. `https://fastly.jsdelivr.net/gh/Yun1uo-07/Mju-tool@charger-data/status.json`
3. `https://ghfast.top/https://raw.githubusercontent.com/Yun1uo-07/Mju-tool/charger-data/status.json`
4. `https://raw.githubusercontent.com/Yun1uo-07/Mju-tool/charger-data/status.json`

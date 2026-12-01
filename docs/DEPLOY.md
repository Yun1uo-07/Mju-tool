# 部署指南

## 1. 校园地图网页版

`web/` 是纯静态站点（ES Module + MapLibre GL），不需要 Node 构建步骤，也不需要后端。

### 本地预览

```bash
python -m http.server 8788 --directory web
# http://127.0.0.1:8788/
```

也可以用：

```bash
npx serve web
```

> 不能直接双击 `index.html`：ES Module 与 `fetch` 需要 HTTP 源。

### GitHub Pages

仓库内置 `.github/workflows/pages.yml`：

1. 打开 GitHub 仓库 **Settings → Pages**；
2. **Build and deployment → Source** 选择 **GitHub Actions**；
3. 推送到 `main` 后，工作流会发布 `web/`；
4. 发布地址：`https://<owner>.github.io/Mju-tool/`。

### 任意静态托管

把 `web/` 整个目录上传到 Nginx、Cloudflare Pages、Vercel、Netlify 或对象存储即可。需要保证：

- `index.html` 作为默认首页；
- `.js` / `.json` / `.geojson` 的 MIME 类型正确；
- 不启用会改写相对路径的 SPA 回退规则。

## 2. Android APK

### 本地构建

见 [BUILD.md](BUILD.md)。常用命令：

```bash
./gradlew :app:assembleDebug
```

### GitHub Actions

`.github/workflows/android-release.yml` 在推送 `v*` 标签时自动构建 Debug APK，并上传到对应的 GitHub Release。

发布新版本：

```bash
git tag v0.16.3
git push origin v0.16.3
```

如果配置了签名 Secrets（`KEYSTORE_BASE64`、`KEYSTORE_PASSWORD`、`KEY_ALIAS`、`KEY_PASSWORD`），工作流会构建签名的 Release APK；否则回退到 Debug APK。

### 手动发布

```bash
gh release create v0.16.3 \
  app/build/outputs/apk/release/app-release.apk \
  --title "MjuCampus v0.16.3" \
  --notes "更新说明"
```

## 3. 数据与验收工具

```bash
# 生成地图数据（需要 map-data/ 原始数据；部分脚本需要维护者本地的 _ref 抓取缓存）
python tools/pack_web_geo.py
python tools/pack_web_data.py
python tools/build_indexes.py
python tools/reclassify.py

# 端到端验收：34 项断言 + 10 张截图
node tools/verify.mjs
python tools/contact_sheet.py
```

便捷脚本：

```powershell
.\tools\serve_web.ps1 -Port 8788          # 本地预览 web/
.\tools\build_apk.ps1 -Configuration Release  # 构建并复制 APK 到 dist/
```

`tools/verify.mjs` 通过 Chrome DevTools Protocol 驱动无头 Chrome。若 Chrome 不在默认位置，设置：

```powershell
$env:CHROME_PATH = "C:\Program Files\Google\Chrome\Application\chrome.exe"
$env:OUT_DIR = "_build/verify"
node tools/verify.mjs
```

## 4. 版本与发布检查清单

- [ ] 更新 `app/build.gradle.kts` 的 `versionCode` / `versionName`
- [ ] 运行 `./gradlew :app:testDebugUnitTest`
- [ ] 运行 `node tools/verify.mjs`（34/34 通过）
- [ ] 确认 `whq.useShared` 未启用
- [ ] 检查仓库无账号、Cookie、学号、手机号
- [ ] 打标签并创建 GitHub Release

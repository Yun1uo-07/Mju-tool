# 构建指南

## 环境要求

| 组件 | 版本 |
| --- | --- |
| JDK | 17 或更高 |
| Android SDK | Platform 35、Build-Tools 35 |
| Gradle | 8.9（仓库自带 Wrapper） |
| Android Gradle Plugin | 8.7.3 |

## 配置 SDK

复制示例配置并修改 `sdk.dir`：

```bash
cp local.properties.example local.properties
```

Windows 示例：

```properties
sdk.dir=C\:\\Users\\你的用户名\\AppData\\Local\\Android\\Sdk
```

`local.properties` 已在 `.gitignore` 中，不会被提交。

## 常用命令

```bash
# Debug APK
./gradlew :app:assembleDebug

# Release APK（未配置签名时为 unsigned）
./gradlew :app:assembleRelease

# 单元测试
./gradlew :app:testDebugUnitTest

# 清理
./gradlew clean
```

Windows 使用 `gradlew.bat` 替代 `./gradlew`。

产物位置：

- Debug：`app/build/outputs/apk/debug/app-debug.apk`
- Release：`app/build/outputs/apk/release/app-release.apk`

## Release 签名

1. 生成 keystore（不要提交到仓库）：

```bash
keytool -genkeypair -v \
  -keystore keystore/mju-release.jks \
  -alias mju \
  -keyalg RSA -keysize 2048 -validity 10000
```

2. 在项目根目录创建 `keystore.properties`（已忽略）：

```properties
storeFile=keystore/mju-release.jks
storePassword=你的密码
keyAlias=mju
keyPassword=你的密码
```

3. 重新执行 `./gradlew :app:assembleRelease`，Gradle 会自动启用签名配置。

## 共享电费会话（默认关闭）

`app/build.gradle.kts` 默认不读取 `whq.sharedCookie`。只有同时设置：

```properties
whq.useShared=true
whq.sharedCookie=你的只读会话
```

才会把共享会话写入 APK。公开 Release 不建议启用；每位用户应使用自己的账号或会话。

## 常见问题

- **SDK 路径错误**：检查 `local.properties` 的 `sdk.dir`，Windows 路径需要转义反斜杠。
- **JDK 版本错误**：确认 `JAVA_HOME` 指向 JDK 17+，再执行 `./gradlew --version`。
- **依赖下载慢**：项目已配置阿里云 Maven 镜像；仍失败时可检查网络或代理。
- **地图空白**：地图必须通过 HTTP 打开，不能直接双击 `index.html`；Android 端已用 `WebViewAssetLoader` 处理。

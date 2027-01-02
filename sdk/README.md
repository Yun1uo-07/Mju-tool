# Mju Campus Modular Libraries (`sdk/` & `core/`)

将闽江校园通的核心校内协议、生活服务与设计系统拆分为独立模块：**11 个零 Android 依赖的纯 Kotlin/JVM SDK 库**（统一支持 `maven-publish` 发布至本地 Maven 仓库，可直接复用于 CLI / 后端 / 其他客户端），以及 1 个独立的 Compose LiquidGlass 设计系统 Android Library（`:core:design`）。

## 模块清单与依赖关系

```text
:core:design              # 独立 Android Library：LiquidGlass 主题引擎、AppAppearance 配色模型、CodeDisplay、CampusWebShell
:sdk:core                 # 共享 OkHttp 连接池、300ms 每主机限流、校内域名安全白名单、硬上限字节读
 ├── :sdk:cas             # 统一身份认证（Apereo CAS 裸 RSA、Service Ticket、OAuth2 Code、教务会话）
 │    └── :sdk:passcode   # 校园通行码（CAS 302 Set-Cookie 接力、个人资料、15s 动态码、证件照、MjuPassCodeSdk）
 ├── :sdk:jwgl            # 正方教务协议（课表/实践课、成绩与绩点引擎、考试、学籍、空教室、选课、教材、校历/周次）
 ├── :sdk:chaoxing        # 超星学习通协议（AES 直连登录、通知、签到、课程/作业/考试/错题 HTML 解析与考试合并）
 │    └── :sdk:ai         # 通用 OpenAI Chat Completions 兼容错题解答客户端与服务商预设
 ├── :sdk:library         # 图书馆预约系统（SpringBlade OAuth2 令牌交换/续期、座位平面图、场馆与研讨空间申请）
 ├── :sdk:electricity     # 微后勤宿舍电费只读查询（余额、近 30 天逐日用量）
 ├── :sdk:water           # 亚都直饮水账号检索、余额与钱包流水
 ├── :sdk:charger         # 壹米快联校园充电桩只读状态、镜像快照与多格式凭证解析
 └── :sdk:laundry         # 乐爽洗衣机状态查询、价目与订单控制协议
```

## 快速调用示例

```kotlin
// 1. 校园通行码（一行认证并拿动态码）
val passSdk = com.mju.sdk.passcode.MjuPassCodeSdk()
val login = passSdk.login(username = "学号", password = "密码")
val nextQr = passSdk.refreshQrcode(login.session)

// 2. 正方教务课表 & 成绩（纯 JVM，无需 Android）
val cookie = com.mju.sdk.cas.MjuCasClient().login("学号", "密码")
val jwgl = com.mju.sdk.jwgl.JwglxtClient()
val schedule = jwgl.fetchScheduleAutoWithSession(cookie, "2026", "3")
val grades = jwgl.fetchGrades(schedule.cookie, listOf(com.mju.sdk.jwgl.TermSpec(2026, 1)))
val summary = com.mju.sdk.jwgl.GradeCalculator.summarize(grades)

// 3. 超星学习通 + AI 错题解答（纯 JVM，无需 Android）
val cxLogin = com.mju.sdk.chaoxing.ChaoxingLoginClient().login("手机号", "密码")
if (cxLogin is com.mju.sdk.chaoxing.ChaoxingLoginResult.Success) {
    val notices = com.mju.sdk.chaoxing.ChaoxingClient().fetchNotices(cxLogin.cookie, "2026")
    val signs = com.mju.sdk.chaoxing.SignClient().fetchSignTasks(cxLogin.cookie)
}
```

## 独立构建、测试与本地 Maven 发布（无需 Android SDK）

```powershell
# 运行全部 11 个纯 Kotlin SDK 单测
.\gradlew.bat :sdk:core:test :sdk:cas:test :sdk:passcode:test :sdk:jwgl:test :sdk:chaoxing:test :sdk:library:test :sdk:ai:test :sdk:electricity:test :sdk:water:test :sdk:charger:test :sdk:laundry:test

# 发布全部 11 个 SDK（含 sources.jar 与 POM）到本地 Maven 仓库 (~/.m2/repository/com/mju/sdk/)
.\gradlew.bat publishToMavenLocal
```

发布后，任意外部 Kotlin/JVM/Android 项目即可直接依赖：

```kotlin
repositories { mavenLocal(); mavenCentral() }
dependencies {
    implementation("com.mju.sdk:passcode:1.0.0")
    implementation("com.mju.sdk:jwgl:1.0.0")
    implementation("com.mju.sdk:chaoxing:1.0.0")
}
```

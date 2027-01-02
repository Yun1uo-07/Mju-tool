# 闽江校园通的界面与业务分工

Android 客户端采用 **多模块纯 JVM SDK + 独立设计系统库 + 分域 Repository 门面 + `:app` 壳工程** 分层架构。无 Android 依赖的校内协议与生活服务客户端已抽离至根目录 `sdk/` 下的 11 个独立纯 Kotlin 库（`:sdk:core`、`:sdk:cas`、`:sdk:passcode`、`:sdk:jwgl`、`:sdk:chaoxing`、`:sdk:library`、`:sdk:ai`、`:sdk:electricity`、`:sdk:water`、`:sdk:charger`、`:sdk:laundry`，统一支持 `publishToMavenLocal`），LiquidGlass 主题引擎与通用视觉/WebView 壳组件已抽离至独立 Android Library `:core:design`（详见 `sdk/README.md`）。`:app` 内的 `AppRepository` 作为统一门面，将本地持久化按业务域委托给 `data/repo/` 下的 5 个独立存储协作者（`ScheduleRepository`、`AcademicRepository`、`ChaoxingRepository`、`CampusServicesRepository`、`AppearanceWidgetRepository`），Compose 页面只收集状态并分发操作。`ArchitectureTest` 自动扫描所有 `:app` 分层及 `sdk/` 源码，硬性守护“页面不直连网络/SDK”与“纯 JVM SDK 零 Android 依赖”两条架构红线。

下文相对路径均从 `app/src/main/java/com/mju/campus/` 开始。`ui/AppRoot.kt` 负责导航和分发依赖。`ui/MainViewModel.kt` 负责创建和释放功能对象、触发旧版凭据迁移。新页面只接收它实际使用的功能对象、状态和回调。

## 用考试页看一条完整调用

`ui/exams/ExamsScreen.kt` 在页面恢复时通知 `feature/academic/ExamSchedule.kt`，点击同步和选择学期也由它处理。它先取指定学期缓存，再决定是否访问教务。`UniversityExams` 用 `JwglSessionManager` 取得当前登录会话，通过 `data/jwglxt/StudentQueries.kt` 和 `JwglxtStudyClient.kt` 查询。响应经过权限、学期及分页完整性检查，成功后再写入 `AppRepository`。页面只展示返回的 `ExamState`。

查询学期归考试页面所有，不会偷偷改动课表学期。学年、学期的显示值与接口值由 `data/TermSpec.kt` 统一换算。第一、第二和短学期的教务参数分别为 `3`、`12` 和 `16`。端点返回 HTTP 200 时仍可能包含登录页、拒绝访问消息或错误数据。仅成功解析的空表能显示“暂未查到考试”。刷新失败保留上次有效结果与时间，未确定日期的科目仍在列表中。

## 状态和副作用归谁

| 负责位置 | 边界 |
| --- | --- |
| `ui/` | 渲染、用户输入、页面导航、申请 Android 权限，向功能对象传递操作。 |
| `feature/academic`、`feature/schedule`、`feature/classroom` | 登录过程、成绩与考试、课表同步、手工课与日历、空教室查询和分页。 |
| `feature/charger`、`electricity`、`water`、`washer`、`shower` | 设备状态和时效、读数、会话、蓝牙交互、订单状态与防重复提交。设备驱动和网络客户端代码位于 `data/`。 |
| `feature/study`、`settings`、`update`、`campus` | 学习通会话和任务、偏好、应用更新、校园首页所需的状态汇总。 |
| `data/` | HTTP 请求、响应映射、持久化与本地凭据。取件码和图书馆保留现有的 `PickupController` 和 `ReserveController`，页面直接接收对应对象。 |
| `platform/web`、`platform/location` | WebView、网页返回值、位置与生命周期适配。这里允许依赖 Android 和 Compose。普通功能逻辑不依赖这些网页控件。 |
| `notify`、`sync`、`widget` | 系统通知、后台触发与桌面卡片。前后台刷新课表共同调用 `TimetableRefresh`。 |

## 换界面时要保住的行为

**时效和缓存。** 考试在进入或恢复页面时判断缓存是否已满 5 分钟，手动同步直接查，失败后的自动重试间隔为 1 分钟。这里没有持续的 5 分钟轮询。课表前台检查采用所选学期最后成功时间，阈值为 12 小时。后台自动检查启用后，系统闹钟目标间隔约 3 小时，实际时间受系统调度影响。前后台共用 3 分钟的最短尝试间隔。充电桩直查按 60 秒判断时效，中转快照使用服务端给出的有效期并设置上限。过期数据不计为实时空闲。

**账号和并发。** `AcademicSessionLock` 将登录切换与本地提交串行处理，网络等待不占用这把锁。账号切换后，旧请求不能写入新账号。原账号存在、教务没有返回学号且无法确认原会话时，保留原记录并提示重新登录。确认切换时清理教务同步数据，保留手工课程和成绩。课表、成绩和考试分别记录同步状态。手工录入或登录成功都不会假装已成功拉取新数据。

**网页。** 教务登录、图书馆和空教室共用 `CampusPageClient` 区分页面加载成功和错误页。空教室内嵌查询与可见网页都由 `ClassroomPortal` 处理。网页登录页只在匹配的来源上接收对应结果，取消或离开页面后释放资源。取件验证结果随发起窗口返回。不能在页面中复制请求脚本、解密凭据或全局清除所有网站的 Cookie。

**有实际后果的操作。** 付费操作单独确认，乐爽订单请求结果不明时保留待核对状态。设备、价格发生变化需要重新确认。更新包签名不同或无法确认时，不启动安装器。正常更新仍需系统安装界面确认。

## 如何验证

使用 JDK 17 与 Android SDK 35，在工程根目录执行以下 Gradle 任务。业务测试使用构造数据，无需校园账号、真实订单和硬件。

```powershell
.\gradlew.bat :app:testDebugUnitTest :app:assembleDebug :app:lintDebug
```

`app/src/test/java/com/mju/campus/feature/architecture/ArchitectureTest.kt` 扫描源码，检查页面直接依赖网络、凭据、蓝牙和总 ViewModel 的情况，并检查 `data` 与 `feature` 层是否反向依赖界面。它覆盖已知的引用方式，不能替代编译器模块隔离或运行时测试。功能测试放在同目录树的对应功能包下。个人响应、登录信息和临时回放入口不进入源码。

## 当前边界

同一模块内仍有共享的 `AppRepository` 和 Android 系统服务。部分功能类需要应用上下文。网页适配器和页面仍通过主题、Activity 返回值等 Android 类型连接。此处的分离以能独立测试业务规则、复用同一份数据更换界面为目标。

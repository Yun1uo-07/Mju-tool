# 隐私说明

## 个人凭据只留在本机

闽江校园通坚持**零密码留存**底线：所有涉及个人账号密码、会话 Cookie、Token 与用户自配 AI Key 的数据全部在设备本地加密存储，绝不上传至项目组或任何第三方服务器。

| 数据 | 存储位置 | 是否上传 |
| --- | --- | --- |
| 教务密码 / 会话 Cookie | Android Keystore + AES-GCM（`mju_secure`，排除云备份） | 否 |
| 学习通 Cookie / 可选记住密码 | Android Keystore + AES-GCM（`mju_secure`，排除云备份） | 否 |
| 校园通行码会话 | Android Keystore + AES-GCM（`mju_secure`，排除云备份） | 否 |
| 五平台驿站（菜鸟/拼多多/京东/顺丰/如意邻里）凭据 | Android Keystore + AES-GCM（`mju_secure`，排除云备份） | 否 |
| 图书馆选座 OAuth 令牌 | Android Keystore + AES-GCM（`mju_secure`，排除云备份） | 否 |
| 趣智校园洗浴会话（`loginCode`）与可选记住密码 | Android Keystore + AES-GCM（`mju_secure`，排除云备份） | 否 |
| 小依洗衣机会话 Token / 乐爽洗衣凭据 | Android Keystore + AES-GCM（`mju_secure`，排除云备份） | 否 |
| 用户自配 AI 模型 API Key | Android Keystore + AES-GCM（`mju_secure`，排除云备份） | 否 |
| 课表、成绩、笔记、综测与偏好设置 | 本机 DataStore（`mju_prefs`）/ 应用私有目录 | 否（仅在用户主动导出或系统启用设备备份时按系统规则同步） |
| 手动备份文件 | 用户手动选择的本地导出 JSON（不含任何凭据） | 否 |

## 网络请求与直连域名

客户端默认仅直连完成对应校园功能所必需的官方服务域名，不经过项目组中转个人凭据：

- **教务与统一认证**：`authserver.mju.edu.cn`、`jwgl.mju.edu.cn`
- **校园通行码**：`doorwx.mju.edu.cn`、`doorwxoa.mju.edu.cn`
- **图书馆选座与研讨预约**：`reserve.mju.edu.cn`
- **超星学习通**：`passport2.chaoxing.com`、`notice.chaoxing.com`、`i.chaoxing.com`、`mooc1.chaoxing.com`、`mobilelearn.chaoxing.com` 等官方域
- **五平台驿站取件**：淘宝菜鸟、拼多多、京东、顺丰、如意邻里（圆通）各自官方登录与取件接口
- **宿舍生活服务**：
  - `v3-api.china-qzxy.cn`：趣智校园宿舍洗浴（登录、余额、设备信息、开关阀与结算）
  - `qtx2015.com`：小依宿舍洗衣机（登录、设备状态、联网与云端授信蓝牙启动）
  - `applet.cooleasy.net`：乐爽宿舍洗衣机 / 烘干机国内直连空闲查询（可选经内置 GitHub 加速镜像同步只读查询配置后加密保存在本机 `mju_secure`，付款与充值统一在微信官方完成）
  - `www.washpayer.com`：校园充电桩只读空口查询（支持免登快照或一键跳转支付宝官方小程序）
  - `water.admin.yadujingshui.com`：亚都直饮水个人账号只读查询（余额与流水；充值统一跳转微信官方页）
  - `www.weihouqin.cn`：微后勤宿舍电费免登录只读查询（仅查电量与用量，不涉及登录或充值）
- **AI 错题解答（可选）**：仅在用户主动配置后直连其选择的 OpenAI 兼容服务商（如 DeepSeek、通义千问、硅基流动、Gemini、OpenAI 或自建端点）；本校共享 RAG 题库默认地址留空，仅在用户主动配置服务端点时才请求且仅传输脱敏题干与选项，绝不携带学号或个人作答。
- **应用更新**：`github.com` 及内置 GitHub Release 加速镜像，仅在用户点击「检查更新」时获取最新版本信息与 APK，并在安装前强制校验签名证书 SHA-256。
- **3D 校园地图**：地图数据已完整内置在 APK / `web/` 中，不依赖在线地图服务。
- **明文 HTTP 最小化白名单**：App 全局默认禁用明文 HTTP（`cleartextTrafficPermitted="false"`），仅对校方/厂商服务端尚未支持 HTTPS 的 4 个必要域名（`jwgl.mju.edu.cn`、`reserve.mju.edu.cn`、`doorwx.mju.edu.cn` / `doorwxoa.mju.edu.cn`、`water.admin.yadujingshui.com`）放行。

## 开源云端微服务说明（`backend/`）

仓库开源了可选部署的云端协同微服务（`backend/`），用于免登公共校园信息缓存（充电桩、电费、洗衣机空闲、校历）与匿名共享复习题库。其中下载统计接口仅在内存中对访问者做加盐单向哈希后写入 HyperLogLog 估算去重下载量，不记录原始 IP 或任何个人账号。客户端默认不内置或写死任何私有服务器 IP。

## 凭据与权限最小化

- 使用 Android Keystore 生成不可导出的 256 位 AES 密钥，对所有敏感会话与密码做 AES-GCM 加密，独立存储于 `mju_secure`，并在 `backup_rules.xml` 与 `data_extraction_rules.xml` 中显式排除云备份与设备迁移；
- 趣智洗浴解绑仅清除本机密文，不调用远端退出接口，避免影响用户在官方小程序中的登录态；遇到会话失效（挤号）绝不自动重试密码登录；
- 所有敏感权限均按需动态申请：
  - **蓝牙（`BLUETOOTH_SCAN` 声明 `neverForLocation`、`BLUETOOTH_CONNECT`）**：仅在使用蓝牙水表/洗衣机时申请；
  - **相机（`CAMERA`）**：仅在扫码签到或扫描宿舍设备码时申请；相册选图识码走系统 `PickVisualMedia`，不申请存储权限；
  - **定位（`ACCESS_FINE_LOCATION` / `ACCESS_COARSE_LOCATION`）**：仅在用户主动发起学习通定位签到时申请；
  - **日历（`READ_CALENDAR` / `WRITE_CALENDAR`）**：仅在用户点击「同步到系统日历」时申请；
  - **通知与精确闹钟（`POST_NOTIFICATIONS` / `SCHEDULE_EXACT_ALARM` / `USE_EXACT_ALARM`）**：仅在开启上课提醒、笔记提醒或洗衣完成提醒时使用；
  - **应用内安装（`REQUEST_INSTALL_PACKAGES`）**：仅在用户主动点击检查更新并确认安装经签名校验的新版 APK 时使用。

## 仓库与示例数据

公开仓库不包含任何真实学号、姓名、手机号、Cookie、Token、密码、私人服务器 IP 或个人消费/电费记录。`web/data/schedule.json`、单元测试夹具与宣传展示图均为脱敏演示素材。

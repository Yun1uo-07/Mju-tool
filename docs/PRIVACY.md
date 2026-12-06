# 隐私说明

## 数据只留在本机

闽江校园通不设自建后端服务器，也不收集任何统计、设备标识或使用行为数据。

| 数据 | 存储位置 | 是否上传 |
| --- | --- | --- |
| 教务密码 / 会话 Cookie | Android Keystore + AES-GCM（`mju_secure`，排除云备份） | 否 |
| 学习通 Cookie | Android Keystore + AES-GCM（`mju_secure`，排除云备份） | 否 |
| 趣智校园洗浴会话（`loginCode`） | Android Keystore + AES-GCM（`mju_secure`，排除云备份） | 否 |
| 小依洗衣机会话 Token | Android Keystore + AES-GCM（`mju_secure`，排除云备份） | 否 |
| 乐爽洗衣账号凭据（`userId` / 缓存令牌） | Android Keystore + AES-GCM（`mju_secure`，排除云备份） | 否 |
| 课表、成绩、笔记、综测与设备收藏 | 本机 DataStore / 应用私有目录 | 否 |
| 备份文件 | 用户手动选择的本地导出文件（不含任何凭据） | 否 |

## 网络请求

App 只直连完成对应校园功能所必需的官方服务域名，不经过任何第三方中转服务器：

- `authserver.mju.edu.cn` / `jwgl.mju.edu.cn`：统一身份认证与正方教务
- `passport2.chaoxing.com` / `notice.chaoxing.com` / `i.chaoxing.com` 等：学习通
- `v3-api.china-qzxy.cn`：趣智校园宿舍洗浴（登录、余额、设备信息、开关阀与结算）
- `qtx2015.com`：小依宿舍洗衣机（登录、设备状态、联网与云端授信蓝牙启动）
- `applet.cooleasy.net`：乐爽宿舍洗衣机 / 烘干机国内直连空闲查询（可选经内置 GitHub 加速镜像同步只读查询配置后加密保存在本机 `mju_secure`，随后直连乐爽官方服务器查空闲，付款与充值统一在微信官方完成）
- `water.admin.yadujingshui.com`：亚都直饮水个人账号只读查询（余额与流水；充值统一跳转微信官方页）
- `www.weihouqin.cn`：微后勤宿舍电费免登录只读查询（仅查电量与用量，不涉及登录或充值）
- `github.com` 及内置 GitHub Release 加速镜像：仅在用户点击「检查更新」时获取最新版本信息与 APK
- 校园地图数据已完整内置在 APK / `web/` 中，不依赖在线地图服务

## 凭据与权限最小化

- 使用 Android Keystore 生成不可导出的 256 位 AES 密钥，对所有敏感会话与密码做 AES-GCM 加密；
- 独立存储于 `mju_secure`，并在 `backup_rules.xml` 与 `data_extraction_rules.xml` 中显式排除云备份；
- 趣智洗浴解绑仅清除本机密文，不调用远端退出接口，避免影响用户在官方小程序中的登录态；遇到会话失效（挤号）绝不自动重试密码登录；
- 蓝牙权限（`BLUETOOTH_SCAN` 声明 `neverForLocation`、`BLUETOOTH_CONNECT`）与相机权限仅在用户主动扫码或使用蓝牙功能时按需申请；相册选图识码走系统 `PickVisualMedia`，不申请任何存储权限。

## 仓库与示例数据

公开仓库不包含任何真实学号、姓名、手机号、Cookie、Token、密码或个人消费/电费记录。`web/data/schedule.json`、单元测试夹具与宣传展示图均为脱敏演示素材。

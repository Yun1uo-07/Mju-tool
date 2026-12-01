# 隐私说明

## 数据只留在本机

闽江校园通不设服务器，也不收集任何统计、设备信息或使用行为。

| 数据 | 存储位置 | 是否上传 |
| --- | --- | --- |
| 教务密码 / 会话 | Android Keystore + AES-GCM（`mju_secure`） | 否 |
| 学习通 Cookie | Android Keystore + AES-GCM（`mju_secure`） | 否 |
| 微后勤电费会话 | Android Keystore + AES-GCM（`mju_secure`） | 否 |
| 课表、成绩、笔记、综测 | 本机 DataStore / 文件 | 否 |
| 备份文件 | 用户选择的本地文件 | 否 |

## 网络请求

App 只访问完成功能所必需的学校与学习通域名：

- `authserver.mju.edu.cn` / `jwgl.mju.edu.cn`：统一身份认证与教务
- `passport2.chaoxing.com` / `notice.chaoxing.com` / `i.chaoxing.com` 等：学习通
- `www.weihouqin.cn`：微后勤电费
- 校园地图数据已内置在 APK / `web/` 中，不依赖在线地图服务

所有请求都从设备直达目标站点，不经过任何第三方中转。

## 凭据存储

- 使用 Android Keystore 生成不可导出的 AES 密钥；
- 密码、Cookie 与会话均以 AES-GCM 加密后写入独立存储；
- 默认只保存会话，不保存密码；「记住密码」是用户显式选择；
- 清除数据会同时删除密码密文、会话密文和本地课表。

## 仓库与示例数据

公开仓库不包含：

- 任何真实学号、姓名、手机号或同学名单；
- 任何真实 Cookie、Session、Token 或密码；
- 任何个人课表、成绩或电费记录。

仓库中的 `web/data/schedule.json`、测试夹具与截图均使用脱敏演示数据。截图中的课程、教师与房间仅用于展示界面。

## 共享电费会话

默认关闭。只有构建者显式设置 `whq.useShared=true` 并提供 `whq.sharedCookie` 时，APK 才会内置一个只读会话；该能力面向小范围同学自建分发，不建议用于公开 Release。普通用户应在 App 内导入自己的会话。

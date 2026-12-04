# MjuCampus v0.19.0

> 自 **v0.16.3** 以来的累计更新（v0.17.0 → v0.19.0）。

## v0.19.0 新增

### 选课筛选 + 全量列表
- 新增 4 个筛选：**开课学院、年级、学院、有无余量**，选项来自教务
  `common_queryKkbmPaged / common_queryNjPaged / common_queryXyPaged`；
- 选课列表自动翻页（每页 10 条，最多 20 页），不需要关键词即可浏览全部课程；
- PartDisplay 只发固定的 49 个字段，多传隐藏字段会「系统异常」。

### 教材预订（原生）
- 新增「教务服务 → 教材预订」原生页：按当前学年学期拉取教材列表，支持预订 / 退订；
- 接口：`jwglxt/jcydgl/xsjcyd_cxXsjcydIndex.html?gnmkdm=N253545`（原入口误写成 `jcgl/...N254010`，已修正）；
- 预订 / 退订带整行教材字段（jxb_id、kch_id、jcmc、jczz、cbs、bbh、isbn、price、zk）；
- 显示教材预订/退订时间窗提示（`xsjcyd_cxJcydsjkztsxx`）。

## v0.18.5 修复（选课翻页）

- 选课列表 `cxZzxkYzbPartDisplay` 是分页接口（`kspage/jspage` 为 1-based 记录区间），
  之前只请求第一页 10 条；现在自动翻页直到没有新课程，能看到当前轮次全部可选课程；
- 无需关键词：打开选课页直接列出所有课程；
- 每页 10 条，最多 20 页（约 200 门），避免一次请求过多把教务拖慢。

## v0.18.4 修复（选课列表为空）

- 查课接口 `cxZzxkYzbPartDisplay` 只接受固定的 49 个字段，多传 `csrftoken/currentsj/first*`
  等隐藏字段会直接返回「系统异常」；改为按真实请求重建最小参数集；
- 打开选课页不再需要关键词：默认就能列出当前轮次全部可选课程（实测 11 门）；
- `kklxdm / xkkz_id / xkkz_xh` 自动取首页 `firstKklxdm / firstXkkzId / firstXkkzXh`。

## v0.18.3 修复（选课）

- 选课首页的类别参数实际在 `firstKklxdm / firstXkkzId / firstXkkzXh` 隐藏字段里，
  之前只找 `queryCourse(...)`，解析不到就导致 `kklxdm`、`xkkz_id` 为空，**查课永远是空列表**；
- `cxZzxkYzbPartDisplay` 补齐 `rwlx / xklc / xkly / njdm_id_list[0] / jg_id` 等整组参数，
  缺一个就返回「系统异常」；
- 已选课程接口改用固定身份参数（`jg_id / zyh_id / bh_id / xz / ccdm / xkxnm / xkxqm`），
  不再拿第一个 scope 的参数硬套；
- 退课请求带完整身份参数，避免「参数异常」。

## v0.18.2 修复

- 考试答卷逐场解析：`mycourse/transfer` → `exam/test/look` → 取 `examAnswerId`，
  再用**本课程**的 `openc` 打开复盘页；可查看的考试能正常收错题，不可查看的自动跳过；
- 考试卷选项从 `.mark_letter li` 提取，题号 / 题型 / 分值从题干首行解析；
- 实测：账号下 9 场有答卷入口的考试中 8 场可查看（25 题 / 20 题 / 12 题 / 6 题等），
  解析出的题目、选项、我的答案、正确答案、对错标记均正确。

## v0.18.1 修复

- 考试中心列表按真实模板解析：`<tr class="dataTr">` + `aria-label`（考试名称 / 时间 / 状态 / 分数），同步后考试数量与学习通「考试中心」一致；
- 考试中心请求改用考试中心 Referer，避免只拿到登录壳；
- 作业答卷改用列表里的 `work/task` 真实地址，不再硬拼考试复盘接口；
- 主观题（写作 / 朗读）没有标准答案，不再被误判成错题；
- 错题来源计数跟随课程筛选（修掉「作业」永远显示全部数量）。

## 学习通

### 签到
- 活动列表双路合并：旧 `activelist` + 新 `courseactivelist`，带精确活动地址与 `enc`；
- 使用 Cookie 里真实的 `_uid` / `fid`，不再写死 `uid=&fid=0`；
- 普通签到、签到码、定位签到页内直签；定位取系统真实经纬度；
- **扫一扫直接开相机**（Camera2 + zxing）实时解码，动态二维码也能扫；相机不可用时退化为手动贴码；
- 手势 / 拍照签到走页内 WebView，已补 `onShowFileChooser`、地理定位、相机权限；
- 放行 `*.cldisk.com`、`*.ananas.chaoxing.com`，题图与附件不再 403。

### 作业与考试
- 课程列表 → 课程令牌 → 作业 / 考试，按课程聚合，未完成置顶；
- 作业点开在页内 BottomSheet 作答、传附件，提交回跳自动刷新状态；
- 考试列表解析 `viewExamAnswer(examId, answerId)` 并翻页，已结束场次保留、可复盘；
- 同步时额外拉「考试中心」（`examcode`），与课程页考试、考试通知合并去重；
- 通知附件 JSON 改为真解析，修掉服务端加空格后「作业」全变「通知」的问题。

### 错题本
- 改为**按答卷收集**：扫已批作业与已结束考试，逐份解析 `reVersionPaperMarkContentNew`，只留答错的题；
- 每题带 `第 N 题 · 题型 · X 分`、我的答案、正确答案、解析；
- 按「课程 · 哪次作业/考试」分组，支持课程与来源（作业 / 考试 / 官方错题）筛选；
- 本地「已掌握」标记，同步不覆盖；
- 修复：答卷页没有 `.questionTitle` 导致 0 题；会话校验误杀答卷页导致整批失败；作业页误用考试入口。

## 校园地图

- 课表周次改为 Kotlin `Weeks.parse` 单一来源下发 `activeWeeks`，前端不再自己解析文本；
- 修复单双周被全局过滤导致偶数周漏课；支持全角连字符、波浪线、顿号、`至`；
- 13/14 节课程不再被 12 节上限截断；`day=0` 归一为周日；
- 地图 WebView 重新加载后自动重注入课表，修复空白 / 旧数据；
- 新增 `tools/check_schedule_js.mjs` 算法回归脚本。

## 教务与其他

- 教务服务页、考试页、调课对话框、ICS 导出等本地改动同步进仓库；
- 依赖：新增 `com.google.zxing:core:3.5.3`（仅用于二维码解码）。

## 构建

- CI 仓库顺序调整为 `google()/mavenCentral()` 优先、阿里云镜像兜底，避免镜像 502 导致构建失败。

## 安装

下载 `MjuCampus-v0.18.0-debug.apk` 安装即可（Android 8.0+）。

## 已知限制

- 考试答卷是否允许查看由老师 / 学校设置决定；不允许查看的考试不会有错题（接口返回 3004）；
- 主观题（写作、朗读、翻译）没有标准答案，不会计入错题；
- 错题只统计**已批阅**的答卷；未批阅或没有答卷的考试不会有错题。

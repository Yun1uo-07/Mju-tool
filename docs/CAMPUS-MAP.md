# 校园地图（Web + Android）

校园地图复刻学校公开的 `campus-map-web` 功能，并增加了课表联动。范围仅校本部（mapid 前缀 `04`），不含全景漫游。

## 能力

| 能力 | 说明 |
| --- | --- |
| 3D 沙盘 | 112 栋建筑按高度挤出，按教学 / 学院 / 宿舍 / 食堂 / 图书馆 / 体育 / 行政 / 科研 / 后勤 / 校门着色 |
| 楼层与房间 | 472 个楼层轮廓、12,659 个真实房间；房间号、房间名、所属部门可搜索、可点选 |
| 步行导航 | 34,482 节点路网 A*，转向文字指引，支持室内目标楼层直达 |
| 搜索 | 建筑 / 教室号 / 房间名 / 部门 / POI 统一检索 |
| 主题 | 2D / 3D 切换，深色 / 浅色主题，移动端适配 |
| 课表联动 | 从 App 课表点击课程直达教室，支持深链 `#b=04003` |

## 截图

![3D 校园沙盘](shots/campus-3d.webp)

![室内平面](shots/indoor-3f.webp)

![步行导航](shots/route.webp)

![网球场](shots/courts.webp)

网球场使用绿色场地 + 紫红围网，和学校平面图一致（主区 5 片 + 北区 1 片，共 6 片）；`gnm` 数据中标记为 `kind=tennis`，由 `l-gnm` 单独着色。

## 数据来源

全部来自学校对外公开的地图接口，不需要账号或后台权限：

| 数据 | 接口 | 数量 |
| --- | --- | --- |
| 建筑体块 | `gisplatform/search/getGeojson?tab=building` | 166 栋（校本部 112） |
| 楼层轮廓 | `...?tab=floor` | 606 个（校本部 472） |
| 房间多边形 | `...?tab=room&fields=gid,floor,mapid,fjmc,fjh,fjyt,sybm` | 14,285 间（校本部 12,659） |
| 底图 | `gisplatform/mvt/groupMvt/base_layers/{z}/{x}/{y}.pbf` | z18 瓦片 |
| POI / 部门 | `campusMapManage/...` | 64 / 40 |

坐标系为 WGS84，本地米制原点为校园中心 `26.069234, 119.162312`。

## 目录

```
web/
├─ index.html
├─ assets/            app.js / app.css / data.js / geo.js
├─ data/              buildings / floors / rooms / walk / poi / schedule
└─ vendor/            maplibre-gl
```

## 本地运行

```bash
python -m http.server 8788 --directory web
# http://127.0.0.1:8788/
```

## 验收

```bash
node tools/verify.mjs
python tools/contact_sheet.py
```

`tools/verify.mjs` 覆盖启动、数据、渲染、搜索、楼栋、室内、导航、课表、交互和移动端共 34 项断言，并输出 10 张截图到 `_build/verify/`。

## 数据生成

```bash
python tools/pack_web_geo.py       # GeoJSON 底图与建筑
python tools/pack_web_data.py      # 建筑 / 楼层 / 房间数据
python tools/build_indexes.py      # 房间搜索索引与课表
python tools/reclassify.py         # 建筑分类与主题配色
```

原始数据放在 `map-data/mju-campus/`；生成的 `web/data/` 已包含在仓库中，普通使用者不需要重新生成。

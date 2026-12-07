/* ============================================================
 * app.js — 闽江大学校本部校园地图
 * ============================================================ */
import * as D from './data.js';
import * as G from './geo.js';
import * as IN from './indoor-nav.js';

const $ = (s) => document.querySelector(s);
const $$ = (s) => Array.from(document.querySelectorAll(s));

const S = {
  index: null, buildings: [], byId: new Map(), byMapid: new Map(),
  poi: [], dept: [], roomRows: [], walk: null, sched: null,
  schedWeek: null, schedInjected: false,
  bmap2name: {},
  cat: 'all',
  sel: null,            // 当前选中楼栋
  indoor: null,         // { bmap, level }
  route: null,          // { from, to, steps, coords }
  pickMode: null,       // 'from' | 'to'
  theme: 'dark',
  instant: false,
  map: null,
  markers: { labels: [], poi: [], sel: null, route: [], gps: null },
  roomGeo: null,        // 当前楼栋房间 GeoJSON
  floorGeo: null,
  stairGeo: null,       // 当前楼栋提取的楼梯 GeoJSON
  myPos: null,          // [lng, lat]
  watchId: null,
  indFilter: 'all',     // 楼层内房间筛选：all / teach / wc / stair
  indStart: null,       // { bmap, level, gid, lngLat, label } 同楼起点
  indPlan: null,        // planIndoorRoute() 返回的真实走廊多段计划
  indNavTarget: null,   // { bmap, level, roomNo, roomName, gid }
  indLabelsData: [],    // 当前楼层缩放自适应标签数据
  navFocused: false,    // 是否处于「纯净专注导航模式」
};

const CAT_ORDER = ['all', 'teach', 'college', 'dorm', 'canteen', 'library', 'sport', 'admin', 'lab', 'service', 'gate', 'other'];
const CAT_NAME = {
  all: '全部', teach: '教学', college: '学院', dorm: '宿舍', canteen: '食堂',
  library: '图书馆', sport: '体育', admin: '行政', lab: '科研', service: '后勤',
  gate: '校门', other: '其他',
};
const CAT_COLOR = {
  all: '#9ecbff', teach: '#4e95f8', college: '#e2b8be', dorm: '#e5d3af', canteen: '#ef5350',
  library: '#8b5cf6', sport: '#22c58e', admin: '#ec8fb0', lab: '#38bdf8',
  service: '#7b8ea8', gate: '#f59e0b', other: '#94a3b8',
};

const THEMES = {
  dark: {
    bg: '#0c1426', land: '#111b2e', ground: '#132238', green: '#15382a',
    water: '#0d3659', envWater: '#0c2e4d', yzdm: '#1b283f', roadArea: '#1d2c44',
    parking: '#19253a', track: 'rgba(255,255,255,0.86)', road: '#364d6d', envRoad: '#253650',
    tree: '#208050', treeShadow: 'rgba(3,8,18,0.45)', gnm: '#183044', gnmLine: 'rgba(255,255,255,0.28)',
    court: '#2f7a50', courtBg: '#1b4a33', courtLine: '#c48aa8',
    envBldg: '#1b2840', shadow: 'rgba(2,6,16,0.46)', dimBldg: '#475569',
    route: '#4da3ff', routeCase: '#0b1a30',
  },
  light: {
    bg: '#e7eef7', land: '#eaeff6', ground: '#eff5fc', green: '#cde8d5',
    water: '#a5d1ee', envWater: '#b5dbf2', yzdm: '#e2e9f2', roadArea: '#dbe4ef',
    parking: '#d3deeb', track: 'rgba(255,255,255,0.95)', road: '#becce0', envRoad: '#cdd8e6',
    tree: '#65b880', treeShadow: 'rgba(15,23,42,0.14)', gnm: '#dce8f4', gnmLine: 'rgba(255,255,255,0.75)',
    court: '#4aa86a', courtBg: '#c6e7cf', courtLine: '#a86588',
    envBldg: '#d5dfec', shadow: 'rgba(15,23,42,0.16)', dimBldg: '#cbd5e1',
    route: '#1d6fe0', routeCase: '#ffffff',
  },
};

/* 网球场：绿色场地面 + 紫红色围网边线，和学校平面图一致 */
function gnmFillColor(t) {
  return ['case',
    ['==', ['get', 'kind'], 'tennis'], t.court,
    ['==', ['get', 'kind'], 'court_bg'], 'rgba(0,0,0,0)',
    ['coalesce', ['get', 'fill'], t.gnm],
  ];
}
function gnmLineColor(t) {
  return ['case',
    ['==', ['get', 'kind'], 'tennis'], t.courtLine,
    ['==', ['get', 'kind'], 'court_bg'], 'rgba(0,0,0,0)',
    t.gnmLine,
  ];
}

/* ============================================================ 启动 */
window.__stage = 'boot';
window.addEventListener('error', (e) => {
  window.__stage = 'error: ' + (e.message || '');
  const el = document.getElementById('statusbar');
  if (el) { el.textContent = 'ERR ' + e.message; el.classList.add('show'); }
});
window.addEventListener('unhandledrejection', (e) => {
  const msg = (e.reason && e.reason.message) || e.reason;
  window.__stage = 'reject: ' + msg;
  const el = document.getElementById('statusbar');
  if (el) { el.textContent = 'REJ ' + msg; el.classList.add('show'); }
});

async function boot() {
  toast('正在加载校园数据…', 4000);
  try {
    const [index, poiData, roomRows, walkRaw, sched] = await Promise.all([
      D.loadIndex(), D.loadPoi(), D.loadRoomSearch(), D.loadWalk(), D.loadSchedule().catch(() => null),
    ]);
    S.index = index;
    S.buildings = index.buildings;
    S.byId = new Map(S.buildings.map((b) => [b.id, b]));
    S.byMapid = new Map(S.buildings.map((b) => [b.mapid, b]));
    S.bmap2name = {};
    for (const b of S.buildings) S.bmap2name[b.mapid] = b.name;
    S.poi = poiData.poi || [];
    S.dept = poiData.dept || [];
    S.hot = poiData.hot || [];
    S.categories = poiData.categories || [];
    S.roomRows = roomRows;
    if (!S.schedInjected) S.sched = sched;
    S.walk = G.loadWalk(walkRaw);

    window.__stage = 'data-loaded';
    await initMap();
    window.__stage = 'map-ready';
    initUI();
    window.__stage = 'ui-ready';
    toast('已就绪 · ' + index.counts.buildings + ' 栋楼 · ' + index.counts.rooms + ' 个房间', 2400);
  } catch (e) {
    console.error(e);
    toast('加载失败：' + e.message, 8000);
  }
}

/* ============================================================ 地图 */
async function initMap() {
  const t = THEMES[S.theme];
  const map = new maplibregl.Map({
    container: 'map',
    style: {
      version: 8,
      sources: {},
      layers: [{ id: 'bg', type: 'background', paint: { 'background-color': t.bg } }],
    },
    center: [S.index.center.lng, S.index.center.lat],
    zoom: 15.65,
    pitch: 45,
    bearing: 0,
    maxPitch: 75,
    minZoom: 13.8,
    maxZoom: 22,
    attributionControl: false,
    antialias: true,
  });
  S.map = map;
  map.addControl(new maplibregl.AttributionControl({ compact: true, customAttribution: '闽江大学 · 校本部' }), 'bottom-left');
  await new Promise((res) => map.on('load', res));

  // ---- 周边 + 校内底图 ----
  const names = [
    'land', 'ground', 'green', 'water', 'yzdm', 'roadArea', 'parking', 'gnm',
    'roads', 'track', 'trees', 'envWater', 'envWaterways', 'envRoads', 'envBuildings',
  ];
  const geos = await Promise.all(names.map((n) => D.loadGeo(n).catch(() => ({ type: 'FeatureCollection', features: [] }))));
  names.forEach((n, i) => map.addSource(n, { type: 'geojson', data: geos[i] }));

  map.addLayer({ id: 'l-land', type: 'fill', source: 'land',
    paint: { 'fill-color': t.land, 'fill-opacity': 1 } });
  map.addLayer({ id: 'l-env-water', type: 'fill', source: 'envWater',
    paint: { 'fill-color': t.envWater, 'fill-opacity': 0.92 } });
  map.addLayer({ id: 'l-env-waterways', type: 'line', source: 'envWaterways',
    paint: { 'line-color': t.envWater, 'line-width': ['interpolate', ['linear'], ['zoom'], 14, 1.5, 18, 4.5], 'line-opacity': 0.85 },
    layout: { 'line-cap': 'round', 'line-join': 'round' } });
  map.addLayer({ id: 'l-ground', type: 'fill', source: 'ground',
    paint: { 'fill-color': t.ground, 'fill-opacity': 0.98 } });
  map.addLayer({ id: 'l-green', type: 'fill', source: 'green',
    paint: { 'fill-color': t.green, 'fill-opacity': 0.9 } });
  map.addLayer({ id: 'l-water', type: 'fill', source: 'water',
    paint: { 'fill-color': t.water, 'fill-opacity': 0.95 } });
  map.addLayer({ id: 'l-yzdm', type: 'fill', source: 'yzdm',
    paint: { 'fill-color': t.yzdm, 'fill-opacity': 0.9 } });
  map.addLayer({ id: 'l-roadArea', type: 'fill', source: 'roadArea',
    paint: { 'fill-color': t.roadArea, 'fill-opacity': 0.92 } });
  map.addLayer({ id: 'l-parking', type: 'fill', source: 'parking',
    paint: { 'fill-color': t.parking, 'fill-opacity': 0.85 } });
  map.addLayer({ id: 'l-gnm', type: 'fill', source: 'gnm',
    paint: {
      'fill-color': gnmFillColor(t),
      'fill-opacity': 0.78,
      'fill-outline-color': ['case', ['==', ['get', 'kind'], 'tennis'], t.courtLine, 'rgba(0,0,0,0)'],
    } });
  map.addLayer({ id: 'l-gnm-line', type: 'line', source: 'gnm',
    paint: {
      'line-color': gnmLineColor(t),
      'line-width': ['case', ['==', ['get', 'kind'], 'tennis'], 3.2, 0.9],
      'line-opacity': 0.85,
    } });
  map.addLayer({ id: 'l-env-roads', type: 'line', source: 'envRoads',
    paint: { 'line-color': t.envRoad, 'line-width': ['interpolate', ['linear'], ['zoom'], 13, 1.0, 16, 2.4, 18, 5.2], 'line-opacity': 0.85 },
    layout: { 'line-cap': 'round', 'line-join': 'round' } });
  map.addLayer({ id: 'l-roads', type: 'line', source: 'roads',
    paint: { 'line-color': t.road, 'line-width': ['interpolate', ['linear'], ['zoom'], 14, 1.2, 18, 3.6], 'line-opacity': 0.92 },
    layout: { 'line-cap': 'round', 'line-join': 'round' } });
  map.addLayer({ id: 'l-track', type: 'line', source: 'track',
    paint: { 'line-color': t.track, 'line-width': ['interpolate', ['linear'], ['zoom'], 14, 0.7, 17, 1.4, 19, 2.2], 'line-opacity': 0.9 } });
  map.addLayer({ id: 'l-trees-shadow', type: 'circle', source: 'trees',
    paint: {
      'circle-radius': ['interpolate', ['linear'], ['zoom'], 14, 1.6, 18, 4.4],
      'circle-color': t.treeShadow,
      'circle-translate': [2, 2],
    } });
  map.addLayer({ id: 'l-trees', type: 'circle', source: 'trees',
    paint: {
      'circle-radius': ['interpolate', ['linear'], ['zoom'], 14, 1.3, 18, 3.6],
      'circle-color': t.tree, 'circle-opacity': 0.92,
    } });
  map.addLayer({ id: 'l-env-buildings', type: 'fill-extrusion', source: 'envBuildings',
    paint: {
      'fill-extrusion-color': t.envBldg,
      'fill-extrusion-height': 12,
      'fill-extrusion-opacity': 0.55,
      'fill-extrusion-vertical-gradient': true,
    } });

  // ---- 建筑 ----
  const [bgeo, tierGeo] = await Promise.all([
    D.loadGeo('buildings'),
    D.loadGeo('building-tiers').catch(() => ({ type: 'FeatureCollection', features: [] })),
  ]);
  // 从 GeoJSON 提取每栋楼的几何中心，供面板 / 标记使用
  S.bcenter = new Map();
  for (const f of bgeo.features) {
    const g = f.geometry;
    const polys = g.type === 'Polygon' ? [g.coordinates] : g.coordinates;
    let sx = 0, sy = 0, n = 0;
    for (const poly of polys) for (const p of poly[0]) { sx += p[0]; sy += p[1]; n++; }
    if (n) S.bcenter.set(f.properties.id, [sx / n, sy / n]);
  }
  map.addSource('buildings', { type: 'geojson', data: bgeo, promoteId: 'id' });
  map.addSource('building-tiers', { type: 'geojson', data: tierGeo });

  // 接触阴影
  map.addLayer({
    id: 'l-buildings-shadow', type: 'fill', source: 'buildings',
    paint: {
      'fill-color': t.shadow,
      'fill-translate': [4, 5],
      'fill-opacity': 0.85,
    },
  });
  // 分类过滤时保留其余建筑为半透明剪影，避免校园大片变空
  map.addLayer({
    id: 'l-buildings-3d-dim', type: 'fill-extrusion', source: 'buildings',
    paint: {
      'fill-extrusion-color': t.dimBldg,
      'fill-extrusion-height': ['coalesce', ['get', 'renderHeight'], ['get', 'height']],
      'fill-extrusion-base': ['get', 'baseHeight'],
      'fill-extrusion-opacity': 0.28,
      'fill-extrusion-vertical-gradient': true,
    },
    layout: { visibility: 'none' },
  });
  map.addLayer({
    id: 'l-buildings-3d', type: 'fill-extrusion', source: 'buildings',
    paint: {
      'fill-extrusion-color': ['get', 'color'],
      'fill-extrusion-height': ['coalesce', ['get', 'podiumHeight'], ['get', 'renderHeight'], ['get', 'height']],
      'fill-extrusion-base': ['get', 'baseHeight'],
      'fill-extrusion-opacity': 0.94,
      'fill-extrusion-vertical-gradient': true,
    },
  });
  // 多层退台/塔楼/架空层立体体块
  map.addLayer({
    id: 'l-buildings-3d-upper', type: 'fill-extrusion', source: 'building-tiers',
    paint: {
      'fill-extrusion-color': ['get', 'color'],
      'fill-extrusion-height': ['get', 'height'],
      'fill-extrusion-base': ['get', 'baseHeight'],
      'fill-extrusion-opacity': 0.95,
      'fill-extrusion-vertical-gradient': true,
    },
  });
  map.addLayer({
    id: 'l-buildings-2d', type: 'fill', source: 'buildings',
    paint: { 'fill-color': ['get', 'color'], 'fill-opacity': 0.9 },
    layout: { visibility: 'none' },
  });
  map.addLayer({
    id: 'l-buildings-line', type: 'line', source: 'buildings',
    paint: {
      'line-color': S.theme === 'dark' ? 'rgba(255,255,255,.32)' : 'rgba(15,23,42,.36)',
      'line-width': ['interpolate', ['linear'], ['zoom'], 14, 0.5, 18, 1.5],
    },
  });
  map.addLayer({
    id: 'l-buildings-hover', type: 'line', source: 'buildings',
    paint: { 'line-color': '#4da3ff', 'line-width': 3, 'line-opacity': 0.9 },
    filter: ['==', ['get', 'id'], ''],
  });
  map.addLayer({
    id: 'l-buildings-sel', type: 'line', source: 'buildings',
    paint: { 'line-color': '#37e0c8', 'line-width': 3.4, 'line-opacity': 1 },
    filter: ['==', ['get', 'id'], ''],
  });

  // ---- 路线 ----
  map.addSource('route', { type: 'geojson', data: { type: 'FeatureCollection', features: [] } });
  map.addLayer({
    id: 'l-route-case', type: 'line', source: 'route',
    paint: { 'line-color': t.routeCase, 'line-width': 9, 'line-opacity': 0.85 },
    layout: { 'line-cap': 'round', 'line-join': 'round' },
  });
  map.addLayer({
    id: 'l-route', type: 'line', source: 'route',
    paint: { 'line-color': t.route, 'line-width': 4.4, 'line-opacity': 1 },
    layout: { 'line-cap': 'round', 'line-join': 'round' },
  });

  // ---- 交互 ----
  const bldgHitLayers = () => (S.map.getLayoutProperty('l-buildings-2d', 'visibility') === 'visible'
    ? ['l-buildings-2d']
    : ['l-buildings-3d', 'l-buildings-3d-upper']);

  map.on('mousemove', (e) => {
    if (S.indoor) return;
    const f = map.queryRenderedFeatures(e.point, { layers: bldgHitLayers() })[0];
    map.getCanvas().style.cursor = f ? 'pointer' : '';
    if (f) map.setFilter('l-buildings-hover', ['==', ['get', 'id'], f.properties.id]);
    else map.setFilter('l-buildings-hover', ['==', ['get', 'id'], '']);
  });

  map.on('click', (e) => {
    if (S.pickMode) {
      const [lng, lat] = [e.lngLat.lng, e.lngLat.lat];
      applyPick([lng, lat]);
      return;
    }
    const f = map.queryRenderedFeatures(e.point, { layers: bldgHitLayers() })[0];
    if (f) {
      selectBuilding(S.byId.get(f.properties.id));
    }
  });

  map.on('moveend', updateMarkerVisibility);
  map.on('zoomend', updateMarkerVisibility);

  buildMarkers();

  // 初始取景：按实际校园包络自适应，完整展现全校及操场、周边水系道路，正北朝上
  const b0 = new maplibregl.LngLatBounds();
  for (const f of bgeo.features) {
    const g = f.geometry;
    const polys = g.type === 'Polygon' ? [g.coordinates] : g.coordinates;
    for (const poly of polys) for (const p of poly[0]) b0.extend(p);
  }
  if (!b0.isEmpty()) {
    const wide = window.innerWidth > 820;
    if (wide) {
      const cam0 = S.map.cameraForBounds(b0, {
        padding: { top: 82, bottom: 88, left: 136, right: 34 },
        maxZoom: 15.85,
      });
      if (cam0) {
        S.map.jumpTo({ center: cam0.center, zoom: Math.min(cam0.zoom + 0.38, 15.45), pitch: 44, bearing: 0 });
      } else {
        S.map.jumpTo({ center: b0.getCenter(), zoom: 15.35, pitch: 44, bearing: 0 });
      }
    } else {
      S.map.fitBounds(b0, {
        padding: { top: 80, bottom: 112, left: 26, right: 26 },
        maxZoom: 16.0,
        duration: 0,
      });
      S.map.setPitch(38);
      S.map.setBearing(0);
    }
  }
  updateMarkerVisibility();
}

/* ============================================================ 标记 */
function buildMarkers() {
  const map = S.map;
  // 楼栋标签
  for (const b of S.buildings) {
    if (!b.name) continue;
    const el = document.createElement('div');
    el.className = 'lbl';
    el.textContent = b.name.replace(/（.*?）/g, '');
    el.style.cssText = `font:600 11px/1.2 -apple-system,"PingFang SC","Microsoft YaHei",sans-serif;
      color:${S.theme === 'dark' ? '#cfe0f7' : '#1a2a44'};white-space:nowrap;
      text-shadow:0 1px 3px ${S.theme === 'dark' ? '#000' : '#fff'},0 0 8px ${S.theme === 'dark' ? '#000' : '#fff'};
      pointer-events:none;user-select:none;transform:translate(-50%,-140%)`;
    const ll = centroid(b);
    const mk = new maplibregl.Marker({ element: el, anchor: 'center' })
      .setLngLat(ll)
      .addTo(map);
    S.markers.labels.push({ mk, b, ll });
  }
  // POI
  for (const p of S.poi) {
    const lng = parseFloat(p.lng), lat = parseFloat(p.lat);
    if (!isFinite(lng) || !isFinite(lat)) continue;
    const el = document.createElement('div');
    el.className = 'mk poi';
    el.title = p.name;
    el.textContent = (p.name || '?').slice(0, 1);
    el.addEventListener('click', (ev) => {
      ev.stopPropagation();
      flyTo([lng, lat], 18.6);
      toast(p.name + (p.address ? ' · ' + p.address : ''));
    });
    const ll = [lng, lat];
    const mk = new maplibregl.Marker({ element: el, anchor: 'center' }).setLngLat(ll).addTo(map);
    S.markers.poi.push({ mk, p, ll });
  }
}

function updateMarkerVisibility() {
  const map = S.map;
  if (!map) return;
  const z = map.getZoom();
  const optLabels = $('#optLabels');
  const labelsOn = (!optLabels || optLabels.checked !== false) && !S.indoor;
  const showAll = z >= 17.6;
  const showDorm = z >= 16.4;
  const showMajor = z >= 14.8;
  const MAJOR = new Set(['teach', 'college', 'library', 'canteen', 'sport', 'admin', 'gate']);
  const PRIO = { library: 1, sport: 2, teach: 3, canteen: 4, gate: 5, admin: 6, college: 7, lab: 8, dorm: 9, other: 10, service: 11 };

  const placed = [];
  const collides = (r) => {
    for (const q of placed) {
      if (r[0] < q[2] && r[2] > q[0] && r[1] < q[3] && r[3] > q[1]) return true;
    }
    return false;
  };

  // 按优先级排列楼栋标签，过滤状态下的匹配类别最优先
  const sortedLabels = S.markers.labels.slice().sort((a, b) => {
    const ma = S.cat !== 'all' && a.b.cat === S.cat ? 0 : 1;
    const mb = S.cat !== 'all' && b.b.cat === S.cat ? 0 : 1;
    if (ma !== mb) return ma - mb;
    return (PRIO[a.b.cat] || 99) - (PRIO[b.b.cat] || 99);
  });

  const vw = map.getCanvas().clientWidth || 1440;
  const vh = map.getCanvas().clientHeight || 900;
  for (const { mk, b, ll } of sortedLabels) {
    const catHit = S.cat === 'all' || b.cat === S.cat;
    const zoomOk = showAll || (showDorm && (MAJOR.has(b.cat) || b.cat === 'dorm' || b.cat === 'lab')) || (showMajor && MAJOR.has(b.cat)) || (S.cat !== 'all' && catHit);
    if (!labelsOn || !zoomOk || (S.cat !== 'all' && !catHit)) {
      mk.getElement().style.display = 'none';
      continue;
    }
    const pt = map.project(ll);
    if (pt.x < 20 || pt.x > vw - 20 || pt.y < 60 || pt.y > vh - 50) {
      mk.getElement().style.display = 'none';
      continue;
    }
    const txt = mk.getElement().textContent || '';
    const w = Math.max(26, txt.length * 10.5) + 8;
    const h = 16;
    const rect = [pt.x - w / 2, pt.y - h - 4, pt.x + w / 2, pt.y + 4];
    if (collides(rect)) {
      mk.getElement().style.display = 'none';
    } else {
      placed.push(rect);
      mk.getElement().style.display = '';
      mk.getElement().style.opacity = '1';
    }
  }

  const optPoi = $('#optPoi');
  const showPoi = z >= 14.5 && !S.indoor && (!optPoi || optPoi.checked !== false);
  for (const { mk, ll } of S.markers.poi) {
    if (!showPoi) {
      mk.getElement().style.display = 'none';
      continue;
    }
    const pt = map.project(ll);
    if (pt.x < 16 || pt.x > vw - 16 || pt.y < 60 || pt.y > vh - 50) {
      mk.getElement().style.display = 'none';
      continue;
    }
    const rect = [pt.x - 8, pt.y - 8, pt.x + 8, pt.y + 8];
    if (collides(rect)) {
      mk.getElement().style.display = 'none';
    } else {
      placed.push(rect);
      mk.getElement().style.display = '';
    }
  }
}

function centroid(b) {
  if (!b) return [S.index.center.lng, S.index.center.lat];
  const c = S.bcenter && S.bcenter.get(b.id);
  if (c) return c;
  return [S.index.center.lng, S.index.center.lat];
}

/* ============================================================ 选择楼栋 */
function fitMobileSheet(el) {
  if (!el) return;
  if (window.innerWidth > 820) {
    el.style.top = '';
    el.style.bottom = '';
    el.style.height = '';
    el.style.maxHeight = '';
    return;
  }
  const rect = el.getBoundingClientRect();
  if (rect.height >= 220) return;
  const H = window.innerHeight || document.documentElement.clientHeight || 720;
  const topPx = el.id === 'routeSheet' ? Math.max(132, Math.round(H * 0.30)) : 126;
  const heightPx = Math.max(260, H - topPx - 98);
  el.style.top = topPx + 'px';
  el.style.bottom = 'auto';
  el.style.height = heightPx + 'px';
  el.style.maxHeight = 'none';
}

async function selectBuilding(b) {
  if (!b) return;
  S.sel = b;
  for (const id of ['routeSheet', 'schedSheet', 'layerSheet']) {
    const sh = $('#' + id);
    if (sh) sh.classList.remove('show');
  }
  $$('.dockbtn').forEach((x) => x.classList.toggle('active', x.dataset.tab === 'map'));
  S.map.setFilter('l-buildings-sel', ['==', ['get', 'id'], b.id]);
  S.map.setFilter('l-buildings-hover', ['==', ['get', 'id'], '']);

  const bp = $('#bpanel');
  bp.classList.add('show');
  fitMobileSheet(bp);
  $('#bcat').textContent = b.catLabel;
  $('#bcat').style.background = hexA(CAT_COLOR[b.cat] || '#4da3ff', 0.22);
  $('#bcat').style.color = CAT_COLOR[b.cat] || '#9ecbff';
  $('#bname').textContent = b.name || '未命名建筑';
  const roomInfo = S.index.rooms[b.mapid];
  $('#bmeta').innerHTML = [
    `${b.floors} 层`,
    `高 ${b.height} 米`,
    b.mapid ? '编号 ' + b.mapid : '',
    roomInfo ? `${roomInfo.count} 个房间` : '',
  ].filter(Boolean).map((x) => `<span>${x}</span>`).join('');

  // 楼层按钮
  const levels = S.index.floors[b.mapid] || [];
  const fl = $('#floors');
  fl.innerHTML = '';
  if (levels.length) {
    for (const lv of levels.slice().sort((a, b2) => b2 - a)) {
      const btn = document.createElement('button');
      btn.className = 'fbtn';
      btn.textContent = lv < 0 ? 'B' + -lv : lv + 'F';
      btn.onclick = () => enterBuilding(b, lv);
      fl.appendChild(btn);
    }
  } else {
    fl.innerHTML = '<span style="font-size:11.5px;color:var(--text-dim)">暂无楼层数据</span>';
  }

  // 房间列表
  await loadRoomsFor(b);
  renderRoomList('');

  // 飞行
  const c = centroid(b);
  cam({ center: c, zoom: Math.max(S.map.getZoom(), 18) });
}

async function loadRoomsFor(b) {
  if (!b || !b.mapid) { S.roomGeo = null; return; }
  try {
    S.roomGeo = await D.loadRooms(b.mapid);
  } catch (e) { S.roomGeo = null; }
}

function renderRoomList(q) {
  const el = $('#rlist');
  el.innerHTML = '';
  if (!S.roomGeo) {
    el.innerHTML = '<div class="rempty" style="font-size:11.5px;color:var(--text-dim);padding:8px">该楼暂无房间数据</div>';
    return;
  }
  const qq = (q || '').trim().toLowerCase();
  let feats = S.roomGeo.features;
  if (qq) {
    feats = feats.filter((f) => {
      const p = f.properties;
      return (p.no || '').toLowerCase().includes(qq) ||
             (p.name || '').toLowerCase().includes(qq) ||
             (p.dept || '').toLowerCase().includes(qq);
    });
  }
  feats = feats.slice(0, 200);
  for (const f of feats) {
    const p = f.properties;
    const lv = p.level === null || p.level === undefined ? '?' : (p.level < 0 ? 'B' + -p.level : p.level + 'F');
    const row = document.createElement('div');
    row.className = 'ri2';
    row.innerHTML = `<span class="lv">${esc(lv)}</span><span class="no">${esc(p.no || '—')}</span>
      <span class="nm">${esc(p.name || p.dept || '')}</span>`;
    row.onclick = async () => {
      if (!S.sel) return;
      await enterBuilding(S.sel, p.level != null ? p.level : 1);
      const rf = ((S.roomGeo && S.roomGeo.features) || []).find((x) => x.properties.gid === p.gid);
      if (rf) selectRoom(rf);
    };
    el.appendChild(row);
  }
  if (!feats.length) el.innerHTML = '<div class="rempty" style="font-size:11.5px;color:var(--text-dim);padding:8px">没有匹配的房间</div>';
}

/* ============================================================ 独立室内平面窗口 */
const IND_VIEW = { scale: 1, tx: 0, ty: 0, baseBox: [0, 0, 1000, 700] };

async function enterBuilding(b, level) {
  if (!b || !b.mapid) return;
  const levels = S.index.floors[b.mapid] || [];
  const firstPos = levels.find((x) => x >= 1);
  const targetLv = levels.includes(level) ? level : (firstPos != null ? firstPos : (levels[0] != null ? levels[0] : (level != null ? level : 1)));

  for (const id of ['routeSheet', 'schedSheet', 'layerSheet']) $('#' + id).classList.remove('show');
  $$('.dockbtn').forEach((x) => x.classList.toggle('active', x.dataset.tab === 'map'));

  const [fgeo, , sgeo] = await Promise.all([
    D.loadFloors(b.mapid).catch(() => null),
    loadRoomsFor(b),
    D.loadStairs(b.mapid).catch(() => null),
  ]);
  S.floorGeo = fgeo;
  S.stairGeo = sgeo;
  S.indoor = { bmap: b.mapid, level: targetLv, floorCount: 0, roomCount: 0 };
  S.indSelGid = null;
  S.indFilter = 'all';
  $$('#indFilters .indf').forEach((btn) => btn.classList.toggle('on', btn.dataset.kind === 'all'));

  $('#indCat').textContent = b.catLabel;
  $('#indCat').style.background = hexA(CAT_COLOR[b.cat] || '#4da3ff', 0.22);
  $('#indCat').style.color = CAT_COLOR[b.cat] || '#9ecbff';
  $('#indQ').value = '';
  $('#indSelTxt').textContent = '点击房间或下方列表查看详情';
  $('#indSelRoute').style.display = 'none';

  resetIndView();
  drawIndoor();
  renderFloorRail(b, targetLv);
  renderIndRoomList('');

  const modal = $('#indoorModal');
  modal.classList.add('show');
  modal.setAttribute('aria-hidden', 'false');
  if (window.MjuHost && window.MjuHost.onIndoorChanged) window.MjuHost.onIndoorChanged(true);
}

function cam(opts) {
  const o = { ...opts };
  if (S.instant) o.duration = 0;
  else if (o.duration === undefined) o.duration = 650;
  S.map.flyTo(o);
}

function resetIndView() {
  IND_VIEW.scale = 1;
  IND_VIEW.tx = 0;
  IND_VIEW.ty = 0;
  applyIndTransform();
}

function applyIndTransform() {
  const g = document.getElementById('indViewport');
  if (!g) return;
  g.setAttribute('transform', `translate(${IND_VIEW.tx.toFixed(1)} ${IND_VIEW.ty.toFixed(1)}) scale(${IND_VIEW.scale.toFixed(3)})`);
  updateIndLabels();
}

function updateIndLabels() {
  const items = S.indLabelsData || [];
  if (!items.length) return;
  const s = Math.max(0.6, IND_VIEW.scale || 1);
  // 字体随缩放反比微调，避免放大时发虚膨胀、缩小时糊成一团
  const baseFont = Math.max(4.6, Math.min(13.5, 11.5 / Math.pow(s, 0.72)));
  const strokeW = Math.max(1.0, Math.min(2.6, 2.2 / Math.pow(s, 0.72)));
  const stairFont = Math.max(4.5, Math.min(12.5, 10.8 / Math.pow(s, 0.72)));
  const filter = S.indFilter || 'all';
  const placed = [];

  for (const it of items) {
    if (!it.el) continue;
    if (it.isStair) {
      const showStair = filter === 'all' || filter === 'stair';
      it.el.style.display = showStair ? '' : 'none';
      it.el.style.fontSize = stairFont.toFixed(2) + 'px';
      it.el.style.strokeWidth = strokeW.toFixed(2) + 'px';
      continue;
    }
    const isSel = S.indSelGid === it.gid;
    const matchFilter = filter === 'all' || it.kind === filter || isSel;
    if (!matchFilter) {
      it.el.style.display = 'none';
      continue;
    }
    const fontSz = isSel ? baseFont * 1.16 : baseFont;
    // 在屏幕坐标系里做碰撞避让，缩放越近自然露出越多清晰房间号
    const sx = it.x * s + IND_VIEW.tx;
    const sy = it.y * s + IND_VIEW.ty;
    const halfW = (it.label.length * fontSz * 0.56 * s) * 0.5 + 4;
    const halfH = (fontSz * s) * 0.58 + 2.5;
    const box = [sx - halfW, sy - halfH, sx + halfW, sy + halfH];
    if (!isSel && placed.some((q) => box[0] < q[2] && box[2] > q[0] && box[1] < q[3] && box[3] > q[1])) {
      it.el.style.display = 'none';
      continue;
    }
    placed.push(box);
    it.el.style.display = '';
    it.el.style.fontSize = fontSz.toFixed(2) + 'px';
    it.el.style.strokeWidth = strokeW.toFixed(2) + 'px';
    it.el.classList.toggle('sel', isSel);
  }
}

function drawIndoor() {
  const { bmap, level } = S.indoor || {};
  const b = S.byMapid.get(bmap);
  if (!bmap || !b) return;

  const ff = ((S.floorGeo && S.floorGeo.features) || []).filter((f) => f.properties.level === level);
  const rf = ((S.roomGeo && S.roomGeo.features) || []).filter((f) => f.properties.level === level)
    .map((f) => ({ ...f, properties: { ...f.properties, kind: roomKind(f.properties) } }));
  const sf = ((S.stairGeo && S.stairGeo.features) || []).filter((f) => f.properties.level === level);
  S.indoor.floorCount = ff.length;
  S.indoor.roomCount = rf.length;

  const lvText = level < 0 ? 'B' + -level : level + 'F';
  $('#indName').textContent = `${b.name} · ${lvText}`;
  const teachCnt = rf.filter((f) => f.properties.kind === 'teach').length;
  const stHint = sf.length ? ` · ${sf.length} 处楼梯` : '';
  $('#indSub').textContent = `${b.floors} 层 · 教室 ${teachCnt} / 共 ${rf.length} 间${stHint}`;

  // 沉浸式楼内导航横幅状态同步（基于真实走廊 A* 计划）
  const navBanner = $('#indNavBanner');
  const navJump = $('#indNavJump');
  const stage = $('#indStage');
  const plan = S.indPlan && S.indPlan.bmap === bmap ? S.indPlan : null;
  const activeLeg = plan ? plan.legs.find((lg) => lg.level === level) : null;
  if (navBanner && stage) {
    if (plan) {
      if (activeLeg) {
        $('#indNavTxt').textContent = activeLeg.instruction;
        if (navJump) {
          if (activeLeg.nextLevel != null) {
            const nxt = activeLeg.nextLevel < 0 ? 'B' + -activeLeg.nextLevel : activeLeg.nextLevel + 'F';
            navJump.textContent = `切到 ${nxt} 继续 ›`;
            navJump.dataset.lv = String(activeLeg.nextLevel);
            navJump.style.display = '';
          } else {
            navJump.style.display = 'none';
          }
        }
      } else {
        const firstLv = plan.legs[0].level;
        const firstStr = firstLv < 0 ? 'B' + -firstLv : firstLv + 'F';
        $('#indNavTxt').textContent = `路线在 ${firstStr} → ${plan.endLevel < 0 ? 'B' + -plan.endLevel : plan.endLevel + 'F'}（全程约 ${plan.totalMeters} 米）`;
        if (navJump) {
          navJump.textContent = `前往 ${firstStr} ›`;
          navJump.dataset.lv = String(firstLv);
          navJump.style.display = '';
        }
      }
      navBanner.style.display = 'flex';
      stage.classList.add('has-nav');
    } else if (S.indStart && S.indStart.bmap === bmap) {
      const sLvStr = S.indStart.level < 0 ? 'B' + -S.indStart.level : S.indStart.level + 'F';
      $('#indNavTxt').textContent = `已设楼内起点：${sLvStr} ${S.indStart.label} · 点任意目标房间即可沿走廊规划`;
      if (navJump) navJump.style.display = 'none';
      navBanner.style.display = 'flex';
      stage.classList.add('has-nav');
    } else {
      navBanner.style.display = 'none';
      if (navJump) navJump.style.display = 'none';
      stage.classList.remove('has-nav');
    }
  }

  const svg = $('#indSvg');
  svg.innerHTML = '';
  S.indLabelsData = [];

  const all = ff.concat(rf);
  if (!all.length) {
    svg.innerHTML = '<text x="500" y="350" text-anchor="middle" fill="#93a2bd" font-size="16">该楼层暂无平面图数据</text>';
    return;
  }

  let minx = Infinity, miny = Infinity, maxx = -Infinity, maxy = -Infinity;
  const scan = (g) => {
    const polys = g.type === 'Polygon' ? [g.coordinates] : g.coordinates;
    for (const poly of polys) for (const ring of poly) for (const p of ring) {
      if (p[0] < minx) minx = p[0];
      if (p[0] > maxx) maxx = p[0];
      if (p[1] < miny) miny = p[1];
      if (p[1] > maxy) maxy = p[1];
    }
  };
  all.forEach((f) => scan(f.geometry));
  const midLat = (miny + maxy) / 2;
  const cosLat = Math.cos((midLat * Math.PI) / 180);
  const spanX = Math.max((maxx - minx) * cosLat, 1e-6);
  const spanY = Math.max(maxy - miny, 1e-6);
  const W = 1000, H = 700, PAD = 34;
  const scale = Math.min((W - PAD * 2) / spanX, (H - PAD * 2) / spanY);
  const ox = (W - spanX * scale) / 2;
  const oy = (H - spanY * scale) / 2;
  const proj = (p) => [
    ox + (p[0] - minx) * cosLat * scale,
    oy + (maxy - p[1]) * scale,
  ];
  const pathOf = (g) => {
    const polys = g.type === 'Polygon' ? [g.coordinates] : g.coordinates;
    return polys.map((poly) => poly.map((ring) =>
      ring.map((pt, i) => {
        const [x, y] = proj(pt);
        return (i ? 'L' : 'M') + x.toFixed(1) + ',' + y.toFixed(1);
      }).join('') + 'Z'
    ).join(' ')).join(' ');
  };

  const NS = 'http://www.w3.org/2000/svg';
  const vp = document.createElementNS(NS, 'g');
  vp.id = 'indViewport';
  svg.appendChild(vp);

  for (const f of ff) {
    const p = document.createElementNS(NS, 'path');
    p.setAttribute('d', pathOf(f.geometry));
    p.setAttribute('class', 'ind-floor-poly');
    p.setAttribute('fill-rule', 'evenodd');
    vp.appendChild(p);
  }

  // 高对比度建筑平面配色：彻底告别蓝糊一团
  const ROOM_FILL = {
    corridor: '#1c2b43',
    stair: '#92400e',
    wc: '#0e4d64',
    teach: '#1e3a5f',
    other: '#28364c',
  };
  const ROOM_FILL_LIGHT = {
    corridor: '#e2e8f0',
    stair: '#fde68a',
    wc: '#cffafe',
    teach: '#dbeafe',
    other: '#e5ebf3',
  };
  const palette = S.theme === 'light' ? ROOM_FILL_LIGHT : ROOM_FILL;
  const activeFilter = S.indFilter || 'all';

  // 分层排序绘制：走廊先画在最底，教室/卫生间/楼梯盖在上方，边缘清晰锐利
  const orderWeight = { corridor: 0, other: 1, teach: 2, wc: 3, stair: 4 };
  const sortedRooms = rf.slice().sort((a, b2) => (orderWeight[a.properties.kind] || 1) - (orderWeight[b2.properties.kind] || 1));

  const scored = [];
  let selectedCentroid = null;
  const corridorCentroids = [];
  for (const f of sortedRooms) {
    const pr = f.properties;
    const isSel = S.indSelGid === pr.gid;
    const isCorridor = pr.kind === 'corridor';
    const isDim = activeFilter !== 'all' && pr.kind !== activeFilter && !isSel && !isCorridor;
    const p = document.createElementNS(NS, 'path');
    p.setAttribute('d', pathOf(f.geometry));
    p.setAttribute(
      'class',
      'ind-room' + (isCorridor ? ' corridor' : '') + (isSel ? ' sel' : '') + (isDim ? ' dim' : ''),
    );
    p.setAttribute('data-gid', pr.gid);
    p.setAttribute('data-kind', pr.kind);
    p.setAttribute('fill', palette[pr.kind] || palette.other);
    p.setAttribute('fill-opacity', isCorridor ? '0.92' : '0.88');
    p.setAttribute('fill-rule', 'evenodd');
    if (!isCorridor) {
      p.onclick = () => {
        if (S._indSuppressClick) return;
        selectRoom(f);
      };
    }
    vp.appendChild(p);

    const c = proj(polyCentroid(f.geometry));
    if (isCorridor) corridorCentroids.push(c);
    if (isSel) selectedCentroid = c;

    const ring = (f.geometry.type === 'Polygon' ? f.geometry.coordinates : f.geometry.coordinates[0])[0];
    let a = 0;
    for (let i = 0; i < ring.length - 1; i++) a += ring[i][0] * ring[i + 1][1] - ring[i + 1][0] * ring[i][1];
    const label = pr.no || (!isCorridor ? pr.name : '');
    if (label && !isCorridor) {
      scored.push({ label, x: c[0], y: c[1], area: Math.abs(a), gid: pr.gid, kind: pr.kind });
    }
  }

  // 绘制楼梯间（琥珀色高亮 + 踏步线条 + 梯字标）
  const stairPts = [];
  const stairLbls = [];
  for (const f of sf) {
    const p = document.createElementNS(NS, 'path');
    p.setAttribute('d', pathOf(f.geometry));
    p.setAttribute('class', 'ind-stair' + (activeFilter !== 'all' && activeFilter !== 'stair' ? ' dim' : ''));
    vp.appendChild(p);
    const treads = (f.properties && f.properties.treads) || [];
    if (treads.length) {
      const td = treads.map((seg) => {
        const a = proj(seg[0]);
        const b2 = proj(seg[1]);
        return `M${a[0].toFixed(1)},${a[1].toFixed(1)}L${b2[0].toFixed(1)},${b2[1].toFixed(1)}`;
      }).join(' ');
      const tp = document.createElementNS(NS, 'path');
      tp.setAttribute('d', td);
      tp.setAttribute('class', 'ind-tread');
      vp.appendChild(tp);
    }
    const c = proj(polyCentroid(f.geometry));
    stairPts.push(c);
    if (!stairLbls.some((q) => Math.hypot(q[0] - c[0], q[1] - c[1]) < 24)) {
      stairLbls.push(c);
      const st = document.createElementNS(NS, 'text');
      st.setAttribute('x', c[0].toFixed(1));
      st.setAttribute('y', c[1].toFixed(1));
      st.setAttribute('class', 'ind-stair-lbl');
      st.textContent = '梯';
      vp.appendChild(st);
      S.indLabelsData.push({ el: st, x: c[0], y: c[1], isStair: true, label: '梯', kind: 'stair' });
    }
  }
  // 同时收集房间里标为楼梯的中心点
  for (const f of sortedRooms) {
    if (f.properties.kind === 'stair') stairPts.push(proj(polyCentroid(f.geometry)));
  }

  // 绘制真实走廊避障 A* 引导路径（杜绝直线穿墙）
  const addPin = (pt, text, fill) => {
    const grp = document.createElementNS(NS, 'g');
    grp.setAttribute('class', 'ind-nav-pin');
    const c1 = document.createElementNS(NS, 'circle');
    c1.setAttribute('cx', pt[0].toFixed(1));
    c1.setAttribute('cy', pt[1].toFixed(1));
    c1.setAttribute('r', '10.5');
    c1.setAttribute('fill', fill);
    c1.setAttribute('stroke', '#ffffff');
    c1.setAttribute('stroke-width', '2');
    const lb = document.createElementNS(NS, 'text');
    lb.setAttribute('x', pt[0].toFixed(1));
    lb.setAttribute('y', pt[1].toFixed(1));
    lb.setAttribute('fill', '#ffffff');
    lb.setAttribute('font-size', '10');
    lb.setAttribute('font-weight', '800');
    lb.setAttribute('text-anchor', 'middle');
    lb.setAttribute('dominant-baseline', 'central');
    lb.textContent = text;
    grp.appendChild(c1);
    grp.appendChild(lb);
    vp.appendChild(grp);
  };

  if (activeLeg && activeLeg.coords && activeLeg.coords.length >= 2) {
    const pts = activeLeg.coords.map(proj);
    const dStr = pts.map((pt, i) => `${i ? 'L' : 'M'}${pt[0].toFixed(1)},${pt[1].toFixed(1)}`).join(' ');
    const casePath = document.createElementNS(NS, 'path');
    casePath.setAttribute('d', dStr);
    casePath.setAttribute('class', 'ind-nav-case');
    vp.appendChild(casePath);
    const navPath = document.createElementNS(NS, 'path');
    navPath.setAttribute('d', dStr);
    navPath.setAttribute('class', 'ind-nav-path');
    vp.appendChild(navPath);

    addPin(pts[0], activeLeg.startBadge || '起', activeLeg.startBadge === '梯' ? '#f59e0b' : '#3b82f6');
    addPin(pts[pts.length - 1], activeLeg.endBadge || '终', activeLeg.endBadge === '梯' ? '#f59e0b' : '#14b8a6');
  } else if (S.indStart && S.indStart.bmap === bmap && S.indStart.level === level && S.indStart.lngLat) {
    addPin(proj(S.indStart.lngLat), '起', '#3b82f6');
  }

  // 所有房间标签按面积降序创建，由 applyIndTransform() -> updateIndLabels() 按当前缩放动态避让渲染
  scored.sort((a, b2) => {
    if (a.gid === S.indSelGid) return -1;
    if (b2.gid === S.indSelGid) return 1;
    return b2.area - a.area;
  });
  for (const it of scored.slice(0, 140)) {
    const t = document.createElementNS(NS, 'text');
    t.setAttribute('x', it.x.toFixed(1));
    t.setAttribute('y', it.y.toFixed(1));
    t.setAttribute('class', 'ind-rlbl' + (S.indSelGid === it.gid ? ' sel' : ''));
    t.textContent = it.label;
    vp.appendChild(t);
    S.indLabelsData.push({
      el: t, x: it.x, y: it.y, label: it.label, gid: it.gid, kind: it.kind, isStair: false,
    });
  }
  applyIndTransform();
}

function roomKind(p) {
  const n = (p.name || '') + (p.no || '');
  if (/走廊|过道|门厅|大厅|中庭/.test(n)) return 'corridor';
  if (/阶梯/.test(n)) return 'teach';
  if (/楼梯|电梯|扶梯|梯间/.test(n)) return 'stair';
  if (/卫|厕/.test(n)) return 'wc';
  if (/^[0-9A-Za-z-]+$/.test(p.no || '')) return 'teach';
  return 'other';
}

function polyCentroid(geom) {
  const polys = geom.type === 'Polygon' ? [geom.coordinates] : geom.coordinates;
  let sx = 0, sy = 0, n = 0;
  for (const poly of polys) for (const p of poly[0]) { sx += p[0]; sy += p[1]; n++; }
  return [sx / n, sy / n];
}

function renderFloorRail(b, cur) {
  const rail = $('#floorrail');
  rail.innerHTML = '';
  const levels = (S.index.floors[b.mapid] || []).slice().sort((a, b2) => b2 - a);
  const legLevels = new Set(
    (S.indPlan && S.indPlan.bmap === b.mapid ? S.indPlan.legs : []).map((lg) => lg.level),
  );
  for (const lv of levels) {
    const btn = document.createElement('button');
    btn.textContent = lv < 0 ? 'B' + -lv : lv + 'F';
    if (lv === cur) btn.classList.add('on');
    else if (legLevels.has(lv)) btn.classList.add('has-leg');
    btn.onclick = () => {
      S.indoor.level = lv;
      resetIndView();
      drawIndoor();
      renderFloorRail(b, lv);
      renderIndRoomList($('#indQ').value);
    };
    rail.appendChild(btn);
  }
}

function renderIndRoomList(q) {
  const el = $('#indList');
  el.innerHTML = '';
  const lv = S.indoor ? S.indoor.level : undefined;
  const qq = (q || '').trim().toLowerCase();
  const filter = S.indFilter || 'all';
  let feats = ((S.roomGeo && S.roomGeo.features) || []).filter((f) => {
    const p = f.properties;
    const k = roomKind(p);
    if (k === 'corridor' && !qq) return false;
    if (!qq && p.level !== lv) return false;
    if (filter !== 'all' && k !== filter) return false;
    return true;
  });
  if (qq) {
    feats = feats.filter((f) => {
      const p = f.properties;
      return (p.no || '').toLowerCase().includes(qq) ||
             (p.name || '').toLowerCase().includes(qq) ||
             (p.dept || '').toLowerCase().includes(qq);
    });
  }
  feats = feats.slice(0, 200);
  for (const f of feats) {
    const p = f.properties;
    const lvStr = p.level === null || p.level === undefined ? '?' : (p.level < 0 ? 'B' + -p.level : p.level + 'F');
    const row = document.createElement('div');
    row.className = 'ri2';
    row.innerHTML = `<span class="lv">${esc(lvStr)}</span><span class="no">${esc(p.no || '—')}</span>
      <span class="nm">${esc(p.name || p.dept || '')}</span>`;
    row.onclick = () => {
      if (p.level !== null && p.level !== undefined && p.level !== (S.indoor && S.indoor.level)) {
        S.indoor.level = p.level;
        const b = S.byMapid.get(S.indoor.bmap);
        resetIndView();
        drawIndoor();
        if (b) renderFloorRail(b, p.level);
      }
      selectRoom(f);
    };
    el.appendChild(row);
  }
  if (!feats.length) el.innerHTML = '<div class="rempty" style="font-size:11.5px;color:var(--text-dim);padding:8px">没有匹配的房间</div>';
}

function exitIndoor(keepNavTarget) {
  S.indoor = null;
  S.indSelGid = null;
  if (!keepNavTarget) {
    S.indNavTarget = null;
    S.indPlan = null;
    S.indStart = null;
  }
  const modal = $('#indoorModal');
  if (modal) {
    modal.classList.remove('show');
    modal.setAttribute('aria-hidden', 'true');
  }
  if (window.MjuHost && window.MjuHost.onIndoorChanged) window.MjuHost.onIndoorChanged(false);
}

function selectRoom(f) {
  const p = f.properties;
  S.indSelGid = p.gid;
  $$('#indSvg .ind-room').forEach((el) => el.classList.toggle('sel', +el.dataset.gid === p.gid));
  const c = polyCentroid(f.geometry);
  const bmap = (S.indoor && S.indoor.bmap) || (S.sel && S.sel.mapid);
  const lv = p.level != null ? p.level : (S.indoor && S.indoor.level != null ? S.indoor.level : 1);
  const roomLabel = p.no || p.name || '房间';
  const info = `${roomLabel}${p.name && p.no ? ' · ' + p.name : ''}${p.dept ? ' · ' + p.dept : ''} · ${lv}F`;
  $('#indSelTxt').textContent = info;
  const setStartBtn = $('#indSetStart');
  if (setStartBtn) setStartBtn.style.display = '';
  const routeBtn = $('#indSelRoute');
  if (routeBtn) {
    routeBtn.style.display = '';
    const sameBldgStart = S.indStart && S.indStart.bmap === bmap;
    routeBtn.textContent = sameBldgStart ? '走廊导航到此' : '导航到此';
  }
  S.roomPick = { gid: p.gid, no: p.no, name: p.name, label: roomLabel, bmap, level: lv, center: c };
  updateIndLabels();
}

/** 规划同楼内真实走廊路线（支持同层直达、跨层最优楼梯两段引导） */
function planSameBuildingIndoor(startSpec, endSpec) {
  if (!S.indoor || !S.floorGeo || !S.roomGeo) return false;
  const b = S.byMapid.get(S.indoor.bmap);
  const plan = IN.planIndoorRoute({
    bmap: S.indoor.bmap,
    buildingName: (b && b.name) || '本楼',
    allFloors: (S.floorGeo && S.floorGeo.features) || [],
    allRooms: (S.roomGeo && S.roomGeo.features) || [],
    allStairs: (S.stairGeo && S.stairGeo.features) || [],
    start: startSpec,
    end: endSpec,
  });
  if (!plan || !plan.legs.length) return false;
  S.indPlan = plan;
  S.indSelGid = endSpec.gid ?? S.indSelGid;
  // 自动切到起点所在楼层开始引导
  if (S.indoor.level !== startSpec.level) {
    S.indoor.level = startSpec.level;
    resetIndView();
  }
  drawIndoor();
  if (b) renderFloorRail(b, S.indoor.level);
  renderIndRoomList($('#indQ').value);
  return true;
}

/* ============================================================ 搜索 */
let searchTimer = null;
function initSearch() {
  const input = $('#q');
  const box = $('#results');
  const wrap = input.closest('.searchwrap');

  input.addEventListener('input', () => {
    wrap.classList.toggle('has', !!input.value);
    clearTimeout(searchTimer);
    searchTimer = setTimeout(() => runSearch(input.value), 120);
  });
  input.addEventListener('focus', () => { if (input.value) runSearch(input.value); else showHot(); });
  input.addEventListener('keydown', (e) => {
    if (e.key === 'Escape') { box.classList.remove('show'); input.blur(); }
    if (e.key === 'Enter') {
      const first = box.querySelector('.ritem');
      if (first) first.click();
    }
  });
  $('#qclear').onclick = () => {
    input.value = '';
    wrap.classList.remove('has');
    box.classList.remove('show');
    input.focus();
  };
  document.addEventListener('click', (e) => {
    if (!wrap.contains(e.target)) box.classList.remove('show');
  });
}

function showHot() {
  const box = $('#results');
  const hot = S.hot || [];
  if (!hot.length) { box.classList.remove('show'); return; }
  box.innerHTML = '<div class="rgroup">热门搜索</div>' + hot.map((h, i) =>
    `<div class="ritem" data-hot="${i}">
      <div class="ri" style="background:rgba(251,191,36,.18);color:#fbbf24">${i + 1}</div>
      <div class="rt"><b>${esc(h.text)}</b><span>热度 ${h.heat}</span></div>
    </div>`).join('');
  box.classList.add('show');
  box.querySelectorAll('[data-hot]').forEach((el) => {
    el.onclick = () => {
      const h = hot[+el.dataset.hot];
      $('#q').value = h.text;
      $('#q').closest('.searchwrap').classList.add('has');
      runSearch(h.text);
    };
  });
}

function runSearch(q) {
  const box = $('#results');
  const res = D.searchAll(q, {
    buildings: S.buildings, poi: S.poi, dept: S.dept,
    roomRows: S.roomRows, bmap2name: S.bmap2name,
  });
  if (!q.trim()) { showHot(); return; }
  if (!res.length) {
    box.innerHTML = '<div class="rempty">没有找到「' + esc(q) + '」<br><span style="font-size:11px">试试楼栋名、教室号（如 3A302）或部门名</span></div>';
    box.classList.add('show');
    return;
  }
  const groups = { room: '教室 / 房间', building: '楼栋', poi: '地点', dept: '组织机构' };
  let html = '';
  const byKind = {};
  for (const r of res) {
    if (!byKind[r.kind]) byKind[r.kind] = [];
    byKind[r.kind].push(r);
  }
  for (const k of ['room', 'building', 'poi', 'dept']) {
    if (!byKind[k]) continue;
    html += `<div class="rgroup">${groups[k]}</div>`;
    byKind[k].slice(0, 8).forEach((r, i) => {
      const color = k === 'room' ? '#37e0c8' : k === 'building' ? '#4da3ff' : k === 'poi' ? '#fbbf24' : '#c084fc';
      html += `<div class="ritem" data-k="${k}" data-i="${i}">
        <div class="ri" style="background:${hexA(color, .18)};color:${color}">${k === 'room' ? '室' : k === 'building' ? '楼' : k === 'poi' ? '点' : '部'}</div>
        <div class="rt"><b>${esc(r.name)}</b><span>${esc(r.sub || '')}</span></div>
      </div>`;
    });
  }
  box.innerHTML = html;
  box.classList.add('show');
  box.querySelectorAll('.ritem').forEach((el) => {
    el.onclick = () => {
      const r = byKind[el.dataset.k][+el.dataset.i];
      box.classList.remove('show');
      openResult(r);
    };
  });
}

async function openResult(r) {
  if (r.kind === 'building') {
    selectBuilding(r.b);
  } else if (r.kind === 'room') {
    const b = S.byMapid.get(r.room.bmap);
    if (!b) return;
    await selectBuilding(b);
    await enterBuilding(b, r.room.level != null ? r.room.level : 1);
    const f = ((S.roomGeo && S.roomGeo.features) || []).find((x) => x.properties.gid === r.room.gid);
    if (f) selectRoom(f);
  } else if (r.kind === 'poi' || r.kind === 'dept') {
    const p = r.poi || r.dept;
    const lng = parseFloat(p.lng ?? p.lon), lat = parseFloat(p.lat);
    if (isFinite(lng) && isFinite(lat)) flyTo([lng, lat], 18.4);
    if (r.kind === 'poi' && p.id && String(p.id).startsWith('mju_express_')) {
      await setRouteTo('poi', p);
      doRoute();
    } else {
      toast(p.name);
    }
  }
}

/* ============================================================ 分类过滤 */
function initCats() {
  const el = $('#cats');
  el.innerHTML = '';
  const counts = {};
  for (const b of S.buildings) counts[b.cat] = (counts[b.cat] || 0) + 1;
  for (const c of CAT_ORDER) {
    if (c !== 'all' && !counts[c]) continue;
    const btn = document.createElement('button');
    btn.className = 'cat' + (c === 'all' ? ' on' : '');
    btn.dataset.cat = c;
    btn.innerHTML = `<span class="sw2" style="background:${CAT_COLOR[c]}"></span>
      <b>${CAT_NAME[c]}</b><span style="margin-left:auto;font-size:10px;opacity:.6">${c === 'all' ? S.buildings.length : counts[c]}</span>`;
    btn.onclick = () => setCat(c);
    el.appendChild(btn);
  }
}

function setCat(c) {
  S.cat = c;
  $$('#cats .cat').forEach((x) => x.classList.toggle('on', x.dataset.cat === c));
  const filter = c === 'all' ? null : ['==', ['get', 'cat'], c];
  const opt3d = $('#opt3d');
  const is3d = !opt3d || opt3d.checked !== false;
  if (c === 'all') {
    S.map.setLayoutProperty('l-buildings-3d-dim', 'visibility', 'none');
  } else {
    S.map.setFilter('l-buildings-3d-dim', ['!=', ['get', 'cat'], c]);
    S.map.setLayoutProperty('l-buildings-3d-dim', 'visibility', is3d ? 'visible' : 'none');
  }
  S.map.setFilter('l-buildings-3d', filter);
  S.map.setFilter('l-buildings-3d-upper', filter);
  S.map.setFilter('l-buildings-2d', filter);
  S.map.setFilter('l-buildings-line', filter);
  S.map.setFilter('l-buildings-shadow', filter);
  updateMarkerVisibility();
}

/* ============================================================ 路线 */
function saveLastFrom(pick) {
  if (!pick || !pick.lngLat || pick.label === '我的位置') return;
  try {
    localStorage.setItem('mju_map_last_from', JSON.stringify({
      lngLat: pick.lngLat,
      label: pick.label,
    }));
  } catch (e) {}
}

function loadLastFrom() {
  try {
    const raw = localStorage.getItem('mju_map_last_from');
    if (!raw) return null;
    const obj = JSON.parse(raw);
    if (!obj || !Array.isArray(obj.lngLat) || obj.lngLat.length < 2 || !obj.label) return null;
    const n = G.nearestNode(S.walk, obj.lngLat[0], obj.lngLat[1]);
    return { lngLat: obj.lngLat, node: n.node, label: obj.label };
  } catch (e) {
    return null;
  }
}

function renderQuickStarts() {
  const box = $('#rquickStarts');
  if (!box) return;
  if (S.fromPick) {
    box.style.display = 'none';
    return;
  }
  const picks = [];
  const prefer = [
    S.buildings.find((b) => b.cat === 'library'),
    S.buildings.find((b) => b.cat === 'dorm' && /一区|1区|南/.test(b.name)) || S.buildings.find((b) => b.cat === 'dorm'),
    S.buildings.find((b) => b.cat === 'teach'),
    S.buildings.find((b) => b.cat === 'canteen'),
  ].filter(Boolean);
  for (const b of prefer) {
    if (!picks.some((x) => x.id === b.id)) picks.push(b);
  }
  box.innerHTML = picks.map((b) => `<button data-qbid="${esc(b.id)}">从 ${esc(b.name)} 出发</button>`).join('');
  box.style.display = picks.length ? 'flex' : 'none';
  box.querySelectorAll('[data-qbid]').forEach((btn) => {
    btn.onclick = () => {
      const b = S.byId.get(btn.dataset.qbid);
      if (!b) return;
      const c = centroid(b);
      const n = G.nearestNode(S.walk, c[0], c[1]);
      S.fromPick = { lngLat: n.snap || c, node: n.node, label: b.name };
      $('#rfrom').value = b.name;
      saveLastFrom(S.fromPick);
      renderQuickStarts();
      if (S.toPick) doRoute();
    };
  });
}

function stepArrowSymbol(kind) {
  if (kind === 'left') return '↰';
  if (kind === 'right') return '↱';
  if (kind === 'end') return '★';
  return '↑';
}

function enterNavFocusMode() {
  if (!S.route) return;
  S.navFocused = true;
  document.body.classList.add('nav-focus');
  $('#routeSheet').classList.remove('show');
  const bp = $('#bpanel');
  if (bp) bp.classList.remove('show');
  updateFocusNavHud(S.route.dist, S.route.steps.minutes, S.route.firstStep, (S.route.steps[0] && S.route.steps[0].kind) || 'start');
  // 聚焦起点或实时 GPS 位置进入跟走视角
  const focusPt = S.myPos || (S.route.coords && S.route.coords[0]);
  if (focusPt) {
    const nxt = S.route.coords && S.route.coords[Math.min(2, S.route.coords.length - 1)];
    const brg = nxt ? G.bearing(focusPt, nxt) : 0;
    cam({ center: focusPt, zoom: 18.6, pitch: 52, bearing: brg, duration: 700 });
  }
  notifyHostNav({
    active: true,
    dest: S.route.destLabel,
    remainMeters: Math.round(S.route.dist),
    totalMeters: Math.round(S.route.dist),
    minutes: S.route.steps.minutes,
    nextStep: S.route.firstStep,
  });
  if (S.myPos) updateLiveNavProgress(S.myPos[0], S.myPos[1]);
  startRouteWatch();
}

function exitNavFocusMode() {
  S.navFocused = false;
  document.body.classList.remove('nav-focus');
}

function updateFocusNavHud(remainMeters, remainMin, stepText, stepKind) {
  const rt = S.route;
  if (!rt) return;
  const near = remainMeters <= 45;
  const arrived = remainMeters <= 18;
  $('#navTopArrow').textContent = arrived ? '★' : stepArrowSymbol(stepKind);
  $('#navTopStep').textContent = arrived ? `已到达 ${rt.destLabel} 附近` : (stepText || rt.firstStep || '沿路线步行');
  $('#navTopDest').textContent = `前往 ${rt.destLabel}`;
  $('#navBotRemain').textContent = arrived ? '已到达附近' : `剩 ${fmtDist(remainMeters)} · 约 ${remainMin} 分钟`;
  $('#navBotSub').textContent = rt.destRoom
    ? `目标楼层：${rt.destRoom.level != null ? rt.destRoom.level + 'F ' : ''}${rt.destRoom.no || ''}`
    : `全程 ${fmtDist(rt.dist)}`;

  const b = rt.destBuilding;
  const hasFloors = b && (S.index.floors[b.mapid] || []).length > 0;
  const btnInd = $('#navBotIndoor');
  if (btnInd) {
    if (hasFloors) {
      btnInd.style.display = '';
      btnInd.textContent = near ? '已靠近 · 进楼内' : '楼内导航';
      btnInd.classList.toggle('pulse', near);
    } else {
      btnInd.style.display = 'none';
      btnInd.classList.remove('pulse');
    }
  }
}

async function enterIndoorNavFromRoute() {
  const rt = S.route;
  const b = rt && rt.destBuilding;
  if (!b) return;
  const room = rt.destRoom;
  const levels = S.index.floors[b.mapid] || [];
  const entryLv = levels.includes(1) ? 1 : (levels.length ? Math.min(...levels) : 1);
  const targetLv = (room && room.level != null) ? room.level : entryLv;
  await enterBuilding(b, targetLv);
  if (room && S.roomGeo && S.roomGeo.features) {
    const match = S.roomGeo.features.find((f) => {
      const p = f.properties;
      return (room.gid != null && p.gid === room.gid) ||
        (room.no && p.no === room.no && (room.level == null || p.level === room.level)) ||
        (room.name && p.name === room.name);
    });
    if (match) {
      // 以室外路线实际抵达楼栋的坐标作为 1F 入楼点，再用真实走廊 A* 自动规划到目标房间
      const approachPt = (rt.coords && rt.coords.length) ? rt.coords[rt.coords.length - 1] : centroid(b);
      const startSpec = { level: entryLv, gid: null, lngLat: approachPt, label: '楼栋入口' };
      const endSpec = {
        level: match.properties.level ?? targetLv,
        gid: match.properties.gid,
        lngLat: polyCentroid(match.geometry),
        label: match.properties.no || match.properties.name || '目标房间',
      };
      planSameBuildingIndoor(startSpec, endSpec);
    }
  }
}

function initRoute() {
  $('#rgo').onclick = doRoute;
  const rStartNav = $('#rStartNav');
  if (rStartNav) rStartNav.onclick = () => enterNavFocusMode();
  const useMyPos = $('#ruseMyPos');
  if (useMyPos) useMyPos.onclick = () => locate(true);
  const rEnterIndoor = $('#rEnterIndoor');
  if (rEnterIndoor) rEnterIndoor.onclick = () => enterIndoorNavFromRoute();

  // 专注导航模式控件
  const navRecenter = $('#navRecenter');
  if (navRecenter) {
    navRecenter.onclick = () => {
      const pt = S.myPos || (S.route && S.route.coords && S.route.coords[0]);
      if (pt) cam({ center: pt, zoom: 18.6, pitch: 52, duration: 500 });
    };
  }
  const navShowSteps = $('#navShowSteps');
  if (navShowSteps) {
    navShowSteps.onclick = () => {
      const rs = $('#routeSheet');
      rs.classList.toggle('show');
      if (rs.classList.contains('show')) fitMobileSheet(rs);
    };
  }
  const navBotIndoor = $('#navBotIndoor');
  if (navBotIndoor) navBotIndoor.onclick = () => enterIndoorNavFromRoute();
  const navBotStop = $('#navBotStop');
  if (navBotStop) navBotStop.onclick = () => clearRoute();

  $('#rswap').onclick = () => {
    const a = $('#rfrom').value, b = $('#rto').value;
    $('#rfrom').value = b; $('#rto').value = a;
    const ta = S.fromPick, tb = S.toPick;
    S.fromPick = tb; S.toPick = ta;
    renderQuickStarts();
  };
  $('#rpickFrom').onclick = () => startPick('from');
  $('#rpickTo').onclick = () => startPick('to');
  $('#rclear').onclick = () => clearRoute();
  $('#rtclose').onclick = () => {
    $('#routeSheet').classList.remove('show');
    if (!S.navFocused) $$('.dockbtn').forEach((x) => x.classList.toggle('active', x.dataset.tab === 'map'));
  };
}

function clearRoute() {
  stopRouteWatch();
  exitNavFocusMode();
  S.route = null;
  S.toPick = null;
  S.indNavTarget = null;
  S.indPlan = null;
  const rs = S.map && S.map.getSource('route');
  if (rs) rs.setData({ type: 'FeatureCollection', features: [] });
  for (const m of S.markers.route) m.remove();
  S.markers.route = [];
  $('#rto').value = '';
  $('#rsummary').classList.remove('show');
  $('#rsteps').classList.remove('show');
  $('#rsteps').innerHTML = '';
  const rc = $('#rclear');
  if (rc) rc.style.display = 'none';
  const rsn = $('#rStartNav');
  if (rsn) rsn.style.display = 'none';
  const rei = $('#rEnterIndoor');
  if (rei) rei.style.display = 'none';
  $('#routeSheet').classList.remove('show');
  $$('.dockbtn').forEach((x) => x.classList.toggle('active', x.dataset.tab === 'map'));
  notifyHostNav(null);
  toast('已结束导航');
}

function notifyHostNav(payload) {
  try {
    if (window.MjuHost && window.MjuHost.onNavigationUpdate) {
      window.MjuHost.onNavigationUpdate(payload ? JSON.stringify(payload) : '');
    }
  } catch (e) {}
}

function haversineM(lng1, lat1, lng2, lat2) {
  const R = 6371000;
  const r1 = (lat1 * Math.PI) / 180;
  const r2 = (lat2 * Math.PI) / 180;
  const dLat = r2 - r1;
  const dLng = ((lng2 - lng1) * Math.PI) / 180;
  const a = Math.sin(dLat / 2) ** 2 + Math.cos(r1) * Math.cos(r2) * Math.sin(dLng / 2) ** 2;
  return 2 * R * Math.asin(Math.min(1, Math.sqrt(a)));
}

function updateGpsMarker(lng, lat) {
  S.myPos = [lng, lat];
  if (!S.map) return;
  if (!S.markers.gps) {
    const el = document.createElement('div');
    el.className = 'mk gps';
    S.markers.gps = new maplibregl.Marker({ element: el }).setLngLat([lng, lat]).addTo(S.map);
  } else {
    S.markers.gps.setLngLat([lng, lat]);
  }
}

function updateLiveNavProgress(lng, lat) {
  if (!S.route || !S.route.coords || S.route.coords.length < 2) return;
  const cc = S.index && S.index.center;
  if (cc && haversineM(lng, lat, cc.lng, cc.lat) > 3500) return;

  const coords = S.route.coords;
  let bestIdx = 0;
  let bestD = Infinity;
  for (let i = 0; i < coords.length; i++) {
    const d = haversineM(lng, lat, coords[i][0], coords[i][1]);
    if (d < bestD) { bestD = d; bestIdx = i; }
  }
  let rem = bestD;
  for (let i = bestIdx; i < coords.length - 1; i++) {
    rem += haversineM(coords[i][0], coords[i][1], coords[i + 1][0], coords[i + 1][1]);
  }
  const remMin = Math.max(1, Math.round(rem / 75));
  const indoor = S.route.indoorHtml || '';
  const sum = $('#rsummary');
  // 找到当前离定位点最近的下一步转向提示
  let curStep = S.route.steps[0];
  let bestStepD = Infinity;
  for (const st of S.route.steps) {
    const pt = st.coords && st.coords[0];
    if (!pt) continue;
    const d = haversineM(lng, lat, pt[0], pt[1]);
    if (d < bestStepD) { bestStepD = d; curStep = st; }
  }
  const stepText = (curStep && curStep.text) || S.route.firstStep || '沿路线步行';
  const stepKind = (curStep && curStep.kind) || 'start';

  if (rem <= 18) {
    sum.innerHTML = `<b style="color:var(--accent-2)">已到达终点附近</b>${indoor}`;
    if (S.navFocused) {
      notifyHostNav({
        active: true,
        dest: S.route.destLabel || '目的地',
        remainMeters: 0,
        totalMeters: Math.round(S.route.dist || 1),
        minutes: 0,
        nextStep: '已到达目的地附近，可开启楼内导航',
      });
    }
  } else {
    sum.innerHTML = `剩余 <b>${fmtDist(rem)}</b> · 约 <b>${remMin}</b> 分钟（全程 ${fmtDist(S.route.dist)}）${indoor}`;
    if (S.navFocused) {
      notifyHostNav({
        active: true,
        dest: S.route.destLabel || '目的地',
        remainMeters: Math.round(rem),
        totalMeters: Math.round(S.route.dist || rem),
        minutes: remMin,
        nextStep: stepText,
      });
    }
  }
  updateFocusNavHud(rem, remMin, stepText, stepKind);
}

function stopRouteWatch() {
  if (S.watchId != null && navigator.geolocation) {
    try { navigator.geolocation.clearWatch(S.watchId); } catch (e) {}
  }
  S.watchId = null;
}

function startRouteWatch() {
  stopRouteWatch();
  if (!navigator.geolocation || S.instant) return;
  try {
    S.watchId = navigator.geolocation.watchPosition(
      (pos) => {
        const { longitude, latitude } = pos.coords;
        updateGpsMarker(longitude, latitude);
        updateLiveNavProgress(longitude, latitude);
      },
      () => {},
      { enableHighAccuracy: true, maximumAge: 3000, timeout: 10000 },
    );
  } catch (e) {}
}

function startPick(which) {
  S.pickMode = which;
  toast(which === 'from' ? '点击地图选择起点' : '点击地图选择终点', 3000);
  $('#map').style.cursor = 'crosshair';
}

function applyPick(lngLat) {
  const which = S.pickMode;
  S.pickMode = null;
  $('#map').style.cursor = '';
  const node = G.nearestNode(S.walk, lngLat[0], lngLat[1]);
  const label = node.snap ? `地图选点 (${lngLat[0].toFixed(5)}, ${lngLat[1].toFixed(5)})` : '地图选点';
  if (which === 'from') {
    S.fromPick = { lngLat, node: node.node, label };
    $('#rfrom').value = label;
    saveLastFrom(S.fromPick);
    renderQuickStarts();
  } else {
    S.toPick = { lngLat, node: node.node, label };
    $('#rto').value = label;
  }
  if (S.fromPick && S.toPick) doRoute();
}

async function setRouteTo(kind, obj) {
  if (kind === 'building') {
    const b = obj;
    const c = centroid(b);
    const n = G.nearestNode(S.walk, c[0], c[1]);
    S.toPick = { lngLat: n.snap || c, node: n.node, label: b.name, building: b };
    $('#rto').value = b.name;
  } else if (kind === 'room') {
    const b = S.byMapid.get(obj.bmap);
    if (!b) return;
    const bc = centroid(b);
    const rc = obj.center;
    const dM = rc ? Math.hypot((rc[0] - bc[0]) * 99000, (rc[1] - bc[1]) * 111000) : 9999;
    // 若原始房间几何相对楼栋本体发生坐标偏移（如 04001~04003 错标到图书馆处），室外终点自动吸附至真实楼栋
    const targetPt = dM <= 60 ? rc : bc;
    const n = G.nearestNode(S.walk, targetPt[0], targetPt[1]);
    S.toPick = { lngLat: n.snap || targetPt, node: n.node, label: `${b.name} ${obj.no}`, building: b, room: obj };
    $('#rto').value = `${b.name} ${obj.no}`;
  } else if (kind === 'poi') {
    const lng = parseFloat(obj.lng ?? obj.lon), lat = parseFloat(obj.lat);
    if (!isFinite(lng) || !isFinite(lat)) return;
    const lngLat = [lng, lat];
    const n = G.nearestNode(S.walk, lng, lat);
    const label = obj.name || '目的地';
    S.toPick = { lngLat: n.snap || lngLat, node: n.node, label, poi: obj };
    $('#rto').value = label;
  } else if (kind === 'lnglat') {
    const n = G.nearestNode(S.walk, obj[0], obj[1]);
    S.toPick = { lngLat: obj, node: n.node, label: '地图选点' };
    $('#rto').value = '地图选点';
  }
}

function ensureFrom() {
  if (S.fromPick) {
    renderQuickStarts();
    return true;
  }
  // 1) 优先使用校内真实 GPS 位置
  if (S.myPos) {
    const cc = S.index && S.index.center;
    const d = cc ? haversineM(S.myPos[0], S.myPos[1], cc.lng, cc.lat) : 0;
    if (d <= 3500) {
      const n = G.nearestNode(S.walk, S.myPos[0], S.myPos[1]);
      S.fromPick = { lngLat: S.myPos, node: n.node, label: '我的位置' };
      $('#rfrom').value = '我的位置';
      renderQuickStarts();
      return true;
    }
  }
  // 2) 其次恢复用户上次手动选过的校园起点（不再硬编码北门）
  const last = loadLastFrom();
  if (last) {
    S.fromPick = last;
    $('#rfrom').value = last.label;
    renderQuickStarts();
    return true;
  }
  // 3) 均无时展示快速起点胶囊，由用户点「我的位置」或任选出发地
  $('#rfrom').value = '';
  renderQuickStarts();
  return false;
}

function doRoute() {
  if (S.indoor) exitIndoor(true);
  exitNavFocusMode();
  if (!ensureFrom()) {
    $('#routeSheet').classList.add('show');
    fitMobileSheet($('#routeSheet'));
    $$('.dockbtn').forEach((x) => x.classList.toggle('active', x.dataset.tab === 'route'));
    toast('请先点「我的位置」定位或选择出发起点', 3000);
    return;
  }
  if (!S.toPick) { toast('请先选择终点'); return; }
  const from = S.fromPick, to = S.toPick;
  // 同栋楼内起终点：直接进入楼内真实走廊寻路，不走室外绕路
  if (from.building && to.building && from.building.mapid === to.building.mapid && from.room && to.room) {
    (async () => {
      await enterBuilding(to.building, from.room.level ?? 1);
      planSameBuildingIndoor(
        { level: from.room.level ?? 1, gid: from.room.gid, lngLat: from.room.center, label: from.room.label || from.room.no || '起点' },
        { level: to.room.level ?? 1, gid: to.room.gid, lngLat: to.room.center, label: to.room.label || to.room.no || '终点' },
      );
    })();
    return;
  }

  const g = S.walk;
  const r = G.aStar(g, from.node, to.node);
  if (!r) { toast('这两点之间暂无步行路径'); return; }

  const coords = r.path.map((i) => g.nodeLngLat(i));
  // 起终点吸附段
  if (from.lngLat) coords.unshift(from.lngLat);
  if (to.lngLat) coords.push(to.lngLat);

  const steps = G.buildSteps(coords);
  const indoor = to.room ? `<span style="color:var(--accent-2)"> · 楼内 ${to.room.level != null ? to.room.level : '?'}F ${esc(to.room.no || '')}</span>` : '';
  const list = steps.slice();
  if (to.room) {
    list.push({
      text: `进入 ${esc((to.building && to.building.name) || '')}，前往 ${to.room.level != null ? to.room.level : '?'} 层 ${esc(to.room.no || '')}${to.room.name ? '（' + esc(to.room.name) + '）' : ''}`,
      dist: 0,
      isIndoorStep: true,
    });
  }
  S.route = {
    coords,
    steps,
    dist: steps.total,
    destLabel: to.label || '目的地',
    destBuilding: to.building || null,
    destRoom: to.room || null,
    firstStep: (list[0] && list[0].text) || '沿路线步行',
    indoorHtml: indoor,
  };

  S.map.getSource('route').setData({
    type: 'FeatureCollection',
    features: [{ type: 'Feature', properties: {}, geometry: { type: 'LineString', coordinates: coords } }],
  });

  // 起终点标记
  for (const m of S.markers.route) m.remove();
  S.markers.route = [];
  for (const [pt, cls, txt, bg] of [[coords[0], 'pin', '起', 'linear-gradient(140deg,#37e0c8,#4da3ff)'], [coords[coords.length - 1], 'pin', '终', 'linear-gradient(140deg,#fb7185,#ef4444)']]) {
    const el = document.createElement('div');
    el.className = 'mk ' + cls;
    el.style.background = bg;
    el.innerHTML = `<span>${txt}</span>`;
    S.markers.route.push(new maplibregl.Marker({ element: el }).setLngLat(pt).addTo(S.map));
  }

  const box = coords.reduce((acc, c) => acc.extend(c), new maplibregl.LngLatBounds(coords[0], coords[0]));
  // 路线预览态：平滑展示全程 3D 俯瞰，点「开始导航」才进入纯净专注模式
  const wide = window.innerWidth > 820;
  const opt3d = $('#opt3d');
  const keep3d = !opt3d || opt3d.checked !== false;
  S.map.fitBounds(box, {
    padding: wide
      ? { top: 120, bottom: 130, left: 150, right: 420 }
      : { top: 100, bottom: 320, left: 50, right: 50 },
    pitch: keep3d ? 34 : 0,
    maxZoom: 18.8,
    duration: S.instant ? 0 : 750,
  });

  // 路线预览摘要 + 「▶ 开始导航」按钮 + 步骤列表
  const sum = $('#rsummary');
  sum.classList.add('show');
  sum.innerHTML = `路线预览 · 全程 <b>${fmtDist(steps.total)}</b> · 约 <b>${steps.minutes}</b> 分钟${indoor}`;
  const rc = $('#rclear');
  if (rc) rc.style.display = '';
  const rsn = $('#rStartNav');
  if (rsn) rsn.style.display = '';
  const hasDestIndoor = to.building && (S.index.floors[to.building.mapid] || []).length > 0;
  const rei = $('#rEnterIndoor');
  if (rei) rei.style.display = hasDestIndoor ? '' : 'none';

  const ol = $('#rsteps');
  ol.classList.add('show');
  ol.innerHTML = '';
  list.forEach((st, i) => {
    const li = document.createElement('li');
    li.innerHTML = `<span class="idx">${i + 1}</span><span class="txt">${esc(st.text)}</span>
      <span class="dist">${st.dist > 3 ? fmtDist(st.dist) : (st.isIndoorStep ? '进入 ›' : '')}</span>`;
    li.onclick = () => {
      if (st.isIndoorStep) {
        enterIndoorNavFromRoute();
        return;
      }
      const c = st.coords && st.coords[Math.floor((st.coords.length - 1) / 2)];
      if (c) cam({ center: c, zoom: 19 });
    };
    ol.appendChild(li);
  });

  if (window.innerWidth <= 820) {
    const bp = $('#bpanel');
    if (bp) bp.classList.remove('show');
    $$('.dockbtn').forEach((x) => x.classList.toggle('active', x.dataset.tab === 'route'));
  }
  $('#routeSheet').classList.add('show');
  fitMobileSheet($('#routeSheet'));
}

/* ============================================================ 课表 */
const SCHED_PERIOD_TIMES = [
  '08:30', '09:25', '10:30', '11:25',
  '14:00', '14:55', '15:50', '16:45',
  '18:30', '19:25', '', '', '', '',
];
const SCHED_COLORS = [
  ['#4A6FE3', 'rgba(74,111,227,0.80)'],
  ['#2E9E8F', 'rgba(46,158,143,0.80)'],
  ['#E07A3F', 'rgba(224,122,63,0.80)'],
  ['#B65FCF', 'rgba(182,95,207,0.80)'],
  ['#D94D6A', 'rgba(217,77,106,0.80)'],
  ['#5AA02C', 'rgba(90,160,44,0.80)'],
];
const SCHED_CONFLICT_COLOR = ['#D9534F', 'rgba(217,83,79,0.82)'];
const SCHED_SLOT_PX = 46;

/**
 * 周次解析 —— 与 Kotlin 侧 `Weeks.parse` 同一口径。
 *
 * 旧实现把整串里的「单/双」当全局标记：
 *   `9-11周(单),12-14周` → 12-14 也被滤成奇数周，偶数周整段课消失。
 * 现在按逗号分段，单双只作用于本段；顺带认全角顿号、`~`、`—`、`至`。
 */
function parseCourseWeeks(spec) {
  const s = (spec || '').toString().trim()
    .replace(/[周第\s]/g, '')
    .replace(/[，、;；]/g, ',')
    .replace(/[~～—–－−‐‑至]/g, '-')
    .replace(/（/g, '(').replace(/）/g, ')');
  if (!s) return new Set();
  const out = new Set();
  for (const rawPart of s.split(',')) {
    if (!rawPart) continue;
    const oddOnly = rawPart.includes('单');
    const evenOnly = rawPart.includes('双');
    const cleaned = rawPart.replace(/[单双()]/g, '');
    const partWeeks = new Set();
    const range = cleaned.split('-');
    for (const piece of range) {
      const n = parseInt(piece, 10);
      if (!isNaN(n)) partWeeks.add(n);
    }
    if (range.length === 2) {
      const a = parseInt(range[0], 10);
      const b = parseInt(range[1], 10);
      if (!isNaN(a) && !isNaN(b) && a <= b) {
        for (let w = a; w <= b; w++) partWeeks.add(w);
      }
    }
    for (const w of partWeeks) {
      if (w < 1 || w > 40) continue;
      if (oddOnly && !evenOnly && w % 2 !== 1) continue;
      if (evenOnly && !oddOnly && w % 2 !== 0) continue;
      out.add(w);
    }
  }
  return out;
}

/**
 * 课程周次：优先用 App 下发的 `activeWeeks`（Kotlin `Weeks.parse` 的唯一结果）。
 * 两套解析器各写一遍必然漂移，所以只要带了数组就完全信任它，
 * 文本解析只作为老数据 / 网页直开时的兜底。
 */
function courseWeeksOf(c) {
  if (Array.isArray(c.activeWeeks)) {
    return new Set(c.activeWeeks.map((w) => Number(w)).filter((w) => w > 0));
  }
  return parseCourseWeeks(c.weeks || c.weekText || '');
}

function isCourseActiveInWeek(c, week) {
  if (!week || week <= 0) return true;
  const set = courseWeeksOf(c);
  return set.size === 0 || set.has(week);
}

/** 星期归一：0 与 7 都算周日，字符串转数字，越界返回 0（丢弃）。 */
function normalizeDay(v) {
  const n = Number(v);
  if (!isFinite(n)) return 0;
  if (n === 0) return 7;
  return n >= 1 && n <= 7 ? Math.round(n) : 0;
}

/** 网格节次上限：跟着数据走，13/14 节的课不再被硬性截断。 */
function maxSectionOf(courses) {
  let m = 12;
  for (const c of courses) {
    const e = Math.max(Number(c.endSection) || 0, Number(c.startSection) || 0);
    if (e > m) m = e;
  }
  return Math.min(14, Math.max(12, Math.round(m)));
}

function buildScheduleDayBlocks(courses, day, maxPeriod = 12) {
  const ordered = courses.filter((c) => normalizeDay(c.day) === day);
  if (!ordered.length) return [];
  const out = [];
  for (let p = 1; p <= maxPeriod; p++) {
    const active = ordered.filter((c) => {
      const sp = Math.max(1, Number(c.startSection) || 1);
      const ep = Math.max(sp, Number(c.endSection) || sp);
      return p >= sp && p <= ep;
    });
    if (!active.length) continue;
    const last = out[out.length - 1];
    const same = last && last.endPeriod === p - 1 &&
      last.courses.length === active.length &&
      last.courses.every((x, idx) => x === active[idx]);
    if (same) {
      last.endPeriod = p;
      last.periodCount = last.endPeriod - last.startPeriod + 1;
    } else {
      out.push({ startPeriod: p, endPeriod: p, periodCount: 1, courses: active, isConflict: active.length > 1 });
    }
  }
  return out;
}

function colorIndexForCourse(c) {
  if (typeof c.colorIndex === 'number' && !isNaN(c.colorIndex)) {
    return Math.abs(c.colorIndex) % SCHED_COLORS.length;
  }
  let h = 0;
  const s = c.name || '';
  for (let i = 0; i < s.length; i++) h = ((h * 31) + s.charCodeAt(i)) | 0;
  return Math.abs(h) % SCHED_COLORS.length;
}

function initSchedule() {
  const sheet = $('#schedSheet');
  $('#sclose').onclick = () => {
    sheet.classList.remove('show');
    $$('.dockbtn').forEach((x) => x.classList.toggle('active', x.dataset.tab === 'map'));
  };
  const sched = S.sched || { term: '本学期', currentWeek: 0, totalWeeks: 20, courses: [] };
  const allCourses = Array.isArray(sched.courses) ? sched.courses : [];
  const curWeek = Number(sched.currentWeek) || 0;
  const totalWeeks = Math.max(1, Number(sched.totalWeeks) || 20);
  if (S.schedWeek === null || (S.schedWeek > totalWeeks)) {
    S.schedWeek = curWeek > 0 && curWeek <= totalWeeks ? curWeek : 0;
  }

  $('#schedTitle').textContent = (sched.term || '本学期').replace(/-\s*第/, ' 第') + ' 课表';
  renderScheduleWeekBar(totalWeeks, curWeek);
  renderScheduleGrid(allCourses, curWeek);
}

function renderScheduleWeekBar(totalWeeks, curWeek) {
  const bar = $('#schedWeeks');
  if (!bar) return;
  const sel = S.schedWeek || 0;
  let html = `<button class="swk ${sel === 0 ? 'on' : ''}" data-week="0">全部</button>`;
  for (let w = 1; w <= totalWeeks; w++) {
    const isToday = w === curWeek;
    const cls = ['swk', sel === w ? 'on' : '', isToday ? 'today' : ''].filter(Boolean).join(' ');
    html += `<button class="${cls}" data-week="${w}">${isToday ? `第${w}周·本周` : `第${w}周`}</button>`;
  }
  bar.innerHTML = html;
  bar.querySelectorAll('.swk').forEach((btn) => {
    btn.onclick = () => {
      S.schedWeek = Number(btn.dataset.week) || 0;
      const sched = S.sched || { courses: [], currentWeek: 0, totalWeeks: 20 };
      renderScheduleWeekBar(Math.max(1, Number(sched.totalWeeks) || 20), Number(sched.currentWeek) || 0);
      renderScheduleGrid(Array.isArray(sched.courses) ? sched.courses : [], Number(sched.currentWeek) || 0);
    };
  });
  const activeBtn = bar.querySelector('.swk.on');
  if (activeBtn && activeBtn.scrollIntoView) {
    activeBtn.scrollIntoView({ inline: 'center', block: 'nearest' });
  }
}

function renderScheduleGrid(allCourses, curWeek) {
  const grid = $('#schedgrid');
  const meta = $('#schedMeta');
  if (!grid) return;
  const selWeek = S.schedWeek || 0;
  const shown = allCourses.filter((c) => isCourseActiveInWeek(c, selWeek));
  if (meta) {
    if (!allCourses.length) {
      meta.textContent = '暂无课程 · 请先同步或添加';
    } else if (selWeek > 0) {
      meta.textContent = `第 ${selWeek} 周${selWeek === curWeek ? '（本周）' : ''} · ${shown.length} 门课`;
    } else {
      meta.textContent = `全部周次 · ${shown.length} 门课`;
    }
  }

  const days = ['一', '二', '三', '四', '五', '六', '日'];
  const maxSec = maxSectionOf(shown.length ? shown : allCourses);
  const colHeight = maxSec * SCHED_SLOT_PX;
  const courseRegistry = [];

  let timesHtml = '<div class="sched-times">';
  for (let sec = 1; sec <= maxSec; sec++) {
    const t = SCHED_PERIOD_TIMES[sec - 1] || '';
    timesHtml += `<div class="tcell"><b>${sec}</b>${t ? `<span>${t}</span>` : ''}</div>`;
  }
  timesHtml += '</div>';

  let daysHtml = '';
  for (let day = 1; day <= 7; day++) {
    const blocks = buildScheduleDayBlocks(shown, day, maxSec);
    let slots = '';
    for (let sec = 1; sec <= maxSec; sec++) {
      slots += '<div class="sched-slot"><div class="sched-slot-in"></div></div>';
    }
    let blocksHtml = '';
    for (const b of blocks) {
      const first = b.courses[0];
      const [c1, c2] = b.isConflict ? SCHED_CONFLICT_COLOR : SCHED_COLORS[colorIndexForCourse(first)];
      const top = (b.startPeriod - 1) * SCHED_SLOT_PX + 1.5;
      const height = b.periodCount * SCHED_SLOT_PX - 3;
      const idx = courseRegistry.length;
      courseRegistry.push(b.courses);
      const namesHtml = b.courses.map((each) => `<div class="c1">${esc(each.name)}</div>`).join('');
      const roomHtml = !b.isConflict && first.room ? `<div class="c2">@${esc(first.room)}</div>` : '';
      const teacherHtml = !b.isConflict && b.periodCount >= 2 && first.teacher
        ? `<div class="c3">${esc(first.teacher)}</div>` : '';
      const badgeHtml = b.isConflict ? `<div class="c-badge">冲突 ${b.courses.length} 门</div>` : '';
      const isDense = b.periodCount >= 2 && (
        (first.name || '').length >= 8 ||
        (first.room || '').length >= 6 ||
        (first.teacher || '').length >= 8
      );
      const sizeCls = b.periodCount <= 1 ? 'xs' : (isDense ? 'dense' : '');
      blocksHtml += `<div role="button" tabindex="0" class="sched-block ${sizeCls}" data-b="${idx}" style="top:${top}px;height:${height}px;background:linear-gradient(155deg,${c1},${c2})">
        ${badgeHtml}${namesHtml}${roomHtml}${teacherHtml}
      </div>`;
    }
    daysHtml += `<div class="sched-day" style="height:${colHeight}px">${slots}${blocksHtml}</div>`;
  }

  const emptyHint = !allCourses.length
    ? '<div class="sched-empty">还没有课表数据，请在「课表」或「我的 → 教务同步」导入后查看</div>'
    : (!shown.length ? `<div class="sched-empty">第 ${selWeek} 周暂无课程，可点上方「全部」或其他周次查看</div>` : '');

  grid.innerHTML = `
    <div class="sched-days-hd">
      <div class="tspacer"></div>
      ${days.map((d) => `<div class="hd">周${d}</div>`).join('')}
    </div>
    <div class="sched-body">
      ${emptyHint}
      <div class="sched-cols">${timesHtml}${daysHtml}</div>
    </div>`;

  grid.querySelectorAll('.sched-block').forEach((el) => {
    el.onclick = () => {
      const list = courseRegistry[+el.dataset.b] || [];
      const target = list.find((x) => x.room) || list[0];
      if (list.length > 1) {
        toast('该时段冲突：' + list.map((x) => x.name).join(' / '), 2600);
      }
      if (target) goCourse(target);
    };
  });
}

async function goCourse(c) {
  if (!c) return;
  if (!c.room) { toast(c.name + ' 无固定教室'); return; }
  const hit = S.roomRows.find((r) => r[0] === c.room);
  if (!hit) { toast(`找不到教室 ${c.room}`); return; }
  const b = S.byMapid.get(hit[3]);
  if (!b) return;
  toast(`${c.name} · ${b.name} ${hit[0]} · ${hit[4]}F`);
  await selectBuilding(b);
  await enterBuilding(b, hit[4]);
  const f = ((S.roomGeo && S.roomGeo.features) || []).find((x) => x.properties.gid === hit[5]);
  if (f) {
    selectRoom(f);
    await setRouteTo('room', { bmap: hit[3], level: hit[4], no: hit[0], center: polyCentroid(f.geometry) });
    doRoute();
  }
}

/* ============================================================ 图层面板 */
function initLayers() {
  const sheet = $('#layerSheet');
  const lclose = $('#lclose');
  if (lclose) {
    lclose.onclick = () => {
      sheet.classList.remove('show');
      $$('.dockbtn').forEach((x) => x.classList.toggle('active', x.dataset.tab === 'map'));
    };
  }
  const list = $('#layerlist');
  const defs = [
    ['l-green', '绿地', CAT_COLOR.sport],
    ['l-water', '校内水系', '#38bdf8'],
    ['l-env-water', '溪源江与周边水系', '#0284c7'],
    ['l-yzdm', '广场与硬质地面', '#64748b'],
    ['l-roadArea', '铺装路面', '#94a3b8'],
    ['l-parking', '停车场', '#475569'],
    ['l-track', '操场与球场标线', '#fb923c'],
    ['l-roads', '校内道路', '#7c8ea8'],
    ['l-env-roads', '周边路网', '#4b5e78'],
    ['l-trees', '树木', '#34d399'],
    ['l-gnm', '运动场功能区', '#22c58e'],
  ];
  list.innerHTML = defs.map(([id, name, c]) =>
    `<div class="lyr" data-layer="${id}">
      <span class="sw2" style="background:${c}"></span><span>${name}</span>
      <span class="cnt">显示</span>
    </div>`).join('');
  list.querySelectorAll('.lyr').forEach((el) => {
    el.onclick = () => {
      const id = el.dataset.layer;
      const vis = S.map.getLayoutProperty(id, 'visibility');
      const next = vis === 'none' ? 'visible' : 'none';
      S.map.setLayoutProperty(id, 'visibility', next);
      if (id === 'l-gnm') S.map.setLayoutProperty('l-gnm-line', 'visibility', next);
      if (id === 'l-env-water') S.map.setLayoutProperty('l-env-waterways', 'visibility', next);
      if (id === 'l-trees') S.map.setLayoutProperty('l-trees-shadow', 'visibility', next);
      el.querySelector('.cnt').textContent = next === 'none' ? '隐藏' : '显示';
      el.style.opacity = next === 'none' ? '.45' : '1';
    };
  });

  $('#optLabels').onchange = updateMarkerVisibility;
  $('#optPoi').onchange = updateMarkerVisibility;
  $('#optTrees').onchange = (e) => {
    const v = e.target.checked ? 'visible' : 'none';
    S.map.setLayoutProperty('l-trees', 'visibility', v);
    S.map.setLayoutProperty('l-trees-shadow', 'visibility', v);
  };
  $('#opt3d').onchange = (e) => set3D(e.target.checked);
}

function set3D(on) {
  S.map.setLayoutProperty('l-buildings-3d', 'visibility', on ? 'visible' : 'none');
  S.map.setLayoutProperty('l-buildings-3d-upper', 'visibility', on ? 'visible' : 'none');
  S.map.setLayoutProperty('l-buildings-shadow', 'visibility', on ? 'visible' : 'none');
  S.map.setLayoutProperty('l-env-buildings', 'visibility', on ? 'visible' : 'none');
  S.map.setLayoutProperty('l-buildings-3d-dim', 'visibility', on && S.cat !== 'all' ? 'visible' : 'none');
  S.map.setLayoutProperty('l-buildings-2d', 'visibility', on ? 'none' : 'visible');
  $('#btn2d').classList.toggle('on', !on);
  if (!on) cam({ center: S.map.getCenter().toArray(), zoom: S.map.getZoom(), pitch: 0, bearing: 0 });
  else cam({ center: S.map.getCenter().toArray(), zoom: S.map.getZoom(), pitch: 45, bearing: 0 });
}

/* ============================================================ UI 绑定 */
function initUI() {
  initSearch();
  initCats();
  initRoute();
  initSchedule();
  initLayers();

  $('#bclose').onclick = () => {
    $('#bpanel').classList.remove('show');
    S.map.setFilter('l-buildings-sel', ['==', ['get', 'id'], '']);
  };
  $('#benter').onclick = () => {
    if (!S.sel) return;
    const levels = S.index.floors[S.sel.mapid] || [];
    enterBuilding(S.sel, levels.length ? Math.min(...levels.filter((x) => x >= 1)) || levels[0] : 1);
  };
  $('#broute').onclick = async () => {
    if (!S.sel) return;
    await setRouteTo('building', S.sel);
    doRoute();
  };
  $('#bshare').onclick = () => {
    if (!S.sel) return;
    const url = location.origin + location.pathname + '#b=' + S.sel.mapid;
    if (navigator.clipboard && navigator.clipboard.writeText) {
      navigator.clipboard.writeText(url).then(
        () => toast('已复制分享链接'),
        () => toast(url, 6000),
      );
    } else {
      toast(url, 6000);
    }
  };

  $('#rq').addEventListener('input', (e) => renderRoomList(e.target.value));
  initIndoorModal();

  $('#btn2d').onclick = () => set3D($('#opt3d').checked = !$('#opt3d').checked);
  $('#btnNorth').onclick = () => cam({ center: S.map.getCenter().toArray(), zoom: S.map.getZoom(), bearing: 0, pitch: 0 });
  $('#btnTheme').onclick = () => setTheme(S.theme === 'dark' ? 'light' : 'dark');
  $('#btnLocate').onclick = () => locate(false);
  trySilentLocate();

  $$('.dockbtn').forEach((b) => {
    b.onclick = () => {
      b.blur();
      const wasActive = b.classList.contains('active') && b.dataset.tab !== 'map';
      const tab = wasActive ? 'map' : b.dataset.tab;
      $$('.dockbtn').forEach((x) => x.classList.toggle('active', x.dataset.tab === tab));
      if (tab !== 'map') {
        const bp = $('#bpanel');
        if (bp) bp.classList.remove('show');
      }
      const rt = $('#routeSheet');
      const sc = $('#schedSheet');
      const ly = $('#layerSheet');
      rt.classList.toggle('show', tab === 'route');
      sc.classList.toggle('show', tab === 'schedule');
      ly.classList.toggle('show', tab === 'layers');
      if (tab === 'route') { fitMobileSheet(rt); ensureFrom(); }
      else if (tab === 'schedule') fitMobileSheet(sc);
      else if (tab === 'layers') fitMobileSheet(ly);
    };
  });
  window.addEventListener('resize', () => {
    for (const id of ['bpanel', 'routeSheet', 'schedSheet', 'layerSheet']) {
      const el = $('#' + id);
      if (el && el.classList.contains('show')) fitMobileSheet(el);
    }
  });

  // 深链接（支持页面内 hash 变化）
  const openFromHash = () => {
    const m = location.hash.match(/b=(\d{5})/);
    if (!m) return;
    const b = S.byMapid.get(m[1]);
    if (b) setTimeout(() => selectBuilding(b), 400);
  };
  openFromHash();
  window.addEventListener('hashchange', openFromHash);
}

function initIndoorModal() {
  const modal = $('#indoorModal');
  const svg = $('#indSvg');
  if (!modal || !svg) return;

  $('#indClose').onclick = () => exitIndoor();
  modal.addEventListener('click', (e) => { if (e.target === modal) exitIndoor(); });
  document.addEventListener('keydown', (e) => { if (e.key === 'Escape' && S.indoor) exitIndoor(); });

  $('#indQ').addEventListener('input', (e) => renderIndRoomList(e.target.value));
  $$('#indFilters .indf[data-kind]').forEach((btn) => {
    btn.onclick = () => {
      S.indFilter = btn.dataset.kind || 'all';
      $$('#indFilters .indf[data-kind]').forEach((x) => x.classList.toggle('on', x === btn));
      drawIndoor();
      renderIndRoomList($('#indQ').value);
    };
  });
  const btnNearestWc = $('#indNearestWc');
  if (btnNearestWc) {
    btnNearestWc.onclick = () => {
      if (!S.indoor || !S.roomGeo) return;
      const b = S.byMapid.get(S.indoor.bmap);
      const curLv = S.indoor.level;
      const startSpec = (S.indStart && S.indStart.bmap === S.indoor.bmap)
        ? S.indStart
        : (S.roomPick && S.roomPick.bmap === S.indoor.bmap
          ? { level: S.roomPick.level, gid: S.roomPick.gid, lngLat: S.roomPick.center, label: S.roomPick.label || '当前房间' }
          : { level: curLv, gid: null, lngLat: b ? centroid(b) : [0, 0], label: `${curLv}F 当前位置` });
      const wc = IN.findNearestFacilityRoom(S.roomGeo.features, startSpec.level, startSpec.lngLat, 'wc');
      if (!wc) { toast('该楼栋暂未标注卫生间'); return; }
      const endSpec = {
        level: wc.properties.level ?? curLv,
        gid: wc.properties.gid,
        lngLat: polyCentroid(wc.geometry),
        label: wc.properties.name || wc.properties.no || '卫生间',
      };
      if (planSameBuildingIndoor(startSpec, endSpec)) {
        toast(`已规划最近卫生间（${endSpec.level}F · 约 ${S.indPlan.totalMeters} 米）`);
      }
    };
  }
  const navJump = $('#indNavJump');
  if (navJump) {
    navJump.onclick = () => {
      const lv = Number(navJump.dataset.lv);
      const b = S.byMapid.get(S.indoor && S.indoor.bmap);
      if (!isFinite(lv) || !S.indoor) return;
      S.indoor.level = lv;
      resetIndView();
      drawIndoor();
      if (b) renderFloorRail(b, lv);
      renderIndRoomList($('#indQ').value);
    };
  }
  const navExit = $('#indNavExit');
  if (navExit) {
    navExit.onclick = () => {
      S.indNavTarget = null;
      S.indPlan = null;
      S.indStart = null;
      const b = S.byMapid.get(S.indoor && S.indoor.bmap);
      drawIndoor();
      if (b) renderFloorRail(b, S.indoor.level);
    };
  }
  const btnSetStart = $('#indSetStart');
  if (btnSetStart) {
    btnSetStart.onclick = () => {
      const pick = S.roomPick;
      const b = S.byMapid.get(S.indoor && S.indoor.bmap);
      if (!pick || !S.indoor) return;
      S.indStart = {
        bmap: S.indoor.bmap,
        level: pick.level,
        gid: pick.gid,
        lngLat: pick.center,
        label: pick.label || pick.no || '起点房间',
      };
      // 同时写入室外路线起点，方便同楼或跨楼切换
      const n = G.nearestNode(S.walk, pick.center[0], pick.center[1]);
      S.fromPick = {
        lngLat: pick.center,
        node: n.node,
        label: `${(b && b.name) || ''} ${S.indStart.label}`.trim(),
        building: b || null,
        room: pick,
      };
      $('#rfrom').value = S.fromPick.label;
      S.indPlan = null;
      drawIndoor();
      toast(`已将 ${S.indStart.level}F ${S.indStart.label} 设为楼内起点，请再点目标房间`, 2800);
    };
  }
  $('#indZoomIn').onclick = () => zoomInd(1.28);
  $('#indZoomOut').onclick = () => zoomInd(0.78);
  $('#indReset').onclick = () => resetIndView();
  $('#indRoute').onclick = async () => {
    const b = S.byMapid.get(S.indoor && S.indoor.bmap) || S.sel;
    exitIndoor();
    if (b) { await setRouteTo('building', b); doRoute(); }
  };
  $('#indSelRoute').onclick = async () => {
    const pick = S.roomPick;
    if (!pick) return;
    // 若已在同一栋楼设置了楼内起点，直接在楼内用真实走廊 A* 规划（同层直达 / 跨层选最优楼梯）
    if (S.indoor && S.indStart && S.indStart.bmap === S.indoor.bmap) {
      if (S.indStart.gid != null && S.indStart.gid === pick.gid) {
        toast('起点和终点是同一间房');
        return;
      }
      const ok = planSameBuildingIndoor(S.indStart, {
        level: pick.level,
        gid: pick.gid,
        lngLat: pick.center,
        label: pick.label || pick.no || '终点房间',
      });
      if (ok) {
        toast(`已规划楼内走廊路线（约 ${S.indPlan.totalMeters} 米）`);
        return;
      }
    }
    exitIndoor();
    await setRouteTo('room', pick);
    doRoute();
  };

  function zoomInd(factor, cx = 500, cy = 350) {
    const next = Math.max(0.75, Math.min(7, IND_VIEW.scale * factor));
    const ratio = next / IND_VIEW.scale;
    IND_VIEW.tx = cx - (cx - IND_VIEW.tx) * ratio;
    IND_VIEW.ty = cy - (cy - IND_VIEW.ty) * ratio;
    IND_VIEW.scale = next;
    applyIndTransform();
  }

  svg.addEventListener('wheel', (e) => {
    e.preventDefault();
    const rect = svg.getBoundingClientRect();
    const cx = ((e.clientX - rect.left) / Math.max(rect.width, 1)) * 1000;
    const cy = ((e.clientY - rect.top) / Math.max(rect.height, 1)) * 700;
    zoomInd(e.deltaY < 0 ? 1.14 : 0.88, cx, cy);
  }, { passive: false });

  // 支持双指捏合缩放 + 单指任意处平滑拖拽（超过 6px 视作拖拽，短点按照常选中房间）
  const pointers = new Map();
  let drag = null;
  let pinch = null;

  svg.addEventListener('pointerdown', (e) => {
    pointers.set(e.pointerId, { x: e.clientX, y: e.clientY });
    if (svg.setPointerCapture) {
      try { svg.setPointerCapture(e.pointerId); } catch (err) {}
    }
    if (pointers.size === 1) {
      drag = { x: e.clientX, y: e.clientY, tx: IND_VIEW.tx, ty: IND_VIEW.ty, moved: false };
      pinch = null;
    } else if (pointers.size === 2) {
      const pts = Array.from(pointers.values());
      const dist = Math.hypot(pts[0].x - pts[1].x, pts[0].y - pts[1].y) || 1;
      const rect = svg.getBoundingClientRect();
      const midX = (((pts[0].x + pts[1].x) * 0.5 - rect.left) / Math.max(rect.width, 1)) * 1000;
      const midY = (((pts[0].y + pts[1].y) * 0.5 - rect.top) / Math.max(rect.height, 1)) * 700;
      pinch = { dist, scale: IND_VIEW.scale, tx: IND_VIEW.tx, ty: IND_VIEW.ty, midX, midY };
      drag = null;
      S._indSuppressClick = true;
    }
  });

  svg.addEventListener('pointermove', (e) => {
    if (!pointers.has(e.pointerId)) return;
    pointers.set(e.pointerId, { x: e.clientX, y: e.clientY });
    const rect = svg.getBoundingClientRect();
    const k = Math.max(1000 / Math.max(rect.width, 1), 700 / Math.max(rect.height, 1));

    if (pointers.size >= 2 && pinch) {
      const pts = Array.from(pointers.values()).slice(0, 2);
      const dist = Math.hypot(pts[0].x - pts[1].x, pts[0].y - pts[1].y) || 1;
      const next = Math.max(0.75, Math.min(7, pinch.scale * (dist / pinch.dist)));
      const ratio = next / pinch.scale;
      IND_VIEW.scale = next;
      IND_VIEW.tx = pinch.midX - (pinch.midX - pinch.tx) * ratio;
      IND_VIEW.ty = pinch.midY - (pinch.midY - pinch.ty) * ratio;
      applyIndTransform();
    } else if (pointers.size === 1 && drag) {
      const dx = e.clientX - drag.x;
      const dy = e.clientY - drag.y;
      if (!drag.moved && Math.hypot(dx, dy) > 6) {
        drag.moved = true;
        S._indSuppressClick = true;
      }
      if (drag.moved) {
        IND_VIEW.tx = drag.tx + dx * k;
        IND_VIEW.ty = drag.ty + dy * k;
        applyIndTransform();
      }
    }
  });

  const endPtr = (e) => {
    pointers.delete(e.pointerId);
    if (pointers.size < 2) pinch = null;
    if (pointers.size === 0) {
      drag = null;
      if (S._indSuppressClick) {
        setTimeout(() => { S._indSuppressClick = false; }, 60);
      }
    }
  };
  svg.addEventListener('pointerup', endPtr);
  svg.addEventListener('pointercancel', endPtr);
}

function trySilentLocate() {
  if (!navigator.geolocation || S.instant) return;
  try {
    navigator.geolocation.getCurrentPosition(
      (pos) => {
        const { longitude, latitude } = pos.coords;
        updateGpsMarker(longitude, latitude);
        const cc = S.index && S.index.center;
        const distCampus = cc ? haversineM(longitude, latitude, cc.lng, cc.lat) : 0;
        if (distCampus <= 3500 && !S.fromPick) {
          const n = G.nearestNode(S.walk, longitude, latitude);
          S.fromPick = { lngLat: [longitude, latitude], node: n.node, label: '我的位置' };
          $('#rfrom').value = '我的位置';
          renderQuickStarts();
        }
      },
      () => {},
      { enableHighAccuracy: true, timeout: 6000, maximumAge: 15000 },
    );
  } catch (e) {}
}

function locate(autoRouteIfReady) {
  if (!navigator.geolocation) { toast('设备不支持定位'); return; }
  toast('正在定位…', 2000);
  navigator.geolocation.getCurrentPosition(
    (pos) => {
      const { longitude, latitude } = pos.coords;
      updateGpsMarker(longitude, latitude);
      flyTo([longitude, latitude], 18.2);
      const cc = S.index && S.index.center;
      const distCampus = cc ? haversineM(longitude, latitude, cc.lng, cc.lat) : 0;
      if (distCampus <= 3500) {
        const n = G.nearestNode(S.walk, longitude, latitude);
        S.fromPick = { lngLat: [longitude, latitude], node: n.node, label: '我的位置' };
        $('#rfrom').value = '我的位置';
        renderQuickStarts();
        if (S.route) updateLiveNavProgress(longitude, latitude);
        else if (autoRouteIfReady && S.toPick) doRoute();
        toast('已定位到当前位置');
      } else {
        toast('当前在校外（距校本部 ' + (distCampus / 1000).toFixed(1) + ' km），请在下方手选校园起点', 3600);
      }
    },
    (err) => toast('定位失败：' + (err.message || '请确认已授予位置权限'), 3200),
    { enableHighAccuracy: true, timeout: 10000, maximumAge: 5000 },
  );
}

/* ============================================================ 主题 */
function setTheme(name) {
  S.theme = name;
  document.body.classList.toggle('light', name === 'light');
  const t = THEMES[name];
  const map = S.map;
  if (!map) return;
  map.setPaintProperty('bg', 'background-color', t.bg);
  map.setPaintProperty('l-land', 'fill-color', t.land);
  map.setPaintProperty('l-env-water', 'fill-color', t.envWater);
  map.setPaintProperty('l-env-waterways', 'line-color', t.envWater);
  map.setPaintProperty('l-ground', 'fill-color', t.ground);
  map.setPaintProperty('l-green', 'fill-color', t.green);
  map.setPaintProperty('l-water', 'fill-color', t.water);
  map.setPaintProperty('l-yzdm', 'fill-color', t.yzdm);
  map.setPaintProperty('l-roadArea', 'fill-color', t.roadArea);
  map.setPaintProperty('l-parking', 'fill-color', t.parking);
  map.setPaintProperty('l-gnm', 'fill-color', gnmFillColor(t));
  map.setPaintProperty('l-gnm', 'fill-outline-color',
    ['case', ['==', ['get', 'kind'], 'tennis'], t.courtLine, 'rgba(0,0,0,0)']);
  map.setPaintProperty('l-gnm-line', 'line-color', gnmLineColor(t));
  map.setPaintProperty('l-env-roads', 'line-color', t.envRoad);
  map.setPaintProperty('l-roads', 'line-color', t.road);
  map.setPaintProperty('l-track', 'line-color', t.track);
  map.setPaintProperty('l-trees-shadow', 'circle-color', t.treeShadow);
  map.setPaintProperty('l-trees', 'circle-color', t.tree);
  map.setPaintProperty('l-env-buildings', 'fill-extrusion-color', t.envBldg);
  map.setPaintProperty('l-buildings-shadow', 'fill-color', t.shadow);
  map.setPaintProperty('l-buildings-3d-dim', 'fill-extrusion-color', t.dimBldg);
  map.setPaintProperty('l-buildings-line', 'line-color', name === 'dark' ? 'rgba(255,255,255,.32)' : 'rgba(15,23,42,.36)');
  map.setPaintProperty('l-route', 'line-color', t.route);
  map.setPaintProperty('l-route-case', 'line-color', t.routeCase);
  const bCol = name === 'dark' ? ['get', 'color'] : ['get', 'colorLight'];
  map.setPaintProperty('l-buildings-3d', 'fill-extrusion-color', bCol);
  map.setPaintProperty('l-buildings-3d-upper', 'fill-extrusion-color', bCol);
  map.setPaintProperty('l-buildings-2d', 'fill-color', bCol);
  // 标签颜色
  for (const { mk } of S.markers.labels) {
    const el = mk.getElement();
    el.style.color = name === 'dark' ? '#cfe0f7' : '#1a2a44';
    el.style.textShadow = `0 1px 3px ${name === 'dark' ? '#000' : '#fff'},0 0 8px ${name === 'dark' ? '#000' : '#fff'}`;
  }
  if (S.indoor) drawIndoor();
}

/* ============================================================ 工具 */
function flyTo(lngLat, zoom) {
  cam({ center: lngLat, zoom, pitch: 40 });
}

let toastTimer = null;
function toast(msg, ms = 2600) {
  const el = $('#toast');
  el.textContent = msg;
  el.classList.add('show');
  clearTimeout(toastTimer);
  toastTimer = setTimeout(() => el.classList.remove('show'), ms);
}

function esc(s) {
  return String(s == null ? '' : s).replace(/[&<>"']/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));
}

function hexA(hex, a) {
  const h = hex.replace('#', '');
  const n = parseInt(h.length === 3 ? h.split('').map((c) => c + c).join('') : h, 16);
  return `rgba(${(n >> 16) & 255},${(n >> 8) & 255},${n & 255},${a})`;
}

function fmtDist(m) {
  if (m >= 1000) return (m / 1000).toFixed(2) + ' km';
  return Math.round(m) + ' m';
}

/* ============================================================ 对外 API
 * 供 Android WebView 注入调用 / 自动化测试
 * ============================================================ */
window.MJU = {
  instant: (v) => { S.instant = !!v; },
  ready: () => !!S.map && !!S.index && window.__stage === 'ui-ready',
  counts: () => S.index && S.index.counts,
  select: (mapid) => selectBuilding(S.byMapid.get(mapid)),
  enter: (mapid, level) => enterBuilding(S.byMapid.get(mapid), level),
  exitIndoor,
  isIndoorOpen: () => !!S.indoor,
  search: (q) => D.searchAll(q, {
    buildings: S.buildings, poi: S.poi, dept: S.dept,
    roomRows: S.roomRows, bmap2name: S.bmap2name,
  }),
  /** 按教室号、快递站点或地标名导航：navigateToRoom('3A302' | '东门快递站' | '三堂菜鸟驿站') */
  async navigateToRoom(roomNo, fromLngLat) {
    const hit = S.roomRows.find((r) => r[0] === roomNo);
    if (!hit) {
      const results = D.searchAll(roomNo, {
        buildings: S.buildings, poi: S.poi, dept: S.dept,
        roomRows: [], bmap2name: S.bmap2name,
      });
      const poiHit = results.find((x) => x.kind === 'poi' && x.poi && isFinite(parseFloat(x.poi.lng ?? x.poi.lon)));
      if (poiHit) {
        if (fromLngLat) {
          const n = G.nearestNode(S.walk, fromLngLat[0], fromLngLat[1]);
          S.fromPick = { lngLat: fromLngLat, node: n.node, label: '我的位置' };
          $('#rfrom').value = '我的位置';
        }
        const p = poiHit.poi;
        flyTo([parseFloat(p.lng ?? p.lon), parseFloat(p.lat)], 18.2);
        await setRouteTo('poi', p);
        doRoute();
        return { ok: true, poi: p.name };
      }
      const bHit = results.find((x) => x.kind === 'building' && x.b);
      if (bHit) {
        return this.navigateToBuilding(bHit.b.mapid, fromLngLat);
      }
      return { ok: false, error: 'target not found: ' + roomNo };
    }
    const b = S.byMapid.get(hit[3]);
    if (!b) return { ok: false, error: 'building not found: ' + hit[3] };
    if (fromLngLat) {
      const n = G.nearestNode(S.walk, fromLngLat[0], fromLngLat[1]);
      S.fromPick = { lngLat: fromLngLat, node: n.node, label: '我的位置' };
      $('#rfrom').value = '我的位置';
    }
    await selectBuilding(b);
    await enterBuilding(b, hit[4]);
    const f = ((S.roomGeo && S.roomGeo.features) || []).find((x) => x.properties.gid === hit[5]);
    let center = null;
    if (f) { selectRoom(f); center = polyCentroid(f.geometry); }
    if (center) {
      await setRouteTo('room', { bmap: hit[3], level: hit[4], no: hit[0], center });
      doRoute();
    }
    return { ok: true, building: b.name, room: hit[0], level: hit[4] };
  },
  /** 楼栋间导航 */
  async navigateToBuilding(mapid, fromLngLat) {
    const b = S.byMapid.get(mapid);
    if (!b) return { ok: false, error: 'building not found' };
    if (fromLngLat) {
      const n = G.nearestNode(S.walk, fromLngLat[0], fromLngLat[1]);
      S.fromPick = { lngLat: fromLngLat, node: n.node, label: '我的位置' };
      $('#rfrom').value = '我的位置';
    }
    await selectBuilding(b);
    await setRouteTo('building', b);
    doRoute();
    return { ok: true, building: b.name };
  },
  setFrom: (lng, lat) => {
    const n = G.nearestNode(S.walk, lng, lat);
    S.fromPick = { lngLat: [lng, lat], node: n.node, label: '我的位置' };
    $('#rfrom').value = '我的位置';
  },
  clearRoute,
  showTab: (tab) => {
    const btn = document.querySelector(`.dockbtn[data-tab="${tab}"]`);
    if (btn) btn.click();
  },
  /** 由 App 注入课表：{ term, currentWeek, totalWeeks, courses:[{name,room,day,startSection,endSection,weeks,activeWeeks,...}] } */
  importSchedule: (data) => {
    try {
      const parsed = typeof data === 'string' ? JSON.parse(data) : data;
      if (!parsed || typeof parsed !== 'object') return false;
      S.schedInjected = true;
      S.sched = parsed;
      const curW = Number(parsed.currentWeek) || 0;
      const totW = Math.max(1, Number(parsed.totalWeeks) || 20);
      // 只在「没选过 / 选中的周超出本学期范围」时回落到本周，避免每次同步把用户选的周踢掉
      const prev = S.schedWeek;
      if (prev === null || prev === undefined || prev > totW) {
        S.schedWeek = curW > 0 && curW <= totW ? curW : 0;
      }
      initSchedule();
      return true;
    } catch (e) { return false; }
  },
  /** 今天/某天的课 */
  coursesOn: (day) => ((S.sched && S.sched.courses) || []).filter((c) => normalizeDay(c.day) === day),
  theme: (t) => setTheme(t),
  set3D: (on) => { $('#opt3d').checked = on; set3D(on); },
  flyTo: (lng, lat, z) => flyTo([lng, lat], z || 18),
  state: () => S,
};

/* 模块尾部再启动，确保所有 let/const 已初始化 */
boot();

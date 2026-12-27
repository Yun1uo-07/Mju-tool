/* ============================================================
 * app.js — 闽江大学校本部校园地图
 * ============================================================ */
import * as D from './data.js';
import * as G from './geo.js';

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
    if (!S.schedInjected) {
      const localSched = readBrowserLocalSchedule();
      S.sched = localSched || sched;
      if (localSched) S.schedFromBrowser = true;
    }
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

  $('#indCat').textContent = b.catLabel;
  $('#indCat').style.background = hexA(CAT_COLOR[b.cat] || '#4da3ff', 0.22);
  $('#indCat').style.color = CAT_COLOR[b.cat] || '#9ecbff';
  $('#indQ').value = '';
  $('#indSelTxt').textContent = '点击房间或右侧列表查看详情';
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
  const stHint = sf.length ? ` · ${sf.length} 处楼梯` : '';
  $('#indSub').textContent = `${b.floors} 层 · 本层 ${rf.length} 个房间${stHint} · 独立平面视图`;

  const svg = $('#indSvg');
  svg.innerHTML = '';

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
  const W = 1000, H = 700, PAD = 22;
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

  const ROOM_FILL = { corridor: '#2a3f5f', stair: '#f59e0b', wc: '#38bdf8', teach: '#4e95f8', other: '#7c8ea8' };
  const ROOM_FILL_LIGHT = { corridor: '#cbd5e1', stair: '#fbbf24', wc: '#7dd3fc', teach: '#93c5fd', other: '#d1dbe8' };
  const palette = S.theme === 'light' ? ROOM_FILL_LIGHT : ROOM_FILL;

  const scored = [];
  for (const f of rf) {
    const pr = f.properties;
    const p = document.createElementNS(NS, 'path');
    p.setAttribute('d', pathOf(f.geometry));
    p.setAttribute('class', 'ind-room' + (S.indSelGid === pr.gid ? ' sel' : ''));
    p.setAttribute('data-gid', pr.gid);
    p.setAttribute('fill', palette[pr.kind] || palette.other);
    p.setAttribute('fill-opacity', pr.kind === 'corridor' ? '0.45' : '0.62');
    p.setAttribute('fill-rule', 'evenodd');
    p.onclick = () => selectRoom(f);
    vp.appendChild(p);

    const ring = (f.geometry.type === 'Polygon' ? f.geometry.coordinates : f.geometry.coordinates[0])[0];
    let a = 0;
    for (let i = 0; i < ring.length - 1; i++) a += ring[i][0] * ring[i + 1][1] - ring[i + 1][0] * ring[i][1];
    const label = pr.no || pr.name;
    if (label) {
      const c = proj(polyCentroid(f.geometry));
      scored.push({ label, x: c[0], y: c[1], area: Math.abs(a) });
    }
  }

  // 绘制从 ksh 室内线网提取的楼梯间（琥珀色高亮 + 踏步线条 + 梯字标）
  const stairLbls = [];
  for (const f of sf) {
    const p = document.createElementNS(NS, 'path');
    p.setAttribute('d', pathOf(f.geometry));
    p.setAttribute('class', 'ind-stair');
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
    if (!stairLbls.some((q) => Math.hypot(q[0] - c[0], q[1] - c[1]) < 22)) {
      stairLbls.push(c);
      const st = document.createElementNS(NS, 'text');
      st.setAttribute('x', c[0].toFixed(1));
      st.setAttribute('y', c[1].toFixed(1));
      st.setAttribute('class', 'ind-stair-lbl');
      st.textContent = '梯';
      vp.appendChild(st);
    }
  }

  // 标签按面积排序 + 碰撞避让，防止糊成一团（放大字号保证手机默认比例清晰可读）
  scored.sort((a, b2) => b2.area - a.area);
  const placed = [];
  for (const it of scored.slice(0, 80)) {
    const rw = it.label.length * 9.5 + 10;
    const r = [it.x - rw / 2, it.y - 10, it.x + rw / 2, it.y + 10];
    if (placed.some((q) => r[0] < q[2] && r[2] > q[0] && r[1] < q[3] && r[3] > q[1])) continue;
    placed.push(r);
    const t = document.createElementNS(NS, 'text');
    t.setAttribute('x', it.x.toFixed(1));
    t.setAttribute('y', it.y.toFixed(1));
    t.setAttribute('class', 'ind-rlbl');
    t.textContent = it.label;
    vp.appendChild(t);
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
  for (const lv of levels) {
    const btn = document.createElement('button');
    btn.textContent = lv < 0 ? 'B' + -lv : lv + 'F';
    if (lv === cur) btn.classList.add('on');
    btn.onclick = () => {
      S.indoor.level = lv;
      S.indSelGid = null;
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
  let feats = ((S.roomGeo && S.roomGeo.features) || []).filter((f) => qq || f.properties.level === lv);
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

function exitIndoor() {
  S.indoor = null;
  S.indSelGid = null;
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
  const lv = p.level != null ? p.level : (S.indoor && S.indoor.level != null ? S.indoor.level : '?');
  const info = `${p.no || '房间'}${p.name ? ' · ' + p.name : ''}${p.dept ? ' · ' + p.dept : ''} · ${lv}F`;
  $('#indSelTxt').textContent = info;
  $('#indSelRoute').style.display = '';
  toast(info);
  S.roomPick = { no: p.no, name: p.name, bmap: (S.indoor && S.indoor.bmap) || (S.sel && S.sel.mapid), level: lv, center: c };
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
    const lng = parseFloat(p.lng), lat = parseFloat(p.lat);
    if (isFinite(lng)) flyTo([lng, lat], 18.4);
    toast(p.name);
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
function initRoute() {
  $('#rgo').onclick = doRoute;
  $('#rswap').onclick = () => {
    const a = $('#rfrom').value, b = $('#rto').value;
    $('#rfrom').value = b; $('#rto').value = a;
    const ta = S.fromPick, tb = S.toPick;
    S.fromPick = tb; S.toPick = ta;
  };
  $('#rpickFrom').onclick = () => startPick('from');
  $('#rpickTo').onclick = () => startPick('to');
  $('#rclear').onclick = () => clearRoute();
  $('#rtclose').onclick = () => {
    $('#routeSheet').classList.remove('show');
    $$('.dockbtn').forEach((x) => x.classList.toggle('active', x.dataset.tab === 'map'));
  };
}

function clearRoute() {
  stopRouteWatch();
  S.route = null;
  S.toPick = null;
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
  if (rem <= 18) {
    sum.innerHTML = `<b style="color:var(--accent-2)">已到达终点附近</b>${indoor}`;
    notifyHostNav({
      active: true,
      dest: S.route.destLabel || '目的地',
      remainMeters: 0,
      totalMeters: Math.round(S.route.dist || 1),
      minutes: 0,
      nextStep: '已到达目的地附近',
    });
  } else {
    sum.innerHTML = `剩余 <b>${fmtDist(rem)}</b> · 约 <b>${remMin}</b> 分钟（全程 ${fmtDist(S.route.dist)}）${indoor}`;
    notifyHostNav({
      active: true,
      dest: S.route.destLabel || '目的地',
      remainMeters: Math.round(rem),
      totalMeters: Math.round(S.route.dist || rem),
      minutes: remMin,
      nextStep: S.route.firstStep || '沿路线步行',
    });
  }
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
  } else if (kind === 'lnglat') {
    const n = G.nearestNode(S.walk, obj[0], obj[1]);
    S.toPick = { lngLat: obj, node: n.node, label: '地图选点' };
    $('#rto').value = '地图选点';
  }
}

function ensureFrom() {
  if (S.fromPick) return;
  // 默认：北门
  const gate = S.buildings.find((b) => b.cat === 'gate' && /北门/.test(b.name)) ||
               S.buildings.find((b) => b.cat === 'gate');
  if (gate) {
    const c = centroid(gate);
    const n = G.nearestNode(S.walk, c[0], c[1]);
    S.fromPick = { lngLat: n.snap || c, node: n.node, label: gate.name };
    $('#rfrom').value = gate.name;
  }
}

function doRoute() {
  if (S.indoor) exitIndoor(true);
  ensureFrom();
  if (!S.toPick) { toast('请先选择终点'); return; }
  const g = S.walk;
  const from = S.fromPick, to = S.toPick;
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
    list.push({ text: `进入 ${esc((to.building && to.building.name) || '')}，前往 ${to.room.level != null ? to.room.level : '?'} 层 ${esc(to.room.no || '')}${to.room.name ? '（' + esc(to.room.name) + '）' : ''}`, dist: 0 });
  }
  S.route = {
    coords,
    steps,
    dist: steps.total,
    destLabel: to.label || '目的地',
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
  // 路线取景：压平视角后 fitBounds；宽屏时给右侧路线抽屉留空间
  S.map.jumpTo({ pitch: 0, bearing: 0 });
  const wide = window.innerWidth > 820;
  S.map.fitBounds(box, {
    padding: wide
      ? { top: 120, bottom: 130, left: 150, right: 420 }
      : { top: 100, bottom: 330, left: 50, right: 50 },
    maxZoom: 19,
    duration: S.instant ? 0 : 700,
  });

  // 摘要 + 步骤 + 结束按钮 + 灵动岛同步
  const sum = $('#rsummary');
  sum.classList.add('show');
  sum.innerHTML = `全程 <b>${fmtDist(steps.total)}</b> · 约 <b>${steps.minutes}</b> 分钟${indoor}`;
  const rc = $('#rclear');
  if (rc) rc.style.display = '';

  const ol = $('#rsteps');
  ol.classList.add('show');
  ol.innerHTML = '';
  list.forEach((st, i) => {
    const li = document.createElement('li');
    li.innerHTML = `<span class="idx">${i + 1}</span><span class="txt">${esc(st.text)}</span>
      <span class="dist">${st.dist > 3 ? fmtDist(st.dist) : ''}</span>`;
    li.onclick = () => {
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
  notifyHostNav({
    active: true,
    dest: S.route.destLabel,
    remainMeters: Math.round(steps.total),
    totalMeters: Math.round(steps.total),
    minutes: steps.minutes,
    nextStep: S.route.firstStep,
  });
  if (S.myPos) updateLiveNavProgress(S.myPos[0], S.myPos[1]);
  startRouteWatch();
}

/* ============================================================ 课表 */
const SCHED_PERIOD_TIMES = [
  '08:30', '09:25', '10:30', '11:25',
  '14:00', '14:55', '15:50', '16:45',
  '18:30', '19:25', '', '',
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

function parseCourseWeeks(spec) {
  const s = (spec || '').toString().trim()
    .replace(/周/g, '').replace(/第/g, '')
    .replace(/，/g, ',').replace(/、/g, ',').replace(/\s+/g, '');
  if (!s) return new Set();
  const oddOnly = s.includes('单');
  const evenOnly = s.includes('双');
  const cleaned = s.replace(/[单双()]/g, '');
  const out = new Set();
  for (const part of cleaned.split(',')) {
    if (!part) continue;
    const range = part.split('-');
    if (range.length === 2) {
      const a = parseInt(range[0], 10);
      const b = parseInt(range[1], 10);
      if (!isNaN(a) && !isNaN(b) && a <= b) {
        for (let w = a; w <= b; w++) out.add(w);
      } else if (!isNaN(a)) out.add(a);
    } else if (range.length === 1) {
      const a = parseInt(range[0], 10);
      if (!isNaN(a)) out.add(a);
    }
  }
  const res = new Set();
  for (const w of out) {
    if (w < 1 || w > 40) continue;
    if (oddOnly && !evenOnly && w % 2 !== 1) continue;
    if (evenOnly && !oddOnly && w % 2 !== 0) continue;
    res.add(w);
  }
  return res;
}

function isCourseActiveInWeek(c, week) {
  if (!week || week <= 0) return true;
  const set = parseCourseWeeks(c.weeks || c.weekText || '');
  return set.size === 0 || set.has(week);
}

function buildScheduleDayBlocks(courses, day, maxPeriod = 12) {
  const ordered = courses.filter((c) => Number(c.day) === day);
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
  const maxSec = 12;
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
    ? '<div class="sched-empty">还没有同步你的个人课表：请在底部「课表」页点「一键同步 / 导入课表」，导入后这里会自动联动并支持点击课程 3D 定位教室</div>'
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
  $('#btnLocate').onclick = locate;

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
  $('#indZoomIn').onclick = () => zoomInd(1.25);
  $('#indZoomOut').onclick = () => zoomInd(0.8);
  $('#indReset').onclick = () => resetIndView();
  $('#indRoute').onclick = async () => {
    const b = S.byMapid.get(S.indoor && S.indoor.bmap) || S.sel;
    exitIndoor();
    if (b) { await setRouteTo('building', b); doRoute(); }
  };
  $('#indSelRoute').onclick = async () => {
    const pick = S.roomPick;
    exitIndoor();
    if (pick) { await setRouteTo('room', pick); doRoute(); }
  };

  function zoomInd(factor, cx = 500, cy = 350) {
    const next = Math.max(0.7, Math.min(6, IND_VIEW.scale * factor));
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

  let drag = null;
  svg.addEventListener('pointerdown', (e) => {
    if (e.target.closest('.ind-room')) return;
    drag = { x: e.clientX, y: e.clientY, tx: IND_VIEW.tx, ty: IND_VIEW.ty };
    if (svg.setPointerCapture) svg.setPointerCapture(e.pointerId);
  });
  svg.addEventListener('pointermove', (e) => {
    if (!drag) return;
    const rect = svg.getBoundingClientRect();
    const k = Math.max(1000 / Math.max(rect.width, 1), 700 / Math.max(rect.height, 1));
    IND_VIEW.tx = drag.tx + (e.clientX - drag.x) * k;
    IND_VIEW.ty = drag.ty + (e.clientY - drag.y) * k;
    applyIndTransform();
  });
  const endDrag = () => { drag = null; };
  svg.addEventListener('pointerup', endDrag);
  svg.addEventListener('pointercancel', endDrag);
}

function locate() {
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
        if (S.route) updateLiveNavProgress(longitude, latitude);
        toast('已定位到当前位置');
      } else {
        toast('已定位当前位置（距校本部 ' + (distCampus / 1000).toFixed(1) + ' km）', 3200);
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
  /** 按教室号导航：navigateToRoom('3A302') */
  async navigateToRoom(roomNo, fromLngLat) {
    const hit = S.roomRows.find((r) => r[0] === roomNo);
    if (!hit) return { ok: false, error: 'room not found: ' + roomNo };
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
  /** 由 App 注入课表：{ term, currentWeek, totalWeeks, courses:[{name,room,day,startSection,endSection,weeks,...}] } */
  importSchedule: (data) => {
    try {
      const parsed = typeof data === 'string' ? JSON.parse(data) : data;
      if (!parsed || typeof parsed !== 'object') return false;
      S.schedInjected = true;
      S.sched = parsed;
      const curW = Number(parsed.currentWeek) || 0;
      const totW = Math.max(1, Number(parsed.totalWeeks) || 20);
      if (S.schedWeek === null || (S.schedWeek === 0 && curW > 0 && curW <= totW)) {
        S.schedWeek = curW > 0 && curW <= totW ? curW : 0;
      }
      initSchedule();
      return true;
    } catch (e) { return false; }
  },
  /** 今天/某天的课 */
  coursesOn: (day) => ((S.sched && S.sched.courses) || []).filter((c) => c.day === day),
  theme: (t) => setTheme(t),
  set3D: (on) => { $('#opt3d').checked = on; set3D(on); },
  flyTo: (lng, lat, z) => flyTo([lng, lat], z || 18),
  state: () => S,
};

function formatWeeksCompact(arr) {
  const sorted = Array.from(new Set((arr || []).map(Number).filter((n) => n >= 1 && n <= 30))).sort((a, b) => a - b);
  if (!sorted.length) return '1-16周';
  const segs = [];
  let s = sorted[0], p = sorted[0];
  for (let i = 1; i < sorted.length; i++) {
    if (sorted[i] === p + 1) p = sorted[i];
    else { segs.push(s === p ? `${s}` : `${s}-${p}`); s = p = sorted[i]; }
  }
  segs.push(s === p ? `${s}` : `${s}-${p}`);
  return segs.join(',') + '周';
}

function calcWeekLocal(mondayStr, totalWeeks) {
  if (!mondayStr || !/^\d{4}-\d{2}-\d{2}$/.test(mondayStr)) return 0;
  const [y, m, d] = mondayStr.split('-').map(Number);
  const start = new Date(y, m - 1, d);
  const diff = Math.floor((Date.now() - start.getTime()) / 86400000);
  return Math.max(1, Math.min(totalWeeks || 20, Math.floor(diff / 7) + 1));
}

function readBrowserLocalSchedule() {
  try {
    const rawCourses = localStorage.getItem('mju_app_courses');
    const calRaw = localStorage.getItem('mju_app_calendar');
    const cal = calRaw ? JSON.parse(calRaw) : {};
    const termMonday = localStorage.getItem('mju_app_term_monday') || cal.termStart || '';
    const totalWeeks = Number(cal.totalWeeks) || 20;
    const currentWeek = Number(localStorage.getItem('mju_app_week')) || Number(cal.currentWeek) || calcWeekLocal(termMonday, totalWeeks) || 1;
    const term = cal.termName || '本学期';
    if (!rawCourses) return { term, currentWeek, totalWeeks, courses: [] };
    const list = JSON.parse(rawCourses);
    if (!Array.isArray(list)) return { term, currentWeek, totalWeeks, courses: [] };
    // Filter out built-in placeholder demo courses before user imports their real schedule
    const real = list.filter((c) => c && !/^demo[123]$/.test(String(c.id || '')));
    const mapped = real.map((c) => ({
      name: c.name || '',
      room: c.room || '',
      teacher: c.teacher || '',
      day: Number(c.day) || 1,
      startSection: Number(c.start || c.startSection) || 1,
      endSection: Number(c.end || c.endSection || c.start) || 2,
      weeks: Array.isArray(c.w) ? formatWeeksCompact(c.w) : (c.weeks || '1-16周'),
    }));
    return { term, currentWeek, totalWeeks, courses: mapped };
  } catch (_) {
    return null;
  }
}

// Listen for real-time schedule & theme sync from parent /app/ shell (same-origin only)
window.addEventListener('message', (e) => {
  if (e.origin !== window.location.origin) return;
  const msg = e.data;
  if (!msg || typeof msg !== 'object') return;
  if (msg.type === 'mju:syncSchedule' && msg.payload) {
    window.MJU.importSchedule(msg.payload);
  } else if (msg.type === 'mju:syncTheme' && (msg.theme === 'dark' || msg.theme === 'light')) {
    if (S.theme !== msg.theme) setTheme(msg.theme);
  }
});

// Keep standalone /map/ window synced when /app/ updates localStorage in another tab
window.addEventListener('storage', (e) => {
  if (S.schedInjected) return;
  if (e.key === 'mju_app_courses' || e.key === 'mju_app_calendar' || e.key === 'mju_app_week' || e.key === 'mju_app_term_monday') {
    const localSched = readBrowserLocalSchedule();
    if (localSched) {
      S.sched = localSched;
      initSchedule();
    }
  }
});

// Sync cloud school calendar for standalone /map/ visits
fetch('/api/v1/config/calendar')
  .then((r) => (r.ok ? r.json() : null))
  .then((cal) => {
    if (!cal || !cal.ok || S.schedInjected) return;
    if (S.sched && S.schedFromBrowser) {
      S.sched.term = cal.term_name || S.sched.term;
      S.sched.totalWeeks = Number(cal.total_weeks) || S.sched.totalWeeks || 20;
      if (cal.current_week) S.sched.currentWeek = Number(cal.current_week);
      initSchedule();
    }
  })
  .catch(() => {});

/* 模块尾部再启动，确保所有 let/const 已初始化 */
boot();

/* ============================================================
 * data.js — 数据加载与索引
 * ============================================================ */
const BASE = new URL('.', import.meta.url).href + '../data/';

const cache = new Map();

async function getJSON(p) {
  if (cache.has(p)) return cache.get(p);
  const pr = fetch(BASE + p + '?v=26').then((r) => {
    if (!r.ok) throw new Error(p + ' HTTP ' + r.status);
    return r.json();
  });
  cache.set(p, pr);
  return pr;
}

export { getJSON, BASE };

export async function loadIndex() {
  return getJSON('index.json');
}

export async function loadGeo(name) {
  return getJSON(name + '.geojson');
}

export async function loadFloors(bmap) {
  return getJSON('floors/' + bmap + '.json');
}

export async function loadRooms(bmap) {
  return getJSON('rooms/' + bmap + '.json');
}

export async function loadStairs(bmap) {
  return getJSON('stairs/' + bmap + '.json');
}

export async function loadWalk() {
  return getJSON('walk.json');
}

export async function loadPoi() {
  return getJSON('poi.json');
}

export async function loadRoomSearch() {
  return getJSON('room-search.json');
}

export async function loadSchedule() {
  return getJSON('schedule.json');
}

/* ---------- 搜索 ---------- */

const PINYIN_HINT = {
  教学楼: 'jxl jiaoxuelou',
  图书馆: 'tsg tushuguan',
  食堂: 'st shitang',
  宿舍: 'ss sushe',
  体育: 'ty tiyu',
  行政: 'xz xingzheng',
  学院: 'xy xueyuan',
};

const EXPRESS_POI_HINTS = {
  mju_express_east_gate: [
    '东门快递站', '东门快递', '东门驿站', '中通快递', '中通', 'zto',
    '申通快递', '申通', 'sto', '快递', '快递站',
  ],
  mju_express_third_canteen: [
    '三堂菜鸟驿站', '三堂菜鸟', '三堂快递', '第三食堂快递', '菜鸟驿站', '菜鸟速递', '菜鸟',
    '圆通速递', '圆通', 'yto', '妈妈驿站', '如意邻里',
    '韵达快递', '韵达', 'yunda', 'yd',
    '极兔速递', '极兔', 'jt', 'j&t',
    '顺丰速运', '顺丰', 'sf',
    '京东物流', '京东快递', '京东', 'jd',
    '中国邮政', '邮政', 'ems', 'postb',
    '德邦快递', '德邦', 'deppon', 'db',
    '丹鸟', '快递', '驿站', '快递站',
  ],
};

function norm(s) {
  return (s || '').toString().toLowerCase().replace(/\s+/g, '');
}

/**
 * 统一搜索：楼栋 / 房间 / POI / 部门
 * @returns {Array<{kind,name,sub,score,payload}>}
 */
export function searchAll(query, ctx) {
  const q = norm(query);
  if (!q) return [];
  const { buildings, poi, dept, roomRows } = ctx;
  const out = [];

  const score = (text, exactBonus = 0) => {
    const t = norm(text);
    if (!t) return -1;
    if (t === q) return 1000 + exactBonus;
    if (t.startsWith(q)) return 700 + Math.max(0, 120 - t.length) + exactBonus;
    const idx = t.indexOf(q);
    if (idx >= 0) return 480 - idx * 4 + exactBonus;
    return -1;
  };

  // 楼栋
  for (const b of buildings) {
    let s = Math.max(score(b.name, 60), score(b.alias, 40));
    if (s < 0) {
      const hint = PINYIN_HINT[b.name.slice(0, 3)];
      if (hint && hint.includes(q)) s = 300;
    }
    if (s > 0) out.push({ kind: 'building', name: b.name, sub: `${b.catLabel} · ${b.floors} 层`, score: s, b });
  }

  // 房间（房间号优先）
  if (roomRows) {
    for (let i = 0; i < roomRows.length; i++) {
      const r = roomRows[i];
      const no = norm(r[0]), nm = norm(r[1]), dp = norm(r[2]);
      let s = -1;
      if (no && no === q) s = 1200;
      else if (no && no.startsWith(q)) s = 820;
      else if (nm && nm === q) s = 900;
      else if (nm && nm.startsWith(q)) s = 640;
      else if (nm && nm.includes(q)) s = 430;
      else if (dp && dp.includes(q)) s = 320;
      else if (no && no.includes(q)) s = 400;
      if (s > 0) out.push({
        kind: 'room', name: r[0] + (r[1] ? ' · ' + r[1] : ''),
        sub: `${ctx.bmap2name[r[3]] || r[3]} · ${r[4] === null ? '?' : r[4]}F${r[2] ? ' · ' + r[2] : ''}`,
        score: s, room: { no: r[0], name: r[1], dept: r[2], bmap: r[3], level: r[4], gid: r[5] },
      });
    }
  }

  // POI
  for (const p of poi) {
    let s = Math.max(score(p.name, 20), p.address ? Math.min(350, score(p.address, 0)) : -1);
    const hints = EXPRESS_POI_HINTS[p.id];
    if (hints) {
      for (const h of hints) {
        const hn = norm(h);
        if (!hn) continue;
        if (hn === q) {
          s = Math.max(s, 1180);
        } else if (hn.includes(q) || (q.length >= 2 && q.includes(hn))) {
          s = Math.max(s, 960);
        }
      }
    }
    if (s > 0) out.push({ kind: 'poi', name: p.name, sub: (hints ? '校内快递 · ' : 'POI · ') + (p.address || ''), score: hints ? s : s - 30, poi: p });
  }

  // 部门
  for (const d of dept) {
    const s = score(d.name, 10);
    if (s > 0) out.push({ kind: 'dept', name: d.name, sub: '组织机构 · ' + (d.address || ''), score: s - 60, dept: d });
  }

  out.sort((a, b) => b.score - a.score);
  return out.slice(0, 40);
}

/* ============================================================
 * geo.js — 步行路网 / A* / 转向指令
 * 路网数据：walk.json  { center, n:[x,y,...](米), e:[a,b,len,...] }
 * ============================================================ */

export function metersPerDeg(lat) {
  return { x: 111320 * Math.cos((lat * Math.PI) / 180), y: 110540 };
}

export function loadWalk(raw) {
  const { center, n, e } = raw;
  const m = metersPerDeg(center.lat);
  const cnt = n.length / 2;
  const lng = new Float64Array(cnt);
  const lat = new Float64Array(cnt);
  for (let i = 0; i < cnt; i++) {
    lng[i] = center.lng + n[i * 2] / m.x;
    lat[i] = center.lat + n[i * 2 + 1] / m.y;
  }
  const deg = new Uint32Array(cnt + 1);
  const en = e.length / 3;
  for (let i = 0; i < en; i++) {
    deg[e[i * 3]]++;
    deg[e[i * 3 + 1]]++;
  }
  const head = new Uint32Array(cnt + 1);
  let acc = 0;
  for (let i = 0; i < cnt; i++) { head[i] = acc; acc += deg[i]; }
  head[cnt] = acc;
  const to = new Uint32Array(acc);
  const w = new Float32Array(acc);
  const fill = head.slice(0, cnt);
  for (let i = 0; i < en; i++) {
    const a = e[i * 3], b = e[i * 3 + 1], L = e[i * 3 + 2];
    to[fill[a]] = b; w[fill[a]] = L; fill[a]++;
    to[fill[b]] = a; w[fill[b]] = L; fill[b]++;
  }
  const CELL = 40;
  const grid = new Map();
  for (let i = 0; i < cnt; i++) {
    const gx = Math.floor(n[i * 2] / CELL), gy = Math.floor(n[i * 2 + 1] / CELL);
    const k = gx + ':' + gy;
    let arr = grid.get(k);
    if (!arr) grid.set(k, (arr = []));
    arr.push(i);
  }
  return {
    center, lng, lat, head, to, w, cnt, grid, CELL,
    mx: m.x, my: m.y,
    toXY(lngv, latv) { return [(lngv - center.lng) * m.x, (latv - center.lat) * m.y]; },
    nodeXY(i) { return [n[i * 2], n[i * 2 + 1]]; },
    nodeLngLat(i) { return [lng[i], lat[i]]; },
  };
}

/** 最近节点（环形网格扩张） */
export function nearestNode(g, lngv, latv, maxR = 16) {
  const [x, y] = g.toXY(lngv, latv);
  const gx = Math.floor(x / g.CELL), gy = Math.floor(y / g.CELL);
  let best = -1, bd = Infinity;
  for (let r = 0; r <= maxR; r++) {
    for (let dx = -r; dx <= r; dx++) {
      for (let dy = -r; dy <= r; dy++) {
        if (Math.max(Math.abs(dx), Math.abs(dy)) !== r) continue;
        const arr = g.grid.get((gx + dx) + ':' + (gy + dy));
        if (!arr) continue;
        for (let k = 0; k < arr.length; k++) {
          const i = arr[k];
          const q = g.nodeXY(i);
          const d = (q[0] - x) ** 2 + (q[1] - y) ** 2;
          if (d < bd) { bd = d; best = i; }
        }
      }
    }
    if (best >= 0 && Math.sqrt(bd) < g.CELL * r) break;
  }
  return { node: best, dist: Math.sqrt(bd), snap: best >= 0 ? g.nodeLngLat(best) : null };
}

/** 二叉堆 */
class Heap {
  constructor() { this.a = []; }
  get size() { return this.a.length; }
  push(f, i) {
    const a = this.a;
    a.push([f, i]);
    let c = a.length - 1;
    while (c > 0) {
      const p = (c - 1) >> 1;
      if (a[p][0] <= a[c][0]) break;
      [a[p], a[c]] = [a[c], a[p]];
      c = p;
    }
  }
  pop() {
    const a = this.a;
    const top = a[0];
    const last = a.pop();
    if (a.length) {
      a[0] = last;
      let c = 0;
      for (;;) {
        const l = c * 2 + 1, r = l + 1;
        let m = c;
        if (l < a.length && a[l][0] < a[m][0]) m = l;
        if (r < a.length && a[r][0] < a[m][0]) m = r;
        if (m === c) break;
        [a[m], a[c]] = [a[c], a[m]];
        c = m;
      }
    }
    return top;
  }
}

/** A* */
export function aStar(g, from, to) {
  if (from < 0 || to < 0) return null;
  if (from === to) return { path: [from], dist: 0 };
  const N = g.cnt;
  const gScore = new Float32Array(N).fill(Infinity);
  const prev = new Int32Array(N).fill(-1);
  const closed = new Uint8Array(N);
  const t = g.nodeXY(to);
  const h = (i) => {
    const q = g.nodeXY(i);
    return Math.hypot(q[0] - t[0], q[1] - t[1]);
  };
  const heap = new Heap();
  gScore[from] = 0;
  heap.push(h(from), from);
  while (heap.size) {
    const [, cur] = heap.pop();
    if (cur === to) break;
    if (closed[cur]) continue;
    closed[cur] = 1;
    for (let k = g.head[cur]; k < g.head[cur + 1]; k++) {
      const nb = g.to[k];
      if (closed[nb]) continue;
      const tentative = gScore[cur] + g.w[k];
      if (tentative < gScore[nb]) {
        gScore[nb] = tentative;
        prev[nb] = cur;
        heap.push(tentative + h(nb), nb);
      }
    }
  }
  if (gScore[to] === Infinity) return null;
  const path = [];
  for (let c = to; c !== -1; c = prev[c]) path.push(c);
  path.reverse();
  return { path, dist: gScore[to] };
}

export function bearing(a, b) {
  const φ1 = (a[1] * Math.PI) / 180, φ2 = (b[1] * Math.PI) / 180;
  const Δλ = ((b[0] - a[0]) * Math.PI) / 180;
  const y = Math.sin(Δλ) * Math.cos(φ2);
  const x = Math.cos(φ1) * Math.sin(φ2) - Math.sin(φ1) * Math.cos(φ2) * Math.cos(Δλ);
  return ((Math.atan2(y, x) * 180) / Math.PI + 360) % 360;
}

const DIR8 = ['北', '东北', '东', '东南', '南', '西南', '西', '西北'];
export function dirName(deg) { return DIR8[Math.round(deg / 45) % 8]; }

export function dist(a, b) {
  const dx = (a[0] - b[0]) * 111320 * Math.cos((a[1] * Math.PI) / 180);
  const dy = (a[1] - b[1]) * 110540;
  return Math.hypot(dx, dy);
}

export function polylineLength(coords) {
  let L = 0;
  for (let i = 1; i < coords.length; i++) L += dist(coords[i - 1], coords[i]);
  return L;
}

function rdp(pts, eps) {
  if (pts.length < 3) return pts.slice();
  const keep = new Uint8Array(pts.length);
  keep[0] = keep[pts.length - 1] = 1;
  const stack = [[0, pts.length - 1]];
  while (stack.length) {
    const [a, b] = stack.pop();
    const ax = pts[a][0], ay = pts[a][1];
    const bx = pts[b][0], by = pts[b][1];
    const dx = bx - ax, dy = by - ay;
    const dd = dx * dx + dy * dy;
    let idx = -1, dmax = 0;
    for (let i = a + 1; i < b; i++) {
      const px = pts[i][0], py = pts[i][1];
      let d;
      if (dd === 0) d = Math.hypot(px - ax, py - ay);
      else {
        const tt = Math.max(0, Math.min(1, ((px - ax) * dx + (py - ay) * dy) / dd));
        d = Math.hypot(px - (ax + tt * dx), py - (ay + tt * dy));
      }
      if (d > dmax) { dmax = d; idx = i; }
    }
    if (dmax > eps && idx > 0) {
      keep[idx] = 1;
      stack.push([a, idx], [idx, b]);
    }
  }
  return pts.filter((_, i) => keep[i]);
}

/**
 * 生成导航步骤
 * 思路：RDP 抽稀 → 找显著转向 → 合并过近转向 → 输出 ≤12 步
 */
export function buildSteps(coords, opts = {}) {
  const SPEED = opts.speed || 1.32;
  if (!coords || coords.length < 2) return Object.assign([], { total: 0, minutes: 0 });

  // 米制投影后抽稀
  const lat0 = coords[0][1];
  const mx = 111320 * Math.cos((lat0 * Math.PI) / 180), my = 110540;
  const lm = coords.map((c) => [c[0] * mx, c[1] * my]);
  const simp = rdp(lm, 1.2);
  // 回映到经纬度
  const pts = simp.map((p) => [p[0] / mx, p[1] / my]);

  // 逐段长度
  const seg = [];
  for (let i = 1; i < pts.length; i++) seg.push(dist(pts[i - 1], pts[i]));
  const cum = [0];
  for (let i = 0; i < seg.length; i++) cum.push(cum[i] + seg[i]);
  const total = cum[cum.length - 1];

  // 转向点
  const turns = [];
  for (let i = 1; i < pts.length - 1; i++) {
    const b1 = bearing(pts[i - 1], pts[i]);
    const b2 = bearing(pts[i], pts[i + 1]);
    let d = b2 - b1;
    while (d > 180) d -= 360;
    while (d < -180) d += 360;
    if (Math.abs(d) >= 30) turns.push({ i, d, b2, at: cum[i] });
  }

  // 合并：相距 < 15m 的连续转向保留转角最大的那个；同向小转角合并
  const merged = [];
  for (const t of turns) {
    const last = merged[merged.length - 1];
    if (last && t.at - last.at < 15) {
      if (Math.abs(t.d) > Math.abs(last.d)) merged[merged.length - 1] = t;
    } else if (last && Math.sign(t.d) === Math.sign(last.d) && t.at - last.at < 45 && Math.abs(t.d) < 60) {
      merged[merged.length - 1] = { ...t, d: last.d + t.d };
    } else {
      merged.push(t);
    }
  }

  const steps = [];
  const startBearing = bearing(pts[0], pts[Math.min(2, pts.length - 1)]);
  const first = merged[0];
  const firstLen = first ? first.at : total;
  steps.push({
    kind: 'start',
    text: `出发，朝${dirName(startBearing)}步行 ${fmt(firstLen)}`,
    dist: firstLen,
    coords: pts.slice(0, first ? first.i + 1 : pts.length),
  });

  for (let k = 0; k < merged.length; k++) {
    const t = merged[k];
    const nextAt = k + 1 < merged.length ? merged[k + 1].at : total;
    const L = nextAt - t.at;
    const mag = Math.abs(t.d);
    let verb = t.d > 0 ? '右转' : '左转';
    if (mag >= 140) verb = '掉头向';
    else if (mag < 50) verb = '稍' + verb;
    steps.push({
      kind: t.d > 0 ? 'right' : 'left',
      text: `${verb}，朝${dirName(t.b2)}${L > 6 ? '步行 ' + fmt(L) : '前行'}`,
      dist: L,
      coords: pts.slice(t.i, (k + 1 < merged.length ? merged[k + 1].i : pts.length - 1) + 1),
    });
  }
  steps.push({ kind: 'end', text: '到达终点', dist: 0, coords: [pts[pts.length - 1]] });

  // 步数过多时按距离裁掉最短的中间步
  while (steps.length > 11) {
    let mi = 1, mv = Infinity;
    for (let i = 1; i < steps.length - 1; i++) {
      if (steps[i].dist < mv) { mv = steps[i].dist; mi = i; }
    }
    steps.splice(mi, 1);
  }

  steps.total = total;
  steps.minutes = Math.max(1, Math.round(total / SPEED / 60));
  steps.points = pts;
  return steps;
}

export function fmt(m) {
  if (!isFinite(m)) return '—';
  if (m >= 1000) return (m / 1000).toFixed(2) + ' 公里';
  if (m >= 100) return Math.round(m / 10) * 10 + ' 米';
  return Math.round(m) + ' 米';
}

/* ============================================================
 * indoor-nav.js — 真实走廊避障 A* 寻路 & 同楼同层 / 跨层规划
 *
 * 核心思路（纯离线几何，零外部依赖）：
 *   楼层外轮廓 (floors/*.json) - 封闭房间 (rooms/*.json) = 真实可通行走廊！
 *   1) 将本层投影到细粒度二维栅格（默认 120×84）；
 *   2) 计算走廊到墙面的距离场，使路径自然贴合走廊中线而非擦墙；
 *   3) 起终点从各自房间临廊边缘（门口）出入，在走廊格内跑 8 方向 A*；
 *   4) 视线拉直平滑（Line-of-Sight String Pulling）消除锯齿，严禁穿墙；
 *   5) 同楼跨层时匹配上下层对齐楼梯井，按两段总路程最短择优拆分为 2 段引导。
 * ============================================================ */

export function roomKindOf(p) {
  const n = (p.name || '') + (p.no || '');
  if (/走廊|过道|门厅|大厅|中庭/.test(n)) return 'corridor';
  if (/阶梯/.test(n)) return 'teach';
  if (/楼梯|电梯|扶梯|梯间/.test(n)) return 'stair';
  if (/卫|厕/.test(n)) return 'wc';
  if (/^[0-9A-Za-z-]+$/.test(p.no || '')) return 'teach';
  return 'other';
}

export function geomCentroid(geom) {
  const polys = geom.type === 'Polygon' ? [geom.coordinates] : geom.coordinates;
  let sx = 0, sy = 0, n = 0;
  for (const poly of polys) {
    for (const p of poly[0]) { sx += p[0]; sy += p[1]; n++; }
  }
  return n ? [sx / n, sy / n] : [0, 0];
}

export function metersBetween(a, b) {
  const dx = (a[0] - b[0]) * 111320 * Math.cos(((a[1] + b[1]) * 0.5 * Math.PI) / 180);
  const dy = (a[1] - b[1]) * 110540;
  return Math.hypot(dx, dy);
}

function pointInRing(x, y, ring) {
  let inside = false;
  for (let i = 0, j = ring.length - 1; i < ring.length; j = i++) {
    const xi = ring[i][0], yi = ring[i][1];
    const xj = ring[j][0], yj = ring[j][1];
    const intersect = ((yi > y) !== (yj > y)) &&
      (x < ((xj - xi) * (y - yi)) / ((yj - yi) || 1e-12) + xi);
    if (intersect) inside = !inside;
  }
  return inside;
}

function pointInProjectedGeom(x, y, projGeom) {
  if (x < projGeom.minX || x > projGeom.maxX || y < projGeom.minY || y > projGeom.maxY) {
    return false;
  }
  for (const poly of projGeom.polys) {
    if (!pointInRing(x, y, poly[0])) continue;
    let inHole = false;
    for (let h = 1; h < poly.length; h++) {
      if (pointInRing(x, y, poly[h])) { inHole = true; break; }
    }
    if (!inHole) return true;
  }
  return false;
}

function projectGeometry(geom, toXY) {
  const rawPolys = geom.type === 'Polygon' ? [geom.coordinates] : geom.coordinates;
  let minX = Infinity, minY = Infinity, maxX = -Infinity, maxY = -Infinity;
  const polys = rawPolys.map((poly) =>
    poly.map((ring) =>
      ring.map((pt) => {
        const p = toXY(pt);
        if (p[0] < minX) minX = p[0];
        if (p[0] > maxX) maxX = p[0];
        if (p[1] < minY) minY = p[1];
        if (p[1] > maxY) maxY = p[1];
        return p;
      }),
    ),
  );
  return { polys, minX, minY, maxX, maxY };
}

class MinHeap {
  constructor() { this.a = []; }
  get size() { return this.a.length; }
  push(f, idx) {
    const a = this.a;
    a.push([f, idx]);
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

/**
 * 在单个楼层内规划真实走廊避障路径。
 * 返回经纬度坐标折线 `[ [lng, lat], ... ]` 以及步行估算距离（米）。
 */
export function planFloorCorridorPath(opts) {
  const {
    floorFeatures = [],
    roomFeatures = [],
    startLngLat,
    endLngLat,
    startGid = null,
    endGid = null,
  } = opts;

  if (!startLngLat || !endLngLat) return { coords: [], distMeters: 0, viaCorridor: false };
  const straightDist = metersBetween(startLngLat, endLngLat);
  if (straightDist < 1.5) {
    return { coords: [startLngLat, endLngLat], distMeters: straightDist, viaCorridor: true };
  }

  const allGeoms = floorFeatures.concat(roomFeatures);
  if (!allGeoms.length) {
    return { coords: [startLngLat, endLngLat], distMeters: straightDist, viaCorridor: false };
  }

  // 建立本层局部米制坐标系（保证等比栅格）
  let minLng = Math.min(startLngLat[0], endLngLat[0]);
  let maxLng = Math.max(startLngLat[0], endLngLat[0]);
  let minLat = Math.min(startLngLat[1], endLngLat[1]);
  let maxLat = Math.max(startLngLat[1], endLngLat[1]);
  for (const f of allGeoms) {
    const polys = f.geometry.type === 'Polygon' ? [f.geometry.coordinates] : f.geometry.coordinates;
    for (const poly of polys) for (const ring of poly) for (const p of ring) {
      if (p[0] < minLng) minLng = p[0];
      if (p[0] > maxLng) maxLng = p[0];
      if (p[1] < minLat) minLat = p[1];
      if (p[1] > maxLat) maxLat = p[1];
    }
  }
  const midLat = (minLat + maxLat) * 0.5;
  const mx = 111320 * Math.cos((midLat * Math.PI) / 180);
  const my = 110540;
  const padM = 2.5;
  const originLng = minLng - padM / mx;
  const originLat = minLat - padM / my;
  const widthM = Math.max((maxLng - minLng) * mx + padM * 2, 4);
  const heightM = Math.max((maxLat - minLat) * my + padM * 2, 4);

  const toXY = (pt) => [(pt[0] - originLng) * mx, (pt[1] - originLat) * my];
  const toLngLat = (xy) => [originLng + xy[0] / mx, originLat + xy[1] / my];

  // 自适应栅格分辨率：约 0.65m~1.2m 一格，上限 128×96 保证毫秒级速度
  const maxDim = Math.max(widthM, heightM);
  const stepM = Math.max(0.55, Math.min(1.4, maxDim / 116));
  const cols = Math.max(12, Math.min(132, Math.ceil(widthM / stepM)));
  const rows = Math.max(12, Math.min(96, Math.ceil(heightM / stepM)));
  const cellW = widthM / cols;
  const cellH = heightM / rows;

  const projFloors = floorFeatures.map((f) => projectGeometry(f.geometry, toXY));
  const blockedRooms = [];
  const corridorRooms = [];
  const specialRooms = new Map(); // gid -> projGeom

  for (const f of roomFeatures) {
    const pr = f.properties || {};
    const kind = pr.kind || roomKindOf(pr);
    const pg = projectGeometry(f.geometry, toXY);
    if (pr.gid != null && (pr.gid === startGid || pr.gid === endGid)) {
      specialRooms.set(pr.gid, pg);
    }
    if (kind === 'corridor') {
      corridorRooms.push(pg);
    } else if (kind !== 'stair') {
      blockedRooms.push({ gid: pr.gid, pg });
    }
  }

  // cellType: 0 = 外部墙体, 1 = 走廊可通行, 2 = 封闭房间内部
  const N = cols * rows;
  const grid = new Uint8Array(N);
  const owner = new Int32Array(N).fill(-1);

  for (let r = 0; r < rows; r++) {
    const cy = (r + 0.5) * cellH;
    for (let c = 0; c < cols; c++) {
      const cx = (c + 0.5) * cellW;
      const idx = r * cols + c;
      let inFloor = false;
      for (let i = 0; i < projFloors.length; i++) {
        if (pointInProjectedGeom(cx, cy, projFloors[i])) { inFloor = true; break; }
      }
      if (!inFloor) continue;

      let explicitCorr = false;
      for (let i = 0; i < corridorRooms.length; i++) {
        if (pointInProjectedGeom(cx, cy, corridorRooms[i])) { explicitCorr = true; break; }
      }
      if (explicitCorr) {
        grid[idx] = 1;
        continue;
      }

      let hitGid = -1;
      for (let i = 0; i < blockedRooms.length; i++) {
        if (pointInProjectedGeom(cx, cy, blockedRooms[i].pg)) {
          hitGid = blockedRooms[i].gid != null ? blockedRooms[i].gid : 0;
          break;
        }
      }
      if (hitGid !== -1) {
        grid[idx] = 2;
        owner[idx] = hitGid;
      } else {
        grid[idx] = 1;
      }
    }
  }

  // 计算走廊离墙安全距离（2-pass 距离变换），让路线自动走走廊中线
  const clear = new Uint8Array(N);
  for (let i = 0; i < N; i++) clear[i] = grid[i] === 1 ? 255 : 0;
  for (let r = 0; r < rows; r++) {
    for (let c = 0; c < cols; c++) {
      const idx = r * cols + c;
      if (clear[idx] === 0) continue;
      let v = clear[idx];
      if (r > 0) v = Math.min(v, clear[idx - cols] + 1);
      if (c > 0) v = Math.min(v, clear[idx - 1] + 1);
      clear[idx] = v;
    }
  }
  for (let r = rows - 1; r >= 0; r--) {
    for (let c = cols - 1; c >= 0; c--) {
      const idx = r * cols + c;
      if (clear[idx] === 0) continue;
      let v = clear[idx];
      if (r + 1 < rows) v = Math.min(v, clear[idx + cols] + 1);
      if (c + 1 < cols) v = Math.min(v, clear[idx + 1] + 1);
      clear[idx] = v;
    }
  }

  const sXY = toXY(startLngLat);
  const eXY = toXY(endLngLat);

  const cellCenter = (idx) => {
    const r = Math.floor(idx / cols);
    const c = idx - r * cols;
    return [(c + 0.5) * cellW, (r + 0.5) * cellH];
  };

  // 查找起点 / 终点最合理的「走廊门口」：优先贴近该房间外墙的走廊格，再退化至最近走廊格
  const findDoorCell = (xy, roomGid, towardXY) => {
    let bestDoor = -1;
    let bestScore = Infinity;

    if (roomGid != null) {
      for (let r = 0; r < rows; r++) {
        for (let c = 0; c < cols; c++) {
          const idx = r * cols + c;
          if (grid[idx] !== 1) continue;
          // 检查 4 邻域是否紧贴该房间（即走廊门口位置）
          let touches = false;
          if (r > 0 && owner[idx - cols] === roomGid) touches = true;
          else if (r + 1 < rows && owner[idx + cols] === roomGid) touches = true;
          else if (c > 0 && owner[idx - 1] === roomGid) touches = true;
          else if (c + 1 < cols && owner[idx + 1] === roomGid) touches = true;
          if (!touches) continue;
          const p = cellCenter(idx);
          const sc = Math.hypot(p[0] - xy[0], p[1] - xy[1]) +
            0.22 * Math.hypot(p[0] - towardXY[0], p[1] - towardXY[1]);
          if (sc < bestScore) { bestScore = sc; bestDoor = idx; }
        }
      }
    }
    if (bestDoor >= 0) return bestDoor;

    // 退化：找离该点最近的走廊格
    for (let i = 0; i < N; i++) {
      if (grid[i] !== 1) continue;
      const p = cellCenter(i);
      const d = Math.hypot(p[0] - xy[0], p[1] - xy[1]);
      if (d < bestScore) { bestScore = d; bestDoor = i; }
    }
    return bestDoor;
  };

  const sCell = findDoorCell(sXY, startGid, eXY);
  const eCell = findDoorCell(eXY, endGid, sXY);
  if (sCell < 0 || eCell < 0) {
    return { coords: [startLngLat, endLngLat], distMeters: straightDist, viaCorridor: false };
  }

  // 8 方向 A*（严格先只在走廊走；若某些楼层被墙隔断，才允许极高代价穿过室内连廊避免报错）
  const runAStar = (allowRoomBridge) => {
    const gScore = new Float32Array(N).fill(Infinity);
    const prev = new Int32Array(N).fill(-1);
    const closed = new Uint8Array(N);
    const ePos = cellCenter(eCell);
    const heap = new MinHeap();
    gScore[sCell] = 0;
    heap.push(Math.hypot(cellCenter(sCell)[0] - ePos[0], cellCenter(sCell)[1] - ePos[1]), sCell);

    const DIRS = [
      [-1, 0, cellW], [1, 0, cellW], [0, -1, cellH], [0, 1, cellH],
      [-1, -1, Math.hypot(cellW, cellH)], [1, -1, Math.hypot(cellW, cellH)],
      [-1, 1, Math.hypot(cellW, cellH)], [1, 1, Math.hypot(cellW, cellH)],
    ];

    while (heap.size) {
      const [, cur] = heap.pop();
      if (cur === eCell) break;
      if (closed[cur]) continue;
      closed[cur] = 1;
      const cr = Math.floor(cur / cols);
      const cc = cur - cr * cols;
      for (let d = 0; d < 8; d++) {
        const nc = cc + DIRS[d][0];
        const nr = cr + DIRS[d][1];
        if (nc < 0 || nc >= cols || nr < 0 || nr >= rows) continue;
        const nb = nr * cols + nc;
        if (closed[nb]) continue;
        const t = grid[nb];
        if (t === 0) continue;
        if (t === 2 && !allowRoomBridge) continue;
        // 对角线防穿角：两侧正交格必须都不是墙
        if (d >= 4) {
          const t1 = grid[cr * cols + nc];
          const t2 = grid[nr * cols + cc];
          if (t1 === 0 || t2 === 0 || (!allowRoomBridge && (t1 === 2 || t2 === 2))) continue;
        }
        // 走廊中心偏好权重：离墙越远越省代价，自然贴走廊中轴走
        const wallPenalty = t === 2 ? 28.0 : (1.0 + 1.15 / (clear[nb] + 0.65));
        const tentative = gScore[cur] + DIRS[d][2] * wallPenalty;
        if (tentative < gScore[nb]) {
          gScore[nb] = tentative;
          prev[nb] = cur;
          const p = cellCenter(nb);
          heap.push(tentative + Math.hypot(p[0] - ePos[0], p[1] - ePos[1]), nb);
        }
      }
    }
    if (gScore[eCell] === Infinity) return null;
    const path = [];
    for (let cur = eCell; cur !== -1; cur = prev[cur]) path.push(cur);
    path.reverse();
    return path;
  };

  let cellPath = runAStar(false);
  const pureCorridor = !!cellPath;
  if (!cellPath) cellPath = runAStar(true);
  if (!cellPath || !cellPath.length) {
    return { coords: [startLngLat, endLngLat], distMeters: straightDist, viaCorridor: false };
  }

  // 视线拉直（Line-of-Sight String Pulling）：只在纯走廊格上合并共线/可视段，消除栅格锯齿且绝不穿墙
  const hasLineOfSight = (idxA, idxB) => {
    const r0 = Math.floor(idxA / cols), c0 = idxA - r0 * cols;
    const r1 = Math.floor(idxB / cols), c1 = idxB - r1 * cols;
    const steps = Math.max(Math.abs(c1 - c0), Math.abs(r1 - r0)) * 2;
    if (steps === 0) return true;
    for (let s = 1; s < steps; s++) {
      const f = s / steps;
      const c = Math.round(c0 + (c1 - c0) * f);
      const r = Math.round(r0 + (r1 - r0) * f);
      const idx = r * cols + c;
      if (grid[idx] !== 1) return false;
    }
    return true;
  };

  const smoothCells = [cellPath[0]];
  let anchor = 0;
  while (anchor < cellPath.length - 1) {
    let furthest = anchor + 1;
    for (let probe = cellPath.length - 1; probe > anchor + 1; probe--) {
      if (hasLineOfSight(cellPath[anchor], cellPath[probe])) {
        furthest = probe;
        break;
      }
    }
    smoothCells.push(cellPath[furthest]);
    anchor = furthest;
  }

  // 组装最终经纬度路径：起点房中心 -> 门口 -> 平滑走廊折线 -> 终点门口 -> 终点房中心
  const xyPts = [sXY];
  for (const idx of smoothCells) {
    const p = cellCenter(idx);
    const last = xyPts[xyPts.length - 1];
    if (Math.hypot(p[0] - last[0], p[1] - last[1]) > 0.4) xyPts.push(p);
  }
  const lastPt = xyPts[xyPts.length - 1];
  if (Math.hypot(eXY[0] - lastPt[0], eXY[1] - lastPt[1]) > 0.4) xyPts.push(eXY);

  const coords = xyPts.map(toLngLat);
  let distMeters = 0;
  for (let i = 1; i < coords.length; i++) distMeters += metersBetween(coords[i - 1], coords[i]);
  return { coords, distMeters, viaCorridor: pureCorridor };
}

/** 收集某层的所有楼梯中心点（来自 stairsGeo + 房间标为 stair） */
function collectFloorStairs(level, roomFeatures, stairFeatures) {
  const pts = [];
  for (const f of stairFeatures) {
    if (f.properties && f.properties.level === level) {
      pts.push({ pt: geomCentroid(f.geometry), label: '楼梯间' });
    }
  }
  for (const f of roomFeatures) {
    const p = f.properties || {};
    if (p.level === level && roomKindOf(p) === 'stair') {
      pts.push({ pt: geomCentroid(f.geometry), label: p.name || p.no || '楼梯/电梯' });
    }
  }
  return pts;
}

function fmtLv(lv) {
  if (lv == null) return '?F';
  return lv < 0 ? 'B' + -lv : lv + 'F';
}

/**
 * 统一楼内导航规划器（支持同楼同层直达、同楼跨层最优楼梯两段引导、室外入楼衔接）。
 *
 * @param {object} opts
 * @param {string} opts.bmap
 * @param {string} opts.buildingName
 * @param {Array}  opts.allFloors
 * @param {Array}  opts.allRooms
 * @param {Array}  opts.allStairs
 * @param {object} opts.start  { level, gid?, lngLat, label }
 * @param {object} opts.end    { level, gid?, lngLat, label }
 */
export function planIndoorRoute(opts) {
  const { bmap, buildingName, allFloors = [], allRooms = [], allStairs = [], start, end } = opts;
  if (!start || !end) return null;

  const floorsByLv = (lv) => allFloors.filter((f) => f.properties && f.properties.level === lv);
  const roomsByLv = (lv) => allRooms.filter((f) => f.properties && f.properties.level === lv);

  // 场景 A：同楼同层 -> 直接沿本层真实走廊 A* 连通，绝不绕楼梯
  if (start.level === end.level) {
    const res = planFloorCorridorPath({
      floorFeatures: floorsByLv(end.level),
      roomFeatures: roomsByLv(end.level),
      startLngLat: start.lngLat,
      endLngLat: end.lngLat,
      startGid: start.gid ?? null,
      endGid: end.gid ?? null,
    });
    const m = Math.max(1, Math.round(res.distMeters));
    return {
      bmap,
      buildingName,
      sameFloor: true,
      startLevel: start.level,
      endLevel: end.level,
      startLabel: start.label,
      endLabel: end.label,
      totalMeters: m,
      legs: [{
        level: end.level,
        coords: res.coords,
        distMeters: m,
        startBadge: '起',
        endBadge: '终',
        instruction: `${fmtLv(end.level)} 同层直达：从 ${start.label} 沿走廊步行约 ${m} 米到 ${end.label}`,
        nextLevel: null,
      }],
    };
  }

  // 场景 B：同楼跨层 -> 匹配上下层楼梯井，择优总路程最短的那部楼梯拆两段走廊寻路
  const sStairs = collectFloorStairs(start.level, allRooms, allStairs);
  const eStairs = collectFloorStairs(end.level, allRooms, allStairs);
  let chosenS = null;
  let chosenE = null;
  let bestPairScore = Infinity;

  if (sStairs.length && eStairs.length) {
    for (const ss of sStairs) {
      // 找目标层水平位置最对齐的同一部楼梯井
      let aligned = eStairs[0];
      let alignD = Infinity;
      for (const es of eStairs) {
        const d = metersBetween(ss.pt, es.pt);
        if (d < alignD) { alignD = d; aligned = es; }
      }
      const totalApprox = metersBetween(start.lngLat, ss.pt) + metersBetween(aligned.pt, end.lngLat) + alignD * 0.5;
      if (totalApprox < bestPairScore) {
        bestPairScore = totalApprox;
        chosenS = ss;
        chosenE = aligned;
      }
    }
  } else if (sStairs.length) {
    chosenS = sStairs.reduce((b, x) =>
      metersBetween(start.lngLat, x.pt) < metersBetween(start.lngLat, b.pt) ? x : b, sStairs[0]);
    chosenE = chosenS;
  } else if (eStairs.length) {
    chosenE = eStairs.reduce((b, x) =>
      metersBetween(end.lngLat, x.pt) < metersBetween(end.lngLat, b.pt) ? x : b, eStairs[0]);
    chosenS = chosenE;
  } else {
    // 楼栋缺楼梯数据时用中心点兜底
    const mid = [(start.lngLat[0] + end.lngLat[0]) * 0.5, (start.lngLat[1] + end.lngLat[1]) * 0.5];
    chosenS = { pt: mid, label: '楼梯' };
    chosenE = { pt: mid, label: '楼梯' };
  }

  const leg1 = planFloorCorridorPath({
    floorFeatures: floorsByLv(start.level),
    roomFeatures: roomsByLv(start.level),
    startLngLat: start.lngLat,
    endLngLat: chosenS.pt,
    startGid: start.gid ?? null,
    endGid: null,
  });
  const leg2 = planFloorCorridorPath({
    floorFeatures: floorsByLv(end.level),
    roomFeatures: roomsByLv(end.level),
    startLngLat: chosenE.pt,
    endLngLat: end.lngLat,
    startGid: null,
    endGid: end.gid ?? null,
  });

  const m1 = Math.max(1, Math.round(leg1.distMeters));
  const m2 = Math.max(1, Math.round(leg2.distMeters));
  const dirWord = end.level > start.level ? '上楼' : '下楼';

  return {
    bmap,
    buildingName,
    sameFloor: false,
    startLevel: start.level,
    endLevel: end.level,
    startLabel: start.label,
    endLabel: end.label,
    totalMeters: m1 + m2,
    legs: [
      {
        level: start.level,
        coords: leg1.coords,
        distMeters: m1,
        startBadge: '起',
        endBadge: '梯',
        instruction: `① ${fmtLv(start.level)}：从 ${start.label} 沿走廊步行约 ${m1} 米至楼梯，${dirWord}到 ${fmtLv(end.level)}`,
        nextLevel: end.level,
      },
      {
        level: end.level,
        coords: leg2.coords,
        distMeters: m2,
        startBadge: '梯',
        endBadge: '终',
        instruction: `② ${fmtLv(end.level)}：出楼梯后沿走廊步行约 ${m2} 米到达 ${end.label}`,
        nextLevel: null,
      },
    ],
  };
}

/** 从当前楼层/楼栋寻找离给定坐标最近的设施（如卫生间 wc 或楼梯 stair）。 */
export function findNearestFacilityRoom(allRooms, currentLevel, fromLngLat, targetKind = 'wc') {
  const candidates = (allRooms || []).filter((f) => f.properties && roomKindOf(f.properties) === targetKind);
  if (!candidates.length) return null;
  const sameLv = candidates.filter((f) => f.properties.level === currentLevel);
  const pool = sameLv.length ? sameLv : candidates;
  let best = null;
  let bestScore = Infinity;
  for (const f of pool) {
    const c = geomCentroid(f.geometry);
    const lvPenalty = Math.abs((f.properties.level ?? currentLevel) - currentLevel) * 25;
    const sc = metersBetween(fromLngLat, c) + lvPenalty;
    if (sc < bestScore) { bestScore = sc; best = f; }
  }
  return best;
}

// tools/verify.mjs — 端到端验收：断言 + 截图 + 报告
// 用法: node tools/verify.mjs [url]
import { spawn } from 'node:child_process';
import fs from 'node:fs';
import path from 'node:path';

const CHROME = process.env.CHROME_PATH || (process.platform === 'win32'
  ? 'C:\\Program Files\\Google\\Chrome\\Application\\chrome.exe'
  : '/usr/bin/google-chrome');
const PORT = 9344;
const ROOT = path.resolve(process.cwd());
const OUT = process.env.OUT_DIR || path.join(ROOT, '_build', 'verify');
const URL_ = process.argv[2] || 'http://127.0.0.1:8788/index.html';

fs.mkdirSync(OUT, { recursive: true });

const chrome = spawn(CHROME, [
  '--headless=new', '--disable-gpu', '--enable-unsafe-swiftshader', '--use-angle=swiftshader',
  '--hide-scrollbars', '--window-size=1440,900', `--remote-debugging-port=${PORT}`,
  '--no-first-run', '--no-default-browser-check',
  '--user-data-dir=' + path.join(process.env.TEMP || '/tmp', 'mjuver' + Date.now()),
  'about:blank',
], { stdio: 'ignore' });

const sleep = (ms) => new Promise((r) => setTimeout(r, ms));

async function wsUrl() {
  for (let i = 0; i < 80; i++) {
    try {
      const r = await fetch(`http://127.0.0.1:${PORT}/json/list`);
      const l = await r.json();
      const p = l.find((t) => t.type === 'page');
      if (p?.webSocketDebuggerUrl) return p.webSocketDebuggerUrl;
    } catch {}
    await sleep(250);
  }
  throw new Error('devtools unreachable');
}

class CDP {
  constructor(ws) {
    this.ws = ws; this.id = 0; this.pending = new Map();
    ws.addEventListener('message', (ev) => {
      const m = JSON.parse(ev.data);
      if (m.id && this.pending.has(m.id)) {
        const { res, rej } = this.pending.get(m.id);
        this.pending.delete(m.id);
        m.error ? rej(new Error(JSON.stringify(m.error))) : res(m.result);
      }
    });
  }
  send(method, params = {}) {
    const id = ++this.id;
    return new Promise((res, rej) => {
      this.pending.set(id, { res, rej });
      this.ws.send(JSON.stringify({ id, method, params }));
      setTimeout(() => { if (this.pending.has(id)) { this.pending.delete(id); rej(new Error('timeout ' + method)); } }, 60000);
    });
  }
  async eval(expr) {
    const r = await this.send('Runtime.evaluate', { expression: expr, awaitPromise: true, returnByValue: true, userGesture: true });
    if (r.exceptionDetails) throw new Error(r.exceptionDetails.text + ' ' + (r.exceptionDetails.exception?.description || ''));
    return r.result?.value;
  }
  async shot(name) {
    const r = await this.send('Page.captureScreenshot', { format: 'png' });
    const p = path.join(OUT, name + '.png');
    fs.writeFileSync(p, Buffer.from(r.data, 'base64'));
    return p;
  }
}

const results = [];
function check(name, ok, detail) {
  results.push({ name, ok: !!ok, detail });
  console.log(`${ok ? 'PASS' : 'FAIL'}  ${name}${detail ? '  — ' + detail : ''}`);
}

const ws = new WebSocket(await wsUrl());
await new Promise((res, rej) => { ws.addEventListener('open', res); ws.addEventListener('error', rej); });
const cdp = new CDP(ws);
await cdp.send('Page.enable');
await cdp.send('Runtime.enable');
await cdp.send('Network.enable');
await cdp.send('Network.setCacheDisabled', { cacheDisabled: true });
await cdp.send('Emulation.setDeviceMetricsOverride', { width: 1440, height: 900, deviceScaleFactor: 1, mobile: false });
await cdp.send('Page.navigate', { url: URL_ });
await sleep(1500);

let ready = false;
for (let i = 0; i < 100 && !ready; i++) {
  try { ready = await cdp.eval('!!(window.MJU && window.MJU.ready())'); } catch {}
  if (!ready) await sleep(200);
}
check('应用启动就绪 (MJU.ready)', ready, 'stage=' + (await cdp.eval('window.__stage').catch(() => '?')));
if (!ready) { await cdp.shot('00-fail'); fs.writeFileSync(path.join(OUT, 'report.json'), JSON.stringify(results, null, 2)); process.exit(1); }

await cdp.eval('window.MJU.instant(true)');
await sleep(500);

/* ---------- 1. 数据完整性 ---------- */
const counts = await cdp.eval('(function(){var c=window.MJU.counts();return c;})()');
check('建筑数 = 112', counts.buildings === 112, JSON.stringify(counts));
check('房间数 = 12659', counts.rooms === 12659, 'rooms=' + counts.rooms);
check('楼层数 = 472', counts.floors === 472, 'floors=' + counts.floors);
check('步行网节点 > 30000', counts.walkNodes > 30000, 'nodes=' + counts.walkNodes);

const gnm = await (await fetch(new URL('data/gnm.geojson', URL_))).json();
const tennisCourts = gnm.features.filter((f) => f.properties.kind === 'tennis').length;
check('网球场 5 片已标注', tennisCourts === 5, 'tennis=' + tennisCourts);

/* ---------- 2. 首屏渲染 ---------- */
const lyr = await cdp.eval(`(function(){
  var m=window.MJU.state().map;
  var need=['l-ground','l-green','l-water','l-roadArea','l-parking','l-trees','l-roads','l-track','l-buildings-3d','l-buildings-2d','l-buildings-line'];
  var missing=need.filter(function(id){return !m.getLayer(id);});
  var feats=m.queryRenderedFeatures({layers:['l-buildings-3d']}).length;
  return {missing:missing, rendered:feats, zoom:+m.getZoom().toFixed(2), pitch:m.getPitch()};
})()`);
check('全部图层已创建', lyr.missing.length === 0, '缺失=' + lyr.missing.join(','));
check('首屏渲染到建筑', lyr.rendered > 30, 'rendered=' + lyr.rendered + ' zoom=' + lyr.zoom);
await cdp.shot('01-home');

/* ---------- 3. 搜索 ---------- */
const s1 = await cdp.eval(`(function(){
  var r=window.MJU.search('3A302');
  var hit=r.filter(function(x){return x.kind==='room';})[0];
  return {n:r.length, room:hit&&hit.room.no, bmap:hit&&hit.room.bmap, level:hit&&hit.room.level};
})()`);
check('搜索 3A302 命中房间', s1.room === '3A302' && s1.bmap === '04003' && s1.level === 3, JSON.stringify(s1));

const s2 = await cdp.eval(`(function(){var r=window.MJU.search('图书馆');return r.slice(0,3).map(function(x){return x.name;});})()`);
check('搜索"图书馆"有结果', Array.isArray(s2) && s2.length > 0, JSON.stringify(s2));

const s3 = await cdp.eval(`(function(){var r=window.MJU.search('计算机');return r.length;})()`);
check('搜索"计算机"有结果', s3 > 0, 'hits=' + s3);

/* ---------- 4. 楼栋面板 + 室内 ---------- */
await cdp.eval(`window.MJU.select('04003')`);
await sleep(900);
const panel = await cdp.eval(`(function(){
  var p=document.getElementById('bpanel');
  return {open:p.classList.contains('show'), name:document.getElementById('bname').textContent,
          floors:document.querySelectorAll('#floors .fbtn').length,
          rooms:document.querySelectorAll('#rlist .ri2').length};
})()`);
check('楼栋面板打开且信息正确', panel.open && panel.name.indexOf('教学楼3') >= 0, JSON.stringify(panel));
check('楼层按钮存在', panel.floors > 0, 'floors=' + panel.floors);
check('房间列表非空', panel.rooms > 0, 'rooms=' + panel.rooms);
await cdp.shot('02-building');

await cdp.eval(`window.MJU.enter('04003', 3)`);
await sleep(1200);
const indoor = await cdp.eval(`(function(){
  var s=window.MJU.state();
  var modal=document.getElementById('indoorModal');
  var rooms=document.querySelectorAll('#indSvg .ind-room').length;
  var floors=document.querySelectorAll('#indSvg .ind-floor-poly').length;
  return {open:!!(modal&&modal.classList.contains('show')), level:s.indoor&&s.indoor.level,
          rooms:rooms, floors:floors, pitch:s.map.getPitch(),
          rail:document.querySelectorAll('#floorrail button').length};
})()`);
check('进入 3F 成功', indoor.open && indoor.level === 3, 'open=' + indoor.open + ' level=' + indoor.level);
check('室内房间已渲染', indoor.rooms > 20, 'rooms=' + indoor.rooms);
check('楼层轮廓已渲染', indoor.floors >= 1, 'floors=' + indoor.floors);
check('主地图保持 3D 未压平', indoor.pitch > 0, 'pitch=' + indoor.pitch);
check('楼层条按钮存在', indoor.rail > 1, 'buttons=' + indoor.rail);
await cdp.shot('03-indoor');

/* ---------- 5. 导航 ---------- */
const nav = await cdp.eval(`window.MJU.navigateToRoom('3A302',[119.1672,26.0651])`);
await sleep(1500);
const route = await cdp.eval(`(function(){
  var s=window.MJU.state();
  var src=s.map.getSource('route')._data;
  var coords=src.features[0]?src.features[0].geometry.coordinates:[];
  return {dist:+s.route.dist.toFixed(0), steps:document.querySelectorAll('#rsteps li').length,
          coords:coords.length, summary:document.getElementById('rsummary').textContent,
          indoor:s.indoor===null};
})()`);
check('导航成功返回', nav.ok === true, JSON.stringify(nav));
check('路线距离合理 (300m~3km)', route.dist > 300 && route.dist < 3000, 'dist=' + route.dist + 'm');
check('路线已绘制到地图', route.coords > 10, 'coords=' + route.coords);
check('转向步骤 3~12 条', route.steps >= 3 && route.steps <= 12, 'steps=' + route.steps);
check('导航时已退出室内', route.indoor, 'indoor=null');
await cdp.shot('04-route');

/* ---------- 6. 课表 ---------- */
const sched = await cdp.eval(`(function(){
  var s=window.MJU.state();
  return {courses:s.sched?s.sched.courses.length:0,
          matched:s.sched?s.sched.courses.filter(function(c){return c.matched;}).length:0};
})()`);
check('课表已载入 24 门', sched.courses === 24, 'courses=' + sched.courses);
check('教室匹配率 ≥ 20/24', sched.matched >= 20, 'matched=' + sched.matched);
await cdp.eval(`window.MJU.showTab('schedule')`);
await sleep(700);
const cells = await cdp.eval(`document.querySelectorAll('#schedgrid .sched-block').length`);
check('课表格子已渲染', cells > 20, 'cells=' + cells);
await cdp.shot('05-schedule');

/* ---------- 7. 分类过滤 ---------- */
await cdp.eval(`(function(){document.getElementById('schedSheet').classList.remove('show');document.getElementById('routeSheet').classList.remove('show');document.querySelectorAll('.dockbtn').forEach(function(b){b.classList.toggle('active',b.dataset.tab==='map');});return 1;})()`);
await cdp.eval(`document.querySelector('#cats .cat[data-cat="teach"]').click()`);
await sleep(600);
const filtered = await cdp.eval(`window.MJU.state().map.queryRenderedFeatures({layers:['l-buildings-3d']}).length`);
check('分类过滤生效', filtered > 0 && filtered < 40, 'rendered=' + filtered);
await cdp.shot('06-filter');
await cdp.eval(`document.querySelector('#cats .cat[data-cat="all"]').click()`);

/* ---------- 8. 主题 / 2D ---------- */
await cdp.eval(`window.MJU.set3D(false)`);
await sleep(600);
const flat = await cdp.eval(`(function(){var m=window.MJU.state().map;return {pitch:m.getPitch(),v3:m.getLayoutProperty('l-buildings-3d','visibility'),v2:m.getLayoutProperty('l-buildings-2d','visibility')};})()`);
check('2D 模式生效', flat.pitch === 0 && flat.v3 === 'none' && flat.v2 === 'visible', JSON.stringify(flat));
await cdp.shot('07-2d');

await cdp.eval(`window.MJU.theme('light')`);
await sleep(600);
const light = await cdp.eval(`(function(){var m=window.MJU.state().map;return {bg:m.getPaintProperty('bg','background-color'), cls:document.body.className};})()`);
check('亮色主题生效', light.cls.indexOf('light') >= 0, JSON.stringify(light));
await cdp.shot('08-light');
await cdp.eval(`window.MJU.theme('dark'); window.MJU.set3D(true)`);
await sleep(500);

/* ---------- 9. 深链 ---------- */
await cdp.send('Page.navigate', { url: URL_ + '#b=04012' });
await sleep(2500);
let dl = false;
for (let i = 0; i < 40 && !dl; i++) {
  try { dl = await cdp.eval(`(function(){var s=window.MJU.state();return !!(s.sel&&s.sel.mapid==='04012');})()`); } catch {}
  if (!dl) await sleep(250);
}
check('深链 #b=04012 打开图书馆', dl, '');
await cdp.shot('09-deeplink');

/* ---------- 10. 移动端 ---------- */
await cdp.eval(`(function(){document.getElementById('schedSheet').classList.remove('show');document.querySelectorAll('.dockbtn').forEach(function(b){b.classList.toggle('active',b.dataset.tab==='map');});return 1;})()`);
await cdp.send('Emulation.setDeviceMetricsOverride', { width: 390, height: 844, deviceScaleFactor: 2, mobile: true });
await cdp.eval(`(function(){window.MJU.state().map.resize();return 1;})()`);
await sleep(1200);
const mob = await cdp.eval(`(function(){
  return {overflow: document.documentElement.scrollWidth > 400,
          dock: !!document.querySelector('.dock'),
          search: getComputedStyle(document.querySelector('#q')).fontSize};
})()`);
check('移动端无横向溢出', !mob.overflow, 'scrollWidth>400=' + mob.overflow);
check('移动端底栏存在', mob.dock, '');
await cdp.shot('10-mobile');

/* ---------- 11. 控制台错误 ---------- */
const errs = await cdp.eval(`(function(){ return window.__stage; })()`);
check('无未捕获异常', String(errs).indexOf('error') < 0 && String(errs).indexOf('reject') < 0, 'stage=' + errs);

/* ---------- 汇总 ---------- */
const pass = results.filter((r) => r.ok).length;
const total = results.length;
const report = { url: URL_, at: new Date().toISOString(), pass, total, results };
fs.writeFileSync(path.join(OUT, 'report.json'), JSON.stringify(report, null, 2));
console.log(`\n==== ${pass}/${total} 通过 ====`);
console.log('截图目录:', OUT);

ws.close();
chrome.kill();
process.exit(pass === total ? 0 : 2);

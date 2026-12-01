// tools/cdp.mjs — 用 Chrome DevTools Protocol 驱动无头浏览器做交互测试与截图
import { spawn } from 'node:child_process';
import fs from 'node:fs';
import path from 'node:path';

const CHROME = process.env.CHROME_PATH || (process.platform === 'win32'
  ? 'C:\\Program Files\\Google\\Chrome\\Application\\chrome.exe'
  : '/usr/bin/google-chrome');
const PORT = 9333;
const ROOT = path.resolve(process.cwd());
const OUT = process.env.OUT_DIR || path.join(ROOT, '_build', 'shots');

fs.mkdirSync(OUT, { recursive: true });

const chrome = spawn(CHROME, [
  '--headless=new',
  '--disable-gpu',
  '--enable-unsafe-swiftshader',
  '--use-angle=swiftshader',
  '--hide-scrollbars',
  '--window-size=1440,900',
  `--remote-debugging-port=${PORT}`,
  '--no-first-run',
  '--no-default-browser-check',
  '--user-data-dir=' + path.join(process.env.TEMP || '/tmp', 'mjucdp' + Date.now()),
  'about:blank',
], { stdio: 'ignore' });

const sleep = (ms) => new Promise((r) => setTimeout(r, ms));

async function getWsUrl() {
  for (let i = 0; i < 60; i++) {
    try {
      const r = await fetch(`http://127.0.0.1:${PORT}/json/list`);
      const list = await r.json();
      const page = list.find((t) => t.type === 'page');
      if (page?.webSocketDebuggerUrl) return page.webSocketDebuggerUrl;
    } catch {}
    await sleep(250);
  }
  throw new Error('chrome devtools not reachable');
}

class CDP {
  constructor(ws) {
    this.ws = ws;
    this.id = 0;
    this.pending = new Map();
    ws.addEventListener('message', (ev) => {
      const msg = JSON.parse(ev.data);
      if (msg.id && this.pending.has(msg.id)) {
        const { resolve, reject } = this.pending.get(msg.id);
        this.pending.delete(msg.id);
        if (msg.error) reject(new Error(JSON.stringify(msg.error)));
        else resolve(msg.result);
      }
    });
  }
  send(method, params = {}) {
    const id = ++this.id;
    return new Promise((resolve, reject) => {
      this.pending.set(id, { resolve, reject });
      this.ws.send(JSON.stringify({ id, method, params }));
      setTimeout(() => {
        if (this.pending.has(id)) {
          this.pending.delete(id);
          reject(new Error('timeout ' + method));
        }
      }, 60000);
    });
  }
  async eval(expr, awaitPromise = true) {
    const r = await this.send('Runtime.evaluate', {
      expression: expr, awaitPromise, returnByValue: true,
      userGesture: true, allowUnsafeEvalBlockedByCSP: true,
    });
    if (r.exceptionDetails) throw new Error(r.exceptionDetails.text + ' ' + JSON.stringify(r.exceptionDetails.exception?.description || ''));
    return r.result?.value;
  }
  async shot(name) {
    const r = await this.send('Page.captureScreenshot', { format: 'png' });
    const p = path.join(OUT, name + '.png');
    fs.writeFileSync(p, Buffer.from(r.data, 'base64'));
    console.log('shot', p);
    return p;
  }
  async click(x, y) {
    await this.send('Input.dispatchMouseEvent', { type: 'mouseMoved', x, y, button: 'none', clickCount: 0 });
    await this.send('Input.dispatchMouseEvent', { type: 'mousePressed', x, y, button: 'left', clickCount: 1 });
    await this.send('Input.dispatchMouseEvent', { type: 'mouseReleased', x, y, button: 'left', clickCount: 1 });
  }
}

const url = process.argv[2] || 'http://127.0.0.1:8788/index.html';
const scenario = process.argv[3] || 'basic';

const wsUrl = await getWsUrl();
const ws = new WebSocket(wsUrl);
await new Promise((res, rej) => { ws.addEventListener('open', res); ws.addEventListener('error', rej); });
const cdp = new CDP(ws);
await cdp.send('Page.enable');
await cdp.send('Runtime.enable');
await cdp.send('Network.enable');
await cdp.send('Network.setCacheDisabled', { cacheDisabled: true });
await cdp.send('Emulation.setDeviceMetricsOverride', { width: 1440, height: 900, deviceScaleFactor: 1, mobile: false });

await cdp.send('Page.navigate', { url });
await sleep(1500);

// 等 MJU.ready()
let ready = false;
for (let i = 0; i < 80; i++) {
  try {
    ready = await cdp.eval('!!(window.MJU && window.MJU.ready())');
    if (ready) break;
  } catch {}
  await sleep(300);
}
console.log('ready =', ready, '| stage =', await cdp.eval('window.__stage').catch(() => '?'));
if (!ready) {
  console.log('ERR state:', await cdp.eval('document.getElementById("statusbar")?.textContent').catch(() => '?'));
  await cdp.shot('00-fail');
  process.exit(1);
}

await sleep(1200);
// 关掉相机动画，保证无头环境取景确定性
await cdp.eval('window.MJU.instant(true)');
await sleep(200);

const steps = {
  async basic() {
    await cdp.shot('01-home');
    // 搜索 3A302
    await cdp.eval(`(() => { const q=document.getElementById('q'); q.value='3A302'; q.dispatchEvent(new Event('input')); })()`);
    await sleep(700);
    await cdp.shot('02-search');
    const n = await cdp.eval(`document.querySelectorAll('#results .ritem').length`);
    console.log('search results', n);
    // 点第一个结果
    await cdp.eval(`document.querySelector('#results .ritem')?.click()`);
    await sleep(2600);
    await cdp.shot('03-indoor');
    console.log('indoor =', JSON.stringify(await cdp.eval('window.MJU.state().indoor')));
    // 关闭楼层面板，看平面
    await sleep(400);
    await cdp.shot('04-indoor-plan');
  },
  async route() {
    const r = await cdp.eval(`window.MJU.navigateToRoom('3A302', [119.1672, 26.0651])`);
    console.log('navigateToRoom', JSON.stringify(r));
    await sleep(3200);
    await cdp.shot('05-route');
    console.log('route steps', await cdp.eval(`document.querySelectorAll('#rsteps li').length`));
    console.log('summary', await cdp.eval(`document.getElementById('rsummary').textContent`));
  },
  async building() {
    await cdp.eval(`window.MJU.select('04012')`);
    await sleep(1800);
    await cdp.shot('06-building');
    await cdp.eval(`window.MJU.enter('04012', 1)`);
    await sleep(2600);
    await cdp.shot('07-floor');
  },
  async schedule() {
    await cdp.eval(`window.MJU.showTab('schedule')`);
    await sleep(900);
    await cdp.shot('08-schedule');
    console.log('cells', await cdp.eval(`document.querySelectorAll('#schedgrid .cell.has').length`));
  },
  async layers() {
    await cdp.eval(`window.MJU.showTab('layers')`);
    await sleep(700);
    await cdp.shot('09-layers');
    await cdp.eval(`window.MJU.showTab('layers')`);
    await cdp.eval(`window.MJU.set3D(false)`);
    await sleep(1200);
    await cdp.shot('10-2d');
    await cdp.eval(`window.MJU.theme('light')`);
    await sleep(900);
    await cdp.shot('11-light');
  },
  async all() {
    await this.basic();
    await this.route();
    await this.building();
    await this.schedule();
    await this.layers();
  },
  async mobile() {
    await cdp.send('Emulation.setDeviceMetricsOverride', { width: 390, height: 844, deviceScaleFactor: 2, mobile: true });
    await sleep(1200);
    await cdp.eval(`(function(){window.MJU.state().map.resize();return 1;})()`);
    await sleep(600);
    await cdp.shot('20-mobile-home');
    await cdp.eval(`window.MJU.navigateToRoom('3A302',[119.1672,26.0651])`);
    await sleep(2000);
    await cdp.shot('21-mobile-route');
    await cdp.eval(`window.MJU.showTab('schedule')`);
    await sleep(700);
    await cdp.shot('22-mobile-schedule');
  },
  async filter() {
    await cdp.eval(`document.querySelector('#cats .cat[data-cat="teach"]').click()`);
    await sleep(900);
    await cdp.shot('30-filter-teach');
    const n = await cdp.eval(`window.MJU.state().map.queryRenderedFeatures({layers:['l-buildings-3d']}).length`);
    console.log('rendered buildings after filter', n);
    await cdp.eval(`document.querySelector('#cats .cat[data-cat="all"]').click()`);
    await sleep(500);
  },
  async probe() {
    const expr = process.argv[4] || '1';
    const r = await cdp.eval(expr);
    console.log(JSON.stringify(r, null, 2));
    await sleep(300);
    await cdp.shot('probe');
  },
};

try {
  if (steps[scenario]) await steps[scenario].call(steps);
  else console.log('unknown scenario', scenario);
} catch (e) {
  console.error('scenario error', e.message);
  await cdp.shot('99-error');
}

ws.close();
chrome.kill();
process.exit(0);

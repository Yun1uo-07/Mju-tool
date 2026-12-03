// 地图课表算法回归：周次 / 星期 / 节次。
//
// 直接从 app.js 里切出函数源码在 node 里跑，避免「测的是复制品」。
// 用法：node tools/check_schedule_js.mjs
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const here = path.dirname(fileURLToPath(import.meta.url));
const appJs = path.join(here, '..', 'app', 'src', 'main', 'assets', 'web', 'assets', 'app.js');
const src = fs.readFileSync(appJs, 'utf8');

const start = src.indexOf('function parseCourseWeeks(');
const end = src.indexOf('function colorIndexForCourse(');
if (start < 0 || end < 0) throw new Error('schedule function block not found in app.js');

const factory = new Function(
  src.slice(start, end) +
    '; return { parseCourseWeeks, courseWeeksOf, isCourseActiveInWeek, normalizeDay, maxSectionOf, buildScheduleDayBlocks };'
);
const api = factory();

const setOf = (s) => [...s].sort((a, b) => a - b);
let failed = 0;

function eq(name, actual, expected) {
  const a = JSON.stringify(actual);
  const e = JSON.stringify(expected);
  if (a !== e) {
    console.error('FAIL', name, 'got', a, 'want', e);
    failed++;
  } else {
    console.log('ok  ', name, a);
  }
}

// 单双周只作用于本段（Kotlin Weeks.parse 已修过的同一个坑）
eq('单双只作用于本段',
  setOf(api.parseCourseWeeks('9-11周(单),12-14周,16-18周')),
  [9, 11, 12, 13, 14, 16, 17, 18]);
eq('双周段 + 全周段',
  setOf(api.parseCourseWeeks('2-12周(双),13-14周,16周')),
  [2, 4, 6, 8, 10, 12, 13, 14, 16]);
eq('全角顿号 / 波浪线',
  setOf(api.parseCourseWeeks('1－4、6～8')),
  [1, 2, 3, 4, 6, 7, 8]);

// App 下发的 activeWeeks 是唯一口径
eq('activeWeeks 优先',
  setOf(api.courseWeeksOf({ weeks: '1-16', activeWeeks: [3, 5] })),
  [3, 5]);
eq('activeWeeks 为空表示全周',
  api.isCourseActiveInWeek({ activeWeeks: [] }, 9),
  true);
eq('第 9 周不含 1-8 的课',
  api.isCourseActiveInWeek({ weeks: '1-8' }, 9),
  false);

// 星期归一与节次上限
eq('星期 0 折成周日', api.normalizeDay(0), 7);
eq('星期字符串', api.normalizeDay('3'), 3);
eq('节次上限跟数据走', api.maxSectionOf([{ startSection: 1, endSection: 14 }]), 14);
eq('默认 12 节', api.maxSectionOf([]), 12);
eq('周日课程能出块',
  api.buildScheduleDayBlocks([{ day: 0, startSection: 1, endSection: 2, name: 'x' }], 7, 12).length,
  1);
eq('14 节课不被截断',
  api.buildScheduleDayBlocks([{ day: 1, startSection: 13, endSection: 14, name: 'y' }], 1, 14).length,
  1);

if (failed > 0) {
  console.error(`\n${failed} 项不通过`);
  process.exit(1);
}
console.log('\n全部通过');

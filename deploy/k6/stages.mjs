#!/usr/bin/env node
// k6의 CSV 결과(--out csv=파일)를 동시 에이전트 수 구간으로 나눠, 구간마다 초당 요청과 호출별 p95, 실패 수를 표로 낸다.
// "몇 명부터 느려지는가"를 보는 데 쓴다. 쓰는 법: node deploy/k6/stages.mjs results/stress.csv

import fs from 'node:fs';
import readline from 'node:readline';

const file = process.argv[2];
if (!file) {
  console.error('쓰는 법: node stages.mjs <k6 CSV 파일>');
  process.exit(2);
}

const vusAt = new Map(); // 초 → 그 초의 VU 수
const samples = []; // [초, call, ms, 실패]
const lines = readline.createInterface({ input: fs.createReadStream(file) });
let head = null;
for await (const line of lines) {
  const cols = line.split(',');
  if (!head) {
    head = Object.fromEntries(cols.map((c, i) => [c, i]));
    continue;
  }
  const metric = cols[head.metric_name];
  const t = Number(cols[head.timestamp]);
  if (metric === 'vus') vusAt.set(t, Number(cols[head.metric_value]));
  else if (metric === 'http_req_duration') {
    const call = (cols[head.extra_tags].match(/call=([a-z_]+)/) || [])[1] || '?';
    const failed = cols[head.expected_response] !== 'true';
    samples.push([t, call, Number(cols[head.metric_value]), failed]);
  }
}

// 같은 VU 수로 머무른 구간만 센다(올라가는 중인 구간은 뺀다). VU 수를 가장 가까운 10 단위로 묶는다.
const bucketOf = (t) => {
  const v = vusAt.get(t);
  return v === undefined ? null : Math.round(v / 10) * 10;
};
const steady = new Map();
for (const [t] of vusAt) {
  const b = bucketOf(t);
  steady.set(b, (steady.get(b) || 0) + 1);
}
const groups = new Map();
for (const [t, call, ms, failed] of samples) {
  const b = bucketOf(t);
  if (b === null || b === 0 || steady.get(b) < 30) continue; // 30초 넘게 머문 수만
  if (!groups.has(b)) groups.set(b, { calls: new Map(), count: 0, failed: 0, seconds: new Set() });
  const g = groups.get(b);
  g.count += 1;
  g.seconds.add(t);
  if (failed) g.failed += 1;
  if (!g.calls.has(call)) g.calls.set(call, []);
  g.calls.get(call).push(ms);
}

const p = (arr, q) => {
  const s = [...arr].sort((a, b) => a - b);
  return s[Math.min(s.length - 1, Math.floor(q * s.length))];
};
const CALLS = ['brief', 'claim_area', 'claims_check', 'search_items', 'log_work'];
console.log(`| 동시 에이전트 | 초당 요청 | ${CALLS.map((c) => `${c} p95`).join(' | ')} | 실패 |`);
console.log(`| --- | --- | ${CALLS.map(() => '---').join(' | ')} | --- |`);
for (const b of [...groups.keys()].sort((a, c) => a - c)) {
  const g = groups.get(b);
  const cells = CALLS.map((c) => (g.calls.has(c) ? `${Math.round(p(g.calls.get(c), 0.95))}ms` : '-'));
  console.log(`| ${b} | ${(g.count / g.seconds.size).toFixed(0)} | ${cells.join(' | ')} | ${g.failed} |`);
}

import { readFileSync } from 'node:fs';

const REQUIRED = ['hooks', 'server', 'web'];
const RUNNING = new Set(['queued', 'in_progress', 'pending', 'waiting', 'requested']);

function fail(lines) {
  process.stderr.write(`\n멈췄다: CI가 통과하지 않았다.\n${lines.join('\n')}\n`);
  process.exit(1);
}

function newer(candidate, current) {
  const candidateStart = typeof candidate.started_at === 'string' ? candidate.started_at : '';
  const currentStart = typeof current.started_at === 'string' ? current.started_at : '';
  if (candidateStart !== currentStart) return candidateStart > currentStart;
  const candidateId = typeof candidate.id === 'number' ? candidate.id : 0;
  const currentId = typeof current.id === 'number' ? current.id : 0;
  return candidateId > currentId;
}

// deploy/ship.sh 는 검사 이름마다 읽은 응답을 배열로 묶어 보낸다. 응답 하나만 와도 받는다.
let bodies;
try {
  const input = JSON.parse(readFileSync(0, 'utf8'));
  bodies = Array.isArray(input) ? input : [input];
} catch {
  fail(['CI 응답을 읽지 못했다.']);
}

const body = { total_count: 0, check_runs: [] };
for (const part of bodies) {
  if (
    part === null ||
    typeof part !== 'object' ||
    Array.isArray(part) ||
    !Array.isArray(part.check_runs) ||
    typeof part.total_count !== 'number'
  ) {
    fail(['CI 응답을 읽지 못했다.']);
  }
  if (part.check_runs.length < part.total_count) {
    fail(['CI 목록이 잘려 판단을 멈춘다.']);
  }
  body.total_count += part.total_count;
  body.check_runs.push(...part.check_runs);
}

const latest = new Map();
for (const run of body.check_runs) {
  if (run === null || typeof run !== 'object' || typeof run.name !== 'string') continue;
  const current = latest.get(run.name);
  if (!current || newer(run, current)) latest.set(run.name, run);
}

const lines = [];
for (const name of REQUIRED) {
  const run = latest.get(name);
  if (!run) {
    lines.push(`${name}: 없음`);
    continue;
  }
  if (run.status === 'completed' && run.conclusion === 'success') continue;
  if (typeof run.status === 'string' && RUNNING.has(run.status)) {
    lines.push(`${name}: 진행 중`);
    continue;
  }
  lines.push(`${name}: 실패`);
}

if (lines.length > 0) fail(lines);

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

let body;
try {
  body = JSON.parse(readFileSync(0, 'utf8'));
} catch {
  fail(['CI 응답을 읽지 못했다.']);
}

if (
  body === null ||
  typeof body !== 'object' ||
  Array.isArray(body) ||
  !Array.isArray(body.check_runs) ||
  typeof body.total_count !== 'number'
) {
  fail(['CI 응답을 읽지 못했다.']);
}

if (body.check_runs.length < body.total_count) {
  fail(['CI 목록이 잘려 판단을 멈춘다.']);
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

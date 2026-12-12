#!/usr/bin/env node
// PR이 바꾼 줄 수를 세어 LIMIT을 넘으면 경고한다. 실패하지 않는다(처음 몇 주는 경고로만 쓴다).
// 사람이 PR에 big-pr 라벨을 붙이면 조용히 넘어간다.
// 쓰는 법: node scripts/pr-size.mjs <기준 커밋> (예: origin/main). 라벨은 PR_LABELS(쉼표로 나눔)로 받는다.
import { execFileSync } from 'node:child_process';
import fs from 'node:fs';
import { fileURLToPath } from 'node:url';

export const LIMIT = 400;

export const SKIP_LABEL = 'big-pr';

// 읽는 데 시간이 거의 들지 않는 파일. 시험, 마이그레이션, 잠금 파일, 해시 목록이다.
const IGNORED = [
  /(^|\/)src\/test\//,
  /\.test\.[cm]?[jt]sx?$/,
  /(^|\/)migrations\//,
  /(^|\/)package-lock\.json$/,
  /(^|\/)applied-migrations\.sha256$/,
];

export function ignored(file) {
  return IGNORED.some((re) => re.test(file));
}

/** git diff --numstat 결과에서 셀 줄 수와 뺀 파일을 돌려준다. 그림 같은 바이너리(- -)는 세지 않는다. */
export function count(numstat) {
  let lines = 0;
  const skipped = [];
  for (const row of numstat.split('\n')) {
    const [added, deleted, ...rest] = row.split('\t');
    const file = rest.join('\t');
    if (!file) continue;
    if (added === '-' || ignored(file)) {
      skipped.push(file);
      continue;
    }
    lines += Number(added) + Number(deleted);
  }
  return { lines, skipped };
}

/** 경고 문장. 넘지 않았거나 big-pr 라벨이 있으면 null. */
export function warning(lines, labels = []) {
  if (lines <= LIMIT || labels.includes(SKIP_LABEL)) return null;
  return `이 PR은 ${lines}줄을 바꿨다(시험, 마이그레이션, 잠금 파일 뺌). 기준은 ${LIMIT}줄이다. `
    + `한 가지 일만 담았는지 보고 나눌 수 있으면 나눈다. 나누지 않기로 했으면 사람이 ${SKIP_LABEL} 라벨을 붙인다.`;
}

function main() {
  const base = process.argv[2];
  if (!base) {
    console.error('기준 커밋이 필요하다. 예: node scripts/pr-size.mjs origin/main');
    process.exit(2);
  }
  const numstat = execFileSync('git', ['diff', '--numstat', `${base}...HEAD`], { encoding: 'utf8' });
  const labels = (process.env.PR_LABELS ?? '').split(',').map((s) => s.trim()).filter(Boolean);
  const { lines } = count(numstat);
  const message = warning(lines, labels);
  console.log(`바꾼 줄: ${lines} (기준 ${LIMIT})`);
  if (message) {
    console.log(`::warning title=PR 크기::${message}`);
    if (process.env.GITHUB_STEP_SUMMARY) fs.appendFileSync(process.env.GITHUB_STEP_SUMMARY, `${message}\n`);
  }
}

if (process.argv[1] === fileURLToPath(import.meta.url)) main();

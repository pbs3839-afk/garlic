#!/usr/bin/env node
// PR이 바꾼 파일을 보고 CI의 어느 잡(server, search, web, hooks)을 돌릴지 정한다.
// 어느 규칙에도 맞지 않는 파일이 하나라도 있으면 모두 돌린다. 모르는 파일 때문에 시험을 빠뜨리지 않으려는 것이다.
// main에 푸시할 때는 --all 로 모두 돌린다(배포의 deploy/ci-gate.mjs가 hooks, server, web 성공을 본다).
// 쓰는 법: node scripts/changed-areas.mjs <기준 커밋|--all> (예: origin/main). GITHUB_OUTPUT이 있으면 잡 이름=true|false를 적는다.
import { execFileSync } from 'node:child_process';
import fs from 'node:fs';
import { fileURLToPath } from 'node:url';

export const AREAS = ['server', 'search', 'web', 'hooks'];

// 위에서부터 맞는 규칙 하나만 쓴다. 빈 배열은 "시험이 읽지 않는 파일"이다.
// hooks 잡의 agent-rules 시험이 src/, migrations/, web/ 를 읽고, instruction-paths 시험이 AGENTS.md 와 docs/prompts/ 를 읽는다.
const RULES = [
  [/^\.github\//, AREAS],
  [/^(src|migrations|\.mvn)\/|^(pom\.xml|mvnw|mvnw\.cmd)$/, ['server', 'hooks']],
  [/^search\//, ['search']],
  [/^web\//, ['web', 'hooks']],
  [/^docs\/prompts\//, ['hooks']],
  [/^(plugin|\.claude|\.claude-plugin|\.cursor|\.codex|\.gemini|deploy|scripts)\/|^(AGENTS|CLAUDE|GEMINI)\.md$|^\.mcp\.json$/, ['hooks']],
  [/^docs\/|^(README\.md|LICENSE|\.editorconfig|\.gitattributes|\.gitignore)$/, []],
];

/** 파일 하나가 부르는 잡. 규칙에 없으면 null. */
export function areasOf(file) {
  for (const [pattern, areas] of RULES) {
    if (pattern.test(file)) return areas;
  }
  return null;
}

/** 바뀐 파일 목록에서 잡마다 돌릴지 정한다. */
export function decide(files) {
  const result = Object.fromEntries(AREAS.map((area) => [area, false]));
  for (const file of files) {
    const areas = areasOf(file);
    if (areas === null) return Object.fromEntries(AREAS.map((area) => [area, true]));
    for (const area of areas) result[area] = true;
  }
  return result;
}

function main() {
  const base = process.argv[2];
  if (!base) {
    console.error('기준 커밋이 필요하다. 예: node scripts/changed-areas.mjs origin/main');
    process.exit(2);
  }
  const files = base === '--all'
    ? []
    : execFileSync('git', ['diff', '--name-only', `${base}...HEAD`], { encoding: 'utf8' }).split('\n').filter(Boolean);
  const result = base === '--all' ? Object.fromEntries(AREAS.map((area) => [area, true])) : decide(files);
  if (base !== '--all') console.log(`바뀐 파일 ${files.length}개`);
  const lines = AREAS.map((area) => `${area}=${result[area]}`);
  console.log(lines.join('\n'));
  if (process.env.GITHUB_OUTPUT) fs.appendFileSync(process.env.GITHUB_OUTPUT, `${lines.join('\n')}\n`);
}

if (process.argv[1] === fileURLToPath(import.meta.url)) main();

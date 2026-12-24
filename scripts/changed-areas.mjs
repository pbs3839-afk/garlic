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
// deploy/ 는 서버 시험(ComposeLogsTest, ProxyRoutesTest)과 화면 시험(prerender)도 읽고, scripts/*.sql 은 서버 시험이 읽는다.
// LICENSE 는 플러그인 시험이 견준다. 다른 잡의 시험이 새로 읽는 파일이 생기면 여기에 더한다.
const RULES = [
  [/^\.github\//, AREAS],
  [/^(src|migrations|\.mvn)\/|^(pom\.xml|mvnw|mvnw\.cmd)$/, ['server', 'hooks']],
  [/^search\//, ['search']],
  [/^web\//, ['web', 'hooks']],
  [/^docs\/prompts\/|^LICENSE$/, ['hooks']],
  [/^deploy\//, ['server', 'web', 'hooks']],
  [/^scripts\/.*\.sql$/, ['server', 'hooks']],
  [/^(plugin|\.claude|\.claude-plugin|\.cursor|\.codex|\.gemini|scripts)\/|^(AGENTS|CLAUDE|GEMINI)\.md$|^\.mcp\.json$/, ['hooks']],
  [/^docs\/|^(README\.md|\.editorconfig|\.gitattributes|\.gitignore)$/, []],
];

/** 파일 하나가 부르는 잡. 규칙에 없으면 null. */
export function areasOf(file) {
  for (const [pattern, areas] of RULES) {
    if (pattern.test(file)) return areas;
  }
  return null;
}

/** 바뀐 파일 목록에서 잡마다 돌릴지 정한다. 지운 파일이 있으면 지침이 그 경로를 가리키는지 보려고 hooks도 돌린다. */
export function decide(files, deleted = false) {
  const result = Object.fromEntries(AREAS.map((area) => [area, area === 'hooks' && deleted]));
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
  // 파일을 옮기면 옛 자리(D)와 새 자리(A)를 모두 본다. 이름 바꾸기로 묶으면 옛 자리의 시험을 빠뜨린다.
  // -z 는 한글 파일 이름을 따옴표와 숫자로 바꾸지 않게 한다. 상태와 이름이 번갈아 나온다.
  const diff = base === '--all'
    ? []
    : execFileSync('git', ['diff', '-z', '--name-status', '--no-renames', `${base}...HEAD`], { encoding: 'utf8' }).split('\0').slice(0, -1);
  const files = diff.filter((_, index) => index % 2 === 1);
  const deleted = diff.some((status, index) => index % 2 === 0 && status === 'D');
  const result = base === '--all' ? Object.fromEntries(AREAS.map((area) => [area, true])) : decide(files, deleted);
  if (base !== '--all') console.log(`바뀐 파일 ${files.length}개`);
  const lines = AREAS.map((area) => `${area}=${result[area]}`);
  console.log(lines.join('\n'));
  if (process.env.GITHUB_OUTPUT) fs.appendFileSync(process.env.GITHUB_OUTPUT, `${lines.join('\n')}\n`);
}

if (process.argv[1] === fileURLToPath(import.meta.url)) main();

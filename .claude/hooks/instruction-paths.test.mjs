import assert from 'node:assert/strict';
import fs from 'node:fs';
import path from 'node:path';
import { test } from 'node:test';
import { fileURLToPath } from 'node:url';

const REPO = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '../..');

// 에이전트가 지침으로 읽는 글. 폴더는 아래의 .md를 모두 본다.
// docs/의 설계 문서(accounts.md, deploy.md 등)는 넣지 않는다. 서버 안의 경로, 다른 저장소(codex-rs, gemini-cli)의 경로,
// 아직 만들지 않은 파일을 일부러 적어서 이 검사로는 틀린 경로와 가려낼 수 없다. 옛 글(docs/archive/)도 넣지 않는다.
const ROOTS = [
  'AGENTS.md',
  'CLAUDE.md',
  'GEMINI.md',
  '.claude/skills',
  '.cursor/skills',
  'plugin/skills',
  'docs/prompts',
];

// 이 저장소가 아닌 곳의 경로라서 저장소에 없어도 되는 것. 파일마다 적는다.
// init-project 스킬은 팀의 다른 저장소에 파일을 만든다. 그 저장소의 경로와 GitHub 저장소 이름이다.
const ELSEWHERE = {
  'plugin/skills/init-project/SKILL.md': ['.claude/rules/garlic.md', '.claude/settings.local.json', 'pbs3839-afk/garlic'],
  'plugin/skills/init-project/templates/rules.md': ['.claude/agents'],
};

function markdownFiles(rel) {
  const abs = path.join(REPO, rel);
  if (!fs.existsSync(abs)) return [];
  if (fs.statSync(abs).isFile()) return abs.endsWith('.md') ? [rel] : [];
  return fs.readdirSync(abs).filter((name) => name !== 'node_modules').flatMap((name) => markdownFiles(path.join(rel, name)));
}

// 스킬이 돌 때 만드는 폴더. 저장소에는 없다.
const GENERATED = ['artifacts'];

/** 파일이 든 스킬 폴더(SKILL.md가 있는 가장 가까운 위 폴더). 스킬의 글은 스킬 폴더 기준으로 경로를 적는다. 없으면 null. */
function skillRoot(file) {
  for (let dir = path.dirname(file); dir !== '.' && dir !== path.dirname(dir); dir = path.dirname(dir)) {
    if (fs.existsSync(path.join(REPO, dir, 'SKILL.md'))) return path.join(REPO, dir);
  }
  return null;
}

function pathRefs(raw) {
  if (/[<>*[\]…]/.test(raw) || /https?:\/\//.test(raw) || raw.includes('~')) return [];
  const refs = [];
  for (const part of raw.split(/\s+/)) {
    let token = part.replace(/^['"(]+|['"),;:]+$/g, '');
    if (!token || token.startsWith('-') || token.includes('(') || token.includes(')')) continue;
    const hadSlash = token.includes('/');
    token = token.replace(/^\.\//, '').replace(/\/+$/, '');
    if (!token) continue;
    if (/^(?:feat|fix|chore|test)\/[^/]+$/.test(token) && !token.includes('.')) continue;
    const rooted = /^(?:AGENTS|CLAUDE|GEMINI|README)\.md$/.test(token);
    if (!hadSlash && !rooted) continue;
    if (!/^[\w.@-]+(?:\/[\w.@-]+)*$/.test(token)) continue;
    refs.push(token);
  }
  return refs;
}

export function missingInstructionPaths() {
  const missing = [];
  for (const file of ROOTS.flatMap(markdownFiles)) {
    const text = fs.readFileSync(path.join(REPO, file), 'utf8');
    const refs = [];
    for (const match of text.matchAll(/`([^`\n]+)`/g)) refs.push(...pathRefs(match[1].trim()));
    for (const line of text.split('\n')) {
      const imported = /^@(\S+)/.exec(line);
      if (imported) refs.push(...pathRefs(imported[1]));
    }
    const bases = [REPO, path.join(REPO, path.dirname(file)), skillRoot(file)].filter(Boolean);
    for (const ref of refs) {
      if (/^\.{3}/.test(ref) || (ELSEWHERE[file] ?? []).includes(ref) || GENERATED.some((dir) => ref === dir || ref.startsWith(`${dir}/`))) continue;
      if (!bases.some((base) => fs.existsSync(path.join(base, ref)))) missing.push(`${file}: ${ref}`);
    }
  }
  return missing;
}

test('지침 파일이 가리키는 경로는 저장소에 있다', () => {
  const files = ROOTS.flatMap(markdownFiles);
  assert.ok(files.includes('AGENTS.md'));
  for (const root of ROOTS) assert.ok(fs.existsSync(path.join(REPO, root)), `지침 뿌리 ${root}가 없다`);
  assert.ok(files.some((file) => file.startsWith('plugin/skills/')));
  assert.ok(files.some((file) => file.startsWith('.cursor/skills/')));
  assert.deepEqual(missingInstructionPaths(), []);
});

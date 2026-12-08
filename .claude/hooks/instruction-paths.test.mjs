import assert from 'node:assert/strict';
import fs from 'node:fs';
import path from 'node:path';
import { test } from 'node:test';
import { fileURLToPath } from 'node:url';

const REPO = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '../..');

const ROOTS = [
  'AGENTS.md',
  'CLAUDE.md',
  'GEMINI.md',
  '.claude/rules',
  '.claude/agents',
  '.claude/skills',
  'docs/prompts',
  'docs/GARLIC_CONTEXT.md',
];

function markdownFiles(rel) {
  const abs = path.join(REPO, rel);
  if (!fs.existsSync(abs)) return [];
  if (fs.statSync(abs).isFile()) return abs.endsWith('.md') ? [rel] : [];
  return fs.readdirSync(abs).flatMap((name) => markdownFiles(path.join(rel, name)));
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
    for (const ref of refs) {
      if (!fs.existsSync(path.join(REPO, ref))) missing.push(`${file}: ${ref}`);
    }
  }
  return missing;
}

test('지침 파일이 가리키는 경로는 저장소에 있다', () => {
  const files = ROOTS.flatMap(markdownFiles);
  assert.ok(files.includes('AGENTS.md'));
  assert.deepEqual(missingInstructionPaths(), []);
});

import assert from 'node:assert/strict';
import fs from 'node:fs';
import path from 'node:path';
import { test } from 'node:test';
import { fileURLToPath } from 'node:url';
import { AREAS, decide } from './changed-areas.mjs';

const REPO = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..');

function on(result) {
  return AREAS.filter((area) => result[area]);
}

test('서버 코드를 바꾸면 server와 hooks만 돈다', () => {
  assert.deepEqual(on(decide(['src/main/java/garlic/App.java', 'migrations/V0038__x.sql'])), ['server', 'hooks']);
});

test('화면만 바꾸면 web과 hooks만 돈다', () => {
  assert.deepEqual(on(decide(['web/src/App.tsx'])), ['web', 'hooks']);
});

test('검색 서버만 바꾸면 search만 돈다', () => {
  assert.deepEqual(on(decide(['search/app.py'])), ['search']);
});

test('플러그인과 훅만 바꾸면 hooks만 돈다', () => {
  assert.deepEqual(on(decide(['plugin/hooks/news.mjs', 'AGENTS.md', 'docs/prompts/agent.md'])), ['hooks']);
});

test('설계 문서만 바꾸면 아무 잡도 돌지 않는다', () => {
  assert.deepEqual(on(decide(['docs/deploy.md', 'README.md'])), []);
});

test('워크플로를 바꾸면 모두 돈다', () => {
  assert.deepEqual(on(decide(['.github/workflows/test.yml'])), AREAS);
});

test('규칙에 없는 파일이 하나라도 있으면 모두 돈다', () => {
  assert.deepEqual(on(decide(['docs/deploy.md', 'new-top-level.txt'])), AREAS);
});

test('저장소 맨 위의 파일과 폴더는 모두 규칙에 있다', () => {
  const unknown = fs.readdirSync(REPO)
    .filter((name) => name !== '.git')
    .filter((name) => {
      const file = fs.statSync(path.join(REPO, name)).isDirectory() ? `${name}/x` : name;
      return on(decide([file])).length === AREAS.length && !name.startsWith('.github');
    });
  assert.deepEqual(unknown, []);
});

test('changes 잡이 성공하지 않으면 나머지 잡은 건너뛰지 않고 모두 돈다', () => {
  const yml = fs.readFileSync(path.join(REPO, '.github/workflows/test.yml'), 'utf8');
  for (const area of AREAS) {
    const job = new RegExp(`^  ${area}:\\n((?: {4}.*\\n|\\n)+)`, 'm').exec(yml)?.[1] ?? '';
    assert.match(job, /^ {4}needs: changes$/m, area);
    // !cancelled() 같은 상태 함수가 없으면 GitHub은 needs가 실패한 잡을 조건과 관계없이 건너뛴다.
    const condition = `if: \${{ !cancelled() && (needs.changes.result != 'success' || needs.changes.outputs.${area} == 'true') }}`;
    assert.ok(job.split('\n').includes(`    ${condition}`), `${area}: ${condition}`);
  }
});

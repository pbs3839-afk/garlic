// web-typecheck.mjs 시험. node --test .claude/hooks/web-typecheck.test.mjs
import assert from 'node:assert/strict';
import { test } from 'node:test';
import { changedFile, isWebSource, report } from './web-typecheck.mjs';

const project = '/repo';

test('입력 JSON에서 고친 파일 경로를 꺼낸다', () => {
  assert.equal(changedFile(JSON.stringify({ tool_input: { file_path: '/repo/web/src/admin/App.tsx' } })), '/repo/web/src/admin/App.tsx');
});

test('경로가 없거나 JSON이 깨졌으면 null이다', () => {
  assert.equal(changedFile(JSON.stringify({ tool_input: {} })), null);
  assert.equal(changedFile('{깨진'), null);
});

test('web/ 아래 .ts와 .tsx만 검사한다', () => {
  assert.equal(isWebSource(project, '/repo/web/src/admin/App.tsx'), true);
  assert.equal(isWebSource(project, '/repo/web/src/common/api/api.ts'), true);
  assert.equal(isWebSource(project, '/repo/web/vite.config.ts'), true);
});

test('web/ 밖, 다른 확장자, node_modules는 검사하지 않는다', () => {
  assert.equal(isWebSource(project, '/repo/src/main/java/garlic/App.java'), false);
  assert.equal(isWebSource(project, '/repo/web/src/common/app.css'), false);
  assert.equal(isWebSource(project, '/repo/web/node_modules/x/index.d.ts'), false);
  assert.equal(isWebSource(project, '/repo/webapp/src/App.tsx'), false);
  assert.equal(isWebSource(project, '/other/web/src/admin/App.tsx'), false);
});

test('오류는 앞 40줄만 보이고 남은 줄 수를 적는다', () => {
  const text = report(Array.from({ length: 45 }, (_, i) => `줄 ${i + 1}`).join('\n'));
  assert.match(text, /줄 40\n/);
  assert.doesNotMatch(text, /줄 41\n/);
  assert.match(text, /5줄 더 있다/);
});

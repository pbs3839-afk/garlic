import assert from 'node:assert/strict';
import { test } from 'node:test';
import { mergeCommand, refusal } from './merge-guard.mjs';

const bash = (command) => JSON.stringify({ tool_input: { command } });
const run = (name, conclusion) => ({ __typename: 'CheckRun', name, status: 'COMPLETED', conclusion });
const HEAD = 'abc123def456';
const reviewed = (head, ok) => ({ body: `<!-- garlic-cross-review head=${head} ok=${ok} -->\n## 교차 리뷰` });
const green = {
  statusCheckRollup: [run('test', 'SUCCESS'), run('web', 'SKIPPED')],
  files: [{ path: 'src/main/java/garlic/task/TaskApi.java' }],
  headRefOid: HEAD,
  comments: [{ body: '좋아요' }, reviewed(HEAD, 2)],
};

test('gh pr merge와 main으로 넣는 명령만 잡는다', () => {
  assert.deepEqual(mergeCommand(bash('gh pr merge 74 --merge')), { target: '74' });
  assert.deepEqual(mergeCommand(bash('cd repo && gh pr merge --merge https://github.com/o/r/pull/9 --delete-branch')), { target: 'https://github.com/o/r/pull/9' });
  assert.deepEqual(mergeCommand(bash('gh pr merge --merge')), { target: null });
  assert.deepEqual(mergeCommand(bash('gh api -X PUT repos/o/r/pulls/9/merge')), { target: null, block: true });
  assert.deepEqual(mergeCommand(bash('gh api graphql -f query=\'mutation { mergePullRequest(input: {}) { id } }\'')), { target: null, block: true });
  assert.deepEqual(mergeCommand(bash('git push origin HEAD:main')), { target: null, block: true });
  assert.deepEqual(mergeCommand(bash('git push origin main')), { target: null, block: true });
  assert.deepEqual(mergeCommand(bash('git push origin refs/heads/main')), { target: null, block: true });
  assert.equal(mergeCommand(bash('gh pr view 74')), null);
  assert.equal(mergeCommand(bash('git merge main')), null);
  assert.equal(mergeCommand(bash('git push -u origin cursor/lean-agent-instructions-0f7f')), null);
  assert.equal(mergeCommand(bash('git commit -m "main 푸시" && git push -u origin cursor/foo')), null);
  assert.equal(mergeCommand('{깨진'), null);
});

test('CI와 교차 리뷰가 통과해도 에이전트의 머지를 막는다', () => {
  assert.match(refusal(green), /CI와 교차 리뷰는 통과했다/);
  assert.match(refusal(green), /사람이 머지한다/);
  assert.match(refusal(green), /gh pr merge를 하지 않는다/);
});

test('CI 결과가 없거나 도는 중이면 막는다', () => {
  assert.match(refusal({ statusCheckRollup: [], files: [] }), /CI 결과가 없다/);
  assert.match(refusal({ statusCheckRollup: [{ __typename: 'CheckRun', name: 'test', status: 'IN_PROGRESS' }], files: [] }), /도는 중/);
  assert.match(refusal({ statusCheckRollup: [{ __typename: 'StatusContext', context: 'ci', state: 'PENDING' }], files: [] }), /도는 중/);
});

test('실패한 검사가 있으면 그 이름과 함께 막는다', () => {
  assert.match(refusal({ statusCheckRollup: [run('test', 'FAILURE'), run('web', 'SUCCESS')], files: [] }), /CI가 실패했다\(test\)/);
  assert.match(refusal({ statusCheckRollup: [{ __typename: 'StatusContext', context: 'ci', state: 'ERROR' }], files: [] }), /CI가 실패했다\(ci\)/);
});

test('지금 커밋에 대한 교차 리뷰가 없거나 리뷰어가 모두 실패했으면 막는다', () => {
  assert.match(refusal({ ...green, comments: [] }), /교차 리뷰가 없다/);
  assert.match(refusal({ ...green, comments: [reviewed('0ld0ld', 2)] }), /abc123d.*교차 리뷰가 없다/);
  assert.match(refusal({ ...green, comments: [reviewed(HEAD, 0)] }), /교차 리뷰가 없다/);
  assert.match(refusal({ ...green, comments: [reviewed('0ld0ld', 2), reviewed(HEAD, 1)] }), /CI와 교차 리뷰는 통과했다/);
});

test('migrations/ 아래 파일이 든 PR은 CI가 통과해도 사람이 머지하게 막는다', () => {
  const pr = { ...green, files: [{ path: 'migrations/0031_tasks.sql' }, { path: 'src/App.java' }] };
  assert.match(refusal(pr), /사람이 머지한다/);
  assert.match(refusal(pr), /migrations\/0031_tasks\.sql/);
});

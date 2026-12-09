import assert from 'node:assert/strict';
import { test } from 'node:test';
import { mergeCommand, refusal, split } from './merge-guard.mjs';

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

// readGit 대신 쓴다. 지금 브랜치와 @{push}를 정해 두고, 어느 폴더에서 물었는지 남긴다.
const fakeGit = (branch, pushTo = null, asked = []) => (cwd, pre, env, ref) => {
  asked.push({ cwd, ref });
  return ref === 'HEAD' ? branch : pushTo;
};
const onFeature = { readGit: fakeGit('feature/x', 'origin/feature/x') };
const onMain = { readGit: fakeGit('main', 'origin/main') };
const BLOCK = { target: null, block: true };

test('gh pr merge와 main으로 넣는 명령만 잡는다', () => {
  assert.deepEqual(mergeCommand(bash('gh pr merge 74 --merge'), onFeature), { target: '74' });
  assert.deepEqual(mergeCommand(bash('cd repo && gh pr merge --merge https://github.com/o/r/pull/9 --delete-branch'), onFeature), { target: 'https://github.com/o/r/pull/9' });
  assert.deepEqual(mergeCommand(bash('gh pr merge --merge'), onFeature), { target: null });
  assert.deepEqual(mergeCommand(bash('gh api -X PUT repos/o/r/pulls/9/merge'), onFeature), BLOCK);
  assert.deepEqual(mergeCommand(bash('gh api graphql -f query=\'mutation { mergePullRequest(input: {}) { id } }\''), onFeature), BLOCK);
  assert.deepEqual(mergeCommand(bash('git push origin HEAD:main'), onFeature), BLOCK);
  assert.deepEqual(mergeCommand(bash('git push origin main'), onFeature), BLOCK);
  assert.deepEqual(mergeCommand(bash('git push origin refs/heads/main'), onFeature), BLOCK);
  assert.equal(mergeCommand(bash('gh pr view 74'), onFeature), null);
  assert.equal(mergeCommand(bash('git merge main'), onFeature), null);
  assert.equal(mergeCommand(bash('git push -u origin cursor/lean-agent-instructions-0f7f'), onFeature), null);
  assert.equal(mergeCommand(bash('git commit -m "main 푸시" && git push -u origin cursor/foo'), onFeature), null);
  assert.equal(mergeCommand('{깨진'), null);
});

test('gh의 전역 선택지와 선택지 순서로 머지를 숨기지 못한다', () => {
  assert.deepEqual(mergeCommand(bash('gh -R o/r pr merge 5'), onFeature), { target: '5', repo: 'o/r' });
  assert.deepEqual(mergeCommand(bash('gh --repo o/r pr merge 5'), onFeature), { target: '5', repo: 'o/r' });
  assert.deepEqual(mergeCommand(bash('gh --repo=o/r pr merge --squash 5'), onFeature), { target: '5', repo: 'o/r' });
  assert.deepEqual(mergeCommand(bash('gh pr -R o/r merge --auto --subject "제목 main" 5'), onFeature), { target: '5', repo: 'o/r' });
  assert.deepEqual(mergeCommand(bash('GH_REPO=o/r gh pr merge 5'), onFeature), { target: '5', repo: 'o/r' });
  assert.deepEqual(mergeCommand(bash('echo hi; gh pr merge 7 | cat'), onFeature), { target: '7' });
  assert.deepEqual(mergeCommand(bash('bash -c "gh pr merge 7"'), onFeature), { target: '7' });
  assert.deepEqual(mergeCommand(bash('echo $(gh pr merge 7)'), onFeature), { target: '7' });
  assert.deepEqual(mergeCommand(bash('gh api graphql -f query=\'mutation { enablePullRequestAutoMerge(input: {}) { clientMutationId } }\''), onFeature), BLOCK);
  assert.deepEqual(mergeCommand(bash('gh api --method PUT /repos/o/r/pulls/9/merge'), onFeature), BLOCK);
  assert.deepEqual(mergeCommand(bash('curl -X PUT https://api.github.com/repos/o/r/pulls/9/merge'), onFeature), BLOCK);
});

test('git 앞 선택지, 따옴표, refspec 꼴로 main 푸시를 숨기지 못한다', () => {
  for (const command of [
    'git -C . push origin main',
    'git -c push.default=current push origin main',
    'git --git-dir=.git push origin main',
    'git --no-pager push origin main',
    'git push origin +main',
    'git push origin :main',
    "git push origin 'main'",
    'git push origin "refs/heads/main"',
    'git push origin feature/x:main',
    'git push origin +HEAD:refs/heads/main',
    'git push --force origin main',
    'git push -o ci.skip origin main',
    'git push origin --delete main',
    'git push --all origin',
    'git push --mirror',
    "git push origin 'refs/heads/*:refs/heads/*'",
    'git push origin main 2>&1 | tail -1',
    'env GIT_TRACE=1 git push origin main',
    'sudo -u me git push origin main',
    'sh -c \'git push origin main\'',
    'git add . &&\n  git push origin main',
  ]) {
    assert.deepEqual(mergeCommand(bash(command), onFeature), BLOCK, command);
  }
});

test('main에 있을 때 대상을 생략한 git push를 막는다', () => {
  for (const command of ['git push', 'git push origin', 'git push -u origin HEAD', 'git push origin @', 'git push --force-with-lease']) {
    assert.deepEqual(mergeCommand(bash(command), onMain), BLOCK, command);
  }
  assert.deepEqual(mergeCommand(bash('git push'), { readGit: fakeGit('feature/x', 'origin/main') }), BLOCK);
  for (const command of ['git push', 'git push origin', 'git push -u origin HEAD', 'git push --force-with-lease=main:abc origin feature/x']) {
    assert.equal(mergeCommand(bash(command), onFeature), null, command);
  }
});

test('지금 브랜치는 -C 폴더와 앞선 cd, 훅 입력의 cwd에서 읽는다', () => {
  const asked = [];
  const readGit = fakeGit('feature/x', null, asked);
  mergeCommand(JSON.stringify({ cwd: '/work/repo', tool_input: { command: 'git -C sub push' } }), { readGit });
  mergeCommand(JSON.stringify({ cwd: '/work/repo', tool_input: { command: 'cd /other && git push' } }), { readGit });
  assert.deepEqual(asked.filter((call) => call.ref === 'HEAD').map((call) => call.cwd), ['/work/repo/sub', '/other']);
});

test('머지나 main 푸시가 아닌 명령은 그대로 둔다', () => {
  for (const command of [
    'gh pr view 5 --json state',
    'gh -R o/r pr view 5',
    'gh pr create --base main --title "main에 넣을 PR"',
    'gh pr checks 5',
    'gh api repos/o/r/pulls/9',
    'git push origin feature/main-fix',
    'git push origin main-fix',
    'git fetch origin main',
    'git pull origin main',
    'git checkout main',
    'git log origin/main..HEAD',
    'echo "git push origin main"',
    'git commit -m "gh pr merge 하지 않는다"',
  ]) {
    assert.equal(mergeCommand(bash(command), onFeature), null, command);
  }
});

test('here-document 본문은 명령으로 읽지 않는다', () => {
  for (const command of [
    "gh pr create --title 고침 --body \"$(cat <<'EOF'\n## 요약\n사람이 `gh pr merge`로 머지한다. it's (괄호\nEOF\n)\"",
    "gh pr create --body \"$(cat <<'EOF'\n`gh pr merge 3` 은 하지 않는다)\nEOF)\"",
    "git commit -F - <<'EOF'\ngit push origin main\nEOF",
    "cat > notes.md <<'EOF'\n머지는 gh pr merge 3 으로 사람이 한다\nEOF\ngit push -u origin feature",
    'cat <<-"EOF" > a.txt\n\tgit push origin main\n\tEOF',
    'cat <<EOF\n$HOME 에서 gh pr merge 3 을 하지 않는다\nEOF',
    'cat <<\\EOF\n`gh pr merge 3`\nEOF',
    'cat <<< "gh pr merge 3"',
  ]) {
    assert.equal(mergeCommand(bash(command), onFeature), null, command);
  }
});

test('here-document 뒤에 이어지는 명령과 펼쳐지는 본문은 검사한다', () => {
  for (const command of [
    "gh pr create --body \"$(cat <<'EOF'\nit's ) 괄호\nEOF\n)\" && git push origin main",
    "git commit -F - <<'EOF'\n메시지\nEOF\ngit push origin main",
    'cat <<EOF\n$(git push origin main)\nEOF',
    'cat <<EOF\n`git push origin main`\nEOF',
    "cat <<A <<'B'\none\nA\ntwo\nB\ngit push origin main",
  ]) {
    assert.deepEqual(mergeCommand(bash(command), onFeature), BLOCK, command);
  }
  assert.deepEqual(mergeCommand(bash("cat <<'EOF'\nx\nEOF\ngh pr merge 3"), onFeature), { target: '3' });
});

test('$( )의 닫는 괄호를 찾지 못하면 예전 정규식으로 보수적으로 본다', () => {
  assert.equal(split('echo "$(echo hi"').unbalanced, true);
  assert.deepEqual(mergeCommand(bash('echo "$(echo \' && git push origin main'), onFeature), BLOCK);
  assert.deepEqual(mergeCommand(bash('echo $(echo "x) && gh pr merge 5'), onFeature), { target: '5' });
  assert.equal(mergeCommand(bash('echo "$(echo hi"; git push -u origin feature'), onFeature), null);
});

test('timeout, nice 같은 감싸개 뒤에 머지와 main 푸시를 숨기지 못한다', () => {
  assert.deepEqual(mergeCommand(bash('timeout 60 gh pr merge 5'), onFeature), { target: '5' });
  assert.deepEqual(mergeCommand(bash('timeout -k 5 --signal KILL 60s gh pr merge 5'), onFeature), { target: '5' });
  for (const command of [
    'timeout 60 git push origin main',
    'stdbuf -oL git push origin main',
    'stdbuf -o L git push origin main',
    'command -p git push origin main',
    'nice -n 10 git push origin main',
    'nice -10 git push origin main',
    'nohup git push origin main',
    'ionice -c 2 -n 7 git push origin main',
    'ionice -c2 git push origin main',
    'flock /tmp/lock git push origin main',
    'flock -w 10 /tmp/lock git push origin main',
    "flock /tmp/lock -c 'git push origin main'",
    'timeout 60 nice -n 5 nohup git push origin main',
    "env -S 'git push origin main'",
    'xargs git push origin <<< main',
    'echo main | xargs git push origin',
    'echo main | xargs -I{} git push origin {}',
    'echo 5 | xargs gh pr merge',
    'echo 5 | xargs -n 1 timeout 9 gh pr merge',
  ]) {
    assert.deepEqual(mergeCommand(bash(command), onFeature), BLOCK, command);
  }
  for (const command of ['timeout 60 git push -u origin feature', 'nice -n 10 gh pr view 5', 'timeout 60 gh pr view 5', 'echo a | xargs git add', 'flock /tmp/lock git fetch origin main']) {
    assert.equal(mergeCommand(bash(command), onFeature), null, command);
  }
});

test('셸 명령을 따옴표와 연산자로 나눈다', () => {
  assert.deepEqual(split(`a 'b c' "d \\"e\\"" && f;g|h`).commands, [['a', 'b c', 'd "e"'], ['f'], ['g'], ['h']]);
  assert.deepEqual(split('git push origin main 2>&1 > log.txt').commands, [['git', 'push', 'origin', 'main']]);
  assert.deepEqual(split('echo `gh pr merge 1` $(git push)').nested, ['gh pr merge 1', 'git push']);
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

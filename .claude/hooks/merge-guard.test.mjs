import assert from 'node:assert/strict';
import { spawnSync } from 'node:child_process';
import { chmodSync, mkdtempSync, readFileSync, rmSync, writeFileSync } from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { test } from 'node:test';
import { fileURLToPath } from 'node:url';
import { MARKER as REVIEW_MARKER } from '../skills/cross-review/review.mjs';
import { MARKER, MAX_GIT_READS, apiChangesMain, mergeCommand, refusal, roughCheck, split } from './merge-guard.mjs';

const HOOK = fileURLToPath(new URL('./merge-guard.mjs', import.meta.url));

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

test('셸 명령을 돌리는 도구마다 이 훅을 건다', () => {
  const settings = JSON.parse(readFileSync(new URL('../settings.json', import.meta.url), 'utf8'));
  const group = settings.hooks.PreToolUse.find(({ hooks }) => hooks.some(({ command }) => command.includes('merge-guard.mjs')));
  for (const tool of ['Bash', 'PowerShell', 'Monitor']) assert.match(tool, new RegExp(`^(?:${group.matcher})$`));
});

test('윈도우의 .exe와 PowerShell 꼴로 머지와 main 푸시를 숨기지 못한다', () => {
  const powershell = (command) => JSON.stringify({ tool_name: 'PowerShell', tool_input: { command } });
  for (const input of [bash, powershell]) {
    assert.deepEqual(mergeCommand(input('gh.exe pr merge 5'), onFeature), { target: '5' });
    assert.deepEqual(mergeCommand(input('GIT.EXE push origin main'), onFeature), BLOCK);
    assert.deepEqual(mergeCommand(input('& "C:\\Program Files\\Git\\cmd\\git.exe" push origin main'), onFeature), BLOCK);
    assert.deepEqual(mergeCommand(input('bash.exe -c "git push origin main"'), onFeature), BLOCK);
    assert.deepEqual(mergeCommand(input('pwsh -NoProfile -Command "git push origin main"'), onFeature), BLOCK);
    assert.deepEqual(mergeCommand(input('cmd.exe /c gh pr merge 5'), onFeature), { target: '5' });
    assert.deepEqual(mergeCommand(input('curl.exe -X PUT https://api.github.com/repos/o/r/pulls/9/merge'), onFeature), BLOCK);
    assert.equal(mergeCommand(input('git.exe push -u origin claude/x'), onFeature), null);
    assert.equal(mergeCommand(input('digit.exe push origin main'), onFeature), null);
    assert.equal(mergeCommand(input('pwsh -Command "git push origin claude/x"'), onFeature), null);
  }
  assert.deepEqual(mergeCommand(powershell('C:\\Git\\cmd\\git.exe push origin main'), onFeature), BLOCK);
  assert.deepEqual(mergeCommand(powershell('git push `\r\n  origin main'), onFeature), BLOCK);
  assert.deepEqual(mergeCommand(powershell('git add .; if ($?) { git push origin main }'), onFeature), BLOCK);
  assert.deepEqual(mergeCommand(powershell('try { gh pr merge 5 } catch { }'), onFeature), { target: '5' });
  assert.equal(mergeCommand(powershell('git push -u origin `\n  claude/x'), onFeature), null);
  assert.equal(mergeCommand(powershell('Get-ChildItem C:\\src; git commit -m "gh pr merge를 막는다"'), onFeature), null);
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

test('교차 리뷰 표시는 review.mjs와 같다', () => {
  assert.equal(MARKER, REVIEW_MARKER);
});

test('분석이 예외로 죽으면 거친 검사로 본다', () => {
  const broken = { readGit: () => { throw new Error('git이 깨졌다'); } };
  assert.deepEqual(mergeCommand(bash('git push; git push origin main'), broken), BLOCK);
  assert.deepEqual(mergeCommand(bash('git push && gh pr merge 5'), broken), { target: '5' });
  assert.equal(mergeCommand(bash('git push -u origin HEAD'), broken), null);
});

// 가짜 gh를 PATH 앞에 두고 훅을 실제로 돌린다.
function runHook(command, ghOutput) {
  const dir = mkdtempSync(path.join(os.tmpdir(), 'merge-guard-'));
  try {
    writeFileSync(path.join(dir, 'gh'), `#!/bin/sh\ncat <<'JSON'\n${ghOutput}\nJSON\n`);
    chmodSync(path.join(dir, 'gh'), 0o755);
    return spawnSync(process.execPath, [HOOK], { input: bash(command), encoding: 'utf8', env: { ...process.env, PATH: `${dir}${path.delimiter}${process.env.PATH}` } });
  } finally {
    rmSync(dir, { recursive: true, force: true });
  }
}

test('gh pr view 출력이 JSON이 아니거나 모양이 달라도 머지를 막는다(종료 코드 2)', () => {
  assert.equal(runHook('gh pr merge 5', '이건 JSON이 아니다').status, 2);
  assert.equal(runHook('gh pr merge 5', '{"statusCheckRollup": 5}').status, 2);
  assert.equal(runHook('gh pr merge 5', 'null').status, 2);
  assert.equal(runHook('gh pr view 5', '이건 JSON이 아니다').status, 0);
  assert.equal(runHook('ls -la', '').status, 0);
});

test('표준 입력에서 명령을 읽는 셸에 main 푸시를 숨기지 못한다', () => {
  for (const command of [
    "bash <<'EOF'\ngit push origin main\nEOF",
    'sh <<EOF\necho hi\ngit push origin main\nEOF',
    "bash -s <<< 'git push origin main'",
    'bash -s -- <<<"gh pr merge 5"',
    "echo 'git push origin main' | bash",
    "printf 'git push origin main\\n' | sh -s",
    "cat <<EOF | sh\ngit push origin main\nEOF",
    "cat <<'EOF' | zsh\ngh pr merge 5\nEOF",
    "echo 'git push origin main' |& bash",
  ]) {
    assert.ok(mergeCommand(bash(command), onFeature), command);
  }
  for (const command of [
    "bash <<'EOF'\ngit push -u origin feature\nEOF",
    "echo 'git push -u origin feature' | bash",
    "cat <<'EOF' | tee a.md\ngit push origin main\nEOF",
    "echo 'git push origin main' || bash",
    'bash -c "echo hi" <<< "git push origin main"',
  ]) {
    assert.equal(mergeCommand(bash(command), onFeature), null, command);
  }
});

test('GitHub API로 main을 바꾸는 요청을 막는다', () => {
  for (const command of [
    'gh api repos/o/r/merges -f base=main -f head=feature',
    'gh api repos/o/r/merges -F base=main -F head=feature',
    'gh api --method POST repos/o/r/merges --input body.json',
    'gh api -X PATCH repos/o/r/git/refs/heads/main -f sha=abc',
    'gh api -XPATCH /repos/o/r/git/refs/heads/main -f sha=abc -F force=true',
    'gh api -X DELETE repos/o/r/git/refs/heads/main',
    'gh api repos/o/r/git/refs -f ref=refs/heads/main -f sha=abc',
    'gh api -X PUT repos/o/r/contents/README.md -f message=m -f content=eA==',
    'gh api -X PUT repos/o/r/contents/README.md -f message=m -f content=eA== -f branch=main',
    'gh api -X DELETE repos/o/r/contents/a.txt -f message=m -f sha=abc',
    'gh api -X POST repos/o/r/branches/main/rename -f new_name=old',
    'gh api graphql -f query=\'mutation { mergeBranch(input: {}) { clientMutationId } }\'',
    'gh api graphql -f query=\'mutation { updateRef(input: {}) { clientMutationId } }\'',
    'gh api graphql -f query=\'mutation { updateRefs(input: {}) { clientMutationId } }\'',
    'gh api graphql -f query=\'mutation { createCommitOnBranch(input: {}) { commit { oid } } }\'',
    'curl -X POST https://api.github.com/repos/o/r/merges -d \'{"base":"main","head":"x"}\'',
    'curl https://api.github.com/repos/o/r/merges -d @body.json',
    'curl -XPATCH https://api.github.com/repos/o/r/git/refs/heads/main -d \'{"sha":"abc"}\'',
    'curl -X PUT https://api.github.com/repos/o/r/contents/a.md --data \'{"message":"m","content":"eA=="}\'',
    'curl -H "Authorization: x" https://api.github.com/graphql -d \'{"query":"mutation { mergeBranch(input: {}) { clientMutationId } }"}\'',
    'http PATCH https://api.github.com/repos/o/r/git/refs/heads/main sha=abc',
    'wget --method=PUT https://api.github.com/repos/o/r/pulls/9/merge',
  ]) {
    assert.deepEqual(mergeCommand(bash(command), onFeature), BLOCK, command);
  }
  for (const command of [
    'gh api repos/o/r/pulls/1/merge',
    'gh api repos/o/r/pulls/1/merge --jq .merged',
    'gh api repos/o/r/git/refs/heads/main',
    'gh api repos/o/r/contents/README.md',
    'gh api repos/o/r/contents/README.md?ref=main',
    'gh api -X PUT repos/o/r/contents/a.md -f message=m -f content=eA== -f branch=feature/x',
    'gh api repos/o/r/merges -f base=feature -f head=main',
    'gh api repos/o/r/git/refs -f ref=refs/heads/feature -f sha=abc',
    'gh api graphql -f query=\'query { repository(owner: "o", name: "r") { id } }\'',
    'curl https://api.github.com/repos/o/r/pulls/1/merge',
    'curl -s https://api.github.com/repos/o/r/branches/main',
    'curl -X PUT https://api.github.com/repos/o/r/contents/a.md -d \'{"message":"m","content":"eA==","branch":"feature"}\'',
  ]) {
    assert.equal(mergeCommand(bash(command), onFeature), null, command);
  }
  assert.equal(apiChangesMain('https://api.github.com/repos/o/r/pulls/1/merge', 'GET'), false);
  assert.equal(apiChangesMain('/repos/o/r/pulls/1/merge?x=1', 'PUT'), true);
});

test('너무 깊거나 너무 긴 명령도 거친 검사로 본다', () => {
  const deep = (inner) => 'echo $(echo $(echo $(echo $(echo $(echo $(' + inner + '))))))';
  assert.deepEqual(mergeCommand(bash(deep('git push origin main')), onFeature), BLOCK);
  assert.deepEqual(mergeCommand(bash(deep('gh pr merge 5')), onFeature), { target: '5' });
  assert.equal(mergeCommand(bash(deep('git push -u origin feature')), onFeature), null);
  const pad = 'echo ' + 'a '.repeat(300_000);
  let started = Date.now();
  assert.deepEqual(mergeCommand(bash(`${pad}; git push origin main`), onFeature), BLOCK);
  assert.equal(mergeCommand(bash(`${pad}; git push -u origin feature`), onFeature), null);
  // 예전 정규식은 이런 꼴에서 길이의 제곱으로 느려져 600KB에 100초가 걸렸다.
  assert.equal(roughCheck('gh ' + 'x '.repeat(300_000)), null);
  assert.equal(roughCheck('git ' + 'push '.repeat(120_000)), null);
  assert.equal(roughCheck('curl ' + 'a'.repeat(600_000)), null);
  // 한도(100KB) 아래에서도 파이프, 괄호, 변수 대입이 많다고 느려지지 않는다.
  assert.equal(mergeCommand(bash('echo a | bash '.repeat(7_000)), onFeature), null);
  assert.equal(mergeCommand(bash('('.repeat(99_000)), onFeature), null);
  assert.equal(mergeCommand(bash(Array.from({ length: 6_000 }, (_, k) => `A${k}=1;`).join('') + '$(x)'.repeat(5_000)), onFeature), null);
  assert.ok(Date.now() - started < 5_000, `${Date.now() - started}ms`);
});

test('펼쳐야 아는 push 대상과 명령 이름은 보수적으로 막는다', () => {
  for (const command of [
    "git push origin $'main'",
    "git push origin $'\\x6dain'",
    "git push origin $'ma\\151n'",
    'git push origin "${B:-main}"',
    'git push origin {main,x}',
    'for b in main; do git push origin $b; done',
    'git push origin HEAD:$TARGET',
    'git push origin `echo main`',
    'B=main; git push origin "$B"',
    'export B=main && git push origin ${B}',
    '$(echo git) push origin main',
    '"$GIT" push origin main',
    '`which gh` pr merge 5',
    'doas git push origin main',
    'doas -u me git push origin main',
    'watch -n 5 git push origin main',
    'watch -n5 "git push origin main"',
    'script -qc "git push origin main" /dev/null',
    "script -q -c 'gh pr merge 5' /dev/null",
    "su -c 'git push origin main'",
    "su me -c 'git push origin main'",
    'function f { git push origin main; }',
    'function f() { git push origin main; }',
    '(( x << 2 ))\ngit push origin main',
    'echo $(( 1 << 2 ))\ngit push origin main',
    '(( $(git push origin main) ))',
  ]) {
    assert.ok(mergeCommand(bash(command), onFeature), command);
  }
  for (const command of [
    'git push origin HEAD:',
    'git push origin @:',
    'git push origin "$(git branch --show-current)"',
    'B=$(git rev-parse --abbrev-ref HEAD); git push -u origin "$B"',
  ]) {
    assert.deepEqual(mergeCommand(bash(command), onMain), BLOCK, command);
    assert.equal(mergeCommand(bash(command), onFeature), null, command);
  }
  for (const command of [
    'B=feature; git push -u origin "$B"',
    'git push -u origin "$(git branch --show-current)"',
    '(( x <<= 1 )); git push -u origin feature',
    'x=$((1 << 2)); echo $x',
    '"$EDITOR" notes.md',
    'git push "$REMOTE" feature',
  ]) {
    assert.equal(mergeCommand(bash(command), onFeature), null, command);
  }
  assert.deepEqual(split("echo $'a\\tb' $\"c\"").commands, [['echo', 'a\tb', 'c']]);
  assert.deepEqual(split('(( x <<= 1 ))\ngit push origin main').commands.at(-1), ['git', 'push', 'origin', 'main']);
});

test('PR 글, 커밋 메시지, 비슷한 이름은 막지 않는다', () => {
  for (const command of [
    'gh pr create --base main --title "main에 넣는다" --body "머지는 사람이 gh pr merge로 한다. git push origin main 금지"',
    "gh pr create --body \"$(cat <<'EOF'\n사람이 gh pr merge 5 를 한다\ngit push origin main 은 하지 않는다\nEOF\n)\"",
    "git commit -m 'git push origin main 막기'",
    "git commit -F - <<'EOF'\ngh pr merge 하지 않는다\nEOF",
    'git push origin feature-main',
    'git push -u origin maintenance',
    'git push -u origin feature',
    'git log main..HEAD',
    'git diff origin/main',
    'gh pr view --json mergeable',
    'gh pr view 5 --json mergeable,mergeStateStatus',
    'gh pr create --base main',
    'cat <<< "git push origin main"',
  ]) {
    assert.equal(mergeCommand(bash(command), onFeature), null, command);
  }
});

// 로컬 브랜치와 @{push}를 정해 둔 가짜 git. branches에 없는 이름은 로컬 브랜치가 아니다(파일 이름일 수 있다).
const repoGit = (head, branches) => (cwd, pre, env, ref) => {
  if (ref === 'HEAD') return head;
  if (ref.startsWith('refs/heads/')) return Object.hasOwn(branches, ref.slice(11)) ? ref.slice(11) : null;
  const name = ref === '@{push}' ? head : ref.replace(/@\{push\}$/, '');
  return branches[name] ?? null;
};
const inRepo = { readGit: repoGit('feature/x', { 'feature/x': 'origin/feature/x', feat: 'origin/feat', main: 'origin/main', fresh: null }) };

test('같은 줄에서 앞서 main으로 옮긴 뒤 대상을 생략한 push를 막는다', () => {
  for (const command of [
    'git checkout main && git push',
    'git checkout main && git merge feat && git push origin HEAD',
    'git switch main; git push -u origin HEAD',
    'git checkout -B main && git push',
    'git switch -c main && git push origin @',
    'git checkout -t origin/main && git push',
    'B=main; git checkout "$B" && git push',
    'git branch -M main && git push -u origin HEAD',
    'git -C . checkout main && git push',
    'bash -c "git checkout main" && git push',
    'git checkout main\ngit push',
  ]) {
    assert.deepEqual(mergeCommand(bash(command), inRepo), BLOCK, command);
  }
  // 어느 브랜치로 옮겼는지 모르면 대상을 생략한 push와 HEAD push를 막는다.
  for (const command of ['git checkout - && git push', 'git checkout $B && git push origin HEAD', 'git switch --detach x && git push', 'git checkout @{-1} && git push origin @', 'git symbolic-ref HEAD refs/heads/main && git push']) {
    const found = mergeCommand(bash(command), inRepo);
    assert.equal(found?.block, true, command);
    assert.match(found.hint, /git push -u origin/, command);
  }
  for (const command of [
    'git checkout feat && git push',
    'git switch feat && git push origin HEAD',
    'git checkout main && git pull && git checkout feat && git push',
    'git checkout -b claude/new && git push -u origin claude/new',
    'git checkout -b claude/new && git push -u origin HEAD',
    'git checkout -- README.md && git push',
    'git checkout main -- a.txt && git push',
    'git checkout README.md && git push',
    'git checkout - && git push -u origin feature/x',
    'git checkout main && git pull',
  ]) {
    assert.equal(mergeCommand(bash(command), inRepo), null, command);
  }
});

test('push 설정을 바꾸고 대상을 생략한 push와 @{push}를 읽지 못한 push를 막는다', () => {
  for (const command of [
    'git config push.default upstream && git push',
    'git config --local branch.feature/x.merge refs/heads/main; git push origin',
    'git branch -u origin/main && git push',
    'git -c remote.origin.push=HEAD:main push',
    'git -c push.default=upstream push origin',
    'git --config-env=remote.origin.push=X push',
    'GIT_CONFIG_COUNT=1 GIT_CONFIG_KEY_0=push.default GIT_CONFIG_VALUE_0=upstream git push',
    'git config remote.origin.push refs/heads/*:refs/heads/main && git push origin feature/x',
    'git -c remote.origin.push=refs/heads/feature/x:refs/heads/main push origin feature/x',
  ]) {
    assert.equal(mergeCommand(bash(command), inRepo)?.block, true, command);
  }
  // 처음 올리는 브랜치는 @{push}가 없다. 막되 -u로 대상을 적으라고 알린다.
  const fresh = mergeCommand(bash('git checkout -b fresh && git push'), inRepo);
  assert.equal(fresh.block, true);
  assert.match(fresh.hint, /git push -u origin fresh/);
  assert.match(mergeCommand(bash('git push'), { readGit: repoGit('fresh', { fresh: null }) }).hint, /git push -u origin fresh/);
  for (const command of [
    'git push',
    'git push origin',
    'git config user.name x && git push',
    'git config --get remote.origin.url && git push',
    'git -c push.default=current push -u origin feature/x',
    'git config push.default current && git push -u origin feature/x',
  ]) {
    assert.equal(mergeCommand(bash(command), inRepo), null, command);
  }
});

test('git에게 묻는 질문은 한 번씩만, 한도까지만 묻는다', () => {
  let asked = 0;
  const readGit = (cwd, pre, env, ref) => {
    asked++;
    return ref === 'HEAD' ? 'feature/x' : 'origin/feature/x';
  };
  assert.equal(mergeCommand(bash('git push; '.repeat(500)), { readGit }), null);
  assert.equal(asked, 2);
  asked = 0;
  const found = mergeCommand(bash(Array.from({ length: 100 }, (_, k) => `git checkout -b b${k} && git push;`).join(' ')), { readGit });
  assert.equal(found?.block, true);
  assert.ok(asked <= MAX_GIT_READS, `${asked}`);
});

test('PR 번호를 변수나 명령 치환으로 쓴 머지 API를 막는다', () => {
  for (const command of [
    'gh api -X PUT "repos/o/r/pulls/$N/merge"',
    'N=21; gh api -X PUT repos/o/r/pulls/$N/merge',
    'gh api -X PUT repos/o/r/pulls/$(gh pr view --json number -q .number)/merge',
    'gh api --method=PUT repos/{owner}/{repo}/pulls/${PR}/merge',
    'curl -X PUT https://api.github.com/repos/o/r/pulls/$PR/merge',
    'curl -X PUT "https://api.github.com/repos/o/r/pulls/$(gh pr view --json number -q .number)/merge"',
  ]) {
    assert.deepEqual(mergeCommand(bash(command), onFeature), BLOCK, command);
  }
  assert.equal(mergeCommand(bash('gh api repos/o/r/pulls/$N/merge'), onFeature), null);
  assert.deepEqual(roughCheck('gh api -X PUT repos/o/r/pulls/$N/merge'), BLOCK);
  assert.equal(apiChangesMain('repos/o/r/pulls/$N/merge', 'PUT'), true);
});

test('curl과 gh api의 붙여 쓴 짧은 선택지에서 요청 방식과 본문을 읽는다', () => {
  for (const command of [
    'curl -sX PUT https://api.github.com/repos/o/r/pulls/9/merge',
    'curl -sXPUT https://api.github.com/repos/o/r/pulls/9/merge',
    'curl -fsSLX PATCH https://api.github.com/repos/o/r/git/refs/heads/main',
    'curl -sd \'{"base":"main","head":"x"}\' https://api.github.com/repos/o/r/merges',
    'curl -sLd@body.json https://api.github.com/repos/o/r/merges',
    'curl --request=PUT https://api.github.com/repos/o/r/pulls/9/merge',
    'gh api -iXPUT repos/o/r/pulls/9/merge',
    'gh api -iX PUT repos/o/r/pulls/9/merge',
  ]) {
    assert.deepEqual(mergeCommand(bash(command), onFeature), BLOCK, command);
  }
  for (const command of [
    'curl -sL https://api.github.com/repos/o/r/pulls/9/merge',
    'curl -sH "Accept: x" https://api.github.com/repos/o/r/pulls/9/merge',
    'curl -sd \'{"base":"feature","head":"main"}\' https://api.github.com/repos/o/r/merges',
    'curl -so out.json https://api.github.com/repos/o/r/git/refs/heads/main',
  ]) {
    assert.equal(mergeCommand(bash(command), onFeature), null, command);
  }
});

test('파일이나 변수에서 읽는 GraphQL 질의를 막고, 다른 주소의 글은 막지 않는다', () => {
  for (const command of [
    'gh api graphql -F query=@merge.graphql',
    'gh api graphql -F query=@-',
    'gh api graphql --input q.json',
    "Q='mutation{mergePullRequest(input:{}){clientMutationId}}'; gh api graphql -f query=\"$Q\"",
    'gh api graphql -f query="$Q"',
    'gh api graphql -f query="$(cat q.graphql)"',
    'gh api https://api.github.com/graphql -f query=\'mutation { mergeBranch(input: {}) { clientMutationId } }\'',
    'curl https://api.github.com/graphql -d @q.json',
    'curl -s https://api.github.com/graphql -d "{\\"query\\":\\"$Q\\"}"',
  ]) {
    assert.deepEqual(mergeCommand(bash(command), onFeature), BLOCK, command);
  }
  for (const command of [
    "gh api repos/o/r/issues/5/comments -f body='enablePullRequestAutoMerge 금지'",
    "gh api repos/o/r/issues/5/comments -f body='mergePullRequest를 쓰지 않는다'",
    'gh api graphql -f query=\'query($o: String!) { repository(owner: $o, name: "r") { id } }\' -f o=x',
    'Q=\'query { viewer { login } }\'; gh api graphql -f query="$Q"',
    'curl -s https://api.github.com/graphql -d \'{"query":"query { viewer { login } }"}\'',
    'curl -s -X POST https://api.github.com/repos/o/r/issues/1/comments -d \'{"body":"mergePullRequest 금지"}\'',
    'gh api repos/o/r/pulls -f base=main -f head=x -f title=t',
    'gh api -X PATCH repos/o/r/pulls/5 -f body="main에 머지하지 않는다"',
  ]) {
    assert.equal(mergeCommand(bash(command), onFeature), null, command);
  }
});

test('env -C, --chdir, sudo -D로 옮긴 폴더에서 브랜치를 읽는다', () => {
  const asked = [];
  const readGit = fakeGit('feature/x', 'origin/feature/x', asked);
  for (const command of ['env -C /main-repo git push', 'env --chdir=/main-repo git push', 'sudo -D /main-repo git push', 'env -C sub bash -c "git push"']) {
    mergeCommand(JSON.stringify({ cwd: '/work', tool_input: { command } }), { readGit });
  }
  assert.deepEqual(asked.filter((call) => call.ref === 'HEAD').map((call) => call.cwd), ['/main-repo', '/main-repo', '/main-repo', '/work/sub']);
  const onlyMain = (cwd, pre, env, ref) => (cwd === '/main-repo' ? (ref === 'HEAD' ? 'main' : 'origin/main') : ref === 'HEAD' ? 'feature/x' : 'origin/feature/x');
  assert.deepEqual(mergeCommand(JSON.stringify({ cwd: '/work', tool_input: { command: 'env -C /main-repo git push' } }), { readGit: onlyMain }), BLOCK);
  assert.equal(mergeCommand(JSON.stringify({ cwd: '/work', tool_input: { command: 'env -C /main-repo ls && git push' } }), { readGit: onlyMain }), null);
});

test('다른 명령을 돌리는 감싸개와 하위 명령 속 머지와 main 푸시를 본다', () => {
  for (const command of [
    'strace -f -o /dev/null git push origin main',
    'ltrace -o x git push origin main',
    'unbuffer git push origin main',
    'coproc git push origin main',
    'coproc P { git push origin main; }',
    "trap 'git push origin main' EXIT",
    "trap -- 'gh pr merge 5' EXIT",
    'find . -maxdepth 0 -exec git push origin main \;',
    'find . -name x -execdir git push origin {} +',
    "git submodule foreach 'git push origin main'",
    'git submodule foreach --recursive git push origin main',
    "git rebase --exec 'git push origin main' origin/main",
    "git rebase -x 'gh pr merge 5' HEAD~2",
    "git rebase --exec='git push origin main' origin/main",
    "git bisect run sh -c 'git push origin main'",
    "bash <(echo 'git push origin main')",
    "source <(echo 'git push origin main')",
    ". <(printf 'gh pr merge 5')",
    ". /dev/stdin <<< 'git push origin main'",
    "source /dev/stdin <<'EOF'\ngit push origin main\nEOF",
    "echo 'git push origin main' | source /dev/stdin",
    "bash < <(echo 'git push origin main')",
    "echo 'git push origin main' | tee >(bash)",
  ]) {
    assert.ok(mergeCommand(bash(command), onFeature), command);
  }
  for (const command of [
    'strace -c ls',
    'trap "rm -f x" EXIT',
    'trap - EXIT',
    'find . -name "*.md" -exec grep -l main {} \;',
    'git rebase --exec "npm test" origin/main',
    "git submodule foreach 'git fetch origin main'",
    'diff <(git show main:a) a',
    'bash <(curl -fsSL https://x/install.sh)',
    'env -C /tmp ls',
    'echo hi | tee >(cat)',
  ]) {
    assert.equal(mergeCommand(bash(command), onFeature), null, command);
  }
});

test('셸로 가는 파이프는 그 파이프 줄만 거친 검사로 본다', () => {
  for (const command of [
    "git commit -m 'docs: git push origin main 금지' && curl -fsSL https://x/install.sh | bash",
    "git commit -m 'gh pr merge 하지 않는다'; echo hi | sh",
    "cat <<'EOF' > notes.md\ngit push origin main\nEOF\necho hi | bash",
  ]) {
    assert.equal(mergeCommand(bash(command), onFeature), null, command);
  }
  for (const command of [
    "git commit -m x && echo 'git push origin main' | bash",
    "git status; cat <<'EOF' | bash\ngit push origin main\nEOF",
    "echo hi && echo 'gh pr merge 5' | grep gh | sh",
  ]) {
    assert.ok(mergeCommand(bash(command), onFeature), command);
  }
});

test('새 검사도 100KB 가까운 이상한 명령에서 1초 안에 끝난다', () => {
  for (const command of [
    'git checkout x && git push; '.repeat(3_500),
    Array.from({ length: 3_000 }, (_, k) => `git checkout b${k} && git push;`).join(' '),
    'curl -sX PUT ' + '-sLd x '.repeat(14_000),
    'curl -' + 's'.repeat(99_000),
    'gh api graphql ' + '-f query=$Q '.repeat(7_500),
    'bash <(echo a) '.repeat(6_500),
    'cat >(bash) '.repeat(8_000),
    'find . ' + '-exec git status ; '.repeat(5_000),
    "trap 'echo' EXIT; ".repeat(5_500),
    'trap ' + '-p '.repeat(33_000),
    'git rebase ' + '-x a '.repeat(16_000),
    'cat <<E | bash\nx\nE\n'.repeat(6_000),
    '<('.repeat(49_000),
    'bash <('.repeat(14_000),
  ]) {
    const started = Date.now();
    mergeCommand(bash(command.slice(0, 99_900)), inRepo);
    assert.ok(Date.now() - started < 1_000, `${command.slice(0, 20)}: ${Date.now() - started}ms`);
  }
});

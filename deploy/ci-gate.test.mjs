import assert from 'node:assert/strict';
import { spawnSync } from 'node:child_process';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { test } from 'node:test';

const dir = path.dirname(fileURLToPath(import.meta.url));
const GATE = path.join(dir, 'ci-gate.mjs');
const SHIP = path.join(dir, 'ship.sh');
const REPO = path.resolve(dir, '..');
const SHA = 'aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa';
const OTHER = 'bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb';

function runGate(body) {
  return spawnSync(process.execPath, [GATE], {
    input: typeof body === 'string' ? body : JSON.stringify(body),
    encoding: 'utf8',
  });
}

function refusal(lines) {
  return `\n멈췄다: CI가 통과하지 않았다.\n${lines.join('\n')}\n`;
}

function runOf(name, fields = {}) {
  return {
    id: Object.hasOwn(fields, 'id') ? fields.id : 1,
    name,
    status: Object.hasOwn(fields, 'status') ? fields.status : 'completed',
    conclusion: Object.hasOwn(fields, 'conclusion') ? fields.conclusion : 'success',
    started_at: Object.hasOwn(fields, 'started_at') ? fields.started_at : '2026-12-01T00:00:00Z',
  };
}

function checks(runs) {
  return { total_count: runs.length, check_runs: runs };
}

function passed() {
  return checks(['hooks', 'server', 'web'].map((name, index) => runOf(name, { id: index + 1 })));
}

function assertRefusal(body, lines) {
  const result = runGate(body);
  assert.equal(result.status, 1);
  assert.equal(result.stdout, '');
  assert.equal(result.stderr, refusal(lines));
}

test('hooks, server, web 가 모두 성공이면 통과한다', () => {
  const result = runGate(passed());
  assert.equal(result.status, 0);
  assert.equal(result.stdout, '');
  assert.equal(result.stderr, '');
});

test('실패한 검사만 실패로 알린다', () => {
  const body = passed();
  body.check_runs[0] = runOf('hooks', { conclusion: 'failure' });
  assertRefusal(body, ['hooks: 실패']);
});

test('끝나지 않은 검사는 진행 중이다', () => {
  for (const status of ['queued', 'in_progress', 'pending', 'waiting', 'requested']) {
    const body = passed();
    body.check_runs[1] = runOf('server', { status, conclusion: null });
    assertRefusal(body, ['server: 진행 중']);
  }
});

test('목록에 없는 검사는 없음이다', () => {
  const body = passed();
  body.check_runs = body.check_runs.filter((run) => run.name !== 'web');
  body.total_count = body.check_runs.length;
  assertRefusal(body, ['web: 없음']);
});

test('실패, 진행 중, 없음을 검사 이름 순서로 같이 알린다', () => {
  assertRefusal(
    checks([
      runOf('hooks', { conclusion: 'failure' }),
      runOf('server', { status: 'in_progress', conclusion: null }),
    ]),
    ['hooks: 실패', 'server: 진행 중', 'web: 없음'],
  );
});

test('같은 이름의 검사 여러 개 중 나중에 시작한 것을 본다', () => {
  const older = runOf('hooks', { id: 1, conclusion: 'failure', started_at: '2026-12-01T00:00:00Z' });
  const newer = runOf('hooks', { id: 2, conclusion: 'success', started_at: '2026-12-01T01:00:00Z' });
  const body = passed();
  body.check_runs.push(older);
  body.check_runs[0] = newer;
  body.total_count = body.check_runs.length;
  const result = runGate(body);
  assert.equal(result.status, 0, result.stderr);

  body.check_runs[0] = runOf('hooks', { id: 2, conclusion: 'failure', started_at: '2026-12-01T01:00:00Z' });
  body.check_runs[body.check_runs.length - 1] = older;
  assertRefusal(body, ['hooks: 실패']);
});

test('시작 시각이 같으면 id 가 큰 검사를 본다', () => {
  const body = passed();
  body.check_runs.push(runOf('hooks', { id: 10, conclusion: 'failure', started_at: '2026-12-01T00:00:00Z' }));
  body.check_runs[0] = runOf('hooks', { id: 4, conclusion: 'success', started_at: '2026-12-01T00:00:00Z' });
  body.total_count = body.check_runs.length;
  assertRefusal(body, ['hooks: 실패']);
});

test('publish 검사가 실패해도 hooks, server, web 만 본다', () => {
  const body = passed();
  body.check_runs.push(runOf('publish', { id: 9, conclusion: 'failure' }));
  body.total_count = body.check_runs.length;
  const result = runGate(body);
  assert.equal(result.status, 0, result.stderr);
});

test('성공이 아닌 완료는 실패다', () => {
  for (const conclusion of ['failure', 'cancelled', 'timed_out', 'action_required', 'stale', 'startup_failure', 'skipped', 'neutral', null]) {
    const body = passed();
    body.check_runs[2] = runOf('web', { conclusion });
    assertRefusal(body, ['web: 실패']);
  }
});

test('알 수 없는 상태는 실패다', () => {
  const body = passed();
  body.check_runs[0] = runOf('hooks', { status: 'blocked', conclusion: null });
  assertRefusal(body, ['hooks: 실패']);
});

test('CI 목록이 잘리면 빠진 검사를 없음으로 세지 않고 멈춘다', () => {
  const body = passed();
  body.total_count = body.check_runs.length + 1;
  assertRefusal(body, ['CI 목록이 잘려 판단을 멈춘다.']);
});

test('CI 응답이 JSON 이 아니거나 형식이 아니면 멈춘다', () => {
  assertRefusal('not-json', ['CI 응답을 읽지 못했다.']);
  assertRefusal({}, ['CI 응답을 읽지 못했다.']);
  assertRefusal({ total_count: '3', check_runs: [] }, ['CI 응답을 읽지 못했다.']);
  assertRefusal({ total_count: 0, check_runs: null }, ['CI 응답을 읽지 못했다.']);
});

test('이 커밋의 test 실행이 없으면 검사가 없다고 멈춘다', () => {
  const run = runShip([], { input: 'y\n', extraEnv: { GARLIC_TEST_RUN_ID: '' } });
  assertNoDeploy(run);
  assert.equal(run.result.status, 1);
  assert.match(run.result.stderr, /hooks: 없음/);
  assert.doesNotMatch(run.ghLog, /\/jobs\?/);
});

test('필요한 검사 이름은 test.yml 의 잡 이름이다', () => {
  const yml = fs.readFileSync(path.join(REPO, '.github/workflows/test.yml'), 'utf8');
  for (const name of ['hooks', 'server', 'web']) {
    assert.match(yml, new RegExp(`^  ${name}:`, 'm'));
  }
});

function writeFake(file, text) {
  fs.mkdirSync(path.dirname(file), { recursive: true });
  fs.writeFileSync(file, text);
  fs.chmodSync(file, 0o755);
}

function runShip(args, { live = OTHER, input = 'n\n', body = passed(), ghStatus = 0, includeGh = true, extraEnv = {} } = {}) {
  const home = fs.mkdtempSync(path.join(os.tmpdir(), 'garlic-ship-'));
  const bin = path.join(home, 'bin');
  const gitLog = path.join(home, 'git.log');
  const sshLog = path.join(home, 'ssh.log');
  const ghLog = path.join(home, 'gh.log');
  const sentScript = path.join(home, 'sent-script.sh');
  const guard = path.join(home, 'guard.log');
  const checksFile = path.join(home, 'checks.json');
  fs.writeFileSync(checksFile, typeof body === 'string' ? body : JSON.stringify(body));
  const record = (file) => `printf '%s\\n' "$*" >> "${file}"`;
  writeFake(
    path.join(bin, 'git'),
    `#!/bin/bash\n${record(gitLog)}\ncase "$*" in\n  *rev-parse*) printf '%s\\n' "$GARLIC_TEST_SHA" ;;\n  *fetch*) exit \"\${GARLIC_TEST_FETCH_STATUS:-0}\" ;;\n  *show\\ origin/main:deploy/on-server.sh*) printf 'echo from-origin-main\\n' ;;\n  *) [ -n "\${GARLIC_TEST_REPO:-}" ] || exit 1; shift 2; exec "$GARLIC_TEST_GIT" -C "$GARLIC_TEST_REPO" "$@" ;;\nesac\n`,
  );
  writeFake(
    path.join(bin, 'ssh'),
    `#!/bin/bash\n${record(sshLog)}\ncase "$*" in\n  *sed*) printf '%s\\n' "$GARLIC_TEST_LIVE" ;;\n  *.deploy-unfinished*) [ -n "\${GARLIC_TEST_UNFINISHED:-}" ] && echo garlic-deploy/.deploy-unfinished ;;\nesac\nif [[ "$*" == *bash\\ -s* ]]; then cat >"${sentScript}"; fi\nexit 0\n`,
  );
  if (includeGh) {
    writeFake(
      path.join(bin, 'gh'),
      `#!/bin/bash\nprintf 'cwd=%s\\nargv=%s\\n' "$(pwd)" "$*" >> "${ghLog}"\nif [ "\${GARLIC_TEST_GH_STATUS:-0}" != 0 ]; then echo "gh failed" >&2; exit "$GARLIC_TEST_GH_STATUS"; fi\ncase "$*" in *workflows/test.yml/runs*) printf '%s\\n' "\${GARLIC_TEST_RUN_ID-4242}" ;; *) cat "$GARLIC_TEST_CHECKS" ;; esac\n`,
    );
  }
  for (const name of ['npm', 'scp']) {
    writeFake(path.join(bin, name), `#!/bin/bash\nprintf '%s %s\\n' "$(basename "$0")" "$*" >> "${guard}"\nexit 99\n`);
  }
  const nodeDir = path.dirname(process.execPath);
  const result = spawnSync('/bin/bash', [SHIP, ...args], {
    input,
    encoding: 'utf8',
    timeout: 5000,
    env: {
      PATH: includeGh ? `${bin}:${nodeDir}:/usr/bin:/bin` : bin,
      HOME: home,
      TMPDIR: os.tmpdir(),
      GARLIC_DEPLOY_HOST: 'ubuntu@example.test',
      GARLIC_TEST_SHA: SHA,
      GARLIC_TEST_LIVE: live,
      GARLIC_TEST_CHECKS: checksFile,
      GARLIC_TEST_GH_STATUS: String(ghStatus),
      ...extraEnv,
    },
  });
  const read = (file) => (fs.existsSync(file) ? fs.readFileSync(file, 'utf8') : '');
  return { result, ghLog: read(ghLog), guard: read(guard), sshLog: read(sshLog), gitLog: read(gitLog), sent: read(sentScript) };
}

function assertNoDeploy(run) {
  assert.equal(run.result.error, undefined);
  assert.equal(run.guard, '');
  assert.doesNotMatch(run.result.stdout, /1\/3/);
}

test('CI가 통과하지 않으면 y 를 눌러도 묶음을 만들지 않는다', () => {
  const body = passed();
  body.check_runs[0] = runOf('hooks', { conclusion: 'failure' });
  const run = runShip([], { input: 'y\n', body });
  assertNoDeploy(run);
  assert.equal(run.result.status, 1);
  assert.match(run.result.stderr, /멈췄다: CI가 통과하지 않았다/);
  assert.match(run.result.stderr, /hooks: 실패/);
  assert.doesNotMatch(run.result.stdout, /이 판을 올리려면/);
  assert.match(run.ghLog, new RegExp(`cwd=${REPO}`));
  assert.match(run.ghLog, new RegExp(`repos/\\{owner\\}/\\{repo\\}/actions/workflows/test\\.yml/runs\\?head_sha=${SHA}&per_page=1`));
  assert.match(run.ghLog, /repos\/\{owner\}\/\{repo\}\/actions\/runs\/4242\/jobs\?per_page=100/);
});

test('CI가 통과하면 확인을 묻고, n 이면 올리지 않는다', () => {
  const run = runShip([], { input: 'n\n' });
  assertNoDeploy(run);
  assert.equal(run.result.status, 1);
  assert.match(run.result.stdout, /이 판을 올리려면/);
  assert.match(run.result.stderr, /올리지 않았다/);
  assert.match(run.ghLog, /actions\/runs\/4242\/jobs/);
});

test('새로 들어가는 PR에 머지 커밋과 스쿼시로 들어온 PR이 모두 보인다', () => {
  const repo = fs.mkdtempSync(path.join(os.tmpdir(), 'garlic-ship-repo-'));
  const git = (...args) => {
    const result = spawnSync('git', ['-C', repo, '-c', 'user.name=t', '-c', 'user.email=t@example.test', '-c', 'commit.gpgsign=false', ...args], { encoding: 'utf8' });
    assert.equal(result.status, 0, result.stderr);
    return result.stdout.trim();
  };
  const commit = (subject) => git('commit', '-q', '--allow-empty', '-m', subject);
  git('init', '-q', '-b', 'main');
  commit('이미 올라간 것 (#70)');
  const live = git('rev-parse', 'HEAD');
  git('switch', '-q', '-c', 'side');
  commit('PR 안의 커밋');
  git('switch', '-q', 'main');
  git('merge', '-q', '--no-ff', '-m', 'Merge pull request #81 from a/b', 'side');
  commit('스쿼시로 들어온 것 (#82)');
  const realGit = spawnSync('which', ['git'], { encoding: 'utf8' }).stdout.trim();

  const run = runShip([], { live, input: 'n\n', extraEnv: { GARLIC_TEST_SHA: git('rev-parse', 'HEAD'), GARLIC_TEST_REPO: repo, GARLIC_TEST_GIT: realGit } });

  assertNoDeploy(run);
  assert.match(run.result.stdout, /새로 들어가는 PR:\n {2}스쿼시로 들어온 것 \(#82\)\n {2}#81\n/);
  assert.doesNotMatch(run.result.stdout, /이미 올라간 것|PR 안의 커밋/);
});

test('--skip-ci 는 실패한 CI 에서도 gh 를 부르지 않고 확인으로 간다', () => {
  const body = passed();
  body.check_runs[0] = runOf('hooks', { conclusion: 'failure' });
  const run = runShip(['--skip-ci'], { input: 'n\n', body });
  assertNoDeploy(run);
  assert.equal(run.result.status, 1);
  assert.match(run.result.stdout, /CI 확인을 건너뛴다/);
  assert.match(run.result.stdout, /이 판을 올리려면/);
  assert.match(run.result.stderr, /올리지 않았다/);
  assert.equal(run.ghLog, '');
  assert.doesNotMatch(run.result.stderr, /CI가 통과하지 않았다/);
});

test('환경 변수로는 CI 확인을 건너뛰지 못한다', () => {
  const body = passed();
  body.check_runs[0] = runOf('hooks', { conclusion: 'failure' });
  const run = runShip([], { input: 'y\n', body, extraEnv: { GARLIC_SKIP_CI: '1' } });
  assertNoDeploy(run);
  assert.equal(run.result.status, 1);
  assert.match(run.result.stderr, /hooks: 실패/);
  assert.doesNotMatch(run.result.stdout, /CI 확인을 건너뛴다/);
});

test('되돌리기는 CI를 보지 않는다', () => {
  const body = passed();
  body.check_runs[0] = runOf('hooks', { conclusion: 'failure' });
  const run = runShip(['--rollback'], { input: '', body });
  assertNoDeploy(run);
  assert.equal(run.result.status, 0);
  assert.match(run.sshLog, /rollback/);
  assert.equal(run.ghLog, '');
});

test('되돌리기도 작업 폴더가 아닌 origin/main 의 on-server.sh 를 보낸다', () => {
  const run = runShip(['--rollback'], { input: '' });
  assert.equal(run.result.status, 0, run.result.stderr);
  assert.match(run.gitLog, /fetch -q origin main/);
  assert.match(run.gitLog, /show origin\/main:deploy\/on-server\.sh/);
  assert.equal(run.sent, 'echo from-origin-main\n');
});

test('되돌리기는 origin/main 을 받아오지 못해도 이 컴퓨터의 origin/main 으로 이어 간다', () => {
  const run = runShip(['--rollback'], { input: '', extraEnv: { GARLIC_TEST_FETCH_STATUS: '128' } });
  assert.equal(run.result.status, 0, run.result.stderr);
  assert.match(run.result.stderr, /받아오지 못해/);
  assert.match(run.gitLog, /show origin\/main:deploy\/on-server\.sh/);
  assert.equal(run.sent, 'echo from-origin-main\n');
  assert.match(run.sshLog, /rollback/);
});

test('이미 같은 판이 올라가 있으면 CI를 보지 않는다', () => {
  const run = runShip([], { live: SHA, input: '' });
  assertNoDeploy(run);
  assert.equal(run.result.status, 0);
  assert.match(run.result.stdout, /이미 origin\/main/);
  assert.equal(run.ghLog, '');
});

test('지난 배포가 끝까지 가지 않았으면 판이 같아도 다시 올린다', () => {
  const run = runShip([], { live: SHA, input: 'n\n', extraEnv: { GARLIC_TEST_UNFINISHED: '1' } });
  assertNoDeploy(run);
  assert.match(run.result.stdout, /지난 배포가 끝까지 가지 않았다/);
  assert.match(run.result.stdout, /이 판을 올리려면/);
  assert.doesNotMatch(run.result.stdout, /할 것이 없다/);
});

test('같은 판의 미리보기도 CI가 통과해야 올린다', () => {
  const body = passed();
  body.check_runs[2] = runOf('web', { status: 'queued', conclusion: null });
  const run = runShip(['--preview'], { live: SHA, input: 'y\n', body });
  assertNoDeploy(run);
  assert.equal(run.result.status, 1);
  assert.match(run.result.stderr, /web: 진행 중/);
  assert.doesNotMatch(run.result.stdout, /이 판을 올리려면/);
});

test('gh 가 CI를 읽지 못하면 로그인 안내 후 멈춘다', () => {
  const run = runShip([], { input: 'y\n', ghStatus: 1 });
  assertNoDeploy(run);
  assert.equal(run.result.status, 1);
  assert.match(run.result.stderr, /멈췄다: 이 커밋의 CI를 읽지 못했다\. gh auth login 으로 로그인했는지 본다/);
  assert.doesNotMatch(run.result.stdout, /이 판을 올리려면/);
});

test('gh 가 없으면 설치와 로그인을 알리고 멈춘다', () => {
  const run = runShip([], { input: 'y\n', includeGh: false });
  assertNoDeploy(run);
  assert.equal(run.result.status, 1);
  assert.match(run.result.stderr, /멈췄다: gh가 없다\. GitHub CLI를 설치하고 gh auth login 으로 로그인한다/);
});

test('도움말에 우회와 로그인이 있다', () => {
  const result = spawnSync('bash', [SHIP, '--help'], { encoding: 'utf8' });
  assert.equal(result.status, 0);
  assert.match(result.stdout, /--skip-ci/);
  assert.match(result.stdout, /gh auth login/);
});

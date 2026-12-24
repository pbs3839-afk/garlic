import assert from 'node:assert/strict';
import { spawnSync } from 'node:child_process';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { beforeEach, test } from 'node:test';

const SCRIPT = path.join(path.dirname(fileURLToPath(import.meta.url)), 'on-server.sh');
const SETTINGS = ['compose.yaml', 'Dockerfile', '.dockerignore', 'mysql-init.sh', 'db_accounts.sql', 'backup.sh', 'status.sh', 'restore.sh', 'env.example'];

let home;
let live;
let bin;

function write(file, text, mode) {
  fs.mkdirSync(path.dirname(file), { recursive: true });
  fs.writeFileSync(file, text);
  if (mode) fs.chmodSync(file, mode);
}

function read(file) {
  return fs.readFileSync(file, 'utf8');
}

function release(dir, commit, version) {
  write(path.join(dir, 'garlic.jar'), `jar ${version}`);
  write(path.join(dir, 'release.properties'), `project=garlic\ncommit=${commit}\nprs=1,2\n`);
  write(path.join(dir, 'nginx/templates/routes.conf.template'), 'location / {}\n');
  write(path.join(dir, 'web/service.html'), `web ${version}`);
  write(path.join(dir, `web/assets/app-${version}.js`), version);
  fs.mkdirSync(path.join(dir, 'preview'), { recursive: true });
  for (const name of SETTINGS) {
    write(path.join(dir, name), name === 'backup.sh' ? '#!/bin/bash\necho "백업했다"\n' : `${name}\n`, name.endsWith('.sh') ? 0o755 : undefined);
  }
}

function bundle(change, name = 'garlic-deploy-new.tgz') {
  const staging = fs.mkdtempSync(path.join(os.tmpdir(), 'garlic-bundle-'));
  release(path.join(staging, 'garlic-deploy'), 'bbbbbbbbbbbbbbbb', 'new');
  change?.(path.join(staging, 'garlic-deploy'));
  const result = spawnSync('tar', ['-czf', path.join(home, name), '-C', staging, 'garlic-deploy']);
  assert.equal(result.status, 0, String(result.stderr));
}

function run(command, { args = [] } = {}) {
  return spawnSync('bash', [SCRIPT, command, ...args], {
    encoding: 'utf8',
    env: {
      PATH: `${bin}:${process.env.PATH}`,
      HOME: home,
      GARLIC_START_WAIT: '6',
      GARLIC_NGINX_WAIT: '0',
      FAKE_HOME: home,
    },
  });
}

function dockerCalls() {
  const file = path.join(home, 'docker.log');
  return fs.existsSync(file) ? read(file).trim().split('\n') : [];
}

beforeEach(() => {
  home = fs.mkdtempSync(path.join(os.tmpdir(), 'garlic-server-'));
  live = path.join(home, 'garlic-deploy');
  bin = path.join(home, 'bin');
  release(live, 'aaaaaaaaaaaaaaaa', 'old');
  write(path.join(live, '.env'), 'GARLIC_DOMAIN=garlic.test\n');
  write(path.join(live, 'web/old-only.js'), 'old');
  write(path.join(home, 'running.jar'), 'jar old');
  write(
    path.join(bin, 'docker'),
    '#!/bin/bash\necho "$*" >> "$FAKE_HOME/docker.log"\n' +
      'broken=false\n' +
      'if [ -f "$FAKE_HOME/all-fail" ] || { [ -f "$FAKE_HOME/new-fails" ] && grep -q "jar new" garlic.jar; }; then broken=true; fi\n' +
      // Compose처럼 실행 파일이 그대로이고 --force-recreate 도 없으면 컨테이너를 새로 만들지 않아 새 시작 로그가 없다.
      'if [ "$2 $3 $4" = "up -d --build" ]; then\n' +
      '  if [[ "$*" == *--force-recreate* ]] || ! cmp -s garlic.jar "$FAKE_HOME/running.jar"; then rm -f "$FAKE_HOME/no-new-log"; else touch "$FAKE_HOME/no-new-log"; fi\n' +
      '  cp garlic.jar "$FAKE_HOME/running.jar"\nfi\n' +
      'if [ "$2" = logs ] && [ -f "$FAKE_HOME/no-new-log" ]; then exit 0; fi\n' +
      'if [ "$2" = logs ]; then if $broken; then cat "$FAKE_HOME/new-fails" 2>/dev/null; echo "APPLICATION FAILED TO START"; else echo "Started GarlicApplication in 9.1 seconds"; fi; fi\n' +
      'if [ "$2 $3" = "up -d" ] && $broken && [ -f "$FAKE_HOME/up-fails" ]; then exit 1; fi\n' +
      'if [ "$2" = run ] && [ -f "$FAKE_HOME/nginx-t" ]; then cat "$FAKE_HOME/nginx-t" >&2; exit 1; fi\n',
    0o755,
  );
  // Nginx를 거친 /healthz. site-down 이 있으면 늘, nginx-breaks 가 있으면 새 Nginx 설정일 때만 닿지 않는다.
  write(
    path.join(bin, 'curl'),
    '#!/bin/bash\necho "$*" >> "$FAKE_HOME/curl.log"\n' +
      'if [ -f "$FAKE_HOME/site-down" ] || { [ -f "$FAKE_HOME/nginx-breaks" ] && grep -q /new nginx/templates/routes.conf.template; }; then printf 000; exit 7; fi\n' +
      'printf 200\n',
    0o755,
  );
});

test('바뀐 설정이 없으면 백업하고 실행 파일과 화면을 바꾸고 직전 판을 남긴다', () => {
  bundle();
  const result = run('update');

  assert.equal(result.status, 0, result.stderr);
  assert.match(result.stdout, /백업했다/);
  assert.match(result.stdout, /지금 판 aaaaaaa -> 새 판 bbbbbbb/);
  assert.equal(read(path.join(live, 'garlic.jar')), 'jar new');
  assert.match(read(path.join(live, 'release.properties')), /commit=bbbbbbbbbbbbbbbb/);
  assert.equal(read(path.join(live, 'web/service.html')), 'web new');
  assert.equal(fs.existsSync(path.join(live, 'web/old-only.js')), false);
  assert.equal(read(path.join(home, 'garlic-prev/garlic.jar')), 'jar old');
  assert.equal(read(path.join(home, 'garlic-prev/web/service.html')), 'web old');
  assert.deepEqual(dockerCalls().filter((call) => !call.startsWith('compose logs')), ['compose up -d --build --force-recreate garlic']);
  assert.equal(fs.existsSync(path.join(home, 'garlic-deploy-new.tgz')), false);
  assert.match(result.stdout, /화면: https:\/\/garlic\.test/);
});

test('Nginx 설정이 바뀌었으면 맞추고 Nginx를 다시 띄운다', () => {
  bundle((dir) => write(path.join(dir, 'nginx/templates/routes.conf.template'), 'location /new {}\n'));
  const result = run('update');

  assert.equal(result.status, 0, result.stderr);
  assert.equal(read(path.join(live, 'nginx/templates/routes.conf.template')), 'location /new {}\n');
  assert.ok(dockerCalls().includes('compose up -d --force-recreate nginx'));
});

test('새 Nginx 설정이 nginx -t 를 통과하지 못하면 아무것도 바꾸지 않고 멈춘다', () => {
  bundle((dir) => write(path.join(dir, 'nginx/templates/routes.conf.template'), 'location /new {}\n'));
  write(path.join(home, 'nginx-t'), 'nginx: [emerg] unknown directive "x"\n');
  const result = run('update');

  assert.equal(result.status, 1);
  assert.match(result.stderr, /unknown directive/);
  assert.match(result.stderr, /nginx -t 를 통과하지 못했다\. 아무것도 바꾸지 않았다/);
  assert.equal(read(path.join(live, 'garlic.jar')), 'jar old');
  assert.equal(read(path.join(live, 'nginx/templates/routes.conf.template')), 'location / {}\n');
  assert.equal(dockerCalls().some((call) => call.startsWith('compose up')), false);
});

test('서버 컨테이너가 내려가 있어 nginx -t 를 못 하면 막지 않고 올린 뒤에 확인한다', () => {
  bundle((dir) => write(path.join(dir, 'nginx/templates/routes.conf.template'), 'location /new {}\n'));
  write(path.join(home, 'nginx-t'), 'nginx: [emerg] host not found in upstream "garlic"\n');
  const result = run('update');

  assert.equal(result.status, 0, result.stderr);
  assert.match(result.stdout, /미리 확인하지 못했다/);
  assert.match(read(path.join(home, 'curl.log')), /--resolve garlic\.test:443:127\.0\.0\.1 https:\/\/garlic\.test\/healthz/);
});

test('새 Nginx 설정으로 사이트가 답하지 않으면 직전 Nginx 설정으로 되돌리고 실패로 끝난다', () => {
  bundle((dir) => write(path.join(dir, 'nginx/templates/routes.conf.template'), 'location /new {}\n'));
  write(path.join(home, 'nginx-breaks'), '');
  const result = run('update');

  assert.equal(result.status, 1);
  assert.match(result.stderr, /직전 Nginx 설정으로 되돌렸다/);
  assert.doesNotMatch(result.stdout, /5\/5 끝/);
  assert.equal(read(path.join(live, 'nginx/templates/routes.conf.template')), 'location / {}\n');
  assert.equal(dockerCalls().filter((call) => call === 'compose up -d --force-recreate nginx').length, 2);
});

test('Nginx를 거쳐 답하지 않으면 올리기도 되돌리기도 성공으로 끝내지 않는다', () => {
  bundle();
  write(path.join(home, 'site-down'), '');
  const update = run('update');
  assert.equal(update.status, 1);
  assert.match(update.stderr, /Nginx를 거치면 답하지 않는다/);
  assert.doesNotMatch(update.stdout, /5\/5 끝/);

  const rollback = run('rollback');
  assert.equal(rollback.status, 1);
  assert.match(rollback.stderr, /되돌렸지만 Nginx를 거치면 답하지 않는다/);
});

test('설정 파일이 바뀐 판은 아무것도 바꾸지 않고 멈춘다', () => {
  bundle((dir) => write(path.join(dir, 'compose.yaml'), 'compose.yaml changed\n'));
  const result = run('update');

  assert.equal(result.status, 1);
  assert.match(result.stderr, /설정 파일이 바뀌었다: compose\.yaml/);
  assert.equal(read(path.join(live, 'garlic.jar')), 'jar old');
  assert.equal(read(path.join(live, 'web/service.html')), 'web old');
  assert.deepEqual(dockerCalls(), []);
});

test('모니터링 설정 폴더가 바뀐 판도 아무것도 바꾸지 않고 멈춘다', () => {
  write(path.join(live, 'monitoring/rules.yml'), 'old rules\n');
  bundle((dir) => write(path.join(dir, 'monitoring/rules.yml'), 'new rules\n'));
  const result = run('update');

  assert.equal(result.status, 1);
  assert.match(result.stderr, /설정 파일이 바뀌었다: monitoring\//);
  assert.equal(read(path.join(live, 'garlic.jar')), 'jar old');
  assert.deepEqual(dockerCalls(), []);
});

test('모니터링 설정 폴더가 같으면 그대로 올린다', () => {
  write(path.join(live, 'monitoring/rules.yml'), 'same rules\n');
  bundle((dir) => write(path.join(dir, 'monitoring/rules.yml'), 'same rules\n'));
  const result = run('update');

  assert.equal(result.status, 0, result.stderr);
  assert.equal(read(path.join(live, 'garlic.jar')), 'jar new');
});

test('백업이 실패하면 아무것도 바꾸지 않고 멈춘다', () => {
  write(path.join(live, 'backup.sh'), '#!/bin/bash\nexit 1\n', 0o755);
  bundle((dir) => write(path.join(dir, 'backup.sh'), '#!/bin/bash\nexit 1\n', 0o755));
  const result = run('update');

  assert.equal(result.status, 1);
  assert.match(result.stderr, /백업이 실패해서 올리지 않았다/);
  assert.equal(read(path.join(live, 'garlic.jar')), 'jar old');
  assert.deepEqual(dockerCalls(), []);
});

test('새 서버가 뜨지 않으면 직전 실행 파일로 되돌리고 화면은 바꾸지 않는다', () => {
  bundle();
  write(path.join(home, 'new-fails'), '');
  const result = run('update');

  assert.equal(result.status, 1);
  assert.match(result.stderr, /직전 실행 파일로 되돌렸다/);
  assert.equal(read(path.join(live, 'garlic.jar')), 'jar old');
  assert.match(read(path.join(live, 'release.properties')), /commit=aaaaaaaaaaaaaaaa/);
  assert.equal(read(path.join(live, 'web/service.html')), 'web old');
});

test('DB 변경 파일이 실패해 되돌렸으면 DB가 반만 바뀌었을 수 있다고 알린다', () => {
  for (const line of ['Caused by: x.FlywaySqlScriptException: Failed to execute script 0038_bad.sql', 'Detected failed migration to version 0038 (bad).']) {
    bundle();
    write(path.join(home, 'new-fails'), `${line}\n`);
    const result = run('update');

    assert.equal(result.status, 1);
    assert.match(result.stderr, /직전 실행 파일로 되돌렸다.*DB가 반만 바뀌어 있을 수 있다\(.*0038.*\).*'DB 변경이 실패했을 때'/);
  }
  write(path.join(home, 'new-fails'), '');
  bundle();
  assert.doesNotMatch(run('update').stderr, /반만 바뀌어/);
});

test('되돌리기는 직전 판의 실행 파일과 화면을 다시 놓는다', () => {
  bundle();
  assert.equal(run('update').status, 0);

  const result = run('rollback');

  assert.equal(result.status, 0, result.stderr);
  assert.equal(read(path.join(live, 'garlic.jar')), 'jar old');
  assert.equal(read(path.join(live, 'web/service.html')), 'web old');
  assert.match(result.stdout, /되돌렸다: 판 aaaaaaa/);
});

test('실행 파일이 이미 직전 판이어도 되돌리기는 화면까지 되돌린다', () => {
  bundle();
  assert.equal(run('update').status, 0);
  assert.equal(run('rollback').status, 0);
  write(path.join(live, 'web/service.html'), 'web new');

  const result = run('rollback');

  assert.equal(result.status, 0, result.stderr);
  assert.equal(read(path.join(live, 'web/service.html')), 'web old');
});

test('실행 파일이 같은 판을 다시 올려도 서버가 내려갔다고 하지 않는다', () => {
  bundle();
  assert.equal(run('update').status, 0);
  bundle();
  const result = run('update');

  assert.equal(result.status, 0, result.stderr);
  assert.match(result.stdout, /5\/5 끝/);
});

// 화면(web/)을 맞출 때만 실패하는 rsync.
function breakRsync() {
  write(path.join(bin, 'rsync'), '#!/bin/bash\n[[ "$*" == *"/web/"* ]] && exit 11\nexec /usr/bin/env PATH="${PATH#*:}" rsync "$@"\n', 0o755);
}

test('화면을 맞추다 끊긴 배포는 다시 올리면 끝까지 가고 되돌릴 옛 판도 남는다', () => {
  const changed = (dir) => write(path.join(dir, 'nginx/templates/routes.conf.template'), 'location /new {}\n');
  const marker = path.join(live, '.deploy-unfinished');
  bundle(changed);
  breakRsync();
  assert.notEqual(run('update').status, 0);
  assert.equal(read(path.join(live, 'garlic.jar')), 'jar new');
  assert.equal(read(path.join(live, 'web/service.html')), 'web old');
  assert.equal(fs.existsSync(marker), true);

  fs.rmSync(path.join(bin, 'rsync'));
  bundle(changed);
  const again = run('update');
  assert.equal(again.status, 0, again.stderr);
  assert.equal(read(path.join(live, 'web/service.html')), 'web new');
  assert.equal(read(path.join(home, 'garlic-prev/garlic.jar')), 'jar old');
  assert.equal(read(path.join(home, 'garlic-prev/web/service.html')), 'web old');
  assert.equal(fs.existsSync(marker), false);
});

test('Nginx 설정만 옮기고 끊겼어도 다시 올릴 때 Nginx를 새로 띄운다', () => {
  bundle();
  write(path.join(live, '.deploy-unfinished'), 'bbbbbbb\n');
  assert.equal(run('update').status, 0);
  assert.ok(dockerCalls().includes('compose up -d --force-recreate nginx'));
});

test('같은 판을 다시 올려도 되돌릴 옛 판을 덮지 않는다', () => {
  bundle();
  assert.equal(run('update').status, 0);
  bundle();
  assert.equal(run('update').status, 0);
  assert.equal(read(path.join(home, 'garlic-prev/garlic.jar')), 'jar old');
});

test('새 서버가 뜨지 않아 직전 판으로 돌아왔으면 끝나지 않은 표시를 남기지 않는다', () => {
  bundle();
  write(path.join(home, 'new-fails'), '');
  assert.equal(run('update').status, 1);
  assert.equal(fs.existsSync(path.join(live, '.deploy-unfinished')), false);
});

test('rsync가 없으면 아무것도 바꾸지 않고 멈춘다', () => {
  bundle();
  const only = path.join(home, 'only');
  fs.mkdirSync(only);
  for (const name of ['bash', 'cut', 'sed', 'mkdir', 'rmdir']) {
    fs.symlinkSync(spawnSync('which', [name], { encoding: 'utf8' }).stdout.trim(), path.join(only, name));
  }
  const result = spawnSync('bash', [SCRIPT, 'update'], { encoding: 'utf8', env: { PATH: only, HOME: home } });
  assert.equal(result.status, 1);
  assert.match(result.stderr, /rsync가 없어/);
  assert.equal(read(path.join(live, 'garlic.jar')), 'jar old');
});

test('올린 적이 없으면 되돌리기는 이유를 알리고 멈춘다', () => {
  const result = run('rollback');

  assert.equal(result.status, 1);
  assert.match(result.stderr, /되돌릴 판이 없다/);
});

test('docker compose up이 실패하면 기다리지 않고 바로 되돌린다', () => {
  bundle();
  write(path.join(home, 'new-fails'), '');
  write(path.join(home, 'up-fails'), '');
  const started = Date.now();
  const result = run('update');

  assert.equal(result.status, 1);
  assert.match(result.stderr, /직전 실행 파일로 되돌렸다/);
  assert.equal(read(path.join(live, 'garlic.jar')), 'jar old');
  assert.ok(Date.now() - started < 5000);
});

test('다른 배포가 돌고 있으면 아무것도 바꾸지 않고 멈춘다', () => {
  bundle();
  fs.mkdirSync(path.join(home, 'garlic-deploy.lock'));
  const result = run('update');

  assert.equal(result.status, 1);
  assert.match(result.stderr, /다른 배포나 되돌리기가 돌고 있다/);
  assert.equal(read(path.join(live, 'garlic.jar')), 'jar old');
  assert.deepEqual(dockerCalls(), []);
});

test('끝나면 잠금을 풀어 다음 배포가 돈다', () => {
  bundle();
  assert.equal(run('update').status, 0);

  assert.equal(fs.existsSync(path.join(home, 'garlic-deploy.lock')), false);
});

test('ship.sh가 준 이름의 묶음을 쓰고, 이상한 이름은 받지 않는다', () => {
  bundle(undefined, 'garlic-deploy-bbbbbbb-42.tgz');
  assert.equal(run('update', { args: ['garlic-deploy-bbbbbbb-42.tgz'] }).status, 0);
  assert.equal(read(path.join(live, 'garlic.jar')), 'jar new');

  const result = run('update', { args: ['../garlic-deploy-new.tgz'] });
  assert.equal(result.status, 1);
  assert.match(result.stderr, /묶음 이름이 이상하다/);
});

test('미리보기가 든 묶음이면 미리보기를 바꾸고, 빈 미리보기면 서버의 것을 그대로 둔다', () => {
  write(path.join(live, 'preview/index.html'), 'preview old');
  bundle();
  assert.equal(run('update').status, 0);
  assert.equal(read(path.join(live, 'preview/index.html')), 'preview old');

  bundle((dir) => write(path.join(dir, 'preview/index.html'), 'preview new'));
  assert.equal(run('update').status, 0);
  assert.equal(read(path.join(live, 'preview/index.html')), 'preview new');
});

test('되돌리기는 바뀐 Nginx 설정과 미리보기도 직전 판으로 놓고 Nginx를 새로 띄운다', () => {
  write(path.join(live, 'preview/index.html'), 'preview old');
  bundle((dir) => {
    write(path.join(dir, 'nginx/templates/routes.conf.template'), 'location /new {}\n');
    write(path.join(dir, 'preview/index.html'), 'preview new');
  });
  assert.equal(run('update').status, 0);
  fs.rmSync(path.join(home, 'docker.log'));

  const result = run('rollback');

  assert.equal(result.status, 0, result.stderr);
  assert.equal(read(path.join(live, 'nginx/templates/routes.conf.template')), 'location / {}\n');
  assert.equal(read(path.join(live, 'preview/index.html')), 'preview old');
  assert.ok(dockerCalls().includes('compose up -d --force-recreate nginx'));
});

test('직전 실행 파일로도 뜨지 않으면 되돌렸다고 하지 않고 서버가 내려가 있다고 알린다', () => {
  bundle();
  write(path.join(home, 'all-fail'), '');
  const result = run('update');

  assert.equal(result.status, 1);
  assert.match(result.stderr, /직전 실행 파일로도 뜨지 않았다/);
  assert.doesNotMatch(result.stderr, /되돌렸다/);
});

function pack(gh, env = {}) {
  const repo = fs.mkdtempSync(path.join(os.tmpdir(), 'garlic-pack-'));
  const deploy = path.join(repo, 'deploy');
  fs.mkdirSync(deploy);
  fs.copyFileSync(path.join(path.dirname(SCRIPT), 'pack.sh'), path.join(deploy, 'pack.sh'));
  for (const name of SETTINGS) write(path.join(name === 'db_accounts.sql' ? path.join(repo, 'scripts') : deploy, name), 'x\n');
  write(path.join(deploy, 'nginx/nginx.conf'), 'x\n');
  write(path.join(deploy, 'monitoring/prometheus.yml'), 'x\n');
  for (const name of ['garlic_search/app.py', 'tests/test_app.py', 'Dockerfile', '.dockerignore', 'requirements.txt', 'requirements-embed.txt']) {
    write(path.join(repo, 'search', name), 'x\n');
  }
  write(path.join(repo, 'target/garlic-0.0.1-SNAPSHOT.jar'), 'jar');
  for (const page of ['service', 'landing', 'privacy']) write(path.join(repo, `web/dist/${page}.html`), 'x');
  const ghBin = path.join(repo, 'bin');
  write(path.join(ghBin, 'gh'), `#!/bin/bash\nprintf '%s\\n' "$@" > "${repo}/gh-args"\n${gh}\n`, 0o755);
  const run = (command, args) => spawnSync(command, args, {
    cwd: repo, encoding: 'utf8', env: { HOME: repo, PATH: `${ghBin}:${process.env.PATH}`, GARLIC_RELEASE_REPO: 'team/app', ...env },
  });
  for (const args of [
    ['init', '-q'],
    ['-c', 'user.name=t', '-c', 'user.email=t@example.test', 'commit', '-q', '--allow-empty', '-m', 'Merge pull request #7 from a/b'],
  ]) {
    const git = run('git', args);
    assert.equal(git.status, 0, git.stderr);
  }
  const result = run('sh', ['deploy/pack.sh']);
  assert.equal(result.status, 0, result.stderr);
  const args = path.join(repo, 'gh-args');
  return { ...result, repo, args: fs.existsSync(args) ? read(args) : null, properties: read(path.join(repo, 'target/garlic-deploy/release.properties')) };
}

test('묶음에 합친 PR과 머지하지 않고 닫은 PR을 나눠 적는다', () => {
  const { args, properties, stderr } = pack('echo 87,95');
  assert.match(properties, /^prs=7$/m);
  assert.match(properties, /^closed=87,95$/m);
  assert.match(args, /--repo\nteam\/app\n/);
  assert.match(args, /select\(\.state == "CLOSED"\)/);
  assert.doesNotMatch(stderr, /닫은 PR 목록을 읽지 못했다/);
});

test('닫은 PR을 읽지 못하면 알리고 비운 채 묶는다', () => {
  const { properties, stderr } = pack('echo 1,2; exit 1');
  assert.match(properties, /^closed=$/m);
  assert.match(stderr, /닫은 PR 목록을 읽지 못했다/);
});

test('묶음에 모니터링 설정 폴더를 넣는다', () => {
  const { repo } = pack('echo');
  assert.equal(read(path.join(repo, 'target/garlic-deploy/monitoring/prometheus.yml')), 'x\n');
});

test('묶음에 검색 서버를 시험 파일 없이 넣는다', () => {
  const { repo } = pack('echo');
  const search = path.join(repo, 'target/garlic-deploy/search');
  for (const name of ['garlic_search/app.py', 'Dockerfile', '.dockerignore', 'requirements.txt', 'requirements-embed.txt']) {
    assert.equal(read(path.join(search, name)), 'x\n');
  }
  assert.equal(fs.existsSync(path.join(search, 'tests')), false);
});

test('저장소 주소를 모르면 다른 저장소의 닫은 PR을 읽지 않는다', () => {
  const { args, properties, stderr } = pack('echo 1,2', { GARLIC_RELEASE_REPO: '' });
  assert.equal(args, null);
  assert.match(properties, /^closed=$/m);
  assert.match(stderr, /닫은 PR 목록을 읽지 못했다/);
});

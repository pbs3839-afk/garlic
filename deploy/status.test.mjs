import assert from 'node:assert/strict';
import { spawnSync } from 'node:child_process';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { beforeEach, test } from 'node:test';

const SCRIPT = path.join(path.dirname(fileURLToPath(import.meta.url)), 'status.sh');
const HOOK = 'https://discord.com/api/webhooks/1/abc';

let home;
let dir;
let bin;

function write(file, text, mode) {
  fs.mkdirSync(path.dirname(file), { recursive: true });
  fs.writeFileSync(file, text);
  if (mode) fs.chmodSync(file, mode);
}

function fakes({ disk = 43, memoryKb = 600 * 1024, states = {}, logs = '', logsFail = false } = {}) {
  write(path.join(bin, 'df'), `#!/bin/bash\necho "Filesystem 1024-blocks Used Available Capacity Mounted"\necho "/dev/root 20000000 8600000 11400000 ${disk}% /"\n`, 0o755);
  write(path.join(home, 'meminfo'), `MemTotal: 2000000 kB\nMemAvailable: ${memoryKb} kB\n`);
  write(path.join(home, 'logs.txt'), logs);
  const lines = ['#!/bin/bash'];
  lines.push('if [ "$1 $2 $3 $4" = "compose ps -a -q" ]; then');
  for (const service of ['mysql', 'garlic', 'nginx']) {
    if (states[service] !== null) lines.push(`  [ "$5" = ${service} ] && echo id-${service}`);
  }
  lines.push('  exit 0', 'fi');
  lines.push('if [ "$1" = inspect ]; then');
  for (const service of ['mysql', 'garlic', 'nginx']) {
    if (states[service] !== '') lines.push(`  [ "$4" = id-${service} ] && echo "${states[service] ?? 'running 0'}"`);
  }
  lines.push('  exit 0', 'fi');
  lines.push(`if [ "$1 $2" = "compose logs" ]; then ${logsFail ? 'exit 1' : 'cat "$FAKE_HOME/logs.txt"'}; fi`);
  write(path.join(bin, 'docker'), `${lines.join('\n')}\n`, 0o755);
  write(path.join(bin, 'curl'), '#!/bin/bash\nfor a in "$@"; do last="$a"; done\nwhile [ $# -gt 0 ]; do if [ "$1" = --data-raw ]; then printf "%s" "$2" > "$FAKE_HOME/body.json"; fi; shift; done\necho "$last" > "$FAKE_HOME/url.txt"\n', 0o755);
}

function run(env = {}) {
  return spawnSync('bash', [path.join(dir, 'status.sh')], {
    encoding: 'utf8',
    env: { PATH: `${bin}:/usr/bin:/bin`, FAKE_HOME: home, GARLIC_MEMINFO: path.join(home, 'meminfo'), ...env },
  });
}

function sent() {
  const file = path.join(home, 'body.json');
  return fs.existsSync(file) ? JSON.parse(fs.readFileSync(file, 'utf8')) : null;
}

beforeEach(() => {
  home = fs.mkdtempSync(path.join(os.tmpdir(), 'garlic-status-'));
  dir = path.join(home, 'garlic-deploy');
  bin = path.join(home, 'bin');
  fs.mkdirSync(dir, { recursive: true });
  fs.copyFileSync(SCRIPT, path.join(dir, 'status.sh'));
  write(path.join(dir, '.env'), `GARLIC_BACKUP_DISCORD_WEBHOOK=${HOOK}\n`);
});

test('괜찮은 날은 수치만 담아 백업 알림 채널로 보낸다', () => {
  fakes({ logs: '2026-12-09T00:05:16.420Z  INFO 1 --- [garlic] Started\n2026-12-09T01:00:00.000Z  WARN 1 --- [garlic] 거절: 메일=a@b.c\n' });
  const result = run();
  assert.equal(result.status, 0, result.stderr);
  const body = sent();
  assert.deepEqual(body.allowed_mentions, { parse: [] });
  assert.match(body.content, /^갈릭 서버 하루 상태: 괜찮아요 \(/);
  assert.match(body.content, /\n- 디스크: 43% 썼어요\n- 남은 메모리: 600MB\n- mysql: running, 다시 뜬 횟수 0\n/);
  assert.match(body.content, /지난 24시간 서버 오류 0건, 경고 1건\(지금 컨테이너가 뜬 뒤만 셌어요\)$/);
  assert.doesNotMatch(body.content, /a@b\.c|거절/);
  assert.equal(fs.readFileSync(path.join(home, 'url.txt'), 'utf8').trim(), HOOK);
});

test('오류, 꽉 찬 디스크, 멈춘 컨테이너, 없는 컨테이너가 있으면 확인할 것이 있다고 쓴다', () => {
  for (const options of [
    { logs: '2026-12-09T01:00:00.000Z ERROR 1 --- [garlic] 터졌다 token=secret\n' },
    { disk: 85 },
    { memoryKb: 100 * 1024 },
    { states: { garlic: 'restarting 4' } },
    { states: { nginx: null } },
    { states: { mysql: 'exited 0' } },
    { states: { garlic: '' } },
    { logsFail: true },
  ]) {
    fs.rmSync(path.join(home, 'body.json'), { force: true });
    fakes(options);
    const result = run();
    assert.equal(result.status, 0, result.stderr);
    assert.match(sent().content, /확인할 것이 있어요/, JSON.stringify(options));
    assert.doesNotMatch(sent().content, /secret|터졌다/);
  }
});

test('웹훅이 없거나 디스코드 주소가 아니면 화면에만 찍는다', () => {
  for (const hook of ['', 'https://example.com/hook']) {
    fs.rmSync(path.join(home, 'body.json'), { force: true });
    write(path.join(dir, '.env'), `GARLIC_BACKUP_DISCORD_WEBHOOK=${hook}\n`);
    fakes();
    const result = run();
    assert.equal(result.status, 0, result.stderr);
    assert.match(result.stdout, /괜찮아요/);
    assert.equal(sent(), null);
  }
});

test('.env 의 값을 Compose처럼 양끝의 같은 따옴표를 벗겨 읽는다', () => {
  for (const quoted of [`"${HOOK}"`, `'${HOOK}'`]) {
    fs.rmSync(path.join(home, 'url.txt'), { force: true });
    write(path.join(dir, '.env'), `GARLIC_BACKUP_DISCORD_WEBHOOK=${quoted}\n`);
    fakes();
    const result = run();
    assert.equal(result.status, 0, result.stderr);
    assert.equal(fs.readFileSync(path.join(home, 'url.txt'), 'utf8').trim(), HOOK, quoted);
  }
});

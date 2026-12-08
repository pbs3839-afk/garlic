import assert from 'node:assert/strict';
import { spawn, spawnSync } from 'node:child_process';
import { chmodSync, existsSync, mkdirSync, mkdtempSync, readFileSync, rmSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { join } from 'node:path';
import { test } from 'node:test';
import net from 'node:net';

const drive = new URL('./bin/drive-approve-proposal.mjs', import.meta.url);
const control = new URL('./bin/control-garlic', import.meta.url);

async function playwrightReady() {
  try {
    await import('playwright');
    return true;
  } catch {
    return false;
  }
}

function freePort() {
  return new Promise((resolve, reject) => {
    const server = net.createServer();
    server.listen(0, '127.0.0.1', () => {
      const { port } = server.address();
      server.close((err) => (err ? reject(err) : resolve(port)));
    });
  });
}

async function requirePlaywright(t) {
  if (await playwrightReady()) return;
  if (process.env.CI) throw new Error('CI에서 playwright가 없으면 drive 시험을 건너뛰면 안 된다');
  t.skip('playwright is not installed');
}

test('검토 시작이 없으면 PROOF를 쓰지 않고 실패한다', async (t) => {
  if (!(await playwrightReady())) {
    await requirePlaywright(t);
    return;
  }
  const port = await freePort();
  const server = spawn(
    process.execPath,
    [
      '-e',
      `const http=require('node:http'); http.createServer((q,s)=>{s.writeHead(200,{'content-type':'text/html'}); s.end('<!doctype html><div id="root">게임 프로젝트</div>');}).listen(${port},'127.0.0.1');`,
    ],
    { stdio: 'ignore' },
  );
  const dir = mkdtempSync(join(tmpdir(), 'garlic-drive-'));
  const fake = join(dir, 'control');
  const out = join(dir, 'out');
  writeFileSync(
    fake,
    `#!/bin/bash
if [[ "$1" == "doctor" ]]; then exit 0; fi
if [[ "$1" == "url" ]]; then printf 'http://127.0.0.1:${port}/\\n'; exit 0; fi
exit 1
`,
  );
  chmodSync(fake, 0o755);
  mkdirSync(out, { recursive: true });
  writeFileSync(join(out, 'PROOF.txt'), 'status: success claim\n');
  try {
    const result = spawnSync(process.execPath, [drive.pathname], {
      encoding: 'utf8',
      env: {
        ...process.env,
        GARLIC_VERIFY_CONTROL: fake,
        GARLIC_VERIFY_OUT_DIR: out,
        GARLIC_VERIFY_HOME_TIMEOUT_MS: '1000',
      },
    });
    assert.notEqual(result.status, 0, result.stdout);
    assert.match(result.stderr, /not claiming success/);
    assert.doesNotMatch(result.stdout, /proof ok/);
    assert.equal(existsSync(join(out, 'PROOF.txt')), false);
  } finally {
    server.kill();
    rmSync(dir, { recursive: true, force: true });
  }
});

test('승인 드라이브는 홈이 로드된 뒤에 검토 시작을 누른다', async (t) => {
  if (!(await playwrightReady())) {
    await requirePlaywright(t);
    return;
  }
  if (!existsSync(new URL('../../../web/node_modules', import.meta.url))) {
    if (process.env.CI) throw new Error('CI에서 web/node_modules가 없으면 drive 시험을 건너뛰면 안 된다');
    t.skip('web/node_modules is not installed');
    return;
  }
  const port = await freePort();
  const id = `drive-${process.pid}-${Date.now()}`;
  const env = { ...process.env, GARLIC_VERIFY_PORT: String(port), GARLIC_VERIFY_RUN_ID: id };
  const out = mkdtempSync(join(tmpdir(), 'garlic-drive-proof-'));
  const launched = spawnSync(control.pathname, ['launch'], { env, encoding: 'utf8' });
  try {
    assert.equal(launched.status, 0, `${launched.stderr}\n${launched.stdout}`);
    const result = spawnSync(process.execPath, [drive.pathname], {
      encoding: 'utf8',
      env: { ...env, GARLIC_VERIFY_OUT_DIR: out },
    });
    assert.equal(result.status, 0, `${result.stderr}\n${result.stdout}`);
    assert.match(result.stdout, /proof ok/);
    const aria = readFileSync(join(out, '01-project-home.aria.txt'), 'utf8');
    const proof = readFileSync(join(out, 'PROOF.txt'), 'utf8');
    assert.match(aria, /검토 시작/);
    assert.match(proof, /entry: \/p\/game\?mock=owner → 검토 시작/);
    assert.match(proof, /url: http:\/\/127\.0\.0\.1:\d+\/p\/game\/review\n/);
    assert.doesNotMatch(proof, /\/p\/game\/review\?mock=owner/);
  } finally {
    spawnSync(control.pathname, ['cleanup'], { env, encoding: 'utf8' });
    rmSync(out, { recursive: true, force: true });
  }
});

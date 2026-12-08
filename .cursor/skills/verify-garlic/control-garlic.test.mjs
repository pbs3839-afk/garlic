import assert from 'node:assert/strict';
import { spawn, spawnSync } from 'node:child_process';
import { chmodSync, existsSync, mkdtempSync, mkdirSync, readFileSync, rmSync, writeFileSync } from 'node:fs';
import { networkInterfaces, tmpdir } from 'node:os';
import { join } from 'node:path';
import { describe, test, after } from 'node:test';
import { fileURLToPath } from 'node:url';
import net from 'node:net';

const skill = fileURLToPath(new URL('.', import.meta.url));
const control = join(skill, 'bin', 'control-garlic');
const repo = join(skill, '..', '..', '..');
const activeFile = join(tmpdir(), `garlic-verify-active-${process.pid}`);
const lockDir = join(tmpdir(), `garlic-verify-lock-${process.pid}`);

function text(rel) {
  return readFileSync(join(skill, rel), 'utf8');
}

test('초대와 팀 지식 전체 이동은 mock=owner를 붙인다', () => {
  const invite = text('features/invite-teammate.md');
  const write = text('features/write-knowledge.md');
  assert.match(invite, /Navigate to `\/p\/game\/team\?mock=owner`/);
  assert.match(write, /Navigate to `\/p\/game\/items\?mock=owner`/);
  assert.match(invite, /Open `\/p\/game\/team\?mock=owner`/);
  assert.match(write, /Open `\/p\/game\/items\?mock=owner`/);
});

test('로그인 mock 문서는 코드의 경로와 같다', () => {
  const signin = text('features/sign-in-mock.md');
  const readme = text('features/README.md');
  assert.match(signin, /The URL is `\/new`/);
  assert.match(signin, /heading is `새 프로젝트`/);
  assert.match(signin, /`내 프로젝트로`/);
  assert.match(signin, /redirect to `\/projects`/);
  assert.match(signin, /어떻게 쓰나요/);
  assert.doesNotMatch(signin, /already-seeded owner/);
  assert.doesNotMatch(signin, /project home for a single open project/);
  assert.match(readme, /signed-out walk that ends on `\/new`/);
  assert.doesNotMatch(readme, /under mock owner\/new personas/);
});

test('AGENTS.md는 이 스킬 경로를 가리킨다', () => {
  const agents = readFileSync(join(repo, 'AGENTS.md'), 'utf8');
  assert.match(agents, /`\.cursor\/skills\/verify-garlic`/);
  assert.match(agents, /RepositoryImportTest/);
  assert.doesNotMatch(agents, /아직 이 트리에 없다/);
});

test('바인드 확인은 proc 표 파일을 열지 않는다', () => {
  const src = readFileSync(fileURLToPath(import.meta.url), 'utf8');
  const procTable = ['/proc', 'net', 'tcp'].join('/');
  assert.equal(src.includes(procTable), false);
});

function freePort() {
  return new Promise((resolve, reject) => {
    const server = net.createServer();
    server.listen(0, '127.0.0.1', () => {
      const { port } = server.address();
      server.close((err) => (err ? reject(err) : resolve(port)));
    });
  });
}

function canConnect(host, port) {
  return new Promise((resolve) => {
    const socket = net.connect({ host, port });
    const done = (ok) => {
      socket.destroy();
      resolve(ok);
    };
    socket.setTimeout(500, () => done(false));
    socket.once('connect', () => done(true));
    socket.once('error', () => done(false));
  });
}

function externalIpv4() {
  for (const addrs of Object.values(networkInterfaces())) {
    for (const addr of addrs ?? []) {
      if (addr.family === 'IPv4' && !addr.internal) return addr.address;
    }
  }
  return null;
}

function alive(pid) {
  if (!pid) return false;
  try {
    process.kill(Number(pid), 0);
    return true;
  } catch {
    return false;
  }
}

function fakeWeb() {
  const dir = mkdtempSync(join(tmpdir(), 'garlic-verify-web-'));
  const bin = join(dir, 'node_modules', '.bin');
  mkdirSync(bin, { recursive: true });
  writeFileSync(join(dir, 'package.json'), '{ "type": "module" }\n');
  const vite = join(bin, 'vite');
  writeFileSync(
    vite,
    `#!/usr/bin/env node
import { createServer } from 'node:http';
import { writeFileSync } from 'node:fs';
const args = process.argv.slice(2);
const host = args[args.indexOf('--host') + 1];
const port = Number(args[args.indexOf('--port') + 1]);
if (process.env.GARLIC_VERIFY_ARGV_FILE) {
  writeFileSync(process.env.GARLIC_VERIFY_ARGV_FILE, JSON.stringify({ host, port }));
}
if (process.env.GARLIC_VERIFY_FAKE_VITE === 'exit') process.exit(1);
if (process.env.GARLIC_VERIFY_FAKE_VITE === 'hang') {
  setInterval(() => {}, 1000);
} else {
  const delay = Number(process.env.GARLIC_VERIFY_LISTEN_DELAY_MS || 0);
  setTimeout(() => {
    createServer((req, res) => {
      res.writeHead(200, { 'content-type': 'text/html' });
      res.end('<!doctype html><div id="root">garlic service</div>');
    }).listen(port, host);
  }, delay);
}
`,
  );
  chmodSync(vite, 0o755);
  return dir;
}

function serveStatus(port, status) {
  return spawn(
    process.execPath,
    ['-e', `const http=require('node:http'); http.createServer((q,s)=>{s.writeHead(${status}); s.end('x');}).listen(${port}, '127.0.0.1');`],
    { stdio: 'ignore' },
  );
}

async function waitStatus(port, status) {
  for (let i = 0; i < 50; i++) {
    try {
      const response = await fetch(`http://127.0.0.1:${port}/`);
      if (response.status === status) return;
    } catch {}
    await new Promise((resolve) => setTimeout(resolve, 20));
  }
  throw new Error(`nothing returned HTTP ${status} on ${port}`);
}

describe('control-garlic launch', { concurrency: 1 }, () => {
  const webs = [];
  const children = [];

  after(() => {
    for (const child of children) child.kill();
    for (const dir of webs) rmSync(dir, { recursive: true, force: true });
    rmSync(activeFile, { force: true });
    rmSync(lockDir, { recursive: true, force: true });
  });

  function env(extra) {
    const id = `test-${process.pid}-${Date.now()}-${Math.floor(Math.random() * 1000)}`;
    const web = fakeWeb();
    webs.push(web);
    return {
      ...process.env,
      GARLIC_VERIFY_RUN_ID: id,
      GARLIC_VERIFY_WEB: web,
      GARLIC_VERIFY_ACTIVE: activeFile,
      GARLIC_VERIFY_LOCK: lockDir,
      GARLIC_VERIFY_READY_TRIES: '4',
      ...extra,
      id,
    };
  }

  function launch(runEnv) {
    const { id, ...spawnEnv } = runEnv;
    return { id, result: spawnSync(control, ['launch'], { env: spawnEnv, encoding: 'utf8' }) };
  }

  function stop(runEnv) {
    const { id, ...spawnEnv } = runEnv;
    spawnSync(control, ['cleanup'], { env: spawnEnv, encoding: 'utf8' });
    const pidfile = `/tmp/garlic-verify-${id}/vite.pid`;
    if (existsSync(pidfile)) {
      const pid = Number(readFileSync(pidfile, 'utf8'));
      if (alive(pid)) process.kill(pid, 'SIGKILL');
    }
  }

  test('404를 주는 포트는 비어 있지 않다고 보고 띄우지 않는다', async () => {
    const port = await freePort();
    const child = serveStatus(port, 404);
    children.push(child);
    await waitStatus(port, 404);
    const argvFile = join(tmpdir(), `garlic-argv-${port}.json`);
    rmSync(argvFile, { force: true });
    const runEnv = env({
      GARLIC_VERIFY_PORT: String(port),
      GARLIC_VERIFY_ARGV_FILE: argvFile,
      GARLIC_VERIFY_FAKE_VITE: 'exit',
    });
    try {
      const { id, result } = launch(runEnv);
      assert.notEqual(result.status, 0, result.stdout);
      assert.match(result.stderr, new RegExp(`port ${port} already answers \\(HTTP 404\\)`));
      assert.equal(existsSync(argvFile), false);
      const active = existsSync(activeFile) ? readFileSync(activeFile, 'utf8').trim() : '';
      assert.notEqual(active, id);
    } finally {
      stop(runEnv);
      child.kill();
    }
  });

  test('준비되지 않으면 띄운 프로세스를 죽이고 active를 지운다', async () => {
    const port = await freePort();
    const runEnv = env({
      GARLIC_VERIFY_PORT: String(port),
      GARLIC_VERIFY_FAKE_VITE: 'hang',
      GARLIC_VERIFY_READY_TRIES: '2',
    });
    try {
      const { id, result } = launch(runEnv);
      assert.notEqual(result.status, 0, result.stderr);
      assert.match(result.stderr, /did not become ready/);
      const started = result.stdout.match(/detached pid=(\d+)/);
      assert.ok(started, result.stdout);
      assert.equal(alive(Number(started[1])), false);
      const active = existsSync(activeFile) ? readFileSync(activeFile, 'utf8').trim() : '';
      assert.notEqual(active, id);
    } finally {
      stop(runEnv);
    }
  });

  test('Vite는 127.0.0.1에만 연다', async () => {
    const port = await freePort();
    const argvFile = join(tmpdir(), `garlic-bind-${port}.json`);
    rmSync(argvFile, { force: true });
    const runEnv = env({
      GARLIC_VERIFY_PORT: String(port),
      GARLIC_VERIFY_ARGV_FILE: argvFile,
    });
    try {
      const { result } = launch(runEnv);
      assert.equal(result.status, 0, `${result.stderr}\n${result.stdout}`);
      const recorded = JSON.parse(readFileSync(argvFile, 'utf8'));
      assert.equal(recorded.host, '127.0.0.1');
      assert.equal(await canConnect('127.0.0.1', port), true);
      const other = externalIpv4();
      if (other) assert.equal(await canConnect(other, port), false);
    } finally {
      stop(runEnv);
    }
  });

  test('한 포트를 동시에 띄우면 서버 프로세스는 하나만 생긴다', async () => {
    const port = await freePort();
    const argvA = join(tmpdir(), `race-a-${port}.json`);
    const argvB = join(tmpdir(), `race-b-${port}.json`);
    rmSync(argvA, { force: true });
    rmSync(argvB, { force: true });
    const common = {
      GARLIC_VERIFY_PORT: String(port),
      GARLIC_VERIFY_LISTEN_DELAY_MS: '1000',
      GARLIC_VERIFY_READY_TRIES: '20',
    };
    const envA = env({ ...common, GARLIC_VERIFY_ARGV_FILE: argvA });
    const envB = env({ ...common, GARLIC_VERIFY_ARGV_FILE: argvB });
    const run = (runEnv) => {
      const { id, ...spawnEnv } = runEnv;
      const child = spawn(control, ['launch'], { env: spawnEnv });
      children.push(child);
      let stdout = '';
      let stderr = '';
      child.stdout.on('data', (chunk) => {
        stdout += chunk;
      });
      child.stderr.on('data', (chunk) => {
        stderr += chunk;
      });
      return new Promise((resolve) => {
        const timer = setTimeout(() => {
          child.kill('SIGKILL');
          resolve({ id, status: null, stdout, stderr });
        }, 15000);
        child.on('close', (status) => {
          clearTimeout(timer);
          resolve({ id, status, stdout, stderr });
        });
      });
    };
    try {
      const [a, b] = await Promise.all([run(envA), run(envB)]);
      const started = Number(existsSync(argvA)) + Number(existsSync(argvB));
      assert.equal(started, 1, JSON.stringify({ a, b, started }));
    } finally {
      stop(envA);
      stop(envB);
    }
  });
});

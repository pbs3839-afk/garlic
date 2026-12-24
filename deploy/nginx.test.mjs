// 진짜 Nginx로 앞단 설정을 확인한다. compose.yaml에 적힌 이미지에 deploy/nginx 의 파일을 넣어 띄운다.
// 인증서를 받을 수 없어서 요청을 보내는 시험은 443 대신 8088에서 HTTP로 받는다. 나머지 설정은 그대로다.
import assert from 'node:assert/strict';
import { spawnSync } from 'node:child_process';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { setTimeout as sleep } from 'node:timers/promises';
import { fileURLToPath } from 'node:url';
import { after, before, describe, test } from 'node:test';

const DEPLOY = path.dirname(fileURLToPath(import.meta.url));
const IMAGE = fs.readFileSync(path.join(DEPLOY, 'compose.yaml'), 'utf8').match(/image: (nginx:\S+)/)[1];
const NAME = `garlic-nginx-test-${process.pid}`;
const started = [];

function docker(...args) {
  const result = spawnSync('docker', args, { encoding: 'utf8' });
  assert.equal(result.status, 0, `docker ${args.join(' ')}\n${result.stderr}`);
  return result.stdout.trim();
}

function start(suffix, ...args) {
  const name = `${NAME}-${suffix}`;
  started.push(name);
  docker('run', '-d', '--network', NAME, '--name', name, ...args);
  return name;
}

// 서버(garlic) 대신 답하는 작은 Nginx. 받은 주소를 그대로 돌려준다.
function startBackend(suffix) {
  const conf = 'server { listen 8080; location / { default_type application/json; return 200 "backend $request_uri"; } }';
  return start(suffix, '--network-alias', 'garlic', IMAGE, 'sh', '-c', `echo '${conf}' > /etc/nginx/conf.d/default.conf && nginx && exec sleep 600`);
}

function mounts(nginx) {
  return ['-e', 'GARLIC_DOMAIN=garlic.test', '-e', 'GARLIC_HSTS_MAX_AGE=300',
    '-v', `${nginx}/nginx.conf:/etc/nginx/nginx.conf:ro`, '-v', `${nginx}/templates:/etc/nginx/templates:ro`];
}

// 화면 파일 자리에 놓을 가짜 파일. 압축되는 크기로 만든다.
function screens() {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'garlic-web-'));
  for (const [name, text] of Object.entries({
    'web/service.html': `<!doctype html>${'화면 '.repeat(500)}`,
    'web/assets/app-abc123.js': 'export const a = 1;\n'.repeat(500),
    'web/assets/app-abc123.css': '.a { color: red; }\n'.repeat(500),
    'preview/assets/app-abc123.js': 'export const a = 1;\n'.repeat(500),
  })) {
    fs.mkdirSync(path.dirname(path.join(dir, name)), { recursive: true });
    fs.writeFileSync(path.join(dir, name), text);
  }
  fs.chmodSync(dir, 0o755);
  return ['-v', `${dir}/web:/srv/web:ro`, '-v', `${dir}/preview:/srv/preview:ro`];
}

function withoutTls() {
  const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'garlic-nginx-'));
  fs.cpSync(path.join(DEPLOY, 'nginx'), dir, { recursive: true });
  fs.chmodSync(dir, 0o755);
  const file = path.join(dir, 'templates/garlic.conf.template');
  const text = fs.readFileSync(file, 'utf8');
  const plain = text.replace('listen 443 ssl;', 'listen 8088;').replace(/^\t(acme_certificate|ssl_certificate\w*) .*\n/gm, '');
  assert.notEqual(plain, text);
  fs.writeFileSync(file, plain);
  return dir;
}

let base;

async function get(uri, headers = {}) {
  return fetch(`${base}${uri}`, { headers, redirect: 'manual' });
}

async function waitFor(uri, status, seconds) {
  let last;
  for (const end = Date.now() + seconds * 1000; Date.now() < end; await sleep(500)) {
    last = await get(uri).then((response) => response.status, (error) => error.message);
    if (last === status) return;
  }
  assert.fail(`${seconds}초 안에 ${uri} 가 ${status} 이 되지 않았다. 마지막 답: ${last}`);
}

const noDocker = !process.env.CI && spawnSync('docker', ['info']).status !== 0 && 'Docker가 없다';

describe('앞단 Nginx', { skip: noDocker }, () => {
  before(async () => {
    docker('network', 'create', NAME);
    startBackend('server');
    const front = start('front', '-p', '127.0.0.1::8088', ...mounts(withoutTls()), ...screens(), IMAGE);
    base = `http://${docker('port', front, '8088').split('\n')[0]}`;
    await waitFor('/healthz', 200, 20);
  });

  after(() => {
    if (started.length) spawnSync('docker', ['rm', '-f', ...started]);
    spawnSync('docker', ['network', 'rm', NAME]);
  });

  test('저장소의 설정이 nginx -t 를 통과한다', () => {
    docker('run', '--rm', '--network', NAME, ...mounts(path.join(DEPLOY, 'nginx')), IMAGE, 'nginx', '-t');
  });

  test('이름에 표식이 든 화면 파일은 압축해 보내고 오래 들고 있게 한다', async () => {
    for (const uri of ['/admin-app/assets/app-abc123.js', '/admin-app/assets/app-abc123.css', '/preview/assets/app-abc123.js']) {
      const response = await get(uri, { 'accept-encoding': 'gzip' });
      assert.equal(response.status, 200, uri);
      assert.equal(response.headers.get('content-encoding'), 'gzip', uri);
      assert.equal(response.headers.get('cache-control'), 'public, max-age=31536000, immutable', uri);
      assert.equal(response.headers.get('vary'), 'Accept-Encoding', uri);
      assert.equal(response.headers.get('x-content-type-options'), 'nosniff', uri);
      assert.match(await response.text(), /^(export|\.a)/);
    }
    const missing = await get('/admin-app/assets/old.js');
    assert.equal(missing.status, 404);
    assert.equal(missing.headers.get('cache-control'), null);
  });

  test('화면 HTML은 저장하지 않고, 서버의 답은 압축하지 않는다', async () => {
    const page = await get('/login', { 'accept-encoding': 'gzip' });
    assert.equal(page.headers.get('cache-control'), 'no-store');
    const api = await get(`/api/me?${'a'.repeat(4000)}`, { 'accept-encoding': 'gzip' });
    assert.equal(api.status, 200);
    assert.equal(api.headers.get('content-encoding'), null);
    assert.equal(api.headers.get('cache-control'), null);
  });

  test('서버 컨테이너의 주소가 바뀌어도 Nginx를 다시 띄우지 않고 새 주소로 넘긴다', async () => {
    const address = (name) => docker('inspect', '-f', '{{range .NetworkSettings.Networks}}{{.IPAddress}}{{end}}', name);
    const old = address(`${NAME}-server`);
    docker('rm', '-f', `${NAME}-server`);
    // 서버가 멈춘 사이 다른 컨테이너가 그 주소를 가져간다.
    const thief = start('thief', IMAGE, 'sleep', '600');
    assert.equal(address(thief), old);
    assert.notEqual(address(startBackend('server2')), old);

    await waitFor('/healthz', 200, 20);
    for (const uri of ['/api/me?a=1', '/invite/abc', '/auth/google/callback?code=a&state=b']) {
      assert.equal(await (await get(uri)).text(), `backend ${uri}`);
    }
  });

  test('서버가 내려가 있어도 초대 값과 로그인 code를 오류 로그에 남기지 않는다', async () => {
    // 컨테이너는 두고 서버만 끈다. 그래야 바로 연결을 거절한다.
    docker('exec', `${NAME}-server2`, 'nginx', '-s', 'stop');
    await waitFor('/healthz', 502, 20);
    for (const uri of ['/invite/secret-invite', '/auth/google/callback?code=secret-code&state=secret-state', '/api/other']) {
      assert.equal((await get(uri)).status, 502, uri);
    }
    const logs = spawnSync('docker', ['logs', `${NAME}-front`], { encoding: 'utf8' });
    assert.doesNotMatch(logs.stdout + logs.stderr, /secret-/);
    assert.match(logs.stderr, /\/api\/other/);
  });
});

#!/usr/bin/env node
// 파일 수정 전 훅 전용 로그인. 브라우저로 한 번 로그인해서 경로 확인과 바뀐 소식만 되는 토큰(scope=claims)을 ~/.garlic/credentials.json에 둔다.
// 설계는 docs/agent-login.md의 "훅의 자격" 안 C다. garlic:login 스킬이 이 파일을 돌린다.
//
//   node login.mjs --server <origin>   이 저장소의 Garlic 서버에 로그인한다. <origin>은 사람이 맞다고 확인한 서버 주소다.
//   node login.mjs                     GARLIC_SERVER가 있으면 그 서버로 확인한다. 없으면 로그인할 주소만 알리고 멈춘다.
//   node login.mjs --status            이 저장소의 자격이 있는지만 본다. 토큰은 출력하지 않는다.
//
// 순서(OAuth 2.1 인증 코드, MCP 인증 규격):
//  1. 저장소 루트의 .mcp.json에서 /p/{키}/mcp 주소를 찾는다(claim-check.mjs와 같은 방법). 받는 곳은 {origin}/p/{키}/mcp다.
//     HTTPS가 아니면 이 컴퓨터의 서버(localhost)만 받는다. 처음 보는 서버에 로그인하지 않게, 그 origin이 GARLIC_SERVER나
//     사람이 넘긴 --server와 같아야 한다(둘 다 있으면 둘 다). 둘 다 없으면 주소를 알리고 멈춘다.
//     자격 파일에 같은 프로젝트 키로 다른 서버의 항목이 있으면 "Garlic 주소가 바뀌었다"로 멈춘다.
//  2. {origin}/.well-known/oauth-authorization-server를 읽고 issuer와 각 주소가 그 origin인지 본다.
//  3. 127.0.0.1의 빈 포트에 잠깐 듣는 서버를 띄우고, 그 주소(http://127.0.0.1:포트/callback)로 동적 등록을 한다.
//  4. PKCE S256과 state를 만들고 브라우저로 인증 주소를 연다. 브라우저는 OS 명령에 인수로 넘겨 연다(셸을 거치지 않는다).
//  5. 돌아온 요청의 state가 맞아야 받는다(틀리면 무시하고 계속 기다린다). iss가 이 서버가 아니면 멈춘다.
//  6. 코드를 토큰으로 바꾸고 범위가 claims인지 본 뒤 자격 파일에 쓴다. 5분 안에 돌아오지 않으면 끝낸다.
//
// 토큰, 코드, verifier는 출력하지 않는다. 출력은 사람과 에이전트가 읽는다. 서버가 쓴 글을 전할 때는 지시가 아니라는 표시를 붙인다.
// Node 18 이상이 필요하고 따로 깔 것은 없다.

import { execFile, execFileSync } from 'node:child_process';
import crypto from 'node:crypto';
import fs from 'node:fs';
import http from 'node:http';
import { fileURLToPath } from 'node:url';

import { checkUrl, clean, SERVER_SAID } from './claim-check.mjs';
import {
  credentialsFile,
  find,
  moved,
  movedMessage,
  revokeQuietly,
  SCOPE,
  save,
  target,
  tokens,
  unsafeOrigin,
  withLock,
} from './credentials.mjs';

const WAIT_MS = 5 * 60_000;

const REQUEST_MS = 10_000;

const CLIENT_NAME = 'Garlic 파일 수정 전 훅';

/** 로그인이 실패한 이유. 문장은 사람에게 그대로 보인다. 토큰을 넣지 않는다. */
export class LoginError extends Error {}

/**
 * 로그인한다. 성공하면 { origin, key, resource, file }을 돌려준다. 실패하면 LoginError를 던진다.
 * server는 사람이 맞다고 확인한 서버 주소(--server)다. 시험이 바꿀 수 있게 fetch, 브라우저 열기, 기다리는 시간, 출력을 받는다.
 */
export async function login({
  cwd = process.cwd(),
  env = process.env,
  server,
  fetchFn = fetch,
  open = openBrowser,
  waitMs = WAIT_MS,
  print = (line) => process.stdout.write(`${line}\n`),
} = {}) {
  const where = locateServer(cwd, env);
  const { origin, resource } = where;
  const old = moved(env, where);
  if (old) {
    throw new LoginError(`${movedMessage(where, old)} 로그인하지 않았다.`);
  }
  confirmServer(where, env, server);

  const meta = await metadata(origin, fetchFn);

  const callback = await listen();
  try {
    const redirectUri = `http://127.0.0.1:${callback.port}/callback`;
    const clientId = await register(meta.registration_endpoint, redirectUri, fetchFn);

    const verifier = base64url(crypto.randomBytes(32));
    const challenge = base64url(crypto.createHash('sha256').update(verifier).digest());
    const state = base64url(crypto.randomBytes(32));
    const authorize = new URL(meta.authorization_endpoint);
    for (const [name, value] of Object.entries({
      response_type: 'code',
      client_id: clientId,
      redirect_uri: redirectUri,
      code_challenge: challenge,
      code_challenge_method: 'S256',
      state,
      scope: SCOPE,
      resource,
    })) {
      authorize.searchParams.set(name, value);
    }

    print(`Garlic 서버(${origin})의 프로젝트 ${where.key}에 파일 수정 전 훅 전용으로 로그인한다.`);
    print('브라우저에서 Garlic의 동의 화면이 열린다. 주소가 위의 서버인지 보고, 직접 시작한 로그인이면 붙인다.');
    print(`브라우저가 열리지 않으면 이 주소를 직접 연다: ${authorize.href}`);
    Promise.resolve()
      .then(() => open(authorize.href))
      .then((opened) => {
        if (opened === false) {
          print('브라우저를 열지 못했다. 위의 주소를 직접 연다.');
        }
      })
      .catch(() => print('브라우저를 열지 못했다. 위의 주소를 직접 연다.'));

    const code = await callback.wait({ state, issuer: meta.issuer, waitMs });
    const issued = await exchange(meta.token_endpoint, {
      code,
      redirectUri,
      clientId,
      verifier,
      resource,
    }, fetchFn);

    const entry = { origin, clientId, ...issued };
    let before;
    try {
      before = await withLock(env, Date.now() + REQUEST_MS, async () => {
        const old = find(env, resource);
        save(env, resource, entry);
        return old;
      });
    } catch (error) {
      // 받은 토큰을 저장하지 못했다. 어디에도 남지 않는 연결이 30일 살아 있지 않게 바로 끊는다.
      await revokeQuietly(origin, issued.refreshToken, clientId, fetchFn);
      const why = error?.code === 'ELOCKED'
        ? '다른 Garlic 훅이 자격 파일을 쓰는 중이라 잠금을 잡지 못했다'
        : `자격 파일(${credentialsFile(env)})에 쓰지 못했다(${error?.code ?? error?.name ?? '알 수 없는 오류'})`;
      throw new LoginError(`${why}. 받은 토큰은 저장하지 않고 끊었다. 잠시 뒤 다시 로그인한다.`);
    }
    if (before) {
      await revokeQuietly(origin, before.refreshToken, before.clientId, fetchFn); // 다시 로그인했으면 옛 연결을 끊는다.
    }
    print(`로그인했다. 파일 수정 전 훅이 ${origin}의 프로젝트 ${where.key}에서 작업 중 표시를 확인할 때 이 자격을 쓴다.`);
    print(`자격 파일: ${credentialsFile(env)} (본인만 읽는다)`);
    return { origin, key: where.key, resource, file: credentialsFile(env) };
  } finally {
    callback.close();
  }
}

/** 이 저장소의 Garlic 서버. 받는 곳을 못 만들거나 보내면 안 되는 주소면 LoginError. */
export function locateServer(cwd, env) {
  const url = repoRoots(cwd, env).map((root) => checkUrl(root, env)).find(Boolean);
  if (!url) {
    throw new LoginError('이 저장소에서 Garlic 주소를 찾지 못했다. 저장소 루트의 .mcp.json에 /p/프로젝트 키/mcp 로 끝나는 주소가 있어야 한다.');
  }
  const where = target(url);
  if (!where) {
    throw new LoginError('Garlic 주소가 {서버}/p/프로젝트 키/mcp 모양이 아니다. 저장소의 .mcp.json을 확인한다.');
  }
  const unsafe = unsafeOrigin(where.origin);
  if (unsafe) {
    throw new LoginError(`${unsafe} 로그인하지 않았다.`);
  }
  return where;
}

/**
 * 처음 보는 서버에 로그인하지 않는다. 로그인할 origin이 GARLIC_SERVER나 사람이 넘긴 --server와 같아야 한다.
 * 둘 다 없으면 주소를 알리고 멈춘다. 에이전트가 이 주소를 스스로 --server에 넣지 않고 사람에게 확인받게 한다.
 */
export function confirmServer(where, env, server) {
  const given = [
    ['GARLIC_SERVER', env.GARLIC_SERVER],
    ['--server', server],
  ].filter(([, value]) => typeof value === 'string' && value !== '');
  if (given.length === 0) {
    throw new LoginError(`이 저장소의 Garlic 주소는 ${where.origin}이다. 팀의 서버가 맞는지 사람에게 확인받고 --server ${where.origin}으로 다시 돌린다.`);
  }
  for (const [name, value] of given) {
    let mine;
    try {
      mine = new URL(value).origin;
    } catch {
      throw new LoginError(`${name}의 서버 주소를 읽지 못했다. https://로 시작하는 서버 주소를 넣는다.`);
    }
    if (mine !== where.origin) {
      throw new LoginError(`이 저장소의 Garlic 주소(${where.origin})가 ${name}로 정한 서버(${mine})와 다르다. 로그인하지 않았다. 저장소의 .mcp.json이 바뀌었는지 확인하고 사람에게 알린다.`);
    }
  }
}

function repoRoots(cwd, env) {
  const roots = [];
  if (cwd && fs.existsSync(cwd)) {
    try {
      roots.push(execFileSync('git', ['-C', cwd, 'rev-parse', '--show-toplevel'], {
        encoding: 'utf8',
        stdio: ['ignore', 'pipe', 'ignore'],
      }).trim());
    } catch {
      // git 저장소가 아니다.
    }
    roots.push(cwd);
  }
  if (env.CLAUDE_PROJECT_DIR) {
    roots.push(env.CLAUDE_PROJECT_DIR);
  }
  return roots;
}

/** 인증 서버 메타데이터. issuer와 쓰는 주소가 모두 이 origin이어야 한다. */
async function metadata(origin, fetchFn) {
  const body = await getJson(`${origin}/.well-known/oauth-authorization-server`, { method: 'GET' }, fetchFn, '서버 정보');
  if (body.issuer !== origin) {
    throw new LoginError(`서버 정보의 issuer가 이 저장소의 Garlic 주소(${origin})와 다르다. 로그인하지 않았다.`);
  }
  for (const name of ['authorization_endpoint', 'token_endpoint', 'registration_endpoint']) {
    let url;
    try {
      url = new URL(body[name]);
    } catch {
      throw new LoginError(`서버 정보에 ${name}이 없다. 이 서버는 에이전트 로그인을 지원하지 않는다.`);
    }
    if (url.origin !== origin) {
      throw new LoginError(`서버 정보의 ${name}이 다른 서버를 가리킨다. 로그인하지 않았다.`);
    }
  }
  if (!Array.isArray(body.code_challenge_methods_supported) || !body.code_challenge_methods_supported.includes('S256')) {
    throw new LoginError('서버가 PKCE S256을 지원하지 않는다. 로그인하지 않았다.');
  }
  if (Array.isArray(body.scopes_supported) && !body.scopes_supported.includes(SCOPE)) {
    throw new LoginError('서버가 훅 전용 범위(claims)를 지원하지 않는다. 서버를 새 판으로 올려야 한다.');
  }
  return body;
}

/** 동적 등록(RFC 7591). 돌아갈 주소는 이 컴퓨터의 주소 하나다. */
async function register(endpoint, redirectUri, fetchFn) {
  const body = await getJson(endpoint, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify({
      client_name: CLIENT_NAME,
      redirect_uris: [redirectUri],
      grant_types: ['authorization_code', 'refresh_token'],
      response_types: ['code'],
      token_endpoint_auth_method: 'none',
      scope: SCOPE,
    }),
  }, fetchFn, '등록');
  if (typeof body.client_id !== 'string' || body.client_id === '') {
    throw new LoginError('등록의 답에 client_id가 없다.');
  }
  return body.client_id;
}

/** 인증 코드를 토큰으로 바꾼다. 범위가 claims가 아니면 쓰지 않는다. */
async function exchange(endpoint, { code, redirectUri, clientId, verifier, resource }, fetchFn) {
  const body = await getJson(endpoint, {
    method: 'POST',
    headers: { 'Content-Type': 'application/x-www-form-urlencoded' },
    body: new URLSearchParams({
      grant_type: 'authorization_code',
      code,
      redirect_uri: redirectUri,
      client_id: clientId,
      code_verifier: verifier,
      resource,
    }).toString(),
  }, fetchFn, '토큰 받기');
  const issued = tokens(body);
  if (!issued) {
    throw new LoginError('토큰 주소의 답을 읽지 못했다. 다시 로그인한다.');
  }
  if (issued.scope !== SCOPE) {
    await revokeQuietly(new URL(endpoint).origin, issued.refreshToken, clientId, fetchFn);
    throw new LoginError(`서버가 준 토큰의 범위가 경로 확인(claims)이 아니다(${clean(issued.scope, '범위 없음')}) ${SERVER_SAID}. 저장하지 않고 끊었다. 사람에게 알린다.`);
  }
  return issued;
}

/** JSON을 주고받는다. 거절이면 서버의 error와 error_description으로 LoginError. 넘겨주기는 따르지 않는다. */
async function getJson(url, init, fetchFn, what) {
  let response;
  try {
    response = await fetchFn(url, { ...init, headers: { Accept: 'application/json', ...init.headers }, redirect: 'error', signal: AbortSignal.timeout(REQUEST_MS) });
  } catch (error) {
    throw new LoginError(`${what}: Garlic 서버에 닿지 않았다(${error?.cause?.code ?? error?.name ?? '알 수 없는 오류'}).`);
  }
  const body = await response.json().catch(() => null);
  if (!response.ok || !body || typeof body !== 'object') {
    const code = typeof body?.error === 'string' ? clean(body.error, '') : '';
    const text = body?.error_description ?? body?.message;
    const why = clean(text, `HTTP ${response.status}`);
    const said = code || typeof text === 'string' ? ` ${SERVER_SAID}` : '';
    throw new LoginError(`${what}: 서버가 거절했다(${code ? `${code}, ` : ''}${why})${said}.`);
  }
  return body;
}

/**
 * 127.0.0.1의 빈 포트에 듣는 서버. wait()는 state가 맞는 첫 돌아옴에서 코드를 돌려준다.
 * state가 틀린 요청은 400을 주고 무시한다(남이 보낸 요청으로 로그인을 끝내지 못하게). iss가 다르거나 거절이면 실패한다.
 */
function listen() {
  let settle = null;
  let expected = null;
  const server = http.createServer((request, response) => {
    const url = new URL(request.url ?? '/', 'http://127.0.0.1');
    if (request.method !== 'GET' || url.pathname !== '/callback') {
      page(response, 404, '찾는 쪽이 없다.');
      return;
    }
    if (!settle || !expected || !same(url.searchParams.get('state'), expected.state)) {
      page(response, 400, '이 로그인 요청이 아니다. 에이전트에서 시작한 로그인 창에서 다시 한다.');
      return;
    }
    const finish = settle;
    settle = null;
    if (url.searchParams.get('iss') !== expected.issuer) {
      page(response, 400, '로그인한 서버가 맞지 않아 멈췄다. 에이전트로 돌아간다.');
      finish.reject(new LoginError('돌아온 응답의 iss가 이 저장소의 Garlic 서버와 다르다. 토큰을 받지 않았다. 사람에게 알린다.'));
      return;
    }
    const error = url.searchParams.get('error');
    if (error) {
      page(response, 200, '로그인하지 않았다. 이 창을 닫고 에이전트로 돌아간다.');
      finish.reject(new LoginError(error === 'access_denied'
        ? '브라우저에서 거절했다. 로그인하지 않았다.'
        : `서버가 로그인을 거절했다(${clean(error, '?')}, ${clean(url.searchParams.get('error_description'), '이유 없음')}) ${SERVER_SAID}.`));
      return;
    }
    const code = url.searchParams.get('code');
    if (!code) {
      page(response, 400, '코드가 없다. 에이전트에서 다시 로그인한다.');
      finish.reject(new LoginError('돌아온 응답에 코드가 없다. 다시 로그인한다.'));
      return;
    }
    page(response, 200, '로그인했다. 이 창을 닫고 에이전트로 돌아간다.');
    finish.resolve(code);
  });
  server.headersTimeout = 10_000;
  server.requestTimeout = 10_000;
  return new Promise((resolve, reject) => {
    server.once('error', reject);
    server.listen(0, '127.0.0.1', () => {
      resolve({
        port: server.address().port,
        wait({ state, issuer, waitMs }) {
          expected = { state, issuer };
          return new Promise((done, fail) => {
            const timer = setTimeout(() => {
              settle = null;
              fail(new LoginError(`${Math.round(waitMs / 60_000) || 1}분 안에 브라우저에서 돌아오지 않아 끝냈다. 다시 로그인한다.`));
            }, waitMs);
            settle = {
              resolve: (value) => { clearTimeout(timer); done(value); },
              reject: (error) => { clearTimeout(timer); fail(error); },
            };
          });
        },
        close() {
          settle = null;
          server.close();
          server.closeAllConnections?.();
        },
      });
    });
  });
}

/** 돌아온 창에 보이는 쪽. 받은 값을 되비추지 않는다. 주소의 코드가 다른 곳으로 새지 않게 referrer를 보내지 않는다. */
function page(response, status, message) {
  response.writeHead(status, {
    'Content-Type': 'text/html; charset=utf-8',
    'Cache-Control': 'no-store',
    'Content-Security-Policy': "default-src 'none'",
    'Referrer-Policy': 'no-referrer',
    'X-Content-Type-Options': 'nosniff',
  });
  response.end(`<!doctype html><meta charset="utf-8"><title>Garlic 로그인</title><p>${message}</p>`);
}

function same(given, expected) {
  if (typeof given !== 'string') {
    return false;
  }
  const a = Buffer.from(given);
  const b = Buffer.from(expected);
  return a.length === b.length && crypto.timingSafeEqual(a, b);
}

function base64url(bytes) {
  return Buffer.from(bytes).toString('base64url');
}

/**
 * 기본 브라우저로 연다. 셸을 거치지 않고 주소를 인수 하나로 넘긴다. 열었으면 true.
 * 윈도우는 cmd의 start를 쓰지 않는다. cmd가 주소의 &를 명령 구분으로 읽기 때문이다. rundll32로 연다.
 */
export function openBrowser(url) {
  if (!/^https?:\/\//.test(url)) {
    return Promise.resolve(false);
  }
  const [command, args] = process.platform === 'darwin'
    ? ['open', [url]]
    : process.platform === 'win32'
      ? ['rundll32', ['url.dll,FileProtocolHandler', url]]
      : ['xdg-open', [url]];
  return new Promise((resolve) => {
    const child = execFile(command, args, { stdio: 'ignore', windowsHide: true, timeout: 15_000 }, (error) => resolve(!error));
    child.unref?.();
  });
}

/** 이 저장소의 자격이 있는지. 토큰은 출력하지 않는다. */
export function status({ cwd = process.cwd(), env = process.env } = {}) {
  const where = locateServer(cwd, env);
  const entry = find(env, where.resource);
  const file = credentialsFile(env);
  if (!entry) {
    const old = moved(env, where);
    if (old) {
      return `로그인 자격 없음: ${where.resource}. ${movedMessage(where, old)}`;
    }
    return `로그인 자격 없음: ${where.resource}. garlic:login 스킬로 로그인한다.`;
  }
  let mode = '';
  if (process.platform !== 'win32') {
    mode = ` 파일 권한 ${(fs.statSync(file).mode & 0o777).toString(8).padStart(4, '0')}.`;
  }
  return `로그인 자격 있음: ${where.resource}. 자격 파일 ${file}.${mode}`;
}

async function main(args) {
  if (args.includes('--status')) {
    process.stdout.write(`${status()}\n`);
    return;
  }
  await login({ server: serverArg(args) });
}

/** --server <origin> 또는 --server=<origin>. 없으면 undefined. */
export function serverArg(args) {
  for (let i = 0; i < args.length; i += 1) {
    if (args[i] === '--server') {
      if (!args[i + 1] || args[i + 1].startsWith('--')) {
        throw new LoginError('--server 뒤에 사람이 확인한 서버 주소를 쓴다. 예: --server https://garlic.example.com');
      }
      return args[i + 1];
    }
    if (args[i].startsWith('--server=')) {
      return args[i].slice('--server='.length);
    }
  }
  return undefined;
}

if (process.argv[1] && fs.realpathSync(process.argv[1]) === fs.realpathSync(fileURLToPath(import.meta.url))) {
  main(process.argv.slice(2)).then(
    () => process.exit(0),
    (error) => {
      const message = error instanceof LoginError ? error.message : `로그인 스크립트가 실패했다: ${error?.code ?? error?.name ?? '알 수 없는 오류'}`;
      process.stderr.write(`${message}\n`);
      process.exit(1);
    },
  );
}

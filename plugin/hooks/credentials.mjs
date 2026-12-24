// 훅 전용 로그인의 자격 파일(~/.garlic/credentials.json)을 읽고 쓰고, 접근 토큰을 갱신한다.
// 로그인 스크립트(login.mjs)와 파일 수정 전 훅(claim-check.mjs)이 같이 쓴다. 설계는 docs/agent-login.md의 "훅의 자격" 안 C다.
//
// 파일의 모양: { "{origin}/p/{키}/mcp": { origin, clientId, refreshToken, accessToken, accessExpiresAt, scope } }
// 열쇠는 토큰의 받는 곳(resource)이다. 토큰은 열쇠의 origin(= origin 값)으로만 보낸다. 저장소의 .mcp.json이 다른 서버로
// 바뀌면 그 주소의 열쇠가 없어서 아무것도 보내지 않는다. 그래서 이 길에는 GARLIC_SERVER가 필요 없다.
//
// 폴더는 0700, 파일은 0600이다. 임시 파일에 쓰고 rename으로 바꾼다. 갱신과 쓰기는 잠금 파일로 한 번에 하나만 한다.
// 갱신 토큰은 쓸 때마다 새 값이 오고, 옛 값을 다시 쓰면 서버가 연결을 끊기 때문이다.
// 받은 범위(scope)가 정확히 claims일 때만 파일에 둔다. 넓은 토큰은 파일에 남기지 않는다.
//
// 갱신은 경로 확인의 3초 제한과 따로 REFRESH_MS(10초)를 기다린다. 응답을 못 받고 끊기면 항목을 지우지 않고 뒤의 호출에서
// 다시 갱신한다(시간 제한이면 outage.mjs가 정한 동안 쉰 뒤). 다만 서버가 그 요청을 이미 처리했으면 새 갱신 토큰은 잃은 것이다. 다음 갱신은 옛 값을 보내게 되어,
// 서버는 10초 안이면 거절만 하고(garlic.agent-login.rotation-grace) 그 뒤면 훔친 것으로 보고 연결을 끊는다. 둘 다 invalid_grant라
// 훅이 항목을 지우고 다시 로그인하라고 알린다.
// 훅 하나가 갱신까지 하면 잠금 대기(REFRESH_MS + 2초), 갱신(REFRESH_MS), 경로 확인(3초)이 이어지고, 401이면 한 번 더 한다.
// 그래서 Codex(.codex/hooks.json)와 Gemini CLI(.gemini/settings.json)의 훅 제한을 Claude Code 기본값과 같은 60초로 둔다.
// 갱신 중에 도구가 훅을 죽이면 새 갱신 토큰을 잃을 수 있어서다.
// 토큰 값은 출력, 로그, 오류 문장에 넣지 않는다.

import crypto from 'node:crypto';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';

import { noteAnswer, noteFailure, sinceOutage } from './outage.mjs';

export const LOOPBACK = ['localhost', '127.0.0.1', '[::1]'];

/**
 * 훅 전용 토큰의 범위. 서버는 이 범위의 토큰에 경로 확인(/claims/check)과 바뀐 소식(/claims/news)만 연다.
 * 소식에는 프로젝트의 항목 제목과 사람 이름이 든다. 그 밖의 도구와 API는 열지 않는다(TokenFilter).
 */
export const SCOPE = 'claims';

const PROJECT_KEY = /^[a-z0-9][a-z0-9_-]{0,39}$/;

/** 갱신 요청 하나를 기다리는 시간. 경로 확인의 3초와 따로다. */
export const REFRESH_MS = 10_000;

/** 접근 토큰이 이만큼 안 남았으면 미리 갱신한다. */
const EARLY_MS = 30_000;

/**
 * 잠금 파일이 이보다 오래 손대지 않았고 잡은 프로세스가 없으면 죽은 프로세스가 남긴 것으로 보고 지운다.
 * 잡은 쪽은 LOCK_TOUCH_MS마다 잠금 파일의 시각을 새로 해서, 갱신(REFRESH_MS)이 길어져도 남이 빼앗지 않는다.
 * 잡은 프로세스가 살아 있어도 LOCK_GIVE_UP_MS 동안 손대지 않았으면 멈춘 것으로 보고 지운다(pid가 재사용된 때 포함).
 * 정리하면 손대지 않은 지 30초(STALE_LOCK_MS)까지는 늘 기다리고, 30초~120초(LOCK_GIVE_UP_MS)는 pid가 살아 있을 때만
 * 기다리며, 120초가 넘으면 pid와 상관없이 지운다.
 * pid는 이 컴퓨터(같은 pid 이름공간) 안에서만 뜻이 있다. ~/.garlic을 다른 컨테이너나 다른 컴퓨터와 나눠 쓰면
 * 남의 pid를 이쪽에서 보지 못해 죽은 것으로 보거나(30초 뒤 빼앗음), 우연히 같은 번호의 다른 프로세스를 산 것으로 볼 수 있다.
 * 그래도 잡은 쪽은 LOCK_TOUCH_MS마다 시각을 새로 하므로, 살아 있는 잠금을 30초 안에 빼앗지는 않는다. 동작은 바꾸지 않고 한계만 적어 둔다.
 */
export const STALE_LOCK_MS = 30_000;
const LOCK_TOUCH_MS = 5_000;
const LOCK_GIVE_UP_MS = 120_000;

export function credentialsDir(env = process.env) {
  return path.join(env.HOME || env.USERPROFILE || os.homedir(), '.garlic');
}

export function credentialsFile(env = process.env) {
  return path.join(credentialsDir(env), 'credentials.json');
}

/**
 * 경로 확인 주소에서 받는 곳을 만든다. 주소가 {origin}/p/{키}/claims/check 모양일 때만 된다. 아니면 null.
 * 돌려주는 checkUrl은 받는 곳의 origin으로 다시 만든 것이다.
 */
export function target(checkUrl) {
  let url;
  try {
    url = new URL(checkUrl);
  } catch {
    return null;
  }
  if ((url.protocol !== 'https:' && url.protocol !== 'http:') || url.username !== '' || url.password !== '') {
    return null;
  }
  const match = /^\/p\/([^/]+)\/claims\/check\/?$/.exec(url.pathname);
  if (!match || !PROJECT_KEY.test(match[1]) || url.search !== '' || url.hash !== '') {
    return null;
  }
  const key = match[1];
  return {
    origin: url.origin,
    key,
    resource: `${url.origin}/p/${key}/mcp`,
    checkUrl: `${url.origin}/p/${key}/claims/check`,
  };
}

/** 이 origin으로 자격을 보내면 안 되는 이유. 보내도 되면 null. HTTPS거나 이 컴퓨터의 http여야 한다. */
export function unsafeOrigin(origin) {
  let url;
  try {
    url = new URL(origin);
  } catch {
    return 'Garlic 주소를 읽지 못했다.';
  }
  if (url.protocol === 'https:') {
    return null;
  }
  if (url.protocol === 'http:' && LOOPBACK.includes(url.hostname)) {
    return null;
  }
  return `Garlic 주소(${url.origin})가 HTTPS가 아니다. 이 컴퓨터의 서버(localhost)만 http를 받는다.`;
}

/** 자격 파일 전체. 없거나 읽지 못하면 빈 객체다. 내 것이 아닌 파일은 읽지 않는다. */
export function readAll(env = process.env) {
  const file = credentialsFile(env);
  let text;
  try {
    const stat = fs.statSync(file);
    if (!stat.isFile()) {
      return {};
    }
    if (typeof process.getuid === 'function' && stat.uid !== process.getuid()) {
      return {}; // 다른 사람이 만든 파일이다.
    }
    if (process.platform !== 'win32' && (stat.mode & 0o077) !== 0) {
      fs.chmodSync(file, 0o600); // 누가 권한을 넓혔으면 다시 좁힌다.
    }
    text = fs.readFileSync(file, 'utf8');
  } catch {
    return {};
  }
  try {
    const all = JSON.parse(text);
    return all && typeof all === 'object' && !Array.isArray(all) ? all : {};
  } catch {
    return {};
  }
}

/** 받는 곳의 자격. 모양이 틀렸거나, origin이 받는 곳과 다르거나, 범위가 claims가 아니면 null이다. */
export function find(env, resource) {
  const entry = readAll(env)[resource];
  if (!entry || typeof entry !== 'object') {
    return null;
  }
  let origin;
  try {
    origin = new URL(resource).origin;
  } catch {
    return null;
  }
  const strings = ['origin', 'clientId', 'refreshToken'].every((k) => typeof entry[k] === 'string' && entry[k] !== '');
  if (!strings || entry.origin !== origin || entry.scope !== SCOPE) {
    return null;
  }
  return entry;
}

/**
 * 같은 프로젝트 키로 다른 서버에 로그인해 둔 항목이 있으면 그 origin. 없으면 null.
 * 저장소의 .mcp.json이 다른 서버로 바뀐 것일 수 있다. 이때는 새 서버에 로그인하라고 권하지 않는다.
 */
export function moved(env, where) {
  for (const resource of Object.keys(readAll(env))) {
    let url;
    try {
      url = new URL(resource);
    } catch {
      continue;
    }
    if (url.pathname === `/p/${where.key}/mcp` && url.origin !== where.origin) {
      return url.origin;
    }
  }
  return null;
}

/** 주소가 바뀌었을 때 사람과 에이전트에게 보이는 문장. 로그인하라고 하지 않는다. */
export function movedMessage(where, old) {
  return `Garlic 주소가 바뀌었다. 이 저장소의 주소는 ${where.origin}인데 프로젝트 ${where.key}는 ${old}에 로그인해 두었다. `
    + '저장소의 .mcp.json이 바뀌었는지 사람에게 알린다. 새 주소로 로그인하지 않는다. '
    + `팀의 서버를 옮긴 것이 맞으면 사람이 ${old}의 항목을 자격 파일에서 지운 뒤 로그인한다.`;
}

/** 접근 토큰을 바로 쓸 수 있는지. */
export function fresh(entry, now = Date.now()) {
  return typeof entry.accessToken === 'string' && entry.accessToken !== ''
    && typeof entry.accessExpiresAt === 'number' && entry.accessExpiresAt - EARLY_MS > now;
}

/** 파일 전체를 쓴다. 폴더 0700, 파일 0600. 임시 파일에 쓰고 rename한다. */
function writeAll(env, all) {
  const dir = credentialsDir(env);
  fs.mkdirSync(dir, { recursive: true, mode: 0o700 });
  if (process.platform !== 'win32') {
    fs.chmodSync(dir, 0o700);
  }
  const file = credentialsFile(env);
  const temp = path.join(dir, `.credentials.${process.pid}.${crypto.randomBytes(6).toString('hex')}.tmp`);
  try {
    fs.writeFileSync(temp, `${JSON.stringify(all, null, 2)}\n`, { mode: 0o600, flag: 'wx' });
    fs.renameSync(temp, file);
  } catch (error) {
    fs.rmSync(temp, { force: true });
    throw error;
  }
}

/** 받는 곳의 자격을 넣거나 바꾼다. 다른 항목은 그대로 둔다. 잠금 안에서 부른다. */
export function save(env, resource, entry) {
  const all = readAll(env);
  all[resource] = entry;
  writeAll(env, all);
}

/** 받는 곳의 자격을 지운다. ifRefreshToken을 주면 그 값일 때만 지운다(그 사이 다른 프로세스가 갱신했으면 그대로 둔다). */
export function remove(env, resource, ifRefreshToken) {
  const all = readAll(env);
  if (!(resource in all)) {
    return false;
  }
  if (ifRefreshToken !== undefined && all[resource]?.refreshToken !== ifRefreshToken) {
    return false;
  }
  delete all[resource];
  writeAll(env, all);
  return true;
}

/**
 * 자격 파일을 고치는 일을 한 번에 하나만 한다. deadline(ms 시각)까지 잠금을 못 잡으면 실패한다.
 * 잠금 파일에는 pid와 무작위 값을 쓰고, 지울 때는 그 값이 내가 쓴(오래된 잠금이면 내가 읽은) 값일 때만 지운다.
 * 내 잠금이 오래돼 남이 지우고 다시 잡았으면 그 사람의 잠금을 지우지 않는다.
 * 잡고 있는 동안 잠금 파일의 시각을 새로 해서, 오래 걸리는 갱신 중에 다른 프로세스가 잠금을 빼앗아
 * 같은 갱신 토큰을 다시 쓰지 않게 한다.
 */
export async function withLock(env, deadline, fn) {
  const dir = credentialsDir(env);
  fs.mkdirSync(dir, { recursive: true, mode: 0o700 });
  const lock = path.join(dir, 'credentials.lock');
  const mine = `${process.pid}:${crypto.randomBytes(16).toString('hex')}`;
  for (;;) {
    try {
      fs.writeFileSync(lock, mine, { flag: 'wx', mode: 0o600 });
      break;
    } catch (error) {
      if (error?.code !== 'EEXIST') {
        throw error;
      }
      if (removeStale(lock)) {
        continue;
      }
      // 살아 있는 잠금, 그 사이 풀린 잠금, 읽거나 지우지 못한 잠금(다른 사용자가 남긴 것)은 모두 아래에서 쉬고 다시 본다.
      if (Date.now() >= deadline) {
        throw Object.assign(new Error('자격 파일이 다른 프로세스에 잠겨 있다'), { code: 'ELOCKED' });
      }
      await new Promise((resolve) => setTimeout(resolve, 25));
    }
  }
  const touch = setInterval(() => {
    try {
      if (fs.readFileSync(lock, 'utf8') === mine) {
        const now = new Date();
        fs.utimesSync(lock, now, now);
      }
    } catch {
      // 잠금이 없어졌다. 끝날 때 남의 잠금은 지우지 않는다.
    }
  }, LOCK_TOUCH_MS);
  touch.unref?.();
  try {
    return await fn();
  } finally {
    clearInterval(touch);
    removeIf(lock, mine);
  }
}

/** 잠금 파일의 값(pid:무작위)과 손대지 않은 시간으로 지워도 되는 잠금인지 정한다. pid가 없는 옛 모양은 시간만 본다. */
export function staleLock(content, ageMs) {
  if (ageMs > LOCK_GIVE_UP_MS) {
    return true;
  }
  if (ageMs <= STALE_LOCK_MS) {
    return false;
  }
  const pid = Number(/^(\d+):/.exec(content)?.[1]);
  return !(Number.isSafeInteger(pid) && pid > 0 && alive(pid));
}

/**
 * 오래된 잠금이면 지운다. 지웠으면 true. 읽지 못하는 잠금(다른 사용자가 남긴 0600 파일)은 pid를 모르므로
 * LOCK_GIVE_UP_MS가 지났을 때만 지운다. 폴더가 내 것이면 남의 파일도 지울 수 있다.
 */
function removeStale(lock) {
  let seen = null;
  let ageMs;
  try {
    ageMs = Date.now() - fs.statSync(lock).mtimeMs;
    seen = fs.readFileSync(lock, 'utf8');
  } catch {
    if (ageMs === undefined) {
      return false; // 그 사이 풀렸다.
    }
  }
  if (seen !== null) {
    return staleLock(seen, ageMs) && removeIf(lock, seen);
  }
  if (ageMs <= LOCK_GIVE_UP_MS) {
    return false;
  }
  try {
    fs.rmSync(lock);
    return true;
  } catch {
    return false;
  }
}

function alive(pid) {
  try {
    process.kill(pid, 0);
    return true;
  } catch (error) {
    return error?.code === 'EPERM'; // 있지만 내 프로세스가 아니다.
  }
}

/** 잠금 파일의 값이 expected일 때만 지운다. 지웠으면 true. */
function removeIf(lock, expected) {
  try {
    if (fs.readFileSync(lock, 'utf8') === expected) {
      fs.rmSync(lock, { force: true });
      return true;
    }
  } catch {
    // 이미 없거나 지울 수 없다.
  }
  return false;
}

/**
 * 갱신 토큰으로 접근 토큰을 새로 받아 파일에 쓴다. 토큰 주소는 받는 곳의 origin에서 만든다(파일이나 서버가 준 주소를 쓰지 않는다).
 * 잠금을 잡은 뒤 파일을 다시 읽어서, 그 사이 다른 프로세스가 갱신했으면 그 값을 쓴다.
 *
 * 돌려주는 것:
 *  { entry }                    새 자격
 *  { gone, fromServer }         연결이 끝나 항목을 지웠다(invalid_grant, invalid_client)
 *  { refused }                  범위가 claims가 아닌 토큰을 받았다. 저장하지 않고 항목을 지웠다
 *  { failed, fromServer }       이번에는 못 했다. 항목은 그대로다(응답 없이 끊긴 때 포함)
 */
export async function refresh(env, resource, used, { fetchFn = fetch } = {}) {
  // 다른 프로세스의 갱신이 REFRESH_MS까지 걸릴 수 있어서 그보다 조금 더 기다린다.
  return withLock(env, Date.now() + REFRESH_MS + 2000, async () => {
    const current = find(env, resource);
    if (!current) {
      return { gone: '자격 파일에 항목이 없다', fromServer: false };
    }
    if (current.refreshToken !== used.refreshToken && fresh(current)) {
      return { entry: current }; // 다른 프로세스가 먼저 갱신했다.
    }
    const dir = credentialsDir(env);
    if (sinceOutage(dir, current.origin) !== null) {
      return { failed: '조금 전 서버가 답하지 않아 묻지 않았다', fromServer: false }; // 잠금을 기다리는 동안 다른 프로세스가 겪었다.
    }
    let response;
    let body;
    const signal = AbortSignal.timeout(REFRESH_MS);
    try {
      response = await fetchFn(`${current.origin}/oauth/token`, {
        method: 'POST',
        headers: { 'Content-Type': 'application/x-www-form-urlencoded', Accept: 'application/json' },
        body: new URLSearchParams({
          grant_type: 'refresh_token',
          refresh_token: current.refreshToken,
          client_id: current.clientId,
          resource,
        }).toString(),
        redirect: 'error',
        signal,
      });
      body = await readJson(response, signal);
    } catch (error) {
      // 응답을 받지 못했다. 서버가 처리했는지 모르니 항목은 지우지 않고 뒤의 호출에서 다시 갱신한다.
      noteFailure(dir, current.origin, error);
      const why = error?.name === 'TimeoutError' || error?.name === 'AbortError'
        ? `${REFRESH_MS / 1000}초 안에 답이 없다`
        : (error?.cause?.code ?? error?.code ?? error?.name ?? '알 수 없는 오류');
      return { failed: why, fromServer: false };
    }
    noteAnswer(dir, current.origin);
    if (!response.ok) {
      const why = typeof body?.error === 'string' ? body.error : `HTTP ${response.status}`;
      if (body?.error === 'invalid_grant' || body?.error === 'invalid_client') {
        remove(env, resource, current.refreshToken);
        return { gone: why, fromServer: true };
      }
      return { failed: why, fromServer: typeof body?.error === 'string' };
    }
    const issued = tokens(body);
    if (!issued) {
      return { failed: '토큰 주소의 답을 읽지 못했다', fromServer: false };
    }
    if (issued.scope !== SCOPE) {
      // 옛 갱신 토큰은 이미 바뀌었다. 넓은 새 토큰은 두지 않고 끊는다.
      remove(env, resource, current.refreshToken);
      await revokeQuietly(current.origin, issued.refreshToken, current.clientId, fetchFn);
      return { refused: '서버가 경로 확인과 프로젝트 소식 읽기만 되는 범위(claims)가 아닌 토큰을 줘서 저장하지 않았다.' };
    }
    const entry = { ...current, ...issued };
    save(env, resource, entry);
    return { entry };
  });
}

/**
 * 답의 본문을 JSON으로 읽는다. JSON이 아니면 빈 객체다. signal의 제한 안에 다 오지 않으면 그 오류를 던진다.
 * fetch에 준 signal만으로는 모자란다. 머리가 온 뒤 가비지 수집이 돌면 Node의 fetch(undici)가 제한을 놓쳐서,
 * 본문을 조금씩 끝없이 보내는 서버에서 훅이 끝나지 않는다. 그래서 본문을 읽는 쪽에서도 제한을 본다.
 */
export async function readJson(response, signal) {
  try {
    const reader = response.body?.getReader();
    return reader ? JSON.parse(await readText(reader, signal)) : await response.json();
  } catch (error) {
    if (error?.name === 'TimeoutError' || error?.name === 'AbortError') {
      throw error;
    }
    return {};
  }
}

async function readText(reader, signal) {
  const stop = () => reader.cancel().catch(() => {}); // 연결도 닫힌다. 열려 있으면 프로세스가 끝나지 않는다.
  signal.addEventListener('abort', stop, { once: true });
  const decoder = new TextDecoder();
  let text = '';
  try {
    for (;;) {
      signal.throwIfAborted();
      const { done, value } = await reader.read();
      if (done) {
        signal.throwIfAborted(); // stop이 끊은 것이면 다 읽은 것이 아니다.
        return text + decoder.decode();
      }
      text += decoder.decode(value, { stream: true });
    }
  } finally {
    signal.removeEventListener('abort', stop);
  }
}

/** 토큰을 끊는다(RFC 7009). 실패해도 넘어간다. 주소는 origin에서 만든다. */
export async function revokeQuietly(origin, token, clientId, fetchFn = fetch) {
  try {
    await fetchFn(`${origin}/oauth/revoke`, {
      method: 'POST',
      headers: { 'Content-Type': 'application/x-www-form-urlencoded' },
      body: new URLSearchParams({ token, client_id: clientId }).toString(),
      redirect: 'error',
      signal: AbortSignal.timeout(3000),
    });
  } catch {
    // 끊지 못한 연결은 30일 쓰지 않으면 끝난다.
  }
}

/** 토큰 주소의 답에서 자격에 넣을 값. 모양이 틀리면 null. scope는 받은 그대로다(없으면 undefined). 확인은 부르는 쪽이 한다. */
export function tokens(body, now = Date.now()) {
  if (typeof body?.access_token !== 'string' || body.access_token === ''
    || typeof body.refresh_token !== 'string' || body.refresh_token === ''
    || !Number.isFinite(body.expires_in) || body.expires_in <= 0) {
    return null;
  }
  return {
    accessToken: body.access_token,
    refreshToken: body.refresh_token,
    accessExpiresAt: now + Math.floor(body.expires_in) * 1000,
    scope: body.scope,
  };
}

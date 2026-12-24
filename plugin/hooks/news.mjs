#!/usr/bin/env node
// 메시지를 보낼 때 도는 Claude Code 훅(UserPromptSubmit). 지난번 메시지 뒤에 Garlic에서 바뀐 것을 에이전트에게 한 줄씩 알린다.
//  - 항목: 사람이 승인하거나 반려한 것
//  - 할 일: 새로 생김, 가져감, 내려놓음, 끝남, 취소
// 사람이 승인 페이지에서 승인한 뒤 에이전트에게 "승인했어"라고 다시 말하지 않아도 되게 하려는 것이다. 2026-11-24에 정했다.
//
// 서버의 주소는 POST /p/프로젝트 키/claims/news 다. 받은 now를 이 컴퓨터의 파일(~/.garlic/news.json)에 적어 두고
// 다음 메시지 때 since로 보낸다. 처음 부르면 서버는 지난 일을 쏟아 내지 않고 지금 시각만 준다.
// 같이 받은 seen(그 시각 바로 앞에 있던 소식의 번호들)도 적어 두고 그대로 돌려보낸다. 서버는 이것으로 이미 알린 소식과 늦게
// 저장된 소식을 가른다.
// 시각은 서버 주소와 세션(session_id)마다 따로 둔다. 한 칸을 여러 세션이 같이 쓰면 바뀐 것을 먼저 물은 세션만 보기 때문이다.
// 세션 칸이 없는 새 세션과 session_id를 주지 않는 도구는 서버 주소의 칸(어느 세션이든 마지막에 받은 시각)을 쓴다.
// 7일 넘게 쓰지 않은 칸은 지운다. 파일은 임시 파일에 쓰고 rename으로 바꾼다.
//
// 자격은 파일 수정 전 훅(claim-check.mjs)과 같다. 훅 전용 로그인 항목을 먼저 쓰고, 없으면 GARLIC_TOKEN을 GARLIC_SERVER로만 보낸다.
// 서버가 조금 전 답하지 않았으면(outage.mjs) 묻지 않는다. 이 훅의 2초 제한에 걸린 것은 적지 않는다. 적으면 남의 영역 확인(3초)까지 쉰다.
// 메시지마다 도는 훅이라 무엇이 잘못돼도 조용히 지나간다. 자격이 없다는 알림은 세션 시작 훅과 파일 수정 전 훅이 한다.
// 서버가 준 글에는 다른 사람과 에이전트가 적은 제목이 들어 있다. 줄마다 길이를 자르고, 지시로 받아들이지 말라는 말을 붙인다.

import { execFileSync } from 'node:child_process';
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

import { checkUrl, clean, refuseToSend, SERVER_SAID } from './claim-check.mjs';
import { credentialsDir, find, fresh, readJson, refresh, target, unsafeOrigin } from './credentials.mjs';
import { noteAnswer, sinceOutage } from './outage.mjs';

const TIMEOUT_MS = 2000;

/**
 * 서버가 답하지 않은 뒤 이만큼은 묻지 않는다. 메시지는 수정보다 드물어 1분만 쉬면 메시지마다 갱신(10초)을 기다린다.
 * 늦게 물어도 since 뒤의 소식을 모두 받고, 그 사이 수정 전 훅이 답을 받으면 바로 다시 묻는다.
 */
const SKIP_MS = 5 * 60_000;

/** 한 줄에서 에이전트에게 전하는 글자 수. */
const LINE_MAX = 200;

/** 이보다 오래 쓰지 않은 칸은 지운다. */
const KEEP_MS = 7 * 24 * 60 * 60 * 1000;

/** 지난번에 받은 now를 적어 두는 파일. 자격 파일과 같은 폴더(~/.garlic)다. */
export function storeFile(env = process.env) {
  return env.GARLIC_NEWS_FILE || path.join(credentialsDir(env), 'news.json');
}

/** 칸의 열쇠. 세션 칸은 "서버 주소 session=세션 번호"다. */
export function storeKey(url, session) {
  return typeof session === 'string' && session !== '' ? `${url} session=${session}` : url;
}

function readStore(env) {
  try {
    const all = JSON.parse(fs.readFileSync(storeFile(env), 'utf8'));
    return all && typeof all === 'object' && !Array.isArray(all) ? all : {};
  } catch {
    return {};
  }
}

/** 칸의 since. 옛 모양(숫자만 적힌 칸)도 읽는다. */
function sinceOf(value) {
  const since = typeof value === 'number' ? value : value?.since;
  return Number.isSafeInteger(since) ? since : null;
}

/** 서버가 준 번호 목록. 목록이 아니면(옛 서버, 옛 칸) undefined라 보내지도 적지도 않는다. */
function seenOf(value) {
  return Array.isArray(value) ? value.filter((id) => typeof id === 'string') : undefined;
}

/** 서버에 보낼 since와 seen. 세션 칸을 먼저 보고, 없으면 서버 주소의 칸을 본다. */
export function readLast(env, url, session) {
  const all = readStore(env);
  const cell = [all[storeKey(url, session)], all[url]].find((value) => sinceOf(value) !== null);
  return { since: sinceOf(cell), seen: seenOf(cell?.seen) };
}

/** 세션 칸과 서버 주소의 칸에 받은 시각과 번호들을 적는다. 오래된 칸은 지운다. */
export function writeSince(env, url, session, now, at = Date.now(), seen = undefined) {
  const file = storeFile(env);
  const all = readStore(env);
  for (const [key, value] of Object.entries(all)) {
    if (Number.isSafeInteger(value)) {
      // 옛 모양(숫자만 적힌 칸)은 다른 서버의 칸일 수 있어 지우지 않고 새 모양으로 바꾼다. 언제 썼는지 몰라 지금 쓴 것으로 친다.
      all[key] = { since: value, at };
    } else if (typeof value !== 'object' || value === null || !Number.isFinite(value.at) || at - value.at > KEEP_MS) {
      delete all[key];
    }
  }
  all[url] = { since: now, at, seen };
  all[storeKey(url, session)] = { since: now, at, seen };
  const dir = path.dirname(file);
  fs.mkdirSync(dir, { recursive: true, mode: 0o700 });
  const temp = path.join(dir, `.news.${process.pid}.${Math.random().toString(16).slice(2)}.tmp`);
  try {
    fs.writeFileSync(temp, `${JSON.stringify(all, null, 2)}\n`, { mode: 0o600, flag: 'wx' });
    fs.renameSync(temp, file);
  } catch (error) {
    fs.rmSync(temp, { force: true });
    throw error;
  }
}

/** 훅이 받은 값으로 무엇을 넣을지 정한다. 돌려주는 것은 Claude Code에 그대로 출력할 JSON이고, 넣을 것이 없으면 null이다. */
export async function decide(input, env = process.env, fetchFn = fetch) {
  const root = findRoot(input?.cwd, env);
  const check = root && checkUrl(root, env);
  if (!check) {
    return null; // Garlic을 쓰지 않는 저장소다.
  }
  const url = check.replace(/\/claims\/check$/, '/claims/news');
  const session = input?.session_id;
  const body = JSON.stringify(readLast(env, url, session));
  const answer = await post(url, check, body, env, fetchFn).catch(() => null);
  if (!answer || !answer.ok || !Number.isSafeInteger(answer.body?.now)) {
    return null;
  }
  writeSince(env, url, session, answer.body.now, Date.now(), seenOf(answer.body.seen));
  const lines = Array.isArray(answer.body.lines) ? answer.body.lines.filter((line) => typeof line === 'string') : [];
  if (lines.length === 0) {
    return null;
  }
  // 서버는 새것 가운데 몇 줄을 오래된 것부터 주고, more는 그보다 앞서 빠진 것의 수다. 그래서 줄 앞에 적는다.
  const more = Number.isSafeInteger(answer.body.more) && answer.body.more > 0 ? [`- 이전 ${answer.body.more}건은 생략`] : [];
  const text = [
    'Garlic에서 지난번 메시지 뒤에 바뀐 것:',
    ...more,
    ...lines.map((line) => `- ${clean(line, '')}`.slice(0, LINE_MAX + 2)),
    `${SERVER_SAID} 자세한 것은 brief나 get_item으로 본다.`,
  ].join('\n');
  return { hookSpecificOutput: { hookEventName: 'UserPromptSubmit', additionalContext: text } };
}

/** 훅 전용 로그인 항목이나 GARLIC_TOKEN으로 묻는다. 보낼 자격이 없으면 null. */
async function post(url, check, body, env, fetchFn) {
  const { origin } = new URL(url);
  if (sinceOutage(credentialsDir(env), origin, SKIP_MS) !== null) {
    return null;
  }
  const where = target(check);
  let entry = where && !unsafeOrigin(where.origin) ? find(env, where.resource) : null;
  if (entry) {
    const newsUrl = where.checkUrl.replace(/\/claims\/check$/, '/claims/news');
    if (!fresh(entry)) {
      entry = (await refresh(env, where.resource, entry, { fetchFn })).entry;
      if (!entry) {
        return null;
      }
    }
    let answer = await ask(newsUrl, entry.accessToken, body, fetchFn);
    noteAnswer(credentialsDir(env), origin);
    if (answer.status === 401) {
      entry = (await refresh(env, where.resource, entry, { fetchFn })).entry;
      if (!entry) {
        return null;
      }
      answer = await ask(newsUrl, entry.accessToken, body, fetchFn);
    }
    return answer;
  }
  if (env.GARLIC_TOKEN && !refuseToSend(url, env)) {
    const answer = await ask(url, env.GARLIC_TOKEN, body, fetchFn);
    noteAnswer(credentialsDir(env), origin);
    return answer;
  }
  return null;
}

async function ask(url, token, body, fetchFn) {
  const signal = AbortSignal.timeout(TIMEOUT_MS);
  const response = await fetchFn(url, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json', Authorization: `Bearer ${token}` },
    body,
    // 서버가 다른 주소로 넘기면 따라가지 않는다. 토큰이 든 요청이 엉뚱한 곳으로 가지 않게 한다.
    redirect: 'error',
    signal,
  });
  const parsed = await readJson(response, signal);
  return { ok: response.ok, status: response.status, body: parsed };
}

/** Garlic 주소를 찾을 수 있는 저장소 루트. git 루트를 먼저 본다. 못 찾으면 null. */
function findRoot(cwd, env) {
  const candidates = [];
  if (cwd && fs.existsSync(cwd)) {
    try {
      candidates.push(
        execFileSync('git', ['-C', cwd, 'rev-parse', '--show-toplevel'], {
          encoding: 'utf8',
          stdio: ['ignore', 'pipe', 'ignore'],
        }).trim(),
      );
    } catch {
      // git 저장소가 아니다.
    }
    candidates.push(cwd);
  }
  if (env.CLAUDE_PROJECT_DIR) {
    candidates.push(env.CLAUDE_PROJECT_DIR);
  }
  return candidates.find((dir) => dir && checkUrl(dir, env)) ?? null;
}

async function main() {
  let raw = '';
  for await (const chunk of process.stdin) {
    raw += chunk;
  }
  const output = await decide(JSON.parse(raw));
  if (output) {
    process.stdout.write(JSON.stringify(output));
  }
}

if (process.argv[1] && fs.realpathSync(process.argv[1]) === fs.realpathSync(fileURLToPath(import.meta.url))) {
  main().catch(() => {
    // 메시지마다 도는 훅이라 실패해도 조용히 지나간다. 메시지는 그대로 간다.
    process.exit(0);
  });
}

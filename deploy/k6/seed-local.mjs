#!/usr/bin/env node
// 로컬 부하 시험용 프로젝트를 만든다. 가짜 로그인(GARLIC_FAKE_LOGIN=true)으로 띄운 로컬 서버에서만 돈다.
// 주인 한 사람과 팀원 세 사람을 로그인시키고, 사람마다 에이전트용 토큰 다섯 개(서버의 한도)를 받아
// k6가 읽을 JSON 파일로 쓴다. 항목과 할 일도 조금 넣어 brief와 search_items가 빈 결과만 주지 않게 한다.
//
// 쓰는 법: node deploy/k6/seed-local.mjs [서버 주소] [출력 파일]
//   기본값: http://localhost:8080, deploy/k6/.tokens.json (.gitignore에 있다)
// 운영 서버에는 쓰지 않는다. 가짜 로그인이 없어 첫 단계에서 멈추지만, 주소가 localhost가 아니면 미리 거절한다.

import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const here = path.dirname(fileURLToPath(import.meta.url));
const base = (process.argv[2] || 'http://localhost:8080').replace(/\/$/, '');
const out = process.argv[3] || path.join(here, '.tokens.json');
const host = new URL(base).hostname;
if (!['localhost', '127.0.0.1', '::1'].includes(host)) {
  console.error(`로컬 서버에만 쓴다: ${base}`);
  process.exit(2);
}

const PEOPLE = ['owner', 'kim', 'lee', 'park'];
const ROLES = ['backend', 'frontend', 'qa', 'docs'];
const key = `load-${Date.now().toString(36)}`;

function cookiesOf(response) {
  const jar = {};
  for (const line of response.headers.getSetCookie()) {
    const [pair] = line.split(';');
    const at = pair.indexOf('=');
    jar[pair.slice(0, at)] = pair.slice(at + 1);
  }
  return jar;
}

function cookieHeader(jar) {
  return Object.entries(jar)
    .filter(([, v]) => v !== '')
    .map(([k, v]) => `${k}=${v}`)
    .join('; ');
}

async function login(email) {
  const start = await fetch(`${base}/auth/google`, { redirect: 'manual' });
  if (start.status !== 302) throw new Error(`로그인 시작이 ${start.status}다. 서버를 GARLIC_FAKE_LOGIN=true로 띄웠는지 본다.`);
  const jar = cookiesOf(start);
  const authorize = new URL(start.headers.get('location'), base);
  const form = new URLSearchParams({ email, name: email.split('@')[0], verified: 'true' });
  for (const name of ['redirect_uri', 'state', 'nonce', 'code_challenge']) form.set(name, authorize.searchParams.get(name) ?? '');
  const granted = await fetch(`${base}${authorize.pathname}`, { method: 'POST', body: form, redirect: 'manual' });
  if (granted.status !== 302) throw new Error(`가짜 로그인이 ${granted.status}다.`);
  const back = await fetch(new URL(granted.headers.get('location'), base), {
    redirect: 'manual',
    headers: { cookie: cookieHeader(jar) },
  });
  Object.assign(jar, cookiesOf(back));
  const me = await fetch(`${base}/api/me`, { headers: { cookie: cookieHeader(jar) } }).then((r) => r.json());
  return { jar, me };
}

async function api(person, method, url, body) {
  const response = await fetch(`${base}${url}`, {
    method,
    redirect: 'manual',
    headers: {
      cookie: cookieHeader(person.jar),
      origin: base,
      'x-garlic-csrf': person.me.csrf,
      'content-type': 'application/json',
      accept: 'application/json',
    },
    body: body === undefined ? undefined : JSON.stringify(body),
  });
  Object.assign(person.jar, cookiesOf(response));
  const text = await response.text();
  if (!response.ok && response.status !== 302) throw new Error(`${method} ${url}: ${response.status} ${text}`);
  return text ? JSON.parse(text) : null;
}

async function mcp(token, method, params, session) {
  const headers = {
    authorization: `Bearer ${token}`,
    'content-type': 'application/json',
    accept: 'application/json, text/event-stream',
  };
  if (session) headers['mcp-session-id'] = session;
  const response = await fetch(`${base}/p/${key}/mcp`, {
    method: 'POST',
    headers,
    body: JSON.stringify({ jsonrpc: '2.0', id: 1, method, params }),
  });
  const text = await response.text();
  const data = text.split('\n').find((line) => line.startsWith('data:'));
  return { session: response.headers.get('mcp-session-id'), body: data ? JSON.parse(data.slice(5)) : null };
}

const owner = await login('owner@load.test');
await api(owner, 'POST', '/api/projects', { label: '부하 시험', key });

const people = [{ ...owner, name: 'owner' }];
for (const name of PEOPLE.slice(1)) {
  const invited = await api(owner, 'POST', `/api/projects/${key}/invites`, { email: `${name}@load.test`, role: 'member' });
  const person = await login(`${name}@load.test`);
  const open = await fetch(invited.inviteUrl.replace(/^https?:\/\/[^/]+/, base), {
    redirect: 'manual',
    headers: { cookie: cookieHeader(person.jar) },
  });
  Object.assign(person.jar, cookiesOf(open));
  await api(person, 'POST', '/api/invite/accept');
  people.push({ ...person, name });
}

const agents = [];
for (const [i, person] of people.entries()) {
  for (let n = 1; n <= 5; n += 1) {
    const issued = await api(person, 'POST', `/api/projects/${key}/agent-tokens`, { label: `k6-${n}` });
    agents.push({ person: person.name, role: ROLES[i % ROLES.length], token: issued.token });
  }
}

// 항목과 할 일. 항목은 사람마다 첫 토큰으로 넣고, 할 일은 주인의 토큰으로만 만든다(팀원의 에이전트는 만들지 못한다).
const words = ['로그인', '결제', '알림', '검색', '배포', '캐시', '권한', '화면', '토큰', '기록'];
for (const [i, person] of people.entries()) {
  const agent = agents.find((a) => a.person === person.name);
  const init = await mcp(agent.token, 'initialize', {
    protocolVersion: '2025-06-18',
    capabilities: {},
    clientInfo: { name: 'k6-seed', version: '1' },
  });
  for (let n = 0; n < 10; n += 1) {
    const word = words[(i * 3 + n) % words.length];
    await mcp(
      agent.token,
      'tools/call',
      {
        name: 'add_item',
        arguments: {
          title: `${word} 규칙 ${i}-${n}`,
          kind: 'term',
          roles: [agent.role],
          summary: `${word}에 관한 부하 시험용 항목`,
          body: `${word} 처리 방식에 대한 설명. `.repeat(20),
        },
      },
      init.session,
    );
  }
  for (let n = 0; i === 0 && n < 20; n += 1) {
    await mcp(
      agent.token,
      'tools/call',
      { name: 'create_task', arguments: { agent_role: agent.role, title: `시드 할 일 ${n}`, role: ROLES[n % ROLES.length] } },
      init.session,
    );
  }
}

fs.writeFileSync(out, JSON.stringify({ base, project: key, agents }, null, 2), { mode: 0o600 });
console.log(`프로젝트 ${key}, 사람 ${people.length}명, 토큰 ${agents.length}개를 ${out}에 썼다.`);

// 여러 AI 에이전트가 한 프로젝트에서 동시에 일하는 모습을 흉내 내는 k6 시나리오.
// 쓰는 법과 결과 읽는 법은 docs/load-test.md에 있다. 운영 서버에는 사람이 허락하기 전에 돌리지 않는다.
//
// 한 번의 반복이 에이전트 세션 하나다.
//   1. MCP initialize            세션을 연다
//   2. brief                     넘겨받은 일과 지켜야 할 것을 받는다
//   3. claims/news (훅)          세션 시작 훅이 바뀐 것을 묻는다
//   4. claim_area                고칠 영역을 건다(반복마다 다른 경로와 브랜치)
//   5. 파일 고치기 EDITS번        파일 수정 전 훅이 claims/check를 부르고, 두 번에 한 번 search_items를 부른다
//   6. log_work                  한 일을 남기고 표시를 푼다
//   7. 세션 닫기(DELETE)
//
// 환경 변수
//   TOKENS_FILE  seed-local.mjs가 쓴 파일. 기본 .tokens.json
//   BASE, PROJECT, TOKEN  파일 대신 쓸 서버 주소, 프로젝트 키, 토큰 하나(쉼표로 여러 개)
//   PROFILE      smoke | load | stress | spike. 기본 smoke
//   THINK        호출 사이에 쉬는 초. 기본 2. 에이전트가 생각하는 시간이다
//   EDITS        세션마다 고치는 파일 수. 기본 6
//   CLOSE        0이면 세션을 닫지 않는다(닫지 않는 클라이언트를 흉내 낸다)

import http from 'k6/http';
import { check, sleep } from 'k6';
import { Counter, Trend } from 'k6/metrics';

const file = __ENV.TOKENS_FILE || '.tokens.json';
const seeded = __ENV.TOKEN ? null : JSON.parse(open(file));
const BASE = (__ENV.BASE || seeded.base).replace(/\/$/, '');
const PROJECT = __ENV.PROJECT || seeded.project;
const AGENTS = __ENV.TOKEN
  ? __ENV.TOKEN.split(',').map((token, i) => ({ token, role: ['backend', 'frontend', 'qa', 'docs'][i % 4] }))
  : seeded.agents;
const THINK = Number(__ENV.THINK ?? 2);
const EDITS = Number(__ENV.EDITS ?? 6);
const CLOSE = __ENV.CLOSE !== '0';

const PROFILES = {
  // 한 에이전트가 한 바퀴. 스크립트와 서버가 맞는지 본다.
  smoke: { executor: 'per-vu-iterations', vus: 1, iterations: 1 },
  // 동시 에이전트 10 → 30 → 50. 작은 팀 몇 개가 같이 쓰는 정도.
  load: {
    executor: 'ramping-vus',
    startVUs: 0,
    stages: [
      { duration: '30s', target: 10 },
      { duration: '1m', target: 10 },
      { duration: '30s', target: 30 },
      { duration: '1m', target: 30 },
      { duration: '30s', target: 50 },
      { duration: '1m', target: 50 },
      { duration: '20s', target: 0 },
    ],
    gracefulRampDown: '30s',
  },
  // 어디서 무너지는지 보려고 계속 올린다. 50 → 100 → 200 → 400.
  stress: {
    executor: 'ramping-vus',
    startVUs: 0,
    stages: [
      { duration: '30s', target: 50 },
      { duration: '1m', target: 50 },
      { duration: '30s', target: 100 },
      { duration: '1m', target: 100 },
      { duration: '30s', target: 200 },
      { duration: '1m', target: 200 },
      { duration: '30s', target: 400 },
      { duration: '1m', target: 400 },
      { duration: '20s', target: 0 },
    ],
    gracefulRampDown: '30s',
  },
  // 조용하다가 한꺼번에 몰린다. 아침에 모두가 세션을 여는 때.
  spike: {
    executor: 'ramping-vus',
    startVUs: 0,
    stages: [
      { duration: '20s', target: 5 },
      { duration: '10s', target: 150 },
      { duration: '1m', target: 150 },
      { duration: '10s', target: 5 },
      { duration: '30s', target: 5 },
    ],
    gracefulRampDown: '30s',
  },
};

const profile = __ENV.PROFILE || 'smoke';
if (!PROFILES[profile]) throw new Error(`PROFILE은 ${Object.keys(PROFILES).join(', ')} 가운데 하나다`);

export const options = {
  scenarios: { agents: PROFILES[profile] },
  thresholds: {
    // 사람이 기다린다고 느끼지 않을 선. 넘으면 k6가 실패로 끝난다.
    http_req_failed: ['rate<0.01'],
    'http_req_duration{call:brief}': ['p(95)<1000'],
    'http_req_duration{call:claims_check}': ['p(95)<300'],
    'http_req_duration{call:claim_area}': ['p(95)<500'],
    'http_req_duration{call:log_work}': ['p(95)<500'],
    tool_errors: ['count<1'],
  },
  summaryTrendStats: ['avg', 'med', 'p(90)', 'p(95)', 'p(99)', 'max'],
};

// 도구가 isError로 거절한 수. 하루 한도에 닿은 것은 따로 센다.
const toolErrors = new Counter('tool_errors');
const dailyLimits = new Counter('daily_limit_hits');
const sessionTime = new Trend('agent_session_duration', true);

function agentFor(vu) {
  return AGENTS[(vu - 1) % AGENTS.length];
}

function rpc(agent, session, call, method, params) {
  const headers = {
    Authorization: `Bearer ${agent.token}`,
    'Content-Type': 'application/json',
    Accept: 'application/json, text/event-stream',
  };
  if (session) headers['Mcp-Session-Id'] = session;
  const id = Math.floor(Math.random() * 1e9);
  const body = JSON.stringify(method.startsWith('notifications/') ? { jsonrpc: '2.0', method, params } : { jsonrpc: '2.0', id, method, params });
  return http.post(`${BASE}/p/${PROJECT}/mcp`, body, { headers, tags: { call } });
}

function dataOf(res) {
  if (!res.body) return null;
  const line = String(res.body)
    .split('\n')
    .find((l) => l.startsWith('data:'));
  try {
    return JSON.parse(line ? line.slice(5) : res.body);
  } catch {
    return null;
  }
}

function tool(agent, session, name, args) {
  const res = rpc(agent, session, name, 'tools/call', { name, arguments: args });
  const data = dataOf(res);
  const ok = check(res, {
    [`${name} 200`]: (r) => r.status === 200,
    [`${name} 결과`]: () => data !== null && data.result !== undefined,
  });
  if (ok && data.result.isError) {
    const text = (data.result.content || []).map((c) => c.text).join(' ');
    if (text.includes('하루 한도')) dailyLimits.add(1, { call: name });
    else {
      toolErrors.add(1, { call: name });
      console.warn(`${name} 거절: ${text.slice(0, 200)}`);
    }
  }
  return data;
}

function hook(agent, call, pathName, body) {
  const res = http.post(`${BASE}/p/${PROJECT}/claims/${pathName}`, JSON.stringify(body), {
    headers: { Authorization: `Bearer ${agent.token}`, 'Content-Type': 'application/json' },
    tags: { call },
  });
  check(res, { [`${call} 200`]: (r) => r.status === 200 });
  return res;
}

function think() {
  if (THINK > 0) sleep(THINK * (0.5 + Math.random()));
}

const WORDS = ['로그인', '결제', '알림', '검색', '배포', '캐시', '권한', '화면', '토큰', '기록'];

export default function () {
  const agent = agentFor(__VU);
  const started = Date.now();
  const branch = `k6/vu${__VU}-${__ITER}`;
  const area = `src/k6/vu${__VU}-${__ITER}`;

  const init = rpc(agent, null, 'initialize', 'initialize', {
    protocolVersion: '2025-06-18',
    capabilities: {},
    clientInfo: { name: 'k6', version: '1' },
  });
  const session = init.headers['Mcp-Session-Id'];
  if (!check(init, { 'initialize 200': (r) => r.status === 200, '세션 번호': () => !!session })) {
    sleep(1);
    return;
  }
  rpc(agent, session, 'initialized', 'notifications/initialized', {});

  tool(agent, session, 'brief', { role: agent.role });
  hook(agent, 'news', 'news', { since: null });
  think();

  tool(agent, session, 'claim_area', {
    agent_role: agent.role,
    branch,
    areas: [area],
    summary: `k6 부하 시험 vu${__VU}`,
    hours: 1,
  });
  think();

  for (let i = 0; i < EDITS; i += 1) {
    hook(agent, 'claims_check', 'check', { path: `${area}/File${i}.java`, branch });
    if (i % 2 === 0) {
      tool(agent, session, 'search_items', { query: WORDS[(__VU + i) % WORDS.length], limit: 8 });
    }
    think();
  }

  tool(agent, session, 'log_work', {
    agent_role: agent.role,
    summary: `k6 부하 시험 vu${__VU} 반복 ${__ITER}`,
    changed: `${area} 아래 파일 ${EDITS}개`,
    branch,
  });

  if (CLOSE) {
    http.del(`${BASE}/p/${PROJECT}/mcp`, null, {
      headers: { Authorization: `Bearer ${agent.token}`, 'Mcp-Session-Id': session },
      tags: { call: 'close' },
    });
  }
  sessionTime.add(Date.now() - started);
}

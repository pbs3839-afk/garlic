import assert from 'node:assert/strict';
import { spawnSync } from 'node:child_process';
import fs from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { test } from 'node:test';

import { STEP, healthUrl, message, previousState, probe, run } from './uptime.mjs';

const DIR = path.dirname(fileURLToPath(import.meta.url));
const REPO = path.resolve(DIR, '..');
const MCP = JSON.stringify({ mcpServers: { garlic: { type: 'http', url: 'https://garlic.example/p/garlic/mcp' } } });
const HOOK = 'https://discord.com/api/webhooks/1/abc';
const NOW = '2026-12-09T00:00:00Z';

function fakeFetch({ health = [], runs = [], runsStatus = 200, hook = 204, failedStep = {} }) {
  const calls = [];
  const fetch = async (url, options = {}) => {
    calls.push({ url, options });
    if (url === 'https://garlic.example/healthz') {
      const next = health.shift();
      if (next === 'error') throw new Error('연결 실패');
      return { status: next, ok: next === 200 };
    }
    if (url.includes('/actions/workflows/uptime.yml/runs')) {
      return { ok: runsStatus === 200, status: runsStatus, json: async () => ({ workflow_runs: runs }) };
    }
    const jobs = url.match(/\/actions\/runs\/(\d+)\/jobs$/);
    if (jobs) {
      const step = failedStep[jobs[1]] ?? STEP;
      return { ok: true, status: 200, json: async () => ({ jobs: [{ steps: [{ name: 'checkout', conclusion: step === 'checkout' ? 'failure' : 'success' }, { name: STEP, conclusion: step === STEP ? 'failure' : 'skipped' }] }] }) };
    }
    if (url === HOOK) return { ok: hook < 300, status: hook };
    throw new Error(`모르는 주소: ${url}`);
  };
  return { fetch, calls };
}

function context(fetch, env = {}) {
  const lines = [];
  return {
    lines,
    options: {
      env: { GITHUB_REPOSITORY: 'o/r', GH_TOKEN: 't', GITHUB_RUN_ID: '9', GARLIC_OPS_DISCORD_WEBHOOK: HOOK, ...env },
      fetch,
      wait: async () => {},
      log: (line) => lines.push(line),
      now: NOW,
      mcpJson: MCP,
    },
  };
}

function posts(calls) {
  return calls.filter((call) => call.url === HOOK).map((call) => JSON.parse(call.options.body));
}

test('.mcp.json 의 서버 주소에서 /healthz 주소를 만든다', () => {
  assert.equal(healthUrl(MCP), 'https://garlic.example/healthz');
  assert.throws(() => healthUrl('{}'));
});

test('두 번 다 200이 아니어야 멈췄다고 본다', async () => {
  const wait = async () => {};
  assert.deepEqual(await probe('https://garlic.example/healthz', { fetch: fakeFetch({ health: [502, 200] }).fetch, wait }), { up: true, seen: '200' });
  assert.deepEqual(await probe('https://garlic.example/healthz', { fetch: fakeFetch({ health: [502, 'error'] }).fetch, wait }), { up: false, seen: '답 없음' });
  assert.deepEqual(await probe('https://garlic.example/healthz', { fetch: fakeFetch({ health: ['error', 503] }).fetch, wait }), { up: false, seen: '503' });
});

test('직전 상태는 지금 실행을 빼고 성공이나 이 스크립트가 실패한 가장 최근 실행으로 안다', async () => {
  const health = async (run) => run.id !== 6;
  assert.equal(await previousState([{ id: 9, conclusion: 'failure' }, { id: 8, conclusion: 'cancelled' }, { id: 7, conclusion: 'success' }], 9, health), 'up');
  assert.equal(await previousState([{ id: 8, conclusion: 'failure' }], 9, health), 'down');
  assert.equal(await previousState([{ id: 6, conclusion: 'failure' }, { id: 5, conclusion: 'success' }], 9, health), 'up');
  assert.equal(await previousState([{ id: 8, conclusion: 'failure' }], 9, async () => null), null);
  assert.equal(await previousState([], 9, health), null);
});

test('checkout 같은 다른 단계에서 끝난 실행은 직전 상태로 치지 않는다', async () => {
  const { fetch, calls } = fakeFetch({ health: [502, 502], runs: [{ id: 8, conclusion: 'failure' }, { id: 7, conclusion: 'success' }], failedStep: { 8: 'checkout' } });
  assert.equal(await run(context(fetch).options), 1);
  assert.match(posts(calls)[0].content, /답하지 않아요/);
});

test('멈출 때와 돌아올 때만 글을 만든다', () => {
  assert.match(message({ up: false, seen: '502' }, 'up', NOW), /답하지 않아요.*502/);
  assert.match(message({ up: false, seen: '502' }, null, NOW), /답하지 않아요/);
  assert.equal(message({ up: false, seen: '502' }, 'down', NOW), null);
  assert.match(message({ up: true, seen: '200' }, 'down', NOW), /다시 답해요/);
  assert.equal(message({ up: true, seen: '200' }, 'up', NOW), null);
  assert.equal(message({ up: true, seen: '200' }, null, NOW), null);
});

test('멈추면 1로 끝나고 디스코드에 호출 없이 한 번 알린다', async () => {
  const { fetch, calls } = fakeFetch({ health: [502, 502], runs: [{ id: 8, conclusion: 'success' }] });
  const { options, lines } = context(fetch);
  assert.equal(await run(options), 1);
  const sent = posts(calls);
  assert.equal(sent.length, 1);
  assert.deepEqual(sent[0].allowed_mentions, { parse: [] });
  assert.match(sent[0].content, /답하지 않아요/);
  assert.ok(lines.every((line) => !line.includes(HOOK)));
});

test('계속 멈춰 있으면 다시 알리지 않고, 돌아오면 알린다', async () => {
  const still = fakeFetch({ health: [502, 502], runs: [{ id: 8, conclusion: 'failure' }] });
  assert.equal(await run(context(still.fetch).options), 1);
  assert.equal(posts(still.calls).length, 0);

  const back = fakeFetch({ health: [200], runs: [{ id: 8, conclusion: 'failure' }] });
  assert.equal(await run(context(back.fetch).options), 0);
  assert.match(posts(back.calls)[0].content, /다시 답해요/);
});

test('웹훅이 없거나 디스코드 주소가 아니면 보내지 않는다', async () => {
  for (const hook of ['', 'https://example.com/hook']) {
    const { fetch, calls } = fakeFetch({ health: [502, 502] });
    const { options } = context(fetch, { GARLIC_OPS_DISCORD_WEBHOOK: hook });
    assert.equal(await run(options), 1);
    assert.equal(calls.filter((call) => call.options.method === 'POST').length, 0);
  }
});

test('알리지 못하면 직전 상태를 남겨 다음 실행이 다시 알린다', async () => {
  const down = fakeFetch({ health: [502, 502], runs: [{ id: 8, conclusion: 'success' }], hook: 500 });
  assert.equal(await run(context(down.fetch).options), 0);
  assert.equal(posts(down.calls).length, 1);

  const back = fakeFetch({ health: [200], runs: [{ id: 8, conclusion: 'failure' }], hook: 500 });
  assert.equal(await run(context(back.fetch).options), 1);
  assert.equal(posts(back.calls).length, 1);
});

test('직전 실행을 읽지 못하면 멈췄을 때만 알린다', async () => {
  const down = fakeFetch({ health: [502, 502], runsStatus: 403 });
  const { options, lines } = context(down.fetch);
  assert.equal(await run(options), 1);
  assert.equal(posts(down.calls).length, 1);
  assert.ok(lines.includes('직전 실행을 읽지 못했다.'));

  const up = fakeFetch({ health: [200], runsStatus: 403 });
  assert.equal(await run(context(up.fetch).options), 0);
  assert.equal(posts(up.calls).length, 0);
});

test('저장소의 .mcp.json 에서 상태 주소를 만들 수 있다', () => {
  assert.match(healthUrl(fs.readFileSync(path.join(REPO, '.mcp.json'), 'utf8')), /^https:\/\/[^/]+\/healthz$/);
});

test('워크플로의 스텝 이름이 직전 상태를 읽는 이름과 같고, 변수를 켜야 돈다', () => {
  const yml = fs.readFileSync(path.join(REPO, '.github/workflows/uptime.yml'), 'utf8');
  assert.match(yml, new RegExp(`^      - name: ${STEP}\\n        run: node deploy/uptime\\.mjs$`, 'm'));
  assert.match(yml, /vars\.GARLIC_UPTIME == 'on'/);
});

test('예상하지 못한 예외로 죽어도 health 스텝을 실패로 두지 않는다', () => {
  const result = spawnSync(process.execPath, ['--input-type=module', '-e', `
    JSON.parse = () => { throw new Error('부러뜨린 JSON'); };
    process.argv[1] = ${JSON.stringify(path.join(DIR, 'uptime.mjs'))};
    await import(${JSON.stringify(path.join(DIR, 'uptime.mjs'))});
  `], { encoding: 'utf8', env: { PATH: process.env.PATH, GH_TOKEN: 't', GITHUB_REPOSITORY: 'o/r' }, timeout: 120_000 });
  assert.equal(result.status, 0, result.stderr);
  assert.match(result.stdout, /::error::가동 확인 스크립트가 끝까지 가지 못했다: 부러뜨린 JSON/);
});

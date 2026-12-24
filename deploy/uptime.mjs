// 밖에서 Garlic 서버의 /healthz 를 불러 보고, 멈췄거나 돌아왔을 때만 디스코드에 알린다.
// GitHub Actions(.github/workflows/uptime.yml)의 예약이 돌린다(실제로는 몇 시간에 한 번). 저장소가 공개라 실행 기록에는 응답 코드만 찍는다.
// 실행 결과는 "마지막으로 알린 상태"다. 멈췄다고 알렸으면(또는 이미 알려 둔 상태면) 실패(1)로 끝나고, 다음 실행이 그걸 읽는다.
// 알리는 데 실패하면 직전 상태를 그대로 남겨, 다음 실행이 다시 알린다.
import { readFileSync, realpathSync } from 'node:fs';
import { fileURLToPath } from 'node:url';

const WEBHOOK = /^https:\/\/(discord|discordapp)\.com\/api\/webhooks\//;
const WORKFLOW = 'uptime.yml';
export const STEP = 'health';

export function healthUrl(mcpJson) {
  const url = JSON.parse(mcpJson)?.mcpServers?.garlic?.url;
  if (typeof url !== 'string') throw new Error('.mcp.json 에 garlic 서버 주소가 없다.');
  return new URL('/healthz', url).href;
}

export async function probe(url, { fetch, wait, tries = 2, gapMs = 30_000, timeoutMs = 10_000 }) {
  let seen = '답 없음';
  for (let i = 0; i < tries; i++) {
    if (i > 0) await wait(gapMs);
    try {
      const response = await fetch(url, { redirect: 'manual', signal: AbortSignal.timeout(timeoutMs) });
      if (response.status === 200) return { up: true, seen: '200' };
      seen = String(response.status);
    } catch {
      seen = '답 없음';
    }
  }
  return { up: false, seen };
}

// 실패한 실행은 이 스크립트의 스텝(STEP)이 실패했을 때만 "멈췄다"로 본다. checkout 같은 다른 단계에서 끝난 실행은 건너뛴다.
export async function previousState(runs, currentId, stepFailed) {
  for (const run of runs) {
    if (run.id === currentId) continue;
    if (run.conclusion === 'success') return 'up';
    if (run.conclusion !== 'failure') continue;
    const failed = await stepFailed(run);
    if (failed === null) return null;
    if (failed) return 'down';
  }
  return null;
}

export function message(result, previous, now) {
  if (!result.up && previous !== 'down') {
    return `갈릭 서버가 답하지 않아요(${now}, 30초 간격으로 두 번 확인, 마지막 응답: ${result.seen}). 서버에서 docker compose ps 와 logs 를 확인해 주세요.`;
  }
  if (result.up && previous === 'down') {
    return `갈릭 서버가 다시 답해요(${now}).`;
  }
  return null;
}

async function github(env, fetch, path) {
  const api = env.GITHUB_API_URL || 'https://api.github.com';
  if (!env.GITHUB_REPOSITORY || !env.GH_TOKEN) return null;
  try {
    const response = await fetch(`${api}/repos/${env.GITHUB_REPOSITORY}/${path}`, {
      headers: { Authorization: `Bearer ${env.GH_TOKEN}`, Accept: 'application/vnd.github+json' },
      signal: AbortSignal.timeout(10_000),
    });
    return response.ok ? await response.json() : null;
  } catch {
    return null;
  }
}

// 실행 목록을 읽지 못하면 null이다. 그때는 직전 상태를 모르니 멈췄으면 알리고, 돌아왔으면 알리지 않는다.
async function recentRuns(env, fetch) {
  const body = await github(env, fetch, `actions/workflows/${WORKFLOW}/runs?status=completed&per_page=10`);
  return Array.isArray(body?.workflow_runs) ? body.workflow_runs : null;
}

// 그 실행에서 이 스크립트의 스텝이 실패했나. 읽지 못하면 null이다.
async function stepFailed(env, fetch, run) {
  const body = await github(env, fetch, `actions/runs/${run.id}/jobs`);
  if (!Array.isArray(body?.jobs)) return null;
  return body.jobs.some((job) => Array.isArray(job.steps) && job.steps.some((step) => step.name === STEP && step.conclusion === 'failure'));
}

// 보냈거나 보낼 곳이 없으면 true, 보내다 실패하면 false다.
async function notify(webhook, text, { fetch, log }) {
  if (!webhook) {
    log('GARLIC_OPS_DISCORD_WEBHOOK 이 없어서 알리지 않는다.');
    return true;
  }
  if (!WEBHOOK.test(webhook)) {
    log('GARLIC_OPS_DISCORD_WEBHOOK 이 디스코드 웹훅 주소가 아니라서 알리지 않는다.');
    return true;
  }
  try {
    const response = await fetch(webhook, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ content: text, allowed_mentions: { parse: [] } }),
      signal: AbortSignal.timeout(10_000),
    });
    log(response.ok ? '디스코드에 알렸다.' : `디스코드에 알리지 못했다(${response.status}).`);
    return response.ok;
  } catch {
    log('디스코드에 알리지 못했다(연결 실패).');
    return false;
  }
}

export async function run({ env, fetch, wait, log, now, mcpJson, probeOptions = {} }) {
  const result = await probe(healthUrl(mcpJson), { fetch, wait, ...probeOptions });
  log(`상태: ${result.up ? '답한다' : '답하지 않는다'} (${result.seen})`);
  const runs = await recentRuns(env, fetch);
  if (runs === null) log('직전 실행을 읽지 못했다.');
  const previous = runs === null ? null : await previousState(runs, Number(env.GITHUB_RUN_ID), (past) => stepFailed(env, fetch, past));
  const text = message(result, previous, now);
  const told = text ? await notify(env.GARLIC_OPS_DISCORD_WEBHOOK, text, { fetch, log }) : true;
  const announced = told ? result.up : previous !== 'down';
  return announced ? 0 : 1;
}

// 이 스크립트가 예상하지 못한 예외로 죽으면 health 스텝을 실패로 두지 않는다. 실패는 "멈췄다고 알렸다"는 뜻이라서다.
// 대신 실행 화면에 오류 표시만 남긴다.
// 저장소 경로가 심볼릭 링크여도 직접 실행을 알아보도록 실제 경로끼리 견준다.
if (process.argv[1] && realpathSync(process.argv[1]) === realpathSync(fileURLToPath(import.meta.url))) {
  try {
    process.exitCode = await run({
      env: process.env,
      fetch: globalThis.fetch,
      wait: (ms) => new Promise((resolve) => setTimeout(resolve, ms)),
      log: (line) => console.log(line),
      now: new Date().toISOString().replace(/\.\d+Z$/, 'Z'),
      mcpJson: readFileSync(new URL('../.mcp.json', import.meta.url), 'utf8'),
    });
  } catch (error) {
    console.log(`::error::가동 확인 스크립트가 끝까지 가지 못했다: ${error instanceof Error ? error.message : String(error)}`);
    process.exitCode = 0;
  }
}

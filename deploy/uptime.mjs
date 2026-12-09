// 밖에서 Garlic 서버의 /healthz 를 불러 보고, 멈췄거나 돌아왔을 때만 디스코드에 알린다.
// GitHub Actions(.github/workflows/uptime.yml)가 5분마다 돌린다. 저장소가 공개라 실행 기록에는 응답 코드만 찍는다.
// 직전 상태는 이 워크플로의 직전 실행 결과로 안다. 멈췄으면 실패(1)로 끝나서 다음 실행이 그걸 읽는다.
import { readFileSync } from 'node:fs';
import { pathToFileURL } from 'node:url';

const WEBHOOK = /^https:\/\/(discord|discordapp)\.com\/api\/webhooks\//;
const WORKFLOW = 'uptime.yml';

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

export function previousState(runs, currentId) {
  for (const run of runs) {
    if (run.id === currentId) continue;
    if (run.conclusion === 'success') return 'up';
    if (run.conclusion === 'failure') return 'down';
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

async function recentRuns(env, fetch) {
  const api = env.GITHUB_API_URL || 'https://api.github.com';
  if (!env.GITHUB_REPOSITORY || !env.GH_TOKEN) return [];
  try {
    const response = await fetch(`${api}/repos/${env.GITHUB_REPOSITORY}/actions/workflows/${WORKFLOW}/runs?status=completed&per_page=10`, {
      headers: { Authorization: `Bearer ${env.GH_TOKEN}`, Accept: 'application/vnd.github+json' },
      signal: AbortSignal.timeout(10_000),
    });
    if (!response.ok) return [];
    const body = await response.json();
    return Array.isArray(body?.workflow_runs) ? body.workflow_runs : [];
  } catch {
    return [];
  }
}

async function notify(webhook, text, { fetch, log }) {
  if (!webhook) {
    log('GARLIC_OPS_DISCORD_WEBHOOK 이 없어서 알리지 않는다.');
    return;
  }
  if (!WEBHOOK.test(webhook)) {
    log('GARLIC_OPS_DISCORD_WEBHOOK 이 디스코드 웹훅 주소가 아니라서 알리지 않는다.');
    return;
  }
  try {
    const response = await fetch(webhook, {
      method: 'POST',
      headers: { 'Content-Type': 'application/json' },
      body: JSON.stringify({ content: text, allowed_mentions: { parse: [] } }),
      signal: AbortSignal.timeout(10_000),
    });
    log(response.ok ? '디스코드에 알렸다.' : `디스코드에 알리지 못했다(${response.status}).`);
  } catch {
    log('디스코드에 알리지 못했다(연결 실패).');
  }
}

export async function run({ env, fetch, wait, log, now, mcpJson, probeOptions = {} }) {
  const result = await probe(healthUrl(mcpJson), { fetch, wait, ...probeOptions });
  log(`상태: ${result.up ? '답한다' : '답하지 않는다'} (${result.seen})`);
  const previous = previousState(await recentRuns(env, fetch), Number(env.GITHUB_RUN_ID));
  const text = message(result, previous, now);
  if (text) await notify(env.GARLIC_OPS_DISCORD_WEBHOOK, text, { fetch, log });
  return result.up ? 0 : 1;
}

if (process.argv[1] && import.meta.url === pathToFileURL(process.argv[1]).href) {
  const code = await run({
    env: process.env,
    fetch: globalThis.fetch,
    wait: (ms) => new Promise((resolve) => setTimeout(resolve, ms)),
    log: (line) => console.log(line),
    now: new Date().toISOString().replace(/\.\d+Z$/, 'Z'),
    mcpJson: readFileSync(new URL('../.mcp.json', import.meta.url), 'utf8'),
  });
  process.exitCode = code;
}

#!/usr/bin/env node
import { spawn, spawnSync } from 'node:child_process';
import { mkdtempSync, readFileSync, realpathSync, rmSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

export const MARKER = 'garlic-cross-review';
export const DIFF_LIMIT = 300_000;
export const AGY_ARG_LIMIT = 900_000;
export const CODEX_MODEL = 'gpt-6-luna';
export const CODEX_GARLIC_OFF = 'mcp_servers.garlic={url="http://127.0.0.1:9/", enabled=false}';
export const CLAUDE_MODEL = 'claude-opus-5-5';
export const ADVISORY_VENDOR = 'anthropic';
export const CLAUDE_EFFORT = 'xhigh';
export const CLAUDE_READ_TOOLS = 'Read,Grep,Glob';
export const CLAUDE_NO_MCP = '{"mcpServers":{}}';
export const CLAUDE_NO_HOOKS = '{"disableAllHooks":true}';
const TIMEOUT_MS = 15 * 60 * 1000;
export const GROK_TIMEOUT_MS = 40 * 60 * 1000;

export const NO_FINDINGS = '지적 없음';

export const PROMPT = [
  '너는 이 저장소의 코드 리뷰어다. 할 일은 아래 diff 하나를 리뷰하는 것뿐이다. diff는 PR 하나의 변경이다.',
  '저장소 규칙은 AGENTS.md에 있다. CLAUDE.md와 GEMINI.md는 그 파일을 가리킨다. 세션 시작 훅이 시키는 작업 시작 절차(역할 정하기, 역할 적기, Garlic의 brief 부르기, 영역 등록, 작업 기록)는 이 리뷰에 해당하지 않는다. 따르지 않는다. Garlic 도구를 부르지 않고, 역할을 묻거나 적지 않는다.',
  '필요하면 저장소 파일을 읽어 확인한다. 파일을 고치지 않는다.',
  'migrations/는 번호 순으로 모두 적용한 결과가 지금 DB다. 앞 파일의 트리거와 CHECK는 뒤 파일이 지웠을 수 있으니, DB 규칙을 근거로 삼기 전에 마지막 파일까지 확인한다. 앱 계정의 권한은 번호 파일 뒤에 적용되는 R_app_grants.sql에 있다.',
  '찾을 것: 잘못 동작하는 코드(버그, 경계 조건, 동시에 들어오는 요청), 보안 문제(비밀 값, 권한, 입력 검사), 빠진 시험, 저장소 규칙 위반.',
  'PR 하나는 한 가지 일만 한다(AGENTS.md). 서로 떼어 낼 수 있는 일이 둘 이상 섞였으면 [보통]으로 지적하고, 어떻게 나눌지를 근거에 적는다.',
  '찾지 않을 것: 취향, 이름 바꾸기 제안, 칭찬, 요약.',
  '답은 두 모양 가운데 하나다. 다른 글(머리말, 요약, 질문, 코드 블록)을 붙이면 리뷰로 세지 않는다.',
  '- 지적이 있으면 지적마다 한 줄: [높음|보통|낮음] 파일:줄 - 무엇이 문제인지와 근거. 코드를 읽어 확인하지 않은 지적은 끝에 (추측)을 붙인다.',
  `- 지적이 없으면 "${NO_FINDINGS}" 한 줄만.`,
  '한국어로 쓴다.',
].join('\n');

const FINDING = /^(?:[-*]\s+|\d+[.)]\s+)?\[(?:높음|보통|낮음)\]\s+(?:`[^`]+:\d+(?:-\d+)?`|[^\s`]+:\d+(?:-\d+)?)\s+-\s+\S/;

export function isReview(text) {
  const lines = text.split('\n').map((line) => line.trim()).filter(Boolean);
  if (lines.length === 1 && lines[0].replace(/\.$/, '') === NO_FINDINGS) return true;
  return lines.length > 0 && lines.every((line) => FINDING.test(line));
}

export function parseArgs(argv) {
  const options = { pr: null, base: null, post: true };
  const value = (i, flag) => {
    const next = argv[i];
    if (next === undefined || next.startsWith('--')) throw new Error(`${flag} 뒤에 값이 없다. 예: ${flag === '--pr' ? '--pr 76' : '--base origin/main'}`);
    return next;
  };
  for (let i = 0; i < argv.length; i++) {
    if (argv[i] === '--pr') options.pr = value(++i, '--pr');
    else if (argv[i] === '--base') options.base = value(++i, '--base');
    else if (argv[i] === '--no-post') options.post = false;
    else throw new Error(`모르는 옵션이다: ${argv[i]}. 쓸 수 있는 것: --pr <번호>, --base <브랜치>, --no-post`);
  }
  return options;
}

export function withDeletedFiles(diff, deleted) {
  const paths = deleted.split('\n').filter(Boolean);
  if (paths.length === 0) return diff;
  return `${diff}\n----- 통째로 지운 파일(내용은 싣지 않았다. 아직 이 파일을 부르는 곳이 diff에 있으면 지적한다) -----\n${paths.join('\n')}\n`;
}

export function trimDiff(diff, limit = DIFF_LIMIT) {
  if (diff.length <= limit) return { text: diff, cut: false };
  return { text: diff.slice(0, limit), cut: true };
}

export const AGY_NOTE = '터미널 명령은 쓰지 않는다. 파일은 파일 읽기 도구로만 읽는다.';
export const AGY_MODE_IGNORED = /--mode plan has no effect/;
export const GROK_MODEL = 'grok-4.7';
export const GROK_READ_TOOLS = 'read_file,grep,glob,list_dir';
export const GROK_READ_ONLY = ['--tools', GROK_READ_TOOLS, '--disallowed-tools', 'search_tool,use_tool', '--sandbox', 'read-only', '--deny', 'Edit', '--deny', 'Bash', '--deny', 'MCPTool', '--deny', 'WebFetch', '--deny', 'WebSearch', '--disable-web-search', '--no-subagents', '--no-memory', '--no-auto-update', '--reasoning-effort', 'medium', '--output-format', 'streaming-json'];
export function grokFinalText(jsonl, failed = false) {
  let text = '';
  const errors = [];
  for (const line of jsonl.split('\n')) {
    let event;
    try { event = JSON.parse(line); } catch { if (line.trim()) errors.push(line.trim()); continue; }
    if (!event || typeof event !== 'object') continue;
    if (event.type === 'tool_call') text = '';
    if (event.type === 'text' && typeof event.data === 'string') text += event.data;
    if (event.type === 'error') errors.push(String(event.message ?? JSON.stringify(event)));
  }
  return failed ? [...errors, text].filter(Boolean).join('\n') : text;
}

export const GROK_NO_EXTRAS = {
  GROK_CLAUDE_MCPS_ENABLED: '0',
  GROK_CURSOR_MCPS_ENABLED: '0',
  GROK_CLAUDE_HOOKS_ENABLED: '0',
  GROK_CURSOR_HOOKS_ENABLED: '0',
  GROK_CLAUDE_AGENTS_ENABLED: '0',
  GROK_CLAUDE_SKILLS_ENABLED: '0',
  GROK_CLAUDE_RULES_ENABLED: '0',
  GROK_CURSOR_AGENTS_ENABLED: '0',
  GROK_CURSOR_SKILLS_ENABLED: '0',
  GROK_CURSOR_RULES_ENABLED: '0',
  GROK_WRITE_FILE: '0',
  GROK_SUBAGENTS: '0',
};

export function sameHead(pr, localHead) {
  if (pr.headRefOid === localHead) return null;
  return `PR(#${pr.number})의 마지막 커밋(${pr.headRefOid.slice(0, 7)})과 지금 작업 폴더(${localHead.slice(0, 7)})가 다르다. 그 PR 브랜치를 받아 최신으로 맞춘 뒤 다시 돌린다.`;
}

export function withoutParentSession(env) {
  const { CLAUDECODE, CLAUDE_CODE_ENTRYPOINT, ...rest } = env;
  return rest;
}

export function reviewers(diff, outFile, grokCwd) {
  const input = `${PROMPT}\n\n----- diff -----\n${diff}`;
  const agyPrompt = `${AGY_NOTE}\n${input}`;
  const tooLong = Buffer.byteLength(agyPrompt) > AGY_ARG_LIMIT;
  return [
    {
      name: 'Gemini (Antigravity)',
      vendor: 'google',
      command: 'agy',
      args: ['-p', agyPrompt, '--mode', 'plan', '--sandbox'],
      unsafe: AGY_MODE_IGNORED,
      input: '',
      skip: tooLong ? `질문과 diff가 ${AGY_ARG_LIMIT}바이트를 넘어 명령 인자로 넘기지 않았다. agy는 프롬프트를 인자로 받고 macOS 인자 한도가 약 1MB다.` : undefined,
    },
    {
      name: `Codex (${CODEX_MODEL})`,
      vendor: 'openai',
      command: 'codex',
      args: [
        'exec', '-c', `model="${CODEX_MODEL}"`, '-c', 'model_reasoning_effort="high"', '--sandbox', 'read-only', '--ephemeral',
        '--disable', 'hooks', '-c', 'project_doc_max_bytes=0', '-c', CODEX_GARLIC_OFF,
        '-o', outFile, '-',
      ],
      input,
      outFile,
    },
    {
      name: `Grok (${GROK_MODEL})`,
      vendor: 'xai',
      command: 'grok',
      args: ['-p', agyPrompt, '--model', GROK_MODEL, ...GROK_READ_ONLY],
      env: { ...process.env, ...GROK_NO_EXTRAS },
      cwd: grokCwd,
      timeoutMs: GROK_TIMEOUT_MS,
      finalText: grokFinalText,
      input: '',
      skip: tooLong ? `질문과 diff가 ${AGY_ARG_LIMIT}바이트를 넘어 명령 인자로 넘기지 않았다. grok은 프롬프트를 인자로 받고 macOS 인자 한도가 약 1MB다.` : undefined,
    },
    {
      name: `Claude (${CLAUDE_MODEL})`,
      vendor: 'anthropic',
      command: 'claude',
      args: [
        '-p', '--model', CLAUDE_MODEL, '--effort', CLAUDE_EFFORT, '--tools', CLAUDE_READ_TOOLS,
        '--strict-mcp-config', '--mcp-config', CLAUDE_NO_MCP, '--settings', CLAUDE_NO_HOOKS,
        '--disable-slash-commands', '--no-session-persistence',
      ],
      env: withoutParentSession(process.env),
      input,
    },
  ];
}

export function failureReason(output, vendor) {
  const quota = quotaLine(output, vendor);
  if (quota) return `사용량 한도에 걸렸다. 한도가 풀린 뒤 다시 돌린다: ${quota}`;
  if (vendor === 'google' && /authentication required/i.test(output)) return '로그인이 안 돼 있다. 터미널에서 Garlic 폴더로 가서 agy를 한 번 실행해 로그인한다.';
  if (vendor === 'google' && /trust/i.test(output)) return '믿는 폴더가 아니다. Garlic 폴더에서 agy를 한 번 실행해 이 폴더를 믿는다고 고른다.';
  if (vendor === 'openai' && /not supported when using Codex/.test(output)) return '이 계정에서 쓸 수 없는 모델이다. review.mjs의 CODEX_MODEL을 codex debug models 목록에 있는 것으로 바꾼다.';
  if (vendor === ADVISORY_VENDOR && /not logged in|please run \/login|invalid api key/i.test(output)) return 'Claude Code에 로그인이 안 돼 있다. 터미널에서 claude를 한 번 실행해 로그인한다.';
  if (vendor === 'xai' && /^spawn \S+ ENOENT$/.test(output.trim())) return `grok이 깔려 있지 않거나 꺼져 있어 건너뛰었다. 고르는 리뷰어라 머지 조건에는 영향이 없다. 쓰려면 Grok Build CLI를 깔고 grok login으로 로그인한 뒤, grok inspect로 읽기 전용 막기가 듣는지 확인하고 ${GROK_SWITCH}=1로 켠다.`;
  if (/^spawn \S+ ENOENT$/.test(output.trim())) return '프로그램이 깔려 있지 않다. agy, codex, claude가 깔린 컴퓨터에서 다시 돌린다.';
  return output.trim().split('\n').slice(-5).join('\n') || '아무것도 출력하지 않고 끝났다.';
}

function reviewed(result) {
  return result.ok && isReview(result.output);
}

const QUOTA_LINE = {
  google: /^error: Individual quota reached\b/,
  openai: /^ERROR: You.ve hit your usage limit\b/,
};
const QUOTA_TAIL = 5;
const OPTIONAL_VENDORS = new Set(['xai']);

function quotaLine(output, vendor) {
  const pattern = QUOTA_LINE[vendor];
  if (!pattern) return null;
  const tail = output.split('\n').map((line) => line.trim()).filter(Boolean).slice(-QUOTA_TAIL);
  return tail.find((line) => pattern.test(line)) ?? null;
}

export function quotaHit(result) {
  return !result.ok && quotaLine(result.output, result.vendor) !== null;
}

export function notInstalled(result) {
  return !result.ok && /^spawn \S+ ENOENT$/.test(result.output.trim());
}

export function allOutsideQuota(results) {
  const outside = results.filter((result) => result.vendor !== ADVISORY_VENDOR && !(OPTIONAL_VENDORS.has(result.vendor) && notInstalled(result)));
  return outside.length > 0 && outside.every(quotaHit);
}

function section(result) {
  if (reviewed(result)) return result.output.trim();
  if (result.ok) return `정해 둔 답 모양("${NO_FINDINGS}" 또는 [높음|보통|낮음] 파일:줄 - 지적)이 아니라 리뷰로 세지 않았다. 받은 답:\n\n${result.output.trim().split('\n').map((line) => `> ${line}`).join('\n')}`;
  return `리뷰하지 못했다. ${failureReason(result.output, result.vendor)}`;
}

export function report({ head, results, cut }) {
  const outside = results.filter((result) => result.vendor !== ADVISORY_VENDOR && reviewed(result)).length;
  const quota = !cut && allOutsideQuota(results) && results.some((result) => result.vendor === ADVISORY_VENDOR && reviewed(result));
  const ok = cut ? 0 : outside + (quota ? 1 : 0);
  const lines = [
    `<!-- ${MARKER} head=${head} ok=${ok} -->`,
    `## 교차 리뷰 (커밋 ${head.slice(0, 7)})`,
    '',
    '같은 질문을 여러 회사의 모델에게 보내 받은 리뷰다. 지적마다 맞는지 따져서 고치거나, 고치지 않는 이유를 답글로 남긴다.',
  ];
  if (cut) lines.push('', `diff가 ${DIFF_LIMIT}자를 넘어 앞부분만 리뷰했다. 전체를 리뷰하지 못했다. PR을 작게 나눠 다시 돌린다. 머지는 사람이 한다.`);
  else if (quota) lines.push('', '한도 예외: 다른 회사 리뷰어(Gemini, Codex, 깔려 있고 켜져 있으면 Grok)가 모두 사용량 한도로 리뷰하지 못해서, 이번에는 Claude 리뷰를 머지 조건에 셌다. 한도가 풀리면 다시 돌려 다른 회사 리뷰를 받는 것이 낫다.');
  else if (ok === 0 && results.some(reviewed)) lines.push('', 'Claude의 리뷰는 덧붙이는 리뷰라 머지 조건에 세지 않는다. 사람이 머지하려면 다른 회사 리뷰어(Gemini, Codex, Grok) 가운데 하나의 리뷰가 있어야 한다. 그들이 모두 사용량 한도로만 실패했을 때는 Claude 리뷰를 센다.');
  for (const result of results) {
    lines.push('', `### ${result.name}`, '', section(result));
  }
  return `${lines.join('\n')}\n`;
}

function readIfExists(file) {
  try {
    return readFileSync(file, 'utf8');
  } catch {
    return '';
  }
}

export function run(reviewer, timeoutMs = reviewer.timeoutMs ?? TIMEOUT_MS) {
  if (reviewer.skip) return Promise.resolve({ name: reviewer.name, vendor: reviewer.vendor, ok: false, output: reviewer.skip });
  return new Promise((resolve) => {
    let stdout = '';
    let stderr = '';
    let timedOut = false;
    let settled = false;
    const finish = (result) => {
      if (settled) return;
      settled = true;
      clearTimeout(timer);
      clearTimeout(killer);
      resolve({ name: reviewer.name, vendor: reviewer.vendor, ...result });
    };
    const child = spawn(reviewer.command, reviewer.args, { stdio: ['pipe', 'pipe', 'pipe'], env: reviewer.env ?? process.env, cwd: reviewer.cwd });
    let killer;
    const timer = setTimeout(() => {
      timedOut = true;
      child.kill('SIGTERM');
      killer = setTimeout(() => child.kill('SIGKILL'), 10_000);
    }, timeoutMs);
    child.stdout.on('data', (chunk) => { stdout += chunk; });
    child.stderr.on('data', (chunk) => { stderr += chunk; });
    child.stdin.on('error', () => {});
    child.on('error', (error) => finish({ ok: false, output: error.message }));
    child.on('close', (code) => {
      if (timedOut) return finish({ ok: false, output: `${Math.round(timeoutMs / 60000)}분 안에 끝나지 않아 멈췄다.` });
      if (reviewer.unsafe?.test(stderr)) return finish({ ok: false, output: `읽기 전용 모드가 듣지 않았다는 경고가 나와 리뷰로 세지 않았다. 리뷰어에 주는 플래그를 고친다: ${stderr.trim()}` });
      if (code !== 0) return finish({ ok: false, output: `${stderr}\n${reviewer.finalText ? reviewer.finalText(stdout, true) : stdout}` });
      const text = reviewer.outFile ? readIfExists(reviewer.outFile) : reviewer.finalText ? reviewer.finalText(stdout) : stdout;
      finish({ ok: text.trim().length > 0, output: text.trim() ? text : stderr });
    });
    child.stdin.end(reviewer.input);
  });
}

function git(...args) {
  const result = spawnSync('git', args, { encoding: 'utf8', maxBuffer: 64 * 1024 * 1024 });
  if (result.status !== 0) throw new Error(`git ${args.join(' ')} 실패: ${result.stderr.trim()}`);
  return result.stdout;
}

/**
 * origin/<브랜치>를 기준으로 쓰기 전에 받아 온다. 이 컴퓨터의 origin/<브랜치>가 오래됐으면 그 뒤에 머지된 남의 변경까지
 * 이 PR의 diff로 리뷰하게 된다. 받지 못하면 있는 것으로 견주고 경고 문장을 돌려준다. 받았거나 origin/ 기준이 아니면 null.
 */
export function refreshBase(base, run = spawnSync) {
  const found = /^origin\/(.+)$/.exec(base);
  if (!found) return null;
  const result = run('git', ['fetch', '--quiet', 'origin', found[1]], { encoding: 'utf8' });
  if (result.status === 0) return null;
  return `${base}를 받아 오지 못해 이 컴퓨터에 있는 ${base}와 견준다. 오래된 판이면 남의 변경이 diff에 섞인다: ${(result.stderr ?? '').trim()}`;
}

export const GROK_SWITCH = 'GARLIC_REVIEW_GROK';

export function grokOff(env, installed) {
  if (!installed) return 'spawn grok ENOENT';
  if (env[GROK_SWITCH] !== '1') return 'spawn grok ENOENT';
  return undefined;
}

function onPath(command) {
  return spawnSync('sh', ['-c', `command -v ${command}`], { encoding: 'utf8' }).status === 0;
}

function findPr(target) {
  const args = ['pr', 'view', ...(target ? [target] : []), '--json', 'number,headRefOid,baseRefName'];
  const result = spawnSync('gh', args, { encoding: 'utf8' });
  return result.status === 0 ? JSON.parse(result.stdout) : null;
}

async function main() {
  const options = parseArgs(process.argv.slice(2));
  const head = git('rev-parse', 'HEAD').trim();
  const pr = options.post || options.pr ? findPr(options.pr) : null;
  if ((options.post || options.pr) && !pr) {
    process.stderr.write(`PR${options.pr ? `(#${options.pr})` : ''}을 찾지 못해 리뷰하지 않았다. 브랜치를 푸시해 PR을 만들거나 --pr에 있는 PR 번호를 적어 다시 돌린다.\n`);
    return 1;
  }
  if (pr) {
    const mismatch = sameHead(pr, head);
    if (mismatch) {
      process.stderr.write(`${mismatch}\n`);
      return 1;
    }
  }
  const base = options.base ?? (pr ? `origin/${pr.baseRefName}` : 'origin/main');
  const stale = refreshBase(base);
  if (stale) process.stderr.write(`${stale}\n`);
  const range = `${base}...HEAD`;
  const { text, cut } = trimDiff(withDeletedFiles(git('diff', '--diff-filter=d', range), git('diff', '--name-only', '--diff-filter=D', range)));
  if (!text.trim()) {
    process.stderr.write(`${base}와 다른 점이 없어 리뷰하지 않았다.\n`);
    return 1;
  }
  const dir = mkdtempSync(path.join(tmpdir(), 'cross-review-'));
  const grokCopy = path.join(dir, 'grok-copy');
  try {
    const list = reviewers(text, path.join(dir, 'codex.md'), grokCopy);
    const grok = list.find((reviewer) => reviewer.vendor === 'xai');
    grok.skip ??= grokOff(process.env, onPath('grok'));
    if (!grok.skip) {
      const added = spawnSync('git', ['-c', 'core.hooksPath=/dev/null', 'worktree', 'add', '--detach', '--quiet', grokCopy, head], { encoding: 'utf8' });
      if (added.status !== 0) grok.skip = `Grok을 돌릴 임시 폴더를 만들지 못해 건너뛰었다: ${added.stderr.trim()}`;
    }
    const results = await Promise.all(list.map((reviewer) => run(reviewer)));
    const body = report({ head, results, cut });
    process.stdout.write(body);
    if (!options.post) return 0;
    const file = path.join(dir, 'report.md');
    writeFileSync(file, body);
    const posted = spawnSync('gh', ['pr', 'comment', String(pr.number), '--body-file', file], { encoding: 'utf8' });
    if (posted.status !== 0) {
      process.stderr.write(`PR(#${pr.number})에 댓글을 달지 못했다: ${posted.stderr}\n`);
      return 1;
    }
    process.stderr.write(`PR(#${pr.number})에 교차 리뷰를 댓글로 달았다.\n`);
    return 0;
  } finally {
    spawnSync('git', ['worktree', 'remove', '--force', grokCopy]);
    rmSync(dir, { recursive: true, force: true });
  }
}

// 저장소 경로가 심볼릭 링크여도 직접 실행을 알아보도록 실제 경로끼리 견준다.
if (process.argv[1] && realpathSync(process.argv[1]) === realpathSync(fileURLToPath(import.meta.url))) {
  main().then((code) => process.exit(code), (error) => { process.stderr.write(`${error.message}\n`); process.exit(1); });
}

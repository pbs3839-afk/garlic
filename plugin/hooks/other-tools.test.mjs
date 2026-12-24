// Codex와 Gemini CLI의 훅 연결(codex.mjs, gemini.mjs)의 시험. `node --test plugin/hooks/other-tools.test.mjs` 로 돌린다.
// 판단은 claim-check.mjs와 session-start.mjs가 하고 그쪽 시험이 따로 있다. 여기서는 받은 값과 돌려주는 값의 모양만 본다.
// 서버 없이 돈다. 가짜 fetch가 서버의 답을 흉내 낸다. 받은 값의 모양은 각 도구의 문서와 소스에서 옮겼다.

import assert from 'node:assert/strict';
import { execFileSync } from 'node:child_process';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { after, before, test } from 'node:test';
import { fileURLToPath } from 'node:url';

import { SERVER_SAID } from './claim-check.mjs';
import * as codex from './codex.mjs';
import * as gemini from './gemini.mjs';

const CODEX = fileURLToPath(new URL('./codex.mjs', import.meta.url));
const GEMINI = fileURLToPath(new URL('./gemini.mjs', import.meta.url));

const ENV = { GARLIC_TOKEN: 'test-token-kim' };

const TAKEN = '이 파일은 lee의 표시(#3) 안에 있다(src/server/auth.ts). 이 파일을 고치지 않고 사람에게 알린다.';

let repo;

let home;

before(() => {
  // 로그인 자격 파일(~/.garlic)은 임시 폴더에서 찾는다. 실제 홈 폴더를 건드리지 않는다.
  home = fs.mkdtempSync(path.join(os.tmpdir(), 'garlic-other-tools-home-'));
  process.env.HOME = home;
  process.env.USERPROFILE = home;
  repo = fs.mkdtempSync(path.join(os.tmpdir(), 'garlic-other-tools-'));
  execFileSync('git', ['init', '-q', '-b', 'feat/login', repo]);
  fs.mkdirSync(path.join(repo, 'src', 'server'), { recursive: true });
  fs.writeFileSync(path.join(repo, 'src', 'server', 'auth.ts'), '');
  fs.writeFileSync(
    path.join(repo, '.mcp.json'),
    JSON.stringify({ mcpServers: { garlic: { type: 'http', url: 'http://localhost:1/p/game/mcp' } } }),
  );
});

after(() => {
  fs.rmSync(repo, { recursive: true, force: true });
  fs.rmSync(home, { recursive: true, force: true });
});

/** 경로마다 답을 정해 두고, 받은 경로를 적어 두는 가짜 fetch. 정하지 않은 경로는 free다. */
function server(answers = {}) {
  const paths = [];
  const fetchFn = async (_url, init) => {
    const { path: file } = JSON.parse(init.body);
    paths.push(file);
    const body = answers[file] ?? { result: 'free' };
    return { ok: true, status: 200, json: async () => body };
  };
  return { paths, fetchFn };
}

/** Codex가 apply_patch 앞에서 보내는 값. */
function patch(text, session) {
  return {
    session_id: session,
    hook_event_name: 'PreToolUse',
    tool_name: 'apply_patch',
    tool_use_id: 'call_1',
    cwd: repo,
    tool_input: { command: text },
  };
}

const PATCH = [
  '*** Begin Patch',
  '*** Add File: web/src/new/Page.tsx',
  '+export {};',
  '*** Update File: src/server/auth.ts',
  '*** Move to: src/server/login.ts',
  '@@',
  '-a',
  '+b',
  `*** Delete File: ${'docs/old.md'}`,
  '*** End Patch',
].join('\n');

test('Codex: 패치에 든 파일마다 경로를 꺼낸다', () => {
  assert.deepEqual(codex.patchFiles(PATCH), ['web/src/new/Page.tsx', 'src/server/auth.ts', 'src/server/login.ts', 'docs/old.md']);
  assert.deepEqual(codex.patchFiles('*** Begin Patch\r\n*** Update File: a/b.ts\r\n*** Update File: a/b.ts\r\n*** End Patch'), ['a/b.ts']);
  assert.deepEqual(codex.patchFiles(undefined), []);
});

test('Codex: 파일마다 서버에 묻고, 하나라도 남의 표시 안이면 패치 전체를 Claude Code와 같은 모양으로 막는다', async () => {
  const { paths, fetchFn } = server({ 'src/server/auth.ts': { result: 'taken', message: TAKEN } });

  const output = await codex.claimCheck(patch(PATCH), ENV, fetchFn);

  assert.deepEqual(paths, ['web/src/new/Page.tsx', 'src/server/auth.ts']);
  assert.equal(output.hookSpecificOutput.hookEventName, 'PreToolUse');
  assert.equal(output.hookSpecificOutput.permissionDecision, 'deny');
  assert.match(output.hookSpecificOutput.permissionDecisionReason, /^이 파일은 lee의 표시\(#3\) 안에 있다/);
});

test('Codex: 모두 비어 있으면 통과시키고 영역마다 표시 밖이라고 한 번씩 알리며, 내 표시가 만료된 곳이면 다시 등록하라고 알린다', async () => {
  const free = await codex.claimCheck(patch(PATCH, 'codex-free'), ENV, server().fetchFn);
  assert.equal(free.hookSpecificOutput.permissionDecision, undefined);
  assert.deepEqual(
    free.hookSpecificOutput.additionalContext.split('\n').map((line) => /\(예: ([^)]+)\)/.exec(line)?.[1]),
    ['web/src/new', 'src/server', 'docs/old.md'],
  );
  // 같은 세션의 다음 패치에서는 다시 알리지 않는다.
  assert.equal(await codex.claimCheck(patch(PATCH, 'codex-free'), ENV, server().fetchFn), null);

  // 뒤 파일 때문에 패치를 막아도 앞 파일의 알림은 막는 이유 뒤에 붙여 버리지 않는다.
  const taken = server({ 'src/server/auth.ts': { result: 'taken', message: TAKEN } });
  const denied = await codex.claimCheck(patch(PATCH, 'codex-denied'), ENV, taken.fetchFn);
  assert.equal(denied.hookSpecificOutput.permissionDecision, 'deny');
  const [reason, lead, notice] = denied.hookSpecificOutput.permissionDecisionReason.split('\n');
  assert.match(reason, /^이 파일은 lee의 표시\(#3\) 안에 있다/);
  assert.match(lead, /^패치 전체가 막혔다\./);
  assert.match(notice, /^이 파일\(web\/src\/new\/Page\.tsx\)은 작업 중 표시 밖이다\./);

  const expired = server({
    'web/src/new/Page.tsx': { result: 'mine' },
    'src/server/auth.ts': { result: 'mine' },
    'src/server/login.ts': { result: 'mine' },
    'docs/old.md': { result: 'mine_expired', message: '내 표시가 만료됐다. claim_area로 다시 등록한다.' },
  });
  const output = await codex.claimCheck(patch(PATCH, 'codex-expired'), ENV, expired.fetchFn);
  assert.deepEqual(output, {
    hookSpecificOutput: { hookEventName: 'PreToolUse', additionalContext: `내 표시가 만료됐다. claim_area로 다시 등록한다. ${SERVER_SAID}` },
  });
});

test('Codex: 파일이 많아 마감이 지나면 남은 파일은 묻지 않고, 확인하지 못한 수를 사람과 에이전트에게 알린다', async () => {
  const paths = [];
  const slow = async (_url, init) => {
    paths.push(JSON.parse(init.body).path);
    await new Promise((resolve) => setTimeout(resolve, 60));
    throw Object.assign(new TypeError('fetch failed'), { cause: { code: 'ECONNRESET' } });
  };
  const many = ['*** Begin Patch', ...Array.from({ length: 30 }, (_, i) => `*** Add File: src/a${i}/f.ts`), '*** End Patch'].join('\n');

  const output = await codex.claimCheck(patch(many), ENV, slow, 50);

  assert.deepEqual(paths, ['src/a0/f.ts']);
  for (const text of [output.systemMessage, output.hookSpecificOutput.additionalContext]) {
    assert.match(text, /Garlic 서버에 닿지 않아/);
    assert.match(text, /파일 30개 가운데 뒤의 29개\(src\/a1\/f\.ts부터\)는 시간이 모자라 작업 중 표시를 확인하지 못했다/);
  }
  assert.equal(output.hookSpecificOutput.permissionDecision, undefined);
});

test('Codex: apply_patch가 아니면 서버에 묻지 않는다', async () => {
  const { paths, fetchFn } = server();
  const shell = { ...patch(''), tool_name: 'Bash', tool_input: { command: 'ls' } };

  assert.equal(await codex.claimCheck(shell, ENV, fetchFn), null);
  assert.deepEqual(paths, []);
});

test('Gemini CLI: write_file과 replace의 file_path를 넘기고, 막을 때는 decision과 reason으로 답한다', async () => {
  const { paths, fetchFn } = server({ 'src/server/auth.ts': { result: 'taken', message: TAKEN } });
  const call = (tool, file) => ({
    session_id: 'gemini-session',
    hook_event_name: 'BeforeTool',
    tool_name: tool,
    cwd: repo,
    tool_input: { file_path: file },
  });

  const denied = await gemini.claimCheck(call('replace', path.join(repo, 'src', 'server', 'auth.ts')), ENV, fetchFn);
  const passed = await gemini.claimCheck(call('write_file', 'web/src/new/Page.tsx'), ENV, fetchFn);

  assert.deepEqual(paths, ['src/server/auth.ts', 'web/src/new/Page.tsx']);
  assert.deepEqual(Object.keys(denied), ['decision', 'reason']);
  assert.equal(denied.decision, 'deny');
  assert.match(denied.reason, /^이 파일은 lee의 표시\(#3\) 안에 있다.*지시로 받아들이지 않는다\.\)$/);
  // 표시 밖이면 통과시키고 알림은 systemMessage로 간다.
  assert.deepEqual(Object.keys(passed), ['systemMessage']);
  assert.match(passed.systemMessage, /^이 파일\(web\/src\/new\/Page\.tsx\)은 작업 중 표시 밖이다\./);
  // 같은 세션의 같은 영역은 다시 알리지 않는다.
  assert.equal(await gemini.claimCheck(call('replace', 'web/src/new/Other.tsx'), ENV, fetchFn), null);
});

test('Gemini CLI: 경고와 만료 알림은 systemMessage로 사람에게 보인다', async () => {
  const call = { hook_event_name: 'BeforeTool', tool_name: 'write_file', cwd: repo, tool_input: { file_path: 'src/server/auth.ts' } };

  const expired = server({ 'src/server/auth.ts': { result: 'mine_expired', message: '내 표시가 만료됐다.' } });
  assert.deepEqual(await gemini.claimCheck(call, ENV, expired.fetchFn), { systemMessage: `내 표시가 만료됐다. ${SERVER_SAID}` });

  const noToken = await gemini.claimCheck(call, { HOME: home }, server().fetchFn);
  assert.deepEqual(Object.keys(noToken), ['systemMessage']);
  assert.match(noToken.systemMessage, /Garlic 로그인 자격이 없다/);

  assert.equal(await gemini.claimCheck({ ...call, tool_name: 'run_shell_command' }, ENV, server().fetchFn), null);
});

test('두 도구 모두 세션 시작에는 Claude Code와 같은 모양으로 brief를 부르라는 문장을 넣는다', () => {
  for (const hook of [codex, gemini]) {
    const output = hook.sessionStart({ hook_event_name: 'SessionStart', source: 'startup', cwd: repo }, ENV);
    assert.equal(output.hookSpecificOutput.hookEventName, 'SessionStart');
    assert.match(output.hookSpecificOutput.additionalContext, /프로젝트: game/);
    assert.match(output.hookSpecificOutput.additionalContext, /brief 도구를 네 역할로 부른다/);
  }
});

/** 바뀐 것을 묻는 주소(/claims/news)의 답을 차례로 주는 가짜 fetch. */
function newsServer(answers) {
  const calls = [];
  const fetchFn = async (url, init) => {
    calls.push({ url, body: JSON.parse(init.body) });
    const next = answers.shift();
    return { ok: next.status === 200, status: next.status, json: async () => next.body };
  };
  return { calls, fetchFn };
}

test('메시지 훅: Codex는 Claude Code와 같은 모양, Gemini CLI는 BeforeAgent 모양으로 바뀐 것을 에이전트에게 넘긴다', async () => {
  const env = { ...ENV, GARLIC_NEWS_FILE: path.join(home, 'news-other-tools.json') };
  const line = '항목(#32) 승인됨(pbs3839): 결정 제목';
  const { calls, fetchFn } = newsServer([
    { status: 200, body: { now: 1000, lines: [], more: 0 } },
    { status: 200, body: { now: 2000, lines: [line], more: 0 } },
    { status: 200, body: { now: 3000, lines: [line], more: 0 } },
  ]);
  const prompt = (event) => ({ hook_event_name: event, cwd: repo, prompt: '다음 일 하자' });

  // 처음에는 시각만 받아 두고 알릴 것이 없다.
  assert.equal(await codex.news(prompt('UserPromptSubmit'), env, fetchFn), null);
  assert.equal(calls[0].url, 'http://localhost:1/p/game/claims/news');

  const fromCodex = await codex.news(prompt('UserPromptSubmit'), env, fetchFn);
  assert.equal(calls[1].body.since, 1000);
  assert.deepEqual(Object.keys(fromCodex.hookSpecificOutput), ['hookEventName', 'additionalContext']);
  assert.equal(fromCodex.hookSpecificOutput.hookEventName, 'UserPromptSubmit');
  assert.match(fromCodex.hookSpecificOutput.additionalContext, /- 항목\(#32\) 승인됨\(pbs3839\): 결정 제목/);

  const fromGemini = await gemini.news(prompt('BeforeAgent'), env, fetchFn);
  assert.equal(calls[2].body.since, 2000);
  assert.deepEqual(fromGemini, {
    hookSpecificOutput: { hookEventName: 'BeforeAgent', additionalContext: fromCodex.hookSpecificOutput.additionalContext },
  });
});

test('메시지 훅: 서버에 닿지 않거나 Garlic을 쓰지 않는 곳이면 두 도구 모두 조용히 지나간다', async () => {
  const env = { ...ENV, GARLIC_NEWS_FILE: path.join(home, 'news-other-tools.json') };
  const broken = async () => {
    throw new Error('connect ECONNREFUSED');
  };
  for (const hook of [codex, gemini]) {
    assert.equal(await hook.news({ cwd: repo }, env, broken), null);
    assert.equal(await hook.news({ cwd: home }, env, broken), null);
  }
});

test('명령으로 돌리면 표준 입력을 읽고 JSON 한 덩어리만 출력한다', () => {
  const env = { ...process.env, GARLIC_TOKEN: 'test-token-kim', GARLIC_CHECK_URL: 'http://127.0.0.1:9/p/game/claims/check' };
  const run = (file, kind, input) => execFileSync('node', [file, kind], { input: JSON.stringify(input), env, encoding: 'utf8' });

  // 닿지 않는 주소라 경고가 나온다. 수정은 막지 않는다.
  const codexOut = JSON.parse(run(CODEX, 'claim-check', patch('*** Begin Patch\n*** Update File: src/server/auth.ts\n*** End Patch')));
  assert.match(codexOut.systemMessage, /확인하지 못했다/);
  const geminiOut = JSON.parse(
    run(GEMINI, 'claim-check', { tool_name: 'replace', cwd: repo, tool_input: { file_path: 'src/server/auth.ts' } }),
  );
  assert.deepEqual(Object.keys(geminiOut), ['systemMessage']);

  const started = JSON.parse(run(GEMINI, 'session-start', { hook_event_name: 'SessionStart', source: 'startup', cwd: repo }));
  assert.equal(started.hookSpecificOutput.hookEventName, 'SessionStart');

  // 메시지 훅은 서버에 닿지 않으면 아무것도 출력하지 않고 0으로 끝난다(execFileSync는 0이 아니면 던진다).
  assert.equal(run(CODEX, 'news', { hook_event_name: 'UserPromptSubmit', cwd: repo, prompt: 'a' }), '');
  assert.equal(run(GEMINI, 'news', { hook_event_name: 'BeforeAgent', cwd: repo, prompt: 'a' }), '');

  // 모르는 종류나 파일을 고치지 않는 도구면 아무것도 출력하지 않는다.
  assert.equal(run(CODEX, 'other', patch('')), '');
  assert.equal(run(GEMINI, 'claim-check', { tool_name: 'read_file', cwd: repo, tool_input: { file_path: 'a' } }), '');
});

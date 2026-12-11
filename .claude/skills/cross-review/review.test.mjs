import assert from 'node:assert/strict';
import { test } from 'node:test';
import { mkdtempSync, realpathSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import path from 'node:path';
import { AGY_ARG_LIMIT, AGY_MODE_IGNORED, AGY_NOTE, CLAUDE_EFFORT, CLAUDE_MODEL, CLAUDE_NO_HOOKS, CLAUDE_NO_MCP, CLAUDE_READ_TOOLS, CODEX_GARLIC_OFF, DIFF_LIMIT, GROK_MODEL, GROK_SWITCH, GROK_TIMEOUT_MS, MARKER, PROMPT, failureReason, grokFinalText, grokOff, isReview, parseArgs, refreshBase, report, reviewers, run, sameHead, trimDiff, withDeletedFiles, withoutParentSession } from './review.mjs';

test('옵션을 읽고 모르는 옵션이나 값 없는 옵션은 거절한다', () => {
  assert.deepEqual(parseArgs([]), { pr: null, base: null, post: true });
  assert.deepEqual(parseArgs(['--pr', '76', '--base', 'origin/dev', '--no-post']), { pr: '76', base: 'origin/dev', post: false });
  assert.throws(() => parseArgs(['--fix']), /모르는 옵션/);
  assert.throws(() => parseArgs(['--pr']), /--pr 뒤에 값이 없다/);
  assert.throws(() => parseArgs(['--pr', '--no-post']), /--pr 뒤에 값이 없다/);
  assert.throws(() => parseArgs(['--base']), /--base 뒤에 값이 없다/);
});

test('리뷰어에 정해 둔 환경 변수로만 프로그램을 띄운다', async () => {
  const show = 'console.log(process.env.CLAUDECODE ?? "없음")';
  const parent = { ...process.env, CLAUDECODE: '1' };
  assert.equal((await run(node(show, { env: parent }))).output, '1\n');
  assert.equal((await run(node(show, { env: withoutParentSession(parent) }))).output, '없음\n');
});

test('DB 규칙은 마지막 변경 파일까지 보고 판단하라고 묻는다', () => {
  assert.match(PROMPT, /마지막 파일까지 확인한다/);
  assert.match(PROMPT, /R_app_grants\.sql/);
});

test('PR이 한 가지 일만 하는지 묻는다', () => {
  assert.match(PROMPT, /PR 하나는 한 가지 일만 한다/);
});

const node = (code, extra = {}) => ({ name: '시험', vendor: 'test', command: process.execPath, args: ['-e', code], input: '', ...extra });

test('리뷰어가 답을 내면 성공, 실패하거나 결과 파일이 없거나 시간이 넘으면 실패로 돌려준다', async () => {
  assert.deepEqual(await run(node('console.log("지적 없음")')), { name: '시험', vendor: 'test', ok: true, output: '지적 없음\n' });

  const failed = await run(node('console.error("authentication required"); process.exit(3)'));
  assert.equal(failed.ok, false);
  assert.match(failed.output, /authentication required/);

  const dir = mkdtempSync(path.join(tmpdir(), 'review-test-'));
  const missing = await run(node('process.exit(0)', { outFile: path.join(dir, 'none.md') }));
  assert.equal(missing.ok, false);

  const written = path.join(dir, 'out.md');
  writeFileSync(written, '[낮음] a.mjs:1 - 예시');
  assert.equal((await run(node('process.exit(0)', { outFile: written }))).ok, true);

  const slow = await run(node('setTimeout(() => {}, 60000)'), 300);
  assert.equal(slow.ok, false);
  assert.match(slow.output, /끝나지 않아 멈췄다/);
  const ownLimit = await run(node('setTimeout(() => {}, 60000)', { timeoutMs: 300 }));
  assert.equal(ownLimit.ok, false);
  assert.match(ownLimit.output, /끝나지 않아 멈췄다/);
});

test('없는 프로그램은 깔려 있지 않다고 알린다', async () => {
  const absent = await run({ name: '없음', command: 'garlic-no-such-reviewer', args: [], input: '' });
  assert.equal(absent.ok, false);
  assert.match(failureReason(absent.output), /깔려 있지 않다/);
});

test('네 리뷰어는 같은 질문을 받고 읽기 전용으로만 돈다', () => {
  const [gemini, codex, grok, claude] = reviewers('diff 본문', '/tmp/out.md');
  assert.equal(claude.command, 'claude');
  assert.equal(claude.input, codex.input);
  assert.equal(gemini.command, 'agy');
  assert.equal(gemini.args[0], '-p');
  assert.equal(gemini.args[1], `${AGY_NOTE}\n${codex.input}`);
  assert.deepEqual(gemini.args.slice(2), ['--mode', 'plan', '--sandbox']);
  assert.ok(!gemini.args[1].startsWith('/'));
  assert.ok(codex.args.includes('read-only'));
  assert.ok(codex.input.startsWith(PROMPT));
  assert.ok(codex.input.endsWith('diff 본문'));
  assert.ok(![...gemini.args, ...codex.args, ...grok.args, ...claude.args].some((arg) => /yolo|danger|full-access|--trust|bypass|acceptEdits|always-approve/.test(arg)));
});

test('Grok은 같은 질문을 인자로 받고 읽기 도구만 쓰며, MCP·훅·에이전트 지침 없이 돈다', () => {
  const [gemini, , grok] = reviewers('diff 본문', '/tmp/out.md', '/tmp/grok-copy');
  assert.equal(grok.command, 'grok');
  assert.equal(grok.cwd, '/tmp/grok-copy');
  assert.equal(grok.timeoutMs, GROK_TIMEOUT_MS);
  assert.equal(gemini.timeoutMs, undefined);
  assert.equal(grok.vendor, 'xai');
  assert.deepEqual(grok.args.slice(0, 2), ['-p', gemini.args[1]]);
  const after = (flag, value) => grok.args.some((arg, i) => arg === flag && grok.args[i + 1] === value);
  assert.ok(after('--sandbox', 'read-only'));
  assert.ok(after('--model', GROK_MODEL));
  assert.match(GROK_MODEL, /^grok-/);
  for (const tool of ['Edit', 'Bash', 'MCPTool', 'WebFetch', 'WebSearch']) assert.ok(after('--deny', tool), tool);
  assert.ok(after('--tools', 'read_file,grep,glob,list_dir'));
  assert.ok(after('--disallowed-tools', 'search_tool,use_tool'));
  for (const flag of ['--disable-web-search', '--no-subagents', '--no-memory', '--no-auto-update']) assert.ok(grok.args.includes(flag), flag);
  for (const name of ['GROK_CLAUDE_MCPS_ENABLED', 'GROK_CURSOR_MCPS_ENABLED', 'GROK_CLAUDE_HOOKS_ENABLED', 'GROK_CURSOR_HOOKS_ENABLED', 'GROK_CLAUDE_AGENTS_ENABLED', 'GROK_CLAUDE_SKILLS_ENABLED', 'GROK_CLAUDE_RULES_ENABLED', 'GROK_CURSOR_AGENTS_ENABLED', 'GROK_CURSOR_SKILLS_ENABLED', 'GROK_CURSOR_RULES_ENABLED', 'GROK_WRITE_FILE', 'GROK_SUBAGENTS']) assert.equal(grok.env[name], '0', name);

  const long = reviewers('가'.repeat(400_000), '/tmp/out.md')[2];
  assert.match(long.skip, /grok은 프롬프트를 인자로 받고/);
});

test('Grok은 깔려 있고 사람이 켰을 때만 돌고, 아니면 깔려 있지 않은 것과 같이 건너뛴다', () => {
  const [, , grok] = reviewers('diff 본문', '/tmp/out.md');
  const skipped = (skip) => ({ name: grok.name, vendor: grok.vendor, ok: false, output: skip });
  assert.equal(grokOff({ [GROK_SWITCH]: '1' }, true), undefined);
  for (const [env, installed] of [[{}, true], [{ [GROK_SWITCH]: '1' }, false], [{ [GROK_SWITCH]: 'true' }, true]]) {
    const skip = grokOff(env, installed);
    assert.ok(skip);
    assert.match(failureReason(skip, 'xai'), /깔려 있지 않거나 꺼져 있어 건너뛰었다/);
    assert.match(report({ head: 'abc123', cut: false, results: [skipped(skip)] }), new RegExp(GROK_SWITCH));
  }
});

test('Grok의 답은 마지막 도구 호출 뒤의 글만 쓴다', () => {
  const events = [
    { type: 'text', data: '코드를 읽겠습니다.' },
    { type: 'tool_call', toolName: 'read_file' },
    { type: 'text', data: '확인합니다.' },
    { type: 'tool_call', toolName: 'grep' },
    { type: 'thought', data: '생각' },
    { type: 'text', data: '[보통] a.mjs:1 - 지적' },
    { type: 'text', data: '\n[낮음] b.mjs:2 - 지적' },
    { type: 'end', stopReason: 'end_turn' },
  ];
  const answer = grokFinalText(`${events.map((event) => JSON.stringify(event)).join('\n')}\n깨진 줄`);
  assert.equal(answer, '[보통] a.mjs:1 - 지적\n[낮음] b.mjs:2 - 지적');
  assert.ok(isReview(answer));
  assert.equal(grokFinalText('json이 아닌 출력'), '');
  assert.equal(grokFinalText('null\n3\n"글"'), '');

  const withError = [{ type: 'error', message: '도구 거절' }, { type: 'tool_call' }, { type: 'text', data: '지적 없음' }].map((event) => JSON.stringify(event)).join('\n');
  assert.equal(grokFinalText(withError), '지적 없음');
  assert.equal(grokFinalText(withError, true), '도구 거절\n지적 없음');
  assert.equal(grokFinalText('Error: Not signed in', true), 'Error: Not signed in');
});

test('run은 리뷰어의 cwd에서 프로그램을 돌린다', async () => {
  const dir = mkdtempSync(path.join(tmpdir(), 'review-cwd-'));
  const result = await run({ name: 'pwd', vendor: 'xai', command: 'pwd', args: [], input: '', cwd: dir });
  assert.equal(result.ok, true);
  assert.equal(realpathSync(result.output.trim()), realpathSync(dir));
});

test('Grok이 깔려 있지 않으면 건너뛰고, 한도 예외 판정에서도 빼며, 리뷰하면 머지 조건에 센다', () => {
  const [gemini, codex, grok, claude] = reviewers('diff 본문', '/tmp/out.md');
  const result = (reviewer, ok, output) => ({ name: reviewer.name, vendor: reviewer.vendor, ok, output });
  const geminiQuota = result(gemini, false, 'error: Individual quota reached. Resets in 116h.');
  const codexQuota = result(codex, false, 'ERROR: You’ve hit your usage limit. Upgrade to Plus to continue using Codex');
  const claudeOk = result(claude, true, '지적 없음');

  const absent = report({ head: 'abc123', cut: false, results: [geminiQuota, codexQuota, result(grok, false, 'spawn grok ENOENT'), claudeOk] });
  assert.match(absent, /ok=1 -->/);
  assert.match(absent, /grok이 깔려 있지 않거나 꺼져 있어 건너뛰었다/);

  const grokBroken = report({ head: 'abc123', cut: false, results: [geminiQuota, codexQuota, result(grok, false, 'error: not logged in'), claudeOk] });
  assert.match(grokBroken, /ok=0 -->/);

  const grokReviewed = report({ head: 'abc123', cut: false, results: [geminiQuota, codexQuota, result(grok, true, '지적 없음'), claudeOk] });
  assert.match(grokReviewed, /ok=1 -->/);
  assert.doesNotMatch(grokReviewed, /한도 예외:/);
});

test('Claude는 읽기 도구만 쓰고, 훅과 Garlic 도구 없이 xhigh로 돈다', () => {
  const [, , , claude] = reviewers('diff 본문', '/tmp/out.md');
  const after = (flag, value) => claude.args.some((arg, i) => arg === flag && claude.args[i + 1] === value);
  assert.ok(after('--tools', CLAUDE_READ_TOOLS));
  assert.deepEqual(CLAUDE_READ_TOOLS.split(','), ['Read', 'Grep', 'Glob']);
  assert.ok(after('--effort', CLAUDE_EFFORT));
  assert.equal(CLAUDE_EFFORT, 'xhigh');
  assert.ok(claude.args.includes('--strict-mcp-config'));
  assert.ok(after('--mcp-config', CLAUDE_NO_MCP));
  assert.deepEqual(JSON.parse(CLAUDE_NO_MCP), { mcpServers: {} });
  assert.ok(after('--settings', CLAUDE_NO_HOOKS));
  assert.equal(JSON.parse(CLAUDE_NO_HOOKS).disableAllHooks, true);
  assert.ok(claude.args.includes('--no-session-persistence'));
  assert.ok(claude.args.includes('--disable-slash-commands'));
  assert.ok(after('--model', CLAUDE_MODEL));
  assert.equal(CLAUDE_MODEL, 'claude-opus-5-5');
  assert.match(PROMPT, /저장소 규칙은 AGENTS\.md에 있다/);
  assert.equal(claude.env.CLAUDECODE, undefined);
  assert.equal(claude.env.CLAUDE_CODE_ENTRYPOINT, undefined);
  assert.deepEqual(withoutParentSession({ CLAUDECODE: '1', CLAUDE_CODE_ENTRYPOINT: 'cli', PATH: '/bin' }), { PATH: '/bin' });
});

test('Claude의 리뷰는 머지 조건(ok)에 세지 않고, 그것만 성공하면 이유를 적는다', () => {
  const [gemini, codex, grok, claude] = reviewers('diff 본문', '/tmp/out.md');
  const result = (reviewer, ok, output) => ({ name: reviewer.name, vendor: reviewer.vendor, ok, output });
  const alone = report({ head: 'abc123', cut: false, results: [
    result(gemini, false, 'Error: authentication required'),
    result(codex, false, 'command not found'),
    result(claude, true, '지적 없음'),
  ] });
  assert.match(alone, /ok=0 -->/);
  assert.match(alone, /Claude의 리뷰는 덧붙이는 리뷰라 머지 조건에 세지 않는다/);

  const all = report({ head: 'abc123', cut: false, results: [
    result(gemini, true, '지적 없음'),
    result(codex, true, '지적 없음'),
    result(claude, true, '지적 없음'),
  ] });
  assert.match(all, /ok=2 -->/);
  assert.doesNotMatch(all, /덧붙이는 리뷰/);
});

test('다른 회사 리뷰어가 모두 한도로만 실패하면 Claude 리뷰를 머지 조건에 센다', () => {
  const [gemini, codex, grok, claude] = reviewers('diff 본문', '/tmp/out.md');
  const result = (reviewer, ok, output) => ({ name: reviewer.name, vendor: reviewer.vendor, ok, output });
  const geminiQuota = result(gemini, false, 'error: Individual quota reached. Resets in 116h.\nAGY_ERROR: {"status":"RESOURCE_EXHAUSTED"}');
  const codexQuota = result(codex, false, 'ERROR: You’ve hit your usage limit. Upgrade to Plus to continue using Codex');
  const both = report({ head: 'abc123', cut: false, results: [geminiQuota, codexQuota, result(claude, true, '지적 없음')] });
  assert.match(both, /ok=1 -->/);
  assert.match(both, /한도 예외/);

  const oneOther = report({ head: 'abc123', cut: false, results: [geminiQuota, result(codex, false, 'command not found'), result(claude, true, '지적 없음')] });
  assert.match(oneOther, /ok=0 -->/);
  assert.doesNotMatch(oneOther, /한도 예외:/);

  const claudeFailed = report({ head: 'abc123', cut: false, results: [geminiQuota, codexQuota, result(claude, true, '역할을 알려 주세요.')] });
  assert.match(claudeFailed, /ok=0 -->/);

  const cut = report({ head: 'abc123', cut: true, results: [geminiQuota, codexQuota, result(claude, true, '지적 없음')] });
  assert.match(cut, /ok=0 -->/);
});

test('한도 판정은 실패 출력의 끝줄에 찍힌 그 리뷰어의 한도 문장만 본다', () => {
  const [gemini, codex, grok, claude] = reviewers('diff 본문', '/tmp/out.md');
  const result = (reviewer, ok, output) => ({ name: reviewer.name, vendor: reviewer.vendor, ok, output });
  const claudeOk = result(claude, true, '지적 없음');
  const geminiQuota = result(gemini, false, 'error: Individual quota reached. Resets in 116h.');
  const quotedInDiff = result(codex, false, `+  openai: /^ERROR: You.ve hit your usage limit/,\n+ RESOURCE_EXHAUSTED quota reached\n${'diff 줄\n'.repeat(10)}ERROR: stream disconnected before completion`);
  assert.match(report({ head: 'abc123', cut: false, results: [geminiQuota, quotedInDiff, claudeOk] }), /ok=0 -->/);

  const geminiSkipped = result(gemini, false, '질문과 diff가 900000바이트를 넘어 명령 인자로 넘기지 않았다.');
  const codexQuota = result(codex, false, 'ERROR: You’ve hit your usage limit. Upgrade to Plus to continue using Codex');
  assert.match(report({ head: 'abc123', cut: false, results: [geminiSkipped, codexQuota, claudeOk] }), /ok=0 -->/);

  const geminiRateLimited = result(gemini, false, 'AGY_ERROR: {"status":"RESOURCE_EXHAUSTED","error_code":429}');
  assert.match(report({ head: 'abc123', cut: false, results: [geminiRateLimited, codexQuota, claudeOk] }), /ok=0 -->/);

  const codexWithOtherVendorText = result(codex, false, 'error: Individual quota reached. Resets in 1h.');
  assert.match(report({ head: 'abc123', cut: false, results: [geminiQuota, codexWithOtherVendorText, claudeOk] }), /ok=0 -->/);
});

test('Codex는 저장소 지침(AGENTS.md), 훅, Garlic 도구 없이 돈다', () => {
  const [, codex] = reviewers('diff 본문', '/tmp/out.md');
  const after = (flag, value) => codex.args.some((arg, i) => arg === flag && codex.args[i + 1] === value);
  assert.ok(after('--disable', 'hooks'));
  assert.ok(after('-c', 'project_doc_max_bytes=0'));
  assert.ok(after('-c', CODEX_GARLIC_OFF));
  assert.match(CODEX_GARLIC_OFF, /enabled=false/);
  assert.match(PROMPT, /Garlic 도구를 부르지 않고, 역할을 묻거나 적지 않는다/);
});

test('정해 둔 모양의 답만 리뷰로 센다', () => {
  for (const answer of [
    '지적 없음',
    '지적 없음.\n',
    '[높음] src/a.mjs:12 - 빈 값을 거르지 않는다',
    '[보통] .claude/skills/cross-review/review.mjs:40-44 - 시간 한도가 0이면 바로 멈춘다 (추측)\n\n[낮음] `web/src/b.ts:3` - 시험이 없다',
    '- [낮음] a.mjs:1 - 예시\n1. [보통] b.mjs:2 - 예시',
    '[낮음] `docs/새 문서.md:7` - 공백이 든 경로',
  ]) assert.equal(isReview(answer), true, answer);
  for (const answer of [
    '',
    '저장소에 `reviewer` 역할이 없어 Garlic brief를 부르지 못했습니다. 역할 키를 정해 주세요.',
    '지적 없음 (Garlic brief를 부르지 못했다)',
    '지적 없음\n역할을 정해 주면 다시 리뷰한다.',
    '리뷰 결과입니다.\n[높음] a.mjs:1 - 버그',
    '[높음] a.mjs:1 - 버그\n어느 역할로 일할지 알려 주세요.',
    '[높음] a.mjs - 줄 번호가 없다',
    '[치명] a.mjs:1 - 모르는 등급',
    '```\n지적 없음\n```',
  ]) assert.equal(isReview(answer), false, answer);
});

test('리뷰가 아닌 답은 성공으로 세지 않고 받은 답을 인용해 보인다', () => {
  const body = report({
    head: 'abc123',
    cut: false,
    results: [
      { name: 'Gemini', ok: true, output: '지적 없음' },
      { name: 'Codex', ok: true, output: '저장소에 reviewer 역할이 없어 brief를 부르지 못했습니다.\n역할 키를 정해 주세요.' },
    ],
  });
  assert.ok(body.startsWith(`<!-- ${MARKER} head=abc123 ok=1 -->`));
  assert.match(body, /### Codex\n\n정해 둔 답 모양.*리뷰로 세지 않았다\. 받은 답:\n\n> 저장소에 reviewer 역할이 없어 brief를 부르지 못했습니다\.\n> 역할 키를 정해 주세요\./);

  const none = report({ head: 'abc123', cut: false, results: [{ name: 'Codex', ok: true, output: '역할을 알려 주세요.' }] });
  assert.ok(none.startsWith(`<!-- ${MARKER} head=abc123 ok=0 -->`));
});

test('PR의 마지막 커밋과 지금 작업 폴더가 다르면 리뷰하지 않고 이유를 알린다', () => {
  const pr = { number: 80, headRefOid: 'aaaaaaa111', baseRefName: 'main' };
  assert.equal(sameHead(pr, 'aaaaaaa111'), null);
  assert.match(sameHead(pr, 'bbbbbbb222'), /PR\(#80\)의 마지막 커밋\(aaaaaaa\)과 지금 작업 폴더\(bbbbbbb\)가 다르다/);
});

test('diff가 길면 잘라 보내고 잘랐다고 표시한다', () => {
  assert.deepEqual(trimDiff('짧다'), { text: '짧다', cut: false });
  const long = trimDiff('x'.repeat(DIFF_LIMIT + 5));
  assert.equal(long.text.length, DIFF_LIMIT);
  assert.equal(long.cut, true);
});

test('보고에는 머지 훅이 읽는 표시(커밋, 성공한 리뷰어 수)가 들어간다', () => {
  const body = report({
    head: 'abcdef1234567890',
    cut: false,
    results: [
      { name: 'Gemini', vendor: 'google', ok: false, output: 'Error: authentication required' },
      { name: 'Codex', ok: true, output: '[보통] a.mjs:3 - 빈 값을 거르지 않는다\n' },
    ],
  });
  assert.ok(body.startsWith(`<!-- ${MARKER} head=abcdef1234567890 ok=1 -->`));
  assert.match(body, /### Gemini\n\n리뷰하지 못했다\. 로그인이 안 돼 있다/);
  assert.match(body, /### Codex\n\n\[보통\] a\.mjs:3/);
});

test('diff를 잘라 보냈으면 리뷰어가 성공했어도 ok=0으로 적어 머지를 막게 한다', () => {
  const body = report({ head: 'abc123', cut: true, results: [{ name: 'Codex', ok: true, output: '지적 없음' }] });
  assert.ok(body.startsWith(`<!-- ${MARKER} head=abc123 ok=0 -->`));
  assert.match(body, /PR을 작게 나눠/);
});

test('실패 이유를 고치는 방법과 함께 알려 준다', () => {
  assert.match(failureReason('Error: authentication required', 'google'), /agy를 한 번 실행해 로그인/);
  assert.match(failureReason('workspace is not trusted', 'google'), /믿는다고 고른다/);
  assert.match(failureReason("The 'x' model is not supported when using Codex", 'openai'), /CODEX_MODEL/);
  assert.match(failureReason('Not logged in · Please run /login', 'anthropic'), /claude를 한 번 실행해 로그인/);
  assert.doesNotMatch(failureReason('Not logged in · Please run /login', 'openai'), /claude를 한 번 실행해 로그인/);
  for (const vendor of ['openai', 'anthropic']) {
    assert.doesNotMatch(failureReason('Error: authentication required', vendor), /agy/);
    assert.doesNotMatch(failureReason('workspace is not trusted', vendor), /agy/);
  }
  assert.match(failureReason('spawn gemini ENOENT'), /깔려 있지 않다\. agy, codex, claude가 깔린 컴퓨터에서/);
  assert.doesNotMatch(failureReason('diff에 spawn gemini ENOENT가 있다\nquota reached', 'openai'), /깔려 있지 않다/);
  assert.equal(failureReason('\n'), '아무것도 출력하지 않고 끝났다.');
  const agyQuota = 'warning: --mode plan has no effect while slash command expansion is disabled.\nerror: Individual quota reached. Resets in 93h9m33s.\nAGY_ERROR: {"status":"RESOURCE_EXHAUSTED"}';
  assert.equal(failureReason(agyQuota, 'google'), '사용량 한도에 걸렸다. 한도가 풀린 뒤 다시 돌린다: error: Individual quota reached. Resets in 93h9m33s.');
  assert.match(failureReason('ERROR: You’ve hit your usage limit. Try again later.', 'openai'), /^사용량 한도에 걸렸다/);
  assert.doesNotMatch(failureReason('error: Individual quota reached.', 'openai'), /사용량 한도/);
});

test('통째로 지운 파일은 내용 대신 이름만 덧붙여 diff 한도를 아낀다', () => {
  assert.equal(withDeletedFiles('diff --git a/x b/x\n', ''), 'diff --git a/x b/x\n');
  const text = withDeletedFiles('diff --git a/x b/x\n', 'web/src/admin/App.tsx\nweb/index.html\n');
  assert.match(text, /^diff --git a\/x b\/x\n/);
  assert.match(text, /통째로 지운 파일\(내용은 싣지 않았다\. 아직 이 파일을 부르는 곳이 diff에 있으면 지적한다\)/);
  assert.match(text, /\nweb\/src\/admin\/App\.tsx\nweb\/index\.html\n$/);
});

test('Gemini에 넘길 인자가 macOS 한도에 닿을 만큼 길면 돌리지 않고 이유를 남긴다', async () => {
  const [shortGemini] = reviewers('diff --git a/x b/x\n', '/tmp/out.md');
  assert.equal(shortGemini.skip, undefined);

  const korean = '가'.repeat(Math.ceil(AGY_ARG_LIMIT / 3) + 10);
  const [gemini, codex] = reviewers(korean, '/tmp/out.md');
  assert.match(gemini.skip, /명령 인자로 넘기지 않았다/);
  assert.equal(codex.skip, undefined);

  const result = await run(gemini);
  assert.equal(result.ok, false);
  assert.match(result.output, /명령 인자로 넘기지 않았다/);
});

test('origin/ 기준은 diff 전에 받아 오고, 받지 못하면 경고만 한다', () => {
  const calls = [];
  const ok = (cmd, args) => {
    calls.push([cmd, ...args]);
    return { status: 0, stderr: '' };
  };
  assert.equal(refreshBase('origin/main', ok), null);
  assert.deepEqual(calls, [['git', 'fetch', '--quiet', 'origin', 'main']]);
  assert.equal(refreshBase('main', ok), null);
  assert.equal(refreshBase('abc1234', ok), null);
  assert.equal(calls.length, 1);
  const warning = refreshBase('origin/release/1', () => ({ status: 128, stderr: 'fatal: 연결 실패\n' }));
  assert.match(warning, /origin\/release\/1를 받아 오지 못해 이 컴퓨터에 있는 origin\/release\/1와 견준다.*fatal: 연결 실패$/);
});

test('읽기 전용 모드가 듣지 않았다는 경고가 나오면 종료 코드가 0이어도 리뷰로 세지 않는다', async () => {
  const script = "process.stderr.write('warning: --mode plan has no effect while slash command expansion is disabled.\\n'); process.stdout.write('지적 없음\\n');";
  const result = await run({ name: 'agy 흉내', vendor: 'google', command: process.execPath, args: ['-e', script], unsafe: AGY_MODE_IGNORED, input: '' });
  assert.equal(result.ok, false);
  assert.match(result.output, /읽기 전용 모드가 듣지 않았다/);
  const [gemini] = reviewers('diff 본문', '/tmp/out.md');
  assert.equal(gemini.unsafe, AGY_MODE_IGNORED);
  const body = report({ head: 'abc123', results: [{ ...result, name: 'Gemini' }] });
  assert.match(body, /리뷰하지 못했다\. 읽기 전용 모드가 듣지 않았다/);
});

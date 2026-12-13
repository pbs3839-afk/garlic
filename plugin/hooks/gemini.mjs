#!/usr/bin/env node
// Gemini CLI의 훅을 Claude Code 훅(claim-check.mjs, session-start.mjs, news.mjs)에 잇는다. 판단은 그 파일들이 하고, 여기서는 모양만 바꾼다.
//
//   node gemini.mjs session-start   세션 시작(SessionStart). 받은 값과 돌려주는 값의 모양이 Claude Code와 같아서 그대로 넘긴다.
//   node gemini.mjs claim-check     파일 수정 전(BeforeTool, write_file과 replace). tool_input.file_path를 claim-check에 넘긴다.
//   node gemini.mjs news            메시지를 받은 뒤 에이전트가 일하기 전(BeforeAgent). Claude Code의 UserPromptSubmit에 해당한다.
//                                   hookSpecificOutput.additionalContext를 Gemini CLI가 <hook_context>로 감싸 메시지 뒤에 붙인다.
//                                   hookEventName만 BeforeAgent로 바꾼다. 실패하면 아무것도 내지 않고 0으로 끝난다.
//                                   확인한 곳(2026-11-24, v0.71.1): packages/core/src/hooks/types.ts의 BeforeAgentOutput,
//                                   packages/core/src/core/client.ts에서 additionalContext를 붙이는 곳
//
// 돌려주는 값이 Claude Code와 다르다.
// - 막을 때: {"decision": "deny", "reason": 문장}. 문장은 도구의 오류로 에이전트에게 간다.
// - 경고와 "내 표시가 만료됐다", "작업 중 표시 밖이다"는 알림: {"systemMessage": 문장}. Gemini CLI는 BeforeTool의 additionalContext를 쓰지 않아서
//   이 알림은 사람에게만 보이고 에이전트에게는 가지 않는다.
//
// 확인한 문서(2026-11-18): https://geminicli.com/docs/hooks/ , https://geminicli.com/docs/hooks/reference/
// 도구 이름과 입력값은 google-gemini/gemini-cli v0.68.0의 packages/core/src/tools/definitions/base-declarations.ts,
// 출력을 읽는 방법은 packages/core/src/hooks/types.ts 에서 읽었다.
// 셸 명령(run_shell_command)으로 파일을 고치는 것은 Claude Code 훅과 같이 막지 않는다.
// 자격은 claim-check.mjs와 같다. 훅 전용 로그인(login.mjs)의 ~/.garlic/credentials.json에 이 서버의 항목이 있으면 그것을, 없으면 GARLIC_TOKEN을 쓴다.

import fs from 'node:fs';
import { fileURLToPath } from 'node:url';

import * as claim from './claim-check.mjs';
import * as changes from './news.mjs';
import * as start from './session-start.mjs';

const FILE_TOOLS = ['write_file', 'replace'];

/** 파일 수정 전. 통과면 null. */
export async function claimCheck(input, env = process.env, fetchFn = fetch) {
  if (!FILE_TOOLS.includes(input?.tool_name)) {
    return null;
  }
  const output = await claim.decide(
    { tool_name: 'Write', tool_input: { file_path: input.tool_input?.file_path }, cwd: input.cwd, session_id: input.session_id },
    env,
    fetchFn,
  );
  if (!output) {
    return null;
  }
  const specific = output.hookSpecificOutput ?? {};
  if (specific.permissionDecision === 'deny') {
    return { decision: 'deny', reason: specific.permissionDecisionReason };
  }
  return { systemMessage: output.systemMessage ?? specific.additionalContext };
}

/** 세션 시작. 받은 값(cwd, source)과 돌려주는 값의 모양이 Claude Code와 같다. */
export function sessionStart(input, env = process.env) {
  return start.decide(input, env);
}

/** 메시지를 받은 뒤. 지난번 메시지 뒤에 바뀐 것이 없거나 묻지 못했으면 null. */
export async function news(input, env = process.env, fetchFn = fetch) {
  const output = await changes.decide(input, env, fetchFn).catch(() => null);
  const context = output?.hookSpecificOutput?.additionalContext;
  return context ? { hookSpecificOutput: { hookEventName: 'BeforeAgent', additionalContext: context } } : null;
}

async function main(kind) {
  let raw = '';
  for await (const chunk of process.stdin) {
    raw += chunk;
  }
  const input = JSON.parse(raw);
  const output =
    kind === 'claim-check'
      ? await claimCheck(input)
      : kind === 'session-start'
        ? sessionStart(input)
        : kind === 'news'
          ? await news(input)
          : null;
  // Gemini CLI는 표준 출력 전체를 JSON으로 읽는다. 다른 글은 내지 않는다.
  if (output) {
    process.stdout.write(JSON.stringify(output));
  }
}

if (process.argv[1] && fs.realpathSync(process.argv[1]) === fs.realpathSync(fileURLToPath(import.meta.url))) {
  main(process.argv[2]).catch((error) => {
    if (process.argv[2] === 'news') {
      process.exit(0); // 메시지마다 도는 훅이라 조용히 지나간다.
    }
    // 훅이 망가져도 수정을 막지 않는다. 0도 2도 아닌 코드는 막지 않는 경고다.
    process.stderr.write(`Garlic의 Gemini CLI 훅이 실패했다: ${error?.message ?? error}\n`);
    process.exit(1);
  });
}

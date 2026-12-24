#!/usr/bin/env node
// Codex의 훅을 Claude Code 훅(claim-check.mjs, session-start.mjs, news.mjs)에 잇는다. 판단은 그 파일들이 하고, 여기서는 모양만 바꾼다.
//
//   node codex.mjs session-start   세션 시작(SessionStart). 받은 값과 돌려주는 값의 모양이 Claude Code와 같아서 그대로 넘긴다.
//   node codex.mjs claim-check     파일 수정 전(PreToolUse, apply_patch). 패치에 든 파일마다 claim-check의 판단을 부른다.
//   node codex.mjs news            메시지를 보낼 때(UserPromptSubmit). 받은 값(cwd)과 돌려주는 값(hookSpecificOutput.additionalContext)의
//                                  모양이 Claude Code와 같아서 그대로 넘긴다. 실패하면 아무것도 내지 않고 0으로 끝난다.
//                                  확인한 곳(2026-11-24): codex-rs/hooks/schema/generated/user-prompt-submit.command.*.schema.json
//
// Codex는 파일을 apply_patch 도구로 고친다. 훅이 받는 tool_name은 apply_patch이고, tool_input.command에 패치 글이 통째로 든다.
// 패치 글에서 "*** Add File: ", "*** Update File: ", "*** Delete File: ", "*** Move to: " 줄의 경로를 꺼낸다.
// 파일 하나라도 남의 표시 안이면 패치 전체를 막는다. 돌려주는 JSON은 Claude Code와 같은 모양(hookSpecificOutput)을 Codex가 받는다.
//
// 확인한 문서(2026-11-18): https://learn.chatgpt.com/docs/hooks (developers.openai.com/codex/hooks 에서 넘어간다)
// 입력과 출력의 모양은 openai/codex 저장소의 codex-rs/hooks/schema/generated/*.schema.json,
// 패치의 줄 머리는 codex-rs/apply-patch/src/parser.rs 에서 읽었다.
// 셸 명령(Bash)으로 파일을 고치는 것은 Claude Code 훅과 같이 막지 않는다.
// 자격은 claim-check.mjs와 같다. 훅 전용 로그인(login.mjs)의 ~/.garlic/credentials.json에 이 서버의 항목이 있으면 그것을, 없으면 GARLIC_TOKEN을 쓴다.

import fs from 'node:fs';
import { fileURLToPath } from 'node:url';

import * as claim from './claim-check.mjs';
import * as changes from './news.mjs';
import * as start from './session-start.mjs';

/** 패치를 막을 때 앞 파일의 알림 앞에 붙인다. 그 알림의 "수정은 막지 않았다"는 그 파일만 볼 때의 말이다. */
const EARLIER = '패치 전체가 막혔다. 아래는 막히기 전에 본 파일의 알림이고, "막지 않았다"는 그 파일만 볼 때의 말이다.';

/**
 * 패치 하나에서 파일마다 묻는 일을 이만큼만 한다. 파일 하나가 오래 걸리면 25초쯤(잠금 12초, 갱신 10초, 확인 3초)이라,
 * 마감 직전에 시작한 파일이 있어도 .codex/hooks.json의 60초 안에 답을 낸다. 60초에 끊기면 막는 답과 경고가 모두 사라진다.
 */
const PATCH_MS = 15_000;

const FILE_LINE = /^\*\*\* (?:Add File|Update File|Delete File|Move to): (.+)$/;

/** 패치 글에 든 파일 경로. 같은 경로는 한 번만 넣는다. */
export function patchFiles(patch) {
  if (typeof patch !== 'string') {
    return [];
  }
  const files = [];
  for (const line of patch.split(/\r?\n/)) {
    const file = FILE_LINE.exec(line)?.[1]?.trim();
    if (file && !files.includes(file)) {
      files.push(file);
    }
  }
  return files;
}

/**
 * 파일 수정 전. 막는 답이 하나라도 있으면 그것을 돌려준다. 그 앞 파일에서 받은 에이전트용 문장(표시 밖 알림처럼
 * 영역마다 다르다)은 막는 이유 뒤에 붙인다. 알림은 한 번만 나오므로 버리면 다시 오지 않는다.
 * PATCH_MS가 지나면 남은 파일은 묻지 않고, 몇 개를 확인하지 못했는지 경고한다.
 * 막지 않으면 처음 나온 경고(systemMessage)와 에이전트용 문장을 겹치지 않게 이어 붙여 돌려준다. 통과면 null.
 */
export async function claimCheck(input, env = process.env, fetchFn = fetch, patchMs = PATCH_MS) {
  if (input?.tool_name !== 'apply_patch') {
    return null;
  }
  let systemMessage;
  const context = [];
  const files = patchFiles(input.tool_input?.command);
  const start = performance.now();
  for (const [i, file] of files.entries()) {
    if (i > 0 && performance.now() - start >= patchMs) {
      const late = `패치의 파일 ${files.length}개 가운데 뒤의 ${files.length - i}개(${claim.clean(file, '')}부터)는 시간이 모자라 작업 중 표시를 확인하지 못했다. 수정은 막지 않았다. 다른 에이전트가 같은 곳을 고치고 있을 수 있다.`;
      systemMessage = systemMessage ? `${systemMessage}\n${late}` : late;
      context.push(late);
      break;
    }
    const output = await claim.decide(
      { tool_name: 'Write', tool_input: { file_path: file }, cwd: input.cwd, session_id: input.session_id },
      env,
      fetchFn,
    );
    if (output?.hookSpecificOutput?.permissionDecision === 'deny') {
      const earlier = context.length === 0 ? [] : [EARLIER, ...context];
      const reason = [output.hookSpecificOutput.permissionDecisionReason, ...earlier].join('\n');
      return { ...output, hookSpecificOutput: { ...output.hookSpecificOutput, permissionDecisionReason: reason } };
    }
    systemMessage ??= output?.systemMessage;
    const text = output?.hookSpecificOutput?.additionalContext;
    if (text && !context.includes(text)) {
      context.push(text);
    }
  }
  if (context.length === 0) {
    return systemMessage ? { systemMessage } : null;
  }
  const specific = { hookSpecificOutput: { hookEventName: 'PreToolUse', additionalContext: context.join('\n') } };
  return systemMessage ? { systemMessage, ...specific } : specific;
}

/** 세션 시작. 받은 값(cwd, source)과 돌려주는 값의 모양이 Claude Code와 같다. */
export function sessionStart(input, env = process.env) {
  return start.decide(input, env);
}

/** 메시지를 보낼 때. 지난번 메시지 뒤에 바뀐 것이 없거나 묻지 못했으면 null. */
export async function news(input, env = process.env, fetchFn = fetch) {
  return changes.decide(input, env, fetchFn).catch(() => null);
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
  if (output) {
    process.stdout.write(JSON.stringify(output));
  }
}

if (process.argv[1] && fs.realpathSync(process.argv[1]) === fs.realpathSync(fileURLToPath(import.meta.url))) {
  main(process.argv[2]).catch((error) => {
    if (process.argv[2] === 'news') {
      process.exit(0); // 메시지마다 도는 훅이라 조용히 지나간다.
    }
    // 훅이 망가져도 수정을 막지 않는다. 0도 2도 아닌 코드는 막지 않는 오류다.
    process.stderr.write(`Garlic의 Codex 훅이 실패했다: ${error?.message ?? error}\n`);
    process.exit(1);
  });
}

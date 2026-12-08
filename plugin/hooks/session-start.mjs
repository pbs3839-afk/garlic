#!/usr/bin/env node

import { execFileSync } from 'node:child_process';
import fs from 'node:fs';
import { fileURLToPath } from 'node:url';

import { checkUrl, missingLogin, refuseToSend } from './claim-check.mjs';
import { find, target, unsafeOrigin } from './credentials.mjs';

const PROJECT_KEY_IN_URL = /\/p\/([a-z0-9][a-z0-9_-]{0,39})\//;

export function decide(input, env = process.env) {
  const root = findRoot(input?.cwd, env);
  if (!root) {
    return null;
  }
  const url = checkUrl(root, env);
  const project = PROJECT_KEY_IN_URL.exec(url)?.[1];
  const lines = [
    `이 저장소는 팀 MCP 서버 Garlic을 쓴다${project ? `(프로젝트: ${project})` : ''}.`,
    '작업을 시작하기 전에 Garlic의 brief 도구를 네 역할로 부른다. 역할은 네 지침 파일에 적혀 있다. 지침 파일이 역할을 고르는 방법을 정해 두었으면 그대로 고른다. 둘 다 없으면 role 없이 brief를 불러 프로젝트의 파트 경로를 보고 고칠 곳에 맞는 역할을 고른다. 그래도 정하지 못할 때만 짐작하지 말고 사람에게 묻는다.',
  ];
  if (input?.source && input.source !== 'startup') {
    lines.push('이어서 하는 세션이어도 그 사이 바뀐 것이 있을 수 있으니 brief를 다시 부른다.');
  }
  const output = { hookSpecificOutput: { hookEventName: 'SessionStart', additionalContext: lines.join('\n') } };
  const warning = hasLogin(url, env)
    ? null
    : env.GARLIC_TOKEN
      ? tokenWarning(url, env)
      : `파일 수정 전 훅이 작업 중 표시를 확인하지 못한다. ${missingLogin(url, env)}`;
  if (warning) {
    output.systemMessage = warning;
    output.hookSpecificOutput.additionalContext += `\n${warning} 사람에게 알린다.`;
  }
  return output;
}

function tokenWarning(url, env) {
  const refused = refuseToSend(url, env);
  return refused ? `${refused} 파일 수정 전 훅이 작업 중 표시를 확인하지 못한다.` : null;
}

function hasLogin(url, env) {
  const where = target(url);
  return Boolean(where && !unsafeOrigin(where.origin) && find(env, where.resource));
}

function findRoot(cwd, env) {
  const candidates = [];
  if (cwd && fs.existsSync(cwd)) {
    candidates.push(gitToplevel(cwd), cwd);
  }
  if (env.CLAUDE_PROJECT_DIR) {
    candidates.push(env.CLAUDE_PROJECT_DIR);
  }
  return candidates.find((dir) => dir && checkUrl(dir, env)) ?? null;
}

function gitToplevel(cwd) {
  try {
    return execFileSync('git', ['-C', cwd, 'rev-parse', '--show-toplevel'], {
      encoding: 'utf8',
      stdio: ['ignore', 'pipe', 'ignore'],
    }).trim();
  } catch {
    return null;
  }
}

async function main() {
  let raw = '';
  for await (const chunk of process.stdin) {
    raw += chunk;
  }
  const output = decide(JSON.parse(raw));
  if (output) {
    process.stdout.write(JSON.stringify(output));
  }
}

if (process.argv[1] && fs.realpathSync(process.argv[1]) === fs.realpathSync(fileURLToPath(import.meta.url))) {
  main().catch((error) => {
    process.stderr.write(`session-start 훅이 실패했다: ${error?.message ?? error}\n`);
    process.exit(1);
  });
}

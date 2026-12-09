#!/usr/bin/env node
// 파일 수정 뒤 훅(PostToolUse). 에이전트가 web/의 .ts·.tsx 파일을 고치면 화면 전체의 타입 검사(tsc --noEmit)를 돌린다.
// 통과하면 조용히 0으로 끝난다. 실패하면 오류를 stderr에 적고 2로 끝난다. Claude Code는 2일 때만 stderr를 에이전트에게 보여 주고,
// 에이전트가 그 오류를 보고 다시 고친다(https://code.claude.com/docs/en/hooks). 이미 고친 뒤라 수정을 되돌리지는 않는다.
// web/node_modules가 없으면(npm ci 전) 검사하지 않고 0으로 끝난다. 시험 전체는 느려서 여기서 돌리지 않고 GitHub 시험에 맡긴다.

import { spawnSync } from 'node:child_process';
import { existsSync, readFileSync, realpathSync } from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

/** 입력 JSON에서 고친 파일의 경로를 꺼낸다. 없거나 읽을 수 없으면 null. */
export function changedFile(raw) {
  try {
    const input = JSON.parse(raw);
    const file = input?.tool_input?.file_path;
    return typeof file === 'string' && file.length > 0 ? file : null;
  } catch {
    return null;
  }
}

/** 검사할 파일인지. 저장소의 web/ 아래 .ts·.tsx만 본다. */
export function isWebSource(projectDir, file) {
  const relative = path.relative(path.join(projectDir, 'web'), path.resolve(projectDir, file));
  if (relative.startsWith('..') || path.isAbsolute(relative)) return false;
  if (relative.split(path.sep).includes('node_modules')) return false;
  return /\.tsx?$/.test(relative);
}

/** 에이전트에게 보일 오류. 너무 길면 앞 40줄만 남긴다. */
export function report(output) {
  const lines = output.trim().split('\n');
  const shown = lines.slice(0, 40);
  if (lines.length > shown.length) shown.push(`… ${lines.length - shown.length}줄 더 있다. web/에서 npx tsc --noEmit으로 전체를 본다.`);
  return `web/ 타입 검사가 실패했다. 고친 파일 때문인지 보고 고친다.\n${shown.join('\n')}\n`;
}

function main() {
  const projectDir = process.env.CLAUDE_PROJECT_DIR || process.cwd();
  const file = changedFile(readFileSync(0, 'utf8'));
  if (!file || !isWebSource(projectDir, file)) return 0;

  const webDir = path.join(projectDir, 'web');
  const tsc = path.join(webDir, 'node_modules', '.bin', 'tsc');
  if (!existsSync(tsc)) return 0;

  const result = spawnSync(tsc, ['--noEmit', '-p', webDir], { cwd: webDir, encoding: 'utf8', timeout: 110_000 });
  if (result.status === 0) return 0;
  process.stderr.write(report(`${result.stdout ?? ''}${result.stderr ?? ''}` || '타입 검사가 끝나지 않았다(시간 초과).'));
  return 2;
}

// 저장소 경로가 심볼릭 링크이거나 공백·한글이 들어 있어도 직접 실행을 알아보도록 실제 경로끼리 견준다.
if (process.argv[1] && realpathSync(process.argv[1]) === realpathSync(fileURLToPath(import.meta.url))) {
  process.exit(main());
}

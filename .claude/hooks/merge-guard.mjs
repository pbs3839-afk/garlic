#!/usr/bin/env node
import { spawnSync } from 'node:child_process';
import { readFileSync } from 'node:fs';
import { pathToFileURL } from 'node:url';
import { MARKER } from '../skills/cross-review/review.mjs';

const PASSED = new Set(['SUCCESS', 'SKIPPED', 'NEUTRAL']);

export function mergeCommand(raw) {
  let command;
  try {
    command = JSON.parse(raw)?.tool_input?.command;
  } catch {
    return null;
  }
  if (typeof command !== 'string') return null;
  const found = /\bgh\s+pr\s+merge\b([^;&|]*)/.exec(command);
  if (found) {
    const target = found[1].trim().split(/\s+/).find((word) => word && !word.startsWith('-'));
    return { target: target ?? null };
  }
  if (segments(command, /\bgh\s+api\b[^;&|]*/g).some((segment) => /(?:\/pulls\/\d+\/merge\b|mergePullRequest)/.test(segment))) {
    return { target: null, block: true };
  }
  const toMain = /^(?:[\w.+-]+:)?(?:refs\/heads\/)?main$/;
  if (segments(command, /\bgit\s+push\b[^;&|]*/g).some((segment) => segment.split(/\s+/).some((word) => toMain.test(word)))) {
    return { target: null, block: true };
  }
  return null;
}

function segments(command, pattern) {
  return [...command.matchAll(pattern)].map((match) => match[0]);
}

function checkState(check) {
  if (check.__typename === 'StatusContext') return check.state === 'PENDING' || check.state === 'EXPECTED' ? 'running' : check.state;
  if (check.status !== 'COMPLETED') return 'running';
  return check.conclusion;
}

export function reviewedAtHead(pr) {
  return (pr.comments ?? []).some((comment) => {
    const found = new RegExp(`<!-- ${MARKER} head=([0-9a-f]+) ok=(\\d+) -->`).exec(comment.body ?? '');
    return found !== null && found[1] === pr.headRefOid && Number(found[2]) > 0;
  });
}

export function refusal(pr) {
  const checks = pr.statusCheckRollup ?? [];
  const hand = '사람이 머지한다. 에이전트는 gh pr merge를 하지 않는다.';
  if (checks.length === 0) return `PR에 CI 결과가 없다. CI가 돌고 통과한 뒤에 ${hand}`;
  const states = checks.map(checkState);
  if (states.includes('running')) return `CI가 아직 도는 중이다. 모두 끝나고 통과한 뒤에 ${hand}`;
  const failed = checks.filter((check, i) => !PASSED.has(states[i])).map((check) => check.name ?? check.context ?? '이름 없음');
  if (failed.length > 0) return `CI가 실패했다(${failed.join(', ')}). 고쳐서 통과시킨 뒤에 ${hand}`;
  if (!reviewedAtHead(pr)) return `지금 커밋(${(pr.headRefOid ?? '').slice(0, 7)})에 대한 교차 리뷰가 없다. node .claude/skills/cross-review/review.mjs로 리뷰를 PR에 달고 지적을 따진다. ${hand} 다른 회사 리뷰어(Gemini, Codex, Grok) 가운데 하나는 성공해야 하고, Claude 리뷰만으로는 그 조건이 되지 않는다(돌린 다른 회사 리뷰어가 모두 사용량 한도로만 실패한 때는 예외. Grok 한도는 아직 알아보지 못한다).`;
  const migrations = (pr.files ?? []).map((file) => file.path).filter((path) => path.startsWith('migrations/'));
  if (migrations.length > 0) return `DB 변경 파일이 든 PR이다(${migrations.join(', ')}). PR 주소를 사람에게 알린다. ${hand}`;
  return `CI와 교차 리뷰는 통과했다. ${hand}`;
}

function main() {
  const merge = mergeCommand(readFileSync(0, 'utf8'));
  if (!merge) return 0;
  if (merge.block) {
    process.stderr.write('사람이 머지한다. 에이전트는 main에 넣지 않는다.\n');
    return 2;
  }
  const args = ['pr', 'view', ...(merge.target ? [merge.target] : []), '--json', 'statusCheckRollup,files,headRefOid,comments'];
  const result = spawnSync('gh', args, { encoding: 'utf8', timeout: 30_000 });
  if (result.status !== 0) {
    process.stderr.write(`머지할 PR을 읽지 못해 막았다. 사람이 머지한다. 에이전트는 gh pr merge를 다시 하지 않는다.\n${result.stderr ?? ''}`);
    return 2;
  }
  const reason = refusal(JSON.parse(result.stdout));
  if (!reason) return 0;
  process.stderr.write(`${reason}\n`);
  return 2;
}

if (import.meta.url === pathToFileURL(process.argv[1]).href) {
  process.exit(main());
}

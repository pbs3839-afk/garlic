#!/usr/bin/env node
// 명령 실행 전 훅(PreToolUse, Bash). 에이전트가 PR을 머지하거나 main에 넣는 명령을 막는다. 머지는 사람만 한다.
// 셸 명령을 따옴표와 &&, ;, | 따위로 나눠 낱말로 읽는다. 정규식 한 줄로 보면 `gh -R o/r pr merge`, `git -C . push origin main`,
// `git push origin +main`, `git push origin 'main'` 같은 꼴을 놓쳐서다. 이 훅은 실수를 막는 울타리이지 보안 경계가 아니다.
// alias나 스크립트 파일 속 명령까지 다 잡지는 못한다.
import { spawnSync } from 'node:child_process';
import { readFileSync, realpathSync } from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { fileURLToPath } from 'node:url';
import { MARKER } from '../skills/cross-review/review.mjs';

const PASSED = new Set(['SUCCESS', 'SKIPPED', 'NEUTRAL']);

// 명령 앞에 붙어도 뒤 명령을 그대로 돌리는 낱말. 이것들을 걷어 내고 본다.
const PREFIX = new Set(['{', '}', '!', 'if', 'then', 'else', 'elif', 'do', 'while', 'until']);
// 뒤 명령을 돌리는 감싸개. valued는 값을 다음 낱말로 받는 선택지, script는 값이 셸 명령인 선택지,
// positional은 명령 앞에 오는 자리 인자 수(timeout의 시간, flock의 잠금 파일)다.
const WRAPPERS = {
  env: { valued: ['-u', '--unset', '-C', '--chdir'], script: ['-S', '--split-string'] },
  sudo: { valued: ['-u', '-g', '-C', '-D', '-h', '-p', '-r', '-t', '-U'] },
  command: {},
  builtin: {},
  exec: { valued: ['-a'] },
  time: { valued: ['-o', '-f', '--output', '--format'] },
  nohup: {},
  setsid: {},
  nice: { valued: ['-n', '--adjustment'] },
  timeout: { valued: ['-s', '--signal', '-k', '--kill-after'], positional: 1 },
  stdbuf: { valued: ['-i', '-o', '-e', '--input', '--output', '--error'] },
  ionice: { valued: ['-c', '--class', '-n', '--classdata', '-p', '--pid', '-P', '--pgid', '-u', '--uid'] },
  taskset: { positional: 1 },
  flock: { valued: ['-w', '--wait', '--timeout', '-E', '--conflict-exit-code'], script: ['-c', '--command'], positional: 1 },
  // xargs는 표준 입력에서 읽은 낱말을 뒤 명령에 붙인다. analyze가 따로 보수적으로 본다.
  xargs: { valued: ['-I', '-L', '-n', '-P', '-s', '-d', '-E', '-a', '--arg-file', '--delimiter', '--max-args', '--max-procs', '--max-chars', '--max-lines', '--eof', '--process-slot-var'] },
};
const SHELLS = new Set(['sh', 'bash', 'zsh', 'dash', 'ksh']);
// git 하위 명령 앞에 오는 선택지 가운데 값을 다음 낱말로 받는 것.
const GIT_VALUE = new Set(['-C', '-c', '--git-dir', '--work-tree', '--namespace', '--config-env', '--attr-source']);
const PUSH_VALUE = new Set(['--repo', '-o', '--push-option', '--receive-pack', '--exec']);
const PUSH_ALL = new Set(['--all', '--mirror', '--branches']);
// gh의 전역·pr·merge 선택지 가운데 값을 다음 낱말로 받는 것.
const GH_VALUE = new Set(['-R', '--repo', '--hostname', '-b', '--body', '-t', '--subject', '-F', '--body-file', '-A', '--author-email', '--match-head-commit']);
const MERGE_API = /(?:^|\/)pulls\/\d+\/merge\b/;
const MERGE_GRAPHQL = /\b(?:mergePullRequest|enablePullRequestAutoMerge)\b/;
const MAIN = /^(?:refs\/heads\/|heads\/)?main$/;
const BLOCK = Object.freeze({ target: null, block: true });

/** text[at]에서 시작하는 here-document(<<, <<-)의 구분자를 읽는다. 구분자에 따옴표나 역슬래시가 있으면 본문을 펼치지 않는다(quoted). */
function heredocAt(text, at) {
  let i = at + 2;
  const strip = text[i] === '-';
  if (strip) i++;
  while (text[i] === ' ' || text[i] === '\t') i++;
  let delim = '';
  let quoted = false;
  while (i < text.length && !/[\s;&|()<>]/.test(text[i])) {
    const c = text[i];
    if (c === "'" || c === '"') {
      const close = text.indexOf(c, i + 1);
      const stop = close < 0 ? text.length : close;
      delim += text.slice(i + 1, stop);
      quoted = true;
      i = stop + 1;
    } else if (c === '\\') {
      delim += text[i + 1] ?? '';
      quoted = true;
      i += 2;
    } else {
      delim += c;
      i++;
    }
  }
  return delim === '' ? null : { delim, strip, quoted, end: i };
}

/**
 * start(본문 첫 줄 머리)부터 구분자 줄까지를 본문으로 읽는다. end는 구분자 줄 다음 자리다.
 * inParen이면 $( ) 안이라 `EOF)`처럼 구분자 바로 뒤에 닫는 괄호가 오는 줄도 끝으로 보고, end를 그 괄호 자리에 둔다.
 * 구분자 줄이 없으면 셸처럼 끝까지를 본문으로 본다.
 */
function heredocBody(text, start, { delim, strip }, inParen = false) {
  for (let i = start; i < text.length; ) {
    const nl = text.indexOf('\n', i);
    const stop = nl < 0 ? text.length : nl;
    const raw = text.slice(i, stop);
    const line = strip ? raw.replace(/^\t+/, '') : raw;
    if (line === delim) return { body: text.slice(start, i), end: nl < 0 ? text.length : nl + 1 };
    if (inParen && line.startsWith(delim) && /^\s*\)/.test(line.slice(delim.length))) {
      return { body: text.slice(start, i), end: i + (raw.length - line.length) + delim.length };
    }
    i = stop + 1;
  }
  return { body: text.slice(start), end: text.length };
}

/**
 * text[open]이 '('일 때 짝이 맞는 ')'를 찾는다. 따옴표, 역슬래시, 주석, here-document 본문 속 괄호와 따옴표는 세지 않는다.
 * 짝을 찾지 못하면 closed가 false다.
 */
function closeParen(text, open) {
  let depth = 1;
  let quote = null;
  const pending = [];
  let j = open + 1;
  while (j < text.length) {
    const c = text[j];
    if (quote) {
      if (c === quote) quote = null;
      else if (c === '\\' && quote === '"') j++;
      j++;
      continue;
    }
    if (c === "'" || c === '"') {
      quote = c;
    } else if (c === '\\') {
      j++;
    } else if (c === '<' && text[j + 1] === '<' && text[j + 2] !== '<') {
      const doc = heredocAt(text, j);
      if (doc) {
        pending.push(doc);
        j = doc.end;
        continue;
      }
      j++;
    } else if (c === '\n' && pending.length > 0) {
      j++;
      for (const doc of pending.splice(0)) j = heredocBody(text, j, doc, true).end;
      continue;
    } else if (c === '#' && /[\s;&|(]/.test(text[j - 1] ?? ' ')) {
      const nl = text.indexOf('\n', j);
      j = nl < 0 ? text.length : nl;
      continue;
    } else if (c === '(') {
      depth++;
    } else if (c === ')') {
      depth--;
      if (depth === 0) return { inner: text.slice(open + 1, j), end: j + 1, closed: true };
    }
    j++;
  }
  return { inner: text.slice(open + 1), end: text.length, closed: false };
}

/**
 * 셸 명령을 명령마다 낱말 배열로 나눈다. 따옴표와 역슬래시를 풀고, &&, ||, ;, |, &, 줄바꿈, 괄호에서 명령을 끊는다.
 * $( )와 `` ` `` 안의 명령은 nested에 따로 모아 같은 검사를 받게 한다. 리다이렉션(2>&1, > 파일)은 낱말에서 뺀다.
 * here-document 본문은 명령이 아니라 입력이라 건너뛴다. 구분자에 따옴표가 없을 때만 본문 속 $( )와 `` ` ``를 nested에 넣는다.
 * $( )의 닫는 괄호를 찾지 못하면 unbalanced가 true다. 그때 analyze는 예전의 보수적인 정규식 검사를 더 한다.
 */
export function split(command) {
  const commands = [];
  const nested = [];
  const pending = [];
  let unbalanced = false;
  let words = [];
  let word = '';
  let inWord = false;
  let redirect = false;
  const endWord = () => {
    if (inWord && !redirect) words.push(word);
    if (inWord) redirect = false;
    word = '';
    inWord = false;
  };
  const endCommand = () => {
    endWord();
    redirect = false;
    if (words.length > 0) commands.push(words);
    words = [];
  };
  // text[open]이 '('일 때 짝이 맞는 ')' 다음 자리를 돌려주고 안쪽을 nested에 넣는다.
  const subshell = (open, text = command) => {
    const found = closeParen(text, open);
    if (!found.closed) unbalanced = true;
    nested.push(found.inner);
    return found.end;
  };
  const backtick = (open, text = command) => {
    const close = text.indexOf('`', open + 1);
    const stop = close < 0 ? text.length : close;
    nested.push(text.slice(open + 1, stop));
    return stop + 1;
  };
  // 따옴표 없는 here-document 본문에서 펼쳐지는 명령만 꺼낸다.
  const expansions = (body) => {
    for (let k = 0; k < body.length; ) {
      if (body[k] === '\\') k += 2;
      else if (body[k] === '$' && body[k + 1] === '(') k = subshell(k + 1, body);
      else if (body[k] === '`') k = backtick(k, body);
      else k++;
    }
  };

  let i = 0;
  while (i < command.length) {
    const c = command[i];
    if (c === "'") {
      const close = command.indexOf("'", i + 1);
      const stop = close < 0 ? command.length : close;
      word += command.slice(i + 1, stop);
      inWord = true;
      i = stop + 1;
    } else if (c === '"') {
      inWord = true;
      i++;
      while (i < command.length && command[i] !== '"') {
        if (command[i] === '\\' && '"\\$`\n'.includes(command[i + 1] ?? '')) {
          word += command[i + 1];
          i += 2;
        } else if (command[i] === '$' && command[i + 1] === '(') {
          const end = subshell(i + 1);
          word += command.slice(i, end);
          i = end;
        } else if (command[i] === '`') {
          const end = backtick(i);
          word += command.slice(i, end);
          i = end;
        } else {
          word += command[i];
          i++;
        }
      }
      i++;
    } else if (c === '\\') {
      if (command[i + 1] !== '\n') {
        word += command[i + 1] ?? '';
        inWord = true;
      }
      i += 2;
    } else if (c === '$' && command[i + 1] === '(') {
      const end = subshell(i + 1);
      word += command.slice(i, end);
      inWord = true;
      i = end;
    } else if (c === '`') {
      const end = backtick(i);
      word += command.slice(i, end);
      inWord = true;
      i = end;
    } else if (c === '<' && command[i + 1] === '<' && command[i + 2] !== '<' && heredocAt(command, i)) {
      if (/^\d+$/.test(word)) {
        word = '';
        inWord = false;
      }
      endWord();
      const doc = heredocAt(command, i);
      pending.push(doc);
      i = doc.end;
    } else if (c === '>' || c === '<') {
      if (/^\d+$/.test(word)) {
        word = '';
        inWord = false;
      }
      endWord();
      while ('<>&|'.includes(command[i] ?? 'x')) i++;
      redirect = true;
    } else if (c === '\n' || ';&|()'.includes(c)) {
      endCommand();
      i++;
      if (c === '\n') {
        for (const doc of pending.splice(0)) {
          const { body, end } = heredocBody(command, i, doc);
          if (!doc.quoted) expansions(body);
          i = end;
        }
      }
    } else if (/\s/.test(c)) {
      endWord();
      i++;
    } else if (c === '#' && !inWord) {
      const close = command.indexOf('\n', i);
      i = close < 0 ? command.length : close;
    } else {
      word += c;
      inWord = true;
      i++;
    }
  }
  endCommand();
  return { commands, nested, unbalanced };
}

/**
 * 명령 앞의 변수 대입(FOO=bar)과 env, sudo, timeout, nice 같은 감싸개를 걷어 내고 실제 명령과 대입한 변수를 돌려준다.
 * scripts는 감싸개가 셸 명령으로 받은 값(flock -c, env -S)이고, xargs는 표준 입력의 낱말이 뒤에 붙는지다.
 */
function unwrap(words) {
  const env = {};
  const scripts = [];
  let xargs = false;
  let i = 0;
  while (i < words.length) {
    const word = words[i];
    const assign = /^([A-Za-z_][A-Za-z0-9_]*)=(.*)$/s.exec(word);
    const spec = Object.hasOwn(WRAPPERS, word) ? WRAPPERS[word] : null;
    if (assign) {
      env[assign[1]] = assign[2];
      i++;
    } else if (PREFIX.has(word)) {
      i++;
    } else if (spec) {
      if (word === 'xargs') xargs = true;
      i++;
      let need = spec.positional ?? 0;
      for (;;) {
        while (i < words.length && words[i].startsWith('-') && words[i] !== '-') {
          const option = words[i];
          if (option === '--') {
            i++;
            break;
          }
          if (spec.script?.includes(option)) scripts.push(words[i + 1] ?? '');
          i += spec.script?.includes(option) || spec.valued?.includes(option) ? 2 : 1;
        }
        if (need === 0 || i >= words.length) break;
        i++;
        need--;
      }
    } else {
      break;
    }
  }
  return { env, scripts, xargs, words: words.slice(i) };
}

/** $( )를 끝까지 읽지 못한 명령에 쓰는 예전 검사. 낱말을 나누지 않고 정규식으로 보아 되도록 막는 쪽으로 본다. */
function roughCheck(command) {
  const found = /\bgh\s+(?:\S+\s+)*?pr\s+merge\b([^;&|]*)/.exec(command);
  if (found) {
    const target = found[1].trim().split(/\s+/).find((word) => word && !word.startsWith('-'));
    return { target: target ?? null };
  }
  const segments = (pattern) => [...command.matchAll(pattern)].map((match) => match[0]);
  if (segments(/\b(?:gh\s+api|curl)\b[^;&|]*/g).some((segment) => MERGE_API.test(segment) || MERGE_GRAPHQL.test(segment))) return BLOCK;
  const toMain = /^\+?(?:[\w.+@-]*:)?(?:refs\/heads\/)?main$/;
  const pushes = segments(/\bgit\b[^;&|]*?\bpush\b[^;&|]*/g);
  if (pushes.some((segment) => segment.split(/\s+/).some((word) => toMain.test(word.replace(/["')]/g, '')) || /^--(?:all|mirror|branches)$/.test(word)))) return BLOCK;
  return null;
}

function expandHome(dir) {
  return dir === '~' || dir.startsWith('~/') ? path.join(os.homedir(), dir.slice(1)) : dir;
}

/** 지금 브랜치(HEAD)나 push 대상(@{push})의 짧은 이름을 읽는다. 읽지 못하면 null. */
function readRef(cwd, pre, env, ref) {
  const args = [...pre, 'rev-parse', '--abbrev-ref', ...(ref === 'HEAD' ? [] : ['--symbolic-full-name']), ref];
  const result = spawnSync('git', args, { cwd, encoding: 'utf8', timeout: 5_000, env: { ...process.env, ...env }, stdio: ['ignore', 'pipe', 'ignore'] });
  return result.status === 0 ? result.stdout.trim() : null;
}

/** refspec 하나가 main에 쓰는지. 'HEAD'처럼 대상이 생략된 꼴은 지금 브랜치로 본다. 와일드카드 대상은 main도 덮으므로 막는다. */
function refspecToMain(refspec, current) {
  const spec = refspec.replace(/^\+/, '');
  const colon = spec.indexOf(':');
  const source = colon < 0 ? spec : spec.slice(0, colon);
  let target = colon < 0 ? spec : spec.slice(colon + 1);
  if (colon >= 0 && target === '') target = source;
  if (colon < 0 && (source === 'HEAD' || source === '@')) target = current() ?? '';
  return MAIN.test(target) || target.includes('*');
}

function gitBlocks(args, env, state, readGit, appended = false) {
  const pre = [];
  let cwd = state.cwd;
  let i = 0;
  while (i < args.length && args[i].startsWith('-')) {
    const option = args[i];
    if (GIT_VALUE.has(option)) {
      if (option === '-C' && args[i + 1] !== undefined) cwd = path.resolve(cwd, expandHome(args[i + 1]));
      else pre.push(option, args[i + 1] ?? '');
      i += 2;
    } else {
      if (/^--(?:git-dir|work-tree|namespace)=/.test(option)) pre.push(option);
      i++;
    }
  }
  if (args[i] !== 'push') return false;
  // xargs가 표준 입력의 낱말(main일 수 있다)을 붙이면 대상을 알 수 없으니 막는다.
  if (appended) return true;
  const remotes = [];
  let all = false;
  let rest = false;
  for (let j = i + 1; j < args.length; j++) {
    const word = args[j];
    if (!rest && word === '--') rest = true;
    else if (!rest && word.startsWith('-') && word.length > 1) {
      if (PUSH_ALL.has(word)) all = true;
      if (PUSH_VALUE.has(word)) j++;
    } else remotes.push(word);
  }
  if (all) return true;
  const current = () => readGit(cwd, pre, env, 'HEAD');
  const refspecs = remotes.slice(1);
  if (refspecs.length === 0) {
    if (current() === 'main') return true;
    const pushTo = readGit(cwd, pre, env, '@{push}');
    return pushTo !== null && /\/main$/.test(pushTo);
  }
  return refspecs.some((refspec) => refspecToMain(refspec, current));
}

function ghMerge(args, env) {
  const positionals = [];
  let repo = env.GH_REPO ?? null;
  for (let i = 0; i < args.length; i++) {
    const word = args[i];
    if (word === '-R' || word === '--repo') {
      repo = args[i + 1] ?? repo;
      i++;
    } else if (word.startsWith('--repo=')) {
      repo = word.slice('--repo='.length);
    } else if (/^-R./.test(word)) {
      repo = word.slice(2);
    } else if (GH_VALUE.has(word)) {
      i++;
    } else if (!word.startsWith('-')) {
      positionals.push(word);
    }
  }
  if (positionals[0] === 'api') {
    return args.some((word) => MERGE_API.test(word) || MERGE_GRAPHQL.test(word)) ? BLOCK : null;
  }
  if (positionals[0] === 'pr' && positionals[1] === 'merge') {
    return { target: positionals[2] ?? null, ...(repo ? { repo } : {}) };
  }
  return null;
}

/** 셸 명령 하나를 읽어 머지(gh pr merge)면 대상을, main에 넣는 명령이면 block을 돌려준다. 해당 없으면 null. */
export function analyze(command, { cwd = process.cwd(), readGit = readRef, depth = 0 } = {}) {
  if (depth > 4) return null;
  const { commands, nested, unbalanced } = split(command);
  const state = { cwd };
  for (const raw of commands) {
    const { env, scripts, xargs, words } = unwrap(raw);
    for (const script of scripts) {
      const found = analyze(script, { cwd: state.cwd, readGit, depth: depth + 1 });
      if (found) return found;
    }
    if (words.length === 0) continue;
    const name = path.basename(words[0]);
    const args = words.slice(1);
    if (name === 'cd' || name === 'pushd') {
      if (args[0] && args[0] !== '-') state.cwd = path.resolve(state.cwd, expandHome(args[0]));
      continue;
    }
    if (SHELLS.has(name)) {
      const flag = args.findIndex((word) => /^-[a-z]*c[a-z]*$/.test(word));
      if (flag >= 0 && args[flag + 1] !== undefined) {
        const found = analyze(args[flag + 1], { cwd: state.cwd, readGit, depth: depth + 1 });
        if (found) return found;
      }
      continue;
    }
    if (name === 'eval') {
      const found = analyze(args.join(' '), { cwd: state.cwd, readGit, depth: depth + 1 });
      if (found) return found;
      continue;
    }
    if (name === 'git' && gitBlocks(args, env, state, readGit, xargs)) return BLOCK;
    if (name === 'gh') {
      const found = ghMerge(args, env);
      if (found) return xargs ? BLOCK : found;
    }
    if (['curl', 'wget', 'http', 'https', 'xh'].includes(name) && args.some((word) => MERGE_API.test(word.replace(/^https?:\/\/[^/]+/, '')) || MERGE_GRAPHQL.test(word))) {
      return BLOCK;
    }
  }
  for (const inner of nested) {
    const found = analyze(inner, { cwd: state.cwd, readGit, depth: depth + 1 });
    if (found) return found;
  }
  return unbalanced ? roughCheck(command) : null;
}

/** 훅 입력(JSON)에서 명령을 꺼내 analyze한다. options.readGit은 시험에서 git 대신 쓴다. */
export function mergeCommand(raw, options = {}) {
  let input;
  try {
    input = JSON.parse(raw);
  } catch {
    return null;
  }
  const command = input?.tool_input?.command;
  if (typeof command !== 'string') return null;
  const cwd = typeof input.cwd === 'string' && input.cwd ? input.cwd : process.cwd();
  return analyze(command, { cwd, ...options });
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
  const args = ['pr', 'view', ...(merge.target ? [merge.target] : []), ...(merge.repo ? ['-R', merge.repo] : []), '--json', 'statusCheckRollup,files,headRefOid,comments'];
  const result = spawnSync('gh', args, { encoding: 'utf8', timeout: 30_000 });
  if (result.status !== 0) {
    process.stderr.write(`머지할 PR을 읽지 못해 막았다. 사람이 머지한다. 에이전트는 gh pr merge를 다시 하지 않는다.\n${result.stderr ?? ''}`);
    return 2;
  }
  // refusal은 늘 막는 까닭을 돌려준다. CI와 리뷰가 통과해도 머지는 사람 몫이다.
  process.stderr.write(`${refusal(JSON.parse(result.stdout))}\n`);
  return 2;
}

// 저장소 경로가 심볼릭 링크여도 직접 실행을 알아보도록 실제 경로끼리 견준다.
if (process.argv[1] && realpathSync(process.argv[1]) === realpathSync(fileURLToPath(import.meta.url))) {
  process.exit(main());
}

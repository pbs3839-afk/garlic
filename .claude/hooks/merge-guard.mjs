#!/usr/bin/env node
// 명령 실행 전 훅(PreToolUse, Bash). 에이전트가 PR을 머지하거나 main에 넣는 명령을 막는다. 머지는 사람만 한다.
// 셸 명령을 따옴표와 &&, ;, | 따위로 나눠 낱말로 읽는다. 정규식 한 줄로 보면 `gh -R o/r pr merge`, `git -C . push origin main`,
// `git push origin +main`, `git push origin 'main'` 같은 꼴을 놓쳐서다. 이 훅은 실수를 막는 울타리이지 보안 경계가 아니다.
// 훅이 일하다 예외로 죽으면(종료 코드 1) Claude Code는 명령을 그대로 돌린다. 그래서 분석 중 예외는 거친 검사(roughCheck)로
// 다시 보고, 머지 대상을 읽은 뒤의 예외는 막는다(종료 코드 2).
//
// 알고도 잡지 않는 것(받아들인 한계):
// - git 별칭. `git -c alias.p=push p origin main`이나 설정 파일의 alias, `gh alias set`으로 만든 별칭은 풀지 않는다.
// - 다른 언어 속 명령. `node -e "execSync('git push origin main')"`, `python -c ...`, perl, ruby 따위는 읽지 않는다.
// - 스크립트 파일 속 명령(`bash deploy.sh`), ssh로 다른 컴퓨터에서 돌리는 명령, 변수에 든 git 하위 명령(`git $CMD origin main`).
// - 셸 함수나 alias로 이름을 바꾼 git, gh. 다만 이름이 $나 `로 펼쳐지는 명령은 거친 검사로 본다.
import { spawnSync } from 'node:child_process';
import { readFileSync, realpathSync } from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

// 교차 리뷰 댓글의 표시. ../skills/cross-review/review.mjs의 MARKER와 같아야 한다(시험이 견준다).
// 그 파일을 import하면 그쪽이 깨질 때 이 훅이 예외로 죽어 명령이 그대로 돌아서 값을 여기 둔다.
export const MARKER = 'garlic-cross-review';
// 이보다 긴 명령은 낱말로 나누지 않고 거친 검사만 한다. 훅 시간 제한(40초) 안에 끝내려고다.
export const MAX_COMMAND = 100_000;

const PASSED = new Set(['SUCCESS', 'SKIPPED', 'NEUTRAL']);

// 명령 앞에 붙어도 뒤 명령을 그대로 돌리는 낱말. 이것들을 걷어 내고 본다.
const PREFIX = new Set(['{', '}', '!', 'if', 'then', 'else', 'elif', 'do', 'while', 'until']);
// 뒤 명령을 돌리는 감싸개. valued는 값을 다음 낱말로 받는 선택지, script는 값이 셸 명령인 선택지,
// positional은 명령 앞에 오는 자리 인자 수(timeout의 시간, flock의 잠금 파일)다. joined는 남은 낱말을 이어 셸 명령으로 돌리는 감싸개(watch)다.
const WRAPPERS = {
  env: { valued: ['-u', '--unset', '-C', '--chdir'], script: ['-S', '--split-string'] },
  sudo: { valued: ['-u', '-g', '-C', '-D', '-h', '-p', '-r', '-t', '-U'] },
  doas: { valued: ['-u', '-C'] },
  watch: { valued: ['-n', '--interval', '-q', '--equexit'], joined: true },
  script: { valued: ['-E', '--echo', '-I', '--log-in', '-O', '--log-out', '-B', '--log-io', '-T', '--log-timing', '-m', '--logging-format'], script: ['-c', '--command'] },
  su: { valued: ['-s', '--shell', '-g', '--group', '-G', '--supp-group', '-w', '--whitelist-environment'], script: ['-c', '--command', '--session-command'], positional: 2 },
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
const SHELLS = new Set(['sh', 'bash', 'zsh', 'dash', 'ksh', 'mksh', 'fish']);
// git 하위 명령 앞에 오는 선택지 가운데 값을 다음 낱말로 받는 것.
const GIT_VALUE = new Set(['-C', '-c', '--git-dir', '--work-tree', '--namespace', '--config-env', '--attr-source']);
const PUSH_VALUE = new Set(['--repo', '-o', '--push-option', '--receive-pack', '--exec']);
const PUSH_ALL = new Set(['--all', '--mirror', '--branches']);
// gh의 전역·pr·merge 선택지 가운데 값을 다음 낱말로 받는 것.
const GH_VALUE = new Set(['-R', '--repo', '--hostname', '-b', '--body', '-t', '--subject', '-F', '--body-file', '-A', '--author-email', '--match-head-commit']);
// main을 바꿀 수 있는 GraphQL 변경. ref는 ID로 가리켜 어느 브랜치인지 알 수 없으니 모두 막는다.
const MERGE_GRAPHQL = /\b(?:mergePullRequest|enablePullRequestAutoMerge|mergeBranch|updateRefs?|createCommitOnBranch)\b/;
// 거친 검사에서 gh api, curl 명령에 이 글이 있으면 막는다.
const ROUGH_API = /pulls\/\d+\/merge\b|\/merges\b|git\/refs\/heads\/main\b|\/contents\/|branches\/main\b|\b(?:mergePullRequest|enablePullRequestAutoMerge|mergeBranch|updateRefs?|createCommitOnBranch)\b/;
const MAIN = /^(?:refs\/heads\/|heads\/)?main$/;
const BLOCK = Object.freeze({ target: null, block: true });

/** text[at]에서 시작하는 here-document(<<, <<-)의 구분자를 읽는다. 구분자에 따옴표나 역슬래시가 있으면 본문을 펼치지 않는다(quoted). */
function heredocAt(text, at) {
  let i = at + 2;
  const strip = text[i] === '-';
  if (strip) i++;
  while (text[i] === ' ' || text[i] === '\t') i++;
  // `(( x <<= 1 ))`의 <<=는 here-document가 아니라 셈이다.
  if (text[i] === '=') return null;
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
 * text[open]과 text[open + 1]이 '(('일 때 셈((( ))의 짝 '))'을 찾아 안쪽과 다음 자리를 돌려준다. 셈 속 <<는 here-document가 아니다.
 * 괄호 짝이 셈 꼴로 맞지 않으면(((a) b) 같은 겹친 subshell) null이다. 셈은 짧으니 4000자 안에서만 찾는다.
 * (( 가 많이 이어진 명령에서 매번 끝까지 훑어 느려지지 않게 하려는 것이다.
 */
function arithmetic(text, open) {
  let depth = 0;
  const stop = Math.min(text.length, open + 4_000);
  for (let j = open + 2; j < stop; j++) {
    const c = text[j];
    if (c === '(') depth++;
    else if (c === ')') {
      if (depth > 0) depth--;
      else if (text[j + 1] === ')') return { inner: text.slice(open + 2, j), end: j + 2 };
      else return null;
    }
  }
  return null;
}

const ANSI_ESCAPES = { n: '\n', t: '\t', r: '\r', a: '\x07', b: '\b', e: '\x1b', E: '\x1b', f: '\f', v: '\v', '\\': '\\', "'": "'", '"': '"', '?': '?' };

/** text[at]이 $' 일 때 ANSI-C 따옴표($'main', $'\x6dain')를 풀어 값과 닫는 따옴표 다음 자리를 돌려준다. */
function ansiQuote(text, at) {
  let value = '';
  let i = at + 2;
  while (i < text.length && text[i] !== "'") {
    if (text[i] !== '\\') {
      value += text[i];
      i++;
      continue;
    }
    const c = text[i + 1] ?? '';
    const hex = c === 'x' ? /^[0-9a-fA-F]{1,2}/.exec(text.slice(i + 2, i + 4)) : c === 'u' ? /^[0-9a-fA-F]{1,4}/.exec(text.slice(i + 2, i + 6)) : c === 'U' ? /^[0-9a-fA-F]{1,8}/.exec(text.slice(i + 2, i + 10)) : null;
    const octal = /^[0-7]{1,3}/.exec(text.slice(i + 1, i + 4));
    if (hex) {
      const code = Number.parseInt(hex[0], 16);
      value += code <= 0x10ffff ? String.fromCodePoint(code) : '';
      i += 2 + hex[0].length;
    } else if (octal) {
      value += String.fromCharCode(Number.parseInt(octal[0], 8) & 0xff);
      i += 1 + octal[0].length;
    } else if (Object.hasOwn(ANSI_ESCAPES, c)) {
      value += ANSI_ESCAPES[c];
      i += 2;
    } else {
      value += `\\${c}`;
      i += 2;
    }
  }
  return { value, end: i + 1 };
}

/**
 * 셸 명령을 명령마다 낱말 배열로 나눈다. 따옴표와 역슬래시를 풀고, &&, ||, ;, |, &, 줄바꿈, 괄호에서 명령을 끊는다.
 * $( )와 `` ` `` 안의 명령은 nested에 따로 모아 같은 검사를 받게 한다. 리다이렉션(2>&1, > 파일)은 낱말에서 뺀다.
 * here-document 본문은 명령이 아니라 입력이라 건너뛴다. 구분자에 따옴표가 없을 때만 본문 속 $( )와 `` ` ``를 nested에 넣는다.
 * inputs는 commands와 같은 차례로 명령마다 { stdin, piped }를 담는다. stdin은 그 명령이 받는 here-document 본문과
 * here-string(<<<) 값이고, piped는 앞 명령의 출력을 파이프(|)로 받는지다. 셸이 표준 입력에서 명령을 읽는 꼴을 보려고 쓴다.
 * $( )의 닫는 괄호를 찾지 못하면 unbalanced가 true다. 그때 analyze는 예전의 보수적인 정규식 검사를 더 한다.
 */
export function split(command) {
  const commands = [];
  const inputs = [];
  const nested = [];
  const pending = [];
  let unbalanced = false;
  let words = [];
  let meta = { stdin: [], piped: false };
  let word = '';
  let inWord = false;
  // 리다이렉션 다음 낱말을 어떻게 다룰지. 'drop'은 버리고(파일 이름), 'stdin'은 here-string이라 표준 입력으로 담는다.
  let redirect = null;
  const endWord = () => {
    if (inWord && redirect === 'stdin') meta.stdin.push(word);
    else if (inWord && !redirect) words.push(word);
    if (inWord) redirect = null;
    word = '';
    inWord = false;
  };
  const endCommand = (pipe = false) => {
    endWord();
    redirect = null;
    if (words.length > 0) {
      commands.push(words);
      inputs.push(meta);
      meta = { stdin: [], piped: false };
    }
    if (pipe) meta.piped = true;
    words = [];
  };
  // text[open]이 '('일 때 짝이 맞는 ')' 다음 자리를 돌려주고 안쪽을 nested에 넣는다.
  const subshell = (open, text = command) => {
    const found = closeParen(text, open);
    if (!found.closed) unbalanced = true;
    nested.push(found.inner);
    return found.end;
  };
  // 셈 속 $( )와 ` `만 명령이다. 안쪽을 nested에 넣어 같은 검사를 받게 한다(x << 2 같은 셈 낱말은 걸리지 않는다).
  const math = (open, text = command) => {
    const found = arithmetic(text, open);
    if (!found) return null;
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
      else if (body[k] === '$' && body[k + 1] === '(') k = (body[k + 2] === '(' && math(k + 1, body)) || subshell(k + 1, body);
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
    } else if (c === '$' && command[i + 1] === "'") {
      const { value, end } = ansiQuote(command, i);
      word += value;
      inWord = true;
      i = end;
    } else if (c === '$' && command[i + 1] === '"') {
      // $"..."은 번역 문자열이다. 따옴표만 보고 $는 버린다.
      i++;
    } else if (c === '"') {
      inWord = true;
      i++;
      while (i < command.length && command[i] !== '"') {
        if (command[i] === '\\' && '"\\$`\n'.includes(command[i + 1] ?? '')) {
          word += command[i + 1];
          i += 2;
        } else if (command[i] === '$' && command[i + 1] === '(') {
          const end = (command[i + 2] === '(' && math(i + 1)) || subshell(i + 1);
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
      const end = (command[i + 2] === '(' && math(i + 1)) || subshell(i + 1);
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
      doc.owner = meta.stdin;
      pending.push(doc);
      i = doc.end;
    } else if (c === '>' || c === '<') {
      if (/^\d+$/.test(word)) {
        word = '';
        inWord = false;
      }
      endWord();
      const hereString = command.startsWith('<<<', i);
      while ('<>&|'.includes(command[i] ?? 'x')) i++;
      redirect = hereString ? 'stdin' : 'drop';
    } else if (c === '(' && command[i + 1] === '(' && !inWord && arithmetic(command, i)) {
      endCommand();
      i = math(i);
    } else if (c === '\n' || ';&|()'.includes(c)) {
      // a | b와 a |& b만 파이프다. a || b는 아니다.
      endCommand(c === '|' && command[i + 1] !== '|' && command[i - 1] !== '|');
      i++;
      if (c === '\n') {
        for (const doc of pending.splice(0)) {
          const { body, end } = heredocBody(command, i, doc);
          if (!doc.quoted) expansions(body);
          doc.owner.push(body);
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
  // 줄바꿈 없이 끝난 here-document는 본문이 없다.
  return { commands, inputs, nested, unbalanced };
}

/**
 * 명령 앞의 변수 대입(FOO=bar)과 env, sudo, timeout, nice 같은 감싸개를 걷어 내고 실제 명령과 대입한 변수를 돌려준다.
 * scripts는 감싸개가 셸 명령으로 받은 값(flock -c, env -S, su -c, script -qc, watch의 나머지)이고,
 * xargs는 표준 입력의 낱말이 뒤에 붙는지다. `function 이름 {`의 function과 이름도 걷어 낸다.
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
    } else if (word === 'function') {
      i += 2;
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
          // -qc처럼 짧은 선택지를 붙여 쓴 꼴은 끝 글자가 값을 받는 선택지인지 본다.
          const last = /^-[A-Za-z]{2,}$/.test(option) ? `-${option.at(-1)}` : option;
          const script = spec.script?.includes(option) || spec.script?.includes(last);
          if (script) scripts.push(words[i + 1] ?? '');
          i += script || spec.valued?.includes(option) || spec.valued?.includes(last) ? 2 : 1;
        }
        if (need === 0 || i >= words.length) break;
        i++;
        need--;
      }
      if (spec.joined && i < words.length) {
        scripts.push(words.slice(i).join(' '));
        i = words.length;
      }
    } else {
      break;
    }
  }
  return { env, scripts, xargs, words: words.slice(i) };
}

/** 낱말 앞뒤의 따옴표, 괄호, $, 역따옴표를 걷어 낸다. 정규식 없이 한 번 훑는다. */
function bare(word) {
  const lead = '"\'`$({';
  const tail = '"\'`)};';
  let start = 0;
  let end = word.length;
  while (start < end && lead.includes(word[start])) start++;
  while (end > start && tail.includes(word[end - 1])) end--;
  return word.slice(start, end);
}

const isName = (word, name) => word === name || word.endsWith(`/${name}`);
const ROUGH_MAIN = /^\+?(?:[\w.+@-]*:)?(?:refs\/heads\/)?main$/;

/**
 * 낱말로 나누지 못한 명령에 쓰는 보수적인 검사. $( )를 끝까지 읽지 못했을 때, 분석이 예외로 죽었을 때, 너무 깊거나 긴 명령,
 * 셸이 파이프로 명령을 읽을 때 쓴다. 명령을 ; & | 줄바꿈으로 자르고 낱말을 한 번씩만 훑어 길이에 비례하는 시간에 끝난다.
 * 따옴표나 here-document 속 글도 명령으로 보니 되도록 막는 쪽이다.
 */
export function roughCheck(command) {
  if (typeof command !== 'string') return null;
  let segmentStart = 0;
  for (let k = 0; k <= command.length; k++) {
    const c = command[k];
    if (k < command.length && c !== ';' && c !== '&' && c !== '|' && c !== '\n') continue;
    const segment = command.slice(segmentStart, k);
    segmentStart = k + 1;
    const found = roughSegment(segment);
    if (found) return found;
  }
  return null;
}

function roughSegment(segment) {
  // printf 'git push origin main\\n'처럼 글 속 \\n, \\t도 낱말 사이로 본다.
  const words = segment.replace(/\\[nt]/g, ' ').split(/\s+/).map(bare).filter(Boolean);
  let gh = -1;
  let git = -1;
  let push = -1;
  let curl = false;
  let api = false;
  for (let k = 0; k < words.length; k++) {
    const word = words[k];
    if (isName(word, 'gh')) gh = k;
    else if (isName(word, 'git')) git = k;
    else if (isName(word, 'curl')) curl = true;
    else if (gh >= 0 && word === 'api') api = true;
    else if (gh >= 0 && word === 'pr' && words[k + 1] === 'merge') {
      const target = words.slice(k + 2).find((rest) => !rest.startsWith('-'));
      return { target: target ?? null };
    } else if (git >= 0 && push < 0 && word === 'push') push = k;
    else if (push >= 0 && (ROUGH_MAIN.test(word) || PUSH_ALL.has(word))) return BLOCK;
  }
  if ((api || curl) && ROUGH_API.test(segment)) return BLOCK;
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
  // HEAD, @, HEAD:, @:는 지금 브랜치에 쓴다.
  if (target === 'HEAD' || target === '@') target = current() ?? '';
  return MAIN.test(target) || target.includes('*');
}

// 지금 브랜치 이름을 내는 명령 치환. 이 꼴은 git에게 물어 푼다.
const CURRENT_BRANCH = /\$\(\s*git\s+(?:branch\s+--show-current|rev-parse\s+--abbrev-ref\s+HEAD|symbolic-ref\s+--short\s+(?:-q\s+)?HEAD)\s*\)|`\s*git\s+(?:branch\s+--show-current|rev-parse\s+--abbrev-ref\s+HEAD|symbolic-ref\s+--short\s+(?:-q\s+)?HEAD)\s*`/g;

/**
 * refspec 속 $변수와 지금 브랜치를 내는 명령 치환을 아는 값으로 푼다. 앞에서 대입한 변수(B=x; ...)만 안다.
 * 풀지 못한 $, `, {, } 가 남으면 null이다. 셸이 펼친 뒤에야 대상을 알 수 있어서다.
 */
function resolveDynamic(word, vars, current) {
  if (!/[$`{}]/.test(word)) return word;
  let unknown = false;
  const resolved = word
    .replace(/\$\{([A-Za-z_][A-Za-z0-9_]*)\}|\$([A-Za-z_][A-Za-z0-9_]*)/g, (all, braced, plain) => {
      const name = braced ?? plain;
      if (name in vars) return vars[name];
      unknown = true;
      return all;
    })
    .replace(CURRENT_BRANCH, () => {
      const branch = current();
      if (branch === null) unknown = true;
      return branch ?? '';
    });
  return unknown || /[$`{}]/.test(resolved) ? null : resolved;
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
  return refspecs.some((refspec) => {
    const resolved = resolveDynamic(refspec, state.vars, current);
    // 셸이 펼쳐야 아는 대상(${B:-main}, {main,x}, for 반복의 $b)은 main일 수 있으니 막는다.
    return resolved === null || refspecToMain(resolved, current);
  });
}

/** 낱말 하나가 `--name=값`이나 `-x값` 꼴이면 값을, 아니면 null을 돌려준다. */
function attached(word, long, short) {
  if (long && word.startsWith(`${long}=`)) return word.slice(long.length + 1);
  if (short && word.startsWith(short) && word.length > short.length && !word.startsWith('--')) return word.slice(short.length);
  return null;
}

/** API 경로(주소나 repos/o/r/...)에서 호스트와 물음표 뒤를 떼고 앞의 /를 뗀다. */
function apiPath(endpoint) {
  return endpoint.replace(/^https?:\/\/[^/]+/, '').replace(/[?#].*$/s, '').replace(/^\/+/, '').replace(/\/+$/, '');
}

/**
 * GitHub REST 요청 하나가 main을 바꾸거나 PR을 머지하는지 본다. fields는 요청 본문의 이름=값이고,
 * unknownBody는 본문을 읽지 못한 때(--input 파일, -d @파일)다. 읽기(GET, HEAD)는 막지 않는다.
 */
export function apiChangesMain(endpoint, method, fields = {}, unknownBody = false) {
  const route = apiPath(endpoint);
  const verb = method.toUpperCase();
  if (verb === 'GET' || verb === 'HEAD') return false;
  const mainOrUnknown = (name) => unknownBody || fields[name] === undefined || MAIN.test(fields[name]);
  if (/(?:^|\/)pulls\/\d+\/merge$/.test(route)) return true;
  if (/(?:^|\/)merges$/.test(route)) return mainOrUnknown('base');
  if (/(?:^|\/)git\/refs\/(?:heads\/)?main$/.test(route)) return true;
  if (/(?:^|\/)git\/refs$/.test(route)) return mainOrUnknown('ref');
  if (/(?:^|\/)branches\/main(?:\/|$)/.test(route)) return true;
  // 파일 쓰기와 지우기는 branch가 없으면 기본 브랜치(main)에 커밋한다.
  if (/(?:^|\/)contents(?:\/|$)/.test(route) && (verb === 'PUT' || verb === 'DELETE')) return mainOrUnknown('branch');
  return false;
}

/** `name=value` 꼴 필드를 fields에 넣는다. */
function addField(fields, text) {
  const eq = text.indexOf('=');
  if (eq > 0) fields[text.slice(0, eq).replace(/\[\]$/, '')] = text.slice(eq + 1);
}

/** gh api 인자(api 다음 낱말들)를 읽어 main을 바꾸는 요청인지 본다. */
function ghApiBlocks(args) {
  if (args.some((word) => MERGE_GRAPHQL.test(word))) return true;
  let method = null;
  let endpoint = null;
  let body = false;
  let unknownBody = false;
  const fields = {};
  for (let i = 0; i < args.length; i++) {
    const word = args[i];
    const methodValue = attached(word, '--method', '-X');
    const fieldValue = attached(word, '--field', '-F') ?? attached(word, '--raw-field', '-f');
    if (word === '-X' || word === '--method') {
      method = args[i + 1] ?? '';
      i++;
    } else if (methodValue !== null) {
      method = methodValue;
    } else if (['-f', '-F', '--field', '--raw-field'].includes(word)) {
      addField(fields, args[i + 1] ?? '');
      body = true;
      i++;
    } else if (fieldValue !== null) {
      addField(fields, fieldValue);
      body = true;
    } else if (word === '--input' || word.startsWith('--input=')) {
      body = true;
      unknownBody = true;
      if (word === '--input') i++;
    } else if (['-H', '--header', '-q', '--jq', '-t', '--template', '--hostname', '-p', '--preview', '--cache'].includes(word)) {
      i++;
    } else if (!word.startsWith('-') && endpoint === null) {
      endpoint = word;
    }
  }
  if (endpoint === null) return false;
  return apiChangesMain(endpoint, method ?? (body ? 'POST' : 'GET'), fields, unknownBody);
}

/** curl 인자를 읽어 GitHub API로 main을 바꾸는 요청인지 본다. 본문은 JSON이면 읽고, 아니면 모르는 것으로 본다. */
function curlBlocks(args) {
  if (args.some((word) => MERGE_GRAPHQL.test(word))) return true;
  let method = null;
  let upload = false;
  const urls = [];
  const bodies = [];
  const DATA = ['-d', '--data', '--data-raw', '--data-binary', '--data-ascii', '--data-urlencode', '--json', '-F', '--form', '--form-string'];
  const VALUED = ['-H', '--header', '-o', '--output', '-u', '--user', '-A', '--user-agent', '-e', '--referer', '-b', '--cookie', '-c', '--cookie-jar', '-w', '--write-out', '-x', '--proxy', '-m', '--max-time', '--connect-timeout', '-K', '--config', '--cacert', '--cert', '--key', '-E', '-r', '--range', '--retry', '-y', '-Y', '-z', '--oauth2-bearer'];
  for (let i = 0; i < args.length; i++) {
    const word = args[i];
    const methodValue = attached(word, '--request', '-X');
    if (word === '-X' || word === '--request') {
      method = args[i + 1] ?? '';
      i++;
    } else if (methodValue !== null) {
      method = methodValue;
    } else if (DATA.includes(word)) {
      bodies.push(args[i + 1] ?? '');
      i++;
    } else if (DATA.some((option) => option.startsWith('--') && word.startsWith(`${option}=`))) {
      bodies.push(word.slice(word.indexOf('=') + 1));
    } else if (/^-d./.test(word)) {
      bodies.push(word.slice(2));
    } else if (word === '-T' || word === '--upload-file') {
      upload = true;
      i++;
    } else if (word === '--url') {
      urls.push(args[i + 1] ?? '');
      i++;
    } else if (VALUED.includes(word)) {
      i++;
    } else if (!word.startsWith('-')) {
      urls.push(word);
    }
  }
  const fields = {};
  let unknownBody = upload;
  for (const body of bodies) {
    if (body.startsWith('@')) {
      unknownBody = true;
      continue;
    }
    try {
      const parsed = JSON.parse(body);
      if (parsed && typeof parsed === 'object') for (const [key, value] of Object.entries(parsed)) fields[key] = String(value);
      else unknownBody = true;
    } catch {
      unknownBody = true;
    }
  }
  const verb = method ?? (upload ? 'PUT' : bodies.length > 0 ? 'POST' : 'GET');
  return urls.some((url) => apiChangesMain(url, verb, fields, unknownBody));
}

/** wget, httpie(http, https), xh. 본문은 읽지 않고, 읽기가 아닌 요청이면 본문을 모르는 것으로 본다. */
function otherHttpBlocks(name, args) {
  if (args.some((word) => MERGE_GRAPHQL.test(word))) return true;
  let method = null;
  const urls = [];
  let body = false;
  for (const word of args) {
    const value = attached(word, '--method', null);
    if (value !== null) method = value;
    else if (/^--(?:post|put|body)-(?:data|file)=?/.test(word)) body = true;
    else if (name !== 'wget' && /^(?:GET|HEAD|POST|PUT|PATCH|DELETE)$/i.test(word)) method = word;
    else if (name !== 'wget' && /^[A-Za-z_][\w.-]*:?=/.test(word)) body = true;
    else if (!word.startsWith('-')) urls.push(word);
  }
  const verb = method ?? (body ? 'POST' : 'GET');
  return urls.some((url) => apiChangesMain(url, verb, {}, true));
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
    if (positionals[0] === 'api') {
      return ghApiBlocks(args.slice(i + 1)) ? BLOCK : null;
    }
  }
  if (positionals[0] === 'pr' && positionals[1] === 'merge') {
    return { target: positionals[2] ?? null, ...(repo ? { repo } : {}) };
  }
  return null;
}

const DECLARE = new Set(['export', 'declare', 'typeset', 'local', 'readonly']);
const DYNAMIC = /[$`]/;

/** 셸 명령 하나를 읽어 머지(gh pr merge)면 대상을, main에 넣는 명령이면 block을 돌려준다. 해당 없으면 null. */
export function analyze(command, { cwd = process.cwd(), readGit = readRef, depth = 0, vars = Object.create(null) } = {}) {
  // 너무 깊이 겹친 명령과 너무 긴 명령은 낱말로 나누지 않고 거친 검사로 본다(늘 길이에 비례하는 시간에 끝난다).
  if (depth > 4 || command.length > MAX_COMMAND) return roughCheck(command);
  const { commands, inputs, nested, unbalanced } = split(command);
  // 안쪽 명령의 대입은 바깥에 새지 않게 원형 사슬로 잇는다(복사하지 않아 변수가 많아도 빠르다).
  const state = { cwd, vars: Object.create(vars) };
  const deeper = (text) => analyze(text, { cwd: state.cwd, readGit, depth: depth + 1, vars: state.vars });
  // 셸로 이어지는 파이프가 많아도 명령 전체의 거친 검사는 한 번만 한다.
  let rough;
  const roughWhole = () => (rough ??= { found: roughCheck(command) }).found;
  for (const [index, raw] of commands.entries()) {
    const { stdin, piped } = inputs[index];
    const { env, scripts, xargs, words } = unwrap(raw);
    for (const script of scripts) {
      const found = deeper(script);
      if (found) return found;
    }
    if (words.length === 0) {
      Object.assign(state.vars, env);
      continue;
    }
    const name = path.basename(words[0]);
    const args = words.slice(1);
    // 이름이 펼쳐져야 아는 명령($(echo git), "$GIT")은 git이나 gh일 수 있으니 거친 검사로 본다.
    if (DYNAMIC.test(words[0])) {
      const found = roughCheck(['git', ...args].join(' ')) ?? roughCheck(['gh', ...args].join(' ')) ?? roughCheck(raw.join(' '));
      if (found) return found;
      continue;
    }
    if (DECLARE.has(name)) {
      for (const word of args) {
        const assign = /^([A-Za-z_][A-Za-z0-9_]*)=(.*)$/s.exec(word);
        if (assign) state.vars[assign[1]] = assign[2];
      }
      continue;
    }
    if (name === 'cd' || name === 'pushd') {
      if (args[0] && args[0] !== '-') state.cwd = path.resolve(state.cwd, expandHome(args[0]));
      continue;
    }
    if (SHELLS.has(name)) {
      const flag = args.findIndex((word) => /^-[a-z]*c[a-z]*$/.test(word));
      if (flag >= 0 && args[flag + 1] !== undefined) {
        const found = deeper(args[flag + 1]);
        if (found) return found;
        continue;
      }
      // -c가 없는 셸은 표준 입력에서 명령을 읽는다. here-document와 here-string 본문은 명령으로 보고,
      // 파이프로 받는 글은 어디서 오는지 다 알 수 없으니 명령 전체를 거친 검사로 본다.
      for (const text of stdin) {
        const found = deeper(text);
        if (found) return found;
      }
      if (piped) {
        const found = roughWhole();
        if (found) return found;
      }
      continue;
    }
    if (name === 'eval') {
      const found = deeper(args.join(' '));
      if (found) return found;
      continue;
    }
    if (name === 'git' && gitBlocks(args, env, state, readGit, xargs)) return BLOCK;
    if (name === 'gh') {
      const found = ghMerge(args, env);
      if (found) return xargs ? BLOCK : found;
    }
    if (name === 'curl' && curlBlocks(args)) return BLOCK;
    if (['wget', 'http', 'https', 'xh', 'xhs'].includes(name) && otherHttpBlocks(name, args)) return BLOCK;
  }
  for (const inner of nested) {
    const found = deeper(inner);
    if (found) return found;
  }
  return unbalanced ? roughWhole() : null;
}

/**
 * 훅 입력(JSON)에서 명령을 꺼내 analyze한다. options.readGit은 시험에서 git 대신 쓴다.
 * 분석이 예외로 죽으면 거친 검사로 다시 본다. 관계없는 명령은 막지 않고, 머지나 main 푸시처럼 보이면 막는다.
 */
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
  try {
    return analyze(command, { cwd, ...options });
  } catch (error) {
    process.stderr.write(`merge-guard: 명령을 읽다가 오류가 나서 거친 검사로 본다: ${error?.message ?? error}\n`);
    return roughCheck(command);
  }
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
  let merge = null;
  try {
    merge = mergeCommand(readFileSync(0, 'utf8'));
    if (!merge) return 0;
    if (merge.block) {
      process.stderr.write('사람이 머지한다. 에이전트는 main에 넣지 않는다. 브랜치에 푸시하려던 것이면 대상을 $변수나 {a,b} 없이 브랜치 이름 그대로 적는다.\n');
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
  } catch (error) {
    // 예외로 죽으면(종료 코드 1) 명령이 그대로 돈다. 머지나 main 푸시로 읽은 명령이면 막고, 아니면 일을 막지 않는다.
    process.stderr.write(`merge-guard 오류: ${error?.message ?? error}\n`);
    if (!merge) return 0;
    process.stderr.write('머지할 PR을 읽다가 오류가 나서 막았다. 사람이 머지한다. 에이전트는 gh pr merge를 다시 하지 않는다.\n');
    return 2;
  }
}

// 저장소 경로가 심볼릭 링크여도 직접 실행을 알아보도록 실제 경로끼리 견준다.
if (process.argv[1] && realpathSync(process.argv[1]) === realpathSync(fileURLToPath(import.meta.url))) {
  process.exit(main());
}

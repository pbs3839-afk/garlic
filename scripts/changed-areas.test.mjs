import assert from 'node:assert/strict';
import { execFileSync } from 'node:child_process';
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { test } from 'node:test';
import { fileURLToPath } from 'node:url';
import { AREAS, decide } from './changed-areas.mjs';

const REPO = path.resolve(path.dirname(fileURLToPath(import.meta.url)), '..');

function on(result) {
  return AREAS.filter((area) => result[area]);
}

test('서버 코드를 바꾸면 server와 hooks만 돈다', () => {
  assert.deepEqual(on(decide(['src/main/java/garlic/App.java', 'migrations/V0038__x.sql'])), ['server', 'hooks']);
});

test('화면만 바꾸면 web과 hooks만 돈다', () => {
  assert.deepEqual(on(decide(['web/src/App.tsx'])), ['web', 'hooks']);
});

test('검색 서버만 바꾸면 search만 돈다', () => {
  assert.deepEqual(on(decide(['search/app.py'])), ['search']);
});

test('플러그인과 훅만 바꾸면 hooks만 돈다', () => {
  assert.deepEqual(on(decide(['plugin/hooks/news.mjs', 'AGENTS.md', 'docs/prompts/agent.md'])), ['hooks']);
});

test('다른 잡의 시험이 읽는 파일을 바꾸면 그 잡도 돈다', () => {
  for (const file of ['deploy/compose.yaml', 'deploy/env.example', 'deploy/nginx/templates/routes.conf.template']) {
    assert.deepEqual(on(decide([file])), ['server', 'web', 'hooks'], file);
  }
  assert.deepEqual(on(decide(['scripts/new_project.sql'])), ['server', 'hooks']);
  assert.deepEqual(on(decide(['scripts/pr-size.mjs'])), ['hooks']);
  assert.deepEqual(on(decide(['LICENSE'])), ['hooks']);
});

// 임시 저장소에 커밋 하나를 두고, change가 바꾼 것을 다음 커밋으로 만들어 스크립트가 고른 잡을 돌려준다.
function runOn(files, change) {
  const repo = fs.mkdtempSync(path.join(os.tmpdir(), 'garlic-areas-'));
  const git = (...args) => execFileSync('git', ['-C', repo, '-c', 'user.name=t', '-c', 'user.email=t@example.test', '-c', 'commit.gpgsign=false', ...args], { encoding: 'utf8' });
  const write = (file) => {
    fs.mkdirSync(path.dirname(path.join(repo, file)), { recursive: true });
    fs.writeFileSync(path.join(repo, file), `${file}\n`.repeat(20));
  };
  git('init', '-q', '-b', 'main');
  files.forEach(write);
  git('add', '-A');
  git('commit', '-q', '-m', 'a');
  git('switch', '-q', '-c', 'pr');
  change({ git, write });
  git('add', '-A');
  git('commit', '-q', '-m', 'b');
  const { GITHUB_OUTPUT, ...env } = process.env;
  const out = execFileSync(process.execPath, [path.join(REPO, 'scripts/changed-areas.mjs'), 'main'], { cwd: repo, encoding: 'utf8', env });
  return AREAS.filter((area) => out.includes(`${area}=true`));
}

test('파일을 옮기면 옛 자리의 시험도 돌리고, 문서를 지우면 hooks를 돌린다', () => {
  const move = (from, to) => ({ git }) => {
    git('mv', from, to);
  };
  assert.deepEqual(runOn(['src/A.java', 'docs/x.md'], move('src/A.java', 'docs/A.java')), ['server', 'hooks']);
  assert.deepEqual(runOn(['docs/agent-tools.md', 'docs/x.md'], ({ git }) => git('rm', '-q', 'docs/agent-tools.md')), ['hooks']);
  assert.deepEqual(runOn(['docs/x.md'], ({ write }) => write('docs/한글 문서.md')), []);
});

test('설계 문서만 바꾸면 아무 잡도 돌지 않는다', () => {
  assert.deepEqual(on(decide(['docs/deploy.md', 'README.md'])), []);
});

test('워크플로를 바꾸면 모두 돈다', () => {
  assert.deepEqual(on(decide(['.github/workflows/test.yml'])), AREAS);
});

test('규칙에 없는 파일이 하나라도 있으면 모두 돈다', () => {
  assert.deepEqual(on(decide(['docs/deploy.md', 'new-top-level.txt'])), AREAS);
});

test('저장소 맨 위의 파일과 폴더는 모두 규칙에 있다', () => {
  const unknown = fs.readdirSync(REPO)
    .filter((name) => name !== '.git')
    .filter((name) => {
      const file = fs.statSync(path.join(REPO, name)).isDirectory() ? `${name}/x` : name;
      return on(decide([file])).length === AREAS.length && !name.startsWith('.github');
    });
  assert.deepEqual(unknown, []);
});

test('changes 잡이 성공하지 않으면 나머지 잡은 건너뛰지 않고 모두 돈다', () => {
  const yml = fs.readFileSync(path.join(REPO, '.github/workflows/test.yml'), 'utf8');
  for (const area of AREAS) {
    const job = new RegExp(`^  ${area}:\\n((?: {4}.*\\n|\\n)+)`, 'm').exec(yml)?.[1] ?? '';
    assert.match(job, /^ {4}needs: changes$/m, area);
    // !cancelled() 같은 상태 함수가 없으면 GitHub은 needs가 실패한 잡을 조건과 관계없이 건너뛴다.
    const condition = `if: \${{ !cancelled() && (needs.changes.result != 'success' || needs.changes.outputs.${area} == 'true') }}`;
    assert.ok(job.split('\n').includes(`    ${condition}`), `${area}: ${condition}`);
  }
});

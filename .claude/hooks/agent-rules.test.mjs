import assert from 'node:assert/strict';
import fs from 'node:fs';
import path from 'node:path';
import { test } from 'node:test';
import { fileURLToPath } from 'node:url';
import {
  apiPaths,
  bannedToolParams,
  columnMismatches,
  checksSeat,
  constructorTypes,
  createdTables,
  grantTables,
  hashLines,
  javaFeatureProblems,
  migrationHoles,
  missingSignedIn,
  needsSeat,
  numberedMigrations,
  parseEntity,
  REPO,
  toolParamNames,
  webFeatureProblems,
} from './agent-rules.mjs';

const HASHES = path.join(path.dirname(fileURLToPath(import.meta.url)), 'applied-migrations.sha256');

function read(rel) {
  return fs.readFileSync(path.join(REPO, rel), 'utf8');
}

function walk(rel, suffix) {
  const abs = path.join(REPO, rel);
  return fs.readdirSync(abs, { withFileTypes: true }).flatMap((entry) => {
    const next = path.join(rel, entry.name);
    if (entry.isDirectory()) return walk(next, suffix);
    return entry.name.endsWith(suffix) ? [next] : [];
  });
}

function classIndex() {
  const index = new Map();
  for (const rel of walk('src/main/java', '.java')) {
    const found = /(?:class|record|interface|enum)\s+([A-Z]\w*)/.exec(read(rel));
    if (!found) continue;
    const list = index.get(found[1]) ?? [];
    list.push(rel);
    index.set(found[1], list);
  }
  return index;
}

test('파서는 고칠 수 없는 열과 자리 확인을 가른다', () => {
  const grants = grantTables(`
    GRANT SELECT, INSERT, UPDATE (title) ON items TO 'garlic_app_role';
    GRANT SELECT, INSERT ON work_logs TO 'garlic_app_role';
  `);
  const open = parseEntity(`
    @Entity
    @Table(name = "items")
    class ItemEntity {
      @Id
      private Long id;
      @Column(nullable = false)
      private String title;
      private String author;
    }
  `);
  assert.deepEqual(columnMismatches(open, grants), [
    'items.author: 앱이 고치지 못하는 열인데 updatable=false가 없다',
  ]);
  const frozen = parseEntity(`
    @Entity
    @Immutable
    @Table(name = "work_logs")
    class WorkLogEntity {
      @Id
      private Long id;
      private String summary;
    }
  `);
  assert.deepEqual(columnMismatches(frozen, grants), []);
  assert.deepEqual(createdTables('CREATE TABLE items (\nCREATE TABLE work_logs ('), ['items', 'work_logs']);
  assert.deepEqual(migrationHoles(['0001_a.sql', '0002_b.sql']), []);
  assert.deepEqual(migrationHoles(['0001_a.sql', '0003_b.sql']), [2]);
  const api = `
    @RestController
    @RequestMapping("/api/projects/{key}")
    class ProjectController {
      public ProjectController(ProjectService service, Clock clock) {}
      @GetMapping
      public ProjectDetailResponse project(@RequestAttribute(SignedIn.KEY) SignedIn me, @PathVariable String key) {
        return this.service.project(me, key);
      }
      @PostMapping("/close")
      public void close(@PathVariable String key) {
      }
    }
  `;
  assert.deepEqual(apiPaths(api), ['/api/projects/{key}', '/api/projects/{key}/close']);
  assert.equal(needsSeat(api), true);
  assert.deepEqual(missingSignedIn(api), ['/api/projects/{key}/close']);
  assert.deepEqual(constructorTypes(api), ['ProjectService', 'Clock']);
  assert.equal(checksSeat('return this.people.seat(key, me.userId())'), true);
  assert.equal(checksSeat('this.people.requireSeat(project, me);'), true);
  assert.equal(checksSeat('this.people.seatEvenIfClosed(project, id)'), false);
  const tool = '@McpToolParam(description = "x") String role, @McpToolParam(description = "y") String project)';
  assert.deepEqual(toolParamNames(tool), ['role', 'project']);
  assert.deepEqual(bannedToolParams(tool), ['project']);
});

test('서버 코드는 기능 폴더에 있고 화면 코드는 web/src의 세 자리 중 하나다', () => {
  assert.deepEqual(javaFeatureProblems(REPO), []);
  assert.deepEqual(webFeatureProblems(REPO), []);
});

test('번호 붙은 변경 파일은 더하기만 하고 번호가 비지 않는다', () => {
  const dir = path.join(REPO, 'migrations');
  const names = numberedMigrations(dir);
  assert.deepEqual(migrationHoles(names), []);
  const expected = fs.readFileSync(HASHES, 'utf8').trimEnd();
  const actual = hashLines(names.map((name) => path.join(dir, name)));
  assert.equal(actual, expected, '적용된 변경 파일의 내용이 바뀌었다. 그 파일은 고치지 말고 다음 번호 파일을 더한 뒤 해시에도 그 파일만 더한다.');
  const extras = fs.readdirSync(dir).filter((name) => name.endsWith('.sql') && !/^\d+_/.test(name) && name !== 'R_app_grants.sql');
  assert.deepEqual(extras, []);
});

test('만든 테이블은 앱 권한이 있고, 앱이 고치지 못하는 열은 Hibernate도 고치지 않는다', () => {
  const sql = fs.readdirSync(path.join(REPO, 'migrations'))
    .filter((name) => name.endsWith('.sql'))
    .map((name) => read(path.join('migrations', name)))
    .join('\n');
  const grants = grantTables(read('migrations/R_app_grants.sql'));
  const created = new Set(createdTables(sql));
  const missingGrant = [...created].filter((table) => !grants.has(table)).sort();
  assert.deepEqual(missingGrant, []);
  const problems = [];
  for (const rel of walk('src/main/java', 'Entity.java')) {
    const entity = parseEntity(read(rel));
    assert.ok(entity, `${rel} 에서 테이블을 읽지 못했다`);
    assert.ok(created.has(entity.table), `${rel} 의 ${entity.table} 를 만드는 변경 파일이 없다`);
    problems.push(...columnMismatches(entity, grants).map((problem) => `${rel}: ${problem}`));
  }
  assert.deepEqual(problems, []);
});

test('/api 컨트롤러는 오류 모양과 로그인 사용자를 고정하고, 프로젝트 주소는 자리를 확인한다', () => {
  const classes = classIndex();
  const problems = [];
  for (const rel of walk('src/main/java', 'Controller.java')) {
    const source = read(rel);
    const paths = apiPaths(source);
    if (paths.some((item) => item.startsWith('/api')) && !source.includes('@ApiErrors.Applies')) {
      problems.push(`${rel}: /api 인데 @ApiErrors.Applies 가 없다`);
    }
    for (const item of missingSignedIn(source)) problems.push(`${rel}: ${item} 에 SignedIn 이 없다`);
    if (!needsSeat(source)) continue;
    const deps = constructorTypes(source).flatMap((type) => classes.get(type) ?? []);
    const seat = deps.some((file) => checksSeat(read(file))) || checksSeat(source);
    if (!seat) problems.push(`${rel}: /api/projects/{key} 인데 자리 확인(requireSeat 또는 seat)이 없다`);
  }
  assert.deepEqual(problems, []);
});

test('도구는 부른 사람을 Caller에서 꺼내고 인자로 받지 않는다', () => {
  const problems = [];
  for (const rel of walk('src/main/java', '.java')) {
    const source = read(rel);
    if (!source.includes('@McpTool')) continue;
    if (!source.includes('Caller.from')) problems.push(`${rel}: Caller.from 이 없다`);
    for (const name of bannedToolParams(source)) problems.push(`${rel}: 인자 ${name} 로 사람이나 프로젝트를 받는다`);
  }
  assert.deepEqual(problems, []);
});

test('CLAUDE.md는 AGENTS.md만 불러온다', () => {
  const imports = read('CLAUDE.md').match(/^@\S+$/gm);
  assert.deepEqual(imports, ['@AGENTS.md']);
});

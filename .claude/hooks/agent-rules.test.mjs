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
import { answerType, serverRecords, typeProblems, webTypes } from './api-types.mjs';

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

// 화면이 부르는 일(api.ts의 ServiceApi)마다 답하는 컨트롤러 메서드. 답이 없는 일(void)은 적지 않는다.
const ANSWERS = {
  account: 'login/MeController.me',
  templates: 'project/NewProjectController.templates',
  checkKey: 'project/NewProjectController.checkKey',
  createProject: 'project/NewProjectController.create',
  project: 'project/ProjectController.project',
  overview: 'project/ProjectController.overview',
  issueAgentToken: 'member/AgentTokenController.issue',
  connection: 'member/AgentTokenController.connection',
  people: 'member/MemberController.people',
  invite: 'member/MemberController.invite',
  changeRole: 'member/MemberController.changeRole',
  transferOwner: 'member/MemberController.transfer',
  invitation: 'member/InviteController.invite',
  acceptInvite: 'member/InviteController.accept',
  reviews: 'item/ApprovalController.reviews',
  items: 'item/ItemController.items',
  settingVersions: 'settingwatch/SettingVersionController.versions',
  item: 'item/ItemController.item',
  settingChoices: 'settingchoice/SettingChoiceController.choices',
  pickSetting: 'settingchoice/SettingChoiceController.pick',
  setSettingUse: 'settingchoice/SettingChoiceController.use',
  createSettingGroup: 'settingchoice/SettingChoiceController.createGroup',
  updateSettingGroup: 'settingchoice/SettingChoiceController.updateGroup',
  claims: 'claim/ClaimController.claims',
  logs: 'worklog/LogController.logs',
  tasks: 'task/TaskController.list',
  createTask: 'task/TaskController.create',
  takeTask: 'task/TaskController.take',
  releaseTask: 'task/TaskController.release',
  finishTask: 'task/TaskController.done',
  dropTask: 'task/TaskController.drop',
  changeTaskDates: 'task/TaskController.dates',
  saveProject: 'project/ProjectSettingsController.save',
  reopenProject: 'project/ProjectController.reopen',
  addItem: 'item/ItemController.add',
  setGuard: 'item/ItemController.guard',
  slippedRules: 'item/ItemController.slipped',
  unusedRules: 'item/ItemController.unused',
  projectHistory: 'project/ProjectSettingsController.history',
  githubWebhook: 'webhook/GithubWebhookSettingsController.show',
  renewGithubWebhook: 'webhook/GithubWebhookSettingsController.renew',
  offGithubWebhook: 'webhook/GithubWebhookSettingsController.off',
  agentLoginRequest: 'agentlogin/ConsentController.view',
  approveAgentLogin: 'agentlogin/ConsentController.approve',
  denyAgentLogin: 'agentlogin/ConsentController.deny',
  agentLogins: 'agentlogin/AgentConnectionController.list',
  startHostedLogin: 'agentlogin/AgentConnectionController.startHosted',
};

// record로 답하지 않아 대 보지 못하는 일. loginRefusal은 Map으로 답하고, weekly는 서버에 아직 없다.
const NOT_RECORDS = ['loginRefusal', 'weekly'];

// 화면이 통째로 보내는 타입과 그것을 받는 record.
const BODIES = {
  ProjectInput: 'ProjectInputRequest',
  ProjectEdit: 'ProjectEditRequest',
  NewItem: 'ItemCreateRequest',
  ItemEdit: 'ReviewEditRequest',
  NewTask: 'TaskCreateRequest',
  SettingUse: 'SettingUseRequest',
};

// 서버에 없다고 이미 아는 화면 필드. waiting은 가짜 구현만 채우고, copyFrom은 서버에 아직 없어 보내지 않는다.
const WEB_ONLY = ['ProjectSummary.waiting', 'ProjectDetail.waiting', 'ProjectInput.copyFrom'];

test('타입 파서는 서버와 화면의 어긋난 필드를 짚는다', () => {
  const web = webTypes(`
    export interface Named { name: string }
    /** 설명; 안의 글자는 읽지 않는다 */
    export interface Row extends Named { id: number; /** x */ tags: string[]; ref: Ref | null; state: State }
    export interface Ref { id: number }
    export type State = 'on' | 'off';
    export type Check = { ok: true } | { ok: false; message: string };
    export interface Page<T> { total: number; items: T[] }
    export interface Short extends Omit<Row, 'tags' | 'ref'> { at: { day: number }[] }
    export interface ServiceApi { rows(key: string): Promise<Page<Row>>; gone(): Promise<void> }
  `);
  assert.deepEqual([...web.answers], [['rows', 'Page<Row>'], ['gone', 'void']]);
  const java = (row) => serverRecords([
    `public record PageDto(int total, List<RowDto> items) {}`,
    `public record RowDto(${row}) { record RefDto(@JsonProperty("id") long id) {} }`,
    `record CheckDto(boolean ok, String message) {} record DayDto(long day) {}`,
    `record ShortDto(String name, long id, String state, List<DayDto> at) {}`,
  ]);
  const good = java('String name, long id, List<String> tags, RefDto ref, String state');
  assert.deepEqual(typeProblems('Page<Row>', 'PageDto', web, good), []);
  assert.deepEqual(typeProblems('Check', 'CheckDto', web, good), []);
  assert.deepEqual(typeProblems('Short', 'ShortDto', web, good), []);
  const renamed = java('String label, long id, List<String> tags, RefDto ref, String state');
  assert.deepEqual(typeProblems('Page<Row>', 'PageDto', web, renamed), ['Row.name: 서버의 RowDto 에 없다', 'RowDto.label: 화면의 Row 에 없다']);
  const other = java('String name, String id, String tags, RefDto ref, String state');
  assert.deepEqual(typeProblems('Page<Row>', 'PageDto', web, other), ['Row.id: 화면은 number, 서버는 String', 'Row.tags: 화면은 string[], 서버는 String']);
  assert.equal(answerType('public ResponseEntity<List<RowDto>> rows(@X SignedIn me) {', 'rows'), 'List<RowDto>');
});

test('서버의 record와 화면의 api.ts는 같은 필드 이름을 쓴다', () => {
  const web = webTypes(read('web/src/service/data/api.ts'));
  const records = serverRecords(walk('src/main/java', '.java').map(read));
  const answering = [...web.answers].filter(([, type]) => type !== 'void').map(([name]) => name);
  assert.deepEqual(
    answering.filter((name) => !NOT_RECORDS.includes(name)).sort(),
    Object.keys(ANSWERS).sort(),
    'api.ts의 ServiceApi에 일을 더하거나 뺐으면 위 ANSWERS에도 답하는 컨트롤러를 적는다.',
  );
  const problems = new Set();
  for (const [name, place] of Object.entries(ANSWERS)) {
    const [, feature, controller, method] = /^(\w+)\/(\w+)\.(\w+)$/.exec(place);
    const type = answerType(read(`src/main/java/garlic/${feature}/controller/${controller}.java`), method);
    assert.ok(type, `${place} 를 찾지 못했다`);
    for (const problem of typeProblems(web.answers.get(name), type, web, records, WEB_ONLY, {}, name)) problems.add(problem);
  }
  for (const [body, record] of Object.entries(BODIES)) {
    for (const problem of typeProblems(body, record, web, records, WEB_ONLY)) problems.add(problem);
  }
  assert.deepEqual([...problems], []);
});

test('CLAUDE.md는 AGENTS.md만 불러온다', () => {
  const imports = read('CLAUDE.md').match(/^@\S+$/gm);
  assert.deepEqual(imports, ['@AGENTS.md']);
});

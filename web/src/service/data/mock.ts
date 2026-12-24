import { href } from '../app/router';
import {
  ApiError,
  LIST_KEY,
  PROJECT_KEY,
  SERVER_MISSING,
  AGENT_LABEL_MAX,
  AGENT_TOKENS_MAX,
  type Account,
  type AgentLogin,
  type AgentLoginRequest,
  type AgentLoginScope,
  type AgentToken,
  HOSTED_LABEL,
  HOSTED_PLACE,
  type HostedService,
  type Connection,
  type Guard,
  type Invitation,
  type Invited,
  type KindDef,
  type PartPath,
  type Me,
  type MissingFeature,
  type NewItem,
  type Overview,
  type Person,
  type ProjectChange,
  type ProjectDetail,
  type ProjectEdit,
  type ProjectInput,
  type ProjectRole,
  type ProjectSummary,
  type RoleDef,
  type ServiceApi,
  type Space,
  type Task,
  type TaskDates,
  type TaskFilter,
  type TaskLog,
  type Template,
  type GroupPick,
  type SettingChoices,
  type SettingGroup,
  type SettingOption,
  type SettingUse,
  type SettingVersion,
  type Weekly,
} from './api';
import { hostedServiceOf } from '../connect/agentLogin';
import { notifyLoginRequired } from './changes';
import { createAgentWork, type AgentWork } from './mockAgentWork';

export type Scenario = 'new' | 'owner' | 'member' | 'invited' | 'stranger';

interface ChoiceStore {
  groups: SettingGroup[];
  options: Map<number, SettingOption>;
  picks: { itemId: number; person: string; picked: boolean; at: number }[];
  nextGroup: number;
}

export interface MockControls {
  failNext: boolean;
  slow: boolean;
}

export interface ServiceMock extends ServiceApi {
  readonly controls: MockControls;
  fakeSignIn(): Promise<Account>;
}

const FAKE_CSRF = 'test-csrf-mock';

const DAY = 86_400_000;
const HOUR = 3_600_000;
const MIN = 60_000;

const role = (key: string, label: string, forAll = false): RoleDef => ({ key, label, forAll, active: true, suggestSkills: false });
const kind = (key: string, label: string, needsApproval: boolean, needsReason = false): KindDef => ({
  key,
  label,
  needsApproval,
  needsReason,
  active: true,
});

const TEMPLATES: Template[] = [
  {
    id: '_template',
    label: '기본 틀',
    about: '파트별 에이전트를 여럿 돌리는 개발 팀. 지금 서버의 기본 틀과 같아요.',
    roles: [
      role('common', '공통', true),
      role('planning', '기획'),
      role('design', '디자인'),
      role('frontend', '프론트'),
      role('backend', '백엔드'),
      role('qa', 'QA'),
      role('docs', '문서'),
    ],
    kinds: [
      kind('decision', '결정', true, true),
      kind('rule', '규칙', true),
      kind('contract', '파트 간 약속', true),
      kind('game_design', '게임 기획', false),
      kind('term', '용어', false),
      kind('setting', 'AI 세팅', true),
    ],
  },
  {
    id: 'small',
    label: '작게 시작',
    about: '파트를 셋으로 줄였어요. 두세 명이 시작할 때.',
    roles: [role('common', '공통', true), role('dev', '개발'), role('docs', '문서')],
    kinds: [
      kind('decision', '결정', true, true),
      kind('rule', '규칙', true),
      kind('term', '용어', false),
      kind('setting', 'AI 세팅', true),
    ],
  },
  {
    id: 'blank',
    label: '비어 있는 틀',
    about: '모두에게 보이는 파트 하나와 결정 분류 하나만 둬요. 설정에서 직접 채워요.',
    roles: [role('common', '공통', true)],
    kinds: [kind('decision', '결정', true, true)],
  },
];

const TAKEN = new Set(['shop', 'demo']);
const RESERVED = new Set([
  'admin',
  'api',
  'auth',
  'new',
  'login',
  'start',
  'projects',
  'mcp',
  'p',
  'invite',
  'preview',
  'assets',
  'admin-app',
  'static',
  'server',
  'system',
]);

interface StoredInvite {
  id: number;
  email: string;
  role: Exclude<ProjectRole, 'owner'>;
  invitedBy: string;
  createdAt: number;
  expiresAt: number;
  status: 'open' | 'accepted' | 'canceled';
}

interface StoredProject {
  history?: ProjectChange[];
  key: string;
  label: string;
  spaceId: string | null;
  closed: boolean;
  roles: RoleDef[];
  kinds: KindDef[];
  createdAt: number;
  updatedAt: number;
  repos?: string[];
  partPaths?: PartPath[];
  webhookSecret?: string | null;
  people: Person[];
  invites: StoredInvite[];
}

interface StoredTask extends Omit<Task, 'claims' | 'logs'> {
  project: string;
  claimIds: number[];
  logs: TaskLog[];
}

interface StoredToken extends AgentToken {
  project: string;
  personId: number;
  checks: number;
  revoked: boolean;
}

const clone = <T,>(value: T): T => structuredClone(value);
interface StoredLogin extends Omit<AgentLogin, 'person' | 'mine'> {
  project: string;
  personId: number;
  revoked: boolean;
}

interface StoredLoginRequest {
  id: string;
  clientName: string;
  redirectUri: string;
  project: string;
  scope: AgentLoginScope;
  state: string;
  expiresAt: number;
}

const LOGIN_LIMIT = 10;

function loginEndsAt(createdAt: number, lastUsedAt: number | null): number {
  return Math.min(createdAt + 90 * 86_400_000, (lastUsedAt ?? createdAt) + 30 * 86_400_000);
}

const RECENT = 24 * 3_600_000;

function agentsSince(
  claims: { owner: string; role: string; branch: string; createdAt: number }[],
  logs: { author: string; agentRole: string; branch: string | null; createdAt: number }[],
  since: number,
): number {
  const seen = new Set<string>();
  for (const c of claims) if (c.createdAt >= since) seen.add(JSON.stringify([c.owner, c.role, c.branch]));
  for (const l of logs) if (l.createdAt >= since) seen.add(JSON.stringify([l.author, l.agentRole, l.branch ?? '']));
  return seen.size;
}

function activityOf(times: number[], now = Date.now()): { day: number; count: number }[] {
  const today = Math.floor(now / DAY) * DAY;
  const first = today - 13 * DAY;
  const days = Array.from({ length: 14 }, (_, index) => ({ day: first + index * DAY, count: 0 }));
  for (const time of times) {
    const index = Math.floor((time - first) / DAY);
    if (index >= 0 && index < days.length) days[index].count += 1;
  }
  return days;
}

function mask(email: string): string {
  const at = email.indexOf('@');
  if (at <= 0) return '***';
  return email[0] + '*'.repeat(Math.max(1, Math.min(at - 1, 8))) + email.slice(at);
}

/** 2026-02-30처럼 없는 날과 1000~9999 밖의 연도는 서버의 TaskDates처럼 거절한다. */
function realDay(text: string): boolean {
  if (!/^[1-9]\d{3}-\d{2}-\d{2}$/.test(text)) return false;
  const date = new Date(`${text}T00:00:00Z`);
  return !Number.isNaN(date.getTime()) && date.toISOString().startsWith(text);
}

/** 서버의 TaskDates와 같은 검사. 날짜 모양과 시작일이 마감보다 늦지 않은지 본다. */
function checkDates({ startOn, dueOn }: TaskDates) {
  if (startOn !== null && !realDay(startOn)) throw new ApiError(400, 'invalid', '시작일은 2026-12-01 같은 날짜로 적어 주세요.');
  if (dueOn !== null && !realDay(dueOn)) throw new ApiError(400, 'invalid', '마감은 2026-12-01 같은 날짜로 적어 주세요.');
  if (startOn !== null && dueOn !== null && startOn > dueOn) {
    throw new ApiError(400, 'invalid', '시작일이 마감보다 늦어요. 두 날짜를 다시 골라 주세요.');
  }
}

/** 서버의 목록 차례. 열린 일과 맡은 일은 마감이 가까운 것부터(마감 없으면 뒤), 닫힌 일은 그 뒤에 최근에 닫은 것부터. */
function byDue(a: Pick<Task, 'id' | 'dueOn' | 'closedAt'>, b: Pick<Task, 'id' | 'dueOn' | 'closedAt'>): number {
  const closedA = a.closedAt !== null ? 1 : 0;
  const closedB = b.closedAt !== null ? 1 : 0;
  if (closedA !== closedB) return closedA - closedB;
  if (closedA === 1) return (b.closedAt ?? 0) - (a.closedAt ?? 0) || a.id - b.id;
  if (a.dueOn !== b.dueOn) {
    if (a.dueOn === null) return 1;
    if (b.dueOn === null) return -1;
    return a.dueOn < b.dueOn ? -1 : 1;
  }
  return a.id - b.id;
}

export function createServiceMock(options: {
  scenario?: Scenario;
  delayMs?: number;
  serverGaps?: boolean;
  settingVersions?: SettingVersion[];
  settingVersionsFail?: boolean;
} = {}): ServiceMock {
  const scenario = options.scenario ?? 'new';
  const baseDelay = options.delayMs ?? 300;
  const missing: ReadonlySet<MissingFeature> = options.serverGaps ? SERVER_MISSING : new Set();
  const controls: MockControls = { failNext: false, slow: false };
  const start = Date.now();
  const work = new Map<string, AgentWork>();
  const choiceStore = new Map<string, ChoiceStore>();

  const lee: Me = { name: 'lee', email: 'lee@example.com' };
  const kim: Me = { name: 'kim', email: 'kim@example.com' };
  const park: Me = { name: 'park', email: 'park@example.com' };
  const jung: Me = { name: 'jung', email: 'jung@example.com' };
  const guest: Me = { name: 'guest', email: 'guest@example.com' };
  const first: Record<Scenario, Me> = { new: kim, owner: lee, member: park, invited: jung, stranger: guest };
  let googleUser = first[scenario];

  let signedIn = scenario === 'owner' || scenario === 'member' || scenario === 'stranger';
  let nextId = 100;
  let nextInviteId = 1;
  const spaces = new Map<string, Space[]>();
  const projects: StoredProject[] = [];
  const tokens: StoredToken[] = [];
  const tasks: StoredTask[] = [];
  let nextTaskId = 1;
  const logins: StoredLogin[] = [];
  const loginRequests: StoredLoginRequest[] = [
    { id: 'mock-request', clientName: 'Claude Code', redirectUri: 'http://localhost:53682/callback', project: 'game', scope: 'mcp', state: 'mock-state-1', expiresAt: start + 10 * MIN },
    { id: 'mock-hook', clientName: 'Garlic 훅', redirectUri: 'http://127.0.0.1:47123/callback', project: 'game', scope: 'claims', state: 'mock-state-2', expiresAt: start + 10 * MIN },
    { id: 'mock-other', clientName: 'Claude Code', redirectUri: 'http://localhost:53682/callback', project: 'shop', scope: 'mcp', state: 'mock-state-3', expiresAt: start + 10 * MIN },
    { id: 'mock-cursor', clientName: 'Cursor', redirectUri: 'https://www.cursor.com/agents/mcp/oauth/callback', project: 'game', scope: 'mcp', state: 'mock-state-4', expiresAt: start + 10 * MIN },
    { id: 'mock-claude', clientName: 'Claude', redirectUri: 'https://claude.ai/api/mcp/auth_callback', project: 'game', scope: 'mcp', state: 'mock-state-5', expiresAt: start + 10 * MIN },
  ];
  const hostedStarts = new Map<string, number>();
  let held: { project: string; inviteId: number } | null = null;

  function ensureSpace(person: Me): Space[] {
    let list = spaces.get(person.email);
    if (!list) {
      list = [{ id: `s-${nextId++}`, kind: 'personal', name: '개인 공간' }];
      spaces.set(person.email, list);
    }
    return list;
  }

  if (scenario !== 'new') {
    const leeSpace = ensureSpace(lee)[0];
    const person = (id: number, me: Me, projectRole: ProjectRole, since: number): Person => ({
      id,
      name: me.name,
      email: me.email,
      role: projectRole,
      status: 'active',
      tokens: [],
      since,
    });
    const invite = (email: string, inviteRole: StoredInvite['role'], createdAt: number): StoredInvite => ({
      id: nextInviteId++,
      email,
      role: inviteRole,
      invitedBy: 'lee',
      createdAt,
      expiresAt: createdAt + 7 * DAY,
      status: 'open',
    });
    const game: StoredProject = {
      key: 'game',
      label: '게임 프로젝트',
      spaceId: null,
      closed: false,
      roles: clone(TEMPLATES[0].roles),
      kinds: clone(TEMPLATES[0].kinds),
      createdAt: start - 40 * DAY,
      updatedAt: start - 40 * DAY,
      people: [
        person(1, lee, 'owner', start - 40 * DAY),
        person(2, park, 'member', start - 38 * DAY),
        person(3, { name: 'choi', email: 'choi@example.com' }, 'approver', start - 38 * DAY),
      ],
      invites: [invite('kang@example.com', 'member', start - 2 * HOUR), invite('jung@example.com', 'approver', start - 1 * HOUR)],
    };
    projects.push(game);
    workOf(game).addExamples(start);
    if (scenario === 'invited' || scenario === 'stranger') held = { project: 'game', inviteId: game.invites[1].id };
    projects.push({
      key: 'order',
      label: '주문 앱',
      spaceId: leeSpace.id,
      closed: false,
      roles: clone(TEMPLATES[0].roles),
      kinds: clone(TEMPLATES[0].kinds),
      createdAt: start - 10 * MIN,
      updatedAt: start - 10 * MIN,
      people: [person(1, lee, 'owner', start - 10 * MIN)],
      invites: [],
    });
    const seedToken = (personId: number, label: string, createdAt: number, lastUsedAt: number | null) =>
      tokens.push({ id: nextId++, project: 'game', personId, label, createdAt, lastUsedAt, checks: 2, revoked: false });
    seedToken(1, '회사 데스크톱', start - 39 * DAY, start - 25 * MIN);
    seedToken(2, '집 노트북 (백엔드)', start - 37 * DAY, start - 2 * HOUR);
    seedToken(2, '학원 PC (QA)', start - 20 * DAY, start - 3 * DAY);
    seedToken(3, '노트북', start - 30 * DAY, null);
    const seedLogin = (personId: number, clientName: string, scope: AgentLoginScope, createdAt: number, lastUsedAt: number | null) =>
      logins.push({ id: nextId++, project: 'game', personId, clientName, scope, createdAt, lastUsedAt, endsAt: loginEndsAt(createdAt, lastUsedAt), revoked: false });
    seedLogin(1, 'Claude Code', 'mcp', start - 6 * DAY, start - 10 * MIN);
    seedLogin(1, 'Garlic 훅', 'claims', start - 6 * DAY, start - 1 * HOUR);
    seedLogin(2, 'Codex', 'mcp', start - 2 * DAY, null);
    const seedTask = (task: Partial<StoredTask> & Pick<StoredTask, 'title' | 'createdBy' | 'createdAt'>) => {
      const base: StoredTask = {
        id: nextTaskId++,
        project: 'game',
        body: '',
        role: null,
        startOn: null,
        dueOn: null,
        status: 'open',
        assignee: null,
        takenAt: null,
        takenTool: null,
        createdVia: 'human',
        createdTool: null,
        updatedAt: task.createdAt,
        closedBy: null,
        closedAt: null,
        claimIds: [],
        logs: [],
        ...task,
      };
      tasks.push(base);
    };
    const date = (at: number) => new Date(at).toISOString().slice(0, 10);
    seedTask({
      title: 'HUD 그림을 새 글꼴로 바꾸기',
      body: '체력 막대와 점수 글자를 새 글꼴(hud.ttf)로 바꾼다.',
      role: 'design',
      startOn: date(start - 1 * DAY),
      dueOn: date(start + 3 * DAY),
      status: 'taken',
      assignee: 'choi',
      takenAt: start - 22 * HOUR,
      takenTool: 'Gemini',
      createdBy: 'lee',
      createdVia: 'agent',
      createdTool: 'Codex',
      createdAt: start - 2 * DAY,
      updatedAt: start - 22 * HOUR,
      claimIds: [5],
      logs: [
        { id: 901, author: 'choi', agentRole: 'design', tool: 'Gemini', summary: 'HUD 글꼴 시안 두 가지를 올렸다', createdAt: start - 5 * HOUR },
      ],
    });
    seedTask({
      title: '주문 목록을 한 번에 50건씩 보이기',
      body: '지금은 20건씩이다. 팀 지식의 "목록은 20건" 약속을 먼저 바꾼다.',
      role: 'backend',
      dueOn: date(start + 7 * DAY),
      createdBy: 'park',
      createdAt: start - 1 * DAY,
    });
    seedTask({
      title: '로그인 화면 다듬기',
      role: 'frontend',
      dueOn: date(start - 1 * DAY),
      status: 'taken',
      assignee: 'park',
      takenAt: start - 3 * DAY,
      createdBy: 'lee',
      createdAt: start - 4 * DAY,
      updatedAt: start - 3 * DAY,
    });
    seedTask({
      title: '배포 문서 쓰기',
      role: 'docs',
      status: 'done',
      assignee: 'lee',
      takenAt: start - 6 * DAY,
      createdBy: 'lee',
      createdAt: start - 7 * DAY,
      updatedAt: start - 5 * DAY,
      closedBy: 'lee',
      closedAt: start - 5 * DAY,
    });
  }

  async function wait() {
    const ms = baseDelay + (controls.slow ? 2000 : 0);
    if (ms > 0) await new Promise((resolve) => setTimeout(resolve, ms));
    if (controls.failNext) {
      controls.failNext = false;
      throw new ApiError(503, 'unavailable', '서버가 잠시 답하지 못했어요. 잠시 뒤 다시 눌러 주세요.');
    }
  }

  function needSignIn() {
    if (!signedIn) {
      notifyLoginRequired();
      throw new ApiError(401, 'login_required', '로그인이 필요해요. 다시 로그인해 주세요.');
    }
  }

  function gap(feature: MissingFeature) {
    if (missing.has(feature)) {
      throw new ApiError(501, 'not_on_server', `서버에 아직 없는 기능이에요(${feature}). 화면이 이 기능을 부르지 않게 고쳐 주세요.`);
    }
  }

  function me(): Me {
    return googleUser;
  }

  function seatOf(project: StoredProject): Person | undefined {
    return project.people.find((p) => p.email === me().email);
  }

  function find(key: string): StoredProject {
    needSignIn();
    const project = projects.find((x) => x.key === key && !x.closed && seatOf(x));
    if (!project) {
      throw new ApiError(404, 'not_found', '없는 프로젝트이거나 들어갈 수 없는 프로젝트예요. 주소의 키를 확인하거나 주인에게 초대를 받아 주세요.');
    }
    return project;
  }

  function myRole(project: StoredProject): ProjectRole {
    return seatOf(project)?.role ?? 'member';
  }

  function ownerOnly(project: StoredProject) {
    if (myRole(project) !== 'owner') {
      throw new ApiError(403, 'owner_only', '프로젝트 주인만 할 수 있는 일이에요. 주인에게 말해 주세요.');
    }
  }

  function workOf(project: StoredProject): AgentWork {
    let found = work.get(project.key);
    if (!found) {
      found = createAgentWork(project);
      work.set(project.key, found);
    }
    return found;
  }

  function approverOnly(project: StoredProject) {
    if (myRole(project) === 'member') {
      throw new ApiError(403, 'approver_only', '팀원은 읽기만 해요. 승인, 반려, 고치기, 강제 해제는 승인자나 주인에게 부탁해 주세요.');
    }
  }

  function nameIn(project: StoredProject): string {
    return seatOf(project)?.name ?? me().name;
  }

  function choicesOf(project: StoredProject): ChoiceStore {
    let found = choiceStore.get(project.key);
    if (!found) {
      found = { groups: [], options: new Map(), picks: [], nextGroup: 1 };
      choiceStore.set(project.key, found);
    }
    return found;
  }

  function liveOptional(project: StoredProject, store: ChoiceStore, itemId: number) {
    const option = store.options.get(itemId);
    if (!option || option.mode !== 'optional') return false;
    return workOf(project)
      .items({ kind: 'setting', status: 'valid', limit: 1000 })
      .items.some((x) => x.id === itemId && x.approvedBy);
  }

  function setPick(store: ChoiceStore, itemId: number, person: string, picked: boolean) {
    const at = Date.now() + store.picks.length;
    const found = store.picks.find((x) => x.itemId === itemId && x.person === person);
    if (found) Object.assign(found, { picked, at });
    else store.picks.push({ itemId, person, picked, at });
  }

  /** 택1 묶음에서 한 사람이 둘 이상 골랐으면 가장 최근 것만 남긴다. 서버의 keepOne과 같다. */
  function keepOne(store: ChoiceStore, groupId: number) {
    const group = store.groups.find((g) => g.id === groupId);
    if (!group || group.pick !== 'one') return;
    const kept = new Set<string>();
    const inGroup = store.picks
      .filter((x) => x.picked && store.options.get(x.itemId)?.groupId === groupId)
      .sort((a, b) => b.at - a.at);
    for (const pick of inGroup) {
      if (kept.has(pick.person)) pick.picked = false;
      else kept.add(pick.person);
    }
  }

  function applyUse(store: ChoiceStore, itemId: number, use: SettingUse) {
    if (use.mode === 'required' && use.groupId !== null) {
      throw new ApiError(400, 'invalid', '필수 세팅은 묶음에 넣지 않아요. 묶음을 비우거나 선택 세팅으로 바꿔 주세요.');
    }
    if (use.groupId !== null && !store.groups.some((g) => g.id === use.groupId)) {
      throw new ApiError(404, 'not_found', `이 프로젝트에 없는 묶음이에요(#${use.groupId}).`);
    }
    store.options.set(itemId, { itemId, mode: use.mode, groupId: use.mode === 'optional' ? use.groupId : null });
    if (use.groupId !== null) keepOne(store, use.groupId);
  }

  function choicesView(project: StoredProject): SettingChoices {
    const store = choicesOf(project);
    const name = nameIn(project);
    const manage = myRole(project) !== 'member';
    const live = store.picks.filter((x) => x.picked && liveOptional(project, store, x.itemId));
    return clone({
      groups: [...store.groups].sort((a, b) => a.label.localeCompare(b.label)),
      options: [...store.options.values()].sort((a, b) => a.itemId - b.itemId),
      mine: live.filter((x) => x.person === name).map((x) => x.itemId).sort((a, b) => a - b),
      picks: manage
        ? live.map((x) => ({ itemId: x.itemId, person: x.person })).sort((a, b) => a.itemId - b.itemId || a.person.localeCompare(b.person))
        : [],
      canManage: manage,
    });
  }

  function groupLabel(store: ChoiceStore, label: string, except?: number) {
    const trimmed = label.trim();
    if (!trimmed) throw new ApiError(400, 'invalid', '묶음 이름을 적어 주세요.');
    if (store.groups.some((g) => g.label === trimmed && g.id !== except)) {
      throw new ApiError(409, 'label_taken', '이름이 같은 묶음이 이미 있어요. 다른 이름을 적어 주세요.');
    }
    return trimmed;
  }

  function taskView(task: StoredTask): Task {
    const project = projects.find((x) => x.key === task.project)!;
    const live = task.claimIds.length > 0 ? workOf(project).claims() : [];
    const { project: _project, claimIds, logs, ...rest } = task;
    return {
      ...clone(rest),
      claims: live
        .filter((c) => claimIds.includes(c.id))
        .map(({ id, owner, role: r, tool, branch, areas, expiresAt }) => ({
          id,
          owner,
          role: r,
          tool,
          branch,
          areas: [...areas],
          expiresAt,
        })),
      logs: clone(logs).slice(0, 3),
    };
  }

  function changingTask(project: StoredProject, id: number): StoredTask {
    const task = tasks.find((t) => t.project === project.key && t.id === id);
    if (!task) throw new ApiError(404, 'not_found', '이 프로젝트에 없는 할 일이에요. 목록을 다시 불러와 주세요.');
    if (task.status === 'done' || task.status === 'dropped') {
      const what = task.status === 'done' ? '끝낸' : '취소한';
      throw new ApiError(409, 'closed', `이미 ${what} 일이에요(${task.closedBy}). 다시 할 일이면 새로 만들어 주세요.`);
    }
    return task;
  }

  async function closeTask(key: string, id: number, updatedAt: number, status: 'done' | 'dropped'): Promise<Task> {
    await wait();
    const project = find(key);
    const name = seatOf(project)?.name ?? me().name;
    const task = changingTask(project, id);
    mineOrManager(project, task, '끝내기와 취소');
    sameRead(task, updatedAt);
    task.status = status;
    task.closedBy = name;
    task.closedAt = touched(task);
    return taskView(task);
  }

  function mineOrManager(project: StoredProject, task: StoredTask, what: string) {
    const name = seatOf(project)?.name ?? me().name;
    if (task.assignee !== name && task.createdBy !== name && myRole(project) === 'member') {
      throw new ApiError(403, 'not_yours', `${what}는 담당자, 만든 사람, 주인과 승인자만 할 수 있어요. 담당자나 만든 사람에게 말해 주세요.`);
    }
  }

  function myTaskCount(project: StoredProject): number {
    const name = seatOf(project)?.name;
    return tasks.filter((t) => t.project === project.key && t.status === 'taken' && t.assignee === name).length;
  }

  function sameRead(task: StoredTask, updatedAt: number) {
    if (task.updatedAt !== updatedAt) {
      throw new ApiError(409, 'changed', '그 사이 다른 사람이 이 할 일을 바꿨어요. 목록을 다시 불러온 뒤 해 주세요.');
    }
  }

  function touched(task: StoredTask): number {
    const at = Math.max(Date.now(), task.updatedAt + 1);
    task.updatedAt = at;
    return at;
  }

  function note(project: StoredProject, what: string) {
    (project.history ??= []).unshift({ at: Date.now(), by: me().name, what });
  }

  function summary(project: StoredProject): ProjectSummary {
    return {
      key: project.key,
      label: project.label,
      spaceId: project.spaceId,
      myRole: myRole(project),
      closed: project.closed,
      waiting: workOf(project).reviews().waiting.count,
    };
  }

  function detail(project: StoredProject): ProjectDetail {
    return {
      ...summary(project),
      roles: clone(project.roles),
      kinds: clone(project.kinds),
      createdAt: project.createdAt,
      updatedAt: project.updatedAt,
      repos: clone(project.repos ?? []),
      partPaths: clone(project.partPaths ?? []),
    };
  }

  function account(): Account {
    return {
      me: { ...me() },
      spaces: clone(ensureSpace(me())),
      projects: projects.filter((x) => seatOf(x) && (!x.closed || myRole(x) === 'owner')).map(summary),
      csrf: FAKE_CSRF,
    };
  }

  function openInvites(project: StoredProject): StoredInvite[] {
    const now = Date.now();
    return project.invites.filter((i) => i.status === 'open' && i.expiresAt > now);
  }

  function invitedPerson(invite: StoredInvite): Person {
    return { id: invite.id, name: invite.email, email: invite.email, role: invite.role, status: 'invited', tokens: [], since: invite.createdAt };
  }

  function peopleOf(project: StoredProject): Person[] {
    const active = project.people.map((p) => ({
      ...p,
      tokens: tokens
        .filter((t) => t.project === project.key && t.personId === p.id && !t.revoked)
        .map(({ id, label, createdAt, lastUsedAt }) => ({ id, label, createdAt, lastUsedAt })),
    }));
    return [...active, ...openInvites(project).map(invitedPerson)];
  }

  function keyProblem(key: string): string | null {
    if (!PROJECT_KEY.test(key)) return '키는 영어 소문자, 숫자, -, _ 로 40자까지 쓰고 글자나 숫자로 시작해요.';
    if (RESERVED.has(key)) return `서버가 쓰는 말이라 키로 쓸 수 없어요(${key}). 다른 키를 적어 주세요.`;
    if (TAKEN.has(key) || projects.some((x) => x.key === key)) return '이미 쓰는 키예요. 다른 키를 적어 주세요.';
    return null;
  }

  function checkList(roles: RoleDef[], kinds: KindDef[]) {
    for (const list of [roles, kinds]) {
      const keys = new Set<string>();
      for (const row of list) {
        if (!LIST_KEY.test(row.key)) {
          throw new ApiError(400, 'invalid', `키 ${row.key || '(빈 값)'}는 쓸 수 없어요. 영어 소문자로 시작하고 소문자, 숫자, _만 써 주세요.`);
        }
        if (keys.has(row.key)) throw new ApiError(400, 'invalid', `키 ${row.key}가 두 번 있어요. 하나를 다른 키로 바꿔 주세요.`);
        keys.add(row.key);
        if (row.label.trim() === '' || row.label.length > 200) {
          throw new ApiError(400, 'invalid', `키 ${row.key}의 이름이 비었거나 200자를 넘어요. 이름을 고쳐 주세요.`);
        }
      }
    }
    if (!roles.some((r) => r.active)) throw new ApiError(400, 'invalid', '켜 둔 파트가 하나도 없어요. 파트를 하나 이상 켜 주세요.');
    if (!kinds.some((k) => k.active)) throw new ApiError(400, 'invalid', '켜 둔 분류가 하나도 없어요. 분류를 하나 이상 켜 주세요.');
  }

  function checkPaths(repos: string[], partPaths: PartPath[], roles: RoleDef[]) {
    if (repos.length > 10) throw new ApiError(400, 'invalid', '저장소는 10개까지 적어요.');
    if (partPaths.length > 50) throw new ApiError(400, 'invalid', '파트 경로는 50줄까지 적어요.');
    for (const path of [...repos, ...partPaths.map((p) => p.path)]) {
      if (!/^\S{1,200}$/.test(path)) {
        throw new ApiError(400, 'invalid', `경로(${path || '빈 값'})는 띄어쓰기 없이 200자까지 적어 주세요. 예: github.com/team/game, web/`);
      }
    }
    if (new Set(repos).size !== repos.length) throw new ApiError(400, 'invalid', '같은 저장소가 두 번 있어요. 하나를 지워 주세요.');
    if (new Set(partPaths.map((p) => p.path)).size !== partPaths.length) {
      throw new ApiError(400, 'invalid', '같은 파트 경로가 두 번 있어요. 하나를 지워 주세요.');
    }
    for (const row of partPaths) {
      if (!roles.some((r) => r.key === row.role && r.active)) {
        throw new ApiError(400, 'invalid', `파트 경로 ${row.path}의 파트(${row.role || '빈 값'})가 이 프로젝트에 없거나 꺼져 있어요. 켜 둔 파트를 골라 주세요.`);
      }
    }
  }

  function heldInvite(): { project: StoredProject; invite: StoredInvite } {
    needSignIn();
    const project = held && projects.find((x) => x.key === held!.project);
    const invite = held && project?.invites.find((i) => i.id === held!.inviteId);
    if (!project || !invite) throw new ApiError(404, 'not_found', '받아 둔 초대가 없어요. 받은 초대 링크를 다시 열어 주세요.');
    if (invite.status !== 'open' || invite.expiresAt <= Date.now()) {
      throw new ApiError(409, 'invite_closed', '이 초대는 이미 쓰였거나, 취소됐거나, 기한이 지났어요. 주인에게 다시 초대해 달라고 해 주세요.');
    }
    return { project, invite };
  }

  function pendingLogin(id: string): StoredLoginRequest {
    needSignIn();
    const request = loginRequests.find((r) => r.id === id);
    if (!request || request.expiresAt <= Date.now()) {
      throw new ApiError(404, 'not_found', '로그인 요청을 찾지 못했어요. 10분이 지났거나 이미 처리했어요. 에이전트에서 다시 로그인해 주세요.');
    }
    return request;
  }

  function loginSeat(request: StoredLoginRequest): { project: StoredProject; seat: Person } {
    const project = projects.find((x) => x.key === request.project);
    const seat = project && seatOf(project);
    if (!project || !seat) {
      throw new ApiError(
        403,
        'not_member',
        `프로젝트 '${request.project}'에 자리가 없어서 에이전트를 붙일 수 없어요. 프로젝트 주인에게 초대를 받거나, 에이전트의 MCP 주소를 확인해 주세요.`,
      );
    }
    return { project, seat };
  }

  function startKey(project: string, service: HostedService): string {
    return `${me().email}/${project}/${service}`;
  }

  function needsStart(request: StoredLoginRequest): boolean {
    const service = hostedServiceOf(request.redirectUri);
    if (service === null) return false;
    const startedAt = hostedStarts.get(startKey(request.project, service));
    return startedAt === undefined || startedAt > request.expiresAt - 10 * MIN || startedAt + 10 * MIN <= Date.now();
  }

  function liveLogins(key: string, now = Date.now()): StoredLogin[] {
    return logins.filter((l) => l.project === key && !l.revoked && l.endsAt > now);
  }

  function withParams(redirectUri: string, params: Record<string, string>): string {
    const url = new URL(redirectUri);
    for (const [name, value] of Object.entries(params)) url.searchParams.set(name, value);
    return url.toString();
  }

  return {
    controls,
    missing,

    async account() {
      await wait();
      if (!signedIn) return null;
      return account();
    },

    signInUrl: (next) => `${href('/login')}?next=${encodeURIComponent(next)}`,

    async loginRefusal() {
      await wait();
      return null;
    },

    async fakeSignIn() {
      await wait();
      signedIn = true;
      return account();
    },

    async signOut() {
      await wait();
      signedIn = false;
      if (scenario === 'stranger') googleUser = jung;
    },

    async leave() {
      await wait();
      needSignIn();
      const owned = projects.filter((x) => !x.closed && seatOf(x)?.role === 'owner');
      if (owned.length > 0) {
        throw new ApiError(
          409,
          'owner_of_projects',
          `주인인 프로젝트(${owned.map((x) => x.key).join(', ')})가 있어서 탈퇴할 수 없어요. 먼저 다른 사람에게 주인을 넘기거나 프로젝트를 닫아 주세요.`,
        );
      }
      for (const project of projects) {
        const seat = seatOf(project);
        if (!seat) continue;
        project.people = project.people.filter((p) => p.id !== seat.id);
        for (const token of tokens) if (token.project === project.key && token.personId === seat.id) token.revoked = true;
        for (const login of logins) if (login.project === project.key && login.personId === seat.id) login.revoked = true;
      }
      spaces.delete(me().email);
      signedIn = false;
    },

    async templates() {
      await wait();
      needSignIn();
      return clone(TEMPLATES);
    },

    async checkKey(key: string) {
      await wait();
      needSignIn();
      const problem = keyProblem(key);
      return problem === null ? { ok: true as const } : { ok: false as const, message: problem };
    },

    async createProject(input: ProjectInput) {
      await wait();
      needSignIn();
      if (input.copyFrom !== null) gap('copyFrom');
      const problem = keyProblem(input.key);
      if (problem) throw new ApiError(problem.startsWith('이미') ? 409 : 400, problem.startsWith('이미') ? 'key_taken' : 'invalid', problem);
      const label = input.label.trim();
      if (label === '' || label.length > 200) throw new ApiError(400, 'invalid', '프로젝트 이름은 1~200자예요.');
      const space = ensureSpace(me())[0];
      if (input.spaceId !== space.id) throw new ApiError(403, 'not_your_space', '내 공간에만 프로젝트를 만들어요. 공간을 다시 골라 주세요.');
      const copied = input.copyFrom ? projects.find((x) => x.key === input.copyFrom && seatOf(x)) : null;
      if (input.copyFrom && !copied) throw new ApiError(400, 'invalid', '복사할 프로젝트를 찾지 못했어요. 다시 골라 주세요.');
      const template = copied ?? TEMPLATES.find((t) => t.id === input.templateId);
      if (!template) throw new ApiError(400, 'invalid', '없는 기본 틀이에요. 지금은 기본 틀(_template) 하나뿐이에요.');
      const now = Date.now();
      const project: StoredProject = {
        key: input.key,
        label,
        spaceId: space.id,
        closed: false,
        roles: clone(template.roles),
        kinds: clone(template.kinds),
        createdAt: now,
        updatedAt: now,
        people: [{ id: nextId++, name: me().name, email: me().email, role: 'owner', status: 'active', tokens: [], since: now }],
        invites: [],
      };
      projects.push(project);
      note(project, copied ? `프로젝트를 만들었어요. 파트와 분류는 ${copied.label}에서 복사했어요` : '프로젝트를 만들었어요. 파트와 분류는 기본 틀로 시작했어요');
      return summary(project);
    },

    async project(key: string) {
      await wait();
      return detail(find(key));
    },

    async overview(key: string): Promise<Overview> {
      await wait();
      const project = find(key);
      const people = project.people.length;
      const invited = openInvites(project).length;
      const since = Date.now() - RECENT;
      const live = tokens.filter((t) => t.project === key && !t.revoked && t.lastUsedAt !== null);
      const connectedTokens = live.length + liveLogins(key).filter((l) => l.lastUsedAt !== null).length;
      const computers = live.filter((t) => (t.lastUsedAt ?? 0) >= since).length;
      const agentWork = workOf(project);
      const reviews = agentWork.reviews();
      const claims = agentWork.claims();
      const logs = agentWork.logs({ limit: 4 });
      const allLogs = agentWork.logs({ limit: 100 });
      return {
        waiting: {
          count: reviews.waiting.count,
          oldestCreatedAt: reviews.waiting.oldestCreatedAt,
          items: reviews.items.slice(0, 5).map(({ id, kind: k, title, createdAt }) => ({ id, kind: k, title, createdAt })),
        },
        claims: claims.map(({ id, owner, role: r, tool, areas, expiresAt }) => {
          const task = tasks.find((t) => t.project === key && t.claimIds.includes(id));
          return { id, owner, role: r, tool, areas, expiresAt, taskId: task?.id ?? null, taskTitle: task?.title ?? null };
        }),
        recent: logs.items.map(({ id, author, agentRole, tool, summary: s, createdAt }) => ({
          id,
          author,
          agentRole,
          tool,
          summary: s,
          createdAt,
        })),
        agents: agentsSince(claims, allLogs.items, since),
        computers,
        connectedTokens,
        people,
        invited,
        activity: activityOf(allLogs.items.map((x) => x.createdAt)),
        myTasks: myTaskCount(project),
      };
    },

    async issueAgentToken(key: string, label: string) {
      await wait();
      const project = find(key);
      const trimmed = label.trim();
      if (trimmed === '' || trimmed.length > AGENT_LABEL_MAX) {
        throw new ApiError(400, 'invalid', `이름표는 1~${AGENT_LABEL_MAX}자예요. 어느 컴퓨터의 토큰인지 적어 주세요. 예: 집 노트북`);
      }
      const person = seatOf(project)!;
      const live = tokens.filter((t) => t.project === key && t.personId === person.id && !t.revoked).length;
      if (live >= AGENT_TOKENS_MAX) {
        throw new ApiError(
          409,
          'too_many_tokens',
          `이 프로젝트에서 살아 있는 에이전트용 토큰이 이미 ${AGENT_TOKENS_MAX}개예요. 안 쓰는 토큰을 폐기한 뒤 다시 발급해 주세요.`,
        );
      }
      const id = nextId++;
      tokens.push({ id, project: key, personId: person.id, label: trimmed, createdAt: Date.now(), lastUsedAt: null, checks: 0, revoked: false });
      const random = Array.from(crypto.getRandomValues(new Uint8Array(12)), (b) => b.toString(16).padStart(2, '0')).join('');
      return { id, label: trimmed, token: `garlic_fake_${random}` };
    },

    async connection(key: string, tokenId: number): Promise<Connection> {
      await wait();
      const project = find(key);
      const token = tokens.find((t) => t.id === tokenId && t.project === key);
      if (!token) throw new ApiError(404, 'not_found', '이 프로젝트에 없는 토큰이에요.');
      // 서버(AgentTokenService.connection)처럼 폐기한 토큰은 409 revoked다.
      if (token.revoked) throw new ApiError(409, 'revoked', '폐기한 토큰이에요. 새 토큰을 발급해 연결해 주세요.');
      token.checks += 1;
      if (token.checks >= 2 && token.lastUsedAt === null) token.lastUsedAt = Date.now();
      if (token.lastUsedAt !== null) workOf(project).addExamples(Date.now());
      return token.lastUsedAt === null
        ? { state: 'waiting', lastCallAt: null, tool: null }
        : { state: 'connected', lastCallAt: token.lastUsedAt, tool: null };
    },

    async revokeAgentToken(key: string, tokenId: number) {
      await wait();
      const project = find(key);
      const token = tokens.find((t) => t.id === tokenId && t.project === key);
      if (!token) throw new ApiError(404, 'not_found', '이 프로젝트에 없는 토큰이에요.');
      if (token.personId !== seatOf(project)?.id && myRole(project) !== 'owner') {
        throw new ApiError(403, 'not_yours', '내 토큰이나 주인만 다뤄요. 토큰을 만든 사람에게 말해 주세요.');
      }
      if (token.revoked) throw new ApiError(409, 'revoked_already', '이미 폐기한 토큰이에요. 목록을 다시 불러와 주세요.');
      token.revoked = true;
    },

    async people(key: string) {
      await wait();
      return peopleOf(find(key));
    },

    async invite(key: string, email: string, inviteRole): Promise<Invited> {
      await wait();
      const project = find(key);
      ownerOnly(project);
      const trimmed = email.trim().toLowerCase();
      if (!/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(trimmed) || trimmed.length > 320) {
        throw new ApiError(400, 'invalid', '메일 모양이 틀렸어요. 초대할 사람의 구글 계정 메일을 적어 주세요.');
      }
      if (project.people.some((p) => p.email === trimmed)) {
        throw new ApiError(409, 'already_in', '이미 이 프로젝트에 들어와 있는 메일이에요. 자리를 바꾸려면 팀원 목록에서 바꿔 주세요.');
      }
      if (openInvites(project).some((i) => i.email === trimmed)) {
        throw new ApiError(409, 'invited_already', '이 메일에는 이미 열려 있는 초대가 있어요. 다시 보내려면 그 초대를 취소한 뒤 초대해 주세요.');
      }
      const now = Date.now();
      const invite: StoredInvite = {
        id: nextInviteId++,
        email: trimmed,
        role: inviteRole,
        invitedBy: me().name,
        createdAt: now,
        expiresAt: now + 7 * DAY,
        status: 'open',
      };
      project.invites.push(invite);
      const inviteUrl = `${window.location.origin}${href('/invite')}?mock=invited`;
      return { person: invitedPerson(invite), inviteUrl, expiresAt: invite.expiresAt };
    },

    async cancelInvite(key: string, inviteId: number) {
      await wait();
      const project = find(key);
      ownerOnly(project);
      const invite = project.invites.find((i) => i.id === inviteId);
      if (!invite) throw new ApiError(404, 'not_found', '이 프로젝트에 없는 초대예요.');
      if (invite.status !== 'open') throw new ApiError(409, 'invite_closed', '이미 끝난 초대예요. 목록을 다시 불러와 주세요.');
      invite.status = 'canceled';
    },

    async changeRole(key: string, personId: number, nextRole) {
      await wait();
      const project = find(key);
      ownerOnly(project);
      const person = project.people.find((p) => p.id === personId);
      if (!person) throw new ApiError(404, 'not_found', '이 프로젝트에 없는 사람이에요.');
      if (person.role === 'owner') {
        throw new ApiError(409, 'owner_fixed', '주인의 자리는 여기서 바꾸지 못해요. 다른 사람에게 주인을 넘기면 승인자가 돼요.');
      }
      person.role = nextRole;
      return { ...clone(person), tokens: [] };
    },

    async removePerson(key: string, personId: number) {
      await wait();
      const project = find(key);
      ownerOnly(project);
      const person = project.people.find((p) => p.id === personId);
      if (!person) throw new ApiError(404, 'not_found', '이 프로젝트에 없는 사람이에요. 목록을 다시 불러 주세요.');
      if (person.role === 'owner') {
        throw new ApiError(409, 'owner_fixed', '주인은 내보낼 수 없어요. 먼저 다른 사람에게 주인을 넘겨 주세요.');
      }
      project.people = project.people.filter((p) => p.id !== personId);
      for (const token of tokens) {
        if (token.project === key && token.personId === personId) token.revoked = true;
      }
    },

    async transferOwner(key: string, personId: number, typedKey: string) {
      await wait();
      if (typedKey.trim() !== key) {
        throw new ApiError(400, 'invalid', `프로젝트 키를 그대로 적어야 넘겨요. 확인 칸에 '${key}'를 적어 주세요.`);
      }
      const project = find(key);
      ownerOnly(project);
      const target = project.people.find((p) => p.id === personId);
      if (!target) throw new ApiError(404, 'not_found', '이 프로젝트에 없는 사람이에요. 먼저 초대해 들어오게 해 주세요.');
      const mine = seatOf(project)!;
      if (target.id === mine.id) throw new ApiError(400, 'invalid', '이미 주인이에요. 다른 사람을 골라 주세요.');
      mine.role = 'approver';
      target.role = 'owner';
      return summary(project);
    },

    async invitation(): Promise<Invitation> {
      await wait();
      const { project, invite } = heldInvite();
      const forMe = invite.email === me().email;
      return {
        project: project.key,
        projectLabel: project.label,
        role: invite.role,
        invitedBy: invite.invitedBy,
        email: forMe ? invite.email : mask(invite.email),
        forMe,
        expiresAt: invite.expiresAt,
      };
    },

    async acceptInvite() {
      await wait();
      const { project, invite } = heldInvite();
      if (invite.email !== me().email) {
        throw new ApiError(
          403,
          'other_email',
          `이 초대는 다른 메일(${mask(invite.email)})로 왔어요. 로그아웃한 뒤 그 메일의 구글 계정으로 로그인해 링크를 다시 열어 주세요.`,
        );
      }
      invite.status = 'accepted';
      held = null;
      project.people.push({ id: nextId++, name: me().name, email: me().email, role: invite.role, status: 'active', tokens: [], since: Date.now() });
      return summary(project);
    },

    async reviews(key: string) {
      await wait();
      return workOf(find(key)).reviews();
    },

    async items(key: string, query) {
      await wait();
      return workOf(find(key)).items(query);
    },

    async settingVersions(key: string) {
      await wait();
      find(key);
      if (options.settingVersionsFail) {
        throw new ApiError(500, 'server_error', '서버에서 문제가 생겼어요. 서버 로그를 확인해 주세요.');
      }
      return { items: options.settingVersions ?? [] };
    },

    async item(key: string, id: number) {
      await wait();
      return workOf(find(key)).item(id);
    },

    async approveItem(key: string, id: number, updatedAt: number, setting?: SettingUse) {
      await wait();
      const project = find(key);
      approverOnly(project);
      const store = choicesOf(project);
      const replaces = workOf(project).item(id).replaces?.id ?? null;
      workOf(project).approve(nameIn(project), id, updatedAt);
      if (workOf(project).item(id).kind !== 'setting') return;
      const old = replaces === null ? undefined : store.options.get(replaces);
      if (setting) applyUse(store, id, setting);
      else if (old) store.options.set(id, { ...old, itemId: id });
      if (store.options.get(id)?.mode === 'optional' && old?.mode === 'optional') {
        for (const pick of store.picks.filter((x) => x.itemId === replaces && x.picked)) setPick(store, id, pick.person, true);
      }
      const group = store.options.get(id)?.groupId;
      if (group) keepOne(store, group);
    },

    async settingChoices(key: string) {
      await wait();
      return choicesView(find(key));
    },

    async pickSetting(key: string, itemId: number, picked: boolean) {
      await wait();
      const project = find(key);
      const store = choicesOf(project);
      if (!liveOptional(project, store, itemId)) {
        throw new ApiError(409, 'required', '필수 세팅이라 모두가 써요. 고르거나 풀 수 없어요.');
      }
      const person = nameIn(project);
      const group = store.groups.find((g) => g.id === store.options.get(itemId)?.groupId);
      if (picked && group?.pick === 'one') {
        for (const other of store.picks) {
          if (other.person === person && other.itemId !== itemId && store.options.get(other.itemId)?.groupId === group.id) {
            other.picked = false;
          }
        }
      }
      setPick(store, itemId, person, picked);
      return choicesView(project);
    },

    async setSettingUse(key: string, itemId: number, use: SettingUse) {
      await wait();
      const project = find(key);
      approverOnly(project);
      applyUse(choicesOf(project), itemId, use);
      return choicesView(project);
    },

    async createSettingGroup(key: string, label: string, pick: GroupPick) {
      await wait();
      const project = find(key);
      approverOnly(project);
      const store = choicesOf(project);
      store.groups.push({ id: store.nextGroup++, label: groupLabel(store, label), pick });
      return choicesView(project);
    },

    async updateSettingGroup(key: string, groupId: number, label: string, pick: GroupPick) {
      await wait();
      const project = find(key);
      approverOnly(project);
      const store = choicesOf(project);
      const group = store.groups.find((g) => g.id === groupId);
      if (!group) throw new ApiError(404, 'not_found', `이 프로젝트에 없는 묶음이에요(#${groupId}).`);
      Object.assign(group, { label: groupLabel(store, label, groupId), pick });
      keepOne(store, groupId);
      return choicesView(project);
    },

    async rejectItem(key: string, id: number, updatedAt: number) {
      await wait();
      const project = find(key);
      approverOnly(project);
      workOf(project).reject(nameIn(project), id, updatedAt);
    },

    async editItem(key: string, id: number, edit) {
      await wait();
      const project = find(key);
      approverOnly(project);
      workOf(project).edit(nameIn(project), id, edit);
    },

    async claims(key: string) {
      await wait();
      return { items: workOf(find(key)).claims() };
    },

    async releaseClaim(key: string, claimId: number) {
      await wait();
      const project = find(key);
      approverOnly(project);
      workOf(project).release(claimId);
    },

    async logs(key: string, query) {
      await wait();
      return workOf(find(key)).logs(query);
    },

    async agentLoginRequest(id: string): Promise<AgentLoginRequest> {
      await wait();
      const request = pendingLogin(id);
      const { project, seat } = loginSeat(request);
      return {
        clientName: request.clientName,
        redirectHost: new URL(request.redirectUri).hostname,
        redirectUri: request.redirectUri,
        project: project.key,
        projectLabel: project.label,
        scope: request.scope,
        name: seat.name,
        role: seat.role,
        logins: liveLogins(project.key).filter((l) => l.personId === seat.id).length,
        loginLimit: LOGIN_LIMIT,
        expiresAt: request.expiresAt,
        hostedService: hostedServiceOf(request.redirectUri),
        needsStart: needsStart(request),
      };
    },

    async approveAgentLogin(id: string) {
      await wait();
      const request = pendingLogin(id);
      const { project, seat } = loginSeat(request);
      const service = hostedServiceOf(request.redirectUri);
      if (service && needsStart(request)) {
        const label = HOSTED_LABEL[service];
        throw new ApiError(
          403,
          'hosted_not_started',
          `${label} 연결은 에이전트 연결 화면에서 '${label} 연결 시작'을 누른 뒤 10분 안에 ${label}에서 시작한 로그인만 붙일 수 있어요. 직접 시작했다면 이 화면은 거절하고, '${label} 연결 시작'을 누른 다음 ${HOSTED_PLACE[service]}에서 다시 연결해 주세요. 받은 링크를 다시 열지 마세요.`,
        );
      }
      if (liveLogins(project.key).filter((l) => l.personId === seat.id).length >= LOGIN_LIMIT) {
        throw new ApiError(
          409,
          'too_many_logins',
          `이 프로젝트에 붙인 에이전트가 ${LOGIN_LIMIT}개라 더 붙이지 못해요. 에이전트 연결 화면에서 안 쓰는 연결을 끊고 다시 해 주세요.`,
        );
      }
      loginRequests.splice(loginRequests.indexOf(request), 1);
      if (service) hostedStarts.delete(startKey(project.key, service));
      const now = Date.now();
      logins.push({
        id: nextId++,
        project: project.key,
        personId: seat.id,
        clientName: request.clientName,
        scope: request.scope,
        createdAt: now,
        lastUsedAt: null,
        endsAt: loginEndsAt(now, null),
        revoked: false,
      });
      return { redirectTo: withParams(request.redirectUri, { code: 'fake-code', state: request.state, iss: window.location.origin }) };
    },

    async denyAgentLogin(id: string) {
      await wait();
      const request = pendingLogin(id);
      loginRequests.splice(loginRequests.indexOf(request), 1);
      return {
        redirectTo: withParams(request.redirectUri, {
          error: 'access_denied',
          error_description: '사람이 붙이기를 거절했다.',
          state: request.state,
          iss: window.location.origin,
        }),
      };
    },

    async agentLogins(key: string): Promise<AgentLogin[]> {
      await wait();
      const project = find(key);
      const mine = seatOf(project)!;
      const owner = myRole(project) === 'owner';
      return liveLogins(key)
        .filter((l) => owner || l.personId === mine.id)
        .map(({ project: _project, personId, revoked: _revoked, ...rest }) => ({
          ...rest,
          person: project.people.find((p) => p.id === personId)?.name ?? '(나간 사람)',
          mine: personId === mine.id,
        }));
    },

    async revokeAgentLogin(key: string, id: number) {
      await wait();
      const project = find(key);
      const login = liveLogins(key).find((l) => l.id === id);
      if (!login) throw new ApiError(404, 'not_found', '연결을 찾지 못했어요. 이미 끊었을 수 있어요. 목록을 새로 고쳐 주세요.');
      if (login.personId !== seatOf(project)?.id && myRole(project) !== 'owner') {
        throw new ApiError(403, 'not_yours', '남의 연결은 프로젝트 주인만 끊어요. 주인에게 부탁해 주세요.');
      }
      login.revoked = true;
    },

    async startHostedLogin(key: string, service: HostedService) {
      await wait();
      find(key);
      const now = Date.now();
      hostedStarts.set(startKey(key, service), now);
      return { service, expiresAt: now + 10 * MIN };
    },

    async tasks(key: string, filter?: TaskFilter) {
      await wait();
      const project = find(key);
      const seat = seatOf(project);
      const wanted = filter && filter.status.length > 0 ? filter.status : ['open', 'taken'];
      const names = filter?.assignees ?? [];
      const anyone = names.length === 0 && !filter?.unassigned;
      const chosen = tasks
        .filter((t) => t.project === key && wanted.includes(t.status))
        .filter((t) => anyone || (t.assignee === null ? Boolean(filter?.unassigned) : names.includes(t.assignee)))
        .sort(byDue);
      return {
        me: seat?.name ?? me().name,
        canManage: myRole(project) !== 'member',
        people: [
          ...new Set([
            ...project.people.filter((p) => p.status === 'active').map((p) => p.name),
            ...tasks.filter((t) => t.project === key && t.status === 'taken' && t.assignee !== null).map((t) => t.assignee as string),
          ]),
        ],
        total: chosen.length,
        tasks: chosen.slice(0, 100).map(taskView),
      };
    },

    async createTask(key: string, input) {
      await wait();
      const project = find(key);
      const title = input.title.trim();
      const body = input.body.trim();
      if (title === '' || [...title].length > 120) {
        throw new ApiError(400, 'invalid', '제목은 1~120자예요. 무엇을 할지 한 줄로 적어 주세요.');
      }
      if ([...body].length > 4000) throw new ApiError(400, 'invalid', '설명은 4000자까지예요. 길면 문서에 적고 위치만 남겨 주세요.');
      if (input.role !== null && !project.roles.some((r) => r.key === input.role && r.active)) {
        throw new ApiError(400, 'invalid', `이 프로젝트에 없거나 꺼 둔 파트예요(${input.role}). 파트를 다시 골라 주세요.`);
      }
      checkDates(input);
      if (/garlic_[a-z]_|password\s*=/i.test(`${title}\n${body}`)) {
        throw new ApiError(400, 'secret', '비밀 값처럼 보이는 것이 있어요. 토큰과 비밀번호는 적지 말고 지운 뒤 다시 해 주세요.');
      }
      const now = Date.now();
      const task: StoredTask = {
        id: nextTaskId++,
        project: key,
        title,
        body,
        role: input.role,
        startOn: input.startOn,
        dueOn: input.dueOn,
        status: 'open',
        assignee: null,
        takenAt: null,
        takenTool: null,
        createdBy: seatOf(project)?.name ?? me().name,
        createdVia: 'human',
        createdTool: null,
        createdAt: now,
        updatedAt: now,
        closedBy: null,
        closedAt: null,
        claimIds: [],
        logs: [],
      };
      tasks.push(task);
      return taskView(task);
    },

    async takeTask(key: string, id: number, updatedAt: number) {
      await wait();
      const project = find(key);
      const name = seatOf(project)?.name ?? me().name;
      const task = changingTask(project, id);
      if (task.status === 'taken') {
        const who = task.assignee === name ? '이미 내가 맡은 일이에요.' : `이미 다른 사람이 맡은 일이에요(담당 ${task.assignee}).`;
        throw new ApiError(409, 'taken', `${who} 넘겨받으려면 담당자에게 내려놓아 달라고 하거나 주인, 승인자에게 담당을 풀어 달라고 해 주세요.`);
      }
      sameRead(task, updatedAt);
      task.status = 'taken';
      task.assignee = name;
      task.takenAt = touched(task);
      return taskView(task);
    },

    async releaseTask(key: string, id: number, updatedAt: number) {
      await wait();
      const project = find(key);
      const name = seatOf(project)?.name ?? me().name;
      const task = changingTask(project, id);
      if (task.status !== 'taken') throw new ApiError(409, 'not_taken', '아무도 맡지 않은 일이에요. 목록을 다시 불러와 주세요.');
      if (task.assignee !== name && myRole(project) === 'member') {
        throw new ApiError(403, 'not_yours', `남이 맡은 일은 담당자나 주인, 승인자만 내려놓아요. 담당자(${task.assignee})에게 말해 주세요.`);
      }
      sameRead(task, updatedAt);
      task.status = 'open';
      task.assignee = null;
      task.takenAt = null;
      task.takenTool = null;
      touched(task);
      return taskView(task);
    },

    async finishTask(key: string, id: number, updatedAt: number) {
      return closeTask(key, id, updatedAt, 'done');
    },

    async dropTask(key: string, id: number, updatedAt: number) {
      return closeTask(key, id, updatedAt, 'dropped');
    },

    async changeTaskDates(key: string, id: number, dates: TaskDates, updatedAt: number) {
      await wait();
      const project = find(key);
      checkDates(dates);
      const task = changingTask(project, id);
      mineOrManager(project, task, '날짜 고치기');
      sameRead(task, updatedAt);
      task.startOn = dates.startOn;
      task.dueOn = dates.dueOn;
      touched(task);
      return taskView(task);
    },

    async saveProject(key: string, edit: ProjectEdit) {
      await wait();
      const project = find(key);
      ownerOnly(project);
      if (edit.updatedAt !== project.updatedAt) {
        throw new ApiError(409, 'changed', '그 사이에 다른 사람이 설정을 바꿨어요. 다시 불러와서 고쳐 주세요.');
      }
      const label = edit.label.trim();
      if (label === '' || label.length > 200) {
        throw new ApiError(400, 'invalid', '프로젝트 이름이 비었거나 200자를 넘어요. 이름을 1~200자로 적어 주세요.');
      }
      checkList(edit.roles, edit.kinds);
      for (const old of project.roles) {
        if (!edit.roles.some((r) => r.key === old.key)) throw new ApiError(400, 'invalid', `파트 ${old.key}를 지울 수 없어요. 끄기만 해요.`);
      }
      for (const old of project.kinds) {
        if (!edit.kinds.some((k) => k.key === old.key)) throw new ApiError(400, 'invalid', `분류 ${old.key}를 지울 수 없어요. 끄기만 해요.`);
      }
      const repos = edit.repos === undefined ? project.repos ?? [] : edit.repos.map((r) => r.trim());
      const partPaths = edit.partPaths === undefined ? project.partPaths ?? [] : edit.partPaths.map((p) => ({ path: p.path.trim(), role: p.role }));
      checkPaths(repos, partPaths, edit.roles);
      const changes: string[] = [];
      if (project.label !== label) changes.push(`이름을 "${label}"(으)로 바꿨어요`);
      if (JSON.stringify(project.repos ?? []) !== JSON.stringify(repos) || JSON.stringify(project.partPaths ?? []) !== JSON.stringify(partPaths)) {
        changes.push('저장소와 파트 경로를 바꿨어요');
      }
      if (JSON.stringify(project.roles) !== JSON.stringify(edit.roles)) changes.push('파트를 바꿨어요');
      if (JSON.stringify(project.kinds) !== JSON.stringify(edit.kinds)) changes.push('분류를 바꿨어요');
      if (changes.length) note(project, changes.join(', '));
      project.label = label;
      project.roles = clone(edit.roles);
      project.kinds = clone(edit.kinds);
      project.repos = repos;
      project.partPaths = partPaths;
      project.updatedAt = Math.max(Date.now(), project.updatedAt + 1);
      return detail(project);
    },

    async addItem(key: string, input: NewItem) {
      await wait();
      return workOf(find(key)).add(me().name, input);
    },

    async retireItem(key: string, id: number, updatedAt: number) {
      await wait();
      const project = find(key);
      workOf(project).retire(me().name, id, updatedAt, myRole(project) !== 'member');
    },

    async setGuard(key: string, id: number, guard: Guard | null, updatedAt: number) {
      await wait();
      const project = find(key);
      return workOf(project).setGuard(me().name, id, guard, updatedAt, myRole(project) !== 'member');
    },

    async slippedRules(key: string) {
      await wait();
      return workOf(find(key)).slipped();
    },

    async unusedRules(key: string) {
      await wait();
      return workOf(find(key)).unused();
    },

    async projectHistory(key: string) {
      await wait();
      const project = find(key);
      return clone(project.history ?? []);
    },

    async weekly(key: string): Promise<Weekly> {
      await wait();
      gap('weekly');
      const agentWork = workOf(find(key));
      const weekAgo = Date.now() - 7 * DAY;
      const valid = agentWork.items({ status: 'valid', limit: 100 });
      const retired = agentWork.items({ status: 'retired', limit: 100 });
      const logs = agentWork.logs({ limit: 100 });
      const recentLogs = logs.items.filter((x) => x.createdAt >= weekAgo);
      const rule = valid.items.find((x) => x.kind === 'rule');
      return {
        approved: valid.items.filter((x) => x.approvedBy && x.updatedAt >= weekAgo).length,
        rejected: retired.items.filter((x) => x.updatedAt >= weekAgo && x.replacedBy === null).length,
        logs: recentLogs.length,
        handoffs: recentLogs.filter((x) => x.nextRole).length,
        stale: valid.items
          .filter((x) => x.updatedAt < Date.now() - 21 * DAY)
          .sort((a, b) => a.updatedAt - b.updatedAt)
          .slice(0, 3)
          .map(({ id, title, updatedAt }) => ({ id, title, updatedAt })),
        drift:
          rule && recentLogs[0]
            ? [{ itemId: rule.id, itemTitle: rule.title, logSummary: recentLogs[0].summary, note: '예시예요. 어긋남 검사는 아직 후보 기능이에요' }]
            : [],
      };
    },

    async githubWebhook(key: string) {
      await wait();
      const project = find(key);
      ownerOnly(project);
      return { url: `${location.origin}/hooks/github/${key}`, secret: project.webhookSecret ?? null };
    },

    async renewGithubWebhook(key: string) {
      await wait();
      const project = find(key);
      ownerOnly(project);
      project.webhookSecret = Array.from({ length: 64 }, () => '0123456789abcdef'[Math.floor(Math.random() * 16)]).join('');
      note(project, 'GitHub 웹훅 비밀값 새로 만듦');
      project.updatedAt = Math.max(Date.now(), project.updatedAt + 1);
      return { url: `${location.origin}/hooks/github/${key}`, secret: project.webhookSecret };
    },

    async offGithubWebhook(key: string) {
      await wait();
      const project = find(key);
      ownerOnly(project);
      project.webhookSecret = null;
      note(project, 'GitHub 웹훅 끔');
      project.updatedAt = Math.max(Date.now(), project.updatedAt + 1);
      return { url: `${location.origin}/hooks/github/${key}`, secret: null };
    },

    async closeProject(key: string, typedKey: string) {
      await wait();
      const project = find(key);
      ownerOnly(project);
      if (typedKey.trim() !== key) {
        throw new ApiError(400, 'invalid', `프로젝트 키를 그대로 적어야 닫을 수 있어요. 확인 칸에 '${key}'를 적어 주세요.`);
      }
      note(project, '프로젝트 닫음');
      project.closed = true;
      project.updatedAt = Math.max(Date.now(), project.updatedAt + 1);
    },

    async reopenProject(key: string) {
      await wait();
      needSignIn();
      const project = projects.find((x) => x.key === key && seatOf(x)?.role === 'owner');
      if (!project) {
        throw new ApiError(404, 'not_found', '없는 프로젝트이거나 들어갈 수 없는 프로젝트예요. 주소의 키를 확인하거나 주인에게 초대를 받아 주세요.');
      }
      if (!project.closed) throw new ApiError(409, 'not_closed', '닫히지 않은 프로젝트예요. 프로젝트 목록을 다시 불러 주세요.');
      note(project, '프로젝트 되살림');
      project.closed = false;
      project.updatedAt = Math.max(Date.now(), project.updatedAt + 1);
      return summary(project);
    },
  };
}

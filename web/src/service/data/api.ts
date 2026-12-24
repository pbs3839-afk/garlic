export class ApiError extends Error {
  readonly status: number;
  readonly code: string;

  constructor(status: number, code: string, message: string) {
    super(message);
    this.name = 'ApiError';
    this.status = status;
    this.code = code;
  }
}

export function messageOf(error: unknown): string {
  return error instanceof ApiError
    ? error.message
    : '알 수 없는 문제로 멈췄어요. 새로 고치고 다시 들어가 주세요.';
}

export type SpaceKind = 'personal' | 'team';

export type ProjectRole = 'owner' | 'approver' | 'member';

export interface Me {
  name: string;
  email: string;
}

export interface Space {
  id: string;
  kind: SpaceKind;
  name: string;
}

export interface ProjectSummary {
  key: string;
  label: string;
  spaceId: string | null;
  myRole: ProjectRole;
  closed: boolean;
  /** 가짜 구현만 채운다. 서버의 ProjectSummaryResponse에는 없어서 화면은 쓰지 않는다. */
  waiting?: number;
}

export interface LoginRefusal {
  error: string;
  message: string;
}

export interface Account {
  me: Me;
  spaces: Space[];
  projects: ProjectSummary[];
  csrf: string;
}

export interface Labeled {
  key: string;
  label: string;
}

export interface RoleDef extends Labeled {
  forAll: boolean;
  active: boolean;
  /** 이 파트의 에이전트가 GitHub에서 스킬을 찾아 추천하는지. 기본은 꺼짐이에요. */
  suggestSkills: boolean;
}

export interface KindDef extends Labeled {
  needsApproval: boolean;
  needsReason: boolean;
  active: boolean;
}

export interface Template {
  id: string;
  label: string;
  about: string;
  roles: RoleDef[];
  kinds: KindDef[];
}

export interface PartPath {
  path: string;
  role: string;
}

export interface ProjectDetail extends ProjectSummary {
  roles: RoleDef[];
  kinds: KindDef[];
  createdAt: number;
  updatedAt: number;
  repos: string[];
  partPaths: PartPath[];
}

export interface WaitingItem {
  id: number;
  kind: string;
  title: string;
  createdAt: number;
}

export interface ActiveClaim {
  id: number;
  owner: string;
  role: string;
  tool: string | null;
  areas: string[];
  expiresAt: number;
  taskId: number | null;
  taskTitle: string | null;
}

export interface RecentLog {
  id: number;
  author: string;
  agentRole: string;
  tool: string | null;
  summary: string;
  createdAt: number;
}

export interface Overview {
  waiting: { count: number; oldestCreatedAt: number | null; items: WaitingItem[] };
  claims: ActiveClaim[];
  recent: RecentLog[];
  agents: number;
  computers: number;
  connectedTokens: number;
  people: number;
  invited: number;
  activity: { day: number; count: number }[];
  myTasks: number;
}

export interface AgentToken {
  id: number;
  label: string;
  createdAt: number;
  lastUsedAt: number | null;
}

export interface Person {
  id: number;
  name: string;
  email: string;
  role: ProjectRole;
  status: 'active' | 'invited';
  tokens: AgentToken[];
  since: number;
}

export interface IssuedAgentToken {
  id: number;
  label: string;
  token: string;
}

export function personKey(person: Person): string {
  return `${person.status}-${person.id}`;
}

export interface Invited {
  person: Person;
  inviteUrl: string;
  expiresAt: number;
}

export interface Invitation {
  project: string;
  projectLabel: string;
  role: ProjectRole;
  invitedBy: string;
  email: string;
  forMe: boolean;
  expiresAt: number;
}

export interface Connection {
  state: 'waiting' | 'connected';
  lastCallAt: number | null;
  tool: string | null;
}

export interface ProjectInput {
  spaceId: string;
  label: string;
  key: string;
  templateId: string;
  copyFrom: string | null;
}

export interface NewItem {
  kind: string;
  title: string;
  summary: string;
  body: string;
  reason: string;
  roles: string[];
}

export interface AddedItem {
  id: number;
  status: 'review' | 'valid';
}

export type TaskStatus = 'open' | 'taken' | 'done' | 'dropped';

export interface TaskClaim {
  id: number;
  owner: string;
  role: string;
  tool: string | null;
  branch: string;
  areas: string[];
  expiresAt: number;
}

export interface TaskLog {
  id: number;
  author: string;
  agentRole: string;
  tool: string | null;
  summary: string;
  createdAt: number;
}

export interface Task {
  id: number;
  title: string;
  body: string;
  role: string | null;
  startOn: string | null;
  dueOn: string | null;
  status: TaskStatus;
  assignee: string | null;
  takenAt: number | null;
  takenTool: string | null;
  createdBy: string;
  createdVia: 'human' | 'agent';
  createdTool: string | null;
  createdAt: number;
  updatedAt: number;
  closedBy: string | null;
  closedAt: number | null;
  claims: TaskClaim[];
  logs: TaskLog[];
}

export interface TaskList {
  me: string;
  canManage: boolean;
  /** 이 프로젝트에 들어와 있는 사람과, 나간 뒤에도 맡은 일이 남은 사람의 이름. 담당자 필터의 칩이 된다. */
  people: string[];
  /** 조건에 맞는 할 일의 전체 수. 서버가 100건까지만 주니 tasks보다 많을 수 있다. */
  total: number;
  tasks: Task[];
}

/** 할 일 목록을 거르는 조건. 사람을 하나도 고르지 않고 담당 없음도 끄면 모두를 보인다. 상태를 비우면 열림·맡음이다. */
export interface TaskFilter {
  status: TaskStatus[];
  assignees: string[];
  unassigned: boolean;
}

export interface TaskDates {
  startOn: string | null;
  dueOn: string | null;
}

export interface NewTask extends TaskDates {
  title: string;
  body: string;
  role: string | null;
}

export interface ProjectChange {
  at: number;
  by: string;
  what: string;
}

/** GitHub 웹훅. 주인에게만 보여요. 끈 프로젝트는 secret이 null이에요. */
export interface GithubWebhook {
  url: string;
  secret: string | null;
}

export interface Weekly {
  approved: number;
  rejected: number;
  logs: number;
  handoffs: number;
  stale: { id: number; title: string; updatedAt: number }[];
  drift: { itemId: number; itemTitle: string; logSummary: string; note: string }[];
}

export interface ProjectEdit {
  label: string;
  roles: RoleDef[];
  kinds: KindDef[];
  updatedAt: number;
  repos?: string[];
  partPaths?: PartPath[];
}

export type KeyCheck = { ok: true } | { ok: false; message: string };

export type AgentLoginScope = 'mcp' | 'claims';

export const AGENT_SCOPE_LABEL: Record<AgentLoginScope, string> = {
  mcp: 'MCP 도구',
  claims: '훅(작업 중 표시 확인)',
};

export const AGENT_SCOPE_ABOUT: Record<AgentLoginScope, string> = {
  mcp: '팀 정보를 읽고 제안하고 작업 중 표시를 걸어요',
  claims: '파일 수정 전 훅이 작업 중 표시만 확인해요',
};

export interface AgentLoginRequest {
  clientName: string;
  redirectHost: string;
  redirectUri: string;
  project: string;
  projectLabel: string;
  scope: AgentLoginScope;
  name: string;
  role: ProjectRole;
  logins: number;
  loginLimit: number;
  expiresAt: number;
  hostedService: HostedService | null;
  needsStart: boolean;
}

export type HostedService = 'claude' | 'cursor';

export const HOSTED_LABEL: Record<HostedService, string> = {
  claude: 'Claude',
  cursor: 'Cursor',
};

export const HOSTED_PLACE: Record<HostedService, string> = {
  claude: 'claude.ai 설정의 커넥터',
  cursor: 'cursor.com/agents',
};

export const HOSTED_RETURN: Record<HostedService, string> = {
  claude: 'Claude(claude.ai)',
  cursor: 'Cursor(Grok Build) 클라우드',
};

export interface HostedStart {
  service: HostedService;
  expiresAt: number;
}

export interface AgentLoginRedirect {
  redirectTo: string;
}

export interface AgentLogin {
  id: number;
  person: string;
  mine: boolean;
  clientName: string;
  scope: AgentLoginScope;
  createdAt: number;
  lastUsedAt: number | null;
  endsAt: number;
}

export type MissingFeature =
  | 'weekly'
  | 'copyFrom';

export const SERVER_MISSING: ReadonlySet<MissingFeature> = new Set<MissingFeature>([
  'weekly',
  'copyFrom',
]);

export type ItemStatus = 'valid' | 'review' | 'retired';

export interface Replaces {
  id: number;
  title: string;
  summary: string;
  status: 'valid' | 'retired';
  approvedBy: string | null;
}

export interface ReviewItem {
  id: number;
  kind: string;
  title: string;
  summary: string;
  body: string;
  reason: string | null;
  roles: string[];
  author: string;
  via: 'agent' | 'human';
  createdAt: number;
  updatedAt: number;
  replaces: Replaces | null;
  /** AI 세팅 종류의 항목인지. 서버가 kinds.is_setting으로 정해요. */
  setting: boolean;
  /** 에이전트가 GitHub에서 찾아 추천한 세팅이면 그 출처와 근거예요. */
  recommendation: Recommendation | null;
  /** 에이전트가 제안한 지키는 수단. 승인하면 그대로 믿어요. */
  guard: Guard | null;
}

/** recommend_setting으로 올라온 세팅의 출처. url은 커밋에 고정한 파일 주소예요. */
export interface Recommendation {
  role: string;
  tool: string;
  repo: string;
  path: string;
  url: string;
  commitSha: string;
  stars: number;
  pushedAt: number;
  license: string;
}

export interface Reviews {
  waiting: { count: number; oldestCreatedAt: number | null };
  items: ReviewItem[];
}

export interface ItemEdit {
  title: string;
  summary: string;
  roles: string[];
  updatedAt: number;
}

/** 규칙을 기계가 지키는 수단. 린트와 시험은 CI가 돌리고, 훅은 에이전트 도구에서만 돌아요. */
export type GuardKind = 'lint' | 'test' | 'hook';

/** 기계 검사가 없는 규칙(사람 판단)은 guard가 null이에요. check는 검사 파일 경로나 CI 잡 이름이에요. */
export interface Guard {
  kind: GuardKind;
  check: string;
}

/** 최근 30일 안에 같은 지적을 두 번 넘게 받은 지켜야 할 것. 작업 기록의 "지적받은 규칙"에서 세요. */
export interface SlippedRule {
  id: number;
  title: string;
  guard: Guard | null;
  slips: number;
}

/** 검사가 지키지 않는 글 규칙 가운데 60일 동안 작업 기록에 한 번도 적히지 않은 것. lastUsedAt이 null이면 한 번도 인용되지 않았어요. */
export interface UnusedRule {
  id: number;
  title: string;
  approvedAt: number;
  lastUsedAt: number | null;
}

export interface ItemRow {
  id: number;
  kind: string;
  status: ItemStatus;
  title: string;
  summary: string;
  roles: string[];
  author: string;
  via: 'agent' | 'human';
  approvedBy: string | null;
  createdAt: number;
  updatedAt: number;
  replaces: number | null;
  replacedBy: number | null;
  guard: Guard | null;
}

export interface SettingVersion {
  itemId: number;
  pinned: string;
  latest: string;
  notesUrl: string | null;
}

export type SettingMode = 'required' | 'optional';
export type GroupPick = 'one' | 'many';

/** 선택 세팅 묶음. one이면 하나만, many면 여러 개를 골라요. */
export interface SettingGroup {
  id: number;
  label: string;
  pick: GroupPick;
}

/** 승인된 세팅의 쓰임. options에 없는 세팅은 필수예요. */
export interface SettingOption {
  itemId: number;
  mode: SettingMode;
  groupId: number | null;
}

export interface SettingUse {
  mode: SettingMode;
  groupId: number | null;
}

export interface SettingChoices {
  groups: SettingGroup[];
  options: SettingOption[];
  /** 내가 고른 선택 세팅의 번호. */
  mine: number[];
  /** 누가 무엇을 골랐는지. 승인자와 주인에게만 채워요. */
  picks: { itemId: number; person: string }[];
  canManage: boolean;
}

export interface ItemQuery {
  status?: ItemStatus;
  kind?: string;
  role?: string;
  q?: string;
  offset?: number;
  limit?: number;
}

export interface Page<T> {
  total: number;
  offset: number;
  limit: number;
  items: T[];
}

export interface ItemRef {
  id: number;
  title: string;
  status: ItemStatus;
}

export interface ItemChange {
  change: 'create' | 'approve' | 'reject' | 'retire' | 'edit' | 'guard';
  changedBy: string;
  via: 'agent' | 'human';
  changedAt: number;
}

export interface ItemDetail extends Omit<ItemRow, 'replaces' | 'replacedBy'> {
  body: string;
  reason: string | null;
  approvedAt: number | null;
  replaces: ItemRef | null;
  replacedBy: ItemRef | null;
  history: ItemChange[];
}

export interface Claim {
  id: number;
  owner: string;
  role: string;
  tool: string | null;
  branch: string;
  summary: string;
  areas: string[];
  createdAt: number;
  expiresAt: number;
}

export interface Claims {
  items: Claim[];
}

export interface LogRow {
  id: number;
  author: string;
  agentRole: string;
  tool: string | null;
  summary: string;
  changed: string;
  nextRole: string | null;
  handoffNote: string | null;
  branch: string | null;
  pr: string | null;
  createdAt: number;
  items: ItemRef[];
}

export interface LogQuery {
  role?: string;
  q?: string;
  offset?: number;
  limit?: number;
}

export const AGENT_TOKENS_MAX = 5;

export const AGENT_LABEL_MAX = 40;

export interface ServiceApi {
  readonly missing: ReadonlySet<MissingFeature>;
  account(): Promise<Account | null>;
  signInUrl(next: string): string;
  loginRefusal(): Promise<LoginRefusal | null>;
  signOut(): Promise<void>;
  leave(): Promise<void>;
  templates(): Promise<Template[]>;
  checkKey(key: string): Promise<KeyCheck>;
  createProject(input: ProjectInput): Promise<ProjectSummary>;
  project(key: string): Promise<ProjectDetail>;
  overview(key: string): Promise<Overview>;
  issueAgentToken(key: string, label: string): Promise<IssuedAgentToken>;
  connection(key: string, tokenId: number): Promise<Connection>;
  revokeAgentToken(key: string, tokenId: number): Promise<void>;
  people(key: string): Promise<Person[]>;
  invite(key: string, email: string, role: Exclude<ProjectRole, 'owner'>): Promise<Invited>;
  cancelInvite(key: string, inviteId: number): Promise<void>;
  changeRole(key: string, personId: number, role: Exclude<ProjectRole, 'owner'>): Promise<Person>;
  removePerson(key: string, personId: number): Promise<void>;
  transferOwner(key: string, personId: number, typedKey: string): Promise<ProjectSummary>;
  invitation(): Promise<Invitation>;
  acceptInvite(): Promise<ProjectSummary>;
  reviews(key: string): Promise<Reviews>;
  items(key: string, query: ItemQuery): Promise<Page<ItemRow>>;
  settingVersions(key: string): Promise<{ items: SettingVersion[] }>;
  item(key: string, id: number): Promise<ItemDetail>;
  approveItem(key: string, id: number, updatedAt: number, setting?: SettingUse): Promise<void>;
  settingChoices(key: string): Promise<SettingChoices>;
  pickSetting(key: string, itemId: number, picked: boolean): Promise<SettingChoices>;
  setSettingUse(key: string, itemId: number, use: SettingUse): Promise<SettingChoices>;
  createSettingGroup(key: string, label: string, pick: GroupPick): Promise<SettingChoices>;
  updateSettingGroup(key: string, groupId: number, label: string, pick: GroupPick): Promise<SettingChoices>;
  rejectItem(key: string, id: number, updatedAt: number): Promise<void>;
  editItem(key: string, id: number, edit: ItemEdit): Promise<void>;
  claims(key: string): Promise<Claims>;
  releaseClaim(key: string, claimId: number): Promise<void>;
  logs(key: string, query: LogQuery): Promise<Page<LogRow>>;
  tasks(key: string, filter?: TaskFilter): Promise<TaskList>;
  createTask(key: string, input: NewTask): Promise<Task>;
  takeTask(key: string, id: number, updatedAt: number): Promise<Task>;
  releaseTask(key: string, id: number, updatedAt: number): Promise<Task>;
  finishTask(key: string, id: number, updatedAt: number): Promise<Task>;
  dropTask(key: string, id: number, updatedAt: number): Promise<Task>;
  changeTaskDates(key: string, id: number, dates: TaskDates, updatedAt: number): Promise<Task>;
  saveProject(key: string, edit: ProjectEdit): Promise<ProjectDetail>;
  closeProject(key: string, typedKey: string): Promise<void>;
  reopenProject(key: string): Promise<ProjectSummary>;
  addItem(key: string, input: NewItem): Promise<AddedItem>;
  retireItem(key: string, id: number, updatedAt: number): Promise<void>;
  /** 따르는 중인 지켜야 할 것의 지키는 수단을 정해요. guard가 null이면 사람 판단으로 돌려요. 승인자와 주인만 해요. */
  setGuard(key: string, id: number, guard: Guard | null, updatedAt: number): Promise<ItemDetail>;
  slippedRules(key: string): Promise<SlippedRule[]>;
  unusedRules(key: string): Promise<UnusedRule[]>;
  projectHistory(key: string): Promise<ProjectChange[]>;
  /** PR이 머지되면 할 일을 끝내는 GitHub 웹훅. 주인만 보고 바꿔요. */
  githubWebhook(key: string): Promise<GithubWebhook>;
  renewGithubWebhook(key: string): Promise<GithubWebhook>;
  offGithubWebhook(key: string): Promise<GithubWebhook>;
  weekly(key: string): Promise<Weekly>;
  agentLoginRequest(id: string): Promise<AgentLoginRequest>;
  approveAgentLogin(id: string): Promise<AgentLoginRedirect>;
  denyAgentLogin(id: string): Promise<AgentLoginRedirect>;
  agentLogins(key: string): Promise<AgentLogin[]>;
  revokeAgentLogin(key: string, id: number): Promise<void>;
  startHostedLogin(key: string, service: HostedService): Promise<HostedStart>;
}

export const PROJECT_KEY = /^[a-z0-9][a-z0-9_-]{0,39}$/;

export const LIST_KEY = /^[a-z][a-z0-9_]{0,39}$/;

export const ROLE_LABEL: Record<ProjectRole, string> = {
  owner: '주인',
  approver: '승인자',
  member: '팀원',
};

export const ROLE_ABOUT: Record<ProjectRole, string> = {
  owner: '설정과 팀원을 바꾸고 승인해요',
  approver: '에이전트가 올린 제안을 승인하고 반려해요',
  member: '자기 에이전트를 붙여 읽고 제안해요',
};

import { countChars, HOUR } from '../../common/format';
import {
  ApiError,
  type AddedItem,
  type Claim,
  type Guard,
  type SlippedRule,
  type UnusedRule,
  type ItemChange,
  type ItemDetail,
  type ItemEdit,
  type ItemQuery,
  type ItemRef,
  type ItemRow,
  type ItemStatus,
  type KindDef,
  type LogQuery,
  type LogRow,
  type NewItem,
  type Page,
  type Recommendation,
  type ReviewItem,
  type Reviews,
  type RoleDef,
} from './api';

const STATUSES: ItemStatus[] = ['valid', 'review', 'retired'];
const PAGE = 30;
const PAGE_MAX = 100;
const SECRET_LIKE = /garlic_[a-z0-9]{8,}|sk-[A-Za-z0-9]{16,}|AKIA[0-9A-Z]{12,}|password\s*[:=]|-----BEGIN [A-Z ]*PRIVATE KEY/i;

interface StoredItem extends ItemRow {
  body: string;
  reason: string | null;
  recommendation?: Recommendation;
  /** 최근 30일 안에 지적받은 작업 기록 수. 화면 시험과 미리보기용이에요. */
  slips?: number;
  /** 60일 넘게 작업 기록에 적히지 않았으면 마지막으로 적힌 때(없으면 null). 화면 시험과 미리보기용이에요. */
  unusedSince?: { lastUsedAt: number | null };
}

interface StoredClaim extends Claim {
  status: 'active' | 'released';
}

function seedItems(start: number): StoredItem[] {
  const review = (
    id: number,
    kind: string,
    author: string,
    waitedHours: number,
    replaces: number | null,
    roles: string[],
    title: string,
    summary: string,
    reason: string | null,
    body: string,
  ): StoredItem => ({
    id,
    kind,
    status: 'review',
    title,
    summary,
    body,
    reason,
    roles,
    author,
    via: 'agent',
    createdAt: start - waitedHours * HOUR,
    updatedAt: start - waitedHours * HOUR,
    replaces,
    replacedBy: null,
    approvedBy: null,
    guard: null,
  });

  return [
    {
      id: 3,
      kind: 'contract',
      status: 'valid',
      title: '목록 API는 한 번에 20건씩 준다',
      summary: '목록을 주는 모든 API는 한 번에 20건을 주고 다음 쪽 번호를 같이 준다.',
      body: '',
      reason: null,
      roles: ['backend', 'frontend'],
      author: 'kim',
      via: 'agent',
      createdAt: start - 30 * 24 * HOUR,
      updatedAt: start - 29 * 24 * HOUR,
      replaces: null,
      replacedBy: null,
      approvedBy: 'lead',
      guard: { kind: 'test', check: 'src/test/java/garlic/PagesTest.java' },
    },
    review(
      14,
      'contract',
      'kim',
      74,
      3,
      ['backend', 'frontend'],
      '주문 목록 API는 한 번에 50건씩 준다',
      '주문 목록만 예외로 50건을 준다. 나머지 목록 API는 20건을 유지한다.',
      null,
      'size는 주문 목록에서 50을 넘기지 않는다.',
    ),
    review(
      15,
      'contract',
      'park',
      26,
      3,
      ['backend', 'frontend'],
      '목록 API는 한 번에 30건씩 준다',
      '모든 목록 API의 한 쪽 건수를 30건으로 올린다.',
      null,
      '',
    ),
    review(
      12,
      'decision',
      'kim',
      50,
      null,
      ['backend', 'frontend'],
      '주문 번호는 서버가 만든다',
      '주문 번호는 클라이언트가 보내지 않고 서버가 주문을 만들 때 발급한다.',
      '클라이언트가 만들면 번호가 겹칠 수 있다. 클라이언트 생성은 중복 위험 때문에 버렸다.',
      '',
    ),
    review(
      16,
      'rule',
      'choi',
      5,
      null,
      ['common'],
      '커밋 메시지 첫 줄은 한국어로 쓴다',
      '첫 줄에 무엇을 바꿨는지 한국어로 쓴다.',
      null,
      '',
    ),
  ];
}

function seedMoreItems(start: number): StoredItem[] {
  const DAY = 24 * HOUR;
  const item = (
    id: number,
    kind: string,
    status: 'valid' | 'retired',
    author: string,
    daysAgo: number,
    approvedBy: string | null,
    roles: string[],
    title: string,
    summary: string,
    body: string,
    more: Partial<StoredItem> = {},
  ): StoredItem => ({
    id,
    kind,
    status,
    title,
    summary,
    body,
    reason: null,
    roles,
    author,
    via: 'agent',
    createdAt: start - daysAgo * DAY - HOUR,
    updatedAt: start - daysAgo * DAY,
    replaces: null,
    replacedBy: null,
    approvedBy,
    guard: null,
    ...more,
  });

  return [
    item(
      1,
      'term',
      'retired',
      'kim',
      20,
      null,
      ['common'],
      '체력은 HP로 적는다',
      '문서와 코드에서 체력을 HP로 적는다.',
      '',
      { replacedBy: 2 },
    ),
    item(
      2,
      'term',
      'valid',
      'kim',
      19,
      null,
      ['common'],
      '체력은 hp로 적는다',
      '코드의 변수 이름과 맞춰 소문자 hp로 적는다.',
      '화면에 보이는 글자는 "체력"으로 적는다.',
      { replaces: 1 },
    ),
    item(
      8,
      'decision',
      'valid',
      'park',
      6,
      'lee',
      ['backend'],
      '서버는 AWS 한 대에 올린다',
      '서버와 DB를 작은 서버 한 대에 같이 둔다.',
      '',
      { reason: '크레딧으로 3월까지 쓸 수 있다. 서버를 나누는 것은 비용 때문에 버렸다.', slips: 2 },
    ),
    item(
      11,
      'rule',
      'valid',
      'park',
      90,
      'lee',
      ['common'],
      '새 파일 맨 위에 만든 사람을 적는다',
      '파일을 새로 만들면 첫 줄 주석에 만든 사람을 적는다.',
      '',
      { unusedSince: { lastUsedAt: null } },
    ),
    item(
      9,
      'setting',
      'valid',
      'choi',
      3,
      'lee',
      ['common'],
      'team-writing 스킬',
      '문서, 커밋 메시지, PR 설명은 이 스킬을 따라 쓴다.',
      '출처: 저장소의 .claude/skills/team-writing\n버전: 저장소의 main',
    ),
    item(
      10,
      'game_design',
      'valid',
      'choi',
      1,
      null,
      ['planning', 'design'],
      '점프는 2단까지만 된다',
      '공중에서 한 번 더 뛸 수 있고, 땅에 닿으면 다시 채워진다.',
      '',
    ),
  ];
}

function seedLogs(start: number): LogRow[] {
  const log = (
    id: number,
    author: string,
    agentRole: string,
    hoursAgo: number,
    summary: string,
    changed: string,
    more: Partial<LogRow> = {},
  ): LogRow => ({
    id,
    author,
    agentRole,
    tool: 'Claude',
    summary,
    changed,
    nextRole: null,
    handoffNote: null,
    branch: null,
    pr: null,
    createdAt: start - hoursAgo * HOUR,
    items: [],
    ...more,
  });

  return [
    log(21, 'kim', 'backend', 1, '주문 API의 목록 쪽 나누기', 'src/server/order/list.ts에 쪽 번호를 넣었다.', {
      branch: 'feat/order-api',
      items: [{ id: 3, title: '목록 API는 한 번에 20건씩 준다', status: 'valid' }],
    }),
    log(20, 'choi', 'frontend', 5, '로그인 화면 완성', 'web/login을 만들었다. 토큰이 만료되면 다시 들어가게 했다.', {
      tool: 'Codex',
      nextRole: 'backend',
      handoffNote: '토큰 갱신 API가 필요하다. 지금은 만료되면 바로 나간다.',
      branch: 'feat/login',
      pr: '12',
    }),
    log(19, 'park', 'qa', 30, '주문 시험 계획 작성', 'docs/qa/order.md에 시험할 경우 12가지를 적었다.'),
    log(18, 'choi', 'design', 54, 'HUD 글꼴 교체', 'assets/fonts/hud.ttf를 바꿨다.', {
      tool: null,
      nextRole: 'frontend',
      handoffNote: '글자 크기를 14에서 16으로 올려야 한다.',
      branch: 'feat/hud-art',
      items: [{ id: 2, title: '체력은 hp로 적는다', status: 'valid' }],
    }),
  ];
}

function seedClaims(start: number): StoredClaim[] {
  return [
    {
      id: 7,
      owner: 'kim',
      role: 'backend',
      tool: 'Claude',
      branch: 'feat/order-api',
      summary: '주문 API 작업',
      areas: ['src/server/order'],
      createdAt: start - 2 * HOUR,
      expiresAt: start + 2 * HOUR + HOUR / 2,
      status: 'active',
    },
    {
      id: 5,
      owner: 'choi',
      role: 'design',
      tool: 'Gemini',
      branch: 'feat/hud-art',
      summary: 'HUD 그림 작업',
      areas: ['assets/hud', 'assets/fonts/hud.ttf'],
      createdAt: start - 21 * HOUR,
      expiresAt: start + 3 * HOUR + HOUR / 2,
      status: 'active',
    },
  ];
}

export interface AgentWork {
  addExamples(start: number): void;
  reviews(): Reviews;
  items(query: ItemQuery): Page<ItemRow>;
  item(id: number): ItemDetail;
  approve(by: string, id: number, updatedAt: number): void;
  reject(by: string, id: number, updatedAt: number): void;
  edit(by: string, id: number, edit: ItemEdit): void;
  add(by: string, input: NewItem): AddedItem;
  retire(by: string, id: number, updatedAt: number, canApprove: boolean): void;
  setGuard(by: string, id: number, guard: Guard | null, updatedAt: number, canApprove: boolean): ItemDetail;
  slipped(): SlippedRule[];
  unused(): UnusedRule[];
  claims(): Claim[];
  release(id: number): void;
  logs(query: LogQuery): Page<LogRow>;
}

export function createAgentWork(project: { roles: RoleDef[]; kinds: KindDef[] }): AgentWork {
  const items: StoredItem[] = [];
  const claims: StoredClaim[] = [];
  const logs: LogRow[] = [];
  const history = new Map<number, ItemChange[]>();
  const copy = <T,>(value: T): T => structuredClone(value);

  const record = (item: StoredItem, change: ItemChange['change'], by: string, via: 'agent' | 'human', at: number) => {
    const list = history.get(item.id) ?? [];
    list.push({ change, changedBy: by, via, changedAt: at });
    history.set(item.id, list);
  };

  const later = (previous: number) => Math.max(Date.now(), previous + 1);

  function toReview(item: StoredItem): ReviewItem {
    const target = item.replaces === null ? undefined : items.find((x) => x.id === item.replaces);
    return {
      id: item.id,
      kind: item.kind,
      title: item.title,
      summary: item.summary,
      body: item.body,
      reason: item.reason,
      roles: item.roles,
      author: item.author,
      via: item.via,
      createdAt: item.createdAt,
      updatedAt: item.updatedAt,
      setting: item.kind === 'setting',
      recommendation: item.recommendation ?? null,
      guard: item.guard,
      replaces: target
        ? {
            id: target.id,
            title: target.title,
            summary: target.summary,
            status: target.status === 'valid' ? 'valid' : 'retired',
            approvedBy: target.approvedBy,
          }
        : null,
    };
  }

  function waitingItem(id: number, updatedAt: number): StoredItem {
    const item = items.find((x) => x.id === id);
    if (!item) {
      throw new ApiError(404, 'not_found', `항목(#${id})이 없어요. 목록을 다시 불러와 확인해 주세요.`);
    }
    if (item.status !== 'review' || item.updatedAt !== updatedAt) {
      throw new ApiError(409, 'changed', `읽은 뒤에 다른 사람이 항목(#${id})을 바꿨어요. 다시 불러온 내용을 보고 눌러 주세요.`);
    }
    return item;
  }

  const has = (text: string | null, query: string) => text !== null && text.toLowerCase().includes(query.toLowerCase());

  function page<T>(all: T[], offset: number | undefined, limit: number | undefined): Page<T> {
    const from = Math.max(0, offset ?? 0);
    const count = Math.max(1, Math.min(PAGE_MAX, limit ?? PAGE));
    return copy({ total: all.length, offset: from, limit: count, items: all.slice(from, from + count) });
  }

  function knownRole(role: string | undefined): void {
    if (role && !project.roles.some((x) => x.key === role)) {
      throw new ApiError(400, 'invalid', `이 프로젝트에 없는 파트예요(${role}).`);
    }
  }

  function toRef(id: number | null): ItemRef | null {
    const item = id === null ? undefined : items.find((x) => x.id === id);
    return item ? { id: item.id, title: item.title, status: item.status } : null;
  }

  function toRow(item: StoredItem): ItemRow {
    const { body: _body, reason: _reason, slips: _slips, unusedSince: _unusedSince, ...row } = item;
    return row;
  }

  function checkEdit(edit: ItemEdit): { title: string; summary: string; roles: string[] } {
    const title = typeof edit.title === 'string' ? edit.title.trim() : '';
    const summary = typeof edit.summary === 'string' ? edit.summary.trim() : '';
    const roles = Array.isArray(edit.roles) ? Array.from(new Set(edit.roles)) : [];
    const titleLength = countChars(title);
    const summaryLength = countChars(summary);
    if (titleLength < 1 || titleLength > 120) {
      throw new ApiError(400, 'invalid', `제목이 ${titleLength}자예요. 1자에서 120자 사이로 고쳐 주세요.`);
    }
    if (summaryLength < 1 || summaryLength > 300) {
      throw new ApiError(400, 'invalid', `요약이 ${summaryLength}자예요. 1자에서 300자 사이로 고쳐 주세요.`);
    }
    if (roles.length < 1) {
      throw new ApiError(400, 'invalid', '받는 파트가 하나도 없어요. 파트를 하나 이상 골라 주세요.');
    }
    const unknown = roles.find((role) => !project.roles.some((x) => x.key === role && x.active));
    if (unknown !== undefined) {
      throw new ApiError(400, 'invalid', `이 프로젝트에 없거나 꺼 둔 파트예요(${unknown}). 켜 둔 파트에서 골라 주세요.`);
    }
    return { title, summary, roles };
  }

  return {
    addExamples(start) {
      if (items.length > 0 || logs.length > 0) return;
      items.push(...seedItems(start), ...seedMoreItems(start));
      claims.push(...seedClaims(start));
      logs.push(...seedLogs(start));
      for (const item of items) {
        record(item, 'create', item.author, item.via, item.createdAt);
        if (item.approvedBy) record(item, 'approve', item.approvedBy, 'human', item.updatedAt);
        else if (item.status === 'retired') record(item, 'retire', item.author, item.via, item.updatedAt);
      }
    },

    reviews() {
      const waiting = items.filter((x) => x.status === 'review');
      return copy({
        waiting: {
          count: waiting.length,
          oldestCreatedAt: waiting.length ? Math.min(...waiting.map((x) => x.createdAt)) : null,
        },
        items: waiting.map(toReview),
      });
    },

    approve(by, id, updatedAt) {
      const item = waitingItem(id, updatedAt);
      const target = item.replaces === null ? undefined : items.find((x) => x.id === item.replaces);
      if (target && target.status !== 'valid') {
        throw new ApiError(
          409,
          'replaced_already',
          `바꾸려던 항목(#${target.id})이 이미 다른 제안으로 바뀌었어요. 반려하고 다시 제안받아 주세요.`,
        );
      }
      if (items.some((x) => x.status === 'valid' && x.title === item.title && x.id !== target?.id)) {
        throw new ApiError(409, 'title_taken', '제목이 같은 유효 항목이 있어요. 제목을 고치거나 반려해 주세요.');
      }
      if (target) {
        target.status = 'retired';
        target.replacedBy = item.id;
        target.updatedAt = later(target.updatedAt);
        record(target, 'retire', by, 'human', target.updatedAt);
      }
      item.status = 'valid';
      item.approvedBy = by;
      item.updatedAt = later(item.updatedAt);
      record(item, 'approve', by, 'human', item.updatedAt);
    },

    reject(by, id, updatedAt) {
      const item = waitingItem(id, updatedAt);
      item.status = 'retired';
      item.updatedAt = later(item.updatedAt);
      record(item, 'reject', by, 'human', item.updatedAt);
    },

    edit(by, id, edit) {
      const next = checkEdit(edit);
      const item = waitingItem(id, edit.updatedAt);
      item.title = next.title;
      item.summary = next.summary;
      item.roles = next.roles;
      item.updatedAt = later(item.updatedAt);
      record(item, 'edit', by, 'human', item.updatedAt);
    },

    claims() {
      return copy(claims.filter((x) => x.status === 'active').map(({ status: _status, ...claim }) => claim));
    },

    release(id) {
      const claim = claims.find((x) => x.id === id);
      if (!claim) {
        throw new ApiError(404, 'not_found', `표시(#${id})가 없어요. 목록을 다시 불러와 확인해 주세요.`);
      }
      if (claim.status === 'released') {
        throw new ApiError(409, 'released_already', `표시(#${id})는 이미 해제됐어요. 목록을 다시 불러와 확인해 주세요.`);
      }
      claim.status = 'released';
    },

    items(query) {
      if (query.status && !STATUSES.includes(query.status)) {
        throw new ApiError(400, 'invalid', `없는 상태예요(${query.status}). valid, review, retired 가운데 하나를 골라 주세요.`);
      }
      if (query.kind && !project.kinds.some((x) => x.key === query.kind)) {
        throw new ApiError(400, 'invalid', `이 프로젝트에 없는 분류예요(${query.kind}).`);
      }
      knownRole(query.role);
      const words = [...new Set((query.q ?? '').split(/\s+/).filter(Boolean))].slice(0, 8);
      const found = items
        .filter((x) => !query.status || x.status === query.status)
        .filter((x) => !query.kind || x.kind === query.kind)
        .filter((x) => !query.role || x.roles.includes(query.role))
        .filter((x) => words.every((word) => has(x.title, word) || has(x.summary, word) || has(x.body, word)))
        .sort((a, b) => b.updatedAt - a.updatedAt || b.id - a.id)
        .map(toRow);
      return page(found, query.offset, query.limit);
    },

    item(id) {
      const item = items.find((x) => x.id === id);
      if (!item) throw new ApiError(404, 'not_found', `이 프로젝트에 없는 항목 번호예요(#${id}).`);
      const approved = (history.get(item.id) ?? []).find((x) => x.change === 'approve');
      return copy({
        ...toRow(item),
        body: item.body,
        reason: item.reason,
        approvedAt: approved ? approved.changedAt : null,
        replaces: toRef(item.replaces),
        replacedBy: toRef(item.replacedBy),
        history: history.get(item.id) ?? [],
      });
    },

    logs(query) {
      knownRole(query.role);
      const q = query.q?.trim() ?? '';
      const found = logs
        .filter((x) => !query.role || x.agentRole === query.role || x.nextRole === query.role)
        .filter(
          (x) =>
            q === '' || has(x.summary, q) || has(x.changed, q) || has(x.handoffNote, q) || has(x.branch, q) || has(x.author, q),
        )
        .sort((a, b) => b.createdAt - a.createdAt || b.id - a.id);
      return page(found, query.offset, query.limit);
    },

    add(by, input) {
      const title = input.title.trim();
      if (title === '' || input.summary.trim() === '') {
        throw new ApiError(400, 'invalid', '제목과 요약이 비어 있어요. 둘 다 한 문장씩 적어 주세요.');
      }
      if (input.roles.length === 0) throw new ApiError(400, 'invalid', '받는 파트가 없어요. 하나 이상 골라 주세요.');
      if ([input.title, input.summary, input.body, input.reason].some((x) => SECRET_LIKE.test(x))) {
        throw new ApiError(400, 'secret', '비밀 값처럼 보이는 글이 있어요. 토큰이나 비밀번호는 지우고 환경 변수 이름만 적어 주세요.');
      }
      const kind = project.kinds.find((x) => x.key === input.kind && x.active);
      if (!kind) {
        throw new ApiError(400, 'invalid', `이 프로젝트에 없거나 꺼 둔 분류예요(${input.kind}). 분류를 다시 골라 주세요.`);
      }
      if (kind.needsReason && input.reason.trim() === '') {
        throw new ApiError(400, 'invalid', `${kind.label}에는 이유가 필요해요. 왜 이렇게 정했는지와 버린 대안을 이유 칸에 적어 주세요.`);
      }
      const status = kind.needsApproval ? 'review' : 'valid';
      if (status === 'valid' && items.some((x) => x.status === 'valid' && x.title === title)) {
        throw new ApiError(409, 'title_taken', '제목이 같은 따르는 중인 항목이 이미 있어요. 같은 내용이면 적지 말고, 다르면 제목을 바꿔 주세요.');
      }
      const now = Date.now();
      const id = Math.max(0, ...items.map((x) => x.id)) + 1;
      const item: StoredItem = {
        id,
        kind: input.kind,
        status,
        title,
        summary: input.summary.trim(),
        body: input.body.trim(),
        reason: input.reason.trim() || null,
        roles: [...input.roles],
        author: by,
        via: 'human',
        createdAt: now,
        updatedAt: now,
        replaces: null,
        replacedBy: null,
        approvedBy: null,
        guard: null,
      };
      items.unshift(item);
      record(item, 'create', by, 'human', now);
      return { id, status };
    },

    slipped() {
      return copy(
        items
          .filter((x) => x.status === 'valid' && x.approvedBy && (x.slips ?? 0) >= 2)
          .sort((a, b) => (b.slips ?? 0) - (a.slips ?? 0) || a.id - b.id)
          .map((x) => ({ id: x.id, title: x.title, guard: x.guard, slips: x.slips ?? 0 })),
      );
    },

    unused() {
      return copy(
        items
          .filter((x) => x.status === 'valid' && x.approvedBy && !x.guard && x.unusedSince)
          .sort((a, b) => a.createdAt - b.createdAt || a.id - b.id)
          .map((x) => ({ id: x.id, title: x.title, approvedAt: x.createdAt, lastUsedAt: x.unusedSince?.lastUsedAt ?? null })),
      );
    },

        setGuard(by, id, guard, updatedAt, canApprove) {
      const item = items.find((x) => x.id === id);
      if (!item) throw new ApiError(404, 'not_found', `이 프로젝트에 없는 항목이에요(#${id}). 목록을 다시 불러와 주세요.`);
      if (!canApprove) throw new ApiError(403, 'approver_only', '지키는 수단은 승인자와 주인만 정해요. 승인자에게 말해 주세요.');
      if (item.status !== 'valid' || !item.approvedBy) {
        throw new ApiError(409, 'not_binding', '사람이 승인해서 따르는 중인 항목에만 지키는 수단을 정해요.');
      }
      const check = guard?.check.trim() ?? '';
      if (guard && (check.length < 1 || check.length > 300)) {
        throw new ApiError(400, 'invalid', `검사 위치는 1~300자예요(지금 ${check.length}자). 검사 파일 경로나 CI 잡 이름을 적어 주세요.`);
      }
      if (item.updatedAt !== updatedAt) throw new ApiError(409, 'changed', '그 사이 다른 사람이 이 항목을 바꿨어요. 목록을 다시 불러온 뒤 해 주세요.');
      item.guard = guard ? { kind: guard.kind, check } : null;
      item.updatedAt = later(item.updatedAt);
      record(item, 'guard', by, 'human', item.updatedAt);
      return this.item(id);
    },

    retire(by, id, updatedAt, canApprove) {
      const item = items.find((x) => x.id === id);
      if (!item) throw new ApiError(404, 'not_found', `이 프로젝트에 없는 항목이에요(#${id}). 목록을 다시 불러와 주세요.`);
      if (item.status === 'retired') throw new ApiError(409, 'retired_already', '이미 폐기된 항목이에요. 목록을 다시 불러와 주세요.');
      if (item.status === 'valid' && !canApprove) {
        throw new ApiError(403, 'approver_only', '따르는 중인 항목은 승인자와 주인만 폐기해요. 승인자에게 말해 주세요.');
      }
      if (item.status === 'review' && !canApprove && item.author !== by) {
        throw new ApiError(403, 'not_yours', `승인 전 항목은 적은 사람과 승인자, 주인만 거둬요. 적은 사람(${item.author})에게 말해 주세요.`);
      }
      if (item.updatedAt !== updatedAt) throw new ApiError(409, 'changed', '그 사이 다른 사람이 이 항목을 바꿨어요. 목록을 다시 불러온 뒤 해 주세요.');
      const change = item.status === 'review' ? 'reject' : 'retire';
      item.status = 'retired';
      item.updatedAt = later(item.updatedAt);
      record(item, change, by, 'human', item.updatedAt);
    },
  };
}

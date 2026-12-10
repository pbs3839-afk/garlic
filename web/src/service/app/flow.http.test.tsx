import { screen, within } from '@testing-library/react';
import { afterEach, describe, expect, test, vi } from 'vitest';
import { createHttpServiceApi } from '../data/http';
import { openWith } from './testing';

const NOW = Date.now();

const ME = {
  me: { name: 'kim', email: 'kim@garlic.test' },
  spaces: [{ id: '7', kind: 'personal', name: '개인 공간' }],
  projects: [{ key: 'game', label: '게임', spaceId: null, myRole: 'approver', closed: false }],
  csrf: 'test-csrf-kim',
};

const PROJECT = (myRole: string) => ({
  key: 'game',
  label: '게임',
  spaceId: null,
  myRole,
  closed: false,
  roles: [{ key: 'common', label: '공통', forAll: true, active: true, suggestSkills: false }],
  kinds: [{ key: 'rule', label: '규칙', needsApproval: true, needsReason: false, active: true }],
  createdAt: NOW - 86_400_000,
  updatedAt: NOW - 86_400_000,
});

const OVERVIEW = {
  waiting: { count: 1, oldestCreatedAt: NOW - 3_600_000, items: [] },
  claims: [],
  recent: [],
  agents: 1,
  computers: 1,
  connectedTokens: 1,
  people: 2,
  invited: 0,
  activity: Array.from({ length: 14 }, (_, i) => ({ day: Math.floor(NOW / 86_400_000) * 86_400_000 - (13 - i) * 86_400_000, count: 0 })),
};

const PROPOSAL = {
  id: 14,
  kind: 'rule',
  title: '목록 API는 한 번에 50건씩 준다',
  summary: '요약',
  body: '',
  reason: null,
  roles: ['common'],
  author: 'park',
  via: 'agent',
  createdAt: NOW - 3_600_000,
  updatedAt: NOW - 3_600_000,
  replaces: null,
};

const REVIEWS = { waiting: { count: 1, oldestCreatedAt: PROPOSAL.createdAt }, items: [PROPOSAL] };
const PROPOSAL_DETAIL = { ...PROPOSAL, status: 'review', approvedBy: null, approvedAt: null, replacedBy: null, history: [] };

function json(status: number, body: unknown): Response {
  return new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json' } });
}

function stubServer(routes: Record<string, () => Response>) {
  const count = new Map<string, number>();
  vi.stubGlobal(
    'fetch',
    vi.fn(async (url: string, init: RequestInit) => {
      const key = `${init.method} ${url}`;
      count.set(key, (count.get(key) ?? 0) + 1);
      const route = routes[key];
      if (!route) return json(404, { error: 'not_found', message: `시험에서 정하지 않은 주소다: ${key}` });
      return route();
    }),
  );
  return (key: string) => count.get(key) ?? 0;
}

afterEach(() => {
  vi.unstubAllGlobals();
});

describe('401', () => {
  test('프로젝트를 받다가 401이 오면 로그인으로 가고, 돌아올 주소를 붙이고, 구글 링크도 그 주소를 담는다', async () => {
    stubServer({
      'GET /api/me': () => json(200, ME),
      'GET /api/projects/game': () => json(401, { error: 'login_required', message: '로그인이 필요하다. 다시 로그인한다.' }),
      'GET /api/projects/game/overview': () => json(401, { error: 'login_required', message: '로그인이 필요하다. 다시 로그인한다.' }),
    });
    openWith('/p/game/team', createHttpServiceApi());

    const google = await screen.findByRole('link', { name: 'Google 계정으로 계속' });
    expect(window.location.pathname).toBe('/login');
    expect(new URLSearchParams(window.location.search).get('next')).toBe('/p/game/team');
    expect(google).toHaveAttribute('href', '/auth/google?next=%2Fp%2Fgame%2Fteam');
  });

  test('처음부터 로그인하지 않았으면 로그인 화면의 구글 링크는 로그인 화면으로 돌아오게 한다', async () => {
    stubServer({ 'GET /api/me': () => json(401, { error: 'login_required', message: '로그인이 필요하다. 다시 로그인한다.' }) });
    openWith('/login', createHttpServiceApi());
    expect(await screen.findByRole('link', { name: 'Google 계정으로 계속' })).toHaveAttribute('href', '/auth/google?next=%2Flogin');
  });
});

describe('로그인 전', () => {
  const REFUSED = '초대받지 않은 메일이다. 주인에게 초대해 달라고 한다.';
  const empty = () => new Response(null, { status: 204 });

  test('로그인하지 않았을 때 서버가 /api/me에 빈 답(204)을 주면 로그인 화면을 보인다', async () => {
    stubServer({ 'GET /api/me': empty });
    openWith('/login', createHttpServiceApi());
    expect(await screen.findByRole('link', { name: 'Google 계정으로 계속' })).toHaveAttribute('href', '/auth/google?next=%2Flogin');
  });

  test('로그인을 거절당해 돌아오면 서버가 준 이유를 한 번 받아 그대로 보이고, 주소에서 거절 표시를 뗀다', async () => {
    const called = stubServer({
      'GET /api/me': empty,
      'GET /auth/refusal': () => json(200, { error: 'not_invited', message: REFUSED }),
    });
    openWith('/login?refused=1', createHttpServiceApi());
    const callout = (await screen.findByText(REFUSED)).closest('[role="alert"]') as HTMLElement;
    expect(callout).toHaveTextContent('들어올 수 없어요.');
    expect(called('GET /auth/refusal')).toBe(1);
    expect(window.location.pathname).toBe('/login');
    expect(window.location.search).toBe('');
  });

  test('꺼낼 거절 이유가 없으면(204) 이유 없이 로그인 화면만 보인다', async () => {
    const called = stubServer({ 'GET /api/me': empty, 'GET /auth/refusal': empty });
    openWith('/login?refused=1', createHttpServiceApi());
    expect(await screen.findByRole('link', { name: 'Google 계정으로 계속' })).toBeInTheDocument();
    await vi.waitFor(() => expect(called('GET /auth/refusal')).toBe(1));
    expect(screen.queryByText('들어올 수 없어요.')).not.toBeInTheDocument();
  });

  test('거절 표시가 없으면 거절 이유를 묻지 않는다', async () => {
    const called = stubServer({ 'GET /api/me': empty });
    openWith('/login', createHttpServiceApi());
    await screen.findByRole('link', { name: 'Google 계정으로 계속' });
    expect(called('GET /auth/refusal')).toBe(0);
  });
});

describe('403', () => {
  test('팀원 자리가 승인을 누르면(화면을 연 사이 자리가 바뀌었을 때) 서버가 준 403 문장이 그대로 나오고 목록은 그대로다', async () => {
    const refusal = '팀원은 읽기만 해요. 승인과 반려는 승인자나 주인에게 부탁해 주세요.';
    const calls = stubServer({
      'GET /api/me': () => json(200, ME),
      'GET /api/projects/game': () => json(200, PROJECT('approver')),
      'GET /api/projects/game/overview': () => json(200, OVERVIEW),
      'GET /api/projects/game/reviews': () => json(200, REVIEWS),
      'GET /api/projects/game/items/14': () => json(200, PROPOSAL_DETAIL),
      'POST /api/projects/game/items/14/approve': () => json(403, { error: 'approver_only', message: refusal }),
    });
    const user = openWith('/p/game/review', createHttpServiceApi());

    await screen.findByRole('heading', { level: 2, name: '목록 API는 한 번에 50건씩 준다' });
    await user.click(screen.getByRole('button', { name: '승인 A' }));

    expect(await screen.findByText(refusal)).toHaveAttribute('role', 'alert');
    expect(calls('POST /api/projects/game/items/14/approve')).toBe(1);
    expect(calls('GET /api/projects/game/reviews')).toBe(1);
    expect(screen.getByRole('heading', { level: 2, name: '목록 API는 한 번에 50건씩 준다' })).toBeInTheDocument();
  });

  test('팀원 자리는 승인 화면을 읽기만 하고 승인 단추가 없다', async () => {
    stubServer({
      'GET /api/me': () => json(200, { ...ME, projects: [{ ...ME.projects[0], myRole: 'member' }] }),
      'GET /api/projects/game': () => json(200, PROJECT('member')),
      'GET /api/projects/game/overview': () => json(200, OVERVIEW),
      'GET /api/projects/game/reviews': () => json(200, REVIEWS),
      'GET /api/projects/game/items/14': () => json(200, PROPOSAL_DETAIL),
    });
    openWith('/p/game/review', createHttpServiceApi());

    await screen.findByRole('heading', { level: 2, name: '목록 API는 한 번에 50건씩 준다' });
    expect(screen.getByText('팀원 자리는 읽기만 해요. 승인과 반려는 승인자와 주인이 해요.')).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: '승인 A' })).not.toBeInTheDocument();
  });
});

describe('409', () => {
  test('승인하는 사이에 다른 사람이 처리했으면(409) 서버 문장을 보이고 목록을 다시 받는다', async () => {
    const calls = stubServer({
      'GET /api/me': () => json(200, ME),
      'GET /api/projects/game': () => json(200, PROJECT('approver')),
      'GET /api/projects/game/overview': () => json(200, OVERVIEW),
      'GET /api/projects/game/reviews': () => json(200, REVIEWS),
      'GET /api/projects/game/items/14': () => json(200, PROPOSAL_DETAIL),
      'POST /api/projects/game/items/14/approve': () =>
        json(409, { error: 'changed', message: '그 사이에 다른 사람이 이 제안을 고쳤다. 다시 읽고 처리한다.' }),
    });
    const user = openWith('/p/game/review', createHttpServiceApi());

    await screen.findByRole('heading', { level: 2, name: '목록 API는 한 번에 50건씩 준다' });
    expect(calls('GET /api/projects/game/reviews')).toBe(1);
    await user.click(screen.getByRole('button', { name: '승인 A' }));

    expect(await screen.findByText('그 사이에 다른 사람이 이 제안을 고쳤다. 다시 읽고 처리한다.')).toHaveAttribute('role', 'status');
    expect(calls('POST /api/projects/game/items/14/approve')).toBe(1);
    expect(calls('GET /api/projects/game/reviews')).toBe(2);
  });
});

describe('초대', () => {
  test('끝난 초대(409)면 서버 문장과 내 프로젝트로 가는 링크가 나온다', async () => {
    stubServer({
      'GET /api/me': () => json(200, ME),
      'GET /api/invite': () =>
        json(409, { error: 'invite_closed', message: '이 초대는 이미 쓰였거나, 취소됐거나, 기한이 지났다. 주인에게 다시 초대해 달라고 한다.' }),
    });
    openWith('/invite', createHttpServiceApi());
    expect(await screen.findByRole('heading', { level: 1, name: '끝난 초대예요' })).toBeInTheDocument();
    expect(screen.getByRole('alert')).toHaveTextContent('이 초대는 이미 쓰였거나, 취소됐거나, 기한이 지났다. 주인에게 다시 초대해 달라고 한다.');
  });

  test('수락이 403(다른 메일)이면 서버 문장을 보이고 수락 대신 다시 로그인하는 단추로 바뀐다', async () => {
    stubServer({
      'GET /api/me': () => json(200, ME),
      'GET /api/invite': () =>
        json(200, { project: 'game', projectLabel: '게임', role: 'member', invitedBy: 'lee', email: 'kim@garlic.test', forMe: true, expiresAt: NOW + 86_400_000 }),
      'POST /api/invite/accept': () =>
        json(403, { error: 'other_email', message: '이 초대는 다른 메일(k**@garlic.test)로 왔다. 로그아웃한 뒤 그 메일의 구글 계정으로 로그인해 링크를 다시 연다.' }),
    });
    const user = openWith('/invite', createHttpServiceApi());
    await user.click(await screen.findByRole('button', { name: '초대 수락' }));

    expect(await screen.findByRole('alert')).toHaveTextContent(
      '이 초대는 다른 메일(k**@garlic.test)로 왔다. 로그아웃한 뒤 그 메일의 구글 계정으로 로그인해 링크를 다시 연다.',
    );
    expect(screen.getByRole('button', { name: '로그아웃하고 다른 계정으로 로그인' })).toBeEnabled();
    expect(screen.queryByRole('button', { name: '초대 수락' })).not.toBeInTheDocument();
  });
});

describe('진짜 화면에는 가짜 표시가 없다', () => {
  test('"정할 것" 표시와 가짜 화면 도구 줄이 없다', async () => {
    stubServer({ 'GET /api/me': () => json(401, { error: 'login_required', message: '로그인이 필요하다. 다시 로그인한다.' }) });
    openWith('/login', createHttpServiceApi());
    const card = (await screen.findByRole('link', { name: 'Google 계정으로 계속' })).closest('.auth-card') as HTMLElement;
    expect(within(card).queryByText(/^정할 것/)).not.toBeInTheDocument();
    expect(screen.queryByText('가짜 화면 도구')).not.toBeInTheDocument();
  });
});

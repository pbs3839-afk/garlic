import { afterEach, describe, expect, test, vi } from 'vitest';
import { createHttpServiceApi } from './http';

const CSRF = 'test-csrf-kim';

const ME = {
  me: { name: 'kim', email: 'kim@garlic.test' },
  spaces: [{ id: '7', kind: 'personal', name: '개인 공간' }],
  projects: [{ key: 'game', label: '게임', spaceId: null, myRole: 'owner', closed: false }],
  csrf: CSRF,
};

function answer(status: number, body?: unknown): Response {
  return new Response(body === undefined ? null : JSON.stringify(body), {
    status,
    headers: body === undefined ? {} : { 'Content-Type': 'application/json' },
  });
}

type Call = { url: string; init: RequestInit };

function stubServer(routes: Record<string, () => Response>) {
  const calls: Call[] = [];
  vi.stubGlobal(
    'fetch',
    vi.fn(async (url: string, init: RequestInit) => {
      calls.push({ url, init });
      const route = routes[`${init.method} ${url}`];
      if (!route) throw new Error(`정하지 않은 요청: ${init.method} ${url}`);
      return route();
    }),
  );
  return calls;
}

const headersOf = (call: Call) => call.init.headers as Record<string, string>;

afterEach(() => {
  vi.unstubAllGlobals();
});

describe('로그인 세션', () => {
  test('계정은 쿠키로만 묻고, 받은 CSRF 값을 바꾸는 요청의 X-Garlic-Csrf에 넣는다. 읽는 요청에는 넣지 않는다', async () => {
    const calls = stubServer({
      'GET /api/me': () => answer(200, ME),
      'GET /api/projects/game/people': () => answer(200, []),
      'POST /api/projects/game/invites': () =>
        answer(200, { person: { id: 1, name: 'a@garlic.test', email: 'a@garlic.test', role: 'member', status: 'invited', tokens: [], since: 1 }, inviteUrl: 'http://localhost/invite/test-invite', expiresAt: 2 }),
    });
    const api = createHttpServiceApi();

    expect(await api.account()).toEqual(ME);
    await api.people('game');
    const invited = await api.invite('game', 'a@garlic.test', 'member');

    expect(invited.inviteUrl).toBe('http://localhost/invite/test-invite');
    for (const call of calls) {
      expect(call.init.credentials).toBe('same-origin');
      expect(headersOf(call)).not.toHaveProperty('Authorization');
    }
    expect(headersOf(calls[0])).not.toHaveProperty('X-Garlic-Csrf');
    expect(headersOf(calls[1])).not.toHaveProperty('X-Garlic-Csrf');
    expect(headersOf(calls[2])).toEqual({ Accept: 'application/json', 'X-Garlic-Csrf': CSRF, 'Content-Type': 'application/json' });
    expect(JSON.parse(String(calls[2].init.body))).toEqual({ email: 'a@garlic.test', role: 'member' });
  });

  test('로그인하지 않았으면(401) 계정은 null이고 화면에 알리지 않는다', async () => {
    stubServer({ 'GET /api/me': () => answer(401, { error: 'login_required', message: '로그인이 필요하다. 다시 로그인한다.' }) });
    const heard = vi.fn();
    window.addEventListener('garlic:login-required', heard);

    expect(await createHttpServiceApi().account()).toBeNull();
    expect(heard).not.toHaveBeenCalled();
    window.removeEventListener('garlic:login-required', heard);
  });

  test('다른 요청이 401이면 서버 문장으로 거절하고 화면에 로그인이 풀렸다고 알린다. 그 뒤로는 CSRF 값을 보내지 않는다', async () => {
    const calls = stubServer({
      'GET /api/me': () => answer(200, ME),
      'GET /api/projects/game': () => answer(401, { error: 'login_required', message: '로그인이 필요하다. 다시 로그인한다.' }),
      'POST /auth/logout': () => answer(204),
    });
    const heard = vi.fn();
    window.addEventListener('garlic:login-required', heard);
    const api = createHttpServiceApi();
    await api.account();

    await expect(api.project('game')).rejects.toMatchObject({ status: 401, code: 'login_required', message: '로그인이 필요하다. 다시 로그인한다.' });
    expect(heard).toHaveBeenCalledTimes(1);
    await api.signOut();
    expect(headersOf(calls[2])).not.toHaveProperty('X-Garlic-Csrf');
    window.removeEventListener('garlic:login-required', heard);
  });

  test('로그아웃은 CSRF 값을 넣어 보내고, 204(본문 없음)를 받으면 끝난다', async () => {
    const calls = stubServer({ 'GET /api/me': () => answer(200, ME), 'POST /auth/logout': () => answer(204) });
    const api = createHttpServiceApi();
    await api.account();
    await expect(api.signOut()).resolves.toBeUndefined();
    expect(headersOf(calls[1])['X-Garlic-Csrf']).toBe(CSRF);
  });

  test('탈퇴는 CSRF 값을 넣어 보내고, 끝나면 그 뒤로 CSRF 값을 보내지 않는다', async () => {
    const calls = stubServer({
      'GET /api/me': () => answer(200, ME),
      'POST /api/me/leave': () => answer(204),
      'POST /auth/logout': () => answer(204),
    });
    const api = createHttpServiceApi();
    await api.account();
    await expect(api.leave()).resolves.toBeUndefined();
    expect(headersOf(calls[1])['X-Garlic-Csrf']).toBe(CSRF);
    await api.signOut();
    expect(headersOf(calls[2])).not.toHaveProperty('X-Garlic-Csrf');
  });

  test('구글 로그인 주소는 돌아올 경로를 next에 담는다', () => {
    expect(createHttpServiceApi().signInUrl('/invite')).toBe('/auth/google?next=%2Finvite');
    expect(createHttpServiceApi().signInUrl('/login?next=/p/game')).toBe('/auth/google?next=%2Flogin%3Fnext%3D%2Fp%2Fgame');
  });
});

describe('주소', () => {
  test('주인 넘기기, 초대 수락, 에이전트 토큰은 서버의 주소와 본문으로 보낸다', async () => {
    const summary = { key: 'game', label: '게임', spaceId: null, myRole: 'approver', closed: false };
    const calls = stubServer({
      'GET /api/me': () => answer(200, ME),
      'POST /api/projects/game/owner': () => answer(200, summary),
      'POST /api/invite/accept': () => answer(200, summary),
      'POST /api/projects/game/agent-tokens': () => answer(200, { id: 9, label: '집 노트북', token: 'test-token-kim' }),
      'GET /api/projects/game/agent-tokens/9/connection': () => answer(200, { state: 'connected', lastCallAt: 5, tool: null }),
      'POST /api/projects/game/invites/3/cancel': () => answer(200, { id: 3, status: 'canceled' }),
      'PATCH /api/projects/game/people/4': () => answer(200, { id: 4 }),
      'POST /api/projects/game/people/5/remove': () => answer(204),
      'POST /api/projects/game/close': () => answer(204),
      'POST /api/projects/game/reopen': () => answer(200, { ...summary, myRole: 'owner' }),
    });
    const api = createHttpServiceApi();
    await api.account();

    expect(await api.transferOwner('game', 4, 'game')).toEqual(summary);
    await api.acceptInvite();
    await api.issueAgentToken('game', '집 노트북');
    await api.connection('game', 9);
    await expect(api.cancelInvite('game', 3)).resolves.toBeUndefined();
    await api.changeRole('game', 4, 'member');
    await expect(api.removePerson('game', 5)).resolves.toBeUndefined();
    await expect(api.closeProject('game', 'game')).resolves.toBeUndefined();
    expect(await api.reopenProject('game')).toEqual({ ...summary, myRole: 'owner' });

    expect(calls.map((c) => `${c.init.method} ${c.url} ${c.init.body ?? ''}`)).toEqual([
      'GET /api/me ',
      'POST /api/projects/game/owner {"personId":4,"typedKey":"game"}',
      'POST /api/invite/accept ',
      'POST /api/projects/game/agent-tokens {"label":"집 노트북"}',
      'GET /api/projects/game/agent-tokens/9/connection ',
      'POST /api/projects/game/invites/3/cancel ',
      'PATCH /api/projects/game/people/4 {"role":"member"}',
      'POST /api/projects/game/people/5/remove ',
      'POST /api/projects/game/close {"typedKey":"game"}',
      'POST /api/projects/game/reopen ',
    ]);
  });

  test('프로젝트를 만들 때 서버가 읽지 않는 copyFrom은 보내지 않는다', async () => {
    const calls = stubServer({
      'GET /api/me': () => answer(200, ME),
      'POST /api/projects': () => answer(200, { key: 'shop', label: '쇼핑몰', spaceId: '7', myRole: 'owner', closed: false }),
    });
    const api = createHttpServiceApi();
    await api.account();
    await api.createProject({ spaceId: '7', label: '쇼핑몰', key: 'shop', templateId: '_template', copyFrom: null });
    expect(JSON.parse(String(calls[1].init.body))).toEqual({ spaceId: '7', label: '쇼핑몰', key: 'shop', templateId: '_template' });
  });

  test('설정 저장은 PATCH에 CSRF를 넣어 보내고, 바뀐 기록은 GET으로 받는다', async () => {
    const detail = { key: 'game', label: '새 이름', spaceId: null, myRole: 'owner', closed: false, roles: [], kinds: [], createdAt: 1, updatedAt: 3 };
    const calls = stubServer({
      'GET /api/me': () => answer(200, ME),
      'PATCH /api/projects/game': () => answer(200, detail),
      'GET /api/projects/game/history': () => answer(200, [{ at: 3, by: 'kim', what: '프로젝트 이름 바꿈: "게임" → "새 이름"' }]),
    });
    const api = createHttpServiceApi();
    await api.account();
    const edit = { label: '새 이름', roles: [], kinds: [], updatedAt: 2 };
    expect(await api.saveProject('game', edit)).toEqual(detail);
    expect(await api.projectHistory('game')).toEqual([{ at: 3, by: 'kim', what: '프로젝트 이름 바꿈: "게임" → "새 이름"' }]);

    const [, save, history] = calls;
    expect(headersOf(save)).toEqual({ Accept: 'application/json', 'X-Garlic-Csrf': CSRF, 'Content-Type': 'application/json' });
    expect(JSON.parse(String(save.init.body))).toEqual(edit);
    expect(headersOf(history)).toEqual({ Accept: 'application/json' });
  });

  test('팀 지식 적기와 폐기는 서비스 주소에 CSRF를 넣어 POST로 보내고, 거절은 서버 문장 그대로 돌려준다', async () => {
    const calls = stubServer({
      'GET /api/me': () => answer(200, ME),
      'POST /api/projects/game/items': () => answer(200, { id: 21, status: 'review' }),
      'POST /api/projects/game/items/21/retire': () =>
        answer(403, { error: 'not_yours', message: '승인 전 항목은 적은 사람과 승인자, 주인만 거둔다. 적은 사람(kim)에게 말한다.' }),
    });
    const api = createHttpServiceApi();
    await api.account();
    const input = { kind: 'rule', title: 'PR은 둘이 본다', summary: '리뷰어 둘', body: '', reason: '', roles: ['common'] };
    expect(await api.addItem('game', input)).toEqual({ id: 21, status: 'review' });
    await expect(api.retireItem('game', 21, 5)).rejects.toMatchObject({
      status: 403,
      code: 'not_yours',
      message: '승인 전 항목은 적은 사람과 승인자, 주인만 거둔다. 적은 사람(kim)에게 말한다.',
    });
    const [, add, retire] = calls;
    expect(headersOf(add)).toEqual({ Accept: 'application/json', 'X-Garlic-Csrf': CSRF, 'Content-Type': 'application/json' });
    expect(JSON.parse(String(add.init.body))).toEqual(input);
    expect(JSON.parse(String(retire.init.body))).toEqual({ updatedAt: 5 });
  });

  test('서버에 아직 없는 기능은 보내지 않고 501(not_on_server)로 거절한다', async () => {
    const calls = stubServer({});
    const api = createHttpServiceApi();
    expect([...api.missing].sort()).toEqual(['copyFrom', 'weekly']);
    await expect(api.weekly('game')).rejects.toMatchObject({ status: 501, code: 'not_on_server' });
    await expect(api.createProject({ spaceId: '7', label: 'a', key: 'a', templateId: '_template', copyFrom: 'game' })).rejects.toMatchObject({ status: 501 });
    expect(calls).toEqual([]);
  });
});

describe('승인, 팀 지식, 작업 기록', () => {
  test('프로젝트 주소 아래로 쿠키만 써서 부르고, 고른 조건만 주소 뒤에 붙이며, 바꾸는 요청에만 CSRF를 넣는다', async () => {
    const empty = { total: 0, offset: 0, limit: 20, items: [] };
    const calls = stubServer({
      'GET /api/me': () => answer(200, ME),
      'GET /api/projects/game/reviews': () => answer(200, { waiting: { count: 0, oldestCreatedAt: null }, items: [] }),
      'GET /api/projects/game/items?status=valid&role=backend&q=%ED%86%A0%ED%81%B0+%26+%EA%B0%B1%EC%8B%A0&offset=0&limit=20': () =>
        answer(200, empty),
      'GET /api/projects/game/items': () => answer(200, empty),
      'GET /api/projects/game/items/14': () => answer(200, { id: 14 }),
      'POST /api/projects/game/items/14/approve': () => answer(200, { id: 14, status: 'valid', retired: 3 }),
      'POST /api/projects/game/items/15/reject': () => answer(200, { id: 15, status: 'retired' }),
      'PATCH /api/projects/game/items/16': () => answer(200, { id: 16 }),
      'GET /api/projects/game/claims': () => answer(200, { items: [] }),
      'POST /api/projects/game/claims/7/release': () => answer(200, { id: 7, status: 'released' }),
      'GET /api/projects/game/logs?role=frontend': () => answer(200, empty),
    });
    const api = createHttpServiceApi();
    await api.account();

    await api.reviews('game');
    await api.items('game', { status: 'valid', kind: undefined, role: 'backend', q: '토큰 & 갱신', offset: 0, limit: 20 });
    await api.items('game', { q: '' });
    await api.item('game', 14);
    await expect(api.approveItem('game', 14, 1794000000000)).resolves.toBeUndefined();
    await expect(api.rejectItem('game', 15, 1794000000001)).resolves.toBeUndefined();
    await expect(api.editItem('game', 16, { title: '제목', summary: '요약', roles: ['common'], updatedAt: 1794000000002 })).resolves.toBeUndefined();
    await api.claims('game');
    await expect(api.releaseClaim('game', 7)).resolves.toBeUndefined();
    await api.logs('game', { role: 'frontend', q: undefined });

    expect(calls.slice(1).map((c) => `${c.init.method} ${c.url} ${c.init.body ?? ''}`)).toEqual([
      'GET /api/projects/game/reviews ',
      'GET /api/projects/game/items?status=valid&role=backend&q=%ED%86%A0%ED%81%B0+%26+%EA%B0%B1%EC%8B%A0&offset=0&limit=20 ',
      'GET /api/projects/game/items ',
      'GET /api/projects/game/items/14 ',
      'POST /api/projects/game/items/14/approve {"updatedAt":1794000000000}',
      'POST /api/projects/game/items/15/reject {"updatedAt":1794000000001}',
      'PATCH /api/projects/game/items/16 {"title":"제목","summary":"요약","roles":["common"],"updatedAt":1794000000002}',
      'GET /api/projects/game/claims ',
      'POST /api/projects/game/claims/7/release ',
      'GET /api/projects/game/logs?role=frontend ',
    ]);
    for (const call of calls.slice(1)) {
      expect(call.init.credentials).toBe('same-origin');
      expect(call.init.cache).toBe('no-store');
      expect(headersOf(call)).not.toHaveProperty('Authorization');
      if (call.init.method === 'GET') expect(headersOf(call)).toEqual({ Accept: 'application/json' });
      else expect(headersOf(call)['X-Garlic-Csrf']).toBe(CSRF);
    }
  });

  test('팀원이 바꾸기를 부르면 서버의 403(approver_only) 문장을 그대로 던진다', async () => {
    const refusal = { error: 'approver_only', message: '팀원은 읽기만 해요. 승인과 반려는 승인자나 주인에게 부탁해 주세요.' };
    stubServer({
      'GET /api/me': () => answer(200, ME),
      'POST /api/projects/game/items/14/approve': () => answer(403, refusal),
    });
    const api = createHttpServiceApi();
    await api.account();
    await expect(api.approveItem('game', 14, 1)).rejects.toMatchObject({ name: 'ApiError', status: 403, code: 'approver_only', message: refusal.message });
  });

  test('약속한 모양이 아닌 거절도 상태 코드는 지킨다', async () => {
    stubServer({ 'GET /api/projects/game/reviews': () => new Response('Bad Gateway', { status: 502 }) });
    const error = await createHttpServiceApi()
      .reviews('game')
      .catch((caught: unknown) => caught);
    expect(error).toMatchObject({ status: 502, code: 'unknown' });
    expect((error as Error).message).toContain('HTTP 502');
  });

  test('서버에 닿지 못하면 status 0으로 던진다', async () => {
    stubServer({
      'GET /api/projects/game/logs': () => {
        throw new TypeError('Failed to fetch');
      },
    });
    await expect(createHttpServiceApi().logs('game', {})).rejects.toMatchObject({ status: 0, code: 'unreachable' });
  });
});

describe('할 일(FT-25)', () => {
  test('목록은 상태를 쉼표로 묶고 담당자를 하나씩 묻고, 바꾸는 요청은 읽었을 때의 updatedAt을 CSRF와 같이 보낸다', async () => {
    const task = { id: 3, title: '검색', updatedAt: 10 };
    const calls = stubServer({
      'GET /api/me': () => answer(200, ME),
      'GET /api/projects/game/tasks?status=done,dropped&assignee=%EA%B9%80&assignee=lee&unassigned=true': () =>
        answer(200, { me: 'kim', canManage: true, people: [], total: 0, tasks: [] }),
      'GET /api/projects/game/tasks': () => answer(200, { me: 'kim', canManage: true, people: [], total: 0, tasks: [] }),
      'POST /api/projects/game/tasks': () => answer(200, task),
      'POST /api/projects/game/tasks/3/take': () => answer(200, task),
      'POST /api/projects/game/tasks/3/release': () => answer(200, task),
      'POST /api/projects/game/tasks/3/done': () => answer(200, task),
      'POST /api/projects/game/tasks/3/drop': () => answer(200, task),
      'POST /api/projects/game/tasks/3/dates': () => answer(200, task),
    });
    const api = createHttpServiceApi();
    await api.account();

    await api.tasks('game', { status: ['done', 'dropped'], assignees: ['김', 'lee'], unassigned: true });
    await api.tasks('game');
    await api.createTask('game', { title: '검색', body: '', role: null, startOn: null, dueOn: '2026-12-01' });
    await api.takeTask('game', 3, 10);
    await api.releaseTask('game', 3, 11);
    await api.finishTask('game', 3, 12);
    await api.dropTask('game', 3, 13);
    await api.changeTaskDates('game', 3, { startOn: '2026-12-08', dueOn: null }, 14);

    expect(JSON.parse(String(calls[3].init.body))).toEqual({ title: '검색', body: '', role: null, startOn: null, dueOn: '2026-12-01' });
    expect(calls.slice(4).map((c) => JSON.parse(String(c.init.body)))).toEqual([
      { updatedAt: 10 },
      { updatedAt: 11 },
      { updatedAt: 12 },
      { updatedAt: 13 },
      { startOn: '2026-12-08', dueOn: null, updatedAt: 14 },
    ]);
    for (const call of calls.slice(3)) expect(headersOf(call)['X-Garlic-Csrf']).toBe(CSRF);
  });
});

describe('에이전트 로그인', () => {
  test('동의 요청, 붙이기, 거절, 연결 목록, 끊기, 바깥 서비스 연결 시작을 서버의 주소로 보내고 바꾸는 요청에만 CSRF를 넣는다', async () => {
    const view = { clientName: 'Claude Code', redirectHost: 'localhost', redirectUri: 'http://localhost:1/callback', project: 'game', projectLabel: '게임', scope: 'mcp', name: 'kim', role: 'owner', logins: 0, loginLimit: 10, expiresAt: 1, hostedService: null, needsStart: false };
    const calls = stubServer({
      'GET /api/me': () => answer(200, ME),
      'GET /api/agent-login/requests/test%2Frequest': () => answer(200, view),
      'POST /api/agent-login/requests/test%2Frequest/approve': () => answer(200, { redirectTo: 'http://localhost:1/callback?code=test-code' }),
      'POST /api/agent-login/requests/test-request/deny': () => answer(200, { redirectTo: 'http://localhost:1/callback?error=access_denied' }),
      'GET /api/projects/game/agent-logins': () => answer(200, []),
      'POST /api/projects/game/agent-logins/7/revoke': () => answer(204),
      'POST /api/projects/game/agent-logins/hosted-start/claude': () => answer(200, { service: 'claude', expiresAt: 5 }),
    });
    const api = createHttpServiceApi();
    await api.account();

    expect(await api.agentLoginRequest('test/request')).toEqual(view);
    expect(await api.approveAgentLogin('test/request')).toEqual({ redirectTo: 'http://localhost:1/callback?code=test-code' });
    expect(await api.denyAgentLogin('test-request')).toEqual({ redirectTo: 'http://localhost:1/callback?error=access_denied' });
    expect(await api.agentLogins('game')).toEqual([]);
    await api.revokeAgentLogin('game', 7);
    expect(await api.startHostedLogin('game', 'claude')).toEqual({ service: 'claude', expiresAt: 5 });

    for (const call of calls.slice(1)) {
      expect(call.init.credentials).toBe('same-origin');
      if (call.init.method === 'GET') expect(headersOf(call)).not.toHaveProperty('X-Garlic-Csrf');
      else expect(headersOf(call)['X-Garlic-Csrf']).toBe(CSRF);
    }
  });
});

describe('세팅 새 버전', () => {
  test('프로젝트의 새 버전 목록을 GET으로 받는다', async () => {
    const body = { items: [{ itemId: 9, pinned: '0.6.15', latest: '0.7.0', notesUrl: 'https://github.com/acme/skill/releases/tag/v0.7.0' }] };
    const calls = stubServer({
      'GET /api/me': () => answer(200, ME),
      'GET /api/projects/game/setting-versions': () => answer(200, body),
    });
    const api = createHttpServiceApi();
    await api.account();
    expect(await api.settingVersions('game')).toEqual(body);
    expect(calls[1].url).toBe('/api/projects/game/setting-versions');
    expect(calls[1].init.method).toBe('GET');
  });
});

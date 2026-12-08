import { act, screen, waitFor, within } from '@testing-library/react';
import { afterEach, describe, expect, test, vi } from 'vitest';
import { browser } from './agentLogin';
import { ApiError } from '../data/api';
import { createHttpServiceApi } from '../data/http';
import { createServiceMock } from '../data/mock';
import { openAt, openWith } from '../app/testing';


function stubAssign() {
  return vi.spyOn(browser, 'assign').mockImplementation(() => {});
}

async function armedApprove() {
  const button = await screen.findByRole('button', { name: '붙이기' });
  await waitFor(() => expect(button).toBeEnabled(), { timeout: 2000 });
  return button;
}

describe('동의 화면(가짜 구현)', () => {
  test('로그인하지 않았으면 로그인으로 갔다가 돌아오고, 그 프로젝트에 자리가 없으면(403) 서버 문장이 나온다', async () => {
    const { user } = openAt('/connect-agent?request=mock-request', 'new');

    await screen.findByRole('link', { name: 'Google 계정으로 계속' });
    expect(window.location.pathname).toBe('/login');
    expect(new URLSearchParams(window.location.search).get('next')).toBe('/connect-agent?request=mock-request');
    await user.click(screen.getByRole('link', { name: 'Google 계정으로 계속' }));

    expect(await screen.findByRole('heading', { level: 1, name: '에이전트를 붙일 수 없어요' })).toBeInTheDocument();
    expect(window.location.pathname + window.location.search).toBe('/connect-agent?request=mock-request');
    expect(screen.getByRole('alert')).toHaveTextContent(
      "프로젝트 'game'에 자리가 없어서 에이전트를 붙일 수 없어요. 프로젝트 주인에게 초대를 받거나, 에이전트의 MCP 주소를 확인해 주세요.",
    );
    expect(screen.queryByRole('button', { name: '붙이기' })).not.toBeInTheDocument();
    expect(screen.getByRole('link', { name: '내 프로젝트로' })).toHaveAttribute('href', '/projects');
  });

  test('붙일 프로그램, 돌아갈 곳, 프로젝트, 내 이름, 할 수 있는 일을 보이고, 붙이면 에이전트로 옮겨 간다', async () => {
    const assign = stubAssign();
    const { api, user } = openAt('/connect-agent?request=mock-request', 'owner');

    const heading = await screen.findByRole('heading', { level: 1, name: '에이전트를 게임 프로젝트에 붙일까요?' });
    expect(heading).toHaveFocus();
    const facts = screen.getByLabelText('붙일 에이전트');
    expect(within(facts).getByText('Claude Code')).toBeInTheDocument();
    expect(within(facts).getByText('스스로 적은 이름이라 확인하지 않았어요')).toBeInTheDocument();
    expect(within(facts).getByText('이 컴퓨터의 프로그램')).toBeInTheDocument();
    expect(within(facts).getByText('http://localhost:53682/callback')).toBeInTheDocument();
    expect(within(facts).getByText('game')).toBeInTheDocument();
    expect(within(facts).getByText('lee')).toBeInTheDocument();
    expect(within(facts).getByText('팀 정보를 읽고 제안하고 작업 중 표시를 걸어요')).toBeInTheDocument();
    expect(within(facts).getByText('2개 / 10개까지')).toBeInTheDocument();
    expect(screen.getByRole('note')).toHaveTextContent('직접 시작한 로그인이 아니면 거절해 주세요. 남이 보낸 링크로 이 화면에 왔다면 붙이지 마세요.');

    await user.click(await armedApprove());

    expect(await screen.findByRole('status')).toHaveTextContent('붙였어요. 에이전트로 돌아가요. 이 창은 닫아도 돼요.');
    expect(assign).toHaveBeenCalledTimes(1);
    const to = new URL(assign.mock.calls[0][0]);
    expect(to.origin + to.pathname).toBe('http://localhost:53682/callback');
    expect(to.searchParams.get('code')).toBe('fake-code');
    expect(to.searchParams.get('state')).toBe('mock-state-1');
    expect(screen.queryByRole('button', { name: '붙이기' })).not.toBeInTheDocument();
    expect((await api.agentLogins('game')).filter((l) => l.mine)).toHaveLength(3);
    await expect(api.agentLoginRequest('mock-request')).rejects.toMatchObject({ status: 404 });
  });

  test('거절하면 error=access_denied를 붙인 주소로 옮겨 간다', async () => {
    const assign = stubAssign();
    const { user } = openAt('/connect-agent?request=mock-hook', 'owner');

    const facts = await screen.findByLabelText('붙일 에이전트');
    expect(within(facts).getByText('파일 수정 전 훅이 작업 중 표시만 확인해요')).toBeInTheDocument();
    await user.click(screen.getByRole('button', { name: '거절' }));

    expect(await screen.findByRole('status')).toHaveTextContent('거절했어요. 에이전트로 돌아가요. 이 창은 닫아도 돼요.');
    const to = new URL(assign.mock.calls[0][0]);
    expect(to.origin).toBe('http://127.0.0.1:47123');
    expect(to.searchParams.get('error')).toBe('access_denied');
    expect(to.searchParams.get('state')).toBe('mock-state-2');
  });

  test('Cursor 클라우드 에이전트면 그렇다고 보이고, 붙이면 Cursor로 옮겨 간다', async () => {
    const cursor = 'https://www.cursor.com/agents/mcp/oauth/callback';
    const assign = stubAssign();
    const api = createServiceMock({ scenario: 'owner', delayMs: 0 });
    const asked = await api.agentLoginRequest('mock-request');
    api.agentLoginRequest = async () => ({ ...asked, clientName: 'Cursor', redirectHost: 'www.cursor.com', redirectUri: cursor, hostedService: 'cursor' });
    api.approveAgentLogin = async () => ({ redirectTo: `${cursor}?code=test-code&state=test-state` });
    const user = openWith('/connect-agent?request=mock-request', api);

    const facts = await screen.findByLabelText('붙일 에이전트');
    expect(within(facts).getByText('Cursor(Grok Build) 클라우드')).toBeInTheDocument();
    expect(within(facts).getByText(cursor)).toBeInTheDocument();
    expect(screen.getByText('이 에이전트는 Cursor 서버에서 돌아요. cursor.com/agents에서 직접 Garlic을 연결했을 때만 붙여 주세요.')).toBeInTheDocument();
    await user.click(await armedApprove());

    expect(await screen.findByRole('status')).toHaveTextContent('붙였어요. 에이전트로 돌아가요. 이 창은 닫아도 돼요.');
    expect(assign).toHaveBeenCalledWith(`${cursor}?code=test-code&state=test-state`);
  });

  test.each([
    ['mock-cursor', 'Cursor', 'Cursor(Grok Build) 클라우드', 'cursor.com/agents'],
    ['mock-claude', 'Claude', 'Claude(claude.ai)', 'claude.ai 설정의 커넥터'],
  ])('%s: 연결 시작을 누르지 않았으면 붙이기 대신 연결 화면에서 시작한 뒤 그 서비스에서 다시 연결하라고 안내한다', async (id, label, where, place) => {
    const api = createServiceMock({ scenario: 'owner', delayMs: 0 });
    openWith(`/connect-agent?request=${id}`, api);

    const facts = await screen.findByLabelText('붙일 에이전트');
    expect(within(facts).getByText(where)).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: '붙이기' })).not.toBeInTheDocument();
    const notStarted = screen.getByRole('link', { name: '에이전트 연결 화면' }).closest('.callout');
    expect(notStarted).toHaveTextContent(
      `${label} 연결은 에이전트 연결 화면에서 '${label} 연결 시작'을 누른 뒤 10분 안에 ${label}에서 시작한 로그인만 붙일 수 있어요. 직접 시작했다면 이 화면은 거절하고, '${label} 연결 시작'을 누른 다음 ${place}에서 다시 연결해 주세요. 받은 링크를 다시 열지 마세요.`,
    );
    expect(screen.getByRole('link', { name: '에이전트 연결 화면' })).toHaveAttribute('href', '/p/game/connect');
    expect(screen.getByRole('button', { name: '거절' })).toBeEnabled();
    await expect(api.approveAgentLogin(id)).rejects.toMatchObject({ status: 403, code: 'hosted_not_started' });
  });

  test('Claude 연결 시작을 누른 뒤에 시작한 로그인은 붙이고 claude.ai로 돌아간다', async () => {
    const assign = stubAssign();
    const api = createServiceMock({ scenario: 'owner', delayMs: 0 });
    await api.startHostedLogin('game', 'claude');
    const ask = api.agentLoginRequest;
    api.agentLoginRequest = async (id) => ({ ...(await ask(id)), needsStart: false });
    api.approveAgentLogin = async () => ({ redirectTo: 'https://claude.ai/api/mcp/auth_callback?code=test-code&state=s' });
    const user = openWith('/connect-agent?request=mock-claude', api);

    expect(await screen.findByText('이 에이전트는 Claude 서버에서 돌아요. claude.ai 설정의 커넥터에서 직접 Garlic을 연결했을 때만 붙여 주세요.')).toBeInTheDocument();
    await user.click(await armedApprove());

    expect(assign).toHaveBeenCalledWith('https://claude.ai/api/mcp/auth_callback?code=test-code&state=s');
  });

  test('붙이는 사이에 연결 시작이 끝났으면 화면을 닫지 않고 시작 안내로 바꾼다', async () => {
    const api = createServiceMock({ scenario: 'owner', delayMs: 0 });
    const ask = api.agentLoginRequest;
    api.agentLoginRequest = async (id) => ({ ...(await ask(id)), needsStart: false });
    api.approveAgentLogin = async () => {
      api.agentLoginRequest = ask;
      throw new ApiError(403, 'hosted_not_started', '시작 표시가 끝났어요.');
    };
    const user = openWith('/connect-agent?request=mock-cursor', api);

    await user.click(await armedApprove());

    expect(await screen.findByRole('link', { name: '에이전트 연결 화면' })).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: '붙이기' })).not.toBeInTheDocument();
    expect(screen.getByRole('button', { name: '거절' })).toBeEnabled();
  });

  test('붙이는 사이에 연결 시작이 끝났는데 다시 불러오기도 실패하면 붙이기를 숨기고 시작 안내를 보인다', async () => {
    const api = createServiceMock({ scenario: 'owner', delayMs: 0 });
    const ask = api.agentLoginRequest;
    api.agentLoginRequest = async (id) => ({ ...(await ask(id)), needsStart: false });
    api.approveAgentLogin = async () => {
      api.agentLoginRequest = async () => {
        throw new ApiError(0, 'network', '연결이 끊겼어요.');
      };
      throw new ApiError(403, 'hosted_not_started', '시작 표시가 끝났어요.');
    };
    const user = openWith('/connect-agent?request=mock-cursor', api);

    await user.click(await armedApprove());

    expect(await screen.findByRole('link', { name: '에이전트 연결 화면' })).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: '붙이기' })).not.toBeInTheDocument();
  });

  test('답의 redirectTo가 이 컴퓨터의 프로그램이나 Claude, Cursor 클라우드가 아니면 옮겨 가지 않고 이유를 보인다', async () => {
    const assign = stubAssign();
    const api = createServiceMock({ scenario: 'owner', delayMs: 0 });
    api.approveAgentLogin = async () => ({ redirectTo: 'https://evil.example/callback?code=test-code' });
    const user = openWith('/connect-agent?request=mock-request', api);

    await user.click(await armedApprove());

    expect(await screen.findByText('돌아갈 주소가 이 컴퓨터의 프로그램이나 Claude, Cursor 클라우드가 아니라서 옮겨 가지 않았어요. 에이전트에서 다시 로그인해 주세요.')).toHaveAttribute(
      'role',
      'alert',
    );
    expect(assign).not.toHaveBeenCalled();
    expect(screen.queryByRole('button', { name: '붙이기' })).not.toBeInTheDocument();
    expect(screen.queryByRole('status')).not.toBeInTheDocument();
  });

  test('없거나 10분이 지난 요청(404)이면 서버 문장이 나온다', async () => {
    openAt('/connect-agent?request=test-unknown', 'owner');
    expect(await screen.findByRole('heading', { level: 1, name: '로그인 요청을 찾지 못했어요' })).toBeInTheDocument();
    expect(screen.getByRole('alert')).toHaveTextContent('로그인 요청을 찾지 못했어요. 10분이 지났거나 이미 처리했어요. 에이전트에서 다시 로그인해 주세요.');
    expect(screen.queryByRole('button', { name: '붙이기' })).not.toBeInTheDocument();
  });

  test('주소에 요청 값이 없으면 서버에 묻지 않고 다시 로그인하라고 한다', async () => {
    const api = createServiceMock({ scenario: 'owner', delayMs: 0 });
    const asked = vi.spyOn(api, 'agentLoginRequest');
    openWith('/connect-agent', api);
    expect(await screen.findByRole('heading', { level: 1, name: '로그인 요청이 없어요' })).toBeInTheDocument();
    expect(screen.getByRole('alert')).toHaveTextContent('주소에 로그인 요청 값이 없어요. 에이전트에서 다시 로그인해 주세요.');
    expect(asked).not.toHaveBeenCalled();
  });
});


const NOW = Date.now();

const ME = {
  me: { name: 'kim', email: 'kim@garlic.test' },
  spaces: [{ id: '7', kind: 'personal', name: '개인 공간' }],
  projects: [{ key: 'game', label: '게임', spaceId: null, myRole: 'member', closed: false }],
  csrf: 'test-csrf-kim',
};

const VIEW = {
  clientName: 'Claude Code',
  redirectHost: 'localhost',
  redirectUri: 'http://localhost:53682/callback',
  project: 'game',
  projectLabel: '게임',
  scope: 'mcp',
  name: 'kim',
  role: 'member',
  logins: 9,
  loginLimit: 10,
  expiresAt: NOW + 600_000,
};

function json(status: number, body: unknown): Response {
  return new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json' } });
}

function stubServer(routes: Record<string, () => Response>) {
  const calls: { key: string; init: RequestInit }[] = [];
  vi.stubGlobal(
    'fetch',
    vi.fn(async (url: string, init: RequestInit) => {
      const key = `${init.method} ${url}`;
      calls.push({ key, init });
      const route = routes[key];
      if (!route) return json(404, { error: 'not_found', message: `시험에서 정하지 않은 주소다: ${key}` });
      return route();
    }),
  );
  return calls;
}

afterEach(() => {
  vi.unstubAllGlobals();
});

describe('동의 화면(진짜 구현)', () => {
  test('붙이기는 CSRF 헤더와 세션 쿠키로 보내고, 409(too_many_logins)면 서버 문장과 에이전트 연결 화면으로 가는 링크를 보인다', async () => {
    const assign = stubAssign();
    const calls = stubServer({
      'GET /api/me': () => json(200, ME),
      'GET /api/agent-login/requests/test-request-1': () => json(200, VIEW),
      'POST /api/agent-login/requests/test-request-1/approve': () =>
        json(409, {
          error: 'too_many_logins',
          message: '이 프로젝트에 붙인 에이전트가 10개라 더 붙이지 못한다. 에이전트 연결 화면에서 안 쓰는 연결을 끊고 다시 한다.',
        }),
    });
    const user = openWith('/connect-agent?request=test-request-1', createHttpServiceApi());

    await user.click(await armedApprove());

    expect(
      await screen.findByText('이 프로젝트에 붙인 에이전트가 10개라 더 붙이지 못한다. 에이전트 연결 화면에서 안 쓰는 연결을 끊고 다시 한다.'),
    ).toHaveAttribute('role', 'alert');
    expect(screen.getByRole('link', { name: '에이전트 연결 화면' })).toHaveAttribute('href', '/p/game/connect');
    expect(assign).not.toHaveBeenCalled();
    await waitFor(() => expect(screen.getByRole('button', { name: '붙이기' })).toBeEnabled());

    const approve = calls.find((c) => c.key === 'POST /api/agent-login/requests/test-request-1/approve')!;
    expect(approve.init.credentials).toBe('same-origin');
    expect(approve.init.headers).toMatchObject({ 'X-Garlic-Csrf': 'test-csrf-kim' });
    expect(approve.init.headers).not.toHaveProperty('Authorization');
  });

  test('남이 보낸 링크나 끝난 요청(404)이면 서버 문장이 나오고 붙이기 단추가 없다', async () => {
    stubServer({
      'GET /api/me': () => json(200, ME),
      'GET /api/agent-login/requests/test-request-2': () =>
        json(404, { error: 'not_found', message: '로그인 요청을 찾지 못했다. 10분이 지났거나 이미 처리했다. 에이전트에서 다시 로그인한다.' }),
    });
    openWith('/connect-agent?request=test-request-2', createHttpServiceApi());
    expect(await screen.findByRole('heading', { level: 1, name: '로그인 요청을 찾지 못했어요' })).toBeInTheDocument();
    expect(screen.getByRole('alert')).toHaveTextContent('로그인 요청을 찾지 못했다. 10분이 지났거나 이미 처리했다. 에이전트에서 다시 로그인한다.');
    expect(screen.queryByRole('button', { name: '붙이기' })).not.toBeInTheDocument();
  });

  test('붙인 연결이 이미 최대면 붙이기를 끄고 끊으라고 미리 알린다', async () => {
    stubServer({
      'GET /api/me': () => json(200, ME),
      'GET /api/agent-login/requests/test-request-3': () => json(200, { ...VIEW, logins: 10 }),
    });
    openWith('/connect-agent?request=test-request-3', createHttpServiceApi());
    expect(await screen.findByText(/^이미 10개를 붙여서 더 붙이지 못해요\./)).toBeInTheDocument();
    expect(screen.getByRole('button', { name: '붙이기' })).toBeDisabled();
    expect(screen.getByRole('button', { name: '거절' })).toBeEnabled();
  });
});

describe('붙이기 단추 잠금', () => {
  const WAIT = '이 창을 보고 있으면 잠시 뒤에 붙이기를 누를 수 있어요. 다른 창으로 옮기면 다시 꺼져요.';

  afterEach(() => {
    vi.useRealTimers();
  });

  async function flush() {
    for (let i = 0; i < 10; i += 1) await act(async () => {});
  }

  async function tick(ms: number) {
    await act(async () => {
      await vi.advanceTimersByTimeAsync(ms);
    });
  }

  function open(focused: boolean) {
    vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout'] });
    const hasFocus = vi.spyOn(document, 'hasFocus').mockReturnValue(focused);
    openAt('/connect-agent?request=mock-request', 'owner');
    return hasFocus;
  }

  test('화면이 뜨고 0.7초가 지나야 붙이기가 켜지고, 그 전에는 이유를 알린다. 거절은 바로 눌린다', async () => {
    open(true);
    await flush();
    const approve = screen.getByRole('button', { name: '붙이기' });
    expect(approve).toBeDisabled();
    expect(approve).toHaveAccessibleDescription(WAIT);
    expect(screen.getByRole('button', { name: '거절' })).toBeEnabled();

    await tick(699);
    expect(approve).toBeDisabled();
    await tick(1);
    expect(approve).toBeEnabled();
    expect(approve).not.toHaveAttribute('aria-describedby');
    expect(screen.queryByText(WAIT)).not.toBeInTheDocument();
  });

  test('창이 포커스를 잃으면 바로 끄고, 돌아오면 다시 0.7초 뒤에 켠다', async () => {
    const hasFocus = open(true);
    await flush();
    await tick(700);
    const approve = screen.getByRole('button', { name: '붙이기' });
    expect(approve).toBeEnabled();

    hasFocus.mockReturnValue(false);
    act(() => {
      window.dispatchEvent(new Event('blur'));
    });
    expect(approve).toBeDisabled();
    expect(approve).toHaveAccessibleDescription(WAIT);

    hasFocus.mockReturnValue(true);
    act(() => {
      window.dispatchEvent(new Event('focus'));
    });
    await tick(699);
    expect(approve).toBeDisabled();
    await tick(1);
    expect(approve).toBeEnabled();
  });

  test('창에 포커스가 없거나 화면이 가려져 있으면 시간이 지나도 켜지지 않는다', async () => {
    const hasFocus = open(false);
    await flush();
    const approve = screen.getByRole('button', { name: '붙이기' });
    await tick(5000);
    expect(approve).toBeDisabled();

    hasFocus.mockReturnValue(true);
    act(() => {
      window.dispatchEvent(new Event('focus'));
    });
    await tick(700);
    expect(approve).toBeEnabled();

    const visibility = vi.spyOn(document, 'visibilityState', 'get').mockReturnValue('hidden');
    act(() => {
      document.dispatchEvent(new Event('visibilitychange'));
    });
    expect(approve).toBeDisabled();
    await tick(5000);
    expect(approve).toBeDisabled();

    visibility.mockReturnValue('visible');
    act(() => {
      document.dispatchEvent(new Event('visibilitychange'));
    });
    await tick(700);
    expect(approve).toBeEnabled();
  });
});

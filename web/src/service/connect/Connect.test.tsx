import { screen, waitFor, within } from '@testing-library/react';
import { describe, expect, test } from 'vitest';
import { createServiceMock } from '../data/mock';
import { openAt, openWith } from '../app/testing';


describe('에이전트 토큰', () => {
  test('이름표가 비면 서버에 묻지 않고 이유를 보이고, 적으면 그 이름표로 받는다', async () => {
    const api = createServiceMock({ scenario: 'owner', delayMs: 0 });
    const user = openWith('/p/game/connect', api);
    expect(
      await screen.findByText(
        /^컴퓨터나 클라우드 환경마다 토큰을 하나씩 받아요\. 같은 컴퓨터의 Claude Code와 Codex는 이 토큰 하나를 같이 쓰고, 어느 도구가 했는지는 서버가 따로 적어요\. 이 프로젝트에 한 사람이 5개까지 둬요\. 내 토큰: 1개$/,
      ),
    ).toBeInTheDocument();
    const repoSetup = screen.getByText('새 저장소에 처음 붙일 때').closest('details');
    expect(repoSetup).not.toBeNull();
    expect(repoSetup).not.toHaveAttribute('open');
    expect(screen.getByRole('group', { name: '쓰는 도구' }).closest('details')).toBe(repoSetup);

    await user.click(screen.getByRole('button', { name: '토큰 발급' }));
    expect(screen.getByText('이름표가 비어 있어요. 어느 컴퓨터에 넣을 토큰인지 적어 주세요. 예: 집 노트북')).toHaveAttribute('role', 'alert');
    expect(screen.getByLabelText('이름표(이 토큰을 넣을 컴퓨터)')).toHaveFocus();

    await user.type(screen.getByLabelText('이름표(이 토큰을 넣을 컴퓨터)'), '집 노트북');
    await user.click(screen.getByRole('button', { name: '토큰 발급' }));
    expect(await screen.findByLabelText<HTMLTextAreaElement>('집 노트북')).toHaveAttribute('readonly');
    expect(screen.getByText(/^이 쪽을 떠나면 토큰을 다시 볼 수 없어요\./)).toBeInTheDocument();
  });

  test('내 토큰이 다섯 개면 발급 단추가 꺼지고 팀원 화면에서 폐기하라고 알린다', async () => {
    const api = createServiceMock({ scenario: 'owner', delayMs: 0 });
    for (const label of ['노트북 2', '노트북 3', '노트북 4', '노트북 5']) await api.issueAgentToken('game', label);
    await expect(api.issueAgentToken('game', '노트북 6')).rejects.toMatchObject({ status: 409, code: 'too_many_tokens' });

    openWith('/p/game/connect', api);
    const full = await screen.findByText(/^내 토큰이 5개라 더 받을 수 없어요\./);
    expect(full).toHaveTextContent('내 토큰이 5개라 더 받을 수 없어요. 안 쓰는 컴퓨터의 토큰을 팀원 화면에서 폐기한 뒤 받아 주세요.');
    expect(screen.getByRole('button', { name: '토큰 발급' })).toBeDisabled();
    expect(within(full).getByRole('link', { name: '팀원 화면' })).toHaveAttribute('href', '/p/game/team');
  });
});

describe('쓰는 도구', () => {
  test('세 도구 모두 고를 수 있고, 고른 도구의 설정 파일과 볼 곳이 나온다', async () => {
    const api = createServiceMock({ scenario: 'owner', delayMs: 0 });
    const user = openWith('/p/game/connect', api);
    await screen.findByText(/내 토큰: 1개$/);

    expect(screen.getByRole('radio', { name: 'Claude Code' })).toBeChecked();
    expect(screen.queryByText(/준비 중/)).not.toBeInTheDocument();
    expect(screen.getByLabelText('.mcp.json').textContent).not.toContain('Authorization');

    await user.click(screen.getByRole('radio', { name: 'Codex' }));
    const toml = screen.getByLabelText('.codex/config.toml');
    expect(toml).toHaveTextContent('[mcp_servers.garlic]');
    expect(toml).toHaveTextContent(/url = "http:\/\/[^"]+\/p\/game\/mcp"/);
    expect(toml.textContent).not.toContain('bearer_token');
    expect(screen.queryByLabelText('.mcp.json')).not.toBeInTheDocument();
    expect(screen.getByRole('note')).toHaveTextContent(/^Codex에는 Garlic 플러그인이 없어요\./);
    expect(screen.getByText(/^2026-11-18에 Codex 0\.170\.0으로 붙여/)).toBeInTheDocument();

    await user.click(screen.getByRole('radio', { name: 'Gemini CLI' }));
    const settings = screen.getByLabelText('.gemini/settings.json');
    expect(settings).toHaveTextContent(/"httpUrl": "http:\/\/[^"]+\/p\/game\/mcp"/);
    expect(settings.textContent).not.toContain('Authorization');
    expect(screen.getByText(/^문서로만 맞췄고 실제로 붙여 보지 않았어요/)).toBeInTheDocument();

    expect(screen.getByRole('button', { name: '토큰 발급' })).toBeEnabled();
    expect(screen.getByLabelText('환경 변수')).toHaveTextContent('export GARLIC_TOKEN="발급한_토큰"');
    expect(screen.getByLabelText('Claude Code를 토큰으로 붙이기')).toHaveTextContent(
      /^claude mcp add --scope local --transport http garlic http:\/\/[^ ]+\/p\/game\/mcp --header 'Authorization: Bearer \$\{GARLIC_TOKEN\}'$/,
    );
    expect(screen.getByLabelText('Codex를 토큰으로 붙이기')).toHaveTextContent(
      `codex -c 'mcp_servers.garlic.bearer_token_env_var="GARLIC_TOKEN"'`,
    );
  });
});

describe('로그인으로 붙기', () => {
  test('맨 위에 도구마다 로그인을 시작하는 곳을 보이고, 토큰 칸은 사람 없이 도는 에이전트용으로 아래에 둔다', async () => {
    openAt('/p/game/connect', 'owner');
    const login = await screen.findByRole('region', { name: '로그인으로 붙기' });
    const how = within(login).getByLabelText('도구마다 로그인을 시작하는 곳');
    expect(how).toHaveTextContent('/mcp를 열고 garlic을 골라 로그인해 주세요');
    expect(how).toHaveTextContent('터미널에서 codex mcp login garlic을 돌려 주세요');
    expect(how).toHaveTextContent('/mcp auth garlic을 열어 주세요');
    expect(login).toHaveTextContent('저장소의 .mcp.json에 Authorization 헤더가 없어야 로그인으로 붙어요.');

    const token = screen.getByRole('region', { name: '사람 없이 도는 에이전트용 토큰' });
    expect(within(token).getByRole('button', { name: '토큰 발급' })).toBeInTheDocument();
    expect(login.compareDocumentPosition(token) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
  });

  test('맨 위의 Claude에 연결은 시작 단추, 커넥터 주소, claude.ai에서 할 일, Claude Code 명령을 순서대로 보인다', async () => {
    openAt('/p/game/connect', 'owner');
    const claude = await screen.findByRole('region', { name: 'Claude에 연결' });
    const login = screen.getByRole('region', { name: '로그인으로 붙기' });
    expect(claude.compareDocumentPosition(login) & Node.DOCUMENT_POSITION_FOLLOWING).toBeTruthy();
    const steps = within(claude).getAllByRole('heading', { level: 3 }).map((h) => h.textContent);
    expect(steps).toEqual(['연결 시작', '커넥터 주소 복사', 'claude.ai에 더하기']);
    expect(within(claude).getByText(`${window.location.origin}/p/game/mcp`)).toBeInTheDocument();
    expect(within(claude).getByRole('button', { name: '커넥터 주소 복사' })).toBeInTheDocument();
    expect(claude).toHaveTextContent('설정 → 커넥터에서 "사용자 지정 커넥터 추가"를 눌러요');
    expect(claude).toHaveTextContent(`claude mcp add --transport http garlic ${window.location.origin}/p/game/mcp`);
    expect(claude).toHaveTextContent('플러그인이나 저장소 파일은 없어도 돼요');
    expect(screen.queryByText(/초대를 수락했어요/)).not.toBeInTheDocument();
  });

  test('바깥 서비스마다 연결 시작을 누르면 10분 뒤의 시각까지 그 서비스에서 연결하라고 알린다', async () => {
    const api = createServiceMock({ scenario: 'owner', delayMs: 0 });
    const user = openWith('/p/game/connect', api);
    const login = await screen.findByRole('region', { name: '로그인으로 붙기' });
    expect(within(login).getByRole('heading', { level: 3, name: 'Cursor 클라우드 에이전트에서 붙기' })).toBeInTheDocument();
    const claude = within(screen.getByRole('region', { name: 'Claude에 연결' })).getByRole('group', { name: 'Claude(claude.ai)' });
    const cursor = within(login).getByRole('group', { name: 'Cursor(Grok Build) 클라우드' });

    await user.click(within(claude).getByRole('button', { name: 'Claude 연결 시작' }));

    expect(await within(claude).findByRole('status')).toHaveTextContent(/^\d{2}:\d{2}까지 claude\.ai 설정의 커넥터에서 연결하고 동의 화면에서 붙여 주세요\.$/);
    expect(within(claude).getByRole('button', { name: 'Claude 다시 시작' })).toBeInTheDocument();
    expect(within(cursor).queryByRole('status')).not.toBeInTheDocument();

    await user.click(within(cursor).getByRole('button', { name: 'Cursor 연결 시작' }));

    expect(await within(cursor).findByRole('status')).toHaveTextContent(/^\d{2}:\d{2}까지 cursor\.com\/agents에서 연결하고 동의 화면에서 붙여 주세요\.$/);
  });

  test('주인은 팀원의 연결도 보고, 확인 창에서 끊으면 목록에서 빠진다', async () => {
    const { api, user } = openAt('/p/game/connect', 'owner');
    const section = await screen.findByRole('region', { name: '로그인으로 붙은 에이전트' });
    const list = await within(section).findByRole('list', { name: '로그인으로 붙은 에이전트 목록' });
    expect(within(list).getAllByRole('listitem')).toHaveLength(3);
    expect(within(list).getByText('Codex (park)')).toBeInTheDocument();
    expect(within(list).getByText('Claude Code (lee, 나)')).toBeInTheDocument();

    await user.click(within(list).getByRole('button', { name: '연결 끊기: Codex (park)' }));
    const dialog = screen.getByRole('dialog', { name: '에이전트 연결을 끊을까요?' });
    expect(dialog).toHaveTextContent('Codex (park) 연결을 끊어요. 이 연결을 쓰던 에이전트는 바로 서버를 부르지 못하고, 되돌릴 수 없어요.');
    expect(within(dialog).getByRole('button', { name: '그만두기' })).toHaveFocus();
    await user.click(within(dialog).getByRole('button', { name: '끊기' }));

    expect(await within(section).findByText('Codex 연결을 끊었어요. 그 에이전트는 다시 로그인해야 붙어요.')).toHaveAttribute('role', 'status');
    await waitFor(() => expect(within(section).queryByText('Codex (park)')).not.toBeInTheDocument());
    expect((await api.agentLogins('game')).map((l) => l.clientName)).toEqual(['Claude Code', 'Garlic 훅']);
  });

  test('팀원은 내 연결만 보고, 그만두기를 누르면 끊지 않는다', async () => {
    const { api, user } = openAt('/p/game/connect', 'member');
    const list = await screen.findByRole('list', { name: '로그인으로 붙은 에이전트 목록' });
    expect(within(list).getAllByRole('listitem')).toHaveLength(1);
    expect(within(list).getByText('Codex')).toBeInTheDocument();
    expect(within(list).getByText(/아직 안 씀/)).toBeInTheDocument();

    await user.click(within(list).getByRole('button', { name: '연결 끊기: Codex' }));
    await user.click(within(screen.getByRole('dialog', { name: '에이전트 연결을 끊을까요?' })).getByRole('button', { name: '그만두기' }));
    expect(await api.agentLogins('game')).toHaveLength(1);
  });

  test('붙인 연결이 없으면 없다고 알린다', async () => {
    openAt('/p/order/connect', 'owner');
    expect(await screen.findByText('로그인으로 붙은 에이전트가 없어요.')).toBeInTheDocument();
  });
});

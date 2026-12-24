import { screen, waitFor, within } from '@testing-library/react';
import { describe, expect, test } from 'vitest';
import { openAt } from '../app/testing';

const panel = () => screen.getByRole('tabpanel');

describe('이름 저장', () => {
  test('주인이 파트 이름을 바꿔 저장하면 저장했다고 나오고, 다른 상자의 값은 그대로다', async () => {
    const { user } = openAt('/p/game/settings');
    expect(await screen.findByLabelText('프로젝트 이름')).toHaveValue('게임 프로젝트');

    await user.click(screen.getByRole('tab', { name: '파트' }));
    const planning = within(panel()).getByLabelText('파트 planning의 이름');
    const save = within(panel()).getByRole('button', { name: '파트 저장' });
    expect(save).toBeDisabled();

    await user.clear(planning);
    await user.type(planning, '기획팀');
    expect(save).toBeEnabled();
    await user.click(save);

    expect(await within(panel()).findByText('저장했어요.')).toHaveAttribute('role', 'status');
    expect(within(panel()).getByLabelText('파트 planning의 이름')).toHaveValue('기획팀');
    expect(save).toBeDisabled();

    await user.click(screen.getByRole('tab', { name: '일반' }));
    expect(screen.getByLabelText('프로젝트 이름')).toHaveValue('게임 프로젝트');
    await user.click(screen.getByRole('tab', { name: '분류' }));
    expect(screen.getByRole('button', { name: '분류 저장' })).toBeDisabled();
  });

  test('하위 메뉴는 위아래 화살표로 옮긴다', async () => {
    const { user } = openAt('/p/game/settings');
    const general = await screen.findByRole('tab', { name: '일반' });
    general.focus();
    await user.keyboard('{ArrowDown}');
    expect(screen.getByRole('tab', { name: '파트' })).toHaveFocus();
    expect(screen.getByRole('tabpanel', { name: '파트' })).toBeInTheDocument();
  });
});

describe('스위치는 바로 저장', () => {
  test('주인이 사용 스위치를 누르면 저장 단추 없이 저장되고, 다시 불러와도 바뀐 값이다', async () => {
    const { api, user } = openAt('/p/game/settings');
    await user.click(await screen.findByRole('tab', { name: '파트' }));
    const docs = within(panel()).getByRole('switch', { name: '파트 docs 사용' });
    expect(docs).toHaveAttribute('aria-checked', 'true');

    await user.click(docs);
    expect(await within(panel()).findByText('저장했어요.')).toHaveAttribute('role', 'status');
    expect(docs).toHaveAttribute('aria-checked', 'false');
    expect(within(panel()).getByRole('button', { name: '파트 저장' })).toBeDisabled();
    const saved = await api.project('game');
    expect(saved.roles.find((r) => r.key === 'docs')?.active).toBe(false);
  });

  test('파트마다 스킬 추천 스위치가 있고 처음에는 꺼져 있으며, 켜면 바로 저장된다', async () => {
    const { api, user } = openAt('/p/game/settings');
    await user.click(await screen.findByRole('tab', { name: '파트' }));
    expect(within(panel()).getByRole('columnheader', { name: '스킬 추천' })).toBeInTheDocument();
    const backend = within(panel()).getByRole('switch', { name: '파트 backend 스킬 추천' });
    expect(backend).toHaveAttribute('aria-checked', 'false');
    expect(within(panel()).queryByRole('checkbox')).not.toBeInTheDocument();

    await user.click(backend);
    expect(await within(panel()).findByText('저장했어요.')).toHaveAttribute('role', 'status');
    expect(backend).toHaveAttribute('aria-checked', 'true');
    const saved = await api.project('game');
    expect(saved.roles.find((r) => r.key === 'backend')?.suggestSkills).toBe(true);
    expect(saved.roles.find((r) => r.key === 'frontend')?.suggestSkills).toBe(false);
  });

  test('저장이 실패하면 스위치가 원래 값으로 돌아가고 서버 문장이 나온다', async () => {
    const { api, user } = openAt('/p/game/settings');
    await user.click(await screen.findByRole('tab', { name: '분류' }));
    const reason = within(panel()).getByRole('switch', { name: '분류 rule 이유 필요' });
    expect(reason).toHaveAttribute('aria-checked', 'false');

    api.controls.failNext = true;
    await user.click(reason);
    expect(await within(panel()).findByText('서버가 잠시 답하지 못했어요. 잠시 뒤 다시 눌러 주세요.')).toHaveAttribute('role', 'alert');
    await waitFor(() => expect(reason).toHaveAttribute('aria-checked', 'false'));
    const saved = await api.project('game');
    expect(saved.kinds.find((k) => k.key === 'rule')?.needsReason).toBe(false);
  });

  test('주인이 아니면 스위치를 누를 수 없다', async () => {
    const { user } = openAt('/p/game/settings', 'member');
    await screen.findByText('설정은 주인만 바꿔요. 여기서는 읽기만 할 수 있어요.');
    await user.click(screen.getByRole('tab', { name: '파트' }));
    const active = within(panel()).getByRole('switch', { name: '파트 docs 사용' });
    expect(active).toBeDisabled();
  });
});

describe('다른 창이 먼저 바꾼 설정', () => {
  const CHANGED = '그 사이에 다른 사람이 설정을 바꿨어요. 다시 불러와서 고쳐 주세요.';

  test('409 뒤 다시 저장하면 다른 창이 켠 스위치와 더한 파트는 두고 여기서 고친 이름과 새 줄만 얹는다', async () => {
    const { api, user } = openAt('/p/game/settings');
    await user.click(await screen.findByRole('tab', { name: '파트' }));
    const before = await api.project('game');
    const extra = { key: 'sound', label: '소리', forAll: false, active: true, suggestSkills: false };
    await api.saveProject('game', {
      label: before.label,
      roles: [...before.roles.map((r) => (r.key === 'backend' ? { ...r, suggestSkills: true } : r)), extra],
      kinds: before.kinds,
      updatedAt: before.updatedAt,
    });

    const planning = within(panel()).getByLabelText('파트 planning의 이름');
    await user.clear(planning);
    await user.type(planning, '기획팀');
    await user.type(within(panel()).getByLabelText('파트 이름'), '시험');
    await user.type(within(panel()).getByLabelText('파트 키'), 'qa_team');
    await user.click(within(panel()).getByRole('button', { name: '파트 더하기' }));
    const save = within(panel()).getByRole('button', { name: '파트 저장' });
    await user.click(save);

    expect(await within(panel()).findByText(CHANGED)).toHaveAttribute('role', 'alert');
    await waitFor(() =>
      expect(within(panel()).getByRole('switch', { name: '파트 backend 스킬 추천' })).toHaveAttribute('aria-checked', 'true'),
    );
    expect(within(panel()).getByLabelText('파트 sound의 이름')).toHaveValue('소리');
    expect(planning).toHaveValue('기획팀');

    await user.click(save);
    expect(await within(panel()).findByText('저장했어요.')).toBeInTheDocument();
    const { roles } = await api.project('game');
    expect(roles.find((r) => r.key === 'backend')?.suggestSkills).toBe(true);
    expect(roles.find((r) => r.key === 'planning')?.label).toBe('기획팀');
    expect(roles.map((r) => r.key).slice(-2)).toEqual(['sound', 'qa_team']);
  });

  test('저장소도 409 뒤 다시 저장하면 다른 창이 더한 줄을 지우지 않는다', async () => {
    const { api, user } = openAt('/p/game/settings');
    await user.click(await screen.findByRole('tab', { name: '저장소' }));
    const { label, roles, kinds, updatedAt } = await api.project('game');
    await api.saveProject('game', { label, roles, kinds, updatedAt, repos: ['github.com/team/server'], partPaths: [{ path: 'api/', role: 'backend' }] });

    const repos = within(panel()).getByLabelText('이 프로젝트의 저장소');
    await user.type(repos, 'github.com/team/web');
    const save = within(panel()).getByRole('button', { name: '저장소와 경로 저장' });
    await user.click(save);
    expect(await within(panel()).findByText(CHANGED)).toBeInTheDocument();
    await waitFor(() => expect(repos).toHaveValue('github.com/team/server\ngithub.com/team/web'));

    await user.click(save);
    expect(await within(panel()).findByText('저장했어요.')).toBeInTheDocument();
    const saved = await api.project('game');
    expect(saved.repos).toEqual(['github.com/team/server', 'github.com/team/web']);
    expect(saved.partPaths).toEqual([{ path: 'api/', role: 'backend' }]);
  });
});

describe('저장소와 파트 경로', () => {
  test('주인이 저장소와 경로를 적어 저장하면 서버에 남고, 빈 줄은 빠지고, 다른 상자를 저장해도 그대로다', async () => {
    const { api, user } = openAt('/p/game/settings');
    await user.click(await screen.findByRole('tab', { name: '저장소' }));
    expect(within(panel()).getByText('아직 정한 경로가 없어요. 없으면 에이전트는 지침 파일을 보거나 사람에게 물어요.')).toBeInTheDocument();
    const save = within(panel()).getByRole('button', { name: '저장소와 경로 저장' });
    expect(save).toBeDisabled();

    await user.type(within(panel()).getByLabelText('이 프로젝트의 저장소'), 'github.com/team/game{Enter}{Enter}github.com/team/web ');
    await user.click(within(panel()).getByRole('button', { name: '경로 더하기' }));
    expect(within(panel()).getByLabelText('1번째 경로')).toHaveFocus();
    await user.type(within(panel()).getByLabelText('1번째 경로'), 'web/');
    await user.selectOptions(within(panel()).getByLabelText('1번째 경로의 파트'), 'frontend');
    await user.click(within(panel()).getByRole('button', { name: '경로 더하기' }));
    await user.click(save);

    expect(await within(panel()).findByText('저장했어요.')).toHaveAttribute('role', 'status');
    expect(within(panel()).getByLabelText('이 프로젝트의 저장소')).toHaveValue('github.com/team/game\ngithub.com/team/web');
    expect(within(panel()).queryByLabelText('2번째 경로')).not.toBeInTheDocument();
    expect(save).toBeDisabled();
    let saved = await api.project('game');
    expect(saved.repos).toEqual(['github.com/team/game', 'github.com/team/web']);
    expect(saved.partPaths).toEqual([{ path: 'web/', role: 'frontend' }]);

    await user.click(screen.getByRole('tab', { name: '일반' }));
    const label = screen.getByLabelText('프로젝트 이름');
    await user.clear(label);
    await user.type(label, '새 게임');
    await user.click(screen.getByRole('button', { name: '저장' }));
    await screen.findByText('저장했어요.');
    saved = await api.project('game');
    expect(saved.partPaths).toEqual([{ path: 'web/', role: 'frontend' }]);

    await user.click(screen.getByRole('tab', { name: '저장소' }));
    await user.click(within(panel()).getByRole('button', { name: '1번째 경로 빼기' }));
    await user.click(within(panel()).getByRole('button', { name: '저장소와 경로 저장' }));
    await within(panel()).findByText('저장했어요.');
    expect((await api.project('game')).partPaths).toEqual([]);
  });

  test('파트를 고르지 않은 경로는 서버 문장으로 거절한다', async () => {
    const { user } = openAt('/p/game/settings');
    await user.click(await screen.findByRole('tab', { name: '저장소' }));
    await user.click(within(panel()).getByRole('button', { name: '경로 더하기' }));
    await user.type(within(panel()).getByLabelText('1번째 경로'), 'server/');
    await user.click(within(panel()).getByRole('button', { name: '저장소와 경로 저장' }));
    expect(await within(panel()).findByText('파트 경로 server/의 파트(빈 값)가 이 프로젝트에 없거나 꺼져 있어요. 켜 둔 파트를 골라 주세요.')).toHaveAttribute(
      'role',
      'alert',
    );
  });

  test('주인이 아니면 저장소를 읽기만 한다', async () => {
    const { user } = openAt('/p/game/settings', 'member');
    await user.click(await screen.findByRole('tab', { name: '저장소' }));
    expect(within(panel()).getByLabelText('이 프로젝트의 저장소')).toHaveAttribute('readonly');
    expect(within(panel()).queryByRole('button', { name: '경로 더하기' })).not.toBeInTheDocument();
    expect(within(panel()).queryByRole('button', { name: '저장소와 경로 저장' })).not.toBeInTheDocument();
  });
});

describe('바뀐 기록', () => {
  test('저장하면 바뀐 기록을 다시 받아 바로 보인다', async () => {
    const { user } = openAt('/p/game/settings');
    const history = await screen.findByRole('region', { name: '바뀐 기록' });
    await user.click(screen.getByRole('tab', { name: '파트' }));
    await user.click(within(panel()).getByRole('switch', { name: '파트 docs 사용' }));
    await within(panel()).findByText('저장했어요.');
    expect(await within(history).findByText('파트를 바꿨어요')).toBeInTheDocument();
  });
});

describe('서버에 아직 없음', () => {
  test('서버에 없는 기능을 막아도 설정에는 "서버에 아직 없음"이 없고, 주인은 이름과 파트를 저장하고 닫기 단추를 본다', async () => {
    const { user } = openAt('/p/game/settings', 'owner', { serverGaps: true });
    const label = await screen.findByLabelText('프로젝트 이름');
    expect(label).not.toHaveAttribute('readonly');

    await user.clear(label);
    await user.type(label, '새 게임');
    await user.click(screen.getByRole('button', { name: '저장' }));
    expect(await screen.findByText('저장했어요.')).toBeInTheDocument();

    await user.click(screen.getByRole('tab', { name: '파트' }));
    expect(within(panel()).getByRole('switch', { name: '파트 docs 사용' })).toBeEnabled();

    await user.click(screen.getByRole('tab', { name: '프로젝트 닫기' }));
    expect(within(panel()).getByRole('button', { name: '프로젝트 닫기' })).toBeEnabled();
    expect(screen.queryByText('서버에 아직 없음')).not.toBeInTheDocument();
  });
});

describe('프로젝트 닫기와 되살리기', () => {
  test('주인이 키를 그대로 적어야 닫고, 닫은 프로젝트는 프로젝트 고르기에서 되살린다', async () => {
    const { api, user } = openAt('/p/game/settings');
    await user.click(await screen.findByRole('tab', { name: '프로젝트 닫기' }));
    await user.click(within(panel()).getByRole('button', { name: '프로젝트 닫기' }));
    const dialog = screen.getByRole('dialog', { name: '프로젝트를 닫을까요?' });
    const typed = within(dialog).getByLabelText('확인하려고 프로젝트 키를 그대로 적어 주세요');
    const close = within(dialog).getByRole('button', { name: '프로젝트 닫기' });
    await user.type(typed, 'gam');
    expect(close).toBeDisabled();
    await user.type(typed, 'e');
    await user.click(close);

    expect(await screen.findByText('프로젝트(game)를 닫았어요. 30일 안에는 아래 닫은 프로젝트에서 되살릴 수 있어요.')).toHaveAttribute(
      'role',
      'status',
    );
    await expect(api.project('game')).rejects.toMatchObject({ status: 404 });
    expect(screen.queryByRole('link', { name: /^게임 프로젝트/ })).not.toBeInTheDocument();

    await user.click(screen.getByText('닫은 프로젝트 1'));
    await user.click(screen.getByRole('button', { name: '되살리기: 게임 프로젝트' }));
    await waitFor(() => expect(window.location.pathname).toBe('/p/game'));
    expect((await api.project('game')).closed).toBe(false);
    expect((await api.projectHistory('game')).map((h) => h.what).slice(0, 2)).toEqual(['프로젝트 되살림', '프로젝트 닫음']);
  });

  test('승인자와 팀원에게는 닫기 단추가 없다', async () => {
    const { user } = openAt('/p/game/settings', 'member');
    await user.click(await screen.findByRole('tab', { name: '프로젝트 닫기' }));
    expect(within(panel()).getByText('닫기는 주인만 해요.')).toBeInTheDocument();
    expect(within(panel()).queryByRole('button', { name: '프로젝트 닫기' })).not.toBeInTheDocument();
  });
});

describe('GitHub 웹훅', () => {
  test('주인이 저장소 칸에서 비밀값을 만들어 켜고, 끄면 꺼졌다고 나온다', async () => {
    const { user } = openAt('/p/game/settings');
    await user.click(await screen.findByRole('tab', { name: '저장소' }));
    const hook = await within(panel()).findByRole('region', { name: 'PR 머지로 할 일 끝내기' });
    expect(await within(hook).findByText(/\/hooks\/github\/game$/)).toBeInTheDocument();
    expect(within(hook).getByText('꺼져 있어요. 비밀값을 만들면 켜져요.')).toBeInTheDocument();

    await user.click(within(hook).getByRole('button', { name: '비밀값 만들고 켜기' }));
    expect(await within(hook).findByText(/^[0-9a-f]{64}$/)).toBeInTheDocument();

    await user.click(within(hook).getByRole('button', { name: '웹훅 끄기' }));
    expect(await within(hook).findByText('꺼져 있어요. 비밀값을 만들면 켜져요.')).toBeInTheDocument();
  });
});

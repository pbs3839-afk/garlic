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

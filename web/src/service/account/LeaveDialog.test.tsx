import { screen, waitFor, within } from '@testing-library/react';
import { describe, expect, test } from 'vitest';
import { openAt, openWith } from '../app/testing';
import { createServiceMock } from '../data/mock';

async function openLeave(user: ReturnType<typeof openAt>['user'], name: string) {
  await user.click(await screen.findByText(`내 계정: ${name}`));
  await user.click(screen.getByRole('button', { name: '탈퇴' }));
  return screen.getByRole('dialog', { name: '탈퇴할까요?' });
}

describe('탈퇴', () => {
  test('닫지 않은 프로젝트의 주인이면 그 목록을 보이고 탈퇴 단추를 막는다', async () => {
    const { user } = openAt('/projects', 'owner');
    const dialog = await openLeave(user, 'lee');
    expect(within(dialog).getByText('주인인 프로젝트가 있어서 아직 탈퇴할 수 없어요. 먼저 주인을 넘기거나 닫아 주세요.')).toHaveAttribute(
      'role',
      'note',
    );
    const owned = within(dialog).getByRole('list', { name: '주인인 프로젝트' });
    expect(within(owned).getAllByRole('listitem').map((item) => item.textContent)).toEqual(['게임 프로젝트 game', '주문 앱 order']);
    expect(within(dialog).getByRole('button', { name: '탈퇴하기' })).toBeDisabled();

    await user.click(within(dialog).getByRole('button', { name: '그만두기' }));
    expect(screen.queryByRole('dialog', { name: '탈퇴할까요?' })).not.toBeInTheDocument();
    // 닫힌 메뉴 안의 탈퇴 단추가 아니라 메뉴를 여는 단추로 돌아온다.
    expect(screen.getByText('내 계정: lee').closest('summary')).toHaveFocus();
  });

  test('주인인 프로젝트를 모두 닫았으면 탈퇴할 수 있고, 닫아 둔 프로젝트는 되살릴 수 없게 된다고 알린다', async () => {
    const api = createServiceMock({ scenario: 'owner', delayMs: 0 });
    await api.closeProject('game', 'game');
    await api.closeProject('order', 'order');
    const user = openWith('/projects', api);
    const dialog = await openLeave(user, 'lee');
    expect(within(dialog).getByText('닫아 둔 프로젝트는 탈퇴하면 아무도 되살릴 수 없어요. 30일이 지나면 서버를 맡은 사람이 지워요.')).toHaveAttribute(
      'role',
      'note',
    );
    expect(within(within(dialog).getByRole('list', { name: '닫아 둔 프로젝트' })).getAllByRole('listitem')).toHaveLength(2);
    expect(within(dialog).getByRole('button', { name: '탈퇴하기' })).toBeEnabled();
  });

  test('팀원은 지워지는 것과 남는 것을 보고 탈퇴하면 로그인 전 첫 화면으로 간다', async () => {
    const { api, user } = openAt('/projects', 'member');
    const dialog = await openLeave(user, 'park');
    expect(within(dialog).getByText('구글 계정 연결, 메일, 이름을 지워요.')).toBeInTheDocument();
    expect(within(dialog).getByText('로그인, 에이전트 토큰, 에이전트 연결이 모두 끊겨요.')).toBeInTheDocument();
    expect(within(dialog).getByText('프로젝트에 남긴 항목, 작업 기록, 할 일은 그 프로젝트 안의 이름으로 남아요.')).toBeInTheDocument();
    expect(within(dialog).queryByRole('list', { name: '주인인 프로젝트' })).not.toBeInTheDocument();

    await user.click(within(dialog).getByRole('button', { name: '탈퇴하기' }));
    await waitFor(() => expect(window.location.pathname).toBe('/'));
    expect(await api.account()).toBeNull();
    await api.fakeSignIn();
    expect((await api.account())?.projects).toEqual([]);
  });
});

import { act, screen, waitFor, within } from '@testing-library/react';
import { describe, expect, test } from 'vitest';
import { openAt, sideMenuLink } from '../app/testing';

describe('승인', () => {
  test('반려할 때만 이유 칸이 열리고, 그만두면 닫힌다', async () => {
    const { user } = openAt('/p/game/review');
    await screen.findByRole('heading', { level: 2, name: '주문 목록 API는 한 번에 50건씩 준다' });
    expect(screen.queryByLabelText('반려 이유')).not.toBeInTheDocument();

    await user.keyboard('r');
    expect(await screen.findByLabelText('반려 이유')).toBeInTheDocument();
    await user.click(screen.getByRole('button', { name: '그만두기' }));
    expect(screen.queryByLabelText('반려 이유')).not.toBeInTheDocument();
  });

  test('A로 승인하면 다음 제안이 열리고, 같은 항목을 바꾸던 다른 제안은 승인할 수 없다고 나온다', async () => {
    const { user } = openAt('/p/game/review');
    await screen.findByRole('heading', { level: 2, name: '주문 목록 API는 한 번에 50건씩 준다' });

    await user.keyboard('a');
    expect(await screen.findByText('승인했어요: 주문 목록 API는 한 번에 50건씩 준다. 다음 제안을 열어요.')).toHaveAttribute('role', 'status');
    await screen.findByRole('heading', { level: 2, name: '목록 API는 한 번에 30건씩 준다' });
    expect(screen.getByText(/^바꾸려던 항목\(#\d+\)이 이미 다른 제안으로 바뀌었어요/)).toBeInTheDocument();
    expect(screen.getByRole('button', { name: '승인 A' })).toBeDisabled();
  });

  test('팀원 자리는 제안을 읽기만 하고 승인, 반려, 고치기 단추는 없다', async () => {
    openAt('/p/game/review', 'member');
    await screen.findByRole('heading', { level: 2, name: '주문 목록 API는 한 번에 50건씩 준다' });
    expect(screen.getByText('팀원 자리는 읽기만 해요. 승인과 반려는 승인자와 주인이 해요.')).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: /승인 A/ })).not.toBeInTheDocument();
  });

  test('홈에서 누른 제안이 열리고, 옮겨 가면 주소도 따라간다', async () => {
    const { user } = openAt('/p/game');
    const waiting = await screen.findByRole('region', { name: /^검토를 기다리는 제안/ });
    await user.click(await within(waiting).findByRole('link', { name: /커밋 메시지 첫 줄은 한국어로 쓴다/ }));
    await screen.findByRole('heading', { level: 2, name: '커밋 메시지 첫 줄은 한국어로 쓴다' });
    const opened = window.location.search;
    expect(opened).toMatch(/^\?item=\d+$/);

    await user.keyboard('k');
    await waitFor(() => expect(screen.queryByRole('heading', { level: 2, name: '커밋 메시지 첫 줄은 한국어로 쓴다' })).not.toBeInTheDocument());
    expect(window.location.search).toMatch(/^\?item=\d+$/);
    expect(window.location.search).not.toBe(opened);

    act(() => window.history.back());
    expect(await screen.findByRole('link', { name: /^검토 시작/ })).toBeInTheDocument();
  });

  test('주소의 번호로 들어와 승인하면 다음 제안이 열리고 주소도 그 번호로 바뀐다', async () => {
    const { user, api } = openAt('/p/game');
    const items = (await api.reviews('game')).items;
    await user.click(await screen.findByRole('link', { name: new RegExp(items[1].title) }));
    await screen.findByRole('heading', { level: 2, name: items[1].title });
    await user.keyboard('a');
    await screen.findByRole('heading', { level: 2, name: items[2].title });
    expect(window.location.search).toBe(`?item=${items[2].id}`);
  });

  test('이미 처리된 번호로 들어오면 다른 제안을 대신 열지 않고 알린다', async () => {
    const { user, api } = openAt('/p/game/review?item=999999');
    expect(await screen.findByText(/^연 제안\(#999999\)은 이미 처리됐거나 없어요/)).toHaveAttribute('role', 'status');
    expect(screen.queryByRole('region', { name: '고른 제안' })).not.toBeInTheDocument();
    const before = (await api.reviews('game')).items;
    await user.keyboard('a');
    expect((await api.reviews('game')).items).toHaveLength(before.length);

    await user.keyboard('j');
    expect(await screen.findByRole('heading', { level: 2, name: before[0].title })).toBeInTheDocument();
    expect(screen.queryByText(/^연 제안/)).not.toBeInTheDocument();
  });

  test('거르기 탭은 화살표 키로 옮기며 고른다', async () => {
    const { user } = openAt('/p/game/review');
    const tabs = await screen.findByRole('tablist', { name: '거르기' });
    const all = within(tabs).getByRole('tab', { name: /^전부/ });
    expect(all).toHaveAttribute('aria-selected', 'true');
    all.focus();
    await user.keyboard('{ArrowRight}');
    const conflict = within(tabs).getByRole('tab', { name: /^같은 것을 바꾸는 제안/ });
    expect(conflict).toHaveAttribute('aria-selected', 'true');
    expect(conflict).toHaveFocus();
  });

  test('새 프로젝트에 에이전트가 붙으면 제안이 들어오고, 승인하면 메인의 숫자가 줄고 팀 지식에 들어간다', async () => {
    const { user } = openAt('/p/order/connect');

    await user.type(await screen.findByLabelText('이름표(이 토큰을 넣을 컴퓨터)'), '회사 노트북');
    await user.click(screen.getByRole('button', { name: '토큰 발급' }));
    await user.click(await screen.findByRole('button', { name: '연결 확인' }));
    await user.click(screen.getByRole('button', { name: '연결 확인' }));
    await screen.findByText('연결됐어요.');

    await user.click(sideMenuLink('홈'));
    const tile = await screen.findByRole('link', { name: /^검토를 기다리는 제안/ });
    expect(within(tile).getByText('4')).toBeInTheDocument();

    await user.click(screen.getByRole('link', { name: /^검토 시작/ }));
    const heading = await screen.findByRole('heading', { level: 2, name: '주문 목록 API는 한 번에 50건씩 준다' });
    const title = heading.textContent!;
    await user.click(screen.getByRole('button', { name: '승인 A' }));
    await screen.findByText(`승인했어요: ${title}. 다음 제안을 열어요.`);

    await user.click(sideMenuLink('홈'));
    const after = await screen.findByRole('link', { name: /^검토를 기다리는 제안/ });
    expect(await within(after).findByText('3')).toBeInTheDocument();

    await user.click(sideMenuLink('팀 지식'));
    expect(await screen.findByRole('button', { name: (name) => name.startsWith(title) })).toBeInTheDocument();
  });
});

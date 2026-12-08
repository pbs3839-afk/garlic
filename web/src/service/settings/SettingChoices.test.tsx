import { screen, within } from '@testing-library/react';
import { describe, expect, test } from 'vitest';
import { openWith } from '../app/testing';
import { createServiceMock, type ServiceMock } from '../data/mock';

async function propose(api: ServiceMock, title: string) {
  const added = await api.addItem('game', { kind: 'setting', title, summary: `${title} 요약이에요.`, body: '출처: 시험', reason: '', roles: ['common'] });
  return added.id;
}

async function approveOptional(api: ServiceMock, id: number, groupId: number | null) {
  const detail = await api.item('game', id);
  await api.approveItem('game', id, detail.updatedAt, { mode: 'optional', groupId });
}

async function polishGroup(api: ServiceMock) {
  const made = await api.createSettingGroup('game', '화면 다듬기', 'one');
  const group = made.groups.find((g) => g.label === '화면 다듬기')!.id;
  const first = await propose(api, 'impeccable 스킬');
  const second = await propose(api, 'taste-skill 스킬');
  await approveOptional(api, first, group);
  await approveOptional(api, second, group);
  return { group, first, second };
}

function cardOf(title: string) {
  return screen.getByRole('heading', { level: 3, name: title }).closest('li')!;
}

describe('선택 세팅', () => {
  test('승인 화면에서 선택 세팅으로 두고 새 묶음에 넣어 승인한다', async () => {
    const api = createServiceMock({ scenario: 'owner', delayMs: 0 });
    const id = await propose(api, 'unslop 스킬');
    const user = openWith('/p/game/review', api);

    await user.click(await screen.findByRole('button', { name: /unslop 스킬/ }));
    await screen.findByRole('heading', { level: 2, name: 'unslop 스킬' });
    const box = await screen.findByRole('region', { name: '승인하면 쓰는 방법' });
    expect(within(box).getByText('필수예요. 받는 파트의 에이전트가 모두 받아요.')).toBeInTheDocument();

    await user.click(within(box).getByRole('switch', { name: '선택 세팅으로 두기' }));
    await user.click(within(box).getByText('새 묶음 만들기'));
    await user.type(within(box).getByLabelText('묶음 이름'), '화면 다듬기');
    await user.click(within(box).getByRole('button', { name: '묶음 만들기' }));
    expect(await within(box).findByRole('option', { name: '화면 다듬기 · 하나만 골라요', selected: true })).toBeInTheDocument();

    await user.click(screen.getByRole('button', { name: '승인 A' }));
    await screen.findByText('승인했어요: unslop 스킬. 다음 제안을 열어요.');
    const choices = await api.settingChoices('game');
    expect(choices.options).toEqual([{ itemId: id, mode: 'optional', groupId: choices.groups[0].id }]);
  });

  test('세팅·스킬 화면에서 필수와 선택을 나누고, 하나만 고르는 묶음에서 다른 것을 켜면 앞의 것이 꺼진다', async () => {
    const api = createServiceMock({ scenario: 'owner', delayMs: 0 });
    await polishGroup(api);
    const user = openWith('/p/game/skills', api);

    expect(await screen.findByRole('heading', { level: 2, name: '필수 세팅 1' })).toBeInTheDocument();
    expect(screen.getByRole('heading', { level: 2, name: '선택 세팅 2' })).toBeInTheDocument();
    const group = screen.getByRole('region', { name: '묶음 화면 다듬기' });
    expect(within(group).getByText('하나만 쓸 수 있어요. 다른 것을 켜면 앞에 켠 것은 꺼져요.')).toBeInTheDocument();

    const first = within(cardOf('impeccable 스킬')).getByRole('switch', { name: '내가 쓰기' });
    const second = within(cardOf('taste-skill 스킬')).getByRole('switch', { name: '내가 쓰기' });
    await user.click(first);
    expect(first).toHaveAttribute('aria-checked', 'true');
    expect(within(cardOf('impeccable 스킬')).getByText(/^고른 사람: /)).toBeInTheDocument();

    await user.click(second);
    expect(second).toHaveAttribute('aria-checked', 'true');
    expect(first).toHaveAttribute('aria-checked', 'false');
    expect(within(cardOf('impeccable 스킬')).getByText('아직 고른 사람이 없어요')).toBeInTheDocument();
  });

  test('팀원 화면에는 필수·선택 바꾸기, 묶음 만들기, 고른 사람이 없다', async () => {
    const api = createServiceMock({ scenario: 'member', delayMs: 0 });
    openWith('/p/game/skills', api);
    expect(await screen.findByRole('heading', { level: 2, name: '필수 세팅 1' })).toBeInTheDocument();
    expect(screen.queryByText('필수·선택 바꾸기')).not.toBeInTheDocument();
    expect(screen.queryByText('새 묶음 만들기')).not.toBeInTheDocument();
    expect(screen.queryByText(/고른 사람/)).not.toBeInTheDocument();
  });
});

import { act, screen, waitFor, within } from '@testing-library/react';
import { describe, expect, test } from 'vitest';
import { openWith } from '../app/testing';
import type { SettingChoices } from '../data/api';
import { createServiceMock, type ServiceMock } from '../data/mock';

async function optionalSetting(api: ServiceMock, title: string) {
  const added = await api.addItem('game', { kind: 'setting', title, summary: `${title} 요약이에요.`, body: '출처: 시험', reason: '', roles: ['common'] });
  const detail = await api.item('game', added.id);
  await api.approveItem('game', added.id, detail.updatedAt, { mode: 'optional', groupId: null });
}

function cardOf(title: string) {
  return screen.getByRole('heading', { level: 3, name: title }).closest('li')!;
}

describe('세팅 고르기의 늦은 답', () => {
  test('먼저 보낸 고르기의 답이 늦게 와도 나중에 보낸 고르기의 결과를 덮어쓰지 않는다', async () => {
    const api = createServiceMock({ scenario: 'owner', delayMs: 0 });
    await optionalSetting(api, 'unslop 스킬');
    await optionalSetting(api, 'impeccable 스킬');
    // 서버는 바로 바꾸지만 답은 우리가 놓아줄 때 온다.
    const held: Array<() => void> = [];
    const real = api.pickSetting.bind(api);
    api.pickSetting = async (...args) => {
      const value = await real(...args);
      return new Promise<SettingChoices>((resolve) => held.push(() => resolve(value)));
    };
    const user = openWith('/p/game/skills', api);
    await screen.findByRole('heading', { level: 3, name: 'unslop 스킬' });

    await user.click(within(cardOf('unslop 스킬')).getByRole('switch', { name: '내가 쓰기' }));
    await user.click(within(cardOf('impeccable 스킬')).getByRole('switch', { name: '내가 쓰기' }));
    await waitFor(() => expect(held).toHaveLength(2));

    // 나중 것이 먼저, 먼저 보낸 것이 나중에 온다.
    await act(async () => held[1]());
    await act(async () => held[0]());

    expect(within(cardOf('unslop 스킬')).getByRole('switch', { name: '내가 쓰기' })).toHaveAttribute('aria-checked', 'true');
    expect(within(cardOf('impeccable 스킬')).getByRole('switch', { name: '내가 쓰기' })).toHaveAttribute('aria-checked', 'true');
  });
});

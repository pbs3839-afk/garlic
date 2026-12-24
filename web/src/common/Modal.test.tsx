import { screen, within } from '@testing-library/react';
import { describe, expect, test } from 'vitest';
import { openAt } from '../service/app/testing';

describe('창을 닫은 뒤의 포커스', () => {
  test('창을 통째로 떼어 닫아도 열었던 단추로 돌아간다', async () => {
    const { user } = openAt('/p/game/items');
    const opener = await screen.findByRole('button', { name: '직접 적기' });
    await user.click(opener);
    await user.click(within(screen.getByRole('dialog')).getByRole('button', { name: '그만두기' }));
    expect(screen.queryByRole('dialog')).not.toBeInTheDocument();
    expect(opener).toHaveFocus();
  });

  test('열었던 단추가 꺼졌으면 화면 제목으로 간다', async () => {
    const { user } = openAt('/p/game/tasks');
    const [opener] = await screen.findAllByRole('button', { name: '끝내기' });
    await user.click(opener);
    await user.click(within(screen.getByRole('dialog')).getByRole('button', { name: '끝내기' }));
    expect(await screen.findByText(/을 끝냈어요\.$/)).toBeInTheDocument();
    expect(screen.getByRole('heading', { level: 1, name: '할 일' })).toHaveFocus();
  });
});

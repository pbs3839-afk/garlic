import { screen, within } from '@testing-library/react';
import { expect, test } from 'vitest';
import { openAt } from '../testing';

test('좁은 화면의 아래 메뉴와 더 보기를 합치면 옆 메뉴의 화면이 모두 있다', async () => {
  openAt('/p/game');
  const links = (name: string) =>
    within(screen.getByRole('navigation', { name }))
      .getAllByRole('link', { hidden: true })
      .map((link) => link.getAttribute('href'))
      .sort();
  await screen.findByRole('navigation', { name: '아래 메뉴' });
  expect(links('아래 메뉴')).toContain('/p/game/tasks');
  expect(links('아래 메뉴')).toEqual(links('프로젝트 메뉴'));
});

import { screen } from '@testing-library/react';
import { expect, test } from 'vitest';
import { openAt } from '../app/testing';

test('로그인 화면이 말하는 받는 정보는 개인정보처리방침과 같다', async () => {
  const { user } = openAt('/login', 'new');
  const received = '구글 계정의 고유 번호, 메일 주소, 이름';
  expect(await screen.findByText(new RegExp(received))).toBeInTheDocument();
  await user.click(screen.getByRole('link', { name: '개인정보처리방침' }));
  await screen.findByRole('heading', { level: 1, name: '개인정보처리방침' });
  expect(screen.getByText(new RegExp(received))).toBeInTheDocument();
});

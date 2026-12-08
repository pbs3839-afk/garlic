import { screen, waitFor } from '@testing-library/react';
import { describe, expect, test } from 'vitest';
import { keyFromName } from '../projects/NewProject';
import { openAt } from './testing';


describe('로그인', () => {
  test('로그인하지 않고 프로젝트 주소를 열면 로그인으로 가고, 돌아올 주소를 붙인다', async () => {
    openAt('/p/game', 'new');
    await screen.findByRole('link', { name: 'Google 계정으로 계속' });
    expect(window.location.pathname).toBe('/login');
    expect(new URLSearchParams(window.location.search).get('next')).toBe('/p/game');
  });
});

describe('새 프로젝트', () => {
  test('이름에서 키를 만든다. 한글 이름은 빈 값이라 키를 직접 적어야 한다', () => {
    expect(keyFromName('Shop Final!')).toBe('shop-final');
    expect(keyFromName('쇼핑몰')).toBe('');
  });
});

describe('처음부터 끝까지', () => {
  test('처음 온 사람이 첫 화면, 고르기, 로그인, 새 프로젝트를 지나 에이전트 연결까지 간다', async () => {
    const { user } = openAt('/', 'new');

    await user.click(await screen.findByRole('link', { name: '시작하기' }));
    await screen.findByRole('heading', { level: 1, name: '어떻게 쓰나요?' });
    expect(screen.queryByRole('link', { name: /회사 계정으로/ })).not.toBeInTheDocument();
    expect(screen.getByText('회사 계정을 연동해 들어가요. 아직 시험할 수 없어서 막아 두었어요.')).toBeInTheDocument();
    await user.click(screen.getByRole('link', { name: /^개인 계정으로/ }));

    expect(await screen.findByText('개인 계정')).toBeInTheDocument();
    expect(screen.getByRole('link', { name: '← 다시 고르기' })).toHaveAttribute('href', '/start');
    await user.click(screen.getByRole('link', { name: 'Google 계정으로 계속' }));

    await user.type(await screen.findByLabelText('프로젝트 이름'), 'Shop Final');
    expect(screen.getByLabelText('주소에 들어갈 키')).toHaveValue('shop-final');
    await screen.findByText('쓸 수 있는 키예요.', undefined, { timeout: 2000 });
    await screen.findByText('파트 7개와 분류 6개로 시작해요.');
    await user.click(screen.getByRole('button', { name: '프로젝트 만들기' }));

    await screen.findByRole('heading', { level: 1, name: 'Shop Final' });
    expect(window.location.pathname).toBe('/p/shop-final');
    await user.click(await screen.findByRole('link', { name: '에이전트 연결하기' }));

    await user.type(await screen.findByLabelText('이름표(이 토큰을 넣을 컴퓨터)'), '집 노트북');
    await user.click(screen.getByRole('button', { name: '토큰 발급' }));
    const token = await screen.findByLabelText<HTMLTextAreaElement>('집 노트북');
    expect(token.value).toMatch(/^garlic_fake_[0-9a-f]{24}$/);
    expect(screen.getByLabelText('.mcp.json').textContent).not.toContain('garlic_fake_');
    expect(screen.getByLabelText('Claude Code를 토큰으로 붙이기').textContent).toContain('Bearer ${GARLIC_TOKEN}');
    expect(screen.getByLabelText('Claude Code를 토큰으로 붙이기').textContent).not.toContain('garlic_fake_');

    await user.click(screen.getByRole('button', { name: '연결 확인' }));
    await screen.findByText(/^아직 이 토큰으로 부른 적이 없어요/);
    await user.click(screen.getByRole('button', { name: '연결 확인' }));
    await screen.findByText('연결됐어요.');
    await waitFor(() => expect(screen.getByRole('link', { name: '프로젝트 홈으로' })).toHaveAttribute('href', '/p/shop-final'));
  });
});

import { screen } from '@testing-library/react';
import { describe, expect, test } from 'vitest';
import { openAt } from '../app/testing';

describe('프로젝트 고르기', () => {
  test('내 개인 공간 끝에 새 프로젝트 카드가 있고, 위에 새 프로젝트 단추가 있다', async () => {
    openAt('/projects', 'owner');
    expect(await screen.findByRole('heading', { level: 2, name: '개인 공간 개인' })).toBeInTheDocument();
    expect(screen.getByRole('link', { name: '새 프로젝트' })).toHaveAttribute('href', '/new');
    expect(screen.getByRole('link', { name: /^새 프로젝트이름과 키만/ })).toBeInTheDocument();
  });

  test('초대로 들어온 팀원에게도 들어가 있는 프로젝트와 새 프로젝트 단추가 같이 보인다', async () => {
    openAt('/projects', 'member');
    expect(await screen.findByRole('link', { name: /^게임 프로젝트/ })).toHaveAttribute('href', '/p/game');
    expect(screen.getByRole('link', { name: '새 프로젝트' })).toHaveAttribute('href', '/new');
    expect(screen.getByRole('heading', { level: 2, name: '공간 밖의 프로젝트 서버 명령으로 만듦' })).toBeInTheDocument();
  });
});

describe('새 프로젝트', () => {
  test('초대로 들어온 팀원이 새 프로젝트 주소로 오면 만들기 칸이 나온다', async () => {
    openAt('/new', 'member');
    expect(await screen.findByLabelText('프로젝트 이름')).toBeInTheDocument();
    expect(screen.getByRole('button', { name: '프로젝트 만들기' })).toBeInTheDocument();
  });
});

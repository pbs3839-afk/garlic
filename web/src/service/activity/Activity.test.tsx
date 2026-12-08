import { screen } from '@testing-library/react';
import { describe, expect, test } from 'vitest';
import { openAt } from '../app/testing';

// 작업 기록 화면의 시험. 기록마다 어느 도구의 어느 파트 에이전트가 남겼는지 보인다(결정 #8).

describe('작업 기록의 도구 · 역할', () => {
  test('기록을 남긴 도구를 역할 앞에 붙이고, 도구를 모르는 옛 기록은 역할만 보인다', async () => {
    openAt('/p/game/logs');
    const claude = await screen.findByRole('article', { name: '주문 API의 목록 쪽 나누기' });
    expect(claude).toHaveTextContent('kim의 에이전트 · Claude · 백엔드');
    expect(screen.getByRole('article', { name: '로그인 화면 완성' })).toHaveTextContent('choi의 에이전트 · Codex · 프론트');
    const old = screen.getByRole('article', { name: 'HUD 글꼴 교체' });
    expect(old).toHaveTextContent('choi의 에이전트 · 디자인');
    expect(old).not.toHaveTextContent('Claude');
  });

  test('서버가 준 도구 이름은 글자로만 보인다', async () => {
    openAt('/p/game/logs');
    await screen.findByRole('article', { name: '주문 API의 목록 쪽 나누기' });
    // 도구 이름이 링크나 HTML로 바뀌지 않는다.
    expect(screen.queryByRole('link', { name: /Claude/ })).not.toBeInTheDocument();
  });
});

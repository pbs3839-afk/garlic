import { screen, within } from '@testing-library/react';
import { describe, expect, test } from 'vitest';
import { ApiError } from '../data/api';
import { createServiceMock, type ServiceMock } from '../data/mock';
import { openWith } from './testing';

const PROBLEM = '서버가 잠깐 답하지 않아요.';

/** 켜 두면 그 요청을 서버가 거절한 것처럼 던진다. 앞에서 받은 값은 화면에 남아 있다. */
function breakable<K extends 'tasks' | 'overview' | 'agentLogins'>(api: ServiceMock, name: K) {
  const state = { broken: false };
  const real = (api[name] as (...args: unknown[]) => Promise<unknown>).bind(api);
  (api as unknown as Record<string, unknown>)[name] = (...args: unknown[]) =>
    state.broken ? Promise.reject(new ApiError(500, 'server_error', PROBLEM)) : real(...args);
  return state;
}

describe('다시 받기가 실패하면 앞의 값과 같이 알린다', () => {
  test('할 일: 거르기를 바꿨는데 받지 못하면 알린다', async () => {
    const api = createServiceMock({ scenario: 'owner', delayMs: 0 });
    const tasks = breakable(api, 'tasks');
    const user = openWith('/p/game/tasks', api);
    await screen.findByRole('listitem', { name: 'HUD 그림을 새 글꼴로 바꾸기' });

    tasks.broken = true;
    await user.click(within(screen.getByRole('group', { name: '상태' })).getByRole('button', { name: '끝남' }));
    expect(await screen.findByText(PROBLEM)).toBeInTheDocument();
    expect(screen.getByRole('listitem', { name: 'HUD 그림을 새 글꼴로 바꾸기' })).toBeInTheDocument();
  });

  test('홈: 작업 중 표시를 푼 뒤 다시 받지 못하면 알린다', async () => {
    const api = createServiceMock({ scenario: 'owner', delayMs: 0 });
    const overview = breakable(api, 'overview');
    const user = openWith('/p/game', api);
    const release = await screen.findByRole('button', { name: 'kim의 작업 중 표시 강제로 풀기' });

    overview.broken = true;
    await user.click(release);
    await user.click(within(screen.getByRole('dialog', { name: '작업 중 표시 풀기' })).getByRole('button', { name: '표시 풀기' }));
    expect(await screen.findByText(PROBLEM)).toBeInTheDocument();
    expect(screen.getByRole('list', { name: '지금 상태' })).toBeInTheDocument();
  });

  test('에이전트: 연결을 끊은 뒤 목록을 다시 받지 못하면 알린다', async () => {
    const api = createServiceMock({ scenario: 'owner', delayMs: 0 });
    const logins = breakable(api, 'agentLogins');
    const user = openWith('/p/game/connect', api);
    const section = await screen.findByRole('region', { name: '로그인으로 붙은 에이전트' });
    const list = await within(section).findByRole('list', { name: '로그인으로 붙은 에이전트 목록' });

    logins.broken = true;
    await user.click(within(list).getByRole('button', { name: '연결 끊기: Codex (park)' }));
    await user.click(within(screen.getByRole('dialog', { name: '에이전트 연결을 끊을까요?' })).getByRole('button', { name: '끊기' }));
    expect(await within(section).findByText(PROBLEM)).toBeInTheDocument();
    expect(within(section).getByRole('list', { name: '로그인으로 붙은 에이전트 목록' })).toBeInTheDocument();
  });
});

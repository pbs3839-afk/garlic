import { act, screen } from '@testing-library/react';
import { afterEach, describe, expect, test, vi } from 'vitest';
import { ApiError } from '../data/api';
import { createServiceMock } from '../data/mock';
import { openWith } from '../app/testing';

async function tick(ms: number) {
  await act(async () => {
    await vi.advanceTimersByTimeAsync(ms);
  });
}

async function issued() {
  vi.useFakeTimers({ toFake: ['setInterval', 'clearInterval'] });
  const api = createServiceMock({ scenario: 'owner', delayMs: 0 });
  let id = 0;
  const issue = api.issueAgentToken.bind(api);
  api.issueAgentToken = async (key, label) => {
    const token = await issue(key, label);
    id = token.id;
    return token;
  };
  const connection = vi.spyOn(api, 'connection');
  const user = openWith('/p/game/connect', api);
  await screen.findByText(/내 토큰: 1개$/);
  await user.type(screen.getByLabelText('이름표(이 토큰을 넣을 컴퓨터)'), '집 노트북');
  await user.click(screen.getByRole('button', { name: '토큰 발급' }));
  await screen.findByLabelText('집 노트북');
  return { api, connection, id: () => id };
}

describe('연결 저절로 확인', () => {
  afterEach(() => {
    vi.useRealTimers();
  });

  test('토큰을 폐기해 409가 오면 이유를 보이고 더 묻지 않는다', async () => {
    const { api, connection, id } = await issued();
    await api.revokeAgentToken('game', id());

    await tick(10_000);
    expect(connection).toHaveBeenCalledTimes(1);
    expect(await screen.findByText('폐기한 토큰이에요. 새 토큰을 발급해 연결해 주세요.')).toBeInTheDocument();

    await tick(60_000);
    expect(connection).toHaveBeenCalledTimes(1);
    expect(screen.getByText('폐기한 토큰이에요. 새 토큰을 발급해 연결해 주세요.')).toBeInTheDocument();
  });

  test('잠깐의 실패는 넘기고 다음 확인을 이어 간다', async () => {
    const { connection } = await issued();
    connection.mockRejectedValueOnce(new ApiError(500, 'server_error', '서버가 잠깐 답하지 못했어요.'));

    await tick(10_000);
    expect(connection).toHaveBeenCalledTimes(1);
    expect(screen.queryByText('서버가 잠깐 답하지 못했어요.')).not.toBeInTheDocument();

    await tick(10_000);
    expect(connection).toHaveBeenCalledTimes(2);
  });
});

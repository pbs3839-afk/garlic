import { act, screen } from '@testing-library/react';
import { describe, expect, test } from 'vitest';
import { navigate } from './router';
import { openAt } from './testing';

describe('다른 프로젝트로 옮기기', () => {
  test('앞 프로젝트에서 발급한 토큰은 다른 프로젝트의 에이전트 화면에 남지 않는다', async () => {
    const { user } = openAt('/p/game/connect');
    await user.type(await screen.findByLabelText('이름표(이 토큰을 넣을 컴퓨터)'), '집 노트북');
    await user.click(screen.getByRole('button', { name: '토큰 발급' }));
    expect(await screen.findByLabelText('집 노트북')).toBeInTheDocument();

    act(() => navigate('/p/order/connect'));
    expect(await screen.findByRole('button', { name: '토큰 발급' })).toBeInTheDocument();
    expect(screen.queryByLabelText('집 노트북')).not.toBeInTheDocument();
    expect(screen.queryByText(/^이 쪽을 떠나면 토큰을 다시 볼 수 없어요\./)).not.toBeInTheDocument();
  });

  test('들어갈 수 없는 프로젝트로 옮기면 앞 프로젝트의 화면 대신 찾지 못했다고 보인다', async () => {
    openAt('/p/game/connect');
    expect(await screen.findByRole('button', { name: '토큰 발급' })).toBeInTheDocument();

    act(() => navigate('/p/nope/connect'));
    expect(await screen.findByRole('heading', { name: '프로젝트를 찾지 못했어요' })).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: '토큰 발급' })).not.toBeInTheDocument();
  });
});

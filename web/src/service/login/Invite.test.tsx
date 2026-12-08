import { screen, within } from '@testing-library/react';
import { describe, expect, test } from 'vitest';
import { openAt } from '../app/testing';

// 초대 받기(/invite)의 시험. 초대 링크를 연 사람이 로그인하고, 누가 어느 프로젝트에 어떤 자리로 불렀는지 보고 수락한다.
// 다른 메일로 로그인했으면 수락 대신 다시 로그인하는 길이 나온다.

describe('초대 받기', () => {
  test('로그인하지 않았으면 로그인으로 갔다가 돌아와, 초대를 보고 수락하면 그 프로젝트로 들어간다', async () => {
    const { user } = openAt('/invite', 'invited');

    // 로그인 화면은 초대받은 메일로 로그인하라고 알린다. 돌아올 주소는 /invite다.
    expect(await screen.findByText('초대를 받으려면 초대받은 메일의 구글 계정으로 로그인해 주세요.')).toBeInTheDocument();
    expect(window.location.pathname).toBe('/login');
    expect(new URLSearchParams(window.location.search).get('next')).toBe('/invite');
    await user.click(screen.getByRole('link', { name: 'Google 계정으로 계속' }));

    expect(await screen.findByRole('heading', { level: 1, name: '게임 프로젝트에 초대받았어요' })).toBeInTheDocument();
    expect(window.location.pathname).toBe('/invite');
    const facts = screen.getByLabelText('초대 내용');
    expect(within(facts).getByText('승인자')).toBeInTheDocument();
    expect(within(facts).getByText('jung@example.com')).toBeInTheDocument();
    expect(within(facts).getByText('lee')).toBeInTheDocument();

    await user.click(screen.getByRole('button', { name: '초대 수락' }));
    // 수락하면 에이전트 연결로 가서 Claude에 연결부터 보인다. 나중에 해도 되게 홈 링크를 같이 준다.
    expect(await screen.findByText(/^초대를 수락했어요\. 쓰는 에이전트를 이 프로젝트에 붙여 주세요\./)).toHaveAttribute('role', 'status');
    expect(window.location.pathname).toBe('/p/game/connect');
    expect(screen.getByRole('region', { name: 'Claude에 연결' })).toBeInTheDocument();
    await user.click(screen.getByRole('link', { name: '프로젝트 홈으로' }));
    // 승인자로 들어왔으니 메인 페이지에 "검토 시작"이 나온다.
    expect(await screen.findByRole('link', { name: /^검토 시작/ })).toHaveAttribute('href', '/p/game/review');
    expect(window.location.pathname).toBe('/p/game');
  });

  test('다른 메일로 로그인했으면 가린 메일과 함께 알리고, 수락 대신 로그아웃하고 다시 로그인하는 단추가 나온다', async () => {
    const { user } = openAt('/invite', 'stranger');

    expect(await screen.findByText('이 초대는 다른 메일(j***@example.com)로 왔어요. 그 메일의 구글 계정으로 다시 로그인해야 수락돼요.')).toBeInTheDocument();
    expect(screen.getByText('지금 로그인한 메일: guest@example.com')).toBeInTheDocument();
    expect(screen.queryByRole('button', { name: '초대 수락' })).not.toBeInTheDocument();

    await user.click(screen.getByRole('button', { name: '로그아웃하고 다른 계정으로 로그인' }));
    await screen.findByRole('link', { name: 'Google 계정으로 계속' });
    expect(window.location.pathname).toBe('/login');
    expect(new URLSearchParams(window.location.search).get('next')).toBe('/invite');

    // 가짜: 다음 로그인은 초대받은 메일(jung)로 한 것으로 친다.
    await user.click(screen.getByRole('link', { name: 'Google 계정으로 계속' }));
    expect(await screen.findByRole('button', { name: '초대 수락' })).toBeEnabled();
  });

  test('받아 둔 초대가 없으면 서버 문장과 내 프로젝트로 가는 링크가 나온다', async () => {
    openAt('/invite', 'owner');
    expect(await screen.findByRole('heading', { level: 1, name: '받아 둔 초대가 없어요' })).toBeInTheDocument();
    expect(screen.getByRole('alert')).toHaveTextContent('받아 둔 초대가 없어요. 받은 초대 링크를 다시 열어 주세요.');
    expect(screen.getByRole('link', { name: '내 프로젝트로' })).toHaveAttribute('href', '/projects');
  });
});

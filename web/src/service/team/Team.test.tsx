import { render, screen, within } from '@testing-library/react';
import { describe, expect, test } from 'vitest';
import { ServiceContext } from '../data/context';
import { createServiceMock } from '../data/mock';
import { openAt } from '../app/testing';
import { Team } from './Team';

// 팀원 화면의 시험. 주인만 바꾸고, 나머지는 읽기만 하는지 본다. 초대 링크는 한 번만 보이고, 주인은 키를 다시 적어야 넘긴다.

describe('초대', () => {
  test('주인이 초대하면 링크를 한 번만 보이는 상자와 복사 단추가 나오고, 초대 대기에 보이며 취소할 수 있다', async () => {
    const { user } = openAt('/p/game/team');
    await user.type(await screen.findByLabelText('메일 주소'), 'new@example.com');
    await user.click(screen.getByRole('button', { name: '초대 링크 만들기' }));

    expect(await screen.findByText('초대 링크를 만들었어요. new@example.com에게 링크를 직접 건네 주세요.')).toHaveAttribute('role', 'status');
    const link = screen.getByLabelText<HTMLTextAreaElement>('new@example.com에게 건넬 초대 링크');
    expect(link).toHaveAttribute('readonly');
    expect(link.value).toBe(`${window.location.origin}/invite?mock=invited`);
    expect(screen.getByRole('button', { name: '링크 복사' })).toBeEnabled();
    expect(screen.getByText(/^이 화면을 떠나면 이 링크를 다시 볼 수 없어요\./)).toBeInTheDocument();
    // 링크는 글자로만 보인다. 누르는 링크로 만들지 않는다.
    expect(screen.queryByRole('link', { name: link.value })).not.toBeInTheDocument();

    const invited = screen.getByRole('region', { name: /^초대 대기/ });
    expect(within(invited).getByRole('button', { name: '초대 취소: new@example.com' })).toBeEnabled();
  });

  test('초대 번호가 사람의 자리 번호와 겹쳐도(kang 1, lee 1) 둘 다 보이고 초대를 취소한다', async () => {
    const { user } = openAt('/p/game/team');
    const active = await screen.findByRole('region', { name: /^들어온 사람/ });
    expect(within(active).getByText('lee@example.com')).toBeInTheDocument();
    const invited = screen.getByRole('region', { name: /^초대 대기/ });
    await user.click(within(invited).getByRole('button', { name: '초대 취소: kang@example.com' }));
    await user.click(within(screen.getByRole('dialog', { name: '초대를 취소할까요?' })).getByRole('button', { name: '초대 취소' }));

    expect(await screen.findByText('초대를 취소했어요.')).toHaveAttribute('role', 'status');
    expect(screen.queryByRole('button', { name: '초대 취소: kang@example.com' })).not.toBeInTheDocument();
    expect(within(screen.getByRole('region', { name: /^들어온 사람/ })).getByText('lee@example.com')).toBeInTheDocument();
  });
});

describe('토큰', () => {
  test('에이전트 토큰은 한 번 묻고 폐기한다', async () => {
    const { user } = openAt('/p/game/team');
    await user.click(await screen.findByRole('button', { name: '에이전트 토큰 보기: park' }));
    await user.click(screen.getByRole('button', { name: '에이전트 토큰 폐기: 학원 PC (QA) (park)' }));
    const dialog = screen.getByRole('dialog', { name: '에이전트 토큰을 폐기할까요?' });
    await user.click(within(dialog).getByRole('button', { name: '폐기하기' }));
    expect(await screen.findByText('에이전트 토큰을 폐기했어요.')).toHaveAttribute('role', 'status');
    expect(screen.queryByRole('button', { name: '에이전트 토큰 폐기: 학원 PC (QA) (park)' })).not.toBeInTheDocument();
  });
});

describe('내보내기', () => {
  test('주인은 한 번 묻고 팀원을 내보내고, 그 사람과 토큰이 목록에서 사라진다', async () => {
    const { user } = openAt('/p/game/team');
    const active = await screen.findByRole('region', { name: /^들어온 사람/ });
    expect(within(active).queryByRole('button', { name: '내보내기: lee' })).not.toBeInTheDocument();
    await user.click(within(active).getByRole('button', { name: '내보내기: park' }));
    const dialog = screen.getByRole('dialog', { name: '이 사람을 내보낼까요?' });
    expect(within(dialog).getByText(/에이전트 토큰과 에이전트 로그인도 모두 바로 끊겨요/)).toBeInTheDocument();
    await user.click(within(dialog).getByRole('button', { name: '내보내기' }));

    expect(await screen.findByText('park의 자리를 없앴어요. 그 사람의 에이전트 연결도 끊었어요.')).toHaveAttribute('role', 'status');
    expect(screen.queryByRole('button', { name: '내보내기: park' })).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: '에이전트 토큰 보기: park' })).not.toBeInTheDocument();
  });
});

describe('주인 넘기기', () => {
  test('사람을 고르고 키를 그대로 적어야 넘기고, 넘기면 나는 승인자가 되어 초대 칸이 사라진다', async () => {
    const { user } = openAt('/p/game/team');
    await user.click(await screen.findByRole('button', { name: '주인 넘기기' }));
    const dialog = screen.getByRole('dialog', { name: '주인을 넘길까요?' });
    const go = within(dialog).getByRole('button', { name: '주인 넘기기' });
    expect(go).toBeDisabled();

    await user.selectOptions(within(dialog).getByLabelText('받을 사람'), 'choi (choi@example.com) · 지금 승인자');
    await user.type(within(dialog).getByLabelText('확인하려고 프로젝트 키를 그대로 적어 주세요'), 'gam');
    expect(go).toBeDisabled();
    await user.type(within(dialog).getByLabelText('확인하려고 프로젝트 키를 그대로 적어 주세요'), 'e');
    expect(go).toBeEnabled();
    await user.click(go);

    expect(await screen.findByText('주인을 choi에게 넘겼어요. 이제 나는 승인자예요.')).toHaveAttribute('role', 'status');
    expect(await screen.findByText('팀원은 주인만 바꿔요. 주인: choi')).toBeInTheDocument();
    expect(screen.queryByLabelText('메일 주소')).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: '주인 넘기기' })).not.toBeInTheDocument();
  });

  test('서버가 거절하면(키가 다름) 창 안에 서버 문장이 나온다', async () => {
    const api = createServiceMock({ scenario: 'owner', delayMs: 0 });
    await expect(api.transferOwner('game', 3, 'gmae')).rejects.toMatchObject({
      status: 400,
      message: "프로젝트 키를 그대로 적어야 넘겨요. 확인 칸에 'game'를 적어 주세요.",
    });
  });
});

describe('주인이 아닌 자리', () => {
  test('팀원 자리로 열면 초대 칸, 자리 바꾸기, 주인 넘기기가 없고 주인 이름을 보인다', async () => {
    const api = createServiceMock({ scenario: 'owner', delayMs: 0 });
    const account = await api.account();
    const project = { ...(await api.project('game')), myRole: 'member' as const };
    render(
      <ServiceContext.Provider value={{ api, account, refreshAccount: async () => account, setAccount: () => {}, notes: false }}>
        <Team project={project} onChanged={() => {}} />
      </ServiceContext.Provider>,
    );

    expect(await screen.findByText('팀원은 주인만 바꿔요. 주인: lee')).toBeInTheDocument();
    expect(screen.queryByLabelText('메일 주소')).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: '초대 링크 만들기' })).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: /^초대 취소/ })).not.toBeInTheDocument();
    expect(screen.queryByRole('combobox', { name: /의 자리$/ })).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: '주인 넘기기' })).not.toBeInTheDocument();
    expect(screen.queryByRole('button', { name: /^내보내기/ })).not.toBeInTheDocument();
  });
});

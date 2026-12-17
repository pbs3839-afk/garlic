import { screen, within } from '@testing-library/react';
import { describe, expect, test } from 'vitest';
import { openAt } from '../app/testing';

describe('직접 적기', () => {
  test('비밀 값처럼 보이면 서버 문장으로 거절하고, 고치면 용어는 바로 따르는 중이 된다', async () => {
    const { user } = openAt('/p/game/items');
    await user.click(await screen.findByRole('button', { name: '직접 적기' }));
    const dialog = screen.getByRole('dialog', { name: '팀 지식 직접 적기' });
    await user.selectOptions(within(dialog).getByLabelText('분류'), '용어');
    await user.type(within(dialog).getByLabelText('제목(한 문장)'), '배포 서버 주소는 환경 변수로 받는다');
    await user.type(within(dialog).getByLabelText('요약'), 'password=hunter2 는 적지 않는다');

    const common = within(dialog).getByRole('button', { name: '공통', pressed: false });
    await user.click(common);
    expect(common).toHaveAttribute('aria-pressed', 'true');

    await user.click(within(dialog).getByRole('button', { name: '적기' }));
    expect(await within(dialog).findByRole('alert')).toHaveTextContent('비밀 값처럼 보이는 글이 있어요. 토큰이나 비밀번호는 지우고 환경 변수 이름만 적어 주세요.');

    await user.clear(within(dialog).getByLabelText('요약'));
    await user.type(within(dialog).getByLabelText('요약'), 'GARLIC_SERVER 환경 변수에서 읽는다');
    await user.click(within(dialog).getByRole('button', { name: '적기' }));
    await screen.findByText('적었어요: 배포 서버 주소는 환경 변수로 받는다. 바로 따르는 중이 돼요.');
    expect(await screen.findByRole('button', { name: /^배포 서버 주소는 환경 변수로 받는다/ })).toBeInTheDocument();
  });

  test('팀원 자리도 팀 지식 목록을 읽고 직접 적을 수 있다', async () => {
    openAt('/p/game/items', 'member');
    expect(await screen.findByRole('button', { name: '직접 적기' })).toBeInTheDocument();
    expect(await screen.findByRole('table')).toBeInTheDocument();
  });

  test('결정은 이유가 없으면 거절하고, 이유를 적으면 검토 중으로 들어가 승인을 기다린다', async () => {
    const { user } = openAt('/p/game/items');
    await user.click(await screen.findByRole('button', { name: '직접 적기' }));
    const dialog = screen.getByRole('dialog', { name: '팀 지식 직접 적기' });
    await user.selectOptions(within(dialog).getByLabelText('분류'), '결정');
    await user.type(within(dialog).getByLabelText('제목(한 문장)'), '목록은 20건씩 준다');
    await user.type(within(dialog).getByLabelText('요약'), '한 쪽에 20건을 보인다');
    await user.click(within(dialog).getByRole('button', { name: '공통', pressed: false }));

    await user.click(within(dialog).getByRole('button', { name: '적기' }));
    expect(await within(dialog).findByRole('alert')).toHaveTextContent('결정에는 이유가 필요해요.');

    await user.type(within(dialog).getByLabelText('이유'), '화면 한 쪽에 맞는 수다');
    await user.click(within(dialog).getByRole('button', { name: '적기' }));
    await screen.findByText(
      '적었어요: 목록은 20건씩 준다. 결정, 규칙, 약속은 승인자나 주인이 승인해야 따르는 중이 돼요. 지금은 "검토 중"에 있어요.',
    );
    expect(screen.getByLabelText('상태')).toHaveValue('review');
    expect(await screen.findByRole('button', { name: /^목록은 20건씩 준다/ })).toBeInTheDocument();
  });

  test('서버에 직접 적기와 폐기가 생겨서 서버 틈을 켜도 단추가 나온다', async () => {
    openAt('/p/game/items', 'owner', { serverGaps: true });
    expect(await screen.findByRole('button', { name: '직접 적기' })).toBeInTheDocument();
    expect(screen.queryByText('서버에 아직 없음')).not.toBeInTheDocument();
    expect(await screen.findByRole('button', { name: '폐기' })).toBeInTheDocument();
  });
});

describe('폐기', () => {
  test('폐기는 한 번 묻고, 하겠다고 하면 폐기했다고 나온다', async () => {
    const { user } = openAt('/p/game/items');
    const title = (await screen.findByRole('heading', { level: 2 })).textContent!;
    await user.click(screen.getByRole('button', { name: '폐기' }));
    const dialog = screen.getByRole('dialog', { name: '폐기' });
    await user.click(within(dialog).getByRole('button', { name: '폐기' }));
    expect(await screen.findByText(`폐기했어요: ${title}. 지우지 않고 "폐기" 상태로 남아요.`)).toHaveAttribute('role', 'status');
  });
});

describe('지키는 것', () => {
  test('승인자는 사람 판단인 규칙을 시험이 지킨다고 바꾸고, 목록과 이력에 남는다', async () => {
    const { user } = openAt('/p/game/items');
    await user.click(await screen.findByRole('button', { name: /^목록 API는 한 번에 20건씩 준다/ }));
    const detail = screen.getByRole('region', { name: '고른 항목' });
    expect(await within(detail).findByText('src/test/java/garlic/PagesTest.java')).toBeInTheDocument();
    expect(within(detail).getByText(/제목 대신 검사 위치만 받아요/)).toBeInTheDocument();

    await user.click(within(detail).getByRole('button', { name: '바꾸기' }));
    await user.selectOptions(within(detail).getByLabelText('지키는 수단'), '');
    await user.click(within(detail).getByRole('button', { name: '저장' }));
    expect(await within(detail).findByText('사람 판단')).toBeInTheDocument();
    expect(within(detail).getByText(/지키는 수단을 바꿈/)).toBeInTheDocument();

    await user.click(within(detail).getByRole('button', { name: '바꾸기' }));
    await user.selectOptions(within(detail).getByLabelText('지키는 수단'), 'hook');
    await user.click(within(detail).getByRole('button', { name: '저장' }));
    expect(await within(detail).findByRole('alert')).toHaveTextContent('검사 위치는 1~300자예요');
    await user.type(within(detail).getByLabelText('검사 위치'), '.claude/hooks/merge-guard.mjs');
    await user.click(within(detail).getByRole('button', { name: '저장' }));
    expect(await within(detail).findByText('.claude/hooks/merge-guard.mjs')).toBeInTheDocument();
    expect(await screen.findByText('검사: 훅')).toBeInTheDocument();
  });

  test('팀원 자리는 지키는 것을 읽기만 한다', async () => {
    const { user } = openAt('/p/game/items', 'member');
    await user.click(await screen.findByRole('button', { name: /^목록 API는 한 번에 20건씩 준다/ }));
    const detail = screen.getByRole('region', { name: '고른 항목' });
    expect(await within(detail).findByText('src/test/java/garlic/PagesTest.java')).toBeInTheDocument();
    expect(within(detail).queryByRole('button', { name: '바꾸기' })).not.toBeInTheDocument();
  });
});

describe('같은 지적', () => {
  test('30일 안에 두 번 지적된 규칙을 표 위에 알리고, 누르면 그 항목이 열린다', async () => {
    const { user } = openAt('/p/game/items');
    const notice = await screen.findByText(/같은 지적이 두 번 넘게 나온 규칙이 1건 있어요/);
    const box = notice.closest('.slipped-rules') as HTMLElement;
    expect(within(box).getByText(/린트나 시험을 만들게 한 뒤/)).toBeInTheDocument();
    await user.click(within(box).getByRole('button', { name: /서버는 AWS 한 대에 올린다/ }));
    const detail = screen.getByRole('region', { name: '고른 항목' });
    expect(await within(detail).findByRole('heading', { name: '서버는 AWS 한 대에 올린다' })).toBeInTheDocument();
  });
});

describe('안 쓰이는 글 규칙', () => {
  test('60일 동안 작업 기록에 나오지 않은 글 규칙을 알리고, 누르면 그 항목이 열린다', async () => {
    const { user } = openAt('/p/game/items');
    const notice = await screen.findByText(/60일 동안 작업 기록에 한 번도 나오지 않은 글 규칙이 1건 있어요/);
    const box = notice.closest('.unused-rules') as HTMLElement;
    expect(within(box).getByText(/승인한 뒤 한 번도 작업 기록에 나오지 않았어요/)).toBeInTheDocument();
    expect(within(box).queryByText(/목록 API는 한 번에 20건씩 준다/)).not.toBeInTheDocument();
    await user.click(within(box).getByRole('button', { name: /새 파일 맨 위에 만든 사람을 적는다/ }));
    const detail = screen.getByRole('region', { name: '고른 항목' });
    expect(await within(detail).findByRole('heading', { name: '새 파일 맨 위에 만든 사람을 적는다' })).toBeInTheDocument();
  });
});

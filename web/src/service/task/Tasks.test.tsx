import { fireEvent, screen, within } from '@testing-library/react';
import { describe, expect, test } from 'vitest';
import { openAt, sideMenuLink } from '../app/testing';

// 할 일 화면(FT-25)의 시험. 가져가기, 내려놓기, 끝내기, 만들기, 409, 에이전트가 할 일 번호로 건 표시가 이어 보이는지 본다.
// 가짜 game의 할 일: #1 HUD(choi가 맡음, 시작일과 마감이 있음, choi의 표시 #5가 이어짐), #2 주문 목록(열림, 마감 7일 뒤),
// #3 로그인 화면(park이 맡음, 마감 지남), #4 배포 문서(끝남). 가짜의 주인은 lee, 팀원은 park이다.

const row = (title: string) => screen.getByRole('listitem', { name: title });
const shownTitles = () =>
  [...screen.getByRole('list', { name: /^할 일 \d+건$/ }).querySelectorAll(':scope > li .task-title')].map((h) => h.textContent);

describe('도구 · 역할(결정 #8)', () => {
  test('에이전트가 가져간 담당, 이은 표시, 붙은 기록에 "도구 · 파트"가 붙는다', async () => {
    openAt('/p/game/tasks');
    const hud = await screen.findByRole('listitem', { name: 'HUD 그림을 새 글꼴로 바꾸기' });
    expect(hud.querySelector('.task-assignee')).toHaveTextContent('담당 choi · Gemini · 디자인');
    expect(hud.querySelector('.task-claims')).toHaveTextContent('choi의 에이전트 · Gemini · 디자인 · 브랜치 feat/hud-art');
    expect(hud.querySelector('.task-logs')).toHaveTextContent('choi의 에이전트 · Gemini · 디자인');
  });

  test('사람이 화면에서 가져간 일에는 도구가 붙지 않는다', async () => {
    const { user } = openAt('/p/game/tasks');
    const order = await screen.findByRole('listitem', { name: '주문 목록을 한 번에 50건씩 보이기' });
    await user.click(within(order).getByRole('button', { name: '가져가기' }));
    const taken = await screen.findByRole('listitem', { name: '주문 목록을 한 번에 50건씩 보이기' });
    await within(taken).findByRole('button', { name: '내려놓기' });
    const assignee = taken.querySelector('.task-assignee');
    expect(assignee).toHaveTextContent(/담당 \S+/);
    expect(assignee).not.toHaveTextContent(/Claude|Codex|Gemini/);
    expect(within(taken).getByText('사람이 만듦')).toBeInTheDocument();
  });
});

describe('목록', () => {
  test('열린 일과 맡은 일이 나오고, 할 일에 이은 표시와 작업 기록이 밑에 붙는다', async () => {
    openAt('/p/game/tasks');
    const hud = await screen.findByRole('listitem', { name: 'HUD 그림을 새 글꼴로 바꾸기' });
    expect(hud.querySelector('.task-assignee')).toHaveTextContent('담당 choi');
    expect(within(hud).getByText('지금 고치는 곳')).toBeInTheDocument();
    expect(within(hud).getByText('feat/hud-art')).toBeInTheDocument();
    expect(within(hud).getByText('assets/hud')).toBeInTheDocument();
    expect(within(hud).getByText(/HUD 글꼴 시안 두 가지를 올렸다/)).toBeInTheDocument();
    expect(screen.getByRole('listitem', { name: '주문 목록을 한 번에 50건씩 보이기' })).toBeInTheDocument();
    expect(screen.queryByRole('listitem', { name: '배포 문서 쓰기' })).not.toBeInTheDocument();
  });

  test('할 일이 100건을 넘으면 전체 가운데 몇 건만 보이는지 알린다', async () => {
    const { api, user } = openAt('/p/game/tasks');
    await screen.findByRole('listitem', { name: 'HUD 그림을 새 글꼴로 바꾸기' });
    expect(screen.queryByRole('note')).not.toBeInTheDocument();
    for (let i = 0; i < 98; i++) await api.createTask('game', { title: `새 일 ${i}`, body: '', role: null, startOn: null, dueOn: null });

    await user.click(screen.getByRole('button', { name: '끝남' }));
    expect(await screen.findByRole('note')).toHaveTextContent('102건 가운데 100건만 보여요.');
    expect(shownTitles()).toHaveLength(100);
  });

  test('파트로 묶지 않고 마감이 가까운 일부터 한 목록으로 보인다', async () => {
    openAt('/p/game/tasks');
    await screen.findByRole('listitem', { name: 'HUD 그림을 새 글꼴로 바꾸기' });
    expect(shownTitles()).toEqual(['로그인 화면 다듬기', 'HUD 그림을 새 글꼴로 바꾸기', '주문 목록을 한 번에 50건씩 보이기']);
    expect(screen.queryByRole('heading', { level: 2 })).not.toBeInTheDocument();
  });

  test('시작일과 마감이 있으면 기간으로, 마감만 있으면 마감으로 보인다', async () => {
    openAt('/p/game/tasks');
    const hud = await screen.findByRole('listitem', { name: 'HUD 그림을 새 글꼴로 바꾸기' });
    expect(within(hud).getByText(/^\d{4}-\d{2}-\d{2} ~ 마감 \d{4}-\d{2}-\d{2}$/)).not.toHaveClass('late');
    expect(within(row('주문 목록을 한 번에 50건씩 보이기')).getByText(/^마감 \d{4}-\d{2}-\d{2}$/)).toBeInTheDocument();
  });

  test('줄마다 만든 쪽이 보이고, 에이전트가 만든 일은 "에이전트가 만듦"과 만든 도구다', async () => {
    openAt('/p/game/tasks');
    const hud = await screen.findByRole('listitem', { name: 'HUD 그림을 새 글꼴로 바꾸기' });
    expect(within(hud).getByText('에이전트가 만듦 · Codex')).toHaveClass('by-agent');
    expect(within(hud).getByText('에이전트의 주인 lee')).toBeInTheDocument();
    const order = row('주문 목록을 한 번에 50건씩 보이기');
    expect(within(order).getByText('사람이 만듦')).toBeInTheDocument();
    expect(within(order).getByText('만든 사람 park')).toBeInTheDocument();
  });

  test('옆 메뉴에 할 일이 있다', async () => {
    openAt('/p/game/tasks');
    expect(await screen.findByRole('heading', { level: 1, name: '할 일' })).toBeInTheDocument();
    expect(sideMenuLink('할 일')).toHaveAttribute('aria-current', 'page');
  });

  test('상태 칩은 처음에 열림과 맡음이 켜져 있고, 끝남만 고르면 끝낸 일만 나오고 단추가 없다', async () => {
    const { user } = openAt('/p/game/tasks');
    await screen.findByRole('listitem', { name: 'HUD 그림을 새 글꼴로 바꾸기' });
    const status = screen.getByRole('group', { name: '상태' });
    expect(within(status).getByRole('button', { name: '열림' })).toHaveAttribute('aria-pressed', 'true');
    expect(within(status).getByRole('button', { name: '맡음' })).toHaveAttribute('aria-pressed', 'true');
    expect(within(status).getByRole('button', { name: '끝남' })).toHaveAttribute('aria-pressed', 'false');
    await user.click(within(status).getByRole('button', { name: '열림' }));
    await user.click(within(status).getByRole('button', { name: '맡음' }));
    await user.click(within(status).getByRole('button', { name: '끝남' }));
    const done = await screen.findByRole('listitem', { name: '배포 문서 쓰기' });
    expect(screen.queryByRole('listitem', { name: 'HUD 그림을 새 글꼴로 바꾸기' })).not.toBeInTheDocument();
    expect(within(done).getByText('끝남')).toBeInTheDocument();
    expect(within(done).queryByRole('button')).not.toBeInTheDocument();
  });
});

describe('가져가기와 끝내기', () => {
  test('주인이 열린 일을 가져가면 담당이 되고, 내려놓으면 다시 열린다', async () => {
    const { user } = openAt('/p/game/tasks');
    await user.click(within(await screen.findByRole('listitem', { name: '주문 목록을 한 번에 50건씩 보이기' })).getByRole('button', { name: '가져가기' }));
    expect(await screen.findByText('할 일(#2)을 가져갔어요. 이제 내 담당이에요.')).toHaveAttribute('role', 'status');
    const order = row('주문 목록을 한 번에 50건씩 보이기');
    expect(order.querySelector('.task-assignee')).toHaveTextContent('담당 lee');

    await user.click(within(order).getByRole('button', { name: '내려놓기' }));
    expect(await screen.findByText('할 일(#2)의 담당을 풀었어요. 다시 열린 일이 됐어요.')).toBeInTheDocument();
    expect(within(row('주문 목록을 한 번에 50건씩 보이기')).getByRole('button', { name: '가져가기' })).toBeEnabled();
  });

  test('주인은 남이 맡은 일의 담당을 풀 수 있다', async () => {
    openAt('/p/game/tasks');
    const hud = await screen.findByRole('listitem', { name: 'HUD 그림을 새 글꼴로 바꾸기' });
    expect(within(hud).getByRole('button', { name: '담당 풀기' })).toBeEnabled();
  });

  test('팀원은 남이 맡은 일에 단추가 없고, 내 일은 한 번 물은 뒤 끝낸다', async () => {
    const { user } = openAt('/p/game/tasks', 'member');
    const hud = await screen.findByRole('listitem', { name: 'HUD 그림을 새 글꼴로 바꾸기' });
    expect(within(hud).queryByRole('button')).not.toBeInTheDocument();

    const login = row('로그인 화면 다듬기');
    expect(within(login).getByText(/^마감 /)).toHaveClass('late');
    await user.click(within(login).getByRole('button', { name: '끝내기' }));
    const dialog = screen.getByRole('dialog', { name: '끝내기' });
    expect(within(dialog).getByText(/끝낸 일은 다시 열지 않아요/)).toBeInTheDocument();
    await user.click(within(dialog).getByRole('button', { name: '끝내기' }));

    expect(await screen.findByText('할 일(#3)을 끝냈어요.')).toBeInTheDocument();
    expect(screen.queryByRole('listitem', { name: '로그인 화면 다듬기' })).not.toBeInTheDocument();
  });

  test('읽은 뒤 그 사이 바뀌었으면 서버 문장을 보이고 목록을 다시 받는다', async () => {
    const { api, user } = openAt('/p/game/tasks', 'member');
    const order = await screen.findByRole('listitem', { name: '주문 목록을 한 번에 50건씩 보이기' });
    // 화면이 읽은 뒤 다른 탭에서 가져갔다.
    const list = await api.tasks('game');
    const stale = list.tasks.find((t) => t.id === 2)!;
    await api.takeTask('game', 2, stale.updatedAt);

    await user.click(within(order).getByRole('button', { name: '가져가기' }));
    expect(await screen.findByText(/^이미 내가 맡은 일이에요\./)).toHaveAttribute('role', 'alert');
    expect(await within(row('주문 목록을 한 번에 50건씩 보이기')).findByRole('button', { name: '내려놓기' })).toBeEnabled();
  });

  test('사람 칩에서 나를 고르면 내가 맡은 일만, 다른 사람을 더하면 그 사람 일도 같이 보인다', async () => {
    const { user } = openAt('/p/game/tasks', 'member');
    await screen.findByRole('listitem', { name: 'HUD 그림을 새 글꼴로 바꾸기' });
    const people = screen.getByRole('group', { name: '사람' });
    expect(within(people).getAllByRole('button')[0]).toHaveTextContent('나(park)');
    await user.click(within(people).getByRole('button', { name: '나(park)' }));
    expect(await screen.findByRole('button', { name: '처음 조건으로' })).toBeInTheDocument();
    await screen.findByRole('list', { name: '할 일 1건' });
    expect(shownTitles()).toEqual(['로그인 화면 다듬기']);

    await user.click(within(people).getByRole('button', { name: 'choi' }));
    await screen.findByRole('list', { name: '할 일 2건' });
    expect(shownTitles()).toEqual(['로그인 화면 다듬기', 'HUD 그림을 새 글꼴로 바꾸기']);

    await user.click(screen.getByRole('button', { name: '처음 조건으로' }));
    await screen.findByRole('list', { name: '할 일 3건' });
    expect(within(people).getByRole('button', { name: 'choi' })).toHaveAttribute('aria-pressed', 'false');
  });

  test('담당 없음 칩은 아무도 맡지 않은 일을 보인다', async () => {
    const { user } = openAt('/p/game/tasks');
    await screen.findByRole('listitem', { name: 'HUD 그림을 새 글꼴로 바꾸기' });
    await user.click(within(screen.getByRole('group', { name: '사람' })).getByRole('button', { name: '담당 없음' }));
    await screen.findByRole('list', { name: '할 일 1건' });
    expect(shownTitles()).toEqual(['주문 목록을 한 번에 50건씩 보이기']);
  });

  test('고른 조건에 맞는 일이 없으면 그렇게 알린다', async () => {
    const { user } = openAt('/p/game/tasks');
    await screen.findByRole('listitem', { name: 'HUD 그림을 새 글꼴로 바꾸기' });
    await user.click(within(screen.getByRole('group', { name: '상태' })).getByRole('button', { name: '열림' }));
    await user.click(within(screen.getByRole('group', { name: '사람' })).getByRole('button', { name: '담당 없음' }));
    expect(await screen.findByText('고른 조건에 맞는 할 일이 없어요')).toBeInTheDocument();
  });
});

describe('날짜 고치기', () => {
  test('주인은 남이 만든 일의 날짜를 고치고, 시작일이 마감보다 늦으면 창에서 서버 문장을 보인다', async () => {
    const { user } = openAt('/p/game/tasks');
    const order = await screen.findByRole('listitem', { name: '주문 목록을 한 번에 50건씩 보이기' });
    await user.click(within(order).getByRole('button', { name: '날짜 고치기' }));
    const dialog = screen.getByRole('dialog', { name: '날짜 고치기' });
    expect(within(dialog).getByLabelText('시작일')).toHaveValue('');

    fireEvent.change(within(dialog).getByLabelText('시작일'), { target: { value: '2999-01-01' } });
    await user.click(within(dialog).getByRole('button', { name: '고치기' }));
    expect(await within(dialog).findByText('시작일이 마감보다 늦어요. 두 날짜를 다시 골라 주세요.')).toHaveAttribute('role', 'alert');

    fireEvent.change(within(dialog).getByLabelText('시작일'), { target: { value: '2026-12-08' } });
    fireEvent.change(within(dialog).getByLabelText('마감'), { target: { value: '' } });
    await user.click(within(dialog).getByRole('button', { name: '고치기' }));
    expect(await screen.findByText('할 일(#2)의 날짜를 고쳤어요.')).toBeInTheDocument();
    expect(await within(row('주문 목록을 한 번에 50건씩 보이기')).findByText('2026-12-08부터')).toBeInTheDocument();
    expect(shownTitles().at(-1)).toBe('주문 목록을 한 번에 50건씩 보이기');
  });

  test('창을 연 사이 다른 사람이 바꿨으면 창을 닫고 서버 문장을 보인 뒤 목록을 다시 받는다', async () => {
    const { api, user } = openAt('/p/game/tasks');
    const order = await screen.findByRole('listitem', { name: '주문 목록을 한 번에 50건씩 보이기' });
    await user.click(within(order).getByRole('button', { name: '날짜 고치기' }));
    const dialog = screen.getByRole('dialog', { name: '날짜 고치기' });
    const stale = (await api.tasks('game')).tasks.find((t) => t.id === 2)!;
    await api.changeTaskDates('game', 2, { startOn: null, dueOn: '2026-12-31' }, stale.updatedAt);

    fireEvent.change(within(dialog).getByLabelText('시작일'), { target: { value: '2026-12-08' } });
    await user.click(within(dialog).getByRole('button', { name: '고치기' }));
    expect(await screen.findByText(/^그 사이 다른 사람이 이 할 일을 바꿨어요/)).toHaveAttribute('role', 'alert');
    expect(screen.queryByRole('dialog', { name: '날짜 고치기' })).not.toBeInTheDocument();
    expect(await within(row('주문 목록을 한 번에 50건씩 보이기')).findByText('마감 2026-12-31')).toBeInTheDocument();
  });

  test('팀원은 남이 만들고 남이 맡은 일의 날짜를 고치지 못하고, 내가 맡은 일은 고친다', async () => {
    openAt('/p/game/tasks', 'member');
    const hud = await screen.findByRole('listitem', { name: 'HUD 그림을 새 글꼴로 바꾸기' });
    expect(within(hud).queryByRole('button', { name: '날짜 고치기' })).not.toBeInTheDocument();
    expect(within(row('로그인 화면 다듬기')).getByRole('button', { name: '날짜 고치기' })).toBeEnabled();
  });
});

describe('만들기', () => {
  test('제목이 비면 서버 문장을 보이고, 적으면 열린 일로 들어간다', async () => {
    const { user } = openAt('/p/game/tasks', 'member');
    await user.click(await screen.findByRole('button', { name: '할 일 만들기' }));
    const dialog = screen.getByRole('dialog', { name: '할 일 만들기' });
    await user.click(within(dialog).getByRole('button', { name: '만들기' }));
    expect(await within(dialog).findByText(/^제목은 1~120자예요/)).toHaveAttribute('role', 'alert');

    await user.type(within(dialog).getByLabelText('제목(한 줄)'), '결제 화면 시험 쓰기');
    await user.selectOptions(within(dialog).getByLabelText('파트'), 'qa');
    fireEvent.change(within(dialog).getByLabelText('시작일'), { target: { value: '2026-12-09' } });
    fireEvent.change(within(dialog).getByLabelText('마감'), { target: { value: '2026-12-11' } });
    await user.click(within(dialog).getByRole('button', { name: '만들기' }));

    expect(await screen.findByText('할 일(#5)을 만들었어요. 할 사람이 가져가기를 누르면 담당이 돼요.')).toBeInTheDocument();
    const made = row('결제 화면 시험 쓰기');
    expect(within(made).getByText('QA')).toBeInTheDocument();
    expect(within(made).getByText('담당 없음')).toBeInTheDocument();
    expect(within(made).getByText('2026-12-09 ~ 마감 2026-12-11')).toBeInTheDocument();
  });
});

describe('만든 뒤', () => {
  test('칩으로 걸러 둔 채 만들어도 처음 조건으로 돌아가 새 일이 보인다', async () => {
    const { user } = openAt('/p/game/tasks');
    await screen.findByRole('listitem', { name: 'HUD 그림을 새 글꼴로 바꾸기' });
    await user.click(within(screen.getByRole('group', { name: '상태' })).getByRole('button', { name: '열림' }));
    await user.click(within(screen.getByRole('group', { name: '사람' })).getByRole('button', { name: 'choi' }));
    await screen.findByRole('list', { name: '할 일 1건' });

    await user.click(screen.getAllByRole('button', { name: '할 일 만들기' })[0]);
    const dialog = screen.getByRole('dialog', { name: '할 일 만들기' });
    await user.type(within(dialog).getByLabelText('제목(한 줄)'), '새로 만든 일');
    await user.click(within(dialog).getByRole('button', { name: '만들기' }));

    expect(await screen.findByRole('listitem', { name: '새로 만든 일' })).toBeInTheDocument();
    expect(within(screen.getByRole('group', { name: '상태' })).getByRole('button', { name: '열림' })).toHaveAttribute('aria-pressed', 'true');
    expect(within(screen.getByRole('group', { name: '사람' })).getByRole('button', { name: 'choi' })).toHaveAttribute('aria-pressed', 'false');
  });
});

describe('메인 페이지', () => {
  test('지금 고치는 곳에서 할 일 번호로 건 표시는 그 할 일이 같이 보인다', async () => {
    openAt('/p/game');
    const claims = await screen.findByRole('region', { name: /^지금 고치는 곳/ });
    expect(within(claims).getByRole('link', { name: '할 일(#1) HUD 그림을 새 글꼴로 바꾸기' })).toHaveAttribute('href', '/p/game/tasks');
    expect(within(claims).getByRole('link', { name: '할 일' })).toBeInTheDocument();
  });
});

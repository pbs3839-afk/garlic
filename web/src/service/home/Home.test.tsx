import { screen, within } from '@testing-library/react';
import { describe, expect, test, vi } from 'vitest';
import { createServiceMock } from '../data/mock';
import { openAt, openWith } from '../app/testing';

// 메인 페이지의 시험. 가장 먼저 보이는 것이 프로젝트의 상태에 맞는지 본다.

describe('메인 페이지', () => {
  test('막 만든 프로젝트는 시작하기만 크게 보이고 숫자 타일은 없다', async () => {
    openAt('/p/order');
    await screen.findByRole('heading', { name: '에이전트를 붙이면 이 화면이 움직이기 시작해요' });
    expect(screen.queryByRole('list', { name: '지금 상태' })).not.toBeInTheDocument();
    expect(screen.getByRole('link', { name: '에이전트 연결하기' })).toHaveAttribute('href', '/p/order/connect');
  });

  test('쓰는 중이면 검토 시작이 가장 먼저 보이고, 숫자 타일과 작업 기록 그림이 있다', async () => {
    openAt('/p/game');
    const start = await screen.findByRole('link', { name: /^검토 시작\s*4$/ });
    expect(start).toHaveAttribute('href', '/p/game/review');
    const tiles = await screen.findByRole('list', { name: '지금 상태' });
    expect(within(tiles).getByRole('link', { name: /^검토를 기다리는 제안4건/ })).toBeInTheDocument();
    expect(screen.getByRole('img', { name: /^최근 14일 작업 기록 \d+건/ })).toBeInTheDocument();
  });

  test('연결된 에이전트 칸은 에이전트 수와 컴퓨터 수를 같이 보인다', async () => {
    const api = createServiceMock({ scenario: 'owner', delayMs: 0 });
    const overview = api.overview.bind(api);
    vi.spyOn(api, 'overview').mockImplementation(async (key) => ({ ...(await overview(key)), agents: 3, computers: 2 }));
    openWith('/p/game', api);
    const tiles = await screen.findByRole('list', { name: '지금 상태' });
    expect(within(tiles).getByRole('link', { name: /^연결된 에이전트3개컴퓨터 2대 · 사람 \d+명/ })).toHaveAttribute(
      'href',
      '/p/game/connect',
    );
  });

  test('승인자는 남의 작업 중 표시를 물어본 뒤 강제로 푼다', async () => {
    const { user } = openAt('/p/game');
    const release = await screen.findByRole('button', { name: 'kim의 작업 중 표시 강제로 풀기' });
    await user.click(release);
    const dialog = screen.getByRole('dialog', { name: '작업 중 표시 풀기' });
    await user.click(within(dialog).getByRole('button', { name: '표시 풀기' }));
    expect(await screen.findByText('kim의 작업 중 표시를 풀었어요. 그곳을 다른 에이전트가 고칠 수 있어요.')).toHaveAttribute('role', 'status');
  });
});

describe('도구 · 역할(결정 #8)', () => {
  test('지금 고치는 곳과 최근 기록에 도구가 붙고, 도구를 모르는 줄은 역할만 보인다', async () => {
    openAt('/p/game');
    await screen.findByText(/^kim의 에이전트 · Claude · 백엔드 · /);
    const claimList = document.getElementById('claims-list');
    expect(claimList).toHaveTextContent('kim의 에이전트 · Claude · 백엔드');
    expect(claimList).toHaveTextContent('choi의 에이전트 · Gemini · 디자인');
    expect(screen.getByText(/^kim의 에이전트 · Claude · 백엔드 · /)).toBeInTheDocument();
    expect(screen.getByText(/^choi의 에이전트 · Codex · 프론트 · /)).toBeInTheDocument();
    // 도구를 모르는 옛 기록(가짜 #18)은 지금처럼 역할만.
    expect(screen.getByText(/^choi의 에이전트 · 디자인 · /)).toBeInTheDocument();
  });

  test('서버가 준 도구 이름은 글자로만 보인다', async () => {
    const api = createServiceMock({ scenario: 'owner', delayMs: 0 });
    const overview = api.overview.bind(api);
    vi.spyOn(api, 'overview').mockImplementation(async (key) => {
      const base = await overview(key);
      return { ...base, claims: base.claims.map((c) => ({ ...c, tool: '<img src=x onerror=alert(1)>' })) };
    });
    openWith('/p/game', api);
    expect(await screen.findAllByText(/<img src=x onerror=alert\(1\)> · /)).not.toHaveLength(0);
    expect(document.querySelector('img[src="x"]')).toBeNull();
  });
});

describe('지금 고치는 곳 접고 펼치기', () => {
  function openWithClaims(claims: { owner: string; areas: string[] }[]) {
    const api = createServiceMock({ scenario: 'owner', delayMs: 0 });
    const overview = api.overview.bind(api);
    vi.spyOn(api, 'overview').mockImplementation(async (key) => ({
      ...(await overview(key)),
      claims: claims.map((c, i) => ({
        id: 900 + i,
        owner: c.owner,
        role: 'frontend',
        tool: null,
        areas: c.areas,
        expiresAt: Date.now() + 3_600_000,
        taskId: null,
        taskTitle: null,
      })),
    }));
    return openWith('/p/game', api);
  }
  const claimsList = () => screen.findByRole('region', { name: /^지금 고치는 곳/ });

  test('표시가 5개면 처음에 3개만 보이고 누르면 모두 보인다', async () => {
    const user = openWithClaims(['a', 'b', 'c', 'd', 'e'].map((owner) => ({ owner, areas: [`web/${owner}.ts`] })));
    const card = await claimsList();
    await within(card).findByText('a');
    expect(card.querySelectorAll('li.claim-row')).toHaveLength(3);
    const more = within(card).getByRole('button', { name: '나머지 2곳 더 보기' });
    expect(more).toHaveAttribute('aria-expanded', 'false');
    await user.click(more);
    expect(card.querySelectorAll('li.claim-row')).toHaveLength(5);
    expect(within(card).getByRole('button', { name: '접기' })).toHaveAttribute('aria-expanded', 'true');
  });

  test('표시가 3개 이하면 단추가 없다', async () => {
    openWithClaims(['a', 'b', 'c'].map((owner) => ({ owner, areas: [`web/${owner}.ts`] })));
    const card = await claimsList();
    await within(card).findByText('a');
    expect(within(card).queryByRole('button', { name: /더 보기|접기|^\+/ })).not.toBeInTheDocument();
  });

  test('영역이 10개인 표시는 4개와 +6개가 보이고 누르면 10개가 보인다', async () => {
    const areas = Array.from({ length: 10 }, (_, i) => `src/file${i}.ts`);
    const user = openWithClaims([{ owner: 'a', areas }]);
    const card = await claimsList();
    await within(card).findByText('a');
    expect(card.querySelectorAll('.areas code')).toHaveLength(4);
    const more = within(card).getByRole('button', { name: '+6개' });
    expect(more).toHaveAttribute('aria-expanded', 'false');
    await user.click(more);
    expect(card.querySelectorAll('.areas code')).toHaveLength(10);
    expect(within(card).getByRole('button', { name: '접기' })).toHaveAttribute('aria-expanded', 'true');
  });
});

describe('서버에 아직 없음', () => {
  test('이번 주 정리가 서버에 없으면 부르지 않고 "서버에 아직 없음"을 보인다', async () => {
    const api = createServiceMock({ scenario: 'owner', delayMs: 0, serverGaps: true });
    const weekly = vi.spyOn(api, 'weekly');
    openWith('/p/game', api);
    const weeklyCard = await screen.findByRole('region', { name: /^이번 주 정리/ });
    expect(within(weeklyCard).getByText('주간 요약, 오래된 항목 다시 보기, 어긋남 검사(FT-13~15, 후보).')).toBeInTheDocument();
    expect(within(weeklyCard).queryByText(/건 승인$/)).not.toBeInTheDocument();
    expect(weekly).not.toHaveBeenCalled();
  });
});

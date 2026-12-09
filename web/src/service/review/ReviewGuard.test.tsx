import { act, fireEvent, screen, within } from '@testing-library/react';
import { describe, expect, test } from 'vitest';
import { openWith } from '../app/testing';
import { ApiError } from '../data/api';
import { createServiceMock, type ServiceMock } from '../data/mock';

const FIRST = '주문 목록 API는 한 번에 50건씩 준다';

/** 승인 요청을 센다. */
function countApprovals(api: ServiceMock) {
  const counted = { n: 0 };
  const real = api.approveItem.bind(api);
  api.approveItem = (...args) => {
    counted.n += 1;
    return real(...args);
  };
  return counted;
}

/** 다음 한 번만 서버가 거절한 것처럼 던진다. */
function failOnce<K extends 'item' | 'settingChoices'>(api: ServiceMock, name: K) {
  const real = (api[name] as (...args: unknown[]) => Promise<unknown>).bind(api);
  let failed = false;
  (api as unknown as Record<string, unknown>)[name] = (...args: unknown[]) => {
    if (!failed) {
      failed = true;
      return Promise.reject(new ApiError(500, 'server_error', '서버가 잠깐 답하지 않아요.'));
    }
    return real(...args);
  };
}

describe('승인 단축키', () => {
  test('A를 누르고 있어 되풀이되는 키는 승인하지 않는다', async () => {
    const api = createServiceMock({ scenario: 'owner', delayMs: 0 });
    const approvals = countApprovals(api);
    openWith('/p/game/review', api);
    await screen.findByRole('heading', { level: 2, name: FIRST });

    act(() => {
      fireEvent.keyDown(window, { key: 'a', repeat: true });
      fireEvent.keyDown(window, { key: 'a', repeat: true });
    });
    expect(approvals.n).toBe(0);
    expect(screen.getByRole('heading', { level: 2, name: FIRST })).toBeInTheDocument();
  });

  test('대화 상자가 떠 있으면 A와 R을 받지 않는다', async () => {
    const api = createServiceMock({ scenario: 'owner', delayMs: 0 });
    const approvals = countApprovals(api);
    const user = openWith('/p/game/review', api);
    await screen.findByRole('heading', { level: 2, name: FIRST });

    const dialog = document.createElement('dialog');
    dialog.setAttribute('open', '');
    document.body.append(dialog);
    try {
      await user.keyboard('a');
      await user.keyboard('r');
      expect(approvals.n).toBe(0);
      expect(screen.queryByLabelText('반려 이유')).not.toBeInTheDocument();
    } finally {
      dialog.remove();
    }

    await user.keyboard('r');
    expect(await screen.findByLabelText('반려 이유')).toBeInTheDocument();
  });
});

describe('승인 화면의 받지 못함', () => {
  test('이력을 받지 못하면 끝없이 기다리지 않고 다시 불러오기를 보인다', async () => {
    const api = createServiceMock({ scenario: 'owner', delayMs: 0 });
    failOnce(api, 'item');
    const user = openWith('/p/game/review', api);
    await screen.findByRole('heading', { level: 2, name: FIRST });

    expect(await screen.findByText('서버가 잠깐 답하지 않아요.')).toBeInTheDocument();
    await user.click(screen.getByRole('button', { name: '다시 불러오기' }));
    expect(screen.queryByText('서버가 잠깐 답하지 않아요.')).not.toBeInTheDocument();
    expect(await screen.findByRole('heading', { level: 3, name: '이력' })).toBeInTheDocument();
    expect(screen.queryByLabelText('이력을 불러오는 중이에요')).not.toBeInTheDocument();
  });

  test('세팅의 쓰임을 받지 못하면 조용히 넘어가지 않고 알린다', async () => {
    const api = createServiceMock({ scenario: 'owner', delayMs: 0 });
    await api.addItem('game', { kind: 'setting', title: 'unslop 스킬', summary: '요약이에요.', body: '출처: 시험', reason: '', roles: ['common'] });
    failOnce(api, 'settingChoices');
    const user = openWith('/p/game/review', api);

    const problem = await screen.findByText('세팅의 쓰임(필수, 선택, 묶음)을 받지 못했어요. 서버가 잠깐 답하지 않아요.');
    await user.click(within(problem.closest('.load-error') as HTMLElement).getByRole('button', { name: '다시 불러오기' }));
    expect(screen.queryByText(/세팅의 쓰임\(필수, 선택, 묶음\)을 받지 못했어요/)).not.toBeInTheDocument();

    await user.click(await screen.findByRole('button', { name: /unslop 스킬/ }));
    expect(await screen.findByRole('region', { name: '승인하면 쓰는 방법' })).toBeInTheDocument();
  });
});

describe('받지 못함 알림과 반려 칸', () => {
  test('세팅 항목이 다 빠지면 쓰임을 받지 못했다는 알림도 내린다', async () => {
    const api = createServiceMock({ scenario: 'owner', delayMs: 0 });
    await api.addItem('game', { kind: 'setting', title: 'unslop 스킬', summary: '요약이에요.', body: '출처: 시험', reason: '', roles: ['common'] });
    failOnce(api, 'settingChoices');
    const user = openWith('/p/game/review', api);
    await screen.findByText(/세팅의 쓰임\(필수, 선택, 묶음\)을 받지 못했어요/);

    await user.click(await screen.findByRole('button', { name: /unslop 스킬/ }));
    await screen.findByRole('heading', { level: 2, name: 'unslop 스킬' });
    await user.keyboard('a');
    await screen.findByRole('heading', { level: 2, name: FIRST });
    expect(screen.queryByRole('button', { name: /unslop 스킬/ })).not.toBeInTheDocument();
    expect(screen.queryByText(/세팅의 쓰임\(필수, 선택, 묶음\)을 받지 못했어요/)).not.toBeInTheDocument();
  });

  test('이력을 다시 불러와도 열어 둔 반려 칸을 닫지 않는다', async () => {
    const api = createServiceMock({ scenario: 'owner', delayMs: 0 });
    failOnce(api, 'item');
    const user = openWith('/p/game/review', api);
    await screen.findByRole('heading', { level: 2, name: FIRST });
    await screen.findByText('서버가 잠깐 답하지 않아요.');

    await user.keyboard('r');
    await user.type(await screen.findByLabelText('반려 이유'), '근거가 없어요');
    await user.click(screen.getByRole('button', { name: '다시 불러오기' }));
    expect(await screen.findByRole('heading', { level: 3, name: '이력' })).toBeInTheDocument();
    expect(screen.getByLabelText('반려 이유')).toHaveValue('근거가 없어요');
  });
});

describe('반려 이유', () => {
  test('반려 이유를 서버에 보내지 않는다고 가짜 화면 표시 없이도 알린다', async () => {
    const api = createServiceMock({ scenario: 'owner', delayMs: 0 });
    const user = openWith('/p/game/review', api);
    await screen.findByRole('heading', { level: 2, name: FIRST });
    await user.keyboard('r');
    expect(await screen.findByText('반려 이유는 아직 서버에 저장하지 않아요. 에이전트에게도 전해지지 않아요.')).toBeInTheDocument();
  });
});

import { fireEvent, screen, waitFor } from '@testing-library/react';
import { describe, expect, test } from 'vitest';
import { openAt } from '../app/testing';

describe('팀 지식 찾기', () => {
  test('팀 지식 화면에 있을 때 맨 위 찾기 칸으로 찾아도 찾는 말이 바뀐다', async () => {
    const { user } = openAt('/p/game/items');
    const inPage = await screen.findByLabelText<HTMLInputElement>('제목과 본문에서 찾기');
    expect(inPage.value).toBe('');

    await user.type(screen.getByRole('searchbox', { name: '팀 지식에서 찾기' }), '목록{Enter}');
    expect(await screen.findByText(/"목록" 찾은 결과/)).toBeInTheDocument();
    expect(inPage.value).toBe('목록');
    expect(window.location.search).toBe(`?q=${encodeURIComponent('목록')}`);
  });

  test('화면 안에서 찾은 뒤 맨 위 칸으로 앞의 말을 다시 찾아도 따라간다', async () => {
    const { user } = openAt('/p/game/items?q=API');
    const inPage = await screen.findByLabelText<HTMLInputElement>('제목과 본문에서 찾기');
    expect(inPage.value).toBe('API');

    await user.clear(inPage);
    await user.type(inPage, '주문');
    await user.click(screen.getByRole('button', { name: '찾기' }));
    expect(await screen.findByText(/"주문" 찾은 결과/)).toBeInTheDocument();

    await user.type(screen.getByRole('searchbox', { name: '팀 지식에서 찾기' }), 'API{Enter}');
    expect(await screen.findByText(/"API" 찾은 결과/)).toBeInTheDocument();
    expect(inPage.value).toBe('API');
  });

  test('칸이 그려지자마자 친 글자를 주소의 값으로 되돌리지 않는다', async () => {
    // 칸이 붙은 바로 그때(React의 효과가 돌기 전) 친다.
    const watcher = new MutationObserver(() => {
      const box = document.querySelector<HTMLInputElement>('#items-q');
      if (!box) return;
      watcher.disconnect();
      fireEvent.change(box, { target: { value: '주문' } });
    });
    watcher.observe(document.body, { childList: true, subtree: true });

    openAt('/p/game/items?q=API');
    const inPage = await screen.findByLabelText<HTMLInputElement>('제목과 본문에서 찾기');
    await screen.findByText(/"API" 찾은 결과/);
    await waitFor(() => expect(inPage.value).toBe('주문'));
  });
});

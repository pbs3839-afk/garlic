import { screen } from '@testing-library/react';
import { describe, expect, test } from 'vitest';
import { openAt, openWith } from '../app/testing';
import { createServiceMock } from '../data/mock';

const NOTES = 'https://github.com/acme/skill/releases/tag/v0.7.0';

describe('세팅 새 버전', () => {
  test('더 새 버전이 있으면 카드에 버전과 릴리스 노트를 보여 준다', async () => {
    const api = createServiceMock({
      scenario: 'owner',
      delayMs: 0,
      settingVersions: [{ itemId: 9, pinned: '0.6.15', latest: '0.7.0', notesUrl: NOTES }],
    });
    openWith('/p/game/skills', api);

    expect(await screen.findByText('새 버전 있음: 0.6.15 → 0.7.0')).toBeInTheDocument();
    const notes = screen.getByRole('link', { name: '릴리스 노트' });
    expect(notes).toHaveAttribute('href', NOTES);
    expect(notes).toHaveAttribute('target', '_blank');
    expect(notes).toHaveAttribute('rel', 'noreferrer');
  });

  test('새 버전이 없으면 그 문장을 보여 주지 않는다', async () => {
    openAt('/p/game/skills');
    expect(await screen.findByRole('heading', { name: 'team-writing 스킬' })).toBeInTheDocument();
    expect(screen.queryByText(/새 버전 있음/)).not.toBeInTheDocument();
  });

  test('버전 목록을 못 받아도 세팅 목록은 남는다', async () => {
    const api = createServiceMock({ scenario: 'owner', delayMs: 0, settingVersionsFail: true });
    openWith('/p/game/skills', api);

    expect(await screen.findByRole('heading', { name: 'team-writing 스킬' })).toBeInTheDocument();
    expect(await screen.findByText('서버에서 문제가 생겼어요. 서버 로그를 확인해 주세요.')).toBeInTheDocument();
  });
});

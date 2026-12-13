import { render, screen, within } from '@testing-library/react';
import { describe, expect, test, vi } from 'vitest';
import { labelsOf } from '../../common/labels';
import type { ProjectDetail, ReviewItem } from '../data/api';
import { ReviewDetail } from './ReviewDetail';

const SHA = '0123456789abcdef0123456789abcdef01234567';

const item: ReviewItem = {
  id: 41,
  kind: 'setting',
  title: 'React 화면 시험 순서를 알려 주는 스킬',
  summary: 'React 컴포넌트 시험을 쓰는 순서를 알려 줘요.',
  body: `출처: https://github.com/acme/skills/blob/${SHA}/react/SKILL.md`,
  reason: '할 일 화면을 React로 고치는 일이 이어지고 있어요.',
  roles: ['frontend'],
  author: 'kim',
  via: 'agent',
  createdAt: Date.now() - 3_600_000,
  updatedAt: Date.now() - 3_600_000,
  replaces: null,
  setting: true,
  guard: null,
  recommendation: {
    role: 'frontend',
    tool: 'Claude',
    repo: 'acme/skills',
    path: 'react/SKILL.md',
    url: `https://github.com/acme/skills/blob/${SHA}/react/SKILL.md`,
    commitSha: SHA,
    stars: 80,
    pushedAt: Date.now() - 2 * 86_400_000,
    license: 'MIT',
  },
};

const project = {
  roles: [{ key: 'frontend', label: '프런트엔드', forAll: false, active: true, suggestSkills: true }],
  kinds: [{ key: 'setting', label: 'AI 세팅', needsApproval: true, needsReason: false, active: true }],
} as unknown as ProjectDetail;

function show(review: ReviewItem) {
  const noop = vi.fn();
  render(
    <ReviewDetail
      ref={null}
      item={review}
      detail={null}
      detailError=""
      onRetryDetail={noop}
      labels={labelsOf(project)}
      conflictCount={0}
      mode="view"
      edit={{ title: '', summary: '' }}
      busy={false}
      error=""
      canDecide
      settingUse={null}
      onBack={noop}
      onMode={noop}
      onEdit={noop}
      onStartEdit={noop}
      onApprove={noop}
      onReject={noop}
      onSaveEdit={noop}
    />,
  );
}

describe('추천으로 올라온 세팅', () => {
  test('추천 칩과 커밋에 고정한 출처, 원문을 읽으라는 안내가 보인다', () => {
    show(item);
    expect(screen.getByText('추천')).toBeInTheDocument();
    const facts = screen.getByRole('region', { name: '추천 근거' });
    const link = within(facts).getByRole('link', { name: 'acme/skills/react/SKILL.md' });
    expect(link).toHaveAttribute('href', item.recommendation!.url);
    expect(link).toHaveAttribute('rel', 'noopener noreferrer');
    expect(within(facts).getByText(/커밋 0123456에 고정/)).toBeInTheDocument();
    expect(within(facts).getByText(/별 80개 · 라이선스 MIT/)).toBeInTheDocument();
    expect(within(facts).getByText('프런트엔드 파트 에이전트(Claude)')).toBeInTheDocument();
    expect(within(facts).getByText(/승인하기 전에 출처를 열어 원문을 읽어 주세요/)).toBeInTheDocument();
  });

  test('추천이 아니면 근거 상자와 칩이 없다', () => {
    show({ ...item, recommendation: null });
    expect(screen.queryByRole('region', { name: '추천 근거' })).not.toBeInTheDocument();
    expect(screen.queryByText('추천')).not.toBeInTheDocument();
  });
});

import type { Guard, GuardKind } from '../data/api';
import { Chip } from './Chips';

/** 규칙을 지키는 수단의 이름. 기계 검사가 없으면 "사람 판단"이에요. */
export const GUARD_LABEL: Record<GuardKind, string> = { lint: '린트', test: '시험', hook: '훅' };

/** 에이전트가 brief에서 이 규칙을 어떻게 받는지. 사람이 표시를 믿고 정하도록 결과를 같이 보여 줘요. */
export function guardEffect(guard: Guard | null): string {
  if (!guard) return '기계 검사가 없어요. 에이전트는 brief에서 제목을 읽고 판단으로 지켜요.';
  if (guard.kind === 'hook') return '훅은 그 도구에서만 돌아요. 에이전트는 brief에서 제목과 훅 위치를 같이 받아요.';
  return 'PR마다 CI가 돌린다고 보고, 에이전트는 brief에서 제목 대신 검사 위치만 받아요. CI에서 실제로 도는지 확인해 주세요.';
}

/** 목록과 상세에 붙는 작은 표시. 사람 판단이면 아무것도 붙이지 않아요. */
export function GuardChip({ guard }: { guard: Guard | null }) {
  if (!guard) return null;
  return <Chip className="guard-chip">검사: {GUARD_LABEL[guard.kind]}</Chip>;
}

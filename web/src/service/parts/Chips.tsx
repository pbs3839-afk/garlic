import type { ReactNode } from 'react';
import { ROLE_LABEL, type ProjectRole } from '../data/api';

// 작은 이름표. 색만으로 구분하지 않고 늘 글자를 같이 쓴다.

/** 분류 칩. 분류 키마다 색이 있다(styles/tokens.css의 --kind-*). 모르는 키는 기본 색이다. */
export function Kind({ kind, children }: { kind: string; children: ReactNode }) {
  return <span className={`kind kind-${kind}`}>{children}</span>;
}

/** 살아 있는지(on)와 끝났거나 꺼졌는지(off). 앞에 같은 색 점이 붙는다. */
export function Status({ on, children }: { on: boolean; children: ReactNode }) {
  return <span className={on ? 'status on' : 'status off'}>{children}</span>;
}

/** 회색 테두리 칩. 받는 파트, PR, 근거 항목 같은 덧붙은 값이다. */
export function Chip({ children, className }: { children: ReactNode; className?: string }) {
  return <span className={className ? `chip ${className}` : 'chip'}>{children}</span>;
}

/** 프로젝트 안의 자리. 주인만 연두색이다. */
export function RoleChip({ role }: { role: ProjectRole }) {
  return <span className={role === 'owner' ? 'role-chip role-owner' : 'role-chip'}>{ROLE_LABEL[role]}</span>;
}

/** 이름의 첫 글자를 담은 동그라미. 장식이라 이름은 옆 글자가 전한다. */
export function Avatar({ name, small }: { name: string; small?: boolean }) {
  return (
    <span className={small ? 'avatar small' : 'avatar'} aria-hidden="true">
      {name.slice(0, 1).toUpperCase()}
    </span>
  );
}

import type { ReactNode } from 'react';

/** 제목 옆의 작은 요약 숫자들. 숫자는 각 줄 안에서 <b>로 감싼다. */
export function MiniStats({ label, children }: { label: string; children: ReactNode }) {
  return (
    <ul className="mini-stats" aria-label={label}>
      {children}
    </ul>
  );
}

import type { ReactNode } from 'react';
import { useService } from '../data/context';

/**
 * 가짜: 설계에 없는 것을 임시로 넣은 자리. 번호는 docs/design/service-flow/README.md의 "사람이 정할 것"이다.
 * 서버를 붙일 때: 정해지면 이 표시를 지운다. 진짜 화면에는 넣지 않는다.
 */
export function Undecided({ n, children }: { n: number; children: ReactNode }) {
  const { notes } = useService();
  if (!notes) return null;
  return (
    <span className="undecided">
      <b>정할 것 {n}</b> {children}
    </span>
  );
}

/** "정할 것" 여럿을 한 줄에 모은다. */
export function Notes({ children }: { children: ReactNode }) {
  return <div className="notes">{children}</div>;
}

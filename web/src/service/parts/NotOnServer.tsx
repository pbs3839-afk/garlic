import type { ReactNode } from 'react';
import type { MissingFeature } from '../data/api';
import { useService } from '../data/context';

/** 이 기능이 지금 붙은 서버에 없는지. 진짜 구현은 SERVER_MISSING, 가짜 구현은 보통 비어 있다. */
export function useMissing(feature: MissingFeature): boolean {
  return useService().api.missing.has(feature);
}

/**
 * 서버에 아직 없는 기능의 자리. 진짜 서버에 붙었을 때(api.missing에 든 기능) 단추나 값 대신 이것을 보인다.
 * 가짜 값을 진짜처럼 보이지 않으려고 둔다. what은 무엇이 없는지("설정 바꾸기"), children은 그동안 어떻게 하는지다.
 */
export function NotOnServer({ what, children }: { what: string; children?: ReactNode }) {
  return (
    <p className="not-on-server" role="note">
      <b>서버에 아직 없음</b>
      <span>
        {what}
        {children && <> {children}</>}
      </span>
    </p>
  );
}

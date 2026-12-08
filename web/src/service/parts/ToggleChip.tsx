import type { ReactNode } from 'react';

/**
 * 여럿 가운데 몇 개를 고르는 칩. 눌러서 켜고 끈다(aria-pressed).
 * 하나를 켜고 끄는 뜻이면 Switch를, 하나만 고르는 뜻이면 Tabs나 select를 쓴다.
 */
export function ToggleChip({ pressed, onChange, children }: { pressed: boolean; onChange: (pressed: boolean) => void; children: ReactNode }) {
  return (
    <button type="button" className="toggle-chip" aria-pressed={pressed} onClick={() => onChange(!pressed)}>
      {children}
    </button>
  );
}

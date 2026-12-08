import { motion, useReducedMotion } from 'motion/react';
import { useId, useRef, type KeyboardEvent, type ReactNode } from 'react';

interface TabOption<T extends string> {
  value: T;
  label: ReactNode;
}

interface TabsProps<T extends string> {
  /** 탭 묶음의 이름. 화면 읽기 프로그램이 읽는다. */
  label: string;
  value: T;
  options: TabOption<T>[];
  onChange: (value: T) => void;
  /** 세로로 늘어놓은 탭(설정의 하위 메뉴). 화살표 위아래로도 옮긴다. */
  vertical?: boolean;
  /** 탭마다 내용 칸(tabpanel)이 따로 있으면 그 id의 앞머리. 탭은 {앞머리}-tab-{값}, 칸은 {앞머리}-panel-{값}이다. */
  panelIdPrefix?: string;
  className?: string;
}

/**
 * 둥근 알약 모양의 탭. 거르기(분류, 파트)와 설정의 하위 메뉴가 같이 쓴다.
 * 키보드: 화살표로 옆 탭으로 옮기면서 고른다. Home과 End는 처음과 끝. Tab 키는 고른 탭 하나에만 멈춘다.
 * 고른 탭의 남색 바탕은 motion의 layout 애니메이션으로 옆 탭까지 미끄러져 간다. 움직임을 줄이라고 해 둔 컴퓨터에서는 바로 옮긴다.
 */
export function Tabs<T extends string>({ label, value, options, onChange, vertical, panelIdPrefix, className }: TabsProps<T>) {
  const group = useId();
  const reduce = useReducedMotion();
  const buttons = useRef<(HTMLButtonElement | null)[]>([]);

  function onKey(event: KeyboardEvent<HTMLButtonElement>, index: number) {
    const last = options.length - 1;
    const back = event.key === 'ArrowLeft' || (vertical && event.key === 'ArrowUp');
    const forward = event.key === 'ArrowRight' || (vertical && event.key === 'ArrowDown');
    let next = -1;
    if (forward) next = index === last ? 0 : index + 1;
    else if (back) next = index === 0 ? last : index - 1;
    else if (event.key === 'Home') next = 0;
    else if (event.key === 'End') next = last;
    if (next < 0) return;
    event.preventDefault();
    onChange(options[next].value);
    buttons.current[next]?.focus();
  }

  return (
    <div
      className={className ? `pill-tabs ${className}` : 'pill-tabs'}
      role="tablist"
      aria-label={label}
      aria-orientation={vertical ? 'vertical' : undefined}
    >
      {options.map((option, index) => {
        const on = option.value === value;
        return (
          <button
            key={option.value}
            ref={(element) => {
              buttons.current[index] = element;
            }}
            type="button"
            role="tab"
            id={panelIdPrefix && `${panelIdPrefix}-tab-${option.value}`}
            aria-controls={panelIdPrefix && `${panelIdPrefix}-panel-${option.value}`}
            aria-selected={on}
            tabIndex={on ? 0 : -1}
            onClick={() => onChange(option.value)}
            onKeyDown={(event) => onKey(event, index)}
          >
            {on && (
              <motion.span
                className="pill-tabs-on"
                layoutId={group}
                aria-hidden="true"
                transition={reduce ? { duration: 0 } : { type: 'spring', stiffness: 520, damping: 38 }}
              />
            )}
            <span className="pill-tabs-label">{option.label}</span>
          </button>
        );
      })}
    </div>
  );
}

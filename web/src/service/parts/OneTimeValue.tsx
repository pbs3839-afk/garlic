import { useRef, type ReactNode } from 'react';
import { CopyButton } from './Copy';

interface OneTimeValueProps {
  id: string;
  /** 무엇인지. 글 상자의 라벨이다. */
  label: string;
  value: string;
  copyLabel: string;
  /** 다시 볼 수 없다는 것과 다음에 할 일. 주황 글로 보인다. */
  children: ReactNode;
}

/**
 * 서버가 한 번만 주는 값(에이전트 토큰, 초대 링크). 이 화면의 React 상태에만 두고, 떠나면 다시 볼 수 없다고 알린다.
 * 값은 글자로만 넣는다. 링크도 누르는 링크로 만들지 않는다.
 */
export function OneTimeValue({ id, label, value, copyLabel, children }: OneTimeValueProps) {
  const ref = useRef<HTMLTextAreaElement>(null);
  return (
    <div className="once-box">
      <label htmlFor={id}>{label}</label>
      <textarea id={id} ref={ref} readOnly rows={1} value={value} spellCheck={false} />
      <div className="once-row">
        <CopyButton text={value} target={() => ref.current} label={copyLabel} />
      </div>
      <p className="warn-text">{children}</p>
    </div>
  );
}

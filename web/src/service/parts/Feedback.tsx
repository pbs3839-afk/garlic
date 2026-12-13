import type { ReactNode } from 'react';
import { Link } from '../app/router';
import { Icon, type IconName } from './Icon';

// 알리는 글 한 벌. 어떤 화면에서든 같은 뜻이면 같은 부품을 쓴다.
// - 받지 못함: LoadError(빨간 상자, 다시 불러오기 단추)
// - 한 일이 거절됨: ErrorText(빨간 글, role=alert). 서버가 준 문장을 그대로 넣는다.
// - 한 일이 끝남: Notice(초록 글, role=status)
// - 미리 알려 둘 것: Callout(주황 warn, 빨강 danger 띠). 다른 화면에서 한 일의 결과를 옮겨 와 알릴 때는 초록 ok 띠.
// ErrorText와 Notice는 비어 있어도 그려 둔다. 화면 읽기 프로그램은 처음부터 있던 칸이 바뀔 때만 읽는다. 빈 칸은 CSS가 크기 없이 감춘다(display: none은 쓰지 않는다).

/** 받지 못했을 때. 서버가 준 문장을 그대로 보여 주고 다시 받는 단추를 둔다. */
export function LoadError({ message, onRetry }: { message: string; onRetry?: () => void }) {
  return (
    <div className="load-error" role="alert">
      <p>{message}</p>
      {onRetry && (
        <button type="button" onClick={onRetry}>
          다시 불러오기
        </button>
      )}
    </div>
  );
}

/** 누른 일이 거절됐을 때의 글. id는 입력 칸의 aria-describedby로 잇는다. */
export function ErrorText({ message, id }: { message: string; id?: string }) {
  return (
    <p className="error-text" id={id} role="alert">
      {message}
    </p>
  );
}

/** 누른 일이 끝났을 때의 글. */
export function Notice({ message }: { message: string }) {
  return (
    <p className="notice" role="status">
      {message}
    </p>
  );
}

/** 미리 알려 둘 것. warn은 주의, danger는 되돌릴 수 없거나 막힌 것, ok는 앞 화면에서 끝낸 일이다. */
export function Callout({
  tone,
  role,
  className,
  children,
}: {
  tone: 'warn' | 'danger' | 'ok';
  role?: 'note' | 'alert' | 'status';
  className?: string;
  children: ReactNode;
}) {
  return (
    <p className={`callout ${tone}${className ? ` ${className}` : ''}`} role={role}>
      {children}
    </p>
  );
}

interface EmptyStateProps {
  /** 그림이 없으면 글만 둔다. 거른 결과가 없을 때처럼 가벼운 빈 화면이다. */
  icon?: IconName;
  /** 할 일을 다 끝내서 빈 것이면 그림 바탕을 연두색으로 한다. */
  done?: boolean;
  title: string;
  text: string;
  /** 다음에 할 일. 링크(to)나 단추(onClick) 하나다. */
  action?: { label: string; to: string } | { label: string; onClick: () => void };
}

/** 보여 줄 것이 없을 때. 왜 비었는지와 다음에 할 일 하나를 적는다. */
export function EmptyState({ icon, done, title, text, action }: EmptyStateProps) {
  return (
    <div className="sheet empty-state">
      {icon && (
        <span className={done ? 'empty-icon done' : 'empty-icon'} aria-hidden="true">
          <Icon name={icon} size={28} />
        </span>
      )}
      <h2>{title}</h2>
      <p>{text}</p>
      {action &&
        ('to' in action ? (
          <Link className="button primary" to={action.to}>
            {action.label}
          </Link>
        ) : (
          <button type="button" className="primary" onClick={action.onClick}>
            {action.label}
          </button>
        ))}
    </div>
  );
}

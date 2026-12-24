import type { ReactNode } from 'react';
import { Logo } from '../../parts/Brand';
import { Link, PATH } from '../router';

const STEPS = ['개인/회사 고르기', '로그인', '프로젝트 고르기나 만들기'];

/**
 * 고르기, 로그인, 프로젝트 만들기, 초대 받기가 같이 쓰는 틀. 넓으면 왼쪽에 남색 브랜드 칸, 오른쪽에 할 일.
 * step은 처음 쓰는 순서의 몇 번째인지다. 순서 밖의 화면(초대 받기)은 넘기지 않고, 그러면 순서 목록을 그리지 않는다.
 */
export function AuthLayout({ children, aside, step }: { children: ReactNode; aside?: ReactNode; step?: 1 | 2 | 3 }) {
  return (
    <div className="auth">
      <aside className="auth-brand">
        <Link className="auth-logo" to={PATH.LANDING} aria-label="Garlic 첫 화면으로">
          <Logo tone="light" height={34} />
        </Link>
        <div className="auth-brand-body">
          {aside ?? (
            <>
              <p className="auth-big">
                에이전트는 제안하고,
                <br />
                사람이 정해요.
              </p>
              <p>팀의 결정, 규칙, 파트 간 약속을 한곳에 두고 모든 에이전트가 같은 것을 읽게 해요.</p>
            </>
          )}
        </div>
        {step !== undefined && (
          <ol className="auth-flow" aria-label="처음 쓰는 순서">
            {STEPS.map((text, index) => (
              <li
                key={text}
                className={index + 1 === step ? 'on' : index + 1 < step ? 'done' : ''}
                aria-current={index + 1 === step ? 'step' : undefined}
              >
                {text}
              </li>
            ))}
          </ol>
        )}
      </aside>
      <main className="auth-main">{children}</main>
    </div>
  );
}

import { AuthLayout } from '../app/layout/AuthLayout';
import { Icon } from '../parts/Icon';
import { PageTitle, useDocumentTitle } from '../parts/Page';
import { Notes, Undecided } from '../parts/Undecided';
import { Link, PATH, withNext } from '../app/router';

/** 개인과 회사 고르기. 이 화면의 일은 둘 가운데 하나를 누르는 것이다. 회사는 준비 중이라 누를 수 없다. */
export function Choose({ next }: { next: string | null }) {
  useDocumentTitle('어떻게 쓸지 고르기');
  return (
    <AuthLayout step={1}>
      <div className="auth-card">
        <PageTitle sub="고르면 그 방식으로 로그인해요. 처음이면 계정이 만들어져요.">어떻게 쓰나요?</PageTitle>
        <ul className="who">
          <li>
            <Link className="who-choice" to={withNext(PATH.LOGIN, next)}>
              <span className="who-icon" aria-hidden="true">
                <Icon name="users" size={24} />
              </span>
              <span className="who-text">
                <b>개인 계정으로</b>
                <span>구글 계정으로 들어가요. 각자 계정으로 모이는 팀도 여기예요.</span>
              </span>
              <Icon name="arrow" size={20} />
            </Link>
          </li>
          <li>
            <div className="who-choice off" aria-disabled="true">
              <span className="who-icon" aria-hidden="true">
                <Icon name="folder" size={24} />
              </span>
              <span className="who-text">
                <b>
                  회사 계정으로 <span className="soon">준비 중</span>
                </b>
                <span>회사 계정을 연동해 들어가요. 아직 시험할 수 없어서 막아 두었어요.</span>
              </span>
            </div>
          </li>
        </ul>
        <Notes>
          <Undecided n={15}>회사 계정 연동의 방식(지금은 준비 중)</Undecided>
        </Notes>
      </div>
    </AuthLayout>
  );
}

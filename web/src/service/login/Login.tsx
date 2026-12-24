import { useEffect, useState, type MouseEvent } from 'react';
import { messageOf } from '../data/api';
import { useService } from '../data/context';
import type { ServiceMock } from '../data/mock';
import { AuthLayout } from '../app/layout/AuthLayout';
import googleG from '../parts/brand/google-g.svg';
import { Callout, ErrorText } from '../parts/Feedback';
import { Icon } from '../parts/Icon';
import { PageTitle, useDocumentTitle } from '../parts/Page';
import { Notes, Undecided } from '../parts/Undecided';
import { landingFor, Link, navigate, PATH, withNext } from '../app/router';

export function Login({ next, refused = false }: { next: string | null; refused?: boolean }) {
  const { api, setAccount } = useService();
  const [leaving, setLeaving] = useState(false);
  const [error, setError] = useState('');
  const [refusal, setRefusal] = useState('');
  useDocumentTitle('로그인');

  useEffect(() => {
    if (!refused) return;
    api
      .loginRefusal()
      .then((found) => {
        if (found) setRefusal(found.message);
      })
      .catch((problem: unknown) => setError(messageOf(problem)));
    navigate(withNext(PATH.LOGIN, next), { replace: true });
  }, [api, refused, next]);

  const back = next ?? PATH.LOGIN;
  const fakeSignIn = (api as Partial<ServiceMock>).fakeSignIn;

  async function click(event: MouseEvent<HTMLAnchorElement>) {
    setLeaving(true);
    if (!fakeSignIn) return;
    event.preventDefault();
    setError('');
    try {
      const account = await fakeSignIn();
      setAccount(account);
      navigate(landingFor(account, next), { replace: true });
    } catch (problem) {
      setError(messageOf(problem));
      setLeaving(false);
    }
  }

  return (
    <AuthLayout step={2}>
      <div className="auth-card">
        <Link to={withNext(PATH.START, next)} className="back-link">
          ← 다시 고르기
        </Link>
        <PageTitle sub="구글 계정으로 들어가요.">로그인</PageTitle>
        {refusal && (
          <Callout tone="danger" role="alert">
            <b>들어올 수 없어요.</b> {refusal}
          </Callout>
        )}
        {next === PATH.INVITE && (
          <Callout tone="warn" role="note">
            초대를 받으려면 초대받은 메일의 구글 계정으로 로그인해 주세요.
          </Callout>
        )}
        <p className="chosen">
          <span className="who-icon small" aria-hidden="true">
            <Icon name="users" size={18} />
          </span>
          <span>
            고른 방식: <b>개인 계정</b>
          </span>
        </p>
        <a className="gsi-button" href={api.signInUrl(back)} onClick={(event) => void click(event)} aria-describedby="login-google-note login-error">
          <span className="gsi-state" aria-hidden="true" />
          <span className="gsi-wrap">
            <img className="gsi-icon" src={googleG} width={20} height={20} alt="" />
            <span className="gsi-text">Google 계정으로 계속</span>
          </span>
        </a>
        <p className="help" id="login-google-note" role="status">
          {leaving ? '구글의 계정 고르기 화면으로 가는 중이에요.' : '누르면 구글의 계정 고르기 화면으로 갔다가 돌아와요. 그 화면은 구글이 보여 줘요.'}
        </p>
        <ErrorText id="login-error" message={error} />
        <ul className="facts">
          <li>구글에서 받는 것은 구글 계정의 고유 번호, 메일 주소, 이름이에요. 비밀번호는 받지 않아요.</li>
          <li>구글 계정이 있으면 누구나 들어와요. 처음 들어오면 계정과 개인 공간이 생겨요.</li>
          <li>이 화면에 토큰을 넣을 일은 없어요. 토큰은 에이전트를 붙일 때만 써요.</li>
          <li>
            무엇을 어떻게 두는지는 <Link to={PATH.PRIVACY}>개인정보처리방침</Link>에 있어요.
          </li>
        </ul>
        <Notes>
          <Undecided n={17}>구글 단추의 글꼴 Roboto를 우리 서버에 두어 내줄지. 지금은 지침의 대체 글꼴(Arial)이에요</Undecided>
        </Notes>
      </div>
    </AuthLayout>
  );
}

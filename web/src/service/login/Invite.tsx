import { useState } from 'react';
import { dateTime } from '../../common/format';
import { Skeleton } from '../../common/labels';
import { ApiError, messageOf, ROLE_ABOUT, ROLE_LABEL, type Invitation } from '../data/api';
import { useService } from '../data/context';
import { useLoad } from '../data/useLoad';
import { AuthLayout } from '../app/layout/AuthLayout';
import { Callout, ErrorText, LoadError } from '../parts/Feedback';
import { PageTitle, useDocumentTitle } from '../parts/Page';
import { Link, navigate, PATH, projectPath } from '../app/router';

// 초대 받기(/invite). 초대 링크(/invite/{값})를 열면 서버가 값을 쿠키로 옮기고 이 화면으로 보낸다. 로그인하지 않았으면 ServiceApp이 로그인으로 먼저 보낸다.
// 일: 누가 어느 프로젝트에 어떤 자리로 불렀는지 보고 수락한다. 초대한 메일과 로그인한 메일이 같아야 수락된다.

/** 받아 둔 초대가 없거나(404) 끝났을 때(409). 서버 문장을 그대로 보이고 내 프로젝트로 가는 길을 둔다. */
function Closed({ title, message }: { title: string; message: string }) {
  return (
    <>
      <PageTitle>{title}</PageTitle>
      <LoadError message={message} />
      <p>
        <Link to={PATH.PROJECTS}>내 프로젝트로</Link>
      </p>
    </>
  );
}

export function Invite() {
  const { api, account } = useService();
  const invitation = useLoad(() => api.invitation(), [api]);
  useDocumentTitle('초대 받기');

  let body;
  if (invitation.data) {
    body = <Offer invitation={invitation.data} />;
  } else if (invitation.status === 404) {
    body = <Closed title="받아 둔 초대가 없어요" message={invitation.error} />;
  } else if (invitation.status === 409) {
    body = <Closed title="끝난 초대예요" message={invitation.error} />;
  } else if (invitation.error) {
    body = (
      <>
        <PageTitle>초대를 불러오지 못했어요</PageTitle>
        <LoadError message={invitation.error} onRetry={invitation.reload} />
      </>
    );
  } else {
    body = <Skeleton label="초대를 불러오는 중이에요" rows={3} />;
  }

  return (
    <AuthLayout
      aside={
        <>
          <p className="auth-big">초대받은 프로젝트에 들어가요.</p>
          <p>수락하면 그 프로젝트의 자리가 생기고, 내 에이전트를 붙여 같은 결정과 규칙을 읽게 돼요.</p>
        </>
      }
    >
      <div className="auth-card" aria-busy={invitation.loading}>
        {body}
        {account && <p className="help">지금 로그인한 메일: {account.me.email}</p>}
      </div>
    </AuthLayout>
  );
}

function Offer({ invitation }: { invitation: Invitation }) {
  const { api, refreshAccount, setAccount } = useService();
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<ApiError | null>(null);
  const otherEmail = !invitation.forMe || error?.status === 403;

  async function accept() {
    setBusy(true);
    setError(null);
    try {
      const joined = await api.acceptInvite();
      await refreshAccount();
      navigate(`${projectPath(joined.key, 'connect')}?joined=1`, { replace: true });
    } catch (problem) {
      setError(problem instanceof ApiError ? problem : new ApiError(0, 'unknown', messageOf(problem)));
      setBusy(false);
    }
  }

  async function signInAgain() {
    setBusy(true);
    try {
      await api.signOut();
      // 계정을 비우면 ServiceApp이 /login?next=/invite 로 보낸다. 초대는 쿠키에 남아 있어서 다시 로그인하면 이 화면으로 돌아온다.
      setAccount(null);
    } catch (problem) {
      setError(problem instanceof ApiError ? problem : new ApiError(0, 'unknown', messageOf(problem)));
      setBusy(false);
    }
  }

  return (
    <>
      <PageTitle sub={`${invitation.invitedBy}님이 불렀어요.`}>{invitation.projectLabel}에 초대받았어요</PageTitle>
      <dl className="facts-list" aria-label="초대 내용">
        <dt>프로젝트</dt>
        <dd>
          {invitation.projectLabel} <code>{invitation.project}</code>
        </dd>
        <dt>자리</dt>
        <dd>
          <b>{ROLE_LABEL[invitation.role]}</b> · {ROLE_ABOUT[invitation.role]}
        </dd>
        <dt>부른 사람</dt>
        <dd>{invitation.invitedBy}</dd>
        <dt>받는 메일</dt>
        <dd>{invitation.email}</dd>
        <dt>기한</dt>
        <dd>{dateTime(invitation.expiresAt)}까지 한 번 쓸 수 있어요</dd>
      </dl>

      {!invitation.forMe && (
        <Callout tone="danger" role="note">
          이 초대는 다른 메일({invitation.email})로 왔어요. 그 메일의 구글 계정으로 다시 로그인해야 수락돼요.
        </Callout>
      )}
      <ErrorText message={error?.message ?? ''} />

      {otherEmail ? (
        <button type="button" className="primary large wide" disabled={busy} onClick={() => void signInAgain()}>
          {busy ? '로그아웃하는 중이에요' : '로그아웃하고 다른 계정으로 로그인'}
        </button>
      ) : (
        <button type="button" className="primary large wide" disabled={busy} onClick={() => void accept()}>
          {busy ? '수락하는 중이에요' : '초대 수락'}
        </button>
      )}
    </>
  );
}

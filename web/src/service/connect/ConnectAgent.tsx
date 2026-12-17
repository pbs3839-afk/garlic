import { useState } from 'react';
import { clock } from '../../common/format';
import { Skeleton } from '../../common/labels';
import { browser, canLeaveTo, isLoopback } from './agentLogin';
import { AGENT_SCOPE_ABOUT, ApiError, HOSTED_LABEL, HOSTED_PLACE, HOSTED_RETURN, messageOf, type AgentLoginRequest } from '../data/api';
import { useService } from '../data/context';
import { useLoad } from '../data/useLoad';
import { AuthLayout } from '../app/layout/AuthLayout';
import { Callout, ErrorText, LoadError } from '../parts/Feedback';
import { PageTitle, useDocumentTitle } from '../parts/Page';
import { useArmed } from '../parts/useArmed';
import { Link, PATH, projectPath } from '../app/router';

// 에이전트 로그인의 동의 화면(/connect-agent?request=값). 설계는 docs/agent-login.md의 "흐름"과 "동의 화면".
// 에이전트가 /oauth/authorize를 열면 서버가 요청을 10분 두고 이 화면으로 보낸다. 로그인하지 않았으면 ServiceApp이 로그인으로 먼저 보낸다.
// 일: 어느 프로그램을 어느 프로젝트에 붙이려는지 보고 붙이거나 거절한다. 누르면 서버 답의 redirectTo로 옮겨 간다.
// 폼으로 보내지 않는 것은 서버 CSP의 form-action 'self' 때문이다. 폼을 보낸 뒤 localhost로 넘기면 브라우저가 막는다.
// 서버가 준 글(clientName, redirectUri)은 글자로만 보인다. 링크의 주소로 쓰지 않는다.

/** 요청을 받지 못했을 때. 서버 문장을 그대로 보인다. */
function Closed({ title, message, home }: { title: string; message: string; home?: boolean }) {
  return (
    <>
      <PageTitle focus>{title}</PageTitle>
      <LoadError message={message} />
      {home && (
        <p>
          <Link to={PATH.PROJECTS}>내 프로젝트로</Link>
        </p>
      )}
    </>
  );
}

export function ConnectAgent({ request }: { request: string | null }) {
  const { api, account } = useService();
  // 주소에 요청 값이 없으면 서버에 묻지 않는다.
  const loaded = useLoad(() => (request === null ? Promise.resolve(null) : api.agentLoginRequest(request)), [api, request]);
  useDocumentTitle('에이전트 붙이기');

  let body;
  if (loaded.status === 404) {
    body = <Closed title="로그인 요청을 찾지 못했어요" message={loaded.error} />;
  } else if (loaded.status === 403) {
    body = <Closed title="에이전트를 붙일 수 없어요" message={loaded.error} home />;
  } else if (loaded.data && request !== null) {
    body = <Offer id={request} request={loaded.data} reload={loaded.reload} />;
  } else if (loaded.data === null) {
    body = <Closed title="로그인 요청이 없어요" message="주소에 로그인 요청 값이 없어요. 에이전트에서 다시 로그인해 주세요." />;
  } else if (loaded.error) {
    body = (
      <>
        <PageTitle focus>로그인 요청을 불러오지 못했어요</PageTitle>
        <LoadError message={loaded.error} onRetry={loaded.reload} />
      </>
    );
  } else {
    body = <Skeleton label="로그인 요청을 불러오는 중이에요" rows={3} />;
  }

  return (
    <AuthLayout
      aside={
        <>
          <p className="auth-big">에이전트를 내 계정으로 붙여요.</p>
          <p>토큰을 복사해 넣지 않아요. 에이전트가 토큰을 받아 두고, 사람은 보지 않아요.</p>
        </>
      }
    >
      <div className="auth-card" aria-busy={loaded.loading}>
        {body}
        {account && <p className="help">지금 로그인한 메일: {account.me.email}</p>}
      </div>
    </AuthLayout>
  );
}

/** 누른 뒤의 상태. left는 에이전트로 옮겨 가는 중이고, closed는 더 할 것이 없는 거절(404, 403, 이 컴퓨터가 아닌 주소)이다. */
type Outcome = { kind: 'left'; approved: boolean } | { kind: 'closed' } | null;

function Offer({ id, request, reload }: { id: string; request: AgentLoginRequest; reload: () => void }) {
  const { api } = useService();
  const [busy, setBusy] = useState<'approve' | 'deny' | null>(null);
  const [error, setError] = useState<ApiError | null>(null);
  const [outcome, setOutcome] = useState<Outcome>(null);
  const [startEnded, setStartEnded] = useState(false);
  const full = request.logins >= request.loginLimit;
  const notStarted = request.needsStart || startEnded;
  const local = isLoopback(request.redirectUri);
  const hosted = request.hostedService;
  // 붙이기는 창에 포커스가 있고 화면이 보인 뒤 0.7초가 지나야 켠다(더블클릭재킹). 거절은 바로 눌러도 된다.
  const armed = useArmed();

  async function answer(approve: boolean) {
    setBusy(approve ? 'approve' : 'deny');
    setError(null);
    try {
      const { redirectTo } = approve ? await api.approveAgentLogin(id) : await api.denyAgentLogin(id);
      // 서버가 확인한 주소지만 옮겨 가도 되는 곳이 아니면 옮겨 가지 않는다. 화면이 주소를 만들지 않는다.
      if (!canLeaveTo(redirectTo)) {
        setError(
          new ApiError(0, 'not_allowed_redirect', '돌아갈 주소가 이 컴퓨터의 프로그램이나 Claude, Cursor 클라우드가 아니라서 옮겨 가지 않았어요. 에이전트에서 다시 로그인해 주세요.'),
        );
        setOutcome({ kind: 'closed' });
        return;
      }
      setOutcome({ kind: 'left', approved: approve });
      browser.assign(redirectTo);
    } catch (problem) {
      const failed = problem instanceof ApiError ? problem : new ApiError(0, 'unknown', messageOf(problem));
      if (failed.code === 'hosted_not_started') {
        setStartEnded(true);
        reload();
        return;
      }
      setError(failed);
      // 요청이 없어졌거나(404) 자리가 없으면(403) 다시 눌러도 같다. 409(연결이 너무 많음)는 끊고 다시 누를 수 있다.
      if (failed.status === 404 || failed.status === 403) setOutcome({ kind: 'closed' });
    } finally {
      setBusy(null);
    }
  }

  const connectPage = projectPath(request.project, 'connect');

  return (
    <>
      <PageTitle focus sub="에이전트에서 로그인을 시작했으면 붙여 주세요.">
        에이전트를 {request.projectLabel}에 붙일까요?
      </PageTitle>
      <dl className="facts-list" aria-label="붙일 에이전트">
        <dt>프로그램</dt>
        <dd>
          {request.clientName}
          <span className="fact-note">스스로 적은 이름이라 확인하지 않았어요</span>
        </dd>
        <dt>돌아갈 곳</dt>
        <dd>
          {local ? '이 컴퓨터의 프로그램' : hosted ? HOSTED_RETURN[hosted] : `이 컴퓨터 밖(${request.redirectHost})`}
          <code className="fact-code">{request.redirectUri}</code>
        </dd>
        <dt>프로젝트</dt>
        <dd>
          {request.projectLabel} <code>{request.project}</code>
        </dd>
        <dt>내 이름</dt>
        <dd>
          {request.name}
          <span className="fact-note">항목과 작업 기록에 이 이름으로 남아요</span>
        </dd>
        <dt>할 수 있는 일</dt>
        <dd>{AGENT_SCOPE_ABOUT[request.scope]}</dd>
        <dt>붙인 에이전트</dt>
        <dd>
          {request.logins}개 / {request.loginLimit}개까지
        </dd>
        <dt>기한</dt>
        <dd>{clock(request.expiresAt)}까지 붙일 수 있어요</dd>
      </dl>

      <Callout tone="danger" role="note">
        직접 시작한 로그인이 아니면 거절해 주세요. 남이 보낸 링크로 이 화면에 왔다면 붙이지 마세요.
      </Callout>
      {hosted && !notStarted && (
        <Callout tone="warn">
          이 에이전트는 {HOSTED_LABEL[hosted]} 서버에서 돌아요. {HOSTED_PLACE[hosted]}에서 직접 Garlic을 연결했을 때만 붙여 주세요.
        </Callout>
      )}
      {hosted && notStarted && outcome === null && (
        <Callout tone="warn">
          {HOSTED_LABEL[hosted]} 연결은 <Link to={connectPage}>에이전트 연결 화면</Link>에서 '{HOSTED_LABEL[hosted]} 연결 시작'을 누른 뒤 10분
          안에 {HOSTED_LABEL[hosted]}에서 시작한 로그인만 붙일 수 있어요. 직접 시작했다면 이 화면은 거절하고, '{HOSTED_LABEL[hosted]} 연결 시작'을
          누른 다음 {HOSTED_PLACE[hosted]}에서 다시 연결해 주세요. 받은 링크를 다시 열지 마세요. 누르지 않았는데 이 화면이 열렸다면 남이 보낸 링크일 수
          있어요.
        </Callout>
      )}
      {full && outcome === null && (
        <Callout tone="warn">
          이미 {request.loginLimit}개를 붙여서 더 붙이지 못해요. <Link to={connectPage}>에이전트 연결 화면</Link>에서 안 쓰는 연결을 끊고 다시
          해 주세요.
        </Callout>
      )}

      <ErrorText message={error?.message ?? ''} />
      {error?.status === 409 && (
        <p>
          <Link to={connectPage}>에이전트 연결 화면</Link>으로 가서 안 쓰는 연결을 끊어 주세요.
        </p>
      )}

      {outcome?.kind === 'left' ? (
        <Callout tone="ok" role="status">
          {outcome.approved ? '붙였어요.' : '거절했어요.'} 에이전트로 돌아가요. 이 창은 닫아도 돼요.
        </Callout>
      ) : outcome?.kind === 'closed' ? null : (
        <div className="consent-actions">
          {!notStarted && (
            <button
              type="button"
              className="primary large wide"
              disabled={busy !== null || full || !armed}
              aria-describedby={!armed && !full ? 'approve-wait' : undefined}
              onClick={() => void answer(true)}
            >
              {busy === 'approve' ? '붙이는 중이에요' : '붙이기'}
            </button>
          )}
          {!armed && !full && !notStarted && (
            <p className="help" id="approve-wait">
              이 창을 보고 있으면 잠시 뒤에 붙이기를 누를 수 있어요. 다른 창으로 옮기면 다시 꺼져요.
            </p>
          )}
          <button type="button" className="large wide" disabled={busy !== null} onClick={() => void answer(false)}>
            {busy === 'deny' ? '거절하는 중이에요' : '거절'}
          </button>
        </div>
      )}
    </>
  );
}

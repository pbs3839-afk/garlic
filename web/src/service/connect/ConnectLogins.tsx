import { useState } from 'react';
import { ConfirmDialog, type Question } from '../../common/ConfirmDialog';
import { ago, dateTime } from '../../common/format';
import { Skeleton } from '../../common/labels';
import { AGENT_SCOPE_LABEL, messageOf, type AgentLogin, type ProjectDetail } from '../data/api';
import { useService } from '../data/context';
import { useLoad } from '../data/useLoad';
import { ErrorText, LoadError, Notice } from '../parts/Feedback';

/**
 * 로그인으로 붙은 에이전트. 주인은 이 프로젝트의 연결을 모두, 나머지는 내 것만 본다(서버가 거른다).
 * 끊으면 그 연결의 토큰이 바로 막히고 되돌릴 수 없다. 다시 쓰려면 에이전트에서 다시 로그인한다.
 */
export function ConnectLogins({ project }: { project: ProjectDetail }) {
  const { api } = useService();
  const logins = useLoad(() => api.agentLogins(project.key), [api, project.key]);
  const [confirming, setConfirming] = useState<AgentLogin | null>(null);
  const [busy, setBusy] = useState(false);
  const [notice, setNotice] = useState('');
  const [error, setError] = useState('');
  const owner = project.myRole === 'owner';
  const now = Date.now();

  const who = (login: AgentLogin) => (owner ? ` (${login.person}${login.mine ? ', 나' : ''})` : '');

  async function revoke(login: AgentLogin) {
    setConfirming(null);
    setBusy(true);
    setNotice('');
    setError('');
    try {
      await api.revokeAgentLogin(project.key, login.id);
      setNotice(`${login.clientName} 연결을 끊었어요. 그 에이전트는 다시 로그인해야 붙어요.`);
    } catch (problem) {
      setError(messageOf(problem));
    } finally {
      setBusy(false);
      logins.reload();
    }
  }

  const question: Question | null = confirming && {
    heading: '에이전트 연결을 끊을까요?',
    text: `${confirming.clientName}${who(confirming)} 연결을 끊어요. 이 연결을 쓰던 에이전트는 바로 서버를 부르지 못하고, 되돌릴 수 없어요. 다시 쓰려면 에이전트에서 다시 로그인해 주세요.`,
    yes: '끊기',
  };

  const list = logins.data ?? [];

  return (
    <section className="connect-section" aria-labelledby="logins-title">
      <h2 id="logins-title">로그인으로 붙은 에이전트</h2>
      <p>{owner ? '이 프로젝트에 로그인으로 붙은 연결이에요. 주인은 팀원의 연결도 끊어요.' : '내가 로그인으로 붙인 연결이에요.'}</p>

      {logins.error && logins.data && <LoadError message={logins.error} onRetry={logins.reload} />}
      {logins.loading && !logins.data ? (
        <Skeleton label="연결을 불러오는 중이에요" rows={2} />
      ) : logins.error && !logins.data ? (
        <LoadError message={logins.error} onRetry={logins.reload} />
      ) : list.length === 0 ? (
        <p className="empty-line">로그인으로 붙은 에이전트가 없어요.</p>
      ) : (
        <ul className="login-list" aria-label="로그인으로 붙은 에이전트 목록">
          {list.map((login) => (
            <li key={login.id}>
              <div className="login-text">
                <b>
                  {login.clientName}
                  {who(login)}
                </b>
                <span className="row-meta">
                  범위 {AGENT_SCOPE_LABEL[login.scope]} · 붙인 때 {dateTime(login.createdAt)} · 마지막으로 쓴 때{' '}
                  {login.lastUsedAt === null ? '아직 안 씀' : ago(now, login.lastUsedAt)} · 끝나는 때 {dateTime(login.endsAt)}
                </span>
              </div>
              <button
                type="button"
                className="danger"
                disabled={busy}
                aria-label={`연결 끊기: ${login.clientName}${who(login)}`}
                onClick={() => setConfirming(login)}
              >
                끊기
              </button>
            </li>
          ))}
        </ul>
      )}
      <Notice message={notice} />
      <ErrorText message={error} />

      <ConfirmDialog question={question} onYes={() => confirming && void revoke(confirming)} onNo={() => setConfirming(null)} />
    </section>
  );
}

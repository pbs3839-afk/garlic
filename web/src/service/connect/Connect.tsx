import { useEffect, useRef, useState, type FormEvent } from 'react';
import { clock } from '../../common/format';
import { AGENT_LABEL_MAX, AGENT_TOKENS_MAX, ApiError, messageOf, type Connection, type IssuedAgentToken, type ProjectDetail } from '../data/api';
import { useService } from '../data/context';
import { useLoad } from '../data/useLoad';
import { CodeBlock } from '../parts/Copy';
import { Callout, ErrorText } from '../parts/Feedback';
import { OneTimeValue } from '../parts/OneTimeValue';
import { PageTitle, useDocumentTitle } from '../parts/Page';
import { Link, mcpAddress, projectPath } from '../app/router';
import { ConnectClaude } from './ConnectClaude';
import { ConnectHosted } from './ConnectHosted';
import { ConnectLogins } from './ConnectLogins';
import { ConnectTeamAgents } from './ConnectTeamAgents';
import { CheckHint, LoginSetup, RepoSetup, TOOLS, Verified, WaitHint, type Tool } from './ConnectTools';

export function Connect({ project }: { project: ProjectDetail }) {
  const { api, account } = useService();
  const people = useLoad(() => api.people(project.key), [api, project.key]);
  const [tool, setTool] = useState<Tool>('claude');
  const [label, setLabel] = useState('');
  const [issued, setIssued] = useState<IssuedAgentToken | null>(null);
  const [issuing, setIssuing] = useState(false);
  const [issueError, setIssueError] = useState('');
  const [checking, setChecking] = useState(false);
  const [connection, setConnection] = useState<Connection | null>(null);
  const [checkError, setCheckError] = useState('');
  // 토큰을 폐기하면 서버는 이 토큰의 연결 확인에 늘 409 revoked를 준다. 그 뒤로는 저절로 다시 묻지 않는다.
  const [revoked, setRevoked] = useState(false);
  const labelRef = useRef<HTMLInputElement>(null);
  const [joined] = useState(() => new URLSearchParams(window.location.search).has('joined'));
  useDocumentTitle(`에이전트 연결 · ${project.label}`);

  const me = people.data?.find((p) => p.status === 'active' && p.email === account?.me.email);
  const myTokens = me?.tokens.length ?? 0;
  const full = myTokens >= AGENT_TOKENS_MAX;

  const origin = window.location.origin;
  const mcpUrl = mcpAddress(project.key);
  const tokenText = issued?.token ?? '발급한_토큰';
  const envCode = `export GARLIC_TOKEN="${tokenText}"\nexport GARLIC_SERVER="${origin}"`;
  const overrideCode = `claude mcp add --scope local --transport http garlic ${mcpUrl} --header 'Authorization: Bearer \${GARLIC_TOKEN}'`;
  const codexCode = `codex -c 'mcp_servers.garlic.bearer_token_env_var="GARLIC_TOKEN"'`;
  const connected = connection?.state === 'connected';

  async function issue(event: FormEvent) {
    event.preventDefault();
    if (label.trim() === '') {
      setIssueError('이름표가 비어 있어요. 어느 컴퓨터에 넣을 토큰인지 적어 주세요. 예: 집 노트북');
      labelRef.current?.focus();
      return;
    }
    setIssuing(true);
    setIssueError('');
    try {
      setIssued(await api.issueAgentToken(project.key, label));
      setConnection(null);
      setRevoked(false);
      setCheckError('');
    } catch (problem) {
      setIssueError(messageOf(problem));
    } finally {
      setIssuing(false);
      people.reload();
    }
  }

  async function check() {
    if (!issued) return;
    setChecking(true);
    setCheckError('');
    try {
      setConnection(await api.connection(project.key, issued.id));
    } catch (problem) {
      setCheckError(messageOf(problem));
      if (isRevoked(problem)) setRevoked(true);
    } finally {
      setChecking(false);
    }
  }

  const reloadPeople = people.reload;
  useEffect(() => {
    if (connection?.state === 'connected') reloadPeople();
  }, [connection?.state, reloadPeople]);

  useEffect(() => {
    if (!issued || revoked || connection?.state === 'connected') return;
    const timer = setInterval(() => {
      // 잠깐의 실패는 다음 확인에서 풀리므로 넘긴다. 폐기(409)는 풀리지 않으니 알리고 멈춘다.
      api.connection(project.key, issued.id).then(setConnection, (problem: unknown) => {
        if (!isRevoked(problem)) return;
        setCheckError(messageOf(problem));
        setRevoked(true);
      });
    }, 10_000);
    return () => clearInterval(timer);
  }, [api, project.key, issued, revoked, connection?.state]);

  return (
    <main className="page connect">
      <PageTitle sub="내 에이전트가 이 프로젝트의 정보를 읽고 제안을 올리게 해요. 컴퓨터마다 한 번 하면 돼요.">
        에이전트 연결
      </PageTitle>

      <div className="connect-grid">
        <div className="sheet connect-main">
          {joined && (
            <Callout tone="ok" role="status">
              초대를 수락했어요. 쓰는 에이전트를 이 프로젝트에 붙여 주세요. 나중에 해도 돼요.{' '}
              <Link to={projectPath(project.key)}>프로젝트 홈으로</Link>
            </Callout>
          )}
          <ConnectClaude projectKey={project.key} />

          <section className="connect-section" aria-labelledby="login-title">
            <h2 id="login-title">로그인으로 붙기</h2>
            <LoginSetup />
            <ConnectHosted projectKey={project.key} />
          </section>

          <ConnectLogins project={project} />

          <section className="connect-section" aria-labelledby="token-title">
            <h2 id="token-title">사람 없이 도는 에이전트용 토큰</h2>
            <p>
              GitHub Actions나 예약 실행처럼 사람이 브라우저로 로그인할 수 없는 에이전트에 써요. 저장소의 설정 파일은 그대로 두고, 그
              실행 환경에서만 토큰을 쓰게 덮어써요.
            </p>
            <ol className="steps">
              <li className={issued ? 'done' : 'now'}>
                <h3>토큰 발급</h3>
                {!issued ? (
                  <form className="inline-form" onSubmit={issue} noValidate>
                    <div className="field grow">
                      <label htmlFor="token-label">이름표(이 토큰을 넣을 컴퓨터)</label>
                      <input
                        id="token-label"
                        ref={labelRef}
                        type="text"
                        value={label}
                        maxLength={AGENT_LABEL_MAX}
                        placeholder="예: 집 노트북, 클라우드"
                        onChange={(e) => setLabel(e.target.value)}
                        aria-describedby="token-label-help issue-error"
                      />
                      <p className="help" id="token-label-help">
                        컴퓨터나 클라우드 환경마다 토큰을 하나씩 받아요. 같은 컴퓨터의 Claude Code와 Codex는 이 토큰 하나를 같이 쓰고, 어느
                        도구가 했는지는 서버가 따로 적어요. 이 프로젝트에 한 사람이 {AGENT_TOKENS_MAX}개까지 둬요. 내 토큰:{' '}
                        {people.data ? `${myTokens}개` : '세는 중이에요'}
                      </p>
                    </div>
                    <button className="primary" type="submit" disabled={issuing || full}>
                      {issuing ? '발급하는 중이에요' : '토큰 발급'}
                    </button>
                    <ErrorText id="issue-error" message={issueError} />
                    {full && (
                      <Callout tone="warn" role="note">
                        내 토큰이 {AGENT_TOKENS_MAX}개라 더 받을 수 없어요. 안 쓰는 컴퓨터의 토큰을{' '}
                        <Link to={projectPath(project.key, 'team')}>팀원 화면</Link>에서 폐기한 뒤 받아 주세요.
                      </Callout>
                    )}
                  </form>
                ) : (
                  <OneTimeValue id="issued-token" label={issued.label} value={issued.token} copyLabel="토큰 복사">
                    이 쪽을 떠나면 토큰을 다시 볼 수 없어요. 서버에는 알아볼 수 없게 바꾼 값만 남아요. 잃어버리면 팀원 화면에서 폐기하고 새로
                    발급해 주세요.
                  </OneTimeValue>
                )}
              </li>

              <li className={issued ? (connected ? 'done' : '') : 'later'}>
                <h3>이 컴퓨터에 넣기</h3>
                <p>
                  셸 설정 파일(<code>~/.zshrc</code> 같은 것)에 넣고 터미널을 새로 열어 주세요. 저장소의 파일에는 넣지 마세요.
                </p>
                <CodeBlock label="환경 변수" code={envCode} />
                <p>Claude Code는 저장소 폴더에서 아래를 한 번 돌려 주세요. 이 환경의 Claude Code만 토큰으로 붙어요.</p>
                <CodeBlock label="Claude Code를 토큰으로 붙이기" code={overrideCode} />
                <p>Codex는 실행할 때마다 아래처럼 토큰을 쓰라고 알려 주세요. 저장소의 설정에는 토큰이 없어요.</p>
                <CodeBlock label="Codex를 토큰으로 붙이기" code={codexCode} />
              </li>

              <li className={connected ? 'done' : issued ? 'now' : 'later'}>
                <h3>연결 확인</h3>
                <CheckHint />
                {connected ? (
                  <div className="success" role="status">
                    <p>
                      <b>연결됐어요.</b> 에이전트가 토큰({issued?.label})으로{' '}
                      {connection?.lastCallAt ? `${clock(connection.lastCallAt)}에 ` : ''}서버를 불렀어요.
                      {connection?.tool && (
                        <>
                          {' '}
                          부른 도구: <code>{connection.tool}</code>
                        </>
                      )}
                    </p>
                    <Link className="button primary" to={projectPath(project.key)}>
                      프로젝트 홈으로
                    </Link>
                  </div>
                ) : (
                  <>
                    <button className={issued ? 'primary' : ''} type="button" onClick={check} disabled={!issued || checking}>
                      {checking ? '확인하는 중이에요' : '연결 확인'}
                    </button>
                    {!issued && <p className="help">토큰을 먼저 발급해 주세요.</p>}
                    {connection?.state === 'waiting' && !checking && (
                      <p className="wait-text" role="status">
                        <WaitHint />
                      </p>
                    )}
                    <ErrorText message={checkError} />
                  </>
                )}
              </li>
            </ol>
          </section>

          <details className="connect-section repo-setup">
            <summary>
              <h2>새 저장소에 처음 붙일 때</h2>
              <span className="help">팀에서 한 사람이 저장소마다 한 번 해요. 설정 파일이 이미 있으면 건너뛰어요.</span>
            </summary>
            <fieldset className="segmented tool-pick">
              <legend className="field-label">쓰는 도구</legend>
              <div>
                {TOOLS.map((t) => (
                  <label key={t.key}>
                    <input type="radio" name="tool" value={t.key} checked={tool === t.key} onChange={() => setTool(t.key)} />
                    <span>{t.label}</span>
                  </label>
                ))}
              </div>
            </fieldset>
            <Verified tool={tool} />
            <RepoSetup tool={tool} mcpUrl={mcpUrl} />
          </details>
        </div>
        <ConnectTeamAgents projectKey={project.key} people={people} />
      </div>
    </main>
  );
}

function isRevoked(problem: unknown): boolean {
  return problem instanceof ApiError && problem.status === 409;
}

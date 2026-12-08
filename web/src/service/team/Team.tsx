import { Fragment, useRef, useState } from 'react';
import { ConfirmDialog, type Question } from '../../common/ConfirmDialog';
import { ago, dateTime } from '../../common/format';
import { Skeleton } from '../../common/labels';
import { lastUsed, unusedForAWeek } from '../connect/agentTokens';
import { messageOf, personKey, ROLE_LABEL, type Person, type ProjectDetail, type ProjectRole } from '../data/api';
import { useService } from '../data/context';
import { useLoad } from '../data/useLoad';
import { Card } from '../parts/Card';
import { Avatar, RoleChip } from '../parts/Chips';
import { Callout, EmptyState, ErrorText, LoadError, Notice } from '../parts/Feedback';
import { MiniStats } from '../parts/MiniStats';
import { PageHead, useDocumentTitle } from '../parts/Page';
import { Link, projectPath } from '../app/router';
import { TeamInvite } from './TeamInvite';
import { TeamOwner } from './TeamOwner';

type Assignable = Exclude<ProjectRole, 'owner'>;

type Confirming =
  | { kind: 'revoke'; person: Person; tokenId: number; label: string }
  | { kind: 'cancel'; person: Person }
  | { kind: 'remove'; person: Person }
  | null;

export function Team({ project, onChanged }: { project: ProjectDetail; onChanged: () => void }) {
  const { api, account, refreshAccount } = useService();
  const isOwner = project.myRole === 'owner';
  const people = useLoad(() => api.people(project.key), [api, project.key]);
  const [confirming, setConfirming] = useState<Confirming>(null);
  const [error, setError] = useState('');
  const [notice, setNotice] = useState('');
  const [busy, setBusy] = useState(false);
  const [opened, setOpened] = useState<ReadonlySet<number>>(new Set());
  const [handing, setHanding] = useState(false);
  const inviteInput = useRef<HTMLInputElement>(null);
  useDocumentTitle(`팀원 · ${project.label}`);

  const isMe = (p: Person) => p.status === 'active' && account !== null && account !== undefined && p.email === account.me.email;

  async function change(task: () => Promise<unknown>, done: string) {
    setBusy(true);
    setError('');
    setNotice('');
    try {
      await task();
      setNotice(done);
    } catch (problem) {
      setError(messageOf(problem));
    } finally {
      setBusy(false);
      people.reload();
    }
  }

  function confirmed() {
    const what = confirming;
    setConfirming(null);
    if (what?.kind === 'revoke') void change(() => api.revokeAgentToken(project.key, what.tokenId), '에이전트 토큰을 폐기했어요.');
    if (what?.kind === 'cancel') void change(() => api.cancelInvite(project.key, what.person.id), '초대를 취소했어요.');
    if (what?.kind === 'remove') void change(() => api.removePerson(project.key, what.person.id), `${what.person.name}의 자리를 없앴어요. 그 사람의 에이전트 연결도 끊었어요.`);
  }

  function handedOver(to: Person) {
    setHanding(false);
    setError('');
    setNotice(`주인을 ${to.name}에게 넘겼어요. 이제 나는 ${ROLE_LABEL.approver}예요.`);
    people.reload();
    onChanged();
    void refreshAccount().catch(() => {});
  }

  const question: Question | null =
    confirming === null
      ? null
      : confirming.kind === 'revoke'
        ? {
            heading: '에이전트 토큰을 폐기할까요?',
            text: `${confirming.person.name}의 에이전트 토큰 "${confirming.label}"을 폐기해요. 이 토큰을 쓰던 에이전트는 바로 서버를 부르지 못하고, 되돌릴 수 없어요. 새 토큰을 발급해 다시 붙여야 해요.`,
            yes: '폐기하기',
          }
        : confirming.kind === 'remove'
          ? {
              heading: '이 사람을 내보낼까요?',
              text: `${confirming.person.name}(${confirming.person.email})의 자리를 없애고 이 프로젝트에서 내보내요. 이 사람의 에이전트 토큰과 에이전트 로그인도 모두 바로 끊겨요. 맡은 할 일은 그대로 남으니 할 일 화면에서 담당을 풀어 주세요. 다시 들어오려면 새로 초대해야 해요.`,
              yes: '내보내기',
            }
          : {
              heading: '초대를 취소할까요?',
              text: `${confirming.person.email}에 보낸 초대를 취소해요. 이 사람은 이 초대로 들어오지 못해요. 필요하면 다시 초대할 수 있어요.`,
              yes: '초대 취소',
            };

  function toggle(id: number) {
    setOpened((old) => {
      const next = new Set(old);
      if (!next.delete(id)) next.add(id);
      return next;
    });
  }

  const list = people.data ?? [];
  const active = list.filter((p) => p.status === 'active');
  const invited = list.filter((p) => p.status === 'invited');
  const tokenTotal = active.reduce((sum, p) => sum + p.tokens.length, 0);
  const owner = active.find((p) => p.role === 'owner');
  const candidates = active.filter((p) => p.role !== 'owner');
  const alone = active.length > 0 && active.every(isMe) && invited.length === 0;
  const now = Date.now();

  function lastUsedCell(person: Person) {
    const at = lastUsed(person);
    if (at === undefined) return <span className="row-meta">-</span>;
    if (at === null) return <span className="row-meta">아직 안 씀</span>;
    return (
      <span className="tm-last">
        <span className="row-meta">{ago(now, at)}</span>
        {unusedForAWeek(now, at) && <span className="flag">7일 넘게 안 씀</span>}
      </span>
    );
  }

  function activeRow(person: Person) {
    const mine = isMe(person);
    const open = opened.has(person.id);
    const panelId = `tm-tokens-${person.id}`;
    return (
      <Fragment key={personKey(person)}>
        <tr>
          <td data-label="사람">
            <div className="tm-who">
              <Avatar name={person.name} small />
              <div className="tm-who-text">
                <b>
                  {person.name}
                  {mine && <span className="tm-me"> (나)</span>}
                </b>
                <span className="row-meta tm-email">{person.email}</span>
              </div>
            </div>
          </td>
          <td data-label="자리">
            {person.role !== 'owner' && isOwner ? (
              <select
                aria-label={`${person.name}의 자리`}
                value={person.role}
                disabled={busy}
                onChange={(event) => {
                  const next = event.target.value as Assignable;
                  void change(() => api.changeRole(project.key, person.id, next), `${person.name}의 자리를 ${ROLE_LABEL[next]}로 바꿨어요.`);
                }}
              >
                <option value="approver">{ROLE_LABEL.approver}</option>
                <option value="member">{ROLE_LABEL.member}</option>
              </select>
            ) : (
              <RoleChip role={person.role} />
            )}
          </td>
          <td data-label="에이전트 토큰">{person.tokens.length === 0 ? <span className="row-meta">없음</span> : `${person.tokens.length}개`}</td>
          <td data-label="마지막으로 쓴 때">{lastUsedCell(person)}</td>
          <td className="tm-end">
            {person.tokens.length > 0 && (
              <button
                type="button"
                className="ghost-button"
                aria-expanded={open}
                aria-controls={panelId}
                aria-label={`에이전트 토큰 보기: ${person.name}`}
                onClick={() => toggle(person.id)}
              >
                토큰 보기
              </button>
            )}
            {isOwner && person.role !== 'owner' && (
              <button
                type="button"
                className="danger"
                disabled={busy}
                aria-label={`내보내기: ${person.name}`}
                onClick={() => setConfirming({ kind: 'remove', person })}
              >
                내보내기
              </button>
            )}
          </td>
        </tr>
        {open && person.tokens.length > 0 && (
          <tr className="tm-detail">
            <td colSpan={5}>
              <ul className="tm-token-list" id={panelId} aria-label={`${person.name}의 에이전트 토큰`}>
                {person.tokens.map((token) => (
                  <li key={token.id}>
                    <div className="tm-token-text">
                      <b>{token.label}</b>
                      <span className="row-meta">
                        발급 {dateTime(token.createdAt)} · 마지막 사용 {token.lastUsedAt === null ? '아직 안 씀' : ago(now, token.lastUsedAt)}
                      </span>
                    </div>
                    {(isOwner || mine) && (
                      <button
                        type="button"
                        className="danger"
                        disabled={busy}
                        aria-label={`에이전트 토큰 폐기: ${token.label} (${person.name})`}
                        onClick={() => setConfirming({ kind: 'revoke', person, tokenId: token.id, label: token.label })}
                      >
                        폐기
                      </button>
                    )}
                  </li>
                ))}
              </ul>
            </td>
          </tr>
        )}
      </Fragment>
    );
  }

  return (
    <main className="page team">
      <PageHead title="팀원" sub="이 프로젝트에 들어온 사람과 초대를 보낸 사람이에요.">
        {people.data && (
          <MiniStats label="팀원 요약">
            <li>
              <b>{active.length}</b>명 들어옴
            </li>
            <li>
              <b>{invited.length}</b>명 초대 대기
            </li>
            <li>
              에이전트 토큰 <b>{tokenTotal}</b>개
            </li>
          </MiniStats>
        )}
      </PageHead>

      {!isOwner && (
        <Callout tone="warn" role="note">
          팀원은 주인만 바꿔요. 주인: {owner ? owner.name : '(불러오는 중이에요)'}
        </Callout>
      )}

      {isOwner && <TeamInvite projectKey={project.key} inputRef={inviteInput} onInvited={people.reload} onNotice={setNotice} />}

      <Notice message={notice} />
      <ErrorText message={error} />

      {people.loading && !people.data ? (
        <Skeleton label="팀원을 불러오는 중이에요" />
      ) : people.error && !people.data ? (
        <LoadError message={people.error} onRetry={people.reload} />
      ) : (
        <>
          {people.error && <LoadError message={people.error} onRetry={people.reload} />}
          {alone ? (
            <EmptyState
              icon="users"
              title="아직 나 혼자예요"
              text="같이 일할 사람을 초대하면 에이전트가 올린 제안을 함께 승인하고, 각자 에이전트를 붙여 써요."
              action={isOwner ? { label: '사람 초대하기', onClick: () => inviteInput.current?.focus() } : undefined}
            />
          ) : (
            <Card
              className="table-sheet"
              headingId="tm-active-heading"
              title="들어온 사람"
              count={active.length}
              aside={
                <Link className="card-link" to={projectPath(project.key, 'connect')}>
                  내 에이전트 연결
                </Link>
              }
            >
              <table className="data-table team-table">
                <thead>
                  <tr>
                    <th scope="col">사람</th>
                    <th scope="col">자리</th>
                    <th scope="col">에이전트 토큰</th>
                    <th scope="col">마지막으로 쓴 때</th>
                    <th scope="col">
                      <span className="sr-only">동작</span>
                    </th>
                  </tr>
                </thead>
                <tbody>{active.map(activeRow)}</tbody>
              </table>
              {isOwner && <p className="card-note">주인의 자리는 자리 칸에서 바꾸지 못해요. 아래 "주인 넘기기"로 넘겨 주세요.</p>}
            </Card>
          )}

          {isOwner && (
            <Card className="tm-owner" headingId="tm-owner-heading" title="주인 넘기기">
              <p className="card-note">
                주인은 한 사람이에요. 이미 들어와 있는 사람에게만 넘겨요. 넘기면 나는 {ROLE_LABEL.approver}가 돼요.
              </p>
              {candidates.length === 0 ? (
                <p className="empty-line">넘길 사람이 없어요. 먼저 초대해 들어오게 해 주세요.</p>
              ) : (
                <button type="button" className="danger" disabled={busy} onClick={() => setHanding(true)}>
                  주인 넘기기
                </button>
              )}
            </Card>
          )}

          <Card className="table-sheet tm-invited" headingId="tm-invited-heading" title="초대 대기" count={invited.length}>
            {invited.length === 0 ? (
              <p className="empty-line">초대하고 아직 들어오지 않은 사람이 없어요.</p>
            ) : (
              <table className="data-table team-table">
                <thead>
                  <tr>
                    <th scope="col">메일</th>
                    <th scope="col">자리</th>
                    <th scope="col">보낸 때</th>
                    <th scope="col">
                      <span className="sr-only">동작</span>
                    </th>
                  </tr>
                </thead>
                <tbody>
                  {invited.map((person) => (
                    <tr key={personKey(person)}>
                      <td data-label="메일">
                        <span className="tm-email-main">{person.email}</span>
                      </td>
                      <td data-label="자리">
                        <RoleChip role={person.role} />
                      </td>
                      <td data-label="보낸 때">
                        <span className="row-meta">{dateTime(person.since)}</span>
                      </td>
                      <td className="tm-end">
                        {isOwner && (
                          <button
                            type="button"
                            className="danger"
                            disabled={busy}
                            aria-label={`초대 취소: ${person.email}`}
                            onClick={() => setConfirming({ kind: 'cancel', person })}
                          >
                            초대 취소
                          </button>
                        )}
                      </td>
                    </tr>
                  ))}
                </tbody>
              </table>
            )}
          </Card>
        </>
      )}

      <ConfirmDialog question={question} onYes={confirmed} onNo={() => setConfirming(null)} />
      <TeamOwner
        open={handing}
        projectKey={project.key}
        candidates={candidates}
        onCancel={() => setHanding(false)}
        onDone={handedOver}
      />
    </main>
  );
}

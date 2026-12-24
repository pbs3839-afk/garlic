import { useId, useState, type ReactNode } from 'react';
import { ConfirmDialog, type Question } from '../../common/ConfirmDialog';
import { ago, hoursBetween, toolAndRole, waited } from '../../common/format';
import { labelOf, Skeleton } from '../../common/labels';
import { messageOf, type ActiveClaim, type ProjectDetail } from '../data/api';
import { useService } from '../data/context';
import { useLoad } from '../data/useLoad';
import { Card } from '../parts/Card';
import { Avatar, Kind, Status } from '../parts/Chips';
import { ErrorText, LoadError, Notice } from '../parts/Feedback';
import { Feed } from '../parts/History';
import { Icon, type IconName } from '../parts/Icon';
import { useMissing } from '../parts/NotOnServer';
import { PageHead, PageTitle, useDocumentTitle } from '../parts/Page';
import { Link, projectPath, reviewPath } from '../app/router';
import { HomeChart } from './HomeChart';
import { HomeEmpty, setupSteps } from './HomeEmpty';
import { HomeWeekly } from './HomeWeekly';

// 프로젝트에 들어와 처음 보는 화면(메인 페이지).
// 일: 지금 무엇이 나를 기다리는지 보고 바로 처리하러 간다. 그다음 팀이 지금 무엇을 하는지 본다.
// 주된 행동은 하나다. 검토할 제안이 있으면 "검토 시작", 없고 에이전트가 없으면 "에이전트 연결하기".

interface TileProps {
  icon: IconName;
  label: string;
  value: number;
  unit: string;
  sub: string;
  /** 누르면 갈 곳. 없으면 숫자만 보인다. */
  to?: string;
  /** 남색으로 칠한 가장 중요한 타일. late면 오래 기다린다고 덧붙인다. */
  main?: boolean;
  late?: boolean;
}

/** 지금 상태의 숫자 타일. */
function Tile({ icon, label, value, unit, sub, to, main, late }: TileProps) {
  const inner: ReactNode = (
    <>
      <span className="tile-icon">
        <Icon name={icon} />
      </span>
      <span className="tile-label">{label}</span>
      <span className="tile-value">
        {value}
        <small>{unit}</small>
      </span>
      <span className="tile-sub">{sub}</span>
    </>
  );
  const className = `tile${main ? ' tile-main' : ''}${late ? ' late' : ''}`;
  return (
    <li>
      {to ? (
        <Link className={className} to={to}>
          {inner}
        </Link>
      ) : (
        <div className={className}>{inner}</div>
      )}
    </li>
  );
}

function sum(list: { count: number }[]) {
  return list.reduce((total, x) => total + x.count, 0);
}

/** 지금 고치는 곳에서 처음에 보이는 표시 수와, 표시 하나에서 처음에 보이는 영역 수. 넘치면 단추로 펼친다. */
const CLAIMS_SHOWN = 3;
const AREAS_SHOWN = 4;

interface ClaimRowProps {
  claim: ActiveClaim;
  now: number;
  roleLabel: string;
  tasksPath: string;
  canRelease: boolean;
  onRelease: (claim: ActiveClaim) => void;
}

/** 작업 중 표시 하나. 영역이 많으면 일부만 보이고, 펼친 상태는 표시마다 따로 둔다. */
function ClaimRow({ claim, now, roleLabel, tasksPath, canRelease, onRelease }: ClaimRowProps) {
  const [open, setOpen] = useState(false);
  const areasId = useId();
  const live = claim.expiresAt > now;
  const hidden = claim.areas.length - AREAS_SHOWN;
  const shown = open ? claim.areas : claim.areas.slice(0, AREAS_SHOWN);
  return (
    <li className="claim-row">
      <Avatar name={claim.owner} small />
      <div className="claim-body">
        <span>
          <b>{claim.owner}</b>의 에이전트 · {toolAndRole(claim.tool, roleLabel)}
        </span>
        <span className="areas" id={areasId}>
          {shown.map((area) => (
            <code key={area}>{area}</code>
          ))}
          {hidden > 0 && (
            <button
              type="button"
              className="ghost-button small-button more-toggle"
              aria-expanded={open}
              aria-controls={areasId}
              onClick={() => setOpen(!open)}
            >
              {open ? '접기' : `+${hidden}개`}
            </button>
          )}
        </span>
        {claim.taskId !== null && (
          <Link className="claim-task" to={tasksPath}>
            할 일(#{claim.taskId}) {claim.taskTitle}
          </Link>
        )}
      </div>
      <span className="claim-side">
        <Status on={live}>{live ? `${waited(hoursBetween(now, claim.expiresAt))} 남음` : '끝남'}</Status>
        {canRelease && live && (
          <button
            type="button"
            className="ghost-button small-button"
            onClick={() => onRelease(claim)}
            aria-label={`${claim.owner}의 작업 중 표시 강제로 풀기`}
          >
            강제 해제
          </button>
        )}
      </span>
    </li>
  );
}

export function Home({ project }: { project: ProjectDetail }) {
  const { api, account } = useService();
  const overview = useLoad(() => api.overview(project.key), [api, project.key]);
  // "이번 주 정리"는 서버에 아직 없다. 없으면 부르지 않는다.
  const weeklyMissing = useMissing('weekly');
  const weekly = useLoad(() => (weeklyMissing ? Promise.resolve(null) : api.weekly(project.key)), [api, project.key, weeklyMissing]);
  const [confirming, setConfirming] = useState<ActiveClaim | null>(null);
  const [notice, setNotice] = useState('');
  const [error, setError] = useState('');
  const [claimsOpen, setClaimsOpen] = useState(false);
  const canDecide = project.myRole !== 'member';
  useDocumentTitle(project.label);

  async function confirmed() {
    const claim = confirming;
    setConfirming(null);
    if (!claim) return;
    setNotice('');
    setError('');
    try {
      await api.releaseClaim(project.key, claim.id);
      setNotice(`${claim.owner}의 작업 중 표시를 풀었어요. 그곳을 다른 에이전트가 고칠 수 있어요.`);
      overview.reload();
    } catch (problem) {
      setError(messageOf(problem));
    }
  }
  const question: Question | null =
    confirming === null
      ? null
      : {
          heading: '작업 중 표시 풀기',
          text: `${confirming.owner}의 에이전트가 ${confirming.areas.join(', ')}를 고치는 중이라고 표시했어요. 풀면 다른 에이전트가 그곳을 바로 고칠 수 있어요. 그 에이전트가 아직 일하고 있다면 먼저 그 사람에게 물어봐 주세요.`,
          yes: '표시 풀기',
        };
  // 서버 명령으로 만든 옛 프로젝트는 공간이 없다. 그때는 키만 적는다.
  const space = account?.spaces.find((s) => s.id === project.spaceId);
  const sub = space ? `${space.name} · ${project.key}` : project.key;
  const now = Date.now();
  const claims = overview.data?.claims ?? [];
  const shownClaims = claimsOpen ? claims : claims.slice(0, CLAIMS_SHOWN);
  const hiddenClaims = claims.length - CLAIMS_SHOWN;

  if (!overview.data) {
    return (
      <main className="page dash" aria-busy={overview.loading}>
        <PageTitle sub={sub}>{project.label}</PageTitle>
        {overview.loading ? <Skeleton label="지금 상태를 불러오는 중이에요" /> : <LoadError message={overview.error} onRetry={overview.reload} />}
      </main>
    );
  }

  const data = overview.data;
  // 다시 받기가 실패하면 앞의 값은 그대로 두고 받지 못했다고 같이 알린다.
  const reloadError = overview.error ? <LoadError message={overview.error} onRetry={overview.reload} /> : null;
  const steps = setupSteps(project, data);
  const setupLeft = steps.filter((s) => !s.done);
  const quiet = data.waiting.count === 0 && data.recent.length === 0 && data.claims.length === 0;
  const kindLabel = (key: string) => labelOf(project.kinds, key);
  const roleLabel = (key: string) => labelOf(project.roles, key);
  const review = projectPath(project.key, 'review');
  const oldest = data.waiting.oldestCreatedAt;

  // 막 만든 프로젝트: 시작하기만 크게.
  if (quiet && setupLeft.length > 0) {
    return (
      <main className="page dash">
        <PageTitle sub={sub}>{project.label}</PageTitle>
        {reloadError}
        <HomeEmpty project={project} steps={steps} />
      </main>
    );
  }

  return (
    <main className="page dash">
      <PageHead title={project.label} sub={sub}>
        {data.waiting.count > 0 && (
          <Link className="button primary large" to={review}>
            {project.myRole === 'member' ? '제안 보기' : '검토 시작'}
            <span className="button-count">{data.waiting.count}</span>
          </Link>
        )}
      </PageHead>
      {reloadError}

      {setupLeft.length > 0 && (
        <p className="setup-strip">
          <span>
            시작하기 {steps.length - setupLeft.length}/{steps.length} · 남은 일: <b>{setupLeft[0].title}</b>
          </span>
          <Link to={setupLeft[0].to}>{setupLeft[0].action}</Link>
        </p>
      )}

      <ul className="tiles" aria-label="지금 상태">
        <Tile
          main
          late={oldest !== null && hoursBetween(oldest, now) >= 24}
          to={review}
          icon="review"
          label="검토를 기다리는 제안"
          value={data.waiting.count}
          unit="건"
          sub={oldest !== null ? `가장 오래된 것 ${waited(hoursBetween(oldest, now))}` : '기다리는 것이 없어요'}
        />
        <Tile
          icon="pencil"
          label="지금 고치는 곳"
          value={data.claims.length}
          unit="곳"
          sub={data.claims.length > 0 ? [...new Set(data.claims.map((c) => c.owner))].join(', ') : '표시한 곳이 없어요'}
        />
        <Tile
          to={projectPath(project.key, 'connect')}
          icon="plug"
          label="연결된 에이전트"
          value={data.agents}
          unit="개"
          sub={`컴퓨터 ${data.computers}대 · 사람 ${data.people}명${data.invited > 0 ? ` · 초대 대기 ${data.invited}명` : ''}`}
        />
        <Tile
          to={projectPath(project.key, 'logs')}
          icon="activity"
          label="이번 주 작업 기록"
          value={sum(data.activity.slice(7))}
          unit="건"
          sub={`지난주 ${sum(data.activity.slice(0, 7))}건`}
        />
      </ul>

      <div className="dash-grid">
        <Card
          headingId="waiting-title"
          title="검토를 기다리는 제안"
          count={data.waiting.count}
          aside={
            data.waiting.count > 0 && (
              <Link className="card-link" to={review}>
                모두 보기
              </Link>
            )
          }
        >
          {data.waiting.count === 0 ? (
            <p className="empty-line">기다리는 제안이 없어요. 에이전트가 결정이나 규칙을 올리면 여기에 떠요.</p>
          ) : (
            <ul className="dash-rows">
              {data.waiting.items.map((item) => (
                <li key={item.id}>
                  <Link className="row-link" to={reviewPath(project.key, item.id)}>
                    <Kind kind={item.kind}>{kindLabel(item.kind)}</Kind>
                    <span className="row-title">{item.title}</span>
                    <span className="row-meta">
                      <Icon name="clock" size={14} />
                      {waited(hoursBetween(item.createdAt, now))}
                    </span>
                    <Icon name="chevron" size={16} />
                  </Link>
                </li>
              ))}
              {data.waiting.count > data.waiting.items.length && (
                <li className="row-more">그 밖에 {data.waiting.count - data.waiting.items.length}건</li>
              )}
            </ul>
          )}
        </Card>

        <Card
          headingId="claims-title"
          title="지금 고치는 곳"
          count={data.claims.length}
          aside={
            <Link className="card-link" to={projectPath(project.key, 'tasks')}>
              할 일{data.myTasks > 0 ? ` · 내가 맡은 일 ${data.myTasks}` : ''}
            </Link>
          }
        >
          <Notice message={notice} />
          <ErrorText message={error} />
          {data.claims.length === 0 ? (
            <p className="empty-line">지금 고치는 곳이 없어요. 에이전트가 파일을 고치기 전에 작업 중 표시를 하면 여기에 떠요.</p>
          ) : (
            <ul className="dash-rows" id="claims-list">
              {shownClaims.map((claim) => (
                <ClaimRow
                  key={claim.id}
                  claim={claim}
                  now={now}
                  roleLabel={roleLabel(claim.role)}
                  tasksPath={projectPath(project.key, 'tasks')}
                  canRelease={canDecide}
                  onRelease={setConfirming}
                />
              ))}
            </ul>
          )}
          {hiddenClaims > 0 || claimsOpen ? (
            <button
              type="button"
              className="ghost-button small-button more-toggle"
              aria-expanded={claimsOpen}
              aria-controls="claims-list"
              onClick={() => setClaimsOpen(!claimsOpen)}
            >
              {claimsOpen ? '접기' : `나머지 ${hiddenClaims}곳 더 보기`}
            </button>
          ) : null}
        </Card>

        <Card headingId="chart-title" title="작업 기록 흐름" aside={<span className="card-note">최근 14일</span>}>
          <HomeChart activity={data.activity} />
        </Card>

        <Card
          headingId="recent-title"
          title="최근 활동"
          aside={
            data.recent.length > 0 && (
              <Link className="card-link" to={projectPath(project.key, 'logs')}>
                모두 보기
              </Link>
            )
          }
        >
          {data.recent.length === 0 ? (
            <p className="empty-line">아직 기록이 없어요. 에이전트가 일을 마치면 무엇을 바꿨는지 남겨요.</p>
          ) : (
            <Feed
              rows={data.recent.map((log) => ({
                key: log.id,
                title: log.summary,
                meta: `${log.author}의 에이전트 · ${toolAndRole(log.tool, roleLabel(log.agentRole))} · ${ago(now, log.createdAt)}`,
              }))}
            />
          )}
        </Card>
      </div>
      <HomeWeekly projectKey={project.key} loaded={weeklyMissing ? null : weekly} />
      <ConfirmDialog question={question} onYes={() => void confirmed()} onNo={() => setConfirming(null)} />
    </main>
  );
}

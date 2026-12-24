import { useState } from 'react';
import { ConfirmDialog, type Question } from '../../common/ConfirmDialog';
import { ago, hoursBetween, toolAndRole, waited } from '../../common/format';
import { Skeleton } from '../../common/labels';
import { messageOf, type ProjectDetail, type Task, type TaskFilter, type TaskList, type TaskStatus } from '../data/api';
import { useService } from '../data/context';
import { useLoad } from '../data/useLoad';
import { Avatar, Chip, Status } from '../parts/Chips';
import { Callout, EmptyState, ErrorText, LoadError, Notice } from '../parts/Feedback';
import { Icon } from '../parts/Icon';
import { PageHead, useDocumentTitle } from '../parts/Page';
import { ToggleChip } from '../parts/ToggleChip';
import { TaskAdd } from './TaskAdd';
import { TaskDatesEdit } from './TaskDatesEdit';

// 할 일(FT-25, 서버 이름은 tasks). 프로젝트에 필요한 일을 두고, 사람이 가져가면 그 일의 담당이 된다.
// 에이전트가 claim_area에 할 일 번호를 적으면 그 표시("지금 고치는 곳")가 할 일 밑에 붙어 보인다. 설계는 docs/tasks.md.
// 누가 무엇을 하는지는 서버가 정하고 거절 문장을 준다. 화면은 단추를 그 사람에게 맞게 보이기만 한다.

const STATUS_ORDER: TaskStatus[] = ['open', 'taken', 'done', 'dropped'];

const FIRST_FILTER: TaskFilter = { status: ['open', 'taken'], assignees: [], unassigned: false };

const SUB = '프로젝트에 필요한 일. 가져가면 내가 담당이 되고, 에이전트가 이 일로 고치는 곳이 밑에 붙어 보여요.';

/** 확인 창으로 물어 둔 일. 끝내기와 취소는 되돌릴 수 없어서 한 번 묻는다. */
type Confirming = { kind: 'done' | 'drop'; task: Task } | null;

/** 칩으로 고른 조건을 서버에 물을 모양으로 바꾼다. 상태를 하나도 고르지 않았으면 네 상태를 모두 묻는다. */
function asked(filter: TaskFilter): TaskFilter {
  return { ...filter, status: filter.status.length > 0 ? filter.status : STATUS_ORDER };
}

function toggled<T>(list: T[], value: T, on: boolean, order: T[]): T[] {
  const next = on ? [...list, value] : list.filter((x) => x !== value);
  return order.filter((x) => next.includes(x));
}

export function Tasks({ project }: { project: ProjectDetail }) {
  const { api } = useService();
  useDocumentTitle(`할 일 · ${project.label}`);
  const [filter, setFilter] = useState<TaskFilter>(FIRST_FILTER);
  const list = useLoad(() => api.tasks(project.key, asked(filter)), [api, project.key, filter]);
  const [adding, setAdding] = useState(false);
  const [editing, setEditing] = useState<Task | null>(null);
  const [confirming, setConfirming] = useState<Confirming>(null);
  const [busy, setBusy] = useState(false);
  const [notice, setNotice] = useState('');
  const [error, setError] = useState('');
  const roleLabel = (key: string) => project.roles.find((r) => r.key === key)?.label ?? key;

  /** 바꾸는 일을 하고 목록을 다시 받는다. 거절되면(409 포함) 서버 문장을 보이고 목록도 다시 받는다. */
  async function change(run: () => Promise<unknown>, done: string) {
    setBusy(true);
    setError('');
    setNotice('');
    try {
      await run();
      setNotice(done);
    } catch (problem) {
      setError(messageOf(problem));
    } finally {
      setBusy(false);
      list.reload();
    }
  }

  function confirmed() {
    const what = confirming;
    setConfirming(null);
    if (!what) return;
    const { task } = what;
    if (what.kind === 'done') {
      void change(() => api.finishTask(project.key, task.id, task.updatedAt), `할 일(#${task.id})을 끝냈어요.`);
    } else {
      void change(() => api.dropTask(project.key, task.id, task.updatedAt), `할 일(#${task.id})을 취소했어요.`);
    }
  }

  const question: Question | null =
    confirming === null
      ? null
      : confirming.kind === 'done'
        ? {
            heading: '끝내기',
            text: `"${confirming.task.title}"을 끝낸 일로 둬요. 끝낸 일은 다시 열지 않아요. 더 할 것이 있으면 새 할 일을 만들어 주세요.`,
            yes: '끝내기',
          }
        : {
            heading: '취소',
            text: `"${confirming.task.title}"을 하지 않기로 해요. 지우지 않고 "취소"로 남으며 다시 열지 않아요.`,
            yes: '취소하기',
          };

  const data = list.data;
  const now = Date.now();
  const tasks = data?.tasks ?? [];
  const people = data ? [data.me, ...data.people.filter((name) => name !== data.me)] : [];
  const filtered = filter.assignees.length > 0 || filter.unassigned || filter.status.join() !== FIRST_FILTER.status.join();

  return (
    <main className="page tasks-page" id="main">
      <PageHead title="할 일" sub={SUB}>
        <button type="button" className="primary" onClick={() => setAdding(true)}>
          <Icon name="plus" size={16} /> 할 일 만들기
        </button>
      </PageHead>
      <div className="task-filters">
        <div className="task-filter" role="group" aria-labelledby="task-filter-people">
          <span id="task-filter-people" className="task-filter-label">
            사람
          </span>
          {people.map((name) => (
            <ToggleChip
              key={name}
              pressed={filter.assignees.includes(name)}
              onChange={(on) => setFilter({ ...filter, assignees: toggled(filter.assignees, name, on, people) })}
            >
              {name === data?.me ? `나(${name})` : name}
            </ToggleChip>
          ))}
          <ToggleChip pressed={filter.unassigned} onChange={(on) => setFilter({ ...filter, unassigned: on })}>
            담당 없음
          </ToggleChip>
        </div>
        <div className="task-filter" role="group" aria-labelledby="task-filter-status">
          <span id="task-filter-status" className="task-filter-label">
            상태
          </span>
          {STATUS_ORDER.map((status) => (
            <ToggleChip
              key={status}
              pressed={filter.status.includes(status)}
              onChange={(on) => setFilter({ ...filter, status: toggled(filter.status, status, on, STATUS_ORDER) })}
            >
              {STATUS_LABEL[status]}
            </ToggleChip>
          ))}
        </div>
        <p className="muted small task-filter-hint">
          고르지 않은 묶음은 모두 보여요. 마감이 가까운 일부터 보이고, 끝내거나 취소한 일은 맨 뒤에 있어요.
          {filtered && (
            <>
              {' '}
              <button type="button" className="link-button" onClick={() => setFilter(FIRST_FILTER)}>
                처음 조건으로
              </button>
            </>
          )}
        </p>
      </div>
      <Notice message={notice} />
      <ErrorText message={error} />
      {adding && (
        <TaskAdd
          project={project}
          onClose={() => setAdding(false)}
          onAdded={(task) => {
            setAdding(false);
            setError('');
            setNotice(`할 일(#${task.id})을 만들었어요. 할 사람이 가져가기를 누르면 담당이 돼요.`);
            setFilter(FIRST_FILTER);
            list.reload();
          }}
        />
      )}
      {editing && (
        <TaskDatesEdit
          project={project}
          task={editing}
          onClose={() => setEditing(null)}
          onSaved={(task) => {
            setEditing(null);
            setError('');
            setNotice(`할 일(#${task.id})의 날짜를 고쳤어요.`);
            list.reload();
          }}
          onRefused={(message) => {
            setEditing(null);
            setNotice('');
            setError(message);
            list.reload();
          }}
        />
      )}
      {list.error && data && <LoadError message={list.error} onRetry={list.reload} />}
      {data && data.total > tasks.length && (
        <Callout tone="warn" role="note">
          {data.total}건 가운데 {tasks.length}건만 보여요. 찾는 일이 없으면 사람이나 상태 칩으로 좁혀 보세요.
        </Callout>
      )}
      {list.loading && !data ? (
        <Skeleton label="할 일을 불러오는 중이에요" />
      ) : list.error && !data ? (
        <LoadError message={list.error} onRetry={list.reload} />
      ) : tasks.length === 0 ? (
        <EmptyState
          icon="check"
          title={filtered ? '고른 조건에 맞는 할 일이 없어요' : '할 일이 없어요'}
          text={
            filtered
              ? '사람이나 상태 칩을 바꿔 보세요. 고르지 않은 묶음은 모두 보여요.'
              : '할 일을 만들면 팀의 누구나 보고 가져갈 수 있어요.'
          }
          action={{ label: '할 일 만들기', onClick: () => setAdding(true) }}
        />
      ) : (
        <ul className="sheet task-list" aria-label={`할 일 ${tasks.length}건`}>
          {tasks.map((task) => (
            <TaskRow
              key={task.id}
              task={task}
              list={data as TaskList}
              now={now}
              busy={busy}
              roleLabel={roleLabel}
              onTake={() =>
                void change(() => api.takeTask(project.key, task.id, task.updatedAt), `할 일(#${task.id})을 가져갔어요. 이제 내 담당이에요.`)
              }
              onRelease={() =>
                void change(() => api.releaseTask(project.key, task.id, task.updatedAt), `할 일(#${task.id})의 담당을 풀었어요. 다시 열린 일이 됐어요.`)
              }
              onDates={() => setEditing(task)}
              onDone={() => setConfirming({ kind: 'done', task })}
              onDrop={() => setConfirming({ kind: 'drop', task })}
            />
          ))}
        </ul>
      )}
      <ConfirmDialog question={question} onYes={confirmed} onNo={() => setConfirming(null)} />
    </main>
  );
}

const STATUS_LABEL: Record<TaskStatus, string> = { open: '열림', taken: '맡음', done: '끝남', dropped: '취소' };

interface TaskRowProps {
  task: Task;
  list: TaskList;
  now: number;
  busy: boolean;
  roleLabel: (key: string) => string;
  onTake: () => void;
  onRelease: () => void;
  onDates: () => void;
  onDone: () => void;
  onDrop: () => void;
}

/** 할 일 한 줄. 제목, 상태, 담당, 파트, 기간, 그 아래에 지금 고치는 곳과 최근 작업 기록. 단추는 그 사람이 할 수 있는 것만 둔다. */
function TaskRow({ task, list, now, busy, roleLabel, onTake, onRelease, onDates, onDone, onDrop }: TaskRowProps) {
  const mine = task.assignee !== null && task.assignee === list.me;
  const closed = task.status === 'done' || task.status === 'dropped';
  const canClose = !closed && (mine || task.createdBy === list.me || list.canManage);
  const canRelease = task.status === 'taken' && (mine || list.canManage);
  const titleId = `task-${task.id}-title`;

  return (
    <li className="task-row" aria-labelledby={titleId}>
      <div className="task-main">
        <div className="task-head">
          <span className="task-no">#{task.id}</span>
          <h3 id={titleId} className="task-title">
            {task.title}
          </h3>
          <Status on={!closed}>{STATUS_LABEL[task.status]}</Status>
        </div>
        <div className="chips task-meta">
          {task.assignee ? (
            <span className="task-assignee">
              <Avatar name={task.assignee} small />
              담당 <b>{task.assignee}</b>
              {/* 에이전트가 take_task로 가져갔으면 "도구 · 파트"(결정 #8). 사람이 화면에서 가져갔으면 없다. */}
              {task.takenTool && ` · ${task.role ? toolAndRole(task.takenTool, roleLabel(task.role)) : task.takenTool}`}
              {mine && <span className="sr-only">(나)</span>}
              {task.takenAt !== null && <span className="muted"> · {ago(now, task.takenAt)} 가져감</span>}
            </span>
          ) : (
            !closed && <span className="muted">담당 없음</span>
          )}
          {task.role && <Chip>{roleLabel(task.role)}</Chip>}
          {(task.startOn || task.dueOn) && (
            <Chip className={!closed && task.dueOn && overdue(task.dueOn, now) ? 'late' : undefined}>{period(task)}</Chip>
          )}
          {/* 만든 쪽(2026-11-19). 에이전트가 만든 일은 주인이나 승인자의 에이전트가 create_task로 만든 것이다. */}
          <Chip className={task.createdVia === 'agent' ? 'by-agent' : undefined}>
            {task.createdVia === 'agent'
              ? task.createdTool
                ? `에이전트가 만듦 · ${task.createdTool}`
                : '에이전트가 만듦'
              : '사람이 만듦'}
          </Chip>
          <span className="muted small">
            {task.createdVia === 'agent' ? `에이전트의 주인 ${task.createdBy}` : `만든 사람 ${task.createdBy}`}
            {closed && task.closedBy && ` · ${task.status === 'done' ? '끝낸' : '취소한'} 사람 ${task.closedBy}`}
          </span>
        </div>
        {task.body && <p className="task-body">{task.body}</p>}
        {task.claims.length > 0 && (
          <div className="task-claims">
            <p className="task-sub">
              <Icon name="pencil" size={14} /> 지금 고치는 곳
            </p>
            <ul>
              {task.claims.map((claim) => (
                <li key={claim.id}>
                  <span>
                    <b>{claim.owner}</b>의 에이전트 · {toolAndRole(claim.tool, roleLabel(claim.role))} · 브랜치 <code>{claim.branch}</code> ·{' '}
                    {waited(hoursBetween(now, claim.expiresAt))} 남음
                  </span>
                  <span className="areas">
                    {claim.areas.map((area) => (
                      <code key={area}>{area}</code>
                    ))}
                  </span>
                </li>
              ))}
            </ul>
          </div>
        )}
        {task.logs.length > 0 && (
          <div className="task-logs">
            <p className="task-sub">
              <Icon name="activity" size={14} /> 최근 작업 기록
            </p>
            <ul>
              {task.logs.map((log) => (
                <li key={log.id}>
                  {log.summary}{' '}
                  <span className="muted small">
                    · {log.author}의 에이전트 · {toolAndRole(log.tool, roleLabel(log.agentRole))} · {ago(now, log.createdAt)}
                  </span>
                </li>
              ))}
            </ul>
          </div>
        )}
      </div>
      {!closed && (
        <div className="task-actions">
          {task.status === 'open' && (
            <button type="button" className="primary small-button" disabled={busy} onClick={onTake}>
              가져가기
            </button>
          )}
          {canRelease && (
            <button type="button" className="small-button" disabled={busy} onClick={onRelease}>
              {mine ? '내려놓기' : '담당 풀기'}
            </button>
          )}
          {canClose && (
            <button type="button" className="small-button" disabled={busy} onClick={onDates}>
              날짜 고치기
            </button>
          )}
          {canClose && (
            <button type="button" className="small-button" disabled={busy} onClick={onDone}>
              끝내기
            </button>
          )}
          {canClose && (
            <button type="button" className="ghost-button small-button" disabled={busy} onClick={onDrop}>
              취소
            </button>
          )}
        </div>
      )}
    </li>
  );
}

/** 기간 칩의 글. "2026-12-08 ~ 마감 2026-12-12", "마감 2026-12-12", "2026-12-08부터". */
function period({ startOn, dueOn }: Pick<Task, 'startOn' | 'dueOn'>): string {
  if (startOn && dueOn) return startOn === dueOn ? `${dueOn} 하루` : `${startOn} ~ 마감 ${dueOn}`;
  if (dueOn) return `마감 ${dueOn}`;
  return `${startOn}부터`;
}

/** 마감 날짜가 오늘(이 컴퓨터의 날짜)보다 앞인지. */
function overdue(dueOn: string, now: number): boolean {
  const today = new Date(now);
  const key = `${today.getFullYear()}-${String(today.getMonth() + 1).padStart(2, '0')}-${String(today.getDate()).padStart(2, '0')}`;
  return dueOn < key;
}

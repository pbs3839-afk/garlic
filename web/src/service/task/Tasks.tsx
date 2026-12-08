import { useState } from 'react';
import { ConfirmDialog, type Question } from '../../common/ConfirmDialog';
import { ago, hoursBetween, toolAndRole, waited } from '../../common/format';
import { Skeleton } from '../../common/labels';
import { messageOf, type ProjectDetail, type Task, type TaskList, type TaskStatus } from '../data/api';
import { useService } from '../data/context';
import { useLoad } from '../data/useLoad';
import { Avatar, Chip, Status } from '../parts/Chips';
import { EmptyState, ErrorText, LoadError, Notice } from '../parts/Feedback';
import { Icon } from '../parts/Icon';
import { PageHead, useDocumentTitle } from '../parts/Page';
import { Tabs } from '../parts/Tabs';
import { TaskAdd } from './TaskAdd';

// 할 일(FT-25, 서버 이름은 tasks). 프로젝트에 필요한 일을 두고, 사람이 가져가면 그 일의 담당이 된다.
// 에이전트가 claim_area에 할 일 번호를 적으면 그 표시("지금 고치는 곳")가 할 일 밑에 붙어 보인다. 설계는 docs/tasks.md.
// 누가 무엇을 하는지는 서버가 정하고 거절 문장을 준다. 화면은 단추를 그 사람에게 맞게 보이기만 한다.

type View = 'open' | 'mine' | 'closed';

const VIEWS: { value: View; label: string }[] = [
  { value: 'open', label: '열림·맡음' },
  { value: 'mine', label: '내가 맡은 일' },
  { value: 'closed', label: '끝남·취소' },
];

const STATUSES: Record<View, TaskStatus[]> = {
  open: ['open', 'taken'],
  mine: ['taken'],
  closed: ['done', 'dropped'],
};

const SUB = '프로젝트에 필요한 일. 가져가면 내가 담당이 되고, 에이전트가 이 일로 고치는 곳이 밑에 붙어 보여요.';

/** 확인 창으로 물어 둔 일. 끝내기와 취소는 되돌릴 수 없어서 한 번 묻는다. */
type Confirming = { kind: 'done' | 'drop'; task: Task } | null;

export function Tasks({ project }: { project: ProjectDetail }) {
  const { api } = useService();
  useDocumentTitle(`할 일 · ${project.label}`);
  const [view, setView] = useState<View>('open');
  const list = useLoad(() => api.tasks(project.key, STATUSES[view]), [api, project.key, view]);
  const [adding, setAdding] = useState(false);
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
  const tasks = data ? (view === 'mine' ? data.tasks.filter((t) => t.assignee === data.me) : data.tasks) : [];

  return (
    <main className="page tasks-page" id="main">
      <PageHead title="할 일" sub={SUB}>
        <button type="button" className="primary" onClick={() => setAdding(true)}>
          <Icon name="plus" size={16} /> 할 일 만들기
        </button>
      </PageHead>
      <Tabs label="할 일 거르기" value={view} options={VIEWS} onChange={setView} />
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
            setView('open');
            list.reload();
          }}
        />
      )}
      {list.loading && !data ? (
        <Skeleton label="할 일을 불러오는 중이에요" />
      ) : list.error && !data ? (
        <LoadError message={list.error} onRetry={list.reload} />
      ) : tasks.length === 0 ? (
        <EmptyState
          icon="check"
          title={view === 'closed' ? '끝내거나 취소한 일이 없어요' : view === 'mine' ? '내가 맡은 일이 없어요' : '할 일이 없어요'}
          text={
            view === 'mine'
              ? '열린 일에서 가져가기를 누르면 내 담당이 돼요. 내 에이전트의 brief 맨 앞에 그 일이 나와요.'
              : '할 일을 만들면 팀의 누구나 보고 가져갈 수 있어요.'
          }
          action={view === 'closed' ? undefined : { label: '할 일 만들기', onClick: () => setAdding(true) }}
        />
      ) : (
        // 파트별로 묶는다(2026-11-19). 파트의 순서는 설정의 파트 순서이고, 파트를 정하지 않은 일은 맨 뒤에 둔다.
        <div className="task-groups">
          {groupByRole(tasks, project.roles.map((r) => r.key)).map(({ role, items }) => {
            const label = role === null ? '파트 없음' : roleLabel(role);
            const headingId = `task-group-${role ?? 'none'}`;
            return (
              <section key={role ?? 'none'} className="task-group" aria-labelledby={headingId}>
                <h2 id={headingId} className="task-group-title">
                  {label} <span className="head-count">{items.length}</span>
                </h2>
                <ul className="sheet task-list" aria-label={`${label} 할 일`}>
                  {items.map((task) => (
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
                      onDone={() => setConfirming({ kind: 'done', task })}
                      onDrop={() => setConfirming({ kind: 'drop', task })}
                    />
                  ))}
                </ul>
              </section>
            );
          })}
        </div>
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
  onDone: () => void;
  onDrop: () => void;
}

/** 할 일 한 줄. 제목, 상태, 담당, 파트, 마감, 그 아래에 지금 고치는 곳과 최근 작업 기록. 단추는 그 사람이 할 수 있는 것만 둔다. */
function TaskRow({ task, list, now, busy, roleLabel, onTake, onRelease, onDone, onDrop }: TaskRowProps) {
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
          {task.dueOn && <Chip className={!closed && overdue(task.dueOn, now) ? 'late' : undefined}>마감 {task.dueOn}</Chip>}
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

/** 파트별 묶음. roleOrder(설정의 파트 순서)를 따르고, 거기 없는 파트는 그 뒤에, 파트 없는 일은 맨 뒤에 둔다. 빈 묶음은 만들지 않는다. */
function groupByRole(tasks: Task[], roleOrder: string[]): { role: string | null; items: Task[] }[] {
  const groups = new Map<string | null, Task[]>();
  for (const task of tasks) groups.set(task.role, [...(groups.get(task.role) ?? []), task]);
  const known = roleOrder.filter((key) => groups.has(key));
  const unknown = [...groups.keys()].filter((key): key is string => key !== null && !roleOrder.includes(key));
  const order: (string | null)[] = [...known, ...unknown, ...(groups.has(null) ? [null] : [])];
  return order.map((role) => ({ role, items: groups.get(role) ?? [] }));
}

/** 마감 날짜가 오늘(이 컴퓨터의 날짜)보다 앞인지. */
function overdue(dueOn: string, now: number): boolean {
  const today = new Date(now);
  const key = `${today.getFullYear()}-${String(today.getMonth() + 1).padStart(2, '0')}-${String(today.getDate()).padStart(2, '0')}`;
  return dueOn < key;
}

import { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import { hoursBetween, waited } from '../../common/format';
import { labelsOf, Skeleton } from '../../common/labels';
import {
  ApiError,
  messageOf,
  type ItemDetail,
  type ProjectDetail,
  type ReviewItem,
  type Reviews,
  type SettingChoices,
  type SettingUse,
} from '../data/api';
import { notifyProjectChanged } from '../data/changes';
import { useService } from '../data/context';
import { Kind } from '../parts/Chips';
import { Callout, EmptyState, LoadError, Notice } from '../parts/Feedback';
import { MiniStats } from '../parts/MiniStats';
import { PageHead, PageTitle, useDocumentTitle } from '../parts/Page';
import { Tabs } from '../parts/Tabs';
import { projectPath, replaceSearchParam, useSearchParam } from '../app/router';
import { replacedAlready, ReviewDetail, type Mode } from './ReviewDetail';

type Filter = 'all' | 'conflict';

const REQUIRED: SettingUse = { mode: 'required', groupId: null };

/** 바꾸려던 세팅의 쓰임을 이어받아요. 없으면 필수예요. */
function startingUse(item: ReviewItem, choices: SettingChoices | null): SettingUse {
  const old = item.replaces === null ? undefined : choices?.options.find((o) => o.itemId === item.replaces!.id);
  if (old) return { mode: old.mode, groupId: old.groupId };
  // 에이전트가 GitHub에서 찾아 추천한 세팅은 선택 세팅으로 시작해요. 서버도 비워 보내면 선택으로 둬요.
  return item.recommendation ? { mode: 'optional', groupId: null } : REQUIRED;
}

function show(id: number | null) {
  replaceSearchParam('item', id === null ? null : String(id));
}

function typing(target: EventTarget | null) {
  return target instanceof HTMLElement && (target.isContentEditable || ['INPUT', 'TEXTAREA', 'SELECT'].includes(target.tagName));
}

export function Review({ project }: { project: ProjectDetail }) {
  useDocumentTitle(`승인 · ${project.label}`);
  const { api } = useService();
  const labels = labelsOf(project);
  const [data, setData] = useState<Reviews | null>(null);
  // 고른 제안은 주소의 item이 정한다. 홈에서 누른 제안이 열리고, 새로고침과 뒤로 가기를 해도 그대로다. 없으면 맨 앞의 것이다.
  const param = useSearchParam('item');
  const asked = param !== null && /^\d+$/.test(param) ? Number(param) : null;
  const selected = asked ?? data?.items[0]?.id ?? null;
  const [loadError, setLoadError] = useState('');
  const [filter, setFilter] = useState<Filter>('all');
  const [mode, setMode] = useState<Mode>('view');
  const [edit, setEdit] = useState({ title: '', summary: '' });
  const [busy, setBusy] = useState(false);
  const [notice, setNotice] = useState('');
  const [error, setError] = useState('');
  const [detail, setDetail] = useState<ItemDetail | null>(null);
  const [done, setDone] = useState({ approved: 0, rejected: 0 });
  const [choices, setChoices] = useState<SettingChoices | null>(null);
  const [chosenUse, setChosenUse] = useState<{ id: number; use: SettingUse } | null>(null);
  const [choicesError, setChoicesError] = useState('');
  const [choicesRound, setChoicesRound] = useState(0);
  const [detailError, setDetailError] = useState('');
  const [detailRound, setDetailRound] = useState(0);
  const detailRef = useRef<HTMLElement>(null);
  const now = Date.now();
  const canDecide = project.myRole !== 'member';

  const load = useCallback(
    async (keepIndex?: number) => {
      try {
        const value = await api.reviews(project.key);
        setData(value);
        setLoadError('');
        // 처리한 제안의 번호를 주소에 남기지 않고 그 자리의 다음 제안으로 옮긴다.
        if (keepIndex !== undefined) show(value.items[Math.min(keepIndex, value.items.length - 1)]?.id ?? null);
      } catch (problem) {
        setLoadError(messageOf(problem));
      }
    },
    [api, project.key],
  );

  useEffect(() => {
    void load();
  }, [load]);

  const conflicts = useMemo(() => {
    const count = new Map<number, number>();
    for (const item of data?.items ?? []) if (item.replaces) count.set(item.replaces.id, (count.get(item.replaces.id) ?? 0) + 1);
    return count;
  }, [data]);
  const inConflict = (item: ReviewItem) => item.replaces !== null && (conflicts.get(item.replaces.id) ?? 0) > 1;
  const list = (data?.items ?? []).filter((x) => filter === 'all' || inConflict(x));
  const index = list.findIndex((x) => x.id === selected);
  const item = index >= 0 ? list[index] : null;
  // 주소의 제안이 목록에 없으면 다른 제안을 대신 열지 않는다. 누른 것인 줄 알고 승인할 수 있다.
  const gone = asked !== null && data !== null && !data.items.some((x) => x.id === asked);
  // 좁은 화면에서 목록 대신 상세를 보일지.
  const open = asked !== null && item !== null;

  const hasSetting = (data?.items ?? []).some((x) => x.setting);
  useEffect(() => {
    if (!hasSetting || !canDecide) {
      setChoicesError(''); // 세팅 항목이 다 빠지면 그 쓰임을 받지 못했다는 알림도 내린다.
      return;
    }
    let live = true;
    setChoicesError('');
    api.settingChoices(project.key).then(
      (value) => live && setChoices(value),
      (problem) => {
        if (!live) return;
        setChoices(null);
        setChoicesError(messageOf(problem));
      },
    );
    return () => {
      live = false;
    };
  }, [api, project.key, hasSetting, canDecide, choicesRound]);

  const use = item && chosenUse?.id === item.id ? chosenUse.use : item ? startingUse(item, choices) : REQUIRED;

  async function createGroup(label: string, pick: 'one' | 'many') {
    setError('');
    try {
      const value = await api.createSettingGroup(project.key, label, pick);
      setChoices(value);
      return value.groups.find((g) => g.label === label)?.id ?? null;
    } catch (problem) {
      setError(messageOf(problem));
      return null;
    }
  }

  // 다른 항목으로 옮길 때만 보기로 돌린다. 이력을 다시 불러와도(detailRound) 열어 둔 반려 칸은 닫지 않는다.
  useEffect(() => {
    setMode('view');
    setError('');
  }, [item?.id]);

  useEffect(() => {
    setDetail(null);
    setDetailError('');
    if (!item) return;
    let live = true;
    api.item(project.key, item.id).then(
      (value) => live && setDetail(value),
      (problem) => live && setDetailError(messageOf(problem)),
    );
    return () => {
      live = false;
    };
  }, [api, project.key, item?.id, detailRound]);

  const move = useCallback(
    (step: number) => {
      if (list.length === 0) return;
      const next = list[index < 0 ? 0 : Math.max(0, Math.min(list.length - 1, index + step))];
      show(next.id);
    },
    [list, index],
  );

  async function act(kind: 'approve' | 'reject') {
    if (!item) return;
    setBusy(true);
    setError('');
    setNotice('');
    const at = index;
    try {
      // 사람이 쓰임을 고르지 않았으면 비워 보낸다. 서버가 바꾸려던 세팅의 쓰임을 이어받고, 없으면 필수로 둔다(추천은 선택).
      const chosen = item.setting && chosenUse?.id === item.id ? chosenUse.use : undefined;
      if (kind === 'approve') await api.approveItem(project.key, item.id, item.updatedAt, chosen);
      else await api.rejectItem(project.key, item.id, item.updatedAt);
      setDone((d) => ({ approved: d.approved + (kind === 'approve' ? 1 : 0), rejected: d.rejected + (kind === 'reject' ? 1 : 0) }));
      setNotice(`${kind === 'approve' ? '승인했어요' : '반려했어요'}: ${item.title}. 다음 제안을 열어요.`);
      await load(asked === null ? undefined : at);
      notifyProjectChanged();
    } catch (problem) {
      if (problem instanceof ApiError && problem.status === 409) {
        setNotice(problem.message);
        await load();
      } else {
        setError(messageOf(problem));
      }
    } finally {
      setBusy(false);
      setMode('view');
    }
  }

  async function saveEdit() {
    if (!item) return;
    setBusy(true);
    setError('');
    try {
      await api.editItem(project.key, item.id, { title: edit.title, summary: edit.summary, roles: item.roles, updatedAt: item.updatedAt });
      setNotice('고쳤어요. 내용을 보고 승인해 주세요.');
      setMode('view');
      await load();
    } catch (problem) {
      setError(messageOf(problem));
      if (problem instanceof ApiError && problem.status === 409) await load();
    } finally {
      setBusy(false);
    }
  }

  function startEdit() {
    if (!item) return;
    setEdit({ title: item.title, summary: item.summary });
    setMode('edit');
  }

  useEffect(() => {
    function onKey(event: KeyboardEvent) {
      if (event.metaKey || event.ctrlKey || event.altKey || typing(event.target) || busy) return;
      // 누르고 있으면 되풀이되는 키는 받지 않는다. A를 누르고 있다가 여러 건을 잇달아 승인하지 않게 한다.
      if (event.repeat || somethingOpen(event.target)) return;
      const key = event.key.toLowerCase();
      if (!canDecide && ['a', 'r', 'e'].includes(key)) return;
      if (key === 'j') move(1);
      else if (key === 'k') move(-1);
      else if (key === 'a' && item && mode === 'view' && !replacedAlready(item)) void act('approve');
      else if (key === 'r' && item && mode === 'view') setMode('reject');
      else if (key === 'e' && item && mode === 'view') startEdit();
      else return;
      event.preventDefault();
    }
    window.addEventListener('keydown', onKey);
    return () => window.removeEventListener('keydown', onKey);
  });

  if (!data) {
    return (
      <main className="page">
        <PageTitle>승인</PageTitle>
        {loadError ? <LoadError message={loadError} onRetry={() => void load()} /> : <Skeleton />}
      </main>
    );
  }

  const oldest = data.waiting.oldestCreatedAt;

  return (
    <main className={`page review${open ? ' open' : ''}`}>
      <PageHead title="승인" sub="승인한 것만 팀의 모든 에이전트가 따라요. 한 건씩 확정해요.">
        <MiniStats label="승인 요약">
          <li>
            <b>{data.waiting.count}</b>건 기다림
          </li>
          {oldest !== null && (
            <li>
              가장 오래 <b>{waited(hoursBetween(oldest, now))}</b>
            </li>
          )}
          {(done.approved > 0 || done.rejected > 0) && (
            <li>
              방금 승인 <b>{done.approved}</b> · 반려 <b>{done.rejected}</b>
            </li>
          )}
        </MiniStats>
      </PageHead>

      <Notice message={notice} />
      {choicesError && (
        <LoadError message={`세팅의 쓰임(필수, 선택, 묶음)을 받지 못했어요. ${choicesError}`} onRetry={() => setChoicesRound((x) => x + 1)} />
      )}

      {gone && data.items.length > 0 && (
        <Callout tone="warn" role="status">
          연 제안(#{asked})은 이미 처리됐거나 없어요. 목록에서 다른 제안을 골라 주세요.
        </Callout>
      )}

      {data.items.length === 0 ? (
        <EmptyState
          icon="check"
          done
          title="기다리는 제안을 다 처리했어요"
          text="에이전트가 새로 제안하면 여기에 떠요. 승인한 것은 팀 지식에서 봐요."
          action={{ label: '팀 지식 보기', to: projectPath(project.key, 'items') }}
        />
      ) : (
        <div className="review-grid">
          <section className="sheet review-list" aria-label="기다리는 제안">
            <Tabs
              label="거르기"
              value={filter}
              onChange={setFilter}
              options={[
                { value: 'all', label: `전부 ${data.items.length}` },
                { value: 'conflict', label: `같은 것을 바꾸는 제안 ${data.items.filter(inConflict).length}` },
              ]}
            />
            <ul className="queue">
              {list.map((x) => (
                <li key={x.id}>
                  <button
                    type="button"
                    className="queue-row"
                    aria-current={x.id === selected ? 'true' : undefined}
                    onClick={() => {
                      show(x.id);
                      requestAnimationFrame(() => detailRef.current?.focus({ preventScroll: true }));
                    }}
                  >
                    <span className="queue-top">
                      <Kind kind={x.kind}>{labels.kind(x.kind)}</Kind>
                      {inConflict(x) && <span className="flag">항목(#{x.replaces!.id})을 같이 바꿈</span>}
                      <span className="row-meta">{waited(hoursBetween(x.createdAt, now))}</span>
                    </span>
                    <span className="queue-title">{x.title}</span>
                    <span className="queue-sub">
                      {x.author}의 {x.via === 'agent' ? '에이전트' : '손'} · {x.roles.map(labels.role).join(', ')}
                    </span>
                  </button>
                </li>
              ))}
            </ul>
            <p className="keys" hidden={!canDecide}>
              <span className="kbd">J</span>
              <span className="kbd">K</span> 다음, 이전 · <span className="kbd">A</span> 승인 · <span className="kbd">R</span> 반려 ·{' '}
              <span className="kbd">E</span> 고치기
            </p>
          </section>

          {item && (
            <ReviewDetail
              ref={detailRef}
              item={item}
              detail={detail}
              detailError={detailError}
              onRetryDetail={() => setDetailRound((x) => x + 1)}
              labels={labels}
              conflictCount={item.replaces ? (conflicts.get(item.replaces.id) ?? 0) : 0}
              mode={mode}
              edit={edit}
              busy={busy}
              error={error}
              canDecide={canDecide}
              settingUse={
                item.setting && canDecide && choices
                  ? { groups: choices.groups, value: use, onChange: (next) => setChosenUse({ id: item.id, use: next }), onCreateGroup: createGroup }
                  : null
              }
              onBack={() => show(null)}
              onMode={setMode}
              onEdit={setEdit}
              onStartEdit={startEdit}
              onApprove={() => void act('approve')}
              onReject={() => void act('reject')}
              onSaveEdit={() => void saveEdit()}
            />
          )}
        </div>
      )}
    </main>
  );
}

/** 대화 상자나 펼친 메뉴가 떠 있으면 승인 화면의 단축키를 받지 않는다. */
function somethingOpen(target: EventTarget | null) {
  if (target instanceof Element && target.closest('dialog, details[open]')) return true;
  return document.querySelector('dialog[open], details.menu[open]') !== null;
}

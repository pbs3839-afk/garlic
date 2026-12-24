import { useCallback, useEffect, useState } from 'react';
import { ConfirmDialog, type Question } from '../../common/ConfirmDialog';
import { ago } from '../../common/format';
import { labelsOf, Skeleton } from '../../common/labels';
import { usePaged } from '../../common/usePaged';
import { messageOf, type GuardKind, type ItemDetail, type SlippedRule, type UnusedRule, type ItemRow, type ItemStatus, type ProjectDetail } from '../data/api';
import { useService } from '../data/context';
import { Kind } from '../parts/Chips';
import { GuardChip } from '../parts/Guard';
import { ErrorText, LoadError, Notice } from '../parts/Feedback';
import { Icon } from '../parts/Icon';
import { More } from '../parts/More';
import { PageHead, useDocumentTitle } from '../parts/Page';
import { SearchBox } from '../parts/SearchBox';
import { Tabs } from '../parts/Tabs';
import { navigate, projectPath, useSearchParam } from '../app/router';
import { KnowledgeAdd } from './KnowledgeAdd';
import { KnowledgeDetail } from './KnowledgeDetail';
import { SlippedRules } from './SlippedRules';
import { UnusedRules } from './UnusedRules';

const PAGE = 20;
const SUB = '사람이 승인한 결정과 규칙. 에이전트는 이것을 읽고 일해요.';

export function Knowledge({ project }: { project: ProjectDetail }) {
  useDocumentTitle(`팀 지식 · ${project.label}`);
  const { api } = useService();
  const labels = labelsOf(project);
  const activeRoles = project.roles.filter((r) => r.active);
  // 찾는 말은 주소의 q가 정한다. 이 화면에 있을 때 맨 위 찾기 칸으로 다시 찾아도 따라간다.
  const urlQ = useSearchParam('q') ?? '';
  const [kind, setKind] = useState('');
  const [status, setStatus] = useState<ItemStatus>('valid');
  const [role, setRole] = useState('');
  const [q, setQ] = useState(urlQ);
  const [typed, setTyped] = useState(urlQ);
  // 주소가 바뀐 때만 그리는 중에 맞춘다. 효과로 맞추면 첫 그리기 뒤에도 돌아 그 사이에 친 글자를 되돌린다.
  const [syncedQ, setSyncedQ] = useState(urlQ);
  if (urlQ !== syncedQ) {
    setSyncedQ(urlQ);
    setQ(urlQ);
    setTyped(urlQ);
  }
  const [selected, setSelected] = useState<number | null>(null);
  const [detail, setDetail] = useState<ItemDetail | null>(null);
  const [detailError, setDetailError] = useState('');
  const [open, setOpen] = useState(false);
  const [adding, setAdding] = useState(false);
  const [confirming, setConfirming] = useState<ItemDetail | null>(null);
  const [notice, setNotice] = useState('');
  const [error, setError] = useState('');
  const canRetire = project.myRole !== 'member';

  const load = useCallback(
    (offset: number) =>
      api.items(project.key, { status, kind: kind || undefined, role: role || undefined, q: q || undefined, offset, limit: PAGE }),
    [api, project.key, status, kind, role, q],
  );
  const list = usePaged<ItemRow>(load);
  const [slipped, setSlipped] = useState<SlippedRule[]>([]);
  const [unused, setUnused] = useState<UnusedRule[]>([]);

  useEffect(() => {
    let live = true;
    api.slippedRules(project.key).then(
      (value) => live && setSlipped(value),
      () => live && setSlipped([]),
    );
    // 서버에 아직 이 API가 없으면(404) 알림을 띄우지 않는다.
    api.unusedRules(project.key).then(
      (value) => live && setUnused(value),
      () => live && setUnused([]),
    );
    return () => {
      live = false;
    };
  }, [api, project.key, list.items]);

  useEffect(() => {
    if (!list.loading) setSelected(list.items?.[0]?.id ?? null);
  }, [list.loading]);

  useEffect(() => {
    setDetail(null);
    setDetailError('');
    if (selected === null) return;
    let live = true;
    api.item(project.key, selected).then(
      (value) => live && setDetail(value),
      (problem) => live && setDetailError(messageOf(problem)),
    );
    return () => {
      live = false;
    };
  }, [api, project.key, selected]);

  async function confirmed() {
    const item = confirming;
    setConfirming(null);
    if (!item) return;
    setNotice('');
    setError('');
    try {
      await api.retireItem(project.key, item.id, item.updatedAt);
      setNotice(`폐기했어요: ${item.title}. 지우지 않고 "폐기" 상태로 남아요.`);
      list.reload();
    } catch (problem) {
      setError(messageOf(problem));
    }
  }
  async function guarded(item: ItemDetail, guardKind: GuardKind | null, check: string) {
    try {
      const next = await api.setGuard(project.key, item.id, guardKind === null ? null : { kind: guardKind, check }, item.updatedAt);
      setDetail(next);
      list.reload();
    } catch (problem) {
      throw new Error(messageOf(problem));
    }
  }

  const question: Question | null =
    confirming === null
      ? null
      : { heading: '폐기', text: `"${confirming.title}"을 폐기해요. 지우지 않고 폐기로 남으며, 에이전트는 더 받지 않아요.`, yes: '폐기' };

  const now = Date.now();
  const rows = list.items ?? [];

  return (
    <main className={`page library${open ? ' open' : ''}`}>
      <PageHead title="팀 지식" sub={SUB}>
        <button type="button" className="primary" onClick={() => setAdding(true)}>
          <Icon name="plus" size={16} /> 직접 적기
        </button>
      </PageHead>
      <Notice message={notice} />
      <ErrorText message={error} />
      {adding && (
        <KnowledgeAdd
          project={project}
          kinds={project.kinds.filter((k) => k.active)}
          roles={activeRoles}
          onClose={() => setAdding(false)}
          onAdded={(title, added) => {
            setAdding(false);
            if (added === 'review') {
              setNotice(`적었어요: ${title}. 결정, 규칙, 약속은 승인자나 주인이 승인해야 따르는 중이 돼요. 지금은 "검토 중"에 있어요.`);
              setStatus('review');
            } else {
              setNotice(`적었어요: ${title}. 바로 따르는 중이 돼요.`);
              setStatus('valid');
            }
            list.reload();
          }}
        />
      )}

      <Tabs
        label="분류"
        className="wide-tabs"
        value={kind}
        onChange={setKind}
        options={[{ value: '', label: '전부' }, ...project.kinds.map((k) => ({ value: k.key, label: k.label }))]}
      />

      <form
        className="filter-bar"
        role="search"
        onSubmit={(event) => {
          event.preventDefault();
          // 주소에도 남긴다. 그래야 맨 위 찾기 칸으로 앞의 말을 다시 찾아도 주소가 바뀌어 따라간다.
          const next = typed.trim();
          setQ(next);
          navigate(projectPath(project.key, 'items') + (next ? `?q=${encodeURIComponent(next)}` : ''), { replace: true });
        }}
      >
        <SearchBox id="items-q" label="제목과 본문에서 찾기" placeholder="제목과 본문에서 찾기" value={typed} onChange={setTyped} />
        <label className="select">
          <span>상태</span>
          <select value={status} onChange={(e) => setStatus(e.target.value as ItemStatus)}>
            <option value="valid">따르는 중</option>
            <option value="review">검토 중</option>
            <option value="retired">폐기</option>
          </select>
        </label>
        <label className="select">
          <span>받는 파트</span>
          <select value={role} onChange={(e) => setRole(e.target.value)}>
            <option value="">전부</option>
            {activeRoles.map((r) => (
              <option key={r.key} value={r.key}>
                {r.label}
              </option>
            ))}
          </select>
        </label>
        <button type="submit" className="primary">
          찾기
        </button>
      </form>

      {slipped.length > 0 && (
        <SlippedRules
          rules={slipped}
          onPick={(id) => {
            setSelected(id);
            setOpen(true);
          }}
        />
      )}

      {unused.length > 0 && (
        <UnusedRules
          rules={unused}
          now={Date.now()}
          onPick={(id) => {
            setSelected(id);
            setOpen(true);
          }}
        />
      )}

      {list.error && <LoadError message={list.error} onRetry={list.reload} />}

      <div className="library-grid">
        <section className="sheet table-sheet" aria-label="팀 지식 목록">
          <p className="table-count">
            {list.items ? `${list.total}건` : ''}
            {q && ` · "${q}" 찾은 결과`}
          </p>
          {!list.items ? (
            <Skeleton />
          ) : rows.length === 0 ? (
            <p className="empty-line pad">맞는 것이 없어요. 상태를 "폐기"로 바꾸거나 찾는 말을 줄여 보세요.</p>
          ) : (
            <table className="data-table">
              <thead>
                <tr>
                  <th scope="col">제목</th>
                  <th scope="col">분류</th>
                  <th scope="col">받는 파트</th>
                  <th scope="col">바뀐 때</th>
                </tr>
              </thead>
              <tbody>
                {rows.map((row) => (
                  <tr key={row.id} aria-selected={row.id === selected}>
                    <td>
                      <button
                        type="button"
                        className="cell-button"
                        onClick={() => {
                          setSelected(row.id);
                          setOpen(true);
                        }}
                      >
                        <b>{row.title}</b>
                        <span>{row.summary}</span>
                      </button>
                    </td>
                    <td>
                      <Kind kind={row.kind}>{labels.kind(row.kind)}</Kind> <GuardChip guard={row.guard} />
                    </td>
                    <td className="muted-cell">{row.roles.map(labels.role).join(', ')}</td>
                    <td className="muted-cell nowrap">{ago(now, row.updatedAt)}</td>
                  </tr>
                ))}
              </tbody>
            </table>
          )}
          <More list={list} />
        </section>

        <KnowledgeDetail
          project={project}
          labels={labels}
          selected={selected}
          detail={detail}
          error={detailError}
          canWrite={canRetire}
          onBack={() => setOpen(false)}
          onRetire={setConfirming}
          onGuard={guarded}
        />
      </div>
      <ConfirmDialog question={question} onYes={() => void confirmed()} onNo={() => setConfirming(null)} />
    </main>
  );
}

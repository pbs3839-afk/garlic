import { useEffect, useRef, useState, type ReactNode } from 'react';
import { ago } from '../../common/format';
import { labelsOf, Skeleton } from '../../common/labels';
import {
  messageOf,
  type ItemRow,
  type ProjectDetail,
  type SettingChoices,
  type SettingGroup,
  type SettingUse,
  type SettingVersion,
} from '../data/api';
import { useService } from '../data/context';
import { Card } from '../parts/Card';
import { Chip, Kind } from '../parts/Chips';
import { CodeBlock } from '../parts/Copy';
import { Callout, EmptyState, ErrorText, LoadError } from '../parts/Feedback';
import { PageTitle, useDocumentTitle } from '../parts/Page';
import { Tabs } from '../parts/Tabs';
import { Switch } from '../parts/Switch';
import { Undecided } from '../parts/Undecided';
import { NewGroup, PICK_LABEL, SettingUseField } from './SettingUseField';
import { Link, projectPath } from '../app/router';

const SETTING_KIND = 'setting';

const PLUGIN = {
  install: 'claude plugin install garlic@garlic-team --scope project',
  hooks: [
    ['세션 시작', '새 세션이 열리면 자기 파트로 brief를 부르라고 알려요'],
    ['파일 수정 전', '다른 사람이 작업 중 표시를 한 곳이면 고치지 못하게 막아요'],
  ],
  skills: [
    ['brief', '내 파트에 맞는 팀 정보를 받아요'],
    ['setup-check', '이 컴퓨터의 Garlic 세팅을 점검해요'],
    ['init-project', '새 프로젝트의 처음 세팅을 해요'],
    ['team-writing', '팀원이 읽는 글을 쓰는 규칙'],
    ['recommend-skills', 'GitHub에서 맞는 스킬을 찾아 승인 후보로 올려요'],
  ],
} as const;

export function Skills({ project }: { project: ProjectDetail }) {
  useDocumentTitle(`세팅·스킬 · ${project.label}`);
  return (
    <main className="page skills">
      <PageTitle sub="에이전트가 일을 시작할 때 받는 세팅이에요. 사람이 승인한 것만 받아요. 선택 세팅은 내가 고른 것만 받아요.">세팅·스킬</PageTitle>
      <div className="skills-grid">
        <div>
          <SettingList project={project} />
        </div>
        <Card as="aside" className="plugin-card" headingId="plugin-title" title="공통 세팅" aside={<Chip>플러그인 garlic</Chip>}>
          <p className="muted small">모든 팀원의 저장소에 같은 훅과 스킬을 넣어요. 한 사람이 저장소에 한 번 넣으면 팀원이 그대로 받아요.</p>
          <CodeBlock code={PLUGIN.install} label="넣는 명령" />
          <h3 className="detail-h">훅 {PLUGIN.hooks.length}</h3>
          <ul className="plain-list">
            {PLUGIN.hooks.map(([name, text]) => (
              <li key={name}>
                <b>{name}</b>
                <span>{text}</span>
              </li>
            ))}
          </ul>
          <h3 className="detail-h">스킬 {PLUGIN.skills.length}</h3>
          <ul className="plain-list">
            {PLUGIN.skills.map(([name, text]) => (
              <li key={name}>
                <code>{name}</code>
                <span>{text}</span>
              </li>
            ))}
          </ul>
          <Undecided n={18}>팀원 컴퓨터에 플러그인이 깔렸는지는 서버가 몰라요. 화면에 보일지</Undecided>
        </Card>
      </div>
    </main>
  );
}

function SettingList({ project }: { project: ProjectDetail }) {
  const { api } = useService();
  const labels = labelsOf(project);
  const [valid, setValid] = useState<ItemRow[] | null>(null);
  const [review, setReview] = useState<ItemRow[]>([]);
  const [versions, setVersions] = useState<Map<number, SettingVersion>>(new Map());
  const [versionError, setVersionError] = useState('');
  const [choices, setChoices] = useState<SettingChoices | null>(null);
  const [choiceError, setChoiceError] = useState('');
  const [busy, setBusy] = useState<number | 'group' | null>(null);
  const [error, setError] = useState('');
  const [role, setRole] = useState('');
  const now = Date.now();
  // 늦게 온 답이 새 답을 덮어쓰지 않게 순번을 센다. load는 부를 때마다, 쓰임(choices)은 받거나 바꿀 때마다 올린다.
  const loadRound = useRef(0);
  const choiceRound = useRef(0);

  async function load() {
    const round = ++loadRound.current;
    const stale = () => round !== loadRound.current;
    setError('');
    setVersionError('');
    setChoiceError('');
    try {
      const [a, b] = await Promise.all([
        api.items(project.key, { kind: SETTING_KIND, status: 'valid', limit: 100 }),
        api.items(project.key, { kind: SETTING_KIND, status: 'review', limit: 100 }),
      ]);
      if (stale()) return;
      setValid(a.items);
      setReview(b.items);
    } catch (problem) {
      if (!stale()) setError(messageOf(problem));
      return;
    }
    const ticket = ++choiceRound.current;
    await Promise.all([
      api.settingVersions(project.key).then(
        (page) => !stale() && setVersions(new Map(page.items.map((item) => [item.itemId, item]))),
        (problem) => !stale() && setVersionError(messageOf(problem)),
      ),
      api.settingChoices(project.key).then(
        (value) => !stale() && ticket === choiceRound.current && setChoices(value),
        (problem) => !stale() && ticket === choiceRound.current && setChoiceError(messageOf(problem)),
      ),
    ]);
  }

  useEffect(() => {
    void load();
    return () => {
      // 프로젝트가 바뀌거나 화면을 떠나면 앞 프로젝트의 늦은 답은 버린다.
      loadRound.current += 1;
      choiceRound.current += 1;
    };
  }, [api, project.key]);

  async function change(target: number | 'group', run: () => Promise<SettingChoices>) {
    const ticket = ++choiceRound.current;
    const latest = () => ticket === choiceRound.current;
    setBusy(target);
    setChoiceError('');
    try {
      const value = await run();
      if (latest()) setChoices(value);
      return true;
    } catch (problem) {
      if (latest()) setChoiceError(messageOf(problem));
      return false;
    } finally {
      if (latest()) setBusy(null);
    }
  }

  if (error) return <LoadError message={error} onRetry={() => void load()} />;
  if (!valid) return <Skeleton />;

  const forAll = new Set(project.roles.filter((r) => r.forAll).map((r) => r.key));
  const shown = valid.filter((x) => role === '' || x.roles.includes(role) || x.roles.some((r) => forAll.has(r)));
  const optionOf = new Map((choices?.options ?? []).map((o) => [o.itemId, o]));
  const settingUseOf = (x: ItemRow): SettingUse => {
    const option = optionOf.get(x.id);
    return option ? { mode: option.mode, groupId: option.groupId } : { mode: 'required', groupId: null };
  };
  const required = shown.filter((x) => settingUseOf(x).mode === 'required');
  const optional = shown.filter((x) => settingUseOf(x).mode === 'optional');
  const mine = new Set(choices?.mine ?? []);
  const canManage = choices?.canManage ?? false;
  const groups = choices?.groups ?? [];
  const sections = [
    ...groups.map((g) => ({ group: g as SettingGroup | null, items: optional.filter((x) => settingUseOf(x).groupId === g.id) })),
    { group: null, items: optional.filter((x) => settingUseOf(x).groupId === null) },
  ].filter((section) => section.items.length > 0);

  function card(x: ItemRow, extra: ReactNode) {
    const update = versions.get(x.id);
    return (
      <li key={x.id} className="sheet setting-card">
        <div className="setting-top">
          <Kind kind={SETTING_KIND}>{labels.kind(SETTING_KIND)}</Kind>
          <span className="row-meta">항목(#{x.id})</span>
        </div>
        <h3>{x.title}</h3>
        <p>{x.summary}</p>
        {update && (
          <p className="setting-update">
            새 버전 있음: {update.pinned} → {update.latest}
            {githubUrl(update.notesUrl) && (
              <a href={update.notesUrl!} target="_blank" rel="noreferrer">
                릴리스 노트
              </a>
            )}
          </p>
        )}
        {extra}
        <div className="setting-foot">
          <span className="chips">
            {x.roles.map((r) => (
              <Chip key={r}>{labels.role(r)}</Chip>
            ))}
          </span>
          <span className="row-meta">
            {x.approvedBy ? `${x.approvedBy} 승인` : ''} · {ago(now, x.updatedAt)}
          </span>
        </div>
        {canManage && (
          <details className="setting-manage">
            <summary>필수·선택 바꾸기</summary>
            <SettingUseField
              groups={groups}
              value={settingUseOf(x)}
              busy={busy === x.id}
              onChange={(use) => void change(x.id, () => api.setSettingUse(project.key, x.id, use))}
            />
          </details>
        )}
        <Link className="card-link" to={`${projectPath(project.key, 'items')}?q=${encodeURIComponent(x.title)}`}>
          팀 지식에서 이력 보기
        </Link>
      </li>
    );
  }

  function pickers(x: ItemRow) {
    if (!canManage) return null;
    const people = (choices?.picks ?? []).filter((p) => p.itemId === x.id).map((p) => p.person);
    return <p className="setting-pickers">{people.length ? `고른 사람: ${people.join(', ')}` : '아직 고른 사람이 없어요'}</p>;
  }

  return (
    <>
      {versionError && <ErrorText message={versionError} />}
      {choiceError && <ErrorText message={choiceError} />}
      {review.length > 0 && (
        <Callout tone="warn" className="between-line">
          <span>
            검토 중인 세팅 제안이 <b>{review.length}건</b> 있어요. 승인하기 전까지 에이전트는 받지 않아요.
          </span>
          <Link to={projectPath(project.key, 'review')}>승인에서 보기</Link>
        </Callout>
      )}
      <Tabs
        label="파트"
        value={role}
        onChange={setRole}
        options={[
          { value: '', label: `전부 ${valid.length}` },
          ...project.roles.filter((r) => r.active).map((r) => ({ value: r.key, label: `${r.label} ${valid.filter((x) => x.roles.includes(r.key)).length}` })),
        ]}
      />
      {role !== '' && (
        <p className="muted small">
          {labels.role(role)} 파트의 에이전트가 받는 세팅이에요. 모두에게 보이는 파트(
          {[...forAll].map(labels.role).join(', ') || '없음'})의 세팅도 같이 받아요.
        </p>
      )}
      {shown.length === 0 ? (
        <EmptyState
          title="이 파트의 세팅이 없어요"
          text="이 파트의 에이전트는 공통 세팅만 받아요. 세팅이 필요하면 에이전트가 제안하고 승인해요."
        />
      ) : !choices ? (
        <ul className="setting-grid">{shown.map((x) => card(x, null))}</ul>
      ) : (
        <>
          <section className="setting-section" aria-labelledby="required-title">
            <h2 id="required-title" className="section-title">
              필수 세팅 {required.length}
            </h2>
            <p className="muted small">받는 파트의 에이전트가 모두 써요.</p>
            {required.length === 0 ? (
              <p className="muted small">필수 세팅이 없어요.</p>
            ) : (
              <ul className="setting-grid">{required.map((x) => card(x, null))}</ul>
            )}
          </section>
          {(optional.length > 0 || canManage) && (
            <section className="setting-section" aria-labelledby="optional-title">
              <h2 id="optional-title" className="section-title">
                선택 세팅 {optional.length}
              </h2>
              <p className="muted small">팀원이 각자 골라 써요. 내가 켠 세팅만 내 에이전트가 받아요.</p>
              {canManage && (
                <NewGroup
                  busy={busy === 'group'}
                  onCreate={(label, pick) => change('group', () => api.createSettingGroup(project.key, label, pick))}
                />
              )}
              {sections.map(({ group, items }) => (
                <section key={group?.id ?? 'none'} className="setting-group" aria-label={group ? `묶음 ${group.label}` : '묶음 없음'}>
                  <div className="setting-group-head">
                    <h3>{group ? group.label : '묶음 없음'}</h3>
                    {group && <Chip>{PICK_LABEL[group.pick]}</Chip>}
                    {group && canManage && (
                      <Switch
                        label="하나만 고르게 하기"
                        checked={group.pick === 'one'}
                        busy={busy === 'group'}
                        onChange={(one) =>
                          void change('group', () => api.updateSettingGroup(project.key, group.id, group.label, one ? 'one' : 'many'))
                        }
                      />
                    )}
                  </div>
                  {group?.pick === 'one' && <p className="muted small">하나만 쓸 수 있어요. 다른 것을 켜면 앞에 켠 것은 꺼져요.</p>}
                  <ul className="setting-grid">
                    {items.map((x) =>
                      card(
                        x,
                        <>
                          <Switch
                            label="내가 쓰기"
                            checked={mine.has(x.id)}
                            busy={busy === x.id}
                            onChange={(picked) => void change(x.id, () => api.pickSetting(project.key, x.id, picked))}
                          />
                          {pickers(x)}
                        </>,
                      ),
                    )}
                  </ul>
                </section>
              ))}
            </section>
          )}
        </>
      )}
    </>
  );
}

/**
 * 서버가 준 주소는 https://github.com/ 아래일 때만 링크로 쓴다.
 * 릴리스 노트 주소는 서버가 GitHub에서 받아 넘기는 값이라, 다른 주소나 javascript: 같은 값은 링크로 만들지 않는다.
 */
export function githubUrl(value: string | null | undefined): boolean {
  if (!value) return false;
  try {
    const url = new URL(value);
    return url.protocol === 'https:' && url.host === 'github.com' && url.username === '' && url.password === '';
  } catch {
    return false;
  }
}

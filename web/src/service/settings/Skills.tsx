import { useEffect, useState } from 'react';
import { ago } from '../../common/format';
import { labelsOf, Skeleton } from '../../common/labels';
import { messageOf, type ItemRow, type ProjectDetail, type SettingVersion } from '../data/api';
import { useService } from '../data/context';
import { Card } from '../parts/Card';
import { Chip, Kind } from '../parts/Chips';
import { CodeBlock } from '../parts/Copy';
import { Callout, EmptyState, ErrorText, LoadError } from '../parts/Feedback';
import { PageTitle, useDocumentTitle } from '../parts/Page';
import { Tabs } from '../parts/Tabs';
import { Undecided } from '../parts/Undecided';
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
  ],
} as const;

export function Skills({ project }: { project: ProjectDetail }) {
  useDocumentTitle(`세팅·스킬 · ${project.label}`);
  return (
    <main className="page skills">
      <PageTitle sub="에이전트가 일을 시작할 때 받는 세팅이에요. 사람이 승인한 것만 받아요.">세팅·스킬</PageTitle>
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
  const [error, setError] = useState('');
  const [role, setRole] = useState('');
  const now = Date.now();

  async function load() {
    setError('');
    setVersionError('');
    try {
      const [a, b] = await Promise.all([
        api.items(project.key, { kind: SETTING_KIND, status: 'valid', limit: 100 }),
        api.items(project.key, { kind: SETTING_KIND, status: 'review', limit: 100 }),
      ]);
      setValid(a.items);
      setReview(b.items);
    } catch (problem) {
      setError(messageOf(problem));
      return;
    }
    try {
      const page = await api.settingVersions(project.key);
      setVersions(new Map(page.items.map((item) => [item.itemId, item])));
    } catch (problem) {
      setVersionError(messageOf(problem));
    }
  }

  useEffect(() => {
    void load();
  }, [api, project.key]);

  if (error) return <LoadError message={error} onRetry={() => void load()} />;
  if (!valid) return <Skeleton />;

  const forAll = new Set(project.roles.filter((r) => r.forAll).map((r) => r.key));
  const shown = valid.filter((x) => role === '' || x.roles.includes(role) || x.roles.some((r) => forAll.has(r)));

  return (
    <>
      {versionError && <ErrorText message={versionError} />}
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
      ) : (
        <ul className="setting-grid">
          {shown.map((x) => {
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
                    {update.notesUrl && (
                      <a href={update.notesUrl} target="_blank" rel="noreferrer">
                        릴리스 노트
                      </a>
                    )}
                  </p>
                )}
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
                <Link className="card-link" to={`${projectPath(project.key, 'items')}?q=${encodeURIComponent(x.title)}`}>
                  팀 지식에서 이력 보기
                </Link>
              </li>
            );
          })}
        </ul>
      )}
    </>
  );
}

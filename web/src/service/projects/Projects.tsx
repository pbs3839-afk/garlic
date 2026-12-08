import { useState } from 'react';
import { messageOf, type ProjectSummary } from '../data/api';
import { useService } from '../data/context';
import { TopBar } from '../app/layout/TopBar';
import { RoleChip } from '../parts/Chips';
import { Callout, ErrorText } from '../parts/Feedback';
import { Icon } from '../parts/Icon';
import { PageHead, useDocumentTitle } from '../parts/Page';
import { Link, navigate, projectPath } from '../app/router';

interface Group {
  id: string;
  title: string;
  tag: string;
  list: ProjectSummary[];
  canAdd: boolean;
}

export function Projects({ closed }: { closed: string | null }) {
  const { account, api, refreshAccount } = useService();
  const [reopening, setReopening] = useState<string | null>(null);
  const [error, setError] = useState('');
  useDocumentTitle('프로젝트 고르기');
  if (!account) return null;

  async function reopen(key: string) {
    setReopening(key);
    setError('');
    try {
      await api.reopenProject(key);
      await refreshAccount();
      navigate(projectPath(key));
    } catch (problem) {
      setError(messageOf(problem));
      setReopening(null);
    }
  }
  const closedList = account.projects.filter((p) => p.closed);
  const open = account.projects.filter((p) => !p.closed);

  const groups: Group[] = account.spaces.map((space, index) => ({
    id: space.id,
    title: space.name,
    tag: space.kind === 'team' ? '팀' : '개인',
    list: open.filter((p) => p.spaceId === space.id),
    canAdd: index === 0,
  }));
  const outside = open.filter((p) => !account.spaces.some((s) => s.id === p.spaceId));
  if (outside.length > 0) groups.push({ id: 'outside', title: '공간 밖의 프로젝트', tag: '서버 명령으로 만듦', list: outside, canAdd: false });

  return (
    <>
      <TopBar />
      <main className="page solo picker">
        <PageHead title="프로젝트 고르기" sub={`${account.me.name}님이 들어가 있는 프로젝트 ${open.length}개`}>
          <Link className="button primary large" to="/new">
            <Icon name="plus" size={18} />새 프로젝트
          </Link>
        </PageHead>
        {closed && (
          <Callout tone="ok" role="status">
            프로젝트({closed})를 닫았어요. 30일 안에는 아래 닫은 프로젝트에서 되살릴 수 있어요.
          </Callout>
        )}
        {groups
              .filter((group) => group.list.length > 0 || group.canAdd)
              .map((group) => (
                <section key={group.id} className="space-block" aria-labelledby={`space-${group.id}`}>
                  <h2 id={`space-${group.id}`}>
                    {group.title} <span className="tag">{group.tag}</span>
                  </h2>
                  <ul className="project-grid">
                    {group.list.map((p) => (
                      <li key={p.key}>
                        <Link to={projectPath(p.key)} className="project-card">
                          <span className="project-initial" aria-hidden="true">
                            {p.label.slice(0, 1)}
                          </span>
                          <span className="project-name">{p.label}</span>
                          <code className="project-key">/p/{p.key}</code>
                          <span className="project-foot">
                            <RoleChip role={p.myRole} />
                            {(p.waiting ?? 0) > 0 && <span className="waiting-chip">검토 대기 {p.waiting}건</span>}
                            <span className="project-go">
                              들어가기 <Icon name="arrow" size={16} />
                            </span>
                          </span>
                        </Link>
                      </li>
                    ))}
                    {group.canAdd && (
                      <li>
                        <Link to={`/new?space=${encodeURIComponent(group.id)}`} className="project-card new">
                          <span className="project-initial" aria-hidden="true">
                            <Icon name="plus" />
                          </span>
                          <span className="project-name">새 프로젝트</span>
                          <span className="project-help">이름과 키만 정하면 바로 만들어져요</span>
                        </Link>
                      </li>
                    )}
                  </ul>
                </section>
              ))}
        {closedList.length > 0 && (
          <details className="closed-list">
            <summary>닫은 프로젝트 {closedList.length}</summary>
            <p className="muted">닫은 지 30일 안에는 되살릴 수 있어요. 30일이 지나면 서버를 맡은 사람이 지워요.</p>
            <ul className="list">
              {closedList.map((p) => (
                <li key={p.key} className="list-plain">
                  <span className="list-title">{p.label}</span> <code>{p.key}</code>
                  <button
                    type="button"
                    aria-label={`되살리기: ${p.label}`}
                    disabled={reopening !== null}
                    onClick={() => void reopen(p.key)}
                  >
                    {reopening === p.key ? '되살리는 중이에요' : '되살리기'}
                  </button>
                </li>
              ))}
            </ul>
            <ErrorText message={error} />
          </details>
        )}
      </main>
    </>
  );
}

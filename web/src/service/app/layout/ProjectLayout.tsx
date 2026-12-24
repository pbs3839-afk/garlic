import { Fragment, useState, type ReactNode } from 'react';
import { Skeleton } from '../../../common/labels';
import type { ProjectDetail } from '../../data/api';
import { useOnProjectChanged } from '../../data/changes';
import { useService } from '../../data/context';
import { useLoad } from '../../data/useLoad';
import { Logo, Mark } from '../../parts/Brand';
import { LoadError } from '../../parts/Feedback';
import { Icon, type IconName } from '../../parts/Icon';
import { PageTitle } from '../../parts/Page';
import { SearchBox } from '../../parts/SearchBox';
import { Link, navigate, PATH, projectPath, type ProjectTab } from '../router';
import { AccountMenu } from './AccountMenu';
import { Menu } from './Menu';
import { ProjectSwitcher } from './ProjectSwitcher';

interface NavItem {
  tab: ProjectTab;
  label: string;
  icon: IconName;
  group: 'work' | 'setup';
}

// 화면 이름은 처음 보는 사람이 알 말로 쓴다. 서버의 이름(items, connect)은 주소에만 남는다.
const NAV: NavItem[] = [
  { tab: 'home', label: '홈', icon: 'home', group: 'work' },
  { tab: 'tasks', label: '할 일', icon: 'check', group: 'work' },
  { tab: 'review', label: '승인', icon: 'review', group: 'work' },
  { tab: 'items', label: '팀 지식', icon: 'book', group: 'work' },
  { tab: 'logs', label: '작업 기록', icon: 'activity', group: 'work' },
  { tab: 'skills', label: '세팅·스킬', icon: 'layers', group: 'setup' },
  { tab: 'connect', label: '에이전트', icon: 'plug', group: 'setup' },
  { tab: 'team', label: '팀원', icon: 'users', group: 'setup' },
  { tab: 'settings', label: '설정', icon: 'gear', group: 'setup' },
];

/** 좁은 화면의 아래 메뉴에 바로 두는 것. 나머지는 "더 보기"에 넣는다. */
const TABBAR: ProjectTab[] = ['home', 'review', 'items', 'logs'];

/** 승인 메뉴 옆의 숫자. 0이면 그리지 않는다. */
function WaitingCount({ n }: { n: number }) {
  if (n <= 0) return null;
  return (
    <span className="count-badge">
      {n}
      <span className="sr-only">건이 검토를 기다려요</span>
    </span>
  );
}

/** 맨 위의 찾기 칸. 팀 지식에서 찾는다. */
function TopSearch({ projectKey }: { projectKey: string }) {
  const [q, setQ] = useState('');
  return (
    <SearchBox
      id="top-search"
      label="팀 지식에서 찾기"
      placeholder="팀 지식에서 찾기. 예: 목록 API"
      value={q}
      onChange={setQ}
      onSearch={() => navigate(projectPath(projectKey, 'items') + (q.trim() ? `?q=${encodeURIComponent(q.trim())}` : ''))}
    />
  );
}

interface ProjectLayoutProps {
  projectKey: string;
  tab: ProjectTab;
  /** 프로젝트를 받은 뒤의 화면. refresh는 설정을 저장한 뒤 프로젝트를 다시 받을 때 부른다. */
  children: (project: ProjectDetail, refresh: () => void) => ReactNode;
}

/** 프로젝트 안의 틀. 넓으면 왼쪽에 남색 메뉴, 좁으면 위에 프로젝트 이름과 아래에 고정 메뉴. */
export function ProjectLayout({ projectKey, tab, children }: ProjectLayoutProps) {
  const { api } = useService();
  const project = useLoad(() => api.project(projectKey), [api, projectKey]);
  // 승인 메뉴의 숫자. 화면을 옮길 때마다, 그리고 승인이나 반려를 했다고 알려 오면 다시 받는다.
  const overview = useLoad(() => api.overview(projectKey), [api, projectKey, tab]);
  const waiting = overview.data?.waiting.count ?? 0;
  useOnProjectChanged(overview.reload);

  // 다른 프로젝트로 옮기면 useLoad가 새 답을 받을 때까지 앞 프로젝트의 값을 쥐고 있다.
  // 그 값으로 새 프로젝트의 화면을 그리거나 새 프로젝트의 404를 가리지 않게, 키가 같은 값만 쓴다.
  const current = project.data?.key === projectKey ? project.data : undefined;

  // 서버는 닫은 프로젝트를 404로 답한다(ProjectService.detail은 closed를 늘 false로 준다). 닫힌 화면은 따로 두지 않는다.
  let body: ReactNode;
  if (current) {
    // 화면마다 쥔 값(발급한 토큰, 초대 링크, 고른 제안)이 다른 프로젝트로 넘어가지 않게 키마다 새로 그린다.
    body = <Fragment key={projectKey}>{children(current, project.reload)}</Fragment>;
  } else if (project.error && !project.loading) {
    body = (
      <main className="page">
        <PageTitle>{project.status === 404 ? '프로젝트를 찾지 못했어요' : '프로젝트를 불러오지 못했어요'}</PageTitle>
        <LoadError message={project.error} onRetry={project.status === 404 ? undefined : project.reload} />
        <p>
          <Link to={PATH.PROJECTS}>내 프로젝트 목록으로</Link>
        </p>
      </main>
    );
  } else {
    body = (
      <main className="page">
        <Skeleton label="프로젝트를 불러오는 중이에요" />
      </main>
    );
  }

  const moreOn = !TABBAR.includes(tab);

  return (
    <div className="app">
      <a className="skip-link" href="#main">
        본문으로 건너뛰기
      </a>
      <aside className="side">
        <Link className="side-logo" to={PATH.PROJECTS} aria-label="Garlic 내 프로젝트로">
          <Logo tone="light" height={32} />
        </Link>
        <ProjectSwitcher current={projectKey} />
        <nav aria-label="프로젝트 메뉴" className="side-nav">
          {(['work', 'setup'] as const).map((group) => (
            <ul key={group}>
              {group === 'setup' && (
                <li className="side-group" aria-hidden="true">
                  설정과 사람
                </li>
              )}
              {NAV.filter((x) => x.group === group).map((x) => (
                <li key={x.tab}>
                  <Link to={projectPath(projectKey, x.tab)} aria-current={tab === x.tab ? 'page' : undefined}>
                    <Icon name={x.icon} />
                    <span className="side-label">{x.label}</span>
                    {x.tab === 'review' && <WaitingCount n={waiting} />}
                  </Link>
                </li>
              ))}
            </ul>
          ))}
        </nav>
        <div className="side-foot">
          <AccountMenu place="side" />
        </div>
      </aside>

      <div className="app-main">
        <header className="app-top">
          <span className="narrow-only">
            <Link className="home-link" to={PATH.PROJECTS} aria-label="Garlic 내 프로젝트로">
              <Mark size={32} />
            </Link>
          </span>
          <span className="narrow-only grow-shrink">
            <ProjectSwitcher current={projectKey} />
          </span>
          <TopSearch projectKey={projectKey} />
          <span className="narrow-only">
            <AccountMenu />
          </span>
        </header>
        <div className="app-body" id="main" tabIndex={-1}>
          {body}
        </div>
      </div>

      <nav className="tabbar" aria-label="아래 메뉴">
        {NAV.filter((x) => TABBAR.includes(x.tab)).map((x) => (
          <Link key={x.tab} to={projectPath(projectKey, x.tab)} aria-current={tab === x.tab ? 'page' : undefined}>
            <span className="tab-icon">
              <Icon name={x.icon} size={22} />
              {x.tab === 'review' && <WaitingCount n={waiting} />}
            </span>
            <span>{x.label}</span>
          </Link>
        ))}
        <Menu
          className={`tab-more up ${moreOn ? 'on' : ''}`}
          label={
            <>
              <span className="tab-icon">
                <Icon name="more" size={22} />
              </span>
              <span>더 보기</span>
            </>
          }
        >
          {(close) => (
            <ul>
              {NAV.filter((x) => !TABBAR.includes(x.tab)).map((x) => (
                <li key={x.tab}>
                  <Link to={projectPath(projectKey, x.tab)} onClick={close} aria-current={tab === x.tab ? 'page' : undefined}>
                    <span className="row-icon">
                      <Icon name={x.icon} size={18} />
                      {x.label}
                    </span>
                  </Link>
                </li>
              ))}
            </ul>
          )}
        </Menu>
      </nav>
    </div>
  );
}

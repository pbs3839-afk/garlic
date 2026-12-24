import { MotionConfig } from 'motion/react';
import { useCallback, useEffect, useMemo, useState, type ReactNode } from 'react';
import { Skeleton } from '../../common/labels';
import { messageOf, type Account, type ServiceApi } from '../data/api';
import { useOnLoginRequired } from '../data/changes';
import { ServiceContext } from '../data/context';
import { ProjectLayout } from './layout/ProjectLayout';
import { TopBar } from './layout/TopBar';
import { LoadError } from '../parts/Feedback';
import { PageTitle } from '../parts/Page';
import { currentPath, landingFor, Link, navigate, PATH, type Route, useRoute, withNext } from './router';
import { Activity } from '../activity/Activity';
import { Choose } from '../projects/Choose';
import { Connect } from '../connect/Connect';
import { ConnectAgent } from '../connect/ConnectAgent';
import { Home } from '../home/Home';
import { Invite } from '../login/Invite';
import { Knowledge } from '../knowledge/Knowledge';
import { Landing } from '../login/Landing';
import { Login } from '../login/Login';
import { NewProject } from '../projects/NewProject';
import { Privacy } from '../privacy/Privacy';
import { Projects } from '../projects/Projects';
import { Review } from '../review/Review';
import { Settings } from '../settings/Settings';
import { Skills } from '../settings/Skills';
import { Tasks } from '../task/Tasks';
import { Team } from '../team/Team';

interface ServiceAppProps {
  api: ServiceApi;
  mockTools?: (notes: boolean, setNotes: (value: boolean) => void) => ReactNode;
}

function needsAccount(route: Route): boolean {
  return (
    route.name === 'new' || route.name === 'projects' || route.name === 'project' || route.name === 'invite' || route.name === 'connectAgent'
  );
}

function opensBeforeAccount(route: Route): boolean {
  return route.name === 'landing' || route.name === 'privacy';
}

export function ServiceApp({ api, mockTools }: ServiceAppProps) {
  const [account, setAccount] = useState<Account | null | undefined>(undefined);
  const [accountError, setAccountError] = useState('');
  const [notes, setNotes] = useState(mockTools !== undefined);
  const route = useRoute();

  const refreshAccount = useCallback(async () => {
    const value = await api.account();
    setAccount(value);
    return value;
  }, [api]);

  const loadAccount = useCallback(() => {
    setAccountError('');
    refreshAccount().catch((problem: unknown) => setAccountError(messageOf(problem)));
  }, [refreshAccount]);

  useEffect(loadAccount, [loadAccount]);

  useOnLoginRequired(useCallback(() => setAccount(null), []));

  useEffect(() => {
    if (account === null && needsAccount(route)) navigate(withNext(PATH.LOGIN, currentPath()), { replace: true });
    if (account && (route.name === 'login' || route.name === 'start')) navigate(landingFor(account, route.next), { replace: true });
  }, [account, route]);

  const context = useMemo(() => ({ api, account, refreshAccount, setAccount, notes }), [api, account, refreshAccount, notes]);

  let body: ReactNode;
  if (opensBeforeAccount(route)) {
    body = <Page route={route} />;
  } else if (account === undefined) {
    body = (
      <main className="narrow">
        {accountError ? (
          <>
            <PageTitle>Garlic에 닿지 못했어요</PageTitle>
            <LoadError message={accountError} onRetry={loadAccount} />
          </>
        ) : (
          <Skeleton label="계정을 확인하는 중이에요" rows={2} />
        )}
      </main>
    );
  } else if (needsAccount(route) && account === null) {
    body = null;
  } else {
    body = <Page route={route} />;
  }

  return (
    <ServiceContext.Provider value={context}>
      <MotionConfig reducedMotion="user">
        {mockTools?.(notes, setNotes)}
        {body}
      </MotionConfig>
    </ServiceContext.Provider>
  );
}

function Page({ route }: { route: Route }) {
  switch (route.name) {
    case 'landing':
      return <Landing />;
    case 'login':
      return <Login next={route.next} refused={route.refused} />;
    case 'start':
      return <Choose next={route.next} />;
    case 'new':
      return <NewProject space={route.space} />;
    case 'projects':
      return <Projects closed={route.closed} />;
    case 'invite':
      return <Invite />;
    case 'connectAgent':
      return <ConnectAgent request={route.request} />;
    case 'privacy':
      return <Privacy />;
    case 'project':
      return (
        <ProjectLayout projectKey={route.key} tab={route.tab}>
          {(project, refresh) => {
            switch (route.tab) {
              case 'home':
                return <Home project={project} />;
              case 'tasks':
                return <Tasks project={project} />;
              case 'review':
                return <Review project={project} />;
              case 'items':
                return <Knowledge project={project} />;
              case 'logs':
                return <Activity project={project} />;
              case 'skills':
                return <Skills project={project} />;
              case 'connect':
                return <Connect project={project} />;
              case 'team':
                return <Team project={project} onChanged={refresh} />;
              case 'settings':
                return <Settings project={project} onSaved={refresh} />;
            }
          }}
        </ProjectLayout>
      );
    default:
      return (
        <>
          <TopBar />
          <main className="narrow">
            <PageTitle>없는 주소예요</PageTitle>
            <p>
              주소를 확인해 주세요. <Link to={PATH.LANDING}>처음으로</Link>
            </p>
          </main>
        </>
      );
  }
}

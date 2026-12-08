import { ago } from '../../common/format';
import { Skeleton } from '../../common/labels';
import { unusedForAWeek } from './agentTokens';
import { personKey, ROLE_LABEL, type Person } from '../data/api';
import type { Loaded } from '../data/useLoad';
import { Card } from '../parts/Card';
import { Avatar, Status } from '../parts/Chips';
import { LoadError } from '../parts/Feedback';
import { Link, projectPath } from '../app/router';

/**
 * 팀원마다 에이전트 토큰과 마지막으로 쓴 때. 오래 안 쓴 토큰을 찾아 폐기하는 데 쓴다.
 * people은 에이전트 화면(Connect)이 받은 것을 같이 쓴다. 토큰을 발급하면 거기서 다시 받는다.
 */
export function ConnectTeamAgents({ projectKey, people }: { projectKey: string; people: Loaded<Person[]> }) {
  const now = Date.now();
  return (
    <Card
      as="aside"
      className="team-agents"
      headingId="team-agents-title"
      title="팀의 에이전트"
      aside={
        <Link className="card-link" to={projectPath(projectKey, 'team')}>
          팀원 화면
        </Link>
      }
    >
      {people.loading && !people.data && <Skeleton rows={3} />}
      {people.error && <LoadError message={people.error} onRetry={people.reload} />}
      {people.data && (
        <ul className="agent-people">
          {people.data
            .filter((p) => p.status === 'active')
            .map((person) => (
              <li key={personKey(person)}>
                <div className="agent-person">
                  <Avatar name={person.name} small />
                  <b>{person.name}</b>
                  <span className="row-meta">{ROLE_LABEL[person.role]}</span>
                </div>
                {person.tokens.length === 0 ? (
                  <p className="empty-line">붙인 에이전트가 없어요</p>
                ) : (
                  <ul className="agent-tokens">
                    {person.tokens.map((t) => {
                      const live = t.lastUsedAt !== null && !unusedForAWeek(now, t.lastUsedAt);
                      return (
                        <li key={t.id}>
                          <span className="agent-token-name">{t.label}</span>
                          <Status on={live}>{t.lastUsedAt === null ? '아직 안 씀' : `${ago(now, t.lastUsedAt)} 씀`}</Status>
                        </li>
                      );
                    })}
                  </ul>
                )}
              </li>
            ))}
        </ul>
      )}
      <p className="card-note">마지막으로 쓴 때는 서버가 토큰마다 1분에 한 번 적어요.</p>
    </Card>
  );
}

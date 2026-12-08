import { useCallback, useState } from 'react';
import { clock, dayKey, dayLabel, toolAndRole } from '../../common/format';
import { labelsOf, Skeleton } from '../../common/labels';
import { usePaged } from '../../common/usePaged';
import type { LogRow, ProjectDetail } from '../data/api';
import { useService } from '../data/context';
import { Avatar, Chip } from '../parts/Chips';
import { EmptyState, LoadError } from '../parts/Feedback';
import { Icon } from '../parts/Icon';
import { More } from '../parts/More';
import { PageTitle, useDocumentTitle } from '../parts/Page';
import { SearchBox } from '../parts/SearchBox';
import { Tabs } from '../parts/Tabs';

const PAGE = 20;

function byDay(rows: LogRow[]) {
  const days: { key: string; at: number; rows: LogRow[] }[] = [];
  for (const row of rows) {
    const key = dayKey(row.createdAt);
    const last = days[days.length - 1];
    if (last && last.key === key) last.rows.push(row);
    else days.push({ key, at: row.createdAt, rows: [row] });
  }
  return days;
}

export function Activity({ project }: { project: ProjectDetail }) {
  useDocumentTitle(`작업 기록 · ${project.label}`);
  const { api } = useService();
  const labels = labelsOf(project);
  const [role, setRole] = useState('');
  const [typed, setTyped] = useState('');
  const [q, setQ] = useState('');
  const load = useCallback(
    (offset: number) => api.logs(project.key, { role: role || undefined, q: q || undefined, offset, limit: PAGE }),
    [api, project.key, role, q],
  );
  const list = usePaged<LogRow>(load);
  const now = Date.now();
  const rows = list.items ?? [];

  return (
    <main className="page activity">
      <PageTitle sub="에이전트가 일을 마치고 남긴 기록이에요. 넘겨받은 일은 파트를 고르면 같이 보여요.">작업 기록</PageTitle>

      <div className="activity-tools">
        <Tabs
          label="파트"
          value={role}
          onChange={setRole}
          options={[{ value: '', label: '전부' }, ...project.roles.filter((r) => r.active).map((r) => ({ value: r.key, label: r.label }))]}
        />
        <SearchBox
          id="logs-q"
          label="기록에서 찾기"
          placeholder="사람, 브랜치, 바꾼 것에서 찾기"
          value={typed}
          onChange={setTyped}
          onSearch={() => setQ(typed.trim())}
        />
      </div>

      {list.error && <LoadError message={list.error} onRetry={list.reload} />}
      {!list.items ? (
        <Skeleton />
      ) : rows.length === 0 ? (
        <EmptyState title="맞는 기록이 없어요" text='파트를 "전부"로 바꾸거나 찾는 말을 줄여 보세요.' />
      ) : (
        <div className="days">
          {byDay(rows).map((day) => (
            <section key={day.key} aria-label={dayLabel(now, day.at)}>
              <h2 className="day-title">{dayLabel(now, day.at)}</h2>
              <ol className="log-list">
                {day.rows.map((row) => {
                  const handedToMe = role !== '' && row.nextRole === role && row.agentRole !== role;
                  return (
                    <li key={row.id} className={`log-card sheet${handedToMe ? ' handed' : ''}`}>
                      <Avatar name={row.author} small />
                      <article aria-label={row.summary}>
                        <div className="log-head">
                          <span>
                            <b>{row.author}</b>의 에이전트 · {toolAndRole(row.tool, labels.role(row.agentRole))}
                          </span>
                          <time className="row-meta">{clock(row.createdAt)}</time>
                        </div>
                        <h3 className="log-title">{row.summary}</h3>
                        <p className="log-changed">{row.changed}</p>
                        {row.nextRole && (
                          <div className="handoff">
                            <span className="handoff-to">
                              <Icon name="arrow" size={16} />
                              {labels.role(row.nextRole)}에게 넘김
                            </span>
                            {row.handoffNote && <p>{row.handoffNote}</p>}
                          </div>
                        )}
                        {(row.branch || row.pr || row.items.length > 0) && (
                          <div className="log-tags">
                            {row.branch && <code>{row.branch}</code>}
                            {row.pr && <Chip>PR {row.pr}</Chip>}
                            {row.items.map((it) => (
                              <Chip key={it.id}>
                                근거: 항목(#{it.id}) {it.title}
                              </Chip>
                            ))}
                          </div>
                        )}
                      </article>
                    </li>
                  );
                })}
              </ol>
            </section>
          ))}
          <More list={list} />
        </div>
      )}
    </main>
  );
}

import { useEffect, useState } from 'react';
import type { PartPath, ProjectDetail } from '../data/api';

export interface PathsDraft {
  repos: string;
  partPaths: PartPath[];
}

export function draftOf(project: Pick<ProjectDetail, 'repos' | 'partPaths'>): PathsDraft {
  return { repos: project.repos.join('\n'), partPaths: project.partPaths.map((row) => ({ ...row })) };
}

export function pathsOf(draft: PathsDraft): { repos: string[]; partPaths: PartPath[] } {
  return {
    repos: draft.repos
      .split('\n')
      .map((line) => line.trim())
      .filter((line) => line !== ''),
    partPaths: draft.partPaths
      .map((row) => ({ path: row.path.trim(), role: row.role }))
      .filter((row) => row.path !== '' || row.role !== ''),
  };
}

export function pathsChanged(draft: PathsDraft, saved: Pick<ProjectDetail, 'repos' | 'partPaths'>) {
  const now = pathsOf(draft);
  return JSON.stringify(now.repos) !== JSON.stringify(saved.repos) || JSON.stringify(now.partPaths) !== JSON.stringify(saved.partPaths);
}

/** next에서 여기서 뺀 줄을 빼고 여기서 더한 줄을 뒤에 붙인다. */
function mergeRows<T>(mine: T[], before: T[], next: T[]): T[] {
  const has = (rows: T[], row: T) => rows.some((x) => JSON.stringify(x) === JSON.stringify(row));
  return [
    ...next.filter((row) => !has(before, row) || has(mine, row)),
    ...mine.filter((row) => !has(before, row) && !has(next, row)),
  ];
}

/** 서버에서 새로 받은 저장소와 경로(next) 위에 여기서 더하고 뺀 줄을 얹는다. 서버 값이 그대로면 적던 글을 건드리지 않는다. */
export function rebasePaths(draft: PathsDraft, before: ProjectDetail, next: ProjectDetail): PathsDraft {
  if (!pathsChanged(draftOf(before), next)) return draft;
  const mine = pathsOf(draft);
  return draftOf({
    repos: mergeRows(mine.repos, before.repos, next.repos),
    partPaths: mergeRows(mine.partPaths, before.partPaths, next.partPaths),
  });
}

export function SettingsPaths({
  project,
  draft,
  owner,
  onChange,
}: {
  project: ProjectDetail;
  draft: PathsDraft;
  owner: boolean;
  onChange: (draft: PathsDraft) => void;
}) {
  const [focusRow, setFocusRow] = useState<number | null>(null);
  useEffect(() => {
    if (focusRow === null) return;
    document.getElementById(`path-${focusRow}`)?.focus();
    setFocusRow(null);
  }, [focusRow]);

  const setRow = (index: number, row: PartPath) =>
    onChange({ ...draft, partPaths: draft.partPaths.map((old, i) => (i === index ? row : old)) });
  const choices = (current: string) => project.roles.filter((role) => role.active || role.key === current);

  return (
    <>
      <div className="settings-field">
        <label htmlFor="set-repos">이 프로젝트의 저장소</label>
        <textarea
          id="set-repos"
          rows={3}
          value={draft.repos}
          readOnly={!owner}
          placeholder="github.com/team/game"
          aria-describedby="set-repos-help"
          onChange={(event) => onChange({ ...draft, repos: event.target.value })}
        />
        <p className="settings-help" id="set-repos-help">
          한 줄에 하나씩, 10개까지 적어요. 에이전트가 역할 없이 brief를 부르면 이 목록을 보고 지금 일하는 저장소가 이 프로젝트인지 알아요.
        </p>
      </div>

      <div className="settings-field">
        <span className="settings-label" id="set-paths-label">
          저장소나 폴더 → 파트
        </span>
        <p className="settings-help">
          에이전트는 지금 고치는 경로와 가장 길게 겹치는 줄의 파트로 brief를 다시 불러요. 예: <code>web/</code> → 프론트엔드
        </p>
        {draft.partPaths.length === 0 ? (
          <p className="empty-line">아직 정한 경로가 없어요. 없으면 에이전트는 지침 파일을 보거나 사람에게 물어요.</p>
        ) : (
          <ul className="settings-paths" aria-labelledby="set-paths-label">
            {draft.partPaths.map((row, index) => (
              <li key={index} className="settings-path-row">
                <input
                  id={`path-${index}`}
                  type="text"
                  value={row.path}
                  maxLength={200}
                  readOnly={!owner}
                  aria-label={`${index + 1}번째 경로`}
                  placeholder="web/"
                  onChange={(event) => setRow(index, { ...row, path: event.target.value })}
                />
                <span aria-hidden="true">→</span>
                <select
                  value={row.role}
                  disabled={!owner}
                  aria-label={`${index + 1}번째 경로의 파트`}
                  onChange={(event) => setRow(index, { ...row, role: event.target.value })}
                >
                  <option value="">파트 고르기</option>
                  {choices(row.role).map((role) => (
                    <option key={role.key} value={role.key}>
                      {role.label} ({role.key})
                    </option>
                  ))}
                </select>
                {owner && (
                  <button
                    type="button"
                    className="ghost-button"
                    aria-label={`${index + 1}번째 경로 빼기`}
                    onClick={() => onChange({ ...draft, partPaths: draft.partPaths.filter((_, i) => i !== index) })}
                  >
                    빼기
                  </button>
                )}
              </li>
            ))}
          </ul>
        )}
        {owner && draft.partPaths.length < 50 && (
          <div>
            <button
              type="button"
              className="ghost-button"
              onClick={() => {
                onChange({ ...draft, partPaths: [...draft.partPaths, { path: '', role: '' }] });
                setFocusRow(draft.partPaths.length);
              }}
            >
              경로 더하기
            </button>
          </div>
        )}
      </div>
    </>
  );
}

import { useEffect, useRef, useState, type FormEvent } from 'react';
import { dateTime } from '../../common/format';
import { Skeleton } from '../../common/labels';
import { ApiError, messageOf, type KindDef, type ProjectDetail, type ProjectEdit, type RoleDef } from '../data/api';
import { useService } from '../data/context';
import { useLoad } from '../data/useLoad';
import { Card } from '../parts/Card';
import { CopyButton } from '../parts/Copy';
import { Callout, ErrorText, LoadError, Notice } from '../parts/Feedback';
import { Feed } from '../parts/History';
import { PageTitle, useDocumentTitle } from '../parts/Page';
import { Tabs } from '../parts/Tabs';
import { Undecided } from '../parts/Undecided';
import { closedProjectsPath, mcpAddress, navigate } from '../app/router';
import { SettingsClose } from './SettingsClose';
import { draftOf, pathsChanged, pathsOf, rebasePaths, SettingsPaths, type PathsDraft } from './SettingsPaths';
import { keysOf, rebaseRows, SettingsTable } from './SettingsTable';
import { SettingsWebhook } from './SettingsWebhook';

type Box = 'general' | 'roles' | 'kinds' | 'paths' | 'danger';
type SaveBox = Exclude<Box, 'danger'>;

const MENU: { value: Box; label: string }[] = [
  { value: 'general', label: '일반' },
  { value: 'roles', label: '파트' },
  { value: 'kinds', label: '분류' },
  { value: 'paths', label: '저장소' },
  { value: 'danger', label: '프로젝트 닫기' },
];

function namesChanged(rows: { key: string; label: string }[], saved: { key: string; label: string }[]) {
  return rows.length !== saved.length || rows.some((row) => saved.find((x) => x.key === row.key)?.label !== row.label);
}

interface Outcome {
  box: SaveBox;
  text: string;
}

export function Settings({ project, onSaved }: { project: ProjectDetail; onSaved: () => void }) {
  const { api, account, refreshAccount } = useService();
  const owner = project.myRole === 'owner';
  const [box, setBox] = useState<Box>('general');
  const [saved, setSaved] = useState(project);
  const [label, setLabel] = useState(project.label);
  const [roles, setRoles] = useState<RoleDef[]>(project.roles);
  const [kinds, setKinds] = useState<KindDef[]>(project.kinds);
  const [paths, setPaths] = useState<PathsDraft>(() => draftOf(project));
  const [saving, setSaving] = useState<SaveBox | null>(null);
  const [savingFlag, setSavingFlag] = useState<string | null>(null);
  const [failed, setFailed] = useState<Outcome | null>(null);
  const [done, setDone] = useState<Outcome | null>(null);
  const [closing, setClosing] = useState(false);
  const [saves, setSaves] = useState(0);
  useDocumentTitle(`설정 · ${project.label}`);

  // 고치던 칸이 바탕으로 삼은 서버 값. 새로 받은 값과 견줘 무엇을 여기서 고쳤는지 안다.
  const base = useRef(project);

  /** 서버에서 새로 받은 값으로 바꾸고, 여기서 고치던 것만 그 위에 얹는다. */
  function adopt(next: ProjectDetail) {
    const before = base.current;
    // 저장하기 전에 부른 답이 늦게 왔으면 버린다.
    if (next.updatedAt < before.updatedAt) return;
    base.current = next;
    setSaved(next);
    setLabel((mine) => (mine.trim() === before.label ? next.label : mine));
    setRoles((mine) => rebaseRows(mine, before.roles, next.roles));
    setKinds((mine) => rebaseRows(mine, before.kinds, next.kinds));
    setPaths((mine) => rebasePaths(mine, before, next));
  }

  useEffect(() => adopt(project), [project]);

  const space = account?.spaces.find((s) => s.id === project.spaceId);
  const address = mcpAddress(project.key);
  const busy = saving !== null || savingFlag !== null;

  const dirty: Record<SaveBox, boolean> = {
    general: label.trim() !== saved.label,
    roles: namesChanged(roles, saved.roles),
    kinds: namesChanged(kinds, saved.kinds),
    paths: pathsChanged(paths, saved),
  };

  async function send(which: SaveBox, edit: ProjectEdit): Promise<boolean> {
    setFailed(null);
    setDone(null);
    try {
      const next = await api.saveProject(project.key, edit);
      adopt(next);
      if (which === 'paths') setPaths(draftOf(next));
      setSaves((n) => n + 1);
      setDone({ box: which, text: '저장했어요.' });
      onSaved();
      return true;
    } catch (problem) {
      setFailed({ box: which, text: messageOf(problem) });
      if (problem instanceof ApiError && problem.status === 409) {
        onSaved();
        setSaves((n) => n + 1);
      }
      return false;
    }
  }

  async function save(which: SaveBox) {
    if (!owner || !dirty[which] || busy) return;
    setSaving(which);
    await send(which, {
      label: which === 'general' ? label.trim() : saved.label,
      roles: which === 'roles' ? roles : saved.roles,
      kinds: which === 'kinds' ? kinds : saved.kinds,
      updatedAt: saved.updatedAt,
      ...(which === 'paths' ? pathsOf(paths) : {}),
    });
    setSaving(null);
  }

  async function flip(which: 'roles' | 'kinds', key: string, field: string, value: boolean) {
    const patch = <R extends { key: string }>(rows: R[], to: boolean): R[] =>
      rows.map((row) => (row.key === key ? { ...row, [field]: to } : row));
    const local = (to: boolean) => (which === 'roles' ? setRoles((rows) => patch(rows, to)) : setKinds((rows) => patch(rows, to)));
    local(value);
    if (!(which === 'roles' ? saved.roles : saved.kinds).some((row) => row.key === key)) return;
    setSavingFlag(`${key}/${field}`);
    const ok = await send(which, {
      label: saved.label,
      roles: which === 'roles' ? patch(saved.roles, value) : saved.roles,
      kinds: which === 'kinds' ? patch(saved.kinds, value) : saved.kinds,
      updatedAt: saved.updatedAt,
    });
    if (!ok) local(!value);
    setSavingFlag(null);
  }

  const outcome = (which: SaveBox) => (
    <>
      <ErrorText message={failed?.box === which ? failed.text : ''} />
      <Notice message={done?.box === which ? done.text : ''} />
    </>
  );

  const saveBar = (which: 'roles' | 'kinds', text: string) =>
    owner && (
      <div className="settings-save">
        <button type="button" className="primary" disabled={!dirty[which] || busy} onClick={() => void save(which)}>
          {saving === which ? '저장하는 중이에요' : text}
        </button>
        <span className="settings-help">켜고 끄는 것은 누르면 바로 저장돼요. 이름과 새 줄은 이 단추로 저장해요.</span>
      </div>
    );

  return (
    <main className="page settings-page">
      <PageTitle sub="프로젝트 이름, 에이전트가 쓰는 파트와 분류, 저장소를 정해요.">설정</PageTitle>
      {!owner && <Callout tone="warn">설정은 주인만 바꿔요. 여기서는 읽기만 할 수 있어요.</Callout>}

      <div className="settings-layout">
        <Tabs label="설정 메뉴" className="settings-menu" vertical panelIdPrefix="settings" value={box} onChange={setBox} options={MENU} />

        <div className="settings-body">
          {box === 'general' && (
            <Card title="일반" role="tabpanel" id="settings-panel-general" aria-labelledby="settings-tab-general">
              <form
                className="settings-form"
                noValidate
                onSubmit={(event: FormEvent) => {
                  event.preventDefault();
                  void save('general');
                }}
              >
                <div className="settings-field">
                  <label htmlFor="set-label">프로젝트 이름</label>
                  <div className="settings-inline">
                    <input
                      id="set-label"
                      type="text"
                      value={label}
                      maxLength={200}
                      readOnly={!owner}
                      onChange={(event) => setLabel(event.target.value)}
                    />
                    {owner && (
                      <button type="submit" className="primary" disabled={!dirty.general || busy}>
                        {saving === 'general' ? '저장하는 중이에요' : '저장'}
                      </button>
                    )}
                  </div>
                </div>
                {outcome('general')}
              </form>

              <div className="settings-field">
                <span className="settings-label">프로젝트 키</span>
                <div className="settings-inline">
                  <code className="settings-value">{project.key}</code>
                  <CopyButton text={project.key} label="키 복사" />
                </div>
                <p className="settings-help">키는 에이전트 주소에 들어가서 바꿀 수 없어요.</p>
                <Undecided n={6}>키를 바꿀 수 있게 할지</Undecided>
              </div>

              <div className="settings-field">
                <span className="settings-label">에이전트 주소</span>
                <div className="settings-inline">
                  <code className="settings-value">{address}</code>
                  <CopyButton text={address} label="주소 복사" />
                </div>
              </div>

              <div className="settings-field">
                <span className="settings-label">공간</span>
                <span className="settings-value plain">{space ? space.name : '없음. 서버 명령으로 만든 프로젝트예요'}</span>
              </div>
            </Card>
          )}

          {box === 'roles' && (
            <Card title="파트" role="tabpanel" id="settings-panel-roles" aria-labelledby="settings-tab-roles">
              <p className="settings-help">
                파트는 항목을 받아 보는 쪽이에요. 지우지 않고 꺼요. 끄면 그 파트의 에이전트는 항목을 받지 않아요. 저장하지 않은 새 줄만 뺄 수 있어요.
              </p>
              <p className="settings-help">
                스킬 추천을 켜면 그 파트의 에이전트가 GitHub에서 이 프로젝트에 맞는 스킬을 찾아 추천해요. 추천은 승인 화면에 올라오고, 승인해야 세팅이 돼요. 검색어로는 저장소 언어와 파트 키 같은 기술 낱말만 GitHub로 보내요.
              </p>
              <SettingsTable<RoleDef>
                what="파트"
                idPrefix="roles"
                owner={owner}
                rows={roles}
                saved={keysOf(saved.roles)}
                flags={[
                  { field: 'forAll', head: '모두에게 보임' },
                  { field: 'active', head: '사용' },
                  { field: 'suggestSkills', head: '스킬 추천' },
                ]}
                savingFlag={savingFlag}
                onLabel={(key, name) => setRoles((rows) => rows.map((row) => (row.key === key ? { ...row, label: name } : row)))}
                onFlag={(key, field, value) => void flip('roles', key, field, value)}
                onRemove={(key) => setRoles((rows) => rows.filter((row) => row.key !== key))}
                onAdd={(key, name) => setRoles((rows) => [...rows, { key, label: name, forAll: false, active: true, suggestSkills: false }])}
              />
              {saveBar('roles', '파트 저장')}
              {outcome('roles')}
            </Card>
          )}

          {box === 'kinds' && (
            <Card title="분류" role="tabpanel" id="settings-panel-kinds" aria-labelledby="settings-tab-kinds">
              <p className="settings-help">
                분류는 항목을 결정, 규칙, 약속처럼 나누는 이름이에요. 지우지 않고 꺼요. 끄면 그 분류로는 새 항목을 올리지 못해요. 저장하지 않은 새 줄만 뺄 수 있어요.
              </p>
              <SettingsTable<KindDef>
                what="분류"
                idPrefix="kinds"
                owner={owner}
                rows={kinds}
                saved={keysOf(saved.kinds)}
                flags={[
                  { field: 'needsApproval', head: '사람 승인 필요' },
                  { field: 'needsReason', head: '이유 필요' },
                  { field: 'active', head: '사용' },
                ]}
                savingFlag={savingFlag}
                onLabel={(key, name) => setKinds((rows) => rows.map((row) => (row.key === key ? { ...row, label: name } : row)))}
                onFlag={(key, field, value) => void flip('kinds', key, field, value)}
                onRemove={(key) => setKinds((rows) => rows.filter((row) => row.key !== key))}
                onAdd={(key, name) => setKinds((rows) => [...rows, { key, label: name, needsApproval: true, needsReason: false, active: true }])}
              />
              {saveBar('kinds', '분류 저장')}
              {outcome('kinds')}
            </Card>
          )}

          {box === 'paths' && (
            <Card title="저장소" role="tabpanel" id="settings-panel-paths" aria-labelledby="settings-tab-paths">
              <SettingsPaths project={saved} draft={paths} owner={owner} onChange={setPaths} />
              {owner && (
                <div className="settings-save">
                  <button type="button" className="primary" disabled={!dirty.paths || busy} onClick={() => void save('paths')}>
                    {saving === 'paths' ? '저장하는 중이에요' : '저장소와 경로 저장'}
                  </button>
                </div>
              )}
              {outcome('paths')}
              {owner && <SettingsWebhook projectKey={project.key} onChanged={onSaved} />}
            </Card>
          )}

          {box === 'danger' && (
            <Card title="프로젝트 닫기" className="settings-danger" role="tabpanel" id="settings-panel-danger" aria-labelledby="settings-tab-danger">
              <Callout tone="danger">닫으면 팀원 화면과 에이전트에서 이 프로젝트가 바로 사라져요.</Callout>
              <ul className="settings-list">
                <li>에이전트 토큰과 에이전트 연결이 더 통하지 않아요.</li>
                <li>30일 안에는 주인이 프로젝트 고르기의 닫은 프로젝트에서 되살릴 수 있어요. 되살리면 팀원과 토큰도 그대로 돌아와요.</li>
                <li>30일이 지나면 서버를 맡은 사람이 항목, 이력, 할 일을 모두 지워요. 그때까지 프로젝트 키는 다시 쓸 수 없어요.</li>
              </ul>
              {owner ? (
                <button type="button" className="danger" onClick={() => setClosing(true)}>
                  프로젝트 닫기
                </button>
              ) : (
                <p className="settings-help">닫기는 주인만 해요.</p>
              )}
            </Card>
          )}
        </div>
      </div>

      <SettingsClose
        open={closing}
        projectKey={project.key}
        onCancel={() => setClosing(false)}
        onClosed={async () => {
          await api.closeProject(project.key, project.key);
          await refreshAccount();
          navigate(closedProjectsPath(project.key));
        }}
      />
      <SettingsHistory projectKey={project.key} version={saves} />
    </main>
  );
}

function SettingsHistory({ projectKey, version }: { projectKey: string; version: number }) {
  const { api } = useService();
  const history = useLoad(() => api.projectHistory(projectKey), [api, projectKey, version]);
  return (
    <Card className="settings-history" headingId="settings-history-title" title="바뀐 기록">
      {history.loading && !history.data && <Skeleton rows={2} />}
      {history.error && <LoadError message={history.error} onRetry={history.reload} />}
      {history.data && history.data.length === 0 && <p className="empty-line">아직 바뀐 것이 없어요. 이름, 파트, 분류, 저장소를 저장하면 여기에 남아요.</p>}
      {history.data && history.data.length > 0 && (
        <Feed small rows={history.data.map((h, index) => ({ key: index, title: h.what, meta: `${h.by} · ${dateTime(h.at)}` }))} />
      )}
    </Card>
  );
}

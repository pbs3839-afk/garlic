import { useEffect, useState, type FormEvent } from 'react';
import { Skeleton } from '../../common/labels';
import { useSettled } from '../../common/usePaged';
import { messageOf, PROJECT_KEY, type KeyCheck } from '../data/api';
import { useService } from '../data/context';
import { useLoad } from '../data/useLoad';
import { AuthLayout } from '../app/layout/AuthLayout';
import { ErrorText, LoadError } from '../parts/Feedback';
import { PageTitle, useDocumentTitle } from '../parts/Page';
import { useMissing } from '../parts/NotOnServer';
import { Notes, Undecided } from '../parts/Undecided';
import { Link, navigate, PATH, projectPath } from '../app/router';

export function keyFromName(name: string): string {
  return name
    .toLowerCase()
    .normalize('NFKD')
    .replace(/[^a-z0-9]+/g, '-')
    .replace(/^-+|-+$/g, '')
    .slice(0, 40)
    .replace(/-+$/, '');
}

export function NewProject({ space }: { space: string | null }) {
  const { api, account, refreshAccount } = useService();
  useDocumentTitle('프로젝트 만들기');
  const templates = useLoad(() => api.templates(), [api]);
  const copyMissing = useMissing('copyFrom');
  const spaces = account?.spaces ?? [];
  const [spaceId, setSpaceId] = useState(space && spaces.some((s) => s.id === space) ? space : spaces[0]?.id ?? '');
  const [label, setLabel] = useState('');
  const [key, setKey] = useState('');
  const [keyTouched, setKeyTouched] = useState(false);
  const [check, setCheck] = useState<KeyCheck | 'checking' | null>(null);
  const [copyFrom, setCopyFrom] = useState('');
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');

  const shownKey = keyTouched ? key : keyFromName(label);
  const origin = typeof window === 'undefined' ? '' : window.location.origin;

  const [settledKey] = useSettled(shownKey, 400);
  useEffect(() => {
    if (settledKey === '') {
      setCheck(null);
      return;
    }
    if (!PROJECT_KEY.test(settledKey)) {
      setCheck({ ok: false, message: '키에는 영어 소문자, 숫자, -, _만 써요. 첫 글자는 영어 소문자나 숫자이고 40자까지예요.' });
      return;
    }
    let live = true;
    setCheck('checking');
    api.checkKey(settledKey).then(
      (result) => live && setCheck(result),
      () => live && setCheck(null),
    );
    return () => {
      live = false;
    };
  }, [api, settledKey]);
  const shownCheck = shownKey !== '' && shownKey !== settledKey ? 'checking' : check;

  async function submit(event: FormEvent) {
    event.preventDefault();
    if (label.trim() === '') {
      setError('프로젝트 이름이 비어 있어요. 팀이 부르는 이름을 적어 주세요.');
      document.getElementById('project-label')?.focus();
      return;
    }
    if (shownKey === '') {
      setError('키가 비어 있어요. 한글 이름이면 주소에 들어갈 영어 키를 직접 적어 주세요.');
      document.getElementById('project-key')?.focus();
      return;
    }
    setBusy(true);
    setError('');
    try {
      const created = await api.createProject({ spaceId, label, key: shownKey, templateId: base?.id ?? '', copyFrom: copyFrom || null });
      await refreshAccount();
      navigate(projectPath(created.key));
    } catch (problem) {
      setError(messageOf(problem));
      setBusy(false);
    }
  }

  const base = templates.data?.[0];
  const hasProjects = (account?.projects.filter((p) => !p.closed).length ?? 0) > 0;

  return (
    <AuthLayout
      step={3}
      aside={
        <>
          <p className="auth-big">프로젝트 하나에 에이전트 여럿이 붙어요.</p>
          <p>만든 사람이 주인이 돼요. 팀원을 부르면 각자 자기 에이전트를 이 프로젝트에 붙여요.</p>
        </>
      }
    >
      <form className="auth-card" onSubmit={submit} noValidate>
        {hasProjects && (
          <Link to={PATH.PROJECTS} className="back-link">
            ← 프로젝트 고르기
          </Link>
        )}
        <PageTitle sub="이름과 키만 정해요. 나머지는 만든 뒤 설정에서 바꿔요.">새 프로젝트</PageTitle>

        {spaces.length > 1 && (
          <div className="field">
            <label htmlFor="project-space">공간</label>
            <select id="project-space" value={spaceId} onChange={(e) => setSpaceId(e.target.value)}>
              {spaces.map((s) => (
                <option key={s.id} value={s.id}>
                  {s.name}
                </option>
              ))}
            </select>
          </div>
        )}

        <div className="field">
          <label htmlFor="project-label">프로젝트 이름</label>
          <input
            id="project-label"
            type="text"
            value={label}
            maxLength={200}
            placeholder="예: 쇼핑몰 파이널 프로젝트"
            onChange={(e) => setLabel(e.target.value)}
          />
        </div>

        <div className="field">
          <label htmlFor="project-key">주소에 들어갈 키</label>
          <div className="key-input">
            <span className="key-prefix" aria-hidden="true">
              /p/
            </span>
            <input
              id="project-key"
              type="text"
              value={shownKey}
              maxLength={40}
              autoCapitalize="none"
              autoCorrect="off"
              spellCheck={false}
              placeholder="shop-final"
              aria-describedby="key-help key-check"
              onChange={(e) => {
                setKeyTouched(true);
                setKey(e.target.value.trim());
              }}
            />
          </div>
          <p className="help" id="key-help">
            에이전트가 이 주소로 들어와요: <code>{origin}/p/{shownKey || '키'}/mcp</code> · 만든 뒤에는 바꿀 수 없어요.
          </p>
          <p
            id="key-check"
            className={`key-check${shownCheck && shownCheck !== 'checking' ? (shownCheck.ok ? ' ok' : ' bad') : ''}`}
            aria-live="polite"
          >
            {shownCheck === 'checking' && '확인하는 중이에요'}
            {shownCheck && shownCheck !== 'checking' && (shownCheck.ok ? '쓸 수 있는 키예요.' : shownCheck.message)}
          </p>
        </div>

        {hasProjects && !copyMissing && (
          <div className="field">
            <label htmlFor="project-copy">파트와 분류</label>
            <select id="project-copy" value={copyFrom} onChange={(e) => setCopyFrom(e.target.value)}>
              <option value="">기본 틀로 시작</option>
              {account?.projects
                .filter((p) => !p.closed)
                .map((p) => (
                  <option key={p.key} value={p.key}>
                    {p.label}에서 복사
                  </option>
                ))}
            </select>
          </div>
        )}
        <div className="starts-with" hidden={copyFrom !== ''}>
          {templates.loading && <Skeleton rows={1} label="기본 틀을 불러오는 중이에요" />}
          {templates.error && <LoadError message={templates.error} onRetry={templates.reload} />}
          {base && (
            <p>
              <b>
                파트 {base.roles.length}개와 분류 {base.kinds.length}개로 시작해요.
              </b>{' '}
              {base.roles.map((r) => r.label).join(', ')}
            </p>
          )}
        </div>

        <ErrorText message={error} />
        <button className="primary large wide" type="submit" disabled={busy || templates.loading}>
          {busy ? '만드는 중이에요' : '프로젝트 만들기'}
        </button>
        <Notes>
          <Undecided n={9}>기본 틀을 몇 개 둘지(지금은 하나)</Undecided>
        </Notes>
      </form>
    </AuthLayout>
  );
}

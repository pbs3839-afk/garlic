import { useEffect, useState } from 'react';
import { messageOf, type GithubWebhook } from '../data/api';
import { useService } from '../data/context';
import { CopyButton } from '../parts/Copy';
import { ErrorText } from '../parts/Feedback';

/** PR이 머지되면 할 일을 끝내는 GitHub 웹훅. 주인에게만 보여요. */
export function SettingsWebhook({ projectKey, onChanged }: { projectKey: string; onChanged: () => void }) {
  const { api } = useService();
  const [hook, setHook] = useState<GithubWebhook | null>(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');

  useEffect(() => {
    let live = true;
    api
      .githubWebhook(projectKey)
      .then((loaded) => live && setHook(loaded))
      .catch((problem) => live && setError(messageOf(problem)));
    return () => {
      live = false;
    };
  }, [api, projectKey]);

  async function change(call: (key: string) => Promise<GithubWebhook>) {
    setBusy(true);
    setError('');
    try {
      setHook(await call(projectKey));
      onChanged();
    } catch (problem) {
      setError(messageOf(problem));
    } finally {
      setBusy(false);
    }
  }

  return (
    <section className="settings-webhook" aria-labelledby="settings-webhook-heading">
      <h3 id="settings-webhook-heading">PR 머지로 할 일 끝내기</h3>
      <p className="settings-help">
        GitHub 저장소의 Settings → Webhooks → Add webhook에 아래 주소와 비밀값을 넣고, Content type은 application/json, 이벤트는 Pull
        requests만 고르세요. 그러면 에이전트가 할 일에 마지막으로 적은 PR이 머지될 때 할 일이 끝나고, 그 브랜치의 작업 중 표시가 풀려요.
      </p>
      {hook && (
        <>
          <div className="settings-field">
            <span className="settings-label">받는 주소</span>
            <code>{hook.url}</code>
            <CopyButton text={hook.url} label="주소 복사" />
          </div>
          {hook.secret ? (
            <div className="settings-field">
              <span className="settings-label">비밀값</span>
              <code>{hook.secret}</code>
              <CopyButton text={hook.secret} label="비밀값 복사" />
            </div>
          ) : (
            <p className="settings-help">꺼져 있어요. 비밀값을 만들면 켜져요.</p>
          )}
          <div className="actions">
            <button type="button" className="primary" disabled={busy} onClick={() => void change((key) => api.renewGithubWebhook(key))}>
              {hook.secret ? '비밀값 새로 만들기' : '비밀값 만들고 켜기'}
            </button>
            {hook.secret && (
              <button type="button" disabled={busy} onClick={() => void change((key) => api.offGithubWebhook(key))}>
                웹훅 끄기
              </button>
            )}
          </div>
        </>
      )}
      <ErrorText message={error} />
    </section>
  );
}

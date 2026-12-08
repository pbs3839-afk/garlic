import { useState } from 'react';
import { clock } from '../../common/format';
import { messageOf } from '../data/api';
import { useService } from '../data/context';
import { ErrorText, Notice } from '../parts/Feedback';

export function ConnectCursor({ projectKey }: { projectKey: string }) {
  const { api } = useService();
  const [busy, setBusy] = useState(false);
  const [endsAt, setEndsAt] = useState<number | null>(null);
  const [error, setError] = useState('');

  async function start() {
    setBusy(true);
    setError('');
    try {
      setEndsAt((await api.startCursorLogin(projectKey)).expiresAt);
    } catch (problem) {
      setError(messageOf(problem));
    } finally {
      setBusy(false);
    }
  }

  return (
    <div className="cursor-start">
      <h3>Cursor 클라우드 에이전트</h3>
      <p>
        cursor.com/agents에서 Garlic을 연결하기 전에 아래 단추를 먼저 눌러 주세요. 누른 뒤 10분 안에 Cursor에서 시작한 로그인만 붙일 수
        있어요. 누르기 전에 받은 로그인 링크는 붙지 않아요. 누른 뒤에도 남이 보낸 링크는 열지 말고 cursor.com/agents에서 직접 연결해 주세요.
      </p>
      <button type="button" className={endsAt ? '' : 'primary'} disabled={busy} onClick={() => void start()}>
        {busy ? '시작하는 중이에요' : endsAt ? '다시 시작' : 'Cursor 연결 시작'}
      </button>
      {endsAt !== null && <Notice message={`${clock(endsAt)}까지 cursor.com/agents에서 연결하고 동의 화면에서 붙여 주세요.`} />}
      <ErrorText message={error} />
    </div>
  );
}

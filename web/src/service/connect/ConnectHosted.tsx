import { useState } from 'react';
import { clock } from '../../common/format';
import { HOSTED_LABEL, HOSTED_PLACE, HOSTED_RETURN, messageOf, type HostedService } from '../data/api';
import { useService } from '../data/context';
import { ErrorText, Notice } from '../parts/Feedback';

export function ConnectHosted({ projectKey }: { projectKey: string }) {
  return (
    <div className="hosted-start">
      <h3>바깥 서비스에서 붙기</h3>
      <p>
        Claude 커넥터와 Cursor 클라우드 에이전트는 로그인한 뒤 그 서비스로 돌아가요. 그 서비스에서 연결하기 전에 여기서 시작을 먼저 눌러 주세요.
        누른 뒤 10분 안에 그 서비스에서 시작한 로그인만 붙일 수 있어요. 누르기 전에 받은 로그인 링크는 붙지 않아요. 누른 뒤에도 남이 보낸 링크는 열지 말고 그 서비스에서 직접 연결해 주세요.
      </p>
      <ul className="hosted-list" aria-label="바깥 서비스">
        <HostedRow projectKey={projectKey} service="claude" />
        <HostedRow projectKey={projectKey} service="cursor" />
      </ul>
    </div>
  );
}

function HostedRow({ projectKey, service }: { projectKey: string; service: HostedService }) {
  const { api } = useService();
  const [busy, setBusy] = useState(false);
  const [endsAt, setEndsAt] = useState<number | null>(null);
  const [error, setError] = useState('');
  const label = HOSTED_LABEL[service];

  async function start() {
    setBusy(true);
    setError('');
    try {
      setEndsAt((await api.startHostedLogin(projectKey, service)).expiresAt);
    } catch (problem) {
      setError(messageOf(problem));
    } finally {
      setBusy(false);
    }
  }

  return (
    <li aria-label={HOSTED_RETURN[service]}>
      <div className="hosted-row">
        <b>{HOSTED_RETURN[service]}</b>
        <button type="button" className={endsAt ? '' : 'primary'} disabled={busy} onClick={() => void start()}>
          {busy ? '시작하는 중이에요' : endsAt ? `${label} 다시 시작` : `${label} 연결 시작`}
        </button>
      </div>
      {endsAt !== null && <Notice message={`${clock(endsAt)}까지 ${HOSTED_PLACE[service]}에서 연결하고 동의 화면에서 붙여 주세요.`} />}
      <ErrorText message={error} />
    </li>
  );
}

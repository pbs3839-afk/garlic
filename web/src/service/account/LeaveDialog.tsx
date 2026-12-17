import { useRef, useState } from 'react';
import { Modal } from '../../common/Modal';
import { messageOf } from '../data/api';
import { useService } from '../data/context';
import { Callout, ErrorText } from '../parts/Feedback';
import { navigate, PATH } from '../app/router';

export function LeaveDialog({ open, onCancel }: { open: boolean; onCancel: () => void }) {
  const { account, api, setAccount } = useService();
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  const cancelButton = useRef<HTMLButtonElement>(null);
  const owned = account?.projects.filter((p) => p.myRole === 'owner' && !p.closed) ?? [];
  const closedOwned = account?.projects.filter((p) => p.myRole === 'owner' && p.closed) ?? [];

  async function leave() {
    setBusy(true);
    setError('');
    try {
      await api.leave();
      setAccount(null);
      navigate(PATH.LANDING);
    } catch (problem) {
      setError(messageOf(problem));
      setBusy(false);
    }
  }

  function cancel() {
    setError('');
    onCancel();
  }

  return (
    <Modal open={open} onClose={cancel} labelledBy="leave-heading" describedBy="leave-text" initialFocus={cancelButton}>
      <h2 id="leave-heading">탈퇴할까요?</h2>
      <p id="leave-text">탈퇴하면 되돌릴 수 없어요. 같은 구글 계정으로 다시 가입하면 새 계정이 돼요.</p>
      <h3>지워지는 것</h3>
      <ul>
        <li>구글 계정 연결, 메일, 이름을 지워요.</li>
        <li>들어가 있는 모든 프로젝트에서 빠져요. 다시 들어가려면 초대를 새로 받아야 해요.</li>
        <li>로그인, 에이전트 토큰, 에이전트 연결이 모두 끊겨요.</li>
      </ul>
      <h3>남는 것</h3>
      <ul>
        <li>프로젝트에 남긴 항목, 작업 기록, 할 일은 그 프로젝트 안의 이름으로 남아요.</li>
        <li>지운 정보는 서버 백업에 14일까지 남았다가 사라져요.</li>
      </ul>
      {owned.length === 0 && closedOwned.length > 0 && (
        <>
          <Callout tone="warn" role="note">
            닫아 둔 프로젝트는 탈퇴하면 아무도 되살릴 수 없어요. 30일이 지나면 서버를 맡은 사람이 지워요.
          </Callout>
          <ul aria-label="닫아 둔 프로젝트">
            {closedOwned.map((p) => (
              <li key={p.key}>
                {p.label} <code>{p.key}</code>
              </li>
            ))}
          </ul>
        </>
      )}
      {owned.length > 0 && (
        <>
          <Callout tone="danger" role="note">
            주인인 프로젝트가 있어서 아직 탈퇴할 수 없어요. 먼저 주인을 넘기거나 닫아 주세요.
          </Callout>
          <ul aria-label="주인인 프로젝트">
            {owned.map((p) => (
              <li key={p.key}>
                {p.label} <code>{p.key}</code>
              </li>
            ))}
          </ul>
        </>
      )}
      <ErrorText message={error} />
      <div className="actions">
        <button type="button" className="danger" disabled={owned.length > 0 || busy} onClick={() => void leave()}>
          {busy ? '탈퇴하는 중이에요' : '탈퇴하기'}
        </button>
        <button type="button" ref={cancelButton} onClick={cancel} disabled={busy}>
          그만두기
        </button>
      </div>
    </Modal>
  );
}

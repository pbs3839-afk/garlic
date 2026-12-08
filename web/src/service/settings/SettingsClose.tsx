import { useRef, useState } from 'react';
import { Modal } from '../../common/Modal';
import { messageOf } from '../data/api';
import { ErrorText } from '../parts/Feedback';

interface SettingsCloseProps {
  open: boolean;
  projectKey: string;
  onCancel: () => void;
  onClosed: () => Promise<void>;
}

export function SettingsClose({ open, projectKey, onCancel, onClosed }: SettingsCloseProps) {
  const [typed, setTyped] = useState('');
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  const input = useRef<HTMLInputElement>(null);

  async function close() {
    setBusy(true);
    setError('');
    try {
      await onClosed();
    } catch (problem) {
      setError(messageOf(problem));
      setBusy(false);
    }
  }

  function cancel() {
    setTyped('');
    setError('');
    onCancel();
  }

  return (
    <Modal open={open} onClose={cancel} labelledBy="close-heading" describedBy="close-text" initialFocus={input} className="settings-dialog">
      <h2 id="close-heading">프로젝트를 닫을까요?</h2>
      <p id="close-text">
        팀원 화면과 에이전트에서 바로 사라지고 에이전트 토큰이 막혀요. 30일 안에는 되살릴 수 있고, 그 뒤에는 서버를 맡은 사람이 지워요.
      </p>
      <div className="settings-field">
        <label htmlFor="close-typed">확인하려고 프로젝트 키를 그대로 적어 주세요</label>
        <input
          id="close-typed"
          ref={input}
          type="text"
          autoComplete="off"
          value={typed}
          placeholder={projectKey}
          onChange={(event) => setTyped(event.target.value)}
        />
      </div>
      <ErrorText message={error} />
      <div className="actions">
        <button type="button" className="danger" disabled={typed !== projectKey || busy} onClick={() => void close()}>
          {busy ? '닫는 중이에요' : '프로젝트 닫기'}
        </button>
        <button type="button" onClick={cancel} disabled={busy}>
          그만두기
        </button>
      </div>
    </Modal>
  );
}

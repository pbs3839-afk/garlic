import { useRef, useState } from 'react';
import { Modal } from '../../common/Modal';
import { messageOf, ROLE_LABEL, type Person } from '../data/api';
import { useService } from '../data/context';
import { ErrorText } from '../parts/Feedback';

interface TeamOwnerProps {
  open: boolean;
  projectKey: string;
  /** 주인을 받을 수 있는 사람. 이미 들어와 있고 주인이 아닌 사람이다. */
  candidates: Person[];
  onCancel: () => void;
  onDone: (to: Person) => void;
}

/**
 * 주인 넘기기 창. 받을 사람을 고르고 프로젝트 키를 그대로 다시 적어야 넘긴다(서버도 typedKey로 다시 본다).
 * 넘기면 나는 승인자가 된다. 프로젝트 닫기 창(SettingsClose.tsx)과 같이 글을 적게 해서 ConfirmDialog와 따로 둔다.
 */
export function TeamOwner({ open, projectKey, candidates, onCancel, onDone }: TeamOwnerProps) {
  const { api } = useService();
  const [personId, setPersonId] = useState('');
  const [typed, setTyped] = useState('');
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  const first = useRef<HTMLSelectElement>(null);
  const target = candidates.find((p) => String(p.id) === personId);

  function reset() {
    setPersonId('');
    setTyped('');
    setError('');
    setBusy(false);
  }

  async function transfer() {
    if (!target) return;
    setBusy(true);
    setError('');
    try {
      await api.transferOwner(projectKey, target.id, typed);
      reset();
      onDone(target);
    } catch (problem) {
      setError(messageOf(problem));
      setBusy(false);
    }
  }

  function cancel() {
    reset();
    onCancel();
  }

  return (
    <Modal open={open} onClose={cancel} labelledBy="owner-heading" describedBy="owner-text" initialFocus={first} className="settings-dialog">
      <h2 id="owner-heading">주인을 넘길까요?</h2>
      <p id="owner-text">
        주인은 한 사람이에요. 넘기면 받은 사람이 설정과 팀원을 바꾸고, 나는 {ROLE_LABEL.approver}가 돼요. 되돌리려면 받은 사람이 다시 넘겨야 해요.
      </p>
      <div className="settings-field">
        <label htmlFor="owner-person">받을 사람</label>
        <select id="owner-person" ref={first} value={personId} onChange={(event) => setPersonId(event.target.value)}>
          <option value="">골라 주세요</option>
          {candidates.map((p) => (
            <option key={p.id} value={p.id}>
              {p.name} ({p.email}) · 지금 {ROLE_LABEL[p.role]}
            </option>
          ))}
        </select>
      </div>
      <div className="settings-field">
        <label htmlFor="owner-typed">확인하려고 프로젝트 키를 그대로 적어 주세요</label>
        <input
          id="owner-typed"
          type="text"
          autoComplete="off"
          value={typed}
          placeholder={projectKey}
          onChange={(event) => setTyped(event.target.value)}
        />
      </div>
      <ErrorText message={error} />
      <div className="actions">
        <button type="button" className="danger" disabled={!target || typed !== projectKey || busy} onClick={() => void transfer()}>
          {busy ? '넘기는 중이에요' : '주인 넘기기'}
        </button>
        <button type="button" onClick={cancel} disabled={busy}>
          그만두기
        </button>
      </div>
    </Modal>
  );
}

import { useRef, useState, type FormEvent } from 'react';
import { Modal } from '../../common/Modal';
import { messageOf, type AddedItem, type Labeled, type ProjectDetail } from '../data/api';
import { useService } from '../data/context';
import { ErrorText } from '../parts/Feedback';
import { ToggleChip } from '../parts/ToggleChip';

interface KnowledgeAddProps {
  project: ProjectDetail;
  kinds: Labeled[];
  roles: Labeled[];
  onClose: () => void;
  onAdded: (title: string, status: AddedItem['status']) => void;
}

export function KnowledgeAdd({ project, kinds, roles, onClose, onAdded }: KnowledgeAddProps) {
  const { api } = useService();
  const first = useRef<HTMLSelectElement>(null);
  const [form, setForm] = useState({ kind: kinds[0]?.key ?? '', title: '', summary: '', body: '', reason: '', roles: [] as string[] });
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');

  async function submit(event: FormEvent) {
    event.preventDefault();
    setBusy(true);
    setError('');
    try {
      const added = await api.addItem(project.key, form);
      onAdded(form.title.trim(), added.status);
    } catch (problem) {
      setError(messageOf(problem));
      setBusy(false);
    }
  }

  function toggleRole(key: string, on: boolean) {
    setForm({ ...form, roles: on ? [...form.roles, key] : form.roles.filter((x) => x !== key) });
  }

  return (
    <Modal open onClose={onClose} labelledBy="add-item-title" initialFocus={first} className="add-item">
      <form onSubmit={submit} noValidate>
        <h2 id="add-item-title">팀 지식 직접 적기</h2>
        <p className="muted small">
          결정, 규칙, 약속은 승인자나 주인이 승인해야 따르는 중이 돼요. 결정에는 이유를 적어 주세요. 한 항목에는 사실이나 결정 하나만 적어 주세요.
        </p>
        <div className="add-grid">
          <label>
            분류
            <select ref={first} value={form.kind} onChange={(e) => setForm({ ...form, kind: e.target.value })}>
              {kinds.map((k) => (
                <option key={k.key} value={k.key}>
                  {k.label}
                </option>
              ))}
            </select>
          </label>
          <label>
            제목(한 문장)
            <input
              type="text"
              value={form.title}
              onChange={(e) => setForm({ ...form, title: e.target.value })}
              placeholder="예: 주문 번호는 서버가 만든다"
            />
          </label>
          <label>
            요약
            <input type="text" value={form.summary} onChange={(e) => setForm({ ...form, summary: e.target.value })} />
          </label>
          <label>
            본문
            <textarea rows={3} value={form.body} onChange={(e) => setForm({ ...form, body: e.target.value })} />
          </label>
          <label>
            이유
            <textarea rows={2} value={form.reason} onChange={(e) => setForm({ ...form, reason: e.target.value })} />
          </label>
          <fieldset>
            <legend>받는 파트</legend>
            <div className="chips">
              {roles.map((r) => (
                <ToggleChip key={r.key} pressed={form.roles.includes(r.key)} onChange={(on) => toggleRole(r.key, on)}>
                  {r.label}
                </ToggleChip>
              ))}
            </div>
          </fieldset>
        </div>
        <ErrorText message={error} />
        <div className="actions">
          <button type="submit" className="primary" disabled={busy}>
            {busy ? '적는 중이에요' : '적기'}
          </button>
          <button type="button" onClick={onClose}>
            그만두기
          </button>
        </div>
      </form>
    </Modal>
  );
}

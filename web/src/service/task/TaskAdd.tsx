import { useRef, useState, type FormEvent } from 'react';
import { Modal } from '../../common/Modal';
import { messageOf, type ProjectDetail, type Task } from '../data/api';
import { useService } from '../data/context';
import { ErrorText } from '../parts/Feedback';

interface TaskAddProps {
  project: ProjectDetail;
  onClose: () => void;
  onAdded: (task: Task) => void;
}

/** 할 일을 만드는 창(FT-25). 프로젝트의 누구나 만든다. 제목 말고는 비워도 된다. 틀린 값은 서버가 거절하고 그 문장을 보인다. */
export function TaskAdd({ project, onClose, onAdded }: TaskAddProps) {
  const { api } = useService();
  const first = useRef<HTMLInputElement>(null);
  const [form, setForm] = useState({ title: '', body: '', role: '', startOn: '', dueOn: '' });
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');
  const roles = project.roles.filter((r) => r.active);

  async function submit(event: FormEvent) {
    event.preventDefault();
    setBusy(true);
    setError('');
    try {
      const task = await api.createTask(project.key, {
        title: form.title,
        body: form.body,
        role: form.role || null,
        startOn: form.startOn || null,
        dueOn: form.dueOn || null,
      });
      onAdded(task);
    } catch (problem) {
      setError(messageOf(problem));
      setBusy(false);
    }
  }

  return (
    <Modal open onClose={onClose} labelledBy="add-task-title" initialFocus={first} className="add-item">
      <form onSubmit={submit} noValidate>
        <h2 id="add-task-title">할 일 만들기</h2>
        <p className="muted small">만들면 열린 일이 돼요. 할 사람이 가져가기를 누르면 그 사람이 담당이 돼요. 날짜는 비워 두고 나중에 고쳐도 돼요.</p>
        <div className="add-grid">
          <label>
            제목(한 줄)
            <input
              ref={first}
              type="text"
              value={form.title}
              onChange={(e) => setForm({ ...form, title: e.target.value })}
              placeholder="예: 로그인 화면에 구글 단추 붙이기"
            />
          </label>
          <label>
            설명
            <textarea rows={4} value={form.body} onChange={(e) => setForm({ ...form, body: e.target.value })} />
          </label>
          <label>
            파트
            <select value={form.role} onChange={(e) => setForm({ ...form, role: e.target.value })}>
              <option value="">정하지 않음</option>
              {roles.map((r) => (
                <option key={r.key} value={r.key}>
                  {r.label}
                </option>
              ))}
            </select>
          </label>
          <label>
            시작일
            <input type="date" value={form.startOn} max={form.dueOn || undefined} onChange={(e) => setForm({ ...form, startOn: e.target.value })} />
          </label>
          <label>
            마감
            <input type="date" value={form.dueOn} min={form.startOn || undefined} onChange={(e) => setForm({ ...form, dueOn: e.target.value })} />
          </label>
        </div>
        <ErrorText message={error} />
        <div className="actions">
          <button type="submit" className="primary" disabled={busy}>
            {busy ? '만드는 중이에요' : '만들기'}
          </button>
          <button type="button" onClick={onClose}>
            그만두기
          </button>
        </div>
      </form>
    </Modal>
  );
}

import { useRef, useState, type FormEvent } from 'react';
import { Modal } from '../../common/Modal';
import { ApiError, messageOf, type ProjectDetail, type Task } from '../data/api';
import { useService } from '../data/context';
import { ErrorText } from '../parts/Feedback';

interface TaskDatesEditProps {
  project: ProjectDetail;
  task: Task;
  onClose: () => void;
  onSaved: (task: Task) => void;
  /** 그 사이 바뀌었거나 닫혔거나 권한이 없어 거절됐을 때. 창을 닫고 목록에서 문장을 보인다. */
  onRefused: (message: string) => void;
}

/** 할 일의 시작일과 마감을 고치는 창(할 일 #68). 담당자, 만든 사람, 주인과 승인자가 연다. 비우면 날짜 없음이 된다. */
export function TaskDatesEdit({ project, task, onClose, onSaved, onRefused }: TaskDatesEditProps) {
  const { api } = useService();
  const first = useRef<HTMLInputElement>(null);
  const [form, setForm] = useState({ startOn: task.startOn ?? '', dueOn: task.dueOn ?? '' });
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');

  async function submit(event: FormEvent) {
    event.preventDefault();
    setBusy(true);
    setError('');
    try {
      const saved = await api.changeTaskDates(
        project.key,
        task.id,
        { startOn: form.startOn || null, dueOn: form.dueOn || null },
        task.updatedAt,
      );
      onSaved(saved);
    } catch (problem) {
      // 날짜가 틀린 것(400)은 창에서 고치게 두고, 그 밖의 거절은 목록을 다시 받아야 하니 창을 닫는다.
      if (problem instanceof ApiError && problem.status === 400) {
        setError(messageOf(problem));
        setBusy(false);
      } else {
        onRefused(messageOf(problem));
      }
    }
  }

  return (
    <Modal open onClose={onClose} labelledBy="task-dates-title" initialFocus={first} className="add-item">
      <form onSubmit={submit} noValidate>
        <h2 id="task-dates-title">날짜 고치기</h2>
        <p className="muted small">
          #{task.id} {task.title}. 비워 두면 날짜 없음이 돼요.
        </p>
        <div className="add-grid">
          <label>
            시작일
            <input
              ref={first}
              type="date"
              value={form.startOn}
              max={form.dueOn || undefined}
              onChange={(e) => setForm({ ...form, startOn: e.target.value })}
            />
          </label>
          <label>
            마감
            <input type="date" value={form.dueOn} min={form.startOn || undefined} onChange={(e) => setForm({ ...form, dueOn: e.target.value })} />
          </label>
        </div>
        <ErrorText message={error} />
        <div className="actions">
          <button type="submit" className="primary" disabled={busy}>
            {busy ? '고치는 중이에요' : '고치기'}
          </button>
          <button type="button" onClick={onClose}>
            그만두기
          </button>
        </div>
      </form>
    </Modal>
  );
}

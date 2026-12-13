import { useEffect, useState } from 'react';
import type { GuardKind, ItemDetail } from '../data/api';
import { ErrorText } from '../parts/Feedback';
import { GUARD_LABEL, guardEffect } from '../parts/Guard';

type Choice = GuardKind | '';

interface GuardFieldProps {
  detail: ItemDetail;
  /** 승인자와 주인이고, 사람이 승인해서 따르는 중인 항목일 때만 바꿀 수 있어요. */
  canChange: boolean;
  onSave: (kind: GuardKind | null, check: string) => Promise<void>;
}

/** 팀 지식의 고른 항목에서 "무엇이 이걸 지키나"를 보여 주고, 승인자는 바꿔요. */
export function GuardField({ detail, canChange, onSave }: GuardFieldProps) {
  const [editing, setEditing] = useState(false);
  const [kind, setKind] = useState<Choice>(detail.guard?.kind ?? '');
  const [check, setCheck] = useState(detail.guard?.check ?? '');
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState('');

  useEffect(() => {
    setEditing(false);
    setKind(detail.guard?.kind ?? '');
    setCheck(detail.guard?.check ?? '');
    setError('');
  }, [detail.id, detail.updatedAt, detail.guard?.kind, detail.guard?.check]);

  async function save() {
    setBusy(true);
    setError('');
    try {
      await onSave(kind === '' ? null : kind, kind === '' ? '' : check);
      setEditing(false);
    } catch (problem) {
      setError(problem instanceof Error ? problem.message : String(problem));
    } finally {
      setBusy(false);
    }
  }

  if (!editing) {
    return (
      <>
        <dt>지키는 것</dt>
        <dd>
          {detail.guard ? (
            <>
              {GUARD_LABEL[detail.guard.kind]} · <code>{detail.guard.check}</code>
            </>
          ) : (
            '사람 판단'
          )}
          <span className="help guard-effect">{guardEffect(detail.guard)}</span>
          {canChange && (
            <button type="button" className="ghost-button guard-change" onClick={() => setEditing(true)}>
              바꾸기
            </button>
          )}
        </dd>
      </>
    );
  }

  return (
    <>
      <dt>지키는 것</dt>
      <dd className="guard-edit">
        <label className="select">
          <span>수단</span>
          <select aria-label="지키는 수단" value={kind} onChange={(e) => setKind(e.target.value as Choice)}>
            <option value="">사람 판단</option>
            <option value="lint">{GUARD_LABEL.lint} (CI에서 돌아요)</option>
            <option value="test">{GUARD_LABEL.test} (CI에서 돌아요)</option>
            <option value="hook">{GUARD_LABEL.hook} (일부 도구에서만 돌아요)</option>
          </select>
        </label>
        {kind !== '' && (
          <label className="select">
            <span>검사 위치</span>
            <input
              type="text"
              aria-label="검사 위치"
              value={check}
              placeholder="예: .github/workflows/test.yml의 server 잡"
              onChange={(e) => setCheck(e.target.value)}
            />
          </label>
        )}
        <span className="help">{guardEffect(kind === '' ? null : { kind, check })}</span>
        <ErrorText message={error} />
        <div className="detail-actions">
          <button type="button" className="primary" disabled={busy} onClick={() => void save()}>
            저장
          </button>
          <button type="button" className="ghost-button" disabled={busy} onClick={() => setEditing(false)}>
            그만두기
          </button>
        </div>
      </dd>
    </>
  );
}

import { useState, type FormEvent, type RefObject } from 'react';
import { dateTime } from '../../common/format';
import { messageOf, ROLE_ABOUT, ROLE_LABEL, type Invited, type ProjectRole } from '../data/api';
import { useService } from '../data/context';
import { Card } from '../parts/Card';
import { ErrorText } from '../parts/Feedback';
import { OneTimeValue } from '../parts/OneTimeValue';

type Assignable = Exclude<ProjectRole, 'owner'>;

interface TeamInviteProps {
  projectKey: string;
  /** 빈 화면의 "사람 초대하기"가 이 칸으로 포커스를 옮긴다. */
  inputRef: RefObject<HTMLInputElement | null>;
  onInvited: () => void;
  onNotice: (text: string) => void;
}

/**
 * 사람 초대. 주인에게만 보인다. 고른 자리의 설명을 아래에 같이 둔다.
 * 서버는 메일을 보내지 않고 초대 링크를 한 번만 준다. 그 링크는 이 화면의 React 상태에만 두고, 떠나면 다시 볼 수 없다.
 */
export function TeamInvite({ projectKey, inputRef, onInvited, onNotice }: TeamInviteProps) {
  const { api } = useService();
  const [email, setEmail] = useState('');
  const [role, setRole] = useState<Assignable>('member');
  const [sending, setSending] = useState(false);
  const [error, setError] = useState('');
  const [made, setMade] = useState<Invited | null>(null);

  async function submit(event: FormEvent) {
    event.preventDefault();
    setSending(true);
    setError('');
    setMade(null);
    onNotice('');
    try {
      const invited = await api.invite(projectKey, email, role);
      setEmail('');
      setMade(invited);
      onNotice(`초대 링크를 만들었어요. ${invited.person.email}에게 링크를 직접 건네 주세요.`);
      onInvited();
    } catch (problem) {
      setError(messageOf(problem));
    } finally {
      setSending(false);
    }
  }

  return (
    <Card as="form" className="tm-invite" headingId="tm-invite-heading" title="사람 초대" onSubmit={submit} noValidate>
      <div className="tm-invite-fields">
        <div className="tm-field">
          <label htmlFor="invite-email">메일 주소</label>
          <input
            id="invite-email"
            ref={inputRef}
            type="email"
            autoComplete="off"
            value={email}
            aria-describedby={error ? 'invite-error' : 'invite-help'}
            aria-invalid={error ? true : undefined}
            onChange={(event) => setEmail(event.target.value)}
          />
        </div>
        <div className="tm-field">
          <label htmlFor="invite-role">자리</label>
          <select id="invite-role" value={role} onChange={(event) => setRole(event.target.value as Assignable)}>
            <option value="member">{ROLE_LABEL.member}</option>
            <option value="approver">{ROLE_LABEL.approver}</option>
          </select>
        </div>
        <button type="submit" className="primary" disabled={sending}>
          {sending ? '만드는 중이에요' : '초대 링크 만들기'}
        </button>
      </div>
      <p className="help" id="invite-help">
        초대할 사람의 구글 계정 메일을 적어 주세요. 메일은 보내지 않아요. 만든 링크를 메신저 같은 곳으로 직접 건네 주세요.
      </p>
      <dl className="tm-roles">
        {(['member', 'approver'] as const).map((key) => (
          <div key={key} className={key === role ? 'on' : undefined}>
            <dt>{ROLE_LABEL[key]}</dt>
            <dd>{ROLE_ABOUT[key]}</dd>
          </div>
        ))}
      </dl>
      <ErrorText id="invite-error" message={error} />
      {made && (
        <OneTimeValue id="invite-url" label={`${made.person.email}에게 건넬 초대 링크`} value={made.inviteUrl} copyLabel="링크 복사">
          이 화면을 떠나면 이 링크를 다시 볼 수 없어요. {dateTime(made.expiresAt)}까지 한 번만 쓸 수 있고, {made.person.email}의 구글 계정으로
          로그인해야 수락돼요. 잃어버리면 초대 대기에서 취소하고 다시 초대해 주세요.
        </OneTimeValue>
      )}
    </Card>
  );
}

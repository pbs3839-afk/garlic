import { useState } from 'react';
import { LeaveDialog } from '../../account/LeaveDialog';
import { messageOf } from '../../data/api';
import { useService } from '../../data/context';
import { Avatar } from '../../parts/Chips';
import { ErrorText } from '../../parts/Feedback';
import { Link, navigate, PATH } from '../router';
import { Menu } from './Menu';

export function AccountMenu({ place }: { place?: 'side' } = {}) {
  const { account, api, setAccount } = useService();
  const [error, setError] = useState('');
  const [leaving, setLeaving] = useState(false);
  if (!account) {
    return (
      <Link className="top-link" to={PATH.LOGIN}>
        로그인
      </Link>
    );
  }
  async function signOut() {
    try {
      await api.signOut();
      setAccount(null);
      navigate(PATH.LANDING);
    } catch (problem) {
      setError(messageOf(problem));
    }
  }
  return (
    <>
      <Menu
        className={`account ${place === 'side' ? 'up side-account' : ''}`}
        label={
          <>
            <Avatar name={account.me.name} />
            {place === 'side' ? (
              <span className="account-text">
                <b>{account.me.name}</b>
                <span>{account.me.email}</span>
              </span>
            ) : (
              <span className="sr-only">내 계정: {account.me.name}</span>
            )}
          </>
        }
      >
        {(close) => (
          <>
            <p className="menu-who">
              <b>{account.me.name}</b>
              <span>{account.me.email}</span>
            </p>
            <div className="menu-foot">
              <Link to={PATH.PROJECTS} onClick={close}>
                프로젝트 고르기
              </Link>
              <button type="button" className="menu-item" onClick={signOut}>
                로그아웃
              </button>
              <button
                type="button"
                className="menu-item"
                onClick={(event) => {
                  // 닫힌 메뉴 안의 단추로는 포커스가 돌아오지 못한다. 창을 닫으면 메뉴를 여는 단추로 돌아오게 먼저 옮긴다.
                  event.currentTarget.closest('details')?.querySelector('summary')?.focus();
                  close();
                  setLeaving(true);
                }}
              >
                탈퇴
              </button>
            </div>
            <ErrorText message={error} />
          </>
        )}
      </Menu>
      <LeaveDialog open={leaving} onCancel={() => setLeaving(false)} />
    </>
  );
}

import { useService } from '../../data/context';
import { Logo } from '../../parts/Brand';
import { Link, PATH } from '../router';
import { AccountMenu } from './AccountMenu';

/** 프로젝트 밖의 화면(첫 화면, 프로젝트 고르기, 없는 주소)의 맨 위 줄. 로고와 내 계정만 있다. */
export function TopBar() {
  const { account } = useService();
  return (
    <header className="topbar">
      <Link className="home-link" to={account ? PATH.PROJECTS : PATH.LANDING} aria-label="Garlic 처음으로">
        <Logo />
      </Link>
      <span className="spacer" />
      <AccountMenu />
    </header>
  );
}

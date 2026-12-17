import { useService } from '../../data/context';
import { Link, PATH, projectPath } from '../router';
import { Menu } from './Menu';

export function ProjectSwitcher({ current }: { current?: string }) {
  const { account } = useService();
  if (!account) return null;
  const open = account.projects.filter((p) => !p.closed);
  const now = open.find((p) => p.key === current);
  const space = now && account.spaces.find((x) => x.id === now.spaceId);
  const groups = account.spaces.map((x) => ({ id: x.id, name: x.name, tag: x.kind === 'team' ? '팀' : '개인', list: open.filter((p) => p.spaceId === x.id) }));
  const outside = open.filter((p) => !account.spaces.some((x) => x.id === p.spaceId));
  if (outside.length > 0) groups.push({ id: 'outside', name: '공간 밖의 프로젝트', tag: '서버 명령', list: outside });
  return (
    <Menu
      className="switcher"
      label={
        <>
          <span className="sr-only">프로젝트 고르기. 지금: </span>
          <span className="switcher-text">
            {space && <span className="switcher-space">{space.name}</span>}
            <span className="switcher-name">{now ? now.label : '프로젝트 고르기'}</span>
          </span>
        </>
      }
    >
      {(close) => (
        <>
          {groups.map(({ id, name, tag, list }) => {
            return (
              <div key={id} className="menu-group">
                <p className="menu-group-name">
                  {name}
                  <span>{tag}</span>
                </p>
                {list.length === 0 && <p className="menu-empty">프로젝트가 없어요</p>}
                <ul>
                  {list.map((p) => (
                    <li key={p.key}>
                      <Link to={projectPath(p.key)} onClick={close} aria-current={p.key === current ? 'page' : undefined}>
                        {p.label}
                        <code>{p.key}</code>
                      </Link>
                    </li>
                  ))}
                </ul>
              </div>
            );
          })}
          <div className="menu-foot">
            <Link to={PATH.PROJECTS} onClick={close}>
              모든 프로젝트
            </Link>
            <Link to={PATH.NEW} onClick={close}>
              새 프로젝트
            </Link>
          </div>
        </>
      )}
    </Menu>
  );
}

import { useService } from '../data/context';
import { TopBar } from '../app/layout/TopBar';
import { Kind, Status } from '../parts/Chips';
import { Compare } from '../parts/Compare';
import { Icon, type IconName } from '../parts/Icon';
import { useDocumentTitle, type PublicPageMeta } from '../parts/Page';
import { Undecided } from '../parts/Undecided';
import { Link, PATH } from '../app/router';

export const LANDING_PAGE: PublicPageMeta = {
  title: 'AI 에이전트는 제안하고 사람이 정해요',
  description:
    'Claude Code, Codex 같은 AI 에이전트 여럿과 일하는 팀을 위한 MCP 서버예요. 팀의 결정, 규칙, 파트 간 약속을 한곳에 두고, 에이전트가 올린 제안 가운데 사람이 승인한 것만 모든 에이전트가 따라요.',
};

const WHO: { icon: IconName; title: string; text: string }[] = [
  { icon: 'review', title: '팀장과 파트 담당', text: '에이전트가 올린 결정, 규칙, 파트 간 약속을 한 건씩 승인하거나 반려해요.' },
  { icon: 'users', title: '팀원', text: '자기 컴퓨터의 에이전트에 토큰을 넣어 프로젝트에 붙여요. 화면은 거의 보지 않아도 돼요.' },
  { icon: 'plug', title: '에이전트', text: '화면을 보지 않아요. Garlic의 도구로 필요한 것만 읽고, 정할 것은 제안으로 올려요.' },
];

const HOW: { tool: string; title: string; text: string }[] = [
  { tool: 'brief', title: '시작할 때 받아요', text: '내 파트에 맞는 결정과 규칙, 넘겨받은 일, 누가 어디를 고치는지를 한 번에 받아요.' },
  { tool: 'add_item', title: '정할 것은 제안해요', text: '새 결정이나 규칙이 필요하면 제안으로 올려요. 사람이 승인하기 전까지 아무도 따르지 않아요.' },
  { tool: 'claim_area', title: '고치기 전에 표시해요', text: '고칠 파일을 표시하면 다른 사람의 에이전트는 그곳을 고치지 못해요. 훅이 막아요.' },
  { tool: 'log_work', title: '끝나면 남기고 넘겨요', text: '무엇을 바꿨는지와 다음 파트에 넘길 말을 기록해요. 다음 에이전트가 brief로 받아요.' },
];

const PROBLEMS: [string, string][] = [
  ['에이전트마다 세팅과 지침이 달라 결과가 제각각이에요', '승인한 세팅과 규칙을 모든 에이전트가 같은 도구로 받아요'],
  ['누가 무엇을 시켜서 무엇이 바뀌었는지 몰라요', '에이전트가 일을 마칠 때마다 작업 기록을 남겨요'],
  ['같은 파일을 동시에 고쳐요', '고치기 전에 표시하고, 남이 표시한 곳은 훅이 막아요'],
  ['사람이 에이전트마다 다시 설명해요', '결정과 규칙을 한곳에 두고 에이전트가 필요한 것만 꺼내 가요'],
];

export function Landing() {
  const { account } = useService();
  useDocumentTitle(LANDING_PAGE.title);
  const start = account ? PATH.PROJECTS : PATH.START;

  return (
    <>
      <TopBar />
      <main className="land">
        <section className="land-hero" aria-labelledby="hero-title">
          <div className="land-hero-text">
            <p className="eyebrow">사람 몇 명과 AI 에이전트 수십 개가 한 프로젝트를 만드는 팀을 위한 도구</p>
            <h1 id="hero-title">
              에이전트는 제안하고,
              <br />
              사람이 정해요.
            </h1>
            <p className="lead">
              팀의 결정, 규칙, 파트 간 약속을 한곳에 둬요. 에이전트는 MCP 도구로 필요한 것만 읽고 새로 정할 것은 제안으로 올려요.
              사람이 승인한 것만 모든 에이전트가 따라요.
            </p>
            <div className="hero-actions">
              <Link className="button primary large" to={start}>
                {account ? '내 프로젝트로' : '시작하기'}
                <Icon name="arrow" size={18} />
              </Link>
              <a className="button large" href="#how">
                어떻게 도는지
              </a>
            </div>
            <Undecided n={4}>누구나 가입해 프로젝트를 만들게 할지</Undecided>
          </div>

          <figure className="land-shot" aria-label="승인 화면과 메인 페이지의 예">
            <div className="shot-tile">
              <span className="tile-icon">
                <Icon name="review" />
              </span>
              <span>
                <small>검토를 기다리는 제안</small>
                <b>4건</b>
              </span>
            </div>
            <div className="shot-card">
              <div className="shot-top">
                <Kind kind="contract">파트 간 약속</Kind>
                <span className="row-meta">kim의 에이전트 · 3일 기다림</span>
              </div>
              <p className="shot-title">주문 목록 API는 한 번에 50건씩 준다</p>
              <Compare before={{ label: '지금 따르는 것', title: '20건씩 준다' }} after={{ label: '승인하면', title: '주문 목록만 50건' }} />
              <div className="shot-buttons" aria-hidden="true">
                <span className="fake-button primary">승인</span>
                <span className="fake-button">반려</span>
              </div>
            </div>
            <div className="shot-claim">
              <Status on>2시간 남음</Status>
              <span>
                <b>choi의 에이전트</b>가 <code>web/src/cart/</code>를 고치는 중
              </span>
            </div>
          </figure>
        </section>

        <section className="land-section" aria-labelledby="who-title">
          <h2 id="who-title">누가 쓰나</h2>
          <ul className="land-cards">
            {WHO.map((w) => (
              <li key={w.title} className="sheet">
                <span className="tile-icon">
                  <Icon name={w.icon} />
                </span>
                <h3>{w.title}</h3>
                <p>{w.text}</p>
              </li>
            ))}
          </ul>
        </section>

        <section className="land-section" id="how" aria-labelledby="how-title">
          <h2 id="how-title">어떻게 도나</h2>
          <ol className="land-flow">
            {HOW.map((h, index) => (
              <li key={h.tool} className="sheet">
                <span className="flow-n" aria-hidden="true">
                  {index + 1}
                </span>
                <code>{h.tool}</code>
                <h3>{h.title}</h3>
                <p>{h.text}</p>
              </li>
            ))}
          </ol>
        </section>

        <section className="land-section" aria-labelledby="problem-title">
          <h2 id="problem-title">무엇이 달라지나</h2>
          <table className="data-table land-problems">
            <thead>
              <tr>
                <th scope="col">에이전트를 여럿 쓰면 생기는 일</th>
                <th scope="col">Garlic에서는</th>
              </tr>
            </thead>
            <tbody>
              {PROBLEMS.map(([before, after]) => (
                <tr key={before}>
                  <td>{before}</td>
                  <td>
                    <b>{after}</b>
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
          <div className="land-scope">
            <div className="sheet">
              <h3>Garlic이 맡는 것</h3>
              <p>결정, 규칙, 파트 간 약속 · AI 세팅 · 작업 기록 · 누가 어디를 고치는 중인지</p>
            </div>
            <div className="sheet muted-sheet">
              <h3>맡지 않는 것</h3>
              <p>코드와 디자인 파일(GitHub에 둬요) · 버그와 할 일 관리(GitHub 이슈) · 채팅</p>
            </div>
          </div>
        </section>

        <section className="land-cta" aria-labelledby="cta-title">
          <div>
            <h2 id="cta-title">프로젝트 하나 만들고 에이전트 하나 붙이는 데 5분쯤 걸려요</h2>
            <p>개인 계정은 구글로 들어가요. 회사 계정 연동은 준비 중이에요.</p>
          </div>
          <Link className="button lime large" to={start}>
            {account ? '내 프로젝트로' : '지금 시작하기'}
            <Icon name="arrow" size={18} />
          </Link>
        </section>
        <footer className="land-footer">
          <Link to={PATH.PRIVACY}>개인정보처리방침</Link>
        </footer>
      </main>
    </>
  );
}

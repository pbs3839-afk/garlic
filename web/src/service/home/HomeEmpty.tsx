import type { Overview, ProjectDetail } from '../data/api';
import { CopyButton } from '../parts/Copy';
import { Icon, type IconName } from '../parts/Icon';
import { Link, mcpAddress, projectPath } from '../app/router';

interface Step {
  done: boolean;
  title: string;
  text: string;
  to: string;
  action: string;
}

export function setupSteps(project: ProjectDetail, overview: Overview): Step[] {
  const key = project.key;
  return [
    {
      done: overview.connectedTokens > 0,
      title: '내 에이전트 붙이기',
      text: '에이전트에서 로그인을 시작하고, 열린 브라우저에서 "붙이기"를 누르면 돼요. 토큰은 복사하지 않아요.',
      to: projectPath(key, 'connect'),
      action: '에이전트 연결하기',
    },
    {
      done: overview.people + overview.invited > 1,
      title: '팀원 부르기',
      text: '승인할 사람과 자기 에이전트를 붙일 사람을 메일로 불러요.',
      to: projectPath(key, 'team'),
      action: '팀원 초대하기',
    },
    {
      done: overview.recent.length > 0 || overview.waiting.count > 0,
      title: '첫 제안 받기',
      text: '에이전트가 결정이나 규칙을 제안하면 승인에 떠요. 승인한 것만 팀의 에이전트가 따라요.',
      to: projectPath(key, 'review'),
      action: '승인 화면 보기',
    },
  ];
}

const PREVIEW: { icon: IconName; title: string; text: string }[] = [
  { icon: 'review', title: '검토를 기다리는 제안', text: '에이전트가 올린 결정, 규칙, 파트 간 약속. 한 건씩 승인하거나 반려해요.' },
  { icon: 'pencil', title: '지금 고치는 곳', text: '누구의 에이전트가 어느 파일을 고치는 중인지. 남의 에이전트는 그곳을 고치지 못해요.' },
  { icon: 'activity', title: '작업 기록', text: '에이전트가 일을 마치고 남긴 기록. 누구에게 무엇을 넘겼는지도 같이 적혀요.' },
];

export function HomeEmpty({ project, steps }: { project: ProjectDetail; steps: Step[] }) {
  const firstOpen = steps.findIndex((s) => !s.done);
  const done = steps.filter((s) => s.done).length;
  const address = mcpAddress(project.key);
  return (
    <>
      <section className="hero-card" aria-labelledby="setup-title">
        <div className="hero-card-text">
          <p className="hero-kicker">
            시작하기 {done}/{steps.length}
          </p>
          <h2 id="setup-title">에이전트를 붙이면 이 화면이 움직이기 시작해요</h2>
          <p>에이전트가 팀의 결정과 규칙을 읽고, 새로 정할 것은 제안으로 올려요. 사람이 승인한 것만 모두가 따라요.</p>
        </div>
        <ol className="hero-steps">
          {steps.map((step, index) => (
            <li key={step.title} className={step.done ? 'done' : index === firstOpen ? 'now' : ''}>
              <span className="hero-step-mark" aria-hidden="true">
                {step.done ? <Icon name="check" size={16} /> : index + 1}
              </span>
              <div>
                <b>
                  {step.title}
                  {step.done && <span className="sr-only"> (완료)</span>}
                </b>
                <p>{step.text}</p>
                {index === firstOpen ? (
                  <Link className="button lime" to={step.to}>
                    {step.action}
                    <Icon name="arrow" size={18} />
                  </Link>
                ) : (
                  !step.done && (
                    <Link className="hero-link" to={step.to}>
                      {step.action}
                    </Link>
                  )
                )}
              </div>
            </li>
          ))}
        </ol>
      </section>

      <h2 className="section-title">에이전트가 붙으면 여기에 보여요</h2>
      <div className="preview-grid">
        {PREVIEW.map((x) => (
          <div key={x.title} className="sheet ghost">
            <span className="tile-icon">
              <Icon name={x.icon} />
            </span>
            <b>{x.title}</b>
            <p>{x.text}</p>
          </div>
        ))}
      </div>

      <section className="sheet address" aria-labelledby="address-title">
        <div>
          <h2 id="address-title">이 프로젝트의 에이전트 주소</h2>
          <code>{address}</code>
        </div>
        <CopyButton text={address} />
      </section>
    </>
  );
}

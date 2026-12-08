import type { Overview } from '../data/api';

const DAY_NAME = ['일', '월', '화', '수', '목', '금', '토'];

/** 막대 아래와 표에 쓰는 짧은 날짜. 예: 11/18. day는 UTC 0시라서 UTC로 읽는다(한국에서는 그날 오전 9시부터 다음 날 오전 9시까지가 하루다). */
function shortDay(day: number) {
  const d = new Date(day);
  return `${d.getUTCMonth() + 1}/${d.getUTCDate()}`;
}

// 그림의 좌표. SVG의 viewBox 안의 값이라 CSS 토큰이 아니다. 화면에서는 너비에 맞춰 늘고 준다.
const W = 560;
const H = 170;
const LEFT = 28;
const BOTTOM = 24;
const TOP = 10;

/** 최근 14일의 작업 기록 수. 막대 하나가 하루다. 같은 값을 화면 읽기 프로그램용 표로도 둔다. */
export function HomeChart({ activity }: { activity: Overview['activity'] }) {
  const max = Math.max(1, ...activity.map((x) => x.count));
  const top = Math.max(4, Math.ceil(max / 2) * 2);
  const plotH = H - BOTTOM - TOP;
  const step = (W - LEFT) / activity.length;
  const total = activity.reduce((sum, x) => sum + x.count, 0);
  return (
    <figure className="chart">
      <svg viewBox={`0 0 ${W} ${H}`} role="img" aria-label={`최근 14일 작업 기록 ${total}건. 날짜별 수는 아래 표에 있어요.`}>
        {[0, top / 2, top].map((v) => {
          const y = TOP + plotH - (v / top) * plotH;
          return (
            <g key={v}>
              <line x1={LEFT} x2={W} y1={y} y2={y} className="chart-grid" />
              <text x={LEFT - 8} y={y + 4} className="chart-axis" textAnchor="end">
                {v}
              </text>
            </g>
          );
        })}
        {activity.map((x, index) => {
          // 0이 아닌 날은 아주 작아도 보이게 3만큼은 그린다.
          const barH = Math.max((x.count / top) * plotH, x.count > 0 ? 3 : 0);
          const cx = LEFT + step * index + step / 2;
          const today = index === activity.length - 1;
          return (
            <g key={x.day}>
              <rect
                x={cx - step * 0.28}
                y={TOP + plotH - barH}
                width={step * 0.56}
                height={barH}
                rx="4"
                className={today ? 'chart-bar today' : 'chart-bar'}
              />
              {(index % 2 === 1 || today) && (
                <text x={cx} y={H - 6} className="chart-axis" textAnchor="middle">
                  {today ? '오늘' : shortDay(x.day)}
                </text>
              )}
            </g>
          );
        })}
      </svg>
      <div className="sr-only">
        <table>
          <caption>날짜별 작업 기록 수</caption>
          <thead>
            <tr>
              <th scope="col">날짜</th>
              <th scope="col">기록</th>
            </tr>
          </thead>
          <tbody>
            {activity.map((x) => (
              <tr key={x.day}>
                <td>
                  {shortDay(x.day)}({DAY_NAME[new Date(x.day).getUTCDay()]})
                </td>
                <td>{x.count}건</td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
    </figure>
  );
}

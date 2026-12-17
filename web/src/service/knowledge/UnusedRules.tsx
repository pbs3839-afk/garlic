import type { UnusedRule } from '../data/api';
import { Callout } from '../parts/Feedback';

const DAY = 24 * 60 * 60 * 1000;

/**
 * 검사가 지키지 않는 글 규칙 가운데 60일 동안 작업 기록에 한 번도 적히지 않은 것. 글 규칙은 세션마다 토큰을 쓰니,
 * 더 필요 없으면 폐기하자고 물어요. 지울지는 사람이 고른 항목에서 정해요.
 */
export function UnusedRules({ rules, onPick, now }: { rules: UnusedRule[]; onPick: (id: number) => void; now: number }) {
  return (
    <Callout tone="warn" className="unused-rules">
      <b>60일 동안 작업 기록에 한 번도 나오지 않은 글 규칙이 {rules.length}건 있어요.</b> 아직 필요한지 보고, 필요 없으면
      폐기해 주세요. 글 규칙은 에이전트가 세션을 열 때마다 읽어요.
      <ul>
        {rules.map((rule) => (
          <li key={rule.id}>
            <button type="button" className="link-button" onClick={() => onPick(rule.id)}>
              항목(#{rule.id}) {rule.title}
            </button>{' '}
            ·{' '}
            {rule.lastUsedAt === null
              ? '승인한 뒤 한 번도 작업 기록에 나오지 않았어요.'
              : `마지막으로 작업 기록에 나온 지 ${Math.floor((now - rule.lastUsedAt) / DAY)}일 됐어요.`}
          </li>
        ))}
      </ul>
    </Callout>
  );
}

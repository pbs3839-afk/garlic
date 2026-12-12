import type { SlippedRule } from '../data/api';
import { Callout } from '../parts/Feedback';
import { GUARD_LABEL } from '../parts/Guard';

/**
 * 최근 30일 안에 같은 지적을 두 번 넘게 받은 규칙. 글로만 지키는 규칙이면 린트나 시험으로 바꾸자고, 이미 검사가 있으면
 * 그 검사가 실제로 도는지 보자고 알려요. 에이전트가 log_work의 slipped_ids로 남긴 기록을 세요.
 */
export function SlippedRules({ rules, onPick }: { rules: SlippedRule[]; onPick: (id: number) => void }) {
  return (
    <Callout tone="warn" className="slipped-rules">
      <b>같은 지적이 두 번 넘게 나온 규칙이 {rules.length}건 있어요.</b> 글로 두 번 말했으면 검사로 바꿀 때예요.
      <ul>
        {rules.map((rule) => (
          <li key={rule.id}>
            <button type="button" className="link-button" onClick={() => onPick(rule.id)}>
              항목(#{rule.id}) {rule.title}
            </button>{' '}
            · 30일 안에 {rule.slips}번 지적{' '}
            ·{' '}
            {rule.guard
              ? `${GUARD_LABEL[rule.guard.kind]} 검사가 있는데도 어겼어요. 그 검사가 실제로 도는지 확인해 주세요.`
              : '린트나 시험을 만들게 한 뒤, 고른 항목에서 지키는 것을 바꿔 주세요.'}
          </li>
        ))}
      </ul>
    </Callout>
  );
}

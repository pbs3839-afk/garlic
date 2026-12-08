import { Skeleton } from '../../common/labels';
import { ago } from '../../common/format';
import type { Weekly } from '../data/api';
import type { Loaded } from '../data/useLoad';
import { Card } from '../parts/Card';
import { Chip } from '../parts/Chips';
import { LoadError } from '../parts/Feedback';
import { NotOnServer } from '../parts/NotOnServer';
import { Undecided } from '../parts/Undecided';
import { Link, projectPath } from '../app/router';

/**
 * 이번 주 정리. 주간 요약, 오래된 항목 재확인, 어긋남 검사의 자리. 셋 다 기능 목록의 후보다.
 * 가짜: 숫자는 가짜 구현이 지금 있는 값으로 계산하고, 어긋남은 예시 한 건이다.
 * 서버에 아직 없어서 진짜 서버에서는 loaded가 null이고 "서버에 아직 없음"만 보인다.
 */
export function HomeWeekly({ projectKey, loaded }: { projectKey: string; loaded: Loaded<Weekly | null> | null }) {
  const now = Date.now();
  const w = loaded?.data;
  return (
    <Card
      className="weekly"
      headingId="weekly-title"
      title={
        <>
          이번 주 정리 <Chip>후보 기능</Chip>
        </>
      }
      aside={<span className="card-note">최근 7일</span>}
    >
      {loaded === null && <NotOnServer what="주간 요약, 오래된 항목 다시 보기, 어긋남 검사(FT-13~15, 후보)." />}
      {loaded?.loading && !w && <Skeleton rows={2} />}
      {loaded?.error && <LoadError message={loaded.error} onRetry={loaded.reload} />}
      {w && (
        <div className="weekly-grid">
          <div>
            <h3 className="detail-h">주간 요약</h3>
            <ul className="weekly-numbers">
              <li>
                <b>{w.approved}</b>건 승인
              </li>
              <li>
                <b>{w.rejected}</b>건 반려
              </li>
              <li>
                <b>{w.logs}</b>건 작업 기록
              </li>
              <li>
                <b>{w.handoffs}</b>건 넘김
              </li>
            </ul>
          </div>
          <div>
            <h3 className="detail-h">오래된 항목 다시 보기</h3>
            {w.stale.length === 0 ? (
              <p className="empty-line">3주 넘게 안 바뀐 항목이 없어요.</p>
            ) : (
              <ul className="plain-list">
                {w.stale.map((x) => (
                  <li key={x.id}>
                    <Link to={`${projectPath(projectKey, 'items')}?q=${encodeURIComponent(x.title)}`}>{x.title}</Link>
                    <span>{ago(now, x.updatedAt)}에 마지막으로 바뀜. 아직 맞는지 봐 주세요</span>
                  </li>
                ))}
              </ul>
            )}
          </div>
          <div>
            <h3 className="detail-h">어긋남 검사</h3>
            {w.drift.length === 0 ? (
              <p className="empty-line">승인한 규칙과 다르게 한 기록을 찾지 못했어요.</p>
            ) : (
              <ul className="plain-list">
                {w.drift.map((x) => (
                  <li key={x.itemId + x.logSummary}>
                    <b>
                      {x.logSummary} ↔ {x.itemTitle}
                    </b>
                    <span>{x.note}</span>
                  </li>
                ))}
              </ul>
            )}
          </div>
        </div>
      )}
      <Undecided n={19}>주간 요약, 오래된 항목 재확인, 어긋남 검사(FT-13~15)를 만들지와 기준(지금은 3주)</Undecided>
    </Card>
  );
}

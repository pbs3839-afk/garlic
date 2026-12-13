import { dateTime } from '../../common/format';
import { Skeleton, type Labels } from '../../common/labels';
import type { GuardKind, ItemDetail, ItemStatus, ProjectDetail } from '../data/api';
import { Chip, Kind, Status } from '../parts/Chips';
import { Callout, LoadError } from '../parts/Feedback';
import { ItemHistory } from '../parts/History';
import { Link, projectPath } from '../app/router';
import { GuardField } from './GuardField';

const STATUS_LABEL: Record<ItemStatus, string> = { valid: '따르는 중', review: '검토 중', retired: '폐기' };

interface KnowledgeDetailProps {
  project: ProjectDetail;
  labels: Labels;
  selected: number | null;
  detail: ItemDetail | null;
  error: string;
  canWrite: boolean;
  onBack: () => void;
  onRetire: (item: ItemDetail) => void;
  onGuard: (item: ItemDetail, kind: GuardKind | null, check: string) => Promise<void>;
}

export function KnowledgeDetail({ project, labels, selected, detail, error, canWrite, onBack, onRetire, onGuard }: KnowledgeDetailProps) {
  return (
    <section className="sheet item-detail" aria-label="고른 항목">
      <button type="button" className="back-link narrow-only" onClick={onBack}>
        ← 목록으로
      </button>
      {error ? (
        <LoadError message={error} />
      ) : !detail ? (
        selected === null ? (
          <p className="empty-line">왼쪽에서 하나를 골라 주세요.</p>
        ) : (
          <Skeleton rows={4} />
        )
      ) : (
        <>
          {detail.status === 'retired' && (
            <Callout tone="danger">
              폐기됐어요.{detail.replacedBy && ` 항목(#${detail.replacedBy.id})이 대신해요: ${detail.replacedBy.title}`}
            </Callout>
          )}
          <div className="detail-meta">
            <Kind kind={detail.kind}>{labels.kind(detail.kind)}</Kind>
            <Status on={detail.status === 'valid'}>{STATUS_LABEL[detail.status]}</Status>
            <span>항목(#{detail.id})</span>
          </div>
          <h2 className="detail-title">{detail.title}</h2>
          <p className="detail-summary">{detail.summary}</p>
          <dl className="facts-list">
            {detail.body && (
              <>
                <dt>본문</dt>
                <dd>{detail.body}</dd>
              </>
            )}
            {detail.reason && (
              <>
                <dt>이유</dt>
                <dd>{detail.reason}</dd>
              </>
            )}
            <dt>받는 파트</dt>
            <dd className="chips">
              {detail.roles.map((r) => (
                <Chip key={r}>{labels.role(r)}</Chip>
              ))}
            </dd>
            {detail.approvedBy && detail.approvedAt && (
              <>
                <dt>승인</dt>
                <dd>
                  {detail.approvedBy} · {dateTime(detail.approvedAt)}
                </dd>
              </>
            )}
            {detail.status === 'valid' && detail.approvedBy && (
              <GuardField detail={detail} canChange={canWrite} onSave={(kind, check) => onGuard(detail, kind, check)} />
            )}
            {detail.replaces && (
              <>
                <dt>대신한 것</dt>
                <dd>
                  항목(#{detail.replaces.id}) {detail.replaces.title}
                </dd>
              </>
            )}
          </dl>
          {detail.status === 'review' && (
            <Callout tone="warn">
              아직 검토 중이에요. <Link to={projectPath(project.key, 'review')}>승인에서 처리해 주세요</Link>
            </Callout>
          )}
          {canWrite && detail.status === 'valid' && (
            <div className="detail-actions">
              <button type="button" className="danger" onClick={() => onRetire(detail)}>
                폐기
              </button>
              <span className="row-meta">지우지 않아요. 폐기로 바꾸면 에이전트가 더 받지 않아요.</span>
            </div>
          )}
          <h3 className="detail-h">이력</h3>
          <ItemHistory history={detail.history} />
        </>
      )}
    </section>
  );
}

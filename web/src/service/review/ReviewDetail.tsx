import { useState, type Ref } from 'react';
import { ago, hoursBetween, waited } from '../../common/format';
import { Skeleton, type Labels } from '../../common/labels';
import type { GroupPick, ItemDetail, Recommendation, ReviewItem, SettingGroup, SettingUse } from '../data/api';
import { Chip, Kind } from '../parts/Chips';
import { Compare } from '../parts/Compare';
import { Callout, ErrorText } from '../parts/Feedback';
import { GUARD_LABEL, guardEffect } from '../parts/Guard';
import { ItemHistory } from '../parts/History';
import { Icon } from '../parts/Icon';
import { Undecided } from '../parts/Undecided';
import { SettingUseField } from '../settings/SettingUseField';

export type Mode = 'view' | 'reject' | 'edit';

// 이력을 받지 못했을 때 쓴다. 위의 Feedback import와 나중에 합친다.
import { LoadError } from '../parts/Feedback';

export function replacedAlready(item: ReviewItem) {
  return item.replaces !== null && item.replaces.status !== 'valid';
}

interface ReviewDetailProps {
  ref: Ref<HTMLElement>;
  item: ReviewItem;
  detail: ItemDetail | null;
  /** 이력을 받지 못했을 때 서버가 준 문장. 비어 있으면 받는 중이거나 받았다. */
  detailError: string;
  onRetryDetail: () => void;
  labels: Labels;
  conflictCount: number;
  mode: Mode;
  edit: { title: string; summary: string };
  busy: boolean;
  error: string;
  canDecide: boolean;
  /** AI 세팅을 승인할 때만 있어요. 필수와 선택, 묶음을 정해요. */
  settingUse: {
    groups: SettingGroup[];
    value: SettingUse;
    onChange: (use: SettingUse) => void;
    onCreateGroup: (label: string, pick: GroupPick) => Promise<number | null>;
  } | null;
  onBack: () => void;
  onMode: (mode: Mode) => void;
  onEdit: (edit: { title: string; summary: string }) => void;
  onStartEdit: () => void;
  onApprove: () => void;
  onReject: () => void;
  onSaveEdit: () => void;
}

export function ReviewDetail(props: ReviewDetailProps) {
  const { ref, item, detail, labels, conflictCount, mode, edit, busy, error, canDecide } = props;
  const now = Date.now();
  return (
    <section className="sheet review-detail" aria-label="고른 제안" ref={ref} tabIndex={-1}>
      <button type="button" className="back-link narrow-only" onClick={props.onBack}>
        ← 목록으로
      </button>
      <div className="detail-scroll">
        <div className="detail-meta">
          <Kind kind={item.kind}>{labels.kind(item.kind)}</Kind>
          {item.recommendation && <Chip className="recommended-chip">추천</Chip>}
          <span>항목(#{item.id})</span>
          <span>
            {item.author}의 {item.via === 'agent' ? '에이전트' : '손'}가 올림 · {waited(hoursBetween(item.createdAt, now))} 기다림
          </span>
        </div>

        {mode === 'edit' ? (
          <div className="edit-box">
            <label htmlFor="edit-title">제목</label>
            <input id="edit-title" type="text" value={edit.title} onChange={(e) => props.onEdit({ ...edit, title: e.target.value })} />
            <label htmlFor="edit-summary">요약</label>
            <textarea id="edit-summary" rows={3} value={edit.summary} onChange={(e) => props.onEdit({ ...edit, summary: e.target.value })} />
          </div>
        ) : (
          <>
            <h2 className="detail-title">{item.title}</h2>
            <p className="detail-summary">{item.summary}</p>
          </>
        )}

        {conflictCount > 1 && (
          <Callout tone="warn">
            같은 항목(#{item.replaces!.id})을 바꾸려는 제안이 {conflictCount}건이에요. 하나만 승인할 수 있고 나머지는 반려해야 해요.
          </Callout>
        )}
        {replacedAlready(item) && (
          <Callout tone="danger">
            바꾸려던 항목(#{item.replaces!.id})이 이미 다른 제안으로 바뀌었어요. 이 제안은 승인할 수 없어요. 반려해 주세요.
          </Callout>
        )}

        {item.replaces && (
          <Compare
            before={{ label: `지금 따르는 것 · 항목(#${item.replaces.id})`, title: item.replaces.title, text: item.replaces.summary }}
            after={{ label: '승인하면 · 이 제안', title: item.title, text: item.summary }}
          />
        )}

        {item.recommendation && <RecommendationFacts recommendation={item.recommendation} labels={labels} now={now} />}

        <dl className="facts-list">
          {item.body && (
            <>
              <dt>본문</dt>
              <dd>{item.body}</dd>
            </>
          )}
          {item.reason && (
            <>
              <dt>에이전트가 적은 이유</dt>
              <dd>{item.reason}</dd>
            </>
          )}
          {item.guard && (
            <>
              <dt>지키는 것 (에이전트 제안)</dt>
              <dd>
                {GUARD_LABEL[item.guard.kind]} · <code>{item.guard.check}</code>
                <span className="help guard-effect">
                  승인하면 이 표시도 믿어요. {guardEffect(item.guard)} 틀렸으면 승인한 뒤 팀 지식에서 바꿔 주세요.
                </span>
              </dd>
            </>
          )}
          <dt>받는 파트</dt>
          <dd className="chips">
            {item.roles.map((r) => (
              <Chip key={r}>{labels.role(r)}</Chip>
            ))}
          </dd>
        </dl>

        {mode === 'view' && props.settingUse && (
          <section className="setting-use-box" aria-label="승인하면 쓰는 방법">
            <h3 className="detail-h">승인하면</h3>
            <SettingUseField {...props.settingUse} busy={busy} />
          </section>
        )}

        <h3 className="detail-h">이력</h3>
        {detail ? (
          <ItemHistory history={detail.history} />
        ) : props.detailError ? (
          <LoadError message={props.detailError} onRetry={props.onRetryDetail} />
        ) : (
          <Skeleton rows={2} label="이력을 불러오는 중이에요" />
        )}
      </div>

      {mode === 'reject' && <RejectBox />}
      {mode === 'reject' && (
        // 서버의 반려 요청(ReviewStampRequest)에는 이유 칸이 없다. 적은 이유는 보내지 않는다고 진짜 화면에서도 알린다.
        <p className="help reject-unsaved">반려 이유는 아직 서버에 저장하지 않아요. 에이전트에게도 전해지지 않아요.</p>
      )}

      <ErrorText message={error} />

      {!canDecide && (
        <Callout tone="warn" className="readonly-bar">
          팀원 자리는 읽기만 해요. 승인과 반려는 승인자와 주인이 해요.
        </Callout>
      )}
      <div className="action-bar" hidden={!canDecide}>
        {mode === 'view' && (
          <>
            <button type="button" className="primary big" disabled={busy || replacedAlready(item)} onClick={props.onApprove}>
              <Icon name="check" size={18} />
              승인 <span className="kbd">A</span>
            </button>
            <button type="button" className="danger big" disabled={busy} onClick={() => props.onMode('reject')}>
              <Icon name="x" size={18} />
              반려 <span className="kbd">R</span>
            </button>
            <button type="button" className="ghost-button" disabled={busy} onClick={props.onStartEdit}>
              <Icon name="pencil" size={16} />
              고치기
            </button>
          </>
        )}
        {mode === 'reject' && (
          <>
            <button type="button" className="danger-fill big" disabled={busy} onClick={props.onReject}>
              반려하고 다음
            </button>
            <button type="button" className="ghost-button" onClick={() => props.onMode('view')}>
              그만두기
            </button>
          </>
        )}
        {mode === 'edit' && (
          <>
            <button type="button" className="primary big" disabled={busy} onClick={props.onSaveEdit}>
              고친 것 저장
            </button>
            <button type="button" className="ghost-button" onClick={() => props.onMode('view')}>
              그만두기
            </button>
          </>
        )}
      </div>
    </section>
  );
}

function RejectBox() {
  const [reason, setReason] = useState('');
  return (
    <div className="reject-box">
      <label htmlFor="reject-reason">반려 이유</label>
      <textarea
        id="reject-reason"
        rows={2}
        autoFocus
        value={reason}
        placeholder="예: 주문 목록만 예외를 두지 않는다. 20건을 유지한다."
        onChange={(e) => setReason(e.target.value)}
      />
      <p className="help">반려하면 이 제안은 폐기로 바뀌고 되살릴 수 없어요.</p>
      <Undecided n={16}>반려 이유를 서버에 남겨 에이전트에게 돌려줄지. 지금은 저장하지 않아요</Undecided>
    </div>
  );
}

/** 에이전트가 GitHub에서 찾아 추천한 세팅의 출처와 근거. 원문은 Garlic에 없고 링크로만 열어요. */
function RecommendationFacts({ recommendation: r, labels, now }: { recommendation: Recommendation; labels: Labels; now: number }) {
  return (
    <section className="recommendation-box" aria-label="추천 근거">
      <Callout tone="warn">
        바깥 저장소의 스킬이에요. Garlic은 원문을 붙이지 않았어요. 승인하기 전에 출처를 열어 원문을 읽어 주세요. 승인하기 전에는 아무 에이전트도 쓰지 않아요.
      </Callout>
      <dl className="facts-list">
        <dt>출처</dt>
        <dd>
          <a href={r.url} target="_blank" rel="noopener noreferrer">
            {r.repo}/{r.path}
          </a>
          <span className="muted small"> · 커밋 {r.commitSha.slice(0, 7)}에 고정</span>
        </dd>
        <dt>저장소</dt>
        <dd>
          별 {r.stars}개 · 라이선스 {r.license} · 마지막 커밋 {ago(now, r.pushedAt)}
        </dd>
        <dt>추천한 쪽</dt>
        <dd>
          {labels.role(r.role)} 파트 에이전트({r.tool})
        </dd>
      </dl>
    </section>
  );
}

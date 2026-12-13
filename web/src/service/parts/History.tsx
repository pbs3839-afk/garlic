import type { ReactNode } from 'react';
import { dateTime } from '../../common/format';
import { actor } from '../../common/labels';
import type { ItemChange } from '../data/api';

interface FeedRow {
  key: string | number;
  title: ReactNode;
  meta: ReactNode;
}

export function Feed({ rows, small }: { rows: FeedRow[]; small?: boolean }) {
  return (
    <ol className={small ? 'feed small' : 'feed'}>
      {rows.map((row) => (
        <li key={row.key}>
          <span className="feed-dot" aria-hidden="true" />
          <div>
            <b>{row.title}</b>
            <span className="row-meta">{row.meta}</span>
          </div>
        </li>
      ))}
    </ol>
  );
}

const CHANGE_DONE: Record<ItemChange['change'], string> = {
  create: '제안함',
  approve: '승인함',
  reject: '반려함',
  retire: '폐기함',
  edit: '고침',
  guard: '지키는 수단을 바꿈',
};

export function ItemHistory({ history }: { history: ItemChange[] }) {
  return (
    <Feed
      small
      rows={history.map((h, index) => ({
        key: index,
        title: `${actor(h.changedBy, h.via)}가 ${CHANGE_DONE[h.change]}`,
        meta: dateTime(h.changedAt),
      }))}
    />
  );
}

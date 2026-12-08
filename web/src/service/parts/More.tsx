import type { Paged } from '../../common/usePaged';

export function More<T>({ list }: { list: Paged<T> }) {
  const shown = list.items?.length ?? 0;
  if (list.items === null || shown >= list.total) return null;
  return (
    <p className="more">
      <button type="button" onClick={list.more} disabled={list.loadingMore}>
        {list.loadingMore ? '불러오는 중이에요' : `더 보기 (${list.total - shown}건 남음)`}
      </button>
    </p>
  );
}

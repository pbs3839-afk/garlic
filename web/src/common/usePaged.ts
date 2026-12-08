import { useCallback, useEffect, useRef, useState } from 'react';
import { messageOf, type Page } from '../service/data/api';

export interface Paged<T> {
  items: T[] | null;
  total: number;
  loading: boolean;
  loadingMore: boolean;
  error: string;
  reload: () => void;
  more: () => void;
}

export function usePaged<T extends { id: number }>(load: (offset: number) => Promise<Page<T>>): Paged<T> {
  const [items, setItems] = useState<T[] | null>(null);
  const [total, setTotal] = useState(0);
  const [loading, setLoading] = useState(true);
  const [loadingMore, setLoadingMore] = useState(false);
  const [error, setError] = useState('');
  const latest = useRef(0);

  const fetchFrom = useCallback(
    async (offset: number) => {
      const mine = ++latest.current;
      if (offset === 0) setLoading(true);
      else setLoadingMore(true);
      try {
        const page = await load(offset);
        if (mine !== latest.current) return;
        setTotal(page.total);
        setItems((before) => {
          if (offset === 0 || before === null) return page.items;
          const seen = new Set(before.map((x) => x.id));
          return [...before, ...page.items.filter((x) => !seen.has(x.id))];
        });
        setError('');
      } catch (problem) {
        if (mine !== latest.current) return;
        setError(messageOf(problem));
      } finally {
        if (mine === latest.current) {
          setLoading(false);
          setLoadingMore(false);
        }
      }
    },
    [load],
  );

  useEffect(() => {
    void fetchFrom(0);
  }, [fetchFrom]);

  const reload = useCallback(() => void fetchFrom(0), [fetchFrom]);
  const more = useCallback(() => void fetchFrom(items?.length ?? 0), [fetchFrom, items]);

  return { items, total, loading, loadingMore, error, reload, more };
}

export function useSettled(value: string, delayMs = 300): [string, (now: string) => void] {
  const [settled, setSettled] = useState(value);

  useEffect(() => {
    const timer = setTimeout(() => setSettled(value), delayMs);
    return () => clearTimeout(timer);
  }, [value, delayMs]);

  return [settled, setSettled];
}

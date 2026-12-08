import { useCallback, useEffect, useRef, useState } from 'react';
import { ApiError, messageOf } from './api';

export interface Loaded<T> {
  /** 받은 값. 처음 받기 전에는 undefined다. 다시 받는 동안에는 앞의 값을 그대로 둔다. */
  data: T | undefined;
  /** 서버가 준 문장. 문제가 없으면 빈 글이다. */
  error: string;
  /** 서버가 준 상태 코드. 404를 따로 그릴 때 쓴다. */
  status: number | null;
  loading: boolean;
  reload: () => void;
}

/**
 * 값 하나를 받아 쥔다. 나눠 받는 목록은 usePaged(../../usePaged.ts)를 쓴다.
 * 늦게 온 옛 답이 새 답을 덮어쓰지 않게, 마지막으로 보낸 요청의 답만 쓴다(usePaged와 같은 방식).
 */
export function useLoad<T>(load: () => Promise<T>, deps: readonly unknown[]): Loaded<T> {
  const [data, setData] = useState<T>();
  const [error, setError] = useState('');
  const [status, setStatus] = useState<number | null>(null);
  const [loading, setLoading] = useState(true);
  const [round, setRound] = useState(0);
  const latest = useRef(0);

  useEffect(() => {
    const mine = ++latest.current;
    setLoading(true);
    setError('');
    setStatus(null);
    load().then(
      (value) => {
        if (mine !== latest.current) return;
        setData(value);
        setLoading(false);
      },
      (problem: unknown) => {
        if (mine !== latest.current) return;
        setError(messageOf(problem));
        setStatus(problem instanceof ApiError ? problem.status : null);
        setLoading(false);
      },
    );
    // load는 deps가 바뀌거나 reload를 불렀을 때만 다시 부른다.
  }, [...deps, round]);

  const reload = useCallback(() => setRound((x) => x + 1), []);
  return { data, error, status, loading, reload };
}

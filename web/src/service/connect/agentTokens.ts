import type { Person } from '../data/api';

const WEEK = 7 * 24 * 3_600_000;

/** 에이전트 토큰을 일주일 넘게 쓰지 않았는지. 팀원과 에이전트 화면이 같은 기준으로 "오래 안 씀"을 보인다. */
export function unusedForAWeek(now: number, lastUsedAt: number): boolean {
  return now - lastUsedAt > WEEK;
}

/** 한 사람의 에이전트 토큰 가운데 가장 최근에 쓴 때. 토큰이 없으면 undefined, 쓴 적이 없으면 null. */
export function lastUsed(person: Person): number | null | undefined {
  if (person.tokens.length === 0) return undefined;
  const times = person.tokens.map((t) => t.lastUsedAt).filter((t): t is number => t !== null);
  return times.length === 0 ? null : Math.max(...times);
}

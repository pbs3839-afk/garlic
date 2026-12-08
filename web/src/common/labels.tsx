import type { Labeled } from '../service/data/api';

export function labelOf(list: Labeled[], key: string): string {
  return list.find((x) => x.key === key)?.label ?? key;
}

export interface Labels {
  kind: (key: string) => string;
  role: (key: string) => string;
}

export function labelsOf(lists: { roles: Labeled[]; kinds: Labeled[] }): Labels {
  return {
    kind: (key) => labelOf(lists.kinds, key),
    role: (key) => labelOf(lists.roles, key),
  };
}

export function actor(name: string, via: 'agent' | 'human'): string {
  return via === 'agent' ? `${name}의 에이전트` : name;
}

export function Skeleton({ rows = 3, label = '불러오는 중이에요' }: { rows?: number; label?: string }) {
  return (
    <div className="skeleton" role="status" aria-label={label}>
      {Array.from({ length: rows }, (_, index) => (
        <div key={index} />
      ))}
    </div>
  );
}

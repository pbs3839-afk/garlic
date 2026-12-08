import { useEffect, useLayoutEffect, useRef, type ReactNode } from 'react';
import { cameByNavigation } from '../app/router';

export interface PublicPageMeta {
  title: string;
  description: string;
}

export function PageTitle({ children, sub, focus = false }: { children: ReactNode; sub?: ReactNode; focus?: boolean }) {
  const ref = useRef<HTMLHeadingElement>(null);
  useLayoutEffect(() => {
    if (focus || cameByNavigation()) ref.current?.focus({ preventScroll: true });
  }, [focus]);
  return (
    <div className="page-head">
      <h1 ref={ref} tabIndex={-1}>
        {children}
      </h1>
      {sub && <p className="page-sub">{sub}</p>}
    </div>
  );
}

export function PageHead({ title, sub, children }: { title: ReactNode; sub?: ReactNode; children?: ReactNode }) {
  return (
    <div className="page-head-row">
      <PageTitle sub={sub}>{title}</PageTitle>
      {children}
    </div>
  );
}

export function documentTitle(title: string): string {
  return `${title} · Garlic`;
}

export function useDocumentTitle(title: string) {
  useEffect(() => {
    document.title = documentTitle(title);
  }, [title]);
}

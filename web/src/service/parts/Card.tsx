import type { HTMLAttributes, ReactNode } from 'react';

interface CardProps extends Omit<HTMLAttributes<HTMLElement>, 'title'> {
  /** section, aside, form 가운데 뜻에 맞는 것. */
  as?: 'section' | 'aside' | 'form' | 'div';
  title: ReactNode;
  /** 제목의 id. 주면 카드를 그 제목으로 부른다(aria-labelledby). */
  headingId?: string;
  /** 제목 옆의 회색 숫자. */
  count?: number;
  /** 제목 줄 오른쪽. "모두 보기" 링크(card-link)나 회색 글(card-note). */
  aside?: ReactNode;
  /** as="form"일 때 브라우저의 칸 검사를 끈다. 검사는 서버가 하고 그 문장을 보인다. */
  noValidate?: boolean;
  children?: ReactNode;
}

/** 흰 카드(sheet)와 제목 줄(card-head). 카드 안의 제목은 h2다. */
export function Card({ as: Tag = 'section', title, headingId, count, aside, className, children, ...rest }: CardProps) {
  return (
    <Tag className={className ? `sheet ${className}` : 'sheet'} aria-labelledby={headingId} {...rest}>
      <div className="card-head">
        <h2 id={headingId}>
          {title}
          {count !== undefined && <> <span className="head-count">{count}</span></>}
        </h2>
        {aside}
      </div>
      {children}
    </Tag>
  );
}

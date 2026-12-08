import type { FormEvent } from 'react';
import { Icon } from './Icon';

interface SearchBoxProps {
  id: string;
  /** 보이지 않는 라벨. 칸 안의 안내 글(placeholder)만으로는 라벨이 되지 않는다. */
  label: string;
  placeholder: string;
  value: string;
  onChange: (value: string) => void;
  /** 주면 이 칸이 혼자 찾기 폼이 된다. 주지 않으면 바깥 폼(거르기 줄)의 한 칸이다. */
  onSearch?: () => void;
}

/** 돋보기가 붙은 찾기 칸. 맨 위 줄, 팀 지식, 작업 기록이 같이 쓴다. */
export function SearchBox({ id, label, placeholder, value, onChange, onSearch }: SearchBoxProps) {
  const inner = (
    <>
      <Icon name="search" size={18} />
      <label className="sr-only" htmlFor={id}>
        {label}
      </label>
      <input id={id} type="search" value={value} placeholder={placeholder} onChange={(event) => onChange(event.target.value)} />
    </>
  );
  if (!onSearch) return <div className="searchbox">{inner}</div>;
  return (
    <form
      role="search"
      className="searchbox"
      onSubmit={(event: FormEvent) => {
        event.preventDefault();
        onSearch();
      }}
    >
      {inner}
    </form>
  );
}

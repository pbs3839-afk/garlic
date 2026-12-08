import { useEffect, useRef, useState, type ReactNode } from 'react';

interface MenuProps {
  label: ReactNode;
  className?: string;
  /** 메뉴 안의 내용. 링크를 누르면 닫히게 close를 넘긴다. */
  children: (close: () => void) => ReactNode;
}

/** 눌러서 여는 작은 메뉴. details를 써서 키보드와 화면 읽기 프로그램이 그대로 쓴다. Esc와 바깥 누르기로 닫는다. */
export function Menu({ label, className, children }: MenuProps) {
  const ref = useRef<HTMLDetailsElement>(null);
  const [open, setOpen] = useState(false);

  useEffect(() => {
    if (!open) return;
    function outside(event: PointerEvent) {
      if (ref.current && !ref.current.contains(event.target as Node)) ref.current.open = false;
    }
    function escape(event: KeyboardEvent) {
      if (event.key !== 'Escape' || !ref.current) return;
      ref.current.open = false;
      ref.current.querySelector('summary')?.focus();
    }
    document.addEventListener('pointerdown', outside);
    document.addEventListener('keydown', escape);
    return () => {
      document.removeEventListener('pointerdown', outside);
      document.removeEventListener('keydown', escape);
    };
  }, [open]);

  const close = () => {
    if (ref.current) ref.current.open = false;
  };

  return (
    <details ref={ref} className={`menu ${className ?? ''}`} onToggle={() => setOpen(ref.current?.open ?? false)}>
      <summary>{label}</summary>
      <div className="menu-body">{children(close)}</div>
    </details>
  );
}

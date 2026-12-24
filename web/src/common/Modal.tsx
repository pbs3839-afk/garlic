import { useEffect, useRef, type ReactNode, type RefObject } from 'react';

interface ModalProps {
  open: boolean;
  /** Esc로 닫았을 때도 불린다. */
  onClose: () => void;
  labelledBy: string;
  describedBy?: string;
  /** 열릴 때 포커스를 둘 곳. 없으면 창 안의 첫 칸이나 단추로 간다. */
  initialFocus?: RefObject<HTMLElement | null>;
  /** 창의 너비 같은 모양을 바꿀 때 쓴다. */
  className?: string;
  children: ReactNode;
}

/**
 * 갈 곳을 잃은 포커스를 창을 연 단추로 돌려준다. 그 단추가 꺼졌거나 사라졌으면 화면 제목으로 보낸다.
 * 포커스가 이미 다른 곳에 있으면 건드리지 않는다.
 */
function returnFocus(opener: Element | null) {
  if (!(opener instanceof HTMLElement) || document.activeElement !== document.body) return;
  opener.focus();
  if (document.activeElement !== opener) document.querySelector('h1')?.focus({ preventScroll: true });
}

/**
 * 브라우저의 dialog를 모달로 연다. 포커스를 창 안에 가두는 것과 Esc로 닫는 것은 브라우저가 한다.
 * 닫으면 열었던 단추로 포커스를 돌려주는 것도 브라우저가 하지만, 창을 통째로 떼거나 그 단추가 꺼지면
 * 돌려주지 못해서 그때는 여기서 한다.
 */
export function Modal({
  open,
  onClose,
  labelledBy,
  describedBy,
  initialFocus,
  className,
  children,
}: ModalProps) {
  const ref = useRef<HTMLDialogElement>(null);
  const opener = useRef<Element | null>(null);

  useEffect(() => {
    const dialog = ref.current;
    if (!dialog) return;
    if (open && !dialog.open) {
      opener.current = document.activeElement;
      dialog.showModal();
      initialFocus?.current?.focus();
    }
    if (!open) {
      if (dialog.open) dialog.close();
      returnFocus(opener.current);
      opener.current = null;
    }
  }, [open, initialFocus]);

  useEffect(() => () => returnFocus(opener.current), []);

  return (
    <dialog
      ref={ref}
      className={className}
      aria-labelledby={labelledBy}
      aria-describedby={describedBy}
      onClose={onClose}
    >
      {open ? children : null}
    </dialog>
  );
}

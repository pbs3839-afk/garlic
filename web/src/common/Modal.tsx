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
 * 브라우저의 dialog를 모달로 연다. 포커스를 창 안에 가두는 것, Esc로 닫는 것,
 * 닫으면 열었던 단추로 포커스를 돌려주는 것은 브라우저가 한다.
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

  useEffect(() => {
    const dialog = ref.current;
    if (!dialog) return;
    if (open && !dialog.open) {
      dialog.showModal();
      initialFocus?.current?.focus();
    }
    if (!open && dialog.open) dialog.close();
  }, [open, initialFocus]);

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

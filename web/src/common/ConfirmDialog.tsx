import { useRef } from 'react';
import { Modal } from './Modal';

export interface Question {
  heading: string;
  /** 무엇이 일어나는지와 되돌릴 수 있는지를 적은 문장. */
  text: string;
  /** 그대로 하는 단추에 적을 말. */
  yes: string;
}

interface ConfirmDialogProps {
  /** 물을 것. null이면 창이 닫혀 있다. */
  question: Question | null;
  onYes: () => void;
  onNo: () => void;
}

/** 되돌릴 수 없는 일을 하기 전에 한 번 묻는다. 열리면 포커스는 그만두기에 둔다. */
export function ConfirmDialog({ question, onYes, onNo }: ConfirmDialogProps) {
  const noButton = useRef<HTMLButtonElement>(null);

  return (
    <Modal
      open={question !== null}
      onClose={onNo}
      labelledBy="confirm-heading"
      describedBy="confirm-text"
      initialFocus={noButton}
    >
      {question && (
        <>
          <h2 id="confirm-heading">{question.heading}</h2>
          <p id="confirm-text">{question.text}</p>
          <div className="actions">
            <button className="danger" type="button" onClick={onYes}>
              {question.yes}
            </button>
            <button type="button" onClick={onNo} ref={noButton}>
              그만두기
            </button>
          </div>
        </>
      )}
    </Modal>
  );
}

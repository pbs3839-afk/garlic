import { useRef, useState } from 'react';

/** 클립보드에 넣는 단추. 막히면 글을 골라 두고 직접 복사하라고 알린다. */
export function CopyButton({ text, target, label = '복사' }: { text: string; target?: () => HTMLElement | null; label?: string }) {
  const [done, setDone] = useState('');
  async function copy() {
    try {
      await navigator.clipboard.writeText(text);
      setDone('복사했어요.');
    } catch {
      const element = target?.();
      if (element instanceof HTMLTextAreaElement || element instanceof HTMLInputElement) element.select();
      else if (element) window.getSelection()?.selectAllChildren(element);
      setDone('복사가 막혔어요. 골라 둔 글을 직접 복사해 주세요.');
    }
  }
  return (
    <span className="copy">
      <button type="button" onClick={copy}>
        {label}
      </button>
      <span role="status" className="copy-done">
        {done}
      </span>
    </span>
  );
}

/** 복사해 쓰는 글(명령, 설정 파일). 서버가 준 값도 글자로만 넣는다. */
export function CodeBlock({ code, label }: { code: string; label: string }) {
  const ref = useRef<HTMLPreElement>(null);
  return (
    <figure className="code">
      <figcaption>
        <span>{label}</span>
        <CopyButton text={code} target={() => ref.current} />
      </figcaption>
      <pre ref={ref} tabIndex={0} aria-label={label}>
        <code>{code}</code>
      </pre>
    </figure>
  );
}

import '@testing-library/jest-dom/vitest';
import { cleanup } from '@testing-library/react';
import { afterEach } from 'vitest';

afterEach(() => {
  cleanup();
});

// jsdom 31에는 dialog의 showModal과 close가 없다. 시험에 필요한 만큼만 채운다.
// 포커스를 가두는 것과 Esc로 닫는 것은 브라우저가 하는 일이라 여기서 시험하지 않는다.
if (typeof HTMLDialogElement.prototype.showModal !== 'function') {
  const before = new WeakMap<HTMLDialogElement, Element | null>();
  HTMLDialogElement.prototype.showModal = function showModal(this: HTMLDialogElement) {
    before.set(this, document.activeElement);
    this.setAttribute('open', '');
  };
  HTMLDialogElement.prototype.close = function close(this: HTMLDialogElement) {
    if (!this.hasAttribute('open')) return;
    this.removeAttribute('open');
    // 브라우저처럼 열기 직전의 포커스로 돌려준다.
    (before.get(this) as HTMLElement | null)?.focus();
    this.dispatchEvent(new Event('close'));
  };
}

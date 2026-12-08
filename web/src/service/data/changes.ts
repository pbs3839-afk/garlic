import { useEffect } from 'react';

// 화면들이 서로를 import하지 않고 알리는 일 두 가지. 브라우저 이벤트 하나씩으로만 이어진다.
// - 승인이나 반려처럼 프로젝트의 숫자를 바꾸는 일을 했다(틀의 옆 메뉴 숫자가 다시 받는다).
// - 서버가 401(login_required)로 답했다. 로그인이 끝났거나 풀렸다(ServiceApp이 계정을 비우고 로그인으로 보낸다).

const PROJECT_CHANGED = 'garlic:changed';
const LOGIN_REQUIRED = 'garlic:login-required';

function useWindowEvent(name: string, listener: () => void) {
  useEffect(() => {
    window.addEventListener(name, listener);
    return () => window.removeEventListener(name, listener);
  }, [name, listener]);
}

export function notifyProjectChanged() {
  window.dispatchEvent(new Event(PROJECT_CHANGED));
}

export function useOnProjectChanged(listener: () => void) {
  useWindowEvent(PROJECT_CHANGED, listener);
}

/** 진짜 구현이 어느 주소에서든 401을 받으면 부른다. */
export function notifyLoginRequired() {
  window.dispatchEvent(new Event(LOGIN_REQUIRED));
}

export function useOnLoginRequired(listener: () => void) {
  useWindowEvent(LOGIN_REQUIRED, listener);
}

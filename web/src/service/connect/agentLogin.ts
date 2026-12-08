// 에이전트 로그인의 동의 화면이 브라우저를 에이전트로 돌려보낼 때 쓰는 것.
import type { HostedService } from '../data/api';

/**
 * 옮겨 가도 되는 주소. 이 컴퓨터의 프로그램(localhost, 127.0.0.1, [::1])과 서버의 OAuthRules.HOSTED_REDIRECTS다.
 * 주소는 서버가 등록과 요청에서 확인한 값이지만, 화면이 옮겨 가기 전에 한 번 더 본다.
 */
const LOOPBACK = /^http:\/\/(localhost|127\.0\.0\.1|\[::1\])(:\d+)?\//;

export const HOSTED_REDIRECTS: Record<string, HostedService> = {
  'https://claude.ai/api/mcp/auth_callback': 'claude',
  'https://claude.com/api/mcp/auth_callback': 'claude',
  'https://www.cursor.com/agents/mcp/oauth/callback': 'cursor',
};

export function isLoopback(url: string): boolean {
  return LOOPBACK.test(url);
}

export function hostedServiceOf(url: string): HostedService | null {
  const callback = url.split('?')[0];
  return Object.hasOwn(HOSTED_REDIRECTS, callback) ? HOSTED_REDIRECTS[callback] : null;
}

export function canLeaveTo(url: string): boolean {
  return isLoopback(url) || hostedServiceOf(url) !== null;
}

/** 브라우저를 다른 주소로 옮긴다. jsdom에는 다른 곳으로 옮기는 기능이 없어서 시험은 이 객체의 assign을 바꿔 끼운다. */
export const browser = {
  assign(url: string) {
    window.location.assign(url);
  },
};

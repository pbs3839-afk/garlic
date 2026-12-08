import { describe, expect, test } from 'vitest';
import { canLeaveTo, hostedServiceOf, isLoopback } from './agentLogin';

// 동의 화면이 옮겨 가도 되는 주소인지. 이 컴퓨터의 프로그램(localhost, 127.0.0.1, [::1])의 http 주소만이다.

describe('옮겨 가도 되는 주소', () => {
  test('이 컴퓨터의 프로그램이면 된다', () => {
    expect(isLoopback('http://localhost:53682/callback?code=test-code')).toBe(true);
    expect(isLoopback('http://127.0.0.1/callback')).toBe(true);
    expect(isLoopback('http://[::1]:8080/callback')).toBe(true);
  });

  test('다른 곳이거나 이 컴퓨터처럼 보이게 꾸민 주소는 안 된다', () => {
    expect(isLoopback('https://evil.example/callback')).toBe(false);
    expect(isLoopback('https://localhost/callback')).toBe(false);
    expect(isLoopback('http://localhost.evil.example/callback')).toBe(false);
    expect(isLoopback('http://127.0.0.1.evil.example/callback')).toBe(false);
    expect(isLoopback('http://localhost@evil.example/callback')).toBe(false);
    expect(isLoopback('http://localhost:80@evil.example/')).toBe(false);
    expect(isLoopback('javascript:alert(1)//http://localhost/')).toBe(false);
    expect(isLoopback('http://localhost')).toBe(false);
  });

  test('이 컴퓨터 밖은 Claude와 Cursor 클라우드의 정해진 주소만 된다', () => {
    const cursor = 'https://www.cursor.com/agents/mcp/oauth/callback';
    const claude = 'https://claude.ai/api/mcp/auth_callback';
    expect(canLeaveTo(`${cursor}?code=test-code&state=s`)).toBe(true);
    expect(canLeaveTo(`${claude}?code=test-code&state=s`)).toBe(true);
    expect(canLeaveTo('https://claude.com/api/mcp/auth_callback?code=test-code')).toBe(true);
    expect(canLeaveTo('http://localhost:8787/callback?code=test-code')).toBe(true);
    expect(canLeaveTo(`${cursor}/x?code=test-code`)).toBe(false);
    expect(canLeaveTo(`${cursor}#code=test-code`)).toBe(false);
    expect(canLeaveTo('https://www.cursor.com.evil.example/agents/mcp/oauth/callback?code=x')).toBe(false);
    expect(canLeaveTo('https://claude.ai.evil.example/api/mcp/auth_callback?code=x')).toBe(false);
    expect(canLeaveTo('http://claude.ai/api/mcp/auth_callback?code=x')).toBe(false);
    expect(canLeaveTo('https://evil.example/callback')).toBe(false);
  });

  test('정해진 주소마다 어느 서비스인지 안다', () => {
    expect(hostedServiceOf('https://claude.ai/api/mcp/auth_callback?code=x')).toBe('claude');
    expect(hostedServiceOf('https://claude.com/api/mcp/auth_callback')).toBe('claude');
    expect(hostedServiceOf('https://www.cursor.com/agents/mcp/oauth/callback')).toBe('cursor');
    expect(hostedServiceOf('http://localhost:8787/callback')).toBeNull();
    expect(hostedServiceOf('https://claude.ai/api/mcp/auth_callback/')).toBeNull();
  });
});

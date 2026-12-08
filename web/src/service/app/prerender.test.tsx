import { act, screen, within } from '@testing-library/react';
import { readFileSync } from 'node:fs';
import { resolve } from 'node:path';
import { StrictMode } from 'react';
import { hydrateRoot, type Root } from 'react-dom/client';
import { afterEach, describe, expect, test, vi } from 'vitest';
import { createServiceMock } from '../data/mock';
import { documentTitle } from '../parts/Page';
import { ORIGIN_PLACEHOLDER, PAGES, prerender, renderBody } from './prerender';
import { ServiceApp } from './ServiceApp';

const TEMPLATE = readFileSync(resolve(import.meta.dirname, '../../../service.html'), 'utf8');
const ROUTES = readFileSync(resolve(import.meta.dirname, '../../../../deploy/nginx/templates/routes.conf.template'), 'utf8');

const page = (path: string) => PAGES.find((p) => p.path === path)!;

let mounted: Root | null = null;
let container: HTMLElement | null = null;

afterEach(() => {
  act(() => mounted?.unmount());
  container?.remove();
  mounted = null;
  container = null;
});

describe('미리 그린 화면', () => {
  test('첫 화면은 제목, 설명, 공유 정보와 본문 글을 HTML에 담는다', () => {
    const html = prerender(TEMPLATE, page('/'));
    expect(html).toContain('<title>AI 에이전트는 제안하고 사람이 정해요 · Garlic</title>');
    expect(html).toMatch(/<meta name="description" content="Claude Code, Codex 같은 AI 에이전트 여럿과 일하는 팀을 위한 MCP 서버예요\. [^"]+">/);
    expect(html).toContain(`<link rel="canonical" href="${ORIGIN_PLACEHOLDER}/">`);
    expect(html).toContain(`<meta property="og:url" content="${ORIGIN_PLACEHOLDER}/">`);
    expect(html).toMatch(new RegExp(`<meta property="og:image" content="${ORIGIN_PLACEHOLDER}/[^"]*icon-512[^"]*\\.png">`));
    expect(html).toContain('<meta name="twitter:card" content="summary">');
    expect(html).toContain('<html lang="ko">');
    expect(html).not.toContain('<title>Garlic</title>');
    expect(html).not.toContain('<div id="root"></div>');
    expect(html).toContain('사람이 승인한 것만 모든 에이전트가 따라요.');
  });

  test('방침은 자기 주소와 제목으로 본문 글을 담는다', () => {
    const html = prerender(TEMPLATE, page('/privacy'));
    expect(html).toContain('<title>개인정보처리방침 · Garlic</title>');
    expect(html).toContain(`<link rel="canonical" href="${ORIGIN_PLACEHOLDER}/privacy">`);
    expect(html).toMatch(/<meta name="description" content="Garlic이 받는 개인정보와 서버 로그, [^"]+">/);
    expect(html).toContain('지운 뒤에도 매일 만드는 백업 파일에 최대 14일 남았다가 지워져요.');
  });

  test('로그인 상태와 가짜 화면 도구 없이 로그인 전의 모습으로 그린다', () => {
    const body = renderBody(page('/'));
    expect(body).toContain('>로그인</a>');
    expect(body).toContain('시작하기');
    expect(body).not.toContain('내 프로젝트로');
    expect(body).not.toContain('class="undecided"');
  });

  test('틀에 바꿀 자리가 없으면 멈춘다', () => {
    expect(() => prerender('<html><body></body></html>', page('/'))).toThrow('service.html에 <title>Garlic</title>가 한 번 있어야 한다');
  });

  test.each(PAGES.map((p) => p.path))('%s에 브라우저가 오류 없이 붙고 글이 그대로 남는다', async (path) => {
    const target = page(path);
    window.history.replaceState(null, '', path);
    container = document.createElement('div');
    container.innerHTML = renderBody(target);
    document.body.append(container);
    const heading = container.querySelector('h1');
    const problems: unknown[] = [];
    const consoleError = vi.spyOn(console, 'error').mockImplementation((...args: unknown[]) => problems.push(args));

    await act(async () => {
      mounted = hydrateRoot(
        container!,
        <StrictMode>
          <ServiceApp api={createServiceMock({ scenario: 'new', delayMs: 0 })} />
        </StrictMode>,
        { onRecoverableError: (error) => problems.push(error) },
      );
    });

    expect(problems).toEqual([]);
    expect(container.querySelector('h1')).toBe(heading);
    expect(within(container).getByRole('heading', { level: 1 })).toBeInTheDocument();
    expect(document.title).toBe(documentTitle(target.meta.title));
    consoleError.mockRestore();
    expect(screen.queryByText('계정을 확인하는 중이에요')).not.toBeInTheDocument();
  });

  test('Nginx가 미리 그린 파일을 그 주소에 주고, 자리표시 주소를 배포한 도메인으로 바꾼다', () => {
    for (const { path, file } of PAGES) {
      const block = new RegExp(`^location = ${path.replace('/', '\\/')} \\{\\n([\\s\\S]*?)^\\}`, 'm').exec(ROUTES);
      expect(block, path).not.toBeNull();
      expect(block![1]).toContain(`try_files /${file} =404;`);
      expect(block![1]).toContain(`sub_filter '${ORIGIN_PLACEHOLDER}' 'https://\${GARLIC_DOMAIN}';`);
      expect(block![1]).toContain('sub_filter_once off;');
    }
  });
});

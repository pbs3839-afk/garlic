import { useSyncExternalStore, type AnchorHTMLAttributes, type MouseEvent } from 'react';
import type { Account } from '../data/api';


export type ProjectTab = 'home' | 'tasks' | 'connect' | 'review' | 'items' | 'logs' | 'skills' | 'team' | 'settings';

export type Route =
  | { name: 'landing' }
  | { name: 'login'; next: string | null; refused: boolean }
  | { name: 'start'; next: string | null }
  | { name: 'new'; space: string | null }
  | { name: 'projects'; closed: string | null }
  | { name: 'invite' }
  | { name: 'connectAgent'; request: string | null }
  | { name: 'privacy' }
  | { name: 'project'; key: string; tab: ProjectTab }
  | { name: 'notFound' };

/** 화면 주소. Link, navigate, withNext에는 주소를 글자로 적지 않고 이 값을 쓴다. 값이 들어가는 주소는 아래 함수를 쓴다. */
export const PATH = {
  LANDING: '/',
  LOGIN: '/login',
  START: '/start',
  NEW: '/new',
  PROJECTS: '/projects',
  INVITE: '/invite',
  PRIVACY: '/privacy',
  CONNECT_AGENT: '/connect-agent',
} as const;

const BASE = (import.meta.env.VITE_ROUTE_BASE ?? '').replace(/\/+$/, '');

export function href(to: string): string {
  return BASE + to;
}

export function currentPath(): string {
  const path = window.location.pathname;
  const inner = BASE && (path === BASE || path.startsWith(BASE + '/')) ? path.slice(BASE.length) || '/' : path;
  return inner + window.location.search;
}

const TABS: ProjectTab[] = ['tasks', 'connect', 'review', 'items', 'logs', 'skills', 'team', 'settings'];

/**
 * 로그인한 뒤 돌아갈 주소. 서버의 LoginPages.safeNext와 같은 규칙으로 거른다.
 * 이 사이트 안의 주소만 받는다. 제어 문자나 "/%09/evil.example"처럼 풀면 다른 사이트가 되는 값은 버린다.
 */
export function safeNext(value: string | null): string | null {
  if (
    value === null ||
    value.length === 0 ||
    value.length > 300 ||
    !value.startsWith('/') ||
    value.includes('//') ||
    value.includes('\\') ||
    !/^[A-Za-z0-9/_.~?=&%-]*$/.test(value) ||
    value.includes('/.') ||
    !safeEscapes(value)
  ) {
    return null;
  }
  if (typeof window === 'undefined') return value;
  try {
    const origin = window.location.origin;
    if (new URL(value, origin).origin !== origin) return null;
  } catch {
    return null;
  }
  return value;
}

/** %XX가 제대로 된 16진수이고, 제어 문자, ".", "/", "\\"를 숨기지 않았는지 본다. */
function safeEscapes(value: string): boolean {
  for (let at = value.indexOf('%'); at >= 0; at = value.indexOf('%', at + 1)) {
    const hex = value.slice(at + 1, at + 3);
    if (!/^[0-9A-Fa-f]{2}$/.test(hex)) return false;
    const code = parseInt(hex, 16);
    if (code < 0x20 || code === 0x7f || code === 0x2e || code === 0x2f || code === 0x5c) return false;
  }
  return true;
}

export function parse(fullPathname: string, search: string): Route {
  const query = new URLSearchParams(search);
  const pathname =
    BASE && (fullPathname === BASE || fullPathname.startsWith(BASE + '/')) ? fullPathname.slice(BASE.length) || '/' : fullPathname;
  const path = pathname.length > 1 ? pathname.replace(/\/+$/, '') : pathname;
  if (path === PATH.LANDING || path === '') return { name: 'landing' };
  if (path === PATH.LOGIN) return { name: 'login', next: safeNext(query.get('next')), refused: query.has('refused') };
  if (path === PATH.START) return { name: 'start', next: safeNext(query.get('next')) };
  if (path === PATH.NEW) return { name: 'new', space: query.get('space') };
  if (path === PATH.PROJECTS) return { name: 'projects', closed: query.get('closed') };
  if (path === PATH.INVITE) return { name: 'invite' };
  if (path === PATH.PRIVACY) return { name: 'privacy' };
  if (path === PATH.CONNECT_AGENT) return { name: 'connectAgent', request: query.get('request') || null };
  const project = /^\/p\/([^/]+)(?:\/([^/]+))?$/.exec(path);
  if (project) {
    let key: string;
    try {
      key = decodeURIComponent(project[1]);
    } catch {
      // "/p/%E0"처럼 풀 수 없는 주소다. 그리는 중에 던지면 화면이 하얗게 되니 없는 주소로 본다.
      return { name: 'notFound' };
    }
    const tab = project[2];
    if (tab === undefined) return { name: 'project', key, tab: 'home' };
    if ((TABS as string[]).includes(tab)) return { name: 'project', key, tab: tab as ProjectTab };
  }
  return { name: 'notFound' };
}

export function projectPath(key: string, tab: ProjectTab = 'home'): string {
  const base = `/p/${encodeURIComponent(key)}`;
  return tab === 'home' ? base : `${base}/${tab}`;
}

/** 승인 화면에서 그 제안 하나를 바로 여는 주소. */
export function reviewPath(key: string, itemId: number): string {
  return `${projectPath(key, 'review')}?item=${itemId}`;
}

export function landingFor(account: Account, next: string | null): string {
  if (next) return next;
  const open = account.projects.filter((p) => !p.closed);
  if (open.length === 0) return PATH.NEW;
  return open.length === 1 ? projectPath(open[0].key) : PATH.PROJECTS;
}

/** 프로젝트를 닫은 뒤 돌아가는 내 프로젝트 목록. 닫은 프로젝트를 알린다. */
export function closedProjectsPath(key: string): string {
  return `${PATH.PROJECTS}?closed=${encodeURIComponent(key)}`;
}

export function mcpAddress(key: string): string {
  return `${window.location.origin}/p/${key}/mcp`;
}

export function withNext(path: string, next: string | null): string {
  return next ? `${path}?next=${encodeURIComponent(next)}` : path;
}

const listeners = new Set<() => void>();
let navigated = false;

function notify() {
  navigated = true;
  for (const listener of listeners) listener();
}

if (typeof window !== 'undefined') window.addEventListener('popstate', notify);

export function navigate(to: string, options: { replace?: boolean } = {}) {
  if (options.replace) window.history.replaceState(null, '', href(to));
  else window.history.pushState(null, '', href(to));
  window.scrollTo?.(0, 0);
  notify();
}

export function cameByNavigation(): boolean {
  return navigated;
}

function subscribe(listener: () => void) {
  listeners.add(listener);
  return () => listeners.delete(listener);
}

const snapshot = () => window.location.pathname + window.location.search;

function useLocation(): string {
  return useSyncExternalStore(subscribe, snapshot, snapshot);
}

export function useRoute(): Route {
  useLocation();
  return parse(window.location.pathname, window.location.search);
}

/** 지금 주소의 검색 값 하나. 주소가 바뀌면(같은 화면 안에서도) 다시 그린다. */
export function useSearchParam(name: string): string | null {
  useLocation();
  return new URLSearchParams(window.location.search).get(name);
}

/** 지금 주소의 검색 값 하나만 바꾼다. null이면 뺀다. 방문 기록을 늘리지 않고 화면도 위로 올리지 않는다. */
export function replaceSearchParam(name: string, value: string | null) {
  const query = new URLSearchParams(window.location.search);
  if (value === null) query.delete(name);
  else query.set(name, value);
  const search = query.toString();
  window.history.replaceState(null, '', window.location.pathname + (search ? `?${search}` : ''));
  notify();
}

interface LinkProps extends AnchorHTMLAttributes<HTMLAnchorElement> {
  to: string;
}

export function Link({ to, onClick, ...rest }: LinkProps) {
  function click(event: MouseEvent<HTMLAnchorElement>) {
    onClick?.(event);
    if (event.defaultPrevented || event.button !== 0) return;
    if (event.metaKey || event.ctrlKey || event.shiftKey || event.altKey) return;
    event.preventDefault();
    navigate(to);
  }
  return <a href={href(to)} onClick={click} {...rest} />;
}

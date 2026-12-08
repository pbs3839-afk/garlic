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

export function safeNext(value: string | null): string | null {
  if (value === null || !value.startsWith('/') || value.startsWith('//') || value.includes('\\')) return null;
  return value;
}

export function parse(fullPathname: string, search: string): Route {
  const query = new URLSearchParams(search);
  const pathname =
    BASE && (fullPathname === BASE || fullPathname.startsWith(BASE + '/')) ? fullPathname.slice(BASE.length) || '/' : fullPathname;
  const path = pathname.length > 1 ? pathname.replace(/\/+$/, '') : pathname;
  if (path === '/' || path === '') return { name: 'landing' };
  if (path === '/login') return { name: 'login', next: safeNext(query.get('next')), refused: query.has('refused') };
  if (path === '/start') return { name: 'start', next: safeNext(query.get('next')) };
  if (path === '/new') return { name: 'new', space: query.get('space') };
  if (path === '/projects') return { name: 'projects', closed: query.get('closed') };
  if (path === '/invite') return { name: 'invite' };
  if (path === '/privacy') return { name: 'privacy' };
  if (path === '/connect-agent') return { name: 'connectAgent', request: query.get('request') || null };
  const project = /^\/p\/([^/]+)(?:\/([^/]+))?$/.exec(path);
  if (project) {
    const key = decodeURIComponent(project[1]);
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

export function landingFor(account: Account, next: string | null): string {
  if (next) return next;
  const open = account.projects.filter((p) => !p.closed);
  if (open.length === 0) return '/new';
  return open.length === 1 ? projectPath(open[0].key) : '/projects';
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

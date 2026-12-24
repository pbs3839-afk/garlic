import type { ContextType, ReactElement } from 'react';
import { renderToString } from 'react-dom/server';
import { createHttpServiceApi } from '../data/http';
import { ServiceContext } from '../data/context';
import { PATH } from './router';
import { Landing, LANDING_PAGE } from '../login/Landing';
import shareImage from '../parts/brand/icon-512.png';
import { documentTitle, type PublicPageMeta } from '../parts/Page';
import { Privacy, PRIVACY_PAGE } from '../privacy/Privacy';

export const ORIGIN_PLACEHOLDER = 'https://garlic-origin.invalid';

export const SHARE_IMAGE = shareImage;

export interface PrerenderedPage {
  path: string;
  file: string;
  meta: PublicPageMeta;
  element: ReactElement;
}

export const PAGES: PrerenderedPage[] = [
  { path: PATH.LANDING, file: 'landing.html', meta: LANDING_PAGE, element: <Landing /> },
  { path: PATH.PRIVACY, file: 'privacy.html', meta: PRIVACY_PAGE, element: <Privacy /> },
];

const beforeAccount: NonNullable<ContextType<typeof ServiceContext>> = {
  api: createHttpServiceApi(),
  account: undefined,
  refreshAccount: async () => null,
  setAccount: () => {},
  notes: false,
};

export function renderBody(page: PrerenderedPage): string {
  return renderToString(<ServiceContext.Provider value={beforeAccount}>{page.element}</ServiceContext.Provider>);
}

function escapeAttribute(value: string): string {
  return value.replaceAll('&', '&amp;').replaceAll('"', '&quot;').replaceAll('<', '&lt;').replaceAll('>', '&gt;');
}

function head(page: PrerenderedPage): string {
  const title = escapeAttribute(documentTitle(page.meta.title));
  const description = escapeAttribute(page.meta.description);
  const url = ORIGIN_PLACEHOLDER + page.path;
  return [
    `<title>${title}</title>`,
    `<meta name="description" content="${description}">`,
    `<link rel="canonical" href="${url}">`,
    '<meta property="og:type" content="website">',
    '<meta property="og:site_name" content="Garlic">',
    '<meta property="og:locale" content="ko_KR">',
    `<meta property="og:title" content="${title}">`,
    `<meta property="og:description" content="${description}">`,
    `<meta property="og:url" content="${url}">`,
    `<meta property="og:image" content="${ORIGIN_PLACEHOLDER}${SHARE_IMAGE}">`,
    '<meta name="twitter:card" content="summary">',
  ].join('\n    ');
}

function replaceOnce(html: string, marker: string, replacement: string): string {
  if (html.split(marker).length !== 2) throw new Error(`service.html에 ${marker}가 한 번 있어야 한다`);
  return html.replace(marker, () => replacement);
}

export function prerender(template: string, page: PrerenderedPage): string {
  const withHead = replaceOnce(template, '<title>Garlic</title>', head(page));
  return replaceOnce(withHead, '<div id="root"></div>', `<div id="root">${renderBody(page)}</div>`);
}

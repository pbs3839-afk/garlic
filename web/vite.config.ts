import react from '@vitejs/plugin-react';
import { existsSync } from 'node:fs';
import { readFile, writeFile } from 'node:fs/promises';
import { resolve } from 'node:path';
import { pathToFileURL } from 'node:url';
import type { Plugin, ViteBuilder } from 'vite';
import { defineConfig } from 'vitest/config';

const SERVICE_BASE = '/admin-app/';
const PRERENDER_OUT = 'dist-prerender';

async function buildWithPrerenderedPages(builder: ViteBuilder) {
  await builder.build(builder.environments.client);
  await builder.build(builder.environments.ssr);
  const root = builder.config.root;
  const outDir = resolve(root, builder.environments.client.config.build.outDir);
  const entry = pathToFileURL(resolve(root, PRERENDER_OUT, 'prerender.js')).href;
  const { PAGES, SHARE_IMAGE, prerender } = (await import(entry)) as typeof import('./src/service/app/prerender');
  if (!SHARE_IMAGE.startsWith(SERVICE_BASE) || !existsSync(resolve(outDir, SHARE_IMAGE.slice(SERVICE_BASE.length)))) {
    throw new Error(`공유 그림 ${SHARE_IMAGE}이 ${outDir}에 없다. service.html이 그 그림을 가리키는지 본다.`);
  }
  const template = await readFile(resolve(outDir, 'service.html'), 'utf8');
  for (const page of PAGES) await writeFile(resolve(outDir, page.file), prerender(template, page));
}

const SERVICE_PAGE =
  /^\/(?:|login|start|new|projects|invite|connect-agent|privacy|p\/[^/?#]+(?:\/(?:tasks|connect|review|items|logs|skills|team|settings))?)\/?(?:\?.*)?$/;

function servicePages(): Plugin {
  return {
    name: 'garlic-service-pages',
    configureServer(server) {
      server.middlewares.use((req, _res, next) => {
        if (req.url && SERVICE_PAGE.test(req.url)) req.url = '/admin-app/service.html';
        next();
      });
    },
  };
}

const PREVIEW_BASE = '/preview';

function previewSite(): Plugin {
  return {
    name: 'garlic-preview-site',
    enforce: 'post',
    transformIndexHtml(html) {
      return html.replace('<meta charset="utf-8">', '<meta charset="utf-8">\n    <meta name="robots" content="noindex, nofollow">');
    },
    generateBundle(_options, bundle) {
      for (const file of Object.values(bundle)) {
        if (file.fileName === 'service.html') file.fileName = 'index.html';
      }
    },
  };
}

export default defineConfig(({ mode }) =>
  mode === 'site'
    ? {
        base: `${PREVIEW_BASE}/`,
        plugins: [react(), previewSite()],
        define: {
          'import.meta.env.VITE_API': JSON.stringify('mock'),
          'import.meta.env.VITE_ROUTE_BASE': JSON.stringify(PREVIEW_BASE),
        },
        build: {
          outDir: 'dist-preview',
          emptyOutDir: true,
          assetsInlineLimit: 0,
          rollupOptions: { input: 'service.html' },
        },
      }
    : {
        base: SERVICE_BASE,
        plugins: [react(), servicePages()],
        define: { 'import.meta.env.VITE_API': JSON.stringify(mode === 'mock' ? 'mock' : (process.env.VITE_API ?? '')) },
        build: {
          rollupOptions: { input: 'service.html' },
          assetsInlineLimit: 0,
        },
        environments: {
          ssr: {
            build: {
              outDir: PRERENDER_OUT,
              emptyOutDir: true,
              rollupOptions: { input: { prerender: 'src/service/app/prerender.tsx' } },
            },
          },
        },
        builder: { buildApp: buildWithPrerenderedPages },
        server: {
          proxy: Object.fromEntries(
            ['^/api/', '^/auth/', '^/invite/.+', '^/oauth/', '^/\\.well-known/', '^/p/[^/]+/mcp'].map((path) => [path, process.env.GARLIC_DEV_SERVER ?? 'http://localhost:8080']),
          ),
        },
        test: {
          environment: 'jsdom',
          setupFiles: ['./src/test/setup.ts'],
          restoreMocks: true,
          unstubEnvs: true,
        },
      },
);

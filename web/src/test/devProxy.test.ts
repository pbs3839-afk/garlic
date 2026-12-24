import type { UserConfig } from 'vite';
import { describe, expect, test, vi } from 'vitest';
import config from '../../vite.config';

async function targets() {
  const { server } = (await config({ command: 'serve', mode: 'development' })) as UserConfig;
  return [...new Set(Object.values(server?.proxy ?? {}))];
}

describe('개발 서버가 넘기는 곳', () => {
  test('훅이 쓰는 GARLIC_SERVER에 운영 주소가 있어도 이 컴퓨터의 서버로 넘긴다', async () => {
    vi.stubEnv('GARLIC_SERVER', 'https://garlic.example.com');
    vi.stubEnv('GARLIC_DEV_SERVER', undefined);
    expect(await targets()).toEqual(['http://localhost:8080']);
  });

  test('GARLIC_DEV_SERVER로 바꾼다', async () => {
    vi.stubEnv('GARLIC_DEV_SERVER', 'http://localhost:18080');
    expect(await targets()).toEqual(['http://localhost:18080']);
  });
});

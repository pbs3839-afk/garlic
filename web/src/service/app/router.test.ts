import { readdirSync, readFileSync, statSync } from 'node:fs';
import { dirname, join, resolve } from 'node:path';
import { fileURLToPath } from 'node:url';
import { describe, expect, test } from 'vitest';
import type { Account } from '../data/api';
import { closedProjectsPath, landingFor, parse, safeNext } from './router';


describe('주소 읽기', () => {
  test('화면 주소를 화면 이름으로 읽는다', () => {
    expect(parse('/', '')).toEqual({ name: 'landing' });
    expect(parse('/new', '?space=s-1')).toEqual({ name: 'new', space: 's-1' });
    expect(parse('/p/game', '')).toEqual({ name: 'project', key: 'game', tab: 'home' });
    expect(parse('/p/game/connect/', '')).toEqual({ name: 'project', key: 'game', tab: 'connect' });
    expect(parse('/invite', '')).toEqual({ name: 'invite' });
    expect(parse('/connect-agent', '?request=abc-123')).toEqual({ name: 'connectAgent', request: 'abc-123' });
    expect(parse('/connect-agent', '')).toEqual({ name: 'connectAgent', request: null });
    expect(parse('/login', '?next=%2Fp%2Fgame')).toEqual({ name: 'login', next: '/p/game', refused: false });
    expect(parse('/login', '?refused=1')).toEqual({ name: 'login', next: null, refused: true });
  });

  test('승인 페이지의 주소(/p/{키}/admin)는 서비스 화면이 아니다', () => {
    expect(parse('/p/game/admin', '')).toEqual({ name: 'notFound' });
  });

  test('로그인 뒤에 다른 사이트로 보내는 주소는 받지 않는다', () => {
    expect(safeNext('/p/game')).toBe('/p/game');
    expect(safeNext('//evil.example')).toBeNull();
    expect(safeNext('https://evil.example')).toBeNull();
    expect(safeNext('/\\evil.example')).toBeNull();
  });

  test('풀면 다른 사이트가 되는 주소와 제어 문자는 서버처럼 버린다', () => {
    // "/%09/evil.example"은 URL로 풀면 탭이 빠져 "//evil.example"이 된다.
    expect(safeNext('/%09/evil.example')).toBeNull();
    expect(safeNext('/\t/evil.example')).toBeNull();
    expect(safeNext('/%2F/evil.example')).toBeNull();
    expect(safeNext('/%2e%2e/login')).toBeNull();
    expect(safeNext('/../login')).toBeNull();
    expect(safeNext('/p/%zz')).toBeNull();
    expect(safeNext('/p/game%')).toBeNull();
    expect(safeNext('/' + 'a'.repeat(300))).toBeNull();
    expect(safeNext('/p/game/review?q=%EB%AA%A9%EB%A1%9D')).toBe('/p/game/review?q=%EB%AA%A9%EB%A1%9D');
  });

  test('풀 수 없는 프로젝트 키는 던지지 않고 없는 주소로 본다', () => {
    expect(parse('/p/%E0', '')).toEqual({ name: 'notFound' });
    expect(parse('/p/%E0/review', '')).toEqual({ name: 'notFound' });
  });
});

describe('로그인한 뒤 갈 곳', () => {
  const account = (keys: string[]): Account => ({
    me: { name: 'kim', email: 'kim@example.com' },
    spaces: [],
    projects: keys.map((key) => ({ key, label: key, spaceId: 's', myRole: 'owner', closed: false })),
    csrf: 'test-csrf',
  });

  test('돌아갈 주소가 있으면 거기로 간다', () => {
    expect(landingFor(account(['game']), '/p/game/team')).toBe('/p/game/team');
  });

  test('프로젝트가 없으면 만들기, 하나면 그 프로젝트, 둘 이상이면 고르기로 간다', () => {
    expect(landingFor(account([]), null)).toBe('/new');
    expect(landingFor(account(['game']), null)).toBe('/p/game');
    expect(landingFor(account(['game', 'order']), null)).toBe('/projects');
  });
});

describe('화면 주소는 PATH로 쓴다', () => {
  // Link의 to, navigate, withNext에 주소를 글자로 적으면 주소가 바뀔 때 놓친다. 시험·가짜 구현·router.tsx는 뺀다.
  test('서비스 화면 코드에 화면 주소를 글자로 적지 않는다', () => {
    const root = resolve(dirname(fileURLToPath(import.meta.url)), '..');
    const literal = /(?:to=["']\/|(?:navigate|withNext)\(\s*["'`]\/)/;
    const found: string[] = [];
    const walk = (dir: string) => {
      for (const name of readdirSync(dir)) {
        const path = join(dir, name);
        if (statSync(path).isDirectory()) walk(path);
        else if (/\.tsx?$/.test(name) && !/\.test\.|mock|MockBar|router\.tsx$/i.test(name)) {
          readFileSync(path, 'utf8')
            .split('\n')
            .forEach((line, at) => {
              if (literal.test(line)) found.push(`${path.slice(root.length + 1)}:${at + 1}`);
            });
        }
      }
    };
    walk(root);
    expect(found).toEqual([]);
  });

  test('닫은 프로젝트 목록 주소는 키를 감싼다', () => {
    expect(closedProjectsPath('a b')).toBe('/projects?closed=a%20b');
  });
});

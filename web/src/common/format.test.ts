import { describe, expect, test } from 'vitest';
import {
  ago,
  clock,
  countChars,
  dateTime,
  dayKey,
  dayLabel,
  HOUR,
  hoursBetween,
  toolAndRole,
  waited,
} from './format';

describe('toolAndRole', () => {
  test('도구가 있으면 "도구 · 역할"로 적는다', () => {
    expect(toolAndRole('Codex', '프론트')).toBe('Codex · 프론트');
    expect(toolAndRole('알 수 없음', '백엔드')).toBe('알 수 없음 · 백엔드');
  });

  test('도구를 모르면(이 기능 전에 남은 줄) 역할만 적는다', () => {
    expect(toolAndRole(null, '백엔드')).toBe('백엔드');
    expect(toolAndRole(undefined, '백엔드')).toBe('백엔드');
    expect(toolAndRole('', '백엔드')).toBe('백엔드');
  });
});

describe('기다린 시간', () => {
  test('하루가 안 되면 시간, 넘으면 날 수로 적는다', () => {
    expect(waited(0)).toBe('0시간');
    expect(waited(5)).toBe('5시간');
    expect(waited(23)).toBe('23시간');
    expect(waited(24)).toBe('1일');
    expect(waited(74)).toBe('3일');
  });

  test('시간은 내리고 음수는 0으로 본다', () => {
    expect(hoursBetween(0, HOUR - 1)).toBe(0);
    expect(hoursBetween(0, HOUR)).toBe(1);
    expect(hoursBetween(0, 74 * HOUR + 1)).toBe(74);
    expect(hoursBetween(HOUR, 0)).toBe(0);
  });
});

describe('countChars', () => {
  test('코드 포인트로 센다', () => {
    expect(countChars('')).toBe(0);
    expect(countChars('가나다')).toBe(3);
    expect('𠀀'.length).toBe(2);
    expect(countChars('𠀀')).toBe(1);
  });
});

describe('ago', () => {
  test('분, 시간, 날 단위로 적는다', () => {
    const now = 1_800_000_000_000;
    expect(ago(now, now - 30_000)).toBe('방금');
    expect(ago(now, now - 5 * 60_000)).toBe('5분 전');
    expect(ago(now, now - 3 * HOUR - 1)).toBe('3시간 전');
    expect(ago(now, now - 49 * HOUR)).toBe('2일 전');
    expect(ago(now, now + 5_000)).toBe('방금');
  });
});

describe('날짜와 시각', () => {
  const at = new Date(2026, 10, 17, 9, 5).getTime();

  test('날짜와 시각을 두 자리로 맞춰 적는다', () => {
    expect(dateTime(at)).toBe('2026-11-17 09:05');
    expect(clock(at)).toBe('09:05');
    expect(dayKey(at)).toBe('2026-11-17');
  });

  test('오늘과 어제는 말로 적고, 나머지는 날짜와 요일을 적는다', () => {
    const now = new Date(2026, 10, 17, 23, 0).getTime();
    expect(dayLabel(now, at)).toBe('오늘 · 11월 17일 (화)');
    expect(dayLabel(now, new Date(2026, 10, 16, 0, 1).getTime())).toBe('어제 · 11월 16일 (월)');
    expect(dayLabel(now, new Date(2026, 10, 1, 12, 0).getTime())).toBe('11월 1일 (일)');
    expect(dayLabel(now, new Date(2025, 11, 31, 12, 0).getTime())).toBe('2025년 12월 31일 (수)');
    expect(dayLabel(new Date(2026, 11, 1, 1, 0).getTime(), new Date(2026, 10, 30, 23, 0).getTime())).toBe(
      '어제 · 11월 30일 (월)',
    );
  });
});

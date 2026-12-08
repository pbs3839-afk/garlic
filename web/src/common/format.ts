export const HOUR = 3_600_000;

export function hoursBetween(from: number, to: number): number {
  return Math.max(0, Math.floor((to - from) / HOUR));
}

export function waited(hours: number): string {
  return hours < 24 ? `${hours}시간` : `${Math.floor(hours / 24)}일`;
}

export function toolAndRole(tool: string | null | undefined, role: string): string {
  return tool ? `${tool} · ${role}` : role;
}

const MINUTE = 60_000;

export function ago(now: number, then: number): string {
  const passed = Math.max(0, now - then);
  if (passed < MINUTE) return '방금';
  if (passed < HOUR) return `${Math.floor(passed / MINUTE)}분 전`;
  if (passed < 24 * HOUR) return `${Math.floor(passed / HOUR)}시간 전`;
  return `${Math.floor(passed / (24 * HOUR))}일 전`;
}

const two = (value: number) => String(value).padStart(2, '0');

export function dateTime(at: number): string {
  const d = new Date(at);
  return `${d.getFullYear()}-${two(d.getMonth() + 1)}-${two(d.getDate())} ${two(d.getHours())}:${two(d.getMinutes())}`;
}

export function clock(at: number): string {
  const d = new Date(at);
  return `${two(d.getHours())}:${two(d.getMinutes())}`;
}

export function dayKey(at: number): string {
  const d = new Date(at);
  return `${d.getFullYear()}-${two(d.getMonth() + 1)}-${two(d.getDate())}`;
}

const WEEKDAYS = ['일', '월', '화', '수', '목', '금', '토'];

export function dayLabel(now: number, at: number): string {
  const d = new Date(at);
  const date = `${d.getMonth() + 1}월 ${d.getDate()}일 (${WEEKDAYS[d.getDay()]})`;
  if (dayKey(at) === dayKey(now)) return `오늘 · ${date}`;
  const yesterday = new Date(now);
  yesterday.setDate(yesterday.getDate() - 1);
  if (dayKey(at) === dayKey(yesterday.getTime())) return `어제 · ${date}`;
  return d.getFullYear() === new Date(now).getFullYear() ? date : `${d.getFullYear()}년 ${date}`;
}

export function countChars(text: string): number {
  return Array.from(text).length;
}

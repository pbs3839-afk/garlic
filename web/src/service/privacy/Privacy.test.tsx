import { render, screen } from '@testing-library/react';
import { describe, expect, test } from 'vitest';
import { openAt } from '../app/testing';
import { PRIVACY_CONTACT, PrivacyContact } from './Privacy';

describe('개인정보처리방침', () => {
  test('로그인하지 않아도 열리고, 받는 정보와 서버 로그와 맡기는 곳과 보관 기간을 보인다', async () => {
    openAt('/privacy', 'invited');
    expect(await screen.findByRole('heading', { level: 1, name: '개인정보처리방침' })).toBeInTheDocument();
    expect(window.location.pathname).toBe('/privacy');
    for (const title of ['받는 정보', '서버 로그', '쓰는 곳', '맡기는 곳', '쿠키', '보관과 지우기', '연락처']) {
      expect(screen.getByRole('heading', { level: 2, name: title })).toBeInTheDocument();
    }
    expect(screen.getByText(/^거절한 요청은 보낸 곳의 주소\(IP\)와 같이 남겨요\./)).toBeInTheDocument();
    expect(screen.getByText(/^서버 로그는 서버, DB, 앞단\(Nginx\)마다 20MB짜리 파일 5개까지/)).toBeInTheDocument();
    expect(screen.getByText(/^탈퇴: 내 계정 메뉴에서 탈퇴하면 메일 주소\(초대 기록에 남은 것 포함\)/)).toBeInTheDocument();
    expect(screen.getByText(/^초대: 초대받은 사람이 가입하지 않으면/)).toBeInTheDocument();
    expect(screen.getByText(/^프로젝트 닫기: 주인이 프로젝트 설정에서 닫으면/)).toBeInTheDocument();
    expect(screen.getByText('지운 뒤에도 매일 만드는 백업 파일에 최대 14일 남았다가 지워져요.')).toBeInTheDocument();
    expect(screen.getByRole('link', { name: PRIVACY_CONTACT ?? '' })).toHaveAttribute('href', `mailto:${PRIVACY_CONTACT}`);
    expect(document.title).toBe('개인정보처리방침 · Garlic');
  });

  test('연락처가 있으면 메일 링크를 보인다', () => {
    render(<PrivacyContact contact="privacy@garlic.test" />);
    expect(screen.getByRole('link', { name: 'privacy@garlic.test' })).toHaveAttribute('href', 'mailto:privacy@garlic.test');
    expect(screen.queryByText(/^연락처를 준비하고 있어요/)).not.toBeInTheDocument();
  });

  test('연락처가 비어 있으면 준비하고 있다고 보인다', () => {
    render(<PrivacyContact contact={null} />);
    expect(screen.getByText('연락처를 준비하고 있어요. 그 전에는 프로젝트 주인에게 말해 주세요.')).toBeInTheDocument();
    expect(screen.queryByRole('link')).not.toBeInTheDocument();
  });

  test('로그인 화면에서 들어간다', async () => {
    const { user } = openAt('/login', 'invited');
    await user.click(await screen.findByRole('link', { name: '개인정보처리방침' }));
    expect(window.location.pathname).toBe('/privacy');
    expect(await screen.findByRole('heading', { level: 1, name: '개인정보처리방침' })).toBeInTheDocument();
  });

  test('첫 화면 아래에서 들어간다', async () => {
    const { user } = openAt('/', 'invited');
    const link = await screen.findByRole('link', { name: '개인정보처리방침' });
    expect(link).toHaveAttribute('href', '/privacy');
    await user.click(link);
    expect(window.location.pathname).toBe('/privacy');
  });
});

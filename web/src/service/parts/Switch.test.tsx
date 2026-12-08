import { render, screen } from '@testing-library/react';
import userEvent from '@testing-library/user-event';
import { useState } from 'react';
import { describe, expect, test } from 'vitest';
import { Switch } from './Switch';

// 스위치 부품의 시험. 화면 읽기 프로그램과 키보드로 쓸 수 있는지 본다.

function Harness({ busy, disabled }: { busy?: boolean; disabled?: boolean }) {
  const [on, setOn] = useState(false);
  return <Switch label="모두에게 보임" checked={on} onChange={setOn} busy={busy} disabled={disabled} />;
}

describe('스위치', () => {
  test('보이는 라벨이 이름이고, 옆에 상태를 글로 적는다', () => {
    render(<Harness />);
    const toggle = screen.getByRole('switch', { name: '모두에게 보임' });
    expect(toggle).toHaveAttribute('aria-checked', 'false');
    expect(toggle).toHaveTextContent('꺼짐');
  });

  test('누르거나 Space, Enter로 켜고 끈다. 라벨을 눌러도 된다', async () => {
    const user = userEvent.setup();
    render(<Harness />);
    const toggle = screen.getByRole('switch', { name: '모두에게 보임' });
    await user.click(toggle);
    expect(toggle).toHaveAttribute('aria-checked', 'true');
    expect(toggle).toHaveTextContent('켜짐');
    await user.keyboard(' ');
    expect(toggle).toHaveAttribute('aria-checked', 'false');
    await user.keyboard('{Enter}');
    expect(toggle).toHaveAttribute('aria-checked', 'true');
    await user.click(screen.getByText('모두에게 보임'));
    expect(toggle).toHaveAttribute('aria-checked', 'false');
  });

  test('저장하는 중에는 누를 수 없고 저장하는 중이라고 알린다', async () => {
    const user = userEvent.setup();
    render(<Harness busy />);
    const toggle = screen.getByRole('switch', { name: '모두에게 보임' });
    expect(toggle).toBeDisabled();
    expect(toggle).toHaveAttribute('aria-busy', 'true');
    expect(screen.getByRole('status')).toHaveTextContent('저장하는 중이에요');
    await user.click(toggle);
    expect(toggle).toHaveAttribute('aria-checked', 'false');
  });
});

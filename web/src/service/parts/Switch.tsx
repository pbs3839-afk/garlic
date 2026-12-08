import { animate, motion, useMotionValue, useReducedMotion, useTransform, useVelocity } from 'motion/react';
import { useId, useLayoutEffect, useRef, type MouseEvent } from 'react';

interface SwitchProps {
  checked: boolean;
  onChange: (checked: boolean) => void;
  /** 스위치 왼쪽에 보이는 라벨. "무엇을"만 적고 상태("켜짐")는 적지 않는다. */
  label?: string;
  /** 라벨이 다른 곳(표의 머리칸 같은)에 이미 보이면 그 요소들의 id. label 대신 쓴다. */
  labelledBy?: string;
  describedBy?: string;
  disabled?: boolean;
  /** 저장하는 중. 누를 수 없고, 화면 읽기 프로그램에 "저장하는 중이다"를 알린다. */
  busy?: boolean;
}

/**
 * 켜고 끄는 스위치. 체크박스 대신 쓴다. 속은 role="switch"인 단추라서 Space와 Enter로 바뀐다.
 * 옆에 "켜짐"/"꺼짐"을 글로 둔다. 색만으로 상태를 알리지 않으려는 것이다.
 * 손잡이는 motion으로 움직인다. 빨리 옮길수록 가로로 늘어나고 세로로 눌리며, 끝에 닿으면 튕기듯 멈춘다.
 * 손잡이를 끌어서 옮겨도 된다. 움직임을 줄이라고 해 둔 컴퓨터에서는 바로 옮긴다.
 * 크기와 색은 styles/tokens.css의 --switch-*이다. 움직일 거리는 그 크기를 그려 본 뒤 잰다.
 */
export function Switch({ checked, onChange, label, labelledBy, describedBy, disabled, busy }: SwitchProps) {
  const id = useId();
  const reduce = useReducedMotion();
  const track = useRef<HTMLSpanElement>(null);
  const thumb = useRef<HTMLSpanElement>(null);
  const dragged = useRef(false);
  const x = useMotionValue(0);
  // 빠르기에 따라 늘어나고(scaleX) 그만큼 눌린다(scaleY).
  const speed = useVelocity(x);
  const scaleX = useTransform(speed, [-1200, 0, 1200], [1.35, 1, 1.35]);
  const scaleY = useTransform(scaleX, (value) => 2 - value);
  const off = disabled || busy;

  /** 손잡이가 끝까지 움직일 거리. 트랙 너비에서 손잡이 너비와 양쪽 여백을 뺀다. */
  function travel() {
    if (!track.current || !thumb.current) return 0;
    return track.current.clientWidth - thumb.current.offsetWidth - 2 * thumb.current.offsetLeft;
  }

  useLayoutEffect(() => {
    const to = checked ? travel() : 0;
    if (reduce) {
      x.set(to);
      return;
    }
    const controls = animate(x, to, { type: 'spring', stiffness: 700, damping: 26, mass: 0.6 });
    return () => controls.stop();
  }, [checked, reduce, x]);

  function click(event: MouseEvent<HTMLButtonElement>) {
    // 끌어서 옮긴 뒤에 오는 click은 무시한다. 끌기가 끝날 때 이미 바꿨다.
    if (dragged.current) {
      dragged.current = false;
      event.preventDefault();
      return;
    }
    onChange(!checked);
  }

  return (
    <span className="switch-field">
      {label && (
        <label className="switch-label" id={`${id}-label`} htmlFor={id}>
          {label}
        </label>
      )}
      <button
        id={id}
        type="button"
        role="switch"
        className="switch"
        aria-checked={checked}
        aria-labelledby={labelledBy ?? (label ? `${id}-label` : undefined)}
        aria-describedby={describedBy}
        aria-busy={busy || undefined}
        disabled={off}
        onClick={click}
      >
        <span className="switch-track" ref={track} aria-hidden="true">
          <motion.span
            ref={thumb}
            className="switch-thumb"
            style={{ x, scaleX, scaleY }}
            drag={off || reduce ? false : 'x'}
            dragConstraints={track}
            dragElastic={0.15}
            dragMomentum={false}
            onDragStart={() => {
              dragged.current = true;
            }}
            onDragEnd={() => {
              // 손을 단추 밖에서 떼면 click이 오지 않는다. 다음 누름까지 막지 않게 바로 뒤에 푼다.
              setTimeout(() => {
                dragged.current = false;
              }, 0);
              const next = x.get() > travel() / 2;
              if (next !== checked) onChange(next);
              else animate(x, checked ? travel() : 0, { type: 'spring', stiffness: 700, damping: 26, mass: 0.6 });
            }}
          />
        </span>
        <span className="switch-state" aria-hidden="true">
          {checked ? '켜짐' : '꺼짐'}
        </span>
      </button>
      <span className="sr-only" role="status">
        {busy ? '저장하는 중이에요' : ''}
      </span>
    </span>
  );
}

import { useState } from 'react';
import type { MockControls } from '../../data/mock';
import { href } from '../router';

export function MockBar({ controls, notes, onNotes }: { controls: MockControls; notes: boolean; onNotes: (value: boolean) => void }) {
  const [, setTick] = useState(0);
  const flip = (key: keyof MockControls) => {
    controls[key] = !controls[key];
    setTick((x) => x + 1);
  };
  return (
    <div className="mockbar">
      <span>가짜 화면이에요. 서버에 아무것도 보내지 않고 새로 고치면 처음으로 돌아가요.</span>
      <details>
        <summary>가짜 화면 도구</summary>
        <div className="mockbar-tools">
          <a href={href('/?mock=new')}>처음 온 사람(kim)으로 처음부터</a>
          <a href={href('/p/game?mock=owner')}>game 주인(lee)으로 들어가기</a>
          <a href={href('/p/game?mock=member')}>game 팀원(park)으로 들어가기</a>
          <a href={href('/invite?mock=invited')}>초대 링크를 연 jung으로 처음부터(로그인 전)</a>
          <a href={href('/invite?mock=stranger')}>jung의 초대를 다른 메일(guest)로 열기</a>
          <a href={href('/projects?mock=member')}>game 팀원(park)으로 프로젝트 고르기</a>
          <a href={href('/p/game?mock=owner&gaps=server')}>서버에 있는 기능만 켜고 game 주인(lee)으로 들어가기</a>
          <label>
            <input type="checkbox" checked={controls.failNext} onChange={() => flip('failNext')} /> 다음 요청 실패시키기
          </label>
          <label>
            <input type="checkbox" checked={controls.slow} onChange={() => flip('slow')} /> 모든 요청 2초 늦추기
          </label>
          <label>
            <input type="checkbox" checked={notes} onChange={(e) => onNotes(e.target.checked)} /> "정할 것" 표시 보이기
          </label>
        </div>
      </details>
    </div>
  );
}

import { StrictMode } from 'react';
import type { Root } from 'react-dom/client';
import { createServiceMock, type Scenario } from '../data/mock';
import { MockBar } from './layout/MockBar';
import { ServiceApp } from './ServiceApp';

// 가짜: 가짜 구현으로 서비스 화면을 띄운다. npm run dev:mock과 npm run build:preview만 main.tsx에서 이 파일을 부른다.
// 주소의 ?mock=로 누구로 시작할지 고른다. owner는 game의 주인 lee, member는 팀원 park, invited는 초대 링크를 연 jung(로그인 전),
// stranger는 jung에게 온 초대를 다른 메일(guest)로 연 사람이다. 그 밖에는 처음 온 kim이다.
// ?gaps=server를 붙이면 서버에 아직 없는 기능(SERVER_MISSING)을 진짜 서버처럼 막는다.

const SCENARIOS: Scenario[] = ['new', 'owner', 'member', 'invited', 'stranger'];

export function startMock(root: Root) {
  const query = new URLSearchParams(window.location.search);
  const asked = query.get('mock');
  const scenario = SCENARIOS.find((x) => x === asked) ?? 'new';
  const api = createServiceMock({ scenario, delayMs: 300, serverGaps: query.get('gaps') === 'server' });
  root.render(
    <StrictMode>
      <ServiceApp api={api} mockTools={(notes, setNotes) => <MockBar controls={api.controls} notes={notes} onNotes={setNotes} />} />
    </StrictMode>,
  );
}

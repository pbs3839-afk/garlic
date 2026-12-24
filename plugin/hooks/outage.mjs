// 서버가 답하지 않은 때를 잠깐 기억한다. 훅은 수정과 메시지마다 새 프로세스라, 기억하지 않으면 서버가 멈춘 동안 매번 처음부터 기다린다.
//
// ~/.garlic/outages/에 서버(origin)마다 빈 파일 하나를 두고, 파일의 시각이 마지막으로 답을 못 받은 때다.
// 시간 제한까지 기다린 실패만 적는다. 연결 거절이나 503처럼 바로 끝나는 실패는 기다리지 않으니 매번 다시 묻는다.
// 부르는 쪽이 폴더(credentialsDir)를 dir로 넘긴다. 서버가 무엇이든 답하면 파일을 지워서 바로 평소대로 돌아간다. 파일을 읽거나 쓰지 못하면 기억하지 않는 것으로 친다.

import crypto from 'node:crypto';
import fs from 'node:fs';
import path from 'node:path';

/** 답을 못 받은 뒤 이만큼은 묻지 않는다. 그동안은 남의 표시를 막지 못하니 짧게 둔다. */
export const SKIP_MS = 60_000;

export function outageFile(dir, origin) {
  const name = crypto.createHash('sha256').update(origin).digest('hex').slice(0, 32);
  return path.join(dir, 'outages', name);
}

/** 이 서버가 forMs 안에 답하지 않은 적이 있으면 그 뒤로 지난 시간(ms). 없으면 null. */
export function sinceOutage(dir, origin, forMs = SKIP_MS) {
  try {
    const age = Date.now() - Math.floor(fs.statSync(outageFile(dir, origin)).mtimeMs);
    return age >= 0 && age < forMs ? age : null; // 앞날이면 컴퓨터 시계가 바뀐 것이다.
  } catch {
    return null;
  }
}

/** 요청이 실패한 이유를 보고, 시간 제한까지 기다린 것이면 적는다. */
export function noteFailure(dir, origin, error) {
  if (error?.name !== 'TimeoutError' && error?.name !== 'AbortError') {
    return;
  }
  const file = outageFile(dir, origin);
  try {
    fs.mkdirSync(path.dirname(file), { recursive: true, mode: 0o700 });
    fs.writeFileSync(file, '', { mode: 0o600 });
    const now = new Date();
    fs.utimesSync(file, now, now); // 빈 글을 다시 쓰는 것만으로는 시각이 바뀌지 않을 수 있다.
  } catch {
    // 적지 못하면 다음에도 기다린다.
  }
}

/** 서버가 답했다. */
export function noteAnswer(dir, origin) {
  try {
    fs.rmSync(outageFile(dir, origin), { force: true });
  } catch {
    // 지우지 못해도 SKIP_MS가 지나면 다시 묻는다.
  }
}

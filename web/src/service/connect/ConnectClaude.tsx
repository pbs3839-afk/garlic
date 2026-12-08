import { useRef } from 'react';
import { mcpAddress } from '../app/router';
import { CodeBlock, CopyButton } from '../parts/Copy';
import { HOSTED_WARNING, HostedStart } from './ConnectHosted';

export function ConnectClaude({ projectKey }: { projectKey: string }) {
  const address = mcpAddress(projectKey);
  const addressRef = useRef<HTMLElement>(null);
  return (
    <section className="connect-section" aria-labelledby="claude-title">
      <h2 id="claude-title">Claude에 연결</h2>
      <p>
        claude.ai(웹, 데스크톱 앱, 모바일)와 Claude Code는 커넥터 주소 하나로 붙어요. 플러그인이나 저장소 파일은 없어도 돼요. 연결은 사람마다
        따로라서 에이전트를 쓰는 팀원이 각자 한 번씩 해요.
      </p>
      <ol className="steps">
        <li>
          <h3>연결 시작</h3>
          <p>{HOSTED_WARNING}</p>
          <div role="group" aria-label="Claude(claude.ai)">
            <HostedStart projectKey={projectKey} service="claude" />
          </div>
        </li>
        <li>
          <h3>커넥터 주소 복사</h3>
          <div className="connector-address">
            <code ref={addressRef}>{address}</code>
            <CopyButton text={address} target={() => addressRef.current} label="커넥터 주소 복사" />
          </div>
        </li>
        <li>
          <h3>claude.ai에 더하기</h3>
          <p>
            claude.ai의 설정 → 커넥터에서 "사용자 지정 커넥터 추가"를 눌러요. 이름은 Garlic, 주소는 복사한 커넥터 주소를 넣고 연결을 눌러요. 열린 Garlic
            동의 화면에서 "붙이기"를 누르면 끝이에요.
          </p>
        </li>
      </ol>
      <p>Claude Code는 시작 단추를 누르지 않아도 돼요. 저장소 폴더에서 아래를 한 번 돌리고 <code>/mcp</code>에서 garlic을 골라 로그인해요.</p>
      <CodeBlock label="Claude Code에 커넥터 더하기" code={`claude mcp add --transport http garlic ${address}`} />
      <p className="help">
        파일을 고치기 전에 남의 작업 영역인지 막아 주는 훅과 Garlic 스킬이 필요하면 아래 "새 저장소에 처음 붙일 때"의 플러그인을 더 설치해요. 없어도
        Garlic 도구는 다 써요.
      </p>
    </section>
  );
}

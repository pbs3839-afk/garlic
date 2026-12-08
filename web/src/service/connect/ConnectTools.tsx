import type { ReactNode } from 'react';
import { CodeBlock } from '../parts/Copy';
import { Callout } from '../parts/Feedback';

export type Tool = 'claude' | 'codex' | 'gemini';

export const TOOLS: { key: Tool; label: string }[] = [
  { key: 'claude', label: 'Claude Code' },
  { key: 'codex', label: 'Codex' },
  { key: 'gemini', label: 'Gemini CLI' },
];

export function toolLabel(tool: Tool) {
  return TOOLS.find((t) => t.key === tool)?.label ?? '';
}

export function LoginSetup() {
  return (
    <>
      <p>
        에이전트에서 로그인을 시작하면 브라우저가 열려요. 구글로 로그인하고(이미 로그인했으면 건너뛰어요) "붙이기"를 누르면 끝이에요. 토큰은
        에이전트가 받아 두고 사람은 보지 않아요.
      </p>
      <dl className="facts-list login-how" aria-label="도구마다 로그인을 시작하는 곳">
        <dt>Claude Code</dt>
        <dd>
          <code>/mcp</code>를 열고 garlic을 골라 로그인해 주세요
        </dd>
        <dt>Codex</dt>
        <dd>
          터미널에서 <code>codex mcp login garlic</code>을 돌려 주세요
        </dd>
        <dt>Gemini CLI</dt>
        <dd>
          <code>/mcp auth garlic</code>을 열어 주세요
        </dd>
      </dl>
      <p className="help">
        저장소의 <code>.mcp.json</code>에 <code>Authorization</code> 헤더가 없어야 로그인으로 붙어요. 헤더가 있으면 Claude Code는 로그인하지 않고
        환경 변수의 토큰을 써요. 파일 수정 전 훅은 플러그인의 <code>garlic:login</code> 스킬로 한 번 따로 로그인해요.
      </p>
    </>
  );
}

const PLUGIN_INSTALL = 'claude plugin install garlic@garlic-team --scope project';

export function RepoSetup({ tool, mcpUrl }: { tool: Tool; mcpUrl: string }) {
  if (tool === 'codex') {
    const toml = `[mcp_servers.garlic]\nurl = "${mcpUrl}"`;
    return (
      <>
        <p>
          프로젝트 저장소에 <code>.codex/config.toml</code>을 두고 아래를 넣어 주세요. 팀에서 한 사람이 한 번 올리면 돼요. 팀원은{' '}
          <code>codex mcp login garlic</code>으로 로그인해요.
        </p>
        <CodeBlock label=".codex/config.toml" code={toml} />
        <p className="help">
          Codex는 저장소를 믿는다(trusted)고 정해야 이 파일을 읽어요. 처음 열 때 물어요. 지침은 저장소의 <code>AGENTS.md</code>에서 읽어요.
        </p>
        <NoHook tool={tool} />
      </>
    );
  }
  if (tool === 'gemini') {
    const settings = JSON.stringify(
      { mcpServers: { garlic: { httpUrl: mcpUrl } } },
      null,
      2,
    );
    return (
      <>
        <p>
          프로젝트 저장소에 <code>.gemini/settings.json</code>을 두고 아래를 넣어 주세요. 이미 있으면 <code>mcpServers</code>에{' '}
          <code>garlic</code>만 더해 주세요. 팀원은 <code>/mcp auth garlic</code>으로 로그인해요.
        </p>
        <CodeBlock label=".gemini/settings.json" code={settings} />
        <p className="help">
          Gemini CLI는 폴더를 믿는다고 정해야 이 서버에 붙어요. 지침은 저장소의 <code>GEMINI.md</code>에서 읽어요.
        </p>
        <NoHook tool={tool} />
      </>
    );
  }
  const mcpJson = JSON.stringify(
    { mcpServers: { garlic: { type: 'http', url: mcpUrl } } },
    null,
    2,
  );
  return (
    <>
      <p>
        프로젝트 저장소의 맨 위에 <code>.mcp.json</code>을 두고 플러그인을 켜 주세요. 팀에서 한 사람이 한 번 올리면 돼요. 이미 있으면
        건너뛰어요. 파일에는 토큰을 넣지 않아요. 팀원은 각자 로그인해요.
      </p>
      <CodeBlock label=".mcp.json" code={mcpJson} />
      <CodeBlock label="플러그인 설치 (팀원마다 한 번)" code={PLUGIN_INSTALL} />
    </>
  );
}

function NoHook({ tool }: { tool: Tool }) {
  return (
    <Callout tone="warn" role="note">
      {toolLabel(tool)}에는 Garlic 플러그인이 없어요. 파일을 고치기 전에 남의 작업 영역인지 확인하는 훅이 걸리지 않아서, 에이전트가{' '}
      <code>claim_area</code>를 건너뛰면 남의 영역을 고쳐도 막히지 않아요. 지침 파일에 Garlic 지침 문구를 넣어 대신해요.
    </Callout>
  );
}

export function CheckHint() {
  return (
    <p>
      이 컴퓨터에서 저장소를 열고 에이전트(Claude Code나 Codex)에게 아무 일이나 시켜 주세요. 에이전트가 이 토큰으로 서버를 한 번이라도 부르면(보통{' '}
      <code>brief</code>) 연결된 거예요.
    </p>
  );
}

export function WaitHint(): ReactNode {
  return (
    <>
      아직 이 토큰으로 부른 적이 없어요. 에이전트에서 <code>/mcp</code>를 열어 garlic이 붙었는지 봐 주세요(Codex는 저장소를 믿는다고 정해야
      보여요). 붙지 않았으면 환경 변수를 넣은 뒤 터미널이나 앱을 새로 열었는지 봐 주세요. 그다음 다시 눌러 주세요. 서버는 부른 때를 1분에 한 번만 적어서
      방금 불렀다면 조금 기다려 주세요.
    </>
  );
}

export function Verified({ tool }: { tool: Tool }) {
  if (tool === 'codex') {
    return (
      <p className="help tool-verified">
        2026-11-18에 Codex 0.170.0으로 붙여 <code>brief</code>를 불러 봤어요. 설정은 명령줄로 넘겼고, 저장소의 <code>.codex/config.toml</code>로
        붙는 것은 문서로만 맞췄어요.
      </p>
    );
  }
  if (tool === 'gemini') {
    return (
      <p className="help tool-verified">
        문서로만 맞췄고 실제로 붙여 보지 않았어요(Gemini CLI 0.68.0, 2026-11-18). 무료 개인 구글 계정과 Google AI Pro는 2026-06-18부터 Gemini CLI
        대신 Antigravity CLI를 쓴다고 Gemini CLI 문서에 적혀 있어요.
      </p>
    );
  }
  return null;
}

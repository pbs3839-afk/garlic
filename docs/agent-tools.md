# Claude Code가 아닌 도구로 Garlic에 붙기

Codex, Gemini CLI, Cursor(2026-11-30에 Grok Build로 이름이 바뀌었다)로 Garlic에 붙는 방법과, 도구마다 되는 것과 안 되는 것을 적었다. 이 저장소에서 이 도구로 일하는 팀원과, 연결 화면이나 훅을 고치는 사람이 읽는다. Codex와 Gemini CLI는 2026-11-18에, Cursor는 2026-12-07에 문서로 확인했다.

## 한눈에

| | Claude Code | Codex | Gemini CLI | Cursor |
| --- | --- | --- | --- | --- |
| Garlic 연결(원격 MCP, HTTP) | 된다 | 된다. 실제로 붙여서 `brief`를 불렀다 | 문서로는 된다. 로그인이 없어 붙여 보지 않았다 | 문서로는 된다. 붙여 보지 않았다 |
| 저장소의 서버 설정 | `.mcp.json` | `.codex/config.toml`. 믿는(trusted) 저장소에서만 읽는다 | `.gemini/settings.json`. 믿는 폴더에서만 붙는다 | 데스크톱은 `.cursor/mcp.json`. 클라우드 에이전트는 저장소 파일을 읽지 않고 cursor.com/agents의 MCP 메뉴에 사람이 더한다 |
| 사람이 붙는 방법(2026-11-26부터) | `/mcp`에서 garlic을 골라 로그인 | `codex mcp login garlic` | `/mcp auth garlic` | MCP 설정에서 garlic의 로그인을 누른다. 클라우드 에이전트는 cursor.com/agents에서 사람마다 한 번 |
| 사람 없이 도는 실행의 토큰 | `claude mcp add --scope local … --header 'Authorization: Bearer ${GARLIC_TOKEN}'` | `codex -c mcp_servers.garlic.bearer_token_env_var="GARLIC_TOKEN"` | 확인하지 못했다 | 쓰지 않는다. 클라우드 에이전트도 사람의 로그인으로 붙는다 |
| 읽는 지침 파일 | `AGENTS.md`(`CLAUDE.md`가 불러온다) | `AGENTS.md` | `GEMINI.md`(`AGENTS.md`를 불러온다) | `AGENTS.md` |
| 세션 시작 훅 | 된다 | 연결 파일을 만들었다. 실제 세션에서는 보지 않았다 | 연결 파일을 만들었다. 실제 세션에서는 보지 않았다 | 연결 파일이 없다 |
| 파일 수정 전 훅(남의 영역 막기) | 된다 | 연결 파일을 만들었다. 실제 세션에서는 보지 않았다 | 연결 파일을 만들었다. 실제 세션에서는 보지 않았다 | 연결 파일이 없다 |
| 내 표시가 만료됐다는 알림 | 에이전트에게 간다 | 에이전트에게 간다 | 사람에게만 보인다 | 훅이 없어 오지 않는다 |

훅이 없어도 MCP 도구는 된다. 훅이 없으면 에이전트가 `claim_area`를 건너뛰고 남의 영역을 고쳐도 막히지 않고, 승인이나 할 일 변경을 메시지마다 밀어 주지 않는다.

## 지침 파일을 한 벌로 두는 방법

규칙은 `AGENTS.md`에만 둔다. `CLAUDE.md`와 `GEMINI.md`는 그 파일을 불러온다. 2026-11-18에는 규칙을 `CLAUDE.md`와 역할 파일에 나눠 두었고, Codex가 그 파일들을 직접 열었다. 내용이 겹치고 서로 달라서 그 파일들은 없앴다.

Gemini CLI는 `@파일` 문법으로 다른 파일을 불러온다. `GEMINI.md`에는 `@./AGENTS.md` 한 줄만 둔다. 시험(`plugin/plugin.test.mjs`)이 이 한 줄만 불러오는지 본다. 지침 파일이 없는 경로를 가리키면 `.claude/hooks/instruction-paths.test.mjs`가 실패한다.

## 서버 주소가 네 곳에 있다

`.mcp.json`, `.codex/config.toml`, `.gemini/settings.json`, `.cursor/mcp.json`이 같은 주소를 적는다. 도구마다 읽는 파일이 달라서 하나로 합치지 못했다. 시험이 네 주소가 같은지 본다. Cursor 클라우드 에이전트의 주소는 cursor.com/agents에 사람이 넣은 값이라 시험이 보지 못한다.

Claude Code와 Codex는 저장소의 서버에 처음 붙을 때 사람에게 묻는다. Gemini CLI는 믿는 폴더로 정한 뒤에는 묻지 않고 붙는다. Cursor 데스크톱이 `.cursor/mcp.json`의 바뀐 주소에 붙기 전에 묻는지는 확인하지 못했다. 주소를 바꾼 PR이 합쳐지면 내 토큰이 그 주소로 바로 간다. Codex의 훅은 바뀐 훅을 다시 믿기 전까지 돌리지 않고, Gemini CLI는 바뀐 훅을 돌리기 전에 경고한다.

## 훅

`plugin/hooks/codex.mjs`, `plugin/hooks/gemini.mjs`는 판단을 하지 않는다. 받은 값을 Claude Code의 모양으로 바꿔 `claim-check.mjs`, `session-start.mjs`, `news.mjs`를 부르고, 답을 그 도구의 모양으로 바꾼다. 시험은 `plugin/hooks/other-tools.test.mjs`다.

| | Codex | Gemini CLI |
| --- | --- | --- |
| 설정 파일 | `.codex/hooks.json` | `.gemini/settings.json`의 `hooks` |
| 세션 시작 | `SessionStart`. 받는 값과 돌려주는 값이 Claude Code와 같다 | `SessionStart`. 받는 값과 돌려주는 값이 Claude Code와 같다 |
| 파일 수정 전 | `PreToolUse`, 도구 `apply_patch`. 패치 글에서 `*** Add File:`, `*** Update File:`, `*** Delete File:`, `*** Move to:` 줄의 경로를 꺼내 파일마다 묻는다. 하나라도 남의 영역이면 패치 전체를 막는다 | `BeforeTool`, 도구 `write_file`과 `replace`. `tool_input.file_path`를 넘긴다 |
| 메시지를 보낼 때 | `UserPromptSubmit`. 받는 값과 돌려주는 값이 Claude Code와 같다 | `BeforeAgent`. `hookEventName`만 `BeforeAgent`로 바꾼다. Gemini CLI가 글을 `<hook_context>`로 감싸 메시지 뒤에 붙인다 |
| 막는 답 | Claude Code와 같다(`permissionDecision: "deny"`) | `{"decision": "deny", "reason": 문장}` |
| 훅을 돌리기 전 | 사람이 TUI의 `/hooks`에서 믿는다고 정한다. 훅이 바뀌면 다시 정한다 | 처음 보는 훅이나 바뀐 훅이면 돌리기 전에 경고한다 |
| 명령 경로 | 세션 폴더에서 로그인 셸로 돈다. `$(git rev-parse --show-toplevel)`로 저장소 루트를 찾는다 | `$GEMINI_PROJECT_DIR`로 저장소 루트를 찾는다 |

셸 명령으로 파일을 고치는 것은 세 도구 모두 막지 않는다. Claude Code의 훅과 같은 한계다.

훅 연결은 이 저장소에만 있다. 명령이 저장소 안의 `plugin/hooks/`를 부르기 때문이다. Garlic을 쓰는 다른 저장소에는 `plugin/`이 없어서 이대로는 걸 수 없다. 그 방법은 "정하지 않은 것"에 적었다.

## 팀원이 할 일

초대와 MCP 로그인(1단계)은 `README.md`의 "Garlic으로 Garlic 개발하기"를 따른다. 플러그인과 훅(2단계)은 선택이다. 훅을 쓸 때만 `GARLIC_SERVER`를 넣는다. 값은 README 2단계대로 에이전트 연결 화면의 커넥터 주소에서 서버 부분이고, 저장소 파일에서 베끼지 않는다. 훅 로그인은 `garlic:login` 스킬 대신 저장소 폴더에서 `node plugin/hooks/login.mjs --server <GARLIC_SERVER의 주소>`로 한 번 한다. 도구별로 다른 단계만 적는다.

Codex:

1. 저장소 폴더에서 Codex를 처음 열면 이 저장소를 믿을지 묻는다. 믿기 전에 README 1단계대로, `.codex/config.toml`의 커넥터 주소가 에이전트 연결 화면의 주소와 같은지 본다. `GARLIC_SERVER`를 이미 넣어 두었으면 그 값은 커넥터 주소에서 `/p/garlic/mcp` 앞부분과 같아야 한다. 다르면 믿지 않는다. 믿지 않으면 `.codex/config.toml`과 `.codex/hooks.json`을 읽지 않는다.
2. `codex mcp login garlic`으로 구글 로그인을 하고 "붙이기"를 누른다. 사람 없이 도는 실행은 로그인 대신 `codex -c 'mcp_servers.garlic.bearer_token_env_var="GARLIC_TOKEN"'`로 연다.
3. TUI에서 `/mcp`를 열어 `garlic`이 붙었는지 본다.

훅을 쓰려면 TUI에서 `/hooks`를 열어 Garlic 훅 세 개를 믿는다고 정한다. 훅이 바뀌면 다시 정한다. 실제 세션에서 훅이 도는 것은 아직 확인하지 못했다.

Gemini CLI:

1. 저장소 폴더에서 Gemini CLI를 열면 이 폴더를 믿을지 묻는다. 믿기 전에 README 1단계대로, `.gemini/settings.json`의 커넥터 주소가 에이전트 연결 화면의 주소와 같은지 본다. `GARLIC_SERVER`를 이미 넣어 두었으면 그 값은 커넥터 주소에서 `/p/garlic/mcp` 앞부분과 같아야 한다. 다르면 믿지 않는다. 믿지 않으면 저장소의 서버와 훅을 쓰지 않는다.
2. TUI에서 `/mcp auth garlic`으로 구글 로그인을 한다.
3. `/mcp`를 열어 `garlic`이 CONNECTED인지 본다. `/memory show`로 `AGENTS.md`가 들어왔는지 본다.

훅을 쓰려면 처음 보는 훅이라는 경고가 나올 때 명령이 `plugin/hooks/gemini.mjs`인지 보고 허락한다. 실제 세션에서 훅이 도는 것은 아직 확인하지 못했다.

Cursor(Grok Build):

1. 데스크톱 앱은 저장소의 `.cursor/mcp.json`을 읽는다. 켜기 전에 README 1단계대로, 그 주소가 에이전트 연결 화면의 커넥터 주소와 같은지 본다. `GARLIC_SERVER`를 이미 넣어 두었으면 그 값은 커넥터 주소에서 `/p/garlic/mcp` 앞부분과 같아야 한다. 같을 때만 로그인을 누른다. 구글로 로그인하고 "붙이기"를 누른다. 돌아오는 주소는 `http://localhost:8787/callback`이다.
2. 클라우드 에이전트는 저장소의 MCP 설정을 읽지 않는다. 먼저 Garlic의 에이전트 연결 화면 "Cursor 클라우드 에이전트에서 붙기"에서 "Cursor 연결 시작"을 누른다. 누른 뒤 10분 안에 Cursor에서 새로 시작한 로그인만 붙일 수 있다. 그다음 cursor.com/agents의 MCP 메뉴에서 서버를 더한다. 주소는 에이전트 연결 화면의 커넥터 주소다. 헤더는 넣지 않는다. 지금 화면과 저장소 파일은 `https://garlics.duckdns.org/p/garlic/mcp`다. 로그인을 누르면 Garlic 동의 화면의 "돌아갈 곳"에 "Cursor(Grok Build) 클라우드"가 나온다. 붙이면 Cursor 서버가 토큰을 맡아 두고, 그 뒤 클라우드 에이전트가 내 이름으로 도구를 부른다.
3. 로그인은 30일 쓰지 않거나 처음 붙인 지 90일이 지나면 끊긴다. 클라우드 에이전트의 PR에 Garlic 도구가 없었다고 적혀 있으면 cursor.com/agents에서 다시 로그인한다.

## 팀의 AI 세팅 받기

AI 세팅(스킬, 플러그인, MCP 서버 같은 것)은 도구와 상관없이 같은 MCP 도구로 받는다. Codex와 Gemini CLI도 Claude Code와 같다.

사람이 승인한 세팅은 필수와 선택으로 나뉜다. 승인하는 사람이 승인 화면에서 정하고, 승인한 뒤에도 세팅·스킬 화면에서 바꾼다.

- 필수 세팅은 그 역할의 모두가 쓴다.
- 선택 세팅은 팀원이 각자 골라 쓰는 후보다. 하는 일이 겹치는 스킬(예: 화면 다듬기 스킬 여러 개)은 묶음으로 모은다. 묶음마다 하나만 고르게 하거나 여러 개를 고르게 한다.
- 고른 것은 토큰 주인마다 따로 저장된다. 같은 사람의 에이전트는 Claude Code, Codex, Gemini CLI 어디서 붙어도 같은 것을 받는다.

에이전트가 부르는 도구:

| 도구 | 하는 일 |
| --- | --- |
| `list_settings` | 구역을 나눠 준다. 필수 세팅과 내 주인이 고른 선택 세팅은 본문까지 주고, 아직 고르지 않은 선택 세팅은 묶음별로 제목과 요약만 준다. 승인 전 세팅은 제목과 요약만 준다. 새 버전 알림은 필수 세팅과 내가 고른 선택 세팅에만 붙는다. |
| `pick_setting` | 선택 세팅을 고르거나 푼다(`picked`가 false면 푼다). 사람이 시켰을 때만 부른다. 하나만 고르는 묶음에서 다른 것을 고르면 앞의 것은 풀린다. |

사람은 세팅·스킬 화면에서 같은 일을 한다. 팀원은 자기가 쓸 선택 세팅을 고르고, 승인자와 주인은 필수와 선택, 묶음을 정하고 누가 무엇을 골랐는지 본다.

### GitHub에서 스킬 추천받기

설정 > 파트에서 그 파트의 "스킬 추천"을 켜면, 그 파트의 에이전트가 GitHub에서 프로젝트에 맞는 스킬을 찾아 AI 세팅 후보로 올린다. 새 파트와 새 프로젝트는 꺼진 채로 시작한다. 서버에 GitHub 토큰(`GARLIC_GITHUB_TOKEN`)이 있어야 한다. GitHub 코드 검색이 토큰을 요구한다. 절차는 플러그인의 `recommend-skills` 스킬에 있다.

| 도구 | 하는 일 |
| --- | --- |
| `find_skills` | GitHub 코드 검색을 한다. 에이전트가 기술 낱말(3개까지)을 주면 그 낱말로만, 비우면 프로젝트 설정의 저장소 언어와 파트 키로 찾는다. 포크·보관이 아니고 별 20개 이상, 1년 안에 커밋, 라이선스가 있는 저장소의 SKILL.md만 10개까지 준다. 이미 추천했거나 세팅 본문에 적힌 스킬과 비공개 저장소는 뺀다. 후보가 적으면 첫 낱말로 한 번 더 찾아 한 번에 GitHub 검색을 두 번까지 쓴다. GitHub 조회는 프로젝트마다 하루 20번까지다. 검색 한 번과 GitHub를 부른 추천 한 번을 각각 하나로 세고, 보내기 전에 기록에 남겨 실패하거나 거절된 것도 센다. 낱말을 주면 저장소 언어를 읽지 않는다. 후보 저장소와 SKILL.md를 읽다가 GitHub 호출 한도에 걸리면 그때까지 찾은 후보만 준다. |
| `recommend_setting` | 고른 스킬 하나를 AI 세팅 항목으로 검토 대기에 올린다. 서버가 저장소 조건을 다시 보고 지금 커밋에 고정한 주소를 적는다. 바깥 스킬의 본문은 넣지 않는다. 같은 스킬은 반려된 것까지 한 번만 올린다(owner/repo는 대소문자를 가리지 않는다). 하루 10개까지. GitHub를 부르기 전에 저장소 이름을 기록에 남기고 `find_skills`와 같은 하루 조회 한도를 쓴다. |

바깥 스킬은 남이 쓴 글이라 깔지도 따르지도 않는다. 승인하는 사람이 승인 화면의 출처를 열어 원문을 읽고 정한다. 승인하면 선택 세팅이 되고, 그 전에는 아무도 받지 않는다. GitHub로 나가는 것은 검색 낱말, 언어를 읽으려고 보내는 설정의 저장소 이름(비공개인지 알려고 먼저 조회한다), 추천할 때 에이전트가 고른 저장소 이름과 경로다. 이 가운데 검색 낱말과 추천한 저장소 이름이 `skill_searches`에 남는다. 비공개 저장소를 추천하려 하면 없는 저장소와 같은 문장으로 거절해 있는지 드러내지 않는다. 서버가 낱말은 영어 기술 이름 모양으로, 저장소와 경로는 GitHub 스킬 파일 모양으로 제한하고, 비밀 값처럼 보이면 보내지 않는다. 검색 한도와 추천 한도는 프로젝트를 잠그고 센다.

## 확인한 것

이 컴퓨터에 Codex 0.170.0과 Gemini CLI 0.68.0을 npm으로 깔아서 봤다.

- Codex: 서버 설정을 명령줄(`-c mcp_servers.garlic.url=…`, `-c mcp_servers.garlic.bearer_token_env_var="GARLIC_TOKEN"`)로 넘겨 배포한 서버의 `garlic` 프로젝트에 붙였다. 도구 9개가 보였고 `brief`를 `frontend`로 불러 답을 받았다. `AGENTS.md`를 지침으로 받았고, 그 지침대로 규칙 파일을 열었다.
- Codex: 이 폴더를 믿지 않은 상태에서는 `.codex/config.toml`을 읽지 않는다는 경고가 나왔다. 저장소의 설정 파일로 붙는 것은 보지 않았다.
- Gemini CLI: 믿지 않은 폴더에서는 `garlic`이 Disabled로 나왔다. 폴더 신뢰는 0.68.0에서 기본으로 켜져 있다. 이번 실행만 믿게 하는 `--skip-trust`로 다시 보니 로그인 방법을 정하라고 해서 멈췄다.
- 훅 연결 두 개는 시험(`plugin/hooks/other-tools.test.mjs`)으로만 봤다. 받는 값과 돌려주는 값은 아래 소스에서 옮겼다.

## 확인하지 못한 것

- Codex와 Gemini CLI의 실제 세션에서 훅이 도는지. Codex는 훅을 사람이 믿어야 돌고, 그 단계를 건너뛰는 실행은 하지 않았다.
- Gemini CLI가 실제로 붙는지. 로그인이 필요하다.
- 개인 구글 계정으로 Gemini CLI를 쓸 수 있는지. Gemini CLI README에 무료 개인 사용자와 Google AI Pro/Ultra는 2026-06-18에 Antigravity CLI로 옮겼다고 적혀 있다. 지금 Gemini CLI는 Code Assist Standard/Enterprise와 유료 API 키, Vertex 키를 받는다. 무료 AI Studio 키가 되는지는 문서마다 다르다.
- Antigravity CLI. 보지 않았다.
- Cursor로 실제로 붙는지. 데스크톱과 클라우드 에이전트 모두 사람이 로그인해야 한다. 클라우드 에이전트의 돌아오는 주소는 문서에 적힌 값(`https://www.cursor.com/agents/mcp/oauth/callback`)만 받는다. 값이 바뀌면 `OAuthRules.HOSTED_REDIRECTS`와 화면의 `agentLogin.ts`를 같이 고친다.
- 윈도우. 훅 명령의 `$(…)`와 `$GEMINI_PROJECT_DIR`는 맥과 리눅스의 셸 기준이다.

## 정하지 않은 것

- Garlic을 쓰는 다른 저장소에 Codex와 Gemini CLI의 훅을 거는 방법. 후보는 둘이다. 하나는 Codex 플러그인과 Gemini CLI 확장으로 따로 묶는 것이고, 다른 하나는 훅 파일을 저장소에 복사해 두는 것이다. 지금 `init-project` 스킬은 Claude Code용 파일만 만든다.
- 팀원이 저장소의 서버 설정 대신 자기 컴퓨터의 전역 설정(`~/.codex/config.toml`, `~/.gemini/settings.json`)에 서버를 적게 할지. 그러면 저장소의 주소를 바꾸는 PR로 토큰이 새는 길이 없어진다. 대신 팀원마다 손으로 넣어야 한다.
- Gemini CLI 대신 Antigravity CLI를 지원할지.
- Cursor의 훅을 Codex, Gemini CLI처럼 `plugin/hooks/`에 연결할지.

## 확인한 문서 (2026-11-18)

Codex. `developers.openai.com/codex/…`는 `learn.chatgpt.com/docs/…`로 넘어간다.

- https://learn.chatgpt.com/docs/extend/mcp?surface=cli
- https://learn.chatgpt.com/docs/hooks
- https://learn.chatgpt.com/docs/agent-configuration/agents-md
- https://learn.chatgpt.com/docs/build-skills
- https://github.com/openai/codex 의 `README.md`, `docs/config.md`, `codex-rs/hooks/schema/generated/*.schema.json`, `codex-rs/hooks/src/engine/command_runner.rs`, `codex-rs/core/src/tools/hook_names.rs`, `codex-rs/core/src/tools/handlers/apply_patch.rs`, `codex-rs/apply-patch/src/parser.rs` (main 브랜치)

Gemini CLI:

- https://geminicli.com/docs/tools/mcp-server/
- https://geminicli.com/docs/hooks/
- https://geminicli.com/docs/hooks/reference/
- https://geminicli.com/docs/cli/gemini-md/
- https://geminicli.com/docs/cli/trusted-folders/
- https://github.com/google-gemini/gemini-cli 의 `README.md`, `packages/core/src/hooks/types.ts`(v0.68.0), `packages/core/src/tools/definitions/base-declarations.ts`, `packages/cli/src/config/settings.ts`, `packages/cli/src/utils/envVarResolver.ts`

Cursor(Grok Build). `cursor.com/docs`는 `docs.grok.com`으로 넘어간다.

- https://docs.grok.com/build/agents-window/mcp
- https://docs.grok.com/build/agents-window/cloud-agent
- https://docs.grok.com/build/agents-window/cloud-agent/setup
- https://docs.grok.com/build/features/mcp-servers

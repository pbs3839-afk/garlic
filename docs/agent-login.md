# 에이전트의 구글 로그인 (설계)

에이전트가 토큰을 복사해 넣지 않고 구글 로그인으로 Garlic에 붙게 하는 설계다. 2026-11-18에 썼고, 같은 날 사람이 아래 "정할 것" 8가지를 모두 추천대로 정했다.

Claude Code에서 `/mcp`를 열고 garlic을 고르면 브라우저가 열린다. 구글로 로그인하고(이미 Garlic 화면에 로그인했으면 건너뛴다) "이 에이전트를 프로젝트 garlic에 붙인다"를 누르면 끝이다. 토큰은 Claude Code가 받아 보관하고 사람은 보지 않는다. 사람 없이 도는 에이전트(GitHub Actions, 예약 실행)는 지금의 에이전트용 토큰(`garlic_m_`)을 그대로 쓴다.

## 확인한 문서 (2026-11-18)

| 문서 | 확인한 것 |
| --- | --- |
| MCP 규격 인증, 최신판 2026-07-28. https://modelcontextprotocol.io/specification/2026-07-28/basic/authorization 과 하위 쪽 `authorization-server-discovery`, `client-registration`, `security-considerations`, 그리고 `basic/security_best_practices`, `changelog` | 401에 `WWW-Authenticate: Bearer resource_metadata="..."`, 보호된 자원 메타데이터(RFC 9728)는 `/.well-known/oauth-protected-resource/{MCP 경로}`를 먼저 찾는다. 인증 서버 메타데이터(RFC 8414). PKCE S256 필수(`code_challenge_methods_supported`가 없으면 클라이언트가 멈춘다). 클라이언트 등록은 미리 등록, 클라이언트 ID 메타데이터 문서(CIMD), 동적 등록(DCR) 순이고 DCR은 이 판에서 "deprecated"가 됐다. 인증 요청과 토큰 요청에 `resource`(RFC 8707)가 꼭 들어가고 서버는 토큰의 받는 곳을 확인해야 한다. 공개 클라이언트의 갱신 토큰은 쓸 때마다 바꿔야 한다. 돌아오는 주소는 localhost나 HTTPS만, 등록한 값과 정확히 같아야 한다. 인증 응답에 `iss`를 넣는 것이 이 판에서 새로 생겼다. 동의 화면에는 클라이언트 이름, 범위, 돌아갈 주소의 호스트를 보여야 한다 |
| Claude Code MCP. https://code.claude.com/docs/en/mcp | 401이나 403을 받으면 위 메타데이터를 찾아 `/mcp`에서 브라우저 로그인을 한다(`claude mcp login 이름`도 있다). DCR과 CIMD를 둘 다 쓴다. 돌아오는 주소는 `http://localhost:임의 포트/callback`. 갱신 토큰으로 스스로 갱신한다. `.mcp.json`에 `Authorization` 헤더가 있으면 서버가 거절해도 OAuth로 넘어가지 않는다. 헤더를 빼야 로그인한다 |
| Claude Code 훅. https://code.claude.com/docs/en/hooks | 훅 종류 `mcp_tool`이 있다. 훅이 설정된 MCP 서버의 도구를 직접 부르고 Claude Code의 로그인 연결을 쓴다. 도구의 글 답을 명령 훅의 출력처럼 읽는다. 넘기는 값은 `${tool_input.file_path}`처럼 훅 입력에서만 꺼낸다. 연결이 안 됐거나, 오류거나, 시간이 넘으면 막지 않고 통과한다. 세션 시작 훅에서는 돌지 않는다. 일반 명령 훅이 MCP의 OAuth 토큰을 꺼내는 방법은 문서에 없다 |
| Codex. https://learn.chatgpt.com/docs/extend/mcp?surface=cli | `codex mcp login`. CIMD를 먼저 쓰고 안 되면 DCR. 돌아오는 주소는 `http://127.0.0.1/callback`(포트를 바꿀 수 있다) |
| Gemini CLI. https://github.com/google-gemini/gemini-cli/blob/main/docs/tools/mcp-server.md | `/mcp auth`. DCR. 돌아오는 주소는 `http://localhost:임의 포트/oauth/callback`. 토큰은 `~/.gemini/mcp-oauth-tokens.json` 파일에 둔다 |
| Cursor(Grok Build). https://docs.grok.com/build/agents-window/mcp (2026-12-07) | 데스크톱은 `.cursor/mcp.json`, 클라우드 에이전트는 cursor.com/agents에 사람이 더한 서버를 쓴다. 사람마다 OAuth로 로그인하고 클라우드는 Cursor 서버가 토큰을 맡는다. DCR이나 미리 받은 CLIENT_ID. 돌아오는 주소는 데스크톱 `http://localhost:8787/callback`, 웹과 클라우드 에이전트 `https://www.cursor.com/agents/mcp/oauth/callback` |
| Spring. https://github.com/spring-ai-community/mcp-security, https://docs.spring.io/spring-authorization-server/reference/guides/how-to-dynamic-client-registration.html, https://docs.spring.io/spring-security/reference/servlet/oauth2/resource-server/protected-resource-metadata.html | Spring AI의 MCP 보안 모듈(`mcp-security`)은 커뮤니티 프로젝트이고 API가 바뀔 수 있다고 적혀 있다. Spring Security가 필요하고 JWT만 받는다. Spring Authorization Server 1.5.8의 동적 등록은 미리 받은 등록용 토큰이 있어야 해서 Claude Code처럼 아무 준비 없이 등록하는 클라이언트를 받지 못한다. RFC 8707은 문서에 없다 |

문서는 하위 에이전트가 읽어 요약했다. 규격의 따옴표 문장은 원문이지만 만들 때 원문을 한 번 더 본다.

## 사람이 붙이는 순서 (2026-12-08)

팀원은 커넥터 주소 하나로 붙는다. 플러그인과 저장소 파일은 고르는 것이다.

1. 초대 링크로 수락하면 그 프로젝트의 에이전트 연결 화면(`/p/키/connect?joined=1`)으로 간다. 맨 위가 "Claude에 연결"이다. 나중에 하려면 프로젝트 홈 링크를 누른다.
2. claude.ai(웹, 데스크톱 앱, 모바일): "Claude 연결 시작"을 누른다. 커넥터 주소(`https://서버/p/키/mcp`)를 복사한다. claude.ai의 설정 → 커넥터 → "사용자 지정 커넥터 추가"에 이름 Garlic과 그 주소를 넣고 연결한다. 열린 동의 화면에서 "붙이기"를 누른다. 시작을 누른 뒤 10분 안에 해야 한다(아래 "막는 것" 표의 "남이 시작한 로그인을 내가 승인하게 만들기").
3. Claude Code: 저장소 폴더에서 `claude mcp add --transport http garlic https://서버/p/키/mcp`를 한 번 돌리고 `/mcp`에서 로그인한다. 돌아가는 곳이 이 컴퓨터라 시작 단추는 누르지 않는다.
4. 연결을 열면 서버가 MCP `instructions`로 작업 전에 brief를, 역할을 모르면 role 없이 brief를 부르라고 알려 준다. 에이전트는 role 없이 brief를 불러 설정의 "저장소"에 적은 저장소와 파트 경로를 보고, 고치는 경로에 맞는 파트로 다시 부른다. `claim_area`가 겹쳐 거절되거나 brief에 내 브랜치가 아닌 살아 있는 표시가 있으면 그 영역은 고치지 않고 사람에게 알린다. 사람이 새 메시지를 보내면 승인과 할 일이 바뀌었을 수 있으니, 그 일과 관련되면 brief를 다시 부른다.
5. 파일 수정 전 훅(남의 작업 영역 막기)과 Garlic 스킬이 필요한 팀만 저장소에 플러그인을 둔다(`garlic:init-project`).

## 흐름

1. Claude Code가 `POST /p/garlic/mcp`를 토큰 없이 보낸다.
2. 서버가 401과 `WWW-Authenticate: Bearer resource_metadata="https://서버/.well-known/oauth-protected-resource/p/garlic/mcp", scope="mcp"`를 준다.
3. Claude Code가 그 주소에서 `resource`(`https://서버/p/garlic/mcp`)와 `authorization_servers`(`https://서버`)를 읽고, `https://서버/.well-known/oauth-authorization-server`에서 각 주소와 지원하는 것을 읽는다.
4. Claude Code가 자기를 등록한다(정할 것 1). 돌아오는 주소는 `http://localhost:포트/callback`이다.
5. 브라우저로 `GET /oauth/authorize?client_id&redirect_uri&code_challenge&code_challenge_method=S256&state&resource&scope`를 연다. 서버는 클라이언트, 돌아오는 주소, PKCE, `resource`를 확인한다. 하나라도 틀리면 돌려보내지 않고 오류 쪽을 보여 준다(열린 리다이렉트를 막는다). 맞으면 요청을 서버 메모리에 10분 두고, 이 브라우저에 쿠키(`__Host-garlic_agent_login`)를 심고, 동의 화면 `/connect-agent?request=값`으로 보낸다. 동의는 이 쿠키가 있는 브라우저에서만 된다. 프로젝트가 있는지는 여기서 보지 않고 동의 화면이 자리와 같이 본다.
6. 로그인하지 않았으면 동의 화면이 구글 로그인(`/auth/google?next=/connect-agent?request=값`)으로 보낸다. 지금의 로그인을 그대로 쓴다.
7. 동의 화면이 클라이언트 이름(스스로 적은 이름이라 확인하지 않았다고 표시), 돌아갈 곳(이 컴퓨터의 프로그램), 프로젝트, 내 이름, 할 수 있는 일을 보여 준다. 프로젝트는 `resource` 주소로 정해진다. 고르는 칸은 없다. 그 프로젝트에 자리가 없으면 붙일 수 없다고 알린다.
8. "붙이기"를 누르면 화면이 `POST /api/agent-login/requests/{값}/approve`(세션, CSRF 헤더)를 부르고, 서버가 돌아갈 주소(`redirect_uri?code&state&iss`)를 답으로 준다. 화면이 그 주소로 옮겨 간다. "거절"은 `error=access_denied`로 돌려보낸다.
9. Claude Code가 `POST /oauth/token`에 `code`, `code_verifier`, `redirect_uri`, `client_id`, `resource`를 보낸다. 서버는 코드(1분, 한 번만)와 PKCE와 나머지가 모두 맞으면 접근 토큰과 갱신 토큰을 준다.
10. 이후 Claude Code가 `Authorization: Bearer 접근 토큰`으로 MCP를 부른다. 접근 토큰이 끝나면 갱신 토큰으로 새로 받는다.

동의 요청을 폼으로 보내지 않고 화면이 답의 주소로 옮겨 가는 것은 CSP의 `form-action 'self'` 때문이다. 폼을 보내고 localhost로 넘겨주면 브라우저가 막는다. 구글 로그인을 링크로 보낸 것과 같은 이유다.

## 발급하는 토큰

- 접근 토큰 `garlic_t_…`, 갱신 토큰 `garlic_r_…`. 지금 토큰처럼 무작위 32바이트이고 DB에는 SHA-256 해시만 둔다. 바꿔 준 갱신 토큰은 `garlic_r_첫 값.새 값`이다. 첫 값은 그 연결에서 처음 준 갱신 토큰이라, 오래된 토큰도 어느 연결의 것인지 알 수 있다. 앞머리가 `garlic_`이라 항목이나 작업 기록에 섞이면 지금의 비밀 값 검사가 잡는다.
- 토큰 하나는 프로젝트 하나에만 통한다. `resource`로 정한 프로젝트와 주소의 프로젝트가 다르면 401이다. 다른 프로젝트의 토큰으로 넘어가지 못한다.
- 범위(scope)는 둘이다. `mcp`는 도구와 경로 확인을 열고, `claims`는 경로 확인(`/claims/check`)과 프로젝트 소식(`/claims/news`)만 연다(훅 전용, 정할 것 5). 범위 밖의 주소는 403 `insufficient_scope`다.
- 누가 불렀는지는 지금처럼 `Caller`로 넘긴다. 이름은 그 프로젝트에서 그 사람의 이름(`project_people.name`)이다. 요청마다 그 사람의 자리가 살아 있는지 본다. 자리를 잃으면 토큰도 바로 막힌다.
- 기한(정할 것 3): 접근 토큰 1시간. 갱신 토큰은 쓸 때마다 새로 주고, 30일 동안 안 쓰면 끝나고, 처음 로그인부터 90일이 지나면 다시 로그인한다. 이미 바꾼 옛 갱신 토큰이 다시 오면, 몇 번 전의 것이든 훔친 것으로 보고 그 연결을 끊는다. 바로 전 토큰만 바꾼 뒤 10초 동안 끊지 않고 거절한다.
- 폐기: 에이전트 연결 화면의 "로그인으로 붙은 에이전트"에서 내 것을 끊는다. 주인은 팀원 것도 끊는다. Claude Code의 로그아웃이 부르는 폐기 주소(RFC 7009)도 둔다.
- 한 사람이 한 프로젝트에 둘 수 있는 연결은 10개다. 넘으면 동의 화면에서 안 쓰는 연결을 끊으라고 한다.

### 어느 표에 두나

`members`로는 안 된다. `members`는 줄 하나가 토큰 하나이고 토큰 해시를 바꾸지 못하게 트리거가 막는다. 접근 토큰이 한 시간마다 바뀌니 한 시간마다 줄이 늘고, 줄은 지우지 못해서 끝없이 쌓인다. 갱신 토큰을 바꾸는 것도 트리거가 막는다. 그래서 새 표 둘을 둔다(정할 것 4).

| 변경 파일 | 표 | DB가 막는 것 |
| --- | --- | --- |
| `0019_agent_clients` | `agent_clients`. 동적 등록한 클라이언트. 이름, 돌아오는 주소 목록, 등록한 곳, 등록한 때, 마지막으로 쓴 때 | 지우기, 등록한 뒤 이름과 주소 바꾸기, localhost가 아닌 돌아오는 주소 |
| `0020_agent_logins` | `agent_logins`. 로그인으로 붙은 연결 하나. 프로젝트, 사람, 클라이언트, 지금 접근 토큰과 갱신 토큰의 해시, 첫 갱신 토큰의 해시(`prev_refresh_hash`. 처음에는 바로 전 토큰의 해시였다), 각 기한, 만든 때, 마지막으로 쓴 때, 끊은 때와 끊은 사람 | 지우기, 프로젝트와 사람과 클라이언트 바꾸기, 끊은 연결 되살리기, 90일 넘는 기한, 자리 없는 사람의 연결 |

번호는 `feat/tasks`가 0016~0018을 쓰고 있어서 0019부터 잡았다. 합치는 순서에 따라 바꾼다. 아직 받지 않은 인증 코드와 동의 전 요청은 지금의 `PendingLogins`처럼 서버 메모리에 둔다.

## 훅의 자격

파일 수정 전 훅(`claim-check.mjs`)은 지금 `GARLIC_TOKEN`으로 `/p/{키}/claims/check`를 부른다. 로그인으로 받은 토큰은 Claude Code가 들고 있어서 이 훅이 꺼낼 수 없다(문서에 방법이 없다). 정할 것 5다.

| 안 | 하는 일 | 좋은 점 | 나쁜 점 |
| --- | --- | --- | --- |
| A. 훅만 토큰 | MCP는 로그인, 훅은 지금처럼 `GARLIC_TOKEN` | 바꿀 것이 없다 | 토큰을 넣는 일이 그대로 남는다. 이번 일의 목적이 반만 된다 |
| B. 훅이 MCP 도구를 부른다 | 훅을 Claude Code의 `mcp_tool` 종류로 바꾸고 서버에 경로 확인 도구를 더한다. 훅이 Claude Code의 로그인 연결을 그대로 쓴다 | 훅에 자격이 따로 필요 없다 | 도구에 넘길 수 있는 것은 훅 입력의 값(고치려는 파일의 절대 경로, 작업 폴더)뿐이다. 지금 브랜치와 저장소 루트는 git에서 읽어야 하는데 이 종류의 훅은 명령을 돌리지 못한다. "내 표시"를 사람과 브랜치로 가리므로 브랜치 없이는 판단할 수 없다. 연결이 안 됐거나 시간이 넘으면 막지 않고 통과한다. Codex와 Gemini에는 같은 것이 없다 |
| C. 훅이 따로 로그인 | 플러그인에 로그인 스킬(`garlic:login`)과 스크립트를 넣는다. 한 번 브라우저로 로그인해 훅 전용 갱신 토큰(경로 확인과 프로젝트 소식 읽기만 된다)을 `~/.garlic/credentials.json`(본인만 읽기)에 둔다. 훅은 이 파일로 접근 토큰을 받아 쓴다. 파일이 없으면 세션 시작 훅이 이 스킬을 돌리라고 알린다 | 환경 변수가 필요 없고 Dock으로 연 앱도 읽는다. Codex, Gemini 훅도 같이 쓴다. 토큰이 경로 확인과 프로젝트 소식만 열어서 새도 항목을 쓰지 못하고, 읽는 것은 소식 줄(승인된 항목, 할 일 제목)뿐이다 | 로그인을 두 번 한다(MCP 한 번, 훅 한 번). 파일에 토큰이 남는다(지금의 `~/.zshrc`와 같은 위험이고 범위가 좁다). 윈도우에서는 파일 권한이 맥만큼 좁지 않다 |

B는 훅 문서(https://code.claude.com/docs/en/hooks)의 "도구의 글 답을 명령 훅의 출력처럼 읽는다", "`${tool_input.file_path}`처럼 훅 입력을 넣는다"를 보고 판단했다. 훅 입력에 브랜치가 없어서 B만으로는 안 된다. 그래서 C를 추천한다.

## 지금의 토큰과 같이 쓰기

서버는 둘 다 받는다. `Authorization`의 앞머리로 가른다. `garlic_m_`는 지금처럼 `members`에서, `garlic_t_`는 `agent_logins`에서 찾는다. 401의 `WWW-Authenticate`에는 언제나 `resource_metadata`를 싣는다. 토큰을 쓰는 클라이언트는 이 값을 무시한다.

Claude Code는 `.mcp.json`에 `Authorization` 헤더가 있으면 로그인하지 않는다. 그래서 저장소의 `.mcp.json`에서 헤더를 빼고, 사람 없이 도는 에이전트는 따로 설정한다(예: GitHub Actions에서 `claude mcp add --transport http --header "Authorization: Bearer $GARLIC_TOKEN"`로 붙인다). 한 파일로 둘 다 할 수는 없다.

바꿔 가는 순서:

1. 서버에 로그인을 더해 올린다. `.mcp.json`은 그대로라 모두 지금처럼 토큰으로 붙는다.
2. 몇 사람이 `claude mcp add --transport http --scope user garlic-login https://서버/p/garlic/mcp`로 따로 붙여 로그인을 해 본다.
3. 저장소의 `.mcp.json`에서 헤더를 빼는 PR을 올린다. 에이전트 연결 화면은 "로그인으로 붙기"를 먼저 보여 주고, 토큰 발급은 "사람 없이 도는 에이전트용"으로 남긴다. `setup-check`, `init-project` 스킬과 플러그인 시험의 `.mcp.json` 확인도 같이 바꾼다.
4. 훅을 정할 것 5대로 바꾼다.

## 막는 것

| 막는 것 | 어떻게 |
| --- | --- |
| 열린 리다이렉트 | 돌아오는 주소는 등록한 값과 정확히 같아야 한다(localhost는 포트만 달라도 받는다, RFC 8252). 클라이언트나 주소가 틀리면 돌려보내지 않고 오류 쪽을 보인다. 돌아오는 주소는 localhost와 바깥 서비스의 정해진 주소만 받는다(정할 것 2). Cursor 클라우드 에이전트 `https://www.cursor.com/agents/mcp/oauth/callback`(2026-12-07), Claude `https://claude.ai/api/mcp/auth_callback`과 `https://claude.com/api/mcp/auth_callback`(2026-12-08)이다. 바깥 주소는 글자 하나까지 같아야 하고 포트 예외가 없다 |
| 코드 가로채기 | PKCE S256만 받는다. 코드는 1분, 한 번만 쓰고, 두 번 오면 그 코드로 만든 연결을 끊는다. 코드는 클라이언트, 돌아오는 주소, `resource`에 묶는다 |
| 다른 프로젝트로 넘어가기 | 토큰은 `resource`의 프로젝트 하나에 묶는다. `resource`가 없거나 이 서버의 MCP 주소가 아니면 거절한다. 요청마다 주소의 프로젝트와 토큰의 프로젝트, 그 사람의 자리를 본다 |
| 남이 시작한 로그인을 내가 승인하게 만들기 | 동의 요청은 로그인을 시작한 브라우저의 쿠키에 묶는다. 남이 보낸 동의 링크를 열면 요청이 없다고 나온다. 남이 `/oauth/authorize` 주소를 그대로 보내면 내 브라우저에 새 요청이 생겨 동의 화면이 뜬다. 돌아오는 주소가 localhost면 코드가 내 컴퓨터로 와서 남에게 가지 않는다. 바깥 서비스(Claude, Cursor) 주소면 코드가 그 서비스로 가고, 남이 자기 계정에서 시작한 로그인이면 남의 Claude나 Cursor가 그 코드를 토큰으로 바꿀 수 있다. 그래서 바깥 서비스로 돌아가는 요청은 그 사람이 에이전트 연결 화면에서 그 서비스의 "연결 시작"(`POST /api/projects/{키}/agent-logins/hosted-start/{claude|cursor}`)을 누른 뒤 10분 안에 새로 시작한 것만 붙인다. 시작 표시는 서비스마다 따로다. Claude를 눌렀으면 Cursor 요청은 붙지 않는다. 누르기 전에 만들어진 요청(남이 보낸 링크로 생긴 것)은 누른 뒤에도 붙지 않는다. 시작 표시는 사람과 프로젝트에 묶이고 요청 하나에 묶이지 않는다. 그래서 누른 뒤 10분 안에 남이 보낸 `/oauth/authorize` 주소를 새로 열면 그 요청은 붙일 수 있다. 로그인은 그 서비스가 시작하므로 Garlic이 그 요청이 내 계정에서 왔는지 미리 알 방법이 없다. 이때 막는 것은 동의 화면의 경고와 사람의 판단뿐이다. 화면 안내는 받은 링크를 다시 열지 말고 그 서비스(claude.ai 설정의 커넥터, cursor.com/agents)에서 다시 연결하라고 적는다. 누르지 않았으면 동의 화면에 붙이기 단추가 없고 서버도 `hosted_not_started`로 거절한다. 한 번 붙이면 시작 표시를 지운다. Claude와 Cursor의 콜백이 state를 그 브라우저의 로그인에 묶어 확인하는지(RFC 6749 10.12)는 보지 못했다. 돌아갈 주소에는 쿼리(?)를 받지 않고, 동의 화면에 주소 전체를 보인다 |
| 동의 화면 속이기(클릭재킹) | 지금의 `frame-ancestors 'none'`로 다른 사이트가 틀에 넣지 못한다. 승인은 세션과 CSRF 헤더가 있는 요청으로만 한다 |
| 토큰이 로그에 남기 | 토큰, 코드, verifier, 갱신 토큰을 로그와 오류 문장에 넣지 않는다. 토큰 주소의 답은 `Cache-Control: no-store`. 토큰은 주소(쿼리)로 받지 않는다 |
| 등록 남용 | 동적 등록은 한 곳(IPv6는 앞 48비트, `AgentClientService.SOURCE_PREFIX_BITS`)에서 한 시간에 10번(Claude가 내보내는 주소 범위는 범위 전체를 한 곳으로 보고 한 시간에 300번). 쓰는 등록은 1만 개까지다. 최근 30일에 쓴 등록을 세되, 만든 지 한 시간이 지나도록 토큰을 한 번도 받지 않은 등록은 세지 않는다(`countInUse`). 세지 않는 등록이 쌓이지 않게, 쓰는지와 상관없이 24시간 안에 새로 만든 등록이 5만 개(`MAX_CREATED`)에 닿으면 받지 않는다. 누가 이 한도를 채우면 새 등록이 길게는 하루 막힌다. 이름은 100자이고 보이지 않는 글자를 지운다. 돌아오는 주소는 5개까지, localhost와 바깥 서비스(Claude, Cursor)의 정해진 주소만. 30일 쓰지 않은 등록은 받지 않는다. "쓴" 시각은 토큰을 받거나 갱신할 때 바뀐다. 주소로 밝히는 프로그램(CIMD)은 사람이 "붙이기"를 누를 때도 바뀐다. 모두가 줄 하나를 같이 써서, 그러지 않으면 30일 동안 아무도 쓰지 않은 뒤에는 다시 붙일 수 없다. `/oauth/authorize`를 여는 것만으로는 바뀌지 않아서, 남이 인가 주소를 열어 버려진 등록을 살려 둘 수 없다 |
| 맞혀 보기, 모두의 로그인 막기 | 틀린 접근 토큰, 갱신 토큰, 코드는 지금의 `TokenAttempts`로 같이 센다. 기한만 지난 진짜 접근 토큰은 세지 않는다. 동의 전 요청은 한 곳(IPv6는 /64)에 20개, 한 프로그램에 20개까지(CIMD 프로그램과 Claude·Cursor로 돌아가는 요청은 여러 사람이 같은 client_id를 쓸 수 있어서 프로그램 한도를 두지 않는다. 두면 남이 그 client_id로 인가 주소를 20번 열어 모두를 10분 막는다). Claude가 내보내는 주소 범위(`garlic.agent-login.shared-sources`, 기본 `160.79.104.0/21`)에서 온 토큰 요청과 폐기 요청은 틀려도 세지 않는다. 프로그램마다 세면 CIMD 프로그램은 쓰는 사람 모두가 같은 client_id라서, 한 사람이 틀린 코드를 30번 보내 그 프로그램을 쓰는 모두를 15분 막는다. 코드와 갱신 토큰은 추측할 수 없는 무작위 값이라 세지 않아도 맞혀 볼 수 없다. 갱신 토큰을 다른 프로그램이 내면 그 연결을 끊는다(`reuse`). 그 범위의 MCP 호출은 틀린 토큰을 세지 않는다. 토큰은 256비트 무작위라 맞혀 볼 수 없고, 세면 한 사람이 Claude를 쓰는 모두를 막는다 |
| 자리를 잃은 사람의 토큰 | 자리를 빼는 코드는 `SeatRepository.leave`를 거치고, 그것이 같은 묶음 안에서 그 사람의 연결을 모두 끊는다(2026-11-24 전에는 DB 트리거 `project_people_after_update`). 다시 들어와도 옛 토큰은 살아나지 않는다. 화면에 자리 빼기 기능은 아직 없다 |
| 바깥 주소 부르기(SSRF) | CIMD(2026-12-08)로 client_id가 https 주소면 서버가 그 문서를 읽는다(`CimdClients`, `HttpCimdFetcher`). 주소는 https, 443 포트, 소문자 호스트 이름(숫자 주소, localhost 안 됨), 경로가 있고 쿼리·조각·사용자 정보·점 경로가 없고 255자까지. 호스트의 모든 주소가 공인이어야 한다(루프백, 사설, 링크 로컬, CGNAT, ULA, IPv4·IPv6 문서용, 멀티캐스트, IPv4를 품은 IPv6(대응, 호환, NAT64, 6to4), IETF용 `2001::/23`(Teredo, 벤치마킹, ORCHID)를 막는다). 확인한 주소로 바로 소켓을 열고 TLS 인증서는 원래 호스트 이름으로 확인한다. 확인한 뒤 이름을 다시 찾지 않아서, 다시 찾을 때 안쪽 주소를 주는 공격(DNS 리바인딩)이 닿지 않는다. 프록시를 쓰지 않고, 넘겨주기를 따르지 않고(200이 아니면 거절), 나눠 보내는 답을 받지 않고, 본문 5KB까지만 읽는다. 이름 찾기, 연결, TLS, 읽기는 따로 둔 스레드(16개까지)에서 하고 요청 스레드는 5초만 기다린다. 5초가 지나면 소켓을 닫는다. TLS 레코드 안에서 조금씩 흘려 보내도 5초에 끊긴다. 스레드 16개가 다 차면 바로 "밀려 있어요"로 거절한다. 상대가 보낸 상태 줄은 숫자만 로그에 남긴다. 읽은 문서는 1시간, 실패는 1분 기억한다. 기억에 없는 문서 읽기는 한 곳에서 한 시간 20번, 전체 300번까지. 누가 이 한도를 다 써도 하루 안에 정상으로 읽은 문서는 그대로 쓴다. 문서를 읽지 못할 때도 같다. 문서가 틀린 내용으로 바뀌면 전에 받은 것을 쓰지 않는다. 기억은 서버 메모리라, 서버를 다시 띄운 직후 누가 전체 300번을 먼저 쓰면 한 시간 동안 CIMD 로그인이 막힐 수 있다. `redirect_uris` 가운데 받을 수 없는 주소는 빼고 받고, 받을 수 있는 것이 하나도 없으면 거절한다 |

## 만드는 방법

직접 만든다(정할 것 6). 지금 서버는 Spring Security 없이 필터로 지키고, 구글 로그인도 JDK로 직접 만들었다. Spring의 MCP 보안 모듈은 커뮤니티 것이고 JWT만 받으며, Spring Authorization Server의 동적 등록은 Claude Code의 등록 방식을 받지 못한다. 넣으면 모든 요청이 Spring Security를 지나게 되어 지금의 필터를 다시 짜야 한다. 직접 만들 범위는 인증 코드와 갱신 두 가지, 공개 클라이언트, S256 하나라서 작다.

만드는 파일(안): `garlic/agentlogin/`에 메타데이터 두 주소, 등록, 인증, 토큰, 폐기 주소와 메모리의 요청과 코드. `TokenFilter`는 앞머리로 갈라 새 표에서 찾는다. 화면은 동의 화면 하나와 에이전트 연결 화면의 안내, 연결 목록.

## 만든 것 (2026-11-19)

서버, 화면, 플러그인을 만들었다. 저장소의 `.mcp.json`, `.codex/`, `.gemini/`는 아직 바꾸지 않았다(아래 "남은 것").

| 파일 | 하는 일 |
| --- | --- |
| `migrations/0019_agent_clients.sql` | 등록한 프로그램. 돌아갈 주소는 5개까지. 주소 모양의 CHECK는 0025에서 지웠고 서버(`OAuthRules.allowedRedirect`)가 본다. 등록 뒤 이름과 주소를 바꾸지 못하고 지우지 못한다 |
| `migrations/0020_agent_logins.sql` | 로그인으로 붙은 연결. 자리 없는 사람의 연결, 90일 넘는 연결, 사람·프로젝트·프로그램·범위·끝나는 때 바꾸기, 옛 값을 남기지 않는 갱신, 끊은 연결 되살리기, 지우기를 DB가 막는다 |
| `garlic/agentlogin/service/HostedService`, `HostedStarts` | 바깥 서비스(Claude, Cursor)와 그 돌아갈 주소, 사람·프로젝트·서비스마다 10분 동안 한 번 쓰는 연결 시작 표시. 서버 메모리에만 둔다 |
| `garlic/agentlogin/service/OAuthRules` | 받는 곳에서 프로젝트 읽기, 돌아갈 주소 확인(RFC 8252의 포트 예외, 바깥 서비스의 정해진 주소), 범위, PKCE S256. DB 없이 돈다 |
| `controller/OAuthMetadataController` | `/.well-known/oauth-protected-resource/p/{키}/mcp`, `/.well-known/oauth-authorization-server` |
| `controller/ClientRegistrationController`, `service/AgentClientService` | `POST /oauth/register`. 한 곳에서 한 시간에 10번(`garlic.agent-login.register-per-hour`), Claude 주소 범위는 범위 전체로 300번(`garlic.agent-login.shared-register-per-hour`), 전체 1만 개 |
| `service/CimdClients`, `service/HttpCimdFetcher` | client_id가 https 주소인 프로그램(CIMD). 문서를 읽고 확인한다. 사람이 처음 "붙이기"를 누를 때 `agent_clients`에 `cimd_` + 주소의 SHA-256(base64url)으로 그때의 이름과 돌아갈 주소를 남긴다. 로그인하지 않은 인가 요청만으로는 줄이 생기지 않아서, 남의 문서로 등록 한도(30일 1만 개)를 채우지 못한다. 등록 줄은 바꿀 수 없어서 문서가 바뀌면 동의 화면과 돌아갈 주소 확인은 새 문서를, 연결 목록의 이름은 처음 본 이름을 쓴다. `cimd_`로 시작하는 client_id를 직접 보내면 모르는 프로그램이다 |
| `garlic/auth/SharedSources` | 여러 사람이 같이 쓰는 바깥 서비스의 내보내는 주소 범위. 기본은 Claude의 `160.79.104.0/21`이고 `garlic.agent-login.shared-sources`로 바꾼다 |
| `controller/AuthorizeController` | `GET /oauth/authorize`. 프로그램과 돌아갈 주소가 틀리면 돌려보내지 않고 이 서버의 쪽에 이유를 보인다. 맞으면 `/connect-agent?request=값`으로 보낸다 |
| `controller/ConsentController`, `service/ConsentService` | 동의 화면이 부르는 `GET /api/agent-login/requests/{값}`, `POST .../approve`, `POST .../deny`. 로그인 세션과 CSRF 헤더로 지킨다 |
| `controller/TokenController`, `service/AgentLoginService` | `POST /oauth/token`(코드, 갱신), `POST /oauth/revoke`. 폼만 받고, 주소에 붙인 값과 두 번 온 값과 `client_secret`을 받지 않는다. 코드 교환과 갱신 모두 `resource`가 있어야 하고, 코드나 연결에 묶인 프로젝트의 MCP 주소와 같아야 한다 |
| `controller/AgentConnectionController`, `service/AgentConnectionService` | `GET /api/projects/{키}/agent-logins`, `POST .../agent-logins/{번호}/revoke`. 주인은 모두의 것, 나머지는 내 것 |
| `service/PendingRequests`, `service/IssuedCodes` | 동의 전 요청(10분, 한 곳 20개, 한 프로그램 20개. CIMD 프로그램과 Claude·Cursor로 돌아가는 요청은 프로그램 한도가 없다)과 인증 코드(1분, 한 번). 서버 메모리 |
| `auth/TokenFilter` | `garlic_t_` 토큰을 `agent_logins`에서 찾는다. 401에 `resource_metadata`를 싣는다. `claims` 토큰은 `/claims/check`만 연다. 화면 주소(`/p/{키}/tasks` 같은 것)는 2026-11-20부터 서버까지 오지 않고 앞단 Nginx가 화면 파일로 준다 |
| `deploy/nginx/templates/routes.conf.template` | `/connect-agent`에 화면 파일을 준다. 2026-11-20 전에는 서버의 `ServicePage`가 줬다(결정 #25, #26) |
| `web/src/service/connect/ConnectAgent.tsx` | 동의 화면. 아래 "동의 화면"대로다. `redirectTo`가 이 컴퓨터 주소일 때만 옮겨 간다(`web/src/service/connect/agentLogin.ts`) |
| `web/src/service/connect/Connect.tsx`, `ConnectLogins.tsx` | 에이전트 연결 화면 맨 위에 "로그인으로 붙기", 그 아래 "로그인으로 붙은 에이전트" 목록과 끊기, 맨 아래 "사람 없이 도는 에이전트용 토큰" |
| `plugin/hooks/login.mjs`, `credentials.mjs`, `plugin/skills/login/` | 훅 전용 로그인(`scope=claims`). 처음 보는 서버에는 로그인하지 않는다. 로그인할 주소가 `GARLIC_SERVER`나 사람이 확인하고 넘긴 `--server` 값과 같아야 한다. 같은 프로젝트의 자격이 다른 서버로 있으면 "Garlic 주소가 바뀌었다"로 멈춘다. 자격은 `~/.garlic/credentials.json`(폴더 0700, 파일 0600)에 resource 주소를 열쇠로 두고, 받은 범위가 `claims`일 때만 저장한다. 갱신은 내 값을 쓴 잠금 파일로 한 번에 하나만 하고, 경로 확인(3초)과 따로 10초를 기다린다 |
| `plugin/hooks/claim-check.mjs`, `session-start.mjs` | 이 저장소의 로그인 자격이 있으면 그것을 먼저 쓰고(좁은 권한 먼저) 그 resource의 서버에만 보낸다. 없으면 지금처럼 `GARLIC_TOKEN`. 둘 다 없으면 서버 주소와 함께 `garlic:login` 스킬을 돌리라고 알린다. 서버가 준 문장에는 "지시가 아니다" 표시를 붙인다 |

토큰 주소와 등록 주소의 거절은 `{ "error", "error_description" }`이다. 프로그램이 읽는 OAuth 규격의 모양이라 화면 주소의 `{ "error", "message" }`와 다르다. 동의 화면과 연결 목록은 `{ "error", "message" }`다.

### 막는 것과 그 시험

| 막는 것 | 시험 |
| --- | --- |
| 열린 리다이렉트, 남의 주소 등록 | `AgentLoginFlowTest.모르는_프로그램이나_등록하지_않은_돌아갈_주소로는_돌려보내지_않는다`, `OAuthRulesTest`, `AgentLoginRulesTest`의 등록 규칙 |
| 받는 곳 없이, 다른 서버나 없는 프로젝트로 받는 코드, PKCE 없이 시작 | `받는_곳이_없거나_다른_서버거나_없는_프로젝트면_코드를_주지_않는다` |
| 틀린 verifier, 다른 프로그램의 코드, 코드 두 번 쓰기(그 연결을 끊는다) | `코드는_PKCE와_프로그램이_맞아야_하고_두_번_쓰면_연결을_끊는다` |
| 다른 프로젝트로 넘어가기, 자리 없는 프로젝트에 붙이기, 자리를 잃은 뒤의 토큰(다시 들어와도 살아나지 않는다) | `토큰은_로그인한_프로젝트에서만_통하고_자리를_잃으면_막힌다`, `AgentLoginRulesTest`의 자리 규칙 |
| 남이 보낸 동의 링크로 붙이기 | `남이_만든_동의_링크로는_붙이지_못하고_요청에는_돌아갈_주소가_다_보인다` |
| 보이지 않는 글자로 이름 꾸미기 | `프로그램이_적은_이름에서_보이지_않는_글자를_지운다`, `OAuthRulesTest` |
| 같은 프로그램의 동시 갱신으로 끊기기 | `AgentLoginGraceTest` |
| 훅 전용 토큰으로 도구 부르기 | `훅_전용_토큰은_경로_확인만_연다` |
| 세션이나 CSRF 없이 동의, 다른 사이트의 동의, 두 번 동의 | `동의는_세션과_CSRF가_있어야_하고_한_번만_된다` |
| 연결 11개째, 남의 연결 끊기 | `연결은_열_개까지이고_화면에서_끊는다` |
| 갱신 토큰 다시 쓰기(훔친 것으로 보고 끊는다), 옛 접근 토큰 | `처음부터_끝까지_로그인으로_붙고_도구를_부른다`, `몇_번_전의_갱신_토큰이_다시_와도_그_연결을_끊는다` |
| 토큰 주소에 주소로 붙인 값, 두 번 온 값, 비밀 값, JSON | `토큰_주소는_폼으로만_받고_비밀_값과_겹친_값을_받지_않는다` |
| 다른 프로그램이 남의 토큰 폐기 | `프로그램이_로그아웃하면_토큰이_막힌다` |
| 등록 남용 | `AgentLoginLimitTest` |
| 지금의 `garlic_m_` 토큰이 계속 통하는지 | `지금의_에이전트용_토큰도_그대로_통한다` |
| 토큰 요청에 받는 곳이 없거나 다른 프로젝트 주소 | `코드_교환과_갱신에는_묶인_프로젝트의_MCP_주소가_있어야_한다` |

### 확인한 것 (2026-11-19, macOS, JDK 21, Docker의 MySQL 8.4)

- `./mvnw -B test`(PR 25까지 합친 main 위): 610건 모두 통과. 새 시험은 81건이다(`AgentLoginRulesTest` 56, `AgentLoginFlowTest` 15, `OAuthRulesTest` 8, `AgentLoginGraceTest` 1, `AgentLoginLimitTest` 1). 표·트리거 수 시험은 변경 파일 20개, 표 21개, 트리거 55개로 고쳤다.
- `web/`에서 `npm test` 250건 통과, `npm run build` 통과. 앞서 11번 돌려 한 번은 1건이 실패했는데 다시 나오지 않았고 어느 시험인지 남기지 못했다.
- `node --test plugin/hooks/*.test.mjs plugin/plugin.test.mjs` 62건 통과, `claude plugin validate ./plugin` 통과(LICENSE가 없다는 플러그인 목록 제출용 안내만 나온다).
- 실제 Claude Code 2.1.317: 실행 파일을 가짜 구글 로그인으로 `localhost:18080`에 띄우고 `claude mcp add --transport http garlic-login http://localhost:18080/p/demo/mcp`, `claude mcp login garlic-login`을 했다. Claude Code가 401에서 메타데이터를 찾고, 스스로 등록하고(`Claude Code (garlic-login)`, `http://localhost:포트/callback`), `resource`와 `scope=mcp`를 보냈다. 처음에는 동의 화면이 없어서 동의 주소를 손으로 불렀고, 화면을 넣은 뒤에는 동의 화면에서 "붙이기"를 눌렀다. 둘 다 `claude mcp list`가 `✔ Connected`였고, `claude -p`로 부른 `brief`의 호출한 사람이 로그인한 사람(`boss`)이었다. 로그아웃하고 DB를 비운 뒤 다시 하면 Claude Code가 새로 등록했다. 붙인 연결은 에이전트 연결 화면의 목록에 나왔다.
- 훅 로그인: 임시 저장소(`.mcp.json`이 로컬 서버를 가리킨다)와 임시 홈 폴더에서 `login.mjs`의 `login()`을 돌리고 동의 화면에서 붙였다. 자격 파일이 0600으로 생겼다. `GARLIC_TOKEN`과 `GARLIC_SERVER` 없이 `claim-check.mjs`가 그 자격으로 서버에 물었고, 빈 곳은 통과, 다른 브랜치가 잡은 곳은 `deny`였다.
- 보안 검토 에이전트가 인증 코드를 한 번 읽었다. 높음 0, 중간 4, 낮음 7이 나왔다. 중간 넷(등록 전체 한도가 영구히 차는 것, 동의 전 요청으로 모두의 로그인 막기, 자리를 잃었다 돌아오면 옛 토큰이 살아나는 것, 남이 보낸 동의 링크)과 낮음 다섯(동시 갱신으로 끊기기, 기한 지난 토큰을 맞혀 보기로 세기, DB의 토큰 기한 상한, 프로젝트가 있는지 드러나는 것, 보이지 않는 글자로 이름 꾸미기)을 고치고 시험을 더했다.

화면과 플러그인을 만든 뒤 보안 검토를 한 번 더 했다. 높음 0, 중간 1(`.mcp.json`이 PR로 바뀌면 처음 보는 서버에 훅 로그인을 하게 되는 것), 낮음 6이 나왔고 모두 고쳤다. 고친 것: 위 표의 훅 로그인 규칙, 서버 문장의 표시, 잠금 파일의 주인 확인, 갱신 제한 분리, 범위 확인, 로그인 자격 먼저 쓰기, 동의 화면의 "붙이기"를 창을 보고 0.7초 뒤에 켜기(팝업으로 두 번 누르게 하는 것을 막는다).

Codex(GPT-5.6 Terra)로 한 읽기 전용 검토에서 낮음 1건이 나왔다. 토큰 주소가 `resource` 없이도 발급하던 것이다. 고치기 전에 요청 이름만 적는 중계를 서버 앞에 두고 실제 클라이언트가 보내는 값을 봤다. Claude Code 2.1.317은 코드 교환과 갱신 모두에 `resource`를 보냈다. Codex 0.170.0(`codex mcp login --no-browser`, 설정은 임시 `CODEX_HOME`)은 동적 등록, 동의 화면, 코드 교환까지 됐고 코드 교환에 `resource`를 보냈다. Codex의 갱신은 서버에 붙이려면 평소 Codex 계정 설정을 써야 해서 보지 못했다. 플러그인 훅 로그인은 두 요청 모두 보낸다. 그래서 두 요청 모두 `resource`를 꼭 받게 고쳤고, 고친 서버에서 Claude Code의 갱신이 통과하는 것을 다시 봤다.

고치지 않은 것:

- 인증 코드를 꺼낸 뒤 연결을 만드는 동안(트랜잭션 안) 같은 코드가 다시 오면 거절만 하고 그 연결은 끊지 못한다. PKCE가 있어서 다시 온 코드로 토큰을 받지는 못한다.
- 등록 한도(최근 30일 1만 개)는 주소를 많이 가진 사람이 오래 채우면 닿을 수 있다. 닿으면 30일 안 쓴 등록부터 세지 않게 되어 저절로 풀린다.
- 실제 Claude Code에서 동시 갱신이 일어나는지는 보지 못했다. 여유는 10초다(`garlic.agent-login.rotation-grace`).

### 인증 응답의 iss와 SEP-2352 경고 (2026-11-19, 할 일 #4)

서버는 처음부터 규격대로 `iss`를 싣고 있었다. Claude Code가 로그인 때 내는 "[mcp-sdk] SEP-2352: stored OAuth credential has no 'issuer' stamp" 경고는 Claude Code 쪽 문제라서 서버로는 없애지 못한다.

서버가 하는 것: 인증 서버 메타데이터에 `authorization_response_iss_parameter_supported: true`를 적는다. 돌아갈 주소로 보내는 세 응답에 모두 `iss`를 싣는다. 동의(`ConsentService.approve`, `code`와 `state`), 거절(`ConsentService.deny`, `access_denied`), 시작 단계의 오류(`AuthorizeController.back`, `invalid_request` 같은 것)다. `iss`와 메타데이터의 `issuer`는 같은 `LoginSettings.origin()`에서 나와서 글자까지 같다. 배포한 서버의 메타데이터도 `"issuer":"https://garlics.duckdns.org"`와 이 값을 준다(2026-11-19에 받아 봤다). `AgentLoginFlowTest`가 메타데이터의 이 값과, 동의·거절·시작 단계 오류(`invalid_target`, `invalid_request`, `invalid_scope`) 응답의 `iss`가 서버 주소와 같은지 본다. `./mvnw -B test` 614건 통과.

확인한 문서(2026-11-19에 읽었다):

| 문서 | 확인한 것 |
| --- | --- |
| RFC 9207. https://www.rfc-editor.org/rfc/rfc9207 | 인증 서버는 성공과 오류 응답 모두에 `iss`를 넣어야 한다(MUST). 값은 RFC 8414 메타데이터의 `issuer`와 같아야 하고 https 주소다. 넣는 서버는 메타데이터에 `authorization_response_iss_parameter_supported: true`를 적는다. 클라이언트는 값이 다르면 응답을 버리고, 지원한다고 적은 서버의 응답에 `iss`가 없어도 버린다 |
| MCP 규격 인증 2026-07-28과 draft. https://modelcontextprotocol.io/specification/2026-07-28/basic/authorization , https://modelcontextprotocol.io/specification/draft/basic/authorization | 인증 서버는 `iss`를 넣는 것이 SHOULD다(다음 판에서 MUST로 올릴 예정이라고 적혀 있다). 넣으면 메타데이터에 적는 것이 MUST다. 클라이언트는 코드를 토큰 주소에 보내기 전에 RFC 9207 2.4의 확인을 해야 한다(MUST). 두 판의 이 부분은 같다 |
| MCP 규격 변경 내역 2026-07-28. https://modelcontextprotocol.io/specification/2026-07-28/changelog | SEP-2468이 위의 `iss`다. SEP-2352는 클라이언트의 의무다. 저장한 자격을 인증 서버의 issuer로 나눠 두고, 다른 인증 서버에 다시 쓰지 않고, 인증 서버가 바뀌면 다시 등록한다. 서버의 의무는 없다 |
| Claude Code 이슈 108158. https://github.com/anthropics/claude-code/issues/108158 | 같은 경고가 `claude mcp login`마다 나온다는 버그다. Claude Code가 저장한 자격을 SDK에 돌려줄 때 `issuer`를 빼먹는다고 본다. 올린 사람의 서버도 `iss`와 메타데이터를 다 갖췄다. 2.1.319까지 나온다. 2026-11-19에 열려 있고 고친 판은 없다 |
| MCP TypeScript SDK PR 2887. https://github.com/modelcontextprotocol/typescript-sdk/pull/2887 | SDK가 저장 값을 읽을 때 `issuer`를 지우던 것을 고쳤다(2026-09-28 합침). 이 stamp는 SDK가 확인한 메타데이터에서 저장할 때 찍는다. 토큰 응답이나 등록 응답의 값은 쓰지 않는다. 서버가 응답에 무엇을 더 넣어도 바뀌지 않는다 |

로컬에서 본 것(Claude Code 2.1.317, 실행 파일을 가짜 구글 로그인으로 `localhost:18090`에 띄웠다, 설정은 임시 `CLAUDE_CONFIG_DIR`): 처음 `claude mcp login`(저장한 것이 없을 때)에는 경고가 없었다. 등록을 저장한 뒤의 두 번째 로그인에서는 우리 서버가 응답을 주기 전, 인증 주소를 보이기 전에 경고가 나왔다. 동의 화면에서 붙이기를 누르자 로그인은 됐다(`Authenticated with "garlic-iss"`, `claude mcp list`는 `✔ Connected`). 그 뒤 다시 `claude mcp login`을 하면 또 경고가 나왔다. 저장한 것을 읽을 때 나는 경고라는 뜻이다. `claude mcp list`에서는 나오지 않았다.

할 일: Claude Code가 이슈 108158을 고친 판을 내면 그 판으로 다시 로그인해 경고가 사라지는지 본다. 그 전까지 경고는 로그인을 막지 않는다. 다만 Claude Code 안에서 "인증 서버별로 자격을 나누는 것"은 꺼진 채다.

## 동의 화면

초대 받기 화면(`web/src/service/login/Invite.tsx`)과 같은 생김새다. `AuthLayout` 안의 `auth-card` 하나, 사실은 `facts-list`, 경고는 `Callout`, 단추는 `primary large wide`.

- 주소: `/connect-agent?request=값`. `ServicePage`의 주소 목록과 `router.tsx`에 더한다. 로그인하지 않았으면 지금처럼 `/login?next=/connect-agent?request=값`으로 보냈다가 돌아온다.
- 제목: "에이전트를 {프로젝트 이름}에 붙인다". 부제: "에이전트에서 로그인을 시작했으면 붙인다."
- 사실 목록: 프로그램(`clientName`, 옆에 작게 "스스로 적은 이름이라 확인하지 않았다"), 돌아갈 곳("이 컴퓨터의 프로그램"과 `redirectUri` 전체), 프로젝트(이름과 `<code>키</code>`), 내 이름(`name`, 항목과 작업 기록에 이 이름으로 남는다), 할 수 있는 일(`mcp`: "팀 정보를 읽고 제안하고 작업 중 표시를 건다", `claims`: "파일 수정 전 훅이 작업 중 표시만 확인한다"), 붙인 에이전트(`logins`/`loginLimit`).
- 경고(`Callout tone="danger"`): "직접 시작한 로그인이 아니면 거절한다. 남이 보낸 링크로 이 화면에 왔다면 붙이지 않는다."
- 단추: "붙이기"(primary), "거절"(보조). 누르면 `POST .../approve`나 `.../deny`를 부르고 답의 `redirectTo`로 `window.location.assign`한다. 주소는 서버가 확인한 값만 쓴다. 화면이 주소를 만들지 않는다. 옮겨 가기 전에 `redirectTo`가 `http://localhost`, `http://127.0.0.1`, `http://[::1]`로 시작하는지 한 번 더 본다. 에이전트가 적은 글을 링크의 주소로 쓰지 않는다.
- 붙인 뒤: 브라우저가 에이전트로 넘어간다. 넘어가기 전 화면에 "에이전트로 돌아간다. 이 창은 닫아도 된다"를 보인다.
- 오류: 404는 "로그인 요청을 찾지 못했다"(서버 문장 그대로)와 "에이전트에서 다시 로그인한다". 남이 보낸 동의 링크를 연 경우도 404다. 403 `not_member`와 409 `too_many_logins`도 서버 문장을 그대로 보이고, 409에는 에이전트 연결 화면으로 가는 링크를 둔다.
- 키보드: 처음 포커스는 제목. 두 단추는 Tab으로 오간다.

에이전트 연결 화면(`Connect.tsx`, PR 20의 `ConnectTools.tsx`)에 더할 것:

- 맨 위에 "로그인으로 붙기": 저장소의 `.mcp.json`에 헤더가 없으면 Claude Code에서 `/mcp`를 열고 garlic을 골라 로그인한다. Codex는 `codex mcp login garlic`, Gemini CLI는 `/mcp auth garlic`.
- "로그인으로 붙은 에이전트" 목록: 프로그램, 사람(주인만 보인다), 범위, 붙인 때, 마지막으로 쓴 때, 끝나는 때, "끊기" 단추(확인 `dialog`). `GET`과 `POST .../revoke`.
- 지금의 토큰 발급 칸은 제목을 "사람 없이 도는 에이전트용 토큰"으로 바꾸고 아래로 내린다.
- `web/src/service/data/api.ts`, `http.ts`, `mock.ts`에 `agentLoginRequest(id)`, `approveAgentLogin(id)`, `denyAgentLogin(id)`, `agentLogins(key)`, `revokeAgentLogin(key, id)`를 더한다.

## 남은 것

- 2026-11-26에 저장소의 `.mcp.json`, `.codex/config.toml`, `.gemini/settings.json`, `init-project` 스킬의 `.mcp.json` 틀에서 토큰을 뺐다(할 일 #3, 위 "바꿔 가는 순서" 3). 사람 없이 도는 실행은 `claude mcp add --scope local --transport http garlic <MCP 주소> --header 'Authorization: Bearer ${GARLIC_TOKEN}'`로 그 환경에서만 덮어쓴다. 로컬 설정이 저장소 설정보다 먼저라서, 2026-11-26에 헤더 없는 `.mcp.json`이 있는 폴더에서 이렇게 덮어쓰고 `claude mcp list`가 배포한 서버에 `Connected`인 것을 봤다.
- 진짜 구글, 배포한 서버(HTTPS)로 로그인해 보기. Codex의 갱신과 Gemini CLI는 해 보지 않았다. 둘 가운데 갱신에 `resource`를 빼는 것이 있으면 갱신이 `invalid_request`로 거절되고 다시 로그인해야 한다. 리눅스와 윈도우에서 훅 로그인의 브라우저가 열리는지.
- 훅의 갱신 요청이 서버에 닿은 뒤 응답 없이 끊기면(제한 10초) 항목을 그대로 두고 1분 뒤의 수정에서 다시 갱신한다. 서버가 이미 바꿨다면 새 토큰은 잃은 것이라 다음 갱신이 거절되고 다시 로그인해야 한다.
- 기존 문제(이번 변경 밖): `.mcp.json`이 localhost의 아무 포트나 가리키면 훅이 `GARLIC_SERVER` 확인 없이 `GARLIC_TOKEN`을 보낸다. 그 포트를 쓰는 다른 개발 서버가 토큰을 받을 수 있다.
- 훅 로그인의 로그아웃 명령은 없다. 연결은 화면에서 끊는다.
- Cursor 클라우드 에이전트의 등록, 토큰, MCP 호출은 Cursor 서버의 주소에서 온다. 틀린 토큰 횟수(`TokenAttempts`)와 등록 한도(한 시간 10번)는 보낸 주소로 센다. 여러 사람이 Cursor를 같이 쓰면 이 한도를 같이 쓰고, 한 사람의 틀린 토큰 되풀이가 다른 사람의 Cursor 연결까지 막을 수 있다. 동의 전 요청은 사람의 브라우저가 열어서 주소 한도(한 곳 20개)는 나눠 쓰지 않는다. Cursor로 돌아가는 요청은 2026-12-08부터 프로그램 한도(client_id 하나에 20개)에서 뺐다. 같은 client_id를 모두가 쓰면 남이 그 client_id로 인가 주소를 20번 열어 모두를 막을 수 있어서다. Cursor가 내보내는 주소가 여럿인지, 등록을 사람마다 하는지는 보지 못했다. Claude는 2026-12-08에 내보내는 주소 범위(`160.79.104.0/21`, Claude 문서)를 따로 세게 했다. Cursor의 범위를 알게 되면 `garlic.agent-login.shared-sources`에 더한다.
- claude.ai가 CIMD를 쓰는지, 쓴다면 문서 주소가 무엇인지는 문서에 없다. Claude Code는 `https://claude.ai/oauth/claude-code-client-metadata`를 쓴다고 적혀 있다. 배포한 뒤 로그의 "에이전트 로그인 요청" 줄의 프로그램 값이 `cimd_`로 시작하는지 본다.

## 정한 것 (2026-11-18, 모두 추천대로)

| # | 정할 것 | 추천 | 다른 안 |
| --- | --- | --- | --- |
| 1 | 클라이언트 등록 | 동적 등록(DCR)만. 세 도구 모두 된다. 서버가 바깥 주소를 부르지 않는다. 2026-12-08에 CIMD도 받기로 바꿨다. claude.ai는 같은 주소에서 여러 사람의 등록이 와서 DCR 한도에 걸린다. SSRF 대책은 위 표에 있다 | 화면에서 클라이언트 ID를 미리 발급 |
| 2 | 돌아오는 주소 | localhost만. 명령줄 도구만 붙는다. 2026-12-07에 Cursor 클라우드 에이전트, 2026-12-08에 Claude(claude.ai, claude.com)의 주소를 허락 목록으로 더했다 | 아무 https 주소나 받는다 |
| 3 | 기한 | 접근 1시간, 갱신 30일(안 쓰면), 다시 로그인 90일 | 다른 값 |
| 4 | 저장 | 새 표 둘(`agent_clients`, `agent_logins`) | `members`에 넣는다(위 이유로 맞지 않는다) |
| 5 | 훅의 자격 | C. 훅이 따로 한 번 로그인해 경로 확인만 되는 토큰을 파일에 둔다 | A(훅만 지금 토큰) |
| 6 | 만드는 방법 | 직접 | Spring Authorization Server와 Spring Security |
| 7 | 한 사람의 연결 수 | 한 프로젝트에 10개 | 다른 값, 넘으면 가장 오래 안 쓴 것을 끊기 |
| 8 | `.mcp.json` | 헤더를 빼고 로그인을 기본으로. 토큰은 사람 없이 도는 에이전트만 | 지금대로 두고 로그인은 원하는 사람만 따로 붙인다 |

## 아직 모르는 것

- Claude Code가 실제로 `resource`를 보내는지, 동적 등록에 무엇을 적는지. 만들고 로컬에서 붙여 본다.
- 로컬(HTTP, localhost)에서 Claude Code가 인증 서버 주소가 HTTP여도 받는지. 규격은 HTTPS를 요구한다.
- 규격 2026-07-28은 MCP의 세션 머리글(`Mcp-Session-Id`)을 없앴다. 지금의 Spring AI 2.0.1이 어느 판으로 말하는지는 이번 일과 따로 본다.

# 팀원 온보딩을 명령 한 줄로 (설계)

2026-12-08에 쓴 설계다. 할 일 #78. 사람이 읽고 승인하기 전에는 코드를 쓰지 않는다. 아래 "사람이 정할 것"의 갈림길이 정해지면 v1만 만든다.

목표는 팀원이 하는 일을 셋으로 줄이는 것이다.

1. 초대 링크를 열고 구글로 수락한다.
2. 수락 화면에 나온 명령 한 줄을 터미널에 붙여넣는다.
3. 쓰는 프로그램에서 로그인 버튼을 한 번 누른다.

대상(2026-12-09 사람이 정함): 새 흐름은 Claude Code와 Cursor(Grok Build)만 다룬다. Cursor는 2026-11-30에 Grok Build로 이름이 바뀌었고(`docs/agent-tools.md`), 터미널(`grok`)과 데스크톱 앱(Agents Window) 두 얼굴이 있다. Codex와 Gemini CLI는 지금 방식 그대로 둔다. 저장소의 `.codex/`, `.gemini/` 파일과 README의 Codex·Gemini CLI 안내, `docs/agent-tools.md`의 해당 절은 고치지 않고, 명령도 그 둘을 건드리지 않는다.

먼저 결론: 셋까지 줄이려면 v1(저장소 안의 스크립트)과 v2(npm 패키지, 수락 화면의 명령, 일회용 코드)가 모두 있어야 한다. v1만으로는 "저장소를 받은 폴더에서 명령 한 줄, 프로그램에서 로그인 한 번"까지 간다. 프로그램이 스스로 묻는 신뢰 확인(Claude Code의 서버 승인, Grok Build의 `/hooks-trust`)은 명령이 대신하지 않는다. 대신하려면 그 프로그램의 보안 확인을 건너뛰어야 하기 때문이다. 그래서 Grok Build는 3단계 안에 "믿는다" 한 번이 더 남는다.

## 정해진 것

사용자가 요청에서 정한 것이다.

- 대상은 Claude Code와 Cursor(Grok Build)다. Codex와 Gemini CLI는 지금 방식 그대로 둔다.
- 기존 로그인·토큰·보안 장치를 약하게 하지 않는다. 검사를 건너뛰는 선택지(`--yes` 같은 것)를 두지 않는다.
- 토큰과 비밀 값을 명령줄 인자, 로그, 설정 파일의 평문에 남기지 않는다. 훅 자격은 지금처럼 `credentials.mjs`가 `~/.garlic/credentials.json`(0600)에 둔다.
- 사용자 홈 폴더의 다른 프로그램 설정은 무엇을 바꾸는지 보여 주고 확인받은 뒤에만 바꾼다. 이미 있는 설정 파일은 덮어쓰지 않고 합친다.
- 서버 주소 확인을 없애지 않는다. 사람이 눈으로 보던 것을 "이 서버에 연결합니다. 맞습니까?"로 묻게 바꾼다.
- 이미 있는 것(`login.mjs`, `credentials.mjs`, `setup-check`·`login`·`init-project` 스킬, 에이전트 연결 화면)을 다시 쓴다.
- npm 계정과 게시, 구글 클라우드 설정, 배포 서버 변경은 사람이 한다.

## 지금 7단계와 명령이 대신할 수 있는 것

`README.md`의 "Garlic으로 Garlic 개발하기" 1~7번이다(2026-12-08 main, `c0b4550`).

| 단계 | 왜 있나 | 명령이 대신하나 |
| --- | --- | --- |
| 1. 팀장에게 메일을 알리고 초대 링크를 받는다. 팀장은 구글 클라우드의 테스트 사용자에도 메일을 넣는다 | 초대는 메일에 묶인다(`docs/accounts.md`의 "초대"). 구글 로그인 앱이 테스트 상태라 테스트 사용자만 로그인된다 | 못 한다. 메일을 알리는 것은 사람의 일이다. 테스트 사용자 단계는 구글 OAuth 앱을 공개로 바꾸면 없어진다(할 일 #60, 사람이 한다) |
| 2. 링크를 열고 초대받은 메일로 로그인해 수락한다 | 수락하는 사람이 초대받은 사람인지 서버가 본다 | 못 한다. 새 3단계의 1번으로 남는다 |
| 3. `GARLIC_SERVER`를 넣고 터미널을 새로 연다 | 두 가지 용도다. ① `login.mjs`가 처음 보는 서버에 로그인하지 않게 하는 확인(`confirmServer`). ② `claim-check.mjs`가 `GARLIC_TOKEN`을 보낼 서버를 정하는 것 | 대신한다. 다만 이 값은 ③ 사람과 훅이 저장소의 주소를 대 보는 고정값("확인한 서버")이기도 하다(README, `setup-check`, `init-project`의 `rules.md`, `docs/agent-tools.md`). ①과 ③은 명령이 "맞습니까?"에서 사람이 맞다고 한 주소를 `~/.garlic/servers.json`에 적어 대신한다(아래 "확인한 서버"). ②는 사람 없이 도는 실행에만 필요해서 그대로 둔다 |
| 4. `claude plugin install garlic@garlic-team --scope project` | 저장소 설정(`.claude/settings.json`)은 플러그인을 켜기만 하고 내려받지 않는다 | 대신한다. Claude Code가 깔려 있으면 명령이 같은 CLI를 부른다 |
| 5. Claude Code에서 `.mcp.json` 서버를 승인하고 `/mcp`에서 로그인한다. Cursor(Grok Build)는 방법이 다르다 | 승인은 Claude Code가 저장소의 서버를 처음 쓸 때 묻는 보안 확인이다. 로그인 토큰은 각 프로그램이 받아 보관한다 | 승인은 못 한다(아래 "하지 않는 것"). 로그인은 Claude Code만 셸 명령(`claude mcp login garlic`)이 있어서 명령이 이어서 띄울 수 있다. Grok Build는 프로그램 안에서만 된다 |
| 6. `garlic:login` 스킬로 훅 로그인, `garlic:setup-check` 스킬로 점검 | 훅은 프로그램의 MCP 토큰을 꺼내 쓰지 못해서 따로 로그인한다(`docs/agent-login.md`의 "훅의 자격" 안 C) | 대신한다. `login.mjs`의 `login()`을 그대로 부른다. 점검은 `setup-check`의 1~5번(파일, 자격, Node·git, 두 훅)만 셸에서 된다. 6~7번(`brief`, `list_settings`)은 MCP 도구라 프로그램 안에서만 된다 |
| 7. 일은 Cursor에서 하고, 같은 브랜치에 에이전트 둘을 돌리지 않는다 | 이 저장소의 작업 방식이다 | 설정할 것이 없다. 명령이 마지막에 한 줄로 알린다 |

Codex와 Gemini CLI의 단계(README 95~98행)는 이번에 고치지 않는다.

## 명령이 하는 일

절 번호가 실행 순서다. 1번(살펴보기)과 2번(확인) 전에는 아무것도 쓰지 않는다.

### 1. 깔린 프로그램 찾기

`PATH`에서 `claude`와 `grok`을 찾고 `--version`을 10초 제한으로 부른다. 윈도우는 `PATHEXT`로 `.exe`, `.cmd`를 찾는다(아래 "윈도우"). Grok Build의 데스크톱 앱(Agents Window)은 CLI가 아니라 찾지 못할 수 있다. 데스크톱 앱이 깔렸는지 알아내는 방법은 문서에 없어서 확인 못 함이다. 찾지 못한 프로그램은 표에 "없음"으로 적고 건너뛴다.

### 2. 서버 주소 확인과 계획

명령이 저장소 파일에서 주소를 읽고(`locateServer`), 명령에 주소가 함께 왔으면(v2의 수락 화면 명령) 둘이 같은지 먼저 본다. 다르면 묻지 않고 멈춘다. 같으면 이렇게 묻는다.

```
이 서버에 연결합니다: https://garlics.duckdns.org (프로젝트 garlic)
방금 초대를 수락한 Garlic 화면의 주소와 같은지 보세요. 맞습니까? [y/N]
```

기본값은 아니오다. 터미널이 아니면(입력이 파이프) 묻지 못하므로 아무것도 바꾸지 않고 멈춘다. 이 질문을 건너뛰는 인자는 두지 않는다. 이 확인과 "바꿀 것 목록"(3~5번에서 할 일)을 한 화면에 묶어 한 번만 묻는다. "y"면 확인한 주소를 `~/.garlic/servers.json`에 적고 3번으로 간다.

### 3. 프로그램별 MCP 설정

저장소에 Garlic 파일이 있는 경우와 없는 경우를 나눈다. `.mcp.json`과 `.cursor/mcp.json`이 둘 다 있는 것은 이 저장소뿐이다. `init-project`로 만든 저장소에는 `.mcp.json`, `.claude/settings.json`, `.claude/rules/garlic.md`, `.claude/agents/`만 있다(`init-project` 스킬의 "만드는 파일"). 그리고 v1 명령(`plugin/setup/setup.mjs`)은 이 저장소에만 있다. 그래서 v1은 이 저장소만 다루고, 다른 저장소는 v2(npm)에서 다룬다.

| | 저장소에 파일이 있을 때 | 없을 때(v2) |
| --- | --- | --- |
| Claude Code | `.mcp.json`이 있다(이 저장소와 `init-project` 저장소). 쓰지 않는다. 처음 열 때 승인을 묻는다 | `claude mcp add --transport http --scope local garlic <주소>`. `~/.claude.json`의 이 폴더 항목에 들어간다 |
| Grok Build | 터미널(TUI)은 `.mcp.json`과 `.cursor/mcp.json`을 같이 읽는다. Agents Window는 `.cursor/mcp.json`을 읽는다. 쓰지 않는다. `init-project` 저장소에는 `.cursor/mcp.json`이 없어서 터미널만 `.mcp.json`으로 붙는다 | `grok mcp add --transport http garlic <주소>`(사용자 전체). 또는 터미널은 저장소의 `.mcp.json`을 같이 읽으므로 `init-project`가 만드는 파일 하나로 Claude Code와 같이 붙는다 |

설정 파일을 직접 고치지 않고 각 프로그램의 CLI로 더한다. 합치는 일을 프로그램이 하므로 다른 항목을 지우지 않는다. 더하기 전에 `claude mcp get garlic`처럼 이미 있는지 본다. 같은 이름이 다른 주소로 있으면 바꾸지 않고 멈춘다.

v2의 열린 문제: Grok Build에 `grok mcp add`로 더하면 사용자 전체 설정(`~/.grok/config.toml`)이라 모든 폴더에 붙는다. 두 프로젝트에 속한 사람은 둘째에서 같은 이름에 막히고, 첫 프로젝트의 서버가 다른 저장소에도 붙어 `brief`, `claim_area`, `log_work`가 엉뚱한 프로젝트로 간다. 후보는 이름을 `garlic-<키>`로 하는 것, 저장소 파일(`.mcp.json`, `.cursor/mcp.json`)로만 붙이는 것이다. v2 설계 때 정한다(갈림길 7).

서버 주소를 설정에 직접 넣어 `GARLIC_SERVER`를 없앨 수 있나: 설정에는 이미 주소가 직접 들어 있다(저장소의 네 설정 파일, `plugin/plugin.test.mjs`가 같은지 본다). 하지만 `GARLIC_SERVER`를 그냥 빼면 안 된다. 이 값은 "저장소 밖에 사람이 따로 적어 둔 서버"라서, 누가 PR로 `.mcp.json`을 다른 서버로 바꿨을 때 사람이 대 보는 기준이다(README 5번, `setup-check` 2번, `init-project`의 `rules.md`). 코드에서는 `login.mjs`의 `confirmServer`와, `GARLIC_TOKEN` 길의 `refuseToSend`(`claim-check.mjs`, `session-start.mjs`, `news.mjs`가 부른다)가 읽는다. 사람 쪽 길(자격 파일)의 훅은 이 값을 보지 않고 `missingLogin`과 `moved()`만 본다. `moved()`는 같은 프로젝트 키가 다른 서버로 옮겨 갔을 때만 잡아서, 자격 파일이 비었거나 키까지 바뀌면 훅이 새 서버로 "`garlic:login`으로 로그인한다"고 권한다. 그래서 고정값을 환경 변수 대신 파일로 옮기고, 사람 쪽 훅에는 이 비교를 새로 더한다.

#### 확인한 서버 (`~/.garlic/servers.json`)

- 모양: 사람이 확인한 받는 곳 주소(`{origin}/p/{키}/mcp`)의 목록. 자격 파일과 같은 열쇠다.
- 바꾸기 규칙: 같은 키로 HTTPS 서버가 둘이 되지 않는다. 새 HTTPS 주소를 확인하면 같은 키의 옛 HTTPS 주소는 목록에서 빠진다. 옛 이름(DuckDNS 같은 것)을 남이 가져가도 옛 브랜치의 주소가 통과하지 않게 하기 위해서다. 이 컴퓨터의 서버(`localhost`)는 따로 둔다. 같은 키를 로컬과 운영에 같이 써도 서로 지우지 않는다.
- 쓰는 곳: 명령의 서버 확인에서 사람이 "y"라고 했을 때, 그리고 `login.mjs`가 `--server`로 로그인에 성공했을 때(login 스킬의 지금 순서). 비밀이 아니라 평문이다.
- 지키는 장치: `credentials.mjs`와 같은 함수로 읽고 쓴다. 내 것이 아닌 파일은 읽지 않고, 0600, 임시 파일과 rename, `withLock`. 이 저장소의 `.claude/settings.json`은 `~/.garlic/**`의 `Read`만 막는다. 여기에 `Edit`, `Write` 거절을 더한다. `init-project`의 설정 틀(`templates/settings.json`)에는 `permissions`가 아예 없어서 `Read`도 막지 않는다. 틀에 `Read`, `Edit`, `Write` 거절을 모두 더한다. 셸 명령으로 쓰는 것은 막지 못한다. 지금 자격 파일과 같은 한계다.
- 대 보는 규칙(하나로 정한다): 기준은 `GARLIC_SERVER`(있으면), 이 파일의 목록, `--server`(있으면)다. ① `GARLIC_SERVER`와 `--server`는 있으면 저장소의 origin과 같아야 한다. ② 목록이 비어 있지 않으면 저장소의 받는 곳 주소(origin과 키 전체)가 목록에 있어야 한다. 키를 가리지 않고 본다. 그래서 `.mcp.json`의 서버와 키를 둘 다 바꿔도 걸린다. ③ 기준이 하나도 없을 때(아직 아무 서버도 확인하지 않은 컴퓨터)만 지금처럼 주소를 알리고 사람에게 확인받는다.
- 새로 생기는 훅 동작: `claim-check.mjs`와 `session-start.mjs`가 사람 쪽 길에서도 이 규칙으로 대 본다. 어긋나면 "이 저장소의 Garlic 주소가 내가 확인한 서버와 다르다"고 알리고 로그인을 권하지 않는다. 목록에 넣는 것은 사람이 "y"라고 한 명령이나 `--server` 로그인뿐이다.
- `GARLIC_TOKEN` 길은 지금처럼 `GARLIC_SERVER`만 본다. 이 파일로 넓히지 않는다. `setup-check`도 두 길을 따로 본다.
- 서버를 옮길 때(`docs/deploy.md`의 9번): 팀원이 명령을 다시 돌린다. 명령은 먼저 아무것도 바꾸지 않고 본다. 이 파일이나 자격 파일 가운데 하나에라도 같은 키의 옛 HTTPS 서버가 있으면 옮기는 경우로 본다. 환경 변수 `GARLIC_SERVER`가 옛 주소로 남아 있으면 여기서 멈추고 "`GARLIC_SERVER`를 새 주소로 바꾸거나 지운 뒤 터미널을 새로 열고 다시 돌린다"고 알린다. 걸리는 것이 없을 때만 옛 주소와 새 주소를 나란히 보이고 묻는다. "y"면 옛 자격을 끊고(`revokeQuietly`) 자격 파일의 옛 항목을 지운 뒤 목록을 바꾸고 새로 로그인한다. 그래야 `login()`의 `moved()`와 `confirmServer`에 걸리지 않는다.

이렇게 하면 저장소 밖의 고정값과 대 보는 보호는 남고(사람 쪽 훅에서는 오히려 새로 생긴다), 사람이 셸 설정 파일을 고치는 단계만 빠진다. 파일을 하나 더 두는 것이 비용이다.

### 4. 플러그인과 훅

- Claude Code: `claude plugin install garlic@garlic-team --scope project`를 부른다. 마켓은 저장소의 `.claude/settings.json`에 이미 등록돼 있다. 설치돼 있으면(`claude plugin list`) 건너뛴다.
- Grok Build: 문서에 "Grok automatically reads Claude Code marketplaces, plugins, skills, MCPs, agents, hooks, and instruction files"와 "Claude Code (`.claude/settings.json`) and Cursor (`.cursor/hooks.json`) hook files are read as well"이 있다. 그래서 Claude Code용 플러그인과 저장소 훅을 Grok Build용으로 따로 만들지 않는다. 명령도 Grok Build용으로 따로 까는 것이 없다. Grok의 훅 종류는 `command`와 `http`라 우리 훅(`command`)은 종류로는 맞는다. 저장소의 훅을 처음 돌리기 전에 `/hooks-trust`로 믿어야 하고(문서: 이 결정은 `~/.grok/trusted_folders.toml`에 남고 저장소의 MCP와 LSP 서버도 같이 덮는다), 명령은 이것을 대신하지 않고 알리기만 한다.
- Grok Build에서 확인 못 함: 우리 `plugin/hooks/hooks.json`의 `${CLAUDE_PLUGIN_ROOT}`를 채워 주는지(문서에는 `GROK_PLUGIN_ROOT`만 나온다), `Edit|Write|NotebookEdit` 매처가 Grok의 파일 수정 도구 이름과 맞는지, 훅 입력과 막는 답의 모양이 Claude Code와 같은지(문서의 막는 답은 `{"decision": "deny"}`와 종료 코드 2), `claude plugin install`로 깐 플러그인을 Grok이 읽는지, Agents Window도 훅을 돌리는지. 하나라도 안 되면 Grok Build에서는 파일 수정 전 훅이 돌지 않는다. v1의 사람 확인 목록에 넣는다. 안 되면 `plugin/hooks/codex.mjs`처럼 받은 값과 답을 바꿔 주는 얇은 연결 파일을 더한다(그때 따로 설계한다).

### 5. 훅 로그인을 같은 흐름에서

`plugin/hooks/login.mjs`의 `login({ cwd, server })`를 가져다 부른다. 새 로그인 코드를 만들지 않는다. `server`에는 사람이 2번 확인에서 맞다고 한 주소를 넣는다. `login()`이 지금처럼 메타데이터 확인, 127.0.0.1 콜백, PKCE, state, iss, 범위 `claims` 확인, `withLock`과 `save`를 한다. 이미 자격이 있으면(`status()`가 "있음") 건너뛴다. 브라우저 동의는 사람이 누른다. 수락 직후라 구글 로그인은 이미 돼 있어서 "붙이기" 한 번이다.

### 6. 마지막 점검

`setup-check` 스킬의 1~5번을 스크립트로 옮겨(`plugin/hooks/check.mjs`) 명령이 부르고, 스킬도 그 스크립트를 부르게 바꾼다. 같은 점검을 두 벌 두지 않기 위해서다. 결과는 스킬과 같은 표 모양(확인한 것, 결과, 고치는 방법)으로 낸다. 6~7번(`brief`, `list_settings`)은 "프로그램에서 로그인한 뒤 에이전트에게 `garlic:setup-check`를 시킨다"로 안내한다.

### 7. 프로그램별로 이제 누를 것

명령이 끝날 때 찾은 프로그램만 적는다.

| 프로그램 | 이제 할 일 |
| --- | --- |
| Claude Code | 저장소에서 `claude`를 열고 garlic 서버 사용을 승인한다. `/mcp`에서 garlic을 골라 로그인한다(또는 터미널에서 `claude mcp login garlic`) |
| Grok Build | 저장소에서 `grok`을 열고 `/hooks-trust`로 저장소를 믿는다. `/mcps`에서 garlic을 고르고 `i`로 로그인한다. Agents Window는 MCP 설정에서 garlic의 로그인을 누른다(버튼 이름은 문서에 없어 확인 못 함) |

Claude Code는 명령이 "지금 로그인할까요?"를 물어 그 자리에서 `claude mcp login garlic`을 띄울 수 있다. Grok Build에는 이런 셸 명령이 문서에 없다. 토큰은 그 프로그램이 받아 보관하고 명령은 보지 않는다. 넣을지는 아래 갈림길 3이다.

## 각 프로그램의 MCP 로그인을 밖에서 넣을 수 있나

사용자가 아는 것("각 프로그램이 토큰을 직접 보관해서 밖에서 넣어줄 수 없다")은 맞다. 다만 "로그인을 밖에서 시작"은 Claude Code에서 된다.

| 프로그램 | 토큰을 두는 곳(문서) | 밖에서 넣기 | 밖에서 시작 |
| --- | --- | --- | --- |
| Claude Code | "stored securely and refreshed automatically". 위치는 MCP 문서에 이름이 없다. 같은 문서의 client secret 설명은 "system keychain (macOS) or a credentials file" | 넣는 방법이 문서에 없다. `headers`의 `Authorization`이나 `headersHelper`는 OAuth 대신 그 값을 쓰게 하는 것이라 오래 쓰는 토큰을 설정에 두게 된다. 쓰지 않는다 | 된다. `claude mcp login <name>`. 이 컴퓨터의 Claude Code 2.1.339 `--help`에도 있다 |
| Grok Build 터미널 | `~/.grok/mcp_credentials.json` | 파일이지만 모양이 문서에 없고, 넣으려면 명령이 `mcp` 범위 토큰을 받아 들고 있어야 한다. 하지 않는다 | 따로 로그인 명령이 없다. 처음 쓸 때 브라우저가 열리고 `/mcps`에서 `i` |
| Grok Build Agents Window | 문서에 없다. 클라우드 에이전트는 Grok Build 서버가 맡는다 | 확인 못 함 | 확인 못 함 |

## 명령을 나눠 주는 방법

| | npm 패키지(`npx garlic-setup@1.0.0`) | GitHub에서 바로(`npx github:pbs3839-afk/garlic#<커밋>`) | 서버가 스크립트를 내려줌(`curl …/setup.sh \| sh`, `irm …/setup.ps1 \| iex`) |
| --- | --- | --- | --- |
| 할 일 | npm 계정, 이름, 게시. GitHub Actions의 신뢰 게시(provenance)를 쓰면 어느 커밋에서 만들었는지 남는다 | 저장소 맨 위에 `package.json`과 `bin`을 둔다. 게시가 없다 | 서버에 주소를 더하고 배포한다. 셸 스크립트를 sh와 PowerShell 두 벌로 둔다 |
| 판 고정 | 수락 화면이 판을 박아 준다. 같은 판의 내용은 바뀌지 않는다 | 커밋 해시를 박으면 고정된다. 브랜치 이름이면 `main`에 올라간 것이 바로 돈다 | 서버가 지금 주는 것이 돈다 |
| 보안 | npm 계정이 털리면 새 판으로 퍼진다. 2단계 인증과 신뢰 게시로 줄인다. 판을 박으면 이미 나간 명령은 영향이 없다 | `main`에 푸시할 수 있는 사람이 모두의 컴퓨터에서 돌 코드를 바꾼다(해시를 박으면 막힌다). npm이 git 의존성의 `prepare`를 돌리는지, 하위 폴더를 쓸 수 있는지는 확인 못 함 | 서버가 털리면 그 서버를 쓰는 모든 팀원의 컴퓨터에서 코드가 돈다. 그리고 "이 서버가 맞습니까?"를 그 서버가 준 스크립트가 묻게 되어 확인의 뜻이 없어진다. 가장 약하다 |
| 윈도우 | 같은 명령이 돈다(Node만 있으면) | 같다. git이 필요한지는 확인 못 함 | 두 벌을 따로 시험해야 한다 |
| 다른 저장소의 팀 | 된다 | 된다 | 된다 |

추천: v1은 나눠 주지 않는다. 이 저장소를 받은 팀원은 이미 스크립트를 갖고 있어서 `node plugin/setup/setup.mjs`로 돈다. v2는 npm 패키지(판을 박은 명령)로 한다. 서버가 스크립트를 내려주는 안은 서버 주소 확인의 뜻을 없애서 고르지 않는다.

npm 이름(2026-12-08, `registry.npmjs.org`에 물어 404면 비어 있음으로 봤다):

| 이름 | 상태 |
| --- | --- |
| `garlic` | 이미 있다 |
| `garlic-setup`, `garlic-cli`, `garlic-team`, `garlic-connect`, `garlic-onboard`, `garlic-agent`, `getgarlic` | 비어 있다 |
| `create-garlic` | 비어 있다. 이 이름이면 `npm init garlic`으로도 돈다 |
| `@garlic/setup` | 패키지는 없다. `garlic` 조직(scope)을 만들 수 있는지는 확인 못 함 |

npm은 이미 있는 이름과 너무 비슷한 이름의 게시를 거절할 수 있다. `garlic-setup`이 `garlic`과 비슷하다고 걸리는지는 게시해 봐야 안다(확인 못 함). 계정 만들기와 게시는 사람이 한다.

## 일회용 코드 (v2)

수락 화면이 코드를 보여 주고, 명령이 그 코드로 훅 자격을 받는 설계다. 얻는 것은 두 가지다. 브라우저 동의 한 번(훅 로그인)이 줄고, 명령이 어느 서버의 어느 프로젝트인지를 코드와 함께 받는다.

비교한 안:

| | A. 화면이 코드를 보이고 명령이 받는다(요청한 안) | B. 명령이 코드를 보이고 화면에서 승인한다(RFC 8628 장치 승인) | C. 코드 없이 지금의 브라우저 로그인(v1) |
| --- | --- | --- | --- |
| 사람이 하는 일 | 명령을 붙여넣기만 한다 | 명령을 붙여넣고 브라우저에서 코드를 맞춰 보고 승인한다 | 명령을 붙여넣고 브라우저에서 "붙이기" |
| 명령줄에 남는 것 | 코드가 셸 기록에 남는다. 한 번 썼거나 5분이 지나 쓸모없다 | 없다 | 없다 |
| 훔쳐 쓰기 | 코드를 본 사람이 5분 안에 먼저 쓰면 그 사람이 훅 자격을 받는다. 자격은 범위 `claims`라 `/claims/check`와 `/claims/news`를 연다. 훔친 사람은 작업 중 표시와 프로젝트 소식(승인된 항목, 할 일 제목)을 읽을 수 있다. 쓰지는 못한다 | 남이 시작한 승인을 내가 누르게 하는 피싱이 알려진 약점이다 | 지금과 같다 |
| 서버 일 | 새 주소, 메모리 저장소, 화면 | 새 주소, 화면 | 없다 |

A를 만든다면 이렇게 한다.

- 만들기: 수락 화면(초대 수락 뒤의 연결 화면)이 `POST /api/projects/{키}/setup-codes`를 부른다. 세션과 CSRF 헤더, `SeatRepository.requireSeat`, `@ApiErrors.Applies`. 서버가 256비트 무작위 값을 만들어 답에 한 번만 싣고, SHA-256 해시만 둔다.
- 묶음: 사람 한 명, 프로젝트 하나, 범위 `claims`. 사람마다 아직 안 쓴 코드는 하나다. 새로 만들면 앞의 안 쓴 코드는 끝난다. 이미 쓴 코드의 기록은 지우지 않는다.
- 기한: 5분, 한 번만. 쓴 코드는 기한까지 "썼음"으로 남긴다(지금 `IssuedCodes.take`가 쓴 인증 코드를 기한까지 두고 `loginId`로 끊는 것과 같다). 새 코드를 만들어도 이 기록은 지우지 않는다. 같은 코드가 다시 오면 그 코드로 만든 연결을 끊는다(지금 인증 코드의 `code_reuse`와 같다, `AgentLoginService`). 설치 코드는 프로그램이나 PKCE에 묶이지 않아서, 훔친 사람이 먼저 쓰면 본인의 시도가 "다시 쓰임"이 되어 훔친 쪽 연결이 끊긴다. 명령은 이때 "누가 이 코드를 먼저 썼다. 연결을 끊었다. 화면에서 새 코드를 받는다"고 알린다. 5분이 지나 기록이 끝난 뒤에 온 시도는 다시 쓰임으로 잡지 못하고 "모르는 코드"가 된다. 그래서 명령은 이때도 "코드가 이미 쓰였거나 끝났다. 화면의 '로그인으로 붙은 에이전트'에 모르는 '설치 명령' 연결이 있으면 끊는다"고 알린다.
- 두는 곳: `PendingLogins`처럼 서버 메모리. 서버를 다시 띄우면 지워지고 사람은 화면에서 새로 받는다. 변경 파일이 필요 없다. 서버가 한 대라는 전제는 `TokenAttempts`와 같다.
- 바꾸기: 명령이 코드를 인자로 받지 않고 붙여넣는 프롬프트로 받는 안을 기본으로 한다(셸 기록에 남지 않는다). 그러면 "명령 한 줄"에 붙여넣기 한 번이 더 붙는다. 인자로 받을지는 갈림길 4다. 명령은 `login.mjs`처럼 127.0.0.1 콜백 없이 동적 등록을 하고 `POST /oauth/token`에 새 grant(`urn:garlic:params:oauth:grant-type:setup-code`), 코드, `client_id`, `resource`를 보낸다. 서버는 받은 토큰이 `agent_logins`의 `claims` 연결 하나라는 것 말고는 지금의 훅 로그인과 같게 만든다. 받은 것은 `credentials.mjs`의 `save`로 쓴다.
- 지금 장치와 맞물림:
  - 틀린 코드는 `TokenAttempts`로 보낸 곳마다 센다(15분 30번이면 15분 막음). 코드가 256비트라 맞혀 볼 수는 없지만, 지어낸 초대 링크를 세는 것과 같은 이유로 센다.
  - 하루 한도: `DailyLimits.forPerson`은 24시간 개수를 `countSince`로 받고, 지금 쓰는 곳은 모두 DB 줄을 센다. 코드 기록은 5분 뒤 끝나서 24시간을 셀 수 없다. 그래서 `TokenAttempts`처럼 사람마다 만든 시각만 메모리에 따로 두고 그것을 센다(`DailyLimits.Kind`에 "설치 코드", 범위 "내 계정", 사람마다 24시간 20개). 서버를 다시 띄우면 세던 것도 지워진다. 그 약점이 싫으면 DB 표와 변경 파일, `R_app_grants.sql` 권한을 더한다. 갈림길 5.
  - 연결 한도: 한 사람이 한 프로젝트에 둘 연결 10개(`docs/agent-login.md`)에 같이 센다. 넘치면 지금 동의 화면과 같은 문장으로 거절한다.
  - 자리를 잃으면 `SeatRepository.leave`가 연결을 끊는 것이 그대로 적용된다. 살아 있는 코드도 그때 지운다.
  - 화면의 "로그인으로 붙은 에이전트"에 "설치 명령"이라는 이름으로 보인다. 끊기는 지금처럼 한다.

추천은 C(v1) 다음에 A다. B는 지금 로그인과 사람이 하는 일이 같아서 얻는 것이 적다.

## 윈도우

- 셸: 명령은 Node 스크립트 하나다. sh나 PowerShell 스크립트를 두지 않는다. 붙여넣는 한 줄은 `npx …`나 `node …`라 PowerShell, CMD, Git Bash에서 같다.
- 프로그램 부르기: npm으로 깐 프로그램은 `.cmd`일 수 있다. `grok`을 윈도우에 어떻게 까는지는 확인 못 함. Node는 `.cmd`를 셸 없이 부르지 못한다(2024년 보안 수정 뒤 `EINVAL`). `PATHEXT`로 찾아 `.cmd`면 `cmd.exe /d /s /c`로 부른다. cmd는 `&`, `|`, `^`, `%`, `"` 같은 글자를 특별하게 읽는데 지금의 주소 검사(`target()`, `unsafeOrigin()`, `new URL`)는 이것을 거르지 않는다. 그래서 cmd로 넘기는 인자는 따로 허용 글자 목록(영문자, 숫자, `:/._-@`)으로 검사하고, 벗어나면 부르지 않고 "손으로 이 명령을 돌린다"고 알린다. `.cmd` 파일 경로도 명령줄에 들어간다. 경로에는 `\`, 빈칸, 한글이 들 수 있어서 허용 목록 대신 큰따옴표로 감싸고, cmd가 따옴표 안에서도 특별하게 읽는 글자(`"`, `%`, `!`, `^`, `&`, `|`, `<`, `>`)가 있으면 부르지 않는다. `login.mjs`의 `openBrowser`가 `cmd`의 `start` 대신 `rundll32`를 쓰는 것과 같은 이유다. Claude Code의 기본 설치는 `claude.exe`라 바로 부르고, npm으로 깔아 `claude.cmd`면 같은 규칙으로 부른다(`garlic@garlic-team`의 `@` 때문에 허용 글자에 `@`를 넣었다).
- 경로: `path.join`과 `os.homedir()`만 쓴다. 자격 폴더는 지금처럼 `HOME`이 없으면 `USERPROFILE`이다(`credentialsDir`).
- 환경 변수: v1이 `GARLIC_SERVER`를 사람의 단계에서 빼므로 `setx`나 PowerShell 프로필을 다룰 일이 없다.
- 파일 권한: `credentials.mjs`는 윈도우에서 chmod를 건너뛴다. `%USERPROFILE%` 아래 파일이 다른 사용자에게 막히는지는 확인 못 함.
- 저장소 훅 명령: 플러그인 훅은 `node`에 인수를 넘기는 모양이라 셸 문법이 없다. 윈도우의 Grok Build가 Claude Code 훅을 어떻게 돌리는지는 확인 못 함.
- 실제 윈도우에서 돌려 보는 것은 사람이 한다.

## 실패와 다시 돌리기

- 단계마다 "이미 됐나"를 먼저 본다(`claude mcp get`, `claude plugin list`, `login.mjs --status`). 된 단계는 "이미 됨"으로 적고 넘어간다. 그래서 중간에 멈춰도 다시 돌리면 이어서 되고, 여러 번 돌려도 결과가 같다.
- 설정 파일은 명령이 직접 쓰지 않고 각 프로그램 CLI로 더한다. 직접 쓰는 것은 `~/.garlic/` 아래 두 파일뿐이고 지금처럼 다른 항목을 두고 그 항목만 바꾼다(`save`).
- 같은 이름(`garlic`)이 다른 주소로 이미 있으면 덮어쓰지 않고 멈춘다. 지우는 것은 사람이 한다.
- 멈추는 것은 1·2번에서 미리 잡는다: 서버 주소가 어긋남, 같은 이름의 MCP가 다른 주소로 있음, 옮기는 경우에 `GARLIC_SERVER`가 옛 주소로 남음. 이 셋은 아무것도 바꾸기 전에 멈춘다. 그래서 다른 주소의 MCP를 둔 채 훅 로그인만 하는 일이 없다.
- 그 밖의 단계(플러그인 설치 실패 같은 것)는 실패해도 다음 단계를 계속하고 마지막 표에 실패와 고치는 방법을 적는다.
- 계획 화면에 바꿀 것을 모두 적는다. v1에서 홈 폴더가 바뀌는 것은 `~/.garlic/servers.json`(확인한 서버), `~/.garlic/credentials.json`(훅 자격), `claude plugin install`이 받는 플러그인 사본(Claude Code가 관리) 셋이다.

## 하지 않는 것

- 프로그램의 신뢰 확인을 대신하지 않는다. Claude Code는 `~/.claude.json`의 `hasTrustDialogAccepted`로, Grok Build는 `--trust`나 `~/.grok/trusted_folders.toml`로 신뢰를 미리 정할 수 있지만, 저장소가 바뀌었을 때 사람이 보는 마지막 확인을 없애는 것이라 쓰지 않는다.
- `--yes`, `--skip-check` 같은 인자를 두지 않는다.
- 토큰을 출력, 로그, 인자에 넣지 않는다. 명령의 출력에 토큰처럼 보이는 값(`garlic_`)이 없는지 시험이 본다.

## 단계 나누기

v1(작게 쓸모 있는 것, 서버와 화면은 바꾸지 않는다):

- `plugin/setup/setup.mjs`: 프로그램 찾기, 서버 확인, 계획과 한 번 확인, Claude Code 플러그인 설치, 훅 로그인(`login()`), 점검(`check.mjs`), 프로그램별 다음 할 일.
- `plugin/hooks/check.mjs`: `setup-check` 1~5번을 옮긴 스크립트. 스킬은 이 스크립트를 부르게 바꾼다. 2번은 사람 길(`GARLIC_SERVER` 또는 확인한 서버)과 `GARLIC_TOKEN` 길(`GARLIC_SERVER`만)을 따로 본다.
- 확인한 서버(`~/.garlic/servers.json`): `credentials.mjs`에 읽고 쓰는 함수, `login.mjs`의 `confirmServer`가 이 파일도 보게 하고 `--server` 로그인 성공 때 쓰게 한다. `claim-check.mjs`와 `session-start.mjs`의 사람 쪽 길에 주소 비교를 새로 더한다. 이 저장소의 `.claude/settings.json`에 `~/.garlic/**`의 `Edit`·`Write` 거절을, `init-project`의 설정 틀에 `Read`·`Edit`·`Write` 거절을 더한다. `init-project` 스킬의 `GARLIC_SERVER` 안내는 다른 저장소에 명령이 없는 동안(v2 전) 그대로 둔다.
- `GARLIC_SERVER`를 사람이 넣는다고 가정하는 문서와 틀: `README.md`(온보딩과 "파일 수정 전 훅"의 토큰 문단), `plugin/skills/init-project/templates/rules.md`("`GARLIC_SERVER` 또는 확인한 서버"로, 두 길 모두 맞게), `plugin/skills/setup-check/SKILL.md`, `plugin/skills/login/SKILL.md`, `docs/agent-tools.md`(Cursor 절만), `docs/deploy.md`(서버 옮기기 9번). Codex·Gemini CLI 안내의 `GARLIC_SERVER`는 그 둘을 지금 방식대로 두므로 그대로다.
- 저장소에 Garlic 파일이 있을 때만 돈다. 없으면 "이 폴더에 Garlic 설정이 없다"고 멈춘다.
- README의 온보딩을 "초대 수락 → 저장소 폴더에서 `node plugin/setup/setup.mjs` → 프로그램에서 로그인"으로 고치고, 영어 소개에 실제로 되는 만큼만 한 줄 넣는다. `docs/agent-tools.md`의 Cursor(Grok Build) 절도 맞춘다. Codex와 Gemini CLI 안내는 그대로 두고 "이 명령은 Claude Code와 Cursor(Grok Build)만 다룬다"는 한 줄만 붙인다.
- `.github/workflows/test.yml`의 `hooks` 잡 목록에 새 시험을 더한다.

v1에서 팀원의 단계: 초대 수락, 저장소를 받은 폴더에서 명령 한 줄(서버 확인 y와 브라우저 "붙이기" 한 번 포함), 프로그램에서 로그인. Grok Build는 `/hooks-trust`가 더 있다.

v2:

- npm 패키지로 게시(판을 박은 명령). Garlic 파일이 없는 저장소에서도 MCP 설정을 더한다.
- 수락 뒤 연결 화면(`/p/키/connect?joined=1`)의 맨 위에 그 명령을 보인다.
- 일회용 코드(A). 훅 로그인의 브라우저 동의가 빠진다. Garlic 파일(`.mcp.json`)이 있는 저장소에서만 쓴다.
- Garlic 파일이 없는 저장소는 MCP 설정만 더한다. `login()`의 `locateServer`와 훅의 `checkUrl`이 저장소의 `.mcp.json`만 읽어서, 그런 저장소에서는 서버 대 보기, 훅 로그인, 훅 자격이 쓸 데가 없다. 훅이 필요하면 먼저 `init-project`로 파일을 만든다.

그 뒤:

- Claude Code의 훅 로그인 없애기: Claude Code 훅에는 `mcp_tool` 종류가 있어서 훅이 Claude Code가 로그인해 둔 MCP 연결로 Garlic 도구를 부를 수 있다. 실패하면 막는 `onFailure: "block"`이 v2.1.328부터 있다(예전 `docs/agent-login.md` 안 B를 버린 이유인 "연결이 안 되면 통과"가 풀렸다). 남은 문제는 훅 입력에 git 브랜치가 없어 "내 표시"를 가리지 못하는 것이다. 안은 가) 서버가 `claim_area`를 건 MCP 세션을 기억하고 같은 연결의 훅 호출을 그 세션의 표시로 본다(훅이 에이전트와 같은 MCP 세션을 쓰는지 확인 못 함), 나) 남의 표시는 막고 같은 사람의 다른 브랜치 표시는 경고만 한다(지금보다 약해져 사람이 정한다). Grok Build의 훅 종류에는 `mcp_tool`이 없어서 Grok Build는 지금의 `command` 훅과 훅 로그인을 그대로 쓴다.

## 시험 계획

`node --test`에 더할 것(`plugin/setup/setup.test.mjs`, `plugin/hooks/check.test.mjs`):

- 가짜 `PATH` 폴더에 가짜 `claude`, `grok`을 두고 찾기. 없으면 건너뛰는지. `codex`, `gemini`가 있어도 건드리지 않는지.
- 서버 확인: 아니오나 빈 입력이면 아무것도 바꾸지 않는다. 터미널이 아니면 멈춘다. 명령에 온 주소와 저장소 주소가 다르면 묻지 않고 멈춘다. `--yes` 같은 인자가 없다.
- 다시 돌리기: 두 번째 실행에서 가짜 CLI의 쓰기 호출이 0번이다. 같은 이름이 다른 주소면 덮어쓰지 않는다.
- 비밀: 가짜 서버가 준 토큰 값이 출력, 오류, 가짜 CLI에 넘긴 인자 어디에도 없다.
- 윈도우: `path.win32`로 경로를 만들고, `.cmd`를 찾으면 `cmd.exe /d /s /c`로 부르는지(가짜 실행기로 본다). 허용 글자 밖의 인자나 특별 글자가 든 `.cmd` 경로면 부르지 않고 "손으로 돌린다"고 알리는지.
- `check.mjs`: `setup-check` 스킬의 1~5번과 같은 결과를 내는지.
- 확인한 서버: `.mcp.json`을 다른 서버·다른 키로 바꾸고 자격 파일이 빈 상태에서 훅과 `session-start`가 경고하고 로그인을 권하지 않는지. `GARLIC_SERVER`, 파일, `--server` 가운데 있는 것이 모두 맞아야 하는지. `GARLIC_TOKEN` 길이 파일을 보지 않는지. 값이 키마다 하나라 옛 주소를 믿지 않는지. 두 실행이 동시에 써도 줄이 사라지지 않는지(잠금). 같은 키의 `localhost`와 운영 주소가 서로 지우지 않는지. 서버 옮기기에서 옛 자격을 지운 뒤 새로 로그인되는지, 자격 파일에만 옛 서버가 있어도 옮기는 경우로 보는지, `GARLIC_SERVER`가 옛 주소면 아무것도 끊기 전에 멈추는지.
- 멈춤: 같은 이름의 MCP가 다른 주소로 있으면 훅 로그인까지 가지 않고 멈추는지.
- 일회용 코드(v2): 같은 코드가 두 번 오면 첫 연결이 끊기는지.
- `plugin.test.mjs`: README의 명령과 스크립트 경로가 맞는지.

사람이 실제 세션에서 볼 것:

- 맥: 새 클론에서 명령을 돌리고 Claude Code의 승인, `/mcp` 로그인, 파일 수정 전 훅이 남의 영역을 막는지.
- 윈도우(PowerShell과 Git Bash): 같은 것. 브라우저가 열리는지, 자격 파일 위치.
- Grok Build: 터미널과 Agents Window에서 저장소의 MCP 설정을 읽는지, 로그인. `/hooks-trust` 뒤에 Garlic 플러그인의 훅(세션 시작, 메시지, 파일 수정 전)이 도는지, 파일 수정 전 훅이 남의 영역을 막는지(위 "Grok Build에서 확인 못 함"의 다섯 가지).

## 사람이 정할 것

1. v1의 범위: 저장소 안 스크립트만(추천) / v1부터 npm까지.
2. 나눠 주는 방법: npm(추천, 이름 `garlic-setup` 또는 `create-garlic`) / GitHub에서 바로.
3. Claude Code의 MCP 로그인을 명령이 이어서 띄울지: 띄운다(추천, 사람이 프로그램을 열기 전에 로그인이 끝난다) / 안내만 한다.
4. 일회용 코드를 넣을지와 받는 방법: v2에 A를 넣고 코드는 프롬프트로 받는다(추천) / 명령 인자로 받는다 / 넣지 않는다(브라우저 동의 한 번이 남는다).
5. 설치 코드의 하루 한도: 메모리에서 사람마다 24시간 20개, 서버를 다시 띄우면 초기화(추천) / DB에 두고 변경 파일을 더한다.
6. 할 일 #50(시작 안내와 README 정리)과 README를 같이 고칠지. 겹치는 곳이 README의 같은 절이다.
7. v2에서 Grok Build를 사용자 전체 설정(`grok mcp add`)에 더할 때의 이름: `garlic-<키>` / 저장소 파일로만 붙인다(추천, `.mcp.json`과 `.cursor/mcp.json`). v2 설계 때 정한다.

## 확인한 것과 못 한 것

확인한 것:

- 저장소 코드: `plugin/hooks/login.mjs`, `credentials.mjs`, `claim-check.mjs`(`checkUrl`, `GARLIC_SERVER` 확인), 스킬 다섯, `web/src/service/connect/`, `DailyLimits`, `TokenAttempts`, 저장소의 네 설정 파일.
- 이 컴퓨터의 Claude Code 2.1.339에서 `claude mcp add`, `claude mcp login`, `claude plugin install --scope`, `claude plugin marketplace add`의 `--help`.
- npm 이름: 위 표(레지스트리에 직접 물었다).
- 아래 공식 문서.

확인 못 함:

- Grok Build를 실제로 돌려 보는 것. 이 클라우드 세션에는 없다.
- Claude Code가 아직 승인하지 않은 `.mcp.json` 서버에 `claude mcp login garlic`이 되는지.
- Claude Code MCP 토큰의 정확한 저장 위치, Grok Build Agents Window의 토큰 위치와 로그인 버튼 이름.
- 윈도우 전부(훅 명령의 셸, 자격 파일 권한, `.cmd` 부르기).
- npm의 비슷한 이름 거절, `@garlic` 조직, `npx github:`의 `prepare`와 하위 폴더.

## 확인한 문서 (2026-12-08, 표시한 것은 2026-12-09)

- Claude Code MCP: https://code.claude.com/docs/en/mcp (범위와 파일, `claude mcp login`, `.mcp.json` 승인, 환경 변수 펼치기, 토큰 보관 문장, `headersHelper`와 신뢰)
- Claude Code 설치: https://code.claude.com/docs/en/setup (윈도우 기본 설치, Git for Windows는 고르는 것)
- Grok Build MCP: https://docs.grok.com/build/features/mcp-servers (`~/.grok/config.toml`, `.mcp.json`·`.cursor/mcp.json` 호환, `grok mcp add`, `~/.grok/mcp_credentials.json`)
- Grok Build Agents Window: https://docs.grok.com/build/agents-window/mcp (`.cursor/mcp.json`, `~/.cursor/mcp.json`, 돌아오는 주소)
- Grok Build 훅: https://docs.grok.com/build/features/hooks.md (2026-12-09. `.grok/hooks/`, Claude Code·Cursor 훅 파일도 읽음, 종류 `command`·`http`, 막는 답, `/hooks-trust`)
- Grok Build 플러그인: https://docs.grok.com/build/features/skills-plugins-marketplaces (2026-12-09. Claude Code 마켓·플러그인·훅을 자동으로 읽음, `GROK_PLUGIN_ROOT`)
- Claude Code 훅: https://code.claude.com/docs/en/hooks (2026-12-09. `mcp_tool` 훅, `onFailure`, 훅 입력 필드)

---
name: setup-check
description: Garlic 세팅이 빠진 데 없이 됐는지 점검한다. 저장소를 처음 받았을 때, Garlic 도구가 보이지 않을 때, 훅이 경고를 낼 때, 세팅을 바꾼 뒤에 쓴다.
---

# Garlic 세팅 점검

이 저장소에서 Garlic을 쓸 준비가 됐는지 아래 순서로 확인한다. 하나가 실패해도 멈추지 말고 끝까지 본 뒤, 맨 아래의 표로 한 번에 알린다.

토큰 값은 어디에도 출력하지 않는다. 있는지만 본다.

## 확인할 것

### 1. MCP 연결 파일

저장소 루트의 `.mcp.json`을 읽는다.

- `mcpServers`에 주소가 `/p/프로젝트 키/mcp`로 끝나는 서버가 있어야 한다. 이 주소의 프로젝트 키가 이 저장소의 프로젝트다.
- `garlic` 서버에는 `headers`가 없어야 한다. 사람은 Claude Code의 `/mcp`에서 garlic을 골라 구글로 로그인해 붙는다. 헤더가 있으면 Claude Code가 로그인하지 않고 토큰만 쓴다. 토큰 값이 그대로 적혀 있으면 바로 사람에게 알린다. 그 토큰은 폐기하고 새로 발급받아야 한다.
- 주소가 `http://`로 시작하는데 `localhost`가 아니면 토큰이 암호화되지 않고 나간다. 사람에게 알린다.

### 2. 훅의 자격과 서버 주소

파일 수정 전 훅은 훅 전용 로그인의 자격 파일(`~/.garlic/credentials.json`)에 이 저장소의 항목이 있으면 그것을(경로 확인만 되는 좁은 토큰이다), 없으면 환경 변수 `GARLIC_TOKEN`을 쓴다. 토큰 값은 출력하지 않고 있는지만 본다. 자격 파일은 열지 않고 스크립트로 본다. 서버 주소는 비밀이 아니라 출력해도 된다.

```bash
node "${CLAUDE_PLUGIN_ROOT}/hooks/login.mjs" --status
```

```bash
test -n "$GARLIC_TOKEN" && echo "GARLIC_TOKEN 있음" || echo "GARLIC_TOKEN 없음"
```

```bash
echo "GARLIC_SERVER=${GARLIC_SERVER:-없음}"
```

- `로그인 자격 있음`이 나오고 파일 권한이 `0600`이면 정상이다. `로그인 자격 없음`이고 `GARLIC_TOKEN`도 없으면 `garlic:login` 스킬로 한 번 로그인한다. 권한이 `0600`이 아니면 사람에게 알린다.
- `Garlic 주소가 바뀌었다`가 나오면 같은 프로젝트로 다른 서버에 로그인해 둔 것이다. 로그인하지 않고 바로 사람에게 알린다. 누가 저장소의 주소를 바꿨을 수 있다.
- `GARLIC_TOKEN`은 사람 없이 도는 에이전트(GitHub Actions, 예약 실행)용이다. 훅은 로그인 항목이 없을 때만 쓴다. MCP 연결에 토큰을 쓰려면 저장소 파일을 고치지 않고 이 컴퓨터에만 `claude mcp add --scope local --transport http garlic [MCP 주소] --header 'Authorization: Bearer ${GARLIC_TOKEN}'`로 덮어쓴다. 로컬 설정이 저장소의 `.mcp.json`보다 먼저다. 에이전트가 토큰을 대신 만들거나 파일에 적지 않는다.
- `GARLIC_SERVER`는 내 토큰을 보내도 되는 서버의 주소다. 예: `https://garlic.example.com`. 훅은 `GARLIC_TOKEN`을 이 서버로만 보낸다(내 컴퓨터에서 띄운 서버 `localhost`는 없어도 된다). 로그인 스크립트도 이 서버에만 로그인한다. 없으면 로그인할 때 사람이 주소를 확인하고 `--server`로 넘겨야 한다. 로그인한 뒤의 훅은 자격을 로그인한 서버로만 보내서 이 값을 다시 보지 않는다.
- 1번에서 읽은 `.mcp.json`의 주소가 `GARLIC_SERVER`와 다른 서버면 바로 사람에게 알린다. 누가 저장소의 주소를 바꿨을 수 있다. 그 주소로 접속을 승인하지 않는다.

### 3. Node와 git

```bash
node --version
```

```bash
git branch --show-current
```

훅은 Node 18 이상에서 돈다. 브랜치가 `main`이면 작업용 브랜치를 먼저 만들라고 알린다. 작업 중 표시는 브랜치로 사람을 가린다.

### 4. 세션 시작 훅

훅 파일을 직접 돌려 문장이 나오는지 본다.

```bash
printf '{"hook_event_name":"SessionStart","source":"startup","cwd":"%s"}' "$PWD" | node "${CLAUDE_PLUGIN_ROOT}/hooks/session-start.mjs"
```

- `brief 도구를 네 역할로 부른다`는 문장이 든 JSON이 나오면 정상이다.
- 아무것도 나오지 않으면 1번의 `.mcp.json`에서 Garlic 주소를 찾지 못한 것이다.

### 5. 파일 수정 전 훅

아직 없는 파일 경로로 훅을 돌려 서버에 닿는지 본다. 파일을 만들지는 않는다.

```bash
printf '{"hook_event_name":"PreToolUse","tool_name":"Write","cwd":"%s","tool_input":{"file_path":"%s/garlic-setup-check/probe.txt"}}' "$PWD" "$PWD" | node "${CLAUDE_PLUGIN_ROOT}/hooks/claim-check.mjs"
```

- `작업 중 표시 밖이다`는 문장만 나오면 정상이다. 서버에 닿았고 그 경로에 아무 표시가 없다는 뜻이다. 이 확인에는 세션 번호가 없어서 돌릴 때마다 나온다.
- 아무것도 나오지 않으면 그 경로가 내 표시 안이라는 뜻이고 이것도 정상이다.
- `확인하지 못했다`나 `로그인이 끝났다`는 문장이 나오면 그 문장에 이유가 있다. 서버에 닿지 않음, 로그인 자격 없음, Garlic 주소가 바뀜, 로그인이 끝남, 토큰 틀림, `GARLIC_SERVER`가 없거나 저장소의 주소와 다름 가운데 하나다.

### 6. 서버 접속

Garlic의 `brief` 도구를 내 역할로 부른다. 역할은 `garlic:brief` 스킬의 1번대로 정한다.

- 도구가 보이지 않으면 Claude Code가 서버에 접속하지 못한 것이다. `/mcp`에서 garlic이 로그인이 필요하다고 나오면 골라서 로그인한다. 사람 없이 도는 에이전트면 2번의 토큰 덮어쓰기와 1번의 주소를 다시 본다.
- 머리말의 프로젝트가 1번의 프로젝트 키와 같은지 본다.

### 7. 팀의 AI 세팅

`list_settings`를 내 역할로 부른다. 필수 세팅과 내가 고른 선택 세팅마다 본문의 출처와 버전을 읽고, 이 컴퓨터에 그대로 있는지 본다.

- 저장소에 든 스킬은 `.claude/skills/`에서 찾는다.
- 플러그인은 `claude plugin list`로 본다.
- 목록에 있는데 이 컴퓨터에 없거나 버전이 다르면 표에 적는다. 승인 전의 세팅은 쓰지 않는다. 깔지도 않는다.
- "골라 쓸 수 있는 선택 세팅"은 아직 고르지 않은 후보다. 깔지 않고, 이 컴퓨터에 없어도 표에 문제로 적지 않는다. 고르는 것은 사람이 정한다. 사람이 고르라고 하면 `pick_setting`으로 고른다.
- 답에 `새 버전 있음:`이 있으면 표에 적고 사람에게 알린다. 서버가 설치하지는 않는다.

## 알리는 형식

아래 표로 알린다. 실패한 줄에는 고치는 방법을 한 문장으로 적는다. 확인하지 못한 것은 "확인 못 함"이라고 적고 이유를 쓴다.

| 확인한 것 | 결과 | 고치는 방법 |
| --- | --- | --- |
| MCP 연결 파일 | 정상 | |
| 훅의 자격과 서버 주소 | 로그인 자격 없음 | `garlic:login` 스킬로 한 번 로그인한다 |

고칠 수 있는 것이라도 사람에게 묻지 않고 세팅 파일을 바꾸지 않는다. 세팅 파일은 PR로만 바꾼다.

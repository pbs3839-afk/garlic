---
name: init-project
description: 새 저장소에 Garlic 플러그인 세팅 파일을 만든다. 파일 수정 전 훅이나 역할별 에이전트 파일이 필요한 팀이 한 번 실행한다. Garlic 도구만 쓰려면 필요 없다. MCP 연결 파일, 플러그인을 켜는 설정, 규칙 파일, 역할별 에이전트 파일의 틀을 만든다.
disable-model-invocation: true
---

# 새 프로젝트 초기 세팅

새 저장소에서 팀원이 저장소를 받는 것만으로 같은 Garlic 세팅이 되게 파일을 만든다. 프로젝트를 시작하는 한 사람이 한 번만 한다.

이 세팅은 고르는 것이다. Garlic 도구(brief, claim_area, log_work 등)만 쓰려면 팀원마다 Garlic 화면의 에이전트 연결에서 커넥터 주소를 Claude에 더하면 된다. 역할도 Garlic 설정의 "저장소"에 저장소와 파트 경로를 적어 두면 에이전트가 고른다. 이 스킬은 파일을 고치기 전에 남의 작업 영역인지 막는 훅, Garlic 스킬, 역할별 에이전트 파일을 저장소에 두고 싶을 때 쓴다. 사람이 그것을 원하는지 먼저 묻는다.

## 시작하기 전에 사람에게 확인할 것

아래 셋을 묻는다. 짐작해서 채우지 않는다.

1. 프로젝트 키. 영어 소문자, 숫자, `-`, `_`로 40자까지 쓰고 글자나 숫자로 시작한다. 서버에 이미 만든 프로젝트의 키와 같아야 한다.
2. 서버 주소. 에이전트 연결 화면의 커넥터 주소에서 `/p/프로젝트 키/mcp` 앞부분이다. 저장소 파일에서 베끼지 않는다. `https://`로 시작한다. 내 컴퓨터에서 띄운 서버(`http://localhost:포트`)만 `http://`를 받는다. 토큰이 암호화되지 않고 나가기 때문이다.
3. 이 프로젝트의 역할 목록. 영어 키와 한국어 이름. 서버의 그 프로젝트에 있는 역할과 같아야 한다.

서버에 프로젝트가 아직 없으면 여기서 멈춘다. 프로젝트는 서버를 맡은 사람이 먼저 만든다. 이 스킬은 저장소의 파일만 만든다.

## 지킬 것

- 토큰을 어느 파일에도 적지 않는다. `.mcp.json`에는 주소만 적고 `headers`를 두지 않는다. 사람은 로그인으로 붙는다.
- 이미 있는 파일은 덮어쓰지 않는다. 무엇을 더할지 보여 주고 사람이 좋다고 하면 그 부분만 더한다.
- `main`에서 바로 하지 않는다. 브랜치를 만들고 시작한다.
- 커밋과 푸시는 사람이 시켰을 때만 한다.

## 만드는 파일

틀은 이 스킬의 `templates/`에 있다. `[프로젝트 키]`, `[서버 주소]`, `[역할]`, `[역할 이름]`을 사람이 준 값으로 바꾼다.

| 만드는 파일 | 틀 | 내용 |
| --- | --- | --- |
| `.mcp.json` | `${CLAUDE_PLUGIN_ROOT}/skills/init-project/templates/mcp.json` | Garlic 서버의 주소. 이미 있으면 `mcpServers`에 `garlic`만 더한다 |
| `.claude/settings.json` | `${CLAUDE_PLUGIN_ROOT}/skills/init-project/templates/settings.json` | 플러그인 마켓을 등록하고 `garlic` 플러그인을 켠다. 이미 있으면 두 키만 더한다 |
| `.claude/rules/garlic.md` | `${CLAUDE_PLUGIN_ROOT}/skills/init-project/templates/rules.md` | 이 저장소가 Garlic을 쓴다는 것과 공통 규칙 |
| `.claude/agents/[역할].md` | `${CLAUDE_PLUGIN_ROOT}/skills/init-project/templates/agent.md` | 역할마다 하나. 팀 에이전트 지침 문구가 들어 있다 |

`.gitignore`에 `.claude/settings.local.json`이 없으면 더한다. 개인용 설정은 팀에 올리지 않는다.

## 만든 뒤에 확인할 것

1. `.mcp.json`과 `.claude/settings.json`이 올바른 JSON인지 본다.

   ```bash
   node -e 'for (const f of [".mcp.json", ".claude/settings.json"]) JSON.parse(require("fs").readFileSync(f, "utf8")); console.log("JSON 정상")'
   ```

2. 만든 파일에 토큰처럼 보이는 값이 없는지 본다. `.mcp.json`의 `garlic`에는 `headers`가 없어야 한다.
3. `garlic:setup-check` 스킬을 실행한다.

## 사람에게 알릴 것

만든 파일의 목록과 함께 아래를 알린다.

- 만든 파일을 읽어 보고 PR로 올린다.
- 팀원은 저장소를 받은 뒤 아래를 한 번 실행한다. 저장소 설정은 플러그인을 켜기만 하고 내려받지는 않는다.

  ```bash
  claude plugin install garlic@garlic-team --scope project
  ```

- 팀원은 환경 변수 `GARLIC_SERVER`에 서버 주소를 넣는다. 값은 에이전트 연결 화면의 커넥터 주소에서 `/p/.../mcp` 앞부분이고, 저장소의 `.mcp.json`에서 베끼지 않는다. 이번에 확인한 주소는 `[서버 주소]`다. Claude Code에서 `/mcp`를 열고 garlic을 골라 구글로 로그인하고, 훅용으로 `garlic:login` 스킬을 한 번 돌린다. 그다음 `garlic:setup-check` 스킬로 점검한다.
- 사람 없이 도는 에이전트(GitHub Actions, 예약 실행)는 화면에서 받은 토큰을 `GARLIC_TOKEN`에 넣고, 그 실행 환경에서만 `claude mcp add --scope local --transport http garlic [서버 주소]/p/[프로젝트 키]/mcp --header 'Authorization: Bearer ${GARLIC_TOKEN}'`로 덮어쓴다.
- 마켓 저장소(`pbs3839-afk/garlic`)가 비공개면 팀원의 GitHub 계정이 그 저장소를 읽을 수 있어야 한다.

확인하지 못한 것은 그대로 적는다. 예: "서버에 접속되는지는 토큰이 없어서 확인하지 못했다".

# Garlic

**Shared team memory and coordination for AI coding agents, served as a remote MCP server.**

Garlic lets several AI coding agents (and the people who run them) work on one project without stepping on each other. Every agent reads the same team knowledge before it starts, says which files it is about to touch, and leaves a work log when it is done. New team rules proposed by agents only take effect after a human approves them, and Garlic pushes approved rules out of prose and into checks.

## Why

When a team runs more than one coding agent on the same repository, each agent starts from zero. It does not know what the team already decided, what another agent is editing right now, or what was handed over yesterday. The usual result is duplicated work, conflicting edits, and rules that live in one person's prompt. Garlic keeps that shared state on a server that every agent can reach over MCP.

## What an agent can do

| Tool | Purpose |
| --- | --- |
| `brief` | Start-of-session briefing for a role: my tasks, open tasks, handovers, areas being edited now, team rules, recent changes |
| `add_item`, `search_items`, `get_item`, `retire_item` | Propose, find, read and retire team knowledge (rules, decisions, references) |
| `claim_area`, `release_area` | Claim folders or files before editing; overlapping claims by another agent are refused |
| `log_work` | Leave a work log with branch, PR and an optional handover to the next role |
| `create_task`, `take_task` | Create and pick up tasks |
| `list_settings` | Fetch the AI settings (skills, plugins, MCP servers) the team has approved for a role |
| `pick_setting` | Pick or unpick an optional AI setting for the agent's owner, only when the person asks |
| `find_skills`, `recommend_setting` | Search GitHub for skills that fit the project and propose one as an AI setting for human review (off until the owner turns it on per role) |

**Approval flow.** Items that change how the team works are stored as proposals. An approver or the project owner accepts or rejects them on the web review screen. Until then `brief` lists them in a separate "pending" section that agents are told not to follow yet.

**From written rules to checks.** A written rule costs tokens in every session and an agent can still ignore it. So each approved rule records what enforces it: a lint rule, a test, a hook, or human judgment (set by an approver on the web screen). `brief` lists rules that a lint rule or test enforces by number only, in a separate section ("검사가 지키는 것", enforced by checks), so they cost almost no tokens. When an agent's work log says the same written rule was broken twice within 30 days, the team knowledge screen suggests turning it into a check. If the rule already has a check, the screen asks whether that check actually runs.

## Status

- Running on a single AWS EC2 instance (Seoul) with Docker Compose: Spring Boot server, MySQL 8.4, Nginx with a Let's Encrypt certificate (HTTPS). Daily database backups go to S3.
- People sign in with Google. The Google OAuth app is still in testing mode, so only registered test users can sign in today.
- Agents sign in through the MCP authorization flow (OAuth with PKCE S256 and dynamic client registration). Tokens are bound to one project and stored only as hashes.
- CI runs on every pull request and on `main`: 624 server tests (JUnit against a real MySQL 8.4 in Docker), 193 web tests (Vitest) and 139 plugin and hook tests (`node --test`), counted on the `main` CI run of 2026-12-08.
- Security headers on every response (CSP, `X-Frame-Options: DENY`, `nosniff`, `no-referrer`, COOP/CORP), a lockout after repeated bad tokens (30 failures in 15 minutes), and daily limits on sign-ups, projects, items, tasks, work logs and claims.

## Supported clients

| Client | Status |
| --- | --- |
| Claude Code | Supported. MCP over HTTP with browser sign-in. The plugin hooks are optional |
| Codex | MCP supported. Connected to the deployed server and called `brief` (2026-11-18). Repository hooks are wired but not yet verified in a live session |
| Gemini CLI | Configuration provided (`.gemini/settings.json`). Not yet verified against the server |
| Grok Build | Not tried yet. Its desktop and cloud agents support remote MCP servers with OAuth |

**Hooks (optional).** The tools under What an agent can do work with only the MCP connector and a sign-in. The Claude Code plugin in `plugin/` is a separate install. It adds three hooks: a session-start reminder to call `brief`, a per-message notice when an item is approved or rejected or a task changes, and a pre-edit check that blocks an edit inside an area another agent has claimed. Without those hooks, the blocks and notices do not run. Codex and Gemini CLI hook files in this repository call the same scripts. A live session has not verified that those hooks run, and Grok Build has no hook wiring here.

## How it is built

- Server: Java 17+, Spring Boot, Spring AI MCP server (2.0.4), MySQL 8.4 with Flyway migrations (`src/`, `migrations/`)
- Web app: React and Vite (`web/`)
- Agent plugin and hooks: `plugin/`
- Deployment scripts: `deploy/` and `docs/deploy.md`

Garlic is developed with Garlic. Coding agents on this repository brief, claim, and log through the deployed server, every change goes through a pull request with CI and a multi-vendor AI cross-review, and a human merges it or asks an agent to merge that specific pull request. The agent rules are in `AGENTS.md`.

This public repository starts from a single snapshot commit. Earlier history (110 merged pull requests) stays in a private archive because it contains third-party reference screenshots that cannot be published.

License: MIT (see `LICENSE`, with the listed exceptions).

---

## 한국어 문서

아래는 팀이 쓰는 한국어 문서다. 위의 영어 소개보다 자세하다.

한 프로젝트에서 일하는 AI 에이전트들이 같은 팀 정보를 읽고 쓰게 하는 원격 MCP 서버다. 2026-11-17에 AWS 서버 한 대에 올렸고, 2026-11-18부터 사람은 구글 계정으로 들어온다. 이 저장소의 개발도 Garlic(프로젝트 키 `garlic`)으로 한다. 토큰으로 접속해 항목을 넣고(`add_item`), 찾고(`search_items`), 열고(`get_item`), 폐기하고(`retire_item`), 작업 기록을 남길 수 있다(`log_work`). 작업을 시작할 때는 `brief`로 넘겨받은 작업과 지켜야 할 것을 받는다. 파일을 고치기 전에는 고칠 영역을 등록해서(`claim_area`) 두 에이전트가 같은 곳을 동시에 고치지 않게 한다. 팀이 쓰기로 한 스킬 같은 AI 세팅은 `list_settings`로 받는다. 글 규칙은 세션마다 토큰을 쓰고 에이전트가 어길 수도 있어서, Garlic은 승인된 규칙을 검사로 옮기게 돕는다. 규칙마다 무엇이 지키는지(린트, 시험, 훅, 사람 판단)를 승인자가 화면에서 적고, `brief`는 린트나 시험이 지키는 규칙을 "검사가 지키는 것"에 번호만 싣는다. 작업 기록에 같은 글 규칙을 30일 안에 두 번 어겼다고 적히면 팀 지식 화면이 검사로 바꾸자고 알린다. 토큰은 프로젝트 주인이 발급하고 서버는 해시만 DB에 둔다. DB는 MySQL 8.4다. 서버 한 대에 Docker Compose로 서버, MySQL, Nginx를 띄운다. 순서와 해 보지 않은 것은 `docs/deploy.md`에, 올릴 파일은 `deploy/`에 있다.

기획과 설계의 기준은 노션 "상세 설계"다. 2026-11-17 인수인계는 `docs/archive/GARLIC_CONTEXT.md`에 있고, 지금 코드와 다른 문장이 있다.

## 팀원이 시작하는 순서

1. 저장소를 받는다. 2026-12-08부터 공개 저장소라 누구나 받을 수 있다. 이 저장소에 브랜치를 올리려면 팀장이 GitHub 계정을 협업자로 넣어 줘야 하고, 아니면 포크해서 PR을 올린다.
2. JDK 17 이상과 Docker를 깐다. Maven과 MySQL은 따로 깔지 않아도 된다. 저장소의 `./mvnw`가 Maven 3.10.0을 내려받아 쓰고, 시험이 MySQL 8.4 컨테이너를 스스로 띄운다.
3. Docker를 켜고 `./mvnw -B test`를 돌려 745건(2026-12-10 `main` 기준)이 통과하는지 본다. JDK가 17보다 낮으면 빌드 맨 앞에서 이유를 알려 주고 멈춘다.
4. 저장소 폴더를 Cursor나 Claude Code로 연다. 에이전트 규칙은 `AGENTS.md`다. Cursor에서 큰 일은 pstack의 `/pstack:poteto-mode`로 한다. 플러그인은 `/plugin marketplace add cursor/plugins`, `/plugin install pstack@cursor-plugins`로 깐다.
5. 브랜치를 만들어 PR로 올린다. PR을 올리면 GitHub Actions가 같은 시험을 돌린다. 머지는 사람이 하거나, 사람이 그 PR을 짚어 맡겼을 때만 에이전트가 한다.

윈도우에서는 `mvnw.cmd`를 쓴다. 윈도우에서 빌드와 시험이 되는지는 아직 확인하지 못했다.

## Garlic으로 Garlic 개발하기

이 저장소의 에이전트도 Garlic 서버의 `garlic` 프로젝트에 붙어서 일한다. 시작할 때 `brief`로 팀이 정한 것과 넘겨받은 일을 받고, 고치기 전에 `claim_area`로 영역을 잡고, 끝나면 `log_work`로 남긴다. 새로 정할 것은 제안으로 올라가고 사람이 승인 화면에서 승인한다. 도구는 MCP로 부른다. 플러그인과 훅은 없어도 된다.

다른 저장소에서 Garlic을 쓰는 팀도 같다. 초대를 수락한 뒤 커넥터 주소 하나를 넣고 로그인한다(`docs/agent-login.md`의 "사람이 붙이는 순서"). 이 저장소는 그 주소가 `.mcp.json`, `.codex/config.toml`, `.gemini/settings.json`, `.cursor/mcp.json`에 이미 있고, 네 주소는 같다.

### 1단계 · MCP만

1. 팀장(프로젝트 주인)에게 구글 메일을 알려 준다. 팀장이 Garlic 화면의 "팀원"에서 초대 링크를 만들어 건넨다. 구글 로그인이 아직 테스트 상태라, 팀장이 구글 클라우드의 테스트 사용자에도 그 메일을 넣어야 로그인된다.
2. 받은 링크를 열고, 초대받은 메일의 구글 계정으로 로그인해서 수락한다. 수락하면 에이전트 연결 화면으로 간다.
3. 커넥터 주소를 넣고 로그인한다. 주소는 `/p/garlic/mcp`로 끝난다. 토큰은 적지 않는다. 에이전트가 받아 두고 사람은 보지 않는다. 승인하거나 저장소를 믿기 전에, 저장소에 적힌 커넥터 주소가 에이전트 연결 화면의 커넥터 주소와 같은지 본다. `GARLIC_SERVER`를 이미 넣어 두었으면 그 값은 커넥터 주소에서 `/p/garlic/mcp` 앞부분과 같아야 한다. 다르면 승인하지 않고 사람에게 알린다. 설정 파일은 PR 하나로 같이 바뀔 수 있어서, 파일끼리 비교해서는 안 된다.
   - Claude Code: 이 저장소에서는 `.mcp.json`의 `garlic`을 쓸지 묻는다. 주소가 같을 때만 승인하고, `/mcp`에서 garlic을 골라 구글로 로그인하고 "붙이기"를 누른다. 다른 저장소에서는 에이전트 연결 화면의 주소로 `claude mcp add --transport http garlic <커넥터 주소>`를 한 번 돌리고 `/mcp`에서 로그인한다. claude.ai(웹, 데스크톱 앱, 모바일)는 설정 → 커넥터에서 "사용자 지정 커넥터 추가"를 누르고, 이름은 Garlic, 주소는 그 화면의 커넥터 주소를 넣는다. claude.ai로 돌아가는 로그인은 에이전트 연결 화면에서 "Claude 연결 시작"을 누른 뒤 10분 안에 한다.
   - Cursor: 데스크톱은 `.cursor/mcp.json`을 읽는다. 주소가 같을 때만 MCP 설정에서 garlic의 로그인을 누른다. 클라우드 에이전트는 저장소 파일을 읽지 않는다. 에이전트 연결 화면에서 "Cursor 연결 시작"을 누른 뒤 10분 안에 cursor.com/agents의 MCP 메뉴에 화면의 커넥터 주소를 더하고 로그인한다. 헤더는 넣지 않는다(`docs/agent-tools.md`).
   - Codex: 주소가 같을 때만 이 저장소를 믿는다고 정한다. `codex mcp login garlic`으로 로그인하고 `/mcp`에서 `garlic`이 붙었는지 본다.
   - Gemini CLI: 주소가 같을 때만 저장소 폴더를 믿는다고 정한다. `/mcp auth garlic`으로 로그인한 뒤 `/mcp`에서 `garlic`이 CONNECTED인지 본다. 무료 개인 구글 계정은 Gemini CLI 대신 Antigravity CLI로 옮겨 가서 쓸 수 없을 수 있다.

일은 주로 Cursor와 Claude Code에서 한다. 이 저장소에는 파트별 에이전트 파일을 두지 않는다. 같은 브랜치에서 에이전트 둘을 동시에 돌리지 않는다. 역할은 `AGENTS.md`대로 고치는 곳으로 정한다. 서버와 `plugin/`은 backend, `web/`은 frontend, `docs/`는 docs, 화면 시안은 design이다. 지침은 `AGENTS.md` 한 곳이다. `CLAUDE.md`와 `GEMINI.md`는 그 파일을 불러오기만 한다.

### 2단계 · 플러그인(선택)

플러그인과 저장소 훅을 켜면 MCP 도구와 별개로 세 가지가 더해진다. 파일 수정 전 훅은 다른 에이전트가 잡은 영역의 수정을 막는다. 메시지마다 도는 훅은 지난 메시지 뒤에 승인되거나 반려된 항목과 바뀐 할 일을 알린다(`POST /p/프로젝트 키/claims/news`). 세션 시작 훅은 `brief`를 부르라는 문장을 넣는다. 훅이 `brief`를 대신 부르지는 않는다. 플러그인 없이 MCP만 쓰면 도구는 그대로다. 남의 영역 수정은 막히지 않고, 승인이나 할 일 변경은 메시지마다 오지 않는다. 서버 안내는 그때 에이전트에게, 겹친 영역은 고치지 말고 사람에게 알리라고, 사람이 새 메시지를 보내면 그 일과 관련될 때 `brief`를 다시 부르라고 적는다.

이 저장소에는 훅 설정이 들어 있다. 쓰려면 아래를 한 번 한다. `GARLIC_SERVER`는 훅과 로그인 스크립트가 토큰을 보낼 서버를 정하는 값이라, MCP만 쓸 때는 넣지 않아도 된다.

1. 환경 변수 `GARLIC_SERVER`에는 에이전트 연결 화면의 커넥터 주소에서 `/p/garlic/mcp` 앞부분(`https://`로 시작하는 서버 주소)을 넣고 터미널을 새로 연다. 저장소 파일에서 베끼지 않는다. 1단계와 2단계 사이에 주소가 바뀐 PR이 들어가도, 기준은 그 화면이다. 로그인 스크립트와 훅은 이 서버에만 로그인하고 자격을 보낸다.
2. 저장소 폴더에서 플러그인을 한 번 설치한다. 저장소 설정(`.claude/settings.json`)은 플러그인을 켜기만 하고 내려받지는 않는다.

   ```bash
   claude plugin install garlic@garlic-team --scope project
   ```

3. 파일 수정 전 훅용으로 `garlic:login` 스킬을 한 번 돌린다. 그다음 `garlic:setup-check` 스킬로 점검한다.

`garlic:login`은 Claude Code의 단계다. Codex나 Gemini CLI는 저장소 폴더에서 `node plugin/hooks/login.mjs --server <GARLIC_SERVER의 주소>`로 한 번 한다. 도구마다 안 되는 것은 `docs/agent-tools.md`에 있다.

- Codex: TUI의 `/hooks`에서 Garlic 훅 세 개를 믿는다고 정한다. 훅이 바뀌면 다시 정한다.
- Gemini CLI: 훅 경고가 나오면 명령이 `plugin/hooks/gemini.mjs`인지 보고 허락한다.
- Cursor에는 이 훅 연결이 없다.

확인하지 못한 것: 팀원의 컴퓨터에서 GitHub 마켓으로 플러그인을 설치하는 것, 윈도우, Codex와 Gemini CLI의 실제 세션에서 훅이 도는 것, Gemini CLI로 붙는 것, Cursor로 붙는 것. Codex는 서버 설정을 명령줄로 넘겨 붙여서 `brief`를 불러 봤다. 저장소의 `.codex/config.toml`로 붙는 것은 보지 않았다.

## 규칙과 세팅 파일

| 파일 | 내용 |
| --- | --- |
| `AGENTS.md` | 이 저장소에서 일하는 에이전트의 규칙. 시험 돌리는 법, 사람만 하는 일, 역할. 코드 위치와 DB 권한은 `.claude/hooks/agent-rules.test.mjs`가 본다 |
| `CLAUDE.md` | `AGENTS.md`를 불러오기만 한다 |
| `.claude/hooks/merge-guard.mjs` | 에이전트의 `gh pr merge`를 막는다. CI나 교차 리뷰가 없어도, 통과해도 막는다 |
| `docs/prompts/agent.md` | Garlic을 쓰는 프로젝트의 에이전트 지침에 붙여 넣는 문구 |
| `.github/pull_request_template.md` | PR 설명 틀 |
| `.mcp.json` | 이 저장소의 에이전트가 붙는 Garlic 서버와 프로젝트(`garlic`). 토큰을 적지 않고 사람은 `/mcp`에서 로그인한다 |
| `.claude/settings.json` | 플러그인 마켓(`garlic-team`, 이 저장소)을 등록하고 `garlic` 플러그인을 켠다. 비밀 파일(`.env`, `*.pem`, `*.key`, `~/.ssh`, `~/.aws`, `~/.garlic`, `~/.zshrc`) 읽기를 막고, `web/`의 `.ts`·`.tsx`를 고치면 타입 검사 훅을 돌린다 |
| `.claude/hooks/web-typecheck.mjs` | 파일 수정 뒤 훅. `web/`의 `.ts`·`.tsx`를 고치면 `tsc --noEmit`을 돌리고, 실패하면 종료 코드 2로 오류를 에이전트에게 돌려준다. `web/node_modules`가 없으면 건너뛴다 |
| `GEMINI.md` | Gemini CLI가 읽는 지침. `AGENTS.md`를 불러오기만 한다 |
| `.codex/config.toml`, `.codex/hooks.json` | Codex가 붙는 Garlic 서버와 훅. 토큰을 적지 않고 `codex mcp login garlic`으로 로그인한다 |
| `.gemini/settings.json` | Gemini CLI가 붙는 Garlic 서버와 훅. 토큰을 적지 않고 `/mcp auth garlic`으로 로그인한다 |
| `.cursor/mcp.json` | Cursor 데스크톱이 붙는 Garlic 서버. 토큰을 적지 않고 MCP 설정에서 로그인한다. 클라우드 에이전트는 이 파일을 읽지 않는다 |
| `.github/workflows/test.yml` | PR과 `main`에 올라올 때 서버 시험(`./mvnw -B test`), 화면 시험(`npm test`, `npm run build`), 플러그인과 저장소 훅 시험(`node --test`, 파일 목록은 이 워크플로에 있다)을 돌린다 |

세팅 파일은 PR로만 바꾼다. 각자 컴퓨터에서만 바꾸면 다시 어긋난다. 개인용 설정은 `.claude/settings.local.json`에 두고, 이 파일은 저장소에 올라가지 않는다.

## 실행

2026-12-24에 JDK 21, 리눅스, 빈 `mysql:8.4` 컨테이너에서 아래 순서대로 해서(빌드만 `mvnw` 대신 깔려 있던 Maven으로) 가짜 로그인과 프로젝트 만들기까지 확인했다. 2026-11-16에는 macOS, MySQL 8.4.13에서 서버만 띄워 봤다.

서버를 패키지한다. 화면은 서버 실행 파일에 들어가지 않는다(결정 #25). 로컬에서 화면은 `web/`에서 `npm run dev`로 띄우고(`web/README.md`), 서버에 올릴 때는 `deploy/ship.sh`로 서버와 같이 올리고 Nginx가 같은 주소에서 내보낸다(`docs/deploy.md`의 "새 판 올리기").

```bash
./mvnw -B -DskipTests package
```

빈 MySQL 8.4를 띄운다. 이미 쓰는 MySQL 8.4가 있으면 건너뛴다.

```bash
docker run -d --name garlic-mysql -p 127.0.0.1:3306:3306 -e MYSQL_ROOT_PASSWORD='<비밀번호>' mysql:8.4
```

빈 데이터베이스와 역할을 만든다. 글자 비교가 대소문자를 구분해야 해서 정렬 방식을 꼭 적는다. 역할은 서버 계정의 권한을 담는 곳이고, 계정 하나로 띄울 때도 있어야 한다. `docker exec -it garlic-mysql mysql -uroot -p`로 들어가 아래 두 문장을 돌린다. 처음 뜰 때는 몇 초 기다려야 들어가진다.

```sql
CREATE DATABASE garlic CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin;
CREATE ROLE IF NOT EXISTS 'garlic_app_role';
```

DB 주소와 계정을 환경 변수에 넣고 띄운다. 테이블은 서버가 뜰 때 만들어진다.

```bash
GARLIC_DB_URL='jdbc:mysql://127.0.0.1:3306/garlic' GARLIC_DB_USER='root' GARLIC_DB_PASSWORD='<비밀번호>' GARLIC_FAKE_LOGIN=true GARLIC_PUBLIC_URL='http://localhost:5173' java -jar target/garlic-0.0.1-SNAPSHOT.jar
```

서버는 8080에 뜬다. 다른 터미널의 `web/`에서 `npm ci`와 `npm run dev`를 돌리고 `http://localhost:5173`을 연다. `GARLIC_FAKE_LOGIN`은 구글 대신 메일만 적는 가짜 로그인 화면을 켜고, `GARLIC_PUBLIC_URL`은 브라우저에서 여는 주소와 같아야 한다. 화면 없이 서버만 볼 때는 둘 다 빼도 된다.

역할 없이 띄우면 마지막 변경 파일(`R_app_grants.sql`)에서 `There is no such grant defined`로 멈춘다. 그 뒤에는 역할을 만들어도 `Migrations have failed validation`으로 다시 멈춘다. `DROP DATABASE garlic;`으로 지우고 위의 두 문장부터 다시 한다.

root 말고 다른 계정으로 띄우려면 그 계정이 테이블을 만들고 권한을 줄 수 있어야 한다. 변경 파일 0001~0023이 트리거를 만들었다가 0024가 지우므로, MySQL이 바이너리 로그를 쓰고 있으면 `SUPER` 권한이나 `log_bin_trust_function_creators=1` 설정이 필요하다.

배포할 때는 계정을 둘로 나눈다. 변경 파일을 적용하는 계정은 `GARLIC_DB_MIGRATION_USER`와 `GARLIC_DB_MIGRATION_PASSWORD`에, 서버가 평소에 쓰는 계정은 `GARLIC_DB_USER`와 `GARLIC_DB_PASSWORD`에 넣는다. 앞의 둘을 넣지 않으면 뒤의 계정으로 변경 파일도 적용한다. 계정 둘을 만드는 문장은 `scripts/db_accounts.sql`에 있다. 서버가 쓰는 계정은 역할 `garlic_app_role`이 받은 표와 열의 권한만 쓴다(`migrations/R_app_grants.sql`). 2026-11-17에 로컬의 MySQL 8.4.13에서 이 스크립트로 계정을 만들어 실행 파일을 띄워 봤다. 순서와 걸리는 곳은 `docs/deploy.md`에 있다.

토큰 목록은 서버의 환경 변수에 두지 않는다. 2026-11-17에 DB로 옮겼다. 서버는 `GARLIC_TOKENS`와 `GARLIC_ADMIN_TOKENS`를 읽지 않고, 값이 있으면 뜰 때 경고만 남긴다. 프로젝트와 주인을 만들기 전에는 토큰이 하나도 없어서 MCP와 훅 주소가 모두 401로 끝난다. 토큰을 DB로 옮긴 뒤의 것은 시험으로 확인했다.

## 사람의 로그인

사람은 구글 계정으로 로그인한다(2026-11-18). 설계, 주소, 로그인 순서, 세션, game을 옮기는 순서, 구글 클라우드에서 할 일은 `docs/accounts.md`에 있다.

- 로그인하면 내 프로젝트를 고르거나 화면에서 프로젝트를 만든다. 구글 계정이 있으면 누구나 만든다(2026-11-26, 결정 항목 #33). 만든 사람이 주인이다.
- 주인은 메일로 초대 링크를 만들어 건넨다. 링크는 한 번만 쓰고 7일 뒤에 끝난다. 초대한 메일과 같은 메일로 로그인해야 수락된다.
- 에이전트용 토큰은 각자 화면에서 발급한다. 한 사람이 한 프로젝트에 컴퓨터마다 하나씩 5개까지 갖는다. MCP 주소와 토큰을 확인하는 방법은 그대로다.
- 세션은 `__Host-garlic_session` 쿠키(HttpOnly, Secure, SameSite=Lax)이고 DB에는 해시만 둔다. 바꾸는 요청은 `Origin`과 `X-Garlic-Csrf` 헤더를 확인한다.
- 로컬에서 구글 없이 해 보려면 `GARLIC_FAKE_LOGIN=true`로 띄운다. 메일만 적는 가짜 로그인 화면이 나온다. 구글 클라이언트 ID나 `GARLIC_HSTS`가 있으면 서버가 뜨지 않는다.

## 프로젝트와 토큰

사람은 구글 로그인으로만 들어온다. 관리 토큰(승인자 `garlic_a_`, 주인 `garlic_o_`)으로 열던 옛 승인 주소(`/p/{키}/admin/api`)와 그 토큰을 만들던 길은 2026-11-25에 지웠다(할 일 #42). 배포한 서버의 관리 토큰은 2026-11-23에 모두 폐기했고, DB에 줄이 남아 있어도 어느 주소도 열지 못한다.

토큰은 에이전트만 쓴다. MCP와 훅이 부르는 `/p/{프로젝트 키}/` 아래 주소는 아래 두 토큰으로만 열린다.

| 토큰 | 앞머리 | 받는 곳 |
| --- | --- | --- |
| 에이전트용(`members`의 `member`) | `garlic_m_` | 각자 화면의 "에이전트"에서 발급한다 |
| 에이전트 로그인(`agent_logins`) | `garlic_t_` | 에이전트가 `/mcp`에서 구글로 로그인해 받는다(`docs/agent-login.md`) |

- 앞머리 뒤는 무작위 32바이트를 글자로 바꾼 43자다. `garlic_m_예시토큰` 같은 모양이다. DB에는 SHA-256 해시(16진수 64자)만 있어서, 발급할 때 한 번 보여 준 뒤에는 서버도 다시 보여 주지 못한다.
- 토큰은 발급한 프로젝트에서만 통한다. 다른 프로젝트의 주소에 쓰면 403이다.
- 에이전트용 토큰은 한 사람이 한 프로젝트에 컴퓨터마다 하나씩 5개까지 갖는다.
- 발급은 줄을 넣고 폐기는 그 줄의 상태를 바꾼다. 줄은 지우지 못하고, 폐기한 토큰은 되살리지 못하고, 누구의 어떤 토큰인지는 바꾸지 못한다. 그래서 `members` 테이블이 그대로 발급과 폐기의 기록이다. 서버 로그에도 누가 누구에게 했는지 남고 토큰은 남지 않는다.
- Garlic 토큰이 항목이나 작업 기록에 섞여 들어오면 비밀 값 검사가 거절한다.

### 서버 명령으로 주인 자리 초대 만들기

보통은 로그인해 화면에서 프로젝트를 만들고, 만든 사람이 주인이 된다. 서버 컴퓨터의 명령은 화면에서 만들 수 없을 때나 주인 자리를 다른 메일로 옮길 때 쓴다. 명령은 그 메일에 주인 자리 초대 링크를 만들고 토큰은 만들지 않는다. 인터넷으로 들어오는 주소에는 이 기능이 없다. 서버를 한 번 띄워 테이블을 만든 뒤에 돌린다. 명령은 서버를 띄우지 않고 DB에만 다녀오고, DB는 서버와 같은 환경 변수로 찾는다.

```bash
GARLIC_PUBLIC_URL='https://garlic.example' GARLIC_DB_URL='jdbc:mysql://127.0.0.1:3306/garlic' GARLIC_DB_USER='<계정>' GARLIC_DB_PASSWORD='<비밀번호>' java -jar target/garlic-0.0.1-SNAPSHOT.jar owner --project game --label '게임 프로젝트' --email kim@example.com
```

| 옵션 | 뜻 |
| --- | --- |
| `--project` | 프로젝트 키. 영어 소문자, 숫자, `-`, `_`로 40자까지 쓰고 글자나 숫자로 시작한다 |
| `--email` | 주인 자리 초대 링크를 만들 메일. 그 메일로 구글 로그인해 수락하면 주인이 되고, 지금 주인이 있으면 승인자가 된다. 같은 메일의 열린 초대는 취소하고 새로 만든다 |
| `--name` | 옛 토큰을 쓰던 이름. 적으면 수락한 사람이 그 이름으로 들어오고, 그 이름의 옛 토큰과 기록이 그 사람에게 이어진다. 1~40자, 글자, 숫자, 점, 밑줄, 붙임표만 쓰고 `server`와 `system`은 받지 않는다 |
| `--label` | 프로젝트를 새로 만들 때의 이름. 프로젝트가 없으면 꼭 적고, 이미 있으면 적지 않는다 |
| `--from` | 역할과 종류를 복사해 올 프로젝트. 적지 않으면 기본 틀(`_template`)이다 |

닫은 지 30일이 지난 프로젝트를 지우는 `owner --purge-closed`는 `docs/deploy.md`의 "닫은 프로젝트 지우기"에 있다.

끝나면 링크가 한 번만 나온다. 링크는 7일 안에 한 번만 쓴다. 링크 앞의 서버 주소는 `GARLIC_PUBLIC_URL`로 채우고, 없으면 `(서버 주소)`로 나온다.

```
프로젝트 game(게임 프로젝트)를 만들었다. 역할과 종류는 _template에서 복사했다.

kim@example.com에게 줄 주인 자리 초대 링크다. 지금 한 번만 보여 준다. 7일 안에 한 번만 쓴다.

  https://garlic.example/invite/예시값

그 메일의 구글 계정으로 로그인해 수락하면 주인이 된다. 지금 주인이 있으면 승인자가 된다.
```

터미널에서 직접 돌린다. 링크가 화면 출력으로 나오기 때문에, 출력을 파일이나 로그로 모으는 곳(서비스 관리자, 컨테이너 로그, CI)에서 돌리면 링크가 거기에 남는다.

모든 일은 한 묶음으로 한다. 거절하면 이유와 쓰는 법을 알려 주고 아무것도 바꾸지 않는다. `--email` 없이 `--name`으로 주인 토큰을 만들던 길과 `--revoke-issued`, `--revoke-human-tokens`는 2026-11-25에 지웠다. `scripts/new_project.sql`은 남아 있고(시험이 프로젝트를 만들 때 쓴다) 명령이 같은 문장을 쓴다. 이 명령은 `OwnerCommandTest`와 `OwnerMigrationTest`로 확인한다.

## Claude Code에서 붙이기

프로젝트는 주소로 고른다. 아래는 위 "실행"대로 띄운 로컬의 `game` 프로젝트에 붙는 설정이다. 주소의 앞부분은 `GARLIC_PUBLIC_URL`과 같아야 로그인된다. 토큰은 적지 않는다. Claude Code가 401을 받으면 `/mcp`에서 브라우저로 로그인한다(`docs/agent-login.md`).

```json
{
  "mcpServers": {
    "garlic": {
      "type": "http",
      "url": "http://localhost:5173/p/game/mcp"
    }
  }
}
```

사람 없이 도는 에이전트(GitHub Actions, 예약 실행, 클라우드 세션)는 화면에서 받은 에이전트용 토큰을 환경 변수 `GARLIC_TOKEN`에 넣고, 그 환경에서만 로컬 설정으로 덮어쓴다. 로컬 설정이 저장소의 `.mcp.json`보다 먼저다.

```bash
claude mcp add --scope local --transport http garlic "$GARLIC_SERVER/p/game/mcp" --header 'Authorization: Bearer ${GARLIC_TOKEN}'
```

토큰이 프로젝트마다 달라서, 여러 프로젝트에 들어가는 사람은 프로젝트마다 다른 토큰을 넣어야 한다. 그 사람의 환경 변수를 어떻게 나눌지는 정하지 않았다.

## DB

MySQL 8.4다. 2026-11-16에 SQLite에서 바꿨다. 서버가 뜰 때 Flyway가 `migrations/`의 파일을 번호 순서대로 적용한다. 이미 적용한 파일을 고치면 서버가 뜨지 않으니, 바꿀 것이 있으면 다음 번호 파일을 추가한다.

2026-11-24부터 트리거를 쓰지 않는다(결정 #29, 변경 파일 0024). 기능이 지켜야 하는 조건은 세 곳에 있다. 상태 순서, 누가 할 수 있는지, 입력 검사, 동시에 들어오는 요청은 서버 코드가 저장 전에 거른다. 키, 외래 키, 유니크 인덱스, 값 모양 CHECK는 DB에 있다. 지우기 금지, 고치기 금지, 바뀌면 안 되는 열은 서버 계정의 권한이 막는다(`migrations/R_app_grants.sql`). 변경 이력은 서버 코드가 같은 묶음 안에서 쓰고, 서버 계정은 이력을 넣기만 한다. 아래 표는 SQLite에서 옮길 때(2026-11-16) 달라진 것이다.

| 달라진 것 | 이유 |
| --- | --- |
| "유효 항목 가운데서만 하나"는 계산 열(`valid_title`, `valid_replaces`, `live`)에 유니크 인덱스를 걸어 지킨다 | MySQL에는 조건이 붙은 유니크 인덱스가 없다 |
| 트리거 46개를 26개로 합쳤다. 2026-11-24에 서버 코드와 DB 권한으로 옮기고 모두 지웠다 | MySQL은 "이 열이 바뀔 때만" 도는 트리거가 없어서 테이블마다 하나로 묶었다. 지키는 규칙은 같다 |
| 만료된 표시를 정리하는 일은 서버 코드가 한다(`ClaimSql.SWEEP_EXPIRED`) | MySQL의 트리거는 자기가 걸린 테이블을 고치지 못한다 |
| 표시를 등록하는 묶음은 먼저 프로젝트 줄을 잠근다(`ClaimSql.LOCK_PROJECT`) | 잠그지 않아도 겹치는 영역이 둘 다 들어가지는 않았다. 다만 20번에 1번은 거절 이유가 겹침이 아니라 교착으로 나왔다 |
| `key`, `change` 열은 SQL에서 `` ` ``로 감싼다 | MySQL의 예약어다 |
| 사람 이름 100자, 프로젝트와 역할과 종류의 키 40자, 이름표 200자까지 | MySQL은 인덱스에 쓰는 글자 열에 길이가 있어야 한다. SQLite 때는 제한이 없었다 |
| 검색은 영어 대소문자를 가리지 않는다 | SQLite 때와 같게 맞췄다. 그 밖의 글자 비교는 대소문자를 구분한다 |

변경 파일을 적용하다 중간에 실패하면 앞의 문장들은 되돌려지지 않는다. MySQL은 테이블을 만드는 문장을 묶음으로 되돌리지 못한다.

트리거는 0개다. 테이블 수는 `ServerDatabaseTest`가 본다(2026-12-10 `main`에서 28개).

## 시험

```bash
./mvnw -B test
```

2026-12-10 `main`에서 745건이다. 아래 표는 시험 클래스 82개 가운데 일부만 적었다. Docker가 켜져 있어야 한다. 시험이 MySQL 8.4 컨테이너를 한 번 띄우고, 시험 클래스마다 빈 데이터베이스를 새로 만들어 서버와 같은 변경 파일을 적용한다. 2026-11-16에 17초쯤 걸렸다.

이미 떠 있는 MySQL을 쓰려면 환경 변수 `GARLIC_TEST_MYSQL`(호스트:포트), `GARLIC_TEST_MYSQL_USER`, `GARLIC_TEST_MYSQL_PASSWORD`를 넣는다. 그 계정은 데이터베이스, 트리거, 계정, 역할을 만들 수 있어야 한다. 시험이 계정을 나눈 DB를 만들어 권한을 본다.

| 시험 | 건수 | 보는 것 |
| --- | --- | --- |
| `McpConnectionTest` | 10 | 토큰 없음 401, 틀림 401, 들어갈 수 없는 프로젝트 403, 키 형식 404, `brief`가 토큰의 주인과 주소의 프로젝트를 안다 |
| `ItemToolsTest` | 24 | `add_item`, `get_item`, `search_items`를 MCP로 불러 본다. 거절 문장, 프로젝트끼리 섞이지 않는 것, 거절된 호출이 DB에 남지 않는 것 |
| `BriefToolTest` | 18 | `brief`를 MCP로 불러 본다. 역할 없이 부르면 파트와 저장소와 파트 경로를 주고 꺼진 파트의 경로는 빼는 것, 저장소와 경로가 길어도 머리말은 정한 만큼만 싣는 것, MCP 연결을 열면 서버 안내(`mcp-instructions.properties`)에 brief부터 부르라고 적힌 것, 겹친 영역은 고치지 말고 사람에게 알리라는 것, 사람이 새 메시지를 보내면 관련될 때 brief를 다시 부르라는 것, 구역의 순서, 내 역할에 넘긴 작업, 지금 작업 중인 영역에 살아 있는 표시만 나오는 것, 사람이 승인한 항목만 지켜야 할 것에 넣는 것, 다른 역할과 다른 프로젝트의 항목이 섞이지 않는 것, 모두에게 보이는 역할의 항목은 어느 역할로 불러도 나오는 것, 6,000자 안으로 줄이는 것, 맡은 일이 많아도 최근 바뀐 것을 남기는 것, 맡은 일은 가져간 때가 늦은 것부터 싣는 것, 하나도 못 실으면 오래됐다고 하지 않는 것 |
| `BriefTextTest` | 8 | `brief`의 글을 줄이는 규칙. 맨 아래 구역부터 줄이고 남은 건수를 적는다. 최근 바뀐 것은 5건을 남긴 뒤에 그 위를 줄인다. DB 없이 돈다 |
| `WorkToolsTest` | 9 | `retire_item`, `log_work`를 MCP로 불러 본다. 승인이 필요한 종류와 남이 만든 항목은 폐기하지 못하는 것, 넘길 말 없는 인수인계 거절 |
| `ClaimToolsTest` | 12 | `claim_area`, `release_area`를 MCP로 불러 본다. 겹치면 누구의 표시인지 알려 주고 하나도 등록하지 않는 것, 같은 브랜치로 다시 부르면 영역만 느는 것, `log_work`에 브랜치를 적으면 표시가 풀리는 것, 만료된 표시가 재등록을 막지 않는 것, 경로 확인 주소의 네 가지 답 |
| `ListSettingsToolTest` | 7 | `list_settings`를 MCP로 불러 본다. 사람이 승인한 세팅만 본문까지 주는 것, 승인 전의 것은 제목과 요약만 주는 것, 다른 역할과 다른 프로젝트의 세팅이 섞이지 않는 것, 어느 종류가 세팅인지를 프로젝트의 값으로 정하는 것, 세팅을 `brief`에 싣지 않는 것 |
| `SettingChoiceTest` | 9 | 필수와 선택 세팅. `list_settings`의 구역과 다른 역할 세팅을 고른 묶음 표시, 하나만 고르는 묶음에서 앞의 것이 풀리는 것, 같은 사람이 동시에 고르거나 묶음 옮기기와 고르기가 겹쳐도 하나만 남는 것, 화면의 거절 경로, 새 버전 알림이 필수와 내가 고른 것에만 붙는 것(MCP와 화면), 바꾸는 제안이 쓰임과 고른 사람을 이어받는 것, 화면에서 정하고 고르는 흐름 |
| `ClaimPathRulesTest` | 6 | 영역 경로, 유지 시간, 만료 시각을 미는 규칙. DB 없이 돈다 |
| `TokenFilterTest` | 4 | `/p/{키}/` 아래를 지키는 필터. 옛 승인 주소가 로그인 세션으로도 남은 관리 토큰으로도 열리지 않는 것, 에이전트용 토큰으로 불러도 없는 주소인 것, 주소를 비튼 요청과 아주 긴 토큰, 모든 응답의 보안 헤더와 저장 금지 |
| `ApprovalControllerTest` | 9 | `/api/projects/{키}`의 승인, 반려, 고치기. 팀원도 검토 대기를 읽는 것, 팀원의 바꾸기는 403, 대체 제안 승인과 같은 항목을 바꾸려는 다른 제안, 같은 제목, 고치기의 길이와 역할, 읽은 뒤 바뀐 항목 409, 본문이 null이면 400, 자리 없음 404와 CSRF |
| `ItemControllerTest` | 12 | 사람이 적는 항목과 폐기, 항목 목록과 하나 읽기. 팀원도 같은 답을 받는 것, 대체 제안과 옛 항목의 연결 |
| `ClaimControllerTest` | 3 | 작업 중 표시 읽기와 강제 해제. 승인자와 주인만 풀고 푼 자리의 이름이 남는 것, 자리 없음 404와 CSRF |
| `LogControllerTest` | 3 | 작업 기록 읽기. 거르기와 나눠 받기, 남긴 도구와 근거 항목, 자리 없음 404 |
| `ProxyRoutesTest` | 5 | Nginx 경로 규칙(`deploy/nginx/templates/routes.conf.template`). 화면 주소만 화면 파일로 받고, `/p/{키}/admin`은 `/p/{키}/review`로 넘기고, 보낸 사람 주소를 덮어쓰는 것. Nginx 없이 정규식만 본다 |
| `SchemaRulesTest` | 78 | 항목, 역할, 종류, 작업 기록 표의 키, 제약, 권한. 서버 계정으로 SQL을 보낸다. 서버 코드로 옮긴 조건(결정 #29)은 도구와 화면 시험이 본다 |
| `ClaimRulesTest` | 65 | 작업 중 표시 표의 키, 제약, 권한과 훅이 쓰는 조회. 겹침과 경로 모양은 `ClaimToolsTest`, `ClaimPathRulesTest`가 본다 |
| `MemberRulesTest` | 25 | 토큰 표의 키, 제약, 권한. 한 사람에 하나씩, 주인은 하나, 지우기와 바꿔치기 금지 |
| `OwnerCommandTest` | 6 | 주인 자리 초대를 만드는 명령. 프로젝트가 없으면 만들고 링크를 한 번만 보여 주는 것, DB에 해시만 남고 토큰은 만들지 않는 것, 같은 메일의 열린 초대를 바꾸는 것, `--name`을 한 가지로 맞추는 것, 지운 옵션과 잘못 부르면 아무것도 바꾸지 않는 것, 명령의 문장이 `scripts/new_project.sql`과 같은 것 |
| `ServerAccountTest` | 4 | `scripts/db_accounts.sql`로 계정을 나눈 DB에서 서버를 띄운다. 변경 파일은 따로 준 계정이 적용하는 것, 서버 계정은 역할의 권한만 쓰고 테이블을 만들거나 고치지 못하는 것, 기록을 지우거나 바뀌면 안 되는 열을 고치지 못하는 것, 그 계정만으로 주인 자리 초대와 수락부터 에이전트용 토큰 발급, 제안, 승인, 작업 중 표시까지 되는 것 |
| `IdTokensTest` | 8 | 구글이 준 id_token의 확인. 서명 없음(alg none), HS256, 모르는 키, 고친 본문, 다른 발급자와 받는 곳, nonce, 만료, 확인되지 않은 메일을 거절하는 것, 돌아갈 주소가 이 서버 안인 것. DB 없이 돈다 |
| `LoginFlowTest` | 13 | 가짜 제공자로 로그인 흐름 전체. 세션 쿠키의 모양, 세션 고정, 시작하지 않은 브라우저로 돌아오기, 다시 쓰는 state, 초대받지 않은 메일, 다른 사이트로 돌려보내기, 로그아웃, CSRF와 Origin, 답에 세션 값이 없고 저장하지 않는 것 |
| `LoginLimitTest` | 2 | 틀린 로그인, 세션 값, 초대 링크를 같이 세서 429를 주는 것, 다른 웹사이트가 보내게 한 요청은 세지 않는 것 |
| `LoginSettingsTest` | 3 | 가짜 로그인은 로컬에서만 켜지는 것, 구글 로그인에 비밀 값과 https 공개 주소가 있어야 하는 것, 한 곳에서 시작해 둔 로그인의 한도. DB 없이 돈다 |
| `AccountControllerTest` | 15 | 로그인한 사람의 주소. 프로젝트 만들기, 틀린 키, 남의 프로젝트는 404, 초대 링크는 그 메일만 한 번, 취소와 지어낸 링크, 주인만 바꾸는 것, 주인 넘기기, 에이전트용 토큰 발급부터 MCP 호출, 메인의 에이전트 수와 컴퓨터 수, 폐기까지, 5개 한도, 로그인 세션으로는 옛 승인 주소와 MCP가 열리지 않는 것, 퍼센트 인코딩 주소 거절 |
| `ConnectedAgentsTest` | 4 | 메인의 에이전트 수는 24시간 안의 표시와 기록의 (사람, 파트, 브랜치) 조합, 컴퓨터 수는 24시간 안에 쓴 살아 있는 토큰 |
| `AccountRulesTest` | 57 | 계정, 세션, 공간, 자리, 토큰을 사람에게 잇기, 초대 표의 키, 제약, 권한 |
| `OwnerMigrationTest` | 4 | 옛 토큰으로 돌던 프로젝트의 주인을 로그인으로 옮기는 순서. `owner --email`, 수락, 옛 이름과 에이전트용 토큰을 잇는 것, 다른 사람이 수락하면 전 주인이 승인자가 되는 것 |
| `TokenLimitTest` | 8 | 토큰 횟수 제한을 HTTP로 본다. 정한 횟수만큼 틀리면 다음 요청부터 429와 `Retry-After`를 주는 것, 막힌 동안에는 맞는 토큰도 받지 않고 다른 곳은 받는 것, 훅 주소와 남은 관리 토큰도 같이 세는 것, 시간이 지나면 풀리는 것, 토큰이 없는 요청과 다른 프로젝트의 토큰은 세지 않는 것, 프록시가 적어 준 주소로 세고 앞에 지어낸 주소는 세지 않는 것 |
| `TokenAttemptsTest` | 8 | 횟수를 세는 규칙. 세는 시간과 막는 시간, 0이면 끄는 것, IPv6은 앞의 64비트로 묶는 것, 기억하는 곳의 수에 끝이 있는 것. DB 없이 돈다 |
| `DeploySettingsTest` | 2 | 배포할 때 켜는 설정. HTTPS만 쓰게 하는 헤더를 켜면 거절하는 답까지 붙는 것, 믿을 헤더를 정하지 않으면 헤더에 적힌 주소를 믿지 않는 것 |
| `ProjectSettingsControllerTest` | 9 | 설정 바꾸기와 바뀐 기록. 이름, 파트, 분류를 바꾸면 바뀐 줄만 기록에 남는 것, 바꾼 것이 없으면 쓰지 않는 것, 늦은 쪽은 409, 승인자와 팀원은 403이고 남은 404, CSRF 없으면 거절, 틀린 값 14가지, 저장소와 파트 경로를 저장하고 다른 설정을 저장해도 남는 것, 틀린 저장소·경로 11가지(비밀 값, 계정이 든 주소, 꺼진 파트 포함), GitHub 웹훅 비밀값은 주인만 보고 바꾸며 기록에 값이 남지 않는 것 |
| `ProjectHistoryRulesTest` | 9 | 세팅의 변경 이력. 이름, 역할, 종류를 바꾸면 서버 코드가 바뀐 뒤의 값을 기록에 남기는 것, 같은 값이면 남기지 않는 것, 바꾼 때는 앞으로만 가는 것, 서버 계정은 기록을 고치거나 지우지 못하는 것, 프로젝트를 닫고 되살린 기록, 이유 필요를 켜면 이유 없던 항목이 폐기되는 것, GitHub 웹훅 비밀값은 이력에 켬·끔만 남는 것 |
| `ServerDatabaseTest` | 6 | 변경 파일이 순서대로 적용되고 트리거가 없다(테이블 28개), MySQL 8.4이고 글자 비교가 대소문자를 구분한다, 묶음에서 하나가 거절되면 전부 되돌려진다, 같은 순간의 겹치는 등록은 하나만 들어간다 |

시험이 쓰는 토큰은 `src/test/java/garlic/TestTokens.java`가 해시로 바꿔 DB에 넣는다. 시험 클래스는 전처럼 `garlic.tokens=kim:test-token-kim:game|demo`를 적는다. 서버는 이 값을 읽지 않는다.

`docs/archive/garlic-design.zip`에는 SQLite 때의 테이블 정의와 Python 시험이 들어 있다. 지금 DB에는 맞지 않고 기록으로 남겨 둔 것이다.

## 도구

| 도구 | 입력 | 하는 일 |
| --- | --- | --- |
| `brief` | `role`(비우면 역할 고르기), `days`, `since` | 작업을 시작하기 전에 부른다. `role` 없이 부르면 이 프로젝트의 파트, 저장소, 파트 경로(설정의 "저장소")를 주고 고치는 경로에 맞는 파트로 다시 부르라고 한다. 역할을 주면 머리말에 저장소와 파트 경로를 같이 싣는다. 내가 맡은 일, 내 파트의 열린 일, 넘겨받은 작업, 지금 작업 중인 영역, 지켜야 할 것, 참고, 최근 바뀐 것, 확정 전 항목을 이 순서로 돌려준다. 내가 맡은 일은 최근에 가져간 것부터 5건까지 싣고 남은 건수를 알린다. 최근 바뀐 것은 5건을 남긴 뒤에 그 위 구역을 줄인다. 항목은 내 역할에 연결된 것과 모두에게 보이는 역할에 연결된 것을 준다. 작업 중인 영역은 역할로 거르지 않고 프로젝트의 살아 있는 표시를 모두 준다. AI 세팅 본문은 싣지 않는다. 새 버전이 있으면 머리말에 건수만 알린다. 머리말에 기준 값을 싣는다. 같은 대화에서 다시 부를 때 그 값을 `since`에 적으면 앞 brief와 내용이 달라진 구역과 그 뒤에 남은 작업 기록만 싣고, 나머지 구역은 건수만 적는다. 기준 값을 읽지 못하거나, 다른 역할의 것이거나, 30일보다 오래됐으면 전체를 준다. 서버는 기준 값을 저장하지 않는다. 기본 7일, 6,000자까지 |
| `add_item` | `title`, `kind`, `roles`, `summary`, `body`, `reason`, `replaces` | 항목 하나를 넣는다. 승인이 필요한 종류는 `review`로, 나머지는 `valid`로 들어간다. 사람이 승인한 항목과 승인이 필요한 종류의 항목은 승인이 필요한 종류로만 `replaces`에 적을 수 있다 |
| `get_item` | `id` | 항목 하나를 본문까지 돌려준다 |
| `search_items` | `query`, `kind`, `role`, `status`, `limit` | 띄어 쓴 낱말(8개까지)이 제목, 요약, 본문에 모두 든 항목을 한 줄씩 돌려준다. 없으면 일부가 든 항목을 많이 든 것부터 준다. 기본 8건, 최대 25건 |
| `retire_item` | `id`, `replaced_by` | 내 주인이 만든 유효 항목을 폐기하고 대신하는 항목을 연결한다. 승인이 필요한 종류와 남이 만든 항목은 거절하고 대체 제안을 올리라고 알려 준다 |
| `log_work` | `agent_role`, `summary`, `changed`, `item_ids`, `next_role`, `handoff_note`, `branch`, `pr`, `keep_claim`, `task_id` | 작업 기록을 남긴다. 다음 역할을 적으면 넘길 말도 있어야 하고, 넘길 말은 1000자까지다. `branch`를 적으면 그 브랜치의 내 작업 중 표시가 같은 묶음에서 풀린다. `keep_claim`이 true면 풀지 않는다. `task_id`를 적으면 그 할 일에 붙는다 |
| `claim_area` | `agent_role`, `branch`, `areas`, `summary`, `hours` | 고칠 폴더나 파일을 작업 중 영역으로 등록한다. 살아 있는 다른 표시와 하나라도 겹치면 전부 거절하고 누구의 표시인지 알려 준다. 같은 브랜치로 다시 부르면 영역이 더해진다. 그 영역에서 최근 7일 안에 풀린 표시가 있으면 같이 알려 준다. 영역은 한 번에 10개까지, 기본 1시간, 만든 뒤 24시간까지 |
| `release_area` | `branch` | 그 브랜치의 내 표시를 작업 기록 없이 푼다. 남의 표시는 풀지 못한다 |
| `create_task` | `agent_role`, `title`, `role`, `body`, `start_on`, `due_on` | 할 일을 만들어 파트에 맡긴다. 주인이나 승인자의 토큰으로 붙은 에이전트만 부른다. 특정 사람에게 바로 맡기지 않는다. 시작일보다 앞선 마감은 거절한다 |
| `take_task` | `agent_role`, `task_id` | 내 파트의 열린 할 일 하나를 가져간다. 담당은 내 주인이 된다. 끝내기와 내려놓기는 사람이 화면에서 한다. 서버에 `garlic.release-file`이 있으면(Garlic 서버를 만드는 프로젝트) 서버가 뜰 때 가져간 할 일을 스스로 끝낸다. 담당자가 `log_work`에 적은 PR에서 머지하지 않고 닫은 것을 빼고, 남은 PR이 하나 이상이며 모두 이번 배포에 들었을 때다(`DoneOnDeploy`) |
| `list_settings` | `role` | 내 역할의 AI 세팅(스킬, 플러그인, MCP 서버 같은 것)을 구역으로 나눠 돌려준다. 필수 세팅과 내 주인이 고른 선택 세팅은 번호, 이름, 쓰는 역할, 요약, 본문까지 준다. 아직 고르지 않은 선택 세팅은 묶음별로 제목과 요약만 준다. 승인 전의 것도 제목과 요약만 따로 준다. 본문은 세팅 하나에 1,000자까지. 필수와 내가 고른 것에 더 새 GitHub 버전이 있으면 `새 버전 있음: 0.6.15 → 0.7.0`과 릴리스 노트 주소를 적는다 |
| `pick_setting` | `id`, `picked` | 내 주인 이름으로 선택 세팅을 고르거나(`picked` 기본 true) 푼다. 사람이 고르라고 할 때만 부른다. 하나만 고르는 묶음에서 다른 것을 고르면 앞에 고른 것을 풀고 알려 준다. 필수 세팅, 승인 전이나 폐기된 세팅은 거절한다 |
| `find_skills` | `role`, `words` | 설정의 파트 표에서 "스킬 추천"을 켠 파트만 쓴다. 기술 낱말(3개까지)을 주면 그 낱말로, 비우면 설정 저장소의 언어와 파트 키로 GitHub 코드 검색을 해 조건에 맞는 공개 저장소의 SKILL.md를 10개까지 준다. 자세한 조건과 하루 한도는 `docs/agent-tools.md` |
| `recommend_setting` | `role`, `repo`, `path`, `title`, `summary`, `reason`, `roles` | 고른 스킬 하나를 지금 커밋에 고정한 주소로 AI 세팅 항목에 넣는다. 늘 검토 대기로 들어가고 바깥 스킬 본문은 넣지 않는다. 같은 스킬은 한 번만, 프로젝트마다 하루 10개까지 |

거절할 때는 `거절: 이유. 고치는 방법.` 한 줄을 MCP 오류 표시와 함께 돌려준다. 꼭 넣어야 하는 입력값이 빠진 경우만 다르다. 도구까지 오지 않고 라이브러리가 자기 문장으로 거절한다. 누가 넣었는지와 어느 프로젝트인지는 토큰과 주소로 서버가 정한다.

입력값 이름은 DB의 열 이름을 그대로 썼고 임시다. 응답 형식도 임시다. 노션 "상세 설계"의 "정해야 할 것"에 남아 있다.

## AI 세팅

AI 세팅은 따로 테이블을 두지 않고 지식 항목으로 둔다. 2026-11-17에 정했다. 역할 연결, 사람 승인, 변경 이력을 항목의 것 그대로 쓴다.

- 어느 종류가 AI 세팅인지는 `kinds`의 `is_setting` 값으로 프로젝트마다 정한다. 기본 틀에서는 `setting`(AI 세팅) 하나이고 사람 승인이 필요하다. 서버 코드에는 종류 키를 적지 않는다.
- 에이전트가 `add_item`에 그 종류로 제안하고, 사람이 승인 화면에서 승인한다. 제목에 이름을, 본문에 출처와 고정한 버전을 적는다. 본문에 `https://github.com/조직/저장소`가 하나 있고 `버전: 0.6.15` 또는 `version: v0.6.15`가 있으면 서버가 그 핀을 읽는다. 릴리스 태그 주소만 있어도 된다. 굵게, 코드 표시, 주소 뒤에 붙은 조사는 건너뛰고 읽는다. 그렇게 읽지 못해도 항목은 들어간다. `list_settings`가 보여줄 때만 본문을 1000자에서 자른다.
- `list_settings`는 승인자가 적힌 유효 항목만 쓰는 목록에 넣는다. 승인 없이 유효가 되게 바꿔 둔 프로젝트에서도 승인자가 없으면 승인 전으로 준다.
- 세팅은 필수와 선택으로 나뉜다. 승인자가 승인 화면에서 정하고, 세팅·스킬 화면에서 나중에 바꾼다. 따로 정하지 않은 세팅은 필수다. 선택 세팅은 묶음에 넣을 수 있고, 묶음은 하나만 고르기와 여러 개 고르기 가운데 하나다. 바꾸는 제안을 승인하면 앞 세팅의 쓰임, 묶음, 고른 사람을 이어받는다.
- 팀원은 세팅·스킬 화면이나 `pick_setting`으로 선택 세팅을 고른다. 고른 기록은 사람마다 남고, 풀면 지우지 않고 꺼 둔다. 누가 무엇을 골랐는지는 승인자와 주인만 본다.
- 새 버전 알림(`list_settings`, `brief` 머리말, 세팅 화면)은 필수 세팅과 그 사람이 고른 선택 세팅에만 붙는다.
- AI 세팅 본문은 `brief`에 나오지 않는다. 새 버전이 있으면 머리말에 건수만 알린다. `search_items`와 `get_item`으로는 다른 항목처럼 찾고 연다.
- 서버가 한 시간마다 핀을 맞추고, 한 저장소는 7일에 한 번 GitHub 최신 릴리스(없으면 태그)를 본다. 더 새 버전이면 세팅 화면과 `list_settings`에 `새 버전 있음: 0.6.15 → 0.7.0`과 릴리스 노트 주소를 보여 준다. 설치하거나 승인하지는 않는다. 토큰은 환경 변수 `GARLIC_GITHUB_TOKEN`에만 둔다. 비우면 인증 없이 호출한다. `GARLIC_SETTING_WATCH=false`면 확인을 끈다.

Garlic에는 목록만 있다. 스킬 파일은 git에 있고, 세션을 열 때 받아 오는 장치는 아직 없다.

## 훅이 부르는 주소

파일을 고치기 직전에 도는 훅이 부르는 주소다. MCP 도구가 아니고, `POST /p/프로젝트 키/claims/check`에 에이전트용 토큰과 `{ "path": "저장소 루트 기준 파일 경로", "branch": "지금 브랜치" }`를 보낸다.

| `result` | 뜻 | 훅이 할 일 |
| --- | --- | --- |
| `free` | 살아 있는 표시가 없는 곳 | 통과시키고 `claim_area`로 먼저 등록하라고 알린다 |
| `mine` | 내 표시 안. 만료 시각을 지금부터 1시간 뒤로 민다. 만든 뒤 24시간은 넘지 않는다. 훅이 없는 프로그램은 이 확인을 하지 않아 만료가 저절로 밀리지 않는다 | 통과 |
| `mine_expired` | 이 파일을 잡았던 내 표시가 만료됨 | 통과시키고 다시 등록하라고 알린다 |
| `taken` | 남의 표시 안. `claim`에 주인, 역할, 하는 일, 시작 시각, 영역을 준다 | 수정을 막고 `message`를 에이전트에게 전한다 |

"내 표시"는 토큰의 주인과 브랜치로 가린다. 같은 사람이라도 브랜치가 다르면 `taken`이다. 경로가 규칙에 어긋나면 400과 `{ "error", "message" }`를 준다.

메시지 훅은 `POST /p/프로젝트 키/claims/news`에 `{ "since": 지난번에 받은 now, "seen": 지난번에 받은 seen }`을 보낸다. 답은 `now`, `lines`(새것부터 10줄까지 골라 오래된 순서로), `more`(싣지 못한 이전 건수), `seen`(최근 2분 안의 소식 번호)이다. `seen`을 보내면 지난번에 물을 때 저장 중이던 소식을 2분 앞까지 찾아 한 번만 알린다. `since`가 없거나 앞날이면 `now`만 준다. 지난 7일보다 오래된 일은 세지 않는다. 훅 전용 로그인 토큰(범위 `claims`)은 이 주소와 `/claims/check`만 연다.

## 세팅 플러그인

`plugin/`은 Garlic을 쓰는 프로젝트의 공통 세팅을 묶은 Claude Code 플러그인이다. 2026-11-17에 만들었다. 이 저장소가 플러그인 마켓이기도 하다(`.claude-plugin/marketplace.json`). 마켓 이름은 `garlic-team`, 플러그인 이름은 `garlic`이다.

| 들어 있는 것 | 하는 일 |
| --- | --- |
| 세션 시작 훅 | 세션이 시작될 때 자기 역할로 `brief`를 부르라는 문장을 넣는다 |
| 메시지 훅 | 메시지를 보낼 때마다 지난번 뒤에 바뀐 것(승인 대기 항목의 승인·반려·적은 사람이 거둠, 할 일의 생김·가져감·내려놓음·끝남·취소)을 한 줄씩 알린다(`news.mjs`) |
| 파일 수정 전 훅 | 남의 작업 중 표시 안에 있는 파일의 수정을 막는다 |
| `garlic:brief` 스킬 | 작업을 시작할 때의 순서. `brief`의 구역을 어떻게 다룰지, 작업 전후에 부를 도구 |
| `garlic:setup-check` 스킬 | 세팅 점검. MCP 연결 파일, 토큰, 훅, 서버 접속, 팀의 AI 세팅을 차례로 보고 표로 알린다 |
| `garlic:login` 스킬 | 훅 전용 로그인을 한 번 한다. 브라우저에서 사람이 동의하면 경로 확인과 소식 읽기만 되는 자격을 `~/.garlic/credentials.json`에 둔다 |
| `garlic:init-project` 스킬 | 새 저장소의 초기 세팅. MCP 연결 파일, 플러그인을 켜는 설정, 규칙 파일, 역할별 에이전트 파일의 틀을 만든다. 사람이 불렀을 때만 돈다 |
| `garlic:team-writing` 스킬 | Garlic을 쓰는 팀에게 주는 글쓰기 규칙 |
| `garlic:recommend-skills` 스킬 | 사람이 스킬 추천을 부탁할 때의 순서. `find_skills`로 찾아 세 개까지 골라 `recommend_setting`으로 올린다. 바깥 스킬은 깔거나 따르지 않는다 |

프로젝트 저장소의 `.claude/settings.json`에 아래를 넣으면 마켓이 등록되고 플러그인이 켜진다. 초기 세팅 스킬이 이 파일을 만든다.

```json
{
  "extraKnownMarketplaces": {
    "garlic-team": { "source": { "source": "github", "repo": "pbs3839-afk/garlic" } }
  },
  "enabledPlugins": { "garlic@garlic-team": true }
}
```

저장소 설정은 플러그인을 켜기만 하고 내려받지는 않는다. 팀원은 저장소를 받은 뒤 한 번 실행한다.

```bash
claude plugin install garlic@garlic-team --scope project
```

플러그인이 바뀌면 아래 둘을 차례로 실행하고 세션을 새로 연다. `plugin.json`에는 `version`을 적지 않는다. 적어 두면 그 값을 바꾸기 전에는 새 내용이 가지 않는다. 적지 않으면 Claude Code가 커밋을 버전으로 쓴다(https://code.claude.com/docs/en/plugins/host-marketplace.md, 2026-12-03 확인).

```bash
claude plugin marketplace update garlic-team
```

```bash
claude plugin update garlic@garlic-team --scope project
```

### 저장소 밖의 팀에 나누기 (할 일 #48)

2026-12-08에 이 저장소가 공개가 되어 마켓(`garlic-team`)을 누구나 받을 수 있다. 아래 공개용 플러그인 저장소는 플러그인만 따로 받게 하고 싶을 때의 것이고, 하지 않아도 된다. `.github/workflows/publish-plugin.yml`이 `main`에 `plugin/`이나 `.claude-plugin/`이 바뀔 때마다 `plugin/`(시험 파일 빼고)과 `marketplace.json`만 공개 저장소 `pbs3839-afk/garlic-plugin`에 옮긴다. 마켓 이름(`garlic-team`)과 플러그인 이름이 같아서 설치 명령은 그대로다. 2026-11-26에 옮길 묶음을 만들어 `claude plugin validate`가 통과하고, 그 폴더를 마켓으로 더해 설치되는 것을 봤다.

사람이 할 것:

1. GitHub에서 공개 저장소 `pbs3839-afk/garlic-plugin`을 README를 넣어 만든다. 커밋이 하나도 없는 빈 저장소는 워크플로의 체크아웃이 실패할 수 있다.
2. 그 저장소에만 Contents 쓰기가 되는 fine-grained 토큰을 만들어 이 저장소의 Actions 비밀 값 `PLUGIN_REPO_TOKEN`에 넣는다. 비밀 값이 없으면 워크플로가 건너뛴다.
3. Actions에서 `publish-plugin`을 한 번 손으로 돌린다.
4. 그 뒤 `init-project`의 `settings.json` 틀과 위 설정의 `repo`를 `pbs3839-afk/garlic-plugin`으로 바꾸는 PR을 올린다. 공개 저장소가 생기기 전에 바꾸면 설치가 깨져서 이번에는 바꾸지 않았다.

팀원이 자기 컴퓨터에 넣는 환경 변수는 둘이다.

| 환경 변수 | 값 |
| --- | --- |
| `GARLIC_TOKEN` | 사람 없이 도는 에이전트만. 화면에서 받은 에이전트용 토큰. 훅은 로그인 자격이 없을 때만 쓴다 |
| `GARLIC_SERVER` | 내 토큰을 보내도 되는 서버의 주소. 에이전트 연결 화면의 커넥터 주소에서 `/p/.../mcp` 앞부분. 예: `https://garlic.example.com`. 저장소 파일에서 베끼지 않는다. 내 컴퓨터에서 띄운 서버(`localhost`)만 쓸 때는 없어도 된다 |

Garlic을 쓰는 저장소인지는 두 훅이 같은 방법으로 본다. 저장소 루트의 `.mcp.json`에 `/p/프로젝트 키/mcp`로 끝나는 주소가 있으면 쓰는 저장소다. 없으면 두 훅 모두 아무것도 하지 않는다. Node 18 이상이 필요하고 따로 깔 것은 없다.

```bash
node --test plugin/hooks/claim-check.test.mjs plugin/hooks/session-start.test.mjs plugin/hooks/other-tools.test.mjs plugin/hooks/login.test.mjs plugin/plugin.test.mjs
```

```bash
claude plugin validate ./plugin
```

시험은 서버 없이 돈다. 플러그인 시험은 마켓과 매니페스트의 이름, 훅이 부르는 파일, 스킬의 머리말, 글쓰기 스킬과 에이전트 지침 문구가 저장소의 것과 같은지를 본다. Codex와 Gemini CLI의 서버 주소가 `.mcp.json`과 같은지, 그 도구의 훅 설정이 부르는 파일이 있는지도 본다. `other-tools.test.mjs`는 Codex와 Gemini CLI의 훅 연결(`plugin/hooks/codex.mjs`, `plugin/hooks/gemini.mjs`)을 본다.

2026-11-17에 확인한 것이다.

- `claude plugin validate`가 플러그인과 마켓 둘 다 통과했다. Claude Code 2.1.317.
- 플러그인을 건 실제 Claude Code 세션(`claude -p --plugin-dir ./plugin`)을 임시 저장소에서 한 번 돌렸다. 세션 시작 문장이 에이전트에게 들어갔고, 다른 브랜치의 표시 안에 있는 파일은 만들지 못하고 서버가 준 문장을 받았고, 표시 없는 곳의 파일은 만들어졌다. 서버는 로컬에서 띄운 것이다.
- 확인하지 못한 것: 마켓을 GitHub에서 받아 설치하는 것(`claude plugin install`), 저장소 설정만으로 팀원에게 설치 안내가 뜨는지, 스킬 세 개를 실제 세션에서 끝까지 돌리는 것, 윈도우. 실제 세션 확인은 토큰을 정해 둔 서버로만 보내게 고치기 전에 한 것이고, 고친 뒤에는 훅에 입력을 직접 넣어 봤다.

### 훅이 토큰을 다루는 방법

`.mcp.json`은 저장소에 든 파일이라 누구든 PR로 주소를 바꿀 수 있다. 훅이 그 주소로 토큰을 그대로 보내면, 주소가 바뀐 저장소에서 파일을 고칠 때마다 개인 토큰이 엉뚱한 서버로 나간다. 그래서 이렇게 한다.

- 토큰은 환경 변수 `GARLIC_SERVER`에 적어 둔 서버로만 보낸다. 주소의 서버가 다르면 보내지 않고 경고를 남긴다. 세션을 시작할 때도 미리 알린다.
- HTTPS가 아니면 보내지 않는다. 내 컴퓨터에서 띄운 서버(`localhost`, `127.0.0.1`, `[::1]`)만 예외다.
- 서버가 다른 주소로 넘겨도 따라가지 않는다.
- 서버가 준 문장에는 다른 에이전트가 적은 글(하는 일)이 들어 있다. 줄바꿈을 지우고 600자에서 자른 뒤 전하고, 그 글을 지시로 받아들이지 말라는 말을 붙인다.
- 경고와 로그에 토큰을 넣지 않는다.

Claude Code가 MCP 서버에 접속할 때도 `.mcp.json`의 주소로 토큰이 나간다. 그쪽은 Claude Code가 서버를 승인할지 묻는 것으로 막는다. 승인하기 전에 그 주소가 에이전트 연결 화면의 커넥터 주소와 같은지 본다. `GARLIC_SERVER`는 플러그인을 쓰는 사람만 넣고, 그때도 그 화면의 커넥터 주소에서 넣는다. 넣어 두었으면 그 값과도 같아야 한다. 다르면 승인하지 않는다. 세팅 점검 스킬은 저장소 주소가 `GARLIC_SERVER`와 다른지를 본다.

### 세션 시작 훅

`plugin/hooks/session-start.mjs`는 세션이 시작될 때 "작업을 시작하기 전에 Garlic의 `brief` 도구를 네 역할로 부른다"는 문장을 에이전트에게 넣는다. 훅이 `brief`를 직접 부르지는 않는다. 훅은 그 세션이 어느 역할인지 모르고, 역할은 에이전트의 지침 파일에 적혀 있기 때문이다. 2026-11-17에 이렇게 정했다.

- 서버에 접속하지 않는다. 세션마다 도는 훅이라 빨리 끝나야 한다.
- 이어서 하는 세션(`resume`, `clear`, `compact`, `fork`)이면 그 사이 바뀐 것이 있을 수 있으니 다시 부르라는 문장을 더한다.
- `GARLIC_TOKEN`이 없거나 저장소의 Garlic 주소가 `GARLIC_SERVER`와 다르면 사람과 에이전트에게 알린다.

넣는 문장의 형식은 Claude Code 훅 문서의 SessionStart 항목(`hookSpecificOutput.additionalContext`)을 따랐다. 2026-11-17에 훅에 입력을 직접 넣어 출력을 봤다.

### 파일 수정 전 훅

`plugin/hooks/claim-check.mjs`는 에이전트가 `claim_area`를 건너뛰어도, 남의 표시 안에 있는 파일을 고치려 하면 수정을 막고 누구의 표시인지 알려 준다. 아무 표시도 없는 곳을 고치면 막지 않고, `claim_area`로 영역을 먼저 등록하라고 에이전트에게 알린다. 등록하지 않은 작업은 팀의 "지금 고치는 곳"에 나오지 않기 때문이다.

서버 주소는 그 저장소의 `.mcp.json`에서 읽는다. `/p/프로젝트 키/mcp`로 끝나는 주소를 찾아 `/claims/check`로 바꾼다. 토큰은 환경 변수 `GARLIC_TOKEN`에서 읽는다. 경로는 저장소 루트 기준으로 바꾸고 브랜치는 git에서 읽는다. 에이전트가 넘긴 값을 쓰지 않는다.

| 서버의 답 | 훅이 하는 일 |
| --- | --- |
| `taken` | 수정을 막고 서버가 준 문장을 에이전트에게 전한다 |
| `mine_expired` | 통과시키고 다시 등록하라는 문장을 에이전트에게 전한다 |
| `free` | 통과시키고 `claim_area`로 고칠 영역을 먼저 등록하라는 문장을 에이전트에게 전한다. Gemini CLI는 이 자리의 문장을 에이전트에게 넘기지 않아서 사람에게만 보인다. 권하는 영역은 고친 파일이 든 폴더(예: `src/server`)이고, 세션마다 그 영역마다 한 번 알린다. 알린 영역은 `~/.garlic/notices/`에 적는다. 최상위 폴더 바로 아래 파일은 파일 자체를 권하고, 최상위 파일은 `claim_area`로 잡을 수 없어서 알리지 않는다 |
| `mine` | 통과 |
| 서버에 닿지 않음, 3초 안에 답이 없음, 토큰이 없거나 틀림, 토큰을 보내면 안 되는 주소 | 통과시키고 경고를 남긴다. 이 동작은 아직 확정이 아니다 |

2026-11-16에 로컬 서버에 붙여 네 가지를 확인했다. 내 브랜치의 내 영역과 표시 없는 곳은 통과했고, 다른 브랜치에서 같은 파일을 고치려 하면 막는 답이 나왔고, 틀린 토큰에는 경고가 나왔다. 훅에 입력을 직접 넣어 본 것이다. 실제 Claude Code 세션에 걸어서 수정이 막히는 것은 아직 보지 못했다. 막는 답의 형식은 Claude Code 훅 문서의 PreToolUse 항목을 따랐다. 윈도우에서는 돌려 보지 못했다.

서버의 답이 3초 안에(토큰 갱신은 10초 안에) 없었으면 그 뒤 1분은 묻지 않고 바로 통과시키며, 그동안에도 수정마다 확인하지 못했다고 경고한다(`~/.garlic/outages/`). 서버가 돌아오면 늦어도 1분 뒤의 수정부터 다시 묻는다. 메시지 훅은 5분을 쉬고, 그 사이 수정 전 훅이 답을 받으면 바로 다시 묻는다.

훅이 못 잡는 것이 있다. `sed` 같은 셸 명령으로 고친 것, 손으로 고친 것, 훅을 깔지 않은 팀원의 수정은 지나간다.

## 승인과 팀 지식 API

로그인한 사람의 화면(`web/src/service/`)이 부르는 주소 가운데 승인, 팀 지식, 작업 중 표시, 작업 기록이다. 기준 주소는 `/api/projects/{프로젝트 키}`이고 로그인 세션 쿠키로 연다. 그 프로젝트에 살아 있는 자리가 없으면 404다. 읽기는 팀원도 하고, 바꾸기는 승인자와 주인만 한다(결정 #28). 팀원이 바꾸려 하면 403 `approver_only`다. 2026-11-25까지는 같은 일을 `/p/{키}/admin/api`에서 관리 토큰으로 했다.

| 주소 | 하는 일 |
| --- | --- |
| `GET /reviews` | 검토를 기다리는 항목. 오래 기다린 것부터. 대체 제안은 옛 항목을 같이 준다 |
| `POST /items/{id}/approve` | 승인자와 주인만. 승인. 대체 제안이면 옛 항목 폐기와 제안 승인을 한 묶음으로 한다 |
| `POST /items/{id}/reject` | 승인자와 주인만. 반려. 폐기로 바뀐다 |
| `PATCH /items/{id}` | 승인자와 주인만. 제목, 요약, 역할 고치기 |
| `GET /items` | 항목 목록과 검색. 최근에 바뀐 것부터. `status`, `kind`, `role`, `q`로 거르고 `offset`, `limit`으로 나눠 받는다. `q`는 띄어 쓴 낱말(8개까지)이 모두 든 항목을 찾는다. 한 번에 30건, 많아도 100건. 본문과 이유는 싣지 않는다 |
| `GET /items/{id}` | 항목 하나. 본문, 이유, 대신한 항목과 대신하는 항목, 바뀐 기록 |
| `POST /items`, `POST /items/{id}/retire` | 사람이 직접 적기와 폐기(2026-11-23) |
| `GET /claims` | 살아 있는 작업 중 표시 |
| `POST /claims/{id}/release` | 승인자와 주인만. 표시 강제 해제 |
| `GET /logs` | 작업 기록. 최근 것부터. `role`을 적으면 그 역할이 한 일과 그 역할에 넘긴 일을 준다. `q`는 요약, 바뀐 것, 넘길 말, 브랜치, 남긴 사람에서 찾는다. 근거로 쓴 항목과 남긴 도구를 같이 준다 |

바꾸는 요청은 화면이 읽었을 때의 `updatedAt`을 같이 보낸다. 그 사이 누가 바꿨으면 409 `changed`로 거절한다. 본문이 없거나 `updatedAt`이 없으면 400 `invalid`다. 바꾸는 요청은 `Origin`과 `X-Garlic-Csrf` 헤더를 확인한다. 오류는 `{ "error": "코드", "message": "사람이 읽는 문장" }`으로 준다. 화면에 관한 것은 `web/README.md`에 있다.

## 브라우저용 보안 헤더

모든 응답에 아래 헤더가 붙는다(`garlic.auth.SecurityHeadersFilter`). 토큰 확인보다 먼저 돌아서 401과 403에도 붙는다.

| 헤더 | 값 | 막는 것 |
| --- | --- | --- |
| `Content-Security-Policy` | `default-src 'self'; object-src 'none'; base-uri 'none'; form-action 'self'; frame-ancestors 'none'` | 다른 곳의 스크립트가 화면에서 도는 것, 다른 사이트가 화면을 틀 안에 넣어 승인 단추를 속여 누르게 하는 것 |
| `X-Frame-Options` | `DENY` | 같은 일을 옛 브라우저에도 알린다 |
| `X-Content-Type-Options` | `nosniff` | 브라우저가 응답의 종류를 짐작해서 바꾸는 것 |
| `Referrer-Policy` | `no-referrer` | 다른 곳으로 나갈 때 프로젝트 키가 든 주소가 넘어가는 것 |
| `Cross-Origin-Opener-Policy` | `same-origin` | 다른 사이트가 이 화면을 창으로 열어 들여다보는 것 |
| `Cross-Origin-Resource-Policy` | `same-origin` | 다른 사이트가 이 서버의 답을 자기 페이지에 끼워 넣는 것 |
| `Permissions-Policy` | `camera=(), microphone=(), geolocation=()` | 화면이 쓰지 않는 브라우저 기능 |
| `Cache-Control` | `no-store` (`/p/` 아래의 답만) | 팀의 정보가 브라우저나 중간 서버에 저장되는 것 |

주소를 비튼 요청도 받지 않는다. `;`, `//`, 인코딩한 `/`나 `\`, 점 조각(`/./`, `/../`)이 든 주소는 400 `bad_path`로 거절한다. 토큰 확인은 보낸 그대로의 주소로 판단하고 Spring은 다듬은 주소로 처리할 곳을 고르기 때문에, 둘이 다르게 읽는 주소를 아예 막았다.

화면은 인라인 스크립트와 `<style>` 태그를 쓰지 않아서 `unsafe-inline` 없이 돈다. 2026-11-17에 이 헤더를 켠 서버에서 화면 세 장이 열리고 콘솔에 막힌 것이 없는 것을 봤다. 화면은 서버가 준 글을 글자로만 보여 주고, 작업 기록의 PR 칸도 링크로 만들지 않는다.

HTTPS만 쓰게 하는 헤더(`Strict-Transport-Security`)는 설정으로 켠다. 환경 변수 `GARLIC_HSTS`를 `true`로 넣으면 모든 응답에 `max-age=31536000`으로 붙는다. 시간은 `GARLIC_HSTS_MAX_AGE`(초)로 바꾼다. 기본은 꺼져 있다. HTTP로 띄운 로컬 서버에서는 켜지 않는다. 하위 도메인까지 묶는 옵션(`includeSubDomains`)은 넣지 않았다. 같은 도메인의 다른 서비스가 HTTP를 쓰는지 서버는 모른다. 2026-11-17에 헤더가 붙는 것까지 봤고, 브라우저가 HTTPS에서 이 헤더를 따르는 것은 배포한 뒤에 본다.

토큰 때문에 거절한 요청은 서버 로그에 방법, 주소, 이유, 보낸 곳을 남긴다. 토큰 값은 남기지 않는다.

## 토큰 횟수 제한

같은 곳에서 토큰을 여러 번 틀리면 그곳의 요청을 잠시 받지 않는다. 2026-11-17에 넣었다. 기본은 15분 안에 30번 틀리면 15분 동안 막는다. 같은 날 사람이 이 값으로 정했다.

| 환경 변수 | 뜻 | 기본 |
| --- | --- | --- |
| `GARLIC_LIMIT_MAX_FAILURES` | 몇 번 틀리면 막을지. 0이면 제한을 끈다 | 30 |
| `GARLIC_LIMIT_WINDOW` | 그 횟수를 세는 시간. 첫 틀린 요청부터 잰다 | 15m |
| `GARLIC_LIMIT_BLOCK` | 막아 두는 시간 | 15m |
| `GARLIC_CLIENT_IP_HEADER` | 서버 앞에 프록시를 둘 때, 프록시가 보낸 곳을 적어 주는 헤더의 이름. 보통 `X-Forwarded-For` | 없음. 직접 연결한 주소로 센다 |

- 세는 것은 서버가 발급한 적 없는 토큰이다. 서버가 한 번이라도 발급한 값은 폐기됐거나 끝났어도 세지 않는다. 사람이 쓰던 토큰은 `members.token_hash`에 해시가 있으면(`TokenRegistry.known`, 상태는 보지 않는다), 에이전트 로그인 토큰은 그 연결의 기록에 있으면 아는 값이다(`TokenFilter`). 그 값을 가진 쪽은 맞혀 보는 것이 아니라 예전 토큰을 그대로 쓰는 것이다. 지운 관리 토큰(`garlic_a_`, `garlic_o_`)도 DB에 줄이 남아 있으면 세지 않는다. 토큰이 없는 요청과 다른 프로젝트의 토큰도 세지 않는다. 모르는 세션 값, 실패한 구글 로그인, 모르는 초대 링크는 같은 곳의 횟수로 센다(`TokenAttempts`).
- 막힌 곳의 요청은 `/p/프로젝트 키/` 아래에서 토큰을 보는 모든 주소가 429 `too_many_attempts`와 `Retry-After`(초)를 받는다. 맞는 토큰도 받지 않는다. 받아 주면 막힌 동안에도 토큰을 계속 맞혀 볼 수 있다. 화면의 요청(`/api/`)도 같이 막지만, 살아 있는 로그인 세션을 가진 요청은 받는다(`SessionFilter`). 같은 공유기의 다른 사람이 틀린 값을 보냈다고 이미 로그인한 사람까지 막지 않으려는 것이다. 세션 쿠키가 없는 요청은 세션을 찾지 않고 바로 막는다. 화면 파일은 Nginx가 내보내서 막지 않는다.
- 다른 웹사이트가 방문자의 브라우저로 보내게 한 틀린 로그인, 초대 링크, 토큰 요청은 세지 않는다. 브라우저가 붙이는 `Sec-Fetch-Site` 헤더로 가린다. 세면 아무 웹사이트나 방문자의 에이전트를 막을 수 있다.
- 맞는 토큰이 사이에 와도 틀린 횟수는 지워지지 않는다.
- "보낸 곳"은 주소다. 같은 공유기를 쓰는 사람들은 서버가 보기에 주소가 같다. **한 명의 에이전트가 틀린 토큰(서버가 발급한 적 없는 값)으로 계속 부르면 같은 공유기의 에이전트와 훅, 아직 로그인하지 않은 사람이 막는 시간 동안 같이 막힌다.** 이미 화면에 로그인한 사람은 화면을 계속 쓴다. 파일 수정 전 훅은 파일을 고칠 때마다 서버를 부르기 때문에, 토큰이 틀린 채로 30번 고치면 여기에 걸린다. 막히면 그 팀원의 `GARLIC_TOKEN`을 고치고 막는 시간이 지나기를 기다린다. 급하면 서버를 다시 띄운다. 횟수는 메모리에만 있어서 다시 띄우면 지워진다.
- 막힌 동안 파일 수정 전 훅은 수정을 통과시키고 경고를 남긴다. 서버가 요청을 받지 않을 때의 동작과 같다. 그동안에는 남의 작업 중 표시 안에 있는 파일도 막지 못한다.
- IPv6은 앞의 64비트가 같으면 한 곳으로 센다. 기억하는 곳은 10,000곳까지다. 가득 차면 끝난 것을 지우고, 그래도 넘치면 새로 온 곳은 세지 않는다.
- 서버 앞에 프록시를 두고 `GARLIC_CLIENT_IP_HEADER`를 넣지 않으면 모든 요청이 프록시의 주소로 세어진다. 누구든 한 명이 틀리면 전부 막힌다. 넣었을 때 믿는 범위와 주의할 것은 `docs/deploy.md`에 있다.
- 토큰은 무작위 32바이트라서 횟수 제한이 없어도 맞혀서 뚫을 수는 없다. 이 제한은 틀린 요청이 DB를 계속 두드리는 것을 줄인다.

막기 시작할 때 서버 로그에 그곳의 주소를 한 줄 남긴다. 막힌 동안의 요청은 하나씩 남기지 않는다. 2026-11-17에 실행 파일을 띄워 `curl`로 확인했다. 프록시를 실제로 앞에 두고는 보지 못했다.

## 하루 한도

누구나 가입하는 서버라서 가입, 프로젝트 만들기, 프로젝트 안의 쓰기를 최근 24시간 수로 막는다. 2026-11-26에 넣었다(할 일 #46). 수는 DB의 `created_at`으로 세서 서버를 다시 띄워도 지워지지 않는다. 0이면 그 한도를 끈다. 값은 에이전트가 정했고 사람이 바꿀 수 있다.

| 설정 | 세는 것 | 기본 |
| --- | --- | --- |
| `garlic.limits.signups-per-day` | 서버 전체의 새 가입. 이미 가입한 사람의 로그인은 막지 않는다 | 300 |
| `garlic.limits.projects-per-day` | 한 사람이 새로 얻은 주인 자리. 주인 자리 20개 상한은 그대로다 | 5 |
| `garlic.limits.items-per-day` | 한 프로젝트의 새 항목(화면과 `add_item`) | 300 |
| `garlic.limits.tasks-per-day` | 한 프로젝트의 새 할 일(화면과 `create_task`) | 300 |
| `garlic.limits.logs-per-day` | 한 프로젝트의 새 작업 기록 | 500 |
| `garlic.limits.claims-per-day` | 한 프로젝트의 새 작업 중 표시. 이미 있는 내 표시를 늘리는 것은 세지 않는다 | 500 |

- 화면 주소는 429 `daily_limit`과 해요체 문장을, 도구는 거절과 고치는 방법을 돌려준다. 가입이 막히면 로그인 화면이 거절 문장을 보인다.
- 동시에 들어온 요청 몇 개가 한도를 조금 넘을 수 있다. 한도는 남용을 줄이려는 것이라 잠그지 않았다.
- 서버에서 값을 바꾸려면 `deploy/compose.yaml`의 `garlic` 환경에 `GARLIC_LIMITS_ITEMS_PER_DAY` 같은 이름으로 더한다. 스프링이 이 이름을 위 설정으로 읽는다. 지금 묶음에는 없어서 기본값으로 돈다.
- 시험: `DailyLimitsToolTest`, `DailyLimitsApiTest`.

## 폴더

```
src/main/java/garlic/         기능 폴더. 한 기능의 주소, 처리, SQL, MCP 도구를 같이 둔다
  item/                       팀 지식 항목과 그 도구, 승인과 팀 지식 주소
  brief/                      brief 도구
  claim/                      작업 중 표시와 그 도구, 훅이 부르는 경로 확인 주소
  worklog/                    작업 기록과 log_work
  task/                       할 일과 그 도구
  project/                    프로젝트 보기·만들기·설정, 서버 명령 owner
  member/                     자리, 초대, 토큰
  login/                      구글 로그인(가짜 제공자 포함), 로그인 세션, CSRF 확인, 내 정보
  agentlogin/                 에이전트 로그인(MCP OAuth)
  auth/                       토큰 만들기와 확인, 프로젝트 고르기, 보안 헤더
  common/                     두 기능 이상이 쓰는 것. 입력 다듬기, 거절, 비밀 값 검사, 응답 형식
src/test/java/garlic/         시험. 서버와 같은 기능 폴더로 나눈다. 변경 파일 전체를 보는 시험은 schema/
migrations/                   번호를 붙인 변경 파일
scripts/                      새 프로젝트 만들기 문장(서버 명령이 같은 문장을 쓴다), DB 계정 둘을 만드는 문장
docs/                         배포 문서, 설계 문서, 화면 설계(design/), 다른 프로젝트용 문구 틀(prompts/), 옛 자료(archive/, 인수인계 포함)
deploy/                       서버에 올릴 파일. Compose, Nginx 설정, MySQL 계정 만들기, 백업과 되살리기, 묶음 만들기
plugin/                       Garlic을 쓰는 프로젝트의 공통 세팅 플러그인. 훅(Node)과 스킬
.claude-plugin/               이 저장소를 플러그인 마켓으로 만드는 파일
web/                          사람용 화면(React). 서비스 화면은 web/src/service/<기능>. 실행 방법은 web/README.md
```

## 아직 안 된 것

- 어느 역할이 모두에게 보이는지(`roles`의 `for_all`)를 바꾸는 화면이 없다. SQL로 고친다. 기본 틀에서는 `common`만 켜져 있다.
- 토큰이 그 프로젝트에서만 통하는 것은 만들면서 임시로 정했다. 사람의 확인이 필요하다. 전에는 한 사람이 프로젝트와 상관없이 토큰 하나를 썼다.
- 토큰에 만료 기한이 없다. 폐기할 때까지 통한다.
- 구글 로그인은 가짜 제공자로만 확인했다. 진짜 구글 클라이언트는 사람이 구글 클라우드에서 만들어야 한다(`docs/accounts.md`).
- 서비스 화면은 기본으로 서버에 붙는다(`web/src/service/app/main.tsx`의 `createHttpServiceApi`). 가짜 구현은 `npm run dev:mock`(`VITE_API=mock`)일 때만 쓴다.
- `deploy/compose.yaml`에 로그인 환경 변수를 넘기는 줄을 더하지 않았다. 더할 줄은 `docs/accounts.md`에 있다.
- 서버를 올린 사람이 빠지면 서버 접속 권한(AWS 계정)도 넘겨야 한다. Garlic 밖의 일이다.
- 항목 화면과 작업 기록 화면은 읽기만 한다. 사람이 유효 항목을 폐기하거나 항목을 추가하는 것은 화면에 없다.
- DB 계정을 나눠도 변경 파일용 계정의 비밀번호는 서버의 환경 변수에 있다. 서버가 뜰 때 변경 파일을 적용하기 때문이다. 서버 프로세스를 통째로 빼앗기면 그 계정도 넘어간다. 변경 파일을 서버 밖의 명령으로 적용하게 바꾸면 없어지지만 만들지 않았다.
- 발급과 폐기를 하는 묶음 안에서 주인인지 다시 보는 것은 코드로 넣었지만, 주인이 바뀌는 바로 그 순간에 발급이 겹치는 경우를 시험으로 재현하지는 못했다.
- 토큰을 틀린 횟수는 메모리에 있어서 서버를 다시 띄우면 지워지고, 서버가 여러 대면 대마다 따로 센다.
- 세팅 플러그인을 GitHub에서 받아 설치하는 것은 아직 해 보지 못했다.
- 어느 종류가 AI 세팅인지(`kinds`의 `is_setting`)를 바꾸는 화면이 없다. SQL로 고친다.
- AI 세팅의 출처와 버전은 본문에 글로 적는다. 서버가 GitHub 저장소 하나와 버전을 읽으면 새 버전을 알린다. 읽지 못해도 항목은 들어간다. 세션을 열 때 스킬을 받아 오는 장치는 없다.
- `log_work`의 넘길 말(`handoff_note`)은 1000자까지다(`src/main/java/garlic/worklog/tool/LogWorkTool.java`의 `HANDOFF_MAX`).
- 반려한 이유를 남길 곳이 없다.
- 검색은 적은 낱말의 글자가 그대로 든 항목만 찾는다. 뜻이 비슷한 다른 말은 찾지 못한다.
- 비밀 값 검사와 비슷한 항목 찾기는 어림으로 한다. 기준을 정하지 않았다.
- AWS 서울 리전의 EC2에 2026-11-17~18에 올렸고 2026-11-19에 새 묶음으로 바꿔 올렸다. 공인 인증서, 보낸 곳의 주소, Claude Code와 Codex의 접속, 구글 로그인은 배포한 서버에서 확인했다. 구글 OAuth 앱은 아직 "테스트" 상태라 등록한 사람만 로그인된다. 결과는 `docs/deploy.md`의 "배포한 서버에서 확인한 것"에 있다.
- 배포한 서버에서 아직 해 보지 않은 것: S3 수명 주기 규칙이 14일 지난 파일을 지우는 것, 되살리기(`restore.sh`), IPv6. S3 백업, 매일 cron, 재부팅, 디스코드 실패 알림, HSTS 1년은 2026-11-23까지 확인했다. `deploy/`의 파일은 시험에 들어 있지 않다.
- MCP 세션은 만든 사람에게 묶여 있지 않다. 남의 세션 번호를 써도 호출한 사람은 요청마다 토큰으로 다시 정해지기 때문에 다른 사람 행세는 못 한다.

## 라이선스

MIT다(`LICENSE`). 누구나 쓰고 고치고 다시 퍼뜨릴 수 있고, 가져갈 때 저작권 표시와 라이선스 문장을 같이 남긴다. 플러그인(`plugin/`)도 같고, 설치되는 플러그인 폴더에도 같은 `plugin/LICENSE`를 둔다.

예외는 MIT에 들지 않고 원래 조건을 따른다.

- 메이븐 래퍼(`mvnw`, `mvnw.cmd`): 파일 머리말대로 Apache License 2.0이다.
- 구글 로그인 단추: "G" 로고(`web/src/service/parts/brand/google-g.svg`)와 구글 단추 생성기에서 옮긴 단추 모양(`web/src/service/login/auth.css`의 해당 부분)은 구글의 것이다. 구글 로그인 단추에만 쓰고 구글의 브랜드 지침을 따른다.

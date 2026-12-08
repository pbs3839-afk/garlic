# 계정과 구글 로그인

사람이 프로젝트마다 받은 토큰 대신 구글 계정으로 들어오게 바꾼 것을 검수하는 사람이 처음 여는 문서다. 2026-11-18에 설계하고 같은 날 만들었다(브랜치 `feat/accounts-login`). 무엇을 왜 바꿨는지, 어디를 읽으면 되는지, 무엇을 막는지와 그 시험이 어디 있는지, 확인하지 못한 것과 알려진 문제를 적었다.

## 왜 바꾸나

배포한 화면을 써 본 사람이 2026-11-18에 이렇게 말했다. 사람도 토큰으로만 로그인해서 불편하다. 개인은 구글 계정으로 로그인하고, 회사 계정 연동은 지금 시험할 수 없으니 보류한다. 로그인한 뒤 프로젝트를 고르거나 만드는 쪽이 필요하다.

그대로 두는 것: 에이전트용 토큰(`garlic_m_`), MCP 주소(`/p/{키}/mcp`), 훅이 부르는 주소(`/p/{키}/claims/check`). 기존 시험 362건은 그대로 통과한다. 그 가운데 3건은 테이블, 트리거, 변경 파일의 수를 세는 숫자만 고쳤다(`ServerDatabaseTest` 1건, `ServerAccountTest` 2건).

| 전 | 뒤 |
| --- | --- |
| 사람이 프로젝트마다 사람용 토큰(`garlic_o_`, `garlic_a_`)을 붙여 넣는다 | 구글 로그인 한 번으로 내 프로젝트를 모두 연다 |
| 프로젝트와 주인은 서버 명령(`owner`)으로만 만든다 | 로그인한 사람이 화면에서 만든다(2026-11-26부터 누구나). 서버 명령은 옛 프로젝트를 옮길 때와 주인을 잃었을 때 쓴다 |
| 에이전트용 토큰은 주인이 이름을 적어 발급한다 | 프로젝트에 들어온 사람이 자기 것을 컴퓨터마다 하나씩(5개까지) 발급한다 |
| 승인자는 주인이 토큰을 발급해 준다 | 주인이 메일로 초대 링크를 만들어 건넨다. 그 메일의 구글 계정으로 로그인해 수락하면 자리가 생긴다 |
| 주인은 서버 명령으로만 바꾼다 | 주인이 화면에서 넘긴다. 서버 명령으로도 바꾼다 |

## 검수하는 순서

| 순서 | 파일 | 보는 것 |
| --- | --- | --- |
| 1 | `migrations/0006`~`0013` | 테이블과 DB가 막는 규칙. 파일 하나에 한 가지 바꿈이고, 제약과 트리거마다 왜 있는지 주석이 있다 |
| 2 | `src/main/java/garlic/login/service/IdTokens.java` | 구글이 준 id_token을 확인하는 곳. 로그인의 안전이 여기에 달려 있다 |
| 3 | `login/controller/LoginController.java`, `login/service/PendingLogins.java`, `Pkce.java`, `GoogleProvider.java` | 로그인 순서(아래 "로그인 순서") |
| 4 | `login/service/SessionService.java`, `login/config/SessionFilter.java`, `auth/TokenFilter.java` | 세션 쿠키, CSRF, 주소마다 어느 방식으로 지키는지 |
| 5 | `login/service/AccountService.java`, `member/service/InviteService.java` | 누구에게 계정을 만드나, 초대를 수락하면 무엇이 바뀌나 |
| 6 | `login/controller/MeController.java`, `project/controller/NewProjectController.java`, `project/controller/ProjectController.java`, `member/controller/MemberController.java`, `member/controller/AgentTokenController.java`, `member/controller/InviteController.java`, `member/controller/InviteLinkController.java` | 화면이 부르는 주소. 2026-11-20 전에는 `account/AccountApi.java`와 `ProjectApi.java` 둘에 있었다(할 일 #28) |
| 7 | `project/service/OwnerCommand.java`(`--email`) | 서버 컴퓨터에서 주인 자리 초대를 만드는 명령. game을 옮길 때 썼다 |
| 8 | `login/service/FakeProvider.java`, `login/controller/FakeLoginController.java`, `login/config/LoginSettings.java` | 시험과 로컬용 가짜 로그인과, 그것이 배포에서 켜지지 않게 하는 확인 |
| 9 | `src/test/java/garlic/login/`(`repository/AccountRulesTest.java` 포함), `project/controller/AccountControllerTest.java`, `project/service/OwnerMigrationTest.java` | 아래 "막는 것과 그 시험"의 표와 같이 본다 |

## 사람이 정한 것

| 날짜 | 정한 것 |
| --- | --- |
| 2026-11-18 | 사람은 구글 계정으로 로그인한다(개인). 회사 계정 로그인은 보류한다. 로그인한 뒤 프로젝트를 고르거나 만든다. 에이전트용 토큰은 그대로 둔다 |
| 2026-11-18 | 허락한 메일(`GARLIC_CREATOR_EMAILS`)과 열린 초대를 받은 메일만 처음 계정이 생긴다. 프로젝트는 허락한 메일만 만든다. 2026-11-26에 아래 줄로 바뀌었다 |
| 2026-11-26 | 구글 계정으로 로그인하면 누구나 계정이 생기고 프로젝트를 만든다. 공개 베타는 서버 하나에 여러 팀을 받고 무료다(결정 항목 #33) |
| 2026-11-18 | 세션은 HttpOnly, Secure, SameSite 쿠키에 두고 CSRF 대책을 둔다. DB에는 해시만 둔다 |
| 2026-11-18 | 사람용 토큰은 game을 로그인으로 옮기고 확인한 뒤 없앤다. 옮기는 방법은 `owner --email` |
| 2026-11-25 | 서버가 사람용 토큰을 받지 않는다. 옛 승인 주소(`/p/{키}/admin/api`)와 관리 토큰을 만들고 폐기하던 길을 지웠다(할 일 #42). 같은 일은 `/api/projects/{키}` 아래에서 로그인 세션으로 한다 |
| 2026-11-18 | 자리는 주인 하나, 승인자, 팀원이다. 주인은 화면에서도 넘긴다 |
| 2026-11-18 | 초대는 한 번만 쓰는 링크이고, 초대한 메일과 같은 메일로 로그인해야 수락된다 |
| 2026-11-18 | 로그인한 사람의 에이전트용 토큰은 컴퓨터마다 하나씩 5개까지, 이름표를 붙인다 |

에이전트가 정한 값(사람이 바꿀 수 있다): 세션 7일, 초대 7일, 초대 쿠키 하루, 한 사람이 주인인 프로젝트 20개, 한 프로젝트의 열린 초대 50개, 한 곳에서 시작해 둔 로그인 20개, 시작한 로그인 10분.

## 들어오는 길 두 가지

| | 토큰(있던 것) | 로그인 세션(새것) |
| --- | --- | --- |
| 누가 | 에이전트(에이전트용 토큰과 에이전트 로그인 토큰) | 구글로 로그인한 사람 |
| 보내는 것 | `Authorization: Bearer garlic_...` | `__Host-garlic_session` 쿠키. 바꾸는 요청은 `Origin`과 `X-Garlic-Csrf`도 |
| DB | `members`(줄 하나가 토큰 하나) | `login_sessions`(줄 하나가 로그인 한 번), `users`, `user_google_accounts`, `project_people` |
| 확인하는 곳 | `auth/TokenFilter` | `login/config/SessionFilter` |
| 도구와 컨트롤러가 꺼내는 것 | `Caller`(MCP, 훅) | `SignedIn`(`/api`). 그 프로젝트의 자리는 `SeatRepository.requireSeat`로 확인한다 |
| 거절 모양 | `{ "error", "message" }` | 같다. 두 필터 모두 `TokenFilter.reject`를 쓴다 |
| 틀린 값 세기 | `TokenAttempts` | 같은 `TokenAttempts`. 틀린 세션 값, 틀린 로그인, 지어낸 초대 링크를 같이 센다 |

| 주소 | 지키는 방식 |
| --- | --- |
| `/p/{키}/mcp`, `/p/{키}/claims/check`, `/p/{키}/claims/news` | 에이전트용 토큰과 에이전트 로그인 토큰만. 세션 쿠키로는 열리지 않는다 |
| `/p/{키}/admin/api/...`(옛 승인 주소) | 2026-11-25에 지웠다. 세션 쿠키로 부르면 401 `token_missing`, 에이전트용 토큰으로 부르면 없는 주소다. `/p/{키}/admin`은 Nginx가 `/p/{키}/review`로 넘긴다 |
| 새 화면의 주소(`/`, `/login`, `/start`, `/new`, `/projects`, `/invite`, `/p/{키}`, `/p/{키}/{connect,review,items,logs,skills,team,settings}`) | GET만, 확인 없이 화면 파일만 준다. 데이터는 없다 |
| `/api/...`, `POST /auth/logout` | 로그인 세션 |
| `/auth/google`, `/auth/google/callback`, `/invite/{값}` | 확인 없이 연다. state, 쿠키, 링크 값으로 확인한다 |

## 테이블

새 테이블을 만들기 전에 있는 테이블로 되는지 봤다. 사람의 자리를 `members`에 넣지 않은 이유: `members`는 줄 하나가 토큰 하나이고 토큰 해시가 꼭 있어야 한다. 사람의 자리에는 토큰이 없다. 세션도 같은 이유로 따로 뒀다.

| 변경 파일 | 바꾸는 것 | DB가 막는 것 |
| --- | --- | --- |
| `0006_users` | `users`. 구글 계정 하나. 구글의 사람 번호(`sub`), 메일, 이름 | 같은 `sub`나 같은 메일 두 계정, 대문자 메일, 구글 계정 바꾸기, 삭제 |
| `0007_login_sessions` | `login_sessions`. 세션 값의 해시, 사람, 만든 때, 끝나는 때, 로그아웃한 때 | 해시가 아닌 값, 30일보다 긴 세션, 기한 늘리기, 끝난 세션 되살리기 |
| `0008_spaces` | `spaces`. 지금은 개인 공간만 만들고, 처음 로그인할 때 서버가 하나 만든다 | 한 사람에 개인 공간 둘, 주인 없는 개인 공간, 종류와 주인 바꾸기, 삭제 |
| `0009_project_space` | `projects.space_id` | |
| `0010_members_link` | `members`에 `user_id`(가진 사람), `label`(이름표), `last_used_at`(마지막으로 쓴 때) | 한 번 이은 사람 바꾸기, 이름표 바꾸기, 폐기한 토큰 되살리기(비어 있던 사람을 한 번 채우는 것만 받는다) |
| `0011_project_people` | `project_people`. 사람의 자리(주인, 승인자, 팀원)와 그 프로젝트에서 쓰는 이름. `members`의 넣기 트리거에 사람과 이름 확인을 더한다 | 주인 둘, 같은 사람 두 줄, 같은 이름 두 사람, 다른 사람의 옛 토큰 이름으로 자리, 자리 없이 사람에게 이은 토큰, 로그인한 사람의 이름으로 사람 없는 토큰, 이름과 사람 바꾸기, 삭제 |
| `0012_invites` | `invites`. 메일, 자리, 링크 값의 해시, 상태(대기, 수락, 취소, 만료), 끝나는 때 | 같은 메일의 열린 초대 둘, 같은 링크 값 둘, 화면에서 주인 자리 초대, 다른 메일의 계정이 수락, 기한이 지난 초대 수락, 끝난 초대 다시 열기, 삭제 |
| `0013_agent_tokens_per_device` | `members`의 유니크 인덱스를 나눈다 | 사람용 토큰은 한 사람에 하나, 사람에게 이어지지 않은 옛 에이전트용 토큰은 한 이름에 하나(전과 같다). 로그인한 사람의 에이전트용 토큰 수(5개)는 서버가 센다 |
| `0027_user_google_accounts` | `user_google_accounts`. 계정과 구글의 사람 번호(`sub`)의 연결. `users.google_sub`를 옮겼다. 탈퇴하면 지운다(`docs/leaving.md`) | 같은 `sub` 두 계정, 한 계정에 연결 둘, 없는 계정의 연결, 연결 바꾸기(서버 계정에 UPDATE가 없다) |
| `0028_user_leave` | `users.google_sub`를 지우고, 탈퇴한 계정의 `email`을 NULL로 비울 수 있게 한다 | 이름을 남긴 채 메일만 비우기 |

`project_people.name`은 항목, 작업 기록, 작업 중 표시, 토큰에 남는 이름이다. `members.name`과 같은 값이라 이미 쌓인 기록과 이어진다. 들어올 때 메일의 `@` 앞부분으로 만들고, 그 프로젝트의 자리나 토큰이 이미 쓰면 뒤에 `-2`, `-3`을 붙인다(`AccountService.nameFor`).

테이블은 17개, 트리거는 40개가 된다. 규칙 시험은 `AccountRulesTest` 58건이다.

## 주소

`.../`는 `/api/projects/{key}`다. 그 프로젝트에 자리가 없는 사람에게는 프로젝트가 있어도 404를 준다. 있는지 없는지도 알려 주지 않는다.

| 주소 | 하는 일 | 누가 |
| --- | --- | --- |
| `GET /auth/google?next=/p/game` | 구글로 보낸다 | 누구나 |
| `GET /auth/google/callback` | 구글에서 돌아온다. 세션을 만들고 `next`로 보낸다. 들이지 않으면 `/login?refused=1`로 보낸다 | 구글이 보낸 브라우저 |
| `GET /auth/refusal` | 들이지 않은 이유 `{ "error", "message" }`를 한 번 준다. 없으면 204 | 로그인을 시작한 브라우저 |
| `POST /auth/logout` | 세션을 끝낸다 | 로그인한 사람 |
| `GET /api/me` | 나, 공간, 프로젝트, 프로젝트를 만들 수 있는지, CSRF 값. 세션 쿠키가 아예 없으면 204(빈 답) | 로그인한 사람 |
| `GET /invite/{값}` | 초대 링크. 값을 HttpOnly 쿠키로 옮기고 `/invite`로 보낸다 | 누구나 |
| `GET /api/invite`, `POST /api/invite/accept` | 쿠키에 든 초대를 보고 수락한다 | 수락은 초대한 메일로 로그인한 사람 |
| `GET /api/templates` | 기본 틀 | 로그인한 사람 |
| `GET /api/project-keys/{key}`, `POST /api/projects` | 키를 쓸 수 있는지, 프로젝트 만들기. 만든 사람이 주인이 된다 | 로그인한 사람 |
| `GET .../`, `GET .../overview` | 프로젝트, 메인 페이지 숫자 | 그 프로젝트의 사람 |
| `POST .../agent-tokens`, `GET .../agent-tokens/{id}/connection`, `POST .../agent-tokens/{id}/revoke` | 내 에이전트용 토큰 | 그 프로젝트의 사람. 보기와 폐기는 만든 사람이나 주인 |
| `GET .../people` | 팀원과 열린 초대 | 그 프로젝트의 사람 |
| `POST .../invites`, `POST .../invites/{id}/cancel`, `PATCH .../people/{id}` | 초대, 초대 취소, 승인자와 팀원 사이의 자리 | 주인 |
| `POST .../owner` | 주인 넘기기. `personId`와 다시 적은 프로젝트 키(`typedKey`) | 주인 |
| `PATCH .../` | 설정 바꾸기. 이름, 파트, 분류를 한꺼번에 보내고 읽었을 때의 `updatedAt`을 같이 보낸다. 저장소와 파트 경로(`repos`, `partPaths`)는 바꿀 때만 보낸다. 아래 "설정 바꾸기" | 주인 |
| `GET .../history` | 설정이 바뀐 기록. 최근 것부터 100건 | 그 프로젝트의 사람 |

## 로그인 순서

1. 화면이 `/auth/google?next=...`로 보낸다. 폼이 아니라 링크로 보낸다. CSP의 `form-action 'self'`가 폼의 구글 이동을 막는다.
2. 서버가 `state`, `nonce`, PKCE의 `code_verifier`를 무작위(256비트)로 만든다. 서버 메모리에 10분 동안 두고(`PendingLogins`), 브라우저에는 짝을 맞출 값만 `__Host-garlic_login` 쿠키로 준다. `next`는 이 서버 안의 주소만 받는다(`LoginPages.safeNext`). 한글은 퍼센트 인코딩으로 받고, 점, `/`, `\`, 제어 문자를 인코딩한 것(`%2E`, `%2F`, `%5C`, `%00`~`%1F`, `%7F`)은 받지 않는다. 브라우저는 `%2E`를 점으로 읽어서 `/p/%2e%2e/`가 위로 올라간다.
3. 구글 로그인 화면으로 보낸다. `response_type=code`, `scope=openid email profile`, `code_challenge_method=S256`.
4. 구글이 `/auth/google/callback?code=...&state=...`로 돌려보낸다. 서버는 `state`가 있고, 10분이 안 지났고, 쿠키와 짝이 맞는지 본다. 한 번 쓴 `state`는 지운다.
5. 서버가 구글에 직접 `code`, `code_verifier`, 비밀 값을 보내 `id_token`을 받는다. 넘겨주기(redirect)는 따라가지 않는다.
6. `id_token`을 확인한다(`IdTokens`). 서명(RS256만, 구글의 공개 키), 발급자, 받는 곳(우리 클라이언트 ID, 여럿이면 `azp`도), 만료와 발급 시각(시계 차이 2분), `nonce`, `email_verified`. 하나라도 틀리면 로그인하지 않는다. 라이브러리 대신 JDK로 확인한다. 받는 형식을 RS256 하나로 좁혀서 짧고, 의존성을 늘리지 않는다.
7. 사람을 `sub`로 찾고(`user_google_accounts`), 없으면 계정, 구글 연결, 개인 공간을 같은 묶음에서 만든다(`AccountService.signIn`). 들이지 않으면(`email_taken`, `busy`) 이유를 로그인 쿠키 값의 해시에 묶어 서버 메모리에 2분 두고(`LoginRefusals`) `/login?refused=1`로 보낸다. 로그인 화면이 `GET /auth/refusal`로 한 번 꺼내 그대로 보여 준다. 꺼내면 이유와 로그인 쿠키를 지운다. 이유를 주소에 싣지 않아서 남이 지어낸 문장을 우리 로그인 화면에 띄우는 링크를 만들 수 없다. 새 세션 값을 만들어 해시를 DB에 두고 쿠키로 준다. 로그인할 때마다 새 값이라 남이 미리 심어 둔 세션으로 들어오지 못한다.
8. `next`로 보낸다.

구글이 주는 화면용 스크립트는 쓰지 않는다. 서버의 CSP(`default-src 'self'`)는 그대로다.

## 세션

- 쿠키 `__Host-garlic_session`. `HttpOnly`, `Secure`, `SameSite=Lax`, `Path=/`. 화면의 스크립트가 읽지 못한다. `__Host-`는 하위 도메인이 덮어쓰지 못하게 한다.
- 세션 값은 무작위 32바이트다. DB에는 SHA-256 해시만 둔다. 7일 뒤에 끝나고 로그아웃하면 바로 끝난다.
- CSRF 값은 세션 값에서 만든다(SHA-256("garlic-csrf:" + 세션 값)). 따로 저장하지 않는다. 화면은 `GET /api/me`의 답으로 받는다. 다른 사이트는 이 답을 읽지 못한다(CORS를 열지 않았다).
- 바꾸는 요청(GET이 아닌 것)은 `Origin`이 이 서버(`GARLIC_PUBLIC_URL`)와 같고 `X-Garlic-Csrf`가 맞아야 한다. `Origin`이 없어도 거절한다.
- 세션 쿠키가 아예 없는 `GET /api/me`만 204(빈 답)다. 로그인하지 않은 화면이 처음 묻는 것이라 401이면 브라우저 콘솔에 오류가 남는다. 틀리거나 끝난 세션 값은 401이고 틀린 값은 횟수 제한에 센다. 다른 주소는 쿠키가 없어도 401이다.
- `/api/`, `/auth/`, `/invite`의 답은 `Cache-Control: no-store`다.
- 세션 값, 구글의 `code`, `state`, `id_token`, 초대 링크 값은 로그와 오류 문장에 남기지 않는다.

## 초대

1. 주인이 팀원 화면에서 메일과 자리(승인자, 팀원)를 적는다. 서버가 무작위 값(256비트)으로 링크(`/invite/{값}`)를 만들어 답에 한 번만 싣는다. DB에는 해시만 둔다. 메일을 보내는 서버는 없어서 주인이 링크를 메신저 같은 곳으로 건넨다.
2. 받은 사람이 링크를 열면 서버가 값을 `__Host-garlic_invite` 쿠키(HttpOnly, 하루)로 옮기고 `/invite`로 보낸다. 값이 주소창과 방문 기록에 오래 남지 않게 한다.
3. 화면이 로그인을 시킨다. 초대받은 메일은 처음이어도 계정이 생긴다.
4. 화면이 `GET /api/invite`로 프로젝트와 자리를 보여 주고 `POST /api/invite/accept`로 수락한다. 로그인한 메일이 초대한 메일과 같아야 한다. 다르면 403이고, 초대한 메일은 가려서 보여 준다.
5. 수락하면 초대는 끝난다. 7일이 지나거나 주인이 취소해도 끝난다. 지어낸 링크는 토큰 횟수 제한에 센다.

## 주인 넘기기

- 화면: 주인이 팀원 가운데 한 사람을 고르고 프로젝트 키를 다시 적는다(`POST .../owner`). 받는 사람은 이미 들어와 있어야 한다. 넘긴 사람은 승인자가 된다.
- 서버 명령: `owner --project 키 --email 메일 [--name 옛이름]`이 주인 자리 초대 링크를 만든다. 수락하면 주인이 되고, 지금 주인은 승인자가 된다. 주인이 계정을 잃었을 때도 쓴다. 주인 자리 초대는 서버 명령만 만든다(DB가 막는다).

## 설정 바꾸기

2026-11-18에 더했다(`feat/project-settings`). 코드는 `ProjectSettingsService`, 시험은 `ProjectSettingsControllerTest`와 `ProjectHistoryRulesTest`다.

- 화면은 이름, 파트(`roles`), 분류(`kinds`)를 한꺼번에 보낸다. 서버는 지금 값과 다른 줄만 바꾼다. 바꾼 것이 없으면 아무것도 쓰지 않는다.
- 묶음 안에서 프로젝트 줄을 잠그고 주인인지, 보낸 `updatedAt`이 지금 값과 같은지 본다. 다르면 409 `changed`다. `updatedAt`은 만든 때, 이름을 바꾼 때, `project_history`의 마지막 시각 가운데 늦은 것이다. 같은 밀리초에 두 번 저장해도 구별되게 늘 앞 기록보다 1 늦게 적는다.
- 이미 있는 줄은 빼지 못하고 끈다. 키는 바꾸지 않는다. 키는 영어 소문자로 시작하고 40자까지, 이름은 1~200자다. 켜 둔 파트와 분류가 하나 이상 있어야 한다.
- 끈 분류로는 새 항목을 올리지 못하고, 끈 파트로는 `brief`와 작업 기록을 부르지 못한다. 이미 들어 있는 항목은 그대로다(Garlic 항목 #3).
- 바뀐 기록은 DB 트리거가 `project_history`에 쓴다. 이름을 바꾼 것도 남긴다(`0014`, Garlic 항목 #2). 서버는 한 줄씩 바로 앞 줄과 비교해 `파트 "문서"(docs): 사용 꺼짐` 같은 문장을 만든다(`SettingsHistory`). 만들 때 기본 틀에서 복사한 줄은 싣지 않는다.
- 분류의 이유 필요를 켜도 이유 없이 이미 들어 있는 항목은 승인, 반려, 폐기가 된다. 새 항목과, 있던 이유를 지우는 것만 막는다(`0015`, Garlic 항목 #1).
- 2026-12-08에 "저장소" 상자를 더했다(`0031`). "이 프로젝트의 저장소"(`repos`, 10개까지)와 "저장소나 폴더 → 파트"(`partPaths`, 50줄까지)를 `projects`의 두 열에 줄바꿈으로 나눠 둔다. 경로는 띄어쓰기 없이 200자까지, 파트는 이 프로젝트에 켜 둔 키여야 하고, 같은 값을 두 번 적지 못한다. 비밀 값처럼 보이는 것(`Secrets`)과 `https://계정:비밀@호스트`처럼 계정이 든 주소는 받지 않는다. `git@github.com:팀/저장소.git`은 받는다. 보내지 않으면(`null`) 그대로 두어서, 이름이나 파트만 저장해도 지워지지 않는다. 바꾸면 바뀐 기록에 "저장소와 파트 경로 바꿈"이 남는다. `brief`를 `role` 없이 부르면 이 둘과 파트 목록을 돌려주고(4,000자까지), 역할을 주고 부르면 머리말에 600자까지 싣는다. 넘치면 "외 N개"로 줄이고, 머리말은 6,000자 줄이기에서 빠지지 않게 이 한도로 막는다. 나중에 꺼진 파트의 경로는 brief에 싣지 않는다.

## 막는 것과 그 시험

시험 파일은 `src/test/java/garlic/` 아래다. `LoginFlowTest`, `LoginLimitTest`는 `login/controller/`, `LoginSettingsTest`는 `login/config/`, `IdTokensTest`, `LoginRefusalsTest`는 `login/service/`, `AccountControllerTest`는 `project/controller/`, `AccountRulesTest`는 `login/repository/`, `OwnerMigrationTest`는 `project/service/`에 있다.

| 막는 것 | 막는 곳 | 시험 |
| --- | --- | --- |
| 서명 없는 토큰(alg none), HS256으로 속이기, 모르는 키, 고친 본문, 다른 키 | `IdTokens.verify` | `IdTokensTest.서명이_없거나_다른_방식이거나_고친_토큰은_거절한다` |
| 다른 발급자, 다른 받는 곳, azp 없는 여러 받는 곳, 다른 nonce | `IdTokens.verify` | `IdTokensTest.발급자_받는_곳_nonce가_다르면_거절한다`, `받는_곳이_여럿이면_azp가_우리_클라이언트여야_한다` |
| 만료되거나 발급 시각이 미래인 토큰 | `IdTokens.verify` | `IdTokensTest.만료됐거나_발급_시각이_미래면_거절한다` |
| 확인되지 않은 메일 | `IdTokens.verify` | `IdTokensTest.확인되지_않은_메일과_빠진_값은_거절한다`, `LoginFlowTest.확인되지_않은_메일과_초대받지_않은_메일은_계정을_만들지_않는다` |
| 로그인 CSRF(남이 시작한 로그인을 내 브라우저로 마치기), 돌아오기 주소 다시 쓰기 | `LoginController.callback`, `PendingLogins.take`, `__Host-garlic_login` | `LoginFlowTest.로그인을_시작하지_않은_브라우저로_돌아오면_받지_않는다`, `모르는_state와_빠진_코드는_받지_않는다` |
| 가로챈 코드로 로그인(PKCE) | `Pkce`, `FakeProvider.exchange`(진짜는 구글이 확인) | 흐름 시험이 S256 값을 보낸다(`LoginFlowTest.처음부터_끝까지_로그인하면_세션_쿠키를_받고_돌아갈_주소로_간다`). 틀린 verifier를 보내는 시험은 없다 |
| 세션 고정 | `SessionService.create`(로그인마다 새 값) | `LoginFlowTest.로그인할_때마다_새_세션_값을_만들어_미리_심은_값은_쓸모가_없다` |
| 다른 사이트로 보내기(열린 리다이렉트) | `LoginPages.safeNext` | `IdTokensTest.돌아갈_주소는_이_서버_안의_주소만_받는다`, `한글이_든_돌아갈_주소는_받고_경로를_바꾸는_인코딩은_거절한다`, `LoginFlowTest.다른_사이트로_돌려보내는_주소는_버린다`, `한글이_든_주소로_로그인하면_그_주소로_돌아간다` |
| 로그인 화면에 남이 지어낸 거절 문장 띄우기, 남의 거절 이유 보기 | `LoginRefusals`(로그인 쿠키 해시로 묶고 한 번, 2분) | `LoginFlowTest.들이지_않은_로그인은_로그인_화면으로_보내고_이유는_시작한_브라우저에_한_번만_준다`, `LoginRefusalsTest` |
| 초대받지 않은 사람의 계정 | `AccountService.signIn` | `LoginFlowTest.확인되지_않은_메일과_초대받지_않은_메일은_계정을_만들지_않는다`, `AccountControllerTest.지어낸_링크와_취소한_초대는_받지_않는다` |
| CSRF(다른 사이트가 대신 보내는 요청) | `SessionService.sameSite`, `SessionFilter` | `LoginFlowTest.바꾸는_요청은_Origin과_CSRF_헤더가_맞아야_한다`, `세션이_없으면_내_정보만_빈_답이고_틀리면_401이며_로그아웃하면_바로_끝난다`, `ApprovalControllerTest.자리가_없거나_빠진_사람은_404이고_CSRF_값이_없으면_바꾸지_못한다` |
| 끝난 세션이나 훔친 옛 세션 값 | `SessionService.find`, `login_sessions` 트리거 | `LoginFlowTest.세션이_없으면_내_정보만_빈_답이고_틀리면_401이며_로그아웃하면_바로_끝난다`, `AccountRulesTest`의 세션 규칙 |
| 남의 프로젝트 보기와 바꾸기 | `SeatRepository.requireSeat`(모든 주소), id는 모두 `project = ?`로 묶는다 | `AccountControllerTest.초대로_들어온_사람도_프로젝트를_만들고_남의_프로젝트는_열지_못한다` |
| 남의 프로젝트 키가 있는지 알아내기 | 막지 않는다. 2026-11-26부터 로그인한 사람은 누구나 `NewProjectService.checkKey`로 키가 쓰이는지 안다. 프로젝트를 만들 때도 같은 것을 알게 되고, 키만으로는 아무것도 열리지 않는다 | 같은 시험 |
| 팀원이 승인하기, 반려하기, 고치기, 강제 해제하기, 승인자가 초대와 자리 바꾸기 | `SeatDto.requireApprover`, `SeatDto.requireOwner` | `ApprovalControllerTest.팀원은_승인도_반려도_고치기도_못_하고_403이다`, `ClaimControllerTest.승인자와_주인만_강제로_풀고_푼_자리의_이름이_남는다`, `AccountControllerTest.주인이_아니면_초대와_자리를_바꾸지_못한다` |
| 초대 링크 추측과 다시 쓰기, 다른 메일로 수락, 취소된 초대 | `InviteLinkController`, `InviteService.accept`, `invites` 트리거 | `AccountControllerTest.초대_링크는_초대한_메일의_계정만_한_번_쓴다`, `지어낸_링크와_취소한_초대는_받지_않는다`, `AccountRulesTest`의 초대 규칙 |
| 남은 사람용 토큰(관리 토큰)으로 들어오기 | `TokenFilter`가 에이전트용 토큰과 에이전트 로그인 토큰만 받는다(2026-11-25) | `TokenFilterTest.옛_승인_주소는_로그인_세션으로도_옛_사람용_토큰으로도_열리지_않는다`, `TokenLimitTest.훅_주소와_옛_사람용_토큰으로_틀린_것도_같은_곳의_횟수로_센다` |
| 로그인한 사람인 척하는 옛 토큰 | 이름만 있는 토큰을 만드는 길이 없다(2026-11-25에 옛 승인 주소의 토큰 발급과 주인 토큰 명령을 지웠다). 에이전트용 토큰은 그 사람의 자리 이름으로만 만든다(`AgentTokenService`) | `AccountRulesTest`의 토큰 규칙 |
| 남의 에이전트용 토큰 보기와 폐기 | `AgentTokenService.mineOrOwner` | `AccountControllerTest.에이전트용_토큰은_다섯_개까지이고_남의_토큰은_주인만_폐기한다` |
| 로그인, 세션, 초대 링크 맞히기 | `TokenAttempts`(세 곳이 같이 센다) | `LoginLimitTest.틀린_로그인과_세션과_초대_링크를_합쳐_세고_넘으면_429다` |
| 로그인을 계속 시작해 모두의 로그인 막기 | `PendingLogins`(한 곳에 20개) | `LoginSettingsTest.한_곳에서_시작해_둔_로그인은_스무_개까지다` |
| 퍼센트 인코딩으로 필터 건너뛰기 | `TokenFilter.twisted` | `AccountControllerTest.초대로_들어온_사람도_프로젝트를_만들고_남의_프로젝트는_열지_못한다`, `TokenFilterTest.주소를_비틀어도_토큰_확인을_건너뛰지_못한다` |
| 배포한 서버에서 가짜 로그인 켜기 | `LoginSettings` | `LoginSettingsTest.가짜_로그인은_로컬에서만_켠다`, `LoginFlowTest.가짜_로그인_화면은_이_서버의_돌아오기_주소만_받는다` |
| 세션 값이 답에 실리기, 답의 저장 | `SessionService`, `SecurityHeadersFilter` | `LoginFlowTest.응답에_세션_값이_실리지_않는다` |
| 로그에 토큰과 세션 값 | 로그 문장에 값을 넣지 않는다 | 시험 없음. 로컬 서버의 로그를 찾아 봤다(아래 "확인한 것") |

## 따른 코드 규칙

`CLAUDE.md`와 기존 코드의 방식을 그대로 따랐다. 끝에 코드를 이 목록과 한 번 대조했다.

- 누가 들어왔는지는 필터가 요청에 붙인 값에서 꺼낸다. 토큰은 `Caller`, 로그인은 `SignedIn`. 화면이 보낸 값으로 정하지 않는다.
- 계정 주소의 거절은 `ApiError`로 하고 `{ "error", "message" }` 모양으로 준다. 계정 주소는 `ApiErrors`가 같은 모양으로 바꾼다. `@ApiErrors.Applies`를 붙인 컨트롤러에만 씌운다(2026-11-20 전에는 `account` 패키지의 `AccountErrors`). 로그인과 초대 링크처럼 브라우저가 바로 여는 주소는 `LoginPages.message`로 짧은 HTML 쪽을 준다. 다만 계정이 들이지 않은 로그인은 새 로그인 화면으로 보내 이유를 보인다(`GET /auth/refusal`).
- 들어온 글은 `Inputs`로 다듬고, 이름과 키는 `MemberRules`, 비밀 값은 `Secrets`로 본다.
- SQL은 그 기능 폴더(`garlic/<기능>/`)의 클래스에 두고 `JdbcClient`로 쓴다. 여러 문장은 `TransactionTemplate`으로 묶고, 자리를 바꾸는 묶음은 프로젝트 줄을 먼저 잠근다(`SeatRepository.lockProject`).
- 무작위 값과 해시는 `Tokens`(`random`, `hash`, `sha256`) 한 곳에서 만든다.
- 되돌릴 수 없는 규칙(삭제, 되살리기, 사람과 이름 바꾸기, 수락할 수 있는 사람)은 DB의 제약과 트리거로 막고, 입력을 다듬는 것과 수의 한도는 서버 코드가 한다.
- 시험은 `TestDb`로 만든 MySQL에 보낸다. 시험 값은 `test-token-kim`, `boss@garlic.test`처럼 한눈에 가짜다.
- 답의 필드 이름은 영어 camelCase이고 시각은 밀리초 정수다.

대조하면서 고친 것: 무작위 값과 해시를 따로 만들던 클래스(`Randoms`)를 없애고 `Tokens`로 옮겼다. 안내 쪽을 만드는 곳 둘을 `LoginPages` 하나로, JSON 거절을 쓰는 곳 둘을 `TokenFilter.reject` 하나로 합쳤다. 계정 거절에 따로 만든 예외를 `ApiError`로 바꿨다.

그때 코드 밖에 더 적을 규칙은 직접 고치지 않았다. 아래 "rules에 넣은 것"에 적었다.

## 메인의 에이전트 수와 컴퓨터 수

메인의 "연결된 에이전트" 칸은 에이전트 수를 크게 보이고, 그 아래에 컴퓨터 수를 적는다. 둘 다 최근 24시간 기준이다(`ProjectService.RECENT`). Garlic 항목 #6에 적었다.

| `overview`의 값 | 세는 것 | 어디서 |
| --- | --- | --- |
| `agents` | 작업 중 표시나 작업 기록을 남긴 (사람, 파트, 브랜치) 조합. 브랜치 없는 기록은 빈 브랜치 하나다 | `work_claims`, `work_logs`(`ProjectRepository.agentsSince`) |
| `computers` | 서버를 부른 살아 있는 에이전트용 토큰. 토큰은 컴퓨터마다 하나다 | `members.last_used_at`(`MemberRepository.usedTokensSince`) |
| `connectedTokens` | 기간 없이 한 번이라도 서버를 부른 토큰. 시작하기의 "에이전트 붙이기"가 쓴다 | `members.last_used_at`(`ProjectRepository.connectedAgents`) |

- 표시와 기록에는 토큰 대신 사람 이름이 남는다. 그래서 에이전트는 토큰이 아니라 사람으로 가른다. 같은 사람은 같은 브랜치에서 에이전트 둘을 돌리지 않는다는 규칙이 있어서 결과는 거의 같다.
- brief나 검색만 부르고 표시나 기록을 남기지 않은 에이전트는 에이전트 수에 들지 않는다. 컴퓨터 수에는 든다.
- `last_used_at`은 1분에 한 번만 고쳐져서 컴퓨터 수는 1분쯤 늦을 수 있다.
- 새 테이블은 만들지 않았다. 도구 호출을 따로 남기는 안은 brief와 검색에 브랜치 입력이 더 필요하고, 쌓이는 줄을 지워야 해서 고르지 않았다.

## 화면 약속과 다른 곳

`web/src/service/data/api.ts`의 `ServiceApi`와 다른 곳이다. 화면 세션이 이 표를 보고 맞춘다.

| 곳 | 화면 약속 | 서버 | 이유 |
| --- | --- | --- | --- |
| 로그인 | `signInWithGoogle()`이 계정을 돌려준다 | `/auth/google?next=`로 가는 링크. 돌아오면 `account()`를 부른다 | 구글 화면을 거쳐야 한다. 폼이 아니라 링크여야 한다 |
| 로그인 실패 | | 서버가 짧은 HTML 쪽(로그인으로 돌아가는 링크)을 준다. 401은 `{error: "login_required"}` | 구글을 오가는 중이라 JSON을 줄 수 없다 |
| `Account` | `me`, `spaces`, `projects` | 더해서 `csrf`(바꾸는 요청마다 `X-Garlic-Csrf`에 넣는다). `canCreate`는 2026-11-26에 뺐다 | CSRF 대책 |
| `checkKey()` | 누구나 | 로그인한 사람 누구나(2026-11-26부터) | 누구나 프로젝트를 만든다 |
| `ProjectSummary.spaceId` | `string` | game처럼 서버 명령으로 만든 프로젝트는 `null` | 옛 프로젝트는 공간이 없다 |
| 공간 | `createSpace()` | 개인 공간은 처음 로그인할 때 서버가 만든다. `POST /api/spaces`는 없다 | 회사 로그인이 보류라 팀 공간을 만들 길이 없다 |
| `invite()` | `Person`을 돌려준다 | `{ person, inviteUrl, expiresAt }`. `inviteUrl`은 이 답에만 있다 | 주인이 링크를 건네야 한다 |
| 초대 수락 | 없다 | `/invite` 화면을 새로 둔다. `GET /api/invite`(`project`, `projectLabel`, `role`, `invitedBy`, `email`, `forMe`, `expiresAt`), `POST /api/invite/accept` | 초대받은 사람이 들어오는 길 |
| `Person.id` | 한 가지 | `status`가 `invited`면 초대의 번호다. 자리 바꾸기에 쓰지 않고 취소에만 쓴다. 목록의 key는 `status`와 같이 쓴다. 초대한 사람의 `name`은 메일이다 | 자리와 초대가 다른 테이블이다 |
| 주인 넘기기 | 없다 | `POST .../owner` `{ personId, typedKey }`. 답은 내 새 자리(승인자)가 든 `ProjectSummary` | 화면에서도 넘긴다 |
| `changeRole()` | | `approver`, `member`만 | |
| `Connection.tool` | 처음 부른 도구 | 늘 `null`. 마지막으로 쓴 때(`lastCallAt`)만 적는다 | 1분에 한 번만 DB에 쓴다 |
| `overview.activity.day` | 이 컴퓨터의 0시 | UTC 0시 | 서버는 사람의 시간대를 모른다 |
| 승인, 항목, 작업 기록 | 관리 토큰 | `/api/projects/{키}/...`(`reviews`, `items`, `logs`, `claims`)를 세션 쿠키로 부른다. 바꾸는 요청에 `X-Garlic-Csrf`를 넣는다 | 읽기는 팀원도 열린다. 바꾸기는 승인자와 주인만이고 팀원은 403 `approver_only`다(결정 #28). 그 프로젝트에 자리가 없으면 404다. 2026-11-25 전에는 옛 승인 주소(`/p/{키}/admin/api/...`)를 세션 쿠키로 불렀다(할 일 #6, #42) |
| 바꾸는 요청 | | 모두 `X-Garlic-Csrf` 헤더와 `credentials: 'same-origin'` | 세션 쿠키 |
| `close` | 있다 | 만들지 않았다. 설정 바꾸기(`PATCH .../`)와 바뀐 기록은 2026-11-18에 만들었다 | 이번 범위는 로그인, 만들기, 고르기, 초대다 |

## 옮기는 순서

1. 새 서버를 올린다. 변경 파일이 테이블을 더한다. 지금의 토큰은 모두 그대로 통한다.
2. 서버 컴퓨터에서 game의 주인 자리 초대 링크를 만든다. `--name`에 지금 주인 토큰의 이름을 적으면 그 이름의 옛 토큰과 기록이 그 사람에게 이어진다. 링크는 화면에 한 번만 나온다.

   ```bash
   docker compose run --rm garlic owner --project game --email 주인의구글메일 --name 지금주인이름
   ```

3. 주인이 링크를 열어 구글로 로그인하고 수락한다. game의 주인으로 들어온다.
4. 주인이 화면에서 승인자를 초대한다. 승인자가 링크로 로그인해 수락한다. 승인자의 옛 토큰 이름을 이어받게 하려면 승인자도 2번처럼 서버 명령으로 초대하고 수락한 뒤 주인을 다시 넘긴다. 이어받지 않으면 새 이름(메일 앞부분)으로 들어온다.
5. 둘 다 로그인으로 승인되는 것을 확인한 뒤 사람용 토큰을 폐기했다. 2026-11-23에 그때의 `owner --project game --revoke-human-tokens`로 했고, 에이전트용 토큰은 그대로 두었다.
6. 2026-11-25에 서버가 사람용 토큰을 아예 받지 않게 했다(할 일 #42). 옛 승인 주소, 관리 토큰 발급, `--revoke-human-tokens` 같은 폐기 명령도 같이 지웠다.

명령은 `docs/deploy.md`의 서버 명령과 같은 방식으로 돌린다. 링크가 화면에 나오니 터미널에서 직접 돌리고 출력을 로그로 모으지 않는다. 링크 앞의 서버 주소는 `GARLIC_PUBLIC_URL`로 채우는데, 지금의 `deploy/compose.yaml`은 그 값을 넘기지 않아서 "(서버 주소)"로 나온다. 그 자리에 서버 주소를 붙여 건넨다.

## 사람이 구글 클라우드에서 할 일

1. https://console.cloud.google.com 에서 프로젝트를 하나 만든다(예: garlic).
2. "API 및 서비스 > OAuth 동의 화면"에서 사용자 유형을 "외부"로 고르고 앱 이름, 지원 메일, 개발자 연락처 메일을 적는다. 범위는 `openid`, `email`, `profile`만 더한다. 게시 상태는 "테스트"로 두고 테스트 사용자에 팀원의 메일을 넣는다. 테스트 상태에서는 넣은 메일만 로그인된다.
3. "API 및 서비스 > 사용자 인증 정보 > 사용자 인증 정보 만들기 > OAuth 클라이언트 ID"에서 유형을 "웹 애플리케이션"으로 고른다.
4. "승인된 리디렉션 URI"에 `https://garlics.duckdns.org/auth/google/callback`을 넣는다. 로컬에서 진짜 구글로 해 볼 때만 `http://localhost:8080/auth/google/callback`도 넣는다. "승인된 자바스크립트 원본"은 비워 둔다.
5. 만들면 나오는 클라이언트 ID와 클라이언트 보안 비밀번호를 서버의 `.env`에 넣는다. 저장소, 문서, 메시지에는 적지 않는다.

### 테스트에서 공개로 바꾸기 (할 일 #9)

누구나 가입하는 서버(결정 #33)라서 테스트 사용자에 넣은 메일만 로그인되는 지금 상태로는 바깥 팀이 들어오지 못한다. 2026-11-26에 화면에 `/privacy`(개인정보처리방침)를 만들고 첫 화면과 로그인 화면에서 잇게 했다. 사람이 할 것:

1. 개인정보처리방침의 연락처: 2026-11-27에 주인이 정해 `web/src/service/privacy/Privacy.tsx`의 `PRIVACY_CONTACT`에 넣었다. 바꿀 때는 그 값을 고치는 PR을 올린다. 값을 비우면 화면이 "준비하고 있어요"를 보인다.
2. "OAuth 동의 화면 > 브랜딩"에 앱 홈페이지 `https://garlics.duckdns.org/`, 개인정보처리방침 `https://garlics.duckdns.org/privacy`를 넣는다. 승인된 도메인에는 서버의 도메인을 넣는다.
3. "대상"에서 게시 상태를 "프로덕션으로 푸시"로 바꾼다. 범위가 `openid`, `email`, `profile`뿐이라 구글의 앱 검토를 거치지 않는 것으로 알고 있다. 구글이 검토를 요구하면 그 화면의 안내를 따르고 이 문서에 적는다.
4. 로고를 넣으면 브랜드 확인이 필요하다. 승인된 도메인을 서치 콘솔에서 내 것으로 확인해야 해서 자체 도메인으로 옮긴 뒤(`docs/deploy.md`의 "자체 도메인으로 옮기기")에 한다.
5. 바꾼 뒤 테스트 사용자가 아닌 구글 계정으로 로그인되는지 보고, `README.md`의 "팀원이 시작하는 순서"에서 테스트 사용자를 넣는 문장을 지운다.

| 환경 변수 | 값 |
| --- | --- |
| `GARLIC_GOOGLE_CLIENT_ID` | 클라이언트 ID |
| `GARLIC_GOOGLE_CLIENT_SECRET` | 클라이언트 보안 비밀번호 |
| `GARLIC_PUBLIC_URL` | `https://garlics.duckdns.org`. 되돌아올 주소와 `Origin` 확인에 쓴다 |
| `GARLIC_CREATOR_EMAILS` | 2026-11-26부터 쓰지 않는다. 구글 계정으로 로그인하면 누구나 계정이 생기고 프로젝트를 만든다(결정 항목 #33). 2026-11-27에 `deploy/compose.yaml`과 `deploy/env.example`에서 지웠다 |
| `GARLIC_SESSION_LIFE` | 로그인 세션의 기한. 기본 `7d`, 30일까지 |
| `GARLIC_INVITE_LIFE` | 초대 링크의 기한. 기본 `7d`, 30일까지 |

`deploy/compose.yaml`은 서버에 넘길 환경 변수를 하나씩 적는다. 위 변수를 `garlic` 서비스의 `environment`에 더해야 서버에 닿는다. 화면을 붙인 PR(16번)에서 아래 줄을 더했다:

```yaml
      GARLIC_PUBLIC_URL: https://${GARLIC_DOMAIN}
      GARLIC_GOOGLE_CLIENT_ID: ${GARLIC_GOOGLE_CLIENT_ID:-}
      GARLIC_GOOGLE_CLIENT_SECRET: ${GARLIC_GOOGLE_CLIENT_SECRET:-}
```

## 시험용 가짜 로그인

시험과 로컬 확인에서는 진짜 구글에 붙지 않는다. `GARLIC_FAKE_LOGIN=true`면 서버 안의 가짜 제공자가 구글 대신 메일을 받는 화면(`/auth/fake/authorize`)을 띄우고, 서버를 띄울 때 만든 RSA 키로 서명한 `id_token`을 준다. 서버는 진짜와 같은 `IdTokens`로 확인하고, PKCE도 진짜처럼 본다. 구글 클라이언트 ID, `GARLIC_HSTS`, localhost가 아닌 `GARLIC_PUBLIC_URL` 가운데 하나라도 있으면 서버가 뜨지 않는다.

## 확인한 것

2026-11-18, macOS, JDK 21, Docker의 MySQL 8.4.

- `./mvnw -B package`(시험 포함): 458건 통과. 아래 "시험 결과"에 그대로 적었다.
- 실행 파일(`./mvnw -B -DskipTests package`)을 빈 MySQL에 붙여 `GARLIC_FAKE_LOGIN=true`로 띄웠다. 가짜 로그인, `/api/me`, 프로젝트 만들기, CSRF 헤더 없는 요청 403, 에이전트용 토큰 발급, 그 토큰으로 MCP `initialize`와 `brief`(호출한 사람이 로그인한 사람의 이름으로 나왔다), 연결 확인(`connected`), 폐기, 폐기 뒤 MCP 401까지 했다. 서버 로그에서 발급한 토큰과 세션 값을 찾아봤고 없었다. 보안 검토를 반영한 뒤 실행 파일을 다시 만들어 같은 순서를 한 번 더 했고, `/%61pi/me`가 400인 것도 봤다.
- 같은 실행 파일을 가짜 로그인과 `GARLIC_HSTS=true`로, 구글 클라이언트 ID만 있고 공개 주소 없이 띄우면 둘 다 뜨지 않았다. 로그에 비밀 값은 없었다.
- 인증 코드를 보안 검토 에이전트로 한 번 더 읽었다. 높음 하나(서버 명령으로 주인을 옮길 때 옛 주인 토큰이 살아남음), 중간 하나(로그인을 계속 시작해 모두의 로그인을 막기), 낮음 넷이 나왔고 아래 "넘어간 것과 알려진 문제"의 둘을 빼고 고쳤다. 고친 것마다 시험을 더했다.

## 확인하지 못한 것

- 진짜 구글. 구글 클라이언트가 아직 없다. 구글의 공개 키 받기, 코드 교환, 실제 id_token의 모양은 문서대로 만들었고 실제로 붙여 보지는 못했다.
- 배포한 서버(HTTPS, Caddy 뒤)에서 쿠키와 `Origin` 확인. 로컬은 HTTP였다.
- 브라우저에서 `__Host-` 쿠키가 실제로 붙는지. 시험은 쿠키를 손으로 들고 다니는 HTTP 도구로 했다.
- 새 화면과 붙인 것. 화면은 아직 가짜 구현으로 돈다.
- 두 사람이 같은 순간에 주인을 넘기거나 초대를 수락하는 경우. 묶음 안에서 프로젝트 줄을 잠그지만 동시에 보내는 시험은 없다.
- PKCE의 틀린 verifier를 보내는 시험. 가짜 제공자는 확인하지만 시험으로 보내 보지 않았다.

## 넘어간 것과 알려진 문제

- 옛 토큰을 사람에게 잇는 일(`members.user_id`를 비어 있다가 채우는 것)을 DB는 누구에게나 한 번 받는다. 그 사람의 자리나 초대를 보지 않는다. 지금은 서버 코드(`InviteService`) 한 곳만 이 일을 한다(보안 검토의 낮음).
- 시작한 로그인(`PendingLogins`)은 서버 메모리에 있다. 서버를 다시 띄우면 하던 로그인은 처음부터 다시 한다. 서버가 여러 대면 맞지 않는다.
- 토큰 횟수 제한은 같은 공유기를 쓰는 사람을 한 곳으로 센다. 로그인, 세션, 초대 링크의 틀린 값을 같이 세서, 한 사람이 틀리면 같은 곳의 다른 사람도 같이 막힌다.
- 로그인 세션을 기기마다 보여 주고 끊는 화면이 없다. 로그아웃만 있다. 끝난 세션의 줄은 지우지 않고 쌓인다.
- 나간 사람(`status = left`)을 만드는 주소가 없다. 테이블은 받는다.
- 새 화면 파일(`admin-app/service.html`)은 아직 빌드에 들어가지 않는다. 그 주소들은 지금 404에 이유를 준다.
- 프로젝트 닫기는 만들지 않았다.
- 회사 계정 로그인과 팀 공간은 보류다.

## rules에 넣은 것

이 브랜치에서 제안한 네 가지는 2026-11-25에 정리했다(할 일 #41). 그때 두었던 규칙 파일은 나중에 없앴다.

- 로그인 세션 쿠키와 CSRF 값은 `web/src/service/data/http.ts`가 다룬다.
- 로그인 세션 값, 초대 링크, 구글의 code와 id_token, 무작위 값은 `src/main/java/garlic/auth/Tokens.java`의 `random`과 `hash`만 쓴다.
- 구글 로그인을 폼이 아니라 링크로 보내는 것은 규칙으로 두지 않았다. 주소를 만드는 곳이 `web/src/service/data/http.ts`의 `signInUrl` 한 곳이다.

## 시험 결과

2026-11-18, `./mvnw -B package`(시험 포함)의 마지막 줄 그대로:

```
[INFO] Tests run: 458, Failures: 0, Errors: 0, Skipped: 0
[INFO] BUILD SUCCESS
```

기존 362건에 새 시험 96건(`AccountRulesTest` 58, `AccountApiTest` 12, `LoginFlowTest` 11, `IdTokensTest` 7, `OwnerMigrationTest` 4, `LoginSettingsTest` 3, `LoginLimitTest` 1)이 더해졌다. 시험 클래스가 늘어 MySQL의 연결 한도를 넘어서, 시험의 연결 묶음을 4개로 줄였다(`TestDb`).

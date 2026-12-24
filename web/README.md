# Garlic 사람용 화면

로그인해서 쓰는 서비스 화면이다(`src/service/`, `service.html`). React, TypeScript, Vite로 만든다. 서버 없이 가짜 구현으로 눌러 볼 수 있고, 진짜 서버의 `/api/` 주소에 로그인 세션으로 붙어서도 쓴다.

관리 토큰으로 열던 예전 승인 페이지(`src/admin/`, `index.html`, `/p/{키}/admin`)는 2026-11-25에 지웠다. 사람용 관리 토큰이 2026-11-23에 모두 폐기돼 열 사람이 없었다. 승인, 팀 지식, 작업 기록은 서비스 화면에서 한다.

## 실행

2026-11-25에 Node 22.23.3, npm 10.9.9, macOS에서 확인했다. 윈도우에서는 확인하지 못했다.

```bash
cd web
npm ci
npm run dev:mock
```

브라우저에서 `http://localhost:5173/?mock=owner`를 연다. 처음 여는 주소의 `mock` 값으로 누구로 시작할지 고른다.

| 값 | 누구 |
| --- | --- |
| `owner` | `game` 프로젝트의 주인 lee |
| `member` | `game`의 팀원 park. 승인, 반려, 고치기, 강제 해제 단추가 없다 |
| `invited` | 초대 링크를 열어 둔 jung. 로그인 전이다 |
| `stranger` | jung에게 온 초대를 다른 메일(guest)로 연 사람 |
| 없음 | 처음 온 kim. 프로젝트를 만들 수 있다 |

`?gaps=server`를 더 붙이면 서버에 아직 없는 기능(`SERVER_MISSING`)을 진짜 서버처럼 막는다. 값은 메모리에만 있어서 새로 고치면 처음으로 돌아간다.

| 명령 | 하는 일 |
| --- | --- |
| `npm run dev:mock` | 가짜 구현으로 띄운다(`vite --mode mock`, `VITE_API=mock`). 서버가 없어도 된다 |
| `npm run dev` | 진짜 구현으로 띄운다. 서버 주소(`/api/`, `/auth/`, `/oauth/`, `/.well-known/`, `/invite/{값}`, `/p/{프로젝트 키}/mcp`)를 `http://localhost:8080`으로 넘긴다(`vite.config.ts`의 `proxy`). 서버를 다른 포트로 띄웠으면 `GARLIC_DEV_SERVER=http://localhost:18080 npm run dev`처럼 넣는다. 훅이 쓰는 `GARLIC_SERVER`는 보지 않는다 |
| `npm test` | 시험을 돌린다. 2026-11-25에 20개 파일, 170건이다 |
| `npm run build` | 타입을 검사하고 `dist/`에 빌드한다. 첫 화면과 개인정보처리방침은 같은 React 부품으로 HTML을 미리 그려 `dist/landing.html`, `dist/privacy.html`에 넣는다(`src/service/app/prerender.tsx`) |
| `npm run build:preview` | 가짜 구현으로 도는 미리보기를 `dist-preview/`에 만든다. `/preview/` 아래에서 돌고 검색에 걸리지 않게 `noindex`를 넣는다 |

`npm run dev`로 로그인 세션까지 붙여 보려면 서버를 `GARLIC_PUBLIC_URL=http://localhost:5173`으로 띄운다. 서버가 `Origin`과 로그인 뒤 돌아올 주소를 그 값으로 본다. 이 방법은 아직 직접 해 보지 않았다.

개발 서버는 서비스 화면 주소(`/`, `/login`, `/projects`, `/p/{키}`, `/p/{키}/review` 같은 것)를 열면 `service.html`을 준다(`vite.config.ts`의 `SERVICE_PAGE`). 배포한 서버에서는 Nginx가 같은 일을 한다(`deploy/nginx/templates/routes.conf.template`). 화면 주소를 더하면 둘을 같이 고친다.

## 서버와의 약속

화면은 `src/service/data/api.ts`의 `ServiceApi`만 본다. 진짜 구현은 `http.ts`, 가짜 구현은 `mock.ts`이고, 가짜 구현의 항목, 작업 중 표시, 작업 기록은 `mockAgentWork.ts`에 있다. 한쪽을 바꾸면 서버의 `/api` 컨트롤러와 가짜 구현을 같이 바꾼다. 서버의 답과 `api.ts`의 필드 이름이 같은지는 `.claude/hooks/agent-rules.test.mjs`가 본다. `ServiceApi`에 일을 더하면 그 시험의 표에도 답하는 컨트롤러를 적는다.

- 모든 요청은 서버가 준 HttpOnly 세션 쿠키로 간다(`credentials: 'same-origin'`). 스크립트는 쿠키를 읽지 않는다. `GET /api/me`의 답에 든 CSRF 값을 모듈 안 변수에만 두고, 바꾸는 요청마다 `X-Garlic-Csrf` 헤더로 보낸다. 401이 오면 로그인 화면으로 보내고 돌아올 주소를 붙인다.
- 승인, 팀 지식, 작업 기록, 작업 중 표시는 `/api/projects/{키}` 아래의 `reviews`, `items`(`status`, `kind`, `role`, `q`, `offset`, `limit`로 거른다), `items/{id}`, `items/{id}/approve`, `items/{id}/reject`, `PATCH items/{id}`, `claims`, `claims/{id}/release`, `logs`다. 읽기는 그 프로젝트에 자리가 있는 사람 모두가 하고, 승인, 반려, 고치기, 강제 해제는 승인자와 주인만 한다. 팀원이 부르면 서버가 403(`approver_only`)으로 거절하고 화면은 그 문장을 그대로 보인다. 자리가 없는 프로젝트는 404다.
- 파트와 분류의 이름표는 `GET /api/projects/{키}`의 `roles`, `kinds`로 만든다. 거르기 칸과 직접 적기에는 켜 둔 파트만 보인다.
- 바꾸는 요청에는 읽었을 때의 `updatedAt`을 같이 보낸다. 409가 오면 문장을 보이고 목록을 다시 불러온다.
- 서버는 거절을 `{ "error", "message" }`로 주고, 화면은 `message`를 그대로 보인다. 서버가 준 글은 글자로만 보이고 링크 주소로 쓰지 않는다. 하나 예외는 세팅의 새 버전 알림에 붙는 릴리스 노트 주소(`notesUrl`)다. `https://github.com/` 아래 주소일 때만 링크로 두고, 아니면 링크를 그리지 않는다(`settings/Skills.tsx`의 `githubUrl`).
- 서버에 아직 없는 기능은 `MissingFeature`에 이름을 두고 진짜 구현의 `missing`에 넣는다. 화면은 그 기능을 부르지 않는다.

## 가짜 구현

- 진짜와 다른 곳: 구글로 가지 않고 로그인 단추를 누르면 바로 들어온다(`fakeSignIn`). 다른 프로젝트에서 파트와 분류를 복사하기, 메인의 "이번 주 정리"처럼 서버에 없는 기능도 돈다.
- `game`에는 예시 제안, 팀 지식, 작업 기록, 작업 중 표시가 들어 있다. 새로 만든 프로젝트와 `order`는 비어 있고, 에이전트 연결에서 "연결 확인"을 두 번 누르면 에이전트가 붙은 것으로 치고 같은 예시가 들어온다.
- 화면 맨 위 노란 줄의 "가짜 화면 도구"를 펼치면 다음 요청 하나를 실패시키거나 모든 요청을 2초 늦춘다.
- 이름, 메일, 토큰은 한눈에 가짜인 값이다. `npm run build`로 만든 `dist/`에는 가짜 구현이 들어가지 않는다. 2026-11-25에 가짜 구현에만 있는 글(`mock-request`, `test-csrf-mock`, `kim@example.com`)을 `dist/`에서 찾아 없는 것을 봤다.

## 서버에 올릴 때

빌드한 정적 파일의 주소는 `/admin-app/`로 시작한다(`vite.config.ts`의 `base`). 이름은 예전 승인 페이지 때 정했고 Nginx 설정이 이 경로를 쓴다. 2026-11-20부터 서버 실행 파일에는 화면을 넣지 않는다(결정 #25). 서버 앞의 Nginx가 같은 주소에서 `web/dist`를 내보내고 서비스 화면 주소에는 `service.html`을 준다. `/`와 `/privacy`에는 미리 그린 `landing.html`, `privacy.html`을 주고, 브라우저의 React가 그 위에 붙는다(hydrate). 미리 그린 HTML의 절대 주소(canonical, og:url, og:image)는 `https://garlic-origin.invalid`로 두고 Nginx가 `sub_filter`로 `https://${GARLIC_DOMAIN}`으로 바꾼다. `robots.txt`와 `sitemap.xml`도 Nginx가 같은 도메인 값으로 바로 준다(`deploy/nginx/templates/routes.conf.template`). 올리는 방법은 `docs/deploy.md`의 "화면만 올리기"에 있다.

서버와 Nginx는 모든 응답에 `Content-Security-Policy: default-src 'self'`를 붙인다. 화면에 인라인 스크립트나 `<style>` 태그, 다른 곳의 스크립트, 글꼴, 그림을 넣으면 브라우저가 막는다. 작은 그림도 `data:` 주소로 넣지 않고 파일로 낸다(`assetsInlineLimit: 0`). 개발 서버(`npm run dev`)에는 이 헤더가 없으니, 그런 것을 넣었으면 서버에 넣어서 확인한다.

## 폴더

2026-11-20에 기능별로 옮겼다(결정 #24, 할 일 #28). 새 화면은 그 기능 폴더에 만든다.

| 위치 | 내용 |
| --- | --- |
| `src/service/app/` | 뼈대. `main.tsx`(입구), `mockMain.tsx`(가짜 구현으로 띄우기), `ServiceApp.tsx`, `router.tsx`, `layout/`, 흐름 시험 |
| `src/service/<기능>/` | `home`, `knowledge`, `review`, `activity`, `task`, `team`, `settings`, `connect`, `projects`, `login`. 화면, 시험, 그 화면의 CSS를 같이 둔다 |
| `src/service/data/` | 서버와의 약속(`api.ts`), 진짜 구현(`http.ts`), 가짜 구현(`mock.ts`, `mockAgentWork.ts`), 받기 도구(`useLoad.ts`), 바뀜 알림(`changes.ts`) |
| `src/service/parts/`, `src/service/styles/` | 여러 화면이 같이 쓰는 부품과 바탕 스타일(`tokens.css`, `base.css`, `layout.css`, `parts.css`) |
| `src/common/` | 예전 승인 페이지와 같이 쓰던 것 가운데 남은 것. `ConfirmDialog.tsx`, `Modal.tsx`, `format.ts`, `labels.tsx`, `usePaged.ts`(나눠 받는 목록. 늦게 온 답이 새 조건의 목록을 덮어쓰지 않게 한다), `app.css`(맨 먼저 읽는 바탕 규칙. 서비스 화면의 `styles/`가 위에 덮는다). 지금은 서비스 화면만 쓴다 |

## 알려진 문제

- 화면 읽기 프로그램으로는 확인하지 못했다.
- 시험은 jsdom에서 돈다. jsdom에 `dialog`의 `showModal`이 없어서 `src/test/setup.ts`가 채운다. 포커스를 창 안에 가두는 것과 Esc로 닫는 것은 브라우저가 하는 일이라 시험하지 않는다. 닫은 뒤 포커스를 돌려주는 것은 `src/common/Modal.test.tsx`가 본다.
- 기다린 시간이 1시간이 안 되면 "0시간"으로 나온다.
- 날짜와 시각은 보는 사람 컴퓨터의 시간대로 적는다.
- 에이전트가 아직 아무것도 올리지 않은 프로젝트의 승인 화면도 "기다리는 제안을 다 처리했어요"로 나온다. 처음인지 다 처리했는지 가르지 않는다.
- `npm run build`가 화면 스크립트 한 파일이 500kB를 넘는다고 경고한다. 나누지 않았다.

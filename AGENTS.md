# Garlic 에이전트 지침

Garlic은 Java(Spring Boot, MySQL 8.4) 서버, React/Vite 화면, MCP 도구를 한 저장소에서 만든다. 주된 작업 도구는 Cursor이고 pstack 플러그인(`pstack@cursor-plugins`)을 쓴다. 큰 일은 `/pstack:poteto-mode`로 한다.

서버 시험은 `./mvnw -B test`다. JDK 17 이상이 필요하고, 시험이 Docker로 MySQL 8.4를 띄운다. 화면을 바꿨으면 `web/`에서 `npm test`와 `npm run build`를 돌린다. 플러그인, 훅, 교차 리뷰를 바꿨으면 `.github/workflows/test.yml`의 `hooks` 잡과 같은 `node --test`를 돌린다. 플러그인 스킬을 바꿨고 Claude CLI가 있으면 `claude plugin validate ./plugin`도 돌린다.

코드는 기능 폴더에 둔다. 서버는 `src/main/java/garlic/<기능>`, 화면은 `web/src/service/<기능>`이다. 컨트롤러와 도구의 repository import는 `RepositoryImportTest`가 본다. 누가 불렀는지는 도구는 `Caller`, 화면 주소는 `SignedIn`에서 꺼낸다. 에이전트가 넘긴 값으로 사람이나 프로젝트를 정하지 않는다. `/api` 컨트롤러는 `@ApiErrors.Applies`를 붙이고, 그 프로젝트의 자리는 `SeatRepository.requireSeat`로 확인한다.

DB 함정은 세 가지다. 이미 적용된 `migrations/` 파일은 고치지 않고 다음 번호 파일을 더한다. Flyway가 내용이 바뀐 파일을 보면 서버가 뜨지 않는다. 새 테이블은 `migrations/R_app_grants.sql`에 그 테이블의 권한을 더해야 앱 계정이 읽는다. 앱 계정이 고치지 못하는 열에 `@Column(updatable = false)`가 없으면 Hibernate의 UPDATE가 거절된다.

머지, 배포, 적용된 변경 파일 수정, 데이터 삭제는 사람만 한다. 에이전트는 CI와 교차 리뷰가 통과해도 PR을 머지하지 않고 `main`에 푸시하지 않는다. 이 명령을 막는 훅은 Claude Code의 Bash 훅(`.claude/settings.json`)뿐이라 Cursor, Codex, Gemini CLI에서는 돌지 않는다. 규칙은 같다. PR을 올린 뒤 `node .claude/skills/cross-review/review.mjs`로 Gemini, Codex, Claude(`claude-opus-5-5`, 노력 `xhigh`)에게 같은 리뷰를 받아 댓글로 단다. 사람이 머지하려면 Gemini나 Codex 가운데 하나가 성공해야 한다. Claude 리뷰는 같이 돌지만 그 조건에 세지 않는다. 사람 머지는 GitHub 화면이라 이 훅을 타지 않는다.

`main`에 직접 커밋하지 않고 브랜치와 PR로 올린다. Garlic의 `brief`를 부를 때 역할은 고치는 곳으로 정한다. 서버와 `plugin/`은 backend, `web/`은 frontend, `docs/`는 docs, 화면 시안은 design이다. 토큰과 비밀번호는 파일에 적지 않는다. 끝났다고 하기 전에 위에서 해당하는 시험을 돌리고, 돌린 명령과 결과를 남긴다. 확인하지 못한 것은 확인하지 못했다고 적는다. 화면을 눌러 보는 스킬 verify-garlic은 아직 이 트리에 없다(PR #103). Cursor 클라우드 에이전트는 사람이 cursor.com/agents에 Garlic 서버를 더하고 로그인해야 Garlic 도구를 쓴다(`docs/agent-tools.md`). 도구가 없으면 brief 없이 일했다고 PR에 적는다. 사람이 읽는 글은 한국어로 쓴다. 공개 저장소의 첫 화면인 `README.md` 맨 위의 영어 소개만 예외이고, 코드와 저장소에서 확인되는 사실만 적는다.

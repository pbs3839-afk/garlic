# Garlic 에이전트 지침

주된 작업 도구는 Cursor와 Claude Code다. Cursor에서는 pstack 플러그인(`pstack@cursor-plugins`)을 쓰고, 큰 일은 `/pstack:poteto-mode`로 한다.

끝내기 전에 `.github/workflows/test.yml`의 잡과 같은 시험을 돌리고, 돌린 명령과 결과를 남긴다. 확인하지 못한 것은 확인하지 못했다고 적는다. 플러그인 스킬을 바꿨고 Claude CLI가 있으면 `claude plugin validate ./plugin`도 돌린다.

배포와 데이터 삭제는 사람만 한다. 머지는 사람이 하거나, 사람이 그 PR을 짚어 맡겼을 때만 에이전트가 한다. 맡기지 않은 PR은 CI와 교차 리뷰가 통과해도 머지하지 않는다. `main`에는 직접 푸시하지 않는다. 머지와 `main` 푸시를 막는 훅은 Claude Code의 Bash 훅(`.claude/settings.json`)뿐이고, 맡긴 PR의 머지도 막는다. 막히면 돌아가지 않고 사람에게 알린다. 이 훅은 Cursor, Codex, Gemini CLI와 Claude 프로젝트의 클라우드 스레드에서는 돌지 않는다. 규칙은 같다. PR을 올린 뒤 `node .claude/skills/cross-review/review.mjs`를 돌린다. 사람이 머지하려면 다른 회사 리뷰어(Gemini, Codex, Grok) 가운데 하나가 성공해야 한다. Grok은 `grok`이 깔려 있고 `GARLIC_REVIEW_GROK=1`로 켠 컴퓨터에서만 돈다. Claude 리뷰는 그 조건에 세지 않는다. 다만 돌린 다른 회사 리뷰어가 모두 사용량 한도로만 실패했으면 Claude 리뷰를 센다(한도 예외, 리뷰 댓글에 적힌다). Grok의 한도 문장은 아직 몰라서, Grok이 돈 컴퓨터에서는 이 예외가 서지 않는다. 사람 머지는 GitHub 화면이라 이 훅을 타지 않는다.

PR 하나는 한 가지 일만 한다. API 하나 추가, 버튼 하나 연결, 버그 하나 수정 정도다. 제목에 "그리고"가 필요하면 PR을 둘로 나눈다. 사람이 10분 안에 읽고 시험 하나로 "됐다"를 확인할 수 있는 크기로 한다. Garlic 할 일 하나에 PR 하나를 잇고, 큰 일은 할 일부터 나눈다.

`main`에 직접 커밋하지 않고 브랜치와 PR로 올린다. 커밋 작성자와 커미터는 범수(GitHub `pbs3839-afk`)로 하고, `Co-Authored-By: Claude`, `Claude-Session` 같은 AI 표시 줄을 붙이지 않는다. GitHub 기여자 목록에 AI가 나오지 않게 하려는 것이다. Garlic의 `brief`를 부를 때 역할은 고치는 곳으로 정한다. 서버와 `plugin/`은 backend, `web/`은 frontend, `docs/`는 docs, 화면 시안은 design이다. 토큰과 비밀번호는 파일에 적지 않는다. 화면을 눌러 보는 스킬은 `.cursor/skills/verify-garlic`이다. Cursor 클라우드 에이전트는 사람이 cursor.com/agents에 Garlic 서버를 더하고 로그인해야 Garlic 도구를 쓴다(`docs/agent-tools.md`). 도구가 없으면 brief 없이 일했다고 PR에 적는다. 사람이 읽는 글은 한국어로 쓴다. 공개 저장소의 첫 화면인 `README.md` 맨 위의 영어 소개만 예외이고, 코드와 저장소에서 확인되는 사실만 적는다.

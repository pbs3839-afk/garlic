---
name: cross-review
description: PR에 Gemini, Codex, Grok, Claude에게 같은 질문으로 리뷰를 받아 PR 댓글로 단다. 사람이 머지하기 전에 쓴다. Cursor에서는 node .claude/skills/cross-review/review.mjs 를 돌린다. 사람이 맡기지 않은 PR은 에이전트가 머지하지 않는다.
---

# 교차 리뷰

PR을 만든 도구와 다른 회사의 모델에게도 리뷰를 받으려고, 같은 질문을 이 컴퓨터의 Antigravity CLI(`agy`, Gemini), `codex`, `grok`(Grok Build CLI, 깔려 있고 환경 변수 `GARLIC_REVIEW_GROK=1`로 켰을 때만), `claude`(Claude Code)에 보낸다. 모두 읽기 전용으로 돈다. Grok은 `--tools`로 읽기 도구 네 개(read_file, grep, glob, list_dir)만 받고, 도구를 찾아 쓰는 도구(search_tool, use_tool)도 뺀 채 돈다. Claude·Cursor 설정에서 가져오는 MCP, 훅, 지침, 스킬, 에이전트도 끈다. 생각 깊이는 medium이다. 기본값으로는 PR 15 diff에서 15분 안에 끝나지 않았고 medium으로는 약 12분 걸렸다(2026-12-09). 답 앞에 진행 문장이 붙어서, 출력을 streaming-json으로 받아 마지막 도구 호출 뒤의 글만 리뷰로 쓴다. Grok의 macOS 샌드박스는 문서상 읽기 전용을 강제하지 못해서 도구 막기에 기대고, 작업 폴더의 파일을 바로 고치지 않게 임시 폴더에 꺼낸 같은 커밋(git worktree, 저장소 git 훅 없이)에서 돈다. 다만 worktree는 본 저장소의 `.git`(설정, 훅, 브랜치)을 같이 쓰므로 쓰기를 완전히 막지는 못한다. 그래서 막기가 듣는지 확인한 사람만 켠다. Grok Build는 Cursor 계정으로 로그인하고 Claude, GPT, Gemini 모델도 고를 수 있어서 모델을 `grok-4.7`로 정해 Grok 리뷰만 받는다(`grok models`로 확인). 2026-12-09에 임시 저장소에서 파일 지우기, 만들기, 셸 명령을 시켜 보니 모두 막혔고, PR 15 리뷰 뒤에도 임시 폴더에 바뀐 파일이 없었다. 다른 컴퓨터에서 켜는 사람도 `grok inspect`와 한 번 돌리기로 확인한 뒤 `GARLIC_REVIEW_GROK=1`로 켠다. Claude는 `claude-opus-5-5`를 노력 `xhigh`로 쓰고, 읽기 도구(Read, Grep, Glob)만 받고, 훅과 Garlic 도구 없이 돈다. Gemini CLI는 2026-11에 개인 구글 계정 로그인이 막혀 Antigravity로 옮겼다. Antigravity는 plan 모드(`--mode plan`)와 터미널 샌드박스(`--sandbox`)로 돈다. agy 1.5.16은 `--disable-slash-commands`를 같이 주면 "--mode plan has no effect" 경고를 내고 plan 모드를 무시한다고 알려서 그 플래그는 주지 않는다. 뒤 판에서 그 경고가 다시 나오면 종료 코드가 0이어도 리뷰로 세지 않는다. 슬래시 명령은 프롬프트가 `/`로 시작할 때만 펼쳐지는데, 질문은 늘 보통 문장으로 시작한다.

1. PR 브랜치를 푸시하고 CI가 통과한 뒤 `node .claude/skills/cross-review/review.mjs`를 돌린다. 지금 브랜치의 PR에 댓글이 달린다. 다른 PR이면 `--pr <번호>`를 붙인다.
2. 지적마다 코드를 읽어 맞는지 따진다. 맞으면 고쳐서 커밋하고, 커밋이 바뀌었으니 다시 돌린다. 틀리면 PR에 이유를 한 줄로 답한다.
3. 머지는 사람이 하거나, 사람이 그 PR을 짚어 맡겼을 때만 에이전트가 한다. 맡기지 않은 PR은 CI와 교차 리뷰가 통과해도 머지하지 않는다. `.claude/hooks/merge-guard.mjs`는 Claude Code의 Bash 훅(`.claude/settings.json`)에서만 돌고, 맡긴 PR의 `gh pr merge`도 막는다. Cursor, Codex, Gemini CLI와 Claude 프로젝트의 클라우드 스레드에서는 이 훅이 돌지 않는다. 사람이 머지하려면 지금 커밋에 대한 교차 리뷰 댓글이 있고 다른 회사 리뷰어(Gemini, Codex, Grok) 가운데 하나가 성공해야 한다. Grok(Grok Build CLI `grok`)은 고르는 리뷰어라 깔려 있지 않거나 `GARLIC_REVIEW_GROK=1`로 켜지 않았으면 건너뛴다. 사람 머지는 GitHub 화면이라 훅을 타지 않는다. Claude 리뷰는 덧붙이는 리뷰라 혼자 성공해도 그 조건이 되지 않는다. 예외는 하나다. 돌린 다른 회사 리뷰어가 모두 사용량 한도로만 실패했으면 Claude 리뷰를 센다. 한도는 실패 출력의 끝 다섯 줄에 그 리뷰어의 한도 문장(Gemini `error: Individual quota reached`, Codex `ERROR: You’ve hit your usage limit`)이 있을 때만 센다. Grok의 한도 문장은 아직 모른다. 댓글에 "한도 예외"라고 적히고, 한도가 풀리면 다시 돌려 다른 회사 리뷰를 받는 것이 낫다. 답이 "지적 없음" 한 줄이거나 모든 줄이 `[높음|보통|낮음] 파일:줄 - 지적` 모양일 때만 성공으로 센다. 역할을 묻는 답처럼 리뷰가 아닌 답은 실패다.

리뷰어마다 15분 안에 끝나지 않으면 멈추고 실패로 센다. Grok만 40분까지 기다린다. diff가 약 150KB인 PR 16에서 생각 깊이 medium으로도 15분을 넘겼는데, 깊이를 낮추면 리뷰가 얕아져서 시간을 늘렸다.

리뷰어가 실패하면 댓글에 이유와 고치는 방법이 적힌다. Antigravity와 Claude Code 로그인, Codex 모델처럼 계정에 달린 것은 사람이 고친다.

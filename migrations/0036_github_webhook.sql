-- 0036_github_webhook.sql : 프로젝트의 GitHub 웹훅 비밀값 (MySQL 8.4)
-- 저장소 설정의 웹훅이 PR 머지를 알리면 서버가 그 PR이 적힌 맡은 일을 끝낸다(docs/tasks.md "머지로 끝내기").
--
-- github_webhook_secret : GitHub가 본문에 서명할 때 쓰는 비밀값. 서버가 만들고 주인이 설정 화면에서 보고 GitHub에 옮겨 적는다.
--                         NULL이면 웹훅을 받지 않는다. 바꾸거나 지우면 project_history에 target 'project', key '#webhook'으로
--                         켬/끔만 남고 값은 남기지 않는다.

ALTER TABLE projects
  ADD COLUMN github_webhook_secret VARCHAR(64) NULL,
  ADD CONSTRAINT ck_projects_webhook_secret CHECK (github_webhook_secret IS NULL OR CHAR_LENGTH(github_webhook_secret) >= 32);

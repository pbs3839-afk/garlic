-- 0026_project_close.sql : 프로젝트 닫기 (MySQL 8.4)
-- 결정 #35. 주인이 프로젝트를 닫으면 closed_at과 closed_by(닫은 주인의 이 프로젝트 안 이름)를 적는다.
-- 닫힌 프로젝트는 팀원 화면, 도구, 에이전트 토큰에 없는 프로젝트로 보인다. 30일 안에는 주인이 되살린다(두 열을 비운다).
-- 30일이 지난 프로젝트는 사람이 서버 명령으로 지운다. 서버 계정에는 DELETE를 주지 않는다.
-- 닫고 되살린 것은 project_history(target 'project')에 남는다.

ALTER TABLE projects
  ADD COLUMN closed_by VARCHAR(100) NULL,
  ADD COLUMN closed_at BIGINT       NULL,
  ADD CONSTRAINT ck_projects_closed CHECK ((closed_by IS NULL) = (closed_at IS NULL));

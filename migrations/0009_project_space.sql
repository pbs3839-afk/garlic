-- 0009_project_space.sql : 프로젝트에 공간을 잇는다 (MySQL 8.4)
-- 이미 있는 프로젝트(기본 틀과 서버 명령으로 만든 것)는 비워 둔다. 화면에서 만든 프로젝트는 만든 사람의 개인 공간에 든다.

ALTER TABLE projects
  ADD COLUMN space_id BIGINT NULL,
  ADD CONSTRAINT fk_projects_space FOREIGN KEY (space_id) REFERENCES spaces(id);

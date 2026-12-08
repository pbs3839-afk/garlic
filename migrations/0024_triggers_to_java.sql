-- 0024_triggers_to_java.sql : 트리거를 모두 지운다 (MySQL 8.4)
-- 결정 #29(B)와 2026-11-24 주인 결정("꼭 트리거여야 하는 것이 아니면 자바나 DB 제약으로").
-- 상태 순서, 되돌리기 금지, 동시성, 입력 검사는 서버 코드가 저장 전에 거른다.
-- 변경 이력(item_history, task_history, project_history)은 서버 코드가 같은 묶음 안에서 쓴다.
-- 지우기 금지, 고치기 금지, 바뀌면 안 되는 열은 서버 계정의 권한으로 막는다(R_app_grants.sql).
-- 이력 표에는 서버 계정에 SELECT와 INSERT만 준다. 이력을 고치거나 지우지 못한다.
-- project_people_after_update(자리를 빼면 그 사람의 에이전트 연결을 끊는다)는 People.leave로 옮겼다.

DROP TRIGGER IF EXISTS agent_clients_before_update;
DROP TRIGGER IF EXISTS agent_clients_no_delete;
DROP TRIGGER IF EXISTS agent_logins_before_insert;
DROP TRIGGER IF EXISTS agent_logins_before_update;
DROP TRIGGER IF EXISTS agent_logins_no_delete;
DROP TRIGGER IF EXISTS invites_before_insert;
DROP TRIGGER IF EXISTS invites_before_update;
DROP TRIGGER IF EXISTS invites_no_delete;
DROP TRIGGER IF EXISTS history_no_update;
DROP TRIGGER IF EXISTS history_no_delete;
DROP TRIGGER IF EXISTS items_before_insert;
DROP TRIGGER IF EXISTS items_before_update;
DROP TRIGGER IF EXISTS items_no_delete;
DROP TRIGGER IF EXISTS items_history_insert;
DROP TRIGGER IF EXISTS items_history_update;
DROP TRIGGER IF EXISTS kinds_no_delete;
DROP TRIGGER IF EXISTS kinds_history_insert;
DROP TRIGGER IF EXISTS kinds_history_update;
DROP TRIGGER IF EXISTS login_sessions_before_update;
DROP TRIGGER IF EXISTS members_before_insert;
DROP TRIGGER IF EXISTS members_before_update;
DROP TRIGGER IF EXISTS members_no_delete;
DROP TRIGGER IF EXISTS project_history_no_update;
DROP TRIGGER IF EXISTS project_history_no_delete;
DROP TRIGGER IF EXISTS project_people_before_insert;
DROP TRIGGER IF EXISTS project_people_before_update;
DROP TRIGGER IF EXISTS project_people_no_delete;
DROP TRIGGER IF EXISTS project_people_after_update;
DROP TRIGGER IF EXISTS projects_before_update;
DROP TRIGGER IF EXISTS projects_no_delete;
DROP TRIGGER IF EXISTS projects_history_update;
DROP TRIGGER IF EXISTS roles_no_delete;
DROP TRIGGER IF EXISTS roles_history_insert;
DROP TRIGGER IF EXISTS roles_history_update;
DROP TRIGGER IF EXISTS spaces_before_update;
DROP TRIGGER IF EXISTS spaces_no_delete;
DROP TRIGGER IF EXISTS task_history_no_update;
DROP TRIGGER IF EXISTS task_history_no_delete;
DROP TRIGGER IF EXISTS tasks_before_insert;
DROP TRIGGER IF EXISTS tasks_before_update;
DROP TRIGGER IF EXISTS tasks_no_delete;
DROP TRIGGER IF EXISTS tasks_history_insert;
DROP TRIGGER IF EXISTS tasks_history_update;
DROP TRIGGER IF EXISTS users_before_update;
DROP TRIGGER IF EXISTS users_no_delete;
DROP TRIGGER IF EXISTS claim_areas_before_insert;
DROP TRIGGER IF EXISTS claim_areas_no_update;
DROP TRIGGER IF EXISTS claim_areas_no_delete;
DROP TRIGGER IF EXISTS claims_before_insert;
DROP TRIGGER IF EXISTS claims_before_update;
DROP TRIGGER IF EXISTS claims_no_delete;
DROP TRIGGER IF EXISTS log_items_no_update;
DROP TRIGGER IF EXISTS log_items_no_delete;
DROP TRIGGER IF EXISTS logs_no_update;
DROP TRIGGER IF EXISTS logs_no_delete;

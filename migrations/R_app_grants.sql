-- 서버 계정(garlic_app)이 쓰는 권한. 서버 계정은 역할 garlic_app_role을 받아 이 권한만 쓴다(결정 #29).
--
-- 지우기 금지, 고치기 금지, 바뀌면 안 되는 열은 트리거 대신 이 권한으로 막는다.
--   지우기: item_roles와 user_google_accounts 말고는 DELETE를 주지 않는다.
--   고치기: 이력과 작업 기록처럼 쓰고 끝나는 표, 계정의 구글 연결(user_google_accounts)에는 UPDATE를 주지 않는다.
--   바뀌면 안 되는 열(번호, 프로젝트, 만든 사람, 만든 때, 토큰 해시 같은 것): UPDATE를 열 단위로 주고 그 열은 뺀다.
-- 변경 파일의 적용 기록(flyway_schema_history)에는 아무 권한도 주지 않는다.
-- 이력 표(item_history, task_history, project_history)에는 SELECT와 INSERT만 준다. 이력은 서버 코드가 쓰고, 한 번 쓴 줄은
-- 고치거나 지우지 못한다. DB에는 트리거가 없다(0024).
--
-- 이 파일은 내용이 바뀌면 Flyway가 번호 붙은 변경 파일 뒤에 다시 돌린다. 표마다 권한을 먼저 거두고 다시 준다.
-- 새 테이블을 만들면 그 테이블의 줄을 여기에 더한다. 빠뜨리면 서버가 그 테이블을 읽지 못한다.
-- 역할은 관리자가 만든다(scripts/db_accounts.sql). 이 파일을 돌리는 계정은 garlic.*에 GRANT OPTION이 있어야 한다.
-- 백업을 다른 MySQL에 되살렸으면 이 파일을 garlic_migrate로 한 번 돌린다. 권한은 백업 파일에 들어 있지 않다.

REVOKE IF EXISTS SELECT, INSERT, UPDATE, DELETE ON agent_clients FROM 'garlic_app_role';
GRANT SELECT, INSERT, UPDATE (last_used_at) ON agent_clients TO 'garlic_app_role';

REVOKE IF EXISTS SELECT, INSERT, UPDATE, DELETE ON agent_logins FROM 'garlic_app_role';
GRANT SELECT, INSERT, UPDATE (access_hash, access_expires_at, refresh_hash, refresh_expires_at, prev_refresh_hash,
  rotated_at, last_used_at, revoked_at, revoked_by, revoke_reason) ON agent_logins TO 'garlic_app_role';

REVOKE IF EXISTS SELECT, INSERT, UPDATE, DELETE ON invites FROM 'garlic_app_role';
-- 메일은 탈퇴할 때 비운다(0039).
GRANT SELECT, INSERT, UPDATE (email, status, ended_at, ended_by_user) ON invites TO 'garlic_app_role';

REVOKE IF EXISTS SELECT, INSERT, UPDATE, DELETE ON item_history FROM 'garlic_app_role';
GRANT SELECT, INSERT ON item_history TO 'garlic_app_role';

-- 항목의 역할 연결은 통째로 지우고 다시 넣어 바꾼다.
REVOKE IF EXISTS SELECT, INSERT, UPDATE, DELETE ON item_roles FROM 'garlic_app_role';
GRANT SELECT, INSERT, DELETE ON item_roles TO 'garlic_app_role';

REVOKE IF EXISTS SELECT, INSERT, UPDATE, DELETE ON items FROM 'garlic_app_role';
GRANT SELECT, INSERT, UPDATE (title, summary, body, reason, status, approved_by, approved_at, replaced_by,
  updated_at, updated_by, updated_via, guard_kind, guard_check) ON items TO 'garlic_app_role';

REVOKE IF EXISTS SELECT, INSERT, UPDATE, DELETE ON kinds FROM 'garlic_app_role';
GRANT SELECT, INSERT, UPDATE (label, needs_approval, needs_reason, is_setting, active, updated_by, updated_at)
  ON kinds TO 'garlic_app_role';

REVOKE IF EXISTS SELECT, INSERT, UPDATE, DELETE ON login_sessions FROM 'garlic_app_role';
GRANT SELECT, INSERT, UPDATE (ended_at) ON login_sessions TO 'garlic_app_role';

REVOKE IF EXISTS SELECT, INSERT, UPDATE, DELETE ON members FROM 'garlic_app_role';
GRANT SELECT, INSERT, UPDATE (status, revoked_by, revoked_at, user_id, last_used_at) ON members TO 'garlic_app_role';

REVOKE IF EXISTS SELECT, INSERT, UPDATE, DELETE ON project_history FROM 'garlic_app_role';
GRANT SELECT, INSERT ON project_history TO 'garlic_app_role';

REVOKE IF EXISTS SELECT, INSERT, UPDATE, DELETE ON project_people FROM 'garlic_app_role';
GRANT SELECT, INSERT, UPDATE (role, status, updated_by, updated_at) ON project_people TO 'garlic_app_role';

REVOKE IF EXISTS SELECT, INSERT, UPDATE, DELETE ON projects FROM 'garlic_app_role';
GRANT SELECT, INSERT, UPDATE (label, space_id, updated_by, updated_at, closed_by, closed_at, repos, part_paths, github_webhook_secret) ON projects TO 'garlic_app_role';

REVOKE IF EXISTS SELECT, INSERT, UPDATE, DELETE ON roles FROM 'garlic_app_role';
GRANT SELECT, INSERT, UPDATE (label, active, for_all, suggest_skills, updated_by, updated_at) ON roles TO 'garlic_app_role';

-- 스킬 추천 기록과 바깥으로 보낸 검색어는 쓰고 끝난다(0033).
REVOKE IF EXISTS SELECT, INSERT, UPDATE, DELETE ON setting_recommendations FROM 'garlic_app_role';
GRANT SELECT, INSERT ON setting_recommendations TO 'garlic_app_role';

REVOKE IF EXISTS SELECT, INSERT, UPDATE, DELETE ON setting_groups FROM 'garlic_app_role';
GRANT SELECT, INSERT, UPDATE (label, pick, updated_by, updated_at) ON setting_groups TO 'garlic_app_role';

REVOKE IF EXISTS SELECT, INSERT, UPDATE, DELETE ON setting_options FROM 'garlic_app_role';
GRANT SELECT, INSERT, UPDATE (mode, group_id, updated_by, updated_at) ON setting_options TO 'garlic_app_role';

-- 고른 세팅은 풀어도 줄을 지우지 않고 picked만 바꾼다.
REVOKE IF EXISTS SELECT, INSERT, UPDATE, DELETE ON setting_picks FROM 'garlic_app_role';
GRANT SELECT, INSERT, UPDATE (picked, updated_via, updated_at) ON setting_picks TO 'garlic_app_role';

REVOKE IF EXISTS SELECT, INSERT, UPDATE, DELETE ON setting_watches FROM 'garlic_app_role';
GRANT SELECT, INSERT, UPDATE (owner, repo, pinned, latest, notes_url, outcome, checked_at, detail)
  ON setting_watches TO 'garlic_app_role';

REVOKE IF EXISTS SELECT, INSERT, UPDATE, DELETE ON skill_searches FROM 'garlic_app_role';
GRANT SELECT, INSERT ON skill_searches TO 'garlic_app_role';

REVOKE IF EXISTS SELECT, INSERT, UPDATE, DELETE ON spaces FROM 'garlic_app_role';
GRANT SELECT, INSERT, UPDATE (name) ON spaces TO 'garlic_app_role';

REVOKE IF EXISTS SELECT, INSERT, UPDATE, DELETE ON task_history FROM 'garlic_app_role';
GRANT SELECT, INSERT ON task_history TO 'garlic_app_role';

REVOKE IF EXISTS SELECT, INSERT, UPDATE, DELETE ON tasks FROM 'garlic_app_role';
-- 할 일의 제목, 본문, 파트는 만든 뒤 바꾸는 기능이 없다. 바꾸게 되면 그때 여기에 열을 더한다.
GRANT SELECT, INSERT, UPDATE (start_on, due_on, status, assignee, taken_at, taken_tool,
  updated_by, updated_at, closed_by, closed_at) ON tasks TO 'garlic_app_role';

REVOKE IF EXISTS SELECT, INSERT, UPDATE, DELETE ON user_google_accounts FROM 'garlic_app_role';
GRANT SELECT, INSERT, DELETE ON user_google_accounts TO 'garlic_app_role';

REVOKE IF EXISTS SELECT, INSERT, UPDATE, DELETE ON users FROM 'garlic_app_role';
GRANT SELECT, INSERT, UPDATE (email, name, updated_at) ON users TO 'garlic_app_role';

REVOKE IF EXISTS SELECT, INSERT, UPDATE, DELETE ON work_claim_areas FROM 'garlic_app_role';
GRANT SELECT, INSERT ON work_claim_areas TO 'garlic_app_role';

REVOKE IF EXISTS SELECT, INSERT, UPDATE, DELETE ON work_claims FROM 'garlic_app_role';
-- 작업 중 표시는 등록한 뒤 할 일 연결, 만료 늘리기, 풀기만 한다. 파트, 도구, 요약은 바꾸지 않는다.
GRANT SELECT, INSERT, UPDATE (task_id, status, expires_at, released_at, released_by, release_reason, log_id)
  ON work_claims TO 'garlic_app_role';

REVOKE IF EXISTS SELECT, INSERT, UPDATE, DELETE ON work_log_items FROM 'garlic_app_role';
GRANT SELECT, INSERT ON work_log_items TO 'garlic_app_role';

REVOKE IF EXISTS SELECT, INSERT, UPDATE, DELETE ON work_logs FROM 'garlic_app_role';
GRANT SELECT, INSERT ON work_logs TO 'garlic_app_role';

-- 0025_drop_input_checks.sql : 입력 검사용 CHECK를 지운다 (MySQL 8.4)
-- 결정 #29(B). 글자 길이, 빈칸, 모양, 기한 같은 입력 검사는 서버 코드(Inputs, *Rules, 도구)가 저장 전에 거른다.
-- 키, 값 목록, 줄 안의 짝 맞추기 같은 데이터 모양 CHECK는 남긴다.
-- 주인 초대와 초대 이름은 서버 명령만 적는다는 CHECK 둘(ck_invites_owner_by_server, ck_invites_name_by_server)도 남긴다.

ALTER TABLE spaces DROP CHECK ck_spaces_name;
ALTER TABLE items DROP CHECK ck_items_title;
ALTER TABLE items DROP CHECK ck_items_summary;
ALTER TABLE work_logs DROP CHECK ck_work_logs_summary;
ALTER TABLE work_logs DROP CHECK ck_work_logs_changed;
ALTER TABLE work_logs DROP CHECK ck_work_logs_tool;
ALTER TABLE work_claims DROP CHECK ck_claims_branch;
ALTER TABLE work_claims DROP CHECK ck_claims_summary;
ALTER TABLE work_claims DROP CHECK ck_claims_tool;
ALTER TABLE work_claim_areas DROP CHECK ck_claim_areas_path;
ALTER TABLE members DROP CHECK ck_members_name;
ALTER TABLE members DROP CHECK ck_members_label;
ALTER TABLE users DROP CHECK ck_users_sub;
ALTER TABLE users DROP CHECK ck_users_email;
ALTER TABLE users DROP CHECK ck_users_name;
ALTER TABLE login_sessions DROP CHECK ck_login_sessions_life;
ALTER TABLE project_people DROP CHECK ck_project_people_name;
ALTER TABLE invites DROP CHECK ck_invites_email;
ALTER TABLE invites DROP CHECK ck_invites_life;
ALTER TABLE tasks DROP CHECK ck_tasks_title;
ALTER TABLE tasks DROP CHECK ck_tasks_body;
ALTER TABLE tasks DROP CHECK ck_tasks_created_tool;
ALTER TABLE tasks DROP CHECK ck_tasks_taken_tool;
ALTER TABLE agent_clients DROP CHECK ck_agent_clients_name;
ALTER TABLE agent_clients DROP CHECK ck_agent_clients_redirects;
ALTER TABLE agent_logins DROP CHECK ck_agent_logins_life;
ALTER TABLE agent_logins DROP CHECK ck_agent_logins_access;
ALTER TABLE agent_logins DROP CHECK ck_agent_logins_refresh;

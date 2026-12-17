-- 0037_daily_limit_indexes.sql : 하루 한도를 세는 쿼리에 맞는 인덱스 (MySQL 8.4)
--
-- 항목, 할 일, 작업 중 표시, 작업 기록을 넣을 때마다 "이 프로젝트에서 since 뒤에 만든 수"를 센다(DailyLimits).
-- 맞는 인덱스가 없어 프로젝트의 줄을 모두 훑었다. (project, created_at)으로 세면 인덱스만 읽는다.
-- 가입 한도는 프로젝트 없이 users.created_at만 센다.

ALTER TABLE items ADD KEY idx_items_created (project, created_at);
ALTER TABLE tasks ADD KEY idx_tasks_created (project, created_at);
ALTER TABLE work_claims ADD KEY idx_claims_created (project, created_at);
ALTER TABLE work_logs ADD KEY idx_logs_created (project, created_at);
ALTER TABLE users ADD KEY idx_users_created (created_at);

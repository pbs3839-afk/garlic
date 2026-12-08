-- 0018_log_task.sql : 작업 기록을 할 일에 붙인다 (MySQL 8.4)
-- 에이전트가 log_work에 task_id를 적으면 그 기록이 할 일에 붙어 보인다. 할 일을 끝내지는 않는다.
-- 끝내기는 사람이 화면에서 누른다(2026-11-18에 사람이 정했다. docs/tasks.md).
-- 같은 프로젝트의 할 일만 가리킨다(외래 키). 끝난 일에도 붙일 수 있다. 끝낸 뒤 남기는 기록이 있어서다.
-- 작업 기록은 고치지 못하므로(logs_no_update) 이 값도 처음 넣을 때만 정해진다.

ALTER TABLE work_logs
  ADD COLUMN task_id BIGINT NULL AFTER pr,
  ADD KEY idx_logs_task (task_id),
  ADD CONSTRAINT fk_work_logs_task FOREIGN KEY (task_id, project) REFERENCES tasks(id, project);

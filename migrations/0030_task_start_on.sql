-- 0030_task_start_on.sql : 할 일에 시작일을 더한다 (MySQL 8.4)
-- 할 일 #68(2026-12-08 주인 확인). 할 일을 "시작일~마감" 기간으로 두고, 만든 뒤에도 두 날짜를 고친다.
-- start_on 은 due_on 처럼 날짜(DATE)이고 비워도 된다. 시작일이 마감보다 늦지 않은지는 서버 코드(TaskDates)가 거른다(결정 #29 B).
-- 목록은 마감이 가까운 일부터 보이므로 (project, due_on) 색인을 같이 둔다.

ALTER TABLE tasks
  ADD COLUMN start_on DATE NULL AFTER role,
  ADD KEY idx_tasks_due (project, due_on);

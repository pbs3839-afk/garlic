-- 0023_task_tools.sql : 할 일에 만든 도구와 가져간 도구를 남긴다 (MySQL 8.4)
-- 결정 항목 #8. create_task와 take_task가 남기는 줄에 MCP 세션의 clientInfo.name을 다듬은 이름을 적는다(0021과 같은 값).
-- 보여 주기용이다. 누가 만들고 맡았는지는 지금처럼 created_by와 assignee(토큰의 주인)가 정한다.
--
-- created_tool : create_task로 만든 일을 만든 프로그램. 화면에서 사람이 만든 일(created_via = human)은 NULL이다.
-- taken_tool   : take_task로 가져간 프로그램. 화면에서 사람이 가져가면 NULL이고, 내려놓으면 담당과 같이 NULL로 돌아간다.
-- 이 파일 전에 만들거나 가져간 일은 NULL이다(도구를 모름).
--
-- 만든 것은 바꾸지 않는다는 규칙(0016의 tasks_before_update)에 created_tool을 더하고, 같은 담당이 이어지는 동안
-- taken_tool도 taken_at처럼 그대로 둔다. 그래서 트리거 tasks_before_update를 지우고 0016의 내용에 이 둘을 더해 다시 만든다.

ALTER TABLE tasks
  ADD COLUMN created_tool VARCHAR(40) NULL AFTER created_via,
  ADD COLUMN taken_tool VARCHAR(40) NULL AFTER taken_at,
  ADD CONSTRAINT ck_tasks_created_tool CHECK (created_tool IS NULL
    OR (created_via = 'agent' AND CHAR_LENGTH(created_tool) BETWEEN 1 AND 40 AND created_tool = TRIM(created_tool))),
  ADD CONSTRAINT ck_tasks_taken_tool CHECK (taken_tool IS NULL
    OR (assignee IS NOT NULL AND CHAR_LENGTH(taken_tool) BETWEEN 1 AND 40 AND taken_tool = TRIM(taken_tool)));

DROP TRIGGER tasks_before_update;

DELIMITER $$

CREATE TRIGGER tasks_before_update BEFORE UPDATE ON tasks FOR EACH ROW
BEGIN
  -- 끝났거나 취소한 일은 그대로 둔다. 다시 할 일이면 새로 만든다.
  IF OLD.status IN ('done','dropped') THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'closed tasks stay closed; create a new task';
  END IF;
  -- 누가 어느 프로젝트에 언제 무엇으로 만들었는지는 바꾸지 않는다.
  IF NEW.id <> OLD.id OR NEW.project <> OLD.project OR NEW.created_by <> OLD.created_by
     OR NEW.created_via <> OLD.created_via OR NEW.created_at <> OLD.created_at
     OR NOT (NEW.created_tool <=> OLD.created_tool) THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'task creator cannot change';
  END IF;
  IF NEW.updated_at < OLD.updated_at THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'updated_at cannot go back';
  END IF;
  -- 남이 맡은 일을 바로 가져오지 못한다. 담당자가 내려놓거나 주인, 승인자가 담당을 푼 뒤(open) 가져간다.
  IF OLD.assignee IS NOT NULL AND NEW.assignee IS NOT NULL AND NEW.assignee <> OLD.assignee THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'task is taken by someone else; release it first';
  END IF;
  -- 같은 담당이 이어지면 가져간 시각과 가져간 도구도 그대로다.
  IF OLD.assignee IS NOT NULL AND NEW.assignee = OLD.assignee
     AND (NOT (NEW.taken_at <=> OLD.taken_at) OR NOT (NEW.taken_tool <=> OLD.taken_tool)) THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'taken_at and taken_tool stay while the assignee stays';
  END IF;
  -- 새로 가져가는 사람은 지금 이 프로젝트에 들어와 있어야 한다.
  IF NEW.assignee IS NOT NULL AND NOT (OLD.assignee <=> NEW.assignee)
     AND NOT EXISTS (SELECT 1 FROM project_people p WHERE p.project = NEW.project AND p.name = NEW.assignee
                     AND p.status = 'active') THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'only an active person of the project can take a task';
  END IF;
END$$

DELIMITER ;

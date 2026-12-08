-- 0017_claim_task.sql : 작업 중 표시를 할 일에 잇는다 (MySQL 8.4)
-- 에이전트가 claim_area에 task_id를 적으면 "지금 고치는 곳"과 할 일이 이어져 보인다(docs/tasks.md).
-- 표시는 지금처럼 짧게(길어야 24시간) 두고, 담당은 tasks에 따로 둔다.
--
-- 규칙(2026-11-18에 사람이 정했다): 표시를 건 사람이 지금 맡은(taken) 일에만 잇는다. 끝났거나 취소한 일, 남이 맡은 일,
-- 아무도 맡지 않은 일은 받지 않는다. 비우면 지금과 같다.
-- 이 규칙은 표시를 넣을 때와 나중에 잇을 때 본다. 이은 뒤 할 일이 끝나거나 담당이 바뀌어도 이미 건 표시는 그대로 둔다.
-- 표시는 짧게 살고 곧 풀린다.
--
-- 트리거 둘(claims_before_insert, claims_before_update)을 지우고 0002의 내용에 할 일 확인을 더해 다시 만든다.

ALTER TABLE work_claims
  ADD COLUMN task_id BIGINT NULL AFTER summary,
  ADD KEY idx_claims_task (task_id),
  ADD CONSTRAINT fk_claims_task FOREIGN KEY (task_id, project) REFERENCES tasks(id, project);

DROP TRIGGER claims_before_insert;
DROP TRIGGER claims_before_update;

DELIMITER $$

-- 표시 하나는 만든 뒤 24시간까지만 산다. 더 필요하면 해제하고 다시 등록한다. (임시 값)
CREATE TRIGGER claims_before_insert BEFORE INSERT ON work_claims FOR EACH ROW
BEGIN
  IF NEW.expires_at - NEW.created_at > 86400000 THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'a claim lives at most 24 hours; release and claim again';
  END IF;
  IF NEW.task_id IS NOT NULL
     AND NOT EXISTS (SELECT 1 FROM tasks t WHERE t.id = NEW.task_id AND t.project = NEW.project
                     AND t.status = 'taken' AND t.assignee = NEW.author) THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'a claim links only to a task its author has taken';
  END IF;
END$$

CREATE TRIGGER claims_before_update BEFORE UPDATE ON work_claims FOR EACH ROW
BEGIN
  -- 해제된 표시는 바꾸지 않는다. 다시 일하려면 새로 등록한다.
  IF OLD.status = 'released' THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'released claims stay released; claim again';
  END IF;
  -- 누구의 어느 브랜치 표시인지는 바꾸지 않는다.
  IF NEW.id <> OLD.id OR NEW.project <> OLD.project OR NEW.author <> OLD.author
     OR NEW.branch <> OLD.branch OR NEW.created_at <> OLD.created_at THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'claim owner and branch cannot change';
  END IF;
  -- 만료된 표시는 연장하지 않는다. 그 사이 남이 등록했을 수 있다.
  IF NEW.expires_at <> OLD.expires_at AND OLD.expires_at <= UNIX_TIMESTAMP() * 1000 THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'expired claims cannot be extended; claim again';
  END IF;
  IF NEW.expires_at - OLD.created_at > 86400000 THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'a claim lives at most 24 hours; release and claim again';
  END IF;
  -- 잇는 할 일은 비어 있을 때 한 번만 정한다. 다른 일로 바꾸려면 풀고 다시 등록한다.
  IF OLD.task_id IS NOT NULL AND NOT (NEW.task_id <=> OLD.task_id) THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'a claim keeps its task; release and claim again';
  END IF;
  IF OLD.task_id IS NULL AND NEW.task_id IS NOT NULL
     AND NOT EXISTS (SELECT 1 FROM tasks t WHERE t.id = NEW.task_id AND t.project = NEW.project
                     AND t.status = 'taken' AND t.assignee = NEW.author) THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'a claim links only to a task its author has taken';
  END IF;
END$$

DELIMITER ;

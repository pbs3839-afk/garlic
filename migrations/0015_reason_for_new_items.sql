-- 0015_reason_for_new_items.sql : 분류의 "이유 필요"는 켠 뒤 새로 들어오는 항목에만 적용한다 (MySQL 8.4)
-- 지금까지는 항목을 바꿀 때마다 그 분류의 이유 필요를 다시 봤다. 그래서 이유 없는 항목이 있는 분류에서 이유 필요를 켜면
-- 그 항목들은 승인, 반려, 폐기가 모두 막혔다. 이유를 고치는 화면이나 도구는 없다.
-- 바뀐 뒤: 바꿀 때는 이유가 있던 항목에서 이유를 지우는 것만 막는다. 2026-11-18에 사람이 정했다(Garlic 항목 #1).
-- 이유 확인 말고는 0001의 items_before_update와 같다. MySQL은 트리거를 고치지 못해서 지우고 다시 만든다.

DROP TRIGGER items_before_update;

DELIMITER $$

CREATE TRIGGER items_before_update BEFORE UPDATE ON items FOR EACH ROW
BEGIN
  DECLARE v_needs_approval INT DEFAULT NULL;
  DECLARE v_needs_reason INT DEFAULT NULL;

  -- 바꿀 때마다 시각을 올린다. 누가 바꿨는지 빠뜨리지 않게 하려는 것이다.
  IF NEW.updated_at <= OLD.updated_at THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'every change sets updated_at, updated_by, updated_via';
  END IF;
  -- 누가 언제 어떤 종류로 만들었는지는 바꾸지 않는다.
  IF NEW.id <> OLD.id OR NEW.project <> OLD.project OR NEW.kind <> OLD.kind OR NEW.author <> OLD.author
     OR NEW.via <> OLD.via OR NEW.created_at <> OLD.created_at THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'project, kind, author and created_at cannot change';
  END IF;
  -- 상태가 거꾸로 가지 않는다.
  IF OLD.status = 'retired' AND NEW.status <> 'retired' THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'retired items stay retired';
  END IF;
  IF OLD.status = 'valid' AND NEW.status = 'review' THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'valid items cannot go back to review';
  END IF;
  -- 대체는 한 번만 일어난다.
  IF NOT (NEW.replaces <=> OLD.replaces) THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'replaces cannot change; add a new proposal';
  END IF;
  IF OLD.replaced_by IS NOT NULL AND NOT (NEW.replaced_by <=> OLD.replaced_by) THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'an item is replaced only once';
  END IF;
  IF NEW.replaced_by IS NOT NULL AND NEW.replaced_by = NEW.id THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'an item cannot replace itself';
  END IF;
  -- 대체 제안을 승인하려면 옛 항목을 먼저 폐기해 이 제안에 연결한다. 둘을 한 묶음으로 보낸다.
  IF OLD.status = 'review' AND NEW.status = 'valid' AND OLD.replaces IS NOT NULL
     AND NOT EXISTS (SELECT 1 FROM items o
                     WHERE o.id = OLD.replaces AND o.status = 'retired' AND o.replaced_by = OLD.id) THEN
    SIGNAL SQLSTATE '45000'
      SET MESSAGE_TEXT = 'retire the replaced item first; if it was already replaced, review the proposal again';
  END IF;

  SELECT needs_approval, needs_reason INTO v_needs_approval, v_needs_reason
    FROM kinds WHERE project = OLD.project AND `key` = OLD.kind;
  -- 승인이 필요한 종류는 사람만 상태를 바꾼다.
  IF NEW.status <> OLD.status AND v_needs_approval = 1 AND NEW.updated_via <> 'human' THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'only a human changes the status of this kind';
  END IF;
  IF NEW.status = 'valid' AND OLD.status <> 'valid' AND v_needs_approval = 1 AND NEW.approved_by IS NULL THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'approval needs approved_by';
  END IF;
  -- 이유가 필수인 종류에서는 있던 이유를 지우지 못한다. 이유 없이 들어 있던 항목은 그대로 바꿀 수 있다.
  -- 넣을 때의 확인(items_before_insert)은 그대로다.
  IF v_needs_reason = 1 AND CHAR_LENGTH(TRIM(IFNULL(NEW.reason, ''))) = 0
     AND CHAR_LENGTH(TRIM(IFNULL(OLD.reason, ''))) > 0 THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'this kind needs a reason; do not remove it';
  END IF;
  -- 에이전트는 항목 내용을 고치지 못하고, 자기 주인이 만든 항목만 폐기한다.
  IF NEW.updated_via = 'agent'
     AND (NEW.title <> OLD.title OR NEW.summary <> OLD.summary OR NEW.body <> OLD.body
          OR IFNULL(NEW.reason, '') <> IFNULL(OLD.reason, '')) THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'agents do not edit items; add a new item instead';
  END IF;
  IF NEW.status = 'retired' AND OLD.status <> 'retired'
     AND NEW.updated_via = 'agent' AND NEW.updated_by <> OLD.author THEN
    SIGNAL SQLSTATE '45000'
      SET MESSAGE_TEXT = 'agents retire only items their owner wrote; propose a replacement';
  END IF;
END$$

DELIMITER ;

-- 0010_members_link.sql : 토큰을 로그인한 사람에게 잇는다 (MySQL 8.4)
-- user_id      : 이 토큰을 가진 사람(users). 화면에서 발급한 토큰은 처음부터 있다. 옛 토큰은 비어 있다가 주인이 옮겨 올 때 한 번 채운다.
-- label        : 사람이 붙인 이름표. 예: 집 노트북
-- last_used_at : 에이전트가 이 토큰으로 마지막으로 서버를 부른 때. 서버가 1분에 한 번만 고친다.

ALTER TABLE members
  ADD COLUMN user_id BIGINT NULL,
  ADD COLUMN label VARCHAR(40) NULL,
  ADD COLUMN last_used_at BIGINT NULL,
  ADD CONSTRAINT ck_members_label CHECK (label IS NULL OR (CHAR_LENGTH(label) BETWEEN 1 AND 40 AND label = TRIM(label))),
  ADD CONSTRAINT ck_members_last_used CHECK (last_used_at IS NULL OR last_used_at >= created_at),
  ADD CONSTRAINT fk_members_user FOREIGN KEY (user_id) REFERENCES users(id);

-- 바뀌는 규칙에 user_id, label, last_used_at을 넣는다. MySQL은 트리거를 고치지 못해서 지우고 다시 만든다.
DROP TRIGGER members_before_update;

DELIMITER $$

CREATE TRIGGER members_before_update BEFORE UPDATE ON members FOR EACH ROW
BEGIN
  -- 폐기한 토큰은 되살리지 않는다. 비어 있던 사람(user_id)을 한 번 채우는 것만 받는다. 옛 기록을 그 사람에게 잇는 일이다.
  IF OLD.status = 'revoked' AND NOT (OLD.user_id IS NULL AND NEW.user_id IS NOT NULL AND NEW.status = 'revoked'
       AND NEW.revoked_at <=> OLD.revoked_at AND NEW.revoked_by <=> OLD.revoked_by
       AND NEW.last_used_at <=> OLD.last_used_at) THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'revoked tokens stay revoked; issue a new one';
  END IF;
  -- 누구의 어떤 토큰인지, 누가 언제 발급했는지는 바꾸지 않는다. 주인을 바꿀 때도 줄을 고치지 않고 새로 발급한다.
  IF NEW.id <> OLD.id OR NEW.project <> OLD.project OR NEW.name <> OLD.name OR NEW.kind <> OLD.kind
     OR NEW.token_hash <> OLD.token_hash OR NEW.created_by <> OLD.created_by
     OR NEW.created_at <> OLD.created_at OR NOT (NEW.label <=> OLD.label) THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'a token row changes only by being revoked';
  END IF;
  -- 한 번 이은 사람은 바꾸지 않는다.
  IF OLD.user_id IS NOT NULL AND NOT (NEW.user_id <=> OLD.user_id) THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'a token keeps the person it was linked to';
  END IF;
END$$

DELIMITER ;

-- 0007_login_sessions.sql : 로그인 세션 (MySQL 8.4)
-- 줄 하나가 로그인 한 번이다. 브라우저에는 무작위 값을 쿠키로 주고, 여기에는 그 값의 해시(SHA-256, 16진수 64자)만 둔다.
-- DB나 백업이 새도 남의 세션으로 들어올 수 없다. 로그아웃하면 ended_at을 적고, 그 뒤로는 되살리지 않는다.

CREATE TABLE login_sessions (
  id          BIGINT   NOT NULL AUTO_INCREMENT,
  user_id     BIGINT   NOT NULL,
  token_hash  CHAR(64) NOT NULL,
  created_at  BIGINT   NOT NULL,
  expires_at  BIGINT   NOT NULL,
  ended_at    BIGINT,
  PRIMARY KEY (id),
  UNIQUE KEY uq_login_sessions_token (token_hash),
  KEY idx_login_sessions_user (user_id),
  CONSTRAINT ck_login_sessions_hash CHECK (REGEXP_LIKE(token_hash, '^[0-9a-f]{64}$')),
  -- 세션은 길어도 30일이다. 서버가 정한 기한(기본 7일)이 이보다 길어도 DB가 받지 않는다.
  CONSTRAINT ck_login_sessions_life CHECK (expires_at > created_at AND expires_at - created_at <= 30 * 24 * 3600 * 1000),
  CONSTRAINT ck_login_sessions_ended CHECK (ended_at IS NULL OR ended_at >= created_at),
  CONSTRAINT fk_login_sessions_user FOREIGN KEY (user_id) REFERENCES users(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_bin;

DELIMITER $$

-- 끝난 세션은 되살리지 않고, 누구의 어떤 세션인지와 기한은 바꾸지 않는다. 바뀔 수 있는 것은 ended_at을 한 번 적는 것뿐이다.
CREATE TRIGGER login_sessions_before_update BEFORE UPDATE ON login_sessions FOR EACH ROW
BEGIN
  IF OLD.ended_at IS NOT NULL THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'an ended session stays ended';
  END IF;
  IF NEW.id <> OLD.id OR NEW.user_id <> OLD.user_id OR NEW.token_hash <> OLD.token_hash
     OR NEW.created_at <> OLD.created_at OR NEW.expires_at <> OLD.expires_at THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'a session changes only by ending';
  END IF;
END$$

DELIMITER ;

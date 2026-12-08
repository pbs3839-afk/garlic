-- 0006_users.sql : 구글 계정으로 들어오는 사람 (MySQL 8.4)
-- 줄 하나가 구글 계정 하나다. 구글이 정한 사람 번호(sub)로 찾는다. 메일은 바뀔 수 있어서 열쇠로 쓰지 않는다.
-- 메일은 구글이 확인한 것(email_verified)만 들어온다. 그 확인은 서버 코드가 한다(garlic.login.IdTokens).
-- 비밀번호는 두지 않는다.

CREATE TABLE users (
  id          BIGINT       NOT NULL AUTO_INCREMENT,
  google_sub  VARCHAR(255) NOT NULL,
  email       VARCHAR(320) NOT NULL,
  name        VARCHAR(100) NOT NULL,
  created_at  BIGINT       NOT NULL,
  updated_at  BIGINT       NOT NULL,
  PRIMARY KEY (id),
  UNIQUE KEY uq_users_sub (google_sub),
  -- 초대는 메일로 찾는다. 한 메일이 두 계정이면 누구의 초대인지 모른다.
  UNIQUE KEY uq_users_email (email),
  CONSTRAINT ck_users_sub CHECK (CHAR_LENGTH(google_sub) BETWEEN 1 AND 255),
  -- 메일은 소문자로 맞춰 넣는다. 대소문자만 다른 메일이 다른 사람이 되지 않게 한다.
  CONSTRAINT ck_users_email CHECK (email = LOWER(email) AND REGEXP_LIKE(email, '^[^@[:space:]]+@[^@[:space:]]+$')),
  CONSTRAINT ck_users_name CHECK (CHAR_LENGTH(name) BETWEEN 1 AND 100),
  CONSTRAINT ck_users_updated CHECK (updated_at >= created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_bin;

DELIMITER $$

-- 사람의 줄은 항목, 초대, 토큰이 가리킨다. 지우지 않는다.
CREATE TRIGGER users_no_delete BEFORE DELETE ON users FOR EACH ROW
BEGIN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'users are never deleted'; END$$

-- 어느 구글 계정인지는 바꾸지 않는다. 메일과 이름은 로그인할 때 구글이 준 값으로 고칠 수 있다.
CREATE TRIGGER users_before_update BEFORE UPDATE ON users FOR EACH ROW
BEGIN
  IF NEW.id <> OLD.id OR NEW.google_sub <> OLD.google_sub OR NEW.created_at <> OLD.created_at THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'a user keeps its google account';
  END IF;
END$$

DELIMITER ;

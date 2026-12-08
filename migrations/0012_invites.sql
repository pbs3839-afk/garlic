-- 0012_invites.sql : 프로젝트 초대 (MySQL 8.4)
-- 초대는 한 번만 쓰는 링크로 보낸다. 링크에는 무작위 값(256비트)이 들고, 여기에는 그 값의 해시(SHA-256)만 둔다.
-- 링크를 가진 사람도 초대한 메일과 같은 메일의 구글 계정으로 로그인해야 수락할 수 있다. 링크가 새도 다른 사람은 들어오지 못한다.
-- 메일은 구글이 확인한 것만 계정에 들어온다. 수락, 취소, 만료된 초대는 다시 쓰지 못한다. 줄은 지우지 않는다.
--
-- role 이 owner 인 초대는 서버 명령(owner --email)만 만든다(created_by_user가 비어 있다). game처럼 옛 토큰으로 돌던 프로젝트의
-- 주인을 로그인으로 옮길 때와 주인을 바꿀 때 쓴다. name 도 서버 명령만 적는다. 옛 토큰의 이름을 그 사람에게 잇는다.

CREATE TABLE invites (
  id              BIGINT       NOT NULL AUTO_INCREMENT,
  project         VARCHAR(40)  NOT NULL,
  email           VARCHAR(320) NOT NULL,
  role            VARCHAR(10)  NOT NULL,
  name            VARCHAR(40),
  token_hash      CHAR(64)     NOT NULL,
  status          VARCHAR(10)  NOT NULL DEFAULT 'pending',
  created_by_user BIGINT,
  created_at      BIGINT       NOT NULL,
  expires_at      BIGINT       NOT NULL,
  ended_at        BIGINT,
  ended_by_user   BIGINT,
  live_email      VARCHAR(320) GENERATED ALWAYS AS (IF(status = 'pending', email, NULL)) VIRTUAL,
  PRIMARY KEY (id),
  UNIQUE KEY uq_invites_token (token_hash),
  UNIQUE KEY uq_invites_live (project, live_email),
  KEY idx_invites_email (email, status),
  CONSTRAINT ck_invites_email CHECK (email = LOWER(email) AND REGEXP_LIKE(email, '^[^@[:space:]]+@[^@[:space:]]+$')
    AND CHAR_LENGTH(email) <= 320),
  CONSTRAINT ck_invites_hash CHECK (REGEXP_LIKE(token_hash, '^[0-9a-f]{64}$')),
  CONSTRAINT ck_invites_role CHECK (role IN ('owner','approver','member')),
  CONSTRAINT ck_invites_owner_by_server CHECK (role <> 'owner' OR created_by_user IS NULL),
  CONSTRAINT ck_invites_name_by_server CHECK (name IS NULL OR created_by_user IS NULL),
  CONSTRAINT ck_invites_status CHECK (status IN ('pending','accepted','canceled','expired')),
  CONSTRAINT ck_invites_ended CHECK ((status = 'pending') = (ended_at IS NULL)),
  CONSTRAINT ck_invites_accepted_by CHECK ((status = 'accepted') = (ended_by_user IS NOT NULL) OR status = 'canceled'),
  CONSTRAINT ck_invites_life CHECK (expires_at > created_at AND expires_at - created_at <= 30 * 24 * 3600 * 1000),
  CONSTRAINT ck_invites_ended_after CHECK (ended_at IS NULL OR ended_at >= created_at),
  CONSTRAINT fk_invites_project FOREIGN KEY (project) REFERENCES projects(`key`),
  CONSTRAINT fk_invites_created_by FOREIGN KEY (created_by_user) REFERENCES users(id),
  CONSTRAINT fk_invites_ended_by FOREIGN KEY (ended_by_user) REFERENCES users(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_bin;

DELIMITER $$

CREATE TRIGGER invites_no_delete BEFORE DELETE ON invites FOR EACH ROW
BEGIN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'invites are never deleted; cancel instead'; END$$

CREATE TRIGGER invites_before_insert BEFORE INSERT ON invites FOR EACH ROW
BEGIN
  IF NEW.project = '_template' THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'the template project has no members';
  END IF;
  IF NEW.status <> 'pending' THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'an invite starts pending';
  END IF;
END$$

CREATE TRIGGER invites_before_update BEFORE UPDATE ON invites FOR EACH ROW
BEGIN
  -- 끝난 초대(수락, 취소, 만료)는 다시 열지 않는다. 다시 부르려면 새로 초대한다.
  IF OLD.status <> 'pending' THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'an ended invite stays ended; invite again';
  END IF;
  IF NEW.id <> OLD.id OR NEW.project <> OLD.project OR NEW.email <> OLD.email OR NEW.role <> OLD.role OR NEW.token_hash <> OLD.token_hash
     OR NOT (NEW.name <=> OLD.name) OR NOT (NEW.created_by_user <=> OLD.created_by_user)
     OR NEW.created_at <> OLD.created_at OR NEW.expires_at <> OLD.expires_at THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'an invite changes only by ending';
  END IF;
  -- 수락은 초대한 메일의 계정만 한다.
  IF NEW.status = 'accepted' AND NOT EXISTS (SELECT 1 FROM users u WHERE u.id = NEW.ended_by_user AND u.email = NEW.email) THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'only the invited email accepts';
  END IF;
  -- 끝난 초대는 수락할 수 없다.
  IF NEW.status = 'accepted' AND NEW.ended_at > OLD.expires_at THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'the invite has expired';
  END IF;
END$$

DELIMITER ;

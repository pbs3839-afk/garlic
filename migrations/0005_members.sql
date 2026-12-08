-- 0005_members.sql : 프로젝트의 사람과 토큰 (MySQL 8.4)
-- 팀원과 승인자를 서버의 환경 변수에서 DB로 옮긴다. 토큰은 원문 대신 해시(SHA-256, 16진수 64자)만 둔다.
-- 줄 하나가 토큰 하나다. 발급은 줄을 넣는 것이고, 폐기는 그 줄의 상태를 바꾸는 것이다. 줄은 지우지 않는다.
-- 그래서 이 테이블이 그대로 발급과 폐기의 기록이다.
--
-- kind
--   member   : 에이전트가 MCP로 들어올 때 쓰는 토큰
--   approver : 사람이 승인 페이지를 열 때 입력하는 토큰
--   owner    : 그 프로젝트를 만든 사람의 토큰. 승인 페이지를 열고, 토큰을 발급하고 폐기한다. 프로젝트마다 하나다.
--
-- 토큰은 그 프로젝트에서만 통한다. 프로젝트 주인이 발급하고, 다른 프로젝트의 주인은 이 프로젝트의 토큰을 만들지 못한다.
-- 첫 주인은 서버 컴퓨터에서 명령으로 만든다(garlic.cli.OwnerCommand). 인터넷으로 들어오는 길에는 그 기능이 없다.

-- live_slot 은 살아 있는 토큰일 때만 값이 있는 계산 열이다. 한 사람이 한 프로젝트에서 에이전트용 하나, 사람용 하나만 갖게 한다.
-- live_owner 는 살아 있는 주인일 때만 값이 있다. 프로젝트의 주인을 하나로 묶는다.
CREATE TABLE members (
  id          BIGINT       NOT NULL AUTO_INCREMENT,
  project     VARCHAR(40)  NOT NULL,
  name        VARCHAR(100) NOT NULL,
  kind        VARCHAR(10)  NOT NULL,
  token_hash  CHAR(64)     NOT NULL,
  status      VARCHAR(10)  NOT NULL DEFAULT 'active',
  created_by  VARCHAR(100) NOT NULL,
  created_at  BIGINT       NOT NULL,
  revoked_by  VARCHAR(100),
  revoked_at  BIGINT,
  live_slot   VARCHAR(110) GENERATED ALWAYS AS
                (IF(status = 'active', CONCAT(IF(kind = 'member', 'agent', 'human'), ':', name), NULL)) VIRTUAL,
  live_owner  TINYINT GENERATED ALWAYS AS (IF(status = 'active' AND kind = 'owner', 1, NULL)) VIRTUAL,
  PRIMARY KEY (id),
  UNIQUE KEY uq_members_token (project, token_hash),
  UNIQUE KEY uq_members_live (project, live_slot),
  UNIQUE KEY uq_members_owner (project, live_owner),
  KEY idx_members_hash (token_hash),
  CONSTRAINT ck_members_name CHECK (CHAR_LENGTH(name) BETWEEN 1 AND 100 AND name = TRIM(name)),
  CONSTRAINT ck_members_kind CHECK (kind IN ('owner','approver','member')),
  CONSTRAINT ck_members_hash CHECK (REGEXP_LIKE(token_hash, '^[0-9a-f]{64}$')),
  CONSTRAINT ck_members_status CHECK (status IN ('active','revoked')),
  CONSTRAINT ck_members_revoked_at CHECK ((status = 'revoked') = (revoked_at IS NOT NULL)),
  CONSTRAINT ck_members_revoked_by CHECK ((revoked_at IS NULL) = (revoked_by IS NULL)),
  CONSTRAINT ck_members_revoked_after CHECK (revoked_at IS NULL OR revoked_at >= created_at),
  CONSTRAINT fk_members_project FOREIGN KEY (project) REFERENCES projects(`key`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_bin;

DELIMITER $$

-- 발급과 폐기의 기록이라 지우지 못한다.
CREATE TRIGGER members_no_delete BEFORE DELETE ON members FOR EACH ROW
BEGIN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'members are never deleted; revoke instead'; END$$

CREATE TRIGGER members_before_insert BEFORE INSERT ON members FOR EACH ROW
BEGIN
  -- 기본 틀은 복사해 가는 본이다. 사람을 두지 않는다.
  IF NEW.project = '_template' THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'the template project has no members';
  END IF;
  -- 토큰은 살아 있는 상태로만 들어온다.
  IF NEW.status <> 'active' THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'a new token starts active';
  END IF;
END$$

CREATE TRIGGER members_before_update BEFORE UPDATE ON members FOR EACH ROW
BEGIN
  -- 폐기한 토큰은 되살리지 않는다. 다시 쓰려면 새로 발급한다.
  IF OLD.status = 'revoked' THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'revoked tokens stay revoked; issue a new one';
  END IF;
  -- 누구의 어떤 토큰인지, 누가 언제 발급했는지는 바꾸지 않는다. 주인을 바꿀 때도 줄을 고치지 않고 새로 발급한다.
  IF NEW.id <> OLD.id OR NEW.project <> OLD.project OR NEW.name <> OLD.name OR NEW.kind <> OLD.kind
     OR NEW.token_hash <> OLD.token_hash OR NEW.created_by <> OLD.created_by
     OR NEW.created_at <> OLD.created_at THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'a token row changes only by being revoked';
  END IF;
END$$

DELIMITER ;

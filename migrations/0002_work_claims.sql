-- 0002_work_claims.sql : 작업 중 표시 (MySQL 8.4)
-- 누가 어느 영역을 고치고 있는지 남긴다. 기존 테이블은 바꾸지 않는다.
-- 시각은 0001과 같이 밀리초 단위 정수다.
--
-- DB가 하지 못해 서버 코드가 맡는 것이 둘 있다(garlic.db.ClaimSql).
--  1. 만료된 표시를 해제로 정리하기. MySQL의 트리거는 자기가 걸린 테이블을 고치지 못한다.
--  2. 같은 순간에 들어온 등록을 하나씩 처리하기. 등록하는 묶음은 먼저 그 프로젝트의 줄을 잠근다.
--     잠그지 않으면 거절된 쪽이 겹침이 아니라 교착(deadlock)으로 끝나는 일이 있다.

-- live 는 살아 있는 표시일 때만 값이 있는 계산 열이다. 한 사람이 한 브랜치에서 살아 있는 표시를 하나만 갖게 한다.
CREATE TABLE work_claims (
  id             BIGINT       NOT NULL AUTO_INCREMENT,
  project        VARCHAR(40)  NOT NULL,
  author         VARCHAR(100) NOT NULL,
  agent_role     VARCHAR(40)  NOT NULL,
  branch         VARCHAR(200) NOT NULL,
  summary        VARCHAR(200) NOT NULL,
  status         VARCHAR(10)  NOT NULL DEFAULT 'active',
  created_at     BIGINT       NOT NULL,
  expires_at     BIGINT       NOT NULL,
  released_at    BIGINT,
  released_by    VARCHAR(100),
  release_reason VARCHAR(10),
  log_id         BIGINT,
  live           TINYINT GENERATED ALWAYS AS (IF(status = 'active', 1, NULL)) VIRTUAL,
  PRIMARY KEY (id),
  UNIQUE KEY uq_claims_live (project, author, branch, live),
  KEY idx_claims_live (project, status, expires_at),
  CONSTRAINT ck_claims_branch CHECK (CHAR_LENGTH(branch) BETWEEN 1 AND 200),
  CONSTRAINT ck_claims_summary CHECK (CHAR_LENGTH(summary) BETWEEN 1 AND 200),
  CONSTRAINT ck_claims_status CHECK (status IN ('active','released')),
  CONSTRAINT ck_claims_reason CHECK (release_reason IN ('done','manual','expired','forced')),
  CONSTRAINT ck_claims_expires CHECK (expires_at > created_at),
  CONSTRAINT ck_claims_released_at CHECK ((status = 'released') = (released_at IS NOT NULL)),
  CONSTRAINT ck_claims_released_by CHECK ((released_at IS NULL) = (released_by IS NULL)),
  CONSTRAINT ck_claims_release_reason CHECK ((released_at IS NULL) = (release_reason IS NULL)),
  CONSTRAINT ck_claims_log_done CHECK (log_id IS NULL OR IFNULL(release_reason, '') = 'done'),
  CONSTRAINT fk_claims_project FOREIGN KEY (project) REFERENCES projects(`key`),
  CONSTRAINT fk_claims_role FOREIGN KEY (project, agent_role) REFERENCES roles(project, `key`),
  CONSTRAINT fk_claims_log FOREIGN KEY (log_id, project) REFERENCES work_logs(id, project)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_bin;

-- 영역은 저장소 루트 기준 경로다. 폴더나 파일 하나를 가리킨다.
CREATE TABLE work_claim_areas (
  claim_id BIGINT       NOT NULL,
  path     VARCHAR(300) NOT NULL,
  PRIMARY KEY (claim_id, path),
  KEY idx_claim_areas_path (path),
  CONSTRAINT ck_claim_areas_path CHECK (
        CHAR_LENGTH(path) BETWEEN 1 AND 300
    AND path = TRIM(path)
    AND INSTR(path, CHAR(92 USING utf8mb4)) = 0
    AND INSTR(path, '*') = 0
    AND SUBSTR(path, 1, 1) <> '/'
    AND SUBSTR(path, -1) <> '/'
    AND INSTR(CONCAT('/', path, '/'), '//') = 0
    AND INSTR(CONCAT('/', path, '/'), '/./') = 0
    AND INSTR(CONCAT('/', path, '/'), '/../') = 0
  ),
  CONSTRAINT fk_claim_areas_claim FOREIGN KEY (claim_id) REFERENCES work_claims(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_bin;

DELIMITER $$

-- 표시와 영역은 지우지 못한다. 해제는 상태로 남긴다.
CREATE TRIGGER claims_no_delete BEFORE DELETE ON work_claims FOR EACH ROW
BEGIN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'claims are never deleted; release instead'; END$$
CREATE TRIGGER claim_areas_no_delete BEFORE DELETE ON work_claim_areas FOR EACH ROW
BEGIN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'claim areas are never deleted; release the claim'; END$$
CREATE TRIGGER claim_areas_no_update BEFORE UPDATE ON work_claim_areas FOR EACH ROW
BEGIN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'claim areas are never changed; release and claim again'; END$$

-- 표시 하나는 만든 뒤 24시간까지만 산다. 더 필요하면 해제하고 다시 등록한다. (임시 값)
CREATE TRIGGER claims_before_insert BEFORE INSERT ON work_claims FOR EACH ROW
BEGIN
  IF NEW.expires_at - NEW.created_at > 86400000 THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'a claim lives at most 24 hours; release and claim again';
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
END$$

CREATE TRIGGER claim_areas_before_insert BEFORE INSERT ON work_claim_areas FOR EACH ROW
BEGIN
  -- 최상위 폴더나 최상위 파일 하나를 통째로 잡지 못한다. 두 단계 이상 내려간 경로만 받는다. (임시 값)
  IF INSTR(NEW.path, '/') = 0 THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'area is too wide; claim a path at least two levels deep';
  END IF;
  -- 살아 있는 표시에만 영역을 붙인다.
  IF NOT EXISTS (SELECT 1 FROM work_claims c
                 WHERE c.id = NEW.claim_id AND c.status = 'active'
                   AND c.expires_at > UNIX_TIMESTAMP() * 1000) THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'claim is released or expired';
  END IF;
  -- 같은 프로젝트에서 살아 있는 다른 표시와 겹치는 영역은 받지 않는다.
  -- 겹침: 경로가 같거나, 한쪽이 다른 쪽의 상위 폴더다. 대소문자는 구분하지 않는다.
  IF EXISTS (
    SELECT 1
    FROM work_claim_areas a
    JOIN work_claims c    ON c.id = a.claim_id
    JOIN work_claims mine ON mine.id = NEW.claim_id
    WHERE a.claim_id <> NEW.claim_id
      AND c.project = mine.project
      AND c.status = 'active'
      AND c.expires_at > UNIX_TIMESTAMP() * 1000
      AND ( LOWER(a.path) = LOWER(NEW.path)
         OR SUBSTR(LOWER(a.path), 1, CHAR_LENGTH(NEW.path) + 1) = CONCAT(LOWER(NEW.path), '/')
         OR SUBSTR(LOWER(NEW.path), 1, CHAR_LENGTH(a.path) + 1) = CONCAT(LOWER(a.path), '/') )
  ) THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'area overlaps an active claim';
  END IF;
END$$

DELIMITER ;

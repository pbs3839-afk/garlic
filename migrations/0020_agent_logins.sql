-- 0020_agent_logins.sql : 로그인으로 붙은 에이전트 연결 (MySQL 8.4)
-- 사람이 동의 화면에서 "붙이기"를 누를 때마다 줄이 하나 생긴다. 그 연결의 접근 토큰과 갱신 토큰을 해시(SHA-256, 16진수 64자)로 둔다.
-- members에 넣지 않은 이유: 접근 토큰은 한 시간마다, 갱신 토큰은 쓸 때마다 바뀌는데 members는 토큰 해시를 바꾸지 못하고
-- 줄을 지우지도 못한다. 바뀔 때마다 줄을 더하면 끝없이 쌓인다. 설계는 docs/agent-login.md에 있다.
--
-- scope : mcp(도구와 경로 확인), claims(경로 확인만. 파일 수정 전 훅이 쓴다)
-- access_hash, access_expires_at   : 지금의 접근 토큰. 한 시간 산다.
-- refresh_hash, refresh_expires_at : 지금의 갱신 토큰. 30일 동안 안 쓰면 끝난다. 쓸 때마다 새 값으로 바꾼다.
-- prev_refresh_hash, rotated_at    : 바로 전 갱신 토큰과 바꾼 때. 이 값이 다시 오면 누가 훔쳐 쓴 것으로 보고 연결을 끊는다.
--                                    바꾼 지 몇 초 안이면 같은 프로그램이 동시에 갱신한 것일 수 있어 끊지 않는다(서버 코드).
-- ends_at                          : 이 연결이 끝나는 때. 만든 때부터 90일을 넘지 못한다. 그 뒤에는 다시 로그인한다.
-- revoked_at, revoked_by, revoke_reason : 끊은 때, 끊은 사람(이름이나 server, client), 이유
--   person : 사람이 화면에서 끊었다     logout : 프로그램이 로그아웃했다(RFC 7009)
--   reuse  : 바꾼 갱신 토큰이 다시 왔다   code_reuse : 쓴 인증 코드가 다시 왔다
--   seat_removed : 그 사람이 프로젝트의 자리를 잃었다(project_people 트리거가 적는다)

CREATE TABLE agent_logins (
  id                 BIGINT       NOT NULL AUTO_INCREMENT,
  project            VARCHAR(40)  NOT NULL,
  user_id            BIGINT       NOT NULL,
  client_id          VARCHAR(64)  NOT NULL,
  scope              VARCHAR(10)  NOT NULL,
  access_hash        CHAR(64)     NOT NULL,
  access_expires_at  BIGINT       NOT NULL,
  refresh_hash       CHAR(64)     NOT NULL,
  refresh_expires_at BIGINT       NOT NULL,
  prev_refresh_hash  CHAR(64),
  rotated_at         BIGINT,
  created_at         BIGINT       NOT NULL,
  ends_at            BIGINT       NOT NULL,
  last_used_at       BIGINT,
  revoked_at         BIGINT,
  revoked_by         VARCHAR(100),
  revoke_reason      VARCHAR(20),
  live_user          BIGINT GENERATED ALWAYS AS (IF(revoked_at IS NULL, user_id, NULL)) VIRTUAL,
  PRIMARY KEY (id),
  UNIQUE KEY uq_agent_logins_access (access_hash),
  UNIQUE KEY uq_agent_logins_refresh (refresh_hash),
  KEY idx_agent_logins_prev (prev_refresh_hash),
  KEY idx_agent_logins_live (project, live_user),
  KEY idx_agent_logins_user (user_id),
  CONSTRAINT ck_agent_logins_scope CHECK (scope IN ('mcp','claims')),
  CONSTRAINT ck_agent_logins_hashes CHECK (REGEXP_LIKE(access_hash, '^[0-9a-f]{64}$')
    AND REGEXP_LIKE(refresh_hash, '^[0-9a-f]{64}$') AND access_hash <> refresh_hash
    AND (prev_refresh_hash IS NULL OR (REGEXP_LIKE(prev_refresh_hash, '^[0-9a-f]{64}$') AND prev_refresh_hash <> refresh_hash))),
  -- 연결은 길어도 90일이다. 서버가 정한 값이 이보다 길어도 DB가 받지 않는다.
  CONSTRAINT ck_agent_logins_life CHECK (ends_at > created_at AND ends_at - created_at <= 90 * 24 * 3600 * 1000),
  -- 접근 토큰은 만들거나 바꾼 때부터 길어도 하루, 갱신 토큰은 길어도 30일이고 둘 다 연결이 끝나는 때를 넘지 않는다.
  CONSTRAINT ck_agent_logins_access CHECK (access_expires_at > created_at AND access_expires_at <= ends_at
    AND access_expires_at <= GREATEST(created_at, COALESCE(rotated_at, 0)) + 24 * 3600 * 1000),
  CONSTRAINT ck_agent_logins_refresh CHECK (refresh_expires_at > created_at AND refresh_expires_at <= ends_at
    AND refresh_expires_at <= GREATEST(created_at, COALESCE(rotated_at, 0)) + 30 * 24 * 3600 * 1000),
  CONSTRAINT ck_agent_logins_rotated CHECK ((rotated_at IS NULL) = (prev_refresh_hash IS NULL)
    AND (rotated_at IS NULL OR rotated_at >= created_at)),
  CONSTRAINT ck_agent_logins_used CHECK (last_used_at IS NULL OR last_used_at >= created_at),
  CONSTRAINT ck_agent_logins_revoked CHECK ((revoked_at IS NULL) = (revoked_by IS NULL)
    AND (revoked_at IS NULL) = (revoke_reason IS NULL) AND (revoked_at IS NULL OR revoked_at >= created_at)),
  CONSTRAINT ck_agent_logins_reason CHECK (revoke_reason IS NULL OR revoke_reason IN ('person','logout','reuse','code_reuse','seat_removed')),
  CONSTRAINT fk_agent_logins_project FOREIGN KEY (project) REFERENCES projects(`key`),
  CONSTRAINT fk_agent_logins_user FOREIGN KEY (user_id) REFERENCES users(id),
  CONSTRAINT fk_agent_logins_client FOREIGN KEY (client_id) REFERENCES agent_clients(client_id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_bin;

DELIMITER $$

-- 누가 언제 붙고 끊었는지의 기록이라 지우지 않는다. 끊는 것은 revoked_at을 적는 것이다.
CREATE TRIGGER agent_logins_no_delete BEFORE DELETE ON agent_logins FOR EACH ROW
BEGIN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'agent logins are never deleted; revoke instead'; END$$

CREATE TRIGGER agent_logins_before_insert BEFORE INSERT ON agent_logins FOR EACH ROW
BEGIN
  IF NEW.project = '_template' THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'the template project has no members';
  END IF;
  IF NEW.revoked_at IS NOT NULL OR NEW.prev_refresh_hash IS NOT NULL OR NEW.rotated_at IS NOT NULL
     OR NEW.last_used_at IS NOT NULL THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'a new agent login starts fresh';
  END IF;
  -- 그 프로젝트에 지금 자리가 있는 사람만 에이전트를 붙인다.
  IF NOT EXISTS (SELECT 1 FROM project_people p WHERE p.project = NEW.project AND p.user_id = NEW.user_id
                 AND p.status = 'active') THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'an agent login needs a seat in the project';
  END IF;
  -- 갱신 토큰이 바뀌는 동안 같은 값이 다른 연결의 옛 값으로 남아 있으면 받지 않는다.
  IF EXISTS (SELECT 1 FROM agent_logins a WHERE a.prev_refresh_hash IN (NEW.refresh_hash, NEW.access_hash)) THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'token hash already used';
  END IF;
END$$

-- 누구의 어느 프로젝트, 어느 프로그램, 어떤 범위의 연결인지와 끝나는 때는 바꾸지 않는다.
-- 끊은 연결은 아무것도 바꾸지 않는다. 갱신 토큰을 바꿀 때는 바로 전 값을 prev_refresh_hash에 남겨야 한다.
CREATE TRIGGER agent_logins_before_update BEFORE UPDATE ON agent_logins FOR EACH ROW
BEGIN
  IF OLD.revoked_at IS NOT NULL THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'a revoked agent login stays revoked';
  END IF;
  IF NEW.id <> OLD.id OR NEW.project <> OLD.project OR NEW.user_id <> OLD.user_id OR NEW.client_id <> OLD.client_id
     OR NEW.scope <> OLD.scope OR NEW.created_at <> OLD.created_at OR NEW.ends_at <> OLD.ends_at THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'an agent login keeps its person, project, client, scope and end';
  END IF;
  IF NEW.refresh_hash <> OLD.refresh_hash AND NOT (NEW.prev_refresh_hash <=> OLD.refresh_hash) THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'a rotated refresh token keeps the previous one';
  END IF;
  IF NEW.refresh_hash <> OLD.refresh_hash
     AND (NEW.rotated_at IS NULL OR NEW.rotated_at <= COALESCE(OLD.rotated_at, OLD.created_at - 1)) THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'rotating a refresh token records a later rotation time';
  END IF;
  IF NEW.refresh_hash = OLD.refresh_hash AND (NOT (NEW.prev_refresh_hash <=> OLD.prev_refresh_hash)
     OR NOT (NEW.rotated_at <=> OLD.rotated_at)) THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'the previous refresh token changes only by rotating';
  END IF;
  IF NEW.access_hash <> OLD.access_hash AND NEW.refresh_hash = OLD.refresh_hash THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'a new access token comes with a new refresh token';
  END IF;
  IF NEW.last_used_at < OLD.last_used_at OR (OLD.last_used_at IS NOT NULL AND NEW.last_used_at IS NULL) THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'last use only moves forward';
  END IF;
END$$

-- 사람이 프로젝트의 자리를 잃으면(status가 active에서 바뀌면) 그 사람의 살아 있는 연결을 모두 끊는다. 다시 들어와도 옛 토큰은
-- 살아나지 않는다. 트리거는 자기 테이블(project_people)이 아닌 agent_logins는 고칠 수 있다.
CREATE TRIGGER project_people_after_update AFTER UPDATE ON project_people FOR EACH ROW
BEGIN
  IF OLD.status = 'active' AND NEW.status <> 'active' THEN
    UPDATE agent_logins SET revoked_at = GREATEST(NEW.updated_at, created_at), revoked_by = 'server',
      revoke_reason = 'seat_removed'
    WHERE project = NEW.project AND user_id = NEW.user_id AND revoked_at IS NULL;
  END IF;
END$$

DELIMITER ;

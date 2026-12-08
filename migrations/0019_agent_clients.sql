-- 0019_agent_clients.sql : 로그인으로 붙는 에이전트 프로그램 (MySQL 8.4)
-- Claude Code, Codex, Gemini CLI 같은 프로그램이 처음 붙을 때 스스로 등록한다(동적 등록, RFC 7591). 줄 하나가 등록 한 번이다.
-- 설계는 docs/agent-login.md에 있다.
--
-- client_id     : 서버가 만든 무작위 값. 비밀이 아니다. 프로그램이 로그인할 때마다 보낸다.
-- name          : 프로그램이 스스로 적은 이름. 확인할 길이 없어서 동의 화면에 "확인하지 않은 이름"으로 보인다.
-- redirect_uris : 로그인을 마치고 돌아갈 주소. 줄바꿈으로 나눠 5개까지. 이 컴퓨터(localhost, 127.0.0.1, [::1])의 http 주소만 받는다.
--                 남이 등록한 프로그램으로 동의를 받아 내도 코드는 동의한 사람의 컴퓨터로만 간다.
-- source        : 등록한 곳(보낸 주소). 한 곳에서 너무 많이 등록하는지 볼 때 쓴다.
-- last_used_at  : 이 프로그램으로 마지막으로 로그인하거나 토큰을 받은 때. 30일 넘게 안 쓴 등록은 서버가 받지 않는다.

CREATE TABLE agent_clients (
  id            BIGINT        NOT NULL AUTO_INCREMENT,
  client_id     VARCHAR(64)   NOT NULL,
  name          VARCHAR(100)  NOT NULL,
  redirect_uris VARCHAR(1100) NOT NULL,
  source        VARCHAR(64)   NOT NULL,
  created_at    BIGINT        NOT NULL,
  last_used_at  BIGINT        NOT NULL,
  PRIMARY KEY (id),
  UNIQUE KEY uq_agent_clients_client (client_id),
  KEY idx_agent_clients_source (source, created_at),
  CONSTRAINT ck_agent_clients_client CHECK (REGEXP_LIKE(client_id, '^[A-Za-z0-9_-]{20,64}$')),
  CONSTRAINT ck_agent_clients_name CHECK (CHAR_LENGTH(name) BETWEEN 1 AND 100 AND name = TRIM(name)),
  -- 돌아갈 주소는 이 컴퓨터의 http 주소만, 줄마다 하나씩 5개까지. 경로는 170자까지이고 공백, #, ?, 역슬래시, 따옴표, <, > 는
  -- 받지 않는다. 동의 화면에 보이는 주소와 실제로 돌아가는 주소가 다르지 않게 쿼리를 막는다.
  CONSTRAINT ck_agent_clients_redirects CHECK (REGEXP_LIKE(redirect_uris,
    '^http://(localhost|127\\.0\\.0\\.1|\\[::1\\])(:[0-9]{1,5})?/[^\\s#?\\\\"<>]{0,170}(\\nhttp://(localhost|127\\.0\\.0\\.1|\\[::1\\])(:[0-9]{1,5})?/[^\\s#?\\\\"<>]{0,170}){0,4}$')),
  CONSTRAINT ck_agent_clients_used CHECK (last_used_at >= created_at)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_bin;

DELIMITER $$

-- 등록은 지우지 않는다. 로그인으로 붙은 연결이 이 등록을 가리킨다.
CREATE TRIGGER agent_clients_no_delete BEFORE DELETE ON agent_clients FOR EACH ROW
BEGIN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'agent clients are never deleted'; END$$

-- 등록한 뒤에는 이름과 돌아갈 주소를 바꾸지 않는다. 동의를 받은 뒤 주소를 바꿔 코드를 다른 곳으로 보내지 못하게 한다.
-- 바뀔 수 있는 것은 마지막으로 쓴 때뿐이고, 앞으로만 간다.
CREATE TRIGGER agent_clients_before_update BEFORE UPDATE ON agent_clients FOR EACH ROW
BEGIN
  IF NEW.id <> OLD.id OR NEW.client_id <> OLD.client_id OR NEW.name <> OLD.name
     OR NEW.redirect_uris <> OLD.redirect_uris OR NEW.source <> OLD.source OR NEW.created_at <> OLD.created_at THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'a registered client changes only its last use';
  END IF;
  IF NEW.last_used_at < OLD.last_used_at THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'last use only moves forward';
  END IF;
END$$

DELIMITER ;

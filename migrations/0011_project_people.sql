-- 0011_project_people.sql : 프로젝트의 사람과 자리 (MySQL 8.4)
-- 로그인한 사람이 어느 프로젝트에 어떤 자리로 들어와 있는지 둔다. members와 따로 둔 이유: members는 줄 하나가 토큰 하나이고
-- 토큰 해시가 꼭 있다. 사람의 자리에는 토큰이 없다.
--
-- role
--   owner    : 설정과 팀원을 바꾸고 승인한다. 프로젝트마다 살아 있는 주인은 하나다.
--   approver : 에이전트가 올린 제안을 승인하고 반려한다.
--   member   : 자기 에이전트를 붙여 읽고 제안한다.
--
-- name 은 이 프로젝트의 항목, 작업 기록, 작업 중 표시, 토큰에 남는 이름이다. members.name과 같은 값을 쓴다.
-- 한 프로젝트에서 한 이름은 한 사람의 것이다. 나갔다가 다시 들어와도 같은 줄을 다시 쓴다(status를 바꾼다).

CREATE TABLE project_people (
  id          BIGINT       NOT NULL AUTO_INCREMENT,
  project     VARCHAR(40)  NOT NULL,
  user_id     BIGINT       NOT NULL,
  name        VARCHAR(40)  NOT NULL,
  role        VARCHAR(10)  NOT NULL,
  status      VARCHAR(10)  NOT NULL DEFAULT 'active',
  created_by  VARCHAR(100) NOT NULL,
  created_at  BIGINT       NOT NULL,
  updated_by  VARCHAR(100) NOT NULL,
  updated_at  BIGINT       NOT NULL,
  live_owner  TINYINT GENERATED ALWAYS AS (IF(status = 'active' AND role = 'owner', 1, NULL)) VIRTUAL,
  PRIMARY KEY (id),
  UNIQUE KEY uq_project_people_user (project, user_id),
  UNIQUE KEY uq_project_people_name (project, name),
  UNIQUE KEY uq_project_people_owner (project, live_owner),
  KEY idx_project_people_user (user_id),
  CONSTRAINT ck_project_people_name CHECK (CHAR_LENGTH(name) BETWEEN 1 AND 40
    AND REGEXP_LIKE(name, '^[\\p{L}\\p{N}][\\p{L}\\p{N}._-]*$') AND LOWER(name) NOT IN ('server', 'system')),
  CONSTRAINT ck_project_people_role CHECK (role IN ('owner','approver','member')),
  CONSTRAINT ck_project_people_status CHECK (status IN ('active','left')),
  CONSTRAINT ck_project_people_updated CHECK (updated_at >= created_at),
  CONSTRAINT fk_project_people_project FOREIGN KEY (project) REFERENCES projects(`key`),
  CONSTRAINT fk_project_people_user FOREIGN KEY (user_id) REFERENCES users(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_bin;

DELIMITER $$

CREATE TRIGGER project_people_no_delete BEFORE DELETE ON project_people FOR EACH ROW
BEGIN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'project people are never deleted; mark them left'; END$$

CREATE TRIGGER project_people_before_insert BEFORE INSERT ON project_people FOR EACH ROW
BEGIN
  IF NEW.project = '_template' THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'the template project has no members';
  END IF;
  IF NEW.status <> 'active' THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'a person joins active';
  END IF;
  -- 이 이름으로 발급된 토큰이 다른 사람의 것이면 받지 않는다. 남의 옛 기록을 내 이름으로 이어받지 못하게 한다.
  -- 옛 토큰을 내 것으로 이을 때는 서버가 members.user_id를 먼저 채운다.
  IF EXISTS (SELECT 1 FROM members m WHERE m.project = NEW.project AND m.name = NEW.name
             AND NOT (m.user_id <=> NEW.user_id)) THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'this name belongs to another token holder';
  END IF;
END$$

-- 누가 어느 프로젝트에 어떤 이름으로 들어왔는지는 바꾸지 않는다. 자리와 상태만 바뀐다.
CREATE TRIGGER project_people_before_update BEFORE UPDATE ON project_people FOR EACH ROW
BEGIN
  IF NEW.id <> OLD.id OR NEW.project <> OLD.project OR NEW.user_id <> OLD.user_id OR NEW.name <> OLD.name
     OR NEW.created_by <> OLD.created_by OR NEW.created_at <> OLD.created_at THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'a seat keeps its person and name';
  END IF;
END$$

-- 토큰을 넣을 때의 규칙에 사람과 이름이 맞는지를 더한다. MySQL은 트리거를 고치지 못해서 지우고 다시 만든다.
DROP TRIGGER members_before_insert$$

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
  -- 로그인한 사람의 토큰은 그 사람이 이 프로젝트에 지금 자기 이름으로 들어와 있을 때만 만든다.
  IF NEW.user_id IS NOT NULL AND NOT EXISTS (SELECT 1 FROM project_people p WHERE p.project = NEW.project
       AND p.user_id = NEW.user_id AND p.name = NEW.name AND p.status = 'active') THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'a token for a person needs their seat in the project';
  END IF;
  -- 로그인한 사람의 이름으로 사람이 없는 토큰을 만들지 않는다. 그 사람인 척하는 토큰이 된다.
  IF NEW.user_id IS NULL AND EXISTS (SELECT 1 FROM project_people p WHERE p.project = NEW.project
       AND p.name = NEW.name) THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'this name belongs to a signed-in person';
  END IF;
END$$

DELIMITER ;

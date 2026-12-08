-- 0001_init.sql : Garlic 첫 구조 (MySQL 8.4)
-- 시각은 밀리초 단위 정수다.
-- 글자 비교는 대소문자를 구분한다(utf8mb4_0900_bin). 뒤에 붙은 빈칸도 다른 글자로 본다.
-- key 와 change 는 MySQL의 예약어라서 열 이름을 쓸 때 ` 로 감싼다.
-- 규칙을 어기면 트리거가 SIGNAL 로 문장을 거절한다. 거절된 문장은 아무것도 남기지 않는다.

CREATE TABLE projects (
  `key`      VARCHAR(40)  NOT NULL,
  label      VARCHAR(200) NOT NULL,
  created_at BIGINT       NOT NULL,
  PRIMARY KEY (`key`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_bin;

-- 역할과 종류는 프로젝트마다 따로 둔다. 새 프로젝트는 기본 틀(_template)이나 기존 프로젝트에서 복사해 시작한다.
CREATE TABLE roles (
  project    VARCHAR(40)  NOT NULL,
  `key`      VARCHAR(40)  NOT NULL,
  label      VARCHAR(200) NOT NULL,
  active     TINYINT      NOT NULL DEFAULT 1,
  updated_by VARCHAR(100) NOT NULL,
  updated_at BIGINT       NOT NULL,
  PRIMARY KEY (project, `key`),
  CONSTRAINT ck_roles_active CHECK (active IN (0,1)),
  CONSTRAINT fk_roles_project FOREIGN KEY (project) REFERENCES projects(`key`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_bin;

CREATE TABLE kinds (
  project        VARCHAR(40)  NOT NULL,
  `key`          VARCHAR(40)  NOT NULL,
  label          VARCHAR(200) NOT NULL,
  needs_approval TINYINT      NOT NULL DEFAULT 0,
  needs_reason   TINYINT      NOT NULL DEFAULT 0,
  active         TINYINT      NOT NULL DEFAULT 1,
  updated_by     VARCHAR(100) NOT NULL,
  updated_at     BIGINT       NOT NULL,
  PRIMARY KEY (project, `key`),
  CONSTRAINT ck_kinds_needs_approval CHECK (needs_approval IN (0,1)),
  CONSTRAINT ck_kinds_needs_reason CHECK (needs_reason IN (0,1)),
  CONSTRAINT ck_kinds_active CHECK (active IN (0,1)),
  CONSTRAINT fk_kinds_project FOREIGN KEY (project) REFERENCES projects(`key`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_bin;

-- 프로젝트 세팅(역할, 종류)이 바뀐 기록. DB가 쓴다.
CREATE TABLE project_history (
  id         BIGINT       NOT NULL AUTO_INCREMENT,
  project    VARCHAR(40)  NOT NULL,
  target     VARCHAR(10)  NOT NULL,
  `key`      VARCHAR(40)  NOT NULL,
  changed_by VARCHAR(100) NOT NULL,
  snapshot   TEXT         NOT NULL,
  changed_at BIGINT       NOT NULL,
  PRIMARY KEY (id),
  CONSTRAINT ck_project_history_target CHECK (target IN ('role','kind')),
  CONSTRAINT fk_project_history_project FOREIGN KEY (project) REFERENCES projects(`key`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_bin;

-- valid_title 과 valid_replaces 는 유효 항목일 때만 값이 있는 계산 열이다.
-- 여기에 유니크 인덱스를 걸어서 "유효 항목 가운데서만 하나"를 DB가 지킨다.
CREATE TABLE items (
  id             BIGINT       NOT NULL AUTO_INCREMENT,
  project        VARCHAR(40)  NOT NULL,
  title          VARCHAR(120) NOT NULL,
  kind           VARCHAR(40)  NOT NULL,
  status         VARCHAR(10)  NOT NULL,
  summary        VARCHAR(300) NOT NULL,
  body           MEDIUMTEXT   NOT NULL DEFAULT (''),
  reason         TEXT,
  author         VARCHAR(100) NOT NULL,
  via            VARCHAR(10)  NOT NULL,
  approved_by    VARCHAR(100),
  approved_at    BIGINT,
  replaces       BIGINT,
  replaced_by    BIGINT,
  created_at     BIGINT       NOT NULL,
  updated_at     BIGINT       NOT NULL,
  updated_by     VARCHAR(100) NOT NULL,
  updated_via    VARCHAR(10)  NOT NULL,
  valid_title    VARCHAR(120) GENERATED ALWAYS AS (IF(status = 'valid', title, NULL)) VIRTUAL,
  valid_replaces BIGINT       GENERATED ALWAYS AS (IF(status = 'valid', replaces, NULL)) VIRTUAL,
  PRIMARY KEY (id),
  UNIQUE KEY uq_items_id_project (id, project),
  -- 제목이 같은 유효 항목은 프로젝트에 하나만 둔다.
  UNIQUE KEY uq_items_valid_title (project, valid_title),
  -- 한 항목을 대신하는 유효 항목도 하나만 둔다.
  UNIQUE KEY uq_items_valid_replaces (valid_replaces),
  KEY idx_items_list (project, status, updated_at),
  CONSTRAINT ck_items_title CHECK (CHAR_LENGTH(title) BETWEEN 1 AND 120),
  CONSTRAINT ck_items_summary CHECK (CHAR_LENGTH(summary) BETWEEN 1 AND 300),
  CONSTRAINT ck_items_status CHECK (status IN ('review','valid','retired')),
  CONSTRAINT ck_items_via CHECK (via IN ('agent','human')),
  CONSTRAINT ck_items_updated_via CHECK (updated_via IN ('agent','human')),
  CONSTRAINT ck_items_replaced_retired CHECK (replaced_by IS NULL OR status = 'retired'),
  CONSTRAINT ck_items_approved_pair CHECK ((approved_by IS NULL) = (approved_at IS NULL)),
  CONSTRAINT ck_items_updated_after CHECK (updated_at >= created_at),
  CONSTRAINT fk_items_project FOREIGN KEY (project) REFERENCES projects(`key`),
  CONSTRAINT fk_items_kind FOREIGN KEY (project, kind) REFERENCES kinds(project, `key`),
  CONSTRAINT fk_items_replaces FOREIGN KEY (replaces, project) REFERENCES items(id, project),
  CONSTRAINT fk_items_replaced_by FOREIGN KEY (replaced_by, project) REFERENCES items(id, project)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_bin;

CREATE TABLE item_roles (
  item_id BIGINT      NOT NULL,
  project VARCHAR(40) NOT NULL,
  role    VARCHAR(40) NOT NULL,
  PRIMARY KEY (item_id, role),
  KEY idx_item_roles_role (role),
  CONSTRAINT fk_item_roles_item FOREIGN KEY (item_id, project) REFERENCES items(id, project),
  CONSTRAINT fk_item_roles_role FOREIGN KEY (project, role) REFERENCES roles(project, `key`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_bin;

CREATE TABLE item_history (
  id         BIGINT       NOT NULL AUTO_INCREMENT,
  item_id    BIGINT       NOT NULL,
  `change`   VARCHAR(10)  NOT NULL,
  changed_by VARCHAR(100) NOT NULL,
  via        VARCHAR(10)  NOT NULL,
  snapshot   MEDIUMTEXT   NOT NULL,
  changed_at BIGINT       NOT NULL,
  PRIMARY KEY (id),
  KEY idx_history_item (item_id, id),
  CONSTRAINT ck_item_history_change CHECK (`change` IN ('create','approve','reject','retire','edit')),
  CONSTRAINT ck_item_history_via CHECK (via IN ('agent','human')),
  CONSTRAINT fk_item_history_item FOREIGN KEY (item_id) REFERENCES items(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_bin;

CREATE TABLE work_logs (
  id           BIGINT        NOT NULL AUTO_INCREMENT,
  project      VARCHAR(40)   NOT NULL,
  author       VARCHAR(100)  NOT NULL,
  agent_role   VARCHAR(40)   NOT NULL,
  summary      VARCHAR(200)  NOT NULL,
  changed      VARCHAR(1000) NOT NULL,
  next_role    VARCHAR(40),
  handoff_note TEXT,
  branch       TEXT,
  pr           TEXT,
  created_at   BIGINT        NOT NULL,
  PRIMARY KEY (id),
  UNIQUE KEY uq_work_logs_id_project (id, project),
  KEY idx_logs_handoff (project, next_role, created_at),
  CONSTRAINT ck_work_logs_summary CHECK (CHAR_LENGTH(summary) BETWEEN 1 AND 200),
  CONSTRAINT ck_work_logs_changed CHECK (CHAR_LENGTH(changed) BETWEEN 1 AND 1000),
  CONSTRAINT ck_work_logs_handoff CHECK (next_role IS NULL OR (handoff_note IS NOT NULL AND CHAR_LENGTH(handoff_note) > 0)),
  CONSTRAINT fk_work_logs_project FOREIGN KEY (project) REFERENCES projects(`key`),
  CONSTRAINT fk_work_logs_role FOREIGN KEY (project, agent_role) REFERENCES roles(project, `key`),
  CONSTRAINT fk_work_logs_next_role FOREIGN KEY (project, next_role) REFERENCES roles(project, `key`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_bin;

CREATE TABLE work_log_items (
  log_id  BIGINT      NOT NULL,
  item_id BIGINT      NOT NULL,
  project VARCHAR(40) NOT NULL,
  PRIMARY KEY (log_id, item_id),
  CONSTRAINT fk_work_log_items_log FOREIGN KEY (log_id, project) REFERENCES work_logs(id, project),
  CONSTRAINT fk_work_log_items_item FOREIGN KEY (item_id, project) REFERENCES items(id, project)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_bin;

DELIMITER $$

-- 지우지 못하는 것: 항목, 변경 이력, 작업 기록. 변경 이력과 작업 기록은 고치지도 못한다.
CREATE TRIGGER items_no_delete BEFORE DELETE ON items FOR EACH ROW
BEGIN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'items are never deleted; retire instead'; END$$
CREATE TRIGGER history_no_delete BEFORE DELETE ON item_history FOR EACH ROW
BEGIN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'history is never deleted'; END$$
CREATE TRIGGER history_no_update BEFORE UPDATE ON item_history FOR EACH ROW
BEGIN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'history is never changed'; END$$
CREATE TRIGGER logs_no_delete BEFORE DELETE ON work_logs FOR EACH ROW
BEGIN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'work logs are never deleted'; END$$
CREATE TRIGGER logs_no_update BEFORE UPDATE ON work_logs FOR EACH ROW
BEGIN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'work logs are never changed; add a new log'; END$$
CREATE TRIGGER log_items_no_delete BEFORE DELETE ON work_log_items FOR EACH ROW
BEGIN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'work log links are never deleted'; END$$
CREATE TRIGGER log_items_no_update BEFORE UPDATE ON work_log_items FOR EACH ROW
BEGIN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'work log links are never changed'; END$$

-- 새 항목이 지켜야 하는 것.
CREATE TRIGGER items_before_insert BEFORE INSERT ON items FOR EACH ROW
BEGIN
  DECLARE v_needs_approval INT DEFAULT NULL;
  DECLARE v_needs_reason INT DEFAULT NULL;

  -- 대체는 지금 유효한 항목에 대해서만 제안한다.
  IF NEW.replaces IS NOT NULL
     AND NOT EXISTS (SELECT 1 FROM items o
                     WHERE o.id = NEW.replaces AND o.project = NEW.project AND o.status = 'valid') THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'the item to replace is not valid any more';
  END IF;
  -- 새 항목은 만든 사람이 곧 마지막으로 바꾼 사람이다.
  IF NEW.updated_by <> NEW.author OR NEW.updated_via <> NEW.via THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'a new item starts with updated_by = author';
  END IF;

  SELECT needs_approval, needs_reason INTO v_needs_approval, v_needs_reason
    FROM kinds WHERE project = NEW.project AND `key` = NEW.kind;
  -- 승인이 필요한 종류는 사람이 승인해야 유효가 된다.
  IF NEW.status = 'valid' AND v_needs_approval = 1
     AND (NEW.approved_by IS NULL OR NEW.via <> 'human') THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'this kind needs human approval before it is valid';
  END IF;
  -- 이유가 필수인 종류는 이유가 있어야 한다.
  IF v_needs_reason = 1 AND CHAR_LENGTH(TRIM(IFNULL(NEW.reason, ''))) = 0 THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'this kind needs a reason';
  END IF;
END$$

-- 항목을 바꿀 때 지켜야 하는 것.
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
  IF v_needs_reason = 1 AND CHAR_LENGTH(TRIM(IFNULL(NEW.reason, ''))) = 0 THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'this kind needs a reason';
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

-- 변경 이력은 DB가 쓴다. 서버 코드가 빠뜨릴 수 없다.
CREATE TRIGGER items_history_insert AFTER INSERT ON items FOR EACH ROW
BEGIN
  INSERT INTO item_history(item_id, `change`, changed_by, via, snapshot, changed_at)
  VALUES (NEW.id, 'create', NEW.updated_by, NEW.updated_via,
    JSON_OBJECT('title', NEW.title, 'kind', NEW.kind, 'status', NEW.status,
                'summary', NEW.summary, 'body', NEW.body, 'reason', NEW.reason,
                'approved_by', NEW.approved_by, 'replaces', NEW.replaces,
                'replaced_by', NEW.replaced_by),
    NEW.updated_at);
END$$
CREATE TRIGGER items_history_update AFTER UPDATE ON items FOR EACH ROW
BEGIN
  INSERT INTO item_history(item_id, `change`, changed_by, via, snapshot, changed_at)
  VALUES (NEW.id,
    CASE WHEN OLD.status = 'review' AND NEW.status = 'valid'   THEN 'approve'
         WHEN OLD.status = 'review' AND NEW.status = 'retired' THEN 'reject'
         WHEN OLD.status = 'valid'  AND NEW.status = 'retired' THEN 'retire'
         ELSE 'edit' END,
    NEW.updated_by, NEW.updated_via,
    JSON_OBJECT('title', NEW.title, 'kind', NEW.kind, 'status', NEW.status,
                'summary', NEW.summary, 'body', NEW.body, 'reason', NEW.reason,
                'approved_by', NEW.approved_by, 'replaces', NEW.replaces,
                'replaced_by', NEW.replaced_by),
    NEW.updated_at);
END$$

-- 프로젝트, 역할, 종류는 지우지 못한다. 안 쓰는 역할과 종류는 active를 0으로 둔다.
CREATE TRIGGER projects_no_delete BEFORE DELETE ON projects FOR EACH ROW
BEGIN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'projects are never deleted'; END$$
CREATE TRIGGER roles_no_delete BEFORE DELETE ON roles FOR EACH ROW
BEGIN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'roles are never deleted; set active = 0'; END$$
CREATE TRIGGER kinds_no_delete BEFORE DELETE ON kinds FOR EACH ROW
BEGIN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'kinds are never deleted; set active = 0'; END$$
CREATE TRIGGER project_history_no_delete BEFORE DELETE ON project_history FOR EACH ROW
BEGIN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'project history is never deleted'; END$$
CREATE TRIGGER project_history_no_update BEFORE UPDATE ON project_history FOR EACH ROW
BEGIN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'project history is never changed'; END$$
CREATE TRIGGER roles_history_insert AFTER INSERT ON roles FOR EACH ROW
BEGIN
  INSERT INTO project_history(project, target, `key`, changed_by, snapshot, changed_at)
  VALUES (NEW.project, 'role', NEW.`key`, NEW.updated_by,
    JSON_OBJECT('label', NEW.label, 'active', NEW.active), NEW.updated_at);
END$$
CREATE TRIGGER roles_history_update AFTER UPDATE ON roles FOR EACH ROW
BEGIN
  INSERT INTO project_history(project, target, `key`, changed_by, snapshot, changed_at)
  VALUES (NEW.project, 'role', NEW.`key`, NEW.updated_by,
    JSON_OBJECT('label', NEW.label, 'active', NEW.active), NEW.updated_at);
END$$
CREATE TRIGGER kinds_history_insert AFTER INSERT ON kinds FOR EACH ROW
BEGIN
  INSERT INTO project_history(project, target, `key`, changed_by, snapshot, changed_at)
  VALUES (NEW.project, 'kind', NEW.`key`, NEW.updated_by,
    JSON_OBJECT('label', NEW.label, 'needs_approval', NEW.needs_approval,
                'needs_reason', NEW.needs_reason, 'active', NEW.active), NEW.updated_at);
END$$
CREATE TRIGGER kinds_history_update AFTER UPDATE ON kinds FOR EACH ROW
BEGIN
  INSERT INTO project_history(project, target, `key`, changed_by, snapshot, changed_at)
  VALUES (NEW.project, 'kind', NEW.`key`, NEW.updated_by,
    JSON_OBJECT('label', NEW.label, 'needs_approval', NEW.needs_approval,
                'needs_reason', NEW.needs_reason, 'active', NEW.active), NEW.updated_at);
END$$

DELIMITER ;

-- 기본 틀. 새 프로젝트는 여기서 역할과 종류를 복사한다. 역할 일곱 개는 임시 값이다.
INSERT INTO projects(`key`, label, created_at) VALUES ('_template', '기본 틀', 0);
INSERT INTO roles(project, `key`, label, updated_by, updated_at) VALUES
 ('_template','common','공통','system',0),('_template','planning','기획','system',0),
 ('_template','design','디자인','system',0),('_template','frontend','프론트','system',0),
 ('_template','backend','백엔드','system',0),('_template','qa','QA','system',0),
 ('_template','docs','문서','system',0);
INSERT INTO kinds(project, `key`, label, needs_approval, needs_reason, updated_by, updated_at) VALUES
 ('_template','decision','결정',1,1,'system',0),('_template','rule','규칙',1,0,'system',0),
 ('_template','contract','파트 간 약속',1,0,'system',0),
 ('_template','game_design','게임 기획',0,0,'system',0),('_template','term','용어',0,0,'system',0);

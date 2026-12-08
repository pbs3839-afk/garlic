-- 0016_tasks.sql : 할 일 (MySQL 8.4)
-- 프로젝트에 필요한 일을 두고, 사람이 가져가면 그 일의 담당자가 된다(FT-25, 결정 항목 #5). 설계는 docs/tasks.md.
-- items에 종류를 더하지 않고 새 테이블로 둔 이유도 그 문서에 있다. 열과 상태의 뜻이 다르고 바뀌는 속도가 달라서다.
--
-- status
--   open    : 열림. 담당자가 없다.
--   taken   : 맡음. 담당자가 하나 있다. 남이 맡은 일은 담당자가 내려놓아야(open) 다른 사람이 가져간다.
--   done    : 끝남. 사람이 끝내기를 눌렀다.
--   dropped : 취소. 하지 않기로 했다.
-- 끝났거나 취소한 일은 다시 열지 않는다. 다시 할 일이면 새로 만든다.
--
-- assignee 는 project_people.name 이다. 작업 중 표시(work_claims.author)와 작업 기록(work_logs.author)에 남는 이름과 같다.
-- due_on 은 마감 날짜다. 시각이 아니라 날짜라서 다른 열과 달리 DATE로 둔다(사람마다 시간대가 달라도 같은 날로 보인다).

CREATE TABLE tasks (
  id          BIGINT       NOT NULL AUTO_INCREMENT,
  project     VARCHAR(40)  NOT NULL,
  title       VARCHAR(120) NOT NULL,
  body        TEXT         NOT NULL DEFAULT (''),
  role        VARCHAR(40),
  due_on      DATE,
  status      VARCHAR(10)  NOT NULL DEFAULT 'open',
  assignee    VARCHAR(40),
  taken_at    BIGINT,
  created_by  VARCHAR(100) NOT NULL,
  created_via VARCHAR(10)  NOT NULL,
  created_at  BIGINT       NOT NULL,
  updated_by  VARCHAR(100) NOT NULL,
  updated_at  BIGINT       NOT NULL,
  closed_by   VARCHAR(100),
  closed_at   BIGINT,
  PRIMARY KEY (id),
  UNIQUE KEY uq_tasks_id_project (id, project),
  KEY idx_tasks_list (project, status, updated_at),
  KEY idx_tasks_assignee (project, assignee, status),
  CONSTRAINT ck_tasks_title CHECK (CHAR_LENGTH(TRIM(title)) BETWEEN 1 AND 120),
  CONSTRAINT ck_tasks_body CHECK (CHAR_LENGTH(body) <= 4000),
  CONSTRAINT ck_tasks_status CHECK (status IN ('open','taken','done','dropped')),
  CONSTRAINT ck_tasks_created_via CHECK (created_via IN ('human','agent')),
  -- 열린 일에는 담당자가 없고, 맡은 일에는 담당자가 있다. 담당자는 열 하나라 둘이 될 수 없다.
  CONSTRAINT ck_tasks_open_free CHECK (status <> 'open' OR assignee IS NULL),
  CONSTRAINT ck_tasks_taken_assignee CHECK (status <> 'taken' OR assignee IS NOT NULL),
  CONSTRAINT ck_tasks_taken_at CHECK ((assignee IS NULL) = (taken_at IS NULL)),
  CONSTRAINT ck_tasks_closed CHECK ((status IN ('done','dropped')) = (closed_at IS NOT NULL)),
  CONSTRAINT ck_tasks_closed_by CHECK ((closed_by IS NULL) = (closed_at IS NULL)),
  CONSTRAINT ck_tasks_updated CHECK (updated_at >= created_at),
  CONSTRAINT fk_tasks_project FOREIGN KEY (project) REFERENCES projects(`key`),
  CONSTRAINT fk_tasks_role FOREIGN KEY (project, role) REFERENCES roles(project, `key`),
  CONSTRAINT fk_tasks_assignee FOREIGN KEY (project, assignee) REFERENCES project_people(project, name)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_bin;

-- 바뀐 것은 모두 남는다. items의 item_history와 같이 트리거가 쓴다.
CREATE TABLE task_history (
  id         BIGINT       NOT NULL AUTO_INCREMENT,
  task_id    BIGINT       NOT NULL,
  `change`   VARCHAR(10)  NOT NULL,
  changed_by VARCHAR(100) NOT NULL,
  snapshot   TEXT         NOT NULL,
  changed_at BIGINT       NOT NULL,
  PRIMARY KEY (id),
  KEY idx_task_history_task (task_id, id),
  CONSTRAINT ck_task_history_change CHECK (`change` IN ('create','take','release','done','drop','edit')),
  CONSTRAINT fk_task_history_task FOREIGN KEY (task_id) REFERENCES tasks(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_bin;

DELIMITER $$

CREATE TRIGGER tasks_no_delete BEFORE DELETE ON tasks FOR EACH ROW
BEGIN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'tasks are never deleted; drop them instead'; END$$
CREATE TRIGGER task_history_no_delete BEFORE DELETE ON task_history FOR EACH ROW
BEGIN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'task history is never deleted'; END$$
CREATE TRIGGER task_history_no_update BEFORE UPDATE ON task_history FOR EACH ROW
BEGIN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'task history is never changed'; END$$

CREATE TRIGGER tasks_before_insert BEFORE INSERT ON tasks FOR EACH ROW
BEGIN
  IF NEW.project = '_template' THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'the template project has no tasks';
  END IF;
  -- 할 일은 열린 채로 만든다. 가져가기는 따로 한다. 이력에 누가 가져갔는지 남기려는 것이다.
  IF NEW.status <> 'open' THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'a task starts open; take it after creating';
  END IF;
  IF NEW.updated_at <> NEW.created_at OR NEW.updated_by <> NEW.created_by THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'a new task is updated by its creator at creation';
  END IF;
END$$

CREATE TRIGGER tasks_before_update BEFORE UPDATE ON tasks FOR EACH ROW
BEGIN
  -- 끝났거나 취소한 일은 그대로 둔다. 다시 할 일이면 새로 만든다.
  IF OLD.status IN ('done','dropped') THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'closed tasks stay closed; create a new task';
  END IF;
  -- 누가 어느 프로젝트에 언제 만들었는지는 바꾸지 않는다.
  IF NEW.id <> OLD.id OR NEW.project <> OLD.project OR NEW.created_by <> OLD.created_by
     OR NEW.created_via <> OLD.created_via OR NEW.created_at <> OLD.created_at THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'task creator cannot change';
  END IF;
  IF NEW.updated_at < OLD.updated_at THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'updated_at cannot go back';
  END IF;
  -- 남이 맡은 일을 바로 가져오지 못한다. 담당자가 내려놓거나 주인, 승인자가 담당을 푼 뒤(open) 가져간다.
  IF OLD.assignee IS NOT NULL AND NEW.assignee IS NOT NULL AND NEW.assignee <> OLD.assignee THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'task is taken by someone else; release it first';
  END IF;
  -- 같은 담당이 이어지면 가져간 시각도 그대로다.
  IF OLD.assignee IS NOT NULL AND NEW.assignee = OLD.assignee AND NOT (NEW.taken_at <=> OLD.taken_at) THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'taken_at stays while the assignee stays';
  END IF;
  -- 새로 가져가는 사람은 지금 이 프로젝트에 들어와 있어야 한다.
  IF NEW.assignee IS NOT NULL AND NOT (OLD.assignee <=> NEW.assignee)
     AND NOT EXISTS (SELECT 1 FROM project_people p WHERE p.project = NEW.project AND p.name = NEW.assignee
                     AND p.status = 'active') THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'only an active person of the project can take a task';
  END IF;
END$$

CREATE TRIGGER tasks_history_insert AFTER INSERT ON tasks FOR EACH ROW
BEGIN
  INSERT INTO task_history(task_id, `change`, changed_by, snapshot, changed_at)
  VALUES (NEW.id, 'create', NEW.updated_by,
    JSON_OBJECT('title', NEW.title, 'body', NEW.body, 'role', NEW.role, 'due_on', NEW.due_on,
                'status', NEW.status, 'assignee', NEW.assignee),
    NEW.updated_at);
END$$

CREATE TRIGGER tasks_history_update AFTER UPDATE ON tasks FOR EACH ROW
BEGIN
  INSERT INTO task_history(task_id, `change`, changed_by, snapshot, changed_at)
  VALUES (NEW.id,
    CASE WHEN NEW.status = 'done'    THEN 'done'
         WHEN NEW.status = 'dropped' THEN 'drop'
         WHEN OLD.status = 'open'  AND NEW.status = 'taken' THEN 'take'
         WHEN OLD.status = 'taken' AND NEW.status = 'open'  THEN 'release'
         ELSE 'edit' END,
    NEW.updated_by,
    JSON_OBJECT('title', NEW.title, 'body', NEW.body, 'role', NEW.role, 'due_on', NEW.due_on,
                'status', NEW.status, 'assignee', NEW.assignee),
    NEW.updated_at);
END$$

DELIMITER ;

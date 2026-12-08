-- 0014_project_label_history.sql : 프로젝트 이름을 바꾼 것도 project_history에 남긴다 (MySQL 8.4)
-- 지금까지 project_history는 역할과 종류가 바뀐 것만 남겼다. 2026-11-18에 사람이 정했다(Garlic 항목 #2).
-- projects에 마지막으로 이름을 바꾼 사람과 시각을 두고, 이름이 바뀌면 DB가 target 'project'로 기록을 남긴다.
-- 기록의 key 열에는 프로젝트 키를 적는다. snapshot에는 바뀐 뒤의 이름(label)과 앞의 이름(before)을 둔다.
-- 이름이 아닌 것(space_id)을 바꿀 때는 남기지 않는다.

ALTER TABLE projects
  ADD COLUMN updated_by VARCHAR(100) NOT NULL DEFAULT 'system',
  ADD COLUMN updated_at BIGINT       NOT NULL DEFAULT 0;

UPDATE projects SET updated_at = created_at;

ALTER TABLE project_history
  DROP CHECK ck_project_history_target,
  ADD CONSTRAINT ck_project_history_target CHECK (target IN ('role','kind','project'));

DELIMITER $$

-- 이름을 바꿀 때는 시각을 올린다. 누가 언제 바꿨는지 빠뜨리지 않게 하려는 것이다.
CREATE TRIGGER projects_before_update BEFORE UPDATE ON projects FOR EACH ROW
BEGIN
  IF NEW.label <> OLD.label AND NEW.updated_at <= OLD.updated_at THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'renaming a project sets updated_at and updated_by';
  END IF;
END$$

CREATE TRIGGER projects_history_update AFTER UPDATE ON projects FOR EACH ROW
BEGIN
  IF NEW.label <> OLD.label THEN
    INSERT INTO project_history(project, target, `key`, changed_by, snapshot, changed_at)
    VALUES (NEW.`key`, 'project', NEW.`key`, NEW.updated_by,
      JSON_OBJECT('label', NEW.label, 'before', OLD.label), NEW.updated_at);
  END IF;
END$$

DELIMITER ;

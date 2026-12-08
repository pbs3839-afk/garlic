-- 0003_roles_for_all.sql : 모든 역할에게 보이는 역할 (MySQL 8.4)
-- for_all 이 1인 역할에 연결된 항목은 brief가 어느 역할로 부르든 준다.
-- 프로젝트마다 따로 정한다. 서버 코드에는 역할 키를 적지 않고 이 값을 읽는다.

ALTER TABLE roles
  ADD COLUMN for_all TINYINT NOT NULL DEFAULT 0 AFTER active,
  ADD CONSTRAINT ck_roles_for_all CHECK (for_all IN (0,1));

-- 세팅 변경 이력에 for_all 도 남긴다. MySQL은 트리거를 고치지 못해서 지우고 다시 만든다.
DROP TRIGGER roles_history_insert;
DROP TRIGGER roles_history_update;

DELIMITER $$

CREATE TRIGGER roles_history_insert AFTER INSERT ON roles FOR EACH ROW
BEGIN
  INSERT INTO project_history(project, target, `key`, changed_by, snapshot, changed_at)
  VALUES (NEW.project, 'role', NEW.`key`, NEW.updated_by,
    JSON_OBJECT('label', NEW.label, 'active', NEW.active, 'for_all', NEW.for_all), NEW.updated_at);
END$$
CREATE TRIGGER roles_history_update AFTER UPDATE ON roles FOR EACH ROW
BEGIN
  INSERT INTO project_history(project, target, `key`, changed_by, snapshot, changed_at)
  VALUES (NEW.project, 'role', NEW.`key`, NEW.updated_by,
    JSON_OBJECT('label', NEW.label, 'active', NEW.active, 'for_all', NEW.for_all), NEW.updated_at);
END$$

DELIMITER ;

-- 기본 틀의 공통 역할을 켠다. 기본 틀에서 복사해 간 프로젝트의 공통 역할도 같이 켠다.
-- 바꾼 것은 위의 트리거가 세팅 변경 이력에 남긴다.
UPDATE roles SET for_all = 1, updated_by = 'system', updated_at = UNIX_TIMESTAMP() * 1000 WHERE `key` = 'common';

-- 0004_setting_kind.sql : AI 세팅을 담는 종류 (MySQL 8.4)
-- AI 세팅(스킬, 플러그인, MCP 서버 같은 것)은 새 테이블을 만들지 않고 지식 항목으로 둔다.
-- is_setting 이 1인 종류의 항목은 list_settings가 돌려주고 brief에는 싣지 않는다.
-- 프로젝트마다 따로 정한다. 서버 코드에는 종류 키를 적지 않고 이 값을 읽는다.

ALTER TABLE kinds
  ADD COLUMN is_setting TINYINT NOT NULL DEFAULT 0 AFTER needs_reason,
  ADD CONSTRAINT ck_kinds_is_setting CHECK (is_setting IN (0,1));

-- 세팅 변경 이력에 is_setting 도 남긴다. MySQL은 트리거를 고치지 못해서 지우고 다시 만든다.
DROP TRIGGER kinds_history_insert;
DROP TRIGGER kinds_history_update;

DELIMITER $$

CREATE TRIGGER kinds_history_insert AFTER INSERT ON kinds FOR EACH ROW
BEGIN
  INSERT INTO project_history(project, target, `key`, changed_by, snapshot, changed_at)
  VALUES (NEW.project, 'kind', NEW.`key`, NEW.updated_by,
    JSON_OBJECT('label', NEW.label, 'needs_approval', NEW.needs_approval,
                'needs_reason', NEW.needs_reason, 'is_setting', NEW.is_setting,
                'active', NEW.active), NEW.updated_at);
END$$
CREATE TRIGGER kinds_history_update AFTER UPDATE ON kinds FOR EACH ROW
BEGIN
  INSERT INTO project_history(project, target, `key`, changed_by, snapshot, changed_at)
  VALUES (NEW.project, 'kind', NEW.`key`, NEW.updated_by,
    JSON_OBJECT('label', NEW.label, 'needs_approval', NEW.needs_approval,
                'needs_reason', NEW.needs_reason, 'is_setting', NEW.is_setting,
                'active', NEW.active), NEW.updated_at);
END$$

DELIMITER ;

-- 기본 틀과 이미 있는 프로젝트에 AI 세팅 종류를 넣는다. 사람이 승인해야 유효가 된다.
-- setting 이라는 키를 이미 쓰는 프로젝트는 건너뛴다. 넣은 것은 위의 트리거가 세팅 변경 이력에 남긴다.
INSERT INTO kinds(project, `key`, label, needs_approval, needs_reason, is_setting, updated_by, updated_at)
  SELECT p.`key`, 'setting', 'AI 세팅', 1, 0, 1, 'system', UNIX_TIMESTAMP() * 1000
  FROM projects p
  WHERE NOT EXISTS (SELECT 1 FROM kinds k WHERE k.project = p.`key` AND k.`key` = 'setting');

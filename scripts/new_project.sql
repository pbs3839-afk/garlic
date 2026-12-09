-- 새 프로젝트 만들기. :key, :label, :from(복사할 프로젝트. 처음엔 _template), :by(만드는 사람), :now 를 채워 한 묶음으로 보낸다.
-- 마지막 두 문장은 복사한 역할과 종류를 변경 이력(project_history)에 적는다. 이력은 서버 코드가 쓴다(결정 #29).
INSERT INTO projects(`key`, label, created_at) VALUES (:key, :label, :now);
INSERT INTO roles(project, `key`, label, active, for_all, updated_by, updated_at)
  SELECT :key, `key`, label, active, for_all, :by, :now FROM roles WHERE project = :from;
INSERT INTO kinds(project, `key`, label, needs_approval, needs_reason, is_setting, active, updated_by, updated_at)
  SELECT :key, `key`, label, needs_approval, needs_reason, is_setting, active, :by, :now FROM kinds WHERE project = :from;
INSERT INTO project_history(project, target, `key`, changed_by, snapshot, changed_at)
  SELECT project, 'role', `key`, updated_by, JSON_OBJECT('label', label, 'active', active, 'for_all', for_all, 'suggest_skills', suggest_skills), updated_at
  FROM roles WHERE project = :key;
INSERT INTO project_history(project, target, `key`, changed_by, snapshot, changed_at)
  SELECT project, 'kind', `key`, updated_by, JSON_OBJECT('label', label, 'needs_approval', needs_approval,
  'needs_reason', needs_reason, 'is_setting', is_setting, 'active', active), updated_at
  FROM kinds WHERE project = :key;

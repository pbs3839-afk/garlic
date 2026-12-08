-- 0032_setting_choices.sql : 필수 세팅과 선택 세팅, 선택 세팅 묶음, 팀원마다 고른 선택 세팅 (MySQL 8.4)
--
-- 승인된 AI 세팅(kinds.is_setting = 1)은 필수거나 선택이다.
--   필수: 그 역할의 에이전트가 모두 쓴다. setting_options에 줄이 없거나 mode = 'required'다.
--   선택: 그 역할의 팀원이 각자 골라 쓰는 후보다. setting_options의 mode = 'optional'이다.
-- 이 파일 전에 승인된 세팅은 setting_options에 줄이 없으니 모두 필수로 남는다. 데이터를 옮기지 않는다.
--
-- 선택 세팅은 묶음(setting_groups)에 넣을 수 있다. 묶음 없이 혼자 있는 선택 세팅도 된다.
--   pick = 'one'  : 묶음에서 하나만 고른다. 다른 것을 고르면 앞의 것은 풀린다(서버 코드가 한 묶음 안에서 처리한다).
--   pick = 'many' : 묶음에서 여러 개를 고를 수 있다.
--
-- 고른 기록(setting_picks)은 토큰 주인의 이름(members.name, project_people.name과 같은 이름)마다 하나다.
-- 풀어도 줄을 지우지 않고 picked를 0으로 둔다. 다시 고르면 1로 돌린다.
-- 세 표 모두 줄을 지우지 않는다. 묶음은 비어 있으면 화면에 나오지 않는다.

CREATE TABLE setting_groups (
  id         BIGINT       NOT NULL AUTO_INCREMENT,
  project    VARCHAR(40)  NOT NULL,
  label      VARCHAR(60)  NOT NULL,
  pick       VARCHAR(8)   NOT NULL,
  created_by VARCHAR(100) NOT NULL,
  created_at BIGINT       NOT NULL,
  updated_by VARCHAR(100) NOT NULL,
  updated_at BIGINT       NOT NULL,
  PRIMARY KEY (id),
  UNIQUE KEY uq_setting_groups_id_project (id, project),
  UNIQUE KEY uq_setting_groups_label (project, label),
  CONSTRAINT ck_setting_groups_pick CHECK (pick IN ('one','many')),
  CONSTRAINT ck_setting_groups_label CHECK (CHAR_LENGTH(label) BETWEEN 1 AND 60),
  CONSTRAINT fk_setting_groups_project FOREIGN KEY (project) REFERENCES projects(`key`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_bin;

CREATE TABLE setting_options (
  item_id    BIGINT       NOT NULL,
  project    VARCHAR(40)  NOT NULL,
  mode       VARCHAR(10)  NOT NULL,
  group_id   BIGINT       NULL,
  updated_by VARCHAR(100) NOT NULL,
  updated_at BIGINT       NOT NULL,
  PRIMARY KEY (item_id),
  KEY idx_setting_options_project (project, mode),
  CONSTRAINT ck_setting_options_mode CHECK (mode IN ('required','optional')),
  CONSTRAINT ck_setting_options_group CHECK (mode = 'optional' OR group_id IS NULL),
  CONSTRAINT fk_setting_options_item FOREIGN KEY (item_id, project) REFERENCES items(id, project),
  CONSTRAINT fk_setting_options_group FOREIGN KEY (group_id, project) REFERENCES setting_groups(id, project)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_bin;

CREATE TABLE setting_picks (
  item_id     BIGINT       NOT NULL,
  project     VARCHAR(40)  NOT NULL,
  person      VARCHAR(100) NOT NULL,
  picked      TINYINT      NOT NULL,
  updated_via VARCHAR(10)  NOT NULL,
  updated_at  BIGINT       NOT NULL,
  PRIMARY KEY (item_id, person),
  KEY idx_setting_picks_person (project, person, picked),
  CONSTRAINT ck_setting_picks_picked CHECK (picked IN (0, 1)),
  CONSTRAINT ck_setting_picks_via CHECK (updated_via IN ('human','agent')),
  CONSTRAINT ck_setting_picks_person CHECK (CHAR_LENGTH(person) BETWEEN 1 AND 100),
  CONSTRAINT fk_setting_picks_item FOREIGN KEY (item_id, project) REFERENCES items(id, project)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_bin;

-- 0033_skill_suggest.sql : GitHub 스킬 추천. 파트마다 켜는 스위치, 바깥으로 보낸 검색 기록, 추천 기록 (MySQL 8.4)
-- 설계: 노션 "GitHub 스킬 추천과 켜고 끄기 (설계)" (2026-12-09 사람 승인).
--
-- roles.suggest_skills : 그 파트의 에이전트가 find_skills와 recommend_setting을 쓸 수 있는지. 기본 0(꺼짐).
--                        주인이 설정의 파트 표에서 켠다. 바뀌면 project_history의 role 줄에 남는다.
-- skill_searches       : find_skills가 GitHub로 보낸 검색어. 무엇이 바깥으로 나갔는지 남기고 하루 한도를 센다. 고치거나 지우지 않는다.
-- setting_recommendations : recommend_setting이 올린 AI 세팅 항목 하나에 줄 하나. 출처(저장소, 파일 경로, 고정 커밋)와 근거를 둔다.
--                        같은 출처는 프로젝트마다 한 번만 추천한다(승인, 검토 대기, 반려 모두). 고치거나 지우지 않는다.

ALTER TABLE roles
  ADD COLUMN suggest_skills TINYINT NOT NULL DEFAULT 0,
  ADD CONSTRAINT ck_roles_suggest_skills CHECK (suggest_skills IN (0, 1));

CREATE TABLE skill_searches (
  id          BIGINT       NOT NULL AUTO_INCREMENT,
  project     VARCHAR(40)  NOT NULL,
  role        VARCHAR(40)  NOT NULL,
  person      VARCHAR(100) NOT NULL,
  words       VARCHAR(300) NOT NULL,
  found       INT          NOT NULL,
  searched_at BIGINT       NOT NULL,
  PRIMARY KEY (id),
  KEY idx_skill_searches_project (project, searched_at),
  CONSTRAINT ck_skill_searches_words CHECK (CHAR_LENGTH(words) BETWEEN 1 AND 300),
  CONSTRAINT ck_skill_searches_found CHECK (found >= 0),
  CONSTRAINT fk_skill_searches_role FOREIGN KEY (project, role) REFERENCES roles(project, `key`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_bin;

CREATE TABLE setting_recommendations (
  item_id    BIGINT       NOT NULL,
  project    VARCHAR(40)  NOT NULL,
  role       VARCHAR(40)  NOT NULL,
  person     VARCHAR(100) NOT NULL,
  tool       VARCHAR(40)  NOT NULL,
  owner      VARCHAR(100) NOT NULL,
  repo       VARCHAR(100) NOT NULL,
  path       VARCHAR(300) NOT NULL,
  commit_sha CHAR(40)     NOT NULL,
  stars      INT          NOT NULL,
  pushed_at  BIGINT       NOT NULL,
  license    VARCHAR(100) NOT NULL,
  created_at BIGINT       NOT NULL,
  PRIMARY KEY (item_id),
  UNIQUE KEY uq_setting_recommendations_source (project, owner, repo, path),
  CONSTRAINT ck_setting_recommendations_owner CHECK (CHAR_LENGTH(owner) BETWEEN 1 AND 100),
  CONSTRAINT ck_setting_recommendations_repo CHECK (CHAR_LENGTH(repo) BETWEEN 1 AND 100),
  CONSTRAINT ck_setting_recommendations_path CHECK (CHAR_LENGTH(path) BETWEEN 8 AND 300),
  CONSTRAINT ck_setting_recommendations_sha CHECK (CHAR_LENGTH(commit_sha) = 40),
  CONSTRAINT ck_setting_recommendations_stars CHECK (stars >= 0),
  CONSTRAINT fk_setting_recommendations_item FOREIGN KEY (item_id, project) REFERENCES items(id, project),
  CONSTRAINT fk_setting_recommendations_role FOREIGN KEY (project, role) REFERENCES roles(project, `key`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_bin;

-- 0029_setting_watches.sql : 승인된 AI 세팅의 GitHub 고정 버전과 확인 결과 (MySQL 8.4)
-- 본문은 사람이 읽는 글이라 항목 표에 열을 더하지 않는다. 확인 결과는 주기적으로 바뀐다.
-- 줄을 지우지 않는다. 핀을 더 이상 읽지 못하면 outcome을 ignored로 둔다.

CREATE TABLE setting_watches (
  item_id   BIGINT       NOT NULL,
  project   VARCHAR(40)  NOT NULL,
  owner     VARCHAR(100) NOT NULL,
  repo      VARCHAR(100) NOT NULL,
  pinned    VARCHAR(64)  NOT NULL,
  latest    VARCHAR(64)  NULL,
  notes_url VARCHAR(500) NULL,
  outcome   VARCHAR(16)  NOT NULL,
  checked_at BIGINT      NULL,
  detail    VARCHAR(200) NULL,
  PRIMARY KEY (item_id),
  KEY idx_setting_watches_project (project, outcome),
  CONSTRAINT ck_setting_watches_outcome CHECK (outcome IN ('pending','current','newer','unknown','failed','ignored')),
  CONSTRAINT ck_setting_watches_owner CHECK (CHAR_LENGTH(owner) BETWEEN 1 AND 100),
  CONSTRAINT ck_setting_watches_repo CHECK (CHAR_LENGTH(repo) BETWEEN 1 AND 100),
  CONSTRAINT ck_setting_watches_pinned CHECK (CHAR_LENGTH(pinned) BETWEEN 1 AND 64),
  CONSTRAINT ck_setting_watches_latest CHECK (latest IS NULL OR CHAR_LENGTH(latest) BETWEEN 1 AND 64),
  CONSTRAINT ck_setting_watches_notes CHECK (notes_url IS NULL OR CHAR_LENGTH(notes_url) BETWEEN 1 AND 500),
  CONSTRAINT ck_setting_watches_detail CHECK (detail IS NULL OR CHAR_LENGTH(detail) BETWEEN 1 AND 200),
  CONSTRAINT fk_setting_watches_item FOREIGN KEY (item_id, project) REFERENCES items(id, project)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_bin;

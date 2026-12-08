-- 0008_spaces.sql : 프로젝트가 속한 공간 (MySQL 8.4)
-- 지금은 개인 공간(personal)만 만든다. 처음 로그인할 때 서버가 하나 만든다. 팀(회사) 공간은 회사 로그인과 같이 보류다.
-- 권한은 공간이 아니라 프로젝트의 자리(project_people)로 정한다. 공간은 프로젝트를 묶어 보여 주는 데만 쓴다.

CREATE TABLE spaces (
  id             BIGINT       NOT NULL AUTO_INCREMENT,
  kind           VARCHAR(10)  NOT NULL,
  name           VARCHAR(100) NOT NULL,
  owner_user_id  BIGINT,
  created_at     BIGINT       NOT NULL,
  -- 개인 공간일 때만 값이 있다. 한 사람의 개인 공간을 하나로 묶는다.
  personal_owner BIGINT GENERATED ALWAYS AS (IF(kind = 'personal', owner_user_id, NULL)) VIRTUAL,
  PRIMARY KEY (id),
  UNIQUE KEY uq_spaces_personal (personal_owner),
  CONSTRAINT ck_spaces_kind CHECK (kind IN ('personal','team')),
  CONSTRAINT ck_spaces_name CHECK (CHAR_LENGTH(name) BETWEEN 1 AND 100),
  CONSTRAINT ck_spaces_personal_owner CHECK (kind <> 'personal' OR owner_user_id IS NOT NULL),
  CONSTRAINT fk_spaces_owner FOREIGN KEY (owner_user_id) REFERENCES users(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_bin;

DELIMITER $$

CREATE TRIGGER spaces_no_delete BEFORE DELETE ON spaces FOR EACH ROW
BEGIN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'spaces are never deleted'; END$$

-- 공간의 종류와 주인은 바꾸지 않는다. 이름만 바꾼다.
CREATE TRIGGER spaces_before_update BEFORE UPDATE ON spaces FOR EACH ROW
BEGIN
  IF NEW.id <> OLD.id OR NEW.kind <> OLD.kind OR NOT (NEW.owner_user_id <=> OLD.owner_user_id)
     OR NEW.created_at <> OLD.created_at THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'a space keeps its kind and owner';
  END IF;
END$$

DELIMITER ;

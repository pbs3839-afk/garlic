-- 0027_user_google_accounts.sql : 계정과 구글 계정(sub)의 연결을 users에서 떼어 따로 둔다 (MySQL 8.4)
-- 결정 #35. 탈퇴하면 이 줄을 지운다. 서버 계정은 이 표를 넣고 지우기만 하고 고치지 못한다(R_app_grants.sql).
-- 기존 계정은 모두 google_sub가 있어서(0006의 NOT NULL과 uq_users_sub) 계정마다 한 줄씩 그대로 옮긴다.

CREATE TABLE user_google_accounts (
  user_id     BIGINT       NOT NULL,
  google_sub  VARCHAR(255) NOT NULL,
  created_at  BIGINT       NOT NULL,
  PRIMARY KEY (user_id),
  UNIQUE KEY uq_user_google_accounts_sub (google_sub),
  CONSTRAINT fk_user_google_accounts_user FOREIGN KEY (user_id) REFERENCES users(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_bin;

INSERT INTO user_google_accounts (user_id, google_sub, created_at)
SELECT id, google_sub, created_at FROM users;

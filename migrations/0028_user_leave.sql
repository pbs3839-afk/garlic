-- 0028_user_leave.sql : users.google_sub를 지우고 탈퇴한 계정의 메일과 이름을 비울 수 있게 한다 (MySQL 8.4)
-- 결정 #35. 구글 연결은 0027이 user_google_accounts로 옮겼다. 탈퇴해도 users 줄은 지우지 않고 email을 NULL로, name을 빈 글로 바꾼다.
-- email이 NULL인 계정이 탈퇴한 계정이다. 같은 메일로 다시 가입하면 새 줄이 생긴다. uq_users_email은 NULL끼리 겹쳐도 받는다.
-- 메일만 비우고 이름을 남기면 받지 않는다.

ALTER TABLE users
  DROP INDEX uq_users_sub,
  DROP COLUMN google_sub,
  MODIFY email VARCHAR(320) NULL,
  ADD CONSTRAINT ck_users_left CHECK (email IS NOT NULL OR name = '');

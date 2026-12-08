-- DB 계정 나누기. 서버를 처음 띄우기 전에 MySQL 관리자 계정(root, RDS라면 관리 계정)으로 한 번 돌린다.
--
-- 계정 둘을 만든다.
--   garlic_migrate  변경 파일(migrations/)을 적용하는 계정. 서버가 뜰 때만 쓴다. 테이블을 만들고 고치고, 서버 계정의 권한을 준다.
--   garlic_app      서버가 평소에 쓰는 계정. 역할 garlic_app_role이 받은 표와 열의 권한만 쓴다(R_app_grants.sql).
--                   테이블을 만들거나 고치거나 지우지 못하고, 지우기 금지인 줄을 지우거나 바뀌면 안 되는 열을 고치지 못한다.
--
-- 비밀번호는 MySQL이 만든다(RANDOM PASSWORD). 돌린 자리에서 한 번만 나온다. 그때 서버의 환경 변수에 넣는다.
--   GARLIC_DB_MIGRATION_USER, GARLIC_DB_MIGRATION_PASSWORD   garlic_migrate
--   GARLIC_DB_USER, GARLIC_DB_PASSWORD                       garlic_app
-- 터미널에서 직접 돌린다. 출력을 파일이나 로그로 모으는 곳에서 돌리면 비밀번호가 거기에 남는다.
--
-- 데이터베이스 이름(garlic)이나 계정 이름을 다르게 쓰려면 이 파일의 이름을 모두 바꿔서 돌린다.
-- '%'는 어느 컴퓨터에서 접속해도 받는다는 뜻이다. MySQL이 서버와 같은 컴퓨터에 있고 밖에서 닿지 않으면 그대로 둔다.
-- 좁히려면 서버가 접속해 오는 주소로 바꾼다.

CREATE DATABASE IF NOT EXISTS `garlic` CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin;

-- 서버 계정이 받을 권한을 담는 역할. 표와 열마다 어떤 권한을 줄지는 migrations/R_app_grants.sql이 정하고,
-- 변경 파일을 적용할 때 garlic_migrate가 이 역할에 준다. 그래서 garlic_migrate에는 GRANT OPTION이 있다.
-- garlic_migrate가 남에게 줄 수 있는 것은 자기가 가진 garlic.*의 권한뿐이다.
CREATE ROLE IF NOT EXISTS 'garlic_app_role';

CREATE USER 'garlic_migrate'@'%' IDENTIFIED BY RANDOM PASSWORD;
GRANT SELECT, INSERT, UPDATE, DELETE, CREATE, ALTER, DROP, INDEX, REFERENCES, TRIGGER ON `garlic`.* TO 'garlic_migrate'@'%' WITH GRANT OPTION;

-- 서버 계정은 역할만 받는다. 지우기 금지, 고치기 금지, 바뀌면 안 되는 열을 이 권한으로 막는다(결정 #29).
CREATE USER 'garlic_app'@'%' IDENTIFIED BY RANDOM PASSWORD;
GRANT 'garlic_app_role' TO 'garlic_app'@'%';
SET DEFAULT ROLE 'garlic_app_role' TO 'garlic_app'@'%';

-- MySQL 8.4는 바이너리 로그가 켜져 있다. 그 상태에서는 관리자가 아닌 계정이 트리거를 만들지 못한다(오류 1419).
-- 0001~0023은 트리거를 만들고 0024가 모두 지운다. 새 DB에 처음부터 적용하려면 서버를 처음 띄우기 전에 켜 둔다.
-- 켜지 않고 띄우면 첫 변경 파일이 테이블만 만들고 멈춰서, 데이터베이스를 지우고 다시 만들어야 한다.
-- RDS에서는 이 문장이 거절된다. RDS는 파라미터 그룹에서 log_bin_trust_function_creators를 1로 바꾼다.
SET PERSIST log_bin_trust_function_creators = 1;

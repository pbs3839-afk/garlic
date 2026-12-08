#!/bin/bash
# MySQL 컨테이너가 처음 뜰 때(데이터 폴더가 비어 있을 때) 한 번 돈다.
# scripts/db_accounts.sql 을 그대로 돌려 데이터베이스와 계정 둘을 만들고, 비밀번호를 .env 에 넣은 값으로 바꾼다.
# 스크립트가 만들어 보여 주는 임시 비밀번호는 버린다. 로그에 남기지 않는다.
(
	set -eu
	for name in GARLIC_DB_PASSWORD GARLIC_DB_MIGRATION_PASSWORD; do
		value="${!name:-}"
		case "$value" in
			'' | *[!A-Za-z0-9_-]*)
				echo "$name 은 영어, 숫자, -, _ 로만 쓴다. openssl rand -hex 24 로 만든다." >&2
				exit 1
				;;
		esac
	done
	export MYSQL_PWD="$MYSQL_ROOT_PASSWORD"
	mysql --protocol=socket -uroot < /garlic/db_accounts.sql > /dev/null
	mysql --protocol=socket -uroot <<SQL
ALTER USER 'garlic_migrate'@'%' IDENTIFIED BY '${GARLIC_DB_MIGRATION_PASSWORD}';
ALTER USER 'garlic_app'@'%' IDENTIFIED BY '${GARLIC_DB_PASSWORD}';
SQL
	echo "Garlic 계정 둘을 만들었다: garlic_migrate, garlic_app"
)

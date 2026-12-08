#!/bin/bash
# 내보낸 파일로 DB를 되살린다. 지금 DB의 내용은 모두 지워진다. 서버의 배포 폴더에서 돈다.
#   ./restore.sh backups/garlic-시각.sql.gz --replace-current-data
# 서버를 멈추고, 데이터베이스를 지우고 다시 만들고, 파일을 넣고, 서버를 다시 띄운다.
# 새로 만든 MySQL에 되살릴 때도 계정 둘(garlic_migrate, garlic_app)과 역할(garlic_app_role)이 먼저 있어야 한다.
# docker compose up 으로 MySQL을 처음 띄우면 만들어진다. 서버 계정의 권한은 백업에 들어 있지 않으니, 다른 MySQL에
# 되살렸으면 migrations/R_app_grants.sql 을 garlic_migrate로 한 번 돌린다(docs/deploy.md "백업과 되살리기").
set -euo pipefail
cd "$(dirname "$0")"

file="${1:-}"
if [ -z "$file" ] || [ "${2:-}" != "--replace-current-data" ]; then
	echo "쓰는 법: ./restore.sh backups/garlic-시각.sql.gz --replace-current-data" >&2
	echo "지금 DB의 내용이 모두 지워진다. 먼저 ./backup.sh 로 지금 것을 내보낸다." >&2
	exit 1
fi
if ! gzip -dc "$file" | tail -n 1 | grep -q 'Dump completed'; then
	echo "끝까지 내보낸 파일이 아니다: $file" >&2
	exit 1
fi

docker compose stop garlic
docker compose exec -T mysql sh -c 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" exec mysql -uroot' <<'SQL'
DROP DATABASE IF EXISTS `garlic`;
CREATE DATABASE `garlic` CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin;
SQL
gzip -dc "$file" | docker compose exec -T mysql sh -c 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" exec mysql -uroot garlic'
docker compose start garlic
echo "되살렸다: $file"

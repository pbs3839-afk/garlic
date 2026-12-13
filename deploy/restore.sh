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

# 중간에 멈추면 어디까지 갔는지와 되돌리는 법을 알린다. 서버를 멈춘 뒤에 실패하면 DB가 비었거나 반만 들어간
# 채로 남는다. 그 DB로 서버를 띄우지 않게, 서버는 멈춘 채로 두고 사람이 고른다.
step=""
dropped=false
loaded=false
finished() {
	local code=$?
	[ "$code" -ne 0 ] || return 0
	echo "" >&2
	echo "되살리기가 '$step' 단계에서 멈췄다(종료 코드 $code)." >&2
	if [ "$loaded" = true ]; then
		echo "DB는 파일대로 되살렸다. garlic 서버만 뜨지 않았다. docker compose start garlic 으로 다시 띄우고 docker compose logs garlic 을 본다." >&2
	elif [ "$dropped" = true ]; then
		echo "garlic 서버는 멈춘 채다. DB는 지웠고 파일은 들어가지 않았거나 반만 들어갔다. 이 DB로 서버를 띄우지 않는다." >&2
		echo "원인(디스크, mysql 컨테이너, 파일)을 고친 뒤 같은 명령을 다시 돌린다: ./restore.sh $file --replace-current-data" >&2
		echo "다른 파일로 되살리려면 backups/ 의 다른 파일(되살리기 전에 ./backup.sh 로 내보낸 것 포함)을 넣어 돌린다." >&2
	else
		echo "DB는 아직 건드리지 않았다. garlic 서버가 멈춰 있으면 docker compose start garlic 으로 다시 띄운다." >&2
	fi
}
trap finished EXIT

step="서버 멈추기"
docker compose stop garlic
step="DB 지우고 다시 만들기"
dropped=true
docker compose exec -T mysql sh -c 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" exec mysql -uroot' <<'SQL'
DROP DATABASE IF EXISTS `garlic`;
CREATE DATABASE `garlic` CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin;
SQL
step="파일 넣기"
gzip -dc "$file" | docker compose exec -T mysql sh -c 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" exec mysql -uroot garlic'
loaded=true
step="서버 다시 띄우기"
docker compose start garlic
echo "되살렸다: $file"

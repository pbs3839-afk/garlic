#!/bin/bash
# DB를 파일 하나로 내보낸다. 서버의 배포 폴더에서 돈다. 매일 한 번 cron이 돌린다.
#   ./backup.sh
# backups/garlic-시각.sql.gz 를 만들고, .env 에 GARLIC_BACKUP_BUCKET 이 있으면 그 S3 버킷의 garlic/ 아래에 올린다.
# 서버에는 사흘치만 남긴다. S3의 14일 보관은 버킷의 수명 주기 규칙이 한다.
# S3에 올릴 권한은 서버(EC2)에 붙인 역할에서 받는다. 접근 키를 파일에 두지 않는다.
# .env 에 GARLIC_BACKUP_DISCORD_WEBHOOK 이 있으면 실패했을 때 그 디스코드 채널에 글을 올린다.
#
# 끝까지 갔으면 0으로 끝난다. 내보내지 못했거나 S3에 올리지 못했으면 이유를 적고 0이 아닌 값으로 끝난다.
set -euo pipefail
cd "$(dirname "$0")"
umask 077

# cron은 PATH가 짧다(/usr/bin:/bin). AWS CLI는 /usr/local/bin 에, snap으로 깔면 /snap/bin 에 있다.
PATH="$PATH:/usr/local/bin:/snap/bin"

echo "== $(date -u +%Y-%m-%dT%H:%M:%SZ) 백업을 시작한다"

# 환경 변수에 없으면 .env 에서 읽는다. 이름이 겹치면 아래 줄이 이긴다.
setting() {
	local value="${!1:-}"
	if [ -z "$value" ] && [ -f .env ]; then
		value=$(sed -n "s/^$1=//p" .env | tail -n 1)
		# Compose처럼 값 양끝의 같은 따옴표("값", '값')를 벗긴다.
		case "$value" in
			\"*\" | \'*\') value=${value:1:${#value}-2} ;;
		esac
	fi
	printf '%s' "$value"
}
bucket=$(setting GARLIC_BACKUP_BUCKET)
webhook=$(setting GARLIC_BACKUP_DISCORD_WEBHOOK)

case "$webhook" in
	'' | https://discord.com/api/webhooks/* | https://discordapp.com/api/webhooks/*) ;;
	*)
		echo "GARLIC_BACKUP_DISCORD_WEBHOOK 이 디스코드 웹훅 주소(https://discord.com/api/webhooks/...)가 아니라서 알리지 않는다." >&2
		webhook=""
		;;
esac

# 실패하고 끝나면 디스코드 채널에 알린다. 성공한 날은 알리지 않는다.
# 서버가 꺼졌거나 cron이 아예 돌지 않은 날은 이 스크립트가 돌지 않으니 여기서는 알리지 못한다. 끝까지 간 때를
# backups/last-success 에 남겨서, 하루 상태(status.sh)가 26시간 넘게 새 백업이 없으면 알린다.
# 글에는 종료 코드와 시각만 넣고 DB 내용은 넣지 않는다. 알리지 못해도 백업의 결과는 바꾸지 않는다.
report() {
	local code=$?
	[ "$code" -ne 0 ] && [ -n "$webhook" ] || return 0
	local text="갈릭 백업이 실패했다($(date -u +%Y-%m-%dT%H:%M:%SZ), 종료 코드 $code). 서버의 ~/garlic-deploy/backups/backup.log 를 본다."
	local body
	body=$(printf '{"content":"%s","allowed_mentions":{"parse":[]}}' "$text")
	if ! curl -fsS -m 10 --retry 3 -o /dev/null -H 'Content-Type: application/json' --data-raw "$body" "$webhook"; then
		echo "디스코드에 알리지 못했다. GARLIC_BACKUP_DISCORD_WEBHOOK 과 서버의 바깥 연결을 확인한다." >&2
	fi
}
trap report EXIT
trap 'echo "백업이 끝까지 가지 못했다. 위의 문장을 확인한다." >&2' ERR

if ! command -v docker > /dev/null; then
	echo "docker 명령을 찾지 못했다(PATH=$PATH). Docker가 깔려 있는지 확인한다." >&2
	exit 1
fi
if ! docker compose ps --status running --services 2> /dev/null | grep -qx mysql; then
	echo "mysql 컨테이너가 떠 있지 않거나 docker를 쓸 권한이 없다. 이 폴더에서 docker compose ps 를 돌려 확인한다." >&2
	echo "권한 문제면 이 사용자를 docker 그룹에 넣고 다시 로그인한다: sudo usermod -aG docker \$USER" >&2
	exit 1
fi

mkdir -p backups
rm -f backups/*.part
stamp=$(date -u +%Y%m%dT%H%M%SZ)
file="backups/garlic-$stamp.sql.gz"

# 내보내기는 변경 파일용 계정으로 한다. 비밀번호는 컨테이너 안의 환경 변수에서 읽는다.
docker compose exec -T mysql sh -c \
	'MYSQL_PWD="$GARLIC_DB_MIGRATION_PASSWORD" exec mysqldump -ugarlic_migrate --single-transaction --no-tablespaces --triggers garlic' \
	| gzip > "$file.part"

# 끝까지 내보냈는지 본다. mysqldump는 맨 끝에 "Dump completed"를 적는다.
if ! gzip -dc "$file.part" | tail -n 1 | grep -q 'Dump completed'; then
	echo "내보내기가 중간에 끊겼다. $file.part 를 확인한다." >&2
	exit 1
fi
mv "$file.part" "$file"
echo "내보냈다: $file ($(wc -c < "$file" | tr -d ' ')바이트)"

find backups -name 'garlic-*.sql.gz' -mtime +3 -delete

if [ -z "$bucket" ]; then
	date +%s > backups/last-success
	echo "GARLIC_BACKUP_BUCKET 이 없어서 S3에는 올리지 않았다."
	exit 0
fi
if ! command -v aws > /dev/null; then
	echo "aws 명령을 찾지 못해 S3에 올리지 못했다(PATH=$PATH). 파일은 서버의 $file 에만 있다." >&2
	echo "AWS CLI를 깔거나, 깐 곳이 다르면 crontab 맨 위에 PATH= 줄을 넣는다." >&2
	exit 1
fi
if ! aws s3 cp "$file" "s3://$bucket/garlic/$(basename "$file")" --only-show-errors; then
	echo "S3에 올리지 못했다. 파일은 서버의 $file 에만 있다. 버킷 이름과 서버에 붙인 역할의 권한(s3:PutObject)을 확인한다." >&2
	exit 1
fi
date +%s > backups/last-success
echo "S3에 올렸다: s3://$bucket/garlic/$(basename "$file")"

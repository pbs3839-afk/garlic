#!/bin/bash
# 서버 상태를 하루 한 번 디스코드에 보낸다. 서버의 배포 폴더에서 돈다. cron이 백업 다음에 돌린다.
#   ./status.sh
# 디스크, 남은 메모리, 마지막 백업, 컨테이너 셋의 상태와 다시 뜬 횟수, 지난 24시간의 서버 오류(ERROR)와 경고(WARN) 수를 보낸다.
# 오류 내용은 보내지 않고 수만 보낸다. 오류에는 사용자가 보낸 값이 섞일 수 있다(개인정보처리방침의 "서버 로그").
# 글은 백업 실패 알림과 같은 채널(.env 의 GARLIC_BACKUP_DISCORD_WEBHOOK)로 간다. 없으면 화면에만 찍는다.
set -euo pipefail
cd "$(dirname "$0")"

# cron은 PATH가 짧다(/usr/bin:/bin). backup.sh 와 같이 더한다.
PATH="$PATH:/usr/local/bin:/snap/bin"
meminfo="${GARLIC_MEMINFO:-/proc/meminfo}"

# 환경 변수에 없으면 .env 에서 읽는다.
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
webhook=$(setting GARLIC_BACKUP_DISCORD_WEBHOOK)
case "$webhook" in
	'' | https://discord.com/api/webhooks/* | https://discordapp.com/api/webhooks/*) ;;
	*)
		echo "GARLIC_BACKUP_DISCORD_WEBHOOK 이 디스코드 웹훅 주소(https://discord.com/api/webhooks/...)가 아니라서 알리지 않는다." >&2
		webhook=""
		;;
esac

lines=()
worry=false

disk=$(df -P / | awk 'NR == 2 { gsub("%", "", $5); print $5 }')
lines+=("디스크: ${disk}% 썼어요")
[ "$disk" -lt 80 ] || worry=true

memory=$(awk '/^MemAvailable:/ { print int($2 / 1024) }' "$meminfo")
lines+=("남은 메모리: ${memory}MB")
[ "$memory" -ge 150 ] || worry=true

# backup.sh가 끝까지 간 때(초). 백업은 하루 한 번이라 26시간이 넘으면 하루를 걸렀다.
backup=$(cat backups/last-success 2> /dev/null || true)
if [[ "$backup" =~ ^[0-9]+$ ]]; then
	hours=$((($(date +%s) - backup) / 3600))
	lines+=("마지막 백업: ${hours}시간 전")
	[ "$hours" -lt 26 ] || worry=true
else
	lines+=("마지막 백업: 성공한 기록이 없어요")
	worry=true
fi

if ! command -v docker > /dev/null; then
	lines+=("컨테이너: docker 명령을 찾지 못했어요")
	worry=true
else
	for service in mysql garlic nginx; do
		# -a: 멈춘 컨테이너도 본다. 다시 만드는 중이면 id가 둘일 수 있어 첫 줄만 쓴다.
		id=$(docker compose ps -a -q "$service" 2> /dev/null | head -n 1 || true)
		if [ -z "$id" ]; then
			lines+=("${service}: 컨테이너가 없어요")
			worry=true
			continue
		fi
		info=$(docker inspect -f '{{.State.Status}} {{.RestartCount}}' "$id" 2> /dev/null || true)
		if [ -z "$info" ]; then
			lines+=("${service}: 상태를 읽지 못했어요")
			worry=true
			continue
		fi
		state=${info% *}
		restarts=${info##* }
		lines+=("${service}: ${state}, 다시 뜬 횟수 ${restarts}")
		[ "$state" = running ] || worry=true
	done
	# 지금 컨테이너의 로그만 센다. 배포로 컨테이너를 다시 만든 날은 그 전 로그가 빠져 적게 나온다.
	if logs=$(docker compose logs --no-color --no-log-prefix --since 24h garlic 2> /dev/null); then
		errors=$(grep -c -E '^[^ ]+ +ERROR ' <<< "$logs" || true)
		warnings=$(grep -c -E '^[^ ]+ +WARN ' <<< "$logs" || true)
		lines+=("지난 24시간 서버 오류 ${errors}건, 경고 ${warnings}건(지금 컨테이너가 뜬 뒤만 셌어요)")
		[ "$errors" -eq 0 ] || worry=true
	else
		lines+=("서버 로그를 읽지 못했어요")
		worry=true
	fi
fi

if $worry; then
	head="갈릭 서버 하루 상태: 확인할 것이 있어요"
else
	head="갈릭 서버 하루 상태: 괜찮아요"
fi
text="$head ($(date -u +%Y-%m-%dT%H:%M:%SZ))"
for line in "${lines[@]}"; do
	text+=$'\n'"- $line"
done
printf '%s\n' "$text"

[ -n "$webhook" ] || exit 0
# 글에 쓰는 값은 숫자와 이 스크립트의 문장, docker의 상태 이름뿐이라 따옴표와 역슬래시가 없다. 줄바꿈만 JSON에 맞게 바꾼다.
body=$(printf '{"content":"%s","allowed_mentions":{"parse":[]}}' "${text//$'\n'/\\n}")
if ! curl -fsS -m 10 --retry 3 -o /dev/null -H 'Content-Type: application/json' --data-raw "$body" "$webhook"; then
	echo "디스코드에 알리지 못했다. GARLIC_BACKUP_DISCORD_WEBHOOK 과 서버의 바깥 연결을 확인한다." >&2
	exit 1
fi

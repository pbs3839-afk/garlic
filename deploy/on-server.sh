#!/bin/bash
set -euo pipefail

live="${GARLIC_LIVE_DIR:-$HOME/garlic-deploy}"
bundle_name="${2:-garlic-deploy-new.tgz}"
bundle="${GARLIC_BUNDLE:-$HOME/$bundle_name}"
lock="${GARLIC_LOCK_DIR:-$HOME/garlic-deploy.lock}"
unpacked="${GARLIC_UNPACK_DIR:-$HOME/garlic-new}"
previous="${GARLIC_PREVIOUS_DIR:-$HOME/garlic-prev}"
start_wait="${GARLIC_START_WAIT:-180}"
nginx_wait="${GARLIC_NGINX_WAIT:-30}"
# 바꾸기 시작할 때 만들고 끝까지 가면 지운다. 남아 있으면 새 판과 옛 판이 섞였을 수 있다. ship.sh도 이 파일을 본다.
unfinished="$live/.deploy-unfinished"
settings=(compose.yaml Dockerfile .dockerignore mysql-init.sh db_accounts.sql backup.sh status.sh restore.sh env.example)

step() {
	printf '\n== %s\n' "$*"
}

stop() {
	printf '\n멈췄다: %s\n' "$*" >&2
	exit 1
}

take_lock() {
	mkdir "$lock" 2>/dev/null || stop "다른 배포나 되돌리기가 돌고 있다($lock). 돌고 있는 것이 없으면 그 폴더를 지우고 다시 한다. 아무것도 바꾸지 않았다."
	trap 'rmdir "$lock" 2>/dev/null || true' EXIT
}

recreate_nginx() {
	docker compose up -d --force-recreate nginx
}

# 새 Nginx 설정을 바꾸기 전에 같은 이미지의 임시 컨테이너에서 확인한다. 돌고 있는 Nginx는 건드리지 않는다.
nginx_config_ok() {
	local conf="$1" out
	if out=$(docker compose run --rm --no-deps -T -v "$conf/nginx.conf:/etc/nginx/nginx.conf:ro" \
		-v "$conf/templates:/etc/nginx/templates:ro" nginx nginx -t 2>&1 </dev/null); then
		return 0
	fi
	# 서버 컨테이너가 내려가 있으면 이름을 못 찾아 확인할 수 없다. 서버를 살리는 판을 막지 않는다. 다시 띄운 뒤에 한 번 더 본다.
	if grep -q 'host not found in upstream' <<<"$out"; then
		echo "서버 컨테이너가 떠 있지 않아 새 Nginx 설정을 미리 확인하지 못했다."
		return 0
	fi
	tail -n 5 <<<"$out" >&2
	return 1
}

# Nginx를 거쳐 서버까지 닿는지 본다. 밖의 DNS에 기대지 않게 이 컴퓨터의 443으로 붙는다.
site_answers() {
	local domain code waited=0
	domain=$(sed -n 's/^GARLIC_DOMAIN=//p' .env | tail -n 1 | tr -d "\"'")
	while :; do
		code=$(curl -sS -o /dev/null -m 5 -w '%{http_code}' --resolve "$domain:443:127.0.0.1" "https://$domain/healthz" 2>/dev/null || true)
		[ "$code" != 200 ] || return 0
		[ "$waited" -lt "$nginx_wait" ] || break
		sleep 2
		waited=$((waited + 2))
	done
	echo "https://$domain/healthz 가 200이 아니다(${code:-응답 없음})." >&2
	docker compose logs --no-color --tail 20 nginx >&2 || true
	return 1
}

release_commit() {
	sed -n 's/^commit=//p' "$1/release.properties" 2>/dev/null | cut -c1-7
}

started_since() {
	local since="$1" waited=0 logs
	while [ "$waited" -lt "$start_wait" ]; do
		logs=$(docker compose logs --no-color --since "$since" garlic 2>/dev/null || true)
		if grep -q 'Started GarlicApplication' <<<"$logs"; then
			return 0
		fi
		if grep -q -E 'APPLICATION FAILED TO START|Application run failed' <<<"$logs"; then
			return 1
		fi
		sleep 3
		waited=$((waited + 3))
	done
	return 1
}

# 서버가 DB 변경 파일 때문에 뜨지 못했으면 멈추는 문장 뒤에 붙일 말. 실행 파일을 되돌려도 DB는 돌아오지 않는다.
db_failed=""

restart_server() {
	local since
	since=$(date -u +%Y-%m-%dT%H:%M:%SZ)
	# 실행 파일이 직전과 같아도 새로 띄운다. 그대로 두면 새 시작 로그가 없어 뜨지 않은 것으로 잘못 본다.
	docker compose up -d --build --force-recreate garlic || return 1
	if started_since "$since"; then
		docker compose logs --no-color --since "$since" garlic 2>/dev/null | grep -E '할 일 [0-9]+건을 끝냈다|할 일을 자동으로 끝내지|Started GarlicApplication' || true
		return 0
	fi
	docker compose logs --no-color --since "$since" --tail 40 garlic >&2 || true
	# 컨테이너를 새로 만들면 이 로그가 사라지니 지금 본다.
	local failed
	failed=$(grep -o -m 1 -E 'Failed to execute script [^ ]+|Detected failed migration to version .*' \
		<<<"$(docker compose logs --no-color --no-log-prefix --since "$since" garlic 2>/dev/null)" || true)
	if [ -n "$failed" ]; then
		db_failed=" DB 변경 파일이 실패해 DB가 반만 바뀌어 있을 수 있다($failed). 고친 판을 올리기 전에 docs/deploy.md의 'DB 변경이 실패했을 때'를 먼저 한다."
	fi
	return 1
}

need_rsync() {
	command -v rsync >/dev/null || stop "rsync가 없어 화면을 맞출 수 없다. sudo apt install rsync 로 깐다. 아무것도 바꾸지 않았다."
}

# 직전 판을 남긴다. 복사하다 끊겨도 되돌릴 판이 반쪽이 되지 않게, 다 복사한 뒤에 이름을 바꾼다.
keep_previous() {
	rm -rf "$previous.part"
	mkdir -p "$previous.part"
	cp -a garlic.jar release.properties nginx web "$previous.part"/
	if [ -d preview ]; then
		cp -a preview "$previous.part"/
	fi
	rm -rf "$previous"
	mv "$previous.part" "$previous"
}

swap_folder() {
	local from="$1" to="$2"
	mkdir -p "$to"
	rsync -a --delete --checksum "$from/" "$to/"
}

update() {
	case "$bundle_name" in */* | .*) stop "묶음 이름이 이상하다: $bundle_name" ;; esac
	[ -f "$live/.env" ] || stop "$live/.env 이 없다. 처음 올리는 서버는 docs/deploy.md의 '서버에 올리는 순서'를 따른다."
	[ -f "$bundle" ] || stop "$bundle 이 없다. 개발 컴퓨터에서 deploy/ship.sh 로 올린다."
	need_rsync
	cd "$live"
	take_lock

	step "1/5 DB를 백업한다"
	./backup.sh || stop "백업이 실패해서 올리지 않았다. 아무것도 바꾸지 않았다."

	step "2/5 묶음을 푼다"
	rm -rf "$unpacked"
	mkdir -p "$unpacked"
	tar -xzf "$bundle" -C "$unpacked"
	local new="$unpacked/garlic-deploy"
	[ -f "$new/garlic.jar" ] || stop "묶음에 garlic.jar 가 없다."
	echo "지금 판 $(release_commit "$live") -> 새 판 $(release_commit "$new")"

	step "3/5 설정 파일이 그대로인지 본다"
	local changed=() file
	for file in "${settings[@]}"; do
		cmp -s "$new/$file" "$live/$file" || changed+=("$file")
	done
	# 모니터링 설정(Prometheus 규칙, 알림, 대시보드)은 폴더째 비교한다. 바뀌면 사람이 docs/deploy.md 순서대로 옮기고 다시 띄운다.
	if [ -e "$new/monitoring" ] || [ -e "$live/monitoring" ]; then
		diff -rq "$new/monitoring" "$live/monitoring" >/dev/null 2>&1 || changed+=("monitoring/")
	fi
	if [ "${#changed[@]}" -gt 0 ]; then
		stop "설정 파일이 바뀌었다: ${changed[*]}. 이런 판은 자동으로 올리지 않는다. docs/deploy.md 에 이 판의 순서가 있는지 본다. 아무것도 바꾸지 않았다."
	fi
	local nginx_changed=false
	diff -rq "$new/nginx" "$live/nginx" >/dev/null 2>&1 || nginx_changed=true
	echo "설정 파일은 그대로다. Nginx 설정이 바뀌었나: $nginx_changed"
	if [ -f "$unfinished" ]; then
		echo "지난 배포가 끝까지 가지 않았다. 이어서 맞추고 Nginx도 새로 띄운다."
		nginx_changed=true
	fi
	if [ "$nginx_changed" = true ]; then
		nginx_config_ok "$new/nginx" || stop "새 Nginx 설정이 nginx -t 를 통과하지 못했다. 아무것도 바꾸지 않았다."
	fi

	step "4/5 서버, 화면, Nginx 설정을 바꾼다"
	# 지금 판이 섞여 있거나 올릴 판과 같으면 직전 판을 덮지 않는다. 덮으면 되돌릴 옛 판이 사라진다.
	local kept=false
	if [ -f "$previous/garlic.jar" ] && { [ -f "$unfinished" ] || cmp -s "$new/release.properties" release.properties; }; then
		kept=true
		echo "되돌릴 판은 그대로 둔다: $(release_commit "$previous")"
	else
		keep_previous
	fi
	release_commit "$new" >"$unfinished"
	cp "$new/garlic.jar" "$new/release.properties" .
	if ! restart_server; then
		cp "$previous/garlic.jar" "$previous/release.properties" .
		restart_server || stop "새 서버가 뜨지 않았고 직전 실행 파일로도 뜨지 않았다. 서버가 내려가 있다. 위 로그를 보고 docs/deploy.md의 되살리기를 본다.$db_failed"
		[ "$kept" = false ] || stop "새 서버가 ${start_wait}초 안에 뜨지 않아서 직전 실행 파일로 되돌렸다. 화면과 Nginx 설정은 직전 판과 다를 수 있다. deploy/ship.sh --rollback 으로 모두 되돌린다. 위 로그를 본다.$db_failed"
		rm -f "$unfinished"
		stop "새 서버가 ${start_wait}초 안에 뜨지 않아서 직전 실행 파일로 되돌렸다. 화면과 Nginx 설정은 바꾸지 않았다. 위 로그를 본다.$db_failed"
	fi
	swap_folder "$new/web" web
	if [ -f "$new/preview/index.html" ]; then
		swap_folder "$new/preview" preview
	fi
	if [ "$nginx_changed" = true ]; then
		swap_folder "$new/nginx" nginx
		if ! recreate_nginx || ! site_answers; then
			swap_folder "$previous/nginx" nginx
			if recreate_nginx && site_answers; then
				stop "새 Nginx 설정으로는 사이트가 답하지 않아서 직전 Nginx 설정으로 되돌렸다. 서버와 화면은 새 판이다. 위 로그를 본다."
			fi
			stop "직전 Nginx 설정으로 되돌렸지만 사이트가 답하지 않는다. 서버와 화면은 새 판이다. 위 로그와 docker compose ps 를 본다."
		fi
	else
		site_answers || stop "새 서버는 떴지만 Nginx를 거치면 답하지 않는다. 서버에서 docker compose up -d --force-recreate nginx 를 돌려 본다. 안 되면 deploy/ship.sh --rollback 으로 되돌린다."
	fi

	step "5/5 끝"
	rm -f "$unfinished"
	rm -rf "$unpacked" "$bundle"
	echo "올린 판: $(release_commit "$live")"
	echo "화면: https://$(sed -n 's/^GARLIC_DOMAIN=//p' .env | tail -n 1)"
	echo "되돌리려면 개발 컴퓨터에서 deploy/ship.sh --rollback 을 돌린다. DB는 되돌리지 않는다."
}

rollback() {
	[ -f "$previous/garlic.jar" ] || stop "되돌릴 판이 없다($previous). deploy/ship.sh 로 올린 적이 있어야 한다."
	need_rsync
	cd "$live"
	take_lock
	step "직전 판 $(release_commit "$previous") 으로 되돌린다"
	local mixed=false
	[ ! -f "$unfinished" ] || mixed=true
	release_commit "$previous" >"$unfinished"
	cp "$previous/garlic.jar" "$previous/release.properties" .
	restart_server || stop "직전 실행 파일로도 서버가 뜨지 않았다. 위 로그를 본다."
	swap_folder "$previous/web" web
	if [ -d "$previous/preview" ]; then
		swap_folder "$previous/preview" preview
	fi
	if [ "$mixed" = true ] || ! diff -rq "$previous/nginx" nginx >/dev/null 2>&1; then
		swap_folder "$previous/nginx" nginx
		recreate_nginx
	fi
	site_answers || stop "직전 판 $(release_commit "$live") 으로 되돌렸지만 Nginx를 거치면 답하지 않는다. 위 로그와 docker compose ps 를 본다."
	rm -f "$unfinished"
	echo "되돌렸다: 판 $(release_commit "$live"). DB는 되돌리지 않는다."
}

case "${1:-}" in
	update) update ;;
	rollback) rollback ;;
	*) stop "쓰는 법: on-server.sh update [묶음 파일 이름] | rollback" ;;
esac

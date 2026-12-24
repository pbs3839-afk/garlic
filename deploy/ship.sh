#!/bin/bash
set -euo pipefail

repo=$(cd "$(dirname "$0")/.." && pwd)
mode=update
host=""
preview=false
skip_ci=false

usage() {
	cat <<'EOF'
쓰는 법
  deploy/ship.sh               origin/main 을 빌드해 서버에 올린다
  deploy/ship.sh --preview     화면 미리보기(/preview/)도 빌드해 같이 올린다
  deploy/ship.sh --rollback    서버를 직전 판으로 되돌린다(DB는 그대로)
  deploy/ship.sh --skip-ci     CI 확인을 건너뛰고 올린다. 긴급할 때만 쓴다

origin/main 의 GitHub CI(hooks, server, web)가 모두 성공해야 올린다.
CI는 gh api 로 읽는다. 저장소는 공개지만 gh api 는 로그인을 요구해서 이 컴퓨터에서 gh auth login 이 되어 있어야 한다.
서버는 .mcp.json 에 적힌 Garlic 주소의 도메인으로 ubuntu 사용자로 접속한다.
접속 키는 ~/.ssh/garlic-key.pem 을 쓴다.
다른 서버나 키를 쓰려면 GARLIC_DEPLOY_HOST(예: ubuntu@서버주소), GARLIC_DEPLOY_KEY(키 파일 경로)를 넣는다.
EOF
}

say() {
	printf '\n== %s\n' "$*"
}

stop() {
	printf '\n멈췄다: %s\n' "$*" >&2
	exit 1
}

for arg in "$@"; do
	case "$arg" in
		--rollback) mode=rollback ;;
		--preview) preview=true ;;
		--skip-ci) skip_ci=true ;;
		-h | --help) usage; exit 0 ;;
		-*) usage >&2; exit 1 ;;
		*) host="$arg" ;;
	esac
done
domain=$(sed -n -E 's#.*"url": *"https://([^/"]+)/p/.*#\1#p' "$repo/.mcp.json" 2>/dev/null | head -n 1 || true)
host="${host:-${GARLIC_DEPLOY_HOST:-}}"
if [ -z "$host" ] && [ -n "$domain" ]; then
	host="ubuntu@$domain"
fi
[ -n "$host" ] || { usage >&2; stop "어느 서버에 올릴지 모른다. GARLIC_DEPLOY_HOST 를 넣는다."; }

key="${GARLIC_DEPLOY_KEY:-}"
if [ -z "$key" ] && [ -f "$HOME/.ssh/garlic-key.pem" ]; then
	key="$HOME/.ssh/garlic-key.pem"
fi
ssh_options=(-o BatchMode=yes -o ConnectTimeout=15 -o StrictHostKeyChecking=accept-new)
if [ -n "$key" ]; then
	ssh_options+=(-i "$key")
fi

remote() {
	ssh "${ssh_options[@]}" "$host" "$@"
}

ask_remote() {
	ssh -n "${ssh_options[@]}" "$host" "$@"
}

require_ci() {
	local target=$1 payload
	command -v gh >/dev/null 2>&1 || stop "gh가 없다. GitHub CLI를 설치하고 gh auth login 으로 로그인한다."
	command -v node >/dev/null 2>&1 || stop "node가 없다. CI 판단과 화면 빌드에 Node가 필요하다."
	# test 워크플로의 이 커밋 실행을 찾아 그 잡을 읽는다. 커밋의 검사 목록(check-runs)은 5분마다 도는 uptime 실행이
	# 쌓여서 잘리거나, 1000개를 넘으면 오래된 test 검사가 빠진다.
	local run_id
	if ! run_id=$(cd "$repo" && gh api "repos/{owner}/{repo}/actions/workflows/test.yml/runs?head_sha=${target}&per_page=1" -q '.workflow_runs[0].id // empty'); then
		stop "이 커밋의 CI를 읽지 못했다. gh auth login 으로 로그인했는지 본다."
	fi
	if [ -z "$run_id" ]; then
		payload='{"total_count":0,"check_runs":[]}'
	elif ! payload=$(cd "$repo" && gh api "repos/{owner}/{repo}/actions/runs/${run_id}/jobs?per_page=100" -q '{total_count: .total_count, check_runs: .jobs}'); then
		stop "이 커밋의 CI를 읽지 못했다. gh auth login 으로 로그인했는지 본다."
	fi
	printf '%s' "$payload" | node "$repo/deploy/ci-gate.mjs" || exit 1
}

say "서버($host)에 접속한다${key:+. 키: $key}"
ask_remote true || stop "서버에 접속하지 못했다. 터미널에서 ssh ${key:+-i $key }$host 가 되는지 본다."

if [ "$mode" = rollback ]; then
	# 올릴 때와 같이 origin/main 의 on-server.sh 를 보낸다. 이 컴퓨터에서 고치던 판이 서버에서 돌지 않게 한다.
	# 되돌리기는 급할 때 쓰므로 받아오지 못해도 멈추지 않고 이 컴퓨터에 있는 origin/main 으로 한다.
	if ! git -C "$repo" fetch -q origin main; then
		printf '
주의: origin/main 을 받아오지 못해 이 컴퓨터에 있는 origin/main 의 on-server.sh 로 되돌린다.
' >&2
	fi
	script=$(git -C "$repo" show origin/main:deploy/on-server.sh) || stop "origin/main 의 deploy/on-server.sh 를 읽지 못했다."
	printf '%s\n' "$script" | remote 'bash -s -- rollback'
	exit 0
fi

say "올라가 있는 판과 올릴 판을 비교한다"
git -C "$repo" fetch -q origin main
target=$(git -C "$repo" rev-parse origin/main)
live=$(ask_remote 'sed -n "s/^commit=//p" garlic-deploy/release.properties 2>/dev/null' || true)
# on-server.sh가 바꾸기 시작할 때 만들고 끝나면 지우는 파일이다. 남아 있으면 커밋이 같아도 다시 올린다.
unfinished=$(ask_remote 'ls garlic-deploy/.deploy-unfinished 2>/dev/null' || true)
if [ -n "$unfinished" ]; then
	echo "지난 배포가 끝까지 가지 않았다. 판이 같아도 다시 올린다."
elif [ "$live" = "$target" ] && [ "$preview" = false ]; then
	echo "서버에 이미 origin/main(${target:0:7})이 올라가 있다. 할 것이 없다."
	exit 0
fi
if [ "$skip_ci" = true ]; then
	echo "CI 확인을 건너뛴다."
else
	require_ci "$target"
fi
if [ -n "$live" ] && git -C "$repo" cat-file -e "$live^{commit}" 2>/dev/null; then
	echo "지금 서버: ${live:0:7}"
	echo "올릴 판:   ${target:0:7}"
	echo "새로 들어가는 PR:"
	# 머지 커밋은 번호만, 스쿼시로 들어온 PR은 "제목 (#번호)" 그대로 보인다. 번호가 없는 커밋도 숨기지 않는다.
	git -C "$repo" log --first-parent --format='  %s' "$live..$target" | sed -E 's/^  Merge pull request (#[0-9]+) from [^ ]+/  \1/'
	migrations=$(git -C "$repo" diff --name-only "$live" "$target" -- migrations)
	if [ -n "$migrations" ]; then
		printf '\nDB 변경 파일이 들어 있다. 서버가 뜰 때 적용되고, 되돌리기로는 DB가 돌아가지 않는다:\n%s\n' "$migrations"
	fi
else
	echo "서버에 올라가 있는 판을 알 수 없다. origin/main(${target:0:7})을 올린다."
fi
printf '\n이 판을 올리려면 y 를 누른다: '
read -r answer
[ "$answer" = y ] || stop "올리지 않았다."

work=$(mktemp -d "${TMPDIR:-/tmp}/garlic-ship.XXXXXX")
cleanup() {
	git -C "$repo" worktree remove --force "$work/src" >/dev/null 2>&1 || true
	rm -rf "$work"
}
trap cleanup EXIT

say "1/3 origin/main(${target:0:7})을 빌드해 묶는다"
git -C "$repo" worktree add -q --detach "$work/src" "$target"
if [ -z "${JAVA_HOME:-}" ]; then
	for candidate in "$(/usr/libexec/java_home -v 17+ 2>/dev/null || true)" \
		/opt/homebrew/opt/openjdk@21/libexec/openjdk.jdk/Contents/Home \
		/opt/homebrew/opt/openjdk/libexec/openjdk.jdk/Contents/Home; do
		if [ -n "$candidate" ] && [ -x "$candidate/bin/java" ]; then
			export JAVA_HOME="$candidate"
			break
		fi
	done
fi
(
	cd "$work/src"
	npm --prefix web ci --no-audit --no-fund
	npm --prefix web run build
	if [ "$preview" = true ]; then
		npm --prefix web run build:preview
	fi
	./mvnw -B -q -DskipTests package
	deploy/pack.sh
)

say "2/3 묶음을 서버로 보낸다"
bundle_name="garlic-deploy-${target:0:7}-$$.tgz"
scp "${ssh_options[@]}" -q "$work/src/target/garlic-deploy.tgz" "$host:$bundle_name"

say "3/3 서버에서 백업하고 바꾼다"
remote "bash -s -- update $bundle_name" <"$work/src/deploy/on-server.sh"

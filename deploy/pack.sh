#!/bin/sh
set -eu
cd "$(dirname "$0")/.."

jar=target/garlic-0.0.1-SNAPSHOT.jar
if [ ! -f "$jar" ]; then
	echo "$jar 이 없다. ./mvnw -B -DskipTests package 를 먼저 돌린다." >&2
	exit 1
fi
for page in service.html landing.html privacy.html; do
	if [ ! -f "web/dist/$page" ]; then
		echo "web/dist 에 $page 이 없다. npm --prefix web run build 를 먼저 돌린다." >&2
		exit 1
	fi
done

out=target/garlic-deploy
rm -rf "$out"
mkdir -p "$out"
cp deploy/compose.yaml deploy/Dockerfile deploy/.dockerignore deploy/mysql-init.sh \
	deploy/backup.sh deploy/status.sh deploy/restore.sh deploy/env.example scripts/db_accounts.sql "$out"/
cp "$jar" "$out/garlic.jar"
cp -R deploy/nginx "$out/nginx"
cp -R deploy/monitoring "$out/monitoring"
# 검색 서버(--profile search 로만 뜬다). 시험 파일은 빼고 넣는다.
mkdir -p "$out/search"
cp -R search/garlic_search search/Dockerfile search/.dockerignore search/requirements.txt search/requirements-embed.txt "$out/search/"
mkdir -p "$out/web"
cp -R web/dist/. "$out/web/"
mkdir -p "$out/preview"
if [ -f web/dist-preview/index.html ]; then
	cp -R web/dist-preview/. "$out/preview/"
	echo "미리보기를 넣었다: preview/"
else
	echo "미리보기가 없어서 빈 preview/ 폴더만 둔다. 넣으려면 npm --prefix web run build:preview 를 먼저 돌린다."
fi
if ! commit=$(git rev-parse HEAD 2>/dev/null); then
	echo "git 저장소가 아니라 합친 PR 목록을 만들지 못했다. 저장소에서 돌린다." >&2
	exit 1
fi
repo=${GARLIC_RELEASE_REPO:-$(git remote get-url origin 2>/dev/null | sed -E -e 's#\.git$##' -e 's#^.*github\.com[:/]##')}
prs=$(git log --format=%s HEAD | sed -n -E -e 's/^Merge pull request #([0-9]+) from .*/\1/p' -e 's/.*\(#([0-9]+)\)$/\1/p' \
	| sort -n -u | paste -s -d, -)
if [ -z "$repo" ] || ! closed=$(gh pr list --repo "$repo" --state closed --limit 5000 --json number,state \
	-q '[.[] | select(.state == "CLOSED") | .number] | sort | map(tostring) | join(",")' 2>/dev/null); then
	closed=""
	echo "주의: 닫은 PR 목록을 읽지 못했다(저장소 주소와 gh 로그인을 본다). 닫은 PR이 적힌 할 일은 자동으로 끝나지 않는다." >&2
fi
{
	echo "# 이 묶음에 든 합친 PR 목록. 서버가 뜰 때 이어진 할 일을 끝낸다(결정 #22). deploy/pack.sh가 만든다."
	echo "project=${GARLIC_RELEASE_PROJECT:-garlic}"
	echo "repo=$repo"
	echo "commit=$commit"
	echo "prs=$prs"
	echo "closed=$closed"
} >"$out/release.properties"
echo "합친 PR 목록을 넣었다: release.properties (커밋 $(git rev-parse --short HEAD), $(git rev-parse --abbrev-ref HEAD) 브랜치)"
if [ -n "$(git status --porcelain --untracked-files=no 2>/dev/null)" ]; then
	echo "주의: 커밋하지 않은 변경이 있다. 묶음은 커밋한 판과 다를 수 있다." >&2
fi

chmod +x "$out/mysql-init.sh" "$out/backup.sh" "$out/status.sh" "$out/restore.sh"
COPYFILE_DISABLE=1 tar -czf target/garlic-deploy.tgz -C target garlic-deploy
echo "만들었다: target/garlic-deploy.tgz"

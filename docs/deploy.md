# 배포

Garlic 서버를 AWS에 올리고 운영하는 사람이 읽는 문서다. 2026-11-17~18에 AWS 서울 리전의 EC2에 올렸고, 2026-11-19에 새 묶음으로 바꿔 올렸다. 로컬에서 해 본 것, 배포한 서버에서 확인한 것, 아직 해 보지 않은 것을 나눠 적었다.

AWS 계정과 결제는 사람이 직접 다룬다. 서버 안에서 돌릴 명령과 파일은 `deploy/`에 있다.

## 새 판 올리기

이미 돌고 있는 서버에 main의 새 판을 올릴 때는 개발 컴퓨터의 저장소 루트에서 명령 하나를 돌린다. 서버를 처음 세울 때는 아래 "서버에 올리는 순서"를 따른다.

따로 넣을 설정은 없다. 서버는 `.mcp.json`에 적힌 Garlic 주소의 도메인으로 `ubuntu` 사용자로 접속하고, 키는 `~/.ssh/garlic-key.pem`(AWS에서 만든 키)을 쓴다. 다른 서버나 키를 쓸 때만 환경 변수 `GARLIC_DEPLOY_HOST`(예: `ubuntu@서버주소`)와 `GARLIC_DEPLOY_KEY`(키 파일 경로)를 넣는다. CI를 읽는 데는 GitHub CLI가 필요하다. 이 저장소는 비공개라서, 이 컴퓨터에서 `gh auth login`으로 저장소를 읽을 수 있어야 한다.

올릴 때는 이것 하나다.

```bash
deploy/ship.sh
```

`deploy/ship.sh`가 하는 일이다.

1. 서버에 접속해 올라가 있는 판과 `origin/main`을 비교한다. 같은 커밋이 이미 올라가 있고 미리보기를 같이 올리는 것이 아니면 멈춘다. 지난 배포가 중간에 끊겼으면(서버의 `~/garlic-deploy/.deploy-unfinished`가 남아 있다) 같은 커밋도 다시 올린다.
2. 올릴 커밋의 GitHub CI를 읽는다. `hooks`, `server`, `web`이 모두 성공이어야 한다. 하나라도 실패했거나, 아직 돌고 있거나, 없으면 어느 검사인지 알리고 멈춘다. 긴급할 때만 `deploy/ship.sh --skip-ci`로 이 확인을 건너뛴다. 확인 질문(`y`)은 그대로다. 되돌리기는 새 커밋을 올리지 않으므로 이 확인을 하지 않는다.
3. 새로 들어가는 PR과 DB 변경 파일을 보여 준다. `y`를 눌러야 이어 간다.
4. `origin/main`을 임시 폴더에 꺼내 화면과 서버를 빌드하고 묶는다. 내 작업 폴더와 브랜치는 건드리지 않는다. JDK 17 이상과 Node 22가 있어야 한다.
5. 묶음을 서버로 보낸다.
6. 서버에서 DB를 백업하고, 설정 파일(`compose.yaml`, `Dockerfile`, `.dockerignore`, `mysql-init.sh`, `db_accounts.sql`, `backup.sh`, `status.sh`, `restore.sh`, `env.example`)이 그대로인지 본다. 하나라도 바뀌었으면 아무것도 바꾸지 않고 멈춘다. Nginx 설정이 바뀌었으면 임시 컨테이너에서 `nginx -t`로 확인하고, 통과하지 못하면 역시 멈춘다.
7. 직전 판(실행 파일, `release.properties`, 화면, Nginx 설정)을 서버의 `~/garlic-prev`에 남기고(중간에 끊긴 판이나 같은 판을 다시 올릴 때는 그 전에 남긴 것을 그대로 둔다) 실행 파일을 바꿔 서버를 다시 띄운다. 3분 안에 `Started GarlicApplication`이 나오지 않으면 직전 실행 파일로 스스로 되돌리고 멈춘다.
8. 화면(`web/`)을 맞추고, Nginx 설정이 바뀌었으면 맞춘 뒤 Nginx를 다시 띄운다. 끝으로 서버 안에서 Nginx를 거쳐 `/healthz`가 200인지 본다. 새 Nginx 설정으로 30초 안에 200이 나오지 않으면 Nginx 설정만 직전 것으로 되돌리고 실패로 끝난다.

서버가 다시 뜨는 10~20초 동안 서버 주소는 502다. 화면만 바뀐 판도 같은 명령으로 올린다. 미리보기(`/preview/`)까지 바꾸려면 `deploy/ship.sh --preview`로 올린다.

되돌릴 때는 이것이다. 직전 판의 실행 파일, 화면, Nginx 설정을 다시 놓는다. DB는 되돌리지 않는다. DB 변경 파일이 든 판을 되돌리면 옛 실행 파일이 바뀐 테이블과 맞지 않을 수 있다.

```bash
deploy/ship.sh --rollback
```

설정 파일이 바뀐 판과, 이 문서에 그 판만의 순서가 적힌 판(아래 "Caddy에서 Nginx로 바꾼 뒤 처음 올릴 때", "트리거를 권한으로 바꾼 뒤 처음 올릴 때", "로그 보관 기간을 넣은 뒤 처음 올릴 때" 같은 것)은 자동으로 올리지 않는다. 그 순서대로 사람이 올린다.

서버 쪽 일은 `deploy/on-server.sh`가 한다. 시험은 `node --test deploy/on-server.test.mjs`이고 가짜 `docker`로 돈다. CI 판단 시험은 `node --test deploy/ci-gate.test.mjs`이고 가짜 `gh`로 돈다. 가동 확인과 하루 상태의 시험은 `node --test deploy/uptime.test.mjs deploy/status.test.mjs`다. 앞단 설정의 시험은 `node --test deploy/nginx.test.mjs`이고 Docker로 진짜 Nginx를 띄운다.

### DB 변경이 실패했을 때

`ship.sh`가 "DB 변경 파일이 실패해 DB가 반만 바뀌어 있을 수 있다"로 멈췄을 때 한다. 직전 실행 파일로 돌아와 서버는 떠 있지만, MySQL은 표를 바꾸는 문장을 되돌리지 않는다. 실패한 파일의 앞 문장이 만든 것과 Flyway의 실패 기록이 DB에 남고, 그 기록이 있는 동안은 고친 판도 뜨지 않는다. 아래에서 하나를 골라 정리한 뒤 고친 판을 올린다. 데이터를 지우는 일이라 사람이 한다.

서버의 `~/garlic-deploy`에서 실패한 파일을 본다.

```bash
docker compose exec -T mysql sh -c 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" mysql -uroot garlic -t -e "SELECT version, script, success FROM flyway_schema_history WHERE success = 0"'
```

- 손으로 정리한다. 배포 뒤에 쓴 데이터가 남는다. 실패한 파일을 위에서부터 읽고, 실패한 문장 앞의 것이 만든 표나 열을 반대 순서로 지운다. 데이터를 고치거나 지운 문장이 있으면 이 방법을 쓰지 않는다. 다 되돌린 뒤 실패 기록을 지운다.

```bash
./backup.sh
docker compose exec mysql sh -c 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" mysql -uroot garlic'
```

```sql
-- 예: 실패한 파일의 앞 문장이 CREATE TABLE new_table 이었을 때
DROP TABLE new_table;
DELETE FROM flyway_schema_history WHERE success = 0;
```

- 배포 직전 백업으로 되살린다. 쉽지만 그 백업 뒤에 쓴 데이터가 사라진다. `backups/`에서 처음 실패한 배포가 만든 파일을 고른다. 그 뒤에 다시 올려 봤으면 가장 최근 파일은 이미 반만 바뀐 DB다.

```bash
./restore.sh backups/garlic-시각.sql.gz --replace-current-data
```

2026-12-24에 로컬 Docker에서 두 방법을 다 해 봤다. 정리하기 전에는 고친 판이 `Detected failed migration`으로 실패했고, 정리한 뒤에는 둘 다 끝까지 올라갔다.

## 정한 것

2026-11-17에 사람이 정했다. 기준은 직접 내는 돈이 없는 쪽이고, 틀어지면 나중에 바꾼다.

| 항목 | 정한 값 |
| --- | --- |
| MySQL을 두는 곳 | 서버와 같은 컴퓨터. RDS는 쓰지 않는다 |
| 도메인 | 사지 않는다. 무료 이름을 쓴다. DuckDNS로 골랐다 |
| HTTPS를 받는 곳 | 같은 컴퓨터의 Nginx(2026-11-20에 Caddy에서 바꿨다. 결정 #26) |
| 서버를 켜 두는 방법 | Docker Compose. 서버, MySQL, Nginx 셋이다 |
| 백업 | 매일 내보내 S3에 14일치. 한 달에 한 번과 2027-03-04 전에 AWS 밖으로 내려받는다 |
| 토큰 횟수 제한 | 같은 곳에서 15분 안에 30번 틀리면 15분 막는다. 코드의 기본값이다 |
| AWS 계정과 결제 | 사람이 직접 다룬다 |

### 무료 이름을 DuckDNS로 고른 이유

2026-11-17에 DuckDNS, Let's Encrypt, 공개 접미사 목록(Public Suffix List)의 문서를 읽고 골랐다.

- 무료다. DuckDNS의 소개 글에 `duckdns.org`의 하위 이름을 원하는 주소로 가리키게 해 주는 무료 서비스라고 적혀 있다. 가입은 구글, GitHub 같은 다른 서비스의 계정으로 로그인하는 것이 전부다.
- 인증서 발급 한도를 남과 나눠 쓰지 않는다. Let's Encrypt는 등록된 도메인 하나에 7일 동안 50장까지 발급하고, 무엇이 등록된 도메인인지는 공개 접미사 목록으로 정한다. `duckdns.org`는 그 목록에 있어서(2026-11-15판에서 확인) 내 하위 이름이 따로 세어진다. 가입 없이 쓰는 `nip.io`와 `sslip.io`는 목록에 없어서 모든 사용자가 한도를 같이 쓴다.
- 서버의 주소가 바뀌어도 이름이 그대로다. `nip.io` 방식은 이름에 주소가 들어 있어서 주소가 바뀌면 이름도 바뀐다.
- Nginx의 ACME 모듈이 쓰는 확인 방식(HTTP-01)은 이름이 서버를 가리키고 80번 포트가 밖에서 닿으면 된다. DuckDNS에 따로 설정할 것이 없다.

DuckDNS 이름(garlics.duckdns.org)에 공인 인증서가 발급되는 것은 2026-11-18에 확인했다(아래 "배포한 서버에서 확인한 것"). DuckDNS의 문서에는 가동 시간을 약속하는 글이 없다. DuckDNS가 멈추면 이름을 찾지 못해 접속이 끊긴다. 그때는 도메인을 사서 바꾼다. 순서는 아래 "자체 도메인으로 옮기기"에 있다.

DuckDNS에 로그인하면 계정 토큰이 나온다. 이 토큰으로 이름이 가리키는 주소를 바꿀 수 있어서 비밀 값이다. 서버의 주소를 고정해 두면 한 번만 넣으면 되니 이 토큰은 서버에도 파일에도 두지 않는다.

### 드는 돈

모두 AWS 크레딧에서 나간다. 직접 내는 돈은 없다.

| 항목 | 요금 | 확인한 곳 |
| --- | --- | --- |
| S3 저장 (서울, Standard) | 1GB에 한 달 0.025달러 | AWS 요금 파일, 2026-11-16판 |
| S3 올리기 | 1,000번에 0.0045달러 | 같은 파일 |
| 공인 IPv4 주소 | 한 시간에 0.005달러. 30일이면 3.6달러 | AWS VPC 요금 페이지 |
| 서버(t3.small)와 디스크 | 이번에 확인하지 못했다. 노션 "기술 선택지"에는 서버가 한 달 19달러쯤으로 적혀 있다 | |

로컬에서 내보낸 백업 파일은 8KB였다. 14일치를 둬도 1MB가 안 돼서 S3 요금은 한 달에 0.01달러에 못 미친다. 공인 IPv4 주소 요금은 전에 계산에 넣지 않았던 것이다. 2027-03-04까지 넉 달이면 14달러쯤이다.

## 올라가는 것

`deploy/pack.sh`가 아래 파일을 한 폴더(`garlic-deploy/`)로 묶는다. 서버에는 이 묶음만 올린다. 저장소를 서버에 받지 않고, 서버에서 빌드하지 않는다.

| 파일 | 하는 일 |
| --- | --- |
| `compose.yaml` | 컨테이너 셋을 정한다. 밖에서 닿는 포트는 Nginx의 80과 443뿐이다 |
| `nginx/` | 앞단 설정. `nginx.conf`와 `templates/`(서버 블록, 화면·서버 경로 나누기, 보안 헤더). HTTPS를 받아 화면 주소는 `web/`의 파일로, 나머지는 서버로 넘긴다. 공식 이미지(`nginx:1.30`)에 든 ACME 모듈(`ngx_http_acme_module`)로 Let's Encrypt 인증서를 받고 갱신한다. 80으로 온 요청은 443으로 넘긴다 |
| `Dockerfile`, `garlic.jar` | 서버. 실행 파일은 개발 컴퓨터에서 만들어 넣는다. 화면은 들어 있지 않다 |
| `web/` | 화면(`npm --prefix web run build`의 결과). Nginx가 내보낸다. 화면만 바뀐 판도 `deploy/ship.sh`로 올린다 |
| `mysql-init.sh`, `db_accounts.sql` | MySQL이 처음 뜰 때 데이터베이스와 계정 둘을 만든다 |
| `backup.sh`, `restore.sh` | 내보내기와 되살리기 |
| `status.sh` | 하루 한 번 서버 상태를 디스코드에 보낸다. 아래 "서버가 멈추면 알린다" |
| `monitoring/` | Prometheus의 수집 대상과 알림 규칙, alertmanager의 디스코드 설정, Grafana의 데이터 원본과 대시보드. 평소에는 쓰지 않고 모니터링을 켰을 때만 읽는다. 아래 "서버 지표와 그래프" |
| `env.example` | `.env`에 넣을 이름. 값은 없다 |
| `preview/` | 가짜 데이터로 도는 화면 미리보기(`/preview/`). 비어 있을 수 있다. 아래 "화면 미리보기" |

`compose.yaml`이 정해 둔 것은 이렇다.

- 서버는 읽기와 쓰기만 하는 계정(`garlic_app`)으로 DB에 붙고, 변경 파일은 다른 계정(`garlic_migrate`)이 적용한다.
- 토큰 횟수 제한은 Nginx가 적어 주는 헤더(`X-Forwarded-For`)의 주소로 센다. Nginx는 보낸 사람이 지어내 붙인 헤더를 버리고 자기가 본 주소(`$remote_addr`)로 덮어쓴다. 흔한 예제의 `$proxy_add_x_forwarded_for`를 쓰면 지어낸 값이 이어 붙으니 바꾸지 않는다.
- Nginx는 요청 기록(access log)을 남기지 않는다. 초대 링크(`/invite/{값}`) 같은 주소에 비밀 값이 들어 있다. 서버에 닿지 못한 요청은 오류 로그에 보낸 곳의 주소와 함께 남는데, 비밀 값이 드는 `/invite/`와 `/auth/`는 오류 로그도 남기지 않는다.
- HTTPS만 쓰게 하는 헤더를 켠다. 시간은 `.env`의 `GARLIC_HSTS_MAX_AGE`이고 처음에는 300초다.
- 서버의 메모리는 512MB까지(`-Xmx512m`), MySQL의 버퍼는 256MB다. MySQL의 성능 통계와 바이너리 로그는 껐다. 서버가 한 대이고 복구는 내보낸 파일로 하기 때문이다.
- 셋 다 멈추면 다시 뜬다(`restart: unless-stopped`).
- 셋의 로그는 Docker의 `json-file`로 컨테이너마다 20MB짜리 파일 5개까지 둔다. 넘으면 가장 오래된 파일부터 지운다. 기간이 아니라 크기로 돌아서, 남는 기간은 요청 수에 따라 달라진다. 셋을 합쳐 300MB를 넘지 않는다(서버 디스크 20GB). 컨테이너를 새로 만들면(새 판으로 서버를 다시 띄울 때 등) 그 컨테이너의 전 로그도 지워진다. 개인정보처리방침(`/privacy`)의 "서버 로그"와 "보관과 지우기"가 이 값을 적고 있으니 바꾸면 같이 고친다.

## 사람이 AWS에서 하는 일

순서대로 한다. 1, 3, 6번은 2026-11-17에, 4, 5번은 2026-11-23에 했다. AWS 화면의 이름이 다를 수 있다.

1. EC2 서버를 만든다. 서울 리전, t3.small, Ubuntu 24.04 LTS(x86_64), 디스크 20GB. 접속용 키를 만들어 내 컴퓨터에 둔다.
2. 방화벽(보안 그룹)에서 들어오는 길을 셋만 연다. 22번은 내 주소에서만, 80번과 443번은 어디서나. 3306과 8080은 열지 않는다.
3. 고정 주소(Elastic IP)를 하나 받아 서버에 붙인다. 서버를 껐다 켜도 주소가 바뀌지 않게 하려는 것이다.
4. S3 버킷을 하나 만든다. 공개 접근은 모두 막아 둔다. 수명 주기 규칙을 하나 넣는다. `garlic/` 아래의 파일을 14일 뒤에 지운다.
5. 서버에 붙일 역할(IAM 역할)을 만든다. 권한은 그 버킷의 `garlic/` 아래에 파일을 올리는 것(`s3:PutObject`) 하나다. 서버에 붙인다. 접근 키는 만들지 않는다.
   - 역할 만들기에서 신뢰할 엔터티는 AWS 서비스, 사용 사례는 EC2로 고른다. 그래야 EC2의 "IAM 역할 수정" 목록에 나온다. 권한은 고르지 않고 만든 뒤, 역할의 권한 탭에서 인라인 정책을 JSON으로 넣는다. `버킷이름`은 4번의 이름으로 바꾼다.

     ```json
     {
       "Version": "2012-10-17",
       "Statement": [
         { "Effect": "Allow", "Action": "s3:PutObject", "Resource": "arn:aws:s3:::버킷이름/garlic/*" }
       ]
     }
     ```

   - 서버에 붙이는 것은 EC2 인스턴스의 작업 > 보안 > IAM 역할 수정에서 한다. 서버를 다시 켤 필요는 없다. 서버에서 `aws sts get-caller-identity`를 돌리면 붙은 역할 이름이 나온다.
   - 2026-11-23에 역할 `garlic-backup-role`, 인라인 정책 `garlic-backup-put`, 수명 주기 규칙 `garlic-14days`로 만들었다. 버킷 이름은 서버 `.env`의 `GARLIC_BACKUP_BUCKET`에 있다.
6. DuckDNS에 로그인해 이름을 하나 만들고 3번의 주소를 넣는다. `이름.duckdns.org`가 서버의 이름이 된다.

## 서버에 올리는 순서

### 1. 묶음을 만든다 (개발 컴퓨터)

저장소 루트에서 돌린다. Node 22.22.2 이상, JDK 17 이상이 필요하다.

```bash
npm --prefix web ci
```

```bash
npm --prefix web run build
```

```bash
./mvnw -B -DskipTests package
```

```bash
deploy/pack.sh
```

`target/garlic-deploy.tgz`가 나온다. `web/dist`에 화면이 없으면 `pack.sh`가 이유를 알려 주고 멈춘다. 이 파일을 서버로 보낸다. 보내는 것(`scp`)은 해 보지 않았다.

### 2. 서버에 Docker를 깐다

이 절의 명령은 Docker와 AWS의 문서에서 옮겨 적은 것이다. 2026-11-17에 문서를 읽었고 돌려 보지는 않았다.

Docker 문서의 Ubuntu 설치 순서를 따른다(https://docs.docker.com/engine/install/ubuntu/). Ubuntu 24.04가 지원 목록에 있다. 그 문서의 "Install using the apt repository"대로 Docker의 저장소를 등록한 뒤 아래 명령으로 깐다. Compose까지 같이 깔린다.

```bash
sudo apt install docker-ce docker-ce-cli containerd.io docker-buildx-plugin docker-compose-plugin
```

깐 뒤에 지금 사용자를 `docker` 그룹에 넣는다. Docker 문서의 설치 뒤 단계다(https://docs.docker.com/engine/install/linux-postinstall/). 넣지 않으면 이 문서의 `docker compose` 명령과 cron이 돌리는 백업이 권한이 없다고 거절된다.

```bash
sudo usermod -aG docker $USER
```

서버에서 나갔다가 다시 접속해야 그룹이 적용된다. 그룹이 없다고 나오면 `sudo groupadd docker`를 먼저 돌린다. 적용됐는지는 아래 명령이 `sudo` 없이 도는지로 본다.

```bash
docker run hello-world
```

Docker 문서는 `docker` 그룹이 관리자와 같은 권한을 준다고 적어 두었다. 이 서버에 접속하는 계정은 서버를 올리는 사람 하나로 둔다. 같은 문서에 Ubuntu에서는 Docker가 서버를 켤 때 스스로 뜬다고 적혀 있다.

백업을 S3에 올리려면 AWS CLI(`aws`)를 깐다. AWS 문서의 리눅스(x86, 64비트) 순서다(https://docs.aws.amazon.com/cli/latest/userguide/getting-started-install.html). 압축을 풀 `unzip`이 없으면 `sudo apt install unzip`으로 먼저 깐다.

```bash
curl "https://awscli.amazonaws.com/awscli-exe-linux-x86_64.zip" -o "awscliv2.zip"
```

```bash
unzip awscliv2.zip
```

```bash
sudo ./aws/install
```

```bash
aws --version
```

문서에 따르면 `aws`는 `/usr/local/bin`에 놓인다. cron은 그 폴더를 찾지 않는다. `backup.sh`가 `/usr/local/bin`과 `/snap/bin`을 스스로 더해서 찾는다. 다른 곳에 깔았으면 7번의 cron 줄 위에 `PATH=`를 넣는다.

### 3. 값을 넣고 띄운다

묶음을 풀고 `.env`를 만든다.

```bash
tar -xzf garlic-deploy.tgz
```

```bash
cd garlic-deploy && cp env.example .env && chmod 600 .env
```

`.env`에 값을 채운다. 비밀번호 셋은 서버에서 아래 명령으로 하나씩 만든다. 영어, 숫자, `-`, `_`만 쓴다. 다른 글자가 있으면 MySQL이 처음 뜰 때 이유를 알려 주고 멈춘다.

```bash
openssl rand -hex 24
```

| 이름 | 값 |
| --- | --- |
| `GARLIC_DOMAIN` | 서버의 이름. `https://` 없이 적는다 |
| `MYSQL_ROOT_PASSWORD` | MySQL 관리자의 비밀번호. 되살릴 때만 쓴다 |
| `GARLIC_DB_MIGRATION_PASSWORD` | 변경 파일용 계정의 비밀번호. 백업을 내보낼 때도 쓴다 |
| `GARLIC_DB_PASSWORD` | 서버용 계정의 비밀번호 |
| `GARLIC_BACKUP_BUCKET` | 백업을 올릴 S3 버킷의 이름. 비우면 서버에만 남는다 |
| `GARLIC_BACKUP_DISCORD_WEBHOOK` | 백업이 실패하면 글을 올릴 디스코드 웹훅 주소. 비우면 알리지 않는다. 7번에서 만든다 |
| `GARLIC_HSTS_MAX_AGE` | 처음에는 300 |
| `GARLIC_GOOGLE_CLIENT_ID`, `GARLIC_GOOGLE_CLIENT_SECRET` | 사람의 구글 로그인. 만드는 순서는 `docs/accounts.md`의 "사람이 구글 클라우드에서 할 일"에 있다. 비우면 아무도 로그인하지 못한다 |

`GARLIC_CREATOR_EMAILS`는 2026-11-26부터 쓰지 않는다(결정 항목 #33). 2026-11-27에 `deploy/compose.yaml`과 `deploy/env.example`에서 지웠다.

`GARLIC_GITHUB_TOKEN`은 스킬 추천(`find_skills`, `recommend_setting`)이 GitHub를 읽을 때 쓴다. 비우면 스킬 추천은 거절되고, 승인된 세팅의 새 버전 확인은 토큰 없이 공개 저장소만 본다. 토큰을 넣으려면 공개 저장소 읽기만 되는 토큰을 쓴다. 비공개 저장소를 읽는 토큰을 넣으면 누구나 자기 프로젝트의 세팅으로 그 저장소의 최신 태그를 볼 수 있다.

띄운다.

```bash
docker compose up -d --build
```

```bash
docker compose logs garlic
```

로그에 `Successfully applied 5 migrations`와 `Started GarlicApplication`이 나오면 테이블이 만들어지고 서버가 뜬 것이다. 비밀번호는 로그에 남지 않는다. MySQL의 비밀번호는 데이터 폴더가 비어 있는 첫 실행에만 정해진다. 그 뒤에 `.env`의 값을 바꾸면 서버가 DB에 붙지 못한다.

### 4. 첫 프로젝트를 만든다

구글 계정으로 `https://서버 이름`에 로그인해 화면에서 프로젝트를 만든다. 만든 사람이 주인이 된다. 구글 로그인 앱이 "테스트" 상태인 동안은 구글 클라우드에 테스트 사용자로 넣은 메일만 로그인된다.

화면에서 만들 수 없거나 주인 자리를 다른 메일로 옮길 때는 서버의 터미널에서 명령으로 주인 자리 초대 링크를 만든다. 인터넷으로 들어오는 주소에는 이 기능이 없다.

```bash
docker compose run --rm garlic owner --project game --label '게임 프로젝트' --email 주인의구글메일
```

링크가 화면에 한 번만 나오고 7일 안에 한 번만 쓴다. 출력을 파일로 돌리거나 다른 도구를 거쳐 돌리면 거기에 남는다. 옵션은 `README.md`의 "서버 명령으로 주인 자리 초대 만들기"에 있다.

### 5. 팀원을 초대한다

주인은 화면의 "팀원"에서 팀원과 승인자를 메일로 초대한다. 초대받은 사람은 그 메일의 구글 계정으로 로그인해 수락하고, 화면의 "에이전트"에서 자기 에이전트용 토큰을 발급한다. 토큰은 발급할 때 한 번만 보인다. 저장소, 이슈, PR에 적지 않는다.

### 6. 팀원이 환경 변수를 넣는다

| 환경 변수 | 값 |
| --- | --- |
| `GARLIC_TOKEN` | 5번에서 발급한 에이전트용 토큰 |
| `GARLIC_SERVER` | `https://서버 이름`. 훅은 여기 적은 서버로만 토큰을 보낸다 |

프로젝트 저장소의 `.mcp.json`에는 `https://서버 이름/p/game/mcp`를 적는다. 토큰은 적지 않는다. 넣은 뒤 세팅 점검 스킬(`garlic:setup-check`)을 돌린다.

### 7. 백업을 매일 돌린다

서버를 올린 사용자(2번에서 `docker` 그룹에 넣은 사용자)의 `crontab -e`에 한 줄을 넣는다. 아래는 매일 18시 17분(UTC, 한국 시각 새벽 3시 17분)에 돌린다. 배포한 서버에 2026-11-19에 이 줄을 걸었다.

```
17 18 * * * cd $HOME/garlic-deploy && ./backup.sh >> backups/backup.log 2>&1
```

cron은 명령을 찾는 곳(PATH)이 `/usr/bin:/bin`뿐이다. `backup.sh`는 `/usr/local/bin`과 `/snap/bin`을 더해서 `aws`를 찾는다. 그래도 못 찾거나, `docker`를 쓸 권한이 없거나, S3가 거절하면 이유를 `backups/backup.log`에 적고 0이 아닌 값으로 끝난다. 못 올린 날에도 내보낸 파일은 서버의 `backups/`에 남는다. `aws`를 다른 곳에 깔았으면 그 줄 위에 `PATH=/usr/local/bin:/usr/bin:/bin`처럼 한 줄을 넣는다.

손으로 돌리면 내 PATH로 돌아서 cron에서만 생기는 문제가 보이지 않는다. 그래서 cron과 같은 환경(`env -i`, `PATH=/usr/bin:/bin`)으로 한 번 돌렸고, 0으로 끝나고 파일이 생긴 것을 봤다. 2026-11-23에 `backups/backup.log`를 보니 cron이 11-19부터 11-22까지 매일 18시 17분에 돌아 모두 `내보냈다`로 끝났다. 2026-11-23에 버킷을 만들어 `GARLIC_BACKUP_BUCKET`을 넣었다. 그 뒤로는 서버 디스크에 사흘치, S3에 14일치가 남고 `backups/backup.log`의 마지막 줄이 `S3에 올렸다`가 된다.

백업이 실패하면 디스코드 채널에 글이 올라온다. `backup.sh`가 0이 아닌 값으로 끝날 때 `.env`의 `GARLIC_BACKUP_DISCORD_WEBHOOK`으로 "갈릭 백업이 실패했다(시각, 종료 코드)" 한 줄을 보낸다. 성공한 날은 보내지 않는다. 글에는 DB 내용을 넣지 않고, `@everyone` 같은 호출은 막아 둔다. 알리지 못해도 백업의 결과는 바뀌지 않고, 못 알린 이유가 `backups/backup.log`에 남는다.

cron 줄이 사라지는 등으로 `backup.sh`가 아예 돌지 않은 날은 이 알림이 오지 않는다. 대신 `backup.sh`가 끝까지 간 때를 `backups/last-success`에 남기고, 매일 오는 하루 상태(`status.sh`)가 26시간 넘게 새 백업이 없으면 "확인할 것이 있어요"로 알린다. 하루 상태 글까지 오지 않으면 서버나 cron이 멈춘 것이다.

1. 주인이 알림을 받을 디스코드 채널의 설정에서 연동 > 웹후크 > 새 웹후크를 만들고 웹후크 URL을 복사한다.
2. 그 주소를 서버 `.env`의 `GARLIC_BACKUP_DISCORD_WEBHOOK`에 넣는다. 주소를 아는 사람은 누구나 그 채널에 글을 올릴 수 있으니 `.env`에만 둔다. `https://discord.com/api/webhooks/`로 시작하지 않으면 알리지 않는다.
3. 알림이 오는지 보려면 실패를 한 번 만든다. 서버의 배포 폴더에서 `GARLIC_BACKUP_BUCKET=없는-버킷 ./backup.sh`를 돌리면 내보내기는 되고 S3 단계에서 실패해 채널에 글이 올라온다. 내보낸 파일은 `backups/`에 그대로 남는다.

`.env`를 다시 읽을 필요는 없다. `backup.sh`가 돌 때마다 읽는다.

### 8. HTTPS를 확인한 뒤 기억 시간을 올린다

아래 "배포한 날 확인할 것"을 본 뒤 `.env`의 `GARLIC_HSTS_MAX_AGE`를 31536000(1년)으로 바꾸고 다시 올린다. 브라우저는 이 헤더를 한 번 받으면 그 시간 동안 그 이름을 HTTP로 열지 않는다.

```bash
docker compose up -d
```

## Caddy에서 Nginx로 바꾼 뒤 처음 올릴 때

2026-11-20에 앞단을 Caddy에서 Nginx로 바꿨다(결정 #26). 서버에 아직 Caddy 묶음이 돌고 있으면 처음 한 번은 이렇게 올린다. 배포한 서버는 2026-11-23에 이 순서로 바꿨다.

- 새 묶음(`nginx/`, `web/` 폴더가 든 것)을 풀고 `compose.yaml`을 바꾼다. `Caddyfile`은 더 쓰지 않는다.
- 옛 `caddy` 컨테이너가 80과 443을 잡고 있으면 Nginx가 뜨지 못한다. `docker compose up -d --remove-orphans`로 띄워 옛 컨테이너를 같이 내린다.
- Nginx가 처음 뜰 때 Let's Encrypt에서 인증서를 새로 받는다. Caddy가 받아 둔 인증서는 옮기지 않는다. 80번 포트가 밖에서 닿아야 한다(지금과 같다). 인증서를 받기 전에는 HTTPS 접속이 실패한다.
- 인증서와 ACME 계정 키는 `nginx-cache` 볼륨(`/var/cache/nginx/acme-letsencrypt`)에 있다. 지우면 다시 받는다. 자주 지우면 발급 한도에 걸린다.
- 잘 뜬 것을 본 뒤 옛 `caddy-data`, `caddy-config` 볼륨은 지워도 된다.
- 로컬에서 `GARLIC_DOMAIN=localhost`로 띄워 HTTPS를 보던 것은 이제 안 된다. Nginx는 `localhost`에 인증서를 스스로 만들지 않는다.

2026-11-20에 로컬에서 확인한 것: 공식 `nginx:1.29`(1.29.8) 이미지에 `ngx_http_acme_module.so`가 들어 있다. 이 설정으로 `nginx -t`가 통과한다. 같은 `routes.conf`를 HTTP 8088에 붙여 띄우고 `curl`로 23개 주소를 불렀다. 화면 주소는 화면 파일과 보안 헤더를, 서버 주소는 서버(대신 띄운 작은 응답기)로 갔고, 지어낸 `X-Forwarded-For: 6.6.6.6`은 버려지고 Nginx가 본 주소가 넘어갔다. 실제 인증서 발급, 80에서 443으로 넘기면서 인증서 확인을 받는 것, 인증서를 받기 전의 동작은 서버에서만 확인된다.

## 트리거를 권한으로 바꾼 뒤 처음 올릴 때

2026-11-24에 DB의 트리거를 모두 지우고, 지우기·고치기 금지를 서버 계정의 권한으로 바꿨다(결정 #29, 변경 파일 0024, 0025, `R_app_grants.sql`). 그 전 묶음이 돌던 서버에는 처음 한 번 관리자가 계정을 바꿔야 한다. 변경 파일용 계정에는 남에게 권한을 줄 수 있는 권한(GRANT OPTION)이 없어서, 이것만은 Flyway가 하지 못한다.

1. 새 묶음을 풀고, 서버만 멈춘다. MySQL은 그대로 둔다.

```bash
docker compose stop garlic
```

2. MySQL 관리자 계정으로 아래 다섯 문장을 돌린다. 서버 계정(`garlic_app`)이 데이터베이스 전체에 받은 권한을 거두고, 표와 열마다 권한을 받는 역할(`garlic_app_role`)을 준다. 변경 파일용 계정(`garlic_migrate`)에는 그 역할에 권한을 줄 수 있게 GRANT OPTION을 더한다.

```bash
docker compose exec -T mysql sh -c 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" mysql -uroot' <<'SQL'
CREATE ROLE IF NOT EXISTS 'garlic_app_role';
GRANT SELECT, INSERT, UPDATE, DELETE, CREATE, ALTER, DROP, INDEX, REFERENCES, TRIGGER ON `garlic`.* TO 'garlic_migrate'@'%' WITH GRANT OPTION;
REVOKE SELECT, INSERT, UPDATE, DELETE ON `garlic`.* FROM 'garlic_app'@'%';
GRANT 'garlic_app_role' TO 'garlic_app'@'%';
SET DEFAULT ROLE 'garlic_app_role' TO 'garlic_app'@'%';
SQL
```

3. 서버를 새 묶음으로 띄운다. 뜰 때 Flyway가 0024(트리거 55개 지우기), 0025(입력 검사 CHECK 28개 지우기), `R_app_grants.sql`(역할에 표와 열의 권한 주기)을 차례로 적용한다.

```bash
docker compose up -d --build garlic
```

4. 확인한다. 트리거가 0개이고, 서버 계정이 역할을 쓰고, 지우기가 막히면 된다.

```bash
docker compose exec -T mysql sh -c 'MYSQL_PWD="$MYSQL_ROOT_PASSWORD" mysql -uroot -N -e "SELECT count(*) FROM information_schema.triggers WHERE trigger_schema = '\''garlic'\''; SHOW GRANTS FOR '\''garlic_app'\''@'\''%'\'';"'
```

2026-11-24에 로컬의 MySQL 8.4 컨테이너에서 이 순서를 해 봤다. 옛 `scripts/db_accounts.sql`로 계정을 만들고 0001~0023을 적용해 트리거 55개인 상태에서 위 다섯 문장을 돌리고 0024, 0025, `R_app_grants.sql`을 적용했다. 트리거는 0개가 됐고, `garlic_app`은 역할 `garlic_app_role`로 붙어 읽기는 됐고, `DELETE FROM projects`는 오류 1142, `UPDATE projects SET created_at`은 오류 1143으로 거절됐다.

배포한 서버는 2026-11-24에 이 순서로 바꿨다(main `3c661dc`). 1번 전에 `./backup.sh`로 백업했다. 서버는 9.8초 만에 떴고, 트리거는 0개, `SHOW GRANTS FOR garlic_app`에는 역할 하나만 남았다. `R_app_grants.sql`을 처음 돌릴 때 표마다 "There is no such grant defined"(오류 1147) 경고가 로그에 남는다. 거둘 권한이 아직 없어서 나는 안내이고, 적용은 성공으로 끝난다.

2번을 하지 않고 띄우면 `R_app_grants.sql`이 GRANT OPTION이 없다는 오류로 멈추고 서버가 뜨지 않을 것이다(해 보지 않았다). 그때는 2번을 하고 다시 띄운다. 0024와 0025는 이미 적용된 채로 남는다. 서버는 지우기와 고치기 금지를 뺀 조건을 모두 코드로 거르니, 다시 띄울 때까지 데이터가 잘못 들어가지는 않는다.

## 로그 보관 기간을 넣은 뒤 처음 올릴 때

2026-11-27에 `compose.yaml`의 컨테이너 셋에 로그 한도(20MB 파일 5개)를 넣고, 쓰지 않는 `GARLIC_CREATOR_EMAILS` 줄을 `compose.yaml`과 `env.example`에서 지웠다(할 일 #9). 설정 파일이 바뀌어서 `deploy/ship.sh`가 서버에서 멈춘다. 처음 한 번은 이렇게 올린다.

1. 개발 컴퓨터에서 평소처럼 올린다.

```bash
deploy/ship.sh
```

서버에서 DB를 백업하고 묶음을 `~/garlic-new/garlic-deploy`에 푼 뒤 "설정 파일이 바뀌었다: compose.yaml env.example"로 멈춘다. 아무것도 바꾸지 않은 상태다. 멈춘 문장에 이 둘 말고 다른 파일이 있으면 이 순서로 올리지 않고 그 판의 순서를 찾는다.

2. 서버에 접속해 배포 폴더로 간다.

```bash
ssh -i ~/.ssh/garlic-key.pem ubuntu@서버주소
```

```bash
cd ~/garlic-deploy
```

3. 직전 판을 `~/garlic-prev`에 남긴다. `deploy/ship.sh --rollback`이 이 폴더의 실행 파일, 화면, Nginx 설정으로 되돌린다. `compose.yaml`과 `env.example`은 손으로 되돌릴 때 쓴다.

```bash
rm -rf ~/garlic-prev && mkdir -p ~/garlic-prev && cp -a garlic.jar release.properties nginx web compose.yaml env.example ~/garlic-prev/
```

```bash
if [ -d preview ]; then cp -a preview ~/garlic-prev/; fi
```

4. 새 판의 파일을 놓는다.

```bash
cp ~/garlic-new/garlic-deploy/compose.yaml ~/garlic-new/garlic-deploy/env.example ~/garlic-new/garlic-deploy/garlic.jar ~/garlic-new/garlic-deploy/release.properties .
```

```bash
rsync -a --delete --checksum ~/garlic-new/garlic-deploy/web/ web/ && rsync -a --delete --checksum ~/garlic-new/garlic-deploy/nginx/ nginx/
```

```bash
if [ -f ~/garlic-new/garlic-deploy/preview/index.html ]; then rsync -a --delete --checksum ~/garlic-new/garlic-deploy/preview/ preview/; fi
```

5. 셋을 다시 만든다. 로그 설정이 바뀌어서 `mysql`, `garlic`, `nginx`가 모두 새로 만들어진다. MySQL 데이터와 인증서는 볼륨에 있어서 그대로다. 그 전 컨테이너의 로그는 이때 지워진다. 30초쯤 서버 주소가 502다.

```bash
docker compose up -d --build
```

6. 확인한다. 서버가 뜨고, 셋 다 로그 한도가 붙고, 방침 화면이 열리면 된다.

```bash
docker compose logs garlic | grep 'Started GarlicApplication'
```

```bash
docker inspect --format '{{.Name}} {{json .HostConfig.LogConfig}}' $(docker compose ps -q)
```

셋 모두 `{"Type":"json-file","Config":{"max-file":"5","max-size":"20m"}}`가 나와야 한다.

```bash
curl -sI "https://$(sed -n 's/^GARLIC_DOMAIN=//p' .env | tail -n 1)/privacy" | head -n 1
```

7. 서버의 `.env`에 남은 `GARLIC_CREATOR_EMAILS` 줄은 지워도 된다. 이제 아무도 읽지 않는다.

```bash
sed -i '/^GARLIC_CREATOR_EMAILS=/d' .env
```

8. 푼 묶음을 치운다.

```bash
rm -rf ~/garlic-new ~/garlic-deploy-*.tgz
```

이 판부터는 설정 파일이 그대로인 한 다시 `deploy/ship.sh` 하나로 올라간다. 이 순서는 서버에서 해 보지 않았다. 2026-11-27에 로컬에서 바뀐 `compose.yaml`이 `docker compose config`를 통과하고 셋 모두에 같은 로그 설정이 붙는 것만 봤다.

## 운영 알림을 넣은 뒤 처음 올릴 때

2026-12-09에 서버 상태 주소(`/healthz`)와 하루 상태 스크립트(`status.sh`)를 넣었다. `status.sh`가 설정 파일 목록에 새로 들어가서 `deploy/ship.sh`가 서버에서 한 번 멈춘다. 처음 한 번은 이렇게 올린다.

1. 개발 컴퓨터에서 평소처럼 올린다. 서버에서 DB를 백업하고 "설정 파일이 바뀌었다: status.sh"로 멈춘다. 아무것도 바꾸지 않은 상태다. 멈춘 문장에 `status.sh` 말고 다른 파일이 있으면 이 순서로 올리지 않는다.

```bash
deploy/ship.sh
```

2. 서버에 접속해 새 `status.sh`를 배포 폴더에 놓는다.

```bash
ssh -i ~/.ssh/garlic-key.pem ubuntu@서버주소
```

```bash
cp ~/garlic-new/garlic-deploy/status.sh ~/garlic-deploy/ && chmod +x ~/garlic-deploy/status.sh
```

3. 서버에서 나와 다시 올린다. 이제 설정 파일이 같아서 끝까지 간다.

```bash
deploy/ship.sh
```

4. 아래 "GitHub 가동 확인과 하루 상태를 켜는 순서"의 1~5를 한다.

## 백업을 거른 날을 알리게 한 뒤 처음 올릴 때

2026-12-24에 `backup.sh`가 성공한 때를 남기고 `status.sh`가 그것을 보게 했다. 두 파일이 바뀌어서 `deploy/ship.sh`가 서버에서 한 번 멈춘다. 처음 한 번은 이렇게 올린다. 다른 파일이 같이 적혀 있으면 그 파일의 순서가 이 문서에 있는지 먼저 본다.

1. 개발 컴퓨터에서 `deploy/ship.sh`를 돌린다. "설정 파일이 바뀌었다: backup.sh status.sh"로 멈춘다.
2. 서버에 접속해 새 파일을 놓는다.

```bash
cp ~/garlic-new/garlic-deploy/backup.sh ~/garlic-new/garlic-deploy/status.sh ~/garlic-deploy/ && chmod +x ~/garlic-deploy/backup.sh ~/garlic-deploy/status.sh
```

3. 개발 컴퓨터에서 `deploy/ship.sh`를 다시 돌린다. 먼저 백업이 돌아 `backups/last-success`가 생긴다. 이 파일이 없으면 하루 상태가 "성공한 기록이 없어요"로 알린다.

## 서버가 멈추면 알린다

2026-12-09에 정했다(노션 "AI로 서버 운영 돕기 (AIOps 설계)"의 1단계). 알림은 백업 실패 알림과 같은 디스코드 채널로 간다.

| 무엇 | 언제 | 어디서 |
| --- | --- | --- |
| 서버가 답하지 않는다 / 다시 답한다 | 1~5분마다 보고, 바뀔 때만. 아직 켜지 않았다 | 바깥 가동 확인 서비스(아래 "바깥 가동 확인을 켜는 순서") |
| 위와 같다(보조) | 몇 시간에 한 번 보고, 바뀔 때만 | GitHub Actions(`.github/workflows/uptime.yml`, `deploy/uptime.mjs`) |
| 하루 상태: 디스크, 남은 메모리, 마지막 백업이 언제였는지, 컨테이너 셋의 상태와 다시 뜬 횟수, 지난 24시간의 서버 오류·경고 수 | 매일 한 번 | 서버의 cron(`status.sh`) |

- 상태 주소 `/healthz`는 로그인 없이 열린다. 서버가 DB에 `SELECT 1`을 물어 답하면 200과 `{"status":"ok"}`, 아니면 503과 `{"status":"down"}`을 준다. DB에는 한 번에 하나만 묻는다. 답을 받은 뒤 5초 안에 다시 오거나 다른 요청이 묻는 중에 오면 DB에 묻지 않고 직전 답을 준다. DB가 닿지 않으면 묻는 요청 하나가 커넥션을 기다리는 동안(기본 30초) 다른 요청은 직전 답을 받는다. 판 번호나 오류 내용은 주지 않는다.
- 가동 확인은 30초 간격으로 두 번 불러 둘 다 200이 아니면 멈췄다고 본다. 실행 결과는 마지막으로 알린 상태다. 멈췄다고 알렸으면 그 실행의 `health` 스텝이 실패로 끝나고, 다음 실행은 직전 실행의 결과로 상태가 바뀌었는지 안다. 그래서 멈춰 있는 동안 글은 한 번만 온다. 디스코드에 보내다 실패하면 직전 상태를 그대로 남겨 다음 실행이 다시 보낸다. 직전 실행 목록을 읽지 못한 실행은 멈췄을 때만 알린다. 저장소가 공개라 실행 기록은 누구나 본다. 기록에는 응답 코드만 찍는다.
- GitHub는 예약 실행이 실패하면 그 워크플로의 예약을 마지막으로 바꾼 사람에게 메일을 보낸다. 서버가 멈춰 있는 동안 실행될 때마다 메일이 올 수 있다.
- 예약 실행은 `GARLIC_UPTIME`이 꺼져 있어도 시작해 바로 건너뛰고, 그때마다 main 커밋에 검사 기록을 남긴다. 그래서 `deploy/ship.sh`는 커밋의 검사 목록을 읽지 않고, `test` 워크플로의 이 커밋 실행을 찾아 그 잡(`hooks`, `server`, `web`)을 읽는다. 검사 목록은 쌓인 기록 때문에 잘리고, 1000개를 넘으면 오래된 `test` 검사가 빠진다.
- 스크립트가 예상하지 못한 예외로 죽으면 실행을 실패로 두지 않고 실행 화면에 오류 표시만 남긴다. 실패는 "멈췄다고 알렸다"는 뜻이라서다.
- GitHub의 예약은 5분마다로 적었지만 그대로 돌지 않는다. 2026-12-09~24에 48번 돌았고 간격은 보통 6시간, 길면 21.5시간이었다. GitHub 문서도 붐빌 때는 늦거나 빠뜨릴 수 있다고 적는다(https://docs.github.com/en/actions/reference/workflows-and-actions/events-that-trigger-workflows). 그 사이에 멈췄다 돌아온 것은 모른다. 그래서 이것만 믿지 않는다. 공개 저장소에 60일 동안 활동이 없으면 예약이 꺼진다. 꺼지면 Actions 화면에서 다시 켠다.
- 하루 상태에는 오류의 수만 넣고 내용은 넣지 않는다. 오류에는 사용자가 보낸 값이 섞일 수 있다(개인정보처리방침의 "서버 로그"). 디스크 80% 이상, 남은 메모리 150MB 미만, 26시간 넘게 없는 백업, 멈춘 컨테이너, 오류 1건 이상 가운데 하나라도 있으면 첫 줄이 "확인할 것이 있어요"가 된다.
- 오류·경고 수는 지금 컨테이너의 로그만 센다. 배포로 서버 컨테이너를 다시 만든 날은 그 전 로그가 빠져서 적게 나온다. 로그를 읽지 못하면 "서버 로그를 읽지 못했어요"로 적는다.
- 서버가 통째로 멈춘 날은 하루 상태가 오지 않는다. 그건 가동 확인이 알린다.

### 바깥 가동 확인을 켜는 순서

사람이 가입해서 한다. 무료로 되는 곳은 둘을 찾았다. 조건은 2026-12-24에 각 회사의 글에서 읽었고, 가입해 보지는 않았다.

| 곳 | 무료 조건 | 주의 |
| --- | --- | --- |
| UptimeRobot (https://uptimerobot.com/free-uptime-monitoring/) | 50개까지 5분마다. 디스코드 알림이 들어 있다. 상업용으로 써도 된다고 적혀 있다 | 5분보다 자주 보려면 돈을 낸다 |
| HetrixTools (https://hetrixtools.com/uptimerobot-alternative/) | 15개까지 1분마다. 디스코드 알림이 된다 | 90일에 한 번은 로그인해야 계속 돈다. 잊으면 조용히 멈출 수 있다 |

오래 잊고 있어도 도는 UptimeRobot을 권한다.

1. 디스코드의 알림 채널에서 연동 > 웹후크 > 새 웹후크로 이 서비스에만 줄 주소를 새로 만든다. 백업 알림의 주소를 같이 쓰지 않으면, 서비스를 끊을 때 이것만 지우면 된다.
2. 서비스에 가입하고 알림 받을 곳(UptimeRobot은 Integrations, HetrixTools는 Contact Lists)에 디스코드를 더해 그 주소를 넣는다.
3. HTTP(S) 확인을 하나 만든다. 주소는 `https://서버 이름/healthz`, 간격은 무료에서 가장 짧은 것, 알림은 2번의 디스코드로 한다. 로그인 정보나 토큰은 넣지 않는다.
4. 알림이 오는지 본다. 확인을 하나 더 만들어 주소를 없는 경로(`https://서버 이름/healthz-test`)로 넣으면 "멈췄다"가 와야 한다. 온 것을 보고 그 확인을 지운다.
5. 위 표의 "아직 켜지 않았다"를 켠 날짜와 서비스 이름으로 바꾼다.

배포로 서버가 다시 뜨는 10~20초에 확인이 겹치면 멈췄다는 글이 한 번 올 수 있다.

### GitHub 가동 확인과 하루 상태를 켜는 순서

사람이 한다.

1. GitHub 저장소의 Settings > Secrets and variables > Actions에 비밀 값 `GARLIC_OPS_DISCORD_WEBHOOK`을 만들고, 서버 `.env`의 `GARLIC_BACKUP_DISCORD_WEBHOOK`과 같은 주소를 넣는다. 넣지 않으면 가동 확인은 돌지만 알리지 않는다.
2. 같은 화면의 Variables 탭에 변수 `GARLIC_UPTIME`을 만들고 값을 `on`으로 넣는다. 이 변수가 없으면 예약 실행이 돌지 않는다. 서버가 `/healthz`를 모르는 옛 판이면 404라서 "답하지 않아요"가 오니, 새 판을 올린 뒤에 켠다. 끄려면 값을 지우거나 `off`로 바꾼다.
3. Actions 화면에서 `uptime` 워크플로를 한 번 손으로 돌려(Run workflow) 초록으로 끝나는지 본다.
4. 서버의 `crontab -e`에 한 줄을 더한다. 매일 0시(UTC, 한국 시각 오전 9시)에 돈다.

```
0 0 * * * cd $HOME/garlic-deploy && ./status.sh >> backups/status.log 2>&1
```

5. cron과 같은 환경으로 한 번 돌려 채널에 글이 오는지 본다.

```bash
cd ~/garlic-deploy && env -i HOME="$HOME" PATH=/usr/bin:/bin ./status.sh
```

## Nginx를 1.30으로 올린 뒤 처음 올릴 때

2026-12-24에 앞단 이미지를 `nginx:1.29`에서 `nginx:1.30`으로 바꿨다. 1.29는 끝난 가지라 HTTP/2 메모리 오류(CVE-2026-123007, CVE-2026-123633)가 고쳐지지 않는다. 고친 판은 1.30.7부터다. `compose.yaml`이 바뀌어서 `deploy/ship.sh`가 서버에서 한 번 멈춘다. 처음 한 번은 이렇게 올린다.

1. 개발 컴퓨터에서 `deploy/ship.sh`를 돌린다. 서버에서 "설정 파일이 바뀌었다"로 멈춘다. `compose.yaml` 말고 다른 파일도 적혀 있으면 그 파일의 순서가 이 문서에 있는지 먼저 본다.
2. 서버에 접속해 새 `compose.yaml`을 놓고 Nginx만 새 이미지로 다시 띄운다. 그동안 몇 초 접속이 끊긴다.

```bash
cd ~/garlic-deploy
cp compose.yaml compose.yaml.prev-nginx129
cp ~/garlic-new/garlic-deploy/compose.yaml .
docker compose pull nginx
docker compose up -d --no-deps nginx
docker compose exec nginx nginx -v
```

3. 마지막 줄이 `nginx/1.30.7`보다 낮지 않은지 보고, 밖에서 `https://서버주소/healthz`가 200인지 본다. 안 되면 `cp compose.yaml.prev-nginx129 compose.yaml`로 되돌리고 `docker compose up -d --no-deps nginx`를 돌린다. 인증서는 `nginx-cache` 볼륨에 있어 다시 받지 않는다.
4. 개발 컴퓨터에서 `deploy/ship.sh`를 다시 돌려 나머지를 올린다.

이 판을 바로 올리지 못하면 서버의 `nginx/templates/garlic.conf.template`에서 `http2 on;`을 `http2 off;`로 바꾸고 `docker compose up -d --force-recreate --no-deps nginx`를 돌린다. 두 오류는 HTTP/2를 끄면 닿지 않는다.

## 모니터링을 넣은 뒤 처음 올릴 때

2026-12-09에 서버 지표와 Prometheus, alertmanager, Grafana 구성을 넣었다(아래 "서버 지표와 그래프"). `compose.yaml`, `env.example`이 바뀌고 `monitoring/` 폴더가 새로 생겼다. 같은 날 `backup.sh`, `status.sh`(`.env` 값 양끝의 따옴표를 벗긴다), `restore.sh`(중간에 멈추면 어디까지 갔는지 알린다), `.dockerignore`도 바뀌었다. 그래서 `deploy/ship.sh`가 서버에서 한 번 멈춘다. 처음 한 번은 이렇게 올린다. 모니터링을 켜지 않아도 1~3은 해야 새 판이 올라간다.

1. 개발 컴퓨터에서 평소처럼 올린다. 서버에서 DB를 백업하고 "설정 파일이 바뀌었다: compose.yaml .dockerignore backup.sh status.sh restore.sh env.example monitoring/"로 멈춘다. 아무것도 바꾸지 않은 상태다. 다른 파일이 같이 적혀 있으면 이 순서로 올리지 않는다.

```bash
deploy/ship.sh
```

2. 서버에 접속해 새 설정 파일을 배포 폴더에 놓고, `.env`에 Grafana 비밀번호를 더한다. 값이 든 비밀번호 줄이 이미 있으면 더하지 않는다. `monitoring/`은 `rsync -a --checksum --delete`로 맞춰서, 폴더가 이미 있어도 새 판과 같아진다.

```bash
ssh -i ~/.ssh/garlic-key.pem ubuntu@서버주소
```

```bash
cd ~/garlic-deploy
new=~/garlic-new/garlic-deploy
cp compose.yaml compose.yaml.prev-monitoring
cp $new/compose.yaml $new/env.example $new/.dockerignore $new/backup.sh $new/status.sh $new/restore.sh .
chmod +x backup.sh status.sh restore.sh
rsync -a --checksum --delete $new/monitoring/ monitoring/
grep -q "^GARLIC_GRAFANA_PASSWORD=." .env || echo "GARLIC_GRAFANA_PASSWORD=$(openssl rand -hex 24)" >> .env
```

3. 서버에서 나와 다시 올린다. 이제 설정 파일이 같아서 끝까지 간다. 새 서버는 관리 포트(8081)에 지표를 연다.

```bash
deploy/ship.sh
```

4. 아래 "서버 지표와 그래프"의 "켜는 순서"를 한다. `status.sh`를 이번에 처음 놓은 서버라면 위 "GitHub 가동 확인과 하루 상태를 켜는 순서"의 1~5도 한다.

## GitHub 토큰과 하루 한도를 넣은 뒤 처음 올릴 때

2026-12-24에 `compose.yaml`이 `GARLIC_GITHUB_TOKEN`과 하루 한도(`GARLIC_ITEMS_PER_DAY` 등)를 서버에 넘기게 했다. `compose.yaml`과 `env.example`이 바뀌어서 `deploy/ship.sh`가 서버에서 한 번 멈춘다. 처음 한 번은 이렇게 올린다. 다른 파일이 같이 적혀 있으면 그 파일의 순서가 이 문서에 있는지 먼저 본다.

1. 개발 컴퓨터에서 `deploy/ship.sh`를 돌린다. "설정 파일이 바뀌었다: compose.yaml env.example"로 멈춘다.
2. 서버에 접속해 새 파일을 놓는다. 스킬 추천을 쓰려면 `.env`에 `GARLIC_GITHUB_TOKEN=`과 토큰을 한 줄로 더한다. 한도는 바꿀 때만 넣는다.

```bash
cd ~/garlic-deploy
cp compose.yaml compose.yaml.prev-env
cp ~/garlic-new/garlic-deploy/compose.yaml ~/garlic-new/garlic-deploy/env.example .
docker compose config -q
```

3. 개발 컴퓨터에서 `deploy/ship.sh`를 다시 돌린다. 서버가 새 `compose.yaml`로 다시 뜬다.

나중에 `.env`의 값만 바꿨으면 서버에서 `docker compose up -d garlic`을 돌린다.

## 서버 지표와 그래프

2026-12-09에 사람이 정했다. AIOps 설계의 "서버 안에 Prometheus, Grafana를 올리지 않는다"를 바꿔, 지표 주소를 열고 모니터링 구성을 저장소에 넣되 평소에는 꺼 둔다. 남는 메모리가 1GB쯤이라서다.

| 무엇 | 하는 일 | 메모리(2026-12-09 로컬에서 잰 값) | 켜는 묶음 |
| --- | --- | --- | --- |
| 서버의 `/actuator/prometheus` | 응답 수와 시간(주소 모양, 응답 코드별), 5xx, JVM 메모리, GC, DB 연결 풀 | 서버 안 | 늘 켜짐 |
| `prometheus` | 30초마다 지표를 모은다. 15일치, 500MB까지 둔다 | 40MB(상한 192MB) | `monitoring` |
| `alertmanager` | 알림 규칙이 맞으면 디스코드로 보낸다 | 12MB(상한 64MB) | `monitoring` |
| `node-exporter` | 서버 컴퓨터의 CPU, 메모리, 디스크 | 8MB(상한 48MB) | `monitoring` |
| `grafana` | 그래프 화면. 대시보드 "Garlic 서버"가 들어 있다 | 240MB(상한 320MB) | `grafana` |

- 지표는 관리 포트(`GARLIC_MANAGEMENT_PORT`, 기본 8081)에만 열린다. Nginx는 8080만 넘기고 8081은 Compose 안에서만 닿아서 밖에서는 볼 수 없다. 관리 포트에는 `/actuator/prometheus` 하나만 열린다(시험: `MetricsPortTest`).
- 지표에는 주소의 모양(`/p/{project}/mcp`처럼 프로젝트 키를 뺀 것), 응답 코드, 시간, 메모리 같은 수만 들어간다. 사용자가 보낸 값과 로그는 들어가지 않고 서버 밖으로 나가지 않는다. 디스코드 알림에는 규칙의 이름과 값만 간다.
- Grafana는 서버 컴퓨터 안(`127.0.0.1:3000`)에서만 열린다. 보안 그룹을 열지 않는다. 내 컴퓨터에서는 SSH 터널로 본다.
- 서버가 통째로 멈춘 것은 같은 컴퓨터의 Prometheus가 알릴 수 없다. 그건 바깥에서 보는 가동 확인이 알린다(위 "서버가 멈추면 알린다").

알림 규칙은 `deploy/monitoring/rules.yml`에 있다. 시험은 `deploy/rules.test.yml`이고 CI가 `promtool`로 돌린다. 같은 알림은 12시간마다 한 번만 다시 오고, 풀리면 "풀림"이 온다.

| 알림 | 조건 |
| --- | --- |
| 서버 지표가 들어오지 않아요 | 3분 넘게 서버의 지표를 읽지 못함. 배포로 다시 뜨는 20초쯤은 알리지 않는다 |
| 서버 오류(5xx)가 늘었어요 | 10분 동안 5xx 응답 5번 이상. 서버가 뜬 뒤 처음 난 오류도 센다 |
| 응답이 느려졌어요 | MCP 연결을 뺀 요청 가운데 3초 넘게 걸린 것이 10분 넘게 10% 초과. MCP의 오래 열린 연결(GET)은 원래 길어서 뺀다 |
| DB 연결을 기다리는 요청이 있어요 | 5분 넘게 연결 풀에 기다리는 요청이 있음 |
| 서버 메모리가 거의 찼어요 | 힙이 10분 넘게 90% 초과 |
| 서버 컴퓨터의 남은 메모리가 적어요 | 쓸 수 있는 메모리가 10분 넘게 150MB 미만 |
| 서버 디스크가 거의 찼어요 | 디스크 85% 초과가 10분 넘게 |

켜는 순서다. 사람이 서버에서 한다. 위 "모니터링을 넣은 뒤 처음 올릴 때"를 먼저 한다.

1. 알림 쪽을 켠다. 서버가 다시 켜져도 스스로 뜬다.

```bash
cd ~/garlic-deploy && docker compose --profile monitoring up -d
docker compose --profile monitoring ps
free -m
```

2. 디스코드로 시험 알림을 하나 보낸다. 30초쯤 뒤 채널에 "[갈릭 확인할 것] 시험 알림"이 오면 된다. 새 글자 해석기로 바뀐다는 경고(WARN)가 찍혀도 알림은 간다. 5분 뒤에 풀림이 온다.

```bash
docker compose exec alertmanager amtool --alertmanager.url=http://localhost:9093 alert add alertname=GarlicTest --annotation=title='시험 알림' --annotation=summary='모니터링을 켰어요.' --end="$(date -u -d '+5 min' +%Y-%m-%dT%H:%M:%SZ)"
```

3. 그래프를 볼 때만 Grafana를 켠다.

```bash
docker compose --profile grafana up -d grafana
```

4. 내 컴퓨터에서 터널을 열고 브라우저로 `http://localhost:3000`을 연다. 아이디는 `admin`, 비밀번호는 서버 `.env`의 `GARLIC_GRAFANA_PASSWORD`다. 대시보드 > Garlic > "Garlic 서버"를 연다.

```bash
ssh -i ~/.ssh/garlic-key.pem -N -L 3000:127.0.0.1:3000 ubuntu@서버주소
```

5. 다 봤으면 Grafana를 끈다. 터널은 Ctrl+C로 닫는다.

```bash
cd ~/garlic-deploy && docker compose stop grafana
```

끌 때는 `docker compose --profile monitoring stop`이다. 쌓인 지표는 볼륨(`prometheus-data`)에 남는다. 지우려면 `docker compose --profile monitoring --profile grafana down`을 한 뒤 `docker volume rm garlic_prometheus-data garlic_alertmanager-data garlic_grafana-data`를 한다. 지표만 지워지고 DB와는 관계없다.

- `deploy/ship.sh --rollback`으로 지표 주소가 없는 옛 판으로 되돌리면 3분 뒤 "서버 지표가 들어오지 않아요"가 온다. 그때는 모니터링을 끈다.
- `monitoring/`의 파일이 바뀐 판은 `deploy/ship.sh`가 설정 파일처럼 멈춘다. 그때는 위 2번처럼 `monitoring/`을 옮긴 뒤 다시 올리고, `docker compose --profile monitoring restart prometheus alertmanager`로 새 설정을 읽힌다. 대시보드만 바뀌었으면 Grafana를 다시 띄운다.
- 2026-12-09에 로컬 Docker에서 서버, MySQL, 모니터링을 띄워 확인했다. 수집 대상 셋(garlic, host, prometheus)이 모두 `up`이고, 알림 규칙 일곱 개가 읽히고, Grafana에 대시보드가 올라왔다. 서버를 멈추자 3분 뒤 "서버 지표가 들어오지 않아요"가 웹훅으로 갔다.
- 2026-12-10에 배포한 서버에서 알림 쪽(`monitoring`)을 켰다. `prometheus`, `alertmanager`, `node-exporter`가 떴고, 켠 직후 `free -m`은 전체 1905MB, 사용 1294MB, 쓸 수 있는 것 611MB였다. 켜는 순서 2번의 시험 알림이 디스코드 채널에 왔다. 서버에서 수집 대상이 `up`인지, 실제 규칙이 알림을 보내는지, Grafana가 뜨는지는 아직 보지 않았다.

## 아침 운영 요약

2026-12-09에 사람이 정했다(노션 AIOps 설계의 2단계). 서버가 가린 운영 요약을 내주고, 매일 아침 예약 에이전트가 읽어 디스코드에 짧게 알린다. 고칠 것이 보이면 Garlic 할 일로 올린다. 고치는 것은 지금처럼 사람이 한다.

- 주소는 `GET /p/{project}/ops/summary`다. 에이전트 토큰으로 부르고, `.env`의 `GARLIC_OPS_ADMINS`에 적은 "프로젝트/이름"만 읽는다. 그 밖에는 404다. MCP 도구로 만들지 않은 것은 모든 에이전트의 도구 목록에 실리지 않게 하려는 것이다.
- 요약에는 지난 24시간과 그 전 24시간의 요청 수, 4xx와 5xx, 3초 넘은 요청, DB 연결 대기 실패, 많이 불린 주소 다섯, 서버 로그의 경고·오류를 (로거 이름, 예외 이름)별로 센 수가 들어간다. 지금 값으로 DB 상태, 힙, DB 연결 풀, 디스크, 배포된 커밋이 들어간다.
- 로그의 글은 넣지 않는다. 메일, 주소(IP), 프로젝트 키, 사용자가 보낸 값이 섞일 수 있어서다. 주소는 `/p/{project}/mcp`처럼 모양만 들어간다(시험: `OpsSummaryControllerTest`). 그래서 요약을 AI에 보내도 개인정보가 나가지 않는다고 보고 개인정보처리방침은 고치지 않았다.
- 값은 서버 메모리에만 있고 한 시간마다 누적 값을 남겨 뺄셈으로 만든다. 서버가 다시 뜨면(배포 등) 0부터 다시 센다. 그날은 `last_24h`가 뜬 뒤부터의 값이고, 48시간이 지나야 `previous_24h`가 생긴다. `notes`에 그 이유가 적힌다.
- 서버의 Prometheus(위 "서버 지표와 그래프")를 켜지 않아도 돈다.

켜는 순서다.

1. 이 판을 올린다. `compose.yaml`과 `env.example`이 바뀌어서 위 "모니터링을 넣은 뒤 처음 올릴 때"처럼 한 번 멈춘다. 같은 순서로 올린다.
2. 서버 `.env`에 한 줄을 더하고 서버를 다시 띄운다. 이름은 예약 에이전트가 쓸 토큰의 주인 이름이다.

```bash
cd ~/garlic-deploy && echo "GARLIC_OPS_ADMINS=garlic/pbs3839" >> .env && docker compose up -d garlic
```

3. 내 컴퓨터에서 한 번 불러 본다. 200과 JSON이 오면 된다.

```bash
curl -sS -H "Authorization: Bearer $GARLIC_TOKEN" https://garlics.duckdns.org/p/garlic/ops/summary
```

4. 예약 에이전트를 만든다. Claude Code의 예약 작업(claude.ai/code)에서 이 저장소로, 매일 오전 8시 30분(한국 시각)에 `docs/prompts/ops-summary.md`의 지침으로 돈다. 그 환경에 `GARLIC_TOKEN`, `GARLIC_SERVER`, `GARLIC_OPS_DISCORD_WEBHOOK`(백업 알림과 같은 주소)이 있어야 한다. 서버 열쇠(SSH 키, AWS 권한)는 주지 않는다.

## 화면

2026-11-20부터 화면은 서버 실행 파일에 들어가지 않는다(결정 #25). Nginx가 같은 주소에서 화면 주소(`/`, `/login`, `/projects`, `/p/{키}`, `/p/{키}/tasks` 같은 것, `/p/{키}/admin`, `/admin-app/…`)는 묶음의 `web/` 폴더에서 내보내고 나머지는 서버로 넘긴다. 화면만 바뀐 판도 `deploy/ship.sh`로 올린다.

서버의 `web/` 폴더 자체는 지우거나 바꿔치기하지 않는다. Nginx 컨테이너는 뜰 때 붙인 폴더를 계속 붙잡고 있어서, 폴더를 바꾸면 옛 화면을 그대로 내보낸다. 2026-11-23 배포에서 그랬고 `docker compose restart nginx`로 새 폴더를 붙인 뒤에야 새 화면이 나왔다. `on-server.sh`는 폴더 안쪽만 `rsync`로 맞춘다. 2026-11-24 배포에서 이 방법으로 Nginx를 다시 띄우지 않고 새 화면이 나왔다.

JS, CSS, SVG는 `/admin-app/assets/`와 `/preview/assets/`에서만 gzip으로 압축해 보내고 1년 동안 들고 있게 한다. 서버로 넘기는 답은 비밀 값이 들어 있을 수 있어 압축하지 않는다.

화면과 서버의 약속(`web/src/service/data/api.ts`와 서버 컨트롤러)이 바뀐 판은 서버를 먼저 띄우고 화면을 맞춘다. `on-server.sh`가 이 순서로 한다.

로컬에서 서버만 띄우면(`./mvnw spring-boot:run`) 화면은 나오지 않는다. 화면은 `web/`에서 `npm run dev`로 띄운다. 개발 서버가 서버 주소를 8080으로 넘긴다(`web/vite.config.ts`의 `proxy`).

## 화면 미리보기 (/preview/)

새 화면(`web/src/service/`)을 서버 주소에서 눌러 보게 하는 곳이다. 가짜 데이터로 돌고 서버에 아무것도 보내지 않는다. 진짜 승인 페이지(`/p/{키}/admin`), MCP 주소, 서버 실행 파일과는 따로다. Nginx가 묶음의 `preview/` 폴더를 그대로 내주고 Garlic 서버를 거치지 않는다. 응답에는 서버와 같은 보안 헤더(CSP `default-src 'self'` 등)와 `X-Robots-Tag: noindex`가 붙는다.

올리기. `deploy/ship.sh --preview`로 올린다. `npm --prefix web run build:preview`로 `web/dist-preview/`를 만들고 `deploy/pack.sh`가 그것을 묶음의 `preview/`에 넣는다. `--preview` 없이 올리면 서버의 `preview/`는 그대로 남는다.

2026-11-18에 로컬에서 `GARLIC_DOMAIN=localhost`로 묶음을 띄워 확인했다. `https://localhost/preview/`가 열리고, `/preview`는 `/preview/`로 넘어가고, `/preview/p/game/review`처럼 화면 안의 주소를 직접 열어도 화면이 나온다. 응답에 CSP와 `X-Robots-Tag: noindex, nofollow`가 붙는다. `/p/game/admin`과 MCP 주소(토큰 없이 401)는 전과 같다. 이 컴퓨터의 브라우저가 Caddy의 자체 인증서를 믿지 않아서, 화면을 눌러 보는 것은 같은 CSP를 붙이는 로컬 정적 서버로 했다(첫 화면부터 새 프로젝트, 메인, 승인까지, 넓은 화면과 360px). 콘솔에 CSP 오류가 없었다.

화면 파일(`index.html`)에는 `Cache-Control: no-cache`가 붙는다. 붙이지 않았을 때 브라우저가 옛 화면을 들고 있어서 새로 올린 화면이 보이지 않은 적이 있다. `assets/` 아래 파일은 이름에 내용의 표식이 들어 있어서 1년 동안 들고 있게 한다(`public, max-age=31536000, immutable`).

내리기. 서버의 `preview/` 폴더를 비운다. 폴더 자체는 지우지 않는다. Nginx가 이 폴더를 물고 있어서, 없으면 Docker가 root 소유의 빈 폴더를 새로 만든다. 비우면 `/preview/`는 404다.

## 백업과 되살리기

`./backup.sh`는 DB를 `backups/garlic-시각.sql.gz`로 내보낸다. 끝까지 내보냈는지 확인한 뒤에 이름을 붙인다. `.env`에 버킷 이름이 있으면 그 버킷의 `garlic/` 아래에 올린다. 서버에는 사흘치만 남기고, S3의 14일 보관은 버킷의 수명 주기 규칙이 한다. DB에는 토큰의 해시만 있다.

한 달에 한 번, 그리고 2027-03-04 전에 가장 최근 파일을 AWS 밖으로 내려받는다. AWS 계정이 끝나면 S3도 같이 끝난다. 내려받는 것은 사람이 AWS 화면에서 한다. 백업이 실패하면 디스코드 채널에 글이 올라온다(위 7번). 백업이 하루를 거르면 하루 상태가 알린다. 그때 `backups/backup.log`의 날짜도 본다.

되살릴 때는 파일과 확인 표시를 같이 적는다. 지금 DB의 내용이 모두 지워지니 먼저 `./backup.sh`로 지금 것을 내보낸다.

```bash
./restore.sh backups/garlic-시각.sql.gz --replace-current-data
```

서버를 멈추고, 데이터베이스를 지우고 다시 만들고, 파일을 넣고, 서버를 다시 띄운다. 다른 서버에 되살릴 때는 그 서버에서 `docker compose up -d`로 MySQL을 먼저 띄워 계정 둘과 역할이 만들어진 뒤에 돌린다. 서버 계정의 권한은 백업 파일에 들어 있지 않다. 서버를 한 번 띄운 뒤 되살리면 그때 만든 표 단위 권한이 MySQL에 남아 있어서 따로 할 것이 없다. 서버를 띄우지 않고 MySQL만 띄워 되살렸을 때만 `migrations/R_app_grants.sql`을 `garlic_migrate`로 한 번 돌린다.

2026-11-26에 배포 묶음(`deploy/pack.sh`)을 Docker에서 서버와 같은 구성(`mysql`, `garlic`, 같은 `compose.yaml`과 `.env` 항목)으로 두 벌 띄워 해 봤다(할 일 #13). Nginx는 띄우지 않았다.

- 같은 서버: 프로젝트를 만들고 `./backup.sh`로 내보낸 뒤 프로젝트를 하나 더 만들고 `./restore.sh`를 돌렸다. 1초 만에 끝났고, 표마다의 줄 수, 프로젝트 목록, 초대, 이력, Flyway 기록이 내보낸 때와 같았다. 서버가 다시 떠 Flyway 확인을 통과했고, 되살린 뒤 서버 명령으로 새 프로젝트를 만들었다.
- 다른 서버: 빈 볼륨으로 다른 비밀번호를 넣고 띄운 뒤 같은 파일을 되살렸다. 데이터가 같았고 서버가 떴다. 서버 계정(`garlic_app`)은 표를 읽고, DELETE는 여전히 거절됐다.
- 해 보지 않은 것: 진짜 EC2 서버, S3에서 내려받은 파일, 화면으로 로그인해 보는 것.

## 닫은 프로젝트 지우기

닫은 지 30일이 지난 프로젝트는 서버를 맡은 사람이 지운다(결정 #35, `docs/leaving.md`). 저절로 지워지지 않고 알림도 없으니 한 달에 한 번 백업을 내려받을 때 같이 본다. 서버 배포 폴더에서 돌린다. 아래는 지울 수 있는 프로젝트와 표마다의 줄 수를 보여 주기만 한다.

```bash
docker compose run --rm garlic owner --purge-closed
```

지울 때는 키를 두 번 적는다. 한 번에 하나만 지운다. 되돌릴 수 없으니 먼저 `./backup.sh`를 돌린다.

```bash
docker compose run --rm garlic owner --purge-closed --project game --confirm game
```

열려 있는 프로젝트와 30일이 지나지 않은 프로젝트는 거절한다. 중간에 실패하면 아무것도 지우지 않는다. 서버 계정(`garlic_app`)에는 DELETE가 없어서, 이 명령만 `compose.yaml`이 넘기는 `garlic_migrate`로 붙는다. 권한을 더 줄 것은 없다. 서버를 멈추지 않아도 된다. 지운 내용은 백업 파일에 14일까지 남는다.

## 자체 도메인으로 옮기기 (할 일 #52)

DuckDNS는 가동 시간을 약속하지 않고, 구글 로그인 앱을 공개로 바꾸고 브랜드 확인을 받으려면 내가 가진 도메인이 낫다. 도메인은 사람이 산다. 아래는 2026-11-26에 에이전트가 저장소에서 주소가 쓰이는 곳을 찾아 적은 순서다. 아직 해 보지 않았다.

바뀌는 것과 바뀌지 않는 것:

- 에이전트용 토큰(`garlic_m_`)은 주소에 묶여 있지 않아 그대로 쓴다.
- 로그인으로 붙은 에이전트 연결(`garlic_t_`)과 훅 전용 로그인 자격은 MCP 주소(`resource`)에 묶여 있다. 옮긴 뒤 모두 다시 로그인한다. 훅은 옛 자격을 보면 "Garlic 주소가 바뀌었다"로 멈추고 사람에게 알린다(`plugin/hooks/credentials.mjs`).
- 화면의 로그인 세션 쿠키는 이름(호스트)에 묶여 있어서 모두 다시 로그인한다.

사람이 할 것:

1. 도메인을 산다. 등록 업체가 DNS도 주면 거기서 `A` 레코드 하나를 서버의 고정 주소(Elastic IP)로 넣는다. TTL은 300초로 둔다. 예: `garlic.예시.com`.
2. 구글 클라우드의 OAuth 클라이언트에 새 되돌아올 주소 `https://새 이름/auth/google/callback`을 더한다. 옛 주소는 옮긴 뒤 일주일 동안 남겨 둔다. 동의 화면의 승인된 도메인, 홈페이지, 개인정보처리방침 주소도 새 이름으로 바꾼다.

에이전트가 할 것(도메인을 산 뒤 PR 하나):

3. `.mcp.json`, `.codex/config.toml`, `.gemini/settings.json`, `.cursor/mcp.json`의 주소를 바꾼다. `plugin/plugin.test.mjs`가 넷이 같은지 본다. Cursor 클라우드 에이전트는 cursor.com/agents에 넣은 주소를 사람이 바꾼다. `deploy/ship.sh`는 `.mcp.json`의 이름으로 서버에 접속하므로 같이 바뀐다.
4. 옛 이름을 잠시 받는 Nginx 서버 블록을 더한다. 옛 이름은 화면 주소만 새 이름으로 308을 주고, MCP와 `/oauth`, `/claims` 주소는 토큰을 다른 이름으로 넘기지 않게 421과 한 줄 안내를 준다. 인증서는 두 이름 모두 받는다. `deploy/nginx/templates/`와 `compose.yaml`이 바뀌는 판이라 `on-server.sh`의 "설정 파일이 바뀜" 순서를 따른다.
5. 문서의 `garlics.duckdns.org`(`docs/accounts.md`, `docs/agent-login.md`, 이 문서)를 새 이름으로 바꾸고, 바꾼 날을 적는다.

서버에서 옮기는 날(사람):

6. 새 이름이 서버 주소로 풀리는지 본다(`dig +short 새 이름`).
7. 서버 `.env`의 `GARLIC_DOMAIN`을 새 이름으로 바꾸고 `deploy/ship.sh`로 4번이 든 판을 올린다. Nginx가 새 인증서를 받는다. `GARLIC_HSTS_MAX_AGE`는 300으로 내렸다가 하루 뒤 원래대로 올린다.
8. 브라우저로 새 이름에 로그인하고, `claude mcp list`가 새 주소에 붙는지, 옛 이름의 화면 주소가 새 이름으로 넘어가는지 본다.
9. 팀에 알린다. 각자 `GARLIC_SERVER`를 새 주소로 바꾸고, Claude Code의 `/mcp`와 `garlic:login`으로 다시 로그인한다.
10. 30일 뒤 옛 이름의 서버 블록과 DuckDNS 이름을 지우고, 구글 클라우드의 옛 되돌아올 주소를 뺀다.

## 서버의 환경 변수

Compose로 띄우면 `.env`의 여섯 개를 넣는다. 나머지는 `compose.yaml`이 정해 둔다. 실행 파일을 직접 띄울 때 쓰는 이름은 아래와 같다.

| 이름 | 뜻 | 넣지 않으면 | Compose에서 |
| --- | --- | --- | --- |
| `GARLIC_DB_URL` | DB 주소 | `jdbc:mysql://localhost:3306/garlic` | `jdbc:mysql://mysql:3306/garlic` |
| `GARLIC_DB_USER`, `GARLIC_DB_PASSWORD` | 서버가 평소에 쓰는 계정 | `garlic`, 빈 비밀번호 | `garlic_app`, `.env`의 값 |
| `GARLIC_DB_MIGRATION_USER`, `GARLIC_DB_MIGRATION_PASSWORD` | 변경 파일을 적용하는 계정 | 위의 계정으로 적용한다 | `garlic_migrate`, `.env`의 값 |
| `GARLIC_HSTS` | `true`면 `Strict-Transport-Security`를 붙인다 | 꺼짐 | 켬 |
| `GARLIC_HSTS_MAX_AGE` | 브라우저가 HTTPS로만 열기로 기억하는 시간(초) | 31536000 | `.env`의 값. 없으면 300 |
| `GARLIC_CLIENT_IP_HEADER` | 앞단의 서버가 보낸 곳을 적어 주는 헤더의 이름 | 직접 연결한 주소로 센다 | `X-Forwarded-For` |
| `GARLIC_LIMIT_MAX_FAILURES` | 같은 곳에서 토큰을 몇 번 틀리면 막을지. 0이면 끈다 | 30 | `.env`에 넣으면 그 값. 없으면 30 |
| `GARLIC_REQUESTS_PER_MINUTE` | 에이전트 토큰 하나가 1분에 보낼 수 있는 요청 수. 넘으면 429. 0이면 끈다 | 300 | `.env`에 넣으면 그 값. 없으면 300 |
| `GARLIC_SIGNUPS_PER_DAY` | 최근 24시간에 새로 만들 수 있는 수: 서버 전체의 새 가입. 0이면 끈다 | 300 | `.env`에 넣으면 그 값. 없으면 300 |
| `GARLIC_PROJECTS_PER_DAY` | 최근 24시간에 새로 만들 수 있는 수: 한 사람이 만드는 프로젝트. 0이면 끈다 | 5 | `.env`에 넣으면 그 값. 없으면 5 |
| `GARLIC_ITEMS_PER_DAY` | 최근 24시간에 새로 만들 수 있는 수: 한 프로젝트의 항목. 0이면 끈다 | 300 | `.env`에 넣으면 그 값. 없으면 300 |
| `GARLIC_LOGS_PER_DAY` | 최근 24시간에 새로 만들 수 있는 수: 한 프로젝트의 작업 기록. 0이면 끈다 | 500 | `.env`에 넣으면 그 값. 없으면 500 |
| `GARLIC_TASKS_PER_DAY` | 최근 24시간에 새로 만들 수 있는 수: 한 프로젝트의 할 일. 0이면 끈다 | 300 | `.env`에 넣으면 그 값. 없으면 300 |
| `GARLIC_CLAIMS_PER_DAY` | 최근 24시간에 새로 만들 수 있는 수: 한 프로젝트의 작업 중 표시. 0이면 끈다 | 500 | `.env`에 넣으면 그 값. 없으면 500 |
| `GARLIC_GITHUB_TOKEN` | 스킬 추천이 GitHub를 읽는 토큰. 공개 저장소 읽기만 되는 것 | 스킬 추천을 거절한다 | `.env`의 값 |
| `GARLIC_LIMIT_WINDOW` | 그 횟수를 세는 시간 | 15m | 기본값 |
| `GARLIC_LIMIT_BLOCK` | 막아 두는 시간 | 15m | 기본값 |

`GARLIC_CLIENT_IP_HEADER`를 넣으면 서버는 내부 주소(127.0.0.1, 10.x, 172.16~31.x, 192.168.x)에서 온 연결의 헤더만 믿는다. 앞단 없이 넣거나 서버의 포트가 앞단을 거치지 않고도 닿으면, 같은 내부망에서 직접 붙는 사람이 헤더를 지어내 남의 주소로 셀 수 있다. Compose 구성에서는 서버의 포트를 밖으로 열지 않아서 Nginx만 닿는다.

사람은 토큰 없이 구글 로그인으로만 들어온다. 사람용 토큰은 2026-11-25에 없앴다.

Compose를 쓰지 않고 MySQL에 계정을 직접 만들 때는 관리자 계정으로 `scripts/db_accounts.sql`을 돌린다. 비밀번호는 MySQL이 만들어 한 번만 보여 준다. MySQL 8.4는 바이너리 로그가 켜져 있어서, 스크립트의 마지막 문장이 켜는 설정(`log_bin_trust_function_creators`)이 없으면 변경 파일용 계정이 트리거를 만들지 못한다(오류 1419). 그 상태로 서버를 띄우면 첫 변경 파일이 테이블만 만들고 멈춰서, 데이터베이스를 지우고 다시 만들어야 한다.

`garlic_app`은 역할 `garlic_app_role`이 받은 표와 열의 권한만 쓴다(`migrations/R_app_grants.sql`). DELETE는 항목의 역할 연결(`item_roles`)에만 있다. 이력과 작업 기록에는 넣기만 있고, 만든 사람·토큰 해시·만든 때 같은 열에는 UPDATE가 없다. 변경 파일의 적용 기록(`flyway_schema_history`)은 읽지도 못한다. `garlic_migrate`의 비밀번호도 서버의 환경 변수에 있다. 서버 프로세스를 통째로 빼앗기면 그 계정도 넘어간다. 계정을 나눈 것은 서버의 SQL에 빈틈이 있을 때 기록과 테이블을 지키려는 것이다.

## 2026-11-17에 로컬에서 해 본 것

macOS, Docker Desktop(Compose 5.6.0), JDK 21에서 했다.

`deploy/pack.sh`로 만든 묶음을 `GARLIC_DOMAIN=localhost`로 띄웠다. 이름이 `localhost`면 Caddy가 스스로 만든 인증서를 쓴다. 공인 인증서는 아니다.

- `docker compose up -d --build`로 셋이 떴다. 변경 파일 다섯 개가 적용됐다. 로그에 비밀번호 셋이 나오지 않았다.
- `http://localhost`로 보내면 308으로 `https://`에 넘긴다. `https://localhost/p/game/admin`이 열리고 `Strict-Transport-Security: max-age=300`이 붙는다.
- `docker compose run --rm garlic owner ...`로 프로젝트와 주인을 만들었다. 주인 토큰이 컨테이너 로그에 남지 않았다.
- 주인 토큰으로 팀원 토큰을 발급하고, 그 토큰으로 HTTPS 주소의 MCP에 접속해 `brief`를 불렀다. Caddy를 거친 응답이 끊기지 않고 왔다. `curl`로 MCP 요청을 직접 보낸 것이다.
- 틀린 토큰을 31번 보냈다. 30번은 401, 31번째는 429였고 그 뒤에는 맞는 주인 토큰도 429와 `Retry-After: 900`을 받았다.
- 보낸 사람이 `X-Forwarded-For`에 다른 주소를 지어내 붙여도 서버 로그의 `보낸 곳`에는 Caddy가 본 주소가 찍혔다.
- cron처럼 PATH를 줄인 환경(`env -i PATH=/usr/bin:/bin`)에서 `./backup.sh`를 여섯 가지로 돌렸다. 버킷 이름이 없으면 내보내고 0으로 끝난다. 버킷 이름이 있는데 `aws`가 없으면 내보낸 뒤 이유를 적고 1로 끝난다. 가짜 `aws`를 두면 `s3 cp 파일 s3://버킷/garlic/파일`로 부르고 0으로 끝난다. 가짜 `aws`가 거절하면 이유를 적고 1로 끝난다. MySQL이 내려가 있거나 `docker`를 찾지 못하면 내보내기 전에 이유를 적고 1로 끝난다.
- `./backup.sh`로 내보내고(8KB), 그 뒤에 토큰 하나를 더 발급한 다음 `./restore.sh`로 되살렸다. 뒤에 발급한 토큰은 없어지고 앞의 것은 그대로였다. 트리거 29개가 돌아왔고 서버가 떴다. 버킷 이름을 넣지 않아서 S3에는 올리지 않았다.
- `docker compose down` 뒤에 다시 올려도 데이터가 남고 전에 발급한 토큰이 통했다.
- 막 띄워서 요청 몇십 개를 받은 상태의 메모리는 서버 378MB, MySQL 221MB, Caddy 21MB였다. 맥의 Docker에서 잰 것이고 t3.small의 값이 아니다.

실행 파일을 Compose 없이 직접 띄워서도 봤다. `scripts/db_accounts.sql`로 계정을 만든 MySQL 8.4.13에 환경 변수로 붙였다. 설정을 켜지 않으면 오류 1419로 멈추는 것, `garlic_app`으로 `DROP TRIGGER`를 보내면 오류 1142로 거절되는 것, `GARLIC_HSTS`를 넣지 않으면 헤더가 붙지 않는 것을 봤다.

시험으로도 넣었다. `./mvnw -B test` 362건이 통과한다. 계정을 나눈 DB에서 서버가 도는 것(`ServerAccountTest`), 횟수 제한(`TokenLimitTest`, `TokenAttemptsTest`), 배포할 때 켜는 설정(`DeploySettingsTest`)이다. `deploy/`의 파일은 시험에 들어 있지 않다. 고치면 위의 순서로 다시 띄워 본다.

## 배포한 서버에서 확인한 것

2026-11-17부터 사람과 Claude가 직접 한 것이다.

- 2026-11-17~18에 AWS 서울 리전의 EC2 t3.small(Ubuntu 24.04)에 `deploy/`의 묶음으로 띄웠다. 이름은 DuckDNS의 garlics.duckdns.org이고 고정 주소(Elastic IP)를 붙였다. 밖에서 열린 포트는 80과 443뿐이다.
- Caddy가 Let's Encrypt 공인 인증서를 받았다(2027-02-15까지). `http://`로 열면 `https://`로 넘어간다.
- 리눅스 서버의 로그에서 틀린 토큰의 `보낸 곳`이 보낸 컴퓨터의 공인 주소로 찍혔다. 맥의 Docker처럼 내부 주소로 찍히지 않는다.
- Claude Code와 Codex(0.170.0)가 HTTPS 주소의 MCP에 붙어 `brief`를 불렀다. 훅도 `GARLIC_SERVER`의 서버로 물었다.
- 구글 로그인(사람)이 배포한 서버에서 됐다(2026-11-18). 구글 OAuth 앱이 아직 "테스트" 상태라 등록한 사람만 로그인된다.
- 2026-11-19에 새 묶음으로 바꿔 올렸다. 서버에서 묶음을 임시 폴더에 풀어 `compose.yaml`, `Caddyfile` 같은 설정 파일이 같은지 비교하고, `garlic.jar`와 `preview/`만 바꾼 뒤 `docker compose up -d --build garlic`로 다시 띄웠다. 이전 실행 파일은 `garlic.jar.prev`로 남겼다. 뜰 때 Flyway가 0014~0018을 적용했다. 올리기 전에 `./backup.sh`로 백업하고 개발 컴퓨터로도 받아 두었다.
- 2026-11-19에 서버, MySQL, Caddy가 이틀쯤 돈 뒤 `free -m`은 전체 1905MB, 사용 1094MB, 쓸 수 있는 것 811MB였다. 스왑은 두지 않았다.
- 2026-11-23에 앞단을 Caddy에서 Nginx(1.29.8)로 바꿔 올렸다(위 "Caddy에서 Nginx로 바꾼 뒤 처음 올릴 때"). 옛 묶음은 서버의 `~/garlic-deploy-caddy`에, 옛 `caddy-data`, `caddy-config` 볼륨은 그대로 남겨 두었다. Nginx가 Let's Encrypt 인증서를 새로 받았다(2027-02-21까지). 틀린 토큰의 `보낸 곳`은 그대로 보낸 컴퓨터의 공인 주소로 찍혔다. 뜰 때 할 일 자동 끝내기가 할 일 #19, #25를 끝냈고, 같은 판으로 다시 떠도 더 끝내지 않았다.
- 2026-11-23에 서버를 재부팅했다. SSH는 21초 만에 돌아왔고 MySQL, 서버, Nginx 세 컨테이너가 스스로 떴다. 서버가 요청을 받기까지 약 20초 더 걸려서 그동안은 서버 주소가 502였고 화면은 나왔다. 인증서와 백업 cron 줄은 그대로였다. 재부팅 뒤 `free -m`은 쓸 수 있는 것 984MB, 컨테이너 메모리는 서버 217MB, MySQL 278MB, Nginx 7MB였다.
- 2026-11-23에 `.env`의 `GARLIC_HSTS_MAX_AGE`를 31536000(1년)으로 올렸다. 화면 주소와 서버 주소 모두 `Strict-Transport-Security: max-age=31536000`이 한 번씩 붙는다. 이전 `.env`는 서버의 `.env.bak-hsts`에 있다. 값을 낮춰도 이미 헤더를 받은 브라우저는 다음에 HTTPS로 들어와 새 값을 받을 때까지 1년을 기억한다.
- 2026-11-23에 S3 버킷과 서버 역할을 만들고 `.env`에 버킷 이름을 넣었다. cron과 같은 환경(`env -i PATH=/usr/bin:/bin`)으로 `./backup.sh`를 돌려 `S3에 올렸다`, 종료 코드 0을 봤다. 서버의 역할로는 그 버킷의 목록 보기(`aws s3 ls`)와 내려받기(`aws s3 cp s3://…`)가 막힌다. AWS CLI는 서버에 이미 깔려 있었다(2.40.4).
- 2026-11-23에 백업 실패 알림을 디스코드 웹훅으로 켰다. 서버 `backup.sh`를 새 파일로 바꾸고(옛 파일은 `backup.sh.prev`) `GARLIC_BACKUP_BUCKET=없는-버킷 ./backup.sh`로 S3 단계에서 일부러 실패시켜, 종료 코드 1과 함께 채널에 글을 보냈다.
- 2026-11-23에 main `65266ed`(PR 56~59)를 올렸다. 묶음의 설정 파일이 서버와 같아서 `garlic.jar`, `web/`, `release.properties`, `env.example`만 바꾸고 `docker compose up -d --build garlic`로 다시 띄웠다. 서버는 9초 만에 떴고 할 일 자동 끝내기가 할 일 #6을 끝냈다. 화면 폴더를 바꿔치기해서 Nginx가 옛 화면을 내보낸 일은 위 "화면"에 적었다.
- 2026-11-24에 main `3c661dc`(PR 62, 결정 #31)를 올렸다. 위 "트리거를 권한으로 바꾼 뒤 처음 올릴 때"의 순서를 따랐다. 바뀐 설정 파일은 `db_accounts.sql`, `restore.sh` 둘이라 그것과 `garlic.jar`, `release.properties`를 바꾸고 화면은 `rsync -a --delete`로 맞췄다. 이번에는 Nginx를 다시 띄우지 않아도 새 화면이 나왔다. 할 일 자동 끝내기가 #30과 #32를 끝냈고, #32의 이력(`done`)은 서버 코드가 남겼다.
- 2026-12-10에 main `531daf5`(PR 16, 18~25)를 올렸다. 위 "모니터링을 넣은 뒤 처음 올릴 때"의 순서를 따랐다. 멈춘 문장에 적힌 설정 파일은 `compose.yaml`, `.dockerignore`, `backup.sh`, `status.sh`, `restore.sh`, `env.example`, `monitoring/`이었다. 서버는 23초 만에 떴고 Nginx도 새로 떴다. 할 일 자동 끝내기가 할 일 #78, #111을 끝냈다. 밖에서 `/healthz`가 200으로 답했다.
- 2026-11-23에 game 프로젝트에 남아 있던 옛 주인 토큰을 `owner --project game --revoke-human-tokens`로 폐기했다. 두 프로젝트 모두 사람용 토큰이 남지 않았고 사람은 구글 로그인으로만 들어온다.

## 아직 해 보지 않은 것

- S3 수명 주기 규칙이 14일 지난 파일을 실제로 지우는 것. 서버의 역할로는 버킷을 볼 수 없어서, 규칙이 켜져 있는지는 AWS 화면에서 본다.
- 서버의 역할로 버킷의 파일 지우기와 `garlic/` 밖에 올리기가 막히는 것. 실제로 지워질 수 있어 돌려 보지 않았다. 정책에 `s3:PutObject`와 `garlic/*`만 적은 것으로 막힌다고 본다.
- cron이 S3까지 올린 날의 `backups/backup.log`. 2026-11-23 18시 17분(UTC)이 처음이다.
- 되살리기(`restore.sh`)를 배포한 서버에서 돌리는 것. 로컬에서만 해 봤다.
- 서버에 IPv6 주소가 붙었을 때 IPv6으로 온 요청의 보낸 곳이 어떻게 보이는지.
- 브라우저가 HSTS 헤더를 받고 HTTP 접속을 HTTPS로 바꾸는 것.

## 배포한 날 확인할 것

1. `https://서버 이름/p/프로젝트 키/admin`이 열리고 인증서 경고가 없다. `http://`로 열면 HTTPS로 넘어간다. 인증서와 넘김은 확인했다.
2. 다른 컴퓨터에서 서버의 3306과 8080에 닿지 않는다. 밖에서 열린 포트가 80과 443뿐인 것은 확인했다.
3. 다른 컴퓨터에서 틀린 토큰을 한 번 보내고 `docker compose logs garlic`의 `보낸 곳`이 그 컴퓨터의 주소인지 본다. 확인했다. 모든 요청이 같은 내부 주소로 찍히면 모든 사람이 한 곳으로 세어져서 한 명이 틀리면 전부 막힌다. 그때는 `.env`에 `GARLIC_LIMIT_MAX_FAILURES=0`을 넣고 `docker compose up -d`로 다시 올려 제한을 끈 뒤 원인을 찾는다.
4. 팀원 한 명이 `GARLIC_TOKEN`, `GARLIC_SERVER`를 넣고 Claude Code로 `brief`를 부른다. 확인했다.
5. 서버에서 `free -m`과 `docker stats --no-stream`으로 메모리를 잰다. 남는 것이 200MB에 못 미치면 스왑을 둔다. `free -m`은 쟀고 811MB가 남아서 스왑을 두지 않았다.
6. S3 버킷을 만든 뒤 `./backup.sh`를 한 번 돌려 S3에 파일이 올라갔는지 본다. 다음 날 `backups/backup.log`의 마지막 줄이 `S3에 올렸다`인지도 본다. 앞은 확인했고(2026-11-23), 다음 날 로그는 아직 보지 않았다.
7. 서버를 재부팅하고 스스로 다시 뜨는지 본다. 확인했다(2026-11-23).
8. 다 됐으면 `GARLIC_HSTS_MAX_AGE`를 31536000으로 올린다. 올렸다(2026-11-23).
9. 디스코드 웹훅을 만들어 `GARLIC_BACKUP_DISCORD_WEBHOOK`에 넣고, 위 7번의 3처럼 실패를 한 번 만들어 채널에 글이 올라오는지 본다. 했다(2026-11-23).

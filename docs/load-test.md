# 부하 시험(k6)

여러 AI 에이전트가 한 서버에 동시에 붙을 때 Garlic이 버티는지, 어디서부터 느려지는지, 한도가 걸리는지를 k6로 잰다. 외부 팀을 받기 전에 서버를 맡은 사람이 읽는다. 스크립트는 `deploy/k6/`에 있다. 2026-12-09에 클라우드 개발 환경에서 로컬로 띄운 서버를 상대로 한 번 돌렸고, 결과는 아래 "2026-12-09 결과"에 있다.

배포한 서버(garlics.duckdns.org)에는 돌리지 않았다. 서버가 한 대라 멈추면 모든 팀이 같이 멈추고, 시험이 남긴 작업 기록과 작업 중 표시가 실제 DB에 쌓인다. 돌리려면 사람이 먼저 허락하고, 아래 "배포한 서버에 돌릴 때"를 따른다.

## 시나리오

`deploy/k6/agents.js`의 한 번 반복이 에이전트 세션 하나다. 가상 사용자(VU) 하나가 에이전트 하나이고, 세션을 마치면 바로 다음 세션을 연다.

1. MCP `initialize`로 세션을 연다.
2. `brief`를 부른다.
3. 세션 시작 훅처럼 `POST /p/{키}/claims/news`를 부른다.
4. `claim_area`로 영역 하나를 건다. 경로와 브랜치는 반복마다 달라서 에이전트끼리 겹치지 않는다.
5. 파일 여섯 개를 고친다. 파일마다 파일 수정 전 훅처럼 `POST /p/{키}/claims/check`를 부르고, 두 번에 한 번 `search_items`를 부른다.
6. `log_work`에 브랜치를 적어 표시를 푼다.
7. MCP 세션을 닫는다(`DELETE`).

호출 사이에는 에이전트가 생각하는 시간으로 평균 2초(1~3초)를 쉰다. 세션 하나는 15~20초이고 요청 16개를 보낸다. 실제 에이전트는 세션 하나에 몇 분에서 몇십 분을 쓰므로, 이 시나리오의 VU 하나는 실제 에이전트 여러 명의 몫이다. 결과의 "동시 에이전트" 수는 실제보다 무겁게 잡은 값으로 읽는다.

할 일 도구(`create_task`, `take_task`)는 넣지 않았다. 팀원의 에이전트는 할 일을 만들지 못하고, 에이전트가 할 일을 읽는 길은 `brief`다.

| 프로필(`PROFILE`) | 동시 에이전트 | 걸리는 시간 | 보는 것 |
| --- | --- | --- | --- |
| `smoke` | 1, 한 바퀴 | 1초 | 스크립트와 서버가 맞는지 |
| `load` | 10 → 30 → 50 | 5분 | 작은 팀 몇 개가 같이 쓰는 정도에서 느려지지 않는지 |
| `stress` | 50 → 100 → 200 → 400 | 8분 | 몇 명부터 무너지는지 |
| `spike` | 5에서 10초 만에 150 | 2분 반 | 한꺼번에 세션을 열 때 |

k6는 아래 선을 넘으면 실패로 끝난다. 요청 실패 1% 미만, `brief` p95 1초 미만, `claims/check` p95 0.3초 미만, `claim_area`와 `log_work` p95 0.5초 미만, 하루 한도가 아닌 이유로 도구가 거절한 수 0. `claims/check`의 선이 가장 낮은 것은 파일을 고칠 때마다 부르기 때문이다. 훅은 3초를 기다리고 넘으면 확인하지 못했다고 경고만 하고 넘어간다(`plugin/hooks/claim-check.mjs`의 `TIMEOUT_MS`).

## 로컬에서 돌리기

k6가 있어야 한다(https://grafana.com/docs/k6/latest/set-up/install-k6/). 없으면 Docker 이미지 `grafana/k6`를 쓴다.

1. MySQL 8.4를 띄우고 `scripts/db_accounts.sql`처럼 계정 둘을 만든다. 운영과 같게 보려면 `deploy/compose.yaml`의 MySQL 옵션(`--innodb-buffer-pool-size=256M --performance-schema=OFF --disable-log-bin`)을 준다.
2. 서버를 가짜 로그인으로 띄운다. 운영처럼 메모리는 `-Xmx512m`로 준다.

   ```bash
   ./mvnw -B -DskipTests package
   GARLIC_DB_URL=jdbc:mysql://127.0.0.1:3306/garlic GARLIC_DB_USER=garlic_app GARLIC_DB_PASSWORD=<비밀번호> \
   GARLIC_DB_MIGRATION_USER=garlic_migrate GARLIC_DB_MIGRATION_PASSWORD=<비밀번호> \
   GARLIC_FAKE_LOGIN=true GARLIC_PUBLIC_URL=http://localhost:8080 GARLIC_SETTING_WATCH=false \
   java -Xmx512m -jar target/garlic-0.0.1-SNAPSHOT.jar
   ```

   하루 한도에 닿지 않고 속도만 보려면 `-Dgarlic.limits.claims-per-day=1000000 -Dgarlic.limits.logs-per-day=1000000`을 더한다. 시험용 토큰 하나를 VU 여러 개가 나눠 쓰므로 토큰마다 분당 요청 수 한도(기본 300)에도 닿는다. 속도만 볼 때는 `-Dgarlic.limits.requests-per-minute=0`도 더한다. 한도를 볼 때는 빼고 띄운다.
3. 시험용 프로젝트를 만든다. 주인 한 사람과 팀원 세 사람이 가짜 로그인으로 들어오고, 사람마다 에이전트용 토큰 다섯 개(서버의 한도)를 받는다. 항목 40개와 할 일 20개도 넣는다. 토큰은 `deploy/k6/.tokens.json`에 쓰고, 이 파일은 저장소에 올라가지 않는다.

   ```bash
   node deploy/k6/seed-local.mjs            # 기본 주소 http://localhost:8080
   ```

4. 돌린다.

   ```bash
   cd deploy/k6
   k6 run agents.js                                   # smoke
   k6 run -e PROFILE=load agents.js
   k6 run -e PROFILE=stress --out csv=results/stress.csv agents.js
   node stages.mjs results/stress.csv                 # 동시 에이전트 수 구간마다 p95 표
   ```

   `THINK`(쉬는 초, 기본 2), `EDITS`(세션마다 고치는 파일 수, 기본 6), `CLOSE=0`(세션을 닫지 않는 클라이언트)으로 시나리오를 바꾼다. 서버와 k6를 한 컴퓨터에서 돌리면 서로 CPU를 뺏는다. 2026-12-09에는 `taskset`으로 서버와 MySQL에 CPU 두 개(t3.small과 같은 수), k6에 다른 두 개를 주었다.

## 2026-12-09 결과

클라우드 개발 환경(CPU 4개, 메모리 15GB)에서 main(`f609216`)을 띄워 쟀다. 서버와 MySQL은 CPU 두 개를 나눠 쓰게 묶었고, 서버 `-Xmx512m`, MySQL 버퍼 256MB로 운영과 같게 두었다. 서버는 운영의 t3.small보다 빠른 CPU를 계속 다 쓸 수 있었다. t3.small은 CPU 크레딧이 떨어지면 기준 성능(vCPU마다 20%)으로 내려가므로, 운영에서 같은 부하를 오래 받으면 아래보다 일찍 느려진다. Nginx와 HTTPS는 거치지 않았다.

### 몇 명까지 버티나

`stress` 프로필을 `stages.mjs`로 나눈 값이다(두 번째 실행). 각 구간은 그 수로 1분 머문 동안의 값이다.

| 동시 에이전트 | 초당 요청 | brief p95 | claim_area p95 | claims_check p95 | search_items p95 | log_work p95 | 실패 |
| --- | --- | --- | --- | --- | --- | --- | --- |
| 50 | 49 | 74ms | 55ms | 14ms | 11ms | 22ms | 0 |
| 100 | 99 | 173ms | 92ms | 19ms | 16ms | 37ms | 0 |
| 200 | 182 | 809ms | 449ms | 176ms | 160ms | 252ms | 6 |
| 400 | 134 | 8859ms | 4711ms | 3731ms | 3333ms | 3999ms | 4 |

- 100명(초당 100요청)까지는 모든 호출이 0.2초 안이다.
- 200명(초당 약 180요청)에서 느려지기 시작한다. `brief` p95가 0.8초가 된다.
- 400명에서는 처리량이 오히려 줄고(초당 134요청) 모든 호출의 p95가 3~9초다. `claims/check`의 p95가 훅의 3초 기다림을 넘어서, 파일을 고칠 때 확인하지 못했다는 경고가 자주 나온다.
- 무너지는 곳은 CPU다. 200명부터 서버와 MySQL이 CPU 두 개를 다 썼다(5초마다 잰 값에서 서버 70~110%, MySQL 100~120%, 합쳐 200%). 서버의 일하는 스레드는 400명에서 Tomcat 한도인 200개에 닿았다. 서버 메모리(RSS)는 400명 뒤 680MB까지 올랐고, MySQL은 256MB 안팎이었다. 메모리가 2GB인 t3.small에서는 둘을 더해 1GB에 가깝다.
- 0.05초를 넘는 SQL은 없었다(MySQL 느린 쿼리 기록). 쿼리 하나가 느린 것이 아니라 수가 많다. 세션 하나가 SQL 문장을 481개 보낸다. `brief` 한 번이 127개, `claims/check` 한 번이 31개, `search_items` 한 번이 25개다. `claims/check`의 31개 가운데 실제 조회와 갱신은 5개이고, 나머지는 작은 트랜잭션마다 붙는 `SET SESSION TRANSACTION READ ONLY/READ WRITE`, `SET autocommit`, `COMMIT`이다. 요청 하나를 트랜잭션 여러 개로 나누어 처리하기 때문이다. JDBC 주소에 `useLocalSessionState=true`를 붙여 봤지만 문장 수는 그대로였다.
  - 고친 뒤(이 결과 다음): 토큰 확인은 토큰 찾기와 프로젝트 열림 확인을 트랜잭션 하나로 하고, 쓴 때(`last_used_at`)는 1분이 지났을 때만 적는다. `claims/check`, `brief`, `search_items`는 각각 트랜잭션 하나로 돈다. 읽기 전용을 DB에 알리지 않게 했다(`application.properties`의 `readOnlyPropagatesToServer=false`). 격리 수준(REPEATABLE READ)과 잠금은 그대로다. `RequestStatementsTest`가 MySQL 일반 기록으로 센 문장 수는 아래와 같다. 시험 DB는 항목이 거의 없어서 `brief`는 위의 127개와 바로 견줄 수 없다. 토큰 확인은 그 뒤 한 번 더 줄였다. 트랜잭션을 열지 않고 토큰과 프로젝트 열림을 SQL 문장 하나로 읽는다(`TokenRegistry`). 남은 것은 요청 본체의 트랜잭션에 붙는 `SET autocommit=0`, `COMMIT`, `SET autocommit=1`이다.

    | 요청 | 고치기 전 | 고친 뒤 | 토큰 확인을 문장 하나로 |
    | --- | --- | --- | --- |
    | `claims/check`(남의 표시 없음) | 28 | 10 | 6 |
    | `claims/check`(남의 표시 안) | 23 | 10 | 6 |
    | `claims/check`(내 표시 안) | 23 | 10 | 6 |
    | `claims/check`(내 표시를 늘림) | 27 | 12 | 8 |
    | `brief` | 132 | 29 | 26 |
    | `search_items` | 22 | 9 | 5 |

`load` 프로필(10 → 30 → 50명, 5분)은 모든 선을 넘지 않았다. 요청 8,144개 가운데 실패 0, `brief` p95 73ms, `claims/check` p95 17ms였다. `spike`(10초 만에 5 → 150명)도 `brief` p95 0.76초, `claims/check` p95 0.11초로 선 안이었고, 요청 11,360개 가운데 6개가 실패했다(아래 교착).

### 2026-12-16 다시 잰 결과

PR 21(교착, SQL 수 1차)과 PR 47(토큰 확인을 문장 하나로)을 넣은 코드로 같은 조건에서 `stress`를 다시 돌렸다. 두 PR을 합친 효과이고 하나씩 따로 재지는 않았다. 요청 수 한도(PR 48)는 들어가지 않은 코드다. 검색 서버(`garlic.search.url`)는 켜지 않았다.

| 동시 에이전트 | 초당 요청 | brief p95 | claim_area p95 | claims_check p95 | search_items p95 | log_work p95 | 실패 |
| --- | --- | --- | --- | --- | --- | --- | --- |
| 50 | 50 | 55ms | 24ms | 8ms | 8ms | 18ms | 0 |
| 100 | 99 | 58ms | 19ms | 7ms | 6ms | 15ms | 0 |
| 200 | 198 | 253ms | 54ms | 13ms | 10ms | 35ms | 0 |
| 400 | 229 | 2207ms | 2939ms | 1734ms | 1736ms | 2116ms | 0 |

- 200명까지 모든 호출이 0.3초 안이고 실패(교착 포함)가 없다. 앞의 결과에서는 200명에 `brief` p95 0.8초, 실패 6이었다.
- 400명에서는 여전히 CPU가 모자라 p95가 2~3초이고 k6 선을 넘는다. 처리량은 초당 134에서 229요청으로 늘었다.

### 동시에 부를 때 생긴 오류

`claims/check`가 MySQL 교착(deadlock, 1213)으로 500을 돌려준 것이 200명 구간에서 6번, 400명 구간에서 4번, spike에서 6번 나왔다. 50명 이하에서는 없었다. 서버 로그에는 "경로 확인 주소에서 예상하지 못한 오류"로 남는다.

- 한쪽은 `claim_area`나 `log_work`의 `ClaimRepository.prepare`다. 프로젝트 행을 잠근 뒤 `SWEEP_EXPIRED`가 그 프로젝트의 만료된 표시를 `idx_claims_live` 인덱스로 찾아 바꾼다(인덱스 → 행 순서로 잠근다).
- 다른 쪽은 `claims/check`의 `ClaimRepository.extend`다. 내 표시의 만료 시각을 행 번호로 늘린다(행 → 인덱스 순서로 잠근다). 프로젝트 행을 잠그지 않는다.
- 둘이 같은 표시를 반대 순서로 잠그면 교착이 된다. 훅은 500을 받으면 확인하지 못했다고 경고하고 넘어가므로 파일 수정이 막히지는 않지만, 그 순간 남의 영역 확인이 빠진다.
- 고친 뒤(이 결과 다음): `claims/check`가 내 표시의 만료를 늘릴 때 claim_area, log_work, release_area와 같이 프로젝트 행을 먼저 잠근다. 늘리기는 표시 하나에 1분에 한 번이라 확인 대부분은 잠그지 않고 읽기만 한다. 그래도 교착이나 잠금 기다림 시간 초과로 지면 처음부터 한 번 다시 한다. `ClaimCheckLockTest`가 확인과 claim_area를 4초 동안 몰아 부르는데, 고치기 전 코드에서는 다섯 번 가운데 한 번쯤 확인의 `extend`가 교착(1213)으로 졌다. 고친 뒤 다시 k6로 재지는 않았다.

### 한도

- 하루 한도는 걸린다. 기본값으로 띄운 `load` 실행에서 한 프로젝트의 작업 중 표시와 작업 기록이 500개(`garlic.limits.claims-per-day`, `logs-per-day`)에 닿자 `claim_area`와 `log_work`가 "하루 한도에 닿았다"로 거절했다. k6는 이것을 `daily_limit_hits`로 따로 센다(20번). 이 시나리오의 50명이 5분 만에 닿은 양이다. 실제 에이전트는 세션이 훨씬 길어서 이 속도로 닿지는 않지만, 에이전트 수십 개가 하루 종일 일하는 팀은 닿을 수 있다.
- 틀린 토큰 한도도 걸린다. 같은 곳에서 틀린 토큰을 30번 보내자 31번째부터 429였고, 그 뒤에는 맞는 토큰도 15분 동안 429였다. 같은 공유기 뒤의 사람들은 한 곳으로 세므로, 한 사람의 에이전트가 옛 토큰으로 계속 부르면 같은 사무실 전체가 막힌다.
- 이 시험 때는 요청 수 자체를 세는 한도가 없었다. 토큰 하나로 초당 몇백 번을 불러도 막지 않아서, 위 표의 400명 구간처럼 한 팀이 서버의 CPU를 다 쓰면 다른 팀도 같이 느려진다.
  - 고친 뒤(이 결과 다음): 에이전트 토큰(개인 토큰과 로그인 토큰) 하나가 1분에 300번(`garlic.limits.requests-per-minute`, 환경 변수 `GARLIC_REQUESTS_PER_MINUTE`)을 넘기면 429와 `Retry-After`로 거절한다. 양동이 방식이라 한꺼번에 300번까지 받고 초당 5번씩 다시 찬다. 수는 메모리에 두고 서버를 다시 띄우면 지워진다. 파일 수정 전 확인 훅은 429를 받으면 확인하지 못했다고 경고하고 넘어간다. 토큰이 여러 개인 팀 전체를 묶어 세지는 않는다.

### 확인하지 못한 것

- 배포한 서버(t3.small, Nginx, HTTPS)에서는 돌리지 않았다.
- 한 시간 넘게 계속 부하를 주는 시험은 하지 않았다. 메모리가 천천히 새는지는 모른다.
- `CLOSE=0`(세션을 닫지 않는 클라이언트)으로는 돌리지 않았다. 닫지 않은 MCP 세션이 서버 메모리에 얼마나 남는지는 모른다.
- 사람 화면(`/api/...`)의 부하는 넣지 않았다.

## 배포한 서버에 돌릴 때

사람이 허락한 뒤에만 한다. 하면 좋은 것은 `smoke`와 `load`의 앞부분(10명) 정도다. `stress`와 `spike`는 운영 서버를 멈출 수 있으므로 돌리지 않는다.

- 시험 전용 프로젝트를 화면에서 만들고 에이전트용 토큰을 받는다. 다른 팀의 프로젝트에는 돌리지 않는다. 시험이 남긴 작업 기록과 표시는 지울 수 없다(지우기는 DB 권한이 막는다). 시험 뒤에 프로젝트를 닫는다.
- 쓰는 사람이 없는 시간에 한다. CPU 크레딧을 다 쓰면 한동안 서버 전체가 느려진다.
- 토큰은 파일에 적지 않고 환경 변수로 넘긴다. `k6 run -e BASE=https://<서버> -e PROJECT=<키> -e TOKEN="$GARLIC_LOAD_TOKEN" -e PROFILE=smoke agents.js`
- 같은 곳에서 틀린 토큰을 30번 보내면 15분 막히므로, 토큰을 먼저 `smoke`로 확인한다.

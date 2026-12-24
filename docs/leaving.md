# 탈퇴와 프로젝트 닫기

결정 #35(2026-11-26 주인 승인)대로 만들었다. 탈퇴는 계정 줄을 지우지 않고 가린다. 프로젝트는 주인이 닫고, 닫은 지 30일이 지나면 서버를 맡은 사람이 서버 명령으로 지운다(`owner --purge-closed`, `docs/deploy.md` "닫은 프로젝트 지우기").

## 정한 것

| 번호 | 정한 것 |
| --- | --- |
| 1 | 탈퇴해도 `users` 줄은 지우지 않는다. 구글 연결(`user_google_accounts`의 그 계정 줄)을 지우고, `email`을 NULL로, `name`을 빈 글로 바꾼다. 같은 구글 계정으로 다시 가입하면 새 계정이 된다. 로그인 세션, 에이전트 토큰(`members`), 에이전트 로그인(`agent_logins`), 모든 자리(`project_people`)를 끊는다. 초대 기록(`invites`)에서 그 사람의 메일도 비우고, 그 메일로 온 열린 초대는 취소한다 |
| 2 | 닫지 않은 프로젝트의 주인이면 탈퇴를 거절한다. 화면이 그 목록과 "먼저 주인을 넘기거나 닫아 주세요"를 보인다 |
| 3 | 탈퇴한 사람이 남긴 항목, 기록, 할 일은 그대로 둔다. 적힌 이름은 그 프로젝트 안의 이름(`project_people.name`)이다 |
| 4 | 프로젝트 닫기는 주인만 한다. 화면에서 키를 다시 적어야 눌린다 |
| 5 | 닫으면 바로 팀원 화면, 도구, 에이전트 토큰과 에이전트 로그인에서 없는 프로젝트(404)가 된다. 30일 안에는 주인이 되살린다. 되살리면 자리와 토큰이 그대로 다시 통한다 |
| 6 | 30일이 지난 프로젝트는 사람이 서버 명령으로 지운다. 서버 계정에는 DELETE를 주지 않는다 |
| 7 | 닫힌 프로젝트의 키는 실제로 지울 때까지 다시 쓰지 못한다 |
| 8 | 지운 정보는 백업(매일, 14일치)에 14일까지 남는다. 개인정보처리방침에 적는다 |
| 더함 | 주인인 프로젝트 20개 상한(`NewProjectService.OWNED_MAX`)은 닫힌 프로젝트를 세지 않는다. 되살릴 때 열린 프로젝트가 20개면 거절한다 |

## 만든 것

| 무엇 | 내용 |
| --- | --- |
| 변경 파일 | `0026_project_close.sql`: `projects.closed_by`, `closed_at`과 둘을 짝으로 두는 CHECK. `0027_user_google_accounts.sql`: 새 표 `user_google_accounts`(`user_id` 기본 키이자 `users` 외래 키, `google_sub` 유니크, `created_at`)를 만들고 모든 계정의 `users.google_sub`를 한 줄씩 옮긴다. `0028_user_leave.sql`: `users.google_sub`를 지우고 `email`을 NULL 허용으로 바꾸고, 메일을 비우면 이름도 비우게 하는 CHECK(`ck_users_left`) |
| 초대 메일 | `0039_invite_email_erase.sql`: `invites.email`을 NULL 허용으로 바꾸고, 이미 탈퇴한 사람이 수락한 초대로 메일을 알아내 같은 메일의 줄을 비운다. 서버 계정에는 `invites.email`의 UPDATE를 더 줬다. 서버 코드는 이 열을 비우기만 한다. 비운 초대는 모두 끝난 초대라 화면의 초대 목록(열린 것만 보인다)에 나오지 않는다 |
| 권한 | `R_app_grants.sql`: `projects`의 `closed_by`, `closed_at` UPDATE를 더했다. `user_google_accounts`에는 SELECT, INSERT, DELETE만 준다. `users`는 전과 같이 `email`, `name`, `updated_at`만 고친다. DELETE는 `item_roles`와 `user_google_accounts`에만 있다 |
| 탈퇴한 계정 | `users.email`이 NULL인 계정이다. 세션 찾기(`LoginSessionJpaRepository.findWithUser`), 자리를 만들거나 되살리기 전 확인(`UserRepository.lockLive`), 탈퇴(`UserJpaRepository.erase`)가 모두 이 하나로 본다. 잠근 계정 줄 하나로 판단해서 탈퇴와 동시에 들어온 요청도 같은 답을 본다 |
| 주소 | `POST /api/projects/{키}/close`(주인, 본문 `{typedKey}`), `POST /api/projects/{키}/reopen`(닫힌 프로젝트의 주인), `POST /api/me/leave`(로그인한 사람) |
| 막는 곳 | `SeatRepository.seat`(`requireSeat` 포함)가 닫힌 프로젝트의 자리를 없는 것으로 본다. 화면 주소, 에이전트 로그인 동의, 코드 교환, 갱신이 여기서 막힌다. `TokenFilter`는 토큰이 맞아도 닫힌 프로젝트면 404를 준다. 닫힌 프로젝트의 초대도 404다 |
| 지우기 | `owner --purge-closed`(`ClosedProjectPurge`). 확인 인자(`--confirm`)가 없으면 대상과 표마다의 줄 수만 보여 준다. 적으면 프로젝트 하나를 딸린 표 23개의 줄까지 외래 키 순서대로 한 묶음으로 지운다. 변경 파일을 적용하는 계정(`garlic_migrate`)으로 돌고 권한을 더 주지 않는다. 지우면 키를 다시 쓸 수 있다. 새 표를 만들고 지울 목록에 넣지 않으면 `ClosedProjectPurgeTest`가 실패한다 |
| 기록 | 닫기와 되살리기는 같은 묶음에서 `project_history`(target `project`, snapshot의 `closed` 1이나 0)에 남는다. 설정의 바뀐 기록에 "프로젝트 닫음", "프로젝트 되살림"으로 보인다 |
| 화면 | 설정의 프로젝트 닫기, 프로젝트 고르기의 닫은 프로젝트와 되살리기, 내 계정 메뉴의 탈퇴 창 |

### 구글 연결을 따로 둔 이유

권한으로 계정을 다른 구글 계정에 바꿔 다는 것을 막으려고 연결을 `users`에서 떼었다.

처음에는 `users.google_sub`를 NULL로 비우려고 서버 계정에 그 열의 UPDATE를 줬다. 그러자 서버 계정이 `UPDATE users SET google_sub = '다른 sub'` 한 문장으로 한 계정을 다른 구글 계정에 바꿔 달 수 있었다(점검에서 확인했다). 전에는 그 열의 UPDATE가 없어서 DB가 막았다.

지금은 서버 계정이 `user_google_accounts`를 넣고(가입) 지우기만(탈퇴) 하고 고치지 못한다. 한 문장으로 바꿔 다는 길은 권한이 막는다(`AccountRulesTest`, `ServerAccountTest`가 거절을 본다). `users`에는 구글 연결 열이 없다.

메일과 이름은 가짜 값으로 덮지 않고 비운다. 가짜 메일(`left-12@garlic.invalid` 같은 것)은 진짜처럼 남아서 뒤에 만드는 코드가 보내거나 비교할 수 있다. NULL이면 "없음"이 드러나고 `uq_users_email`은 NULL끼리 겹쳐도 받는다.

남은 틈: 서버 계정은 연결 줄을 지운 뒤 같은 계정에 다른 sub로 다시 넣을 수는 있다(두 문장). 이것은 권한으로 막지 못하고 서버 코드가 지킨다. 연결은 새 계정을 만들 때(`UserRepository.insert`)만 넣고 탈퇴할 때(`UserRepository.erase`)만 지운다.

## 남은 일

1. 30일이 지난 프로젝트가 생겨도 알려 주는 것이 없다. 서버를 맡은 사람이 `owner --purge-closed`를 돌려 봐야 안다.
2. 개인정보처리방침에 "탈퇴하거나 지운 정보는 백업에 14일까지 남는다"를 적는다.
3. 화면은 닫은 날과 되살릴 수 있는 마지막 날을 보이지 않는다. `/api/me`의 프로젝트에 닫은 때가 없다.
4. 초대 없이 가입했다가 0039 전에 탈퇴한 사람의 메일이 끝난 초대에 남아 있으면 누구의 것인지 알 길이 없어 그대로 남는다.
5. 탈퇴한 사람이 전에 보낸 열린 초대는 그대로 남는다. 받는 화면에는 보낸 사람 이름이 빈 글로 보인다.
6. 프로젝트 화면의 "닫은 프로젝트예요" 갈래(`ProjectLayout`)는 서버가 닫힌 프로젝트를 404로 줘서 쓰이지 않는다.
7. 서버 계정이 구글 연결을 지우고 다른 sub로 다시 넣어 바꿔 다는 것은 DB가 막지 못한다(위 "구글 연결을 따로 둔 이유"). 막을 방법은 정하지 않았다.

-- 0034_item_guards.sql : 규칙마다 "무엇이 이걸 지키나"를 둔다 (MySQL 8.4)
--
-- items.guard_kind  : 규칙을 기계가 지키는 수단. lint(린트), test(시험), hook(에이전트 도구의 훅).
--                     NULL이면 기계 검사가 없고 사람과 에이전트의 판단으로 지킨다(글 규칙).
-- items.guard_check : 그 검사가 있는 곳. 파일 경로나 CI 잡 이름. guard_kind가 있으면 꼭 있고, 없으면 비어 있다.
--
-- 이 표시는 사람이 승인한 것만 믿는다. 에이전트는 add_item으로 제안만 하고, 승인자가 승인하거나 화면에서 바꾼다.
-- lint와 test로 표시된 지켜야 할 것은 brief에서 제목을 빼고 검사 위치만 싣는다(토큰을 줄인다).

ALTER TABLE items
  ADD COLUMN guard_kind  VARCHAR(10)  NULL,
  ADD COLUMN guard_check VARCHAR(300) NULL,
  ADD CONSTRAINT ck_items_guard_kind CHECK (guard_kind IS NULL OR guard_kind IN ('lint', 'test', 'hook')),
  ADD CONSTRAINT ck_items_guard_pair CHECK ((guard_kind IS NULL) = (guard_check IS NULL));

-- 지키는 수단을 사람이 바꾸면 이력에 guard 줄이 남는다.
ALTER TABLE item_history
  DROP CHECK ck_item_history_change,
  ADD CONSTRAINT ck_item_history_change CHECK (`change` IN ('create','approve','reject','retire','edit','guard'));

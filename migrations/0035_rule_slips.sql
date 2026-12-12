-- 0035_rule_slips.sql : 작업 기록에 "지적받은 규칙"을 남긴다 (MySQL 8.4)
--
-- work_log_items.slip : 1이면 이 작업에서 사람이나 리뷰가 그 규칙을 어겼다고 지적했다는 뜻이다. 0이면 근거로 쓴 항목이다.
--                       같은 규칙이 30일 안에 두 번 넘게 지적되면 화면과 log_work 답이 "검사로 바꾸자"고 알린다.
--                       작업 기록처럼 쓰고 끝나며 고치지 않는다.

ALTER TABLE work_log_items
  ADD COLUMN slip TINYINT NOT NULL DEFAULT 0,
  ADD CONSTRAINT ck_work_log_items_slip CHECK (slip IN (0, 1)),
  ADD KEY idx_work_log_items_slip (project, slip, item_id);

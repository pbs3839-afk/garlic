-- 0022_log_tool.sql : 작업 기록에 도구 이름을 남긴다 (MySQL 8.4)
-- 결정 항목 #8. log_work가 기록을 넣을 때 MCP 세션의 clientInfo.name을 다듬은 이름을 적는다(0021과 같은 값).
-- 보여 주기용이다. 누가 했는지는 author(토큰의 주인)가 정한다.
-- 작업 기록은 고치지 못하므로(logs_no_update) 이 값도 처음 넣을 때만 정해진다. 이 파일 전에 남긴 기록은 NULL이다.

ALTER TABLE work_logs
  ADD COLUMN tool VARCHAR(40) NULL AFTER agent_role,
  ADD CONSTRAINT ck_work_logs_tool CHECK (tool IS NULL OR (CHAR_LENGTH(tool) BETWEEN 1 AND 40 AND tool = TRIM(tool)));

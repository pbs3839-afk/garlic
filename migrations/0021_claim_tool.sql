-- 0021_claim_tool.sql : 작업 중 표시에 도구 이름을 남긴다 (MySQL 8.4)
-- 결정 항목 #8. 에이전트가 MCP에 붙을 때 알린 프로그램 이름(initialize의 clientInfo.name)을 서버가 다듬어
-- (Claude, Codex, Gemini, 모르는 이름은 다듬은 그대로, 없으면 "알 수 없음") claim_area가 표시를 넣을 때 적는다.
-- 다듬는 방법은 서버 코드(garlic.rules.ToolNames)에 있다. 에이전트가 넘긴 입력값으로 정하지 않는다.
--
-- 보여 주기용이다. 누가 했는지는 author(토큰의 주인)가 정한다. 프로그램이 스스로 적은 값이라 속일 수 있어서
-- 권한이나 겹침 판단에는 쓰지 않고, 바꾸지 못하게 트리거로 막지도 않는다.
-- 이 파일 전에 넣은 표시는 NULL이다(도구를 모름).

ALTER TABLE work_claims
  ADD COLUMN tool VARCHAR(40) NULL AFTER agent_role,
  ADD CONSTRAINT ck_claims_tool CHECK (tool IS NULL OR (CHAR_LENGTH(tool) BETWEEN 1 AND 40 AND tool = TRIM(tool)));

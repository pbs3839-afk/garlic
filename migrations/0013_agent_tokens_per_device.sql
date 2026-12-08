-- 0013_agent_tokens_per_device.sql : 로그인한 사람은 에이전트용 토큰을 컴퓨터마다 하나씩 갖는다 (MySQL 8.4)
-- 지금까지는 한 사람이 한 프로젝트에서 살아 있는 에이전트용 토큰 하나와 사람용 토큰 하나만 가졌다(uq_members_live).
-- 바뀐 뒤:
--   사람용 토큰(승인자, 주인)은 그대로 한 사람에 하나다.
--   사람에게 이어지지 않은 옛 에이전트용 토큰도 그대로 한 이름에 하나다.
--   로그인한 사람의 에이전트용 토큰은 여러 개를 가질 수 있다. 몇 개까지인지는 서버가 정한다(5개).

ALTER TABLE members
  DROP INDEX uq_members_live,
  DROP COLUMN live_slot,
  ADD COLUMN live_human VARCHAR(100) GENERATED ALWAYS AS
    (IF(status = 'active' AND kind <> 'member', name, NULL)) VIRTUAL,
  ADD COLUMN live_legacy_agent VARCHAR(100) GENERATED ALWAYS AS
    (IF(status = 'active' AND kind = 'member' AND user_id IS NULL, name, NULL)) VIRTUAL,
  ADD UNIQUE KEY uq_members_live_human (project, live_human),
  ADD UNIQUE KEY uq_members_live_legacy_agent (project, live_legacy_agent);

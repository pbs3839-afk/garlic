package garlic.agentlogin.repository;

import java.util.List;
import java.util.Optional;

import garlic.agentlogin.dto.AgentLoginRowDto;
import garlic.agentlogin.dto.HeldAgentLoginDto;
import garlic.agentlogin.entity.AgentLoginEntity;

import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
public class AgentLoginRepository {

	private final AgentLoginJpaRepository logins;

	AgentLoginRepository(AgentLoginJpaRepository logins) {
		this.logins = logins;
	}

	private static Long longOrNull(Object value) {
		return (value == null) ? null : ((Number) value).longValue();
	}

	private static long number(Object value) {
		return ((Number) value).longValue();
	}

	@Transactional
	public Optional<HeldAgentLoginDto> lockByRefresh(String refreshHash) {
		return this.logins.lockByRefresh(refreshHash).map(AgentLoginEntity::toHeld);
	}

	/** 첫 갱신 토큰의 해시로, 갱신 토큰을 한 번이라도 바꾼 살아 있는 연결을 찾는다. */
	@Transactional(readOnly = true)
	public Optional<Long> liveByFirstRefresh(String firstRefreshHash) {
		return this.logins.findFirstByPrevRefreshHashAndRevokedAtIsNull(firstRefreshHash).map(AgentLoginEntity::id);
	}

	@Transactional(readOnly = true)
	public boolean knownAccess(String accessHash) {
		return this.logins.existsByAccessHash(accessHash);
	}

	@Transactional(readOnly = true)
	public Optional<HeldAgentLoginDto> liveByAnyToken(String tokenHash) {
		return this.logins.findLiveByAnyToken(tokenHash).map(AgentLoginEntity::toHeld);
	}

	@Transactional
	public long insert(String project, long userId, String clientId, String scope, String accessHash,
			long accessExpiresAt, String refreshHash, long refreshExpiresAt, long now, long endsAt) {
		return this.logins.saveAndFlush(new AgentLoginEntity(project, userId, clientId, scope, accessHash,
				accessExpiresAt, refreshHash, refreshExpiresAt, now, endsAt)).id();
	}

	/** 두 토큰을 바꾼다. prev_refresh_hash에는 바로 전 토큰이 아니라 그 연결의 첫 갱신 토큰을 적는다. */
	@Transactional
	public void rotate(long id, String firstRefreshHash, String accessHash, long accessExpiresAt, String refreshHash,
			long refreshExpiresAt, long now) {
		this.logins.rotate(id, firstRefreshHash, accessHash, accessExpiresAt, refreshHash, refreshExpiresAt, now);
	}

	@Transactional
	public boolean revoke(long id, String by, String reason, long now) {
		return this.logins.revoke(id, by, reason, now) > 0;
	}

	@Transactional(readOnly = true)
	public int liveCount(String project, long userId, long now) {
		return (int) this.logins.countLive(project, userId, now);
	}

	@Transactional
	public void touch(long id, long now) {
		this.logins.touch(id, now, now - 60_000L);
	}

	@Transactional(readOnly = true)
	public List<AgentLoginRowDto> live(String project, Long userId, long now) {
		return this.logins.findLiveRows(project, userId, now).stream()
			.map(r -> new AgentLoginRowDto(number(r[0]), number(r[1]), (String) r[2], (String) r[3], (String) r[4], number(r[5]),
					longOrNull(r[6]), number(r[7])))
			.toList();
	}

	@Transactional(readOnly = true)
	public Optional<Long> liveOwner(String project, long id) {
		return this.logins.findLiveOwner(project, id);
	}

	@Transactional(readOnly = true)
	public Optional<String> projectLabel(String project) {
		return this.logins.findProjectLabel(project);
	}

}

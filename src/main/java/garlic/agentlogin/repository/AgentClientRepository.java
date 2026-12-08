package garlic.agentlogin.repository;

import java.util.List;
import java.util.Optional;

import garlic.agentlogin.dto.AgentClientDto;
import garlic.agentlogin.entity.AgentClientEntity;

import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
public class AgentClientRepository {

	private final AgentClientJpaRepository clients;

	AgentClientRepository(AgentClientJpaRepository clients) {
		this.clients = clients;
	}

	@Transactional
	public void insert(String clientId, String name, List<String> redirectUris, String source, long now) {
		this.clients.saveAndFlush(new AgentClientEntity(clientId, name, redirectUris, source, now));
	}

	@Transactional(readOnly = true)
	public Optional<AgentClientDto> find(String clientId) {
		return this.clients.findByClientId(clientId).map(AgentClientEntity::toClient);
	}

	@Transactional(readOnly = true)
	public int countFrom(String source, long since) {
		return this.clients.countBySourceAndCreatedAtGreaterThanEqual(source, since);
	}

	@Transactional(readOnly = true)
	public int countUsedSince(long since) {
		return this.clients.countByLastUsedAtGreaterThan(since);
	}

	@Transactional
	public void touch(String clientId, long now) {
		this.clients.touch(clientId, now, now - 60_000L);
	}

}

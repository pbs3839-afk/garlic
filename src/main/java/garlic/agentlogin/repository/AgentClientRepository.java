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

	/**
	 * since 뒤에 만든 등록의 수. 쓰는지와 상관없이 센다. created_at만 쓰는 인덱스가 없어 표 전체를 훑을 수 있다. 등록이 새로
	 * 들어올 때만 부르고 표가 크지 않아 지금은 그대로 둔다. 표가 커지면 created_at 인덱스를 더하는 이전 파일을 만든다.
	 */
	@Transactional(readOnly = true)
	public int countCreated(long since) {
		return this.clients.countByCreatedAtGreaterThanEqual(since);
	}

	/**
	 * since 뒤에 쓴 등록 가운데 아직 세는 것의 수. 등록만 하고 토큰을 한 번도 받지 않은 것은 fresh 전에 만든 것이면 세지
	 * 않는다. 등록은 누구나 할 수 있어서, 이런 것까지 세면 쓰지 않는 등록만으로 자리를 채울 수 있다.
	 */
	@Transactional(readOnly = true)
	public int countInUse(long since, long fresh) {
		return this.clients.countInUse(since, fresh);
	}

	@Transactional
	public void touch(String clientId, long now) {
		this.clients.touch(clientId, now, now - 60_000L);
	}

}

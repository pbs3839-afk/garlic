package garlic.agentlogin.repository;

import java.util.Optional;

import garlic.agentlogin.entity.AgentClientEntity;
import garlic.agentlogin.entity.AgentLoginEntity;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

interface AgentClientJpaRepository extends JpaRepository<AgentClientEntity, Long> {

	Optional<AgentClientEntity> findByClientId(String clientId);

	int countBySourceAndCreatedAtGreaterThanEqual(String source, long since);

	int countByCreatedAtGreaterThanEqual(long since);

	@Query("select count(c) from AgentClientEntity c where c.lastUsedAt > :since and (c.createdAt >= :fresh "
			+ "or exists (select l.id from AgentLoginEntity l where l.clientId = c.clientId))")
	int countInUse(@Param("since") long since, @Param("fresh") long fresh);

	@Modifying(flushAutomatically = true, clearAutomatically = true)
	@Query("update AgentClientEntity c set c.lastUsedAt = :now where c.clientId = :clientId and c.lastUsedAt < :before")
	int touch(@Param("clientId") String clientId, @Param("now") long now, @Param("before") long before);

}

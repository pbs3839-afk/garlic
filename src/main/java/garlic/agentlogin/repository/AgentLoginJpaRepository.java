package garlic.agentlogin.repository;

import java.util.List;
import java.util.Optional;

import jakarta.persistence.LockModeType;

import garlic.agentlogin.entity.AgentLoginEntity;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

interface AgentLoginJpaRepository extends JpaRepository<AgentLoginEntity, Long> {

	@Query(nativeQuery = true, value = """
			SELECT a.id, a.project, a.user_id, p.name, a.client_id, a.scope, a.last_used_at
			FROM agent_logins a
			JOIN project_people p ON p.project = a.project AND p.user_id = a.user_id AND p.status = 'active'
			WHERE a.access_hash = :hash AND a.revoked_at IS NULL AND a.access_expires_at > :now AND a.ends_at > :now
			""")
	List<Object[]> findLiveByAccess(@Param("hash") String accessHash, @Param("now") long now);

	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("select a from AgentLoginEntity a where a.refreshHash = :hash")
	Optional<AgentLoginEntity> lockByRefresh(@Param("hash") String refreshHash);

	Optional<AgentLoginEntity> findFirstByPrevRefreshHashAndRevokedAtIsNull(String prevRefreshHash);

	boolean existsByAccessHash(String accessHash);

	@Query("select a from AgentLoginEntity a where (a.accessHash = :hash or a.refreshHash = :hash) and a.revokedAt is null")
	Optional<AgentLoginEntity> findLiveByAnyToken(@Param("hash") String tokenHash);

	@Modifying(flushAutomatically = true, clearAutomatically = true)
	@Query(nativeQuery = true, value = """
			UPDATE agent_logins SET prev_refresh_hash = refresh_hash, rotated_at = :now, access_hash = :access,
			  access_expires_at = :accessExpiresAt, refresh_hash = :refresh, refresh_expires_at = :refreshExpiresAt,
			  last_used_at = GREATEST(COALESCE(last_used_at, 0), :now)
			WHERE id = :id AND revoked_at IS NULL
			""")
	int rotate(@Param("id") long id, @Param("access") String accessHash, @Param("accessExpiresAt") long accessExpiresAt,
			@Param("refresh") String refreshHash, @Param("refreshExpiresAt") long refreshExpiresAt, @Param("now") long now);

	@Modifying(flushAutomatically = true, clearAutomatically = true)
	@Query("update AgentLoginEntity a set a.revokedAt = :now, a.revokedBy = :by, a.revokeReason = :reason "
			+ "where a.id = :id and a.revokedAt is null")
	int revoke(@Param("id") long id, @Param("by") String by, @Param("reason") String reason, @Param("now") long now);

	@Query("select count(a) from AgentLoginEntity a where a.project = :project and a.userId = :userId and a.revokedAt is null "
			+ "and a.endsAt > :now and a.refreshExpiresAt > :now")
	long countLive(@Param("project") String project, @Param("userId") long userId, @Param("now") long now);

	@Modifying(flushAutomatically = true, clearAutomatically = true)
	@Query("update AgentLoginEntity a set a.lastUsedAt = :now "
			+ "where a.id = :id and a.revokedAt is null and (a.lastUsedAt is null or a.lastUsedAt < :before)")
	int touch(@Param("id") long id, @Param("now") long now, @Param("before") long before);

	@Query(nativeQuery = true, value = """
			SELECT a.id, a.user_id, p.name, c.name AS client_name, a.scope, a.created_at, a.last_used_at, a.ends_at
			FROM agent_logins a
			JOIN project_people p ON p.project = a.project AND p.user_id = a.user_id
			JOIN agent_clients c ON c.client_id = a.client_id
			WHERE a.project = :project AND a.revoked_at IS NULL AND a.ends_at > :now AND a.refresh_expires_at > :now
			  AND (:userId IS NULL OR a.user_id = :userId)
			ORDER BY COALESCE(a.last_used_at, a.created_at) DESC, a.id DESC
			""")
	List<Object[]> findLiveRows(@Param("project") String project, @Param("userId") Long userId, @Param("now") long now);

	@Query("select a.userId from AgentLoginEntity a where a.project = :project and a.id = :id and a.revokedAt is null")
	Optional<Long> findLiveOwner(@Param("project") String project, @Param("id") long id);

	@Query(nativeQuery = true, value = "SELECT label FROM projects WHERE `key` = :project")
	Optional<String> findProjectLabel(@Param("project") String project);

}

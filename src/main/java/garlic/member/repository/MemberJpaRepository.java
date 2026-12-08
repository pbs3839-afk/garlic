package garlic.member.repository;

import java.util.List;
import java.util.Optional;

import garlic.member.entity.MemberEntity;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

interface MemberJpaRepository extends JpaRepository<MemberEntity, Long> {

	@Query("select m from MemberEntity m where m.project = :project and m.tokenHash = :hash and m.status = 'active' "
			+ "and m.kind = 'member'")
	Optional<MemberEntity> findLiveAgent(@Param("project") String project, @Param("hash") String tokenHash);

	@Query("select count(m) > 0 from MemberEntity m where m.tokenHash = :hash and m.status = 'active' and m.kind = 'member'")
	boolean existsLiveAgent(@Param("hash") String tokenHash);

	@Modifying(flushAutomatically = true, clearAutomatically = true)
	@Query("update MemberEntity m set m.status = 'revoked', m.revokedBy = :by, m.revokedAt = greatest(:now, m.createdAt) "
			+ "where m.id = :id and m.project = :project and m.status = 'active'")
	int revoke(@Param("project") String project, @Param("id") long id, @Param("by") String by, @Param("now") long now);

	@Modifying(flushAutomatically = true, clearAutomatically = true)
	@Query("update MemberEntity m set m.status = 'revoked', m.revokedBy = :by, m.revokedAt = greatest(:now, m.createdAt) "
			+ "where m.project = :project and m.userId = :userId and m.status = 'active'")
	int revokeAllOf(@Param("project") String project, @Param("userId") long userId, @Param("by") String by,
			@Param("now") long now);

	@Query("select count(m) from MemberEntity m where m.project = :project and m.userId = :userId and m.kind = 'member' "
			+ "and m.status = 'active'")
	long countLiveAgents(@Param("project") String project, @Param("userId") long userId);

	@Query("select m from MemberEntity m where m.project = :project and m.id = :id and m.kind = 'member' "
			+ "and m.userId is not null")
	Optional<MemberEntity> findAgentToken(@Param("project") String project, @Param("id") long id);

	@Query("select m from MemberEntity m where m.project = :project and m.kind = 'member' and m.userId is not null "
			+ "and m.status = 'active' order by m.id")
	List<MemberEntity> findLiveAgentTokens(@Param("project") String project);

	@Query("select count(m) from MemberEntity m where m.project = :project and m.kind = 'member' and m.status = 'active' "
			+ "and m.lastUsedAt >= :since")
	long countUsedSince(@Param("project") String project, @Param("since") long since);

	@Modifying(flushAutomatically = true, clearAutomatically = true)
	@Query("update MemberEntity m set m.lastUsedAt = greatest(:now, m.createdAt) where m.id = :id and m.status = 'active' "
			+ "and (m.lastUsedAt is null or m.lastUsedAt < :before)")
	int touch(@Param("id") long id, @Param("now") long now, @Param("before") long before);

	@Modifying(flushAutomatically = true, clearAutomatically = true)
	@Query("update MemberEntity m set m.userId = :userId where m.project = :project and m.name = :name and m.userId is null")
	int linkTokens(@Param("project") String project, @Param("name") String name, @Param("userId") long userId);

	boolean existsByProjectAndName(String project, String name);

}

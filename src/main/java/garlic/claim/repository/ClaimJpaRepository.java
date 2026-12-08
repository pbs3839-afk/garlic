package garlic.claim.repository;

import java.util.List;
import java.util.Optional;

import garlic.claim.entity.ClaimEntity;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

interface ClaimJpaRepository extends JpaRepository<ClaimEntity, Long> {

	boolean existsByIdAndProject(long id, String project);

	@Query("select c.taskId from ClaimEntity c where c.id = :id and c.taskId is not null")
	Optional<Long> findTaskId(@Param("id") long id);

	@Query("select distinct c.branch from ClaimEntity c where c.project = :project and c.author = :owner "
			+ "and c.status = 'active' and c.expiresAt > :now order by c.branch")
	List<String> findLiveBranches(@Param("project") String project, @Param("owner") String owner, @Param("now") long now);

	@Modifying(flushAutomatically = true, clearAutomatically = true)
	@Query("update ClaimEntity c set c.taskId = :taskId where c.id = :id and c.status = 'active' and c.taskId is null")
	int linkTask(@Param("id") long id, @Param("taskId") long taskId);

	@Modifying(flushAutomatically = true, clearAutomatically = true)
	@Query("update ClaimEntity c set c.expiresAt = :expiresAt where c.id = :id and c.status = 'active' "
			+ "and c.expiresAt > :now and :expiresAt - c.createdAt <= :life")
	int extend(@Param("id") long id, @Param("expiresAt") long expiresAt, @Param("now") long now, @Param("life") long life);

	@Modifying(flushAutomatically = true, clearAutomatically = true)
	@Query(nativeQuery = true, value = "UPDATE work_claims SET status = 'released', released_at = :now, released_by = :by, "
			+ "release_reason = :reason, log_id = :logId WHERE id = :id AND project = :project AND status = 'active'")
	int release(@Param("project") String project, @Param("id") long id, @Param("by") String by,
			@Param("reason") String reason, @Param("logId") Long logId, @Param("now") long now);

	@Modifying(flushAutomatically = true, clearAutomatically = true)
	@Query(nativeQuery = true, value = "UPDATE work_claims SET status = 'released', released_at = :now, released_by = :by, "
			+ "release_reason = 'forced' WHERE id = :id AND project = :project AND status = 'active'")
	int forceRelease(@Param("project") String project, @Param("id") long id, @Param("by") String by,
			@Param("now") long now);

	@Query(nativeQuery = true, value = "SELECT path FROM work_claim_areas WHERE claim_id = :claimId ORDER BY path")
	List<String> findAreas(@Param("claimId") long claimId);

	long countByProjectAndCreatedAtGreaterThanEqual(String project, long since);

}

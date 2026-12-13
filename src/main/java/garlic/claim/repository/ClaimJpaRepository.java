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
	// 늘리기 둘이 겹치면 늦게 쓰는 쪽의 만료가 더 짧을 수 있다. GREATEST로 만료가 앞으로만 가게 한다. 값이 그대로여도
	// 드라이버는 맞은 줄 수를 돌려준다(useAffectedRows 기본값 false).
	@Query(nativeQuery = true, value = "UPDATE work_claims SET expires_at = GREATEST(expires_at, :expiresAt) "
			+ "WHERE id = :id AND status = 'active' AND expires_at > :now AND :expiresAt - created_at <= :life")
	int extend(@Param("id") long id, @Param("expiresAt") long expiresAt, @Param("now") long now, @Param("life") long life);

	@Modifying(flushAutomatically = true, clearAutomatically = true)
	@Query(nativeQuery = true, value = "UPDATE work_claims SET status = 'released', released_at = :now, released_by = :by, "
			+ "release_reason = :reason, log_id = :logId WHERE id = :id AND project = :project AND status = 'active'")
	int release(@Param("project") String project, @Param("id") long id, @Param("by") String by,
			@Param("reason") String reason, @Param("logId") Long logId, @Param("now") long now);

	// 머지된 브랜치의 표시를 모두 푼다. 일이 끝나서 푸는 것이라 이유는 done이고, 푼 사람으로 무엇이 풀었는지 남긴다.
	@Modifying(flushAutomatically = true, clearAutomatically = true)
	@Query(nativeQuery = true, value = "UPDATE work_claims SET status = 'released', released_at = :now, released_by = :by, "
			+ "release_reason = 'done' WHERE project = :project AND branch = :branch AND status = 'active'")
	int releaseBranch(@Param("project") String project, @Param("branch") String branch, @Param("by") String by,
			@Param("now") long now);

	@Modifying(flushAutomatically = true, clearAutomatically = true)
	@Query(nativeQuery = true, value = "UPDATE work_claims SET status = 'released', released_at = :now, released_by = :by, "
			+ "release_reason = 'forced' WHERE id = :id AND project = :project AND status = 'active'")
	int forceRelease(@Param("project") String project, @Param("id") long id, @Param("by") String by,
			@Param("now") long now);

	@Query(nativeQuery = true, value = "SELECT path FROM work_claim_areas WHERE claim_id = :claimId ORDER BY path")
	List<String> findAreas(@Param("claimId") long claimId);

	long countByProjectAndCreatedAtGreaterThanEqual(String project, long since);

}

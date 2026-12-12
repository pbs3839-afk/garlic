package garlic.project.repository;

import java.util.List;
import java.util.Optional;

import jakarta.persistence.LockModeType;

import garlic.project.entity.ProjectEntity;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

interface ProjectJpaRepository extends JpaRepository<ProjectEntity, String> {

	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("select p from ProjectEntity p where p.code = :project")
	Optional<ProjectEntity> lock(@Param("project") String project);

	@Modifying(flushAutomatically = true, clearAutomatically = true)
	@Query("update ProjectEntity p set p.spaceId = :spaceId where p.code = :project")
	int setSpace(@Param("project") String project, @Param("spaceId") long spaceId);

	@Modifying(flushAutomatically = true, clearAutomatically = true)
	@Query("update ProjectEntity p set p.label = :label, p.updatedBy = :by, p.updatedAt = greatest(:now, p.updatedAt + 1) "
			+ "where p.code = :project")
	int rename(@Param("project") String project, @Param("label") String label, @Param("by") String by,
			@Param("now") long now);

	boolean existsByCodeAndClosedAtIsNull(String code);

	@Modifying(flushAutomatically = true, clearAutomatically = true)
	@Query("update ProjectEntity p set p.closedAt = greatest(:now, p.createdAt), p.closedBy = :by "
			+ "where p.code = :project and p.closedAt is null")
	int close(@Param("project") String project, @Param("by") String by, @Param("now") long now);

	@Modifying(flushAutomatically = true, clearAutomatically = true)
	@Query("update ProjectEntity p set p.closedAt = null, p.closedBy = null where p.code = :project and p.closedAt = :closedAt")
	int reopen(@Param("project") String project, @Param("closedAt") long closedAt);

	@Modifying(flushAutomatically = true, clearAutomatically = true)
	@Query("update ProjectEntity p set p.repos = :repos, p.partPaths = :partPaths, p.updatedBy = :by, "
			+ "p.updatedAt = greatest(:now, p.updatedAt + 1) where p.code = :project")
	int setPaths(@Param("project") String project, @Param("repos") String repos, @Param("partPaths") String partPaths,
			@Param("by") String by, @Param("now") long now);

	@Modifying(flushAutomatically = true, clearAutomatically = true)
	@Query("update ProjectEntity p set p.githubWebhookSecret = :secret, p.updatedBy = :by, "
			+ "p.updatedAt = greatest(:now, p.updatedAt + 1) where p.code = :project")
	int setWebhookSecret(@Param("project") String project, @Param("secret") String secret, @Param("by") String by,
			@Param("now") long now);

	@Query("select coalesce(max(h.changedAt), 0) from ProjectHistoryEntity h where h.project = :project")
	long lastHistoryAt(@Param("project") String project);

	@Query(nativeQuery = true, value = """
			SELECT count(*) FROM (SELECT author, agent_role, branch FROM work_claims WHERE project = :project AND created_at >= :since
			UNION SELECT author, agent_role, IFNULL(branch, '') FROM work_logs WHERE project = :project AND created_at >= :since) a
			""")
	long countAgentsSince(@Param("project") String project, @Param("since") long since);

	@Query(nativeQuery = true, value = """
			SELECT (SELECT count(*) FROM members WHERE project = :project AND kind = 'member' AND status = 'active'
				AND last_used_at IS NOT NULL)
			+ (SELECT count(*) FROM agent_logins WHERE project = :project AND revoked_at IS NULL AND last_used_at IS NOT NULL
				AND ends_at > :now AND refresh_expires_at > :now)
			""")
	long countConnectedAgents(@Param("project") String project, @Param("now") long now);

	@Query(nativeQuery = true, value = """
			SELECT FLOOR(created_at / 86400000) * 86400000 AS day, count(*) AS n FROM work_logs
			WHERE project = :project AND created_at >= :from GROUP BY day ORDER BY day
			""")
	List<Object[]> logsPerDay(@Param("project") String project, @Param("from") long from);

}

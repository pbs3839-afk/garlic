package garlic.task.repository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import garlic.task.entity.TaskEntity;

import jakarta.persistence.LockModeType;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

interface TaskJpaRepository extends JpaRepository<TaskEntity, Long> {

	Optional<TaskEntity> findByProjectAndId(String project, long id);

	@Lock(LockModeType.PESSIMISTIC_READ)
	@Query("select t from TaskEntity t where t.project = :project and t.id = :id")
	Optional<TaskEntity> findForShare(@Param("project") String project, @Param("id") long id);

	// 목록과 그 수가 같은 조건을 쓴다.
	String LISTED = "from TaskEntity t where t.project = :project and t.status in :statuses "
			+ "and (:anyone = true or t.assignee in :names or (:unassigned = true and t.assignee is null)) ";

	// 열린 일과 맡은 일을 마감이 가까운 것부터, 마감 없는 일은 그 뒤에 둔다. 끝났거나 취소한 일은 맨 뒤에 최근에 닫은 것부터 둔다.
	@Query("select t " + LISTED
			+ "order by case when t.closedAt is null then 0 else 1 end, "
			+ "case when t.closedAt is null and t.dueOn is null then 1 else 0 end, "
			+ "case when t.closedAt is null then t.dueOn end, t.closedAt desc, t.id")
	List<TaskEntity> findList(@Param("project") String project, @Param("statuses") List<String> statuses,
			@Param("anyone") boolean anyone, @Param("names") List<String> names, @Param("unassigned") boolean unassigned,
			org.springframework.data.domain.Limit limit);

	@Query("select count(t) " + LISTED)
	long countList(@Param("project") String project, @Param("statuses") List<String> statuses,
			@Param("anyone") boolean anyone, @Param("names") List<String> names, @Param("unassigned") boolean unassigned);

	@Query("select distinct t.assignee from TaskEntity t where t.project = :project and t.status = 'taken' order by t.assignee")
	List<String> findTakenAssignees(@Param("project") String project);

	List<TaskEntity> findByProjectAndAssigneeAndStatusOrderByTakenAtDescIdDesc(String project, String assignee,
			String status);

	List<TaskEntity> findByProjectAndRoleAndStatusOrderById(String project, String role, String status,
			org.springframework.data.domain.Limit limit);

	long countByProjectAndRoleAndStatus(String project, String role, String status);

	@Modifying(flushAutomatically = true, clearAutomatically = true)
	@Query("update TaskEntity t set t.status = 'taken', t.assignee = :assignee, t.takenAt = :now, t.takenTool = :tool, "
			+ "t.updatedBy = :assignee, t.updatedAt = :at where t.project = :project and t.id = :id and t.status = 'open' "
			+ "and t.updatedAt = :readAt")
	int take(@Param("project") String project, @Param("id") long id, @Param("assignee") String assignee,
			@Param("tool") String tool, @Param("readAt") long readAt, @Param("now") long now, @Param("at") long at);

	@Modifying(flushAutomatically = true, clearAutomatically = true)
	@Query("update TaskEntity t set t.status = 'open', t.assignee = null, t.takenAt = null, t.takenTool = null, "
			+ "t.updatedBy = :by, t.updatedAt = :at where t.project = :project and t.id = :id and t.status = 'taken' "
			+ "and t.updatedAt = :readAt")
	int release(@Param("project") String project, @Param("id") long id, @Param("by") String by,
			@Param("readAt") long readAt, @Param("at") long at);

	@Modifying(flushAutomatically = true, clearAutomatically = true)
	@Query("update TaskEntity t set t.startOn = :startOn, t.dueOn = :dueOn, t.updatedBy = :by, t.updatedAt = :at "
			+ "where t.project = :project and t.id = :id and t.status in ('open', 'taken') and t.updatedAt = :readAt")
	int dates(@Param("project") String project, @Param("id") long id, @Param("startOn") LocalDate startOn,
			@Param("dueOn") LocalDate dueOn, @Param("by") String by, @Param("readAt") long readAt, @Param("at") long at);

	@Modifying(flushAutomatically = true, clearAutomatically = true)
	@Query("update TaskEntity t set t.status = :status, t.closedBy = :by, t.closedAt = :at, t.updatedBy = :by, "
			+ "t.updatedAt = :at where t.project = :project and t.id = :id and t.status in :from and t.updatedAt = :readAt")
	int close(@Param("project") String project, @Param("id") long id, @Param("status") String status,
			@Param("from") List<String> from, @Param("by") String by, @Param("readAt") long readAt, @Param("at") long at);

	@Query(nativeQuery = true, value = """
			SELECT t.id, t.updated_at, l.pr FROM tasks t JOIN work_logs l ON l.project = t.project AND l.task_id = t.id
			WHERE t.project = :project AND t.status = 'taken' AND l.author = t.assignee AND l.pr IS NOT NULL ORDER BY t.id, l.id
			""")
	List<Object[]> findTakenWithPrs(@Param("project") String project);

	// 신호가 끊긴 맡은 일: cutoff 전에 가져갔고, 그 뒤로 그 일에 남은 기록도 살아 있던 작업 중 표시도 없다.
	// 담당자가 PR을 적은 일은 리뷰와 머지를 기다리는 중이라 넣지 않는다. 표시가 살아 있던 끝은 만료 시각과 푼 시각 가운데
	// 이른 쪽이다(만료된 표시는 나중에 쓸어 갈 때 released_at이 찍혀서 그 값만 보면 늦게 잡힌다).
	@Query(nativeQuery = true, value = """
			SELECT t.project, t.id, t.updated_at FROM tasks t
			WHERE t.status = 'taken' AND t.taken_at < :cutoff
			AND NOT EXISTS (SELECT 1 FROM work_logs l WHERE l.project = t.project AND l.task_id = t.id
				AND (l.created_at >= :cutoff OR (l.pr IS NOT NULL AND l.author = t.assignee)))
			AND NOT EXISTS (SELECT 1 FROM work_claims c WHERE c.project = t.project AND c.task_id = t.id
				AND LEAST(c.expires_at, COALESCE(c.released_at, c.expires_at)) >= :cutoff)
			ORDER BY t.project, t.id
			""")
	List<Object[]> findStaleTaken(@Param("cutoff") long cutoff);

	@Query(nativeQuery = true, value = """
			SELECT c.id, c.task_id, c.author, c.agent_role, c.tool, c.branch, c.expires_at FROM work_claims c
			WHERE c.project = :project AND c.task_id IS NOT NULL AND c.status = 'active' AND c.expires_at > :now
			ORDER BY c.created_at, c.id
			""")
	List<Object[]> findLiveClaims(@Param("project") String project, @Param("now") long now);

	@Query(nativeQuery = true, value = "SELECT path FROM work_claim_areas WHERE claim_id = :claimId ORDER BY path")
	List<String> findClaimAreas(@Param("claimId") long claimId);

	@Query(nativeQuery = true, value = """
			SELECT id, task_id, author, agent_role, tool, summary, created_at FROM (
			SELECT l.*, ROW_NUMBER() OVER (PARTITION BY l.task_id ORDER BY l.created_at DESC, l.id DESC) AS n
			FROM work_logs l WHERE l.project = :project AND l.task_id IN (:taskIds)) x WHERE n <= :limit
			ORDER BY task_id, created_at DESC, id DESC
			""")
	List<Object[]> findLogs(@Param("project") String project, @Param("taskIds") List<Long> taskIds,
			@Param("limit") int limit);

	long countByProjectAndCreatedAtGreaterThanEqual(String project, long since);

}

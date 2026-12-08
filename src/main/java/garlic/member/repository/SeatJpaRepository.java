package garlic.member.repository;

import java.util.List;
import java.util.Optional;

import garlic.member.entity.SeatEntity;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

interface SeatJpaRepository extends JpaRepository<SeatEntity, Long> {

	Optional<SeatEntity> findByProjectAndUserId(String project, long userId);

	@Query(nativeQuery = true, value = """
			SELECT p.* FROM project_people p JOIN projects pr ON pr.`key` = p.project
			WHERE p.project = :project AND p.user_id = :userId AND pr.closed_at IS NULL
			""")
	Optional<SeatEntity> findInOpenProject(@Param("project") String project, @Param("userId") long userId);

	Optional<SeatEntity> findByProjectAndId(String project, long id);

	Optional<SeatEntity> findByProjectAndName(String project, String name);

	Optional<SeatEntity> findByProjectAndRoleAndStatus(String project, String role, String status);

	List<SeatEntity> findByUserIdAndStatusOrderByProject(long userId, String status);

	boolean existsByProjectAndName(String project, String name);

	@Query(nativeQuery = true, value = """
			SELECT count(*) FROM project_people p JOIN projects pr ON pr.`key` = p.project
			WHERE p.user_id = :userId AND p.role = 'owner' AND p.status = 'active' AND pr.closed_at IS NULL
			""")
	long countOwnedOpen(@Param("userId") long userId);

	@Modifying(flushAutomatically = true, clearAutomatically = true)
	@Query("update SeatEntity p set p.role = :role, p.status = 'active', p.updatedBy = :by, "
			+ "p.updatedAt = greatest(:now, p.createdAt) where p.project = :project and p.id = :id")
	int setRole(@Param("project") String project, @Param("id") long id, @Param("role") String role, @Param("by") String by,
			@Param("now") long now);

	@Modifying(flushAutomatically = true, clearAutomatically = true)
	@Query("update SeatEntity p set p.status = 'left', p.updatedBy = :by, p.updatedAt = greatest(:now, p.updatedAt) "
			+ "where p.project = :project and p.id = :id and p.status = 'active'")
	int leave(@Param("project") String project, @Param("id") long id, @Param("by") String by, @Param("now") long now);

	@Query(nativeQuery = true, value = """
			SELECT p.id, p.user_id, p.name, u.email, p.role, p.created_at FROM project_people p
			JOIN users u ON u.id = p.user_id WHERE p.project = :project AND p.status = 'active'
			ORDER BY FIELD(p.role, 'owner', 'approver', 'member'), p.name
			""")
	List<Object[]> findActiveRows(@Param("project") String project);

	@Query(nativeQuery = true, value = """
			SELECT pr.`key`, pr.label, pr.space_id, p.role, pr.closed_at IS NOT NULL FROM project_people p
			JOIN projects pr ON pr.`key` = p.project
			WHERE p.user_id = :userId AND p.status = 'active' AND (pr.closed_at IS NULL OR p.role = 'owner')
			ORDER BY pr.label, pr.`key`
			""")
	List<Object[]> findProjectRows(@Param("userId") long userId);

	long countByUserIdAndRoleAndCreatedAtGreaterThanEqual(long userId, String role, long since);

}

package garlic.member.repository;

import java.util.List;

import garlic.member.entity.InviteEntity;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

interface InviteJpaRepository extends JpaRepository<InviteEntity, Long> {

	String SELECT = "SELECT i.id, i.project, pr.label, i.email, i.role, i.name, i.status, i.created_by_user, "
			+ "u.name AS invited_by, i.created_at, i.expires_at FROM invites i "
			+ "JOIN projects pr ON pr.`key` = i.project LEFT JOIN users u ON u.id = i.created_by_user";

	@Query(nativeQuery = true, value = SELECT + " WHERE i.token_hash = :hash")
	List<Object[]> findRowsByHash(@Param("hash") String tokenHash);

	@Query(nativeQuery = true, value = SELECT + " WHERE i.project = :project AND i.id = :id")
	List<Object[]> findRowsById(@Param("project") String project, @Param("id") long id);

	@Query(nativeQuery = true,
			value = SELECT + " WHERE i.project = :project AND i.status = 'pending' AND i.expires_at > :now ORDER BY i.id")
	List<Object[]> findOpenRows(@Param("project") String project, @Param("now") long now);

	@Modifying(flushAutomatically = true, clearAutomatically = true)
	@Query("update InviteEntity i set i.status = 'expired', i.endedAt = greatest(i.expiresAt, i.createdAt) "
			+ "where i.project = :project and i.status = 'pending' and i.expiresAt <= :now")
	int expireOld(@Param("project") String project, @Param("now") long now);

	@Modifying(flushAutomatically = true, clearAutomatically = true)
	@Query("update InviteEntity i set i.status = 'accepted', i.endedAt = greatest(:now, i.createdAt), i.endedByUser = :userId "
			+ "where i.id = :id and i.status = 'pending' and i.expiresAt > :now")
	int accept(@Param("id") long id, @Param("userId") long userId, @Param("now") long now);

	@Modifying(flushAutomatically = true, clearAutomatically = true)
	@Query("update InviteEntity i set i.status = 'canceled', i.endedAt = greatest(:now, i.createdAt), i.endedByUser = :userId "
			+ "where i.project = :project and i.id = :id and i.status = 'pending'")
	int cancel(@Param("project") String project, @Param("id") long id, @Param("userId") long userId,
			@Param("now") long now);

	@Modifying(flushAutomatically = true, clearAutomatically = true)
	@Query("update InviteEntity i set i.status = 'canceled', i.endedAt = greatest(:now, i.createdAt), i.endedByUser = :userId "
			+ "where i.email = :email and i.status = 'pending'")
	int cancelSentTo(@Param("email") String email, @Param("userId") long userId, @Param("now") long now);

	@Modifying(flushAutomatically = true, clearAutomatically = true)
	@Query("update InviteEntity i set i.email = null where i.email = :email")
	int eraseEmail(@Param("email") String email);

	@Modifying(flushAutomatically = true, clearAutomatically = true)
	@Query("update InviteEntity i set i.email = null where i.endedByUser = :userId and i.status = 'accepted'")
	int eraseAcceptedEmail(@Param("userId") long userId);

}

package garlic.item.repository;

import java.util.List;
import java.util.Optional;

import garlic.item.entity.ItemEntity;
import garlic.item.entity.ItemHistoryEntity;
import garlic.item.entity.ItemRoleEntity;
import garlic.item.entity.ItemStatus;

import jakarta.persistence.LockModeType;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

interface ItemJpaRepository extends JpaRepository<ItemEntity, Long> {

	Optional<ItemEntity> findByIdAndProject(long id, String project);

	@Query("select i.id from ItemEntity i where i.project = :project and i.title = :title and i.status = '"
			+ ItemStatus.VALID + "'")
	Optional<Long> findValidIdWithTitle(@Param("project") String project, @Param("title") String title);

	@Query("select i.id from ItemEntity i where i.project = :project and i.replaces = :replaces and i.status = '"
			+ ItemStatus.VALID + "'")
	Optional<Long> findValidIdReplacing(@Param("project") String project, @Param("replaces") long replaces);

	@Query("select i.id from ItemEntity i where i.id in :ids and i.project = :project")
	List<Long> findExistingIds(@Param("project") String project, @Param("ids") List<Long> ids);

	@Query("select r from ItemRoleEntity r where r.itemId = :itemId and r.project = :project order by r.role")
	List<ItemRoleEntity> findRoles(@Param("itemId") long itemId, @Param("project") String project);

	@Query("select r from ItemRoleEntity r where r.itemId in :ids order by r.role")
	List<ItemRoleEntity> findRolesOf(@Param("ids") List<Long> ids);

	@Modifying(flushAutomatically = true, clearAutomatically = true)
	@Query("delete from ItemRoleEntity r where r.itemId = :itemId and r.project = :project")
	int deleteRoles(@Param("itemId") long itemId, @Param("project") String project);

	@Query("select h from ItemHistoryEntity h where h.itemId = :itemId order by h.id")
	List<ItemHistoryEntity> findHistory(@Param("itemId") long itemId);

	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("select i.status from ItemEntity i where i.id = :id and i.project = :project")
	Optional<String> lockStatus(@Param("id") long id, @Param("project") String project);

	@Modifying(flushAutomatically = true, clearAutomatically = true)
	@Query("update ItemEntity i set i.status = '" + ItemStatus.RETIRED + "', i.replacedBy = :replacedBy, "
			+ "i.updatedAt = greatest(:now, i.updatedAt + 1), i.updatedBy = :by, i.updatedVia = 'agent' "
			+ "where i.id = :id and i.project = :project and i.status in ('" + ItemStatus.VALID + "', '"
			+ ItemStatus.REVIEW + "') and i.replacedBy is null "
			+ "and i.id <> :replacedBy")
	int retireByAgent(@Param("project") String project, @Param("id") long id, @Param("replacedBy") long replacedBy,
			@Param("by") String by, @Param("now") long now);

	@Modifying(flushAutomatically = true, clearAutomatically = true)
	@Query("update ItemEntity i set i.status = '" + ItemStatus.RETIRED
			+ "', i.updatedAt = greatest(:now, i.updatedAt + 1), i.updatedBy = :by, "
			+ "i.updatedVia = 'human' where i.id = :id and i.project = :project and i.status in ('" + ItemStatus.VALID
			+ "', '" + ItemStatus.REVIEW + "') "
			+ "and i.updatedAt = :readAt")
	int retireByHuman(@Param("project") String project, @Param("id") long id, @Param("readAt") long readAt,
			@Param("by") String by, @Param("now") long now);

	@Modifying(flushAutomatically = true, clearAutomatically = true)
	@Query("update ItemEntity i set i.status = '" + ItemStatus.VALID + "', i.approvedBy = :by, i.approvedAt = :now, "
			+ "i.updatedAt = greatest(:now, i.updatedAt + 1), i.updatedBy = :by, i.updatedVia = 'human' "
			+ "where i.id = :id and i.project = :project and i.status = '" + ItemStatus.REVIEW
			+ "' and i.updatedAt = :readAt")
	int approve(@Param("project") String project, @Param("id") long id, @Param("readAt") long readAt,
			@Param("by") String by, @Param("now") long now);

	@Modifying(flushAutomatically = true, clearAutomatically = true)
	@Query("update ItemEntity i set i.status = '" + ItemStatus.RETIRED + "', i.replacedBy = :replacedBy, "
			+ "i.updatedAt = greatest(:now, i.updatedAt + 1), i.updatedBy = :by, i.updatedVia = 'human' "
			+ "where i.id = :id and i.project = :project and i.status = '" + ItemStatus.VALID
			+ "' and i.replacedBy is null "
			+ "and i.id <> :replacedBy")
	int retireForReplacement(@Param("project") String project, @Param("id") long id,
			@Param("replacedBy") long replacedBy, @Param("by") String by, @Param("now") long now);

	@Modifying(flushAutomatically = true, clearAutomatically = true)
	@Query("update ItemEntity i set i.status = '" + ItemStatus.RETIRED
			+ "', i.updatedAt = greatest(:now, i.updatedAt + 1), i.updatedBy = :by, "
			+ "i.updatedVia = 'human' where i.id = :id and i.project = :project and i.status = '" + ItemStatus.REVIEW
			+ "' "
			+ "and i.updatedAt = :readAt")
	int reject(@Param("project") String project, @Param("id") long id, @Param("readAt") long readAt,
			@Param("by") String by, @Param("now") long now);

	@Modifying(flushAutomatically = true, clearAutomatically = true)
	@Query("update ItemEntity i set i.title = :title, i.summary = :summary, i.updatedAt = greatest(:now, i.updatedAt + 1), "
			+ "i.updatedBy = :by, i.updatedVia = 'human' where i.id = :id and i.project = :project "
			+ "and i.status = '" + ItemStatus.REVIEW + "' and i.updatedAt = :readAt")
	int edit(@Param("project") String project, @Param("id") long id, @Param("readAt") long readAt,
			@Param("title") String title, @Param("summary") String summary, @Param("by") String by,
			@Param("now") long now);

	@Modifying(flushAutomatically = true, clearAutomatically = true)
	@Query("update ItemEntity i set i.guardKind = :kind, i.guardCheck = :check, i.updatedAt = greatest(:now, i.updatedAt + 1), "
			+ "i.updatedBy = :by, i.updatedVia = 'human' where i.id = :id and i.project = :project "
			+ "and i.status = '" + ItemStatus.VALID + "' and i.approvedBy is not null and i.updatedAt = :readAt")
	int setGuard(@Param("project") String project, @Param("id") long id, @Param("readAt") long readAt,
			@Param("kind") String kind, @Param("check") String check, @Param("by") String by, @Param("now") long now);

	long countByProjectAndCreatedAtGreaterThanEqual(String project, long since);

}

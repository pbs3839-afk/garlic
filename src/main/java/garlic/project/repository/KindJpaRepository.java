package garlic.project.repository;

import java.util.List;
import java.util.Optional;

import garlic.project.entity.KindEntity;
import garlic.project.entity.SettingKey;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

interface KindJpaRepository extends JpaRepository<KindEntity, SettingKey> {

	List<KindEntity> findByProjectOrderByCode(String project);

	List<KindEntity> findByProjectAndActiveTrueOrderByCode(String project);

	List<KindEntity> findByProjectAndSettingTrueAndActiveTrueOrderByCode(String project);

	Optional<KindEntity> findByProjectAndCode(String project, String code);

	Optional<KindEntity> findByProjectAndCodeAndActiveTrue(String project, String code);

	@Modifying(flushAutomatically = true, clearAutomatically = true)
	@Query("update KindEntity k set k.label = :label, k.needsApproval = :needsApproval, k.needsReason = :needsReason, "
			+ "k.active = :active, k.updatedBy = :by, k.updatedAt = :now where k.project = :project and k.code = :code")
	int change(@Param("project") String project, @Param("code") String code, @Param("label") String label,
			@Param("needsApproval") boolean needsApproval, @Param("needsReason") boolean needsReason,
			@Param("active") boolean active, @Param("by") String by, @Param("now") long now);

}

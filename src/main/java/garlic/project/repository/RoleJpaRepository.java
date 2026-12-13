package garlic.project.repository;

import java.util.List;

import garlic.project.entity.RoleEntity;
import garlic.project.entity.SettingKey;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

interface RoleJpaRepository extends JpaRepository<RoleEntity, SettingKey> {

	List<RoleEntity> findByProjectOrderByCode(String project);

	List<RoleEntity> findByProjectAndActiveTrueOrderByCode(String project);

	List<RoleEntity> findByProjectAndForAllTrueOrderByCode(String project);

	@Modifying(flushAutomatically = true, clearAutomatically = true)
	@Query("update RoleEntity r set r.label = :label, r.active = :active, r.forAll = :forAll, r.suggestSkills = :suggestSkills, r.updatedBy = :by, "
			+ "r.updatedAt = :now where r.project = :project and r.code = :code")
	int change(@Param("project") String project, @Param("code") String code, @Param("label") String label,
			@Param("active") boolean active, @Param("forAll") boolean forAll,
			@Param("suggestSkills") boolean suggestSkills, @Param("by") String by,
			@Param("now") long now);

}

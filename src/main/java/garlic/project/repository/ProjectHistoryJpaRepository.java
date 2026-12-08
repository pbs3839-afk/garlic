package garlic.project.repository;

import java.util.List;

import garlic.project.entity.ProjectHistoryEntity;

import org.springframework.data.jpa.repository.JpaRepository;

interface ProjectHistoryJpaRepository extends JpaRepository<ProjectHistoryEntity, Long> {

	List<ProjectHistoryEntity> findByProjectOrderById(String project);

}

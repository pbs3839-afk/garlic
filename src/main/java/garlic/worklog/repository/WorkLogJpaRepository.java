package garlic.worklog.repository;

import garlic.worklog.entity.WorkLogEntity;

import org.springframework.data.jpa.repository.JpaRepository;

interface WorkLogJpaRepository extends JpaRepository<WorkLogEntity, Long> {

	long countByProjectAndCreatedAtGreaterThanEqual(String project, long since);

}

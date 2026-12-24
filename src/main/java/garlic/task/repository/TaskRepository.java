package garlic.task.repository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import garlic.task.dto.TaskClaimDto;
import garlic.task.dto.TaskDeployLinkDto;
import garlic.task.dto.TaskDto;
import garlic.task.dto.TaskLogDto;
import garlic.task.dto.TaskStaleDto;
import garlic.task.entity.TaskEntity;
import garlic.task.entity.TaskStatus;

import jakarta.persistence.EntityManager;

import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
public class TaskRepository {

	public static final String HISTORY = "INSERT INTO task_history(task_id, `change`, changed_by, snapshot, changed_at) "
			+ "SELECT id, ?, updated_by, JSON_OBJECT('title', title, 'body', body, 'role', role, 'start_on', start_on, 'due_on', due_on, "
			+ "'status', status, 'assignee', assignee), updated_at FROM tasks WHERE id = ?";

	private final TaskJpaRepository tasks;

	private final EntityManager entities;

	TaskRepository(TaskJpaRepository tasks, EntityManager entities) {
		this.tasks = tasks;
		this.entities = entities;
	}

	private static long number(Object value) {
		return ((Number) value).longValue();
	}

	@Transactional(readOnly = true)
	public Optional<TaskDto> find(String project, long id) {
		return this.tasks.findByProjectAndId(project, id).map(TaskEntity::toTask);
	}

	@Transactional
	public Optional<TaskDto> findForShare(String project, long id) {
		return this.tasks.findForShare(project, id).map(TaskEntity::toTask);
	}

	@Transactional(readOnly = true)
	public List<TaskDto> list(String project, List<String> statuses, TaskPeople people, int limit) {
		List<String> wanted = statuses.isEmpty() ? List.of(TaskStatus.OPEN, TaskStatus.TAKEN) : statuses;
		List<String> names = people.names().isEmpty() ? List.of("") : people.names();
		return this.tasks.findList(project, wanted, people.anyone(), names, people.unassigned(), Limit.of(limit))
			.stream()
			.map(TaskEntity::toTask)
			.toList();
	}

	/** {@link #list}와 같은 조건에 맞는 할 일의 수. 한도에 잘린 목록의 전체 수를 알릴 때 쓴다. */
	@Transactional(readOnly = true)
	public int countList(String project, List<String> statuses, TaskPeople people) {
		List<String> wanted = statuses.isEmpty() ? List.of(TaskStatus.OPEN, TaskStatus.TAKEN) : statuses;
		List<String> names = people.names().isEmpty() ? List.of("") : people.names();
		return (int) this.tasks.countList(project, wanted, people.anyone(), names, people.unassigned());
	}

	@Transactional(readOnly = true)
	public List<String> takenAssignees(String project) {
		return this.tasks.findTakenAssignees(project);
	}

	@Transactional(readOnly = true)
	public List<TaskDto> takenBy(String project, String assignee) {
		return this.tasks.findByProjectAndAssigneeAndStatusOrderByTakenAtDescIdDesc(project, assignee, TaskStatus.TAKEN)
			.stream()
			.map(TaskEntity::toTask)
			.toList();
	}

	@Transactional(readOnly = true)
	public List<TaskDto> openForRole(String project, String role, int limit) {
		return this.tasks.findByProjectAndRoleAndStatusOrderById(project, role, TaskStatus.OPEN, Limit.of(limit)).stream()
			.map(TaskEntity::toTask)
			.toList();
	}

	@Transactional(readOnly = true)
	public int countOpenForRole(String project, String role) {
		return (int) this.tasks.countByProjectAndRoleAndStatus(project, role, TaskStatus.OPEN);
	}

	@Transactional
	public long insert(String project, String title, String body, String role, LocalDate startOn, LocalDate dueOn, String by,
			String via, String tool, long now) {
		long id = this.tasks.saveAndFlush(new TaskEntity(project, title, body, role, startOn, dueOn, by, via, tool, now)).id();
		history(id, "create");
		return id;
	}

	@Transactional
	public int take(String project, long id, String assignee, String tool, long readAt, long now) {
		return written(this.tasks.take(project, id, assignee, tool, readAt, now, Math.max(now, readAt + 1)), id, "take");
	}

	@Transactional
	public int release(String project, long id, String by, long readAt, long now) {
		return written(this.tasks.release(project, id, by, readAt, Math.max(now, readAt + 1)), id, "release");
	}

	@Transactional
	public int dates(String project, long id, LocalDate startOn, LocalDate dueOn, String by, long readAt, long now) {
		return written(this.tasks.dates(project, id, startOn, dueOn, by, readAt, Math.max(now, readAt + 1)), id, "edit");
	}

	@Transactional
	public int close(String project, long id, String status, String by, long readAt, long now) {
		int changed = this.tasks.close(project, id, status, List.of(TaskStatus.OPEN, TaskStatus.TAKEN), by, readAt, Math.max(now, readAt + 1));
		return written(changed, id, TaskStatus.DROPPED.equals(status) ? "drop" : "done");
	}

	@Transactional(readOnly = true)
	public List<TaskDeployLinkDto> takenWithPrs(String project) {
		return this.tasks.findTakenWithPrs(project).stream()
			.map(r -> new TaskDeployLinkDto(number(r[0]), number(r[1]), (String) r[2]))
			.toList();
	}

	/** 모든 프로젝트에서 cutoff 뒤로 신호가 없는 맡은 일. 신호는 그 일의 작업 기록과 작업 중 표시다. */
	@Transactional(readOnly = true)
	public List<TaskStaleDto> staleTaken(long cutoff) {
		return this.tasks.findStaleTaken(cutoff).stream()
			.map(r -> new TaskStaleDto((String) r[0], number(r[1]), number(r[2])))
			.toList();
	}

	@Transactional
	public int closeByDeploy(String project, long id, String by, long readAt, long now) {
		int changed = this.tasks.close(project, id, TaskStatus.DONE, List.of(TaskStatus.TAKEN), by, readAt, Math.max(now, readAt + 1));
		return written(changed, id, "done");
	}

	@Transactional(readOnly = true)
	public List<TaskClaimDto> liveClaims(String project, long now) {
		return this.tasks.findLiveClaims(project, now).stream()
			.map(r -> new TaskClaimDto(number(r[0]), number(r[1]), (String) r[2], (String) r[3], (String) r[4],
					(String) r[5], this.tasks.findClaimAreas(number(r[0])), number(r[6])))
			.toList();
	}

	@Transactional(readOnly = true)
	public List<TaskLogDto> logs(String project, List<Long> taskIds, int limit) {
		if (taskIds.isEmpty()) {
			return List.of();
		}
		return this.tasks.findLogs(project, taskIds, limit).stream()
			.map(r -> new TaskLogDto(number(r[0]), number(r[1]), (String) r[2], (String) r[3], (String) r[4],
					(String) r[5], number(r[6])))
			.toList();
	}

	private int written(int changed, long id, String change) {
		if (changed > 0) {
			history(id, change);
		}
		return changed;
	}

	private void history(long id, String change) {
		this.entities.createNativeQuery(HISTORY).setParameter(1, change).setParameter(2, id).executeUpdate();
	}

	@Transactional(readOnly = true)
	public long countCreatedSince(String project, long since) {
		return this.tasks.countByProjectAndCreatedAtGreaterThanEqual(project, since);
	}

}

package garlic.task.service;

import java.time.Clock;
import java.util.List;
import java.util.Optional;

import garlic.member.dto.SeatDto;
import garlic.member.repository.SeatRepository;
import garlic.project.repository.ProjectRepository;
import garlic.task.dto.TaskDto;
import garlic.task.entity.TaskStatus;
import garlic.task.repository.TaskRepository;

import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 할 일 맡기의 규칙. 화면({@link TaskService})과 take_task 도구가 같이 쓴다. 받지 않는 까닭은 {@link Problem}으로 던지고, 문장은
 * 읽는 쪽(사람, 에이전트)에 맞게 부르는 쪽이 적는다.
 */
@Service
public class TakeTaskService {

	/** 맡은 할 일(맡기 전에 읽은 값). already는 전부터 내 주인이 맡고 있었다는 뜻이다. */
	public record Taken(TaskDto task, boolean already) {
	}

	/** 받지 않는 까닭. */
	public enum Problem {

		/** 부른 에이전트의 역할이 없거나 꺼져 있다(known). */
		UNKNOWN_AGENT_ROLE,
		/** 할 일 번호를 적지 않았다. */
		NO_ID,
		/** 이 프로젝트에 없는 번호다. */
		NOT_FOUND,
		/** 끝났거나 취소한 일이다(task). */
		CLOSED,
		/** 이미 누가 맡았다(task). */
		TAKEN,
		/** 파트를 정하지 않아 에이전트가 가져갈 수 없다(task). */
		NO_ROLE,
		/** 부른 에이전트의 파트가 아니다(task). */
		OTHER_ROLE,
		/** 에이전트의 주인이 이 프로젝트에 들어온 사람이 아니다. */
		NOT_SEATED,
		/** 읽은 뒤에 다른 사람이 바꿨다. */
		CHANGED

	}

	public static final class Refused extends RuntimeException {

		private final Problem problem;

		private final transient TaskDto task;

		private final transient List<String> known;

		Refused(Problem problem, TaskDto task, List<String> known) {
			super(problem.name());
			this.problem = problem;
			this.task = task;
			this.known = known;
		}

		public Problem problem() {
			return this.problem;
		}

		/** 거절한 할 일. {@link Problem}에 task라고 적은 것에만 있다. */
		public TaskDto task() {
			return this.task;
		}

		/** 이 프로젝트에서 쓰는 역할. {@link Problem#UNKNOWN_AGENT_ROLE}에만 있다. */
		public List<String> known() {
			return this.known;
		}

	}

	private final TaskRepository tasks;

	private final SeatRepository people;

	private final ProjectRepository settings;

	private final TransactionTemplate transaction;

	private final Clock clock;

	public TakeTaskService(TaskRepository tasks, SeatRepository people, ProjectRepository settings, TransactionTemplate transaction,
			Clock clock) {
		this.tasks = tasks;
		this.people = people;
		this.settings = settings;
		this.transaction = transaction;
		this.clock = clock;
	}

	/**
	 * 사람이 화면에서 맡는다. 파트가 달라도 되고, 이미 내가 맡은 일도 거절한다. 자리 확인과 같은 트랜잭션 안에서 부른다.
	 *
	 * @param readAt 화면이 읽은 할 일의 updatedAt
	 * @throws Refused 맡을 수 없을 때
	 */
	public void byPerson(String project, String person, long id, long readAt) {
		TaskDto task = find(project, id);
		requireFree(task);
		if (task.updatedAt() != readAt || !write(project, task, person, null)) {
			throw refused(Problem.CHANGED);
		}
	}

	/**
	 * 에이전트가 가져간다. 자기 파트의 일만 되고, 이미 주인이 맡은 일이면 성공으로 답한다.
	 *
	 * @throws Refused 맡을 수 없을 때
	 */
	public Taken byAgent(String project, String owner, String tool, String agentRole, Long id) {
		List<String> known = this.settings.roleKeys(project);
		if (!known.contains(agentRole)) {
			throw new Refused(Problem.UNKNOWN_AGENT_ROLE, null, known);
		}
		if (id == null) {
			throw refused(Problem.NO_ID);
		}
		TaskDto task = find(project, id);
		if (takenBy(owner, task)) {
			return new Taken(task, true);
		}
		requireFree(task);
		if (task.role() == null) {
			throw new Refused(Problem.NO_ROLE, task, null);
		}
		if (!task.role().equals(agentRole)) {
			throw new Refused(Problem.OTHER_ROLE, task, null);
		}
		if (this.people.seatByName(project, owner).filter(SeatDto::active).isEmpty()) {
			throw refused(Problem.NOT_SEATED);
		}
		if (!write(project, task, owner, tool)) {
			// 같은 주인의 에이전트가 동시에 불렀으면 다른 쪽이 먼저 가져간 것이다. 결과는 같으니 성공으로 답한다.
			Optional<TaskDto> current = this.tasks.find(project, task.id()).filter(now -> takenBy(owner, now));
			return new Taken(current.orElseThrow(() -> refused(Problem.CHANGED)), true);
		}
		return new Taken(task, false);
	}

	private TaskDto find(String project, long id) {
		return this.tasks.find(project, id).orElseThrow(() -> refused(Problem.NOT_FOUND));
	}

	/** 끝나지 않았고 아무도 맡지 않은 일인지 본다. */
	private static void requireFree(TaskDto task) {
		if (task.closed()) {
			throw new Refused(Problem.CLOSED, task, null);
		}
		if (TaskStatus.TAKEN.equals(task.status())) {
			throw new Refused(Problem.TAKEN, task, null);
		}
	}

	private static boolean takenBy(String person, TaskDto task) {
		return TaskStatus.TAKEN.equals(task.status()) && person.equals(task.assignee());
	}

	/** 읽은 updatedAt을 조건으로 걸어, 동시에 맡으면 한 사람만 된다. */
	private boolean write(String project, TaskDto task, String person, String tool) {
		return this.transaction.execute(
				tx -> this.tasks.take(project, task.id(), person, tool, task.updatedAt(), this.clock.millis())) > 0;
	}

	private static Refused refused(Problem problem) {
		return new Refused(problem, null, null);
	}

}

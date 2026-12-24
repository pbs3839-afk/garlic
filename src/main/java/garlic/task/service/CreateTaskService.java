package garlic.task.service;

import java.time.Clock;
import java.util.List;

import garlic.common.DailyLimits;
import garlic.common.Inputs;
import garlic.common.Secrets;
import garlic.item.service.ItemRules;
import garlic.member.dto.SeatDto;
import garlic.member.repository.SeatRepository;
import garlic.project.repository.ProjectRepository;
import garlic.task.repository.TaskRepository;

import org.springframework.stereotype.Service;

/**
 * 할 일 만들기의 규칙. 화면({@link TaskService})과 create_task 도구가 같이 쓴다. 받지 않는 까닭은 {@link Problem}으로 던지고, 문장은
 * 읽는 쪽(사람, 에이전트)에 맞게 부르는 쪽이 적는다.
 */
@Service
public class CreateTaskService {

	public static final int BODY_MAX = 4000;

	/** 글은 부르는 쪽이 앞뒤 빈칸을 떼어 준다. 날짜는 2026-12-01 모양의 글이고 비워도 된다(null). */
	public record Request(String title, String body, String role, String startOn, String dueOn) {
	}

	public record Created(long id, TaskDates dates) {
	}

	/** 받지 않는 까닭. */
	public enum Problem {

		/** 부른 에이전트의 역할이 없거나 꺼져 있다(known). */
		UNKNOWN_AGENT_ROLE,
		/** 맡길 파트가 없거나 꺼져 있다(known). */
		UNKNOWN_ROLE,
		/** 에이전트의 주인이 승인자나 프로젝트 주인이 아니다. */
		NOT_APPROVER,
		/** 제목이 비었거나 길다. */
		TITLE,
		/** 설명이 길다. */
		BODY,
		/** 비밀 값처럼 보이는 글이 있다. */
		SECRET

	}

	public static final class Refused extends RuntimeException {

		private final Problem problem;

		private final transient List<String> known;

		Refused(Problem problem, List<String> known) {
			super(problem.name());
			this.problem = problem;
			this.known = known;
		}

		public Problem problem() {
			return this.problem;
		}

		/** 이 프로젝트에서 쓰는 역할. 역할이 틀렸을 때만 있다. */
		public List<String> known() {
			return this.known;
		}

	}

	private final TaskRepository tasks;

	private final SeatRepository people;

	private final ProjectRepository settings;

	private final Clock clock;

	private final DailyLimits limits;

	public CreateTaskService(TaskRepository tasks, SeatRepository people, ProjectRepository settings, Clock clock, DailyLimits limits) {
		this.tasks = tasks;
		this.people = people;
		this.settings = settings;
		this.clock = clock;
		this.limits = limits;
	}

	/**
	 * 사람이 화면에서 만든다. 팀원이면 누구나 만들고 파트는 비워도 된다.
	 *
	 * @throws Refused 규칙에 맞지 않을 때
	 * @throws TaskDates.Invalid 날짜가 틀렸을 때
	 */
	public Created byPerson(String project, String person, Request request) {
		TaskDates dates = check(request, this.settings.roleKeys(project));
		this.limits.forPerson(DailyLimits.Kind.TASKS, since -> this.tasks.countCreatedSince(project, since));
		return insert(project, person, "human", null, request, dates);
	}

	/**
	 * 에이전트가 만든다. 주인이 승인자나 프로젝트 주인이어야 하고 파트를 꼭 정한다.
	 *
	 * @throws Refused 규칙에 맞지 않을 때
	 * @throws TaskDates.Invalid 날짜가 틀렸을 때
	 */
	public Created byAgent(String project, String owner, String tool, String agentRole, Request request) {
		List<String> known = this.settings.roleKeys(project);
		if (!known.contains(agentRole)) {
			throw new Refused(Problem.UNKNOWN_AGENT_ROLE, known);
		}
		if (!known.contains(request.role())) {
			throw new Refused(Problem.UNKNOWN_ROLE, known);
		}
		if (this.people.seatByName(project, owner).filter(SeatDto::active).filter(SeatDto::approves).isEmpty()) {
			throw new Refused(Problem.NOT_APPROVER, null);
		}
		TaskDates dates = check(request, known);
		this.limits.forAgent(DailyLimits.Kind.TASKS, since -> this.tasks.countCreatedSince(project, since));
		return insert(project, owner, "agent", tool, request, dates);
	}

	/** 길이, 날짜, 파트, 비밀 값을 확인한다. */
	private static TaskDates check(Request request, List<String> known) {
		if (request.title().isEmpty() || Inputs.length(request.title()) > ItemRules.TITLE_MAX) {
			throw new Refused(Problem.TITLE, null);
		}
		if (Inputs.length(request.body()) > BODY_MAX) {
			throw new Refused(Problem.BODY, null);
		}
		TaskDates dates = TaskDates.parse(request.startOn(), request.dueOn());
		if (request.role() != null && !known.contains(request.role())) {
			throw new Refused(Problem.UNKNOWN_ROLE, known);
		}
		if (Secrets.looksLikeSecret(request.title(), request.body())) {
			throw new Refused(Problem.SECRET, null);
		}
		return dates;
	}

	private Created insert(String project, String by, String via, String tool, Request request, TaskDates dates) {
		long id = this.tasks.insert(project, request.title(), request.body(), request.role(), dates.startOn(), dates.dueOn(), by,
				via, tool, this.clock.millis());
		return new Created(id, dates);
	}

}

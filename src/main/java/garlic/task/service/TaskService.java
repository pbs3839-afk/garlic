package garlic.task.service;

import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import garlic.common.ApiError;
import garlic.common.DailyLimits;
import garlic.common.Inputs;
import garlic.common.Secrets;
import garlic.item.service.ItemRules;
import garlic.login.dto.SignedIn;
import garlic.member.dto.PersonDto;
import garlic.member.dto.SeatDto;
import garlic.member.repository.SeatRepository;
import garlic.project.repository.ProjectRepository;
import garlic.task.dto.TaskChangeRequest;
import garlic.task.dto.TaskClaimDto;
import garlic.task.dto.TaskClaimResponse;
import garlic.task.dto.TaskCreateRequest;
import garlic.task.dto.TaskDatesRequest;
import garlic.task.dto.TaskDto;
import garlic.task.dto.TaskListResponse;
import garlic.task.dto.TaskLogDto;
import garlic.task.dto.TaskLogResponse;
import garlic.task.dto.TaskResponse;
import garlic.task.entity.TaskStatus;
import garlic.task.repository.TaskPeople;
import garlic.task.repository.TaskRepository;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class TaskService {

	private static final Logger log = LoggerFactory.getLogger(TaskService.class);

	static final int BODY_MAX = 4000;

	static final int LIST_MAX = 100;

	static final int LOGS_PER_TASK = 3;

	static final int PEOPLE_MAX = 50;

	private static final List<String> STATUSES = List.of(TaskStatus.OPEN, TaskStatus.TAKEN, TaskStatus.DONE, TaskStatus.DROPPED);

	private final SeatRepository people;

	private final TaskRepository tasks;

	private final ProjectRepository settings;

	private final TransactionTemplate transaction;

	private final Clock clock;

	private final DailyLimits limits;

	public TaskService(SeatRepository people, TaskRepository tasks, ProjectRepository settings, TransactionTemplate transaction, Clock clock, DailyLimits limits) {
		this.limits = limits;
		this.people = people;
		this.tasks = tasks;
		this.settings = settings;
		this.transaction = transaction;
		this.clock = clock;
	}

	public TaskListResponse list(SignedIn me, String key, String status, List<String> assignees, boolean unassigned) {
		SeatDto seat = seat(key, me);
		List<String> statuses = new ArrayList<>();
		if (status != null && !status.isBlank()) {
			for (String one : status.split(",")) {
				String s = one.trim();
				if (!STATUSES.contains(s)) {
					throw ApiError.invalid("status는 " + String.join(", ", STATUSES) + " 가운데서 골라 주세요. 쉼표로 여럿을 적을 수 있어요.");
				}
				if (!statuses.contains(s)) {
					statuses.add(s);
				}
			}
		}
		List<String> names = new ArrayList<>();
		for (String name : assignees == null ? List.<String>of() : assignees) {
			String n = Inputs.text(name);
			if (!n.isEmpty() && !names.contains(n)) {
				names.add(n);
			}
		}
		if (names.size() > PEOPLE_MAX) {
			throw ApiError.invalid("담당자는 한 번에 " + PEOPLE_MAX + "명까지 골라 주세요.");
		}
		List<String> people = new ArrayList<>(this.people.active(key).stream().map(PersonDto::name).toList());
		this.tasks.takenAssignees(key).stream().filter(name -> !people.contains(name)).forEach(people::add);
		List<TaskDto> found = this.tasks.list(key, statuses, new TaskPeople(names, unassigned), LIST_MAX);
		return new TaskListResponse(seat.name(), seat.approves(), people, views(key, found));
	}

	public TaskResponse create(SignedIn me, String key, TaskCreateRequest request) {
		SeatDto seat = seat(key, me);
		String title = Inputs.text(request.title());
		String body = Inputs.text(request.body());
		String role = Inputs.optional(request.role());
		TaskDates dates = dates(request.startOn(), request.dueOn());
		if (title.isEmpty() || Inputs.length(title) > ItemRules.TITLE_MAX) {
			throw ApiError.invalid("제목은 1~" + ItemRules.TITLE_MAX + "자예요. 무엇을 할지 한 줄로 적어 주세요.");
		}
		if (Inputs.length(body) > BODY_MAX) {
			throw ApiError.invalid("설명은 " + BODY_MAX + "자까지예요. 길면 문서에 적고 위치만 남겨 주세요.");
		}
		if (role != null && !this.settings.roleKeys(key).contains(role)) {
			throw ApiError.invalid("이 프로젝트에 없거나 꺼 둔 파트예요(" + role + "). 파트를 다시 골라 주세요.");
		}
		if (Secrets.looksLikeSecret(title, body)) {
			throw new ApiError(HttpStatus.BAD_REQUEST, "secret", "비밀 값처럼 보이는 것이 있어요. 토큰과 비밀번호는 적지 말고 지운 뒤 다시 해 주세요.");
		}
		this.limits.forPerson(DailyLimits.Kind.TASKS, since -> this.tasks.countCreatedSince(key, since));
		long id = this.tasks.insert(key, title, body, role, dates.startOn(), dates.dueOn(), seat.name(), "human", null, this.clock.millis());
		log.info("할 일 만듦: 프로젝트={} 할 일={} 사람={}", key, id, me.userId());
		return view(key, id);
	}

	public TaskResponse take(SignedIn me, String key, long id, TaskChangeRequest request) {
		long readAt = readAt(request);
		this.transaction.executeWithoutResult(tx -> {
			SeatDto seat = seat(key, me);
			TaskDto task = task(key, id);
			if (TaskStatus.TAKEN.equals(task.status())) {
				String who = task.assignee().equals(seat.name()) ? "이미 내가 맡은 일이에요." : "이미 다른 사람이 맡은 일이에요(담당 " + task.assignee() + ").";
				throw ApiError.conflict("taken", who + " 넘겨받으려면 담당자에게 내려놓아 달라고 하거나 주인, 승인자에게 담당을 풀어 달라고 말해 주세요.");
			}
			requireOpen(task);
			requireSame(task, readAt);
			if (this.tasks.take(key, id, seat.name(), null, readAt, this.clock.millis()) == 0) {
				throw changed();
			}
		});
		return view(key, id);
	}

	public TaskResponse release(SignedIn me, String key, long id, TaskChangeRequest request) {
		long readAt = readAt(request);
		this.transaction.executeWithoutResult(tx -> {
			SeatDto seat = seat(key, me);
			TaskDto task = task(key, id);
			requireOpen(task);
			if (!TaskStatus.TAKEN.equals(task.status())) {
				throw ApiError.conflict("not_taken", "아무도 맡지 않은 일이에요. 목록을 다시 불러 주세요.");
			}
			if (!task.assignee().equals(seat.name()) && !seat.approves()) {
				throw ApiError.forbidden("not_yours", "남이 맡은 일은 담당자나 주인, 승인자만 내려놓을 수 있어요. 담당자(" + task.assignee() + ")에게 말해 주세요.");
			}
			requireSame(task, readAt);
			if (this.tasks.release(key, id, seat.name(), readAt, this.clock.millis()) == 0) {
				throw changed();
			}
		});
		return view(key, id);
	}

	public TaskResponse dates(SignedIn me, String key, long id, TaskDatesRequest request) {
		if (request.updatedAt() == null) {
			throw ApiError.invalid("updatedAt이 없어요. 목록을 다시 불러온 뒤에 해 주세요.");
		}
		long readAt = request.updatedAt();
		TaskDates dates = dates(request.startOn(), request.dueOn());
		this.transaction.executeWithoutResult(tx -> {
			SeatDto seat = seat(key, me);
			TaskDto task = task(key, id);
			requireOpen(task);
			requireMineOrManager(seat, task, "날짜 고치기");
			requireSame(task, readAt);
			if (this.tasks.dates(key, id, dates.startOn(), dates.dueOn(), seat.name(), readAt, this.clock.millis()) == 0) {
				throw changed();
			}
		});
		return view(key, id);
	}

	public TaskResponse done(SignedIn me, String key, long id, TaskChangeRequest request) {
		return close(me, key, id, request, TaskStatus.DONE);
	}

	public TaskResponse drop(SignedIn me, String key, long id, TaskChangeRequest request) {
		return close(me, key, id, request, TaskStatus.DROPPED);
	}

	private TaskResponse close(SignedIn me, String key, long id, TaskChangeRequest request, String status) {
		long readAt = readAt(request);
		this.transaction.executeWithoutResult(tx -> {
			SeatDto seat = seat(key, me);
			TaskDto task = task(key, id);
			requireOpen(task);
			requireMineOrManager(seat, task, "끝내기와 취소");
			requireSame(task, readAt);
			if (this.tasks.close(key, id, status, seat.name(), readAt, this.clock.millis()) == 0) {
				throw changed();
			}
		});
		log.info("할 일 닫음: 프로젝트={} 할 일={} 상태={} 사람={}", key, id, status, me.userId());
		return view(key, id);
	}

	private TaskResponse view(String key, long id) {
		return views(key, List.of(task(key, id))).get(0);
	}

	private List<TaskResponse> views(String key, List<TaskDto> list) {
		long now = this.clock.millis();
		Map<Long, List<TaskClaimResponse>> claims = new HashMap<>();
		for (TaskClaimDto c : this.tasks.liveClaims(key, now)) {
			claims.computeIfAbsent(c.taskId(), k -> new ArrayList<>())
				.add(new TaskClaimResponse(c.id(), c.owner(), c.role(), c.tool(), c.branch(), c.areas(), c.expiresAt()));
		}
		Map<Long, List<TaskLogResponse>> logs = new HashMap<>();
		for (TaskLogDto l : this.tasks.logs(key, list.stream().map(TaskDto::id).toList(), LOGS_PER_TASK)) {
			logs.computeIfAbsent(l.taskId(), k -> new ArrayList<>())
				.add(new TaskLogResponse(l.id(), l.author(), l.agentRole(), l.tool(), l.summary(), l.createdAt()));
		}
		return list.stream()
			.map(t -> new TaskResponse(t.id(), t.title(), t.body(), t.role(), text(t.startOn()), text(t.dueOn()),
					t.status(), t.assignee(), t.takenAt(), t.takenTool(), t.createdBy(), t.createdVia(), t.createdTool(),
					t.createdAt(), t.updatedAt(), t.closedBy(), t.closedAt(), claims.getOrDefault(t.id(), List.of()), logs.getOrDefault(t.id(), List.of())))
			.toList();
	}

	private static String text(LocalDate date) {
		return date == null ? null : date.toString();
	}

	private TaskDto task(String key, long id) {
		return this.tasks.find(key, id).orElseThrow(() -> ApiError.notFound("이 프로젝트에 없는 할 일이에요. 목록을 다시 불러 주세요."));
	}

	private SeatDto seat(String key, SignedIn me) {
		return this.people.seat(key, me.userId())
			.filter(SeatDto::active)
			.orElseThrow(() -> ApiError.notFound("없는 프로젝트이거나 들어갈 수 없는 프로젝트예요. 주소의 키를 확인하거나 주인에게 초대를 받아 주세요."));
	}

	private static long readAt(TaskChangeRequest request) {
		if (request.updatedAt() == null) {
			throw ApiError.invalid("updatedAt이 없어요. 목록을 다시 불러온 뒤에 해 주세요.");
		}
		return request.updatedAt();
	}

	private static void requireOpen(TaskDto task) {
		if (task.closed()) {
			String what = TaskStatus.DONE.equals(task.status()) ? "끝낸" : "취소한";
			throw ApiError.conflict("closed", "이미 " + what + " 일이에요(" + task.closedBy() + "). 다시 할 일이면 새로 만들어 주세요.");
		}
	}

	private static void requireMineOrManager(SeatDto seat, TaskDto task, String what) {
		boolean mine = seat.name().equals(task.assignee()) || seat.name().equals(task.createdBy());
		if (!mine && !seat.approves()) {
			throw ApiError.forbidden("not_yours", what + "는 담당자, 만든 사람, 주인과 승인자만 할 수 있어요. 담당자나 만든 사람에게 말해 주세요.");
		}
	}

	private static TaskDates dates(String startText, String dueText) {
		try {
			return TaskDates.parse(startText, dueText);
		}
		catch (TaskDates.Invalid e) {
			throw ApiError.invalid(switch (e.problem()) {
				case START_FORMAT -> "시작일은 2026-12-01 같은 날짜로 적어 주세요.";
				case DUE_FORMAT -> "마감은 2026-12-01 같은 날짜로 적어 주세요.";
				case ORDER -> "시작일이 마감보다 늦어요. 두 날짜를 다시 골라 주세요.";
			});
		}
	}

	private static void requireSame(TaskDto task, long readAt) {
		if (task.updatedAt() != readAt) {
			throw changed();
		}
	}

	private static ApiError changed() {
		return ApiError.conflict("changed", "그 사이 다른 사람이 이 할 일을 바꿨어요. 목록을 다시 불러온 뒤에 해 주세요.");
	}

}

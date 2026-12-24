package garlic.task.service;

import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import garlic.common.ApiError;
import garlic.common.ErrorCode;
import garlic.common.HiddenLetters;
import garlic.common.Inputs;
import garlic.item.service.ItemRules;
import garlic.login.dto.SignedIn;
import garlic.member.dto.PersonDto;
import garlic.member.dto.SeatDto;
import garlic.member.repository.SeatRepository;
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

import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 웹 화면의 할 일: 목록, 만들기, 맡기, 내려놓기, 날짜 고치기, 끝내기와 취소.
 *
 * <p>바꾸는 일은 화면이 읽은 updatedAt을 받아, 그 사이 다른 사람이 바꿨으면 거절한다.
 */
@Service
public class TaskService {

	private static final Logger log = LoggerFactory.getLogger(TaskService.class);

	static final int LIST_MAX = 100;

	static final int LOGS_PER_TASK = 3;

	static final int PEOPLE_MAX = 50;

	private static final List<String> STATUSES = List.of(TaskStatus.OPEN, TaskStatus.TAKEN, TaskStatus.DONE, TaskStatus.DROPPED);

	private final SeatRepository people;

	private final TaskRepository tasks;

	private final CreateTaskService creating;

	private final TakeTaskService taking;

	private final TransactionTemplate transaction;

	private final Clock clock;

	public TaskService(SeatRepository people, TaskRepository tasks, CreateTaskService creating, TakeTaskService taking,
			TransactionTemplate transaction, Clock clock) {
		this.people = people;
		this.tasks = tasks;
		this.creating = creating;
		this.taking = taking;
		this.transaction = transaction;
		this.clock = clock;
	}

	/**
	 * 할 일 목록을 상태와 담당자로 골라 준다.
	 *
	 * @param me 로그인한 사람
	 * @param key 프로젝트 키
	 * @param status 쉼표로 여럿 적은 상태. 비우면 열린 일과 맡은 일만 준다
	 * @param assignees 담당자 이름들. 비우면 담당자로 거르지 않는다
	 * @param unassigned 담당자 없는 일도 고를지
	 * @return 할 일(100개까지)과 전체 수, 고를 수 있는 담당자 이름
	 * @throws ApiError 없는 상태를 적었거나, 담당자가 50명을 넘거나, 이 프로젝트에 자리가 없을 때
	 */
	public TaskListResponse list(SignedIn me, String key, String status, List<String> assignees, boolean unassigned) {
		SeatDto seat = seat(key, me);
		// 상태를 하나씩 확인하고 겹친 것은 뺀다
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
		// 담당자 이름을 다듬는다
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
		// 고를 수 있는 담당자: 지금 팀원과, 나갔지만 아직 맡은 일이 있는 사람
		List<String> people = new ArrayList<>(this.people.active(key).stream().map(PersonDto::name).toList());
		this.tasks.takenAssignees(key).stream().filter(name -> !people.contains(name)).forEach(people::add);
		TaskPeople chosen = new TaskPeople(names, unassigned);
		List<TaskDto> found = this.tasks.list(key, statuses, chosen, LIST_MAX);
		// 한도에 닿은 때만 전체 수를 센다
		int total = found.size() < LIST_MAX ? found.size() : this.tasks.countList(key, statuses, chosen);
		return new TaskListResponse(seat.name(), seat.approves(), people, total, views(key, found));
	}

	/**
	 * 사람이 화면에서 할 일을 만든다. 담당자 없이 열린 상태로 들어간다.
	 *
	 * @param me 로그인한 사람
	 * @param key 프로젝트 키
	 * @param request 제목, 설명, 파트, 시작일, 마감
	 * @return 만든 할 일
	 * @throws ApiError 길이나 날짜가 틀렸거나, 없는 파트이거나, 비밀 값처럼 보이는 글이 있거나, 하루 한도에 닿았을 때
	 */
	public TaskResponse create(SignedIn me, String key, TaskCreateRequest request) {
		SeatDto seat = seat(key, me);
		long id;
		try {
			id = this.creating.byPerson(key, seat.name(), new CreateTaskService.Request(HiddenLetters.text(request.title()),
					HiddenLetters.text(request.body()), Inputs.optional(request.role()), request.startOn(), request.dueOn())).id();
		}
		catch (CreateTaskService.Refused refused) {
			throw refusal(refused.problem(), request);
		}
		catch (TaskDates.Invalid e) {
			throw refusal(e.problem());
		}
		log.info("할 일 만듦: 프로젝트={} 할 일={} 사람={}", key, id, me.userId());
		return view(key, id);
	}

	/**
	 * 열린 할 일을 내가 맡는다.
	 *
	 * @param me 로그인한 사람
	 * @param key 프로젝트 키
	 * @param id 할 일 번호
	 * @param request 화면이 읽은 할 일의 updatedAt
	 * @return 맡은 뒤의 할 일
	 * @throws ApiError 이미 누가 맡았거나, 끝난 일이거나, 읽은 뒤에 바뀌었을 때
	 */
	public TaskResponse take(SignedIn me, String key, long id, TaskChangeRequest request) {
		long readAt = readAt(request);
		this.transaction.executeWithoutResult(tx -> {
			SeatDto seat = seat(key, me);
			try {
				this.taking.byPerson(key, seat.name(), id, readAt);
			}
			catch (TakeTaskService.Refused refused) {
				throw refusal(refused, seat);
			}
		});
		return view(key, id);
	}

	/**
	 * 맡은 할 일을 내려놓아 다시 열린 상태로 돌린다.
	 *
	 * @param me 로그인한 사람
	 * @param key 프로젝트 키
	 * @param id 할 일 번호
	 * @param request 화면이 읽은 할 일의 updatedAt
	 * @return 내려놓은 뒤의 할 일
	 * @throws ApiError 아무도 맡지 않았거나, 담당자·주인·승인자가 아니거나, 끝난 일이거나, 읽은 뒤에 바뀌었을 때
	 */
	public TaskResponse release(SignedIn me, String key, long id, TaskChangeRequest request) {
		long readAt = readAt(request);
		this.transaction.executeWithoutResult(tx -> {
			SeatDto seat = seat(key, me);
			TaskDto task = task(key, id);
			requireOpen(task);
			if (!TaskStatus.TAKEN.equals(task.status())) {
				throw new ApiError(ErrorCode.NOT_TAKEN, "아무도 맡지 않은 일이에요. 목록을 다시 불러 주세요.");
			}
			if (!task.assignee().equals(seat.name()) && !seat.approves()) {
				throw new ApiError(ErrorCode.NOT_YOURS, "남이 맡은 일은 담당자나 주인, 승인자만 내려놓을 수 있어요. 담당자(" + task.assignee() + ")에게 말해 주세요.");
			}
			requireSame(task, readAt);
			if (this.tasks.release(key, id, seat.name(), readAt, this.clock.millis()) == 0) {
				throw changed();
			}
		});
		return view(key, id);
	}

	/**
	 * 시작일과 마감을 고친다.
	 *
	 * @param me 로그인한 사람
	 * @param key 프로젝트 키
	 * @param id 할 일 번호
	 * @param request 새 시작일과 마감, 화면이 읽은 updatedAt
	 * @return 고친 뒤의 할 일
	 * @throws ApiError 날짜가 틀렸거나, 담당자·만든 사람·주인·승인자가 아니거나, 끝난 일이거나, 읽은 뒤에 바뀌었을 때
	 */
	public TaskResponse dates(SignedIn me, String key, long id, TaskDatesRequest request) {
		long readAt = readAt(request.updatedAt());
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

	/**
	 * 할 일을 끝낸다.
	 *
	 * @param me 로그인한 사람
	 * @param key 프로젝트 키
	 * @param id 할 일 번호
	 * @param request 화면이 읽은 할 일의 updatedAt
	 * @return 끝낸 할 일
	 * @throws ApiError 담당자·만든 사람·주인·승인자가 아니거나, 이미 닫힌 일이거나, 읽은 뒤에 바뀌었을 때
	 */
	public TaskResponse done(SignedIn me, String key, long id, TaskChangeRequest request) {
		return close(me, key, id, request, TaskStatus.DONE);
	}

	/**
	 * 할 일을 취소한다. 할 수 있는 사람과 거절은 {@link #done}과 같다.
	 *
	 * @param me 로그인한 사람
	 * @param key 프로젝트 키
	 * @param id 할 일 번호
	 * @param request 화면이 읽은 할 일의 updatedAt
	 * @return 취소한 할 일
	 */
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

	/** 할 일마다 살아 있는 작업 중 표시와 최근 작업 기록(할 일마다 3개까지)을 붙인다. */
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
		return this.tasks.find(key, id).orElseThrow(TaskService::noTask);
	}

	private static ApiError noTask() {
		return ApiError.notFound("이 프로젝트에 없는 할 일이에요. 목록을 다시 불러 주세요.");
	}

	private SeatDto seat(String key, SignedIn me) {
		return this.people.seat(key, me.userId())
			.filter(SeatDto::active)
			.orElseThrow(() -> ApiError.notFound("없는 프로젝트이거나 들어갈 수 없는 프로젝트예요. 주소의 키를 확인하거나 주인에게 초대를 받아 주세요."));
	}

	private static long readAt(TaskChangeRequest request) {
		return readAt(request.updatedAt());
	}

	private static long readAt(Long updatedAt) {
		if (updatedAt == null) {
			throw ApiError.invalid("updatedAt이 없어요. 목록을 다시 불러온 뒤에 해 주세요.");
		}
		return updatedAt;
	}

	private static void requireOpen(TaskDto task) {
		if (task.closed()) {
			throw closed(task);
		}
	}

	private static ApiError closed(TaskDto task) {
		String what = TaskStatus.DONE.equals(task.status()) ? "끝낸" : "취소한";
		return new ApiError(ErrorCode.CLOSED, "이미 " + what + " 일이에요(" + task.closedBy() + "). 다시 할 일이면 새로 만들어 주세요.");
	}

	/** 맡지 못한 까닭마다 사람이 화면에서 읽을 문장. */
	private static ApiError refusal(TakeTaskService.Refused refused, SeatDto seat) {
		TaskDto task = refused.task();
		return switch (refused.problem()) {
			case NOT_FOUND -> noTask();
			case CLOSED -> closed(task);
			case TAKEN -> {
				String who = task.assignee().equals(seat.name()) ? "이미 내가 맡은 일이에요." : "이미 다른 사람이 맡은 일이에요(담당 " + task.assignee() + ").";
				yield new ApiError(ErrorCode.TAKEN, who + " 넘겨받으려면 담당자에게 내려놓아 달라고 하거나 주인, 승인자에게 담당을 풀어 달라고 말해 주세요.");
			}
			case CHANGED -> changed();
			// 에이전트가 가져갈 때만 보는 것이다
			case UNKNOWN_AGENT_ROLE, NO_ID, NO_ROLE, OTHER_ROLE, NOT_SEATED ->
				throw new IllegalStateException("화면에서 나올 수 없는 거절: " + refused.problem());
		};
	}

	private static void requireMineOrManager(SeatDto seat, TaskDto task, String what) {
		boolean mine = seat.name().equals(task.assignee()) || seat.name().equals(task.createdBy());
		if (!mine && !seat.approves()) {
			throw new ApiError(ErrorCode.NOT_YOURS, what + "는 담당자, 만든 사람, 주인과 승인자만 할 수 있어요. 담당자나 만든 사람에게 말해 주세요.");
		}
	}

	private static TaskDates dates(String startText, String dueText) {
		try {
			return TaskDates.parse(startText, dueText);
		}
		catch (TaskDates.Invalid e) {
			throw refusal(e.problem());
		}
	}

	private static ApiError refusal(TaskDates.Problem problem) {
		return ApiError.invalid(switch (problem) {
			case START_FORMAT -> "시작일은 2026-12-01 같은 날짜로 적어 주세요.";
			case DUE_FORMAT -> "마감은 2026-12-01 같은 날짜로 적어 주세요.";
			case ORDER -> "시작일이 마감보다 늦어요. 두 날짜를 다시 골라 주세요.";
		});
	}

	/** 까닭마다 사람이 화면에서 읽을 문장. */
	private static ApiError refusal(CreateTaskService.Problem problem, TaskCreateRequest request) {
		return switch (problem) {
			case TITLE -> ApiError.invalid("제목은 1~" + ItemRules.TITLE_MAX + "자예요. 무엇을 할지 한 줄로 적어 주세요.");
			case BODY -> ApiError.invalid("설명은 " + CreateTaskService.BODY_MAX + "자까지예요. 길면 문서에 적고 위치만 남겨 주세요.");
			case UNKNOWN_ROLE ->
				ApiError.invalid("이 프로젝트에 없거나 꺼 둔 파트예요(" + Inputs.text(request.role()) + "). 파트를 다시 골라 주세요.");
			case SECRET -> new ApiError(ErrorCode.SECRET, "비밀 값처럼 보이는 것이 있어요. 토큰과 비밀번호는 적지 말고 지운 뒤 다시 해 주세요.");
			// 에이전트가 만들 때만 보는 것이다
			case UNKNOWN_AGENT_ROLE, NOT_APPROVER -> throw new IllegalStateException("화면에서 나올 수 없는 거절: " + problem);
		};
	}

	private static void requireSame(TaskDto task, long readAt) {
		if (task.updatedAt() != readAt) {
			throw changed();
		}
	}

	private static ApiError changed() {
		return new ApiError(ErrorCode.CHANGED, "그 사이 다른 사람이 이 할 일을 바꿨어요. 목록을 다시 불러온 뒤에 해 주세요.");
	}

}

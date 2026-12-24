package garlic.project.service;

import java.time.Clock;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import garlic.claim.repository.ClaimRepository;
import garlic.item.repository.ItemRepository;
import garlic.login.dto.SignedIn;
import garlic.member.dto.SeatDto;
import garlic.member.repository.InviteRepository;
import garlic.member.repository.MemberRepository;
import garlic.member.repository.SeatRepository;
import garlic.project.dto.ActiveClaimResponse;
import garlic.project.dto.DayResponse;
import garlic.project.dto.OverviewResponse;
import garlic.project.dto.ProjectPathsDto;
import garlic.project.dto.ProjectDetailResponse;
import garlic.project.dto.ProjectDto;
import garlic.project.dto.ProjectSummaryResponse;
import garlic.project.dto.RecentLogResponse;
import garlic.project.dto.WaitingItemResponse;
import garlic.project.dto.WaitingResponse;
import garlic.project.repository.ProjectRepository;
import garlic.task.dto.TaskClaimDto;
import garlic.task.dto.TaskDto;
import garlic.task.repository.TaskRepository;
import garlic.worklog.repository.WorkLogRepository;

import org.springframework.stereotype.Service;

/** 프로젝트의 설정 내용과 첫 화면(현황)을 읽는다. */
@Service
public class ProjectService {

	public static final long RECENT = 24 * 3_600_000L;

	/** 첫 화면에 보여 주는 승인 대기 항목 수. */
	private static final int WAITING_SHOWN = 5;

	private final SeatRepository people;

	private final InviteRepository invites;

	private final MemberRepository members;

	private final ProjectRepository projects;

	private final ItemRepository items;

	private final ClaimRepository claims;

	private final WorkLogRepository logs;

	private final TaskRepository tasks;

	private final Clock clock;

	public ProjectService(SeatRepository people, InviteRepository invites, MemberRepository members,
			ProjectRepository projects, ItemRepository items, ClaimRepository claims, WorkLogRepository logs,
			TaskRepository tasks, Clock clock) {
		this.people = people;
		this.invites = invites;
		this.members = members;
		this.projects = projects;
		this.items = items;
		this.claims = claims;
		this.logs = logs;
		this.tasks = tasks;
		this.clock = clock;
	}

	/**
	 * 프로젝트의 이름, 파트, 분류, 저장소와 파트 경로를 준다.
	 *
	 * @param me 로그인한 사람
	 * @param key 프로젝트 키
	 * @return 프로젝트 상세
	 * @throws ApiError 이 프로젝트에 자리가 없을 때
	 */
	public ProjectDetailResponse project(SignedIn me, String key) {
		return detail(key, this.people.requireSeat(key, me), this.projects);
	}

	static ProjectDetailResponse detail(String key, SeatDto seat, ProjectRepository projects) {
		ProjectDto project = projects.project(key).orElseThrow(SeatRepository::notFound);
		ProjectPathsDto paths = projects.paths(key);
		return new ProjectDetailResponse(key, project.label(), ProjectSummaryResponse.id(project.spaceId()), seat.role(),
				false, projects.roles(key), projects.kinds(key), project.createdAt(), projects.updatedAt(key), paths.repos(),
				paths.partPaths());
	}

	/**
	 * 첫 화면에 보일 것을 한 번에 모은다.
	 *
	 * @param me 로그인한 사람
	 * @param key 프로젝트 키
	 * @return 승인 대기, 작업 중 표시, 최근 작업 기록, 최근 24시간의 에이전트, 14일 활동, 내가 맡은 일 수
	 * @throws ApiError 이 프로젝트에 자리가 없을 때
	 */
	public OverviewResponse overview(SignedIn me, String key) {
		SeatDto seat = this.people.requireSeat(key, me);
		long now = this.clock.millis();
		// 승인 대기: 전체 수와 오래된 것 몇 개
		int waiting = this.items.countWaiting(key);
		List<WaitingItemResponse> first = this.items.oldestWaiting(key, WAITING_SHOWN)
			.stream()
			.map(item -> new WaitingItemResponse(item.id(), item.kind(), item.title(), item.createdAt()))
			.toList();
		Long oldest = first.isEmpty() ? null : first.get(0).createdAt();
		// 작업 중 표시에 이어진 할 일을 붙인다
		Map<Long, TaskDto> linked = new HashMap<>();
		for (TaskClaimDto c : this.tasks.liveClaims(key, now)) {
			this.tasks.find(key, c.taskId()).ifPresent(t -> linked.put(c.id(), t));
		}
		List<ActiveClaimResponse> live = this.claims.live(key, now)
			.stream()
			.map(c -> {
				TaskDto task = linked.get(c.id());
				return new ActiveClaimResponse(c.id(), c.owner(), c.role(), c.tool(), c.areas(), c.expiresAt(),
						task == null ? null : task.id(), task == null ? null : task.title());
			})
			.toList();
		// 최근 작업 기록 10개
		List<RecentLogResponse> recent = this.logs.logs(key, null, null, 0, 10)
			.items()
			.stream()
			.map(l -> new RecentLogResponse(l.id(), l.author(), l.agentRole(), l.tool(), l.summary(), l.createdAt()))
			.toList();
		// 오늘까지 14일의 날마다 작업 기록 수. 없는 날은 0으로 채운다
		long today = Math.floorDiv(now, 86_400_000L) * 86_400_000L;
		long from = today - 13 * 86_400_000L;
		Map<Long, Integer> counts = new HashMap<>();
		this.projects.logsPerDay(key, from).forEach(d -> counts.put(d.day(), d.count()));
		List<DayResponse> activity = new ArrayList<>();
		for (long day = from; day <= today; day += 86_400_000L) {
			activity.add(new DayResponse(day, counts.getOrDefault(day, 0)));
		}
		return new OverviewResponse(new WaitingResponse(waiting, oldest, first), live, recent,
				this.projects.agentsSince(key, now - RECENT), this.members.usedTokensSince(key, now - RECENT),
				this.projects.connectedAgents(key, now), this.people.active(key).size(), this.invites.open(key, now).size(),
				activity, this.tasks.takenBy(key, seat.name()).size());
	}

}

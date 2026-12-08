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

@Service
public class ProjectService {

	public static final long RECENT = 24 * 3_600_000L;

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

	public OverviewResponse overview(SignedIn me, String key) {
		SeatDto seat = this.people.requireSeat(key, me);
		long now = this.clock.millis();
		List<WaitingItemResponse> waiting = new ArrayList<>();
		for (long id : this.items.waitingIds(key)) {
			this.items.find(key, id).ifPresent(item -> waiting.add(new WaitingItemResponse(item.id(), item.kind(),
					item.title(), item.createdAt())));
		}
		List<WaitingItemResponse> first = waiting.subList(0, Math.min(5, waiting.size()));
		Long oldest = waiting.isEmpty() ? null : waiting.get(0).createdAt();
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
		List<RecentLogResponse> recent = this.logs.logs(key, null, null, 0, 10)
			.items()
			.stream()
			.map(l -> new RecentLogResponse(l.id(), l.author(), l.agentRole(), l.tool(), l.summary(), l.createdAt()))
			.toList();
		long today = Math.floorDiv(now, 86_400_000L) * 86_400_000L;
		long from = today - 13 * 86_400_000L;
		Map<Long, Integer> counts = new HashMap<>();
		this.projects.logsPerDay(key, from).forEach(d -> counts.put(d.day(), d.count()));
		List<DayResponse> activity = new ArrayList<>();
		for (long day = from; day <= today; day += 86_400_000L) {
			activity.add(new DayResponse(day, counts.getOrDefault(day, 0)));
		}
		return new OverviewResponse(new WaitingResponse(waiting.size(), oldest, List.copyOf(first)), live, recent,
				this.projects.agentsSince(key, now - RECENT), this.members.usedTokensSince(key, now - RECENT),
				this.projects.connectedAgents(key, now), this.people.active(key).size(), this.invites.open(key, now).size(),
				activity, this.tasks.takenBy(key, seat.name()).size());
	}

}

package garlic.claim.tool;

import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import garlic.auth.Caller;
import garlic.claim.dto.ClaimDto;
import garlic.claim.dto.ClaimFinishedDto;
import garlic.claim.repository.ClaimRepository;
import garlic.claim.service.ClaimRules;
import garlic.common.DailyLimits;
import garlic.common.HiddenLetters;
import garlic.common.Inputs;
import garlic.common.Rejection;
import garlic.common.Replies;
import garlic.common.Secrets;
import garlic.common.Times;
import garlic.common.ToolNames;
import garlic.project.repository.ProjectRepository;
import garlic.task.repository.TaskRepository;
import garlic.task.service.MyTasks;
import io.modelcontextprotocol.spec.McpSchema.CallToolResult;

import org.springframework.ai.mcp.annotation.McpTool;
import org.springframework.ai.mcp.annotation.McpToolParam;
import org.springframework.ai.mcp.annotation.context.McpSyncRequestContext;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

@Component
public class ClaimAreaTool {

	private static final int RECENT_DAYS = 7;

	private static final int RECENT_MAX = 5;

	private static final long DAY = 24 * ClaimRules.HOUR;

	private final ClaimRepository claims;

	private final ProjectRepository settings;

	private final TaskRepository tasks;

	private final MyTasks myTasks;

	private final TransactionTemplate transaction;

	private final Clock clock;

	private final DailyLimits limits;

	public ClaimAreaTool(ClaimRepository claims, ProjectRepository settings, TaskRepository tasks, MyTasks myTasks, TransactionTemplate transaction,
			Clock clock, DailyLimits limits) {
		this.limits = limits;
		this.claims = claims;
		this.settings = settings;
		this.tasks = tasks;
		this.myTasks = myTasks;
		this.transaction = transaction;
		this.clock = clock;
	}

	@McpTool(name = "claim_area",
			description = "파일을 고치기 전에 고칠 폴더나 파일을 작업 중 영역으로 등록한다. 남의 표시와 겹치면 거절되니 그 영역은 고치지 않고 사람에게 알린다. 같은 브랜치로 다시 부르면 영역이 더해진다. 작업을 끝내면 log_work에 같은 branch를 적어 푼다.",
			annotations = @McpTool.McpAnnotations(readOnlyHint = false, destructiveHint = false,
					idempotentHint = false, openWorldHint = false))
	public CallToolResult claimArea(McpSyncRequestContext context,
			@McpToolParam(description = "내 역할의 영어 키. 예: backend") String agent_role,
			@McpToolParam(description = "지금 작업하는 git 브랜치 이름") String branch,
			@McpToolParam(description = "저장소 루트 기준 경로들. 두 단계 이상, 10개까지. 예: src/server/auth") List<String> areas,
			@McpToolParam(description = "하는 일 한 문장. 200자까지") String summary,
			@McpToolParam(description = "유지할 시간. 1~24, 비우면 1. Garlic 훅이 있으면 파일을 고칠 때마다 1시간 뒤로 밀린다. 훅이 없으면 저절로 늘지 않으니 넉넉히 적거나 끝나기 전에 다시 부른다",
					required = false) Integer hours,
			@McpToolParam(description = "내 주인이 맡은 할 일의 번호. 비워도 된다",
					required = false) Long task_id) {
		Caller caller = Caller.from(context.transportContext());
		String tool = ToolNames.of(context.clientInfo());
		return Replies.run(() -> claim(caller, tool, Inputs.text(agent_role), Inputs.text(branch), areas,
				HiddenLetters.text(summary), hours, task_id));
	}

	private String claim(Caller caller, String tool, String role, String branch, List<String> given, String summary,
			Integer givenHours, Long taskId) {
		String project = caller.project();
		String owner = caller.member();
		Inputs.requireRole(role, this.settings.roleKeys(project), "agent_role");
		ClaimRules.checkBranch(branch, "branch");
		ClaimRules.checkSummary(summary, "summary");
		List<String> areas = ClaimRules.areas(given, "areas");
		for (String area : areas) {
			ClaimRules.checkDepth(area, "areas");
		}
		int hours = ClaimRules.hours(givenHours, "hours");
		Secrets.checkNoSecrets(summary, branch, String.join("\n", areas));

		record Done(ClaimDto claim, boolean created, List<String> added) {
		}
		long now = this.clock.millis();
		Done done = this.transaction.execute(tx -> {
			this.claims.prepare(project, now);
			if (taskId != null) {
				this.myTasks.requireTaken(project, owner, taskId);
			}
			Optional<ClaimDto> mine = this.claims.liveMine(project, owner, branch, now);
			long id = mine.map(ClaimDto::id).orElse(0L);
			for (String area : areas) {
				Optional<ClaimDto> other = this.claims.overlapping(project, id, area, now);
				if (other.isPresent()) {
					throw overlap(area, other.get(), owner, now);
				}
			}
			if (mine.isEmpty()) {
				this.limits.forAgent(DailyLimits.Kind.CLAIMS, since -> this.claims.countCreatedSince(project, since));
				id = this.claims.insert(project, owner, role, tool, branch, summary, taskId, now,
						now + hours * ClaimRules.HOUR);
			}
			else {
				ClaimDto claim = mine.get();
				if (taskId != null) {
					Optional<Long> linked = this.claims.taskOf(id);
					if (linked.isPresent() && !linked.get().equals(taskId)) {
						throw new Rejection("이 브랜치의 표시(#" + id + ")는 이미 다른 할 일(#" + linked.get() + ")에 이어져 있다.",
								"표시 하나는 할 일 하나에만 잇는다. 다른 일이면 브랜치를 나누거나 release_area로 풀고 다시 등록한다.");
					}
					if (linked.isEmpty() && this.claims.linkTask(id, taskId) == 0) {
						throw new IllegalStateException("잠근 표시를 할 일에 잇지 못했다(#" + id + ").");
					}
				}
				long expiresAt = ClaimRules.extended(claim.createdAt(), claim.expiresAt(), now, hours);
				if (expiresAt != claim.expiresAt() && this.claims.extend(id, expiresAt, now) == 0) {
					throw new Rejection("그 사이 표시가 풀렸다(#" + id + ").", "다시 부른다.");
				}
			}
			List<String> already = mine.map(ClaimDto::areas).orElse(List.of());
			List<String> added = new ArrayList<>();
			for (String area : areas) {
				if (!already.contains(area)) {
					this.claims.addArea(id, area);
					added.add(area);
				}
			}
			long claimId = id;
			ClaimDto saved = this.claims.liveMine(project, owner, branch, now)
				.orElseThrow(() -> new IllegalStateException("방금 넣은 표시를 찾지 못했다(#" + claimId + ")."));
			return new Done(saved, mine.isEmpty(), added);
		});

		ClaimDto claim = done.claim();
		StringBuilder reply = new StringBuilder();
		if (done.created()) {
			reply.append("등록한 작업 중 표시: #").append(claim.id()).append(".");
		}
		else if (done.added().isEmpty()) {
			reply.append("이미 내 표시가 잡은 영역이다: #").append(claim.id()).append(". 더한 영역은 없다.");
		}
		else {
			reply.append("내 표시에 영역을 더했다: #").append(claim.id()).append(". 더한 영역: ")
				.append(String.join(", ", done.added())).append(".");
		}
		reply.append("\n- 브랜치: ").append(Inputs.oneLine(claim.branch()));
		reply.append("\n- 하는 일: ").append(Inputs.oneLine(claim.summary()));
		this.claims.taskOf(claim.id())
			.flatMap(linked -> this.tasks.find(project, linked))
			.ifPresent(linked -> reply.append("\n- 할 일: #").append(linked.id()).append(" ").append(Inputs.oneLine(linked.title())));
		reply.append("\n- 영역: ").append(String.join(", ", claim.areas()));
		reply.append("\n- 만료: ").append(Times.at(claim.expiresAt())).append(" (").append(Times.until(now, claim.expiresAt()))
			.append("). 만든 뒤 ").append(ClaimRules.LIFE_HOURS).append("시간까지만 산다.");
		reply.append("\n작업을 끝내면 log_work에 branch를 적어 푼다. 기록 없이 풀려면 release_area를 부른다.");

		List<ClaimFinishedDto> recent = this.claims.recentlyFinished(project, owner, branch, areas, now - RECENT_DAYS * DAY,
				RECENT_MAX);
		if (!recent.isEmpty()) {
			reply.append("\n\n이 영역에서 최근 ").append(RECENT_DAYS).append("일 안에 끝난 작업이다. 합쳐졌는지 확인하고 최신 코드에서 시작한다.");
			for (ClaimFinishedDto finished : recent) {
				reply.append("\n- ").append(finished(finished, now));
			}
		}
		return reply.toString();
	}

	private static Rejection overlap(String area, ClaimDto other, String owner, long now) {
		String whose = other.owner().equals(owner) ? "내 주인(" + owner + ")이 다른 브랜치에서 등록한 표시" : other.owner() + "의 표시";
		return new Rejection(
				"살아 있는 다른 표시와 겹쳐서 하나도 등록하지 않았다(" + area + "). " + whose + "(#" + other.id() + "): 역할 " + other.role()
						+ ", 브랜치 " + Inputs.oneLine(other.branch()) + ", 하는 일 \"" + Inputs.oneLine(other.summary()) + "\", "
						+ Times.ago(now, other.createdAt())
						+ " 시작, 영역 " + String.join(", ", other.areas()) + ".",
				"그 영역을 고치지 않고 사람에게 알린다. 겹치지 않는 영역만 고칠 것이면 areas에서 그 경로를 빼고 다시 부른다.");
	}

	private static String finished(ClaimFinishedDto finished, long now) {
		String how = switch (finished.reason()) {
			case "expired" -> "표시가 만료됐다. 작업이 끝났는지는 알 수 없다";
			case "forced" -> "사람이 표시를 강제로 풀었다";
			default -> "작업을 끝냈다";
		};
		return finished.owner() + " | " + Times.ago(now, finished.releasedAt()) + " | " + Inputs.oneLine(finished.branch()) + " | " + how
				+ " | 영역 " + finished.area();
	}

}

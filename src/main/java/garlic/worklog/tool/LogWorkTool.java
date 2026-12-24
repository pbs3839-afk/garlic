package garlic.worklog.tool;

import java.time.Clock;
import java.util.List;

import garlic.auth.Caller;
import garlic.claim.dto.ClaimDto;
import garlic.claim.repository.ClaimRepository;
import garlic.claim.service.ClaimRules;
import garlic.common.DailyLimits;
import garlic.common.HiddenLetters;
import garlic.common.Inputs;
import garlic.common.Rejection;
import garlic.common.Replies;
import garlic.common.Secrets;
import garlic.common.ToolNames;
import garlic.item.repository.ItemRepository;
import garlic.project.repository.ProjectRepository;
import garlic.task.service.DoneOnMerge;
import garlic.task.service.MyTasks;
import garlic.worklog.dto.NewLogDto;
import garlic.worklog.repository.WorkLogRepository;
import io.modelcontextprotocol.spec.McpSchema.CallToolResult;

import org.springframework.ai.mcp.annotation.McpTool;
import org.springframework.ai.mcp.annotation.McpToolParam;
import org.springframework.ai.mcp.annotation.context.McpSyncRequestContext;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

@Component
public class LogWorkTool {

	private static final int SUMMARY_MAX = 200;

	private static final int CHANGED_MAX = 1000;

	private static final int HANDOFF_MAX = 1000;

	private static final int PR_MAX = 200;

	/** 같은 규칙이 이 기간 안에 이만큼 지적되면 검사로 바꾸자고 알린다. 화면(ItemService)도 같은 값을 쓴다. */
	public static final int SLIP_DAYS = 30;

	public static final int SLIP_REPEAT = 2;

	private static final long DAY = 24 * 60 * 60_000L;

	private final WorkLogRepository logs;

	private final ItemRepository items;

	private final ClaimRepository claims;

	private final ProjectRepository settings;

	private final MyTasks myTasks;

	private final DoneOnMerge doneOnMerge;

	private final TransactionTemplate transaction;

	private final Clock clock;

	private final DailyLimits limits;

	public LogWorkTool(WorkLogRepository logs, ItemRepository items, ClaimRepository claims, ProjectRepository settings, MyTasks myTasks,
			DoneOnMerge doneOnMerge, TransactionTemplate transaction, Clock clock, DailyLimits limits) {
		this.limits = limits;
		this.myTasks = myTasks;
		this.doneOnMerge = doneOnMerge;
		this.logs = logs;
		this.items = items;
		this.claims = claims;
		this.settings = settings;
		this.transaction = transaction;
		this.clock = clock;
	}

	@McpTool(name = "log_work",
			description = "작업을 끝낸 뒤 바꾼 것과 근거 항목을 남긴다. 이어받을 역할이 있으면 next_role과 handoff_note를 적는다. branch를 적으면 내 작업 중 표시가 풀린다. 할 일이면 task_id를, PR을 올렸으면 pr을 적는다. 기록은 고칠 수 없다. 토큰이나 비밀번호는 넣지 않는다.",
			annotations = @McpTool.McpAnnotations(readOnlyHint = false, destructiveHint = false,
					idempotentHint = false, openWorldHint = false))
	public CallToolResult logWork(McpSyncRequestContext context,
			@McpToolParam(description = "내 역할의 영어 키. 예: backend") String agent_role,
			@McpToolParam(description = "한 일을 한 문장으로. 200자까지") String summary,
			@McpToolParam(description = "바뀐 것. 파일, 동작, 확인한 방법. 1000자까지") String changed,
			@McpToolParam(description = "근거로 쓴 항목의 번호들", required = false) List<Long> item_ids,
			@McpToolParam(description = "이어받을 역할의 영어 키", required = false) String next_role,
			@McpToolParam(description = "넘길 말. next_role을 적으면 꼭 적는다. 1000자까지", required = false) String handoff_note,
			@McpToolParam(description = "작업한 브랜치 이름", required = false) String branch,
			@McpToolParam(description = "PR 번호나 주소", required = false) String pr,
			@McpToolParam(description = "true면 작업 중 표시를 풀지 않는다", required = false) Boolean keep_claim,
			@McpToolParam(description = "내 주인이 맡은 할 일의 번호",
					required = false) Long task_id,
			@McpToolParam(description = "이 작업에서 사람이나 리뷰가 어겼다고 지적한 지켜야 할 것의 번호들", required = false) List<Long> slipped_ids) {
		Caller caller = Caller.from(context.transportContext());
		String tool = ToolNames.of(context.clientInfo());
		return Replies.run(() -> log(caller, tool, Inputs.text(agent_role), HiddenLetters.text(summary), HiddenLetters.text(changed),
				item_ids, Inputs.optional(next_role), HiddenLetters.optional(handoff_note), Inputs.optional(branch),
				Inputs.optional(pr), Boolean.TRUE.equals(keep_claim), task_id, slipped_ids));
	}

	private String log(Caller caller, String tool, String role, String summary, String changed, List<Long> itemIds,
			String nextRole, String handoffNote, String branch, String pr, boolean keepClaim, Long taskId,
			List<Long> slippedIds) {
		String project = caller.project();
		List<String> roles = this.settings.roleKeys(project);
		Inputs.requireRole(role, roles, "agent_role");
		if (nextRole != null) {
			Inputs.requireRole(nextRole, roles, "next_role");
		}
		if (nextRole != null && handoffNote == null) {
			throw new Rejection("다음 역할이 있는데 넘길 말이 없다.", "handoff_note에 다음 역할이 알아야 할 것을 적어 다시 부른다.");
		}
		checkLength("요약", "summary", summary, SUMMARY_MAX);
		checkLength("바뀐 것", "changed", changed, CHANGED_MAX);
		if (handoffNote != null) {
			checkLength("넘길 말", "handoff_note", handoffNote, HANDOFF_MAX);
		}
		if (branch != null) {
			ClaimRules.checkBranch(branch, "branch");
		}
		if (pr != null) {
			checkLength("PR", "pr", pr, PR_MAX);
		}
		Secrets.checkNoSecrets(summary, changed, handoffNote, branch, pr);

		List<Long> slips = Inputs.ids(slippedIds);
		List<Long> ids = java.util.stream.Stream.concat(Inputs.ids(itemIds).stream(), slips.stream()).distinct().toList();
		record Done(long id, ClaimDto released) {
		}
		long now = this.clock.millis();
		boolean releasing = branch != null && !keepClaim;
		Done done = this.transaction.execute(tx -> {
			if (releasing) {
				// 표시를 풀 것이면 기록을 넣기 전에 claim_area와 같은 잠금을 먼저 잡는다. 기록이 프로젝트 줄에 건 공유
				// 잠금을 나중에 배타 잠금으로 올리다 claim_area와 서로 기다리는 일이 없게 한다.
				this.claims.lockProject(project);
			}
			this.limits.forAgent(DailyLimits.Kind.LOGS, since -> this.logs.countCreatedSince(project, since));
			if (taskId != null) {
				this.myTasks.requireTaken(project, caller.member(), taskId);
			}
			List<Long> found = this.items.existing(project, ids);
			for (Long itemId : ids) {
				if (!found.contains(itemId)) {
					throw new Rejection("이 프로젝트에 없는 항목 번호다(#" + itemId + ").", "item_ids에서 그 번호를 빼거나 search_items로 다시 찾는다.");
				}
			}
			for (Long slip : slips) {
				if (!this.items.isBinding(project, slip)) {
					throw new Rejection("지적받은 규칙(#" + slip + ")이 사람이 승인한 지켜야 할 것이 아니다.",
							"slipped_ids에는 brief의 지켜야 할 것이나 검사가 지키는 것에 나온 번호만 적는다.");
				}
			}
			long logId = this.logs.insert(new NewLogDto(project, caller.member(), role, tool, summary, changed,
					nextRole, handoffNote, branch, pr, ids, now, taskId, slips));
			ClaimDto mine = !releasing ? null
					: this.claims.liveMine(project, caller.member(), branch, now).orElse(null);
			if (mine != null && this.claims.release(project, mine.id(), caller.member(), "done", logId, now) == 0) {
				mine = null;
			}
			return new Done(logId, mine);
		});

		StringBuilder reply = new StringBuilder("남긴 작업 기록: #" + done.id() + ".");
		if (!ids.isEmpty()) {
			reply.append(" 근거 항목 ").append(ids.size()).append("건을 연결했다.");
		}
		if (!slips.isEmpty()) {
			for (var slip : this.logs.slipCounts(project, slips, now - SLIP_DAYS * DAY).entrySet()) {
				if (slip.getValue() >= SLIP_REPEAT) {
					reply.append(" 규칙(#").append(slip.getKey()).append(")은 ").append(SLIP_DAYS).append("일 안에 ")
						.append(slip.getValue()).append("번 지적됐다. 글보다 린트나 시험으로 지키자고 사람에게 제안한다.");
				}
			}
		}
		if (taskId != null) {
			reply.append(" 할 일(#").append(taskId).append(")에 붙였다.");
			if (pr == null) {
				reply.append(" PR을 올렸으면 pr에 번호를 적어 다시 남긴다.");
			}
			// 사람이 먼저 머지했으면 머지 웹훅은 이 기록을 보지 못하고 지나갔다
			reply.append((pr != null && this.doneOnMerge.finishIfMerged(project, taskId, pr))
					? " 그 PR은 이미 머지돼서 할 일을 끝냈다." : " 일이 끝나면 사람에게 화면에서 끝내기를 눌러 달라고 한다.");
		}
		if (nextRole != null) {
			reply.append(" 다음 역할: ").append(nextRole).append(".");
		}
		if (done.released() != null) {
			reply.append(" 푼 작업 중 표시: #").append(done.released().id()).append(" (풀린 영역: ")
				.append(String.join(", ", done.released().areas())).append(").");
		}
		else if (branch != null && keepClaim
				&& this.claims.liveMine(project, caller.member(), branch, now).isPresent()) {
			reply.append(" 작업 중 표시는 풀지 않았다.");
		}
		return reply.toString();
	}

	private static void checkLength(String label, String param, String text, int max) {
		int length = Inputs.length(text);
		if (length < 1 || length > max) {
			throw new Rejection(label + "은 1~" + max + "자다(지금 " + length + "자).", param + " 값을 줄여 다시 부른다.");
		}
	}

}

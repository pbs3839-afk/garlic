package garlic.worklog.tool;

import java.time.Clock;
import java.util.List;

import garlic.auth.Caller;
import garlic.claim.dto.ClaimDto;
import garlic.claim.repository.ClaimRepository;
import garlic.common.DailyLimits;
import garlic.common.Inputs;
import garlic.common.Rejection;
import garlic.common.Replies;
import garlic.common.Secrets;
import garlic.common.ToolNames;
import garlic.item.repository.ItemRepository;
import garlic.project.repository.ProjectRepository;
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

	private final WorkLogRepository logs;

	private final ItemRepository items;

	private final ClaimRepository claims;

	private final ProjectRepository settings;

	private final MyTasks myTasks;

	private final TransactionTemplate transaction;

	private final Clock clock;

	private final DailyLimits limits;

	public LogWorkTool(WorkLogRepository logs, ItemRepository items, ClaimRepository claims, ProjectRepository settings, MyTasks myTasks,
			TransactionTemplate transaction, Clock clock, DailyLimits limits) {
		this.limits = limits;
		this.myTasks = myTasks;
		this.logs = logs;
		this.items = items;
		this.claims = claims;
		this.settings = settings;
		this.transaction = transaction;
		this.clock = clock;
	}

	@McpTool(name = "log_work",
			description = "작업을 끝낸 뒤 부른다. 무엇을 바꿨는지와 근거로 쓴 항목을 남긴다. "
					+ "이어받을 역할이 있으면 next_role과 handoff_note를 같이 적는다. 그 역할의 에이전트가 다음에 넘겨받는다. "
					+ "branch를 적으면 그 브랜치에 등록한 내 작업 중 표시가 풀린다. 작업을 이어서 할 것이면 keep_claim을 true로 적는다. "
					+ "작업 기록은 고치거나 지울 수 없다. 틀렸으면 새 기록을 남긴다. 토큰이나 비밀번호는 넣지 않는다. "
					+ "할 일을 하던 중이면 task_id에 그 번호를 적고, PR을 올렸으면 pr에 그 번호를 같이 적는다. "
					+ "할 일은 사람이 화면에서 끝낸다(Garlic 서버를 만드는 프로젝트만은 적힌 PR이 모두 배포되면 서버가 끝낸다).",
			annotations = @McpTool.McpAnnotations(readOnlyHint = false, destructiveHint = false,
					idempotentHint = false, openWorldHint = false))
	public CallToolResult logWork(McpSyncRequestContext context,
			@McpToolParam(description = "내 역할의 영어 키. 예: backend") String agent_role,
			@McpToolParam(description = "한 일을 한 문장으로. 200자까지") String summary,
			@McpToolParam(description = "바뀐 것. 파일, 동작, 확인한 방법. 1000자까지") String changed,
			@McpToolParam(description = "근거로 쓴 항목의 번호들", required = false) List<Long> item_ids,
			@McpToolParam(description = "이어받을 역할의 영어 키", required = false) String next_role,
			@McpToolParam(description = "다음 역할에 넘길 말. next_role을 적었으면 꼭 적는다. 1000자까지", required = false) String handoff_note,
			@McpToolParam(description = "작업한 브랜치 이름. 적으면 그 브랜치의 내 작업 중 표시가 풀린다", required = false) String branch,
			@McpToolParam(description = "PR 번호나 주소. task_id와 같이 적으면 할 일과 PR이 이어진다", required = false) String pr,
			@McpToolParam(description = "true면 작업 중 표시를 풀지 않는다. 비우면 푼다", required = false) Boolean keep_claim,
			@McpToolParam(description = "이 작업이 어느 할 일인지. 적으면 기록이 그 할 일에 붙는다. 내 주인이 맡은 할 일만 받는다",
					required = false) Long task_id) {
		Caller caller = Caller.from(context.transportContext());
		String tool = ToolNames.of(context.clientInfo());
		return Replies.run(() -> log(caller, tool, Inputs.text(agent_role), Inputs.text(summary), Inputs.text(changed),
				item_ids, Inputs.optional(next_role), Inputs.optional(handoff_note), Inputs.optional(branch),
				Inputs.optional(pr), Boolean.TRUE.equals(keep_claim), task_id));
	}

	private String log(Caller caller, String tool, String role, String summary, String changed, List<Long> itemIds,
			String nextRole, String handoffNote, String branch, String pr, boolean keepClaim, Long taskId) {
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
		Secrets.checkNoSecrets(summary, changed, handoffNote, branch, pr);

		List<Long> ids = Inputs.ids(itemIds);
		record Done(long id, ClaimDto released) {
		}
		long now = this.clock.millis();
		Done done = this.transaction.execute(tx -> {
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
			long logId = this.logs.insert(new NewLogDto(project, caller.member(), role, tool, summary, changed,
					nextRole, handoffNote, branch, pr, ids, now, taskId));
			ClaimDto mine = (branch == null || keepClaim) ? null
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
		if (taskId != null) {
			reply.append(" 할 일(#").append(taskId).append(")에 붙였다.");
			if (pr == null) {
				reply.append(" PR을 올렸으면 pr에 번호를 적어 다시 남긴다.");
			}
			reply.append(" 일이 끝나면 사람에게 화면에서 끝내기를 눌러 달라고 한다.");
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

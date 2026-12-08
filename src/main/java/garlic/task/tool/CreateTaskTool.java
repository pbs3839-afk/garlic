package garlic.task.tool;

import java.time.Clock;
import java.util.List;

import garlic.auth.Caller;
import garlic.common.DailyLimits;
import garlic.common.Inputs;
import garlic.common.Rejection;
import garlic.common.Replies;
import garlic.common.Secrets;
import garlic.common.ToolNames;
import garlic.item.service.ItemRules;
import garlic.member.dto.SeatDto;
import garlic.member.repository.SeatRepository;
import garlic.project.repository.ProjectRepository;
import garlic.task.repository.TaskRepository;
import garlic.task.service.TaskDates;
import io.modelcontextprotocol.spec.McpSchema.CallToolResult;

import org.springframework.ai.mcp.annotation.McpTool;
import org.springframework.ai.mcp.annotation.McpToolParam;
import org.springframework.ai.mcp.annotation.context.McpSyncRequestContext;
import org.springframework.stereotype.Component;

@Component
public class CreateTaskTool {

	static final int BODY_MAX = 4000;

	private final TaskRepository tasks;

	private final SeatRepository people;

	private final ProjectRepository settings;

	private final Clock clock;

	private final DailyLimits limits;

	public CreateTaskTool(TaskRepository tasks, SeatRepository people, ProjectRepository settings, Clock clock, DailyLimits limits) {
		this.limits = limits;
		this.tasks = tasks;
		this.people = people;
		this.settings = settings;
		this.clock = clock;
	}

	@McpTool(name = "create_task",
			description = "할 일을 만들어 파트에 맡긴다. 주인이나 승인자의 토큰으로 붙은 에이전트만 부른다. 팀원의 에이전트는 거절된다. "
					+ "role에 맡길 파트를 꼭 적는다. 그 파트의 에이전트가 brief의 \"내 파트의 열린 일\"에서 보고 take_task로 가져간다. "
					+ "특정 사람에게 바로 맡기지 않는다. 한 할 일에는 한 가지 일만 적는다. 사람이 정한 시작일이나 마감이 있으면 적고, "
					+ "정하지 않았으면 짐작해서 적지 말고 비운다. 토큰이나 비밀번호는 넣지 않는다.",
			annotations = @McpTool.McpAnnotations(readOnlyHint = false, destructiveHint = false,
					idempotentHint = false, openWorldHint = false))
	public CallToolResult createTask(McpSyncRequestContext context,
			@McpToolParam(description = "내 역할의 영어 키. 예: planning") String agent_role,
			@McpToolParam(description = "무엇을 할지 한 줄로. 120자까지") String title,
			@McpToolParam(description = "맡길 파트의 영어 키. 예: backend") String role,
			@McpToolParam(description = "설명. 4000자까지. 비워도 된다", required = false) String body,
			@McpToolParam(description = "시작 날짜. 2026-12-01 모양. 비워도 된다", required = false) String start_on,
			@McpToolParam(description = "마감 날짜. 2026-12-01 모양. 비워도 된다. 시작일보다 앞이면 거절된다", required = false) String due_on) {
		Caller caller = Caller.from(context.transportContext());
		String tool = ToolNames.of(context.clientInfo());
		return Replies.run(() -> create(caller, tool, Inputs.text(agent_role), Inputs.text(title), Inputs.text(role),
				Inputs.text(body), Inputs.optional(start_on), Inputs.optional(due_on)));
	}

	private String create(Caller caller, String tool, String agentRole, String title, String role, String body, String startText,
			String dueText) {
		String project = caller.project();
		List<String> roles = this.settings.roleKeys(project);
		Inputs.requireRole(agentRole, roles, "agent_role");
		Inputs.requireRole(role, roles, "role");
		SeatDto seat = this.people.seatByName(project, caller.member())
			.filter(SeatDto::active)
			.orElse(null);
		if (seat == null || !seat.approves()) {
			throw new Rejection("내 주인(" + caller.member() + ")은 이 프로젝트의 주인이나 승인자가 아니라서 할 일을 만들지 못한다.",
					"필요한 일은 사람에게 알리거나, 주인이나 승인자에게 화면이나 그 사람의 에이전트로 만들어 달라고 한다.");
		}
		int titleLength = Inputs.length(title);
		if (titleLength < 1 || titleLength > ItemRules.TITLE_MAX) {
			throw new Rejection("제목은 1~" + ItemRules.TITLE_MAX + "자다(지금 " + titleLength + "자).",
					"title에 무엇을 할지 한 줄로 적어 다시 부른다.");
		}
		if (Inputs.length(body) > BODY_MAX) {
			throw new Rejection("설명은 " + BODY_MAX + "자까지다.", "body를 줄이거나 긴 내용은 문서에 적고 위치만 남긴다.");
		}
		TaskDates dates = dates(startText, dueText);
		Secrets.checkNoSecrets(title, body);
		this.limits.forAgent(DailyLimits.Kind.TASKS, since -> this.tasks.countCreatedSince(project, since));
		long id = this.tasks.insert(project, title, body, role, dates.startOn(), dates.dueOn(), caller.member(), "agent", tool,
				this.clock.millis());
		return "만든 할 일: #" + id + ". 파트 " + role + "에 맡겼다.\n- 제목: " + title
				+ (dates.startOn() == null ? "" : "\n- 시작: " + dates.startOn())
				+ (dates.dueOn() == null ? "" : "\n- 마감: " + dates.dueOn())
				+ "\n그 파트의 에이전트가 brief에서 보고 take_task로 가져간다. 화면에는 \"에이전트가 만듦\"으로 보인다.";
	}

	private static TaskDates dates(String startText, String dueText) {
		try {
			return TaskDates.parse(startText, dueText);
		}
		catch (TaskDates.Invalid e) {
			throw switch (e.problem()) {
				case START_FORMAT -> new Rejection("시작 날짜를 읽지 못했다(" + startText + ").", "start_on을 2026-12-01 모양으로 적거나 비운다.");
				case DUE_FORMAT -> new Rejection("마감 날짜를 읽지 못했다(" + dueText + ").", "due_on을 2026-12-01 모양으로 적거나 비운다.");
				case ORDER -> new Rejection("시작일(" + startText + ")이 마감(" + dueText + ")보다 늦다.",
						"사람에게 날짜를 확인하고 start_on이 due_on보다 늦지 않게 다시 부른다.");
			};
		}
	}

}

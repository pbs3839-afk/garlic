package garlic.task.tool;

import garlic.auth.Caller;
import garlic.common.HiddenLetters;
import garlic.common.Inputs;
import garlic.common.Rejection;
import garlic.common.Replies;
import garlic.common.Secrets;
import garlic.common.ToolNames;
import garlic.item.service.ItemRules;
import garlic.task.service.CreateTaskService;
import garlic.task.service.CreateTaskService.Created;
import garlic.task.service.CreateTaskService.Refused;
import garlic.task.service.CreateTaskService.Request;
import garlic.task.service.TaskDates;
import io.modelcontextprotocol.spec.McpSchema.CallToolResult;

import org.springframework.ai.mcp.annotation.McpTool;
import org.springframework.ai.mcp.annotation.McpToolParam;
import org.springframework.ai.mcp.annotation.context.McpSyncRequestContext;
import org.springframework.stereotype.Component;

@Component
public class CreateTaskTool {

	private final CreateTaskService creating;

	public CreateTaskTool(CreateTaskService creating) {
		this.creating = creating;
	}

	@McpTool(name = "create_task",
			description = "할 일을 만들어 파트에 맡긴다. 주인이나 승인자의 에이전트만 부른다. 한 할 일에는 한 가지 일만 적고, 사람이 정하지 않은 날짜는 짐작해 적지 않는다. 토큰이나 비밀번호는 넣지 않는다.",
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
		return Replies.run(() -> create(caller, tool, Inputs.text(agent_role), new Request(HiddenLetters.text(title), HiddenLetters.text(body),
				Inputs.text(role), Inputs.optional(start_on), Inputs.optional(due_on))));
	}

	private String create(Caller caller, String tool, String agentRole, Request request) {
		Created made;
		try {
			made = this.creating.byAgent(caller.project(), caller.member(), tool, agentRole, request);
		}
		catch (Refused refused) {
			throw rejection(refused, caller, agentRole, request);
		}
		catch (TaskDates.Invalid e) {
			throw rejection(e.problem(), request.startOn(), request.dueOn());
		}
		TaskDates dates = made.dates();
		return "만든 할 일: #" + made.id() + ". 파트 " + request.role() + "에 맡겼다.\n- 제목: " + request.title()
				+ (dates.startOn() == null ? "" : "\n- 시작: " + dates.startOn())
				+ (dates.dueOn() == null ? "" : "\n- 마감: " + dates.dueOn())
				+ "\n그 파트의 에이전트가 brief에서 보고 take_task로 가져간다. 화면에는 \"에이전트가 만듦\"으로 보인다.";
	}

	/** 까닭마다 에이전트가 읽고 스스로 고칠 문장. */
	private static Rejection rejection(Refused refused, Caller caller, String agentRole, Request request) {
		return switch (refused.problem()) {
			case UNKNOWN_AGENT_ROLE -> Inputs.unknownRole(agentRole, refused.known(), "agent_role");
			case UNKNOWN_ROLE -> Inputs.unknownRole(request.role(), refused.known(), "role");
			case NOT_APPROVER -> new Rejection("내 주인(" + caller.member() + ")은 이 프로젝트의 주인이나 승인자가 아니라서 할 일을 만들지 못한다.",
					"필요한 일은 사람에게 알리거나, 주인이나 승인자에게 화면이나 그 사람의 에이전트로 만들어 달라고 한다.");
			case TITLE -> new Rejection(
					"제목은 1~" + ItemRules.TITLE_MAX + "자다(지금 " + Inputs.length(request.title()) + "자).",
					"title에 무엇을 할지 한 줄로 적어 다시 부른다.");
			case BODY -> new Rejection("설명은 " + CreateTaskService.BODY_MAX + "자까지다.", "body를 줄이거나 긴 내용은 문서에 적고 위치만 남긴다.");
			case SECRET -> Secrets.rejection();
		};
	}

	private static Rejection rejection(TaskDates.Problem problem, String startText, String dueText) {
		return switch (problem) {
			case START_FORMAT -> new Rejection("시작 날짜를 읽지 못했다(" + startText + ").", "start_on을 2026-12-01 모양으로 적거나 비운다.");
			case DUE_FORMAT -> new Rejection("마감 날짜를 읽지 못했다(" + dueText + ").", "due_on을 2026-12-01 모양으로 적거나 비운다.");
			case ORDER -> new Rejection("시작일(" + startText + ")이 마감(" + dueText + ")보다 늦다.",
					"사람에게 날짜를 확인하고 start_on이 due_on보다 늦지 않게 다시 부른다.");
		};
	}

}

package garlic.task.tool;

import garlic.auth.Caller;
import garlic.common.Inputs;
import garlic.common.Rejection;
import garlic.common.Replies;
import garlic.common.ToolNames;
import garlic.task.dto.TaskDto;
import garlic.task.service.TakeTaskService;
import garlic.task.service.TakeTaskService.Refused;
import garlic.task.service.TakeTaskService.Taken;
import io.modelcontextprotocol.spec.McpSchema.CallToolResult;

import org.springframework.ai.mcp.annotation.McpTool;
import org.springframework.ai.mcp.annotation.McpToolParam;
import org.springframework.ai.mcp.annotation.context.McpSyncRequestContext;
import org.springframework.stereotype.Component;

@Component
public class TakeTaskTool {

	private final TakeTaskService taking;

	public TakeTaskTool(TakeTaskService taking) {
		this.taking = taking;
	}

	@McpTool(name = "take_task",
			description = "brief의 내 파트의 열린 일 하나를 가져간다. 담당은 내 주인이 된다. 가져간 뒤 claim_area와 log_work의 task_id에 그 번호를 적는다.",
			annotations = @McpTool.McpAnnotations(readOnlyHint = false, destructiveHint = false,
					idempotentHint = true, openWorldHint = false))
	public CallToolResult takeTask(McpSyncRequestContext context,
			@McpToolParam(description = "내 역할의 영어 키. 예: backend. 할 일의 파트와 같아야 한다") String agent_role,
			@McpToolParam(description = "가져갈 할 일의 번호. # 없이 숫자만") Long task_id) {
		Caller caller = Caller.from(context.transportContext());
		String tool = ToolNames.of(context.clientInfo());
		return Replies.run(() -> take(caller, tool, Inputs.text(agent_role), task_id));
	}

	private String take(Caller caller, String tool, String agentRole, Long taskId) {
		String owner = caller.member();
		Taken taken;
		try {
			taken = this.taking.byAgent(caller.project(), owner, tool, agentRole, taskId);
		}
		catch (Refused refused) {
			throw rejection(refused, owner, agentRole, taskId);
		}
		TaskDto task = taken.task();
		if (taken.already()) {
			return alreadyMine(owner, task);
		}
		return "가져갔다: 할 일(#" + task.id() + ") " + Inputs.oneLine(task.title()) + ". 담당은 내 주인(" + owner + ")이다."
				+ "\nclaim_area와 log_work의 task_id에 이 번호(#" + task.id() + ")를 적는다. PR을 올리면 log_work에 task_id와 pr을 같이 적는다. 일이 끝나면 사람에게 화면에서 끝내기를 눌러 달라고 한다.";
	}

	private static String alreadyMine(String owner, TaskDto task) {
		return "이미 내 주인(" + owner + ")이 맡은 일이다: 할 일(#" + task.id() + ") " + Inputs.oneLine(task.title())
				+ ".\nclaim_area와 log_work의 task_id에 이 번호(#" + task.id() + ")를 적는다.";
	}

	/** 까닭마다 에이전트가 읽고 스스로 고칠 문장. */
	private static Rejection rejection(Refused refused, String owner, String agentRole, Long taskId) {
		TaskDto task = refused.task();
		return switch (refused.problem()) {
			case UNKNOWN_AGENT_ROLE -> Inputs.unknownRole(agentRole, refused.known(), "agent_role");
			case NO_ID -> new Rejection("할 일 번호가 없다.", "task_id에 brief의 \"내 파트의 열린 일\"에 있는 번호를 적는다.");
			case NOT_FOUND -> new Rejection("이 프로젝트에 없는 할 일 번호다(#" + taskId + ").",
					"brief의 \"내 파트의 열린 일\"에서 번호를 다시 확인한다.");
			case CLOSED -> new Rejection("이미 끝났거나 취소한 할 일이다(#" + taskId + ").", "brief의 \"내 파트의 열린 일\"에서 다른 일을 고른다.");
			case TAKEN -> new Rejection("이미 다른 사람이 맡은 일이다(#" + taskId + ", 담당 " + task.assignee() + ").",
					"다른 일을 고르거나, 넘겨받아야 하면 사람에게 알린다. 담당을 푸는 것은 담당자나 주인, 승인자가 화면에서 한다.");
			case NO_ROLE -> new Rejection("파트를 정하지 않은 할 일이다(#" + taskId + ").",
					"파트가 없는 일은 사람이 화면에서 가져간다. 내 파트의 일이면 사람에게 파트를 정해 달라고 한다.");
			case OTHER_ROLE -> new Rejection("다른 파트(" + task.role() + ")의 할 일이다(#" + taskId + "). 에이전트는 자기 파트의 일만 가져간다.",
					"brief의 \"내 파트의 열린 일\"에서 " + agentRole + " 일을 고른다.");
			case NOT_SEATED -> new Rejection("내 주인(" + owner + ")은 로그인해 이 프로젝트에 들어온 사람이 아니라서 담당이 될 수 없다.",
					"주인에게 초대를 받아 로그인한 뒤 그 사람의 에이전트 토큰으로 다시 부른다.");
			case CHANGED -> new Rejection("그 사이 다른 사람이 이 할 일을 바꿨다(#" + taskId + ").", "brief를 다시 불러 지금 상태를 보고 고른다.");
		};
	}

}

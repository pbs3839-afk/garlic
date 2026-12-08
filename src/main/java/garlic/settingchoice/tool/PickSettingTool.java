package garlic.settingchoice.tool;

import java.util.stream.Collectors;

import garlic.auth.Caller;
import garlic.common.Rejection;
import garlic.common.Replies;
import garlic.settingchoice.dto.PickResult;
import garlic.settingchoice.service.SettingChoiceService;
import garlic.settingchoice.service.SettingChoiceService.PickRefused;
import io.modelcontextprotocol.spec.McpSchema.CallToolResult;

import org.springframework.ai.mcp.annotation.McpTool;
import org.springframework.ai.mcp.annotation.McpToolParam;
import org.springframework.ai.mcp.annotation.context.McpSyncRequestContext;
import org.springframework.stereotype.Component;

@Component
public class PickSettingTool {

	private final SettingChoiceService choices;

	public PickSettingTool(SettingChoiceService choices) {
		this.choices = choices;
	}

	@McpTool(name = "pick_setting",
			description = "내 주인(토큰의 주인)이 쓸 선택 세팅을 고르거나 푼다. 사람이 고르라거나 풀라고 시켰을 때만 부른다. 에이전트가 스스로 고르지 않는다. "
					+ "고를 수 있는 것은 list_settings의 \"골라 쓸 수 있는 선택 세팅\"에 있는 번호다. 필수 세팅은 모두가 쓰니 고르거나 풀지 않는다. "
					+ "하나만 고르는 묶음에서 다른 것을 고르면 앞에 고른 것은 풀린다. "
					+ "고른 세팅은 다음 list_settings부터 \"내가 고른 선택 세팅\"에 본문까지 나온다.",
			annotations = @McpTool.McpAnnotations(readOnlyHint = false, destructiveHint = false,
					idempotentHint = true, openWorldHint = false))
	public CallToolResult pickSetting(McpSyncRequestContext context,
			@McpToolParam(description = "고르거나 풀 선택 세팅의 번호. # 없이 숫자만") Long id,
			@McpToolParam(description = "true면 고르고 false면 푼다. 비우면 true", required = false) Boolean picked) {
		Caller caller = Caller.from(context.transportContext());
		return Replies.run(() -> pick(caller, id, picked == null || picked));
	}

	private String pick(Caller caller, Long id, boolean picked) {
		if (id == null) {
			throw new Rejection("세팅 번호가 없다.", "id에 list_settings의 \"골라 쓸 수 있는 선택 세팅\"에 있는 번호를 적는다.");
		}
		PickResult result;
		try {
			result = this.choices.pick(caller.project(), caller.member(), id, picked, SettingChoiceService.VIA_AGENT);
		}
		catch (PickRefused refused) {
			throw switch (refused.problem()) {
				case NOT_FOUND -> new Rejection("이 프로젝트에 없는 세팅 번호다(#" + id + ").",
						"list_settings를 불러 번호를 다시 확인한다.");
				case NOT_USABLE -> new Rejection("승인되지 않았거나 폐기된 세팅이다(#" + id + ").",
						"list_settings의 \"골라 쓸 수 있는 선택 세팅\"에 있는 번호만 고른다.");
				case REQUIRED -> new Rejection("필수 세팅이다(#" + id + "). 그 역할의 모두가 쓰니 고르거나 풀지 않는다.",
						"선택으로 바꿔야 하면 사람에게 알린다. 승인자가 화면에서 바꾼다.");
			};
		}
		StringBuilder text = new StringBuilder(result.picked() ? "골랐다: " : "풀었다: ");
		text.append("세팅(#").append(result.itemId()).append(") ").append(result.title())
			.append(". 고른 사람은 내 주인(").append(caller.member()).append(")이다.");
		if (result.group() != null) {
			text.append("\n묶음: ").append(result.group().label())
				.append(result.group().one() ? " (하나만 고른다)" : " (여러 개 고를 수 있다)");
		}
		if (!result.released().isEmpty()) {
			text.append("\n같은 묶음에서 앞에 고른 것을 풀었다: ")
				.append(result.released().stream().map(released -> "#" + released).collect(Collectors.joining(", ")));
		}
		text.append("\nlist_settings를 다시 불러 바뀐 목록을 본다.");
		return text.toString();
	}

}

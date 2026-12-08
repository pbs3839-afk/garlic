package garlic.item.tool;

import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import garlic.auth.Caller;
import garlic.common.Inputs;
import garlic.common.Replies;
import garlic.item.dto.ItemLineDto;
import garlic.item.dto.SettingItemDto;
import garlic.item.repository.ItemRepository;
import garlic.project.repository.ProjectRepository;
import garlic.settingwatch.dto.VersionNotice;
import garlic.settingwatch.service.SettingWatch;
import io.modelcontextprotocol.spec.McpSchema.CallToolResult;

import org.springframework.ai.mcp.annotation.McpTool;
import org.springframework.ai.mcp.annotation.McpToolParam;
import org.springframework.ai.mcp.annotation.context.McpSyncRequestContext;
import org.springframework.stereotype.Component;

@Component
public class ListSettingsTool {

	static final int BODY_MAX = 1000;

	private final ItemRepository items;

	private final ProjectRepository settings;

	private final SettingWatch watches;

	public ListSettingsTool(ItemRepository items, ProjectRepository settings, SettingWatch watches) {
		this.items = items;
		this.settings = settings;
		this.watches = watches;
	}

	@McpTool(name = "list_settings",
			description = "내 역할이 쓰기로 한 AI 세팅(스킬, 플러그인, MCP 서버 같은 것)의 목록을 돌려준다. 내 컴퓨터의 세팅이 팀과 같은지 볼 때 부른다. "
					+ "사람이 승인한 세팅만 번호, 이름, 쓰는 역할, 요약, 본문까지 준다. 출처와 고정한 버전은 본문에 있다. "
					+ "더 새 버전이 있으면 본문 아래에 새 버전 있음과 릴리스 노트를 적는다. "
					+ "승인 전의 세팅은 제목과 요약만 따로 주고, 아직 쓰지 않는다. "
					+ "새 세팅은 add_item으로 제안하고 사람이 승인한다. 본문에 출처와 고정한 버전을 적는다.",
			annotations = @McpTool.McpAnnotations(readOnlyHint = true, destructiveHint = false,
					idempotentHint = true, openWorldHint = false))
	public CallToolResult listSettings(McpSyncRequestContext context,
			@McpToolParam(description = "내 역할의 영어 키. 예: backend, frontend, qa") String role) {
		Caller caller = Caller.from(context.transportContext());
		return Replies.run(() -> list(caller.project(), Inputs.text(role)));
	}

	private String list(String project, String role) {
		Inputs.requireRole(role, this.settings.roleKeys(project), "role");
		List<SettingItemDto> approved = this.items.approvedSettings(project, role);
		List<ItemLineDto> waiting = this.items.notApprovedSettings(project, role);
		List<String> kinds = this.settings.settingKindKeys(project);

		StringBuilder text = new StringBuilder("AI 세팅 " + approved.size() + "건 (프로젝트: " + project + ", 역할: " + role
				+ ")\n");
		if (approved.isEmpty()) {
			text.append("없음. 이 역할이 쓰기로 승인된 세팅이 아직 없다.\n");
		}
		else {
			Map<Long, VersionNotice> notices = this.watches.notices(project, role).stream()
				.collect(Collectors.toMap(VersionNotice::itemId, notice -> notice));
			text.append("사람이 승인한 세팅이다. 출처와 고정한 버전은 본문에 있다. 내 컴퓨터의 것이 이와 다르면 사람에게 알린다.\n\n");
			text.append(approved.stream().map(item -> setting(item, notices.get(item.id()))).collect(Collectors.joining("\n\n")));
			text.append("\n");
		}
		if (!waiting.isEmpty()) {
			text.append("\n승인 전 ").append(waiting.size()).append("건. 아직 쓰지 않는다. 사람이 승인하면 위 목록에 나온다.\n");
			text.append(waiting.stream()
				.map(line -> "#" + line.id() + " | " + line.kind() + " | " + line.title() + " | " + line.summary())
				.collect(Collectors.joining("\n")));
			text.append("\n");
		}
		text.append("\n");
		if (kinds.isEmpty()) {
			text.append("이 프로젝트에는 지금 AI 세팅을 받는 종류가 없다. 새 세팅이 필요하면 사람에게 알린다.");
		}
		else {
			text.append("새 세팅은 add_item으로 제안한다. kind에 적을 값: ")
				.append(String.join(", ", kinds))
				.append(". 본문에 출처와 고정한 버전을 적는다.");
		}
		return text.toString();
	}

	private static String setting(SettingItemDto setting, VersionNotice notice) {
		StringBuilder text = new StringBuilder("세팅(#" + setting.id() + ") | " + setting.title() + " | 역할: "
				+ String.join(", ", setting.roles()) + "\n  요약: " + setting.summary());
		String body = setting.body().strip();
		if (!body.isEmpty()) {
			boolean cut = body.codePointCount(0, body.length()) > BODY_MAX;
			String shown = cut ? body.substring(0, body.offsetByCodePoints(0, BODY_MAX)) : body;
			text.append("\n  본문:\n    ").append(shown.replace("\n", "\n    "));
			if (cut) {
				text.append("\n    (본문이 길어 ").append(BODY_MAX).append("자까지만 실었다. 나머지는 get_item으로 본다.)");
			}
		}
		if (notice != null) {
			text.append("\n  새 버전 있음: ").append(notice.pinned()).append(" → ").append(notice.latest());
			if (notice.notesUrl() != null) {
				text.append("\n  릴리스 노트: ").append(notice.notesUrl());
			}
		}
		return text.toString();
	}

}

package garlic.skillsuggest.tool;

import java.util.List;

import garlic.auth.Caller;
import garlic.common.Replies;
import garlic.common.ToolNames;
import garlic.item.entity.ItemStatus;
import garlic.skillsuggest.dto.RecommendRequest;
import garlic.skillsuggest.dto.Recommended;
import garlic.skillsuggest.service.SkillSuggestService;
import io.modelcontextprotocol.spec.McpSchema.CallToolResult;

import org.springframework.ai.mcp.annotation.McpTool;
import org.springframework.ai.mcp.annotation.McpToolParam;
import org.springframework.ai.mcp.annotation.context.McpSyncRequestContext;
import org.springframework.stereotype.Component;

@Component
public class RecommendSettingTool {

	private final SkillSuggestService suggest;

	public RecommendSettingTool(SkillSuggestService suggest) {
		this.suggest = suggest;
	}

	@McpTool(name = "recommend_setting",
			description = "find_skills로 찾은 GitHub 스킬 하나를 이 팀의 AI 세팅 후보로 추천한다. 내 파트의 \"스킬 추천\"이 켜져 있어야 한다. "
					+ "서버가 저장소 조건을 다시 보고, 지금 커밋에 고정한 주소로 AI 세팅 항목을 늘 검토 대기로 넣는다. 바깥 스킬의 본문은 넣지 않는다. "
					+ "사람이 승인 화면에서 원문을 읽고 승인해야 선택 세팅이 된다. 그 전에는 아무도 쓰지 않는다. "
					+ "이미 추천했거나 반려된 스킬은 다시 올리지 못한다. 토큰이나 비밀번호는 넣지 않는다.",
			annotations = @McpTool.McpAnnotations(readOnlyHint = false, destructiveHint = false,
					idempotentHint = false, openWorldHint = true))
	public CallToolResult recommendSetting(McpSyncRequestContext context,
			@McpToolParam(description = "내 역할의 영어 키. 예: frontend") String role,
			@McpToolParam(description = "find_skills가 준 repo. owner/name 모양") String repo,
			@McpToolParam(description = "find_skills가 준 path. SKILL.md로 끝난다") String path,
			@McpToolParam(description = "한국어 한 줄. 무엇을 하는 스킬인지. 120자까지. 예: React 컴포넌트 시험을 쓰는 순서를 알려 주는 스킬") String title,
			@McpToolParam(description = "한국어 두 문장 이내. 스킬이 하는 일을 내 말로 요약. 300자까지") String summary,
			@McpToolParam(description = "이 팀의 일에 왜 맞는지. brief의 할 일이나 작업 기록에서 본 근거를 적는다. 1000자까지") String reason,
			@McpToolParam(description = "이 세팅을 받을 파트의 영어 키들. 비우면 role 하나", required = false) List<String> roles) {
		Caller caller = Caller.from(context.transportContext());
		String tool = ToolNames.of(context.clientInfo());
		return Replies.run(() -> reply(this.suggest.recommend(caller.project(), caller.member(), tool,
				new RecommendRequest(role, repo, path, title, summary, reason, roles))));
	}

	private static String reply(Recommended done) {
		return "추천을 올렸다: 항목 #" + done.itemId() + " (분류 " + done.kind() + ", 상태 " + Replies.status(ItemStatus.REVIEW) + ").\n"
				+ "고정한 출처: " + done.url() + "\n"
				+ "사람이 승인 화면에서 원문을 읽고 승인하기 전에는 아무도 쓰지 않는다. 스킬을 내려받거나 깔지 않는다.";
	}

}

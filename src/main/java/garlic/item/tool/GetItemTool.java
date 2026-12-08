package garlic.item.tool;

import garlic.auth.Caller;
import garlic.common.Rejection;
import garlic.common.Replies;
import garlic.item.repository.ItemRepository;
import io.modelcontextprotocol.spec.McpSchema.CallToolResult;

import org.springframework.ai.mcp.annotation.McpTool;
import org.springframework.ai.mcp.annotation.McpToolParam;
import org.springframework.ai.mcp.annotation.context.McpSyncRequestContext;
import org.springframework.stereotype.Component;

@Component
public class GetItemTool {

	private final ItemRepository items;

	public GetItemTool(ItemRepository items) {
		this.items = items;
	}

	@McpTool(name = "get_item",
			description = "항목 하나를 본문까지 돌려준다. 목록에서 제목과 요약을 보고, 필요한 항목만 이 도구로 연다. "
					+ "폐기된 항목이면 그 항목을 대신하는 항목의 번호를 같이 알려 준다.",
			annotations = @McpTool.McpAnnotations(readOnlyHint = true, destructiveHint = false,
					idempotentHint = true, openWorldHint = false))
	public CallToolResult getItem(McpSyncRequestContext context,
			@McpToolParam(description = "항목 번호. # 없이 숫자만") Long id) {
		Caller caller = Caller.from(context.transportContext());
		return Replies.run(() -> {
			if (id == null) {
				throw new Rejection("항목 번호가 없다.", "id에 숫자를 적어 다시 부른다.");
			}
			return this.items.find(caller.project(), id)
				.map(Replies::item)
				.orElseThrow(() -> new Rejection("이 프로젝트에 없는 항목 번호다(#" + id + ").", "search_items로 번호를 다시 찾는다."));
		});
	}

}

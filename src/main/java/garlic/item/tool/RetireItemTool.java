package garlic.item.tool;

import java.time.Clock;

import garlic.auth.Caller;
import garlic.common.Rejection;
import garlic.common.Replies;
import garlic.item.dto.ItemDto;
import garlic.item.entity.ItemStatus;
import garlic.item.repository.ItemRepository;
import garlic.project.dto.KindRuleDto;
import garlic.project.repository.ProjectRepository;
import io.modelcontextprotocol.spec.McpSchema.CallToolResult;

import org.springframework.ai.mcp.annotation.McpTool;
import org.springframework.ai.mcp.annotation.McpToolParam;
import org.springframework.ai.mcp.annotation.context.McpSyncRequestContext;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

@Component
public class RetireItemTool {

	private static final String PROPOSE = "바꾸려면 add_item의 replaces에 이 번호를 적어 대체 제안을 올린다. 사람이 승인하면 이 항목이 폐기된다.";

	private final ItemRepository items;

	private final ProjectRepository settings;

	private final TransactionTemplate transaction;

	private final Clock clock;

	public RetireItemTool(ItemRepository items, ProjectRepository settings, TransactionTemplate transaction, Clock clock) {
		this.items = items;
		this.settings = settings;
		this.transaction = transaction;
		this.clock = clock;
	}

	@McpTool(name = "retire_item",
			description = "내 주인이 만든 유효 항목을 폐기하고 대신하는 항목을 잇는다. add_item으로 새 항목을 먼저 넣는다. 사람이 승인한 항목, 승인이 필요한 종류의 항목, 남의 항목은 폐기하지 못하니 add_item의 replaces를 쓴다.",
			annotations = @McpTool.McpAnnotations(readOnlyHint = false, destructiveHint = true,
					idempotentHint = false, openWorldHint = false))
	public CallToolResult retireItem(McpSyncRequestContext context,
			@McpToolParam(description = "폐기할 항목의 번호") Long id,
			@McpToolParam(description = "이 항목을 대신하는 유효 항목의 번호") Long replaced_by) {
		Caller caller = Caller.from(context.transportContext());
		return Replies.run(() -> retire(caller, id, replaced_by));
	}

	private String retire(Caller caller, Long id, Long replacedBy) {
		String project = caller.project();
		if (id == null) {
			throw new Rejection("폐기할 항목 번호가 없다.", "id에 숫자를 적어 다시 부른다.");
		}
		if (replacedBy == null) {
			throw new Rejection("대신하는 항목 번호가 없다.", "add_item으로 새 항목을 먼저 넣고 그 번호를 replaced_by에 적어 다시 부른다.");
		}
		if (id.equals(replacedBy)) {
			throw new Rejection("폐기할 항목과 대신하는 항목이 같다.", "replaced_by에 다른 유효 항목의 번호를 적는다.");
		}
		this.transaction.executeWithoutResult(tx -> {
			ItemDto item = this.items.find(project, id)
				.orElseThrow(() -> new Rejection("이 프로젝트에 없는 항목 번호다(#" + id + ").", "search_items로 번호를 다시 찾는다."));
			if (ItemStatus.RETIRED.equals(item.status())) {
				String next = (item.replacedBy() != null) ? " 그 항목을 대신하는 항목: #" + item.replacedBy() + "." : "";
				throw new Rejection("이미 폐기된 항목이다(#" + id + ")." + next, "다시 폐기할 수 없다. 지금 유효한 항목은 search_items로 찾는다.");
			}
			// 종류의 "사람 승인 필요"를 나중에 꺼도 사람이 승인한 항목은 사람만 폐기한다. 승인이 필요한 종류(꺼 둔 종류도)의
			// 항목도 사람만 폐기한다. 두 조건을 모두 본다.
			if (item.approvedBy() != null) {
				throw new Rejection("사람이 승인한 항목은 에이전트가 폐기하지 못한다(승인: " + item.approvedBy() + ").", PROPOSE);
			}
			KindRuleDto kind = this.settings.kindEvenIfOff(project, item.kind())
				.orElseThrow(() -> new IllegalStateException("항목의 종류가 프로젝트에 없다: " + item.kind()));
			if (kind.needsApproval()) {
				throw new Rejection("승인이 필요한 종류(" + kind.label() + ")의 항목은 에이전트가 폐기하지 못한다.", PROPOSE);
			}
			if (!item.author().equals(caller.member())) {
				throw new Rejection("남이 만든 항목이다(만든 사람: " + item.author() + ").", PROPOSE);
			}
			if (!ItemStatus.VALID.equals(item.status())) {
				throw new Rejection("유효 항목만 폐기할 수 있다(#" + id + ", " + Replies.status(item.status()) + ").",
						"사람이 승인하거나 반려할 때까지 기다린다.");
			}
			ItemDto replacement = this.items.find(project, replacedBy)
				.orElseThrow(() -> new Rejection("대신하는 항목이 이 프로젝트에 없다(#" + replacedBy + ").",
						"add_item으로 새 항목을 먼저 넣고 그 번호를 replaced_by에 적는다."));
			if (!ItemStatus.VALID.equals(replacement.status())) {
				throw new Rejection(
						"대신하는 항목이 유효가 아니다(#" + replacedBy + ", " + Replies.status(replacement.status()) + ").",
						"유효한 항목의 번호를 replaced_by에 적는다. 검토 필요 항목이면 사람이 승인한 뒤에 다시 부른다.");
			}
			if (this.items.retireByAgent(project, id, replacedBy, caller.member(), this.clock.millis()) == 0) {
				throw new Rejection("그 사이 다른 쪽이 이 항목을 바꿨다(#" + id + ").", "get_item으로 지금 상태를 다시 보고 부른다.");
			}
		});
		return "폐기한 항목: #" + id + ". 대신하는 항목: #" + replacedBy + ".";
	}

}

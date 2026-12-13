package garlic.item.tool;

import java.util.List;

import garlic.auth.Caller;
import garlic.common.Inputs;
import garlic.common.Rejection;
import garlic.common.Replies;
import garlic.item.dto.ItemLineDto;
import garlic.item.dto.ItemSearchDto;
import garlic.item.entity.ItemStatus;
import garlic.item.service.ItemSearch;
import garlic.project.repository.ProjectRepository;
import io.modelcontextprotocol.spec.McpSchema.CallToolResult;

import org.springframework.ai.mcp.annotation.McpTool;
import org.springframework.ai.mcp.annotation.McpToolParam;
import org.springframework.ai.mcp.annotation.context.McpSyncRequestContext;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@Component
public class SearchItemsTool {

	private static final int DEFAULT_LIMIT = 8;

	private static final int MAX_LIMIT = 25;

	private static final List<String> STATUSES = List.of(ItemStatus.VALID, ItemStatus.REVIEW, ItemStatus.RETIRED);

	private final ItemSearch items;

	private final ProjectRepository settings;

	private final TransactionTemplate reads;

	public SearchItemsTool(ItemSearch items, ProjectRepository settings, PlatformTransactionManager transactions) {
		this.items = items;
		this.settings = settings;
		// 종류, 역할 확인과 찾기를 트랜잭션 하나로 묶는다. 나누면 읽을 때마다 SET autocommit과 COMMIT이 붙는다.
		this.reads = new TransactionTemplate(transactions);
		this.reads.setReadOnly(true);
	}

	@McpTool(name = "search_items",
			description = "제목, 요약, 본문으로 항목을 찾아 한 줄씩 돌려준다. 본문은 get_item으로 연다.",
			annotations = @McpTool.McpAnnotations(readOnlyHint = true, destructiveHint = false,
					idempotentHint = true, openWorldHint = false))
	public CallToolResult searchItems(McpSyncRequestContext context,
			@McpToolParam(description = "찾을 낱말. 띄어 쓴 낱말이 모두 든 항목을 찾고, 없으면 일부가 든 항목을 준다. 낱말은 8개까지 쓴다") String query,
			@McpToolParam(description = "종류의 영어 키로 거른다", required = false) String kind,
			@McpToolParam(description = "역할의 영어 키로 거른다", required = false) String role,
			@McpToolParam(description = ItemStatus.VALID + ", " + ItemStatus.REVIEW + ", " + ItemStatus.RETIRED
					+ " 중 하나. 비우면 " + ItemStatus.VALID, required = false) String status,
			@McpToolParam(description = "돌려줄 건수. 비우면 8, 최대 25", required = false) Integer limit) {
		Caller caller = Caller.from(context.transportContext());
		return Replies.run(() -> this.reads.execute(tx -> search(caller.project(), Inputs.text(query), Inputs.optional(kind),
				Inputs.optional(role), Inputs.optional(status), limit)));
	}

	private String search(String project, String query, String kind, String role, String status, Integer limit) {
		if (query.replaceAll("(?U)\\s+", "").isEmpty()) {
			throw new Rejection("검색어가 비어 있다.", "query에 찾을 낱말을 적어 다시 부른다.");
		}
		// 꺼 둔 종류도 찾는다. 끄면 새로 넣지 못할 뿐, 이미 있는 항목은 남는다(웹 항목 목록과 같다).
		if (kind != null && this.settings.kindEvenIfOff(project, kind).isEmpty()) {
			throw Inputs.unknownKind(kind, this.settings.kindKeys(project), "kind");
		}
		if (role != null) {
			Inputs.requireRole(role, this.settings.roleKeys(project), "role");
		}
		String wanted = (status == null) ? ItemStatus.VALID : status;
		if (!STATUSES.contains(wanted)) {
			throw new Rejection("없는 상태다(" + wanted + ").", "status에 " + ItemStatus.VALID + ", " + ItemStatus.REVIEW
					+ ", " + ItemStatus.RETIRED + " 중 하나를 적는다.");
		}
		int count = (limit == null) ? DEFAULT_LIMIT : Math.max(1, Math.min(MAX_LIMIT, limit));

		ItemSearchDto found = this.items.search(project, query, kind, role, wanted, count);
		List<ItemLineDto> lines = found.lines();
		String unused = found.unusedWords().isEmpty() ? "" : "\n낱말이 많아 앞의 것만 썼다. 쓰지 않은 낱말: "
				+ found.unusedWords().size() + "개.";
		if (lines.isEmpty()) {
			return "결과 없음. " + Replies.status(wanted) + " 항목 가운데 검색어가 든 것이 없다(검색어: " + query + ")." + unused;
		}
		String heading = found.byMeaning() ? lines.size() + "건. 낱말과 뜻이 가까운 것부터 준다."
				: found.everyWord() ? lines.size() + "건"
				: "낱말이 모두 든 항목은 없다. 낱말 일부가 든 항목 " + lines.size() + "건을 많이 든 것부터 준다.";
		return heading + unused + "\n" + Replies.lines(lines);
	}

}

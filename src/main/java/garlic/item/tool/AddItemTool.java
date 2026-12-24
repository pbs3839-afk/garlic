package garlic.item.tool;

import java.util.List;

import garlic.auth.Caller;
import garlic.common.HiddenLetters;
import garlic.common.Inputs;
import garlic.common.Rejection;
import garlic.common.Replies;
import garlic.common.Secrets;
import garlic.item.dto.ItemDto;
import garlic.item.dto.ItemLineDto;
import garlic.item.entity.ItemStatus;
import garlic.item.service.AddItemService;
import garlic.item.service.AddItemService.Added;
import garlic.item.service.AddItemService.Detail;
import garlic.item.service.AddItemService.Problem;
import garlic.item.service.AddItemService.Refused;
import garlic.item.service.AddItemService.Request;
import garlic.item.service.Guards;
import garlic.item.service.ItemRules;
import garlic.item.service.ItemSearch;
import io.modelcontextprotocol.spec.McpSchema.CallToolResult;

import org.springframework.ai.mcp.annotation.McpTool;
import org.springframework.ai.mcp.annotation.McpToolParam;
import org.springframework.ai.mcp.annotation.context.McpSyncRequestContext;
import org.springframework.stereotype.Component;

@Component
public class AddItemTool {

	private static final int SIMILAR_LIMIT = 5;

	private final AddItemService adding;

	private final ItemSearch search;

	public AddItemTool(AddItemService adding, ItemSearch search) {
		this.adding = adding;
		this.search = search;
	}

	@McpTool(name = "add_item",
			description = "팀이 알아야 할 사실이나 결정 하나를 넣는다. 결정, 규칙, 약속 같은 종류는 사람이 승인해야 따른다. 기존 항목을 바꾸려면 replaces에 그 번호를 적는다. 토큰이나 비밀번호는 넣지 않는다.",
			annotations = @McpTool.McpAnnotations(readOnlyHint = false, destructiveHint = false,
					idempotentHint = false, openWorldHint = false))
	public CallToolResult addItem(McpSyncRequestContext context,
			@McpToolParam(description = "한 문장으로 된 사실. 120자까지. 예: 목록은 20건씩 준다") String title,
			@McpToolParam(description = "종류의 영어 키. 예: decision, rule, contract, term") String kind,
			@McpToolParam(description = "이 항목을 알아야 하는 역할의 영어 키. 하나 이상. 모든 역할이 알아야 하면 모두에게 보이는 역할을 적는다(기본 틀에서는 common)") List<String> roles,
			@McpToolParam(description = "두 문장 이내의 요약. 300자까지") String summary,
			@McpToolParam(description = "자세한 내용. 없으면 비운다", required = false) String body,
			@McpToolParam(description = "왜 이렇게 정했는지와 버린 대안. 결정에는 꼭 적는다", required = false) String reason,
			@McpToolParam(description = "이 항목이 대신하려는 기존 항목의 번호", required = false) Long replaces,
			@McpToolParam(description = "규칙을 기계가 지키면 lint, test(둘 다 CI에서 돈다), hook. 없으면 비운다", required = false) String guard,
			@McpToolParam(description = "그 검사가 있는 파일 경로나 CI 잡 이름. guard와 같이 적는다", required = false) String check) {
		Caller caller = Caller.from(context.transportContext());
		return Replies.run(() -> add(caller, new Request(HiddenLetters.text(title), Inputs.text(kind), roles, HiddenLetters.text(summary),
				HiddenLetters.text(body), HiddenLetters.optional(reason), replaces, Guards.of(guard, check))));
	}

	private String add(Caller caller, Request request) {
		Added added;
		try {
			added = this.adding.add(caller.project(), caller.member(), AddItemService.VIA_AGENT, request);
		}
		catch (Refused refused) {
			throw rejection(refused.problem(), refused.detail(), request);
		}

		Long replaces = request.replaces();
		StringBuilder reply = new StringBuilder("넣은 항목: #" + added.id() + ". 상태: " + Replies.status(added.status()) + ".");
		if (ItemStatus.REVIEW.equals(added.status())) {
			reply.append(" 사람이 승인하기 전까지는 팀이 따르지 않는다.");
			if (request.guard() != null) {
				reply.append(" 지키는 검사(" + request.guard().kind() + ")도 사람이 승인해야 믿는다.");
			}
		}
		if (replaces != null) {
			reply.append(" 대신하려는 항목: #").append(replaces).append(". 그 항목은 아직 유효하다.");
		}
		List<ItemLineDto> similar = this.search
			.similarValid(caller.project(), request.kind(), request.title(), request.summary(), added.id(), SIMILAR_LIMIT + 1)
			.stream()
			.filter(line -> replaces == null || line.id() != replaces)
			.limit(SIMILAR_LIMIT)
			.toList();
		if (!similar.isEmpty()) {
			reply.append("\n비슷한 유효 항목이 있다. 내용이 겹치거나 어긋나는지 확인한다.\n").append(Replies.lines(similar));
		}
		return reply.toString();
	}

	/** 까닭마다 에이전트가 읽고 스스로 고칠 문장. */
	private static Rejection rejection(Problem problem, Detail detail, Request request) {
		return switch (problem) {
			case UNKNOWN_KIND -> Inputs.unknownKind(detail.name(), detail.known(), "kind");
			case NO_ROLE -> new Rejection("역할이 하나 이상 필요해요.",
					"roles에 다음 중에서 적어 주세요: " + String.join(", ", detail.known()) + ".");
			case UNKNOWN_ROLE -> Inputs.unknownRole(detail.name(), detail.known(), "roles");
			case LENGTH -> ItemRules.rejection(detail.length());
			case NO_REASON -> new Rejection(detail.name() + "에는 이유가 필요하다.", "reason에 왜 이렇게 정했는지와 버린 대안을 적어 다시 부른다.");
			case SECRET -> Secrets.rejection();
			case GUARD_NOT_ALLOWED -> new Rejection("이 종류(" + detail.name() + ")의 항목은 사람 승인 없이 참고로 들어가서 지키는 검사를 적지 않는다.",
					"guard와 check를 비우거나, 사람이 승인하는 종류(예: rule)로 다시 부른다.");
			case TITLE_TAKEN -> {
				String which = (detail.existing() == null) ? "" : "(#" + detail.existing() + ")";
				yield new Rejection("제목이 같은 유효 항목이 이미 있다" + which + ".",
						"같은 내용이면 넣지 않는다. 바꾸려는 것이면 title을 다르게 적고 replaces에 그 번호를 적어 다시 부른다.");
			}
			case REPLACES_MISSING -> new Rejection("대신할 항목이 이 프로젝트에 없다(#" + request.replaces() + ").",
					"search_items로 지금 유효한 항목의 번호를 찾아 replaces에 적는다.");
			case REPLACES_NOT_VALID -> {
				ItemDto old = detail.old();
				String next = (old.replacedBy() != null) ? " 그 항목을 대신하는 항목: #" + old.replacedBy() + "." : "";
				yield new Rejection("대신할 항목이 유효가 아니다(#" + request.replaces() + ", " + Replies.status(old.status()) + ")." + next,
						"지금 유효한 항목의 번호를 replaces에 적어 다시 부른다.");
			}
			case REPLACES_NEEDS_APPROVAL -> new Rejection(
					"사람이 승인하는 항목(#" + request.replaces() + ")은 승인 없이 들어가는 종류(" + detail.name() + ")로 대신하지 못한다.",
					"바꾸자는 제안이면 kind에 사람이 승인하는 종류(예: rule)를 적어 다시 부르고, 따로 알릴 사실이면 replaces를 비운다.");
			case ALREADY_REPLACED -> new Rejection(
					"대신할 항목(#" + request.replaces() + ")을 이미 대신하는 유효 항목이 있다(#" + detail.existing() + ").",
					"get_item으로 그 항목(#" + detail.existing() + ")을 읽고, 그것을 바꾸려면 replaces에 그 번호를 적어 다시 부른다.");
		};
	}

}

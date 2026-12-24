package garlic.item.tool;

import java.time.Clock;
import java.util.List;

import garlic.auth.Caller;
import garlic.common.DailyLimits;
import garlic.common.HiddenLetters;
import garlic.common.Inputs;
import garlic.common.Rejection;
import garlic.common.Replies;
import garlic.common.Secrets;
import garlic.item.dto.GuardDto;
import garlic.item.dto.ItemDto;
import garlic.item.dto.ItemLineDto;
import garlic.item.dto.NewItemDto;
import garlic.item.entity.ItemStatus;
import garlic.item.repository.ItemRepository;
import garlic.item.service.Guards;
import garlic.item.service.ItemRules;
import garlic.item.service.ItemSearch;
import garlic.project.dto.KindRuleDto;
import garlic.project.repository.ProjectRepository;
import io.modelcontextprotocol.spec.McpSchema.CallToolResult;

import org.springframework.ai.mcp.annotation.McpTool;
import org.springframework.ai.mcp.annotation.McpToolParam;
import org.springframework.ai.mcp.annotation.context.McpSyncRequestContext;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;

@Component
public class AddItemTool {

	private static final int SIMILAR_LIMIT = 5;

	private final ItemRepository items;

	private final ItemSearch search;

	private final ProjectRepository settings;

	private final TransactionTemplate transaction;

	private final Clock clock;

	private final DailyLimits limits;

	public AddItemTool(ItemRepository items, ItemSearch search, ProjectRepository settings, TransactionTemplate transaction,
			Clock clock, DailyLimits limits) {
		this.limits = limits;
		this.items = items;
		this.search = search;
		this.settings = settings;
		this.transaction = transaction;
		this.clock = clock;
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
		return Replies.run(() -> add(caller, HiddenLetters.text(title), Inputs.text(kind), roles, HiddenLetters.text(summary),
				HiddenLetters.text(body), HiddenLetters.optional(reason), replaces, Guards.of(guard, check)));
	}

	private String add(Caller caller, String title, String kindKey, List<String> roleKeys, String summary,
			String body, String reason, Long replaces, GuardDto guard) {
		String project = caller.project();
		KindRuleDto kind = this.settings.kind(project, kindKey)
			.orElseThrow(() -> Inputs.unknownKind(kindKey, this.settings.kindKeys(project), "kind"));
		List<String> roles = Inputs.roles(roleKeys, this.settings.roleKeys(project), "roles");
		ItemRules.checkLengths(title, summary, body, reason);
		if (kind.needsReason() && reason == null) {
			throw new Rejection(kind.label() + "에는 이유가 필요하다.", "reason에 왜 이렇게 정했는지와 버린 대안을 적어 다시 부른다.");
		}
		Secrets.checkNoSecrets(title, summary, body, reason);
		if (guard != null && !kind.needsApproval()) {
			throw new Rejection("이 종류(" + kind.label() + ")의 항목은 사람 승인 없이 참고로 들어가서 지키는 검사를 적지 않는다.",
					"guard와 check를 비우거나, 사람이 승인하는 종류(예: rule)로 다시 부른다.");
		}

		String status = kind.needsApproval() ? ItemStatus.REVIEW : ItemStatus.VALID;
		long id;
		try {
			id = this.transaction.execute(tx -> {
				this.limits.forAgent(DailyLimits.Kind.ITEMS, since -> this.items.countCreatedSince(project, since));
				if (ItemStatus.VALID.equals(status)) {
					this.items.validWithTitle(project, title).ifPresent(existing -> {
						throw titleTaken(existing);
					});
				}
				if (replaces != null) {
					checkReplaceable(project, replaces, kind);
				}
				return this.items.insert(new NewItemDto(project, title, kindKey, status, summary, body,
						reason, caller.member(), replaces, roles,
						this.clock.millis(), guard));
			});
		}
		catch (DuplicateKeyException e) {
			// 확인과 넣기 사이에 다른 호출이 같은 제목이나 같은 항목을 대신하는 유효 항목을 넣었다. DB 오류 대신 무엇이 겹쳤는지 알린다.
			if (replaces != null) {
				this.items.validReplacing(project, replaces).ifPresent(existing -> {
					throw alreadyReplaced(replaces, existing);
				});
			}
			throw titleTaken(this.items.validWithTitle(project, title).orElse(null));
		}

		StringBuilder reply = new StringBuilder("넣은 항목: #" + id + ". 상태: " + Replies.status(status) + ".");
		if (ItemStatus.REVIEW.equals(status)) {
			reply.append(" 사람이 승인하기 전까지는 팀이 따르지 않는다.");
			if (guard != null) {
				reply.append(" 지키는 검사(" + guard.kind() + ")도 사람이 승인해야 믿는다.");
			}
		}
		if (replaces != null) {
			reply.append(" 대신하려는 항목: #").append(replaces).append(". 그 항목은 아직 유효하다.");
		}
		List<ItemLineDto> similar = this.search.similarValid(project, kindKey, title, summary, id, SIMILAR_LIMIT + 1)
			.stream()
			.filter(line -> replaces == null || line.id() != replaces)
			.limit(SIMILAR_LIMIT)
			.toList();
		if (!similar.isEmpty()) {
			reply.append("\n비슷한 유효 항목이 있다. 내용이 겹치거나 어긋나는지 확인한다.\n").append(Replies.lines(similar));
		}
		return reply.toString();
	}

	private void checkReplaceable(String project, long replaces, KindRuleDto kind) {
		ItemDto old = this.items.find(project, replaces)
			.orElseThrow(() -> new Rejection("대신할 항목이 이 프로젝트에 없다(#" + replaces + ").",
					"search_items로 지금 유효한 항목의 번호를 찾아 replaces에 적는다."));
		if (!ItemStatus.VALID.equals(old.status())) {
			String next = (old.replacedBy() != null) ? " 그 항목을 대신하는 항목: #" + old.replacedBy() + "." : "";
			throw new Rejection("대신할 항목이 유효가 아니다(#" + replaces + ", " + Replies.status(old.status()) + ")." + next,
					"지금 유효한 항목의 번호를 replaces에 적어 다시 부른다.");
		}
		// 승인 없이 바로 유효가 되는 항목이 사람만 바꾸는 항목의 자리를 차지하면, 그 뒤의 정식 제안이 막힌다. retire_item과 같은
		// 두 조건을 본다.
		if (!kind.needsApproval() && (old.approvedBy() != null || needsApproval(project, old.kind()))) {
			throw new Rejection("사람이 승인하는 항목(#" + replaces + ")은 승인 없이 들어가는 종류(" + kind.label() + ")로 대신하지 못한다.",
					"바꾸자는 제안이면 kind에 사람이 승인하는 종류(예: rule)를 적어 다시 부르고, 따로 알릴 사실이면 replaces를 비운다.");
		}
		this.items.validReplacing(project, replaces).ifPresent(existing -> {
			throw alreadyReplaced(replaces, existing);
		});
	}

	private boolean needsApproval(String project, String kindKey) {
		return this.settings.kindEvenIfOff(project, kindKey)
			.orElseThrow(() -> new IllegalStateException("항목의 종류가 프로젝트에 없다: " + kindKey))
			.needsApproval();
	}

	private static Rejection alreadyReplaced(long replaces, long existing) {
		return new Rejection("대신할 항목(#" + replaces + ")을 이미 대신하는 유효 항목이 있다(#" + existing + ").",
				"get_item으로 그 항목(#" + existing + ")을 읽고, 그것을 바꾸려면 replaces에 그 번호를 적어 다시 부른다.");
	}

	private static Rejection titleTaken(Long existing) {
		String which = (existing == null) ? "" : "(#" + existing + ")";
		return new Rejection("제목이 같은 유효 항목이 이미 있다" + which + ".",
				"같은 내용이면 넣지 않는다. 바꾸려는 것이면 title을 다르게 적고 replaces에 그 번호를 적어 다시 부른다.");
	}

}

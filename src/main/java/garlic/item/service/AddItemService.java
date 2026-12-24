package garlic.item.service;

import java.time.Clock;
import java.util.List;

import garlic.common.DailyLimits;
import garlic.common.Secrets;
import garlic.item.dto.GuardDto;
import garlic.item.dto.ItemDto;
import garlic.item.dto.NewItemDto;
import garlic.item.entity.ItemStatus;
import garlic.item.repository.ItemRepository;
import garlic.project.dto.KindRuleDto;
import garlic.project.repository.ProjectRepository;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 항목 넣기의 규칙. 화면({@link ItemService})과 add_item 도구가 같이 쓴다. 받지 않는 까닭은 {@link Problem}으로 던지고, 문장은
 * 읽는 쪽(사람, 에이전트)에 맞게 부르는 쪽이 적는다.
 */
@Service
public class AddItemService {

	public static final String VIA_AGENT = ItemRepository.AGENT;

	public static final String VIA_HUMAN = ItemRepository.HUMAN;

	/** 글은 부르는 쪽이 앞뒤 빈칸을 떼어 준다. replaces와 guard는 에이전트만 적는다. */
	public record Request(String title, String kind, List<String> roles, String summary, String body, String reason,
			Long replaces, GuardDto guard) {
	}

	public record Added(long id, String status) {
	}

	/** 받지 않는 까닭. 괄호 안은 {@link Refused}에 같이 담는 값이다. */
	public enum Problem {

		/** 없거나 꺼 둔 종류(known). */
		UNKNOWN_KIND,
		/** 역할을 하나도 적지 않았다(known). */
		NO_ROLE,
		/** 없거나 꺼 둔 역할(name은 그 역할, known). */
		UNKNOWN_ROLE,
		/** 길이가 틀렸다(length). */
		LENGTH,
		/** 이유가 필요한 종류인데 비웠다(name은 종류 이름). */
		NO_REASON,
		/** 비밀 값처럼 보이는 글이 있다. */
		SECRET,
		/** 승인 없이 들어가는 종류에 지키는 검사를 적었다(name은 종류 이름). */
		GUARD_NOT_ALLOWED,
		/** 제목이 같은 유효 항목이 있다(existing. 못 찾으면 null). */
		TITLE_TAKEN,
		/** 대신할 항목이 없다. */
		REPLACES_MISSING,
		/** 대신할 항목이 유효가 아니다(old). */
		REPLACES_NOT_VALID,
		/** 승인 없이 들어가는 종류로 사람이 승인하는 항목을 대신하려 했다(name은 종류 이름). */
		REPLACES_NEEDS_APPROVAL,
		/** 이미 대신하는 유효 항목이 있다(existing). */
		ALREADY_REPLACED

	}

	/** 까닭과 문장에 쓸 값. 까닭에 해당하지 않는 값은 null이다. */
	public static final class Refused extends RuntimeException {

		private final Problem problem;

		private final transient Detail detail;

		Refused(Problem problem, Detail detail) {
			super(problem.name());
			this.problem = problem;
			this.detail = detail;
		}

		public Problem problem() {
			return this.problem;
		}

		public Detail detail() {
			return this.detail;
		}

	}

	public record Detail(String name, List<String> known, ItemRules.BadLength length, Long existing, ItemDto old) {

		static final Detail NONE = new Detail(null, null, null, null, null);

		static Detail known(String name, List<String> known) {
			return new Detail(name, known, null, null, null);
		}

		static Detail name(String name) {
			return new Detail(name, null, null, null, null);
		}

		static Detail length(ItemRules.BadLength length) {
			return new Detail(null, null, length, null, null);
		}

		static Detail existing(Long id) {
			return new Detail(null, null, null, id, null);
		}

		static Detail old(ItemDto old) {
			return new Detail(null, null, null, null, old);
		}

	}

	private final ItemRepository items;

	private final ProjectRepository settings;

	private final TransactionTemplate transaction;

	private final Clock clock;

	private final DailyLimits limits;

	public AddItemService(ItemRepository items, ProjectRepository settings, TransactionTemplate transaction, Clock clock,
			DailyLimits limits) {
		this.items = items;
		this.settings = settings;
		this.transaction = transaction;
		this.clock = clock;
		this.limits = limits;
	}

	/**
	 * 항목을 넣는다. 승인이 필요한 종류면 검토 대기로, 아니면 바로 유효로 들어간다.
	 *
	 * @param project 프로젝트 키
	 * @param author 적은 사람. 에이전트면 그 주인이다
	 * @param via {@link #VIA_HUMAN}이나 {@link #VIA_AGENT}
	 * @param request 넣을 것
	 * @return 만든 항목 번호와 상태
	 * @throws Refused 규칙에 맞지 않을 때. 하루 한도는 {@link DailyLimits}가 부르는 쪽에 맞는 예외로 던진다
	 */
	public Added add(String project, String author, String via, Request request) {
		// 종류, 역할, 길이, 이유, 비밀 값, 지키는 검사를 이 순서로 확인한다
		KindRuleDto kind = this.settings.kind(project, request.kind())
			.orElseThrow(() -> new Refused(Problem.UNKNOWN_KIND,
					Detail.known(request.kind(), this.settings.kindKeys(project))));
		List<String> roles = roles(project, request.roles());
		ItemRules.badLength(request.title(), request.summary(), request.body(), request.reason()).ifPresent(bad -> {
			throw new Refused(Problem.LENGTH, Detail.length(bad));
		});
		if (kind.needsReason() && request.reason() == null) {
			throw new Refused(Problem.NO_REASON, Detail.name(kind.label()));
		}
		if (Secrets.looksLikeSecret(request.title(), request.summary(), request.body(), request.reason())) {
			throw new Refused(Problem.SECRET, Detail.NONE);
		}
		if (request.guard() != null && !kind.needsApproval()) {
			throw new Refused(Problem.GUARD_NOT_ALLOWED, Detail.name(kind.label()));
		}

		// 종류의 규칙이 처음 상태를 정한다
		String status = kind.needsApproval() ? ItemStatus.REVIEW : ItemStatus.VALID;
		try {
			long id = this.transaction.execute(tx -> {
				checkLimit(project, via);
				if (ItemStatus.VALID.equals(status)) {
					this.items.validWithTitle(project, request.title()).ifPresent(existing -> {
						throw new Refused(Problem.TITLE_TAKEN, Detail.existing(existing));
					});
				}
				if (request.replaces() != null) {
					checkReplaceable(project, request.replaces(), kind);
				}
				return this.items.insert(new NewItemDto(project, request.title(), request.kind(), status, request.summary(),
						request.body(), request.reason(), author, request.replaces(), roles, this.clock.millis(),
						request.guard()), via);
			});
			return new Added(id, status);
		}
		catch (DuplicateKeyException e) {
			// 확인과 넣기 사이에 다른 호출이 같은 제목이나 같은 항목을 대신하는 유효 항목을 넣었다. 무엇이 겹쳤는지 알린다.
			if (request.replaces() != null) {
				requireNotReplaced(project, request.replaces());
			}
			throw new Refused(Problem.TITLE_TAKEN,
					Detail.existing(this.items.validWithTitle(project, request.title()).orElse(null)));
		}
	}

	private void checkLimit(String project, String via) {
		if (VIA_HUMAN.equals(via)) {
			this.limits.forPerson(DailyLimits.Kind.ITEMS, since -> this.items.countCreatedSince(project, since));
		}
		else {
			this.limits.forAgent(DailyLimits.Kind.ITEMS, since -> this.items.countCreatedSince(project, since));
		}
	}

	/** 빈 것과 겹치는 것을 빼고, 하나도 없거나 이 프로젝트에 없는 역할이 있으면 거절한다. */
	private List<String> roles(String project, List<String> given) {
		List<String> known = this.settings.roleKeys(project);
		List<String> roles = given == null ? List.of()
				: given.stream().filter(r -> r != null && !r.isBlank()).map(String::trim).distinct().toList();
		if (roles.isEmpty()) {
			throw new Refused(Problem.NO_ROLE, Detail.known(null, known));
		}
		for (String role : roles) {
			if (!known.contains(role)) {
				throw new Refused(Problem.UNKNOWN_ROLE, Detail.known(role, known));
			}
		}
		return roles;
	}

	private void checkReplaceable(String project, long replaces, KindRuleDto kind) {
		ItemDto old = this.items.find(project, replaces)
			.orElseThrow(() -> new Refused(Problem.REPLACES_MISSING, Detail.NONE));
		if (!ItemStatus.VALID.equals(old.status())) {
			throw new Refused(Problem.REPLACES_NOT_VALID, Detail.old(old));
		}
		// 승인 없이 바로 유효가 되는 항목이 사람만 바꾸는 항목의 자리를 차지하면, 그 뒤의 정식 제안이 막힌다. retire_item과 같은
		// 두 조건을 본다.
		if (!kind.needsApproval() && (old.approvedBy() != null || needsApproval(project, old.kind()))) {
			throw new Refused(Problem.REPLACES_NEEDS_APPROVAL, Detail.name(kind.label()));
		}
		requireNotReplaced(project, replaces);
	}

	private void requireNotReplaced(String project, long replaces) {
		this.items.validReplacing(project, replaces).ifPresent(existing -> {
			throw new Refused(Problem.ALREADY_REPLACED, Detail.existing(existing));
		});
	}

	private boolean needsApproval(String project, String kindKey) {
		return this.settings.kindEvenIfOff(project, kindKey)
			.orElseThrow(() -> new IllegalStateException("항목의 종류가 프로젝트에 없다: " + kindKey))
			.needsApproval();
	}

}

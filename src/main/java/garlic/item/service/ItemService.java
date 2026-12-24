package garlic.item.service;

import java.time.Clock;
import java.util.List;
import java.util.Map;

import garlic.common.ApiError;
import garlic.common.ErrorCode;
import garlic.common.DailyLimits;
import garlic.common.HiddenLetters;
import garlic.common.Inputs;
import garlic.common.Pages;
import garlic.common.Secrets;
import garlic.item.dto.GuardChangeRequest;
import garlic.item.dto.GuardDto;
import garlic.item.dto.ItemCreateRequest;
import garlic.item.dto.ItemCreateResponse;
import garlic.item.dto.ItemDetailResponse;
import garlic.item.dto.ItemDto;
import garlic.item.dto.ItemListResponse;
import garlic.item.dto.ItemPageDto;
import garlic.item.dto.ItemRefResponse;
import garlic.item.dto.ItemRetireRequest;
import garlic.item.dto.NewItemDto;
import garlic.item.dto.UnusedRuleDto;
import garlic.item.entity.ItemStatus;
import garlic.item.repository.ItemRepository;
import garlic.login.dto.SignedIn;
import garlic.member.dto.SeatDto;
import garlic.member.repository.SeatRepository;
import garlic.project.dto.KindRuleDto;
import garlic.project.repository.ProjectRepository;
import garlic.worklog.dto.SlippedRuleDto;
import garlic.worklog.repository.WorkLogRepository;
import garlic.worklog.tool.LogWorkTool;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;

import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/** 웹의 팀 지식 화면: 항목 목록과 상세, 사람이 적기, 폐기, 지키는 수단 정하기, 규칙 알림. */
@Service
public class ItemService {

	private static final Logger log = LoggerFactory.getLogger(ItemService.class);

	private static final String CHANGED = "그 사이 다른 사람이 이 항목을 바꿨어요. 목록을 다시 불러온 뒤에 해 주세요.";

	private static final List<String> STATUSES = List.of(ItemStatus.VALID, ItemStatus.REVIEW, ItemStatus.RETIRED);

	private final SeatRepository people;

	private final ItemRepository items;

	private final ProjectRepository settings;

	private final TransactionTemplate transaction;

	private final Clock clock;

	private final DailyLimits limits;

	private final WorkLogRepository logs;

	public ItemService(SeatRepository people, ItemRepository items, ProjectRepository settings, TransactionTemplate transaction,
			Clock clock, DailyLimits limits, WorkLogRepository logs) {
		this.limits = limits;
		this.logs = logs;
		this.people = people;
		this.items = items;
		this.settings = settings;
		this.transaction = transaction;
		this.clock = clock;
	}

	/**
	 * 항목 목록을 한 쪽씩 준다. 최근에 바뀐 것부터다.
	 *
	 * @param me 로그인한 사람
	 * @param project 프로젝트 키
	 * @param status 상태. 비우면 모두
	 * @param kind 분류 키. 비우면 모두
	 * @param role 파트 키. 비우면 모두
	 * @param q 찾을 낱말. 비우면 거르지 않는다
	 * @param offset 건너뛸 수
	 * @param limit 한 쪽의 수
	 * @return 조건에 맞는 전체 수와 이번 쪽의 항목
	 * @throws ApiError 이 프로젝트에 자리가 없거나, 없는 상태·분류·파트를 적었을 때
	 */
	public ItemListResponse items(SignedIn me, String project, String status, String kind, String role, String q,
			Integer offset, Integer limit) {
		this.people.requireSeat(project, me);
		String wantedStatus = Inputs.optional(status);
		if (wantedStatus != null && !STATUSES.contains(wantedStatus)) {
			throw ApiError.invalid("없는 상태예요(" + wantedStatus + "). " + ItemStatus.VALID + ", " + ItemStatus.REVIEW + ", "
					+ ItemStatus.RETIRED + " 가운데 하나를 골라 주세요.");
		}
		String wantedKind = Inputs.optional(kind);
		if (wantedKind != null && this.settings.kindLabels(project).stream().noneMatch(k -> k.key().equals(wantedKind))) {
			throw ApiError.invalid("이 프로젝트에 없는 종류예요(" + wantedKind + ").");
		}
		String wantedRole = Pages.knownRole(this.settings, project, role);
		int from = Pages.from(offset);
		int count = Pages.count(limit);
		ItemPageDto page = this.items.page(project, wantedStatus, wantedKind, wantedRole, Inputs.optional(q), from,
				count);
		return new ItemListResponse(page.total(), from, count, page.items());
	}

	/**
	 * 항목 하나를 바꾼 이력, 대신한 항목과 함께 준다.
	 *
	 * @param me 로그인한 사람
	 * @param project 프로젝트 키
	 * @param id 항목 번호
	 * @return 항목 상세
	 * @throws ApiError 이 프로젝트에 자리가 없거나 없는 항목일 때
	 */
	public ItemDetailResponse item(SignedIn me, String project, long id) {
		this.people.requireSeat(project, me);
		ItemDto item = this.items.find(project, id)
			.orElseThrow(() -> ApiError.notFound("이 프로젝트에 없는 항목 번호예요(#" + id + ")."));
		return new ItemDetailResponse(item.id(), item.kind(), item.status(), item.title(), item.summary(), item.body(),
				item.reason(), item.roles(), item.author(), item.via(), item.approvedBy(), item.approvedAt(),
				item.createdAt(), item.updatedAt(), ref(project, item.replaces()), ref(project, item.replacedBy()),
				this.items.changes(item.id()), item.guard());
	}

	/**
	 * 사람이 화면에서 항목을 적는다. 승인이 필요한 분류면 검토 대기로, 아니면 바로 유효로 들어간다.
	 *
	 * @param me 로그인한 사람
	 * @param key 프로젝트 키
	 * @param request 분류, 제목, 요약, 본문, 이유, 받는 파트
	 * @return 만든 항목 번호와 상태
	 * @throws ApiError 입력이 틀렸거나, 비밀 값처럼 보이거나, 하루 한도에 닿았거나, 제목이 같은 유효 항목이 있을 때
	 */
	public ItemCreateResponse add(SignedIn me, String key, ItemCreateRequest request) {
		SeatDto seat = this.people.requireSeat(key, me);
		String kindKey = Inputs.text(request.kind());
		String title = HiddenLetters.text(request.title());
		String summary = HiddenLetters.text(request.summary());
		String body = HiddenLetters.text(request.body());
		String reason = HiddenLetters.optional(request.reason());
		// 분류, 파트, 길이, 이유, 비밀 값을 확인한다
		KindRuleDto kind = this.settings.kind(key, kindKey)
			.orElseThrow(() -> ApiError.invalid("이 프로젝트에 없거나 꺼 둔 분류예요(" + kindKey + "). 분류를 다시 골라 주세요."));
		List<String> roles = roles(key, request.roles());
		checkLengths(title, summary, body, reason);
		if (kind.needsReason() && reason == null) {
			throw ApiError.invalid(kind.label() + "에는 이유가 필요해요. 왜 이렇게 정했는지와 버린 대안을 이유 칸에 적어 주세요.");
		}
		if (Secrets.looksLikeSecret(title, summary, body, reason)) {
			throw new ApiError(ErrorCode.SECRET, "비밀 값처럼 보이는 것이 있어요. 토큰과 비밀번호는 적지 말고 지운 뒤 다시 해 주세요.");
		}

		// 분류의 규칙이 처음 상태를 정한다
		String status = kind.needsApproval() ? ItemStatus.REVIEW : ItemStatus.VALID;
		long id;
		try {
			id = this.transaction.execute(tx -> {
				this.limits.forPerson(DailyLimits.Kind.ITEMS, since -> this.items.countCreatedSince(key, since));
				if (ItemStatus.VALID.equals(status)) {
					this.items.validWithTitle(key, title).ifPresent(existing -> {
						throw titleTaken(existing);
					});
				}
				return this.items.insert(new NewItemDto(key, title, kindKey, status, summary, body, reason,
						seat.name(), null, roles, this.clock.millis()), ItemRepository.HUMAN);
			});
		}
		catch (DuplicateKeyException e) {
			// 확인과 저장 사이에 같은 제목이 들어온 경우다
			throw titleTaken(null);
		}
		log.info("항목 적음: 프로젝트={} 항목={} 상태={} 사람={}", key, id, status, me.userId());
		return new ItemCreateResponse(id, status);
	}

	/**
	 * 항목을 폐기한다. 유효 항목은 승인자와 주인만, 검토 대기 항목은 적은 사람도 거둘 수 있다.
	 *
	 * @param me 로그인한 사람
	 * @param key 프로젝트 키
	 * @param id 항목 번호
	 * @param request 화면이 읽은 updatedAt
	 * @return 폐기한 항목 번호와 상태
	 * @throws ApiError 권한이 없거나, 이미 폐기됐거나, 읽은 뒤에 바뀌었을 때
	 */
	public Map<String, Object> retire(SignedIn me, String key, long id, ItemRetireRequest request) {
		if (request.updatedAt() == null) {
			throw ApiError.invalid("updatedAt이 없어요. 목록을 다시 불러온 뒤에 해 주세요.");
		}
		long readAt = request.updatedAt();
		String before = this.transaction.execute(tx -> {
			SeatDto seat = this.people.requireSeat(key, me);
			ItemDto item = this.items.find(key, id)
				.orElseThrow(() -> ApiError.notFound("이 프로젝트에 없는 항목이에요(#" + id + "). 목록을 다시 불러 주세요."));
			// 상태마다 폐기할 수 있는 사람이 다르다
			if (ItemStatus.RETIRED.equals(item.status())) {
				throw new ApiError(ErrorCode.RETIRED_ALREADY, "이미 폐기된 항목이에요. 목록을 다시 불러 주세요.");
			}
			if (ItemStatus.VALID.equals(item.status()) && !seat.approves()) {
				throw new ApiError(ErrorCode.APPROVER_ONLY, "따르는 중인 항목은 승인자와 주인만 폐기할 수 있어요. 승인자에게 말해 주세요.");
			}
			if (ItemStatus.REVIEW.equals(item.status()) && !seat.approves() && !item.author().equals(seat.name())) {
				throw new ApiError(ErrorCode.NOT_YOURS, "승인 전 항목은 적은 사람과 승인자, 주인만 거둘 수 있어요. 적은 사람(" + item.author() + ")에게 말해 주세요.");
			}
			if (item.updatedAt() != readAt
					|| this.items.retireByHuman(key, id, readAt, seat.name(), this.clock.millis()) == 0) {
				throw new ApiError(ErrorCode.CHANGED, CHANGED);
			}
			return item.status();
		});
		log.info("항목 폐기: 프로젝트={} 항목={} 전 상태={} 사람={}", key, id, before, me.userId());
		return Map.of("id", id, "status", ItemStatus.RETIRED);
	}

	/**
	 * 승인자가 따르는 중인 지켜야 할 것의 지키는 수단을 정한다. 이 표시가 있으면 brief가 그 규칙을 줄여 싣기 때문에 사람만 바꾼다.
	 */
	public ItemDetailResponse guard(SignedIn me, String key, long id, GuardChangeRequest request) {
		if (request == null || request.updatedAt() == null) {
			throw ApiError.invalid("updatedAt이 없어요. 항목을 다시 불러온 뒤에 해 주세요.");
		}
		GuardDto guard = webGuard(request.kind(), request.check());
		long readAt = request.updatedAt();
		this.transaction.executeWithoutResult(tx -> {
			SeatDto seat = this.people.requireSeat(key, me);
			if (!seat.approves()) {
				throw new ApiError(ErrorCode.APPROVER_ONLY, "지키는 수단은 승인자와 주인만 정해요. 승인자에게 말해 주세요.");
			}
			ItemDto item = this.items.find(key, id)
				.orElseThrow(() -> ApiError.notFound("이 프로젝트에 없는 항목이에요(#" + id + "). 목록을 다시 불러 주세요."));
			if (!ItemStatus.VALID.equals(item.status()) || item.approvedBy() == null) {
				throw new ApiError(ErrorCode.NOT_BINDING, "사람이 승인해서 따르는 중인 항목에만 지키는 수단을 정해요.");
			}
			if (item.updatedAt() != readAt
					|| this.items.setGuard(key, id, readAt, guard, seat.name(), this.clock.millis()) == 0) {
				throw new ApiError(ErrorCode.CHANGED, CHANGED);
			}
		});
		log.info("지키는 수단 바꿈: 프로젝트={} 항목={} 수단={} 사람={}", key, id, guard == null ? "-" : guard.kind(), me.userId());
		return item(me, key, id);
	}

	/** 최근 30일 안에 같은 지적을 두 번 넘게 받은 지켜야 할 것. 팀 지식 화면이 "검사로 바꾸자"고 알린다. */
	public List<SlippedRuleDto> slipped(SignedIn me, String key) {
		this.people.requireSeat(key, me);
		long since = this.clock.millis() - LogWorkTool.SLIP_DAYS * 24 * 60 * 60_000L;
		return this.logs.slippedRules(key, since, LogWorkTool.SLIP_REPEAT);
	}

	/** 글 규칙이 이만큼 지적도 인용도 없으면 지울지 묻는다. */
	public static final int UNUSED_DAYS = 60;

	/** 검사가 지키지 않는 글 규칙 가운데 UNUSED_DAYS 동안 작업 기록에 한 번도 적히지 않은 것. 팀 지식 화면이 "지울까요?"라고 묻는다. */
	public List<UnusedRuleDto> unused(SignedIn me, String key) {
		this.people.requireSeat(key, me);
		return this.logs.unusedRules(key, this.clock.millis() - UNUSED_DAYS * 24 * 60 * 60_000L);
	}

	private static GuardDto webGuard(String kind, String check) {
		String k = Inputs.text(kind);
		String c = HiddenLetters.text(check);
		if (k.isEmpty() && c.isEmpty()) {
			return null;
		}
		if (!Guards.KINDS.contains(k)) {
			throw ApiError.invalid("지키는 수단을 린트, 시험, 훅 가운데서 골라 주세요. 기계 검사가 없으면 \"사람 판단\"을 골라 주세요.");
		}
		int length = Inputs.length(c);
		if (length < 1 || length > Guards.CHECK_MAX) {
			throw ApiError.invalid("검사 위치는 1~" + Guards.CHECK_MAX + "자예요(지금 " + length + "자). 검사 파일 경로나 CI 잡 이름을 적어 주세요.");
		}
		if (Secrets.looksLikeSecret(c)) {
			throw new ApiError(ErrorCode.SECRET, "비밀 값처럼 보이는 것이 있어요. 토큰과 비밀번호는 적지 말고 지운 뒤 다시 해 주세요.");
		}
		return new GuardDto(k, c);
	}

	private List<String> roles(String key, List<String> given) {
		List<String> known = this.settings.roleKeys(key);
		List<String> roles = given == null ? List.of()
				: given.stream().filter(r -> r != null && !r.isBlank()).map(String::trim).distinct().toList();
		if (roles.isEmpty()) {
			throw ApiError.invalid("받는 파트를 하나 이상 골라 주세요.");
		}
		for (String role : roles) {
			if (!known.contains(role)) {
				throw ApiError.invalid("이 프로젝트에 없거나 꺼 둔 파트예요(" + role + "). 파트를 다시 골라 주세요.");
			}
		}
		return roles;
	}

	/** 길이 한도는 도구와 같다(ItemRules). 웹에는 칸 이름으로 고칠 방법을 알린다. */
	private static void checkLengths(String title, String summary, String body, String reason) {
		int titleLength = Inputs.length(title);
		if (titleLength < 1 || titleLength > ItemRules.TITLE_MAX) {
			throw ApiError.invalid("제목은 1~" + ItemRules.TITLE_MAX + "자예요(지금 " + titleLength + "자). 한 문장으로 된 사실로 줄여 주세요.");
		}
		int summaryLength = Inputs.length(summary);
		if (summaryLength < 1 || summaryLength > ItemRules.SUMMARY_MAX) {
			throw ApiError.invalid("요약은 1~" + ItemRules.SUMMARY_MAX + "자예요(지금 " + summaryLength + "자). 두 문장 이내로 줄이고 나머지는 본문에 적어 주세요.");
		}
		int bodyLength = (body == null) ? 0 : Inputs.length(body);
		if (bodyLength > ItemRules.BODY_MAX) {
			throw ApiError.invalid("본문은 " + ItemRules.BODY_MAX + "자까지예요(지금 " + bodyLength + "자). 긴 내용은 저장소 문서에 두고 본문에는 그 경로를 적어 주세요.");
		}
		int reasonLength = (reason == null) ? 0 : Inputs.length(reason);
		if (reasonLength > ItemRules.REASON_MAX) {
			throw ApiError.invalid("이유는 " + ItemRules.REASON_MAX + "자까지예요(지금 " + reasonLength + "자). 왜 이렇게 정했는지와 버린 대안만 줄여 적어 주세요.");
		}
	}

	private ItemRefResponse ref(String project, Long id) {
		if (id == null) {
			return null;
		}
		return this.items.find(project, id).map(item -> new ItemRefResponse(item.id(), item.title(), item.status())).orElse(null);
	}

	private static ApiError titleTaken(Long existing) {
		String which = existing == null ? "" : "(항목 #" + existing + ")";
		return new ApiError(ErrorCode.TITLE_TAKEN, "제목이 같은 따르는 중인 항목이 이미 있어요" + which + ". 같은 내용이면 적지 말고, 다르면 제목을 바꿔 주세요.");
	}

}

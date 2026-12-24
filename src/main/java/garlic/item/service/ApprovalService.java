package garlic.item.service;

import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Supplier;

import garlic.common.ApiError;
import garlic.common.ErrorCode;
import garlic.common.HiddenLetters;
import garlic.common.Inputs;
import garlic.common.Secrets;
import garlic.item.dto.ItemDto;
import garlic.item.dto.ReviewApproveRequest;
import garlic.item.dto.ReviewApproveResponse;
import garlic.item.dto.ReviewEditRequest;
import garlic.item.dto.ReviewItemResponse;
import garlic.item.dto.ReviewListResponse;
import garlic.item.dto.ReviewRejectResponse;
import garlic.item.dto.ReviewReplacesResponse;
import garlic.item.dto.ReviewStampRequest;
import garlic.item.dto.ReviewWaitingResponse;
import garlic.item.entity.ItemStatus;
import garlic.item.repository.ItemRepository;
import garlic.login.dto.SignedIn;
import garlic.member.repository.SeatRepository;
import garlic.project.repository.ProjectRepository;
import garlic.settingchoice.dto.SettingRules;
import garlic.settingchoice.dto.SettingUseRequest;
import garlic.settingchoice.service.SettingChoiceService;
import garlic.skillsuggest.dto.RecommendationView;
import garlic.skillsuggest.repository.SkillSuggestRepository;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 검토 대기 항목을 사람이 승인, 반려, 고치는 일.
 *
 * <p>쓰기는 프로젝트 줄을 잠그고 승인자 자격을 다시 본 뒤에 한다. {@code by}를 받는 메서드는 승인자를 확인하지 않으므로 부르는 쪽이 먼저 확인한다.
 */
@Service
public class ApprovalService {

	private static final String CHANGED = "읽은 뒤에 누가 이 항목을 바꿨어요. 목록을 다시 불러와 확인해 주세요.";

	private final SeatRepository people;

	private final ItemRepository items;

	private final ProjectRepository settings;

	private final TransactionTemplate transaction;

	private final SettingChoiceService choices;

	private final SkillSuggestRepository recommendations;

	private final Clock clock;

	public ApprovalService(SeatRepository people, ItemRepository items, ProjectRepository settings,
			TransactionTemplate transaction, SettingChoiceService choices, SkillSuggestRepository recommendations,
			Clock clock) {
		this.people = people;
		this.items = items;
		this.settings = settings;
		this.transaction = transaction;
		this.choices = choices;
		this.recommendations = recommendations;
		this.clock = clock;
	}

	/** 승인 대기 목록. 항목 수와 상관없이 같은 수의 쿼리로 읽는다(항목, 역할, 바꾸려는 항목, 세팅 여부, 추천 출처). */
	public ReviewListResponse reviews(SignedIn me, String project) {
		this.people.requireSeat(project, me);
		List<ItemDto> rows = this.items.waiting(project);
		List<Long> ids = rows.stream().map(ItemDto::id).toList();
		Map<Long, ItemDto> replaced = this.items.withoutRoles(project,
				rows.stream().map(ItemDto::replaces).filter(Objects::nonNull).distinct().toList());
		Set<Long> settings = this.choices.settingIds(project, ids);
		Map<Long, RecommendationView> recommended = this.recommendations.recommendations(project, ids);
		List<ReviewItemResponse> waiting = new ArrayList<>();
		for (ItemDto item : rows) {
			ItemDto old = (item.replaces() == null) ? null : replaced.get(item.replaces());
			waiting.add(view(item, old, settings.contains(item.id()), recommended.get(item.id())));
		}
		Long oldest = waiting.isEmpty() ? null : waiting.get(0).createdAt();
		return new ReviewListResponse(new ReviewWaitingResponse(waiting.size(), oldest), waiting);
	}

	/**
	 * 검토 대기 항목을 승인해 유효로 바꾼다. 다른 항목을 바꾸는 제안이면 옛 항목은 폐기한다.
	 *
	 * @param me 로그인한 사람. 승인자나 주인이어야 한다
	 * @param project 프로젝트 키
	 * @param id 항목 번호
	 * @param request 화면이 읽은 updatedAt과, 세팅이면 처음 쓰임
	 * @return 승인한 항목과 폐기한 옛 항목 번호(없으면 null)
	 * @throws ApiError 승인자가 아니거나, 읽은 뒤에 바뀌었거나, 옛 항목이 이미 바뀌었거나, 제목이 같은 유효 항목이 있을 때
	 */
	public ReviewApproveResponse approve(SignedIn me, String project, long id, ReviewApproveRequest request) {
		approverName(project, me);
		return approve(project, id, request, () -> approverName(project, me));
	}

	/** 승인자 확인 없이 {@code by} 이름으로 승인한다. 나머지는 {@link #approve(SignedIn, String, long, ReviewApproveRequest)}와 같다. */
	public ReviewApproveResponse approve(String project, long id, ReviewApproveRequest request, String by) {
		return approve(project, id, request, () -> by);
	}

	private ReviewApproveResponse approve(String project, long id, ReviewApproveRequest request, Supplier<String> approver) {
		long readAt = readAt(request == null ? null : request.updatedAt());
		SettingUseRequest use = request == null ? null : request.setting();
		this.choices.checkUse(project, use);
		Long retired;
		try {
			retired = this.transaction.execute(tx -> {
				// 프로젝트 줄을 잠근 뒤 승인자와 항목을 다시 확인한다
				this.people.lockProject(project);
				String by = approver.get();
				ItemDto item = reviewItem(project, id, readAt);
				boolean setting = this.choices.isSetting(project, id);
				long now = this.clock.millis();
				// 바꾸려는 옛 항목을 먼저 폐기한다
				if (item.replaces() != null
						&& this.items.retireForReplacement(project, item.replaces(), id, by, now) == 0) {
					throw new ApiError(ErrorCode.REPLACED_ALREADY,
							"바꾸려던 항목(#" + item.replaces() + ")이 이미 다른 제안으로 바뀌었어요. 반려하고, 지금 유효한 항목을 기준으로 다시 제안받아 주세요.");
				}
				if (this.items.approve(project, id, readAt, by, now) == 0) {
					throw new ApiError(ErrorCode.CHANGED, CHANGED);
				}
				// 세팅이면 처음 쓰임도 같은 트랜잭션에서 정한다
				if (setting) {
					this.choices.onApprove(project, id, item.replaces(), startingUse(project, item, use), by, now);
				}
				return item.replaces();
			});
		}
		catch (DuplicateKeyException e) {
			// 유효 항목의 제목(uq_items_valid_title)과 대신하는 항목(uq_items_valid_replaces) 가운데 무엇이 겹쳤는지 가린다.
			// 에이전트가 승인 없이 넣은 유효 항목이 같은 항목을 이미 대신하고 있을 수 있다.
			Long replaces = this.items.find(project, id).map(ItemDto::replaces).orElse(null);
			if (replaces != null) {
				this.items.validReplacing(project, replaces).ifPresent(existing -> {
					throw new ApiError(ErrorCode.REPLACED_ALREADY, "바꾸려던 항목(#" + replaces + ")을 이미 대신하는 유효 항목(#"
							+ existing + ")이 있어요. 반려하고, 그 항목을 기준으로 다시 제안받아 주세요.");
				});
			}
			throw new ApiError(ErrorCode.TITLE_TAKEN, "제목이 같은 유효 항목이 이미 있어요. 제목을 고치거나 반려해 주세요.");
		}
		return new ReviewApproveResponse(id, ItemStatus.VALID, retired);
	}

	/**
	 * 검토 대기 항목을 반려해 폐기로 바꾼다.
	 *
	 * @param me 로그인한 사람. 승인자나 주인이어야 한다
	 * @param project 프로젝트 키
	 * @param id 항목 번호
	 * @param stamp 화면이 읽은 updatedAt
	 * @return 반려한 항목 번호와 상태
	 * @throws ApiError 승인자가 아니거나, 없는 항목이거나, 읽은 뒤에 바뀌었을 때
	 */
	public ReviewRejectResponse reject(SignedIn me, String project, long id, ReviewStampRequest stamp) {
		approverName(project, me);
		return reject(project, id, stamp, () -> approverName(project, me));
	}

	/** 승인자 확인 없이 {@code by} 이름으로 반려한다. */
	public ReviewRejectResponse reject(String project, long id, ReviewStampRequest stamp, String by) {
		return reject(project, id, stamp, () -> by);
	}

	private ReviewRejectResponse reject(String project, long id, ReviewStampRequest stamp, Supplier<String> approver) {
		long readAt = readAt(stamp == null ? null : stamp.updatedAt());
		this.transaction.executeWithoutResult(tx -> {
			this.people.lockProject(project);
			String by = approver.get();
			reviewItem(project, id, readAt);
			if (this.items.reject(project, id, readAt, by, this.clock.millis()) == 0) {
				throw new ApiError(ErrorCode.CHANGED, CHANGED);
			}
		});
		return new ReviewRejectResponse(id, ItemStatus.RETIRED);
	}

	/**
	 * 검토 대기 항목의 제목, 요약, 받는 파트를 고친다. 상태는 검토 대기 그대로다.
	 *
	 * @param me 로그인한 사람. 승인자나 주인이어야 한다
	 * @param project 프로젝트 키
	 * @param id 항목 번호
	 * @param edit 새 제목, 요약, 파트와 화면이 읽은 updatedAt
	 * @return 고친 항목
	 * @throws ApiError 승인자가 아니거나, 읽은 뒤에 바뀌었거나, 제목이 같은 유효 항목이 있을 때
	 * @throws garlic.common.Rejection 길이나 파트가 틀렸거나 비밀 값처럼 보이는 글이 있을 때
	 */
	public ReviewItemResponse edit(SignedIn me, String project, long id, ReviewEditRequest edit) {
		approverName(project, me);
		return edit(project, id, edit, () -> approverName(project, me));
	}

	/** 승인자 확인 없이 {@code by} 이름으로 고친다. */
	public ReviewItemResponse edit(String project, long id, ReviewEditRequest edit, String by) {
		return edit(project, id, edit, () -> by);
	}

	private ReviewItemResponse edit(String project, long id, ReviewEditRequest edit, Supplier<String> approver) {
		long readAt = readAt(edit == null ? null : edit.updatedAt());
		String title = HiddenLetters.text(edit.title());
		String summary = HiddenLetters.text(edit.summary());
		List<String> roles = Inputs.roles(edit.roles(), this.settings.roleKeys(project), "roles");
		ItemRules.checkLengths(title, summary);
		Secrets.checkNoSecrets(title, summary);
		try {
			this.transaction.executeWithoutResult(tx -> {
				this.people.lockProject(project);
				String by = approver.get();
				reviewItem(project, id, readAt);
				if (this.items.edit(project, id, readAt, title, summary, by, this.clock.millis()) == 0) {
					throw new ApiError(ErrorCode.CHANGED, CHANGED);
				}
				this.items.replaceRoles(project, id, roles);
			});
		}
		catch (DuplicateKeyException e) {
			throw new ApiError(ErrorCode.TITLE_TAKEN, "제목이 같은 유효 항목이 이미 있어요. 제목을 다르게 적어 주세요.");
		}
		return view(project, this.items.find(project, id).orElseThrow());
	}

	/**
	 * 승인자인지 본다. 요청 처음에 한 번 보고(빨리 거절), 트랜잭션 안에서 프로젝트 줄을 잠근 뒤 다시 본다.
	 * 역할 바꾸기와 내보내기도 같은 줄을 잠그므로, 확인과 쓰기 사이에 승인자 자격이 빠질 수 없다.
	 */
	private String approverName(String key, SignedIn me) {
		return this.people.requireSeat(key, me).requireApprover().name();
	}

	/** 검토 대기이고 화면이 읽은 그대로인 항목만 준다. */
	private ItemDto reviewItem(String project, long id, long readAt) {
		ItemDto item = this.items.find(project, id)
			.orElseThrow(() -> ApiError.notFound("이 프로젝트에 없는 항목 번호예요(#" + id + ")."));
		if (!ItemStatus.REVIEW.equals(item.status()) || item.updatedAt() != readAt) {
			throw new ApiError(ErrorCode.CHANGED, CHANGED);
		}
		return item;
	}

	private ReviewItemResponse view(String project, ItemDto item) {
		ItemDto old = (item.replaces() == null) ? null : this.items.find(project, item.replaces()).orElse(null);
		return view(item, old, this.choices.isSetting(project, item.id()),
				this.recommendations.recommendation(project, item.id()).orElse(null));
	}

	private static ReviewItemResponse view(ItemDto item, ItemDto old, boolean setting, RecommendationView recommendation) {
		ReviewReplacesResponse replaces = (old == null) ? null
				: new ReviewReplacesResponse(old.id(), old.title(), old.summary(), old.status(), old.approvedBy());
		return new ReviewItemResponse(item.id(), item.kind(), item.title(), item.summary(), item.body(), item.reason(),
				item.roles(), item.author(), item.via(), item.createdAt(), item.updatedAt(), replaces, setting,
				recommendation, item.guard());
	}

	/** 추천으로 올라온 세팅은 사람이 쓰임을 고르지 않았으면 선택 세팅으로 둔다(설계 결정 4). */
	private SettingUseRequest startingUse(String project, ItemDto item, SettingUseRequest use) {
		if (use != null || item.replaces() != null || this.recommendations.recommendation(project, item.id()).isEmpty()) {
			return use;
		}
		return new SettingUseRequest(SettingRules.OPTIONAL, null);
	}

	private static long readAt(Long updatedAt) {
		if (updatedAt == null) {
			throw ApiError.invalid("updatedAt이 없어요. 목록에서 읽은 값을 같이 보내 주세요.");
		}
		return updatedAt;
	}

}

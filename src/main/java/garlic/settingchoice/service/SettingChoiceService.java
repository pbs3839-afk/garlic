package garlic.settingchoice.service;

import java.time.Clock;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;

import garlic.common.ApiError;
import garlic.common.ErrorCode;
import garlic.common.Inputs;
import garlic.common.Secrets;
import garlic.login.dto.SignedIn;
import garlic.member.dto.SeatDto;
import garlic.member.repository.SeatRepository;
import garlic.settingchoice.dto.ChoiceView;
import garlic.settingchoice.dto.PickResult;
import garlic.settingchoice.dto.SettingChoicesResponse;
import garlic.settingchoice.dto.SettingGroupDto;
import garlic.settingchoice.dto.SettingGroupRequest;
import garlic.settingchoice.dto.SettingOptionDto;
import garlic.settingchoice.dto.SettingPickDto;
import garlic.settingchoice.dto.SettingRules;
import garlic.settingchoice.dto.SettingUseRequest;
import garlic.settingchoice.repository.SettingChoiceRepository;
import garlic.settingchoice.repository.SettingChoiceRepository.SettingItem;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * 승인된 세팅을 필수와 선택으로 나누고, 팀원(토큰 주인)마다 고른 선택 세팅을 둔다.
 * 택1 묶음에서 다른 것을 고르면 같은 트랜잭션 안에서 앞의 것을 푼다.
 * 쓰임, 묶음, 고르기를 바꾸는 트랜잭션은 무엇을 읽기 전에 프로젝트 줄을 잠근다. 그래서 한 프로젝트의 바꾸기는 차례로
 * 돌고, 각 트랜잭션은 앞선 바꾸기가 커밋된 뒤의 값을 읽는다.
 */
@Service
public class SettingChoiceService {

	public static final String VIA_HUMAN = "human";

	public static final String VIA_AGENT = "agent";

	/** 고르기가 받아들여지지 않은 이유. 화면과 도구가 각자의 말로 바꾼다. */
	public enum PickProblem {

		NOT_FOUND, NOT_USABLE, REQUIRED

	}

	/** 고르기가 받아들여지지 않았을 때 던진다. */
	public static final class PickRefused extends RuntimeException {

		private final PickProblem problem;

		private final transient SettingItem item;

		PickRefused(PickProblem problem, SettingItem item) {
			super(problem.name());
			this.problem = problem;
			this.item = item;
		}

		public PickProblem problem() {
			return this.problem;
		}

		public SettingItem item() {
			return this.item;
		}

	}

	private final SettingChoiceRepository choices;

	private final SeatRepository people;

	private final TransactionTemplate transaction;

	private final Clock clock;

	public SettingChoiceService(SettingChoiceRepository choices, SeatRepository people, TransactionTemplate transaction,
			Clock clock) {
		this.choices = choices;
		this.people = people;
		this.transaction = transaction;
		this.clock = clock;
	}

	/** list_settings가 쓰는 한 사람 기준의 쓰임과 고른 것. */
	public ChoiceView view(String project, String person) {
		return this.transaction.execute(tx -> new ChoiceView(
				this.choices.options(project).stream()
					.collect(Collectors.toMap(SettingOptionDto::itemId, Function.identity())),
				this.choices.groups(project).stream().collect(Collectors.toMap(SettingGroupDto::id, Function.identity())),
				this.choices.picksOf(project, person)));
	}

	/**
	 * 세팅의 쓰임, 묶음, 고른 사람을 준다.
	 *
	 * @param me 로그인한 사람
	 * @param project 프로젝트 키
	 * @return 화면에 보일 쓰임과 묶음
	 * @throws ApiError 이 프로젝트에 자리가 없을 때
	 */
	public SettingChoicesResponse choices(SignedIn me, String project) {
		SeatDto seat = this.people.requireSeat(project, me);
		return response(project, seat);
	}

	/** 화면에서 고르거나 푼다. 고르는 사람은 로그인한 사람 자신이다. */
	public SettingChoicesResponse pick(SignedIn me, String project, long itemId, Boolean picked) {
		SeatDto seat = this.people.requireSeat(project, me);
		if (picked == null) {
			throw ApiError.invalid("picked가 없어요. 고르려면 true, 풀려면 false를 보내 주세요.");
		}
		try {
			pick(project, seat.name(), itemId, picked, VIA_HUMAN);
		}
		catch (PickRefused refused) {
			throw switch (refused.problem()) {
				case NOT_FOUND -> ApiError.notFound("이 프로젝트에 없는 세팅이에요(#" + itemId + ").");
				case NOT_USABLE -> new ApiError(ErrorCode.NOT_USABLE, "승인된 세팅만 고를 수 있어요. 목록을 다시 불러와 주세요.");
				case REQUIRED -> new ApiError(ErrorCode.REQUIRED, "필수 세팅이라 모두가 써요. 고르거나 풀 수 없어요.");
			};
		}
		return response(project, seat);
	}

	/**
	 * 한 사람의 선택 세팅을 고르거나 푼다. 택1 묶음에서 고르면 그 사람이 그 묶음에서 고른 다른 것을 푼다.
	 * 이미 그 상태여도 거절하지 않는다.
	 */
	public PickResult pick(String project, String person, long itemId, boolean picked, String via) {
		return this.transaction.execute(tx -> {
			this.people.lockProject(project);
			SettingItem item = this.choices.settingItem(project, itemId)
				.orElseThrow(() -> new PickRefused(PickProblem.NOT_FOUND, null));
			if (!item.usable()) {
				throw new PickRefused(PickProblem.NOT_USABLE, item);
			}
			SettingOptionDto option = this.choices.option(project, itemId).filter(SettingOptionDto::optional)
				.orElseThrow(() -> new PickRefused(PickProblem.REQUIRED, item));
			SettingGroupDto group = option.groupId() == null ? null
					: this.choices.group(project, option.groupId()).orElse(null);
			long now = this.clock.millis();
			List<Long> released = new ArrayList<>();
			if (picked && group != null && group.one()) {
				for (SettingPickDto other : this.choices.picksInGroup(project, group.id())) {
					if (other.person().equals(person) && other.itemId() != itemId) {
						this.choices.setPick(project, other.itemId(), person, false, via, now);
						released.add(other.itemId());
					}
				}
			}
			this.choices.setPick(project, itemId, person, picked, via, now);
			return new PickResult(item.id(), item.title(), picked, group, released);
		});
	}

	/** 승인자가 승인된 세팅의 쓰임을 바꾼다. */
	public SettingChoicesResponse setUse(SignedIn me, String project, long itemId, SettingUseRequest use) {
		SeatDto seat = this.people.requireSeat(project, me).requireApprover();
		setUse(project, itemId, use, seat.name());
		return response(project, seat);
	}

	/** 승인된 세팅의 쓰임을 바꾼다. 누가 바꾸는지(by)는 부르는 쪽이 확인한다. */
	public void setUse(String project, long itemId, SettingUseRequest use, String by) {
		if (use == null) {
			throw ApiError.invalid("mode를 적어 주세요. required(필수)나 optional(선택) 가운데 하나예요.");
		}
		this.transaction.executeWithoutResult(tx -> {
			this.people.lockProject(project);
			SettingItem item = this.choices.settingItem(project, itemId)
				.orElseThrow(() -> ApiError.notFound("이 프로젝트에 없는 세팅이에요(#" + itemId + ")."));
			if (!item.usable()) {
				throw new ApiError(ErrorCode.NOT_USABLE, "승인된 세팅만 필수와 선택을 바꿀 수 있어요. 검토 중인 세팅은 승인할 때 정해 주세요.");
			}
			applyUse(project, itemId, use, by, this.clock.millis());
		});
	}

	/**
	 * 승인할 때 정한 쓰임을 적는다. 프로젝트 줄을 먼저 잠근 승인 트랜잭션 안에서 부른다. use가 없으면 바꾸려던 세팅의 쓰임을 이어받는다.
	 * 바꾸려던 세팅이 선택이었고 새 세팅도 선택이면, 그 세팅을 고른 사람은 새 세팅도 고른 것으로 옮긴다.
	 */
	public void onApprove(String project, long itemId, Long replaces, SettingUseRequest use, String by, long now) {
		Optional<SettingOptionDto> old = replaces == null ? Optional.empty() : this.choices.option(project, replaces);
		if (use != null) {
			applyUse(project, itemId, use, by, now);
		}
		else if (old.isPresent()) {
			this.choices.setOption(project, itemId, old.get().mode(), old.get().groupId(), by, now);
		}
		boolean optional = this.choices.option(project, itemId).map(SettingOptionDto::optional).orElse(false);
		if (optional && old.isPresent() && old.get().optional()) {
			for (String person : this.choices.pickersOf(project, replaces)) {
				this.choices.setPick(project, itemId, person, true, VIA_HUMAN, now);
			}
		}
		this.choices.option(project, itemId).map(SettingOptionDto::groupId).ifPresent(group -> keepOne(project, group, now));
	}

	/** 세팅 종류(kinds.is_setting)의 항목인지. 승인 트랜잭션 안에서 부른다. */
	public boolean isSetting(String project, long itemId) {
		return this.choices.settingItem(project, itemId).isPresent();
	}

	/** 주어진 번호 가운데 세팅 종류의 항목 번호. 승인 대기 목록을 한 번에 그릴 때 쓴다. */
	public Set<Long> settingIds(String project, Collection<Long> itemIds) {
		return this.choices.settingIds(project, itemIds);
	}

	/** 승인 화면이 보내는 쓰임 값을 승인 전에 검사한다. */
	public void checkUse(String project, SettingUseRequest use) {
		if (use == null) {
			return;
		}
		String mode = mode(use.mode());
		if (SettingRules.REQUIRED.equals(mode) && use.groupId() != null) {
			throw ApiError.invalid("필수 세팅은 묶음에 넣지 않아요. 묶음을 비우거나 선택 세팅으로 바꿔 주세요.");
		}
		if (use.groupId() != null && this.choices.groups(project).stream().noneMatch(g -> g.id() == use.groupId())) {
			throw ApiError.notFound("이 프로젝트에 없는 묶음이에요(#" + use.groupId() + ").");
		}
	}

	/**
	 * 승인자가 선택 세팅의 묶음을 만든다.
	 *
	 * @param me 로그인한 사람. 승인자나 주인이어야 한다
	 * @param project 프로젝트 키
	 * @param request 묶음 이름과 고르는 규칙
	 * @return 만든 뒤의 쓰임과 묶음
	 * @throws ApiError 승인자가 아니거나, 값이 틀렸거나, 같은 이름의 묶음이 있을 때
	 */
	public SettingChoicesResponse createGroup(SignedIn me, String project, SettingGroupRequest request) {
		SeatDto seat = this.people.requireSeat(project, me).requireApprover();
		String label = label(request == null ? null : request.label());
		String pick = pickRule(request == null ? null : request.pick());
		try {
			this.transaction.executeWithoutResult(tx -> {
				this.people.lockProject(project);
				if (this.choices.labelTaken(project, label, null)) {
					throw labelTaken();
				}
				this.choices.insertGroup(project, label, pick, seat.name(), this.clock.millis());
			});
		}
		catch (DuplicateKeyException e) {
			throw labelTaken();
		}
		return response(project, seat);
	}

	/**
	 * 승인자가 묶음의 이름과 고르는 규칙을 바꾼다. 택1로 바꾸면 사람마다 가장 최근에 고른 것만 남긴다.
	 *
	 * @param me 로그인한 사람. 승인자나 주인이어야 한다
	 * @param project 프로젝트 키
	 * @param id 묶음 번호
	 * @param request 새 이름과 고르는 규칙
	 * @return 바꾼 뒤의 쓰임과 묶음
	 * @throws ApiError 승인자가 아니거나, 없는 묶음이거나, 값이 틀렸거나, 같은 이름의 묶음이 있을 때
	 */
	public SettingChoicesResponse updateGroup(SignedIn me, String project, long id, SettingGroupRequest request) {
		SeatDto seat = this.people.requireSeat(project, me).requireApprover();
		String label = label(request == null ? null : request.label());
		String pick = pickRule(request == null ? null : request.pick());
		try {
			this.transaction.executeWithoutResult(tx -> {
				this.people.lockProject(project);
				if (this.choices.group(project, id).isEmpty()) {
					throw ApiError.notFound("이 프로젝트에 없는 묶음이에요(#" + id + ").");
				}
				if (this.choices.labelTaken(project, label, id)) {
					throw labelTaken();
				}
				long now = this.clock.millis();
				this.choices.updateGroup(project, id, label, pick, seat.name(), now);
				keepOne(project, id, now);
			});
		}
		catch (DuplicateKeyException e) {
			throw labelTaken();
		}
		return response(project, seat);
	}

	private void applyUse(String project, long itemId, SettingUseRequest use, String by, long now) {
		checkUse(project, use);
		String mode = mode(use.mode());
		Long group = SettingRules.OPTIONAL.equals(mode) ? use.groupId() : null;
		this.choices.setOption(project, itemId, mode, group, by, now);
		if (group != null) {
			keepOne(project, group, now);
		}
	}

	/** 택1 묶음에서 한 사람이 둘 이상 골랐으면 가장 최근에 고른 것만 남긴다. 묶음을 택1로 바꾸거나 세팅을 옮겼을 때 부른다. */
	private void keepOne(String project, long groupId, long now) {
		SettingGroupDto group = this.choices.group(project, groupId).orElse(null);
		if (group == null || !group.one()) {
			return;
		}
		Set<String> kept = new HashSet<>();
		for (SettingPickDto pick : this.choices.picksInGroup(project, groupId)) {
			if (!kept.add(pick.person())) {
				this.choices.setPick(project, pick.itemId(), pick.person(), false, VIA_HUMAN, now);
			}
		}
	}

	private SettingChoicesResponse response(String project, SeatDto seat) {
		return this.transaction.execute(tx -> {
			List<SettingOptionDto> options = this.choices.options(project);
			Set<Long> live = this.choices.picksOf(project, seat.name());
			List<SettingPickDto> picks = seat.approves() ? this.choices.picks(project) : List.of();
			return new SettingChoicesResponse(this.choices.groups(project), options,
					live.stream().sorted().toList(), picks, seat.approves());
		});
	}

	private static ApiError labelTaken() {
		return new ApiError(ErrorCode.LABEL_TAKEN, "이름이 같은 묶음이 이미 있어요. 다른 이름을 적어 주세요.");
	}

	private static String mode(String value) {
		String mode = Inputs.optional(value);
		if (!SettingRules.REQUIRED.equals(mode) && !SettingRules.OPTIONAL.equals(mode)) {
			throw ApiError.invalid("mode는 required(필수)나 optional(선택) 가운데 하나예요.");
		}
		return mode;
	}

	private static String pickRule(String value) {
		String pick = Inputs.optional(value);
		if (!SettingRules.ONE.equals(pick) && !SettingRules.MANY.equals(pick)) {
			throw ApiError.invalid("pick은 one(하나만)이나 many(여러 개) 가운데 하나예요.");
		}
		return pick;
	}

	private static String label(String value) {
		String label = Inputs.optional(value);
		if (label == null || label.isBlank()) {
			throw ApiError.invalid("묶음 이름을 적어 주세요.");
		}
		if (Inputs.length(label) > SettingRules.LABEL_MAX) {
			throw ApiError.invalid("묶음 이름은 " + SettingRules.LABEL_MAX + "자까지 적을 수 있어요.");
		}
		Secrets.checkNoSecrets(label);
		return label;
	}

}

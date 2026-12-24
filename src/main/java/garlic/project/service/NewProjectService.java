package garlic.project.service;

import java.time.Clock;
import java.util.List;
import java.util.Set;

import garlic.common.ApiError;
import garlic.common.ErrorCode;
import garlic.common.DailyLimits;
import garlic.common.Inputs;
import garlic.common.Rejection;
import garlic.common.Secrets;
import garlic.login.dto.SignedIn;
import garlic.login.dto.SpaceDto;
import garlic.login.repository.UserRepository;
import garlic.login.service.AccountService;
import garlic.member.entity.SeatRole;
import garlic.member.repository.SeatRepository;
import garlic.member.service.MemberRules;
import garlic.project.dto.KeyCheckResponse;
import garlic.project.dto.ProjectInputRequest;
import garlic.project.dto.ProjectSummaryResponse;
import garlic.project.dto.TemplateResponse;
import garlic.project.repository.ProjectRepository;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/** 웹에서 새 프로젝트를 만든다. 파트와 분류는 기본 틀(_template)에서 복사하고, 만든 사람이 주인이 된다. */
@Service
public class NewProjectService {

	private static final Logger log = LoggerFactory.getLogger(NewProjectService.class);

	static final String TEMPLATE = "_template";

	private static final Set<String> RESERVED = Set.of("admin", "api", "auth", "new", "login", "start", "projects",
			"mcp", "p", "invite", "preview", "assets", "admin-app", "static", "server", "system");

	public static final int OWNED_MAX = 20;

	private final UserRepository users;

	private final SeatRepository people;

	private final ProjectRepository projects;

	private final AccountService accounts;

	private final TransactionTemplate transaction;

	private final Clock clock;

	private final DailyLimits limits;

	public NewProjectService(UserRepository users, SeatRepository people, ProjectRepository projects, AccountService accounts,
			TransactionTemplate transaction, Clock clock, DailyLimits limits) {
		this.limits = limits;
		this.users = users;
		this.people = people;
		this.projects = projects;
		this.accounts = accounts;
		this.transaction = transaction;
		this.clock = clock;
	}

	/** 고를 수 있는 기본 틀. 지금은 하나뿐이다. */
	public List<TemplateResponse> templates(SignedIn me) {
		return List.of(new TemplateResponse(TEMPLATE, "기본 틀", "역할 일곱(기획, 디자인, 프론트, 백엔드 등)과 종류 여섯(결정, 규칙, 약속 등)",
				this.projects.roles(TEMPLATE), this.projects.kinds(TEMPLATE)));
	}

	/**
	 * 적은 키를 쓸 수 있는지 미리 알려 준다. 거절을 던지지 않고 이유를 답에 담는다.
	 *
	 * @param me 로그인한 사람
	 * @param key 확인할 프로젝트 키
	 * @return 쓸 수 있는지와, 없으면 그 이유
	 */
	public KeyCheckResponse checkKey(SignedIn me, String key) {
		try {
			checkNewKey(key);
		}
		catch (ApiError e) {
			return new KeyCheckResponse(false, e.getMessage());
		}
		if (this.projects.exists(key)) {
			return new KeyCheckResponse(false, "이미 쓰는 키예요. 다른 키를 적어 주세요.");
		}
		return new KeyCheckResponse(true, null);
	}

	/**
	 * 프로젝트를 만든다.
	 *
	 * @param me 로그인한 사람
	 * @param input 키, 이름, 기본 틀, 공간
	 * @return 만든 프로젝트
	 * @throws ApiError 입력이 틀렸거나, 이미 쓰는 키이거나, 내 공간이 아니거나, 주인인 프로젝트 수나 하루 한도에 닿았을 때
	 */
	public ProjectSummaryResponse create(SignedIn me, ProjectInputRequest input) {
		String key = Inputs.text(input.key());
		checkNewKey(key);
		String label = Inputs.text(input.label());
		if (label.isEmpty() || label.length() > 200) {
			throw ApiError.invalid("프로젝트 이름은 1~200자예요.");
		}
		if (Secrets.looksLikeSecret(label)) {
			throw ApiError.invalid("프로젝트 이름에 비밀 값처럼 보이는 것이 있어요. 이름만 적어 주세요.");
		}
		// 화면은 기본 틀 목록을 못 받으면 빈 글을 보낸다. 비었거나 앞뒤 빈칸만 있으면 기본 틀로 본다.
		String given = Inputs.optional(input.templateId());
		String template = (given == null) ? TEMPLATE : given;
		if (!TEMPLATE.equals(template)) {
			throw ApiError.invalid("없는 기본 틀이에요. 지금은 기본 틀(_template) 하나뿐이에요.");
		}
		// 내 개인 공간에만 만든다
		SpaceDto space = this.users.personalSpace(me.userId())
			.orElseThrow(() -> new ApiError(ErrorCode.NO_SPACE, "개인 공간이 없어요. 로그아웃한 뒤 다시 로그인해 주세요."));
		if (input.spaceId() != null && !input.spaceId().equals(Long.toString(space.id()))) {
			throw new ApiError(ErrorCode.NOT_YOUR_SPACE, "내 공간에만 프로젝트를 만들 수 있어요. 공간을 다시 골라 주세요.");
		}
		try {
			this.transaction.executeWithoutResult(tx -> {
				long now = this.clock.millis();
				// 계정 줄을 잠가, 동시에 만들어도 한도를 넘지 않게 한다
				if (!this.users.lockLive(me.userId())) {
					throw new ApiError(ErrorCode.LEFT_ALREADY, "이미 탈퇴한 계정이에요. 다시 로그인해 주세요.");
				}
				if (this.people.ownedCount(me.userId()) >= OWNED_MAX) {
					throw new ApiError(ErrorCode.TOO_MANY_PROJECTS, "주인인 프로젝트가 " + OWNED_MAX + "개예요. 더 만들 수 없어요.");
				}
				this.limits.forPerson(DailyLimits.Kind.PROJECTS, since -> this.people.ownedSince(me.userId(), since));
				// 프로젝트를 만들고 만든 사람을 주인으로 앉힌다
				String name = this.accounts.nameFor(key, me.email());
				this.projects.create(key, label, name, now, TEMPLATE);
				this.projects.setSpace(key, space.id());
				this.people.insert(key, me.userId(), name, SeatRole.OWNER, name, now);
			});
		}
		catch (DuplicateKeyException e) {
			throw new ApiError(ErrorCode.KEY_TAKEN, "이미 쓰는 키예요(" + key + "). 다른 키를 적어 주세요.");
		}
		log.info("프로젝트를 만듦: 프로젝트={} 주인={}", key, me.userId());
		return new ProjectSummaryResponse(key, label, Long.toString(space.id()), SeatRole.OWNER, false);
	}

	/** 키의 모양을 보고, 서버가 주소로 쓰는 말이면 거절한다. */
	private static void checkNewKey(String key) {
		try {
			MemberRules.checkProjectKey(key, "key");
		}
		catch (Rejection e) {
			throw ApiError.invalid("키는 영어 소문자, 숫자, -, _ 로 40자까지 쓰고 글자나 숫자로 시작해 주세요.");
		}
		if (RESERVED.contains(key)) {
			throw ApiError.invalid("서버가 쓰는 말이라 키로 쓸 수 없어요(" + key + "). 다른 키를 적어 주세요.");
		}
	}

}

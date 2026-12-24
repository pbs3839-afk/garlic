package garlic.login.service;

import java.text.Normalizer;
import java.time.Clock;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

import garlic.common.ApiError;
import garlic.common.ErrorCode;
import garlic.common.DailyLimits;
import garlic.login.dto.IdentityDto;
import garlic.login.dto.SignedIn;
import garlic.login.dto.UserDto;
import garlic.login.repository.LoginSessionRepository;
import garlic.login.repository.UserRepository;
import garlic.member.dto.MyProjectDto;
import garlic.member.dto.SeatDto;
import garlic.member.entity.SeatRole;
import garlic.member.repository.InviteRepository;
import garlic.member.repository.SeatRepository;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/** 구글로 로그인한 사람의 계정을 만들고, 고치고, 지운다. */
@Service
public class AccountService {

	private static final Logger log = LoggerFactory.getLogger(AccountService.class);

	private final UserRepository users;

	private final SeatRepository people;

	private final InviteRepository invites;

	private final LoginSessionRepository sessions;

	private final TransactionTemplate transaction;

	private final Clock clock;

	private final DailyLimits limits;

	public AccountService(UserRepository users, SeatRepository people, InviteRepository invites,
			LoginSessionRepository sessions, TransactionTemplate transaction, Clock clock, DailyLimits limits) {
		this.limits = limits;
		this.users = users;
		this.people = people;
		this.invites = invites;
		this.sessions = sessions;
		this.transaction = transaction;
		this.clock = clock;
	}

	/**
	 * 탈퇴한다. 들어간 프로젝트에서 모두 나가고, 로그인을 끊고, 계정과 초대 기록의 개인 정보를 지운다.
	 *
	 * @param me 로그인한 사람
	 * @throws ApiError 주인인 열린 프로젝트가 있거나, 이미 탈퇴했을 때
	 */
	public void leave(SignedIn me) {
		this.transaction.executeWithoutResult(tx -> {
			// 계정 다음 프로젝트 순서로 잠근다
			this.users.lock(me.userId());
			this.people.activeSeatsOf(me.userId()).forEach(seat -> this.people.lockProject(seat.project()));
			// 주인이 없는 프로젝트가 생기지 않게 막는다
			List<String> owned = this.people.projectsOf(me.userId())
				.stream()
				.filter(p -> SeatRole.OWNER.equals(p.role()) && !p.closed())
				.map(MyProjectDto::key)
				.toList();
			if (!owned.isEmpty()) {
				throw new ApiError(ErrorCode.OWNER_OF_PROJECTS, "주인인 프로젝트(" + String.join(", ", owned)
						+ ")가 있어서 탈퇴할 수 없어요. 먼저 다른 사람에게 주인을 넘기거나 프로젝트를 닫아 주세요.");
			}
			// 프로젝트에서 나가고, 로그인을 끊고, 계정을 지운다
			long now = this.clock.millis();
			for (SeatDto seat : this.people.activeSeatsOf(me.userId())) {
				this.people.leave(seat.project(), seat.id(), seat.name(), now);
			}
			this.sessions.endAllOf(me.userId(), now);
			this.users.byId(me.userId())
				.map(UserDto::email)
				.ifPresent(email -> this.invites.eraseEmail(email, me.userId(), now));
			if (!this.users.erase(me.userId(), now)) {
				throw new ApiError(ErrorCode.LEFT_ALREADY, "이미 탈퇴한 계정이에요. 다시 로그인해 주세요.");
			}
		});
		log.info("탈퇴: 사람={}", me.userId());
	}

	/**
	 * 확인된 구글 신원으로 로그인한다. 처음이면 계정과 개인 공간을 만들고, 아니면 메일과 이름을 새로 맞춘다.
	 *
	 * @param identity id_token에서 확인한 신원
	 * @return 사람 번호
	 * @throws ApiError 메일이 다른 구글 계정에 이어져 있거나, 하루 가입 한도에 닿았거나, 같은 계정이 동시에 로그인했을 때
	 */
	public long signIn(IdentityDto identity) {
		String name = displayName(identity);
		try {
			return this.transaction.execute(tx -> {
				long now = this.clock.millis();
				// 구글의 사람 번호(sub)로 찾고, 같은 메일을 쓰는 다른 계정이 있는지 본다
				Optional<UserDto> known = this.users.bySub(identity.subject());
				Optional<UserDto> sameEmail = this.users.byEmail(identity.email());
				if (sameEmail.isPresent() && (known.isEmpty() || sameEmail.get().id() != known.get().id())) {
					throw new ApiError(ErrorCode.EMAIL_TAKEN, "이 메일은 다른 구글 계정에 이어져 있어요. 서버를 맡은 사람에게 알려 주세요.");
				}
				if (known.isPresent()) {
					this.users.refresh(known.get().id(), identity.email(), name, now);
					return known.get().id();
				}
				this.limits.forPerson(DailyLimits.Kind.SIGNUPS, this.users::countCreatedSince);
				long id = this.users.insert(identity.subject(), identity.email(), name, now);
				this.users.insertPersonalSpace(id, "개인 공간", now);
				return id;
			});
		}
		catch (DuplicateKeyException e) {
			throw new ApiError(ErrorCode.BUSY, "같은 계정으로 동시에 로그인했어요. 다시 로그인해 주세요.");
		}
	}

	private static String displayName(IdentityDto identity) {
		String name = identity.name();
		if (name != null) {
			name = Normalizer.normalize(name, Normalizer.Form.NFC).strip().replaceAll("\\p{Cntrl}", "");
		}
		if (name == null || name.isEmpty()) {
			name = identity.email().substring(0, identity.email().indexOf('@'));
		}
		return (name.length() > 100) ? name.substring(0, 100) : name;
	}

	/**
	 * 프로젝트에서 쓸 이름을 메일 앞부분으로 만든다. 이미 있는 이름이면 -2, -3을 붙인다.
	 *
	 * @param project 프로젝트 키
	 * @param email 메일
	 * @return 그 프로젝트에서 아직 쓰지 않는 이름
	 */
	public String nameFor(String project, String email) {
		String local = Normalizer.normalize(email.substring(0, email.indexOf('@')), Normalizer.Form.NFC);
		String base = local.replaceAll("[^\\p{L}\\p{N}._-]", "").replaceAll("^[^\\p{L}\\p{N}]+", "");
		if (base.length() > 30) {
			base = base.substring(0, 30);
		}
		String lower = base.toLowerCase(Locale.ROOT);
		if (base.isEmpty() || lower.equals("server") || lower.equals("system")) {
			base = "user";
		}
		String candidate = base;
		for (int i = 2; this.people.nameTaken(project, candidate); i++) {
			candidate = base + "-" + i;
		}
		return candidate;
	}

}

package garlic.member.service;

import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import garlic.auth.Tokens;
import garlic.common.ApiError;
import garlic.common.ErrorCode;
import garlic.common.Inputs;
import garlic.login.dto.SignedIn;
import garlic.login.repository.UserRepository;
import garlic.member.dto.AgentTokenDto;
import garlic.member.dto.AgentTokenResponse;
import garlic.member.dto.InviteDto;
import garlic.member.dto.InvitedResponse;
import garlic.member.dto.NewInviteRequest;
import garlic.member.dto.OwnerChangeRequest;
import garlic.member.dto.PersonDto;
import garlic.member.dto.PersonResponse;
import garlic.member.dto.RoleChangeRequest;
import garlic.member.dto.SeatDto;
import garlic.member.entity.SeatRole;
import garlic.member.repository.InviteRepository;
import garlic.member.repository.MemberRepository;
import garlic.member.repository.SeatRepository;
import garlic.project.dto.ProjectDto;
import garlic.project.dto.ProjectSummaryResponse;
import garlic.project.repository.ProjectRepository;
import garlic.project.service.NewProjectService;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class MemberService {

	private static final Logger log = LoggerFactory.getLogger(MemberService.class);

	static final int OPEN_INVITES_MAX = 50;

	private static final String EMAIL = "^[^@\\s]+@[^@\\s]+\\.[^@\\s]+$";

	private final SeatRepository people;

	private final InviteRepository invites;

	private final MemberRepository members;

	private final ProjectRepository projects;

	private final UserRepository users;

	private final TransactionTemplate transaction;

	private final Clock clock;

	private final Duration inviteLife;

	public MemberService(SeatRepository people, InviteRepository invites, MemberRepository members, ProjectRepository projects,
			UserRepository users, TransactionTemplate transaction, Clock clock, @Value("${garlic.login.invite-life:7d}") Duration inviteLife) {
		this.people = people;
		this.invites = invites;
		this.members = members;
		this.projects = projects;
		this.users = users;
		this.transaction = transaction;
		this.clock = clock;
		if (inviteLife.isNegative() || inviteLife.isZero() || inviteLife.compareTo(Duration.ofDays(30)) > 0) {
			throw new IllegalStateException("GARLIC_INVITE_LIFE는 30일까지다.");
		}
		this.inviteLife = inviteLife;
	}

	public List<PersonResponse> people(SignedIn me, String key) {
		this.people.requireSeat(key, me);
		long now = this.clock.millis();
		Map<Long, List<AgentTokenResponse>> tokens = new HashMap<>();
		for (AgentTokenDto token : this.members.liveAgentTokens(key)) {
			tokens.computeIfAbsent(token.userId(), k -> new ArrayList<>())
				.add(new AgentTokenResponse(token.id(), token.label(), token.createdAt(), token.lastUsedAt()));
		}
		List<PersonResponse> list = new ArrayList<>();
		for (PersonDto person : this.people.active(key)) {
			list.add(new PersonResponse(person.id(), person.name(), person.email(), person.role(), "active",
					tokens.getOrDefault(person.userId(), List.of()), person.since()));
		}
		for (InviteDto invite : this.invites.open(key, now)) {
			list.add(invited(invite));
		}
		return list;
	}

	public InvitedResponse invite(SignedIn me, String key, NewInviteRequest request, String linkBase) {
		this.people.requireSeat(key, me).requireOwner();
		String email = Inputs.text(request.email()).toLowerCase(Locale.ROOT);
		if (email.length() > 320 || !email.matches(EMAIL)) {
			throw ApiError.invalid("메일 모양이 틀렸어요. 초대할 사람의 구글 계정 메일을 적어 주세요.");
		}
		String role = Inputs.text(request.role());
		if (!SeatRole.APPROVER.equals(role) && !SeatRole.MEMBER.equals(role)) {
			throw ApiError.invalid("자리는 approver(승인자)나 member(팀원)예요. 주인은 팀원 화면의 주인 넘기기로 바꿔 주세요.");
		}
		String token = Tokens.random();
		long now = this.clock.millis();
		long expiresAt = now + this.inviteLife.toMillis();
		long id;
		try {
			id = this.transaction.execute(tx -> {
				this.people.lockProject(key);
				this.people.requireSeat(key, me).requireOwner();
				this.invites.expireOld(key, now);
				boolean inside = this.people.active(key).stream().anyMatch(p -> p.email().equals(email));
				if (inside) {
					throw new ApiError(ErrorCode.ALREADY_IN, "이미 이 프로젝트에 들어와 있는 메일이에요. 자리를 바꾸려면 팀원 목록에서 바꿔 주세요.");
				}
				if (this.invites.open(key, now).size() >= OPEN_INVITES_MAX) {
					throw new ApiError(ErrorCode.TOO_MANY_INVITES, "열려 있는 초대가 " + OPEN_INVITES_MAX + "개예요. 안 쓰는 초대를 취소한 뒤 다시 해 주세요.");
				}
				return this.invites.insert(key, email, role, null, Tokens.hash(token), me.userId(), now, expiresAt);
			});
		}
		catch (DuplicateKeyException e) {
			throw new ApiError(ErrorCode.INVITED_ALREADY, "이 메일에는 이미 열려 있는 초대가 있어요. 다시 보내려면 그 초대를 취소한 뒤 초대해 주세요.");
		}
		log.info("초대: 프로젝트={} 자리={} 초대한 사람={} 초대={}", key, role, me.userId(), id);
		InviteDto invite = this.invites.byId(key, id).orElseThrow();
		return new InvitedResponse(invited(invite), linkBase + token, expiresAt);
	}

	public Map<String, Object> cancel(SignedIn me, String key, long id) {
		this.transaction.executeWithoutResult(tx -> {
			this.people.lockProject(key);
			this.people.requireSeat(key, me).requireOwner();
			if (this.invites.byId(key, id).isEmpty()) {
				throw ApiError.notFound("이 프로젝트에 없는 초대예요.");
			}
			if (this.invites.cancel(key, id, me.userId(), this.clock.millis()) == 0) {
				throw new ApiError(ErrorCode.INVITE_CLOSED, "이미 끝난 초대예요. 목록을 다시 불러 주세요.");
			}
		});
		return Map.of("id", id, "status", "canceled");
	}

	public PersonResponse changeRole(SignedIn me, String key, long id, RoleChangeRequest request) {
		String role = Inputs.text(request.role());
		if (!SeatRole.APPROVER.equals(role) && !SeatRole.MEMBER.equals(role)) {
			throw ApiError.invalid("자리는 approver(승인자)나 member(팀원)예요. 주인은 주인 넘기기로 바꿔 주세요.");
		}
		SeatDto changed = this.transaction.execute(tx -> {
			this.people.lockProject(key);
			SeatDto owner = this.people.requireSeat(key, me).requireOwner();
			SeatDto target = this.people.seatById(key, id).filter(SeatDto::active)
				.orElseThrow(() -> ApiError.notFound("이 프로젝트에 없는 사람이에요."));
			if (SeatRole.OWNER.equals(target.role())) {
				throw new ApiError(ErrorCode.OWNER_FIXED, "주인의 자리는 여기서 바꿀 수 없어요. 다른 사람에게 주인을 넘기면 승인자가 돼요.");
			}
			this.people.setRole(key, id, role, owner.name(), this.clock.millis());
			return this.people.seatById(key, id).orElseThrow();
		});
		log.info("자리 바꿈: 프로젝트={} 대상={} 자리={} 바꾼 사람={}", key, id, role, me.userId());
		return this.people.active(key).stream()
			.filter(p -> p.id() == changed.id())
			.findFirst()
			.map(p -> new PersonResponse(p.id(), p.name(), p.email(), p.role(), "active", List.of(), p.since()))
			.orElseThrow();
	}

	public void remove(SignedIn me, String key, long id) {
		this.transaction.executeWithoutResult(tx -> {
			this.people.lockProject(key);
			SeatDto owner = this.people.requireSeat(key, me).requireOwner();
			SeatDto target = this.people.seatById(key, id).filter(SeatDto::active)
				.orElseThrow(() -> ApiError.notFound("이 프로젝트에 없는 사람이에요. 목록을 다시 불러 주세요."));
			if (SeatRole.OWNER.equals(target.role())) {
				throw new ApiError(ErrorCode.OWNER_FIXED, "주인은 내보낼 수 없어요. 먼저 다른 사람에게 주인을 넘겨 주세요.");
			}
			this.people.leave(key, id, owner.name(), this.clock.millis());
		});
		log.info("내보냄: 프로젝트={} 대상={} 내보낸 사람={}", key, id, me.userId());
	}

	public ProjectSummaryResponse transfer(SignedIn me, String key, OwnerChangeRequest request) {
		if (request.personId() == null) {
			throw ApiError.invalid("personId가 없어요. 주인을 받을 사람을 골라 주세요.");
		}
		if (!key.equals(Inputs.text(request.typedKey()))) {
			throw ApiError.invalid("프로젝트 키를 그대로 적어야 넘길 수 있어요. 확인 칸에 '" + key + "'를 적어 주세요.");
		}
		this.transaction.executeWithoutResult(tx -> {
			// 받을 사람의 주인 프로젝트 수를 세는 동안 그 사람이 다른 프로젝트를 만들거나 받지 못하게 계정 줄을 먼저 잠근다.
			// 프로젝트 만들기, 되살리기, 초대 수락과 같은 순서(계정 다음 프로젝트)로 잠근다.
			this.people.seatById(key, request.personId()).ifPresent(seat -> this.users.lockLive(seat.userId()));
			this.people.lockProject(key);
			SeatDto owner = this.people.requireSeat(key, me).requireOwner();
			SeatDto target = this.people.seatById(key, request.personId()).filter(SeatDto::active)
				.orElseThrow(() -> ApiError.notFound("이 프로젝트에 없는 사람이에요. 먼저 초대해 들어오게 해 주세요."));
			if (target.id() == owner.id()) {
				throw ApiError.invalid("이미 주인이에요. 다른 사람을 골라 주세요.");
			}
			if (this.people.ownedCount(target.userId()) >= NewProjectService.OWNED_MAX) {
				throw new ApiError(ErrorCode.TOO_MANY_PROJECTS, "받을 사람이 이미 주인인 프로젝트가 " + NewProjectService.OWNED_MAX
						+ "개라서 넘길 수 없어요. 그 사람이 다른 프로젝트를 닫거나 넘긴 뒤 다시 해 주세요.");
			}
			long now = this.clock.millis();
			this.people.setRole(key, owner.id(), SeatRole.APPROVER, owner.name(), now);
			this.people.setRole(key, target.id(), SeatRole.OWNER, owner.name(), now);
		});
		log.info("주인 넘김: 프로젝트={} 넘긴 사람={} 받은 사람={}", key, me.userId(), request.personId());
		ProjectDto project = this.projects.project(key).orElseThrow(SeatRepository::notFound);
		return new ProjectSummaryResponse(key, project.label(), ProjectSummaryResponse.id(project.spaceId()),
				SeatRole.APPROVER, false);
	}

	private static PersonResponse invited(InviteDto invite) {
		return new PersonResponse(invite.id(), invite.email(), invite.email(), invite.role(), "invited", List.of(),
				invite.createdAt());
	}

}

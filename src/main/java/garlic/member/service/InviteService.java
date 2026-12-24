package garlic.member.service;

import java.time.Clock;
import java.util.Optional;

import garlic.auth.Tokens;
import garlic.common.ApiError;
import garlic.common.ErrorCode;
import garlic.login.dto.SignedIn;
import garlic.login.repository.UserRepository;
import garlic.login.service.AccountService;
import garlic.member.dto.InviteDto;
import garlic.member.dto.InviteViewResponse;
import garlic.member.dto.SeatDto;
import garlic.member.entity.SeatRole;
import garlic.member.repository.InviteRepository;
import garlic.member.repository.SeatRepository;
import garlic.project.dto.ProjectDto;
import garlic.project.dto.ProjectSummaryResponse;
import garlic.project.repository.ProjectRepository;
import garlic.project.service.NewProjectService;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/** 받은 초대 링크를 보여 주고 수락한다. 초대를 만들고 취소하는 것은 {@link MemberService}가 한다. */
@Service
public class InviteService {

	private static final Logger log = LoggerFactory.getLogger(InviteService.class);

	private final InviteRepository invites;

	private final SeatRepository people;

	private final ProjectRepository projects;

	private final AccountService accounts;

	private final UserRepository users;

	private final TransactionTemplate transaction;

	private final Clock clock;

	public InviteService(InviteRepository invites, SeatRepository people, ProjectRepository projects, AccountService accounts, UserRepository users,
			TransactionTemplate transaction, Clock clock) {
		this.invites = invites;
		this.people = people;
		this.projects = projects;
		this.accounts = accounts;
		this.users = users;
		this.transaction = transaction;
		this.clock = clock;
	}

	/**
	 * 받은 초대를 보여 준다. 다른 메일로 온 초대면 메일을 가린다.
	 *
	 * @param me 로그인한 사람
	 * @param value 초대 링크에 든 값
	 * @return 프로젝트, 자리, 초대한 사람, 기한, 내 메일로 온 초대인지
	 * @throws ApiError 없는 초대이거나, 이미 끝난 초대이거나, 프로젝트가 닫혔을 때
	 */
	public InviteViewResponse invite(SignedIn me, String value) {
		InviteDto invite = held(value);
		boolean forMe = invite.email().equals(me.email());
		return new InviteViewResponse(invite.project(), invite.projectLabel(), invite.role(), invite.invitedBy(),
				forMe ? invite.email() : Masks.email(invite.email()), forMe, invite.expiresAt());
	}

	/**
	 * 초대를 수락해 프로젝트에 들어간다. 주인 초대를 수락하면 지금 주인은 승인자가 된다.
	 *
	 * @param me 로그인한 사람. 초대받은 메일과 같아야 한다
	 * @param value 초대 링크에 든 값
	 * @return 들어간 프로젝트와 내 자리
	 * @throws ApiError 초대를 쓸 수 없거나, 다른 메일로 온 초대이거나, 주인인 프로젝트 수가 한도에 닿았을 때
	 */
	public ProjectSummaryResponse accept(SignedIn me, String value) {
		InviteDto invite = held(value);
		SeatDto seat = join(invite, me);
		Optional<ProjectDto> project = this.projects.project(seat.project());
		return new ProjectSummaryResponse(seat.project(), project.map(ProjectDto::label).orElse(seat.project()),
				ProjectSummaryResponse.id(project.map(ProjectDto::spaceId).orElse(null)), seat.role(), false);
	}

	/** 초대 링크의 값으로 초대를 찾는다. 이미 끝난 초대도 준다. DB에는 해시만 있어서 해시로 찾는다. */
	public Optional<InviteDto> find(String value) {
		return (value == null || value.length() > 100) ? Optional.empty() : this.invites.byHash(Tokens.hash(value));
	}

	/** 열려 있고 프로젝트도 닫히지 않은 초대만 준다. */
	private InviteDto held(String value) {
		InviteDto invite = find(value).orElse(null);
		if (invite == null) {
			throw ApiError.notFound("받아 둔 초대가 없어요. 받은 초대 링크를 다시 열어 주세요.");
		}
		if (!invite.open(this.clock.millis())) {
			throw new ApiError(ErrorCode.INVITE_CLOSED, "이 초대는 이미 쓰였거나, 취소됐거나, 기한이 지났어요. 주인에게 다시 초대해 달라고 말해 주세요.");
		}
		requireOpenProject(invite.project());
		return invite;
	}

	private void requireOpenProject(String project) {
		if (!this.projects.open(project)) {
			throw ApiError.notFound("이 초대의 프로젝트가 닫혀서 들어갈 수 없어요. 초대한 사람에게 물어 주세요.");
		}
	}

	private SeatDto join(InviteDto found, SignedIn me) {
		if (!found.email().equals(me.email())) {
			throw new ApiError(ErrorCode.OTHER_EMAIL,
					"이 초대는 다른 메일(" + Masks.email(found.email()) + ")로 왔어요. 로그아웃한 뒤 그 메일의 구글 계정으로 로그인해 링크를 다시 열어 주세요.");
		}
		String project = found.project();
		try {
			SeatDto seat = this.transaction.execute(tx -> {
				long now = this.clock.millis();
				// 계정 다음 프로젝트 순서로 잠근 뒤 초대를 다시 읽는다
				if (!this.users.lockLive(me.userId())) {
					throw new ApiError(ErrorCode.LEFT_ALREADY, "이미 탈퇴한 계정이에요. 다시 로그인해 주세요.");
				}
				this.people.lockProject(project);
				requireOpenProject(project);
				InviteDto invite = this.invites.byId(project, found.id()).orElseThrow();
				if (!invite.open(now)) {
					throw new ApiError(ErrorCode.INVITE_CLOSED, "이 초대는 이미 쓰였거나, 취소됐거나, 기한이 지났어요. 주인에게 다시 초대해 달라고 말해 주세요.");
				}
				// 주인 초대면 한도를 보고, 지금 주인을 승인자로 내린다
				Optional<SeatDto> mine = this.people.seat(project, me.userId());
				String role = invite.role();
				boolean ownsAlready = mine.map(SeatDto::owner).orElse(false);
				if (SeatRole.OWNER.equals(role) && !ownsAlready
						&& this.people.ownedCount(me.userId()) >= NewProjectService.OWNED_MAX) {
					throw new ApiError(ErrorCode.TOO_MANY_PROJECTS, "주인인 프로젝트가 " + NewProjectService.OWNED_MAX
							+ "개라서 주인 초대를 받을 수 없어요. 다른 프로젝트를 닫거나 주인을 넘긴 뒤 다시 열어 주세요.");
				}
				if (SeatRole.OWNER.equals(role)) {
					this.people.owner(project)
						.filter(owner -> owner.userId() != me.userId())
						.ifPresent(owner -> this.people.setRole(project, owner.id(), SeatRole.APPROVER, "server", now));
				}
				// 이미 자리가 있으면 더 높은 자리로 맞추고, 없으면 새로 만든다
				long seatId;
				if (mine.isPresent()) {
					if (invite.name() != null && !invite.name().equals(mine.get().name())) {
						throw new ApiError(ErrorCode.NAME_DIFFERS, "이 프로젝트에 이미 다른 이름(" + mine.get().name()
								+ ")으로 들어와 있어요. 서버 명령의 --name을 그 이름으로 고쳐 다시 초대해 주세요.");
					}
					String nextRole = mine.get().active() ? higher(mine.get().role(), role) : role;
					this.people.setRole(project, mine.get().id(), nextRole, mine.get().name(), now);
					seatId = mine.get().id();
				}
				else {
					String name = invite.name();
					if (name != null) {
						this.people.linkTokens(project, name, me.userId());
					}
					else {
						name = this.accounts.nameFor(project, me.email());
					}
					seatId = this.people.insert(project, me.userId(), name, role, name, now);
				}
				// 초대를 쓴 것으로 바꾼다. 이미 쓰였으면 모두 되돌린다
				if (this.invites.accept(invite.id(), me.userId(), now) == 0) {
					throw new ApiError(ErrorCode.INVITE_CLOSED, "이 초대는 이미 쓰였어요. 목록을 다시 불러 주세요.");
				}
				return this.people.seatById(project, seatId).orElseThrow();
			});
			log.info("초대 수락: 프로젝트={} 사람={} 자리={}", project, me.userId(), seat.role());
			return seat;
		}
		catch (DuplicateKeyException e) {
			throw new ApiError(ErrorCode.BUSY, "같은 순간에 자리가 바뀌었어요. 다시 해 주세요.");
		}
	}

	private static String higher(String a, String b) {
		return rank(a) >= rank(b) ? a : b;
	}

	private static int rank(String role) {
		return switch (role) {
			case SeatRole.OWNER -> 3;
			case SeatRole.APPROVER -> 2;
			default -> 1;
		};
	}

}

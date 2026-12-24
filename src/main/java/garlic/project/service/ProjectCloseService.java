package garlic.project.service;

import java.time.Clock;
import java.time.Duration;

import garlic.common.ApiError;
import garlic.common.ErrorCode;
import garlic.common.Inputs;
import garlic.login.dto.SignedIn;
import garlic.login.repository.UserRepository;
import garlic.member.dto.SeatDto;
import garlic.member.entity.SeatRole;
import garlic.member.repository.SeatRepository;
import garlic.project.dto.ProjectCloseRequest;
import garlic.project.dto.ProjectDto;
import garlic.project.dto.ProjectSummaryResponse;
import garlic.project.repository.ProjectRepository;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/** 프로젝트를 닫고, 30일 안이면 되살린다. 닫아도 데이터는 지우지 않는다. */
@Service
public class ProjectCloseService {

	private static final Logger log = LoggerFactory.getLogger(ProjectCloseService.class);

	public static final Duration REOPEN_WITHIN = Duration.ofDays(30);

	private final UserRepository users;

	private final SeatRepository people;

	private final ProjectRepository projects;

	private final TransactionTemplate transaction;

	private final Clock clock;

	public ProjectCloseService(UserRepository users, SeatRepository people, ProjectRepository projects,
			TransactionTemplate transaction, Clock clock) {
		this.users = users;
		this.people = people;
		this.projects = projects;
		this.transaction = transaction;
		this.clock = clock;
	}

	/**
	 * 프로젝트를 닫는다.
	 *
	 * @param me 로그인한 사람. 주인이어야 한다
	 * @param key 프로젝트 키
	 * @param request 확인용으로 적은 프로젝트 키
	 * @throws ApiError 키를 다르게 적었거나, 주인이 아니거나, 이미 닫혔을 때
	 */
	public void close(SignedIn me, String key, ProjectCloseRequest request) {
		if (!key.equals(Inputs.text(request.typedKey()))) {
			throw ApiError.invalid("프로젝트 키를 그대로 적어야 닫을 수 있어요. 확인 칸에 '" + key + "'를 적어 주세요.");
		}
		this.transaction.executeWithoutResult(tx -> {
			this.people.lockProject(key);
			SeatDto owner = this.people.requireSeat(key, me).requireOwner();
			if (!this.projects.close(key, owner.name(), this.clock.millis())) {
				throw new ApiError(ErrorCode.CLOSED_ALREADY, "이미 닫힌 프로젝트예요. 프로젝트 목록을 다시 불러 주세요.");
			}
		});
		log.info("프로젝트를 닫음: 프로젝트={} 주인={}", key, me.userId());
	}

	/**
	 * 닫은 프로젝트를 되살린다.
	 *
	 * @param me 로그인한 사람. 닫힌 프로젝트의 주인이어야 한다
	 * @param key 프로젝트 키
	 * @return 되살린 프로젝트
	 * @throws ApiError 주인이 아니거나, 닫히지 않았거나, 닫은 지 30일이 지났거나, 주인인 프로젝트 수가 한도에 닿았을 때
	 */
	public ProjectSummaryResponse reopen(SignedIn me, String key) {
		ProjectDto reopened = this.transaction.execute(tx -> {
			// 계정 다음 프로젝트 순서로 잠근다
			if (!this.users.lockLive(me.userId())) {
				throw new ApiError(ErrorCode.LEFT_ALREADY, "이미 탈퇴한 계정이에요. 다시 로그인해 주세요.");
			}
			this.people.lockProject(key);
			ProjectDto project = this.projects.project(key).orElseThrow(SeatRepository::notFound);
			// 닫힌 프로젝트라 닫혀 있어도 자리를 읽는 쪽을 쓴다
			SeatDto owner = this.people.seatEvenIfClosed(key, me.userId())
				.filter(SeatDto::owner)
				.orElseThrow(SeatRepository::notFound);
			if (project.closedAt() == null) {
				throw new ApiError(ErrorCode.NOT_CLOSED, "닫히지 않은 프로젝트예요. 프로젝트 목록을 다시 불러 주세요.");
			}
			long now = this.clock.millis();
			if (now - project.closedAt() > REOPEN_WITHIN.toMillis()) {
				throw new ApiError(ErrorCode.TOO_LATE, "닫은 지 " + REOPEN_WITHIN.toDays()
						+ "일이 지나서 되살릴 수 없어요. 서버를 맡은 사람에게 말해 주세요.");
			}
			if (this.people.ownedCount(me.userId()) >= NewProjectService.OWNED_MAX) {
				throw new ApiError(ErrorCode.TOO_MANY_PROJECTS, "주인인 프로젝트가 " + NewProjectService.OWNED_MAX
						+ "개라서 되살릴 수 없어요. 다른 프로젝트를 닫거나 주인을 넘긴 뒤 다시 해 주세요.");
			}
			if (!this.projects.reopen(key, project.closedAt(), owner.name(), now)) {
				throw new ApiError(ErrorCode.CHANGED, "그 사이에 프로젝트가 바뀌었어요. 프로젝트 목록을 다시 불러 주세요.");
			}
			return project;
		});
		log.info("프로젝트를 되살림: 프로젝트={} 주인={}", key, me.userId());
		return new ProjectSummaryResponse(key, reopened.label(), ProjectSummaryResponse.id(reopened.spaceId()),
				SeatRole.OWNER, false);
	}

}

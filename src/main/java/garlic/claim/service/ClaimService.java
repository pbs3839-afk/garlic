package garlic.claim.service;

import java.time.Clock;

import garlic.claim.dto.ClaimListResponse;
import garlic.claim.dto.ClaimReleaseResponse;
import garlic.claim.repository.ClaimRepository;
import garlic.common.ApiError;
import garlic.common.ErrorCode;
import garlic.login.dto.SignedIn;
import garlic.member.repository.SeatRepository;

import org.springframework.stereotype.Service;

/**
 * 사람이 화면에서 보는 작업 중 표시. 살아 있는 표시를 읽고, 승인자가 남의 표시를 풀어 준다.
 *
 * <p>에이전트가 표시를 거는 일(claim_area)은 MCP 도구가, 파일마다 확인하는 일은 {@link ClaimCheckService}가 한다.
 */
@Service
public class ClaimService {

	private final SeatRepository people;

	private final ClaimRepository claims;

	private final Clock clock;

	public ClaimService(SeatRepository people, ClaimRepository claims, Clock clock) {
		this.people = people;
		this.claims = claims;
		this.clock = clock;
	}

	/**
	 * 프로젝트에 살아 있는 작업 중 표시를 모두 읽는다. 만료된 표시는 빼고 돌려준다.
	 *
	 * @param me 로그인한 사람
	 * @param project 프로젝트 키
	 * @return 살아 있는 표시 목록
	 * @throws ApiError 이 프로젝트에 자리가 없을 때 NOT_FOUND
	 */
	public ClaimListResponse claims(SignedIn me, String project) {
		// 팀원이면 누구나 볼 수 있다. 자리가 없으면 프로젝트가 없는 것처럼 404를 던진다
		this.people.requireSeat(project, me);
		return new ClaimListResponse(this.claims.live(project, this.clock.millis()));
	}

	/**
	 * 남이 건 작업 중 표시를 사람이 풀어 준다. 에이전트가 멈췄는데 표시가 남아 다른 사람을 막을 때 쓴다.
	 *
	 * @param me 로그인한 사람. 승인자나 주인이어야 한다
	 * @param project 프로젝트 키
	 * @param id 풀 표시 번호
	 * @return 푼 표시 번호와 "released"
	 * @throws ApiError 자리가 없거나 표시가 없을 때 NOT_FOUND, 승인자가 아닐 때 APPROVER_ONLY, 이미 풀렸거나 만료됐을 때
	 * RELEASED_ALREADY
	 */
	public ClaimReleaseResponse release(SignedIn me, String project, long id) {
		// 승인자와 주인만 남의 표시를 풀 수 있다. 푼 사람 이름을 기록에 남긴다
		String by = this.people.requireSeat(project, me).requireApprover().name();

		// 없는 번호(404)와 이미 풀린 표시(409)를 나눠 알린다
		if (!this.claims.exists(project, id)) {
			throw ApiError.notFound("이 프로젝트에 없는 표시예요(#" + id + ").");
		}

		// 바뀐 줄이 0이면 그 사이 풀렸거나 만료됐다
		if (this.claims.forceRelease(project, id, by, this.clock.millis()) == 0) {
			throw new ApiError(ErrorCode.RELEASED_ALREADY, "이미 풀린 표시예요(#" + id + "). 목록을 다시 불러 주세요.");
		}
		return new ClaimReleaseResponse(id, "released");
	}

}

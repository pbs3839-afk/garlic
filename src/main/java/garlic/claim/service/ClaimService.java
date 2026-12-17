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

	public ClaimListResponse claims(SignedIn me, String project) {
		this.people.requireSeat(project, me);
		return new ClaimListResponse(this.claims.live(project, this.clock.millis()));
	}

	public ClaimReleaseResponse release(SignedIn me, String project, long id) {
		String by = this.people.requireSeat(project, me).requireApprover().name();
		if (!this.claims.exists(project, id)) {
			throw ApiError.notFound("이 프로젝트에 없는 표시예요(#" + id + ").");
		}
		if (this.claims.forceRelease(project, id, by, this.clock.millis()) == 0) {
			throw new ApiError(ErrorCode.RELEASED_ALREADY, "이미 풀린 표시예요(#" + id + "). 목록을 다시 불러 주세요.");
		}
		return new ClaimReleaseResponse(id, "released");
	}

}

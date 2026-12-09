package garlic.claim.service;

import java.time.Clock;
import java.util.Optional;

import garlic.auth.Caller;
import garlic.claim.dto.ClaimCheckRequest;
import garlic.claim.dto.ClaimCheckResponse;
import garlic.claim.dto.ClaimDto;
import garlic.claim.repository.ClaimRepository;
import garlic.common.Inputs;
import garlic.common.Times;

import org.springframework.stereotype.Service;

@Service
public class ClaimCheckService {

	private static final long MIN_GAIN = 60_000L;

	private final ClaimRepository claims;

	private final Clock clock;

	public ClaimCheckService(ClaimRepository claims, Clock clock) {
		this.claims = claims;
		this.clock = clock;
	}

	public ClaimCheckResponse check(Caller caller, ClaimCheckRequest check) {
		String project = caller.project();
		String owner = caller.member();
		String path = ClaimRules.normalize(Inputs.text(check.path()));
		String branch = Inputs.text(check.branch());
		ClaimRules.checkPath(path, "path");
		ClaimRules.checkBranch(branch, "branch");

		long now = this.clock.millis();
		Optional<ClaimDto> covering = this.claims.covering(project, path, now);
		if (covering.isPresent()) {
			ClaimDto claim = covering.get();
			if (claim.owner().equals(owner) && claim.branch().equals(branch)) {
				return mine(claim, now);
			}
			String whose = claim.owner().equals(owner) ? "내 주인(" + owner + ")이 다른 브랜치에서 등록한 표시" : claim.owner() + "의 표시";
			return new ClaimCheckResponse("taken",
					"이 파일은 " + whose + "(#" + claim.id() + ") 안에 있다(" + path + "). 역할 " + claim.role() + ", 브랜치 "
							+ claim.branch() + ", 하는 일 \"" + claim.summary() + "\", " + Times.ago(now, claim.createdAt())
							+ " 시작, 영역 " + String.join(", ", claim.areas()) + ". 이 파일을 고치지 않고 사람에게 알린다.",
					claim);
		}
		Optional<Long> expired = this.claims.expiredMine(project, owner, branch, path, now);
		if (expired.isPresent()) {
			return new ClaimCheckResponse("mine_expired", "이 파일을 잡았던 내 표시(#" + expired.get()
					+ ")가 만료됐다. 그 사이 다른 에이전트가 고쳤을 수 있다. claim_area로 다시 등록하고 이어서 한다.", null);
		}
		return new ClaimCheckResponse("free", "살아 있는 표시가 없는 곳이다.", null);
	}

	private ClaimCheckResponse mine(ClaimDto claim, long now) {
		long expiresAt = ClaimRules.extended(claim.createdAt(), claim.expiresAt(), now, ClaimRules.DEFAULT_HOURS);
		if (expiresAt - claim.expiresAt() >= MIN_GAIN) {
			if (this.claims.extend(claim.id(), expiresAt, now) == 0) {
				return new ClaimCheckResponse("mine_expired", "이 파일을 잡았던 내 표시(#" + claim.id()
						+ ")가 방금 만료됐다. claim_area로 다시 등록하고 이어서 한다.", null);
			}
			claim = new ClaimDto(claim.id(), claim.owner(), claim.role(), claim.tool(), claim.branch(), claim.summary(),
					claim.areas(), claim.createdAt(), expiresAt);
		}
		return new ClaimCheckResponse("mine", "내 표시(#" + claim.id() + ") 안이다. 만료: " + Times.at(claim.expiresAt()) + ".", claim);
	}

}

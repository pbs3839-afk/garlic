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

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class ClaimCheckService {

	private static final Logger log = LoggerFactory.getLogger(ClaimCheckService.class);

	private static final long MIN_GAIN = 60_000L;

	private final ClaimRepository claims;

	private final TransactionTemplate transaction;

	private final Clock clock;

	public ClaimCheckService(ClaimRepository claims, TransactionTemplate transaction, Clock clock) {
		this.claims = claims;
		this.transaction = transaction;
		this.clock = clock;
	}

	/**
	 * 파일을 고칠 때마다 훅이 부른다. 읽기와 만료 늘리기를 트랜잭션 하나로 한다. 교착으로 지거나 잠금을 기다리다 시간이
	 * 다 되면 트랜잭션을 되돌리고 처음부터 한 번 다시 한다. 그래도 지면 500이 나가고 훅이 확인하지 못했다고 경고한다.
	 */
	public ClaimCheckResponse check(Caller caller, ClaimCheckRequest check) {
		String project = caller.project();
		String owner = caller.member();
		String path = ClaimRules.normalize(Inputs.text(check.path()));
		String branch = Inputs.text(check.branch());
		ClaimRules.checkPath(path, "path");
		ClaimRules.checkBranch(branch, "branch");

		try {
			return this.transaction.execute(tx -> check(project, owner, path, branch));
		}
		catch (PessimisticLockingFailureException e) {
			log.warn("경로 확인이 잠금에서 져서 한 번 다시 한다: {}", e.getClass().getSimpleName());
			return this.transaction.execute(tx -> check(project, owner, path, branch));
		}
	}

	private ClaimCheckResponse check(String project, String owner, String path, String branch) {
		long now = this.clock.millis();
		Optional<ClaimDto> covering = this.claims.covering(project, path, now);
		if (covering.isPresent()) {
			ClaimDto claim = covering.get();
			if (claim.owner().equals(owner) && claim.branch().equals(branch)) {
				return mine(project, claim, now);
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

	private ClaimCheckResponse mine(String project, ClaimDto claim, long now) {
		long expiresAt = ClaimRules.extended(claim.createdAt(), claim.expiresAt(), now, ClaimRules.DEFAULT_HOURS);
		if (expiresAt - claim.expiresAt() >= MIN_GAIN) {
			// 표시 줄을 바꾸기 전에 claim_area, log_work, release_area와 같이 프로젝트 줄을 먼저 잠근다. 순서가 다르면
			// claim_area의 만료 정리(인덱스 먼저)와 이 늘리기(표시 줄 먼저)가 서로 기다리다 교착이 난다(docs/load-test.md).
			// 늘리기는 표시 하나에 1분에 한 번이라, 확인 대부분은 잠그지 않고 읽기만 한다.
			this.claims.lockProject(project);
			// 0이면 읽은 뒤 잠그기 전에 표시가 만료됐거나 누가 release_area로 풀었다. 어느 쪽인지 가리지 않는다.
			if (this.claims.extend(claim.id(), expiresAt, now) == 0) {
				return new ClaimCheckResponse("mine_expired", "이 파일을 잡았던 내 표시(#" + claim.id()
						+ ")가 방금 만료됐거나 풀렸다. 그 사이 다른 에이전트가 고쳤을 수 있다. claim_area로 다시 등록하고 이어서 한다.", null);
			}
			claim = new ClaimDto(claim.id(), claim.owner(), claim.role(), claim.tool(), claim.branch(), claim.summary(),
					claim.areas(), claim.createdAt(), expiresAt);
		}
		return new ClaimCheckResponse("mine", "내 표시(#" + claim.id() + ") 안이다. 만료: " + Times.at(claim.expiresAt()) + ".", claim);
	}

}

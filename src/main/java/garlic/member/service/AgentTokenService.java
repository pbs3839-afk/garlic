package garlic.member.service;

import java.time.Clock;
import java.util.Map;

import garlic.auth.Tokens;
import garlic.common.ApiError;
import garlic.common.ErrorCode;
import garlic.common.Inputs;
import garlic.common.Secrets;
import garlic.login.dto.SignedIn;
import garlic.member.dto.AgentTokenDto;
import garlic.member.dto.ConnectionResponse;
import garlic.member.dto.IssuedAgentTokenResponse;
import garlic.member.dto.NewTokenRequest;
import garlic.member.dto.SeatDto;
import garlic.member.repository.MemberRepository;
import garlic.member.repository.SeatRepository;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

@Service
public class AgentTokenService {

	private static final Logger log = LoggerFactory.getLogger(AgentTokenService.class);

	static final int AGENT_TOKENS_MAX = 5;

	private final SeatRepository people;

	private final MemberRepository members;

	private final TransactionTemplate transaction;

	private final Clock clock;

	public AgentTokenService(SeatRepository people, MemberRepository members, TransactionTemplate transaction, Clock clock) {
		this.people = people;
		this.members = members;
		this.transaction = transaction;
		this.clock = clock;
	}

	public IssuedAgentTokenResponse issue(SignedIn me, String key, NewTokenRequest request) {
		this.people.requireSeat(key, me);
		String label = Inputs.text(request.label());
		if (label.isEmpty() || label.length() > 40) {
			throw ApiError.invalid("이름표는 1~40자예요. 어느 컴퓨터의 토큰인지 적어 주세요. 예: 집 노트북");
		}
		if (Secrets.looksLikeSecret(label)) {
			throw ApiError.invalid("이름표에 비밀 값처럼 보이는 것이 있어요. 컴퓨터 이름만 적어 주세요.");
		}
		String token = Tokens.issueAgent();
		long id = this.transaction.execute(tx -> {
			this.people.lockProject(key);
			SeatDto now = this.people.requireSeat(key, me);
			if (this.members.liveAgentCount(key, me.userId()) >= AGENT_TOKENS_MAX) {
				throw new ApiError(ErrorCode.TOO_MANY_TOKENS,
						"이 프로젝트에서 살아 있는 에이전트용 토큰이 이미 " + AGENT_TOKENS_MAX + "개예요. 안 쓰는 토큰을 폐기한 뒤 다시 발급해 주세요.");
			}
			return this.members.insertAgent(key, now.name(), me.userId(), label, Tokens.hash(token), this.clock.millis());
		});
		log.info("에이전트용 토큰 발급: 프로젝트={} 사람={} 토큰={}", key, me.userId(), id);
		return new IssuedAgentTokenResponse(id, label, token);
	}

	public ConnectionResponse connection(SignedIn me, String key, long id) {
		SeatDto seat = this.people.requireSeat(key, me);
		AgentTokenDto token = mineOrOwner(key, id, seat);
		// 폐기한 토큰은 예전에 쓰였어도 연결된 것이 아니다. 화면이 아는 상태는 waiting과 connected뿐이라 409로 알린다.
		if (!"active".equals(token.status())) {
			throw new ApiError(ErrorCode.REVOKED, "폐기한 토큰이에요. 새 토큰을 발급해 연결해 주세요.");
		}
		return new ConnectionResponse(token.lastUsedAt() == null ? "waiting" : "connected", token.lastUsedAt(), null);
	}

	public Map<String, Object> revoke(SignedIn me, String key, long id) {
		this.transaction.executeWithoutResult(tx -> {
			this.people.lockProject(key);
			SeatDto seat = this.people.requireSeat(key, me);
			AgentTokenDto token = mineOrOwner(key, id, seat);
			if (this.members.revoke(key, token.id(), seat.name(), this.clock.millis()) == 0) {
				throw new ApiError(ErrorCode.REVOKED_ALREADY, "이미 폐기한 토큰이에요. 목록을 다시 불러 주세요.");
			}
		});
		log.info("에이전트용 토큰 폐기: 프로젝트={} 토큰={} 폐기한 사람={}", key, id, me.userId());
		return Map.of("id", id, "status", "revoked");
	}

	private AgentTokenDto mineOrOwner(String key, long id, SeatDto seat) {
		AgentTokenDto token = this.members.agentToken(key, id)
			.orElseThrow(() -> ApiError.notFound("이 프로젝트에 없는 토큰이에요."));
		if (token.userId() != seat.userId() && !seat.owner()) {
			throw new ApiError(ErrorCode.NOT_YOURS, "내 토큰이나 주인만 다룰 수 있어요. 토큰을 만든 사람에게 말해 주세요.");
		}
		return token;
	}

}

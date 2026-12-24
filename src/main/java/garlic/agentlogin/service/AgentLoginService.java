package garlic.agentlogin.service;

import java.time.Clock;
import java.time.Duration;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

import garlic.agentlogin.dto.HeldAgentLoginDto;
import garlic.agentlogin.dto.IssuedCodeDto;
import garlic.agentlogin.dto.IssuedTokensDto;
import garlic.agentlogin.dto.TakenCodeDto;
import garlic.agentlogin.repository.AgentClientRepository;
import garlic.agentlogin.repository.AgentLoginRepository;
import garlic.auth.Tokens;
import garlic.member.dto.SeatDto;
import garlic.member.repository.SeatRepository;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

/** 에이전트가 받는 토큰: 인증 코드를 토큰으로 바꾸고, 갱신하고, 로그아웃한다. DB에는 토큰의 해시만 둔다. */
@Service
public class AgentLoginService {

	private static final Logger log = LoggerFactory.getLogger(AgentLoginService.class);

	private final AgentLoginRepository logins;

	private final AgentClientRepository clients;

	private final SeatRepository people;

	private final IssuedCodes codes;

	private final TransactionTemplate transaction;

	private final Clock clock;

	private final long rotationGrace;

	private record JustRotated(String refreshHash, long at) {
	}

	/** 연결마다 방금 바꾼 갱신 토큰. 유예 시간만큼만 메모리에 둔다. 서버가 한 대라는 것이 전제다. */
	private final Map<Long, JustRotated> justRotated = new HashMap<>();

	public AgentLoginService(AgentLoginRepository logins, AgentClientRepository clients, SeatRepository people, IssuedCodes codes,
			TransactionTemplate transaction, Clock clock,
			@Value("${garlic.agent-login.rotation-grace:10s}") Duration rotationGrace) {
		this.rotationGrace = rotationGrace.toMillis();
		this.logins = logins;
		this.clients = clients;
		this.people = people;
		this.codes = codes;
		this.transaction = transaction;
		this.clock = clock;
	}

	/**
	 * 인증 코드를 접근 토큰과 갱신 토큰으로 바꾼다. 이미 쓴 코드가 다시 오면 그 코드로 만든 연결을 끊는다.
	 *
	 * @param code 인증 코드
	 * @param clientId 프로그램 번호
	 * @param redirectUri 로그인을 시작할 때의 돌아갈 주소
	 * @param verifier PKCE code_verifier
	 * @param resource 붙을 프로젝트의 MCP 주소
	 * @param issuer 이 서버의 주소
	 * @return 토큰 둘과 접근 토큰이 남은 초
	 * @throws OAuthError 코드나 함께 온 값이 틀렸거나, 자리가 없거나, 연결이 한도에 닿았을 때
	 */
	public IssuedTokensDto exchange(String code, String clientId, String redirectUri, String verifier, String resource,
			String issuer) {
		// 코드는 한 번만 쓴다. 다시 왔으면 새어 나간 것으로 본다
		String codeHash = Tokens.hash(code);
		TakenCodeDto taken = this.codes.take(codeHash);
		if (taken.reusedLoginId().isPresent()) {
			long id = taken.reusedLoginId().get();
			this.logins.revoke(id, "server", "code_reuse", this.clock.millis());
			log.warn("쓴 인증 코드가 다시 와서 그 코드로 만든 연결을 끊음: 연결={}", id);
		}
		IssuedCodeDto found = taken.code()
			.orElseThrow(() -> OAuthError.invalidGrant("코드를 모르거나, 1분이 지났거나, 이미 썼어요. 처음부터 다시 로그인해 주세요."));
		// 코드를 받은 그 프로그램, 그 로그인인지 확인한다
		if (!found.clientId().equals(clientId) || !found.redirectUri().equals(redirectUri)) {
			throw OAuthError.invalidGrant("코드를 받은 프로그램이나 돌아갈 주소가 달라요. 처음부터 다시 로그인해 주세요.");
		}
		if (!OAuthRules.verifierMatches(verifier, found.codeChallenge())) {
			throw OAuthError.invalidGrant("code_verifier가 로그인을 시작할 때의 값과 맞지 않아요. 처음부터 다시 로그인해 주세요.");
		}
		if (resource == null || !resource.equals(OAuthRules.resource(issuer, found.project()))) {
			throw new OAuthError(org.springframework.http.HttpStatus.BAD_REQUEST, "invalid_target",
					"resource가 로그인할 때 고른 프로젝트의 MCP 주소와 달라요. 같은 주소로 보내 주세요.");
		}
		// 토큰을 만든다. 어느 것도 연결이 끝나는 시각을 넘지 않는다
		String access = OAuthRules.ACCESS_PREFIX + Tokens.random();
		String refresh = OAuthRules.REFRESH_PREFIX + Tokens.random();
		long now = this.clock.millis();
		long endsAt = now + OAuthRules.LOGIN_LIFE;
		long accessExpiresAt = Math.min(now + OAuthRules.ACCESS_LIFE, endsAt);
		long refreshExpiresAt = Math.min(now + OAuthRules.REFRESH_IDLE, endsAt);
		Long id = this.transaction.execute(status -> {
			// 잠근 뒤 자리와 연결 수를 다시 본다
			this.people.lockProject(found.project());
			boolean seated = this.people.seat(found.project(), found.userId()).filter(SeatDto::active).isPresent();
			if (!seated) {
				return null;
			}
			if (this.logins.liveCount(found.project(), found.userId(), now) >= OAuthRules.MAX_LOGINS) {
				return -1L;
			}
			return this.logins.insert(found.project(), found.userId(), found.clientId(), found.scope(),
					Tokens.hash(access), accessExpiresAt, Tokens.hash(refresh), refreshExpiresAt, now, endsAt);
		});
		if (id == null) {
			throw OAuthError.invalidGrant("이 프로젝트에 자리가 없어요. 프로젝트 주인에게 초대를 받은 뒤 다시 로그인해 주세요.");
		}
		if (id < 0) {
			throw OAuthError.invalidGrant("이 프로젝트에 붙인 에이전트가 " + OAuthRules.MAX_LOGINS
					+ "개라서 더 붙일 수 없어요. 에이전트 연결 화면에서 안 쓰는 연결을 끊고 다시 로그인해 주세요.");
		}
		// 이 코드가 다시 오면 끊을 연결을 적어 둔다
		this.codes.attach(codeHash, id);
		this.clients.touch(clientId, now);
		log.info("에이전트 로그인: 연결={} 프로젝트={} 사람={} 범위={}", id, found.project(), found.userId(), found.scope());
		return new IssuedTokensDto(access, refresh, (accessExpiresAt - now) / 1000, found.scope());
	}

	private record Refreshed(IssuedTokensDto issued, Long reusedLoginId, String refusal) {
	}

	/**
	 * 갱신 토큰으로 두 토큰을 새것으로 바꾼다. 이미 바꾼 토큰이 다시 오거나 다른 프로그램이 보내면 연결을 끊는다. 몇 번 전의 토큰이든
	 * 같다. 바로 전 토큰만 유예 시간 동안 끊지 않는다.
	 *
	 * @param refreshToken 갱신 토큰
	 * @param clientId 프로그램 번호
	 * @param resource 붙은 프로젝트의 MCP 주소
	 * @param issuer 이 서버의 주소
	 * @return 새 토큰 둘
	 * @throws OAuthError 토큰을 모르거나, 연결이 끝났거나, 값이 다르거나, 자리가 없어졌을 때
	 */
	public IssuedTokensDto refresh(String refreshToken, String clientId, String resource, String issuer) {
		String hash = Tokens.hash(refreshToken);
		String firstHash = Tokens.hash(OAuthRules.firstRefresh(refreshToken));
		long now = this.clock.millis();
		// 거절해도 연결 끊기는 커밋돼야 해서, 트랜잭션 안에서 던지지 않고 이유를 들고 나온다
		Refreshed result = this.transaction.execute(status -> {
			Optional<HeldAgentLoginDto> found = this.logins.lockByRefresh(hash);
			if (found.isEmpty()) {
				// 유예 시간 안의 것은 같은 요청을 두 번 보낸 것으로 보고 끊지 않는다
				Optional<Long> reused = this.logins.liveByFirstRefresh(firstHash).filter(id -> !rotatedJustNow(id, hash, now));
				reused.ifPresent(id -> this.logins.revoke(id, "server", "reuse", now));
				return new Refreshed(null, reused.orElse(null),
						"갱신 토큰을 모르거나 이미 바꿨어요. 다시 로그인해 주세요.");
			}
			HeldAgentLoginDto held = found.get();
			if (held.revoked() || held.refreshExpiresAt() <= now || held.endsAt() <= now) {
				return new Refreshed(null, null, "이 연결은 끝났거나 끊겼어요. 다시 로그인해 주세요.");
			}
			if (!held.clientId().equals(clientId)) {
				this.logins.revoke(held.id(), "server", "reuse", now);
				return new Refreshed(null, held.id(), "갱신 토큰을 받은 프로그램이 아니에요. 다시 로그인해 주세요.");
			}
			if (resource == null || !resource.equals(OAuthRules.resource(issuer, held.project()))) {
				return new Refreshed(null, null, "resource가 이 연결의 프로젝트와 달라요. 같은 MCP 주소로 보내 주세요.");
			}
			if (this.people.seat(held.project(), held.userId()).filter(SeatDto::active).isEmpty()) {
				return new Refreshed(null, null, "이 프로젝트의 자리가 없어졌어요. 프로젝트 주인에게 확인해 주세요.");
			}
			String access = OAuthRules.ACCESS_PREFIX + Tokens.random();
			String refresh = OAuthRules.nextRefresh(refreshToken);
			long accessExpiresAt = Math.min(now + OAuthRules.ACCESS_LIFE, held.endsAt());
			long refreshExpiresAt = Math.min(now + OAuthRules.REFRESH_IDLE, held.endsAt());
			// 커밋을 기다리던 같은 요청이 바로 볼 수 있게 바꾸기 전에 적는다
			rememberRotated(held.id(), hash, now);
			this.logins.rotate(held.id(), firstHash, Tokens.hash(access), accessExpiresAt, Tokens.hash(refresh),
					refreshExpiresAt, now);
			return new Refreshed(new IssuedTokensDto(access, refresh, (accessExpiresAt - now) / 1000, held.scope()), null, null);
		});
		if (result.reusedLoginId() != null) {
			log.warn("바꾼 갱신 토큰이 다시 오거나 다른 프로그램이 보내서 연결을 끊음: 연결={}", result.reusedLoginId());
		}
		if (result.issued() == null) {
			throw OAuthError.invalidGrant(result.refusal());
		}
		this.clients.touch(clientId, now);
		return result.issued();
	}

	private void rememberRotated(long id, String refreshHash, long now) {
		synchronized (this.justRotated) {
			this.justRotated.values().removeIf(old -> now - old.at() >= this.rotationGrace);
			this.justRotated.put(id, new JustRotated(refreshHash, now));
		}
	}

	private boolean rotatedJustNow(long id, String refreshHash, long now) {
		synchronized (this.justRotated) {
			JustRotated last = this.justRotated.get(id);
			return last != null && last.refreshHash().equals(refreshHash) && now - last.at() < this.rotationGrace;
		}
	}

	/** 프로그램이 로그아웃할 때 그 토큰의 연결을 끊는다. 모르는 토큰이거나 다른 프로그램의 것이면 조용히 넘어간다. */
	public void revokeByToken(String token, String clientId) {
		if (token == null || clientId == null
				|| !(token.startsWith(OAuthRules.ACCESS_PREFIX) || token.startsWith(OAuthRules.REFRESH_PREFIX))) {
			return;
		}
		this.logins.liveByAnyToken(Tokens.hash(token))
			.filter(held -> held.clientId().equals(clientId))
			.ifPresent(held -> {
				this.logins.revoke(held.id(), "client", "logout", this.clock.millis());
				log.info("프로그램이 로그아웃해 연결을 끊음: 연결={}", held.id());
			});
	}

}

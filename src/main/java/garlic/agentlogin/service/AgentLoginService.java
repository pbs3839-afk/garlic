package garlic.agentlogin.service;

import java.time.Clock;
import java.time.Duration;
import java.util.Optional;

import garlic.agentlogin.dto.HeldAgentLoginDto;
import garlic.agentlogin.dto.IssuedCodeDto;
import garlic.agentlogin.dto.IssuedTokensDto;
import garlic.agentlogin.dto.RotatedAgentLoginDto;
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

	public IssuedTokensDto exchange(String code, String clientId, String redirectUri, String verifier, String resource,
			String issuer) {
		String codeHash = Tokens.hash(code);
		TakenCodeDto taken = this.codes.take(codeHash);
		if (taken.reusedLoginId().isPresent()) {
			long id = taken.reusedLoginId().get();
			this.logins.revoke(id, "server", "code_reuse", this.clock.millis());
			log.warn("쓴 인증 코드가 다시 와서 그 코드로 만든 연결을 끊음: 연결={}", id);
		}
		IssuedCodeDto found = taken.code()
			.orElseThrow(() -> OAuthError.invalidGrant("코드를 모르거나, 1분이 지났거나, 이미 썼어요. 처음부터 다시 로그인해 주세요."));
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
		String access = OAuthRules.ACCESS_PREFIX + Tokens.random();
		String refresh = OAuthRules.REFRESH_PREFIX + Tokens.random();
		long now = this.clock.millis();
		long endsAt = now + OAuthRules.LOGIN_LIFE;
		long accessExpiresAt = Math.min(now + OAuthRules.ACCESS_LIFE, endsAt);
		long refreshExpiresAt = Math.min(now + OAuthRules.REFRESH_IDLE, endsAt);
		Long id = this.transaction.execute(status -> {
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
		this.codes.attach(codeHash, id);
		this.clients.touch(clientId, now);
		log.info("에이전트 로그인: 연결={} 프로젝트={} 사람={} 범위={}", id, found.project(), found.userId(), found.scope());
		return new IssuedTokensDto(access, refresh, (accessExpiresAt - now) / 1000, found.scope());
	}

	private record Refreshed(IssuedTokensDto issued, Long reusedLoginId, String refusal) {
	}

	public IssuedTokensDto refresh(String refreshToken, String clientId, String resource, String issuer) {
		String hash = Tokens.hash(refreshToken);
		long now = this.clock.millis();
		Refreshed result = this.transaction.execute(status -> {
			Optional<HeldAgentLoginDto> found = this.logins.lockByRefresh(hash);
			if (found.isEmpty()) {
				Optional<RotatedAgentLoginDto> reused = this.logins.liveByPreviousRefresh(hash)
					.filter(r -> now - r.rotatedAt() >= this.rotationGrace);
				reused.ifPresent(r -> this.logins.revoke(r.id(), "server", "reuse", now));
				return new Refreshed(null, reused.map(RotatedAgentLoginDto::id).orElse(null),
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
			String refresh = OAuthRules.REFRESH_PREFIX + Tokens.random();
			long accessExpiresAt = Math.min(now + OAuthRules.ACCESS_LIFE, held.endsAt());
			long refreshExpiresAt = Math.min(now + OAuthRules.REFRESH_IDLE, held.endsAt());
			this.logins.rotate(held.id(), Tokens.hash(access), accessExpiresAt, Tokens.hash(refresh), refreshExpiresAt,
					now);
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

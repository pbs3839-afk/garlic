package garlic.agentlogin.controller;

import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

import jakarta.servlet.http.HttpServletRequest;

import garlic.agentlogin.dto.AgentClientDto;
import garlic.agentlogin.dto.IssuedTokensDto;
import garlic.agentlogin.service.AgentClientService;
import garlic.agentlogin.service.AgentLoginService;
import garlic.agentlogin.service.OAuthError;
import garlic.agentlogin.service.OAuthRules;
import garlic.auth.SharedSources;
import garlic.auth.TokenAttempts;
import garlic.login.config.LoginSettings;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class TokenController {

	private static final Logger log = LoggerFactory.getLogger(TokenController.class);

	private static final int VALUE_MAX = 2000;

	private final AgentLoginService service;

	private final AgentClientService clients;

	private final LoginSettings settings;

	private final TokenAttempts attempts;

	private final SharedSources shared;

	private final Clock clock;

	public TokenController(AgentLoginService service, AgentClientService clients, LoginSettings settings,
			TokenAttempts attempts, SharedSources shared, Clock clock) {
		this.service = service;
		this.clients = clients;
		this.settings = settings;
		this.attempts = attempts;
		this.shared = shared;
		this.clock = clock;
	}

	// 인가 코드나 갱신 토큰을 받아 에이전트 접속 토큰을 발급한다.
	@PostMapping("/oauth/token")
	public ResponseEntity<Map<String, Object>> token(HttpServletRequest request) {
		form(request);
		String grant = single(request, "grant_type");
		String clientId = single(request, "client_id");
		String resource = single(request, "resource");
		Optional<AgentClientDto> client = this.clients.known(clientId, this.clock.millis());
		String counter = counter(request, client);
		blocked(counter);
		if (request.getParameter("client_secret") != null) {
			throw OAuthError.invalidClient("이 서버는 비밀 값이 없는 프로그램만 받아요. client_secret을 보내지 말아 주세요.");
		}
		if (client.isEmpty()) {
			throw counted(counter, OAuthError.invalidClient("모르는 프로그램이에요. 에이전트에서 Garlic 연결을 지우고 다시 붙여 주세요."));
		}
		String knownId = client.get().clientId();
		if (resource == null) {
			log.warn("토큰 요청 거절: resource 없음 grant={} 프로그램={}", "refresh_token".equals(grant) ? "refresh_token"
					: "authorization_code".equals(grant) ? "authorization_code" : "다른 값", knownId);
			throw OAuthError.invalidRequest("resource가 없어요. 붙일 프로젝트의 MCP 주소(" + this.settings.origin(request)
					+ "/p/프로젝트 키/mcp)를 같이 보내 주세요.");
		}
		String issuer = this.settings.origin(request);
		IssuedTokensDto issued;
		try {
			if ("authorization_code".equals(grant)) {
				String code = required(request, "code");
				issued = this.service.exchange(code, knownId, required(request, "redirect_uri"),
						required(request, "code_verifier"), resource, issuer);
			}
			else if ("refresh_token".equals(grant)) {
				String refresh = required(request, "refresh_token");
				if (!refresh.startsWith(OAuthRules.REFRESH_PREFIX)) {
					throw OAuthError.invalidGrant("갱신 토큰의 모양이 아니에요. 다시 로그인해 주세요.");
				}
				issued = this.service.refresh(refresh, knownId, resource, issuer);
			}
			else {
				throw new OAuthError(HttpStatus.BAD_REQUEST, "unsupported_grant_type",
						"grant_type은 authorization_code나 refresh_token만 받아요.");
			}
		}
		catch (OAuthError e) {
			if ("invalid_grant".equals(e.error()) && !("refresh_token".equals(grant) && sharedSource(request))) {
				throw counted(counter, e);
			}
			throw e;
		}
		Map<String, Object> body = new LinkedHashMap<>();
		body.put("access_token", issued.accessToken());
		body.put("token_type", "Bearer");
		body.put("expires_in", issued.expiresInSeconds());
		body.put("refresh_token", issued.refreshToken());
		body.put("scope", issued.scope());
		return ResponseEntity.ok().cacheControl(CacheControl.noStore()).header("Pragma", "no-cache").body(body);
	}

	// 에이전트 접속 토큰이나 갱신 토큰을 폐기한다.
	@PostMapping("/oauth/revoke")
	public ResponseEntity<Map<String, Object>> revoke(HttpServletRequest request) {
		form(request);
		String clientId = single(request, "client_id");
		blocked(counter(request, this.clients.known(clientId, this.clock.millis())));
		String token = single(request, "token");
		this.service.revokeByToken(token, (clientId == null) ? null : AgentClientService.storedId(clientId));
		return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(Map.of());
	}

	@ExceptionHandler(OAuthError.class)
	ResponseEntity<Map<String, Object>> refused(OAuthError error) {
		ResponseEntity<Map<String, Object>> response = error.response();
		if (error instanceof Blocked blocked) {
			return ResponseEntity.status(response.getStatusCode())
				.headers(response.getHeaders())
				.header(HttpHeaders.RETRY_AFTER, Long.toString(blocked.seconds))
				.body(response.getBody());
		}
		return response;
	}

	private static final class Blocked extends OAuthError {

		final long seconds;

		Blocked(long seconds) {
			super(HttpStatus.TOO_MANY_REQUESTS, "too_many_requests",
					"이 주소에서 틀린 값이 여러 번 와서 잠시 막았어요. " + ((seconds + 59) / 60) + "분 뒤에 다시 해 주세요.");
			this.seconds = seconds;
		}

	}

	private void form(HttpServletRequest request) {
		String type = request.getContentType();
		if (type == null || !type.toLowerCase(java.util.Locale.ROOT).startsWith(MediaType.APPLICATION_FORM_URLENCODED_VALUE)) {
			throw OAuthError.invalidRequest("값은 application/x-www-form-urlencoded 폼으로 보내 주세요.");
		}
		if (request.getQueryString() != null) {
			throw OAuthError.invalidRequest("값을 주소에 붙이지 말고 폼 본문으로만 보내 주세요.");
		}
	}

	private boolean sharedSource(HttpServletRequest request) {
		return this.shared.shared(request.getRemoteAddr());
	}

	private String counter(HttpServletRequest request, Optional<AgentClientDto> client) {
		if (!sharedSource(request)) {
			return request.getRemoteAddr();
		}
		return client.map(c -> "client:" + c.clientId()).orElse("client:unknown");
	}

	private void blocked(String counter) {
		long wait = this.attempts.blockedSeconds(counter);
		if (wait > 0) {
			throw new Blocked(wait);
		}
	}

	private OAuthError counted(String counter, OAuthError error) {
		log.warn("토큰 주소에서 거절: 이유={} 세는 곳={}", error.error(), counter);
		if (this.attempts.failed(counter)) {
			log.warn("토큰 주소에서 여러 번 틀린 곳을 막기 시작: 세는 곳={}", counter);
		}
		return error;
	}

	private static String single(HttpServletRequest request, String name) {
		String[] values = request.getParameterValues(name);
		if (values == null) {
			return null;
		}
		if (values.length > 1) {
			throw OAuthError.invalidRequest(name + "가 두 번 들어 있어요. 한 번만 보내 주세요.");
		}
		if (values[0].length() > VALUE_MAX) {
			throw OAuthError.invalidRequest(name + "가 너무 길어요.");
		}
		return values[0].isEmpty() ? null : values[0];
	}

	private static String required(HttpServletRequest request, String name) {
		String value = single(request, name);
		if (value == null) {
			throw OAuthError.invalidRequest(name + "가 없어요. 같이 보내 주세요.");
		}
		return value;
	}

}

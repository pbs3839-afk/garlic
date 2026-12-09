package garlic.agentlogin.controller;

import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

import jakarta.servlet.http.HttpServletRequest;

import garlic.agentlogin.dto.AgentClientDto;
import garlic.agentlogin.dto.PendingRequestDto;
import garlic.agentlogin.service.AgentClientService;
import garlic.agentlogin.service.CimdClients;
import garlic.agentlogin.service.OAuthRules;
import garlic.agentlogin.service.PendingRequests;
import garlic.auth.SourceKey;
import garlic.auth.TokenAttempts;
import garlic.auth.Tokens;
import garlic.login.config.LoginSettings;
import garlic.login.service.LoginPages;
import garlic.login.service.SessionService;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class AuthorizeController {

	private static final Logger log = LoggerFactory.getLogger(AuthorizeController.class);

	public static final String CONSENT_PAGE = "/connect-agent";

	public static final String BROWSER_COOKIE = "__Host-garlic_agent_login";

	private static final int STATE_MAX = 500;

	private final AgentClientService clients;

	private final CimdClients cimd;

	private final PendingRequests pending;

	private final LoginSettings settings;

	private final TokenAttempts attempts;

	private final Clock clock;

	public AuthorizeController(AgentClientService clients, CimdClients cimd, PendingRequests pending,
			LoginSettings settings, TokenAttempts attempts, Clock clock) {
		this.clients = clients;
		this.cimd = cimd;
		this.pending = pending;
		this.settings = settings;
		this.attempts = attempts;
		this.clock = clock;
	}

	// 에이전트 OAuth 로그인을 시작하고 사람이 승인할 화면으로 보낸다.
	@GetMapping("/oauth/authorize")
	public ResponseEntity<String> authorize(HttpServletRequest request) {
		String source = SourceKey.of(request.getRemoteAddr());
		long wait = this.attempts.blockedSeconds(request.getRemoteAddr());
		if (wait > 0) {
			return page(HttpStatus.TOO_MANY_REQUESTS, "잠시 막았어요",
					"이 주소에서 틀린 값이 여러 번 와서 잠시 막았어요. " + ((wait + 59) / 60) + "분 뒤에 다시 해 주세요.");
		}
		for (String name : new String[] { "client_id", "redirect_uri", "response_type", "code_challenge",
				"code_challenge_method", "state", "scope", "resource" }) {
			String[] values = request.getParameterValues(name);
			if (values != null && values.length > 1) {
				return page(HttpStatus.BAD_REQUEST, "로그인 요청이 틀렸어요", name + "가 두 번 들어 있어요. 에이전트에서 다시 로그인해 주세요.");
			}
		}
		String clientId = request.getParameter("client_id");
		String redirectUri = request.getParameter("redirect_uri");
		long now = this.clock.millis();
		Optional<AgentClientDto> client;
		if (CimdClients.isUrl(clientId)) {
			CimdClients.Resolved resolved = this.cimd.resolve(clientId, source, now);
			if (resolved.client() == null) {
				return page(HttpStatus.BAD_REQUEST, "프로그램 정보를 읽지 못했어요", resolved.problem());
			}
			client = Optional.of(resolved.client());
		}
		else {
			client = (clientId == null || clientId.length() > 64) ? Optional.empty() : this.clients.known(clientId, now);
		}
		if (client.isEmpty()) {
			log.warn("에이전트 로그인 거절: 모르는 프로그램 보낸 곳={}", source);
			return page(HttpStatus.BAD_REQUEST, "모르는 프로그램이에요",
					"이 서버에 등록되지 않았거나 오래 쓰지 않은 프로그램이에요. 에이전트에서 Garlic 연결을 지우고 다시 붙여 주세요.");
		}
		if (redirectUri == null
				|| client.get().redirectUris().stream().noneMatch(r -> OAuthRules.redirectMatches(r, redirectUri))) {
			log.warn("에이전트 로그인 거절: 등록하지 않은 돌아갈 주소 보낸 곳={}", source);
			return page(HttpStatus.BAD_REQUEST, "돌아갈 주소가 틀렸어요",
					"이 프로그램이 등록한 돌아갈 주소가 아니에요. 다른 곳으로 보내지 않고 여기서 멈췄어요. 에이전트에서 다시 로그인해 주세요.");
		}

		String state = request.getParameter("state");
		if (state != null && state.length() > STATE_MAX) {
			return back(request, redirectUri, null, "invalid_request", "state가 너무 길어요.");
		}
		if (!"code".equals(request.getParameter("response_type"))) {
			return back(request, redirectUri, state, "unsupported_response_type", "response_type은 code만 받아요.");
		}
		String challenge = request.getParameter("code_challenge");
		if (!"S256".equals(request.getParameter("code_challenge_method")) || !OAuthRules.challenge(challenge)) {
			return back(request, redirectUri, state, "invalid_request", "PKCE가 필요해요. code_challenge_method는 S256만 받아요.");
		}
		Optional<String> scope = OAuthRules.scope(request.getParameter("scope"));
		if (scope.isEmpty()) {
			return back(request, redirectUri, state, "invalid_scope", "범위는 mcp나 claims만 받아요.");
		}
		String issuer = this.settings.origin(request);
		Optional<String> project = OAuthRules.projectOf(issuer, request.getParameter("resource"));
		if (project.isEmpty()) {
			log.warn("에이전트 로그인 거절: resource {} 프로그램={} 돌아갈 곳={}",
					request.getParameter("resource") == null ? "없음" : "다름", client.get().clientId(),
					OAuthRules.redirectHost(redirectUri));
			return back(request, redirectUri, state, "invalid_target",
					"resource는 이 서버의 MCP 주소(" + issuer + "/p/프로젝트 키/mcp)여야 해요.");
		}

		String id = Tokens.random();
		String browser = SessionService.cookie(request, BROWSER_COOKIE).filter(v -> v.length() == 43).orElseGet(Tokens::random);
		PendingRequestDto pendingRequest = new PendingRequestDto(source, Tokens.hash(browser), client.get().clientId(),
				client.get().name(),
				redirectUri, state, challenge, project.get(), scope.get(), now, now + PendingRequests.life());
		if (!this.pending.put(id, pendingRequest)) {
			log.warn("동의를 기다리는 요청이 너무 많아 받지 않음: 보낸 곳={}", source);
			return page(HttpStatus.SERVICE_UNAVAILABLE, "잠시 뒤에 다시 해 주세요", "지금 로그인이 몰려 있어요. 몇 분 뒤에 에이전트에서 다시 로그인해 주세요.");
		}
		this.clients.touch(client.get().clientId(), now);
		log.info("에이전트 로그인 요청: resource 있음 프로그램={} 돌아갈 곳={}", client.get().clientId(),
				OAuthRules.redirectHost(redirectUri));
		return ResponseEntity.status(HttpStatus.FOUND)
			.header(HttpHeaders.LOCATION, CONSENT_PAGE + "?request=" + id)
			.header(HttpHeaders.CACHE_CONTROL, "no-store")
			.header(HttpHeaders.SET_COOKIE, SessionService.setCookie(BROWSER_COOKIE, browser, PendingRequests.life() / 1000))
			.build();
	}

	private ResponseEntity<String> back(HttpServletRequest request, String redirectUri, String state, String error,
			String description) {
		Map<String, String> params = new LinkedHashMap<>();
		params.put("error", error);
		params.put("error_description", description);
		params.put("state", state);
		params.put("iss", this.settings.origin(request));
		return ResponseEntity.status(HttpStatus.FOUND)
			.header(HttpHeaders.LOCATION, OAuthRules.withParams(redirectUri, params))
			.header(HttpHeaders.CACHE_CONTROL, "no-store")
			.build();
	}

	private static ResponseEntity<String> page(HttpStatus status, String title, String message) {
		return LoginPages.message(status, title, message);
	}

}

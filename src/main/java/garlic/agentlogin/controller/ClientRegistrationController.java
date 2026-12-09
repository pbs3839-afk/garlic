package garlic.agentlogin.controller;

import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import jakarta.servlet.http.HttpServletRequest;

import garlic.agentlogin.service.AgentClientService;
import garlic.agentlogin.service.OAuthError;
import garlic.auth.SharedSources;
import garlic.auth.SourceKey;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class ClientRegistrationController {

	private static final Logger log = LoggerFactory.getLogger(ClientRegistrationController.class);

	private final AgentClientService clients;

	private final SharedSources shared;

	private final Clock clock;

	public ClientRegistrationController(AgentClientService clients, SharedSources shared, Clock clock) {
		this.clients = clients;
		this.shared = shared;
		this.clock = clock;
	}

	// 에이전트 클라이언트를 OAuth 클라이언트로 등록한다(동적 등록).
	@PostMapping("/oauth/register")
	public ResponseEntity<Map<String, Object>> register(HttpServletRequest request,
			@RequestBody Map<String, Object> body) {
		long now = this.clock.millis();
		// 등록 수를 셀 때 IPv6은 /48로 묶는다. 한 곳이 흔히 /48을 받아서, /64로 묶으면 그 안의 /64를 바꿔 가며 한도를 피할 수 있다.
		String source = this.shared.rangeOf(request.getRemoteAddr())
			.map(AgentClientService::sharedSource)
			.orElseGet(() -> SourceKey.of(request.getRemoteAddr(), AgentClientService.SOURCE_PREFIX_BITS));
		List<String> redirects = AgentClientService.redirects(body.get("redirect_uris"));
		String name = AgentClientService.name(body.get("client_name"));
		AgentClientService.checkTypes(body);

		if (this.clients.overSourceLimit(source, now)) {
			log.warn("등록을 너무 많이 해서 받지 않음: 보낸 곳={}", source);
			return new OAuthError(HttpStatus.TOO_MANY_REQUESTS, "too_many_requests",
					"이 곳에서 한 시간 안에 등록을 너무 많이 했어요. 한 시간 뒤에 다시 해 주세요.").response();
		}
		if (this.clients.full(now)) {
			log.warn("등록이 전체 한도에 닿아 받지 않음");
			return new OAuthError(HttpStatus.SERVICE_UNAVAILABLE, "temporarily_unavailable",
					"이 서버의 등록 수가 한도에 닿았어요. 서버를 맡은 사람에게 알려 주세요.").response();
		}
		String clientId = this.clients.register(name, redirects, source, now);
		log.info("프로그램 등록: 보낸 곳={} 돌아갈 주소 수={}", source, redirects.size());

		Map<String, Object> out = new LinkedHashMap<>();
		out.put("client_id", clientId);
		out.put("client_id_issued_at", now / 1000);
		out.put("client_name", name);
		out.put("redirect_uris", redirects);
		out.put("grant_types", List.of("authorization_code", "refresh_token"));
		out.put("response_types", List.of("code"));
		out.put("token_endpoint_auth_method", "none");
		return ResponseEntity.status(HttpStatus.CREATED).cacheControl(CacheControl.noStore()).body(out);
	}

	@ExceptionHandler(OAuthError.class)
	ResponseEntity<Map<String, Object>> refused(OAuthError error) {
		return error.response();
	}

	@ExceptionHandler(org.springframework.web.HttpMediaTypeNotSupportedException.class)
	ResponseEntity<Map<String, Object>> notJson(Exception e) {
		return OAuthError.invalidClientMetadata("등록 요청은 JSON으로 보내 주세요. Content-Type을 application/json으로 보내 주세요.").response();
	}

	@ExceptionHandler(HttpMessageNotReadableException.class)
	ResponseEntity<Map<String, Object>> unreadable(HttpMessageNotReadableException e) {
		return OAuthError.invalidClientMetadata("등록 요청을 JSON으로 읽지 못했어요. Content-Type을 application/json으로 보내 주세요.").response();
	}

}

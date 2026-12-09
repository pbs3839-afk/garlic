package garlic.login.controller;

import java.util.Map;
import java.util.Optional;

import jakarta.servlet.http.HttpServletRequest;

import garlic.auth.SourceKey;
import garlic.auth.TokenAttempts;
import garlic.auth.Tokens;
import garlic.common.ApiError;
import garlic.login.config.LoginSettings;
import garlic.login.dto.IdentityDto;
import garlic.login.dto.LoginRefusalDto;
import garlic.login.dto.PendingLoginDto;
import garlic.login.dto.SignedIn;
import garlic.login.service.AccountService;
import garlic.login.service.IdTokens;
import garlic.login.service.LoginPages;
import garlic.login.service.LoginProvider;
import garlic.login.service.LoginRefusals;
import garlic.login.service.PendingLogins;
import garlic.login.service.Pkce;
import garlic.login.service.SessionService;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestAttribute;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class LoginController {

	private static final Logger log = LoggerFactory.getLogger(LoginController.class);

	private final LoginSettings settings;

	private final PendingLogins pending;

	private final SessionService sessions;

	private final AccountService accounts;

	private final TokenAttempts attempts;

	private final LoginRefusals refusals;

	public LoginController(LoginSettings settings, PendingLogins pending, SessionService sessions, AccountService accounts,
			TokenAttempts attempts, LoginRefusals refusals) {
		this.settings = settings;
		this.pending = pending;
		this.sessions = sessions;
		this.accounts = accounts;
		this.attempts = attempts;
		this.refusals = refusals;
	}

	// 구글 로그인을 시작하고 구글 로그인 화면으로 보낸다.
	@GetMapping("/auth/google")
	public ResponseEntity<String> start(HttpServletRequest request, @RequestParam(required = false) String next) {
		ResponseEntity<String> blocked = blocked(request);
		if (blocked != null) {
			return blocked;
		}
		Optional<LoginProvider> provider = this.settings.provider();
		if (provider.isEmpty()) {
			return LoginPages.message(HttpStatus.SERVICE_UNAVAILABLE, "로그인을 쓸 수 없어요",
					"이 서버에는 구글 로그인이 설정되지 않았어요. 서버를 맡은 사람에게 알려 주세요.");
		}
		String state = Tokens.random();
		String nonce = Tokens.random();
		String verifier = Tokens.random();
		String browser = Tokens.random();
		String redirectUri = this.settings.redirectUri(request);
		if (!this.pending.put(SourceKey.of(request.getRemoteAddr()), state, Tokens.hash(browser), nonce, verifier,
				LoginPages.safeNext(next), redirectUri)) {
			log.warn("시작한 로그인이 너무 많이 쌓여 새 로그인을 받지 않았다: 보낸 곳={}", request.getRemoteAddr());
			return LoginPages.message(HttpStatus.SERVICE_UNAVAILABLE, "잠시 뒤에 다시 해 주세요",
					"지금 로그인이 몰려 있어요. 몇 분 뒤에 다시 로그인해 주세요.");
		}
		return ResponseEntity.status(HttpStatus.FOUND)
			.header(HttpHeaders.SET_COOKIE, SessionService.setCookie(SessionService.LOGIN_COOKIE, browser, PendingLogins.LIFE / 1000))
			.header(HttpHeaders.LOCATION,
					provider.get().authorizeUrl(state, nonce, Pkce.challenge(verifier), redirectUri))
			.build();
	}

	// 구글에서 돌아온 로그인을 마치고 세션 쿠키를 준다.
	@GetMapping("/auth/google/callback")
	public ResponseEntity<String> callback(HttpServletRequest request, @RequestParam(required = false) String code,
			@RequestParam(required = false) String state, @RequestParam(required = false) String error) {
		ResponseEntity<String> blocked = blocked(request);
		if (blocked != null) {
			return blocked;
		}
		Optional<LoginProvider> provider = this.settings.provider();
		if (provider.isEmpty()) {
			return LoginPages.message(HttpStatus.SERVICE_UNAVAILABLE, "로그인을 쓸 수 없어요",
					"이 서버에는 구글 로그인이 설정되지 않았어요. 서버를 맡은 사람에게 알려 주세요.");
		}
		Optional<PendingLoginDto> found = this.pending.take(state);
		if (error != null) {
			return clearLogin(LoginPages.message(HttpStatus.BAD_REQUEST, "로그인하지 않았어요",
					"구글 로그인을 마치지 않았어요. 다시 로그인해 주세요."));
		}
		if (found.isEmpty()) {
			return failed(request, "state를 모르거나 10분이 지났다", "로그인 시간이 지났어요",
					"로그인을 시작한 지 너무 오래됐거나 이미 쓴 주소예요. 처음부터 다시 로그인해 주세요.");
		}
		PendingLoginDto login = found.get();
		String browser = SessionService.cookie(request, SessionService.LOGIN_COOKIE).orElse("");
		if (!IdTokens.constantEquals(Tokens.hash(browser), login.browserHash())) {
			return failed(request, "로그인을 시작한 브라우저가 아니다", "로그인을 시작한 브라우저가 아니에요",
					"로그인은 시작한 브라우저에서 마쳐야 해요. 이 브라우저에서 처음부터 다시 로그인해 주세요.");
		}
		if (code == null || code.isEmpty() || code.length() > 2000) {
			return failed(request, "코드가 없다", "로그인하지 못했어요", "구글이 코드를 주지 않았어요. 다시 로그인해 주세요.");
		}
		IdentityDto identity;
		try {
			String idToken = provider.get().exchange(code, login.codeVerifier(), login.redirectUri());
			identity = provider.get().idTokens().verify(idToken, login.nonce());
		}
		catch (IdTokens.Refused e) {
			return failed(request, e.getMessage(), "로그인하지 못했어요", "구글이 준 로그인 정보를 확인하지 못했어요. 다시 로그인해 주세요.");
		}
		long userId;
		try {
			userId = this.accounts.signIn(identity);
		}
		catch (ApiError e) {
			log.info("로그인을 받지 않음: 이유={} 보낸 곳={}", e.code(), request.getRemoteAddr());
			if (!this.refusals.put(Tokens.hash(browser), e.code(), e.getMessage())) {
				return clearLogin(LoginPages.message(e.status(), "들어올 수 없어요", e.getMessage()));
			}
			return ResponseEntity.status(HttpStatus.FOUND)
				.header(HttpHeaders.SET_COOKIE,
						SessionService.setCookie(SessionService.LOGIN_COOKIE, browser, LoginRefusals.LIFE / 1000))
				.header(HttpHeaders.LOCATION, "/login?refused=1")
				.build();
		}
		String session = this.sessions.create(userId);
		log.info("로그인: 사람={} 제공자={}", userId, provider.get().name());
		return ResponseEntity.status(HttpStatus.FOUND)
			.header(HttpHeaders.SET_COOKIE,
					SessionService.setCookie(SessionService.COOKIE, session, this.settings.sessionLife().toSeconds()))
			.header(HttpHeaders.SET_COOKIE, SessionService.setCookie(SessionService.LOGIN_COOKIE, "", 0))
			.header(HttpHeaders.LOCATION, login.next())
			.build();
	}

	// 로그인이 거절된 이유를 한 번만 화면에 알려 준다.
	@GetMapping("/auth/refusal")
	public ResponseEntity<Map<String, String>> refusal(HttpServletRequest request) {
		Optional<LoginRefusalDto> found = SessionService.cookie(request, SessionService.LOGIN_COOKIE)
			.flatMap(browser -> this.refusals.take(Tokens.hash(browser)));
		if (found.isEmpty()) {
			return ResponseEntity.noContent().build();
		}
		return ResponseEntity.ok()
			.header(HttpHeaders.SET_COOKIE, SessionService.setCookie(SessionService.LOGIN_COOKIE, "", 0))
			.body(Map.of("error", found.get().code(), "message", found.get().message()));
	}

	// 로그아웃하고 세션 쿠키를 지운다.
	@PostMapping("/auth/logout")
	public ResponseEntity<Void> logout(@RequestAttribute(name = SignedIn.KEY, required = false) SignedIn signedIn) {
		if (signedIn != null) {
			this.sessions.end(signedIn);
		}
		return ResponseEntity.noContent()
			.header(HttpHeaders.SET_COOKIE, SessionService.setCookie(SessionService.COOKIE, "", 0))
			.build();
	}

	private ResponseEntity<String> blocked(HttpServletRequest request) {
		long wait = this.attempts.blockedSeconds(request.getRemoteAddr());
		if (wait <= 0) {
			return null;
		}
		ResponseEntity<String> page = LoginPages.message(HttpStatus.TOO_MANY_REQUESTS, "잠시 막았어요",
				"이 주소에서 로그인을 여러 번 틀려서 잠시 막았어요. " + ((wait + 59) / 60) + "분 뒤에 다시 해 주세요.");
		return ResponseEntity.status(page.getStatusCode())
			.headers(page.getHeaders())
			.header(HttpHeaders.RETRY_AFTER, Long.toString(wait))
			.body(page.getBody());
	}

	private ResponseEntity<String> failed(HttpServletRequest request, String reason, String title, String message) {
		log.warn("로그인 실패: 이유={} 보낸 곳={}", reason, request.getRemoteAddr());
		if (this.attempts.failed(request.getRemoteAddr())) {
			log.warn("로그인을 여러 번 틀린 곳을 막기 시작: 보낸 곳={}", request.getRemoteAddr());
		}
		return clearLogin(LoginPages.message(HttpStatus.BAD_REQUEST, title, message));
	}

	private static ResponseEntity<String> clearLogin(ResponseEntity<String> page) {
		return ResponseEntity.status(page.getStatusCode())
			.headers(page.getHeaders())
			.header(HttpHeaders.SET_COOKIE, SessionService.setCookie(SessionService.LOGIN_COOKIE, "", 0))
			.body(page.getBody());
	}

}

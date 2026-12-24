package garlic.login.service;

import java.time.Clock;
import java.util.Base64;
import java.util.Optional;

import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;

import garlic.auth.Tokens;
import garlic.login.config.LoginSettings;
import garlic.login.dto.LoginSessionDto;
import garlic.login.dto.SessionLookupDto;
import garlic.login.dto.SignedIn;
import garlic.login.repository.LoginSessionRepository;

import org.springframework.stereotype.Service;

/** 웹 로그인 세션. 쿠키에는 임의의 값을, DB에는 그 해시만 둔다. */
@Service
public class SessionService {

	public static final String COOKIE = "__Host-garlic_session";

	public static final String LOGIN_COOKIE = "__Host-garlic_login";

	public static final String INVITE_COOKIE = "__Host-garlic_invite";

	public static final String CSRF_HEADER = "X-Garlic-Csrf";

	private static final int VALUE_MAX = 100;

	private final LoginSessionRepository sessions;

	private final LoginSettings settings;

	private final Clock clock;

	public SessionService(LoginSessionRepository sessions, LoginSettings settings, Clock clock) {
		this.sessions = sessions;
		this.settings = settings;
		this.clock = clock;
	}

	/** 세션을 만들고 쿠키에 넣을 값을 준다. */
	public String create(long userId) {
		String value = Tokens.random();
		long now = this.clock.millis();
		this.sessions.insert(userId, Tokens.hash(value), now, now + this.settings.sessionLife().toMillis());
		return value;
	}

	/** 요청의 쿠키로 세션을 찾는다. 쿠키가 없음, 모르는 값, 끝난 세션, 살아 있음을 나눠 알려 준다. */
	public SessionLookupDto find(HttpServletRequest request) {
		String value = cookie(request, COOKIE).orElse(null);
		if (value == null) {
			return new SessionLookupDto(SessionLookupDto.State.MISSING, null);
		}
		if (value.length() > VALUE_MAX) {
			return new SessionLookupDto(SessionLookupDto.State.UNKNOWN, null);
		}
		String hash = Tokens.hash(value);
		Optional<LoginSessionDto> found = this.sessions.find(hash, this.clock.millis());
		if (found.isEmpty()) {
			return new SessionLookupDto(SessionLookupDto.State.UNKNOWN, null);
		}
		if (!found.get().live()) {
			return new SessionLookupDto(SessionLookupDto.State.ENDED, null);
		}
		LoginSessionDto row = found.get();
		return new SessionLookupDto(SessionLookupDto.State.LIVE,
				new SignedIn(row.userId(), row.email(), row.name(), hash, csrf(value)));
	}

	/** 로그아웃한다. */
	public void end(SignedIn signedIn) {
		this.sessions.end(signedIn.sessionHash(), this.clock.millis());
	}

	/** 세션 값으로 만드는 CSRF 값. 따로 저장하지 않아도 다시 계산할 수 있다. */
	static String csrf(String sessionValue) {
		return Base64.getUrlEncoder()
			.withoutPadding()
			.encodeToString(Tokens.sha256("garlic-csrf:" + sessionValue));
	}

	/** 바꾸는 요청이 우리 화면에서 왔는지 본다. Origin과 CSRF 머리글이 모두 맞아야 한다. */
	public boolean sameSite(HttpServletRequest request, SignedIn signedIn) {
		String origin = request.getHeader("Origin");
		if (origin == null || !origin.equals(this.settings.origin(request))) {
			return false;
		}
		String header = request.getHeader(CSRF_HEADER);
		return header != null && IdTokens.constantEquals(header, signedIn.csrf());
	}

	/** 데이터를 바꿀 수 있는 요청인지. GET, HEAD, OPTIONS만 아니라고 본다. */
	public static boolean changes(HttpServletRequest request) {
		String method = request.getMethod();
		return !("GET".equals(method) || "HEAD".equals(method) || "OPTIONS".equals(method));
	}

	/** 이름으로 쿠키 값을 찾는다. 비었으면 없는 것으로 본다. */
	public static Optional<String> cookie(HttpServletRequest request, String name) {
		Cookie[] cookies = request.getCookies();
		if (cookies == null) {
			return Optional.empty();
		}
		for (Cookie cookie : cookies) {
			if (name.equals(cookie.getName()) && cookie.getValue() != null && !cookie.getValue().isEmpty()) {
				return Optional.of(cookie.getValue());
			}
		}
		return Optional.empty();
	}

	/** Set-Cookie 머리글 값. 화면 스크립트가 못 읽고 HTTPS로만 가게 한다. */
	public static String setCookie(String name, String value, long maxAgeSeconds) {
		return name + "=" + value + "; Path=/; Max-Age=" + maxAgeSeconds + "; Secure; HttpOnly; SameSite=Lax";
	}

}

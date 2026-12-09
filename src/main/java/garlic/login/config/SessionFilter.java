package garlic.login.config;

import java.io.IOException;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import garlic.auth.TokenAttempts;
import garlic.auth.TokenFilter;
import garlic.login.dto.SessionLookupDto;
import garlic.login.dto.SignedIn;
import garlic.login.service.SessionService;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

@Component
public class SessionFilter extends OncePerRequestFilter {

	private static final Logger log = LoggerFactory.getLogger(SessionFilter.class);

	private static final String LOGOUT = "/auth/logout";

	private static final String ME = "/api/me";

	private final SessionService sessions;

	private final TokenAttempts attempts;

	public SessionFilter(SessionService sessions, TokenAttempts attempts) {
		this.sessions = sessions;
		this.attempts = attempts;
	}

	@Override
	protected boolean shouldNotFilter(HttpServletRequest request) {
		String path = path(request);
		return !(path.startsWith("/api/") || path.equals(LOGOUT));
	}

	@Override
	protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
			throws ServletException, IOException {
		String source = request.getRemoteAddr();
		long wait = this.attempts.blockedSeconds(source);
		// 막힌 곳이라도 세션 쿠키가 있으면 세션을 찾아 본다. 쿠키가 없으면 찾지 않고 바로 막는다.
		if (wait > 0 && SessionService.cookie(request, SessionService.COOKIE).isEmpty()) {
			blocked(response, wait);
			return;
		}
		SessionLookupDto lookup = this.sessions.find(request);
		// 살아 있는 세션은 이미 로그인을 마친 사람이다. 같은 곳의 다른 누가 틀린 값을 보내 막혔어도 그대로 받는다.
		if (wait > 0 && lookup.state() != SessionLookupDto.State.LIVE) {
			blocked(response, wait);
			return;
		}
		if (lookup.state() == SessionLookupDto.State.LIVE) {
			if (SessionService.changes(request) && !this.sessions.sameSite(request, lookup.signedIn())) {
				log.warn("CSRF 확인에서 거절: {} {} 보낸 곳={}", request.getMethod(), path(request), source);
				TokenFilter.reject(response, 403, "csrf", "이 서버의 화면에서 보낸 요청이 아니에요. 화면을 새로 고친 뒤 다시 해 주세요.");
				return;
			}
			request.setAttribute(SignedIn.KEY, lookup.signedIn());
			chain.doFilter(request, response);
			return;
		}
		if (lookup.state() == SessionLookupDto.State.MISSING && isMe(request)) {
			response.setStatus(HttpServletResponse.SC_NO_CONTENT);
			return;
		}
		if (lookup.state() == SessionLookupDto.State.UNKNOWN) {
			log.warn("모르는 세션 값: {} {} 보낸 곳={}", request.getMethod(), path(request), source);
			if (this.attempts.failed(source)) {
				log.warn("틀린 세션 값을 여러 번 보낸 곳을 막기 시작: 보낸 곳={}", source);
			}
		}
		if (lookup.state() != SessionLookupDto.State.MISSING) {
			response.addHeader(HttpHeaders.SET_COOKIE, SessionService.setCookie(SessionService.COOKIE, "", 0));
		}
		if (path(request).equals(LOGOUT)) {
			chain.doFilter(request, response);
			return;
		}
		TokenFilter.reject(response, 401, "login_required", "로그인이 필요해요. 다시 로그인해 주세요.");
	}

	private static void blocked(HttpServletResponse response, long wait) throws IOException {
		response.setHeader(HttpHeaders.RETRY_AFTER, Long.toString(wait));
		TokenFilter.reject(response, 429, "too_many_attempts", "이 주소에서 틀린 값이 여러 번 와서 잠시 막았어요. " + ((wait + 59) / 60) + "분 뒤에 다시 해 주세요.");
	}

	private static boolean isMe(HttpServletRequest request) {
		return "GET".equals(request.getMethod()) && path(request).equals(ME);
	}

	private static String path(HttpServletRequest request) {
		return request.getRequestURI().substring(request.getContextPath().length());
	}

}

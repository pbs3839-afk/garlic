package garlic.auth;

import java.io.IOException;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * 모든 응답에 브라우저용 보안 헤더를 붙인다. 토큰 확인보다 먼저 돌아서 401과 403에도 붙는다.
 *
 * <ul>
 * <li>Content-Security-Policy: 승인 페이지는 같은 서버의 스크립트와 스타일만 쓴다. 다른 곳의 스크립트가 끼어들어도 돌지 않고,
 * 다른 사이트가 이 페이지를 틀(iframe) 안에 넣지 못한다. 승인 단추를 속여서 누르게 하는 것을 막는다.</li>
 * <li>X-Frame-Options: 같은 일을 옛 브라우저에도 알린다.</li>
 * <li>X-Content-Type-Options: 브라우저가 응답의 종류를 짐작해서 바꾸지 못하게 한다.</li>
 * <li>Referrer-Policy: 이 페이지에서 다른 곳으로 나갈 때 프로젝트 키가 든 주소를 넘기지 않는다.</li>
 * <li>Cache-Control: /p/ 아래의 답은 팀의 정보라서 브라우저나 중간 서버가 저장해 두지 않게 한다. 로그인(/auth/), 계정(/api/),
 * 초대(/invite)도 같다.</li>
 * </ul>
 *
 * <p>HTTPS만 쓰게 하는 헤더(Strict-Transport-Security)는 설정으로 켠다({@code garlic.security.hsts}). 기본은 꺼져 있다.
 * HTTP로 띄운 로컬 서버에서는 켜지 않는다. 브라우저는 이 헤더를 HTTPS로 받았을 때만 따르고, 한 번 받으면 정해 둔 시간 동안
 * 그 주소를 HTTPS로만 연다. 하위 도메인까지 묶는 옵션(includeSubDomains)은 넣지 않았다. 같은 도메인의 다른 서비스가
 * HTTP를 쓰는지 서버는 모른다.
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class SecurityHeadersFilter extends OncePerRequestFilter {

	static final String CONTENT_SECURITY_POLICY = "default-src 'self'; object-src 'none'; base-uri 'none'; "
			+ "form-action 'self'; frame-ancestors 'none'";

	/** 켜져 있으면 Strict-Transport-Security에 넣을 값이다. 꺼져 있으면 null이다. */
	private final String hsts;

	public SecurityHeadersFilter(@Value("${garlic.security.hsts:false}") boolean hsts,
			@Value("${garlic.security.hsts-max-age:31536000}") long maxAgeSeconds) {
		this.hsts = (hsts && maxAgeSeconds > 0) ? "max-age=" + maxAgeSeconds : null;
	}

	@Override
	protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
			throws ServletException, IOException {
		response.setHeader("Content-Security-Policy", CONTENT_SECURITY_POLICY);
		response.setHeader("X-Frame-Options", "DENY");
		response.setHeader("X-Content-Type-Options", "nosniff");
		response.setHeader("Referrer-Policy", "no-referrer");
		// 다른 사이트가 이 화면을 창으로 열어 들여다보거나, 이 서버의 답을 자기 페이지에 끼워 넣지 못하게 한다.
		response.setHeader("Cross-Origin-Opener-Policy", "same-origin");
		response.setHeader("Cross-Origin-Resource-Policy", "same-origin");
		// 화면이 쓰지 않는 브라우저 기능은 꺼 둔다.
		response.setHeader("Permissions-Policy", "camera=(), microphone=(), geolocation=()");
		if (this.hsts != null) {
			response.setHeader("Strict-Transport-Security", this.hsts);
		}
		String path = request.getRequestURI().substring(request.getContextPath().length());
		// 로그인한 사람의 정보, CSRF 값, 초대도 저장해 두지 않게 한다.
		if (path.startsWith("/p/") || path.startsWith("/api/") || path.startsWith("/auth/") || path.startsWith("/invite")) {
			response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
		}
		chain.doFilter(request, response);
	}

}

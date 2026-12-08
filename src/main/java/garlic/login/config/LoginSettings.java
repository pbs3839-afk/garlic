package garlic.login.config;

import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.util.Optional;

import jakarta.servlet.http.HttpServletRequest;

import garlic.login.service.FakeProvider;
import garlic.login.service.GoogleProvider;
import garlic.login.service.LoginProvider;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@Component
public class LoginSettings {

	private static final Logger log = LoggerFactory.getLogger(LoginSettings.class);

	private final String publicUrl;

	private final Optional<LoginProvider> provider;

	private final Duration sessionLife;

	public LoginSettings(Clock clock, @Value("${garlic.public-url:}") String publicUrl,
			@Value("${garlic.login.google.client-id:}") String clientId,
			@Value("${garlic.login.google.client-secret:}") String clientSecret,
			@Value("${garlic.login.fake:false}") boolean fake, @Value("${garlic.security.hsts:false}") boolean hsts,
			@Value("${garlic.login.session-life:7d}") Duration sessionLife) {
		this.publicUrl = publicUrl.isBlank() ? null : publicUrl.trim().replaceAll("/+$", "");
		if (this.publicUrl != null) {
			URI uri = URI.create(this.publicUrl);
			if (uri.getHost() == null || !("https".equals(uri.getScheme()) || (local(this.publicUrl) && "http".equals(uri.getScheme())))
					|| (uri.getPath() != null && !uri.getPath().isEmpty())) {
				throw new IllegalStateException("GARLIC_PUBLIC_URL은 https://이름 모양이어야 한다(뒤에 경로 없이). localhost만 http를 쓸 수 있다.");
			}
		}
		if (fake && (!clientId.isBlank() || hsts || (this.publicUrl != null && !local(this.publicUrl)))) {
			throw new IllegalStateException("가짜 로그인(GARLIC_FAKE_LOGIN)은 시험과 로컬에서만 켠다. 구글 클라이언트 ID, GARLIC_HSTS, localhost가 아닌 GARLIC_PUBLIC_URL이 있는 서버에서는 끈다.");
		}
		if (!clientId.isBlank()) {
			if (clientSecret.isBlank()) {
				throw new IllegalStateException("GARLIC_GOOGLE_CLIENT_ID가 있으면 GARLIC_GOOGLE_CLIENT_SECRET도 넣는다.");
			}
			if (this.publicUrl == null) {
				throw new IllegalStateException("구글 로그인에는 GARLIC_PUBLIC_URL(예: https://이름.duckdns.org)이 있어야 한다. 되돌아올 주소를 만든다.");
			}
			this.provider = Optional.of(new GoogleProvider(clientId.trim(), clientSecret.trim(), clock));
		}
		else if (fake) {
			log.warn("가짜 로그인이 켜져 있다. 누구나 아무 메일로 들어온다. 시험과 로컬에서만 쓴다.");
			this.provider = Optional.of(new FakeProvider(clock));
		}
		else {
			this.provider = Optional.empty();
		}
		if (sessionLife.isNegative() || sessionLife.isZero() || sessionLife.compareTo(Duration.ofDays(30)) > 0) {
			throw new IllegalStateException("GARLIC_SESSION_LIFE는 30일까지다.");
		}
		this.sessionLife = sessionLife;
	}

	private static boolean local(String url) {
		String host = URI.create(url).getHost();
		return "localhost".equals(host) || "127.0.0.1".equals(host);
	}

	public Optional<LoginProvider> provider() {
		return this.provider;
	}

	public Duration sessionLife() {
		return this.sessionLife;
	}

	public String origin(HttpServletRequest request) {
		if (this.publicUrl != null) {
			return this.publicUrl;
		}
		String host = request.getHeader("Host");
		return request.getScheme() + "://" + ((host == null) ? request.getServerName() : host);
	}

	public String redirectUri(HttpServletRequest request) {
		return origin(request) + "/auth/google/callback";
	}

}

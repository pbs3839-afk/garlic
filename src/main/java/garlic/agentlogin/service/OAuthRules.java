package garlic.agentlogin.service;

import java.net.URI;
import java.net.URISyntaxException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

import garlic.auth.Tokens;

/** 에이전트 로그인의 값 규칙: 토큰 앞머리와 수명, 돌아갈 주소, 범위, PKCE. */
public final class OAuthRules {

	public static final String ACCESS_PREFIX = "garlic_t_";

	public static final String REFRESH_PREFIX = "garlic_r_";

	public static final String MCP = "mcp";

	public static final String CLAIMS = "claims";

	public static final long ACCESS_LIFE = 3600_000L;

	public static final long REFRESH_IDLE = 30 * 24 * 3600_000L;

	public static final long LOGIN_LIFE = 90 * 24 * 3600_000L;

	public static final int MAX_LOGINS = 10;

	public static final long CLIENT_IDLE = 30 * 24 * 3600_000L;

	private static final Pattern PROJECT_KEY = Pattern.compile("[a-z0-9][a-z0-9_-]{0,39}");

	private static final Pattern VERIFIER = Pattern.compile("[A-Za-z0-9._~-]{43,128}");

	private static final Pattern CHALLENGE = Pattern.compile("[A-Za-z0-9_-]{43}");

	private static final Pattern REDIRECT_PATH = Pattern.compile("/[^\\s#?\"<>\\\\]{0,170}");

	private static final Set<String> LOOPBACK = Set.of("localhost", "127.0.0.1", "[::1]");

	public static final Map<String, HostedService> HOSTED_REDIRECTS = Map.of(
			"https://claude.ai/api/mcp/auth_callback", HostedService.CLAUDE,
			"https://claude.com/api/mcp/auth_callback", HostedService.CLAUDE,
			"https://www.cursor.com/agents/mcp/oauth/callback", HostedService.CURSOR);

	private OAuthRules() {
	}

	/**
	 * 바꿔 줄 새 갱신 토큰. 연결의 첫 갱신 토큰 뒤에 새 무작위 값을 붙인다. 그래서 언제 준 토큰이든 어느 연결의 것인지 알 수 있고,
	 * 이미 몇 번 바꾼 옛 토큰이 와도 그 연결을 끊는다.
	 */
	public static String nextRefresh(String refreshToken) {
		return firstRefresh(refreshToken) + "." + Tokens.random();
	}

	/** 그 연결의 첫 갱신 토큰. 점이 없는 토큰은 그것이 첫 토큰이다(이 모양을 쓰기 전에 준 토큰도 그렇게 본다). */
	public static String firstRefresh(String refreshToken) {
		int dot = refreshToken.indexOf('.');
		return (dot < 0) ? refreshToken : refreshToken.substring(0, dot);
	}

	/** 프로젝트의 MCP 주소. */
	public static String resource(String issuer, String project) {
		return issuer + "/p/" + project + "/mcp";
	}

	/** 그 MCP 주소의 보호 자원 정보(RFC 9728) 주소. */
	public static String resourceMetadata(String issuer, String project) {
		return issuer + "/.well-known/oauth-protected-resource/p/" + project + "/mcp";
	}

	/** MCP 주소에서 프로젝트 키를 꺼낸다. 이 서버의 주소가 아니면 빈 값이다. */
	public static Optional<String> projectOf(String issuer, String resource) {
		String prefix = issuer + "/p/";
		if (resource == null || !resource.startsWith(prefix) || !resource.endsWith("/mcp")) {
			return Optional.empty();
		}
		String key = resource.substring(prefix.length(), resource.length() - "/mcp".length());
		return PROJECT_KEY.matcher(key).matches() ? Optional.of(key) : Optional.empty();
	}

	public static boolean projectKey(String key) {
		return key != null && PROJECT_KEY.matcher(key).matches();
	}

	/** 돌아갈 주소로 받는지. 정해진 바깥 서비스나 이 컴퓨터(loopback)만 받는다. */
	public static boolean allowedRedirect(String uri) {
		return hostedRedirect(uri) || loopbackRedirect(uri);
	}

	public static boolean hostedRedirect(String uri) {
		return uri != null && HOSTED_REDIRECTS.containsKey(uri);
	}

	/** 이 컴퓨터로 돌아가는 http 주소인지. */
	public static boolean loopbackRedirect(String uri) {
		if (uri == null || uri.length() > 200) {
			return false;
		}
		URI parsed;
		try {
			parsed = new URI(uri);
		}
		catch (URISyntaxException e) {
			return false;
		}
		if (!"http".equals(parsed.getScheme()) || parsed.getRawUserInfo() != null || parsed.getRawFragment() != null
				|| parsed.getHost() == null || !LOOPBACK.contains(parsed.getHost())) {
			return false;
		}
		String authority = parsed.getRawAuthority();
		if (!authority.equals(parsed.getHost())
				&& !authority.matches(Pattern.quote(parsed.getHost()) + ":[0-9]{1,5}")) {
			return false;
		}
		String rest = uri.substring(("http://" + authority).length());
		return REDIRECT_PATH.matcher(rest).matches();
	}

	/** 등록한 주소와 온 주소가 같은지 본다. 이 컴퓨터의 주소는 포트가 달라도 같다고 본다(RFC 8252). */
	public static boolean redirectMatches(String registered, String given) {
		if (registered.equals(given)) {
			return true;
		}
		if (!loopbackRedirect(registered) || !loopbackRedirect(given)) {
			return false;
		}
		URI a = URI.create(registered);
		URI b = URI.create(given);
		return a.getHost().equals(b.getHost()) && stripPort(registered, a).equals(stripPort(given, b));
	}

	private static String stripPort(String uri, URI parsed) {
		return "http://" + parsed.getHost() + uri.substring(("http://" + parsed.getRawAuthority()).length());
	}

	/**
	 * 청한 범위를 우리 범위 하나로 정한다. 비었으면 mcp이고, claims만 청했을 때만 claims다.
	 *
	 * @return 정한 범위. 모르는 범위가 섞였으면 빈 값
	 */
	public static Optional<String> scope(String requested) {
		if (requested == null || requested.isBlank()) {
			return Optional.of(MCP);
		}
		Set<String> asked = new LinkedHashSet<>();
		for (String part : requested.trim().split(" +")) {
			if (!Set.of(MCP, CLAIMS, "offline_access").contains(part)) {
				return Optional.empty();
			}
			asked.add(part);
		}
		if (asked.contains(MCP) || !asked.contains(CLAIMS)) {
			return Optional.of(MCP);
		}
		return Optional.of(CLAIMS);
	}

	/** code_challenge가 S256의 모양인지. */
	public static boolean challenge(String value) {
		return value != null && CHALLENGE.matcher(value).matches();
	}

	/** code_verifier가 로그인을 시작할 때의 code_challenge와 맞는지. */
	public static boolean verifierMatches(String verifier, String challenge) {
		if (verifier == null || !VERIFIER.matcher(verifier).matches()) {
			return false;
		}
		String computed = Base64.getUrlEncoder().withoutPadding().encodeToString(Tokens.sha256(verifier));
		return MessageDigest.isEqual(computed.getBytes(StandardCharsets.US_ASCII),
				challenge.getBytes(StandardCharsets.US_ASCII));
	}

	/** 주소 뒤에 값들을 붙인다. null인 값은 뺀다. */
	public static String withParams(String uri, Map<String, String> params) {
		StringBuilder out = new StringBuilder(uri);
		char sep = uri.contains("?") ? '&' : '?';
		for (Map.Entry<String, String> param : params.entrySet()) {
			if (param.getValue() == null) {
				continue;
			}
			out.append(sep)
				.append(param.getKey())
				.append('=')
				.append(URLEncoder.encode(param.getValue(), StandardCharsets.UTF_8));
			sep = '&';
		}
		return out.toString();
	}

	/** 프로그램 이름에서 보이지 않는 글자를 지운다. 남는 것이 없으면 null이다. */
	public static String cleanName(String name) {
		if (name == null) {
			return null;
		}
		String cleaned = name.replaceAll("[\\p{Cntrl}\\p{Cf}]", " ").replaceAll(" {2,}", " ").trim();
		return cleaned.isEmpty() ? null : cleaned;
	}

	/** 돌아갈 주소의 호스트와 포트. 동의 화면에 보여 준다. */
	public static String redirectHost(String uri) {
		return URI.create(uri).getRawAuthority();
	}

}

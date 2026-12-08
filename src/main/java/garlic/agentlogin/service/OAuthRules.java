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

	public static String resource(String issuer, String project) {
		return issuer + "/p/" + project + "/mcp";
	}

	public static String resourceMetadata(String issuer, String project) {
		return issuer + "/.well-known/oauth-protected-resource/p/" + project + "/mcp";
	}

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

	public static boolean allowedRedirect(String uri) {
		return hostedRedirect(uri) || loopbackRedirect(uri);
	}

	public static boolean hostedRedirect(String uri) {
		return uri != null && HOSTED_REDIRECTS.containsKey(uri);
	}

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

	public static boolean challenge(String value) {
		return value != null && CHALLENGE.matcher(value).matches();
	}

	public static boolean verifierMatches(String verifier, String challenge) {
		if (verifier == null || !VERIFIER.matcher(verifier).matches()) {
			return false;
		}
		String computed = Base64.getUrlEncoder().withoutPadding().encodeToString(Tokens.sha256(verifier));
		return MessageDigest.isEqual(computed.getBytes(StandardCharsets.US_ASCII),
				challenge.getBytes(StandardCharsets.US_ASCII));
	}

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

	public static String sourceKey(String address) {
		if (address == null || !address.contains(":")) {
			return (address == null) ? "" : address;
		}
		try {
			byte[] bytes = java.net.InetAddress.getByName(address).getAddress();
			if (bytes.length != 16) {
				return address;
			}
			StringBuilder out = new StringBuilder();
			for (int i = 0; i < 8; i += 2) {
				out.append(Integer.toHexString(((bytes[i] & 0xff) << 8) | (bytes[i + 1] & 0xff))).append(':');
			}
			return out.append(":/64").toString();
		}
		catch (java.net.UnknownHostException e) {
			return address;
		}
	}

	public static String cleanName(String name) {
		if (name == null) {
			return null;
		}
		String cleaned = name.replaceAll("[\\p{Cntrl}\\p{Cf}]", " ").replaceAll(" {2,}", " ").trim();
		return cleaned.isEmpty() ? null : cleaned;
	}

	public static String redirectHost(String uri) {
		return URI.create(uri).getRawAuthority();
	}

}

package garlic.login.service;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.interfaces.RSAPublicKey;
import java.time.Clock;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** 구글 로그인(OpenID Connect, PKCE). */
public final class GoogleProvider implements LoginProvider {

	private static final Logger log = LoggerFactory.getLogger(GoogleProvider.class);

	static final String AUTHORIZE = "https://accounts.google.com/o/oauth2/v2/auth";

	static final String TOKEN = "https://oauth2.googleapis.com/token";

	static final String JWKS = "https://www.googleapis.com/oauth2/v3/certs";

	static final Set<String> ISSUERS = Set.of("https://accounts.google.com", "accounts.google.com");

	private static final Duration TIMEOUT = Duration.ofSeconds(10);

	private final String clientId;

	private final String clientSecret;

	private final Clock clock;

	private final HttpClient http = HttpClient.newBuilder()
		.connectTimeout(TIMEOUT)
		.followRedirects(HttpClient.Redirect.NEVER)
		.build();

	private final JsonMapper json = JsonMapper.builder().build();

	private final IdTokens idTokens;

	private volatile Map<String, RSAPublicKey> keys = Map.of();

	private volatile long fetchedAt;

	public GoogleProvider(String clientId, String clientSecret, Clock clock) {
		this.clientId = clientId;
		this.clientSecret = clientSecret;
		this.clock = clock;
		this.idTokens = new IdTokens(ISSUERS, clientId, this::key, clock);
	}

	@Override
	public String authorizeUrl(String state, String nonce, String codeChallenge, String redirectUri) {
		Map<String, String> query = new LinkedHashMap<>();
		query.put("response_type", "code");
		query.put("client_id", this.clientId);
		query.put("redirect_uri", redirectUri);
		query.put("scope", "openid email profile");
		query.put("state", state);
		query.put("nonce", nonce);
		query.put("code_challenge", codeChallenge);
		query.put("code_challenge_method", "S256");
		query.put("prompt", "select_account");
		return AUTHORIZE + "?" + form(query);
	}

	@Override
	public String exchange(String code, String codeVerifier, String redirectUri) {
		Map<String, String> body = new LinkedHashMap<>();
		body.put("grant_type", "authorization_code");
		body.put("code", code);
		body.put("client_id", this.clientId);
		body.put("client_secret", this.clientSecret);
		body.put("redirect_uri", redirectUri);
		body.put("code_verifier", codeVerifier);
		HttpRequest request = HttpRequest.newBuilder(URI.create(TOKEN))
			.timeout(TIMEOUT)
			.header("Content-Type", "application/x-www-form-urlencoded")
			.header("Accept", "application/json")
			.POST(HttpRequest.BodyPublishers.ofString(form(body)))
			.build();
		try {
			HttpResponse<String> response = this.http.send(request, HttpResponse.BodyHandlers.ofString());
			if (response.statusCode() != 200) {
				throw new IdTokens.Refused("구글이 코드를 거절했다(" + response.statusCode() + " " + errorCode(response.body()) + ")");
			}
			return idToken(this.json, response.body());
		}
		catch (IOException e) {
			throw new IdTokens.Refused("구글에 닿지 못했다(" + e.getClass().getSimpleName() + ")");
		}
		catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new IdTokens.Refused("구글을 기다리다 멈췄다");
		}
	}

	@Override
	public IdTokens idTokens() {
		return this.idTokens;
	}

	@Override
	public String name() {
		return "google";
	}

	/** 서명 키를 찾는다. 모르는 번호면 구글에서 다시 받되 1분에 한 번까지만 받는다. */
	private Optional<RSAPublicKey> key(String kid) {
		RSAPublicKey key = this.keys.get(kid);
		if (key == null && this.clock.millis() - this.fetchedAt > 60_000) {
			refresh();
			key = this.keys.get(kid);
		}
		return Optional.ofNullable(key);
	}

	private synchronized void refresh() {
		if (this.clock.millis() - this.fetchedAt <= 60_000) {
			return;
		}
		this.fetchedAt = this.clock.millis();
		try {
			HttpResponse<String> response = this.http.send(
					HttpRequest.newBuilder(URI.create(JWKS)).timeout(TIMEOUT).GET().build(),
					HttpResponse.BodyHandlers.ofString());
			if (response.statusCode() == 200) {
				this.keys = Map.copyOf(Jwks.parse(response.body()));
			}
			else {
				log.warn("구글의 공개 키를 받지 못했다: {}", response.statusCode());
			}
		}
		catch (IOException | RuntimeException e) {
			log.warn("구글의 공개 키를 받지 못했다: {}", e.getClass().getSimpleName());
		}
		catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		}
	}

	/** 구글의 토큰 답에서 id_token을 꺼낸다. JSON이 아니어도 다른 실패와 같은 거절로 돌린다. */
	static String idToken(JsonMapper json, String body) {
		JsonNode node;
		try {
			node = json.readTree(body).get("id_token");
		}
		catch (JacksonException e) {
			throw new IdTokens.Refused("구글의 답을 읽지 못했다");
		}
		if (node == null || !node.isString()) {
			throw new IdTokens.Refused("구글의 답에 id_token이 없다");
		}
		return node.asString();
	}

	private String errorCode(String body) {
		try {
			JsonNode error = this.json.readTree(body).get("error");
			return (error != null && error.isString() && error.asString().matches("[a-z_]{1,40}")) ? error.asString() : "";
		}
		catch (RuntimeException e) {
			return "";
		}
	}

	/** 값들을 주소나 폼 본문에 넣는 key=value 글로 잇는다. */
	public static String form(Map<String, String> values) {
		return values.entrySet()
			.stream()
			.map(e -> URLEncoder.encode(e.getKey(), StandardCharsets.UTF_8) + "="
					+ URLEncoder.encode(e.getValue(), StandardCharsets.UTF_8))
			.collect(Collectors.joining("&"));
	}

}

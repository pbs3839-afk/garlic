package garlic.common.github;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Optional;

import garlic.common.HttpCalls;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * GitHub REST API를 GET으로 읽는다. 주소는 api.github.com 하나다. 리다이렉트는 따라가지 않는다. 인가 헤더가 다른 호스트로 나가지 않게 한다.
 * 토큰은 환경 변수 GARLIC_GITHUB_TOKEN에서만 읽고, 로그와 예외 메시지에 넣지 않는다.
 */
public class GithubApi {

	private static final JsonMapper JSON = JsonMapper.builder().build();

	private static final Duration TIMEOUT = Duration.ofSeconds(10);

	private final HttpClient http;

	private final URI base;

	private final String token;

	private final String agent;

	/** agent는 User-Agent 헤더에 넣는 이 기능의 이름이다. */
	public static GithubApi fromEnvironment(String agent) {
		return new GithubApi(URI.create("https://api.github.com"), System.getenv().getOrDefault("GARLIC_GITHUB_TOKEN", ""),
				agent);
	}

	public GithubApi(URI base, String token, String agent) {
		this(HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).followRedirects(HttpClient.Redirect.NEVER).build(),
				base, token, agent);
	}

	public GithubApi(HttpClient http, URI base, String token, String agent) {
		this.http = http;
		this.base = base;
		this.token = token == null ? "" : token;
		this.agent = agent;
	}

	public boolean hasToken() {
		return !this.token.isBlank();
	}

	/** 200이면 본문, 404면 빈 값. 그 밖은 {@link GithubFailure}나 {@link GithubRateLimit}을 던진다. */
	public Optional<String> get(String pathAndQuery) {
		HttpRequest.Builder builder = HttpRequest.newBuilder(this.base.resolve(pathAndQuery))
			.header("User-Agent", this.agent)
			.header("Accept", "application/vnd.github+json")
			.header("X-GitHub-Api-Version", "2022-11-28")
			.GET();
		if (hasToken()) {
			builder.header("Authorization", "Bearer " + this.token);
		}
		HttpResponse<String> response;
		try {
			response = HttpCalls.send(this.http, builder.build(), TIMEOUT);
		}
		catch (IOException e) {
			throw new GithubFailure(0);
		}
		catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new GithubFailure(0);
		}
		int status = response.statusCode();
		if (status >= 300 && status < 400) {
			throw new GithubFailure(status);
		}
		boolean limited = "0".equals(response.headers().firstValue("x-ratelimit-remaining").orElse(""))
				|| response.headers().firstValue("retry-after").isPresent();
		if (status == 429 || (status == 403 && limited)) {
			throw new GithubRateLimit();
		}
		if (status == 404) {
			return Optional.empty();
		}
		if (status != 200) {
			throw new GithubFailure(status);
		}
		return Optional.of(response.body());
	}

	/** {@link #get} 을 JSON으로 읽는다. JSON이 아니면 {@link GithubFailure}(200)다. */
	public Optional<JsonNode> json(String pathAndQuery) {
		return get(pathAndQuery).map(body -> {
			try {
				return JSON.readTree(body);
			}
			catch (RuntimeException e) {
				throw new GithubFailure(200);
			}
		});
	}

	/** 주소의 한 조각으로 넣을 값을 감싼다. */
	public static String encode(String value) {
		return URLEncoder.encode(value, StandardCharsets.UTF_8).replace("+", "%20");
	}

}

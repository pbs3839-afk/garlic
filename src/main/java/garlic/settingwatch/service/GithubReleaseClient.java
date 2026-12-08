package garlic.settingwatch.service;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Optional;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import org.springframework.stereotype.Component;

/**
 * GitHub 릴리스를 읽는다. 리다이렉트는 따라가지 않는다. 인가 헤더가 다른 호스트로 나가지 않게 한다.
 * 토큰은 환경 변수에서만 읽고, 로그와 예외 메시지에 넣지 않는다.
 */
@Component
public class GithubReleaseClient implements ReleaseLookup {

	private static final JsonMapper JSON = JsonMapper.builder().build();

	private final HttpClient http;

	private final URI apiBase;

	private final String token;

	public GithubReleaseClient() {
		this(URI.create("https://api.github.com"), System.getenv().getOrDefault("GARLIC_GITHUB_TOKEN", ""));
	}

	GithubReleaseClient(URI apiBase, String token) {
		this(HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).followRedirects(HttpClient.Redirect.NEVER).build(),
				apiBase, token);
	}

	GithubReleaseClient(HttpClient http, URI apiBase, String token) {
		this.http = http;
		this.apiBase = apiBase;
		this.token = token == null ? "" : token;
	}

	@Override
	public RemoteRelease latest(String owner, String repo) {
		String root = "/repos/" + encode(owner) + "/" + encode(repo);
		HttpResponse<String> release = get(root + "/releases/latest");
		if (release != null) {
			return fromRelease(owner, repo, release.body());
		}
		HttpResponse<String> tags = get(root + "/tags?per_page=100");
		if (tags == null) {
			throw new GithubFailure(404);
		}
		return fromTags(owner, repo, tags.body());
	}

	private HttpResponse<String> get(String path) {
		HttpRequest.Builder builder = HttpRequest.newBuilder(this.apiBase.resolve(path))
			.timeout(Duration.ofSeconds(10))
			.header("User-Agent", "garlic-setting-watch")
			.header("Accept", "application/vnd.github+json")
			.header("X-GitHub-Api-Version", "2022-11-28")
			.GET();
		if (!this.token.isBlank()) {
			builder.header("Authorization", "Bearer " + this.token);
		}
		HttpResponse<String> response;
		try {
			response = this.http.send(builder.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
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
			return null;
		}
		if (status != 200) {
			throw new GithubFailure(status);
		}
		return response;
	}

	private static RemoteRelease fromRelease(String owner, String repo, String body) {
		try {
			JsonNode root = JSON.readTree(body);
			JsonNode tag = root.get("tag_name");
			if (tag == null || tag.isNull() || tag.asString().isBlank()) {
				throw new GithubFailure(200);
			}
			return new RemoteRelease(tag.asString(), notes(root.get("html_url"), owner, repo, tag.asString()));
		}
		catch (GithubFailure e) {
			throw e;
		}
		catch (Exception e) {
			throw new GithubFailure(200);
		}
	}

	private static RemoteRelease fromTags(String owner, String repo, String body) {
		try {
			JsonNode root = JSON.readTree(body);
			if (!root.isArray() || root.isEmpty()) {
				throw new GithubFailure(200);
			}
			String best = null;
			ReleaseVersion bestVersion = null;
			String first = null;
			for (JsonNode node : root) {
				JsonNode name = node.get("name");
				if (name == null || name.isNull() || name.asString().isBlank()) {
					continue;
				}
				String tag = name.asString();
				if (first == null) {
					first = tag;
				}
				Optional<ReleaseVersion> parsed = ReleaseVersion.parse(tag);
				if (parsed.isPresent() && (bestVersion == null || parsed.get().compareTo(bestVersion) > 0)) {
					bestVersion = parsed.get();
					best = tag;
				}
			}
			if (best != null) {
				return new RemoteRelease(best, notes(null, owner, repo, best));
			}
			if (first != null) {
				return new RemoteRelease(first, notes(null, owner, repo, first));
			}
			throw new GithubFailure(200);
		}
		catch (GithubFailure e) {
			throw e;
		}
		catch (Exception e) {
			throw new GithubFailure(200);
		}
	}

	private static String notes(JsonNode html, String owner, String repo, String tag) {
		if (html != null && !html.isNull()) {
			String url = html.asString();
			if (url.startsWith("https://github.com/") && url.length() <= 500) {
				return url;
			}
		}
		String built = "https://github.com/" + encode(owner) + "/" + encode(repo) + "/releases/tag/" + encode(tag);
		return built.length() <= 500 ? built : null;
	}

	private static String encode(String value) {
		return URLEncoder.encode(value, StandardCharsets.UTF_8).replace("+", "%20");
	}

}

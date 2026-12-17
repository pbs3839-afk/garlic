package garlic.settingwatch.service;

import java.net.URI;
import java.util.Optional;

import garlic.common.github.GithubApi;
import garlic.common.github.GithubFailure;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import org.springframework.stereotype.Component;

/** GitHub 릴리스를 읽는다. 호출과 토큰 다루기는 {@link GithubApi} 가 한다. */
@Component
public class GithubReleaseClient implements ReleaseLookup {

	private static final JsonMapper JSON = JsonMapper.builder().build();

	private static final String AGENT = "garlic-setting-watch";

	private final GithubApi github;

	public GithubReleaseClient() {
		this.github = GithubApi.fromEnvironment(AGENT);
	}

	GithubReleaseClient(URI apiBase, String token) {
		this.github = new GithubApi(apiBase, token, AGENT);
	}

	/**
	 * 저장소의 최신 버전. 정식 릴리스가 있으면 그것을, 없으면 태그 가운데 가장 높은 정식 버전(정식이 없으면 가장 높은 프리릴리스)을 준다.
	 *
	 * @throws GithubFailure 저장소나 태그가 없거나 GitHub가 거절했을 때
	 * @throws garlic.common.github.GithubRateLimit 사용 한도에 걸렸을 때
	 */
	@Override
	public RemoteRelease latest(String owner, String repo) {
		// 먼저 releases/latest를 묻는다
		String root = "/repos/" + encode(owner) + "/" + encode(repo);
		Optional<String> release = this.github.get(root + "/releases/latest");
		if (release.isPresent()) {
			return fromRelease(owner, repo, release.get());
		}
		// 릴리스가 없는 저장소는 태그에서 고른다
		String tags = this.github.get(root + "/tags?per_page=100").orElseThrow(() -> new GithubFailure(404));
		return fromTags(owner, repo, tags);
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
				if (parsed.isPresent() && better(parsed.get(), bestVersion)) {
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

	/**
	 * 정식 버전을 프리릴리스보다 먼저 고른다. releases/latest가 프리릴리스를 빼는 것과 맞춘다.
	 * 정식 버전이 하나도 없을 때만 프리릴리스 가운데 가장 큰 것을 고른다.
	 */
	private static boolean better(ReleaseVersion candidate, ReleaseVersion best) {
		if (best == null) {
			return true;
		}
		if (candidate.stable() != best.stable()) {
			return candidate.stable();
		}
		return candidate.compareTo(best) > 0;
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
		return GithubApi.encode(value);
	}

}

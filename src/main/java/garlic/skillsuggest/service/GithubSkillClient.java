package garlic.skillsuggest.service;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;

import garlic.common.github.GithubApi;
import garlic.common.github.GithubFailure;
import garlic.skillsuggest.dto.RepoInfo;
import garlic.skillsuggest.dto.SkillSource;
import tools.jackson.databind.JsonNode;

import org.springframework.stereotype.Component;

/** {@link SkillLookup} 을 GitHub REST API로 한다. 받은 글을 다듬는 것은 {@link SkillSuggestService} 가 한다. */
@Component
public class GithubSkillClient implements SkillLookup {

	private static final Pattern SHA = Pattern.compile("[0-9a-f]{40}");

	private static final int PER_PAGE = 30;

	private final GithubApi github;

	public GithubSkillClient() {
		this(GithubApi.fromEnvironment("garlic-skill-suggest"));
	}

	GithubSkillClient(GithubApi github) {
		this.github = github;
	}

	@Override
	public boolean ready() {
		return this.github.hasToken();
	}

	@Override
	public List<String> languages(String owner, String repo) {
		Optional<JsonNode> found = this.github.json(root(owner, repo) + "/languages");
		if (found.isEmpty() || !found.get().isObject()) {
			return List.of();
		}
		List<Map.Entry<String, Long>> sizes = new ArrayList<>();
		for (Map.Entry<String, JsonNode> entry : found.get().properties()) {
			sizes.add(Map.entry(entry.getKey(), entry.getValue().asLong()));
		}
		sizes.sort(Map.Entry.<String, Long>comparingByValue(Comparator.reverseOrder()));
		return sizes.stream().map(Map.Entry::getKey).toList();
	}

	@Override
	public List<SkillSource> search(List<String> words) {
		String query = "filename:" + SkillSource.FILE + (words.isEmpty() ? "" : " " + String.join(" ", words));
		JsonNode root = this.github.json("/search/code?per_page=" + PER_PAGE + "&q=" + GithubApi.encode(query))
			.orElseThrow(() -> new GithubFailure(404));
		JsonNode items = root.get("items");
		if (items == null || !items.isArray()) {
			throw new GithubFailure(200);
		}
		List<SkillSource> found = new ArrayList<>();
		for (JsonNode item : items) {
			JsonNode repository = item.get("repository");
			if (repository == null) {
				continue;
			}
			SkillSource.of(text(repository.get("owner"), "login"), text(repository, "name"), text(item, "path"))
				.filter(source -> !found.contains(source))
				.ifPresent(found::add);
		}
		return found;
	}

	@Override
	public Optional<RepoInfo> repo(String owner, String repo) {
		return this.github.json(root(owner, repo)).map(node -> {
			JsonNode license = node.get("license");
			String licenseName = null;
			if (license != null && license.isObject()) {
				String spdx = text(license, "spdx_id");
				licenseName = (spdx == null || spdx.equals("NOASSERTION")) ? text(license, "name") : spdx;
			}
			return new RepoInfo(node.path("stargazers_count").asInt(0), node.path("fork").asBoolean(true),
					node.path("archived").asBoolean(true), node.path("private").asBoolean(true),
					millis(text(node, "pushed_at")), licenseName, text(node, "default_branch"));
		});
	}

	@Override
	public Optional<String> file(SkillSource source, String ref) {
		StringBuilder path = new StringBuilder(root(source.owner(), source.repo())).append("/contents");
		for (String segment : source.path().split("/")) {
			path.append('/').append(GithubApi.encode(segment));
		}
		path.append("?ref=").append(GithubApi.encode(ref));
		return this.github.json(path.toString()).flatMap(node -> {
			String content = text(node, "content");
			if (content == null || !"base64".equals(text(node, "encoding"))) {
				return Optional.empty();
			}
			try {
				return Optional.of(new String(Base64.getMimeDecoder().decode(content), StandardCharsets.UTF_8));
			}
			catch (IllegalArgumentException e) {
				throw new GithubFailure(200);
			}
		});
	}

	@Override
	public Optional<String> head(String owner, String repo, String branch) {
		return this.github.json(root(owner, repo) + "/commits/" + GithubApi.encode(branch))
			.map(node -> text(node, "sha"))
			.filter(sha -> sha != null && SHA.matcher(sha).matches());
	}

	private static String root(String owner, String repo) {
		return "/repos/" + GithubApi.encode(owner) + "/" + GithubApi.encode(repo);
	}

	private static String text(JsonNode node, String field) {
		if (node == null) {
			return null;
		}
		JsonNode value = node.get(field);
		return (value == null || value.isNull()) ? null : value.asString();
	}

	private static long millis(String iso) {
		if (iso == null) {
			return 0;
		}
		try {
			return Instant.parse(iso).toEpochMilli();
		}
		catch (DateTimeParseException e) {
			return 0;
		}
	}

}

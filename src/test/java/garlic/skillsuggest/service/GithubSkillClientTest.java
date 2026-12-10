package garlic.skillsuggest.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;

import garlic.common.github.GithubApi;
import garlic.skillsuggest.dto.RepoInfo;
import garlic.skillsuggest.dto.SkillSource;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class GithubSkillClientTest {

	private static final String SHA = "0123456789abcdef0123456789abcdef01234567";

	private HttpServer server;

	@AfterEach
	void 서버를_끈다() {
		if (this.server != null) {
			this.server.stop(0);
		}
	}

	@Test
	void 검색_저장소_파일_커밋_언어를_GitHub_응답에서_읽는다() throws Exception {
		List<String> asked = new ArrayList<>();
		String content = Base64.getMimeEncoder().encodeToString("---\nname: pdf\n---".getBytes(StandardCharsets.UTF_8));
		Map<String, String> answers = Map.of(
				"/search/code", "{\"items\":[{\"path\":\"skills/pdf/SKILL.md\",\"repository\":{\"name\":\"skills\","
						+ "\"owner\":{\"login\":\"acme\"}}},{\"path\":\"../SKILL.md\",\"repository\":{\"name\":\"bad\","
						+ "\"owner\":{\"login\":\"acme\"}}},{\"path\":\"skills/pdf/SKILL.md\",\"repository\":{\"name\":\"skills\","
						+ "\"owner\":{\"login\":\"acme\"}}}]}",
				"/repos/acme/skills", "{\"stargazers_count\":42,\"fork\":false,\"archived\":false,\"private\":false,"
						+ "\"pushed_at\":\"2026-12-01T00:00:00Z\",\"license\":{\"spdx_id\":\"NOASSERTION\",\"name\":\"Other\"},"
						+ "\"default_branch\":\"main\"}",
				"/repos/acme/skills/contents/skills/pdf/SKILL.md", "{\"encoding\":\"base64\",\"content\":\"" + content.replace("\r\n", "\\n") + "\"}",
				"/repos/acme/skills/commits/main", "{\"sha\":\"" + SHA + "\"}",
				"/repos/acme/app/languages", "{\"CSS\":10,\"Java\":500,\"TypeScript\":90}");
		this.server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		this.server.createContext("/", exchange -> {
			asked.add(exchange.getRequestURI().getRawPath() + "?" + exchange.getRequestURI().getRawQuery());
			assertThat(exchange.getRequestHeaders().getFirst("Authorization")).isEqualTo("Bearer test-token");
			String body = answers.get(exchange.getRequestURI().getPath());
			if (body == null) {
				exchange.sendResponseHeaders(404, -1);
				exchange.close();
				return;
			}
			byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
			exchange.sendResponseHeaders(200, bytes.length);
			try (OutputStream out = exchange.getResponseBody()) {
				out.write(bytes);
			}
		});
		this.server.start();
		GithubSkillClient client = new GithubSkillClient(new GithubApi(
				URI.create("http://127.0.0.1:" + this.server.getAddress().getPort()), "test-token", "garlic-skill-suggest"));

		assertThat(client.ready()).isTrue();
		List<SkillSource> found = client.search(List.of("pdf", "c++"));
		assertThat(found).containsExactly(new SkillSource("acme", "skills", "skills/pdf/SKILL.md"));
		assertThat(asked.get(0)).isEqualTo("/search/code?per_page=30&q=filename%3ASKILL.md%20pdf%20c%2B%2B");
		RepoInfo repo = client.repo("acme", "skills").orElseThrow();
		assertThat(repo).isEqualTo(new RepoInfo(42, false, false, false,
				Instant.parse("2026-12-01T00:00:00Z").toEpochMilli(), "Other", "main"));
		assertThat(client.file(found.get(0), "main")).contains("---\nname: pdf\n---");
		assertThat(client.head("acme", "skills", "main")).contains(SHA);
		assertThat(client.languages("acme", "app")).containsExactly("Java", "TypeScript", "CSS");
		assertThat(client.repo("acme", "missing")).isEmpty();
		assertThat(client.languages("acme", "missing")).isEmpty();
	}

	@Test
	void 토큰이_없으면_준비되지_않았다고_한다() {
		assertThat(new GithubSkillClient(new GithubApi(URI.create("http://127.0.0.1:1"), "", "x")).ready()).isFalse();
	}

}

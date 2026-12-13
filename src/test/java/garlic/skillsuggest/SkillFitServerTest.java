package garlic.skillsuggest;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import garlic.McpTestClient;
import garlic.McpTestClient.ToolResult;
import garlic.TestDb;
import garlic.TestTeam;
import garlic.search.FakeSearchServer;
import garlic.search.FakeSearchServer.Answer;
import garlic.skillsuggest.SkillSuggestTest.FakeGithub;
import garlic.skillsuggest.dto.RepoInfo;
import garlic.skillsuggest.service.SkillLookup;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** 검색 서버를 켰을 때 find_skills 후보가 프로젝트와 맞는 순서로 오고, 실패하면 별 많은 순서로 돌아가는지. */
@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT, properties = { "garlic.login.fake=true",
		"garlic.auth.limit.max-failures=0", "garlic.setting-watch.enabled=false", "garlic.search.down-time=0s" })
class SkillFitServerTest {

	private static final long NOW = System.currentTimeMillis();

	private static final long DAY = 24 * 60 * 60 * 1000L;

	private static final FakeGithub GITHUB = new FakeGithub();

	private static final FakeSearchServer FAKE = new FakeSearchServer();

	@DynamicPropertySource
	static void settings(DynamicPropertyRegistry registry) {
		TestDb.use(registry);
		registry.add("garlic.search.url", FAKE::url);
	}

	@AfterAll
	static void stop() {
		FAKE.close();
	}

	@TestConfiguration
	static class Fakes {

		@Bean
		@Primary
		SkillLookup fakeGithub() {
			return GITHUB;
		}

	}

	@Value("${local.server.port}")
	private int port;

	@Autowired
	private JdbcTemplate jdbc;

	private final Map<String, String> tokens = new HashMap<>();

	private final Map<String, String> sessions = new HashMap<>();

	private McpTestClient mcp;

	@BeforeEach
	void 가짜를_되돌린다() {
		this.mcp = new McpTestClient(this.port);
		GITHUB.reset();
		FAKE.reset();
	}

	@Test
	void 검색_서버가_준_순서로_후보를_주고_빠진_후보는_별_순서로_뒤에_붙인다() throws Exception {
		String key = ready("fit1");
		FAKE.answer = request -> Answer.ids("small/tools/SKILL.md", "big/skills/SKILL.md");

		ToolResult found = find(key);

		assertThat(found.isError()).as(found.text()).isFalse();
		assertThat(found.text()).contains("후보 3개, 이 프로젝트와 맞는 것부터.");
		assertThat(order(found.text())).containsExactly("small/tools", "big/skills", "mid/skills");
		JsonNode request = FAKE.requests.get(0);
		assertThat(request.get("purpose").asString()).isEqualTo("skills");
		assertThat(request.get("query").asString()).contains("backend").contains("java spring");
		List<String> texts = new ArrayList<>();
		request.get("documents").forEach(doc -> texts.add(doc.get("text").asString()));
		assertThat(texts).contains("small/tools\nSKILL.md\nflyway\nDB 이력 관리");
		assertThat(GITHUB.searches).as("프로젝트 글은 GitHub로 나가지 않는다").containsExactly(List.of("java", "spring"));
	}

	@Test
	void 검색_서버가_실패하면_별_많은_순서를_그대로_쓴다() throws Exception {
		String key = ready("fit2");
		for (Answer answer : List.of(Answer.status(500), Answer.ids(), Answer.ids("unknown/x/SKILL.md"))) {
			FAKE.reset();
			FAKE.answer = request -> answer;

			ToolResult found = find(key);

			assertThat(found.isError()).as(found.text()).isFalse();
			assertThat(found.text()).contains("후보 3개, 별 많은 것부터.");
			assertThat(order(found.text())).containsExactly("big/skills", "mid/skills", "small/tools");
		}
	}

	private String ready(String key) throws Exception {
		TestTeam people = TestTeam.make(this.port, key);
		this.jdbc.update("UPDATE roles SET suggest_skills = 1 WHERE project = ? AND `key` = 'backend'", key);
		String token = people.kim().json(people.kim().post("/api/projects/" + key + "/agent-tokens",
				Map.of("label", "시험 노트북"))).get("token").asString();
		this.tokens.put(key, token);
		this.sessions.put(key, this.mcp.openSession(key, token));
		GITHUB.add("big", "skills", "SKILL.md", repo(300), "---\nname: big\ndescription: 큰 저장소\n---");
		GITHUB.add("mid", "skills", "SKILL.md", repo(200), "---\nname: mid\n---");
		GITHUB.add("small", "tools", "SKILL.md", repo(100), "---\nname: flyway\ndescription: DB 이력 관리\n---");
		return key;
	}

	private ToolResult find(String key) throws Exception {
		return this.mcp.callTool(key, this.tokens.get(key), this.sessions.get(key), "find_skills",
				Map.of("role", "backend", "words", List.of("java", "spring")));
	}

	private static List<String> order(String text) {
		List<String> repos = new ArrayList<>();
		for (String line : text.split("\n")) {
			int at = line.indexOf(". repo=");
			if (at > 0) {
				repos.add(line.substring(at + ". repo=".length(), line.indexOf(" path=")));
			}
		}
		return repos;
	}

	private static RepoInfo repo(int stars) {
		return new RepoInfo(stars, false, false, false, NOW - DAY, "MIT", "main");
	}

}

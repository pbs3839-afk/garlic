package garlic.login.controller;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.http.HttpResponse;
import java.util.List;
import java.util.Map;

import garlic.McpTestClient;
import garlic.TestDb;
import garlic.TestTeam;
import garlic.auth.Tokens;
import garlic.login.repository.LoginSessionRepository;
import garlic.login.service.FakeProvider;
import garlic.login.service.SessionService;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.SpringBootTest.WebEnvironment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

@SpringBootTest(webEnvironment = WebEnvironment.RANDOM_PORT,
		properties = { "garlic.login.fake=true", "garlic.auth.limit.max-failures=0" })
class LeaveTest {

	@DynamicPropertySource
	static void database(DynamicPropertyRegistry registry) {
		TestDb.use(registry);
	}

	@Value("${local.server.port}")
	private int port;

	@Autowired
	private JdbcTemplate jdbc;

	@Autowired
	private LoginSessionRepository sessions;

	private String error(HttpResponse<String> response, int status) {
		assertThat(response.statusCode()).as(response.body()).isEqualTo(status);
		JsonNode body = new Browser(this.port).json(response);
		assertThat(body.get("message").asString()).isNotBlank();
		return body.get("error").asString();
	}

	private long userId(String email) {
		return this.jdbc.queryForObject("SELECT id FROM users WHERE email = ?", Long.class, email);
	}

	private List<String> googleSubs(long userId) {
		return this.jdbc.queryForList("SELECT google_sub FROM user_google_accounts WHERE user_id = ?", String.class, userId);
	}

	@Test
	void 탈퇴하면_계정을_가리고_세션과_토큰을_끊고_남긴_할_일은_그대로_둔다() throws Exception {
		TestTeam team = TestTeam.make(this.port, "bye1");
		Browser kim = team.kim();
		Browser kimPhone = TestTeam.signedIn(this.port, "kim@garlic.test");
		String token = kim.json(kim.post("/api/projects/bye1/agent-tokens", Map.of("label", "kim 노트북")))
			.get("token")
			.asString();
		assertThat(kim.post("/api/projects/bye1/tasks", Map.of("title", "kim이 남긴 할 일")).statusCode()).isEqualTo(200);
		long before = userId("kim@garlic.test");
		assertThat(googleSubs(before)).containsExactly(FakeProvider.subject("kim@garlic.test"));
		McpTestClient mcp = new McpTestClient(this.port);
		assertThat(mcp.post("bye1", token, null, McpTestClient.INITIALIZE).statusCode()).isEqualTo(200);

		HttpResponse<String> left = kim.post("/api/me/leave", null);
		assertThat(left.statusCode()).as(left.body()).isEqualTo(204);
		assertThat(kim.cookies).doesNotContainKey(SessionService.COOKIE);
		assertThat(error(kimPhone.get("/api/me"), 401)).isEqualTo("login_required");
		assertThat(mcp.post("bye1", token, null, McpTestClient.INITIALIZE).statusCode()).isEqualTo(401);
		assertThat(googleSubs(before)).isEmpty();
		assertThat(this.jdbc.queryForMap("SELECT email, name FROM users WHERE id = ?", before))
			.containsEntry("email", null)
			.containsEntry("name", "");
		assertThat(this.jdbc.queryForObject("SELECT count(*) FROM login_sessions WHERE user_id = ? AND ended_at IS NULL",
				Integer.class, before)).isZero();
		assertThat(this.jdbc.queryForObject("SELECT status FROM project_people WHERE project = 'bye1' AND user_id = ?",
				String.class, before)).isEqualTo("left");
		assertThat(team.boss().json(team.boss().get("/api/projects/bye1/people")).toString())
			.doesNotContain("kim@garlic.test");
		assertThat(team.boss().json(team.boss().get("/api/projects/bye1/tasks")).toString()).contains("kim이 남긴 할 일")
			.contains("\"createdBy\":\"kim\"");

		Browser again = TestTeam.signedIn(this.port, "kim@garlic.test");
		assertThat(userId("kim@garlic.test")).isNotEqualTo(before);
		assertThat(googleSubs(userId("kim@garlic.test"))).containsExactly(FakeProvider.subject("kim@garlic.test"));
		assertThat(again.json(again.get("/api/me")).get("projects").size()).isZero();
		assertThat(error(again.get("/api/projects/bye1"), 404)).isEqualTo("not_found");
		assertThat(mcp.post("bye1", token, null, McpTestClient.INITIALIZE).statusCode()).isEqualTo(401);

		long now = System.currentTimeMillis();
		this.sessions.insert(before, Tokens.hash("test-session-after-leave"), now, now + 3_600_000L);
		Browser raced = new Browser(this.port);
		raced.cookies.put(SessionService.COOKIE, "test-session-after-leave");
		assertThat(error(raced.get("/api/me"), 401)).isEqualTo("login_required");
	}

	@Test
	void 닫지_않은_프로젝트의_주인이면_탈퇴를_거절하고_닫으면_탈퇴된다() throws Exception {
		Browser owner = TestTeam.signedIn(this.port, "owner2@garlic.test");
		HttpResponse<String> made = owner.post("/api/projects", Map.of("key", "bye2", "label", "bye2 프로젝트"));
		assertThat(made.statusCode()).as(made.body()).isEqualTo(200);

		HttpResponse<String> refused = owner.post("/api/me/leave", null);
		assertThat(error(refused, 409)).isEqualTo("owner_of_projects");
		assertThat(owner.json(refused).get("message").asString()).contains("bye2");
		assertThat(owner.get("/api/me").statusCode()).isEqualTo(200);

		assertThat(owner.post("/api/projects/bye2/close", Map.of("typedKey", "bye2")).statusCode()).isEqualTo(204);
		assertThat(owner.post("/api/me/leave", null).statusCode()).isEqualTo(204);
		assertThat(this.jdbc.queryForObject(
				"SELECT count(*) FROM project_people WHERE project = 'bye2' AND role = 'owner' AND status = 'active'",
				Integer.class)).isZero();
	}

}

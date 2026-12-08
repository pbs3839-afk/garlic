package garlic.project.controller;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.http.HttpResponse;
import java.util.List;
import java.util.Map;

import garlic.McpTestClient;
import garlic.TestDb;
import garlic.TestTeam;
import garlic.login.controller.Browser;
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
class ProjectCloseTest {

	private static final long DAY = 24 * 3600 * 1000L;

	@DynamicPropertySource
	static void database(DynamicPropertyRegistry registry) {
		TestDb.use(registry);
	}

	@Value("${local.server.port}")
	private int port;

	@Autowired
	private JdbcTemplate jdbc;

	private String error(HttpResponse<String> response, int status) {
		assertThat(response.statusCode()).as(response.body()).isEqualTo(status);
		JsonNode body = new Browser(this.port).json(response);
		assertThat(body.get("message").asString()).isNotBlank();
		return body.get("error").asString();
	}

	private void create(Browser owner, String key) throws Exception {
		HttpResponse<String> made = owner.post("/api/projects", Map.of("key", key, "label", key + " 프로젝트"));
		assertThat(made.statusCode()).as(made.body()).isEqualTo(200);
	}

	private JsonNode myProject(Browser person, String key) throws Exception {
		for (JsonNode project : person.json(person.get("/api/me")).get("projects")) {
			if (key.equals(project.get("key").asString())) {
				return project;
			}
		}
		return null;
	}

	@Test
	void 주인만_키를_다시_적어_닫고_닫힌_프로젝트는_화면과_토큰과_도구에서_없는_프로젝트다() throws Exception {
		TestTeam team = TestTeam.make(this.port, "shut1");
		String token = team.kim()
			.json(team.kim().post("/api/projects/shut1/agent-tokens", Map.of("label", "kim 노트북")))
			.get("token")
			.asString();
		McpTestClient mcp = new McpTestClient(this.port);
		assertThat(mcp.post("shut1", token, null, McpTestClient.INITIALIZE).statusCode()).isEqualTo(200);

		assertThat(error(team.han().post("/api/projects/shut1/close", Map.of("typedKey", "shut1")), 403))
			.isEqualTo("owner_only");
		assertThat(error(team.boss().post("/api/projects/shut1/close", Map.of("typedKey", "shut")), 400))
			.isEqualTo("invalid");
		assertThat(team.boss().post("/api/projects/shut1/close", Map.of("typedKey", "shut1")).statusCode())
			.isEqualTo(204);

		for (String path : List.of("", "/overview", "/people", "/tasks", "/items", "/logs", "/history")) {
			assertThat(error(team.kim().get("/api/projects/shut1" + path), 404)).as(path).isEqualTo("not_found");
			assertThat(error(team.boss().get("/api/projects/shut1" + path), 404)).as(path).isEqualTo("not_found");
		}
		HttpResponse<String> tool = mcp.post("shut1", token, null, McpTestClient.INITIALIZE);
		assertThat(tool.statusCode()).isEqualTo(404);
		assertThat(mcp.errorBody(tool).get("error").asString()).isEqualTo("not_found");
		assertThat(error(team.boss().post("/api/projects/shut1/close", Map.of("typedKey", "shut1")), 404))
			.isEqualTo("not_found");
		assertThat(myProject(team.kim(), "shut1")).isNull();
		assertThat(myProject(team.boss(), "shut1").get("closed").asBoolean()).isTrue();
		assertThat(team.boss().json(team.boss().get("/api/project-keys/shut1")).get("ok").asBoolean()).isFalse();
		assertThat(error(team.boss().post("/api/projects", Map.of("key", "shut1", "label", "다시")), 409))
			.isEqualTo("key_taken");

		assertThat(error(team.han().post("/api/projects/shut1/reopen", null), 404)).isEqualTo("not_found");
		assertThat(error(team.kim().post("/api/projects/shut1/reopen", null), 404)).isEqualTo("not_found");
		HttpResponse<String> reopened = team.boss().post("/api/projects/shut1/reopen", null);
		assertThat(reopened.statusCode()).as(reopened.body()).isEqualTo(200);
		assertThat(team.boss().json(reopened).get("myRole").asString()).isEqualTo("owner");
		assertThat(error(team.boss().post("/api/projects/shut1/reopen", null), 409)).isEqualTo("not_closed");

		assertThat(team.kim().get("/api/projects/shut1").statusCode()).isEqualTo(200);
		assertThat(myProject(team.kim(), "shut1").get("closed").asBoolean()).isFalse();
		assertThat(mcp.post("shut1", token, null, McpTestClient.INITIALIZE).statusCode()).isEqualTo(200);
		assertThat(team.boss().json(team.boss().get("/api/projects/shut1/history")).toString()).contains("프로젝트 닫음")
			.contains("프로젝트 되살림");
	}

	@Test
	void 닫은_지_30일이_지나면_되살리지_못하고_닫힌_프로젝트의_초대는_받지_않는다() throws Exception {
		Browser boss = TestTeam.signedIn(this.port, TestTeam.OWNER_EMAIL);
		create(boss, "shut2");
		HttpResponse<String> sent = boss.post("/api/projects/shut2/invites",
				Map.of("email", "new2@garlic.test", "role", "member"));
		String link = boss.json(sent).get("inviteUrl").asString();
		assertThat(boss.post("/api/projects/shut2/close", Map.of("typedKey", "shut2")).statusCode()).isEqualTo(204);

		Browser newcomer = new Browser(this.port);
		assertThat(newcomer.get(Browser.path(link)).statusCode()).isEqualTo(303);
		assertThat(newcomer.login("new2@garlic.test", "new2", true, "/invite").statusCode()).isEqualTo(302);
		assertThat(error(newcomer.get("/api/invite"), 404)).isEqualTo("not_found");
		assertThat(error(newcomer.post("/api/invite/accept", null), 404)).isEqualTo("not_found");

		this.jdbc.update("UPDATE projects SET closed_at = ? WHERE `key` = 'shut2'", System.currentTimeMillis() - 31 * DAY);
		assertThat(error(boss.post("/api/projects/shut2/reopen", null), 409)).isEqualTo("too_late");
	}

	@Test
	void 주인인_프로젝트_20개_상한은_닫힌_프로젝트를_세지_않는다() throws Exception {
		Browser many = TestTeam.signedIn(this.port, "many@garlic.test");
		for (int i = 1; i <= 20; i++) {
			create(many, "many" + i);
		}
		assertThat(error(many.post("/api/projects", Map.of("key", "many21", "label", "스물한째")), 409))
			.isEqualTo("too_many_projects");
		assertThat(many.post("/api/projects/many1/close", Map.of("typedKey", "many1")).statusCode()).isEqualTo(204);
		create(many, "many21");
		assertThat(error(many.post("/api/projects/many1/reopen", null), 409)).isEqualTo("too_many_projects");
	}

}
